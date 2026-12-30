package velle.proof

import velle.NeverDecl

/**
 * A write that a refinement's gate may stop (Reference §8, "Frozen fields"): the assignment of a field that [refinement]
 * freezes, or the delete of a record that [refinement] makes undeletable. [rule] makes the write, and [target] is the
 * written record as the rule names it, printed by [velle.Printer]: the target of the assignment, such as `total` or
 * `order.total`, or the record the rule deletes.
 */
data class GateQuestion(val rule: String, val refinement: String, val target: String)

/** What the prover says of a [GateQuestion]. */
sealed interface GateVerdict {
    /** No firing of the rule meets a member of the refinement, in any state of the books that the rules can produce. */
    data object NeverMeetsAMember : GateVerdict

    /**
     * A sequence of requests and ticks from empty books reaches a firing of the rule that meets a member. Each of
     * [steps] says what one step does, the last step being the one that sets off the firing, and the runtime ran every
     * step as the prover said.
     */
    data class Reached(val steps: List<String>) : GateVerdict

    /**
     * The prover found books in which the firing meets a member, [state] when the books can be shown, but found no
     * sequence of requests and ticks from empty books that reaches such a firing within [limit]. The books may be a
     * state that no request can produce. [untried] says why the runtime did not run the firing from the books, written
     * for the author, and is null when the runtime ran the firing and stopped the firing at the gate.
     */
    data class NotReached(val state: Example?, val limit: WitnessSearchLength, val untried: String? = null) : GateVerdict

    /**
     * The prover found books in which the firing meets a member, but the runtime, set off from those books, does not stop the firing at the gate, so
     * the prover cannot tell whether a firing meets a member.
     */
    data object CouldNotTell : GateVerdict

    /** The engine does not answer gate questions, and the check asks its own question instead. */
    data object NotAsked : GateVerdict
}

/**
 * How long the prover searches for a sequence of requests and ticks from empty books that reaches a failure. Every
 * compile searches [SHORT]; `velle validate --search-longer` searches [LONG]. The search is limited by the length of a
 * sequence, [steps], and by the number of states of the books the search keeps, [states], never by time, so a spec
 * gets the same answer on every machine.
 */
enum class WitnessSearchLength(val steps: Int, val states: Int) {
    SHORT(steps = 6, states = 1_000),
    LONG(steps = 12, states = 50_000);

    /** The limit as a message names it. */
    val inWords: String get() = "$steps steps"
}

/**
 * A rule beside a constraint on stored records: [rule] can change what [constraint] reads, and the constraint is read
 * where the transaction that sets the rule off closes.
 */
data class RuleAgainstConstraint(val rule: String, val constraint: NeverDecl)

/** What the prover says of a [RuleAgainstConstraint]. */
sealed interface ConstraintVerdict {
    /** The rule can fire and leave no record that the constraint forbids, or the rule never fires. */
    data object Kept : ConstraintVerdict

    /**
     * A sequence of requests and ticks from an empty system reaches a firing of the rule whose transaction the constraint
     * turns away: for a rule that a request sets off, every firing ends so; for a rule that fires without a request,
     * the one that the steps reach. Each of [steps] says what one step does, and the runtime ran every step as the
     * prover said.
     */
    data class Reached(val steps: List<String>) : ConstraintVerdict

    /**
     * Some firings of the rule end their transaction in a state the constraint forbids and some do not. The prover
     * searched for no sequence of requests, since a request that the constraint turns away is what the constraint is
     * for when a request sets the rule off.
     */
    data object SomeFiringsRefused : ConstraintVerdict

    /**
     * The prover found records for which the rule's firing ends in a state the constraint forbids, [state] when the
     * records can be shown, but no sequence of requests and ticks from empty books leads to them within [limit].
     * [untried] says why the runtime did not run the firing from the records, written for the author, and is null when
     * the runtime ran the firing and the constraint refused the firing.
     */
    data class NotReached(val state: Example?, val limit: WitnessSearchLength, val untried: String? = null) : ConstraintVerdict

    /** The prover could not follow the rule or the constraint far enough to say. */
    data object CouldNotTell : ConstraintVerdict

    /** The engine does not answer the question, and the check asks its own question instead. */
    data object NotAsked : ConstraintVerdict
}
