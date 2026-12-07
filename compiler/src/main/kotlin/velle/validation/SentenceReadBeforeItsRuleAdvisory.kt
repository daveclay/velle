package velle.validation

import velle.*

// ── A11 (advisory): a sentence about a stored record, written over a request (Reference §21) ──
//
// A `never` over a request is read when the request arrives, before any rule
// of the request runs. A sentence written that way may be meant for the
// record as the request leaves it. Three facts together mark the likely
// mistake:
//
//  - the condition reads nothing of the request but the records the request
//    points at;
//  - a rule of that request assigns a field the condition reads;
//  - the rule could fire and keep the sentence if the sentence were read
//    where the transaction closes, so both readings are consistent.
//
// `never (Withdraw where account.frozen)` beside a rule that lowers the
// balance fails the second fact. `never (CloseAccount where account.status ==
// "closed")` beside the rule that closes the account fails the third: read
// after the rule, the sentence would forbid every request.

internal fun Validator.checkSentencesReadBeforeTheirRule() {
    // a spec another check refuses is not asked: its conditions may have no reading for the solver to give
    if (diagnostics.any { diagnostic -> !diagnostic.advisory }) return
    for (never in model.nevers.filter { never -> isASentenceOverARequestOnly(never) }) {
        val assignment = assignmentTheSentenceIsReadBefore(never) ?: continue
        diagnostics.add(Diagnostic("A11", sentenceReadBeforeItsRule(never, assignment), advisory = true))
    }
}

private fun Validator.isASentenceOverARequestOnly(never: NeverDecl): Boolean =
    model.isOverRequestsOnly(never) && model.basesOfExpr(never.target).isNotEmpty() && !never.fromActorClause && never.keyDeclaration == null

/** The first assignment by a rule of the request to a field [never] reads, when the three facts hold; null otherwise. */
private fun Validator.assignmentTheSentenceIsReadBefore(never: NeverDecl): Write? {
    val reads = model.summaryOfRefExpr(never.target)
    if (reads.opaque || reads.readsTime) return null
    val requests = model.basesOfExpr(never.target)
    if (!readsOnlyTheRecordsTheRequestPointsAt(reads, requests)) return null
    val fieldsRead = reads.fields + reads.collFields
    return writes
        .filter { write -> (write.owner to write.member.name) in fieldsRead && isARuleOf(write.rule, requests) }
        .firstOrNull { write -> canFireAndKeepWhenReadAtTheClose(write.rule, never) }
}

/** Whether every field of the request that [reads] names is a reference to another record, and never a value of the request's own. */
private fun Validator.readsOnlyTheRecordsTheRequestPointsAt(reads: ReadSummary, requests: Set<String>): Boolean =
    reads.fields.filter { (shape, _) -> shape in requests }.all { (shape, field) -> isAReference(shape, field) }

private fun Validator.isAReference(shape: String, field: String): Boolean =
    model.shapes[shape]?.members?.filterIsInstance<StoredProp>()?.firstOrNull { member -> member.name == field }?.type is RelType

/** Whether [rule] fires for one of [requests] itself, inside the request's transaction. */
private fun Validator.isARuleOf(rule: RuleDecl, requests: Set<String>): Boolean =
    firingMomentOf(rule) == velle.translation.FiringMoment.ANY && model.basesOfExpr(rule.condition).any { base -> base in requests }

private fun Validator.sentenceReadBeforeItsRule(never: NeverDecl, assignment: Write): String {
    val request = model.basesOfExpr(never.target).joinToString(" or ")
    val article = if (request.first().lowercaseChar() in "aeiou") "an" else "a"
    val record = assignment.owner
    return "the '${never.keyword}' (${Printer.prohibitionBody(never)}) is read when $article $request arrives, before rule " +
        "'${assignment.rule.name}' assigns '$record.${assignment.member.name}'. The sentence turns away $article $request that finds " +
        "the $record in that state, and does not stop $article $request that leaves the $record in that state. If the sentence " +
        "is about the $record once the $request is handled, write the sentence over '$record' (Reference §21)"
}
