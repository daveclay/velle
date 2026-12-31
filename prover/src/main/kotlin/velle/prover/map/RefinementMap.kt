package velle.prover.map

import velle.prover.conditions.Always
import velle.prover.conditions.Conditions
import velle.prover.conditions.InRefinement
import velle.prover.conditions.Not
import velle.prover.conditions.RecordValue
import velle.prover.conditions.Subject
import velle.prover.tableau.ConstraintSet
import velle.prover.tableau.Moment
import velle.prover.tableau.ReasonCounts
import velle.prover.tableau.SkippedConstraint
import velle.prover.tableau.Tableau
import velle.prover.tableau.Verdict

/** What the tableau established about one question: a proof of impossibility, a sketch, or neither. */
enum class Fact { IMPOSSIBLE, SHOWN, NOT_SETTLED }

/**
 * The answer to one question, with the evidence that the report quotes. [constraints] holds the numbers of the
 * constraints that the proof names, when the answer is a proof that the tableau drew with constraints in use.
 */
data class Answer(
    val fact: Fact,
    val evidence: String,
    val constraints: List<Int> = emptyList(),
    val example: String? = null,
    /** The ids ([MapFact.id]) of the facts proven from the rules that the answer needs: no fact of the set can be left out and the question stays impossible. Empty for an answer that did not use facts. */
    val facts: List<Int> = emptyList(),
)

/** What a proven fact is: a bound on a stored number, or a constraint that several rules keep together. */
enum class FactKind(val word: String) { BOUND("bound"), INVARIANT("fact") }

/**
 * A fact that the rules keep, as the map used the fact. The tableau treats the fact like a constraint, so [id] is the number that a proof names
 * (1,000,000 and up for a bound, 2,000,000 and up for a fact about several rules). [text] is the fact written for a reader, and [source] holds the reasons of the proof by
 * induction: the rules that create or write the field for a bound, and the base and step of the proof for the other kind. [everyCommit] is true when the fact
 * holds between the commits of a transaction as well, and null for a bound, which always does.
 */
data class MapFact(val id: Int, val kind: FactKind, val text: String, val source: List<String>, val everyCommit: Boolean? = null)

/**
 * The answers for a pair when the facts that the rules keep are added to the constraints. Only an answer that the facts turned into a proof of impossibility
 * differs from the answer as written, because a fact can only remove possibilities. [facts] holds the ids of the facts that the stronger answers name.
 */
data class RuleAnswers(
    val both: Answer,
    val aNotB: Answer,
    val bNotA: Answer,
    val neither: Answer,
    val relationship: Relationship,
    val description: String,
    val facts: List<Int>,
)

/** How two refinements of the same base shape relate, as far as the tableau could settle. */
enum class Relationship(val label: String) {
    SAME("the same records"),
    A_IN_B_STRICTLY("A is always a B, strictly"),
    A_IN_B_POSSIBLY_SAME("A is always a B, possibly the same records"),
    B_IN_A_STRICTLY("B is always an A, strictly"),
    B_IN_A_POSSIBLY_SAME("B is always an A, possibly the same records"),
    SPLIT("split"),
    NEVER_OVERLAP("never overlap"),
    PARTLY_OVERLAP("partly overlap"),
    NOT_SETTLED("not settled");

    /** Whether the relationship says that one refinement is always a case of the other. */
    val isAlways: Boolean get() = this == A_IN_B_STRICTLY || this == A_IN_B_POSSIBLY_SAME || this == B_IN_A_STRICTLY || this == B_IN_A_POSSIBLY_SAME
    val isDisjoint: Boolean get() = this == SPLIT || this == NEVER_OVERLAP
}

/**
 * The four answers for the pair {[refinementA], [refinementB]}, the relationship that the answers prove, and a sentence that
 * describes the relationship. [both] asks for a record in A and B, [aNotB] for a record in A and outside B,
 * [bNotA] for the reverse, and [neither] for a record outside both.
 */
data class PairResult(
    val refinementA: String,
    val refinementB: String,
    val both: Answer,
    val aNotB: Answer,
    val bNotA: Answer,
    val neither: Answer,
    val relationship: Relationship,
    val description: String,
    /** The answers given the facts that the rules keep, or null when the facts change no answer of the pair. */
    val givenRules: RuleAnswers? = null,
) {
    /** The relationship that holds given the rules: the one as written unless the facts changed an answer. */
    val relationshipGivenRules: Relationship get() = givenRules?.relationship ?: relationship

    /** Whether the facts give the pair another relationship than the one as written. */
    val stronger: Boolean get() = givenRules != null && givenRules.relationship != relationship
}

