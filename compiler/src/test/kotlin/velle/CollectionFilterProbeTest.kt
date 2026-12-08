package velle

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Probe for OQ282: whether V39 sees a collection whose own filter contradicts itself. The filter is checked only
 * through the one record the translation names when the condition needs a member of the collection, as `exists`
 * does. Where the condition holds with no member, through `not exists`, a `count`, or a `sum`, a filter no record can
 * meet draws nothing.
 */
class CollectionFilterProbeTest {

    private fun messages(spec: String): List<String> = Validator.validate(spec).map { diagnostic -> diagnostic.toString() }

    private fun refinement(condition: String) = """
        act Invoice { total: decimal }
        act Payment {
            invoice: one Invoice
            amount: decimal
        }
        shape Odd = Invoice where $condition
    """.trimIndent()

    private val filter = "Payment where invoice == this and amount > 5 and amount < 3"

    @Test
    fun `exists over a filter no record can meet is refused`() {
        val refused = "[V39] no record can ever be a 'Odd': no Invoice meets 'Invoice where exists (Payment where ((invoice == this) " +
            "and (amount > 5)) and (amount < 3))', so nothing written over 'Odd' ever takes effect; change its condition so that " +
            "some Invoice can meet it, or remove 'Odd'"
        assertEquals(listOf(refused), messages(refinement("exists ($filter)")))
    }

    @Test
    fun `not exists over a filter no record can meet is accepted`() {
        assertEquals(emptyList(), messages(refinement("not exists ($filter)")))
    }

    @Test
    fun `a count over a filter no record can meet is accepted`() {
        assertEquals(emptyList(), messages(refinement("count($filter) >= 0")))
    }

    @Test
    fun `a sum over a filter no record can meet is accepted`() {
        assertEquals(emptyList(), messages(refinement("sum($filter, amount) >= 0")))
    }
}
