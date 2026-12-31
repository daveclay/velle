package velle.prover.tableau

import velle.prover.conditions.Condition
import velle.prover.conditions.Conditions
import velle.prover.conditions.ResolvedConstraint
import velle.prover.conditions.ResolvedRule
import velle.prover.conditions.Value
import velle.prover.conditions.unresolvedReasons
import velle.Assignment
import velle.Binary
import velle.ListLit
import velle.VType
import velle.Creation
import velle.DeleteStmt
import velle.ForEach
import velle.PathExpr
import velle.Printer
import velle.RefName
import velle.ThenMarker

/*
 * Runs a whole transaction on a finite example, without the tableau. The run follows "Processing one commit" in evaluation.md:
 * - The firings of a commit are fixed from the states before and after that commit. `when R` fires once for each record that enters R, which is a
 *   record that is not in R before the commit and is in R after the commit. A record that the commit creates enters every refinement that the record meets.
 *   `when leaving R` fires once for each record that leaves R. A deletion is a second way to leave: `when deleted R` and `when leaving or deleted R`
 *   fire for a deleted record, and a bare `when leaving R` does not.
 * - A rule that fires `on commit` (no `after commit`, and no schedule among the triggers) runs inside the transaction. A firing behind `after commit` is a
 *   transaction of its own, so the run only lists the firing in [TransactionResult.queued] and does not run the firing.
 * - Each firing is its own commit. Every value that the body of the rule reads comes from the state just before the commit lands, all values are worked out
 *   first, and then the writes land together. The writes land in the order of the body, which respects `then`. The firings that the commit sets off run
 *   next, depth first, before the next sibling firing.
 * - A deleted record stays in the state while the firings of the deleting commit run, because those rules read the record as their last readers. The record
 *   leaves the state when the deleting commit closes, and the run remembers the record so that the end check can find the records that still point at it.
 * - A transient act, and the parts that arrive with the act, take part only in the commit of their arrival (the act is partitioned once). The run
 *   removes the act and the parts when that commit closes.
 *
 * At the end, the run reads every constraint on stored records (a constraint over a kept shape) on the settled state, and the required references of the deleted records.
 * The run never guesses. A statement that the run cannot work out (a `for each` block, a value that the evaluator cannot decide) ends the run as
 * [TransactionResult.CannotRun] with the reason. A run that goes deeper or longer than the bounds ends as [TransactionResult.CutShort].
 */

/** What starts a transaction. */
sealed interface TransactionStart {
    /**
     * A scheduled firing: the rule [rule] fires for the record [record] of the books. A tick re-checks, so the condition of the rule must hold for the
     * record on the books. The firing is the first commit of the transaction.
     */
    data class Scheduled(val rule: String, val record: Int) : TransactionStart

    /**
     * A firing in the middle of a transaction: the rule [rule] fires for the record [record] of the state, in which the condition of the rule holds, and
     * the run follows the firing and its consequences. The state is the state that the rule reads, which need not be a settled state, so the run checks
     * only that the condition of the rule holds for the record. Siblings that other firings of the same transaction would run later are not part of the run.
     */
    data class Direct(val rule: String, val record: Int) : TransactionStart

    /**
     * A tick of a schedule fires [rule], a rule in the exit form (`when leaving R on <schedule>`), for [record], which belonged to R under the clock of the
     * schedule's previous tick, [previousTick], and does not belong now. The runtime picks the leavers of a tick this way (`TickRunner.subjectsOf`).
     */
    data class ScheduledLeaving(val rule: String, val record: Int, val previousTick: TickMoment) : TransactionStart

    /**
     * An arriving act: [records] holds the act and the parts that arrive with the act, all with ids that the books do not use. The records land together
     * in the commit of the arrival. The door (the refusals over the act, and the constraints that no rule moves) is not part of the run.
     */
    data class Arrival(val records: List<ExampleRecord>) : TransactionStart
}

/** One firing of a rule for a record. [depth] counts the commits from the start of the cascade, so the first firing is at depth 1. */
/** The clock at the moment a schedule last ticked: the reading of `now` and of `today`. */
data class TickMoment(val now: ExDateTime, val today: ExDate)

/** One firing that a tick makes: [rule] fires for [record], and [leaving] says that the rule names the schedule in the exit form. */
data class ScheduledFiring(val rule: String, val record: Int, val leaving: Boolean = false)

data class Firing(val rule: String, val record: Int, val shape: String, val depth: Int) {
    override fun toString() = "$rule for #$record ($shape)"
}

/**
 * A write that a firing makes to a record that already exists: the assignment of [field] on [record], or the deletion of [record] (then [field] is null).
 * [before] is the state just before the commit of the firing, which is the state that the firing reads, so a caller can ask whether the record was a member
 * of a refinement at that moment.
 */
data class WriteEvent(val rule: String, val record: Int, val field: String?, val before: Example) {
    val deletes get() = field == null
}

/**
 * A firing that fails because a required field gets an absent value (Reference section 14): the rule [rule] fires for the record [record], and the creation of a [shape]
 * record, or an assignment to a record of that shape, gives the required field [field] an absence (a selection that matched nothing). A failed firing undoes the commit
 * of the transaction that it belongs to, so the run reports the failure beside the broken constraints, and the transaction does not settle clean.
 */
data class FailedFiring(val rule: String, val record: Int, val shape: String, val field: String) {
    val label get() = "the firing of $rule fails: the required field $shape.$field is given an absent value"
}

