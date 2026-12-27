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

    @Test
    fun `a rule set off inside a request that writes a field the constraint reads through another record follows the tree to its end`() {
        val model = specOf("examples/permit-quota-boundary.velle")
        // An entry that takes its permit over the quota sets Suspend off in the same transaction, and the suspended permit leaves the entry forbidden.
        assertEquals(ConstraintVerdict.SomeFiringsRefused, verdictOf(model, "Suspend", constraintNumber = 4))
        assertEquals(ConstraintVerdict.Kept, verdictOf(model, "Reinstate", constraintNumber = 4))
    }

    @Test
    fun `a write of a field that the constraint reads inside a collection is followed`() {
        val model = specOf("../working-docs/examples/survey/73-after-handling-count-over-tool-workaround.velle")
        // Returning a loan only takes the loan out of the tool's open loans, so the count of open loans cannot grow.
        assertEquals(ConstraintVerdict.Kept, verdictOf(model, "TakeBackTool"))
    }

    @Test
    fun `a nightly delete of a record that the constraint reads as a collection reaches a forbidden firing`() {
        val model = specOf("../compiler/src/test/resources/diagnostics/V26-nightly-delete-forbidden.velle")
        val verdict = verdictOf(model, "DropDisputed")
        val reached = assertIs<ConstraintVerdict.Reached>(verdict, verdict.toString())
        assertTrue(reached.steps.any { step -> "Dispute" in step }, reached.steps.toString())
    }

    @Test
    fun `a nightly delete of a record that the constraint reads as a collection is kept when another record stays in the collection`() {
        val model = Model(Parser.parse("""
            act Order {
                shipped: boolean
            }
            shape Payment {
                order: one Order
                disputed: boolean
            }
            never (Order where shipped and not exists Payment for this)
            rule DropDisputed when (Payment where disputed and count(order.payments) > 1) on Nightly {
                delete this
            }
        """.trimIndent()))
        assertEquals(ConstraintVerdict.Kept, verdictOf(model, "DropDisputed"))
    }

    @Test
    fun `a rule that fires when a record leaves its condition is followed through the tree`() {
        val model = specOf("../working-docs/examples/survey/43-advisory-names-oq-tag-accepted.velle")
        // Resolving the open flag only takes the flag out of the member's open flags, so the count of open flags cannot grow.
        val verdict = verdictOf(model, "ResolveFlag")
        assertEquals(ConstraintVerdict.Kept, verdict, verdict.toString())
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
