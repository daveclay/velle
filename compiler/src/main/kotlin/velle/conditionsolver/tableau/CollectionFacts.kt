package velle.conditionsolver.tableau

import velle.conditionsolver.conditions.And
import velle.conditionsolver.conditions.AtLeast
import velle.conditionsolver.conditions.AtMost
import velle.conditionsolver.conditions.AllOf
import velle.conditionsolver.conditions.Arithmetic
import velle.conditionsolver.conditions.Collection
import velle.conditionsolver.conditions.Compare
import velle.conditionsolver.conditions.CompareOp
import velle.conditionsolver.conditions.Condition
import velle.conditionsolver.conditions.Conditions
import velle.conditionsolver.conditions.Count
import velle.conditionsolver.conditions.DerivedValue
import velle.conditionsolver.conditions.Element
import velle.conditionsolver.conditions.Field
import velle.conditionsolver.conditions.Literal
import velle.conditionsolver.conditions.Not
import velle.conditionsolver.conditions.Placeholder
import velle.conditionsolver.conditions.Present
import velle.conditionsolver.conditions.RecordValue
import velle.conditionsolver.conditions.Rewriter
import velle.conditionsolver.conditions.Subject
import velle.conditionsolver.conditions.Sum
import velle.conditionsolver.conditions.Value
import velle.conditionsolver.conditions.mayBeAbsent
import velle.conditionsolver.conditions.negate
import velle.conditionsolver.conditions.unresolvedReasons
import java.math.BigDecimal

/*
 * Background facts about the collections that a comparison reads: how a count and a sum relate to the records that the
 * collection holds.
 *
 * This file is the one place where such facts are made. A fact about a count (the count is never negative, and the count meets the
 * "at least" and "at most" conditions of the branch) and a fact about a sum (the sum is bounded by the count, and by the
 * elements that the sketch already holds) are both added by [CollectionFacts.addTo]. A collection is named by the
 * structure of its [Collection] value, so two atoms over equal collections are about the same records.
 *
 * Facts that relate two collections of the same records with different filters, for example that a filtered
 * collection is a part of the unfiltered one, come from the regions that Regions.kt builds. [CollectionFacts.addTo]
 * asks the regions for their facts after the facts of this file, and the regions reuse [CollectionBounds] to ask
 * side questions about the records of one region.
 *
 * What the sum facts say. The tableau reads `sum(c, f)` as the total of `f` over the elements of `c`. An element whose
 * field `f` is absent contributes nothing to the total. (Neither the Velle parser nor the Model says what a sum does with
 * an absent value, so the tableau takes this reading, which is the usual one for adding up values that are present.)
 * The facts are used only to find contradictions. A branch that holds a sum never becomes `Possible` because of the
 * facts, because the tableau cannot show that records exist whose values add up to a chosen total.
 */

/**
 * A limit on a field of every element that a sum counts. [strict] says that the elements stay strictly inside the limit.
 * [prohibitions] holds the numbers of the prohibitions that the proof of the limit names, and [clamped] says that the
 * limit was moved to zero because an element may lack the field and then adds nothing.
 */
internal class Limit(val value: Rational, val strict: Boolean, val prohibitions: List<Int>, val clamped: Boolean = false)

/**
 * What is known about the field of every element that `sum(collection, field)` adds up: the field as a value written
 * about `this` (a derived field is already replaced by its definition), whether the field is certainly present, and the
 * [lower] and [upper] limits that were found. Either limit may be missing.
 */
internal class SumBounds(
    val field: String,
    val shape: String,
    val value: Value,
    val present: Boolean,
    val lower: Limit?,
    val upper: Limit?,
    val usesFilter: Boolean,
)

