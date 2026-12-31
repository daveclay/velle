package velle.prover.tableau

import java.math.BigInteger

/*
 * Fourier-Motzkin elimination over linear inequalities with exact fractions.
 *
 * A system is a list of rows. Each row says that a sum of unknowns, each multiplied by a fixed fraction, plus a
 * fixed fraction, is at least zero (or above zero, for a strict row). To find out whether all the rows can hold
 * together, the solver removes one unknown at a time: every row that bounds the unknown from below is combined
 * with every row that bounds it from above, and the combination no longer mentions the unknown. When no unknown
 * is left, every row is a plain statement about numbers, and the system can hold exactly when each such
 * statement is true. A contradiction over the fractions is a real contradiction.
 *
 * Some unknowns must be whole numbers. The solver tightens a row whose unknowns are all whole numbers (the row
 * `3n > 1` becomes `n >= 1`), and the tightened row is still true of every whole-number solution. The elimination
 * itself works over fractions, so a system that has a fractional solution may have no whole-number solution. For that
 * reason the solver also builds a witness: it picks a value for each unknown in the reverse order of the
 * elimination, preferring whole numbers where the unknown must be one. A witness is a proof of a solution; a system
 * with no clash and no witness is undecided.
 */

/** `sum(coefs[i] * x_i) + const >= 0`, or `> 0` when [strict]. [origin] holds the numbers of the original facts that the row came from. */
internal class Row(val coefs: Map<Int, Rational>, val const: Rational, val strict: Boolean, val origin: Set<Int>) {
    override fun toString() = coefs.entries.joinToString(" + ") { (unknown, coefficient) -> "${coefficient}*x${unknown}" } + " + $const " + (if (strict) "> 0" else ">= 0")
}

/** The solver stopped because the system grew past the row limit. */
internal class RowCapReached(val cap: Int) : RuntimeException("the elimination produced more than $cap inequalities", null, false, false)

internal sealed interface Outcome

/** The rows cannot all hold. [origin] lists the original facts that the contradiction was derived from. */
internal class Infeasible(val origin: Set<Int>) : Outcome

/** The rows can hold over the fractions. [witness] is a value for every unknown that meets every row, or null when no witness with whole numbers was found. */
internal class Feasible(val witness: Map<Int, Rational>?) : Outcome

/**
 * [step] gives, for an unknown, the smallest amount that the unknown's value moves by, or null when the unknown has no such amount. A
 * whole number has the step 1, and a duration that holds whole seconds has the step of one second, written in days. The solver
 * changes variables for an unknown with a step g: the solver works with v' = v / g, which is a whole number, and multiplies the
 * value that the witness picks for v' by g when the witness leaves. The rows that come in and the witness that goes out are in the
 * original units, so the rest of the reasoning never sees v'. The origins of the rows are not touched.
 */
internal class FourierMotzkin(private val step: (Int) -> Rational?, private val rowCap: Int) {

    /** Whether the unknown is a whole number in the units that the solver works in, which is true for every unknown that has a step. */
    private fun isWhole(unknown: Int): Boolean = step(unknown) != null

    /** The row with the coefficient of each unknown that has a step multiplied by the step, so that the unknown reads as a whole number. */
    private fun rescaled(row: Row): Row =
        if (row.coefs.keys.all { step(it) == null || step(it) == Rational.ONE }) row
        else Row(row.coefs.mapValues { (unknown, coefficient) -> step(unknown)?.let { coefficient * it } ?: coefficient }, row.const, row.strict, row.origin)

    fun solve(original: List<Row>): Outcome {
        val input = original.map(::rescaled)
        var rows = LinkedHashMap<Map<Int, Rational>, Row>()
        for (inputRow in input) {
            val normalised = normalise(inputRow)
            if (normalised.coefs.isEmpty()) {
                if (!holds(normalised)) return Infeasible(normalised.origin)
                continue
            }
            keep(rows, normalised)
        }
        val eliminated = ArrayList<EliminatedUnknown>()
        while (true) {
            val unknown = nextUnknown(rows.values) ?: break
            val lower = ArrayList<Row>()
            val upper = ArrayList<Row>()
            val next = LinkedHashMap<Map<Int, Rational>, Row>()
            for (row in rows.values) {
                val coefficient = row.coefs[unknown]
                when {
                    coefficient == null -> next[row.coefs] = row
                    coefficient.signum() > 0 -> lower.add(row)
                    else -> upper.add(row)
                }
            }
            eliminated.add(EliminatedUnknown(unknown, lower + upper))
            val contradiction = combineEveryPair(lower, upper, unknown, next)
            if (contradiction != null) return contradiction
            rows = next
        }
        return Feasible(witness(input, eliminated)?.mapValues { (unknown, value) -> step(unknown)?.let { value * it } ?: value })
    }

