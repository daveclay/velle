package velle.proof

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

/**
 * The replay of the prover's example through the real evaluator, the second check on the prover
 * (`wiki/Normative/checks.md` V9): the example's records are made in a system of their own, with its clock at
 * the example's moment, and each condition is read of the subject by `eval`. An example is shown to an author only when
 * the evaluator agrees.
 */
object Replay {

    fun of(model: Model, example: Example, conditions: List<Condition>): Replayed {
        // a record of an act that is not stored is gone once the commit that made it closes, and the conditions are read after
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
        val handles = seededWithNoField(system, example)
        giveFields(system, example, handles, toRecord = { true })
        return handles
    }

    /** Each record of the example, those it only points at included, seeded with no field. */
    private fun seededWithNoField(system: VelleSystem, example: Example): Map<ExampleRecord, Long> {
        val referenced = example.fields.values.flatMap { fields -> fields.values.filterIsInstance<ExampleValue.ReferenceTo>().map { reference -> reference.record } }
        val records = (listOf(example.subject) + example.fields.keys + referenced).distinct()
        return records.associateWith { record -> system.envelope.seed(record.shape, emptyMap()) }
    }

    /**
     * Gives each record [toRecord] admits every field the example names for it, in the records the runtime has read
     * and not in the store: the fields last until a transaction opens or a record is seeded.
     */
    private fun giveFields(system: VelleSystem, example: Example, handles: Map<ExampleRecord, Long>, toRecord: (ExampleRecord) -> Boolean) {
        for ((record, fields) in example.fields) {
            if (!toRecord(record)) continue
            val instance = system.instance(handles.getValue(record)) ?: continue
            for ((field, value) in fields) {
                when (value) {
                    ExampleValue.Absent -> instance.fields.remove(field)
                    is ExampleValue.Of -> instance.fields[field] = heldByTheTypesOf(system, value.value)
                    is ExampleValue.ReferenceTo -> instance.fields[field] = Value.VRef(handles.getValue(value.record))
                }
            }
        }
        giveCapturedValues(system, example, handles, toRecord)
    }

    /**
     * Gives each record [toRecord] admits every captured value the example names for it, as the runtime holds the
     * values a record captured when it entered a refinement: read with them, the record has been in the refinement
     * since they were captured. They last as long as the fields do.
     */
    private fun giveCapturedValues(system: VelleSystem, example: Example, handles: Map<ExampleRecord, Long>, toRecord: (ExampleRecord) -> Boolean) {
        for ((record, capturedValues) in example.captured) {
            if (!toRecord(record)) continue
            val handle = handles[record] ?: continue
            val valuesByRefinement = capturedValues.entries.groupBy({ (capturedName, _) -> capturedName.refinement }, { (capturedName, value) -> capturedName.name to heldByTheTypesOf(system, value) })
            for ((refinement, values) in valuesByRefinement) system.workingSet.captures[handle to refinement] = values.toMap()
        }
    }

    /**
     * [value] as [system] holds it. The replay runs on a copy of the model, in which a type the spec declares by its
     * words is an object of its own, and the runtime tells two values apart by the type object each carries.
     */
    private fun heldByTheTypesOf(system: VelleSystem, value: Value): Value {
        if (value is Value.VVals) return value.copy(values = value.values.map { held -> heldByTheTypesOf(system, held) })
        val declaredValue = value as? Value.VExt ?: return value
        val typeOfTheSystem = system.model.registry[declaredValue.type.qualifiedName] ?: return value
        return Value.VExt(typeOfTheSystem, declaredValue.v)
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
