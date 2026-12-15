package velle.conditionsolver.tableau

import velle.conditionsolver.conditions.Conditions
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import velle.Model
import velle.Parser

class AdvisoriesTest {
    private fun run(spec: String): SpecRefusals =
        Refusals(Conditions(Model(Parser.parse(spec.trimIndent())), readHeld = true)).run("test")

    private fun guaranteed(spec: String) = run(spec).guaranteed.map { it.constraint }

    private fun duplicated(spec: String) = run(spec).duplicated.map { it.refusal to it.constraint }

    // ── A constraint that the rules already guarantee ───────────────────────────────────────────────────

    private val created = """
        transient act Make { v: integer }
        %s
        shape Item { qty: integer }
        never (Item where qty <= 0)
        rule MakeItem when Make { Item from { qty: v } }
        %s
    """

    @Test
    fun `a constraint is guaranteed when the only creator copies a field that the act bounds`() {
        val found = guaranteed(created.format("never (Make where v <= 0)", ""))
        assertEquals(1, found.size, found.toString())
        assertTrue("Item" in found.single(), found.single())
    }

    @Test
    fun `a constraint is not guaranteed when the act does not bound the copied field`() {
        assertEquals(emptyList(), guaranteed(created.format("", "")))
    }

    @Test
    fun `a constraint is not guaranteed when another rule can write a bad value into the record`() {
        val spec = created.format(
            "never (Make where v <= 0)",
            """
            transient act Shrink { item: one Item
                                   v: integer }
            rule ApplyShrink when Shrink { item.qty = v }
            """,
        )
        assertEquals(emptyList(), guaranteed(spec))
    }

    @Test
    fun `a constraint is guaranteed when every rule that writes the field copies a bounded value`() {
        val spec = created.format(
            "never (Make where v <= 0)",
            """
            transient act Resize { item: one Item
                                   v: integer }
            never (Resize where v <= 0)
            rule ApplyResize when Resize { item.qty = v }
            """,
        )
        assertEquals(1, guaranteed(spec).size)
    }

    @Test
    fun `a shape that no rule creates is never reported as guaranteed`() {
        val spec = """
            shape Item { qty: integer }
            never (Item where qty <= 0)
        """
        val specRefusals = run(spec)
        assertEquals(emptyList(), specRefusals.guaranteed)
        assertEquals(emptyList(), specRefusals.notes)
    }

    @Test
    fun `a constraint over an act is never reported as guaranteed`() {
        val spec = """
            transient act Make { v: integer }
            never (Make where v <= 0)
            act Item { qty: integer }
            never (Item where qty <= 0)
            rule MakeItem when Make { Item from { qty: v } }
        """
        assertEquals(emptyList(), guaranteed(spec))
    }

    @Test
    fun `a record that arrives inline with an act is not guaranteed even when a rule creates records of the shape`() {
        val spec = """
            act Order { who: text } with lines
            shape Line { order: one Order
                         qty: integer }
            never (Line where qty <= 0)
            transient act AddLine { order: one Order
                                    qty: integer }
            never (AddLine where qty <= 0)
            rule Add when AddLine { Line from { order: order, qty: qty } }
        """
        assertEquals(emptyList(), guaranteed(spec))
    }

    /**
     * The circularity guard. The rule `Copy` reads a state between commits, where `Item` records that an earlier rule created are not yet checked.
     * When the constraint is used there as a fact about the state before `Copy` writes, the rule `Copy` looks safe, because the copied value
     * is bounded by the constraint itself. The ordinary question of the refusals report does that on purpose, and it answers "safe". The
     * proof that the constraint follows from the rules must not do that, so the constraint is not reported as guaranteed.
     */
    @Test
    fun `the constraint is not used as a fact about a state between commits`() {
        val spec = """
            transient act Make { v: integer }
            never (Make where v <= 0)
            shape Item { qty: integer }
            never (Item where qty <= 0)
            rule MakeItem when Make { Item from { qty: v } }
            rule Copy when Item { Item from { qty: qty } }
        """
        val specRefusals = run(spec)
        val copy = specRefusals.findings.single { it.rule == "Copy" }
        assertEquals(RefusalKind.SAFE, copy.kind, copy.toString())
        assertEquals(emptyList(), specRefusals.guaranteed)
    }

