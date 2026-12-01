package velle.translation

import org.sosy_lab.java_smt.api.BooleanFormula
import velle.Model
import velle.NeverDecl
import velle.RefName
import velle.RuleDecl
import velle.Trigger
import velle.solver.RunningSolver
import velle.solver.Satisfiability

/**
 * One question about an act's transaction: [act] is committed, each of [rules] fires in turn from the commit of the
 * step before it, the last of them being the rule asked about, and [never] is read when the last body has committed.
 * [heldBefore] are the prohibitions every stored state keeps, taken to hold before the act, and [checkedAtTheActsCommit]
 * those the runtime checks at the act's own commit, taken to hold of the act's record.
 */
data class TransactionAsked(
    val act: String,
    val rules: List<RuleDecl>,
    val never: NeverDecl,
    val heldBefore: List<NeverDecl>,
    val checkedAtTheActsCommit: List<NeverDecl>,
)

/** What the solver says of the firings [TransactionAsked] names. */
enum class TransactionVerdict {
    /** The rules never fire one after another this way. */
    NEVER_HAPPENS,

    /** Whenever they do, a record the prohibition forbids is there when the last body has committed. */
    ALWAYS_LEAVES_A_FORBIDDEN_RECORD,

    /** They can fire this way and leave no record of the transaction in the forbidden state. */
    CAN_KEEP_THE_PROHIBITION,

    /** The solver reached its step limit. */
    COULD_NOT_TELL,
}

/** [verdict], and every value the translation did not work out on the way to it. */
data class TransactionAnswer(val verdict: TransactionVerdict, val unknowns: Set<UnknownMet>)

/** Which record a rule fires for at one step of a transaction. */
private sealed interface SubjectChoice {
    /** The record the transaction created, by its place among the created records so far. */
    data class CreatedInTheTransaction(val place: Int) : SubjectChoice

    /** A record of the base shape [base] that was stored before the transaction began. */
    data class StoredBefore(val base: String) : SubjectChoice
}

/**
 * The questions asked of an act's whole transaction (checks.md V41), through the translation of an act's commit and of
 * each rule's body as steps in a row ([BodyTranslation.stepFrom]): the state after one step is the state the next
 * reads. A rule fires at a step for a record the step before took into its condition, which is either a record the
 * transaction created or one stored before it began; each is tried in turn.
 */
class TransactionQuestions(private val model: Model, private val solver: RunningSolver) {
    private val booleans = solver.formulas.booleanFormulaManager

    /** Whether the firings [asked] names always leave a record [TransactionAsked.never] forbids, over every record each rule can fire for. */
    fun firingsAgainstTheProhibition(asked: TransactionAsked): TransactionAnswer {
        val answers = mutableListOf<TransactionAnswer>()
        explore(asked, emptyList(), answers)
        return combined(answers)
    }

    /** One answer for all the ways the rules can fire: a way that keeps the prohibition outweighs one the solver could not tell of, which outweighs one that breaks it. */
    private fun combined(answers: List<TransactionAnswer>): TransactionAnswer {
        val unknowns = answers.flatMap { answer -> answer.unknowns }.toSet()
        val verdicts = answers.map { answer -> answer.verdict }
        val verdict = listOf(TransactionVerdict.CAN_KEEP_THE_PROHIBITION, TransactionVerdict.COULD_NOT_TELL, TransactionVerdict.ALWAYS_LEAVES_A_FORBIDDEN_RECORD)
            .firstOrNull { ranked -> ranked in verdicts } ?: TransactionVerdict.NEVER_HAPPENS
        return TransactionAnswer(verdict, unknowns)
    }

    private fun explore(asked: TransactionAsked, choices: List<SubjectChoice>, answers: MutableList<TransactionAnswer>) {
        val transaction = transactionOf(asked, choices) ?: return
        when (solver.ask(transaction.constraints + transaction.facts(), emptyMap()).satisfiability) {
            Satisfiability.NeverHolds -> return
            Satisfiability.CouldNotTell -> return run { answers += TransactionAnswer(TransactionVerdict.COULD_NOT_TELL, transaction.unknowns) }
            is Satisfiability.CanHold -> Unit
        }
        if (choices.size == asked.rules.size) return run { answers += atClose(transaction, asked.never) }
        for (choice in transaction.choicesFor(asked.rules[choices.size])) explore(asked, choices + choice, answers)
    }

    /** The transaction with a rule fired for each of [choices]; null when a choice names no record the rule can fire for. */
    private fun transactionOf(asked: TransactionAsked, choices: List<SubjectChoice>): TranslatedTransaction? {
        val transaction = TranslatedTransaction(model, solver, asked)
        for ((place, choice) in choices.withIndex()) {
            if (!transaction.fire(asked.rules[place], choice)) return null
        }
        return transaction
    }

