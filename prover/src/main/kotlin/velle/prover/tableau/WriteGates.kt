package velle.prover.tableau

import velle.FrozenClause
import velle.Model
import velle.UndeletableClause

/*
 * The two write gates that a refinement can declare (Reference section 8):
 *
 * - `undeletable`: "While the record is a member, no rule may delete it."
 * - `frozen`: "A write to a frozen field is illegal at any commit where the record was a member before the commit. The commit that makes it a member may
 *   still write, so a rule reacting to the `Issuance` can tidy a field in the same commit." The list after `frozen` names stored fields of the base shape,
 *   and "`frozen` alone locks every stored field, including fields added to the shape later." "When the record leaves the refinement, the fields unlock."
 *
 * What the checks take from those sentences:
 * - A write is an assignment of a stored field. The Reference does not exempt an assignment of the value that the field holds already, so every assignment counts.
 * - Membership is judged in the state before the commit of the firing, and that is the state that the firing reads (evaluation.md, "Processing one commit": every value
 *   that the body reads comes from the state before the commit lands). A firing that makes the record a member and writes in the same commit is therefore allowed,
 *   and a firing that writes while the record leaves the refinement is not, because the record was a member before the commit.
 * - The creation of a record is not a write to a member, because the record was not in the state before the commit. A write to a record that the same rule body
 *   creates (`X from { ... } as x`, then `x.f = ...`) is left out for the same reason.
 * - Each refinement is judged by itself. When refinements compose, "each refinement's freeze applies wherever that refinement holds", which is the same rule.
 */

/** Which gate a refinement declares. */
enum class GateKind(val word: String) {
    UNDELETABLE("deletes a record while the record is a member of an undeletable refinement"),
    FROZEN("writes a frozen field of a record while the record is a member of the refinement that freezes the field"),
}

/** One declaration of a gate. [fields] is null for a bare `frozen`, which freezes every stored field, and is always null for `undeletable`. */
data class GateDecl(val refinement: String, val kind: GateKind, val fields: Set<String>?) {
    fun freezes(field: String) = kind == GateKind.FROZEN && (fields == null || field in fields)
}

/** The gates that the refinements of [model] declare, in the order of the declarations. */
fun gatesOf(model: Model): List<GateDecl> = buildList {
    for (refinement in model.refinements.values) {
        val frozen = refinement.members.filterIsInstance<FrozenClause>()
        if (frozen.any { it.fields.isEmpty() }) add(GateDecl(refinement.name, GateKind.FROZEN, null))
        else if (frozen.isNotEmpty()) add(GateDecl(refinement.name, GateKind.FROZEN, frozen.flatMap { it.fields }.toSet()))
        if (refinement.members.any { it == UndeletableClause }) add(GateDecl(refinement.name, GateKind.UNDELETABLE, null))
    }
}

/** What the checker says about one write of one rule against one gate. */
enum class GateAnswer(val word: String) {
    /** The witness search found a sequence of transactions from empty books in which the rule fires on a member. */
    ERROR("error"),

    /** The trigger of the rule can hold together with membership, and no witness was found (or the tableau could not tell). */
    COULD_NOT_TELL("could not tell"),

    /** The trigger of the rule cannot hold together with membership in the state that the firing reads, so the write never meets a member. */
    SAFE("safe"),
}

/**
 * One answer: the rule [rule] makes the write [write] (an assignment of [field], or a deletion when [field] is null) against the gate that [refinement] declares.
 * [suspected] is true for a "could not tell" in which the tableau found that the firing can meet a member, so the checker suspects an error and has no witness.
 * [example] prints the state that the tableau found, and [search] is the witness search, or null when no search ran.
 */
data class GateFinding(
    val rule: String,
    val kind: GateKind,
    val refinement: String,
    val write: String,
    val field: String?,
    val answer: GateAnswer,
    val reason: String,
    val suspected: Boolean = false,
    val example: String? = null,
    val search: WitnessResult? = null,
    /** The inputs for which the rule meets a member, described as conditions, when the question could list them. */
    val refusedCases: RefusedCases? = null,
    /** The written record as the rule names the record, printed: the target of the assignment, or the record that the rule deletes. */
    val target: String = "",
    /** The books in which the tableau found that the firing meets a member, when the tableau found such books. */
    val state: Example? = null,
)
