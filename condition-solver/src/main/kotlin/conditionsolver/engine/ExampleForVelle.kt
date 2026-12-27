package conditionsolver.engine

import conditionsolver.tableau.ExBool
import conditionsolver.tableau.ExDate
import conditionsolver.tableau.ExDateTime
import conditionsolver.tableau.ExDuration
import conditionsolver.tableau.ExMany
import conditionsolver.tableau.ExNumber
import conditionsolver.tableau.ExRecordRef
import conditionsolver.tableau.ExText
import conditionsolver.tableau.ExTime
import conditionsolver.tableau.ExValue
import velle.EnumType
import velle.Model
import velle.VType
import velle.Value
import velle.translation.Example
import velle.translation.ExampleRecord
import velle.translation.ExampleValue
import java.math.BigDecimal
import java.math.BigInteger
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset

/** A tableau example that has no record for the validator, for the reason [why]. */
class ExampleNotConverted(val why: String) : Exception(why)

/**
 * Turns an example of the tableau, a handful of records with values, into the validator's [Example], so that the runtime
 * can confirm the example and a message can describe the example. The subject is the record with the id 0. The tableau
 * reads every date and time in UTC, so the example's zone is UTC.
 */
class ExampleForVelle(private val model: Model) {
    private val secondsPerDay = BigDecimal(86_400)

    fun of(tableauExample: conditionsolver.tableau.Example): Example {
        val recordById = tableauExample.records.associate { record -> record.id to ExampleRecord(record.shape, BigInteger.valueOf(record.id.toLong())) }
        val subject = recordById[0] ?: throw ExampleNotConverted("the example has no subject")
        val fieldsByRecord = tableauExample.records.associate { record ->
            recordById.getValue(record.id) to fieldsOf(record, recordById)
        }
        val now = tableauExample.now?.let { moment -> instantOf(moment.days) }
        return Example(subject, fieldsByRecord, now, ZoneOffset.UTC)
    }

    /**
     * [example] as an author is shown it: a value or a reference only for a field whose name [read] contains, and
     * the clock only when the tableau says the clock mattered ([showClock]). Z3's examples name only the fields the
     * conditions read, and the tableau's name every field it filled.
     */
    fun shown(example: Example, read: Set<String>, showClock: Boolean): Example {
        val readFields = example.fields.mapValues { (_, fields) -> fields.filter { (field, _) -> field in read } }
        return example.copy(fields = withEveryRecordNamedTwice(readFields, example.fields), now = example.now.takeIf { showClock })
    }

    /**
     * [readFields], with every field back for a record two shown references lead to. A record with no field shown is
     * described as "an Invoice" at each reference, which does not say that the two references lead to one record.
     */
    private fun withEveryRecordNamedTwice(
        readFields: Map<ExampleRecord, Map<String, ExampleValue>>,
        allFields: Map<ExampleRecord, Map<String, ExampleValue>>,
    ): Map<ExampleRecord, Map<String, ExampleValue>> {
        val referenceCounts = readFields.values.flatMap { fields -> fields.values }
            .filterIsInstance<ExampleValue.ReferenceTo>()
            .groupingBy { reference -> reference.record }.eachCount()
        return readFields.mapValues { (record, fields) ->
            if (fields.isEmpty() && (referenceCounts[record] ?: 0) > 1) allFields.getValue(record) else fields
        }
    }

    /** The value [value] of the field [field] of a record of [shape] as a caller supplies the value to the runtime: the scalar as Kotlin reads one. */
    fun suppliedValueOf(shape: String, field: String, value: ExValue?): Any? {
        if (value == null) return null
        val declared = model.membersOf(shape)[field]?.type
        return asSupplied(valueOf(value, (declared as? VType.Optional)?.inner ?: declared))
    }

    private fun asSupplied(value: Value): Any? = when (value) {
        is Value.VNum -> value.v
        is Value.VText -> value.v
        is Value.VBool -> value.v
        is Value.VDate -> value.v
        is Value.VDateTime -> value.v
        is Value.VTime -> value.v
        is Value.VExt -> value.v
        is Value.VVals -> value.values.map { element -> asSupplied(element) }
        is Value.VDuration -> value.toJava()
        else -> throw ExampleNotConverted("the example holds a value the runtime is not given directly: $value")
    }

    private fun fieldsOf(record: conditionsolver.tableau.ExampleRecord, recordById: Map<Int, ExampleRecord>): Map<String, ExampleValue> {
        val members = model.membersOf(record.shape)
        val values = record.values.mapValues { (field, value) -> exampleValueOf(value, members[field]?.type) }
        val links = record.links.mapValues { (_, linkedId) -> referenceTo(linkedId, recordById) }
        return values + links
    }

    private fun referenceTo(linkedId: Int?, recordById: Map<Int, ExampleRecord>): ExampleValue {
        if (linkedId == null) return ExampleValue.Absent
        val linked = recordById[linkedId] ?: throw ExampleNotConverted("a link leads to the record #$linkedId, which the example does not hold")
        return ExampleValue.ReferenceTo(linked)
    }

    private fun exampleValueOf(value: ExValue?, declared: VType?): ExampleValue =
        if (value == null) ExampleValue.Absent else ExampleValue.Of(valueOf(value, (declared as? VType.Optional)?.inner ?: declared))

    private fun valueOf(value: ExValue, declared: VType?): Value = when (value) {
        is ExNumber -> numberOf(value, declared)
        is ExText -> textOf(value, declared)
        is ExBool -> Value.VBool(value.value)
        is ExDate -> Value.VDate(LocalDate.ofEpochDay(value.days.toLong()))
        is ExDateTime -> Value.VDateTime(instantOf(value.days))
        is ExTime -> Value.VTime(LocalTime.ofNanoOfDay(value.days.multiply(secondsPerDay).movePointRight(9).toLong()))
        is ExDuration -> Value.VDuration.ofSeconds(value.days.multiply(secondsPerDay).toLong())
        is ExMany -> Value.VVals(value.items.map { item -> valueOf(item, null) })
        is ExRecordRef -> throw ExampleNotConverted("a plain field holds a record")
        else -> throw ExampleNotConverted("the example holds a value of a kind the validator has no record for: $value")
    }

    private fun numberOf(value: ExNumber, declared: VType?): Value {
        if (declared !is VType.Ext) return Value.VNum(value.value)
        // A type that reads a number constant reads the example's number the same way, so the number becomes a value of the type.
        val type = model.registry[declared.qualifiedName]
        val fromNumber = type?.literals?.fromNumber ?: throw ExampleNotConverted("the example holds a number for the field of the type ${declared.qualifiedName}")
        val converted = try {
            fromNumber(value.value)
        } catch (rejected: Exception) {
            throw ExampleNotConverted("the type ${declared.qualifiedName} does not read the number ${value.value.toPlainString()}")
        }
        return Value.VExt(type, converted)
    }

    private fun textOf(value: ExText, declared: VType?): Value {
        val words = (declared as? VType.Ext)?.let { type -> model.registry[type.qualifiedName] as? EnumType }
        return if (words != null) Value.VExt(words, value.text) else Value.VText(value.text)
    }

    private fun instantOf(days: BigDecimal): Instant = Instant.ofEpochSecond(days.multiply(secondsPerDay).toLong())
}
