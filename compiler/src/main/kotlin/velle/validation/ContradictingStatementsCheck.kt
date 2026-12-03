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
import velle.translation.AnswerInWords
import velle.translation.Condition
import velle.translation.ConditionAnswer
import velle.translation.NotProvenReason

// ── V39 and V40: statements that cannot both take effect ─────────────────
//
// A spec is inconsistent when two of its statements cannot both hold. V39 is a condition against itself: a
// refinement, or a rule's own condition, that no record can meet, so that everything written over it is dead.
// V40 is an act against the prohibitions over it: every record of the act meets one of them, so no request is
// ever accepted. A prohibition that turns some requests away is the logic its author wrote, and draws nothing.
// The solver is asked through V9, and only its answer that no record exists is an error. Where it neither
// proves that nor shows a record, the compiler says so in a note and the spec compiles. A spec that already
// has an error is not asked.

internal fun Validator.checkContradictingStatements() {
    // a spec another check refuses is not asked: its conditions may have no reading for the solver to give
    if (diagnostics.any { diagnostic -> !diagnostic.advisory }) return
    val refinementsReported = model.refinements.keys.filter { name -> reportRefinementNoRecordMeets(name) }
    model.rules.values
        .filter { rule -> refinementsNamedIn(rule.condition).none { name -> name in refinementsReported } }
        .forEach { rule -> reportRuleThatNeverFires(rule) }
    model.exposed.forEach { act -> checkSomeRequestIsAccepted(act) }
}

/** What the solver said of whether any record can meet a condition. */
private sealed interface WhetherARecordMeets {
    /** The solver proved that no record of any base shape meets it. */
    data object NoRecordDoes : WhetherARecordMeets

    /** A record was shown to meet it, or there is nothing for the check to say. */
    data object NothingToReport : WhetherARecordMeets

    /** No record was shown to meet it and the solver did not prove that none does, for [reason]. */
    data class CouldNotTell(val reason: NotProvenReason) : WhetherARecordMeets
}

private fun Validator.whetherARecordMeets(condition: RefExpr): WhetherARecordMeets {
    val answers = model.basesOfExpr(condition).map { base -> conditions.canAllHold(base, listOf(Condition.Membership(condition))) }
    if (answers.isEmpty() || answers.any { answer -> answer is ConditionAnswer.ShownWrong }) return WhetherARecordMeets.NothingToReport
    if (answers.all { answer -> answer == ConditionAnswer.Proven }) return WhetherARecordMeets.NoRecordDoes
    return reasonToSay(answers)?.let { reason -> WhetherARecordMeets.CouldNotTell(reason) } ?: WhetherARecordMeets.NothingToReport
}

/**
 * Why the first of [answers] that is no proof could not be settled; null when each is a fault in Velle, which is
 * reported on its own and stops the spec compiling.
 */
private fun reasonToSay(answers: List<ConditionAnswer>): NotProvenReason? =
    answers.filterIsInstance<ConditionAnswer.NotProven>().map { answer -> answer.reason }.firstOrNull { reason -> reason !is NotProvenReason.FaultInVelle }

/** Adds the note that the compiler could not tell [whether], and keeps [reason] for a test to count by. */
private fun Validator.addCouldNotTellNote(code: String, whether: String, reason: NotProvenReason) {
    reasonsV39AndV40CouldNotTell.add(reason)
    diagnostics.add(Diagnostic.note(code, "the compiler could not tell whether $whether, because ${AnswerInWords.notProven(reason)}"))
}

/** Reports the refinement [name] when no record can be in it or the compiler cannot tell; true when it said either. */
private fun Validator.reportRefinementNoRecordMeets(name: String): Boolean {
    when (val found = whetherARecordMeets(RefName(name))) {
        WhetherARecordMeets.NothingToReport -> return false
        WhetherARecordMeets.NoRecordDoes -> diagnostics.add(Diagnostic("V39", emptyRefinementMessage(name)))
        is WhetherARecordMeets.CouldNotTell -> addCouldNotTellNote("V39", "any record can be a '$name'", found.reason)
    }
    return true
}

private fun Validator.reportRuleThatNeverFires(rule: RuleDecl) {
    when (val found = whetherARecordMeets(rule.condition)) {
        WhetherARecordMeets.NothingToReport -> return
        WhetherARecordMeets.NoRecordDoes -> diagnostics.add(Diagnostic("V39", ruleNeverFiresMessage(rule)))
        is WhetherARecordMeets.CouldNotTell -> addCouldNotTellNote("V39", "rule '${rule.name}' can ever fire", found.reason)
    }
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
    val everyRecordForbidden = conditions.coverEvery(act, forbidden)
    if (everyRecordForbidden == ConditionAnswer.Proven) return run { diagnostics.add(Diagnostic("V40", noRequestAcceptedMessage(act, checkedAtTheDoor))) }
    val reason = reasonToSay(listOf(everyRecordForbidden)) ?: return
    addCouldNotTellNote("V40", "any '$act' can ever be accepted", reason)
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
