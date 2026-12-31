package velle.runtime

import velle.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs

/**
 * The runtime's tripwire at a refinement's gate (Reference §8, "Frozen fields"; `undeletable`): the validator proves that no rule writes a frozen
 * field or deletes an undeletable record, and the runtime asserts so anyway. A spec built without the validator reaches the tripwire, and the
 * error names the refinement whose gate stopped the change, so that a reader such as the prover never reads the refinement out of the message.
 */
class GateBreachedTest {
    private val invoices = """
        shape Invoice {
            billingAddress: text
            issued: boolean initially false
        }
        act CreateInvoice {
            address: text
        }
        rule Create when CreateInvoice {
            Invoice from { billingAddress: address }
        }
        transient act Issue {
            invoice: one Invoice
        }
        rule ApplyIssue when Issue {
            invoice.issued = true
        }
        transient act Readdress {
            invoice: one Invoice
            newAddress: text
        }
        rule ApplyReaddress when Readdress {
            invoice.billingAddress = newAddress
        }
        transient act Discard {
            invoice: one Invoice
        }
        rule ApplyDiscard when Discard {
            delete invoice
        }
        shape IssuedInvoice = Invoice where issued {
            frozen billingAddress
            undeletable
        }
    """.trimIndent()

    /**
     * Runs [body] in one scope of a system over [invoices], built without the validator, that holds one issued invoice; [body] is given the
     * system and the invoice's handle, which lasts for the scope (`VelleSystem.scope`).
     */
    private fun withAnIssuedInvoice(body: (VelleSystem, Long) -> Unit) {
        val system = VelleSystem(Model(Parser.parse(invoices)))
        system.scope {
            system.commit("CreateInvoice", mapOf("address" to "1 Main St"))
            val invoice = system.instancesOf("Invoice").single()
            assertIs<CommitResult.Accepted>(system.commit("Issue", mapOf("invoice" to invoice)))
            body(system, invoice)
        }
    }

    @Test
    fun `a write to a frozen field stops at the gate, naming the refinement that freezes the field`() = withAnIssuedInvoice { system, invoice ->
        val stopped = assertFailsWith<FrozenFieldWritten> { system.commit("Readdress", mapOf("invoice" to invoice, "newAddress" to "2 Side St")) }
        assertEquals("IssuedInvoice", stopped.refinement)
        assertEquals("Invoice", stopped.shape)
        assertEquals("billingAddress", stopped.field)
        assertEquals("write to Invoice.billingAddress, frozen by 'IssuedInvoice' — validator gap", stopped.message)
    }

    @Test
    fun `a delete of an undeletable record stops at the gate, naming the refinement that makes the record undeletable`() = withAnIssuedInvoice { system, invoice ->
        val stopped = assertFailsWith<UndeletableRecordDeleted> { system.commit("Discard", mapOf("invoice" to invoice)) }
        assertEquals("IssuedInvoice", stopped.refinement)
        assertEquals("Invoice", stopped.shape)
        assertEquals(invoice, stopped.id)
        assertEquals("delete of Invoice $invoice, undeletable in 'IssuedInvoice' — validator gap", stopped.message)
    }
}
