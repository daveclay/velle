package conditionsolver.tableau

import conditionsolver.conditions.Arithmetic
import conditionsolver.conditions.AtLeast
import conditionsolver.conditions.AtMost
import conditionsolver.conditions.Call
import conditionsolver.conditions.Compare
import conditionsolver.conditions.CompareOp
import conditionsolver.conditions.Condition
import conditionsolver.conditions.Count
import conditionsolver.conditions.DerivedValue
import conditionsolver.conditions.Field
import conditionsolver.conditions.Literal
import conditionsolver.conditions.Not
import conditionsolver.conditions.Now
import conditionsolver.conditions.Today
import conditionsolver.conditions.Sum
import conditionsolver.conditions.Present
import conditionsolver.conditions.Rewriter
import conditionsolver.conditions.Value
import conditionsolver.conditions.mayBeAbsent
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
    private val b: Branch,
    private val rowCap: Int = DEFAULT_ROW_CAP,
    /** When given, the facts also say exactly what each count and sum is. See [Closure]. */
    private val closure: Closure? = null,
    /** Whether counts and sums over the same records with different filters are related through regions. See Regions.kt. A closed branch never uses regions. */
    private val useRegions: Boolean = true,
) {
    private val entries = b.entries().map { it.second }
    private val compares = entries.filter { it.cond is Compare }
    private val absents = entries.filter { (it.cond as? Not)?.inner is Present }
    private val linearizer = Linearizer(b.unitFacts)

    /** The reasoning about equality between texts, words, and booleans, which the linear reasoning does not read. See Equalities.kt. */
    val equalities: EqualityReasoning by lazy { EqualityReasoning(b, entries, ::isPresent) }

    /** The values that the atoms of the branch force to be present, each with the entries that show it. */
    private val knownPresent = LinkedHashMap<Value, List<Entry>>()

    init {
        // A positive ordered comparison, and an equality with a present value, can hold only when both sides are present.
        for (e in entries) (e.cond as? Present)?.let { markPresent(it.value, listOf(e)) }
        for (e in compares) {
            val c = e.cond as Compare
            if (c.op in ORDERED) { markPresent(c.left, listOf(e)); markPresent(c.right, listOf(e)) }
        }
        // An equality with a value that is present makes the other side present too. The step is repeated until nothing changes.
        do {
            var changed = false
            for (e in compares) {
                val c = e.cond as Compare
                if (c.op != CompareOp.EQ) continue
                for ((x, y) in listOf(c.left to c.right, c.right to c.left)) {
                    val why = presentBecause(x) ?: continue
                    if (!isPresent(y)) { markPresent(y, listOf(e) + why); changed = true }
                }
            }
        } while (changed)
    }

    private fun markPresent(v: Value, why: List<Entry>) {
        if (v in knownPresent) return
        knownPresent[v] = why
        // An arithmetic result is present only when every operand is present, and a derived value only when its definition is.
        if (v is Arithmetic) { markPresent(v.left, why); markPresent(v.right, why) }
        // A call is present only when every argument is present.
        if (v is Call) v.args.forEach { markPresent(it, why) }
        if (v is DerivedValue) markPresent(v.definition, why)
    }

    /** Whether the value is certainly present in this branch: a required value, a literal other than `none`, or a value that an atom forces to be present. */
    fun isPresent(v: Value): Boolean = presentBecause(v) != null

    private fun presentBecause(v: Value): List<Entry>? = when {
        !mayBeAbsent(v) -> emptyList()
        v is DerivedValue && v !in knownPresent -> presentBecause(v.definition)
        v in knownPresent -> knownPresent.getValue(v)
        else -> null
    }

    // ── The check ───────────────────────────────────────────────────────────

    /** Throws a [Clash] when the comparisons of the branch cannot all hold, and [LimitReached] when the elimination grows past the row limit. */
    fun check() {
        checkAbsent()
        equalities.check()
        ManyValues.clashOf(ManyValues.testsOf(entries)) { e -> "${b.say(e.cond)}${b.tail(e)}" }?.let { (sentence, used) -> throw Clash(listOf(sentence), used) }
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
    fun limitations(): List<String> {
        val a = analysis()
        if (a.contradiction != null) return emptyList()
        return buildList {
            if (!a.witness) {
                add(
                    if (a.unknowns.any { it.step != null }) "the comparisons can hold over fractions, but no ${valuesWithStep(a.unknowns)} that meet them all were found"
                    else "no values that meet all the comparisons were found",
                )
            }
            if (a.unchecked > 0) add("${a.unchecked} comparisons with != beyond the $MAX_SPLITS that the reasoning checks")
            equalities.limitation?.let { add(it) }
        }
    }

    /** The values of a witness for the facts, or null when no witness was found. Throws what [check] throws when the facts clash. */
    fun solution(): Map<Value, Rational>? {
        check()
        return analysis().values
    }

    /** Whether an atom of the branch says that the value is absent. */
    fun isAbsent(v: Value): Boolean = absents.any { ((it.cond as Not).inner as Present).value == v }

    /** Solves the facts of a closed branch and says whether values were found, and if not, why. */
    fun closedSolution(): ClosedSolution = try {
        check()
        val values = analysis().values
        if (values != null) ClosedSolution.Solved(values)
        else ClosedSolution.Unsolved(ClosingFailure.NO_WITNESS, limitations().firstOrNull() ?: "no values that meet all the comparisons were found")
    } catch (c: Clash) {
        ClosedSolution.Unsolved(ClosingFailure.INFEASIBLE, c.sentences.joinToString(" "))
    } catch (l: LimitReached) {
        ClosedSolution.Unsolved(ClosingFailure.LIMIT, l.message ?: "a limit was reached")
    } catch (c: CannotClose) {
        ClosedSolution.Unsolved(c.kind, c.message ?: "the collections could not be closed")
    }

    private var cached: Analysis? = null

    private fun analysis(): Analysis {
        cached?.let { return it }
        val regions = useRegions && closure == null
        val result = try {
            analyse(regions)
        } catch (c: RowCapReached) {
            if (!regions) throw LimitReached("checking the comparisons needed more than the limit of ${c.cap} inequalities", rowCap = true)
            // The facts about regions add unknowns. When the elimination cannot hold them, the branch is checked without those facts, which is sound.
            b.bounds?.stats?.let { it.rowCapHits++ }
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
        for (n in absents) {
            val v = ((n.cond as Not).inner as Present).value
            // A value that the type says is never absent (a required field, a count, a literal other than `none`) cannot be required to be absent.
            // No entry makes the value required: the type does, and the sentence says so.
            if (!mayBeAbsent(v)) {
                throw Clash(
                    listOf(
                        "${b.say(v)} must be absent${b.tail(n)}, but ${b.say(v)} cannot be absent, " +
                            "because its type does not allow an absent value, so the value is always present.",
                    ),
                )
            }
            val why = knownPresent[v] ?: continue
            val first = why.firstOrNull() ?: continue
            val also = why.drop(1)
            val reasons = (listOf(first) + also).distinct().joinToString(" and ") { "${b.say(it.cond)}${b.tail(it)}" }
            throw Clash(
                listOf(
                    "${b.say(v)} must be absent${b.tail(n)}, but $reasons must hold, " +
                        "and a comparison like that holds only when the value is present.",
                ),
            )
        }
    }

    // ── Building and solving the system ────────────────────────────────────

    private fun analyse(regions: Boolean): Analysis {
        val facts = ArrayList<Fact>()
        val index = LinkedHashMap<Atom, Int>()
        fun row(d: Lin, strict: Boolean, fact: Int): Row {
            val coefs = TreeMap<Int, Rational>()
            for ((a, c) in d.terms) coefs[index.getOrPut(a) { index.size }] = c
            return Row(coefs, d.const, strict, setOf(fact))
        }
        class Disequality(val fact: Int, val diff: Lin)
        val disequalities = ArrayList<Disequality>()

        // A comparison under `not` is the opposite comparison once both sides are known to be present, because then neither side can be absent.
        val negatedPresent = entries.mapNotNull { e ->
            ((e.cond as? Not)?.inner as? Compare)?.takeIf { isPresent(it.left) && isPresent(it.right) }?.let { e to it.copy(op = it.op.negated()) }
        }
        for ((e, c) in compares.map { it to (it.cond as Compare) } + negatedPresent) {
            val l = linearizer.lin(c.left) ?: continue
            val r = linearizer.lin(c.right) ?: continue
            if (l.kind != r.kind) continue
            val i = facts.size
            when (c.op) {
                CompareOp.LE -> facts.add(Fact(e, null, listOf(row(r - l, false, i))))
                CompareOp.LT -> facts.add(Fact(e, null, listOf(row(r - l, true, i))))
                CompareOp.GE -> facts.add(Fact(e, null, listOf(row(l - r, false, i))))
                CompareOp.GT -> facts.add(Fact(e, null, listOf(row(l - r, true, i))))
                CompareOp.EQ ->
                    // Two values that might both be absent can be equal to each other, so only a present side links them.
                    if (isPresent(c.left) || isPresent(c.right)) facts.add(Fact(e, null, listOf(row(l - r, false, i), row(r - l, false, i))))
                // A `!=` holds on an absent value, so the comparison is used only when both sides are present.
                CompareOp.NE -> if (isPresent(c.left) && isPresent(c.right)) {
                    facts.add(Fact(e, null, emptyList()))
                    disequalities.add(Disequality(i, l - r))
                }
            }
        }
        addClockFacts(facts, index, ::row)
        addTimeOfDayFacts(facts, index, ::row)
        // Background facts about the counts and sums that appear in the comparisons.
        val tests = CollectionFacts(b, entries, linearizer, ::isPresent, regions).addTo(facts, { index.keys.toList() }, ::row)
        val z0 = System.nanoTime()
        addZeroFacts(tests, facts, index, ::row)
        b.bounds?.stats?.let { it.zeroNanos += System.nanoTime() - z0 }

        // The rows for both sides of each `!=` are made before the unknowns are listed, because a `!=` may mention an unknown that nothing else does.
        val checked = disequalities.take(MAX_SPLITS)
        val splits = checked.map { d -> row(-d.diff, true, d.fact) to row(d.diff, true, d.fact) }
        // A count that only a `!=` mentions is an unknown now, so a closed branch can state the count exactly.
        if (closure != null) addClosedFacts(closure, facts, index, ::row)
        val unknowns = index.keys.toList()
        val solver = FourierMotzkin({ unknowns[it].step }, rowCap)
        val base = facts.flatMap { it.rows }
        val cores = HashSet<Int>()
        var witness = false
        var feasible = false
        var witnessValues: Map<Int, Rational>? = null

        // Each `!=` is split into `<` and `>`. The facts have a contradiction when every combination of choices has one.
        fun search(chosen: List<Row>, k: Int): Boolean {
            val system = base + chosen
            when (val outcome = solver.solve(system)) {
                is Infeasible -> { cores.addAll(minimise(solver, system, outcome.origin)); return false }
                is Feasible -> {
                    if (k == checked.size) {
                        feasible = true
                        if (outcome.witness != null) { witness = true; witnessValues = outcome.witness }
                        return outcome.witness != null
                    }
                    val (less, greater) = splits[k]
                    return search(chosen + less, k + 1) || search(chosen + greater, k + 1)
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
        var i = facts.size
        facts.add(Fact(null, note, listOf(row(now - today, false, i))))
        i = facts.size
        facts.add(Fact(null, note, listOf(row(today + one - now, true, i))))
    }

    /**
     * A time of day is at least 00:00 and before 24:00, as Velle's translation to Z3 states for every time that it reads. A time is counted
     * in days, so the unknown lies from 0 up to, and not including, 1.
     */
    private fun addTimeOfDayFacts(facts: MutableList<Fact>, index: LinkedHashMap<Atom, Int>, row: (Lin, Boolean, Int) -> Row) {
        val note = "a time of day is from 00:00 up to, and not including, 24:00"
        for (atom in index.keys.toList().filter { it.kind == Kind.TIME }) {
            val time = Lin(Kind.TIME, Rational.ZERO, mapOf(atom to Rational.ONE))
            var i = facts.size
            facts.add(Fact(null, note, listOf(row(time, false, i))))
            i = facts.size
            facts.add(Fact(null, note, listOf(row(Lin(Kind.TIME, Rational.ONE, emptyMap()) - time, true, i))))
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
        for (t in tests) {
            b.bounds?.stats?.let { it.zeroTests++ }
            val oneRecord = row(Lin(Kind.NUM, -Rational.ONE, mapOf(t.count to Rational.ONE)), false, hypothesis)
            val atoms = index.keys.toList()
            val solver = FourierMotzkin({ atoms[it].step }, rowCap)
            val system = connectedTo(oneRecord, facts.flatMap { it.rows }) + oneRecord
            val outcome = try { solver.solve(system) } catch (c: RowCapReached) { continue }
            if (outcome !is Infeasible) continue
            val core = try { minimise(solver, system, outcome.origin) } catch (c: RowCapReached) { outcome.origin }
            val proof = core - hypothesis
            val i = facts.size
            val rows = ArrayList<Row>()
            for (s in t.sums) {
                for (sign in listOf(Rational.ONE, -Rational.ONE)) {
                    val r = row(Lin(Kind.NUM, Rational.ZERO, mapOf(s to sign)), false, i)
                    rows.add(Row(r.coefs, r.const, r.strict, r.origin + proof))
                }
            }
            facts.add(Fact(null, "the other facts leave no room for any ${t.label}, and records that are not there add up to nothing", rows))
            b.bounds?.stats?.let { it.eliminationZeros++ }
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
            for ((i, r) in rows.withIndex()) {
                if (taken[i] || r.coefs.isEmpty() || r.coefs.keys.none { it in reached }) continue
                taken[i] = true
                if (reached.addAll(r.coefs.keys)) changed = true
            }
        } while (changed)
        return rows.filterIndexed { i, _ -> taken[i] }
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
                val v = atom.value
                if ((v !is Count && v !is Sum) || !closed.add(v)) continue
                changed = true
                val (expression, note) = closure.expression(this, v, linearizer)
                val unknown = linearizer.lin(v) ?: continue
                val i = facts.size
                facts.add(Fact(null, note, listOf(row(unknown - expression, false, i), row(expression - unknown, false, i))))
            }
        } while (changed)
        for ((expression, note) in closure.pins(index.keys.toList(), linearizer)) {
            val i = facts.size
            facts.add(Fact(null, note, listOf(row(expression, false, i), row(-expression, false, i))))
        }
    }

    /** Shrinks the set of facts behind a contradiction by dropping each fact in turn and checking that the rest still clash. */
    private fun minimise(solver: FourierMotzkin, system: List<Row>, origin: Set<Int>): Set<Int> {
        var core = origin
        for (fact in origin.sorted()) {
            if (fact !in core) continue
            val keep = core - fact
            val trial = system.filter { r -> r.origin.all { it in keep } }
            val outcome = try { solver.solve(trial) } catch (c: RowCapReached) { continue }
            if (outcome is Infeasible) core = outcome.origin
        }
        return core
    }

    // ── Explaining a contradiction ──────────────────────────────────────────

    /** Prints a derived value by its name, and remembers the definition so that the sentence can give the definition once. */
    private inner class DerivedNamer : Rewriter() {
        val definitions = LinkedHashMap<Field, Value>()

        override fun value(v: Value): Value {
            if (v is DerivedValue) {
                val shown = v.field.copy(derived = false)
                if (shown !in definitions) {
                    definitions[shown] = v.definition // Reserves the place, so that a definition that mentions itself ends.
                    definitions[shown] = value(v.definition)
                }
                return shown
            }
            return super.value(v)
        }
    }

    private fun explain(a: Analysis, core: Set<Int>): Clash {
        val facts = core.sorted().map { a.facts[it] }
        val shown = facts.filter { it.entry != null }.map { it.entry!! }.distinct()
        val notes = facts.mapNotNull { it.note }.distinct()
        facts.forEach { b.involved.addAll(it.constraints) }
        simpleBounds(a, facts)?.let { return Clash(listOf(it), shown) }

        val namer = DerivedNamer()
        val parts = shown.map {
            val cond: Condition = namer.condition(it.cond)
            "${b.say(cond)}${b.tail(it)}"
        }
        val defined = namer.definitions.entries.joinToString(" and ") { (f, d) -> "${b.say(f)} = ${b.say(d)}" }
        val factsOfTheNotes = if (notes.isEmpty()) null else names(notes.map { "the fact that $it" })
        // A clash among the notes alone has no comparison to name first, so the notes open the sentence.
        val opening = if (parts.isEmpty()) factsOfTheNotes else names(parts)
        val extras = listOfNotNull(
            if (parts.isNotEmpty() && factsOfTheNotes != null) "together with $factsOfTheNotes" else null,
            if (defined.isNotEmpty()) "where $defined" else null,
        )
        val subject = (listOfNotNull(opening) + extras).joinToString(", ")
        val unequal = facts.any { f -> f.entry != null && (f.entry.cond as? Compare)?.op == CompareOp.NE }
        val ending = when {
            parts.size == 1 && notes.isEmpty() && unequal -> "cannot hold, because both sides are the same value"
            parts.size == 1 && notes.isEmpty() -> "cannot hold, because the comparison is false whatever the values are"
            unequal -> "cannot hold together, because a != needs its two sides to differ and the other comparisons force them to be equal"
            else -> "cannot hold together"
        }
        return Clash(listOf(if (extras.isEmpty()) "$subject $ending." else "$subject, $ending."), shown.takeIf { extras.isEmpty() })
    }

    /** The common case of one lower limit and one upper limit on a single value, which has a short sentence of its own. */
    private fun simpleBounds(a: Analysis, facts: List<Fact>): String? {
        if (facts.size != 2 || facts.any { it.entry == null || it.note != null || it.rows.size != 1 || it.rows[0].coefs.size != 1 }) return null
        val (x, y) = facts.map { it.rows[0] }
        val v = x.coefs.keys.single()
        if (y.coefs.keys.single() != v || x.coefs.getValue(v).signum() == y.coefs.getValue(v).signum()) return null
        val (low, high) = if (x.coefs.getValue(v).signum() > 0) x to y else y to x
        val lower = -low.const / low.coefs.getValue(v)
        val upper = -high.const / high.coefs.getValue(v)
        val room = lower < upper || (lower == upper && !low.strict && !high.strict)
        val whole = when {
            !room -> ""
            a.unknowns[v].whole -> ", and no whole number fits between the two"
            a.unknowns[v].wholeSeconds -> ", and no whole number of seconds fits between the two"
            else -> ""
        }
        val said = names(facts.map { "${b.say(it.entry!!.cond)}${b.tail(it.entry)}" })
        val unknown = b.say(a.unknowns[v].value)
        return "$said cannot both hold, because together they need $unknown to be " +
            "${if (low.strict) "above" else "at least"} ${amount(a.unknowns[v], lower)} and ${if (high.strict) "below" else "at most"} ${amount(a.unknowns[v], upper)}$whole."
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
    fun isExactCompare(c: Compare): Boolean {
        // The tableau does not know what a function does, so a comparison that reads a call is never exact.
        if (readsCall(c)) return false
        // Texts, words of an enumeration, and booleans are compared by the equality reasoning.
        equalities.exactness(c, negated = false)?.let { return it }
        if (isBoolean(c.left) || isBoolean(c.right)) return true
        val l = linearizer.lin(c.left)
        val r = linearizer.lin(c.right)
        if (l != null && r != null && l.kind == r.kind) {
            if ((l.atoms + r.atoms).any { !it.exact }) return false
            if (c.op == CompareOp.EQ || c.op == CompareOp.NE) {
                // Two values that might both be absent can be equal, and the tableau does not follow that.
                if (!isPresent(c.left) && !isPresent(c.right)) return false
            }
            return true
        }
        // A stored text compared for equality with a text literal.
        if (c.op == CompareOp.EQ || c.op == CompareOp.NE) {
            val left = plainValue(c.left)
            val right = plainValue(c.right)
            val (field, lit) = if (left is Field) left to right else right to left
            return lit is Literal && lit.kind == "text" && isStoredScalar(field)
        }
        return false
    }

    /** Whether the equality reasoning reads the comparison [c] that sits under a `not` exactly, which holds when both sides are certainly present. */
    fun isExactNegatedCompare(c: Compare): Boolean = !readsCall(c) && equalities.exactness(c, negated = true) == true

    /** Whether the tableau reasons exactly about "the value is present" or "the value is absent". */
    fun isExactPresence(v: Value): Boolean = isStoredScalar(v)

    private fun readsCall(c: Compare) = readsUnknownCall(plainValue(c.left)) || readsUnknownCall(plainValue(c.right))

    /** Whether [v] is a call that the tableau does not know exactly. A unit call that the branch holds the fact of is known. */
    fun readsUnknownCall(v: Value) = v is Call && v !in b.unitFacts && v.manyField == null

    private fun isBoolean(v: Value) = v is Literal && v.kind == "boolean"

    companion object {
        const val DEFAULT_ROW_CAP = 2000

        /** The largest number of `!=` comparisons that are split into `<` and `>`. Each split can double the number of systems to solve. */
        const val MAX_SPLITS = 6

        private val ORDERED = setOf(CompareOp.LT, CompareOp.LE, CompareOp.GT, CompareOp.GE)
    }
}
