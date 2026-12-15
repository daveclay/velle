package velle.conditionsolver.conditions

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import velle.Model
import velle.Parser

class ConditionsTest {
    private val base = """
        act Invoice {
          total: decimal
          note: decimal?
        }
        act Payment {
          invoice: one Invoice
          amount: decimal
        }
        act Refund {
          payment: one Payment
          amount: decimal
        }
        act Approval {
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
        val spec = File("src/test/resources/conditionsolver/test.velle").readText()
        val condition = Conditions(Model(Parser.parse(spec))).refinement("InvoiceWithApprovedRefund")!!.condition
        val l1 = assertIs<AtLeast>(condition)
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
        val noPayment = probe("not exists Payment for this")
        assertEquals(AtMost(0, payments()), noPayment)
        assertEquals(noPayment, probe("count(payments) == 0"))
        assertEquals(noPayment, probe("payments is empty"))
    }

    @Test
    fun `comparisons and negation`() {
        val conjunction = assertIs<And>(probe("total > 5 and total < 3"))
        assertEquals(2, conjunction.parts.size)
        conjunction.parts.forEach { assertIs<Compare>(it) }
        val required = assertIs<Compare>(probe("not (total > 5)"))
        assertEquals(CompareOp.LE, required.op)
        val optional = probe("not (note > 5)")
        assertIs<Compare>(assertIs<Not>(optional).inner)
    }

    @Test
    fun `correlation keeps the extra filter`() {
        val atLeast = assertIs<AtLeast>(probe("exists (Payment where invoice == this and amount > 5)"))
        val where = assertIs<Compare>(atLeast.collection.where)
        assertEquals(CompareOp.GT, where.op)
        val field = assertIs<Field>(where.left)
        assertEquals(RecordValue(Element(0, "Payment")), field.of)
        assertIs<Related>(atLeast.collection.source)
    }

    @Test
    fun `a refinement reference stays named`() {
        val cs = conditions("shape Big = Invoice where total > 100\nshape BigPaid = Big where count(payments) > 0")
        val bigPaid = assertIs<And>(cs.refinement("BigPaid")!!.condition)
        assertEquals(InRefinement(RecordValue(Subject("Invoice")), "Big"), bigPaid.parts[0])
        assertEquals(AtLeast(1, payments()), bigPaid.parts[1])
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
        assertIs<Or>(probe("total in [1, 2]"))
        assertIs<And>(probe("total not in [1, 2]"))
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
            } catch (exception: Throwable) {
                skipped++
                println("SKIPPED ${file.path}: ${exception.message?.lineSequence()?.firstOrNull()}")
                return@forEach
            }
            specs++
            val conditions = Conditions(model)
            for (condition in conditions.all) {
                total++
                val why = condition.unresolvedReasons()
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
            act Slot { name: text }
            act Booking { slot: one Slot }
            act Cancellation { booking: one Booking }
            act Waitlist { slot: one Slot }
            shape StandingBooking = Booking where not exists (Cancellation where booking == this)
            shape Unserved = Waitlist where not exists (StandingBooking where slot == this.slot)
            act Member { name: text }
            act DelinquencyFlag { member: one Member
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

        val conditionOfA = assertIs<AtLeast>(cs.refinement("A")!!.condition)
        val conditionOfB = assertIs<AtLeast>(cs.refinement("B")!!.condition)
        assertEquals(3, conditionOfA.count)
        assertEquals(Relationship("DelinquencyFlag", "member", "Member", Direction.BACKWARD, false), (conditionOfA.collection.source as Related).relationship)
        assertEquals(conditionOfA.collection.source, conditionOfB.collection.source)
        assertEquals(InRefinement(RecordValue(Element(0, "DelinquencyFlag")), "OpenDelinquencyFlag"), conditionOfA.collection.where)
        assertEquals(null, conditionOfB.collection.where)
        assertEquals(AtLeast(1, conditionOfA.collection), cs.refinement("C")!!.condition)
    }

    @Test
    fun `definitions are available by name`() {
        val cs = conditions("shape Big = Invoice where total > 100")
        assertIs<And>(conditions("shape BigPaid = Big where count(payments) > 0\nshape Big = Invoice where total > 100").refinement("BigPaid")!!.condition)
        assertTrue(cs.refinement("Big") != null)
    }

    private val bookingSpec = """
        act Slot { name: text }
        act Booking { slot: one Slot }
        act Cancellation { booking: one Booking }
        act Waitlist { slot: one Slot
          lastSlot: one Slot }
        act Holder { last: one Slot }
        shape StandingBooking = Booking where not exists (Cancellation where booking == this)
    """.trimIndent()

    @Test
    fun `refinement sources line up with the base shape spelling`() {
        fun waitlistCondition(predicate: String) = conditions("shape P = Waitlist where $predicate", bookingSpec).refinement("P")!!.condition
        val refinementSpelling = waitlistCondition("exists (StandingBooking where slot == this.slot)")
        val baseShapeSpelling = waitlistCondition("exists (Booking where slot == this.slot and StandingBooking)")
        val forSpelling = waitlistCondition("exists StandingBooking for this.slot")
        assertEquals(refinementSpelling, baseShapeSpelling)
        assertEquals(refinementSpelling, forSpelling)
        val collection = assertIs<AtLeast>(refinementSpelling).collection
        assertEquals("Booking", collection.elementShape)
        assertEquals("Booking", (collection.source as Related).relationship.declaredOn)
    }

    @Test
    fun `an uncorrelated refinement source uses AllOf of the base shape`() {
        val atLeast = assertIs<AtLeast>(conditions("shape P = Waitlist where exists (StandingBooking)", bookingSpec).refinement("P")!!.condition)
        assertEquals(AllOf("Booking"), atLeast.collection.source)
        assertEquals(InRefinement(RecordValue(Element(0, "Booking")), "StandingBooking"), atLeast.collection.where)
    }

    @Test
    fun `a bare name on the other side is not an outer record`() {
        val spec = bookingSpec + "\nshape Q = Waitlist where exists (Booking where slot == lastSlot)"
        val atLeast = assertIs<AtLeast>(Conditions(Model(Parser.parse(spec))).refinement("Q")!!.condition)
        assertIs<AllOf>(atLeast.collection.source)
        assertIs<Compare>(atLeast.collection.where)
    }

    @Test
    fun `required booleans have one canonical form`() {
        val spec = "act Item { flag: boolean\n opt: boolean? }"
        fun itemCondition(predicate: String) = Conditions(Model(Parser.parse("$spec\nshape P = Item where $predicate"))).refinement("P")!!.condition
        val field = { (itemCondition("flag") as Compare).left }
        val yes = Compare(CompareOp.EQ, field(), Literal("boolean", "true"))
        val no = Compare(CompareOp.EQ, field(), Literal("boolean", "false"))
        assertEquals(yes, itemCondition("flag"))
        assertEquals(yes, itemCondition("flag == true"))
        assertEquals(yes, itemCondition("flag != false"))
        assertEquals(no, itemCondition("not flag"))
        assertEquals(no, itemCondition("flag == false"))
        assertEquals(no, itemCondition("flag != true"))
        assertIs<Not>(itemCondition("not opt"))
    }
}
