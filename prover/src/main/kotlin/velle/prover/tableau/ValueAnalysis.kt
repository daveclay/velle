package velle.prover.tableau

import velle.prover.conditions.Arithmetic
import velle.prover.conditions.AtLeast
import velle.prover.conditions.AtMost
import velle.prover.conditions.Call
import velle.prover.conditions.Compare
import velle.prover.conditions.CompareOp
import velle.prover.conditions.Condition
import velle.prover.conditions.Count
import velle.prover.conditions.DerivedValue
import velle.prover.conditions.Field
import velle.prover.conditions.Literal
import velle.prover.conditions.Not
import velle.prover.conditions.Now
import velle.prover.conditions.Today
import velle.prover.conditions.Sum
import velle.prover.conditions.Present
import velle.prover.conditions.Rewriter
import velle.prover.conditions.Value
import velle.prover.conditions.mayBeAbsent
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
 * [entry] of the branch that the fact depends on, and the numbers of the [constraints] that the fact was derived from.
 */
internal class Fact(val entry: Entry?, val note: String?, val rows: List<Row>, val constraints: List<Int> = emptyList())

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
    private val entries = branch.entries().map { nodeEntry -> nodeEntry.entry }
    private val compares = entries.filter { it.cond is Compare }
    private val absents = entries.filter { (it.cond as? Not)?.inner is Present }
    private val linearizer = Linearizer(branch.unitFacts)

    /** The reasoning about equality between texts, words, and booleans, which the linear reasoning does not read. See Equalities.kt. */
    val equalities: EqualityReasoning by lazy { EqualityReasoning(branch, entries, ::isPresent) }

    /** The values that the atoms of a branch force to be present, each kept with the entries that show it, in the order marked. */
    private class PresenceReasons {
        private val reasonsByValue = LinkedHashMap<Value, List<Entry>>()

        /** Whether [value] is marked present. */
        operator fun contains(value: Value): Boolean = value in reasonsByValue

        /** The entries that show [value] present, or null when the value is not marked present. */
        fun reasonsFor(value: Value): List<Entry>? = reasonsByValue[value]

        /** Marks [value] present, shown by the entries [why]. */
        fun mark(value: Value, why: List<Entry>) {
            reasonsByValue[value] = why
        }
    }

    /** The values that the atoms of the branch force to be present, each with the entries that show it. */
    private val knownPresent = PresenceReasons()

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
            for (entry in compares) if (spreadPresence(entry)) changed = true
        } while (changed)
    }

    /** The two sides of an equality, read one way round: the side that may be present already, and the other side. */
    private data class SidesOfEquality(val presentSide: Value, val otherSide: Value)

    /** When [entry] is an equality with one side present, marks the other side present. Whether a side was newly marked. */
    private fun spreadPresence(entry: Entry): Boolean {
        val comparison = entry.cond as Compare
        if (comparison.op != CompareOp.EQ) return false
        var changed = false
        for ((presentSide, otherSide) in listOf(SidesOfEquality(comparison.left, comparison.right), SidesOfEquality(comparison.right, comparison.left))) {
            val why = presentBecause(presentSide) ?: continue
            if (!isPresent(otherSide)) { markPresent(otherSide, listOf(entry) + why); changed = true }
        }
        return changed
    }

    private fun markPresent(value: Value, why: List<Entry>) {
        if (value in knownPresent) return
        knownPresent.mark(value, why)
        // An arithmetic result is present only when every operand is present, and a derived value only when its definition is.
        if (value is Arithmetic) { markPresent(value.left, why); markPresent(value.right, why) }
        // A call is present only when every argument is present.
        if (value is Call) value.args.forEach { markPresent(it, why) }
        if (value is DerivedValue) markPresent(value.definition, why)
    }

    /** Whether the value is certainly present in this branch: a required value, a literal other than `none`, or a value that an atom forces to be present. */
    fun isPresent(value: Value): Boolean = presentBecause(value) != null

    private fun presentBecause(value: Value): List<Entry>? = when {
        !mayBeAbsent(value) -> emptyList()
        value is DerivedValue && value !in knownPresent -> presentBecause(value.definition)
        value in knownPresent -> knownPresent.reasonsFor(value)
        else -> null
    }

    // ── The check ───────────────────────────────────────────────────────────

    /** Throws a [Clash] when the comparisons of the branch cannot all hold, and [LimitReached] when the elimination grows past the row limit. */
    fun check() {
        checkAbsent()
        equalities.check()
        ManyValues.clashOf(ManyValues.testsOf(entries)) { entry -> "${branch.say(entry.cond)}${branch.tail(entry)}" }?.let { clash -> throw clash }
        val core = analysis().contradiction ?: return
        throw explain(analysis(), core)
    }

    /** The values that the solver looks for, in words: whole numbers, whole seconds of a duration, or both, for the unknowns that have a step. */
    private fun valuesWithStep(unknowns: List<Atom>): String {
        val numbers = unknowns.any { it.whole }
        val seconds = unknowns.any { !it.whole && it.wholeSeconds }
        return when {
            numbers && seconds -> "whole-number and whole-second values"
            seconds -> "whole-second values"
            else -> "whole-number values"
        }
    }

    /**
     * The reasons why a branch without a clash still cannot be called possible: the comparisons might hold over fractional
     * values without any set of whole-number values being found, or the branch has more `!=` comparisons than the reasoning
     * checks. The list is empty when a set of values that meets every comparison was found.
     */
    fun limitations(): List<Limitation> {
        val analysis = analysis()
        if (analysis.contradiction != null) return emptyList()
        return buildList {
            if (!analysis.witness) add(noWitness(analysis.unknowns))
            if (analysis.unchecked > 0) add(Limitation(LimitationKind.TOO_MANY_DISEQUALITIES, "${analysis.unchecked} comparisons with != beyond the $MAX_SPLITS that the reasoning checks"))
            equalities.limitation?.let { said -> add(Limitation(LimitationKind.NO_VALUES, said)) }
        }
    }

    /** The limitation of a branch whose comparisons have no witness, by the kind of values that the solver looked for among [unknowns]. */
    private fun noWitness(unknowns: List<Atom>): Limitation {
        if (unknowns.none { unknown -> unknown.step != null }) return Limitation(LimitationKind.NO_VALUES, "no values that meet all the comparisons were found")
        val kind = if (unknowns.any { unknown -> unknown.whole }) LimitationKind.NO_WHOLE_NUMBER_VALUES else LimitationKind.NO_WHOLE_SECOND_VALUES
        return Limitation(kind, "the comparisons can hold over fractions, but no ${valuesWithStep(unknowns)} that meet them all were found")
    }

    /** The values of a witness for the facts, or null when no witness was found. Throws what [check] throws when the facts clash. */
    fun solution(): ChosenNumbers? {
        check()
        return analysis().values?.let { values -> ChosenNumbers(values) }
    }

    /** Whether an atom of the branch says that the value is absent. */
    fun isAbsent(value: Value): Boolean = absents.any { ((it.cond as Not).inner as Present).value == value }

    /** Solves the facts of a closed branch and says whether values were found, and if not, why. */
    fun closedSolution(): ClosedSolution = try {
        check()
        val values = analysis().values
        if (values != null) ClosedSolution.Solved(ChosenNumbers(values))
        else ClosedSolution.Unsolved(ClosingFailure.NO_WITNESS, limitations().firstOrNull()?.said ?: "no values that meet all the comparisons were found")
    } catch (clash: Clash) {
        ClosedSolution.Unsolved(ClosingFailure.INFEASIBLE, clash.sentences.joinToString(" "))
    } catch (limit: LimitReached) {
        ClosedSolution.Unsolved(ClosingFailure.LIMIT, limit.message ?: "a limit was reached")
    } catch (cannotClose: CannotClose) {
        ClosedSolution.Unsolved(cannotClose.kind, cannotClose.message ?: "the collections could not be closed")
    }

    private var cached: Analysis? = null

    private fun analysis(): Analysis {
        cached?.let { return it }
        val regions = useRegions && closure == null
        val result = try {
            analyse(regions)
        } catch (capReached: RowCapReached) {
            if (!regions) throw LimitReached("checking the comparisons needed more than the limit of ${capReached.cap} inequalities", rowCap = true)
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
            val absentValue = ((absentEntry.cond as Not).inner as Present).value
            // A value that the type says is never absent (a required field, a count, a literal other than `none`) cannot be required to be absent.
            // No entry makes the value required: the type does, and the sentence says so.
            if (!mayBeAbsent(absentValue)) {
                throw Clash(
                    listOf(
                        "${branch.say(absentValue)} must be absent${branch.tail(absentEntry)}, but ${branch.say(absentValue)} cannot be absent, " +
                            "because its type does not allow an absent value, so the value is always present.",
                    ),
                )
            }
            val why = knownPresent.reasonsFor(absentValue) ?: continue
            val first = why.firstOrNull() ?: continue
            val also = why.drop(1)
            val reasons = (listOf(first) + also).distinct().joinToString(" and ") { "${branch.say(it.cond)}${branch.tail(it)}" }
            throw Clash(
                listOf(
                    "${branch.say(absentValue)} must be absent${branch.tail(absentEntry)}, but $reasons must hold, " +
                        "and a comparison like that holds only when the value is present.",
                ),
            )
        }
    }

    // ── Building and solving the system ────────────────────────────────────

    /** A `!=` comparison: the number of its fact, and the difference of its two sides, which must not be zero. */
    private class Disequality(val fact: Int, val diff: Lin)

    /** One entry of the branch and the comparison that the entry is read as. */
    private data class ComparisonOfEntry(val entry: Entry, val comparison: Compare)

    /** The two rows that one `!=` is split into: the row for the [less] side and the row for the [greater] side. */
    private data class SplitDisequality(val less: Row, val greater: Row)

    private fun analyse(regions: Boolean): Analysis {
        val facts = ArrayList<Fact>()
        val index = LinkedHashMap<Atom, Int>()
        fun row(difference: Lin, strict: Boolean, fact: Int): Row {
            val coefs = TreeMap<Int, Rational>()
            for ((atom, coefficient) in difference.terms) coefs[index.getOrPut(atom) { index.size }] = coefficient
            return Row(coefs, difference.const, strict, setOf(fact))
        }
        val disequalities = ArrayList<Disequality>()

        // A comparison under `not` is the opposite comparison once both sides are known to be present, because then neither side can be absent.
        val negatedPresent = entries.mapNotNull { entry ->
            ((entry.cond as? Not)?.inner as? Compare)?.takeIf { isPresent(it.left) && isPresent(it.right) }?.let { ComparisonOfEntry(entry, it.copy(op = it.op.negated())) }
        }
        for ((entry, comparison) in compares.map { ComparisonOfEntry(it, it.cond as Compare) } + negatedPresent) addComparisonFact(entry, comparison, facts, disequalities, ::row)
        addClockFacts(facts, index, ::row)
        addTimeOfDayFacts(facts, index, ::row)
        // Background facts about the counts and sums that appear in the comparisons.
        val tests = CollectionFacts(branch, entries, linearizer, ::isPresent, regions).addTo(facts, { index.keys.toList() }, ::row)
        val zeroStartNanos = System.nanoTime()
        addZeroFacts(tests, facts, index, ::row)
        branch.bounds?.stats?.let { it.zeroNanos += System.nanoTime() - zeroStartNanos }

        // The rows for both sides of each `!=` are made before the unknowns are listed, because a `!=` may mention an unknown that nothing else does.
        val checked = disequalities.take(MAX_SPLITS)
        val splits = checked.map { disequality -> SplitDisequality(row(-disequality.diff, true, disequality.fact), row(disequality.diff, true, disequality.fact)) }
        // A count that only a `!=` mentions is an unknown now, so a closed branch can state the count exactly.
        if (closure != null) addClosedFacts(closure, facts, index, ::row)
        val unknowns = index.keys.toList()
        val solver = FourierMotzkin({ unknowns[it].step }, rowCap)
        val base = facts.flatMap { it.rows }
        val cores = HashSet<Int>()
        var witness = false
        var feasible = false
        var witnessValues: Map<Int, Rational>? = null

        /** Notes a system that meets every choice of every `!=`, and says whether the system has a witness. */
        fun recordFeasible(outcome: Feasible): Boolean {
            feasible = true
            if (outcome.witness != null) { witness = true; witnessValues = outcome.witness }
            return outcome.witness != null
        }

        // Each `!=` is split into `<` and `>`. The facts have a contradiction when every combination of choices has one.
        fun search(chosen: List<Row>, splitIndex: Int): Boolean {
            val system = base + chosen
            when (val outcome = solver.solve(system)) {
                is Infeasible -> { cores.addAll(minimise(solver, system, outcome.origin)); return false }
                is Feasible -> {
                    if (splitIndex == checked.size) return recordFeasible(outcome)
                    val (less, greater) = splits[splitIndex]
                    return search(chosen + less, splitIndex + 1) || search(chosen + greater, splitIndex + 1)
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

    /** Adds the fact of one comparison of the branch, and notes a `!=` whose two sides are present in [disequalities]. */
    private fun addComparisonFact(entry: Entry, comparison: Compare, facts: MutableList<Fact>, disequalities: MutableList<Disequality>, row: (Lin, Boolean, Int) -> Row) {
        val left = linearizer.lin(comparison.left) ?: return
        val right = linearizer.lin(comparison.right) ?: return
        if (left.kind != right.kind) return
        val factIndex = facts.size
        when (comparison.op) {
            CompareOp.LE -> facts.add(Fact(entry, null, listOf(row(right - left, false, factIndex))))
            CompareOp.LT -> facts.add(Fact(entry, null, listOf(row(right - left, true, factIndex))))
            CompareOp.GE -> facts.add(Fact(entry, null, listOf(row(left - right, false, factIndex))))
            CompareOp.GT -> facts.add(Fact(entry, null, listOf(row(left - right, true, factIndex))))
            CompareOp.EQ ->
                // Two values that might both be absent can be equal to each other, so only a present side links them.
                if (isPresent(comparison.left) || isPresent(comparison.right)) facts.add(Fact(entry, null, listOf(row(left - right, false, factIndex), row(right - left, false, factIndex))))
            // A `!=` holds on an absent value, so the comparison is used only when both sides are present.
            CompareOp.NE -> if (isPresent(comparison.left) && isPresent(comparison.right)) {
                facts.add(Fact(entry, null, emptyList()))
                disequalities.add(Disequality(factIndex, left - right))
            }
        }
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
        val one = Lin.constant(Kind.NUM, Rational.ONE)
        val note = "today is the day that now falls in"
        var factIndex = facts.size
        facts.add(Fact(null, note, listOf(row(now - today, false, factIndex))))
        factIndex = facts.size
        facts.add(Fact(null, note, listOf(row(today + one - now, true, factIndex))))
    }

    /**
     * A time of day is at least 00:00 and before 24:00, as Velle's translation to Z3 states for every time that it reads. A time is counted
     * in days, so the unknown lies from 0 up to, and not including, 1.
     */
    private fun addTimeOfDayFacts(facts: MutableList<Fact>, index: LinkedHashMap<Atom, Int>, row: (Lin, Boolean, Int) -> Row) {
        val note = "a time of day is from 00:00 up to, and not including, 24:00"
        for (atom in index.keys.toList().filter { it.kind == Kind.TIME }) {
            val time = Lin.ofAtom(Kind.TIME, atom)
            var factIndex = facts.size
            facts.add(Fact(null, note, listOf(row(time, false, factIndex))))
            factIndex = facts.size
            facts.add(Fact(null, note, listOf(row(Lin.constant(Kind.TIME, Rational.ONE) - time, true, factIndex))))
        }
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
            val oneRecord = row(Lin.ofAtom(Kind.NUM, test.count, amount = -Rational.ONE), false, hypothesis)
            val atoms = index.keys.toList()
            val solver = FourierMotzkin({ atoms[it].step }, rowCap)
            val system = connectedTo(oneRecord, facts.flatMap { it.rows }) + oneRecord
            val outcome = try { solver.solve(system) } catch (capReached: RowCapReached) { continue }
            if (outcome !is Infeasible) continue
            val core = try { minimise(solver, system, outcome.origin) } catch (capReached: RowCapReached) { outcome.origin }
            val proof = core - hypothesis
            val rows = zeroRows(test.sums, facts.size, proof, row)
            facts.add(Fact(null, "the other facts leave no room for any ${test.label}, and records that are not there add up to nothing", rows))
            branch.bounds?.stats?.let { it.eliminationZeros++ }
        }
    }

    /** The rows that say each of [sums] is zero, for the fact numbered [factIndex], each with [proof] added to its origin. */
    private fun zeroRows(sums: List<Atom>, factIndex: Int, proof: Set<Int>, row: (Lin, Boolean, Int) -> Row): List<Row> {
        val rows = ArrayList<Row>()
        for (sum in sums) {
            for (sign in listOf(Rational.ONE, -Rational.ONE)) {
                val baseRow = row(Lin.ofAtom(Kind.NUM, sum, sign), false, factIndex)
                rows.add(Row(baseRow.coefs, baseRow.const, baseRow.strict, baseRow.origin + proof))
            }
        }
        return rows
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
                val atomValue = atom.value
                if ((atomValue !is Count && atomValue !is Sum) || !closed.add(atomValue)) continue
                changed = true
                val (expression, note) = closure.expression(this, atomValue, linearizer)
                val unknown = linearizer.lin(atomValue) ?: continue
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
            val trial = system.filter { systemRow -> systemRow.origin.all { it in keep } }
            val outcome = try { solver.solve(trial) } catch (capReached: RowCapReached) { continue }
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
                    definitions[shown] = value(value.definition)
                }
                return shown
            }
            return super.value(value)
        }
    }

    private fun explain(analysis: Analysis, core: Set<Int>): Clash {
        val facts = core.sorted().map { analysis.facts[it] }
        val shown = facts.filter { it.entry != null }.map { it.entry!! }.distinct()
        val notes = facts.mapNotNull { it.note }.distinct()
        facts.forEach { branch.involved.addAll(it.constraints) }
        simpleBounds(analysis, facts)?.let { return Clash(listOf(it), shown) }

        val namer = DerivedNamer()
        val parts = shown.map {
            val cond: Condition = namer.condition(it.cond)
            "${branch.say(cond)}${branch.tail(it)}"
        }
        val defined = namer.definitions.entries.joinToString(" and ") { (field, definition) -> "${branch.say(field)} = ${branch.say(definition)}" }
        val factsOfTheNotes = if (notes.isEmpty()) null else names(notes.map { "the fact that $it" })
        // A clash among the notes alone has no comparison to name first, so the notes open the sentence.
        val opening = if (parts.isEmpty()) factsOfTheNotes else names(parts)
        val extras = listOfNotNull(
            if (parts.isNotEmpty() && factsOfTheNotes != null) "together with $factsOfTheNotes" else null,
            if (defined.isNotEmpty()) "where $defined" else null,
        )
        val subject = (listOfNotNull(opening) + extras).joinToString(", ")
        val unequal = facts.any { fact -> fact.entry != null && (fact.entry.cond as? Compare)?.op == CompareOp.NE }
        val ending = when {
            parts.size == 1 && notes.isEmpty() && unequal -> "cannot hold, because both sides are the same value"
            parts.size == 1 && notes.isEmpty() -> "cannot hold, because the comparison is false whatever the values are"
            unequal -> "cannot hold together, because a != needs its two sides to differ and the other comparisons force them to be equal"
            else -> "cannot hold together"
        }
        return Clash(listOf(if (extras.isEmpty()) "$subject $ending." else "$subject, $ending."), shown.takeIf { extras.isEmpty() })
    }

    /** The common case of one lower limit and one upper limit on a single value, which has a short sentence of its own. */
    private fun simpleBounds(analysis: Analysis, facts: List<Fact>): String? {
        if (facts.size != 2 || facts.any { it.entry == null || it.note != null || it.rows.size != 1 || it.rows[0].coefs.size != 1 }) return null
        val (firstRow, secondRow) = facts.map { it.rows[0] }
        val unknownIndex = firstRow.coefs.keys.single()
        if (secondRow.coefs.keys.single() != unknownIndex || firstRow.coefs.getValue(unknownIndex).signum() == secondRow.coefs.getValue(unknownIndex).signum()) return null
        val (low, high) = if (firstRow.coefs.getValue(unknownIndex).signum() > 0) firstRow to secondRow else secondRow to firstRow
        val lower = -low.const / low.coefs.getValue(unknownIndex)
        val upper = -high.const / high.coefs.getValue(unknownIndex)
        val room = lower < upper || (lower == upper && !low.strict && !high.strict)
        val whole = when {
            !room -> ""
            analysis.unknowns[unknownIndex].whole -> ", and no whole number fits between the two"
            analysis.unknowns[unknownIndex].wholeSeconds -> ", and no whole number of seconds fits between the two"
            else -> ""
        }
        val said = names(facts.map { "${branch.say(it.entry!!.cond)}${branch.tail(it.entry)}" })
        val unknown = branch.say(analysis.unknowns[unknownIndex].value)
        return "$said cannot both hold, because together they need $unknown to be " +
            "${if (low.strict) "above" else "at least"} ${amount(analysis.unknowns[unknownIndex], lower)} and ${if (high.strict) "below" else "at most"} ${amount(analysis.unknowns[unknownIndex], upper)}$whole."
    }

    /**
     * A limit on [unknown] in words. A duration is counted in days inside the reasoning, but is read in seconds. A time of day is counted
     * as a fraction of one day, but is read as a clock time when the limit falls on a whole nanosecond.
     */
    private fun amount(unknown: Atom, limit: Rational): String {
        if (unknown.kind == Kind.DURATION) return "${(limit / SECOND).toPlain()} seconds"
        if (unknown.kind == Kind.TIME) {
            val nanos = limit * Rational.of(NANOS_PER_DAY)
            if (nanos.isInteger && nanos >= Rational.ZERO && nanos < Rational.of(NANOS_PER_DAY)) {
                return "\"${java.time.LocalTime.ofNanoOfDay(nanos.toPlain().toLong())}\""
            }
        }
        return limit.toPlain()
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
        // The tableau does not know what a function does, so a comparison that reads a call is never exact.
        if (readsCall(comparison)) return false
        // Texts, words of an enumeration, and booleans are compared by the equality reasoning.
        equalities.exactness(comparison, negated = false)?.let { return it }
        if (isBoolean(comparison.left) || isBoolean(comparison.right)) return true
        val leftLin = linearizer.lin(comparison.left)
        val rightLin = linearizer.lin(comparison.right)
        val equality = comparison.op == CompareOp.EQ || comparison.op == CompareOp.NE
        if (leftLin != null && rightLin != null && leftLin.kind == rightLin.kind) {
            if ((leftLin.atoms + rightLin.atoms).any { !it.exact }) return false
            // Two values that might both be absent can be equal, and the tableau does not follow that.
            if (equality && !isPresent(comparison.left) && !isPresent(comparison.right)) return false
            return true
        }
        // A stored text compared for equality with a text literal.
        if (equality) {
            val left = plainValue(comparison.left)
            val right = plainValue(comparison.right)
            val (field, literal) = if (left is Field) left to right else right to left
            return literal is Literal && literal.kind == "text" && isStoredScalar(field)
        }
        return false
    }

    /** Whether the equality reasoning reads the comparison [comparison] that sits under a `not` exactly, which holds when both sides are certainly present. */
    fun isExactNegatedCompare(comparison: Compare): Boolean = !readsCall(comparison) && equalities.exactness(comparison, negated = true) == true

    /** Whether the tableau reasons exactly about "the value is present" or "the value is absent". */
    fun isExactPresence(value: Value): Boolean = isStoredScalar(value)

    private fun readsCall(comparison: Compare) = readsUnknownCall(plainValue(comparison.left)) || readsUnknownCall(plainValue(comparison.right))

    /** Whether [value] is a call that the tableau does not know exactly. A unit call that the branch holds the fact of is known. */
    fun readsUnknownCall(value: Value) = value is Call && value !in branch.unitFacts && value.manyField == null

    private fun isBoolean(value: Value) = value is Literal && value.kind == "boolean"

    companion object {
        const val DEFAULT_ROW_CAP = 2000

        /** The largest number of `!=` comparisons that are split into `<` and `>`. Each split can double the number of systems to solve. */
        const val MAX_SPLITS = 6

        private val ORDERED = setOf(CompareOp.LT, CompareOp.LE, CompareOp.GT, CompareOp.GE)
    }
}
