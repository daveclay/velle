package velle.prover.tableau

import velle.prover.conditions.Conditions
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import velle.Model
import velle.Parser

/** Bounds that the rules keep, proven by induction: one case for each way that the proof succeeds or stops. */
class InductiveFactsTest {
    private fun conditions(spec: String) = Conditions(Model(Parser.parse(spec.trimIndent())), readHeld = true)

    private fun bounds(spec: String): ProvenBounds = InductiveFacts(conditions(spec)).prove()

    private fun ProvenBounds.proven(text: String): ProvenBound? = proven.firstOrNull { it.text == text }

    private fun ProvenBounds.why(text: String): String? = unproven.firstOrNull { it.bound.text == text }?.reason


    @Test
    fun `a running maximum that starts at zero never goes below zero`() {
        val found = bounds(
            """
            shape Site as act { name: text }
            shape Meter { site: one Site
                          peak: integer initially 0 }
            shape Reading as act { meter: one Meter
                          value: integer }
            rule Install when Site { Meter from { site: this } }
            rule RaisePeak when Reading { meter.peak = max(meter.peak, value) }
            """,
        )
        val peak = assertNotNull(found.proven("Meter.peak >= 0"), found.toString())
        assertEquals(1, peak.pass)
        assertTrue(peak.creators.any { "Install" in it }, peak.creators.toString())
        assertTrue(peak.writers.any { "RaisePeak" in it }, peak.writers.toString())
        // The peak is not capped from above: a reading can be any size.
        assertTrue(found.proven("Meter.peak <= 0") == null)
    }

    @Test
    fun `a running minimum that starts at zero never goes above zero`() {
        val found = bounds(
            """
            shape Site as act { name: text }
            shape Meter { site: one Site
                          low: integer initially 0 }
            shape Reading as act { meter: one Meter
                          value: integer }
            rule Install when Site { Meter from { site: this } }
            rule Lower when Reading { meter.low = min(meter.low, value) }
            """,
        )
        assertNotNull(found.proven("Meter.low <= 0"), found.toString())
    }

    @Test
    fun `a counter that only grows never goes below its starting value`() {
        val found = bounds(
            """
            shape Site as act { name: text }
            shape Counter { site: one Site
                            n: integer initially 0 }
            shape Tick as act { counter: one Counter }
            rule Start when Site { Counter from { site: this } }
            rule Bump when Tick { counter.n = counter.n + 1 }
            """,
        )
        assertNotNull(found.proven("Counter.n >= 0"), found.toString())
    }

    @Test
    fun `a field that one rule can lower is not proven`() {
        val found = bounds(
            """
            shape Site as act { name: text }
            shape Counter { site: one Site
                            n: integer initially 0 }
            shape Tick as act { counter: one Counter }
            shape Undo as act { counter: one Counter }
            rule Start when Site { Counter from { site: this } }
            rule Bump when Tick { counter.n = counter.n + 1 }
            rule Back when Undo { counter.n = counter.n - 1 }
            """,
        )
        assertTrue(found.proven("Counter.n >= 0") == null, found.toString())
        assertTrue("Back" in found.why("Counter.n >= 0").orEmpty(), found.why("Counter.n >= 0").toString())
    }

    @Test
    fun `a field set by the input of an act is proven only when a refusal states the bound`() {
        val spec = """
            shape Deposit as act { amount: integer initially 0 }
            %s
        """
        assertTrue(bounds(spec.format("")).proven("Deposit.amount >= 0") == null)
        assertTrue("constraints" in bounds(spec.format("")).why("Deposit.amount >= 0").orEmpty())
        val refused = bounds(spec.format("never (Deposit where amount < 0)"))
        assertNotNull(refused.proven("Deposit.amount >= 0"), refused.toString())
    }

    @Test
    fun `a shape that nothing creates meets the constraints and nothing else`() {
        val spec = """
            shape Vendor { score: integer initially 0 }
            %s
        """
        val open = bounds(spec.format(""))
        assertTrue(open.proven("Vendor.score >= 0") == null, open.toString())
        assertTrue("outside Velle" in open.why("Vendor.score >= 0").orEmpty(), open.why("Vendor.score >= 0").toString())
        val stated = bounds(spec.format("never (Vendor where score < 0)"))
        assertNotNull(stated.proven("Vendor.score >= 0"), stated.toString())
    }

    @Test
    fun `a shape from outside Velle keeps a bound that its constraint states when every write keeps the bound`() {
        val spec = """
            shape Vendor { score: integer initially 0 }
            never (Vendor where score < 0)
            shape Praise as act { vendor: one Vendor }
            rule Add when Praise { vendor.score = vendor.score %s 1 }
        """
        assertNotNull(bounds(spec.format("+")).proven("Vendor.score >= 0"))
        assertTrue(bounds(spec.format("-")).proven("Vendor.score >= 0") == null)
    }

    @Test
    fun `a bound that needs another bound is proven in a later pass`() {
        val found = bounds(
            """
            shape Site as act { name: text }
            shape Meter { site: one Site
                          peak: integer initially 0
                          allowance: integer initially 100 }
            shape Reading as act { meter: one Meter
                          value: integer }
            never (Meter where allowance < 0)
            rule Install when Site { Meter from { site: this } }
            rule RaisePeak when Reading { meter.peak = max(meter.peak, value) }
            rule Trim when Meter on Nightly { this.allowance = peak }
            """,
        )
        assertEquals(1, found.proven("Meter.peak >= 0")?.pass, found.toString())
        assertEquals(2, found.proven("Meter.allowance >= 0")?.pass, found.toString())
    }

