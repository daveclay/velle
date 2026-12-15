package velle.conditionsolver.tableau

import velle.conditionsolver.conditions.Always
import velle.conditionsolver.conditions.And
import velle.conditionsolver.conditions.AllOf
import velle.conditionsolver.conditions.Arithmetic
import velle.conditionsolver.conditions.AtLeast
import velle.conditionsolver.conditions.AtMost
import velle.conditionsolver.conditions.Call
import velle.conditionsolver.conditions.Collection
import velle.conditionsolver.conditions.Compare
import velle.conditionsolver.conditions.CompareOp
import velle.conditionsolver.conditions.Condition
import velle.conditionsolver.conditions.Conditions
import velle.conditionsolver.conditions.Conditional
import velle.conditionsolver.conditions.Count
import velle.conditionsolver.conditions.Latest
import velle.conditionsolver.conditions.Defined
import velle.conditionsolver.conditions.DerivedHolds
import velle.conditionsolver.conditions.DerivedValue
import velle.conditionsolver.conditions.Direction
import velle.conditionsolver.conditions.Element
import velle.conditionsolver.conditions.Field
import velle.conditionsolver.conditions.InRefinement
import velle.conditionsolver.conditions.Literal
import velle.conditionsolver.conditions.Never
import velle.conditionsolver.conditions.Not
import velle.conditionsolver.conditions.Now
import velle.conditionsolver.conditions.Or
import velle.conditionsolver.conditions.Placeholder
import velle.conditionsolver.conditions.Present
import velle.conditionsolver.conditions.RecordValue
import velle.conditionsolver.conditions.Related
import velle.conditionsolver.conditions.Subject
import velle.conditionsolver.conditions.Sum
import velle.conditionsolver.conditions.Today
import velle.conditionsolver.conditions.UnresolvedCondition
import velle.conditionsolver.conditions.UnresolvedSource
import velle.conditionsolver.conditions.UnresolvedValue
import velle.conditionsolver.conditions.Value
import velle.conditionsolver.conditions.unresolvedReasons
import java.math.BigDecimal
import java.math.MathContext
import java.time.LocalTime
import velle.VType

/**
 * Decides whether a condition holds for a record of a finite [Example]. The evaluator computes every count, sum, and
 * collection from the records of the example, and it shares no code with the solver that proposes the values of an example.
 *
 * The rules for a missing value are the rules that the tableau uses (see the README):
 * - An ordered comparison (`<`, `<=`, `>`, `>=`) holds only when both sides are present.
 * - `==` holds when both sides are absent, and does not hold when exactly one side is absent. `!=` holds exactly when `==` does not.
 * - A value that reads a field through an absent record is absent, and arithmetic with an absent operand is absent.
 * - A membership test `x is R` on an absent record does not hold. Its negation holds under [AbsentMembership.NOT_IN_ANY]
 *   and does not hold under [AbsentMembership.FAILS_EITHER_WAY].
 * - An element whose summed field is absent adds nothing to the sum.
 *
 * The evaluator answers null when it cannot decide: a part that was not resolved, a field that the example leaves unset,
 * a function that the evaluator does not implement, or values of kinds that cannot be compared. The reason is kept in [why].
 * A null answer never counts as success.
 */
class Evaluator(private val conditions: Conditions, private val reading: AbsentMembership = AbsentMembership.NOT_IN_ANY) {

    /** The reason for the last answer of null from [holds], or null when the last answer was true or false. */
    var why: String? = null
        private set

    /** Raised inside the evaluator when something cannot be decided. */
    private class Cannot(why: String) : RuntimeException(why, null, false, false)

    /** Where an evaluation is: the example, the record that `this` stands for, and the elements of the enclosing collections, innermost first. */
    private class Ctx(val example: Example, val subject: Int, val env: List<Int>)

    private var depth = 0

