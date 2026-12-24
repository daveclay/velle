package velle.translation

import org.sosy_lab.java_smt.api.BooleanFormula
import org.sosy_lab.java_smt.api.Formula
import org.sosy_lab.java_smt.api.FormulaManager
import org.sosy_lab.java_smt.api.NumeralFormula.RationalFormula
import velle.VType
import velle.AggCall
import velle.Binding
import velle.CollectionExpr
import velle.Expr
import velle.ShapeForSource
import velle.SingularFor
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
 * [heldBefore] are the constraints every stored state keeps, taken to hold before the act, and [checkedAtTheActsCommit]
 * those the runtime checks at the act's own commit, taken to hold of the act's record.
 */
data class TransactionAsked(
    val act: String,
    val rules: List<RuleDecl>,
    val never: NeverDecl,
    val heldBefore: List<NeverDecl>,
    val checkedAtTheActsCommit: List<NeverDecl>,
    val exampleSought: ExampleSought = ExampleSought.AS_THE_SOLVER_GIVES_IT,
)

/**
 * Which example the runtime is given when firings keep the constraint only through values the translation did not
 * work out ([Replay.ofTransaction]). The second takes far more of the solver's work, so it is asked for only when
 * the first settled nothing.
 */
enum class ExampleSought {
    /** The solver's example of the question as asked. */
    AS_THE_SOLVER_GIVES_IT,

    /** An example in which each `count`, `exists`, and selected record is what the records the example names make it. */
    TIED_TO_THE_RECORDS_IT_NAMES,
}

/** What the solver says of the firings [TransactionAsked] names. */
enum class TransactionVerdict {
    /** The rules never fire one after another this way. */
    NEVER_HAPPENS,

    /** Whenever they do, a record the constraint forbids is there when the last body has committed. */
    ALWAYS_LEAVES_A_FORBIDDEN_RECORD,

    /** They can fire this way and leave no record of the transaction in the forbidden state. */
    CAN_KEEP_THE_CONSTRAINT,

    /** The solver reached its step limit. */
    COULD_NOT_TELL,
}

/**
 * [verdict], and every value the translation did not work out that it rests on. None for firings that keep the
 * constraint in a run of the runtime itself, which rests on nothing the translation says.
 */
