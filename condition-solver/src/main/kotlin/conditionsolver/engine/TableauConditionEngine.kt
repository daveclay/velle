package conditionsolver.engine

import conditionsolver.conditions.ConditionPrinter
import conditionsolver.conditions.Conditions
import conditionsolver.tableau.AssumedConstraints
import conditionsolver.tableau.BodyQuestions
import conditionsolver.tableau.GuardAnswer
import conditionsolver.tableau.Moment
import conditionsolver.tableau.Tableau
import conditionsolver.tableau.TakingInAnswer
import conditionsolver.tableau.Verdict
import velle.Model
import velle.RuleDecl
import velle.proof.ConditionEngine
import velle.proof.ConditionEngineProvider
import velle.proof.ConstraintVerdict
import velle.proof.GateQuestion
import velle.proof.GateVerdict
import velle.proof.RuleAgainstConstraint
import velle.proof.WitnessSearchLength
import velle.proof.Condition
import velle.proof.ConditionAnswer
import velle.proof.ConditionQuestion
import velle.proof.NotProvenReason
import velle.proof.Replay
import velle.proof.Replayed
import velle.proof.TakingIn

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

    /** The gate question and the constraint question ask the refusal analysis, which judges a rule only in the books that the requests and the rules can produce. */
    override fun gateVerdict(question: GateQuestion): GateVerdict = refusalAnswers.gateVerdict(question)

    override fun constraintVerdict(question: RuleAgainstConstraint): ConstraintVerdict = refusalAnswers.constraintVerdict(question)

    private val refusalAnswers by lazy {
        val perOperand = ConstraintsPerOperand(model)
        val readConditions = if (perOperand.readModel === model) conditions else Conditions(perOperand.readModel, readHeld = true)
        RefusalAnswers(model, perOperand, readConditions, examples, searchLength)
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
    private fun wordsOf(parts: List<conditionsolver.conditions.Condition>): Set<String> = wordsIn(parts)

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
            else couldNotTell(BODY_NOT_FOLLOWED)
    }

    /** Shown wrong when the runtime confirms [example] by [replay]; otherwise not proven, with the reason. */
    private fun confirmed(example: conditionsolver.tableau.Example, read: Set<String>, replay: (velle.proof.Example) -> Replayed): ConditionAnswer {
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
        val inAuthorsTerms = opaque.map { part -> inAuthorsTerms(part) }
        val named = inAuthorsTerms.distinct().take(MOST_NAMED).joinToString(", ") { part -> "`$part`" }
        val more = (inAuthorsTerms.distinct().size - MOST_NAMED).takeIf { count -> count > 0 }?.let { count -> ", and $count more" } ?: ""
        return if (named.isEmpty()) "it does not reason exactly about every part of the condition" else "it does not reason exactly about $named$more"
    }

    private fun couldNotTell(why: String) = ConditionAnswer.NotProven(NotProvenReason.ConditionSolverCouldNotTell(why))

    /** The answer [asking] gives, or not proven when the condition solver fails on the question. */
    private fun answeredSafely(asking: () -> ConditionAnswer): ConditionAnswer =
        try {
            asking()
        } catch (failure: Exception) {
            couldNotTell("the prover failed on the question (${failure::class.simpleName}: ${failure.message})")
        }

    private companion object {
        const val MOST_NAMED = 3
        val WORD = Regex("[A-Za-z_][A-Za-z0-9_]*")
        const val TOO_MUCH_WORK = "the question takes more work than the compiler allows itself"
        const val LEAVING = "it fires when a record leaves its condition, and the compiler proves only that a firing takes a record out of a condition"
        const val NO_SHAPE = "its condition names no shape the compiler knows"
        const val BODY_NOT_FOLLOWED = "it does not follow everything the body of the rule does to the record"

        /** The record the question is about, printed as a shape and the number 0 before a field, such as `Product#0.` in `Product#0.code`. */
        private val QUESTIONED_RECORD = Regex("""\b[A-Z][A-Za-z0-9_]*#0\.""")

        /** Another record of the question, printed as a shape and a number, such as `Product#2`. */
        private val OTHER_RECORD = Regex("""\b([A-Z][A-Za-z0-9_]*)#[1-9][0-9]*""")

        /**
         * A part of a condition, as the tableau solver prints the part, in the words an author writes: the record the question is
         * about is the field's own record, so `length(Product#0.code)` reads `length(code)`, and another record reads by its shape.
         */
        fun inAuthorsTerms(printed: String): String =
            OTHER_RECORD.replace(QUESTIONED_RECORD.replace(printed.replace("this.", ""), ""), "another $1")
        val NO_CONDITION = Condition.Predicate(velle.BoolLit(true), "")
    }
}

private val WORD_IN_A_CONDITION = Regex("[A-Za-z_][A-Za-z0-9_]*")

/** Every word in the printed form of [parts], which holds the name of every field the parts read. */
internal fun wordsIn(parts: List<conditionsolver.conditions.Condition>): Set<String> =
    parts.flatMap { part -> WORD_IN_A_CONDITION.findAll(ConditionPrinter.print(part)).map { match -> match.value }.toList() }.toSet()
