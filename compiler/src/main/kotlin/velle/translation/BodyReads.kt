package velle.translation

import org.sosy_lab.java_smt.api.BooleanFormula
import org.sosy_lab.java_smt.api.NumeralFormula.IntegerFormula
import org.sosy_lab.java_smt.api.NumeralFormula.RationalFormula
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
 * What tells one collection from another, whatever is read of it: [key] says which records it ranges over and how
 * they are picked, and [parameters] are the records the picking reads from outside, the record pointed at and the
 * record `this` names. `exists Payment for this`, `payments is empty`, and `count(payments)` on one record have one
 * name, so the three are read from one count.
 */
data class CollectionName(val key: String, val parameters: List<IntegerFormula>)

/**
 * A marked form over the records of one shape or refinement, [range], that a created record can join: `exists Shape
 * for x`, `exists (Shape where p)`, `count(...)` of either, and `is empty`, `is not empty`, `exists`, or `count` over
 * an inverse collection. [holds] says whether a record is one of the records, read in the state of the translation
 * that made this, and [holdsIn] in any other state, with the same record pointed at and the same `this`. [reads] are
 * the summaries of what decides which existing records are members, and [linkField] the reference field that ties a
 * record to the one the form is read on, so the body can be checked not to change them.
 */
class CollectionRead(
    val form: CollectionForm,
    val range: String,
    val linkField: String?,
    internal val reads: List<ReadSummary>,
    /** The record the collection's records point at through [linkField]; null for a filter over a whole shape. */
    val about: RecordTerm?,
    private val model: Model,
    private val home: ExpressionTranslation,
    private val membershipIn: (ExpressionTranslation, RecordTerm) -> BooleanFormula,
    /** Whether a `where` or a refinement decides which records of [range] are its records. */
    val filtered: Boolean,
    /** For a `sum`, the amount one record adds; null for the other forms. */
    private val amountReadIn: ((ExpressionTranslation, RecordTerm) -> Term?)? = null,
    /** The collection's name; null for a collection the translation cannot tell from another by its records alone. */
    val name: CollectionName? = null,
) {
    /** Whether a record of [shape] can be one of the records, by the declarations alone. */
    fun mayHold(shape: String): Boolean = model.typeAccepts(range, shape)

    fun holds(record: RecordTerm): BooleanFormula = membershipIn(home, record)

    /** Whether [record] is one of the records in the state [state] reads. */
    fun holdsIn(state: ExpressionTranslation, record: RecordTerm): BooleanFormula = membershipIn(state, record)

    /** The amount [record] adds to a `sum`; null when it is not a number the translation reads. */
    fun amountOf(record: RecordTerm): NumberTerm? = amountIn(home, record)

    /** The amount [record] adds to a `sum` in the state [state] reads. */
    fun amountIn(state: ExpressionTranslation, record: RecordTerm): NumberTerm? = amountReadIn?.invoke(state, record) as? NumberTerm

    /** Every shape with records of its own whose records can be among the collection's. */
    fun shapesOfItsRecords(): List<String> {
        val candidates = if (range in model.shapes && range !in model.sharedShapes) listOf(range) else model.basesOf(range).sorted()
        return candidates.filter { shape -> shape in model.shapes && mayHold(shape) }
    }

    companion object {
        /** The collection [expression] at [place] reads, translated by [home]; null for any other form. */
        fun of(model: Model, home: ExpressionTranslation, expression: Expr, place: Place): CollectionRead? =
            runCatching { Reading(model, home, place).of(expression) }.getOrNull()

        /**
         * The records of [shape] that hold [held] through their required reference [field], as `x is held` counts
         * them (`Evaluator.isHeld`). It has the name of `count(Shape for x)`.
         */
        fun holdingThrough(model: Model, home: ExpressionTranslation, shape: String, field: String, held: RecordTerm): CollectionRead =
            CollectionRead(CollectionForm.HOW_MANY, shape, field, listOf(fieldRead(model, shape, field)), held, model, home, { state, record ->
                pointsAt(state, record, field, held)
            }, filtered = false, name = CollectionName("at|$shape|$field||", listOf(held.id)))

        private fun pointsAt(state: ExpressionTranslation, record: RecordTerm, field: String, target: RecordTerm): BooleanFormula {
            val held = state.translate(PathExpr(field), Place(record.shape, record)) as? RecordTerm ?: return state.booleans.makeFalse()
            return state.booleans.and(held.present, state.integers.equal(held.id, target.id))
        }

        private fun fieldRead(model: Model, shape: String, field: String): ReadSummary =
            ReadSummary().also { summary -> (if (model.namesShapeOrRefinement(shape)) model.basesOf(shape) else setOf(shape)).forEach { base -> summary.fields += base to field } }
    }

    private class Reading(private val model: Model, private val home: ExpressionTranslation, private val place: Place) {
        private val booleans = home.booleans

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

        /** The amount a record of [scope] adds to a sum of [summed]. */
        private fun amountReader(scope: String, summed: String?): ((ExpressionTranslation, RecordTerm) -> Term?)? =
            summed?.let { field -> { state, record -> state.translate(PathExpr(field), Place(scope, record)) } }

        /** What the amount a record of [scope] adds to a sum of [summed] reads, so that a body that writes it is seen to change the sum. */
        private fun amountReads(scope: String, summed: String?): ReadSummary? = summed?.let { field -> exprReads(PathExpr(field), scope) }

        /** What a `where` adds to a collection's name: the filter as written, and the shape of the record its `this` names. */
        private fun filterName(where: Expr?): String? {
            if (where == null) return "|"
            val shapeOfThis = home.shapeOf(place.thisRecord) ?: return null
            return "${velle.Printer.expr(where)}|$shapeOfThis"
        }

        private fun filterParameters(where: Expr?): List<IntegerFormula> = if (where == null) emptyList() else listOf(place.thisRecord.id)

        /** `(Shape where p)`: a record of the shape that meets the refinement and `p`, read on it with `this` the record outside. */
        private fun ofShape(form: CollectionForm, range: String, where: Expr?, summed: String?): CollectionRead {
            val elementScope = model.viewScopeOf(range) ?: range
            val reads = listOfNotNull(refinementReads(range), where?.let { condition -> whereReads(condition, elementScope) }, amountReads(elementScope, summed))
            val filtered = where != null || range in model.refinements
            val name = nameOfThoseThatPointAtThis(range, where)
                ?: filterName(where)?.let { filter -> CollectionName("of|$range|$elementScope|$filter", filterParameters(where)) }
            return CollectionRead(form, range, null, reads, null, model, home, { state, record ->
                val filter = where?.let { condition -> state.predicate(condition, Place(elementScope, record, place.thisRecord)) }
                booleans.and(listOfNotNull(inRefinement(state, range, record), filter))
            }, filtered, amountReader(elementScope, summed), name)
        }

        /**
         * The name `(Shape where field == this)` shares with `(Shape for this)`: the two pick the same records when
         * `field` is the shape's one reference field that can hold the record `this` names. Null for any other filter.
         */
        private fun nameOfThoseThatPointAtThis(range: String, where: Expr?): CollectionName? {
            val compared = (where as? velle.Binary)?.takeIf { binary -> binary.op == "==" } ?: return null
            val thisRecord = PathExpr("this")
            val field = when {
                compared.right == thisRecord -> compared.left
                compared.left == thisRecord -> compared.right
                else -> return null
            } as? PathExpr ?: return null
            if (field.segs.isNotEmpty()) return null
            val shapeOfThis = home.shapeOf(place.thisRecord) ?: return null
            if (model.typeMatchedFields(range, shapeOfThis).singleOrNull() != field.root) return null
            return CollectionName("at|$range|${field.root}||", listOf(place.thisRecord.id))
        }

        /** `exists Shape for x`: a record of the shape whose one reference field of `x`'s type holds `x`, as `instancesReferencing` reads it. */
        private fun pointingAt(form: CollectionForm, range: String, forExpr: Expr, summed: String?): CollectionRead? {
            val target = home.translate(forExpr, place) as? RecordTerm ?: return null
            val targetShape = home.shapeOf(target) ?: return null
            val field = model.typeMatchedFields(range, targetShape).singleOrNull() ?: return null
            val reads = listOfNotNull(refinementReads(range), exprReads(forExpr, place.scope), fieldRead(model, range, field), amountReads(range, summed))
            return CollectionRead(form, range, field, reads, target, model, home, { state, record ->
                booleans.and(listOfNotNull(inRefinement(state, range, record), target.present, pointsAt(state, record, field, target)))
            }, range in model.refinements, amountReader(range, summed), CollectionName("at|$range|$field||", listOf(target.id)))
        }

        /** The record an inverse collection is read on, the collection's name on it, and the path that reaches the record when one does. */
        private class Owner(val record: RecordTerm, val scope: String, val member: String, val reachedBy: PathExpr?)

        /** `quarantines`, `this.quarantines`, or `order.items`: the record the collection belongs to; null when the path may reach no record. */
        private fun ownerOf(path: PathExpr): Owner? {
            if (path.segs.isEmpty()) return Owner(place.record, place.scope, path.root, null)
            val member = path.segs.last().name
            if (path.root == "this" && path.segs.size == 1) return home.shapeOf(place.thisRecord)?.let { scope -> Owner(place.thisRecord, scopeOf(place.thisRecord, scope), member, null) }
            val reachedBy = PathExpr(path.root, path.segs.dropLast(1))
            val reached = home.translate(reachedBy, place) as? RecordTerm ?: return null
            if (!booleans.isTrue(reached.present)) return null
            return home.shapeOf(reached)?.let { scope -> Owner(reached, scope, member, reachedBy) }
        }

        private fun scopeOf(record: RecordTerm, shape: String): String = if (record === place.record) place.scope else shape

        /** An inverse collection of a record, `quarantines`, `this.quarantines`, or `order.items`: the records of its declaring shape whose field holds that record. */
        private fun inverse(form: CollectionForm, path: Expr, where: Expr?, summed: String?): CollectionRead? {
            if (path !is PathExpr) return null
            val owner = ownerOf(path) ?: return null
            val inverse = model.membersOf(owner.scope)[owner.member]?.inverse ?: return null
            if (inverse.many) return null
            val reads = listOfNotNull(
                fieldRead(model, inverse.shape, inverse.field),
                where?.let { condition -> whereReads(condition, inverse.shape) },
                owner.reachedBy?.let { reachedBy -> exprReads(reachedBy, place.scope) },
                amountReads(inverse.shape, summed),
            )
            val name = filterName(where)?.let { filter -> CollectionName("at|${inverse.shape}|${inverse.field}|$filter", listOf(owner.record.id) + filterParameters(where)) }
            return CollectionRead(form, inverse.shape, inverse.field, reads, owner.record, model, home, { state, record ->
                val filter = where?.let { condition -> state.predicate(condition, Place(inverse.shape, record, place.thisRecord)) }
                booleans.and(listOfNotNull(pointsAt(state, record, inverse.field, owner.record), filter))
            }, where != null || inverse.shape in model.refinements, amountReader(inverse.shape, summed), name)
        }

        private fun inRefinement(state: ExpressionTranslation, range: String, record: RecordTerm): BooleanFormula? =
            if (range in model.refinements) state.membership(record, RefName(range)) else null

        private fun refinementReads(range: String): ReadSummary? = if (range in model.refinements) model.summaryOfRefExpr(RefName(range)) else null

        private fun whereReads(where: Expr, elementScope: String): ReadSummary =
            ReadSummary().also { summary -> model.collectExpr(where, elementScope, summary, root = home.shapeOf(place.thisRecord) ?: place.scope) }

        private fun exprReads(expression: Expr, scope: String): ReadSummary = ReadSummary().also { summary -> model.collectExpr(expression, scope, summary) }
    }
}

