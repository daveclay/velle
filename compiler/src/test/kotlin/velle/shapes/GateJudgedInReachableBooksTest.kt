package velle.shapes

import velle.*
import velle.proof.Provers
import velle.proof.WitnessSearchLength
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * V5 (a rule touches a record that it may not touch: a write to a frozen field) and V27 (the same check for a delete of
 * an undeletable record) judge a gate in the books that the requests and the rules can produce. The spec is refused
 * when a sequence of requests from an empty system leads to a firing that meets a member. When the prover finds such a
 * firing only in books that no sequence it tried leads to, the spec compiles with a notice that names the limit and
 * the switch that searches longer.
 */
class GateJudgedInReachableBooksTest {

    /** A ticket closes after seven bumps, and a rule [writes] when a ticket has been bumped seven times. */
    private fun tickets(writes: String, gate: String) = """
        shape Ticket {
            bumps: integer initially 0
            note: text initially ""
        }
        shape Closed = Ticket where bumps >= 7 {
            $gate
        }
        transient act Open { title: text }
        rule ApplyOpen when Open { Ticket from { } }
        transient act Bump { ticket: one Ticket }
        rule ApplyBump when Bump { ticket.bumps = ticket.bumps + 1 }
        rule Late when (Ticket where bumps >= 7) { $writes }
    """.trimIndent()

    private val frozenNote = tickets("note = \"late\"", "frozen note")
    private val undeletableTicket = tickets("delete this", "undeletable")

    private fun codes(diagnostics: List<Diagnostic>, code: String) = diagnostics.filter { diagnostic -> diagnostic.code == code }

    @Test
    fun `V5 - a write that only a sequence of eight steps reaches is a notice under the short search`() {
        assertTrue(codes(Validator.validate(frozenNote), "V5").isEmpty(), "${Validator.validate(frozenNote)}")
        assertEquals(
            listOf("rule 'Late' writes Ticket.note, frozen while a member of 'Closed'. The compiler found records for which the rule " +
                "writes one that is a member, but no sequence of requests and ticks of up to 6 steps from an empty system that it tried " +
                "leads to them, so the spec compiles. The records were a Ticket with bumps 7. The compiler did not try these records in a " +
                "running system, because the rule 'Late' fires when the rules of a request move a record into its condition, and the records " +
                "do not say which request. `velle validate --search-longer` tries longer sequences."),
            codes(Validator.notices(frozenNote), "V5").map { notice -> notice.message },
        )
    }

    @Test
    fun `V5 - the longer search finds the eight steps and refuses the spec`() {
        val refused = Provers.searching(WitnessSearchLength.LONG) { codes(Validator.validate(frozenNote), "V5") }
        assertEquals(1, refused.size, "$refused")
        assertTrue("(8) a Bump request with ticket the Ticket from step 1" in refused.single().message, refused.single().message)
    }

    @Test
    fun `V27 - a delete that only a sequence of eight steps reaches is a notice under the short search`() {
        assertTrue(codes(Validator.validate(undeletableTicket), "V27").isEmpty(), "${Validator.validate(undeletableTicket)}")
        assertEquals(1, codes(Validator.notices(undeletableTicket), "V27").size, "${Validator.notices(undeletableTicket)}")
    }

    @Test
    fun `V27 - a sweep of rejected listings compiles, because no request publishes a rejected listing or rejects a published one`() {
        val listings = """
            shape Listing {
                title: text
                isDraft: boolean initially true
                rejected: boolean initially false
            }
            shape PublishedListing = Listing where not isDraft {
                undeletable
            }
            transient act OpenListing { title: text }
            rule ApplyOpen when OpenListing { Listing from { title: title } }
            transient act Reject { listing: one Listing }
            never (Reject where not listing.isDraft)
            rule ApplyReject when Reject { listing.rejected = true }
            transient act Publish { listing: one Listing }
            never (Publish where listing.rejected)
            rule ApplyPublish when Publish { listing.isDraft = false }
            rule SweepRejected when (Listing where rejected) { delete this }
        """.trimIndent()
        assertEquals(emptyList(), codes(Validator.validate(listings), "V27") + codes(Validator.notices(listings), "V27"))
    }
}
