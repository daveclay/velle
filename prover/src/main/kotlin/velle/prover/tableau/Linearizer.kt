package velle.prover.tableau

import velle.prover.conditions.Arithmetic
import velle.prover.conditions.Call
import velle.prover.conditions.Count
import velle.prover.conditions.DerivedValue
import velle.prover.conditions.Field
import velle.prover.conditions.Literal
import velle.prover.conditions.Now
import velle.prover.conditions.RecordValue
import velle.prover.conditions.Sum
import velle.prover.conditions.Today
import velle.prover.conditions.timeOfDayOf
import velle.prover.conditions.Value
import java.math.BigDecimal
import velle.VType

/** The family of values that a comparison puts in order. Values of different kinds are never mixed. */
internal enum class Kind { NUM, DATE, DATETIME, TIME, DURATION }

internal fun kindOf(type: VType): Kind? = when (val inner = if (type is VType.Optional) type.inner else type) {
    is VType.Num -> Kind.NUM
    // An amount of money is ordered and summable, and a number constant is a valid amount, so the amount is read as a decimal number.
    is VType.Ext -> if (inner.qualifiedName.substringAfterLast('.') == "Money") Kind.NUM else null
    VType.DateT -> Kind.DATE
    VType.DateTimeT -> Kind.DATETIME
    VType.TimeT -> Kind.TIME
    VType.DurationT -> Kind.DURATION
    else -> null
}

private fun isIntegerType(type: VType): Boolean {
    val inner = if (type is VType.Optional) type.inner else type
    return inner is VType.Num && (inner.name == "integer" || inner.name == "long")
}

/**
 * A value that the linear reasoning treats as one unknown: a stored field, a count, a sum, `now`, `today`, or a value
 * whose inside the reasoning cannot read, such as a product of two fields. [whole] says that the value is certainly a
 * whole number. [exact] says that the tableau knows everything that matters about the unknown, which is true for a stored
 * field and for `now` and `today`. A count, a sum, a product, and a derived value that could not be expanded depend on
 * other facts that the tableau does not follow, so they are not exact.
 */
internal class Atom(val value: Value, val kind: Kind, val whole: Boolean, val exact: Boolean, val wholeSeconds: Boolean = false) {
    /**
     * The smallest amount that the unknown's value moves by, in the unit that the reasoning counts in: 1 for a whole number, one second
     * (in days) for a duration that holds whole seconds, and null for an unknown with no such amount.
     */
    val step: Rational? get() = when {
        whole -> Rational.ONE
        wholeSeconds -> SECOND
        else -> null
    }
}

/** The nanoseconds in one day. */
internal const val NANOS_PER_DAY = 86_400_000_000_000L

/** One second, in days. */
internal val SECOND = Rational.of(1, 86400)

/** The coefficient of each unknown of a [Lin], in the order that the unknowns first appeared. No coefficient is zero. */
private class Coefficients private constructor(private val coefficientByAtom: LinkedHashMap<Atom, Rational>) {
    /** The terms, in the order that their unknowns first appeared. */
    val terms: List<LinearTerm> get() = coefficientByAtom.map { (atom, coefficient) -> LinearTerm(atom, coefficient) }

    /** The unknowns that have a coefficient. */
    val atoms: Set<Atom> get() = coefficientByAtom.keys

    fun isEmpty(): Boolean = coefficientByAtom.isEmpty()

    /** Whether every term meets [test], given its unknown and its coefficient. */
    fun all(test: (Atom, Rational) -> Boolean): Boolean = coefficientByAtom.all { (atom, coefficient) -> test(atom, coefficient) }

    /** These coefficients with [sign] times each coefficient of [other] added, leaving out an unknown whose coefficient becomes zero. */
    fun plus(other: Coefficients, sign: Rational): Coefficients {
        val combinedTerms = LinkedHashMap(coefficientByAtom)
        for ((atom, coefficient) in other.coefficientByAtom) {
            val sum = (combinedTerms[atom] ?: Rational.ZERO) + coefficient * sign
            if (sum.isZero) combinedTerms.remove(atom) else combinedTerms[atom] = sum
        }
        return Coefficients(combinedTerms)
    }

