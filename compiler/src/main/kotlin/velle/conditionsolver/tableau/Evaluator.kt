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
        } catch (exception: Cannot) {
            why = exception.message
            null
        } catch (overflow: StackOverflowError) {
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
        } catch (exception: Cannot) {
            why = exception.message
            null
        }
    }

    // ── Conditions ──────────────────────────────────────────────────────────

    private fun cond(condition: Condition, ctx: Ctx): Boolean = when (condition) {
        Always -> true
        Never -> false
        is And -> all(condition.parts, ctx)
        is Or -> any(condition.parts, ctx)
        is Not -> negation(condition.inner, ctx)
        is Compare -> compare(condition, ctx)
        is Present -> {
            val presentValue = condition.value
            // Whether a selection found a record does not depend on which tied record wins.
            if (presentValue is Latest) selected(presentValue, ctx).isNotEmpty() else value(presentValue, ctx) != null
        }
        is InRefinement -> inRefinement(condition, ctx)
        is AtLeast -> members(condition.collection, ctx).size >= condition.count
        is AtMost -> members(condition.collection, ctx).size <= condition.count
        is Defined -> if (value(condition.record, ctx) == null) false else cond(condition.definition, ctx)
        is DerivedHolds -> if (value(condition.field.of, ctx) == null) false else cond(condition.definition, ctx)
        is UnresolvedCondition -> throw Cannot("a part was not resolved: ${condition.written} (${condition.why})")
    }

    /** Every part holds. A part that fails settles the answer even when another part cannot be decided. */
    private fun all(parts: List<Condition>, ctx: Ctx): Boolean {
        var unknown: Cannot? = null
        for (part in parts) {
            try {
                if (!cond(part, ctx)) return false
            } catch (exception: Cannot) {
                if (unknown == null) unknown = exception
            }
        }
        unknown?.let { throw it }
        return true
    }

    /** Some part holds. A part that holds settles the answer even when another part cannot be decided. */
    private fun any(parts: List<Condition>, ctx: Ctx): Boolean {
        var unknown: Cannot? = null
        for (part in parts) {
            try {
                if (cond(part, ctx)) return true
            } catch (exception: Cannot) {
                if (unknown == null) unknown = exception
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

    private fun inRefinement(membership: InRefinement, ctx: Ctx): Boolean {
        val record = value(membership.record, ctx) ?: return false
        val id = (record as? ExRecordRef)?.id ?: throw Cannot("${membership.name} is tested on something that is not a record")
        val model = conditions.model
        if (membership.name in model.shapes) return shapeMatches(ctx.example.record(id)?.shape ?: throw Cannot("record #$id is not in the example"), membership.name)
        val definition = conditions.refinement(membership.name)?.condition ?: throw Cannot("the refinement ${membership.name} is unknown")
        val unresolved = definition.unresolvedReasons()
        if (unresolved.isNotEmpty()) throw Cannot("the refinement ${membership.name} has an unresolved part: ${unresolved.first()}")
        if (++depth > MAX_DEPTH) throw Cannot("the refinement ${membership.name} nests too deeply")
        try {
            return cond(conditions.expanded(definition), Ctx(ctx.example, id, emptyList()))
        } finally {
            depth--
        }
    }

    // ── Comparisons ─────────────────────────────────────────────────────────

    private fun compare(comparison: Compare, ctx: Ctx): Boolean {
        val left = value(comparison.left, ctx)
        val right = value(comparison.right, ctx)
        return when (comparison.op) {
            CompareOp.EQ -> equal(left, right)
            CompareOp.NE -> !equal(left, right)
            else -> {
                if (left == null || right == null) return false
                val order = order(left, right)
                when (comparison.op) {
                    CompareOp.LT -> order < 0
                    CompareOp.LE -> order <= 0
                    CompareOp.GT -> order > 0
                    else -> order >= 0
                }
            }
        }
    }

    private fun equal(left: ExValue?, right: ExValue?): Boolean {
        // An absent value equals only an absent value, so a record is never equal to an absent record.
        if (left == null || right == null) return left == null && right == null
        // Two records are the same record exactly when the two references name one id of the example, whatever the shapes of the references.
        if (left is ExRecordRef || right is ExRecordRef) {
            return (left as? ExRecordRef ?: throw Cannot("a record is compared with a value that is not a record")).id ==
                (right as? ExRecordRef ?: throw Cannot("a record is compared with a value that is not a record")).id
        }
        if (left is ExBool && right is ExBool) return left.value == right.value
        if (left is ExText && right is ExText) return left.text == right.text
        return order(left, right) == 0
    }

    /** The order of two present values of the same kind. A text is read as a time of day or a date when the other side is one. */
    private fun order(left: ExValue, right: ExValue): Int {
        val (unifiedLeft, unifiedRight) = unify(left, right)
        return when {
            unifiedLeft is ExNumber && unifiedRight is ExNumber -> unifiedLeft.value.compareTo(unifiedRight.value)
            unifiedLeft is ExText && unifiedRight is ExText -> unifiedLeft.text.compareTo(unifiedRight.text)
            unifiedLeft is ExDate && unifiedRight is ExDate -> unifiedLeft.days.compareTo(unifiedRight.days)
            unifiedLeft is ExDateTime && unifiedRight is ExDateTime -> unifiedLeft.days.compareTo(unifiedRight.days)
            unifiedLeft is ExTime && unifiedRight is ExTime -> unifiedLeft.days.compareTo(unifiedRight.days)
            unifiedLeft is ExDuration && unifiedRight is ExDuration -> unifiedLeft.days.compareTo(unifiedRight.days)
            else -> throw Cannot("values of different kinds cannot be compared: $left and $right")
        }
    }

    private fun unify(left: ExValue, right: ExValue): Pair<ExValue, ExValue> = when {
        left is ExText && (right is ExTime || right is ExDate) -> parseText(left, right) to right
        right is ExText && (left is ExTime || left is ExDate) -> left to parseText(right, left)
        else -> left to right
    }

    private fun parseText(text: ExText, like: ExValue): ExValue = try {
        when (like) {
            is ExTime -> ExTime(BigDecimal(LocalTime.parse(text.text).toSecondOfDay()).divide(BigDecimal(86400), MathContext.DECIMAL128))
            else -> ExDate(BigDecimal(java.time.LocalDate.parse(text.text).toEpochDay()))
        }
    } catch (exception: java.time.format.DateTimeParseException) {
        throw Cannot("the text \"${text.text}\" cannot be read as a time or a date")
    }

    // ── Values ──────────────────────────────────────────────────────────────

    private fun value(value: Value, ctx: Ctx): ExValue? = when (value) {
        is RecordValue -> when (val record = value.record) {
            is Subject -> ExRecordRef(ctx.subject)
            is Element -> ExRecordRef(ctx.env.getOrNull(record.up) ?: throw Cannot("an element reference reaches outside every collection"))
            is Placeholder -> throw Cannot("a placeholder is not a record of an example")
        }
        is Field -> field(value, ctx)
        is DerivedValue -> value(value.definition, ctx)
        is Literal -> literal(value)
        is Count -> ExNumber(BigDecimal(members(value.collection, ctx).size), true)
        is Sum -> sum(value, ctx)
        is Arithmetic -> arithmetic(value, ctx)
        is Call -> call(value, ctx)
        Now -> ctx.example.now ?: throw Cannot("the example holds no reading of now")
        Today -> ctx.example.today ?: throw Cannot("the example holds no reading of today")
        is UnresolvedValue -> throw Cannot("a value was not resolved: ${value.written} (${value.why})")
        is Conditional -> if (cond(value.condition, ctx)) value(value.then, ctx) else value(value.otherwise, ctx)
        is Latest -> {
            val chosen = selected(value, ctx)
            when (chosen.size) {
                0 -> null
                1 -> ExRecordRef(chosen.single())
                else -> throw Cannot("${chosen.size} records tie for the ${if (value.greatest) "latest" else "first"} ${value.collection.elementShape} by ${value.keys.joinToString(", ")}, and the example does not say which one wins")
            }
        }
    }

    /**
     * The members of the selection's collection that no other member beats, comparing the ordering keys in turn. The list is empty when the
     * collection is empty, holds one id when the selection is decided, and holds several ids when members tie on every key.
     */
    private fun selected(selection: Latest, ctx: Ctx): List<Int> {
        val ids = members(selection.collection, ctx)
        if (ids.isEmpty() || selection.keys.isEmpty()) return ids
        val reads = selection.keys.map { elementField(selection.collection.elementShape, it) }
        val keyed = ids.map { id -> id to reads.map { keyRead -> value(keyRead, Ctx(ctx.example, id, emptyList())) ?: throw Cannot("a ${selection.collection.elementShape} has no value for an ordering key of the selection") } }
        fun beats(candidateKeys: List<ExValue>, otherKeys: List<ExValue>): Boolean {
            for (keyIndex in candidateKeys.indices) {
                val keyOrder = order(candidateKeys[keyIndex], otherKeys[keyIndex])
                if (keyOrder != 0) return if (selection.greatest) keyOrder > 0 else keyOrder < 0
            }
            return false
        }
        return keyed.filter { (_, keys) -> keyed.none { (_, otherKeys) -> beats(otherKeys, keys) } }.map { it.first }
    }

    /** A field read directly from a selection: when records tie, the read is decided only when every tied record gives the same value. */
    private fun fieldOfSelection(selectedField: Field, selection: Latest, ctx: Ctx): ExValue? {
        val chosen = selected(selection, ctx)
        if (chosen.isEmpty()) return null
        val answers = chosen.map { id -> field(selectedField.copy(of = RecordValue(Subject(selectedField.owner))), Ctx(ctx.example, id, emptyList())) }
        if (answers.distinct().size > 1) throw Cannot("${chosen.size} records tie for the ${if (selection.greatest) "latest" else "first"} ${selection.collection.elementShape}, and the tied records differ in ${selectedField.name}")
        return answers.first()
    }

    private fun field(field: Field, ctx: Ctx): ExValue? {
        (field.of as? Latest)?.let { return fieldOfSelection(field, it, ctx) }
        val owner = value(field.of, ctx) ?: return null
        val id = (owner as? ExRecordRef)?.id ?: throw Cannot("the field ${field.name} is read from something that is not a record")
        val record = ctx.example.record(id) ?: throw Cannot("record #$id is not in the example")
        val optional = field.type is VType.Optional
        if (holdsOneRecord(field)) {
            if (!record.links.containsKey(field.name)) {
                if (optional) return null
                throw Cannot("the field ${field.name} of record #$id is not set in the example")
            }
            return record.links[field.name]?.let { ExRecordRef(it) }
        }
        if (!record.values.containsKey(field.name)) {
            if (field.derived) throw Cannot("the derived property ${field.name} could not be expanded, so the evaluator cannot read the property")
            if (optional) return null
            throw Cannot("the field ${field.name} of record #$id is not set in the example")
        }
        return record.values[field.name]
    }

    private fun literal(literal: Literal): ExValue? = when (literal.kind) {
        "integer" -> ExNumber(BigDecimal(literal.text), true)
        "decimal" -> ExNumber(BigDecimal(literal.text), false)
        "text" -> ExText(literal.text)
        "boolean" -> ExBool(literal.text == "true")
        "none" -> null
        "duration" -> {
            val (amount, unit) = literal.text.split(" ")
            val quantity = BigDecimal(amount)
            val days = when (unit) {
                "seconds" -> quantity.divide(BigDecimal(86400), MathContext.DECIMAL128)
                "minutes" -> quantity.divide(BigDecimal(1440), MathContext.DECIMAL128)
                "hours" -> quantity.divide(BigDecimal(24), MathContext.DECIMAL128)
                "days" -> quantity
                "weeks" -> quantity.multiply(BigDecimal(7))
                else -> throw Cannot("the duration unit $unit is not handled")
            }
            ExDuration(days)
        }
        else -> throw Cannot("a literal of the kind ${literal.kind} is not handled")
    }

    private fun number(value: ExValue?, what: String): ExNumber? = when (value) {
        null -> null
        is ExNumber -> value
        else -> throw Cannot("$what is not a number: $value")
    }

    private fun arithmetic(operation: Arithmetic, ctx: Ctx): ExValue? {
        val left = value(operation.left, ctx) ?: return null
        val right = value(operation.right, ctx) ?: return null
        if (left is ExNumber && right is ExNumber) return numeric(operation.op, left, right)
        return when (operation.op) {
            "+" -> when {
                left is ExDate && right is ExDuration -> ExDate(left.days + right.days)
                left is ExDuration && right is ExDate -> ExDate(left.days + right.days)
                left is ExDateTime && right is ExDuration -> ExDateTime(left.days + right.days)
                left is ExDuration && right is ExDateTime -> ExDateTime(left.days + right.days)
                left is ExDuration && right is ExDuration -> ExDuration(left.days + right.days)
                else -> throw Cannot("$left + $right cannot be added")
            }
            "-" -> when {
                left is ExDate && right is ExDate -> ExDuration(left.days - right.days)
                left is ExDateTime && right is ExDateTime -> ExDuration(left.days - right.days)
                left is ExDate && right is ExDuration -> ExDate(left.days - right.days)
                left is ExDateTime && right is ExDuration -> ExDateTime(left.days - right.days)
                left is ExDuration && right is ExDuration -> ExDuration(left.days - right.days)
                else -> throw Cannot("$left - $right cannot be subtracted")
            }
            "*" -> when {
                left is ExDuration && right is ExNumber -> ExDuration(left.days * right.value)
                left is ExNumber && right is ExDuration -> ExDuration(left.value * right.days)
                else -> throw Cannot("$left * $right cannot be multiplied")
            }
            "/" -> when {
                left is ExDuration && right is ExNumber && right.value.signum() != 0 -> ExDuration(left.days.divide(right.value, MathContext.DECIMAL128))
                else -> throw Cannot("$left / $right cannot be divided")
            }
            else -> throw Cannot("$left ${operation.op} $right is not handled")
        }
    }

    private fun numeric(op: String, left: ExNumber, right: ExNumber): ExNumber {
        val whole = left.whole && right.whole
        return when (op) {
            "+" -> ExNumber(left.value + right.value, whole)
            "-" -> ExNumber(left.value - right.value, whole)
            "*" -> ExNumber(left.value * right.value, whole)
            "/" -> {
                if (right.value.signum() == 0) throw Cannot("a division by zero")
                if (whole) ExNumber(left.value.divideToIntegralValue(right.value), true) else ExNumber(left.value.divide(right.value, MathContext.DECIMAL128), false)
            }
            "%" -> {
                if (right.value.signum() == 0) throw Cannot("a remainder by zero")
                ExNumber(left.value.remainder(right.value), whole)
            }
            else -> throw Cannot("the operator $op is not handled")
        }
    }

    private fun call(functionCall: Call, ctx: Ctx): ExValue? {
        val args = functionCall.args.map { value(it, ctx) }
        return when (functionCall.name) {
            "max", "min" -> {
                if (args.isEmpty() || args.any { it == null }) return null
                val pick = args.reduce { kept, candidate -> if ((order(kept!!, candidate!!) >= 0) == (functionCall.name == "max")) kept else candidate }
                pick
            }
            "lowercase" -> (args.singleOrNull() as? ExText)?.let { ExText(it.text.lowercase()) } ?: if (args.singleOrNull() == null) null else throw Cannot("lowercase needs a text")
            "length" -> (args.singleOrNull() as? ExText)?.let { ExNumber(BigDecimal(it.text.length), true) } ?: if (args.singleOrNull() == null) null else throw Cannot("length needs a text")
            else -> throw Cannot("the function ${functionCall.name} is not implemented by the evaluator")
        }
    }

    // ── Collections ─────────────────────────────────────────────────────────

    private fun shapeMatches(recordShape: String, elementShape: String): Boolean {
        if (recordShape == elementShape) return true
        val model = conditions.model
        fun known(shape: String) = shape in model.shapes || shape in model.refinements
        if (!known(recordShape) || !known(elementShape)) return false
        return elementShape in model.basesOf(recordShape) || recordShape in model.basesOf(elementShape)
    }

    /** The ids of the records of the example that belong to [collection], when the collection is read from the place that [ctx] describes. */
    private fun members(collection: Collection, ctx: Ctx): List<Int> {
        val example = ctx.example
        val candidates: List<ExampleRecord> = when (val source = collection.source) {
            is AllOf -> example.records.filter { shapeMatches(it.shape, source.shape) }
            is Related -> {
                val from = value(source.from, ctx) ?: return emptyList()
                val fromId = (from as? ExRecordRef)?.id ?: throw Cannot("a collection is read from something that is not a record")
                val relationship = source.relationship
                when {
                    relationship.direction == Direction.BACKWARD && !relationship.many ->
                        example.records.filter { shapeMatches(it.shape, relationship.declaredOn) && it.links[relationship.field] == fromId }
                    relationship.direction == Direction.BACKWARD ->
                        example.records.filter { shapeMatches(it.shape, relationship.declaredOn) && fromId in it.many[relationship.field].orEmpty() }
                    else -> (example.record(fromId) ?: throw Cannot("record #$fromId is not in the example")).many[relationship.field].orEmpty()
                        .map { example.record(it) ?: throw Cannot("record #$it is not in the example") }
                }
            }
            is UnresolvedSource -> throw Cannot("a collection was not resolved: ${source.written} (${source.why})")
        }
        val where = collection.where
        return candidates.filter { shapeMatches(it.shape, collection.elementShape) }.filter {
            where == null || cond(where, Ctx(example, ctx.subject, listOf(it.id) + ctx.env))
        }.map { it.id }
    }

    /** A field of a shape, named by the shape and the name of the field. */
    private data class ShapeField(val shape: String, val field: String)

    /** The field of an element for each shape and field name, worked out once. */
    private class KeptElementFields {
        private val valueByShapeField = HashMap<ShapeField, Value>()

        /** The value kept for [shapeField], or the one [computing] gives, which is then kept. */
        fun valueOf(shapeField: ShapeField, computing: () -> Value): Value = valueByShapeField.getOrPut(shapeField, computing)
    }

    private val fieldValues = KeptElementFields()

    /** The field of an element, written about `this` with derived values replaced by their definitions. */
    private fun elementField(shape: String, name: String): Value = fieldValues.valueOf(ShapeField(shape, name)) {
        val info = runCatching { conditions.model.membersOf(shape)[name] }.getOrNull() ?: throw Cannot("the shape $shape has no field $name")
        val member = Field(RecordValue(Subject(shape)), info.owner, name, info.type, info.derived != null)
        (conditions.expanded(Compare(CompareOp.GE, member, Literal("integer", "0"))) as? Compare)?.left
            ?: throw Cannot("the field $name of $shape could not be read")
    }

    private fun sum(summation: Sum, ctx: Ctx): ExValue {
        val name = summation.field ?: throw Cannot("a sum has no field")
        val shape = summation.collection.elementShape
        val read = elementField(shape, name)
        var total = BigDecimal.ZERO
        var whole = true
        for (id in members(summation.collection, ctx)) {
            val elementValue = value(read, Ctx(ctx.example, id, emptyList())) ?: continue
            val elementNumber = number(elementValue, "the $name of a $shape")!!
            total += elementNumber.value
            whole = whole && elementNumber.whole
        }
        return ExNumber(total, whole)
    }

    private companion object {
        const val MAX_DEPTH = 24
    }
}
