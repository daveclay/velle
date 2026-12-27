package velle.proof

import velle.translation.Example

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
     * state that no request can produce.
     */
    data class NotReached(val state: Example?, val limit: WitnessSearchLength) : GateVerdict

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
    SHORT(steps = 6, states = 4_000),
    LONG(steps = 12, states = 50_000);

    /** The limit as a message names it. */
    val inWords: String get() = "$steps steps"
}
