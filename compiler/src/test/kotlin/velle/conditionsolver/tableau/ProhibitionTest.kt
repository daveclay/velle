package velle.conditionsolver.tableau

import velle.conditionsolver.conditions.Conditions
import velle.conditionsolver.conditions.Not
import velle.conditionsolver.map.RefinementMap
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import velle.Model
import velle.Parser

class ProhibitionTest {
    private fun conditions(spec: String) = Conditions(Model(Parser.parse(spec.trimIndent())))

    /** The verdict for the refinement [name] of [base] over [spec], under the setting [use]. */
    private fun verdict(spec: String, base: String, name: String, use: ProhibitionUse, nodeLimit: Int = 200): Verdict {
        val specConditions = conditions(spec)
        return Tableau(specConditions, nodeLimit = nodeLimit, prohibitionUse = use).canHold(base, specConditions.expanded(specConditions.refinement(name)!!.condition))
    }

    private fun assertContradictory(verdict: Verdict) = assertIs<Verdict.Contradictory>(verdict, verdict.toString())
    private fun assertNotContradictory(verdict: Verdict) = assertTrue(verdict !is Verdict.Contradictory, verdict.toString())

    private val off = ProhibitionUse.OFF
    private val between = ProhibitionUse.BETWEEN_COMMITS
    private val all = ProhibitionUse.ALL

    // ── How a prohibition is resolved ───────────────────────────────────────

    @Test
    fun `a never describes the forbidden records, and a requires describes the records that break the requirement`() {
        val specConditions = conditions(
            """
            act Item { qty: integer }
            never (Item where qty < 0)
            Item requires qty >= 0
            """,
        )
        val (never, requires) = specConditions.prohibitions
        assertEquals("never", never.keyword)
        assertEquals("requires", requires.keyword)
        // Both state the same forbidden configuration: an Item whose quantity is below zero.
        assertEquals(never.condition, requires.condition)
    }

    @Test
    fun `a requirement on an optional value is broken when the value is absent`() {
        val specConditions = conditions(
            """
            act Item { bonus: decimal? }
            Item requires bonus > 0
            """,
        )
        // The comparison bonus <= 0 is not the opposite of bonus > 0, because an absent bonus fails both; the forbidden form keeps the negation.
        val forbidden = specConditions.prohibitions.single().condition
        assertIs<Not>(forbidden)
        val shape = "shape NoBonus = Item where bonus is none"
        val spec = "act Item { bonus: decimal? }\nItem requires bonus > 0\n$shape"
        assertContradictory(verdict(spec, "Item", "NoBonus", all))
        assertNotContradictory(verdict(spec, "Item", "NoBonus", off))
    }

    @Test
    fun `the role gate in an act header is a requirement`() {
        val specConditions = conditions(
            """
            act Person { role: text }
            shape Administrator = Person where role == "admin"
            act Renew by Administrator { note: text }
            """,
        )
        val gate = specConditions.prohibitions.single { it.decl.fromActorClause }
        assertEquals("requires", gate.keyword)
        assertEquals(setOf("Renew"), gate.bases)
        val forbidden = assertIs<Not>(specConditions.expanded(gate.condition))
        assertTrue("Administrator" in forbidden.toString(), forbidden.toString())
    }

    // ── The tableau ─────────────────────────────────────────────────────────

    @Test
    fun `a prohibition on the subject empties a refinement that is built from the forbidden condition`() {
        val spec = """
            act Item { qty: integer }
            never (Item where qty < 0)
            shape Negative = Item where qty < 0
        """
        assertNotContradictory(verdict(spec, "Item", "Negative", off))
        val contradictory = assertIs<Verdict.Contradictory>(verdict(spec, "Item", "Negative", between))
        assertEquals(listOf(1), contradictory.prohibitions)
        assertTrue("prohibition 1" in contradictory.explanation.joinToString(" "), contradictory.explanation.toString())
        assertContradictory(verdict(spec, "Item", "Negative", all))
    }

