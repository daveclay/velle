package velle.conditionsolver.tableau

import velle.conditionsolver.conditions.Collection
import velle.conditionsolver.conditions.Condition
import velle.conditionsolver.conditions.Element
import velle.conditionsolver.conditions.Field
import velle.conditionsolver.conditions.Latest
import velle.conditionsolver.conditions.Placeholder
import velle.conditionsolver.conditions.RecordValue
import velle.conditionsolver.conditions.Rewriter
import velle.conditionsolver.conditions.Subject
import velle.conditionsolver.conditions.Value
import velle.VType

/**
 * Replaces the record references of a condition by placeholder nodes. This is called grounding.
 *
 * Three kinds of reference can be replaced, and each is optional:
 * - `this` ([Subject]) becomes [subject].
 * - A free element reference, one whose index reaches past the collections inside the condition
 *   (`up >= depth`), becomes `env[up - depth]`. The list [env] starts with the innermost enclosing collection.
 * - When [bound] is given, the element of the collection whose `where` is being rewritten becomes
 *   [bound]. This is how the tableau puts a new node in place of the element. The rewriter must be
 *   started with [collection] on that collection, so that the depth is counted correctly.
 *
 * A reference that stays inside the condition (`up < depth`) is never touched.
 *
 * Whenever [follow] is given, a field that holds a single record, read from a placeholder, is replaced
 * by the placeholder that the field leads to. This makes `this.invoice` the same node wherever the
 * path is written.
 */
internal class Grounder(
    private val subject: Placeholder? = null,
    private val env: List<Placeholder> = emptyList(),
    private val bound: Placeholder? = null,
    private val follow: ((Placeholder, Field) -> Placeholder?)? = null,
    /**
     * Turns a selection (`latest(...)`) that has no element reference reaching outside itself into the record that the branch decided the
     * selection leads to. Called only for a selection read at the top level of the condition, and not inside the `where` of another collection.
     */
    private val select: ((Latest) -> Value)? = null,
) : Rewriter() {

    override fun value(v: Value): Value {
        if (v is RecordValue) {
            val r = v.record
            if (r is Subject && subject != null) return RecordValue(subject)
            if (r is Element) {
                if (bound != null && r.up == depth - 1) return RecordValue(bound)
                if (r.up >= depth && r.up - depth < env.size) return RecordValue(env[r.up - depth])
            }
            return v
        }
        val rebuilt = super.value(v)
        if (select != null && rebuilt is Latest && depth == 0 && !hasFreeElement(rebuilt)) return select.invoke(rebuilt)
        if (follow != null && rebuilt is Field && !rebuilt.derived && holdsOneRecord(rebuilt.type)) {
            val of = rebuilt.of
            if (of is RecordValue && of.record is Placeholder) {
                follow.invoke(of.record, rebuilt)?.let { return RecordValue(it) }
            }
        }
        return rebuilt
    }

    private fun holdsOneRecord(type: VType) = type !is VType.Coll && type.instanceShape() != null

    /** The condition of [c]'s `where`, rewritten at the right depth, or null when the collection has no `where`. */
    fun whereOf(c: Collection): Condition? = collection(c).where
}

/** Finds the first placeholder that a condition or value mentions, reading from left to right. */
internal class PlaceholderFinder : Rewriter() {
    var first: Placeholder? = null
        private set

    override fun value(v: Value): Value {
        if (first == null && v is RecordValue && v.record is Placeholder) first = v.record as Placeholder
        return super.value(v)
    }
}

internal fun firstPlaceholder(c: Condition): Placeholder? = PlaceholderFinder().also { it.condition(c) }.first
internal fun firstPlaceholder(v: Value): Placeholder? = PlaceholderFinder().also { it.value(v) }.first

/** Replaces every placeholder named in [map] by another placeholder. The tableau uses this after it merges two nodes. */
internal class Renamer(private val map: (Placeholder) -> Placeholder) : Rewriter() {
    override fun value(v: Value): Value =
        if (v is RecordValue && v.record is Placeholder) RecordValue(map(v.record as Placeholder)) else super.value(v)
}

/**
 * Whether a condition still reads a field that holds a record. After grounding, a field of a present record is replaced by a node,
 * unless the branch decided the link to be absent. The shape of the condition does not say which case applies, so a caller that
 * needs the answer asks the branch (see [Branch.isDecidedAbsent]).
 */
internal fun mentionsRecordField(c: Condition): Boolean {
    val finder = object : Rewriter() {
        var found = false
        override fun value(v: Value): Value {
            if (v is Field && holdsOneRecord(v)) found = true
            return super.value(v)
        }
    }
    finder.condition(c)
    return finder.found
}

/** Whether a selection still reads an element of a collection that encloses the selection, which means that the selection is not yet about particular records. */
internal fun hasFreeElement(l: Latest): Boolean {
    val finder = object : Rewriter() {
        var found = false
        override fun element(e: Element): Element {
            if (e.up >= depth) found = true
            return e
        }
    }
    finder.value(l)
    return finder.found
}

/** A derived value is the same value as its definition, so this function returns the definition, looking through nested derived values. */
internal fun plainValue(v: Value): Value = if (v is velle.conditionsolver.conditions.DerivedValue) plainValue(v.definition) else v
