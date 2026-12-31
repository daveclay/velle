package velle.prover.tableau

/**
 * The answers to the questions of one kind asked so far, each kept under its question. A question asked twice is
 * answered once. The question is a data class of its own for each kind, so that the key says what was asked.
 */
internal class KeptAnswers<Question, Answer> {
    private val answerByQuestion = HashMap<Question, Answer>()

    /** The answer kept for [question], or the one [asking] gives, which is then kept. */
    fun answerTo(question: Question, asking: () -> Answer): Answer = answerByQuestion.getOrPut(question, asking)
}
