package velle.prover.conditions

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import velle.Model
import velle.Parser

class ConditionsTest {
    private val base = """
        shape Invoice as act {
          total: decimal
          note: decimal?
        }
        shape Payment as act {
          invoice: one Invoice
          amount: decimal
        }
        shape Refund as act {
          payment: one Payment
          amount: decimal
        }
        shape Approval as act {
          refund: one Refund
        }
    """.trimIndent()

    private fun conditions(extra: String, spec: String = base) = Conditions(Model(Parser.parse("$spec\n$extra")))

    /** The resolved condition of `shape Probe = Invoice where <predicate>`. */
    private fun probe(predicate: String): Condition = conditions("shape Probe = Invoice where $predicate").refinement("Probe")!!.condition

    private fun payments(where: Condition? = null) = Collection(
        Related(RecordValue(Subject("Invoice")), Relationship("Payment", "invoice", "Invoice", Direction.BACKWARD, false)),
        "Payment",
        where,
    )

    @Test
    fun `three-level nesting from test velle resolves to nested AtLeast`() {
        val spec = File("src/test.velle").readText()
        val c = Conditions(Model(Parser.parse(spec))).refinement("InvoiceWithApprovedRefund")!!.condition
        val l1 = assertIs<AtLeast>(c)
        val r1 = assertIs<Related>(l1.collection.source)
        assertEquals(Relationship("Payment", "invoice", "Invoice", Direction.BACKWARD, false), r1.relationship)
        assertEquals("Payment", l1.collection.elementShape)
        val l2 = assertIs<AtLeast>(l1.collection.where)
        val r2 = assertIs<Related>(l2.collection.source)
        assertEquals(Relationship("Refund", "payment", "Payment", Direction.BACKWARD, false), r2.relationship)
        assertEquals(RecordValue(Element(0, "Payment")), r2.from)
        assertEquals("Refund", l2.collection.elementShape)
        val l3 = assertIs<AtLeast>(l2.collection.where)
        val r3 = assertIs<Related>(l3.collection.source)
        assertEquals(Relationship("Approval", "refund", "Refund", Direction.BACKWARD, false), r3.relationship)
        assertEquals(RecordValue(Element(0, "Refund")), r3.from)
        assertEquals("Approval", l3.collection.elementShape)
        assertEquals(null, l3.collection.where)
    }

    @Test
    fun `different spellings of one idea are equal`() {
        val spellings = listOf(
            "exists Payment for this",
            "exists (Payment where invoice == this)",
            "exists (payments)",
            "count(payments) > 0",
            "count(Payment for this) >= 1",
            "payments is not empty",
            "exists (Payment where this == invoice)",
        ).map { probe(it) }
        assertEquals(AtLeast(1, payments()), spellings[0])
        spellings.forEach { assertEquals(spellings[0], it) }
    }

    @Test
    fun `not exists equals a count of zero`() {
        val a = probe("not exists Payment for this")
        assertEquals(AtMost(0, payments()), a)
        assertEquals(a, probe("count(payments) == 0"))
        assertEquals(a, probe("payments is empty"))
    }

    @Test
    fun `comparisons and negation`() {
        val c = assertIs<And>(probe("total > 5 and total < 3"))
        assertEquals(2, c.parts.size)
        c.parts.forEach { assertIs<Compare>(it) }
        val required = assertIs<Compare>(probe("not (total > 5)"))
        assertEquals(CompareOp.LE, required.op)
        val optional = probe("not (note > 5)")
        // An absent note fails the comparison, so the negation holds when the note is absent or at most 5.
        val parts = assertIs<Or>(optional).parts
        assertIs<Present>(assertIs<Not>(parts.first()).inner)
        assertEquals(CompareOp.LE, assertIs<Compare>(parts.last()).op)
    }

    @Test
    fun `correlation keeps the extra filter`() {
        val c = assertIs<AtLeast>(probe("exists (Payment where invoice == this and amount > 5)"))
        val where = assertIs<Compare>(c.collection.where)
        assertEquals(CompareOp.GT, where.op)
        val field = assertIs<Field>(where.left)
        assertEquals(RecordValue(Element(0, "Payment")), field.of)
        assertIs<Related>(c.collection.source)
    }

    @Test
    fun `a refinement reference stays named`() {
        val cs = conditions("shape Big = Invoice where total > 100\nshape BigPaid = Big where count(payments) > 0")
        val c = assertIs<And>(cs.refinement("BigPaid")!!.condition)
        assertEquals(InRefinement(RecordValue(Subject("Invoice")), "Big"), c.parts[0])
        assertEquals(AtLeast(1, payments()), c.parts[1])
    }