    @Test
    fun `a prohibition that reads through a record field applies between commits only when no rule assigns the field`() {
        val spec = """
            act Customer { limit: decimal }
            act Order { amount: decimal
                        customer: one Customer }
            never (Order where amount > customer.limit)
            shape OverLimit = Order where amount > customer.limit
        """
        // No rule writes anything, so nothing can move the prohibition.
        assertContradictory(verdict(spec, "Order", "OverLimit", between))

        val moved = spec + """
            shape Raise { customer: one Customer }
            rule RaiseLimit when Raise { customer.limit = 1000 }
        """
        assertNotContradictory(verdict(moved, "Order", "OverLimit", off))
        assertNotContradictory(verdict(moved, "Order", "OverLimit", between))
        assertContradictory(verdict(moved, "Order", "OverLimit", all))
        val skipped = Tableau(conditions(moved), prohibitionUse = between).skippedProhibitions.single()
        assertEquals(
            "the rule RaiseLimit assigns customer.limit, and the prohibition reads the field Customer.limit",
            skipped.reason,
        )

        // A rule that assigns some other field leaves the prohibition fixed.
        val elsewhere = """
            act Customer { limit: decimal
                           label: text }
            act Order { amount: decimal
                        customer: one Customer }
            never (Order where amount > customer.limit)
            shape OverLimit = Order where amount > customer.limit
            shape Rename { customer: one Customer }
            rule Relabel when Rename { customer.label = "x" }
        """
        assertContradictory(verdict(elsewhere, "Order", "OverLimit", between))
    }

    @Test
    fun `a prohibition about another shape applies to the record that the subject reaches`() {
        val spec = """
            act Customer { limit: decimal }
            act Order { amount: decimal
                        customer: one Customer }
            never (Customer where limit < 0)
            shape Odd = Order where customer.limit < 0
        """
        assertNotContradictory(verdict(spec, "Order", "Odd", off))
        assertContradictory(verdict(spec, "Order", "Odd", between))
        assertContradictory(verdict(spec, "Order", "Odd", all))
    }

    @Test
    fun `a prohibition applies to the elements that a collection rule creates`() {
        val spec = """
            act Order { note: text }
            act Line { order: one Order
                       qty: integer }
            never (Line where qty <= 0)
            shape EmptyLines = Order where exists (lines where qty <= 0)
            shape FullLines = Order where exists (lines where qty > 0)
        """
        assertNotContradictory(verdict(spec, "Order", "EmptyLines", off))
        assertContradictory(verdict(spec, "Order", "EmptyLines", between))
        assertContradictory(verdict(spec, "Order", "EmptyLines", all))
        assertNotContradictory(verdict(spec, "Order", "FullLines", all))
    }

    @Test
    fun `a requires prohibition is used like a never`() {
        val spec = """
            act Item { qty: integer }
            Item requires qty >= 0
            shape Negative = Item where qty < 0
        """
        assertNotContradictory(verdict(spec, "Item", "Negative", off))
        assertContradictory(verdict(spec, "Item", "Negative", between))
    }

    @Test
    fun `two prohibitions that together forbid every record leave the shape with no record`() {
        val spec = """
            act Item { qty: integer }
            never (Item where qty < 0)
            never (Item where qty >= 0)
            shape Big = Item where qty > 100
        """
        val specConditions = conditions(spec)
        assertIs<Verdict.Possible>(Tableau(specConditions, prohibitionUse = off).canHold("Item", velle.conditionsolver.conditions.Always))
        for (use in listOf(between, all)) {
            val contradictory = assertIs<Verdict.Contradictory>(Tableau(specConditions, prohibitionUse = use).canHold("Item", velle.conditionsolver.conditions.Always))
            assertEquals(listOf(1, 2), contradictory.prohibitions)
        }
        val map = RefinementMap.build(specConditions, "spec", Tableau(specConditions, prohibitionUse = all))
        assertEquals(listOf("Item"), map.emptyShapes.map { it.name })
        assertEquals(listOf("Big"), map.bases.single().empty.map { it.name })
        assertTrue(RefinementMap.build(specConditions, "spec", Tableau(specConditions, prohibitionUse = off)).emptyShapes.isEmpty())
    }

