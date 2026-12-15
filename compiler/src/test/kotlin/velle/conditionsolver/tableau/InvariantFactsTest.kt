package velle.conditionsolver.tableau

import org.junit.jupiter.api.Tag
import velle.conditionsolver.conditions.Conditions
import velle.conditionsolver.loadModel
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import velle.Model
import velle.Parser

/**
 * Tests of the facts that the checker proves from the rules by induction (see InvariantFacts.kt). A proven fact is used only about the books that
 * start a transaction, in the refusal analysis and in the checks of the write gates.
 */
class InvariantFactsTest {
    private fun file(path: String) = Conditions(loadModel(File(path)), readHeld = true)
    private fun inline(spec: String) = Conditions(Model(Parser.parse(spec.trimIndent())))
    private fun run(conditions: Conditions, name: String) = Refusals(conditions, witness = null).run(name)

    private val listing = File("src/test/resources/conditionsolver/examples/listing-rejected-sweep.velle").readText()

    @Test
    fun `the listing sweep is safe because a rejected listing is never published`() {
        val result = run(file("src/test/resources/conditionsolver/examples/listing-rejected-sweep.velle"), "listing")
        assertEquals(GateAnswer.SAFE, result.gates.single { it.rule == "SweepRejected" }.answer)
        assertTrue(result.facts.proven.isNotEmpty())
    }

    @Test
    fun `the frozen invoice example is safe`() {
        val result = run(file("src/test/resources/conditionsolver/examples/invoice-void-frozen.velle"), "invoice")
        assertTrue(result.gates.all { it.answer == GateAnswer.SAFE }, result.gates.toString())
    }

    @Test
    fun `the membership mutant with the open guard dropped has no finding left`() {
        val result = run(file("src/test/resources/conditionsolver/mutants/membership/mem-open-guard-dropped.velle"), "mutant")
        assertTrue(result.findings.none { it.kind != RefusalKind.SAFE }, result.findings.map { "${it.rule} ${it.kind}" }.toString())
        assertEquals(2, result.facts.proven.size)
    }

    @Test
    fun `a fact that the rules do not keep is not proven, and the finding stays`() {
        // The refusal over Publish is gone, so a rejected listing can be published and the sweep can delete a published listing.
        val spec = listing.replace("never (Publish where listing.rejected)", "")
        val result = run(inline(spec), "variant")
        assertTrue(result.facts.proven.none { it.invariant.text.contains("rejected") }, result.facts.proven.map { it.invariant.text }.toString())
        assertTrue(result.gates.single { it.rule == "SweepRejected" }.answer != GateAnswer.SAFE)
    }

    @Test
    fun `a refusal that reads the clock does not make the fact proven`() {
        val spec = listing.replace("never (Publish where listing.rejected)", "never (Publish where listing.rejected and now > now)")
        val result = run(inline(spec), "variant")
        assertTrue(result.gates.single { it.rule == "SweepRejected" }.answer != GateAnswer.SAFE)
    }

    @Tag("slow")
    @Test
    fun `an error with a witness stays an error`() {
        val conditions = file("src/test/resources/conditionsolver/mutants/membership/mem-flag-offbyone.velle")
        val result = Refusals(conditions, WitnessBounds(millis = 4_000)).run("flag-offbyone")
        val charge = result.findings.single { it.rule == "ApplyCharge" && it.kind == RefusalKind.SCHEDULED_ERROR }
        assertTrue(charge.witnessSearch is WitnessResult.Found)
    }
}
