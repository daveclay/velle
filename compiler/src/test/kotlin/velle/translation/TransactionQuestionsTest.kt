package velle.translation

import velle.Model
import velle.Parser
import velle.solver.Solver
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * What the solver says of an act's whole transaction, through the translation of the act's commit and each rule's
 * body as steps in a row (checks.md V41).
 */
class TransactionQuestionsTest {

    private fun orders(prohibition: String) = """
        act Order { total: decimal }

        act Payment {
            order: one Order
            amount: decimal
        }

        shape Approval { order: one Order }

        shape Shipment { order: one Order }

        shape ApprovedOrder = Order where exists Approval for this

        rule Approve when Order {
            Approval from { order: this }
        }

        rule Ship when ApprovedOrder {
            Shipment from { order: this }
        }

        $prohibition
    """.trimIndent()

    private fun verdict(spec: String, act: String, rules: List<String>): TransactionVerdict {
        val model = Model(Parser.parse(spec))
        val asked = TransactionAsked(act, rules.map { name -> model.rules.getValue(name) }, model.nevers.single(), heldBefore = model.nevers, checkedAtTheActsCommit = emptyList())
        return Solver.forOneQuestion().use { solver -> TransactionQuestions(model, solver).firingsAgainstTheProhibition(asked).verdict }
    }

    @Test
    fun `an order approved and then shipped at its own commit is always left shipped and unpaid`() {
        val spec = orders("never (Order where exists Shipment for this and not exists Payment for this)")
        assertEquals(TransactionVerdict.ALWAYS_LEAVES_A_FORBIDDEN_RECORD, verdict(spec, "Order", listOf("Approve", "Ship")))
    }

    @Test
    fun `an order approved and then shipped can keep a prohibition that reads the order's own total`() {
        val spec = orders("never (Order where exists Shipment for this and total > 1000)")
        assertEquals(TransactionVerdict.CAN_KEEP_THE_PROHIBITION, verdict(spec, "Order", listOf("Approve", "Ship")))
    }

    @Test
    fun `an order is never shipped before it is approved`() {
        val spec = orders("never (Order where exists Shipment for this and not exists Payment for this)")
        assertEquals(TransactionVerdict.NEVER_HAPPENS, verdict(spec, "Order", listOf("Ship")))
    }

    @Test
    fun `a payment for a stored order sets off neither rule`() {
        val spec = orders("never (Order where exists Shipment for this and not exists Payment for this)")
        assertEquals(TransactionVerdict.NEVER_HAPPENS, verdict(spec, "Payment", listOf("Approve", "Ship")))
    }
}
