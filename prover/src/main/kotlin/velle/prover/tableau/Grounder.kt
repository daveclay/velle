package velle.prover.tableau

import velle.prover.conditions.Collection
import velle.prover.conditions.Condition
import velle.prover.conditions.Element
import velle.prover.conditions.Field
import velle.prover.conditions.Latest
import velle.prover.conditions.Placeholder
import velle.prover.conditions.RecordValue
import velle.prover.conditions.Rewriter
import velle.prover.conditions.Subject
import velle.prover.conditions.Value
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

    override fun value(value: Value): Value {
        if (value is RecordValue) return groundedRecord(value)
        val rebuilt = super.value(value)
        if (select != null && rebuilt is Latest && depth == 0 && !hasFreeElement(rebuilt)) return select.invoke(rebuilt)
        if (follow != null && rebuilt is Field && !rebuilt.derived && holdsOneRecord(rebuilt.type)) {
            val of = rebuilt.of
            if (of is RecordValue && of.record is Placeholder) {
                follow.invoke(of.record, rebuilt)?.let { return RecordValue(it) }
            }
        }
        return rebuilt
    }

    /** The record reference with `this`, a free element, or the bound element replaced by its placeholder, or the reference unchanged. */
    private fun groundedRecord(value: RecordValue): Value {
        val record = value.record
        if (record is Subject && subject != null) return RecordValue(subject)
        if (record is Element) {
            if (bound != null && record.up == depth - 1) return RecordValue(bound)
            if (record.up >= depth && record.up - depth < env.size) return RecordValue(env[record.up - depth])
        }
        return value
    }

    private fun holdsOneRecord(type: VType) = type !is VType.Coll && type.instanceShape() != null

    /** The condition of [filteredCollection]'s `where`, rewritten at the right depth, or null when the collection has no `where`. */
    fun whereOf(filteredCollection: Collection): Condition? = collection(filteredCollection).where
}

/** Finds the first placeholder that a condition or value mentions, reading from left to right. */
internal class PlaceholderFinder : Rewriter() {
    var first: Placeholder? = null
        private set

    override fun value(value: Value): Value {
        if (first == null && value is RecordValue && value.record is Placeholder) first = value.record as Placeholder
        return super.value(value)
    }
}

internal fun firstPlaceholder(condition: Condition): Placeholder? = PlaceholderFinder().also { it.condition(condition) }.first
internal fun firstPlaceholder(value: Value): Placeholder? = PlaceholderFinder().also { it.value(value) }.first

/** Replaces every placeholder named in [map] by another placeholder. The tableau uses this after it merges two nodes. */
internal class Renamer(private val map: (Placeholder) -> Placeholder) : Rewriter() {
    override fun value(value: Value): Value =
        if (value is RecordValue && value.record is Placeholder) RecordValue(map(value.record as Placeholder)) else super.value(value)
}

/**
 * Whether a condition still reads a field that holds a record. After grounding, a field of a present record is replaced by a node,
 * unless the branch decided the link to be absent. The shape of the condition does not say which case applies, so a caller that
 * needs the answer asks the branch (see [Branch.isDecidedAbsent]).
 */
internal fun mentionsRecordField(condition: Condition): Boolean {
    val finder = object : Rewriter() {
        var found = false
        override fun value(value: Value): Value {
            if (value is Field && holdsOneRecord(value)) found = true
            return super.value(value)
        }
    }
    finder.condition(condition)
    return finder.found
}

/** Whether a selection still reads an element of a collection that encloses the selection, which means that the selection is not yet about particular records. */
internal fun hasFreeElement(selection: Latest): Boolean {
    val finder = object : Rewriter() {
        var found = false
        override fun element(element: Element): Element {
            if (element.up >= depth) found = true
            return element
        }
    }
    finder.value(selection)
    return finder.found
}

/** A derived value is the same value as its definition, so this function returns the definition, looking through nested derived values. */
internal fun plainValue(value: Value): Value = if (value is velle.prover.conditions.DerivedValue) plainValue(value.definition) else value
