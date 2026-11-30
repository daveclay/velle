package velle.translation

import org.sosy_lab.java_smt.api.BooleanFormula
import velle.Model
import velle.RefName
import velle.RuleDecl
import velle.StoredProp
import velle.VType
import velle.solver.RunningSolver
import velle.solver.Satisfiability
import velle.updateTimestampsOf

/**
 * The two questions the guard checks ask of a rule's body, through the translation of a body.
 *
 * [staysInItsCondition] (checks.md V2, V4, V8, V16, A4): the rule's condition held for its record before the body, the
 * body committed, and the record was not deleted; can the condition still hold for the record afterwards? Proven
 * means firing takes the record out of its condition, so the rule fires for it again only once it has come back in.
 *
 * [changesWhenFiredAgain] (checks.md V2 alone): the body fired once for a record that met the condition, and the
 * record still meets it; can firing the body again at the same moment fail, create or delete a record, or leave a
 * stored field other than one declared `tolerates duplication` different from what the first firing left? Proven
 * means firing twice in a row is firing once, apart from those fields. It is never read as "fires once".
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

    /**
     * The second question for each base shape, one at a time, as [staysInItsCondition] asks the first: proven when it
     * is proven for every base; otherwise the first answer that is not.
     */
    fun changesWhenFiredAgain(rule: RuleDecl): AnsweredQuestion {
        unasked(rule)?.let { why -> return AnsweredQuestion(ConditionAnswer.NotProven(NotProvenReason.NotAsked(why)), 0) }
        var steps = 0L
        for (base in model.basesOfExpr(rule.condition).sorted()) {
            val asked = askedAgainFor(rule, base)
            steps += asked.steps
            if (asked.answer != ConditionAnswer.Proven) return AnsweredQuestion(asked.answer, steps)
        }
        return AnsweredQuestion(ConditionAnswer.Proven, steps)
    }

    private fun askedAgainFor(rule: RuleDecl, base: String): AnsweredQuestion {
        val scope = conditionScopeOf(rule, base)
        val translation = BodyTranslation(model, solver.formulas)
        val first = translation.of(rule, base, scope)
        val second = translation.again(first)
        // a change the translation does not follow, such as what a `for each` does, may be a change
        if (second.unfollowed.isNotEmpty()) return AnsweredQuestion(ConditionAnswer.NotProven(NotProvenReason.ThroughUnknowns(second.unfollowed)), 0)
        val booleans = solver.formulas.booleanFormulaManager
        val changes = second.effects.flatMap { effect -> changesOf(effect, second) }
        val failsOrChanges = booleans.or(listOf(booleans.not(booleans.and(second.succeeded))) + changes)
        val firedAgain = listOf(
            first.before.membership(first.subject, rule.condition),
            booleans.not(first.subjectDeleted),
            first.after.membership(first.subject, rule.condition),
            failsOrChanges,
        ) + first.succeeded
        val facts = second.facts
        val wanted = ExampleValues.wanted(first.before, first.subject)
        val asked = solver.ask(firedAgain + facts, wanted)
        val answer = when (val satisfiability = asked.satisfiability) {
            Satisfiability.NeverHolds -> ConditionAnswer.Proven
            Satisfiability.CouldNotTell -> ConditionAnswer.NotProven(NotProvenReason.SolverCouldNotTell)
            is Satisfiability.CanHold -> answerFromRepeatExample(second, base, satisfiability.exampleValues)
        }
        return AnsweredQuestion(answer, asked.steps)
    }

    /**
     * What [effect] of the second firing changes, each as a formula that holds when it does: a created or deleted
     * record always; a write when the field it writes, or an `on update` timestamp of the record it writes, ends
     * different from what the first firing left. A field declared `tolerates duplication` may change.
     */
    private fun changesOf(effect: Effect, second: TranslatedBody): List<BooleanFormula> {
        val booleans = solver.formulas.booleanFormulaManager
        return when (effect) {
            is Effect.Created, is Effect.Deleted -> listOf(booleans.makeTrue())
            is Effect.Written -> {
                val written = if (toleratesDuplication(effect.shape, effect.field)) emptyList() else listOf(effect.field)
                val timestamps = model.updateTimestampsOf(effect.shape).map { timestamp -> timestamp.name }
                (written + timestamps).map { field -> fieldChanged(effect.target, effect.shape, field, second) }
            }
            // `unfollowed` holds these, and the question is not asked when it holds any
            is Effect.WrittenSomewhere, is Effect.CreatedSomewhere, Effect.DeletedSomewhere -> listOf(booleans.makeTrue())
        }
    }

    /** Whether [field] of [record] after the second firing differs from what it was after the first. */
    private fun fieldChanged(record: RecordTerm, shape: String, field: String, second: TranslatedBody): BooleanFormula {
        val booleans = solver.formulas.booleanFormulaManager
        val declared = model.membersOf(shape).getValue(field)
        val afterFirst = second.before.storedFieldRead(record, declared)
        val afterSecond = second.after.storedFieldRead(record, declared)
        val same = second.after.sameValueOrAbsent(afterSecond, afterFirst)
            ?: (second.after.freshValue(UnknownReason.COLLECTION, "whether $shape.$field is the same after firing again", Place(shape, record), VType.Bool) as BooleanTerm).value
        return booleans.not(same)
    }

    private fun toleratesDuplication(shape: String, field: String): Boolean =
        model.shapes[shape]?.members?.filterIsInstance<StoredProp>()?.any { stored -> stored.name == field && stored.tolerates == "duplication" } == true

    private fun answerFromRepeatExample(second: TranslatedBody, base: String, values: Map<String, Any>): ConditionAnswer {
        val first = second.previous ?: error("a second firing has a first")
        val unknowns = second.unknownsMet
        val example = when (val built = ExampleValues.example(model, base, first.before, values)) {
            is BuiltExample.Built -> built.example
            is BuiltExample.NotBuilt -> return ConditionAnswer.NotProven(
                if (unknowns.isNotEmpty()) NotProvenReason.ThroughUnknowns(unknowns) else NotProvenReason.ExampleNotBuilt(built.why))
        }
        return when (val replayed = Replay.ofRepeat(model, example, second.rule)) {
            is RepeatReplayed.Confirmed -> ConditionAnswer.ShownWrong(example, replayed.change)
            is RepeatReplayed.Disagreed ->
                if (unknowns.isNotEmpty()) ConditionAnswer.NotProven(NotProvenReason.ThroughUnknowns(unknowns))
                else ConditionAnswer.NotProven(NotProvenReason.FaultInVelle(FaultInVelleMessage.ofRepeat(base, second.rule, example, replayed.said)))
        }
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
