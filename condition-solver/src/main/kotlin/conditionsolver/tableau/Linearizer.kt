package conditionsolver.tableau

import conditionsolver.conditions.Arithmetic
import conditionsolver.conditions.Call
import conditionsolver.conditions.Count
import conditionsolver.conditions.DerivedValue
import conditionsolver.conditions.Field
import conditionsolver.conditions.Literal
import conditionsolver.conditions.Now
import conditionsolver.conditions.RecordValue
import conditionsolver.conditions.Sum
import conditionsolver.conditions.Today
import conditionsolver.conditions.timeOfDayOf
import conditionsolver.conditions.Value
import java.math.BigDecimal
import velle.VType

/** The family of values that a comparison puts in order. Values of different kinds are never mixed. */
internal enum class Kind { NUM, DATE, DATETIME, TIME, DURATION }

internal fun kindOf(t: VType): Kind? = when (val inner = if (t is VType.Optional) t.inner else t) {
    is VType.Num -> Kind.NUM
    // An amount of money is ordered and summable, and a number constant is a valid amount, so the amount is read as a decimal number.
    is VType.Ext -> if (inner.qualifiedName.substringAfterLast('.') == "Money") Kind.NUM else null
    VType.DateT -> Kind.DATE
    VType.DateTimeT -> Kind.DATETIME
    VType.TimeT -> Kind.TIME
    VType.DurationT -> Kind.DURATION
    else -> null
}

