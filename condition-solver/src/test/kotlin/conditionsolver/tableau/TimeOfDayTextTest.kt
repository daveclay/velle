package conditionsolver.tableau

import conditionsolver.conditions.Conditions
import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import velle.Model
import velle.Parser
import velle.Validator

/**
 * A time of day compared with a text, as in `startsAt < "09:00"`. The runtime reads the text through the reader of the type `time`
 * (`LocalTime.parse`), so the text beside a time is a time of day. A text that does not read is refused by Velle's validator before any spec
 * runs, and Velle's translation to Z3 reads such a comparison as an unknown value, so the tableau leaves the comparison unread.
 */
class TimeOfDayTextTest {
    private val spec = """
        shape Course {
          startsAt: time?
          endsAt: time
        }
    """.trimIndent()

    private fun verdict(predicate: String): Verdict {
        val c = Conditions(Model(Parser.parse("$spec\nshape Probe = Course where $predicate")))
        return Tableau(c).canHold("Course", c.expanded(c.refinement("Probe")!!.condition))
    }

    private fun example(predicate: String): Example {
        val possible = assertIs<Verdict.Possible>(verdict(predicate), predicate)
        return assertNotNull(possible.sketch.example, "the verdict for $predicate needs a checked example")
    }

    private fun endsAt(e: Example) = (e.record(0)!!.values["endsAt"] as ExTime).days

    private fun startsAt(e: Example) = (e.record(0)!!.values["startsAt"] as ExTime).days

    private fun clock(hour: Int, minute: Int) = BigDecimal(hour * 60 + minute).divide(BigDecimal(1440), java.math.MathContext.DECIMAL128)

    @Test
    fun `a time before a text is possible with a checked example`() {
        val e = example("startsAt < \"09:00\"")
        assertTrue(startsAt(e) < clock(9, 0), e.toString())
    }

    @Test
    fun `a text before a time is read the same way`() {
        val e = example("\"09:00\" > endsAt")
        assertTrue(endsAt(e) < clock(9, 0), e.toString())
    }

    @Test
    fun `a time between two texts is possible and the example lies between them`() {
        val e = example("endsAt >= \"08:00\" and endsAt < \"09:00\"")
        assertTrue(endsAt(e) >= clock(8, 0) && endsAt(e) < clock(9, 0), e.toString())
    }

    @Test
    fun `a time equal to a text with seconds is possible`() {
        val e = example("endsAt == \"09:01:30\"")
        assertEquals("09:01:30", ExTime(endsAt(e)).toString())
    }

    @Test
    fun `a time before one text and after a later text is contradictory`() {
        val v = assertIs<Verdict.Contradictory>(verdict("startsAt < \"09:00\" and startsAt > \"10:00\""))
        assertTrue(v.explanation.single().contains("\"10:00\"") && v.explanation.single().contains("\"09:00\""), v.explanation.toString())
    }

    @Test
    fun `a time below midnight at the start of the day is contradictory`() {
        assertIs<Verdict.Contradictory>(verdict("endsAt < \"00:00\""))
    }

    @Test
    fun `the text for the end of the day does not read as a time, and the comparison stays unread`() {
        assertIs<Verdict.NoClashFound>(verdict("endsAt >= \"24:00\""))
    }

    @Test
    fun `a text that does not read as a time leaves the comparison unread, as in Velle's translation`() {
        val v = assertIs<Verdict.NoClashFound>(verdict("endsAt < \"junk\""))
        assertTrue(v.opaque.any { "junk" in it }, v.opaque.toString())
    }

    @Test
    fun `Velle's validator refuses a text that does not read as a time before any spec runs`() {
        val diagnostics = Validator.validate("$spec\nshape Probe = Course where endsAt < \"junk\"")
        assertTrue(diagnostics.any { it.code == "F2" && "junk" in it.message }, diagnostics.toString())
        assertEquals(emptyList(), Validator.validate("$spec\nshape Probe = Course where endsAt < \"09:00\""))
    }

    @Test
    fun `an optional time that must be present is shown present`() {
        val e = example("startsAt < \"09:00\"")
        assertNotNull(e.record(0)!!.values["startsAt"])
    }
}
