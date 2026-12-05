package velle.translation

import org.sosy_lab.java_smt.api.BooleanFormula
import org.sosy_lab.java_smt.api.FormulaManager
import org.sosy_lab.java_smt.api.NumeralFormula.RationalFormula
import velle.Assignment
import velle.BodyItem
import velle.Creation
import velle.DeleteStmt
import velle.ForEach
import velle.Model
import velle.NowLit
import velle.PathExpr
import velle.Printer
import velle.RefName
import velle.RelType
import velle.RuleDecl
import velle.StoredProp
import velle.ThenMarker
import velle.VType
import velle.orderedItems
import velle.takesAbsence
import velle.updateTimestampsOf

/** One change a rule's body makes, translated in the state before the body, in the order the commit applies it. */
sealed interface Effect {
    /** [field] of the record [target] names, of the shape [shape], becomes [value]; null when the field's type reads the value as one of its own. */
    data class Written(val target: RecordTerm, val shape: String, val field: String, val value: Term?, val printed: String) : Effect

    /** [field] of records the translation cannot name, of any shape with a field of that name, may be written: a write through a collection or inside a `for each`. */
    data class WrittenSomewhere(val field: String, val printed: String, val reason: UnknownReason) : Effect

    /** One new record. */
    data class Created(val record: CreatedRecord) : Effect

    /** Records of [shape] the translation knows nothing of: a creation inside a `for each`. */
    data class CreatedSomewhere(val shape: String) : Effect

    /** The record [target] names, of the shape [shape], is deleted. */
    data class Deleted(val target: RecordTerm, val shape: String) : Effect

    /** Any record may be deleted: a delete inside a `for each`. */
    data object DeletedSomewhere : Effect
}

/**
 * A record the body creates: [term] names it by a number different from every record read before the body. Each
 * stored field given in its `from` block, or by its `for`, is in [fields]; null for one whose value the field's type
 * reads, or one with an `initially`, which the translation does not compute.
 */
class CreatedRecord(val term: RecordTerm, val shape: String, val fields: Map<String, Term?>, val printed: String)

/**
 * One step of a transaction translated: the state [before] reads, the [effects] of an act's commit or of one rule's
 * body, and the state [after] reads. [succeeded] is what must hold for the step to commit.
 */
class TranslatedStep(
    val before: ExpressionTranslation,
    val after: ExpressionTranslation,
    val effects: List<Effect>,
    val created: List<CreatedRecord>,
    val succeeded: List<BooleanFormula>,
)

/**
 * A rule's body translated: the state before it and the state after it, read by [before] and [after], about the
 * record [subject] the rule fires for, read in [scope]. Ask a question of it by translating conditions with
 * `before.membership(subject, ...)` and `after.membership(subject, ...)` (or `predicate` at [subjectPlace]), and
 * handing the solver those formulas with [facts], [succeeded], and the negation of [subjectDeleted].
 */
class TranslatedBody(
    private val model: Model,
    val rule: RuleDecl,
    val scope: String,
    val subject: RecordTerm,
    val before: ExpressionTranslation,
    val after: ExpressionTranslation,
    val effects: List<Effect>,
    /** What must hold for the body to commit: every record it writes through or deletes is present, and every required field it gives a created record is. */
    val succeeded: List<BooleanFormula>,
    /** Whether the body deletes the subject. */
    val subjectDeleted: BooleanFormula,
    private val distinctFromEveryRecordRead: () -> List<BooleanFormula>,
) {
    val subjectPlace: Place get() = Place(scope, subject)

    /** The body as one step from the state before it. */
    val step: TranslatedStep get() = TranslatedStep(before, after, effects, effects.filterIsInstance<Effect.Created>().map { effect -> effect.record }, succeeded)

    /** What always holds of the formulas of both states, and that each created record is a record not read before the body. Read after every formula is written. */
    val facts: List<BooleanFormula> get() {
        val knownMembers = KnownMembers(model, before).facts()
        return before.facts + knownMembers + after.facts + distinctFromEveryRecordRead()
    }

    /**
     * [facts] without what the records named say of each collection ([KnownMembers]): for a question that itself says
     * which records each collection holds. Read after every formula is written.
     */
    val factsOfTheFormulas: List<BooleanFormula> get() = before.facts + after.facts + distinctFromEveryRecordRead()

    /** Every unknown met in either state, and every change of the body the translation does not follow. */
    val unknownsMet: Set<UnknownMet> get() = before.unknownsMet + after.unknownsMet + unfollowed

    /** The changes of the body the translation does not follow, such as what a `for each` does, whether or not anything read them. */
    val unfollowed: Set<UnknownMet> get() = effects.mapNotNull { effect -> unfollowedMet(effect) }.toSet()

    private fun unfollowedMet(effect: Effect): UnknownMet? = when (effect) {
        is Effect.WrittenSomewhere -> UnknownMet(effect.reason, effect.printed, scope)
        is Effect.CreatedSomewhere -> UnknownMet(UnknownReason.LOOP, "${effect.shape} from { ... } inside a `for each`", scope)
        Effect.DeletedSomewhere -> UnknownMet(UnknownReason.LOOP, "a delete inside a `for each`", scope)
        is Effect.Written, is Effect.Created, is Effect.Deleted -> null
    }
}