    /**
     * Combines every lower bound on the unknown with every upper bound and keeps each combination in [next]. Returns the
     * contradiction when a combination with no unknowns left is false, and null otherwise.
     */
    private fun combineEveryPair(lower: List<Row>, upper: List<Row>, unknown: Int, next: MutableMap<Map<Int, Rational>, Row>): Infeasible? {
        for (lowerRow in lower) {
            for (upperRow in upper) {
                val combined = combine(lowerRow, upperRow, unknown)
                if (combined.coefs.isEmpty()) {
                    if (!holds(combined)) return Infeasible(combined.origin)
                    continue
                }
                keep(next, combined)
                if (next.size > rowCap) throw RowCapReached(rowCap)
            }
        }
        return null
    }

    /** The unknown whose elimination creates the fewest new rows: the fewest lower bounds times the fewest upper bounds. */
    private fun nextUnknown(rows: Collection<Row>): Int? {
        val lowers = HashMap<Int, Int>()
        val uppers = HashMap<Int, Int>()
        for (row in rows) for ((unknown, coefficient) in row.coefs) {
            if (coefficient.signum() > 0) lowers.merge(unknown, 1, Int::plus) else uppers.merge(unknown, 1, Int::plus)
        }
        val all = (lowers.keys + uppers.keys).toSortedSet()
        return all.minByOrNull { (lowers[it] ?: 0).toLong() * (uppers[it] ?: 0) }
    }

    private fun combine(lowerRow: Row, upperRow: Row, unknown: Int): Row {
        val lowerCoefficient = lowerRow.coefs.getValue(unknown)
        val upperCoefficient = -upperRow.coefs.getValue(unknown)
        val coefs = java.util.TreeMap<Int, Rational>()
        for ((otherUnknown, coefficient) in lowerRow.coefs) if (otherUnknown != unknown) coefs.merge(otherUnknown, coefficient * upperCoefficient, Rational::plus)
        for ((otherUnknown, coefficient) in upperRow.coefs) if (otherUnknown != unknown) coefs.merge(otherUnknown, coefficient * lowerCoefficient, Rational::plus)
        coefs.values.removeIf { it.isZero }
        return normalise(
            Row(coefs, lowerRow.const * upperCoefficient + upperRow.const * lowerCoefficient, lowerRow.strict || upperRow.strict, lowerRow.origin + upperRow.origin)
        )
    }

    /** Adds the row, or keeps the stronger of the row and an earlier row with the same coefficients. */
    private fun keep(rows: MutableMap<Map<Int, Rational>, Row>, row: Row) {
        val old = rows[row.coefs]
        if (old == null || stronger(row, old)) rows[row.coefs] = row
    }

    private fun stronger(firstRow: Row, secondRow: Row): Boolean =
        firstRow.const < secondRow.const || (firstRow.const == secondRow.const && firstRow.strict && !secondRow.strict)

    private fun holds(row: Row): Boolean = row.const.signum() > 0 || (row.const.signum() == 0 && !row.strict)

    /**
     * Scales the row so that equal rows look equal. A row over whole numbers only gets whole coefficients with no
     * common factor, and its constant is tightened. Any other row is scaled so that its first coefficient is 1 or -1.
     */
    private fun normalise(row: Row): Row {
        if (row.coefs.isEmpty()) return row
        if (row.coefs.keys.all { isWhole(it) }) return normaliseWhole(row)
        val lead = row.coefs.values.first().abs()
        return if (lead == Rational.ONE) row else Row(row.coefs.mapValues { it.value / lead }, row.const / lead, row.strict, row.origin)
    }

    /** The row over whole numbers only, with whole coefficients that share no common factor and a tightened constant. */
    private fun normaliseWhole(row: Row): Row {
        var lcm = BigInteger.ONE
        for (coefficient in row.coefs.values) lcm = lcm / lcm.gcd(coefficient.den) * coefficient.den
        val scale = Rational.of(lcm)
        val scaled = row.coefs.mapValues { it.value * scale }
        var commonFactor = BigInteger.ZERO
        for (coefficient in scaled.values) commonFactor = commonFactor.gcd(coefficient.num)
        val factor = scale / Rational.of(commonFactor)
        val coefs = row.coefs.mapValues { it.value * factor }
        val constant = row.const * factor
        // The sum of the unknowns is a whole number, so `sum + constant >= 0` means `sum >= ceil(-constant)`.
        return if (row.strict) {
            val bound = (-constant).floor() + BigInteger.ONE
            Row(coefs, Rational.of(bound.negate()), false, row.origin)
        } else {
            Row(coefs, Rational.of(constant.floor()), false, row.origin)
        }
    }