/**
 * Finds the limits on the field of the elements of a summed collection, by asking the tableau small side questions.
 *
 * For a collection of records of the shape E with a `where` condition, and a field `f`, the question for a lower limit `v`
 * is: "can a record of E that meets the parts of the `where` that read only the record's own fields have `f <= v`?" When
 * the tableau answers that no such record can exist, every element has `f > v`. The prohibitions that the tableau is using
 * apply to the record in the question, as they do everywhere else. A part of the `where` that is left out only makes the
 * question easier to answer yes, so an answer of "no" stays true for the real collection.
 *
 * The numbers that the questions try are the number literals that the prohibitions about E and the `where` compare with `f`,
 * and zero. The answers are remembered by shape, own-field filter parts, and field.
 *
 * A side question can itself read a sum, and answering that question would need more side questions. To end that chain,
 * the object answers no question while another question is being answered, which means that the nested sum gets no
 * limits. The result is a weaker set of facts, and never a false one.
 */
internal class CollectionBounds(
    private val conditions: Conditions,
    private val prohibitions: ProhibitionSet,
    private val ask: (shape: String, parts: List<Condition>) -> Verdict,
    /** The counters that the region questions add to. */
    val stats: RegionStats = RegionStats(),
) {
    private val cache = SumBoundsAnswers()
    private var asking = false

    /** The number of region side questions that the current question may still ask, and whether the questions asked now count against that number. */
    private var budget = REGION_BUDGET
    private var countingRegionQuestions = false
    private val emptiness = EmptyRegionAnswers()

    /** Called when a new main question starts, so that every question gets the same number of region side questions. */
    fun beginQuestion() { budget = REGION_BUDGET }

    /** Thrown inside a region side question when the question has used up its number of side questions. */
    private class BudgetExhausted : RuntimeException(null, null, false, false)

    /** The limits for `sum(collection, field)`, or null when the field is unknown or a side question is already being answered. */
    fun sumBounds(collection: Collection, field: String): SumBounds? {
        if (asking) return null
        val shape = collection.elementShape
        val parts = ownFieldParts(collection)
        val key = SumQuestion(shape, parts, field)
        if (cache.knows(key)) return cache.answerTo(key)
        asking = true
        try {
            return find(shape, parts, field, collection.where != null).also { cache.keep(key, it) }
        } finally {
            asking = false
        }
    }

    private fun find(shape: String, parts: List<Condition>, field: String, hasFilter: Boolean): SumBounds? {
        val info0 = runCatching { conditions.model.membersOf(shape)[field] }
        val info = runCatching { conditions.model.membersOf(shape)[field] }.getOrNull() ?: return null
        val member = Field(RecordValue(Subject(shape)), info.owner, field, info.type, info.derived != null)
        // Reading the field through the expansion replaces a derived field by its definition.
        val value = (conditions.expanded(Compare(CompareOp.GE, member, ZERO)) as? Compare)?.left ?: return null
        if (Linearizer().lin(value)?.kind != Kind.NUM) return null

        val present = !mayBeAbsent(value) || proves(shape, parts + Not(Present(value))) != null
        val numbers = candidates(shape, parts, field)
        var lower = lowerLimit(shape, parts, value, numbers)
        var upper = upperLimit(shape, parts, value, numbers)
        if (!present) {
            // An element without the field adds nothing, which is the same as adding zero.
            lower = lower?.let { if (it.value > Rational.ZERO || (it.value.isZero && it.strict)) Limit(Rational.ZERO, false, it.prohibitions, clamped = true) else it }
            upper = upper?.let { if (it.value < Rational.ZERO || (it.value.isZero && it.strict)) Limit(Rational.ZERO, false, it.prohibitions, clamped = true) else it }
        }
        return SumBounds(field, shape, value, present, lower, upper, usesFilter = hasFilter)
    }

    /** The numbers of the prohibitions that the proof names when the parts cannot all hold, or null when the tableau cannot prove that. */
    private fun proves(shape: String, parts: List<Condition>): List<Int>? {
        if (countingRegionQuestions) {
            if (budget <= 0) throw BudgetExhausted()
            budget--
            stats.sideQuestions++
        }
        return (ask(shape, parts) as? Verdict.Contradictory)?.prohibitions
    }

    /**
     * The numbers of the prohibitions that the proof names when no record of [shape] can meet all of [parts], or null when the
     * tableau cannot show that, or when no side question may be asked now. The parts are written about `this`. The answers are
     * remembered by shape and parts, except an answer that was cut short because the question ran out of side questions.
     */
    fun regionEmpty(shape: String, parts: List<Condition>): List<Int>? {
        if (asking) return null
        val key = RegionQuestion(shape, parts)
        if (emptiness.knows(key)) return emptiness.answerTo(key)
        asking = true
        countingRegionQuestions = true
        try {
            return proves(shape, parts).also { emptiness.keep(key, it); if (it != null) stats.emptyRegions++ }
        } catch (exception: BudgetExhausted) {
            stats.budgetHits++
            return null
        } finally {
            asking = false
            countingRegionQuestions = false
        }
    }

    /**
     * The limits on [field] for the records of [shape] that meet [parts] (written about `this`), found in the way that
     * [sumBounds] finds them for a collection. Null when a side question is being answered, or when the question ran out of side questions.
     */
    fun regionSumBounds(shape: String, parts: List<Condition>, field: String): SumBounds? {
        if (asking) return null
        val key = SumQuestion(shape, parts, field)
        if (cache.knows(key)) return cache.answerTo(key)
        asking = true
        countingRegionQuestions = true
        try {
            return find(shape, parts, field, parts.isNotEmpty()).also { cache.keep(key, it) }
        } catch (exception: BudgetExhausted) {
            stats.budgetHits++
            return null
        } finally {
            asking = false
            countingRegionQuestions = false
        }
    }

    /**
     * What a region side question may use of the `where` of [collection]. [positive] holds the parts of the `where` that read
     * only the element and the records that the element leads to, written about `this` in place of the element. A part that
     * reads another record (the record that the collection belongs to, an outer element, or `this` of an enclosing question) is
     * left out, which only makes the question easier to answer yes, so that an answer of "no" stays true. [negation] is the
     * condition that the element does not meet the `where`, and is null when any part was left out, because a record that fails
     * a left-out part may still meet every part that was kept.
     */
    class Readable(val positive: List<Condition>, val negation: Condition?)

    fun readable(collection: Collection): Readable {
        val where = collection.where ?: return Readable(emptyList(), null)
        val shape = collection.elementShape
        val parts = if (where is And) where.parts else listOf(where)
        val kept = parts.filter { part -> part.unresolvedReasons().isEmpty() && !readsOuterRecord(shape, part) }
        val aboutThis = object : Rewriter() {
            override fun value(value: Value): Value =
                if (value is RecordValue && value.record is Element && value.record.up == depth - 1) RecordValue(Subject(shape)) else super.value(value)
        }
        fun about(part: Condition) = aboutThis.collection(Collection(AllOf(shape), shape, part)).where!!
        val positive = kept.map { about(it) }
        val negation = if (kept.size == parts.size) negate(about(where)) else null
        return Readable(positive, negation)
    }

    /** Whether the part of a `where` over elements of [shape] reads a record that is not the element or a record that the part itself introduces. */
    private fun readsOuterRecord(shape: String, part: Condition): Boolean {
        var outer = false
        val finder = object : Rewriter() {
            override fun value(value: Value): Value {
                if (value is RecordValue) {
                    val record = value.record
                    if (record is Placeholder || record is Subject || (record is Element && record.up >= depth)) outer = true
                }
                return super.value(value)
            }
        }
        // Wrapping the part in a collection of its own puts the part one level deep, so that the element of the filter is `Element(0)`.
        finder.collection(Collection(AllOf(shape), shape, part))
        return outer
    }

    private fun lowerLimit(shape: String, parts: List<Condition>, value: Value, numbers: List<Literal>): Limit? {
        // The highest number is tried first, because a higher lower limit is stronger.
        for (literal in numbers.sortedByDescending { number(it) }) {
            proves(shape, parts + Compare(CompareOp.LE, value, literal))?.let { return Limit(number(literal), true, it) }
            proves(shape, parts + Compare(CompareOp.LT, value, literal))?.let { return Limit(number(literal), false, it) }
        }
        return null
    }

    private fun upperLimit(shape: String, parts: List<Condition>, value: Value, numbers: List<Literal>): Limit? {
        for (literal in numbers.sortedBy { number(it) }) {
            proves(shape, parts + Compare(CompareOp.GE, value, literal))?.let { return Limit(number(literal), true, it) }
            proves(shape, parts + Compare(CompareOp.GT, value, literal))?.let { return Limit(number(literal), false, it) }
        }
        return null
    }

    private fun number(literal: Literal) = Rational.of(BigDecimal(literal.text))

    /** Zero, and the number literals that a prohibition about [shape] or one of [parts] compares with the field [field]. */
    private fun candidates(shape: String, parts: List<Condition>, field: String): List<Literal> {
        val found = LinkedHashMap<Rational, Literal>()
        found[Rational.ZERO] = ZERO
        val reader = object : Rewriter() {
            override fun condition(condition: Condition): Condition {
                if (condition is Compare && (mentions(condition.left, field) || mentions(condition.right, field))) {
                    for (side in listOf(condition.left, condition.right)) {
                        if (side is Literal && side.kind in NUMBERS && runCatching { number(side) }.isSuccess) found.putIfAbsent(number(side), side)
                    }
                }
                return super.condition(condition)
            }
        }
        for (part in parts) reader.condition(part)
        for (prohibition in prohibitions.appliesTo(conditions.model, shape)) reader.condition(prohibition.negated)
        return found.values.take(MAX_NUMBERS)
    }

    private fun mentions(value: Value, field: String): Boolean = when (value) {
        is Field -> value.name == field
        is DerivedValue -> mentions(value.field, field)
        is Arithmetic -> mentions(value.left, field) || mentions(value.right, field)
        else -> false
    }

    /**
     * The parts of the `where` of [collection] that read only the fields of the element, written about `this` in place of
     * the element. A part that reads another record, a collection, a count, or a sum is left out.
     */
    private fun ownFieldParts(collection: Collection): List<Condition> {
        val where = collection.where ?: return emptyList()
        val shape = collection.elementShape
        val aboutThis = object : Rewriter() {
            override fun value(value: Value): Value =
                if (value is RecordValue && value.record is Element && value.record.up == depth - 1) RecordValue(Subject(shape)) else super.value(value)
        }
        val rewritten = aboutThis.collection(Collection(AllOf(shape), shape, where)).where ?: return emptyList()
        val parts = if (rewritten is And) rewritten.parts else listOf(rewritten)
        return parts.filter { readsBeyondOwnFields(it) == null }
    }

    private companion object {
        val ZERO = Literal("integer", "0")
        val NUMBERS = setOf("integer", "decimal")
        const val MAX_NUMBERS = 6

        /** The most region side questions that one main question may ask. */
        const val REGION_BUDGET = 400
    }
}

