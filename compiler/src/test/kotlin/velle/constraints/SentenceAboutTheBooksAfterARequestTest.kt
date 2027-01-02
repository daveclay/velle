package velle.constraints

import velle.*
import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Where a sentence about the books after an act is handled goes, given that a sentence over an act is read when the
 * act arrives (Reference §21). Each test holds what the compiler says of one spec and what the runtime does with
 * the spec.
 */
class SentenceAboutTheBooksAfterARequestTest {

    private val balanceSentenceOnTheAct = """
        shape Account as act {
            owner: text
            balance: decimal
        }

        act Withdraw {
            account: one Account
            amount: decimal
        }

        never (Withdraw where amount <= 0)

        never (Withdraw where account.balance < 0)

        rule ApplyWithdrawal when Withdraw {
            account.balance = account.balance - amount
        }
    """.trimIndent()

    private val sentenceOnTheActBesideTheStoredBalance = """
        shape Account as act {
            owner: text
            balance: decimal
        }

        act Withdraw {
            account: one Account
            amount: decimal
        }

        never (Withdraw where amount <= 0)

        never (Withdraw where amount > account.balance)

        never (Account where balance < 0)

        rule ApplyWithdrawal when Withdraw {
            account.balance = account.balance - amount
        }
    """.trimIndent()

    private val balanceWorkedOutFromTheWithdrawals = """
        shape Account as act {
            owner: text
            openingBalance: decimal
            balance: decimal = openingBalance - sum(withdrawals, amount)
        }

        shape Withdrawal {
            account: one Account
            amount: decimal
        }

        act Withdraw {
            account: one Account
            amount: decimal
        }

        never (Withdraw where amount <= 0)

        never (Account where balance < 0)

        rule ApplyWithdrawal when Withdraw {
            Withdrawal from { account: account, amount: amount }
        }
    """.trimIndent()

    private val balanceAfterwardsNamedOnTheAct = """
        shape Account as act {
            owner: text
            balance: decimal
        }

        act Withdraw {
            account: one Account
            amount: decimal
            balanceAfterwards: decimal = account.balance - amount
        }

        never (Withdraw where amount <= 0)

        never (Withdraw where balanceAfterwards < 0)

        never (Account where balance < 0)

        rule ApplyWithdrawal when Withdraw {
            account.balance = balanceAfterwards
        }
    """.trimIndent()

    private val fillsOfAPrescription = """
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
    """.trimIndent()

    private val fillsAndRenewalsOfAPrescription = """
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

        act Renewal {
            prescription: one Prescription
        }

        rule AddRenewal when Renewal {
            prescription.remaining = prescription.remaining + 30
        }
    """.trimIndent()

    private val fillsWithASentenceThatIsNeverMet = """
        shape Prescription as act {
            drugName: text
            remaining: integer
        }

        act FillPrescription {
            prescription: one Prescription
            quantity: integer
        }

        never (FillPrescription where quantity > prescription.remaining)

        never (FillPrescription where prescription.remaining < 0)

        never (Prescription where remaining < 0)

        rule RecordFill when FillPrescription {
            prescription.remaining = prescription.remaining - quantity
        }
    """.trimIndent()

    private val loansCountedOnTheAct = """
        shape Tool as act {
            name: text
        }

        act Borrow {
            tool: one Tool
        }

        shape Loan {
            tool: one Tool
            returnedOn: Date?
        }

        rule LendTool when Borrow {
            Loan from { tool: tool, returnedOn: none }
        }

        act ReturnTool {
            loan: one Loan
        }

        rule TakeBackTool when ReturnTool {
            loan.returnedOn = today
        }

        never (Borrow where count(tool.loans where returnedOn is none) > 1)
    """.trimIndent()

    private val loansFoundByTheAct = """
        shape Tool as act {
            name: text
        }

        act Borrow {
            tool: one Tool
        }

        shape Loan {
            tool: one Tool
            returnedOn: Date?
        }

        rule LendTool when Borrow {
            Loan from { tool: tool, returnedOn: none }
        }

        act ReturnTool {
            loan: one Loan
        }

        rule TakeBackTool when ReturnTool {
            loan.returnedOn = today
        }

        never (Borrow where exists (tool.loans where returnedOn is none))
    """.trimIndent()

