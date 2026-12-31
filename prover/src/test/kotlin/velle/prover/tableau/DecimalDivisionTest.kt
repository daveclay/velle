package velle.prover.tableau

import velle.prover.conditions.Conditions
import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import velle.Model
import velle.Parser

/**
 * Tests that division is a decimal with 16 significant digits, as in Velle's runtime (`a.divide(b, MathContext.DECIMAL64)`), in the
 * evaluator and in the linear reasoning. Every spec is written inline.
 */
class DecimalDivisionTest {
    private val spec = """
        shape Task {
          count: integer
          n: integer
          price: decimal
        }
    """.trimIndent()

    private fun conditions(predicate: String) = Conditions(Model(Parser.parse("$spec\nshape Probe = Task where $predicate")))

    private fun probe(predicate: String): Verdict {
        val c = conditions(predicate)
        return Tableau(c).canHold("Task", c.expanded(c.refinement("Probe")!!.condition))
    }

    private fun assertContradictory(predicate: String) { val v = probe(predicate); assertIs<Verdict.Contradictory>(v, predicate + "\n" + v.lines().joinToString("\n")) }

    private fun assertNotContradictory(predicate: String) { val v = probe(predicate); assertTrue(v !is Verdict.Contradictory, predicate + "\n" + v.lines().joinToString("\n")) }

    private fun record(vararg values: Pair<String, ExValue?>) =
        ExampleRecord(0, "Task", "a task", FieldValues(mapOf<String, ExValue?>("count" to whole(0), "n" to whole(0), "price" to ExNumber(BigDecimal.ZERO, false)) + values), FieldValues())

    private fun whole(v: Int) = ExNumber(BigDecimal(v), true)

    private fun holds(example: Example, predicate: String): Boolean? {
        val c = conditions(predicate)
        return Evaluator(c).holds(example, 0, c.expanded(c.refinement("Probe")!!.condition))
    }

    @Test
    fun `a whole number divided by a whole number is a decimal in the evaluator`() {
        val e = Example(listOf(record("count" to whole(7), "n" to whole(2))))
        assertEquals(true, holds(e, "count / n == 3.5"))
        assertEquals(false, holds(e, "count / n == 3"))
        assertEquals(true, holds(e, "count / 2 == 3.5"))
    }

    @Test
    fun `a quotient is rounded to sixteen significant digits`() {
        val e = Example(listOf(record("count" to whole(1), "n" to whole(3))))
        assertEquals(true, holds(e, "count / n == 0.3333333333333333"))
        assertEquals(false, holds(e, "count / n == 0.33333333333333333"))
        // 1 / 3 * 3 is 0.9999999999999999 in the runtime, so the product does not return to 1.
        assertEquals(true, holds(e, "count / n * n != count"))
        val ten = Example(listOf(record("count" to whole(10), "n" to whole(3))))
        assertEquals(true, holds(ten, "count / n == 3.333333333333333"))
    }

    @Test
    fun `a division by zero cannot be evaluated`() {
        val e = Example(listOf(record("count" to whole(7), "n" to whole(0))))
        assertNull(holds(e, "count / n == 1"))
    }

    @Test
    fun `half of a whole number that is three cannot be one`() {
        assertContradictory("count == 3 and count / 2 == 1")
    }

    @Test
    fun `half of a non-negative whole number cannot be negative`() {
        assertContradictory("n >= 0 and n / 2 < 0")
    }

    @Test
    fun `half of three is one and a half, and the example is checked by the evaluator`() {
        val v = probe("count == 3 and count / 2 == 1.5")
        assertIs<Verdict.Possible>(v, v.lines().joinToString("\n"))
    }

    @Test
    fun `a whole number above one after halving can be three`() {
        val v = probe("n == 3 and n / 2 > 1")
        assertIs<Verdict.Possible>(v, v.lines().joinToString("\n"))
    }

    @Test
    fun `a decimal divided by two is read exactly`() {
        assertContradictory("price == 3 and price / 2 == 1")
        assertContradictory("price == 3.5 and price / 2 == 1.75 and price / 2 > 1.8")
    }

    @Test
    fun `a quotient by a constant whose reciprocal does not end is an unknown`() {
        assertNotContradictory("n / 3 * 3 != n")
        assertNotContradictory("price / 3 * 3 != price")
        assertNotContradictory("n == 1 and n / 3 * 3 != n")
        assertNotContradictory("n / 7 * 7 != n")
        assertNotContradictory("price / 0.3 * 0.3 != price")
    }

    @Test
    fun `a quotient by a constant whose reciprocal ends is exact`() {
        assertContradictory("price / 4 * 4 != price")
        assertContradictory("price / 0.5 * 0.5 != price")
        assertContradictory("n / 5 * 5 != n")
    }

    @Test
    fun `a quotient by a variable stays an unknown`() {
        assertNotContradictory("count == 3 and n == 2 and count / n == 1")
    }

    @Test
    fun `a remainder is still not read`() {
        assertNotContradictory("n % 5 > 7")
    }
}
