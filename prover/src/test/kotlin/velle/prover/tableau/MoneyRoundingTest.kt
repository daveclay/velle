package velle.prover.tableau

import velle.prover.conditions.Conditions
import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import velle.Model
import velle.Parser

/**
 * Tests that money times a decimal is rounded to the cent, half to even, as `Money.times` does in Velle's runtime: the linear reasoning
 * does not treat such a product as exact, and the evaluator rounds. Every spec is written inline.
 */
class MoneyRoundingTest {
    private val spec = """
        shape Bill {
          price: Money
          extra: Money
          rate: decimal
          count: integer
        }
    """.trimIndent()

    private fun conditions(predicate: String) = Conditions(Model(Parser.parse("$spec\nshape Probe = Bill where $predicate")))

    private fun probe(predicate: String): Verdict {
        val c = conditions(predicate)
        return Tableau(c).canHold("Bill", c.expanded(c.refinement("Probe")!!.condition))
    }

    private fun assertContradictory(predicate: String) { val v = probe(predicate); assertIs<Verdict.Contradictory>(v, predicate + "\n" + v.lines().joinToString("\n")) }

    private fun assertNotContradictory(predicate: String) { val v = probe(predicate); assertTrue(v !is Verdict.Contradictory, predicate + "\n" + v.lines().joinToString("\n")) }

    private fun money(text: String) = ExNumber(BigDecimal(text), false)

    private fun example(price: String, extra: String = "0.00") =
        Example(listOf(ExampleRecord(0, "Bill", "a bill", FieldValues(mapOf<String, ExValue?>(
            "price" to money(price), "extra" to money(extra), "rate" to ExNumber(BigDecimal(price), false), "count" to ExNumber(BigDecimal.ZERO, true))), FieldValues())))

    private fun holds(example: Example, predicate: String): Boolean? {
        val c = conditions(predicate)
        return Evaluator(c).holds(example, 0, c.expanded(c.refinement("Probe")!!.condition))
    }

    @Test
    fun `money times a decimal that is not whole is not exact in the reasoning`() {
        assertNotContradictory("price * 0.5 * 2 != price")
        assertNotContradictory("0.5 * price * 2 != price")
        assertNotContradictory("price * 0.5 + price * 0.5 != price")
    }

    @Test
    fun `money times a whole number stays exact`() {
        assertContradictory("price * 2 > price and price < 0")
        assertContradictory("price * 2 != price + price")
    }

    @Test
    fun `the same product on both sides is fine`() {
        assertNotContradictory("price * 3 == price * 3")
    }

    @Test
    fun `a decimal that is not money stays exact`() {
        assertContradictory("rate * 0.5 * 2 != rate")
        assertContradictory("count * 0.5 * 2 != count")
    }

    @Test
    fun `the evaluator rounds money times a decimal half to even`() {
        assertEquals(true, holds(example("0.01"), "price * 0.5 == 0.00"))
        assertEquals(true, holds(example("0.03"), "price * 0.5 == 0.02"))
        assertEquals(true, holds(example("0.05"), "price * 0.5 == 0.02"))
        assertEquals(true, holds(example("0.07"), "0.5 * price == 0.04"))
    }

    @Test
    fun `the condition that the reasoning cannot refute holds at runtime`() {
        assertEquals(true, holds(example("0.01"), "price * 0.5 * 2 != price"))
        assertEquals(false, holds(example("0.02"), "price * 0.5 * 2 != price"))
    }

    @Test
    fun `money plus money is exact and a decimal that is not money is not rounded`() {
        assertEquals(true, holds(example("0.01", "0.02"), "price + extra == 0.03"))
        assertEquals(true, holds(example("0.01", "0.02"), "price - extra == -0.01"))
        assertEquals(true, holds(example("0.01"), "rate * 0.5 == 0.005"))
        assertEquals(true, holds(example("0.01"), "price * 2 == 0.02"))
    }
}
