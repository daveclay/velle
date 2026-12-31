package velle.prover.engine

import velle.prover.tableau.ExDateTime
import velle.prover.tableau.Example
import velle.prover.tableau.ExampleRecord
import velle.prover.tableau.WitnessMove
import velle.prover.tableau.WitnessResult
import java.math.BigDecimal
import java.time.Instant
import velle.CommitResult
import velle.GateBreached
import velle.Model
import velle.RelType
import velle.StoredProp
import velle.TickRejected
import velle.VelleRuntimeError
import velle.VelleSystem

/*
 * The runtime's check of a witness (checks.md, "Searching for a sequence of acts"). The witness search proposes a sequence of steps from empty books, and runs each step with the tableau
 * solver's own evaluator. A witness is shown to an author only when Velle's runtime agrees with every step:
 * - For each step, the books before the step are put into a fresh runtime, each record seeded as an engineer's own code seeds one, at the clock of the
 *   books. The step's move then runs through the runtime's public surface: an act through `commit`, a tick through `tick` after the clock moves, and a
 *   seed through `seed`. A transaction of the step that a constraint refuses is rolled back, in the runtime as in the search. The records the runtime
 *   then holds must be the records the search said the step leaves, field by field.
 * - The final step runs the same way from the books of the last step, and the runtime must refuse the final transaction as the finding expects.
 * Anything else, a failure of the runtime included, leaves the witness unconfirmed, and the finding is not shown as an error.
 */

/** What the runtime must do with the final step of a witness. */
sealed interface ExpectedRefusal {
    /** The constraint numbered [constraint] in the spec, counted from 1, refuses the final transaction, in a firing of [rule] when the final step is a tick. */
    data class ByConstraint(val rule: String, val constraint: Int) : ExpectedRefusal

    /** The runtime stops the final transaction at the gate of the refinement [refinement]: a write to a field it freezes, or a delete of a record it keeps. */
    data class ByGate(val refinement: String) : ExpectedRefusal

    /** The runtime accepts the final transaction: the witness shows a firing that keeps every constraint. */
    data object NoRefusal : ExpectedRefusal
}

/** What the runtime said of a witness. */
sealed interface RuntimeConfirmation {
    data object Confirmed : RuntimeConfirmation

    /** The runtime disagreed with the witness, or could not run the witness, as [why] says. */
    data class NotConfirmed(val why: String) : RuntimeConfirmation
}

/** What the runtime said of the records a notice shows. */
sealed interface RecordsConfirmation {
    /** The runtime set off the firing from the records and ended the firing as the notice says. */
    data object Confirmed : RecordsConfirmation

    /** The runtime set off the firing from the records and ended the firing otherwise, as [why] says. */
    data class Contradicted(val why: String) : RecordsConfirmation

    /** The runtime cannot set off the firing from the records alone, or cannot seed the records, as [why] says. */
    data class NotReplayed(val why: String) : RecordsConfirmation
}

class RuntimeWitness(private val model: Model) {
    /** The number of one record of the witness's books, as the key that the runtime's handle for the record is kept under. */
    private data class WitnessRecordNumber(val id: Int)

    /** The runtime's handle for each record of the witness that the runtime holds, kept under the record's number. */
    private class HandleOfRecord {
        private val handleByRecord = LinkedHashMap<WitnessRecordNumber, Long>()

        /** The handle kept for the record numbered [id], or null when the runtime holds no record for it yet. */
        fun handleOf(id: Int): Long? = handleByRecord[WitnessRecordNumber(id)]

        /** Whether a handle is kept for the record numbered [id]. */
        fun holdsRecord(id: Int): Boolean = WitnessRecordNumber(id) in handleByRecord

        /** Whether [handle] is kept for some record. */
        fun holdsHandle(handle: Long): Boolean = handle in handleByRecord.values

        /** Keeps [handle] for the record numbered [id]. */
        fun keep(id: Int, handle: Long) {
            handleByRecord[WitnessRecordNumber(id)] = handle
        }
    }

    private val values = ExampleForVelle(model)
    private val secondsPerDay = BigDecimal(86_400)

    fun confirm(found: WitnessResult.Found, expected: ExpectedRefusal): RuntimeConfirmation = try {
        firstDisagreement(found, expected)?.let { why -> RuntimeConfirmation.NotConfirmed(why) } ?: RuntimeConfirmation.Confirmed
    } catch (failure: Exception) {
        RuntimeConfirmation.NotConfirmed("the runtime failed: ${failure.message}")
    }

