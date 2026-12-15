package velle.conditionsolver.tableau

import velle.conditionsolver.conditions.AllOf
import velle.conditionsolver.conditions.Always
import velle.conditionsolver.conditions.And
import velle.conditionsolver.conditions.Arithmetic
import velle.conditionsolver.conditions.AtLeast
import velle.conditionsolver.conditions.AtMost
import velle.conditionsolver.conditions.Call
import velle.conditionsolver.conditions.Collection
import velle.conditionsolver.conditions.Compare
import velle.conditionsolver.conditions.Condition
import velle.conditionsolver.conditions.Conditional
import velle.conditionsolver.conditions.Count
import velle.conditionsolver.conditions.Defined
import velle.conditionsolver.conditions.DerivedHolds
import velle.conditionsolver.conditions.DerivedValue
import velle.conditionsolver.conditions.Field
import velle.conditionsolver.conditions.InRefinement
import velle.conditionsolver.conditions.Latest
import velle.conditionsolver.conditions.Literal
import velle.conditionsolver.conditions.Never
import velle.conditionsolver.conditions.Not
import velle.conditionsolver.conditions.Now
import velle.conditionsolver.conditions.Or
import velle.conditionsolver.conditions.Present
import velle.conditionsolver.conditions.RecordValue
import velle.conditionsolver.conditions.Related
import velle.conditionsolver.conditions.Relationship
import velle.conditionsolver.conditions.Sum
import velle.conditionsolver.conditions.Today
import velle.conditionsolver.conditions.UnresolvedCondition
import velle.conditionsolver.conditions.UnresolvedSource
import velle.conditionsolver.conditions.UnresolvedValue
import velle.conditionsolver.conditions.Value
import velle.Model

/**
 * Decides whether a rule can move a prohibition, for [ProhibitionUse.BETWEEN_COMMITS].
 *
 * Inside a transaction, a state between two commits may break a prohibition for a while. A prohibition stays a fact
 * between commits only when no rule can change what the prohibition reads. The condition is expanded first, so a
 * refinement that the prohibition tests and a derived value that the prohibition reads are read through their definitions.
 *
 * The prohibition is moved by a rule when the rule:
 * - assigns a field that the prohibition reads, whether the field is read directly, through a path, as the field that a sum adds
 *   up, or as the link that a collection follows;
 * - creates a record of a shape that the prohibition counts, sums, tests with `exists`, or follows a collection to, and the same
 *   for a deletion of such a record; or
 * - deletes a record that the prohibition reaches through a field of another record.
 *
 * Two shapes count as the same when they share a base shape, so a created record of a refinement moves a prohibition about the
 * base shape and the reverse. The clock does not change inside a transaction, so `now` and `today` move nothing. When the tableau
 * cannot tell, for example when a rule has a write that [RuleWrites] could not resolve, the prohibition counts as movable.
 */
internal class ProhibitionMovement(private val model: Model, private val writes: RuleWrites) {

    /** A field that the prohibition reads. [reachedThrough] is true when the record that holds the field was reached through a link of another record. */
    private data class FieldRead(val owner: String, val name: String, val reachedThrough: Boolean, val onSubject: Boolean = false)

    /** A collection that the prohibition reads, with the link that the collection follows when the collection follows one. */
    private data class CollectionRead(val elementShape: String, val relationship: Relationship?)