    /** An example that holds both readings of the clock must have `today` be the calendar day of `now`, or the example cannot be judged. */
    private fun checkClock(example: Example) {
        val now = example.now ?: return
        val today = example.today ?: return
        if (now.days.setScale(0, java.math.RoundingMode.FLOOR).compareTo(today.days) != 0)
            throw Cannot("today is not the day that now falls in")
    }

    /**
     * Whether [condition], written about `this`, holds when `this` is the record [subject] of [example]. The answer is null when the
     * evaluator cannot decide, and [why] then says why.
     */
    fun holds(example: Example, subject: Int, condition: Condition): Boolean? {
        why = null
        depth = 0
        return try {
            checkClock(example)
            cond(condition, Ctx(example, subject, emptyList()))
        } catch (c: Cannot) {
            why = c.message
            null
        } catch (e: StackOverflowError) {
            why = "the definitions nest too deeply"
            null
        }
    }

    /** The value of [value], written about `this`, for the record [subject]. The value is absent when the answer is null and [why] is null. */
    fun valueOf(example: Example, subject: Int, value: Value): ExValue? {
        why = null
        depth = 0
        return try {
            checkClock(example)
            value(value, Ctx(example, subject, emptyList()))
        } catch (c: Cannot) {
            why = c.message
            null
        }
    }

    // ── Conditions ──────────────────────────────────────────────────────────

    private fun cond(c: Condition, ctx: Ctx): Boolean = when (c) {
        Always -> true
        Never -> false
        is And -> all(c.parts, ctx)
        is Or -> any(c.parts, ctx)
        is Not -> negation(c.inner, ctx)
        is Compare -> compare(c, ctx)
        is Present -> {
            val v = c.value
            // Whether a selection found a record does not depend on which tied record wins.
            if (v is Latest) selected(v, ctx).isNotEmpty() else value(v, ctx) != null
        }
        is InRefinement -> inRefinement(c, ctx)
        is AtLeast -> members(c.collection, ctx).size >= c.count
        is AtMost -> members(c.collection, ctx).size <= c.count
        is Defined -> if (value(c.record, ctx) == null) false else cond(c.definition, ctx)
        is DerivedHolds -> if (value(c.field.of, ctx) == null) false else cond(c.definition, ctx)
        is UnresolvedCondition -> throw Cannot("a part was not resolved: ${c.written} (${c.why})")
    }

    /** Every part holds. A part that fails settles the answer even when another part cannot be decided. */
    private fun all(parts: List<Condition>, ctx: Ctx): Boolean {
        var unknown: Cannot? = null
        for (p in parts) {
            try {
                if (!cond(p, ctx)) return false
            } catch (c: Cannot) {
                if (unknown == null) unknown = c
            }
        }
        unknown?.let { throw it }
        return true
    }

    /** Some part holds. A part that holds settles the answer even when another part cannot be decided. */
    private fun any(parts: List<Condition>, ctx: Ctx): Boolean {
        var unknown: Cannot? = null
        for (p in parts) {
            try {
                if (cond(p, ctx)) return true
            } catch (c: Cannot) {
                if (unknown == null) unknown = c
            }
        }
        unknown?.let { throw it }
        return false
    }

    /** Negation, with the special rule for a membership test or a derived property on an absent record. */
    private fun negation(inner: Condition, ctx: Ctx): Boolean {
        val record = when (inner) {
            is InRefinement -> inner.record
            is Defined -> inner.record
            is DerivedHolds -> inner.field.of
            else -> null
        }
        if (record != null && value(record, ctx) == null) return reading == AbsentMembership.NOT_IN_ANY
        return !cond(inner, ctx)
    }