    /**
     * Whether the runtime ends the firing of [rule] from [records] as [expected] says. The records are the books in which the prover found the firing,
     * with the firing's own record first: the arriving act, with the parts that arrive with it, for a rule that an act sets off; otherwise the
     * stored record the rule fires for. The firing is set off as the rule's trigger sets the firing off:
     * - A rule that fires on the commit of an act, or after the commit with no schedule, is set off by the act that arrives: the act through `commit`.
     *   An act that makes a record, an `act` that the books keep, moves the record into the condition at its own commit, so the record itself arrives.
     * - A rule on a schedule fires at a tick: the schedule through `tick`.
     * - A rule in the exit form on a schedule fires at a tick for a record that was in the condition at the schedule's previous tick and is not now. The
     *   runtime starts at an earlier moment, taken for the previous tick, and ticks at the clock of the books.
     * The runtime cannot set off from records alone a rule that another rule's write moves a stored record into, or out of, since only the rules of a
     * act write the record and the records do not say which act. Each reason of [RecordsConfirmation.NotReplayed] is written for the author.
     */
    fun confirmRecords(records: Example, rule: String, expected: ExpectedRefusal): RecordsConfirmation = try {
        when (val firing = firingFrom(records, rule)) {
            is FiringFromRecords.CannotBeSetOff -> RecordsConfirmation.NotReplayed(firing.why)
            is FiringFromRecords.SetOff -> replayed(firing, expected)
            is FiringFromRecords.LeaverOfATick -> replayedLeaver(firing, rule, expected)
        }
    } catch (failure: Exception) {
        RecordsConfirmation.NotReplayed("trying them in a running system failed: ${failure.message}")
    }

    private fun replayed(firing: FiringFromRecords.SetOff, expected: ExpectedRefusal): RecordsConfirmation {
        val run = RunInTheRuntime(firing.booksBefore, clockOf(firing.move) ?: firing.booksBefore.now)
        return run.system.scope {
            run.seedTheBooks()?.let { why -> return@scope RecordsConfirmation.NotReplayed(why) }
            run.perform(firing.move).disagreementWith(expected)?.let { why -> RecordsConfirmation.Contradicted(why) } ?: RecordsConfirmation.Confirmed
        }
    }

    private fun firingFrom(records: Example, rule: String): FiringFromRecords {
        val declared = model.rules[rule] ?: return FiringFromRecords.CannotBeSetOff("the spec has no rule '$rule'")
        val schedule = declared.triggers.firstOrNull { trigger -> trigger != "commit" }
        if (declared.leaving) return schedule?.let { scheduled -> FiringFromRecords.LeaverOfATick(records, scheduled) }
            ?: FiringFromRecords.CannotBeSetOff("the rule '$rule' fires when the rules of an act take a record out of its condition, " +
                "and the records do not say which act")
        if (schedule != null) return FiringFromRecords.SetOff(records, WitnessMove.Tick(schedule, records.now, records.today, "the schedule $schedule ticks"))
        return arrivalFrom(records, rule)
    }

    /** The act that arrives in [records], its first record, with the parts that arrive with the act, and the books before the act arrives. */
    private fun arrivalFrom(records: Example, rule: String): FiringFromRecords {
        val act = records.record(0)?.takeIf { record -> record.shape in model.exposed }
            ?: return FiringFromRecords.CannotBeSetOff("the rule '$rule' fires when the rules of an act move a record into its condition, " +
                "and the records do not say which act")
        val partShapes = model.closureShapes(act.shape)
        val arriving = listOf(act) + records.records.filter { record -> record.id != act.id && record.shape in partShapes && record.links.values.contains(act.id) }
        val arrivingIds = arriving.map { record -> record.id }.toSet()
        val booksBefore = Example(records.records.filter { record -> record.id !in arrivingIds }, records.now, records.today, records.showClock)
        return FiringFromRecords.SetOff(booksBefore, WitnessMove.ActArrives(act.shape, arriving, "a ${act.shape} arrives"))
    }

