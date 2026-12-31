package velle.prover.tableau

import velle.prover.conditions.AllOf
import velle.prover.conditions.Always
import velle.prover.conditions.Arithmetic
import velle.prover.conditions.AtLeast
import velle.prover.conditions.AtMost
import velle.prover.conditions.Collection
import velle.prover.conditions.Compare
import velle.prover.conditions.CompareOp
import velle.prover.conditions.Condition
import velle.prover.conditions.ConditionPrinter
import velle.prover.conditions.Conditional
import velle.prover.conditions.Conditions
import velle.prover.conditions.Count
import velle.prover.conditions.Defined
import velle.prover.conditions.DerivedHolds
import velle.prover.conditions.DerivedValue
import velle.prover.conditions.Direction
import velle.prover.conditions.Element
import velle.prover.conditions.Expansion
import velle.prover.conditions.Field
import velle.prover.conditions.InRefinement
import velle.prover.conditions.Latest
import velle.prover.conditions.Literal
import velle.prover.conditions.Never
import velle.prover.conditions.Not
import velle.prover.conditions.Now
import velle.prover.conditions.Present
import velle.prover.conditions.RecordRef
import velle.prover.conditions.RecordValue
import velle.prover.conditions.Related
import velle.prover.conditions.Rewriter
import velle.prover.conditions.Subject
import velle.prover.conditions.Sum
import velle.prover.conditions.UnresolvedValue
import velle.prover.conditions.Value
import velle.prover.conditions.and
import velle.prover.conditions.atLeast
import velle.prover.conditions.atMost
import velle.prover.conditions.normalize
import velle.prover.conditions.or
import velle.prover.conditions.unresolvedReasons
import velle.Assignment
import velle.BodyItem
import velle.Creation
import velle.DeleteStmt
import velle.ForEach
import velle.PathExpr
import velle.Printer
import velle.RuleDecl
import velle.StoredProp
import velle.ThenMarker
import velle.VType

/*
 * BodyEffects.kt turns the body of a rule into the state after the body. A [StateMap] describes the fields that the commits of a path wrote and the records that the
 * commits created, in values that read the state before the first commit. [BodyEffects.effectsOf] reads one firing of a rule as a [Commit], and [BodyEffects.lower] reads a
 * condition in the state that a [StateMap] describes. The refusal analysis in Refusals.kt uses this file to follow the consequences of a rule, and the question of whether a
 * rule guards its own condition uses this file to read the state that the body leaves.
 */

/**
 * The parts of a rule that the reading of a body needs. The refusal analysis implements the interface with a context that also holds the tableau and the facts that it
 * needs for its own questions.
 */
internal interface BodyRule {
    val name: String
    val subject: String?
    val decl: RuleDecl
    val body: Body
    fun value(expr: velle.Expr): Value
}

/** One statement of a rule body, with whether the statement sits inside a `for each` block. */
internal class Statement<T>(val item: T, val inLoop: Boolean)

internal class Body(
    val assigns: List<Statement<Assignment>>,
    val creates: List<Statement<Creation>>,
    val deletes: List<Statement<DeleteStmt>>,
)

/**
 * The statements of a rule body. A delete of the records of a collection, which [deletesSeveral] tells, is read as a
 * delete inside a `for each` block, since the rule deletes many records with it.
 */
internal fun bodyOf(items: List<BodyItem>, deletesSeveral: (DeleteStmt) -> Boolean = { deletion -> deletion.filter != null }): Body {
    val a = mutableListOf<Statement<Assignment>>()
    val c = mutableListOf<Statement<Creation>>()
    val d = mutableListOf<Statement<DeleteStmt>>()
    fun walk(list: List<BodyItem>, loop: Boolean) {
        for (item in list) when (item) {
            is Assignment -> a += Statement(item, loop)
            is Creation -> c += Statement(item, loop)
            is DeleteStmt -> d += Statement(item, loop || deletesSeveral(item))
            is ForEach -> walk(item.body, true)
            else -> {}
        }
    }
    walk(items, false)
    return Body(a, c, d)
}

internal fun splitTarget(a: Assignment): Pair<PathExpr, String> =
    if (a.target.segs.isEmpty()) PathExpr("this") to a.target.root
    else PathExpr(a.target.root, a.target.segs.dropLast(1)) to a.target.segs.last().name

internal fun shapeOf(v: Value): String? = when (v) {
    is RecordValue -> v.record.shape
    is Field -> v.type.instanceShape()
    else -> null
}

/** Keeps the definitions of refinements and derived values and drops their names, so that a name never stands for the state before a write. */
internal open class Unnamed : Rewriter() {
    override fun condition(c: Condition): Condition = when (c) {
        is Defined -> condition(c.definition)
        is DerivedHolds -> condition(c.definition)
        else -> super.condition(c)
    }