/** A group of refinements that are proven to be the same records, shown as one entry of the hierarchy. */
data class HierarchyEntry(val members: List<String>) {
    val label: String get() = members.joinToString(" = ")
    val representative: String get() = members.first()
}

/** A link of the hierarchy from the representative [child] of an entry to the representative [parent] of an entry that it is always a case of. */
data class ParentLink(val child: String, val parent: String)

/**
 * The hierarchy of one base shape: each entry points at the entries that it is always a case of, after
 * transitive reduction. [parentLinks] holds one link from the representative of each entry to the representative of each of its parents.
 */
data class Hierarchy(val entries: List<HierarchyEntry>, val parentLinks: List<ParentLink>) {
    /** The representatives of the parents of the entry whose representative is [representative], in the order of the links. */
    fun parentsOf(representative: String): List<String> =
        parentLinks.filter { link -> link.child == representative }.map { link -> link.parent }

    /** The entries that have no parent. */
    val roots: List<HierarchyEntry> get() = entries.filter { parentsOf(it.representative).isEmpty() }

    fun children(entry: HierarchyEntry): List<HierarchyEntry> =
        entries.filter { entry.representative in parentsOf(it.representative) }

    fun entryOf(refinement: String): HierarchyEntry? = entries.firstOrNull { refinement in it.members }

    /** Whether the hierarchy has a direct edge from the entry holding [sub] to the entry holding [sup]. */
    fun hasEdge(sub: String, sup: String): Boolean {
        val subEntry = entryOf(sub) ?: return false
        val supEntry = entryOf(sup) ?: return false
        return supEntry.representative in parentsOf(subEntry.representative)
    }

    /** Every entry that [entry] is always a case of, directly or through other entries. */
    fun ancestors(entry: HierarchyEntry): Set<HierarchyEntry> {
        val out = linkedSetOf<HierarchyEntry>()
        fun walk(current: HierarchyEntry) {
            for (parentRepresentative in parentsOf(current.representative)) {
                val parent = entries.first { candidate -> candidate.representative == parentRepresentative }
                if (out.add(parent)) walk(parent)
            }
        }
        walk(entry)
        return out
    }
}

/** Everything that the map knows about one base shape. */
data class BaseMap(
    val base: String,
    val refinements: List<String>,
    val empty: List<EmptyRefinement>,
    val pairs: List<PairResult>,
    val hierarchy: Hierarchy,
    /** The refinements that are not empty as written, and that no record can be in given the facts that the rules keep. */
    val emptyGivenRules: List<EmptyRefinement> = emptyList(),
    /** The hierarchy that the relationships given the rules make, without the refinements of [emptyGivenRules]. Equal to [hierarchy] when the facts change nothing. */
    val hierarchyGivenRules: Hierarchy = hierarchy,
) {
    /** The pairs whose relationship the facts change. */
    val stronger: List<PairResult> get() = pairs.filter { it.stronger }
    fun count(relationship: Relationship) = pairs.count { it.relationship == relationship }
    val splits get() = count(Relationship.SPLIT)
    val neverOverlaps get() = count(Relationship.NEVER_OVERLAP)
    val same get() = count(Relationship.SAME)
    val always get() = pairs.count { it.relationship.isAlways }
    val partly get() = count(Relationship.PARTLY_OVERLAP)
    val notSettled get() = count(Relationship.NOT_SETTLED)
}

/** A refinement that no record can be in, with the tableau's explanation and the constraints that the explanation names. */
data class EmptyRefinement(val name: String, val explanation: String, val constraints: List<Int> = emptyList(), val facts: List<Int> = emptyList())

/** A base shape that no record can have at rest, because the constraints together forbid every record of the shape. */
data class EmptyShape(val name: String, val explanation: String, val constraints: List<Int>)

/**
 * How often the search met a limit while one map was built. [questions] is the number of questions that the tableau
 * answered, [nodeLimitQuestions] the number of questions in which some branch grew past the node limit, and
 * [couldNotTell] the number of questions that ended without an answer.
 */
data class LimitCounts(val questions: Int, val nodeLimitQuestions: Int, val couldNotTell: Int)

/**
 * What the closing step did while one map was built: the questions in which a finished branch read counts or sums ([tried]), the questions that
 * ended in a checked example ([succeeded]), the questions that did not, by reason ([failures]), the members that the examples added to
 * collections ([membersAdded]), the questions that stopped at a cap ([caps]), and the time that those questions took ([millis]).
 */
