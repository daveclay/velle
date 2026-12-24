package conditionsolver.tableau

import conditionsolver.conditions.Conditions
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import velle.Model
import velle.Parser

/**
 * The witness search under the body questions. A "can" answer (NotGuarded, CanTakeIn, CanCreateInto) stays only when the search finds a sequence of transactions, from no
 * stored records, that ends in the firing; otherwise the answer is the question's CouldNotTell, with the unconfirmed answer in `suspected`.
 */
class BodyQuestionsWitnessTest {
    private fun questions(spec: String, witness: WitnessBounds? = WitnessBounds()): Pair<Model, BodyQuestions> {
        val model = Model(Parser.parse(spec.trimIndent()))
        return model to BodyQuestions(Conditions(model, readHeld = true), witness)
    }

    /** A scheduled rule that no guard protects, over a record that an act brings in. */
    private val bumpSpec = """
        shape Counter { count: integer initially 0 }
        act Start { }
        rule MakeCounter when Start { Counter from { count: 0 } }
        shape Low = Counter where count < 10
        rule Bump when Low on Daily { count = count + 1 }
        shape High = Counter where count >= 3
        rule Alert when High on Daily { count = count }
    """

    @Test
    fun `a NotGuarded answer carries the witness that the search found`() {
        val (_, q) = questions(bumpSpec)
        val answer = q.guardOf("Bump")
        assertIs<GuardAnswer.NotGuarded>(answer, answer.toString())
        val witness = assertNotNull(answer.witness)
        assertTrue(witness.length >= 2, "the witness has an act and a tick: ${witness.proofLines()}")
    }

    @Test
    fun `with the search off the same question gives NotGuarded with no witness`() {
        val (_, q) = questions(bumpSpec, witness = null)
        val answer = q.guardOf("Bump")
        assertIs<GuardAnswer.NotGuarded>(answer, answer.toString())
        assertNull(answer.witness)
    }

    /** A voided invoice is never issued and an issued invoice is never voided, so a record that is both cannot come from any request. */
    private val voidedAndIssued = """
        shape Invoice {
            total: integer initially 0
            isIssued: boolean initially false
            voided: boolean initially false
        }
        transient act Draw { total: integer }
        rule ApplyDraw when Draw { Invoice from { total: total } }
        transient act Issue { invoice: one Invoice }
        never (Issue where invoice.voided)
        rule ApplyIssue when Issue { invoice.isIssued = true }
        transient act Void { invoice: one Invoice }
        never (Void where invoice.isIssued)
        rule ApplyVoid when Void { invoice.voided = true }
        shape Both = Invoice where voided and isIssued
        rule ZeroBoth when Both on Daily { total = 0 }
    """

    @Test
    fun `an example that no request can produce turns NotGuarded into CouldNotTell with the suspected answer`() {
        val (_, off) = questions(voidedAndIssued, witness = null)
        assertIs<GuardAnswer.NotGuarded>(off.guardOf("ZeroBoth"))
        val (_, q) = questions(voidedAndIssued)
        val answer = q.guardOf("ZeroBoth")
        assertIs<GuardAnswer.CouldNotTell>(answer, answer.toString())
        val suspected = assertNotNull(answer.suspected, answer.toString())
        assertNull(suspected.witness)
        assertTrue("starts with no stored records" in answer.reason, answer.reason)
        assertTrue("the search found none" in answer.reason, answer.reason)
    }

    /** The first rule takes a task into Done, and the task has to be stored before the tick, so the record is in the stored records before the firing. */
    private val finishSpec = """
        act Task { done: boolean initially false  note: text initially "" }
        rule Finish when (Task where not done) on Daily { done = true }
        shape Done = Task where done
        rule Notice when Done { note = "seen" }
    """

