package velle.conditionsolver.tableau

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
    override fun toString() = coefs.entries.joinToString(" + ") { "${it.value}*x${it.key}" } + " + $const " + (if (strict) "> 0" else ">= 0")
}

/** The solver stopped because the system grew past the row limit. */
internal class RowCapReached(val cap: Int) : RuntimeException("the elimination produced more than $cap inequalities", null, false, false)

internal sealed interface Outcome

/** The rows cannot all hold. [origin] lists the original facts that the contradiction was derived from. */
internal class Infeasible(val origin: Set<Int>) : Outcome

/** The rows can hold over the fractions. [witness] is a value for every unknown that meets every row, or null when no witness with whole numbers was found. */
internal class Feasible(val witness: Map<Int, Rational>?) : Outcome

/** An unknown that the elimination removed, with the rows that bounded the unknown just before the removal. */
private data class EliminatedUnknown(val unknown: Int, val boundingRows: List<Row>)

internal class FourierMotzkin(private val isWhole: (Int) -> Boolean, private val rowCap: Int) {

    fun solve(input: List<Row>): Outcome {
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
            rows = next
        }
        return Feasible(witness(input, eliminated))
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

    private fun combine(lowerRow: Row, upperRow: Row, eliminatedUnknown: Int): Row {
        val lowerCoefficient = lowerRow.coefs.getValue(eliminatedUnknown)
        val negatedUpperCoefficient = -upperRow.coefs.getValue(eliminatedUnknown)
        val coefs = java.util.TreeMap<Int, Rational>()
        for ((unknown, coefficient) in lowerRow.coefs) {
            if (unknown != eliminatedUnknown) coefs.merge(unknown, coefficient * negatedUpperCoefficient, Rational::plus)
        }
        for ((unknown, coefficient) in upperRow.coefs) {
            if (unknown != eliminatedUnknown) coefs.merge(unknown, coefficient * lowerCoefficient, Rational::plus)
        }
        coefs.values.removeIf { it.isZero }
        val const = lowerRow.const * negatedUpperCoefficient + upperRow.const * lowerCoefficient
        return normalise(Row(coefs, const, lowerRow.strict || upperRow.strict, lowerRow.origin + upperRow.origin))
    }

    /** Adds the row, or keeps the stronger of the row and an earlier row with the same coefficients. */
    private fun keep(rows: MutableMap<Map<Int, Rational>, Row>, row: Row) {
        val old = rows[row.coefs]
        if (old == null || stronger(row, old)) rows[row.coefs] = row
    }

    private fun stronger(candidate: Row, existing: Row): Boolean =
        candidate.const < existing.const || (candidate.const == existing.const && candidate.strict && !existing.strict)

    private fun holds(row: Row): Boolean = row.const.signum() > 0 || (row.const.signum() == 0 && !row.strict)

    /**
     * Scales the row so that equal rows look equal. A row over whole numbers only gets whole coefficients with no
     * common factor, and its constant is tightened. Any other row is scaled so that its first coefficient is 1 or -1.
     */
    private fun normalise(row: Row): Row {
        if (row.coefs.isEmpty()) return row
        if (row.coefs.keys.all(isWhole)) {
            var lcm = BigInteger.ONE
            for (coefficient in row.coefs.values) lcm = lcm / lcm.gcd(coefficient.den) * coefficient.den
            val scale = Rational.of(lcm)
            val scaled = row.coefs.mapValues { it.value * scale }
            var commonDivisor = BigInteger.ZERO
            for (coefficient in scaled.values) commonDivisor = commonDivisor.gcd(coefficient.num)
            val factor = scale / Rational.of(commonDivisor)
            val coefs = row.coefs.mapValues { it.value * factor }
            val scaledConst = row.const * factor
            // The sum of the unknowns is a whole number, so `sum + scaledConst >= 0` means `sum >= ceil(-scaledConst)`.
            return if (row.strict) {
                val bound = (-scaledConst).floor() + BigInteger.ONE
                Row(coefs, Rational.of(bound.negate()), false, row.origin)
            } else {
                Row(coefs, Rational.of(scaledConst.floor()), false, row.origin)
            }
        }
        val lead = row.coefs.values.first().abs()
        return if (lead == Rational.ONE) row else Row(row.coefs.mapValues { it.value / lead }, row.const / lead, row.strict, row.origin)
    }

    // ── The witness ─────────────────────────────────────────────────────────

    /** A value for every unknown, found in the reverse order of the elimination, or null when no value fits a bound. */
    private fun witness(input: List<Row>, eliminated: List<EliminatedUnknown>): Map<Int, Rational>? {
        val witnessValues = HashMap<Int, Rational>()
        // An unknown that no row mentions any longer is free, because every row that mentioned the unknown has been combined away.
        val removed = eliminated.mapTo(HashSet()) { it.unknown }
        for (inputRow in input) {
            for (unknown in inputRow.coefs.keys) if (unknown !in removed) witnessValues[unknown] = Rational.ZERO
        }
        for ((eliminatedUnknown, boundingRows) in eliminated.asReversed()) {
            var low: Rational? = null
            var lowStrict = false
            var high: Rational? = null
            var highStrict = false
            for (row in boundingRows) {
                var rest = row.const
                for ((unknown, coefficient) in row.coefs) {
                    if (unknown != eliminatedUnknown) rest += coefficient * (witnessValues[unknown] ?: return null)
                }
                val eliminatedCoefficient = row.coefs.getValue(eliminatedUnknown)
                val bound = -rest / eliminatedCoefficient
                if (eliminatedCoefficient.signum() > 0) {
                    if (low == null || bound > low) { low = bound; lowStrict = row.strict }
                    else if (bound == low) lowStrict = lowStrict || row.strict
                } else {
                    if (high == null || bound < high) { high = bound; highStrict = row.strict }
                    else if (bound == high) highStrict = highStrict || row.strict
                }
            }
            witnessValues[eliminatedUnknown] = pick(isWhole(eliminatedUnknown), low, lowStrict, high, highStrict) ?: return null
        }
        // A last check against the original rows guards against a mistake in the steps above.
        for (inputRow in input) {
            var sum = inputRow.const
            for ((unknown, coefficient) in inputRow.coefs) sum += coefficient * (witnessValues[unknown] ?: return null)
            if (sum.signum() < 0 || (sum.signum() == 0 && inputRow.strict)) return null
        }
        return witnessValues
    }

    private fun above(candidate: Rational, low: Rational?, strict: Boolean) =
        low == null || candidate > low || (candidate == low && !strict)
    private fun below(candidate: Rational, high: Rational?, strict: Boolean) =
        high == null || candidate < high || (candidate == high && !strict)

    /** A value inside the bounds. Zero is preferred, then a whole number for an unknown that must be whole, then a value in the middle. */
    private fun pick(whole: Boolean, low: Rational?, lowStrict: Boolean, high: Rational?, highStrict: Boolean): Rational? {
        val fits = { value: Rational -> above(value, low, lowStrict) && below(value, high, highStrict) }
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
