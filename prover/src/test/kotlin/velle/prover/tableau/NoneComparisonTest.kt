package velle.prover.tableau

import velle.prover.conditions.Conditions
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import velle.Model
import velle.Parser

/**
 * Tests for the comparisons with the literal `none`. The runtime makes `x == none` true exactly when `x` is absent, and makes
 * `x in list` false whenever `x` is absent, even when the list holds `none`. Every spec is written inline.
 */
class NoneComparisonTest {
    private val spec = """
        shape Task as act {
          note: text?
        }
    """.trimIndent()

    private fun verdict(predicate: String): Verdict {
        val c = Conditions(Model(Parser.parse("$spec\nshape Probe = Task where $predicate")))
        return Tableau(c).canHold("Task", c.expanded(c.refinement("Probe")!!.condition))
    }

    private fun holds(note: String?, predicate: String): Boolean? {
        val c = Conditions(Model(Parser.parse("$spec\nshape Probe = Task where $predicate")))
        val values = mapOf<String, ExValue?>("note" to note?.let { ExText(it) })
        val example = Example(listOf(ExampleRecord(0, "Task", "a task", FieldValues(values))))
        return Evaluator(c).holds(example, 0, c.expanded(c.refinement("Probe")!!.condition))
    }

    @Test
    fun `equal to none clashes with some`() { assertIs<Verdict.Contradictory>(verdict("note == none and note is some")) }

    @Test
    fun `not equal to none clashes with none`() { assertIs<Verdict.Contradictory>(verdict("note != none and note is none")) }

    @Test
    fun `equal to none alone is possible`() { assertIs<Verdict.Possible>(verdict("note == none")) }

    @Test
    fun `none on the left reads the same`() { assertIs<Verdict.Contradictory>(verdict("none == note and note is some")) }

    @Test
    fun `membership with none is false for an absent value`() {
        assertIs<Verdict.Contradictory>(verdict("note in [\"a\", none] and note is none")) }

    @Test
    fun `negated membership with none holds for an absent value`() {
        assertIs<Verdict.Possible>(verdict("not (note in [\"a\", none]) and note is none")) }

    @Test
    fun `membership with none still excludes other texts`() {
        assertIs<Verdict.Contradictory>(verdict("note in [\"a\", none] and note == \"b\"")) }

    @Test
    fun `membership with only none never holds`() { assertIs<Verdict.Contradictory>(verdict("note in [none]")) }

    @Test
    fun `the evaluator matches the runtime`() {
        val cases = listOf(
            "note == none" to listOf(true, false, false),
            "note != none" to listOf(false, true, true),
            "note in [\"a\", none]" to listOf(false, true, false),
            "not (note in [\"a\", none])" to listOf(true, false, true),
        )
        for ((predicate, expected) in cases) {
            assertEquals(expected, listOf(null, "a", "b").map { holds(it, predicate) }, predicate)
        }
    }
}
