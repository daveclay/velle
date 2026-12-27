package conditionsolver.tableau

import conditionsolver.conditions.Conditions
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import velle.Model
import velle.Parser

/** Tests the explanation of a Contradictory verdict that rests on a background fact with several cases (see [ProductSigns] and [UnitCalls]). */
class ExplanationTest {
    private val spec = """
        shape Line {
          quantity: integer
          price: decimal
        }
        shape Account {
          openedOn: Date
          closedOn: Date
        }
    """.trimIndent()

    private fun explain(shape: String, predicate: String): String {
        val c = Conditions(Model(Parser.parse("$spec\nshape Probe = $shape where $predicate")))
        val v = Tableau(c).canHold(shape, c.expanded(c.refinement("Probe")!!.condition))
        return assertIs<Verdict.Contradictory>(v, predicate).explanation.joinToString(" ")
    }

    @Test
    fun `a product that is below zero names both factors that are at least zero`() {
        assertEquals(
            "this.quantity >= 0 (from part 1), this.price >= 0 (from part 1), and (this.quantity * this.price) < 0 (from part 1) cannot hold together, " +
                "because the sign of a product follows from the signs of its factors.",
            explain("Line", "quantity >= 0 and price >= 0 and quantity * price < 0"),
        )
    }

    @Test
    fun `a square that is below zero names the sign of a product`() {
        assertEquals(
            "(this.quantity * this.quantity) < 0 (from part 1) cannot hold, because the sign of a product follows from the signs of its factors.",
            explain("Line", "quantity * quantity < 0"),
        )
    }

    @Test
    fun `more than 2 whole weeks in under 7 days names both comparisons and the meaning of weeks`() {
        assertEquals(
            "weeks((this.closedOn - this.openedOn)) > 2 (from part 1) and (this.closedOn - this.openedOn) < 7 days (from part 1) cannot hold together, " +
                "because weeks counts only the whole weeks in a duration and drops the part of a week that is left over.",
            explain("Account", "weeks(closedOn - openedOn) > 2 and closedOn - openedOn < 7 days"),
        )
    }

    @Test
    fun `a product between 3 and 2 keeps the explanation that needs no fact`() {
        assertEquals(
            "(this.quantity * this.price) > 3 (from part 1) and (this.quantity * this.price) < 2 (from part 1) cannot both hold, " +
                "because together they need (this.quantity * this.price) to be above 3 and below 2.",
            explain("Line", "quantity * price > 3 and quantity * price < 2"),
        )
    }
}
