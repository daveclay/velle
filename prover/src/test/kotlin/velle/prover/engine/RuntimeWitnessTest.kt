package velle.prover.engine

import velle.prover.tableau.FieldValues
import velle.prover.conditions.Conditions
import velle.prover.loadModel
import velle.prover.tableau.ExNumber
import velle.prover.tableau.Example
import velle.prover.tableau.ExampleRecord
import velle.prover.tableau.GateAnswer
import velle.prover.tableau.RefusalKind
import velle.prover.tableau.Refusals
import velle.prover.tableau.WitnessBounds
import velle.prover.tableau.WitnessResult
import velle.prover.tableau.WitnessSearch
import velle.prover.tableau.WitnessStep
import velle.prover.tableau.WitnessTarget
import velle.prover.tableau.report
import java.io.File
import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import velle.Model
import velle.Parser

/**
 * The runtime's check of a witness (`RuntimeWitness.kt`): a witness that the search found is shown only when Velle's runtime runs every step to the
 * records the search said, and refuses the final transaction as the finding expects.
 */
class RuntimeWitnessTest {
    private val gadgets = """
        shape Gadget { weight: integer }
        never (Gadget where weight < 0)
        act Use { gadget: one Gadget }
        rule Apply when Use { gadget.weight = gadget.weight - 1 }
    """.trimIndent()

    private fun witnessOfTheGadgets(): Pair<Model, WitnessResult.Found> {
        val model = Model(Parser.parse(gadgets))
        val target = WitnessTarget.forFinding("Apply", "1: never (Gadget where weight < 0)", scheduled = false)
        val result = WitnessSearch(Conditions(model), WitnessBounds(maxSteps = 8, millis = 8_000)).search(target, null, scheduled = false)
        return model to assertIs<WitnessResult.Found>(result, result.report())
    }

    @Test
    fun `the runtime confirms a seed and an act that the constraint refuses`() {
        val (model, found) = witnessOfTheGadgets()
        assertEquals(RuntimeConfirmation.Confirmed, RuntimeWitness(model).confirm(found, ExpectedRefusal.ByConstraint("Apply", 1)))
    }

    @Test
    fun `the runtime does not confirm a final step that another constraint is expected to refuse`() {
        val (model, found) = witnessOfTheGadgets()
        val answer = RuntimeWitness(model).confirm(found, ExpectedRefusal.ByConstraint("Apply", 2))
        assertIs<RuntimeConfirmation.NotConfirmed>(answer)
        assertTrue("another constraint" in answer.why, answer.why)
    }

    @Test
    fun `the runtime does not confirm a step whose records differ from what the step leaves in the runtime`() {
        val (model, found) = witnessOfTheGadgets()
        val firstStep = found.steps.first()
        val gadget = firstStep.state.records.single { record -> record.shape == "Gadget" }
        val wrongGadget = ExampleRecord(gadget.id, gadget.shape, gadget.label, FieldValues(mapOf("weight" to ExNumber(BigDecimal(77), true))))
        val wrongState = Example(firstStep.state.records.map { record -> if (record.id == gadget.id) wrongGadget else record }, firstStep.state.now, firstStep.state.today)
        val tampered = found.copy(steps = listOf(WitnessStep(firstStep.text, wrongState, firstStep.move)) + found.steps.drop(1))
        val answer = RuntimeWitness(model).confirm(tampered, ExpectedRefusal.ByConstraint("Apply", 1))
        assertIs<RuntimeConfirmation.NotConfirmed>(answer)
        assertTrue(answer.why.startsWith("step 1"), answer.why)
    }

