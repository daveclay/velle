package conditionsolver.engine

import conditionsolver.loadModel
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import velle.Model
import velle.Parser
import velle.proof.GateQuestion
import velle.proof.GateVerdict
import velle.proof.WitnessSearchLength

/**
 * The prover's gate question (`TableauConditionEngine.gateVerdict`): whether a rule's write can meet a member of the refinement whose `frozen` or
 * `undeletable` gate forbids the write, judged in the books that the requests and the rules can produce.
 */
class GateVerdictTest {
    private fun verdictOf(model: Model, question: GateQuestion, length: WitnessSearchLength = WitnessSearchLength.SHORT) =
        TableauConditionEngine(model, length).gateVerdict(question)

    @Test
    fun `a sweep that a sequence of requests leads onto a published listing is reached`() {
        val model = loadModel(File("mutants/moderation/mod-sweep-all-listings.velle"))
        val verdict = verdictOf(model, GateQuestion("SweepOrphanedDrafts", "PublishedListing", "this"))
        val reached = assertIs<GateVerdict.Reached>(verdict, verdict.toString())
        assertTrue(reached.steps.isNotEmpty())
    }

    @Test
    fun `a sweep of rejected listings never meets a published one, because the rules keep the two apart`() {
        val model = loadModel(File("examples/listing-rejected-sweep.velle"))
        assertEquals(GateVerdict.NeverMeetsAMember, verdictOf(model, GateQuestion("SweepRejected", "PublishedListing", "this")))
    }

    @Test
    fun `a write to the frozen total of a voided invoice is not reached, because no request voids an issued invoice`() {
        val model = loadModel(File("examples/invoice-void-frozen.velle"))
        val verdict = verdictOf(model, GateQuestion("ZeroVoided", "IssuedInvoice", "total"))
        assertTrue(verdict == GateVerdict.NeverMeetsAMember || verdict is GateVerdict.NotReached, verdict.toString())
    }

    @Test
    fun `a write that only a sequence longer than the short search reaches is not reached by the short search and is reached by the long one`() {
        val model = Model(Parser.parse(steppedTickets))
        val question = GateQuestion("Overwrite", "Closed", "note")
        val short = verdictOf(model, question, WitnessSearchLength.SHORT)
        assertIs<GateVerdict.NotReached>(short, short.toString())
        assertEquals(WitnessSearchLength.SHORT, short.limit)
        val long = verdictOf(model, question, WitnessSearchLength.LONG)
        assertIs<GateVerdict.Reached>(long, long.toString())
    }

    @Test
    fun `a write the prover did not ask about is left to the check`() {
        val model = loadModel(File("examples/invoice-void-frozen.velle"))
        assertEquals(GateVerdict.NotAsked, verdictOf(model, GateQuestion("ApplyIssue", "IssuedInvoice", "isIssued")))
    }

    /** A ticket is closed only after seven bumps, and a rule writes the frozen note of every ticket bumped seven times or more. */
    private val steppedTickets = """
        shape Ticket {
            bumps: integer initially 0
            note: text initially ""
        }
        shape Closed = Ticket where bumps >= 7 {
            frozen note
        }
        transient act Open { title: text }
        rule ApplyOpen when Open { Ticket from { } }
        transient act Bump { ticket: one Ticket }
        rule ApplyBump when Bump { ticket.bumps = ticket.bumps + 1 }
        rule Overwrite when (Ticket where bumps >= 7) { note = "late" }
    """.trimIndent()
}
