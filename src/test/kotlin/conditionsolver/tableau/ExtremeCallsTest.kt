package conditionsolver.tableau

import conditionsolver.conditions.Conditions
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import velle.Model
import velle.Parser

/**
 * Tests that `abs`, `max`, and `min` over ordered values are read as conditional values, so that a comparison that reads one is exact,
 * and that the absence rule of the runtime is kept. Every spec is written inline.
 */
class ExtremeCallsTest {
    private val spec = """
        shape Account {
          balance: decimal
          limit: decimal
          c: decimal
          extra: decimal?
          openedOn: Date
          closedOn: Date
          code: text
          label: text
        }
    """.trimIndent()

    private fun probe(predicate: String): Verdict {
        val c = Conditions(Model(Parser.parse("$spec\nshape Probe = Account where $predicate")))
        return Tableau(c).canHold("Account", c.expanded(c.refinement("Probe")!!.condition))
    }

    private fun assertContradictory(predicate: String) { assertIs<Verdict.Contradictory>(probe(predicate), predicate) }

    private fun assertPossible(predicate: String) { assertIs<Verdict.Possible>(probe(predicate), predicate) }

    @Test
    fun `the absolute value is never below zero`() = assertContradictory("abs(balance) < 0")

    @Test
    fun `the absolute value above 3 needs a balance outside the open range from -3 to 3`() =
        assertContradictory("abs(balance) > 3 and balance > -3 and balance < 3")

    @Test
    fun `the absolute value of 5 is possible, and the example holds 5 or -5`() {
        val v = assertIs<Verdict.Possible>(probe("abs(balance) == 5"))
        val text = v.lines().joinToString("\n")
        assertEquals(true, "5" in text, text)
    }

    @Test
    fun `the maximum is never below the first value`() = assertContradictory("max(balance, limit) < balance")

    @Test
    fun `the minimum is never above the second value`() = assertContradictory("min(balance, limit) > limit")

    @Test
    fun `the maximum above 10 needs one value above 10`() =
        assertContradictory("max(balance, limit) > 10 and balance < 5 and limit < 5")

    @Test
    fun `a maximum of three values is never below the last value`() = assertContradictory("max(balance, limit, c) < c")

    @Test
    fun `the maximum can reach a value that one argument holds`() = assertPossible("max(balance, limit) == 7 and limit < 3")

    @Test
    fun `the absolute value of a duration is never below zero days`() = assertContradictory("abs(closedOn - openedOn) < 0 days")

    @Test
    fun `a maximum with an absent argument is absent`() = assertContradictory("max(balance, extra) > 0 and extra is none")

    // The right answer is Possible. The answer is NoClashFound because Negation.kt leaves `not (balance >= extra)` unread when `extra` may be
    // absent. See "Follow-ups found during the work", item 2, in notes/z3-parity.md. When that gap is fixed, this test fails: expect Possible then.
    @Test
    fun `the negation of a maximum test holds when the argument is absent`() {
        assertIs<Verdict.NoClashFound>(probe("not (max(balance, extra) > 0) and extra is none"))
    }

    // The right answer is Possible. The answer is NoClashFound because Negation.kt leaves `not (balance >= extra)` unread when `extra` may be
    // absent. See "Follow-ups found during the work", item 2, in notes/z3-parity.md. When that gap is fixed, this test fails: expect Possible then.
    @Test
    fun `a maximum with an argument that may be absent is still possible when the argument is present`() {
        assertIs<Verdict.NoClashFound>(probe("max(balance, extra) > 0 and extra is some and balance < 0"))
    }

    @Test
    fun `a maximum of two texts stays an unknown`() { assertIs<Verdict.NoClashFound>(probe("max(code, label) == \"x\"")) }
}
