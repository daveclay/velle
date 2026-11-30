package velle

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * A new record that can move a refinement one way only is said to move it that way, in `velle compare`
 * and in the state-flow diagram, for three readings: a count over a filter that counts the new record's
 * shape on each record, a refinement named as the collection, and a source that is not the last of a
 * collection with several sources. A count or a sum over a filter is read the same way for any commit
 * that leaves the collection's records as they were, time passing among them. Beside each stands a condition close to it that the same new record
 * moves both ways, which the reports keep saying both ways. A runtime test beside each shows the move
 * in a running system.
 */
class NewRecordMovingOneWayTest {

    /** A shop whose shape `Watched` is [condition], with a rule that notes each member that becomes one
     *  and a rule that notes each member that stops being one. A condition that reads time is written
     *  with ` on Nightly` after it, the schedule its rules look at it again on, and the rule that notes
     *  an entry then fires once per member, so the schedule does not note the same member again. */
    private fun shop(condition: String) = """
        act Member { name: text }

        act Purchase {
            member: one Member
            amount: integer
            discount: integer
            payBy: Date
            status: text
        }

        never (Purchase where amount <= 0)

        act Voucher { purchase: one Purchase }

        act Ticket {
            member: one Member
            subject: text
        }

        act Charge {
            member: one Member
            reference: text
        }

        transient act Dispute { purchase: one Purchase }

        rule RecordDispute when Dispute {
            purchase.status = "disputed"
        }

        shape LargePurchase = Purchase where amount > 50

        shape PurchaseAmongFew = Purchase where count(Purchase) < 3

        shape OverduePurchase = Purchase where payBy < today

        shape DisputedPurchase = Purchase where status == "disputed"

        shape Watched = ${condition.removeSuffix(" on Nightly")}

        shape Entry { note: text, member: one Member }

        shape Exit { note: text }

        rule NoteEntry when ${if (condition.endsWith(" on Nightly")) "(Watched where not exists Entry for this) on Nightly" else "Watched"} {
            Entry from { note: "became one", member: this }
        }

        rule NoteExit when leaving Watched${if (condition.endsWith(" on Nightly")) " on Nightly" else ""} {
            Exit from { note: "stopped being one" }
        }
    """.trimIndent()

    /** The records of one running shop, committed through its acts. */
    private class Shop(val sys: VelleSystem) {
        val entries: Int get() = sys.instancesOf("Entry").size
        val exits: Int get() = sys.instancesOf("Exit").size

        fun member(name: String): Long = commit("Member", mapOf("name" to name))
        fun purchase(member: Long, amount: Long = 10): Long =
            commit("Purchase", mapOf("member" to member, "amount" to amount, "discount" to 0L, "payBy" to java.time.LocalDate.of(2026, 6, 1), "status" to "open"))
        fun voucher(purchase: Long): Long = commit("Voucher", mapOf("purchase" to purchase))
        fun ticket(member: Long, subject: String): Long = commit("Ticket", mapOf("member" to member, "subject" to subject))
        fun charge(member: Long, reference: String): Long = commit("Charge", mapOf("member" to member, "reference" to reference))

        fun commit(act: String, fields: Map<String, Any?>): Long {
            val result = sys.commit(act, fields)
            assertIs<CommitResult.Accepted>(result, "commit refused: $result")
            return result.id
        }
    }

    private fun inShop(condition: String, steps: Shop.() -> Unit) {
        val spec = shop(condition)
        assertEquals(emptyList(), Validator.validate(spec), "the spec validates")
        val sys = VelleSystem(Model(Parser.parse(spec)))
        sys.scope { Shop(sys).steps() }
    }

    private fun consequencesOf(condition: String): String {
        val spec = shop(condition)
        assertEquals(emptyList(), Validator.validate(spec), "the spec validates")
        return SpecComparison.report(SpecVersion("empty.velle", ""), SpecVersion("shop.velle", spec)).substringAfter("## What that changes")
    }

    private fun stateFlowOf(condition: String): String =
        DiagramGen.generate(shop(condition), "Shop").substringAfter("## State flow").substringBefore("## Rule graph")

    private fun becomes(cause: String) = "- $cause can now make a Member become a Watched."

    private fun stops(cause: String) = "- $cause can now make a Member stop being a Watched."

    /** `velle compare` and the state-flow diagram say a new [newRecord] can only make a member become a `Watched`. */
    private fun assertOnlyBecomes(newRecord: String, condition: String) {
        val consequences = consequencesOf(condition)
        val stateFlow = stateFlowOf(condition)
        assertTrue(becomes("A new $newRecord") in consequences, consequences)
        assertTrue(stops("A new $newRecord") !in consequences, consequences)
        assertTrue("    out --> Watched : commit$newRecord\n" in stateFlow, stateFlow)
        assertTrue("Watched --> out : commit$newRecord" !in stateFlow, stateFlow)
    }

