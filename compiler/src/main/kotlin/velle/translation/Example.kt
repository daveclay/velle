package velle.translation

import org.sosy_lab.common.rationals.Rational
import org.sosy_lab.java_smt.api.Formula
import velle.EnumType
import velle.Model
import velle.VType
import velle.Value
import velle.solver.Unassigned
import java.math.BigDecimal
import java.math.BigInteger
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID

/** One record of an example: its shape, and the number the solver named it by. */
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
 * The records the solver's example describes: the [subject] and the records it reaches, with every field the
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
     * This example with each text the solver made up, such as "!2!", replaced by a letter: "A" for the first one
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
     * runtime gives it [confirmed], and this example as the solver gave it otherwise. An example is shown only as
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

        /** A text the solver writes when it needs one that differs from the others: an exclamation mark, a number, an exclamation mark. */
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

/** An example built from the solver's values, or why none could be. */
sealed interface BuiltExample {
    data class Built(val example: Example) : BuiltExample
    data class NotBuilt(val why: String) : BuiltExample
}

/** The values the solver is asked for with a question, and the example built from what it gives. */
internal object ExampleValues {

    fun wanted(translation: ExpressionTranslation, subject: RecordTerm): WantedValues {
        val wanted = linkedMapOf<String, Formula>("this" to subject.id)
        for ((index, read) in translation.fieldReads.withIndex()) {
            wanted["read!$index!id"] = read.record.id
            wanted["read!$index!present"] = read.term.present
            valueFormula(read.term)?.let { value -> wanted["read!$index!value"] = value }
        }
        for ((index, read) in translation.capturedReads.withIndex()) {
            wanted["captured!$index!id"] = read.record.id
            wanted["captured!$index!present"] = read.term.present
            valueFormula(read.term)?.let { value -> wanted["captured!$index!value"] = value }
        }
        for ((index, put) in translation.valuesPut.withIndex()) {
            wanted["put!$index!id"] = put.record.id
            wanted["put!$index!is"] = put.isPut
            wanted["put!$index!present"] = put.value.present
            valueFormula(put.value)?.let { value -> wanted["put!$index!value"] = value }
        }
        if (translation.clockRead) wanted["now"] = translation.now.seconds
        if (translation.todayRead) wanted["today"] = translation.today.days
        for ((index, constant) in translation.constantsMet.withIndex()) wanted["constant!$index"] = constant.code
        return wanted
    }

    private fun valueFormula(term: Term): Formula? = when (term) {
        is NumberTerm -> term.value
        is TextTerm -> term.value
        is BooleanTerm -> term.value
        is DateTerm -> term.days
        is DateTimeTerm -> term.seconds
        is DurationTerm -> term.seconds
        is TimeTerm -> term.seconds
        is OpaqueTerm -> term.code
        is RecordTerm -> term.id
        is CollectionTerm, is AbsentTerm -> null
    }

    fun example(model: Model, base: String, translation: ExpressionTranslation, values: Map<String, Any>): BuiltExample {
        val subject = ExampleRecord(base, wholeNumber(values["this"]) ?: BigInteger.ZERO)
        val fields = linkedMapOf<ExampleRecord, MutableMap<String, ExampleValue>>(subject to linkedMapOf())
        val uuidConstants = uuidConstantsByNumber(translation, values)
        for ((index, read) in translation.fieldReads.withIndex()) {
            // a record named for a collection that holds one is there only when the collection is not empty, and is no record of an example
            if (translation.isReadFromARecordHeld(read.record)) continue
            val record = ExampleRecord(read.owner, wholeNumber(values["read!$index!id"]) ?: BigInteger.valueOf(-1L - index))
            val present = values["read!$index!present"] == true
            val value = if (!present) ExampleValue.Absent
            else exampleValue(ValueSource(model, uuidConstants), read.type, values["read!$index!value"])
                ?: return BuiltExample.NotBuilt("the value the prover chose for ${read.owner}.${read.field} is not one the field can hold")
            fields.getOrPut(record) { linkedMapOf() }[read.field] = value
        }
        for ((holder, valuesHeld) in valuesPut(ValueSource(model, uuidConstants), translation, values)) {
            fields.getOrPut(holder.record) { linkedMapOf() }[holder.field] = ExampleValue.Of(Value.VVals(valuesHeld.distinct(), holder.ordered))
        }
        val captured = capturedValues(ValueSource(model, uuidConstants), translation, values)
        // a record with a captured value is a record of the example, though no field of it was read
        captured.keys.forEach { record -> fields.getOrPut(record) { linkedMapOf() } }
        val clock = clockOf(translation, values) ?: return BuiltExample.NotBuilt("the prover's moment is not one the clock can show")
        return BuiltExample.Built(Example(subject, fields, clock.first, clock.second, captured))
    }

