package velle.translation

import velle.Model
import velle.Parser
import velle.RefName
import velle.solver.RunningSolver
import velle.solver.Solver
import velle.solver.SolverStart
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.test.fail

/** Questions about conditions over one record, through the translation of expressions and the replay of the solver's examples. */
class ConditionQuestionsTest {

    private fun startedSolver(): RunningSolver = when (val start = Solver.start()) {
        is SolverStart.Started -> start.solver
        is SolverStart.CannotStart -> fail("the solver did not start on this machine: ${start.message}")
    }

    private fun <T> asking(source: String, body: (ConditionQuestions) -> T): T =
        startedSolver().use { solver -> body(ConditionQuestions(Model(Parser.parse(source)), solver)) }

    private fun refinements(vararg names: String): List<Condition> = names.map { name -> Condition.Membership(RefName(name)) }

    /** `working-docs/examples/survey/67-exclusive-comparisons-refused.velle`, with the second condition in three spellings. */
    private fun orders(smallCondition: String) = """
        act Order { amount: integer, tier: text? }
        shape LargeOrder = Order where amount > 100
        shape SmallOrder = Order where $smallCondition
    """.trimIndent()

    @Test
    fun `amount above 100 and amount at most 100 never hold together, however the second is spelled`() {
        for (spelling in listOf("amount <= 100", "not (amount > 100)", "amount < 101")) {
            val answer = asking(orders(spelling)) { questions -> questions.canAllHold("Order", refinements("LargeOrder", "SmallOrder")) }.answer
            assertEquals(ConditionAnswer.Proven, answer, spelling)
        }
    }

    @Test
    fun `amount above 100 and amount above 50 can hold together, for an order the evaluator confirms`() {
        val answer = asking(orders("amount > 50")) { questions -> questions.canAllHold("Order", refinements("LargeOrder", "SmallOrder")) }.answer
        val example = assertIs<ConditionAnswer.ShownWrong>(answer).example
        val amount = (example.fields.getValue(example.subject).getValue("amount") as ExampleValue.Of).value
        assertTrue(amount is velle.Value.VNum && amount.v > java.math.BigDecimal(100), "the example's amount: $amount")
    }

    /** A refinement over `exists` and its negation share one unknown, so the solver sees them as exclusive, as the comparison by spelling does. */
    @Test
    fun `exists and not exists over one collection share one unknown and never hold together`() {
        val source = """
            act Invoice { amount: decimal }
            act Payment { invoice: one Invoice, paid: decimal }
            shape Paid = Invoice where exists (Payment where invoice == this and paid > 0)
            shape Unpaid = Invoice where not exists (Payment where invoice == this and paid > 0)
        """.trimIndent()
        val answer = asking(source) { questions -> questions.canAllHold("Invoice", refinements("Paid", "Unpaid")) }.answer
        assertEquals(ConditionAnswer.Proven, answer)
    }

    /** `examples/payments/payments.velle` reads `exists StockReservation for this` on `Order` in one rule and inside `ExhaustedOrder` in another. */
    @Test
    fun `exists read on a shape and inside a refinement of it is one unknown`() {
        val source = """
            act Order { amount: decimal }
            act StockReservation { order: one Order }
            act FailedCharge { order: one Order }
            shape ExhaustedOrder = Order where count(FailedCharge where order == this) >= 3
            rule ReserveStock when (Order where not exists StockReservation for this) { amount = 0 }
            rule Release when (ExhaustedOrder where exists StockReservation for this) { amount = 1 }
        """.trimIndent()
        val model = Model(Parser.parse(source))
        val conditions = model.rules.values.map { rule -> Condition.Membership(rule.condition) }
        val answer = startedSolver().use { solver -> ConditionQuestions(model, solver).canAllHold("Order", conditions) }.answer
        assertEquals(ConditionAnswer.Proven, answer)
    }

    @Test
    fun `an example that runs through exists is not proven, never shown wrong, when the evaluator does not confirm it`() {
        val source = """
            act Invoice { amount: decimal }
            act Payment { invoice: one Invoice, paid: decimal }
            shape Paid = Invoice where exists (Payment where invoice == this)
            shape Large = Invoice where amount > 10
        """.trimIndent()
        val answer = asking(source) { questions -> questions.canAllHold("Invoice", refinements("Paid", "Large")) }.answer
        val reason = assertIs<NotProvenReason.ThroughUnknowns>(assertIs<ConditionAnswer.NotProven>(answer).reason)
        assertEquals(setOf(UnknownReason.EXISTS), reason.unknowns.map { unknown -> unknown.reason }.toSet())
    }