    /**
     * The firing of an exit rule on a schedule, from the books a notice shows. The runtime picks the leavers of a tick as the records in the condition at
     * the schedule's previous tick, read with their fields as they are now, that are not in the condition at the tick. Each earlier moment in turn is
     * taken for the previous tick, and the first at which the tick fires [rule] says what the runtime does. A record that only a change of its own fields
     * took out of the condition is in the condition at no earlier moment, and the runtime fires the rule for that record at the commit of the change.
     */
    private fun replayedLeaver(leaver: FiringFromRecords.LeaverOfATick, rule: String, expected: ExpectedRefusal): RecordsConfirmation {
        for (earlier in earlierMomentsThan(leaver.books.now)) {
            val run = RunInTheRuntime(leaver.books, leaver.books.now, previousTick = earlier)
            val ticked = run.system.scope {
                run.seedTheBooks()?.let { why -> return@scope LeaverTick.NotSeeded(why) }
                run.tickFiring(leaver.schedule, rule)
            }
            when (ticked) {
                is LeaverTick.NotSeeded -> return RecordsConfirmation.NotReplayed(ticked.why)
                LeaverTick.DidNotFire -> continue
                is LeaverTick.Fired -> return ticked.result.disagreementWith(expected)?.let { why -> RecordsConfirmation.Contradicted(why) }
                    ?: RecordsConfirmation.Confirmed
            }
        }
        return RecordsConfirmation.NotReplayed("the rule '$rule' fires at a tick for a record that the passing of time took out of its condition, " +
            "and in these records no earlier moment finds the record in the condition")
    }

    /** The moments taken for a schedule's previous tick: an hour, a day, a week, a month, and a year before [now]. */
    private fun earlierMomentsThan(now: ExDateTime?): List<ExDateTime> {
        val moment = now ?: return emptyList()
        return listOf("0.041666666667", "1", "7", "31", "366").map { daysBefore -> ExDateTime(moment.days.subtract(BigDecimal(daysBefore))) }
    }

    private fun firstDisagreement(found: WitnessResult.Found, expected: ExpectedRefusal): String? {
        val finalMove = found.finalMove ?: return "the witness does not say what its final step does"
        var books = found.start
        for ((index, step) in found.steps.withIndex()) {
            stepDisagreement(books, step.move, step.state)?.let { why -> return "step ${index + 1}, ${step.move.text}: $why" }
            books = step.state
        }
        return finalDisagreement(books, finalMove, expected)?.let { why -> "the final step, ${finalMove.text}: $why" }
    }

    private fun stepDisagreement(books: Example, move: WitnessMove, after: Example): String? {
        val run = RunInTheRuntime(books, clockOf(move) ?: books.now, previousTickOf(move))
        return run.system.scope {
            run.seedTheBooks()?.let { why -> return@scope why }
            // A transaction of the step that a constraint refuses is rolled back in the search as in the runtime, so only the records left count.
            run.perform(move)
            run.differenceFrom(after)
        }
    }

    private fun finalDisagreement(books: Example, move: WitnessMove, expected: ExpectedRefusal): String? {
        val run = RunInTheRuntime(books, clockOf(move) ?: books.now, previousTickOf(move))
        return run.system.scope {
            run.seedTheBooks()?.let { why -> return@scope why }
            run.perform(move).disagreementWith(expected)
        }
    }

    private fun clockOf(move: WitnessMove): ExDateTime? = (move as? WitnessMove.Tick)?.now

    /** The moment the ticking schedule ticked before, when a rule names the schedule in the exit form; otherwise null. */
    private fun previousTickOf(move: WitnessMove): ExDateTime? = (move as? WitnessMove.Tick)?.previousTick?.now

    // ── One step in a runtime of its own ──

