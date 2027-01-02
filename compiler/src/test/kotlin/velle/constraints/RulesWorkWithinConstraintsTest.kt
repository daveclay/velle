package velle.constraints

import velle.*
import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * A rule that an act sets off works within the limits the constraints set (Reference §21). A constraint over a
 * stored shape is checked where each transaction closes, whether or not a rule assigns a field the constraint
 * reads, and the act that would leave a forbidden record is turned away. The compiler asks no proof of such a
 * rule. Each test holds one spec that compiles and what the runtime does with an act at the limit.
 */
class RulesWorkWithinConstraintsTest {

    /** A system over a spec that validates and draws no advisory and no note. */
    private fun validatedSilently(spec: String): VelleSystem {
        assertEquals(emptyList(), Validator.validate(spec).map { diagnostic -> diagnostic.toString() })
        assertEquals(emptyList(), Validator.advisories(spec).map { advisory -> advisory.message })
        assertEquals(emptyList(), Validator.notices(spec).map { notice -> notice.message })
        return VelleSystem(Model(Parser.parse(spec)))
    }

    private fun idOfAccepted(result: CommitResult): Long = assertIs<CommitResult.Accepted>(result).id

    private fun reasonOfRefused(result: CommitResult): String = assertIs<CommitResult.Refused>(result).reason

    private fun decimalOf(system: VelleSystem, record: Long, field: String): BigDecimal = BigDecimal(system.get(record, field).toString())

    private fun withdraw(system: VelleSystem, account: Long, amount: String): CommitResult =
        system.commit("Withdraw", mapOf("account" to account, "amount" to BigDecimal(amount)))

    private val withdrawals = """
        shape Account as act {
            owner: text
            balance: decimal
        }

        act Withdraw {
            account: one Account
            amount: decimal
        }

        never (Withdraw where amount <= 0)

        never (Account where balance < 0)

        rule ApplyWithdrawal when Withdraw {
            account.balance = account.balance - amount
        }
    """.trimIndent()

    @Test
    fun `a sentence over a stored balance beside the rule that lowers the balance compiles, and the overdrawing withdrawal is turned away where the transaction closes`() {
        val system = validatedSilently(withdrawals)
        system.scope {
            val account = idOfAccepted(system.commit("Account", mapOf("owner" to "Ada", "balance" to BigDecimal("10"))))
            val overdrawing = reasonOfRefused(withdraw(system, account, "50"))
            assertTrue("Account where balance < 0" in overdrawing, overdrawing)
            assertEquals(0, BigDecimal("10").compareTo(decimalOf(system, account, "balance")))

            idOfAccepted(withdraw(system, account, "10"))
            assertEquals(0, BigDecimal.ZERO.compareTo(decimalOf(system, account, "balance")))
        }
    }

    private val prescriptionsWithRenewals = """
        shape Prescription as act {
            drugName: text
            remaining: integer
        }

        act FillPrescription {
            prescription: one Prescription
            quantity: integer
        }

        never (FillPrescription where quantity > prescription.remaining)

        never (Prescription where remaining < 0)

        rule RecordFill when FillPrescription {
            prescription.remaining = prescription.remaining - quantity
        }

        shape Renewal as act {
            prescription: one Prescription
        }

        rule AddRenewal when Renewal {
            prescription.remaining = prescription.remaining + 30
        }
    """.trimIndent()

    @Test
    fun `a rule over a kept record that no fill sets off does not decide whether the sentence about a fill compiles`() {
        val system = validatedSilently(prescriptionsWithRenewals)
        system.scope {
            val prescription = idOfAccepted(system.commit("Prescription", mapOf("drugName" to "amoxicillin", "remaining" to 8)))
            val fillOfNine = reasonOfRefused(system.commit("FillPrescription", mapOf("prescription" to prescription, "quantity" to 9)))
            assertTrue("quantity > prescription.remaining" in fillOfNine, fillOfNine)

            idOfAccepted(system.commit("Renewal", mapOf("prescription" to prescription)))
            idOfAccepted(system.commit("FillPrescription", mapOf("prescription" to prescription, "quantity" to 9)))
            assertEquals(29L, (system.get(prescription, "remaining") as Number).toLong())
        }
    }

    private val budgetsWithTwoRulesOfOneRequest = """
        shape Budget as act {
            name: text
            spent: integer
            limit: integer
        }

        act Spend {
            budget: one Budget
            amount: integer
        }

        never (Spend where amount < 0 or amount > budget.limit - budget.spent)

        never (Budget where spent > limit)

        rule AddToSpent when Spend {
            budget.spent = budget.spent + amount
        }

        rule LowerLimit when Spend {
            budget.limit = budget.limit - amount
        }
    """.trimIndent()

    @Test
    fun `two rules of one request that each change what a sentence over the budget reads compile, and the spend the two leave over the limit is turned away`() {
        val system = validatedSilently(budgetsWithTwoRulesOfOneRequest)
        system.scope {
            val budget = idOfAccepted(system.commit("Budget", mapOf("name" to "travel", "spent" to 0, "limit" to 5)))
            // the refusal reads the budget the act finds, and 5 is within it; the two rules leave spent 5 and limit 0
            val spendOfFive = reasonOfRefused(system.commit("Spend", mapOf("budget" to budget, "amount" to 5)))
            assertTrue("Budget where spent > limit" in spendOfFive, spendOfFive)

            idOfAccepted(system.commit("Spend", mapOf("budget" to budget, "amount" to 2)))
            assertEquals(listOf(2L, 3L), listOf("spent", "limit").map { field -> (system.get(budget, field) as Number).toLong() })
        }
    }

    private val movementsOverARequestAndAKeptAct = """
        shape Account as act {
            owner: text
            balance: decimal
        }

        shape Movement {
            account: one Account
            amount: decimal
        }

        act Withdraw is Movement {
        }

        shape Fee is Movement as act {
        }

        never (Movement where amount > account.balance)

        rule ApplyWithdrawal when Withdraw {
            account.balance = account.balance - amount
        }

        rule ApplyFee when Fee {
            account.balance = account.balance - amount
        }
    """.trimIndent()

    @Test
    fun `a sentence over a request and a kept record together that reads a field the request's rule assigns compiles, and is read after the rule`() {
        val system = validatedSilently(movementsOverARequestAndAKeptAct)
        system.scope {
            val account = idOfAccepted(system.commit("Account", mapOf("owner" to "Ada", "balance" to BigDecimal("8"))))
            val withdrawalOfFive = reasonOfRefused(withdraw(system, account, "5"))
            assertTrue("Movement where amount > account.balance" in withdrawalOfFive, withdrawalOfFive)

            idOfAccepted(withdraw(system, account, "4"))
            assertEquals(0, BigDecimal("4").compareTo(decimalOf(system, account, "balance")))
        }
    }
}
