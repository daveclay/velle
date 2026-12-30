package velle.proof

/**
 * An answer about conditions over one record of [base], read by a check: whether the check may pass, and what its
 * message says when it refuses. Only a proof lets a check pass. A fault in Velle also adds nothing to the check's own
 * diagnostics, because the fault is reported as a diagnostic of its own ([ProverAnswers.faults]) and the spec does
 * not compile either way.
 */
class ProverVerdict(val base: String, val answer: ConditionAnswer) {

    val proven: Boolean get() = answer == ConditionAnswer.Proven

    val isFault: Boolean get() = ((answer as? ConditionAnswer.NotProven)?.reason) is NotProvenReason.FaultInVelle

    /** Whether the check adds nothing for this answer: it is proven, or it is a fault in Velle, reported on its own. */
    val checkAddsNothing: Boolean get() = proven || isFault

    /** Whether the prover left the question open: neither proven nor shown wrong, and no fault in Velle. The check gives a notice. */
    val couldNotTell: Boolean get() = answer is ConditionAnswer.NotProven && !isFault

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

/** What an author reads about an answer that is not a proof. No mark's number and no word of the prover's appear. */
object AnswerInWords {

    /** Why a question was not proven, as a clause that follows "because". */
    fun notProven(reason: NotProvenReason): String = when (reason) {
        NotProvenReason.SolverCouldNotTell -> "the question takes more work than the compiler allows itself"
        is NotProvenReason.ExampleNotBuilt -> "the only record it found to show otherwise holds a value no field can hold"
        is NotProvenReason.FaultInVelle -> "of a fault in Velle itself"
        is NotProvenReason.NotAsked -> reason.why
        is NotProvenReason.ProverCouldNotTell -> reason.why
    }
}
