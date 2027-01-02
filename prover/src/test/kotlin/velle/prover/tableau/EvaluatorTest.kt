package velle.prover.tableau

import velle.prover.conditions.Condition
import velle.prover.conditions.Conditions
import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import velle.Model
import velle.Parser

/** The evaluator checks conditions against small examples that the tests write by hand, so no solver is involved. */
class EvaluatorTest {
    private val spec = """
        shape Invoice as act {
          customer: text
          note: text?
          bonus: decimal?
          limit: decimal
          total: decimal = sum(payments, amount)
          balance: decimal = limit - total
          due: Date
          sibling: one Invoice?
        }
        shape Payment as act {
          invoice: one Invoice
          amount: decimal
          approved: boolean
          units: integer
        }
        shape Refund as act {
          payment: one Payment
          amount: decimal
        }
        shape Big = Invoice where limit > 100
        shape Settled = Invoice where balance <= 0
        shape WithPayments = Invoice where count(payments) > 0
        shape Quiet = Invoice where not (sibling is Big)
        shape Pair = Invoice where sibling is Big
    """.trimIndent()

    private val conditions = Conditions(Model(Parser.parse(spec)))
    private val evaluator = Evaluator(conditions)

    private fun invoice(id: Int, vararg values: Pair<String, ExValue?>, sibling: Int? = null, extra: Map<String, Int?> = emptyMap()) =
        ExampleRecord(
            id, "Invoice", "an invoice",
            FieldValues(mapOf("customer" to ExText("c$id"), "limit" to num("100"), "due" to ExDate(BigDecimal(100))) + values),
            FieldValues((if (sibling != null) mapOf("sibling" to sibling) else mapOf("sibling" to null)) + extra),
        )

    private fun payment(id: Int, invoice: Int, amount: String, approved: Boolean = true) =
        ExampleRecord(id, "Payment", "a payment", FieldValues(mapOf("amount" to num(amount), "approved" to ExBool(approved), "units" to ExNumber(BigDecimal.ONE, true))), FieldValues(mapOf("invoice" to invoice)))

    private fun num(text: String) = ExNumber(BigDecimal(text), !text.contains('.'))

    /** The expanded condition of `shape Probe = Invoice where <predicate>`, or the named refinement of the spec. */
    private fun probe(predicate: String): Condition {
        val c = Conditions(Model(Parser.parse("$spec\nshape Probe = Invoice where $predicate")))
        return c.expanded(c.refinement("Probe")!!.condition)
    }

    private fun holds(example: Example, predicate: String, subject: Int = 0): Boolean? {
        val c = Conditions(Model(Parser.parse("$spec\nshape Probe = Invoice where $predicate")))
        val e = Evaluator(c)
        val answer = e.holds(example, subject, c.expanded(c.refinement("Probe")!!.condition))
        if (answer == null) println("null for $predicate: ${e.why}")
        return answer
    }

    private val one = Example(
        listOf(invoice(0), payment(1, 0, "10"), payment(2, 0, "5.5", approved = false)),
    )

    @Test
    fun `counts and sums come from the records of the example`() {
        assertEquals(true, holds(one, "count(payments) == 2"))
        assertEquals(false, holds(one, "count(payments) == 3"))
        assertEquals(true, holds(one, "sum(payments, amount) == 15.5"))
        assertEquals(true, holds(one, "count(payments where approved) == 1"))
        assertEquals(true, holds(one, "sum(payments where approved, amount) == 10"))
        assertEquals(true, holds(one, "total == 15.5 and balance == 84.5"))
    }

    @Test
    fun `an empty collection has the count zero and the sum zero`() {
        val none = Example(listOf(invoice(0)))
        assertEquals(true, holds(none, "count(payments) == 0 and sum(payments, amount) == 0"))
        assertEquals(false, holds(none, "count(payments) > 0"))
    }

