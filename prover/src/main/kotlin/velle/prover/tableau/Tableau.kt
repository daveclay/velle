package velle.prover.tableau

import velle.prover.conditions.AllOf
import velle.prover.conditions.And
import velle.prover.conditions.AtLeast
import velle.prover.conditions.AtMost
import velle.prover.conditions.Call
import velle.prover.conditions.Collection
import velle.prover.conditions.Compare
import velle.prover.conditions.ConditionPrinter
import velle.prover.conditions.Condition
import velle.prover.conditions.Conditions
import velle.prover.conditions.Defined
import velle.prover.conditions.DerivedHolds
import velle.prover.conditions.Field
import velle.prover.conditions.Present
import velle.prover.conditions.InRefinement
import velle.prover.conditions.Literal
import velle.prover.conditions.CompareOp
import velle.prover.conditions.Not
import velle.prover.conditions.Or
import velle.prover.conditions.Placeholder
import velle.prover.conditions.RecordValue
import velle.prover.conditions.Value
import velle.prover.conditions.Related
import velle.prover.conditions.negate

/**
 * The two readings of a membership test on an absent record, as described in TODO.md.
 */
enum class AbsentMembership {
    /** Reading 1: an absent record is in no refinement, so `x is R` is false and `not (x is R)` is true. */
    NOT_IN_ANY,

    /** Reading 2: a membership test on an absent record fails whichever way the test is written. */
    FAILS_EITHER_WAY,
}

/**
 * Decides whether a condition can hold, by trying to sketch a small world of placeholder records that meets
 * the condition. The tableau never chooses a real field value. When every attempt runs into a clash, the
 * condition is contradictory, and the tableau says why.
 *
 * The caller passes expanded conditions, as returned by [Conditions.expanded].
 *
 * A field that holds a required record, such as `this.invoice`, always leads to a record. A field that holds an
 * optional record may be absent, so the first time a condition reads the field the tableau splits the branch into
 * a case where the field is present and a case where the field is absent. A record that is absent is in no
 * refinement, and a collection that belongs to an absent record is empty. The parameter [absentMembership] chooses
 * what a membership test means for an absent record. Nothing else depends on the choice.
 */
class Tableau internal constructor(
    private val conditions: Conditions,
    private val nodeLimit: Int = 200,
    private val absentMembership: AbsentMembership = AbsentMembership.NOT_IN_ANY,
    /** The moment at which the tableau looks at a record. The moment decides which constraints and proven facts the tableau uses. */
    val moment: Moment = Moment.AtRest,
    private val rowCap: Int = ValueAnalysis.DEFAULT_ROW_CAP,
    /** Whether the tableau adds background facts about the sums that a comparison reads. See [CollectionFacts]. */
    useSumFacts: Boolean = true,
    /**
     * Whether a branch that reads counts or sums is closed, so that the branch can be shown possible by a checked example.
     * See Closing.kt. With the value false, the tableau behaves as it did before the closing step existed.
     */
    private val closeCollections: Boolean = true,
    /** The numbers of constraints (counting from 1) that the tableau leaves out on purpose. See [ConstraintSet]. The public constructor leaves no constraint out. */
    excludedConstraints: Set<Int>,
    /** Bounds proven from the rules, which the tableau uses as facts about every record of their shape. See [InductiveFacts]. */
    provenBounds: List<ProvenBound> = emptyList(),
    /** Facts proven from the rules, which the tableau uses as facts about the records of the settled books. See [InvariantFacts]. */
    provenFacts: List<ProvenInvariant> = emptyList(),
) {
    /**
     * The public way to build a tableau. The caller names the [moment] at which records are looked at, and the tableau leaves out no constraint.
     * The tableau that the refusal checks build with a constraint missing (to ask what would change) uses the internal constructor instead.
     */
    constructor(
        conditions: Conditions,
        nodeLimit: Int = 200,
        absentMembership: AbsentMembership = AbsentMembership.NOT_IN_ANY,
        moment: Moment = Moment.AtRest,
        rowCap: Int = ValueAnalysis.DEFAULT_ROW_CAP,
        useSumFacts: Boolean = true,
        closeCollections: Boolean = true,
        provenBounds: List<ProvenBound> = emptyList(),
        provenFacts: List<ProvenInvariant> = emptyList(),
    ) : this(conditions, nodeLimit, absentMembership, moment, rowCap, useSumFacts, closeCollections, emptySet(), provenBounds, provenFacts)

    /** The setting behind [moment]. */
    internal val constraintUse: ConstraintUse get() = moment.use

    private val constraints = ConstraintSet(conditions, constraintUse, excludedConstraints, provenBounds, provenFacts)

    /** The same constraints without the ones that lead the search into a chain of records, or null when no constraint does. */
    private val unchained: ConstraintSet? by lazy {
        if (!constraints.hasChains) null else ConstraintSet(conditions, constraintUse, excludedConstraints, provenBounds, provenFacts, withoutChains = true)
    }

    /**
     * The most branches that one question may try before the question ends as "could not tell". The value 0 keeps the default. A caller that asks many large
     * questions in a row (the tree of consequences) sets a smaller value, so that one question cannot take minutes.
     */
    var branchBudget: Int = 0

    /** The constraints that this tableau uses as facts, for a check that an example meets every one of them. */
    internal val constraintSet: ConstraintSet get() = constraints

    /** Answers the small side questions that give the limits on the elements of a summed collection, and remembers the answers. */
    /** How often the search hit a limit, over every question that this tableau has answered so far. */
    val stats = TableauStats()

    private val bounds: CollectionBounds? =
        if (useSumFacts) CollectionBounds(conditions, constraints, { shape, parts -> sideQuestion(shape, parts) }, stats.regions) else null

    private val closer: Closer? = if (closeCollections) Closer(conditions, constraints, absentMembership, rowCap) else null

    private val unresolved = UnresolvedParts(conditions)

    /**
     * The constraints that this tableau does not use, with the reason for each. A constraint appears here when the
     * tableau cannot read the constraint, or, at [Moment.DuringTransaction], when a rule can move what the constraint reads.
     * At [Moment.Anytime] the list is empty, because no constraint is considered at all.
     */
    val skippedConstraints: List<SkippedConstraint> get() = constraints.unreadable + constraints.movable

    /** Every constraint that the tableau uses, as `number: text`. */
    val usedConstraints: List<String> get() = constraints.usable.map { it.label }

    /**
     * Can one record of [subjectShape] meet every one of [parts] (each written over `this`)? Every node of the sketch
     * also meets the constraints that the moment [moment] allows, for the nodes whose shape the constraints are about.
     */
    fun canAllHold(subjectShape: String, parts: List<Condition>): Verdict {
        bounds?.beginQuestion()
        val started = System.nanoTime()
        // The background facts (the unit calls and the signs of products) can make a clash read as a clash with a fact, which hides the real reason. So a
        // question that reads such a call or product is asked first without the facts, and a Contradictory answer without them is the answer: dropping facts
        // only weakens the question, so the answer holds with the facts too. Any other answer is replaced by the answer with the facts.
        var search = Search(conditions, nodeLimit, absentMembership, constraints, rowCap, bounds, closer, unresolved, branchBudget.takeIf { it > 0 } ?: Search.MAX_BRANCHES, withFacts = false)
        var first: Verdict? = null
        if (Search.readsFacts(parts)) {
            first = search.run(subjectShape, parts)
            if (first !is Verdict.Contradictory) bounds?.beginQuestion()
        }
        var verdict: Verdict
        if (first is Verdict.Contradictory) verdict = first
        else {
            search = Search(conditions, nodeLimit, absentMembership, constraints, rowCap, bounds, closer, unresolved, branchBudget.takeIf { it > 0 } ?: Search.MAX_BRANCHES)
            verdict = search.run(subjectShape, parts)
        }
        // A question that ran out of nodes or branches may be settled by the constraints that lead to no chain of records. Only a clash counts: the smaller set of facts never shows a possible state.
        if (verdict is Verdict.CouldNotTell) unchained?.let { reduced ->
            bounds?.beginQuestion()
            val again = Search(conditions, nodeLimit, absentMembership, reduced, rowCap, bounds, closer, unresolved, branchBudget.takeIf { it > 0 } ?: Search.MAX_BRANCHES).run(subjectShape, parts)
            if (again is Verdict.Contradictory) verdict = again
        }
        stats.questions++
        search.recordIn(stats, subjectShape, parts, System.nanoTime() - started)
        if (search.limitClosedBranches > 0) stats.questionsThatHitTheNodeLimit++
        if (search.rowCapClosedBranches > 0) stats.questionsThatHitTheRowCap++
        if (verdict is Verdict.CouldNotTell) stats.couldNotTell++
        return verdict
    }

    fun canHold(subjectShape: String, condition: Condition): Verdict = canAllHold(subjectShape, listOf(condition))

    /**
     * Every open branch of the question "can one record of [subjectShape] meet every one of [parts]?", instead of the first one. Each saturated branch that has no
     * clash is one case. The search stops at [cap] cases, and the answer says whether the search ended on its own ([OpenBranches.complete]) or was cut by a limit.
     * The branches are not used for a verdict: the caller asks for the cases only after a question was answered "possible".
     */
    internal fun openBranches(subjectShape: String, parts: List<Condition>, cap: Int, branchBudget: Int = 400): OpenBranches {
        bounds?.beginQuestion()
        val search = Search(conditions, nodeLimit, absentMembership, constraints, rowCap, bounds, closer, unresolved, branchBudget)
        return search.collect(subjectShape, parts, cap)
    }

    /** One side question: the search is the same as for a main question, but the question is not counted in [stats]. */
    private fun sideQuestion(shape: String, parts: List<Condition>): Verdict {
        stats.sideQuestions++
        return Search(conditions, nodeLimit, absentMembership, constraints, rowCap, bounds, null, unresolved).run(shape, parts)
    }
}

