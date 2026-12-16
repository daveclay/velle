package conditionsolver.tableau

import conditionsolver.conditions.Conditions
import kotlin.test.Test
import kotlin.test.assertIs
import velle.Model
import velle.Parser

/**
 * Tests that Velle's unit functions (`weeks`, `days`, `hours`, `minutes`, `seconds`, and the `...Started` forms) are read exactly, through
 * the fact that [UnitCalls] adds for each call. Every spec is written inline.
 */
class UnitCallsTest {
    private val spec = """
        shape Account {
          openedOn: Date
          closedOn: Date
                    startedAt: DateTime
          endedAt: DateTime
          lastAt: DateTime?
        }
    """.trimIndent()

    private fun probe(predicate: String): Verdict {
        val c = Conditions(Model(Parser.parse("$spec\nshape Probe = Account where $predicate")))
        return Tableau(c).canHold("Account", c.expanded(c.refinement("Probe")!!.condition))
    }

    private fun assertContradictory(predicate: String) { val v = probe(predicate); assertIs<Verdict.Contradictory>(v, predicate + "\n" + v.lines().joinToString("\n")) }

    private fun assertPossible(predicate: String) { val v = probe(predicate); assertIs<Verdict.Possible>(v, predicate + "\n" + v.lines().joinToString("\n")) }

    @Test
    fun `more than 2 whole weeks cannot fit in less than 7 days`() =
        assertContradictory("weeks(closedOn - openedOn) > 2 and closedOn - openedOn < 7 days")

    @Test
    fun `2 whole weeks fit in a span of 15 days`() = assertPossible("weeks(closedOn - openedOn) == 2 and closedOn - openedOn == 15 days")

    @Test
    fun `a span of 3 weeks or more cannot give fewer than 3 whole weeks`() = assertContradictory("closedOn - openedOn >= 21 days and weeks(closedOn - openedOn) < 3")

    @Test
    fun `the fact is not negated, so not more than 2 weeks clashes with 21 days`() = assertContradictory("not (weeks(closedOn - openedOn) > 2) and closedOn - openedOn >= 21 days")

    @Test
    fun `the whole days of 36 hours are 1`() {
        assertContradictory("endedAt - startedAt == 36 hours and days(endedAt - startedAt) == 2")
        assertPossible("endedAt - startedAt == 36 hours and days(endedAt - startedAt) == 1")
    }

    @Test
    fun `a negative span truncates toward zero`() {
        assertPossible("startedAt - endedAt == 36 hours and days(endedAt - startedAt) == -1")
        assertContradictory("startedAt - endedAt == 36 hours and days(endedAt - startedAt) == -2")
        assertContradictory("startedAt - endedAt == 36 hours and days(endedAt - startedAt) == 0")
    }

    @Test
    fun `the started days of 36 hours are 2, and of -36 hours are -2`() {
        assertPossible("endedAt - startedAt == 36 hours and daysStarted(endedAt - startedAt) == 2")
        assertContradictory("endedAt - startedAt == 36 hours and daysStarted(endedAt - startedAt) == 1")
        assertPossible("startedAt - endedAt == 36 hours and daysStarted(endedAt - startedAt) == -2")
        assertContradictory("startedAt - endedAt == 36 hours and daysStarted(endedAt - startedAt) == -1")
    }

    @Test
    fun `the started days of nothing are 0`() {
        assertPossible("endedAt - startedAt == 0 days and daysStarted(endedAt - startedAt) == 0")
        assertContradictory("endedAt - startedAt == 0 days and daysStarted(endedAt - startedAt) == 1")
    }

    @Test
    fun `one started day needs a span of at most 1 day`() = assertContradictory("daysStarted(endedAt - startedAt) == 1 and endedAt - startedAt > 1 days")

    @Test
    fun `a started day counts a part of a day`() = assertContradictory("daysStarted(endedAt - startedAt) == 0 and endedAt - startedAt > 0 days")

    @Test
    fun `the units shorter than a day are read as fractions of a day`() {
        assertContradictory("hours(endedAt - startedAt) == 2 and endedAt - startedAt < 2 hours")
        assertContradictory("minutesStarted(endedAt - startedAt) == 3 and endedAt - startedAt > 3 minutes")
        assertPossible("seconds(endedAt - startedAt) == 90 and endedAt - startedAt == 90 seconds")
    }

    @Test
    fun `a span that may be absent gives no false clash`() {
        val v = probe("weeks(lastAt - startedAt) == 2")
        assertIs<Verdict.Possible>(v, "an example with a present gap of 2 weeks exists")
        assertContradictory("weeks(lastAt - startedAt) == 2 and lastAt - startedAt < 7 days")
    }

    @Test
    fun `a call over a span that is absent is absent`() = assertContradictory("lastAt == none and weeks(lastAt - startedAt) == 1")

    @Test
    fun `an optional date that is absent leaves the call absent without a clash`() {
        assertIs<Verdict.Possible>(probe("lastAt == none and weeks(closedOn - openedOn) > 2")) }

    @Test
    fun `a call over a collection stays an unknown`() {
        val c = Conditions(
            Model(
                Parser.parse(
                    """
                    shape Item { opened: Date
 closed: Date }
                    shape Box { items: many Item }
                    shape Probe = Box where count(items where weeks(closed - opened) > 2 and closed - opened < 7 days) >= 1
                    """.trimIndent(),
                ),
            ),
        )
        val v = Tableau(c).canHold("Box", c.expanded(c.refinement("Probe")!!.condition))
        assertIs<Verdict.NoClashFound>(v)
    }

    @Test
    fun `the evaluator never rejects the example of a possible verdict`() {
        // The checked example holds whole seconds. When the reasoning picks a part of a second, such as 90.5 seconds, the evaluator cannot decide, which is not a rejection.
        for (predicate in listOf("hours(endedAt - startedAt) == 2", "daysStarted(endedAt - startedAt) == 3", "weeks(closedOn - openedOn) == 2", "seconds(endedAt - startedAt) == 90")) {
            val v = assertIs<Verdict.Possible>(probe(predicate), predicate)
            kotlin.test.assertEquals(false, v.sketch.unchecked?.rejected ?: false, predicate)
        }
        // A span of whole days and the hours of 2 and a half hours are checked.
        for (predicate in listOf("hours(endedAt - startedAt) == 2", "weeks(closedOn - openedOn) == 2")) {
            kotlin.test.assertEquals(null, assertIs<Verdict.Possible>(probe(predicate)).sketch.unchecked, predicate)
        }
    }
}
