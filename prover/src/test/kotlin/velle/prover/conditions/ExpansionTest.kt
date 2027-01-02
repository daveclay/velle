package velle.prover.conditions

import velle.prover.loadModel
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import velle.Model
import velle.Parser

class ExpansionTest {
    private fun load(path: String) = Conditions(loadModel(File("../examples/$path")))
    private val billing by lazy { load("billing/billing.velle") }
    private val bookings by lazy { load("bookings/bookings.velle") }

    private fun expandedRefinement(cs: Conditions, name: String) = cs.expanded(cs.refinement(name)!!.condition)

    /** Every [Defined] and [DerivedValue] inside a condition, outermost first. */
    private fun nodes(c: Condition): List<Any> = buildList { walk(c, this) }
    private fun walk(c: Condition, out: MutableList<Any>) {
        when (c) {
            is And -> c.parts.forEach { walk(it, out) }
            is Or -> c.parts.forEach { walk(it, out) }
            is Not -> walk(c.inner, out)
            is Compare -> { walk(c.left, out); walk(c.right, out) }
            is Present -> walk(c.value, out)
            is InRefinement -> walk(c.record, out)
            is AtLeast -> walk(c.collection, out)
            is AtMost -> walk(c.collection, out)
            is Defined -> { out.add(c); walk(c.record, out); walk(c.definition, out) }
            is DerivedHolds -> { out.add(c); walk(c.definition, out) }
            else -> {}
        }
    }
    private fun walk(v: Value, out: MutableList<Any>) {
        when (v) {
            is Field -> walk(v.of, out)
            is Count -> walk(v.collection, out)
            is Sum -> walk(v.collection, out)
            is Arithmetic -> { walk(v.left, out); walk(v.right, out) }
            is Call -> v.args.forEach { walk(it, out) }
            is DerivedValue -> { out.add(v); walk(v.definition, out) }
            else -> {}
        }
    }
    private fun walk(c: Collection, out: MutableList<Any>) {
        (c.source as? Related)?.let { walk(it.from, out) }
        c.where?.let { walk(it, out) }
    }

    @Test
    fun `billing refused and applicable due changes share one Defined`() {
        val dueChange = Subject("ChangeDueDate")
        val invoice = billing.model.membersOf("ChangeDueDate").getValue("invoice")
        val field = Field(RecordValue(dueChange), "ChangeDueDate", "invoice", invoice.type, false)
        val issuances = Collection(
            Related(field, Relationship("Issuance", "invoice", "Invoice", Direction.BACKWARD, false)),
            "Issuance",
            null,
        )
        val expected = Defined(field, "IssuedInvoice", AtLeast(1, issuances))
        assertEquals(expected, expandedRefinement(billing, "RefusedDueChange"))
        val applicable = assertIs<Not>(expandedRefinement(billing, "ApplicableDueChange"))
        assertEquals(expected, applicable.inner)
        assertEquals(Not(expected), applicable)
    }

    @Test
    fun `bookings re-anchors a definition on a collection element`() {
        val unserved = expandedRefinement(bookings, "Unserved")
        val defined = nodes(unserved).filterIsInstance<Defined>().single { it.name == "StandingBooking" }
        val cancellations = Collection(
            Related(
                RecordValue(Element(0, "Booking")),
                Relationship("Cancellation", "booking", "Booking", Direction.BACKWARD, false),
            ),
            "Cancellation",
            null,
        )
        assertEquals(
            Defined(RecordValue(Element(0, "Booking")), "StandingBooking", AtMost(0, cancellations)),
            defined,
        )
        // The Defined sits inside the where of the collection of bookings.
        val outer = assertIs<AtMost>(unserved)
        assertEquals("Booking", outer.collection.elementShape)
        assertTrue(nodes(outer.collection.where!!).contains(defined))
    }

    @Test
    fun `a chain of refinements expands through every link`() {
        val c = expandedRefinement(billing, "ActionableOverdue")
        val names = nodes(c).filterIsInstance<Defined>().map { it.name }
        assertEquals(listOf("OverdueInvoice", "ArchivedInvoice"), names)
        val and = assertIs<And>(c)
        assertIs<Defined>(and.parts[0])
        assertEquals(Not::class, and.parts[1]::class)
        assertEquals("ArchivedInvoice", assertIs<Defined>((and.parts[1] as Not).inner).name)
        // The rule that names ActionableOverdue reaches the whole chain.
        val rule = billing.rules.single { it.name == "RemindOverdue" }
        val ruleNames = nodes(billing.expanded(rule.condition)).filterIsInstance<Defined>().map { it.name }
        assertEquals(listOf("ActionableOverdue", "OverdueInvoice", "ArchivedInvoice"), ruleNames)
    }

