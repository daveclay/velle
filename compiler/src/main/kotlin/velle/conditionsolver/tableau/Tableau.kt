package velle.conditionsolver.tableau

import velle.conditionsolver.conditions.AllOf
import velle.conditionsolver.conditions.And
import velle.conditionsolver.conditions.AtLeast
import velle.conditionsolver.conditions.AtMost
import velle.conditionsolver.conditions.Collection
import velle.conditionsolver.conditions.Compare
import velle.conditionsolver.conditions.ConditionPrinter
import velle.conditionsolver.conditions.Condition
import velle.conditionsolver.conditions.Conditions
import velle.conditionsolver.conditions.Defined
import velle.conditionsolver.conditions.DerivedHolds
import velle.conditionsolver.conditions.Field
import velle.conditionsolver.conditions.Present
import velle.conditionsolver.conditions.InRefinement
import velle.conditionsolver.conditions.Literal
import velle.conditionsolver.conditions.CompareOp
import velle.conditionsolver.conditions.Not
import velle.conditionsolver.conditions.Or
import velle.conditionsolver.conditions.Placeholder
import velle.conditionsolver.conditions.RecordValue
import velle.conditionsolver.conditions.Value
import velle.conditionsolver.conditions.Related
import velle.conditionsolver.conditions.negate

