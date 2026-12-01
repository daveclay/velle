package velle.proofrun

import velle.CommitResult
import velle.Firing
import velle.Model
import velle.Parser
import velle.Rejection
import velle.TickRejected
import velle.Transaction
import velle.Value
import velle.VelleSystem
import velle.creations
import java.time.Instant
import java.util.IdentityHashMap

/** Which of the validator's claims a run broke. */
internal enum class BrokenClaim(val sentence: String) {
    RECORD_A_PROHIBITION_FORBIDS("a record a constraint or guarantee forbids stands after a transaction"),
    FIRING_WITH_NOBODY_ASKING_REFUSED("a firing with nobody asking was refused by a constraint or guarantee"),
    ACT_REFUSED_BY_A_GUARANTEE_THE_RULES_KEEP("an act was refused by a guarantee the rules were proven to keep where the transaction closes"),
    RULE_FIRED_TWICE_FOR_ONE_RECORD("a rule the validator reads as making its own condition false fired twice for one record that never left the condition"),
    SINGULAR_READ_FINDS_TWO("a read the validator proved to find at most one record finds two"),
}

/** One claim broken on one spec: the claim, and what it was about (a prohibition, a rule, a refinement and its field). */
internal data class Finding(val spec: String, val claim: BrokenClaim, val about: String) {
    override fun toString() = "$spec: ${claim.sentence}: $about"
}

/** What exploring one spec came to. */
internal class ExplorationReport(val spec: String) {
    var sequences = 0
    var refused = 0
    var notApplicable = 0
    /** Steps that threw a failure other than a refusal: a firing that failed, which the language allows (checks.md A9). */
    val failures = mutableMapOf<String, Int>()
    /** The acts of the spec, and the ones some step committed: a spec whose acts are never accepted is barely run. */
    val acts = mutableSetOf<String>()
    val actsAccepted = mutableSetOf<String>()
    /** Why steps were refused, by the start of the reason, with how many. */
    val refusals = mutableMapOf<String, Int>()

    /** Each finding, with the shortest sequence of steps that showed it. */
    val findings = linkedMapOf<Finding, List<Step>>()

    fun summary(): String = "$spec: $sequences sequences, $refused steps refused, $notApplicable steps with no record to refer to" +
        (if (failures.isEmpty()) "" else ", failures: " + failures.entries.joinToString("; ") { (message, count) -> "$message ($count)" }) +
        ((acts - actsAccepted).takeIf { never -> never.isNotEmpty() }?.let { never -> ", acts never accepted: ${never.sorted()}" }.orEmpty())

    fun refusalSummary(): String = refusals.entries.sortedByDescending { (_, count) -> count }
        .joinToString("\n") { (reason, count) -> "    refused $count times: $reason" }
}

/**
 * Runs one accepted spec through the runtime for every sequence of up to [depth] steps, and after each step
 * checks what the validator claims to have proven ([ProvenClaims]). Each sequence is explored from the state
 * its prefix left: the store of a branch is rebuilt from the prefix's changes ([ReplayedStore]), so a prefix
 * runs once. A step that is refused changes nothing, so no sequence continues from it.
 */