    @Test
    fun `only the records that point at the subject belong to its collections`() {
        val two = Example(listOf(invoice(0), invoice(1), payment(2, 0, "1"), payment(3, 1, "2"), payment(4, 1, "3")))
        assertEquals(true, holds(two, "count(payments) == 1"))
        assertEquals(true, holds(two, "sum(payments, amount) == 5", subject = 1))
    }

    @Test
    fun `an ordered comparison with an absent value does not hold, and not-equal holds`() {
        val absent = Example(listOf(invoice(0, "bonus" to null)))
        assertEquals(false, holds(absent, "bonus > 5"))
        assertEquals(false, holds(absent, "bonus <= 5"))
        assertEquals(false, holds(absent, "bonus == 5"))
        assertEquals(true, holds(absent, "bonus != 5"))
        assertEquals(true, holds(absent, "bonus is none"))
        assertEquals(false, holds(absent, "bonus is some"))
        val present = Example(listOf(invoice(0, "bonus" to num("7"))))
        assertEquals(true, holds(present, "bonus > 5 and bonus != 5 and bonus is some"))
    }

    @Test
    fun `two absent values are equal`() {
        val absent = Example(listOf(invoice(0, "bonus" to null, "note" to null)))
        assertEquals(true, holds(absent, "bonus == none"))
    }

    @Test
    fun `a derived value is read from its definition`() {
        assertEquals(true, holds(one, "balance > 80"))
        assertEquals(false, holds(one, "balance > 90"))
    }

    @Test
    fun `a refinement is tested by evaluating its definition`() {
        assertEquals(true, holds(one, "this is WithPayments"))
        assertEquals(false, holds(one, "this is Big"))
        assertEquals(false, holds(one, "this is Settled"))
        val settled = Example(listOf(invoice(0), payment(1, 0, "100")))
        assertEquals(true, holds(settled, "this is Settled"))
        assertEquals(true, holds(settled, "not (this is Big)"))
    }

    @Test
    fun `a membership test on an absent record follows the chosen reading`() {
        val alone = Example(listOf(invoice(0)))
        val inBig = conditions.expanded(conditions.refinement("Pair")!!.condition)
        val notInBig = conditions.expanded(conditions.refinement("Quiet")!!.condition)
        assertEquals(false, evaluator.holds(alone, 0, inBig))
        assertEquals(true, evaluator.holds(alone, 0, notInBig))
        assertEquals(false, Evaluator(conditions, AbsentMembership.FAILS_EITHER_WAY).holds(alone, 0, notInBig))
    }

    @Test
    fun `a membership test follows a link to another record`() {
        val big = invoice(1, "limit" to num("500"))
        val linked = Example(listOf(invoice(0, sibling = 1), big))
        assertEquals(true, evaluator.holds(linked, 0, conditions.expanded(conditions.refinement("Pair")!!.condition)))
        assertEquals(false, evaluator.holds(linked, 0, conditions.expanded(conditions.refinement("Quiet")!!.condition)))
    }

    @Test
    fun `a collection of every record of a shape reads the whole example`() {
        val spec2 = "$spec\nshape Crowded = Invoice where count(Invoice) > 1"
        val c = Conditions(Model(Parser.parse(spec2)))
        val crowded = c.expanded(c.refinement("Crowded")!!.condition)
        val e = Evaluator(c)
        assertEquals(false, e.holds(Example(listOf(invoice(0))), 0, crowded))
        assertEquals(true, e.holds(Example(listOf(invoice(0), invoice(1))), 0, crowded))
    }

    @Test
    fun `a field that the example leaves unset gives null, and so does an unknown function`() {
        val bare = Example(listOf(ExampleRecord(0, "Invoice", "an invoice", FieldValues(mapOf("customer" to ExText("c"))))))
        assertNull(holds(bare, "limit > 1"))
        val c = Conditions(Model(Parser.parse("$spec\nshape Probe = Invoice where limit > 1")))
        val own = Evaluator(c)
        assertNull(own.holds(bare, 0, c.expanded(c.refinement("Probe")!!.condition)))
        assertTrue("limit" in own.why.orEmpty(), own.why)
        assertNull(holds(one, "sqrt(limit) > 1"))
    }