    private val loansCountedOverTheTool = """
        shape Tool as act {
            name: text
        }

        act Borrow {
            tool: one Tool
        }

        shape Loan {
            tool: one Tool
            returnedOn: Date?
        }

        rule LendTool when Borrow {
            Loan from { tool: tool, returnedOn: none }
        }

        act ReturnTool {
            loan: one Loan
        }

        rule TakeBackTool when ReturnTool {
            loan.returnedOn = today
        }

        never (Tool where count(loans where returnedOn is none) > 1)
    """.trimIndent()

    private fun messages(spec: String): List<String> = Validator.validate(spec).map { diagnostic -> "[${diagnostic.code}] ${diagnostic.message}" }

    /** A system over a spec that validates and draws no advisory and no note. */
    private fun validatedSilently(spec: String): VelleSystem {
        assertEquals(emptyList(), messages(spec))
        assertEquals(emptyList(), Validator.advisories(spec).map { advisory -> advisory.message })
        assertEquals(emptyList(), Validator.notices(spec).map { notice -> notice.message })
        return VelleSystem(Model(Parser.parse(spec)))
    }

    /** A system over a spec that validates and draws advisory A11 for [sentence], and nothing else. */
    private fun validatedWithTheAdvisoryThatASentenceIsReadBeforeItsRule(spec: String, sentence: String): VelleSystem {
        assertEquals(emptyList(), messages(spec))
        val advisory = Validator.advisories(spec).single()
        assertEquals("A11", advisory.code)
        assertTrue(advisory.message.startsWith("the 'never' ($sentence) is read when"), advisory.message)
        assertEquals(emptyList(), Validator.notices(spec).map { notice -> notice.message })
        return VelleSystem(Model(Parser.parse(spec)))
    }

    private fun idOfAccepted(result: CommitResult): Long = assertIs<CommitResult.Accepted>(result).id

    private fun reasonOfRefused(result: CommitResult): String = assertIs<CommitResult.Refused>(result).reason

    private fun decimalOf(system: VelleSystem, record: Long, field: String): BigDecimal = BigDecimal(system.get(record, field).toString())

    private fun withdraw(system: VelleSystem, account: Long, amount: String): CommitResult =
        system.commit("Withdraw", mapOf("account" to account, "amount" to BigDecimal(amount)))

    // ── the withdrawal ──

    @Test
    fun `a sentence on the request about the balance the withdrawal leaves turns no overdrawing withdrawal away, and draws the advisory`() {
        val system = validatedWithTheAdvisoryThatASentenceIsReadBeforeItsRule(balanceSentenceOnTheAct, "Withdraw where account.balance < 0")
        system.scope {
            val account = idOfAccepted(system.commit("Account", mapOf("owner" to "Ada", "balance" to BigDecimal("10"))))
            idOfAccepted(withdraw(system, account, "50"))
            assertEquals(0, BigDecimal("-40").compareTo(decimalOf(system, account, "balance")))

            val nextWithdrawal = reasonOfRefused(withdraw(system, account, "1"))
            assertTrue("account.balance < 0" in nextWithdrawal, nextWithdrawal)
        }
    }

    @Test
    fun `the sentence over the stored balance compiles beside a sentence on the request about the balance the request finds`() {
        val system = validatedSilently(sentenceOnTheActBesideTheStoredBalance)
        system.scope {
            val account = idOfAccepted(system.commit("Account", mapOf("owner" to "Ada", "balance" to BigDecimal("10"))))
            val overdrawing = reasonOfRefused(withdraw(system, account, "50"))
            assertTrue("amount > account.balance" in overdrawing, overdrawing)
            assertEquals(0, BigDecimal("10").compareTo(decimalOf(system, account, "balance")))

            idOfAccepted(withdraw(system, account, "10"))
            assertEquals(0, BigDecimal.ZERO.compareTo(decimalOf(system, account, "balance")))
        }
    }

