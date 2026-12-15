package velle.conditionsolver.tableau

import org.junit.jupiter.api.Tag
import velle.conditionsolver.conditions.Conditions
import velle.conditionsolver.loadModel
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import velle.Model
import velle.Parser

/**
 * The two advisories that rest on a witness: a rule that can create a second record for the same member (SecondRecords.kt), and a refusal on one act that another path to the same
 * state lacks (UnrefusedPaths.kt). Each advisory is reported only when the witness search finds a concrete example, so each test also checks that the quiet cases stay quiet.
 */
class SecondPathAdvisoriesTest {
    private val bounds = WitnessBounds(millis = 15_000)

    private fun file(path: String) = Conditions(loadModel(File(path)), readHeld = true)
    private fun inline(spec: String) = Conditions(Model(Parser.parse(spec.trimIndent())), readHeld = true)

    @Test
    fun `the run reports the advisories only when the option is on`() {
        val billing = file("../examples/billing/billing.velle")
        assertEquals(emptyList(), Refusals(billing, WitnessBounds(millis = 500)).run("billing").secondRecords)
        val vendors = file("../examples/vendors/vendors.velle")
        val on = Refusals(vendors, WitnessBounds(millis = 6_000)).also { it.advisories = true }.run("vendors")
        assertEquals(1, on.unrefusedPaths.size)
    }

    /** A test that expects no advisory needs only a short search, because a quiet answer is the same however long the search runs. */
    private val short = WitnessBounds(millis = 1_500, maxStates = 3_000)

    private fun second(conditions: Conditions, limits: WitnessBounds = bounds) = SecondRecords(conditions, WitnessSearch(conditions, limits)).find()
    private fun unrefused(conditions: Conditions, limits: WitnessBounds = bounds) = UnrefusedPaths(conditions, WitnessSearch(conditions, limits)).find()

    // ── A second record for the same member ──

    @Test
    fun `billing reports that SendReceipt can create a second Receipt for the same Invoice`() {
        val result = second(file("../examples/billing/billing.velle"))
        val advisory = result.advisories.single()
        assertEquals("SendReceipt", advisory.rule)
        assertEquals(
            "SendReceipt can create a second Receipt for the same Invoice. An Invoice can leave PaidInvoice and enter PaidInvoice again, and the trigger does not check for an existing Receipt.",
            advisory.sentence,
        )
        assertTrue(advisory.witness.proofLines().isNotEmpty())
        assertEquals("If one Receipt per Invoice is intended, add `not exists Receipt for this` to the trigger, or state a constraint.", advisory.suggestion)
    }

    @Test
    fun `the guard in FlagThinMargin keeps the vendors spec quiet`() {
        val result = second(file("../examples/vendors/vendors.velle"), short)
        assertEquals(emptyList(), result.advisories.map { it.sentence })
        assertEquals(emptyList(), result.dropped)
    }

    @Tag("slow")
    @Test
    fun `a trigger that already looks at the records of the created shape keeps the rule quiet`() {
        // One open flag at a time (membership) and a budget of three attempts (payments): the author has written the guard in terms of the records that exist.
        assertEquals(emptyList(), second(file("../examples/membership/membership.velle"), short).advisories)
        assertEquals(emptyList(), second(file("../examples/payments/payments.velle"), short).advisories.filter { it.rule == "RetryCharge" })
    }

    private val receipts = """
        shape Invoice { total: integer  paid: integer }
        shape Receipt { invoice: one Invoice }
        shape Paid = Invoice where paid >= total
        act Open { total: integer }
        rule Admit when Open { Invoice from { total: total, paid: 0 } }
        act Pay { invoice: one Invoice  amount: integer }
        rule ApplyPay when Pay { invoice.paid = invoice.paid + amount }
        act Bill { invoice: one Invoice  extra: integer }
        rule ApplyBill when Bill { invoice.total = invoice.total + extra }
    """

