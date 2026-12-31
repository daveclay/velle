package velle.prover.tableau

import velle.prover.conditions.Conditions
import java.math.BigDecimal
import java.util.PriorityQueue
import velle.Assignment
import velle.Creation
import velle.ForEach
import velle.Printer
import velle.StoredProp
import velle.VType

/*
 * A witness search. A finding of the checker rests on an example: books that meet the shapes and the constraints and nothing more. Nothing shows that
 * acts and rules can produce those books. The search looks for a witness: a sequence of transactions that starts from empty books and reaches a state from
 * which the start of the finding ends forbidden, with every step run by `TransactionRun` and the independent `Evaluator`, and never by the tableau.
 *
 * A step is one of three kinds:
 * - an act that arrives, with its fields and the parts that arrive with it, and the actor when the act names one (a record of the books, see `isMemberOfRefinement` and `Bootstrap`);
 * - a tick of a schedule, in which every rule that names the schedule fires for every current member of its condition, each firing as a transaction of its own;
 * - a seed, which puts a record of a shape that no act and no rule creates into the books (a record from outside Velle), or the first actor of a shape that only
 *   actors of the same shape can create.
 *
 * The rules of the world that the search follows:
 * - At the door, an act that a constraint over acts refuses is turned away and changes nothing. `TransactionRun` does not check the door, so the search does.
 * - A transaction whose settled end breaks a constraint is rolled back and changes nothing. A seed must meet every constraint, or the seed is not allowed.
 * - A firing behind `after commit` runs as a transaction of its own, after the first transaction is saved. The firing re-checks its condition on the saved state.
 * - A transaction that the run cannot run, or cuts short, ends the branch as unknown. The search never guesses what such a transaction would have done.
 * - The clock never goes backward. A tick may move the clock forward, to the reading of the guide or to a later day.
 *
 * The search is best-first. The guide is the example of the finding: a state scores higher when more records of the example, with more of their field values,
 * are present in the books, and an act or a seed is tried first when the rules that the act sets off can create the shapes or write the fields that the example
 * has and the books lack. The guide only orders the work. The target is always checked by a real run, so the guide cannot make a false witness.
 */

/** The limits of one search. */
data class WitnessBounds(
    /** At most this many steps (an act, a tick, or a seed) before the final one that reaches the target counts. */
    val maxSteps: Int = 12,
    val millis: Long = 10_000,
    /** At most this many candidate acts for an act that the guide marks as relevant, and for any other act, per state. */
    val relevantCandidates: Int = 24,
    val otherCandidates: Int = 4,
    val maxStates: Int = 20_000,
    /** The most commits that one transaction of the search may chain (see [DEFAULT_CASCADE_DEPTH]). */
    val cascadeDepth: Int = DEFAULT_CASCADE_DEPTH,
)

/** What kind of step started a transaction that the target looks at. */
enum class StepKind { ACT, TICK, AFTER_COMMIT, SEED }

/**
 * What the search looks for. [hit] is asked about every transaction that settles: [before] holds the books before the transaction, [kind] says how the
 * transaction began, and [result] is the settled run, which may have broken constraints (the transaction is then rolled back, and the target may still be met).
 */
class WitnessTarget(
    val describe: String,
    /**
     * Asked about a run that the cascade bound cuts short ([TransactionResult.CutShort]), or null when the target takes only settled transactions. The refusal targets leave
     * this null: a finding about the settled end of a transaction says nothing when the transaction never ends. The targets of the body questions about a record that comes back
     * to a rule set it, because there the return is the failure itself: a record may not come back to a rule within one act (OQ334), so a run in which the record comes back
     * is the failure whether or not the cascade would end later.
     */
    val hitCutShort: ((before: Example, kind: StepKind, result: TransactionResult.CutShort) -> Boolean)? = null,
    val hit: (before: Example, kind: StepKind, result: TransactionResult.Settled) -> Boolean,
) {
    companion object {
        /**
         * The own start of a finding: some transaction in which the rule [rule] fires and the settled end breaks the constraint [constraint]. A scheduled
         * finding needs the firing to come from a tick.
         */
        fun forFinding(rule: String, constraint: String, scheduled: Boolean) = WitnessTarget(
            "the rule $rule fires and the transaction ends breaking $constraint" + if (scheduled) " (a firing of a tick)" else "",
        ) { _, kind, result ->
            (!scheduled || kind == StepKind.TICK) && result.firings.any { it.rule == rule } && result.broken.any { sameConstraint(it.label, constraint) }
        }

        /**
         * The own start of a gate finding: some transaction in which the rule [rule] fires and, in one of its commits, deletes a record ([field] is null) or assigns [field]
         * of a record that was a member of [refinement] in the state just before that commit. [isMember] decides membership of a record in a state, and answers null when
         * the evaluator cannot tell, which does not count as a hit. [shapeOk] says whether a record of the given shape can be a member of the refinement.
         */
        fun forWrite(
            rule: String, refinement: String, field: String?,
            shapeOk: (String) -> Boolean, isMember: (Example, Int, String) -> Boolean?,
        ) = WitnessTarget(
            "the rule $rule fires and " + (if (field == null) "deletes" else "writes $field of") + " a record while the record is a member of $refinement",
        ) { _, _, result ->
            result.writes.any { write ->
                write.rule == rule && write.field == field && write.before.record(write.record)?.shape?.let(shapeOk) == true && isMember(write.before, write.record, refinement) == true
            }
        }

        /**
         * The own start of a required-field finding: some transaction in which the rule [rule] fires and gives the required field [field] an absent value (a selection that
         * matched nothing), so that the firing fails.
         */
        fun forFill(rule: String, field: String) = WitnessTarget(
            "the rule $rule fires and gives the required field $field an absent value",
        ) { _, _, result -> result.failed.any { it.rule == rule && it.field == field } }

        /**
         * The own start of a guard answer: some transaction that settles with no broken constraint (a rolled-back transaction changes nothing), in which the rule
         * [rule] fires for a record [x] whose shape passes [shapeOk], [x] is not deleted, and the condition of the rule still holds for [x] in the settled state.
         * [kinds] limits the steps that count: a rule on a schedule needs a tick, and a rule behind `after commit` needs the follow-up transaction; null accepts every kind.
         * [holds] decides the condition of the rule for a record in a state, and answers null when the evaluator cannot tell, which does not count as a hit.
         */
        fun forGuard(rule: String, kinds: Set<StepKind>?, shapeOk: (String) -> Boolean, holds: (Example, Int) -> Boolean?) = WitnessTarget(
            "the rule $rule fires for a record and, when the transaction settles, the record is still in the condition of the rule, or the record comes back to the rule" + kindWords(kinds),
            hitCutShort = { _, kind, result -> kindOk(kinds, kind) && comesBack(result.firings, rule, shapeOk) },
        ) { _, kind, result ->
            kindOk(kinds, kind) && result.broken.isEmpty() && (comesBack(result.firings, rule, shapeOk) || result.firings.any { firing ->
                firing.rule == rule && shapeOk(firing.shape) && firing.record !in result.deleted && holds(result.state, firing.record) == true
            })
        }

        /**
         * The own start of a taking-in answer: some transaction that settles with no broken constraint (see [tolerated] for the one exception), in which the rule [rule] fires for a record [x] whose shape passes
         * [shapeOk], [x] is not deleted, the other condition does not hold for [x] in the stored records before the transaction (a record that was absent before does not
         * count), and the other condition holds for [x] in the settled state. [holds] decides the other condition, with null for "cannot tell", which does not count.
         * The test looks at the whole transaction, so another rule of the same transaction may be the one that moves the record into the condition. The search accepts
         * that approximation.
         *
         * [tolerated] is the label of one constraint (as the broken constraints of a run label it) that the settled end may break. It is for the question that Velle's check
         * of a limit of one record asks. The failure that check reports is an act that the runtime refuses, because the rules created two records under the limit. A run
         * that shows the failure therefore always ends with the limit broken. The runtime rolls such a transaction back, so the transaction changes no stored records, and the
         * run is still one that the runtime produces from no stored records. With [tolerated] given, a transaction counts when every broken constraint is that one. With
         * [tolerated] null, a transaction with any broken constraint does not count.
         */
        fun forTakeIn(rule: String, kinds: Set<StepKind>?, shapeOk: (String) -> Boolean, entering: Set<String>, tolerated: String? = null, holds: (Example, Int) -> Boolean?) = WitnessTarget(
            "the rule $rule fires for a record that is outside the other condition before the transaction and inside the other condition after the transaction, or a rule of the other condition fires for the record after $rule" + kindWords(kinds),
            hitCutShort = { _, kind, result -> kindOk(kinds, kind) && takenInBy(result.firings, rule, shapeOk, entering) },
        ) { before, kind, result ->
            kindOk(kinds, kind) && result.broken.all { it.label == tolerated } && (takenInBy(result.firings, rule, shapeOk, entering) || result.firings.any { firing ->
                firing.rule == rule && shapeOk(firing.shape) && firing.record !in result.deleted && before.record(firing.record) != null &&
                    holds(before, firing.record) == false && holds(result.state, firing.record) == true
            })
        }

        /**
         * The own start of a creating-into answer: some transaction that settles with no broken constraint, in which the rule [rule] fires and the settled state holds a
         * record that was not in the stored records before the transaction, is not deleted, has a shape that passes [shapeOk] (a base shape of the condition), and meets
         * the condition. [holds] decides the condition, with null for "cannot tell", which does not count. As in [forTakeIn], the record may come from another rule of the
         * same transaction, and the search accepts that approximation.
         */
        fun forCreateInto(rule: String, kinds: Set<StepKind>?, shapeOk: (String) -> Boolean, entering: Set<String>, holds: (Example, Int) -> Boolean?) = WitnessTarget(
            "the rule $rule fires and the transaction leaves a new record that is in the condition, or a rule of the condition fires for a new record after $rule" + kindWords(kinds),
            hitCutShort = { before, kind, result -> kindOk(kinds, kind) && createdInto(before, result.firings, rule, shapeOk, entering) },
        ) { before, kind, result ->
            kindOk(kinds, kind) && result.broken.isEmpty() && (createdInto(before, result.firings, rule, shapeOk, entering) ||
                result.firings.any { it.rule == rule } && result.state.records.any { record ->
                    before.record(record.id) == null && record.id !in result.deleted && shapeOk(record.shape) && holds(result.state, record.id) == true
                })
        }

        /**
         * A firing that keeps every constraint: some transaction that settles with no broken constraint, in which the rule [rule] fires. Velle's check of a
         * rule beside a constraint (V41) asks whether every firing of a rule set off inside an act ends refused, and one such firing answers no.
         */
        fun forKeptFiring(rule: String) = WitnessTarget(
            "the rule $rule fires and the transaction ends breaking no constraint",
        ) { _, _, result -> result.broken.isEmpty() && result.firings.any { firing -> firing.rule == rule } }

        /** Whether the firings hold two firings of [rule] for one record whose shape passes [shapeOk]: the record came back to the rule. */
        private fun comesBack(firings: List<Firing>, rule: String, shapeOk: (String) -> Boolean): Boolean =
            firings.filter { it.rule == rule && shapeOk(it.shape) }.groupingBy { it.record }.eachCount().any { it.value >= 2 }

        /** Whether [rule] fires for a record and a rule of [entering] fires later, at a greater depth, for the same record (the firings are in the order of the commits). */
        private fun takenInBy(firings: List<Firing>, rule: String, shapeOk: (String) -> Boolean, entering: Set<String>): Boolean =
            firings.withIndex().any { (firingIndex, firing) ->
                firing.rule == rule && shapeOk(firing.shape) && firings.drop(firingIndex + 1).any { it.rule in entering && it.record == firing.record && it.depth > firing.depth }
            }

        /** Whether [rule] fires and a rule of [entering] fires later for a record that the books [before] lack, with a shape that passes [shapeOk]. */
        private fun createdInto(before: Example, firings: List<Firing>, rule: String, shapeOk: (String) -> Boolean, entering: Set<String>): Boolean {
            val first = firings.indexOfFirst { it.rule == rule }
            if (first < 0) return false
            // A later firing at the same depth may be a sibling, such as a second record that the arriving act brings, so only a firing at a greater depth counts as a consequence of the rule.
            return firings.drop(first + 1).any { it.rule in entering && it.depth > firings[first].depth && before.record(it.record) == null && shapeOk(it.shape) }
        }

        private fun kindOk(kinds: Set<StepKind>?, kind: StepKind) = kinds == null || kind in kinds
        private fun kindWords(kinds: Set<StepKind>?) = when {
            kinds == null -> ""
            StepKind.TICK in kinds -> " (a firing of a tick)"
            else -> " (a firing after the commit)"
        }

        /** Whether the label of a broken constraint in a run names the constraint of a finding. */
        fun sameConstraint(runLabel: String, findingLabel: String) =
            runLabel.startsWith(findingLabel) || findingLabel.startsWith(runLabel.substringBefore(" (#"))
    }
}