    /** A `many` field of values of one record of an example. */
    private data class FieldOfValues(val record: ExampleRecord, val field: String, val ordered: Boolean)

    /**
     * The values each `many` field of values holds: each value the solver put there ([ExpressionTranslation.valuesPut]),
     * in the order noted. One the solver did not put, made absent, or gave a value the field's type cannot hold is
     * left out.
     */
    private fun valuesPut(source: ValueSource, translation: ExpressionTranslation, values: Map<String, Any>): Map<FieldOfValues, List<Value>> {
        val valuesHeld = linkedMapOf<FieldOfValues, MutableList<Value>>()
        for ((index, put) in translation.valuesPut.withIndex()) {
            val isPutAndThere = values["put!$index!is"] == true && values["put!$index!present"] == true
            if (!isPutAndThere) continue
            val number = wholeNumber(values["put!$index!id"]) ?: continue
            val typeOfOneValue = velle.typeNamed(put.type.name, source.model.registry) ?: continue
            val value = scalarValue(source, typeOfOneValue, values["put!$index!value"]) ?: continue
            valuesHeld.getOrPut(FieldOfValues(ExampleRecord(put.owner, number), put.field, put.type.ordered)) { mutableListOf() } += value
        }
        return valuesHeld
    }

    /**
     * Each captured value read, by its record: what the solver chose for it. One the solver made absent, or gave a
     * value its type cannot hold, is left out, and the replay then finds no captured value there.
     */
    private fun capturedValues(source: ValueSource, translation: ExpressionTranslation, values: Map<String, Any>): Map<ExampleRecord, Map<CapturedName, Value>> {
        val captured = linkedMapOf<ExampleRecord, MutableMap<CapturedName, Value>>()
        for ((index, read) in translation.capturedReads.withIndex()) {
            if (translation.isReadFromARecordHeld(read.record) || values["captured!$index!present"] != true) continue
            val shape = translation.shapeOf(read.record) ?: continue
            val number = wholeNumber(values["captured!$index!id"]) ?: continue
            val value = scalarValue(source, (read.type as? VType.Optional)?.inner ?: read.type, values["captured!$index!value"]) ?: continue
            captured.getOrPut(ExampleRecord(shape, number)) { linkedMapOf() }[CapturedName(read.refinement, read.name)] = value
        }
        return captured
    }

    /** The moment and the zone that make `today` the solver's date for its `now`; UTC when the conditions read no date. */
    private fun clockOf(translation: ExpressionTranslation, values: Map<String, Any>): Pair<Instant?, ZoneId>? {
        if (!translation.clockRead) return null to ZoneOffset.UTC
        val nowSeconds = exactDecimal(values["now"]) ?: return null
        val now = instantOf(nowSeconds) ?: return null
        if (!translation.todayRead) return now to ZoneOffset.UTC
        val today = wholeNumber(values["today"])?.toLong() ?: return null
        // the offset that puts `now` on `today`: at least the start of the day less now, and below its end
        val lowestOffset = BigDecimal.valueOf(today * ExpressionTranslation.SECONDS_PER_DAY).subtract(nowSeconds)
        val offset = lowestOffset.setScale(0, java.math.RoundingMode.CEILING).toLong()
            .coerceIn(-ExpressionTranslation.MOST_ZONE_OFFSET, ExpressionTranslation.MOST_ZONE_OFFSET)
        return now to ZoneOffset.ofTotalSeconds(offset.toInt())
    }

    /** What a field's value is read from: the spec's types, and each `uuid` constant of the spec by the number the solver gave it. */
    private class ValueSource(val model: Model, val uuidConstantsByNumber: Map<BigInteger, UUID>)

