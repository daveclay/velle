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

/** A product of two values that a condition reads, and the fact that ties the sign of the product to the signs of its factors. */
internal data class ProductSignFact(val product: Arithmetic, val fact: Condition)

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

    private fun isProduct(value: Value): Boolean {
        if (value !is Arithmetic || value.op != "*") return false
        val left = Linearizer().lin(value.left) ?: return false
        val right = Linearizer().lin(value.right) ?: return false
        return left.kind == Kind.NUM && right.kind == Kind.NUM && !left.isConstant && !right.isConstant
    }

    /** The first [LIMIT] distinct products that [parts] read outside the `where` of a collection, each with its sign fact. */
    fun factsFor(parts: List<Condition>): List<ProductSignFact> {
        val found = LinkedHashSet<Arithmetic>()
        val finder = object : Rewriter() {
            override fun value(value: Value): Value {
                if (value is Arithmetic && depth == 0 && isProduct(value)) found.add(value)
                return super.value(value)
            }
        }
        parts.forEach { finder.condition(it) }
        return found.take(LIMIT).map { product -> ProductSignFact(product, fact(product)) }
    }

    private fun fact(product: Arithmetic): Condition {
        val firstFactor = product.left
        val secondFactor = product.right
        val zero = Literal("integer", "0")
        fun cmp(op: CompareOp, left: Value, right: Value = zero) = Compare(op, left, right)
        val whenPresent = or(
            listOf(
                and(listOf(cmp(CompareOp.GT, firstFactor), cmp(CompareOp.GT, secondFactor), cmp(CompareOp.GT, product))),
                and(listOf(cmp(CompareOp.LT, firstFactor), cmp(CompareOp.LT, secondFactor), cmp(CompareOp.GT, product))),
                and(listOf(cmp(CompareOp.GT, firstFactor), cmp(CompareOp.LT, secondFactor), cmp(CompareOp.LT, product))),
                and(listOf(cmp(CompareOp.LT, firstFactor), cmp(CompareOp.GT, secondFactor), cmp(CompareOp.LT, product))),
                and(listOf(or(listOf(cmp(CompareOp.EQ, firstFactor), cmp(CompareOp.EQ, secondFactor))), cmp(CompareOp.EQ, product))),
            ),
        )
        if (!mayBeAbsent(firstFactor) && !mayBeAbsent(secondFactor)) return whenPresent
        val absentFactors = mutableListOf<Condition>()
        if (mayBeAbsent(firstFactor)) absentFactors += Not(Present(firstFactor))
        if (mayBeAbsent(secondFactor)) absentFactors += Not(Present(secondFactor))
        return or(listOf(and(listOf(or(absentFactors), Not(Present(product)))), whenPresent))
    }
}