    @Test
    fun `the runtime confirms the scheduled witness of mem-flag-offbyone`() {
        val model = loadModel(File("mutants/membership/mem-flag-offbyone.velle"))
        val conditions = Conditions(model, readHeld = true)
        val finding = Refusals(conditions, witness = null).run("mem-flag-offbyone").findings.single { finding -> finding.rule == "ApplyCharge" && finding.kind == RefusalKind.SCHEDULED_ERROR }
        val target = WitnessTarget.forFinding(finding.rule, finding.constraint, scheduled = true)
        val result = WitnessSearch(conditions, WitnessBounds(maxSteps = 8, millis = 8_000)).search(target, finding.witnessExample, scheduled = true)
        val found = assertIs<WitnessResult.Found>(result, result.report())
        val constraintNumber = finding.constraint.substringBefore(":").trim().toInt()
        assertEquals(RuntimeConfirmation.Confirmed, RuntimeWitness(model).confirm(found, ExpectedRefusal.ByConstraint("ApplyCharge", constraintNumber)), found.report())
    }

    @Test
    fun `the runtime stops the sweep of mod-sweep-all-listings at the gate of the refinement that keeps a published listing`() {
        val model = loadModel(File("mutants/moderation/mod-sweep-all-listings.velle"))
        val gate = Refusals(Conditions(model, readHeld = true), WitnessBounds(millis = 6_000)).run("mod-sweep-all-listings").gates
            .single { finding -> finding.answer == GateAnswer.ERROR }
        val found = assertIs<WitnessResult.Found>(gate.search)
        assertEquals(RuntimeConfirmation.Confirmed, RuntimeWitness(model).confirm(found, ExpectedRefusal.ByGate(gate.refinement)), found.report())
        val otherGate = RuntimeWitness(model).confirm(found, ExpectedRefusal.ByGate("NoSuchRefinement"))
        assertIs<RuntimeConfirmation.NotConfirmed>(otherGate)
    }

    @Test
    fun `the search reaches a firing of a rule in the exit form on a schedule, and the runtime confirms the tick from the schedule's previous tick`() {
        // the runtime fires `when leaving Active on Daily` for an order that was active at the schedule's previous tick and is not now (TickRunner.subjectsOf)
        val model = Model(Parser.parse("""
            shape Order as act { dueOn: Date  paid: boolean  expired: boolean initially false }
            shape Active = Order where dueOn >= today
            rule Expire when leaving Active on Daily { expired = true }
            never (Order where expired and paid)
        """.trimIndent()))
        val target = WitnessTarget.forFinding("Expire", "1: never (Order where expired and paid)", scheduled = true)
        val result = WitnessSearch(Conditions(model), WitnessBounds(maxSteps = 6, millis = 8_000)).search(target, null, scheduled = true, targetRule = "Expire")
        val found = assertIs<WitnessResult.Found>(result, result.report())
        assertEquals(RuntimeConfirmation.Confirmed, RuntimeWitness(model).confirm(found, ExpectedRefusal.ByConstraint("Expire", 1)), found.report())
    }

    @Test
    fun `the search runs a rule that adds a record to a field of many records, and the runtime confirms the field step by step`() {
        val model = Model(Parser.parse("""
            shape Ingredient as act { name: text }
            shape Patient as act { name: text  allergies: many Ingredient }
            act AddAllergy { patient: one Patient  ingredient: one Ingredient }
            rule ApplyAllergy when AddAllergy { this.patient.allergies = this.patient.allergies + this.ingredient }
            never (Patient where count(allergies) > 1)
        """.trimIndent()))
        val target = WitnessTarget.forFinding("ApplyAllergy", "1: never (Patient where count(allergies) > 1)", scheduled = false)
        val result = WitnessSearch(Conditions(model), WitnessBounds(maxSteps = 6, millis = 8_000)).search(target, null, scheduled = false, targetRule = "ApplyAllergy")
        val found = assertIs<WitnessResult.Found>(result, result.report())
        assertTrue(found.steps.any { step -> step.state.records.any { record -> record.many["allergies"].orEmpty().size == 1 } }, found.report())
        assertEquals(RuntimeConfirmation.Confirmed, RuntimeWitness(model).confirm(found, ExpectedRefusal.ByConstraint("ApplyAllergy", 1)), found.report())
    }
}
