package velle.translation

import org.sosy_lab.java_smt.api.BooleanFormula
import org.sosy_lab.java_smt.api.FormulaManager
import org.sosy_lab.java_smt.api.NumeralFormula.IntegerFormula
import org.sosy_lab.java_smt.api.NumeralFormula.RationalFormula
import java.math.BigDecimal

/** The arithmetic the translation's cases share, over the solver's rational numbers. */
internal class Arithmetic(formulas: FormulaManager) {
    val booleans = formulas.booleanFormulaManager
    val rationals = formulas.rationalFormulaManager
    val integers = formulas.integerFormulaManager

    val zero: RationalFormula = rationals.makeNumber(0)

    fun number(value: BigDecimal): RationalFormula = rationals.makeNumber(value)

    fun number(value: Long): RationalFormula = rationals.makeNumber(value)

    /** A whole number as a rational, so it can be added to one. */
    fun rational(whole: IntegerFormula): RationalFormula = rationals.add(whole, zero)

    /** The greatest whole number not above [value]. */
    fun floor(value: RationalFormula): RationalFormula = rational(rationals.floor(value))

    /** [value] with any part of a whole number dropped toward zero, as `Duration.truncatedTo` and Kotlin's `/` on `Long` do. */
    fun towardZero(value: RationalFormula): RationalFormula =
        booleans.ifThenElse(rationals.greaterOrEquals(value, zero), floor(value), rationals.negate(floor(rationals.negate(value))))

    fun isWhole(value: RationalFormula): BooleanFormula = rationals.equal(floor(value), value)

    /** [value] divided by a positive whole [unit], cut toward zero. */
    fun wholeUnits(value: RationalFormula, unit: Long): RationalFormula = towardZero(rationals.divide(value, number(unit)))

    /** -1, 0, or 1, by the sign of [value]. */
    fun sign(value: RationalFormula): RationalFormula = booleans.ifThenElse(
        rationals.greaterThan(value, zero), number(1),
        booleans.ifThenElse(rationals.lessThan(value, zero), number(-1), zero),
    )

    fun absolute(value: RationalFormula): RationalFormula =
        booleans.ifThenElse(rationals.lessThan(value, zero), rationals.negate(value), value)

    fun and(first: BooleanFormula, second: BooleanFormula): BooleanFormula = booleans.and(first, second)

    fun or(first: BooleanFormula, second: BooleanFormula): BooleanFormula = booleans.or(first, second)

    fun not(formula: BooleanFormula): BooleanFormula = booleans.not(formula)

    val yes: BooleanFormula get() = booleans.makeTrue()

    val no: BooleanFormula get() = booleans.makeFalse()
}