    private inner class Reads {
        val fields = LinkedHashSet<FieldRead>()
        val collections = LinkedHashSet<CollectionRead>()
        var unknown: String? = null

        fun readCondition(condition: Condition) {
            when (condition) {
                Always, Never -> {}
                is And -> condition.parts.forEach { readCondition(it) }
                is Or -> condition.parts.forEach { readCondition(it) }
                is Not -> readCondition(condition.inner)
                is Compare -> { readValue(condition.left); readValue(condition.right) }
                is Present -> readValue(condition.value)
                is InRefinement -> {
                    readValue(condition.record)
                    // A base shape has no definition to read: a record is of the shape or not, and no rule changes that.
                    if (condition.name !in model.shapes) unknown = unknown ?: "the condition tests membership of ${condition.name}, whose definition was not expanded"
                }
                is AtLeast -> readCollection(condition.collection)
                is AtMost -> readCollection(condition.collection)
                is Defined -> { readValue(condition.record); readCondition(condition.definition) }
                is DerivedHolds -> { readValue(condition.field.of); readCondition(condition.definition) }
                is UnresolvedCondition -> unknown = unknown ?: "the condition has an unresolved part: ${condition.why}"
            }
        }

        fun readValue(value: Value) {
            when (value) {
                is RecordValue, is Literal, Now, Today -> {}
                is Field -> {
                    readValue(value.of)
                    if (!value.derived) fields += FieldRead(value.owner, value.name, value.of !is RecordValue, (value.of as? RecordValue)?.record is velle.conditionsolver.conditions.Subject)
                }
                is Arithmetic -> { readValue(value.left); readValue(value.right) }
                is Call -> value.args.forEach { readValue(it) }
                is DerivedValue -> { readValue(value.field.of); readValue(value.definition) }
                is Count -> readCollection(value.collection)
                is Sum -> {
                    readCollection(value.collection)
                    value.field?.let { fields += FieldRead(value.collection.elementShape, it, false) }
                }
                is Latest -> {
                    readCollection(value.collection)
                    value.keys.forEach { fields += FieldRead(value.collection.elementShape, it, false) }
                }
                is Conditional -> { readCondition(value.condition); readValue(value.then); readValue(value.otherwise) }
                is UnresolvedValue -> unknown = unknown ?: "the condition has an unresolved part: ${value.why}"
            }
        }

        fun readCollection(collection: Collection) {
            when (val source = collection.source) {
                is Related -> { readValue(source.from); collections += CollectionRead(collection.elementShape, source.relationship) }
                is AllOf -> collections += CollectionRead(collection.elementShape, null)
                is UnresolvedSource -> unknown = unknown ?: "the condition has an unresolved collection: ${source.why}"
            }
            collection.where?.let { readCondition(it) }
        }
    }

    /** Two shape names are the same shape for this purpose when they are equal or share a base shape. */
    private fun sameShape(shape: String, shapes: Set<String>): Boolean = shape in shapes || model.basesOf(shape).any { it in shapes }

    /** Whether the field is one that the language stores by itself, when any write to a record of the shape updates the field. */
    private fun updatedByAnyWrite(fieldRead: FieldRead) = model.membersOf(fieldRead.owner)[fieldRead.name]?.timestamp == true

    /**
     * One write of a rule that moves a prohibition. [written] is the text of the assignment (for an assignment), [shape] is the shape of the
     * records that the write reads or changes, and [reason] is the sentence that [reasonMoved] would give. [unsupported] is not null when the
     * write moves the prohibition in a way that the questions of [Refusals] do not follow, and then holds the sentence that says why.
     */
    internal data class Move(
        val rule: String,
        val kind: Kind,
        val shape: String,
        val field: String?,
        val written: String?,
        val reason: String,
        val unsupported: String? = null,
    ) {
        enum class Kind { ASSIGN, CREATE, DELETE }
    }

