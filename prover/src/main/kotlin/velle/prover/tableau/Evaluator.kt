package velle.prover.tableau

import velle.prover.conditions.Always
import velle.prover.conditions.timeOfDayOf
import velle.prover.conditions.And
import velle.prover.conditions.AllOf
import velle.prover.conditions.Arithmetic
import velle.prover.conditions.AtLeast
import velle.prover.conditions.AtMost
import velle.prover.conditions.Call
import velle.prover.conditions.Collection
import velle.prover.conditions.Compare
import velle.prover.conditions.CompareOp
import velle.prover.conditions.Condition
import velle.prover.conditions.Conditions
import velle.prover.conditions.Conditional
import velle.prover.conditions.Count
import velle.prover.conditions.Latest
import velle.prover.conditions.Defined
import velle.prover.conditions.DerivedHolds
import velle.prover.conditions.DerivedValue
import velle.prover.conditions.Direction
import velle.prover.conditions.Element
import velle.prover.conditions.Field
import velle.prover.conditions.InRefinement
import velle.prover.conditions.Literal
import velle.prover.conditions.Never
import velle.prover.conditions.Not
import velle.prover.conditions.Now
import velle.prover.conditions.Or
import velle.prover.conditions.Placeholder
import velle.prover.conditions.Present
import velle.prover.conditions.RecordValue
import velle.prover.conditions.Related
import velle.prover.conditions.Subject
import velle.prover.conditions.Sum
import velle.prover.conditions.Today
import velle.prover.conditions.UnresolvedCondition
import velle.prover.conditions.UnresolvedSource
import velle.prover.conditions.UnresolvedValue
import velle.prover.conditions.Value
import velle.prover.conditions.unresolvedReasons
import velle.prover.conditions.ConditionPrinter
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.math.MathContext
import java.time.LocalTime
import velle.EnumType
import velle.FunctionResolver
import velle.LiteralRead
import velle.VType
import velle.ext.FunctionContext
import velle.ext.Returns
import velle.ext.Typed
import velle.canonicalAny
import velle.equalAny
import velle.readLiteral

/** What kept the evaluator from deciding whether a condition holds. */
enum class UndecidedCause {
    /**
     * A part of the conditions that the evaluator cannot read at all: a part, a value, or a collection that was not resolved, a refinement
     * with such a part, or a derived property that could not be expanded. No other example can be decided either.
     */
    UNREADABLE_PART,

