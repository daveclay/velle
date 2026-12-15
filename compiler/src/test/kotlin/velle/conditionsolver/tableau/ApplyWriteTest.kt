package velle.conditionsolver.tableau

import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** `ApplyWrite` changes the records of an example, and nothing else. */
class ApplyWriteTest {
    private fun wholeNumber(value: Int) = ExNumber(BigDecimal(value), true)

    private val before = Example(
        listOf(
            ExampleRecord(0, "Move", "the act", mapOf("qty" to wholeNumber(5)), mapOf("item" to 1)),
            ExampleRecord(1, "Item", "an item", mapOf("qty" to wholeNumber(1), "note" to ExText("old")), mapOf("owner" to 2)),
            ExampleRecord(2, "Owner", "an owner", mapOf("name" to ExText("o"))),
        ),
        now = ExDateTime(BigDecimal("100.5")),
        today = ExDate(BigDecimal(100)),
    )

    @Test
    fun `an assignment sets the field and leaves every other record and field as they were`() {
        val after = ApplyWrite.apply(before, listOf(Write.Assign(1, "qty", wholeNumber(7))))
        assertEquals(wholeNumber(7), after.record(1)!!.values["qty"])
        assertEquals(ExText("old"), after.record(1)!!.values["note"])
        assertEquals(2, after.record(1)!!.links["owner"])
        assertEquals(wholeNumber(5), after.record(0)!!.values["qty"])
        // The example that was passed in is not changed.
        assertEquals(wholeNumber(1), before.record(1)!!.values["qty"])
        assertEquals(before.now, after.now)
    }

    @Test
    fun `an assignment can make a field absent, and can point a link at another record`() {
        val after = ApplyWrite.apply(before, listOf(Write.Assign(1, "note", null), Write.Assign(1, "owner", ExRecordRef(0))))
        assertNull(after.record(1)!!.values["note"])
        assertEquals(true, after.record(1)!!.values.containsKey("note"))
        assertEquals(0, after.record(1)!!.links["owner"])
    }

    @Test
    fun `a creation adds a record with the next free id, whose links are kept apart from its values`() {
        val after = ApplyWrite.apply(before, listOf(Write.Create("Item", mapOf("qty" to wholeNumber(9), "owner" to ExRecordRef(2), "note" to null))))
        val made = after.record(3)!!
        assertEquals("Item", made.shape)
        assertEquals(wholeNumber(9), made.values["qty"])
        assertEquals(2, made.links["owner"])
        assertEquals(true, made.values.containsKey("note") && made.values["note"] == null)
        assertEquals(4, after.records.size)
        assertEquals(3, before.records.size)
    }

    @Test
    fun `a deletion removes the record and leaves the pointers to the record dangling`() {
        val after = ApplyWrite.apply(before, listOf(Write.Delete(1)))
        assertNull(after.record(1))
        assertEquals(1, after.record(0)!!.links["item"])
        assertEquals(listOf(0, 2), after.records.map { it.id })
    }

    @Test
    fun `the writes are applied in order`() {
        val after = ApplyWrite.apply(before, listOf(Write.Create("Item", mapOf("qty" to wholeNumber(1))), Write.Assign(3, "qty", wholeNumber(2)), Write.Delete(1)))
        assertEquals(wholeNumber(2), after.record(3)!!.values["qty"])
        assertNull(after.record(1))
    }
}
