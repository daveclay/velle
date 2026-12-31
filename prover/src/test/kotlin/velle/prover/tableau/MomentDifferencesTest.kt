package velle.prover.tableau

import velle.prover.conditions.Conditions
import java.math.BigDecimal
import java.math.MathContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import velle.Model
import velle.Parser

/**
 * Tests the difference of two date-times, and of two times of day, which Velle's runtime cuts toward zero to whole seconds. Every spec is
 * written inline.
 */
class MomentDifferencesTest {
    private val spec = """
        shape Job {
          startedAt: DateTime
          endedAt: DateTime
          opensAt: time
          closesAt: time
          begins: Date
          ends: Date
          other: DateTime
          fourth: DateTime
          fifth: DateTime
        }
    """.trimIndent()

    private fun conditions(predicate: String) = Conditions(Model(Parser.parse("$spec\nshape Probe = Job where $predicate")))

    private fun probe(predicate: String): Verdict {
        val c = conditions(predicate)
        return Tableau(c).canHold("Job", c.expanded(c.refinement("Probe")!!.condition))
    }

    private fun assertContradictory(predicate: String) {
        val v = probe(predicate)
        assertIs<Verdict.Contradictory>(v, predicate + "\n" + v.lines().joinToString("\n"))
    }

    /** The verdict is Possible, and the evaluator accepted the example. */
    private fun assertPossibleWithCheckedExample(predicate: String): Example {
        val v = probe(predicate)
        assertIs<Verdict.Possible>(v, predicate + "\n" + v.lines().joinToString("\n"))
        assertNull(v.sketch.unchecked, v.lines().joinToString("\n"))
        return assertNotNull(v.sketch.example)
    }

    /** A date-time that is [seconds] after the start of 1970, with every fraction of a second kept. */
    private fun moment(seconds: String) = ExDateTime(BigDecimal(seconds).divide(BigDecimal(86400), MathContext.DECIMAL128))

    private fun time(seconds: String) = ExTime(BigDecimal(seconds).divide(BigDecimal(86400), MathContext.DECIMAL128))

    private fun job(startedAt: ExDateTime, endedAt: ExDateTime, opensAt: ExTime = time("0"), closesAt: ExTime = time("0")) = Example(
        listOf(
            ExampleRecord(
                0, "Job", "a job",
                FieldValues(mapOf<String, ExValue?>(
                    "startedAt" to startedAt, "endedAt" to endedAt, "opensAt" to opensAt, "closesAt" to closesAt,
                    "begins" to ExDate(BigDecimal.ZERO), "ends" to ExDate(BigDecimal.ZERO),
                )),
                FieldValues(),
            ),
        ),
        now = moment("1000000"),
    )

    private fun holds(example: Example, predicate: String): Boolean? {
        val c = conditions(predicate)
        return Evaluator(c).holds(example, 0, c.expanded(c.refinement("Probe")!!.condition))
    }

    @Test
    fun `no difference of two date-times lies between 90 and 91 seconds`() {
        assertContradictory("endedAt - startedAt > 90 seconds and endedAt - startedAt < 91 seconds")
    }

    @Test
    fun `a difference of 90 seconds up to 91 seconds is possible, and the evaluator checks the example`() {
        val example = assertPossibleWithCheckedExample("endedAt - startedAt >= 90 seconds and endedAt - startedAt < 91 seconds")
        println(example)
    }

    @Test
    fun `the cut difference is tied to the exact difference`() {
        // The two moments are apart, so the exact difference is above zero, and the cut difference cannot be below zero.
        assertContradictory("endedAt > startedAt and endedAt - startedAt < 0 seconds")
        assertContradictory("endedAt < startedAt and endedAt - startedAt > 0 seconds")
        // A part of a second is cut off, so the difference of two moments that differ by less than a second is zero.
        val example = assertPossibleWithCheckedExample("endedAt > startedAt and endedAt - startedAt == 0 seconds")
        println(example)
    }

