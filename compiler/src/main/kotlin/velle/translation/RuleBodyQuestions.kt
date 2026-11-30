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

    /**
     * The question for each base shape the condition's records can have, one at a time: a condition over a shape
     * several shapes take with `is`, or over a union, holds records of several bases, and a record has one. Proven when
     * it is proven for every base; otherwise the first answer that is not.
     */
    fun staysInItsCondition(rule: RuleDecl): AnsweredQuestion {
        unasked(rule)?.let { why -> return AnsweredQuestion(ConditionAnswer.NotProven(NotProvenReason.NotAsked(why)), 0) }
        val bases = model.basesOfExpr(rule.condition).sorted()
        var steps = 0L
        for (base in bases) {
            val asked = askedFor(rule, base)
            steps += asked.steps
            if (asked.answer != ConditionAnswer.Proven) return AnsweredQuestion(asked.answer, steps)
        }
        return AnsweredQuestion(ConditionAnswer.Proven, steps)
    }

    private fun askedFor(rule: RuleDecl, base: String): AnsweredQuestion {
        val scope = conditionScopeOf(rule, base)
        val body = BodyTranslation(model, solver.formulas).of(rule, base, scope)
        val booleans = solver.formulas.booleanFormulaManager
        val stillHolds = listOf(
            body.before.membership(body.subject, rule.condition),
            body.after.membership(body.subject, rule.condition),
            booleans.not(body.subjectDeleted),
        ) + body.succeeded
        val facts = body.facts
        // the example's values are asked for after every formula is written, the facts included, since each reads fields
        val wanted = ExampleValues.wanted(body.before, body.subject)
        val asked = solver.ask(stillHolds + facts, wanted)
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
        model.basesOfExpr(rule.condition).isEmpty() -> "its condition names no shape the compiler knows"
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
