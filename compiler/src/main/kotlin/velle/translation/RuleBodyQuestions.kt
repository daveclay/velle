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
 * The check that rules keep a limit of one record (checks.md V38) asks [canTakeARecordInto] of each rule that can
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
     * The rule fired, some record was outside [condition] before the body, the body committed, and the record was not
     * deleted; can that record be in [condition] afterwards? The record is any record a member of [condition] can
     * be, the rule's own or another the body writes to, creates a record for, or deletes a record of. Asked for each
     * base shape the rule's records and the condition's records can have; proven when it is proven for every one.
     */
    fun canTakeARecordInto(rule: RuleDecl, condition: RefExpr): TakingIn {
        val ruleBases = model.basesOfExpr(rule.condition).sorted()
        val enteredBases = model.basesOfExpr(condition).sorted()
        if (ruleBases.isEmpty() || enteredBases.isEmpty()) return TakingIn.NOT_PROVEN
        for (ruleBase in ruleBases) for (enteredBase in enteredBases) {
            val taking = takingInFor(rule, ruleBase, condition, enteredBase)
            if (taking != TakingIn.PROVEN_IT_CANNOT) return taking
        }
        return TakingIn.PROVEN_IT_CANNOT
    }

    private fun takingInFor(rule: RuleDecl, ruleBase: String, condition: RefExpr, enteredBase: String): TakingIn {
        val body = BodyTranslation(model, solver.formulas, solver::neverHolds).of(rule, ruleBase, conditionScopeOf(rule, ruleBase))
        val booleans = solver.formulas.booleanFormulaManager
        val integers = solver.formulas.integerFormulaManager
        val taken = RecordTerm(booleans.makeTrue(), integers.makeVariable("taken"), enteredBase)
        body.before.records += taken
        val notDeleted = body.effects.filterIsInstance<Effect.Deleted>()
            .filter { deleted -> deleted.shape == enteredBase || enteredBase in model.basesOf(deleted.shape) }
            .map { deleted -> booleans.not(integers.equal(deleted.target.id, taken.id)) }
        val fired = if (rule.leaving) emptyList() else listOf(body.before.membership(body.subject, rule.condition))
        val takenIn = listOf(
            booleans.not(body.before.membership(taken, condition)),
            body.after.membership(taken, condition),
        )
        val asked = solver.ask(fired + takenIn + notDeleted + body.succeeded + body.facts, emptyMap())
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