    /**
     * A runtime of its own for one step, with its clock at [clock]. When [previousTick] is given, the runtime starts at that moment and then moves its clock to
     * [clock], so that a schedule which has not ticked in this runtime counts its leavers from the moment the schedule ticked in the witness.
     */
    private inner class RunInTheRuntime(private val books: Example, clock: ExDateTime?, previousTick: ExDateTime? = null) {
        val system = VelleSystem(model, startTime = (previousTick ?: clock)?.let { moment -> instantOf(moment.days) } ?: DEFAULT_MOMENT).also { started ->
            if (previousTick != null) started.setTime(clock?.let { moment -> instantOf(moment.days) } ?: DEFAULT_MOMENT)
        }
        private val handleOfRecord = HandleOfRecord()

        /** Seeds every record of the books, each after the records it points at; the reason when one cannot be seeded. */
        fun seedTheBooks(): String? {
            val waiting = books.records.toMutableList()
            while (waiting.isNotEmpty()) {
                val ready = waiting.firstOrNull { record -> record.links.values.all { linked -> linked == null || handleOfRecord.holdsRecord(linked) } }
                    ?: return "the books hold records that point at each other, which the runtime cannot seed one at a time"
                val seeded = system.seed(ready.shape, suppliedFieldsOf(ready))
                handleOfRecord.keep(ready.id, system.idOf(seeded))
                seedCapturedValues(ready, seeded)
                waiting.remove(ready)
            }
            return null
        }

        /** Gives the seeded record the values that [record] holds for the refinements that capture them. */
        private fun seedCapturedValues(record: ExampleRecord, seeded: velle.Ref.Persisted) {
            for (schema in model.captureSchemas) {
                if (schema.base != record.shape && schema.base !in model.basesOf(record.shape)) continue
                val captured = schema.props.filter { property -> property.name in record.values }
                if (captured.isEmpty()) continue
                system.seedCapture(seeded, schema.refinement, captured.associate { property ->
                    property.name to values.suppliedValueOf(schema.refinement, property.name, record.values[property.name])
                })
            }
        }

        fun perform(move: WitnessMove): Performed = when (move) {
            is WitnessMove.Seed -> Performed.Accepted.also { handleOfRecord.keep(move.record.id, system.idOf(system.seed(move.record.shape, suppliedFieldsOf(move.record)))) }
            is WitnessMove.ActArrives -> commitAct(move)
            is WitnessMove.Tick -> tick(move.schedule)
        }

        private fun commitAct(move: WitnessMove.ActArrives): Performed {
            val act = move.records.first()
            val actorField = model.shapes[act.shape]?.actor?.name
            val actor = actorField?.let { field -> act.links[field]?.let { linked -> handleOfRecord.handleOf(linked) } }
            val fields = suppliedFieldsOf(act).filterKeys { field -> field != actorField }
            val result = try {
                system.commit(act.shape, fields, partsOf(act, move.records.drop(1)), actor)
            } catch (gate: VelleRuntimeError) {
                return Performed.StoppedAtAGate.by(gate)
            }
            return when (result) {
                // A firing behind the act's `after commit` boundary runs in a transaction of its own, and its refusal comes back with the accepted act.
                is CommitResult.Accepted -> afterTheBoundary(result)
                is CommitResult.Refused -> Performed.Refused(result.reason, listOfNotNull(result.rejection?.let { rejection -> RefusalOfAFiring(null, rejection.never) }))
            }
        }

        /** Ticks [schedule], and says whether the tick fired [rule] and, when it did, what became of the tick. */
        fun tickFiring(schedule: String, rule: String): LeaverTick = try {
            val report = system.tick(schedule)
            if ((report.firings[rule] ?: 0) > 0) LeaverTick.Fired(Performed.Accepted) else LeaverTick.DidNotFire
        } catch (rejected: TickRejected) {
            val refusals = rejected.rejections.map { rejection -> RefusalOfAFiring(rejection.rule, rejection.never) }
            if (refusals.none { refusal -> refusal.rule == rule } && (rejected.report.firings[rule] ?: 0) == 0) LeaverTick.DidNotFire
            else LeaverTick.Fired(Performed.Refused(rejected.message.orEmpty(), refusals))
        } catch (gate: VelleRuntimeError) {
            LeaverTick.Fired(Performed.StoppedAtAGate.by(gate))
        }

        /**
         * What became of the firings behind the act's `after commit` boundary, which the runtime runs after the act's commit: a constraint's refusal, or a stop
         * at a gate, comes back with the accepted act.
         */
        private fun afterTheBoundary(result: CommitResult.Accepted): Performed {
            if (result.afterCommitRejections.isNotEmpty()) return Performed.Refused(result.afterCommitRejections.joinToString("; ") { rejection -> rejection.message },
                result.afterCommitRejections.map { rejection -> RefusalOfAFiring(rejection.rule, rejection.never) })
            val stoppedAtAGate = result.afterCommitFailures.filter { failure -> failure.cause is VelleRuntimeError }
            if (stoppedAtAGate.isNotEmpty()) return Performed.StoppedAtAGate(stoppedAtAGate.joinToString("; ") { failure -> failure.message },
                stoppedAtAGate.mapNotNull { failure -> refinementOfTheGate(failure.cause) })
            return Performed.Accepted
        }

        private fun tick(schedule: String): Performed = try {
            system.tick(schedule)
            Performed.Accepted
        } catch (rejected: TickRejected) {
            Performed.Refused(rejected.message.orEmpty(), rejected.rejections.map { rejection -> RefusalOfAFiring(rejection.rule, rejection.never) })
        } catch (gate: VelleRuntimeError) {
            Performed.StoppedAtAGate.by(gate)
        }

        /** The parts that arrive with [act], by the closure edge of the act that each one belongs to. */
        private fun partsOf(act: ExampleRecord, parts: List<ExampleRecord>): Map<String, List<Map<String, Any?>>> {
            if (parts.isEmpty()) return emptyMap()
            val edges = model.closures[act.shape].orEmpty()
            return edges.associate { edge ->
                val belonging = parts.filter { part -> part.shape == edge.partShape && part.links.values.contains(act.id) }
                edge.prop to belonging.map { part -> suppliedFieldsOf(part).filterValues { value -> value != PART_OF_THE_ACT } }
            }.filterValues { belonging -> belonging.isNotEmpty() }
        }

        /** The stored fields of [record] as a caller supplies them: a value as Kotlin reads one, and a reference as the runtime's handle. */
        private fun suppliedFieldsOf(record: ExampleRecord): Map<String, Any?> {
            val scalarFields = record.values.associate { (field, value) -> field to values.suppliedValueOf(record.shape, field, value) }
            val references = record.links.associate { (field, linked) -> field to linked?.let { id -> handleOfRecord.handleOf(id) ?: PART_OF_THE_ACT } }
            val manyReferences = record.many.associate { (field, held) -> field to held.map { id -> handleOfRecord.handleOf(id) ?: PART_OF_THE_ACT } }
            return (scalarFields + references + manyReferences).filterKeys { field -> isStoredField(record.shape, field) }
        }

        private fun isStoredField(shape: String, field: String): Boolean =
            model.shapes[shape]?.members?.filterIsInstance<StoredProp>()?.any { stored -> stored.name == field } == true

        /** How the records the runtime holds differ from [after]; null when they are the same, record for record and field by field. */
        fun differenceFrom(after: Example): String? {
            val expectedByShape = after.records.groupBy { record -> record.shape }
            val shapes = (expectedByShape.keys + model.shapes.keys.filter { shape -> shape !in model.transients }).toSet()
            for (shape in shapes.sorted()) {
                val held = system.instancesOf(shape).filter { handle -> system.shapeOf(handle) == shape }
                val expected = expectedByShape[shape].orEmpty().sortedBy { record -> record.id }
                if (held.size != expected.size) return "the runtime holds ${held.size} records of $shape, and the witness ${expected.size}"
                matchNewRecords(expected, held)
                expected.firstNotNullOfOrNull { record -> fieldDifference(record) }?.let { why -> return why }
            }
            return null
        }

        /** Gives each record of [expected] that the books did not hold the handle of a record the step created, in the order both were created. */
        private fun matchNewRecords(expected: List<ExampleRecord>, held: List<Long>) {
            val newHandles = held.filter { handle -> !handleOfRecord.holdsHandle(handle) }.sorted()
            val newRecords = expected.filter { record -> !handleOfRecord.holdsRecord(record.id) }
            newRecords.zip(newHandles).forEach { (record, handle) -> handleOfRecord.keep(record.id, handle) }
        }

        private fun fieldDifference(record: ExampleRecord): String? {
            val handle = handleOfRecord.handleOf(record.id) ?: return "the runtime holds no record for ${record.shape} #${record.id}"
            for ((field, value) in record.values) {
                if (!isStoredField(record.shape, field)) continue
                val expected = values.suppliedValueOf(record.shape, field, value)
                val held = system.get(handle, field)
                if (!sameValue(expected, held)) return "${record.shape} #${record.id} has $field ${held ?: "none"} in the runtime, and ${expected ?: "none"} in the witness"
            }
            for ((field, linked) in record.links) {
                if (!isReference(record.shape, field)) continue
                val expected = linked?.let { id -> handleOfRecord.handleOf(id) }
                if (system.get(handle, field) != expected) return "${record.shape} #${record.id} points through $field at another record in the runtime than in the witness"
            }
            for ((field, held) in record.many) {
                if (!isReference(record.shape, field)) continue
                val expected = held.mapNotNull { id -> handleOfRecord.handleOf(id) }.toSet()
                val inTheRuntime = (system.get(handle, field) as? Collection<*>).orEmpty().toSet()
                if (inTheRuntime != expected) return "${record.shape} #${record.id} holds other records in $field in the runtime than in the witness"
            }
            return null
        }

        private fun isReference(shape: String, field: String): Boolean =
            model.shapes[shape]?.members?.filterIsInstance<StoredProp>()?.firstOrNull { stored -> stored.name == field }?.type is RelType
    }

