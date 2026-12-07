package velle.translation

import org.sosy_lab.java_smt.api.BooleanFormula
import velle.Model
import velle.NeverDecl
import velle.RefName
import velle.RuleDecl
import velle.solver.RunningSolver
import velle.solver.Satisfiability

/**
 * When a rule's firing runs, which decides what holds of the records before its body.
 *
 * Every prohibition is checked when a transaction closes, and a transaction that breaks one is rolled back
 * (`Prohibitions.checkAtClose`, `Envelope.run`), so every stored state between two transactions keeps every
 * prohibition. Inside a transaction a commit-triggered firing runs after other commits of the same transaction, which
 * no prohibition has been checked against yet, and after the other firings its commit pinned, which may have moved its
 * record out of its condition (`CommitProcessor.apply` fires them without reading the condition again).
 */
enum class FiringMoment {
    /**
     * A firing with nobody asking, on a schedule's tick or behind `after commit`: the first commit of a transaction
     * of its own, from a stored state, with the rule's condition read again under the transaction's locks
     * (`TickRunner.fireFor`, `Envelope.drainAfterQueue`). Every prohibition holds before it, and so does the rule's
     * condition for a rule that fires on entering it.
     */
    NO_CALLER,

    /**
     * Any firing, inside a commit's transaction too. Only the prohibitions the runtime checks at the act's own commit
     * (`Validator.doorNevers`) hold before it, and of those only the ones nothing can move between that commit and
     * the firing (`holdsWhenFiringInsideATransaction`); a refusal among them holds of the request that set the firing
     * off. The rule's condition is not taken to hold.
     */
    ANY,
}

/** The records of [shape] that point at a rule's record through the reference [reference] and meet [condition], a condition over a record of [shape]. */
data class RecordsPointingAtTheRule(val shape: String, val reference: String, val condition: velle.Expr)

/**
 * The question V10, V26, and V29 ask of a rule's body (checks.md), through the translation of a body: a prohibition
 * held before the body, the body committed; can a record the prohibition forbids exist afterwards? Proven means the
 * firing keeps the prohibition. It is asked once for a record that existed before, which did not meet the prohibition
 * then, and once for each record the body creates of a shape the prohibition is over.
 *
 * [assumed] are the prohibitions taken to hold of every record before the body, the asked one among them: the
 * compiler states each of them for every record the question names, so the solver may use one prohibition to prove
 * another. Which may be assumed depends on the [FiringMoment].
 */
class NeverQuestions(private val model: Model, private val solver: RunningSolver) {
    private val booleans = solver.formulas.booleanFormulaManager
    private val integers = solver.formulas.integerFormulaManager

    fun keepsTheProhibition(rule: RuleDecl, never: NeverDecl, moment: FiringMoment, assumed: List<NeverDecl>): AnsweredQuestion {
        if (model.summaryOfRefExpr(never.target).readsTime) return notAsked("the prohibition reads the clock, which moves between two firings")
        val bases = model.basesOfExpr(rule.condition).sorted()
        if (bases.isEmpty()) return notAsked("its condition names no shape the compiler knows")
        var steps = 0L
        for (base in bases) {
            val asked = askedFor(Asked(rule, never, moment, assumed, base))
            steps += asked.steps
            if (asked.answer != ConditionAnswer.Proven) return AnsweredQuestion(asked.answer, steps)
        }
        return AnsweredQuestion(ConditionAnswer.Proven, steps)
    }

    /**
     * Whether every firing of [rule] with nobody asking leaves the record it fired for in the state [never] forbids:
     * the rule's condition held, [assumed] held before the body, the body committed, and the solver finds no firing
     * after which the record is outside the prohibition. False when the solver finds one or cannot tell, and when
     * the rule's condition is not over one base shape.
     */
    fun everyFiringLeavesItsRecordForbidden(rule: RuleDecl, never: NeverDecl, assumed: List<NeverDecl>): Boolean {
        val base = model.baseOfExpr(rule.condition) ?: return false
        val body = bodyOf(Asked(rule, never, FiringMoment.NO_CALLER, assumed, base))
        val firing = body.succeeded + body.before.membership(body.subject, rule.condition)
        val leftOutside = booleans.not(body.after.membership(body.subject, never.target))
        val heldBefore = AssumedProhibitions(model, body.before, assumed).statedForEveryRecord()
        return solver.ask(firing + leftOutside + heldBefore + body.facts, emptyMap()).satisfiability == Satisfiability.NeverHolds
    }