    // ── The witness ─────────────────────────────────────────────────────────

    /** The tightest lower and upper bounds on one unknown, each marked strict when the bound itself is excluded. */
    /** One unknown that the elimination removed, by its number, with the rows that bounded the unknown when it was removed. */
    private data class EliminatedUnknown(val unknown: Int, val rows: List<Row>)

    private class Bounds {
        var low: Rational? = null
        var lowStrict = false
        var high: Rational? = null
        var highStrict = false

        fun addLower(bound: Rational, strict: Boolean) {
            val current = low
            if (current == null || bound > current) { low = bound; lowStrict = strict }
            else if (bound == current) lowStrict = lowStrict || strict
        }

        fun addUpper(bound: Rational, strict: Boolean) {
            val current = high
            if (current == null || bound < current) { high = bound; highStrict = strict }
            else if (bound == current) highStrict = highStrict || strict
        }
    }

    /** A value for every unknown, found in the reverse order of the elimination, or null when no value fits a bound. */
    private fun witness(input: List<Row>, eliminated: List<EliminatedUnknown>): Map<Int, Rational>? {
        val value = HashMap<Int, Rational>()
        // An unknown that no row mentions any longer is free, because every row that mentioned the unknown has been combined away.
        val removed = eliminated.mapTo(HashSet()) { eliminatedUnknown -> eliminatedUnknown.unknown }
        for (inputRow in input) for (unknown in inputRow.coefs.keys) if (unknown !in removed) value[unknown] = Rational.ZERO
        for ((unknown, rows) in eliminated.asReversed()) {
            val bounds = boundsOn(unknown, rows, value) ?: return null
            value[unknown] = pick(isWhole(unknown), bounds.low, bounds.lowStrict, bounds.high, bounds.highStrict) ?: return null
        }
        // A last check against the original rows guards against a mistake in the steps above.
        return if (meetsEveryRow(input, value)) value else null
    }

    /** The bounds that the rows put on the unknown, given the values already picked, or null when a row names an unknown with no value yet. */
    private fun boundsOn(unknown: Int, rows: List<Row>, value: Map<Int, Rational>): Bounds? {
        val bounds = Bounds()
        for (row in rows) {
            var rest = row.const
            for ((otherUnknown, coefficient) in row.coefs) if (otherUnknown != unknown) rest += coefficient * (value[otherUnknown] ?: return null)
            val unknownCoefficient = row.coefs.getValue(unknown)
            val bound = -rest / unknownCoefficient
            if (unknownCoefficient.signum() > 0) bounds.addLower(bound, row.strict) else bounds.addUpper(bound, row.strict)
        }
        return bounds
    }

    /** Whether the values meet every row, which is false when a row names an unknown with no value. */
    private fun meetsEveryRow(input: List<Row>, value: Map<Int, Rational>): Boolean {
        for (inputRow in input) {
            var sum = inputRow.const
            for ((unknown, coefficient) in inputRow.coefs) sum += coefficient * (value[unknown] ?: return false)
            if (sum.signum() < 0 || (sum.signum() == 0 && inputRow.strict)) return false
        }
        return true
    }

    private fun above(candidate: Rational, low: Rational?, strict: Boolean) = low == null || candidate > low || (candidate == low && !strict)
    private fun below(candidate: Rational, high: Rational?, strict: Boolean) = high == null || candidate < high || (candidate == high && !strict)

    /** A value inside the bounds. Zero is preferred, then a whole number for an unknown that must be whole, then a value in the middle. */
    private fun pick(whole: Boolean, low: Rational?, lowStrict: Boolean, high: Rational?, highStrict: Boolean): Rational? {
        val fits = { candidate: Rational -> above(candidate, low, lowStrict) && below(candidate, high, highStrict) }
        if (fits(Rational.ZERO)) return Rational.ZERO
        if (whole) {
            val candidate = when {
                low != null -> Rational.of(if (low.isInteger && lowStrict) low.num + BigInteger.ONE else low.ceil())
                high != null -> Rational.of(if (high.isInteger && highStrict) high.num - BigInteger.ONE else high.floor())
                else -> Rational.ZERO
            }
            return candidate.takeIf(fits)
        }
        val candidate = when {
            low != null && high != null -> (low + high) / Rational.of(2)
            low != null -> if (lowStrict) low + Rational.ONE else low
            high != null -> if (highStrict) high - Rational.ONE else high
            else -> Rational.ZERO
        }
        return candidate.takeIf(fits)
    }
}
