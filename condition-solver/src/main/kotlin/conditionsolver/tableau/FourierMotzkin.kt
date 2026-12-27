package conditionsolver.tableau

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

/**
 * [step] gives, for an unknown, the smallest amount that the unknown's value moves by, or null when the unknown has no such amount. A
 * whole number has the step 1, and a duration that holds whole seconds has the step of one second, written in days. The solver
 * changes variables for an unknown with a step g: the solver works with v' = v / g, which is a whole number, and multiplies the
 * value that the witness picks for v' by g when the witness leaves. The rows that come in and the witness that goes out are in the
 * original units, so the rest of the reasoning never sees v'. The origins of the rows are not touched.
 */
internal class FourierMotzkin(private val step: (Int) -> Rational?, private val rowCap: Int) {

    /** Whether the unknown is a whole number in the units that the solver works in, which is true for every unknown that has a step. */
    private fun isWhole(v: Int): Boolean = step(v) != null

    /** The row with the coefficient of each unknown that has a step multiplied by the step, so that the unknown reads as a whole number. */
    private fun rescaled(r: Row): Row =
        if (r.coefs.keys.all { step(it) == null || step(it) == Rational.ONE }) r
        else Row(r.coefs.mapValues { (u, c) -> step(u)?.let { c * it } ?: c }, r.const, r.strict, r.origin)

