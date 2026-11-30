package velle.translation

import org.sosy_lab.java_smt.api.BooleanFormula
import velle.AggCall
import velle.Binding
import velle.CollectionExpr
import velle.ExistsExpr
import velle.Expr
import velle.IsExpr
import velle.Model
import velle.PathExpr
import velle.ReadSummary
import velle.RefName
import velle.ShapeForSource

/**
 * Whether a rule's [effects] touch what an expression reads, by the [ReadSummary] of `Model.collectExpr`, the summary
 * the runtime uses to decide which commits can change a condition (`ConditionWatchers.kt`). A summary that could not
 * attribute a read touches everything.
 */
internal class BodyTouches(private val model: Model, private val effects: List<Effect>) {

    /** Whether the body touches nothing [expression] reads at [scope]: no record created or deleted of a shape it ranges over, no field written that it reads. */
    fun leavesUnchanged(expression: Expr, scope: String): Boolean {
        val summary = summaryOf(expression, scope) ?: return false
        return effects.none { effect -> touches(effect, summary) }
    }

    /**
     * Whether the body only adds records to [collection]: the reads of its filter, its reference, and its target are
     * untouched, and every effect on the shape it ranges over is a creation outside a `for each`.
     */
    fun onlyAddsTo(collection: CollectionRead): Boolean {
        if (collection.reads.any { summary -> effects.any { effect -> touches(effect, summary) } }) return false
        return effects.none { effect -> takesFromOrRewrites(effect, collection) }
    }

    /**
     * Whether the body only takes records out of [collection], or leaves it alone: it has no filter and ranges over a
     * whole shape, the body creates no record that may be one of its records, and writes nothing its reference or its
     * target reads. A delete only takes a record away, and a reference to a deleted record reads as absent, which
     * takes away the records that pointed through it.
     */
    fun onlyTakesFrom(collection: CollectionRead): Boolean {
        if (collection.filtered) return false
        if (effects.none { effect -> effect is Effect.Deleted || effect == Effect.DeletedSomewhere }) return false
        return effects.none { effect -> addsToOrRewrites(effect, collection) }
    }

    private fun addsToOrRewrites(effect: Effect, collection: CollectionRead): Boolean = when (effect) {
        is Effect.Created -> collection.mayHold(effect.record.shape)
        is Effect.CreatedSomewhere -> related(collection.range, effect.shape)
        is Effect.Deleted, Effect.DeletedSomewhere -> false
        is Effect.Written, is Effect.WrittenSomewhere -> collection.reads.any { summary -> touches(effect, summary) }
    }

    /** Whether the body writes a field of a record of [shape], which advances that record's `on update` timestamps. */
    fun writesAnyFieldOf(shape: String): Boolean = effects.any { effect ->
        (effect is Effect.Written && effect.shape == shape) || effect is Effect.WrittenSomewhere
    }

    private fun takesFromOrRewrites(effect: Effect, collection: CollectionRead): Boolean = when (effect) {
        is Effect.Created -> false
        is Effect.CreatedSomewhere -> related(collection.range, effect.shape)
        is Effect.Deleted -> related(collection.range, effect.shape)
        Effect.DeletedSomewhere -> true
        is Effect.Written -> effect.field == collection.linkField && related(collection.range, effect.shape)
        is Effect.WrittenSomewhere -> effect.field == collection.linkField
    }

    private fun touches(effect: Effect, summary: ReadSummary): Boolean {
        if (summary.opaque) return true
        val ranged = summary.existsShapes + summary.collShapes
        val fieldsRead = summary.fields + summary.collFields
        return when (effect) {
            is Effect.Created -> ranged.any { name -> related(name, effect.record.shape) }
            is Effect.CreatedSomewhere -> ranged.any { name -> related(name, effect.shape) }
            is Effect.Deleted -> ranged.any { name -> related(name, effect.shape) } || fieldsRead.any { (shape, _) -> related(shape, effect.shape) }
            Effect.DeletedSomewhere -> ranged.isNotEmpty() || fieldsRead.isNotEmpty()
            // a write of any field advances the record's `on update` timestamps, which the summary counts among its other reads
            is Effect.Written -> fieldsRead.any { (shape, field) -> field == effect.field && related(shape, effect.shape) } ||
                summary.collFields.any { (shape, _) -> related(shape, effect.shape) }
            is Effect.WrittenSomewhere -> fieldsRead.any { (_, field) -> field == effect.field } || summary.collFields.isNotEmpty()
        }
    }

    private fun summaryOf(expression: Expr, scope: String): ReadSummary? =
        runCatching { ReadSummary().also { summary -> model.collectExpr(expression, scope, summary) } }.getOrNull()

    /** Whether a record of the shape [shape] can be among the records [name] names, or the reverse. */
    fun related(name: String, shape: String): Boolean =
        name == shape || shape in basesOf(name) || name in basesOf(shape)

