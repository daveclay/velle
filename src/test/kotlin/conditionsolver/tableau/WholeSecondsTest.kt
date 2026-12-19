package conditionsolver.tableau

import conditionsolver.conditions.Conditions
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import velle.Model
import velle.Parser

/**
 * Tests that the reasoning knows that a duration holds whole seconds, so that no duration lies strictly between two neighbouring
 * seconds. Every spec is written inline.
 */
class WholeSecondsTest {
    private val spec = """
        shape Job {
          s: duration
          t: duration
          n: integer
          startedAt: DateTime
          endedAt: DateTime
        }
    """.trimIndent()

    private fun probe(predicate: String): Verdict {
        val c = Conditions(Model(Parser.parse("$spec\nshape Probe = Job where $predicate")))
        return Tableau(c).canHold("Job", c.expanded(c.refinement("Probe")!!.condition))
    }

    private fun assertContradictory(predicate: String) {
        val v = probe(predicate)
        assertIs<Verdict.Contradictory>(v, predicate + "\n" + v.lines().joinToString("\n"))
    }

    @Test
    fun `no duration lies between 90 and 91 seconds`() {
        val v = probe("s > 90 seconds and s < 91 seconds")
        assertIs<Verdict.Contradictory>(v)
        println(v.lines().joinToString("\n"))
        assertEquals(true, v.explanation.any { "above 90 seconds and below 91 seconds" in it && "no whole number of seconds fits" in it }, v.explanation.toString())
    }

    @Test
    fun `a duration between 90 and 92 seconds is 91 seconds, and the evaluator checks the example`() {
        val v = probe("s > 90 seconds and s < 92 seconds")
        assertIs<Verdict.Possible>(v, v.lines().joinToString("\n"))
        assertNull(v.sketch.unchecked, v.lines().joinToString("\n"))
        val example = assertNotNull(v.sketch.example)
        println(example)
        // The example prints a duration in days, and 91 seconds is 91/86400 days.
        assertEquals(true, example.toString().contains("s=0.00105324074074"), example.toString())
    }

    @Test
    fun `no duration lies between a day and a day and a second`() {
        assertContradictory("s > 1 days and s < 1 days + 1 seconds")
    }

    @Test
    fun `a sum of two durations holds whole seconds as well`() {
        assertContradictory("s + t > 90 seconds and s + t < 91 seconds")
    }

    @Test
    fun `a difference of two date-times is not read as whole seconds`() {
        val v = probe("endedAt - startedAt > 90 seconds and endedAt - startedAt < 91 seconds")
        assertEquals(false, v is Verdict.Contradictory, v.lines().joinToString("\n"))
    }

    @Test
    fun `an integer field behaves as before`() {
        assertContradictory("n > 1 and n < 2")
        val v = probe("n > 1 and n < 3")
        assertIs<Verdict.Possible>(v, v.lines().joinToString("\n"))
        assertNull(v.sketch.unchecked)
    }
}
