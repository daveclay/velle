package velle.conditionsolver.tableau

import velle.conditionsolver.conditions.And
import velle.conditionsolver.conditions.AllOf
import velle.conditionsolver.conditions.Always
import velle.conditionsolver.conditions.AtLeast
import velle.conditionsolver.conditions.AtMost
import velle.conditionsolver.conditions.Collection
import velle.conditionsolver.conditions.Compare
import velle.conditionsolver.conditions.CompareOp
import velle.conditionsolver.conditions.Condition
import velle.conditionsolver.conditions.Count
import velle.conditionsolver.conditions.Defined
import velle.conditionsolver.conditions.Element
import velle.conditionsolver.conditions.RecordValue
import velle.conditionsolver.conditions.Literal
import velle.conditionsolver.conditions.Never
import velle.conditionsolver.conditions.Not
import velle.conditionsolver.conditions.Or
import velle.conditionsolver.conditions.Source
import velle.conditionsolver.conditions.Sum
import velle.conditionsolver.conditions.Value
import velle.conditionsolver.conditions.negate

/*
 * Regions: how counts and sums over the same records, with different filters, relate to each other.
 *
 * Take the records that one collection source leads to, for example every `Item` related to one `Owner`. A comparison may
 * count or sum those records under several filters: `count(items where ok)`, `count(items where amount > 5)`, and
 * `count(items)`. With k different filters, every record falls into one of 2^k regions, one for each way of meeting some of
 * the filters and failing the others. The facts that this file adds say:
 *
 * - Each region holds a whole number of records that is not negative.
 * - A count over the records is the total of the regions that meet the filter of the count. The count with no filter is the
 *   total of all the regions.
 * - A region is empty when a side question shows that no record of the shape can meet its combination of filters.
 * - A region that the branch already holds a record in is not empty, and the records that are known to be different give
 *   a lower limit for the total of the regions that they can lie in.
 * - Each region also holds a total for each summed field. The total is limited by the number of records in the region times the
 *   limits that a side question proves for the records of the region.
 *
 * Fourier-Motzkin elimination (see FourierMotzkin.kt) then removes the unknowns of the regions. What is left are the facts that
 * relate the counts and sums that the comparisons read. A subset fact (`count(c where p) <= count(c)`), a partition fact, and
 * a fact about filters that never overlap all follow without any special rule.
 *
 * Every fact is true of every real set of records, so the facts only remove branches that cannot hold. They never make a
 * branch possible. The facts are not added to a closed branch, which states each count and sum exactly.
 */

/** Counters that say how often the regions were used and where they stopped, over every question that one tableau has answered. */
class RegionStats {
    /** The groups of counts and sums over one source that had at least one filter and were turned into regions. */
    var groups = 0

    /** The largest number of different filters that one group held. */
    var largestFilters = 0

    /** The side questions that were asked about regions (the emptiness of a region, and the limits on a field inside a region). */
    var sideQuestions = 0

    /** The regions that a side question showed to be empty, and the regions that the filters themselves show to be empty. */
    var emptyRegions = 0
    var impliedEmptyRegions = 0

    /** The groups that had more filters than the cap allows, and so got only the facts that a filtered collection is part of the whole. */
    var fallbacks = 0

    /** The times that the questions about one main question ran out of region side questions. */
    var budgetHits = 0

    /** The times that the elimination went past the row limit with the region facts, so that the facts were left out. */
    var rowCapHits = 0

    /** The facts that came from records that the branch already holds, and the regions that the elimination showed to be empty. */
    var memberFacts = 0
    var eliminationZeros = 0

    /** The questions that the elimination was asked about empty regions. */
    var zeroTests = 0
    var buildNanos = 0L
    var zeroNanos = 0L

    /** Adds the counters of [o] to these counters. The largest number of filters is the larger of the two. */
    fun add(o: RegionStats) {
        groups += o.groups; sideQuestions += o.sideQuestions; emptyRegions += o.emptyRegions; impliedEmptyRegions += o.impliedEmptyRegions
        fallbacks += o.fallbacks; budgetHits += o.budgetHits; rowCapHits += o.rowCapHits; memberFacts += o.memberFacts; eliminationZeros += o.eliminationZeros; zeroTests += o.zeroTests; buildNanos += o.buildNanos; zeroNanos += o.zeroNanos
        largestFilters = maxOf(largestFilters, o.largestFilters)
    }

