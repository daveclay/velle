package velle.translation

import org.sosy_lab.java_smt.api.BooleanFormula
import velle.Model
import velle.Parser
import velle.RefName
import velle.Value
import velle.solver.RunningSolver
import velle.solver.Solver
import velle.solver.SolverStart
import java.io.File
import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * The worked examples of `wiki/Implementation/Translation-for-the-solver.md`, section 6: the SMT-LIB text the
 * translation builds for three questions about the example specs, as JavaSMT prints it, and the answer to each. When
 * the translation changes what it writes for one of them, this test fails, and the page is to be updated with it.
 */
class WorkedExamplesTest {

    private fun startedSolver(): RunningSolver = when (val start = Solver.start()) {
        is SolverStart.Started -> start.solver
        is SolverStart.CannotStart -> fail("the solver did not start on this machine: ${start.message}")
    }

    private fun exampleModel(path: String): Model = Model(Parser.parse(File("../$path").readText()))

    /** [formulas] joined with `and` and printed as SMT-LIB, its `assert` lines only, as one text. */
    private fun assertedText(solver: RunningSolver, formulas: List<BooleanFormula>): String {
        val joined = solver.formulas.booleanFormulaManager.and(formulas)
        val printed = solver.formulas.dumpFormula(joined).toString()
        return printed.substring(printed.indexOf("(assert")).trim()
    }

    /** The names [formulas] declare, as SMT-LIB prints them, in any order. */
    private fun declaredText(solver: RunningSolver, formulas: List<BooleanFormula>): Set<String> {
        val joined = solver.formulas.booleanFormulaManager.and(formulas)
        val printed = solver.formulas.dumpFormula(joined).toString()
        return printed.lines().filter { line -> line.startsWith("(declare-fun") }.toSet()
    }

    // ── examples/loyalty/loyalty.velle: QualifiedPurchase and VipPurchase ──────

    private val loyalty by lazy { exampleModel("examples/loyalty/loyalty.velle") }

    @Test
    fun `a qualified purchase and a VIP purchase are a decimal compared with 100 and a word read through a reference`() {
        startedSolver().use { solver ->
            val translation = ExpressionTranslation(loyalty, solver.formulas)
            val purchase = translation.subject("Purchase")
            val memberships = listOf(
                translation.membership(purchase, RefName("QualifiedPurchase")),
                translation.membership(purchase, RefName("VipPurchase")),
            )

            assertEquals(
                setOf(
                    "(declare-fun Member.tier (Int) String)",
                    "(declare-fun Purchase.member (Int) Int)",
                    "(declare-fun this () Int)",
                    "(declare-fun Purchase.amount (Int) Real)",
                ),
                declaredText(solver, memberships),
            )
            assertEquals(
                """
                (assert (and (>= (Purchase.amount this) 100.0)
                     (= (Member.tier (Purchase.member this)) "gold")))
                """.trimIndent(),
                assertedText(solver, memberships),
            )
            assertEquals(
                """
                (assert (or (= (Member.tier (Purchase.member this)) "basic")
                    (= (Member.tier (Purchase.member this)) "gold")
                    (= (Member.tier (Purchase.member this)) "advocate")))
                """.trimIndent(),
                assertedText(solver, translation.facts),
            )
            assertTrue(translation.unknownsMet.isEmpty(), "unknowns met: ${translation.unknownsMet}")
        }
    }

    @Test
    fun `a qualified purchase can be a VIP purchase, for a purchase of at least 100 by a gold member the evaluator confirms`() {
        val conditions = listOf(Condition.Membership(RefName("QualifiedPurchase")), Condition.Membership(RefName("VipPurchase")))
        val answer = startedSolver().use { solver -> ConditionQuestions(loyalty, solver).canAllHold("Purchase", conditions).answer }

        val example = assertIs<ConditionAnswer.ShownWrong>(answer).example
        val purchaseFields = example.fields.getValue(example.subject)
        val amount = assertIs<Value.VNum>(assertIs<ExampleValue.Of>(purchaseFields.getValue("amount")).value)
        assertTrue(amount.v >= BigDecimal(100), "the example's amount: ${amount.v}")
        val member = assertIs<ExampleValue.ReferenceTo>(purchaseFields.getValue("member")).record
        val tier = assertIs<ExampleValue.Of>(example.fields.getValue(member).getValue("tier")).value
        assertEquals("gold", assertIs<Value.VExt>(tier).v)
    }