    @Test
    fun `the difference of two moments that differ by a fraction of a second is cut toward zero`() {
        val positive = job(moment("10.2"), moment("100.9"))
        assertEquals(true, holds(positive, "endedAt - startedAt == 90 seconds"))
        assertEquals(false, holds(positive, "endedAt - startedAt == 91 seconds"))
        assertEquals(true, holds(positive, "endedAt - startedAt >= 90 seconds and endedAt - startedAt < 91 seconds"))
        // The negative difference is -90.7 seconds, which is cut toward zero to -90 seconds, not floored to -91 seconds.
        val negative = job(moment("100.9"), moment("10.2"))
        assertEquals(true, holds(negative, "endedAt - startedAt + 90 seconds == 0 seconds"))
        assertEquals(false, holds(negative, "endedAt - startedAt + 91 seconds == 0 seconds"))
        // Less than a second apart gives zero in both directions.
        assertEquals(true, holds(job(moment("10.2"), moment("10.9")), "endedAt - startedAt == 0 seconds"))
        assertEquals(true, holds(job(moment("10.9"), moment("10.2")), "endedAt - startedAt == 0 seconds"))
        // A whole number of seconds is not cut.
        assertEquals(true, holds(job(moment("10"), moment("100")), "endedAt - startedAt == 90 seconds"))
        assertEquals(true, holds(job(moment("100"), moment("10")), "endedAt - startedAt + 90 seconds == 0 seconds"))
    }

    @Test
    fun `a time of day minus a time of day is cut toward zero as well`() {
        val positive = job(moment("0"), moment("0"), opensAt = time("3600.2"), closesAt = time("7200.9"))
        assertEquals(true, holds(positive, "closesAt - opensAt == 3600 seconds"))
        val negative = job(moment("0"), moment("0"), opensAt = time("7200.9"), closesAt = time("3600.2"))
        assertEquals(true, holds(negative, "closesAt - opensAt + 3600 seconds == 0 seconds"))
        assertEquals(false, holds(negative, "closesAt - opensAt + 3601 seconds == 0 seconds"))
    }

    @Test
    fun `no difference of two times of day lies between 90 and 91 seconds`() {
        assertContradictory("closesAt - opensAt > 90 seconds and closesAt - opensAt < 91 seconds")
        assertContradictory("closesAt > opensAt and closesAt - opensAt < 0 seconds")
        val example = assertPossibleWithCheckedExample("closesAt - opensAt >= 90 seconds and closesAt - opensAt < 91 seconds")
        println(example)
    }

    @Test
    fun `now minus a date-time is read in whole seconds`() {
        assertContradictory("now - startedAt > 90 seconds and now - startedAt < 91 seconds")
        assertContradictory("startedAt < now and now - startedAt < 0 seconds")
        val example = assertPossibleWithCheckedExample("now - startedAt >= 90 seconds and now - startedAt < 91 seconds")
        println(example)
    }

    @Test
    fun `a date minus a date is whole days, as before`() {
        assertContradictory("ends - begins > 1 days and ends - begins < 2 days")
        assertContradictory("ends > begins and ends - begins < 1 days")
        assertPossibleWithCheckedExample("ends - begins >= 1 days and ends - begins < 2 days")
    }

    @Test
    fun `a difference beyond the bound is not exact, and never gives a wrong contradiction`() {
        val many = "endedAt - startedAt >= 90 seconds and endedAt - startedAt < 91 seconds and " +
            "other - startedAt >= 90 seconds and other - startedAt < 91 seconds and " +
            "fourth - startedAt >= 90 seconds and fourth - startedAt < 91 seconds and " +
            "fifth - startedAt >= 90 seconds and fifth - startedAt < 91 seconds"
        val v = probe(many)
        assertTrue(v !is Verdict.Contradictory, v.lines().joinToString("\n"))
        // The fourth difference has no fact, so the verdict is not Possible: only the first three differences are tied to the moments.
        assertTrue(v !is Verdict.Possible, v.lines().joinToString("\n"))
    }
}