    /**
     * Every write that moves a prohibition whose expanded condition is [expanded], where [reasonMoved] names only the first.
     * Unlike [reasonMoved], this list names a rule that has a write which [RuleWrites] could not resolve only for that rule.
     * When the prohibition itself has a part that is not resolved, the answer is null. The prohibition is about records of [base], and a rule that
     * creates a record of [base] moves the prohibition too, because the new record has to meet the prohibition at the end of the transaction.
     */
    internal fun moves(expanded: Condition, base: String? = null): List<Move>? {
        val reads = Reads().also { it.readCondition(expanded) }
        if (reads.unknown != null) return null
        val moves = LinkedHashSet<Move>()
        for (rule in writes.unresolvedRules) {
            moves += Move(rule, Move.Kind.ASSIGN, "?", null, null, "the rule $rule has a write that the tableau cannot resolve", "the rule has a write that the tableau cannot resolve")
        }
        for (fieldRead in reads.fields) {
            for (assignment in writes.assigns) {
                if (assignment.field == fieldRead.name && sameShape(fieldRead.owner, assignment.shapes)) {
                    val why = if (fieldRead.onSubject) null else "the constraint reads the field ${fieldRead.owner}.${fieldRead.name} of a record that it reaches through another record or a collection"
                    moves += Move(assignment.rule, Move.Kind.ASSIGN, fieldRead.owner, assignment.field, assignment.written,
                        "the rule ${assignment.rule} assigns ${assignment.written}, and the prohibition reads the field ${fieldRead.owner}.${fieldRead.name}", why)
                }
                if (updatedByAnyWrite(fieldRead) && sameShape(fieldRead.owner, assignment.shapes)) {
                    moves += Move(assignment.rule, Move.Kind.ASSIGN, fieldRead.owner, assignment.field, assignment.written,
                        "the rule ${assignment.rule} assigns ${assignment.written}, which updates the timestamp ${fieldRead.owner}.${fieldRead.name} that the prohibition reads",
                        "the constraint reads the timestamp ${fieldRead.owner}.${fieldRead.name}, which every write to the record updates")
                }
            }
        }
        if (base != null) for (creation in writes.creates) if (sameShape(base, creation.shapes)) {
            moves += Move(creation.rule, Move.Kind.CREATE, creation.shape, null, null,
                "the rule ${creation.rule} creates ${creation.shape} records, and the prohibition is about ${base} records")
        }
        for (collectionRead in reads.collections) {
            val link = collectionRead.relationship
            if (link != null) for (assignment in writes.assigns) {
                if (assignment.field == link.field && sameShape(link.declaredOn, assignment.shapes)) {
                    moves += Move(assignment.rule, Move.Kind.ASSIGN, link.declaredOn, assignment.field, assignment.written,
                        "the rule ${assignment.rule} assigns ${assignment.written}, which changes the collection of ${collectionRead.elementShape} records that the prohibition reads",
                        "the assignment changes which records the constraint's collection of ${collectionRead.elementShape} records holds")
                }
            }
            for (creation in writes.creates) if (sameShape(collectionRead.elementShape, creation.shapes)) {
                moves += Move(creation.rule, Move.Kind.CREATE, creation.shape, null, null,
                    "the rule ${creation.rule} creates ${creation.shape} records, which the prohibition reads as a collection of ${collectionRead.elementShape} records")
            }
            for (deletion in writes.deletes) if (sameShape(collectionRead.elementShape, deletion.shapes)) {
                moves += Move(deletion.rule, Move.Kind.DELETE, deletion.shape, null, null,
                    "the rule ${deletion.rule} deletes ${deletion.shape} records, which the prohibition reads as a collection of ${collectionRead.elementShape} records",
                    "the rule deletes ${deletion.shape} records that the constraint reads as a collection")
            }
        }
        for (fieldRead in reads.fields) {
            if (!fieldRead.reachedThrough) continue
            for (deletion in writes.deletes) if (sameShape(fieldRead.owner, deletion.shapes)) {
                moves += Move(deletion.rule, Move.Kind.DELETE, deletion.shape, null, null,
                    "the rule ${deletion.rule} deletes ${deletion.shape} records, and the prohibition reads the field ${fieldRead.owner}.${fieldRead.name} through a link to such a record",
                    "the rule deletes ${deletion.shape} records that the constraint reads through a link")
            }
        }
        return moves.toList()
    }

    /**
     * The reason that some rule can move a prohibition whose expanded condition is [expanded], or null when no rule can.
     * The reason names the rule and what the rule writes, creates, or deletes.
     */
    fun reasonMoved(expanded: Condition): String? {
        writes.unresolved.firstOrNull()?.let { return "$it, so no prohibition is known to stay fixed" }
        val reads = Reads().also { it.readCondition(expanded) }
        reads.unknown?.let { return "$it, so the prohibition may be moved by a rule" }

        for (fieldRead in reads.fields) {
            writes.assigns.firstOrNull { it.field == fieldRead.name && sameShape(fieldRead.owner, it.shapes) }?.let {
                return "the rule ${it.rule} assigns ${it.written}, and the prohibition reads the field ${fieldRead.owner}.${fieldRead.name}"
            }
            if (updatedByAnyWrite(fieldRead)) {
                writes.assigns.firstOrNull { sameShape(fieldRead.owner, it.shapes) }?.let {
                    return "the rule ${it.rule} assigns ${it.written}, which updates the timestamp ${fieldRead.owner}.${fieldRead.name} that the prohibition reads"
                }
            }
        }
        for (collectionRead in reads.collections) {
            val link = collectionRead.relationship
            if (link != null) {
                writes.assigns.firstOrNull { it.field == link.field && sameShape(link.declaredOn, it.shapes) }?.let {
                    return "the rule ${it.rule} assigns ${it.written}, which changes the collection of ${collectionRead.elementShape} records that the prohibition reads"
                }
            }
            writes.creates.firstOrNull { sameShape(collectionRead.elementShape, it.shapes) }?.let {
                return "the rule ${it.rule} creates ${it.shape} records, which the prohibition reads as a collection of ${collectionRead.elementShape} records"
            }
            writes.deletes.firstOrNull { sameShape(collectionRead.elementShape, it.shapes) }?.let {
                return "the rule ${it.rule} deletes ${it.shape} records, which the prohibition reads as a collection of ${collectionRead.elementShape} records"
            }
        }
        for (fieldRead in reads.fields) {
            if (!fieldRead.reachedThrough) continue
            writes.deletes.firstOrNull { sameShape(fieldRead.owner, it.shapes) }?.let {
                return "the rule ${it.rule} deletes ${it.shape} records, and the prohibition reads the field ${fieldRead.owner}.${fieldRead.name} through a link to such a record"
            }
        }
        return null
    }
}
