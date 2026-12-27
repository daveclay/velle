package velle.validation

import velle.*
import velle.translation.FiringMoment

// ── V10: a rule without a request that assigns what a constraint reads ──
//
// A `never` over stored records is a limit the rules work within (Reference
// §21). A rule that a request sets off and that assigns a field the `never`
// reads is not asked to keep the constraint unaided: the runtime checks the
// constraint where the transaction closes and turns the request away. A rule
// that fires without a request has no request to turn away, so the solver is
// asked whether the rule applies to a record the constraint forbids its
// assignment for (NeverProofs.kt). A refusal, over transient acts only, asks
// nothing of the rules: it binds its request when the request arrives.
//
// A rule whose firing leaves a record in the forbidden state keeps the
// constraint when another rule, fired by that commit inside the same
// transaction, always takes the record out again (NeverProofs.kt, "kept where
// the transaction closes").

internal fun Validator.checkNevers() {
    // a write and a read each name the base shape whose records hold the field (Reference §9)
    val written = writes.map { write -> write.owner to write.member.name }.toSet()
    for (never in model.nevers) checkWritersWithoutARequest(never, written)
}

/** [written]: every field some rule assigns, by the base shape written. */
private fun Validator.checkWritersWithoutARequest(never: NeverDecl, written: Set<Pair<String, String>>) {
    if (model.isOverRequestsOnly(never)) return
    val reads = ReadSummary()
    collectComposite(never.target, reads)
    (reads.fields intersect written).forEach { (shape, field) -> checkFirstWriterWithoutARequest(never, shape, field) }
}

/** Reports the first rule that assigns [shape].[field] without a request and is not shown to keep [never]. */
private fun Validator.checkFirstWriterWithoutARequest(never: NeverDecl, shape: String, field: String) {
    val writersWithoutARequest = writes
        .filter { write -> write.owner == shape && write.member.name == field }
        .map { write -> write.rule }
        .distinct()
        .filter { writer -> firesWithoutARequest(writer) }
    for (writer in writersWithoutARequest) {
        val whatTheRuleDoes = "rule '${writer.name}' assigns '$shape.$field' ${whenTheRuleFiresWithoutARequest(writer)}"
        when (askTheProver("V10", whatTheRuleDoes, writer, never, ::problemInWords)) {
            ProverOutcome.KEPT -> continue
            ProverOutcome.REPORTED -> return
            ProverOutcome.LEFT_TO_THE_CHECK -> {}
        }
        val verdict = keepsTheConstraint(writer, never, FiringMoment.NO_CALLER)
        if (verdict.keeps || keptWhereTheTransactionCloses(writer, never)) continue
        reportFiringWithoutARequest("V10", whatTheRuleDoes, writer, never, verdict, ::problemInWords)
        return
    }
}
