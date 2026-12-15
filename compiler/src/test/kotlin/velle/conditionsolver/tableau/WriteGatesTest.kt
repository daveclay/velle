package velle.conditionsolver.tableau

import velle.conditionsolver.conditions.Conditions
import velle.conditionsolver.loadModel
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import velle.Model
import velle.Parser

/**
 * Tests of the checks for `undeletable` and `frozen` (see WriteGates.kt). A rule that can delete a member of an undeletable refinement, or write a frozen field of a
 * member of the refinement that freezes the field, is an error when the witness search finds a sequence of transactions from empty books that reaches such a firing.
 */
class WriteGatesTest {
    private fun file(path: String) = Conditions(loadModel(File(path)), readHeld = true)
    private fun inline(spec: String) = Conditions(Model(Parser.parse(spec.trimIndent())))
    private fun gatesOf(conditions: Conditions, name: String) = Refusals(conditions, WitnessBounds(millis = 6_000)).run(name).gates

    @Test
    fun `the mutant of the moderation sweep is caught as an error with a witness`() {
        val gates = gatesOf(file("src/test/resources/conditionsolver/mutants/moderation/mod-sweep-all-listings.velle"), "mod-sweep-all-listings")
        val errors = gates.filter { it.answer == GateAnswer.ERROR }
        assertEquals(listOf("SweepOrphanedDrafts"), errors.map { it.rule }, gates.toString())
        val found = assertIs<WitnessResult.Found>(errors.single().search)
        val words = (found.steps.map { it.text } + found.finalStep).joinToString("\n")
        // A seller, a published listing, and the closing of the seller, which sets off the sweep (the act Listing carries isDraft as an input, so no separate publication is needed).
        val order = listOf("act Seller", "act Listing", "act CloseAccount").map { words.indexOf(it) }
        assertTrue(order.all { it >= 0 } && order == order.sorted(), words)
        // The act CloseAccount sets off the sweep, and the sweep deletes a listing that is published.
        assertTrue(found.finalRun.contains("SweepOrphanedDrafts"), found.finalRun)
    }

    @Test
    fun `the original moderation spec stays quiet`() {
        val gates = gatesOf(file("../examples/moderation/moderation.velle"), "moderation")
        assertTrue(gates.isNotEmpty())
        assertTrue(gates.all { it.answer == GateAnswer.SAFE }, gates.filter { it.answer != GateAnswer.SAFE }.toString())
    }

    @Test
    fun `the listing example is not an error, because no rejected listing can be published`() {
        val gates = gatesOf(file("src/test/resources/conditionsolver/examples/listing-rejected-sweep.velle"), "listing-rejected-sweep")
        val sweep = gates.single { it.rule == "SweepRejected" }
        // The rules keep the fact "a rejected listing is not published", and the checker proves the fact by induction, so the sweep is safe.
        assertEquals(GateAnswer.SAFE, sweep.answer, sweep.reason)
        assertTrue(gates.none { it.answer == GateAnswer.ERROR })
    }

    @Test
    fun `the frozen example is not an error either`() {
        val gates = gatesOf(file("src/test/resources/conditionsolver/examples/invoice-void-frozen.velle"), "invoice-void-frozen")
        assertTrue(gates.none { it.answer == GateAnswer.ERROR }, gates.toString())
        assertEquals(GateAnswer.SAFE, gates.single { it.rule == "ZeroVoided" }.answer)
    }

    private val invoices = """
        shape Invoice {
            total: integer initially 0
            note: text initially ""
            isIssued: boolean initially false
        }
        shape IssuedInvoice = Invoice where isIssued {
            frozen total
        }
        transient act Draw { total: integer }
        rule ApplyDraw when Draw { Invoice from { total: total } }
        transient act Issue { invoice: one Invoice }
        rule ApplyIssue when Issue { invoice.isIssued = true }
    """

    @Test
    fun `a rule that writes a frozen field of an issued invoice is caught as an error`() {
        val spec = inline(invoices + """
            transient act Adjust { invoice: one Invoice
                total: integer }
            rule ApplyAdjust when Adjust { invoice.total = total }
        """)
        val gates = gatesOf(spec, "frozen-caught")
        val adjust = gates.single { it.rule == "ApplyAdjust" }
        assertEquals(GateAnswer.ERROR, adjust.answer, adjust.reason)
        assertEquals("total", adjust.field)
        assertIs<WitnessResult.Found>(adjust.search)
    }

    @Test
    fun `a rule that writes a frozen field only before the invoice is issued is quiet, and a field that is not frozen is not asked about`() {
        val spec = inline(invoices + """
            transient act Adjust { invoice: one Invoice
                total: integer }
            rule ApplyAdjust when (Adjust where not invoice.isIssued) { invoice.total = total }
            transient act Annotate { invoice: one Invoice
                note: text }
            rule ApplyAnnotate when Annotate { invoice.note = note }
        """)
        val gates = gatesOf(spec, "frozen-quiet")
        assertEquals(listOf("ApplyAdjust"), gates.map { it.rule }, gates.toString())
        assertEquals(GateAnswer.SAFE, gates.single().answer)
    }

    @Test
    fun `a bare frozen locks every stored field`() {
        val spec = inline("""
            shape Invoice {
                total: integer initially 0
                note: text initially ""
                isIssued: boolean initially false
            }
            shape IssuedInvoice = Invoice where isIssued { frozen }
            transient act Draw { total: integer }
            rule ApplyDraw when Draw { Invoice from { total: total } }
            transient act Issue { invoice: one Invoice }
            rule ApplyIssue when Issue { invoice.isIssued = true }
            transient act Annotate { invoice: one Invoice
                note: text }
            rule ApplyAnnotate when Annotate { invoice.note = note }
        """)
        val gates = gatesOf(spec, "bare-frozen")
        val annotate = gates.single { it.rule == "ApplyAnnotate" }
        assertEquals(GateAnswer.ERROR, annotate.answer, annotate.reason)
        assertNotNull(annotate.search)
    }
}
