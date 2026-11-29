package velle.translation

/**
 * Why the translation wrote a fresh unknown in place of a formula: one of the forms the table of expression
 * forms marks as one the solver cannot decide (M1 to M18 in `working-docs/questions/OQ257-proofs-by-a-solver.md`,
 * Stage 3), a case in which `eval` throws, or a change a rule's body makes that the translation of a body does not
 * follow (the table of a rule body, Stage 5).
 */
enum class UnknownReason(val label: String, val words: String) {
    DIVISION("M1", "a division or a remainder"),
    TEXT_PATTERN("M2", "a text pattern, `like` or `matches`"),
    HELD("M3", "`is held`"),
    EXISTS("M4", "`exists`"),
    COUNT("M5", "`count`"),
    SUM("M6", "`sum`"),
    SELECTED_RECORD("M7", "a selected record: `latest`, `first`, or `(Shape for x)`"),
    COLLECTION("M8", "a collection read as a value"),
    WALK("M9", "a walk"),
    CASE_OR_TRIM("M10", "`lowercase`, `uppercase`, or `trim`"),
    CALENDAR_PART("M11", "a part of the calendar or the clock"),
    TEXT_READ_AS_TYPE("M12", "a text read as another type"),
    TEXT_ORDER_OR_LENGTH("M13", "an ordering of texts or bytes, or the length of a text"),
    EXTENSION("M14", "what an extension type or function computes"),
    CAPTURED_VALUE("M15", "a captured value"),
    TEXT_WITH_OTHER_PIECE("M16", "a text with a piece that is not a text"),
    QUERY_RECORD("M17", "a record the query API supplies"),
    UNION_RECORD("M18", "the shape of a record typed as a union of shapes"),
    LOOP("body", "what a `for each` does, which runs an unknown number of times"),
    WRITE_THROUGH_COLLECTION("body", "a write to every record of a collection"),
    STARTING_VALUE("body", "the starting value of a field of a created record"),
    VALUE_READ_AS_FIELD_TYPE("body", "a value written to a field of another type, which the field's type reads"),
    DELETED_RECORD("body", "a field of a record the body deletes"),
    CHANGED_BY_THE_BODY("body", "a value the body changes in a way the compiler does not follow"),
    FAILS_AT_RUN_TIME("throw", "a case in which the runtime fails");

    /** Whether this is one of the marked forms, rather than a failure at run time. */
    val marked: Boolean get() = this != FAILS_AT_RUN_TIME
}

/** One unknown the translation wrote: why, and the expression it stands for, as printed, in the scope it was read in. */
data class UnknownMet(val reason: UnknownReason, val expression: String, val scope: String)