    override fun value(v: Value): Value = if (v is DerivedValue) value(v.definition) else super.value(v)
}

/** Moves every reference to a collection further out one step closer, for a condition that leaves the collection that it was read in. */
internal class Unshift : Unnamed() {
    override fun element(e: Element) = if (e.up > depth) Element(e.up - 1, e.shape) else e
}

/** A field that a commit writes: the record [target] (named by links that no rule changes), the shape of the record, the field, the new value, and the text of the statement. */
internal class AssignEntry(val target: Value, val shape: String, val field: String, val value: Value, val written: String)

/** A record that a commit deletes: [target] names the record in values that read the state before the first commit, and [shape] is its shape. */
internal class DeletedRecord(val target: Value, val shape: String, val written: String)

/** A write to a field of a record that an earlier commit of the path created. */
internal class NewUpdate(val index: Int, val field: String, val value: Value, val written: String)

/** A record that a rule may fire for: a record of the books that a path of links names, or the record that an earlier commit created (by the position of the creation). */
internal sealed interface Candidate
internal data class Existing(val record: Value) : Candidate
internal data class NewOne(val index: Int) : Candidate

/** Whether two values name the same record, read as the same path of links. */
internal fun sameRecord(a: Value, b: Value): Boolean = when {
    a is RecordValue && b is RecordValue -> a.record == b.record
    a is Field && b is Field -> a.name == b.name && a.owner == b.owner && sameRecord(a.of, b.of)
    else -> a == b
}

/**
 * Reads the body of a rule as the writes of a commit, and reads conditions in the state after those writes. The class holds what the moved code needs from the analysis that
 * uses it: the [conditions] that resolve the written expressions, and the [writes] that the rules make.
 */