    private fun inRefinement(c: InRefinement, ctx: Ctx): Boolean {
        val record = value(c.record, ctx) ?: return false
        val id = (record as? ExRecordRef)?.id ?: throw Cannot("${c.name} is tested on something that is not a record")
        val model = conditions.model
        if (c.name in model.shapes) return shapeMatches(ctx.example.record(id)?.shape ?: throw Cannot("record #$id is not in the example"), c.name)
        val definition = conditions.refinement(c.name)?.condition ?: throw Cannot("the refinement ${c.name} is unknown")
        val unresolved = definition.unresolvedReasons()
        if (unresolved.isNotEmpty()) throw Cannot("the refinement ${c.name} has an unresolved part: ${unresolved.first()}")
        if (++depth > MAX_DEPTH) throw Cannot("the refinement ${c.name} nests too deeply")
        try {
            return cond(conditions.expanded(definition), Ctx(ctx.example, id, emptyList()))
        } finally {
            depth--
        }
    }

    // ── Comparisons ─────────────────────────────────────────────────────────

    private fun compare(c: Compare, ctx: Ctx): Boolean {
        val left = value(c.left, ctx)
        val right = value(c.right, ctx)
        return when (c.op) {
            CompareOp.EQ -> equal(left, right)
            CompareOp.NE -> !equal(left, right)
            else -> {
                if (left == null || right == null) return false
                val order = order(left, right)
                when (c.op) {
                    CompareOp.LT -> order < 0
                    CompareOp.LE -> order <= 0
                    CompareOp.GT -> order > 0
                    else -> order >= 0
                }
            }
        }
    }

    private fun equal(a: ExValue?, b: ExValue?): Boolean {
        // An absent value equals only an absent value, so a record is never equal to an absent record.
        if (a == null || b == null) return a == null && b == null
        // Two records are the same record exactly when the two references name one id of the example, whatever the shapes of the references.
        if (a is ExRecordRef || b is ExRecordRef) {
            return (a as? ExRecordRef ?: throw Cannot("a record is compared with a value that is not a record")).id ==
                (b as? ExRecordRef ?: throw Cannot("a record is compared with a value that is not a record")).id
        }
        if (a is ExBool && b is ExBool) return a.value == b.value
        if (a is ExText && b is ExText) return a.text == b.text
        return order(a, b) == 0
    }

    /** The order of two present values of the same kind. A text is read as a time of day or a date when the other side is one. */
    private fun order(a: ExValue, b: ExValue): Int {
        val (x, y) = unify(a, b)
        return when {
            x is ExNumber && y is ExNumber -> x.value.compareTo(y.value)
            x is ExText && y is ExText -> x.text.compareTo(y.text)
            x is ExDate && y is ExDate -> x.days.compareTo(y.days)
            x is ExDateTime && y is ExDateTime -> x.days.compareTo(y.days)
            x is ExTime && y is ExTime -> x.days.compareTo(y.days)
            x is ExDuration && y is ExDuration -> x.days.compareTo(y.days)
            else -> throw Cannot("values of different kinds cannot be compared: $a and $b")
        }
    }

    private fun unify(a: ExValue, b: ExValue): Pair<ExValue, ExValue> = when {
        a is ExText && (b is ExTime || b is ExDate) -> parseText(a, b) to b
        b is ExText && (a is ExTime || a is ExDate) -> a to parseText(b, a)
        else -> a to b
    }

    private fun parseText(text: ExText, like: ExValue): ExValue = try {
        when (like) {
            is ExTime -> ExTime(BigDecimal(LocalTime.parse(text.text).toSecondOfDay()).divide(BigDecimal(86400), MathContext.DECIMAL128))
            else -> ExDate(BigDecimal(java.time.LocalDate.parse(text.text).toEpochDay()))
        }
    } catch (e: java.time.format.DateTimeParseException) {
        throw Cannot("the text \"${text.text}\" cannot be read as a time or a date")
    }

    // ── Values ──────────────────────────────────────────────────────────────

