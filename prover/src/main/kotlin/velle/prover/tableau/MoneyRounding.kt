package velle.prover.tableau

import velle.prover.conditions.Arithmetic
import velle.prover.conditions.Call
import velle.prover.conditions.Conditional
import velle.prover.conditions.Count
import velle.prover.conditions.DerivedValue
import velle.prover.conditions.Field
import velle.prover.conditions.Literal
import velle.prover.conditions.Now
import velle.prover.conditions.Sum
import velle.prover.conditions.Today
import velle.prover.conditions.Value
import velle.prover.conditions.moneyType
import java.math.BigDecimal
import java.math.RoundingMode

/**
 * Velle's `Money` holds whole cents. Money plus money and money minus money are exact, but money times a decimal, and a decimal times
 * money, round the result to the cent, half to even (`Money.times`). The reasoning and the evaluator read an amount of money as a plain
 * decimal, which is right for every operation except that product. This file tells them when a product is such a product.
 *
 * Whether [value] is an amount of money: true when the type of the value is money, false when the value is certainly something else, and
 * null when the value does not say. A number, a count, `now`, `today`, and a literal are never money. Arithmetic is money when a side is
 * money and the other side is a number, and is not money when both sides are not money.
 */
internal fun moneyOf(value: Value): Boolean? = when (value) {
    is Field -> moneyType(value.type)
    is DerivedValue -> moneyType(value.field.type)
    is Literal, is Count, Now, Today -> false
    is Sum -> value.money
    is Call -> value.type?.let { moneyType(it) }
    is Arithmetic -> {
        val leftIsMoney = moneyOf(value.left)
        val rightIsMoney = moneyOf(value.right)
        when {
            value.op == "/" || value.op == "%" -> if (leftIsMoney == false && rightIsMoney == false) false else null
            leftIsMoney == true || rightIsMoney == true -> true
            leftIsMoney == false && rightIsMoney == false -> false
            else -> null
        }
    }
    is Conditional -> {
        val thenIsMoney = moneyOf(value.then)
        val otherwiseIsMoney = moneyOf(value.otherwise)
        when {
            thenIsMoney == true || otherwiseIsMoney == true -> true
            thenIsMoney == false && otherwiseIsMoney == false -> false
            else -> null
        }
    }
    else -> null
}

/** Whether [value] might be money, which is the safe question for the reasoning: a side that is not known to be something else may be money. */
internal fun mayBeMoney(value: Value): Boolean = moneyOf(value) != false

/** An amount to the cent, rounded half to even, as `Money.times` does. */
internal fun roundToCent(amount: BigDecimal): BigDecimal = amount.setScale(2, RoundingMode.HALF_EVEN)
