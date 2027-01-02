package velle.prover.map

import velle.prover.conditions.Conditions
import velle.prover.tableau.Tableau
import velle.Model
import velle.Parser
import kotlin.test.Test
import kotlin.test.assertTrue

/** The inventory sorts what blocks an open question of a pair by the kind of each limitation, never by the words of the limitation. */
class InventoryTest {
    private fun details(spec: String): Set<String> {
        val conditions = Conditions(Model(Parser.parse(spec)))
        val tableau = Tableau(conditions)
        val map = RefinementMap.build(conditions, "test", tableau)
        return Inventory.build(conditions, "test", tableau, map).flatMap { pair -> pair.blocked }.flatMap { question -> question.details }.toSet()
    }

    @Test
    fun `comparisons with no whole-number point are a whole-number limitation`() {
        // Together the three rows have a solution over fractions and none over whole numbers.
        val found = details(
            """
            shape Amounts as act {
              x: integer
              y: integer
            }
            shape Low = Amounts where 3 * x + 2 * y <= 3 and y >= 3 * x - 2
            shape High = Amounts where 3 * x + y >= 2
            """.trimIndent(),
        )
        assertTrue("no whole-number witness" in found, found.toString())
        assertTrue("too many != comparisons" !in found, found.toString())
    }

    @Test
    fun `more not-equal comparisons than the reasoning checks are a limitation of their own`() {
        val found = details(
            """
            shape Amounts as act {
              a: decimal
              b: decimal
            }
            shape Apart = Amounts where a != 1 and a != 2 and a != 3 and a != 4
            shape AlsoApart = Amounts where a != 5 and a != 6 and a != 7 and a != b
            """.trimIndent(),
        )
        assertTrue("too many != comparisons" in found, found.toString())
        assertTrue("no whole-number witness" !in found, found.toString())
    }
}
