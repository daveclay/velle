package velle

import java.io.File
import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * OQ301: where a sentence about the books after a request is handled goes, now that a refusal is read when its
 * request arrives (Reference §21). Each test reads one survey spec under `working-docs/examples/survey/` and holds
 * what the compiler says of it and what the runtime does with it.
 */
class SentenceAboutTheBooksAfterARequestTest {

    private fun surveySpec(name: String): String = File("../working-docs/examples/survey/73-after-handling-$name.velle").readText()

    private fun messages(spec: String): List<String> = Validator.validate(spec).map { diagnostic -> "[${diagnostic.code}] ${diagnostic.message}" }

    /** A system over a spec that validates and draws no advisory and no note. */
    private fun validatedSilently(spec: String): VelleSystem {
        assertEquals(emptyList(), messages(spec))
        assertEquals(emptyList(), Validator.advisories(spec).map { advisory -> advisory.message })
        assertEquals(emptyList(), Validator.notes(spec).map { note -> note.message })
        return VelleSystem(Model(Parser.parse(spec)))
    }

    private fun idOfAccepted(result: CommitResult): Long = assertIs<CommitResult.Accepted>(result).id

    private fun reasonOfRefused(result: CommitResult): String = assertIs<CommitResult.Refused>(result).reason

    private fun decimalOf(system: VelleSystem, record: Long, field: String): BigDecimal = BigDecimal(system.get(record, field).toString())

    private fun withdraw(system: VelleSystem, account: Long, amount: String): CommitResult =
        system.commit("Withdraw", mapOf("account" to account, "amount" to BigDecimal(amount)))

    // ── the withdrawal ──

    @Test
    fun `a sentence on the request about the balance the withdrawal leaves turns no overdrawing withdrawal away`() {
        val system = validatedSilently(surveySpec("on-request-accepted"))
        system.scope {
            val account = idOfAccepted(system.commit("Account", mapOf("owner" to "Ada", "balance" to BigDecimal("10"))))
            idOfAccepted(withdraw(system, account, "50"))
            assertEquals(0, BigDecimal("-40").compareTo(decimalOf(system, account, "balance")))

            val nextWithdrawal = reasonOfRefused(withdraw(system, account, "1"))
            assertTrue("account.balance < 0" in nextWithdrawal, nextWithdrawal)
        }
    }

    @Test
    fun `the sentence over a stored balance alone is a guarantee the withdrawal's rule breaks, so the spec does not validate`() {
        val refused = messages(surveySpec("over-stored-field-refused"))
        assertEquals(1, refused.size, refused.joinToString("\n"))
        assertTrue(refused.single().startsWith("[V10] the 'never' (Account where balance < 0) reads 'Account.balance'"), refused.single())
        assertTrue("rule 'ApplyWithdrawal' breaks it" in refused.single(), refused.single())
    }

