package velle.prover.tableau

import velle.prover.conditions.Conditions
import kotlin.test.Test
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import velle.Model
import velle.Parser

/** Tests the sign fact that [ProductSigns] adds for a product of two numbers that are not constants. Every spec is written inline. */
class ProductSignTest {
    private val spec = """
        shape Line {
          quantity: integer
          price: decimal
          a: integer
          b: integer
          c: integer
          d: integer
          e: integer
          extra: decimal?
          items: many Item
        }
        shape Item {
          size: integer
          weight: integer
        }
    """.trimIndent()

    private fun probe(predicate: String): Verdict {
        val c = Conditions(Model(Parser.parse("$spec\nshape Probe = Line where $predicate")))
        return Tableau(c).canHold("Line", c.expanded(c.refinement("Probe")!!.condition))
    }

    private fun assertContradictory(predicate: String) { val v = probe(predicate); assertIs<Verdict.Contradictory>(v, predicate + "\n" + v.lines().joinToString("\n")) }

    private fun assertNoClash(predicate: String) { val v = probe(predicate); assertIs<Verdict.NoClashFound>(v, predicate + "\n" + v.lines().joinToString("\n")) }

    private fun assertNotContradictory(predicate: String) { val v = probe(predicate); assertTrue(v !is Verdict.Contradictory, predicate + "\n" + v.lines().joinToString("\n")) }

    @Test
    fun `two factors that are not negative cannot give a negative product`() {
        assertContradictory("quantity >= 0 and price >= 0 and quantity * price < 0")
    }

    @Test
    fun `a number times itself is never negative`() {
        assertContradictory("quantity * quantity < 0")
    }

    @Test
    fun `a positive times a negative cannot be positive`() {
        assertContradictory("a > 0 and b < 0 and a * b > 0")
    }

    @Test
    fun `a zero factor forces a zero product`() {
        assertContradictory("a == 0 and a * b != 0")
    }

    @Test
    fun `a zero product needs a zero factor`() {
        assertContradictory("a != 0 and b != 0 and a * b == 0")
    }

    @Test
    fun `two products over the same factors still meet`() {
        assertContradictory("quantity * price > 3 and quantity * price < 2")
    }

    @Test
    fun `a product of two positive numbers that is positive is shown by an example the evaluator accepts`() {
        val verdict = assertIs<Verdict.Possible>(probe("a > 0 and b > 0 and a * b > 0"))
        assertNotNull(verdict.sketch.example)
    }

    @Test
    fun `a product with an absent factor is absent, so an ordered comparison is false`() {
        assertContradictory("extra is none and quantity * extra > 0")
    }

    @Test
    fun `a negated comparison over an absent product is not a clash`() {
        assertNotContradictory("not (quantity * extra > 0) and extra is none")
    }

    @Test
    fun `a product inside the where of a collection gets no fact`() {
        assertNoClash("count(items where size >= 0 and weight >= 0 and size * weight < 0) >= 1")
    }

    @Test
    fun `only the first three products of a question get a fact`() {
        // The third product is a * e and gets a fact; the fourth is c * d and does not.
        assertContradictory("a * b >= 0 and quantity * price >= 0 and a * e >= 0 and a >= 0 and e < 0 and a * e > 0")
        assertNoClash("a * b >= 0 and quantity * price >= 0 and a * e >= 0 and c * d >= 0 and c >= 0 and d < 0 and c * d > 0")
    }

    @Test
    fun `a question with four products still finishes`() {
        val v = probe("a * b >= 0 and c * d >= 0 and quantity * price >= 0 and a * e >= 0")
        assertNotNull(v)
        assertTrue(v !is Verdict.CouldNotTell, v.lines().joinToString("\n"))
    }

    @Test
    fun `two comparisons over one product are explained by the comparisons, not by the sign fact`() {
        val v = assertIs<Verdict.Contradictory>(probe("quantity * price > 3 and quantity * price < 2"))
        val text = v.lines().joinToString("\n")
        assertTrue("< 2" in text, text)
        assertTrue("== 0" !in text, text)
    }
}