/**
 * The translation of a rule's body: one case for each body form of `compiler/src/main/kotlin/velle/Ast.kt`
 * (`BodyItem`), as `RuleFiring.execute` runs them, with no judgement about what a rule is. Every value, target, and
 * `from` block is translated in the state before the body, since the runtime reads them all before it applies any.
 * What each form does to the state after is the case for it below, and [StateAfterTheBody] reads that state
 * (`wiki/Normative/checks.md` V2 and V10 say what the proofs built on it ask).
 */
class BodyTranslation(
    private val model: Model,
    private val formulas: FormulaManager,
    /**
     * Answers whether some formulas can never hold together, for the question a state after a body asks of its own
     * ([StateAfterTheBody]); null when no such question is asked, and the state after then knows less.
     */
    private val neverHolds: ((List<BooleanFormula>) -> Boolean)? = null,
) {
    private val integers = formulas.integerFormulaManager
    private val booleans = formulas.booleanFormulaManager

    /** [rule]'s body for one subject of the base shape [base], read in [scope], the scope `RuleFiring` reads it in. */
    fun of(rule: RuleDecl, base: String, scope: String): TranslatedBody {
        val before = ExpressionTranslation(model, formulas)
        val subject = before.subject(base)
        val step = stepFrom(before, Place(scope, subject), rule.body, namePrefix = "", asking = neverHolds)
        val subjectDeleted = subjectDeleted(step.effects, subject, step.after, Place(scope, subject))
        val created = step.created.map { record -> record.term }
        return TranslatedBody(model, rule, scope, subject, before, step.after, step.effects, step.succeeded, subjectDeleted) {
            distinctness(created, before.records + step.after.records)
        }
    }

    /**
     * The body [items] run for the record at [subjectPlace] from the state [before] reads, which may itself be the
     * state after an earlier body: several bodies in a row are the steps of one transaction. [namePrefix] keeps the
     * names this step declares apart from every other step's.
     */
    fun stepFrom(
        before: ExpressionTranslation,
        subjectPlace: Place,
        items: List<BodyItem>,
        namePrefix: String,
        asking: ((List<BooleanFormula>) -> Boolean)? = null,
    ): TranslatedStep {
        val walk = Walk(before, subjectPlace, namePrefix)
        walk.items(items, insideLoop = false)
        return stepOf(before, walk.effects, walk.created, walk.succeeded, namePrefix, asking)
    }

    /**
     * An act's own commit as a step from the state [before] reads: one new record of [act], with every stored field
     * a value the request gives, which the solver may choose within the field's type.
     */
    fun actCommitFrom(before: ExpressionTranslation, act: String, namePrefix: String): TranslatedStep {
        val term = RecordTerm(booleans.makeTrue(), integers.makeVariable("${namePrefix}act"), act)
        val givenByTheRequest = model.membersOf(act).values
            .filter { member -> member.stored && !member.timestamp }
            .associate { member -> member.name to before.storedFieldAsItIs(term, member) }
        val record = CreatedRecord(term, act, givenByTheRequest, act)
        return stepOf(before, listOf(Effect.Created(record)), listOf(record), emptyList(), namePrefix, asking = null)
    }

    private fun stepOf(
        before: ExpressionTranslation,
        effects: List<Effect>,
        created: List<CreatedRecord>,
        succeeded: List<BooleanFormula>,
        namePrefix: String,
        asking: ((List<BooleanFormula>) -> Boolean)?,
    ): TranslatedStep {
        // the question of the records not named is asked only from the state as it is: a later step's effects are written in terms of an earlier state
        val otherRecords = asking?.takeIf { !before.readsAStateAfter }?.let { neverHolds -> OtherRecords(neverHolds, namePrefix) }
        val state = StateAfterTheBody(model, formulas, before, effects, created, otherRecords)
        val after = ExpressionTranslation(model, formulas, stateAfter = state, clockOf = before, namePrefix = "${namePrefix}after!")
        state.after = after
        return TranslatedStep(before, after, effects, created, succeeded)
    }

    private fun subjectDeleted(effects: List<Effect>, subject: RecordTerm, after: ExpressionTranslation, place: Place): BooleanFormula {
        val subjectShape = after.shapeOf(subject)
        val each = effects.mapNotNull { effect ->
            when (effect) {
                is Effect.Deleted -> if (effect.shape == subjectShape) integers.equal(effect.target.id, subject.id) else null
                Effect.DeletedSomewhere -> (after.freshValue(UnknownReason.LOOP, "a delete inside a `for each`", place, VType.Bool) as BooleanTerm).value
                else -> null
            }
        }
        return if (each.isEmpty()) booleans.makeFalse() else booleans.or(each)
    }

    /** Each created record is a record of its own, different from each other and from every record read. */
    private fun distinctness(created: List<RecordTerm>, read: List<RecordTerm>): List<BooleanFormula> {
        val createdIds = created.map { record -> record.id }.toSet()
        val readIds = read.map { record -> record.id }.filter { id -> id !in createdIds }.distinct()
        val apart = created.flatMap { record -> readIds.map { id -> booleans.not(integers.equal(record.id, id)) } }
        val eachOther = created.indices.flatMap { first -> (first + 1 until created.size).map { second -> booleans.not(integers.equal(created[first].id, created[second].id)) } }
        return apart + eachOther
    }

    /** The walk over one body, gathering its effects in the order the commit applies them. */
    private inner class Walk(private val before: ExpressionTranslation, private val subjectPlace: Place, private val namePrefix: String) {
        val effects = mutableListOf<Effect>()
        val created = mutableListOf<CreatedRecord>()
        val succeeded = mutableListOf<BooleanFormula>()

        /** One level of a body, in the order `orderedItems` gives, as `RuleFiring.execute` runs it. */
        fun items(items: List<BodyItem>, insideLoop: Boolean) {
            for (item in orderedItems(items)) item(item, insideLoop)
        }

        /** One case per body form, with no `else`, so a form added to `Ast.kt` later does not compile until it has one. */
        private fun item(item: BodyItem, insideLoop: Boolean) = when (item) {
            is Assignment -> if (insideLoop) writtenSomewhere(item, UnknownReason.LOOP) else assignment(item)
            is Creation -> if (insideLoop) effects += Effect.CreatedSomewhere(item.shape) else creation(item)
            is ForEach -> items(item.body, insideLoop = true)
            is DeleteStmt -> if (insideLoop) effects += Effect.DeletedSomewhere else deletion(item)
            ThenMarker -> Unit
        }

        private fun writtenSomewhere(assignment: Assignment, reason: UnknownReason) {
            val field = assignment.target.segs.lastOrNull()?.name ?: assignment.target.root
            effects += Effect.WrittenSomewhere(field, Printer.assignmentTarget(assignment), reason)
        }

        /** `target = value`: a plain path writes one record's field; a filtered left side or a path through a collection writes records the translation cannot name. */
        private fun assignment(assignment: Assignment) {
            if (assignment.filter != null) return writtenSomewhere(assignment, UnknownReason.WRITE_THROUGH_COLLECTION)
            val target = assignment.target
            val field = target.segs.lastOrNull()?.name ?: target.root
            val record = if (target.segs.isEmpty()) subjectPlace.record
            else before.translate(PathExpr(target.root, target.segs.dropLast(1)), subjectPlace)
            val shape = (record as? RecordTerm)?.let { written -> before.shapeOf(written) }
            val declared = shape?.let { writtenShape -> model.membersOf(writtenShape)[field] }
            if (record !is RecordTerm || declared == null) return writtenSomewhere(assignment, UnknownReason.WRITE_THROUGH_COLLECTION)
            succeeded += record.present
            val value = before.storedAs(assignment.value, subjectPlace, declared.type)
            effects += Effect.Written(record, shape, field, value, Printer.assignmentTarget(assignment))
        }

        /** `Shape from { ... }` or `Shape for x`: one new record, each given field the value translated before the body. */
        private fun creation(creation: Creation) {
            val declaration = model.shapes[creation.shape] ?: return run { effects += Effect.CreatedSomewhere(creation.shape) }
            val term = RecordTerm(booleans.makeTrue(), integers.makeVariable("${namePrefix}created!${created.size}"), creation.shape)
            val fields = linkedMapOf<String, Term?>()
            creation.forExpr?.let { forExpr -> forField(creation, forExpr)?.let { (name, reference) -> fields[name] = reference } }
            for (given in creation.fields) {
                val type = model.membersOf(creation.shape)[given.name]?.type
                fields[given.name] = type?.let { fieldType -> before.storedAs(given.value, subjectPlace, fieldType) }
            }
            for (field in declaration.members.filterIsInstance<StoredProp>()) {
                if (field.name !in fields) startingValue(creation.shape, field, term)?.let { value -> fields[field.name] = value }
                val given = fields[field.name]
                // a required field given an absent value fails the firing (`RuleFiring.checkRequiredPresent`)
                if (given != null && !field.takesAbsence()) succeeded += given.present
            }
            val record = CreatedRecord(term, creation.shape, fields, creation.shape)
            created += record
            effects += Effect.Created(record)
        }

        /**
         * A field's `initially` when it reads no record, such as `today`, `now`, or a constant: `CommitProcessor` computes
         * it on the new record, and the clock is the commit's. Null for one that reads a record, which the translation
         * does not compute, and for `randomUUID`.
         */
        private fun startingValue(shape: String, field: StoredProp, record: RecordTerm): Term? {
            val initially = field.initially ?: return null
            if (initially == PathExpr("randomUUID")) return null
            val reads = runCatching { velle.ReadSummary().also { summary -> model.collectExpr(initially, shape, summary) } }.getOrNull() ?: return null
            if (reads.opaque || reads.fields.isNotEmpty() || reads.existsShapes.isNotEmpty() || reads.collShapes.isNotEmpty() || reads.collFields.isNotEmpty()) return null
            val type = model.membersOf(shape)[field.name]?.type ?: return null
            return before.translate(initially, Place(shape, record)).takeIf { value -> before.holdsAsWritten(value, type) }
        }

        /** The one reference field of the created shape whose type takes the `for` target's shape, as `RuleFiring.forField` finds it. */
        private fun forField(creation: Creation, forExpr: velle.Expr): Pair<String, Term>? {
            val reference = before.translate(forExpr, subjectPlace) as? RecordTerm ?: return null
            val targetShape = before.shapeOf(reference) ?: return null
            val matched = model.shapes.getValue(creation.shape).members.filterIsInstance<StoredProp>()
                .filter { field -> (field.type as? RelType)?.let { type -> !type.many && model.typeAccepts(type.shape, targetShape) } == true }
            return matched.singleOrNull()?.let { field -> field.name to reference }
        }

        /** `delete this`, or `delete <path>` to one record; the body succeeds only when that record is present. */
        private fun deletion(deletion: DeleteStmt) {
            val target = deletion.target
            val record = if (target.root == "this" && target.segs.isEmpty()) subjectPlace.record else before.translate(target, subjectPlace)
            val shape = (record as? RecordTerm)?.let { deleted -> before.shapeOf(deleted) }
            if (record !is RecordTerm || shape == null) return run { effects += Effect.DeletedSomewhere }
            succeeded += record.present
            effects += Effect.Deleted(record, shape)
        }
    }
}

