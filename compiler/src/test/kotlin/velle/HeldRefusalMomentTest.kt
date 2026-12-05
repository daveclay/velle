package velle

import velle.validation.findDoorNevers
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * When a refusal that reads `is held` is read (Reference §21, "A refusal that asks `is held` is read at the end of
 * the transaction"; `validation/DoorSet.kt`), and what follows from the moment: the verdict each request gets, what
 * the act's description says, and whether V40 reads the refusal. OQ305.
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

    // ── the moment depends on the whole spec ──

    @Test
    fun `a refusal that reads is held beside a rule that only deletes the record asked about is checked at the request's own commit`() {
        assertEquals(emptyList(), messages(closingASeller))
        assertEquals(setOf(0), checkedAtTheRequestsOwnCommit(closingASeller))
    }

    @Test
    fun `a rule added to another request that moves a holding reference moves the refusal to where the transaction closes`() {
        val withTheOtherRequest = closingASeller + "\n" + movingAListing
        assertEquals(emptyList(), messages(withTheOtherRequest))
        assertEquals(emptySet(), checkedAtTheRequestsOwnCommit(withTheOtherRequest))
    }

    @Test
    fun `the verdict of each request is the same at either moment when no rule of the request changes what holds the record`() {
        val readAtTheCommit = verdictsOfClosingAHeldSellerThenAFreeOne(closingASeller)
        val readAtTheClose = verdictsOfClosingAHeldSellerThenAFreeOne(closingASeller + "\n" + movingAListing)
        assertEquals(listOf(false, true), readAtTheCommit)
        assertEquals(readAtTheCommit, readAtTheClose)
    }

    // ── what moves with the moment ──

    @Test
    fun `the act's description loses its is refused when sentence once the other request's rule is added`() {
        val describedAlone = ActDescription(Model(Parser.parse(closingASeller))).of("CloseAccount")
        val describedBesideTheOtherRequest = ActDescription(Model(Parser.parse(closingASeller + "\n" + movingAListing))).of("CloseAccount")
        assertTrue("is refused when" in describedAlone, describedAlone)
        assertTrue("refused" !in describedBesideTheOtherRequest, describedBesideTheOtherRequest)
    }

    @Test
    fun `the description of the moderation example's CloseAccount says nothing of its refusal`() {
        val moderation = Model(Parser.parse(java.io.File("../examples/moderation/moderation.velle").readText()))
        val refusal = moderation.nevers.indexOfFirst { never -> Printer.prohibition(never) == "never (CloseAccount where seller is held)" }
        assertTrue(refusal >= 0 && refusal !in Validator(moderation).findDoorNevers())
        val described = ActDescription(moderation).of("CloseAccount")
        assertTrue("refused" !in described, described)
    }

    @Test
    fun `two refusals that between them forbid every request draw V40 alone and nothing once the other request's rule is added`() {
        val forbiddingEveryRequest = closingASeller + "\n" + "never (CloseAccount where seller is not held)"
        val alone = messages(forbiddingEveryRequest)
        assertEquals(1, alone.size, alone.joinToString("\n"))
        assertTrue(alone.single().startsWith("[V40] no 'CloseAccount' can ever be accepted"), alone.single())

        val besideTheOtherRequest = forbiddingEveryRequest + "\n" + movingAListing
        assertEquals(emptyList(), messages(besideTheOtherRequest))
        assertEquals(listOf(false, false), verdictsOfClosingAHeldSellerThenAFreeOne(besideTheOtherRequest))
    }

    // ── the verdict differs between the two moments when a rule of the request changes what holds the record ──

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

    @Test
    fun `a request whose rule deletes the listing with its seller goes through where the transaction closes, though the listing holds the seller when the request arrives`() {
        assertEquals(emptyList(), messages(closingASellerWithItsListing))
        assertEquals(emptySet(), checkedAtTheRequestsOwnCommit(closingASellerWithItsListing))
        val system = VelleSystem(Model(Parser.parse(closingASellerWithItsListing)))
        system.scope {
            val seller = idOfAccepted(system.commit("Seller", mapOf("name" to "Acme")))
            val listing = idOfAccepted(system.commit("Listing", mapOf("title" to "Lamp", "seller" to seller)))
            idOfAccepted(system.commit("CloseAccount", mapOf("seller" to seller, "listing" to listing)))
            assertEquals(emptyList(), system.instancesOf("Seller"))
            assertEquals(emptyList(), system.instancesOf("Listing"))
        }
    }

    @Test
    fun `the same request is turned away while a second listing still points at the seller`() {
        val system = VelleSystem(Model(Parser.parse(closingASellerWithItsListing)))
        system.scope {
            val seller = idOfAccepted(system.commit("Seller", mapOf("name" to "Acme")))
            val listing = idOfAccepted(system.commit("Listing", mapOf("title" to "Lamp", "seller" to seller)))
            val secondListing = idOfAccepted(system.commit("Listing", mapOf("title" to "Desk", "seller" to seller)))
            assertIs<CommitResult.Refused>(system.commit("CloseAccount", mapOf("seller" to seller, "listing" to listing)))
            assertEquals(listOf(seller), system.instancesOf("Seller"))
            assertEquals(listOf(listing, secondListing), system.instancesOf("Listing"))
        }
    }

    // ── with no is held sentence, a rule that deletes a listing with its seller compiles ──

    @Test
    fun `a rule that deletes one listing with its seller compiles with no is held sentence, and a second listing is left with a required seller that reads as absent`() {
        val withNoSentence = closingASellerWithItsListing.lines().filter { line -> "is held" !in line }.joinToString("\n")
        assertEquals(emptyList(), messages(withNoSentence))
        val system = VelleSystem(Model(Parser.parse(withNoSentence)))
        system.scope {
            val seller = idOfAccepted(system.commit("Seller", mapOf("name" to "Acme")))
            val listing = idOfAccepted(system.commit("Listing", mapOf("title" to "Lamp", "seller" to seller)))
            val secondListing = idOfAccepted(system.commit("Listing", mapOf("title" to "Desk", "seller" to seller)))
            idOfAccepted(system.commit("CloseAccount", mapOf("seller" to seller, "listing" to listing)))
            assertEquals(emptyList(), system.instancesOf("Seller"))
            assertEquals(listOf(secondListing), system.instancesOf("Listing"))
            assertEquals(null, system.get(secondListing, "seller"), "the second listing's required seller reads as absent")
        }
    }
}
