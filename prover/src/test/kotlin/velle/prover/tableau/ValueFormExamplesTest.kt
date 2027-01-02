package velle.prover.tableau

import velle.prover.conditions.Conditions
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import velle.Model
import velle.Parser

/**
 * A condition that reads the length of a text, a pattern built from pieces, a blank test, `lowercase`, a joined text, or a product of two
 * fields is one the tableau reads only as an unknown value. The tableau then tries values for the texts and the numbers that those forms
 * read, and calls the question possible when the evaluator accepts an example. A condition that no value meets stays unanswered.
 */
class ValueFormExamplesTest {
    private val base = """
        shape Coupon as act {
          code: text
          label: text
          prefix: text
          note: text?
        }
        shape Line as act {
          quantity: decimal
          price: decimal
        }
    """.trimIndent()

    private fun probe(shape: String, predicate: String): Verdict {
        val conditions = Conditions(Model(Parser.parse("$base\nshape Probe = $shape where $predicate")))
        val condition = conditions.expanded(conditions.refinement("Probe")!!.condition)
        return Tableau(conditions).canHold(shape, condition)
    }

    private fun shown(verdict: Verdict) = verdict.lines().joinToString("\n")

    /** The verdict is possible, with an example that the evaluator accepted, and the example's subject holds [check]. */
    private fun assertExample(shape: String, predicate: String, check: (Map<String, Any?>) -> Boolean = { true }) {
        val verdict = probe(shape, predicate)
        val possible = assertIs<Verdict.Possible>(verdict, "$predicate should be possible with an example:\n${shown(verdict)}")
        val example = assertNotNull(possible.sketch.example, "$predicate should carry a checked example:\n${shown(verdict)}")
        val subject = example.records.first { it.id == 0 }
        val fields = subject.values.associate { (field, value) -> field to plain(value) }
        assertTrue(check(fields), "the example of $predicate does not show what the condition asks:\n$example")
    }

    private fun plain(value: ExValue?): Any? = when (value) {
        is ExText -> value.text
        is ExNumber -> value.value
        else -> value
    }

    @Test
    fun `the length of a text gets a text that long`() {
        assertExample("Coupon", "length(code) >= 40") { fields -> (fields["code"] as String).length >= 40 }
        assertExample("Coupon", "length(code) > 3 and length(label) < 2")
    }

    @Test
    fun `a text that must not be blank gets a text that is not blank`() {
        assertExample("Coupon", "not (code is empty)") { fields -> (fields["code"] as String).isNotBlank() }
    }

    @Test
    fun `lowercase of a text that must differ from a word gets a text`() {
        assertExample("Coupon", "lowercase(code) != \"A\"")
        assertExample("Coupon", "lowercase(code) == lowercase(label)")
    }

    @Test
    fun `a pattern built from pieces gets a text that matches the pieces`() {
        assertExample("Coupon", "code matches \"^\${prefix}-\${label}$\"")
    }

    @Test
    fun `a piece of a pattern is read as its characters, as the runtime reads the piece`() {
        val conditions = Conditions(Model(Parser.parse("$base\nshape Probe = Coupon where code matches \"^\${prefix}-1$\"")))
        val condition = conditions.expanded(conditions.refinement("Probe")!!.condition)
        val evaluator = Evaluator(conditions)
        fun coupon(code: String, prefix: String) =
            Example(listOf(ExampleRecord(0, "Coupon", "a coupon", FieldValues(mapOf("code" to ExText(code), "label" to ExText("l"), "prefix" to ExText(prefix), "note" to null)))))
        assertEquals(true, evaluator.holds(coupon("a.b-1", "a.b"), 0, condition))
        // The dot of the piece is a dot, not "any character", so a text with another character in its place does not match.
        assertEquals(false, evaluator.holds(coupon("axb-1", "a.b"), 0, condition))
    }

    @Test
    fun `a joined text compared with a joined text gets pieces that make the two equal`() {
        assertExample("Coupon", "\"\${prefix}-1\" == \"\${label}-1\"")
    }

    @Test
    fun `a text read as a number gets the digits of a number`() {
        assertExample("Coupon", "number(code) > 3")
    }

    @Test
    fun `a product of two fields gets factors whose product meets the comparison`() {
        assertExample("Line", "quantity * price > 0")
    }

    @Test
    fun `a condition no value meets stays unanswered`() {
        assertIs<Verdict.NoClashFound>(probe("Coupon", "lowercase(code) == \"A\""))
        assertIs<Verdict.Contradictory>(probe("Coupon", "length(code) > 3 and length(code) < 2"))
    }
}
