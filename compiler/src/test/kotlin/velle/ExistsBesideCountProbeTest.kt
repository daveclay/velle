package velle

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Probe for OQ282: whether V39 tells a refinement that reads `exists` and `count` over the same records and
 * contradicts itself from one that reads both and is only redundant. The translation reads `exists` and `count` over
 * one named collection as the same count (`collectionThroughItsCount` in `velle.translation.ExpressionTranslation`),
 * so the solver relates the two.
 */
class ExistsBesideCountProbeTest {

    private fun messages(spec: String): List<String> = Validator.validate(spec).map { diagnostic -> diagnostic.toString() }

    private val invoiceAndIssuance = """
        act Invoice { total: decimal }
        act Issuance { invoice: one Invoice }
    """.trimIndent()

    @Test
    fun `exists alone is accepted`() {
        val spec = """
            $invoiceAndIssuance
            shape IssuedInvoice = Invoice where exists Issuance for this
        """.trimIndent()
        assertEquals(emptyList(), messages(spec))
    }

    @Test
    fun `exists beside a count of zero contradicts itself and is refused`() {
        val spec = """
            $invoiceAndIssuance
            shape IssuedInvoice = Invoice where exists Issuance for this and count(Issuance for this) == 0
        """.trimIndent()
        val refused = "[V39] no record can ever be a 'IssuedInvoice': no Invoice meets 'Invoice where (exists Issuance for this) and " +
            "(count(Issuance for this) == 0)', so nothing written over 'IssuedInvoice' ever takes effect; change its condition so " +
            "that some Invoice can meet it, or remove 'IssuedInvoice'"
        assertEquals(listOf(refused), messages(spec))
    }

    @Test
    fun `exists beside a count above zero is redundant and accepted`() {
        val spec = """
            $invoiceAndIssuance
            shape IssuedInvoice = Invoice where exists Issuance for this and count(Issuance for this) > 0
        """.trimIndent()
        assertEquals(emptyList(), messages(spec))
    }
}
