package velle.translation

import velle.Evaluator
import velle.Model
import velle.RuleDecl
import velle.Value
import velle.VelleSystem
import java.time.Instant

/** What the evaluator said of an example. */
sealed interface Replayed {
    /** Every condition holds of the example's records. */
    data object Confirmed : Replayed

    /** [condition] does not hold of them, or the evaluator failed on it, as [said]. */
    data class Disagreed(val condition: Condition, val said: String) : Replayed
}

/** What the second firing of a rule changed, as the runtime saw it. */
sealed interface RepeatChange {
    /** The stored field [field] of a record of [shape] went from [before] to [after]. */
    data class FieldChanged(val shape: String, val field: String, val before: Value?, val after: Value?) : RepeatChange

    /** A record of [shape] was created. */
    data class RecordCreated(val shape: String) : RepeatChange

    /** A record of [shape] was deleted. */
    data class RecordDeleted(val shape: String) : RepeatChange

    /** The second firing failed, as [why] says, and committed nothing. */
    data class Failed(val why: String) : RepeatChange
}

/** What the evaluator said of an example for a rule fired twice. */
sealed interface RepeatReplayed {
    /** The second firing changed something, [change]. */
    data class Confirmed(val change: RepeatChange) : RepeatReplayed

    /** The example is not one the question describes, or the second firing changed nothing, as [said]. */
    data class Disagreed(val said: String) : RepeatReplayed
}

/** What a question about a prohibition and a rule's body asked, for its replay. */
data class NeverReplay(val rule: RuleDecl, val never: velle.NeverDecl, val conditionHeld: Boolean, val assumed: List<velle.NeverDecl>)

/** What the evaluator said of an example for a prohibition and a rule's body. */
sealed interface ProhibitionReplayed {
    /** The firing leaves a record the prohibition forbids. */
    data object Confirmed : ProhibitionReplayed

    /** The example starts from records some prohibition already forbids, [why], which no transaction leaves. */
    data class NotAStateTheRuntimeReaches(val why: String) : ProhibitionReplayed

    /** The evaluator disagrees with the question's own part of the example, as [said]. */
    data class Disagreed(val said: String) : ProhibitionReplayed
}

/**
 * The replay of a solver's example through the real evaluator (D3 of `working-docs/questions/OQ257-proofs-by-a-solver.md`,
 * the second check on the translation): the example's records are made in a system of their own, with its clock at
 * the example's moment, and each condition is read of the subject by `eval`. An example is shown to an author only when
 * the evaluator agrees.
 */
object Replay {

    fun of(model: Model, example: Example, conditions: List<Condition>): Replayed {
        // a record of a transient act is gone once the commit that made it closes, and the conditions are read after
        val system = VelleSystem(model.withEveryActKept, startTime = example.now ?: DEFAULT_MOMENT, zone = example.zone)
        return system.scope {
            val handles = madeRecords(system, example)
            val subjectHandle = handles.getValue(example.subject)
            conditions.firstNotNullOfOrNull { condition -> disagreement(system, condition, subjectHandle) } ?: Replayed.Confirmed
        }
    }

    /**
     * The replay of an example for a rule's body: the example's records are made, the rule's condition must hold for
     * the subject, the body's mutations are applied with no other rule fired, and the condition must still hold for
     * the subject, which the body must not have deleted. Confirmed means the rule would fire again for the record.
     */
    fun ofBody(model: Model, example: Example, rule: RuleDecl): Replayed {
        val system = VelleSystem(model.withEveryActKept, startTime = example.now ?: DEFAULT_MOMENT, zone = example.zone)
        val condition = Condition.Membership(rule.condition)
        return system.scope {
            val subjectHandle = madeRecords(system, example).getValue(example.subject)
            disagreement(system, condition, subjectHandle) ?: afterTheBody(system, rule, condition, subjectHandle)
        }
    }

