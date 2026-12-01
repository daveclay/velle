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

    /** What always holds of the formulas of both states, and that each created record is a record not read before the body. Read after every formula is written. */
    val facts: List<BooleanFormula> get() {
        val knownMembers = KnownMembers(model, before).facts()
        return before.facts + knownMembers + after.facts + distinctFromEveryRecordRead()
    }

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
class BodyTranslation(private val model: Model, private val formulas: FormulaManager) {
    private val integers = formulas.integerFormulaManager
    private val booleans = formulas.booleanFormulaManager

    /** [rule]'s body for one subject of the base shape [base], read in [scope], the scope `RuleFiring` reads it in. */
    fun of(rule: RuleDecl, base: String, scope: String): TranslatedBody {
        val before = ExpressionTranslation(model, formulas)
        val subject = before.subject(base)
        val step = stepFrom(before, Place(scope, subject), rule.body, namePrefix = "")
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
    fun stepFrom(before: ExpressionTranslation, subjectPlace: Place, items: List<BodyItem>, namePrefix: String): TranslatedStep {
        val walk = Walk(before, subjectPlace, namePrefix)
        walk.items(items, insideLoop = false)
        return stepOf(before, walk.effects, walk.created, walk.succeeded, namePrefix)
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
        return stepOf(before, listOf(Effect.Created(record)), listOf(record), emptyList(), namePrefix)
    }

    private fun stepOf(before: ExpressionTranslation, effects: List<Effect>, created: List<CreatedRecord>, succeeded: List<BooleanFormula>, namePrefix: String): TranslatedStep {
        val state = StateAfterTheBody(model, formulas, before, effects, created)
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
 * records to, its value before together with the created records that meet it; anything else is a fresh unknown.
 */
class StateAfterTheBody(
    private val model: Model,
    formulas: FormulaManager,
    private val before: ExpressionTranslation,
    private val effects: List<Effect>,
    private val created: List<CreatedRecord>,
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
        // a record the body creates has no value before, so what is read on it is never the value before the body
        val readOnACreatedRecord = place.record.id in createdByNumber || place.thisRecord.id in createdByNumber
        if (!readOnACreatedRecord && touches.leavesUnchanged(expression, place.scope)) return before.markedFormInThisState(reason, expression, place, type)
        val collection = CollectionRead.of(model, after, expression, place) ?: return null
        val aboutACreatedRecord = collection.about?.id?.let { id -> id in createdByNumber } == true
        if (!aboutACreatedRecord && !touches.onlyAddsTo(collection)) {
            if (readOnACreatedRecord || !touches.onlyTakesFrom(collection)) return null
            return shrunk(collection.form, before.markedFormInThisState(reason, expression, place, type), expression, printed, place)
        }
        val meets = created.filter { record -> collection.mayHold(record.shape) }.map { record -> record.term }
        // a record the body creates had no record pointing at it before, and only the body's own creations can point at it now
        val beforeValue = if (aboutACreatedRecord) noneBefore(collection.form) else before.markedFormInThisState(reason, expression, place, type)
        return combined(collection, beforeValue, meets, place)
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

    private fun combined(collection: CollectionRead, beforeValue: Term, createdRecords: List<RecordTerm>, place: Place): Term? {
        val meets = createdRecords.map { record -> collection.holds(record) }
        val anyMeets = if (meets.isEmpty()) booleans.makeFalse() else booleans.or(meets)
        return when (collection.form) {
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
            val added = if (booleans.isTrue(amount.present)) amount.value else amountOrFailure(amount, place)
            total = rationals.add(total, booleans.ifThenElse(collection.holds(record), added, zero))
        }
        return NumberTerm(beforeValue.present, total)
    }

    /** The amount of a created record, or, where it may be absent, a fresh unknown for the failure the runtime gives. */
    private fun amountOrFailure(amount: NumberTerm, place: Place): RationalFormula {
        val failing = (after.freshValue(UnknownReason.FAILS_AT_RUN_TIME, "a sum over a record with no amount", place, VType.Num("decimal")) as NumberTerm).value
        return booleans.ifThenElse(amount.present, amount.value, failing)
    }
}