internal class BodyEffects(
    private val conditions: Conditions,
    private val writes: RuleWrites,
    /**
     * Whether a `latest` or `first` over a collection that holds nothing before the new record exists is read as absent, as Velle's runtime reads the selection from an empty
     * collection, and a field read of the absent value is absent too. Only the guard question and the V38 question set the option, so the refusal checks still stop at such a selection.
     */
    private val absentFromNewRecordCollections: Boolean = false,
    /**
     * Whether a read of a field that a commit writes through a link that may lead to the record being read is split into two cases: the link leads to the read record (the
     * read sees the written value), and the link leads to another record (the read is unchanged). The split is a [Conditional] value on the equality of the two records, which
     * the tableau already splits into cases. Only the guard question and the V38 question set the option, so the refusal checks still stop at such a read.
     */
    private val splitAliasedWrites: Boolean = false,
    /**
     * Whether a `delete` of a record other than the rule's own record, outside every `for each` block, is followed. A link that leads to the deleted record reads as absent
     * after the commit, as Velle's runtime reads a reference to a deleted record. A condition that counts, sums, or selects from records of the deleted record's shape is not
     * followed. Only the guard question and the V38 question set the option, so the refusal checks still stop at a delete.
     */
    private val followDeletes: Boolean = false,
) {
    private val model = conditions.model

    fun shapesNamed(name: String): Set<String> = setOf(name) + model.basesOf(name)
    fun sameShape(a: String, bs: Set<String>): Boolean = a in bs || model.basesOf(a).any { it in bs }
    fun sameShape(a: String, b: String): Boolean = sameShape(a, shapesNamed(b))

    /** A record that a rule creates: the shapes that the record counts as, and the values of the fields that the creation block gives. */
    inner class Created(val shape: String, val values: Map<String, Value>) {
        val shapes = shapesNamed(shape)
        val members = model.membersOf(shape)
    }

    /**
     * Rewrites a condition so that it reads the state after the creation of one record. The record shows up in the condition as the subject
     * ([subjectIsNew]), or as the element of a collection one step out ([elementIsNew], which is the element at the current depth).
     */
    open inner class NewRecord(
        val ctx: BodyRule,
        val made: Created,
        val subjectIsNew: Boolean,
        val elementIsNew: Boolean,
        val deltaOnly: Boolean = false,
    ) : Unnamed() {
        private fun isNew(r: RecordRef): Boolean = when (r) {
            is Subject -> subjectIsNew && sameShape(r.shape, made.shapes)
            is Element -> elementIsNew && r.up == depth && sameShape(r.shape, made.shapes)
            else -> false
        }

        protected fun newRecord(v: Value) = v is RecordValue && isNew(v.record)

        /** The rewriter for the where clause of a collection, read with the collection's element as the new record. A subclass returns a rewriter of its own kind. */
        protected open fun forElement(): NewRecord = NewRecord(ctx, made, subjectIsNew, elementIsNew = true)

        private fun touches(c: Collection) = sameShape(c.elementShape, made.shapes)

        private val zero = Literal("integer", "0")
        private val one = Literal("integer", "1")
        private val none = Literal("none", "none")

        /** The value that the new record holds in the field. */
        private fun fieldOf(f: Field): Value {
            made.values[f.name]?.let { given ->
                given.unresolvedReasons().firstOrNull()?.let { throw Unsupported("The creation gives ${f.name} as an expression that is not resolved: $it") }
                return given
            }
            val info = made.members[f.name] ?: throw Unsupported("The created ${made.shape} record has no member ${f.name}")
            if (info.timestamp) return Now
            if (info.actor) throw Unsupported("The constraint reads the actor of the created record")
            val declared = model.shapes[made.shape]?.members?.filterIsInstance<StoredProp>()?.firstOrNull { it.name == f.name }
            declared?.initially?.let { expr ->
                val v = conditions.writtenValue(expr, made.shape)
                if (v.unresolvedReasons().isEmpty() && !readsARecord(v)) return v
                throw Unsupported("The default of ${f.name} reads other fields of the created record")
            }
            if (info.type is VType.Optional) return Literal("none", "none")
            throw Unsupported("The creation gives no value for ${f.name}, and the field has no default")
        }

        private fun readsARecord(v: Value): Boolean = when (v) {
            is Field, is RecordValue, is Count, is Sum, is Latest -> true
            is Arithmetic -> readsARecord(v.left) || readsARecord(v.right)
            is velle.prover.conditions.Call -> v.args.any { readsARecord(it) }
            else -> false
        }

        /** Whether a collection that starts from the new record holds nothing in the state before the new record exists and nothing else is created that joins it. */
        private fun emptyBecauseNew(c: Collection): Boolean {
            val source = c.source as? Related ?: return false
            if (!newRecord(source.from)) return false
            val rel = source.relationship
            if (rel.direction == Direction.BACKWARD) {
                if (writes.creates.any { it.rule == ctx.name && sameShape(rel.declaredOn, it.shapes) }) {
                    throw Unsupported("The rule also creates ${rel.declaredOn} records that may point at the new record")
                }
            } else if (rel.field in made.values) {
                throw Unsupported("The creation fills the collection ${rel.field}")
            }
            return true
        }

        /** The condition under which the new record belongs to the collection, read where the collection is read. */
        private fun newMatches(c: Collection): Condition {
            val source = c.source
            val membership: Condition = when (source) {
                is AllOf -> Always
                is Related -> {
                    val rel = source.relationship
                    if (rel.direction != Direction.BACKWARD) throw Unsupported("The constraint reads a collection of ${rel.target} records that a many field holds, and the new record could join the collection")
                    Compare(CompareOp.EQ, fieldOf(fieldNamed(rel.declaredOn, rel.field)), value(source.from))
                }
                else -> throw Unsupported("The constraint reads a collection that is not resolved")
            }
            val filter = c.where?.let { w -> unshift(forElement().condition(w)) } ?: Always
            return normalize(and(listOf(membership, filter)))
        }

        private fun fieldNamed(shape: String, name: String): Field {
            val info = model.membersOf(shape)[name] ?: throw Unsupported("The shape $shape has no member $name")
            return Field(RecordValue(Subject(shape)), info.owner, name, info.type, false)
        }

        private fun unshift(c: Condition): Condition = Unshift().condition(c)

        /**
         * The sum after the new record joins the books. The new value is the old sum plus what the new record adds, and the new record adds the value of the summed
         * field when the record belongs to the collection, and nothing otherwise. The old sum is read over the same collection as before, so the old sum is the value
         * that the books of the firing hold. This is sound only while the new record is the one change to the collection, which holds when no write of the transaction
         * changes a record of the collection, the link that the collection follows, or a field that the filter or the sum reads. The checks of [ConstraintMovement]
         * stop the question in each of those cases ([Move.unsupported]), and a second creation of the same shape is a second pass of [lowerers].
         */
        private fun grownSum(v: Sum): Value {
            val name = v.field ?: throw Unsupported("The constraint sums the ${v.collection.elementShape} records without naming a field")
            val info = model.membersOf(made.shape)[name] ?: throw Unsupported("The shape ${made.shape} has no member $name, which the constraint sums")
            if (!info.stored || info.derived != null) throw Unsupported("The constraint sums $name of ${v.collection.elementShape} records, and $name is not a stored field, so the tableau cannot tell what the new record adds")
            if (info.type is VType.Optional) throw Unsupported("The constraint sums $name of ${v.collection.elementShape} records, and $name may be absent in the new record")
            if (readsCreatedShape(v.collection.where)) throw Unsupported("The filter of the summed ${v.collection.elementShape} records reads ${made.shape} records, which the rule adds")
            val added = fieldOf(fieldNamed(made.shape, name))
            return Arithmetic("+", v.copy(collection = collection(v.collection), field = name), Conditional(newMatches(v.collection), added, zero))
        }

        private fun readsCreatedShape(c: Condition?): Boolean {
            if (c == null) return false
            var found = false
            object : Rewriter() {
                override fun condition(c: Condition): Condition {
                    if ((c is AtLeast && touches(c.collection)) || (c is AtMost && touches(c.collection))) found = true
                    return super.condition(c)
                }

                override fun value(v: Value): Value {
                    if ((v is Count && touches(v.collection)) || (v is Sum && touches(v.collection)) || (v is Latest && touches(v.collection))) found = true
                    return super.value(v)
                }
            }.condition(c)
            return found
        }

        override fun value(v: Value): Value = when {
            v is Field && newRecord(v.of) -> fieldOf(v)
            v is RecordValue && isNew(v.record) -> throw Unsupported("The constraint reads the created record as a whole")
            v is Count && emptyBecauseNew(v.collection) -> zero
            v is Count && touches(v.collection) ->
                Arithmetic("+", Count(collection(v.collection)), Conditional(newMatches(v.collection), one, zero))
            v is Sum && emptyBecauseNew(v.collection) -> zero
            v is Sum && touches(v.collection) -> grownSum(v)
            v is Latest && absentFromNewRecordCollections && emptyBecauseNew(v.collection) -> none
            v is Latest && touches(v.collection) -> throw Unsupported("The constraint selects from a collection of ${v.collection.elementShape} records that the rule adds to")
            v is Latest && emptyBecauseNew(v.collection) -> throw Unsupported("The constraint selects from a collection of ${v.collection.elementShape} records that belong to the created record, and the checker does not read such a selection as absent in this check")
            v is Field && absentFromNewRecordCollections && !newRecord(v.of) -> {
                // A field read of an absent record is absent, as in Velle's runtime.
                val read = super.value(v)
                if (read is Field && read.of is Literal && (read.of as Literal).kind == "none") none else read
            }
            else -> super.value(v)
        }

        override fun condition(c: Condition): Condition = when (c) {
            is AtLeast -> when {
                emptyBecauseNew(c.collection) -> if (c.n <= 0) Always else Never
                touches(c.collection) -> {
                    val matches = newMatches(c.collection)
                    val grown = collection(c.collection)
                    if (deltaOnly) and(listOf(matches, atLeast(c.n - 1, grown)))
                    else or(listOf(AtLeast(c.n, grown), and(listOf(matches, atLeast(c.n - 1, grown)))))
                }
                else -> super.condition(c)
            }
            is AtMost -> when {
                emptyBecauseNew(c.collection) -> Always
                touches(c.collection) -> {
                    val matches = newMatches(c.collection)
                    val grown = collection(c.collection)
                    if (deltaOnly) Never
                    else and(listOf(AtMost(c.n, grown), or(listOf(normalize(Not(matches)), atMost(c.n - 1, grown)))))
                }
                else -> super.condition(c)
            }
            is Compare -> compare(c)
            is Present -> when {
                newRecord(c.value) -> Always
                else -> when (val v = value(c.value)) {
                    is Literal -> if (v.kind == "none") Never else Always
                    else -> Present(v)
                }
            }
            is InRefinement ->
                if (newRecord(c.record)) {
                    if (c.name in made.shapes || c.name in made.shapes.flatMap { model.basesOf(it) }) Always
                    else throw Unsupported("The constraint tests the created record against ${c.name}, which the tableau did not expand")
                } else super.condition(c)
            else -> super.condition(c)
        }

        /** A new record is equal to itself and to no record that exists already. */
        private fun compare(c: Compare): Condition {
            val leftNew = newRecord(c.left)
            val rightNew = newRecord(c.right)
            if (!leftNew && !rightNew) return Compare(c.op, value(c.left), value(c.right))
            val same = leftNew && rightNew
            return when (c.op) {
                CompareOp.EQ -> if (same) Always else Never
                CompareOp.NE -> if (same) Never else Always
                else -> throw Unsupported("The constraint orders the created record")
            }
        }
    }


    /** A record that a commit of the path creates, and the rule that creates the record. */
    inner class Made(val created: Created, val creator: BodyRule)

    /** What the commits of a path did to the books: the fields written and the records created, in values that read the state before the first commit. */
    inner class StateMap(val assigns: List<AssignEntry>, val made: List<Made>, val deleted: List<DeletedRecord> = emptyList())

    val emptyState = StateMap(emptyList(), emptyList())

    /** The writes of one commit, with values that read the state before the commit and are then lowered to the state before the first commit. */
    inner class Commit(
        val rule: String,
        val assigns: List<AssignEntry>,
        val updates: List<NewUpdate>,
        val creations: List<Made>,
        val planned: List<PlannedWrite>,
        val deletions: List<DeletedRecord> = emptyList(),
    ) {
        fun applyTo(state: StateMap): StateMap {
            val made = state.made.toMutableList()
            for (u in updates) {
                val m = made[u.index]
                made[u.index] = Made(Created(m.created.shape, m.created.values + (u.field to u.value)), m.creator)
            }
            made += creations
            var entries = state.assigns
            for (a in assigns) entries = withEntry(entries, a)
            return StateMap(entries, made, state.deleted + deletions)
        }
    }

    private fun withEntry(list: List<AssignEntry>, a: AssignEntry): List<AssignEntry> {
        val same = list.indexOfFirst { it.field == a.field && sameRecord(it.target, a.target) }
        if (same >= 0) return list.toMutableList().also { it[same] = a }
        val clash = list.firstOrNull { it.field == a.field && sameShape(it.shape, a.shape) }
        if (clash != null) throw Unsupported("two commits write ${a.field} of records that may be the same record (${ConditionPrinter.value(clash.target)} and ${ConditionPrinter.value(a.target)})")
        return list + a
    }

    /**
     * Whether a value names a record by a path that no rule can change: the record that the first rule fires for, followed by links that no rule assigns. Such a name
     * means the same record in every state of the transaction, so a value read in one state can name the record in another state.
     */
    fun stable(v: Value): Boolean = when (v) {
        is RecordValue -> v.record is Subject
        is Field -> v.type.instanceShape() != null && stable(v.of) && writes.unresolvedRules.isEmpty() &&
            writes.assigns.none { it.field == v.name && sameShape(v.owner, it.shapes) }
        else -> false
    }

    /** The most writes through a link that one read may split on. Each write doubles the cases that the tableau explores. */
    private val maxSplitWrites = 2

    /** Reads a field in the state that a [StateMap] describes. */
    private inner class AssignReads(val state: StateMap) {
        /**
         * The value that the field read has after the commits, or null when no commit writes a field of this name on a record of this shape. A read of a record that
         * may be the written record without being named the same is not followed, because the answer would depend on whether the two names reach one record.
         */
        fun field(v: Field, rewriteOf: (Value) -> Value): Value? {
            val entries = state.assigns.filter { it.field == v.name && (sameShape(it.shape, v.owner) || shapeOf(v.of)?.let { s -> sameShape(it.shape, s) } == true) }
            if (entries.isEmpty()) return null
            val of = rewriteOf(v.of)
            entries.firstOrNull { sameRecord(of, it.target) }?.let { return it.value }
            val shape = shapeOf(of)
            val may = entries.filter { shape == null || sameShape(shape, it.shape) }
            if (may.isEmpty()) return v.copy(of = of)
            if (!splitAliasedWrites) {
                val e = may.first()
                throw Unsupported("the condition reads ${v.name} of ${ConditionPrinter.value(of)}, which may be the record ${ConditionPrinter.value(e.target)} that a commit of the path writes")
            }
            if (may.size > maxSplitWrites) {
                throw Unsupported("the condition reads ${v.name} of ${ConditionPrinter.value(of)}, which may be any of ${may.size} records that the path writes, and the checker splits at most $maxSplitWrites")
            }
            // The later write wins when two links lead to the read record, so the cases nest from the last write outward.
            return may.fold(v.copy(of = of) as Value) { read, e ->
                Conditional(Compare(CompareOp.EQ, e.target, of), e.value, read)
            }
        }

        /**
         * A commit of the path that writes the field that a sum adds up changes the sum without creating a record. The lowering of a sum reads only the records that the
         * path creates, so such a write ends the path.
         */
        fun summed(v: Sum) {
            val field = v.field ?: return
            state.assigns.firstOrNull { it.field == field && sameShape(it.shape, v.collection.elementShape) }?.let {
                throw Unsupported("a commit of the path writes ${it.field}, the field that the condition sums over ${v.collection.elementShape} records")
            }
        }

        /**
         * [read], the value of the link [link] after the commits, with each deleted record that the link may lead to read as absent: when the link leads to a deleted record,
         * the link holds no record after the commit.
         */
        fun withoutDeleted(link: Field, read: Value): Value {
            val linkShape = link.type.instanceShape() ?: return read
            val mayBeDeleted = state.deleted.filter { deleted -> sameShape(deleted.shape, linkShape) || sameShape(linkShape, deleted.shape) }
            return mayBeDeleted.fold(read) { value, deleted -> Conditional(Compare(CompareOp.EQ, deleted.target, value), Literal("none", "none"), value) }
        }

        /** A commit of the path that deletes records of the shape that a collection holds changes which records the collection holds, which the tree does not follow. */
        private fun deletedFrom(c: Collection) {
            state.deleted.firstOrNull { deleted -> sameShape(deleted.shape, c.elementShape) || sameShape(c.elementShape, deleted.shape) }?.let { deleted ->
                throw Unsupported("a commit of the path deletes ${deleted.written}, and the condition reads a collection of ${c.elementShape} records")
            }
        }

        /** A commit that writes the link that a collection follows changes which records the collection holds, which the tree does not follow. */
        fun source(c: Collection) {
            deletedFrom(c)
            val s = c.source as? Related ?: return
            val link = s.relationship
            state.assigns.firstOrNull { it.field == link.field && sameShape(link.declaredOn, it.shape) }?.let {
                throw Unsupported("a commit of the path writes ${it.field}, the link that the condition follows to a collection of ${c.elementShape} records")
            }
        }
    }

    /** Reads conditions in a state in which no read record was created by a commit of the path that the condition reads. */
    private inner class AssignLowering(val reads: AssignReads) : Unnamed() {
        override fun value(v: Value): Value {
            when (v) {
                is Count -> reads.source(v.collection)
                is Sum -> { reads.source(v.collection); reads.summed(v) }
                is Latest -> reads.source(v.collection)
                is Field -> return reads.withoutDeleted(v, reads.field(v) { value(it) } ?: super.value(v))
                else -> {}
            }
            return super.value(v)
        }

        override fun condition(c: Condition): Condition {
            when (c) {
                is AtLeast -> reads.source(c.collection)
                is AtMost -> reads.source(c.collection)
                else -> {}
            }
            return super.condition(c)
        }
    }

    /** Reads conditions in a state in which one record of the path was created: the reading of [NewRecord], and the reading of the fields that the commits wrote. */
    private inner class CreateLowering(
        creator: BodyRule,
        made: Created,
        subjectIsNew: Boolean,
        elementIsNew: Boolean,
        val reads: AssignReads,
        deltaOnly: Boolean = false,
    ) : NewRecord(creator, made, subjectIsNew, elementIsNew, deltaOnly) {
        override fun forElement(): NewRecord = CreateLowering(ctx, made, subjectIsNew, true, reads)

        override fun value(v: Value): Value {
            when (v) {
                is Count -> reads.source(v.collection)
                is Sum -> { reads.source(v.collection); reads.summed(v) }
                is Latest -> reads.source(v.collection)
                is Field -> if (!newRecord(v.of)) return reads.withoutDeleted(v, reads.field(v) { value(it) } ?: super.value(v))
                else -> {}
            }
            return super.value(v)
        }

        override fun condition(c: Condition): Condition {
            when (c) {
                is AtLeast -> reads.source(c.collection)
                is AtMost -> reads.source(c.collection)
                else -> {}
            }
            return super.condition(c)
        }
    }

    /** Whether the condition or value reads a collection of records of one of the [shapes]. */
    fun mentionsShape(shapesRead: (Rewriter) -> Unit, shapes: Set<String>): Boolean {
        var found = false
        val finder = object : Rewriter() {
            fun see(c: Collection) { if (sameShape(c.elementShape, shapes)) found = true }
            override fun condition(c: Condition): Condition {
                if (c is AtLeast) see(c.collection)
                if (c is AtMost) see(c.collection)
                return super.condition(c)
            }

            override fun value(v: Value): Value {
                if (v is Count) see(v.collection)
                if (v is Sum) see(v.collection)
                if (v is Latest) see(v.collection)
                return super.value(v)
            }
        }
        shapesRead(finder)
        return found
    }

    /** Whether the condition or value reads a field of this name anywhere. */
    fun mentionsField(reads: (Rewriter) -> Unit, name: String): Boolean {
        var found = false
        reads(object : Rewriter() {
            override fun value(v: Value): Value {
                if (v is Field && v.name == name) found = true
                return super.value(v)
            }
        })
        return found
    }

    /**
     * The passes that read an input in the state of a path: one pass for each created record that the input reads, and one pass for the record that the input is about ([newIndex]).
     * The first pass also reads the fields that the commits wrote. Every pass leaves the values that an earlier pass inserted alone only when no such value reads a collection of a
     * created shape (a value that does would be counted twice), so a path with such a value ends in [Unsupported].
     */
    private fun lowerers(state: StateMap, reads: (Rewriter) -> Unit, newIndex: Int?, subjectIsNew: Boolean, deltaOnly: Boolean = false): List<Rewriter> {
        val relevant = state.made.withIndex().filter { (i, m) -> i == newIndex || mentionsShape(reads, m.created.shapes) }
        if (relevant.isEmpty()) return listOf(AssignLowering(AssignReads(state)))
        if (relevant.size > 1) {
            val shapes = relevant.flatMap { it.value.created.shapes }.toSet()
            val atoms = state.assigns.map { it.value } + state.made.flatMap { it.created.values.values }
            if (atoms.any { v -> mentionsShape({ it.value(v) }, shapes) }) {
                throw Unsupported("the path creates ${relevant.joinToString(" and ") { it.value.created.shape }} records that the condition reads, and a written value reads such records too")
            }
        }
        // The pass for the record that the input is about comes first, because the pass turns the subject into the values of the creation.
        val ordered = relevant.sortedBy { if (it.index == newIndex) 0 else 1 }
        return ordered.mapIndexed { n, (i, m) ->
            val assignReads = AssignReads(if (n == 0) state else emptyState)
            CreateLowering(m.creator, m.created, subjectIsNew && i == newIndex, false, assignReads, deltaOnly && relevant.size == 1)
        }
    }

    /**
     * Reads the condition in the state of the path. With [deltaOnly], the condition has one place that reads the created shape, and the place is a test on a count at the top of
     * the condition: the commits then help the condition only through the new record, and the part of the test that does not use the new record is the condition before the
     * commits, which the caller has ruled out (see [createdFor]).
     */
    fun lower(state: StateMap, c: Condition, newIndex: Int? = null, subjectIsNew: Boolean = false, deltaOnly: Boolean = false): Condition =
        normalize(lowerers(state, { it.condition(c) }, newIndex, subjectIsNew, deltaOnly).fold(c) { acc, pass -> pass.condition(acc) })

    fun lowerValue(state: StateMap, v: Value, newIndex: Int? = null, subjectIsNew: Boolean = false): Value =
        lowerers(state, { it.value(v) }, newIndex, subjectIsNew).fold(v) { acc, pass -> pass.value(acc) }

    // ── The commit of one firing ────────────────────────────────────────────

    /**
     * What the firing of the rule [q] for the record [cand] writes, with every value read in [state], the state before the commit, and lowered to the state before the
     * first commit. The body must be a plain list of assignments and creations: a `for each` block, a deletion, a `then`, and a creation that is named with `as` are not followed.
     *
     * With [skipLoops] set, the statements that sit inside a `for each` block are left out of the commit, and the other statements are read as before. The caller then owns
     * the question of what the blocks do. Only the guard question sets the option, so the refusal checks still stop at a block.
     *
     * With [followNames] set, a creation may carry an `as` name, and a field of a creation may take such a name as the whole value. The field then holds an
     * [velle.prover.conditions.UnresolvedValue] that stands for the record that the named creation makes, so that a condition that reads the field reaches the
     * tableau as a part it reasons about only as an opaque one, and a condition that does not read the field is not affected. Only the guard question sets the option.
     *
     * With [opaqueCreatedFields] set, a field of a creation whose value the checker cannot read (a text with `${...}` in it, for example) holds an
     * [velle.prover.conditions.UnresolvedValue] in place of the value. A condition that reads such a field stops the question with the reason, and a condition that does not
     * read the field is not affected, because the value of a created field matters only to a part that reads the field. An assignment is not treated this way. Only the guard
     * question sets the option.
     *
     * With [readCompactFor] set, a creation in the short form `Shape for target` is read as the long form `Shape from { link: target }`, where `link` is the one stored field of
     * the new shape that holds a record of the target's shape (the field that Velle's runtime fills, `Model.typeMatchedFields`). A creation that Velle's runtime would reject
     * (no such field, more than one, or a field that the creation also gives) is not followed. Only the guard question and the V38 question set the option.
     */
    fun effectsOf(
        q: BodyRule,
        cand: Candidate,
        state: StateMap,
        skipLoops: Boolean = false,
        followNames: Boolean = false,
        opaqueCreatedFields: Boolean = false,
        readCompactFor: Boolean = false,
    ): Commit {
        val sq = q.subject ?: throw Unsupported("the rule ${q.name} has no single base shape")
        if (q.name in writes.unresolvedRules) throw Unsupported("the rule ${q.name} has a write that the tableau cannot resolve")
        if (q.decl.body.any { it == ThenMarker }) throw Unsupported("the rule ${q.name} orders its writes with then")
        val assignStatements = q.body.assigns.filter { !skipLoops || !it.inLoop }
        val createStatements = q.body.creates.filter { !skipLoops || !it.inLoop }
        val deleteStatements = q.body.deletes.filter { !skipLoops || !it.inLoop }
        if (deleteStatements.any { !followDeletes || it.inLoop }) throw Unsupported("the rule ${q.name} deletes records")
        if (assignStatements.any { it.inLoop || it.item.filter != null } || createStatements.any { it.inLoop || (it.item.forExpr != null && !readCompactFor) || (it.item.alias != null && !followNames) }) {
            throw Unsupported("the rule ${q.name} writes inside a for each block, through a filtered left side, or names a created record with as")
        }
        fun low(v: Value): Value = when (cand) {
            is Existing -> lowerValue(state, Expansion.Substituter(cand.record).value(v))
            is NewOne -> lowerValue(state, v, cand.index, subjectIsNew = true)
        }
        val assigns = mutableListOf<AssignEntry>()
        val updates = mutableListOf<NewUpdate>()
        val creations = mutableListOf<Made>()
        val planned = mutableListOf<PlannedWrite>()
        for (s in assignStatements) {
            val a = s.item
            val (prefix, field) = splitTarget(a)
            val rhs = low(q.value(a.value))
            val prefixValue = q.value(prefix)
            val isThis = prefixValue == RecordValue(Subject(sq))
            val text = Printer.expr(a.target)
            if (isThis && cand is NewOne) {
                updates += NewUpdate(cand.index, field, rhs, text)
                continue
            }
            val target = if (isThis) (cand as Existing).record else low(prefixValue)
            if (!stable(target)) throw Unsupported("the rule ${q.name} writes ${ConditionPrinter.value(target)}, a record that no fixed path of links names")
            val shape = shapeOf(target) ?: throw Unsupported("the record that ${q.name} writes is not a plain record")
            assigns += AssignEntry(target, shape, field, rhs, text)
            planned += PlannedWrite.Assign(target, field, rhs)
        }
        for (s in createStatements) {
            val cr = s.item
            val values = linkedMapOf<String, Value>()
            for (f in cr.fields) {
                val given = f.value
                val named = followNames && given is PathExpr && given.segs.isEmpty() && createStatements.any { it.item.alias == given.root }
                values[f.name] = when {
                    named -> UnresolvedValue(given.root, "the record that the body creates and names ${given.root}")
                    opaqueCreatedFields -> try { low(q.value(given)) } catch (e: Unsupported) { UnresolvedValue(Printer.expr(given), e.message ?: "the value is not read") }
                    else -> low(q.value(given))
                }
            }
            cr.forExpr?.let { target ->
                val field = compactLinkField(q, sq, cr, target, values.keys, createStatements.mapNotNull { it.item.alias })
                values[field] = low(q.value(target))
            }
            creations += Made(Created(cr.shape, values), q)
            planned += PlannedWrite.Create(cr.shape, values)
        }
        val deletions = deleteStatements.map { statement -> deletedRecord(q, statement.item, ::low) }
        return Commit(q.name, assigns, updates, creations, planned, deletions)
    }

    /** The record that [delete] removes, named by a path that no rule can change. */
    private fun deletedRecord(q: BodyRule, delete: DeleteStmt, lowered: (Value) -> Value): DeletedRecord {
        val written = Printer.expr(delete.target)
        val target = lowered(q.value(delete.target))
        if (!stable(target)) throw Unsupported("the rule ${q.name} deletes $written, a record that no fixed path of links names")
        val shape = shapeOf(target) ?: throw Unsupported("the record that ${q.name} deletes is not a plain record")
        return DeletedRecord(target, shape, written)
    }

    /**
     * The field that a creation in the short form `Shape for [target]` fills: the one stored field of the new shape whose type accepts a record of the target's shape, as the
     * run of Velle's runtime picks the field. The function throws [Unsupported] when the target is not a path of the record, when the target names a record that the same body
     * creates, when the target's shape is unknown, or when the number of fields that fit is not one (after the fields that the creation gives are left out).
     */
    private fun compactLinkField(q: BodyRule, subject: String, creation: Creation, target: velle.Expr, given: Set<String>, bodyNames: List<String>): String {
        val path = target as? PathExpr ?: throw Unsupported("the rule ${q.name} creates a ${creation.shape} for something that is not a path")
        if (path.root in bodyNames) throw Unsupported("the rule ${q.name} creates a ${creation.shape} for a record that the body creates and names ${path.root}")
        val targetShape = (if (path.root == "this" && path.segs.isEmpty()) subject else runCatching { model.pathElementShape(path, subject) }.getOrNull())
            ?: throw Unsupported("the rule ${q.name} creates a ${creation.shape} for ${Printer.expr(path)}, whose shape the checker cannot tell")
        val fields = model.typeMatchedFields(creation.shape, targetShape).filter { it !in given }
        return fields.singleOrNull() ?: throw Unsupported("the rule ${q.name} creates a ${creation.shape} for a $targetShape, and ${fields.size} fields of the ${creation.shape} take a $targetShape")
    }
}

/** Whether [deletion], read about a record of [subject], deletes the records of a collection: a filter, or a path through a collection. */
internal fun deletesSeveral(model: velle.Model, subject: String?, deletion: DeleteStmt): Boolean {
    if (deletion.filter != null) return true
    if (subject == null) return false
    val resolved = runCatching { model.paths.resolve(deletion.target, velle.spec.Scope(subject)) }.getOrNull() ?: return false
    return resolved.steps.any { step -> step.member.type is VType.Coll || step.member.type is VType.CollS }
}
