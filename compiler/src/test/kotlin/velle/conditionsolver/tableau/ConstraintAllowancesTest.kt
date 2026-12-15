package velle.conditionsolver.tableau

import velle.conditionsolver.conditions.Conditions
import velle.conditionsolver.loadModel
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import velle.Model
import velle.Parser

/**
 * The advisory that says what a constraint allows. The advisory looks at the prohibitions themselves: it says "allows at most one S at a time" or "forbids every S" when the spelling
 * of a constraint hides such a limit, and stays quiet when the spec says the limit in plain words.
 */
class ConstraintAllowancesTest {
    private fun allowances(spec: String): List<ConstraintAllowance> =
        Refusals(Conditions(Model(Parser.parse(spec.trimIndent())), readHeld = true), witness = null).run("test").allowances

    private fun sentences(spec: String) = allowances(spec).map { it.sentence }

    private fun fileSentences(path: String): List<String> =
        Refusals(Conditions(loadModel(File(path)), readHeld = true), witness = null).run("test").allowances.map { it.sentence }

    @Test
    fun `a comparison that lets only one record stand alone is reported as at most one`() {
        val spec = """
            shape Slot { at: integer }
            never (Slot where exists (Slot as other where other.at <= this.at and not (other == this)))
        """
        assertEquals(listOf("Constraint 1 allows at most one Slot at a time."), sentences(spec))
    }

    @Test
    fun `the same constraint with an equality leaves room for many records and draws no advisory`() {
        val spec = """
            shape Slot { at: integer }
            never (Slot where exists (Slot as other where other.at == this.at and not (other == this)))
        """
        assertEquals(emptyList(), sentences(spec))
    }

    @Test
    fun `a constraint that no record can meet is reported as forbidding every record`() {
        val spec = """
            shape Item { qty: integer }
            never (Item where qty > 0 or qty <= 0)
        """
        assertEquals(listOf("Constraint 1 forbids every Item."), sentences(spec))
    }

    @Test
    fun `two constraints that only together forbid every record are named together`() {
        val spec = """
            shape Item { qty: integer }
            never (Item where qty > 0)
            never (Item where qty <= 0)
        """
        val found = allowances(spec)
        assertEquals(listOf("Constraints 1, 2 together forbid every Item."), found.map { it.sentence })
        assertEquals(listOf(1, 2), found.single().causes)
    }

    @Test
    fun `a limit that the spec states with a count is not reported`() {
        val spec = """
            shape Config { name: text }
            never (Config where count(Config) > 1)
        """
        assertEquals(emptyList(), sentences(spec))
    }

    @Test
    fun `a per-shape cap that asks for another record is not reported`() {
        val spec = """
            shape Config { name: text }
            never (Config where exists (Config as other where not (other == this)))
        """
        assertEquals(emptyList(), sentences(spec))
    }

    @Test
    fun `a bare never over a refinement is not reported as forbidding every record`() {
        val spec = """
            shape Member { referredBy: Member? }
            shape SelfReferral = Member where referredBy is some and referredBy == this
            never SelfReferral
        """
        assertEquals(emptyList(), sentences(spec))
    }

    @Test
    fun `the flipped comparison of the bookings mutant is reported, and the original bookings spec is quiet`() {
        assertEquals(listOf("Constraint 1 allows at most one StandingBooking at a time."), fileSentences("src/test/resources/conditionsolver/mutants/bookings/bk-slot-compare-flipped.velle"))
        assertEquals(emptyList(), fileSentences("../examples/bookings/bookings.velle"))
    }

    @Test
    fun `an advisory never changes the kind of a finding`() {
        val specRefusals = Refusals(Conditions(loadModel(File("src/test/resources/conditionsolver/mutants/bookings/bk-slot-compare-flipped.velle")), readHeld = true), witness = null).run("test")
        assertTrue(specRefusals.allowances.isNotEmpty())
        // The finding for Book against constraint 1 is the same neutral finding as in the original spec.
        assertEquals(RefusalKind.REFUSED_AT_END, specRefusals.findings.single { it.rule == "Book" && it.constraint.startsWith("1:") }.kind)
    }
}