/**
 * The state after a rule's body, read in terms of the state before it ([before]) and the body's [effects]. A stored
 * field is its value
 * before, then each write that may reach it in order; a marked form is its value before when the body touches
 * nothing it reads, or, for an `exists`, a `count`, or the emptiness of an inverse collection that the body only adds
 * records to, its value before together with the created records that meet it. A `count` or a `sum` the body changes
 * in any other way is followed record by record when the solver proves that no record but the ones named can change
 * its place in the collection ([followed]); anything else is a fresh unknown.
 */
class StateAfterTheBody(
    private val model: Model,
    private val formulas: FormulaManager,
    private val before: ExpressionTranslation,
    private val effects: List<Effect>,
    private val created: List<CreatedRecord>,
    /** How the question of the records not named is asked; null when it is not asked. */
    private val otherRecords: OtherRecords? = null,
) : StateAfter {
    private val integers = formulas.integerFormulaManager
    private val booleans = formulas.booleanFormulaManager
    private val rationals = formulas.rationalFormulaManager

    /** The translation that reads the state after the body; set once it is made, since it reads through this. */
    lateinit var after: ExpressionTranslation

    private val touches = BodyTouches(model, effects)
    private val createdByNumber = created.associateBy { record -> record.term.id }

    override fun storedField(record: RecordTerm, declared: velle.MemberInfo): Term {
        val owner = after.shapeOf(record) ?: declared.owner
        val place = Place(owner, record)
        val createdRecord = createdByNumber[record.id]
        var term = if (createdRecord != null) createdField(createdRecord, declared, place) else before.storedFieldInThisState(record, declared)
        for (effect in effects) term = afterEffect(effect, term, record, owner, declared, place)
        val advancesOnWrite = declared.timestamp && model.updateTimestampsOf(owner).any { timestamp -> timestamp.name == declared.name }
        if (advancesOnWrite && createdRecord == null && touches.writesAnyFieldOf(owner)) term = advancedTimestamp(term, record, owner, declared, place)
        return term
    }

    /**
     * An `on update` timestamp of a record the body writes: `CommitProcessor` sets it to the commit's `now`, the clock
     * the condition reads. A write the translation does not place, inside a `for each`, may or may not reach the record.
     */
    private fun advancedTimestamp(term: Term, record: RecordTerm, owner: String, declared: velle.MemberInfo, place: Place): Term {
        val now = before.translate(NowLit, place)
        val reached = effects.mapNotNull { effect ->
            when (effect) {
                is Effect.Written -> if (effect.shape == owner) integers.equal(effect.target.id, record.id) else null
                is Effect.WrittenSomewhere -> touchedHere(effect.reason, effect.printed, place)
                else -> null
            }
        }
        if (reached.isEmpty()) return term
        return after.choice(booleans.or(reached), now, term, PathExpr(declared.name), place)
    }

    private fun createdField(record: CreatedRecord, declared: velle.MemberInfo, place: Place): Term {
        if (declared.name in record.fields) {
            return record.fields[declared.name] ?: fresh(UnknownReason.VALUE_READ_AS_FIELD_TYPE, "${record.shape}.${declared.name}", place, declared.type)
        }
        val field = model.shapes[record.shape]?.members?.filterIsInstance<StoredProp>()?.find { stored -> stored.name == declared.name }
        // every timestamp of a new record starts at the commit's `now` (`CommitProcessor`), the clock the condition reads
        if (declared.timestamp) return before.translate(NowLit, place)
        if (field == null || field.initially != null) {
            return fresh(UnknownReason.STARTING_VALUE, "${record.shape}.${declared.name}", place, declared.type)
        }
        return AbsentTerm(booleans.makeFalse())
    }

    private fun afterEffect(effect: Effect, term: Term, record: RecordTerm, owner: String, declared: velle.MemberInfo, place: Place): Term = when (effect) {
        is Effect.Written ->
            if (effect.field != declared.name || effect.shape != owner) term
            else after.choice(integers.equal(effect.target.id, record.id), effect.value ?: fresh(UnknownReason.VALUE_READ_AS_FIELD_TYPE, effect.printed, place, declared.type), term, PathExpr(declared.name), place)
        is Effect.WrittenSomewhere ->
            if (effect.field != declared.name) term
            else after.choice(touchedHere(effect.reason, effect.printed, place), fresh(effect.reason, effect.printed, place, declared.type), term, PathExpr(declared.name), place)
        is Effect.Deleted -> {
            val pointedAway = absentWhereItPointedAt(term, declared, effect, place)
            if (effect.shape != owner) pointedAway
            else after.choice(integers.equal(effect.target.id, record.id), fresh(UnknownReason.DELETED_RECORD, "${declared.owner}.${declared.name}", place, declared.type), pointedAway, PathExpr(declared.name), place)
        }
        Effect.DeletedSomewhere ->
            after.choice(touchedHere(UnknownReason.LOOP, "a delete inside a `for each`", place), fresh(UnknownReason.LOOP, "${declared.owner}.${declared.name}", place, declared.type), term, PathExpr(declared.name), place)
        is Effect.Created, is Effect.CreatedSomewhere -> term
    }

    /**
     * A reference to the record [deleted] deletes reads as absent afterwards (`WorkingSet.normalizeRead`): a stored
     * reference whose type may hold a record of the deleted shape is absent when it held that record.
     */
    private fun absentWhereItPointedAt(term: Term, declared: velle.MemberInfo, deleted: Effect.Deleted, place: Place): Term {
        if (term !is RecordTerm) return term
        val pointedShape = declared.type.instanceShape() ?: return term
        if (!model.typeAccepts(pointedShape, deleted.shape)) return term
        val heldTheDeleted = booleans.and(term.present, integers.equal(term.id, deleted.target.id))
        return after.choice(heldTheDeleted, AbsentTerm(booleans.makeFalse()), term, PathExpr(declared.name), place)
    }

    /** Whether the record at [place] is one an effect the translation does not follow reaches: a fresh unknown of its own. */
    private fun touchedHere(reason: UnknownReason, printed: String, place: Place): BooleanFormula =
        (after.freshValue(reason, "whether $printed reaches it", place, VType.Bool) as BooleanTerm).value

    private fun fresh(reason: UnknownReason, printed: String, place: Place, type: VType): Term = after.freshValue(reason, printed, place, type)

    override fun markedForm(reason: UnknownReason, expression: velle.Expr, printed: String, place: Place, type: VType?): Term? {
        if (leftAsItWas(expression, place)) return markedFormBefore(reason, expression, place, type)
        val collection = CollectionRead.of(model, after, expression, place) ?: return null
        return changed(Changed(collection, collection.form, expression, printed, place)) { markedFormBefore(reason, expression, place, type) }
    }

    override fun count(collection: CollectionRead, expression: velle.Expr, printed: String, place: Place): NumberTerm? {
        if (leftAsItWas(expression, place)) return countBefore(collection, expression, printed, place)
        return changed(Changed(collection, CollectionForm.HOW_MANY, expression, printed, place)) { countBefore(collection, expression, printed, place) } as? NumberTerm
    }

    /**
     * How many records [collection] held before the body, read to work out how many it holds after. No record is
     * named for a collection first counted this way (`ExpressionTranslation.namingNoRecordHeld`): it may be read on a
     * record the body creates, which nothing pointed at before, and the question reads the state after, where the
     * record named may have left the collection.
     */
    private fun countBefore(collection: CollectionRead, expression: velle.Expr, printed: String, place: Place): NumberTerm? =
        before.namingNoRecordHeld { before.countOf(collection, expression, printed, place) }

    /** What the marked form [expression] was at [place] before the body, read as [countBefore] reads a count. */
    private fun markedFormBefore(reason: UnknownReason, expression: velle.Expr, place: Place, type: VType?): Term =
        before.namingNoRecordHeld { before.markedFormInThisState(reason, expression, place, type) }

    /** Whether [expression] at [place] reads what it read before the body: the body touches nothing it reads, and it is read on no record the body creates. */
    private fun leftAsItWas(expression: velle.Expr, place: Place): Boolean =
        !readOnACreatedRecord(place) && touches.leavesUnchanged(expression, place.scope)

    /** A record the body creates has no value before, so what is read on it is never the value before the body. */
    private fun readOnACreatedRecord(place: Place): Boolean = place.record.id in createdByNumber || place.thisRecord.id in createdByNumber

    /** A collection the body changes, read as [form] by [expression] at [place]. */
    private class Changed(val collection: CollectionRead, val form: CollectionForm, val expression: velle.Expr, val printed: String, val place: Place)

    /**
     * What a collection the body changes is afterwards, from [valueBefore], in the order of what is known most
     * exactly: a collection the body only adds to is its value before and the created records that meet it; one whose
     * other records the solver proves keep their place is followed record by record; one the body only takes from is
     * at most what it was. Null for anything else.
     */
    private fun changed(read: Changed, valueBefore: () -> Term?): Term? {
        val collection = read.collection
        val aboutACreatedRecord = collection.about?.id?.let { id -> id in createdByNumber } == true
        if (aboutACreatedRecord || touches.onlyAddsTo(collection)) {
            val meets = created.filter { record -> collection.mayHold(record.shape) }.map { record -> record.term }
            // a record the body creates had no record pointing at it before, and only the body's own creations can point at it now
            val start = if (aboutACreatedRecord) noneBefore(read.form) else valueBefore() ?: return null
            return combined(collection, read.form, start, meets, read.place)
        }
        if (readOnACreatedRecord(read.place)) return null
        followed(read, valueBefore)?.let { exact -> return exact }
        if (!touches.onlyTakesFrom(collection)) return null
        return shrunk(read.form, valueBefore() ?: return null, read.expression, read.printed, read.place)
    }

    /**
     * A `count` or a `sum` followed record by record. The solver is first asked a question of its own: can a record
     * that is none of the records named be one of the collection's records before the body and not after, or after
     * and not before, or, for a sum, add another amount? When it proves none can, the value after is the value
     * before, less each record named that left and plus each that joined, a record named twice counted once. Null
     * when the question is not asked, is not proven, or the body changes records the translation cannot name.
     */
    private fun followed(read: Changed, valueBefore: () -> Term?): Term? {
        val asking = otherRecords ?: return null
        val collection = read.collection
        if (read.form != CollectionForm.HOW_MANY && read.form != CollectionForm.SUM) return null
        if (effects.any { effect -> effect == Effect.DeletedSomewhere || (effect is Effect.CreatedSomewhere && touches.related(collection.range, effect.shape)) }) return null
        val named = recordsNamedThatMayBeIn(collection)
        if (!asking.keepTheirPlace(OtherRecordsAsked(model, formulas, before, effects, created, collection, named, summed = read.form == CollectionForm.SUM))) return null
        val start = valueBefore() as? NumberTerm ?: return null
        val total = totalAfter(read, start, named) ?: return null
        if (read.form == CollectionForm.HOW_MANY) after.facts += rationals.greaterOrEquals(total, rationals.makeNumber(0L))
        return NumberTerm(start.present, total)
    }

    /** Every record either state names, the body creates, writes to, or deletes, that the declarations let be one of [collection]'s records. */
    private fun recordsNamedThatMayBeIn(collection: CollectionRead): List<RecordTerm> {
        val ofTheEffects = effects.mapNotNull { effect ->
            when (effect) {
                is Effect.Written -> effect.target
                is Effect.Deleted -> effect.target
                is Effect.Created -> RecordTerm(effect.record.term.present, effect.record.term.id, effect.record.shape)
                else -> null
            }
        }
        return (ofTheEffects + before.records + after.records)
            .distinctBy { record -> record.id to after.shapeOf(record) }
            .filter { record -> after.shapeOf(record)?.let { shape -> collection.mayHold(shape) } == true }
    }

    /** The value before, less what each record named that was one of the records added, plus what each that is one now adds. */
    private fun totalAfter(read: Changed, start: NumberTerm, named: List<RecordTerm>): RationalFormula? {
        val collection = read.collection
        val wasOne = named.map { record -> NamedMember(record, after.shapeOf(record)!!, wasOneBefore(collection, record)) }
        val isOne = named.map { record -> NamedMember(record, after.shapeOf(record)!!, isOneAfter(collection, record)) }
        val membersNamed = MembersNamed(formulas)
        if (read.form == CollectionForm.HOW_MANY) {
            return rationals.add(rationals.subtract(start.value, membersNamed.howMany(wasOne)), membersNamed.howMany(isOne))
        }
        val amountsBefore = named.associate { record -> record.id to (collection.amountIn(before, record) ?: return null) }
        val amountsAfter = named.associate { record -> record.id to (collection.amountIn(after, record) ?: return null) }
        val left = membersNamed.total(wasOne) { member -> amountOrFailure(amountsBefore.getValue(member.record.id), read.place) }
        val joined = membersNamed.total(isOne) { member -> amountOrFailure(amountsAfter.getValue(member.record.id), read.place) }
        return rationals.add(rationals.subtract(start.value, left), joined)
    }

    private fun wasOneBefore(collection: CollectionRead, record: RecordTerm): BooleanFormula =
        if (record.id in createdByNumber) booleans.makeFalse() else booleans.and(record.present, collection.holdsIn(before, record))

    private fun isOneAfter(collection: CollectionRead, record: RecordTerm): BooleanFormula =
        booleans.and(record.present, booleans.not(deletedByTheBody(record)), collection.holdsIn(after, record))

    private fun deletedByTheBody(record: RecordTerm): BooleanFormula {
        val shape = after.shapeOf(record)
        val deletes = effects.filterIsInstance<Effect.Deleted>().filter { deleted -> deleted.shape == shape }
            .map { deleted -> integers.equal(deleted.target.id, record.id) }
        return if (deletes.isEmpty()) booleans.makeFalse() else booleans.or(deletes)
    }

    /**
     * A collection the body only takes records out of: each record of it after was one of it before, and it changes
     * only when a deleted record was one of its records before, or is the record it is read on. `exists` after holds
     * only when it held before, `is empty` holds when it held before, and a `count` after is between zero and the
     * count before; each is the value before when nothing it holds was deleted. Beyond that it is a fresh unknown.
     */
    private fun shrunk(form: CollectionForm, beforeValue: Term, expression: velle.Expr, printed: String, place: Place): Term? {
        val mayChange = deletionReaches(expression, place) ?: return null
        val afterValue = after.freshValue(UnknownReason.CHANGED_BY_THE_BODY, "$printed, after a delete", place, if (form == CollectionForm.HOW_MANY) VType.Num("integer") else VType.Bool)
        return when (form) {
            CollectionForm.ANY -> (beforeValue as? BooleanTerm)?.let { value ->
                BooleanTerm(value.present, booleans.and(value.value, booleans.or(booleans.not(mayChange), (afterValue as BooleanTerm).value)))
            }
            CollectionForm.NONE -> (beforeValue as? BooleanTerm)?.let { value ->
                BooleanTerm(value.present, booleans.or(value.value, booleans.and(mayChange, (afterValue as BooleanTerm).value)))
            }
            CollectionForm.HOW_MANY -> (beforeValue as? NumberTerm)?.let { value ->
                val count = (afterValue as NumberTerm).value
                after.facts += rationals.greaterOrEquals(count, rationals.makeNumber(0L))
                after.facts += rationals.lessOrEquals(count, value.value)
                after.facts += booleans.implication(booleans.not(mayChange), rationals.equal(count, value.value))
                NumberTerm(value.present, count)
            }
            CollectionForm.SUM -> null
        }
    }

    /**
     * Whether a delete of the body may take a record out of the collection [expression] reads at [place]: a deleted
     * record was one of its records before, or is the record the collection is read on. Null when the collection
     * cannot be read in the state before.
     */
    private fun deletionReaches(expression: velle.Expr, place: Place): BooleanFormula? {
        if (effects.any { effect -> effect == Effect.DeletedSomewhere }) return booleans.makeTrue()
        val beforeCollection = CollectionRead.of(model, before, expression, place) ?: return null
        val reaches = effects.filterIsInstance<Effect.Deleted>().map { deleted ->
            val wasOne = if (beforeCollection.mayHold(deleted.shape)) beforeCollection.holds(deleted.target) else booleans.makeFalse()
            val isTheRecordReadOn = beforeCollection.about?.let { about -> booleans.and(about.present, integers.equal(about.id, deleted.target.id)) } ?: booleans.makeFalse()
            booleans.or(wasOne, isTheRecordReadOn)
        }
        return if (reaches.isEmpty()) booleans.makeFalse() else booleans.or(reaches)
    }

    private fun noneBefore(form: CollectionForm): Term = when (form) {
        CollectionForm.ANY -> BooleanTerm(booleans.makeTrue(), booleans.makeFalse())
        CollectionForm.NONE -> BooleanTerm(booleans.makeTrue(), booleans.makeTrue())
        CollectionForm.HOW_MANY, CollectionForm.SUM -> NumberTerm(booleans.makeTrue(), rationals.makeNumber(0L))
    }

    private fun combined(collection: CollectionRead, form: CollectionForm, beforeValue: Term, createdRecords: List<RecordTerm>, place: Place): Term? {
        val meets = createdRecords.map { record -> collection.holds(record) }
        val anyMeets = if (meets.isEmpty()) booleans.makeFalse() else booleans.or(meets)
        return when (form) {
            CollectionForm.ANY -> (beforeValue as? BooleanTerm)?.let { value -> BooleanTerm(value.present, booleans.or(value.value, anyMeets)) }
            CollectionForm.NONE -> (beforeValue as? BooleanTerm)?.let { value -> BooleanTerm(value.present, booleans.and(value.value, booleans.not(anyMeets))) }
            CollectionForm.HOW_MANY -> (beforeValue as? NumberTerm)?.let { value ->
                val one = rationals.makeNumber(1L)
                val zero = rationals.makeNumber(0L)
                val added = meets.fold(value.value) { total, holds -> rationals.add(total, booleans.ifThenElse(holds, one, zero)) }
                NumberTerm(value.present, added)
            }
            CollectionForm.SUM -> (beforeValue as? NumberTerm)?.let { value -> grownSum(collection, value, createdRecords, place) }
        }
    }

    /**
     * A sum the body only adds records to: the sum before, and the amount of each created record that is one of the
     * collection's records. The runtime fails on a record whose amount is absent (`evalAgg`), so such an amount is a
     * fresh unknown, which no proof can rest on.
     */
    private fun grownSum(collection: CollectionRead, beforeValue: NumberTerm, createdRecords: List<RecordTerm>, place: Place): Term? {
        val zero = rationals.makeNumber(0L)
        var total = beforeValue.value
        for (record in createdRecords) {
            val amount = collection.amountOf(record) ?: return null
            total = rationals.add(total, booleans.ifThenElse(collection.holds(record), amountOrFailure(amount, place), zero))
        }
        return NumberTerm(beforeValue.present, total)
    }

    /** The amount of a record, or, where it may be absent, a fresh unknown for the failure the runtime gives. */
    private fun amountOrFailure(amount: NumberTerm, place: Place): RationalFormula {
        if (booleans.isTrue(amount.present)) return amount.value
        val failing = (after.freshValue(UnknownReason.FAILS_AT_RUN_TIME, "a sum over a record with no amount", place, VType.Num("decimal")) as NumberTerm).value
        return booleans.ifThenElse(amount.present, amount.value, failing)
    }
}

