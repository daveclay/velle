package velle.conditionsolver.tableau

import velle.conditionsolver.conditions.Conditions
import velle.conditionsolver.conditions.InRefinement
import velle.conditionsolver.conditions.Not
import velle.conditionsolver.conditions.RecordValue
import velle.conditionsolver.conditions.Subject
import velle.conditionsolver.loadModel
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import velle.Model
import velle.Parser

/**
 * Regions: counts and sums over the same records with different filters are related through the regions that the filters
 * cut the records into. Every case that cannot hold must be found to be a contradiction, and the cases that can hold must stay possible.
 */
class RegionTest {
    private val base = """
        act Owner {
          name: text
        }
        act Item {
          owner: one Owner
          amount: integer
          ok: boolean
          seq: integer
        }
    """.trimIndent()

    private val nonNegative = "never (Item where amount < 0)"

    private fun tableauFor(extra: String, predicate: String, shape: String = "Owner", spec: String = base): Pair<Tableau, Verdict> {
        val conditions = Conditions(Model(Parser.parse("$spec\n$extra\nshape Probe = $shape where $predicate")))
        val tableau = Tableau(conditions)
        return tableau to tableau.canHold(shape, conditions.expanded(conditions.refinement("Probe")!!.condition))
    }

    private fun probe(predicate: String, extra: String = nonNegative): Verdict = tableauFor(extra, predicate).second

    private fun contradictory(verdict: Verdict): Verdict.Contradictory = assertIs<Verdict.Contradictory>(verdict, verdict.lines().joinToString("\n"))

    private fun explanation(verdict: Verdict): String = contradictory(verdict).explanation.joinToString(" ")

    private fun assertPossible(verdict: Verdict) {
        val possible = assertIs<Verdict.Possible>(verdict, verdict.lines().joinToString("\n"))
        assertNotNull(possible.sketch.example, "the verdict needs a checked example")
    }

    // ── Counts ──────────────────────────────────────────────────────────────

    @Test
    fun `a filtered count is never above the whole count`() {
        val text = explanation(probe("count(items where ok) > count(items)"))
        println(text)
        assertTrue("regions" in text, text)
    }

    @Test
    fun `a filter and its negation together make up the whole collection`() {
        explanation(probe("count(items where ok) + count(items where not ok) > count(items)"))
        explanation(probe("count(items where ok) + count(items where not ok) < count(items)"))
    }

    @Test
    fun `two filters that cannot both hold add up to at most the whole count`() {
        val text = explanation(probe("count(items where amount > 5) + count(items where amount < 3) > count(items)"))
        println(text)
    }

    @Test
    fun `three filters that never overlap add up to at most the whole count`() {
        explanation(
            probe(
                "count(items where amount < 3) + count(items where amount >= 3 and amount <= 5) + count(items where amount > 5) > count(items)",
            ),
        )
    }

    @Test
    fun `a filter that is stricter than another one is a part of the other one`() {
        explanation(probe("count(items where amount > 5 and ok) > count(items where amount > 5)"))
    }

    @Test
    fun `a bound on the whole collection bounds the filtered collection`() {
        val text = explanation(probe("count(items where ok) >= 1 and count(items) < 1"))
        println(text)
        explanation(probe("count(items where amount > 5) >= 1 and count(items where not (amount > 5)) >= 1 and count(items) < 2"))
    }

    // ── Sums ────────────────────────────────────────────────────────────────

    @Test
    fun `a filtered sum is never above the whole sum when no record outside the filter is negative`() {
        val text = explanation(probe("sum(items where ok, amount) > sum(items, amount)"))
        println(text)
    }

    @Test
    fun `a filtered sum above zero needs a record in the collection`() {
        val text = explanation(probe("sum(items where ok, amount) > 0 and count(items) < 1"))
        println(text)
    }

    @Test
    fun `the sums of a filter and its negation add up to the whole sum`() {
        explanation(probe("sum(items where ok, amount) + sum(items where not ok, amount) > sum(items, amount)"))
    }

    @Test
    fun `a sum subset is not provable when a record outside the filter can be negative`() {
        // With no prohibition on the amount, a record outside the filter may subtract from the whole sum.
        val (_, verdict) = tableauFor("", "sum(items where ok, amount) > sum(items, amount)")
        assertTrue(verdict !is Verdict.Contradictory, verdict.lines().joinToString("\n"))
        // A prohibition that covers only the records inside the filter does not help either.
        val (_, inside) = tableauFor("never (Item where ok and amount < 0)", "sum(items where ok, amount) > sum(items, amount)")
        assertTrue(inside !is Verdict.Contradictory, inside.lines().joinToString("\n"))
    }

