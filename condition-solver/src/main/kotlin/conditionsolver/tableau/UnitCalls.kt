package conditionsolver.tableau

import conditionsolver.conditions.Arithmetic
import conditionsolver.conditions.Call
import conditionsolver.conditions.Compare
import conditionsolver.conditions.CompareOp
import conditionsolver.conditions.Condition
import conditionsolver.conditions.Literal
import conditionsolver.conditions.Not
import conditionsolver.conditions.Present
import conditionsolver.conditions.Rewriter
import conditionsolver.conditions.Value
import conditionsolver.conditions.and
import conditionsolver.conditions.mayBeAbsent
import conditionsolver.conditions.or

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
    private val UNITS = mapOf(
        "weeks" to "weeks", "days" to "days", "hours" to "hours", "minutes" to "minutes", "seconds" to "seconds",
        "weeksStarted" to "weeks", "daysStarted" to "days", "hoursStarted" to "hours", "minutesStarted" to "minutes",
    )

    /** The start of the rule name that the definition of a unit call carries as the rule of its entry. */
    const val RULE_PREFIX = "the meaning of "

    /** The definition of the unit function [name] in words, for the explanation of a verdict that rests on the definition. */
    fun meaning(name: String): String {
        val unit = UNITS.getValue(name).removeSuffix("s")
        return if (name.endsWith("Started")) "$name counts a part of a $unit as one more $unit, away from zero"
        else "$name counts only the whole ${unit}s in a duration and drops the part of a $unit that is left over"
    }

    /** Whether [call] is a call of one of the unit functions over one duration, which the tableau can read exactly. */
    fun isUnit(call: Call): Boolean {
        if (call.name !in UNITS || call.args.size != 1) return false
        if (kindOf(call.type ?: return false) != Kind.NUM) return false
        return Linearizer().lin(call.args.single())?.kind == Kind.DURATION
    }

    /** Each distinct unit call that [parts] read outside the `where` of a collection, with the fact that defines the call. */
    fun factsFor(parts: List<Condition>): List<Pair<Call, Condition>> {
        val found = LinkedHashSet<Call>()
        val finder = object : Rewriter() {
            override fun value(v: Value): Value {
                if (v is Call && depth == 0 && isUnit(v)) found.add(v)
                return super.value(v)
            }
        }
        parts.forEach { finder.condition(it) }
        return found.map { it to fact(it) }
    }

    private fun fact(call: Call): Condition {
        val d = call.args.single()
        val unit = Literal("duration", "1 ${UNITS.getValue(call.name)}")
        val zero = Literal("duration", "0 days")
        val w: Value = call
        val uw: Value = Arithmetic("*", w, unit)
        val above: Value = Arithmetic("+", uw, unit)
        val below: Value = Arithmetic("-", uw, unit)
        fun cmp(op: CompareOp, l: Value, r: Value) = Compare(op, l, r)
        val whenPresent = if (call.name.endsWith("Started")) {
            or(
                listOf(
                    and(listOf(cmp(CompareOp.GT, d, zero), cmp(CompareOp.LT, below, d), cmp(CompareOp.LE, d, uw))),
                    and(listOf(cmp(CompareOp.EQ, d, zero), cmp(CompareOp.EQ, w, Literal("integer", "0")))),
                    and(listOf(cmp(CompareOp.LT, d, zero), cmp(CompareOp.LE, uw, d), cmp(CompareOp.LT, d, above))),
                ),
            )
        } else {
            or(
                listOf(
                    and(listOf(cmp(CompareOp.GE, d, zero), cmp(CompareOp.LE, uw, d), cmp(CompareOp.LT, d, above))),
                    and(listOf(cmp(CompareOp.LT, d, zero), cmp(CompareOp.LT, below, d), cmp(CompareOp.LE, d, uw))),
                ),
            )
        }
        if (!mayBeAbsent(d)) return whenPresent
        return or(listOf(and(listOf(Not(Present(d)), Not(Present(w)))), whenPresent))
    }
}
