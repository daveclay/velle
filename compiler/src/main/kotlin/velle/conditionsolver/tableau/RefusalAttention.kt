package velle.conditionsolver.tableau

import velle.conditionsolver.conditions.And
import velle.conditionsolver.conditions.Always
import velle.conditionsolver.conditions.Arithmetic
import velle.conditionsolver.conditions.Call
import velle.conditionsolver.conditions.Compare
import velle.conditionsolver.conditions.CompareOp
import velle.conditionsolver.conditions.Condition
import velle.conditionsolver.conditions.Conditional
import velle.conditionsolver.conditions.Field
import velle.conditionsolver.conditions.Literal
import velle.conditionsolver.conditions.Never
import velle.conditionsolver.conditions.Not
import velle.conditionsolver.conditions.Or
import velle.conditionsolver.conditions.Present
import velle.conditionsolver.conditions.RecordValue
import velle.conditionsolver.conditions.Rewriter
import velle.conditionsolver.conditions.Subject
import velle.conditionsolver.conditions.Value
import java.math.BigDecimal

/**
 * How much attention an input that is refused when the transaction ends deserves, judged from what the author wrote.
 * The default report lists [DOOR_GAP] and [MISSING_DOOR_CHECK]. The report lists [DEPENDS_ON_BOOKS] only on request.
 */
enum class Attention(val word: String) {
    /**
     * The act that sets the rule off has a refusal that reads at least one of the act values that the refused configuration reads, and yet some
     * input passes every refusal and is still refused at the end. The author checked the value at the door, and the check leaves part of what the constraint refuses.
     */
    DOOR_GAP("door refusal with a gap"),

    /**
     * No refusal of the act reads the values that the refused configuration reads, and the configuration depends only on scalar fields of the act and
     * on literals, so the door could decide the answer from the input alone.
     */
    MISSING_DOOR_CHECK("value check that the door could make"),

    /** Everything else: the refused configuration depends on the books (a key, a count, a held reference, a field of another record, the clock). */
    DEPENDS_ON_BOOKS("depends on the books"),
}

/** What [Refusals] says about an input that is refused at the end: the class, the conjunction that describes the inputs, and the ranges. */
internal class Attended(
    val attention: Attention,
    /** The trigger, the door refusals that the input passes, and the refused configuration after the write, printed as one condition. */
    val condition: String? = null,
    /** One sentence for each act field whose refused values form a range that the linear reasoning can state. */
    val ranges: List<String> = emptyList(),
    /** The condition that [condition] prints, so that the example of the case can be checked against it. */
    val conjunction: Condition? = null,
)

/** The names of the fields that a condition reads directly on the record that it is about (`this.amount`, and nothing reached through a link). */
internal fun directReads(condition: Condition): Set<String> {
    val found = linkedSetOf<String>()
    object : Rewriter() {
        override fun value(value: Value): Value {
            if (value is Field && value.of is RecordValue && value.of.record is Subject) found += value.name
            return super.value(value)
        }
    }.condition(condition)
    return found
}

/** The first read of each direct field of the record that the condition is about, by name. */
internal fun directFields(condition: Condition): Map<String, Field> {
    val found = linkedMapOf<String, Field>()
    object : Rewriter() {
        override fun value(value: Value): Value {
            if (value is Field && value.of is RecordValue && value.of.record is Subject) found.putIfAbsent(value.name, value)
            return super.value(value)
        }
    }.condition(condition)
    return found
}

/**
 * Whether the condition depends only on scalar fields of the record that it is about, on literals, and on arithmetic and comparisons over them.
 * A count, a sum, a selection, a field of another record, a record held by a field, a refinement test, and the clock all make the answer no.
 * The one exception is the question whether a link of the record holds a record at all (`referredBy is some`), which the input decides.
 */
internal fun dependsOnScalarFieldsOnly(condition: Condition): Boolean = when (condition) {
    Always, Never -> true
    is And -> condition.parts.all { dependsOnScalarFieldsOnly(it) }
    is Or -> condition.parts.all { dependsOnScalarFieldsOnly(it) }
    is Not -> dependsOnScalarFieldsOnly(condition.inner)
    is Compare -> scalar(condition.left) && scalar(condition.right)
    // Whether a link of the act holds a record is decided by the input alone, whichever record the link names, so `this.referredBy is some` reads no part of the books.
    is Present -> scalar(condition.value) || presentLink(condition.value)
    else -> false
}

private fun presentLink(value: Value): Boolean =
    value is Field && value.of is RecordValue && value.of.record is Subject && value.type.instanceShape() != null && value.type !is velle.VType.Coll && value.type !is velle.VType.CollS

