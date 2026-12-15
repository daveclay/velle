package velle.conditionsolver.tableau

import velle.conditionsolver.conditions.Conditions
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import velle.Model
import velle.Parser

class LinearTest {
    private val spec = """
        act Invoice {
          total: decimal
          paid: decimal
          balance: decimal = total - paid
          issued: Date
          deadline: Date = issued + 30 days
          n: integer
          qty: integer
          m: decimal
          price: decimal
        }
        act Payment {
          invoice: one Invoice
          amount: decimal
        }
        shape Settled = Invoice where paid >= total
        shape OwesMoney = Invoice where balance > 0
        act Amounts {
          a: decimal
          b: decimal
          c: decimal
          x: integer
          y: integer
        }
    """.trimIndent()

    private fun conditions(extra: String = "") = Conditions(Model(Parser.parse("$spec\n$extra")))

    private fun probe(shape: String, predicate: String, rowCap: Int = ValueAnalysis.DEFAULT_ROW_CAP): Verdict {
        val conditions = conditions("shape Probe = $shape where $predicate")
        return Tableau(conditions, rowCap = rowCap, closeCollections = false).canHold(shape, conditions.expanded(conditions.refinement("Probe")!!.condition))
    }

    private fun together(shape: String, vararg refinements: String): Verdict {
        val conditions = conditions()
        return Tableau(conditions, closeCollections = false).canAllHold(shape, refinements.map { conditions.expanded(conditions.refinement(it)!!.condition) })
    }

    private fun explanation(verdict: Verdict): String = assertIs<Verdict.Contradictory>(verdict, verdict.lines().joinToString("\n")).explanation.joinToString(" ")

    @Test
    fun `a derived balance links two refinements that each hold alone`() {
        assertIs<Verdict.Possible>(together("Invoice", "Settled"))
        assertIs<Verdict.Possible>(together("Invoice", "OwesMoney"))
        val text = explanation(together("Invoice", "Settled", "OwesMoney"))
        println(text)
        assertTrue("this.paid >= this.total" in text, text)
        assertTrue("this.balance > 0" in text, text)
        assertTrue("this.balance = (this.total - this.paid)" in text, text)
        assertTrue("cannot hold together" in text, text)
        // The definition is given once, in place of being repeated inside each comparison.
        assertEquals(1, Regex("this\\.total - this\\.paid").findAll(text).count(), text)
    }

    @Test
    fun `three terms in one sum`() {
        println(explanation(probe("Amounts", "a + b > 10 and a < 3 and b < 4")))
        assertIs<Verdict.Possible>(probe("Amounts", "a + b > 10 and a < 3 and b < 8"))
    }

    @Test
    fun `a sum with a minus sign and a scaled term`() {
        assertIs<Verdict.Contradictory>(probe("Amounts", "a - b > 1 and b - a > 1"))
        assertIs<Verdict.Contradictory>(probe("Amounts", "2 * a + b == 4 and b == 2 and a > 1"))
        assertIs<Verdict.Possible>(probe("Amounts", "2 * a + b == 4 and b == 2 and a == 1"))
    }

    @Test
    fun `multiplication by a literal needs whole-number reasoning for an integer`() {
        println(explanation(probe("Invoice", "2 * qty > 7 and qty < 4")))
        assertIs<Verdict.Possible>(probe("Invoice", "2 * m > 7 and m < 4"))
    }

    @Test
    fun `a derived date is the issue date plus a duration`() {
        val text = explanation(probe("Invoice", "deadline < issued + 20 days"))
        println(text)
        assertTrue("this.deadline" in text && "this.issued + 30 days" in text.replace("(", "").replace(")", ""), text)
        assertIs<Verdict.Possible>(probe("Invoice", "deadline > issued + 20 days"))
        // Dates are whole days: nothing lies strictly between a day and the next day.
        println(explanation(probe("Invoice", "deadline > issued + 29 days and deadline < issued + 30 days")))
        assertIs<Verdict.Possible>(probe("Invoice", "deadline >= issued + 30 days and deadline <= issued + 30 days"))
    }

    @Test
    fun `a product of two fields stays opaque`() {
        assertIs<Verdict.NoClashFound>(probe("Invoice", "total * paid > 10"))
        assertIs<Verdict.NoClashFound>(probe("Invoice", "total * paid > 10 and total > 0"))
        // The same product is the same value wherever the product is written, so two bounds on the product still clash.
        assertIs<Verdict.Contradictory>(probe("Invoice", "total * paid > 10 and total * paid < 5"))
    }

    @Test
    fun `a count is never negative`() {
        println(explanation(probe("Invoice", "count(payments) < n and n < 0")))
        assertIs<Verdict.NoClashFound>(probe("Invoice", "count(payments) < n"))
    }

    @Test
    fun `at least n records gives a lower bound on the count`() {
        val text = explanation(probe("Invoice", "count(payments) >= 3 and count(payments) < n and n < 3"))
        println(text)
        assertTrue("count" in text, text)
        assertIs<Verdict.NoClashFound>(probe("Invoice", "count(payments) >= 3 and count(payments) < n and n < 9"))
    }

    @Test
    fun `no whole number lies between one third and two thirds`() {
        // A single row over whole numbers is tightened, so the clash is found without a witness.
        println(explanation(probe("Invoice", "3 * n > 1 and 3 * n < 2")))
    }

    @Test
    fun `a triangle with no whole-number point is not called possible`() {
        // The three rows have a rational solution and no whole-number solution, and no single row can be tightened further.
        val verdict = probe("Amounts", "3 * x + 2 * y <= 3 and y >= 3 * x - 2 and 3 * x + y >= 2")
        println(verdict.lines().joinToString("\n"))
        assertTrue(verdict !is Verdict.Possible, verdict.kind)
        // The same shape over decimals has solutions.
        assertIs<Verdict.Possible>(probe("Amounts", "3 * a + 2 * b <= 3 and b >= 3 * a - 2 and 3 * a + b >= 2"))
    }

    @Test
    fun `a not-equal splits into below and above`() {
        assertIs<Verdict.Contradictory>(probe("Amounts", "x >= 3 and x <= 4 and x != 3 and x != 4"))
        assertIs<Verdict.Possible>(probe("Amounts", "x >= 3 and x <= 5 and x != 3 and x != 4"))
        assertIs<Verdict.Contradictory>(probe("Amounts", "a + b == 5 and a == 2 and b != 3"))
    }

    @Test
    fun `hitting the row limit gives CouldNotTell, never a false clash`() {
        val verdict = probe("Amounts", "a < b and b < c and c < a + 10", rowCap = 1)
        assertIs<Verdict.CouldNotTell>(verdict)
        println(verdict.why)
        assertIs<Verdict.Possible>(probe("Amounts", "a < b and b < c and c < a + 10"))
    }
}
