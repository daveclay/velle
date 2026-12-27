package velle.translation

import velle.Value
import java.math.BigInteger
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * How an example is put in words for an author (`Example.describedInWords`), and which texts it shows
 * (`Example.withReadableTexts`): several records of one shape are told apart by their place, a reference says
 * whether its record is described above or below, and a text the solver made up is shown as a letter only when the
 * runtime confirms the example with that letter in it.
 */
class ExampleInWordsTest {

    private fun record(shape: String, number: Long) = ExampleRecord(shape, BigInteger.valueOf(number))

    private fun text(value: String) = ExampleValue.Of(Value.VText(value))

    private fun example(subject: ExampleRecord, fields: Map<ExampleRecord, Map<String, ExampleValue>>) =
        Example(subject, fields, now = null, zone = ZoneOffset.UTC)

    private val remove = record("Remove", 1)
    private val order = record("Order", 2)
    private val removedItem = record("LineItem", 3)
    private val looseItem = record("LineItem", 4)
    private val keptItem = record("LineItem", 5)

    @Test
    fun `three records of one shape are told apart by their place, and a shape described once keeps its plain name`() {
        val threeLineItems = example(remove, linkedMapOf(
            remove to mapOf("item" to ExampleValue.ReferenceTo(removedItem)),
            removedItem to linkedMapOf("order" to ExampleValue.ReferenceTo(order), "sku" to text("")),
            order to mapOf("code" to text("")),
            looseItem to linkedMapOf("sku" to text(""), "order" to ExampleValue.Absent),
            keptItem to linkedMapOf("sku" to text(""), "order" to ExampleValue.ReferenceTo(order)),
        ))
        assertEquals(
            "a Remove with item the first LineItem below, and a first LineItem with order the Order below and sku \"\", " +
                "and an Order with code \"\", and a second LineItem with sku \"\" and no order, " +
                "and a third LineItem with sku \"\" and order the Order above",
            threeLineItems.describedInWords("Remove"),
        )
    }

    @Test
    fun `records past the tenth of one shape take the English ordinal suffix`() {
        val records = (1L..23L).map { place -> record("Fill", place) }
        val manyFills = example(records.first(), linkedMapOf(*records.map { fill -> fill to mapOf("lot" to ExampleValue.Absent) }.toTypedArray()))
        val words = manyFills.describedInWords("Fill")
        listOf("an 11th Fill", "a 12th Fill", "a 13th Fill", "a 21st Fill", "a 22nd Fill", "a 23rd Fill").forEach { expected ->
            assertEquals(true, expected in words, "expected \"$expected\" in: $words")
        }
    }

    @Test
    fun `a record that refers to itself is said to, and one that refers to the first record names it`() {
        val manager = record("Employee", 1)
        val report = record("Employee", 2)
        val twoEmployees = example(manager, linkedMapOf(
            manager to mapOf("manager" to ExampleValue.ReferenceTo(manager)),
            report to mapOf("manager" to ExampleValue.ReferenceTo(manager)),
        ))
        assertEquals(
            "a first Employee with manager itself, and a second Employee with manager the first Employee above",
            twoEmployees.describedInWords("Employee"),
        )
    }

    @Test
    fun `an eighth record takes the article its place is said with`() {
        val items = (1L..8L).map { number -> record("Item", number) }
        val eightItems = example(items.first(), items.associateWith { mapOf("sku" to text("")) })
        assertEquals(true, eightItems.describedInWords("Item").endsWith("and an eighth Item with sku \"\""))
    }

    @Test
    fun `a captured value is told after the record's fields, by its name`() {
        val fill = record("Fill", 1)
        val waitingFill = Example(
            fill,
            linkedMapOf(fill to mapOf("quantity" to ExampleValue.Of(Value.VNum(java.math.BigDecimal.valueOf(-1))))),
            now = null,
            zone = ZoneOffset.UTC,
            captured = mapOf(fill to mapOf(CapturedName("ReadyForPickup", "readyOn") to Value.VDate(java.time.LocalDate.of(2026, 1, 2)))),
        )
        assertEquals("a Fill with quantity -1 and readyOn 2026-01-02", waitingFill.describedInWords("Fill"))
    }

    @Test
    fun `the values a many field holds are told as a list, and a made-up text among them becomes the letter it is elsewhere`() {
        val reading = record("Reading", 1)
        val field = record("Field", 2)
        val readingOfAnOption = example(reading, linkedMapOf(
            reading to mapOf("value" to text("!4!")),
            field to mapOf("options" to ExampleValue.Of(Value.VVals(listOf(Value.VText("!4!"), Value.VText("red"))))),
        ))
        assertEquals(
            "a Reading with value \"A\", and a Field with options [\"A\", \"red\"]",
            readingOfAnOption.withReadableTexts().describedInWords("Reading"),
        )
    }

    @Test
    fun `a record no other refers to can be left out, and the subject and a record referred to cannot`() {
        val twoLineItems = example(remove, linkedMapOf(
            remove to mapOf("item" to ExampleValue.ReferenceTo(removedItem)),
            removedItem to mapOf("order" to ExampleValue.ReferenceTo(order)),
            order to mapOf("code" to text("")),
            looseItem to mapOf("sku" to text("")),
        ))
        assertEquals(setOf(remove, removedItem, order), twoLineItems.without(looseItem)?.fields?.keys)
        assertEquals(listOf(null, null, null), listOf(remove, removedItem, order).map { record -> twoLineItems.without(record) })
    }

    private val renameField = record("RenameField", 1)
    private val renamed = record("Field", 2)
    private val other = record("Field", 3)

    private fun rename(newName: String, kindName: String, nameBefore: String) = example(renameField, linkedMapOf(
        renameField to linkedMapOf("field" to ExampleValue.ReferenceTo(renamed), "newName" to text(newName)),
        renamed to linkedMapOf("kindName" to text(kindName), "name" to text(nameBefore)),
        other to linkedMapOf("kindName" to text(kindName), "name" to text(newName)),
    ))

    @Test
    fun `texts the solver made up become letters, the same letter for the same text, and every other text is kept`() {
        assertEquals(rename(newName = "A", kindName = "B", nameBefore = "open"), rename("!1!", "!2!", "open").withReadableTexts())
    }

    @Test
    fun `a letter the example already holds is not given to a made-up text`() {
        assertEquals(rename(newName = "B", kindName = "C", nameBefore = "A"), rename("!1!", "!2!", "A").withReadableTexts())
    }

    @Test
    fun `the example with letters is the one shown when the runtime confirms it`() {
        val asTheSolverGaveIt = rename("!1!", "!2!", "")
        val (shown, outcome) = asTheSolverGaveIt.replayedWithReadableTexts("confirmed") { "confirmed" }
        assertEquals(rename("A", "B", "") to "confirmed", shown to outcome)
    }

    @Test
    fun `the example as the solver gave it is the one shown when the runtime does not confirm it with letters`() {
        val asTheSolverGaveIt = rename("!1!", "!2!", "")
        val (shown, outcome) = asTheSolverGaveIt.replayedWithReadableTexts("confirmed") { replayed ->
            if (replayed == asTheSolverGaveIt) "confirmed" else "disagreed"
        }
        assertEquals(asTheSolverGaveIt to "confirmed", shown to outcome)
    }

    @Test
    fun `an example with no made-up text is replayed once, as it is`() {
        val plain = rename("bolt", "part", "nut")
        val replayed = mutableListOf<Example>()
        val (shown, _) = plain.replayedWithReadableTexts("confirmed") { example -> replayed += example; "confirmed" }
        assertEquals(listOf(plain) to plain, replayed to shown)
    }
}