    private fun basesOf(name: String): Set<String> =
        if (model.namesShapeOrRefinement(name) || name in model.sharedShapes) model.basesOf(name) else setOf(name)
}

/** What a marked form says of the records of a collection: that there is one, that there is none, or how many. */
enum class CollectionForm { ANY, NONE, HOW_MANY, SUM }

/**
 * A marked form over the records of one shape or refinement, [range], that a created record can join: `exists Shape
 * for x`, `exists (Shape where p)`, `count(...)` of either, and `is empty`, `is not empty`, `exists`, or `count` over
 * an inverse collection. [holds] says whether a created record is one of the records, read in the state after the
 * body. [reads] are the summaries of what decides which existing records are members, and [linkField] the reference
 * field that ties a record to the one the form is read on, so the body can be checked not to change them.
 */
class CollectionRead(
    val form: CollectionForm,
    val range: String,
    val linkField: String?,
    internal val reads: List<ReadSummary>,
    /** The record the collection's records point at through [linkField]; null for a filter over a whole shape. */
    val about: RecordTerm?,
    private val model: Model,
    private val membership: (RecordTerm) -> BooleanFormula,
    /** Whether a `where` or a refinement decides which records of [range] are its records. */
    val filtered: Boolean,
    /** For a `sum`, the amount one record adds, read after the body; null for the other forms. */
    private val amount: ((RecordTerm) -> Term?)? = null,
) {
    /** Whether a record of [shape] can be one of the records, by the declarations alone. */
    fun mayHold(shape: String): Boolean = model.typeAccepts(range, shape)

    fun holds(record: RecordTerm): BooleanFormula = membership(record)

    /** The amount [record] adds to a `sum`; null when it is not a number the translation reads. */
    fun amountOf(record: RecordTerm): NumberTerm? = amount?.invoke(record) as? NumberTerm

    companion object {
        /** The collection [expression] at [place] reads, translated by [after]; null for any other form. */
        fun of(model: Model, after: ExpressionTranslation, expression: Expr, place: Place): CollectionRead? =
            runCatching { Reading(model, after, place).of(expression) }.getOrNull()
    }

    private class Reading(private val model: Model, private val after: ExpressionTranslation, private val place: Place) {
        private val booleans = after.booleans

        fun of(expression: Expr): CollectionRead? = when (expression) {
            is ExistsExpr -> expression.collection?.let { collection -> overCollection(CollectionForm.ANY, collection) }
                ?: expression.shape?.let { shape -> pointingAt(CollectionForm.ANY, shape, expression.forExpr ?: return null, null) }
            is IsExpr -> when (expression.kind) {
                "empty" -> inverse(CollectionForm.NONE, expression.subject, null, null)
                "notEmpty" -> inverse(CollectionForm.ANY, expression.subject, null, null)
                else -> null
            }
            is AggCall -> when {
                expression.name == "count" -> overCollection(CollectionForm.HOW_MANY, expression.collection)
                expression.name == "sum" && expression.field != null -> overCollection(CollectionForm.SUM, expression.collection, expression.field)
                else -> null
            }
            else -> null
        }

        private fun overCollection(form: CollectionForm, collection: CollectionExpr, summed: String? = null): CollectionRead? {
            val binding = collection.bindings.singleOrNull() ?: return null
            if (binding.alias != null) return null
            return when (val source = binding.source) {
                is ShapeForSource -> if (collection.where == null) pointingAt(form, source.shape, source.forExpr, summed) else null
                is PathExpr ->
                    if (source.segs.isEmpty() && model.namesShapeOrRefinement(source.root)) ofShape(form, source.root, collection.where, summed)
                    else inverse(form, source, collection.where, summed)
                else -> null
            }
        }

        /** The amount a record of [scope] adds to a sum of [summed], read after the body. */
        private fun amountReader(scope: String, summed: String?): ((RecordTerm) -> Term?)? =
            summed?.let { field -> { record -> after.translate(PathExpr(field), Place(scope, record)) } }

        /** `(Shape where p)`: a created record of the shape that meets the refinement and `p`, read on it with `this` the record outside. */
        private fun ofShape(form: CollectionForm, range: String, where: Expr?, summed: String?): CollectionRead {
            val elementScope = model.viewScopeOf(range) ?: range
            val reads = listOfNotNull(refinementReads(range), where?.let { condition -> whereReads(condition, elementScope) })
            val filtered = where != null || range in model.refinements
            return CollectionRead(form, range, null, reads, null, model, { record ->
                val filter = where?.let { condition -> after.predicate(condition, Place(elementScope, record, place.thisRecord)) }
                booleans.and(listOfNotNull(inRefinement(range, record), filter))
            }, filtered, amountReader(elementScope, summed))
        }

        /** `exists Shape for x`: a created record of the shape whose one reference field of `x`'s type holds `x`, as `instancesReferencing` reads it. */
        private fun pointingAt(form: CollectionForm, range: String, forExpr: Expr, summed: String?): CollectionRead? {
            val target = after.translate(forExpr, place) as? RecordTerm ?: return null
            val targetShape = after.shapeOf(target) ?: return null
            val field = model.typeMatchedFields(range, targetShape).singleOrNull() ?: return null
            val reads = listOfNotNull(refinementReads(range), exprReads(forExpr, place.scope), fieldRead(range, field))
            return CollectionRead(form, range, field, reads, target, model, { record ->
                booleans.and(listOfNotNull(inRefinement(range, record), target.present, pointsAt(record, field, target)))
            }, range in model.refinements, amountReader(range, summed))
        }

        /** An inverse collection of the record at [place], `quarantines` or `this.quarantines`: the records of its declaring shape whose field holds that record. */
        private fun inverse(form: CollectionForm, path: Expr, where: Expr?, summed: String?): CollectionRead? {
            if (path !is PathExpr) return null
            val (owner, name) = when {
                path.segs.isEmpty() -> place.record to path.root
                path.root == "this" && path.segs.size == 1 -> place.thisRecord to path.segs.single().name
                else -> return null
            }
            val ownerScope = if (owner === place.record) place.scope else after.shapeOf(owner) ?: return null
            val inverse = model.membersOf(ownerScope)[name]?.inverse ?: return null
            if (inverse.many) return null
            val reads = listOfNotNull(fieldRead(inverse.shape, inverse.field), where?.let { condition -> whereReads(condition, inverse.shape) })
            return CollectionRead(form, inverse.shape, inverse.field, reads, owner, model, { record ->
                val filter = where?.let { condition -> after.predicate(condition, Place(inverse.shape, record, place.thisRecord)) }
                booleans.and(listOfNotNull(pointsAt(record, inverse.field, owner), filter))
            }, where != null || inverse.shape in model.refinements, amountReader(inverse.shape, summed))
        }

        private fun pointsAt(record: RecordTerm, field: String, target: RecordTerm): BooleanFormula {
            val held = after.translate(PathExpr(field), Place(record.shape, record)) as? RecordTerm ?: return booleans.makeFalse()
            return booleans.and(held.present, after.integers.equal(held.id, target.id))
        }

        private fun inRefinement(range: String, record: RecordTerm): BooleanFormula? =
            if (range in model.refinements) after.membership(record, RefName(range)) else null

        private fun refinementReads(range: String): ReadSummary? = if (range in model.refinements) model.summaryOfRefExpr(RefName(range)) else null

        private fun whereReads(where: Expr, elementScope: String): ReadSummary =
            ReadSummary().also { summary -> model.collectExpr(where, elementScope, summary, root = after.shapeOf(place.thisRecord) ?: place.scope) }

        private fun exprReads(expression: Expr, scope: String): ReadSummary = ReadSummary().also { summary -> model.collectExpr(expression, scope, summary) }

        private fun fieldRead(shape: String, field: String): ReadSummary =
            ReadSummary().also { summary -> (if (model.namesShapeOrRefinement(shape)) model.basesOf(shape) else setOf(shape)).forEach { base -> summary.fields += base to field } }
    }
}

