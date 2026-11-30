package velle.translation

import org.sosy_lab.java_smt.api.BooleanFormula
import org.sosy_lab.java_smt.api.Formula
import velle.Expr
import velle.Model
import velle.Printer
import velle.RefExpr
import velle.solver.RunningSolver
import velle.solver.Satisfiability

/** One condition of a question about a record: a rule's or a refinement's condition, or a predicate read on the record. */
sealed interface Condition {
    val printed: String

    /** The record meets [condition], as a rule's `when` or a refinement's `=` reads it. */
    data class Membership(val condition: RefExpr) : Condition {
        override val printed: String get() = Printer.refExpr(condition)
    }

    /** [expression] holds when read on the record in [scope]. */
    data class Predicate(val expression: Expr, val scope: String) : Condition {
        override val printed: String get() = Printer.expr(expression)
    }
}

/** The answer to whether some conditions can all hold for one record. */
sealed interface ConditionAnswer {
    /** The solver answered "never": no record meets them all. */
    data object Proven : ConditionAnswer

    /**
     * A record meets them all, and the evaluator confirms it: every value in [example] is a real field value. For the
     * question whether a rule changes something when fired again, [repeat] is what the runtime saw the second firing change.
     */
    data class ShownWrong(val example: Example, val repeat: RepeatChange? = null) : ConditionAnswer

    /** Neither could be shown, for [reason]. */
    data class NotProven(val reason: NotProvenReason) : ConditionAnswer
}

sealed interface NotProvenReason {
    /** The solver reached its step limit. */
    data object SolverCouldNotTell : NotProvenReason

    /** The solver's example runs through forms the solver cannot decide, and the evaluator does not confirm it. */
    data class ThroughUnknowns(val unknowns: Set<UnknownMet>) : NotProvenReason

    /** The solver's example has a value no field can hold, such as a decimal with no end, or a value of an extension type. */
    data class ExampleNotBuilt(val why: String) : NotProvenReason

    /**
     * The solver's example runs through no unknown, and the evaluator disagrees with it: a fault in Velle, not in the
     * spec. Velle cannot trust its own verdict, so the spec does not compile, with [message].
     */
    data class FaultInVelle(val message: String) : NotProvenReason

    /** The question is not one the compiler asks of this rule, for the reason [why], a clause that follows "because". */
    data class NotAsked(val why: String) : NotProvenReason
}

/** [answer], and the solver steps the question took. */
data class AnsweredQuestion(val answer: ConditionAnswer, val steps: Long)

/**
 * Questions about conditions over one record, asked of [solver] through the translation of expressions. Nothing in
 * the validator asks them yet.
 */
class ConditionQuestions(private val model: Model, private val solver: RunningSolver) {

    /** Can every one of [conditions] hold for one record of the base shape [base]? */
    fun canAllHold(base: String, conditions: List<Condition>): AnsweredQuestion {
        val translation = ExpressionTranslation(model, solver.formulas)
        val subject = translation.subject(base)
        val formulas = conditions.map { condition -> formulaOf(condition, translation, subject) }
        val wanted = ExampleValues.wanted(translation, subject)
        val asked = solver.ask(formulas + translation.facts, wanted)
        val answer = when (val satisfiability = asked.satisfiability) {
            Satisfiability.NeverHolds -> ConditionAnswer.Proven
            Satisfiability.CouldNotTell -> ConditionAnswer.NotProven(NotProvenReason.SolverCouldNotTell)
            is Satisfiability.CanHold -> answerFromExample(base, conditions, translation, satisfiability.exampleValues)
        }
        return AnsweredQuestion(answer, asked.steps)
    }

    private fun formulaOf(condition: Condition, translation: ExpressionTranslation, subject: RecordTerm): BooleanFormula = when (condition) {
        is Condition.Membership -> translation.membership(subject, condition.condition)
        is Condition.Predicate -> translation.predicate(condition.expression, Place(condition.scope, subject))
    }

    private fun answerFromExample(base: String, conditions: List<Condition>, translation: ExpressionTranslation, values: Map<String, Any>): ConditionAnswer {
        val example = when (val built = ExampleValues.example(model, base, translation, values)) {
            is BuiltExample.Built -> built.example
            is BuiltExample.NotBuilt ->
                return ConditionAnswer.NotProven(unknownsOr(translation) ?: NotProvenReason.ExampleNotBuilt(built.why))
        }
        return verdictOnReplay(Replay.of(model, example, conditions), translation.unknownsMet, base, example)
    }