/**
 * The question a state after a body asks of the records it does not name, for one collection: [before] and [effects]
 * are the state before the body and what the body does, [named] the records named that may be among the collection's,
 * and [summed] whether the amount each record adds is asked of too.
 */
class OtherRecordsAsked(
    val model: Model,
    val formulas: FormulaManager,
    val before: ExpressionTranslation,
    val effects: List<Effect>,
    val created: List<CreatedRecord>,
    val collection: CollectionRead,
    val named: List<RecordTerm>,
    val summed: Boolean,
)

/**
 * Asks the solver whether a record that is none of the records named can change its place in a collection when a
 * body runs. The record asked of is any record at all of a shape the collection can hold: it was there before the
 * body, it is none of the records named that are there, and the body does not delete it. It is read in two states of
 * its own, a state before in which the solver may choose every value and the state the body's effects leave of that
 * one, so nothing the asking question read is assumed of it. Proven means every such record is one of the
 * collection's records after the body exactly when it was before, and adds the same amount to a sum. That holds of
 * every state the body can run from, so the question that asked may rest on it.
 */
class OtherRecords(private val neverHolds: (List<BooleanFormula>) -> Boolean, private val namePrefix: String) {
    private var asked = 0

    fun keepTheirPlace(question: OtherRecordsAsked): Boolean =
        question.collection.shapesOfItsRecords().all { shape -> keepsItsPlace(question, shape) }