    @Test
    fun `the sentence over the stored balance is proven beside a sentence on the request about the balance it finds`() {
        val system = validatedSilently(surveySpec("before-and-guarantee-workaround"))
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
        val system = validatedSilently(surveySpec("over-derived-balance-workaround"))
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
    fun `the balance afterwards named on the request is refused on, assigned by the rule, and proves the sentence over the stored balance`() {
        val system = validatedSilently(surveySpec("named-on-request-workaround"))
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
    fun `the prescription's guarantee is proven beside the refusal alone`() {
        assertEquals(emptyList(), messages(surveySpec("prescription-proven-workaround")))
    }

    @Test
    fun `a rule over a kept record that no fill sets off leaves the prescription's guarantee unproven, and the message shows a fill the refusal turns away`() {
        val refused = messages(surveySpec("other-rule-refused"))
        assertEquals(1, refused.size, refused.joinToString("\n"))
        assertTrue("rule 'RecordFill' breaks it" in refused.single(), refused.single())
        assertTrue("quantity 1, and a Prescription with remaining 0" in refused.single(), refused.single())
    }

    @Test
    fun `the same rule written over a request of its own leaves the prescription's guarantee proven`() {
        assertEquals(emptyList(), messages(surveySpec("other-rule-as-request-workaround")))
    }

    @Test
    fun `two rules of one request that each change what its refusal reads leave the guarantee unproven, and each message shows a request the refusal turns away`() {
        val refused = messages(surveySpec("two-rules-of-one-request-refused"))
        assertEquals(2, refused.size, refused.joinToString("\n"))
        assertTrue("rule 'AddToSpent' breaks it" in refused[0] && "amount 1, and a Budget with spent 0 and limit 0" in refused[0], refused[0])
        assertTrue("rule 'LowerLimit' breaks it" in refused[1] && "amount 1, and a Budget with limit 0 and spent 0" in refused[1], refused[1])
    }

    @Test
    fun `a refusal that the proven guarantee shows can never turn a fill away draws no advisory and no note`() {
        val system = validatedSilently(surveySpec("refusal-turns-nothing-away-accepted"))
        system.scope {
            val prescription = idOfAccepted(system.commit("Prescription", mapOf("drugName" to "amoxicillin", "remaining" to 8)))
            val fillOfNine = reasonOfRefused(system.commit("FillPrescription", mapOf("prescription" to prescription, "quantity" to 9)))
            assertTrue("quantity > prescription.remaining" in fillOfNine, fillOfNine)
        }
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
        val borrowings = borrowThreeTimes(validatedSilently(surveySpec("count-on-request-accepted")))
        assertEquals(listOf(true, true, false), wentThrough(borrowings))
    }

    @Test
    fun `a sentence on the request about the loans it finds lends the tool once`() {
        val borrowings = borrowThreeTimes(validatedSilently(surveySpec("exists-on-request-workaround")))
        assertEquals(listOf(true, false, false), wentThrough(borrowings))
    }

    @Test
    fun `the count over the stored tool holds the request's own loan and lends the tool once`() {
        val system = validatedSilently(surveySpec("count-over-tool-workaround"))
        val borrowings = borrowThreeTimes(system)
        assertEquals(listOf(true, false, false), wentThrough(borrowings))
        val secondBorrowing = reasonOfRefused(borrowings[1])
        assertTrue("Tool where count(loans where returnedOn is none) > 1" in secondBorrowing, secondBorrowing)
        assertEquals(1, system.scope { system.instancesOf("Loan").size })
    }

    // ── one sentence over a request and a stored record together ──

    private fun accountHoldingEight(system: VelleSystem): Long =
        idOfAccepted(system.commit("Account", mapOf("owner" to "Ada", "openingBalance" to BigDecimal("8"))))

    @Test
    fun `a sentence over a request and a kept record together is read after the request's rule, and over the request alone before it`() {
        val overBoth = surveySpec("request-and-record-together-accepted")
        val together = validatedSilently(overBoth)
        together.scope {
            val withdrawalOfFive = reasonOfRefused(withdraw(together, accountHoldingEight(together), "5"))
            assertTrue("Movement where amount > account.balance" in withdrawalOfFive, withdrawalOfFive)
            assertEquals(0, together.instancesOf("Posting").size)
        }

        val overTheRequestAlone = overBoth.replace("never (Movement where amount > account.balance)", "never (Withdraw where amount > account.balance)")
        check(overTheRequestAlone != overBoth)
        val alone = validatedSilently(overTheRequestAlone)
        alone.scope {
            idOfAccepted(withdraw(alone, accountHoldingEight(alone), "5"))
            assertEquals(1, alone.instancesOf("Posting").size)
        }
    }

    @Test
    fun `a sentence over a request and a kept record together that reads a field the request's rule assigns is asked of the rules as a guarantee`() {
        val refused = messages(surveySpec("request-and-record-assigned-refused"))
        assertTrue(refused.isNotEmpty())
        assertTrue(refused.all { message -> "(Movement where amount > account.balance)" in message && "so it is a guarantee the rules must keep" in message }, refused.joinToString("\n"))
        assertTrue("rule 'ApplyWithdrawal' breaks it" in refused.first(), refused.first())
    }
}