    private fun sameValue(expected: Any?, held: Any?): Boolean = when {
        expected is BigDecimal && held is BigDecimal -> expected.compareTo(held) == 0
        expected is List<*> && held is List<*> -> expected.size == held.size && expected.zip(held).all { (one, other) -> sameValue(one, other) }
        else -> expected == held
    }

    private fun instantOf(days: BigDecimal): Instant = Instant.ofEpochSecond(days.multiply(secondsPerDay).toLong())

    private companion object {
        val DEFAULT_MOMENT: Instant = Instant.parse("2026-01-01T09:00:00Z")

        /** The value of a part's reference to the act it arrives with, which the runtime fills in itself. */
        val PART_OF_THE_ACT = Any()
    }
}

/** How the runtime sets off a firing from the records a notice shows. */
private sealed interface FiringFromRecords {
    /** [move] sets the firing off from [booksBefore]. */
    data class SetOff(val booksBefore: Example, val move: WitnessMove) : FiringFromRecords

    /** A tick of [schedule] fires an exit rule for the record that left its condition since the schedule's previous tick, from [books]. */
    data class LeaverOfATick(val books: Example, val schedule: String) : FiringFromRecords

    /** The runtime cannot set the firing off from the records alone, as [why] says. */
    data class CannotBeSetOff(val why: String) : FiringFromRecords
}

