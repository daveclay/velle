package velle.rules

import velle.*
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs

/**
 * What happens today when two parts of one act, or an act and one of its parts, name one stored record that rules
 * then change or delete. The compiler accepts each spec. Pins the findings of OQ345.
 */
class PartsNamingOneRecordProbeTest {

    private fun survey(name: String): String {
        val path = "working-docs/examples/survey/80-act-parts-$name.velle"
        return listOf(File(path), File("../$path")).first { file -> file.exists() }.readText()
    }

    private fun idOfAccepted(result: CommitResult): Long = assertIs<CommitResult.Accepted>(result, "refused: $result").id

    /** A stored order with items of quantity 1, 2, and 3. */
    private inner class Shop(val system: VelleSystem, private val itemFields: Map<String, Any?>) {
        val order = idOfAccepted(system.commit("Order", mapOf("customerName" to "Ada"), mapOf("orderItems" to listOf(1, 2, 3).map(::newItem))))
        val items = system.instancesOf("OrderItem")

        fun newItem(quantity: Int): Map<String, Any?> = itemFields + mapOf("quantity" to quantity)

        fun quantities() = system.instancesOf("OrderItem").map { item -> system.get(item, "quantity").toString() }

        fun revise(removed: List<Long>? = null, parts: Map<String, List<Map<String, Any?>>> = emptyMap()): CommitResult {
            val references = if (removed == null) emptyMap() else mapOf("removedItems" to removed)
            return system.commit("ReviseOrder", mapOf("order" to order) + references, parts)
        }

        fun change(item: Long, quantity: Int) = mapOf("item" to item, "quantity" to quantity)
    }

    private fun inShop(name: String, steps: Shop.() -> Unit) {
        val source = survey(name)
        assertEquals(emptyList(), Validator.validate(source))
        val system = VelleSystem(Model(Parser.parse(source)))
        system.scope {
            val itemFields = if (name == "bulk-change-workaround") mapOf("product" to idOfAccepted(system.commit("Product", mapOf("sku" to "lamp")))) else emptyMap()
            Shop(system, itemFields).steps()
        }
    }

    @Test
    fun `an item changed by a part and removed by the act is an internal error`() = inShop("change-and-remove-accepted") {
        assertFailsWith<VelleRuntimeError> { revise(listOf(items[0]), mapOf("changedItems" to listOf(change(items[0], 10)))) }
        assertEquals(listOf("1", "2", "3"), quantities())
    }

    @Test
    fun `the last of two changes to one item wins`() = inShop("change-twice-accepted") {
        idOfAccepted(revise(parts = mapOf("changedItems" to listOf(change(items[0], 10), change(items[0], 11)))))
        assertEquals(listOf("11", "2", "3"), quantities())
    }

    @Test
    fun `two additions to one item both count, in either order`() = inShop("add-twice-accepted") {
        idOfAccepted(revise(parts = mapOf("changedItems" to listOf(change(items[0], 10), change(items[0], 20)))))
        idOfAccepted(revise(parts = mapOf("changedItems" to listOf(change(items[1], 20), change(items[1], 10)))))
        assertEquals(listOf("31", "32", "3"), quantities())
    }

    @Test
    fun `the order of two parts shows when a step doubles and then adds`() {
        fun firstQuantityAfter(vararg changes: Int): String {
            var quantity = ""
            inShop("order-dependent-accepted") {
                idOfAccepted(revise(parts = mapOf("changedItems" to changes.map { amount -> change(items[0], amount) })))
                quantity = quantities().first()
            }
            return quantity
        }
        assertEquals("44", firstQuantityAfter(10, 20))
        assertEquals("54", firstQuantityAfter(20, 10))
    }

    @Test
    fun `one item removed by two parts is an internal error`() = inShop("remove-twice-accepted") {
        val removal = mapOf("item" to items[0])
        assertFailsWith<VelleRuntimeError> { revise(parts = mapOf("removedItems" to listOf(removal, removal))) }
        assertEquals(listOf("1", "2", "3"), quantities())
    }

    @Test
    fun `an item that two kinds of part write keeps only one of the two values`() = inShop("two-kinds-write-accepted") {
        idOfAccepted(revise(parts = mapOf("changedItems" to listOf(change(items[0], 10)), "cancelledItems" to listOf(mapOf("item" to items[0])))))
        assertEquals(listOf("0", "2", "3"), quantities())
    }

    @Test
    fun `with a constraint for each conflict, one act adds, changes, and removes, and each conflict is refused`() = inShop("bulk-change-workaround") {
        assertIs<CommitResult.Refused>(revise(listOf(items[0]), mapOf("changedItems" to listOf(change(items[0], 10)))))
        assertIs<CommitResult.Refused>(revise(emptyList(), mapOf("changedItems" to listOf(change(items[0], 10), change(items[0], 11)))))
        assertEquals(listOf("1", "2", "3"), quantities())
        idOfAccepted(revise(listOf(items[1]), mapOf("changedItems" to listOf(change(items[0], 10)), "addedItems" to listOf(newItem(7)))))
        assertEquals(listOf("10", "3", "7"), quantities())
    }
}