/** One step of a witness: the words that say what happens, and the books after the step. */
/** One step of a witness: [move] is what happened, [text] says so with the rules the step set off, and [state] holds the books after the step. */
data class WitnessStep(val text: String, val state: Example, val move: WitnessMove)

/** What one step of a witness does: an act arrives, a schedule ticks, or a record is seeded. The runtime replays a witness move by move. */
sealed interface WitnessMove {
    val text: String

    /** The act [act] arrives as the first of [records], with the parts that arrive with the act after it. */
    class ActArrives(val act: String, val records: List<ExampleRecord>, override val text: String) : WitnessMove

    /**
     * The schedule [schedule] ticks, after the clock moves to [now] and [today] when they are not null. [previousTick] is the moment the schedule ticked
     * before, or the moment the books started at before its first tick, when a rule names the schedule in the exit form; null for any other schedule.
     */
    class Tick(val schedule: String, val now: ExDateTime?, val today: ExDate?, override val text: String, val previousTick: TickMoment? = null) : WitnessMove

    /** [record] is put into the books from outside Velle. */
    class Seed(val record: ExampleRecord, override val text: String) : WitnessMove
}

/**
 * The moment each schedule last ticked, for the schedules that a rule names in the exit form. A schedule that has not ticked yet counts from [start], the
 * moment the books started at, as the runtime counts from the moment the system starts.
 */
class ScheduleTicks private constructor(private val start: TickMoment, private val lastTicks: List<LastTick>) {
    constructor(start: TickMoment, lastTickOfSchedule: Map<String, TickMoment> = emptyMap()) :
        this(start, lastTickOfSchedule.map { (schedule, moment) -> LastTick(schedule, moment) })

    /** The moment at which [schedule] last ticked. A schedule has at most one. */
    private data class LastTick(val schedule: String, val moment: TickMoment)

    /** The moment [schedule] ticked before, or [start] before its first tick. */
    fun previousOf(schedule: String): TickMoment = lastTicks.firstOrNull { lastTick -> lastTick.schedule == schedule }?.moment ?: start

    /** The same moments, with [schedule] ticked at [moment]. */
    fun tickedAt(schedule: String, moment: TickMoment) = ScheduleTicks(start, lastTicks.filter { lastTick -> lastTick.schedule != schedule } + LastTick(schedule, moment))

    /** The moments in words, for telling two states of the search apart. */
    fun fingerprint(): String = lastTicks.sortedBy { lastTick -> lastTick.schedule }.joinToString(",") { lastTick -> "${lastTick.schedule}@${lastTick.moment.now.days}" }
}

/** What a search ended with. [millis] is the time that the search took. */
sealed interface WitnessResult {
    val millis: Long

    /** A sequence of steps from empty books, then the final transaction that meets the target. */
    data class Found(
        val steps: List<WitnessStep>,
        val finalStep: String,
        /** What the final transaction ended with. */
        val finalResult: TransactionResult,
        val before: Example,
        override val millis: Long,
        /** The empty books the search started from, with the clock of the start. */
        val start: Example = Example(emptyList(), null, null),
        /** The move of the final step. */
        val finalMove: WitnessMove? = null,
    ) : WitnessResult {
        /** The number of transactions-as-steps, counting the final one. */
        val length get() = steps.size + 1

        /** The report of the final transaction. */
        val finalRun: String get() = finalResult.report()

        /**
         * The witness as a short, numbered list for a report: every step with the rules that the step set off, then the last step that starts the finding, and the
         * constraints that the settled end of the last step breaks.
         */
        fun proofLines(): List<String> {
            val lines = mutableListOf<String>()
            steps.forEachIndexed { stepIndex, step -> lines += "${stepIndex + 1}. ${step.text}" }
            lines += "${steps.size + 1}. ${finalStep}"
            val broken = (finalResult as? TransactionResult.Settled)?.broken.orEmpty()
            if (broken.isNotEmpty()) {
                lines += "The last step settles with the constraint broken:"
                broken.flatMap { constraint -> constraint.toString().lines() }.forEach { line -> lines += "  ${line.trim()}" }
            }
            return lines
        }
    }

    /** No witness was found. [stop] says what stopped the search, and [unknown] counts the branches that ended as unknown, by reason. */
    data class NoWitness(val stop: SearchStop, val states: Int, val unknown: ReasonCounts, override val millis: Long) : WitnessResult

