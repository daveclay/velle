package velle.prover.tableau

import velle.prover.conditions.Conditions
import kotlin.test.Test
import kotlin.test.assertIs
import velle.Model
import velle.Parser

/** The tableau orders the constants of an extension type that declares an order, as Velle's runtime compares two values of the type. */
class OrderedExtensionConstantsTest {
    private fun verdict(predicate: String): Verdict {
        val spec = """
            uses conditiontest.Price
            shape Order as act {
                amount: Price
                limit: Price
                label: text?
            }
            shape Probe = Order where $predicate
        """.trimIndent()
        val conditions = Conditions(Model(Parser.parse(spec)))
        return Tableau(conditions).canHold("Order", conditions.expanded(conditions.refinement("Probe")!!.condition))
    }

    @Test
    fun `an amount above 100 and at most 99_99 cannot hold together`() {
        assertIs<Verdict.Contradictory>(verdict("amount > 100 and amount <= 99.99"))
    }

    @Test
    fun `an amount above 100 and at most 100 cannot hold together`() {
        assertIs<Verdict.Contradictory>(verdict("amount > 100 and amount <= 100"))
    }

    @Test
    fun `an amount above 100 and below a limit that is below 50 cannot hold together`() {
        assertIs<Verdict.Contradictory>(verdict("amount > 100 and amount < limit and limit < 50"))
    }

    @Test
    fun `an amount above 100 and above 50 is not a contradiction`() {
        val answer = verdict("amount > 100 and amount > 50")
        kotlin.test.assertTrue(answer !is Verdict.Contradictory, answer.toString())
    }

    @Test
    fun `an amount above 100 and above 50 comes with a checked example`() {
        // Velle's V1 (two changes meet at one commit) shows this example: an Order whose amount is above 100.
        val answer = verdict("amount > 100 and amount > 50")
        assertIs<Verdict.Possible>(answer, answer.toString())
        kotlin.test.assertNotNull(answer.sketch.example, answer.sketch.unchecked?.why ?: answer.toString())
    }
}
