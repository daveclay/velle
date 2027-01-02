package velle.prover.tableau

import velle.prover.conditions.Conditions
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import velle.Model
import velle.Parser

/** Tests the list of cases that a `Contradictory` verdict carries for an `or` that the spec wrote. */
class OrCasesTest {
    private val header = """
        shape Order as act {
            quantity: integer
            price: decimal
            discount: decimal
            status: text
            placedOn: Date
            shipBy: Date
        }
    """.trimIndent()

    private fun verdict(predicate: String): Verdict {
        val c = Conditions(Model(Parser.parse("$header\nshape Probe = Order where $predicate")))
        return Tableau(c).canHold("Order", c.expanded(c.refinement("Probe")!!.condition))
    }

    private fun contradictory(predicate: String): Verdict.Contradictory {
        val v = verdict(predicate)
        assertIs<Verdict.Contradictory>(v, predicate + "\n" + v.lines().joinToString("\n"))
        return v
    }

    @Test
    fun `an or with two cases lists both cases with their own bounds`() {
        val v = contradictory("quantity > 5 and (quantity < 2 or quantity < 3)")
        assertEquals(listOf("this.quantity < 2", "this.quantity < 3"), v.cases.map { it.label })
        assertTrue(v.cases[0].explanation.joinToString(" ").contains("below 2"), v.cases[0].explanation.toString())
        assertTrue(v.cases[1].explanation.joinToString(" ").contains("below 3"), v.cases[1].explanation.toString())
        val lines = v.lines()
        assertEquals("Contradictory", lines[0])
        assertEquals("  None of the cases can hold:", lines[1])
        assertTrue(lines[2].startsWith("  - this.quantity < 2: "), lines[2])
    }

    @Test
    fun `the explanation field keeps the clash of the last branch`() {
        val v = contradictory("quantity > 5 and (quantity < 2 or quantity < 3)")
        assertEquals(
            listOf("this.quantity > 5 (from part 1) and this.quantity < 3 (from part 1) cannot both hold, because together they need this.quantity to be above 5 and below 3."),
            v.explanation,
        )
    }

    @Test
    fun `five cases of a stress condition are listed and the product case is explained by the sign fact`() {
        val v = contradictory(
            """quantity > 5 and price >= 0 and discount <= price and shipBy >= placedOn and (quantity * price < 0 or (status == "open" and status == "closed") or (quantity < 3 and discount > 0) or (shipBy < placedOn - 2 days or price + quantity < 0))""",
        )
        assertEquals(5, v.cases.size, v.lines().joinToString("\n"))
        assertEquals("(this.quantity * this.price) < 0", v.cases[0].label)
        assertTrue(v.cases.any { it.label == "this.quantity < 3 and this.discount > 0" })
        assertTrue(v.cases.any { it.label.contains("closed") }, v.cases.map { it.label }.toString())
        assertTrue(v.cases.any { it.label.startsWith("this.shipBy < ") })
        assertTrue(v.cases.any { it.label == "(this.price + this.quantity) < 0" })
        val product = v.cases[0].explanation.joinToString(" ")
        assertTrue(product.contains("this.price >= 0") && product.contains("this.quantity > 5") && product.contains("this.quantity * this.price"), product)
        assertTrue(
            v.cases[0].explanation.joinToString(" ").contains("the sign of a product follows from the signs of its factors"),
            v.cases[0].explanation.toString(),
        )
    }

    @Test
    fun `two ors in a row list the cases that the search closes`() {
        val v = contradictory("quantity > 5 and price >= 0 and (quantity < 2 or price < 0) and (quantity < 3 or price < -1)")
        // The search closes 3 groups of branches: the case `price < 0` of the first or closes before the second or is chosen, and the case `quantity < 2` needs both cases of the second or.
        assertEquals(3, v.cases.size, v.lines().joinToString("\n"))
        assertEquals("this.price < 0", v.cases.last().label)
    }

    @Test
    fun `a contradiction without an or has no cases`() {
        val v = contradictory("quantity > 5 and quantity < 3")
        assertTrue(v.cases.isEmpty())
        assertEquals(v.explanation.map { "  $it" }, v.lines().drop(1))
    }

    @Test
    fun `a product contradiction without an or keeps the sentence about the sign fact`() {
        val v = contradictory("quantity >= 0 and price >= 0 and quantity * price < 0")
        assertTrue(v.cases.isEmpty())
        assertTrue(v.explanation.joinToString(" ").contains("the sign of a product follows from the signs of its factors"), v.explanation.toString())
    }

    @Test
    fun `an if that the author wrote in a derived field still gives two cases`() {
        val c = Conditions(Model(Parser.parse("shape Ask as act { note: text  selfIfX: one Ask? = if note == \"x\" then this else none }\nshape Probe = Ask where note == \"x\" and selfIfX != this")))
        val v = Tableau(c).canHold("Ask", c.expanded(c.refinement("Probe")!!.condition))
        assertIs<Verdict.Contradictory>(v, v.lines().joinToString("\n"))
        assertEquals(2, v.cases.size, v.lines().joinToString("\n"))
    }

    @Test
    fun `a call of abs is not a case that the author wrote`() {
        val v = contradictory("abs(price) < 0")
        assertTrue(v.cases.isEmpty(), v.lines().joinToString("\n"))
        val w = contradictory("max(price, discount) < price")
        assertTrue(w.cases.isEmpty(), w.lines().joinToString("\n"))
    }
}