    /** The search could not be run, with the reason. [bound] is the bound that cut short the runs the reason tells of, or null when no bound did. */
    data class CannotSearch(val reason: String, override val millis: Long, val bound: RunBound? = null) : WitnessResult
}

/** What stopped a search that found no witness. [text] says the stop in the words of a reason. */
sealed interface SearchStop {
    val text: String

    /** The search ran for longer than its time limit of [seconds] seconds. */
    data class TimeLimit(val seconds: Long) : SearchStop {
        override val text get() = "the time limit of $seconds seconds"
    }

    /** The search expanded as many states as its limit of [states] allows. */
    data class StateLimit(val states: Int) : SearchStop {
        override val text get() = "the limit of $states states"
    }

    /** The search left out a sequence that would pass its limit of [steps] steps. */
    data class StepLimit(val steps: Int) : SearchStop {
        override val text get() = "the limit of $steps steps"
    }

    /** The search tried every candidate within its pools: at most [relevantCandidates] values for an act that the example makes relevant, and [otherCandidates] for another. */
    data class EveryCandidateTried(val relevantCandidates: Int, val otherCandidates: Int) : SearchStop {
        override val text get() = "every candidate within the pools was tried (at most $relevantCandidates values for an act that the example makes relevant, $otherCandidates for another)"
    }
}

fun WitnessResult.summary(): String = when (this) {
    is WitnessResult.Found -> "witness found, $length steps"
    is WitnessResult.NoWitness -> "no witness within the bound (${stop.text})"
    is WitnessResult.CannotSearch -> "cannot search ($reason)"
}

fun WitnessResult.report(): String = buildString {
    appendLine(summary() + " in $millis ms")
    when (val result = this@report) {
        is WitnessResult.Found -> {
            result.steps.forEachIndexed { stepIndex, step ->
                appendLine("step ${stepIndex + 1}: ${step.text}")
            }
            appendLine("step ${result.steps.size + 1} (the start of the finding): ${result.finalStep}")
            appendLine("books before the last step:")
            result.before.toString().lines().filter { it.isNotEmpty() }.forEach { appendLine("  $it") }
            appendLine("the last transaction:")
            result.finalRun.lines().forEach { appendLine("  $it") }
        }
        is WitnessResult.NoWitness -> {
            appendLine("states expanded: ${result.states}")
            if (result.unknown.isNotEmpty()) {
                appendLine("branches that ended as unknown: ${result.unknown.total}")
                result.unknown.mostCommon(5).forEach { reasonCount -> appendLine("  ${reasonCount.count} x ${reasonCount.reason}") }
            }
        }
        is WitnessResult.CannotSearch -> {}
    }
}.trimEnd()

class WitnessSearch(private val conditions: Conditions, private val bounds: WitnessBounds = WitnessBounds()) {
    private val model = conditions.model
    private val evaluator = Evaluator(conditions)
    private val runner = TransactionRun(conditions, depthBound = bounds.cascadeDepth, releaseOptionalReferences = true, readCompactFor = true)

    private fun sameShape(firstShape: String, secondShape: String): Boolean {
        val named = setOf(secondShape) + model.basesOf(secondShape)
        return firstShape in named || model.basesOf(firstShape).any { it in named }
    }

    // ── What the spec says: constants, creators, schedules ──────────────────

    /** The numbers and the words that the text of the spec names, which are the likely boundaries and values. */
    private val specNumbers: List<BigDecimal>
    private val specWords: List<String>

    /** What the body of the rule named [rule] writes: the shapes that the body creates, and the fields that the body writes. */
    private data class RuleOutput(val rule: String, val createdShapes: Set<String>, val writtenFields: Set<String>)

    /** For each rule, the shapes that the body creates and the fields that the body writes. */
    private val ruleOutputs = mutableListOf<RuleOutput>()

    /** The shapes that the body of [rule] creates, or none when the spec has no such rule. */
    private fun shapesCreatedBy(rule: String): Set<String> = ruleOutputs.firstOrNull { output -> output.rule == rule }?.createdShapes.orEmpty()

    /** The fields that the body of [rule] writes, or none when the spec has no such rule. */
    private fun fieldsWrittenBy(rule: String): Set<String> = ruleOutputs.firstOrNull { output -> output.rule == rule }?.writtenFields.orEmpty()

    init {
        val text = model.decls.joinToString("\n") { runCatching { Printer.print(it) }.getOrDefault("") }
        specNumbers = Regex("(?<![A-Za-z0-9_.])-?\\d+(\\.\\d+)?").findAll(text).mapNotNull { runCatching { BigDecimal(it.value) }.getOrNull() }.distinct().take(12).toList()
        specWords = Regex("\"([^\"]{1,30})\"").findAll(text).map { it.groupValues[1] }.distinct().take(6).toList()
        for (rule in model.rules.values) {
            val created = mutableSetOf<String>()
            val written = mutableSetOf<String>()
            collectCreatesAndWrites(rule.body, created, written)
            ruleOutputs += RuleOutput(rule.name, created, written)
        }
    }

    /** Adds to [created] the shapes that [items] create, and to [written] the fields that [items] write, through every `for each`. */
    private fun collectCreatesAndWrites(items: List<velle.BodyItem>, created: MutableSet<String>, written: MutableSet<String>) {
        for (item in items) when (item) {
            is Assignment -> written += item.target.segs.lastOrNull()?.name ?: item.target.root
            is Creation -> { created += item.shape; written += item.fields.map { it.name } }
            is ForEach -> collectCreatesAndWrites(item.body, created, written)
            else -> {}
        }
    }

    /** The shapes that some rule creates, with the shapes of their bases. */
    private val createdByRules: Set<String> = ruleOutputs.flatMap { output -> output.createdShapes }.flatMap { setOf(it) + model.basesOf(it) }.toSet()

    /** The shapes that arrive as parts of some act. */
    private val partShapes: Set<String> by lazy {
        model.closures.values.flatMap { edges ->
            fun parts(edge: velle.ClosureEdge): List<String> = listOf(edge.partShape) + model.basesOf(edge.partShape) + edge.children.flatMap(::parts)
            edges.flatMap(::parts)
        }.toSet()
    }

    /** The acts that can arrive: an act is a shape that the spec declares with `act`. */
    private val acts: List<String> get() = model.exposed.toList()

    /** The shapes that no act, no part, and no rule creates: the records of such a shape come from outside Velle. */
    private val seedShapes: List<String> by lazy {
        model.shapes.keys.filter { it !in model.exposed && it !in model.transients && it !in createdByRules && it !in partShapes }
    }

    /** The schedules that some rule names. */
    private val schedules: List<String> by lazy { model.rules.values.flatMap { it.triggers }.filter { it != "commit" }.distinct() }

    /** The schedules that some rule names in the exit form, whose ticks depend on the moment the schedule ticked before. */
    private val schedulesWithLeavers: Set<String> by lazy {
        model.rules.values.filter { rule -> rule.trigger.exit }.flatMap { rule -> rule.triggers }.filter { trigger -> trigger != "commit" }.toSet()
    }

    /** The shapes that the act creates and the fields that the rules written by the act write, followed through the rules that the created shapes set off. */
    private class Reach(val shapes: Set<String>, val fields: Set<String>)


    /** One question about what the act named [act] reaches. */
    private data class ReachQuestion(val act: String)

    /** For each act, what the act reaches (see [reachOf]). */
    private val reachOfAct = KeptAnswers<ReachQuestion, Reach>()

    private fun reachOf(act: String): Reach = reachOfAct.answerTo(ReachQuestion(act)) {
        val shapes = linkedSetOf(act)
        val fields = linkedSetOf<String>()
        model.membersOf(act).values.filter { it.stored }.forEach { fields += it.name }
        var grew = true
        var rounds = 0
        while (grew && rounds++ < 6) grew = growReach(shapes, fields)
        Reach(shapes, fields)
    }

    /** One round of [reachOf]: adds what each rule that [shapes] set off creates and writes. Whether anything was added. */
    private fun growReach(shapes: MutableSet<String>, fields: MutableSet<String>): Boolean {
        var grew = false
        for (rule in conditions.rules) {
            val fires = rule.bases.any { base -> shapes.any { sameShape(it, base) } }
            if (!fires) continue
            for (createdShape in shapesCreatedBy(rule.name)) if (shapes.add(createdShape)) grew = true
            for (writtenField in fieldsWrittenBy(rule.name)) if (fields.add(writtenField)) grew = true
        }
        return grew
    }


    // ── Actors ──────────────────────────────────────────────────────────────