/**
 * Counts of how the search ended, so that a report can say how often a limit mattered.
 * [questionsThatHitTheNodeLimit] counts questions in which at least one branch was closed because the branch grew past
 * the node limit, even when another branch still gave an answer. [couldNotTell] counts the questions whose answer is
 * `CouldNotTell`, for the node limit or for the limit on branches.
 */
class TableauStats {
    var questions = 0
    var questionsThatHitTheNodeLimit = 0

    /** The questions in which the elimination of unknowns grew past the row limit in at least one branch. */
    var questionsThatHitTheRowCap = 0
    var couldNotTell = 0

    /** The side questions that were asked to find the limits on the elements of a summed collection. */
    var sideQuestions = 0

    /** How the regions of collections were used. See Regions.kt. */
    val regions = RegionStats()

    /** The questions in which a finished branch read counts or sums, so that the closing step tried to build a checked example. */
    var closingTried = 0

    /** The questions that the closing step turned into `Possible`, and the number of members that those examples added to collections. */
    var closingSucceeded = 0
    var membersAdded = 0

    /** For each reason, the number of questions in which the closing step failed for that reason. */
    val closingFailures = ReasonTally()

    /** The questions in which the closing step stopped at one of its caps (members, nodes, or attempts). */
    var closingCaps = 0

    /** The time that the questions with a closing step took, in nanoseconds, closing included. */
    var closingNanos = 0L

    /** The `Possible` verdicts of branches without counts or sums that were checked by building an example, and how many examples the evaluator rejected. */
    var exactChecked = 0
    val exactDisagreements = ArrayList<String>()

    /** The `Possible` verdicts of branches without counts or sums whose example could not be built or could not be decided by the evaluator. */
    val exactUnchecked = ArrayList<String>()

    /** For each entry of [exactUnchecked], the reason alone. */
    val exactUncheckedWhy = ArrayList<String>()
}

/** One finished branch of [Tableau.openBranches], and the example that the evaluator accepted for the branch, or why none was built. */
internal class OpenBranch(val branch: Branch, val example: Example?, val note: String?)

/** Every finished branch of a question, and whether the search ended on its own ([complete]) or a limit cut the search ([why]). */
internal class OpenBranches(val branches: List<OpenBranch>, val complete: Boolean, val why: String?)

private class GiveUp(why: String) : RuntimeException(why, null, false, false)

/** One alternative of a branching rule: a change to make to a copy of the branch. */
private typealias Alternative = (Branch) -> Unit

