package velle.prover.map

import velle.prover.conditions.Condition
import velle.prover.conditions.Conditions
import velle.prover.tableau.ProvenBound
import velle.prover.tableau.ProvenInvariant
import velle.prover.tableau.Verdict
import velle.prover.tableau.ConstraintSet
import velle.prover.tableau.Moment
import velle.prover.tableau.Refusals
import velle.prover.tableau.Tableau

/** The facts that the rules keep in one spec, and a tableau that uses the facts as if the facts were constraints. */
internal class RuleFacts(
    val facts: List<MapFact>,
    val unproven: Int,
    val millis: Long,
    val tableau: Tableau,
    private val conditions: Conditions,
    private val moment: Moment,
    private val bounds: List<ProvenBound>,
    private val invariants: List<ProvenInvariant>,
) {
    /**
     * The facts that a proof of impossibility needs. The clash of the tableau does not always name the facts that shaped the proof, so the map finds the facts again:
     * starting from every fact, a fact is dropped when the question stays impossible without the fact. What is left is a set of facts that suffices, and no fact of the set
     * can be taken out. The ids are the ids of [facts]. A question that stays impossible with no fact at all gives an empty list.
     */
    fun neededFor(base: String, parts: List<Condition>): List<Int> {
        var keep = facts.map { it.id }
        for (id in keep.toList()) {
            val without = keep - id
            val tableau = tableauWith(without)
            if (tableau.canAllHold(base, parts) is Verdict.Contradictory) keep = without
        }
        return keep
    }

    private fun tableauWith(ids: List<Int>): Tableau {
        val keptBounds = bounds.filterIndexed { index, _ -> ConstraintSet.BOUND_INDEX_BASE + index in ids }
        val keptInvariants = invariants.filterIndexed { index, _ -> ConstraintSet.FACT_INDEX_BASE + index in ids }
        return Tableau(conditions, moment = moment, provenBounds = keptBounds, provenFacts = keptInvariants)
    }

    companion object {
        /**
         * Proves the facts with the search that the refusal report makes (see [Refusals.proveFacts]) and builds a tableau that uses every constraint that
         * [moment] allows, together with the facts. The proof reads the conditions with `is held` resolved, as the refusal report does. A search that fails gives no facts.
         */
        fun prove(conditions: Conditions, moment: Moment): RuleFacts {
            val started = System.nanoTime()
            val found = try {
                Refusals(Conditions(conditions.model, readHeld = true), witness = null).proveFacts()
            } catch (exception: RuntimeException) {
                null
            }
            val bounds = found?.bounds?.proven.orEmpty()
            val invariants = found?.invariants?.proven.orEmpty()
            val facts = bounds.mapIndexed { index, bound ->
                MapFact(ConstraintSet.BOUND_INDEX_BASE + index, FactKind.BOUND, bound.text, bound.creators + bound.writers)
            } + invariants.mapIndexed { index, invariant ->
                MapFact(ConstraintSet.FACT_INDEX_BASE + index, FactKind.INVARIANT, invariant.text, invariant.reasons, invariant.everyCommit)
            }
            val unproven = found?.invariants?.unproven?.size ?: 0
            val tableau = Tableau(conditions, moment = moment, provenBounds = bounds, provenFacts = invariants)
            return RuleFacts(facts, unproven, (System.nanoTime() - started) / 1_000_000, tableau, conditions, moment, bounds, invariants)
        }
    }
}
