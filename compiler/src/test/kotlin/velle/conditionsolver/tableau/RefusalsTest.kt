package velle.conditionsolver.tableau

import velle.conditionsolver.conditions.Conditions
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import velle.Model
import velle.Parser

class RefusalsTest {
    /** Every spec in this file also serves as a check of the examples: the evaluator must never disagree with an example that a finding keeps. */
    private fun findings(spec: String, readHeld: Boolean = true): List<RefusalFinding> {
        val found = Refusals(Conditions(Model(Parser.parse(spec.trimIndent())), readHeld)).run("test").findings
        for (finding in found) for (check in listOfNotNull(finding.witnessCheck, finding.complementCheck, finding.runCheck, finding.complementRunCheck)) {
            assertTrue(check.disagreements.isEmpty(), "${finding.rule} against ${finding.constraint}: ${check.disagreements}")
        }
        return found
    }

    private fun only(spec: String, rule: String, kind: RefusalKind, readHeld: Boolean = true): RefusalFinding {
        val all = findings(spec, readHeld).filter { it.rule == rule }
        assertEquals(1, all.size, all.toString())
        assertEquals(kind, all.single().kind, all.single().toString())
        return all.single()
    }

    // ── (a) A rule copies an act field into a record, and the act does not refuse the bad value ─────────

    @Test
    fun `a rule that copies a field the act does not bound refuses some inputs when the transaction ends`() {
        val finding = only(
            """
            transient act Reserve { slot: integer }
            shape Hold { slot: integer }
            never (Hold where slot < 0)
            rule MakeHold when Reserve { Hold from { slot: slot } }
            """,
            "MakeHold", RefusalKind.REFUSED_AT_END,
        )
        assertNotNull(finding.witness)
        assertTrue(finding.someFiringSucceeds)
        assertTrue("error" !in finding.reason && "never succeed" !in finding.reason, finding.reason)
    }

    // ── (b) The act refuses the same bound, so the rule is safe ─────────────────────────────────────────

    @Test
    fun `a rule that copies a field the act already bounds is safe`() {
        only(
            """
            transient act Reserve { slot: integer }
            never (Reserve where slot < 0)
            shape Hold { slot: integer }
            never (Hold where slot < 0)
            rule MakeHold when Reserve { Hold from { slot: slot } }
            """,
            "MakeHold", RefusalKind.SAFE,
        )
    }

    @Test
    fun `an assignment that copies an unbounded act field refuses some inputs at the end and a bounded one is safe`() {
        val spec = """
            transient act Resize { item: one Item
                                   qty: integer }
            shape Item { qty: integer }
            never (Item where qty < 0)
            %s
            rule Apply when Resize { item.qty = qty }
        """
        only(spec.format(""), "Apply", RefusalKind.REFUSED_AT_END)
        only(spec.format("never (Resize where qty < 0)"), "Apply", RefusalKind.SAFE)
    }

    // ── (c) A unique key on a created shape with no guard at the door ───────────────────────────────────

    @Test
    fun `a unique key on a created shape with no guard at the door refuses a repeated key at the end, and is not an error`() {
        only(
            """
            transient act Claim { seat: integer }
            shape Seat { number: integer unique }
            rule Take when Claim { Seat from { number: seat } }
            """,
            "Take", RefusalKind.REFUSED_AT_END,
        )
    }

    @Test
    fun `a guard at the door that finds the taken seat makes the key safe`() {
        only(
            """
            transient act Claim { seat: integer }
            shape Seat { number: integer unique }
            never (Claim where exists (Seat where number == this.seat))
            rule Take when Claim { Seat from { number: seat } }
            """,
            "Take", RefusalKind.SAFE,
        )
    }

    // ── (d) A rule that the first rule sets off changes the state back ──────────────────────────────────

    @Test
    fun `a rule whose every firing is refused is safe when a consequence always changes the state back`() {
        val finding = only(
            """
            transient act Reserve { slot: integer }
            shape Hold { slot: integer }
            never (Hold where slot < 0)
            rule MakeHold when Reserve { Hold from { slot: -1 } }
            shape Negative = Hold where slot < 0
            rule Clamp when Negative { slot = 0 }
            """,
            "MakeHold", RefusalKind.SAFE,
        )
        // Clamp fires for the Hold record that MakeHold creates, and the tree follows that firing.
        assertTrue("Clamp" in finding.reason, finding.reason)
    }

    @Test
    fun `a rule that a later rule can change back but that can also succeed is only refused at the end for some inputs, or could not be told`() {
        val all = findings(
            """
            transient act Reserve { slot: integer }
            shape Hold { slot: integer }
            never (Hold where slot < 0)
            rule MakeHold when Reserve { Hold from { slot: slot } }
            shape Negative = Hold where slot < 0
            rule Clamp when Negative { slot = 0 }
            """,
        ).filter { it.rule == "MakeHold" }
        assertEquals(1, all.size)
        // Both paths end allowed: a negative slot is clamped by Clamp, and a slot that is not negative never meets the constraint.
        assertEquals(RefusalKind.SAFE, all.single().kind, all.single().toString())
    }

    // ── Every firing is refused: the spec contradicts itself ────────────────────────────────────────────