private fun scalar(value: Value): Boolean = when (value) {
    is Literal -> true
    is Field -> value.of is RecordValue && value.of.record is Subject && value.type.instanceShape() == null && value.type !is velle.VType.Coll && value.type !is velle.VType.CollS
    is Arithmetic -> scalar(value.left) && scalar(value.right)
    is Call -> value.args.all { scalar(it) }
    is Conditional -> dependsOnScalarFieldsOnly(value.condition) && scalar(value.then) && scalar(value.otherwise)
    else -> false
}

// ── Ranges ──────────────────────────────────────────────────────────────

private fun numberOf(value: Value): BigDecimal? =
    (value as? Literal)?.takeIf { it.kind == "integer" || it.kind == "decimal" }?.text?.toBigDecimalOrNull()

/**
 * The numbers that the condition compares the field with, when every comparison that mentions the field is a plain comparison with a number.
 * Returns null when some part of the condition reads the field in another way, because then the numbers in the condition are not the bounds.
 */
private fun plainBounds(wholeCondition: Condition, field: Field): List<BigDecimal>? {
    val bounds = mutableListOf<BigDecimal>()
    var plain = true
    fun mentions(searchedValue: Value): Boolean {
        var hit = false
        object : Rewriter() {
            override fun value(value: Value): Value {
                if (value == field) hit = true
                return super.value(value)
            }
        }.value(searchedValue)
        return hit
    }
    fun readComparison(comparison: Compare) {
        if (!mentions(comparison.left) && !mentions(comparison.right)) return
        val number = if (comparison.left == field) numberOf(comparison.right) else if (comparison.right == field) numberOf(comparison.left) else null
        if (number == null) plain = false else bounds += number
    }
    object : Rewriter() {
        override fun condition(condition: Condition): Condition {
            when (condition) {
                is Compare -> readComparison(condition)
                is Present -> if (mentions(condition.value)) plain = false
                else -> {}
            }
            return super.condition(condition)
        }
    }.condition(wholeCondition)
    return if (plain && bounds.isNotEmpty()) bounds.distinct().sorted() else null
}

/**
 * For one numeric field of the act, asks the tableau which cells of the number line the field can take among the inputs that [conjunction] describes.
 * The cells are the points that the condition compares the field with, and the gaps between those points. The answer is a range only when the
 * conjunction compares the field with numbers in plain comparisons, so that the cells cut the line where the condition cuts the line.
 * [ask] answers one question about the cell: true when some input in the cell is refused at the end, false when none is, and null when the tableau could not tell.
 */
internal fun rangeOf(name: String, field: Field, conjunction: Condition, ask: (Condition) -> Boolean?): String? {
    val points = plainBounds(conjunction, field)?.takeIf { it.size <= 8 } ?: return null
    fun literal(number: BigDecimal) = Literal(if (number.scale() <= 0) "integer" else "decimal", number.toPlainString())
    // Cell 0 lies below the first point, an odd cell is a point, an even cell lies between two points, and the last cell lies above the last point.
    fun cell(cellIndex: Int): Condition = when {
        cellIndex == 0 -> Compare(CompareOp.LT, field, literal(points.first()))
        cellIndex == 2 * points.size -> Compare(CompareOp.GT, field, literal(points.last()))
        cellIndex % 2 == 1 -> Compare(CompareOp.EQ, field, literal(points[(cellIndex - 1) / 2]))
        else -> And(listOf(Compare(CompareOp.GT, field, literal(points[cellIndex / 2 - 1])), Compare(CompareOp.LT, field, literal(points[cellIndex / 2]))))
    }
    val last = 2 * points.size
    val possible = BooleanArray(last + 1)
    for (cellIndex in 0..last) possible[cellIndex] = ask(cell(cellIndex)) ?: return null
    if (possible.all { it }) return null
    if (possible.none { it }) return null
    fun printed(number: BigDecimal) = number.stripTrailingZeros().toPlainString()
    val runs = mutableListOf<String>()
    var runStart = 0
    while (runStart <= last) {
        if (!possible[runStart]) { runStart++; continue }
        var runEnd = runStart
        while (runEnd < last && possible[runEnd + 1]) runEnd++
        val lower = when {
            runStart == 0 -> null
            runStart % 2 == 1 -> "$name >= ${printed(points[(runStart - 1) / 2])}"
            else -> "$name > ${printed(points[runStart / 2 - 1])}"
        }
        val upper = when {
            runEnd == last -> null
            runEnd % 2 == 1 -> "$name <= ${printed(points[(runEnd - 1) / 2])}"
            else -> "$name < ${printed(points[runEnd / 2])}"
        }
        runs += listOfNotNull(lower, upper).joinToString(" and ").ifEmpty { "any $name" }
        runStart = runEnd + 1
    }
    return runs.joinToString(" or ")
}