/**
 * What the records a translation names say of the collections it reads: a record that is there, of the collection's
 * shape, and meets its filter is one of its records, so the collection is not empty and its count is at least one.
 * Stated for every `exists`, `count`, and emptiness test the translation read and every record it named; a record
 * left out is one the solver knows less of, which can only make a proof fail, never make a wrong one.
 */
internal class KnownMembers(private val model: Model, private val translation: ExpressionTranslation) {
    private val booleans = translation.booleans

    fun facts(): List<BooleanFormula> {
        val reads = translation.markedReads.toList()
        val records = translation.records.toList().distinctBy { record -> record.id to record.shape }
        return reads.flatMap { read -> factsOf(read, records) }
    }

    private fun factsOf(read: MarkedRead, records: List<RecordTerm>): List<BooleanFormula> {
        val collection = CollectionRead.of(model, translation, read.expression, read.place) ?: return emptyList()
        if (collection.form == CollectionForm.SUM) return emptyList()
        val value = translation.unknownOf(read.reason, read.expression, read.place, read.type)
        val notEmpty = notEmpty(collection.form, value) ?: return emptyList()
        return records
            .filter { record -> translation.shapeOf(record)?.let { shape -> collection.mayHold(shape) } == true }
            .map { record -> booleans.implication(booleans.and(record.present, collection.holds(record)), notEmpty) }
    }

    private fun notEmpty(form: CollectionForm, value: Term): BooleanFormula? = when (form) {
        CollectionForm.ANY -> (value as? BooleanTerm)?.let { term -> booleans.and(term.present, term.value) }
        CollectionForm.NONE -> (value as? BooleanTerm)?.let { term -> booleans.not(term.value) }
        CollectionForm.HOW_MANY -> (value as? NumberTerm)?.let { term -> translation.atLeastOne(term) }
        CollectionForm.SUM -> null
    }
}