    /**
     * Whether every firing of [rule] with nobody asking leaves every record that [pointing] names in the state [never]
     * forbids: a record of another shape that points at the rule's record and meets a condition before the body.
     * False when the solver finds such a record left outside the prohibition or cannot tell, when the rule's
     * condition is not over one base shape, and when the body does anything but assign to a named record, which
     * this question does not follow.
     */
    fun everyFiringLeavesTheRecordsPointingAtItForbidden(rule: RuleDecl, never: NeverDecl, assumed: List<NeverDecl>, pointing: RecordsPointingAtTheRule): Boolean {
        val base = model.baseOfExpr(rule.condition) ?: return false
        val body = bodyOf(Asked(rule, never, FiringMoment.NO_CALLER, assumed, base))
        if (body.effects.any { effect -> effect !is Effect.Written }) return false
        val pointingRecord = RecordTerm(booleans.makeTrue(), integers.makeVariable("pointing"), pointing.shape)
        body.before.records += pointingRecord
        val firing = body.succeeded + body.before.membership(body.subject, rule.condition)
        val pointedAt = body.before.translate(velle.PathExpr(pointing.reference), Place(pointing.shape, pointingRecord)) as? RecordTerm ?: return false
        val named = listOf(
            pointedAt.present,
            integers.equal(pointedAt.id, body.subject.id),
            body.before.predicate(pointing.condition, Place(pointing.shape, pointingRecord)),
        )
        val leftOutside = booleans.not(body.after.membership(pointingRecord, never.target))
        val heldBefore = AssumedProhibitions(model, body.before, assumed).statedForEveryRecord()
        return solver.ask(firing + named + leftOutside + heldBefore + body.facts, emptyMap()).satisfiability == Satisfiability.NeverHolds
    }

    private fun notAsked(why: String) = AnsweredQuestion(ConditionAnswer.NotProven(NotProvenReason.NotAsked(why)), 0)

    /** One question: [rule] firing for a record of [base], about [never]. */
    private data class Asked(val rule: RuleDecl, val never: NeverDecl, val moment: FiringMoment, val assumed: List<NeverDecl>, val base: String) {
        /** Whether the rule's condition held for its record before the body. */
        val conditionHeld: Boolean get() = moment == FiringMoment.NO_CALLER && !rule.leaving
    }

    /** Each way a forbidden record can be there after the body, asked one at a time; proven when none can. */
    private fun askedFor(asked: Asked): AnsweredQuestion {
        val forbiddenBases = model.basesOfExpr(asked.never.target).sorted()
        var steps = 0L
        for (forbiddenBase in forbiddenBases) {
            val existing = askedOfAnExistingRecord(asked, forbiddenBase)
            steps += existing.steps
            if (existing.answer != ConditionAnswer.Proven) return AnsweredQuestion(existing.answer, steps)
            val created = askedOfTheCreatedRecords(asked, forbiddenBase)
            steps += created.steps
            if (created.answer != ConditionAnswer.Proven) return AnsweredQuestion(created.answer, steps)
        }
        return AnsweredQuestion(ConditionAnswer.Proven, steps)
    }

    /** A record of [forbiddenBase] that was there before, did not meet the prohibition, is not deleted, and meets it after. */
    private fun askedOfAnExistingRecord(asked: Asked, forbiddenBase: String): AnsweredQuestion {
        val body = bodyOf(asked)
        val forbidden = RecordTerm(booleans.makeTrue(), integers.makeVariable("forbidden"), forbiddenBase)
        body.before.records += forbidden
        val notDeleted = body.effects.filterIsInstance<Effect.Deleted>()
            .filter { deleted -> model.basesOf(deleted.shape).contains(forbiddenBase) || deleted.shape == forbiddenBase }
            .map { deleted -> booleans.not(integers.equal(deleted.target.id, forbidden.id)) }
        val breaks = listOf(
            booleans.not(body.before.membership(forbidden, asked.never.target)),
            body.after.membership(forbidden, asked.never.target),
        ) + notDeleted
        return answered(asked, body, breaks, forbidden)
    }