    /** A `count` is never negative: the one fact the translation adds about it. */
    @Test
    fun `a count below zero never holds`() {
        val source = """
            act Invoice { amount: decimal }
            act Payment { invoice: one Invoice }
            shape Odd = Invoice where count(Payment where invoice == this) < 0
        """.trimIndent()
        val answer = asking(source) { questions -> questions.canAllHold("Invoice", refinements("Odd")) }.answer
        assertEquals(ConditionAnswer.Proven, answer)
    }

    // ── the replay of the solver's examples ──────────────────────────────────

    private val anOrder = Example(
        subject = ExampleRecord("Order", java.math.BigInteger.ONE),
        fields = mapOf(ExampleRecord("Order", java.math.BigInteger.ONE) to mapOf("amount" to ExampleValue.Of(velle.Value.VNum(java.math.BigDecimal(101))))),
        now = null,
        zone = java.time.ZoneOffset.UTC,
    )

    private val largeOrder = Condition.Membership(RefName("LargeOrder"))

    @Test
    fun `an example the evaluator disagrees with, through no unknown, is a fault in Velle with its own message`() {
        val answer = verdictOnReplay(Replayed.Disagreed(largeOrder, "the runtime says it does not hold"), emptySet(), "Order", anOrder)
        val reason = assertIs<NotProvenReason.FaultInVelle>(assertIs<ConditionAnswer.NotProven>(answer).reason)
        assertEquals(
            "Velle could not check this spec, because of a fault in Velle itself, not in the spec. " +
                "Velle's prover found an Order with amount 101, and reported that it meets `LargeOrder`; " +
                "Velle's own runtime says it does not. Until the fault is fixed Velle cannot trust its own answer, so the spec does not compile. " +
                "Please report this to the people who maintain Velle, with the spec.",
            reason.message,
        )
    }

    @Test
    fun `an example the evaluator disagrees with, through an unknown, is not proven`() {
        val unknown = UnknownMet(UnknownReason.SUM, "sum(lines, amount)", "Order")
        val answer = verdictOnReplay(Replayed.Disagreed(largeOrder, "the runtime says it does not hold"), setOf(unknown), "Order", anOrder)
        assertEquals(ConditionAnswer.NotProven(NotProvenReason.ThroughUnknowns(setOf(unknown))), answer)
    }

    @Test
    fun `an example the evaluator confirms is shown wrong`() {
        assertEquals(ConditionAnswer.ShownWrong(anOrder), verdictOnReplay(Replayed.Confirmed, emptySet(), "Order", anOrder))
    }

    /** `eval` throws on a `Date` moved by hours; the translation writes an unknown there, which keeps "never" sound and every example unconfirmed. */
    @Test
    fun `a case in which eval throws becomes an unknown`() {
        val source = """
            act Invoice { amount: integer, due: Date }
            shape Late = Invoice where due + 72 hours < today
            shape Small = Invoice where amount < 3
            shape Large = Invoice where amount > 5
        """.trimIndent()
        asking(source) { questions ->
            val late = questions.canAllHold("Invoice", refinements("Late")).answer
            val reason = assertIs<NotProvenReason.ThroughUnknowns>(assertIs<ConditionAnswer.NotProven>(late).reason)
            assertEquals(setOf(UnknownReason.FAILS_AT_RUN_TIME), reason.unknowns.map { unknown -> unknown.reason }.toSet())
            assertEquals(ConditionAnswer.Proven, questions.canAllHold("Invoice", refinements("Late", "Small", "Large")).answer)
        }
    }

    @Test
    fun `an example that reads today is replayed with a clock and a zone that give the prover's date`() {
        val source = """
            act Invoice { due: Date, sentAt: DateTime? }
            shape Overdue = Invoice where due < today and sentAt is some and sentAt < now - 2 days
        """.trimIndent()
        val answer = asking(source) { questions -> questions.canAllHold("Invoice", refinements("Overdue")) }.answer
        assertIs<ConditionAnswer.ShownWrong>(answer, "$answer")
    }

    @Test
    fun `an example through a text and a reference is replayed with both records`() {
        val source = """
            act Customer { name: text, balance: decimal }
            act Order { customer: one Customer, note: text? }
            shape Flagged = Order where customer.balance < 0 and customer.name starts with "Ab" and note is not empty
        """.trimIndent()
        val answer = asking(source) { questions -> questions.canAllHold("Order", refinements("Flagged")) }.answer
        val example = assertIs<ConditionAnswer.ShownWrong>(answer, "$answer").example
        assertEquals(setOf("Order", "Customer"), example.fields.keys.map { record -> record.shape }.toSet())
    }

    @Test
    fun `the same spec gets the same answers, in the same steps, twice`() {
        val source = orders("amount > 50")
        fun answered() = asking(source) { questions ->
            listOf(refinements("LargeOrder", "SmallOrder"), refinements("SmallOrder")).map { conditions -> questions.canAllHold("Order", conditions) }
        }
        assertEquals(answered(), answered())
    }
}
