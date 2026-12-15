package velle.conditionsolver.tableau

import velle.conditionsolver.conditions.AtLeast
import velle.conditionsolver.conditions.Condition
import velle.conditionsolver.conditions.Conditional
import velle.conditionsolver.conditions.DerivedValue
import velle.conditionsolver.conditions.Field
import velle.conditionsolver.conditions.Latest
import velle.conditionsolver.conditions.Not
import velle.conditionsolver.conditions.RecordValue
import velle.conditionsolver.conditions.Rewriter
import velle.conditionsolver.conditions.Subject
import velle.conditionsolver.conditions.Value
import velle.conditionsolver.conditions.and
import velle.conditionsolver.conditions.normalize
import velle.conditionsolver.conditions.or

/*
 * A required field that is given an absent value (Reference section 14, "A required field given an absent value").
 *
 * A `from` block, an assignment, or a field `initially` may fill a required field with a selection: `first(...)`, `latest(...)`, `(Shape for expr)`, or a key
 * filter. When the selection matches nothing, the value is absent, and a required field cannot hold an absence, so the firing fails. A firing inside the
 * transaction of an act (on commit, `when`, `leaving`, `entering`) undoes the commit, and the act comes back refused. A firing on a schedule only fails:
 * the record that set the rule off stays, and the firing fails again at the next tick. A firing `after commit` undoes the transaction that the rule starts, the commit of the act is
 * kept, and the result of the act reports the failure.
 *
 * What the checks take from those sentences:
 * - The selection is read in the state before the commit of the firing (evaluation.md, "Processing one commit"), which is the state that the firing reads.
 * - The question for the tableau is whether the trigger of the rule can hold together with an empty selection in that state, with every real prohibition and every proven fact
 *   about the books assumed (a fact that only a whole transaction keeps is used only at the start of a transaction).
 * - A rule that reads a state between commits is followed through the tree of consequences of each transaction start that can set it off, the way the refusal analysis
 *   follows a consequence, so that a fact about the settled books at the start of the transaction can be used with the commits that came before the firing.
 * - A rule that names a schedule (with or without `after commit`), or that fires in a transaction that such a rule started, is held to the strict test: one reachable
 *   failing firing is an error. Any other rule, including one with only `after commit`, is held to the normal test: an error
 *   only when every firing fails, and otherwise the neutral answer that the act can come back refused.
 */

/** What the checker says about one required field that a rule fills with a selection. */
enum class FillAnswer(val word: String) {
    /** Every firing fails, and a witness shows that a firing can happen. The rule can never succeed (the normal test). */
    ERROR("error"),

    /** The rule, or the start of its transaction, names a schedule, and a witness shows a state in which a firing fails (the strict test). */
    SCHEDULED_ERROR("error: a scheduled firing can fail"),

    /** Some firing can fail and some firing can succeed (or the tableau could not tell whether some firing succeeds). The act that sets off the failing firing comes back refused. Not used when a start that names a schedule can reach the failing firing: that case is SCHEDULED_ERROR. */
    REFUSED_AT_END("the act can come back refused"),

    /** The checker could not be certain. [RequiredFieldFinding.suspected] says that the tableau found a state in which a firing fails. */
    COULD_NOT_TELL("could not tell"),

    /** The selection cannot be empty in the state that the firing reads. */
    SAFE("safe"),
}

/**
 * One answer: the rule [rule] fills the required field [field] of the record that [target] names (a creation or an assignment) with a selection. [text] says how the
 * rule fills the field. [suspected] is set for a "could not tell" in which the tableau found a failing firing and the witness rule could not confirm it.
 */
data class RequiredFieldFinding(
    val rule: String,
    val target: String,
    val field: String,
    val text: String,
    val answer: FillAnswer,
    val reason: String,
    val suspected: FillAnswer? = null,
    /** The state that the tableau found, printed. */
    val example: String? = null,
    val search: WitnessResult? = null,
    /** The inputs for which the selection is empty, described as conditions, when the question could list them. */
    val refusedCases: RefusedCases? = null,
)

/** A fill that the checker could not call safe, as the place to look for a fact: the forbidden configuration `trigger and the selection is empty`, about a record of [base]. */
class FailedFill(val rule: String, val base: String, val forbidden: Condition, val text: String)

/** One required field of one creation or assignment of a rule, with the condition under which the value is absent, written about the record that the rule fires for. */
internal class Fill(
    val rule: String,
    val target: String,
    val field: String,
    val text: String,
    /** The condition under which the value is absent, or null when the checker does not follow the value (then [unknown] says why). */
    val absent: Condition?,
    val unknown: String?,
)

/** How a value that a rule writes can be absent because of a selection. */
internal sealed interface Absence {
    /** The value reads no selection that can match nothing. */
    data object Never : Absence

    /** The value is absent exactly when [when] holds, in the state that the firing reads. */
    class When(val condition: Condition) : Absence

    /** The value reads a selection in a way that the checker does not follow. */
    class Unknown(val why: String) : Absence
}

/** When the value is absent because a selection in the value matches nothing. */
internal fun absenceOf(value: Value): Absence = when (value) {
    is Latest -> Absence.When(normalize(Not(AtLeast(1, value.collection))))
    is DerivedValue -> absenceOf(value.definition)
    is Field -> when (val inner = absenceOf(value.of)) {
        is Absence.Never -> Absence.Never
        is Absence.When -> inner
        is Absence.Unknown -> inner
    }
    is Conditional -> {
        val thenAbsence = absenceOf(value.then)
        val otherwiseAbsence = absenceOf(value.otherwise)
        when {
            thenAbsence is Absence.Unknown -> thenAbsence
            otherwiseAbsence is Absence.Unknown -> otherwiseAbsence
            thenAbsence is Absence.Never && otherwiseAbsence is Absence.Never -> Absence.Never
            else -> {
                val whenThen = (thenAbsence as? Absence.When)?.condition ?: velle.conditionsolver.conditions.Never
                val whenElse = (otherwiseAbsence as? Absence.When)?.condition ?: velle.conditionsolver.conditions.Never
                Absence.When(normalize(or(listOf(and(listOf(value.condition, whenThen)), and(listOf(Not(value.condition), whenElse))))))
            }
        }
    }
    else -> if (readsSelection(value)) Absence.Unknown("the value combines a selection with other values, and the checker does not follow the absence through that form") else Absence.Never
}

private fun readsSelection(searchedValue: Value): Boolean {
    var found = false
    object : Rewriter() {
        override fun value(value: Value): Value {
            if (value is Latest) found = true
            return super.value(value)
        }
    }.value(searchedValue)
    return found
}

/**
 * The value [defaultValue], which a field default reads about the record that the creation makes, with every field of that record replaced by the value that the creation block gives.
 * The result is read about the record that the rule fires for. Returns null when the default reads the new record in another way (a field that the block does not give,
 * or the record itself), because then the default cannot be read before the record exists.
 */
internal fun readInCreation(defaultValue: Value, createdShape: String, given: Map<String, Value>): Value? {
    var bad = false
    val rewritten = try {
        object : Rewriter() {
            override fun value(value: Value): Value = when {
                value is Field && value.of is RecordValue && value.of.record is Subject && value.of.record.shape == createdShape ->
                    given[value.name] ?: run { bad = true; value }
                value is RecordValue && value.record is Subject && value.record.shape == createdShape -> { bad = true; value }
                else -> super.value(value)
            }
        }.value(defaultValue)
    } catch (exception: ClassCastException) {
        return null
    }
    return if (bad) null else rewritten
}