    /**
     * The replay of an example for a rule fired twice: the example's records are made, the rule's condition must hold
     * for the subject, the body's mutations are applied with no other rule fired, the subject must still be there and
     * still meet the condition, and the body's mutations, read again in the state the first left, are applied a second
     * time at the same moment. Confirmed means the second firing failed, created or deleted a record, or left a stored
     * field, other than one declared `tolerates duplication`, different from what the first left.
     */
    fun ofRepeat(model: Model, example: Example, rule: RuleDecl): RepeatReplayed {
        val system = VelleSystem(model.withEveryActKept, startTime = example.now ?: DEFAULT_MOMENT, zone = example.zone)
        val condition = Condition.Membership(rule.condition)
        return system.scope {
            val subjectHandle = madeRecords(system, example).getValue(example.subject)
            val firstFiring = disagreement(system, condition, subjectHandle) ?: afterTheBody(system, rule, condition, subjectHandle)
            if (firstFiring is Replayed.Disagreed) RepeatReplayed.Disagreed(firstFiring.said)
            else secondFiring(system, rule, subjectHandle)
        }
    }

    private fun secondFiring(system: VelleSystem, rule: RuleDecl, subjectHandle: Long): RepeatReplayed {
        val afterFirst = storedState(system)
        try {
            system.commitProcessor.applyWithNothingFired(system.ruleFiring.mutationsOf(rule, subjectHandle))
        } catch (failure: Exception) {
            return RepeatReplayed.Confirmed(RepeatChange.Failed(failure.message ?: failure.toString()))
        }
        val change = firstChange(system, afterFirst, storedState(system))
            ?: return RepeatReplayed.Disagreed("the second firing changes nothing")
        return RepeatReplayed.Confirmed(change)
    }

    /** Every record that is still there, by its handle: its shape and its stored fields. */
    private fun storedState(system: VelleSystem): Map<Long, Pair<String, Map<String, Value>>> =
        system.workingSet.instances.filterKeys { handle -> handle !in system.workingSet.pendingDeleted }
            .mapValues { (_, instance) -> instance.shape to instance.fields.toMap() }

    /** The first difference between [before] and [after], leaving out each field declared `tolerates duplication`; null when there is none. */
    private fun firstChange(system: VelleSystem, before: Map<Long, Pair<String, Map<String, Value>>>, after: Map<Long, Pair<String, Map<String, Value>>>): RepeatChange? {
        after.keys.firstOrNull { handle -> handle !in before }?.let { handle -> return RepeatChange.RecordCreated(after.getValue(handle).first) }
        before.keys.firstOrNull { handle -> handle !in after }?.let { handle -> return RepeatChange.RecordDeleted(before.getValue(handle).first) }
        for ((handle, record) in before) {
            val (shape, fieldsBefore) = record
            val fieldsAfter = after.getValue(handle).second
            val tolerated = toleratedFields(system.model, shape)
            val changed = (fieldsBefore.keys + fieldsAfter.keys).filter { field -> field !in tolerated }
                .firstOrNull { field -> !sameStored(system, fieldsBefore[field], fieldsAfter[field]) } ?: continue
            return RepeatChange.FieldChanged(shape, changed, fieldsBefore[changed], fieldsAfter[changed])
        }
        return null
    }

    private fun sameStored(system: VelleSystem, before: Value?, after: Value?): Boolean =
        system.evaluator.valueEquals(before ?: Value.VNone, after ?: Value.VNone)

    private fun toleratedFields(model: Model, shape: String): Set<String> =
        model.shapes[shape]?.members?.filterIsInstance<velle.StoredProp>()?.filter { field -> field.tolerates == "duplication" }?.map { field -> field.name }?.toSet().orEmpty()

    /**
     * The replay of an example for a prohibition and a rule's body: the example's records are made; the rule's
     * condition holds for the subject when [NeverReplay.conditionHeld] says the question took it to; no record meets
     * any of the assumed prohibitions; the body's mutations are applied with no other rule fired; and some record
     * that is still there meets the asked prohibition. Confirmed means the firing leaves the books in a state the
     * prohibition forbids, from one every prohibition allowed.
     */
    fun ofProhibition(model: Model, example: Example, asked: NeverReplay): ProhibitionReplayed {
        val system = VelleSystem(model.withEveryActKept, startTime = example.now ?: DEFAULT_MOMENT, zone = example.zone)
        return system.scope {
            val subjectHandle = madeRecords(system, example).getValue(example.subject)
            val condition = Condition.Membership(asked.rule.condition)
            val conditionFails = if (asked.conditionHeld) disagreement(system, condition, subjectHandle) else null
            when {
                conditionFails != null -> ProhibitionReplayed.Disagreed(conditionFails.said)
                else -> brokenBefore(system, asked.assumed)?.let { broken -> ProhibitionReplayed.NotAStateTheRuntimeReaches(broken) }
                    ?: prohibitionAfterTheBody(system, asked, subjectHandle)
            }
        }
    }