    /** A record the body creates, of [forbiddenBase], that meets the prohibition after the body. */
    private fun askedOfTheCreatedRecords(asked: Asked, forbiddenBase: String): AnsweredQuestion {
        val probe = bodyOf(asked)
        if (probe.effects.any { effect -> effect is Effect.CreatedSomewhere && mayBeOf(effect.shape, forbiddenBase) }) {
            return AnsweredQuestion(ConditionAnswer.NotProven(NotProvenReason.ThroughUnknowns(probe.unfollowed)), 0)
        }
        val createdCount = probe.effects.count { effect -> effect is Effect.Created && mayBeOf(effect.record.shape, forbiddenBase) }
        var steps = 0L
        for (index in 0 until createdCount) {
            val body = bodyOf(asked)
            val created = body.effects.filterIsInstance<Effect.Created>().filter { effect -> mayBeOf(effect.record.shape, forbiddenBase) }[index]
            val asCreated = RecordTerm(created.record.term.present, created.record.term.id, created.record.shape)
            val answer = answered(asked, body, listOf(body.after.membership(asCreated, asked.never.target)), null)
            steps += answer.steps
            if (answer.answer != ConditionAnswer.Proven) return AnsweredQuestion(answer.answer, steps)
        }
        return AnsweredQuestion(ConditionAnswer.Proven, steps)
    }

    private fun mayBeOf(shape: String, forbiddenBase: String): Boolean =
        shape == forbiddenBase || forbiddenBase in model.basesOf(shape)

    private fun bodyOf(asked: Asked): TranslatedBody =
        BodyTranslation(model, solver.formulas, solver::neverHolds).of(asked.rule, asked.base, conditionScopeOf(asked.rule, asked.base))

    /** The scope `RuleFiring.conditionScopeName` reads the body in. */
    private fun conditionScopeOf(rule: RuleDecl, base: String): String {
        val condition = rule.condition
        return if (condition is RefName && (condition.name in model.shapes || condition.name in model.refinements)) condition.name else base
    }

    private fun answered(asked: Asked, body: TranslatedBody, breaks: List<BooleanFormula>, forbidden: RecordTerm?): AnsweredQuestion {
        val firing = body.succeeded + listOfNotNull(
            if (asked.conditionHeld) body.before.membership(body.subject, asked.rule.condition) else null,
        )
        // stated last, once every record the question names is known
        val heldBefore = AssumedProhibitions(model, body.before, asked.assumed).statedForEveryRecord()
        val facts = body.facts
        // the example's values are asked for after every formula is written, the facts included, since each reads fields
        val wanted = ExampleValues.wanted(body.before, body.subject) + listOfNotNull(forbidden?.let { record -> "forbidden" to record.id })
        val result = solver.ask(firing + breaks + heldBefore + facts, wanted)
        val answer = when (val satisfiability = result.satisfiability) {
            Satisfiability.NeverHolds -> ConditionAnswer.Proven
            Satisfiability.CouldNotTell -> ConditionAnswer.NotProven(NotProvenReason.SolverCouldNotTell)
            is Satisfiability.CanHold -> answerFromExample(asked, body, satisfiability.exampleValues).let { asGiven ->
                if (asGiven is ConditionAnswer.ShownWrong) asGiven else shownWrongByTheRecordsNamed(asked, body, firing + breaks) ?: asGiven
            }
        }
        return AnsweredQuestion(answer, result.steps)
    }

    /**
     * A second example, looked for when the first is not one the runtime confirms: one in which every `count`,
     * `exists`, emptiness test, `sum`, and selected record is what the records of the example make it
     * ([RecordsOfAnExample]). It is true of the example and not of every state, so it is used only to find a firing
     * to show the author, never to answer what was asked. Null when the solver finds none or the runtime does not
     * confirm it.
     */
    private fun shownWrongByTheRecordsNamed(asked: Asked, body: TranslatedBody, question: List<BooleanFormula>): ConditionAnswer.ShownWrong? {
        val onlyTheRecordsThere = RecordsOfAnExample(model, solver.formulas, body, asked.assumed).stated()
        val wanted = ExampleOfTheRecordsThere.wanted(body.before, body.subject)
        val values = (solver.ask(question + onlyTheRecordsThere, wanted).satisfiability as? Satisfiability.CanHold)?.exampleValues ?: return null
        val example = ExampleOfTheRecordsThere.example(model, asked.base, body.before, values) ?: return null
        if (replayOf(asked, example) != ProhibitionReplayed.Confirmed) return null
        // records are left out before the texts are made readable, so the letters shown are the first of the alphabet
        val (shown, _) = replayedForTheAuthor(asked, withOnlyTheRecordsNeeded(asked, example))
        return ConditionAnswer.ShownWrong(shown)
    }

