package velle.conditionsolver.map

import velle.conditionsolver.conditions.Always
import velle.conditionsolver.conditions.Conditions
import velle.conditionsolver.conditions.InRefinement
import velle.conditionsolver.conditions.Not
import velle.conditionsolver.conditions.RecordValue
import velle.conditionsolver.conditions.Subject
import velle.conditionsolver.tableau.ProhibitionSet
import velle.conditionsolver.tableau.ProhibitionUse
import velle.conditionsolver.tableau.SkippedProhibition
import velle.conditionsolver.tableau.Tableau
import velle.conditionsolver.tableau.Verdict

/** What the tableau established about one question: a proof of impossibility, a sketch, or neither. */
enum class Fact { IMPOSSIBLE, SHOWN, NOT_SETTLED }

/**
 * The answer to one question, with the evidence that the report quotes. [prohibitions] holds the numbers of the
 * prohibitions that the proof names, when the answer is a proof that the tableau drew with prohibitions in use.
 */
data class Answer(
    val fact: Fact,
    val evidence: String,
    val prohibitions: List<Int> = emptyList(),
    val example: String? = null,
    /** The ids ([MapFact.id]) of the facts proven from the rules that the answer needs: no fact of the set can be left out and the question stays impossible. Empty for an answer that did not use facts. */
    val facts: List<Int> = emptyList(),
)

/** What a proven fact is: a bound on a stored number, or a prohibition that several rules keep together. */
enum class FactKind(val word: String) { BOUND("bound"), INVARIANT("fact") }

/**
 * A fact that the rules keep, as the map used the fact. The tableau treats the fact like a prohibition, so [id] is the number that a proof names
 * (1,000,000 and up for a bound, 2,000,000 and up for a fact about several rules). [text] is the fact written for a reader, and [source] holds the reasons of the proof by
 * induction: the rules that create or write the field for a bound, and the base and step of the proof for the other kind. [everyCommit] is true when the fact
 * holds between the commits of a transaction as well, and null for a bound, which always does.
 */
data class MapFact(val id: Int, val kind: FactKind, val text: String, val source: List<String>, val everyCommit: Boolean? = null)

/**
 * The answers for a pair when the facts that the rules keep are added to the prohibitions. Only an answer that the facts turned into a proof of impossibility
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

/**
 * The hierarchy of one base shape: each entry points at the entries that it is always a case of, after
 * transitive reduction. [parents] maps the representative of an entry to the representatives of its parents.
 */
data class Hierarchy(val entries: List<HierarchyEntry>, val parents: Map<String, List<String>>) {
    private val byRepresentative = entries.associateBy { it.representative }

    /** The entries that have no parent. */
    val roots: List<HierarchyEntry> get() = entries.filter { parents[it.representative].isNullOrEmpty() }

    fun children(entry: HierarchyEntry): List<HierarchyEntry> =
        entries.filter { entry.representative in parents[it.representative].orEmpty() }

    fun entryOf(refinement: String): HierarchyEntry? = entries.firstOrNull { refinement in it.members }

    /** Whether the hierarchy has a direct edge from the entry holding [sub] to the entry holding [sup]. */
    fun hasEdge(sub: String, sup: String): Boolean {
        val s = entryOf(sub) ?: return false
        val p = entryOf(sup) ?: return false
        return p.representative in parents[s.representative].orEmpty()
    }