    /** Which assumed prohibition a record of the example already meets, in words; null when none does. */
    private fun brokenBefore(system: VelleSystem, assumed: List<velle.NeverDecl>): String? {
        val broken = try {
            assumed.firstOrNull { never -> forbiddenRecords(system, never).isNotEmpty() } ?: return null
        } catch (failure: Exception) {
            return "the runtime failed on the records it found before the rule fires: ${failure.message}"
        }
        return "the records it found already meet the prohibition (${velle.Printer.prohibitionBody(broken)}) before the rule fires"
    }

    private fun prohibitionAfterTheBody(system: VelleSystem, asked: NeverReplay, subjectHandle: Long): ProhibitionReplayed {
        try {
            system.commitProcessor.applyWithNothingFired(system.ruleFiring.mutationsOf(asked.rule, subjectHandle))
        } catch (failure: Exception) {
            return ProhibitionReplayed.Disagreed("the body failed: ${failure.message}")
        }
        val forbidden = try {
            forbiddenRecords(system, asked.never)
        } catch (failure: Exception) {
            return ProhibitionReplayed.Disagreed("the runtime failed: ${failure.message}")
        }
        return if (forbidden.isNotEmpty()) ProhibitionReplayed.Confirmed
        else ProhibitionReplayed.Disagreed("the runtime finds no record the prohibition forbids after the body")
    }

    /** The records still there that meet [never], as the runtime reads them at a transaction's close. */
    private fun forbiddenRecords(system: VelleSystem, never: velle.NeverDecl): List<Long> =
        system.model.basesOfExpr(never.target).flatMap { base -> system.workingSet.liveIds(base) }
            .filter { handle -> system.evaluator.memberOfRefExpr(handle, never.target) }

    private fun afterTheBody(system: VelleSystem, rule: RuleDecl, condition: Condition, subjectHandle: Long): Replayed {
        try {
            system.commitProcessor.applyWithNothingFired(system.ruleFiring.mutationsOf(rule, subjectHandle))
        } catch (failure: Exception) {
            return Replayed.Disagreed(condition, "the body failed: ${failure.message}")
        }
        if (subjectHandle in system.workingSet.pendingDeleted) return Replayed.Disagreed(condition, "the body deletes the record")
        return disagreement(system, condition, subjectHandle) ?: Replayed.Confirmed
    }

    /**
     * Each record of the example, made as a seed is, then given every field the example names. The fields are written
     * after every record exists, so two records may name each other. Called inside the system's `scope`.
     */
    internal fun madeRecords(system: VelleSystem, example: Example): Map<ExampleRecord, Long> {
        val referenced = example.fields.values.flatMap { fields -> fields.values.filterIsInstance<ExampleValue.ReferenceTo>().map { reference -> reference.record } }
        val records = (listOf(example.subject) + example.fields.keys + referenced).distinct()
        val handles = records.associateWith { record -> system.envelope.seed(record.shape, emptyMap()) }
        for ((record, fields) in example.fields) {
            val instance = system.instance(handles.getValue(record)) ?: continue
            for ((field, value) in fields) {
                when (value) {
                    ExampleValue.Absent -> instance.fields.remove(field)
                    is ExampleValue.Of -> instance.fields[field] = value.value
                    is ExampleValue.ReferenceTo -> instance.fields[field] = Value.VRef(handles.getValue(value.record))
                }
            }
        }
        return handles
    }

    private fun disagreement(system: VelleSystem, condition: Condition, subjectHandle: Long): Replayed.Disagreed? {
        val evaluator = system.evaluator
        val holds = try {
            when (condition) {
                is Condition.Membership -> evaluator.memberOfRefExpr(subjectHandle, condition.condition)
                is Condition.Predicate -> evaluator.truthy(evaluator.eval(condition.expression, Evaluator.Ctx(condition.scope, subjectHandle)))
            }
        } catch (failure: Exception) {
            return Replayed.Disagreed(condition, "the runtime failed: ${failure.message}")
        }
        return if (holds) null else Replayed.Disagreed(condition, "the runtime says it does not hold")
    }

    private val DEFAULT_MOMENT: Instant = Instant.parse("2026-01-01T09:00:00Z")
}
