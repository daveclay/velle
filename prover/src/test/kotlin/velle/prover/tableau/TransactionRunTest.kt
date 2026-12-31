package velle.prover.tableau

import velle.prover.conditions.Conditions
import velle.prover.loadModel
import java.io.File
import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import velle.Model
import velle.Parser

/**
 * The transaction run follows a whole transaction on a hand-built example. The first cases are the two cases of Reference section 21, written
 * as specs in the `examples` folder. The other cases use small specs written here.
 */
class TransactionRunTest {
    private fun n(v: Int) = ExNumber(BigDecimal(v), false)
    private fun whole(v: Int) = ExNumber(BigDecimal(v), true)
    private val clock = ExDateTime(BigDecimal("100.5")) to ExDate(BigDecimal(100))

    private fun example(vararg records: ExampleRecord) = Example(records.toList(), now = clock.first, today = clock.second)

    private fun file(name: String) = Conditions(loadModel(File("examples/$name.velle")))
    private fun inline(spec: String) = Conditions(Model(Parser.parse(spec.trimIndent())))

    private fun settled(r: TransactionResult) = assertIs<TransactionResult.Settled>(r, r.report())
    private fun firings(r: TransactionResult) = r.firings.map { "${it.rule}#${it.record}@${it.depth}" }

    // ── Reference section 21: the invoice that ApplyPayment leaves paid and Settle settles ──

    private val invoice = ExampleRecord(0, "Invoice", "the invoice", FieldValues(mapOf("total" to n(100), "paid" to n(0), "settled" to ExBool(false))))

    private fun payment(amount: Int) = TransactionStart.Arrival(
        listOf(ExampleRecord(1, "Payment", "the payment", FieldValues(mapOf("amount" to n(amount))), FieldValues(mapOf("invoice" to 0)))),
    )

    @Test
    fun `a payment in full is settled by the rule that fires at the same commit`() {
        val result = settled(TransactionRun(file("invoice-settle")).run(example(invoice), payment(100)))
        assertEquals(listOf("ApplyPayment#1@1", "Settle#0@2"), firings(result))
        val after = result.state.record(0)!!
        assertEquals(n(100), after.values["paid"])
        assertEquals(ExBool(true), after.values["settled"])
        assertTrue(result.broken.isEmpty(), result.report())
        // The payment is a kept act, so the payment stays in the state.
        assertEquals("Payment", result.state.record(1)!!.shape)
    }

    @Test
    fun `a part payment fires no second rule and leaves nothing broken`() {
        val result = settled(TransactionRun(file("invoice-settle")).run(example(invoice), payment(40)))
        assertEquals(listOf("ApplyPayment#1@1"), firings(result))
        assertTrue(result.broken.isEmpty())
    }

    @Test
    fun `with the refinement narrowed, a payment that pays exactly ends in a forbidden state`() {
        val result = settled(TransactionRun(file("invoice-settle-narrowed")).run(example(invoice), payment(100)))
        assertEquals(listOf("ApplyPayment#1@1"), firings(result))
        assertEquals(ExBool(false), result.state.record(0)!!.values["settled"])
        val broken = result.broken.single()
        assertTrue("never (Invoice" in broken.label || broken.label.startsWith("1:"), broken.label)
        assertEquals(listOf(0), broken.records)
    }

    @Test
    fun `with the refinement narrowed, a payment beyond the total is still settled`() {
        val result = settled(TransactionRun(file("invoice-settle-narrowed")).run(example(invoice), payment(130)))
        assertEquals(listOf("ApplyPayment#1@1", "Settle#0@2"), firings(result))
        assertTrue(result.broken.isEmpty(), result.report())
    }

    // ── Reference section 21: the deposit that restores service ──

    private fun account(balance: Int) = ExampleRecord(0, "Account", "the account", FieldValues(mapOf("balance" to n(balance), "suspended" to ExBool(true))))

    private fun deposit(amount: Int) = TransactionStart.Arrival(
        listOf(ExampleRecord(1, "Deposit", "the deposit", FieldValues(mapOf("amount" to n(amount))), FieldValues(mapOf("account" to 0)))),
    )

    @Test
    fun `a deposit that lifts a suspended account to non-negative restores service inside the transaction`() {
        val result = settled(TransactionRun(file("deposit-restores-service")).run(example(account(-20)), deposit(50)))
        assertEquals(listOf("ApplyDeposit#1@1", "RestoreService#0@2"), firings(result))
        val after = result.state.record(0)!!
        assertEquals(n(30), after.values["balance"])
        assertEquals(ExBool(false), after.values["suspended"])
        assertTrue(result.broken.isEmpty())
    }

