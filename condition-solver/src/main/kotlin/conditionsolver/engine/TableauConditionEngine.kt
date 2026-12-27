package conditionsolver.engine

import conditionsolver.conditions.ConditionPrinter
import conditionsolver.conditions.Conditions
import conditionsolver.tableau.AssumedConstraints
import conditionsolver.tableau.BodyQuestions
import conditionsolver.tableau.GateAnswer
import conditionsolver.tableau.GateFinding
import conditionsolver.tableau.Refusals
import conditionsolver.tableau.WitnessBounds
import conditionsolver.tableau.WitnessResult
import conditionsolver.tableau.GuardAnswer
import conditionsolver.tableau.Moment
import conditionsolver.tableau.Tableau
import conditionsolver.tableau.TakingInAnswer
import conditionsolver.tableau.Verdict
import velle.Model
import velle.RuleDecl
import velle.proof.ConditionEngine
import velle.proof.ConditionEngineProvider
import velle.proof.GateQuestion
import velle.proof.GateVerdict
import velle.proof.WitnessSearchLength
import velle.translation.Condition
import velle.translation.ConditionAnswer
import velle.translation.ConditionQuestion
import velle.translation.NotProvenReason
import velle.translation.Replay
import velle.translation.Replayed
import velle.translation.TakingIn

/** Gives the validator the tableau as its engine, found on the classpath through `META-INF/services`. */
class TableauConditionEngineProvider : ConditionEngineProvider {
    override fun engineFor(model: Model, searchLength: WitnessSearchLength): ConditionEngine = TableauConditionEngine(model, searchLength)
}

/**
 * Answers the validator's questions about conditions with the tableau, in place of Z3.
 *
 * Each question is the one Z3 answers: the tableau assumes no constraint ([Moment.Anytime] and
 * [AssumedConstraints.None]), and runs no witness search. An example the tableau gives is shown to the author only
 * when the runtime confirms it ([Replay]), as an example of Z3's is.
 */
