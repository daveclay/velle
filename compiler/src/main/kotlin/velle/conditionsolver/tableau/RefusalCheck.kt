package velle.conditionsolver.tableau

import velle.conditionsolver.conditions.Condition
import velle.conditionsolver.conditions.Conditions
import velle.conditionsolver.conditions.Value
import velle.StoredProp
import velle.VType

/*
 * Checks the example of a refusal finding with the independent evaluator. The tableau answers a question about the state that a rule
 * writes by reading the written state off the state before the write (it replaces the written fields by the expressions of the rule).
 * This check does not trust that step. It takes the example, which is the state before the write, applies the writes of the rule with
 * ApplyWrite, and asks the evaluator about the real state after the write.
 *
 * The steps, which a failure names by number:
 * 1. Every prohibition that the question used as a fact holds for every record of its shape in the state before the write.
 * 2. The trigger of the rule holds for the subject, which is the record with the id 0.
 * 3. The writes of the rule can be worked out in the state before the write and applied.
 * 4. In the state after the write, the forbidden configuration holds for some record (for a witness of a refused state), or holds for no
 *    record that it did not already hold for (for a witness that some firing succeeds). For a deletion, some record still points at the
 *    deleted record, or no record does.
 * 5. For a case that the report sorts by what the author expected, the example meets the input condition that the report prints.
 * 6. When the subject is the arriving record, no stored record points at the subject through a link that only an inline part or a later rule can fill.
 */

/** A write of a rule body, with the values still written about the subject of the rule. The values are worked out in the state before the write. */
internal sealed interface PlannedWrite {
    /** Sets [field] of the record that [target] names. */
    class Assign(val target: Value, val field: String, val value: Value) : PlannedWrite

    /** Creates a record of [shape] with the fields of the creation block. */
    class Create(val shape: String, val values: Map<String, Value>) : PlannedWrite

    /** Deletes the record that [target] names. */
    class Delete(val target: Value) : PlannedWrite
}

/** What the state after the write must show. */
internal sealed interface Goal {
    /** The forbidden configuration [condition], written about a record of [base], holds for some record. */
    class Forbidden(val base: String, val condition: Condition) : Goal

    /** Some record of [holderShape] points through [field] at the record that [deleted] names, and that record is gone. */
    class HolderPoints(val holderShape: String, val field: String, val deleted: Value) : Goal
}

/** Everything that the check needs to know about one question. */
internal class CheckPlan(
    /** The prohibitions that the tableau used as facts in the question. */
    val facts: ProhibitionSet,
    /** The parts of the question that say the rule fires. */
    val trigger: List<Condition>,
    val writes: List<PlannedWrite>,
    val goal: Goal,
    /** The condition that the report prints for the refused inputs, or null when the report prints none. */
    val inputCondition: Condition?,
    /** The links that no stored record may use to point at the subject, because the subject is the arriving record (see [ArrivingRecord]). */
    val arrival: List<ArrivalLink> = emptyList(),
)

/** One place where the evaluator said no, or could not say. [step] is 0 when the example itself is missing. */
data class StepFailure(val step: Int, val what: String) {
    override fun toString() = if (step == 0) what else "step $step: $what"
}

/** What the evaluator made of one example: [disagreements] are the steps that the evaluator says are false, and [unchecked] are the steps that the evaluator could not decide. */
class CheckOutcome(val disagreements: List<StepFailure>, val unchecked: List<StepFailure>) {
    enum class Status { AGREED, DISAGREED, UNCHECKED }

    val status: Status
        get() = when {
            disagreements.isNotEmpty() -> Status.DISAGREED
            unchecked.isNotEmpty() -> Status.UNCHECKED
            else -> Status.AGREED
        }

    companion object {
        fun unchecked(why: String) = CheckOutcome(emptyList(), listOf(StepFailure(0, why)))
    }
}

internal class RefusalChecker(private val conditions: Conditions, reading: AbsentMembership = AbsentMembership.NOT_IN_ANY) {
    private val model = conditions.model
    private val evaluator = Evaluator(conditions, reading)

    /** Raised when a step cannot be decided, with the sentence that says why. */
    internal class Undecided(why: String) : RuntimeException(why, null, false, false)

    /**
     * Runs the five steps on [example], the state before the write. With [succeeds] false, the example claims that the rule leaves a refused
     * state, and with [succeeds] true, the example claims that the rule leaves a state that the constraint accepts.
     */
    fun check(example: Example, plan: CheckPlan, succeeds: Boolean): CheckOutcome {
        val disagreements = mutableListOf<StepFailure>()
        val unchecked = mutableListOf<StepFailure>()
        fun run(step: Int, body: () -> String?) {
            try {
                body()?.let { disagreements += StepFailure(step, it) }
            } catch (undecided: Undecided) {
                unchecked += StepFailure(step, undecided.message ?: "the evaluator could not decide")
            }
        }
        run(1) { facts(example, plan.facts) }
        run(2) { trigger(example, plan.trigger) }
        run(6) { arrival(example, plan.arrival) }
        var after: Example? = null
        var deleted: Int? = null
        try {
            val writes = resolve(example, plan.writes)
            after = ApplyWrite.apply(example, writes)
            (plan.goal as? Goal.HolderPoints)?.let { deleted = recordOf(example, it.deleted, "the deleted record") }
        } catch (undecided: Undecided) {
            unchecked += StepFailure(3, undecided.message ?: "the writes could not be worked out")
        }
        after?.let { stateAfter -> run(4) { goal(example, stateAfter, plan.goal, deleted, succeeds) } }
        if (!succeeds) plan.inputCondition?.let { inputCondition -> run(5) { input(example, inputCondition) } }
        return CheckOutcome(disagreements, unchecked)
    }

