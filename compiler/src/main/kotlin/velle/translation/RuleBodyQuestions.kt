package velle.translation

import velle.Model
import velle.RefExpr
import velle.RefName
import velle.RuleDecl
import velle.solver.RunningSolver
import velle.solver.Satisfiability

/** What the solver says of whether a rule's body can take a record into a condition the record was outside of. */
enum class TakingIn {
    /** No record the body leaves in the condition was outside it before the body. */
    PROVEN_IT_CANNOT,

    /** The solver has a record the body takes in, which may rest on a value the translation does not work out. */
    NOT_PROVEN,

    /** The solver reached its step limit. */
    COULD_NOT_TELL,
}

/**
 * The questions asked of a rule's body through the translation of a body.
 *
 * The guard checks (checks.md V2, V4, V8, V16, A4) ask [staysInItsCondition]: the rule's condition held for its record
 * before the body, the body committed, and the record was not deleted; can the condition still hold for the record
 * afterwards? Proven means firing takes the record out of its condition, so the rule fires for it again only once it
 * has come back in.
 *
 * The check that rules keep a limit of one record (checks.md V38) asks [canTakeItsOwnRecordInto] of each rule that can
 * run between a creating rule being chosen and running.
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

    /**
     * The rule fired for its record, the record was also in [chosenWith] when [chosenWith] is given, the record was
     * outside [condition] before the body, the body committed, and the record was not deleted; can that same record be
     * in [condition] afterwards? Asked for each base shape the rule's records can have that [condition]'s records can
     * have too; proven when it is proven for every one, and when the two share no base.
     */
    fun canTakeItsOwnRecordInto(rule: RuleDecl, condition: RefExpr, chosenWith: RefExpr?): TakingIn {
        if (rule.leaving) return TakingIn.NOT_PROVEN
        val enteredBases = model.basesOfExpr(condition)
        val sharedBases = model.basesOfExpr(rule.condition).filter { base -> base in enteredBases }.sorted()
        for (base in sharedBases) {
            val taking = ownRecordTakenInFor(rule, base, condition, chosenWith)
            if (taking != TakingIn.PROVEN_IT_CANNOT) return taking
        }
        return TakingIn.PROVEN_IT_CANNOT
    }

    private fun ownRecordTakenInFor(rule: RuleDecl, base: String, condition: RefExpr, chosenWith: RefExpr?): TakingIn {
        val body = BodyTranslation(model, solver.formulas, solver::neverHolds).of(rule, base, conditionScopeOf(rule, base))
        val booleans = solver.formulas.booleanFormulaManager
        val alsoChosenWith = chosenWith?.let { other -> listOf(body.before.membership(body.subject, other)) } ?: emptyList()
        val takenIn = listOf(
            body.before.membership(body.subject, rule.condition),
            booleans.not(body.before.membership(body.subject, condition)),
            body.after.membership(body.subject, condition),
            booleans.not(body.subjectDeleted),
        )
        val asked = solver.ask(takenIn + alsoChosenWith + body.succeeded + body.facts, emptyMap())
        return when (asked.satisfiability) {
            Satisfiability.NeverHolds -> TakingIn.PROVEN_IT_CANNOT
            Satisfiability.CouldNotTell -> TakingIn.COULD_NOT_TELL
            is Satisfiability.CanHold -> TakingIn.NOT_PROVEN
        }
    }

    private fun askedFor(rule: RuleDecl, base: String): AnsweredQuestion {
        val scope = conditionScopeOf(rule, base)
        val body = BodyTranslation(model, solver.formulas, solver::neverHolds).of(rule, base, scope)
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
        val (shown, replayed) = example.replayedWithReadableTexts<Replayed>(Replayed.Confirmed) { replayedExample -> Replay.ofBody(model, replayedExample, body.rule) }
        return when (replayed) {
            Replayed.Confirmed -> ConditionAnswer.ShownWrong(shown)
            is Replayed.Disagreed ->
                if (unknowns.isNotEmpty()) ConditionAnswer.NotProven(NotProvenReason.ThroughUnknowns(unknowns))
                else ConditionAnswer.NotProven(NotProvenReason.FaultInVelle(FaultInVelleMessage.ofBody(base, body.rule, shown)))
        }
    }
}