    /** Something about the example at hand, such as a field that the example leaves unset or values that cannot be compared. */
    THE_EXAMPLE,
}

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

    /** What kept the evaluator from deciding the last answer of null from [holds], or null when the last answer was true or false. */
    var undecidedCause: UndecidedCause? = null
        private set

    /** Raised inside the evaluator when something cannot be decided, for the cause [undecidedCause]. */
    private class Cannot(why: String, val undecidedCause: UndecidedCause = UndecidedCause.THE_EXAMPLE) : RuntimeException(why, null, false, false)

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
        undecidedCause = null
        depth = 0
        return try {
            checkClock(example)
            cond(condition, Ctx(example, subject, emptyList()))
        } catch (cannot: Cannot) {
            why = cannot.message
            undecidedCause = cannot.undecidedCause
            null
        } catch (overflow: StackOverflowError) {
            why = "the definitions nest too deeply"
            undecidedCause = UndecidedCause.THE_EXAMPLE
            null
        }
    }

    /** The value of [value], written about `this`, for the record [subject]. The value is absent when the answer is null and [why] is null. */
    fun valueOf(example: Example, subject: Int, value: Value): ExValue? {
        why = null
        undecidedCause = null
        depth = 0
        return try {
            checkClock(example)
            value(value, Ctx(example, subject, emptyList()))
        } catch (cannot: Cannot) {
            why = cannot.message
            undecidedCause = cannot.undecidedCause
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
        is UnresolvedCondition -> throw Cannot("a part was not resolved: ${condition.written} (${condition.why})", UndecidedCause.UNREADABLE_PART)
    }

    /** Every part holds. A part that fails settles the answer even when another part cannot be decided. */
    private fun all(parts: List<Condition>, ctx: Ctx): Boolean {
        var unknown: Cannot? = null
        for (part in parts) {
            try {
                if (!cond(part, ctx)) return false
            } catch (cannot: Cannot) {
                if (unknown == null) unknown = cannot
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
            } catch (cannot: Cannot) {
                if (unknown == null) unknown = cannot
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

    private fun inRefinement(test: InRefinement, ctx: Ctx): Boolean {
        val record = value(test.record, ctx) ?: return false
        val id = (record as? ExRecordRef)?.id ?: throw Cannot("${test.name} is tested on something that is not a record")
        val model = conditions.model
        if (test.name in model.shapes) return shapeMatches(ctx.example.record(id)?.shape ?: throw Cannot("record #$id is not in the example"), test.name)
        val definition = conditions.refinement(test.name)?.condition ?: throw Cannot("the refinement ${test.name} is unknown")
        val unresolved = definition.unresolvedReasons()
        if (unresolved.isNotEmpty()) throw Cannot("the refinement ${test.name} has an unresolved part: ${unresolved.first()}", UndecidedCause.UNREADABLE_PART)
        if (++depth > MAX_DEPTH) throw Cannot("the refinement ${test.name} nests too deeply")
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
            else -> ordered(comparison.op, left, right)
        }
    }

    /** An ordered comparison by [op], which holds only when both sides are present. */
    private fun ordered(op: CompareOp, left: ExValue?, right: ExValue?): Boolean {
        if (left == null || right == null) return false
        val order = order(left, right)
        return when (op) {
            CompareOp.LT -> order < 0
            CompareOp.LE -> order <= 0
            CompareOp.GT -> order > 0
            else -> order >= 0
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

    /** The two sides of a comparison, with a text read as a time or a date where the other side is one. */
    private data class ComparedSides(val left: ExValue, val right: ExValue)

    private fun unify(left: ExValue, right: ExValue): ComparedSides = when {
        left is ExText && (right is ExTime || right is ExDate) -> ComparedSides(parseText(left, right), right)
        right is ExText && (left is ExTime || left is ExDate) -> ComparedSides(left, parseText(right, left))
        else -> ComparedSides(left, right)
    }

    private fun parseText(text: ExText, like: ExValue): ExValue = try {
        when (like) {
            is ExTime -> ExTime(timeValue(LocalTime.parse(text.text)))
            else -> ExDate(BigDecimal(java.time.LocalDate.parse(text.text).toEpochDay()))
        }
    } catch (parseError: java.time.format.DateTimeParseException) {
        throw Cannot("the text \"${text.text}\" cannot be read as a time or a date")
    }

    /** A time of day as a fraction of one day, with the nanoseconds kept. */
    private fun timeValue(time: LocalTime): BigDecimal = BigDecimal(time.toNanoOfDay()).divide(BigDecimal(NANOS_PER_DAY), MathContext.DECIMAL128)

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
        is UnresolvedValue -> throw Cannot("a value was not resolved: ${value.written} (${value.why})", UndecidedCause.UNREADABLE_PART)
        is Conditional -> if (cond(value.condition, ctx)) value(value.then, ctx) else value(value.otherwise, ctx)
        is Latest -> selectedRecord(value, ctx)
    }

    /** The record that a selection picks, absent when the collection is empty. */
    private fun selectedRecord(selection: Latest, ctx: Ctx): ExValue? {
        val chosen = selected(selection, ctx)
        return when (chosen.size) {
            0 -> null
            1 -> ExRecordRef(chosen.single())
            else -> throw Cannot("${chosen.size} records tie for the ${if (selection.greatest) "latest" else "first"} ${selection.collection.elementShape} by ${selection.keys.joinToString(", ")}, and the example does not say which one wins")
        }
    }

    /**
     * The members of the selection's collection that no other member beats, comparing the ordering keys in turn. The list is empty when the
     * collection is empty, holds one id when the selection is decided, and holds several ids when members tie on every key.
     */
    /** One member of a selection's collection, by its record's [id], with the values of its ordering [keys] in turn. */
    private data class KeyedMember(val id: Int, val keys: List<ExValue>)

    private fun selected(selection: Latest, ctx: Ctx): List<Int> {
        val ids = members(selection.collection, ctx)
        if (ids.isEmpty() || selection.keys.isEmpty()) return ids
        val reads = selection.keys.map { elementField(selection.collection.elementShape, it) }
        val keyed = ids.map { id -> KeyedMember(id, reads.map { keyRead -> value(keyRead, Ctx(ctx.example, id, emptyList())) ?: throw Cannot("a ${selection.collection.elementShape} has no value for an ordering key of the selection") }) }
        return keyed.filter { member -> keyed.none { other -> beats(other.keys, member.keys, selection.greatest) } }.map { member -> member.id }
    }

    /** Whether the ordering keys [first] beat [second]: the first key that differs decides, the greater winning when [greatest] is true. */
    private fun beats(first: List<ExValue>, second: List<ExValue>, greatest: Boolean): Boolean {
        for (keyIndex in first.indices) {
            val keyOrder = order(first[keyIndex], second[keyIndex])
            if (keyOrder != 0) return if (greatest) keyOrder > 0 else keyOrder < 0
        }
        return false
    }

    /** A field read directly from a selection: when records tie, the read is decided only when every tied record gives the same value. */
    private fun fieldOfSelection(field: Field, selection: Latest, ctx: Ctx): ExValue? {
        val chosen = selected(selection, ctx)
        if (chosen.isEmpty()) return null
        val answers = chosen.map { id -> field(field.copy(of = RecordValue(Subject(field.owner))), Ctx(ctx.example, id, emptyList())) }
        if (answers.distinct().size > 1) throw Cannot("${chosen.size} records tie for the ${if (selection.greatest) "latest" else "first"} ${selection.collection.elementShape}, and the tied records differ in ${field.name}")
        return answers.first()
    }

    private fun field(field: Field, ctx: Ctx): ExValue? {
        (field.of as? Latest)?.let { return fieldOfSelection(field, it, ctx) }
        val owner = value(field.of, ctx) ?: return null
        val id = (owner as? ExRecordRef)?.id ?: throw Cannot("the field ${field.name} is read from something that is not a record")
        val record = ctx.example.record(id) ?: throw Cannot("record #$id is not in the example")
        val optional = field.type is VType.Optional
        if (holdsOneRecord(field)) {
            if (field.name !in record.links) {
                if (optional) return null
                throw Cannot("the field ${field.name} of record #$id is not set in the example")
            }
            return record.links[field.name]?.let { ExRecordRef(it) }
        }
        if (field.name !in record.values) {
            if (field.derived) throw Cannot("the derived property ${field.name} could not be expanded, so the evaluator cannot read the property", UndecidedCause.UNREADABLE_PART)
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
        "time" -> ExTime(timeValue(timeOfDayOf(literal.text) ?: throw Cannot("the text \"${literal.text}\" cannot be read as a time of day")))
        "none" -> null
        "duration" -> {
            val (amount, unit) = literal.text.split(" ")
            val count = BigDecimal(amount)
            val days = when (unit) {
                "seconds" -> count.divide(BigDecimal(86400), MathContext.DECIMAL128)
                "minutes" -> count.divide(BigDecimal(1440), MathContext.DECIMAL128)
                "hours" -> count.divide(BigDecimal(24), MathContext.DECIMAL128)
                "days" -> count
                "weeks" -> count.multiply(BigDecimal(7))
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

    private fun arithmetic(arithmetic: Arithmetic, ctx: Ctx): ExValue? {
        val left = value(arithmetic.left, ctx) ?: return null
        val right = value(arithmetic.right, ctx) ?: return null
        if (left is ExNumber && right is ExNumber) return if (arithmetic.op == "*") product(arithmetic, left, right) else numeric(arithmetic.op, left, right)
        return when (arithmetic.op) {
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
                // The runtime cuts the difference of two moments toward zero to whole seconds (`Duration.between` and `ofJava`).
                left is ExDateTime && right is ExDateTime -> wholeSeconds(left.days - right.days)
                left is ExTime && right is ExTime -> wholeSeconds(left.days - right.days)
                left is ExDate && right is ExDuration -> ExDate(left.days - right.days)
                left is ExDateTime && right is ExDuration -> ExDateTime(left.days - right.days)
                left is ExDuration && right is ExDuration -> ExDuration(left.days - right.days)
                else -> throw Cannot("$left - $right cannot be subtracted")
            }
            // The exact difference of two moments, which only the background facts of the tableau use.
            MomentDifferences.EXACT_MINUS -> when {
                left is ExDateTime && right is ExDateTime -> ExDuration(left.days - right.days)
                left is ExTime && right is ExTime -> ExDuration(left.days - right.days)
                else -> throw Cannot("$left and $right have no exact difference")
            }
            "*" -> when {
                left is ExDuration && right is ExNumber -> ExDuration(left.days * right.value)
                left is ExNumber && right is ExDuration -> ExDuration(left.value * right.days)
                else -> throw Cannot("$left * $right cannot be multiplied")
            }
            // Velle's type checker has no duration divided by a number, and the runtime refuses the form ("'/' on non-number").
            "/" -> throw Cannot("$left / $right cannot be divided")
            else -> throw Cannot("$left ${arithmetic.op} $right is not handled")
        }
    }

    /**
     * A span of [days] cut toward zero to whole seconds. The days are first rounded to the nanosecond, because a moment counted in days
     * is a decimal that was rounded to 34 digits, and a difference of whole seconds could otherwise land a hair under the whole number.
     */
    private fun wholeSeconds(days: BigDecimal): ExDuration {
        val seconds = days.multiply(SECONDS_PER_DAY).setScale(9, java.math.RoundingMode.HALF_UP).setScale(0, java.math.RoundingMode.DOWN)
        return ExDuration(seconds.divide(SECONDS_PER_DAY, MathContext.DECIMAL128))
    }

    /**
     * A product of two numbers. Money times a decimal rounds to the cent, half to even, as `Money.times` does, so the evaluator rounds when
     * exactly one side is money. The evaluator reads the type of each side from the resolved value, not from the number, because an
     * [ExNumber] does not say whether the number is an amount of money, and a flag on [ExNumber] would have to be carried through every
     * place that makes one. When a side's type cannot be told and the exact product has more than two decimal places, the product could be
     * either, so the evaluation stops instead of guessing.
     */
    private fun product(arithmetic: Arithmetic, leftNumber: ExNumber, rightNumber: ExNumber): ExNumber {
        val exact = numeric("*", leftNumber, rightNumber)
        val leftIsMoney = moneyOf(arithmetic.left)
        val rightIsMoney = moneyOf(arithmetic.right)
        if ((leftIsMoney == true && rightIsMoney == false) || (leftIsMoney == false && rightIsMoney == true)) return ExNumber(roundToCent(exact.value), false)
        if ((leftIsMoney == null || rightIsMoney == null) && exact.value.stripTrailingZeros().scale() > 2) {
            throw Cannot("the product ${ConditionPrinter.value(arithmetic)} may be money, which rounds to the cent, and the evaluator cannot tell")
        }
        return exact
    }

    private fun numeric(op: String, leftNumber: ExNumber, rightNumber: ExNumber): ExNumber {
        val whole = leftNumber.whole && rightNumber.whole
        return when (op) {
            "+" -> ExNumber(leftNumber.value + rightNumber.value, whole)
            "-" -> ExNumber(leftNumber.value - rightNumber.value, whole)
            "*" -> ExNumber(leftNumber.value * rightNumber.value, whole)
            // As in the runtime (`a.divide(b, MathContext.DECIMAL64)`): a decimal with 16 significant digits, also for two whole numbers,
            // so 3 / 2 is 1.5. The runtime throws on a zero divisor, and the evaluation fails here in the same way. The quotient is not
            // marked whole, because a quotient of whole numbers is a whole number only for some values.
            "/" -> {
                if (rightNumber.value.signum() == 0) throw Cannot("a division by zero")
                ExNumber(leftNumber.value.divide(rightNumber.value, MathContext.DECIMAL64), false)
            }
            "%" -> {
                if (rightNumber.value.signum() == 0) throw Cannot("a remainder by zero")
                ExNumber(leftNumber.value.remainder(rightNumber.value), whole)
            }
            else -> throw Cannot("the operator $op is not handled")
        }
    }

    /**
     * The value of a call. A text test is worked out as the runtime works it out. Any other call goes through Velle's own function:
     * the function is looked up in the model's function scope, the signature is matched by the model's function resolver, the values
     * are turned into the Kotlin values that the signature's body takes, and the result is turned back. The evaluator therefore cannot
     * disagree with the runtime about what a function does. As in the runtime, an absent argument makes the call absent, and the body
     * is not run.
     */
    private fun call(call: Call, ctx: Ctx): ExValue? {
        call.textOperator?.let { return textTest(it, call, ctx) }
        if (call.isEmptyTest) return when (val tested = value(call.args[0], ctx)) {
            is ExMany -> ExBool(tested.items.isEmpty())
            else -> throw Cannot("a test of emptiness on something that is not a collection of values: ${ConditionPrinter.value(call)}")
        }
        if (call.isBlankTest) return when (val tested = value(call.args[0], ctx)) {
            null -> null
            is ExText -> ExBool(tested.text.isBlank())
            else -> throw Cannot("a test of blankness on something that is not a text: ${ConditionPrinter.value(call)}")
        }
        if (call.isPattern) return pattern(call, ctx)
        if (call.isJoin) return joined(call, ctx)
        val args = call.args.map { value(it, ctx) }
        if (args.any { it == null }) return null
        val given = args.map { it!! }
        val model = conditions.model
        val function = model.functionScope[call.name] ?: throw Cannot("the function ${call.name} is unknown")
        val written = ConditionPrinter.value(call)
        val resolverArgs = call.args.indices.map { FunctionResolver.Arg(argumentType(call.args[it], given[it]), isConstantValue(call.args[it])) }
        val ok = when (val outcome = model.functionResolver.resolve(function, written, resolverArgs) { ConditionPrinter.value(call.args[it]) }) {
            is FunctionResolver.Outcome.Ok -> outcome
            is FunctionResolver.Outcome.NoMatch -> throw Cannot(outcome.reasons.firstOrNull()?.message ?: "$written matches no signature")
        }
        val typed = given.indices.map { argIndex -> typedArgument(call.args[argIndex], given[argIndex], ok.argTypes[argIndex], written) }
        val raw = try {
            ok.signature.apply(FunctionContext.COMPILE_TIME, typed)
        } catch (failure: Exception) {
            throw Cannot("the function ${call.name} could not be run without a running system (${failure.message ?: failure.javaClass.simpleName})")
        }
        val wholeAnswer = ok.signature.result is Returns.SameAs && given.all { it is ExNumber && it.whole }
        return resultOf(raw, ok.result, wholeAnswer)
    }

    /** The pieces of a joined text put together. The runtime makes the text absent when any piece is absent. Only text pieces are read. */
    private fun joined(call: Call, ctx: Ctx): ExValue? {
        val text = StringBuilder()
        for (part in call.args) {
            when (val piece = value(part, ctx)) {
                null -> return null
                is ExText -> text.append(piece.text)
                else -> throw Cannot("a piece that is not a text cannot be put into a text: ${ConditionPrinter.value(call)}")
            }
        }
        return ExText(text.toString())
    }

    /**
     * The pattern written with pieces: each run is pattern, and each text piece is its characters, quoted, as the runtime builds the pattern.
     * An absent piece makes the pattern absent, and a piece that is not a text, such as a field of the type `Regex`, is not read.
     */
    private fun pattern(call: Call, ctx: Ctx): ExValue? {
        val pattern = StringBuilder()
        for (part in call.args) {
            if (part is Literal && part.kind == "text") { pattern.append(part.text); continue }
            val declared = (plainValue(part) as? Field)?.type?.let { if (it is VType.Optional) it.inner else it }
            if (declared != null && declared != VType.Text) throw Cannot("a piece of a pattern that is not a text: ${ConditionPrinter.value(part)}")
            when (val piece = value(part, ctx)) {
                null -> return null
                is ExText -> pattern.append(Regex.escape(piece.text))
                else -> throw Cannot("a piece of a pattern that is not a text: ${ConditionPrinter.value(part)}")
            }
        }
        return ExText(pattern.toString())
    }

    private fun isConstantValue(value: Value): Boolean = value is Literal && (value.kind == "integer" || value.kind == "decimal" || value.kind == "text")

    /** The type that the function resolver sees for an argument: the runtime reads every number as a decimal, and a word of a declared type as that type. */
    private fun argumentType(argument: Value, given: ExValue): VType {
        val declared = when (val plain = plainValue(argument)) {
            is Field -> plain.type
            is Call -> plain.type
            else -> null
        }?.let { if (it is VType.Optional) it.inner else it }
        if (declared is VType.Ext) {
            // A word of a declared type is its text, and an amount of money is a number that the type reads. No other extension type is read.
            if (conditions.model.registry.typeFor(declared) !is EnumType && kindOf(declared) != Kind.NUM)
                throw Cannot("a value of the type ${declared.qualifiedName} cannot be given to a function by the evaluator")
            return declared
        }
        if (declared == VType.UuidT || declared == VType.BytesT) throw Cannot("a value of the type ${declared} cannot be given to a function by the evaluator")
        return when (given) {
            is ExNumber -> VType.Num("decimal")
            is ExText -> VType.Text
            is ExBool -> VType.Bool
            is ExDate -> VType.DateT
            is ExDateTime -> VType.DateTimeT
            is ExTime -> VType.TimeT
            is ExDuration -> VType.DurationT
            is ExRecordRef, is ExMany -> throw Cannot("a function that takes a record or a collection cannot be run by the evaluator")
        }
    }

    /** One argument as the body of the signature takes it: the registered type and the Kotlin value of that type. */
    private fun typedArgument(source: Value, given: ExValue, type: VType?, written: String): Typed {
        val registry = conditions.model.registry
        if (type == null || type is VType.CollS) throw Cannot("$written takes a collection, which the evaluator cannot give to a function")
        val kind = registry.typeFor(type) ?: throw Cannot("$written: no type for the argument ${ConditionPrinter.value(source)}")
        val builtin = kind.namespace == "velle" && registry.builtins[kind.name] === kind
        // A constant beside a value of a declared type reads as that type, through the reader of the type (as in the runtime). An amount
        // of money, which the example holds as a number, is read the same way.
        if (!builtin && (given is ExNumber || (given is ExText && isConstantValue(source)))) {
            val read = if (given is ExNumber) kind.readLiteral(given.value, null) else kind.readLiteral(null, (given as ExText).text)
            return Typed(kind, (read as? LiteralRead.Ok)?.value ?: throw Cannot("$written: ${ConditionPrinter.value(source)} cannot be read as ${kind.name}"))
        }
        return Typed(kind, rawOf(given))
    }

    /** A value as the Kotlin value that a function body takes. */
    private fun rawOf(value: ExValue): Any = when (value) {
        is ExNumber -> value.value
        is ExText -> value.text
        is ExBool -> value.value
        is ExDate -> LocalDate.ofEpochDay(wholeOf(value.days, "a date"))
        is ExDateTime -> {
            val seconds = value.days.multiply(SECONDS_PER_DAY)
            val whole = seconds.setScale(0, RoundingMode.FLOOR)
            Instant.ofEpochSecond(whole.toLong(), seconds.subtract(whole).movePointRight(9).setScale(0, RoundingMode.HALF_UP).toLong())
        }
        is ExTime -> LocalTime.ofNanoOfDay(value.days.multiply(SECONDS_PER_DAY).movePointRight(9).setScale(0, RoundingMode.HALF_UP).toLong())
        // A duration is held in days, and a part of a day such as 2 hours and a half is a division that the decimal arithmetic rounds in its last digits, so the seconds are rounded away from that noise.
        is ExDuration -> Duration.ofSeconds(wholeOf(value.days.multiply(SECONDS_PER_DAY).let { seconds -> seconds.setScale(0, RoundingMode.HALF_UP).takeIf { (seconds - it).abs() < DURATION_NOISE } ?: seconds }, "a duration in seconds"))
        is ExRecordRef, is ExMany -> throw Cannot("$value cannot be given to a function")
    }

    private fun wholeOf(number: BigDecimal, what: String): Long = try {
        number.setScale(0, RoundingMode.UNNECESSARY).longValueExact()
    } catch (arithmeticError: ArithmeticException) {
        throw Cannot("$what has a fraction or is too large: ${number.stripTrailingZeros().toPlainString()}")
    }

    /** The result of a function body as a value. A body gives null for an absent result. */
    private fun resultOf(raw: Any?, type: VType, whole: Boolean): ExValue? {
        if (raw == null) return null
        val bare = if (type is VType.Optional) type.inner else type
        val registry = conditions.model.registry
        val kind = registry.typeFor(bare)
        if (kind != null && !(kind.namespace == "velle" && registry.builtins[kind.name] === kind)) return declaredResultOf(raw, bare, kind)
        val integerType = bare is VType.Num && (bare.name == "integer" || bare.name == "long")
        return when (raw) {
            is BigDecimal -> ExNumber(raw, integerType || whole)
            is Int -> ExNumber(BigDecimal(raw), true)
            is Long -> ExNumber(BigDecimal(raw), true)
            is String -> ExText(raw)
            is Boolean -> ExBool(raw)
            is LocalDate -> ExDate(BigDecimal(raw.toEpochDay()))
            is Instant -> ExDateTime(BigDecimal(raw.epochSecond).add(BigDecimal(raw.nano).movePointLeft(9)).divide(SECONDS_PER_DAY, MathContext.DECIMAL128))
            is Duration ->
                if (raw.nano != 0) throw Cannot("a function gave a duration with a part of a second")
                else ExDuration(BigDecimal(raw.seconds).divide(SECONDS_PER_DAY, MathContext.DECIMAL128))
            is LocalTime -> ExTime(BigDecimal(raw.toNanoOfDay()).movePointLeft(9).divide(SECONDS_PER_DAY, MathContext.DECIMAL128))
            else -> throw Cannot("a function gave $raw, which the evaluator cannot read")
        }
    }

    /** The result [raw] of a function whose result type [bare] is a declared type [kind]: a word of the type, or an amount of money. */
    private fun declaredResultOf(raw: Any, bare: VType, kind: velle.ext.VelleType<*>): ExValue {
        if (kind is EnumType && raw is String) return ExText(raw)
        // An amount of money is held as a number: the type's own text for the amount is a number, and reading the number back gives the same amount.
        if (kindOf(bare) == Kind.NUM) {
            val number = runCatching { BigDecimal(kind.canonicalAny(raw)) }.getOrNull()
            val back = number?.let { (kind.readLiteral(it, null) as? LiteralRead.Ok)?.value }
            if (number != null && back != null && kind.equalAny(back, raw)) return ExNumber(number, false)
        }
        throw Cannot("a result of the type ${kind.name} cannot be read by the evaluator")
    }

    /**
     * A text test, worked out as the runtime works it out (`textOperator` in Velle's evaluator). The tests are exact and case-sensitive.
     * An absent operand makes the test false. `contains` on a `many` of values is membership, under the equality of the evaluator. `matches` reads
     * the right side as a Java regular expression that must match the whole text. `like` uses `%` for any run of characters, `_` for any one
     * character, and `\` to escape either of them or itself.
     */
    private fun textTest(op: String, call: Call, ctx: Ctx): ExBool {
        val left = value(call.args[0], ctx)
        val right = value(call.args[1], ctx)
        if (op == "contains" && left is ExMany) return ExBool(right != null && left.items.any { sameValue(it, right) })
        val subject = (left as? ExText)?.text
        val pattern = (right as? ExText)?.text
        if (subject == null || pattern == null) {
            if (left != null && right != null) throw Cannot("'$op' on something that is not a text: ${ConditionPrinter.value(call)}")
            return ExBool(false)
        }
        // A word of a declared type is not a text for the runtime, which refuses the test.
        if (call.args.any { (plainValue(it) as? Field)?.type?.let { type -> (if (type is VType.Optional) type.inner else type) is VType.Ext } == true })
            throw Cannot("'$op' on a value of a declared type: ${ConditionPrinter.value(call)}")
        return ExBool(when (op) {
            "contains" -> subject.contains(pattern)
            "starts with" -> subject.startsWith(pattern)
            "ends with" -> subject.endsWith(pattern)
            "matches" -> try { Regex(pattern).matches(subject) } catch (syntaxError: java.util.regex.PatternSyntaxException) { throw Cannot("the pattern \"$pattern\" is not a regular expression") }
            "like" -> likePattern(pattern).matches(subject)
            else -> throw Cannot("the text test $op is not handled")
        })
    }

    /** Whether two present values are equal for the membership test: numbers by value, and any other value by what it holds. */
    private fun sameValue(first: ExValue, second: ExValue): Boolean = when {
        first is ExNumber && second is ExNumber -> first.value.compareTo(second.value) == 0
        first is ExDate && second is ExDate -> first.days.compareTo(second.days) == 0
        first is ExDateTime && second is ExDateTime -> first.days.compareTo(second.days) == 0
        first is ExTime && second is ExTime -> first.days.compareTo(second.days) == 0
        first is ExDuration && second is ExDuration -> first.days.compareTo(second.days) == 0
        else -> first == second
    }

    /**
     * The pattern of `like` as a regular expression. This is a copy of `likePattern` in Velle's evaluator, which is private: `%` is any run
     * of characters (the empty run too), `_` is any one character, a backslash escapes the next character, and every other character is literal.
     */
    private fun likePattern(likeText: String): Regex {
        val regex = StringBuilder()
        var position = 0
        while (position < likeText.length) {
            val character = likeText[position]
            when {
                character == '\\' && position + 1 < likeText.length -> { regex.append(Regex.escape(likeText[position + 1].toString())); position++ }
                character == '%' -> regex.append(".*")
                character == '_' -> regex.append(".")
                else -> regex.append(Regex.escape(character.toString()))
            }
            position++
        }
        return Regex(regex.toString(), RegexOption.DOT_MATCHES_ALL)
    }

    // ── Collections ─────────────────────────────────────────────────────────

    private fun shapeMatches(recordShape: String, elementShape: String): Boolean {
        if (recordShape == elementShape) return true
        val model = conditions.model
        fun known(shapeName: String) = shapeName in model.shapes || shapeName in model.refinements
        if (!known(recordShape) || !known(elementShape)) return false
        return elementShape in model.basesOf(recordShape) || recordShape in model.basesOf(elementShape)
    }

    /** The ids of the records of the example that belong to [collection], when the collection is read from the place that [ctx] describes. */
    private fun members(collection: Collection, ctx: Ctx): List<Int> {
        val example = ctx.example
        val candidates: List<ExampleRecord> = when (val source = collection.source) {
            is AllOf -> example.records.filter { shapeMatches(it.shape, source.shape) }
            is Related -> relatedRecords(source, ctx) ?: return emptyList()
            is UnresolvedSource -> throw Cannot("a collection was not resolved: ${source.written} (${source.why})", UndecidedCause.UNREADABLE_PART)
        }
        val where = collection.where
        return candidates.filter { shapeMatches(it.shape, collection.elementShape) }.filter {
            where == null || cond(where, Ctx(example, ctx.subject, listOf(it.id) + ctx.env))
        }.map { it.id }
    }

    /** The records that a relationship leads to from its starting record, or null when the starting record is absent. */
    private fun relatedRecords(source: Related, ctx: Ctx): List<ExampleRecord>? {
        val example = ctx.example
        val from = value(source.from, ctx) ?: return null
        val fromId = (from as? ExRecordRef)?.id ?: throw Cannot("a collection is read from something that is not a record")
        val rel = source.relationship
        return when {
            rel.direction == Direction.BACKWARD && !rel.many ->
                example.records.filter { shapeMatches(it.shape, rel.declaredOn) && it.links[rel.field] == fromId }
            rel.direction == Direction.BACKWARD ->
                example.records.filter { shapeMatches(it.shape, rel.declaredOn) && fromId in it.many[rel.field].orEmpty() }
            else -> (example.record(fromId) ?: throw Cannot("record #$fromId is not in the example")).many[rel.field].orEmpty()
                .map { example.record(it) ?: throw Cannot("record #$it is not in the example") }
        }
    }

    /** One field of the elements of a collection: the [shape] of the elements and the field's [name]. */
    private data class ElementField(val shape: String, val name: String)

    /** How each element field asked for so far is read, written about `this`, kept under the field. */
    private class ElementFieldReadings {
        private val readingByField = HashMap<ElementField, Value>()

        /** How [field] is read, or the reading that [reading] gives, which is then kept for the field. */
        fun readingOf(field: ElementField, reading: () -> Value): Value = readingByField.getOrPut(field, reading)
    }

    private val elementFieldReadings = ElementFieldReadings()

    /** The field of an element, written about `this` with derived values replaced by their definitions. */
    private fun elementField(shape: String, name: String): Value = elementFieldReadings.readingOf(ElementField(shape, name)) {
        val info = runCatching { conditions.model.membersOf(shape)[name] }.getOrNull() ?: throw Cannot("the shape $shape has no field $name")
        val member = Field(RecordValue(Subject(shape)), info.owner, name, info.type, info.derived != null)
        (conditions.expanded(Compare(CompareOp.GE, member, Literal("integer", "0"))) as? Compare)?.left
            ?: throw Cannot("the field $name of $shape could not be read")
    }

    private fun sum(sum: Sum, ctx: Ctx): ExValue {
        val name = sum.field ?: throw Cannot("a sum has no field")
        val shape = sum.collection.elementShape
        val read = elementField(shape, name)
        var total = BigDecimal.ZERO
        var whole = true
        for (id in members(sum.collection, ctx)) {
            val fieldValue = value(read, Ctx(ctx.example, id, emptyList())) ?: continue
            val fieldNumber = number(fieldValue, "the $name of a $shape")!!
            total += fieldNumber.value
            whole = whole && fieldNumber.whole
        }
        return ExNumber(total, whole)
    }

    private companion object {
        val SECONDS_PER_DAY = BigDecimal(86400)
        /** The most that a duration in seconds may differ from a whole number of seconds and still be read as that number. */
        val DURATION_NOISE = BigDecimal("1e-15")
        const val MAX_DEPTH = 24
    }
}