    private fun decided(example: Example, record: Int, condition: Condition): Boolean =
        evaluator.holds(example, record, condition) ?: throw Undecided(evaluator.why ?: "the evaluator could not decide")

    // ── Steps 1, 2, and 5 ───────────────────────────────────────────────────

    private fun facts(example: Example, facts: ProhibitionSet): String? {
        var unknown: Undecided? = null
        for (record in example.records) {
            for (prohibition in facts.appliesTo(model, record.shape)) {
                try {
                    if (!decided(example, record.id, prohibition.negated)) return "the ${prohibition.noun} ${prohibition.label} is broken by record #${record.id} (${record.shape}), which the question assumed to meet the ${prohibition.noun}"
                } catch (undecided: Undecided) {
                    if (unknown == null) unknown = Undecided("the ${prohibition.noun} ${prohibition.label} for record #${record.id}: ${undecided.message}")
                }
            }
        }
        unknown?.let { throw it }
        return null
    }

    private fun trigger(example: Example, parts: List<Condition>): String? {
        var unknown: Undecided? = null
        parts.forEachIndexed { partIndex, part ->
            try {
                if (!decided(example, 0, part)) return "the trigger of the rule (part ${partIndex + 1}) does not hold for the subject, record #0"
            } catch (undecided: Undecided) {
                if (unknown == null) unknown = Undecided("the trigger of the rule (part ${partIndex + 1}): ${undecided.message}")
            }
        }
        unknown?.let { throw it }
        return null
    }

    private fun arrival(example: Example, links: List<ArrivalLink>): String? {
        for (link in links) {
            val holder = example.records.firstOrNull { it.id != 0 && sameShape(it.shape, link.shape) && it.links[link.field] == 0 } ?: continue
            return "record #${holder.id} (${holder.shape}) points through ${link.field} at the subject, record #0, which is the arriving record and so is new"
        }
        return null
    }

    private fun input(example: Example, condition: Condition): String? =
        if (decided(example, 0, condition)) null else "the example does not meet the input condition that the report prints, for the subject, record #0"

    // ── Step 3: the writes, worked out in the state before the write ────────

    private fun valueOf(example: Example, value: Value, what: String, subject: Int = 0): ExValue? {
        val exampleValue = evaluator.valueOf(example, subject, value)
        if (exampleValue == null && evaluator.why != null) throw Undecided("$what: ${evaluator.why}")
        return exampleValue
    }

    private fun recordOf(example: Example, value: Value, what: String, subject: Int = 0): Int =
        (valueOf(example, value, what, subject) as? ExRecordRef)?.id ?: throw Undecided("$what is absent or is not a record in the example")

    /**
     * Works out every planned write in [example], the state before the write. The values are read about the record [subject], which is the record
     * that the rule fires for (the checks of a refusal use the record with the id 0). Raises [Undecided] when a value cannot be worked out.
     */
    internal fun resolve(example: Example, planned: List<PlannedWrite>, subject: Int = 0): List<Write> = planned.map { plannedWrite ->
        when (plannedWrite) {
            is PlannedWrite.Assign -> {
                val target = recordOf(example, plannedWrite.target, "the record that the rule writes", subject)
                val value = valueOf(example, plannedWrite.value, "the value written to ${plannedWrite.field}", subject)
                Write.Assign(target, plannedWrite.field, value, absentRequired = value == null && requiredStored(example, target, plannedWrite.field))
            }
            is PlannedWrite.Delete -> Write.Delete(recordOf(example, plannedWrite.target, "the record that the rule deletes", subject))
            is PlannedWrite.Create -> {
                val absent = mutableListOf<String>()
                Write.Create(plannedWrite.shape, createdValues(example, plannedWrite, subject, absent), absent)
            }
        }
    }