    /**
     * Whether the record [record] belongs to the refinement [name], which is the shape after `by` in the header of an act. The answer is null when [name] is not a
     * refinement (a plain shape or a static union gates nothing beyond its type) or the evaluator cannot decide.
     *
     * The Reference (section 22, "The actor"): "a missing actor, or one of the wrong base shape, is a type-level refusal, and one outside the named refinement is
     * the requirement's refusal". The search therefore offers only records of the right base shape, and prefers records inside the named refinement. The
     * requirement itself (`Act requires actor to be Role`) is a constraint over acts that the door check of the search reads like any other.
     */
    private fun isMemberOfRefinement(books: Example, record: ExampleRecord, name: String): Boolean? {
        if (name !in model.refinements || model.isStaticUnion(name)) return null
        val refinement = conditions.refinements.firstOrNull { it.name == name } ?: return null
        return evaluator.holds(books, record.id, conditions.expanded(refinement.condition))
    }

    /**
     * A shape of actors that no act can create without an actor of the same shape. In pharmacy, the act HireStaff creates the Staff records and is gated by `by
     * Administrator`, so the first Administrator cannot come from the spec. [gates] names the shapes and refinements after `by` of the gated acts that create
     * the shape.
     *
     * The Reference (section 22, "The actor") settles where such a record comes from: "Bootstrapping is not the language's problem: the first administrator of a
     * system whose hiring act is gated on an administrator is seeded by the engineer outside the trust boundary, as a migration or fixture row is --
     * `VelleSystem.seed` is the in-memory form, no door, no rule, no constraint". The search seeds a record of such a shape only when the books hold no record
     * inside any of the gates yet, and only a record inside a gate, so that every later actor is hired by the acts of the spec. A shape that some tick, or some
     * act without a gate on the actor, can create is not a bootstrap shape, because the spec reaches such a record without help.
     */
    private class Bootstrap(val shape: String, val gates: Set<String>)

    private val bootstraps: List<Bootstrap> by lazy {
        val candidates = linkedSetOf<String>()
        for (act in acts) model.actorOf(act)?.let { actor -> candidates += model.basesOf(actor.shape).filter { it in model.shapes && it !in model.exposed } }
        val free = shapesReachedByTicks()
        candidates.mapNotNull { shape -> bootstrapOf(shape, free) }
    }

    /** The shapes that a tick reaches without any act: rules that name a schedule, and the rules that the created shapes set off. */
    private fun shapesReachedByTicks(): Set<String> {
        val free = linkedSetOf<String>()
        var grew = true
        var rounds = 0
        val fired = mutableSetOf<String>()
        while (grew && rounds++ < 8) grew = fireRulesReachedByTicks(free, fired)
        return free
    }

    /** One round of [shapesReachedByTicks]: fires each rule not yet [fired] that a tick or a shape in [free] sets off. Whether any rule fired. */
    private fun fireRulesReachedByTicks(free: MutableSet<String>, fired: MutableSet<String>): Boolean {
        var grew = false
        for (rule in conditions.rules) {
            if (rule.name in fired) continue
            val byTick = rule.decl.triggers.any { it != "commit" }
            val byFree = rule.bases.any { base -> free.any { sameShape(it, base) } }
            if (!byTick && !byFree) continue
            fired += rule.name
            grew = true
            for (createdShape in shapesCreatedBy(rule.name)) { free += createdShape; free += model.basesOf(createdShape) }
        }
        return grew
    }

    /** The bootstrap for [shape], or null when a tick reaches the shape, no rule creates the shape, or some act that reaches the shape has no gate of the same shape. */
    private fun bootstrapOf(shape: String, free: Set<String>): Bootstrap? {
        if (shape !in createdByRules || free.any { sameShape(it, shape) }) return null
        val gates = linkedSetOf<String>()
        for (act in acts) {
            val reached = reachOf(act).shapes + model.closureShapes(act)
            if (reached.none { sameShape(it, shape) }) continue
            val actor = model.actorOf(act)
            if (actor == null || model.basesOf(actor.shape).none { sameShape(it, shape) }) return null
            gates += actor.shape
        }
        return if (gates.isEmpty()) null else Bootstrap(shape, gates)
    }

    /** Whether [record] is inside one of the gates of [bootstrap]: a record of a gate that is a plain shape or a union counts as inside. */
    private fun insideGate(books: Example, record: ExampleRecord, bootstrap: Bootstrap): Boolean =
        bootstrap.gates.any { gate -> isMemberOfRefinement(books, record, gate) != false && (sameShape(record.shape, gate) || model.typeAccepts(gate, record.shape)) }

    // ── The guide ───────────────────────────────────────────────────────────

    /** The records of the example that the books should come to hold, and the record that the finding starts from (excluded when the start is an act that arrives). */
    private class Guide(val records: List<ExampleRecord>, val now: ExDateTime?, val today: ExDate?, val all: List<ExampleRecord> = records)

    private fun guideOf(example: Example?, scheduled: Boolean): Guide? {
        example ?: return null
        val start = example.record(0)
        val dropped = mutableSetOf<Int>()
        if (start != null && !scheduled && start.shape in model.exposed) {
            // The act that starts the transaction is not in the books beforehand, and neither are the parts that arrive with the act.
            dropped += 0
            val closure = model.closureShapes(start.shape)
            example.records.filter { it.id != 0 && it.shape in closure && it.links.values.contains(0) }.forEach { dropped += it.id }
        }
        return Guide(example.records.filter { it.id !in dropped }, example.now, example.today, example.records)
    }

    /** The record of the books that best matches one record of the guide, and the share of the guide record's fields that agree. */
    private class Match(val recordId: Int, val share: Double)

    /** How much of the guide the books hold: each record of the guide matched to a distinct record of the books, with the share of the scalar fields that agree. */
    private fun score(books: Example, guide: Guide?): Double {
        guide ?: return books.records.size.toDouble() * 0.01
        val used = mutableSetOf<Int>()
        var total = 0.0
        for (guideRecord in guide.records) {
            val match = bestMatch(books, guideRecord, used) ?: continue
            used += match.recordId
            total += match.share
        }
        return total
    }

    /** The record of [books], not in [used], whose fields agree most with [guideRecord], or null when no record of the shape is left. */
    private fun bestMatch(books: Example, guideRecord: ExampleRecord, used: Set<Int>): Match? {
        var best = 0.0
        var bestId = -1
        for (record in books.records) {
            if (record.id in used || !sameShape(record.shape, guideRecord.shape)) continue
            val fields = guideRecord.values.fields
            val same = fields.count { field -> field in record.values && record.values[field] == guideRecord.values[field] }
            val share = (1.0 + same) / (1.0 + fields.size)
            if (share > best) { best = share; bestId = record.id }
        }
        return if (bestId >= 0) Match(bestId, best) else null
    }

    // ── Candidate values for the fields of a record ─────────────────────────

    private class Choice(val value: ExValue? = null, val link: Int? = null, val isLink: Boolean = false)

    private class FieldChoices(val name: String, val choices: List<Choice>)

    private fun num(number: Int, whole: Boolean) = ExNumber(BigDecimal(number), whole)

    /** The clock of [books] as the moment of a tick. */
    private fun momentOf(books: Example): TickMoment = clockOf(books)

    /** The clock of [books], or a fixed moment for the part of the clock that the books do not set. */
    private fun clockOf(books: Example) = TickMoment(books.now ?: ExDateTime(BigDecimal("20000.5")), books.today ?: ExDate(BigDecimal(20000)))

    /** The values that the guide holds for the field [field] of records of [shape], in the order of the guide, and then every number the guide holds. */
    private fun guideValues(guide: Guide?, shape: String, field: String): List<ExValue?> =
        guide?.all?.filter { sameShape(it.shape, shape) && field in it.values }?.map { it.values[field] }.orEmpty().distinct()

    private fun guideNumbers(guide: Guide?): List<ExValue?> =
        guide?.all?.flatMap { it.values.values }?.filterIsInstance<ExNumber>()?.distinct().orEmpty()

