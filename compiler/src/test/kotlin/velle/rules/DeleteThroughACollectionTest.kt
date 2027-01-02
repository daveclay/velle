package velle.rules

import velle.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * A delete through a collection, `delete order.lineItems`, deletes each record of the collection in the one
 * transaction, and a filter, `delete (order.lineItems where sku == "x")`, deletes each record that meets the filter.
 * The checks of deleting a record judge each record as they judge a delete of one record (Reference §12, "Deletion").
 */
class DeleteThroughACollectionTest {

    private fun diagnostics(source: String): List<Diagnostic> = Validator.validate(source)

    private fun orders(deleteStatement: String) = """
        shape Order as act { code: text }
        shape LineItem as act { order: one Order? initially required, sku: text }
        act Wipe { order: one Order }
        rule ApplyWipe when Wipe { $deleteStatement }
    """.trimIndent()

    private fun system(source: String): VelleSystem {
        val model = Model(Parser.parse(source))
        check(model.diagnostics.isEmpty()) { model.diagnostics.toString() }
        return VelleSystem(model)
    }

    private fun accepted(result: CommitResult): Ref.Persisted =
        assertIs<CommitResult.Accepted>(result, "refused: $result").ref ?: error("transient")

    /** The skus of the line items left after a Wipe of the first of two orders, each with two line items. */
    private fun skusLeftAfterWipe(deleteStatement: String): List<String> {
        val system = system(orders(deleteStatement))
        return system.scope {
            val first = accepted(system.commit("Order", mapOf("code" to "first")))
            val second = accepted(system.commit("Order", mapOf("code" to "second")))
            for (sku in listOf("x", "y")) {
                accepted(system.commit("LineItem", mapOf("order" to system.idOf(first), "sku" to sku)))
                accepted(system.commit("LineItem", mapOf("order" to system.idOf(second), "sku" to sku)))
            }
            val wipe = system.commit("Wipe", mapOf("order" to system.idOf(first)))
            assertIs<CommitResult.Accepted>(wipe, "refused: $wipe")
            system.instancesOf("LineItem").map { lineItem ->
                val order = system.get(lineItem, "order") as Long
                "${system.get(order, "code")}:${system.get(lineItem, "sku")}"
            }.sorted()
        }
    }

    @Test
    fun `a delete through a collection validates`() {
        val found = diagnostics(orders("delete order.lineItems"))
        assertTrue(found.isEmpty(), "expected no diagnostic, got: $found")
    }

    @Test
    fun `a delete through a collection deletes each record of the collection and no other`() {
        assertEquals(listOf("second:x", "second:y"), skusLeftAfterWipe("delete order.lineItems"))
    }

    @Test
    fun `a filtered delete deletes each record that meets the filter`() {
        assertEquals(listOf("first:y", "second:x", "second:y"), skusLeftAfterWipe("delete (order.lineItems where sku == \"x\")"))
    }

    @Test
    fun `a filtered delete validates and prints as written`() {
        val source = orders("delete (order.lineItems where sku == \"x\")")
        val found = diagnostics(source)
        assertTrue(found.isEmpty(), "expected no diagnostic, got: $found")
        val printed = Parser.parse(source).joinToString("\n") { declaration -> Printer.print(declaration) }
        assertTrue("delete (order.lineItems where sku == \"x\")" in printed, printed)
    }

    @Test
    fun `a filter on a delete of one record is refused`() {
        val found = diagnostics(orders("delete (order where code == \"x\")"))
        assertTrue(found.any { diagnostic -> diagnostic.code == "V23" && "filter" in diagnostic.message },
            "expected a V23 about the filter, got: $found")
    }

    @Test
    fun `a nightly delete through a collection of records others may point at is refused`() {
        val source = """
            shape Order as act { code: text, closing: boolean initially false }
            shape LineItem as act { order: one Order? initially required, sku: text }
            shape Shipment as act { item: one LineItem }
            rule SweepClosing when (Order where closing) on Nightly { delete lineItems }
        """.trimIndent()
        val found = diagnostics(source)
        assertTrue(found.any { diagnostic -> diagnostic.code == "V24" && "Shipment" in diagnostic.message },
            "expected a V24 naming the Shipment that may point at a line item, got: $found")
    }

    /** A nightly sweep of closing orders whose line items a Shipment may point at, with the free and held refinements. */
    private fun nightlySweep(deleteStatement: String) = """
        shape Order as act { code: text, closing: boolean initially false }
        shape LineItem as act { order: one Order? initially required, sku: text }
        shape Shipment as act { item: one LineItem }
        shape FreeLineItem = LineItem where this is not held
        shape HeldLineItem = LineItem where this is held
        rule SweepClosing when (Order where closing) on Nightly { $deleteStatement }
    """.trimIndent()

    private fun heldRecordRefusals(deleteStatement: String): List<Diagnostic> =
        diagnostics(nightlySweep(deleteStatement)).filter { diagnostic -> diagnostic.code == "V24" }

    @Test
    fun `a nightly delete filtered to a refinement of the records not held is accepted`() {
        val found = heldRecordRefusals("delete (lineItems where FreeLineItem)")
        assertTrue(found.isEmpty(), "expected no V24, got: $found")
    }

    @Test
    fun `a nightly delete filtered to the records outside a refinement of the held records is accepted`() {
        val found = heldRecordRefusals("delete (lineItems where not HeldLineItem)")
        assertTrue(found.isEmpty(), "expected no V24, got: $found")
    }