    /**
     * The fields of a created record: the fields that the creation block gives, evaluated in the state before the write, a timestamp that is
     * set at creation as `now`, the default of a field that has one, and an absent optional field. A field with none of these stays unset, and the evaluator
     * then refuses to read the field.
     */
    private fun createdValues(example: Example, creation: PlannedWrite.Create, subject: Int, absentRequired: MutableList<String> = mutableListOf()): Map<String, ExValue?> {
        val fieldValues = linkedMapOf<String, ExValue?>()
        val members = runCatching { model.membersOf(creation.shape) }.getOrNull() ?: throw Undecided("the shape ${creation.shape} has no members to fill")
        for (info in members.values) {
            if (info.inverse != null || info.type is VType.Coll || info.type is VType.CollS || info.type == VType.Id || info.transient) continue
            if (info.derived != null && !info.captured) continue
            val given = creation.values[info.name]
            val declared = model.shapes[info.owner]?.members?.filterIsInstance<StoredProp>()?.firstOrNull { it.name == info.name }
            when {
                info.name in creation.values -> {
                    val givenValue = valueOf(example, given!!, "the value of ${info.name} in the creation", subject)
                    fieldValues[info.name] = givenValue
                    if (givenValue == null && isRequired(info, declared)) absentRequired += info.name
                }
                info.timestamp -> fieldValues[info.name] = example.now ?: throw Undecided("the example holds no reading of now for the timestamp ${info.name}")
                declared?.initially != null -> {
                    val defaultValue = conditions.writtenValue(declared.initially!!, creation.shape)
                    // The default is written about the new record, which is not in the example yet, so the fields of the new record are read from the creation block.
                    val read = readInCreation(defaultValue, creation.shape, creation.values)
                    val computed = try { valueOf(example, read ?: defaultValue, "the default of ${info.name}", subject) } catch (undecided: Undecided) { null }
                    if (computed != null) fieldValues[info.name] = computed
                    else if (read != null && isRequired(info, declared) && evaluator.why == null) absentRequired += info.name
                }
                info.type is VType.Optional -> fieldValues[info.name] = null
            }
        }
        return fieldValues
    }

    /** Whether a stored field must hold a value: the field is not declared optional, or it is declared `? initially required`. */
    private fun isRequired(info: velle.MemberInfo, declared: StoredProp?) = info.type !is VType.Optional || declared?.initiallyRequired == true

    /** Whether the stored field [field] of the record [record] is required, so that an assignment of an absent value to the field fails. */
    private fun requiredStored(example: Example, record: Int, field: String): Boolean {
        val shape = example.record(record)?.shape ?: return false
        val info = runCatching { model.membersOf(shape)[field] }.getOrNull() ?: return false
        if (info.derived != null || info.type is VType.Coll || info.type is VType.CollS) return false
        val declared = model.shapes[info.owner]?.members?.filterIsInstance<StoredProp>()?.firstOrNull { it.name == field }
        return declared != null && isRequired(info, declared)
    }

    // ── Step 4: the state after the write ───────────────────────────────────

    private fun sameShape(shape: String, otherShape: String): Boolean {
        val named = setOf(otherShape) + model.basesOf(otherShape)
        return shape in named || model.basesOf(shape).any { it in named }
    }

    private fun goal(before: Example, after: Example, goal: Goal, deleted: Int?, succeeds: Boolean): String? = when (goal) {
        is Goal.Forbidden -> forbidden(before, after, goal, succeeds)
        is Goal.HolderPoints -> {
            val gone = deleted ?: throw Undecided("the deleted record is not known")
            val holders = after.records.filter { sameShape(it.shape, goal.holderShape) && it.links[goal.field] == gone }
            when {
                !succeeds && holders.isEmpty() -> "after the deletion, no ${goal.holderShape} record points through ${goal.field} at the deleted record #$gone, although the witness claims that one does"
                succeeds && holders.isNotEmpty() -> "after the deletion, ${holders.joinToString(", ") { "#${it.id}" }} still ${if (holders.size == 1) "points" else "point"} through ${goal.field} at the deleted record #$gone, although the witness claims that no record does"
                else -> null
            }
        }
    }

    private fun forbidden(before: Example, after: Example, goal: Goal.Forbidden, succeeds: Boolean): String? {
        val candidates = after.records.filter { sameShape(it.shape, goal.base) }
        var unknown: Undecided? = null
        var holdsFor: Int? = null
        val newlyBroken = mutableListOf<Int>()
        for (candidate in candidates) {
            val brokenAfter = try { decided(after, candidate.id, goal.condition) } catch (undecided: Undecided) { if (unknown == null) unknown = Undecided("the forbidden configuration for record #${candidate.id} after the write: ${undecided.message}"); continue }
            if (!brokenAfter) continue
            if (!succeeds) { holdsFor = candidate.id; break }
            // A state between commits may hold a broken record that this write did not break, and the question is about the write.
            val existed = before.record(candidate.id) != null
            val brokenBefore = if (!existed) false else try { decided(before, candidate.id, goal.condition) } catch (undecided: Undecided) { if (unknown == null) unknown = Undecided("the forbidden configuration for record #${candidate.id} before the write: ${undecided.message}"); continue }
            if (!brokenBefore) newlyBroken += candidate.id
        }
        if (!succeeds) {
            if (holdsFor != null) return null
            unknown?.let { throw it }
            return "after the write, the forbidden configuration holds for no ${goal.base} record, although the witness claims that the state is refused"
        }
        if (newlyBroken.isNotEmpty()) return "after the write, the forbidden configuration holds for ${newlyBroken.joinToString(", ") { "#$it" }}, although the witness claims that the state is accepted"
        unknown?.let { throw it }
        return null
    }
}