data class ClosingCounts(
    val tried: Int = 0,
    val succeeded: Int = 0,
    val failures: ReasonCounts = ReasonCounts(),
    val membersAdded: Int = 0,
    val caps: Int = 0,
    val millis: Long = 0,
    val exactChecked: Int = 0,
    val exactDisagreements: Int = 0,
    val exactUnchecked: Int = 0,
) {
    val failed: Int get() = failures.total
}

/** A refinement that the map leaves out because the refinement does not have exactly one base shape. */
data class SkippedRefinement(val name: String, val bases: Set<String>)

/**
 * The map of one spec. [millis] is the time that building the map took. [moment] is the moment for which the map was built,
 * [emptyShapes] lists the base shapes that no record can have, [skippedConstraints] lists the constraints that the tableau
 * did not use at the moment, and [limits] counts the questions that met a limit.
 */
data class SpecMap(
    val spec: String,
    val bases: List<BaseMap>,
    val skipped: List<SkippedRefinement>,
    val millis: Long,
    val moment: Moment = Moment.Anytime,
    val emptyShapes: List<EmptyShape> = emptyList(),
    val skippedConstraints: List<SkippedConstraint> = emptyList(),
    val limits: LimitCounts = LimitCounts(0, 0, 0),
    val closing: ClosingCounts = ClosingCounts(),
    /** Whether the map asked its questions a second time with the facts that the rules keep. */
    val usedFacts: Boolean = false,
    /** The facts that the rules keep, in the order of their ids, which the answers given the rules may use. Candidates that the proof could not prove are left out. */
    val facts: List<MapFact> = emptyList(),
    /** The number of candidate facts that the proof could not prove, which the map leaves out. */
    val unprovenFacts: Int = 0,
    /** The time that the search for facts took, in milliseconds (part of [millis]). */
    val factsMillis: Long = 0,
) {
    fun fact(id: Int): MapFact? = facts.firstOrNull { it.id == id }
    val strongerCount get() = bases.sumOf { it.stronger.size }
    val refinementCount get() = bases.sumOf { it.refinements.size + it.empty.size }
    val emptyCount get() = bases.sumOf { it.empty.size }
    val pairCount get() = bases.sumOf { it.pairs.size }
    fun count(relationship: Relationship) = bases.sumOf { it.count(relationship) }
    val splits get() = count(Relationship.SPLIT)
    val neverOverlaps get() = count(Relationship.NEVER_OVERLAP)
    val same get() = count(Relationship.SAME)
    val always get() = bases.sumOf { it.always }
    val partly get() = count(Relationship.PARTLY_OVERLAP)
    val notSettled get() = count(Relationship.NOT_SETTLED)
}

/**
 * Builds a map of how the refinements of a spec relate to each other. Every relationship that the map
 * states is proven by the tableau, or shown by one of the tableau's sketches. Everything else is reported as
 * not settled.
 */
object RefinementMap {
    private const val EVIDENCE_LIMIT = 220
    private const val EXAMPLE_LIMIT = 420

    /**
     * Builds the map for [conditions]. [spec] is the name that the reports use for the spec. With [useFacts] set (the default), the map also proves the
     * facts that the rules keep (the same search that the refusal report makes) and asks the questions a second time with the facts added to the constraints.
     * The answers as written stay the primary answers. The option has no effect when the tableau uses no constraints ([Moment.Anytime]).
     */
    fun build(conditions: Conditions, spec: String, tableau: Tableau = Tableau(conditions), useFacts: Boolean = true): SpecMap {
        val started = System.nanoTime()
        val factsOn = useFacts && tableau.moment != Moment.Anytime
        val rules = if (factsOn) RuleFacts.prove(conditions, tableau.moment) else null
        val before = tableau.stats.let { LimitCounts(it.questions, it.questionsThatHitTheNodeLimit, it.couldNotTell) }
        val closingBefore = closingCounts(tableau)
        val all = conditions.refinements
        val skipped = all.filter { it.bases.size != 1 }.map { SkippedRefinement(it.name, it.bases) }
        val byBase = all.filter { it.bases.size == 1 }.groupBy { it.bases.single() }
        val bases = byBase.map { (base, refinements) -> buildBase(conditions, tableau, base, refinements.map { it.name }, rules) }
        val emptyShapes = if (tableau.moment == Moment.Anytime) emptyList() else emptyShapes(conditions, tableau)
        val after = tableau.stats
        val limits = LimitCounts(
            after.questions - before.questions,
            after.questionsThatHitTheNodeLimit - before.nodeLimitQuestions,
            after.couldNotTell - before.couldNotTell,
        )
        return SpecMap(
            spec, bases, skipped, (System.nanoTime() - started) / 1_000_000,
            tableau.moment, emptyShapes, tableau.skippedConstraints, limits, closingCounts(tableau) - closingBefore,
            factsOn, rules?.facts.orEmpty(), rules?.unproven ?: 0, rules?.millis ?: 0,
        )
    }

