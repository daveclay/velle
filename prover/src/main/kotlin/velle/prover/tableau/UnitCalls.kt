package velle.prover.tableau

import velle.prover.conditions.Arithmetic
import velle.prover.conditions.Call
import velle.prover.conditions.Compare
import velle.prover.conditions.CompareOp
import velle.prover.conditions.Condition
import velle.prover.conditions.Literal
import velle.prover.conditions.Not
import velle.prover.conditions.Present
import velle.prover.conditions.Rewriter
import velle.prover.conditions.Value
import velle.prover.conditions.and
import velle.prover.conditions.mayBeAbsent
import velle.prover.conditions.or

/** A unit call that a condition reads, and the fact that defines the call. */
internal data class UnitCallFact(val call: Call, val fact: Condition)

/**
 * Velle's unit functions `weeks`, `days`, `hours`, `minutes`, `seconds`, and the `...Started` forms take a duration and give a whole number.
 * The whole-unit forms drop the part of a unit that is left over (`days(36 hours)` is 1 and `days(-36 hours)` is -1). A `...Started` form counts
 * a part of a unit as one more unit away from zero (`daysStarted(36 hours)` is 2, `daysStarted(-36 hours)` is -2, and `daysStarted(0 days)` is 0).
 * No spec can give a function the name of a builtin, so a call with one of these names is always the builtin.
 *
 * The tableau reads such a call as a whole-number unknown `w`, and adds one background fact for each distinct call that a question reads outside
 * the `where` of a collection. The fact holds in every world, so the question adds it once, as a part of its own, and never under a `not`. With `d` the
 * duration in days and U the length of the unit in days, the fact for a whole-unit form says that `w` is the whole number of units in `d`:
 * `(d >= 0 and U*w <= d < U*w + U) or (d < 0 and U*w - U < d <= U*w)`. The fact for a started form says that `w` counts a begun unit:
 * `(d > 0 and U*w - U < d <= U*w) or (d == 0 and w == 0) or (d < 0 and U*w <= d < U*w + U)`. A call whose duration may be absent is absent when
 * the duration is absent, so the fact then says that both are absent.
 */
internal object UnitCalls {
    /** One unit function: the [function]'s name, and the [unit] that the function counts, as a duration literal names the unit. */
    private data class UnitFunction(val function: String, val unit: String)

    private val UNIT_FUNCTIONS = listOf(
        UnitFunction("weeks", "weeks"), UnitFunction("days", "days"), UnitFunction("hours", "hours"), UnitFunction("minutes", "minutes"),
        UnitFunction("seconds", "seconds"), UnitFunction("weeksStarted", "weeks"), UnitFunction("daysStarted", "days"),
        UnitFunction("hoursStarted", "hours"), UnitFunction("minutesStarted", "minutes"),
    )

    /** The unit that the unit function [name] counts, or null when [name] is not a unit function. */
    private fun unitCountedBy(name: String): String? = UNIT_FUNCTIONS.firstOrNull { unitFunction -> unitFunction.function == name }?.unit

    /** The start of the rule name that the definition of a unit call carries as the rule of its entry. */
    const val RULE_PREFIX = "the meaning of "

    /** The definition of the unit function [name] in words, for the explanation of a verdict that rests on the definition. */
    fun meaning(name: String): String {
        val unit = unitCountedBy(name)!!.removeSuffix("s")
        return if (name.endsWith("Started")) "$name counts a part of a $unit as one more $unit, away from zero"
        else "$name counts only the whole ${unit}s in a duration and drops the part of a $unit that is left over"
    }

    /** Whether [call] is a call of one of the unit functions over one duration, which the tableau can read exactly. */
    fun isUnit(call: Call): Boolean {
        if (unitCountedBy(call.name) == null || call.args.size != 1) return false
        if (kindOf(call.type ?: return false) != Kind.NUM) return false
        return Linearizer().lin(call.args.single())?.kind == Kind.DURATION
    }

    /** Each distinct unit call that [parts] read outside the `where` of a collection, with the fact that defines the call. */
    fun factsFor(parts: List<Condition>): List<UnitCallFact> {
        val found = LinkedHashSet<Call>()
        val finder = object : Rewriter() {
            override fun value(value: Value): Value {
                if (value is Call && depth == 0 && isUnit(value)) found.add(value)
                return super.value(value)
            }
        }
        parts.forEach { finder.condition(it) }
        return found.map { call -> UnitCallFact(call, fact(call)) }
    }

    private fun fact(call: Call): Condition {
        val duration = call.args.single()
        val unit = Literal("duration", "1 ${unitCountedBy(call.name)!!}")
        val zero = Literal("duration", "0 days")
        val units: Value = call
        val unitsAsDuration: Value = Arithmetic("*", units, unit)
        val above: Value = Arithmetic("+", unitsAsDuration, unit)
        val below: Value = Arithmetic("-", unitsAsDuration, unit)
        fun cmp(op: CompareOp, left: Value, right: Value) = Compare(op, left, right)
        val whenPresent = if (call.name.endsWith("Started")) {
            or(
                listOf(
                    and(listOf(cmp(CompareOp.GT, duration, zero), cmp(CompareOp.LT, below, duration), cmp(CompareOp.LE, duration, unitsAsDuration))),
                    and(listOf(cmp(CompareOp.EQ, duration, zero), cmp(CompareOp.EQ, units, Literal("integer", "0")))),
                    and(listOf(cmp(CompareOp.LT, duration, zero), cmp(CompareOp.LE, unitsAsDuration, duration), cmp(CompareOp.LT, duration, above))),
                ),
            )
        } else {
            or(
                listOf(
                    and(listOf(cmp(CompareOp.GE, duration, zero), cmp(CompareOp.LE, unitsAsDuration, duration), cmp(CompareOp.LT, duration, above))),
                    and(listOf(cmp(CompareOp.LT, duration, zero), cmp(CompareOp.LT, below, duration), cmp(CompareOp.LE, duration, unitsAsDuration))),
                ),
            )
        }
        if (!mayBeAbsent(duration)) return whenPresent
        return or(listOf(and(listOf(Not(Present(duration)), Not(Present(units)))), whenPresent))
    }
}
