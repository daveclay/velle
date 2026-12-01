package velle.validation

import velle.*

// ── V10: a guarantee the rules keep ──────────────────────────────────────
//
// A `never` over stored records that reads a field a rule assigns is a
// guarantee: each rule assigning such a field must keep it, which the solver is
// asked of the rule's body (NeverProofs.kt). A refusal, over a transient act,
// that reads such a field is refused outright: it is answered at the request.
//
// A guarantee is judged where the transaction closes (NeverProofs.kt, "kept
// where the transaction closes"): a rule whose firing leaves a record in the
// forbidden state keeps it when another rule, fired by that commit inside the
// same transaction, always takes the record out again.

internal fun Validator.checkNevers() {
    // a write and a read each name the base shape whose records hold the field (Reference §9)
    val written = writes.map { write -> write.owner to write.member.name }.toSet()
    for (never in model.nevers) checkNeverReadsNoAssignedField(never, written)
}

/** [written]: every field some rule assigns, by the base shape written. */
private fun Validator.checkNeverReadsNoAssignedField(never: NeverDecl, written: Set<Pair<String, String>>) {
    // a refusal's `is held` is answered when the request's commit ends, with the references its
    // rules moved in place (evaluation.md, "The door's moment"), so those reads ask no proof of the rules
    val bases = model.basesOfExpr(never.target)
    val isRefusal = bases.all { base -> base in model.transients }
    val reads = ReadSummary(includesHeldReads = !isRefusal)
    collectComposite(never.target, reads)
    (reads.fields intersect written).forEach { (shape, field) ->
        val writers = writes.filter { write -> (write.owner to write.member.name) == (shape to field) }.map { write -> write.rule }.distinct()
        if (isRefusal) {
            diagnostics.add(Diagnostic("V10", refusalReadsAssignedField(bases, shape, field, writers.first().name)))
            return@forEach
        }
        val unkept = writers.firstNotNullOfOrNull { writer ->
            keepsTheProhibition(writer, never).takeUnless { verdict -> verdict.keeps || keptWhereTheTransactionCloses(writer, never) }?.let { verdict -> writer to verdict }
        } ?: return@forEach
        diagnostics.add(Diagnostic("V10", guaranteeNotKept(never, shape, field, unkept.first, unkept.second)))
    }
}

/** A `never` over transient acts only is a refusal: it binds the caller, not the rules (Reference §21). */
private fun refusalReadsAssignedField(requests: Set<String>, shape: String, field: String, writer: String): String {
    val requestNames = requests.sorted().joinToString(" or ") { request -> "'$request'" }
    return "a 'never' over the request $requestNames reads '$shape.$field', which rule '$writer' assigns, and " +
        "the compiler cannot yet check a refusal that reads a field a rule assigns. Read a field no rule " +
        "assigns, or derive '$field' from the records the rule writes; a refusal that reads records the " +
        "request's own rules create is checked after those rules run, so it sees them (Reference §21)"
}

private fun guaranteeNotKept(never: NeverDecl, shape: String, field: String, writer: RuleDecl, verdict: velle.translation.ProverVerdict): String {
    val fix = if (verdict.shownWrong) "change what rule '${writer.name}' writes so the prohibition still holds after it, or condition the rule so it does not fire then"
        else "condition rule '${writer.name}' so the compiler can see the prohibition still holds after it, read a field no rule assigns, or derive '$field' from the records the rule writes"
    return "the '${never.keyword}' (${Printer.prohibitionBody(never)}) reads '$shape.$field', which rule '${writer.name}' assigns, so it is a " +
        "guarantee the rules must keep, and rule '${writer.name}' ${whyNotKept(verdict)}; $fix (Reference §21)"
}