data class TransactionAnswer(val verdict: TransactionVerdict, val unknowns: Set<UnknownMet>) {
    /** Whether the firings keep the constraint whatever the values the translation did not work out are. */
    val keepsItWithNothingUnknown: Boolean get() = verdict == TransactionVerdict.CAN_KEEP_THE_CONSTRAINT && unknowns.isEmpty()
}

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
    fun firingsAgainstTheConstraint(asked: TransactionAsked): TransactionAnswer {
        val answers = mutableListOf<TransactionAnswer>()
        explore(asked, emptyList(), answers)
        return combined(answers)
    }

    /** One answer for all the ways the rules can fire: a way that keeps the constraint outweighs one the solver could not tell of, which outweighs one that breaks it. */
    private fun combined(answers: List<TransactionAnswer>): TransactionAnswer {
        val keptWithNothingUnknown = answers.any { answer -> answer.keepsItWithNothingUnknown }
        val unknowns = if (keptWithNothingUnknown) emptySet() else answers.flatMap { answer -> answer.unknowns }.toSet()
        val verdicts = answers.map { answer -> answer.verdict }
        val verdict = listOf(TransactionVerdict.CAN_KEEP_THE_CONSTRAINT, TransactionVerdict.COULD_NOT_TELL, TransactionVerdict.ALWAYS_LEAVES_A_FORBIDDEN_RECORD)
            .firstOrNull { ranked -> ranked in verdicts } ?: TransactionVerdict.NEVER_HAPPENS
        return TransactionAnswer(verdict, unknowns)
    }

    private fun explore(asked: TransactionAsked, choices: List<SubjectChoice>, answers: MutableList<TransactionAnswer>) {
        // one way of firing that keeps the constraint with nothing unknown settles the answer, whatever the others say
        if (answers.any { answer -> answer.keepsItWithNothingUnknown }) return
        val transaction = transactionOf(asked, choices) ?: return
        when (solver.ask(transaction.acceptanceConditions + transaction.facts(), emptyMap()).satisfiability) {
            Satisfiability.NeverHolds -> return
            Satisfiability.CouldNotTell -> return run { answers += TransactionAnswer(TransactionVerdict.COULD_NOT_TELL, transaction.unknowns) }
            is Satisfiability.CanHold -> Unit
        }
        if (choices.size == asked.rules.size) return run { answers += atClose(transaction, asked) }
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

    private fun atClose(transaction: TranslatedTransaction, asked: TransactionAsked): TransactionAnswer {
        var couldNotTell = false
        val forbiddenAtClose = transaction.recordsForbiddenAtClose(asked.never)
        for (forbidden in forbiddenAtClose) {
            val asked = solver.ask(transaction.acceptanceConditions + booleans.not(forbidden) + transaction.facts(), emptyMap())
            when (asked.satisfiability) {
                Satisfiability.NeverHolds -> return TransactionAnswer(TransactionVerdict.ALWAYS_LEAVES_A_FORBIDDEN_RECORD, transaction.unknowns)
                Satisfiability.CouldNotTell -> couldNotTell = true
                is Satisfiability.CanHold -> Unit
            }
        }
        // read before an example is looked for, which reads more of every state and is no part of what was asked
        val unknowns = transaction.unknowns
        if (couldNotTell) return TransactionAnswer(TransactionVerdict.COULD_NOT_TELL, unknowns)
        val restsOnUnknowns = unknowns.isNotEmpty() && !keptInARun(transaction, asked, forbiddenAtClose)
        return TransactionAnswer(TransactionVerdict.CAN_KEEP_THE_CONSTRAINT, if (restsOnUnknowns) unknowns else emptySet())
    }

    /**
     * Whether the runtime itself, given the request and the stored records of an example the solver finds, commits
     * the act with the asked rule fired and the constraint kept ([Replay.ofTransaction]). The solver chose the
     * values the translation did not work out as it pleased, so its example is only a place to look: the run decides.
     * [ExampleSought] says which example is looked for.
     */
    private fun keptInARun(transaction: TranslatedTransaction, question: TransactionAsked, forbiddenAtClose: List<BooleanFormula>): Boolean {
        val noneForbidden = forbiddenAtClose.map { forbidden -> booleans.not(forbidden) }
        val replay = TransactionReplay(question.rules.last(), question.never)
        // the runtime accepts the commit only when it leaves no record any constraint forbids, so the example is asked to keep them all
        val everyOtherKept = model.nevers.filter { other -> other != question.never }
            .flatMap { other -> transaction.recordsForbiddenAtClose(other) }.map { forbidden -> booleans.not(forbidden) }
        val firedAndKept = transaction.acceptanceConditions + noneForbidden + everyOtherKept
        transaction.readRequiredFieldsOfTheRecordsNamed()
        val tied = when (question.exampleSought) {
            ExampleSought.AS_THE_SOLVER_GIVES_IT -> emptyList()
            ExampleSought.TIED_TO_THE_RECORDS_IT_NAMES -> transaction.onlyTheRecordsNamed()
        }
        return exampleKeptInARun(transaction, firedAndKept + transaction.facts(tied.isEmpty()) + tied, replay)
    }

    private fun exampleKeptInARun(transaction: TranslatedTransaction, conditions: List<BooleanFormula>, replay: TransactionReplay): Boolean {
        val found = solver.ask(conditions, transaction.wantedForAnExample()).satisfiability
        val values = (found as? Satisfiability.CanHold)?.exampleValues ?: return false
        val example = transaction.exampleFrom(values) ?: return false
        return Replay.ofTransaction(model, example, replay)
    }
}

/** One act's transaction as steps in a row: the act's commit, then one rule's body for each firing added with [fire]. */
private class TranslatedTransaction(private val model: Model, solver: RunningSolver, private val asked: TransactionAsked) {
    private val formulas = solver.formulas
    private val booleans = formulas.booleanFormulaManager
    private val integers = formulas.integerFormulaManager
    private val bodies = BodyTranslation(model, formulas)

    /** The state before the act, which every constraint of [TransactionAsked.heldBefore] holds of. */
    private val storedState = ExpressionTranslation(model, formulas)
    private val steps = mutableListOf(bodies.actCommitFrom(storedState, asked.act, namePrefix = "step0!"))
    private val storedSubjects = mutableListOf<RecordTerm>()

    /** What must hold for the act to be accepted at its own commit and for each rule to fire and commit as added. */
    val acceptanceConditions = mutableListOf<BooleanFormula>()

