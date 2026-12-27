package velle.translation

import velle.Model
import velle.NotExpr
import velle.RefNot
import velle.proof.ConditionEngine
import velle.proof.ConditionEngines
import velle.proof.ConstraintVerdict
import velle.proof.GateQuestion
import velle.proof.GateVerdict
import velle.proof.RuleAgainstConstraint
import velle.solver.Solver

/** One question about a rule's body alone: the name of the rule. */
private data class RuleBodyQuestion(val rule: String)

/** One question about a constraint and a rule's body: the rule, the constraint's place in the spec, and when the rule fires. */
private data class ConstraintQuestion(val rule: String, val never: Int, val moment: FiringMoment)

/** One question whether every firing of a rule leaves its record in the state a constraint forbids: the rule's name and the constraint's place in the spec. */
private data class EveryFiringQuestion(val rule: String, val never: Int, val pointing: RecordsPointingAtTheRule? = null)

/**
 * One question whether a rule's body takes its own record into another rule's condition: the name of the rule that
 * fires, the name of the rule whose condition is entered, and the name of the rule the record was also chosen for at
 * the commit, when there is one.
 */
private data class OwnRecordTakingInQuestion(val rule: String, val entered: String, val chosenWith: String?)

/** One question about the records a rule leaves in the state a constraint forbids: the rule's name and the constraint's place in the spec. */
private sealed interface PutRightQuestion {
    /** Does every such record enter the condition of the rule named [entered] at that commit, or with [entered] null, is none left? */
    data class EveryRecordLeftForbiddenEnters(val rule: String, val never: Int, val entered: String?) : PutRightQuestion