    /**
     * Each `uuid` constant the conditions name, by the number the solver gave it. The translation stands a constant
     * for a number of the solver's choosing, so a field the solver made equal to a constant holds that number.
     */
    private fun uuidConstantsByNumber(translation: ExpressionTranslation, values: Map<String, Any>): Map<BigInteger, UUID> = buildMap {
        for ((index, constant) in translation.constantsMet.withIndex()) {
            val uuid = constant.value as? UUID ?: continue
            wholeNumber(values["constant!$index"])?.let { number -> put(number, uuid) }
        }
    }

    private fun exampleValue(source: ValueSource, type: VType, chosen: Any?): ExampleValue? {
        val bare = (type as? VType.Optional)?.inner ?: type
        if (bare is VType.Inst) return referenceTo(source.model, bare.shape, chosen)
        return scalarValue(source, bare, chosen)?.let { value -> ExampleValue.Of(value) }
    }

    /** The constant the solver's [number] stands for, or a `uuid` of its own that is none of the spec's constants. */
    private fun uuidOf(number: BigInteger, constantsByNumber: Map<BigInteger, UUID>): UUID {
        constantsByNumber[number]?.let { constant -> return constant }
        return generateSequence(0L) { highBits -> highBits + 1 }
            .map { highBits -> UUID(highBits, number.toLong()) }
            .first { candidate -> candidate !in constantsByNumber.values }
    }

    private fun referenceTo(model: Model, shape: String, chosen: Any?): ExampleValue? {
        val concrete = if (shape in model.shapes && shape !in model.sharedShapes) shape else model.baseOf(shape) ?: return null
        return ExampleValue.ReferenceTo(ExampleRecord(concrete, wholeNumber(chosen) ?: BigInteger.ZERO))
    }

    private fun scalarValue(source: ValueSource, type: VType, chosen: Any?): Value? = when (type) {
        is VType.Num -> exactDecimal(chosen)?.let { number -> Value.VNum(number) }
        VType.Text -> Value.VText(textOf(chosen))
        VType.Bool -> Value.VBool(chosen == true)
        VType.DateT -> wholeNumber(chosen)?.let { days -> Value.VDate(LocalDate.ofEpochDay(days.toLong())) }
        VType.DateTimeT -> exactDecimal(chosen)?.let { seconds -> instantOf(seconds) }?.let { moment -> Value.VDateTime(moment) }
        VType.DurationT -> wholeNumber(chosen)?.let { seconds -> Value.VDuration.ofSeconds(seconds.toLong()) }
        VType.TimeT -> exactDecimal(chosen)?.let { seconds -> timeOf(seconds) }?.let { time -> Value.VTime(time) }
        VType.UuidT -> wholeNumber(chosen)?.let { number -> Value.VUuid(uuidOf(number, source.uuidConstantsByNumber)) }
        is VType.Ext -> (source.model.registry[type.qualifiedName] as? EnumType)?.let { words -> Value.VExt(words, textOf(chosen).ifEmpty { words.words.first() }) }
        else -> null
    }

    /** The number the solver gave a record; null when it gave none that is whole. */
    fun recordNumber(chosen: Any?): BigInteger? = wholeNumber(chosen)

    /** Some value a field of [type] can hold, where any will do; null for a type the compiler has no value of. */
    fun anyValueOf(model: Model, type: VType): Value? =
        scalarValue(ValueSource(model, emptyMap()), (type as? VType.Optional)?.inner ?: type, Unassigned)

    private fun instantOf(seconds: BigDecimal): Instant? {
        val nanos = seconds.movePointRight(9)
        if (nanos.stripTrailingZeros().scale() > 0) return null
        val wholeSeconds = seconds.setScale(0, java.math.RoundingMode.FLOOR)
        val nanoPart = nanos.subtract(wholeSeconds.movePointRight(9)).toLong()
        return runCatching { Instant.ofEpochSecond(wholeSeconds.toLong(), nanoPart) }.getOrNull()
    }

    private fun timeOf(seconds: BigDecimal): LocalTime? {
        val nanos = seconds.movePointRight(9)
        if (nanos.stripTrailingZeros().scale() > 0) return null
        return runCatching { LocalTime.ofNanoOfDay(nanos.toLong()) }.getOrNull()
    }