    init {
        val actRecord = asRecordOf(steps.first().created.single())
        for (never in asked.checkedAtTheActsCommit) acceptanceConditions += booleans.not(state.membership(actRecord, never.target))
    }

    /** Reads each required field of the stored records named, so that an example gives every one a value the runtime can store. */
    fun readRequiredFieldsOfTheRecordsNamed() = ExampleOfTheRecordsThere.readRequiredFieldsOfTheRecordsNamed(model, storedState)

    /** What the solver is asked for to build an example ([ExampleOfTheRecordsThere]). Read after [facts]. */
    fun wantedForAnExample(): Map<String, Formula> = ExampleOfTheRecordsThere.wanted(storedState, asRecordOf(steps.first().created.single()))

    /** The example the solver's [values] describe: the act's request as its subject, and each record named of the state before the act that is there. */
    fun exampleFrom(values: Map<String, Any>): Example? = ExampleOfTheRecordsThere.example(model, asked.act, storedState, values)

    /**
     * Every `count`, `exists`, emptiness test, and selected record read in any state of the transaction, said to be
     * what the records the example names make it: the records named of the state before the act that are there, and
     * the records the transaction created. It is true of the example and not of every stored state, so it is used
     * only to look for an example the runtime can be given, never to answer what was asked. Saying it reads more
     * forms, which are left as the solver pleases.
     */
    fun onlyTheRecordsNamed(): List<BooleanFormula> {
        val states = (listOf(storedState) + steps.map { step -> step.after }).withIndex().map { (stepsDone, translation) ->
            RecordsOfOneState(model, formulas, translation, storedState, steps.take(stepsDone))
        }
        facts()
        states.forEach { state -> state.nameOneMoreRecordForEachCollection() }
        ExampleOfTheRecordsThere.readRequiredFieldsOfTheRecordsNamed(model, storedState)
        // the constraints taken to hold before the act are stated of the records just named, which reads more forms
        facts()
        return states.flatMap { state -> state.stated() }
    }

    private val state: ExpressionTranslation get() = steps.last().after
    private val created: List<CreatedRecord> get() = steps.flatMap { step -> step.created }

    /** The values first met while stating what always holds, such as a constraint taken to hold before the act: none of them is part of what was asked. */
    private val unknownsOfTheFacts = linkedSetOf<UnknownMet>()

    private val everyUnknown: Set<UnknownMet>
        get() = storedState.unknownsMet + steps.flatMap { step -> step.after.unknownsMet } + steps.flatMap { step -> unfollowed(step) }

    /** Every value the translation did not work out in the act's commit, the firings, and the constraint asked about. */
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

    /** Each record a step assigned a field of, as a record of the shape the assignment wrote. */
    private val recordsAssignedTo: List<RecordTerm>
        get() = steps.flatMap { step -> step.effects.filterIsInstance<Effect.Written>() }
            .map { written -> RecordTerm(written.target.present, written.target.id, written.shape) }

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
        acceptanceConditions += moved
        acceptanceConditions += step.succeeded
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
     * last step has committed and no step deleted it. A record a `for each` may have deleted is left out. The records
     * named are the ones the transaction created, the stored ones a rule fired for, and the ones a rule assigned a
     * field of through a path, as `account.suspended = true` names the request's account.
     */
    fun recordsForbiddenAtClose(never: NeverDecl): List<BooleanFormula> {
        val forbiddenBases = model.basesOfExpr(never.target)
        val named = created.map { record -> asRecordOf(record) } + storedSubjects + recordsAssignedTo
        return named.filter { record -> baseOf(record.shape) in forbiddenBases }.mapNotNull { record ->
            val deleted = steps.map { step -> deletedBy(step, record) ?: return@mapNotNull null }
            booleans.and(state.membership(record, never.target), booleans.not(booleans.or(deleted)))
        }
    }

