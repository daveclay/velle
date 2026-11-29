package velle.translation

import velle.Model
import velle.RefName
import velle.RuleDecl
import velle.solver.RunningSolver
import velle.solver.Satisfiability

/**
 * The one question the guard checks ask of a rule's body (checks.md V2, V4, V8, V16, A4), through the translation of a
 * body: the rule's condition held for its record before the body, the body committed, and the record was not deleted;
 * can the condition still hold for the record afterwards? Proven means firing takes the record out of its condition,
 * so the rule fires for it again only once it has come back in.
 */
class RuleBodyQuestions(private val model: Model, private val solver: RunningSolver) {

    fun staysInItsCondition(rule: RuleDecl): AnsweredQuestion {
        unasked(rule)?.let { why -> return AnsweredQuestion(ConditionAnswer.NotProven(NotProvenReason.NotAsked(why)), 0) }
        val base = model.baseOfExpr(rule.condition)!!
        val scope = conditionScopeOf(rule, base)
        val body = BodyTranslation(model, solver.formulas).of(rule, base, scope)
        val booleans = solver.formulas.booleanFormulaManager
        val stillHolds = listOf(
            body.before.membership(body.subject, rule.condition),
            body.after.membership(body.subject, rule.condition),
            booleans.not(body.subjectDeleted),
        ) + body.succeeded
        val wanted = ExampleValues.wanted(body.before, body.subject)
        val asked = solver.ask(stillHolds + body.facts, wanted)
        val answer = when (val satisfiability = asked.satisfiability) {
            Satisfiability.NeverHolds -> ConditionAnswer.Proven
            Satisfiability.CouldNotTell -> ConditionAnswer.NotProven(NotProvenReason.SolverCouldNotTell)
            is Satisfiability.CanHold -> answerFromExample(body, base, satisfiability.exampleValues)
        }
        return AnsweredQuestion(answer, asked.steps)
    }

    /** Why the question is not asked of [rule]; null when it is. */
    private fun unasked(rule: RuleDecl): String? = when {
        rule.leaving -> "it fires when a record leaves its condition, and the compiler proves only that a firing takes a record out of a condition"
        model.baseOfExpr(rule.condition) == null -> "its condition is over records of more than one shape"
        else -> null
    }

    /** The scope `RuleFiring.conditionScopeName` reads the body in. */
    private fun conditionScopeOf(rule: RuleDecl, base: String): String {
        val condition = rule.condition
        return if (condition is RefName && (condition.name in model.shapes || condition.name in model.refinements)) condition.name else base
    }

    private fun answerFromExample(body: TranslatedBody, base: String, values: Map<String, Any>): ConditionAnswer {
        val unknowns = body.unknownsMet
        val example = when (val built = ExampleValues.example(model, base, body.before, values)) {
            is BuiltExample.Built -> built.example
            is BuiltExample.NotBuilt -> return ConditionAnswer.NotProven(
                if (unknowns.isNotEmpty()) NotProvenReason.ThroughUnknowns(unknowns) else NotProvenReason.ExampleNotBuilt(built.why))
        }
        return when (val replayed = Replay.ofBody(model, example, body.rule)) {
            Replayed.Confirmed -> ConditionAnswer.ShownWrong(example)
            is Replayed.Disagreed ->
                if (unknowns.isNotEmpty()) ConditionAnswer.NotProven(NotProvenReason.ThroughUnknowns(unknowns))
                else ConditionAnswer.NotProven(NotProvenReason.FaultInVelle(FaultInVelleMessage.ofBody(base, body.rule, example)))
        }
    }
}
