package velle.prover.tableau

import velle.prover.conditions.AllOf
import velle.prover.conditions.Always
import velle.prover.conditions.And
import velle.prover.conditions.Arithmetic
import velle.prover.conditions.AtLeast
import velle.prover.conditions.AtMost
import velle.prover.conditions.Call
import velle.prover.conditions.Collection
import velle.prover.conditions.Compare
import velle.prover.conditions.Condition
import velle.prover.conditions.Conditional
import velle.prover.conditions.Count
import velle.prover.conditions.Defined
import velle.prover.conditions.DerivedHolds
import velle.prover.conditions.DerivedValue
import velle.prover.conditions.Field
import velle.prover.conditions.InRefinement
import velle.prover.conditions.Latest
import velle.prover.conditions.Literal
import velle.prover.conditions.Never
import velle.prover.conditions.Not
import velle.prover.conditions.Now
import velle.prover.conditions.Or
import velle.prover.conditions.Present
import velle.prover.conditions.RecordValue
import velle.prover.conditions.Related
import velle.prover.conditions.Relationship
import velle.prover.conditions.Sum
import velle.prover.conditions.Today
import velle.prover.conditions.UnresolvedCondition
import velle.prover.conditions.UnresolvedSource
import velle.prover.conditions.UnresolvedValue
import velle.prover.conditions.Value
import velle.Model

/**
 * Decides whether a rule can move a constraint, for [Moment.DuringTransaction].
 *
 * Inside a transaction, a state between two commits may break a constraint for a while. A constraint stays a fact
 * between commits only when no rule can change what the constraint reads. The condition is expanded first, so a
 * refinement that the constraint tests and a derived value that the constraint reads are read through their definitions.
 *
 * The constraint is moved by a rule when the rule:
 * - assigns a field that the constraint reads, whether the field is read directly, through a path, as the field that a sum adds
 *   up, or as the link that a collection follows;
 * - creates a record of a shape that the constraint counts, sums, tests with `exists`, or follows a collection to, and the same
 *   for a deletion of such a record; or
 * - deletes a record that the constraint reaches through a field of another record.
 *
 * Two shapes count as the same when they share a base shape, so a created record of a refinement moves a constraint about the
 * base shape and the reverse. The clock does not change inside a transaction, so `now` and `today` move nothing. When the tableau
 * cannot tell, for example when a rule has a write that [RuleWrites] could not resolve, the constraint counts as movable.
 */
internal class ConstraintMovement(private val model: Model, private val writes: RuleWrites) {

    /** A field that the constraint reads. [reachedThrough] is true when the record that holds the field was reached through a link of another record. */
    private data class FieldRead(val owner: String, val name: String, val reachedThrough: Boolean, val onSubject: Boolean = false, val readDirectly: Boolean = false)

    /** A collection that the constraint reads, with the link that the collection follows when the collection follows one. */
    private data class CollectionRead(val elementShape: String, val relationship: Relationship?)

    private inner class Reads {
        val fields = LinkedHashSet<FieldRead>()
        val collections = LinkedHashSet<CollectionRead>()
        var unknown: String? = null

        fun condition(condition: Condition) {
            when (condition) {
                Always, Never -> {}
                is And -> condition.parts.forEach { condition(it) }
                is Or -> condition.parts.forEach { condition(it) }
                is Not -> condition(condition.inner)
                is Compare -> { value(condition.left); value(condition.right) }
                is Present -> value(condition.value)
                is InRefinement -> {
                    value(condition.record)
                    // A base shape has no definition to read: a record is of the shape or not, and no rule changes that.
                    if (condition.name !in model.shapes) unknown = unknown ?: "the condition tests membership of ${condition.name}, whose definition was not expanded"
                }
                is AtLeast -> collection(condition.collection)
                is AtMost -> collection(condition.collection)
                is Defined -> { value(condition.record); condition(condition.definition) }
                is DerivedHolds -> { value(condition.field.of); condition(condition.definition) }
                is UnresolvedCondition -> unknown = unknown ?: "the condition has an unresolved part: ${condition.why}"
            }
        }

        fun value(value: Value) {
            when (value) {
                is RecordValue, is Literal, Now, Today -> {}
                is Field -> {
                    value(value.of)
                    if (!value.derived) fields += FieldRead(value.owner, value.name, value.of !is RecordValue, (value.of as? RecordValue)?.record is velle.prover.conditions.Subject, readDirectly = true)
                }
                is Arithmetic -> { value(value.left); value(value.right) }
                is Call -> value.args.forEach { value(it) }
                is DerivedValue -> { value(value.field.of); value(value.definition) }
                is Count -> collection(value.collection)
                is Sum -> {
                    collection(value.collection)
                    value.field?.let { fields += FieldRead(value.collection.elementShape, it, false) }
                }
                is Latest -> {
                    collection(value.collection)
                    value.keys.forEach { fields += FieldRead(value.collection.elementShape, it, false) }
                }
                is Conditional -> { condition(value.condition); value(value.then); value(value.otherwise) }
                is UnresolvedValue -> unknown = unknown ?: "the condition has an unresolved part: ${value.why}"
            }
        }

        fun collection(collection: Collection) {
            when (val source = collection.source) {
                is Related -> { value(source.from); collections += CollectionRead(collection.elementShape, source.relationship) }
                is AllOf -> collections += CollectionRead(collection.elementShape, null)
                is UnresolvedSource -> unknown = unknown ?: "the condition has an unresolved collection: ${source.why}"
            }
            collection.where?.let { condition(it) }
        }
    }

