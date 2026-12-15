package velle.conditionsolver.tableau

import velle.conditionsolver.conditions.Conditions
import velle.conditionsolver.loadModel
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import velle.Model
import velle.Parser

/**
 * A constraint that reads a sum over a collection, and a rule that creates a record that joins the collection. The new value of the sum is the old value plus what the
 * new record adds, and the old value is the value in the settled books, where the constraint held.
 */
class SumCreationTest {
    private fun original(example: String) = Conditions(loadModel(File("../examples/$example/$example.velle")), readHeld = true)
    private fun mutant(example: String, name: String) = Conditions(loadModel(File("src/test/resources/conditionsolver/mutants/$example/$name.velle")), readHeld = true)

    private fun answer(conditions: Conditions, rule: String, constraintStart: String, witness: WitnessBounds? = null, search: (RefusalFinding) -> Boolean = { false }): RefusalFinding {
        val found = Refusals(conditions, witness, search).run("test").findings.filter { it.rule == rule && it.constraint.startsWith(constraintStart) }
        assertEquals(1, found.size, found.toString())
        return found.single()
    }

    // ── The pharmacy example ────────────────────────────────────────────────

    @Test
    fun `a fill that the request allows only when the lot holds enough cannot take the lot below zero`() {
        val finding = answer(original("pharmacy"), "RecordFill", "9:")
        assertEquals(RefusalKind.SAFE, finding.kind, finding.toString())
    }

    @Test
    fun `a count sets the balance to what was counted, so the adjustment cannot take the lot below zero`() {
        val finding = answer(original("pharmacy"), "AdjustCount", "9:")
        assertEquals(RefusalKind.SAFE, finding.kind, finding.toString())
    }

    @Test
    fun `the mutant that compares the fill with what was received leaves some fills refused at the end, and a witness shows one`() {
        val search = WitnessBounds(maxSteps = 12, millis = 60_000)
        val finding = answer(mutant("pharmacy", "ph-fill-dispensable-received"), "RecordFill", "9:", search) { it.rule == "RecordFill" && it.constraint.startsWith("9:") }
        assertEquals(RefusalKind.REFUSED_AT_END, finding.kind, finding.toString())
        // The example shows an earlier fill that the lot already gave out, and the evaluator accepted the example.
        assertNotNull(finding.witnessExample)
        assertEquals(emptyList(), finding.witnessCheck?.disagreements)
        val witness = assertIs<WitnessResult.Found>(finding.witnessSearch, finding.witnessSearch.toString())
        assertTrue(witness.finalRun.contains("9: never (StockLot where onHand < 0)"), witness.finalRun)
    }

    // ── Small specs ─────────────────────────────────────────────────────────

    private val wallet = """
        act Wallet {
          funds: integer
          spent: integer = sum(charges, amount)
          left: integer = funds - spent
        }
        shape Charge {
          wallet: one Wallet
          amount: integer
        }
        never (Wallet where left < 0)
        transient act Buy {
          wallet: one Wallet
          amount: integer
        }
        never (Buy where amount < 0)
    """

    private fun small(extra: String, witness: WitnessBounds? = null, search: (RefusalFinding) -> Boolean = { false }): List<RefusalFinding> =
        Refusals(Conditions(Model(Parser.parse((wallet + extra).trimIndent()))), witness, search).run("test").findings.filter { it.constraint.startsWith("1:") }

    @Test
    fun `one charge that the refusal keeps within what is left is safe, and one that the refusal keeps within the funds is refused at the end`() {
        val safe = small(
            """
            never (Buy where amount > wallet.left)
            rule Pay when Buy { Charge from { wallet: wallet, amount: amount } }
            """,
        ).single { it.rule == "Pay" }
        assertEquals(RefusalKind.SAFE, safe.kind, safe.toString())

        val refused = small(
            """
            never (Buy where amount > wallet.funds)
            rule Pay when Buy { Charge from { wallet: wallet, amount: amount } }
            """,
        ).single { it.rule == "Pay" }
        assertEquals(RefusalKind.REFUSED_AT_END, refused.kind, refused.toString())
        assertNotNull(refused.witnessExample)
        assertEquals(emptyList(), refused.witnessCheck?.disagreements)
    }

    @Test
    fun `two rules that add to the same sum in one transaction are both counted`() {
        val rules = """
            rule Pay when Buy { Charge from { wallet: wallet, amount: amount } }
            rule Fee when Buy { Charge from { wallet: wallet, amount: 1 } }
        """
        // The refusal leaves room for the amount and for the fee of 1, so both charges fit.
        val safe = small("never (Buy where amount + 1 > wallet.left)\n$rules")
        assertEquals(listOf(RefusalKind.SAFE, RefusalKind.SAFE), safe.map { it.kind }, safe.toString())

        // The refusal leaves room for the amount only, so a fee of 1 on top can take the wallet below zero. The write of Pay alone is within the refusal, so Pay is safe, and Fee,
        // which the tree follows together with Pay (the two rules are set off by the same act), is the finding. The concrete run of the whole transaction breaks the constraint.
        val tight = small("never (Buy where amount > wallet.left)\n$rules")
        assertEquals(RefusalKind.SAFE, tight.single { it.rule == "Pay" }.kind, tight.toString())
        val fee = tight.single { it.rule == "Fee" }
        assertEquals(RefusalKind.REFUSED_AT_END, fee.kind, fee.toString())
        assertEquals(CheckOutcome.Status.AGREED, fee.runCheck?.status, fee.runReport)
        assertTrue("Pay" in fee.path && "Fee" in fee.path, fee.path)
    }

    @Test
    fun `a rule that rewrites the summed field stays could not tell, and the reason names the write`() {
        val finding = small(
            """
            never (Buy where amount > wallet.left)
            rule Pay when Buy { Charge from { wallet: wallet, amount: amount } }
            rule Cap when (Charge where amount > 100) { amount = 100 }
            """,
        ).single { it.rule == "Pay" }
        assertEquals(RefusalKind.COULD_NOT_TELL, finding.kind, finding.toString())
        assertTrue("amount" in finding.reason, finding.reason)
        assertNull(finding.witness)
    }

    @Test
    fun `a rule that deletes a record of the summed collection stays could not tell`() {
        val finding = small(
            """
            never (Buy where amount > wallet.left)
            rule Pay when Buy { Charge from { wallet: wallet, amount: amount } }
            rule Prune when (Charge where amount == 0) { delete this }
            """,
        ).single { it.rule == "Pay" }
        assertEquals(RefusalKind.COULD_NOT_TELL, finding.kind, finding.toString())
        assertTrue("delete" in finding.reason || "Prune" in finding.reason, finding.reason)
    }

    @Test
    fun `a summed field that the new record may leave absent stays could not tell`() {
        val optional = (wallet.replace("amount: integer\n        }\n        never (Wallet", "amount: integer?\n        }\n        never (Wallet")).trimIndent()
        val found = Refusals(
            Conditions(Model(Parser.parse(optional + "\nnever (Buy where amount > wallet.left)\nrule Pay when Buy { Charge from { wallet: wallet, amount: amount } }"))), null,
        ).run("test").findings.single { it.rule == "Pay" && it.constraint.startsWith("1:") }
        assertEquals(RefusalKind.COULD_NOT_TELL, found.kind, found.toString())
        assertTrue("absent" in found.reason, found.reason)
    }
}