    @Test
    fun `an optional reference read with is some is its presence function`() {
        startedSolver().use { solver ->
            val translation = ExpressionTranslation(loyalty, solver.formulas)
            val purchase = translation.subject("Purchase")
            val promoteReferrer = loyalty.rules.getValue("PromoteReferrer")
            val condition = listOf(translation.membership(purchase, promoteReferrer.condition))

            assertTrue("(declare-fun Member.referrer? (Int) Bool)" in declaredText(solver, condition))
            assertEquals(
                """
                (assert (and (>= (Purchase.amount this) 100.0)
                     (Member.referrer? (Purchase.member this))))
                """.trimIndent(),
                assertedText(solver, condition),
            )
        }
    }

    // ── rule bodies: examples/membership/membership.velle and examples/billing/billing.velle ──

    /** The parts of [ruleName]'s body question that section 6 of the page prints, each as its `assert` text. */
    private data class BodyQuestionText(val before: String, val after: String, val notDeleted: String, val succeeded: String, val facts: String)

    private fun bodyQuestionText(model: Model, ruleName: String, scope: String): BodyQuestionText {
        val rule = model.rules.getValue(ruleName)
        val base = model.basesOfExpr(rule.condition).single()
        return startedSolver().use { solver ->
            val body = BodyTranslation(model, solver.formulas).of(rule, base, scope)
            val booleans = solver.formulas.booleanFormulaManager
            BodyQuestionText(
                before = assertedText(solver, listOf(body.before.membership(body.subject, rule.condition))),
                after = assertedText(solver, listOf(body.after.membership(body.subject, rule.condition))),
                notDeleted = assertedText(solver, listOf(booleans.not(body.subjectDeleted))),
                succeeded = assertedText(solver, body.succeeded),
                facts = assertedText(solver, body.facts),
            )
        }
    }

    private fun bodyAnswer(model: Model, ruleName: String): ConditionAnswer =
        startedSolver().use { solver -> RuleBodyQuestions(model, solver).staysInItsCondition(model.rules.getValue(ruleName)).answer }

    private val membership by lazy { exampleModel("examples/membership/membership.velle") }

    private val billing by lazy { exampleModel("examples/billing/billing.velle") }

    @Test
    fun `ApplyDeposit sets the flag its condition reads, which the state after reads as a choice on the record written`() {
        val text = bodyQuestionText(membership, "ApplyDeposit", "UnappliedDeposit")

        assertEquals("(assert (not (Deposit.applied this)))", text.before)
        assertEquals("(assert (not (ite (= this this) true (Deposit.applied this))))", text.after)
        assertEquals("(assert true)", text.notDeleted)
        assertEquals("(assert true)", text.succeeded)
        assertEquals("(assert true)", text.facts)
        assertEquals(ConditionAnswer.Proven, bodyAnswer(membership, "ApplyDeposit"))
    }

    @Test
    fun `EmailReceipt creates the record its condition waits for, through the count of its emails`() {
        val text = bodyQuestionText(billing, "EmailReceipt", "UnemailedReceipt")

        assertEquals("(assert (not (>= (to_real (count!0 this)) 1.0)))", text.before)
        assertEquals("(assert (let ((a!1 (>= (+ (to_real (count!0 this)) (ite (= this this) 1.0 0.0)) 1.0)))\n  (not a!1)))", text.after)
        assertEquals("(assert true)", text.notDeleted)
        assertEquals("(assert true)", text.succeeded)
        assertEquals(
            "(assert (let ((a!1 (=> (>= (to_real (count!0 this)) 1.0)\n" +
                "               (= (ReceiptEmail.receipt (count!0!record this)) this))))\n" +
                "  (and (>= (to_real (count!0 this)) 0.0) a!1 (not (= created!0 this)))))",
            text.facts,
        )
        assertEquals(ConditionAnswer.Proven, bodyAnswer(billing, "EmailReceipt"))
    }
}