    private fun atClose(transaction: TranslatedTransaction, never: NeverDecl): TransactionAnswer {
        var couldNotTell = false
        for (forbidden in transaction.recordsForbiddenAtClose(never)) {
            val asked = solver.ask(transaction.constraints + booleans.not(forbidden) + transaction.facts(), emptyMap())
            when (asked.satisfiability) {
                Satisfiability.NeverHolds -> return TransactionAnswer(TransactionVerdict.ALWAYS_LEAVES_A_FORBIDDEN_RECORD, transaction.unknowns)
                Satisfiability.CouldNotTell -> couldNotTell = true
                is Satisfiability.CanHold -> Unit
            }
        }
        val verdict = if (couldNotTell) TransactionVerdict.COULD_NOT_TELL else TransactionVerdict.CAN_KEEP_THE_PROHIBITION
        return TransactionAnswer(verdict, transaction.unknowns)
    }
}

/** One act's transaction as steps in a row: the act's commit, then one rule's body for each firing added with [fire]. */
private class TranslatedTransaction(private val model: Model, solver: RunningSolver, private val asked: TransactionAsked) {
    private val formulas = solver.formulas
    private val booleans = formulas.booleanFormulaManager
    private val integers = formulas.integerFormulaManager
    private val bodies = BodyTranslation(model, formulas)

    /** The state before the act, which every prohibition of [TransactionAsked.heldBefore] holds of. */
    private val storedState = ExpressionTranslation(model, formulas)
    private val steps = mutableListOf(bodies.actCommitFrom(storedState, asked.act, namePrefix = "step0!"))
    private val storedSubjects = mutableListOf<RecordTerm>()

    /** What must hold for the act to be accepted at its own commit and for each rule to fire and commit as added. */
    val constraints = mutableListOf<BooleanFormula>()

    init {
        val actRecord = asRecordOf(steps.first().created.single())
        for (never in asked.checkedAtTheActsCommit) constraints += booleans.not(state.membership(actRecord, never.target))
    }

    private val state: ExpressionTranslation get() = steps.last().after
    private val created: List<CreatedRecord> get() = steps.flatMap { step -> step.created }

    /** The values first met while stating what always holds, such as a prohibition taken to hold before the act: none of them is part of what was asked. */
    private val unknownsOfTheFacts = linkedSetOf<UnknownMet>()

    private val everyUnknown: Set<UnknownMet>
        get() = storedState.unknownsMet + steps.flatMap { step -> step.after.unknownsMet } + steps.flatMap { step -> unfollowed(step) }

    /** Every value the translation did not work out in the act's commit, the firings, and the prohibition asked about. */
    val unknowns: Set<UnknownMet> get() = everyUnknown - unknownsOfTheFacts

    private fun unfollowed(step: TranslatedStep): List<UnknownMet> = step.effects.mapNotNull { effect ->
        when (effect) {
            is Effect.WrittenSomewhere -> UnknownMet(effect.reason, effect.printed, asked.act)
            is Effect.CreatedSomewhere -> UnknownMet(UnknownReason.LOOP, "${effect.shape} from { ... } inside a `for each`", asked.act)
            Effect.DeletedSomewhere -> UnknownMet(UnknownReason.LOOP, "a delete inside a `for each`", asked.act)
            is Effect.Written, is Effect.Created, is Effect.Deleted -> null
        }
    }

    private fun asRecordOf(record: CreatedRecord) = RecordTerm(record.term.present, record.term.id, record.shape)

    /** Each record [rule] may fire for at the next step: one the transaction created, or one stored before it, of each base shape of its condition. */
    fun choicesFor(rule: RuleDecl): List<SubjectChoice> =
        created.indices.map { place -> SubjectChoice.CreatedInTheTransaction(place) } +
            model.basesOfExpr(rule.condition).sorted().map { base -> SubjectChoice.StoredBefore(base) }

    /**
     * Adds [rule] firing for the record [choice] names, from the commit of the last step: the record entered the
     * rule's condition at that commit, or left it for a rule that fires on leaving, and the body committed. False
     * when the rule cannot fire for that record at all.
     */
    fun fire(rule: RuleDecl, choice: SubjectChoice): Boolean {
        val bases = model.basesOfExpr(rule.condition)
        val previous = steps.last()
        val subject = subjectOf(choice, bases) ?: return false
        val createdAtThePreviousStep = previous.created.any { record -> record.term.id == subject.id }
        val moved = movedAtTheCommitOf(previous, rule, subject, createdAtThePreviousStep) ?: return false
        val scope = conditionScopeOf(rule, subject.shape)
        val step = bodies.stepFrom(state, Place(scope, subject), rule.body, namePrefix = "step${steps.size}!")
        constraints += moved
        constraints += step.succeeded
        steps += step
        return true
    }

