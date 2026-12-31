package velle.validation

import velle.*
import velle.proof.GateQuestion
import velle.proof.GateVerdict

// ── V27: the deletion gate, `undeletable` (OQ37-R1/R9) ───────────────────
//
// `undeletable` scopes deletion permission to a state exactly as `frozen`
// scopes write permission: the prover is asked whether the deleting rule
// can reach a member of the state (DeleteScope.kt), and only a proof
// passes. The fix is to partition the deleter onto the deletable subset,
// so a refusal lands as data. A gate no rule could trip is dead machinery
// (A2).

internal fun Validator.checkUndeletable() {
    for ((refinementName, refinement) in model.refinements) {
        if (refinement.members.none { member -> member is UndeletableClause }) continue
        val base = model.baseOf(refinementName) ?: continue
        val gatedSites = model.deleteSites.filter { site -> site.shape == base }
        for (site in gatedSites) checkGatedDelete(site, refinementName)
        if (gatedSites.isEmpty() && model.deleteSites.isNotEmpty())
            diagnostics.add(Diagnostic("A2", "'$refinementName' declares `undeletable` but no rule deletes " +
                "'$base' — the gate refuses nothing (dead machinery)", advisory = true))
    }
}

/**
 * The delete at [site] of a record [refinementName] makes undeletable is an error when a sequence of acts from
 * empty books reaches a firing that deletes a member, and a notice when the prover finds such a firing in books that no
 * sequence it tried reaches. An engine that does not answer the gate question leaves the check to [deleteReaching].
 */
private fun Validator.checkGatedDelete(site: DeleteSite, refinementName: String) {
    val whatTheRuleDoes = "${deleteSiteLabel(site)}, but a member of '$refinementName' is undeletable"
    val several = deletesSeveral(site)
    val fix = if (several) "Filter the delete so it deletes only records outside '$refinementName', such as " +
        "'delete (${Printer.expr(site.stmt.target)} where not $refinementName)' (Reference §12)"
        else "Condition the rule so it deletes only records outside '$refinementName', such as " +
        "'not (${Printer.expr(site.stmt.target)} is $refinementName)', so a refused delete is kept as data " +
        "(Reference §8, \"Frozen fields\")"
    // the prover's gate question follows a delete of one record; a delete of a collection's records is judged here
    val gate = if (refinementName in model.shapes || several) GateVerdict.NotAsked
        else conditions.gateVerdict(GateQuestion(site.rule.name, refinementName, Printer.expr(site.stmt.target)))
    when (gate) {
        GateVerdict.NeverMeetsAMember -> return
        is GateVerdict.Reached -> diagnostics.add(Diagnostic("V27", "$whatTheRuleDoes, and ${stepsLeadInWords(gate.steps, "a firing that deletes a member")}. $fix"))
        is GateVerdict.NotReached -> diagnostics.add(Diagnostic.notice("V27", "$whatTheRuleDoes. ${notReachedInWords(gate.state, gate.limit, "the rule deletes a member", gate.untried)}"))
        GateVerdict.CouldNotTell -> diagnostics.add(Diagnostic.notice("V27", "$whatTheRuleDoes, and the compiler could not tell whether the rule deletes a " +
            "member, because the records it found for such a delete do not lead to one when the runtime runs the rule. The runtime stops a transaction that deletes a member (Reference §8)"))
        GateVerdict.NotAsked -> {
            val verdict = deleteReaching(site, refinementName)
            if (verdict.couldNotTell) {
                diagnostics.add(Diagnostic.notice("V27", "$whatTheRuleDoes, and the compiler could not tell whether the rule deletes a " +
                    "member, because ${verdict.notProvenInWords}. The runtime stops a transaction that deletes a member (Reference §8)"))
                return
            }
            val whyReached = deleteReachingInWords(verdict, refinementName) ?: return
            diagnostics.add(Diagnostic("V27", "$whatTheRuleDoes, and $whyReached. $fix"))
        }
    }
}