    /** Each coefficient times [factor], which is not zero. */
    fun scaled(factor: Rational): Coefficients =
        Coefficients(coefficientByAtom.entries.associateTo(LinkedHashMap()) { (atom, coefficient) -> atom to coefficient * factor })

    companion object {
        /** No unknown. */
        val NONE = Coefficients(LinkedHashMap())

        /** The one unknown [atom], with [coefficient]. */
        fun of(atom: Atom, coefficient: Rational): Coefficients = Coefficients(linkedMapOf(atom to coefficient))
    }
}

/**
 * A value written as `const + sum(coefficient * unknown)`. Dates and date-times are counted in days, and durations are counted in days too,
 * so that `issued + 30 days` is the unknown `issued` plus the constant 30.
 */
internal class Lin private constructor(val kind: Kind, val const: Rational, private val coefficients: Coefficients) {
    /** The terms of the expression, in the order that their unknowns first appeared. */
    val terms: List<LinearTerm> get() = coefficients.terms

    val isConstant: Boolean get() = coefficients.isEmpty()

    operator fun plus(other: Lin) = combine(other, Rational.ONE)
    operator fun minus(other: Lin) = combine(other, -Rational.ONE)

    private fun combine(other: Lin, sign: Rational): Lin =
        Lin(kind, const + other.const * sign, coefficients.plus(other.coefficients, sign))

    operator fun unaryMinus() = scaled(-Rational.ONE)

    fun withKind(newKind: Kind) = Lin(newKind, const, coefficients)

    fun scaled(factor: Rational): Lin =
        if (factor.isZero) Lin.constant(kind, Rational.ZERO) else Lin(kind, const * factor, coefficients.scaled(factor))

    /** Whether the whole expression is certainly a whole number. */
    val isWhole: Boolean get() = const.isInteger && coefficients.all { atom, coefficient -> atom.whole && coefficient.isInteger }

    /** Whether the whole expression is certainly a whole number of seconds, for an expression that counts a duration in days. */
    val isWholeSeconds: Boolean get() = (const / SECOND).isInteger && coefficients.all { atom, coefficient -> atom.wholeSeconds && coefficient.isInteger }

    val atoms: Set<Atom> get() = coefficients.atoms

    companion object {
        /** The constant [amount] of [kind], with no unknown. */
        fun constant(kind: Kind, amount: Rational): Lin = Lin(kind, amount, Coefficients.NONE)

        /** [coefficient] times the unknown [atom], plus [amount]. */
        fun ofAtom(kind: Kind, atom: Atom, coefficient: Rational = Rational.ONE, amount: Rational = Rational.ZERO): Lin = Lin(kind, amount, Coefficients.of(atom, coefficient))
    }
}

/** One term of a linear expression: [coefficient] times the unknown [atom]. */
internal data class LinearTerm(val atom: Atom, val coefficient: Rational)

/** The unknown that each value read so far became, so that the same value always becomes the same [Atom]. */
private class AtomOfValue {
    private val atomByValue = HashMap<Value, Atom>()

    /** The unknown that [value] became, or the one [making] gives, which is then kept for the value. */
    fun atomFor(value: Value, making: () -> Atom): Atom = atomByValue.getOrPut(value, making)
}

