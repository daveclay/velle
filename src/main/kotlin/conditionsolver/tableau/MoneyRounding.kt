package conditionsolver.tableau

import conditionsolver.conditions.Arithmetic
import conditionsolver.conditions.Call
import conditionsolver.conditions.Conditional
import conditionsolver.conditions.Count
import conditionsolver.conditions.DerivedValue
import conditionsolver.conditions.Field
import conditionsolver.conditions.Literal
import conditionsolver.conditions.Now
import conditionsolver.conditions.Sum
import conditionsolver.conditions.Today
import conditionsolver.conditions.Value
import conditionsolver.conditions.moneyType
import java.math.BigDecimal
import java.math.RoundingMode

/**
 * Velle's `Money` holds whole cents. Money plus money and money minus money are exact, but money times a decimal, and a decimal times
 * money, round the result to the cent, half to even (`Money.times`). The reasoning and the evaluator read an amount of money as a plain
 * decimal, which is right for every operation except that product. This file tells them when a product is such a product.
 *
 * Whether [v] is an amount of money: true when the type of the value is money, false when the value is certainly something else, and
 * null when the value does not say. A number, a count, `now`, `today`, and a literal are never money. Arithmetic is money when a side is
 * money and the other side is a number, and is not money when both sides are not money.
 */
internal fun moneyOf(v: Value): Boolean? = when (v) {
    is Field -> moneyType(v.type)
    is DerivedValue -> moneyType(v.field.type)
    is Literal, is Count, Now, Today -> false
    is Sum -> v.money
    is Call -> v.type?.let { moneyType(it) }
    is Arithmetic -> {
        val l = moneyOf(v.left)
        val r = moneyOf(v.right)
        when {
            v.op == "/" || v.op == "%" -> if (l == false && r == false) false else null
            l == true || r == true -> true
            l == false && r == false -> false
            else -> null
        }
    }
    is Conditional -> {
        val t = moneyOf(v.then)
        val o = moneyOf(v.otherwise)
        when {
            t == true || o == true -> true
            t == false && o == false -> false
            else -> null
        }
    }
    else -> null
}

/** Whether [v] might be money, which is the safe question for the reasoning: a side that is not known to be something else may be money. */
internal fun mayBeMoney(v: Value): Boolean = moneyOf(v) != false

/** An amount to the cent, rounded half to even, as `Money.times` does. */
internal fun roundToCent(n: BigDecimal): BigDecimal = n.setScale(2, RoundingMode.HALF_EVEN)