    @Test
    fun `a deposit that leaves the balance below zero restores nothing and breaks nothing`() {
        val result = settled(TransactionRun(file("deposit-restores-service")).run(example(account(-20)), deposit(5)))
        assertEquals(listOf("ApplyDeposit#1@1"), firings(result))
        assertEquals(ExBool(true), result.state.record(0)!!.values["suspended"])
        assertTrue(result.broken.isEmpty())
    }

    // ── Siblings, depth first ──

    private val counters = inline(
        """
        shape Counter { a: integer
                        b: integer
                        marked: boolean }
        act Bump { counter: one Counter }
        shape Positive = Counter where a > 0
        rule IncA when Bump { counter.a = counter.a + 1 }
        rule IncB when Bump { counter.b = counter.b + 1 }
        rule Mark when Positive { marked = true }
        never (Counter where b > 5)
        """,
    )

    private val counter = ExampleRecord(0, "Counter", "a counter", FieldValues(mapOf("a" to whole(0), "b" to whole(5), "marked" to ExBool(false))))
    private val bump = TransactionStart.Arrival(listOf(ExampleRecord(1, "Bump", "the bump", FieldValues(), FieldValues(mapOf("counter" to 0)))))

    @Test
    fun `two rules set off by one commit both fire, and the consequences of the first run before the second`() {
        val result = settled(TransactionRun(counters).run(example(counter), bump))
        assertEquals(listOf("IncA#1@1", "Mark#0@2", "IncB#1@1"), firings(result))
        val after = result.state.record(0)!!
        assertEquals(whole(1), after.values["a"])
        assertEquals(whole(6), after.values["b"])
        assertEquals(ExBool(true), after.values["marked"])
        assertEquals(listOf(0), result.broken.single().records)
    }

    // ── A scheduled firing ──

    private val tickets = inline(
        """
        shape Ticket { closed: boolean
                       archived: boolean }
        shape OpenTicket = Ticket where not closed
        shape ClosedTicket = Ticket where closed
        rule AutoClose when OpenTicket on Nightly { closed = true }
        rule Archive when ClosedTicket { archived = true }
        rule Later when ClosedTicket after commit { archived = true }
        """,
    )

    private fun ticket(id: Int, closed: Boolean) = ExampleRecord(id, "Ticket", "a ticket", FieldValues(mapOf("closed" to ExBool(closed), "archived" to ExBool(false))))

    @Test
    fun `a scheduled firing runs the rule, and the rules that the commit sets off run in the same transaction`() {
        val result = settled(TransactionRun(tickets).run(example(ticket(0, false)), TransactionStart.Scheduled("AutoClose", 0)))
        assertEquals(listOf("AutoClose#0@1", "Archive#0@2"), firings(result))
        assertEquals(ExBool(true), result.state.record(0)!!.values["archived"])
        // The firing behind `after commit` is a transaction of its own, so the run lists the firing and does not follow the firing.
        assertEquals(listOf("Later"), result.queued.map { it.rule })
    }

    @Test
    fun `a scheduled firing for a record that does not meet the condition on the books cannot run`() {
        val result = TransactionRun(tickets).run(example(ticket(0, true)), TransactionStart.Scheduled("AutoClose", 0))
        val stopped = assertIs<TransactionResult.CannotRun>(result)
        assertTrue("does not fire for record #0" in stopped.why, stopped.why)
        assertTrue(stopped.firings.isEmpty())
    }

    // ── A rule that names a schedule where a record leaves a state ──

    private val dueOrders = inline(
        """
        shape Order { dueOn: Date  expired: boolean }
        shape Active = Order where dueOn >= today
        rule Expire when leaving Active on Daily { expired = true }
        """,
    )

    private fun order(dueOn: Int) = ExampleRecord(0, "Order", "an order", FieldValues(mapOf("dueOn" to ExDate(BigDecimal(dueOn)), "expired" to ExBool(false))))

    private val tickBefore = TickMoment(ExDateTime(BigDecimal("98.5")), ExDate(BigDecimal(98)))