    fun solve(original: List<Row>): Outcome {
        val input = original.map(::rescaled)
        var rows = LinkedHashMap<Map<Int, Rational>, Row>()
        for (r in input) {
            val n = normalise(r)
            if (n.coefs.isEmpty()) {
                if (!holds(n)) return Infeasible(n.origin)
                continue
            }
            keep(rows, n)
        }
        val eliminated = ArrayList<Pair<Int, List<Row>>>()
        while (true) {
            val v = nextUnknown(rows.values) ?: break
            val lower = ArrayList<Row>()
            val upper = ArrayList<Row>()
            val next = LinkedHashMap<Map<Int, Rational>, Row>()
            for (r in rows.values) {
                val a = r.coefs[v]
                when {
                    a == null -> next[r.coefs] = r
                    a.signum() > 0 -> lower.add(r)
                    else -> upper.add(r)
                }
            }
            eliminated.add(v to (lower + upper))
            for (lo in lower) {
                for (up in upper) {
                    val combined = combine(lo, up, v)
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
        return Feasible(witness(input, eliminated)?.mapValues { (u, x) -> step(u)?.let { x * it } ?: x })
    }

    /** The unknown whose elimination creates the fewest new rows: the fewest lower bounds times the fewest upper bounds. */
    private fun nextUnknown(rows: Collection<Row>): Int? {
        val lowers = HashMap<Int, Int>()
        val uppers = HashMap<Int, Int>()
        for (r in rows) for ((v, a) in r.coefs) {
            if (a.signum() > 0) lowers.merge(v, 1, Int::plus) else uppers.merge(v, 1, Int::plus)
        }
        val all = (lowers.keys + uppers.keys).toSortedSet()
        return all.minByOrNull { (lowers[it] ?: 0).toLong() * (uppers[it] ?: 0) }
    }

    private fun combine(lo: Row, up: Row, v: Int): Row {
        val a = lo.coefs.getValue(v)
        val b = -up.coefs.getValue(v)
        val coefs = java.util.TreeMap<Int, Rational>()
        for ((u, c) in lo.coefs) if (u != v) coefs.merge(u, c * b, Rational::plus)
        for ((u, c) in up.coefs) if (u != v) coefs.merge(u, c * a, Rational::plus)
        coefs.values.removeIf { it.isZero }
        return normalise(Row(coefs, lo.const * b + up.const * a, lo.strict || up.strict, lo.origin + up.origin))
    }

    /** Adds the row, or keeps the stronger of the row and an earlier row with the same coefficients. */
    private fun keep(rows: MutableMap<Map<Int, Rational>, Row>, r: Row) {
        val old = rows[r.coefs]
        if (old == null || stronger(r, old)) rows[r.coefs] = r
    }

    private fun stronger(a: Row, b: Row): Boolean = a.const < b.const || (a.const == b.const && a.strict && !b.strict)

    private fun holds(r: Row): Boolean = r.const.signum() > 0 || (r.const.signum() == 0 && !r.strict)

    /**
     * Scales the row so that equal rows look equal. A row over whole numbers only gets whole coefficients with no
     * common factor, and its constant is tightened. Any other row is scaled so that its first coefficient is 1 or -1.
     */
    private fun normalise(r: Row): Row {
        if (r.coefs.isEmpty()) return r
        if (r.coefs.keys.all { isWhole(it) }) {
            var lcm = BigInteger.ONE
            for (c in r.coefs.values) lcm = lcm / lcm.gcd(c.den) * c.den
            val scale = Rational.of(lcm)
            val scaled = r.coefs.mapValues { it.value * scale }
            var g = BigInteger.ZERO
            for (c in scaled.values) g = g.gcd(c.num)
            val factor = scale / Rational.of(g)
            val coefs = r.coefs.mapValues { it.value * factor }
            val c = r.const * factor
            // The sum of the unknowns is a whole number, so `sum + c >= 0` means `sum >= ceil(-c)`.
            return if (r.strict) {
                val bound = (-c).floor() + BigInteger.ONE
                Row(coefs, Rational.of(bound.negate()), false, r.origin)
            } else {
                Row(coefs, Rational.of(c.floor()), false, r.origin)
            }
        }
        val lead = r.coefs.values.first().abs()
        return if (lead == Rational.ONE) r else Row(r.coefs.mapValues { it.value / lead }, r.const / lead, r.strict, r.origin)
    }

    // ── The witness ─────────────────────────────────────────────────────────

    /** A value for every unknown, found in the reverse order of the elimination, or null when no value fits a bound. */
    private fun witness(input: List<Row>, eliminated: List<Pair<Int, List<Row>>>): Map<Int, Rational>? {
        val value = HashMap<Int, Rational>()
        // An unknown that no row mentions any longer is free, because every row that mentioned the unknown has been combined away.
        val removed = eliminated.mapTo(HashSet()) { it.first }
        for (r in input) for (u in r.coefs.keys) if (u !in removed) value[u] = Rational.ZERO
        for ((v, rows) in eliminated.asReversed()) {
            var low: Rational? = null
            var lowStrict = false
            var high: Rational? = null
            var highStrict = false
            for (r in rows) {
                var rest = r.const
                for ((u, c) in r.coefs) if (u != v) rest += c * (value[u] ?: return null)
                val a = r.coefs.getValue(v)
                val bound = -rest / a
                if (a.signum() > 0) {
                    if (low == null || bound > low) { low = bound; lowStrict = r.strict }
                    else if (bound == low) lowStrict = lowStrict || r.strict
                } else {
                    if (high == null || bound < high) { high = bound; highStrict = r.strict }
                    else if (bound == high) highStrict = highStrict || r.strict
                }
            }
            value[v] = pick(isWhole(v), low, lowStrict, high, highStrict) ?: return null
        }
        // A last check against the original rows guards against a mistake in the steps above.
        for (r in input) {
            var sum = r.const
            for ((u, c) in r.coefs) sum += c * (value[u] ?: return null)
            if (sum.signum() < 0 || (sum.signum() == 0 && r.strict)) return null
        }
        return value
    }

    private fun above(x: Rational, low: Rational?, strict: Boolean) = low == null || x > low || (x == low && !strict)
    private fun below(x: Rational, high: Rational?, strict: Boolean) = high == null || x < high || (x == high && !strict)

    /** A value inside the bounds. Zero is preferred, then a whole number for an unknown that must be whole, then a value in the middle. */
    private fun pick(whole: Boolean, low: Rational?, lowStrict: Boolean, high: Rational?, highStrict: Boolean): Rational? {
        val fits = { x: Rational -> above(x, low, lowStrict) && below(x, high, highStrict) }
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
