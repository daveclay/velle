package velle.conditionsolver.map

import velle.conditionsolver.conditions.Condition
import velle.conditionsolver.conditions.Conditions
import velle.conditionsolver.tableau.ProvenBound
import velle.conditionsolver.tableau.ProvenInvariant
import velle.conditionsolver.tableau.Verdict
import velle.conditionsolver.tableau.ProhibitionSet
import velle.conditionsolver.tableau.ProhibitionUse
import velle.conditionsolver.tableau.Refusals
import velle.conditionsolver.tableau.Tableau

/** The facts that the rules keep in one spec, and a tableau that uses the facts as if the facts were prohibitions. */
internal class RuleFacts(
    val facts: List<MapFact>,
    val unproven: Int,
    val millis: Long,
    val tableau: Tableau,
    private val conditions: Conditions,
    private val use: ProhibitionUse,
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
        val keptBounds = bounds.filterIndexed { boundIndex, _ -> ProhibitionSet.BOUND_INDEX_BASE + boundIndex in ids }
        val keptInvariants = invariants.filterIndexed { invariantIndex, _ -> ProhibitionSet.FACT_INDEX_BASE + invariantIndex in ids }
        return Tableau(conditions, prohibitionUse = use, provenBounds = keptBounds, provenFacts = keptInvariants)
    }

    companion object {
        /**
         * Proves the facts with the search that the refusal report makes (see [Refusals.proveFacts]) and builds a tableau that uses every prohibition that
         * [use] allows, together with the facts. The proof reads the conditions with `is held` resolved, as the refusal report does. A search that fails gives no facts.
         */
        fun prove(conditions: Conditions, use: ProhibitionUse): RuleFacts {
            val started = System.nanoTime()
            val found = try {
                Refusals(Conditions(conditions.model, readHeld = true), witness = null).proveFacts()
            } catch (exception: RuntimeException) {
                null
            }
            val bounds = found?.bounds?.proven.orEmpty()
            val invariants = found?.invariants?.proven.orEmpty()
            val facts = bounds.mapIndexed { boundIndex, bound ->
                MapFact(ProhibitionSet.BOUND_INDEX_BASE + boundIndex, FactKind.BOUND, bound.text, bound.creators + bound.writers)
            } + invariants.mapIndexed { invariantIndex, invariant ->
                MapFact(ProhibitionSet.FACT_INDEX_BASE + invariantIndex, FactKind.INVARIANT, invariant.text, invariant.reasons, invariant.everyCommit)
            }
            val unproven = found?.invariants?.unproven?.size ?: 0
            val tableau = Tableau(conditions, prohibitionUse = use, provenBounds = bounds, provenFacts = invariants)
            return RuleFacts(facts, unproven, (System.nanoTime() - started) / 1_000_000, tableau, conditions, use, bounds, invariants)
        }
    }
}