    private fun scalarPool(type: VType, shape: String, field: String, initial: ExValue?, books: Example, guide: Guide?): List<ExValue?>? {
        val (now, today) = clockOf(books)
        val own = guideValues(guide, shape, field)
        val pool = mutableListOf<ExValue?>()
        pool += own
        if (initial != null) pool += initial
        fun numbers(whole: Boolean): List<ExValue?> {
            val base = listOf(1, 0, 2, -1, 5, 10).map { num(it, whole) }
            val consts = specNumbers.flatMap { listOf(it, it.add(BigDecimal.ONE), it.subtract(BigDecimal.ONE)) }.map { ExNumber(it, whole && it.stripTrailingZeros().scale() <= 0) }
            val fromGuide = guideNumbers(guide).map { guideNumber -> (guideNumber as ExNumber).let { ExNumber(it.value, whole) } }
            return fromGuide + base + consts
        }
        when (type) {
            is VType.Num -> pool += numbers(type.name == "integer" || type.name == "long")
            is VType.Ext -> {
                val words = model.enums[type.qualifiedName.substringAfter('.')]?.words
                when {
                    type.qualifiedName.substringAfterLast('.') == "Money" -> pool += numbers(false)
                    words != null -> pool += words.map { ExText(it) }
                    else -> return null
                }
            }
            VType.Text -> pool += specWords.map { ExText(it) } + listOf(ExText("a"), ExText("b"))
            VType.UuidT, VType.BytesT -> pool += listOf(ExText("u1"), ExText("u2"))
            VType.Bool -> pool += listOf(ExBool(false), ExBool(true))
            VType.DateT -> pool += listOf(today, ExDate(today.days.subtract(BigDecimal.ONE)), ExDate(today.days.add(BigDecimal(30))), ExDate(today.days.subtract(BigDecimal(30))))
            VType.DateTimeT -> pool += listOf(now, ExDateTime(now.days.subtract(BigDecimal.ONE)), ExDateTime(now.days.add(BigDecimal(30))))
            VType.DurationT -> pool += listOf(ExDuration(BigDecimal.ONE), ExDuration(BigDecimal.ZERO), ExDuration(BigDecimal(30)))
            VType.TimeT -> pool += listOf(ExTime(BigDecimal("0.5")))
            else -> return null
        }
        return pool.distinctBy { it?.toString() + (it as? ExNumber)?.whole }
    }

    /** A shape that the search can never build, with the reason. */
    private data class UnbuildableShape(val shape: String, val reason: String)

    /** The shapes that the search can never build, with the reason, in the order found. A shape is kept once, with the first reason. */
    private val unbuildableShapes = mutableListOf<UnbuildableShape>()

    /** Keeps [shape] as a shape that the search can never build, for [reason], unless the shape is kept already. */
    private fun noteUnbuildable(shape: String, reason: String) {
        if (unbuildableShapes.none { unbuildable -> unbuildable.shape == shape }) unbuildableShapes += UnbuildableShape(shape, reason)
    }

    /**
     * The choices for every field of a record of [shape]. Null, with [why] filled in, when a required field has no choice (a link with no record to point at,
     * or a field of a type that the search cannot fill).
     */
    private fun fieldChoices(shape: String, books: Example, guide: Guide?, cap: Int, why: MutableList<String>, pending: Set<String> = emptySet()): List<FieldChoices>? {
        val members = runCatching { model.membersOf(shape) }.getOrNull() ?: run { why += "the shape $shape has no members"; return null }
        val declared = members.values.associate { it.name to model.shapes[it.owner]?.members?.filterIsInstance<StoredProp>()?.firstOrNull { prop -> prop.name == it.name } }
        val allChoices = mutableListOf<FieldChoices>()
        for (info in members.values) {
            if (info.inverse != null || info.type is VType.Coll || info.type is VType.CollS || info.type == VType.Id) continue
            if (info.derived != null && !info.captured) continue
            if (info.timestamp) continue
            if (!info.stored && info.derived == null) continue
            if (info.name in pending) continue
            val optional = info.type is VType.Optional
            val inner = (info.type as? VType.Optional)?.inner ?: info.type
            val linkShape = inner.instanceShape()
            val choices =
                if (linkShape != null) linkChoices(info, linkShape, optional, declared[info.name], shape, books, guide, why) ?: return null
                else scalarChoices(info.name, inner, optional, declared[info.name], shape, books, guide, cap, why) ?: return null
            allChoices += FieldChoices(info.name, choices)
        }
        return allChoices
    }

    /** The records of [books] that the link [info] of a record of [shape] can point at, or null, with [why] filled in, when there is none and the link is required. */
    private fun linkChoices(
        info: velle.MemberInfo, linkShape: String, optional: Boolean, declaredProp: StoredProp?, shape: String,
        books: Example, guide: Guide?, why: MutableList<String>,
    ): List<Choice>? {
        val choices = mutableListOf<Choice>()
        val guideTarget = guide?.records?.firstOrNull { sameShape(it.shape, shape) && info.name in it.links }?.links?.get(info.name)?.let { id -> guide.records.firstOrNull { it.id == id } }
        var targets = books.records.filter { sameShape(it.shape, linkShape) || model.typeAccepts(linkShape, it.shape) }
        // The actor of an act: the books hold the people who may commit the act, and the act names one of them (see `actorCandidates`).
        if (info.actor) targets = targets.filter { isMemberOfRefinement(books, it, linkShape) != false }
            .sortedWith(compareByDescending<ExampleRecord> { target -> if (guideTarget != null && sameShape(target.shape, guideTarget.shape)) guideTarget.values.count { (fieldName, guideValue) -> target.values[fieldName] == guideValue } else 0 }.thenByDescending { it.id })
        for (target in targets.take(if (info.actor) 4 else 3)) choices += Choice(link = target.id, isLink = true)
        // `? initially required` (Reference section 12, "Deletion"): "required at creation; absent once the seller is deleted". A record that arrives
        // names the record, and only a deletion makes the field absent later.
        if (optional && declaredProp?.initiallyRequired != true) choices += Choice(link = null, isLink = true)
        if (choices.isEmpty()) {
            why += if (info.actor) "no record in the books can commit the act $shape as ${info.name} (a $linkShape)" else "no record of $linkShape exists for the field ${info.name} of $shape"
            return null
        }
        return choices
    }

    /** The values that the scalar field [fieldName] of a record of [shape] can take, at most [cap], or null, with [why] filled in, when the search cannot fill its type. */
    private fun scalarChoices(
        fieldName: String, inner: VType, optional: Boolean, declaredProp: StoredProp?, shape: String,
        books: Example, guide: Guide?, cap: Int, why: MutableList<String>,
    ): List<Choice>? {
        val initial = declaredProp?.initially?.let { initialExpression -> initialValue(initialExpression, shape, books) }
        val pool = scalarPool(inner, shape, fieldName, initial, books, guide) ?: run { why += "the field $fieldName of $shape has a type that the search cannot fill"; noteUnbuildable(shape, "the field $fieldName of $shape has a type that the search cannot fill"); return null }
        val own = guideValues(guide, shape, fieldName)
        val ordered = if (optional && null !in own) pool.take(1) + listOf(null) + pool.drop(1) else if (optional) pool else pool
        return ordered.take(cap).map { value -> Choice(value = value) }
    }

    /** The value that the `initially` expression [initialExpression] gives a new record of [shape] in [books], or null when the evaluator cannot tell. */
    private fun initialValue(initialExpression: velle.Expr, shape: String, books: Example): ExValue? =
        runCatching {
            val writtenValue = conditions.writtenValue(initialExpression, shape)
            val temp = Example(books.records, books.now ?: clockOf(books).now, books.today ?: clockOf(books).today)
            evaluator.valueOf(Example(temp.records + ExampleRecord(-1, shape, "temp", FieldValues()), temp.now, temp.today), -1, writtenValue)
        }.getOrNull()

    /** The combinations of one choice from each field, those with the lowest total rank first, at most [limit] of them. */
    private fun combinations(fields: List<FieldChoices>, limit: Int): List<List<Choice>> {
        val results = mutableListOf<List<Choice>>()
        if (fields.isEmpty()) return listOf(emptyList())
        val maxRank = fields.sumOf { it.choices.size - 1 }
        for (level in 0..maxRank) {
            addCombinations(fields, 0, level, emptyList(), results, limit)
            if (results.size >= limit) break
        }
        return results
    }

    /** Adds to [results] each way of picking the choices of the fields from [fieldIndex] on whose ranks add up to [rankLeft], until [results] holds [limit]. */
    private fun addCombinations(fields: List<FieldChoices>, fieldIndex: Int, rankLeft: Int, picked: List<Choice>, results: MutableList<List<Choice>>, limit: Int) {
        if (results.size >= limit) return
        if (fieldIndex == fields.size) { if (rankLeft == 0) results += picked; return }
        val rest = fields.drop(fieldIndex + 1).sumOf { it.choices.size - 1 }
        for (rank in 0 until fields[fieldIndex].choices.size) {
            if (rank > rankLeft || rankLeft - rank > rest) continue
            addCombinations(fields, fieldIndex + 1, rankLeft - rank, picked + fields[fieldIndex].choices[rank], results, limit)
        }
    }