    private fun closingCounts(tableau: Tableau): ClosingCounts = tableau.stats.let { stats ->
        ClosingCounts(
            stats.closingTried, stats.closingSucceeded, stats.closingFailures.counts(), stats.membersAdded, stats.closingCaps, stats.closingNanos / 1_000_000,
            stats.exactChecked, stats.exactDisagreements.size, stats.exactUnchecked.size,
        )
    }

    private operator fun ClosingCounts.minus(earlier: ClosingCounts) = ClosingCounts(
        tried - earlier.tried, succeeded - earlier.succeeded,
        failures - earlier.failures,
        membersAdded - earlier.membersAdded, caps - earlier.caps, millis - earlier.millis,
        exactChecked - earlier.exactChecked, exactDisagreements - earlier.exactDisagreements, exactUnchecked - earlier.exactUnchecked,
    )

    /** The shapes of the spec that cannot have a record at rest: the question is whether one record of the shape can exist at all. */
    private fun emptyShapes(conditions: Conditions, tableau: Tableau): List<EmptyShape> =
        conditions.model.shapes.keys.mapNotNull { name ->
            val verdict = try { tableau.canHold(name, Always) } catch (exception: Exception) { return@mapNotNull null }
            (verdict as? Verdict.Contradictory)?.let { EmptyShape(name, shorten(it.explanation.joinToString(" ")), it.constraints) }
        }

    private fun buildBase(conditions: Conditions, tableau: Tableau, base: String, names: List<String>, rules: RuleFacts?): BaseMap {
        val withFacts = rules?.tableau
        val subject = RecordValue(Subject(base))
        fun inside(name: String) = conditions.expanded(InRefinement(subject, name))
        fun outside(name: String) = conditions.expanded(Not(InRefinement(subject, name)))

        val empty = mutableListOf<EmptyRefinement>()
        val live = mutableListOf<String>()
        for (name in names) {
            val verdict = tableau.canHold(base, inside(name))
            if (verdict is Verdict.Contradictory) empty += EmptyRefinement(name, shorten(verdict.explanation.joinToString(" ")), verdict.constraints)
            else live += name
        }
        // A refinement that is not empty as written may be empty once the facts that the rules keep are known.
        val emptyGiven = mutableListOf<EmptyRefinement>()
        if (withFacts != null) for (name in live) {
            val verdict = withFacts.canHold(base, inside(name))
            if (verdict is Verdict.Contradictory) {
                val real = splitFacts(verdict.constraints).constraints
                emptyGiven += EmptyRefinement(name, shorten(verdict.explanation.joinToString(" ")), real, rules!!.neededFor(base, listOf(inside(name))))
            }
        }
        val goneGiven = emptyGiven.map { it.name }.toSet()
        val pairs = mutableListOf<PairResult>()
        for (firstIndex in live.indices) for (secondIndex in firstIndex + 1 until live.size) {
            val first = live[firstIndex]
            val second = live[secondIndex]
            val parts = listOf(
                listOf(inside(first), inside(second)),
                listOf(inside(first), outside(second)),
                listOf(inside(second), outside(first)),
                listOf(outside(first), outside(second)),
            )
            val written = parts.map { answer(tableau.canAllHold(base, it)) }
            val result = classify(first, second, written[0], written[1], written[2], written[3])
            // A refinement that the facts leave empty is listed on its own, and its pairs keep the answers as written.
            pairs += if (withFacts == null || first in goneGiven || second in goneGiven) result
            else withAnswersGivenRules(result, base, parts, written, withFacts, rules!!)
        }
        val given = pairs.filter { it.refinementA !in goneGiven && it.refinementB !in goneGiven }.map { pair -> pair.givenRules?.let { pair.copy(relationship = it.relationship, description = it.description) } ?: pair }
        val hierarchyGiven = if (pairs.none { it.stronger } && emptyGiven.isEmpty()) null else buildHierarchy(live - goneGiven, given)
        val hierarchy = buildHierarchy(live, pairs)
        return BaseMap(base, live, empty, pairs, hierarchy, emptyGiven, hierarchyGiven ?: hierarchy)
    }

