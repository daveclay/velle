package conditionsolver.engine

import conditionsolver.loadModel
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import velle.Model
import velle.Parser
import velle.proof.ConstraintVerdict
import velle.proof.RuleAgainstConstraint
import velle.proof.WitnessSearchLength

/**
 * The prover's constraint question (`TableauConditionEngine.constraintVerdict`): whether a firing of a rule ends its transaction in a state that a
 * constraint forbids, judged in the books that the requests and the rules can produce. Each case here is a question that only Z3 settled before
 * (the report `reports/validation-without-z3.md`).
 */
class ConstraintVerdictTest {
    private fun verdictOf(model: Model, rule: String, constraintNumber: Int = 1, length: WitnessSearchLength = WitnessSearchLength.SHORT): ConstraintVerdict {
        val constraint = model.nevers[constraintNumber - 1]
        return TableauConditionEngine(model, length).constraintVerdict(RuleAgainstConstraint(rule, constraint))
    }

    private fun specOf(path: String) = loadModel(File(path))

    @Test
    fun `a nightly write of a field that the constraint reads through another record reaches a forbidden firing`() {
        val model = specOf("../compiler/src/test/resources/diagnostics/V10-nightly-assignment-reads-another-shape.velle")
        val verdict = verdictOf(model, "SuspendLate")
        val reached = assertIs<ConstraintVerdict.Reached>(verdict, verdict.toString())
        assertTrue(reached.steps.any { step -> "Order" in step }, reached.steps.toString())
    }

    @Test
    fun `a nightly write of a field that the constraint reads through another record is kept when the rule leaves the linked records alone`() {
        val model = Model(Parser.parse(customersAndOrders("rule SuspendLate when (Customer where not suspended and not exists (orders where open)) on Nightly { suspended = true }")))
        assertEquals(ConstraintVerdict.Kept, verdictOf(model, "SuspendLate"))
    }

    private fun customersAndOrders(rule: String) = """
        act Customer {
            name: text
            suspended: boolean initially false
        }
        act Order {
            customer: one Customer
            open: boolean
        }
        never (Order where open and customer.suspended)
        $rule
    """.trimIndent()
}
