package velle.proof

/**
 * When a rule's firing runs, which decides what holds of the records before its body.
 *
 * Every constraint is checked when a transaction closes, and a transaction that breaks one is rolled back
 * (`Constraints.checkAtClose`, `Envelope.run`), so every stored state between two transactions keeps every
 * constraint. Inside a transaction a commit-triggered firing runs after other commits of the same transaction, which
 * no constraint has been checked against yet, and after the other firings its commit pinned, which may have moved its
 * record out of its condition (`CommitProcessor.apply` fires them without reading the condition again).
 */
enum class FiringMoment {
    /**
     * A firing without a request, on a schedule's tick or behind `after commit`: the first commit of a transaction
     * of its own, from a stored state, with the rule's condition read again under the transaction's locks
     * (`TickRunner.fireFor`, `Envelope.drainAfterQueue`). Every constraint holds before it, and so does the rule's
     * condition for a rule that fires on entering it.
     */
    NO_CALLER,

    /**
     * Any firing, inside a commit's transaction too. Only the constraints the runtime checks at the act's own commit
     * (`Validator.doorNevers`) hold before it, and of those only the ones nothing can move between that commit and
     * the firing (`holdsWhenFiringInsideATransaction`); a refusal among them holds of the request that set the firing
     * off. The rule's condition is not taken to hold.
     */
    ANY,
}

/** The records of [shape] that point at a rule's record through the reference [reference] and meet [condition], a condition over a record of [shape]. */
data class RecordsPointingAtTheRule(val shape: String, val reference: String, val condition: velle.Expr)
