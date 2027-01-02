package velle.prover.tableau

import velle.prover.conditions.Conditions
import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import velle.Model
import velle.Parser

/** `today` is the calendar day of `now`, and a transaction has one reading of each. */
class ClockTest {
    private val spec = """
        shape Visit as act {
          d: Date
          t: DateTime
        }
    """.trimIndent()

    private fun probe(predicate: String): Verdict {
        val conditions = Conditions(Model(Parser.parse("$spec\nshape Probe = Visit where $predicate")))
        return Tableau(conditions).canHold("Visit", conditions.expanded(conditions.refinement("Probe")!!.condition))
    }

    @Test
    fun `a date that is today and a time within the last hour stay possible`() {
        assertIs<Verdict.Possible>(probe("d == today and t <= now and t >= now - 1 hours"))
    }

    @Test
    fun `the witness gives a today that is the day of now`() {
        val possible = assertIs<Verdict.Possible>(probe("d == today and t <= now and t >= now - 1 hours"))
        val example = assertNotNull(possible.sketch.example, "the verdict needs a checked example")
        val now = assertNotNull(example.now)
        val today = assertNotNull(example.today)
        assertEquals(0, now.days.setScale(0, RoundingMode.FLOOR).compareTo(today.days), "$today and $now")
    }

    @Test
    fun `the evaluator cannot judge an example whose today is not the day of now`() {
        val conditions = Conditions(Model(Parser.parse("$spec\nshape Probe = Visit where d == today")))
        val evaluator = Evaluator(conditions)
        val condition = conditions.expanded(conditions.refinement("Probe")!!.condition)
        val record = ExampleRecord(0, "Visit", "a visit", FieldValues(mapOf("d" to ExDate(BigDecimal(100)), "t" to ExDateTime(BigDecimal("100.5")))))
        assertEquals(true, evaluator.holds(Example(listOf(record), ExDateTime(BigDecimal("100.5")), ExDate(BigDecimal(100))), 0, condition))
        assertNull(evaluator.holds(Example(listOf(record), ExDateTime(BigDecimal("101.5")), ExDate(BigDecimal(100))), 0, condition))
        assertTrue("now falls in" in evaluator.why.orEmpty(), evaluator.why)
    }
}