    /**
     * What always holds of every formula written, read after they all are. [withTheMembersNamed] is false for the
     * search tied to the records named, which says each count is exactly the records named and so has no use for
     * "at least the records named", a fact that costs the solver many steps there.
     */
    fun facts(withTheMembersNamed: Boolean = true): List<BooleanFormula> {
        val unknownsOfTheQuestion = everyUnknown
        // stated first, since stating a constraint for a record reads more of the stored state
        val heldBefore = AssumedConstraints(model, storedState, asked.heldBefore).statedForEveryRecord()
        val knownMembers = KnownMembers(model, storedState).facts()
        unknownsOfTheFacts += everyUnknown - unknownsOfTheQuestion
        return heldBefore + storedState.facts + (if (withTheMembersNamed) knownMembers else emptyList()) + steps.flatMap { step -> step.after.facts } + createdRecordsAreNew()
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

/** A collection form read in a state, whose records are all of the one [shape] the store keeps, read on the record [readOn]. */
internal class CollectionOfOneShape(val collection: CollectionRead, val shape: String, val readOn: RecordTerm)

/**
 * One state of a transaction, after [stepsDone], with the records an example names for it: the records [storedState]
 * names that are there and that no step deleted, and the records the steps created. [stated] says of each
 * collection form read in the state, through [translation], that it is what those records make it. [recordsThere]
 * gives the records of the state before the act, for an example that holds fewer than every record named.
 */
internal class RecordsOfOneState(
    private val model: Model,
    private val formulas: FormulaManager,
    private val translation: ExpressionTranslation,
    private val storedState: ExpressionTranslation,
    private val stepsDone: List<TranslatedStep>,
    private val recordsThere: () -> List<RecordTerm> = { storedState.records },
) {
    private val booleans = formulas.booleanFormulaManager
    private val integers = formulas.integerFormulaManager
    private val rationals = formulas.rationalFormulaManager

    private val created = stepsDone.flatMap { step -> step.created }.map { record -> RecordTerm(record.term.present, record.term.id, record.shape) }
    private val records: List<RecordTerm> get() = (recordsThere() + created).distinctBy { record -> record.id to record.shape }

    /**
     * For each collection form read in the state, one more record of the collection's shape named of the state before
     * the act: the record an `exists` needs when the example names no other. The solver may make it one of the
     * records already named, by giving it that record's number. The same record every time this is called for the
     * same read.
     */
    fun nameOneMoreRecordForEachCollection() {
        val alreadyNamed = storedState.records.map { record -> record.id }.toSet()
        for ((place, marked) in translation.markedValues.toList().withIndex()) {
            val collection = collectionOf(marked) ?: continue
            val shape = shapeWithRecordsOfItsOwn(collection.range) ?: continue
            val name = "more!${stepsDone.size}!$place"
            val oneMore = RecordTerm(booleans.makeTrue(), integers.makeVariable("$name!id"), shape)
            if (oneMore.id !in alreadyNamed) storedState.records += oneMore
        }
    }

    /** Each collection form read in the state whose records are of one shape the store keeps, in the order read. */
    fun collectionsOfOneShape(): List<CollectionOfOneShape> = translation.markedValues.toList().mapNotNull { marked ->
        val collection = collectionOf(marked) ?: return@mapNotNull null
        shapeWithRecordsOfItsOwn(collection.range)?.let { shape -> CollectionOfOneShape(collection, shape, marked.read.place.record) }
    }

    /** The one shape whose records can be records of [range] and are kept by the store; null for a union of shapes or a transient act. */
    private fun shapeWithRecordsOfItsOwn(range: String): String? {
        val shape = if (range in model.shapes && range !in model.sharedShapes) range else model.basesOf(range).singleOrNull()
        return shape?.takeIf { named -> named in model.shapes && named !in model.sharedShapes && named !in model.transients }
    }

    private fun collectionOf(marked: MarkedValue): CollectionRead? =
        CollectionRead.of(model, translation, asACount(marked.read.expression) ?: marked.read.expression, marked.read.place)

    fun stated(): List<BooleanFormula> {
        // a `for each` creates or deletes records the example cannot name
        val followed = stepsDone.flatMap { step -> step.effects }.none { effect -> effect is Effect.CreatedSomewhere || effect == Effect.DeletedSomewhere }
        if (!followed) return emptyList()
        return storedState.namingNoRecordHeld { translation.markedValues.toList().flatMap { marked -> statedOf(marked) } + statedOfTheCounts() }
    }

    private fun statedOf(marked: MarkedValue): List<BooleanFormula> {
        val expression = marked.read.expression
        val counted = asACount(expression)
        val collection = collectionOf(marked) ?: return emptyList()
        val candidates = records.mapNotNull { record -> candidate(record, collection) }
        if (counted != null) return selectedIsOneOf(candidates, marked.value)
        return when (collection.form) {
            CollectionForm.ANY -> (marked.value as? BooleanTerm)?.let { value -> listOf(booleans.equivalence(value.value, anyOf(candidates))) }
            CollectionForm.NONE -> (marked.value as? BooleanTerm)?.let { value -> listOf(booleans.equivalence(value.value, booleans.not(anyOf(candidates)))) }
            CollectionForm.HOW_MANY -> (marked.value as? NumberTerm)?.let { value -> listOf(rationals.equal(value.value, howMany(candidates))) }
            CollectionForm.SUM -> (marked.value as? NumberTerm)?.let { value -> sumOver(candidates, collection)?.let { sum -> listOf(rationals.equal(value.value, sum)) } }
        }.orEmpty()
    }

    /** The sum of the amounts of the [candidates] that are records of [collection]; null when an amount is not a number that is always there. */
    private fun sumOver(candidates: List<NamedMember>, collection: CollectionRead): RationalFormula? {
        val amounts = candidates.associate { candidate ->
            val amount = collection.amountIn(translation, candidate.record)?.takeIf { read -> booleans.isTrue(read.present) } ?: return null
            candidate.record.id to amount.value
        }
        return MembersNamed(formulas).total(candidates) { candidate -> amounts.getValue(candidate.record.id) }
    }

    /** Each collection the state counted holds as many records as the records named that are among them. */
    private fun statedOfTheCounts(): List<BooleanFormula> = translation.countedCollections.toList().map { counted ->
        val members = records.mapNotNull { record ->
            val shape = translation.shapeOf(record)?.takeIf { shape -> counted.collection.mayHold(shape) } ?: return@mapNotNull null
            NamedMember(record, shape, booleans.and(record.present, booleans.not(deleted(record, shape)), counted.collection.holdsIn(translation, record)))
        }
        rationals.equal(counted.count.value, howMany(members))
    }

    /** The `count` over the records a selection reads, `first(...)`, `latest(...)`, or `(Shape for x)`; null for any other form. */
    private fun asACount(expression: Expr): Expr? = when {
        expression is AggCall && expression.name in SELECTIONS -> AggCall("count", expression.collection)
        expression is SingularFor -> AggCall("count", CollectionExpr(listOf(Binding(ShapeForSource(expression.shape, expression.forExpr)))))
        else -> null
    }

    private fun candidate(record: RecordTerm, collection: CollectionRead): NamedMember? {
        val shape = translation.shapeOf(record)?.takeIf { shape -> collection.mayHold(shape) } ?: return null
        return NamedMember(record, shape, booleans.and(record.present, booleans.not(deleted(record, shape)), collection.holds(record)))
    }

    private fun deleted(record: RecordTerm, shape: String): BooleanFormula {
        val deletes = stepsDone.flatMap { step -> step.effects }.filterIsInstance<Effect.Deleted>()
            .filter { deletion -> baseOf(deletion.shape) == baseOf(shape) }
            .map { deletion -> integers.equal(deletion.target.id, record.id) }
        return if (deletes.isEmpty()) booleans.makeFalse() else booleans.or(deletes)
    }

    private fun baseOf(shape: String): String = model.baseOf(shape) ?: shape

    private fun anyOf(candidates: List<NamedMember>): BooleanFormula =
        if (candidates.isEmpty()) booleans.makeFalse() else booleans.or(candidates.map { candidate -> candidate.isOne })

    private fun howMany(candidates: List<NamedMember>): RationalFormula = MembersNamed(formulas).howMany(candidates)

    /** A selected record is there exactly when some candidate is one of the collection's records, and is then one of them. */
    private fun selectedIsOneOf(candidates: List<NamedMember>, selected: Term): List<BooleanFormula> {
        if (selected !is RecordTerm) return emptyList()
        val selectedShape = translation.shapeOf(selected)
        val isACandidate = candidates.filter { candidate -> candidate.shape == selectedShape }
            .map { candidate -> booleans.and(candidate.isOne, integers.equal(candidate.record.id, selected.id)) }
        val oneOfThem = if (isACandidate.isEmpty()) booleans.makeFalse() else booleans.or(isACandidate)
        return listOf(booleans.equivalence(selected.present, anyOf(candidates)), booleans.implication(selected.present, oneOfThem))
    }

    private companion object {
        val SELECTIONS = setOf("first", "latest")
    }
}
