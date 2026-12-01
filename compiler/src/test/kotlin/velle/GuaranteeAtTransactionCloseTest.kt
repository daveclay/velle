package velle

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * checks.md V10: a guarantee is judged where the transaction closes. A rule whose firing leaves a record in the
 * forbidden state keeps the guarantee when another rule, fired by that commit inside the same transaction, always
 * takes the record out again.
 */
class GuaranteeAtTransactionCloseTest {

    private fun invoices(settleCondition: String, settleBody: String, more: String = "") = """
        act Invoice {
            total: decimal
            paid: decimal initially 0
            settled: boolean initially false
            noted: boolean initially false
            byPayment: boolean initially false
        }

        act Payment {
            invoice: one Invoice
            amount: decimal
        }

        shape PaidUnsettled = Invoice where $settleCondition

        rule ApplyPayment when Payment {
            invoice.paid = invoice.paid + amount
            invoice.byPayment = true
        }

        rule Settle when PaidUnsettled {
            $settleBody
        }

        $more

        never (Invoice where paid >= total and not settled)
    """.trimIndent()

    private fun refusals(spec: String): List<String> = Validator.validate(spec).map { diagnostic -> diagnostic.toString() }

    @Test
    fun `a payment that leaves its invoice paid and unsettled keeps the guarantee, since Settle fires at that commit and settles it`() {
        val spec = invoices("paid >= total and not settled", "settled = true")

        assertEquals(emptyList(), refusals(spec))

        val system = VelleSystem(Model(Parser.parse(spec)))
        system.scope {
            val invoice = assertIs<CommitResult.Accepted>(system.commit("Invoice", mapOf("total" to java.math.BigDecimal("100")))).id
            assertIs<CommitResult.Accepted>(system.commit("Payment", mapOf("invoice" to invoice, "amount" to java.math.BigDecimal("100"))))
            assertEquals(true, system.get(invoice, "settled"))
        }
    }

    @Test
    fun `a rule that settles only an overpaid invoice does not put right one paid exactly, and the payment rule is refused`() {
        val refused = refusals(invoices("paid > total and not settled", "settled = true"))

        assertEquals(1, refused.size, refused.toString())
        assertTrue("[V10]" in refused.single() && "rule 'ApplyPayment' breaks it" in refused.single(), refused.single())
    }

    @Test
    fun `a rule that fires for the invoice and leaves it unsettled puts nothing right, and the payment rule is refused`() {
        val refused = refusals(invoices("paid >= total and not settled and not noted", "noted = true"))

        assertEquals(1, refused.size, refused.toString())
        assertTrue("[V10]" in refused.single() && "rule 'ApplyPayment'" in refused.single(), refused.single())
    }

    @Test
    fun `a third rule that can leave another invoice paid and unsettled while one waits to be settled, and that no rule puts right, refuses the payment rule`() {
        val copy = """
            act Copy {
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
        val refused = refusals(invoices("paid >= total and not settled and byPayment", "settled = true", copy))

        assertTrue(refused.any { message -> "[V10]" in message && "rule 'ApplyPayment'" in message }, refused.toString())
    }
}