    @Test
    fun `leaving a prohibition out of a tableau removes the prohibition from the facts`() {
        val model = Model(Parser.parse("""
            shape Item { qty: integer }
            never (Item where qty <= 0)
        """.trimIndent()))
        val conditions = Conditions(model, readHeld = true)
        val question = conditions.expanded(conditions.prohibitions.single().condition)
        assertTrue(Tableau(conditions).canHold("Item", question) is Verdict.Contradictory)
        assertTrue(Tableau(conditions, excludedProhibitions = setOf(1)).canHold("Item", question) is Verdict.Possible)
    }

    // ── A refusal that duplicates a constraint ──────────────────────────────────────────────────────────

    private val resize = """
        transient act Resize { item: one Item
                               v: integer }
        %s
        shape Item { qty: integer }
        never (Item where qty < 0)
        rule Apply when %s { item.qty = v }
        %s
    """

    @Test
    fun `a refusal that turns away only acts whose rule would break a constraint is reported`() {
        val found = duplicated(resize.format("never (Resize where v < 0)", "Resize", ""))
        assertEquals(1, found.size, found.toString())
        assertTrue("Resize" in found.single().first && "Item" in found.single().second, found.toString())
    }

    @Test
    fun `a refusal that is stricter than the constraint is reported only when every act that it turns away breaks the constraint`() {
        assertEquals(1, duplicated(resize.format("never (Resize where v < -5)", "Resize", "")).size)
        assertEquals(emptyList(), duplicated(resize.format("never (Resize where v > 100)", "Resize", "")))
    }

    @Test
    fun `a refusal is not reported when the rule does not run for every act that the refusal turns away`() {
        assertEquals(emptyList(), duplicated(resize.format("never (Resize where v < 0)", "(Resize where v > 10)", "")))
    }

    /**
     * The circularity guard. When the refusal is used as a fact about the act, an act that breaks the refusal cannot exist, so every question
     * about such an act is contradictory and the refusal looks redundant. The two positive tests above fail in that case, because the check that
     * some act can break the refusal fails. This test adds a refusal that is not redundant, with no note left behind.
     */
    @Test
    fun `the refusal is not used as a fact about the act that it asks about`() {
        assertEquals(emptyList(), duplicated(resize.format("never (Resize where v < 0)", "(Resize where v > 10)", "")))
        val specRefusals = run(resize.format("never (Resize where v < 0)", "(Resize where v > 10)", ""))
        assertEquals(emptyList(), specRefusals.notes)
    }

    @Test
    fun `a refusal is not reported when a rule that the first rule sets off repairs the state`() {
        val spec = resize.format(
            "never (Resize where v < 0)", "Resize",
            """
            shape Negative = Item where qty < 0
            rule Clamp when Negative { qty = 0 }
            """,
        )
        assertEquals(emptyList(), duplicated(spec))
    }

    @Test
    fun `a refusal is not reported when a rule that fires beside the first rule repairs the state`() {
        val spec = resize.format(
            "never (Resize where v < 0)", "Resize",
            "rule Mend when Resize { item.qty = 0 }",
        )
        assertEquals(emptyList(), duplicated(spec))
    }

    @Test
    fun `a rule that is about another transient act never repairs the state, because that act arrives in a transaction of its own`() {
        // Raise reads the quantity and writes it, so the tableau cannot rule out that a write of Apply sets off Raise. A transaction holds one act, and a Raise record exists only in the commit of
        // its arrival, so Raise cannot fire after Apply in the transaction of a Resize.
        val spec = resize.format(
            "never (Resize where v < 0)", "Resize",
            """
            transient act Raise { item: one Item }
            rule ApplyRaise when (Raise where item.qty < 0) { item.qty = 0 }
            """,
        )
        assertEquals(1, duplicated(spec).size, duplicated(spec).toString())
    }
}
