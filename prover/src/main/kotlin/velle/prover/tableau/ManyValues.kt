package velle.prover.tableau

import velle.prover.conditions.Call
import velle.prover.conditions.Compare
import velle.prover.conditions.CompareOp
import velle.prover.conditions.Field
import velle.prover.conditions.Literal
import velle.prover.conditions.Not
import velle.prover.conditions.Placeholder
import velle.prover.conditions.RecordValue

/*
 * Reasoning about a field that holds many plain texts (`tags: many text`).
 *
 * Two tests read such a field: `tags is empty` and `tags contains "x"`. The runtime reads the first as "the collection holds no word", and the
 * second as "some word of the collection equals the text" (`evalIs` and the `contains` case of `evalBinary` in Velle's Evaluator). Each test is
 * one yes-or-no unknown about one field of one record. The only fact that links the tests is that a collection which holds a word is not empty,
 * so the tests clash only when one field must be empty and must hold a word. Two tests that ask the same question are the same unknown, and the
 * equality reasoning (see Equalities.kt) already finds a test that must hold and must not hold.
 *
 * A test of any other form, such as a word that comes from another field, is not read here, and the branch stays unsettled as it did before.
 * The example builder (see ExampleBuilder in Closing.kt) uses the same reading to give the field the words that the branch needs.
 */

/** One test of a `many` of texts that the branch holds. [word] is null for the test of emptiness. The test must hold when [positive], and must not hold when it is not. */
internal class ManyTest(val entry: Entry, val field: Field, val word: String?, val positive: Boolean)

internal object ManyValues {
    /** The test that the entry states, or null when the entry is not a test of a `many` of texts that this reasoning reads. */
    fun read(entry: Entry): ManyTest? {
        val condition = entry.cond
        val compare = (if (condition is Not) condition.inner else condition) as? Compare ?: return null
        val call = compare.left as? Call ?: return null
        val field = call.manyField ?: return null
        val literal = (compare.right as? Literal)?.takeIf { it.kind == "boolean" } ?: return null
        if (compare.op != CompareOp.EQ && compare.op != CompareOp.NE) return null
        val holds = (compare.op == CompareOp.EQ) == (literal.text == "true")
        val negated = (condition is Not) == holds
        val word = if (call.isEmptyTest) null else (call.args[1] as Literal).text
        return ManyTest(entry, field, word, !negated)
    }

    /** The tests of the entries that read a `many` of texts. */
    fun testsOf(entries: List<Entry>): List<ManyTest> = entries.mapNotNull { read(it) }

    /**
     * The clash of the tests: the sentence that says why the tests clash, with the entries that the sentence rests on, or null when the tests do not clash.
     * [say] writes an entry as the report writes it, with the part of the question that the entry came from.
     */
    fun clashOf(tests: List<ManyTest>, say: (Entry) -> String): Clash? {
        for (own in tests.groupBy { it.field }.values) {
            val empty = own.firstOrNull { it.word == null && it.positive } ?: continue
            val holds = own.firstOrNull { it.word != null && it.positive } ?: continue
            return Clash(
                listOf("${say(empty.entry)} and ${say(holds.entry)} cannot hold together, because a collection that holds a word is not empty."),
                listOf(empty.entry, holds.entry),
            )
        }
        return null
    }

    /**
     * The words that the example gives the field [name] of the node [node]: every word that the branch says the field holds, and one more word
     * when the branch says the field is not empty and names no word that it holds. A word that the branch forbids is never chosen.
     */
    fun wordsFor(tests: List<ManyTest>, node: Int, name: String): List<String> {
        val own = tests.filter { it.field.name == name && ((it.field.of as? RecordValue)?.record as? Placeholder)?.id == node }
        val words = own.filter { it.word != null && it.positive }.map { it.word!! }.distinct()
        if (words.isNotEmpty() || own.none { it.word == null && !it.positive }) return words
        val forbidden = own.filter { it.word != null && !it.positive }.map { it.word }.toSet()
        var number = 1
        while ("text $number" in forbidden) number++
        return listOf("text $number")
    }
}
