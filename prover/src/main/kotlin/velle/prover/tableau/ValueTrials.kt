package velle.prover.tableau

import velle.VType
import velle.prover.conditions.Always
import velle.prover.conditions.And
import velle.prover.conditions.Arithmetic
import velle.prover.conditions.Call
import velle.prover.conditions.Compare
import velle.prover.conditions.Condition
import velle.prover.conditions.Conditional
import velle.prover.conditions.DerivedValue
import velle.prover.conditions.Field
import velle.prover.conditions.InRefinement
import velle.prover.conditions.Literal
import velle.prover.conditions.Never
import velle.prover.conditions.Not
import velle.prover.conditions.Now
import velle.prover.conditions.Or
import velle.prover.conditions.Placeholder
import velle.prover.conditions.Present
import velle.prover.conditions.RecordValue
import velle.prover.conditions.Today
import velle.prover.conditions.Value

/*
 * Trying values for the forms that the tableau reads only as unknown values.
 *
 * The length of a text, `lowercase`, a blank test, a pattern built from pieces, a joined text, a text read as a number, and a product
 * of two fields are each one unknown value to the tableau, so a branch that holds such a form is never shown possible by the
 * tableau's own reasoning. The forms are easy to evaluate, though, so the closing step tries values: a few texts for each text field
 * that the forms read, chosen from the literals, the lengths, and the pieces that the forms name. The evaluator is the judge, as
 * everywhere in the closing step: only an example that meets every part of the question and every constraint in use makes the branch
 * possible. A branch for which no tried value works stays unanswered, so the trials never turn a wrong answer into a right one.
 */

/** A text field of one record of a branch: the [node] that stands for the record, and the [field]'s name. */
internal data class TextField(val node: Int, val field: String)

/** The texts chosen for some text fields of an example, in place of the texts that the example builder would choose by itself. */
internal class TextChoices private constructor(private val textByField: LinkedHashMap<TextField, String>) {
    constructor() : this(LinkedHashMap())

    /** The text chosen for [field], or null when the example builder chooses the text. */
    fun textFor(field: TextField): String? = textByField[field]

    /** Every field that has a chosen text, with the text. */
    fun forEach(action: (TextField, String) -> Unit) = textByField.forEach(action)

    /** These choices, with [text] chosen for [field] as well. */
    fun with(field: TextField, text: String): TextChoices = TextChoices(LinkedHashMap(textByField).apply { put(field, text) })
}

