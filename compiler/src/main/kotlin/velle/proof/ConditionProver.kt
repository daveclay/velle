package velle.proof

import velle.Model
import velle.NotExpr
import velle.RefNot

/** One question about a rule's body alone: the name of the rule. */
private data class RuleBodyQuestion(val rule: String)

/**
 * One question whether a rule's body takes its own record into another rule's condition: the name of the rule that
 * fires, the name of the rule whose condition is entered, and the name of the rule the record was also chosen for at
 * the commit, when there is one.
 */
private data class OwnRecordTakingInQuestion(val rule: String, val entered: String, val chosenWith: String?)

/**
 * The answers to the questions of one kind asked so far, each kept under its question, in the order first asked. A
 * question asked twice is answered once.
 */
private class KeptAnswers<Question, Answer> {
    private val answerByQuestion = linkedMapOf<Question, Answer>()

    /** Every question asked so far, in the order first asked. */
    val questions: List<Question> get() = answerByQuestion.keys.toList()

    /** The answer to every question asked so far, in the order first asked. */
    val answers: List<Answer> get() = answerByQuestion.values.toList()

    /** The answer kept for [question], or the one [asking] gives, which is then kept. */
    fun answerTo(question: Question, asking: () -> Answer): Answer =
        answerByQuestion.getOrPut(question, asking)
}

/** One question about conditions over one record of the base shape [base]: can every one of [conditions] hold for it? */
data class ConditionQuestion(val base: String, val conditions: List<Condition>)

/**
 * Every question the validator and the diagrams ask about conditions over one record of one spec, answered by the
 * engine. A question asked twice is answered once and the answer kept.
 *
 * The answer is one of three, and only [ConditionAnswer.Proven] lets a check pass: shown wrong and not proven both
 * refuse, so an uncertain answer is never accepted.
 */
class ConditionProver(
    private val model: Model,
    /** The engine that answers the questions about conditions, a rule's body, and a rule taking its own record in. */
    private val engine: ConditionEngine = ConditionEngines.forModel(model),
    /** How a question about a rule's body is answered the first time. */
    private val askingOfBody: (velle.RuleDecl) -> ConditionAnswer = { rule -> engine.staysInItsCondition(rule) },
    /** How the question whether a rule's body takes its own record into another rule's condition is answered the first time. */
    private val askingOfOwnRecordTakingIn: (velle.RuleDecl, velle.RuleDecl, velle.RuleDecl?) -> TakingIn =
        { rule, entered, chosenWith -> engine.canTakeItsOwnRecordInto(rule, entered, chosenWith) },
    /** How a question is answered the first time; a test may stand in for the engine to force an answer. */
    private val asking: (ConditionQuestion) -> ConditionAnswer = { question -> engine.canAllHold(question) },
) {

    private val conditionAnswers = KeptAnswers<ConditionQuestion, ConditionAnswer>()
    private val bodyAnswers = KeptAnswers<RuleBodyQuestion, ConditionAnswer>()
    private val ownRecordTakingInAnswers = KeptAnswers<OwnRecordTakingInQuestion, TakingIn>()

    /** Every question asked so far, in the order first asked. */
    val asked: List<ConditionQuestion> get() = conditionAnswers.questions

    /**
     * The message of every fault in Velle the questions found: an example the prover gave, through no unknown, that the
     * evaluator disagrees with. Each is a diagnostic of its own, so the spec does not compile, and the check that asked
     * adds nothing of its own, since the fault is Velle's and not the author's.
     */
    val faults: Set<String> get() = (conditionAnswers.answers + bodyAnswers.answers).mapNotNull { answer -> faultMessage(answer) }.toCollection(linkedSetOf())

    /** What the engine says of the write that [question] names against the gate of its refinement, asked once and kept by the engine. */
    fun gateVerdict(question: GateQuestion): GateVerdict = engine.gateVerdict(question)

    /** What the engine says of a rule beside a constraint, asked once and kept by the engine. */
    fun constraintVerdict(question: RuleAgainstConstraint): ConstraintVerdict = engine.constraintVerdict(question)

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
     * the record after the body?": proven means it cannot, and a confirmed example is a record the rule would fire
     * for again. Asked of the engine the first time and kept.
     */
    fun leavesItsCondition(rule: velle.RuleDecl): ConditionAnswer =
        bodyAnswers.answerTo(RuleBodyQuestion(rule.name)) { askingOfBody(rule) }

    /**
     * Can firing [rule] take its own record into the condition of [entered], when the record was outside it before
     * the body and, with [chosenWith] given, in the condition of [chosenWith] at the commit? Asked of the engine the
     * first time and kept.
     */
    fun canTakeItsOwnRecordInto(rule: velle.RuleDecl, entered: velle.RuleDecl, chosenWith: velle.RuleDecl?): TakingIn =
        ownRecordTakingInAnswers.answerTo(OwnRecordTakingInQuestion(rule.name, entered.name, chosenWith?.name)) {
            askingOfOwnRecordTakingIn(rule, entered, chosenWith)
        }

    /** The answer to [question], asked of the engine the first time and kept. */
    fun answer(question: ConditionQuestion): ConditionAnswer =
        conditionAnswers.answerTo(question) { asking(question) }

    private fun faultMessage(answer: ConditionAnswer): String? =
        ((answer as? ConditionAnswer.NotProven)?.reason as? NotProvenReason.FaultInVelle)?.message

    companion object {
        /** The condition that holds exactly when [condition] does not. */
        fun negated(condition: Condition): Condition = when (condition) {
            is Condition.Membership -> Condition.Membership(RefNot(condition.condition))
            is Condition.Predicate -> Condition.Predicate(NotExpr(condition.expression), condition.scope)
        }
    }
}
