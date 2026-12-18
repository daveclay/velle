package velle.rules

import velle.*
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/**
 * What Velle does today when a record enters a rule's condition a second time (OQ334).
 * These tests pin today's behaviour, which the OQ's decisions may change.
 */
class ReEntryProbeTest {

    private fun system(spec: String): VelleSystem {
        val errors = Validator.validate(spec).filter { diagnostic -> !diagnostic.advisory }
        check(errors.isEmpty()) { errors.toString() }
        return VelleSystem(Model(Parser.parse(spec)))
    }

    private fun VelleSystem.accept(shape: String, vararg fields: Pair<String, Any?>): Long =
        commit(shape, fields.toMap()).let { result -> assertIs<CommitResult.Accepted>(result, "refused: $result").id }

    private val outstandingInvoices = """
        act Invoice {
            due: Date
            paid: boolean initially false
        }

        act Payment {
            invoice: one Invoice
        }

        act Reversal {
            invoice: one Invoice
        }

        shape Notice {
            invoice: one Invoice
        }

        shape Reminder {
            invoice: one Invoice
        }

        shape Outstanding = Invoice where not paid

        rule RecordPayment when Payment {
            invoice.paid = true
        }

        rule ReversePayment when Reversal {
            invoice.paid = false
        }

        rule NoticeOnEntry when Outstanding {
            Notice from { invoice: this }
        }

        rule RemindOnSchedule when (Outstanding where not exists (Reminder where invoice == this)) on Daily {
            Reminder from { invoice: this }
        }
    """.trimIndent()

    @Test
    fun `on re-entry the rule on commit fires again and the guarded rule on a schedule does not`() {
        val system = system(outstandingInvoices)
        system.scope {
            val invoice = system.accept("Invoice", "due" to LocalDate.of(2026, 2, 1))
            system.tick("Daily")
            system.accept("Payment", "invoice" to invoice)
            system.accept("Reversal", "invoice" to invoice)
            system.advanceDays(1)
            system.tick("Daily")
        }
        assertEquals(2, system.instancesOf("Notice").size, "two entries into Outstanding, two notices")
        assertEquals(1, system.instancesOf("Reminder").size, "the first reminder still exists, so the guard stays false")
    }

    private val flickeringAccount = """
        act Account {
            balance: decimal
            recharged: boolean initially false
        }

        shape DelinquencyFlag {
            account: one Account
        }

        shape Delinquent = Account where balance < 0
        shape Zeroed = Account where balance == 0

        rule Forgive when Delinquent {
            balance = 0
        }

        rule Recharge when (Zeroed where not recharged) {
            balance = -1
            recharged = true
        }

        rule Flag when Delinquent {
            DelinquencyFlag from { account: this }
        }
    """.trimIndent()

    @Test
    fun `a record that leaves and re-enters within one transaction fires the rule twice`() {
        val system = system(flickeringAccount)
        system.scope { system.accept("Account", "balance" to (-5).toBigDecimal()) }
        assertEquals(2, system.instancesOf("DelinquencyFlag").size, "one request, two entries into Delinquent, two flags")
    }
}
