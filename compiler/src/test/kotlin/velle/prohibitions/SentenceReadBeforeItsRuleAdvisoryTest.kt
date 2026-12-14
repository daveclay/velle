package velle.prohibitions

import velle.*
import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/**
 * Advisory A11 (Reference §21; checks.md A11): a sentence over a request is read when the request arrives, before any
 * rule of the request runs. The compiler advises when the sentence reads only the records the request points at, a
 * rule of the request assigns a field the sentence reads, and the rule could fire and keep the sentence read either
 * way. Each test holds one spec and what the compiler says of the spec.
 */
class SentenceReadBeforeItsRuleAdvisoryTest {

    private fun advisoriesOf(spec: String): List<String> {
        assertEquals(emptyList(), Validator.validate(spec).map { diagnostic -> diagnostic.toString() })
        return Validator.advisories(spec).map { advisory -> "[${advisory.code}] ${advisory.message}" }
    }

    private fun withdrawalsWith(sentence: String) = """
        act Account {
            owner: text
            balance: decimal
            onHold: boolean initially false
        }

        transient act Withdraw {
            account: one Account
            amount: decimal
        }

        $sentence

        rule ApplyWithdrawal when Withdraw {
            account.balance = account.balance - amount
        }
    """.trimIndent()

    @Test
    fun `a sentence over a withdrawal that reads only the account's balance, which the withdrawal's rule lowers, draws the advisory alone`() {
        assertEquals(
            listOf(
                "[A11] the 'never' (Withdraw where account.balance < 0) is read when a Withdraw arrives, before rule 'ApplyWithdrawal' " +
                    "assigns 'Account.balance'. The sentence turns away a Withdraw that finds the Account in that state, and does not stop " +
                    "a Withdraw that leaves the Account in that state. If the sentence is about the Account once the Withdraw is handled, " +
                    "write the sentence over 'Account' (Reference §21)",
            ),
            advisoriesOf(withdrawalsWith("never (Withdraw where account.balance < 0)")),
        )
    }

    @Test
    fun `the same sentence draws the advisory beside a sentence about the amount`() {
        val advisories = advisoriesOf(withdrawalsWith("never (Withdraw where amount <= 0)\nnever (Withdraw where account.balance < 0)"))
        assertEquals(listOf("A11"), advisories.map { advisory -> advisory.substring(1, 4) })
    }

    @Test
    fun `a sentence that reads a field of the account no rule of the withdrawal assigns draws nothing`() {
        assertEquals(emptyList(), advisoriesOf(withdrawalsWith("never (Withdraw where account.onHold)")))
    }

    @Test
    fun `a sentence that reads the withdrawal's own amount beside the balance draws nothing, and a withdrawal of 5 from 8 is accepted`() {
        val spec = withdrawalsWith("never (Withdraw where amount > account.balance)")
        assertEquals(emptyList(), advisoriesOf(spec))
        val system = VelleSystem(Model(Parser.parse(spec)))
        system.scope {
            val account = assertIs<CommitResult.Accepted>(system.commit("Account", mapOf("owner" to "Ada", "balance" to BigDecimal("8")))).id
            assertIs<CommitResult.Accepted>(system.commit("Withdraw", mapOf("account" to account, "amount" to BigDecimal("5"))))
            assertEquals(0, BigDecimal("3").compareTo(BigDecimal(system.get(account, "balance").toString())))
        }
    }

    private val closingAnAccount = """
        act Account {
            owner: text
            status: text
        }

        transient act CloseAccount {
            account: one Account
        }

        never (CloseAccount where account.status == "closed")

        rule ApplyClose when CloseAccount {
            account.status = "closed"
        }
    """.trimIndent()

    @Test
    fun `a sentence that would forbid every request if read after the rule draws nothing, and a second close of one account is turned away`() {
        assertEquals(emptyList(), advisoriesOf(closingAnAccount))
        val system = VelleSystem(Model(Parser.parse(closingAnAccount)))
        system.scope {
            val account = assertIs<CommitResult.Accepted>(system.commit("Account", mapOf("owner" to "Ada", "status" to "open"))).id
            assertIs<CommitResult.Accepted>(system.commit("CloseAccount", mapOf("account" to account)))
            assertEquals("closed", system.get(account, "status"))
            assertIs<CommitResult.Refused>(system.commit("CloseAccount", mapOf("account" to account)))
        }
    }
}