    @Test
    fun `balance expands to equal derived values in two refinements`() {
        fun balances(name: String) = nodes(expandedRefinement(billing, name)).filterIsInstance<DerivedValue>()
            .filter { it.field.name == "balance" }
        val paid = balances("PaidInvoice").single()
        val overdue = balances("OverdueInvoice").single()
        // The two hosts place the balance at different positions, yet the relative indices agree.
        assertEquals(paid, overdue)
        // The definition reads total, which is itself a derived property.
        assertTrue(nodes(Compare(CompareOp.EQ, paid, paid)).filterIsInstance<DerivedValue>().any { it.field.name == "total" })
    }

    private val sameSetSpec = """
        shape Customer as act { name: text }
        shape Invoice as act { customer: one Customer }
        shape Payment as act { invoice: one Invoice
          amount: decimal }
        shape A = Invoice where count(payments where amount > 5) > 0
        shape B = Customer where exists (invoices where count(payments where amount > 5) > 0)
    """.trimIndent()

    @Test
    fun `the same set of records is equal in different hosts`() {
        val cs = conditions(sameSetSpec)
        val a = cs.refinement("A")!!.condition
        val b = assertIs<AtLeast>(cs.refinement("B")!!.condition)
        val inner = assertIs<AtLeast>(b.collection.where)
        assertEquals(1, inner.count)
        // Only the `from` differs: it reads the invoice element of the outer collection instead of `this`.
        val from = assertIs<Related>(inner.collection.source).from
        assertEquals(RecordValue(Element(0, "Invoice")), from)
        val a1 = assertIs<AtLeast>(a)
        assertEquals(RecordValue(Subject("Invoice")), assertIs<Related>(a1.collection.source).from)
        assertEquals(a1.collection.where, inner.collection.where)
        val host = RecordValue(Element(0, "Invoice"))
        assertEquals(inner, Expansion.Substituter(host).condition(a))
    }

    @Test
    fun `substitution shifts the record under the collections of a definition`() {
        val cs = conditions(
            """
            shape Slot as act { name: text }
            shape Booking as act { slot: one Slot
              createdOn: timestamp on create }
            shape Cancellation as act { booking: one Booking
              requestedOn: timestamp on create }
            shape Recent = Booking where not exists (Cancellation where booking == this and requestedOn > this.createdOn)
            shape X = Slot where exists (bookings where Recent)
            """.trimIndent(),
        )
        val x = assertIs<AtLeast>(expandedRefinement(cs, "X"))
        val defined = nodes(x).filterIsInstance<Defined>().single { it.name == "Recent" }
        assertEquals(RecordValue(Element(0, "Booking")), defined.record)
        val cancellations = assertIs<AtMost>(defined.definition).collection
        // The correlated `from` is read outside the cancellations collection, so the index is not shifted.
        assertEquals(RecordValue(Element(0, "Booking")), assertIs<Related>(cancellations.source).from)
        // The `this.createdOn` is read inside the cancellations collection, so the index is shifted by one.
        val compare = assertIs<Compare>(cancellations.where)
        val created = assertIs<Field>(compare.right)
        assertEquals("createdOn", created.name)
        assertEquals(RecordValue(Element(1, "Booking")), created.of)
        // The cancellation's own field still reads the innermost element.
        assertEquals(RecordValue(Element(0, "Cancellation")), assertIs<Field>(compare.left).of)
    }

    @Test
    fun `a captured derived property stays a field`() {
        val cs = conditions(
            """
            shape Invoice as act { total: decimal }
            shape Archived = Invoice where total > 0 {
              captured sealedTotal: decimal = total
            }
            shape Big = Archived where sealedTotal > 5
            """.trimIndent(),
        )
        val fields = nodes(cs.expanded(cs.refinement("Big")!!.condition))
        assertTrue(fields.none { it is DerivedValue })
        assertTrue(fields.any { it is Defined })
    }