    private fun value(v: Value, ctx: Ctx): ExValue? = when (v) {
        is RecordValue -> when (val r = v.record) {
            is Subject -> ExRecordRef(ctx.subject)
            is Element -> ExRecordRef(ctx.env.getOrNull(r.up) ?: throw Cannot("an element reference reaches outside every collection"))
            is Placeholder -> throw Cannot("a placeholder is not a record of an example")
        }
        is Field -> field(v, ctx)
        is DerivedValue -> value(v.definition, ctx)
        is Literal -> literal(v)
        is Count -> ExNumber(BigDecimal(members(v.collection, ctx).size), true)
        is Sum -> sum(v, ctx)
        is Arithmetic -> arithmetic(v, ctx)
        is Call -> call(v, ctx)
        Now -> ctx.example.now ?: throw Cannot("the example holds no reading of now")
        Today -> ctx.example.today ?: throw Cannot("the example holds no reading of today")
        is UnresolvedValue -> throw Cannot("a value was not resolved: ${v.written} (${v.why})")
        is Conditional -> if (cond(v.condition, ctx)) value(v.then, ctx) else value(v.otherwise, ctx)
        is Latest -> {
            val chosen = selected(v, ctx)
            when (chosen.size) {
                0 -> null
                1 -> ExRecordRef(chosen.single())
                else -> throw Cannot("${chosen.size} records tie for the ${if (v.greatest) "latest" else "first"} ${v.collection.elementShape} by ${v.keys.joinToString(", ")}, and the example does not say which one wins")
            }
        }
    }

    /**
     * The members of the selection's collection that no other member beats, comparing the ordering keys in turn. The list is empty when the
     * collection is empty, holds one id when the selection is decided, and holds several ids when members tie on every key.
     */
    private fun selected(l: Latest, ctx: Ctx): List<Int> {
        val ids = members(l.collection, ctx)
        if (ids.isEmpty() || l.keys.isEmpty()) return ids
        val reads = l.keys.map { elementField(l.collection.elementShape, it) }
        val keyed = ids.map { id -> id to reads.map { r -> value(r, Ctx(ctx.example, id, emptyList())) ?: throw Cannot("a ${l.collection.elementShape} has no value for an ordering key of the selection") } }
        fun beats(a: List<ExValue>, b: List<ExValue>): Boolean {
            for (i in a.indices) {
                val o = order(a[i], b[i])
                if (o != 0) return if (l.greatest) o > 0 else o < 0
            }
            return false
        }
        return keyed.filter { (_, k) -> keyed.none { (_, other) -> beats(other, k) } }.map { it.first }
    }

    /** A field read directly from a selection: when records tie, the read is decided only when every tied record gives the same value. */
    private fun fieldOfSelection(f: Field, l: Latest, ctx: Ctx): ExValue? {
        val chosen = selected(l, ctx)
        if (chosen.isEmpty()) return null
        val answers = chosen.map { id -> field(f.copy(of = RecordValue(Subject(f.owner))), Ctx(ctx.example, id, emptyList())) }
        if (answers.distinct().size > 1) throw Cannot("${chosen.size} records tie for the ${if (l.greatest) "latest" else "first"} ${l.collection.elementShape}, and the tied records differ in ${f.name}")
        return answers.first()
    }

    private fun field(f: Field, ctx: Ctx): ExValue? {
        (f.of as? Latest)?.let { return fieldOfSelection(f, it, ctx) }
        val owner = value(f.of, ctx) ?: return null
        val id = (owner as? ExRecordRef)?.id ?: throw Cannot("the field ${f.name} is read from something that is not a record")
        val record = ctx.example.record(id) ?: throw Cannot("record #$id is not in the example")
        val optional = f.type is VType.Optional
        if (holdsOneRecord(f)) {
            if (!record.links.containsKey(f.name)) {
                if (optional) return null
                throw Cannot("the field ${f.name} of record #$id is not set in the example")
            }
            return record.links[f.name]?.let { ExRecordRef(it) }
        }
        if (!record.values.containsKey(f.name)) {
            if (f.derived) throw Cannot("the derived property ${f.name} could not be expanded, so the evaluator cannot read the property")
            if (optional) return null
            throw Cannot("the field ${f.name} of record #$id is not set in the example")
        }
        return record.values[f.name]
    }

