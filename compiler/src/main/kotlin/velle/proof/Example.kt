package velle.proof

import velle.EnumType
import velle.Model
import velle.VType
import velle.Value
import java.math.BigDecimal
import java.math.BigInteger
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID

/** One record of an example: its shape, and the number the prover named it by. */
data class ExampleRecord(val shape: String, val number: BigInteger)

/** A field's value in an example: a value, a reference to another record of the example, or absent. */
sealed interface ExampleValue {
    data class Of(val value: Value) : ExampleValue
    data class ReferenceTo(val record: ExampleRecord) : ExampleValue
    data object Absent : ExampleValue
}

/** A captured value by its name: [name], captured when a record entered [refinement]. */
data class CapturedName(val refinement: String, val name: String)

/**
 * The records the prover's example describes: the [subject] and the records it reaches, with every field the
 * conditions read, every captured value they read ([captured]), and the clock when they read it.
 */
data class Example(
    val subject: ExampleRecord,
    val fields: Map<ExampleRecord, Map<String, ExampleValue>>,
    val now: Instant?,
    val zone: ZoneId,
    val captured: Map<ExampleRecord, Map<CapturedName, Value>> = emptyMap(),
) {
    /**
     * "an Order with amount 101", then each other record the same way. Where the example holds several records of
     * one shape, each is told apart by its place among them: "a first LineItem", "a second LineItem".
     */
    fun describedInWords(base: String): String {
        val described = describedRecords()
        val placeAmongItsShape = placesAmongRecordsOfOneShape(described)
        val inWords = described.map { record -> recordInWords(record, described, placeAmongItsShape) }
        val clock = now?.let { moment -> " at $moment" } ?: ""
        return inWords.joinToString(", and ") + clock
    }

    /**
     * The records of the example and how each refers to another, with no value of any field and no clock: "an
     * Order, and a Shipment with order the Order above". A message that names a case the spec leaves unanswered
     * says which records make the case, and no particular value is the fault.
     */
    fun recordsInWords(): String {
        val described = describedRecords()
        val placeAmongItsShape = placesAmongRecordsOfOneShape(described)
        return described.joinToString(", and ") { record -> recordAndItsReferencesInWords(record, described, placeAmongItsShape) }
    }

    /** The subject, then each other record the example says something of. */
    private fun describedRecords(): List<ExampleRecord> {
        val others = fields.keys.filter { record -> record != subject && !(fields[record].isNullOrEmpty() && captured[record].isNullOrEmpty()) }
        return listOf(subject) + others
    }

    private fun recordAndItsReferencesInWords(record: ExampleRecord, described: List<ExampleRecord>, placeAmongItsShape: Map<ExampleRecord, Int>): String {
        val references = fields[record].orEmpty().entries
            .filter { (_, value) -> value !is ExampleValue.Of }
            .joinToString(" and ") { (field, value) -> valueInWords(field, value, record, described, placeAmongItsShape) }
        val name = nameOf(record, placeAmongItsShape)
        return if (references.isEmpty()) "${articleFor(name)} $name" else "${articleFor(name)} $name with $references"
    }

    /** Each described record of a shape the example describes more than once, with its place among them, from 1. */
    private fun placesAmongRecordsOfOneShape(described: List<ExampleRecord>): Map<ExampleRecord, Int> =
        described.groupBy { record -> record.shape }.values
            .filter { recordsOfOneShape -> recordsOfOneShape.size > 1 }
            .flatMap { recordsOfOneShape -> recordsOfOneShape.mapIndexed { index, record -> record to index + 1 } }
            .toMap()

    private fun recordInWords(record: ExampleRecord, described: List<ExampleRecord>, placeAmongItsShape: Map<ExampleRecord, Int>): String {
        val fieldValues = fields[record].orEmpty().entries.map { (field, value) -> valueInWords(field, value, record, described, placeAmongItsShape) }
        val capturedValues = captured[record].orEmpty().entries.map { (capturedName, value) -> "${capturedName.name} ${valueText(value)}" }
        val values = (fieldValues + capturedValues).joinToString(" and ")
        val name = nameOf(record, placeAmongItsShape)
        return if (values.isEmpty()) "${articleFor(name)} $name" else "${articleFor(name)} $name with $values"
    }

    /** "LineItem", or "second LineItem" for one of several records of its shape. */
    private fun nameOf(record: ExampleRecord, placeAmongItsShape: Map<ExampleRecord, Int>): String {
        val place = placeAmongItsShape[record] ?: return record.shape
        return "${ordinalOf(place)} ${record.shape}"
    }

    private fun ordinalOf(place: Int): String = ORDINALS.getOrNull(place - 1) ?: "$place${ordinalSuffixOf(place)}"

    /** "st" for 21, "nd" for 22, "rd" for 23, and "th" for 11, 12, 13, and every other place. */
    private fun ordinalSuffixOf(place: Int): String {
        if (place % 100 in 11..13) return "th"
        return when (place % 10) {
            1 -> "st"
            2 -> "nd"
            3 -> "rd"
            else -> "th"
        }
    }

    private fun valueInWords(
        field: String,
        value: ExampleValue,
        holder: ExampleRecord,
        described: List<ExampleRecord>,
        placeAmongItsShape: Map<ExampleRecord, Int>,
    ): String = when (value) {
        ExampleValue.Absent -> "no $field"
        is ExampleValue.ReferenceTo -> "$field ${referenceInWords(value.record, holder, described, placeAmongItsShape)}"
        is ExampleValue.Of -> "$field ${valueText(value.value)}"
    }

    /**
     * "itself" for the record that holds the reference, "the Account below" or "the second Account above" for a
     * record described after or before it, or "a Payment" for one the example says nothing more of.
     */
    private fun referenceInWords(
        record: ExampleRecord,
        holder: ExampleRecord,
        described: List<ExampleRecord>,
        placeAmongItsShape: Map<ExampleRecord, Int>,
    ): String {
        if (record == holder) return "itself"
        if (record !in described) return "${articleFor(record.shape)} ${record.shape}"
        val belowOrAbove = if (described.indexOf(record) > described.indexOf(holder)) "below" else "above"
        return "the ${nameOf(record, placeAmongItsShape)} $belowOrAbove"
    }

    private fun articleFor(name: String) = if (soundsLikeAVowel(name)) "an" else "a"

    /** A name that starts with a vowel, or with a number said with a vowel sound first: 8, 11, 18, and 80 to 89. */
    private fun soundsLikeAVowel(name: String): Boolean {
        if (name.first().lowercaseChar() in "aeiou") return true
        val leadingNumber = name.takeWhile { character -> character.isDigit() }
        if (leadingNumber.isEmpty()) return false
        return leadingNumber.startsWith("8") || leadingNumber in setOf("11", "18") ||
            (leadingNumber.length % 3 == 2 && (leadingNumber.startsWith("11") || leadingNumber.startsWith("18")))
    }

    /**
     * This example with each text the prover made up, such as "!2!", replaced by a letter: "A" for the first one
     * read, "B" for the next. Equal texts get the same letter and different texts different letters, and no letter
     * is a text the example already holds. Every other value is kept.
     */
    fun withReadableTexts(): Example {
        val textsInOrder = fields.values.flatMap { values -> values.values }.flatMap { value -> textsOf(value) }
        val madeUp = textsInOrder.filter { text -> MADE_UP_TEXT.matches(text) }.distinct()
        if (madeUp.isEmpty()) return this
        val lettersFree = READABLE_TEXTS.filter { letter -> letter !in textsInOrder }
        val readableByMadeUp = madeUp.zip(lettersFree.take(madeUp.size).toList()).toMap()
        return copy(fields = fields.mapValues { (_, values) -> values.mapValues { (_, value) -> withReadableText(value, readableByMadeUp) } })
    }

    /** This example without [record]; null when it is the subject, or a field of another record refers to it. */
    fun without(record: ExampleRecord): Example? {
        if (record == subject) return null
        val reference = ExampleValue.ReferenceTo(record)
        val referredTo = fields.any { (holder, values) -> holder != record && reference in values.values }
        return if (referredTo) null else copy(fields = fields - record, captured = captured - record)
    }

    /** The text [value] is, or each text among the values it holds; none for any other value. */
    private fun textsOf(value: ExampleValue): List<String> = when (val held = (value as? ExampleValue.Of)?.value) {
        is Value.VText -> listOf(held.v)
        is Value.VVals -> held.values.filterIsInstance<Value.VText>().map { text -> text.v }
        else -> emptyList()
    }

    private fun withReadableText(value: ExampleValue, readableByMadeUp: Map<String, String>): ExampleValue {
        val held = (value as? ExampleValue.Of)?.value ?: return value
        return ExampleValue.Of(withReadableText(held, readableByMadeUp))
    }

    private fun withReadableText(value: Value, readableByMadeUp: Map<String, String>): Value = when (value) {
        is Value.VText -> readableByMadeUp[value.v]?.let { readable -> Value.VText(readable) } ?: value
        is Value.VVals -> value.copy(values = value.values.map { held -> withReadableText(held, readableByMadeUp) })
        else -> value
    }

    /**
     * The example to show an author, and what [replay] made of it: this example with readable texts when the
     * runtime gives it [confirmed], and this example as the prover gave it otherwise. An example is shown only as
     * the runtime confirmed it.
     */
    internal fun <Outcome> replayedWithReadableTexts(confirmed: Outcome, replay: (Example) -> Outcome): Pair<Example, Outcome> {
        val readable = withReadableTexts()
        if (readable == this) return this to replay(this)
        val outcomeOfReadable = replay(readable)
        return if (outcomeOfReadable == confirmed) readable to outcomeOfReadable else this to replay(this)
    }

    private companion object {
        val ORDINALS = listOf("first", "second", "third", "fourth", "fifth", "sixth", "seventh", "eighth", "ninth", "tenth")

        /** A text the prover writes when it needs one that differs from the others: an exclamation mark, a number, an exclamation mark. */
        val MADE_UP_TEXT = Regex("""!\d+!""")

        /** "A" to "Z", then "A2" to "Z2", and so on without end. */
        val READABLE_TEXTS: Sequence<String> = generateSequence(1) { round -> round + 1 }.flatMap { round ->
            ('A'..'Z').asSequence().map { letter -> if (round == 1) letter.toString() else "$letter$round" }
        }
    }

    private fun valueText(value: Value): String = when (value) {
        is Value.VNum -> value.v.toPlainString()
        is Value.VText -> "\"${value.v}\""
        is Value.VBool -> value.v.toString()
        is Value.VDate -> value.v.toString()
        is Value.VDateTime -> value.v.toString()
        is Value.VDuration -> "${value.amount} ${value.unit}"
        is Value.VTime -> value.v.toString()
        is Value.VExt -> "\"${value.v}\""
        is Value.VUuid -> value.v.toString()
        is Value.VVals -> value.values.joinToString(", ", prefix = "[", postfix = "]") { held -> valueText(held) }
        else -> value.toString()
    }
}