/** A side question about the field [field] of the records of [shape] that meet [parts]. */
private data class SumQuestion(val shape: String, val parts: List<Condition>, val field: String)

/** The limits found for each [SumQuestion] already asked. A question whose answer is null is still a question already asked. */
private class SumBoundsAnswers {
    private val boundsByQuestion = HashMap<SumQuestion, SumBounds?>()

    /** Whether [question] was asked before. */
    fun knows(question: SumQuestion): Boolean = question in boundsByQuestion

    /** The limits kept for [question], or null when the answer was null or the question was never asked. */
    fun answerTo(question: SumQuestion): SumBounds? = boundsByQuestion[question]

    /** Keeps [bounds] as the answer to [question]. */
    fun keep(question: SumQuestion, bounds: SumBounds?) {
        boundsByQuestion[question] = bounds
    }
}

/** A side question about whether any record of [shape] can meet every one of [parts]. */
private data class RegionQuestion(val shape: String, val parts: List<Condition>)

/**
 * The answer to each [RegionQuestion] already asked: the numbers of the prohibitions that show the region to be empty, or
 * null when the tableau could not show that. A question whose answer is null is still a question already asked.
 */
private class EmptyRegionAnswers {
    private val prohibitionsByQuestion = HashMap<RegionQuestion, List<Int>?>()

