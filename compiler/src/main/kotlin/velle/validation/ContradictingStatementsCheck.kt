package velle.validation

import velle.Diagnostic
import velle.NeverDecl
import velle.Printer
import velle.RefAnd
import velle.RefExpr
import velle.RefName
import velle.RefNot
import velle.RefOr
import velle.RuleDecl
import velle.Validator
import velle.translation.Condition
import velle.translation.ConditionAnswer

// ── V39 and V40: statements that cannot both take effect ─────────────────
//
// A spec is inconsistent when two of its statements cannot both hold. V39 is a condition against itself: a
// refinement, or a rule's own condition, that no record can meet, so that everything written over it is dead.
// V40 is an act against the prohibitions over it: every record of the act meets one of them, so no request is
// ever accepted. A prohibition that turns some requests away is the logic its author wrote, and draws nothing.
// The solver is asked through V9, and only its answer that no record exists is an error. A spec that already
// has an error is not asked.

internal fun Validator.checkContradictingStatements() {
    // a spec another check refuses is not asked: its conditions may have no reading for the solver to give
    if (diagnostics.any { diagnostic -> !diagnostic.advisory }) return
    val emptyRefinements = model.refinements.keys.filter { name -> noRecordMeets(RefName(name)) }
    emptyRefinements.forEach { name -> diagnostics.add(Diagnostic("V39", emptyRefinementMessage(name))) }
    model.rules.values
        .filter { rule -> refinementsNamedIn(rule.condition).none { name -> name in emptyRefinements } }
        .filter { rule -> noRecordMeets(rule.condition) }
        .forEach { rule -> diagnostics.add(Diagnostic("V39", ruleNeverFiresMessage(rule))) }
    model.exposed.forEach { act -> checkSomeRequestIsAccepted(act) }
}

/** Whether the solver proves no record of any base shape of [condition] can meet it. */
private fun Validator.noRecordMeets(condition: RefExpr): Boolean {
    val bases = model.basesOfExpr(condition)
    if (bases.isEmpty()) return false
    return bases.all { base -> conditions.canAllHold(base, listOf(Condition.Membership(condition))) == ConditionAnswer.Proven }
}

/** The names [condition] is written over, the refinements among them. */
private fun refinementsNamedIn(condition: RefExpr): Set<String> = when (condition) {
    is RefName -> setOf(condition.name)
    is RefAnd -> refinementsNamedIn(condition.left) + refinementsNamedIn(condition.right)
    is RefOr -> refinementsNamedIn(condition.left) + refinementsNamedIn(condition.right)
    is RefNot -> refinementsNamedIn(condition.inner)
}

private fun Validator.basesInWords(condition: RefExpr): String = model.basesOfExpr(condition).sorted().joinToString(" or ")

private fun Validator.emptyRefinementMessage(name: String): String {
    val condition = model.refinements.getValue(name).expr
    val bases = basesInWords(RefName(name))
    return "no record can ever be a '$name': no $bases meets '${Printer.refExpr(condition)}', so nothing written over '$name' " +
        "ever takes effect; change its condition so that some $bases can meet it, or remove '$name'"
}

private fun Validator.ruleNeverFiresMessage(rule: RuleDecl): String {
    val bases = basesInWords(rule.condition)
    return "rule '${rule.name}' can never fire: no $bases meets its condition '${Printer.refExpr(rule.condition)}'; " +
        "change the condition so that some $bases can meet it, or remove the rule"
}

/**
 * V40 for one [act]: the prohibitions over it that are checked at its own commit, before any rule runs
 * ([Validator.doorNevers]), all read one state, so a record that meets none of them is a request they accept.
 */
private fun Validator.checkSomeRequestIsAccepted(act: String) {
    val checkedAtTheDoor = doorNevers.map { ordinal -> model.nevers[ordinal] }.filter { never -> act in model.basesOfExpr(never.target) }
    if (checkedAtTheDoor.isEmpty()) return
    val forbidden = checkedAtTheDoor.map { never -> Condition.Membership(never.target) }
    if (conditions.coverEvery(act, forbidden) != ConditionAnswer.Proven) return
    diagnostics.add(Diagnostic("V40", noRequestAcceptedMessage(act, checkedAtTheDoor)))
}

private fun noRequestAcceptedMessage(act: String, prohibitions: List<NeverDecl>): String {
    val forbidden = prohibitions.joinToString(" or ") { never -> "(${Printer.prohibitionBody(never)})" }
    val whichToChange = if (prohibitions.size == 1) "change it" else "change one of them"
    val meetsNone = when (prohibitions.size) {
        1 -> "does not meet it"
        2 -> "meets neither"
        else -> "meets none of them"
    }
    val eachForbidden = if (prohibitions.size == 1) "which the spec forbids" else "each of which the spec forbids"
    return "no '$act' can ever be accepted: every $act meets $forbidden, $eachForbidden; $whichToChange so that some $act $meetsNone"
}
