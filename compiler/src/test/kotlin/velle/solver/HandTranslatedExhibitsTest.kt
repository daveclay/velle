package velle.solver

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * Two exhibits of `working-docs/questions/OQ53-validator-precision.md` translated by hand into SMT-LIB text and asked
 * of the solver through the solver package, before the translation of a rule's body was written, to find how far that
 * translation can go for a time window and for a sum. Each formula is the question a check asks, written over
 * functions the solver chooses freely: a record is a whole number, a field is a function from it, and a date is a
 * whole number of days.
 */
class HandTranslatedExhibitsTest {

    private fun startedSolver(): RunningSolver = when (val start = Solver.start()) {
        is SolverStart.Started -> start.solver
        is SolverStart.CannotStart -> fail("the solver did not start on this machine: ${start.message}")
    }

    private fun asked(smtLib: String): Answered = startedSolver().use { solver ->
        solver.ask(solver.formulas.parseAll(smtLib), emptyMap())
    }

    /**
     * V25, the 90-day delete against the 3-day guard. `rule RemindOverdue` fires for an invoice while
     * `not exists (Reminder where invoice == this and sentOn > today - 3 days)`; `rule PruneOldReminders` deletes a
     * Reminder `r` with `sentOn < today - 90 days`. The question: the guard was false for invoice `i` before the delete
     * (some reminder in the store meets the filter), and the delete ran on a day `pruneDay`; can the guard be true for
     * `i` afterwards, on any day `guardDay` no earlier? The store after the delete is the store before less `r`.
     */
    private val reminderPrune = """
        (declare-fun inStoreBefore (Int) Bool)
        (declare-fun invoice (Int) Int)
        (declare-fun sentOn (Int) Int)
        (declare-const r Int)
        (declare-const i Int)
        (declare-const pruneDay Int)
        (declare-const guardDay Int)
        (define-fun inStoreAfter ((m Int)) Bool (and (inStoreBefore m) (not (= m r))))
        (define-fun meetsGuardFilter ((m Int) (day Int)) Bool (and (= (invoice m) i) (> (sentOn m) (- day 3))))
        (assert (inStoreBefore r))
        (assert (< (sentOn r) (- pruneDay 90)))
        (assert (>= guardDay pruneDay))
        (assert (exists ((m Int)) (and (inStoreBefore m) (meetsGuardFilter m guardDay))))
        (assert (not (exists ((m Int)) (and (inStoreAfter m) (meetsGuardFilter m guardDay)))))
    """.trimIndent()

    @Test
    fun `V25 - deleting a reminder older than 90 days never re-arms a 3-day guard`() {
        val answered = asked(reminderPrune)
        println("V25 exhibit: ${answered.satisfiability} in ${answered.steps} steps")
        assertEquals(Satisfiability.NeverHolds, answered.satisfiability)
    }

    /**
     * V29, the return to stock of `working-docs/examples/survey/68-never-over-sum-refused.velle`. The prohibition is
     * `never (StockLot where onHand < 0)` with `onHand = received - sum(fills, quantity) + sum(returns, quantity)`, and
     * `rule ReturnUncollected` creates a `Return` with `lot: lot, quantity: quantity` for an uncollected Fill `f`. The
     * sums are unknowns, one per lot before and one after. The one fact about the body: the created Return `x` is new,
     * so the sum of `returns` of each lot after is the sum before plus `x`'s quantity when `x` points at that lot, and
     * the sum of `fills` is unchanged, since no Fill is created, deleted, or changed. The question: every lot was out
     * of the forbidden state before; can a lot `l` be in it after? [quantityBound] is any further fact about a Fill.
     */
    private fun returnToStock(quantityBound: String) = """
        (declare-fun received (Int) Int)
        (declare-fun fillSumBefore (Int) Int)
        (declare-fun returnSumBefore (Int) Int)
        (declare-fun lotOfFill (Int) Int)
        (declare-fun quantityOfFill (Int) Int)
        (declare-const f Int)
        (declare-const l Int)
        (define-fun returnQuantity () Int (quantityOfFill f))
        (define-fun returnLot () Int (lotOfFill f))
        (define-fun returnSumAfter ((lot Int)) Int (+ (returnSumBefore lot) (ite (= lot returnLot) returnQuantity 0)))
        (define-fun onHandBefore ((lot Int)) Int (+ (- (received lot) (fillSumBefore lot)) (returnSumBefore lot)))
        (define-fun onHandAfter ((lot Int)) Int (+ (- (received lot) (fillSumBefore lot)) (returnSumAfter lot)))
        $quantityBound
        (assert (>= (onHandBefore l) 0))
        (assert (< (onHandAfter l) 0))
    """.trimIndent()

    @Test
    fun `V29 - the return to stock as the survey file spells it can break the prohibition, through a Fill of negative quantity`() {
        val answered = asked(returnToStock(""))
        println("V29 exhibit, as spelled: ${answered.satisfiability} in ${answered.steps} steps")
        assertTrue(answered.satisfiability is Satisfiability.CanHold, "expected an example, got ${answered.satisfiability}")
        // the example needs the returned Fill's quantity below zero: with that one quantity bounded, it never holds
        assertEquals(Satisfiability.NeverHolds, asked(returnToStock("(assert (>= returnQuantity 0))")).satisfiability)
    }

    @Test
    fun `V29 - the return to stock never breaks the prohibition once a Fill's quantity is never negative`() {
        val answered = asked(returnToStock("(assert (forall ((fill Int)) (>= (quantityOfFill fill) 0)))"))
        println("V29 exhibit, with a Fill's quantity never negative: ${answered.satisfiability} in ${answered.steps} steps")
        assertEquals(Satisfiability.NeverHolds, answered.satisfiability)
    }
}