    @Test
    fun `a write that cannot be resolved stops every candidate`() {
        val found = bounds(
            """
            shape Site as act { name: text }
            shape Counter { site: one Site
                            n: integer initially 0 }
            shape Tick as act { counter: one Counter }
            rule Start when Site { Counter from { site: this } }
            rule Bump when Tick { counter.n = counter.n + 1 }
            rule Everyone when Tick { for each c in Counter { c.n = 0 - 1 } }
            """,
        )
        assertTrue(found.proven("Counter.n >= 0") == null, found.toString())
    }

    @Test
    fun `the refusal analysis uses a proven bound as a fact, so a scheduled rule that copies the running maximum is safe`() {
        val spec = """
            shape Site as act { name: text }
            shape Meter { site: one Site
                          peak: integer initially 0
                          allowance: integer initially 100
                          trimmed: boolean initially false }
            shape Reading as act { meter: one Meter
                          value: integer }
            never (Meter where allowance < 0)
            rule Install when Site { Meter from { site: this } }
            rule RaisePeak when Reading { meter.peak = %s }
            shape Untrimmed = Meter where allowance > peak and not trimmed
            rule Trim when Untrimmed on Nightly {
                this.allowance = peak
                this.trimmed = true
            }
        """
        fun trim(writer: String): RefusalFinding {
            val found = Refusals(conditions(spec.format(writer))).run("test")
            for (f in found.findings) for (check in listOfNotNull(f.witnessCheck, f.complementCheck, f.runCheck, f.complementRunCheck)) {
                assertTrue(check.disagreements.isEmpty(), "${f.rule}: ${check.disagreements}")
            }
            return found.findings.single { it.rule == "Trim" }
        }
        assertEquals(RefusalKind.SAFE, trim("max(meter.peak, value)").kind)
        // Without the bound, a state with a negative peak is allowed, and the strict test finds it.
        assertEquals(RefusalKind.SCHEDULED_ERROR, trim("value").kind)
    }

    @Test
    fun `a field that a rule copies from an act is bounded by the refusals of the act`() {
        val spec = """
            shape Member { balance: decimal initially 0 }
            act MakeDeposit { member: one Member
                                        amount: decimal }
            %s
            shape Deposit { member: one Member
                            amount: decimal }
            rule RecordDeposit when MakeDeposit { Deposit from { member: member, amount: amount } }
        """
        val refused = bounds(spec.format("never (MakeDeposit where amount <= 0)"))
        val found = assertNotNull(refused.proven("Deposit.amount > 0"), refused.toString())
        assertTrue(found.creators.any { "RecordDeposit" in it }, found.creators.toString())
        // The reason names the refusal of the act, which the creating step used as a fact about the act record.
        assertTrue(found.creators.any { "never (MakeDeposit where amount <= 0)" in it }, found.creators.toString())
        // Without a refusal on the act, the copied amount can be anything.
        val open = bounds(spec.format(""))
        assertTrue(open.proven("Deposit.amount >= 0") == null, open.toString())
    }

    @Test
    fun `a write of an act field keeps a bound only when the refusal of the act states the bound`() {
        val spec = """
            shape Vendor { score: integer initially 0 }
            never (Vendor where score < 0)
            act Praise { vendor: one Vendor
                                   points: integer }
            %s
            rule Add when Praise { vendor.score = vendor.score + points }
        """
        assertNotNull(bounds(spec.format("never (Praise where points < 0)")).proven("Vendor.score >= 0"))
        assertTrue(bounds(spec.format("")).proven("Vendor.score >= 0") == null)
    }

    @Test
    fun `a copy from an act field that the door refuses at or below a constant gives a strict bound`() {
        val found = bounds(
            """
            act Place { amount: decimal }
            never (Place where amount <= 0)
            shape Order { amount: decimal }
            rule Accept when Place { Order from { amount: amount } }
            """,
        )
        val strict = assertNotNull(found.proven("Order.amount > 0"), found.toString())
        assertTrue(strict.creators.any { "Accept" in it }, strict.creators.toString())
        // The weaker bound at the same constant follows from the strict one, so the list keeps only the strict bound.
        assertTrue(found.proven("Order.amount >= 0") == null)
    }

    @Test
    fun `a refusal that allows the constant gives the non-strict bound only`() {
        val found = bounds(
            """
            act Place { amount: decimal }
            never (Place where amount < 0)
            shape Order { amount: decimal }
            rule Accept when Place { Order from { amount: amount } }
            """,
        )
        assertNotNull(found.proven("Order.amount >= 0"), found.toString())
        assertTrue(found.proven("Order.amount > 0") == null)
        assertTrue(found.unproven.any { it.bound.text == "Order.amount > 0" })
    }

    @Test
    fun `a write that can reach the constant breaks the strict bound but keeps the non-strict one`() {
        val found = bounds(
            """
            act Place { amount: decimal }
            never (Place where amount <= 0)
            shape Order { amount: decimal }
            rule Accept when Place { Order from { amount: amount } }
            shape Trim as act { order: one Order }
            rule Halve when Trim { order.amount = order.amount - order.amount }
            """,
        )
        assertTrue(found.proven("Order.amount > 0") == null, found.toString())
    }
}