    @Test
    fun `the sentence over a balance worked out from the withdrawals is read after the rule, and turns the overdrawing withdrawal away`() {
        val system = validatedSilently(balanceWorkedOutFromTheWithdrawals)
        system.scope {
            val account = idOfAccepted(system.commit("Account", mapOf("owner" to "Ada", "openingBalance" to BigDecimal("10"))))
            val overdrawing = reasonOfRefused(withdraw(system, account, "50"))
            assertTrue("Account where balance < 0" in overdrawing, overdrawing)
            assertEquals(0, system.instancesOf("Withdrawal").size)

            idOfAccepted(withdraw(system, account, "10"))
            assertEquals(1, system.instancesOf("Withdrawal").size)
        }
    }

    @Test
    fun `the balance afterwards named on the request is refused on and assigned by the rule, beside the sentence over the stored balance`() {
        val system = validatedSilently(balanceAfterwardsNamedOnTheAct)
        system.scope {
            val account = idOfAccepted(system.commit("Account", mapOf("owner" to "Ada", "balance" to BigDecimal("10"))))
            val overdrawing = reasonOfRefused(withdraw(system, account, "50"))
            assertTrue("balanceAfterwards < 0" in overdrawing, overdrawing)
            assertEquals(0, BigDecimal("10").compareTo(decimalOf(system, account, "balance")))

            idOfAccepted(withdraw(system, account, "10"))
            assertEquals(0, BigDecimal.ZERO.compareTo(decimalOf(system, account, "balance")))
        }
    }

    // ── the prescription ──

    @Test
    fun `the prescription's constraint compiles beside the refusal alone`() {
        assertEquals(emptyList(), messages(fillsOfAPrescription))
    }

    @Test
    fun `the same rule written over a request of its own compiles beside the prescription's constraint`() {
        assertEquals(emptyList(), messages(fillsAndRenewalsOfAPrescription))
    }

    @Test
    fun `a refusal that can never turn a fill away, beside the sentence over the prescription, draws the advisory`() {
        val system = validatedWithTheAdvisoryThatASentenceIsReadBeforeItsRule(fillsWithASentenceThatIsNeverMet, "FillPrescription where prescription.remaining < 0")
        system.scope {
            val prescription = idOfAccepted(system.commit("Prescription", mapOf("drugName" to "amoxicillin", "remaining" to 8)))
            val fillOfNine = reasonOfRefused(system.commit("FillPrescription", mapOf("prescription" to prescription, "quantity" to 9)))
            assertTrue("quantity > prescription.remaining" in fillOfNine, fillOfNine)
        }
    }

    @Test
    fun `the prover gives the advisory for the withdrawal and for the prescription`() {
        val advisories = listOf(balanceSentenceOnTheAct, fillsWithASentenceThatIsNeverMet).map { spec ->
            Validator.advisories(spec).map { advisory -> advisory.code }
        }
        assertEquals(listOf(listOf("A11"), listOf("A11")), advisories)
    }

    // ── the tool lending ──

    /** Whether each of three borrowings of one tool, with nothing returned between them, went through. */
    private fun borrowThreeTimes(system: VelleSystem): List<CommitResult> = system.scope {
        val tool = idOfAccepted(system.commit("Tool", mapOf("name" to "drill")))
        (1..3).map { system.commit("Borrow", mapOf("tool" to tool)) }
    }

    private fun wentThrough(results: List<CommitResult>): List<Boolean> = results.map { result -> result is CommitResult.Accepted }

    @Test
    fun `a count on the request that expects the request's own loan lends the tool twice`() {
        val borrowings = borrowThreeTimes(validatedSilently(loansCountedOnTheAct))
        assertEquals(listOf(true, true, false), wentThrough(borrowings))
    }

    @Test
    fun `a sentence on the request about the loans it finds lends the tool once`() {
        val borrowings = borrowThreeTimes(validatedSilently(loansFoundByTheAct))
        assertEquals(listOf(true, false, false), wentThrough(borrowings))
    }

    @Test
    fun `the count over the stored tool holds the request's own loan and lends the tool once`() {
        val system = validatedSilently(loansCountedOverTheTool)
        val borrowings = borrowThreeTimes(system)
        assertEquals(listOf(true, false, false), wentThrough(borrowings))
        val secondBorrowing = reasonOfRefused(borrowings[1])
        assertTrue("Tool where count(loans where returnedOn is none) > 1" in secondBorrowing, secondBorrowing)
        assertEquals(1, system.scope { system.instancesOf("Loan").size })
    }
}