/** One run of the search for one question. The run keeps the clash of the last branch that closed. */
private class Search(
    private val conditions: Conditions,
    private val nodeLimit: Int,
    private val reading: AbsentMembership,
    private val constraints: ConstraintSet,
    private val rowCap: Int,
    private val bounds: CollectionBounds?,
    /** The closing step, or null for a side question and for a tableau that does not close collections. */
    private val closer: Closer? = null,
    /** Finds the parts of a condition that the resolver could not read. */
    private val unresolved: UnresolvedParts,
    private val maxBranches: Int = MAX_BRANCHES,
    /** Whether the question gets the background facts of [UnitCalls] and [ProductSigns]. */
    private val withFacts: Boolean = true,
) {
    private var lastClash: Clash? = null
    private var limit: String? = null
    private var branches = 0

    /** While [collect] runs, the finished branches found so far. Null in every other run. */
    private var collected: MutableList<OpenBranch>? = null
    private var collectCap = 0
    private var cutWhy: String? = null

    /** The number of branches that were closed because a branch grew past the node limit. */
    var limitClosedBranches = 0
        private set

    /** The number of branches that were closed because the comparisons needed more inequalities than the row limit allows. */
    var rowCapClosedBranches = 0
        private set

    /** The numbers of the constraints that were named in the clash of any branch that closed. */
    private val usedConstraints = sortedSetOf<Int>()

    /** Remembers the clash that closed the branch [branch], and the constraints that the clash and the branch name. */
    private fun clashed(clash: Clash, branch: Branch) {
        lastClash = clash
        total.note(clash, branch)
        // A branch that closed inside a case split of a background fact, before the search chose any `or` of the spec, proves
        // every case of the spec at once, so the branch belongs to no case.
        if (!(branch.casePath.isEmpty() && branch.tookBackgroundChoice)) {
            val group = groups.groupFor(CasePath(branch.casePath))
            group.last = clash
            group.facts.note(clash, branch)
        } else shared.note(clash, branch)
        usedConstraints.addAll(branch.involved)
        for (sentence in clash.sentences) {
            for (match in CONSTRAINT_NUMBER.findAll(sentence)) usedConstraints.add(match.groupValues[1].toInt())
        }
    }

    /** The clashes of the branches that belong to no case. Each such clash holds in every case, so every case explanation includes the notes. */
    private val shared = FactNotes()

    /** The facts that every closed branch of the search rested on. */
    private val total = FactNotes()

    /** The closed branches, grouped by the cases of the spec's `or` choices that the branches made, in the order that the groups first closed. */
    private val groups = CaseGroups()

    /** The closed branches that share the path of cases [path]: the last clash of the group, and what the clashes of the group rest on. */
    private inner class CaseGroup(val path: CasePath) {
        var last: Clash? = null
        val facts = FactNotes()
    }

    /** The groups of closed branches, one for each path of cases, in the order that the groups first closed. */
    private inner class CaseGroups {
        private val groupByPath = LinkedHashMap<CasePath, CaseGroup>()

        /** How many groups there are. */
        val size: Int get() = groupByPath.size

        /** Every group, in the order that the groups first closed. */
        val all: List<CaseGroup> get() = groupByPath.values.toList()

        /** The group for [path], which is made the first time a branch of the path closes. */
        fun groupFor(path: CasePath): CaseGroup = groupByPath.getOrPut(path) { CaseGroup(path) }
    }

    /** The name of the background fact that [entry] was derived from, or null when the entry does not rest on a background fact. */
    private fun factRuleOf(entry: Entry): String? {
        if (entry.rule == ProductSigns.RULE || entry.rule == MomentDifferences.RULE || entry.rule.startsWith(UnitCalls.RULE_PREFIX)) return entry.rule
        for (cause in entry.causes) factRuleOf(cause)?.let { return it }
        return null
    }

    /**
     * Whether the `or` entry [entry] is a choice that the spec wrote: the entry comes from a part of the question (through any chain of
     * rules, including the lowering of a part), and rests on no constraint and no background fact.
     */
    private fun writtenBySpec(entry: Entry): Boolean {
        if (factRuleOf(entry) != null) return false
        var fromPart = false
        fun walk(current: Entry): Boolean {
            if (current.rule.startsWith("constraint ")) return false
            if (current.part != null) fromPart = true
            return current.causes.all { walk(it) }
        }
        return walk(entry) && fromPart
    }

    /** Counts the closed branches whose clash rests on a background fact and those whose clash does not, and collects what the fact clashes used. */
    private inner class FactNotes {
        /** The number of closed branches whose clash rests on a background fact, and the number of closed branches whose clash does not or cannot be told. */
        private var factClashes = 0
        private var otherClashes = 0

        /** The comparisons of the question that the clashes of the fact branches used, with the number that orders the comparisons. */
        private val factOwnTexts = UsedComparisons()

        /** The entry rules of the background facts that the clashes used, in the order first used. */
        private val factRules = LinkedHashSet<String>()

        /** Sorts the entries that the clash [clash] names into the comparisons of the question and the background facts that the clash rests on. */
        fun note(clash: Clash, branch: Branch) {
            val used = clash.used
            if (used == null || used.isEmpty()) { otherClashes++; return }
            val rules = LinkedHashSet<String>()
            val own = LinkedHashMap<String, Int>()
            for (entry in used) {
                val rule = factRuleOf(entry)
                if (rule != null) rules.add(rule) else own.putIfAbsent("${branch.say(entry.cond)}${branch.tail(entry)}", entry.seq)
            }
            if (rules.isEmpty()) { otherClashes++; return }
            factClashes++
            for ((text, seq) in own) factOwnTexts.note(UsedComparison(text, seq))
            factRules.addAll(rules)
        }

        /** The background fact that the entry rule [rule] stands for, in words. */
        private fun meaningOf(rule: String): String = when (rule) {
            ProductSigns.RULE -> ProductSigns.MEANING
            MomentDifferences.RULE -> MomentDifferences.MEANING
            else -> UnitCalls.meaning(rule.removePrefix(UnitCalls.RULE_PREFIX))
        }

        /**
         * The explanation of closed branches that all rest on a background fact: one sentence that names the comparisons of the question that
         * the clashes used, and the facts. The clash of the branch that closed last would name only the case that closed last. Null when some branch closed for another reason.
         */
        fun explanation(also: FactNotes? = null): List<String>? {
            val clashes = factClashes + (also?.factClashes ?: 0)
            val others = otherClashes + (also?.otherClashes ?: 0)
            val ownTexts = factOwnTexts.copy()
            also?.factOwnTexts?.let { alsoTexts -> ownTexts.noteAll(alsoTexts) }
            if (clashes == 0 || others > 0 || ownTexts.isEmpty()) return null
            val texts = ownTexts.textsInOrder()
            val meanings = (factRules + (also?.factRules ?: emptySet())).map { rule -> meaningOf(rule) }
            fun join(parts: List<String>): String = when (parts.size) {
                1 -> parts[0]
                2 -> "${parts[0]} and ${parts[1]}"
                else -> parts.dropLast(1).joinToString(", ") + ", and " + parts.last()
            }
            val verb = if (texts.size == 1) "cannot hold" else "cannot hold together"
            return listOf("${join(texts)} $verb, because ${join(meanings)}.")
        }
    }

    /**
     * The cases of the `or` choices that the spec wrote, each with the reason that the case cannot hold. Empty unless the search closed
     * between 2 and [MAX_CASES] groups of branches and every group made at least one choice.
     */
    private fun cases(): List<CaseExplanation> {
        if (groups.size < 2 || groups.size > MAX_CASES || groups.all.any { group -> group.path.choices.isEmpty() }) return emptyList()
        return groups.all.map { group ->
            CaseExplanation(group.path.choices.joinToString(", "), group.facts.explanation(shared) ?: group.last?.sentences ?: return emptyList())
        }
    }

    private fun limited(reached: LimitReached) {
        limit = reached.message
        if (reached.rowCap) rowCapClosedBranches++ else limitClosedBranches++
    }

    // ── The closing step ────────────────────────────────────────────────────

    private var parts: List<Condition> = emptyList()

    /** The first finished branch that read counts or sums and was not exact. The answer falls back to the branch when no branch closes. */
    private var firstFinished: Branch? = null
    private var closedBranch: Branch? = null
    private var closedExample: Example? = null
    private var lastFailure: ClosingOutcome.Failed? = null

    /** Set when a failure of the closing step says that more members in a collection could help. */
    private var deepenable = false

    /** The number of members that the closing step may add to collections in the current pass, and the counters that the passes use. */
    private var extraCap = 0
    private var closingBranches = 0
    private var attempts = 0
    private var capHit = false

    /** The example of a branch with no counts or sums, built to check the verdict `Possible`, or the reason that the evaluator rejected the example. */
    private var exactChecked = false
    private var exactFailure: ClosingOutcome.Failed? = null
    private var exampleSource: Branch? = null
    private var exampleBranch: Branch? = null

    /** The closing step stopped because it used up its budget of branches or attempts. */
    private class StopClosing : RuntimeException(null, null, false, false)

    fun run(subjectShape: String, writtenParts: List<Condition>): Verdict {
        val parts = OrderedExtensionConstants(conditions.model).rewrite(writtenParts)
        this.parts = parts
        while (true) {
            closingBranches = 0
            attempts = 0
            branches = 0
            val verdict = runOnce(subjectShape, parts.map { Lowering.lower(it) })
            if (closedExample != null || !deepenable || capHit || verdict !is Verdict.NoClashFound) return verdict
            if (extraCap >= MAX_EXTRA_MEMBERS) {
                // Every number of added members up to the limit failed, so a larger example might still exist.
                capHit = true
                return fallback()!!
            }
            extraCap++
            deepenable = false
        }
    }

    private fun fallback(): Verdict? = firstFinished?.let { finish(it, closingNote()) }

    /**
     * Runs the search without stopping at the first finished branch, and returns every finished branch with the example that the evaluator accepted for the branch,
     * when one could be built. The answer is complete only when no limit cut the search: no branch ran into a node limit, the budget of branches and the cap were not
     * reached, and the closing step failed for no branch.
     */
    fun collect(subjectShape: String, parts: List<Condition>, cap: Int): OpenBranches {
        this.parts = parts
        val list = mutableListOf<OpenBranch>()
        collected = list
        collectCap = cap
        extraCap = 0
        val lowered = parts.map { Lowering.lower(it) }
        val start = Branch(conditions, nodeLimit, subjectShape, reading, constraints, bounds)
        try {
            explore(start) { branch ->
                addParts(branch, lowered)
            }
        } catch (giveUp: GiveUp) {
            cutWhy = giveUp.message ?: "the search gave up"
        } catch (stop: StopClosing) {
            cutWhy = "a limit of the closing step was reached"
        }
        limit?.let { cutWhy = cutWhy ?: it }
        if (capHit) cutWhy = cutWhy ?: "a limit of the closing step was reached"
        return OpenBranches(list, cutWhy == null, cutWhy)
    }

    /**
     * Adds the parts of the question to [branch], and then the fact that defines each unit call (`weeks`, `daysStarted`, and the others) that the parts read
     * outside a collection's `where`, and the sign fact of each of the first few products. The facts are parts of their own, so a `not` in the question never reaches them. See [UnitCalls] and [ProductSigns].
     */
    private fun addParts(branch: Branch, parts: List<Condition>) {
        parts.forEachIndexed { index, part -> branch.add(branch.root.id, branch.ground(part, branch.root), "part ${index + 1}", emptyList(), index + 1) }
        if (!withFacts) return
        for ((call, fact) in UnitCalls.factsFor(parts)) {
            branch.add(branch.root.id, branch.ground(fact, branch.root), "${UnitCalls.RULE_PREFIX}${call.name}", emptyList())
            branch.unitFacts.add(branch.groundValue(call, branch.root))
        }
        for ((_, fact) in ProductSigns.factsFor(parts)) {
            branch.add(branch.root.id, branch.ground(fact, branch.root), ProductSigns.RULE, emptyList())
        }
        for ((difference, fact) in MomentDifferences.factsFor(parts)) {
            branch.add(branch.root.id, branch.ground(fact, branch.root), MomentDifferences.RULE, emptyList())
            branch.unitFacts.add(branch.groundValue(difference, branch.root))
        }
    }

    /** The example that a case of [collect] shows, or null with a note that says why the case has none. */
    private class CaseExample(val example: Example?, val note: String?)

    /** Records the finished branch [branch] as one case. Returns null, so that the search goes on with the other alternatives. */
    private fun collectOne(branch: Branch): Branch? {
        val list = collected!!
        closedBranch = null
        closedExample = null
        val found = settle(branch) ?: return null
        val caseExample = caseExampleOf(found)
        list += OpenBranch(found, caseExample.example, caseExample.note)
        if (list.size >= collectCap) throw GiveUp("more than $collectCap cases")
        return null
    }

    /** The example of the finished branch [found]: the example that the closing step built, or an example built from the exact branch and checked. */
    private fun caseExampleOf(found: Branch): CaseExample {
        if (found === closedBranch) return CaseExample(closedExample, null)
        val open = findings(found).opaque
        if (open.isNotEmpty()) return CaseExample(null, "the branch holds ${open.first()}")
        val source = if (exampleSource === found) exampleBranch else found
        val checker = closer
        if (source == null || checker == null) return CaseExample(null, "no example could be built")
        return when (val outcome = checker.exactExample(source, parts)) {
            is ClosingOutcome.Closed -> CaseExample(outcome.example, null)
            is ClosingOutcome.Failed -> CaseExample(null, "${outcome.kind.label}: ${outcome.why}")
        }
    }

    private fun closingNote(): String {
        val failure = lastFailure
        val said = failure?.let { "${it.kind.label}: ${it.why}" } ?: "the closing step ran out of room before it tried an example"
        return if (capHit) "$said (a limit of the closing step was reached)" else said
    }

    private fun runOnce(subjectShape: String, parts: List<Condition>): Verdict {
        val start = Branch(conditions, nodeLimit, subjectShape, reading, constraints, bounds)
        val found = try {
            explore(start) { branch ->
                addParts(branch, parts)
            }
        } catch (giveUp: GiveUp) {
            return fallback() ?: Verdict.CouldNotTell(giveUp.message ?: "gave up")
        } catch (stop: StopClosing) {
            return fallback()!!
        }
        if (found != null) return if (found === closedBranch) Verdict.Possible(found.sketch().copy(example = closedExample)) else finish(found)
        fallback()?.let { return it }
        limit?.let { return Verdict.CouldNotTell(it) }
        return Verdict.Contradictory(total.explanation() ?: lastClash?.sentences ?: listOf("No branch could be built."), usedConstraints.toList(), cases())
    }

    /** Adds what this run learned about the closing step and the examples to [stats]. */
    fun recordIn(stats: TableauStats, subjectShape: String, parts: List<Condition>, nanos: Long) {
        if (firstFinished != null) {
            stats.closingTried++
            stats.closingNanos += nanos
            if (closedExample != null) {
                stats.closingSucceeded++
                stats.membersAdded += closedBranch?.extraMembers ?: 0
            } else {
                val reason = if (capHit) ClosingFailure.LIMIT else lastFailure?.kind ?: ClosingFailure.LIMIT
                stats.closingFailures.count(reason.label)
            }
            if (capHit) stats.closingCaps++
        }
        if (exactChecked) stats.exactChecked++
        exactFailure?.let { failure ->
            val question = parts.joinToString(" and ") { ConditionPrinter.inline(it) }
            val said = "$subjectShape where $question: ${failure.kind.label}: ${failure.why}"
            // The evaluator disagrees when it says that a part is false. When it cannot decide, the example is unchecked, which is not a disagreement.
            if (failure.kind == ClosingFailure.REJECTED) stats.exactDisagreements += said
            else { stats.exactUnchecked += said; stats.exactUncheckedWhy += "${failure.kind.label}: ${failure.why}" }
        }
    }

    // ── The search ──────────────────────────────────────────────────────────

    /** The outcome of one change to a copy of a branch. */
    private sealed interface Step
    private class Done(val branch: Branch) : Step
    private class Needs(val field: Value, val branch: Branch) : Step
    private data object Failed : Step

    /** What one rule of a round of [search] tells the search to do next. */
    private sealed interface Round {
        /** Go on to the next rule of the same round, with [branch]. */
        class Proceed(val branch: Branch) : Round

        /** Start a new round of rules, with [branch]. */
        class Again(val branch: Branch) : Round

        /** End the search of this branch with [result], a finished branch, or null when every alternative clashes. */
        class End(val result: Branch?) : Round
    }

    /**
     * Applies [action] to a copy of [branch]. A clash or the node limit closes the copy, and the function remembers the
     * reason. When the action reads an optional record field that the branch has not yet decided, the result says which field.
     */
    private fun tryStep(branch: Branch, action: (Branch) -> Unit): Step {
        val copy = branch.copy()
        return try {
            action(copy)
            Done(copy)
        } catch (needsPresence: NeedsPresence) {
            Needs(needsPresence.field, copy)
        } catch (clash: Clash) {
            clashed(clash, copy)
            Failed
        } catch (reached: LimitReached) {
            limited(reached)
            Failed
        }
    }

    /**
     * Applies [action] to a copy of [branch] as one rule of a round. When the action succeeds, [again] says whether the search starts a new round.
     * When the action reads an optional field that is not decided, the search splits the branch and runs [afterSplit] on each case.
     */
    private fun roundStep(branch: Branch, action: (Branch) -> Unit, again: () -> Boolean, afterSplit: (Branch) -> Branch? = { explore(it, action) }): Round =
        when (val step = tryStep(branch, action)) {
            is Done -> if (again()) Round.Again(step.branch) else Round.Proceed(step.branch)
            is Needs -> Round.End(split(step.branch, step.field, afterSplit))
            Failed -> Round.End(null)
        }

    /**
     * Splits [branch] into the case where the optional field is present and the case where the field is absent, and runs
     * [next] on each case in turn. Returns the first finished branch. The branch to split is the copy in which the rule
     * stopped, because the rule may have made the node that owns the field. Every rule is written so that the rule can
     * be run again on that copy and carry on where the rule stopped.
     */
    private fun split(branch: Branch, field: Value, next: (Branch) -> Branch?): Branch? {
        // With constraints in use, an optional link that the constraints keep reading (a referrer, for example) can lead to a
        // chain of new records, so the absent case goes first and the chain is explored only when the absent case clashes.
        val order = if (constraints.usable.isEmpty()) listOf(true, false) else listOf(false, true)
        for (present in order) {
            val case = branch.copy()
            try {
                case.decide(field, present)
            } catch (clash: Clash) {
                clashed(clash, case)
                continue
            } catch (reached: LimitReached) {
                limited(reached)
                continue
            }
            next(case)?.let { return it }
        }
        return null
    }

    /** Applies [action] to [branch], splitting on optional fields as needed, and searches on from each result. */
    private fun explore(branch: Branch, action: (Branch) -> Unit): Branch? = when (val step = tryStep(branch, action)) {
        is Done -> search(step.branch)
        is Needs -> split(step.branch, step.field) { explore(it, action) }
        Failed -> null
    }

    /** Applies rules to [start] until a branch is finished or closed. Returns the finished branch, or null when every alternative clashes. */
    private fun search(start: Branch): Branch? {
        if (++branches > maxBranches) throw GiveUp("more than $maxBranches branches were tried")
        var branch = start
        while (true) {
            when (val round = oneRound(branch)) {
                is Round.Again -> branch = round.branch
                is Round.End -> return round.result
                is Round.Proceed -> error("a round of the search ended without an answer")
            }
        }
    }

    /** Runs the rules of one round of [search] on [start], in order, and says whether the search starts another round or ends. */
    private fun oneRound(start: Branch): Round {
        var branch = start
        val rules = listOf(::constraintRule, ::mergeRule, ::ruleWithoutChoice, ::atMostZeroRule, ::earlyValueCheck)
        for (rule in rules) {
            when (val round = rule(branch)) {
                is Round.Proceed -> branch = round.branch
                else -> return round
            }
        }
        return choiceRule(branch)
    }

    /** Every node that a constraint is about receives the negated constraint, including nodes made since the last round. */
    private fun constraintRule(branch: Branch): Round {
        if (constraints.usable.isEmpty()) return Round.Proceed(branch)
        var added = false
        val applyConstraints = { copy: Branch -> added = copy.applyConstraints() }
        return roundStep(branch, applyConstraints, again = { added })
    }

    /** Two records that an equality says are one record are made one node, which lets every fact about either record meet the other. */
    private fun mergeRule(branch: Branch): Round {
        val same = branch.entries().firstNotNullOfOrNull { (_, entry) -> sameRecordNodes(entry.cond) } ?: return Round.Proceed(branch)
        val merge = { copy: Branch -> copy.merge(same.firstNode.id, same.secondNode.id) }
        return roundStep(branch, merge, again = { true })
    }

    /** Rules that have no alternatives, in the order that the entries were added. */
    private fun ruleWithoutChoice(branch: Branch): Round {
        val next = branch.entries().firstOrNull { (node, entry) -> !branch.isDone(entry) && runsWithoutChoice(branch, node, entry.cond) }
            ?: return Round.Proceed(branch)
        val (node, entry) = next
        val action = { copy: Branch -> copy.markDone(entry); runRule(copy, node, entry) }
        return roundStep(branch, action, again = { true })
    }

    /** The rule for "at most 0 records in a collection", run again in every round. */
    private fun atMostZeroRule(branch: Branch): Round {
        var changed = false
        val zero = { copy: Branch -> changed = applyAtMostZero(copy) }
        return roundStep(branch, zero, again = { changed })
    }

    /**
     * When constraints are in use, a node can lead to endless new nodes (a Member with an optional referrer, for example).
     * Comparisons that already clash stay in a clash however the branch grows, so the branch is closed here, before the
     * rules with alternatives open further branches. Without constraints the check waits until the branch is saturated.
     */
    private fun earlyValueCheck(branch: Branch): Round {
        if (constraints.usable.isEmpty()) return Round.Proceed(branch)
        return if (valuesHold(branch)) Round.Proceed(branch) else Round.End(null)
    }

    /** Whether the comparisons in [branch] can hold together. A clash or a limit closes the branch, and the search remembers the reason. */
    private fun valuesHold(branch: Branch): Boolean {
        try {
            ValueAnalysis(branch, rowCap).check()
        } catch (clash: Clash) {
            clashed(clash, branch)
            return false
        } catch (reached: LimitReached) {
            limited(reached)
            return false
        }
        return true
    }

    /** Rules with alternatives. A branch to which no such rule applies is saturated, and is finished when its comparisons can hold together. */
    private fun choiceRule(start: Branch): Round {
        var choice: List<Alternative>? = null
        val branch = when (val step = tryStep(start) { copy -> choice = orChoice(copy) ?: atMostChoice(copy) }) {
            is Done -> step.branch
            is Needs -> return Round.End(split(step.branch, step.field) { search(it) })
            Failed -> return Round.End(null)
        }
        // A rule above can make a node as a side effect, and a node made that late has not yet received the constraints.
        if (choice == null && constraints.usable.isNotEmpty() && branch.hasUnappliedConstraints()) return Round.Again(branch)
        val alternatives = choice ?: run {
            // The branch is saturated. Before the branch counts as finished, the comparisons in the branch must be able to hold together.
            if (!valuesHold(branch)) return Round.End(null)
            return Round.End(if (collected != null) collectOne(branch) else settle(branch))
        }
        for (alternative in alternatives) explore(branch, alternative)?.let { return Round.End(it) }
        return Round.End(null)
    }

    /**
     * What to do with a saturated branch that has no clash. A branch that is exact, or that reads no count or sum, is finished as it is. Any other
     * branch goes through the closing step: the search decides which members meet which filters, the closing step builds an example, and
     * a checked example finishes the branch. When no example can be built, the search remembers the first such branch, keeps looking at the
     * other branches for one that closes, and falls back to the remembered branch at the end.
     */
    private fun settle(branch: Branch): Branch? {
        val closer = closer ?: return branch
        if (!branch.closing) {
            val exact = findings(branch).opaque.isEmpty()
            if (exact || (closer.readCollections(branch).isEmpty() && !closer.comparesRecords(branch))) {
                if (exact && (branch.hasUnmaterializedPresence() || branch.hasLooseOrder())) prepareExample(branch)
                return branch
            }
            branch.closing = true
        }
        if (firstFinished == null) firstFinished = branch
        if (++closingBranches > MAX_CLOSING_BRANCHES) { capHit = true; throw StopClosing() }
        when (val step = closer.nextStep(branch)) {
            is ClosingStep.Decide -> return step.options.firstNotNullOfOrNull { option ->
                explore(branch) { copy -> copy.add(step.node, option, "closing the collections", emptyList()); Unit }
            }
            ClosingStep.Materialize -> return explore(branch) { copy -> copy.materializePresence() }
            ClosingStep.Order -> return explore(branch) { copy -> copy.addStrictOrders() }
            is ClosingStep.Merge -> return explore(branch) { copy -> copy.merge(step.firstNode, step.secondNode) }
            is ClosingStep.Reach -> return explore(branch) { copy -> closer.apply(copy, step) }
            null -> {}
        }
        if (++attempts > MAX_ATTEMPTS) { capHit = true; throw StopClosing() }
        when (val outcome = closer.close(branch, parts)) {
            is ClosingOutcome.Closed -> {
                closedExample = outcome.example
                closedBranch = branch
                return branch
            }
            is ClosingOutcome.Failed -> {
                lastFailure = outcome
                if (collected != null) cutWhy = cutWhy ?: "the closing step could not build an example for a branch (${outcome.kind.label})"
                // A part that the evaluator cannot read, or a value that cannot be chosen, is the same in every branch, so another branch cannot help.
                if (outcome.kind == ClosingFailure.UNEVALUABLE && ("unresolved" in outcome.why || "was not resolved" in outcome.why || "not implemented" in outcome.why || "could not be expanded" in outcome.why)) throw StopClosing()
                if (outcome.kind == ClosingFailure.INFEASIBLE || outcome.kind == ClosingFailure.NO_WITNESS) deepenable = true
                if (branch.extraMembers < extraCap) return addMembers(branch, closer)
                return null
            }
        }
    }

    /** Tries each branch that adds one more member to a collection that a count or a sum of [branch] reads, and returns the first that finishes. */
    private fun addMembers(branch: Branch, closer: Closer): Branch? {
        if (branch.nodes.size >= CLOSING_NODE_CAP) { capHit = true; return null }
        for ((index, collection) in closer.memberAdditions(branch)) {
            explore(branch) { copy -> copy.addMember(collection); copy.lastExtraIndex = index }?.let { return it }
        }
        return null
    }

    /**
     * An exact branch can hold an optional record link that is decided to be present, with no node for the record behind the link. The verdict
     * stays as it is, and the example needs the record, so the search makes the record in a copy of the branch, lets the rules saturate the copy,
     * and keeps the finished copy for the example. A copy that clashes means that the verdict does not survive a real record behind the link.
     */
    private fun prepareExample(branch: Branch) {
        val grown = explore(branch) { copy -> copy.materializePresence(); copy.addStrictOrders() } ?: explore(branch) { copy -> copy.materializePresence() }
        exampleSource = branch
        exampleBranch = grown
    }

    private fun runsWithoutChoice(branch: Branch, node: Int, condition: Condition): Boolean = when {
        condition is And || condition is Defined || condition is DerivedHolds || condition is AtLeast -> true
        condition is Not && (condition.inner is Defined || condition.inner is DerivedHolds) -> true
        condition is Or -> condition.parts.any { branch.holds(node, it) }
        else -> false
    }

    private fun runRule(branch: Branch, node: Int, entry: Entry) {
        when (val condition = entry.cond) {
            is And -> condition.parts.forEach { branch.add(node, it, "and", listOf(entry)) }
            is Defined -> defined(branch, node, entry, condition.record, condition.name, condition.definition, holds = true)
            is DerivedHolds -> derivedHolds(branch, node, entry, condition, holds = true)
            is Not -> when (val inner = condition.inner) {
                is Defined -> defined(branch, node, entry, inner.record, inner.name, inner.definition, holds = false)
                is DerivedHolds -> derivedHolds(branch, node, entry, inner, holds = false)
                else -> {}
            }
            is AtLeast -> atLeast(branch, entry, condition)
            else -> {} // An Or that one of its own parts already satisfies needs no work.
        }
    }

    // ── Rules without a choice ──────────────────────────────────────────────

    /**
     * Rule for a refinement name together with its definition. When the record is in the refinement, the
     * tableau adds the fact "the record is in the refinement" and the definition to the record's label. When the
     * record is not in the refinement, the tableau adds the opposite fact and the negation of the definition.
     */
    private fun defined(branch: Branch, node: Int, entry: Entry, record: velle.prover.conditions.Value, name: String, definition: Condition, holds: Boolean) {
        val named = branch.canonicalValue(record, create = true)
        if (branch.isAbsentRecord(named)) {
            // A requirement to be in a refinement clashes for an absent record. A requirement not to be in one is met
            // under reading 1 and clashes under reading 2.
            val article = if (name.first() in "AEIOUaeiou") "an" else "a"
            if (holds) throw branch.absentClash("must be $article $name", named, entry)
            if (branch.failsEitherWay) throw branch.absentClash("must not be $article $name", named, entry)
            return
        }
        val at = (named as? RecordValue)?.record?.let { (it as? Placeholder)?.id } ?: node
        val atom = InRefinement(named, name)
        if (holds) {
            branch.add(at, atom, "the name $name", listOf(entry))
            branch.add(at, definition, "the definition of $name", listOf(entry))
        } else {
            branch.add(at, Not(atom), "the name $name", listOf(entry))
            branch.add(at, negate(definition), "the negation of the definition of $name", listOf(entry))
        }
    }

    /**
     * Rule for a boolean derived property. The tableau stores the property as a comparison with `true` (or with
     * `false` when the property does not hold), and adds the definition (or the negation of the definition).
     */
    private fun derivedHolds(branch: Branch, node: Int, entry: Entry, property: DerivedHolds, holds: Boolean) {
        val field = property.field.name
        val owner = branch.canonicalValue(property.field.of, create = true)
        if (branch.isAbsentRecord(owner)) {
            // The property of an absent record has no value, so the property cannot hold. That the property is false
            // is not certain either, so the tableau keeps the comparison as an atom that it does not reason about.
            if (holds) throw branch.absentClash("must have the property $field", owner, entry)
            if (branch.failsEitherWay) throw branch.absentClash("must not have the property $field", owner, entry)
            branch.add(node, Compare(CompareOp.EQ, property.field, Literal("boolean", "false")), "the derived property $field", listOf(entry))
            return
        }
        val atom = Compare(CompareOp.EQ, property.field, Literal("boolean", holds.toString()))
        branch.add(node, atom, "the derived property $field", listOf(entry))
        branch.add(node, if (holds) property.definition else negate(property.definition), "the ${if (holds) "" else "negation of the "}definition of $field", listOf(entry))
    }

    /**
     * Rule for "at least n records in a collection". When n records that meet the `where` and are known to
     * be different already exist, nothing happens. Otherwise the tableau creates n new nodes, marks them as
     * different from each other, links each one into the collection, and gives each one the `where`.
     */
    private fun atLeast(branch: Branch, entry: Entry, atLeast: AtLeast) {
        val collection = branch.resolveSource(atLeast.collection, create = true) ?: run {
            if (branch.isAbsentSource(atLeast.collection)) {
                val from = (atLeast.collection.source as Related).from
                throw branch.absentClash("must have at least ${atLeast.count} ${atLeast.collection.elementShape} records related to it", branch.canonicalValue(from, create = false), entry)
            }
            return
        }
        if (atLeast.count > nodeLimit) throw LimitReached("a condition needs ${atLeast.count} records, more than the limit of $nodeLimit nodes")
        val count = atLeast.count.toInt()
        // When the rule is run again after a case split, the nodes that the first run made are used again.
        val fresh = branch.madeFor(entry) ?: run {
            val meeting = branch.members(collection).filter { branch.meets(collection, it) }
            if (branch.hasDistinctSet(meeting, count)) return
            makeMembers(branch, entry, collection, count)
        }
        for (member in fresh) branch.instantiate(collection, member)?.let { branch.add(member, it, "at least", listOf(entry)) }
    }

    /** Makes [count] new members of [collection] for the "at least" entry [entry], links them into the collection, and marks them as different records. */
    private fun makeMembers(branch: Branch, entry: Entry, collection: Collection, count: Int): List<Int> {
        val owner = ownerOf(branch, collection)
        val described = if (owner != null) "${collection.elementShape} of ${branch.nameOf(owner)}" else collection.elementShape
        val made = (1..count).map { branch.newNode(collection.elementShape, described, entry) }
        for (member in made) branch.link(collection, member)
        for (firstIndex in made.indices) for (secondIndex in firstIndex + 1 until made.size) branch.markDistinct(made[firstIndex], made[secondIndex])
        branch.recordMade(entry, made)
        return made
    }

    private fun ownerOf(branch: Branch, collection: Collection): Placeholder? =
        ((collection.source as? Related)?.from as? RecordValue)?.record as? Placeholder

    /**
     * Rule for "at most 0 records in a collection". Every node that is in the collection must fail the `where`, so
     * the tableau adds the negation of the `where` to each one. When the collection has no `where`, any member is a clash.
     * The tableau runs the rule again after every change, so a node that joins the collection later is also caught.
     * Returns true when the rule changed a label.
     */
    private fun applyAtMostZero(branch: Branch): Boolean {
        var changed = false
        for ((_, entry) in branch.entries()) {
            val atMost = entry.cond as? AtMost ?: continue
            if (atMost.count != 0L) continue
            val collection = branch.resolveSource(atMost.collection, create = true) ?: continue
            if (applyAtMostZero(branch, entry, collection)) changed = true
        }
        return changed
    }

    /** Adds the negation of the `where` of [collection] to every member, for the "at most 0" entry [entry]. Returns true when a label changed. */
    private fun applyAtMostZero(branch: Branch, entry: Entry, collection: Collection): Boolean {
        var changed = false
        for (member in branch.members(collection)) {
            val where = branch.instantiate(collection, member)
            if (where == null) {
                val made = branch.creatorOf(member)
                throw branch.clash(
                    "${noneOf(branch, collection)}${branch.tail(entry)}, but ${branch.nodes.getValue(member).name} is required${made?.let { branch.tail(it) } ?: ""}.",
                )
            }
            if (branch.add(member, negate(where), "at most 0", listOf(entry))) changed = true
        }
        return changed
    }

    private fun noneOf(branch: Branch, collection: Collection): String {
        val owner = ownerOf(branch, collection)
        val what = collection.elementShape
        return if (owner != null) "${branch.nameOf(owner)} must have no $what records related to it" else "no $what may exist"
    }

    // ── Rules with a choice ─────────────────────────────────────────────────

    /** Rule for "any of": the tableau tries each part in turn, one branch for each part. */
    private fun orChoice(branch: Branch): List<Alternative>? {
        val (node, entry) = branch.entries().firstOrNull { (_, candidate) -> candidate.cond is Or && !branch.isDone(candidate) } ?: return null
        val or = entry.cond as Or
        val counts = !or.fromBuiltin && writtenBySpec(entry)
        return or.parts.map { part ->
            { next: Branch ->
                next.markDone(entry)
                if (!counts) next.tookBackgroundChoice = true
                else if (part !is Or) next.casePath = next.casePath + next.say(part).let { if (part is And) it.removeSurrounding("(", ")") else it }
                next.add(node, part, "or", listOf(entry))
                Unit
            }
        }
    }

    /**
     * Rule for "at most n records in a collection", for n of 1 or more. For each node in the collection, the tableau
     * first decides whether the node meets the `where`, with one branch for each answer. When more than n nodes
     * meet the `where`, there is a clash if n + 1 of them are known to be different records. Otherwise the tableau
     * tries merging two nodes that are not known to be different, one branch for each such pair.
     */
    private fun atMostChoice(branch: Branch): List<Alternative>? {
        for ((_, entry) in branch.entries()) {
            val atMost = entry.cond as? AtMost ?: continue
            if (atMost.count == 0L) continue
            val collection = branch.resolveSource(atMost.collection, create = true) ?: continue
            atMostChoice(branch, entry, atMost, collection)?.let { return it }
        }
        return null
    }

    /** The alternatives of the "at most" entry [entry] about [collection], or null when the entry needs no choice. */
    private fun atMostChoice(branch: Branch, entry: Entry, atMost: AtMost, collection: Collection): List<Alternative>? {
        val members = branch.members(collection)
        filterChoice(branch, entry, collection, members)?.let { return it }
        val meeting = members.filter { branch.meets(collection, it) }
        if (meeting.size <= atMost.count) return null
        val most = atMost.count.toInt()
        if (branch.hasDistinctSet(meeting, most + 1)) {
            val names = meeting.joinToString(", ") { branch.nodes.getValue(it).name }
            throw branch.clash(
                "At most $most ${collection.elementShape} records may be related${ownerOf(branch, collection)?.let { " to ${branch.nameOf(it)}" } ?: ""}${branch.tail(entry)}, " +
                    "but these are different records that all meet the condition: $names.",
            )
        }
        val pairs = buildList {
            for (firstIndex in meeting.indices) for (secondIndex in firstIndex + 1 until meeting.size) {
                if (!branch.isDistinct(meeting[firstIndex], meeting[secondIndex])) add(meeting[firstIndex] to meeting[secondIndex])
            }
        }
        return pairs.map { (firstNode, secondNode) -> { next: Branch -> next.noteInvolved(entry); next.merge(firstNode, secondNode) } }
    }

    /** The two alternatives for the first member of [collection] that the branch has not decided to meet or to miss the `where`, or null. */
    private fun filterChoice(branch: Branch, entry: Entry, collection: Collection, members: List<Int>): List<Alternative>? {
        for (member in members) {
            val where = branch.instantiate(collection, member) ?: continue
            val not = negate(where)
            if (!branch.holds(member, where) && !branch.holds(member, not)) {
                return listOf(
                    { next: Branch -> next.add(member, where, "at most", listOf(entry)); Unit },
                    { next: Branch -> next.add(member, not, "at most", listOf(entry)); Unit },
                )
            }
        }
        return null
    }

    // ── The answer ──────────────────────────────────────────────────────────

    /** What the tableau does not understand exactly about a finished branch. The branch is exact when [opaque] is empty. */
    private class Findings(val everything: List<Condition>, val blockers: List<Blocker>, val limitations: List<String>) {
        val opaque: List<String> = (blockers.map { it.said } + limitations).distinct()
    }

    private fun findings(branch: Branch): Findings {
        val values = ValueAnalysis(branch, rowCap)
        val everything = branch.entries().map { nodeEntry -> nodeEntry.entry.cond }
        val blockers = everything.filter { isOpaque(branch, values, it) }.map { condition ->
            val why = if (isAtom(condition)) unresolved.reasonIn(condition) else null
            Blocker(condition, if (why == null) branch.say(condition) else "${branch.say(condition)} (${why})")
        }
        return Findings(everything, blockers, values.limitations())
    }

    private fun finish(branch: Branch, closing: String? = null): Verdict {
        val found = findings(branch)
        val sketch = branch.sketch()
        if (found.opaque.isNotEmpty()) {
            val tried = if (found.limitations.isEmpty()) closer?.trialExample(branch, parts, found.blockers.map { it.condition }) else null
            if (tried is ClosingOutcome.Closed) return Verdict.Possible(sketch.copy(example = tried.example))
            return Verdict.NoClashFound(sketch, found.opaque, found.blockers, found.everything, found.limitations, closing)
        }
        // A branch with no count or sum is shown possible by the tableau alone. The example only checks the verdict, and the evaluator
        // disagreeing is reported in the statistics.
        val checker = closer ?: return Verdict.Possible(sketch)
        exactChecked = true
        val source = if (exampleSource === branch) exampleBranch else branch
        val outcome = if (source == null) {
            ClosingOutcome.Failed(ClosingFailure.REJECTED, "a record behind an optional link that is present cannot meet the rules")
        } else checker.exactExample(source, parts)
        return when (outcome) {
            is ClosingOutcome.Closed -> Verdict.Possible(sketch.copy(example = outcome.example))
            is ClosingOutcome.Failed -> {
                exactFailure = outcome
                Verdict.Possible(sketch.copy(unchecked = UncheckedExample(outcome.kind == ClosingFailure.REJECTED, "${outcome.kind.label}: ${outcome.why}", outcome.example)))
            }
        }
    }

    /**
     * Whether the tableau cannot reason about the condition exactly. The tableau understands refinement names,
     * comparisons of a field with `true` or `false`, whether an optional record field is present, and the comparisons
     * that [ValueAnalysis.isExactCompare] accepts. A collection rule is also opaque when the tableau could not
     * read the source of the collection. A comparison under a `not` stays opaque, because the tableau adds no
     * edges for a negated comparison.
     */
    private fun isOpaque(branch: Branch, values: ValueAnalysis, condition: Condition): Boolean = when {
        // A collection held by an absent record is empty, so the collection rule is met and is not opaque.
        condition is AtLeast -> branch.resolveSource(condition.collection, create = false) == null && !branch.isAbsentSource(condition.collection)
        condition is AtMost -> branch.resolveSource(condition.collection, create = false) == null && !branch.isAbsentSource(condition.collection)
        !isAtom(condition) -> false
        presenceOf(condition) != null -> false
        condition is Compare && condition.op == CompareOp.EQ && condition.left == condition.right -> false
        // A part whose meaning the resolver could not read says nothing exact, however the part looks (a bare refinement name, or a test of a boolean).
        unresolved.reasonIn(condition) != null -> true
        // Two records compared by identity are a node or an absent record each, which the equality reasoning reads exactly.
        values.equalities.readsIdentity(condition) -> false
        mentionsRecordField(condition) -> true
        else -> isOpaqueAtom(values, condition)
    }

    /** Whether the tableau cannot reason exactly about the atom [condition], a refinement test, a presence test, or a comparison, or the negation of one. */
    private fun isOpaqueAtom(values: ValueAnalysis, condition: Condition): Boolean {
        val atom = if (condition is Not) condition.inner else condition
        return when (atom) {
            is InRefinement -> false
            // A record of the branch always exists, so a test that the record is present holds in every world. A test that the record is absent stays opaque.
            is Present -> !(condition !is Not && atom.value is RecordValue) && !values.isExactPresence(atom.value)
            // A comparison that reads a call is never exact, even when the other side is a boolean literal.
            is Compare -> values.readsUnknownCall(plainValue(atom.left)) || values.readsUnknownCall(plainValue(atom.right)) ||
                !(isBooleanTest(atom) || (if (condition is Not) values.isExactNegatedCompare(atom) else values.isExactCompare(atom)))
            else -> true
        }
    }

    private fun isBooleanTest(compare: Compare) =
        (compare.left as? Literal)?.kind == "boolean" || (compare.right as? Literal)?.kind == "boolean"

    companion object {
        const val MAX_BRANCHES = 5000

        /** Whether the parts read a unit call or a product that gets a background fact. */
        fun readsFacts(parts: List<Condition>): Boolean {
            val lowered = parts.map { Lowering.lower(it) }
            return UnitCalls.factsFor(lowered).isNotEmpty() || ProductSigns.factsFor(lowered).isNotEmpty() || MomentDifferences.factsFor(lowered).isNotEmpty()
        }

        /** The most members that the closing step adds to collections for one question. */
        const val MAX_EXTRA_MEMBERS = 3

        /** The most saturated branches and the most solving attempts that the closing step spends in one pass, and the largest branch that the closing step grows. */
        const val MAX_CLOSING_BRANCHES = 40
        const val MAX_ATTEMPTS = 12
        const val CLOSING_NODE_CAP = 40
        val CONSTRAINT_NUMBER = Regex("the $CONSTRAINT_WORD (\\d+):")
    }
}