    @Test
    fun `counts against literals`() {
        assertEquals(AtLeast(3, payments()), probe("count(payments) > 2"))
        assertEquals(AtMost(1, payments()), probe("count(payments) < 2"))
        assertEquals(And(listOf(AtLeast(2, payments()), AtMost(2, payments()))), probe("count(payments) == 2"))
        assertEquals(AtLeast(1, payments()), probe("count(payments) != 0"))
        assertEquals(AtMost(0, payments()), probe("0 >= count(payments)"))
        assertEquals(Never, probe("count(payments) < 0"))
    }

    @Test
    fun `membership lists and unresolved parts`() {
        // A membership test also requires the value to be present, because the runtime makes the test false for an absent value.
        val member = assertIs<And>(probe("total in [1, 2]"))
        assertIs<Present>(member.parts[0])
        assertIs<Or>(member.parts[1])
        assertIs<Or>(probe("total not in [1, 2]")) // absent, or different from every item
        // `latest(...)` was unresolved when this test was written. The resolver reads the selection now, so only a part that is still unread counts here.
        assertTrue(probe("latest(payments by amount).amount > 1").unresolvedReasons().isEmpty())
        assertTrue(probe("count(payments as p, payments as q where p == q) > 0").unresolvedReasons().isNotEmpty())
    }

    @Test
    fun `every example spec resolves without throwing`() {
        var specs = 0
        var skipped = 0
        var total = 0
        var unresolved = 0
        val reasons = mutableMapOf<String, Int>()
        File("../examples").walkTopDown().filter { it.extension == "velle" }.sorted().forEach { file ->
            val model = try {
                Model(Parser.parse(file.readText()))
            } catch (e: Throwable) {
                skipped++
                println("SKIPPED ${file.path}: ${e.message?.lineSequence()?.firstOrNull()}")
                return@forEach
            }
            specs++
            val conditions = Conditions(model)
            for (c in conditions.all) {
                total++
                val why = c.unresolvedReasons()
                unresolved += why.size
                why.forEach { reasons.merge(it, 1, Int::plus) }
            }
        }
        println("Examples: $specs specs resolved, $skipped skipped, $total conditions, $unresolved unresolved items")
        reasons.entries.sortedByDescending { it.value }.take(15).forEach { println("  ${it.value} x ${it.key}") }
        assertTrue(specs > 0)
    }

    @Test
    fun `a refinement as collection source resolves to its base shape`() {
        val spec = """
            shape Slot as act { name: text }
            shape Booking as act { slot: one Slot }
            shape Cancellation as act { booking: one Booking }
            shape Waitlist as act { slot: one Slot }
            shape StandingBooking = Booking where not exists (Cancellation where booking == this)
            shape Unserved = Waitlist where not exists (StandingBooking where slot == this.slot)
            shape Member as act { name: text }
            shape DelinquencyFlag as act { member: one Member
              closed: boolean }
            shape OpenDelinquencyFlag = DelinquencyFlag where not closed
            shape A = Member where count(OpenDelinquencyFlag where member == this) >= 3
            shape B = Member where count(DelinquencyFlag where member == this) >= 3
            shape C = Member where exists OpenDelinquencyFlag for this
        """.trimIndent()
        val cs = Conditions(Model(Parser.parse(spec)))
        val unserved = assertIs<AtMost>(cs.refinement("Unserved")!!.condition)
        val related = assertIs<Related>(unserved.collection.source)
        assertEquals("Booking", unserved.collection.elementShape)
        assertEquals("slot", related.relationship.field)
        assertEquals("Booking", related.relationship.declaredOn)
        assertEquals(Direction.BACKWARD, related.relationship.direction)
        val from = assertIs<Field>(related.from)
        assertEquals("slot", from.name)
        assertEquals(RecordValue(Subject("Waitlist")), from.of)
        assertEquals(InRefinement(RecordValue(Element(0, "Booking")), "StandingBooking"), unserved.collection.where)

        val a = assertIs<AtLeast>(cs.refinement("A")!!.condition)
        val b = assertIs<AtLeast>(cs.refinement("B")!!.condition)
        assertEquals(3, a.count)
        assertEquals(Relationship("DelinquencyFlag", "member", "Member", Direction.BACKWARD, false), (a.collection.source as Related).relationship)
        assertEquals(a.collection.source, b.collection.source)
        assertEquals(InRefinement(RecordValue(Element(0, "DelinquencyFlag")), "OpenDelinquencyFlag"), a.collection.where)
        assertEquals(null, b.collection.where)
        assertEquals(AtLeast(1, a.collection), cs.refinement("C")!!.condition)
    }