    /** Every entry that [entry] is always a case of, directly or through other entries. */
    fun ancestors(entry: HierarchyEntry): Set<HierarchyEntry> {
        val out = linkedSetOf<HierarchyEntry>()
        fun walk(e: HierarchyEntry) {
            for (p in parents[e.representative].orEmpty()) {
                val parent = byRepresentative.getValue(p)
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
    fun count(r: Relationship) = pairs.count { it.relationship == r }
    val splits get() = count(Relationship.SPLIT)
    val neverOverlaps get() = count(Relationship.NEVER_OVERLAP)
    val same get() = count(Relationship.SAME)
    val always get() = pairs.count { it.relationship.isAlways }
    val partly get() = count(Relationship.PARTLY_OVERLAP)
    val notSettled get() = count(Relationship.NOT_SETTLED)
}

/** A refinement that no record can be in, with the tableau's explanation and the prohibitions that the explanation names. */
data class EmptyRefinement(val name: String, val explanation: String, val prohibitions: List<Int> = emptyList(), val facts: List<Int> = emptyList())

/** A base shape that no record can have at rest, because the prohibitions together forbid every record of the shape. */
data class EmptyShape(val name: String, val explanation: String, val prohibitions: List<Int>)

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
    val failures: Map<String, Int> = emptyMap(),
    val membersAdded: Int = 0,
    val caps: Int = 0,
    val millis: Long = 0,
    val exactChecked: Int = 0,
    val exactDisagreements: Int = 0,
    val exactUnchecked: Int = 0,
) {
    val failed: Int get() = failures.values.sum()
}

/** A refinement that the map leaves out because the refinement does not have exactly one base shape. */
data class SkippedRefinement(val name: String, val bases: Set<String>)

/**
 * The map of one spec. [millis] is the time that building the map took. [use] is the setting for prohibitions,
 * [emptyShapes] lists the base shapes that no record can have, [skippedProhibitions] lists the prohibitions that the tableau
 * did not use under the setting, and [limits] counts the questions that met a limit.
 */
data class SpecMap(
    val spec: String,
    val bases: List<BaseMap>,
    val skipped: List<SkippedRefinement>,
    val millis: Long,
    val use: ProhibitionUse = ProhibitionUse.OFF,
    val emptyShapes: List<EmptyShape> = emptyList(),
    val skippedProhibitions: List<SkippedProhibition> = emptyList(),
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
    fun count(r: Relationship) = bases.sumOf { it.count(r) }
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
     * facts that the rules keep (the same search that the refusal report makes) and asks the questions a second time with the facts added to the prohibitions.
     * The answers as written stay the primary answers. The option has no effect when the tableau uses no prohibitions ([ProhibitionUse.OFF]).
     */
    fun build(conditions: Conditions, spec: String, tableau: Tableau = Tableau(conditions), useFacts: Boolean = true): SpecMap {
        val started = System.nanoTime()
        val factsOn = useFacts && tableau.prohibitionUse != ProhibitionUse.OFF
        val rules = if (factsOn) RuleFacts.prove(conditions, tableau.prohibitionUse) else null
        val before = tableau.stats.let { LimitCounts(it.questions, it.questionsThatHitTheNodeLimit, it.couldNotTell) }
        val closingBefore = closingCounts(tableau)
        val all = conditions.refinements
        val skipped = all.filter { it.bases.size != 1 }.map { SkippedRefinement(it.name, it.bases) }
        val byBase = all.filter { it.bases.size == 1 }.groupBy { it.bases.single() }
        val bases = byBase.map { (base, refinements) -> buildBase(conditions, tableau, base, refinements.map { it.name }, rules) }
        val emptyShapes = if (tableau.prohibitionUse == ProhibitionUse.OFF) emptyList() else emptyShapes(conditions, tableau)
        val after = tableau.stats
        val limits = LimitCounts(
            after.questions - before.questions,
            after.questionsThatHitTheNodeLimit - before.nodeLimitQuestions,
            after.couldNotTell - before.couldNotTell,
        )
        return SpecMap(
            spec, bases, skipped, (System.nanoTime() - started) / 1_000_000,
            tableau.prohibitionUse, emptyShapes, tableau.skippedProhibitions, limits, closingCounts(tableau) - closingBefore,
            factsOn, rules?.facts.orEmpty(), rules?.unproven ?: 0, rules?.millis ?: 0,
        )
    }

    private fun closingCounts(tableau: Tableau): ClosingCounts = tableau.stats.let {
        ClosingCounts(
            it.closingTried, it.closingSucceeded, it.closingFailures.toMap(), it.membersAdded, it.closingCaps, it.closingNanos / 1_000_000,
            it.exactChecked, it.exactDisagreements.size, it.exactUnchecked.size,
        )
    }

    private operator fun ClosingCounts.minus(o: ClosingCounts) = ClosingCounts(
        tried - o.tried, succeeded - o.succeeded,
        failures.mapValues { (k, v) -> v - (o.failures[k] ?: 0) }.filterValues { it != 0 },
        membersAdded - o.membersAdded, caps - o.caps, millis - o.millis,
        exactChecked - o.exactChecked, exactDisagreements - o.exactDisagreements, exactUnchecked - o.exactUnchecked,
    )

    /** The shapes of the spec that cannot have a record at rest: the question is whether one record of the shape can exist at all. */
    private fun emptyShapes(conditions: Conditions, tableau: Tableau): List<EmptyShape> =
        conditions.model.shapes.keys.mapNotNull { name ->
            val verdict = try { tableau.canHold(name, Always) } catch (e: Exception) { return@mapNotNull null }
            (verdict as? Verdict.Contradictory)?.let { EmptyShape(name, shorten(it.explanation.joinToString(" ")), it.prohibitions) }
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
            if (verdict is Verdict.Contradictory) empty += EmptyRefinement(name, shorten(verdict.explanation.joinToString(" ")), verdict.prohibitions)
            else live += name
        }
        // A refinement that is not empty as written may be empty once the facts that the rules keep are known.
        val emptyGiven = mutableListOf<EmptyRefinement>()
        if (withFacts != null) for (name in live) {
            val verdict = withFacts.canHold(base, inside(name))
            if (verdict is Verdict.Contradictory) {
                val real = splitFacts(verdict.prohibitions).first
                emptyGiven += EmptyRefinement(name, shorten(verdict.explanation.joinToString(" ")), real, rules!!.neededFor(base, listOf(inside(name))))
            }
        }
        val goneGiven = emptyGiven.map { it.name }.toSet()
        val pairs = mutableListOf<PairResult>()
        for (i in live.indices) for (j in i + 1 until live.size) {
            val a = live[i]
            val b = live[j]
            val parts = listOf(
                listOf(inside(a), inside(b)),
                listOf(inside(a), outside(b)),
                listOf(inside(b), outside(a)),
                listOf(outside(a), outside(b)),
            )
            val written = parts.map { answer(tableau.canAllHold(base, it)) }
            val result = classify(a, b, written[0], written[1], written[2], written[3])
            // A refinement that the facts leave empty is listed on its own, and its pairs keep the answers as written.
            pairs += if (withFacts == null || a in goneGiven || b in goneGiven) result else {
                // A fact can only remove possibilities, so only a question that was not proven impossible is asked again, and only a new proof of impossibility counts.
                val given = parts.mapIndexed { k, part ->
                    if (written[k].fact == Fact.IMPOSSIBLE) written[k]
                    else answer(withFacts.canAllHold(base, part)).takeIf { it.fact == Fact.IMPOSSIBLE }?.let { it.copy(facts = rules!!.neededFor(base, part)) } ?: written[k]
                }
                if (given == written) result else {
                    val stronger = classify(a, b, given[0], given[1], given[2], given[3])
                    val used = given.flatMap { it.facts }.distinct().sorted()
                    result.copy(givenRules = RuleAnswers(given[0], given[1], given[2], given[3], stronger.relationship, stronger.description, used))
                }
            }
        }
        val given = pairs.filter { it.refinementA !in goneGiven && it.refinementB !in goneGiven }.map { p -> p.givenRules?.let { p.copy(relationship = it.relationship, description = it.description) } ?: p }
        val hierarchyGiven = if (pairs.none { it.stronger } && emptyGiven.isEmpty()) null else buildHierarchy(live - goneGiven, given)
        val hierarchy = buildHierarchy(live, pairs)
        return BaseMap(base, live, empty, pairs, hierarchy, emptyGiven, hierarchyGiven ?: hierarchy)
    }

    /** Splits the numbers that a proof names into the numbers of prohibitions and the ids of facts. */
    private fun splitFacts(numbers: List<Int>): Pair<List<Int>, List<Int>> =
        numbers.filter { it < ProhibitionSet.BOUND_INDEX_BASE } to numbers.filter { it >= ProhibitionSet.BOUND_INDEX_BASE }.distinct().sorted()

    private fun answer(v: Verdict): Answer = when (v) {
        is Verdict.Contradictory -> splitFacts(v.prohibitions).let { (real, used) -> Answer(Fact.IMPOSSIBLE, shorten(v.explanation.joinToString(" ")), real, facts = used) }
        is Verdict.Possible -> Answer(
            Fact.SHOWN,
            "${if (v.sketch.example != null) "a checked example" else "a sketch"} of ${recordsWord(v.sketch.nodes.size)} (${v.sketch.nodes.joinToString(", ") { it.shape }})",
            example = v.sketch.example?.let { shorten(it.toString().lines().joinToString("; "), EXAMPLE_LIMIT) },
        )
        is Verdict.NoClashFound -> Answer(Fact.NOT_SETTLED, "no clash found, but the tableau did not reason about: ${shorten(v.opaque.joinToString("; "))}")
        is Verdict.CouldNotTell -> Answer(Fact.NOT_SETTLED, "the tableau could not tell: ${v.why}")
    }

    private fun article(word: String) = if (word.first().lowercaseChar() in "aeiou") "an" else "a"

    private fun recordsWord(n: Int) = if (n == 1) "1 record" else "$n records"

    internal fun shorten(text: String, limit: Int = EVIDENCE_LIMIT): String {
        val flat = text.replace(Regex("\\s+"), " ").trim()
        return if (flat.length <= limit) flat else flat.take(limit - 3).trimEnd() + "..."
    }

    /** Applies the classification rules, in order, to the four answers for the pair {[a], [b]}. */
    internal fun classify(a: String, b: String, both: Answer, aNotB: Answer, bNotA: Answer, neither: Answer): PairResult {
        fun impossible(x: Answer) = x.fact == Fact.IMPOSSIBLE
        fun shown(x: Answer) = x.fact == Fact.SHOWN
        val relationship: Relationship
        val description: String
        when {
            impossible(aNotB) && impossible(bNotA) -> {
                relationship = Relationship.SAME
                description = "$a and $b are the same records."
            }
            impossible(aNotB) -> {
                relationship = if (shown(bNotA)) Relationship.A_IN_B_STRICTLY else Relationship.A_IN_B_POSSIBLY_SAME
                description = alwaysSentence(a, b, shown(bNotA))
            }
            impossible(bNotA) -> {
                relationship = if (shown(aNotB)) Relationship.B_IN_A_STRICTLY else Relationship.B_IN_A_POSSIBLY_SAME
                description = alwaysSentence(b, a, shown(aNotB))
            }
            impossible(both) -> {
                relationship = if (impossible(neither)) Relationship.SPLIT else Relationship.NEVER_OVERLAP
                description = if (impossible(neither)) "$a and $b split the records between them: every record is in exactly one of the two."
                else "$a and $b never overlap."
            }
            shown(both) && shown(aNotB) && shown(bNotA) -> {
                relationship = Relationship.PARTLY_OVERLAP
                description = "$a and $b partly overlap."
            }
            else -> {
                relationship = Relationship.NOT_SETTLED
                description = "Not settled: " + listOf(
                    factSentence(both, "$a and $b can overlap, as shown", "$a and $b never overlap, as proven", "whether $a and $b can overlap is not settled"),
                    factSentence(aNotB, "$a can be outside $b, as shown", "$a is always ${article(b)} $b, as proven", "whether $a is always ${article(b)} $b is not settled"),
                    factSentence(bNotA, "$b can be outside $a, as shown", "$b is always ${article(a)} $a, as proven", "whether $b is always ${article(a)} $a is not settled"),
                    factSentence(neither, "a record can be in neither, as shown", "every record is in $a or $b, as proven", "whether a record can be in neither is not settled"),
                ).joinToString("; ") + "."
            }
        }
        return PairResult(a, b, both, aNotB, bNotA, neither, relationship, description)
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
        fun find(x: String): String { var r = x; while (group.getValue(r) != r) r = group.getValue(r); return r }
        for (p in pairs.filter { it.relationship == Relationship.SAME }) group[find(p.refinementB)] = find(p.refinementA)
        val entries = names.groupBy { find(it) }.values.map { HierarchyEntry(it) }
        val rep = entries.flatMap { e -> e.members.map { it to e.representative } }.toMap()

        // The proven edges between entries: sub -> sup.
        val edges = linkedMapOf<String, MutableSet<String>>()
        for (p in pairs) {
            val (sub, sup) = when (p.relationship) {
                Relationship.A_IN_B_STRICTLY, Relationship.A_IN_B_POSSIBLY_SAME -> p.refinementA to p.refinementB
                Relationship.B_IN_A_STRICTLY, Relationship.B_IN_A_POSSIBLY_SAME -> p.refinementB to p.refinementA
                else -> continue
            }
            val s = rep.getValue(sub)
            val t = rep.getValue(sup)
            if (s != t) edges.getOrPut(s) { linkedSetOf() }.add(t)
        }
        fun reachable(from: String, avoidDirectTo: String): Boolean {
            // Is there a path from `from` to `avoidDirectTo` that starts with some other edge?
            val seen = mutableSetOf<String>()
            val stack = ArrayDeque(edges[from].orEmpty().filter { it != avoidDirectTo })
            while (stack.isNotEmpty()) {
                val n = stack.removeLast()
                if (n == avoidDirectTo) return true
                if (seen.add(n)) stack.addAll(edges[n].orEmpty())
            }
            return false
        }
        val parents = entries.associate { e ->
            e.representative to edges[e.representative].orEmpty().filter { !reachable(e.representative, it) }
        }
        return Hierarchy(entries, parents)
    }
}