    @Test
    fun `a prohibition whose negation keeps creating records ends at the node limit`() {
        val spec = """
            act Person { parent: one Person? }
            never (Person where count(Person where parent == this) == 0)
            shape Anyone = Person where parent is none
        """
        val specConditions = conditions(spec)
        val tableau = Tableau(specConditions, nodeLimit = 10, prohibitionUse = all)
        val anyoneVerdict = tableau.canHold("Person", specConditions.expanded(specConditions.refinement("Anyone")!!.condition))
        assertIs<Verdict.CouldNotTell>(anyoneVerdict)
        assertTrue(tableau.stats.questionsThatHitTheNodeLimit >= 1)
        assertEquals(1, tableau.stats.couldNotTell)
        assertNotContradictory(verdict(spec, "Person", "Anyone", off, nodeLimit = 10))
    }

    // ── Which prohibitions the between-commits setting keeps ────────────────

    private val fills = """
        act Drug { schedule: integer }
        act Fill { quantity: integer
                   drug: one Drug
                   paid: decimal
                   due: decimal
                   twin: one Fill? }
        never (Fill where quantity < 0)
        never (Fill where twin is some)
        never (Fill where paid < drug.schedule)
        never (Fill where count(Fill where twin == this) > 1)
        never (Fill where due > 0 and exists (Fill where quantity > 0))
    """

    @Test
    fun `when no rule writes anything, every prohibition holds between commits`() {
        val tableau = Tableau(conditions(fills), prohibitionUse = between)
        assertEquals(5, tableau.usedProhibitions.size)
        assertTrue(tableau.skippedProhibitions.isEmpty())
        assertEquals(5, Tableau(conditions(fills), prohibitionUse = all).usedProhibitions.size)
        assertEquals(0, Tableau(conditions(fills), prohibitionUse = off).usedProhibitions.size)
    }

    @Test
    fun `a rule that assigns a field or creates a record leaves out the prohibitions that read them`() {
        val spec = fills + """
            shape Reschedule { drug: one Drug }
            rule Retime when Reschedule { drug.schedule = 5 }
            shape Spawn { drug: one Drug }
            rule Dispense when Spawn { Fill from { quantity: 1, drug: drug, paid: 0, due: 0 } }
        """
        val tableau = Tableau(conditions(spec), prohibitionUse = between)
        // Creating a Fill does not move a prohibition that reads only the fields of one Fill, but it moves a count and an exists over Fill.
        assertEquals(listOf("1: never (Fill where quantity < 0)", "2: never (Fill where twin is some)"), tableau.usedProhibitions)
        assertEquals(listOf(3, 4, 5), tableau.skippedProhibitions.map { it.index })
        assertNull(tableau.skippedProhibitions.firstOrNull { it.index == 1 })
        assertEquals(
            "the rule Retime assigns drug.schedule, and the prohibition reads the field Drug.schedule",
            tableau.skippedProhibitions.first { it.index == 3 }.reason,
        )
        val counted = tableau.skippedProhibitions.first { it.index == 4 }.reason
        assertEquals("the rule Dispense creates Fill records, which the prohibition reads as a collection of Fill records", counted)
        assertNotNull(tableau.skippedProhibitions.first { it.index == 5 }.reason)
        assertEquals(5, Tableau(conditions(spec), prohibitionUse = all).usedProhibitions.size)
    }

    @Test
    fun `a rule that deletes a record leaves out the prohibition that counts such records`() {
        val spec = """
            act Order { note: text }
            act Line { order: one Order
                       qty: integer }
            never (Order where count(lines) > 3)
            shape Drop { line: one Line }
            rule Remove when Drop { delete line }
        """
        val skipped = Tableau(conditions(spec), prohibitionUse = between).skippedProhibitions.single()
        assertEquals("the rule Remove deletes Line records, which the prohibition reads as a collection of Line records", skipped.reason)
    }