    /** Does the rule always take the record it fired for out of the forbidden state? */
    data class TakesItsRecordOut(val rule: String, val never: Int) : PutRightQuestion
}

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
 * solver through the translation of expressions. Each question is asked of a solver of its own ([Solver.forOneQuestion]),
 * so its answer, its example, and its steps depend on the question alone, never on which were asked before it. A
 * question asked twice is answered once and the answer kept.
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
    private val constraintAnswers = KeptAnswers<ConstraintQuestion, ConditionAnswer>()
    private val ownRecordTakingInAnswers = KeptAnswers<OwnRecordTakingInQuestion, TakingIn>()
    private val everyFiringAnswers = KeptAnswers<EveryFiringQuestion, Boolean>()
    private val transactionAnswers = KeptAnswers<TransactionAsked, TransactionAnswer>()
    private val putRightAnswers = KeptAnswers<PutRightQuestion, Boolean>()

    /** Every question asked so far, in the order first asked. */
    val asked: List<ConditionQuestion> get() = conditionAnswers.questions

    /**
     * The message of every fault in Velle the questions found: an example the solver gave, through no unknown, that the
     * evaluator disagrees with. Each is a diagnostic of its own, so the spec does not compile, and the check that asked
     * adds nothing of its own, since the fault is Velle's and not the author's.
     */
    val faults: Set<String> get() = (conditionAnswers.answers + bodyAnswers.answers + constraintAnswers.answers).mapNotNull { answer -> faultMessage(answer) }.toCollection(linkedSetOf())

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
     * the record after the body?" ([RuleBodyQuestions]): proven means it cannot, and a confirmed example is a record
     * the rule would fire for again. Asked of a solver of its own the first time and kept.
     */
    fun leavesItsCondition(rule: velle.RuleDecl): ConditionAnswer =
        bodyAnswers.answerTo(RuleBodyQuestion(rule.name)) { askingOfBody(rule) }

    /**
     * Does firing [rule] at [moment] keep [never]? Asked as "the constraints [assumed] held before the body; can a
     * record [never] forbids be there after it?" ([NeverQuestions]): proven means the firing keeps it, and a confirmed
     * example is a firing that breaks it. Asked of a solver of its own the first time and kept.
     */
    fun keepsTheConstraint(rule: velle.RuleDecl, never: velle.NeverDecl, moment: FiringMoment, assumed: List<velle.NeverDecl>): ConditionAnswer =
        constraintAnswers.answerTo(ConstraintQuestion(rule.name, model.nevers.indexOf(never), moment)) {
            Solver.forOneQuestion().use { solver -> NeverQuestions(model, solver).keepsTheConstraint(rule, never, moment, assumed).answer }
        }

    /**
     * Whether every firing of [rule] without a request leaves the record it fired for in the state [never] forbids
     * ([NeverQuestions.everyFiringLeavesItsRecordForbidden]). Asked of a solver of its own the first time and kept.
     */
    fun everyFiringLeavesItsRecordForbidden(rule: velle.RuleDecl, never: velle.NeverDecl, assumed: List<velle.NeverDecl>): Boolean =
        everyFiringAnswers.answerTo(EveryFiringQuestion(rule.name, model.nevers.indexOf(never))) {
            Solver.forOneQuestion().use { solver -> NeverQuestions(model, solver).everyFiringLeavesItsRecordForbidden(rule, never, assumed) }
        }

    /**
     * Whether every firing of [rule] without a request leaves every record [pointing] names in the state [never]
     * forbids ([NeverQuestions.everyFiringLeavesTheRecordsPointingAtItForbidden]). Asked of a solver of its own the
     * first time and kept.
     */
    fun everyFiringLeavesTheRecordsPointingAtItForbidden(rule: velle.RuleDecl, never: velle.NeverDecl, assumed: List<velle.NeverDecl>, pointing: RecordsPointingAtTheRule): Boolean =
        everyFiringAnswers.answerTo(EveryFiringQuestion(rule.name, model.nevers.indexOf(never), pointing)) {
            Solver.forOneQuestion().use { solver -> NeverQuestions(model, solver).everyFiringLeavesTheRecordsPointingAtItForbidden(rule, never, assumed, pointing) }
        }

    /**
     * Can firing [rule] take its own record into the condition of [entered], when the record was outside it before
     * the body and, with [chosenWith] given, in the condition of [chosenWith] at the commit
     * ([RuleBodyQuestions.canTakeItsOwnRecordInto])? Asked of a solver of its own the first time and kept.
     */
    fun canTakeItsOwnRecordInto(rule: velle.RuleDecl, entered: velle.RuleDecl, chosenWith: velle.RuleDecl?): TakingIn =
        ownRecordTakingInAnswers.answerTo(OwnRecordTakingInQuestion(rule.name, entered.name, chosenWith?.name)) {
            askingOfOwnRecordTakingIn(rule, entered, chosenWith)
        }

    /**
     * Whether every record [rule] leaves in the state [never] forbids enters the condition of [entered] at that
     * commit, or with [entered] null, whether it leaves none ([PutRightQuestions]). Asked from any state a
     * transaction can be in, where only [heldBefore] hold. Kept after the first asking.
     */
    fun everyRecordLeftForbiddenEnters(rule: velle.RuleDecl, never: velle.NeverDecl, entered: velle.RuleDecl?, heldBefore: List<velle.NeverDecl>): Boolean =
        putRightAnswers.answerTo(PutRightQuestion.EveryRecordLeftForbiddenEnters(rule.name, model.nevers.indexOf(never), entered?.name)) {
            Solver.forOneQuestion().use { solver -> PutRightQuestions(model, solver, heldBefore).everyRecordLeftForbiddenEnters(rule, never, entered) }
        }

    /** Whether [rule], fired for a record from any state a transaction can be in, always takes it out of the state [never] forbids. Kept after the first asking. */
    fun takesItsRecordOut(rule: velle.RuleDecl, never: velle.NeverDecl, heldBefore: List<velle.NeverDecl>): Boolean =
        putRightAnswers.answerTo(PutRightQuestion.TakesItsRecordOut(rule.name, model.nevers.indexOf(never))) {
            Solver.forOneQuestion().use { solver -> PutRightQuestions(model, solver, heldBefore).takesItsRecordOut(rule, never) }
        }

    /**
     * Do the firings [asked] names, in one act's transaction, always leave a record the constraint forbids
     * ([TransactionQuestions])? Asked of a solver of its own the first time and kept.
     */
    fun firingsAgainstTheConstraint(asked: TransactionAsked): TransactionAnswer =
        transactionAnswers.answerTo(asked) {
            Solver.forOneQuestion().use { solver -> TransactionQuestions(model, solver).firingsAgainstTheConstraint(asked) }
        }

    /** The answer to [question], asked of a solver of its own the first time and kept. */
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

/** The engine that answers each question with Z3, through the translation of expressions, each question asked of a solver of its own. */
class Z3ConditionEngine(private val model: Model) : ConditionEngine {
    override fun canAllHold(question: ConditionQuestion): ConditionAnswer =
        Solver.forOneQuestion().use { solver -> ConditionQuestions(model, solver).canAllHold(question.base, question.conditions).answer }

    override fun staysInItsCondition(rule: velle.RuleDecl): ConditionAnswer =
        Solver.forOneQuestion().use { solver -> RuleBodyQuestions(model, solver).staysInItsCondition(rule).answer }

    override fun canTakeItsOwnRecordInto(rule: velle.RuleDecl, entered: velle.RuleDecl, chosenWith: velle.RuleDecl?): TakingIn =
        Solver.forOneQuestion().use { solver -> RuleBodyQuestions(model, solver).canTakeItsOwnRecordInto(rule, entered.condition, chosenWith?.condition) }
}