    private fun keepsItsPlace(question: OtherRecordsAsked, shape: String): Boolean {
        val name = "${namePrefix}other!${asked++}!"
        val booleans = question.formulas.booleanFormulaManager
        val integers = question.formulas.integerFormulaManager
        val stateBefore = ExpressionTranslation(question.model, question.formulas, clockOf = question.before, namePrefix = name)
        val effectsOnIt = StateAfterTheBody(question.model, question.formulas, stateBefore, question.effects, question.created)
        val stateAfter = ExpressionTranslation(question.model, question.formulas, stateAfter = effectsOnIt, clockOf = question.before, namePrefix = "${name}after!")
        effectsOnIt.after = stateAfter
        val other = RecordTerm(booleans.makeTrue(), integers.makeVariable("${name}record"), shape)
        val noneOfTheNamed = question.named.filter { record -> stateBefore.shapeOf(record) == shape }
            .map { record -> booleans.implication(record.present, booleans.not(integers.equal(record.id, other.id))) }
        val notDeleted = question.effects.filterIsInstance<Effect.Deleted>().filter { deleted -> deleted.shape == shape }
            .map { deleted -> booleans.not(integers.equal(deleted.target.id, other.id)) }
        val wasOne = question.collection.holdsIn(stateBefore, other)
        val isOne = question.collection.holdsIn(stateAfter, other)
        val changesItsPlace = booleans.not(booleans.equivalence(wasOne, isOne))
        val changes = if (question.summed) booleans.or(changesItsPlace, booleans.and(wasOne, addsAnotherAmount(question, stateBefore, stateAfter, other) ?: return false)) else changesItsPlace
        return neverHolds(noneOfTheNamed + notDeleted + changes + stateBefore.facts + stateAfter.facts)
    }

    /** Whether [other] adds another amount to the sum after the body than before; null when the amount is not a number the translation reads. */
    private fun addsAnotherAmount(question: OtherRecordsAsked, stateBefore: ExpressionTranslation, stateAfter: ExpressionTranslation, other: RecordTerm): BooleanFormula? {
        val booleans = question.formulas.booleanFormulaManager
        val rationals = question.formulas.rationalFormulaManager
        val amountBefore = question.collection.amountIn(stateBefore, other) ?: return null
        val amountAfter = question.collection.amountIn(stateAfter, other) ?: return null
        val same = booleans.and(booleans.equivalence(amountBefore.present, amountAfter.present), booleans.implication(amountBefore.present, rationals.equal(amountBefore.value, amountAfter.value)))
        return booleans.not(same)
    }
}