private fun isIntegerType(t: VType): Boolean {
    val inner = if (t is VType.Optional) t.inner else t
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

/**
 * A value written as `const + sum(coefficient * unknown)`. Dates and date-times are counted in days, and durations are counted in days too,
 * so that `issued + 30 days` is the unknown `issued` plus the constant 30.
 */
internal class Lin(val kind: Kind, val const: Rational, val terms: Map<Atom, Rational>) {
    val isConstant: Boolean get() = terms.isEmpty()

    operator fun plus(o: Lin) = combine(o, Rational.ONE)
    operator fun minus(o: Lin) = combine(o, -Rational.ONE)

    private fun combine(o: Lin, sign: Rational): Lin {
        val t = LinkedHashMap(terms)
        for ((a, c) in o.terms) {
            val sum = (t[a] ?: Rational.ZERO) + c * sign
            if (sum.isZero) t.remove(a) else t[a] = sum
        }
        return Lin(kind, const + o.const * sign, t)
    }

    operator fun unaryMinus() = scaled(-Rational.ONE)

    fun withKind(k: Kind) = Lin(k, const, terms)

    fun scaled(f: Rational): Lin =
        if (f.isZero) Lin(kind, Rational.ZERO, emptyMap()) else Lin(kind, const * f, terms.mapValues { it.value * f })

    /** Whether the whole expression is certainly a whole number. */
    val isWhole: Boolean get() = const.isInteger && terms.all { (a, c) -> a.whole && c.isInteger }

    /** Whether the whole expression is certainly a whole number of seconds, for an expression that counts a duration in days. */
    val isWholeSeconds: Boolean get() = (const / SECOND).isInteger && terms.all { (a, c) -> a.wholeSeconds && c.isInteger }

    val atoms: Set<Atom> get() = terms.keys
}

/** Turns a [Value] into a [Lin]. The same unknown always becomes the same [Atom], because atoms are looked up by value. */
internal class Linearizer(
    /** The unit calls and the differences of two moments that the branch holds the defining fact of. See [UnitCalls] and [MomentDifferences]. */
    private val unitFacts: Set<Value> = emptySet(),
) {
    private val atoms = HashMap<Value, Atom>()

    private fun atom(v: Value, kind: Kind, whole: Boolean, exact: Boolean, wholeSeconds: Boolean = false): Lin {
        val a = atoms.getOrPut(v) { Atom(v, kind, whole, exact, wholeSeconds) }
        return Lin(kind, Rational.ZERO, mapOf(a to Rational.ONE))
    }

    private fun constant(kind: Kind, n: Rational) = Lin(kind, n, emptyMap())

    /** Reads [v], or returns null when the value is not one that the reasoning can order. */
    fun lin(v: Value): Lin? = when (v) {
        is Literal -> literal(v)
        is Field -> kindOf(v.type)?.let { atom(v, it, isIntegerType(v.type) || it == Kind.DATE, isStoredScalar(v), wholeSeconds = it == Kind.DURATION && !v.derived) }
        is DerivedValue -> derived(v)
        is Count -> atom(v, Kind.NUM, whole = true, exact = false)
        is Sum -> atom(v, Kind.NUM, whole = false, exact = false)
        Now -> atom(v, Kind.DATETIME, whole = false, exact = true)
        Today -> atom(v, Kind.DATE, whole = true, exact = true)
        is Arithmetic -> arithmetic(v)
        is Call -> call(v)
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
    private fun call(v: Call): Lin? {
        val type = v.type ?: return null
        val kind = kindOf(type) ?: return null
        val wholeArguments = v.args.all { a -> lin(a)?.takeIf { it.kind == Kind.NUM }?.isWhole ?: true }
        val wholeSecondArguments = v.args.all { a -> lin(a)?.takeIf { it.kind == Kind.DURATION }?.isWholeSeconds ?: true }
        val unit = UnitCalls.isUnit(v)
        return atom(
            v, kind, whole = unit || kind == Kind.DATE || (isIntegerType(type) && wholeArguments), exact = unit && v in unitFacts,
            wholeSeconds = kind == Kind.DURATION && wholeSecondArguments,
        )
    }

    private fun literal(v: Literal): Lin? = when (v.kind) {
        "integer", "decimal" -> runCatching { Rational.of(BigDecimal(v.text)) }.getOrNull()?.let { constant(Kind.NUM, it) }
        "duration" -> {
            val (amount, unit) = v.text.split(" ")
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
        "time" -> timeOfDayOf(v.text)?.let { constant(Kind.TIME, Rational.of(it.toNanoOfDay(), NANOS_PER_DAY)) }
        else -> null
    }

    /** A derived value is replaced by its definition. When the definition cannot be read, the derived value stays one unknown. */
    private fun derived(v: DerivedValue): Lin? {
        val kind = kindOf(v.field.type)
        val definition = lin(v.definition)
        if (definition != null && (kind == null || kind == definition.kind)) return definition
        return kind?.let { atom(v, it, isIntegerType(v.field.type), exact = false) }
    }

    private fun arithmetic(v: Arithmetic): Lin? {
        val l = lin(v.left) ?: return null
        val r = lin(v.right) ?: return null
        return when (v.op) {
            // The exact difference of two moments, which only the facts of [MomentDifferences] write.
            MomentDifferences.EXACT_MINUS -> if (l.kind == r.kind && (l.kind == Kind.DATETIME || l.kind == Kind.TIME)) (l - r).withKind(Kind.DURATION) else null
            "+" -> when {
                l.kind == r.kind && (l.kind == Kind.NUM || l.kind == Kind.DURATION) -> l + r
                r.kind == Kind.DURATION && (l.kind == Kind.DATE || l.kind == Kind.DATETIME) -> l + r
                l.kind == Kind.DURATION && (r.kind == Kind.DATE || r.kind == Kind.DATETIME) -> (l + r).withKind(r.kind)
                else -> null
            }
            "-" -> when {
                l.kind == r.kind && (l.kind == Kind.NUM || l.kind == Kind.DURATION) -> l - r
                l.kind == r.kind && l.kind == Kind.DATE -> (l - r).withKind(Kind.DURATION)
                // The runtime cuts the difference of two moments toward zero to whole seconds, so the difference is one unknown that holds whole
                // seconds. The unknown is exact when the branch holds the fact of [MomentDifferences] that ties the unknown to the exact difference.
                MomentDifferences.isDifference(v) -> atom(v, Kind.DURATION, whole = false, exact = v in unitFacts, wholeSeconds = true)
                r.kind == Kind.DURATION && (l.kind == Kind.DATE || l.kind == Kind.DATETIME) -> l - r
                else -> null
            }
            "*" -> when {
                // Money times a decimal is rounded to the cent at run time, so the product is exact only when the constant is a whole number
                // (cents times a whole number is whole cents). Money times any other constant, and a side that may be money, is one unknown that
                // is not exact. A side that is certainly not money (a decimal field, a count) is read as before.
                l.isConstant && l.kind == Kind.NUM && !l.const.isInteger && r.kind == Kind.NUM && mayBeMoney(v.right) ||
                    r.isConstant && r.kind == Kind.NUM && !r.const.isInteger && l.kind == Kind.NUM && mayBeMoney(v.left) ->
                    atom(v, Kind.NUM, whole = false, exact = false)
                l.isConstant && l.kind == Kind.NUM && r.kind != Kind.DATE && r.kind != Kind.DATETIME && r.kind != Kind.TIME -> r.scaled(l.const)
                r.isConstant && r.kind == Kind.NUM && l.kind != Kind.DATE && l.kind != Kind.DATETIME && l.kind != Kind.TIME -> l.scaled(r.const)
                // A number times a duration written in the condition is that many durations, as in the facts of UnitCalls.
                l.kind == Kind.NUM && r.isConstant && r.kind == Kind.DURATION -> l.scaled(r.const).withKind(Kind.DURATION)
                r.kind == Kind.NUM && l.isConstant && l.kind == Kind.DURATION -> r.scaled(l.const).withKind(Kind.DURATION)
                l.kind == Kind.NUM && r.kind == Kind.NUM -> atom(v, Kind.NUM, whole = l.isWhole && r.isWhole, exact = false)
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
                r.isConstant && r.kind == Kind.NUM && !r.const.isZero && r.const.let { Rational.ONE / it }.isTerminatingDecimal &&
                    l.kind != Kind.DATE && l.kind != Kind.DATETIME && l.kind != Kind.TIME ->
                    l.scaled(Rational.ONE / r.const)
                l.kind == Kind.NUM && r.kind == Kind.NUM -> atom(v, Kind.NUM, whole = false, exact = false)
                else -> null
            }
            "%" -> if (l.kind == Kind.NUM && r.kind == Kind.NUM) atom(v, Kind.NUM, whole = l.isWhole && r.isWhole, exact = false) else null
            else -> null
        }
    }
}

/** A field that the record stores itself, holding one plain value. */
internal fun isStoredScalar(v: Value): Boolean =
    v is Field && !v.derived && v.of is RecordValue && v.type.let { it !is VType.Coll && it.instanceShape() == null }
