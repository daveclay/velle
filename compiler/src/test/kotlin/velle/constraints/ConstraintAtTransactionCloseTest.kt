package velle.constraints

import velle.*
import velle.constraints.ConstraintsKeptAtClose.invoices
import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * A constraint over stored records is checked where the transaction closes (Reference §21). A rule whose firing
 * leaves a record in the forbidden state is put right when another rule, fired by that commit inside the same
 * transaction, takes the record out again; when no rule does, the act is turned away. The specs are in
 * [ConstraintsKeptAtClose].
 */
class ConstraintAtTransactionCloseTest {

    private fun refusals(spec: String): List<String> = Validator.validate(spec).map { diagnostic -> diagnostic.toString() }

    /** [spec] compiles, a part payment goes through, and the payment that would leave the invoice paid and unsettled is turned away. */
    private fun assertAPaymentInFullIsTurnedAway(spec: String) {
        val system = accepted(spec)
        system.scope {
            val invoice = system.invoiceOf(100)
            system.pay(invoice, 40)
            val inFull = system.commit("Payment", mapOf("invoice" to invoice, "amount" to BigDecimal(60)))
            val reason = assertIs<CommitResult.Refused>(inFull).reason
            assertTrue("Invoice where (paid >= total) and (not settled)" in reason, reason)
            assertEquals(0, BigDecimal(40).compareTo(BigDecimal(system.get(invoice, "paid").toString())))
        }
    }

    /** A system running [spec], which the compiler must accept. */
    private fun accepted(spec: String): VelleSystem {
        assertEquals(emptyList(), refusals(spec))
        return VelleSystem(Model(Parser.parse(spec)))
    }

    private fun VelleSystem.committed(act: String, fields: Map<String, Any>): Long =
        assertIs<CommitResult.Accepted>(commit(act, fields)).id

    private fun VelleSystem.invoiceOf(total: Int): Long = committed("Invoice", mapOf("total" to BigDecimal(total)))

    private fun VelleSystem.pay(invoice: Long, amount: Int): Long =
        committed("Payment", mapOf("invoice" to invoice, "amount" to BigDecimal(amount)))

    @Test
    fun `a payment that leaves its invoice paid and unsettled keeps the constraint, since Settle fires at that commit and settles it`() {
        val system = accepted(invoices())
        system.scope {
            val invoice = system.invoiceOf(100)
            system.pay(invoice, 100)
            assertEquals(true, system.get(invoice, "settled"))
        }
    }

    @Test
    fun `every spec handed to the run-time check of the proofs is accepted`() {
        for ((name, spec) in ConstraintsKeptAtClose.accepted) assertEquals(emptyList(), refusals(spec), name)
    }

    @Test
    fun `a rule that settles only an overpaid invoice does not put right one paid exactly, so that payment is turned away`() {
        assertAPaymentInFullIsTurnedAway(invoices("paid > total and not settled"))
    }

    @Test
    fun `a rule that fires for the invoice and leaves it unsettled puts nothing right, so a payment in full is turned away`() {
        assertAPaymentInFullIsTurnedAway(invoices("paid >= total and not settled and not noted", "rule Settle when PaidUnsettled { noted = true }"))
    }

    @Test
    fun `a third rule that can leave another invoice paid and unsettled, and that no rule puts right, compiles beside the payment rule`() {
        val copy = """
            shape Copy as act {
                source: one Invoice
                target: one Invoice
            }

            rule CopyInvoice when Copy {
                target.paid = source.paid
                target.total = source.total
                target.settled = source.settled
                target.byPayment = false
            }
        """.trimIndent()

        assertEquals(emptyList(), refusals(invoices("paid >= total and not settled and byPayment", more = copy)))
    }

    // ── specs written to defeat the proof ────────────────────────────────────

    @Test
    fun `a settling rule that tolerates loss compiles beside the payment rule`() {
        assertEquals(emptyList(), refusals(invoices(settleRule = "rule Settle when PaidUnsettled tolerates loss { settled = true }")))
    }

    @Test
    fun `a settling rule behind after commit fires once the transaction has closed, so a payment in full is turned away`() {
        assertAPaymentInFullIsTurnedAway(invoices(settleRule = "rule Settle when PaidUnsettled after commit, Hourly { settled = true }"))
    }

    @Test
    fun `a settling rule that fires when an invoice leaves the unpaid ones compiles beside the payment rule`() {
        val unpaid = "shape Unpaid = Invoice where paid < total"

        assertEquals(emptyList(), refusals(invoices(settleRule = "rule Settle when leaving Unpaid { settled = true }", more = unpaid)))
    }

    @Test
    fun `one body that leaves two invoices paid and unsettled keeps the constraint, since Settle fires for each`() {
        val system = accepted(invoices(more = ConstraintsKeptAtClose.PAY_EVERY_INVOICE))
        system.scope {
            val invoices = listOf(system.invoiceOf(100), system.invoiceOf(200))
            system.committed("PayAll", mapOf("note" to "month end"))
            assertEquals(listOf<Any?>(true, true), invoices.map { invoice -> system.get(invoice, "settled") })
        }
    }

    @Test
    fun `a third rule fired at the commit that fires Settle, which unsettles the same invoice, is refused as a second writer`() {
        val unsettleAtTheSameCommit = """
            shape PaidByPaymentUnnoted = Invoice where byPayment and not noted

            rule Unsettle when PaidByPaymentUnnoted {
                settled = false
                noted = true
            }
        """.trimIndent()
        val refused = refusals(invoices(more = unsettleAtTheSameCommit))

        assertEquals(1, refused.size, refused.toString())
        assertTrue("[V1]" in refused.single() && "'Settle' and 'Unsettle' both assign Invoice.settled" in refused.single(), refused.single())
    }

    @Test
    fun `a third rule fired at that commit, which takes the invoice out of the settling rule's condition, is refused for the unstated order`() {
        val clearTheMark = """
            shape MarkedUnnoted = Invoice where byPayment and not noted

            rule ClearMark when MarkedUnnoted {
                byPayment = false
                noted = true
            }
        """.trimIndent()
        val refused = refusals(invoices("paid >= total and not settled and byPayment", more = clearTheMark))

        assertEquals(1, refused.size, refused.toString())
        assertTrue("[V15]" in refused.single() && "'Settle'" in refused.single() && "'ClearMark'" in refused.single(), refused.single())
    }

    @Test
    fun `a third rule that unsettles an invoice once Settle has settled it keeps the constraint, since Settle fires for it again in the same transaction`() {
        val system = accepted(invoices(more = ConstraintsKeptAtClose.UNSETTLE_ONCE_SETTLED))
        system.scope {
            val invoice = system.invoiceOf(100)
            system.pay(invoice, 100)
            assertEquals(listOf<Any?>(true, true), listOf(system.get(invoice, "settled"), system.get(invoice, "noted")))
        }
    }
}