internal class SequenceExplorer(
    private val spec: String,
    source: String,
    /** How many steps a sequence from the seeded state may have. */
    private val depth: Int,
    /** How many steps a sequence from the grown world may have. */
    private val depthInGrownWorld: Int,
    /** What the validator claims about the spec; a test of the checks themselves may give claims of its own. */
    private val claims: ProvenClaims = provenClaims(source),
) {
    private val model = Model(Parser.parse(source))
    private val system = VelleSystem(model)
    private val clockStart: Instant = system.now
    private val choices = StepChoices(model, LiteralPools(model.decls), clockStart)
    private val steps = choices.steps()
    private val report = ExplorationReport(spec)
    private var recorder = FiringRecorder(system, claims.rulesThatDisarmThemselves)

    init {
        system.firingOrder = { pending -> recorder.heard(pending) }
    }

    /**
     * The state a sequence has reached: the store's changes, the clock, and each firing of a rule that makes
     * its own condition false whose record has stayed in the condition since.
     */
    private data class PathState(
        val history: List<StoreEvent>,
        val clock: Instant,
        val stillInCondition: Set<FiredRecord>,
        val steps: List<Step>,
    )

    /**
     * Every sequence of up to [depth] steps from the seeded state, and every sequence of up to
     * [depthInGrownWorld] steps from a world grown on it ([grown]), which holds the records a longer chain of
     * acts makes.
     */
    fun explore(): ExplorationReport {
        report.acts.addAll(model.exposed)
        val seededState = seeded(PathState(emptyList(), clockStart, emptySet(), emptyList()))
        exploreFrom(seededState, depth)
        exploreFrom(grown(seededState), depthInGrownWorld)
        return report
    }

    /**
     * [start] after [GROWING_PASSES] passes over the acts, each pass committing each act once: the first of its
     * steps that is accepted. A record an act refers to may be made by an act later in the list, so a later
     * pass reaches the acts an earlier one could not. The world's own steps are checked like any other.
     */
    private fun grown(start: PathState): PathState {
        var path = start
        repeat(GROWING_PASSES) {
            for (act in model.exposed) path = firstAccepted(path, actStepsOf(act)) ?: path
        }
        return path
    }

    private fun firstAccepted(path: PathState, candidates: List<Step>): PathState? =
        candidates.firstNotNullOfOrNull { step -> take(path, step) }

    private fun actStepsOf(act: String): List<Step> = steps.filter { step -> step is Step.Act && step.act == act }

    private fun exploreFrom(path: PathState, stepsLeft: Int) {
        if (stepsLeft == 0) return
        for (step in steps) {
            val next = take(path, step) ?: continue
            report.sequences++
            if (stepsLeft > 1) exploreFrom(next, stepsLeft - 1)
        }
    }

    // ── one step ─────────────────────────────────────────────────────────────

    /** What one step came to: its rejections with nobody asking, and the firings of the watched rules it committed. */
    private class StepOutcome(val rejectionsWithNobodyAsking: List<Rejection>, val firedRecords: List<FiredRecord>)

    /** Takes [step] after [path]; null when the step could not be made, was refused, or failed. */
    private fun take(path: PathState, step: Step): PathState? {
        val store = connectedStore(path)
        val clock = path.clock.plus(advanceBefore(step))
        system.setTime(clock)
        val taken = path.steps + step
        val stillInCondition = system.scope {
            val outcome = runStep(step, taken) ?: return@scope null
            checkClaims(taken, outcome)
            recordFirings(path.stillInCondition, outcome.firedRecords, taken).filter { fired -> inCondition(fired) }.toSet()
        } ?: return null
        return PathState(store.events.toList(), clock, stillInCondition, taken)
    }

    private fun connectedStore(path: PathState): ReplayedStore {
        recorder = FiringRecorder(system, claims.rulesThatDisarmThemselves)
        val store = ReplayedStore(model, path.history) { _ -> recorder.committing() }
        system.connect(store, store, store)
        return store
    }

    private fun advanceBefore(step: Step): java.time.Duration = when (step) {
        is Step.Act -> java.time.Duration.ofSeconds(60)
        is Step.Tick -> step.period
    }

    private fun runStep(step: Step, taken: List<Step>): StepOutcome? {
        val rejections = try {
            when (step) {
                is Step.Act -> commitAct(step, taken) ?: return null
                is Step.Tick -> tickRejections(step)
            }
        } catch (failure: Exception) {
            report.failures.merge(failure.message?.take(MESSAGE_LENGTH) ?: failure.javaClass.simpleName, 1, Int::plus)
            return null
        }
        return StepOutcome(rejections, recorder.committedRecords())
    }

    /**
     * The act's after-commit rejections when it is accepted; null when it is refused or names a record that does
     * not exist. [taken] is the sequence the act ends, kept with the finding when a guarantee that refuses no act
     * refuses this one.
     */
    private fun commitAct(step: Step.Act, taken: List<Step>): List<Rejection>? {
        val fields = step.fields.mapValues { (_, choice) -> resolve(choice) ?: return notApplicable() }
            .filterValues { value -> value != NOT_GIVEN }
        val parts = step.parts.mapValues { (_, arriving) ->
            arriving.map { part -> part.mapValues { (_, choice) -> resolve(choice) ?: return notApplicable() }.filterValues { value -> value != NOT_GIVEN } }
        }
        val actor = step.actor?.let { record -> resolve(record) as? Long ?: return notApplicable() }
        return when (val result = system.commit(step.act, fields, parts, actor)) {
            is CommitResult.Accepted -> {
                report.actsAccepted.add(step.act)
                result.afterCommitRejections
            }
            is CommitResult.Refused -> {
                report.refused++
                report.refusals.merge("${step.act}: ${result.reason.take(MESSAGE_LENGTH)}", 1, Int::plus)
                result.rejection?.takeIf { rejection -> rejection.never - 1 in claims.guaranteesThatRefuseNoAct }
                    ?.let { rejection -> found(BrokenClaim.ACT_REFUSED_BY_A_GUARANTEE_THE_RULES_KEEP, rejection.declaration, taken) }
                null
            }
        }
    }

    private fun notApplicable(): List<Rejection>? {
        report.notApplicable++
        return null
    }

    private fun tickRejections(step: Step.Tick): List<Rejection> = try {
        system.tick(step.schedule)
        emptyList()
    } catch (rejected: TickRejected) {
        rejected.rejections
    }

    /** The raw value [choice] stands for now: [NOT_GIVEN] when nothing is given, null when it names a record that does not exist. */
    private fun resolve(choice: FieldChoice): Any? = when (choice) {
        FieldChoice.NotGiven -> NOT_GIVEN
        is FieldChoice.Constant -> choice.value
        is FieldChoice.Record -> recordsOf(choice.shapes).getOrNull(choice.position)
        is FieldChoice.Records -> choice.positions.map { position -> recordsOf(choice.shapes).getOrNull(position) ?: return null }
    }

    private fun recordsOf(shapes: Set<String>): List<Long> = shapes.flatMap { shape -> system.instancesOf(shape) }

    // ── the claims ───────────────────────────────────────────────────────────

    private fun checkClaims(taken: List<Step>, outcome: StepOutcome) {
        system.openReadSnapshot()
        for (rejection in outcome.rejectionsWithNobodyAsking)
            found(BrokenClaim.FIRING_WITH_NOBODY_ASKING_REFUSED, rejection.declaration, taken)
        for (index in claims.prohibitionsOverStoredRecords) {
            val watcher = system.watchers.neverWatchers[index] ?: continue
            if (system.watchers.membersOf(watcher).isNotEmpty())
                found(BrokenClaim.RECORD_A_PROHIBITION_FORBIDS, velle.Printer.prohibitionBody(model.nevers[index]), taken)
        }
        for ((refinement, fields) in claims.singularReads) checkSingularRead(refinement, fields, taken)
    }

    /** No two members of [refinement] hold one record in a field a `(refinement for ...)` read finds its record by. */
    private fun checkSingularRead(refinement: String, fields: Set<String>, taken: List<Step>) {
        val members = system.instancesOf(refinement)
        for (field in fields) {
            val heldRecords = members.mapNotNull { member -> (system.instance(member)?.fields?.get(field) as? Value.VRef)?.id }
            if (heldRecords.size != heldRecords.distinct().size) found(BrokenClaim.SINGULAR_READ_FINDS_TWO, "$refinement.$field", taken)
        }
    }

    /** [before] with this step's [fired] records; a record that fires again while it is in [before] breaks the claim. */
    private fun recordFirings(before: Set<FiredRecord>, fired: List<FiredRecord>, taken: List<Step>): Set<FiredRecord> {
        val firedRecords = before.toMutableSet()
        for (firing in fired) {
            if (!firedRecords.add(firing)) found(BrokenClaim.RULE_FIRED_TWICE_FOR_ONE_RECORD, firing.rule, taken)
        }
        return firedRecords
    }

    /** Whether the record [fired] names still exists and is in the condition of the rule that fired for it. */
    private fun inCondition(fired: FiredRecord): Boolean {
        val handle = system.handleFor(fired.shape, fired.key)
        if (system.instance(handle) == null) return false
        return system.evaluator.memberOfRefExpr(handle, model.rules.getValue(fired.rule).condition)
    }

    /** Records the finding with the shortest sequence that showed it. */
    private fun found(claim: BrokenClaim, about: String, taken: List<Step>) {
        val finding = Finding(spec, claim, about)
        val shownBefore = report.findings[finding]
        if (shownBefore == null || taken.size < shownBefore.size) report.findings[finding] = taken
    }

    // ── the records no act or rule creates ───────────────────────────────────

    /**
     * [root] with records seeded of each shape [shapesOnlySeeded] names: the records an engineer's own code or
     * a migration writes (`VelleSystem.seed`), one for each of
     * [StepChoices.seedChoicesOf]. Shapes are seeded in two rounds, so a seed may refer to a record of a shape
     * seeded after it. A seed that leaves a record a prohibition forbids is left out, since a seed is checked
     * by nothing.
     */
    private fun seeded(root: PathState): PathState {
        var path = root
        val seedRounds = listOf(SeedRound.FIRST, SeedRound.REST)
        for (round in seedRounds) for (shape in shapesOnlySeeded()) {
            val fieldChoices = choices.seedChoicesOf(shape)
            val seededThisRound = if (round == SeedRound.FIRST) fieldChoices.take(1) else fieldChoices.drop(1)
            for (fields in seededThisRound) path = withSeed(path, shape, fields) ?: path
        }
        return path
    }

    private enum class SeedRound { FIRST, REST }

    /**
     * The shapes seeded: each no act and no rule creates, and each an act's `by` clause names, since the first
     * administrator of a system whose hiring act is gated on an administrator arrives seeded (`VelleSystem.seed`).
     */
    private fun shapesOnlySeeded(): List<String> {
        val created = model.rules.values.flatMap { rule -> rule.creations() }.map { creation -> creation.shape }.toSet()
        val actorShapes = model.exposed.mapNotNull { act -> model.actorOf(act) }.flatMap { actor -> model.basesOf(actor.shape) }.toSet()
        return model.shapes.keys.filter { shape ->
            shape !in model.exposed && shape !in model.transients && shape !in model.sharedShapes &&
                (shape !in created || shape in actorShapes)
        }
    }

    private fun withSeed(path: PathState, shape: String, fieldChoices: Map<String, FieldChoice>): PathState? {
        val store = connectedStore(path)
        val seededCleanly = system.scope {
            val fields = fieldChoices.mapValues { (_, choice) -> resolve(choice) ?: return@scope false }
                .filterValues { value -> value != NOT_GIVEN }
            runCatching { system.seed(shape, fields) }.isSuccess && noProhibitedRecord()
        }
        return if (seededCleanly) path.copy(history = store.events.toList()) else null
    }

    private fun noProhibitedRecord(): Boolean {
        system.openReadSnapshot()
        return claims.prohibitionsOverStoredRecords.all { index ->
            val watcher = system.watchers.neverWatchers[index]
            watcher == null || system.watchers.membersOf(watcher).isEmpty()
        }
    }

    private companion object {
        /** Stands for a field the step gives nothing, which is left out of the act's input. */
        val NOT_GIVEN = Any()
        const val GROWING_PASSES = 3
        const val MESSAGE_LENGTH = 120
    }
}

