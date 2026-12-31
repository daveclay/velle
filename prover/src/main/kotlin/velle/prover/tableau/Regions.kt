package velle.prover.tableau

import velle.prover.conditions.And
import velle.prover.conditions.AllOf
import velle.prover.conditions.Always
import velle.prover.conditions.AtLeast
import velle.prover.conditions.AtMost
import velle.prover.conditions.Collection
import velle.prover.conditions.Compare
import velle.prover.conditions.CompareOp
import velle.prover.conditions.Condition
import velle.prover.conditions.Count
import velle.prover.conditions.Defined
import velle.prover.conditions.Element
import velle.prover.conditions.RecordValue
import velle.prover.conditions.Literal
import velle.prover.conditions.Never
import velle.prover.conditions.Not
import velle.prover.conditions.Or
import velle.prover.conditions.Source
import velle.prover.conditions.Sum
import velle.prover.conditions.Value
import velle.prover.conditions.negate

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

    /** Adds the counters of [other] to these counters. The largest number of filters is the larger of the two. */
    fun add(other: RegionStats) {
        groups += other.groups; sideQuestions += other.sideQuestions; emptyRegions += other.emptyRegions; impliedEmptyRegions += other.impliedEmptyRegions
        fallbacks += other.fallbacks; budgetHits += other.budgetHits; rowCapHits += other.rowCapHits; memberFacts += other.memberFacts; eliminationZeros += other.eliminationZeros; zeroTests += other.zeroTests; buildNanos += other.buildNanos; zeroNanos += other.zeroNanos
        largestFilters = maxOf(largestFilters, other.largestFilters)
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
    private val branch: Branch,
    private val entries: List<Entry>,
    private val linearizer: Linearizer,
    private val isPresent: (Value) -> Boolean,
) {
    private val bounds = branch.bounds
    private val stats = bounds?.stats ?: RegionStats()

    private class Group(val whole: Collection) {
        val atoms = ArrayList<Atom>()
        val entries = ArrayList<Entry>()
    }

    private class Empty(val note: String, val constraints: List<Int>)

    /** The records that one group of counts and sums is over: the [source] of the records and the [elementShape] they have. */
    private data class GroupKey(val source: Source, val elementShape: String)

    /** One limit on a count that the branch holds: the [limit], the [collection] counted, and whether the count is [atLeast] the limit or at most the limit. */
    private data class CountLimit(val limit: Long, val collection: Collection, val atLeast: Boolean)

    /** One set of regions bounded below by a number of distinct known records: the [regions] and the [records] counted in them. */
    private data class BoundedRegions(val regions: Set<Int>, val records: Int)

    fun addTo(facts: MutableList<Fact>, known: () -> List<Atom>, row: (Lin, Boolean, Int) -> Row): List<ZeroTest> {
        if (bounds == null) return emptyList()
        val atoms = known().filter { it.value is Count || (it.value as? Sum)?.field != null }
        if (atoms.isEmpty()) return emptyList()
        val groups = LinkedHashMap<GroupKey, Group>()
        for (atom in atoms) {
            val resolved = branch.resolveSource(collectionOf(atom.value), create = false) ?: continue
            groups.getOrPut(GroupKey(resolved.source, resolved.elementShape)) { Group(resolved.copy(where = null)) }.atoms.add(atom)
        }
        for (entry in entries) {
            val collection = when (val cond = entry.cond) {
                is AtLeast -> cond.collection
                is AtMost -> cond.collection
                else -> continue
            }
            val resolved = branch.resolveSource(collection, create = false) ?: continue
            groups[GroupKey(resolved.source, resolved.elementShape)]?.entries?.add(entry)
        }
        val tests = ArrayList<ZeroTest>()
        var nextGroupId = 0
        val startNanos = System.nanoTime()
        for (group in groups.values) build(group, nextGroupId++, facts, row, tests)
        stats.buildNanos += System.nanoTime() - startNanos
        return tests
    }

    private fun collectionOf(value: Value): Collection = when (value) {
        is Count -> value.collection
        is Sum -> value.collection
        else -> error("not a count or a sum")
    }

    private fun filterOf(collection: Collection): Condition? = collection.where?.takeIf { it != Always }

    private fun partsOf(filter: Condition): Set<Condition> = if (filter is And) filter.parts.toSet() else setOf(filter)

    // ── One group ───────────────────────────────────────────────────────────

    private fun build(group: Group, groupId: Int, facts: MutableList<Fact>, row: (Lin, Boolean, Int) -> Row, tests: MutableList<ZeroTest>) {
        val bounds = bounds ?: return
        val whole = group.whole
        val shape = whole.elementShape
        val filters = LinkedHashMap<Condition, Int>()
        for (atom in group.atoms) filterOf(collectionOf(atom.value))?.let { filters.putIfAbsent(it, filters.size) }
        for (entry in group.entries) {
            val collection = when (val cond = entry.cond) { is AtLeast -> cond.collection; is AtMost -> cond.collection; else -> continue }
            filterOf(collection)?.let { filters.putIfAbsent(it, filters.size) }
        }
        val filterList = filters.keys.toList()
        val filterCount = filterList.size
        if (filterCount == 0) return
        val members = branch.members(whole)
        // One filtered atom alone says nothing about any other collection, unless the branch already holds records of the collection.
        if (group.atoms.size + group.entries.size < 2 && members.isEmpty()) return
        stats.groups++
        stats.largestFilters = maxOf(stats.largestFilters, filterCount)
        if (filterCount > MAX_FILTERS) {
            stats.fallbacks++
            fallback(group, facts, row)
            return
        }

        val wholeText = sayCollection(whole)
        fun filterText(filterIndex: Int) = labelOf(whole, filterList[filterIndex])
        val numberOfRegions = 1 shl filterCount
        fun meets(mask: Int, filterIndex: Int) = (mask shr filterIndex) and 1 == 1
        fun masksInside(filterIndex: Int?) = (0 until numberOfRegions).filter { filterIndex == null || meets(it, filterIndex) }
        fun describe(mask: Int): String {
            val parts = (0 until filterCount).map { if (meets(mask, it)) "meet ${filterText(it)}" else "do not meet ${filterText(it)}" }
            return "records of $wholeText that ${parts.joinToString(" and ")}"
        }
        val regionsText = if (filterCount == 1) "the records that meet ${filterText(0)} and the records that do not"
        else "the records that meet or fail each of the filters ${(0 until filterCount).joinToString("; ") { filterText(it) }}"

        fun term(atom: Atom, coefficient: Rational = Rational.ONE) = if (coefficient.isZero) Lin.constant(Kind.NUM, Rational.ZERO) else Lin.ofAtom(Kind.NUM, atom, coefficient)
        val zero = Lin.constant(Kind.NUM, Rational.ZERO)
        fun total(atoms: List<Atom>) = atoms.fold(zero) { sumSoFar, atom -> sumSoFar + term(atom) }
        fun fact(entry: Entry?, note: String?, constraints: List<Int> = emptyList(), rows: (Int) -> List<Row>) {
            val factIndex = facts.size
            facts.add(Fact(entry, note, rows(factIndex), constraints))
        }

        // Regions that the filters show to be empty, and regions that a side question shows to be empty.
        val empty = arrayOfNulls<Empty>(numberOfRegions)
        fun markImpliedEmpty(wideIndex: Int, narrowIndex: Int) {
            for (mask in 0 until numberOfRegions) {
                if (!meets(mask, wideIndex) || meets(mask, narrowIndex) || empty[mask] != null) continue
                empty[mask] = Empty("every record that meets ${filterText(wideIndex)} also meets ${filterText(narrowIndex)}, because the filter of the first holds every part of the filter of the second", emptyList())
                stats.impliedEmptyRegions++
            }
        }
        for ((firstFilter, firstIndex) in filters) for ((secondFilter, secondIndex) in filters) {
            if (firstIndex == secondIndex || !partsOf(firstFilter).containsAll(partsOf(secondFilter))) continue
            markImpliedEmpty(firstIndex, secondIndex)
        }
        val readable = filterList.map { bounds.readable(whole.copy(where = it)) }
        fun partsFor(mask: Int): List<Condition> {
            val parts = LinkedHashSet<Condition>()
            for (filterIndex in 0 until filterCount) {
                if (meets(mask, filterIndex)) parts.addAll(readable[filterIndex].positive) else readable[filterIndex].negation?.let { parts.add(it) }
            }
            return parts.sortedBy { it.toString() }
        }
        for (mask in 0 until numberOfRegions) {
            if (empty[mask] != null) continue
            val parts = partsFor(mask)
            if (parts.isEmpty()) continue
            val proof = bounds.regionEmpty(shape, parts) ?: continue
            empty[mask] = Empty("there are no ${describe(mask)}, because no $shape can meet those parts${constraintText(proof)}", proof)
        }

        // A region that is empty has no unknown. The fact that the region is empty has no row of its own, and every row that would have
        // counted the region names the fact in its origin instead, so that an explanation of a clash that used the row names the fact.
        val emptyFact = IntArray(numberOfRegions) { -1 }
        for (mask in 0 until numberOfRegions) {
            val emptyRegion = empty[mask] ?: continue
            emptyFact[mask] = facts.size
            facts.add(Fact(null, emptyRegion.note, emptyList(), emptyRegion.constraints))
        }
        fun emptyIn(masks: kotlin.collections.Collection<Int>): Set<Int> = masks.filter { emptyFact[it] >= 0 }.map { emptyFact[it] }.toSet()
        fun rowOf(lin: Lin, factIndex: Int, masks: kotlin.collections.Collection<Int>): Row {
            val baseRow = row(lin, false, factIndex)
            val extra = emptyIn(masks)
            return if (extra.isEmpty()) baseRow else Row(baseRow.coefs, baseRow.const, baseRow.strict, baseRow.origin + extra)
        }

        // The unknowns: one count per region, and one total per region for each summed field.
        val fields = group.atoms.mapNotNull { (it.value as? Sum)?.field }.distinct()
        val live = (0 until numberOfRegions).filter { empty[it] == null }
        val counts = arrayOfNulls<Atom>(numberOfRegions)
        for (mask in live) counts[mask] = Atom(Literal("region", "$groupId/$mask"), Kind.NUM, whole = true, exact = false)
        val totals = fields.associateWith { field ->
            arrayOfNulls<Atom>(numberOfRegions).also { regionTotals -> for (mask in live) regionTotals[mask] = Atom(Literal("region", "$groupId/$mask/$field"), Kind.NUM, whole = false, exact = false) }
        }

        // Each region holds a number of records that is not negative.
        fact(null, "the records of $wholeText fall into regions, $regionsText, and a region never holds a negative number of records") { factIndex ->
            live.map { row(term(counts[it]!!), false, factIndex) }
        }

        // Each count and sum is the total of the regions inside its filter.
        for (atom in group.atoms) {
            val collection = collectionOf(atom.value)
            val filterIndex = filterOf(collection)?.let { filters.getValue(it) }
            val inside = masksInside(filterIndex)
            val vars = inside.filter { it in live }.map { if (atom.value is Count) counts[it]!! else totals.getValue((atom.value as Sum).field!!)[it]!! }
            val where = if (filterIndex == null) "all the regions of $wholeText" else "the regions of $wholeText that meet ${filterText(filterIndex)}"
            val equal = term(atom) - total(vars)
            fact(null, "${branch.say(atom.value)} is the total of $where") { factIndex ->
                listOf(rowOf(equal, factIndex, inside), rowOf(-equal, factIndex, inside))
            }
        }

        // The counts that the branch limits with "at least" and "at most".
        for (entry in group.entries) {
            val (limit, collection, atLeast) = when (val cond = entry.cond) {
                is AtLeast -> CountLimit(cond.count, cond.collection, atLeast = true)
                is AtMost -> CountLimit(cond.count, cond.collection, atLeast = false)
                else -> continue
            }
            val bound = Lin.constant(Kind.NUM, Rational.of(limit))
            val inside = masksInside(filterOf(collection)?.let { filters.getValue(it) })
            val count = total(inside.filter { it in live }.map { counts[it]!! })
            val which = if (filterOf(collection) == null) "all the regions of $wholeText" else "the regions of $wholeText that meet ${filterText(filters.getValue(filterOf(collection)!!))}"
            fact(entry, "the number of records that the condition limits is the total of $which") { factIndex ->
                listOf(rowOf(if (atLeast) count - bound else bound - count, factIndex, inside))
            }
        }

        knownMembers(group, filterList, counts, live, emptyFact, regionsText, wholeText, facts, row)

        // Limits on each summed field inside each region that is not empty.
        fun addFieldLimits(field: String, mask: Int) {
            val limits = bounds.regionSumBounds(shape, partsFor(mask), field)
            val fieldTotal = totals.getValue(field)[mask]!!
            val recordCount = counts[mask]!!
            limits?.lower?.let { limit ->
                val reason = limitReason(limits, limit, lower = true)
                fact(null, "the total of $field over the ${describe(mask)} is at least ${limit.value.toPlain()} for each record, because $reason", limit.constraints) { factIndex ->
                    listOf(row(term(fieldTotal) - term(recordCount, limit.value), false, factIndex))
                }
            }
            limits?.upper?.let { limit ->
                val reason = limitReason(limits, limit, lower = false)
                fact(null, "the total of $field over the ${describe(mask)} is at most ${limit.value.toPlain()} for each record, because $reason", limit.constraints) { factIndex ->
                    listOf(row(term(recordCount, limit.value) - term(fieldTotal), false, factIndex))
                }
            }
            // Without a limit on both sides, a region with no records could still add up to something, so the elimination is asked.
            if ((limits?.lower == null || limits.upper == null) && tests.size < MAX_ZERO_TESTS) {
                tests.add(ZeroTest(recordCount, listOf(fieldTotal), describe(mask)))
            }
        }
        for (field in fields) for (mask in live) addFieldLimits(field, mask)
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
        group: Group,
        filterList: List<Condition>,
        counts: Array<Atom?>,
        live: List<Int>,
        emptyFact: IntArray,
        regionsText: String,
        wholeText: String,
        facts: MutableList<Fact>,
        row: (Lin, Boolean, Int) -> Row,
    ) {
        val whole = group.whole
        val members = branch.members(whole)
        if (members.isEmpty()) return
        val numberOfRegions = counts.size
        val allowed = HashMap<Int, Set<Int>>()
        for (memberId in members) allowed[memberId] = allowedRegions(whole, filterList, memberId, numberOfRegions)
        // The sets to bound: the regions of each record, and the unions of two such sets.
        val own = allowed.values.filter { it.isNotEmpty() }.toSet()
        val candidates = LinkedHashSet<Set<Int>>(own)
        for (firstSet in own) for (secondSet in own) if (candidates.size < MAX_MEMBER_SETS) candidates.add(firstSet + secondSet)
        val made = HashSet<BoundedRegions>()
        for (regionSet in candidates) {
            val inside = members.filter { allowed.getValue(it).isNotEmpty() && regionSet.containsAll(allowed.getValue(it)) }
            val chosen = ArrayList<Int>()
            for (memberId in inside) if (chosen.all { branch.isDistinct(it, memberId) }) chosen.add(memberId)
            if (chosen.isEmpty() || !made.add(BoundedRegions(regionSet, chosen.size))) continue
            val names = chosen.joinToString(", ") { branch.nodes.getValue(it).name }
            val sum = regionSet.filter { it in live }.fold(Lin.constant(Kind.NUM, Rational.ZERO)) { sumSoFar, mask -> sumSoFar + Lin.ofAtom(Kind.NUM, counts[mask]!!) }
            val lin = sum - Lin.constant(Kind.NUM, Rational.of(chosen.size.toLong()))
            val factIndex = facts.size
            val baseRow = row(lin, false, factIndex)
            val extra = regionSet.filter { emptyFact[it] >= 0 }.map { emptyFact[it] }
            val what = if (chosen.size == 1) "$names is a record of $wholeText" else "$names are different records of $wholeText"
            facts.add(
                Fact(
                    chosen.firstNotNullOfOrNull { branch.creatorOf(it) },
                    "$what, so the regions that ${if (chosen.size == 1) "the record" else "the records"} can lie in hold at least ${chosen.size} ${if (chosen.size == 1) "record" else "records"}, where the regions are $regionsText",
                    listOf(Row(baseRow.coefs, baseRow.const, baseRow.strict, baseRow.origin + extra)),
                ),
            )
            stats.memberFacts++
        }
    }

    /** The regions that the record [memberId] can lie in: those that agree with each filter that the branch decides for the record. */
    private fun allowedRegions(whole: Collection, filterList: List<Condition>, memberId: Int, numberOfRegions: Int): Set<Int> {
        var mustMeet = 0
        var mustFail = 0
        for ((filterIndex, filter) in filterList.withIndex()) {
            val cond = branch.instantiate(whole.copy(where = filter), memberId) ?: continue
            when (decide(memberId, cond)) {
                true -> mustMeet = mustMeet or (1 shl filterIndex)
                false -> mustFail = mustFail or (1 shl filterIndex)
                null -> {}
            }
        }
        return (0 until numberOfRegions).filter { (it and mustMeet) == mustMeet && (it and mustFail) == 0 }.toSet()
    }

    /** Whether the branch decides that [memberId] meets [condition]: true, false, or null when the branch leaves the question open. */
    private fun decide(memberId: Int, condition: Condition): Boolean? = when (condition) {
        Always -> true
        Never -> false
        is And -> {
            val parts = condition.parts.map { decide(memberId, it) }
            if (parts.any { it == false }) false else if (parts.all { it == true }) true else null
        }
        is Or -> {
            val parts = condition.parts.map { decide(memberId, it) }
            if (parts.any { it == true }) true else if (parts.all { it == false }) false else null
        }
        is Not -> decide(memberId, condition.inner)?.not()
        is Compare ->
            // A value that is present compares with itself in a way that does not depend on the value.
            if (condition.left == condition.right && isPresent(condition.left)) condition.op == CompareOp.EQ || condition.op == CompareOp.LE || condition.op == CompareOp.GE
            else atomDecision(memberId, condition)
        else -> atomDecision(memberId, condition)
    }

    private fun atomDecision(memberId: Int, condition: Condition): Boolean? = when {
        branch.holds(memberId, condition) -> true
        branch.holds(memberId, negate(condition)) -> false
        else -> null
    }

    // ── Too many filters ────────────────────────────────────────────────────

    /**
     * For a group with more filters than the cap, the regions would be too many. The group gets the facts that a filtered collection
     * is part of the whole collection instead: `count(c where p) <= count(c)`, and `sum(c where p, f) <= sum(c, f)` when no record of c
     * has a negative `f` (or `>=` when no record has a positive `f`).
     */
    private fun fallback(group: Group, facts: MutableList<Fact>, row: (Lin, Boolean, Int) -> Row) {
        val bounds = bounds ?: return
        val done = HashSet<Value>()
        for (atom in group.atoms) {
            val collection = collectionOf(atom.value)
            if (filterOf(collection) == null) continue
            val filteredValue = atom.value
            val wholeValue: Value = when (filteredValue) {
                is Count -> Count(group.whole)
                is Sum -> filteredValue.copy(collection = group.whole)
                else -> continue
            }
            if (!done.add(filteredValue)) continue
            val big = linearizer.lin(wholeValue) ?: continue
            val small = linearizer.lin(filteredValue) ?: continue
            val said = "${branch.say(filteredValue)} <= ${branch.say(wholeValue)}"
            if (filteredValue is Count) {
                var factIndex = facts.size
                facts.add(Fact(null, "a count is never negative", listOf(row(big, false, factIndex))))
                factIndex = facts.size
                facts.add(Fact(null, "$said, because every record in the filtered collection is in the whole collection", listOf(row(big - small, false, factIndex))))
                continue
            }
            val sum = filteredValue as Sum
            val limits = bounds.sumBounds(group.whole, sum.field ?: continue) ?: continue
            val lower = limits.lower
            val upper = limits.upper
            if (lower != null && lower.value.signum() >= 0) {
                val factIndex = facts.size
                facts.add(Fact(null, "$said, because every record in the whole collection adds nothing negative (${limitReason(limits, lower, lower = true)}) and the filtered collection is part of the whole collection", listOf(row(big - small, false, factIndex)), lower.constraints))
            } else if (upper != null && upper.value.signum() <= 0) {
                val factIndex = facts.size
                facts.add(Fact(null, "${branch.say(wholeValue)} <= ${branch.say(filteredValue)}, because every record in the whole collection adds nothing positive (${limitReason(limits, upper, lower = false)}) and the filtered collection is part of the whole collection", listOf(row(small - big, false, factIndex)), upper.constraints))
            }
        }
    }

    // ── Words ───────────────────────────────────────────────────────────────

    /** The filter in words: a refinement that the element is tested against is named, and any other part is printed. */
    private fun labelOf(whole: Collection, filter: Condition): String = when {
        filter is And -> filter.parts.joinToString(" and ") { labelOf(whole, it) }
        filter is Defined && (filter.record as? RecordValue)?.record is Element -> filter.name
        filter is Not && filter.inner is Defined && ((filter.inner as Defined).record as? RecordValue)?.record is Element -> "not ${(filter.inner as Defined).name}"
        else -> sayCollection(whole.copy(where = filter)).substringAfter(" where ").replace("#1.", "")
    }

    private fun sayCollection(collection: Collection): String = branch.say(Count(collection)).removePrefix("count(").removeSuffix(")")

    private companion object {
        /** The most different filters on one source that get regions. Above the cap, the group gets only the part-of-the-whole facts. */
        const val MAX_FILTERS = 6

        /** The most questions that the elimination answers about empty regions in one branch. */
        const val MAX_ZERO_TESTS = 12

        /** The most sets of regions that the records of the sketch give lower limits for, for one group. */
        const val MAX_MEMBER_SETS = 40
    }
}

/** The words " (constraint 3)" or " (constraints 1 and 3)" for a proof, or nothing when the proof names no constraint. */
internal fun constraintText(numbers: List<Int>): String = when {
    numbers.isEmpty() -> ""
    numbers.size == 1 -> " (constraint ${numbers.single()})"
    else -> " (constraints ${numbers.dropLast(1).joinToString(", ")} and ${numbers.last()})"
}