    // ── What stays possible ─────────────────────────────────────────────────

    @Test
    fun `filters that cannot be told apart by the facts stay possible with a checked example`() {
        assertPossible(probe("count(items where amount > 5) >= 1 and count(items where amount > 7) == 0"))
        assertPossible(probe("count(items where amount > 5) + count(items where amount > 7) > count(items)"))
    }

    // ── Records that the branch already holds ───────────────────────────────

    private val ranked = "$nonNegative\nItem requires seq == count(owner.items where seq <= this.seq)"

    private fun refined(extra: String, definition: String): Verdict {
        val conditions = Conditions(Model(Parser.parse("$base\n$extra\nshape Probe = Item where $definition")))
        val tableau = Tableau(conditions)
        return tableau.canHold("Item", conditions.expanded(conditions.refinement("Probe")!!.condition))
    }

    @Test
    fun `a record that counts itself makes the count at least one`() {
        val text = explanation(refined(ranked, "seq < 1"))
        println(text)
        assertTrue("different" in text || "is a record of" in text, text)
    }

    @Test
    fun `a known record and a subset fact settle a rank`() {
        explanation(refined(ranked, "seq == 2 and count(owner.items) < 2"))
    }

    @Test
    fun `a rank that fits stays possible`() {
        assertPossible(refined(ranked, "seq == 1"))
    }

    // ── Outer records ───────────────────────────────────────────────────────

    @Test
    fun `a filter that reads an outer record does not make a region empty`() {
        // `amount > this.seq` reads the record that the question is about, so a question about one Item cannot show that a region is empty.
        // Here the two filters differ only in that outer comparison, and the first filter does not rule out the second.
        val extra = "$nonNegative\nnever (Item where amount > 100)"
        // With room for only one record the case is impossible, but the filters read this.amount, so the reasoner is not required to see that.
        // The same filters with room for two records stay possible.
        val (_, ok) = tableauFor(
            extra,
            "count(owner.items where amount > this.amount) >= 1 and count(owner.items where amount <= this.amount) >= 1 and count(owner.items) <= 2",
            shape = "Item",
        )
        assertTrue(ok !is Verdict.Contradictory, ok.lines().joinToString("\n"))
    }

    @Test
    fun `an outer reading filter is not used to rule out its own negation`() {
        // The filter `amount > this.amount` reads this.amount. Dropping that part leaves no condition on the record, so no region can be shown empty.
        val conditions = Conditions(Model(Parser.parse("$base\n$nonNegative\nshape Probe = Item where count(owner.items where amount > this.amount) >= 1")))
        val tableau = Tableau(conditions)
        val verdict = tableau.canHold("Item", conditions.expanded(conditions.refinement("Probe")!!.condition))
        assertTrue(verdict !is Verdict.Contradictory, verdict.lines().joinToString("\n"))
        assertEquals(0, tableau.stats.regions.emptyRegions)
    }

    // ── The cap ─────────────────────────────────────────────────────────────

    @Test
    fun `more filters than the cap fall back to the part-of-the-whole facts`() {
        val filters = (1..7).map { "count(items where amount > ${it * 10})" }
        val tooMany = filters.joinToString(" + ") + " > count(items) * 6"
        val (tableau, verdict) = tableauFor(nonNegative, tooMany)
        assertTrue(tableau.stats.regions.fallbacks > 0)
        assertTrue(tableau.stats.regions.largestFilters > 6)
        assertTrue(verdict !is Verdict.Contradictory, verdict.lines().joinToString("\n"))
        // The fallback still proves the subset fact.
        val (t2, subset) = tableauFor(nonNegative, filters.joinToString(" + ") + " + count(items where ok) > count(items) * 8")
        assertTrue(t2.stats.regions.fallbacks > 0)
        explanation(subset).also { assertTrue("every record in the filtered collection is in the whole collection" in it, it) }
    }

    // ── A real specification ────────────────────────────────────────────────

    @Test
    fun `an exhausted prescription is a filled prescription`() {
        val conditions = Conditions(loadModel(File("../examples/pharmacy/pharmacy.velle")))
        val tableau = Tableau(conditions)
        val subject = RecordValue(Subject("Prescription"))
        val verdict = tableau.canAllHold(
            "Prescription",
            listOf(conditions.expanded(InRefinement(subject, "Exhausted")), conditions.expanded(Not(InRefinement(subject, "FilledPrescription")))),
        )
        val text = explanation(verdict)
        println(text)
    }
}
