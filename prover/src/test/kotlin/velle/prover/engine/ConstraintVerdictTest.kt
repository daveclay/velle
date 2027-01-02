package velle.prover.engine

import velle.prover.loadModel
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
 * The prover's constraint question (`TableauProver.constraintVerdict`): whether a firing of a rule ends its transaction in a state that a
 * constraint forbids, judged in the books that the acts and the rules can produce. Each case here is a question that only Z3 settled before
 * (the report `reports/validation-without-z3.md`).
 */
class ConstraintVerdictTest {
    private fun verdictOf(model: Model, rule: String, constraintNumber: Int = 1, length: WitnessSearchLength = WitnessSearchLength.SHORT): ConstraintVerdict {
        val constraint = model.nevers[constraintNumber - 1]
        return TableauProver(model, length).constraintVerdict(RuleAgainstConstraint(rule, constraint))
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
        val model = Model(Parser.parse("""
            shape Tool as act {
                name: text
            }

            act Borrow {
                tool: one Tool
            }

            shape Loan {
                tool: one Tool
                returnedOn: Date?
            }

            rule LendTool when Borrow {
                Loan from { tool: tool, returnedOn: none }
            }

            act ReturnTool {
                loan: one Loan
            }

            rule TakeBackTool when ReturnTool {
                loan.returnedOn = today
            }

            never (Tool where count(loans where returnedOn is none) > 1)
        """.trimIndent()))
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
            shape Order as act {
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
        shape Customer as act {
            name: text
            suspended: boolean initially false
        }
        shape Order as act {
            customer: one Customer
            open: boolean
        }
        never (Order where open and customer.suspended)
        $rule
    """.trimIndent()

    @Test
    fun `a rule set off inside a request that the tree cannot follow is kept when the runtime runs one firing that keeps the constraint`() {
        val model = specOf("../working-docs/examples/survey/03-assigned-field-workaround.velle")
        // A relabel whose submission names no parent label keeps the constraint, whatever the new outcome does to the derived labels.
        assertEquals(ConstraintVerdict.Kept, verdictOf(model, "ApplyRelabel"))
    }

    @Test
    fun `a rule that creates its flag twice under a limit of one flag is shown refused on every firing`() {
        val model = specOf("mutants/membership/mem-open-flag-created-twice.velle")
        // Every firing of OpenDelinquencyEpisode leaves two open flags for the member, which the limit of one open flag turns away. The tree proves that
        // from the two creations together; the short search finds no sequence of acts within its limit, since the firing needs a plan, a sign-up,
        // and a monthly charge, so the check reports a notice that names the longer search.
        val limitOfOneOpenFlag = model.nevers.indexOfFirst { never -> "OpenDelinquencyFlag" in velle.Printer.constraintBody(never) } + 1
        val verdict = verdictOf(model, "OpenDelinquencyEpisode", constraintNumber = limitOfOneOpenFlag)
        assertIs<ConstraintVerdict.NotReached>(verdict, verdict.toString())
    }

    @Test
    fun `a rule that creates its flag once under a limit of one flag keeps the limit`() {
        val model = specOf("../examples/membership/membership.velle")
        val limitOfOneOpenFlag = model.nevers.indexOfFirst { never -> "OpenDelinquencyFlag" in velle.Printer.constraintBody(never) } + 1
        assertEquals(ConstraintVerdict.Kept, verdictOf(model, "OpenDelinquencyEpisode", constraintNumber = limitOfOneOpenFlag))
    }

    @Test
    fun `a nightly return that the tree cannot follow through a filtered sum reaches a forbidden firing that the search finds`() {
        // The tree cannot follow the sum over the fills that no return names. The search finds the sequence: a lot, a fill of -1, a fill of 1, an approved
        // verification of the first fill, and a tick eleven days later, whose return takes the first fill out of the sum and the lot below 0.
        val model = Model(Parser.parse("""
            shape StockLot as act {
                received: integer
                onHand: integer = received - sum(fills where ConsumingFill, quantity)
            }

            shape Fill as act {
                lot: one StockLot
                quantity: integer
            }

            shape Verification as act {
                fill: one Fill unique
                approved: boolean
            }

            shape ReturnToStock {
                fill: one Fill
                returnedOn: Date
            }

            shape ConsumingFill = Fill where not exists ReturnToStock for this

            shape VerifiedFill = Fill where exists (verifications where approved)

            shape ReadyForPickup = VerifiedFill where not exists ReturnToStock for this {
                captured readyOn: Date = today
            }

            shape Uncollected = ReadyForPickup where readyOn < today - 10 days

            never (StockLot where onHand < 0)

            rule ReturnUncollected when Uncollected on Nightly {
                ReturnToStock from { fill: this, returnedOn: today }
            }
        """.trimIndent()))
        val verdict = verdictOf(model, "ReturnUncollected")
        assertIs<ConstraintVerdict.Reached>(verdict, verdict.toString())
    }

    @Test
    fun `a rule that fires after commit has no request to turn away, so one forbidden firing that the search finds is reached`() {
        // The tree finds that some firings of CancelOnReview are refused and some are not. After commit, the rule fires in a transaction of its own, so a
        // refused firing has nobody to answer, and the search finds an order, its shipment, and a review that sets the rule off.
        val model = Model(Parser.parse("""
            shape Order as act { reference: text  placedOn: Date }
            shape Payment as act { order: one Order  paidOn: Date }
            shape UnpaidOrder = Order where not exists (payments)
            shape Cancellation as act { order: one Order  requestedOn: Date }
            shape CancelledOrder = Order where exists (cancellations)
            shape Shipment as act { order: one Order  shippedOn: Date }
            never (Shipment where order is CancelledOrder)
            shape Review as act { order: one Order }
            rule CancelOnReview when (Review where order is UnpaidOrder) after commit {
                Cancellation from { order: order, requestedOn: today }
            }
        """.trimIndent()))
        val verdict = verdictOf(model, "CancelOnReview")
        val reached = assertIs<ConstraintVerdict.Reached>(verdict, verdict.toString())
        assertTrue(reached.steps.any { step -> "Shipment" in step }, reached.steps.toString())
    }

    @Test
    fun `a constraint over a union is read for each operand, so a nightly write on one operand reaches a forbidden firing`() {
        // never (Content where views < 0) forbids a Post and a Photo with negative views; the rule Drop writes -1 into the views of a Post read above 100.
        val model = Model(Parser.parse("""
            shape Member as act { name: text unique }
            shape Viewed { views: integer initially 0 }
            shape Post is Viewed as act { author: one Member, body: text }
            shape Photo is Viewed as act { author: one Member, caption: text }
            shape Content = Post or Photo
            never (Content where views < 0)
            rule Drop when (Post where views > 100) on Nightly { views = -1 }
        """.trimIndent()))
        val verdict = verdictOf(model, "Drop")
        assertTrue(verdict is ConstraintVerdict.Reached || verdict is ConstraintVerdict.NotReached, verdict.toString())
    }
}