/**
 * The two readings of a membership test on an absent record. Each entry says which value the test takes when the record is absent.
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
class Tableau(
    private val conditions: Conditions,
    private val nodeLimit: Int = 200,
    private val absentMembership: AbsentMembership = AbsentMembership.NOT_IN_ANY,
    val prohibitionUse: ProhibitionUse = ProhibitionUse.ALL,
    private val rowCap: Int = ValueAnalysis.DEFAULT_ROW_CAP,
    /** Whether the tableau adds background facts about the sums that a comparison reads. See [CollectionFacts]. */
    useSumFacts: Boolean = true,
    /**
     * Whether a branch that reads counts or sums is closed, so that the branch can be shown possible by a checked example.
     * See Closing.kt. With the value false, the tableau behaves as it did before the closing step existed.
     */
    private val closeCollections: Boolean = true,
    /** The numbers of prohibitions (counting from 1) that the tableau leaves out on purpose. See [ProhibitionSet]. */
    excludedProhibitions: Set<Int> = emptySet(),
    /** Bounds proven from the rules, which the tableau uses as facts about every record of their shape. See [InductiveFacts]. */
    provenBounds: List<ProvenBound> = emptyList(),
    /** Facts proven from the rules, which the tableau uses as facts about the records of the settled books. See [InvariantFacts]. */
    provenFacts: List<ProvenInvariant> = emptyList(),
) {
    private val prohibitions = ProhibitionSet(conditions, prohibitionUse, excludedProhibitions, provenBounds, provenFacts)

    /** The same prohibitions without the ones that lead the search into a chain of records, or null when no prohibition does. */
    private val unchained: ProhibitionSet? by lazy {
        if (!prohibitions.hasChains) null else ProhibitionSet(conditions, prohibitionUse, excludedProhibitions, provenBounds, provenFacts, withoutChains = true)
    }

    /**
     * The most branches that one question may try before the question ends as "could not tell". The value 0 keeps the default. A caller that asks many large
     * questions in a row (the tree of consequences) sets a smaller value, so that one question cannot take minutes.
     */
    var branchBudget: Int = 0

    /** The prohibitions that this tableau uses as facts, for a check that an example meets every one of them. */
    internal val prohibitionSet: ProhibitionSet get() = prohibitions

    /** Answers the small side questions that give the limits on the elements of a summed collection, and remembers the answers. */
    /** How often the search hit a limit, over every question that this tableau has answered so far. */
    val stats = TableauStats()

    private val bounds: CollectionBounds? =
        if (useSumFacts) CollectionBounds(conditions, prohibitions, { shape, parts -> sideQuestion(shape, parts) }, stats.regions) else null

    private val closer: Closer? = if (closeCollections) Closer(conditions, prohibitions, absentMembership, rowCap) else null

    private val unresolved = UnresolvedParts(conditions)

    /**
     * The prohibitions that this tableau does not use, with the reason for each. A prohibition appears here when the
     * tableau cannot read the prohibition, or, under [ProhibitionUse.BETWEEN_COMMITS], when a rule can move what the prohibition reads.
     * Under [ProhibitionUse.OFF] the list is empty, because no prohibition is considered at all.
     */
    val skippedProhibitions: List<SkippedProhibition> get() = prohibitions.unreadable + prohibitions.movable

    /** Every prohibition that the tableau uses, as `number: text`. */
    val usedProhibitions: List<String> get() = prohibitions.usable.map { it.label }

    /**
     * Can one record of [subjectShape] meet every one of [parts] (each written over `this`)? Every node of the sketch
     * also meets the prohibitions that the setting [prohibitionUse] allows, for the nodes whose shape the prohibitions are about.
     */
    fun canAllHold(subjectShape: String, parts: List<Condition>): Verdict {
        bounds?.beginQuestion()
        val search = Search(conditions, nodeLimit, absentMembership, prohibitions, rowCap, bounds, closer, unresolved, branchBudget.takeIf { it > 0 } ?: Search.MAX_BRANCHES)
        val started = System.nanoTime()
        var verdict = search.run(subjectShape, parts)
        // A question that ran out of nodes or branches may be settled by the prohibitions that lead to no chain of records. Only a clash counts: the smaller set of facts never shows a possible state.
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
        val search = Search(conditions, nodeLimit, absentMembership, prohibitions, rowCap, bounds, closer, unresolved, branchBudget)
        return search.collect(subjectShape, parts, cap)
    }

    /** One side question: the search is the same as for a main question, but the question is not counted in [stats]. */
    private fun sideQuestion(shape: String, parts: List<Condition>): Verdict {
        stats.sideQuestions++
        return Search(conditions, nodeLimit, absentMembership, prohibitions, rowCap, bounds, null, unresolved).run(shape, parts)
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
    val closingFailures = java.util.TreeMap<String, Int>()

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
    private val prohibitions: ProhibitionSet,
    private val rowCap: Int,
    private val bounds: CollectionBounds?,
    /** The closing step, or null for a side question and for a tableau that does not close collections. */
    private val closer: Closer? = null,
    /** Finds the parts of a condition that the resolver could not read. */
    private val unresolved: UnresolvedParts,
    private val maxBranches: Int = MAX_BRANCHES,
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

    /** The numbers of the prohibitions that were named in the clash of any branch that closed. */
    private val usedProhibitions = sortedSetOf<Int>()

    /** Remembers the clash that closed the branch [branch], and the prohibitions that the clash and the branch name. */
    private fun clashed(clash: Clash, branch: Branch) {
        lastClash = clash
        usedProhibitions.addAll(branch.involved)
        for (sentence in clash.sentences) {
            for (match in PROHIBITION_NUMBER.findAll(sentence)) usedProhibitions.add(match.groupValues[1].toInt())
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

    fun run(subjectShape: String, parts: List<Condition>): Verdict {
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
        val start = Branch(conditions, nodeLimit, subjectShape, reading, prohibitions, bounds)
        try {
            explore(start) { branch ->
                lowered.forEachIndexed { partIndex, part -> branch.add(branch.root.id, branch.ground(part, branch.root), "part ${partIndex + 1}", emptyList(), partIndex + 1) }
            }
        } catch (giveUp: GiveUp) {
            cutWhy = giveUp.message ?: "the search gave up"
        } catch (stopped: StopClosing) {
            cutWhy = "a limit of the closing step was reached"
        }
        limit?.let { cutWhy = cutWhy ?: it }
        if (capHit) cutWhy = cutWhy ?: "a limit of the closing step was reached"
        return OpenBranches(list, cutWhy == null, cutWhy)
    }

    /** Records the finished branch [branch] as one case. Returns null, so that the search goes on with the other alternatives. */
    private fun collectOne(branch: Branch): Branch? {
        val list = collected!!
        closedBranch = null
        closedExample = null
        val found = settle(branch)
        if (found != null) {
            list += if (found === closedBranch) OpenBranch(found, closedExample, null) else checkedCase(found)
            if (list.size >= collectCap) throw GiveUp("more than $collectCap cases")
        }
        return null
    }

    /** The finished branch [found] as one case, with the example that the evaluator accepted for the branch, or with the reason that no example was built. */
    private fun checkedCase(found: Branch): OpenBranch {
        val open = findings(found).opaque
        if (open.isNotEmpty()) return OpenBranch(found, null, "the branch holds ${open.first()}")
        val source = if (exampleSource === found) exampleBranch else found
        val checker = closer
        if (source == null || checker == null) return OpenBranch(found, null, "no example could be built")
        return when (val outcome = checker.exactExample(source, parts)) {
            is ClosingOutcome.Closed -> OpenBranch(found, outcome.example, null)
            is ClosingOutcome.Failed -> OpenBranch(found, null, "${outcome.kind.label}: ${outcome.why}")
        }
    }

    private fun closingNote(): String {
        val failure = lastFailure
        val said = failure?.let { "${it.kind.label}: ${it.why}" } ?: "the closing step ran out of room before it tried an example"
        return if (capHit) "$said (a limit of the closing step was reached)" else said
    }

    private fun runOnce(subjectShape: String, parts: List<Condition>): Verdict {
        val start = Branch(conditions, nodeLimit, subjectShape, reading, prohibitions, bounds)
        val found = try {
            explore(start) { branch ->
                parts.forEachIndexed { partIndex, part ->
                    branch.add(branch.root.id, branch.ground(part, branch.root), "part ${partIndex + 1}", emptyList(), partIndex + 1)
                }
            }
        } catch (giveUp: GiveUp) {
            return fallback() ?: Verdict.CouldNotTell(giveUp.message ?: "gave up")
        } catch (stopped: StopClosing) {
            return fallback()!!
        }
        if (found != null) return if (found === closedBranch) Verdict.Possible(found.sketch().copy(example = closedExample)) else finish(found)
        fallback()?.let { return it }
        limit?.let { return Verdict.CouldNotTell(it) }
        return Verdict.Contradictory(lastClash?.sentences ?: listOf("No branch could be built."), usedProhibitions.toList())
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
                stats.closingFailures.merge(reason.label, 1, Int::plus)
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
     * Splits [branch] into the case where the optional field is present and the case where the field is absent, and runs
     * [next] on each case in turn. Returns the first finished branch. The branch to split is the copy in which the rule
     * stopped, because the rule may have made the node that owns the field. Every rule is written so that the rule can
     * be run again on that copy and carry on where the rule stopped.
     */
    private fun split(branch: Branch, field: Value, next: (Branch) -> Branch?): Branch? {
        // With prohibitions in use, an optional link that the prohibitions keep reading (a referrer, for example) can lead to a
        // chain of new records, so the absent case goes first and the chain is explored only when the absent case clashes.
        val order = if (prohibitions.usable.isEmpty()) listOf(true, false) else listOf(false, true)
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
            // Every node that a prohibition is about receives the negated prohibition, including nodes made since the last round.
            if (prohibitions.usable.isNotEmpty()) {
                var added = false
                val apply = { branchCopy: Branch -> added = branchCopy.applyProhibitions() }
                when (val step = tryStep(branch, apply)) {
                    is Done -> { branch = step.branch; if (added) continue }
                    is Needs -> return split(step.branch, step.field) { explore(it, apply) }
                    Failed -> return null
                }
            }
            // Two records that an equality says are one record are made one node, which lets every fact about either record meet the other.
            val same = branch.entries().firstNotNullOfOrNull { (_, entry) -> sameRecordNodes(entry.cond) }
            if (same != null) {
                when (val step = tryStep(branch) { branchCopy -> branchCopy.merge(same.first.id, same.second.id) }) {
                    is Done -> { branch = step.branch; continue }
                    is Needs -> return split(step.branch, step.field) { explore(it) { branchCopy -> branchCopy.merge(same.first.id, same.second.id) } }
                    Failed -> return null
                }
            }
            // Rules that have no alternatives, in the order that the entries were added.
            val next = branch.entries().firstOrNull { (node, entry) -> !branch.isDone(entry) && runsWithoutChoice(branch, node, entry.cond) }
            if (next != null) {
                val (node, entry) = next
                val action = { branchCopy: Branch -> branchCopy.markDone(entry); apply(branchCopy, node, entry) }
                when (val step = tryStep(branch, action)) {
                    is Done -> branch = step.branch
                    is Needs -> return split(step.branch, step.field) { explore(it, action) }
                    Failed -> return null
                }
                continue
            }
            var changed = false
            val zero = { branchCopy: Branch -> changed = applyAtMostZero(branchCopy) }
            when (val step = tryStep(branch, zero)) {
                is Done -> { branch = step.branch; if (changed) continue }
                is Needs -> return split(step.branch, step.field) { explore(it, zero) }
                Failed -> return null
            }
            // When prohibitions are in use, a node can lead to endless new nodes (a Member with an optional referrer, for example).
            // Comparisons that already clash stay in a clash however the branch grows, so the branch is closed here, before the
            // rules with alternatives open further branches. Without prohibitions the check waits until the branch is saturated.
            if (prohibitions.usable.isNotEmpty() && closedByComparisons(branch)) return null
            // Rules with alternatives.
            var choice: List<Alternative>? = null
            when (val step = tryStep(branch) { branchCopy -> choice = orChoice(branchCopy) ?: atMostChoice(branchCopy) }) {
                is Done -> branch = step.branch
                is Needs -> return split(step.branch, step.field) { search(it) }
                Failed -> return null
            }
            // A rule above can make a node as a side effect, and a node made that late has not yet received the prohibitions.
            if (choice == null && prohibitions.usable.isNotEmpty() && branch.hasUnappliedProhibitions()) continue
            val alternatives = choice ?: run {
                // The branch is saturated. Before the branch counts as finished, the comparisons in the branch must be able to hold together.
                if (closedByComparisons(branch)) return null
                return if (collected != null) collectOne(branch) else settle(branch)
            }
            for (alternative in alternatives) explore(branch, alternative)?.let { return it }
            return null
        }
    }

    /**
     * Whether the comparisons in [branch] cannot hold together, or need more inequalities than the row limit allows. Either way the
     * branch is closed, and the function remembers the reason.
     */
    private fun closedByComparisons(branch: Branch): Boolean {
        try {
            ValueAnalysis(branch, rowCap).check()
        } catch (clash: Clash) {
            clashed(clash, branch)
            return true
        } catch (reached: LimitReached) {
            limited(reached)
            return true
        }
        return false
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
            is ClosingStep.Decide -> {
                for (option in step.options) {
                    explore(branch) { branchCopy -> branchCopy.add(step.node, option, "closing the collections", emptyList()); Unit }?.let { return it }
                }
                return null
            }
            ClosingStep.Materialize -> return explore(branch) { branchCopy -> branchCopy.materializePresence() }
            ClosingStep.Order -> return explore(branch) { branchCopy -> branchCopy.addStrictOrders() }
            is ClosingStep.Merge -> return explore(branch) { branchCopy -> branchCopy.merge(step.firstNode, step.secondNode) }
            is ClosingStep.Reach -> return explore(branch) { branchCopy -> closer.apply(branchCopy, step) }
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
                return growWithExtraMembers(branch, closer)
            }
        }
    }

    /**
     * Tries the branch again with one more member in each collection that the closing step may grow, while the pass still allows
     * another member. Returns the first finished branch, or null when no added member helps.
     */
    private fun growWithExtraMembers(branch: Branch, closer: Closer): Branch? {
        if (branch.extraMembers >= extraCap) return null
        if (branch.nodes.size >= CLOSING_NODE_CAP) { capHit = true; return null }
        for ((collectionIndex, coll) in closer.memberAdditions(branch)) {
            explore(branch) { branchCopy -> branchCopy.addMember(coll); branchCopy.lastExtraIndex = collectionIndex }?.let { return it }
        }
        return null
    }

    /**
     * An exact branch can hold an optional record link that is decided to be present, with no node for the record behind the link. The verdict
     * stays as it is, and the example needs the record, so the search makes the record in a copy of the branch, lets the rules saturate the copy,
     * and keeps the finished copy for the example. A copy that clashes means that the verdict does not survive a real record behind the link.
     */
    private fun prepareExample(branch: Branch) {
        val grown = explore(branch) { branchCopy -> branchCopy.materializePresence(); branchCopy.addStrictOrders() }
            ?: explore(branch) { branchCopy -> branchCopy.materializePresence() }
        exampleSource = branch
        exampleBranch = grown
    }

    private fun runsWithoutChoice(branch: Branch, node: Int, condition: Condition): Boolean = when {
        condition is And || condition is Defined || condition is DerivedHolds || condition is AtLeast -> true
        condition is Not && (condition.inner is Defined || condition.inner is DerivedHolds) -> true
        condition is Or -> condition.parts.any { branch.holds(node, it) }
        else -> false
    }

    private fun apply(branch: Branch, node: Int, entry: Entry) {
        when (val condition = entry.cond) {
            is And -> condition.parts.forEach { branch.add(node, it, "and", listOf(entry)) }
            is Defined -> defined(branch, node, entry, condition.record, condition.name, condition.definition, holds = true)
            is DerivedHolds -> derivedHolds(branch, node, entry, condition, holds = true)
            is Not -> when (val inner = condition.inner) {
                is Defined -> defined(branch, node, entry, inner.record, inner.name, inner.definition, holds = false)
                is DerivedHolds -> derivedHolds(branch, node, entry, inner, holds = false)
                else -> {}
            }
            is AtLeast -> atLeast(branch, node, entry, condition)
            else -> {} // An Or that one of its own parts already satisfies needs no work.
        }
    }

    // ── Rules without a choice ──────────────────────────────────────────────

    /**
     * Rule for a refinement name together with its definition. When the record is in the refinement, the
     * tableau adds the fact "the record is in the refinement" and the definition to the record's label. When the
     * record is not in the refinement, the tableau adds the opposite fact and the negation of the definition.
     */
    private fun defined(branch: Branch, node: Int, entry: Entry, record: velle.conditionsolver.conditions.Value, name: String, definition: Condition, holds: Boolean) {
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
    private fun atLeast(branch: Branch, node: Int, entry: Entry, requirement: AtLeast) {
        val coll = branch.resolveSource(requirement.collection, create = true) ?: run {
            if (branch.isAbsentSource(requirement.collection)) {
                val from = (requirement.collection.source as Related).from
                throw branch.absentClash("must have at least ${requirement.count} ${requirement.collection.elementShape} records related to it", branch.canonicalValue(from, create = false), entry)
            }
            return
        }
        if (requirement.count > nodeLimit) throw LimitReached("a condition needs ${requirement.count} records, more than the limit of $nodeLimit nodes")
        val requiredCount = requirement.count.toInt()
        // When the rule is run again after a case split, the nodes that the first run made are used again.
        val fresh = branch.madeFor(entry) ?: run {
            val meeting = branch.members(coll).filter { branch.meets(coll, it) }
            if (branch.hasDistinctSet(meeting, requiredCount)) return
            val owner = ownerOf(branch, coll)
            val described = if (owner != null) "${coll.elementShape} of ${branch.nameOf(owner)}" else coll.elementShape
            val made = (1..requiredCount).map { branch.newNode(coll.elementShape, described, entry) }
            for (member in made) branch.link(coll, member)
            for (firstIndex in made.indices) for (secondIndex in firstIndex + 1 until made.size) branch.markDistinct(made[firstIndex], made[secondIndex])
            branch.recordMade(entry, made)
            made
        }
        for (member in fresh) branch.instantiate(coll, member)?.let { branch.add(member, it, "at least", listOf(entry)) }
    }

    private fun ownerOf(branch: Branch, coll: Collection): Placeholder? =
        ((coll.source as? Related)?.from as? RecordValue)?.record as? Placeholder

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
            val coll = branch.resolveSource(atMost.collection, create = true) ?: continue
            for (member in branch.members(coll)) {
                val where = branch.instantiate(coll, member)
                if (where == null) {
                    val made = branch.creatorOf(member)
                    throw branch.clash(
                        "${noneOf(branch, coll)}${branch.tail(entry)}, but ${branch.nodes.getValue(member).name} is required${made?.let { branch.tail(it) } ?: ""}.",
                    )
                }
                if (branch.add(member, negate(where), "at most 0", listOf(entry))) changed = true
            }
        }
        return changed
    }

    private fun noneOf(branch: Branch, coll: Collection): String {
        val owner = ownerOf(branch, coll)
        val what = coll.elementShape
        return if (owner != null) "${branch.nameOf(owner)} must have no $what records related to it" else "no $what may exist"
    }

    // ── Rules with a choice ─────────────────────────────────────────────────

    /** Rule for "any of": the tableau tries each part in turn, one branch for each part. */
    private fun orChoice(branch: Branch): List<Alternative>? {
        val (node, entry) = branch.entries().firstOrNull { (_, candidate) -> candidate.cond is Or && !branch.isDone(candidate) } ?: return null
        val or = entry.cond as Or
        return or.parts.map { part ->
            { next: Branch ->
                next.markDone(entry)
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
            val coll = branch.resolveSource(atMost.collection, create = true) ?: continue
            val members = branch.members(coll)
            for (member in members) {
                val where = branch.instantiate(coll, member) ?: continue
                val not = negate(where)
                if (!branch.holds(member, where) && !branch.holds(member, not)) {
                    return listOf(
                        { next: Branch -> next.add(member, where, "at most", listOf(entry)); Unit },
                        { next: Branch -> next.add(member, not, "at most", listOf(entry)); Unit },
                    )
                }
            }
            val meeting = members.filter { branch.meets(coll, it) }
            if (meeting.size <= atMost.count) continue
            val allowed = atMost.count.toInt()
            if (branch.hasDistinctSet(meeting, allowed + 1)) {
                val names = meeting.joinToString(", ") { branch.nodes.getValue(it).name }
                throw branch.clash(
                    "At most $allowed ${coll.elementShape} records may be related${ownerOf(branch, coll)?.let { " to ${branch.nameOf(it)}" } ?: ""}${branch.tail(entry)}, " +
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
        return null
    }

    // ── The answer ──────────────────────────────────────────────────────────

    /** What the tableau does not understand exactly about a finished branch. The branch is exact when [opaque] is empty. */
    private class Findings(val everything: List<Condition>, val blockers: List<Blocker>, val limitations: List<String>) {
        val opaque: List<String> = (blockers.map { it.said } + limitations).distinct()
    }

    private fun findings(branch: Branch): Findings {
        val values = ValueAnalysis(branch, rowCap)
        val everything = branch.entries().map { it.second.cond }
        val blockers = everything.filter { isOpaque(branch, values, it) }.map { condition ->
            val why = if (isAtom(condition)) unresolved.reasonIn(condition) else null
            Blocker(condition, if (why == null) branch.say(condition) else "${branch.say(condition)} (${why})")
        }
        return Findings(everything, blockers, values.limitations())
    }

    private fun finish(branch: Branch, closing: String? = null): Verdict {
        val found = findings(branch)
        val sketch = branch.sketch()
        if (found.opaque.isNotEmpty()) return Verdict.NoClashFound(sketch, found.opaque, found.blockers, found.everything, found.limitations, closing)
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
        else -> {
            val atom = if (condition is Not) condition.inner else condition
            when (atom) {
                is InRefinement -> false
                is Present -> !values.isExactPresence(atom.value)
                is Compare -> !(isBooleanTest(atom) || (if (condition is Not) values.isExactNegatedCompare(atom) else values.isExactCompare(atom)))
                else -> true
            }
        }
    }

    private fun isBooleanTest(comparison: Compare) =
        (comparison.left as? Literal)?.kind == "boolean" || (comparison.right as? Literal)?.kind == "boolean"

    companion object {
        const val MAX_BRANCHES = 5000

        /** The most members that the closing step adds to collections for one question. */
        const val MAX_EXTRA_MEMBERS = 3

        /** The most saturated branches and the most solving attempts that the closing step spends in one pass, and the largest branch that the closing step grows. */
        const val MAX_CLOSING_BRANCHES = 40
        const val MAX_ATTEMPTS = 12
        const val CLOSING_NODE_CAP = 40
        val PROHIBITION_NUMBER = Regex("the $PROHIBITION_WORD (\\d+):")
    }
}
