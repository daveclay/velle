package velle.prover.tableau

import velle.prover.conditions.AtLeast
import velle.prover.conditions.AtMost
import velle.prover.conditions.Collection
import velle.prover.conditions.Condition
import velle.prover.conditions.ConditionPrinter
import velle.prover.conditions.Conditions
import velle.prover.conditions.Count
import velle.prover.conditions.Defined
import velle.prover.conditions.InRefinement
import velle.prover.conditions.Latest
import velle.prover.conditions.Not
import velle.prover.conditions.Now
import velle.prover.conditions.RecordValue
import velle.prover.conditions.Rewriter
import velle.prover.conditions.Subject
import velle.prover.conditions.Sum
import velle.prover.conditions.Today
import velle.prover.conditions.Value
import velle.prover.conditions.and
import velle.prover.conditions.normalize
import velle.prover.conditions.unresolvedReasons

/**
 * A fact about the books, written as a constraint that the spec does not state: no record of [base] meets [forbidden]. The condition is expanded and is
 * written about `this`, the record of [base]. [text] writes the same constraint for a reader, as `never (Shape where ...)`.
 */
class Invariant(val base: String, val forbidden: Condition, val text: String)

/**
 * A fact that the rules keep together, with the reasons of the proof. The fact holds in every settled state that the acts and the rules can produce.
 * When [everyCommit] is true, every single commit keeps the fact as well, so the fact holds between the commits of a transaction too. A fact that only every
 * whole transaction keeps may be broken for a while inside a transaction (a member who has left `Delinquent` and still holds an open flag, until the rule that closes the flag has run).
 */
class ProvenInvariant(
    val invariant: Invariant,
    val everyCommit: Boolean,
    /** The round of the proof in which the fact survived, which is also the number of rounds that dropped a candidate before. */
    val pass: Int,
    val reasons: List<String>,
) {
    val text: String get() = invariant.text
}

/** A candidate that the rules do not keep, or that the tableau could not show to be kept, with the first reason that stopped the proof. */
class UnprovenInvariant(val invariant: Invariant, val reason: String)

/** What the search for facts found in one spec. [tried] counts the candidates, and [stoppedBy] is set when the time budget ended the search early. */
class ProvenInvariants(
    val proven: List<ProvenInvariant>,
    val unproven: List<UnprovenInvariant>,
    val millis: Long = 0,
    val stoppedBy: String? = null,
) {
    val tried: Int get() = proven.size + unproven.size

    companion object {
        val NONE = ProvenInvariants(emptyList(), emptyList())
    }
}

/** A constraint of the spec for which the checker found no safe answer: the place to look for a fact. */
class FailedConstraint(val label: String, val base: String, val expanded: Condition, val unexpanded: Condition, val relevantRules: Set<String>)

/** A write against a gate for which the checker found no safe answer. The record that the rule writes is the record that the rule fires for. */
class FailedGate(val rule: String, val base: String, val refinement: String, val triggers: List<Condition>, val member: Condition)

