package velle.validation

import velle.*
import velle.translation.FiringMoment

// ── V26 and V29: what joins a `never`'s inductive proof ──────────────────
//
// A constraint holds after every commit only if every kind of
// state change keeps it. V26 adds the deleters (OQ37); V29 adds the
// firings with no caller. A refusal, a constraint over a transient act
// (Reference §21), binds the caller at the request and nothing afterwards:
// no act instance exists at a tick or behind the after-commit boundary for
// the firing to leave in the forbidden state, so neither check reads it.

/** The base shape [never] forbids records of, null when it has none. */
private fun Validator.forbiddenBase(never: NeverDecl): String? = model.baseOfExpr(never.target)

/** Whether [never] is a refusal: a constraint over a transient act. */
internal fun Validator.isRefusal(never: NeverDecl): Boolean =
    forbiddenBase(never)?.let { base -> base in model.transients } == true

/** The base shapes [summary] reads. */
private fun Validator.consultedBases(summary: ReadSummary): Set<String> =
    summary.touchedShapes().mapNotNull { shape -> model.baseOf(shape) }.toSet()

// V26 — deleters join every invariant's inductive proof (OQ37): deleting
// an instance of the `never`'s own base only shrinks the forbidden set;
// deleting an instance of any other shape the predicate consults can flip
// membership either way, so the solver is asked whether the deleting rule's
// firing keeps the constraint (NeverProofs.kt).
internal fun Validator.checkNeverDeleters() {
    if (model.deleteSites.isEmpty()) return
    for (never in model.nevers) {
        if (isRefusal(never)) continue
        val summary = model.summaryOfRefExpr(never.target)
        val consultedOtherBases = consultedBases(summary) - setOfNotNull(forbiddenBase(never))
        for (site in model.deleteSites) {
            if (site.shape !in consultedOtherBases && !summary.opaque) continue
            // a delete that a request sets off works within the constraint: the runtime turns the request away
            if (!firesWithoutARequest(site.rule)) continue
            val whatTheRuleDoes = "${deleteSiteLabel(site)} ${whenTheRuleFiresWithoutARequest(site.rule)}"
            if (askTheProver("V26", whatTheRuleDoes, site.rule, never) { rule, constraint -> fieldsLeftOpenInWords(rule, constraint) } != ProverOutcome.LEFT_TO_THE_CHECK) continue
            val verdict = keepsTheConstraint(site.rule, never, FiringMoment.NO_CALLER)
            reportFiringWithoutARequest("V26", whatTheRuleDoes, site.rule, never, verdict) { rule, constraint -> fieldsLeftOpenInWords(rule, constraint) }
        }
    }
}

// V29 — a firing with no caller joins every constraint's inductive proof.
// A rule on a schedule, or behind the `after commit` boundary, fires in a
// transaction of its own without a request: a constraint that rejects
// the firing has no caller to answer, the rule's guard never disarms, and
// the same subject is refused at every tick. The spec instructs and
// forbids the same record. A record the firing creates whose shape the
// constraint consults (its own base included: creation can grow the
// forbidden set, where deletion only shrinks it, V26) is the case, and the
// solver is asked whether the firing without a request keeps the
// constraint (NeverProofs.kt). A commit-triggered rule is not here: its
// rejection answers the act that triggered it, and the caller is told
// (Reference §21).
internal fun Validator.checkUncalledCreations() {
    for (never in model.nevers) {
        if (isRefusal(never)) continue
        val summary = model.summaryOfRefExpr(never.target)
        val consultedBasesWithOwn = consultedBases(summary) + setOfNotNull(forbiddenBase(never))
        for (rule in model.rules.values) checkUncalledCreationsOf(rule, never, consultedBasesWithOwn, summary.opaque)
    }
}

/** V29 for one [rule]: each record it creates without a request whose base [never] reads. */
private fun Validator.checkUncalledCreationsOf(rule: RuleDecl, never: NeverDecl, consultedBases: Set<String>, readsOpaquely: Boolean) {
    if (!firesWithoutARequest(rule)) return
    // a limit of one record the rule keeps by how it is written, which the solver cannot show (OneRecordLimitCreation.kt)
    if (creatingRuleKeepsOneMemberLimit(rule, never)) return
    for (creation in rule.body.statements().filterIsInstance<Creation>()) {
        val createdBase = model.baseOf(creation.shape) ?: creation.shape
        if (createdBase !in consultedBases && !readsOpaquely) continue
        val whatTheRuleDoes = "rule '${rule.name}' creates a '${creation.shape}' ${whenTheRuleFiresWithoutARequest(rule)}"
        if (askTheProver("V29", whatTheRuleDoes, rule, never) != ProverOutcome.LEFT_TO_THE_CHECK) continue
        val verdict = keepsTheConstraint(rule, never, FiringMoment.NO_CALLER)
        reportFiringWithoutARequest("V29", whatTheRuleDoes, rule, never, verdict)
    }
}