/** One record that may be among a collection's records, of the shape [shape], with whether it is one: it is there, and it meets the collection. */
internal class NamedMember(val record: RecordTerm, val shape: String, val isOne: BooleanFormula)

/** Sums over the records a translation names that are among a collection's records, a record named twice counted once. */
internal class MembersNamed(formulas: org.sosy_lab.java_smt.api.FormulaManager) {
    private val booleans = formulas.booleanFormulaManager
    private val integers = formulas.integerFormulaManager
    private val rationals = formulas.rationalFormulaManager

    /** How many of [members] are records of the collection. */
    fun howMany(members: List<NamedMember>): RationalFormula = total(members) { rationals.makeNumber(1L) }

    /** The sum of [amountOf] over each of [members] that is a record of the collection. */
    fun total(members: List<NamedMember>, amountOf: (NamedMember) -> RationalFormula): RationalFormula {
        val zero = rationals.makeNumber(0L)
        return members.indices.fold(zero) { total, place ->
            rationals.add(total, booleans.ifThenElse(countedHere(members, place), amountOf(members[place]), zero))
        }
    }

    /** Whether the member at [place] is a record of the collection that no earlier member already is. */
    fun countedHere(members: List<NamedMember>, place: Int): BooleanFormula {
        val countedAlready = members.take(place).filter { earlier -> earlier.shape == members[place].shape }
            .map { earlier -> booleans.and(earlier.isOne, integers.equal(earlier.record.id, members[place].record.id)) }
        return booleans.and(members[place].isOne, booleans.not(if (countedAlready.isEmpty()) booleans.makeFalse() else booleans.or(countedAlready)))
    }
}

