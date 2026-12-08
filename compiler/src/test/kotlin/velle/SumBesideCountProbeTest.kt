package velle

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Probe for OQ282: whether V39 relates a `sum` to the `count` or the `exists` of the same records. The translation
 * reads `exists` and `count` over one named collection as one count, but gives `sum` a value of its own
 * (`throughACount` in `velle.translation.ExpressionTranslation` returns null for UnknownReason.SUM). So a sum above zero
 * over no records is a contradiction V39 does not see.
 */
class SumBesideCountProbeTest {

    private fun messages(spec: String): List<String> = Validator.validate(spec).map { diagnostic -> diagnostic.toString() }

    private fun refinement(condition: String) = """
        act Invoice { total: decimal }
        act Payment {
            invoice: one Invoice
            amount: decimal
        }
        shape Odd = Invoice where $condition
    """.trimIndent()

    @Test
    fun `a sum above zero is accepted`() {
        assertEquals(emptyList(), messages(refinement("sum(Payment for this, amount) > 0")))
    }

    @Test
    fun `a sum above zero over a count of zero contradicts itself and is accepted`() {
        assertEquals(emptyList(), messages(refinement("count(Payment for this) == 0 and sum(Payment for this, amount) > 0")))
    }

    @Test
    fun `a sum above zero where no record exists contradicts itself and is accepted`() {
        assertEquals(emptyList(), messages(refinement("not exists Payment for this and sum(Payment for this, amount) > 0")))
    }
}
