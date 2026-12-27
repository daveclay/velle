package conditionsolver.tableau

import conditionsolver.conditions.AllOf
import conditionsolver.conditions.Always
import conditionsolver.conditions.And
import conditionsolver.conditions.Arithmetic
import conditionsolver.conditions.AtLeast
import conditionsolver.conditions.AtMost
import conditionsolver.conditions.Call
import conditionsolver.conditions.Collection
import conditionsolver.conditions.Compare
import conditionsolver.conditions.Condition
import conditionsolver.conditions.Conditional
import conditionsolver.conditions.Count
import conditionsolver.conditions.Defined
import conditionsolver.conditions.DerivedHolds
import conditionsolver.conditions.DerivedValue
import conditionsolver.conditions.Field
import conditionsolver.conditions.InRefinement
import conditionsolver.conditions.Latest
import conditionsolver.conditions.Literal
import conditionsolver.conditions.Never
import conditionsolver.conditions.Not
import conditionsolver.conditions.Now
import conditionsolver.conditions.Or
import conditionsolver.conditions.Present
import conditionsolver.conditions.RecordValue
import conditionsolver.conditions.Related
import conditionsolver.conditions.Relationship
import conditionsolver.conditions.Sum
import conditionsolver.conditions.Today
import conditionsolver.conditions.UnresolvedCondition
import conditionsolver.conditions.UnresolvedSource
import conditionsolver.conditions.UnresolvedValue
import conditionsolver.conditions.Value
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

        fun condition(c: Condition) {
            when (c) {
                Always, Never -> {}
                is And -> c.parts.forEach { condition(it) }
                is Or -> c.parts.forEach { condition(it) }
                is Not -> condition(c.inner)
                is Compare -> { value(c.left); value(c.right) }
                is Present -> value(c.value)
                is InRefinement -> {
                    value(c.record)
                    // A base shape has no definition to read: a record is of the shape or not, and no rule changes that.
                    if (c.name !in model.shapes) unknown = unknown ?: "the condition tests membership of ${c.name}, whose definition was not expanded"
                }
                is AtLeast -> collection(c.collection)
                is AtMost -> collection(c.collection)
                is Defined -> { value(c.record); condition(c.definition) }
                is DerivedHolds -> { value(c.field.of); condition(c.definition) }
                is UnresolvedCondition -> unknown = unknown ?: "the condition has an unresolved part: ${c.why}"
            }
        }

        fun value(v: Value) {
            when (v) {
                is RecordValue, is Literal, Now, Today -> {}
                is Field -> {
                    value(v.of)
                    if (!v.derived) fields += FieldRead(v.owner, v.name, v.of !is RecordValue, (v.of as? RecordValue)?.record is conditionsolver.conditions.Subject, readDirectly = true)
                }
                is Arithmetic -> { value(v.left); value(v.right) }
                is Call -> v.args.forEach { value(it) }
                is DerivedValue -> { value(v.field.of); value(v.definition) }
                is Count -> collection(v.collection)
                is Sum -> {
                    collection(v.collection)
                    v.field?.let { fields += FieldRead(v.collection.elementShape, it, false) }
                }
                is Latest -> {
                    collection(v.collection)
                    v.keys.forEach { fields += FieldRead(v.collection.elementShape, it, false) }
                }
                is Conditional -> { condition(v.condition); value(v.then); value(v.otherwise) }
                is UnresolvedValue -> unknown = unknown ?: "the condition has an unresolved part: ${v.why}"
            }
        }

        fun collection(c: Collection) {
            when (val s = c.source) {
                is Related -> { value(s.from); collections += CollectionRead(c.elementShape, s.relationship) }
                is AllOf -> collections += CollectionRead(c.elementShape, null)
                is UnresolvedSource -> unknown = unknown ?: "the condition has an unresolved collection: ${s.why}"
            }
            c.where?.let { condition(it) }
        }
    }

    /** Two shape names are the same shape for this purpose when they are equal or share a base shape. */
    private fun sameShape(a: String, bs: Set<String>): Boolean = a in bs || model.basesOf(a).any { it in bs }

    /** Whether the field is one that the language stores by itself, when any write to a record of the shape updates the field. */
    private fun updatedByAnyWrite(f: FieldRead) = model.membersOf(f.owner)[f.name]?.timestamp == true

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
        enum class Kind { ASSIGN, CREATE, DELETE }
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
            out += Move(rule, Move.Kind.ASSIGN, "?", null, null, "the rule $rule has a write that the tableau cannot resolve", "the rule has a write that the tableau cannot resolve")
        }
        for (f in reads.fields) {
            for (a in writes.assigns) {
                if (a.field == f.name && sameShape(f.owner, a.shapes)) {
                    val why = if (f.onSubject) null else "the constraint reads the field ${f.owner}.${f.name} of a record that it reaches through another record or a collection"
                    out += Move(a.rule, Move.Kind.ASSIGN, f.owner, a.field, a.written,
                        "the rule ${a.rule} assigns ${a.written}, and the constraint reads the field ${f.owner}.${f.name}", why, readThroughLink = f.readDirectly && !f.onSubject)
                }
                if (updatedByAnyWrite(f) && sameShape(f.owner, a.shapes)) {
                    out += Move(a.rule, Move.Kind.ASSIGN, f.owner, a.field, a.written,
                        "the rule ${a.rule} assigns ${a.written}, which updates the timestamp ${f.owner}.${f.name} that the constraint reads",
                        "the constraint reads the timestamp ${f.owner}.${f.name}, which every write to the record updates")
                }
            }
        }
        if (base != null) for (cr in writes.creates) if (sameShape(base, cr.shapes)) {
            out += Move(cr.rule, Move.Kind.CREATE, cr.shape, null, null,
                "the rule ${cr.rule} creates ${cr.shape} records, and the constraint is about ${base} records")
        }
        for (c in reads.collections) {
            val link = c.relationship
            if (link != null) for (a in writes.assigns) {
                if (a.field == link.field && sameShape(link.declaredOn, a.shapes)) {
                    out += Move(a.rule, Move.Kind.ASSIGN, link.declaredOn, a.field, a.written,
                        "the rule ${a.rule} assigns ${a.written}, which changes the collection of ${c.elementShape} records that the constraint reads",
                        "the assignment changes which records the constraint's collection of ${c.elementShape} records holds")
                }
            }
            for (cr in writes.creates) if (sameShape(c.elementShape, cr.shapes)) {
                out += Move(cr.rule, Move.Kind.CREATE, cr.shape, null, null,
                    "the rule ${cr.rule} creates ${cr.shape} records, which the constraint reads as a collection of ${c.elementShape} records")
            }
            for (d in writes.deletes) if (sameShape(c.elementShape, d.shapes)) {
                out += Move(d.rule, Move.Kind.DELETE, d.shape, null, null,
                    "the rule ${d.rule} deletes ${d.shape} records, which the constraint reads as a collection of ${c.elementShape} records",
                    "the rule deletes ${d.shape} records that the constraint reads as a collection", deletesFromCollection = true)
            }
        }
        for (f in reads.fields) {
            if (!f.reachedThrough) continue
            for (d in writes.deletes) if (sameShape(f.owner, d.shapes)) {
                out += Move(d.rule, Move.Kind.DELETE, d.shape, null, null,
                    "the rule ${d.rule} deletes ${d.shape} records, and the constraint reads the field ${f.owner}.${f.name} through a link to such a record",
                    "the rule deletes ${d.shape} records that the constraint reads through a link")
            }
        }
        return out.toList()
    }

    /**
     * The reason that some rule can move a constraint whose expanded condition is [expanded], or null when no rule can.
     * The reason names the rule and what the rule writes, creates, or deletes.
     */
    fun reasonMoved(expanded: Condition): String? {
        writes.unresolved.firstOrNull()?.let { return "$it, so no constraint is known to stay fixed" }
        val reads = Reads().also { it.condition(expanded) }
        reads.unknown?.let { return "$it, so the constraint may be moved by a rule" }

        for (f in reads.fields) {
            writes.assigns.firstOrNull { it.field == f.name && sameShape(f.owner, it.shapes) }?.let {
                return "the rule ${it.rule} assigns ${it.written}, and the constraint reads the field ${f.owner}.${f.name}"
            }
            if (updatedByAnyWrite(f)) {
                writes.assigns.firstOrNull { sameShape(f.owner, it.shapes) }?.let {
                    return "the rule ${it.rule} assigns ${it.written}, which updates the timestamp ${f.owner}.${f.name} that the constraint reads"
                }
            }
        }
        for (c in reads.collections) {
            val link = c.relationship
            if (link != null) {
                writes.assigns.firstOrNull { it.field == link.field && sameShape(link.declaredOn, it.shapes) }?.let {
                    return "the rule ${it.rule} assigns ${it.written}, which changes the collection of ${c.elementShape} records that the constraint reads"
                }
            }
            writes.creates.firstOrNull { sameShape(c.elementShape, it.shapes) }?.let {
                return "the rule ${it.rule} creates ${it.shape} records, which the constraint reads as a collection of ${c.elementShape} records"
            }
            writes.deletes.firstOrNull { sameShape(c.elementShape, it.shapes) }?.let {
                return "the rule ${it.rule} deletes ${it.shape} records, which the constraint reads as a collection of ${c.elementShape} records"
            }
        }
        for (f in reads.fields) {
            if (!f.reachedThrough) continue
            writes.deletes.firstOrNull { sameShape(f.owner, it.shapes) }?.let {
                return "the rule ${it.rule} deletes ${it.shape} records, and the constraint reads the field ${f.owner}.${f.name} through a link to such a record"
            }
        }
        return null
    }
}
