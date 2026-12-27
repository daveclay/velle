package conditionsolver.tableau

import conditionsolver.conditions.Conditions
import kotlin.test.Test
import kotlin.test.assertIs
import velle.Model
import velle.Parser

/**
 * Tests for an ordered comparison under a `not` when a side may be absent. The runtime makes an ordered comparison false when a side is
 * absent, so `not (a > b)` holds when `a` is absent, when `b` is absent, or when `a <= b`. Every spec is written inline.
 */
class NegatedComparisonTest {
    private val spec = """
        shape Account {
          balance: decimal
          extra: decimal?
          n: integer
        }
    """.trimIndent()

    private fun probe(predicate: String): Verdict {
        val c = Conditions(Model(Parser.parse("$spec\nshape Probe = Account where $predicate")))
        return Tableau(c).canHold("Account", c.expanded(c.refinement("Probe")!!.condition))
    }

    private fun assertPossible(predicate: String) { assertIs<Verdict.Possible>(probe(predicate), predicate) }

    private fun assertContradictory(predicate: String) { assertIs<Verdict.Contradictory>(probe(predicate), predicate) }

    @Test
    fun `a negated comparison holds when the optional side is absent`() { assertPossible("not (extra > 3) and extra is none") }

    @Test
    fun `a negated comparison clashes with an equality that satisfies the comparison`() { assertContradictory("not (extra > 3) and extra == 5") }

    @Test
    fun `a negated comparison clashes with a stronger comparison`() { assertContradictory("not (extra > 3) and extra > 4") }

    @Test
    fun `a negated comparison between two values clashes when both are present`() {
        assertContradictory("not (balance > extra) and balance > 10 and extra < 2 and extra is some")
    }

    @Test
    fun `a negated comparison of a required value is the opposite comparison`() {
        assertContradictory("not (n >= 0) and n >= 0")
        assertPossible("not (n >= 0) and n < 0")
    }
}