/** A constraint that the settled state breaks, with the records that break the constraint. */
data class BrokenConstraint(val label: String, val records: List<Int>) {
    override fun toString() = "$label: broken by ${records.joinToString(", ") { "#$it" }}"
}

/** The bounds that cut a transaction run short. */
enum class RunBound {
    /** A firing would be a commit deeper in the cascade than the cascade depth allows. */
    CASCADE_DEPTH,

    /** The cascade has more firings than the run allows. */
    FIRINGS,
}

/** What a transaction run ended with. [firings] lists every commit of the run in the order that the commits ran. */
sealed interface TransactionResult {
    val firings: List<Firing>

    /** The firings that wait behind `after commit`, each a transaction of its own that the run does not follow. */
    val queued: List<Firing>

    /** The cascade ended: no rule fired any more. [broken] holds the constraints and the required references that the [state] breaks, and is empty when the settled state is clean. */
    data class Settled(
        override val firings: List<Firing>,
        override val queued: List<Firing>,
        val state: Example,
        val deleted: List<Int>,
        val broken: List<BrokenConstraint>,
        /** Every assignment and deletion of an existing record that the firings made, in the order of the commits. */
        val writes: List<WriteEvent> = emptyList(),
        /** The firings that gave a required field an absent value. Each one is also listed in [broken], because the transaction cannot be kept. */
        val failed: List<FailedFiring> = emptyList(),
    ) : TransactionResult

    /**
     * The run reached the bound [bound] before the cascade ended, so the run says nothing about the end state. [rule] is the rule whose firing would pass the
     * bound, or null when the bound is about no one rule.
     */
    data class CutShort(override val firings: List<Firing>, override val queued: List<Firing>, val why: String, val bound: RunBound, val rule: String?) : TransactionResult

    /** The run met something that the run does not do or cannot decide, and stopped. [rule] is the rule that [why] is about, or null when [why] is about no one rule. */
    data class CannotRun(override val firings: List<Firing>, override val queued: List<Firing>, val why: String, val rule: String?) : TransactionResult