    @Test
    fun `a tick fires a rule in the exit form for a record that was a member at the schedule's previous tick and is not now`() {
        // the runtime picks the leavers of a tick by the clock of the schedule's previous tick (TickRunner.subjectsOf): the order was due on day 99,
        // so at the previous tick on day 98 the order was active, and on day 100 the order is not
        val plan = TransactionRun(dueOrders).scheduledFirings(example(order(99)), "Daily", tickBefore)
        assertEquals(emptyList(), plan.unsupported)
        assertEquals(listOf(ScheduledFiring("Expire", 0, leaving = true)), plan.firings)
        val result = settled(TransactionRun(dueOrders).run(example(order(99)), TransactionStart.ScheduledLeaving("Expire", 0, tickBefore)))
        assertEquals(listOf("Expire#0@1"), firings(result))
        assertEquals(ExBool(true), result.state.record(0)!!.values["expired"])
    }

    @Test
    fun `a tick fires no rule in the exit form for a record that was already outside the state at the previous tick`() {
        val plan = TransactionRun(dueOrders).scheduledFirings(example(order(90)), "Daily", tickBefore)
        assertEquals(emptyList(), plan.unsupported)
        assertEquals(emptyList(), plan.firings)
    }

    // ── A rule that writes a field holding many records ──

    private val allergies = inline(
        """
        shape Ingredient { name: text }
        shape Patient { allergies: many Ingredient }
        transient act SetAllergies { patient: one Patient  allergies: many Ingredient }
        rule ApplyAllergies when SetAllergies { this.patient.allergies = this.allergies }
        transient act AddAllergy { patient: one Patient  ingredient: one Ingredient }
        rule ApplyAllergy when AddAllergy { this.patient.allergies = this.patient.allergies + this.ingredient }
        transient act DropAllergy { patient: one Patient  ingredient: one Ingredient }
        rule ApplyDrop when DropAllergy { this.patient.allergies = this.patient.allergies - this.ingredient }
        """,
    )

    private fun ingredient(id: Int) = ExampleRecord(id, "Ingredient", "an ingredient", FieldValues(mapOf("name" to ExText("i$id"))))

    private fun patient(vararg held: Int) = ExampleRecord(0, "Patient", "a patient", FieldValues(), FieldValues(), FieldValues(mapOf("allergies" to held.toList())))

    @Test
    fun `a rule that sets a field of many records from the request gives the field the request's records`() {
        val request = ExampleRecord(9, "SetAllergies", "the act", FieldValues(), FieldValues(mapOf("patient" to 0)), FieldValues(mapOf("allergies" to listOf(1, 2))))
        val result = settled(TransactionRun(allergies).run(example(patient(), ingredient(1), ingredient(2)), TransactionStart.Arrival(listOf(request))))
        assertEquals(listOf(1, 2), result.state.record(0)!!.many["allergies"])
    }

    @Test
    fun `a rule that adds a record to a field of many records, or takes one away, changes the field by that record`() {
        val added = ExampleRecord(9, "AddAllergy", "the act", FieldValues(), FieldValues(mapOf("patient" to 0, "ingredient" to 2)))
        val afterAdding = settled(TransactionRun(allergies).run(example(patient(1), ingredient(1), ingredient(2)), TransactionStart.Arrival(listOf(added))))
        assertEquals(listOf(1, 2), afterAdding.state.record(0)!!.many["allergies"])
        val dropped = ExampleRecord(9, "DropAllergy", "the act", FieldValues(), FieldValues(mapOf("patient" to 0, "ingredient" to 1)))
        val afterDropping = settled(TransactionRun(allergies).run(example(patient(1, 2), ingredient(1), ingredient(2)), TransactionStart.Arrival(listOf(dropped))))
        assertEquals(listOf(2), afterDropping.state.record(0)!!.many["allergies"])
    }

    // ── A cascade that the depth bound cuts short ──

    private val switches = inline(
        """
        shape Switch { lit: boolean }
        shape IsOn = Switch where lit
        shape IsOff = Switch where not lit
        rule TurnOff when IsOn { lit = false }
        rule TurnOn when IsOff { lit = true }
        """,
    )

    private val switchArrival = TransactionStart.Arrival(listOf(ExampleRecord(0, "Switch", "a switch", FieldValues(mapOf("lit" to ExBool(true))))))

    @Test
    fun `a cascade that never ends is cut short at the depth bound`() {
        val result = TransactionRun(switches, depthBound = 4).run(example(), switchArrival)
        val cut = assertIs<TransactionResult.CutShort>(result, result.report())
        assertEquals(listOf("TurnOff#0@1", "TurnOn#0@2", "TurnOff#0@3", "TurnOn#0@4"), firings(cut))
        assertTrue("bound is 4" in cut.why, cut.why)
    }