/**
 * Proves facts that several rules keep together and that no constraint states, by induction.
 *
 * A candidate is a constraint `never (S where C)` that the spec does not state. The proof asks whether the candidate holds in every settled state that
 * the acts and the rules can produce:
 *
 * - **Base.** Empty books meet the candidate, because a constraint holds when no record exists. A record that does not come from a rule (the arrival of an act or
 *   of a part of an act, a record of a shape that no rule creates, or a record that an actor seed puts in the books) meets the constraints of the spec and nothing
 *   else, so the constraints must rule out the forbidden configuration for such a record. A candidate that reads another shape that can arrive from outside Velle
 *   is not proven, because the arrival of such a record can change what the candidate reads.
 * - **Step.** Assume that the settled books at the start of a transaction meet every real constraint and every candidate that is still in the set. The
 *   refusal analysis of [Refusals] then asks, for every way that a transaction can start, whether the transaction can end in a state that the candidate forbids. The starts
 *   are the rules that read the settled books (the rules that an act sets off directly, the rules on a schedule, and the rules behind `after commit`), each with the
 *   whole tree of consequences that the firing sets off in the same transaction. The candidates may not be assumed at the end of the transaction, since a transaction
 *   that ends by breaking a candidate is not rolled back. A candidate that can end forbidden on some path, or for which the tableau cannot tell, is not proven.
 * - **Simultaneous induction.** The candidates are proven together. Each round assumes every candidate that is left, drops the candidates whose step failed, and
 *   asks again, until a round drops nothing. A candidate that survives is a fact.
 * - **Every commit.** A fact may also hold between the commits of a transaction. The proof asks the stronger question for each fact: whether the single commit of every rule
 *   that moves what the fact reads keeps the fact, given the fact before the commit. A fact that passes is marked [ProvenInvariant.everyCommit], and the questions about a rule that
 *   reads a state between commits may use the fact.
 * - **Not handled, so not proven.** A candidate that reads the clock (`today`, `now`), a candidate that reads a field of another record through a link, a candidate whose
 *   rules include a write that the tableau cannot resolve, and a candidate that a rule moves while no transaction starts that rule or while the rule fires both on
 *   commit and on a schedule.
 *
 * The candidates come from the findings that the checker could not make safe (see [candidates]). The proof of a fact never uses a proven fact outside the checks that
 * are named here: the facts reach the refusal analysis and the write gate check only, and the map and the advisories never use them.
 *
 * The component reads the Model and the resolved conditions and nothing else. Velle's own validation is not used.
 */