    /** `velle compare` and the state-flow diagram say a new [newRecord] can only make a member stop being a `Watched`. */
    private fun assertOnlyStops(newRecord: String, condition: String) {
        val consequences = consequencesOf(condition)
        val stateFlow = stateFlowOf(condition)
        assertTrue(stops("A new $newRecord") in consequences, consequences)
        assertTrue(becomes("A new $newRecord") !in consequences, consequences)
        assertTrue("    Watched --> out : commit$newRecord\n" in stateFlow, stateFlow)
        assertTrue("out --> Watched : commit$newRecord" !in stateFlow, stateFlow)
    }

    /** `velle compare` and the state-flow diagram say a new [newRecord] can make a member become a `Watched` and stop being one. */
    private fun assertMovesBothWays(newRecord: String, condition: String) {
        val consequences = consequencesOf(condition)
        val stateFlow = stateFlowOf(condition)
        assertTrue(becomes("A new $newRecord") in consequences, consequences)
        assertTrue(stops("A new $newRecord") in consequences, consequences)
        assertTrue("    out --> Watched : commit$newRecord — may flip\n" in stateFlow, stateFlow)
        assertTrue("    Watched --> out : commit$newRecord — may flip\n" in stateFlow, stateFlow)
    }

    // ── a count over a filter that counts the new record's shape on each record ──

    private val whileAPurchaseHasNoVoucher = "Member where count(Purchase where count(vouchers) < 1) > 0"

    private val whileAPurchaseHasAVoucher = "Member where count(Purchase where count(vouchers) > 0) > 0"

    private val whileAPurchaseHasNoVoucherOrMany = "Member where count(Purchase where count(vouchers) < 1 or count(vouchers) > 2) > 0"

    private val whileAVoucherIsOnAPurchaseWithFew = "Member where count(Voucher where count(Voucher) < 2) > 0"

    @Test
    fun `a voucher for the only purchase without one makes each member stop being one while a purchase has no voucher`() {
        inShop(whileAPurchaseHasNoVoucher) {
            val purchase = purchase(member("Ada"))
            assertEquals(1, entries)

            voucher(purchase)
            assertEquals(1, exits)
            assertEquals(1, entries)
        }
    }

    @Test
    fun `the reports say a new voucher can only take a member out of a count of the purchases with no voucher, and a new purchase only put one in`() {
        assertOnlyStops("Voucher", whileAPurchaseHasNoVoucher)
        assertOnlyBecomes("Purchase", whileAPurchaseHasNoVoucher)
    }

    @Test
    fun `the reports say a new voucher can only put a member into a count of the purchases with a voucher`() {
        assertOnlyBecomes("Voucher", whileAPurchaseHasAVoucher)
    }

    @Test
    fun `a voucher takes a purchase out of those with no voucher or many, and a third voucher puts it back`() {
        inShop(whileAPurchaseHasNoVoucherOrMany) {
            val purchase = purchase(member("Ada"))
            assertEquals(1, entries)

            voucher(purchase)
            assertEquals(1, exits)

            voucher(purchase)
            voucher(purchase)
            assertEquals(2, entries)
        }
    }

    @Test
    fun `the reports keep a new voucher both ways for a count of the purchases with no voucher or many`() {
        assertMovesBothWays("Voucher", whileAPurchaseHasNoVoucherOrMany)
    }

    @Test
    fun `the reports keep a new voucher both ways for a count of the vouchers while the vouchers are few`() {
        assertMovesBothWays("Voucher", whileAVoucherIsOnAPurchaseWithFew)
    }

    private val whileMuchIsSpentWithNoVoucher = "Member where sum(Purchase where count(vouchers) < 1, amount) > 100"

    private val whileMuchIsDiscountedWithNoVoucher = "Member where sum(Purchase where count(vouchers) < 1, discount) > 100"

    private val whileOverduePurchasesAreCounted = "Member where count(Purchase where payBy < today) > 0 on Nightly"

    private val whileDisputedPurchasesAreCounted = "Member where count(Purchase where status == \"disputed\") > 0"

    @Test
    fun `the reports say a new voucher can only take a member out of a sum over the purchases with no voucher when the amounts are proven positive`() {
        assertOnlyStops("Voucher", whileMuchIsSpentWithNoVoucher)
    }

    @Test
    fun `the reports keep a new voucher both ways for a sum over the purchases with no voucher when nothing proves the sign of the summed field`() {
        assertMovesBothWays("Voucher", whileMuchIsDiscountedWithNoVoucher)
    }

    @Test
    fun `the reports say time passing can only put a member into a count of the purchases that are overdue`() {
        val consequences = consequencesOf(whileOverduePurchasesAreCounted)

        assertTrue(becomes("Time passing") in consequences, consequences)
        assertTrue(stops("Time passing") !in consequences, consequences)
    }

    @Test
    fun `the reports keep a rule setting the status both ways for a count of the purchases with that status`() {
        val consequences = consequencesOf(whileDisputedPurchasesAreCounted)

        assertTrue(becomes("RecordDispute setting Purchase's status") in consequences, consequences)
        assertTrue(stops("RecordDispute setting Purchase's status") in consequences, consequences)
    }

    // ── a refinement named as the collection ──

    private val withALargePurchase = "Member where exists (LargePurchase)"

    private val whileLargePurchasesAreCounted = "Member where count(LargePurchase) > 0"