    @Test
    fun `a spec where the invoice can leave and enter the shape again reports the second record`() {
        val spec = receipts + """
            rule SendReceipt when Paid { Receipt from { invoice: this } }
        """
        assertEquals(listOf("SendReceipt"), second(inline(spec)).advisories.map { it.rule })
    }

    @Test
    fun `a constraint that allows one record for each invoice keeps the rule quiet`() {
        val spec = receipts + """
            rule SendReceipt when Paid { Receipt from { invoice: this } }
            never (Receipt where exists (Receipt as other where other.invoice == this.invoice and not (other == this)))
        """
        val result = second(inline(spec), short)
        assertEquals(emptyList(), result.advisories)
    }

    @Test
    fun `a spec where the member cannot enter the shape again keeps the rule quiet`() {
        val spec = """
            shape Invoice { total: integer }
            shape Receipt { invoice: one Invoice }
            shape Paid = Invoice where total >= 10
            act Open { total: integer }
            rule Admit when Open { Invoice from { total: total } }
            rule SendReceipt when Paid { Receipt from { invoice: this } }
        """
        val result = second(inline(spec), short)
        assertEquals(emptyList(), result.advisories)
    }

    // ── A refusal that another path lacks ──

    @Test
    fun `vendors reports that a Product can be created with a price below its cost`() {
        val result = unrefused(file("../examples/vendors/vendors.velle"))
        val advisory = result.advisories.single()
        assertEquals("ChangePrice", advisory.act)
        assertEquals("Product", advisory.shape)
        assertEquals("price < cost", advisory.state)
        assertEquals("ListProduct", advisory.starter)
        assertEquals(listOf("RecordProduct"), advisory.through)
        assertEquals("If no Product should meet `price < cost`, state `never (Product where price < cost)`.", advisory.suggestion)
    }

    private val catalogue = """
        shape Item { name: text  price: integer  cost: integer }
        act Add { name: text  price: integer  cost: integer }
        rule Make when Add { Item from { name: name, price: price, cost: cost } }
        act Reprice { item: one Item  price: integer }
        rule ApplyReprice when Reprice { item.price = price }
    """

    @Test
    fun `a refusal that reads the old value is about a change and stays quiet`() {
        val spec = catalogue + """
            never (Reprice where price < item.price)
        """
        val result = unrefused(inline(spec), short)
        assertEquals(emptyList(), result.advisories)
        assertEquals(emptyList(), result.dropped)
    }

    @Test
    fun `a constraint that already forbids the state keeps the refusal quiet`() {
        val spec = catalogue + """
            never (Reprice where price < item.cost)
            never (Item where price < cost)
        """
        val result = unrefused(inline(spec), short)
        assertEquals(emptyList(), result.advisories)
        assertEquals(emptyList(), result.dropped)
    }

    @Tag("slow")
    @Test
    fun `a refusal that no other act can get around has no witness and stays quiet`() {
        val spec = """
            shape Item { name: text  price: integer  cost: integer }
            act Add { name: text  price: integer  cost: integer }
            never (Add where price < cost)
            rule Make when Add { Item from { name: name, price: price, cost: cost } }
            act Reprice { item: one Item  price: integer }
            rule ApplyReprice when Reprice { item.price = price }
            never (Reprice where price < item.cost)
        """
        val result = unrefused(inline(spec), short)
        assertEquals(emptyList(), result.advisories)
    }

    @Test
    fun `the same catalogue without a limit on Add reports the second path`() {
        val spec = catalogue + """
            never (Reprice where price < item.cost)
        """
        val advisory = unrefused(inline(spec)).advisories.single()
        assertEquals("Add", advisory.starter)
        assertEquals("price < cost", advisory.state)
    }

    @Test
    fun `a refusal that reads a field of the act that the rule does not copy gives up`() {
        val spec = catalogue.replace("act Reprice { item: one Item  price: integer }", "act Reprice { item: one Item  price: integer  floor: integer }") + """
            never (Reprice where floor < item.cost)
        """
        val result = unrefused(inline(spec), short)
        assertEquals(emptyList(), result.advisories)
        assertEquals(emptyList(), result.dropped)
    }
}
