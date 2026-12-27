package velle.translation

/**
 * An answer about conditions over one record of [base], read by a check: whether the check may pass, and what its
 * message says when it refuses. Only a proof lets a check pass. A fault in Velle also adds nothing to the check's own
 * diagnostics, because the fault is reported as a diagnostic of its own ([ConditionProver.faults]) and the spec does
 * not compile either way.
 */
class ProverVerdict(val base: String, val answer: ConditionAnswer) {

    val proven: Boolean get() = answer == ConditionAnswer.Proven

    val isFault: Boolean get() = ((answer as? ConditionAnswer.NotProven)?.reason) is NotProvenReason.FaultInVelle

    /** Whether the check adds nothing for this answer: it is proven, or it is a fault in Velle, reported on its own. */
    val checkAddsNothing: Boolean get() = proven || isFault

    /** The record that shows the conditions holding together, as "an Order with amount 101"; null when none was shown. */
    val exampleInWords: String? get() = (answer as? ConditionAnswer.ShownWrong)?.example?.describedInWords(base)

    /** The records of the example and how each refers to another, with no values; null when no example was shown. */
    val recordsOfTheCaseInWords: String? get() = (answer as? ConditionAnswer.ShownWrong)?.example?.recordsInWords()

    /** Why the compiler could not prove it, as a clause that follows "because"; null when it was proven or shown. */
    val notProvenInWords: String? get() = ((answer as? ConditionAnswer.NotProven)?.reason)?.let { reason -> AnswerInWords.notProven(reason) }

    companion object {
        val PROVEN_FOR_EVERY_BASE = ProverVerdict("", ConditionAnswer.Proven)
    }
}

/** What an author reads about an answer that is not a proof. No mark's number and no word of the solver's appear. */
object AnswerInWords {

    /** The most expressions a message names before it says how many more there are. */
    private const val MOST_NAMED = 3

    /** Why a question was not proven, as a clause that follows "because". */
    fun notProven(reason: NotProvenReason): String = when (reason) {
        NotProvenReason.SolverCouldNotTell -> "the question takes more work than the compiler allows itself"
        is NotProvenReason.ExampleNotBuilt -> "the only record it found to show otherwise holds a value no field can hold"
        is NotProvenReason.ThroughUnknowns -> notWorkedOut(reason.unknowns)
        is NotProvenReason.FaultInVelle -> "of a fault in Velle itself"
        is NotProvenReason.NotAsked -> reason.why
        is NotProvenReason.ConditionSolverCouldNotTell -> reason.why
    }

    /**
     * "it does not work out the value of `exists Payment for this`". Every unknown met is named; with one, it is the one
     * the proof failed on, since without it the evaluator would have confirmed the example or found a fault.
     */
    private fun notWorkedOut(unknowns: Set<UnknownMet>): String {
        val expressions = unknowns.map { unknown -> unknown.expression }.distinct().sorted()
        if (expressions.size == 1) return "it does not work out the value of `${expressions.single()}`${whyNot(unknowns)}"
        val named = expressions.take(MOST_NAMED).joinToString(", ") { expression -> "`$expression`" }
        val more = (expressions.size - MOST_NAMED).takeIf { count -> count > 0 }?.let { count -> ", and $count more" } ?: ""
        return "it does not work out the value of one of $named$more"
    }

    /** ", since it does not reason about a text pattern", for the one unknown met; empty when it has no plain reason. */
    private fun whyNot(unknowns: Set<UnknownMet>): String {
        val reasons = unknowns.map { unknown -> unknown.reason }.toSet()
        return reasons.singleOrNull()?.let { reason -> ", ${reasonInWords(reason)}" } ?: ""
    }

    private fun reasonInWords(reason: UnknownReason): String = when (reason) {
        UnknownReason.DIVISION -> "since it does not reason about a division or a remainder"
        UnknownReason.TEXT_PATTERN -> "since it does not reason about a text pattern"
        UnknownReason.HELD -> "since it looks only at the records it can name, and another record may point at the one asked about"
        UnknownReason.EXISTS -> "since it looks only at the records it can name, and there may be others"
        UnknownReason.COUNT -> "since it counts only the records it can name, and there may be others"
        UnknownReason.SUM -> "since it adds up only the records it can name, and there may be others"
        UnknownReason.SELECTED_RECORD -> "since it does not reason about which record a read selects"
        UnknownReason.COLLECTION -> "since it does not reason about what a collection holds"
        UnknownReason.WALK -> "since it does not reason about the records a walk reaches"
        UnknownReason.CASE_OR_TRIM -> "since it does not reason about a change of case or a trim"
        UnknownReason.CALENDAR_PART -> "since it does not reason about a part of the calendar or the clock"
        UnknownReason.TEXT_READ_AS_TYPE -> "since it does not reason about a text read as another type"
        UnknownReason.TEXT_ORDER_OR_LENGTH -> "since it does not reason about the order or the length of texts"
        UnknownReason.EXTENSION -> "since it does not reason about what an extension type or function computes"
        UnknownReason.CAPTURED_VALUE -> "since it does not reason about a captured value"
        UnknownReason.TEXT_WITH_OTHER_PIECE -> "since it does not reason about a text built from a value that is not a text"
        UnknownReason.QUERY_RECORD -> "since it does not reason about a record a query supplies"
        UnknownReason.UNION_RECORD -> "since it does not know the shape of a record that may be of several shapes"
        UnknownReason.FAILS_AT_RUN_TIME -> "which can fail when the spec runs"
        UnknownReason.LOOP -> "since it does not reason about what a `for each` does, which runs once per element"
        UnknownReason.WRITE_THROUGH_COLLECTION -> "since it does not reason about which records a write to a collection reaches"
        UnknownReason.STARTING_VALUE -> "since it does not reason about the starting value of a created record"
        UnknownReason.VALUE_READ_AS_FIELD_TYPE -> "since it does not reason about a value the field's type reads as one of its own"
        UnknownReason.DELETED_RECORD -> "since it does not reason about a record the body deletes"
        UnknownReason.CHANGED_BY_THE_BODY -> "since it does not reason about how the body changes it"
    }
}