    /** Two shape names are the same shape for this purpose when they are equal or share a base shape. */
    private fun sameShape(shape: String, shapes: Set<String>): Boolean = shape in shapes || model.basesOf(shape).any { it in shapes }

    /** Whether the field is one that the language stores by itself, when any write to a record of the shape updates the field. */
    private fun updatedByAnyWrite(field: FieldRead) = model.membersOf(field.owner)[field.name]?.timestamp == true

    /**
     * One write of a rule that moves a constraint. [written] is the text of the assignment (for an assignment), [shape] is the shape of the
     * records that the write reads or changes, and [reason] is the sentence that [reasonMoved] would give. [unsupported] is not null when the
     * write moves the constraint in a way that the questions of [Refusals] do not follow, and then holds the sentence that says why.
     */
    internal data class Move(
        val rule: String,
        val kind: Kind,
        val shape: String,
        val field: String?,
        val written: String?,
        val reason: String,
        val unsupported: String? = null,
        /**
         * Whether the write is an assignment of a field that the constraint reads on a record other than the constrained record, reached through a link
         * or as a member of a collection, and not as the field that a sum or a selection adds up. The
         * constraint question of [Refusals] follows such a write, splitting each read on whether the link leads to the written record, and the
         * other questions stop at the write with [unsupported].
         */
        val readThroughLink: Boolean = false,
        /**
         * Whether the write is a delete of records that the constraint reads as a collection. The constraint question of [Refusals] follows such a
         * delete, reading each collection without the deleted record, and the other questions stop at the delete with [unsupported].
         */
        val deletesFromCollection: Boolean = false,
    ) {
        /** What the write does: assigns a field, creates records, deletes records, or is a write that [RuleWrites] could not resolve, whose [shape] is then "?". */
        enum class Kind { ASSIGN, CREATE, DELETE, UNRESOLVED }
    }

    /**
     * Every write that moves a constraint whose expanded condition is [expanded], where [reasonMoved] names only the first.
     * Unlike [reasonMoved], this list names a rule that has a write which [RuleWrites] could not resolve only for that rule.
     * When the constraint itself has a part that is not resolved, the answer is null. The constraint is about records of [base], and a rule that
     * creates a record of [base] moves the constraint too, because the new record has to meet the constraint at the end of the transaction.
     */
    internal fun moves(expanded: Condition, base: String? = null): List<Move>? {
        val reads = Reads().also { it.condition(expanded) }
        if (reads.unknown != null) return null
        val out = LinkedHashSet<Move>()
        for (rule in writes.unresolvedRules) {
            out += Move(rule, Move.Kind.UNRESOLVED, "?", null, null, "the rule $rule has a write that the tableau cannot resolve", "the rule has a write that the tableau cannot resolve")
        }
        for (field in reads.fields) for (assignment in writes.assigns) addFieldMoves(out, field, assignment)
        if (base != null) for (creation in writes.creates) if (sameShape(base, creation.shapes)) {
            out += Move(creation.rule, Move.Kind.CREATE, creation.shape, null, null,
                "the rule ${creation.rule} creates ${creation.shape} records, and the constraint is about ${base} records")
        }
        for (collection in reads.collections) addCollectionMoves(out, collection)
        for (field in reads.fields) {
            if (!field.reachedThrough) continue
            for (deletion in writes.deletes) if (sameShape(field.owner, deletion.shapes)) {
                out += Move(deletion.rule, Move.Kind.DELETE, deletion.shape, null, null,
                    "the rule ${deletion.rule} deletes ${deletion.shape} records, and the constraint reads the field ${field.owner}.${field.name} through a link to such a record",
                    "the rule deletes ${deletion.shape} records that the constraint reads through a link")
            }
        }
        return out.toList()
    }