/** Turns a [Value] into a [Lin]. The same unknown always becomes the same [Atom], because atoms are looked up by value. */
internal class Linearizer(
    /** The unit calls and the differences of two moments that the branch holds the defining fact of. See [UnitCalls] and [MomentDifferences]. */
    private val unitFacts: Set<Value> = emptySet(),
) {
    private val atoms = AtomOfValue()

    private fun atom(value: Value, kind: Kind, whole: Boolean, exact: Boolean, wholeSeconds: Boolean = false): Lin {
        val atom = atoms.atomFor(value) { Atom(value, kind, whole, exact, wholeSeconds) }
        return Lin.ofAtom(kind, atom)
    }

    private fun constant(kind: Kind, amount: Rational) = Lin.constant(kind, amount)

    /** Reads [value], or returns null when the value is not one that the reasoning can order. */
    fun lin(value: Value): Lin? = when (value) {
        is Literal -> literal(value)
        is Field -> kindOf(value.type)?.let { kind ->
            atom(value, kind, isIntegerType(value.type) || kind == Kind.DATE, isStoredScalar(value), wholeSeconds = kind == Kind.DURATION && !value.derived)
        }
        is DerivedValue -> derived(value)
        is Count -> atom(value, Kind.NUM, whole = true, exact = false)
        is Sum -> atom(value, Kind.NUM, whole = false, exact = false)
        Now -> atom(value, Kind.DATETIME, whole = false, exact = true)
        Today -> atom(value, Kind.DATE, whole = true, exact = true)
        is Arithmetic -> arithmetic(value)
        is Call -> call(value)
        else -> null
    }

    /**
     * A call of a function is one unknown, because a function is a pure function of its arguments: two calls with equal arguments are
     * one atom. The reasoning does not know what the function does, so the atom is not exact. The atom is a whole number only when the
     * result is an integer type and every number that the call takes is a whole number as well, because a function such as `max` has
     * the type of its first argument and may still give the value of another argument. A call with no type stays unread.
     * A unit function such as `weeks` always gives a whole number, and the call is exact when the branch holds the fact that defines the call.
     * A call that gives a duration holds whole seconds when every duration that the call takes holds whole seconds.
     */
    private fun call(call: Call): Lin? {
        val type = call.type ?: return null
        val kind = kindOf(type) ?: return null
        val wholeArguments = call.args.all { argument -> lin(argument)?.takeIf { it.kind == Kind.NUM }?.isWhole ?: true }
        val wholeSecondArguments = call.args.all { argument -> lin(argument)?.takeIf { it.kind == Kind.DURATION }?.isWholeSeconds ?: true }
        val unit = UnitCalls.isUnit(call)
        return atom(
            call, kind, whole = unit || kind == Kind.DATE || (isIntegerType(type) && wholeArguments), exact = unit && call in unitFacts,
            wholeSeconds = kind == Kind.DURATION && wholeSecondArguments,
        )
    }

    private fun literal(literal: Literal): Lin? = when (literal.kind) {
        "integer", "decimal" -> runCatching { Rational.of(BigDecimal(literal.text)) }.getOrNull()?.let { constant(Kind.NUM, it) }
        "duration" -> {
            val (amount, unit) = literal.text.split(" ")
            // Every duration is counted in days, so that a unit shorter than a day is a fraction.
            val days = when (unit) {
                "seconds" -> Rational.of(1, 86400)
                "minutes" -> Rational.of(1, 1440)
                "hours" -> Rational.of(1, 24)
                "days" -> Rational.ONE
                "weeks" -> Rational.of(7)
                else -> null
            }
            days?.let { constant(Kind.DURATION, Rational.of(amount.toLong()) * it) }
        }
        // A time of day is counted in days, as a fraction of one day: 09:00 is 3/8. The reading is exact down to the nanosecond.
        "time" -> timeOfDayOf(literal.text)?.let { constant(Kind.TIME, Rational.of(it.toNanoOfDay(), NANOS_PER_DAY)) }
        else -> null
    }

    /** A derived value is replaced by its definition. When the definition cannot be read, the derived value stays one unknown. */
    private fun derived(derived: DerivedValue): Lin? {
        val kind = kindOf(derived.field.type)
        val definition = lin(derived.definition)
        if (definition != null && (kind == null || kind == definition.kind)) return definition
        return kind?.let { atom(derived, it, isIntegerType(derived.field.type), exact = false) }
    }

    private fun arithmetic(arithmetic: Arithmetic): Lin? {
        val left = lin(arithmetic.left) ?: return null
        val right = lin(arithmetic.right) ?: return null
        return when (arithmetic.op) {
            // The exact difference of two moments, which only the facts of [MomentDifferences] write.
            MomentDifferences.EXACT_MINUS -> if (left.kind == right.kind && (left.kind == Kind.DATETIME || left.kind == Kind.TIME)) (left - right).withKind(Kind.DURATION) else null
            "+" -> when {
                left.kind == right.kind && (left.kind == Kind.NUM || left.kind == Kind.DURATION) -> left + right
                right.kind == Kind.DURATION && (left.kind == Kind.DATE || left.kind == Kind.DATETIME) -> left + right
                left.kind == Kind.DURATION && (right.kind == Kind.DATE || right.kind == Kind.DATETIME) -> (left + right).withKind(right.kind)
                else -> null
            }
            "-" -> when {
                left.kind == right.kind && (left.kind == Kind.NUM || left.kind == Kind.DURATION) -> left - right
                left.kind == right.kind && left.kind == Kind.DATE -> (left - right).withKind(Kind.DURATION)
                // The runtime cuts the difference of two moments toward zero to whole seconds, so the difference is one unknown that holds whole
                // seconds. The unknown is exact when the branch holds the fact of [MomentDifferences] that ties the unknown to the exact difference.
                MomentDifferences.isDifference(arithmetic) -> atom(arithmetic, Kind.DURATION, whole = false, exact = arithmetic in unitFacts, wholeSeconds = true)
                right.kind == Kind.DURATION && (left.kind == Kind.DATE || left.kind == Kind.DATETIME) -> left - right
                else -> null
            }
            "*" -> when {
                // Money times a decimal is rounded to the cent at run time, so the product is exact only when the constant is a whole number
                // (cents times a whole number is whole cents). Money times any other constant, and a side that may be money, is one unknown that
                // is not exact. A side that is certainly not money (a decimal field, a count) is read as before.
                left.isConstant && left.kind == Kind.NUM && !left.const.isInteger && right.kind == Kind.NUM && mayBeMoney(arithmetic.right) ||
                    right.isConstant && right.kind == Kind.NUM && !right.const.isInteger && left.kind == Kind.NUM && mayBeMoney(arithmetic.left) ->
                    atom(arithmetic, Kind.NUM, whole = false, exact = false)
                left.isConstant && left.kind == Kind.NUM && right.kind != Kind.DATE && right.kind != Kind.DATETIME && right.kind != Kind.TIME -> right.scaled(left.const)
                right.isConstant && right.kind == Kind.NUM && left.kind != Kind.DATE && left.kind != Kind.DATETIME && left.kind != Kind.TIME -> left.scaled(right.const)
                // A number times a duration written in the condition is that many durations, as in the facts of UnitCalls.
                left.kind == Kind.NUM && right.isConstant && right.kind == Kind.DURATION -> left.scaled(right.const).withKind(Kind.DURATION)
                right.kind == Kind.NUM && left.isConstant && left.kind == Kind.DURATION -> right.scaled(left.const).withKind(Kind.DURATION)
                left.kind == Kind.NUM && right.kind == Kind.NUM -> atom(arithmetic, Kind.NUM, whole = left.isWhole && right.isWhole, exact = false)
                else -> null
            }
            // The runtime divides as a decimal that is rounded to 16 significant digits (`a.divide(b, MathContext.DECIMAL64)`), for whole
            // numbers as well, so `3 / 2` is 1.5. A division by a constant c is read exactly as a product with 1/c only when 1/c is a
            // decimal that ends (c is 2, 4, 5, 0.5, 8, ...): then the quotient needs no more digits than the 16 that the runtime keeps,
            // unless the left side has more than about 15 significant digits. Addition and multiplication are exact in the runtime, so
            // this is the only reading that the rounding can reach, and no reading assumes a bound on the size of a value; a left side
            // with 16 or more significant digits is outside what the reading claims. Any other constant (3, 7, 0.3, ...) gives a
            // quotient that the runtime rounds, so the quotient is an unknown that is not exact and not a whole number.
            "/" -> when {
                right.isConstant && right.kind == Kind.NUM && !right.const.isZero && right.const.let { Rational.ONE / it }.isTerminatingDecimal &&
                    left.kind != Kind.DATE && left.kind != Kind.DATETIME && left.kind != Kind.TIME ->
                    left.scaled(Rational.ONE / right.const)
                left.kind == Kind.NUM && right.kind == Kind.NUM -> atom(arithmetic, Kind.NUM, whole = false, exact = false)
                else -> null
            }
            "%" -> if (left.kind == Kind.NUM && right.kind == Kind.NUM) atom(arithmetic, Kind.NUM, whole = left.isWhole && right.isWhole, exact = false) else null
            else -> null
        }
    }
}

/** A field that the record stores itself, holding one plain value. */
internal fun isStoredScalar(value: Value): Boolean =
    value is Field && !value.derived && value.of is RecordValue && value.type.let { it !is VType.Coll && it.instanceShape() == null }
