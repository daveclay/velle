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
        is AtLeast -> members(c.collection, ctx).size >= c.n
        is AtMost -> members(c.collection, ctx).size <= c.n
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
            is ExTime -> ExTime(timeValue(LocalTime.parse(text.text)))
            else -> ExDate(BigDecimal(java.time.LocalDate.parse(text.text).toEpochDay()))
        }
    } catch (e: java.time.format.DateTimeParseException) {
        throw Cannot("the text \"${text.text}\" cannot be read as a time or a date")
    }

    /** A time of day as a fraction of one day, with the nanoseconds kept. */
    private fun timeValue(t: LocalTime): BigDecimal = BigDecimal(t.toNanoOfDay()).divide(BigDecimal(NANOS_PER_DAY), MathContext.DECIMAL128)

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
        "time" -> ExTime(timeValue(timeOfDayOf(l.text) ?: throw Cannot("the text \"${l.text}\" cannot be read as a time of day")))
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
        if (l is ExNumber && r is ExNumber) return if (a.op == "*") product(a, l, r) else numeric(a.op, l, r)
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
                // The runtime cuts the difference of two moments toward zero to whole seconds (`Duration.between` and `ofJava`).
                l is ExDateTime && r is ExDateTime -> wholeSeconds(l.days - r.days)
                l is ExTime && r is ExTime -> wholeSeconds(l.days - r.days)
                l is ExDate && r is ExDuration -> ExDate(l.days - r.days)
                l is ExDateTime && r is ExDuration -> ExDateTime(l.days - r.days)
                l is ExDuration && r is ExDuration -> ExDuration(l.days - r.days)
                else -> throw Cannot("$l - $r cannot be subtracted")
            }
            // The exact difference of two moments, which only the background facts of the tableau use.
            MomentDifferences.EXACT_MINUS -> when {
                l is ExDateTime && r is ExDateTime -> ExDuration(l.days - r.days)
                l is ExTime && r is ExTime -> ExDuration(l.days - r.days)
                else -> throw Cannot("$l and $r have no exact difference")
            }
            "*" -> when {
                l is ExDuration && r is ExNumber -> ExDuration(l.days * r.value)
                l is ExNumber && r is ExDuration -> ExDuration(l.value * r.days)
                else -> throw Cannot("$l * $r cannot be multiplied")
            }
            // Velle's type checker has no duration divided by a number, and the runtime refuses the form ("'/' on non-number").
            "/" -> throw Cannot("$l / $r cannot be divided")
            else -> throw Cannot("$l ${a.op} $r is not handled")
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
    private fun product(a: Arithmetic, l: ExNumber, r: ExNumber): ExNumber {
        val exact = numeric("*", l, r)
        val left = moneyOf(a.left)
        val right = moneyOf(a.right)
        if ((left == true && right == false) || (left == false && right == true)) return ExNumber(roundToCent(exact.value), false)
        if ((left == null || right == null) && exact.value.stripTrailingZeros().scale() > 2) {
            throw Cannot("the product ${ConditionPrinter.value(a)} may be money, which rounds to the cent, and the evaluator cannot tell")
        }
        return exact
    }

    private fun numeric(op: String, l: ExNumber, r: ExNumber): ExNumber {
        val whole = l.whole && r.whole
        return when (op) {
            "+" -> ExNumber(l.value + r.value, whole)
            "-" -> ExNumber(l.value - r.value, whole)
            "*" -> ExNumber(l.value * r.value, whole)
            // As in the runtime (`a.divide(b, MathContext.DECIMAL64)`): a decimal with 16 significant digits, also for two whole numbers,
            // so 3 / 2 is 1.5. The runtime throws on a zero divisor, and the evaluation fails here in the same way. The quotient is not
            // marked whole, because a quotient of whole numbers is a whole number only for some values.
            "/" -> {
                if (r.value.signum() == 0) throw Cannot("a division by zero")
                ExNumber(l.value.divide(r.value, MathContext.DECIMAL64), false)
            }
            "%" -> {
                if (r.value.signum() == 0) throw Cannot("a remainder by zero")
                ExNumber(l.value.remainder(r.value), whole)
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
    private fun call(c: Call, ctx: Ctx): ExValue? {
        c.textOperator?.let { return textTest(it, c, ctx) }
        if (c.isEmptyTest) return when (val x = value(c.args[0], ctx)) {
            is ExMany -> ExBool(x.items.isEmpty())
            else -> throw Cannot("a test of emptiness on something that is not a collection of values: ${ConditionPrinter.value(c)}")
        }
        if (c.isBlankTest) return when (val x = value(c.args[0], ctx)) {
            null -> null
            is ExText -> ExBool(x.text.isBlank())
            else -> throw Cannot("a test of blankness on something that is not a text: ${ConditionPrinter.value(c)}")
        }
        if (c.isPattern) return pattern(c, ctx)
        if (c.isJoin) {
            // The runtime makes the text absent when any piece is absent, and otherwise puts the pieces together. Only text pieces are read.
            val out = StringBuilder()
            for (part in c.args) {
                when (val x = value(part, ctx)) {
                    null -> return null
                    is ExText -> out.append(x.text)
                    else -> throw Cannot("a piece that is not a text cannot be put into a text: ${ConditionPrinter.value(c)}")
                }
            }
            return ExText(out.toString())
        }
        val args = c.args.map { value(it, ctx) }
        if (args.any { it == null }) return null
        val given = args.map { it!! }
        val model = conditions.model
        val function = model.functionScope[c.name] ?: throw Cannot("the function ${c.name} is unknown")
        val written = ConditionPrinter.value(c)
        val resolverArgs = c.args.indices.map { FunctionResolver.Arg(argumentType(c.args[it], given[it]), isConstantValue(c.args[it])) }
        val ok = when (val r = model.functionResolver.resolve(function, written, resolverArgs) { ConditionPrinter.value(c.args[it]) }) {
            is FunctionResolver.Outcome.Ok -> r
            is FunctionResolver.Outcome.NoMatch -> throw Cannot(r.reasons.firstOrNull()?.message ?: "$written matches no signature")
        }
        val typed = given.indices.map { i -> typedArgument(c.args[i], given[i], ok.argTypes[i], written) }
        val raw = try {
            ok.signature.apply(FunctionContext.COMPILE_TIME, typed)
        } catch (e: Exception) {
            throw Cannot("the function ${c.name} could not be run without a running system (${e.message ?: e.javaClass.simpleName})")
        }
        val wholeAnswer = ok.signature.result is Returns.SameAs && given.all { it is ExNumber && it.whole }
        return resultOf(raw, ok.result, wholeAnswer)
    }

    /**
     * The pattern written with pieces: each run is pattern, and each text piece is its characters, quoted, as the runtime builds the pattern.
     * An absent piece makes the pattern absent, and a piece that is not a text, such as a field of the type `Regex`, is not read.
     */
    private fun pattern(c: Call, ctx: Ctx): ExValue? {
        val pattern = StringBuilder()
        for (part in c.args) {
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

    private fun isConstantValue(v: Value): Boolean = v is Literal && (v.kind == "integer" || v.kind == "decimal" || v.kind == "text")

    /** The type that the function resolver sees for an argument: the runtime reads every number as a decimal, and a word of a declared type as that type. */
    private fun argumentType(v: Value, given: ExValue): VType {
        val declared = when (val p = plainValue(v)) {
            is Field -> p.type
            is Call -> p.type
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
    private fun rawOf(v: ExValue): Any = when (v) {
        is ExNumber -> v.value
        is ExText -> v.text
        is ExBool -> v.value
        is ExDate -> LocalDate.ofEpochDay(wholeOf(v.days, "a date"))
        is ExDateTime -> {
            val seconds = v.days.multiply(SECONDS_PER_DAY)
            val whole = seconds.setScale(0, RoundingMode.FLOOR)
            Instant.ofEpochSecond(whole.toLong(), seconds.subtract(whole).movePointRight(9).setScale(0, RoundingMode.HALF_UP).toLong())
        }
        is ExTime -> LocalTime.ofNanoOfDay(v.days.multiply(SECONDS_PER_DAY).movePointRight(9).setScale(0, RoundingMode.HALF_UP).toLong())
        // A duration is held in days, and a part of a day such as 2 hours and a half is a division that the decimal arithmetic rounds in its last digits, so the seconds are rounded away from that noise.
        is ExDuration -> Duration.ofSeconds(wholeOf(v.days.multiply(SECONDS_PER_DAY).let { s -> s.setScale(0, RoundingMode.HALF_UP).takeIf { (s - it).abs() < DURATION_NOISE } ?: s }, "a duration in seconds"))
        is ExRecordRef, is ExMany -> throw Cannot("$v cannot be given to a function")
    }

    private fun wholeOf(n: BigDecimal, what: String): Long = try {
        n.setScale(0, RoundingMode.UNNECESSARY).longValueExact()
    } catch (e: ArithmeticException) {
        throw Cannot("$what has a fraction or is too large: ${n.stripTrailingZeros().toPlainString()}")
    }

    /** The result of a function body as a value. A body gives null for an absent result. */
    private fun resultOf(raw: Any?, type: VType, whole: Boolean): ExValue? {
        if (raw == null) return null
        val bare = if (type is VType.Optional) type.inner else type
        val registry = conditions.model.registry
        val kind = registry.typeFor(bare)
        if (kind != null && !(kind.namespace == "velle" && registry.builtins[kind.name] === kind)) {
            if (kind is EnumType && raw is String) return ExText(raw)
            // An amount of money is held as a number: the type's own text for the amount is a number, and reading the number back gives the same amount.
            if (kindOf(bare) == Kind.NUM) {
                val number = runCatching { BigDecimal(kind.canonicalAny(raw)) }.getOrNull()
                val back = number?.let { (kind.readLiteral(it, null) as? LiteralRead.Ok)?.value }
                if (number != null && back != null && kind.equalAny(back, raw)) return ExNumber(number, false)
            }
            throw Cannot("a result of the type ${kind.name} cannot be read by the evaluator")
        }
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

    /**
     * A text test, worked out as the runtime works it out (`textOperator` in Velle's evaluator). The tests are exact and case-sensitive.
     * An absent operand makes the test false. `contains` on a `many` of values is membership, under the equality of the evaluator. `matches` reads
     * the right side as a Java regular expression that must match the whole text. `like` uses `%` for any run of characters, `_` for any one
     * character, and `\` to escape either of them or itself.
     */
    private fun textTest(op: String, c: Call, ctx: Ctx): ExBool {
        val left = value(c.args[0], ctx)
        val right = value(c.args[1], ctx)
        if (op == "contains" && left is ExMany) return ExBool(right != null && left.items.any { sameValue(it, right) })
        val subject = (left as? ExText)?.text
        val pattern = (right as? ExText)?.text
        if (subject == null || pattern == null) {
            if (left != null && right != null) throw Cannot("'$op' on something that is not a text: ${ConditionPrinter.value(c)}")
            return ExBool(false)
        }
        // A word of a declared type is not a text for the runtime, which refuses the test.
        if (c.args.any { (plainValue(it) as? Field)?.type?.let { t -> (if (t is VType.Optional) t.inner else t) is VType.Ext } == true })
            throw Cannot("'$op' on a value of a declared type: ${ConditionPrinter.value(c)}")
        return ExBool(when (op) {
            "contains" -> subject.contains(pattern)
            "starts with" -> subject.startsWith(pattern)
            "ends with" -> subject.endsWith(pattern)
            "matches" -> try { Regex(pattern).matches(subject) } catch (e: java.util.regex.PatternSyntaxException) { throw Cannot("the pattern \"$pattern\" is not a regular expression") }
            "like" -> likePattern(pattern).matches(subject)
            else -> throw Cannot("the text test $op is not handled")
        })
    }

    /** Whether two present values are equal for the membership test: numbers by value, and any other value by what it holds. */
    private fun sameValue(a: ExValue, b: ExValue): Boolean = when {
        a is ExNumber && b is ExNumber -> a.value.compareTo(b.value) == 0
        a is ExDate && b is ExDate -> a.days.compareTo(b.days) == 0
        a is ExDateTime && b is ExDateTime -> a.days.compareTo(b.days) == 0
        a is ExTime && b is ExTime -> a.days.compareTo(b.days) == 0
        a is ExDuration && b is ExDuration -> a.days.compareTo(b.days) == 0
        else -> a == b
    }

    /**
     * The pattern of `like` as a regular expression. This is a copy of `likePattern` in Velle's evaluator, which is private: `%` is any run
     * of characters (the empty run too), `_` is any one character, a backslash escapes the next character, and every other character is literal.
     */
    private fun likePattern(p: String): Regex {
        val sb = StringBuilder()
        var i = 0
        while (i < p.length) {
            val ch = p[i]
            when {
                ch == '\\' && i + 1 < p.length -> { sb.append(Regex.escape(p[i + 1].toString())); i++ }
                ch == '%' -> sb.append(".*")
                ch == '_' -> sb.append(".")
                else -> sb.append(Regex.escape(ch.toString()))
            }
            i++
        }
        return Regex(sb.toString(), RegexOption.DOT_MATCHES_ALL)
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
        val SECONDS_PER_DAY = BigDecimal(86400)
        /** The most that a duration in seconds may differ from a whole number of seconds and still be read as that number. */
        val DURATION_NOISE = BigDecimal("1e-15")
        const val MAX_DEPTH = 24
    }
}
