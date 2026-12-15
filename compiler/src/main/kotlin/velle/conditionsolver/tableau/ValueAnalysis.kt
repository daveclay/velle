package velle.conditionsolver.tableau

import velle.conditionsolver.conditions.Arithmetic
import velle.conditionsolver.conditions.AtLeast
import velle.conditionsolver.conditions.AtMost
import velle.conditionsolver.conditions.Compare
import velle.conditionsolver.conditions.CompareOp
import velle.conditionsolver.conditions.Condition
import velle.conditionsolver.conditions.Count
import velle.conditionsolver.conditions.DerivedValue
import velle.conditionsolver.conditions.Field
import velle.conditionsolver.conditions.Literal
import velle.conditionsolver.conditions.Not
import velle.conditionsolver.conditions.Now
import velle.conditionsolver.conditions.Today
import velle.conditionsolver.conditions.Sum
import velle.conditionsolver.conditions.Present
import velle.conditionsolver.conditions.Rewriter
import velle.conditionsolver.conditions.Value
import velle.conditionsolver.conditions.mayBeAbsent
import java.util.TreeMap

/*
 * Reasoning about comparisons without choosing any real value.
 *
 * Every comparison of a branch is turned into one or two linear inequalities over unknowns, where an unknown is a stored
 * field, a count, a sum, `now`, `today`, or a value that the reasoning cannot read (see Linearizer.kt). A derived value is
 * replaced by its definition, so `balance > 0` with `balance = total - paid` becomes `total - paid > 0`. Fourier-Motzkin
 * elimination (see FourierMotzkin.kt) then decides whether the inequalities can hold together.
 */

/**
 * One fact that the linear reasoning uses: a comparison of the branch, or a background fact such as "a count is never
 * negative". A background fact has a [note] that says in words what the fact is. A background fact may also cite one
 * [entry] of the branch that the fact depends on, and the numbers of the [prohibitions] that the fact was derived from.
 */
internal class Fact(val entry: Entry?, val note: String?, val rows: List<Row>, val prohibitions: List<Int> = emptyList())

/** The answer of the linear reasoning for one branch. */
private class Analysis(
    val facts: List<Fact>,
    val unknowns: List<Atom>,
    /** The numbers of the facts that cannot hold together, or null when the facts can hold together. */
    val contradiction: Set<Int>?,
    /** Whether a set of values that meets every fact was found. */
    val witness: Boolean,
    /** The number of `!=` comparisons that were not checked because the branch has too many of them. */
    val unchecked: Int,
    /** The values of the witness, for every unknown that the facts mention, or null when no witness was found. */
    val values: Map<Value, Rational>? = null,
)

/**
 * What the tableau works out about the comparisons in one finished branch. The class reads every comparison atom of
 * the branch, decides which values must be present, turns the comparisons into linear inequalities, and looks for a
 * contradiction. [rowCap] is the largest number of inequalities that the elimination may hold at one time.
 */
