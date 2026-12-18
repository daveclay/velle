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
 * The tableau reads a product `a * b` of two numbers that are not constants as one unknown number `p`. Linear reasoning alone knows nothing about the
 * sign of `p`, so `quantity >= 0 and price >= 0 and quantity * price < 0` would stay open. This object adds a background fact for each distinct product,
 * which says how the sign of `p` follows from the signs of the two factors. The fact holds in every world, so the question adds the fact once, as a part of
 * its own, and never under a `not`, in the way that [UnitCalls] does. The five cases below split the values of the factors, so that exactly one case holds:
 *
 * - `a > 0 and b > 0 and p > 0`
 * - `a < 0 and b < 0 and p > 0`
 * - `a > 0 and b < 0 and p < 0`
 * - `a < 0 and b > 0 and p < 0`
 * - `(a == 0 or b == 0) and p == 0`
 *
 * The cases are a partition, so `q == 0` forces `q * q == 0`, which settles `quantity * quantity < 0`. A product is absent when a factor is absent, so
 * a factor that may be absent adds a sixth case, `not present(a) or not present(b)` with `not present(p)`, and an absent factor never gives a false clash.
 * The product stays an unknown that is not exact, so a verdict that rests on a product is never `Possible` because of the fact.
 *
 * Each fact multiplies the branches by up to five (six with the absent case), so a question gets the fact for at most the first [LIMIT] distinct
 * products that the question reads outside the `where` of a collection. Later products stay plain unknowns. Only products of numbers (integers,
 * decimals, and money) are read; a product with a constant is already linear, and a product of a duration is left alone.
 */
internal object ProductSigns {
    /** The most products for which a question gets a fact. */
    const val LIMIT = 3

    /** The name that the sign fact of a product carries as the rule of its entry. */
    const val RULE = "the sign of a product"

    /** The fact in words, for the explanation of a verdict that rests on the fact. */
    const val MEANING = "the sign of a product follows from the signs of its factors"

    private fun isProduct(v: Value): Boolean {
        if (v !is Arithmetic || v.op != "*") return false
        val l = Linearizer().lin(v.left) ?: return false
        val r = Linearizer().lin(v.right) ?: return false
        return l.kind == Kind.NUM && r.kind == Kind.NUM && !l.isConstant && !r.isConstant
    }

    /** The first [LIMIT] distinct products that [parts] read outside the `where` of a collection, each with its sign fact. */
    fun factsFor(parts: List<Condition>): List<Pair<Arithmetic, Condition>> {
        val found = LinkedHashSet<Arithmetic>()
        val finder = object : Rewriter() {
            override fun value(v: Value): Value {
                if (v is Arithmetic && depth == 0 && isProduct(v)) found.add(v)
                return super.value(v)
            }
        }
        parts.forEach { finder.condition(it) }
        return found.take(LIMIT).map { it to fact(it) }
    }

    private fun fact(p: Arithmetic): Condition {
        val a = p.left
        val b = p.right
        val zero = Literal("integer", "0")
        fun cmp(op: CompareOp, l: Value, r: Value = zero) = Compare(op, l, r)
        val whenPresent = or(
            listOf(
                and(listOf(cmp(CompareOp.GT, a), cmp(CompareOp.GT, b), cmp(CompareOp.GT, p))),
                and(listOf(cmp(CompareOp.LT, a), cmp(CompareOp.LT, b), cmp(CompareOp.GT, p))),
                and(listOf(cmp(CompareOp.GT, a), cmp(CompareOp.LT, b), cmp(CompareOp.LT, p))),
                and(listOf(cmp(CompareOp.LT, a), cmp(CompareOp.GT, b), cmp(CompareOp.LT, p))),
                and(listOf(or(listOf(cmp(CompareOp.EQ, a), cmp(CompareOp.EQ, b))), cmp(CompareOp.EQ, p))),
            ),
        )
        if (!mayBeAbsent(a) && !mayBeAbsent(b)) return whenPresent
        val absentFactors = mutableListOf<Condition>()
        if (mayBeAbsent(a)) absentFactors += Not(Present(a))
        if (mayBeAbsent(b)) absentFactors += Not(Present(b))
        return or(listOf(and(listOf(or(absentFactors), Not(Present(p)))), whenPresent))
    }
}
