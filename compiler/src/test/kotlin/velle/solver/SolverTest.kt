package velle.solver

import org.sosy_lab.java_smt.api.BooleanFormula
import org.sosy_lab.java_smt.api.FormulaManager
import org.sosy_lab.java_smt.api.NumeralFormula.IntegerFormula
import java.math.BigInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.fail

/**
 * The solver as the validator reaches it, through [Solver.start]: Z3, loaded from the native files
 * the compiler carries, with its work limited in solver steps.
 */
class SolverTest {

    private fun startedSolver(stepLimit: Int = Solver.STEP_LIMIT): RunningSolver = when (val start = Solver.start(stepLimit = stepLimit)) {
        is SolverStart.Started -> start.solver
        is SolverStart.CannotStart -> fail("the solver did not start on this machine: ${start.message}")
    }

    private fun FormulaManager.amount(): IntegerFormula = integerFormulaManager.makeVariable("amount")

    private fun FormulaManager.number(value: Long): IntegerFormula = integerFormulaManager.makeNumber(value)

    private fun FormulaManager.cube(base: IntegerFormula): IntegerFormula =
        integerFormulaManager.multiply(base, integerFormulaManager.multiply(base, base))

    @Test
    fun `amount above 100 and amount at most 100 never hold together`() {
        startedSolver().use { solver ->
            val integers = solver.formulas.integerFormulaManager
            val amount = solver.formulas.amount()
            val conditions = listOf(
                integers.greaterThan(amount, solver.formulas.number(100)),
                integers.lessOrEquals(amount, solver.formulas.number(100)),
            )

            assertEquals(Satisfiability.NeverHolds, solver.check(conditions))
        }
    }

    @Test
    fun `amount above 100 and amount above 50 can hold together, with an amount that shows it`() {
        startedSolver().use { solver ->
            val integers = solver.formulas.integerFormulaManager
            val amount = solver.formulas.amount()
            val conditions = listOf(
                integers.greaterThan(amount, solver.formulas.number(100)),
                integers.greaterThan(amount, solver.formulas.number(50)),
            )

            val answer = assertIs<Satisfiability.CanHold>(solver.check(conditions))
            val exampleAmount = assertIs<BigInteger>(answer.exampleValues["amount"])
            assertEquals(true, exampleAmount > BigInteger.valueOf(100), "the example amount $exampleAmount is above 100")
        }
    }

    /**
     * x³ + y³ = z³ over whole numbers of at least 1 has no answer (Fermat, for the exponent 3), and
     * Z3 cannot prove it: it searches until the step limit stops it.
     */
    private fun sumOfTwoCubesIsACube(formulas: FormulaManager): List<BooleanFormula> {
        val integers = formulas.integerFormulaManager
        val one = formulas.number(1)
        val firstBase = integers.makeVariable("x")
        val secondBase = integers.makeVariable("y")
        val sumBase = integers.makeVariable("z")
        val eachAtLeastOne = listOf(firstBase, secondBase, sumBase).map { base -> integers.greaterOrEquals(base, one) }
        return eachAtLeastOne + integers.equal(integers.add(formulas.cube(firstBase), formulas.cube(secondBase)), formulas.cube(sumBase))
    }

    @Test
    fun `a condition the solver cannot decide stops at the step limit and is answered could not tell`() {
        startedSolver().use { solver ->
            assertEquals(Satisfiability.CouldNotTell, solver.check(sumOfTwoCubesIsACube(solver.formulas)))
        }
    }

    /**
     * Z3 gives a spent step limit one of two reasons. A limit spent during the search, as the one above is, is
     * reported as "canceled". A limit spent before the search begins is reported as "max. resource limit exceeded",
     * and a limit of one step is always spent that early. With the recognition of that reason removed from
     * [RunningSolver], both tests below fail on a thrown `SolverException` that names it.
     */
    @Test
    fun `a step limit spent before the search begins is answered could not tell by check`() {
        startedSolver(stepLimit = 1).use { solver ->
            assertEquals(Satisfiability.CouldNotTell, solver.check(sumOfTwoCubesIsACube(solver.formulas)))
        }
    }

    @Test
    fun `a step limit spent before the search begins is answered could not tell by ask`() {
        startedSolver(stepLimit = 1).use { solver ->
            val answered = solver.ask(sumOfTwoCubesIsACube(solver.formulas), wanted = emptyMap())

            assertEquals(Satisfiability.CouldNotTell, answered.satisfiability)
        }
    }

    @Test
    fun `the same conditions asked twice get the same answer`() {
        val firstAnswer = startedSolver().use { solver -> solver.check(sumOfTwoCubesIsACube(solver.formulas)) }
        val secondAnswer = startedSolver().use { solver -> solver.check(sumOfTwoCubesIsACube(solver.formulas)) }

        assertEquals(firstAnswer, secondAnswer)
    }

    @Test
    fun `a spent step limit does not stop the next question to the same solver`() {
        startedSolver().use { solver ->
            solver.check(sumOfTwoCubesIsACube(solver.formulas))
            val integers = solver.formulas.integerFormulaManager
            val amount = solver.formulas.amount()
            val contradiction = listOf(
                integers.greaterThan(amount, solver.formulas.number(100)),
                integers.lessOrEquals(amount, solver.formulas.number(100)),
            )

            assertEquals(Satisfiability.NeverHolds, solver.check(contradiction))
        }
    }
}
