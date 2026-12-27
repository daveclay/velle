package conditionsolver.tableau

import java.math.BigDecimal
import java.math.BigInteger

/**
 * An exact fraction of two whole numbers. The fraction is always stored in lowest terms with a positive
 * denominator, so two equal fractions are equal objects. The linear reasoning uses fractions in place of
 * floating-point numbers, because a rounding error could turn a real contradiction into a missed one, or the reverse.
 */
internal class Rational private constructor(val num: BigInteger, val den: BigInteger) : Comparable<Rational> {

    operator fun plus(o: Rational) = of(num * o.den + o.num * den, den * o.den)
    operator fun minus(o: Rational) = of(num * o.den - o.num * den, den * o.den)
    operator fun times(o: Rational) = of(num * o.num, den * o.den)
    operator fun div(o: Rational): Rational {
        require(o.num.signum() != 0) { "division by zero" }
        return of(num * o.den, den * o.num)
    }
    operator fun unaryMinus() = Rational(num.negate(), den)

    fun signum(): Int = num.signum()
    val isZero: Boolean get() = num.signum() == 0
    val isInteger: Boolean get() = den == BigInteger.ONE
    fun abs() = if (num.signum() < 0) -this else this

    /** The largest whole number that is not above this fraction. */
    fun floor(): BigInteger {
        val (q, r) = num.divideAndRemainder(den)
        return if (r.signum() < 0) q - BigInteger.ONE else q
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
            for (p in listOf(BigInteger.TWO, BigInteger.valueOf(5))) while (rest.mod(p).signum() == 0) rest /= p
            return rest == BigInteger.ONE
        }

    /** The fraction for display: a whole number, a decimal when the decimal is exact, and otherwise `num/den`. */
    fun toPlain(): String {
        if (isInteger) return num.toString()
        var rest = den
        for (p in listOf(BigInteger.TWO, BigInteger.valueOf(5))) while (rest.mod(p).signum() == 0) rest /= p
        if (rest != BigInteger.ONE) return "$num/$den"
        return BigDecimal(num).divide(BigDecimal(den)).stripTrailingZeros().toPlainString()
    }

    companion object {
        val ZERO = Rational(BigInteger.ZERO, BigInteger.ONE)
        val ONE = Rational(BigInteger.ONE, BigInteger.ONE)

        fun of(n: BigInteger, d: BigInteger = BigInteger.ONE): Rational {
            require(d.signum() != 0) { "zero denominator" }
            if (n.signum() == 0) return ZERO
            val g = n.gcd(d)
            val sign = if (d.signum() < 0) BigInteger.ONE.negate() else BigInteger.ONE
            return Rational(n / g * sign, d / g * sign)
        }

        fun of(n: Long) = of(BigInteger.valueOf(n))

        fun of(n: Long, d: Long) = of(BigInteger.valueOf(n), BigInteger.valueOf(d))

        fun of(d: BigDecimal): Rational =
            if (d.scale() <= 0) of(d.toBigIntegerExact()) else of(d.unscaledValue(), BigInteger.TEN.pow(d.scale()))
    }
}
