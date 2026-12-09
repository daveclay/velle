package velle.solver

import org.sosy_lab.java_smt.api.ArrayFormula
import org.sosy_lab.java_smt.api.BooleanFormula
import org.sosy_lab.java_smt.api.FormulaType
import org.sosy_lab.java_smt.api.NumeralFormula.IntegerFormula
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/**
 * Probe for OQ282: whether Z3, reached through JavaSMT, gives two conditions that pick the same records the same
 * count when `count` is a solver function whose argument is the condition itself, written as an array from a record's
 * number to whether the record meets the condition.
 *
 * Each record is a number. A Payment's `invoice` is the function `invoiceOf` and its `amount` the function `amountOf`.
 * `this`, the invoice the condition is read on, is the number `thisInvoice`. Two routes build the condition's array:
 * an array stated equal to the condition for every record with `forall`, and a `lambda` written as SMT-LIB text and
 * read with `parse`. Each test asks whether one count can be above zero while the other is zero. JavaSMT 7.0.0 cannot
 * read the lambda, so only the route through `forall` answers.
 */
class CountOfAConditionProbeTest {

    private val declarations = """
        (declare-fun invoiceOf (Int) Int)
        (declare-fun amountOf (Int) Real)
        (declare-fun thisInvoice () Int)
        (declare-fun otherInvoice () Int)
        (declare-fun count ((Array Int Bool)) Int)
    """.trimIndent()

    private fun askedWithLambdas(firstCondition: String, secondCondition: String): Satisfiability =
        startedSolver().use { solver ->
            val question = """
                $declarations
                (assert (> (count (lambda ((payment Int)) $firstCondition)) 0))
                (assert (= (count (lambda ((payment Int)) $secondCondition)) 0))
            """.trimIndent()
            solver.check(listOf(solver.formulas.parse(question)))
        }

    /** The condition of one test, built through JavaSMT's methods for the given payment and invoice. */
    private fun interface ConditionBuilder {
        fun build(solver: RunningSolver, payment: IntegerFormula): BooleanFormula
    }

    /**
     * Asked with `ask` and no value wanted: JavaSMT 7.0.0 cannot list an example in which `count` is applied to an array
     * (`Z3Model.getFunctionAssignment` throws "unexpected array-reference"), so the probe reads only the answer.
     */
    private fun askedWithForall(firstCondition: ConditionBuilder, secondCondition: ConditionBuilder, extraFact: (RunningSolver) -> BooleanFormula = { solver -> solver.formulas.booleanFormulaManager.makeTrue() }): Satisfiability =
        startedSolver().use { solver ->
            val first = arrayStatedEqualTo("firstMembers", firstCondition, solver)
            val second = arrayStatedEqualTo("secondMembers", secondCondition, solver)
            val integers = solver.formulas.integerFormulaManager
            val zero = integers.makeNumber(0L)
            val firstCount = solver.formulas.ufManager.declareAndCallUF("count", FormulaType.IntegerType, first.array)
            val secondCount = solver.formulas.ufManager.declareAndCallUF("count", FormulaType.IntegerType, second.array)
            val answered = solver.ask(listOf(first.definition, second.definition, extraFact(solver), integers.greaterThan(firstCount, zero), integers.equal(secondCount, zero)), emptyMap())
            println("FORALL steps: ${answered.steps}, answer: ${answered.satisfiability}")
            answered.satisfiability
        }

    private class DefinedArray(val array: ArrayFormula<IntegerFormula, BooleanFormula>, val definition: BooleanFormula)

    private fun arrayStatedEqualTo(name: String, condition: ConditionBuilder, solver: RunningSolver): DefinedArray {
        val formulas = solver.formulas
        val array = formulas.arrayFormulaManager.makeArray(name, FormulaType.IntegerType, FormulaType.BooleanType)
        val payment = formulas.integerFormulaManager.makeVariable("payment")
        val memberAndCondition = formulas.booleanFormulaManager.equivalence(formulas.arrayFormulaManager.select(array, payment), condition.build(solver, payment))
        return DefinedArray(array, formulas.quantifiedFormulaManager.forall(payment, memberAndCondition))
    }