/** The words of the parts of the spec's `or` choices that a branch took, in order. */
private data class CasePath(val choices: List<String>)

/** A comparison of the question that a clash used, in words, and the number that orders the comparison among the others. */
private data class UsedComparison(val text: String, val seq: Int)

/** The comparisons of the question that some clashes used, each once, in the order first used, with the smallest number seen for it. */
private class UsedComparisons {
    private val comparisons = ArrayList<UsedComparison>()

    /** Adds [comparison], or lowers the number of the same text already kept when the new number is smaller. */
    fun note(comparison: UsedComparison) {
        val position = comparisons.indexOfFirst { kept -> kept.text == comparison.text }
        if (position < 0) comparisons += comparison
        else comparisons[position] = UsedComparison(comparison.text, minOf(comparisons[position].seq, comparison.seq))
    }

    /** Adds every comparison of [other], as [note] does. */
    fun noteAll(other: UsedComparisons) {
        for (comparison in other.comparisons) note(comparison)
    }

    fun isEmpty(): Boolean = comparisons.isEmpty()

    /** The texts of the comparisons, ordered by their numbers, with equal numbers in the order first used. */
    fun textsInOrder(): List<String> = comparisons.sortedBy { comparison -> comparison.seq }.map { comparison -> comparison.text }

    /** A copy of its own that holds the same comparisons. */
    fun copy(): UsedComparisons = UsedComparisons().also { comparisonsCopy -> comparisonsCopy.comparisons.addAll(comparisons) }
}