    private fun recordOf(id: Int, shape: String, label: String, fields: List<FieldChoices>, picked: List<Choice>, books: Example, extraLinks: Map<String, Int> = emptyMap()): ExampleRecord {
        val values = linkedMapOf<String, ExValue?>()
        val links = linkedMapOf<String, Int?>()
        fields.forEachIndexed { fieldIndex, field ->
            val choice = picked[fieldIndex]
            if (choice.isLink) links[field.name] = choice.link else values[field.name] = choice.value
        }
        extraLinks.forEach { (linkName, linkedId) -> links[linkName] = linkedId }
        // A timestamp is set at creation as `now`.
        for (info in runCatching { model.membersOf(shape) }.getOrNull().orEmpty().values) {
            if (info.timestamp) values[info.name] = books.now ?: clockOf(books).now
        }
        return ExampleRecord(id, shape, label, FieldValues(values), FieldValues(links))
    }

    // ── The moves ───────────────────────────────────────────────────────────


    private fun describe(record: ExampleRecord) = buildString {
        append(record.shape).append(" #").append(record.id).append(" {")
        append((record.values.map { (field, value) -> "$field=${value ?: "none"}" } + record.links.map { (field, linked) -> "$field=${linked?.let { linkedId -> "#$linkedId" } ?: "none"}" }).joinToString(", "))
        append("}")
    }

    private fun freshId(books: Example, taken: Collection<ExampleRecord> = emptyList()) =
        maxOf(books.records.maxOfOrNull { it.id } ?: -1, taken.maxOfOrNull { it.id } ?: -1) + 1

    /** The arrivals of an act: the act with its fields chosen, and the parts that arrive with the act. */
    private fun actMoves(act: String, books: Example, guide: Guide?, limit: Int, why: MutableList<String>): List<WitnessMove.ActArrives> {
        val closure = model.closures[act].orEmpty()
        val actFields = fieldChoices(act, books, guide, capFor(limit), why, pending = closure.filter { it.byValue }.map { it.prop }.toSet()) ?: return emptyList()
        val own = combinations(actFields, limit)
        val moves = mutableListOf<WitnessMove.ActArrives>()
        for (variantWithParts in if (closure.isEmpty()) listOf(false) else listOf(true, false)) {
            for (picked in own) moves += actArrival(act, closure, actFields, picked, variantWithParts, books, guide, why)
        }
        return moves.take(limit)
    }

    /** One arrival of [act] with the field choices [picked], and with the parts of [closure] when [withParts] is true. */
    private fun actArrival(
        act: String, closure: List<velle.ClosureEdge>, actFields: List<FieldChoices>, picked: List<Choice>, withParts: Boolean,
        books: Example, guide: Guide?, why: MutableList<String>,
    ): WitnessMove.ActArrives {
        val actId = freshId(books)
        var nextId = actId + 1
        val records = mutableListOf<ExampleRecord>()
        val byValueLinks = mutableMapOf<String, Int>()
        val partRecords = mutableListOf<ExampleRecord>()
        fun addParts(edges: List<velle.ClosureEdge>, ownerId: Int, ownerShape: String) {
            for (edge in edges) {
                val partShape = edge.partShape
                val partChoices = fieldChoices(partShape, books, guide, 3, why, pending = setOfNotNull(edge.backRef.ifEmpty { null })) ?: continue
                val choice = combinations(partChoices, 1).firstOrNull() ?: continue
                val partId = nextId++
                val links = if (edge.byValue || edge.backRef.isEmpty()) emptyMap() else mapOf(edge.backRef to ownerId)
                val partRecord = recordOf(partId, partShape, "a $partShape of the $ownerShape", partChoices, choice, books, links)
                if (edge.byValue) byValueLinks[edge.prop] = partId else partRecords += partRecord
                if (edge.byValue) partRecords += partRecord
                addParts(edge.children, partId, partShape)
            }
        }
        if (withParts) addParts(closure, actId, act)
        records += recordOf(actId, act, "the arriving $act", actFields, picked, books, byValueLinks)
        records += partRecords
        return WitnessMove.ActArrives(act, records, "act ${describe(records.first())}" + if (records.size > 1) " with " + records.drop(1).joinToString(", ") { describe(it) } else "")
    }

    private fun capFor(limit: Int) = if (limit >= 16) 5 else 3

    private fun seedMoves(shape: String, books: Example, guide: Guide?, limit: Int, why: MutableList<String>, keep: (ExampleRecord) -> Boolean = ANY): List<WitnessMove.Seed> {
        val fields = fieldChoices(shape, books, guide, capFor(limit), why) ?: return emptyList()
        // A bootstrap seed is filtered after the fields are chosen, so the search looks at more combinations than it keeps.
        val pool = if (keep === ANY) limit else limit * 12
        return combinations(fields, pool).map { picked ->
            val seededRecord = recordOf(freshId(books), shape, "a seeded $shape", fields, picked, books)
            WitnessMove.Seed(seededRecord, "seed ${describe(seededRecord)}")
        }.filter { keep(it.record) }.take(limit)
    }

    private val ANY: (ExampleRecord) -> Boolean = { true }

    private fun tickMoves(schedule: String, books: Example, guide: Guide?, ticks: ScheduleTicks): List<WitnessMove.Tick> {
        val (now, today) = clockOf(books)
        val previousTick = if (schedule in schedulesWithLeavers) ticks.previousOf(schedule) else null
        val moves = mutableListOf(WitnessMove.Tick(schedule, null, null, "tick $schedule at the current clock", previousTick))
        val later = mutableListOf<TickMoment>()
        guide?.now?.let { guideNow -> guide.today?.let { guideToday -> if (guideNow.days > now.days) later += TickMoment(guideNow, guideToday) } }
        later += TickMoment(ExDateTime(now.days.setScale(0, java.math.RoundingMode.FLOOR).add(BigDecimal(31)).add(BigDecimal("0.5"))), ExDate(today.days.add(BigDecimal(31))))
        for ((laterNow, laterToday) in later.distinctBy { moment -> moment.today }) moves += WitnessMove.Tick(schedule, laterNow, laterToday, "move the clock to $laterToday, then tick $schedule", previousTick)
        return moves
    }

    // ── Running a move ──────────────────────────────────────────────────────

    private sealed interface Outcome {
        class Hit(val kind: StepKind, val before: Example, val result: TransactionResult, val what: String, val logBefore: String) : Outcome
        class Moved(val books: Example, val log: String, val queued: List<Firing> = emptyList()) : Outcome
        data object Unchanged : Outcome
        /**
         * The move ended unknown, as [why] says. [bound] is the bound that cut the run short, or null when no bound did. [rule] is the rule that [why] is about,
         * or null when [why] is about no one rule.
         */
        class Unknown(val why: String, val bound: RunBound? = null, val rule: String? = null) : Outcome
    }

    /** What the door says of an arriving act when the door does not simply let the act in. */
    private sealed interface DoorAnswer {
        /** The door refuses the act, because [constraint] does not hold for an arriving record. */
        data class Refused(val constraint: velle.prover.conditions.ResolvedConstraint) : DoorAnswer

        /** The door check could not be decided, for [reason]. */
        data class Undecided(val reason: String) : DoorAnswer
    }

    /** What the door says of the arriving [records], or null when the door lets them in. */
    private fun doorRefusal(books: Example, records: List<ExampleRecord>): DoorAnswer? {
        val withArrival = Example(books.records + records, books.now, books.today, books.showClock)
        for (constraint in conditions.constraints) {
            if (!model.isOverRequestsOnly(constraint.decl)) continue
            refusalBy(constraint, records, withArrival)?.let { return it }
        }
        return null
    }

    /** What [constraint] says of the arriving [records] at the door, or null when the constraint lets them in. */
    private fun refusalBy(constraint: velle.prover.conditions.ResolvedConstraint, records: List<ExampleRecord>, withArrival: Example): DoorAnswer? {
        val expanded = conditions.expanded(constraint.condition)
        for (record in records) {
            if (constraint.bases.none { sameShape(record.shape, it) }) continue
            when (evaluator.holds(withArrival, record.id, expanded)) {
                true -> return DoorAnswer.Refused(constraint)
                false -> {}
                null -> return DoorAnswer.Undecided(evaluator.why ?: "the door check could not be decided for ${constraint.written}")
            }
        }
        return null
    }

    /** The bound that cut short the runs of each counted reason of a search, for the reasons that a bound cut short. */
    private class BoundsOfReasons {
        private val boundByReason = HashMap<String, RunBound>()

        fun keep(reason: String, bound: RunBound) {
            boundByReason[reason] = bound
        }

        fun boundOf(reason: String): RunBound? = boundByReason[reason]
    }

    private inner class Session(val target: WitnessTarget) {
        var settledRuns = 0
        val unknown = ReasonTally()
        var blockedOnTarget: String? = null
        /** The bound that cut short the run of [blockedOnTarget], or null when no bound did. */
        var blockedOnTargetBound: RunBound? = null
        var targetRule: String? = null
        /** The bound that cut short the runs of each counted reason, for the reasons that a bound cut short. */
        private val boundsOfReasons = BoundsOfReasons()

        /** Counts the reason [why] of a move that ended unknown; [rule] is the rule that [why] is about, and a reason about the target rule blocks the search. */
        fun noteUnknown(why: String, bound: RunBound? = null, rule: String? = null) {
            val key = why.replace(Regex("#\\d+"), "#").take(200)
            unknown.count(key)
            if (bound != null) boundsOfReasons.keep(key, bound)
            if (blockedOnTarget == null && rule != null && rule == targetRule) {
                blockedOnTarget = why
                blockedOnTargetBound = bound
            }
        }

        /** The bound that cut short the runs of the counted reason [reason], or null when no bound did. */
        fun boundOf(reason: String): RunBound? = boundsOfReasons.boundOf(reason)

        /** Runs one transaction. Returns a hit, a new books state, or nothing. */
        fun transaction(books: Example, start: TransactionStart, kind: StepKind, what: String): Outcome {
            val result = runner.run(books, start)
            return when (result) {
                is TransactionResult.CutShort ->
                    if (target.hitCutShort?.invoke(books, kind, result) == true) Outcome.Hit(kind, books, result, what, "") else Outcome.Unknown("the run was cut short: ${result.why}", result.bound, result.rule)
                is TransactionResult.CannotRun -> Outcome.Unknown("the run cannot go on: ${result.why}", rule = result.rule)
                is TransactionResult.Settled -> {
                    settledRuns++
                    if (target.hit(books, kind, result)) return Outcome.Hit(kind, books, result, what, "")
                    if (result.broken.isNotEmpty()) Outcome.Unchanged
                    else Outcome.Moved(result.state, result.firings.joinToString(", ") { "${it.rule} for #${it.record}" }.ifEmpty { "no rule fires" }, result.queued)
                }
            }
        }

        /** Runs the `after commit` firings that a saved transaction queued, each as a transaction of its own, and follows the firings that those queue. */
        fun afterCommit(books: Example, queued: List<Firing>, log: StringBuilder): Outcome {
            var state = books
            val work = ArrayDeque(queued)
            var ran = 0
            while (work.isNotEmpty()) {
                if (ran++ >= 25) return Outcome.Unknown("more than 25 firings behind after commit")
                when (val outcome = runQueuedFiring(state, work.removeFirst(), log)) {
                    is Outcome.Hit, is Outcome.Unknown -> return outcome
                    is Outcome.Moved -> { state = outcome.books; work.addAll(outcome.queued) }
                    Outcome.Unchanged -> {}
                }
            }
            return Outcome.Moved(state, log.toString())
        }

        /**
         * Runs one queued `after commit` firing on [state]. A hit or an unknown ends the firings; the books after a firing that saves come back as moved, with
         * the firings that the firing queues; a firing whose rule no longer holds, or whose transaction is rolled back, changes nothing.
         */
        private fun runQueuedFiring(state: Example, firing: Firing, log: StringBuilder): Outcome {
            when (runner.isMember(state, firing.rule, firing.record)) {
                null -> return Outcome.Unknown("the condition of the queued rule ${firing.rule} for #${firing.record}: ${runner.membershipWhy}", rule = firing.rule)
                false -> return Outcome.Unchanged
                true -> {}
            }
            val what = "after commit: ${firing.rule} for #${firing.record}"
            return when (val result = runner.run(state, TransactionStart.Direct(firing.rule, firing.record))) {
                is TransactionResult.CutShort ->
                    if (target.hitCutShort?.invoke(state, StepKind.AFTER_COMMIT, result) == true) Outcome.Hit(StepKind.AFTER_COMMIT, state, result, what, log.toString())
                    else Outcome.Unknown("the run was cut short: ${result.why}", result.bound, result.rule)
                is TransactionResult.CannotRun -> Outcome.Unknown("the run cannot go on: ${result.why}", rule = result.rule)
                is TransactionResult.Settled -> {
                    settledRuns++
                    if (target.hit(state, StepKind.AFTER_COMMIT, result)) return Outcome.Hit(StepKind.AFTER_COMMIT, state, result, what, log.toString())
                    if (result.broken.isNotEmpty()) return Outcome.Unchanged
                    log.append("; after commit ${firing.rule} for #${firing.record}")
                    Outcome.Moved(result.state, log.toString(), result.queued)
                }
            }
        }

        fun runMove(books: Example, move: WitnessMove): Outcome = when (move) {
            is WitnessMove.ActArrives -> runAct(books, move)
            is WitnessMove.Seed -> runSeed(books, move)
            is WitnessMove.Tick -> runTick(books, move)
        }

        private fun runAct(books: Example, move: WitnessMove.ActArrives): Outcome {
            when (val doorAnswer = doorRefusal(books, move.records)) {
                null -> {}
                is DoorAnswer.Refused -> return Outcome.Unchanged
                is DoorAnswer.Undecided -> return Outcome.Unknown(doorAnswer.reason)
            }
            val first = transaction(books, TransactionStart.Arrival(move.records), StepKind.ACT, move.text)
            if (first is Outcome.Moved && first.queued.isNotEmpty()) return afterCommit(first.books, first.queued, StringBuilder(first.log))
            return first
        }

        private fun runSeed(books: Example, move: WitnessMove.Seed): Outcome {
            val withSeed = Example(books.records + move.record, books.now, books.today, books.showClock)
            // A seed meets every constraint about its shape: the settled books must break nothing.
            val check = runner.run(withSeed, TransactionStart.Arrival(emptyList()))
            return when (check) {
                is TransactionResult.CutShort -> Outcome.Unknown("the check of the seed was cut short: ${check.why}", check.bound, check.rule)
                is TransactionResult.CannotRun -> Outcome.Unknown("the check of the seed cannot go on: ${check.why}", rule = check.rule)
                is TransactionResult.Settled -> if (check.broken.isEmpty()) Outcome.Moved(withSeed, "the seed breaks no constraint") else Outcome.Unchanged
            }
        }

        private fun runTick(books: Example, move: WitnessMove.Tick): Outcome {
            var state = if (move.now != null) Example(books.records, move.now, move.today, books.showClock) else books
            val previousTick = move.previousTick
            val plan = runner.scheduledFirings(state, move.schedule, previousTick)
            plan.unsupported.firstOrNull()?.let { notRun -> return Outcome.Unknown("a tick of ${move.schedule} is not run: ${notRun.why}", rule = notRun.rule) }
            val log = StringBuilder()
            // A tick of a schedule that a rule names in the exit form moves the moment that the schedule's next tick counts from.
            var changed = move.now != null || (previousTick != null && previousTick != momentOf(state))
            for ((rule, id, leaving) in plan.firings) {
                when (val outcome = runTickFiring(state, rule, id, leaving, previousTick, log)) {
                    is Outcome.Hit, is Outcome.Unknown -> return outcome
                    is Outcome.Moved -> { state = outcome.books; changed = true }
                    Outcome.Unchanged -> {}
                }
            }
            return if (changed) Outcome.Moved(state, log.toString().ifEmpty { "the clock moves, no rule fires" }) else Outcome.Unchanged
        }

        /**
         * Runs the firing of [rule] for the record [id] in one tick, on [state], with the `after commit` firings that the firing queues. A hit or an unknown ends
         * the tick; the books after a firing that saves come back as moved; a firing whose rule no longer fires, or whose transaction is rolled back, changes nothing.
         */
        private fun runTickFiring(state: Example, rule: String, id: Int, leaving: Boolean, previousTick: TickMoment?, log: StringBuilder): Outcome {
            // An earlier firing of the tick may have moved the record, so the tick checks again whether the rule fires, as the runtime does.
            val leaversCompared = if (leaving) previousTick?.let { moment -> Example(state.records, moment.now, moment.today, state.showClock) } else null
            when (runner.firesAtTick(state, leaversCompared, rule, id)) {
                null -> return Outcome.Unknown("the condition of $rule for #$id: ${runner.membershipWhy}", rule = rule)
                false -> return Outcome.Unchanged
                true -> {}
            }
            val start = if (leaving && previousTick != null) TransactionStart.ScheduledLeaving(rule, id, previousTick) else TransactionStart.Scheduled(rule, id)
            val result = when (val run = runner.run(state, start)) {
                is TransactionResult.CutShort ->
                    return if (target.hitCutShort?.invoke(state, StepKind.TICK, run) == true) Outcome.Hit(StepKind.TICK, state, run, "the firing of $rule for #$id", log.toString())
                    else Outcome.Unknown("the run was cut short: ${run.why}", run.bound, run.rule)
                is TransactionResult.CannotRun -> return Outcome.Unknown("the run cannot go on: ${run.why}", rule = run.rule)
                is TransactionResult.Settled -> run
            }
            settledRuns++
            if (target.hit(state, StepKind.TICK, result)) return Outcome.Hit(StepKind.TICK, state, result, "the firing of $rule for #$id", log.toString())
            if (result.broken.isNotEmpty()) return Outcome.Unchanged
            log.append(if (log.isEmpty()) "" else "; ").append("$rule for #$id")
            if (result.queued.isEmpty()) return Outcome.Moved(result.state, log.toString())
            return when (val followUp = afterCommit(result.state, result.queued, log)) {
                is Outcome.Hit, is Outcome.Unknown -> followUp
                is Outcome.Moved -> Outcome.Moved(followUp.books, log.toString())
                Outcome.Unchanged -> Outcome.Moved(result.state, log.toString())
            }
        }
    }

    // ── The search ──────────────────────────────────────────────────────────

    private class Node(val books: Example, val ticks: ScheduleTicks, val steps: List<WitnessStep>, val score: Double)

    private fun fingerprint(books: Example, ticks: ScheduleTicks): String =
        books.records.sortedBy { it.id }.joinToString("|") { record -> "${record.shape}:${record.values.joinToString(",") { (field, value) -> "$field=$value" }}:${record.links}:${record.many}" } +
            "@${books.today}${books.now}" + ticks.fingerprint()

    /**
     * Searches for a witness of [target], guided by [example] (the books of the finding, whose record #0 is the record that the finding starts from). [scheduled]
     * says whether the finding starts from a tick, in which case the record #0 is in the books beforehand.
     */
    fun search(target: WitnessTarget, example: Example?, scheduled: Boolean, targetRule: String? = null): WitnessResult {
        val begun = System.nanoTime()
        fun elapsed() = (System.nanoTime() - begun) / 1_000_000
        val guide = guideOf(example, scheduled)
        val session = Session(target)
        unbuildableShapes.clear()
        session.targetRule = targetRule
        val startClock = (guide?.now?.let { guideNow -> guide.today?.let { guideToday -> TickMoment(ExDateTime(guideNow.days.subtract(BigDecimal(40))), ExDate(guideToday.days.subtract(BigDecimal(40)))) } })
            ?: TickMoment(ExDateTime(BigDecimal("20000.5")), ExDate(BigDecimal(20000)))
        val root = Example(emptyList(), startClock.now, startClock.today, showClock = true)
        val queue = PriorityQueue<Node>(compareByDescending<Node> { it.score }.thenBy { it.steps.size })
        val startTicks = ScheduleTicks(startClock)
        queue.add(Node(root, startTicks, emptyList(), score(root, guide)))
        val seen = hashSetOf(fingerprint(root, startTicks))
        var expanded = 0
        var stoppedBy: SearchStop? = null
        var skippedAtDepth = false
        var anyMove = false
        var capped = false

        fun found(node: Node, move: WitnessMove, hit: Outcome.Hit): WitnessResult.Found {
            val finalStep = when (hit.kind) {
                StepKind.ACT, StepKind.SEED -> move.text
                StepKind.TICK -> "${move.text}: ${hit.what}"
                StepKind.AFTER_COMMIT -> "${move.text}, then ${hit.what}"
            }
            return WitnessResult.Found(node.steps, finalStep, hit.result, hit.before, elapsed(), root, move)
        }

        fun enqueue(node: Node, move: WitnessMove, moved: Outcome.Moved) {
            val ticks = if (move is WitnessMove.Tick && move.previousTick != null) node.ticks.tickedAt(move.schedule, momentOf(moved.books)) else node.ticks
            if (!seen.add(fingerprint(moved.books, ticks))) return
            val step = WitnessStep("${move.text} (${moved.log})", moved.books, move)
            queue.add(Node(moved.books, ticks, node.steps + step, score(moved.books, guide)))
        }

        /** Runs each move from [node], and returns the witness when one meets the target. */
        fun tryMoves(node: Node, moves: List<WitnessMove>): WitnessResult.Found? {
            for (move in moves) {
                if (elapsed() > bounds.millis) { stoppedBy = SearchStop.TimeLimit(bounds.millis / 1000); break }
                when (val outcome = session.runMove(node.books, move)) {
                    is Outcome.Hit -> return found(node, move, outcome)
                    is Outcome.Moved -> enqueue(node, move, outcome)
                    Outcome.Unchanged -> {}
                    is Outcome.Unknown -> session.noteUnknown(outcome.why, outcome.bound, outcome.rule)
                }
            }
            return null
        }

        while (queue.isNotEmpty()) {
            if (elapsed() > bounds.millis) { stoppedBy = SearchStop.TimeLimit(bounds.millis / 1000); break }
            if (expanded >= bounds.maxStates) { stoppedBy = SearchStop.StateLimit(bounds.maxStates); break }
            val node = queue.poll()
            if (node.steps.size >= bounds.maxSteps) { skippedAtDepth = true; continue }
            expanded++
            val moves = movesFor(node.books, guide, node.ticks)
            if (moves.isEmpty()) continue
            anyMove = true
            tryMoves(node, moves)?.let { return it }
            if (stoppedBy != null) break
        }
        val millis = elapsed()
        unbuildableShapes.forEach { unbuildable -> session.noteUnknown(unbuildable.reason) }
        val ruleBases = conditions.rules.firstOrNull { it.name == targetRule }?.bases.orEmpty()
        unbuildableShapes.firstOrNull { unbuildable -> ruleBases.any { sameShape(unbuildable.shape, it) } }?.let { unbuildable ->
            return WitnessResult.CannotSearch("the start of the finding cannot be built: ${unbuildable.reason}", millis)
        }
        session.blockedOnTarget?.let { blocked -> return WitnessResult.CannotSearch("a rule on the way to the target cannot be run: $blocked", millis, session.blockedOnTargetBound) }
        if (!anyMove && stoppedBy == null) return WitnessResult.CannotSearch("no act, tick, or seed can be built from empty books", millis)
        if (session.settledRuns == 0 && session.unknown.isNotEmpty()) {
            val mostCommon = session.unknown.counts().mostCommon()!!.reason
            return WitnessResult.CannotSearch("no transaction could be run: $mostCommon", millis, session.boundOf(mostCommon))
        }
        val stop = stoppedBy ?: if (skippedAtDepth) SearchStop.StepLimit(bounds.maxSteps) else SearchStop.EveryCandidateTried(bounds.relevantCandidates, bounds.otherCandidates)
        return WitnessResult.NoWitness(stop, expanded, session.unknown.counts(), millis)
    }

    private fun movesFor(books: Example, guide: Guide?, ticks: ScheduleTicks): List<WitnessMove> {
        val moves = mutableListOf<WitnessMove>()
        val why = mutableListOf<String>()
        val missing = guide?.records.orEmpty().filter { guideRecord ->
            books.records.none { record -> sameShape(record.shape, guideRecord.shape) && guideRecord.values.all { (fieldName, guideValue) -> record.values[fieldName] == guideValue } }
        }
        fun relevance(shape: String): Int {
            val reach = reachOf(shape)
            return missing.count { guideRecord -> reach.shapes.any { sameShape(it, guideRecord.shape) } || guideRecord.values.fields.any { it in reach.fields } }
        }
        val actOrder = acts.sortedByDescending { relevance(it) }
        for (act in actOrder) {
            val limit = if (guide == null || relevance(act) > 0) bounds.relevantCandidates else bounds.otherCandidates
            moves += actMoves(act, books, guide, limit, why)
        }
        for (shape in seedShapes.sortedByDescending { seedShape -> missing.count { sameShape(it.shape, seedShape) } }) {
            val wanted = missing.any { sameShape(it.shape, shape) }
            moves += seedMoves(shape, books, guide, if (wanted || guide == null) 8 else 2, why)
        }
        // The first actor of a shape that only actors of the same shape can create comes from outside the spec (see `Bootstrap`).
        for (bootstrap in bootstraps) {
            if (books.records.any { insideGate(books, it, bootstrap) }) continue
            moves += seedMoves(bootstrap.shape, books, guide, 4, why) { seededRecord -> insideGate(Example(books.records + seededRecord, books.now, books.today, books.showClock), seededRecord, bootstrap) }
        }
        for (schedule in schedules) moves += tickMoves(schedule, books, guide, ticks)
        return moves
    }
}
