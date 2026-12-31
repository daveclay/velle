package velle.prover.tableau

import velle.prover.conditions.Arithmetic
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

/** A difference of two moments that a condition reads, and the fact that ties the truncated difference to the exact one. */
internal data class MomentDifferenceFact(val difference: Arithmetic, val fact: Condition)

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

    /** Whether [value] is a difference of two date-times or of two times of day, which the runtime cuts to whole seconds. */
    fun isDifference(value: Value): Boolean {
        if (value !is Arithmetic || value.op != "-") return false
        val left = Linearizer().lin(value.left) ?: return false
        val right = Linearizer().lin(value.right) ?: return false
        return left.kind == right.kind && (left.kind == Kind.DATETIME || left.kind == Kind.TIME)
    }

    /** The first [LIMIT] distinct differences that [parts] read outside the `where` of a collection, each with its fact. */
    fun factsFor(parts: List<Condition>): List<MomentDifferenceFact> {
        val found = LinkedHashSet<Arithmetic>()
        val finder = object : Rewriter() {
            override fun value(value: Value): Value {
                if (value is Arithmetic && depth == 0 && isDifference(value)) found.add(value)
                return super.value(value)
            }
        }
        parts.forEach { finder.condition(it) }
        return found.take(LIMIT).map { difference -> MomentDifferenceFact(difference, fact(difference)) }
    }

    private fun fact(truncated: Arithmetic): Condition {
        val exact = Arithmetic(EXACT_MINUS, truncated.left, truncated.right)
        val second = Literal("duration", "1 seconds")
        val zero = Literal("duration", "0 days")
        val above: Value = Arithmetic("+", truncated, second)
        val below: Value = Arithmetic("-", truncated, second)
        fun cmp(op: CompareOp, left: Value, right: Value) = Compare(op, left, right)
        val whenPresent = or(
            listOf(
                and(listOf(cmp(CompareOp.GE, exact, zero), cmp(CompareOp.LE, truncated, exact), cmp(CompareOp.LT, exact, above))),
                and(listOf(cmp(CompareOp.LT, exact, zero), cmp(CompareOp.LT, below, exact), cmp(CompareOp.LE, exact, truncated))),
            ),
        )
        if (!mayBeAbsent(truncated)) return whenPresent
        return or(listOf(and(listOf(Not(Present(exact)), Not(Present(truncated)))), whenPresent))
    }
}