    @Test
    fun `definitions are available by name`() {
        val cs = conditions("shape Big = Invoice where total > 100")
        assertIs<And>(conditions("shape BigPaid = Big where count(payments) > 0\nshape Big = Invoice where total > 100").refinement("BigPaid")!!.condition)
        assertTrue(cs.refinement("Big") != null)
    }

    private val bookingSpec = """
        shape Slot as act { name: text }
        shape Booking as act { slot: one Slot }
        shape Cancellation as act { booking: one Booking }
        shape Waitlist as act { slot: one Slot
          lastSlot: one Slot }
        shape Holder as act { last: one Slot }
        shape StandingBooking = Booking where not exists (Cancellation where booking == this)
    """.trimIndent()

    @Test
    fun `refinement sources line up with the base shape spelling`() {
        fun w(p: String) = conditions("shape P = Waitlist where $p", bookingSpec).refinement("P")!!.condition
        val a = w("exists (StandingBooking where slot == this.slot)")
        val b = w("exists (Booking where slot == this.slot and StandingBooking)")
        val c = w("exists StandingBooking for this.slot")
        assertEquals(a, b)
        assertEquals(a, c)
        val coll = assertIs<AtLeast>(a).collection
        assertEquals("Booking", coll.elementShape)
        assertEquals("Booking", (coll.source as Related).relationship.declaredOn)
    }

    @Test
    fun `an uncorrelated refinement source uses AllOf of the base shape`() {
        val c = assertIs<AtLeast>(conditions("shape P = Waitlist where exists (StandingBooking)", bookingSpec).refinement("P")!!.condition)
        assertEquals(AllOf("Booking"), c.collection.source)
        assertEquals(InRefinement(RecordValue(Element(0, "Booking")), "StandingBooking"), c.collection.where)
    }

    @Test
    fun `a bare name on the other side is not an outer record`() {
        val spec = bookingSpec + "\nshape Q = Waitlist where exists (Booking where slot == lastSlot)"
        val c = assertIs<AtLeast>(Conditions(Model(Parser.parse(spec))).refinement("Q")!!.condition)
        assertIs<AllOf>(c.collection.source)
        assertIs<Compare>(c.collection.where)
    }

    @Test
    fun `required booleans have one canonical form`() {
        val spec = "shape Item as act { flag: boolean\n opt: boolean? }"
        fun f(p: String) = Conditions(Model(Parser.parse("$spec\nshape P = Item where $p"))).refinement("P")!!.condition
        val field = { (f("flag") as Compare).left }
        val yes = Compare(CompareOp.EQ, field(), Literal("boolean", "true"))
        val no = Compare(CompareOp.EQ, field(), Literal("boolean", "false"))
        assertEquals(yes, f("flag"))
        assertEquals(yes, f("flag == true"))
        assertEquals(yes, f("flag != false"))
        assertEquals(no, f("not flag"))
        assertEquals(no, f("flag == false"))
        assertEquals(no, f("flag != true"))
        assertIs<Not>(f("not opt"))
    }

    @Test
    fun `a filter that names a refinement reads the refinement's own properties on the element`() {
        val spec = """
            shape Member as act { name: text, flagged: boolean initially false }
            shape Loan as act { member: one Member, fee: integer }
            shape LateLoan = Loan where fee > 0 {
                penalty: integer = fee * 2
            }
            shape Probe = Member where exists (loans where LateLoan and penalty > 10)
        """.trimIndent()
        val condition = Conditions(Model(Parser.parse(spec))).refinement("Probe")!!.condition
        val printed = ConditionPrinter.print(condition)
        assertTrue("penalty" in printed && "UNRESOLVED" !in printed, printed)
    }

    @Test
    fun `is held on a text reads as false, as Velle's runtime reads a value that is not a record`() {
        val spec = """
            shape Seller as act { name: text }
            shape Listing as act { title: text, seller: one Seller }
            shape Probe = Listing where seller.name is held
        """.trimIndent()
        val condition = Conditions(Model(Parser.parse(spec)), readHeld = true).refinement("Probe")!!.condition
        assertEquals(Never, condition)
    }
}