    /**
     * [result] with the answers given the facts that the rules keep, when the facts change an answer, and [result] itself otherwise.
     * A fact can only remove possibilities, so only a question that was not proven impossible is asked again, and only a new proof of impossibility counts.
     */
    private fun withAnswersGivenRules(
        result: PairResult,
        base: String,
        parts: List<List<velle.prover.conditions.Condition>>,
        written: List<Answer>,
        withFacts: Tableau,
        rules: RuleFacts,
    ): PairResult {
        val given = parts.mapIndexed { index, part ->
            if (written[index].fact == Fact.IMPOSSIBLE) written[index]
            else answer(withFacts.canAllHold(base, part)).takeIf { it.fact == Fact.IMPOSSIBLE }?.let { it.copy(facts = rules.neededFor(base, part)) } ?: written[index]
        }
        if (given == written) return result
        val stronger = classify(result.refinementA, result.refinementB, given[0], given[1], given[2], given[3])
        val used = given.flatMap { it.facts }.distinct().sorted()
        return result.copy(givenRules = RuleAnswers(given[0], given[1], given[2], given[3], stronger.relationship, stronger.description, used))
    }

    /** Splits the numbers that a proof names into the numbers of constraints and the ids of facts. */
    /** The numbers a proof names, split into the numbers of the spec's [constraints] and the ids of the proven [facts] it used. */
    private data class SplitNumbers(val constraints: List<Int>, val facts: List<Int>)

    private fun splitFacts(numbers: List<Int>): SplitNumbers =
        SplitNumbers(numbers.filter { it < ConstraintSet.BOUND_INDEX_BASE }, numbers.filter { it >= ConstraintSet.BOUND_INDEX_BASE }.distinct().sorted())

    private fun answer(verdict: Verdict): Answer = when (verdict) {
        is Verdict.Contradictory -> splitFacts(verdict.constraints).let { (real, used) -> Answer(Fact.IMPOSSIBLE, shorten(verdict.explanation.joinToString(" ")), real, facts = used) }
        is Verdict.Possible -> Answer(
            Fact.SHOWN,
            "${if (verdict.sketch.example != null) "a checked example" else "a sketch"} of ${recordsWord(verdict.sketch.nodes.size)} (${verdict.sketch.nodes.joinToString(", ") { it.shape }})",
            example = verdict.sketch.example?.let { shorten(it.toString().lines().joinToString("; "), EXAMPLE_LIMIT) },
        )
        is Verdict.NoClashFound -> Answer(Fact.NOT_SETTLED, "no clash found, but the tableau did not reason about: ${shorten(verdict.opaque.joinToString("; "))}")
        is Verdict.CouldNotTell -> Answer(Fact.NOT_SETTLED, "the tableau could not tell: ${verdict.why}")
    }

    private fun article(word: String) = if (word.first().lowercaseChar() in "aeiou") "an" else "a"

    private fun recordsWord(count: Int) = if (count == 1) "1 record" else "$count records"

    internal fun shorten(text: String, limit: Int = EVIDENCE_LIMIT): String {
        val flat = text.replace(Regex("\\s+"), " ").trim()
        return if (flat.length <= limit) flat else flat.take(limit - 3).trimEnd() + "..."
    }