/** What the blockers of a finished branch read, gathered once, so that the trials know which fields to vary and which texts to try. */
internal class ValueForms private constructor(
    /** The text fields of the branch's records that the forms read, in the order first read. */
    val textFields: List<TextField>,
    /** The text literals that the forms name. */
    private val texts: List<String>,
    /** The whole numbers that the forms name, which may be lengths of texts or values of texts read as numbers. */
    private val wholeNumbers: List<Long>,
    /** The joined texts that the forms build, each as its runs and pieces in order. */
    private val joins: List<List<Value>>,
) {
    /**
     * The texts to try for a field, given the [baseText] that the example builder chose for each field. The list starts with the
     * plain texts that meet most tests, then the literals and their variants, then texts of each length the forms name, then the
     * digits of each number, then the texts of the other fields and the joined texts built from them, so that two texts can be made
     * equal and a text can match a pattern made of pieces.
     */
    fun candidates(baseText: (TextField) -> String?): List<String> {
        val found = LinkedHashSet<String>()
        found += listOf("a", "A", "AB", "", " ", "a-b")
        for (text in texts) {
            found += text
            found += text.lowercase()
            found += text.uppercase()
            found += text + "x"
            found += withoutAnchors(text)
        }
        for (number in wholeNumbers.filter { it in 0..MAX_LENGTH_TRIED }) {
            for (length in listOf(number - 1, number, number + 1).filter { it >= 0 }) found += "a".repeat(length.toInt())
        }
        for (number in wholeNumbers) for (near in listOf(number - 1, number, number + 1)) found += near.toString()
        for (field in textFields) baseText(field)?.let { found += it }
        for (join in joins) joinedText(join, baseText)?.let { found += it; found += withoutAnchors(it) }
        return found.toList()
    }

    /** The joined text of [pieces] when each field among them takes its base text, or null when a piece is not a text the trials know. */
    private fun joinedText(pieces: List<Value>, baseText: (TextField) -> String?): String? = buildString {
        for (piece in pieces) {
            val plain = plainValue(piece)
            when {
                plain is Literal && plain.kind == "text" -> append(plain.text)
                else -> append(textFieldOf(plain)?.let(baseText) ?: return null)
            }
        }
    }

    private fun withoutAnchors(pattern: String): String = pattern.removePrefix("^").removeSuffix("$")

    companion object {
        /** The longest text that the trials build for a length that a form names. */
        private const val MAX_LENGTH_TRIED = 200L

        /**
         * What [blockers] read, or null when a blocker reads something the trials cannot vary: a count, a sum, a selection, a part that
         * the resolver could not read, or a record that is not a node of the branch.
         */
        fun of(blockers: List<Condition>): ValueForms? {
            val gathering = Gathering()
            if (!blockers.all { gathering.condition(it) }) return null
            return ValueForms(gathering.textFields.toList(), gathering.texts.toList(), gathering.wholeNumbers.toList(), gathering.joins)
        }

        /** The text field of a node that [value] reads directly, or null when the value is anything else. */
        fun textFieldOf(value: Value): TextField? {
            val field = plainValue(value) as? Field ?: return null
            val owner = (field.of as? RecordValue)?.record as? Placeholder ?: return null
            val type = (field.type as? VType.Optional)?.inner ?: field.type
            return if (type == VType.Text) TextField(owner.id, field.name) else null
        }
    }

    /** Walks the blockers, collecting what they read, and answers false for a form the trials cannot vary. */
    private class Gathering {
        val textFields = LinkedHashSet<TextField>()
        val texts = LinkedHashSet<String>()
        val wholeNumbers = LinkedHashSet<Long>()
        val joins = ArrayList<List<Value>>()

        fun condition(condition: Condition): Boolean = when (condition) {
            Always, Never -> true
            is And -> condition.parts.all { condition(it) }
            is Or -> condition.parts.all { condition(it) }
            is Not -> condition(condition.inner)
            is Compare -> value(condition.left) && value(condition.right)
            is Present -> value(condition.value)
            is InRefinement -> condition.record is RecordValue
            else -> false
        }

        fun value(value: Value): Boolean = when (value) {
            is Literal -> {
                literal(value)
                true
            }
            is Field -> field(value)
            is DerivedValue -> value(value.definition)
            is Arithmetic -> value(value.left) && value(value.right)
            is Call -> call(value)
            is Conditional -> condition(value.condition) && value(value.then) && value(value.otherwise)
            is RecordValue -> value.record is Placeholder
            Now, Today -> true
            else -> false
        }

        private fun literal(literal: Literal) {
            when (literal.kind) {
                "text" -> texts += literal.text
                "integer" -> literal.text.replace("_", "").toLongOrNull()?.let { wholeNumbers += it }
            }
        }

        private fun field(field: Field): Boolean {
            if (field.derived) return false
            textFieldOf(field)?.let { textFields += it }
            return field.of is RecordValue && (field.of as RecordValue).record is Placeholder
        }

        private fun call(call: Call): Boolean {
            if (call.isJoin || call.isPattern) joins += call.args
            return call.args.all { value(it) }
        }
    }
}

/**
 * The order in which the trials try texts: first the [base] choices, then one field at a time changed through the [candidates], then two
 * fields at a time, never more than [limit] choices in all.
 */
internal fun trialChoices(fields: List<TextField>, candidates: List<String>, base: TextChoices, limit: Int): Sequence<TextChoices> = sequence {
    val oneChanged = fields.asSequence().flatMap { field -> candidates.asSequence().map { text -> base.with(field, text) } }
    val twoChanged = fields.indices.asSequence().flatMap { first ->
        (first + 1 until fields.size).asSequence().flatMap { second ->
            candidates.asSequence().flatMap { firstText ->
                candidates.asSequence().map { secondText -> base.with(fields[first], firstText).with(fields[second], secondText) }
            }
        }
    }
    yieldAll((sequenceOf(base) + oneChanged + twoChanged).take(limit))
}
