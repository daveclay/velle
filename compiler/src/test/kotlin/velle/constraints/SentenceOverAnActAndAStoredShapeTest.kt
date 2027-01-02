package velle.constraints

import velle.*
import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Check V42 (Reference §21; checks.md V42): one sentence over an act and a stored shape together is read when the
 * act arrives for the act, and where the transaction closes for the stored shape. The compiler refuses the sentence
 * when a rule changes something the sentence reads, since the two readings could then differ.
 */
class SentenceOverAnActAndAStoredShapeTest {

    private fun messagesOf(spec: String): List<String> =
        Validator.validate(spec).map { diagnostic -> "[${diagnostic.code}] ${diagnostic.message}" }

    private fun movementsWith(sentences: String, rules: String = bothRulesLowerTheBalance) = """
        shape Account as act {
            owner: text
            balance: decimal
            limit: decimal
        }

        shape Movement {
            account: one Account
            amount: decimal
        }

        act Withdraw is Movement {
            note: text
        }

        shape Fee is Movement as act {
        }

        $sentences

        $rules
    """.trimIndent()

    private val bothRulesLowerTheBalance = """
        rule ApplyWithdrawal when Withdraw { account.balance = account.balance - amount }
        rule ApplyFee when Fee { account.balance = account.balance - amount }
    """

    private val refused = "[V42] the 'never' (Movement where amount > account.balance) is over act 'Withdraw' and stored shape 'Fee' " +
        "together, and a rule changes something the sentence reads. Over 'Withdraw' the sentence would be read when the act arrives, " +
        "before any rule runs, and over 'Fee' where the transaction closes, after the rules have run, so the sentence does not say " +
        "which is meant. Write one sentence over 'Withdraw' and one over 'Fee' (Reference §21)"

    @Test
    fun `one sentence over an act and a stored shape that reads a field a rule assigns is refused`() {
        assertEquals(listOf(refused), messagesOf(movementsWith("never (Movement where amount > account.balance)")))
    }

    @Test
    fun `one sentence per shape compiles, and each is read at its own moment`() {
        val spec = movementsWith("never (Withdraw where amount > account.balance)\nnever (Fee where account.balance < 0)")
        assertEquals(emptyList(), messagesOf(spec))
        val system = VelleSystem(Model(Parser.parse(spec)))
        system.scope {
            val account = idOfAccepted(system.commit("Account", mapOf("owner" to "Ada", "balance" to BigDecimal("8"), "limit" to BigDecimal("100"))))
            // the sentence over the act reads the balance of 8 that the withdrawal finds, and 5 is within the balance
            idOfAccepted(system.commit("Withdraw", mapOf("account" to account, "amount" to BigDecimal("5"), "note" to "rent")))
            // the sentence over the fee reads the balance of -1 that the fee would leave
            assertIs<CommitResult.Refused>(system.commit("Fee", mapOf("account" to account, "amount" to BigDecimal("4"))))
        }
    }

    private fun idOfAccepted(result: CommitResult): Long = assertIs<CommitResult.Accepted>(result).id

    @Test
    fun `a sentence that reads the movement's own amount alone compiles`() {
        assertEquals(emptyList(), messagesOf(movementsWith("never (Movement where amount <= 0)")))
    }

    @Test
    fun `a sentence that reads the movement's own amount alone compiles beside a rule that creates a record of the shared shape`() {
        val rules = """
            shape Posting is Movement { }
            rule RecordWithdrawal when Withdraw { Posting from { account: account, amount: amount } }
        """
        assertEquals(emptyList(), messagesOf(movementsWith("never (Movement where amount <= 0)", rules)))
    }

    @Test
    fun `a sentence that reads a stored field no rule assigns compiles`() {
        assertEquals(emptyList(), messagesOf(movementsWith("never (Movement where amount > account.limit)")))
    }

    @Test
    fun `a sentence that narrows to the act and reads the act's own value alone compiles`() {
        assertEquals(emptyList(), messagesOf(movementsWith("never (Movement where this is Withdraw and this.note == \"\")")))
    }

    @Test
    fun `a refinement of the shared shape is refused by V17, so a sentence over the refinement draws no second message`() {
        val sentences = "shape LargeMovement = Movement where amount > account.balance\nnever LargeMovement"
        assertTrue(messagesOf(movementsWith(sentences)).single().startsWith("[V17] 'LargeMovement' "))
    }

    @Test
    fun `a requires over the shared shape is refused under its own keyword`() {
        val message = messagesOf(movementsWith("Movement requires amount <= account.balance")).single()
        assertTrue(message.startsWith("[V42] the 'requires' "), message)
    }

    @Test
    fun `a sentence that counts records a rule creates is refused`() {
        val rules = """
            shape Posting { account: one Account }
            rule RecordWithdrawal when Withdraw { Posting from { account: account } }
        """
        assertTrue(messagesOf(movementsWith("never (Movement where count(account.postings) > 3)", rules)).single().startsWith("[V42] "))
    }
}