/**
 * Hears the firings of the [watchedRules] and keeps those whose transaction committed. A firing behind the
 * `after commit` boundary or on a tick is its transaction's own ([Transaction.firing]); a firing inside a
 * commit is heard where the runtime orders the firings the commit pinned, every one of which it runs
 * ([VelleSystem.firingOrder], which this leaves in declaration order). A transaction whose commit set is
 * empty writes nothing and is not heard committing; a rule that fires once per record writes the record or
 * the field that disarms it, so its firings always are.
 */
private class FiringRecorder(private val system: VelleSystem, private val watchedRules: Set<String>) {
    private val heardByTransaction = IdentityHashMap<Transaction, MutableList<Firing>>()
    private val committed = mutableListOf<Firing>()

    fun heard(pending: List<Firing>): List<Firing> {
        val transaction = system.session.transaction ?: return pending
        val watched = pending.filter { (rule, _) -> rule.name in watchedRules }
        heardByTransaction.getOrPut(transaction) { mutableListOf() }.addAll(watched)
        return pending
    }

    fun committing() {
        val transaction = system.session.transaction ?: return
        transaction.firing?.takeIf { (rule, _) -> rule.name in watchedRules }?.let { firing -> committed.add(firing) }
        heardByTransaction.remove(transaction)?.let { firings -> committed.addAll(firings) }
    }

    /** Each committed firing, its record named by its shape and store key; a record since deleted is left out. */
    fun committedRecords(): List<FiredRecord> = committed.mapNotNull { (rule, subject) ->
        val key = system.workingSet.keyOf[subject] ?: return@mapNotNull null
        val shape = system.workingSet.idShape[subject] ?: system.instance(subject)?.shape ?: return@mapNotNull null
        FiredRecord(rule.name, shape, key.value)
    }
}

/** A rule's firing for one record, the record named by its shape and store key, which hold across branches. */
internal data class FiredRecord(val rule: String, val shape: String, val key: Any)