    private val whileAPurchaseIsAmongFew = "Member where exists (PurchaseAmongFew)"

    private val whilePurchasesAmongFewAreCounted = "Member where count(PurchaseAmongFew) > 0"

    private val whileAPurchaseIsOverdue = "Member where exists (OverduePurchase) on Nightly"

    private val whileAPurchaseIsDisputed = "Member where exists (DisputedPurchase)"

    @Test
    fun `a large purchase makes each member one while a large purchase exists, and a small purchase after it moves no member`() {
        inShop(withALargePurchase) {
            val ada = member("Ada")
            purchase(ada, amount = 10)
            assertEquals(0, entries)

            purchase(ada, amount = 60)
            assertEquals(1, entries)

            purchase(ada, amount = 10)
            assertEquals(0, exits)
        }
    }

    @Test
    fun `the reports say a new purchase can only put a member into a test or a count of a refinement that reads the purchase's own fields`() {
        assertOnlyBecomes("Purchase", withALargePurchase)
        assertOnlyBecomes("Purchase", whileLargePurchasesAreCounted)
    }

    @Test
    fun `a first purchase makes each member one while a purchase is among few, and a third purchase makes each stop`() {
        inShop(whileAPurchaseIsAmongFew) {
            val ada = member("Ada")
            purchase(ada)
            assertEquals(1, entries)

            purchase(ada)
            purchase(ada)
            assertEquals(1, exits)
        }
    }

    @Test
    fun `the reports keep a new purchase both ways for a test or a count of a refinement that counts the purchases`() {
        assertMovesBothWays("Purchase", whileAPurchaseIsAmongFew)
        assertMovesBothWays("Purchase", whilePurchasesAmongFewAreCounted)
    }

    @Test
    fun `the reports say a new purchase can only put a member into a test of a refinement that reads time, and time passing is kept both ways`() {
        assertOnlyBecomes("Purchase", whileAPurchaseIsOverdue)

        val consequences = consequencesOf(whileAPurchaseIsOverdue)
        assertTrue(becomes("Time passing") in consequences, consequences)
        assertTrue(stops("Time passing") in consequences, consequences)
    }

    @Test
    fun `the reports say a new purchase can only put a member into a test of a refinement that reads a field a rule sets, and the rule is kept both ways`() {
        assertOnlyBecomes("Purchase", whileAPurchaseIsDisputed)

        val consequences = consequencesOf(whileAPurchaseIsDisputed)
        assertTrue(becomes("RecordDispute setting Purchase's status") in consequences, consequences)
        assertTrue(stops("RecordDispute setting Purchase's status") in consequences, consequences)
    }

    // ── a source that is not the last of a collection with several sources ──

    private val withADisputedCharge = "Member where exists (tickets as tix, charges as ch where tix.subject == ch.reference)"

    private val withAChargeDisputedOnce =
        "Member where exists (tickets as tix, charges as ch where tix.subject == ch.reference and count(Ticket where subject == ch.reference) < 2)"

    @Test
    fun `a ticket quoting a charge of its member makes the member one with a disputed charge, and so does a charge a ticket already quotes`() {
        inShop(withADisputedCharge) {
            val ada = member("Ada")
            charge(ada, "A1")
            assertEquals(0, entries)

            ticket(ada, "A1")
            assertEquals(1, entries)

            val grace = member("Grace")
            ticket(grace, "B2")
            assertEquals(1, entries)

            charge(grace, "B2")
            assertEquals(2, entries)
            assertEquals(0, exits)
        }
    }

    @Test
    fun `the reports say a new ticket and a new charge can each only put a member into a test of the member's tickets and charges together`() {
        assertOnlyBecomes("Ticket", withADisputedCharge)
        assertOnlyBecomes("Charge", withADisputedCharge)
    }

    @Test
    fun `a second ticket quoting a charge makes its member stop being one with a charge disputed once`() {
        inShop(withAChargeDisputedOnce) {
            val ada = member("Ada")
            charge(ada, "A1")
            ticket(ada, "A1")
            assertEquals(1, entries)

            ticket(member("Grace"), "A1")
            assertEquals(1, exits)
        }
    }

    @Test
    fun `the reports keep a new ticket both ways when the filter over tickets and charges counts the tickets, and a new charge one way`() {
        assertMovesBothWays("Ticket", withAChargeDisputedOnce)
        assertOnlyBecomes("Charge", withAChargeDisputedOnce)
    }

    // ── examples/membership/membership.velle ──

    @Test
    fun `membership - the rule FileTicket creating a ticket can only make a member one with a disputed charge`() {
        val membership = java.io.File("../examples/membership/membership.velle").readText()
        val consequences = SpecComparison.report(SpecVersion("empty.velle", ""), SpecVersion("membership.velle", membership))
            .substringAfter("## What that changes")

        assertTrue("- FileTicket creating a Ticket can now make a Member become a MemberWithDisputedCharge." in consequences, consequences)
        assertTrue("- FileTicket creating a Ticket can now make a Member stop being a MemberWithDisputedCharge." !in consequences, consequences)
    }
}
