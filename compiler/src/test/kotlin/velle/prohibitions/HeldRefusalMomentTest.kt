package velle.prohibitions

import velle.*
import velle.validation.findDoorNevers
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * A refusal that reads `is held` is read when its request arrives, as every refusal is (Reference §21;
 * `validation/DoorSet.kt`), whatever rules the spec holds. What follows from the moment: the verdict each request
 * gets, what the act's description says, and that V40 reads the refusal. A rule that deletes needs no such
 * sentence: the required reference turns the request away where the transaction closes (Reference §12).
 */
class HeldRefusalMomentTest {

    private val closingASeller = """
        act Seller { name: text }
        act Listing { title: text, seller: one Seller }
        transient act CloseAccount { seller: one Seller }
        never (CloseAccount where seller is held)
        rule ApplyClose when CloseAccount { delete seller }
    """.trimIndent()

    /** A rule of another request that changes which seller a listing points at. `CloseAccount` cannot set it off. */
    private val movingAListing = """
        transient act MoveListing { listing: one Listing, newSeller: one Seller }
        rule ApplyMove when MoveListing { listing.seller = newSeller }
    """.trimIndent()

    private fun messages(spec: String): List<String> = Validator.validate(spec).map { diagnostic -> "[${diagnostic.code}] ${diagnostic.message}" }

    private fun checkedAtTheRequestsOwnCommit(spec: String): Set<Int> = Validator(Model(Parser.parse(spec))).findDoorNevers()

    private fun idOfAccepted(result: CommitResult): Long = assertIs<CommitResult.Accepted>(result, "refused: $result").id

    /** Closes a seller a listing points at, then a seller nothing points at, and says which requests went through. */
    private fun verdictsOfClosingAHeldSellerThenAFreeOne(spec: String): List<Boolean> {
        val system = VelleSystem(Model(Parser.parse(spec)))
        return system.scope {
            val heldSeller = idOfAccepted(system.commit("Seller", mapOf("name" to "Acme")))
            val freeSeller = idOfAccepted(system.commit("Seller", mapOf("name" to "Zed")))
            idOfAccepted(system.commit("Listing", mapOf("title" to "Lamp", "seller" to heldSeller)))
            listOf(heldSeller, freeSeller).map { seller -> system.commit("CloseAccount", mapOf("seller" to seller)) is CommitResult.Accepted }
        }
    }

    // ── the moment does not depend on the rest of the spec ──

    @Test
    fun `a refusal that reads is held is checked at the request's own commit, with or without a rule elsewhere that moves a holding reference`() {
        val withTheOtherRequest = closingASeller + "\n" + movingAListing
        assertEquals(emptyList(), messages(closingASeller))
        assertEquals(emptyList(), messages(withTheOtherRequest))
        assertEquals(setOf(0), checkedAtTheRequestsOwnCommit(closingASeller))
        assertEquals(setOf(0), checkedAtTheRequestsOwnCommit(withTheOtherRequest))
    }

    @Test
    fun `a held seller is not closed and a free seller is, with or without the other request's rule`() {
        assertEquals(listOf(false, true), verdictsOfClosingAHeldSellerThenAFreeOne(closingASeller))
        assertEquals(listOf(false, true), verdictsOfClosingAHeldSellerThenAFreeOne(closingASeller + "\n" + movingAListing))
    }

    // ── what goes with the moment ──

    @Test
    fun `the act's description keeps its is refused when sentence once the other request's rule is added`() {
        val describedAlone = ActDescription(Model(Parser.parse(closingASeller))).of("CloseAccount")
        val describedBesideTheOtherRequest = ActDescription(Model(Parser.parse(closingASeller + "\n" + movingAListing))).of("CloseAccount")
        assertTrue("is refused when" in describedAlone, describedAlone)
        assertTrue("is refused when" in describedBesideTheOtherRequest, describedBesideTheOtherRequest)
    }

    @Test
    fun `the description of the moderation example's CloseAccount says when the request is refused`() {
        val moderation = Model(Parser.parse(java.io.File("../examples/moderation/moderation.velle").readText()))
        val refusal = moderation.nevers.indexOfFirst { never -> Printer.prohibition(never) == "never (CloseAccount where seller is held)" }
        assertTrue(refusal >= 0 && refusal in Validator(moderation).findDoorNevers())
        val described = ActDescription(moderation).of("CloseAccount")
        assertTrue("is refused when" in described, described)
    }