    /** A text for a report: the firings indented by depth, then the settled state and the broken constraints, or the reason that the run stopped. */
    fun report(): String = buildString {
        appendLine(when (this@TransactionResult) {
            is Settled -> "settled"
            is CutShort -> "cut short: $why"
            is CannotRun -> "cannot run: $why"
        })
        appendLine(if (firings.isEmpty()) "firings: none" else "firings:")
        firings.forEach { appendLine("  ".repeat(it.depth) + it) }
        if (queued.isNotEmpty()) appendLine("queued after commit: ${queued.joinToString(", ")}")
        if (this@TransactionResult is Settled) {
            appendLine("settled state:")
            state.toString().lines().filter { it.isNotEmpty() }.forEach { appendLine("  $it") }
            if (deleted.isNotEmpty()) appendLine("deleted: ${deleted.joinToString(", ") { "#$it" }}")
            if (broken.isEmpty()) appendLine("broken constraints: none") else {
                appendLine("broken constraints:")
                broken.forEach { appendLine("  $it") }
            }
        }
    }.trimEnd()
}

/**
 * The default for how deep a cascade may go: the most commits that one transaction may chain. The first firing is commit 1, and each rule that fires
 * because of the writes of an earlier commit adds one more. A path that needs more commits than this ends as [TransactionResult.CutShort], and the checker
 * reports "could not tell". The command line flag `--cascade-depth` raises the limit.
 */
const val DEFAULT_CASCADE_DEPTH = 4

/**
 * Runs transactions of the spec in [conditions]. A cascade deeper than [depthBound] commits, or with more than [firingBound] firings, ends as
 * [TransactionResult.CutShort].
 */
class TransactionRun(
    private val conditions: Conditions,
    private val reading: AbsentMembership = AbsentMembership.NOT_IN_ANY,
    private val depthBound: Int = DEFAULT_CASCADE_DEPTH,
    private val firingBound: Int = 200,
    /**
     * When true, a deletion lets go of the optional references that point at the deleted record: in the commit that deletes the record, every optional
     * `one` field that holds the record is set to absent (Reference section 6 and 12: only a required reference holds its target, and the other kinds
     * let go). The default is false, which keeps a pointer that dangles, as the earlier runs did. The witness search turns the option on.
     */
    private val releaseOptionalReferences: Boolean = false,
    /**
     * When true, the run reads the compact creation `Shape for <record> name: value ...`: the record fills the one stored field of the new shape whose type accepts
     * the record's shape (Reference section 14). The default is false, and the run then stops with [TransactionResult.CannotRun] at such a creation, as the earlier runs did.
     * The run still stops when no field or more than one field takes the record.
     */
    private val readCompactFor: Boolean = false,
    /**
     * When true, the run reads a `for each` block that runs no times: before a rule fires, the run checks that the first source of every block that is not nested in
     * another block is empty for the record, and then the run skips the block. When a source is not empty, or the evaluator cannot decide, the run stops with
     * [TransactionResult.CannotRun], so the run never guesses what a block that runs would do. The default is false, and the run then stops at every block.
     */
    private val runEmptyLoops: Boolean = false,
    /**
     * When true, the run reads a creation that the body names with `as`, and a later creation that takes the name as the whole value of a field. The run gives each
     * created record the id that the landing of the writes will give, and the field then points at the record. The default is false, and the run then stops at a
     * named creation.
     */
    private val runNamedCreations: Boolean = false,
    /**
     * When true, the run stops after the commit of the first firing: the rules that the commit sets off do not fire, and the state of the result is the state right after
     * that commit. The default is false, and the run then follows the whole cascade. A question about what one body does to its record (does the record enter a condition
     * at that commit?) needs the state at the commit, because a rule that the commit sets off may write the record again.
     */
    private val stopAfterFirstCommit: Boolean = false,
) {
    private val model = conditions.model
    private val checker = RefusalChecker(conditions, reading)

    /** Raised when the run cannot go on, with the sentence that says why; [rule] is the rule that the sentence is about, or null when the sentence is about no one rule. */
    private class Cannot(why: String, val rule: String? = null) : RuntimeException(why, null, false, false)

    /** Raised when the run reaches the bound [bound]; [rule] is the rule whose firing would pass the bound, or null when the bound is about no one rule. */
    private class Bound(why: String, val bound: RunBound, val rule: String? = null) : RuntimeException(why, null, false, false)

    /** Runs the transaction that [start] begins on the books [books], which are a settled state. */
    fun run(books: Example, start: TransactionStart): TransactionResult = Run(books).go(start)

    private val membership = Evaluator(conditions, reading)

    /**
     * Whether the record [id] of [books] belongs to the condition of the rule [rule], or null when the evaluator cannot decide (the reason is in
     * [membershipWhy]). A record that is not in the books, or has another shape than the rule is about, does not belong.
     */
    fun isMember(books: Example, rule: String, id: Int): Boolean? {
        val resolved = conditions.rules.firstOrNull { it.name == rule } ?: return false
        val record = books.record(id) ?: return false
        if (!aboutShape(resolved, record.shape)) return false
        return membership.holds(books, id, conditions.expanded(resolved.condition))
    }

    /** The reason for the last null answer of [isMember]. */
    val membershipWhy: String? get() = membership.why

    /**
     * The firings that a tick of the schedule [schedule] makes on [books], in the order of the rules of the spec. A rule that names the schedule with an entry
     * condition fires once for each current member of the condition. A rule that names the schedule in the exit form fires once for each record that belonged to
     * the condition under the clock of the schedule's previous tick, [previousTick], and does not belong now, as the runtime picks the leavers of a tick. Without
     * [previousTick] such a rule is listed in [ScheduledFirings.unsupported]. A rule that the evaluator cannot decide for some record is also listed there.
     */
    fun scheduledFirings(books: Example, schedule: String, previousTick: TickMoment? = null): ScheduledFirings {
        val firings = mutableListOf<ScheduledFiring>()
        val unsupported = mutableListOf<FiringNotRun>()
        for (rule in conditions.rules) {
            if (schedule !in rule.decl.triggers) continue
            val leaving = rule.decl.trigger.exit
            if (leaving && previousTick == null) { unsupported += FiringNotRun(rule.name, "the rule ${rule.name} names the schedule $schedule in the exit form"); continue }
            val atPreviousTick = previousTick?.let { moment -> Example(books.records, moment.now, moment.today, books.showClock) }
            for (record in books.records) {
                if (!aboutShape(rule, record.shape)) continue
                when (firesAtTick(books, atPreviousTick, rule.name, record.id)) {
                    true -> firings += ScheduledFiring(rule.name, record.id, leaving)
                    false -> {}
                    null -> unsupported += FiringNotRun(rule.name, "the condition of ${rule.name} for record #${record.id}: ${membership.why ?: "the evaluator could not decide"}")
                }
            }
        }
        return ScheduledFirings(firings, unsupported)
    }

    /**
     * Whether a tick fires [rule] for the record [id]: for an entry rule, the record belongs to the condition now; for a rule in the exit form, the record
     * belonged at the previous tick, [atPreviousTick], and does not belong now. Null when the evaluator cannot decide.
     */
    fun firesAtTick(books: Example, atPreviousTick: Example?, rule: String, id: Int): Boolean? {
        val resolved = conditions.rules.firstOrNull { candidate -> candidate.name == rule } ?: return false
        val memberNow = isMember(books, rule, id) ?: return null
        if (!resolved.decl.trigger.exit) return memberNow
        val memberBefore = isMember(atPreviousTick ?: return null, rule, id) ?: return null
        return memberBefore && !memberNow
    }

    /** The answer of [scheduledFirings]. */
    data class ScheduledFirings(val firings: List<ScheduledFiring>, val unsupported: List<FiringNotRun>)

    /** A rule that a tick may fire and that the run does not run: [rule], and the sentence [why] that says why. */
    data class FiringNotRun(val rule: String, val why: String)

    private fun sameShape(shape: String, base: String): Boolean {
        val named = setOf(base) + model.basesOf(base)
        return shape in named || model.basesOf(shape).any { it in named }
    }

    private fun aboutShape(rule: ResolvedRule, shape: String) = rule.bases.any { sameShape(shape, it) }

    private fun firesOnCommit(rule: ResolvedRule) = rule.decl.preposition != "after" && rule.decl.triggers.all { it == "commit" }

    private fun firesAfterCommit(rule: ResolvedRule) = rule.decl.preposition == "after" && rule.decl.triggers.all { it == "commit" }


    /** One question about the body of the rule named [rule], read for a record of the shape [recordShape]. */
    private data class RuleOnShape(val rule: String, val recordShape: String)

    /** A record that a run deleted: the id of the record, and the shape that the record had. */
    private data class DeletedByRun(val id: Int, val shape: String)

    /** A rule that a commit sets off to fire on commit, for the record whose id is [record]. */
    private data class RuleSetOff(val rule: ResolvedRule, val record: Int)

    /** A field of a named creation that holds a name, as the body is planned: the position of the creation in the plan, the field, and the name the field holds. */
    private data class NameField(val creationPosition: Int, val field: String, val name: String)

    /** A creation that the body names with `as`: the name, and the position of the creation in the plan. */
    private data class NamedCreation(val name: String, val position: Int)

    /** A field of a named creation that holds a name: the position of the creation in the plan, the field, and the position of the creation that the name stands for. */
    private data class NameLink(val creationPosition: Int, val field: String, val targetPosition: Int)

    /** The fields that hold a name in the body of the rule named [rule], from the plan of the body made last. */
    private data class RuleNameLinks(val rule: String, val links: List<NameLink>)

    /** One run: the current state, and everything that the run has seen so far. */
    private inner class Run(books: Example) {
        private val evaluator = Evaluator(conditions, reading)
        private val capturedValues = CapturedValues(conditions, evaluator, ::sameShape)
        private var state = books
        private val firings = mutableListOf<Firing>()
        private val queued = mutableListOf<Firing>()
        private val writeEvents = mutableListOf<WriteEvent>()
        private val failedFirings = mutableListOf<FailedFiring>()

        /** The records that the run has deleted, with the shape that each had, in the order of deletion. */
        private val deletedRecords = mutableListOf<DeletedByRun>()

        /** The ids of the transient arrival, which take part only in the commit of the arrival. */
        private var frozen: Set<Int> = emptySet()

        /** One more than the highest id that the run has seen, so that a created record never takes the id of a deleted record. */
        private var nextId = highestId(books) + 1

        /** For each rule and shape of record, the planned writes of the body of the rule. */
        private val plans = KeptAnswers<RuleOnShape, List<PlannedWrite>>()

        /** For each rule and shape of record, the conditions that say each outer `for each` block runs no times for the subject: the first source has no element, or the range is backwards. */
        private val emptyLoops = KeptAnswers<RuleOnShape, List<Condition>>()

        /** For each rule with named creations, the fields that hold a name, at most one entry for each rule. */
        private val nameLinks = mutableListOf<RuleNameLinks>()

        fun go(start: TransactionStart): TransactionResult = try {
            when (start) {
                is TransactionStart.Scheduled -> startWith(start.rule, start.record, "a tick re-checks only entry rules, so a firing of")
                is TransactionStart.ScheduledLeaving -> startLeaving(start)
                is TransactionStart.Direct -> startWith(start.rule, start.record, "a firing of")
                is TransactionStart.Arrival -> arrival(start)
            }
            settle()
        } catch (cannot: Cannot) {
            TransactionResult.CannotRun(firings.toList(), queued.toList(), cannot.message ?: "the run cannot go on", cannot.rule)
        } catch (bound: Bound) {
            TransactionResult.CutShort(firings.toList(), queued.toList(), bound.message ?: "the run reached a bound", bound.bound, bound.rule)
        }

        private fun highestId(example: Example) = example.records.maxOfOrNull { it.id } ?: -1

        // ── The two ways to start ───────────────────────────────────────────

        private fun startWith(ruleName: String, record: Int, why: String) {
            val rule = conditions.rules.firstOrNull { it.name == ruleName } ?: throw Cannot("the spec has no rule named $ruleName", ruleName)
            if (rule.decl.trigger.exit) {
                throw Cannot("the rule ${rule.name} fires for records that leave a state, and $why ${rule.name} cannot start from one state alone", rule.name)
            }
            if (state.record(record) == null) throw Cannot("the books have no record #$record")
            if (!member(state, record, rule)) {
                throw Cannot("the rule ${rule.name} does not fire for record #$record, because the condition of the rule does not hold for the record in the state", rule.name)
            }
            fire(rule, record, depth = 1, inherited = emptySet())
        }

        /** Fires a rule in the exit form for a record that belonged to the rule's condition at the schedule's previous tick and does not belong now. */
        private fun startLeaving(start: TransactionStart.ScheduledLeaving) {
            val rule = conditions.rules.firstOrNull { it.name == start.rule } ?: throw Cannot("the spec has no rule named ${start.rule}", start.rule)
            if (state.record(start.record) == null) throw Cannot("the books have no record #${start.record}")
            val atPreviousTick = Example(state.records, start.previousTick.now, start.previousTick.today, state.showClock)
            if (!member(atPreviousTick, start.record, rule) || member(state, start.record, rule)) {
                throw Cannot("the rule ${rule.name} does not fire for record #${start.record}, because the record did not leave the condition of the rule since the previous tick", rule.name)
            }
            fire(rule, start.record, depth = 1, inherited = emptySet())
        }

        private fun arrival(start: TransactionStart.Arrival) {
            val ids = start.records.map { it.id }
            if (ids.toSet().size != ids.size) throw Cannot("the arriving records share an id")
            ids.firstOrNull { state.record(it) != null }?.let { throw Cannot("the arriving record #$it has the id of a record of the books") }
            val before = state
            state = Example(before.records + start.records, before.now, before.today, before.showClock)
            nextId = maxOf(nextId, highestId(state) + 1)
            frozen = start.records.filter { it.shape in model.transients }.map { it.id }.toSet()
            process(before, deleted = emptySet(), inherited = emptySet(), depth = 0)
            // The commit of the arrival closes: the transient act and its parts leave the state.
            if (frozen.isNotEmpty()) state = without(state, frozen)
        }

        private fun without(example: Example, ids: Set<Int>) =
            Example(example.records.filter { it.id !in ids }, example.now, example.today, example.showClock)

        // ── One commit: the firings that the commit sets off, and the commits of those firings ──

        /**
         * Processes the commit that took the state [before] to the current state. [deleted] holds the records that the commit deleted, and [inherited]
         * holds the records that earlier commits of the cascade deleted, which no longer belong to any state. [depth] is the depth of the commit.
         */
        private fun process(before: Example, deleted: Set<Int>, inherited: Set<Int>, depth: Int) {
            if (stopAfterFirstCommit) return
            val setOff = firingsOf(before, state, deleted, inherited, depth)
            val nowGone = inherited + deleted
            for ((rule, id) in setOff) fire(rule, id, depth + 1, nowGone)
        }

        /** Fires [rule] for the record [id] as a commit of its own at [depth]: reads the state before, lands the writes together, and processes the commit. */
        private fun fire(rule: ResolvedRule, id: Int, depth: Int, inherited: Set<Int>) {
            val record = state.record(id) ?: throw Cannot("the rule ${rule.name} fires for record #$id, which is not in the state", rule.name)
            if (depth > depthBound) {
                throw Bound("the firing of ${rule.name} for #$id would be commit $depth of the cascade, and the bound is $depthBound commits", RunBound.CASCADE_DEPTH, rule.name)
            }
            if (firings.size >= firingBound) throw Bound("the cascade has more than $firingBound firings, and the run stops at that bound", RunBound.FIRINGS)
            firings += Firing(rule.name, id, record.shape, depth)
            val before = state
            if (runEmptyLoops) checkLoopsRunNoTimes(rule, id, record.shape)
            val resolvedWrites = try {
                checker.resolve(before, planOf(rule, record.shape), id)
            } catch (undecided: RefusalChecker.Undecided) {
                throw Cannot("the body of ${rule.name} for record #$id: ${undecided.message}", rule.name)
            }
            val writes = pointNamesAtCreations(rule, resolvedWrites)
            for (write in writes) when (write) {
                is Write.Create -> write.absentRequired.forEach { failedFirings += FailedFiring(rule.name, id, write.shape, it) }
                is Write.Assign -> if (write.absentRequired) failedFirings += FailedFiring(rule.name, id, before.record(write.record)?.shape ?: "?", write.field)
                is Write.Delete, is Write.AssignMany -> {}
            }
            val deletes = writes.filterIsInstance<Write.Delete>().map { it.record }
            for (write in writes) when (write) {
                is Write.Assign -> writeEvents += WriteEvent(rule.name, write.record, write.field, before)
                is Write.AssignMany -> writeEvents += WriteEvent(rule.name, write.record, write.field, before)
                is Write.Delete -> writeEvents += WriteEvent(rule.name, write.record, null, before)
                is Write.Create -> {}
            }
            val others = writes.filter { it !is Write.Delete }
            nextId = maxOf(nextId, highestId(state) + 1)
            state = ApplyWrite.apply(state, others, nextId)
            nextId = maxOf(nextId, highestId(state) + 1)
            for (deletedId in deletes) if (deletedRecords.none { deletedRecord -> deletedRecord.id == deletedId }) deletedRecords += DeletedByRun(deletedId, before.record(deletedId)?.shape ?: "?")
            if (releaseOptionalReferences && deletes.isNotEmpty()) state = release(state, deletes.toSet(), before)
            process(before, deletes.toSet(), inherited, depth)
            // The commit closes: a deleted record leaves the state.
            if (deletes.isNotEmpty()) state = without(state, deletes.toSet())
        }

        /** Stops the run unless every outer `for each` block of [rule] runs no times for the record [id]. */
        private fun checkLoopsRunNoTimes(rule: ResolvedRule, id: Int, recordShape: String) {
            for (empty in emptyLoopsOf(rule, recordShape)) {
                when (evaluator.holds(state, id, empty)) {
                    true -> {}
                    false -> throw Cannot("the rule ${rule.name} has a `for each` block that runs for record #$id, and the run reads only a block that runs no times", rule.name)
                    null -> throw Cannot("the run cannot tell whether a `for each` block of ${rule.name} runs for record #$id: ${evaluator.why ?: "the evaluator could not decide"}", rule.name)
                }
            }
        }

        /** Lets go of the optional references that point at a record of [gone]. A required reference keeps the pointer, so that the end check can find it. */
        private fun release(example: Example, gone: Set<Int>, before: Example): Example {
            val records = example.records.map { record ->
                val letGo = record.links.filter { (field, target) -> target in gone && !isHolding(record.shape, field, target!!, before) }.map { (field, _) -> field }.toSet()
                if (letGo.isEmpty()) record
                else ExampleRecord(
                    record.id, record.shape, record.label, record.values,
                    record.links.changed { field, target -> if (field in letGo) null else target }, record.many,
                )
            }
            return Example(records, example.now, example.today, example.showClock)
        }

        /** Whether the field [field] of a record of [shape] is a required reference that holds the deleted record [target]. */
        private fun isHolding(shape: String, field: String, target: Int, before: Example): Boolean {
            val targetShape = before.record(target)?.shape ?: return false
            return model.holdingFields(targetShape).any { holding -> sameShape(shape, holding.shape) && holding.field == field }
        }

        // ── Which rules fire for a commit ───────────────────────────────────

        private fun firingsOf(before: Example, after: Example, deleted: Set<Int>, inherited: Set<Int>, depth: Int): List<RuleSetOff> {
            val out = mutableListOf<RuleSetOff>()
            for (rule in conditions.rules) {
                val toRun = firesOnCommit(rule)
                if (!toRun && !firesAfterCommit(rule)) continue
                val candidate = { id: Int -> id !in inherited && id !in deleted && !(depth > 0 && id in frozen) }
                val ids = if (!rule.decl.trigger.exit) entering(rule, before, after, candidate) else leaving(rule, before, after, deleted, candidate)
                for (id in ids) {
                    if (toRun) out += RuleSetOff(rule, id)
                    else queued += Firing(rule.name, id, after.record(id)?.shape ?: before.record(id)?.shape ?: "?", depth + 1)
                }
            }
            return out
        }

        /** The records of [after] that enter the condition of [rule]: members after the commit that were not members before. */
        private fun entering(rule: ResolvedRule, before: Example, after: Example, candidate: (Int) -> Boolean): List<Int> {
            val ids = mutableListOf<Int>()
            for (record in after.records) {
                if (!aboutShape(rule, record.shape) || !candidate(record.id)) continue
                if (!member(after, record.id, rule)) continue
                if (before.record(record.id) != null && member(before, record.id, rule)) continue
                ids += record.id
            }
            return ids
        }

        /** The records that leave the condition of [rule], or that the commit deleted, for each way of leaving that the trigger names. */
        private fun leaving(rule: ResolvedRule, before: Example, after: Example, deleted: Set<Int>, candidate: (Int) -> Boolean): List<Int> {
            val ids = mutableListOf<Int>()
            val trigger = rule.decl.trigger
            if (trigger.onPredicateExit) {
                for (record in before.records) {
                    if (!aboutShape(rule, record.shape) || !candidate(record.id) || after.record(record.id) == null) continue
                    if (member(before, record.id, rule) && !member(after, record.id, rule)) ids += record.id
                }
            }
            if (trigger.onDeletion) {
                for (id in deleted.sorted()) {
                    val record = before.record(id) ?: continue
                    if (aboutShape(rule, record.shape) && member(before, id, rule)) ids += id
                }
            }
            return ids
        }

        /** Whether the record [id] of [example] belongs to the condition of [rule]. The answer is false for a record that is not in the example or has another shape. */
        private fun member(example: Example, id: Int, rule: ResolvedRule): Boolean {
            val record = example.record(id) ?: return false
            if (!aboutShape(rule, record.shape)) return false
            val condition = conditions.expanded(rule.condition)
            return evaluator.holds(example, id, condition)
                ?: throw Cannot("the condition of the rule ${rule.name} for record #$id: ${evaluator.why ?: "the evaluator could not decide"}", rule.name)
        }

        // ── The body of a rule, as planned writes ───────────────────────────

        /**
         * Fills in the fields that hold a name of a named creation. The writes land in order, and each creation takes the next free id, so the id of the k-th creation is
         * the first free id plus k. The first free id is the one that the landing of this commit uses (see the call of [ApplyWrite.apply] in [fire]).
         */
        private fun pointNamesAtCreations(rule: ResolvedRule, writes: List<Write>): List<Write> {
            val links = nameLinks.firstOrNull { ruleLinks -> ruleLinks.rule == rule.name }?.links.orEmpty()
            if (links.isEmpty()) return writes
            val first = maxOf(nextId, highestId(state) + 1)
            val ordinal = HashMap<Int, Int>()
            writes.forEachIndexed { position, write -> if (write is Write.Create) ordinal[position] = ordinal.size }
            return writes.mapIndexed { position, write ->
                val mine = links.filter { link -> link.creationPosition == position }
                if (write !is Write.Create || mine.isEmpty()) write
                else Write.Create(write.shape, write.values + FieldValues(mine.associate { link -> link.field to ExRecordRef(first + ordinal.getValue(link.targetPosition)) }), write.absentRequired)
            }
        }

        /**
         * The base shape of [rule] that the record the rule fires for counts as, which is the shape the body is read on. A rule over a shape that several
         * shapes take has several bases, and the record's own shape picks one of them.
         */
        private fun subjectOf(rule: ResolvedRule, recordShape: String): String =
            rule.bases.singleOrNull()
                ?: rule.bases.firstOrNull { base -> base == recordShape || base in model.basesOf(recordShape) }
                ?: throw Cannot("the rule ${rule.name} fires for a $recordShape, which is none of the shapes the rule is about, so the run cannot tell what the rule writes", rule.name)

        private fun emptyLoopsOf(rule: ResolvedRule, recordShape: String): List<Condition> = emptyLoops.answerTo(RuleOnShape(rule.name, recordShape)) {
            val subject = subjectOf(rule, recordShape)
            rule.decl.body.filterIsInstance<ForEach>().map { block ->
                val empty = emptyBlockExpr(block) ?: throw Cannot("the rule ${rule.name} has a `for each` block whose first source the run cannot read", rule.name)
                val condition = try {
                    conditions.writtenCondition(empty, subject)
                } catch (error: RuntimeException) {
                    throw Cannot("the rule ${rule.name} reads ${Printer.expr(empty)}, which the run cannot resolve: ${error.message}", rule.name)
                }
                condition.unresolvedReasons().firstOrNull()?.let { throw Cannot("the rule ${rule.name} reads ${Printer.expr(empty)}, which is not resolved: $it", rule.name) }
                condition
            }
        }

        private fun planOf(rule: ResolvedRule, recordShape: String): List<PlannedWrite> = plans.answerTo(RuleOnShape(rule.name, recordShape)) {
            val subject = subjectOf(rule, recordShape)
            val refinedAs = (rule.decl.condition as? RefName)?.name?.takeIf { it in model.refinements }
            val value = { expr: velle.Expr -> readValue(rule, subject, refinedAs, expr) }
            val body = PlannedBody()
            for (item in rule.decl.body) {
                when (item) {
                    ThenMarker -> {}
                    is Assignment -> body.plan += plannedAssignment(rule, subject, item, value)
                    is Creation -> planCreation(rule, subject, item, body, value)
                    is DeleteStmt -> {
                        if (deletesSeveral(model, subject, item)) throw Cannot("the rule ${rule.name} deletes the records of a collection, which the run does not follow", rule.name)
                        body.plan += PlannedWrite.Delete(value(item.target))
                    }
                    is ForEach -> if (!runEmptyLoops) throw Cannot("the rule ${rule.name} has a `for each` block, which the run does not read", rule.name)
                }
            }
            val links = body.links.map { nameField ->
                val target = body.namedCreations.lastOrNull { named -> named.name == nameField.name }?.position
                    ?: throw Cannot("the rule ${rule.name} reads the name ${nameField.name}, which no creation of the body binds", rule.name)
                NameLink(nameField.creationPosition, nameField.field, target)
            }
            nameLinks.removeAll { ruleLinks -> ruleLinks.rule == rule.name }
            nameLinks += RuleNameLinks(rule.name, links)
            body.plan
        }

        /**
         * The writes of a body as the plan is built: the planned writes, the position in the plan of each creation that the body names (so that a later
         * creation can point at the record that the creation makes), and the fields that hold such a name.
         */
        private inner class PlannedBody {
            val plan = mutableListOf<PlannedWrite>()
            val namedCreations = mutableListOf<NamedCreation>()
            val links = mutableListOf<NameField>()
        }

        /** The value of [expr] in the state that [rule] reads about a record of [subject], or a stop when the run cannot resolve the expression. */
        private fun readValue(rule: ResolvedRule, subject: String, refinedAs: String?, expr: velle.Expr): Value {
            val written = try {
                conditions.writtenValue(expr, subject, refinedAs)
            } catch (error: RuntimeException) {
                throw Cannot("the rule ${rule.name} reads ${Printer.expr(expr)}, which the run cannot resolve: ${error.message}", rule.name)
            }
            written.unresolvedReasons().firstOrNull()?.let { throw Cannot("the rule ${rule.name} reads ${Printer.expr(expr)}, which is not resolved: $it", rule.name) }
            return written
        }

        private fun plannedAssignment(rule: ResolvedRule, subject: String, item: Assignment, value: (velle.Expr) -> Value): PlannedWrite {
            if (item.filter != null) throw Cannot("the rule ${rule.name} assigns through a filtered left side, so the rule writes many records", rule.name)
            val prefix = if (item.target.segs.isEmpty()) PathExpr("this") else PathExpr(item.target.root, item.target.segs.dropLast(1))
            val field = if (item.target.segs.isEmpty()) item.target.root else item.target.segs.last().name
            return if (holdsManyRecords(rule, subject, prefix, field)) PlannedWrite.AssignMany(value(prefix), field, manySourceOf(rule, subject, item.value, value))
                else PlannedWrite.Assign(value(prefix), field, value(item.value))
        }

        private fun planCreation(rule: ResolvedRule, subject: String, item: Creation, body: PlannedBody, value: (velle.Expr) -> Value) {
            if (item.forExpr != null && !readCompactFor) throw Cannot("the rule ${rule.name} creates a ${item.shape} with the compact form `for`, which the run does not read", rule.name)
            if (item.alias != null && !runNamedCreations) throw Cannot("the rule ${rule.name} names the ${item.shape} that the rule creates with `as`, which the run does not read", rule.name)
            val given = linkedMapOf<String, Value>()
            for (field in item.fields) {
                val fieldValue = field.value
                val named = runNamedCreations && fieldValue is PathExpr && fieldValue.segs.isEmpty() && fieldValue.root in bodyNames(rule)
                if (named) body.links += NameField(body.plan.size, field.name, (fieldValue as PathExpr).root) else given[field.name] = value(fieldValue)
            }
            if (item.forExpr != null) givePathToField(rule, subject, item, given, value)
            item.alias?.let { alias -> body.namedCreations += NamedCreation(alias, body.plan.size) }
            body.plan += PlannedWrite.Create(item.shape, FieldValues(given))
        }

        /** Gives the record of the compact form `for <record>` to the one field of the created shape that takes the record's shape. */
        private fun givePathToField(rule: ResolvedRule, subject: String, item: Creation, given: MutableMap<String, Value>, value: (velle.Expr) -> Value) {
            val path = item.forExpr as? PathExpr ?: throw Cannot("the rule ${rule.name} creates a ${item.shape} for something that is not a path", rule.name)
            val targetShape = if (path.root == "this" && path.segs.isEmpty()) subject else runCatching { model.pathElementShape(path, subject) }.getOrNull()
                ?: throw Cannot("the rule ${rule.name} creates a ${item.shape} for ${Printer.expr(path)}, whose shape the run cannot tell", rule.name)
            val fields = model.typeMatchedFields(item.shape, targetShape).filter { it !in given }
            val field = fields.singleOrNull() ?: throw Cannot("the rule ${rule.name} creates a ${item.shape} for a $targetShape, and ${fields.size} fields of the ${item.shape} take a $targetShape", rule.name)
            given[field] = value(path)
        }

        /** Whether [field] of the record that [holder] names, read about a record of [subject], holds many records. */
        private fun holdsManyRecords(rule: ResolvedRule, subject: String, holder: PathExpr, field: String): Boolean {
            val holderShape = if (holder.root == "this" && holder.segs.isEmpty()) subject
                else runCatching { model.pathElementShape(holder, subject) }.getOrNull() ?: return false
            val type = runCatching { model.membersOf(holderShape)[field]?.type }.getOrNull() ?: return false
            return ((type as? VType.Optional)?.inner ?: type) is VType.Coll
        }

        /**
         * The records that [expr] gives to a field that holds many records: a field that holds many records (`this.allergies`), the records of one such field
         * with a record or the records of another field added (`+`) or taken away (`-`), or the empty list `[]`. Any other form stops the run.
         */
        private fun manySourceOf(rule: ResolvedRule, subject: String, expr: velle.Expr, value: (velle.Expr) -> Value): ManySource = when {
            expr is ListLit && expr.items.isEmpty() -> ManySource.Empty
            expr is PathExpr && expr.segs.isNotEmpty() && holdsManyRecords(rule, subject, PathExpr(expr.root, expr.segs.dropLast(1)), expr.segs.last().name) ->
                ManySource.Held(value(PathExpr(expr.root, expr.segs.dropLast(1))), expr.segs.last().name)
            expr is Binary && expr.op == "+" -> ManySource.Joined(manySourceOf(rule, subject, expr.left, value), manyOrOne(rule, subject, expr.right, value))
            expr is Binary && expr.op == "-" -> ManySource.Without(manySourceOf(rule, subject, expr.left, value), manyOrOne(rule, subject, expr.right, value))
            else -> throw Cannot("the rule ${rule.name} gives a field that holds many records the value ${Printer.expr(expr)}, which the run does not read", rule.name)
        }

        /** The right side of `+` or `-` on a field that holds many records: the records of another such field, or one record. */
        private fun manyOrOne(rule: ResolvedRule, subject: String, expr: velle.Expr, value: (velle.Expr) -> Value): ManySource =
            runCatching { manySourceOf(rule, subject, expr, value) }.getOrElse { ManySource.One(value(expr)) }

        /** The `as` names that the creations of the body bind outside every block, in the order of the body. */
        private fun bodyNames(rule: ResolvedRule): List<String> = rule.decl.body.filterIsInstance<Creation>().mapNotNull { it.alias }

        // ── The end of the transaction ──────────────────────────────────────

        private fun settle(): TransactionResult {
            state = capturedValues.stamped(state)
            val broken = mutableListOf<BrokenConstraint>()
            val unreadable = mutableListOf<String>()
            conditions.constraints.forEachIndexed { index, constraint -> checkConstraint(index, constraint, broken, unreadable) }
            if (unreadable.isNotEmpty()) throw Cannot(unreadable.joinToString("; "))
            for ((id, shape) in deletedRecords) {
                for (holder in model.holdingFields(shape)) {
                    val holders = state.records.filter { sameShape(it.shape, holder.shape) && it.links[holder.field] == id }
                    if (holders.isEmpty()) continue
                    broken += BrokenConstraint("required reference ${holder.shape}.${holder.field}, which holds a $shape record (#$id was deleted)", holders.map { it.id })
                }
            }
            for (failed in failedFirings) broken += BrokenConstraint(failed.label, listOf(failed.record))
            return TransactionResult.Settled(firings.toList(), queued.toList(), state, deletedRecords.map { deletedRecord -> deletedRecord.id }, broken, writeEvents.toList(), failedFirings.toList())
        }

        /** Checks one constraint against the settled state, adding the records that break the constraint to [broken], or a reason to [unreadable]. */
        private fun checkConstraint(index: Int, constraint: ResolvedConstraint, broken: MutableList<BrokenConstraint>, unreadable: MutableList<String>) {
            if (model.isOverRequestsOnly(constraint.decl)) return
            val label = "${index + 1}: ${constraint.written}"
            val base = constraint.bases.singleOrNull()
            val expanded = conditions.expanded(constraint.condition)
            val unresolved = expanded.unresolvedReasons()
            if (base == null) { unreadable += "the constraint $label has no single base shape"; return }
            if (unresolved.isNotEmpty()) { unreadable += "the constraint $label has an unresolved part: ${unresolved.first()}"; return }
            val breakers = mutableListOf<Int>()
            for (record in state.records) {
                if (!sameShape(record.shape, base)) continue
                when (evaluator.holds(state, record.id, expanded)) {
                    true -> breakers += record.id
                    false -> {}
                    null -> unreadable += "the constraint $label for record #${record.id}: ${evaluator.why ?: "the evaluator could not decide"}"
                }
            }
            if (breakers.isNotEmpty()) broken += BrokenConstraint(label, breakers)
        }
    }
}
