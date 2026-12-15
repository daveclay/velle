package velle.conditionsolver.tableau

import velle.conditionsolver.conditions.Conditions
import velle.conditionsolver.conditions.Compare
import velle.conditionsolver.conditions.CompareOp
import velle.conditionsolver.conditions.Condition
import velle.conditionsolver.conditions.Literal
import velle.conditionsolver.conditions.Value
import velle.conditionsolver.conditions.normalize
import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import velle.Model
import velle.Parser
import velle.PathExpr

/**
 * The evaluator checks the example of a refusal finding by applying the writes of the rule and reading the state after the write.
 * The examples here are written by hand, so that a deliberately broken example shows which step catches the break.
 */
class RefusalCheckTest {
    private val spec = """
        transient act RequestLoan { applicant: text
                                    amount: integer }
        never (RequestLoan where amount <= 0)
        shape Loan { applicant: text
                     amount: integer
                     openedOn: timestamp on create }
        never (Loan where amount < 100)
        rule OpenLoan when RequestLoan { Loan from { applicant: applicant, amount: amount } }
    """.trimIndent()

    private val conditions = Conditions(Model(Parser.parse(spec)))
    private val checker = RefusalChecker(conditions)

    private fun value(name: String): Value = conditions.writtenValue(PathExpr(name), "RequestLoan")

    private val trigger: List<Condition> = listOf(conditions.expanded(conditions.rules.single().condition))
    private val forbidden = conditions.expanded(conditions.prohibitions[1].condition)

    private fun plan(input: Condition? = null) = CheckPlan(
        facts = Tableau(conditions).prohibitionSet,
        trigger = trigger,
        writes = listOf(PlannedWrite.Create("Loan", mapOf("applicant" to value("applicant"), "amount" to value("amount")))),
        goal = Goal.Forbidden("Loan", forbidden),
        inputCondition = input,
    )

    private fun request(amount: Int) = Example(
        listOf(ExampleRecord(0, "RequestLoan", "this", mapOf("applicant" to ExText("a"), "amount" to ExNumber(BigDecimal(amount), true)))),
        now = ExDateTime(BigDecimal("100.5")),
        today = ExDate(BigDecimal(100)),
    )

    private fun steps(outcome: CheckOutcome) = outcome.disagreements.map { it.step }

    @Test
    fun `a witness that passes every step is agreed`() {
        val outcome = checker.check(request(50), plan(), succeeds = false)
        assertEquals(CheckOutcome.Status.AGREED, outcome.status, outcome.disagreements.toString() + outcome.unchecked)
    }

    @Test
    fun `a witness that breaks a refusal of the act is caught at step 1`() {
        // The door refuses an amount of zero or less, so the question may not use an act with an amount of 0 as a fact.
        val outcome = checker.check(request(0), plan(), succeeds = false)
        assertEquals(CheckOutcome.Status.DISAGREED, outcome.status)
        assertEquals(listOf(1), steps(outcome))
        assertTrue("RequestLoan" in outcome.disagreements.single().what && "record #0" in outcome.disagreements.single().what, outcome.disagreements.toString())
    }

    @Test
    fun `a witness whose written state is not refused is caught at step 4`() {
        // An amount of 150 passes the constraint that the loan needs at least 100, so the written state is not refused.
        val outcome = checker.check(request(150), plan(), succeeds = false)
        assertEquals(CheckOutcome.Status.DISAGREED, outcome.status)
        assertEquals(listOf(4), steps(outcome))
    }

    @Test
    fun `a witness that a firing succeeds is agreed when the written state is accepted and caught at step 4 when the written state is refused`() {
        assertEquals(CheckOutcome.Status.AGREED, checker.check(request(150), plan(), succeeds = true).status)
        val refused = checker.check(request(50), plan(), succeeds = true)
        assertEquals(listOf(4), steps(refused))
        assertTrue("#1" in refused.disagreements.single().what, refused.disagreements.toString())
    }

    @Test
    fun `an example that does not meet the input condition that the report prints is caught at step 5`() {
        // The printed condition says that the amount is below 100, and the example has an amount of 150.
        val below = normalize(Compare(CompareOp.LT, value("amount"), Literal("integer", "100")))
        assertEquals(CheckOutcome.Status.AGREED, checker.check(request(50), plan(below), succeeds = false).status)
        val outcome = checker.check(request(150), plan(below), succeeds = false)
        assertEquals(listOf(4, 5), steps(outcome))
    }

    @Test
    fun `an example that leaves a field unset is unchecked at step 3, not a disagreement`() {
        val bare = Example(listOf(ExampleRecord(0, "RequestLoan", "this", mapOf("applicant" to ExText("a")))), ExDateTime(BigDecimal("100.5")), ExDate(BigDecimal(100)))
        val outcome = checker.check(bare, plan(), succeeds = false)
        assertEquals(CheckOutcome.Status.UNCHECKED, outcome.status)
        assertTrue(outcome.unchecked.any { it.step == 3 }, outcome.unchecked.toString())
    }

    // ── Findings of real specs carry checked examples ───────────────────────────────────────────────────

    private fun findings(source: String) = Refusals(Conditions(Model(Parser.parse(source.trimIndent())), readHeld = true)).run("test").findings

    @Test
    fun `the finding for a creation keeps a witness and a complement witness that the evaluator agrees with`() {
        val finding = findings(spec).single { it.kind == RefusalKind.REFUSED_AT_END }
        assertEquals(CheckOutcome.Status.AGREED, assertNotNull(finding.witnessCheck).status)
        assertEquals(CheckOutcome.Status.AGREED, assertNotNull(finding.complementCheck).status)
        assertNotNull(finding.complementWitness)
    }

    @Test
    fun `the finding for an assignment is checked after the assignment is applied`() {
        val finding = findings(
            """
            transient act Resize { item: one Item
                                   qty: integer }
            shape Item { qty: integer }
            never (Item where qty < 0)
            rule Apply when Resize { item.qty = qty }
            """,
        ).single { it.kind == RefusalKind.REFUSED_AT_END }
        assertEquals(CheckOutcome.Status.AGREED, assertNotNull(finding.witnessCheck).status)
        assertEquals(CheckOutcome.Status.AGREED, assertNotNull(finding.complementCheck).status)
    }

    @Test
    fun `the finding for a deletion that leaves a record pointing at the deleted one is checked, and the example holds the record that the rule writes`() {
        val finding = findings(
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
        ).single { it.kind == RefusalKind.REFUSED_AT_END }
        assertEquals(CheckOutcome.Status.AGREED, assertNotNull(finding.witnessCheck).status)
        assertEquals(CheckOutcome.Status.AGREED, assertNotNull(finding.complementCheck).status)
        // Without a payout in the example, the rule would have nothing to move, so the question must build one.
        assertTrue("Payout" in finding.witness!!, finding.witness)
    }

    @Test
    fun `a rule that always rolls back keeps a witness that the evaluator agrees with, and keeps no complement witness`() {
        val finding = findings(
            """
            transient act Reserve { slot: integer }
            shape Hold { slot: integer }
            never (Hold where slot < 5)
            rule MakeHold when Reserve { Hold from { slot: 1 } }
            """,
        ).single { it.kind == RefusalKind.ERROR }
        assertEquals(CheckOutcome.Status.AGREED, assertNotNull(finding.witnessCheck).status)
        assertEquals(null, finding.complementCheck)
    }
}
