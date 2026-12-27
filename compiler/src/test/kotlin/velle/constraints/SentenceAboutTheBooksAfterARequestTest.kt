package velle.constraints

import velle.*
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
        val system = validatedWithTheAdvisoryThatASentenceIsReadBeforeItsRule(surveySpec("on-request-accepted"), "Withdraw where account.balance < 0")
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
    fun `the balance afterwards named on the request is refused on and assigned by the rule, beside the sentence over the stored balance`() {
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
    fun `the prescription's constraint compiles beside the refusal alone`() {
        assertEquals(emptyList(), messages(surveySpec("prescription-proven-workaround")))
    }

    @Test
    fun `the same rule written over a request of its own compiles beside the prescription's constraint`() {
        assertEquals(emptyList(), messages(surveySpec("other-rule-as-request-workaround")))
    }

    @Test
    fun `a refusal that can never turn a fill away, beside the sentence over the prescription, draws the advisory`() {
        val system = validatedWithTheAdvisoryThatASentenceIsReadBeforeItsRule(surveySpec("refusal-turns-nothing-away-accepted"), "FillPrescription where prescription.remaining < 0")
        system.scope {
            val prescription = idOfAccepted(system.commit("Prescription", mapOf("drugName" to "amoxicillin", "remaining" to 8)))
            val fillOfNine = reasonOfRefused(system.commit("FillPrescription", mapOf("prescription" to prescription, "quantity" to 9)))
            assertTrue("quantity > prescription.remaining" in fillOfNine, fillOfNine)
        }
    }

    @Test
    fun `the prover gives the advisory without Z3, for the withdrawal and for the prescription`() {
        val advisoriesWithoutZ3 = velle.solver.Solver.answeringNothing {
            listOf("on-request-accepted", "refusal-turns-nothing-away-accepted").map { name ->
                Validator.advisories(surveySpec(name)).map { advisory -> advisory.code }
            }
        }
        assertEquals(listOf(listOf("A11"), listOf("A11")), advisoriesWithoutZ3)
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

}