    @Test
    fun `a nightly delete whose filter joins the refinement to another test with and is accepted`() {
        val found = heldRecordRefusals("delete (lineItems where sku != \"\" and FreeLineItem)")
        assertTrue(found.isEmpty(), "expected no V24, got: $found")
    }

    @Test
    fun `a nightly delete whose filter joins the refinement to another test with or is refused`() {
        val found = heldRecordRefusals("delete (lineItems where FreeLineItem or sku == \"x\")")
        assertTrue(found.isNotEmpty(), "expected a V24, since a held line item with sku x would be deleted")
    }

    @Test
    fun `a nightly delete filtered with this is not held is refused, since this is the order`() {
        val found = heldRecordRefusals("delete (lineItems where this is not held)")
        assertTrue(found.isNotEmpty(), "expected a V24, since the filter tests the order and not each line item")
    }

    @Test
    fun `a nightly delete filtered to the held records is refused`() {
        val found = heldRecordRefusals("delete (lineItems where HeldLineItem)")
        assertTrue(found.isNotEmpty(), "expected a V24")
    }

    @Test
    fun `the refusal of a nightly delete through a collection advises the filter`() {
        val found = heldRecordRefusals("delete lineItems")
        assertTrue(found.any { diagnostic ->
            "shape FreeLineItem = LineItem where this is not held" in diagnostic.message &&
                "delete (lineItems where FreeLineItem)" in diagnostic.message
        }, "expected the V24 to advise the filter, got: $found")
    }

    @Test
    fun `the advised filter keeps the author's own filter`() {
        val found = heldRecordRefusals("delete (lineItems where sku != \"\")")
        assertTrue(found.any { diagnostic -> "delete (lineItems where sku != \"\" and FreeLineItem)" in diagnostic.message },
            "expected the V24 to join the refinement to the author's filter, got: $found")
    }

    @Test
    fun `a delete through a collection that may delete a guard's evidence is refused`() {
        val source = """
            shape Account as act { name: text }
            shape Deposit as act { account: one Account? initially required, amount: integer }
            shape LargeDeposit = Deposit where amount > 100
            shape Credit as act { account: one Account }
            rule ApplyLarge when (Account where not exists (LargeDeposit where account == this)) { Credit from { account: this } }
            act Purge { account: one Account }
            rule ApplyPurge when Purge { delete account.deposits }
        """.trimIndent()
        val found = diagnostics(source)
        assertTrue(found.any { diagnostic -> diagnostic.code == "V25" }, "expected a V25, got: $found")
    }

    @Test
    fun `a filtered delete that keeps away from a guard's evidence is accepted`() {
        val source = """
            shape Account as act { name: text }
            shape Deposit as act { account: one Account? initially required, amount: integer }
            shape LargeDeposit = Deposit where amount > 100
            shape Credit as act { account: one Account }
            rule ApplyLarge when (Account where not exists (LargeDeposit where account == this)) { Credit from { account: this } }
            act Purge { account: one Account }
            rule ApplyPurge when Purge { delete (account.deposits where amount <= 100) }
        """.trimIndent()
        val found = diagnostics(source).filter { diagnostic -> diagnostic.code == "V25" }
        assertTrue(found.isEmpty(), "expected no V25, got: $found")
    }

    private fun sellersListings(deleteStatement: String) = """
        shape Seller as act { name: text }
        shape Listing as act { seller: one Seller? initially required, price: integer }
        shape PricedListing = Listing where price > 100 {
            undeletable
        }
        act CloseSeller { seller: one Seller }
        rule ApplyClose when CloseSeller { $deleteStatement }
    """.trimIndent()

    @Test
    fun `a delete through a collection that reaches an undeletable record is refused`() {
        val found = diagnostics(sellersListings("delete seller.listings"))
        assertTrue(found.any { diagnostic -> diagnostic.code == "V27" }, "expected a V27, got: $found")
    }

    @Test
    fun `a filtered delete that keeps away from an undeletable record is accepted`() {
        val found = diagnostics(sellersListings("delete (seller.listings where price <= 100)")).filter { diagnostic -> diagnostic.code == "V27" }
        assertTrue(found.isEmpty(), "expected no V27, got: $found")
    }

    @Test
    fun `the filter the V27 message suggests is accepted`() {
        val found = diagnostics(sellersListings("delete (seller.listings where not PricedListing)")).filter { diagnostic -> diagnostic.code == "V27" }
        assertTrue(found.isEmpty(), "expected no V27, got: $found")
    }

    @Test
    fun `a nightly delete through a collection is judged against the constraints it may break`() {
        val source = """
            shape Order as act { shipped: boolean }
            shape Payment { order: one Order, amount: decimal, disputed: boolean }
            never (Order where shipped and not exists Payment for this)
            act Pay { order: one Order, amount: decimal }
            rule RecordPay when Pay { Payment from { order: order, amount: amount, disputed: false } }
            rule DropDisputed when (Order where exists (Payment where order == this and disputed)) on Nightly {
                delete (payments where disputed)
            }
        """.trimIndent()
        val judged = Validator.validate(source).filter { diagnostic -> diagnostic.code == "V26" } +
            Validator.notices(source).filter { notice -> "DropDisputed" in notice.message }
        assertTrue(judged.isNotEmpty(), "expected a V26 or a notice for DropDisputed")
    }

    @Test
    fun `a filter that names no field of the collection's records is refused`() {
        val found = diagnostics(orders("delete (order.lineItems where colour == \"red\")"))
        assertTrue(found.any { diagnostic -> diagnostic.code == "F1" && "colour" in diagnostic.message }, "expected an F1 naming colour, got: $found")
    }
}