    @Test
    fun `a rule that always sets a field to a forbidden value is an error`() {
        val finding = only(
            """
            transient act Touch { item: one Item }
            shape Item { f: integer }
            never (Item where f == 0)
            rule Zero when Touch { item.f = 0 }
            """,
            "Zero", RefusalKind.ERROR,
        )
        assertTrue("never succeed" in finding.reason, finding.reason)
    }

    @Test
    fun `a rule that creates a record that the constraint always refuses is an error`() {
        only(
            """
            transient act Reserve { slot: integer }
            shape Hold { slot: integer }
            never (Hold where slot < 5)
            rule MakeHold when Reserve { Hold from { slot: 1 } }
            """,
            "MakeHold", RefusalKind.ERROR,
        )
    }

    // ── A rule whose trigger never holds is a different finding ─────────────────────────────────────────

    @Test
    fun `a rule whose trigger can never hold is noted and is not an error`() {
        val all = findings(
            """
            transient act Touch { item: one Item
                                  qty: integer }
            never (Touch where qty > 0)
            shape Item { f: integer }
            never (Item where f == 0)
            rule Zero when (Touch where qty > 0) { item.f = 0 }
            """,
        ).filter { it.rule == "Zero" }
        assertTrue(all.none { it.kind == RefusalKind.ERROR }, all.toString())
        assertTrue(all.any { it.kind == RefusalKind.NEVER_FIRES }, all.toString())
    }

    // ── (e) Deleting a record that a required reference holds ──────────────────────────────────────────

    private val sellers = """
        shape Seller { name: text }
        shape Payout { seller: one Seller }
        transient act Close { seller: one Seller }
        %s
        rule ApplyClose when Close { delete seller }
    """

    @Test
    fun `deleting a record that a required reference holds is refused at the end for the sellers that are held`() {
        val finding = only(sellers.format(""), "ApplyClose", RefusalKind.REFUSED_AT_END)
        assertTrue("Payout.seller" in finding.constraint, finding.constraint)
    }

    @Test
    fun `a guard at the door that says the record is held makes the deletion safe`() {
        only(sellers.format("never (Close where seller is held)"), "ApplyClose", RefusalKind.SAFE)
        only(sellers.format("never (Close where exists Payout for seller)"), "ApplyClose", RefusalKind.SAFE, readHeld = false)
    }

    @Test
    fun `a rule that moves the reference and deletes the record is refused at the end when another record may still hold it`() {
        only(
            """
            shape Seller { name: text }
            shape Payout { seller: one Seller }
            transient act HandOver { payout: one Payout
                                     departing: one Seller
                                     successor: one Seller }
            rule Apply when HandOver {
                payout.seller = successor
                delete departing
            }
            """,
            "Apply", RefusalKind.REFUSED_AT_END,
        )
    }

    // ── (f) A form that the first version does not follow ──────────────────────────────────────────────

    @Test
    fun `a constraint that sums the created shape is refused at the end when the act does not bound the amount, and safe when the act does`() {
        // The tableau used to answer "could not tell" here, because the first version did not follow a sum over a collection that the rule adds to.
        val spec = """
            shape Account { name: text }
            shape Line { account: one Account
                         amount: integer }
            never (Account where sum(lines, amount) < 0)
            transient act Post { account: one Account
                                 amount: integer }
            %s
            rule Apply when Post { Line from { account: account, amount: amount } }
            """
        only(spec.format(""), "Apply", RefusalKind.REFUSED_AT_END)
        only(spec.format("never (Post where amount < 0)"), "Apply", RefusalKind.SAFE)
    }

    @Test
    fun `a constraint that selects from the created shape gives could not tell with a reason`() {
        val finding = only(
            """
            shape Account { name: text }
            shape Line { account: one Account
                         amount: integer }
            never (Account where latest(lines by amount).amount < 0)
            transient act Post { account: one Account
                                 amount: integer }
            rule Apply when Post { Line from { account: account, amount: amount } }
            """,
            "Apply", RefusalKind.COULD_NOT_TELL,
        )
        assertTrue("selects" in finding.reason, finding.reason)
    }

    @Test
    fun `a write inside a for each block gives could not tell`() {
        val finding = only(
            """
            shape Account { name: text }
            shape Line { account: one Account
                         amount: integer }
            never (Line where amount < 0)
            transient act Post { account: one Account }
            rule Apply when Post {
                for each n from 1 to 3 { Line from { account: account, amount: n } }
            }
            """,
            "Apply", RefusalKind.COULD_NOT_TELL,
        )
        assertTrue("for each" in finding.reason, finding.reason)
    }

    // ── Writes that cannot hurt ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `creating records that a constraint needs to be absent is safe without asking`() {
        val finding = findings(
            """
            shape Hold { slot: integer }
            shape Release { hold: one Hold }
            shape Standing = Hold where not exists Release for this
            never (Standing where exists (Standing as other where other.slot == this.slot and not (other == this)))
            transient act Let { hold: one Hold }
            rule ApplyLet when Let { Release from { hold: hold } }
            """,
        ).single()
        assertEquals(RefusalKind.SAFE, finding.kind)
    }
}