    /** Applies the classification rules, in order, to the four answers for the pair {[first], [second]}. */
    internal fun classify(first: String, second: String, both: Answer, aNotB: Answer, bNotA: Answer, neither: Answer): PairResult {
        fun impossible(answer: Answer) = answer.fact == Fact.IMPOSSIBLE
        fun shown(answer: Answer) = answer.fact == Fact.SHOWN
        val relationship: Relationship
        val description: String
        when {
            impossible(aNotB) && impossible(bNotA) -> {
                relationship = Relationship.SAME
                description = "$first and $second are the same records."
            }
            impossible(aNotB) -> {
                relationship = if (shown(bNotA)) Relationship.A_IN_B_STRICTLY else Relationship.A_IN_B_POSSIBLY_SAME
                description = alwaysSentence(first, second, shown(bNotA))
            }
            impossible(bNotA) -> {
                relationship = if (shown(aNotB)) Relationship.B_IN_A_STRICTLY else Relationship.B_IN_A_POSSIBLY_SAME
                description = alwaysSentence(second, first, shown(aNotB))
            }
            impossible(both) -> {
                relationship = if (impossible(neither)) Relationship.SPLIT else Relationship.NEVER_OVERLAP
                description = if (impossible(neither)) "$first and $second split the records between them: every record is in exactly one of the two."
                else "$first and $second never overlap."
            }
            shown(both) && shown(aNotB) && shown(bNotA) -> {
                relationship = Relationship.PARTLY_OVERLAP
                description = "$first and $second partly overlap."
            }
            else -> {
                relationship = Relationship.NOT_SETTLED
                description = "Not settled: " + listOf(
                    factSentence(both, "$first and $second can overlap, as shown", "$first and $second never overlap, as proven", "whether $first and $second can overlap is not settled"),
                    factSentence(aNotB, "$first can be outside $second, as shown", "$first is always ${article(second)} $second, as proven", "whether $first is always ${article(second)} $second is not settled"),
                    factSentence(bNotA, "$second can be outside $first, as shown", "$second is always ${article(first)} $first, as proven", "whether $second is always ${article(first)} $first is not settled"),
                    factSentence(neither, "a record can be in neither, as shown", "every record is in $first or $second, as proven", "whether a record can be in neither is not settled"),
                ).joinToString("; ") + "."
            }
        }
        return PairResult(first, second, both, aNotB, bNotA, neither, relationship, description)
    }

    private fun alwaysSentence(sub: String, sup: String, strictly: Boolean): String {
        return if (strictly) "$sub is always ${article(sup)} $sup, and strictly so: some $sup is not ${article(sub)} $sub."
        else "$sub is always ${article(sup)} $sup, and the two are possibly the same records, because the tableau did not settle whether ${article(sup)} $sup can be outside $sub."
    }

    private fun factSentence(answer: Answer, shown: String, impossible: String, notSettled: String) = when (answer.fact) {
        Fact.SHOWN -> shown
        Fact.IMPOSSIBLE -> impossible
        Fact.NOT_SETTLED -> notSettled
    }

    /**
     * Builds the hierarchy from the proven "always a" relation. Refinements that are the same records share one
     * entry. A direct edge from one entry to another is dropped when a longer chain of edges leads from the first
     * entry to the second (transitive reduction).
     */
    internal fun buildHierarchy(names: List<String>, pairs: List<PairResult>): Hierarchy {
        // Group the refinements that are proven to be the same records.
        val group = names.associateWithTo(linkedMapOf()) { it }.toMutableMap()
        fun find(name: String): String { var root = name; while (group.getValue(root) != root) root = group.getValue(root); return root }
        for (pair in pairs.filter { it.relationship == Relationship.SAME }) group[find(pair.refinementB)] = find(pair.refinementA)
        val entries = names.groupBy { find(it) }.values.map { HierarchyEntry(it) }
        val representativeOf = entries.flatMap { entry -> entry.members.map { it to entry.representative } }.toMap()

        // The proven edges between entries: sub -> sup.
        val edges = linkedMapOf<String, MutableSet<String>>()
        for (pair in pairs) {
            val (sub, sup) = when (pair.relationship) {
                Relationship.A_IN_B_STRICTLY, Relationship.A_IN_B_POSSIBLY_SAME -> pair.refinementA to pair.refinementB
                Relationship.B_IN_A_STRICTLY, Relationship.B_IN_A_POSSIBLY_SAME -> pair.refinementB to pair.refinementA
                else -> continue
            }
            val subRepresentative = representativeOf.getValue(sub)
            val supRepresentative = representativeOf.getValue(sup)
            if (subRepresentative != supRepresentative) edges.getOrPut(subRepresentative) { linkedSetOf() }.add(supRepresentative)
        }
        fun reachable(from: String, avoidDirectTo: String): Boolean {
            // Is there a path from `from` to `avoidDirectTo` that starts with some other edge?
            val seen = mutableSetOf<String>()
            val stack = ArrayDeque(edges[from].orEmpty().filter { it != avoidDirectTo })
            while (stack.isNotEmpty()) {
                val representative = stack.removeLast()
                if (representative == avoidDirectTo) return true
                if (seen.add(representative)) stack.addAll(edges[representative].orEmpty())
            }
            return false
        }
        val parentLinks = entries.flatMap { entry ->
            edges[entry.representative].orEmpty().filter { !reachable(entry.representative, it) }.map { parent -> ParentLink(entry.representative, parent) }
        }
        return Hierarchy(entries, parentLinks)
    }
}
