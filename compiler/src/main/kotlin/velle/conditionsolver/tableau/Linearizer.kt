package velle.conditionsolver.tableau

import velle.conditionsolver.conditions.Arithmetic
import velle.conditionsolver.conditions.Count
import velle.conditionsolver.conditions.DerivedValue
import velle.conditionsolver.conditions.Field
import velle.conditionsolver.conditions.Literal
import velle.conditionsolver.conditions.Now
import velle.conditionsolver.conditions.RecordValue
import velle.conditionsolver.conditions.Sum
import velle.conditionsolver.conditions.Today
import velle.conditionsolver.conditions.Value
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
internal class Atom(val value: Value, val kind: Kind, val whole: Boolean, val exact: Boolean)

/**
 * A value written as `const + sum(coefficient * unknown)`. Dates and date-times are counted in days, and durations are counted in days too,
 * so that `issued + 30 days` is the unknown `issued` plus the constant 30.
 */
internal class Lin(val kind: Kind, val const: Rational, val terms: Map<Atom, Rational>) {
    val isConstant: Boolean get() = terms.isEmpty()

    operator fun plus(other: Lin) = combine(other, Rational.ONE)
    operator fun minus(other: Lin) = combine(other, -Rational.ONE)

    private fun combine(other: Lin, sign: Rational): Lin {
        val combinedTerms = LinkedHashMap(terms)
        for ((atom, coefficient) in other.terms) {
            val sum = (combinedTerms[atom] ?: Rational.ZERO) + coefficient * sign
            if (sum.isZero) combinedTerms.remove(atom) else combinedTerms[atom] = sum
        }
        return Lin(kind, const + other.const * sign, combinedTerms)
    }

    operator fun unaryMinus() = scaled(-Rational.ONE)

    fun withKind(newKind: Kind) = Lin(newKind, const, terms)

    fun scaled(factor: Rational): Lin =
        if (factor.isZero) Lin(kind, Rational.ZERO, emptyMap()) else Lin(kind, const * factor, terms.mapValues { it.value * factor })

    /** Whether the whole expression is certainly a whole number. */
    val isWhole: Boolean get() = const.isInteger && terms.all { (atom, coefficient) -> atom.whole && coefficient.isInteger }

    val atoms: Set<Atom> get() = terms.keys
}

/** Turns a [Value] into a [Lin]. The same unknown always becomes the same [Atom], because atoms are looked up by value. */
internal class Linearizer {
    private val atoms = AtomsByValue()

    private fun atom(value: Value, kind: Kind, whole: Boolean, exact: Boolean): Lin {
        val atom = atoms.atomFor(value) { Atom(value, kind, whole, exact) }
        return Lin(kind, Rational.ZERO, mapOf(atom to Rational.ONE))
    }

    private fun constant(kind: Kind, amount: Rational) = Lin(kind, amount, emptyMap())

    /** Reads [value], or returns null when the value is not one that the reasoning can order. */
    fun lin(value: Value): Lin? = when (value) {
        is Literal -> literal(value)
        is Field -> kindOf(value.type)?.let { atom(value, it, isIntegerType(value.type) || it == Kind.DATE, isStoredScalar(value)) }
        is DerivedValue -> derived(value)
        is Count -> atom(value, Kind.NUM, whole = true, exact = false)
        is Sum -> atom(value, Kind.NUM, whole = false, exact = false)
        Now -> atom(value, Kind.DATETIME, whole = false, exact = true)
        Today -> atom(value, Kind.DATE, whole = true, exact = true)
        is Arithmetic -> arithmetic(value)
        else -> null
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
        else -> null
    }

    /** A derived value is replaced by its definition. When the definition cannot be read, the derived value stays one unknown. */
    private fun derived(derivedValue: DerivedValue): Lin? {
        val kind = kindOf(derivedValue.field.type)
        val definition = lin(derivedValue.definition)
        if (definition != null && (kind == null || kind == definition.kind)) return definition
        return kind?.let { atom(derivedValue, it, isIntegerType(derivedValue.field.type), exact = false) }
    }

    private fun arithmetic(arithmetic: Arithmetic): Lin? {
        val left = lin(arithmetic.left) ?: return null
        val right = lin(arithmetic.right) ?: return null
        return when (arithmetic.op) {
            "+" -> when {
                left.kind == right.kind && (left.kind == Kind.NUM || left.kind == Kind.DURATION) -> left + right
                right.kind == Kind.DURATION && (left.kind == Kind.DATE || left.kind == Kind.DATETIME) -> left + right
                left.kind == Kind.DURATION && (right.kind == Kind.DATE || right.kind == Kind.DATETIME) -> (left + right).withKind(right.kind)
                else -> null
            }
            "-" -> when {
                left.kind == right.kind && (left.kind == Kind.NUM || left.kind == Kind.DURATION) -> left - right
                left.kind == right.kind && (left.kind == Kind.DATE || left.kind == Kind.DATETIME) -> (left - right).withKind(Kind.DURATION)
                right.kind == Kind.DURATION && (left.kind == Kind.DATE || left.kind == Kind.DATETIME) -> left - right
                else -> null
            }
            "*" -> when {
                left.isConstant && left.kind == Kind.NUM && right.kind != Kind.DATE && right.kind != Kind.DATETIME && right.kind != Kind.TIME -> right.scaled(left.const)
                right.isConstant && right.kind == Kind.NUM && left.kind != Kind.DATE && left.kind != Kind.DATETIME && left.kind != Kind.TIME -> left.scaled(right.const)
                left.kind == Kind.NUM && right.kind == Kind.NUM -> atom(arithmetic, Kind.NUM, whole = left.isWhole && right.isWhole, exact = false)
                else -> null
            }
            // Dividing a whole number may drop the remainder, so only a value that is not a whole number divides exactly.
            "/" -> when {
                right.isConstant && right.kind == Kind.NUM && !right.const.isZero && !left.isWhole && left.kind != Kind.DATE && left.kind != Kind.DATETIME && left.kind != Kind.TIME ->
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

/** The atom of each value that the [Linearizer] has read, so that the same unknown always becomes the same [Atom]. */
private class AtomsByValue {
    private val atomOfValue = HashMap<Value, Atom>()

    /** The atom already made for [value], or the atom that [makeAtom] makes for [value] when there is none yet. */
    fun atomFor(value: Value, makeAtom: () -> Atom): Atom = atomOfValue.getOrPut(value, makeAtom)
}
