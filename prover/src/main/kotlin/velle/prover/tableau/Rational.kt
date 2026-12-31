package velle.prover.tableau

import java.math.BigDecimal
import java.math.BigInteger

/**
 * An exact fraction of two whole numbers. The fraction is always stored in lowest terms with a positive
 * denominator, so two equal fractions are equal objects. The linear reasoning uses fractions in place of
 * floating-point numbers, because a rounding error could turn a real contradiction into a missed one, or the reverse.
 */
internal class Rational private constructor(val num: BigInteger, val den: BigInteger) : Comparable<Rational> {

    operator fun plus(other: Rational) = of(num * other.den + other.num * den, den * other.den)
    operator fun minus(other: Rational) = of(num * other.den - other.num * den, den * other.den)
    operator fun times(other: Rational) = of(num * other.num, den * other.den)
    operator fun div(other: Rational): Rational {
        require(other.num.signum() != 0) { "division by zero" }
        return of(num * other.den, den * other.num)
    }
    operator fun unaryMinus() = Rational(num.negate(), den)

    fun signum(): Int = num.signum()
    val isZero: Boolean get() = num.signum() == 0
    val isInteger: Boolean get() = den == BigInteger.ONE
    fun abs() = if (num.signum() < 0) -this else this

    /** The largest whole number that is not above this fraction. */
    fun floor(): BigInteger {
        val (quotient, remainder) = num.divideAndRemainder(den)
        return if (remainder.signum() < 0) quotient - BigInteger.ONE else quotient
    }

    /** The smallest whole number that is not below this fraction. */
    fun ceil(): BigInteger = if (isInteger) num else floor() + BigInteger.ONE

    override fun compareTo(other: Rational): Int = (num * other.den).compareTo(other.num * den)
    override fun equals(other: Any?) = other is Rational && num == other.num && den == other.den
    override fun hashCode() = num.hashCode() * 31 + den.hashCode()

    override fun toString(): String = if (isInteger) num.toString() else "$num/$den"

    /** Whether the fraction is a decimal that ends: the reduced denominator has no prime factor except 2 and 5. */
    val isTerminatingDecimal: Boolean
        get() {
            var rest = den
            for (prime in listOf(BigInteger.TWO, BigInteger.valueOf(5))) while (rest.mod(prime).signum() == 0) rest /= prime
            return rest == BigInteger.ONE
        }

    /** The fraction for display: a whole number, a decimal when the decimal is exact, and otherwise `num/den`. */
    fun toPlain(): String {
        if (isInteger) return num.toString()
        var rest = den
        for (prime in listOf(BigInteger.TWO, BigInteger.valueOf(5))) while (rest.mod(prime).signum() == 0) rest /= prime
        if (rest != BigInteger.ONE) return "$num/$den"
        return BigDecimal(num).divide(BigDecimal(den)).stripTrailingZeros().toPlainString()
    }

    companion object {
        val ZERO = Rational(BigInteger.ZERO, BigInteger.ONE)
        val ONE = Rational(BigInteger.ONE, BigInteger.ONE)

        fun of(numerator: BigInteger, denominator: BigInteger = BigInteger.ONE): Rational {
            require(denominator.signum() != 0) { "zero denominator" }
            if (numerator.signum() == 0) return ZERO
            val commonFactor = numerator.gcd(denominator)
            val sign = if (denominator.signum() < 0) BigInteger.ONE.negate() else BigInteger.ONE
            return Rational(numerator / commonFactor * sign, denominator / commonFactor * sign)
        }

        fun of(numerator: Long) = of(BigInteger.valueOf(numerator))

        fun of(numerator: Long, denominator: Long) = of(BigInteger.valueOf(numerator), BigInteger.valueOf(denominator))

        fun of(decimal: BigDecimal): Rational =
            if (decimal.scale() <= 0) of(decimal.toBigIntegerExact()) else of(decimal.unscaledValue(), BigInteger.TEN.pow(decimal.scale()))
    }
}