    /** Whether [question] was asked before. */
    fun knows(question: RegionQuestion): Boolean = question in prohibitionsByQuestion

    /** The answer kept for [question], or null when the answer was null or the question was never asked. */
    fun answerTo(question: RegionQuestion): List<Int>? = prohibitionsByQuestion[question]

    /** Keeps [prohibitions] as the answer to [question]. */
    fun keep(question: RegionQuestion, prohibitions: List<Int>?) {
        prohibitionsByQuestion[question] = prohibitions
    }
}

/** The elements that the sketch already holds for a collection: records that are counted, are different from each other, and meet the `where`. */
private class KnownElements(val nodes: List<Int>, val values: List<Value>, val cause: Entry?)

/**
 * Adds the background facts about counts and sums to the comparisons of one branch. The facts become rows for the
 * elimination, and each fact carries a note that the explanation of a clash prints.
 */
internal class CollectionFacts(
    private val branch: Branch,
    private val entries: List<Entry>,
    private val linearizer: Linearizer,
    /** Whether a value is certainly present in the branch. */
    private val isPresent: (Value) -> Boolean = { false },
    /** Whether to relate collections of the same records that have different filters. See Regions.kt. */
    private val useRegions: Boolean = true,
) {

    /**
     * Adds the facts about every count and sum among the atoms that [known] lists. A fact about a sum can introduce a
     * count that no comparison mentions, so the sum facts are made first, and then the count facts cover every count that
     * the rows now hold. The facts about regions come last. [row] turns a linear expression into a row of the system, and numbers the row as part of the fact [fact].
     * The function returns the questions about regions that only the elimination can answer, for [ValueAnalysis] to ask.
     */
    fun addTo(facts: MutableList<Fact>, known: () -> List<Atom>, row: (Lin, Boolean, Int) -> Row): List<ZeroTest> {
        sumFacts(facts, known().filter { it.value is Sum }, row)
        countFacts(facts, known(), row)
        if (!useRegions) return emptyList()
        return Regions(branch, entries, linearizer, isPresent).addTo(facts, known, row)
    }

    // ── Counts ──────────────────────────────────────────────────────────────

    private fun countFacts(facts: MutableList<Fact>, atoms: List<Atom>, row: (Lin, Boolean, Int) -> Row) {
        for (atom in atoms.filter { it.value is Count }) {
            val factNumber = facts.size
            facts.add(Fact(null, "a count is never negative", listOf(row(Lin(Kind.NUM, Rational.ZERO, mapOf(atom to Rational.ONE)), false, factNumber))))
        }
        for (entry in entries) {
            val (limitCount, collection, atLeast) = when (val condition = entry.cond) {
                is AtLeast -> Triple(condition.count, condition.collection, true)
                is AtMost -> Triple(condition.count, condition.collection, false)
                else -> continue
            }
            val atom = atoms.firstOrNull { it.value == Count(collection) } ?: continue
            val factNumber = facts.size
            val count = Lin(Kind.NUM, Rational.ZERO, mapOf(atom to Rational.ONE))
            val bound = Lin(Kind.NUM, Rational.of(limitCount), emptyMap())
            facts.add(Fact(entry, null, listOf(row(if (atLeast) count - bound else bound - count, false, factNumber))))
        }
    }

    // ── Sums ────────────────────────────────────────────────────────────────

    /**
     * For `S = sum(c, f)` with every counted element having `f >= lo`, the total is at least `lo` for each element, so
     * `S >= lo * count(c)`. The upper limit gives `S <= hi * count(c)`. The facts are not strict, even for a strict limit,
     * because an empty collection has the total zero. Strictness comes from the elements that the sketch holds: when `n`
     * different elements `e_1 ... e_n` of the collection are known, the other `count - n` elements each add at least `lo`,
     * so `S - f(e_1) - ... - f(e_n) >= lo * (count - n)`, and the comparisons that the branch holds about each `f(e_i)`
     * (a strict limit from a prohibition, for example) can make the whole total strict.
     */
    private fun sumFacts(facts: MutableList<Fact>, sums: List<Atom>, row: (Lin, Boolean, Int) -> Row) {
        val bounds = branch.bounds ?: return
        for (atom in sums) {
            val sum = atom.value as Sum
            val field = sum.field ?: continue
            val limits = bounds.sumBounds(sum.collection, field) ?: continue
            if (limits.lower == null && limits.upper == null) continue
            val total = linearizer.lin(sum) ?: continue
            val count = linearizer.lin(Count(sum.collection)) ?: continue
            val elements = if (limits.present) knownElements(sum.collection, limits) else null
            val totalText = branch.say(sum)
            val countText = branch.say(Count(sum.collection))

            fun add(limit: Limit, lower: Boolean) {
                val sign = if (lower) Rational.ONE else -Rational.ONE
                val reason = limitReason(limits, limit, lower)
                // lower: total - lo * count >= 0. upper: hi * count - total >= 0.
                val base = (total - count.scaled(limit.value)).scaled(sign)
                val op = if (lower) ">=" else "<="
                val factNumber = facts.size
                facts.add(Fact(null, "$totalText $op ${limit.value.toPlain()} * $countText, because $reason", listOf(row(base, false, factNumber)), limit.prohibitions))
                if (elements == null || elements.nodes.isEmpty()) return
                // Take the known elements out of both the total and the count.
                var rest = total
                for (elementValue in elements.values) rest -= linearizer.lin(elementValue) ?: return
                val others = count - Lin(Kind.NUM, Rational.of(elements.nodes.size.toLong()), emptyMap())
                val withElements = (rest - others.scaled(limit.value)).scaled(sign)
                val names = elements.nodes.joinToString(", ") { branch.nodes.getValue(it).name }
                val elementsFactNumber = facts.size
                facts.add(
                    Fact(
                        elements.cause,
                        "$totalText $op the ${limits.field} of $names plus ${limit.value.toPlain()} for each other record in the collection, because $reason",
                        listOf(row(withElements, false, elementsFactNumber)),
                        limit.prohibitions,
                    ),
                )
            }
            limits.lower?.let { add(it, lower = true) }
            limits.upper?.let { add(it, lower = false) }
        }
    }

    /**
     * The nodes of the sketch that are certainly elements of [collection]: members that meet the `where`, chosen so that
     * each one is known to be different from the others. Returns null when the collection has no source that the sketch can read.
     */
    private fun knownElements(collection: Collection, limits: SumBounds): KnownElements? {
        val source = branch.resolveSource(collection, create = false) ?: return null
        val chosen = ArrayList<Int>()
        for (member in branch.members(source)) {
            if (!branch.meets(source, member)) continue
            if (chosen.all { branch.isDistinct(it, member) }) chosen.add(member)
        }
        val values = chosen.map { branch.canonicalValue(Grounder(subject = branch.placeholder(it)).value(limits.value), create = false) }
        // A shape that differs from the collection's shape would read other fields, so the elements must be records of the same shape.
        if (chosen.any { branch.nodes.getValue(it).shape != source.elementShape }) return null
        return KnownElements(chosen, values, chosen.firstNotNullOfOrNull { branch.creatorOf(it) })
    }
}

/** The sentence that says why every element stays within [limit], naming the prohibitions or the filter that the proof used. */
internal fun limitReason(limits: SumBounds, limit: Limit, lower: Boolean): String {
    val op = when {
        lower && limit.strict -> ">"
        lower -> ">="
        limit.strict -> "<"
        else -> "<="
    }
    val source = when {
        limit.prohibitions.size == 1 -> " (prohibition ${limit.prohibitions.single()})"
        limit.prohibitions.isNotEmpty() -> " (prohibitions ${limit.prohibitions.dropLast(1).joinToString(", ")} and ${limit.prohibitions.last()})"
        limits.usesFilter -> " (from the filter of the collection)"
        else -> ""
    }
    val shown = limit.value.toPlain()
    val clamp = if (limit.clamped) ", and a ${limits.shape} without ${limits.field} adds nothing" else ""
    return "every ${limits.shape} has ${limits.field} $op $shown$source$clamp"
}
