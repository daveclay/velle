package velle.shapes

import velle.*
import kotlin.test.Test
import kotlin.test.assertEquals

/** V5 over a frozen field the refinement's base shape takes from another shape with `is`. */
class FrozenFieldTakenShapeTest {

    /** An issued invoice freezes `due`, which an invoice takes from `Bill`; [target] is the record the rule sets it on. */
    private fun issuedInvoices(target: String) = """
        shape Bill { due: Date }
        shape Invoice is Bill as act { number: text }
        shape Receipt is Bill as act { paid: decimal }
        shape Issuance as act { invoice: one Invoice }
        shape IssuedInvoice = Invoice where exists Issuance for this {
            frozen due
        }
        shape ChangeDue as act { invoice: one Invoice, bill: one Bill, newDue: Date }
        rule Apply when ChangeDue { $target.due = newDue }
    """.trimIndent()

    private fun freezeMessages(spec: String): List<String> =
        Validator.validate(spec).filter { diagnostic -> diagnostic.code == "V5" }.map { diagnostic -> diagnostic.message }

    @Test
    fun `V5 - a frozen field set on the invoice is refused`() {
        assertEquals(
            listOf("rule 'Apply' writes Invoice.due, frozen while a member of 'IssuedInvoice', and these steps from an empty system " +
                "lead to a firing that writes one that is a member: (1) an Invoice act with due 2024-10-04 and number \"text 1\"; " +
                "(2) an Issuance act with invoice the Invoice from step 1; (3) a ChangeDue act with newDue 2024-10-04, " +
                "invoice the Invoice from step 1, and bill the Invoice from step 1. Condition the rule so the record it writes is never in " +
                "'IssuedInvoice', such as 'not (invoice is IssuedInvoice)' (Reference §8, \"Frozen fields\")"),
            freezeMessages(issuedInvoices("invoice")),
        )
    }

    @Test
    fun `V5 - a frozen field set through the shape it is taken from is accepted`() {
        // the bill may be an issued invoice, whose due date then changes; to be refused (OQ259)
        assertEquals(emptyList(), freezeMessages(issuedInvoices("bill")))
    }
}