/** What a tick did with an exit rule: the books could not be seeded, the tick did not fire the rule, or the tick fired the rule with [result]. */
private sealed interface LeaverTick {
    data class NotSeeded(val why: String) : LeaverTick
    data object DidNotFire : LeaverTick
    data class Fired(val result: Performed) : LeaverTick
}

/** A firing that a constraint refused: [rule] is null for the act's own transaction, and [constraint] is the constraint's number, counted from 1. */
private data class RefusalOfAFiring(val rule: String?, val constraint: Int)

/** The refinement whose gate stopped a write or a delete with [error]; null when [error] is another error. */
private fun refinementOfTheGate(error: Throwable): String? = (error as? GateBreached)?.refinement

/** What the runtime did with one move. */
private sealed interface Performed {
    data object Accepted : Performed
    data class Refused(val why: String, val refusals: List<RefusalOfAFiring>) : Performed
    /**
     * The runtime stopped the transaction with an error: [refinements] names each refinement whose gate stopped a write or a delete (the
     * compiler's [GateBreached]), and is empty when the error was another one.
     */
    data class StoppedAtAGate(val why: String, val refinements: List<String>) : Performed {
        companion object {
            fun by(error: VelleRuntimeError) = StoppedAtAGate(error.message.orEmpty(), listOfNotNull(refinementOfTheGate(error)))
        }
    }

    fun refusedWhy(): String? = when (this) {
        Accepted -> null
        is Refused -> why
        is StoppedAtAGate -> why
    }

    /** How this result differs from the refusal the finding expects; null when the runtime refused as expected. */
    fun disagreementWith(expected: ExpectedRefusal): String? = when (expected) {
        is ExpectedRefusal.ByConstraint -> when {
            this !is Refused -> "the runtime does not refuse the transaction (${refusedWhy() ?: "the runtime accepts the transaction"})"
            refusals.none { refusal -> refusal.constraint == expected.constraint && (refusal.rule == null || refusal.rule == expected.rule) } ->
                "the runtime refuses the transaction by another constraint: $why"
            else -> null
        }
        is ExpectedRefusal.ByGate -> when {
            this is StoppedAtAGate && expected.refinement in refinements -> null
            else -> "the runtime does not stop the transaction at the gate of ${expected.refinement} (${refusedWhy() ?: "the runtime accepts the transaction"})"
        }
        ExpectedRefusal.NoRefusal -> refusedWhy()?.let { why -> "the runtime does not accept the transaction ($why)" }
    }
}
