package velle.translation

import velle.Model
import velle.NotExpr
import velle.RefNot
import velle.solver.Solver

/** One question about conditions over one record of the base shape [base]: can every one of [conditions] hold for it? */
data class ConditionQuestion(val base: String, val conditions: List<Condition>)

/**
 * Every question the validator and the diagrams ask about conditions over one record of one spec, answered by the
 * solver through the translation of expressions. Each question is asked of a solver of its own ([Solver.forOneQuestion]),
 * so its answer, its example, and its steps depend on the question alone, never on which were asked before it. A
 * question asked twice is answered once and the answer kept.
 *
 * The answer is one of three, and only [ConditionAnswer.Proven] lets a check pass: shown wrong and not proven both
 * refuse, so an uncertain answer is never accepted.
 */
class ConditionProver(
    private val model: Model,
    /** How a question about a rule's body is answered the first time. */
    private val askingOfBody: (velle.RuleDecl) -> ConditionAnswer = { rule -> bodyAskedOfAFreshSolver(model, rule) },
    /** How a question is answered the first time; a test may stand in for the solver to force an answer. */
    private val asking: (ConditionQuestion) -> ConditionAnswer = { question -> askedOfAFreshSolver(model, question) },
) {

    private val answers = linkedMapOf<ConditionQuestion, ConditionAnswer>()
    private val bodyAnswers = linkedMapOf<String, ConditionAnswer>()

    /** Every question asked so far, in the order first asked. */
    val asked: List<ConditionQuestion> get() = answers.keys.toList()

    /**
     * The message of every fault in Velle the questions found: an example the solver gave, through no unknown, that the
     * evaluator disagrees with. Each is a diagnostic of its own, so the spec does not compile, and the check that asked
     * adds nothing of its own, since the fault is Velle's and not the author's.
     */
    val faults: Set<String> get() = (answers.values + bodyAnswers.values).mapNotNull { answer -> faultMessage(answer) }.toCollection(linkedSetOf())

    /** Can every one of [conditions] hold for one record of [base]? */
    fun canAllHold(base: String, conditions: List<Condition>): ConditionAnswer =
        answer(ConditionQuestion(base, conditions))

    /**
     * Does every record of [base] meet at least one of [conditions]? Asked as "can a record meet none of them?":
     * proven means every record meets one, and a confirmed example is a record that meets none.
     */
    fun coverEvery(base: String, conditions: List<Condition>): ConditionAnswer =
        canAllHold(base, conditions.map { condition -> negated(condition) })

    /**
     * Does firing [rule] take its record out of the rule's own condition? Asked as "can the condition still hold for
     * the record after the body?" ([RuleBodyQuestions]): proven means it cannot, and a confirmed example is a record
     * the rule would fire for again. Asked of a solver of its own the first time and kept.
     */
    fun leavesItsCondition(rule: velle.RuleDecl): ConditionAnswer =
        bodyAnswers.getOrPut(rule.name) { askingOfBody(rule) }

    /** The answer to [question], asked of a solver of its own the first time and kept. */
    fun answer(question: ConditionQuestion): ConditionAnswer =
        answers.getOrPut(question) { asking(question) }

    private fun faultMessage(answer: ConditionAnswer): String? =
        ((answer as? ConditionAnswer.NotProven)?.reason as? NotProvenReason.FaultInVelle)?.message

    companion object {
        private fun askedOfAFreshSolver(model: Model, question: ConditionQuestion): ConditionAnswer =
            Solver.forOneQuestion().use { solver -> ConditionQuestions(model, solver).canAllHold(question.base, question.conditions).answer }

        private fun bodyAskedOfAFreshSolver(model: Model, rule: velle.RuleDecl): ConditionAnswer =
            Solver.forOneQuestion().use { solver -> RuleBodyQuestions(model, solver).staysInItsCondition(rule).answer }

        /** The condition that holds exactly when [condition] does not. */
        fun negated(condition: Condition): Condition = when (condition) {
            is Condition.Membership -> Condition.Membership(RefNot(condition.condition))
            is Condition.Predicate -> Condition.Predicate(NotExpr(condition.expression), condition.scope)
        }
    }
}