class InvariantFacts(
    private val conditions: Conditions,
    private val bounds: ProvenBounds,
    /** The time that the whole search may take for one spec, in milliseconds. */
    private val budgetMillis: Long = 20_000,
    /** The most candidates that one spec tries. */
    private val maxCandidates: Int = 24,
    /** The most commits that one transaction may chain in the induction step, which is the limit of the checker that runs the proof. */
    private val cascadeDepth: Int = DEFAULT_CASCADE_DEPTH,
) {
    private val model = conditions.model

    // ── The candidates ──────────────────────────────────────────────────────

    /**
     * The candidates for the findings that are not safe:
     * - For a constraint that is not safe, over the shape S: every refinement R of S that the triggers of the rules that matter name, together with every collection
     *   that the constraint or such a trigger reads about `this`. Each pair gives two candidates, `never (S where R and not exists T for this)` and
     *   `never (S where not R and exists T for this)`. The first says that a member of R has a record in T, and the second says that a record outside R has none.
     * - For a required field that a rule may fill with an empty selection, and that is not safe: `never (S where <trigger of the rule> and the selection is empty)`, which says
     *   that the books never hold a record that the rule could fire for with an empty selection. For a rule that fires when a record leaves a state, the trigger is the state
     *   that the record leaves.
     * - For a write against a gate that is not safe, when the rule writes the record that the rule fires for: `never (S where <trigger of the rule> and <membership
     *   in the refinement>)`, which says that the firing never meets a member.
     */
    fun candidates(failed: List<FailedConstraint>, gates: List<FailedGate>, fills: List<FailedFill> = emptyList()): List<Invariant> {
        val out = CandidateSet()
        for (gate in gates) {
            if (gate.triggers.isEmpty()) continue
            val triggerText = gate.triggers.joinToString(" and ") { ConditionPrinter.inline(it) }
            out.add(gate.base, and(gate.triggers + gate.member), "never (${gate.base} where $triggerText and this is ${gate.refinement})")
        }
        for (constraint in failed) addMembershipCandidates(out, constraint)
        // A fact that a failed constraint already names keeps the text of that candidate. The candidates for the fills come first, so that the limit on their number does not drop them.
        val named = mutableListOf<Invariant>()
        for (fill in fills) {
            val forbidden = normalize(fill.forbidden)
            if (forbidden.unresolvedReasons().isNotEmpty() || readsClock(forbidden)) continue
            if (named.none { invariant -> invariant.forbids(fill.base, forbidden) }) named += out.candidateFor(fill.base, forbidden) ?: Invariant(fill.base, forbidden, fill.text)
        }
        for (candidate in out.candidates) if (named.none { invariant -> invariant.forbids(candidate.base, candidate.forbidden) }) named += candidate
        return named.take(maxCandidates)
    }

    /** Whether this candidate is about records of [base] and forbids exactly [forbidden]. */
    private fun Invariant.forbids(base: String, forbidden: Condition): Boolean = this.base == base && this.forbidden == forbidden

    /**
     * The candidates found so far, in the order found, at most one for each base shape and normalized forbidden condition. A candidate that reads the clock or has an
     * unresolved part is left out.
     */
    private inner class CandidateSet {
        val candidates = mutableListOf<Invariant>()

        /** The candidate about records of [base] that forbids [forbidden], or null when none is found yet. */
        fun candidateFor(base: String, forbidden: Condition): Invariant? = candidates.firstOrNull { candidate -> candidate.forbids(base, forbidden) }

        fun add(base: String, forbidden: Condition, text: String) {
            val normalized = normalize(forbidden)
            if (normalized.unresolvedReasons().isNotEmpty() || readsClock(normalized)) return
            if (candidateFor(base, normalized) == null) candidates += Invariant(base, normalized, text)
        }
    }

    /** Adds the two candidates for each pair of a refinement and a collection that the failed constraint or the triggers of its rules read. */
    private fun addMembershipCandidates(out: CandidateSet, constraint: FailedConstraint) {
        val shape = constraint.base
        val rules = conditions.rules.filter { it.name in constraint.relevantRules && it.bases == setOf(shape) }
        val names = linkedSetOf<String>()
        val reader = object : Rewriter() {
            override fun condition(condition: Condition): Condition {
                if (condition is InRefinement) names += condition.name
                if (condition is Defined) names += condition.name
                return super.condition(condition)
            }
        }
        reader.condition(constraint.unexpanded)
        for (rule in rules) reader.condition(rule.condition)
        val refinements = names.filter { conditions.refinement(it)?.bases == setOf(shape) }
        val terms = linkedSetOf<Collection>()
        val top = TopCollections()
        top.condition(constraint.expanded)
        for (rule in rules) top.condition(conditions.expanded(rule.condition))
        terms += top.found.filter { mentionsSubject(it, shape) }
        for (refinement in refinements) {
            val member = conditions.expanded(InRefinement(RecordValue(Subject(shape)), refinement))
            for (term in terms) addMembershipPair(out, shape, refinement, member, term)
        }
    }

    /** Adds `never (S where this is R and not exists T)` and `never (S where this is not R and exists T)`. */
    private fun addMembershipPair(out: CandidateSet, shape: String, refinement: String, member: Condition, term: Collection) {
        val exists = AtLeast(1, term)
        val written = ConditionPrinter.inline(exists)
        out.add(shape, and(listOf(member, Not(exists))), "never ($shape where this is $refinement and not ($written))")
        out.add(shape, and(listOf(Not(member), exists)), "never ($shape where this is not $refinement and $written)")
    }

    /** The collections that sit directly in a condition, not inside another collection. */
    private class TopCollections : Rewriter() {
        val found = linkedSetOf<Collection>()

        override fun condition(condition: Condition): Condition {
            if (depth == 0) {
                if (condition is AtLeast) found += condition.collection
                if (condition is AtMost) found += condition.collection
            }
            return super.condition(condition)
        }

        override fun value(value: Value): Value {
            if (depth == 0) {
                if (value is Count) found += value.collection
                if (value is Sum) found += value.collection
                if (value is Latest) found += value.collection
            }
            return super.value(value)
        }
    }

    private fun mentionsSubject(collection: Collection, shape: String): Boolean {
        var found = false
        object : Rewriter() {
            override fun value(value: Value): Value {
                if (value is RecordValue && value.record is Subject && value.record.shape == shape) found = true
                return super.value(value)
            }
        }.value(Count(collection))
        return found
    }

    private fun readsClock(condition: Condition): Boolean {
        var found = false
        object : Rewriter() {
            override fun value(value: Value): Value {
                if (value == Now || value == Today) found = true
                return super.value(value)
            }
        }.condition(condition)
        return found
    }

    // ── The proof ───────────────────────────────────────────────────────────

    /** A checker that runs the induction step for [under], with [assumed] as facts about the starting books. */
    private fun host(under: List<Invariant>, assumed: List<ProvenInvariant>): Refusals =
        Refusals(conditions, witness = null, cascadeDepth = cascadeDepth).also { it.configureProof(under, assumed, bounds) }

    fun prove(candidates: List<Invariant>): ProvenInvariants {
        if (candidates.isEmpty()) return ProvenInvariants.NONE
        val started = System.nanoTime()
        fun elapsed() = (System.nanoTime() - started) / 1_000_000
        val reasons = linkedMapOf<Invariant, String>()
        var stoppedBy: String? = null

        // The step over whole transactions, with every candidate that is left as a fact about the starting books.
        var alive = candidates
        var pass = 0
        while (alive.isNotEmpty()) {
            if (elapsed() > budgetMillis) {
                stoppedBy = "the time budget of ${budgetMillis} ms"
                alive.forEach { reasons[it] = "the search stopped at $stoppedBy before the proof was finished" }
                alive = emptyList()
                break
            }
            pass++
            val answers = host(alive, alive.map { ProvenInvariant(it, false, pass, emptyList()) }).transactionStep()
            val dropped = alive.filter { invariant -> answers.reasonBroken(invariant) != null }
            dropped.forEach { invariant -> reasons[invariant] = answers.reasonBroken(invariant)!! }
            if (dropped.isEmpty()) break
            alive = alive - dropped.toSet()
        }
        val rounds = pass

        // The stronger step over single commits, for the facts that survived. Only the facts that pass are used between commits.
        var commit = alive
        var commitPass = 0
        while (commit.isNotEmpty()) {
            if (elapsed() > budgetMillis) {
                stoppedBy = stoppedBy ?: "the time budget of ${budgetMillis} ms"
                commit = emptyList()
                break
            }
            commitPass++
            val assumed = alive.map { ProvenInvariant(it, it in commit, rounds, emptyList()) }
            val answers = host(commit, assumed).commitStep()
            val dropped = commit.filter { invariant -> answers.reasonBroken(invariant) != null }
            brokenBetweenCommits += dropped.map { invariant -> StepAnswer(invariant, answers.reasonBroken(invariant)!!) }
            if (dropped.isEmpty()) break
            commit = commit - dropped.toSet()
        }
        val proven = alive.map { ProvenInvariant(it, it in commit, rounds, listOf(reasonOf(it, it in commit))) }
        val unproven = candidates.filter { it !in alive }.map { UnprovenInvariant(it, reasons[it] ?: "not proven") }
        return ProvenInvariants(proven, unproven, elapsed(), stoppedBy)
    }

    /** For each candidate that a round dropped from the facts kept between commits, the answer of that round, with the reason. The answer given last counts. */
    private val brokenBetweenCommits = mutableListOf<StepAnswer>()

    private fun reasonOf(invariant: Invariant, everyCommit: Boolean): String =
        if (everyCommit) "Base: empty books meet the fact. Step: every start of a transaction ends outside the forbidden configuration, and the single commit of every rule that moves what the fact reads keeps the fact, so the fact holds between commits too."
        else "Base: empty books meet the fact. Step: every start of a transaction ends outside the forbidden configuration. ${brokenBetweenCommits.lastOrNull { answer -> answer.invariant == invariant }?.reasonBroken?.let { "The fact can be broken between commits, because $it" } ?: ""}".trim()
}

/** What one round of an inductive step says of one candidate fact: [reasonBroken] is the first reason that the step does not keep [invariant], or null when the step keeps it. */
internal data class StepAnswer(val invariant: Invariant, val reasonBroken: String?)

/** What one round of an inductive step says of every candidate fact under test. */
internal class StepAnswers(private val answers: List<StepAnswer>) {
    /** The first reason that the step does not keep [invariant], or null when the step keeps it or the round did not test it. */
    fun reasonBroken(invariant: Invariant): String? = answers.firstOrNull { answer -> answer.invariant == invariant }?.reasonBroken
}
