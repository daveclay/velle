package velle.validation

import velle.*
import velle.translation.FiringMoment

// ── V10: a rule with nobody asking that assigns what a prohibition reads ──
//
// A `never` over stored records is a limit the rules work within (Reference
// §21). A rule that a request sets off and that assigns a field the `never`
// reads is not asked to keep the prohibition unaided: the runtime checks the
// prohibition where the transaction closes and turns the request away. A rule
// that fires with nobody asking has no request to turn away, so the solver is
// asked whether the rule applies to a record the prohibition forbids its
// assignment for (NeverProofs.kt). A refusal, over transient acts only, asks
// nothing of the rules: it binds its request when the request arrives.
//
// A rule whose firing leaves a record in the forbidden state keeps the
// prohibition when another rule, fired by that commit inside the same
// transaction, always takes the record out again (NeverProofs.kt, "kept where
// the transaction closes").

internal fun Validator.checkNevers() {
    // a write and a read each name the base shape whose records hold the field (Reference §9)
    val written = writes.map { write -> write.owner to write.member.name }.toSet()
    for (never in model.nevers) checkWritersWithNobodyAsking(never, written)
}

/** [written]: every field some rule assigns, by the base shape written. */
private fun Validator.checkWritersWithNobodyAsking(never: NeverDecl, written: Set<Pair<String, String>>) {
    if (model.isOverRequestsOnly(never)) return
    val reads = ReadSummary()
    collectComposite(never.target, reads)
    (reads.fields intersect written).forEach { (shape, field) -> checkFirstWriterWithNobodyAsking(never, shape, field) }
}

/** Reports the first rule that assigns [shape].[field] with nobody asking and is not shown to keep [never]. */
private fun Validator.checkFirstWriterWithNobodyAsking(never: NeverDecl, shape: String, field: String) {
    val writersWithNobodyAsking = writes
        .filter { write -> write.owner == shape && write.member.name == field }
        .map { write -> write.rule }
        .distinct()
        .filter { writer -> firesWithNobodyAsking(writer) }
    for (writer in writersWithNobodyAsking) {
        val verdict = keepsTheProhibition(writer, never, FiringMoment.NO_CALLER)
        if (verdict.keeps || keptWhereTheTransactionCloses(writer, never)) continue
        val whatTheRuleDoes = "rule '${writer.name}' assigns '$shape.$field' ${momentWithNobodyAsking(writer)} with nobody asking"
        reportFiringWithNobodyAsking("V10", whatTheRuleDoes, writer, never, verdict, ::problemInWords)
        return
    }
}