    private fun subjectOf(choice: SubjectChoice, bases: Set<String>): RecordTerm? = when (choice) {
        is SubjectChoice.CreatedInTheTransaction -> created[choice.place].takeIf { record -> baseOf(record.shape) in bases }?.let { record -> asRecordOf(record) }
        is SubjectChoice.StoredBefore -> choice.base.takeIf { base -> base in bases }?.let { base ->
            RecordTerm(booleans.makeTrue(), integers.makeVariable("subject!${steps.size}"), base).also { subject ->
                storedState.records += subject
                storedSubjects += subject
            }
        }
    }

    private fun baseOf(shape: String): String = model.baseOf(shape) ?: shape

    /** What made [rule] fire for [subject] at the commit of [previous]; null for a trigger or a record this translation does not follow. */
    private fun movedAtTheCommitOf(previous: TranslatedStep, rule: RuleDecl, subject: RecordTerm, createdThere: Boolean): List<BooleanFormula>? {
        val before = if (createdThere) booleans.makeFalse() else previous.before.membership(subject, rule.condition)
        val after = previous.after.membership(subject, rule.condition)
        return when (rule.trigger) {
            Trigger.ENTRY -> listOf(booleans.not(before), after)
            Trigger.LEAVING, Trigger.LEAVING_NOT_DELETED ->
                if (createdThere) null else deletedBy(previous, subject)?.let { deleted -> listOf(before, booleans.not(after), booleans.not(deleted)) }
            Trigger.DELETED, Trigger.LEAVING_OR_DELETED -> null
        }
    }

    /** Whether [step] deletes [record]; null when it deletes inside a `for each`, which the translation does not follow. */
    private fun deletedBy(step: TranslatedStep, record: RecordTerm): BooleanFormula? {
        if (step.effects.any { effect -> effect == Effect.DeletedSomewhere }) return null
        val deletes = step.effects.filterIsInstance<Effect.Deleted>()
            .filter { deleted -> baseOf(deleted.shape) == baseOf(record.shape) }
            .map { deleted -> integers.equal(deleted.target.id, record.id) }
        return if (deletes.isEmpty()) booleans.makeFalse() else booleans.or(deletes)
    }

    /** The scope `RuleFiring.conditionScopeName` reads the body in. */
    private fun conditionScopeOf(rule: RuleDecl, subjectShape: String): String {
        val condition = rule.condition
        return if (condition is RefName && (condition.name in model.shapes || condition.name in model.refinements)) condition.name else baseOf(subjectShape)
    }

    /**
     * For each record the transaction named that [never] can be over, whether it is in the forbidden state when the
     * last step has committed and no step deleted it. A record a `for each` may have deleted is left out.
     */
    fun recordsForbiddenAtClose(never: NeverDecl): List<BooleanFormula> {
        val forbiddenBases = model.basesOfExpr(never.target)
        val named = created.map { record -> asRecordOf(record) } + storedSubjects
        return named.filter { record -> baseOf(record.shape) in forbiddenBases }.mapNotNull { record ->
            val deleted = steps.map { step -> deletedBy(step, record) ?: return@mapNotNull null }
            booleans.and(state.membership(record, never.target), booleans.not(booleans.or(deleted)))
        }
    }

    /** What always holds of every formula written, read after they all are. */
    fun facts(): List<BooleanFormula> {
        val unknownsOfTheQuestion = everyUnknown
        // stated first, since stating a prohibition for a record reads more of the stored state
        val heldBefore = AssumedProhibitions(model, storedState, asked.heldBefore).statedForEveryRecord()
        val knownMembers = KnownMembers(model, storedState).facts()
        unknownsOfTheFacts += everyUnknown - unknownsOfTheQuestion
        return heldBefore + storedState.facts + knownMembers + steps.flatMap { step -> step.after.facts } + createdRecordsAreNew()
    }

    /** Each record the transaction created is none of the records stored before it, and no two are one record. */
    private fun createdRecordsAreNew(): List<BooleanFormula> {
        val createdNumbers = created.map { record -> record.term.id }
        val storedNumbers = storedState.records.map { record -> record.id }.filter { number -> number !in createdNumbers }.distinct()
        val notStored = createdNumbers.flatMap { number -> storedNumbers.map { stored -> booleans.not(integers.equal(number, stored)) } }
        val apart = createdNumbers.indices.flatMap { first ->
            (first + 1 until createdNumbers.size).map { second -> booleans.not(integers.equal(createdNumbers[first], createdNumbers[second])) }
        }
        return notStored + apart
    }
}