    /**
     * [confirmed] with every record left out that the runtime confirms the example without: a record the search
     * named for a collection, which the firing breaks the prohibition without. A record another record refers to is
     * kept, so leaving one out may let the next go, and it is tried again until none goes.
     */
    private fun withOnlyTheRecordsNeeded(asked: Asked, confirmed: Example): Example {
        val withFewer = confirmed.fields.keys.reversed().fold(confirmed) { smallest, record ->
            smallest.without(record)?.takeIf { without -> replayOf(asked, without) == ProhibitionReplayed.Confirmed } ?: smallest
        }
        return if (withFewer == confirmed) confirmed else withOnlyTheRecordsNeeded(asked, withFewer)
    }

    private fun replayOf(asked: Asked, example: Example): ProhibitionReplayed =
        Replay.ofProhibition(model, example, NeverReplay(asked.rule, asked.never, asked.conditionHeld, asked.assumed))

    /** The example to show the author, with readable texts when the runtime confirms it so, and what the runtime made of it. */
    private fun replayedForTheAuthor(asked: Asked, example: Example): Pair<Example, ProhibitionReplayed> =
        example.replayedWithReadableTexts<ProhibitionReplayed>(ProhibitionReplayed.Confirmed) { replayedExample -> replayOf(asked, replayedExample) }

    private fun answerFromExample(asked: Asked, body: TranslatedBody, values: Map<String, Any>): ConditionAnswer {
        val unknowns = body.unknownsMet
        val example = when (val built = ExampleValues.example(model, asked.base, body.before, values)) {
            is BuiltExample.Built -> built.example
            is BuiltExample.NotBuilt -> return ConditionAnswer.NotProven(
                if (unknowns.isNotEmpty()) NotProvenReason.ThroughUnknowns(unknowns) else NotProvenReason.ExampleNotBuilt(built.why))
        }
        val (shown, replay) = replayedForTheAuthor(asked, example)
        return when (replay) {
            ProhibitionReplayed.Confirmed -> ConditionAnswer.ShownWrong(shown)
            is ProhibitionReplayed.NotAStateTheRuntimeReaches ->
                ConditionAnswer.NotProven(if (unknowns.isNotEmpty()) NotProvenReason.ThroughUnknowns(unknowns) else NotProvenReason.ExampleNotBuilt(replay.why))
            is ProhibitionReplayed.Disagreed ->
                if (unknowns.isNotEmpty()) ConditionAnswer.NotProven(NotProvenReason.ThroughUnknowns(unknowns))
                else ConditionAnswer.NotProven(NotProvenReason.FaultInVelle(FaultInVelleMessage.ofProhibition(asked.base, asked.rule, asked.never, example)))
        }
    }
}

/**
 * The prohibitions taken to hold before a body, stated for every record the translation [before] names of a shape
 * each is over: for a record `r` that is there, `r` does not meet the prohibition. Stating one makes the translation
 * read more records, which are stated in turn, up to [MOST_ROUNDS] rounds; a record left unstated is one the solver
 * knows less of, which can only make a proof fail, never make a wrong one. Each is stated too for the record named
 * for each collection that holds one or more (`ExpressionTranslation.recordsHeld`), which is there, and so kept by
 * every prohibition, exactly when its collection is not empty.
 */
internal class AssumedProhibitions(private val model: Model, private val before: ExpressionTranslation, private val assumed: List<NeverDecl>) {
    private val booleans = before.booleans

    fun statedForEveryRecord(): List<BooleanFormula> = before.namingNoRecordHeld { statedOfTheRecordsNamed() }

    /** Each stated of each of [records], and of no record that stating them names. */
    fun statedOfOnly(records: List<RecordTerm>): List<BooleanFormula> =
        before.namingNoRecordHeld { records.flatMap { record -> statedFor(record) } }

    private fun statedOfTheRecordsNamed(): List<BooleanFormula> {
        val stated = mutableListOf<BooleanFormula>()
        var done = 0
        repeat(MOST_ROUNDS) {
            val records = before.records.drop(done).distinctBy { record -> record.id to record.shape }
            done = before.records.size
            for (record in records) stated += statedFor(record)
        }
        // a collection that holds a record holds one the prohibitions hold of; what is read from that one is not stated in turn
        for (record in before.recordsHeld.toList()) stated += statedFor(record)
        return stated
    }

    private fun statedFor(record: RecordTerm): List<BooleanFormula> {
        val shape = before.shapeOf(record) ?: return emptyList()
        return assumed.filter { never -> shape in model.basesOfExpr(never.target) }
            .map { never -> booleans.implication(record.present, booleans.not(before.membership(record, never.target))) }
    }

    private companion object {
        const val MOST_ROUNDS = 3
    }
}
