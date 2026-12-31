package velle.prover.tableau

import java.math.BigDecimal
import java.time.LocalDate

/*
 * A finite example: a small database that holds a handful of records with real values. The example is the whole
 * database, so a collection of the example holds exactly the records of the example that belong to the collection.
 * The evaluator (see Evaluator.kt) checks a condition against an example and shares no code with the solver that
 * proposes the values.
 */

/** A value that a field of an example record holds. An absent value is written as null where a value is expected. */
sealed interface ExValue

/** A number, and whether the number is a whole number (a field declared `integer`, or a count). */
data class ExNumber(val value: BigDecimal, val whole: Boolean) : ExValue {
    override fun toString(): String = value.stripTrailingZeros().toPlainString()
}

data class ExText(val text: String) : ExValue {
    override fun toString(): String = "\"$text\""
}

data class ExBool(val value: Boolean) : ExValue {
    override fun toString(): String = value.toString()
}

/** A date, counted as whole days since 1970-01-01. */
data class ExDate(val days: BigDecimal) : ExValue {
    override fun toString(): String = runCatching { LocalDate.ofEpochDay(days.toLong()).toString() }.getOrDefault("day $days")
}

/** A date with a time of day, counted as days since 1970-01-01 with a fraction for the time of day. */
data class ExDateTime(val days: BigDecimal) : ExValue {
    override fun toString(): String {
        val whole = days.setScale(0, java.math.RoundingMode.FLOOR)
        val minutes = days.subtract(whole).multiply(BigDecimal(1440)).toBigInteger().toInt()
        val date = runCatching { LocalDate.ofEpochDay(whole.toLong()).toString() }.getOrDefault("day $whole")
        return "%sT%02d:%02d".format(date, minutes / 60, minutes % 60)
    }
}

/** A time of day, counted as a fraction of one day. */
data class ExTime(val days: BigDecimal) : ExValue {
    override fun toString(): String {
        val nanos = days.multiply(BigDecimal(86_400_000_000_000L)).setScale(0, java.math.RoundingMode.HALF_UP).toLong().coerceIn(0, 86_399_999_999_999L)
        val clock = "%02d:%02d:%02d".format(nanos / 3_600_000_000_000L, nanos / 60_000_000_000L % 60, nanos / 1_000_000_000L % 60)
        val fraction = (nanos % 1_000_000_000L).let { "%09d".format(it).trimEnd('0') }
        return if (fraction.isEmpty()) clock else "$clock.$fraction"
    }
}

/** A span of time, counted in days. */
data class ExDuration(val days: BigDecimal) : ExValue {
    override fun toString(): String = "${days.stripTrailingZeros().toPlainString()} days"
}

/** The values of a `many` field of plain values, such as the words of `tags: many text`. The order does not matter. */
data class ExMany(val items: List<ExValue>) : ExValue {
    override fun toString(): String = items.joinToString(", ", "[", "]")
}

/** A reference to the record of the example with the given [id]. */
data class ExRecordRef(val id: Int) : ExValue {
    override fun toString(): String = "#$id"
}

/**
 * One record of an example. [values] holds the stored scalar fields, [links] holds the fields that point at one other record,
 * and [many] holds the fields that point at several records. A field that has no key is unset. An unset optional field is
 * absent, and the evaluator refuses to read an unset required field. A key with the value null is an absent optional field.
 * [label] says how the tableau reached the record, such as `a Payment of this`.
 */
class ExampleRecord(
    val id: Int,
    val shape: String,
    val label: String,
    val values: Map<String, ExValue?>,
    val links: Map<String, Int?> = emptyMap(),
    val many: Map<String, List<Int>> = emptyMap(),
) {
    override fun toString(): String {
        val fields = values.entries.map { (field, value) -> "$field=${value ?: "none"}" } +
            links.entries.map { (field, target) -> "$field=${target?.let { "#$it" } ?: "none"}" } +
            many.entries.map { (field, targets) -> "$field=[${targets.joinToString(", ") { "#$it" }}]" }
        return "#$id $shape ($label)" + if (fields.isEmpty()) "" else ": " + fields.joinToString(", ")
    }
}

/**
 * A set of records, and the clock. [now] and [today] are null when the example holds no reading of the clock, and the
 * evaluator then refuses to read the clock. The subject of a question is the record with the id 0.
 */
class Example(
    val records: List<ExampleRecord>,
    val now: ExDateTime? = null,
    val today: ExDate? = null,
    /** Whether the display names the clock. An example shows the clock only when the clock mattered to the values. */
    val showClock: Boolean = true,
) {
    private val byId = records.associateBy { it.id }

    fun record(id: Int): ExampleRecord? = byId[id]

    override fun toString(): String =
        (records.map { it.toString() } + if (showClock) listOfNotNull(today?.let { "today = $it" }, now?.let { "now = $it" }) else emptyList())
            .joinToString("\n")
}