/**
 * What the records a translation names say of the collections it reads: a record that is there, of the collection's
 * shape, and meets its filter is one of its records. So a collection the translation counts holds at least as many
 * records as the different records named that are among them, and one it does not count is not empty when a record
 * named is among them. A record left out is one the solver knows less of, which can only make a proof fail, never
 * make a wrong one.
 */
internal class KnownMembers(private val model: Model, private val translation: ExpressionTranslation) {
    private val booleans = translation.booleans
    private val membersNamed = MembersNamed(translation.formulas)

    fun facts(): List<BooleanFormula> = translation.namingNoRecordHeld { factsOfTheRecordsNamed() }

    private fun factsOfTheRecordsNamed(): List<BooleanFormula> {
        val reads = translation.markedReads.toList()
        val counted = translation.countedCollections.toList()
        val records = translation.records.toList().distinctBy { record -> record.id to record.shape }
        return reads.flatMap { read -> factsOf(read, records) } + counted.map { collection -> atLeastTheMembersNamed(collection, records) }
    }

    private fun atLeastTheMembersNamed(counted: CountedCollection, records: List<RecordTerm>): BooleanFormula {
        val members = records.mapNotNull { record ->
            val shape = translation.shapeOf(record)?.takeIf { shape -> counted.collection.mayHold(shape) } ?: return@mapNotNull null
            NamedMember(record, shape, booleans.and(record.present, counted.collection.holdsIn(translation, record)))
        }
        return translation.formulas.rationalFormulaManager.greaterOrEquals(counted.count.value, membersNamed.howMany(members))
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