    private fun literal(l: Literal): ExValue? = when (l.kind) {
        "integer" -> ExNumber(BigDecimal(l.text), true)
        "decimal" -> ExNumber(BigDecimal(l.text), false)
        "text" -> ExText(l.text)
        "boolean" -> ExBool(l.text == "true")
        "none" -> null
        "duration" -> {
            val (amount, unit) = l.text.split(" ")
            val n = BigDecimal(amount)
            val days = when (unit) {
                "seconds" -> n.divide(BigDecimal(86400), MathContext.DECIMAL128)
                "minutes" -> n.divide(BigDecimal(1440), MathContext.DECIMAL128)
                "hours" -> n.divide(BigDecimal(24), MathContext.DECIMAL128)
                "days" -> n
                "weeks" -> n.multiply(BigDecimal(7))
                else -> throw Cannot("the duration unit $unit is not handled")
            }
            ExDuration(days)
        }
        else -> throw Cannot("a literal of the kind ${l.kind} is not handled")
    }

    private fun number(v: ExValue?, what: String): ExNumber? = when (v) {
        null -> null
        is ExNumber -> v
        else -> throw Cannot("$what is not a number: $v")
    }

    private fun arithmetic(a: Arithmetic, ctx: Ctx): ExValue? {
        val l = value(a.left, ctx) ?: return null
        val r = value(a.right, ctx) ?: return null
        if (l is ExNumber && r is ExNumber) return numeric(a.op, l, r)
        return when (a.op) {
            "+" -> when {
                l is ExDate && r is ExDuration -> ExDate(l.days + r.days)
                l is ExDuration && r is ExDate -> ExDate(l.days + r.days)
                l is ExDateTime && r is ExDuration -> ExDateTime(l.days + r.days)
                l is ExDuration && r is ExDateTime -> ExDateTime(l.days + r.days)
                l is ExDuration && r is ExDuration -> ExDuration(l.days + r.days)
                else -> throw Cannot("$l + $r cannot be added")
            }
            "-" -> when {
                l is ExDate && r is ExDate -> ExDuration(l.days - r.days)
                l is ExDateTime && r is ExDateTime -> ExDuration(l.days - r.days)
                l is ExDate && r is ExDuration -> ExDate(l.days - r.days)
                l is ExDateTime && r is ExDuration -> ExDateTime(l.days - r.days)
                l is ExDuration && r is ExDuration -> ExDuration(l.days - r.days)
                else -> throw Cannot("$l - $r cannot be subtracted")
            }
            "*" -> when {
                l is ExDuration && r is ExNumber -> ExDuration(l.days * r.value)
                l is ExNumber && r is ExDuration -> ExDuration(l.value * r.days)
                else -> throw Cannot("$l * $r cannot be multiplied")
            }
            "/" -> when {
                l is ExDuration && r is ExNumber && r.value.signum() != 0 -> ExDuration(l.days.divide(r.value, MathContext.DECIMAL128))
                else -> throw Cannot("$l / $r cannot be divided")
            }
            else -> throw Cannot("$l ${a.op} $r is not handled")
        }
    }

    private fun numeric(op: String, l: ExNumber, r: ExNumber): ExNumber {
        val whole = l.whole && r.whole
        return when (op) {
            "+" -> ExNumber(l.value + r.value, whole)
            "-" -> ExNumber(l.value - r.value, whole)
            "*" -> ExNumber(l.value * r.value, whole)
            "/" -> {
                if (r.value.signum() == 0) throw Cannot("a division by zero")
                if (whole) ExNumber(l.value.divideToIntegralValue(r.value), true) else ExNumber(l.value.divide(r.value, MathContext.DECIMAL128), false)
            }
            "%" -> {
                if (r.value.signum() == 0) throw Cannot("a remainder by zero")
                ExNumber(l.value.remainder(r.value), whole)
            }
            else -> throw Cannot("the operator $op is not handled")
        }
    }

