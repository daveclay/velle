package conditionsolver.tableau

import conditionsolver.conditions.Arithmetic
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
 * Velle's runtime and Velle's Z3 translation both cut the difference of two date-times, and the difference of two times of day, toward zero to
 * whole seconds (`Duration.between(r, l)` with the part of a second dropped). A date-time can hold a part of a second, so the cut difference is not
 * the exact difference `d = l - r`. The tableau reads `l - r` as one duration unknown `t` that holds whole seconds, and adds a background fact that
 * ties `t` to the exact difference, which the tableau writes with the operator [EXACT_MINUS]:
 * `(d >= 0 and t <= d < t + 1 second) or (d < 0 and t - 1 second < d <= t)`. The fact holds in every world, so the question adds the fact once, as
 * a part of its own, and never under a `not`, in the way that [UnitCalls] does. A difference with an absent side is absent, so a side that may be
 * absent adds the case "`d` is absent and `t` is absent".
 *
 * Each fact splits the branches in two (three with the absent case), so a question gets the fact for at most the first [LIMIT] distinct differences
 * that the question reads outside the `where` of a collection, as [ProductSigns] does for products. A later difference stays an unknown that holds
 * whole seconds and that is not exact. Such an unknown has no tie to the two moments, so a clash that the reasoning finds with the unknown is still
 * true (the unknown can be any whole number of seconds), and a branch never counts as possible because of the unknown.
 * The difference of two dates is whole days and needs no fact.
 */
internal object MomentDifferences {
    /** The most differences for which a question gets a fact. */
    const val LIMIT = 3

    /** The operator of the exact difference of two moments, with every fraction of a second kept. Only the facts of this object use the operator. */
    const val EXACT_MINUS = "exact -"

    /** The name that the fact carries as the rule of its entry. */
    const val RULE = "the whole seconds of a difference"

    /** The fact in words, for the explanation of a verdict that rests on the fact. */
    const val MEANING = "the difference of two moments is cut toward zero to whole seconds"

    /** Whether [v] is a difference of two date-times or of two times of day, which the runtime cuts to whole seconds. */
    fun isDifference(v: Value): Boolean {
        if (v !is Arithmetic || v.op != "-") return false
        val l = Linearizer().lin(v.left) ?: return false
        val r = Linearizer().lin(v.right) ?: return false
        return l.kind == r.kind && (l.kind == Kind.DATETIME || l.kind == Kind.TIME)
    }

    /** The first [LIMIT] distinct differences that [parts] read outside the `where` of a collection, each with its fact. */
    fun factsFor(parts: List<Condition>): List<Pair<Arithmetic, Condition>> {
        val found = LinkedHashSet<Arithmetic>()
        val finder = object : Rewriter() {
            override fun value(v: Value): Value {
                if (v is Arithmetic && depth == 0 && isDifference(v)) found.add(v)
                return super.value(v)
            }
        }
        parts.forEach { finder.condition(it) }
        return found.take(LIMIT).map { it to fact(it) }
    }

    private fun fact(t: Arithmetic): Condition {
        val d = Arithmetic(EXACT_MINUS, t.left, t.right)
        val second = Literal("duration", "1 seconds")
        val zero = Literal("duration", "0 days")
        val above: Value = Arithmetic("+", t, second)
        val below: Value = Arithmetic("-", t, second)
        fun cmp(op: CompareOp, l: Value, r: Value) = Compare(op, l, r)
        val whenPresent = or(
            listOf(
                and(listOf(cmp(CompareOp.GE, d, zero), cmp(CompareOp.LE, t, d), cmp(CompareOp.LT, d, above))),
                and(listOf(cmp(CompareOp.LT, d, zero), cmp(CompareOp.LT, below, d), cmp(CompareOp.LE, d, t))),
            ),
        )
        if (!mayBeAbsent(t)) return whenPresent
        return or(listOf(and(listOf(Not(Present(d)), Not(Present(t)))), whenPresent))
    }
}
