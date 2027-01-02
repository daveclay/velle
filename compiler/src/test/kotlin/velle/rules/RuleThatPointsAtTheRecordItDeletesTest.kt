package velle.rules

import velle.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Check V24 (Reference §12; checks.md V24): a rule that deletes a record and points a required reference at that
 * same record is refused, since every firing would leave the reference pointing at a deleted record. A rule that
 * could do so only for some records is accepted, and the runtime turns those acts away.
 */
class RuleThatPointsAtTheRecordItDeletesTest {

    private fun messagesOf(spec: String): List<String> =
        Validator.validate(spec).map { diagnostic -> "[${diagnostic.code}] ${diagnostic.message}" }

    private fun sellersWith(rule: String, reference: String = "one Seller", sentence: String = "") = """
        shape Seller as act { name: text, closed: boolean initially false }
        shape Listing as act { title: text, seller: $reference }
        act CloseAccount { seller: one Seller, other: one Seller, listing: one Listing }
        $sentence
        $rule
    """.trimIndent()

    private val createsAListingForTheSellerItDeletes =
        """rule ApplyClose when CloseAccount { Listing from { title: "Closed", seller: seller }  delete seller }"""

    private val refused = "[V24] rule 'ApplyClose' deletes a 'Seller' ('delete seller') and creates a 'Listing' that points at the same " +
        "record, and 'Listing.seller: one Seller' is a required reference, so every firing of 'ApplyClose' would leave the 'Listing' " +
        "pointing at a deleted record and its act would be turned away: point 'Listing.seller' at another 'Seller', copy the values " +
        "the 'Listing' needs into fields of its own, or declare the reference 'seller: one Seller? initially required' so that the " +
        "reference goes absent when the 'Seller' is deleted (Reference §12)"

    @Test
    fun `a rule that creates a record pointing at the record it deletes is refused`() {
        assertEquals(listOf(refused), messagesOf(sellersWith(createsAListingForTheSellerItDeletes)))
    }

    @Test
    fun `a sentence that the record is not held does not change the answer`() {
        val spec = sellersWith(createsAListingForTheSellerItDeletes, sentence = "never (CloseAccount where seller is held)")
        assertEquals(listOf(refused), messagesOf(spec))
    }

    @Test
    fun `the same record spelled with this is the same record`() {
        val rule = """rule ApplyClose when CloseAccount { Listing from { title: "Closed", seller: this.seller }  delete seller }"""
        assertEquals(listOf(refused), messagesOf(sellersWith(rule)))
    }

    @Test
    fun `the compact form that creates a record for the deleted record is refused`() {
        val spec = """
            shape Seller as act { name: text }
            shape Farewell { seller: one Seller }
            act CloseAccount { seller: one Seller }
            rule ApplyClose when CloseAccount { Farewell for seller  delete seller }
        """.trimIndent()
        assertTrue(messagesOf(spec).single().startsWith("[V24] rule 'ApplyClose' deletes a 'Seller' ('delete seller') and creates a 'Farewell'"))
    }

    @Test
    fun `a rule that assigns the deleted record to a required reference is refused`() {
        val message = messagesOf(sellersWith("rule ApplyClose when CloseAccount { listing.seller = other  delete other }")).single()
        assertTrue(message.startsWith("[V24] rule 'ApplyClose' deletes a 'Seller' ('delete other') and assigns the same record to 'listing.seller'"), message)
    }

    @Test
    fun `a rule on a schedule is refused with one message, which says the firing would be refused`() {
        val spec = """
            shape Seller as act { name: text, closed: boolean initially false }
            shape Farewell { seller: one Seller }
            rule ApplyClose when (Seller where closed and this is not held) on Nightly { Farewell from { seller: this }  delete this }
        """.trimIndent()
        val message = messagesOf(spec).single()
        assertTrue(message.startsWith("[V24] rule 'ApplyClose' deletes a 'Seller' ('delete this') and creates a 'Farewell'"), message)
        assertTrue("and the firing would be refused" in message, message)
    }

    @Test
    fun `a rule that points the reference at another record is accepted`() {
        assertEquals(emptyList(), messagesOf(sellersWith("rule ApplyClose when CloseAccount { listing.seller = other  delete seller }")))
        val createsForTheOther = """rule ApplyClose when CloseAccount { Listing from { title: "Moved", seller: other }  delete seller }"""
        assertEquals(emptyList(), messagesOf(sellersWith(createsForTheOther)))
    }

    @Test
    fun `a rule that deletes the record it assigned is accepted`() {
        val rule = "rule ApplyClose when CloseAccount { listing.seller = other  delete listing  delete other }"
        assertTrue(messagesOf(sellersWith(rule)).none { message -> "assigns the same record" in message })
    }

    @Test
    fun `a rule that creates the record only inside a block is accepted, since the block may run for nothing`() {
        val spec = """
            shape Seller as act { name: text }
            shape Farewell { seller: one Seller, count: integer }
            act CloseAccount { seller: one Seller, copies: integer }
            rule ApplyClose when CloseAccount { for each number from 1 to copies { Farewell from { seller: seller, count: number } }  delete seller }
        """.trimIndent()
        assertEquals(emptyList(), messagesOf(spec))
    }

    @Test
    fun `a reference that goes absent is accepted, and the new record is stored without the deleted one`() {
        val spec = sellersWith(createsAListingForTheSellerItDeletes, reference = "one Seller? initially required")
        assertEquals(emptyList(), messagesOf(spec))
        val system = VelleSystem(Model(Parser.parse(spec)))
        system.scope {
            val seller = idOfAccepted(system.commit("Seller", mapOf("name" to "Acme")))
            val other = idOfAccepted(system.commit("Seller", mapOf("name" to "Bolt")))
            val listing = idOfAccepted(system.commit("Listing", mapOf("title" to "Lamp", "seller" to other)))
            idOfAccepted(system.commit("CloseAccount", mapOf("seller" to seller, "other" to other, "listing" to listing)))
            assertEquals(listOf(other), system.instancesOf("Seller"))
            val created = system.instancesOf("Listing").single { stored -> stored != listing }
            assertEquals(null, system.get(created, "seller"))
        }
    }

    private fun idOfAccepted(result: CommitResult): Long = assertIs<CommitResult.Accepted>(result).id
}