    /** A number the solver gave, exactly as a decimal; null for one with no end, such as 1/3. Any number does for one it left open. */
    private fun exactDecimal(chosen: Any?): BigDecimal? = when (chosen) {
        is BigInteger -> BigDecimal(chosen)
        is BigDecimal -> chosen
        is Long -> BigDecimal.valueOf(chosen)
        is Int -> BigDecimal.valueOf(chosen.toLong())
        is Rational -> runCatching { BigDecimal(chosen.num).divide(BigDecimal(chosen.den)) }.getOrNull()
        Unassigned -> BigDecimal.ZERO
        else -> null
    }

    private fun wholeNumber(chosen: Any?): BigInteger? = exactDecimal(chosen)?.let { number ->
        runCatching { number.toBigIntegerExact() }.getOrNull()
    }

    /** A text the solver gave, with the solver's `\u{...}` escapes read back as characters. */
    private fun textOf(chosen: Any?): String {
        val text = chosen as? String ?: return ""
        return ESCAPE.replace(text) { match -> String(Character.toChars(match.groupValues[1].toInt(16))) }
    }

    private val ESCAPE = Regex("""\\u\{([0-9a-fA-F]+)\}""")
}

/**
 * An example of the records that are there: the subject, and each record a translation names of the state before
 * that is there, with the fields read of it. A record read through a reference that is absent is no record, and is
 * left out; a record named that nothing was read of is kept, with no field.
 */
internal object ExampleOfTheRecordsThere {

    /** What the solver is asked for: every field read, and each record named with whether it is there. Read after every formula is written. */
    fun wanted(translation: ExpressionTranslation, subject: RecordTerm): Map<String, Formula> {
        val wanted = ExampleValues.wanted(translation, subject).toMutableMap()
        for ((place, record) in translation.records.withIndex()) {
            wanted["named!$place!id"] = record.id
            wanted["named!$place!there"] = record.present
        }
        return wanted
    }

    /** The example the solver's [values] describe; null when a value is one no field can hold. */
    fun example(model: Model, base: String, translation: ExpressionTranslation, values: Map<String, Any>): Example? {
        val built = (ExampleValues.example(model, base, translation, values) as? BuiltExample.Built)?.example ?: return null
        val there = translation.records.withIndex().mapNotNull { (place, record) -> namedRecordThere(translation, place, record, values) }.toSet()
        val fieldsOfRecordsThere = built.fields.filterKeys { record -> record == built.subject || record in there }
        val namedOnly = (there - fieldsOfRecordsThere.keys).associateWith { emptyMap<String, ExampleValue>() }
        return built.copy(fields = fieldsOfRecordsThere + namedOnly, captured = built.captured.filterKeys { record -> record in fieldsOfRecordsThere })
    }

    /**
     * Reads every required field of every record [translation] names, so that the example gives each a value the
     * constraints allow, and a required reference a record that is named too. The records those references name
     * are read in turn, [REQUIRED_FIELD_ROUNDS] deep; past that the replay gives a field any value.
     */
    fun readRequiredFieldsOfTheRecordsNamed(model: Model, translation: ExpressionTranslation) {
        val alreadyRead = mutableSetOf<Pair<Formula, String>>()
        repeat(REQUIRED_FIELD_ROUNDS) {
            val notYetRead = translation.records.toList().filter { record -> alreadyRead.add(record.id to record.shape) }
            for (record in notYetRead) readRequiredFieldsOf(model, translation, record)
        }
    }

    /** Reads every required field of [record], so that an example gives each a value. */
    fun readRequiredFieldsOf(model: Model, translation: ExpressionTranslation, record: RecordTerm) {
        val shape = translation.shapeOf(record)?.takeIf { named -> named in model.shapes } ?: return
        model.membersOf(shape).values
            .filter { member -> member.stored && !member.timestamp && !member.actor && isOneRequiredValue(member.type) }
            .forEach { member -> translation.storedFieldAsItIs(record, member) }
    }

    private fun isOneRequiredValue(type: VType): Boolean = type !is VType.Optional && type !is VType.Coll && type !is VType.CollS

    private const val REQUIRED_FIELD_ROUNDS = 1

    private fun namedRecordThere(translation: ExpressionTranslation, place: Int, record: RecordTerm, values: Map<String, Any>): ExampleRecord? {
        if (values["named!$place!there"] != true) return null
        val shape = translation.shapeOf(record) ?: return null
        return ExampleValues.recordNumber(values["named!$place!id"])?.let { number -> ExampleRecord(shape, number) }
    }
}