    private fun startedSolver(): RunningSolver = (Solver.start() as SolverStart.Started).solver

    // ── the conditions, built through JavaSMT ────────────────────────────────

    private fun invoiceOf(solver: RunningSolver, payment: IntegerFormula): IntegerFormula =
        solver.formulas.ufManager.declareAndCallUF("invoiceOf", FormulaType.IntegerType, payment)

    private fun amountAbove(solver: RunningSolver, payment: IntegerFormula, bound: Long): BooleanFormula {
        val rationals = solver.formulas.rationalFormulaManager
        val amount = solver.formulas.ufManager.declareAndCallUF("amountOf", FormulaType.RationalType, payment)
        return rationals.greaterThan(amount, rationals.makeNumber(bound))
    }

    private fun pointsAt(solver: RunningSolver, payment: IntegerFormula, invoiceName: String): BooleanFormula {
        val integers = solver.formulas.integerFormulaManager
        return integers.equal(invoiceOf(solver, payment), integers.makeVariable(invoiceName))
    }

    private val forThisAboveFive = ConditionBuilder { solver, payment ->
        solver.formulas.booleanFormulaManager.and(pointsAt(solver, payment, "thisInvoice"), amountAbove(solver, payment, 5))
    }

    private val aboveFiveAndThreeForThis = ConditionBuilder { solver, payment ->
        solver.formulas.booleanFormulaManager.and(amountAbove(solver, payment, 5), amountAbove(solver, payment, 3), pointsAt(solver, payment, "thisInvoice"))
    }

    private val forThisAboveSix = ConditionBuilder { solver, payment ->
        solver.formulas.booleanFormulaManager.and(pointsAt(solver, payment, "thisInvoice"), amountAbove(solver, payment, 6))
    }

    private val forThis = ConditionBuilder { solver, payment -> pointsAt(solver, payment, "thisInvoice") }

    private val forOther = ConditionBuilder { solver, payment -> pointsAt(solver, payment, "otherInvoice") }

    private fun sameInvoice(solver: RunningSolver): BooleanFormula {
        val integers = solver.formulas.integerFormulaManager
        return integers.equal(integers.makeVariable("thisInvoice"), integers.makeVariable("otherInvoice"))
    }

    // ── the same conditions as SMT-LIB text ──────────────────────────────────

    private val forThisAboveFiveText = "(and (= (invoiceOf payment) thisInvoice) (> (amountOf payment) 5.0))"
    private val aboveFiveAndThreeForThisText = "(and (> (amountOf payment) 5.0) (> (amountOf payment) 3.0) (= (invoiceOf payment) thisInvoice))"

    // ── the probes ───────────────────────────────────────────────────────────

    @Test
    fun `JavaSMT cannot read a lambda written as SMT-LIB text`() {
        // JavaSMT's parse walks the formula to declare its symbols and fails on the lambda (Z3FormulaCreator.visit)
        assertFailsWith<ClassCastException> { askedWithLambdas(forThisAboveFiveText, aboveFiveAndThreeForThisText) }
    }

    @Test
    fun `with forall, two conditions that pick the same records cannot have different counts`() {
        assertEquals(Satisfiability.NeverHolds, askedWithForall(forThisAboveFive, aboveFiveAndThreeForThis))
    }

    @Test
    fun `with forall, two conditions that pick different records can have different counts`() {
        val answer = askedWithForall(forThisAboveFive, forThisAboveSix)
        assertEquals(true, answer is Satisfiability.CanHold, "answer: $answer")
    }

    @Test
    fun `with forall, counts over two invoices the condition makes equal cannot differ`() {
        assertEquals(Satisfiability.NeverHolds, askedWithForall(forThis, forOther, ::sameInvoice))
    }
}