class TableauConditionEngine(
    private val model: Model,
    /** How long the gate question searches for a sequence of requests from empty books that reaches a failure. */
    private val searchLength: WitnessSearchLength = WitnessSearchLength.SHORT,
) : ConditionEngine {
    private val conditions by lazy { Conditions(model, readHeld = true) }
    private val tableau by lazy { Tableau(conditions, moment = Moment.Anytime) }
    private val bodyQuestions by lazy { BodyQuestions(conditions, witness = null) }
    private val examples = ExampleForVelle(model)

    override fun canAllHold(question: ConditionQuestion): ConditionAnswer = answeredSafely {
        val parts = question.conditions.map { condition -> conditions.expanded(resolved(condition, question.base)) }
        answerOf(tableau.canAllHold(question.base, parts), question.conditions, wordsOf(parts))
    }

    override fun staysInItsCondition(rule: RuleDecl): ConditionAnswer {
        if (rule.leaving) return ConditionAnswer.NotProven(NotProvenReason.NotAsked(LEAVING))
        if (model.basesOfExpr(rule.condition).isEmpty()) return ConditionAnswer.NotProven(NotProvenReason.NotAsked(NO_SHAPE))
        return answeredSafely { answerOf(bodyQuestions.guardOf(rule.name, AssumedConstraints.None), rule, wordsRead(rule)) }
    }

    override fun canTakeItsOwnRecordInto(rule: RuleDecl, entered: RuleDecl, chosenWith: RuleDecl?): TakingIn {
        if (rule.leaving) return TakingIn.NOT_PROVEN
        val answer = runCatching { bodyQuestions.takesOwnRecordInto(rule.name, entered.condition, chosenWith?.condition, AssumedConstraints.None) }
            .getOrElse { return TakingIn.COULD_NOT_TELL }
        return when (answer) {
            TakingInAnswer.ProvenCannot -> TakingIn.PROVEN_IT_CANNOT
            is TakingInAnswer.CanTakeIn -> TakingIn.NOT_PROVEN
            is TakingInAnswer.CouldNotTell -> TakingIn.COULD_NOT_TELL
        }
    }

    /**
     * The gate question asks the refusal analysis, which judges a gate only in the books that the rules can produce. A write
     * the analysis did not ask about, such as a write to a refinement that is a union of shapes, is left to the check's own
     * question.
     */
    override fun gateVerdict(question: GateQuestion): GateVerdict {
        val finding = gateFindings.firstOrNull { finding -> finding.rule == question.rule && finding.refinement == question.refinement && finding.target == question.target }
            ?: return GateVerdict.NotAsked
        return when (finding.answer) {
            GateAnswer.SAFE -> GateVerdict.NeverMeetsAMember
            GateAnswer.ERROR -> reachedOrNot(finding)
            GateAnswer.COULD_NOT_TELL -> notReached(finding)
        }
    }

    private val gateFindings: List<GateFinding> by lazy {
        runCatching { Refusals(conditions, witness = searchBounds).gateAnswers() }.getOrElse { emptyList() }
    }

    private val searchBounds = WitnessBounds(maxSteps = searchLength.steps, maxStates = searchLength.states, millis = Long.MAX_VALUE)

    /** Reached when the runtime runs every step of the sequence the search found as the search said; otherwise not reached. */
    private fun reachedOrNot(finding: GateFinding): GateVerdict {
        val found = finding.search as? WitnessResult.Found ?: return notReached(finding)
        val confirmation = RuntimeWitness(model).confirm(found, ExpectedRefusal.ByGate(finding.refinement))
        if (confirmation != RuntimeConfirmation.Confirmed) return notReached(finding)
        return GateVerdict.Reached(WitnessInWords(found).steps())
    }

    /** Not reached, with the books the tableau found trimmed to the fields that the rule's condition and the refinement read. */
    private fun notReached(finding: GateFinding): GateVerdict {
        val state = finding.state?.let { books -> runCatching { examples.shown(examples.of(books), gateWordsRead(finding), books.showClock) }.getOrNull() }
        return GateVerdict.NotReached(state, searchLength)
    }

    private fun gateWordsRead(finding: GateFinding): Set<String> {
        val ruleCondition = model.rules[finding.rule]?.condition
        val refinement = conditions.refinement(finding.refinement)?.condition
        return wordsOf(listOfNotNull(ruleCondition?.let { condition -> conditions.resolve(condition) }, refinement).map { part -> conditions.expanded(part) })
    }

    /** [condition] in the tableau's terms, read on a record of [base]. */
    private fun resolved(condition: Condition, base: String): conditionsolver.conditions.Condition = when (condition) {
        is Condition.Membership -> conditions.resolve(condition.condition)
        is Condition.Predicate -> conditions.writtenCondition(condition.expression, if (condition.scope in model.shapes) condition.scope else base)
    }

    /** Every word of [rule] as written, and of its condition with each refinement's definition in place: the names of the fields the condition and the body read. */
    private fun wordsRead(rule: RuleDecl): Set<String> =
        wordsOf(listOf(conditions.expanded(conditions.resolve(rule.condition)))) + WORD.findAll(velle.Printer.print(rule)).map { match -> match.value }

    /** Every word in the printed form of [parts], which holds the name of every field the parts read. */
    private fun wordsOf(parts: List<conditionsolver.conditions.Condition>): Set<String> =
        parts.flatMap { part -> WORD.findAll(ConditionPrinter.print(part)).map { match -> match.value }.toList() }.toSet()

    private fun answerOf(verdict: Verdict, asked: List<Condition>, read: Set<String>): ConditionAnswer = when (verdict) {
        is Verdict.Contradictory -> ConditionAnswer.Proven
        is Verdict.Possible -> verdict.sketch.example?.let { example -> confirmed(example, read) { converted -> Replay.of(model, converted, asked) } }
            ?: couldNotTell("it could not build a record to show otherwise")
        is Verdict.NoClashFound -> couldNotTell(notReasonedAbout(verdict.blockers.map { blocker -> ConditionPrinter.print(blocker.condition) }.ifEmpty { verdict.opaque }))
        is Verdict.CouldNotTell -> couldNotTell(TOO_MUCH_WORK)
    }

    private fun answerOf(answer: GuardAnswer, rule: RuleDecl, read: Set<String>): ConditionAnswer = when (answer) {
        GuardAnswer.Guarded -> ConditionAnswer.Proven
        is GuardAnswer.NotGuarded -> confirmed(answer.example, read) { converted -> Replay.ofBody(model, converted, rule) }
        is GuardAnswer.CouldNotTell ->
            if (answer.notReasonedAbout.isNotEmpty()) couldNotTell(notReasonedAbout(answer.notReasonedAbout))
            else couldNotTell("the condition solver cannot follow the rule: ${answer.reason}")
    }

    /** Shown wrong when the runtime confirms [example] by [replay]; otherwise not proven, with the reason. */
    private fun confirmed(example: conditionsolver.tableau.Example, read: Set<String>, replay: (velle.translation.Example) -> Replayed): ConditionAnswer {
        val converted = try {
            examples.of(example)
        } catch (notConverted: ExampleNotConverted) {
            return ConditionAnswer.NotProven(NotProvenReason.ExampleNotBuilt(notConverted.why))
        }
        return when (val replayed = runCatching { replay(converted) }.getOrElse { failure -> Replayed.Disagreed(NO_CONDITION, failure.message ?: "") }) {
            Replayed.Confirmed -> ConditionAnswer.ShownWrong(examples.shown(converted, read, example.showClock))
            is Replayed.Disagreed -> couldNotTell("the record it found to show otherwise is not one the runtime confirms (${replayed.said})")
        }
    }

    private fun notReasonedAbout(opaque: List<String>): String {
        val named = opaque.distinct().take(MOST_NAMED).joinToString(", ") { part -> "`$part`" }
        val more = (opaque.distinct().size - MOST_NAMED).takeIf { count -> count > 0 }?.let { count -> ", and $count more" } ?: ""
        return if (named.isEmpty()) "it does not reason exactly about every part of the condition" else "it does not reason exactly about $named$more"
    }

    private fun couldNotTell(why: String) = ConditionAnswer.NotProven(NotProvenReason.ConditionSolverCouldNotTell(why))

    /** The answer [asking] gives, or not proven when the condition solver fails on the question. */
    private fun answeredSafely(asking: () -> ConditionAnswer): ConditionAnswer =
        try {
            asking()
        } catch (failure: Exception) {
            couldNotTell("the condition solver failed on the question (${failure::class.simpleName}: ${failure.message})")
        }

    private companion object {
        const val MOST_NAMED = 3
        val WORD = Regex("[A-Za-z_][A-Za-z0-9_]*")
        const val TOO_MUCH_WORK = "the question takes more work than the compiler allows itself"
        const val LEAVING = "it fires when a record leaves its condition, and the compiler proves only that a firing takes a record out of a condition"
        const val NO_SHAPE = "its condition names no shape the compiler knows"
        val NO_CONDITION = Condition.Predicate(velle.BoolLit(true), "")
    }
}