    @Test
    fun `a boolean derived property becomes DerivedHolds`() {
        val cs = conditions(
            """
            shape Invoice as act { total: decimal
              large: boolean = total > 100 }
            shape Flagged = Invoice where large
            shape Plain = Invoice where not large
            """.trimIndent(),
        )
        val holds = assertIs<DerivedHolds>(expandedRefinement(cs, "Flagged"))
        assertIs<Compare>(holds.definition)
        assertEquals(Not(holds), expandedRefinement(cs, "Plain"))
    }

    private fun conditions(spec: String) = Conditions(Model(Parser.parse(spec)))

    private val invoiceSpec = """
        shape Invoice as act { total: decimal
          large: boolean = total > 100
          doubled: decimal = total * 2 }
        shape Flagged = Invoice where large
        shape Twice = Invoice where doubled > 50
        """.trimIndent()

    @Test
    fun `expanding a condition that is already expanded keeps a derived boolean property`() {
        val cs = conditions(invoiceSpec)
        val once = expandedRefinement(cs, "Flagged")
        assertEquals(once, cs.expanded(once))
    }

    @Test
    fun `expanding a condition that is already expanded keeps a derived value`() {
        val cs = conditions(invoiceSpec)
        val once = expandedRefinement(cs, "Twice")
        assertTrue(nodes(once).filterIsInstance<DerivedValue>().isNotEmpty())
        assertEquals(once, cs.expanded(once))
    }

    /** A rewriter that replaces every derived field read by a literal, as a rewriter that grounds a field read would. */
    private class ReplacesDerived : Rewriter() {
        override fun value(value: Value): Value = if (value is Field && value.derived) Literal("integer", "7") else super.value(value)
    }

    @Test
    fun `a rewriter that replaces the field of a derived property rebuilds the property as the replacement`() {
        val cs = conditions(invoiceSpec)
        val value = cs.expanded(cs.refinement("Twice")!!.condition)
        val rebuilt = ReplacesDerived().condition(value)
        assertTrue(nodes(rebuilt).none { it is DerivedValue })
        val holds = ReplacesDerived().condition(expandedRefinement(cs, "Flagged"))
        assertEquals(Compare(CompareOp.EQ, Literal("integer", "7"), Literal("boolean", "true")), holds)
    }

    @Test
    fun `a refinement that refers to itself ends and stays unexpanded inside`() {
        val cs = conditions(
            """
            shape Invoice as act { total: decimal }
            shape Payment as act { invoice: one Invoice }
            shape Loop = Invoice where total > 0 and not exists (Payment where invoice == this and invoice is Loop)
            """.trimIndent(),
        )
        val c = expandedRefinement(cs, "Loop")
        // The first use of Loop expands once. The use of Loop inside that definition stays a name.
        val defined = nodes(c).filterIsInstance<Defined>().single { it.name == "Loop" }
        assertTrue(nodes(defined.definition).filterIsInstance<Defined>().isEmpty())
        assertTrue(defined.definition.toString().contains("InRefinement(record=Field"))
    }

    @Test
    fun `a cycle through a derived property ends`() {
        val cs = conditions(
            """
            shape Invoice as act { total: decimal
              flagged: boolean = this is Looped }
            shape Looped = Invoice where flagged
            """.trimIndent(),
        )
        val c = expandedRefinement(cs, "Looped")
        val found = nodes(c)
        assertTrue(found.any { it is DerivedHolds })
        assertTrue(found.filterIsInstance<Defined>().size <= 1)
    }

    @Test
    fun `the depth limit leaves deeper names unexpanded`() {
        val cs = billing
        val shallow = Expansion(cs, maxDepth = 1).expand(cs.rules.single { it.name == "RemindOverdue" }.condition)
        val names = nodes(shallow).filterIsInstance<Defined>().map { it.name }
        assertEquals(listOf("ActionableOverdue"), names)
        assertTrue(shallow.toString().contains("InRefinement(record=RecordValue(record=Subject(shape=Invoice)), name=OverdueInvoice)"))
        assertEquals(emptyList(), nodes(Expansion(cs, maxDepth = 0).expand(cs.rules.single { it.name == "RemindOverdue" }.condition)))
    }

    @Test
    fun `every example spec expands every condition`() {
        var specs = 0
        var expanded = 0
        File("../examples").walkTopDown().filter { it.extension == "velle" }.sorted().forEach { file ->
            val cs = try { Conditions(loadModel(file)) } catch (e: Throwable) { return@forEach }
            specs++
            for (c in cs.all) {
                cs.expanded(c)
                expanded++
            }
        }
        println("expanded $expanded conditions in $specs specs")
        assertTrue(specs > 5)
    }
}
