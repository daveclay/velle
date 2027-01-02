package velle.rules

import velle.*
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * One act and its parts that reach one stored record (Reference §6, "When two parts of an act change the
 * same record"; checks.md V1, V8, V15, V23). The running system refuses an act that makes conflicting changes to one
 * record, and the compiler refuses a rule whose result would depend on the order of the parts.
 */
class PartsNamingOneRecordTest {

    /** A shop whose orders are revised by one act; [act] opens the act, and [rest] holds its parts and the rules. */
    private fun shop(act: String, rest: String, itemFields: String = "quantity: integer", stored: Boolean = false) = """
        shape Order as act { customerName: text } with orderItems
        shape OrderItem {
            order: one Order
            $itemFields
        }
        shape OrderRevision { order: one Order }
        rule RecordRevision when ReviseOrder { OrderRevision from { order: order } }
        ${if (stored) "shape ReviseOrder as act" else "act ReviseOrder"} {
            order: one Order
            $act
        ${if (stored) rest else rest.replace(partDeclaration, "transient shape $1 {")}
    """.trimIndent()

    /** A shape that points back at the act, which arrives with the act and is stored only when the act is. */
    private val partDeclaration get() = Regex("""(?<!transient )shape (\w+) \{(?=\s*reviseOrder: one ReviseOrder)""")

    private val changedItem = "shape ChangedItem { reviseOrder: one ReviseOrder, item: one OrderItem, quantity: integer }"
    private val removedItem = "shape RemovedItem { reviseOrder: one ReviseOrder, item: one OrderItem }"
    private val setQuantity = "rule ChangeItem when ChangedItem { item.quantity = quantity }"

    /** A stored order with items of quantity 1, 2, and 3. */
    private inner class Shop(val system: VelleSystem, otherFields: Map<String, Any?>) {
        val order = idOfAccepted(system.commit("Order", mapOf("customerName" to "Ada"),
            mapOf("orderItems" to listOf(1, 2, 3).map { quantity -> otherFields + mapOf("quantity" to quantity) })))
        val items = system.instancesOf("OrderItem")

        fun quantities() = system.instancesOf("OrderItem").map { item -> system.get(item, "quantity").toString() }

        fun revise(parts: Map<String, List<Map<String, Any?>>>, fields: Map<String, Any?> = emptyMap()): CommitResult =
            system.commit("ReviseOrder", mapOf("order" to order) + fields, parts)

        fun change(item: Int, quantity: Int) = mapOf("item" to items[item], "quantity" to quantity)
        fun naming(item: Int) = mapOf("item" to items[item])
    }

    private fun idOfAccepted(result: CommitResult): Long = assertIs<CommitResult.Accepted>(result, "refused: $result").id

    /** Runs [steps] with the rules of a commit fired in the order written, and again in the reverse order. */
    private fun inBothOrders(source: String, otherFields: Map<String, Any?> = emptyMap(), steps: Shop.() -> Unit) {
        assertEquals(emptyList(), Validator.validate(source))
        for (reversed in listOf(false, true)) {
            val system = VelleSystem(Model(Parser.parse(source)))
            if (reversed) system.firingOrder = { pending -> pending.reversed() }
            system.scope { Shop(system, otherFields).steps() }
        }
    }

    private fun opposingIn(result: CommitResult): OpposingChanges =
        assertNotNull(assertIs<CommitResult.Refused>(result).rejection?.opposingChanges, "$result")

    private fun messagesOf(source: String, check: String) =
        Validator.validate(source).filter { diagnostic -> diagnostic.code == check }.map { diagnostic -> diagnostic.message }

    // ── one rule, two parts ──────────────────────────────────────────────────

    @Test
    fun `two parts that set one field to different values are refused, naming the record, the field, and the values`() {
        val source = shop("} with changedItems", "$changedItem\n$setQuantity")
        val system = VelleSystem(Model(Parser.parse(source)))
        system.scope {
            val shop = Shop(system, emptyMap())
            val refused = assertIs<CommitResult.Refused>(shop.revise(mapOf("changedItems" to listOf(shop.change(0, 10), shop.change(0, 11)))))
            val opposing = opposingIn(refused)
            assertEquals("OrderItem", opposing.record?.shape)
            assertEquals(listOf("ChangeItem", "ChangeItem"), listOf(opposing.first.rule, opposing.second.rule))
            assertContains(refused.reason, "ReviseOrder refused: the act makes conflicting changes to OrderItem#")
            assertContains(refused.reason, "sets quantity to 10, by rule ChangeItem")
            assertContains(refused.reason, "sets quantity to 11, by rule ChangeItem")
            assertEquals(listOf("1", "2", "3"), shop.quantities())
            assertEquals(emptyList(), system.instancesOf("OrderRevision"))
        }
    }

    @Test
    fun `two parts that agree are accepted, and so are parts for different items`() =
        inBothOrders(shop("} with changedItems", "$changedItem\n$setQuantity")) {
            idOfAccepted(revise(mapOf("changedItems" to listOf(change(0, 10), change(0, 10), change(1, 20)))))
            assertEquals(listOf("10", "20", "3"), quantities())
        }

    @Test
    fun `two parts that agree on a value that freezes the field are accepted`() {
        val frozen = "shape LargeItem = OrderItem where quantity > 100 { frozen quantity }\n" +
            "rule ChangeItem when (ChangedItem where not (item is LargeItem)) { item.quantity = quantity }\n" +
            "never (ChangedItem where item is LargeItem)"
        inBothOrders(shop("} with changedItems", "$changedItem\n$frozen")) {
            idOfAccepted(revise(mapOf("changedItems" to listOf(change(0, 200), change(0, 200)))))
            assertEquals(listOf("200", "2", "3"), quantities())
        }
    }

    @Test
    fun `two parts that add to one item both count`() {
        for (step in listOf("item.quantity + quantity", "quantity + item.quantity", "this.item.quantity + this.quantity"))
            inBothOrders(shop("} with changedItems", "$changedItem\nrule ChangeItem when ChangedItem { item.quantity = $step }")) {
                idOfAccepted(revise(mapOf("changedItems" to listOf(change(0, 10), change(0, 20)))))
                assertEquals(listOf("31", "2", "3"), quantities())
            }
    }

    @Test
    fun `the larger of two values is the same in either order`() =
        inBothOrders(shop("} with changedItems", "$changedItem\nrule ChangeItem when ChangedItem { item.quantity = max(item.quantity, quantity) }")) {
            idOfAccepted(revise(mapOf("changedItems" to listOf(change(0, 10), change(0, 20)))))
            assertEquals(listOf("20", "2", "3"), quantities())
        }

    @Test
    fun `two removals of one item delete it once`() {
        val log = "shape Removal { order: one Order, quantity: integer }\n" +
            "rule RemoveItem when RemovedItem { Removal from { order: reviseOrder.order, quantity: item.quantity }\n delete item }"
        inBothOrders(shop("} with removedItems", "$removedItem\n$log")) {
            idOfAccepted(revise(mapOf("removedItems" to listOf(naming(0), naming(0)))))
            assertEquals(listOf("2", "3"), quantities())
            assertEquals(listOf("1", "1"), system.instancesOf("Removal").map { removal -> system.get(removal, "quantity").toString() })
        }
    }

    // ── two rules ────────────────────────────────────────────────────────────

    @Test
    fun `an item the act removes and a part changes is refused in either order`() =
        inBothOrders(shop("removedItems: many OrderItem\n} with changedItems", "$changedItem\n$setQuantity\nrule RemoveItems when ReviseOrder { delete removedItems }")) {
            val opposing = opposingIn(revise(mapOf("changedItems" to listOf(change(0, 10))), mapOf("removedItems" to listOf(items[0]))))
            assertTrue(ChangeAsked.Change.Delete in listOf(opposing.first.change, opposing.second.change))
            assertEquals(listOf("1", "2", "3"), quantities())
            idOfAccepted(revise(mapOf("changedItems" to listOf(change(0, 10))), mapOf("removedItems" to listOf(items[1]))))
            assertEquals(listOf("10", "3"), quantities())
        }

    @Test
    fun `two kinds of part that set one field must agree`() {
        val cancelled = "shape CancelledItem { reviseOrder: one ReviseOrder, item: one OrderItem }\nrule CancelItem when CancelledItem { item.quantity = 0 }"
        inBothOrders(shop("} with changedItems, cancelledItems", "$changedItem\n$setQuantity\n$cancelled")) {
            opposingIn(revise(mapOf("changedItems" to listOf(change(0, 10)), "cancelledItems" to listOf(naming(0)))))
            idOfAccepted(revise(mapOf("changedItems" to listOf(change(0, 0)), "cancelledItems" to listOf(naming(0)))))
            assertEquals(listOf("0", "2", "3"), quantities())
        }
    }

    @Test
    fun `two rules over one kind of part, for two parts, must agree`() {
        val rules = "rule ChangeItem when (ChangedItem where quantity > 0) { item.quantity = quantity }\n" +
            "rule CancelItem when (ChangedItem where quantity <= 0) { item.quantity = 0 }"
        inBothOrders(shop("} with changedItems", "$changedItem\n$rules")) {
            opposingIn(revise(mapOf("changedItems" to listOf(change(0, 10), change(0, -1)))))
            idOfAccepted(revise(mapOf("changedItems" to listOf(change(0, 10), change(1, -1)))))
            assertEquals(listOf("10", "0", "3"), quantities())
        }
    }

    private val extraItem = "shape ExtraItem { reviseOrder: one ReviseOrder, item: one OrderItem, extra: integer }\n" +
        "rule AddExtra when ExtraItem { item.quantity = item.quantity + extra }"

    @Test
    fun `one rule that sets a field and one that adds to the field are refused`() =
        inBothOrders(shop("} with changedItems, extraItems", "$changedItem\n$setQuantity\n$extraItem")) {
            opposingIn(revise(mapOf("changedItems" to listOf(change(0, 10)), "extraItems" to listOf(naming(0) + ("extra" to 1)))))
            assertEquals(listOf("1", "2", "3"), quantities())
        }

    @Test
    fun `two rules that add to one field both count`() {
        val takeAway = "rule ChangeItem when ChangedItem { item.quantity = item.quantity - quantity }"
        inBothOrders(shop("} with changedItems, extraItems", "$changedItem\n$takeAway\n$extraItem")) {
            idOfAccepted(revise(mapOf("changedItems" to listOf(change(2, 1)), "extraItems" to listOf(naming(2) + ("extra" to 5)))))
            assertEquals(listOf("1", "2", "7"), quantities())
        }
    }

    @Test
    fun `two rules that write different fields of one item both take effect`() {
        val renoted = "shape RenotedItem { reviseOrder: one ReviseOrder, item: one OrderItem, note: text }\nrule RenoteItem when RenotedItem { item.note = note }"
        val source = shop("} with changedItems, renotedItems", "$changedItem\n$setQuantity\n$renoted", itemFields = "quantity: integer\nnote: text")
        inBothOrders(source, mapOf("note" to "plain")) {
            idOfAccepted(revise(mapOf("changedItems" to listOf(change(0, 10)), "renotedItems" to listOf(naming(0) + ("note" to "gift")))))
            assertEquals("10" to "gift", system.get(items[0], "quantity").toString() to system.get(items[0], "note"))
        }
    }

    @Test
    fun `an act that is kept is refused the same way`() =
        inBothOrders(shop("} with changedItems", "$changedItem\n$setQuantity", stored = true)) {
            opposingIn(revise(mapOf("changedItems" to listOf(change(0, 10), change(0, 11)))))
            assertEquals(emptyList(), system.instancesOf("ReviseOrder"))
            idOfAccepted(revise(mapOf("changedItems" to listOf(change(0, 10)))))
            idOfAccepted(revise(mapOf("changedItems" to listOf(change(0, 11)))))
            assertEquals(listOf("11", "2", "3"), quantities())
        }

    @Test
    fun `one act adds, changes, and removes items, with no constraint about the order of its parts`() {
        val added = "shape AddedItem { reviseOrder: one ReviseOrder, quantity: integer }\n" +
            "rule AddItem when AddedItem { OrderItem from { order: reviseOrder.order, quantity: quantity } }"
        val remove = "rule RemoveItems when ReviseOrder { delete removedItems }"
        inBothOrders(shop("removedItems: many OrderItem\n} with addedItems, changedItems", "$added\n$changedItem\n$setQuantity\n$remove")) {
            idOfAccepted(revise(mapOf("addedItems" to listOf(mapOf("quantity" to 7)), "changedItems" to listOf(change(0, 10))), mapOf("removedItems" to listOf(items[1]))))
            assertEquals(listOf("10", "3", "7"), quantities())
        }
    }

    // ── rules that watch what the parts change ───────────────────────────────

    private val moves = "shape Move { reviseOrder: one ReviseOrder, item: one OrderItem, amount: integer }\n" +
        "rule MoveItem when Move { item.quantity = item.quantity + amount }\n"

    @Test
    fun `a rule that watches an item sees the item after every part`() {
        val watched = moves + "shape LowItem = OrderItem where quantity < 0\nshape Reorder { item: one OrderItem }\n" +
            "rule OrderMore when LowItem { Reorder from { item: this } }"
        inBothOrders(shop("} with moves", watched)) {
            fun move(item: Int, amount: Int) = naming(item) + ("amount" to amount)
            idOfAccepted(revise(mapOf("moves" to listOf(move(0, -3), move(0, 10)))))
            assertEquals(listOf("8", "2", "3"), quantities())
            assertEquals(emptyList(), system.instancesOf("Reorder"))
            idOfAccepted(revise(mapOf("moves" to listOf(move(1, -3), move(1, -3), move(2, -1)))))
            assertEquals(listOf("8", "-4", "2"), quantities())
            assertEquals(1, system.instancesOf("Reorder").size)
        }
    }

    @Test
    fun `a watching rule still runs inside the act's transaction, and a constraint on what it does refuses the act`() {
        val watched = moves + "shape LowItem = OrderItem where quantity < 0\nshape Reorder { item: one OrderItem }\n" +
            "rule OrderMore when LowItem { Reorder from { item: this } }\nnever (Reorder where item.quantity < -5)"
        inBothOrders(shop("} with moves", watched)) {
            assertIs<CommitResult.Refused>(revise(mapOf("moves" to listOf(naming(0) + ("amount" to -5), naming(0) + ("amount" to -5)))))
            assertEquals(listOf("1", "2", "3"), quantities())
        }
    }

    // ── what the compiler refuses ────────────────────────────────────────────

    @Test
    fun `V8 refuses a step on another record whose result depends on the order of the parts`() {
        for (step in listOf("item.quantity * 2 + quantity", "quantity - item.quantity", "min(item.quantity + quantity, 10)")) {
            val messages = messagesOf(shop("} with changedItems", "$changedItem\nrule ChangeItem when ChangedItem { item.quantity = $step }"), "V8")
            assertEquals(1, messages.size, "$step: $messages")
            assertContains(messages.single(), "fires once for each 'ChangedItem' an act carries")
        }
    }

    @Test
    fun `a field that tolerates reordering takes any step`() {
        val rule = "rule ChangeItem when ChangedItem { item.quantity = item.quantity * 2 + quantity }"
        val source = shop("} with changedItems", "$changedItem\n$rule", itemFields = "quantity: integer tolerates reordering")
        assertEquals(emptyList(), Validator.validate(source))
        val system = VelleSystem(Model(Parser.parse(source)))
        system.scope {
            val shop = Shop(system, emptyMap())
            idOfAccepted(shop.revise(mapOf("changedItems" to listOf(shop.change(0, 10), shop.change(0, 20)))))
            assertEquals(listOf("44", "2", "3"), shop.quantities())
        }
    }

    @Test
    fun `a part's rule may compute its own field however it likes`() {
        val rule = "rule Halve when ChangedItem { this.quantity = this.quantity * 2 + 1 }"
        assertEquals(emptyList(), messagesOf(shop("} with changedItems", "$changedItem\n$rule", stored = true), "V8"))
    }

    @Test
    fun `V15 refuses a rule on one part that reads what a rule on another writes`() {
        val noted = "shape NotedItem { reviseOrder: one ReviseOrder, item: one OrderItem }\n" +
            "shape Note { item: one OrderItem, quantity: integer }\n" +
            "rule NoteItem when NotedItem { Note from { item: item, quantity: item.quantity } }"
        val messages = messagesOf(shop("} with changedItems, notedItems", "$changedItem\n$setQuantity\n$noted"), "V15")
        assertEquals(1, messages.size, "$messages")
        assertContains(messages.single(), "'ChangeItem' writes OrderItem.quantity, which 'NoteItem' reads in its body")
    }

    @Test
    fun `V15 refuses a rule on a part that counts what it creates`() {
        val numbered = "shape Line { order: one Order, position: integer }\nshape AddedLine { reviseOrder: one ReviseOrder }\n" +
            "rule AddLine when AddedLine { Line from { order: reviseOrder.order, position: count(reviseOrder.order.lines) + 1 } }"
        val messages = messagesOf(shop("} with addedLines", numbered), "V15")
        assertEquals(1, messages.size, "$messages")
        assertContains(messages.single(), "'AddLine' fires once for each part an act carries")
    }

    private fun correctedLater(itemField: String, body: String, clause: String = "after commit, Hourly", more: String = "") =
        shop("} with corrections", """
            shape Correction {
                reviseOrder: one ReviseOrder
                $itemField
                quantity: integer
                applied: boolean initially false
                $more
            }
            rule ApplyCorrection when (Correction where not applied) $clause {
                $body
                this.applied = true
            }
        """.trimIndent(), stored = true)

    @Test
    fun `V15 refuses a rule on a part that sets another record after the act is accepted`() {
        for (clause in listOf("after commit, Hourly", "on Hourly")) {
            val messages = messagesOf(correctedLater("item: one OrderItem", "item.quantity = quantity", clause), "V15")
            assertEquals(1, messages.size, "$clause: $messages")
            assertContains(messages.single(), "sets 'OrderItem.quantity' once for each 'Correction' an act carries")
        }
    }

    @Test
    fun `a rule on a part may run later when no value can be lost`() {
        val accepted = listOf(
            correctedLater("item: one OrderItem", "item.quantity = quantity", clause = ""),
            correctedLater("item: one OrderItem", "item.quantity = item.quantity + quantity"),
            correctedLater("item: one OrderItem", "item.quantity = 0"),
            correctedLater("item: one OrderItem unique", "item.quantity = quantity"),
            correctedLater("item: one OrderItem", "item.quantity = quantity", more = "unique (reviseOrder, item)"),
        )
        for (source in accepted) assertEquals(emptyList(), messagesOf(source, "V15"), source)
    }

    @Test
    fun `a key over another field does not keep two parts from naming one record`() {
        val source = correctedLater("item: one OrderItem", "item.quantity = quantity", more = "unique (item, quantity)")
        assertEquals(1, messagesOf(source, "V15").size)
    }

    @Test
    fun `two rules on the act itself are still the compiler's to refuse`() {
        val rules = "$changedItem\nrule Keep when ReviseOrder { kept.quantity = 1 }\nrule Drop when ReviseOrder { delete dropped }"
        val messages = messagesOf(shop("kept: one OrderItem\ndropped: one OrderItem\n} with changedItems", rules), "V23")
        assertEquals(1, messages.size, "$messages")
        assertNull(messages.singleOrNull { message -> "different shapes" in message })
    }
}