    @Test
    fun `a CanTakeIn answer carries the witness that the search found`() {
        val (model, q) = questions(finishSpec)
        val answer = q.takesOwnRecordInto("Finish", model.rules.getValue("Notice").condition)
        assertIs<TakingInAnswer.CanTakeIn>(answer, answer.toString())
        assertNotNull(answer.witness)
    }

    /** The one record that the example takes in is a Done task that no request can leave undone: the act only makes done tasks, so the rule never has an undone record to take in. */
    private val neverUndone = """
        act Task { done: boolean initially true  note: text initially "" }
        shape Open = Task where not done
        rule Finish when Open on Daily { done = true }
        shape Done = Task where done
        rule Notice when Done { note = "seen" }
        never (Task where not done)
    """

    @Test
    fun `a CanTakeIn answer without a witness becomes CouldNotTell with the suspected answer`() {
        val (model, off) = questions(neverUndone, witness = null)
        val entered = model.rules.getValue("Notice").condition
        val plain = off.takesOwnRecordInto("Finish", entered, assumed = AssumedProhibitions.None)
        assertIs<TakingInAnswer.CanTakeIn>(plain, plain.toString())
        val (_, q) = questions(neverUndone)
        val answer = q.takesOwnRecordInto("Finish", entered, assumed = AssumedProhibitions.None)
        assertIs<TakingInAnswer.CouldNotTell>(answer, answer.toString())
        assertNotNull(answer.suspected)
    }

    /** FollowUp is a real loop: the transaction never settles, and the run in which the rule fires again for the record that it created is the witness (a record may not come back within one request). */
    @Test
    fun `a CanCreateInto answer carries the witness that the search found`() {
        val model = Model(Parser.parse(File("examples/z3-parity/endless-follow-up.velle").readText()))
        val answer = BodyQuestions(Conditions(model, readHeld = true)).createsIntoOwnCondition("FollowUp")
        assertIs<CreatingInAnswer.CanCreateInto>(answer, answer.toString())
        assertNotNull(answer.witness)
    }

    @Test
    fun `a CanCreateInto answer carries a witness for a one-step cascade that settles`() {
        val model = Model(Parser.parse(File("../velle/examples/membership/membership.velle").readText()))
        val q = BodyQuestions(Conditions(model, readHeld = true))
        val answer = q.createsInto("AdmitMember", model.rules.getValue("SendWelcome").condition)
        assertIs<CreatingInAnswer.CanCreateInto>(answer, answer.toString())
        assertNotNull(answer.witness)
    }

    @Test
    fun `a record that comes back to its rule in a run that never settles is a guard witness`() {
        val model = Model(Parser.parse(File("examples/z3-parity/approval-chain-flag.velle").readText()))
        val q = BodyQuestions(Conditions(model, readHeld = true))
        val taken = q.takesOwnRecordInto("AutoApprove", model.rules.getValue("Recheck").condition)
        assertIs<TakingInAnswer.CanTakeIn>(taken, taken.toString())
        assertNotNull(taken.witness)
    }

    /** With the search off the answers are those of the tableau alone, and no witness. */
    @Test
    fun `with the search off the endless follow-up has no witness`() {
        val model = Model(Parser.parse(File("examples/z3-parity/endless-follow-up.velle").readText()))
        val answer = BodyQuestions(Conditions(model, readHeld = true), witness = null).createsIntoOwnCondition("FollowUp")
        assertIs<CreatingInAnswer.CanCreateInto>(answer, answer.toString())
        assertNull(answer.witness)
    }