    @Test
    fun `a smaller depth bound cuts the cascade earlier`() {
        val cut = assertIs<TransactionResult.CutShort>(TransactionRun(switches, depthBound = 2).run(example(), switchArrival))
        assertEquals(2, cut.firings.size)
    }

    @Test
    fun `a bound on the number of firings stops a cascade that goes on`() {
        val cut = assertIs<TransactionResult.CutShort>(TransactionRun(switches, depthBound = 100, firingBound = 5).run(example(), switchArrival))
        assertEquals(5, cut.firings.size)
        assertTrue("more than 5 firings" in cut.why, cut.why)
    }

    // ── Cannot run ──

    @Test
    fun `a for each block is reported as cannot run, and the firings so far are kept`() {
        val spec = inline(
            """
            shape Counter { a: integer }
            act Reset { }
            rule ResetAll when Reset { for each c in Counter { c.a = 0 } }
            """,
        )
        val start = TransactionStart.Arrival(listOf(ExampleRecord(1, "Reset", "the reset", FieldValues())))
        val result = TransactionRun(spec).run(example(ExampleRecord(0, "Counter", "a counter", FieldValues(mapOf("a" to whole(3))))), start)
        val stopped = assertIs<TransactionResult.CannotRun>(result, result.report())
        assertTrue("for each" in stopped.why, stopped.why)
        assertEquals(listOf("ResetAll#1@1"), firings(stopped))
    }

    @Test
    fun `a field that the example leaves unset is reported as cannot run and not guessed`() {
        // The invoice has no `paid`, so the evaluator cannot read the invoice.
        val bare = ExampleRecord(0, "Invoice", "the invoice", FieldValues(mapOf("total" to n(100), "settled" to ExBool(false))))
        val result = TransactionRun(file("invoice-settle")).run(example(bare), payment(100))
        val stopped = assertIs<TransactionResult.CannotRun>(result, result.report())
        assertTrue("paid" in stopped.why, stopped.why)
    }

    @Test
    fun `an arriving record that reuses an id of the books cannot run`() {
        val clash = TransactionStart.Arrival(listOf(ExampleRecord(0, "Payment", "the payment", FieldValues(mapOf("amount" to n(1))), FieldValues(mapOf("invoice" to 0)))))
        assertIs<TransactionResult.CannotRun>(TransactionRun(file("invoice-settle")).run(example(invoice), clash))
    }

    // ── Deletion ──

    private val pets = inline(
        """
        shape Owner { name: text }
        shape Pet { owner: one Owner }
        shape Tombstone { name: text }
        act Remove { owner: one Owner }
        rule Drop when Remove { delete owner }
        rule Archive when deleted Owner { Tombstone from { name: name } }
        """,
    )

    @Test
    fun `a deleted record is read by the rules that the deletion sets off, and a pointer left at the record is reported`() {
        val books = example(
            ExampleRecord(0, "Owner", "an owner", FieldValues(mapOf("name" to ExText("Ann")))),
            ExampleRecord(1, "Pet", "a pet", FieldValues(), FieldValues(mapOf("owner" to 0))),
        )
        val start = TransactionStart.Arrival(listOf(ExampleRecord(2, "Remove", "the removal", FieldValues(), FieldValues(mapOf("owner" to 0)))))
        val result = settled(TransactionRun(pets).run(books, start))
        assertEquals(listOf("Drop#2@1", "Archive#0@2"), firings(result))
        assertNull(result.state.record(0))
        assertEquals(listOf(0), result.deleted)
        // The tombstone takes a new id, and not the id of the deleted owner.
        val tomb = result.state.records.single { it.shape == "Tombstone" }
        assertEquals(ExText("Ann"), tomb.values["name"])
        assertTrue(tomb.id > 2, tomb.toString())
        val broken = result.broken.single { "Pet.owner" in it.label }
        // The removal act points at the owner through a required reference too, so the act is listed as well.
        assertEquals(2, result.broken.size, result.report())
        assertTrue("required reference Pet.owner" in broken.label, broken.label)
        assertEquals(listOf(1), broken.records)
    }

    @Test
    fun `the report prints the firings by depth and the broken constraints`() {
        val report = TransactionRun(file("invoice-settle-narrowed")).run(example(invoice), payment(100)).report()
        assertTrue(report.startsWith("settled"), report)
        assertTrue("  ApplyPayment for #1 (Payment)" in report, report)
        assertTrue("broken constraints:" in report && "broken by #0" in report, report)
    }
}