    @Test
    fun `a rule that assigns the field a collection follows moves the prohibition that reads the collection`() {
        val spec = """
            act Customer { name: text }
            act Order { customer: one Customer
                        status: text }
            never (Customer where count(orders) > 3)
            shape Transfer { order: one Order
                             to: one Customer }
            rule Hand when Transfer { order.customer = to }
        """
        val skipped = Tableau(conditions(spec), prohibitionUse = between).skippedProhibitions.single()
        assertTrue("the rule Hand assigns order.customer" in skipped.reason, skipped.reason)
    }

    @Test
    fun `an assignment over a collection path and an assignment inside for each both count`() {
        val spec = """
            act Customer { name: text }
            act Order { customer: one Customer
                        status: text
                        note: text }
            never (Order where status == "open" and note == "x")
            never (Order where note == "y")
            shape CloseAll { customer: one Customer }
            rule Close when CloseAll { customer.orders.status = "closed" }
            shape NoteAll { customer: one Customer }
            rule Annotate when NoteAll {
                for each o in customer.orders {
                    o.note = "done"
                }
            }
        """
        val skipped = Tableau(conditions(spec), prohibitionUse = between).skippedProhibitions
        assertEquals(listOf(1, 2), skipped.map { it.index })
        assertTrue("the rule Close assigns customer.orders.status" in skipped[0].reason, skipped[0].reason)
        assertTrue("the rule Annotate assigns o.note" in skipped[1].reason, skipped[1].reason)
    }

    @Test
    fun `a refinement that the prohibition tests is read through its definition`() {
        val spec = """
            act Order { status: text }
            act Shipment { order: one Order }
            shape Open = Order where status == "open"
            never (Shipment where order is Open)
            shape Reopen { order: one Order }
            rule Reopening when Reopen { order.status = "open" }
        """
        val skipped = Tableau(conditions(spec), prohibitionUse = between).skippedProhibitions.single()
        assertTrue("the rule Reopening assigns order.status" in skipped.reason, skipped.reason)
        assertTrue("Order.status" in skipped.reason, skipped.reason)
    }

    @Test
    fun `the clock does not move a prohibition`() {
        val spec = """
            act Invoice { dueOn: Date
                          dueAt: DateTime
                          note: text }
            never (Invoice where dueOn < today)
            never (Invoice where dueAt < now)
            shape Touch { invoice: one Invoice }
            rule Annotate when Touch { invoice.note = "seen" }
        """
        val tableau = Tableau(conditions(spec), prohibitionUse = between)
        assertEquals(2, tableau.usedProhibitions.size)
        assertTrue(tableau.skippedProhibitions.isEmpty())
    }

    @Test
    fun `the list of rule writes names assignments, creations, and deletions, with for each names resolved`() {
        val specConditions = conditions(
            """
            act Customer { name: text }
            act Order { customer: one Customer
                        status: text }
            act Note { order: one Order }
            shape Sweep { customer: one Customer }
            rule Tidy when Sweep {
                for each o in customer.orders {
                    o.status = "closed"
                    Note from { order: o }
                }
                then
                delete customer
            }
            """,
        )
        val writes = RuleWrites(specConditions.model)
        assertTrue(writes.unresolved.isEmpty(), writes.unresolved.toString())
        assertEquals(listOf("status"), writes.assigns.map { it.field })
        assertTrue("Order" in writes.assigns.single().shapes)
        assertEquals(listOf("Note"), writes.creates.map { it.shape })
        assertEquals(listOf("Customer"), writes.deletes.map { it.shape })
    }

    @Test
    fun `a write that cannot be resolved leaves out every prohibition between commits`() {
        val spec = """
            act Item { qty: integer }
            never (Item where qty < 0)
            shape Touch { item: one Item }
            rule Bad when Touch { nowhere.qty = 1 }
        """
        val skipped = Tableau(conditions(spec), prohibitionUse = between).skippedProhibitions.single()
        assertTrue("the rule Bad assigns nowhere.qty" in skipped.reason, skipped.reason)
    }
}