    private fun call(c: Call, ctx: Ctx): ExValue? {
        val args = c.args.map { value(it, ctx) }
        return when (c.name) {
            "max", "min" -> {
                if (args.isEmpty() || args.any { it == null }) return null
                val pick = args.reduce { a, b -> if ((order(a!!, b!!) >= 0) == (c.name == "max")) a else b }
                pick
            }
            "lowercase" -> (args.singleOrNull() as? ExText)?.let { ExText(it.text.lowercase()) } ?: if (args.singleOrNull() == null) null else throw Cannot("lowercase needs a text")
            "length" -> (args.singleOrNull() as? ExText)?.let { ExNumber(BigDecimal(it.text.length), true) } ?: if (args.singleOrNull() == null) null else throw Cannot("length needs a text")
            else -> throw Cannot("the function ${c.name} is not implemented by the evaluator")
        }
    }

    // ── Collections ─────────────────────────────────────────────────────────

    private fun shapeMatches(recordShape: String, elementShape: String): Boolean {
        if (recordShape == elementShape) return true
        val model = conditions.model
        fun known(n: String) = n in model.shapes || n in model.refinements
        if (!known(recordShape) || !known(elementShape)) return false
        return elementShape in model.basesOf(recordShape) || recordShape in model.basesOf(elementShape)
    }

    /** The ids of the records of the example that belong to [c], when the collection is read from the place that [ctx] describes. */
    private fun members(c: Collection, ctx: Ctx): List<Int> {
        val example = ctx.example
        val candidates: List<ExampleRecord> = when (val s = c.source) {
            is AllOf -> example.records.filter { shapeMatches(it.shape, s.shape) }
            is Related -> {
                val from = value(s.from, ctx) ?: return emptyList()
                val x = (from as? ExRecordRef)?.id ?: throw Cannot("a collection is read from something that is not a record")
                val rel = s.relationship
                when {
                    rel.direction == Direction.BACKWARD && !rel.many ->
                        example.records.filter { shapeMatches(it.shape, rel.declaredOn) && it.links[rel.field] == x }
                    rel.direction == Direction.BACKWARD ->
                        example.records.filter { shapeMatches(it.shape, rel.declaredOn) && x in it.many[rel.field].orEmpty() }
                    else -> (example.record(x) ?: throw Cannot("record #$x is not in the example")).many[rel.field].orEmpty()
                        .map { example.record(it) ?: throw Cannot("record #$it is not in the example") }
                }
            }
            is UnresolvedSource -> throw Cannot("a collection was not resolved: ${s.written} (${s.why})")
        }
        val where = c.where
        return candidates.filter { shapeMatches(it.shape, c.elementShape) }.filter {
            where == null || cond(where, Ctx(example, ctx.subject, listOf(it.id) + ctx.env))
        }.map { it.id }
    }

    private val fieldValues = HashMap<Pair<String, String>, Value>()

    /** The field of an element, written about `this` with derived values replaced by their definitions. */
    private fun elementField(shape: String, name: String): Value = fieldValues.getOrPut(shape to name) {
        val info = runCatching { conditions.model.membersOf(shape)[name] }.getOrNull() ?: throw Cannot("the shape $shape has no field $name")
        val member = Field(RecordValue(Subject(shape)), info.owner, name, info.type, info.derived != null)
        (conditions.expanded(Compare(CompareOp.GE, member, Literal("integer", "0"))) as? Compare)?.left
            ?: throw Cannot("the field $name of $shape could not be read")
    }

    private fun sum(s: Sum, ctx: Ctx): ExValue {
        val name = s.field ?: throw Cannot("a sum has no field")
        val shape = s.collection.elementShape
        val read = elementField(shape, name)
        var total = BigDecimal.ZERO
        var whole = true
        for (id in members(s.collection, ctx)) {
            val v = value(read, Ctx(ctx.example, id, emptyList())) ?: continue
            val n = number(v, "the $name of a $shape")!!
            total += n.value
            whole = whole && n.whole
        }
        return ExNumber(total, whole)
    }

    private companion object {
        const val MAX_DEPTH = 24
    }
}