    @Test
    fun `two refusals that between them forbid every request draw V40, with or without the other request's rule`() {
        val forbiddingEveryRequest = closingASeller + "\n" + "never (CloseAccount where seller is not held)"
        for (spec in listOf(forbiddingEveryRequest, forbiddingEveryRequest + "\n" + movingAListing)) {
            val drawn = messages(spec)
            assertEquals(1, drawn.size, drawn.joinToString("\n"))
            assertTrue(drawn.single().startsWith("[V40] no 'CloseAccount' can ever be accepted"), drawn.single())
        }
    }

    // ── a rule of the request that changes what holds the record ──

    private val closingASellerWithItsListing = """
        act Seller { name: text }
        act Listing { title: text, seller: one Seller }
        transient act CloseAccount { seller: one Seller, listing: one Listing }
        never (CloseAccount where seller is held)
        rule ApplyClose when CloseAccount {
            delete listing
            delete seller
        }
    """.trimIndent()

    private val closingASellerWithItsListingAndNoSentence =
        closingASellerWithItsListing.lines().filter { line -> "is held" !in line }.joinToString("\n")

    @Test
    fun `beside the sentence, a request whose rule deletes the listing with its seller is turned away, since the listing holds the seller when the request arrives`() {
        assertEquals(setOf(0), checkedAtTheRequestsOwnCommit(closingASellerWithItsListing))
        val system = VelleSystem(Model(Parser.parse(closingASellerWithItsListing)))
        system.scope {
            val seller = idOfAccepted(system.commit("Seller", mapOf("name" to "Acme")))
            val listing = idOfAccepted(system.commit("Listing", mapOf("title" to "Lamp", "seller" to seller)))
            val refused = assertIs<CommitResult.Refused>(system.commit("CloseAccount", mapOf("seller" to seller, "listing" to listing)))
            assertTrue("CloseAccount where seller is held" in refused.reason, refused.reason)
            assertEquals(listOf(seller), system.instancesOf("Seller"))
        }
    }

    @Test
    fun `with no sentence, the request that deletes the listing with its seller goes through`() {
        assertEquals(emptyList(), messages(closingASellerWithItsListingAndNoSentence))
        val system = VelleSystem(Model(Parser.parse(closingASellerWithItsListingAndNoSentence)))
        system.scope {
            val seller = idOfAccepted(system.commit("Seller", mapOf("name" to "Acme")))
            val listing = idOfAccepted(system.commit("Listing", mapOf("title" to "Lamp", "seller" to seller)))
            idOfAccepted(system.commit("CloseAccount", mapOf("seller" to seller, "listing" to listing)))
            assertEquals(emptyList(), system.instancesOf("Seller"))
            assertEquals(emptyList(), system.instancesOf("Listing"))
        }
    }

    @Test
    fun `with no sentence, the same request is turned away while a second listing still points at the seller, and the rejection names that listing`() {
        val system = VelleSystem(Model(Parser.parse(closingASellerWithItsListingAndNoSentence)))
        system.scope {
            val seller = idOfAccepted(system.commit("Seller", mapOf("name" to "Acme")))
            val listing = idOfAccepted(system.commit("Listing", mapOf("title" to "Lamp", "seller" to seller)))
            val secondListing = idOfAccepted(system.commit("Listing", mapOf("title" to "Desk", "seller" to seller)))
            val refused = assertIs<CommitResult.Refused>(system.commit("CloseAccount", mapOf("seller" to seller, "listing" to listing)))
            assertTrue("would be left pointing at a deleted record through the required reference seller: one Seller" in refused.reason, refused.reason)
            val rejection = assertNotNull(refused.rejection)
            assertEquals("seller: one Seller", rejection.requiredReference)
            assertEquals(listOf("Desk"), rejection.violating.map { record -> record.fields["title"] })
            assertEquals(listOf(seller), system.instancesOf("Seller"))
            assertEquals(listOf(listing, secondListing), system.instancesOf("Listing"))
        }
    }
}