    /** The counters in one line. A group is counted each time that the group is built, so the same group in two branches counts twice. */
    fun line(): String =
        "regions built $groups times, largest number of filters $largestFilters, $sideQuestions side questions, $emptyRegions regions shown empty by a side question, " +
            "$impliedEmptyRegions empty because a filter repeats another, $memberFacts facts from known records, $eliminationZeros of $zeroTests regions shown empty by the elimination, " +
            "$fallbacks groups over the cap, $budgetHits question budgets used up, $rowCapHits row-cap hits, ${buildNanos / 1_000_000} ms building, ${zeroNanos / 1_000_000} ms asking the elimination"
}

/**
 * A question for the elimination: when the region counted by [count] holds no record, the region adds up to zero in each of
 * [sums]. The question is needed when the sum of the region has no limit on one side that ties the sum to the count.
 * [label] describes the region in words.
 */
internal class ZeroTest(val count: Atom, val sums: List<Atom>, val label: String)

/** The facts about regions for one branch. See the comment at the top of the file. */
internal class Regions(
    private val b: Branch,
    private val entries: List<Entry>,
    private val linearizer: Linearizer,
    private val isPresent: (Value) -> Boolean,
) {
    private val bounds = b.bounds
    private val stats = bounds?.stats ?: RegionStats()

    private class Group(val whole: Collection) {
        val atoms = ArrayList<Atom>()
        val entries = ArrayList<Entry>()
    }

    private class Empty(val note: String, val prohibitions: List<Int>)

    fun addTo(facts: MutableList<Fact>, known: () -> List<Atom>, row: (Lin, Boolean, Int) -> Row): List<ZeroTest> {
        if (bounds == null) return emptyList()
        val atoms = known().filter { it.value is Count || (it.value as? Sum)?.field != null }
        if (atoms.isEmpty()) return emptyList()
        val groups = LinkedHashMap<Pair<Source, String>, Group>()
        for (a in atoms) {
            val resolved = b.resolveSource(collectionOf(a.value), create = false) ?: continue
            groups.getOrPut(resolved.source to resolved.elementShape) { Group(resolved.copy(where = null)) }.atoms.add(a)
        }
        for (e in entries) {
            val c = when (val cond = e.cond) {
                is AtLeast -> cond.collection
                is AtMost -> cond.collection
                else -> continue
            }
            val resolved = b.resolveSource(c, create = false) ?: continue
            groups[resolved.source to resolved.elementShape]?.entries?.add(e)
        }
        val tests = ArrayList<ZeroTest>()
        var id = 0
        val t0 = System.nanoTime()
        for (g in groups.values) build(g, id++, facts, row, tests)
        stats.buildNanos += System.nanoTime() - t0
        return tests
    }

    private fun collectionOf(v: Value): Collection = when (v) {
        is Count -> v.collection
        is Sum -> v.collection
        else -> error("not a count or a sum")
    }

    private fun filterOf(c: Collection): Condition? = c.where?.takeIf { it != Always }

    private fun partsOf(p: Condition): Set<Condition> = if (p is And) p.parts.toSet() else setOf(p)

    // ── One group ───────────────────────────────────────────────────────────

    private fun build(g: Group, id: Int, facts: MutableList<Fact>, row: (Lin, Boolean, Int) -> Row, tests: MutableList<ZeroTest>) {
        val bounds = bounds ?: return
        val whole = g.whole
        val shape = whole.elementShape
        val filters = LinkedHashMap<Condition, Int>()
        for (a in g.atoms) filterOf(collectionOf(a.value))?.let { filters.putIfAbsent(it, filters.size) }
        for (e in g.entries) {
            val c = when (val cond = e.cond) { is AtLeast -> cond.collection; is AtMost -> cond.collection; else -> continue }
            filterOf(c)?.let { filters.putIfAbsent(it, filters.size) }
        }
        val list = filters.keys.toList()
        val k = list.size
        if (k == 0) return
        val members = b.members(whole)
        // One filtered atom alone says nothing about any other collection, unless the branch already holds records of the collection.
        if (g.atoms.size + g.entries.size < 2 && members.isEmpty()) return
        stats.groups++
        stats.largestFilters = maxOf(stats.largestFilters, k)
        if (k > MAX_FILTERS) {
            stats.fallbacks++
            fallback(g, facts, row)
            return
        }

        val wholeText = sayCollection(whole)
        fun filterText(i: Int) = labelOf(whole, list[i])
        val n = 1 shl k
        fun meets(m: Int, i: Int) = (m shr i) and 1 == 1
        fun masksInside(i: Int?) = (0 until n).filter { i == null || meets(it, i) }
        fun describe(m: Int): String {
            val parts = (0 until k).map { if (meets(m, it)) "meet ${filterText(it)}" else "do not meet ${filterText(it)}" }
            return "records of $wholeText that ${parts.joinToString(" and ")}"
        }
        val regionsText = if (k == 1) "the records that meet ${filterText(0)} and the records that do not"
        else "the records that meet or fail each of the filters ${(0 until k).joinToString("; ") { filterText(it) }}"

        fun term(a: Atom, c: Rational = Rational.ONE) = Lin(Kind.NUM, Rational.ZERO, if (c.isZero) emptyMap() else mapOf(a to c))
        val zero = Lin(Kind.NUM, Rational.ZERO, emptyMap())
        fun total(atoms: List<Atom>) = atoms.fold(zero) { acc, a -> acc + term(a) }
        fun fact(entry: Entry?, note: String?, prohibitions: List<Int> = emptyList(), rows: (Int) -> List<Row>) {
            val i = facts.size
            facts.add(Fact(entry, note, rows(i), prohibitions))
        }

        // Regions that the filters show to be empty, and regions that a side question shows to be empty.
        val empty = arrayOfNulls<Empty>(n)
        for ((f, fi) in filters) for ((g2, gi) in filters) {
            if (fi == gi || !partsOf(f).containsAll(partsOf(g2))) continue
            for (m in 0 until n) if (meets(m, fi) && !meets(m, gi) && empty[m] == null) {
                empty[m] = Empty("every record that meets ${filterText(fi)} also meets ${filterText(gi)}, because the filter of the first holds every part of the filter of the second", emptyList())
                stats.impliedEmptyRegions++
            }
        }
        val readable = list.map { bounds.readable(whole.copy(where = it)) }
        fun partsFor(m: Int): List<Condition> {
            val out = LinkedHashSet<Condition>()
            for (i in 0 until k) if (meets(m, i)) out.addAll(readable[i].positive) else readable[i].negation?.let { out.add(it) }
            return out.sortedBy { it.toString() }
        }
        for (m in 0 until n) {
            if (empty[m] != null) continue
            val parts = partsFor(m)
            if (parts.isEmpty()) continue
            val proof = bounds.regionEmpty(shape, parts) ?: continue
            empty[m] = Empty("there are no ${describe(m)}, because no $shape can meet those parts${prohibitionText(proof)}", proof)
        }

        // A region that is empty has no unknown. The fact that the region is empty has no row of its own, and every row that would have
        // counted the region names the fact in its origin instead, so that an explanation of a clash that used the row names the fact.
        val emptyFact = IntArray(n) { -1 }
        for (m in 0 until n) {
            val e = empty[m] ?: continue
            emptyFact[m] = facts.size
            facts.add(Fact(null, e.note, emptyList(), e.prohibitions))
        }
        fun emptyIn(masks: kotlin.collections.Collection<Int>): Set<Int> = masks.filter { emptyFact[it] >= 0 }.map { emptyFact[it] }.toSet()
        fun rowOf(lin: Lin, i: Int, masks: kotlin.collections.Collection<Int>): Row {
            val r = row(lin, false, i)
            val extra = emptyIn(masks)
            return if (extra.isEmpty()) r else Row(r.coefs, r.const, r.strict, r.origin + extra)
        }

        // The unknowns: one count per region, and one total per region for each summed field.
        val fields = g.atoms.mapNotNull { (it.value as? Sum)?.field }.distinct()
        val live = (0 until n).filter { empty[it] == null }
        val counts = arrayOfNulls<Atom>(n)
        for (m in live) counts[m] = Atom(Literal("region", "$id/$m"), Kind.NUM, whole = true, exact = false)
        val totals = fields.associateWith { f ->
            arrayOfNulls<Atom>(n).also { arr -> for (m in live) arr[m] = Atom(Literal("region", "$id/$m/$f"), Kind.NUM, whole = false, exact = false) }
        }

        // Each region holds a number of records that is not negative.
        fact(null, "the records of $wholeText fall into regions, $regionsText, and a region never holds a negative number of records") { i ->
            live.map { row(term(counts[it]!!), false, i) }
        }

        // Each count and sum is the total of the regions inside its filter.
        for (a in g.atoms) {
            val c = collectionOf(a.value)
            val fi = filterOf(c)?.let { filters.getValue(it) }
            val inside = masksInside(fi)
            val vars = inside.filter { it in live }.map { if (a.value is Count) counts[it]!! else totals.getValue((a.value as Sum).field!!)[it]!! }
            val where = if (fi == null) "all the regions of $wholeText" else "the regions of $wholeText that meet ${filterText(fi)}"
            val equal = term(a) - total(vars)
            fact(null, "${b.say(a.value)} is the total of $where") { i ->
                listOf(rowOf(equal, i, inside), rowOf(-equal, i, inside))
            }
        }

        // The counts that the branch limits with "at least" and "at most".
        for (e in g.entries) {
            val (limit, c, atLeast) = when (val cond = e.cond) {
                is AtLeast -> Triple(cond.count, cond.collection, true)
                is AtMost -> Triple(cond.count, cond.collection, false)
                else -> continue
            }
            val bound = Lin(Kind.NUM, Rational.of(limit), emptyMap())
            val inside = masksInside(filterOf(c)?.let { filters.getValue(it) })
            val count = total(inside.filter { it in live }.map { counts[it]!! })
            val which = if (filterOf(c) == null) "all the regions of $wholeText" else "the regions of $wholeText that meet ${filterText(filters.getValue(filterOf(c)!!))}"
            fact(e, "the number of records that the condition limits is the total of $which") { i ->
                listOf(rowOf(if (atLeast) count - bound else bound - count, i, inside))
            }
        }

        knownMembers(g, list, counts, live, emptyFact, regionsText, wholeText, facts, row)

        // Limits on each summed field inside each region that is not empty.
        for (f in fields) {
            for (m in live) {
                val limits = bounds.regionSumBounds(shape, partsFor(m), f)
                val s = totals.getValue(f)[m]!!
                val r = counts[m]!!
                if (limits != null) {
                    limits.lower?.let { lim ->
                        val reason = limitReason(limits, lim, lower = true)
                        fact(null, "the total of $f over the ${describe(m)} is at least ${lim.value.toPlain()} for each record, because $reason", lim.prohibitions) { i ->
                            listOf(row(term(s) - term(r, lim.value), false, i))
                        }
                    }
                    limits.upper?.let { lim ->
                        val reason = limitReason(limits, lim, lower = false)
                        fact(null, "the total of $f over the ${describe(m)} is at most ${lim.value.toPlain()} for each record, because $reason", lim.prohibitions) { i ->
                            listOf(row(term(r, lim.value) - term(s), false, i))
                        }
                    }
                }
                // Without a limit on both sides, a region with no records could still add up to something, so the elimination is asked.
                if ((limits?.lower == null || limits.upper == null) && tests.size < MAX_ZERO_TESTS) {
                    tests.add(ZeroTest(r, listOf(s), describe(m)))
                }
            }
        }
    }

    // ── Records that the branch already holds ───────────────────────────────

    /**
     * The records of the sketch that are certainly in the collection, and certainly different from each other, give a lower
     * limit on the regions that they can lie in. For each record, the regions that it can lie in are the combinations of filters
     * that agree with what the branch has decided about the record (a filter that the branch decides the record meets, a filter
     * that the branch decides the record does not meet, or a filter that the branch leaves open, which allows both). For a set S
     * of regions, the total of the regions in S is at least the number of different records whose own regions all lie in S.
     *
     * A filter that reads another record is decided only when the branch decides the filter. The branch decides a comparison of a value
     * with itself (a record meets `x.fillNumber <= this.fillNumber` when the record is `this`), and a comparison that the labels of
     * the branch already hold. The function never splits the branch, so a filter that the branch leaves open allows both sides.
     */
    private fun knownMembers(
        g: Group,
        list: List<Condition>,
        counts: Array<Atom?>,
        live: List<Int>,
        emptyFact: IntArray,
        regionsText: String,
        wholeText: String,
        facts: MutableList<Fact>,
        row: (Lin, Boolean, Int) -> Row,
    ) {
        val whole = g.whole
        val members = b.members(whole)
        if (members.isEmpty()) return
        val n = counts.size
        val allowed = HashMap<Int, Set<Int>>()
        for (y in members) {
            var mustMeet = 0
            var mustFail = 0
            for ((i, p) in list.withIndex()) {
                val cond = b.instantiate(whole.copy(where = p), y) ?: continue
                when (decide(y, cond)) {
                    true -> mustMeet = mustMeet or (1 shl i)
                    false -> mustFail = mustFail or (1 shl i)
                    null -> {}
                }
            }
            allowed[y] = (0 until n).filter { (it and mustMeet) == mustMeet && (it and mustFail) == 0 }.toSet()
        }
        // The sets to bound: the regions of each record, and the unions of two such sets.
        val own = allowed.values.filter { it.isNotEmpty() }.toSet()
        val candidates = LinkedHashSet<Set<Int>>(own)
        for (x in own) for (y in own) if (candidates.size < MAX_MEMBER_SETS) candidates.add(x + y)
        val made = HashSet<Pair<Set<Int>, Int>>()
        for (s in candidates) {
            val inside = members.filter { allowed.getValue(it).isNotEmpty() && s.containsAll(allowed.getValue(it)) }
            val chosen = ArrayList<Int>()
            for (y in inside) if (chosen.all { b.isDistinct(it, y) }) chosen.add(y)
            if (chosen.isEmpty() || !made.add(s to chosen.size)) continue
            val names = chosen.joinToString(", ") { b.nodes.getValue(it).name }
            val sum = s.filter { it in live }.fold(Lin(Kind.NUM, Rational.ZERO, emptyMap())) { acc, m -> acc + Lin(Kind.NUM, Rational.ZERO, mapOf(counts[m]!! to Rational.ONE)) }
            val lin = sum - Lin(Kind.NUM, Rational.of(chosen.size.toLong()), emptyMap())
            val i = facts.size
            val r = row(lin, false, i)
            val extra = s.filter { emptyFact[it] >= 0 }.map { emptyFact[it] }
            val what = if (chosen.size == 1) "$names is a record of $wholeText" else "$names are different records of $wholeText"
            facts.add(
                Fact(
                    chosen.firstNotNullOfOrNull { b.creatorOf(it) },
                    "$what, so the regions that ${if (chosen.size == 1) "the record" else "the records"} can lie in hold at least ${chosen.size} ${if (chosen.size == 1) "record" else "records"}, where the regions are $regionsText",
                    listOf(Row(r.coefs, r.const, r.strict, r.origin + extra)),
                ),
            )
            stats.memberFacts++
        }
    }

    /** Whether the branch decides that [y] meets [c]: true, false, or null when the branch leaves the question open. */
    private fun decide(y: Int, c: Condition): Boolean? = when (c) {
        Always -> true
        Never -> false
        is And -> {
            val parts = c.parts.map { decide(y, it) }
            if (parts.any { it == false }) false else if (parts.all { it == true }) true else null
        }
        is Or -> {
            val parts = c.parts.map { decide(y, it) }
            if (parts.any { it == true }) true else if (parts.all { it == false }) false else null
        }
        is Not -> decide(y, c.inner)?.not()
        is Compare ->
            // A value that is present compares with itself in a way that does not depend on the value.
            if (c.left == c.right && isPresent(c.left)) c.op == CompareOp.EQ || c.op == CompareOp.LE || c.op == CompareOp.GE
            else atomDecision(y, c)
        else -> atomDecision(y, c)
    }

    private fun atomDecision(y: Int, c: Condition): Boolean? = when {
        b.holds(y, c) -> true
        b.holds(y, negate(c)) -> false
        else -> null
    }

    // ── Too many filters ────────────────────────────────────────────────────

    /**
     * For a group with more filters than the cap, the regions would be too many. The group gets the facts that a filtered collection
     * is part of the whole collection instead: `count(c where p) <= count(c)`, and `sum(c where p, f) <= sum(c, f)` when no record of c
     * has a negative `f` (or `>=` when no record has a positive `f`).
     */
    private fun fallback(g: Group, facts: MutableList<Fact>, row: (Lin, Boolean, Int) -> Row) {
        val bounds = bounds ?: return
        val done = HashSet<Value>()
        for (a in g.atoms) {
            val c = collectionOf(a.value)
            if (filterOf(c) == null) continue
            val v = a.value
            val wholeValue: Value = when (v) {
                is Count -> Count(g.whole)
                is Sum -> Sum(g.whole, v.field)
                else -> continue
            }
            if (!done.add(v)) continue
            val big = linearizer.lin(wholeValue) ?: continue
            val small = linearizer.lin(v) ?: continue
            val said = "${b.say(v)} <= ${b.say(wholeValue)}"
            if (v is Count) {
                var i = facts.size
                facts.add(Fact(null, "a count is never negative", listOf(row(big, false, i))))
                i = facts.size
                facts.add(Fact(null, "$said, because every record in the filtered collection is in the whole collection", listOf(row(big - small, false, i))))
                continue
            }
            val sum = v as Sum
            val limits = bounds.sumBounds(g.whole, sum.field ?: continue) ?: continue
            val lower = limits.lower
            val upper = limits.upper
            if (lower != null && lower.value.signum() >= 0) {
                val i = facts.size
                facts.add(Fact(null, "$said, because every record in the whole collection adds nothing negative (${limitReason(limits, lower, lower = true)}) and the filtered collection is part of the whole collection", listOf(row(big - small, false, i)), lower.prohibitions))
            } else if (upper != null && upper.value.signum() <= 0) {
                val i = facts.size
                facts.add(Fact(null, "${b.say(wholeValue)} <= ${b.say(v)}, because every record in the whole collection adds nothing positive (${limitReason(limits, upper, lower = false)}) and the filtered collection is part of the whole collection", listOf(row(small - big, false, i)), upper.prohibitions))
            }
        }
    }

    // ── Words ───────────────────────────────────────────────────────────────

    /** The filter in words: a refinement that the element is tested against is named, and any other part is printed. */
    private fun labelOf(whole: Collection, p: Condition): String = when {
        p is And -> p.parts.joinToString(" and ") { labelOf(whole, it) }
        p is Defined && (p.record as? RecordValue)?.record is Element -> p.name
        p is Not && p.inner is Defined && ((p.inner as Defined).record as? RecordValue)?.record is Element -> "not ${(p.inner as Defined).name}"
        else -> sayCollection(whole.copy(where = p)).substringAfter(" where ").replace("#1.", "")
    }

    private fun sayCollection(c: Collection): String = b.say(Count(c)).removePrefix("count(").removeSuffix(")")

    private companion object {
        /** The most different filters on one source that get regions. Above the cap, the group gets only the part-of-the-whole facts. */
        const val MAX_FILTERS = 6

        /** The most questions that the elimination answers about empty regions in one branch. */
        const val MAX_ZERO_TESTS = 12

        /** The most sets of regions that the records of the sketch give lower limits for, for one group. */
        const val MAX_MEMBER_SETS = 40
    }
}

/** The words " (prohibition 3)" or " (prohibitions 1 and 3)" for a proof, or nothing when the proof names no prohibition. */
internal fun prohibitionText(numbers: List<Int>): String = when {
    numbers.isEmpty() -> ""
    numbers.size == 1 -> " (prohibition ${numbers.single()})"
    else -> " (prohibitions ${numbers.dropLast(1).joinToString(", ")} and ${numbers.last()})"
}