    private fun unknownsOr(translation: ExpressionTranslation): NotProvenReason? =
        translation.unknownsMet.takeIf { unknowns -> unknowns.isNotEmpty() }?.let { unknowns -> NotProvenReason.ThroughUnknowns(unknowns.toSet()) }
}

/**
 * What a replayed example makes the answer: shown wrong when the evaluator confirms it; not proven when it does not and
 * the formulas ran through [unknowns]; and a fault in Velle when it does not and they ran through none, since then the
 * translation and the evaluator disagree on forms both claim to read the same way.
 */
internal fun verdictOnReplay(replayed: Replayed, unknowns: Set<UnknownMet>, base: String, example: Example): ConditionAnswer = when (replayed) {
    Replayed.Confirmed -> ConditionAnswer.ShownWrong(example)
    is Replayed.Disagreed ->
        if (unknowns.isNotEmpty()) ConditionAnswer.NotProven(NotProvenReason.ThroughUnknowns(unknowns.toSet()))
        else ConditionAnswer.NotProven(NotProvenReason.FaultInVelle(FaultInVelleMessage.of(base, replayed.condition, example)))
}

/**
 * The message of a fault in Velle (D3 of `working-docs/questions/OQ257-proofs-by-a-solver.md`): the prover's example
 * runs through no unknown and the evaluator disagrees with it. It names the condition and asks for a report, and never
 * says the author's spec is wrong. Nothing prints it yet, since nothing in the validator asks a question.
 */
object FaultInVelleMessage {
    fun of(base: String, condition: Condition, example: Example): String =
        "Velle could not check this spec, because of a fault in Velle itself, not in the spec. " +
            "Velle's prover found ${example.describedInWords(base)}, and reported that it meets `${condition.printed}`; " +
            "Velle's own runtime says it does not. Until the fault is fixed Velle cannot trust its own answer, so the spec does not compile. " +
            "Please report this to the people who maintain Velle, with the spec."

    /** The fault for a rule's body: the prover found a record that still meets the rule's condition after the body runs, and the runtime says it does not. */
    fun ofBody(base: String, rule: velle.RuleDecl, example: Example): String =
        "Velle could not check this spec, because of a fault in Velle itself, not in the spec. " +
            "Velle's prover found ${example.describedInWords(base)}, and reported that it still meets the condition of rule '${rule.name}' after the rule's body runs; " +
            "Velle's own runtime says it does not. Until the fault is fixed Velle cannot trust its own answer, so the spec does not compile. " +
            "Please report this to the people who maintain Velle, with the spec."

    /** The fault for a rule fired twice: the prover found a record the second firing changes, and the runtime says it does not, [said]. */
    fun ofRepeat(base: String, rule: velle.RuleDecl, example: Example, said: String): String =
        "Velle could not check this spec, because of a fault in Velle itself, not in the spec. " +
            "Velle's prover found ${example.describedInWords(base)}, and reported that rule '${rule.name}' firing for it a second time changes something; " +
            "Velle's own runtime says $said. Until the fault is fixed Velle cannot trust its own answer, so the spec does not compile. " +
            "Please report this to the people who maintain Velle, with the spec."

    /** The fault for a prohibition: the prover found a firing that leaves a record the prohibition forbids, and the runtime says it does not. */
    fun ofProhibition(base: String, rule: velle.RuleDecl, never: velle.NeverDecl, example: Example): String =
        "Velle could not check this spec, because of a fault in Velle itself, not in the spec. " +
            "Velle's prover found ${example.describedInWords(base)}, and reported that rule '${rule.name}' firing for it leaves a record that " +
            "(${velle.Printer.prohibitionBody(never)}) forbids; " +
            "Velle's own runtime says it does not. Until the fault is fixed Velle cannot trust its own answer, so the spec does not compile. " +
            "Please report this to the people who maintain Velle, with the spec."
}

/** The formulas whose values make an example, by the names [ExampleValues] gives them. */
internal typealias WantedValues = Map<String, Formula>
