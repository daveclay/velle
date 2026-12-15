package velle.conditionsolver.tableau

import velle.conditionsolver.conditions.Conditions
import velle.conditionsolver.loadModel
import velle.conditionsolver.map.RefusalReport
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import velle.Model
import velle.Parser

/** The refused inputs of a finding, described as conditions. A case counts only when the independent evaluator confirmed a concrete state built from the case. */
class RefusedCasesTest {
    private fun fileRun(path: String): SpecRefusals =
        Refusals(Conditions(loadModel(File(path)), readHeld = true), witness = null).run("test")

    private fun specRun(spec: String): SpecRefusals =
        Refusals(Conditions(Model(Parser.parse(spec.trimIndent())), readHeld = true), witness = null).run("test")

    private fun casesOf(specRefusals: SpecRefusals, rule: String, constraintPrefix: String): RefusedCases =
        assertNotNull(specRefusals.findings.single { it.rule == rule && it.constraint.startsWith(constraintPrefix) }.refusedCases)

    @Test
    fun `the handover of the original moderation spec is refused when the successor is the departing seller or another payout names the departing seller`() {
        val refusedCases = casesOf(fileRun("../examples/moderation/moderation.velle"), "ApplyHandOver", "required reference Payout.seller")
        assertEquals(
            listOf("this.departing is the same record as this.successor", "an existing Payout has this.departing as its seller and is a different record from this.payout"),
            refusedCases.cases,
        )
        assertTrue(refusedCases.complete, refusedCases.why)
    }

    @Test
    fun `the handover of the mutant is refused when any payout names the departing seller`() {
        val refusedCases = casesOf(fileRun("src/test/resources/conditionsolver/mutants/moderation/mod-handover-write-dropped.velle"), "ApplyHandOver", "required reference Payout.seller")
        assertEquals(listOf("an existing Payout has this.departing as its seller"), refusedCases.cases)
        assertTrue(refusedCases.complete, refusedCases.why)
    }

    @Test
    fun `the flipped booking constraint is refused for an existing standing booking at or below the new slot, and for one at or above it`() {
        val refusedCases = casesOf(fileRun("src/test/resources/conditionsolver/mutants/bookings/bk-slot-compare-flipped.velle"), "Book", "1:")
        assertEquals(listOf("an existing StandingBooking has a slot at or below this.slot", "an existing StandingBooking has a slot at or above this.slot"), refusedCases.cases)
        assertTrue(refusedCases.complete, refusedCases.why)
    }

    private val many = """
        transient act Make { a: integer
                             b: integer
                             c: integer
                             d: integer
                             e: integer
                             f: integer }
        shape Item { a: integer
                     b: integer
                     c: integer
                     d: integer
                     e: integer
                     f: integer }
        rule MakeItem when Make { Item from { a: a, b: b, c: c, d: d, e: e, f: f } }
        never (Item where a > 0 or b > 0 or c > 0 or d > 0 or e > 0 or f > 0)
    """

    @Test
    fun `a finding with many cases lists them all in the data, and the report shows four and counts the rest`() {
        val specRefusals = specRun(many)
        val finding = specRefusals.findings.single { it.constraint.startsWith("1:") }
        val refusedCases = assertNotNull(finding.refusedCases)
        assertTrue(refusedCases.cases.size >= 6, refusedCases.cases.toString())
        val report = RefusalReport.markdown(specRefusals, allInputs = true)
        assertEquals(4, report.lines().count { it.startsWith("  - refused when ") })
        assertTrue("  - and ${refusedCases.cases.size - 4} more cases" in report, report)
    }

    @Test
    fun `the report says exactly only for a complete list and for example otherwise`() {
        val complete = RefusalReport.markdown(fileRun("src/test/resources/conditionsolver/mutants/moderation/mod-handover-write-dropped.velle"), allInputs = true)
        assertTrue("refused exactly when one of these holds" in complete, complete)
        val base = fileRun("src/test/resources/conditionsolver/mutants/moderation/mod-handover-write-dropped.velle")
        val cut = base.copy(findings = base.findings.map { finding -> finding.refusedCases?.let { finding.copy(refusedCases = it.copy(complete = false, why = "more than 12 cases")) } ?: finding })
        val partial = RefusalReport.markdown(cut, allInputs = true)
        assertTrue("for example" in partial && "refused exactly when" !in partial, partial)
        assertTrue("more than 12 cases" in partial, partial)
    }

    @Test
    fun `a case that the evaluator did not confirm is counted and never printed`() {
        // A case that fails the evaluator cannot be built from a spec that the tableau reads correctly, because the tableau and the evaluator agree on every spec of this project
        // (the cross-check shows no disagreement). So the test sets the field by hand and checks what the report does with it.
        val base = fileRun("src/test/resources/conditionsolver/mutants/moderation/mod-handover-write-dropped.velle")
        val rejected = base.copy(findings = base.findings.map { finding -> finding.refusedCases?.let { finding.copy(refusedCases = it.copy(complete = false, unconfirmed = 2)) } ?: finding })
        val report = RefusalReport.markdown(rejected, allInputs = true)
        assertTrue("2 further cases were left out, because the evaluator did not confirm them." in report, report)
        assertTrue("refused exactly when" !in report)
    }

    @Test
    fun `describing the cases never changes the kind of a finding`() {
        val kinds = { withCases: Boolean ->
            val checker = Refusals(Conditions(loadModel(File("../examples/moderation/moderation.velle")), readHeld = true), witness = null).also { it.withCases = withCases }
            checker.run("test").findings.map { Triple(it.rule, it.constraint, it.kind) }
        }
        assertEquals(kinds(false), kinds(true))
    }
}