    @Test
    fun `a part that fails settles the answer even when another part cannot be decided`() {
        val bare = Example(listOf(ExampleRecord(0, "Invoice", "an invoice", FieldValues(mapOf("customer" to ExText("c"))))))
        assertEquals(false, holds(bare, "customer == \"x\" and limit > 1"))
        assertNull(holds(bare, "customer == \"c\" and limit > 1"))
    }

    @Test
    fun `now and today are read from the example, and dates take part in arithmetic`() {
        val clock = Example(listOf(invoice(0, "due" to ExDate(BigDecimal(100)))), now = ExDateTime(BigDecimal("100.5")), today = ExDate(BigDecimal(100)))
        assertEquals(true, holds(clock, "due == today and due + 30 days > today"))
        assertEquals(true, holds(clock, "due < today + 1 days"))
        assertNull(holds(Example(listOf(invoice(0))), "due < today"))
    }

    @Test
    fun `whole numbers divide as decimals, as the runtime divides`() {
        val c = Example(listOf(invoice(0, "limit" to num("7"))))
        assertEquals(true, holds(c, "limit / 2 == 3.5"))
        assertEquals(false, holds(c, "limit / 2 == 3"))
        val d = Example(listOf(invoice(0, "limit" to num("7.0"))))
        assertEquals(true, holds(d, "limit / 2 == 3.5"))
    }

    @Test
    fun `an unresolved part gives null`() {
        val c = Conditions(Model(Parser.parse("$spec\nshape Probe = Invoice where customer like \"\${customer}%\"")))
        val condition = c.expanded(c.refinement("Probe")!!.condition)
        assertNull(Evaluator(c).holds(one, 0, condition))
    }

    @Test
    fun `an unresolved part fails the closing step in every branch, and an unset field fails only this example`() {
        val c = Conditions(Model(Parser.parse("$spec\nshape Probe = Invoice where customer like \"\${customer}%\"")))
        val unresolvedPart = c.expanded(c.refinement("Probe")!!.condition)
        val evaluatorOfProbe = Evaluator(c)
        assertNull(evaluatorOfProbe.holds(one, 0, unresolvedPart))
        assertEquals(UndecidedCause.UNREADABLE_PART, evaluatorOfProbe.undecidedCause)
        val closer = Closer(c, ConstraintSet(c, ConstraintUse.ALL), AbsentMembership.NOT_IN_ANY, 2000)
        assertEquals(ClosingFailure.UNEVALUABLE_IN_EVERY_BRANCH, closer.check(one, listOf(unresolvedPart))?.kind)

        val bare = Example(listOf(ExampleRecord(0, "Invoice", "an invoice", FieldValues(mapOf("customer" to ExText("c"))))))
        val unsetField = probe("limit > 1")
        assertNull(evaluator.holds(bare, 0, unsetField))
        assertEquals(UndecidedCause.THE_EXAMPLE, evaluator.undecidedCause)
        assertEquals(ClosingFailure.UNEVALUABLE, closer.check(bare, listOf(unsetField))?.kind)
    }

    @Test
    fun `checking an example means the question and every constraint`() {
        val c = Conditions(Model(Parser.parse("$spec\nnever (Payment where amount <= 0)")))
        val closer = Closer(c, ConstraintSet(c, ConstraintUse.ALL), AbsentMembership.NOT_IN_ANY, 2000)
        val good = Example(listOf(invoice(0), payment(1, 0, "3")))
        val bad = Example(listOf(invoice(0), payment(1, 0, "0")))
        val question = listOf(velle.prover.conditions.Always)
        assertNull(closer.check(good, question))
        val failure = closer.check(bad, question)
        assertNotNull(failure)
        assertEquals(ClosingFailure.REJECTED, failure.kind)
        assertTrue("constraint 1" in failure.why, failure.why)
    }
}
