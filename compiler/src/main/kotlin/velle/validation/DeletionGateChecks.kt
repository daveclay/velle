package velle.validation

import velle.*

// ── V27: the deletion gate, `undeletable` (OQ37-R1/R9) ───────────────────
//
// `undeletable` scopes deletion permission to a state exactly as `frozen`
// scopes write permission: the solver is asked whether the deleting rule
// can reach a member of the state (DeleteScope.kt), and only a proof
// passes. The fix is to partition the deleter onto the deletable subset,
// so a refusal lands as data. A gate no rule could trip is dead machinery
// (A2).

internal fun Validator.checkUndeletable() {
    for ((refinementName, refinement) in model.refinements) {
        if (refinement.members.none { member -> member is UndeletableClause }) continue
        val base = model.baseOf(refinementName) ?: continue
        val gatedSites = model.deleteSites.filter { site -> site.shape == base }
        for (site in gatedSites) {
            val whyReached = deleteReachingInWords(deleteReaching(site, refinementName), refinementName) ?: continue
            diagnostics.add(Diagnostic("V27", "${deleteSiteLabel(site)}, and a member of '$refinementName' is undeletable, " +
                "and $whyReached. Condition the rule so it deletes only records outside '$refinementName', " +
                "such as 'not ($refinementName)' or the opposite of what '$refinementName' requires, so a refused " +
                "delete is kept as data (Reference §8, \"Frozen fields\")"))
        }
        if (gatedSites.isEmpty() && model.deleteSites.isNotEmpty())
            diagnostics.add(Diagnostic("A2", "'$refinementName' declares `undeletable` but no rule deletes " +
                "'$base' — the gate refuses nothing (dead machinery)", advisory = true))
    }
}