internal class ValueAnalysis(
    private val branch: Branch,
    private val rowCap: Int = DEFAULT_ROW_CAP,
    /** When given, the facts also say exactly what each count and sum is. See [Closure]. */
    private val closure: Closure? = null,
    /** Whether counts and sums over the same records with different filters are related through regions. See Regions.kt. A closed branch never uses regions. */
    private val useRegions: Boolean = true,
) {
    private val entries = branch.entries().map { it.second }
    private val compares = entries.filter { it.cond is Compare }
    private val absents = entries.filter { (it.cond as? Not)?.inner is Present }
    private val linearizer = Linearizer()

    /**
     * The values that the atoms of one branch force to be present. Each value is kept with the entries of the branch that show that
     * the value is present, in the order that the values were found.
     */
    private class KnownPresent {
        private val entriesByValue = LinkedHashMap<Value, List<Entry>>()

        /** Whether [value] has already been found to be present. */
        operator fun contains(value: Value): Boolean = value in entriesByValue

        /** Keeps [value] as present, shown by [entries]. */
        fun add(value: Value, entries: List<Entry>) {
            entriesByValue[value] = entries
        }

        /** The entries that show that [value] is present, or null when [value] has not been found to be present. */
        fun entriesShowing(value: Value): List<Entry>? = entriesByValue[value]
    }

    /** The reasoning about equality between texts, words, and booleans, which the linear reasoning does not read. See Equalities.kt. */
    val equalities: EqualityReasoning by lazy { EqualityReasoning(branch, entries, ::isPresent) }

    /** The values that the atoms of the branch force to be present, each with the entries that show it. */
    private val knownPresent = KnownPresent()

    init {
        // A positive ordered comparison, and an equality with a present value, can hold only when both sides are present.
        for (entry in entries) (entry.cond as? Present)?.let { markPresent(it.value, listOf(entry)) }
        for (entry in compares) {
            val comparison = entry.cond as Compare
            if (comparison.op in ORDERED) { markPresent(comparison.left, listOf(entry)); markPresent(comparison.right, listOf(entry)) }
        }
        // An equality with a value that is present makes the other side present too. The step is repeated until nothing changes.
        do {
            var changed = false
            for (entry in compares) {
                val comparison = entry.cond as Compare
                if (comparison.op != CompareOp.EQ) continue
                for ((presentSide, otherSide) in listOf(comparison.left to comparison.right, comparison.right to comparison.left)) {
                    val presentReasons = presentBecause(presentSide) ?: continue
                    if (!isPresent(otherSide)) { markPresent(otherSide, listOf(entry) + presentReasons); changed = true }
                }
            }
        } while (changed)
    }

    private fun markPresent(value: Value, reasons: List<Entry>) {
        if (value in knownPresent) return
        knownPresent.add(value, reasons)
        // An arithmetic result is present only when every operand is present, and a derived value only when its definition is.
        if (value is Arithmetic) { markPresent(value.left, reasons); markPresent(value.right, reasons) }
        if (value is DerivedValue) markPresent(value.definition, reasons)
    }

    /** Whether the value is certainly present in this branch: a required value, a literal other than `none`, or a value that an atom forces to be present. */
    fun isPresent(value: Value): Boolean = presentBecause(value) != null

    private fun presentBecause(value: Value): List<Entry>? = when {
        !mayBeAbsent(value) -> emptyList()
        value is DerivedValue && value !in knownPresent -> presentBecause(value.definition)
        value in knownPresent -> knownPresent.entriesShowing(value)!!
        else -> null
    }

    // ── The check ───────────────────────────────────────────────────────────

    /** Throws a [Clash] when the comparisons of the branch cannot all hold, and [LimitReached] when the elimination grows past the row limit. */
    fun check() {
        checkAbsent()
        equalities.check()
        val core = analysis().contradiction ?: return
        throw explain(analysis(), core)
    }

    /**
     * The reasons why a branch without a clash still cannot be called possible: the comparisons might hold over fractional
     * values without any set of whole-number values being found, or the branch has more `!=` comparisons than the reasoning
     * checks. The list is empty when a set of values that meets every comparison was found.
     */
    fun limitations(): List<String> {
        val branchAnalysis = analysis()
        if (branchAnalysis.contradiction != null) return emptyList()
        return buildList {
            if (!branchAnalysis.witness) {
                add(
                    if (branchAnalysis.unknowns.any { it.whole }) "the comparisons can hold over fractions, but no whole-number values that meet them all were found"
                    else "no values that meet all the comparisons were found",
                )
            }
            if (branchAnalysis.unchecked > 0) add("${branchAnalysis.unchecked} comparisons with != beyond the $MAX_SPLITS that the reasoning checks")
            equalities.limitation?.let { add(it) }
        }
    }

    /** The values of a witness for the facts, or null when no witness was found. Throws what [check] throws when the facts clash. */
    fun solution(): Map<Value, Rational>? {
        check()
        return analysis().values
    }

    /** Whether an atom of the branch says that the value is absent. */
    fun isAbsent(value: Value): Boolean = absents.any { ((it.cond as Not).inner as Present).value == value }

    /** Solves the facts of a closed branch and says whether values were found, and if not, why. */
    fun closedSolution(): ClosedSolution = try {
        check()
        val values = analysis().values
        if (values != null) ClosedSolution.Solved(values)
        else ClosedSolution.Unsolved(ClosingFailure.NO_WITNESS, limitations().firstOrNull() ?: "no values that meet all the comparisons were found")
    } catch (clash: Clash) {
        ClosedSolution.Unsolved(ClosingFailure.INFEASIBLE, clash.sentences.joinToString(" "))
    } catch (limitReached: LimitReached) {
        ClosedSolution.Unsolved(ClosingFailure.LIMIT, limitReached.message ?: "a limit was reached")
    } catch (cannotClose: CannotClose) {
        ClosedSolution.Unsolved(cannotClose.kind, cannotClose.message ?: "the collections could not be closed")
    }

    private var cached: Analysis? = null

    private fun analysis(): Analysis {
        cached?.let { return it }
        val regions = useRegions && closure == null
        val result = try {
            analyse(regions)
        } catch (rowCapReached: RowCapReached) {
            if (!regions) throw LimitReached("checking the comparisons needed more than the limit of ${rowCapReached.cap} inequalities", rowCap = true)
            // The facts about regions add unknowns. When the elimination cannot hold them, the branch is checked without those facts, which is sound.
            branch.bounds?.stats?.let { it.rowCapHits++ }
            try {
                analyse(false)
            } catch (again: RowCapReached) {
                throw LimitReached("checking the comparisons needed more than the limit of ${again.cap} inequalities", rowCap = true)
            }
        }
        cached = result
        return result
    }

    /** A value that must be absent cannot meet an ordered comparison or equal a present value. */
    private fun checkAbsent() {
        for (absentEntry in absents) {
            val value = ((absentEntry.cond as Not).inner as Present).value
            val presentReasons = knownPresent.entriesShowing(value) ?: continue
            val first = presentReasons.firstOrNull() ?: continue
            val also = presentReasons.drop(1)
            val reasons = (listOf(first) + also).distinct().joinToString(" and ") { "${branch.say(it.cond)}${branch.tail(it)}" }
            throw Clash(
                listOf(
                    "${branch.say(value)} must be absent${branch.tail(absentEntry)}, but $reasons must hold, " +
                        "and a comparison like that holds only when the value is present.",
                ),
            )
        }
    }

    // ── Building and solving the system ────────────────────────────────────

    private fun analyse(regions: Boolean): Analysis {
        val facts = ArrayList<Fact>()
        val index = LinkedHashMap<Atom, Int>()
        fun row(difference: Lin, strict: Boolean, fact: Int): Row {
            val coefs = TreeMap<Int, Rational>()
            for ((atom, coefficient) in difference.terms) coefs[index.getOrPut(atom) { index.size }] = coefficient
            return Row(coefs, difference.const, strict, setOf(fact))
        }
        class Disequality(val fact: Int, val diff: Lin)
        val disequalities = ArrayList<Disequality>()

        // A comparison under `not` is the opposite comparison once both sides are known to be present, because then neither side can be absent.
        val negatedPresent = entries.mapNotNull { entry ->
            ((entry.cond as? Not)?.inner as? Compare)?.takeIf { isPresent(it.left) && isPresent(it.right) }?.let { entry to it.copy(op = it.op.negated()) }
        }
        for ((entry, comparison) in compares.map { it to (it.cond as Compare) } + negatedPresent) {
            val leftLin = linearizer.lin(comparison.left) ?: continue
            val rightLin = linearizer.lin(comparison.right) ?: continue
            if (leftLin.kind != rightLin.kind) continue
            val factIndex = facts.size
            when (comparison.op) {
                CompareOp.LE -> facts.add(Fact(entry, null, listOf(row(rightLin - leftLin, false, factIndex))))
                CompareOp.LT -> facts.add(Fact(entry, null, listOf(row(rightLin - leftLin, true, factIndex))))
                CompareOp.GE -> facts.add(Fact(entry, null, listOf(row(leftLin - rightLin, false, factIndex))))
                CompareOp.GT -> facts.add(Fact(entry, null, listOf(row(leftLin - rightLin, true, factIndex))))
                CompareOp.EQ ->
                    // Two values that might both be absent can be equal to each other, so only a present side links them.
                    if (isPresent(comparison.left) || isPresent(comparison.right)) {
                        facts.add(Fact(entry, null, listOf(row(leftLin - rightLin, false, factIndex), row(rightLin - leftLin, false, factIndex))))
                    }
                // A `!=` holds on an absent value, so the comparison is used only when both sides are present.
                CompareOp.NE -> if (isPresent(comparison.left) && isPresent(comparison.right)) {
                    facts.add(Fact(entry, null, emptyList()))
                    disequalities.add(Disequality(factIndex, leftLin - rightLin))
                }
            }
        }
        addClockFacts(facts, index, ::row)
        // Background facts about the counts and sums that appear in the comparisons.
        val tests = CollectionFacts(branch, entries, linearizer, ::isPresent, regions).addTo(facts, { index.keys.toList() }, ::row)
        val zeroStart = System.nanoTime()
        addZeroFacts(tests, facts, index, ::row)
        branch.bounds?.stats?.let { it.zeroNanos += System.nanoTime() - zeroStart }

        // The rows for both sides of each `!=` are made before the unknowns are listed, because a `!=` may mention an unknown that nothing else does.
        val checked = disequalities.take(MAX_SPLITS)
        val splits = checked.map { disequality -> row(-disequality.diff, true, disequality.fact) to row(disequality.diff, true, disequality.fact) }
        // A count that only a `!=` mentions is an unknown now, so a closed branch can state the count exactly.
        if (closure != null) addClosedFacts(closure, facts, index, ::row)
        val unknowns = index.keys.toList()
        val solver = FourierMotzkin({ unknowns[it].whole }, rowCap)
        val base = facts.flatMap { it.rows }
        val cores = HashSet<Int>()
        var witness = false
        var feasible = false
        var witnessValues: Map<Int, Rational>? = null

        // Each `!=` is split into `<` and `>`. The facts have a contradiction when every combination of choices has one.
        fun search(chosenRows: List<Row>, splitIndex: Int): Boolean {
            val system = base + chosenRows
            when (val outcome = solver.solve(system)) {
                is Infeasible -> { cores.addAll(minimise(solver, system, outcome.origin)); return false }
                is Feasible -> {
                    if (splitIndex == checked.size) {
                        feasible = true
                        if (outcome.witness != null) { witness = true; witnessValues = outcome.witness }
                        return outcome.witness != null
                    }
                    val (less, greater) = splits[splitIndex]
                    return search(chosenRows + less, splitIndex + 1) || search(chosenRows + greater, splitIndex + 1)
                }
            }
        }
        val found = search(emptyList(), 0)
        // The search stops at the first witness. Without one, the branch is contradictory when no combination of choices was feasible.
        val contradiction = if (!found && !feasible) cores else null
        return Analysis(
            facts, unknowns, contradiction, found, disequalities.size - checked.size,
            witnessValues?.entries?.associate { unknowns[it.key].value to it.value },
        )
    }

    /**
     * Ties `today` to `now` when the comparisons use both. A transaction has one reading of each, and `today` is the calendar day
     * that `now` falls in, so `now` is at least `today` and less than one day after `today`. Both are counted in days. The
     * two kinds differ (a date and a date-time), but the link is not a comparison between two written values, so the kinds do not matter.
     */
    private fun addClockFacts(facts: MutableList<Fact>, index: LinkedHashMap<Atom, Int>, row: (Lin, Boolean, Int) -> Row) {
        val clock = index.keys.map { it.value }.filter { it == Now || it == Today }
        if (clock.size != 2) return
        val now = linearizer.lin(Now)!!
        val today = linearizer.lin(Today)!!
        val one = Lin(Kind.NUM, Rational.ONE, emptyMap())
        val note = "today is the day that now falls in"
        var factIndex = facts.size
        facts.add(Fact(null, note, listOf(row(now - today, false, factIndex))))
        factIndex = facts.size
        facts.add(Fact(null, note, listOf(row(today + one - now, true, factIndex))))
    }

    /** The number that stands for a hypothesis in the origin of a row, so that the hypothesis is never one of the facts. */
    private val hypothesis = -1

    /**
     * Answers the questions about regions that only the elimination can answer. A region with no record adds up to zero, but the
     * limits that tie the total of a region to the number of records may be missing on one side. For each question, the elimination
     * is asked whether the other facts allow even one record in the region. When the facts allow none, the total of the region is
     * zero, and the new fact names the facts behind that answer as its origin, so that the explanation of a clash names them too.
     */
    private fun addZeroFacts(tests: List<ZeroTest>, facts: MutableList<Fact>, index: LinkedHashMap<Atom, Int>, row: (Lin, Boolean, Int) -> Row) {
        for (test in tests) {
            branch.bounds?.stats?.let { it.zeroTests++ }
            val oneRecord = row(Lin(Kind.NUM, -Rational.ONE, mapOf(test.count to Rational.ONE)), false, hypothesis)
            val atoms = index.keys.toList()
            val solver = FourierMotzkin({ atoms[it].whole }, rowCap)
            val system = connectedTo(oneRecord, facts.flatMap { it.rows }) + oneRecord
            val outcome = try { solver.solve(system) } catch (rowCapReached: RowCapReached) { continue }
            if (outcome !is Infeasible) continue
            val core = try { minimise(solver, system, outcome.origin) } catch (rowCapReached: RowCapReached) { outcome.origin }
            val proof = core - hypothesis
            val factIndex = facts.size
            val rows = ArrayList<Row>()
            for (sumAtom in test.sums) {
                for (sign in listOf(Rational.ONE, -Rational.ONE)) {
                    val plainRow = row(Lin(Kind.NUM, Rational.ZERO, mapOf(sumAtom to sign)), false, factIndex)
                    rows.add(Row(plainRow.coefs, plainRow.const, plainRow.strict, plainRow.origin + proof))
                }
            }
            facts.add(Fact(null, "the other facts leave no room for any ${test.label}, and records that are not there add up to nothing", rows))
            branch.bounds?.stats?.let { it.eliminationZeros++ }
        }
    }

    /**
     * The rows that share an unknown with [start], directly or through other rows. A contradiction that involves [start] can use only these rows,
     * so the elimination for one question about a region does not need to read the rest of the facts.
     */
    private fun connectedTo(start: Row, rows: List<Row>): List<Row> {
        val reached = HashSet<Int>(start.coefs.keys)
        val taken = BooleanArray(rows.size)
        do {
            var changed = false
            for ((rowIndex, candidate) in rows.withIndex()) {
                if (taken[rowIndex] || candidate.coefs.isEmpty() || candidate.coefs.keys.none { it in reached }) continue
                taken[rowIndex] = true
                if (reached.addAll(candidate.coefs.keys)) changed = true
            }
        } while (changed)
        return rows.filterIndexed { rowIndex, _ -> taken[rowIndex] }
    }

    /**
     * Adds the facts of a closed branch: every count and sum is exactly what the records of the branch make it. The counts and sums that the new facts
     * introduce (a sum inside a derived field of an element) are closed as well, until no new count or sum is left.
     */
    private fun addClosedFacts(closure: Closure, facts: MutableList<Fact>, index: LinkedHashMap<Atom, Int>, row: (Lin, Boolean, Int) -> Row) {
        val closed = HashSet<Value>()
        do {
            var changed = false
            for (atom in index.keys.toList()) {
                val value = atom.value
                if ((value !is Count && value !is Sum) || !closed.add(value)) continue
                changed = true
                val (expression, note) = closure.expression(this, value, linearizer)
                val unknown = linearizer.lin(value) ?: continue
                val factIndex = facts.size
                facts.add(Fact(null, note, listOf(row(unknown - expression, false, factIndex), row(expression - unknown, false, factIndex))))
            }
        } while (changed)
        for ((expression, note) in closure.pins(index.keys.toList(), linearizer)) {
            val factIndex = facts.size
            facts.add(Fact(null, note, listOf(row(expression, false, factIndex), row(-expression, false, factIndex))))
        }
    }

    /** Shrinks the set of facts behind a contradiction by dropping each fact in turn and checking that the rest still clash. */
    private fun minimise(solver: FourierMotzkin, system: List<Row>, origin: Set<Int>): Set<Int> {
        var core = origin
        for (fact in origin.sorted()) {
            if (fact !in core) continue
            val keep = core - fact
            val trial = system.filter { row -> row.origin.all { it in keep } }
            val outcome = try { solver.solve(trial) } catch (rowCapReached: RowCapReached) { continue }
            if (outcome is Infeasible) core = outcome.origin
        }
        return core
    }

    // ── Explaining a contradiction ──────────────────────────────────────────

    /** Prints a derived value by its name, and remembers the definition so that the sentence can give the definition once. */
    private inner class DerivedNamer : Rewriter() {
        val definitions = LinkedHashMap<Field, Value>()

        override fun value(value: Value): Value {
            if (value is DerivedValue) {
                val shown = value.field.copy(derived = false)
                if (shown !in definitions) {
                    definitions[shown] = value.definition // Reserves the place, so that a definition that mentions itself ends.
                    definitions[shown] = this.value(value.definition)
                }
                return shown
            }
            return super.value(value)
        }
    }

    private fun explain(branchAnalysis: Analysis, core: Set<Int>): Clash {
        val facts = core.sorted().map { branchAnalysis.facts[it] }
        val shown = facts.filter { it.entry != null }.map { it.entry!! }.distinct()
        val notes = facts.mapNotNull { it.note }.distinct()
        facts.forEach { branch.involved.addAll(it.prohibitions) }
        simpleBounds(branchAnalysis, facts)?.let { return Clash(listOf(it)) }

        val namer = DerivedNamer()
        val parts = shown.map { entry ->
            val cond: Condition = namer.condition(entry.cond)
            "${branch.say(cond)}${branch.tail(entry)}"
        }
        val said = names(parts)
        val defined = namer.definitions.entries.joinToString(" and ") { (field, definition) -> "${branch.say(field)} = ${branch.say(definition)}" }
        val extras = listOfNotNull(
            if (notes.isNotEmpty()) "together with ${names(notes.map { "the fact that $it" })}" else null,
            if (defined.isNotEmpty()) "where $defined" else null,
        )
        val subject = (listOf(said) + extras).joinToString(", ")
        val unequal = facts.any { fact -> fact.entry != null && (fact.entry.cond as? Compare)?.op == CompareOp.NE }
        val ending = when {
            parts.size == 1 && notes.isEmpty() && unequal -> "cannot hold, because both sides are the same value"
            parts.size == 1 && notes.isEmpty() -> "cannot hold, because the comparison is false whatever the values are"
            unequal -> "cannot hold together, because a != needs its two sides to differ and the other comparisons force them to be equal"
            else -> "cannot hold together"
        }
        return Clash(listOf(if (extras.isEmpty()) "$subject $ending." else "$subject, $ending."))
    }

    /** The common case of one lower limit and one upper limit on a single value, which has a short sentence of its own. */
    private fun simpleBounds(branchAnalysis: Analysis, facts: List<Fact>): String? {
        if (facts.size != 2 || facts.any { it.entry == null || it.note != null || it.rows.size != 1 || it.rows[0].coefs.size != 1 }) return null
        val (firstRow, secondRow) = facts.map { it.rows[0] }
        val unknownIndex = firstRow.coefs.keys.single()
        if (secondRow.coefs.keys.single() != unknownIndex || firstRow.coefs.getValue(unknownIndex).signum() == secondRow.coefs.getValue(unknownIndex).signum()) return null
        val (low, high) = if (firstRow.coefs.getValue(unknownIndex).signum() > 0) firstRow to secondRow else secondRow to firstRow
        val lower = -low.const / low.coefs.getValue(unknownIndex)
        val upper = -high.const / high.coefs.getValue(unknownIndex)
        val room = lower < upper || (lower == upper && !low.strict && !high.strict)
        val whole = if (room && branchAnalysis.unknowns[unknownIndex].whole) ", and no whole number fits between the two" else ""
        val said = names(facts.map { "${branch.say(it.entry!!.cond)}${branch.tail(it.entry)}" })
        val unknown = branch.say(branchAnalysis.unknowns[unknownIndex].value)
        return "$said cannot both hold, because together they need $unknown to be " +
            "${if (low.strict) "above" else "at least"} ${lower.toPlain()} and ${if (high.strict) "below" else "at most"} ${upper.toPlain()}$whole."
    }

    private fun names(parts: List<String>): String = when (parts.size) {
        1 -> parts[0]
        2 -> "${parts[0]} and ${parts[1]}"
        else -> parts.dropLast(1).joinToString(", ") + ", and " + parts.last()
    }

    // ── Which atoms the tableau understands exactly ────────────────────────

    /**
     * Whether the tableau reasons about the comparison exactly. Both sides must be written with stored fields, derived
     * values whose definitions are written with stored fields, literals, `today`, `now`, sums and differences of those, and
     * multiplication by a number written in the condition. A comparison that involves a count, a sum of a collection, a
     * product of two values, a function call, or a derived value that could not be expanded still feeds the
     * elimination, because the clashes found with the comparison are sound, but hidden facts (such as how a count relates to
     * the records of the collection) could still make the branch impossible, so the comparison is not exact.
     */
    fun isExactCompare(comparison: Compare): Boolean {
        // Texts, words of an enumeration, and booleans are compared by the equality reasoning.
        equalities.exactness(comparison, negated = false)?.let { return it }
        if (isBoolean(comparison.left) || isBoolean(comparison.right)) return true
        val leftLin = linearizer.lin(comparison.left)
        val rightLin = linearizer.lin(comparison.right)
        if (leftLin != null && rightLin != null && leftLin.kind == rightLin.kind) {
            if ((leftLin.atoms + rightLin.atoms).any { !it.exact }) return false
            if (comparison.op == CompareOp.EQ || comparison.op == CompareOp.NE) {
                // Two values that might both be absent can be equal, and the tableau does not follow that.
                if (!isPresent(comparison.left) && !isPresent(comparison.right)) return false
            }
            return true
        }
        // A stored text compared for equality with a text literal.
        if (comparison.op == CompareOp.EQ || comparison.op == CompareOp.NE) {
            val left = plainValue(comparison.left)
            val right = plainValue(comparison.right)
            val (field, literal) = if (left is Field) left to right else right to left
            return literal is Literal && literal.kind == "text" && isStoredScalar(field)
        }
        return false
    }

    /** Whether the equality reasoning reads the comparison [comparison] that sits under a `not` exactly, which holds when both sides are certainly present. */
    fun isExactNegatedCompare(comparison: Compare): Boolean = equalities.exactness(comparison, negated = true) == true

    /** Whether the tableau reasons exactly about "the value is present" or "the value is absent". */
    fun isExactPresence(value: Value): Boolean = isStoredScalar(value)

    private fun isBoolean(value: Value) = value is Literal && value.kind == "boolean"

    companion object {
        const val DEFAULT_ROW_CAP = 2000

        /** The largest number of `!=` comparisons that are split into `<` and `>`. Each split can double the number of systems to solve. */
        const val MAX_SPLITS = 6

        private val ORDERED = setOf(CompareOp.LT, CompareOp.LE, CompareOp.GT, CompareOp.GE)
    }
}