    // The two specs below come from Velle's test RulesKeepOneRecordLimitTest.kt (example 7 and its fix that removes the first creating rule). Two rules create a flag for the same
    // account, so one request can leave two open flags under the limit of one, and the runtime refuses the request.
    private val clearedSpec = """
        act Account { balance: decimal }
        shape Cleared = Account where balance >= 0
        rule Forgive when Delinquent { balance = 0 }
        rule OpenClearedEpisode when (Cleared where not exists OpenDelinquencyFlag for this) {
            DelinquencyFlag from { account: this, note: "second" }
        }
        shape DelinquencyFlag { account: one Account, note: text }
        shape DelinquencyResolution { flag: one DelinquencyFlag?, resolvedOn: Date initially today }
        shape Delinquent = Account where balance < 0
        shape OpenDelinquencyFlag = DelinquencyFlag where not exists DelinquencyResolution for this
        rule OpenDelinquencyEpisode when (Delinquent where not exists OpenDelinquencyFlag for this) {
            DelinquencyFlag from { account: this, note: "opened" }
        }
        never (Account where count(OpenDelinquencyFlag where account == this) > 1)
    """

    private val clearedFixedSpec = """
        act Account { balance: decimal }
        shape Cleared = Account where balance >= 0
        rule Forgive when Delinquent { balance = 0 }
        rule OpenClearedEpisode when (Cleared where not exists OpenDelinquencyFlag for this) {
            DelinquencyFlag from { account: this, note: "second" }
        }
        shape DelinquencyFlag { account: one Account, note: text }
        shape DelinquencyResolution { flag: one DelinquencyFlag?, resolvedOn: Date initially today }
        shape Delinquent = Account where balance < 0
        shape OpenDelinquencyFlag = DelinquencyFlag where not exists DelinquencyResolution for this
        never (Account where count(OpenDelinquencyFlag where account == this) > 1)
    """

    @Test
    fun `with the limit given, a run that ends with the limit broken confirms the taking-in answer`() {
        val (model, q) = questions(clearedSpec)
        val cleared = model.rules.getValue("OpenClearedEpisode").condition
        val delinquent = model.rules.getValue("OpenDelinquencyEpisode").condition
        for (chosenWith in listOf(null, delinquent)) {
            val answer = q.takesOwnRecordInto("Forgive", cleared, chosenWith, limit = 1)
            assertIs<TakingInAnswer.CanTakeIn>(answer, answer.toString())
            val witness = assertNotNull(answer.witness)
            assertTrue("1: never (Account where count(OpenDelinquencyFlag where account == this) > 1)" in witness.finalRun, "the last step breaks the limit: ${witness.finalRun}")
        }
    }

    @Test
    fun `without the limit, the same question stays unconfirmed`() {
        val (model, q) = questions(clearedSpec)
        val cleared = model.rules.getValue("OpenClearedEpisode").condition
        val answer = q.takesOwnRecordInto("Forgive", cleared)
        assertIs<TakingInAnswer.CouldNotTell>(answer, answer.toString())
        assertNotNull(answer.suspected)
    }

    @Test
    fun `with one creating rule left, the limit changes nothing`() {
        val (model, q) = questions(clearedFixedSpec)
        val cleared = model.rules.getValue("OpenClearedEpisode").condition
        val answer = q.takesOwnRecordInto("Forgive", cleared, limit = 1)
        assertIs<TakingInAnswer.CanTakeIn>(answer, answer.toString())
        assertNotNull(answer.witness)
    }

    @Test
    fun `a transaction that breaks another constraint does not count even with the limit given`() {
        // The second prohibition forbids the note that OpenClearedEpisode writes, so every run that moves the record also breaks a constraint that is not the limit.
        val (model, q) = questions(clearedSpec + "\n        never (DelinquencyFlag where note == \"second\")")
        val cleared = model.rules.getValue("OpenClearedEpisode").condition
        val answer = q.takesOwnRecordInto("Forgive", cleared, limit = 1)
        assertIs<TakingInAnswer.CouldNotTell>(answer, answer.toString())
    }

    @Test
    fun `a limit number that no prohibition has is refused`() {
        val (model, q) = questions(clearedSpec)
        val cleared = model.rules.getValue("OpenClearedEpisode").condition
        assertTrue(runCatching { q.takesOwnRecordInto("Forgive", cleared, limit = 2) }.exceptionOrNull() is IllegalArgumentException)
    }
}
