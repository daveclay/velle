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
internal fun directReads(c: Condition): Set<String> {
    val found = linkedSetOf<String>()
    object : Rewriter() {
        override fun value(v: Value): Value {
            if (v is Field && v.of is RecordValue && v.of.record is Subject) found += v.name
            return super.value(v)
        }
    }.condition(c)
    return found
}

/** The first read of each direct field of the record that the condition is about, by name. */
internal fun directFields(c: Condition): Map<String, Field> {
    val found = linkedMapOf<String, Field>()
    object : Rewriter() {
        override fun value(v: Value): Value {
            if (v is Field && v.of is RecordValue && v.of.record is Subject) found.putIfAbsent(v.name, v)
            return super.value(v)
        }
    }.condition(c)
    return found
}

/**
 * Whether the condition depends only on scalar fields of the record that it is about, on literals, and on arithmetic and comparisons over them.
 * A count, a sum, a selection, a field of another record, a record held by a field, a refinement test, and the clock all make the answer no.
 * The one exception is the question whether a link of the record holds a record at all (`referredBy is some`), which the input decides.
 */
internal fun dependsOnScalarFieldsOnly(c: Condition): Boolean = when (c) {
    Always, Never -> true
    is And -> c.parts.all { dependsOnScalarFieldsOnly(it) }
    is Or -> c.parts.all { dependsOnScalarFieldsOnly(it) }
    is Not -> dependsOnScalarFieldsOnly(c.inner)
    is Compare -> scalar(c.left) && scalar(c.right)
    // Whether a link of the act holds a record is decided by the input alone, whichever record the link names, so `this.referredBy is some` reads no part of the books.
    is Present -> scalar(c.value) || presentLink(c.value)
    else -> false
}

private fun presentLink(v: Value): Boolean =
    v is Field && v.of is RecordValue && v.of.record is Subject && v.type.instanceShape() != null && v.type !is velle.VType.Coll && v.type !is velle.VType.CollS

private fun scalar(v: Value): Boolean = when (v) {
    is Literal -> true
    is Field -> v.of is RecordValue && v.of.record is Subject && v.type.instanceShape() == null && v.type !is velle.VType.Coll && v.type !is velle.VType.CollS
    is Arithmetic -> scalar(v.left) && scalar(v.right)
    is Call -> v.args.all { scalar(it) }
    is Conditional -> dependsOnScalarFieldsOnly(v.condition) && scalar(v.then) && scalar(v.otherwise)
    else -> false
}

// ── Ranges ──────────────────────────────────────────────────────────────

private fun numberOf(v: Value): BigDecimal? =
    (v as? Literal)?.takeIf { it.kind == "integer" || it.kind == "decimal" }?.text?.toBigDecimalOrNull()

/**
 * The numbers that the condition compares the field with, when every comparison that mentions the field is a plain comparison with a number.
 * Returns null when some part of the condition reads the field in another way, because then the numbers in the condition are not the bounds.
 */
private fun plainBounds(c: Condition, field: Field): List<BigDecimal>? {
    val bounds = mutableListOf<BigDecimal>()
    var plain = true
    fun mentions(v: Value): Boolean {
        var hit = false
        object : Rewriter() {
            override fun value(v: Value): Value {
                if (v == field) hit = true
                return super.value(v)
            }
        }.value(v)
        return hit
    }
    object : Rewriter() {
        override fun condition(c: Condition): Condition {
            when (c) {
                is Compare -> if (mentions(c.left) || mentions(c.right)) {
                    val n = if (c.left == field) numberOf(c.right) else if (c.right == field) numberOf(c.left) else null
                    if (n == null) plain = false else bounds += n
                }
                is Present -> if (mentions(c.value)) plain = false
                else -> {}
            }
            return super.condition(c)
        }
    }.condition(c)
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
    fun lit(n: BigDecimal) = Literal(if (n.scale() <= 0) "integer" else "decimal", n.toPlainString())
    fun cell(i: Int): Condition = when {
        i == 0 -> Compare(CompareOp.LT, field, lit(points.first()))
        i == 2 * points.size -> Compare(CompareOp.GT, field, lit(points.last()))
        i % 2 == 1 -> Compare(CompareOp.EQ, field, lit(points[(i - 1) / 2]))
        else -> And(listOf(Compare(CompareOp.GT, field, lit(points[i / 2 - 1])), Compare(CompareOp.LT, field, lit(points[i / 2]))))
    }
    val last = 2 * points.size
    val possible = BooleanArray(last + 1)
    for (i in 0..last) possible[i] = ask(cell(i)) ?: return null
    if (possible.all { it }) return null
    if (possible.none { it }) return null
    fun num(n: BigDecimal) = n.stripTrailingZeros().toPlainString()
    val runs = mutableListOf<String>()
    var i = 0
    while (i <= last) {
        if (!possible[i]) { i++; continue }
        var j = i
        while (j < last && possible[j + 1]) j++
        val lower = when {
            i == 0 -> null
            i % 2 == 1 -> "$name >= ${num(points[(i - 1) / 2])}"
            else -> "$name > ${num(points[i / 2 - 1])}"
        }
        val upper = when {
            j == last -> null
            j % 2 == 1 -> "$name <= ${num(points[(j - 1) / 2])}"
            else -> "$name < ${num(points[j / 2])}"
        }
        runs += listOfNotNull(lower, upper).joinToString(" and ").ifEmpty { "any $name" }
        i = j + 1
    }
    return runs.joinToString(" or ")
}
