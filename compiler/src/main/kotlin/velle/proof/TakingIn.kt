package velle.proof

/** What the prover says of whether a rule's body can take a record into a condition the record was outside of. */
enum class TakingIn {
    /** No record the body leaves in the condition was outside it before the body. */
    PROVEN_IT_CANNOT,

    /** The prover has a record the body takes in, which may rest on a value it does not work out. */
    NOT_PROVEN,

    /** The prover could not tell. */
    COULD_NOT_TELL,
}