    /** The moves of one assignment against one field that the constraint reads: a write to the field, and a write that updates the field as a timestamp. */
    private fun addFieldMoves(out: MutableSet<Move>, field: FieldRead, assignment: AssignedField) {
        if (assignment.field == field.name && sameShape(field.owner, assignment.shapes)) {
            val why = if (field.onSubject) null else "the constraint reads the field ${field.owner}.${field.name} of a record that it reaches through another record or a collection"
            out += Move(assignment.rule, Move.Kind.ASSIGN, field.owner, assignment.field, assignment.written,
                "the rule ${assignment.rule} assigns ${assignment.written}, and the constraint reads the field ${field.owner}.${field.name}", why, readThroughLink = field.readDirectly && !field.onSubject)
        }
        if (updatedByAnyWrite(field) && sameShape(field.owner, assignment.shapes)) {
            out += Move(assignment.rule, Move.Kind.ASSIGN, field.owner, assignment.field, assignment.written,
                "the rule ${assignment.rule} assigns ${assignment.written}, which updates the timestamp ${field.owner}.${field.name} that the constraint reads",
                "the constraint reads the timestamp ${field.owner}.${field.name}, which every write to the record updates")
        }
    }

    /** The moves that change which records a collection of the constraint holds: a write to the link that the collection follows, a creation, and a deletion. */
    private fun addCollectionMoves(out: MutableSet<Move>, collection: CollectionRead) {
        val link = collection.relationship
        if (link != null) for (assignment in writes.assigns) {
            if (assignment.field == link.field && sameShape(link.declaredOn, assignment.shapes)) {
                out += Move(assignment.rule, Move.Kind.ASSIGN, link.declaredOn, assignment.field, assignment.written,
                    "the rule ${assignment.rule} assigns ${assignment.written}, which changes the collection of ${collection.elementShape} records that the constraint reads",
                    "the assignment changes which records the constraint's collection of ${collection.elementShape} records holds")
            }
        }
        for (creation in writes.creates) if (sameShape(collection.elementShape, creation.shapes)) {
            out += Move(creation.rule, Move.Kind.CREATE, creation.shape, null, null,
                "the rule ${creation.rule} creates ${creation.shape} records, which the constraint reads as a collection of ${collection.elementShape} records")
        }
        for (deletion in writes.deletes) if (sameShape(collection.elementShape, deletion.shapes)) {
            out += Move(deletion.rule, Move.Kind.DELETE, deletion.shape, null, null,
                "the rule ${deletion.rule} deletes ${deletion.shape} records, which the constraint reads as a collection of ${collection.elementShape} records",
                "the rule deletes ${deletion.shape} records that the constraint reads as a collection", deletesFromCollection = true)
        }
    }

    /**
     * The reason that some rule can move a constraint whose expanded condition is [expanded], or null when no rule can.
     * The reason names the rule and what the rule writes, creates, or deletes.
     */
    fun reasonMoved(expanded: Condition): String? {
        writes.unresolved.firstOrNull()?.let { write -> return "${write.sentence}, so no constraint is known to stay fixed" }
        val reads = Reads().also { it.condition(expanded) }
        reads.unknown?.let { return "$it, so the constraint may be moved by a rule" }

        for (field in reads.fields) {
            writes.assigns.firstOrNull { it.field == field.name && sameShape(field.owner, it.shapes) }?.let {
                return "the rule ${it.rule} assigns ${it.written}, and the constraint reads the field ${field.owner}.${field.name}"
            }
            if (updatedByAnyWrite(field)) {
                writes.assigns.firstOrNull { sameShape(field.owner, it.shapes) }?.let {
                    return "the rule ${it.rule} assigns ${it.written}, which updates the timestamp ${field.owner}.${field.name} that the constraint reads"
                }
            }
        }
        for (collection in reads.collections) {
            val link = collection.relationship
            if (link != null) {
                writes.assigns.firstOrNull { it.field == link.field && sameShape(link.declaredOn, it.shapes) }?.let {
                    return "the rule ${it.rule} assigns ${it.written}, which changes the collection of ${collection.elementShape} records that the constraint reads"
                }
            }
            writes.creates.firstOrNull { sameShape(collection.elementShape, it.shapes) }?.let {
                return "the rule ${it.rule} creates ${it.shape} records, which the constraint reads as a collection of ${collection.elementShape} records"
            }
            writes.deletes.firstOrNull { sameShape(collection.elementShape, it.shapes) }?.let {
                return "the rule ${it.rule} deletes ${it.shape} records, which the constraint reads as a collection of ${collection.elementShape} records"
            }
        }
        for (field in reads.fields) {
            if (!field.reachedThrough) continue
            writes.deletes.firstOrNull { sameShape(field.owner, it.shapes) }?.let {
                return "the rule ${it.rule} deletes ${it.shape} records, and the constraint reads the field ${field.owner}.${field.name} through a link to such a record"
            }
        }
        return null
    }
}
