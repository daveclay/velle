package velle.validation

import velle.*
import velle.proof.GateQuestion
import velle.proof.GateVerdict

// ── V5: freeze disjointness ──────────────────────────────────────────────

internal fun Validator.checkFreezes() {
    for ((refinementName, refinement) in model.refinements) {
        val frozen = refinement.members.filterIsInstance<FrozenClause>().singleOrNull() ?: continue
        val base = model.baseOf(refinementName) ?: continue
        val frozenFields = frozen.fields.ifEmpty {
            model.shapes[base]?.members?.filterIsInstance<StoredProp>()?.map { field -> field.name } ?: emptyList()
        }
        writes.filter { write -> write.owner == base && write.member.name in frozenFields }
            .forEach { write -> checkFrozenWrite(write, refinementName, base) }
    }
}

/**
 * [write] to a field frozen by [refinementName] is an error when a sequence of requests from empty books reaches a
 * firing that writes a member, and a notice when the prover finds such a firing in books that no sequence it tried
 * reaches. An engine that does not answer the gate question leaves the check to [ruleReaching].
 */
private fun Validator.checkFrozenWrite(write: Write, refinementName: String, base: String) {
    // `amount = 0` and `this.amount = 0` write the rule's own record; `order.amount = 0` writes the record `order` names
    val written = if (write.target.segs.isEmpty()) PathExpr("this") else PathExpr(write.target.root, write.target.segs.dropLast(1))
    val whatTheRuleDoes = "rule '${write.rule.name}' writes $base.${write.member.name}, frozen while a member of '$refinementName'"
    val fix = "Condition the rule so the record it writes is never in '$refinementName', such as " +
        "'not (${Printer.expr(written)} is $refinementName)' (Reference §8, \"Frozen fields\")"
    when (val gate = conditions.gateVerdict(GateQuestion(write.rule.name, refinementName, Printer.expr(write.target)))) {
        GateVerdict.NeverMeetsAMember -> return
        is GateVerdict.Reached -> diagnostics.add(Diagnostic("V5", "$whatTheRuleDoes, and ${stepsLeadInWords(gate.steps, "a firing that writes one that is a member")}. $fix"))
        is GateVerdict.NotReached -> diagnostics.add(Diagnostic.notice("V5", "$whatTheRuleDoes. ${notReachedInWords(gate.state, gate.limit, "the rule writes one that is a member", gate.untried)}"))
        GateVerdict.CouldNotTell -> diagnostics.add(Diagnostic.notice("V5", "$whatTheRuleDoes, and the compiler could not tell whether the rule writes one that " +
            "is a member, because the records it found for such a write do not lead to one when the runtime runs the rule. The runtime stops a transaction that writes a member (Reference §8)"))
        GateVerdict.NotAsked -> checkFrozenWriteByConditions(write, written, whatTheRuleDoes, fix, refinementName)
    }
}

private fun Validator.checkFrozenWriteByConditions(write: Write, written: PathExpr, whatTheRuleDoes: String, fix: String, refinementName: String) {
    val verdict = ruleReaching(write.rule, written, refinementName)
    if (verdict.checkAddsNothing) return
    if (verdict.couldNotTell) {
        diagnostics.add(Diagnostic.notice("V5", "$whatTheRuleDoes, and the compiler could not tell whether the rule writes one that " +
            "is a member, because ${verdict.notProvenInWords}. The runtime stops a transaction that writes a member (Reference §8)"))
        return
    }
    val whyReached = verdict.exampleInWords?.let { example -> "it can write one that is a member, for example when the rule fires for $example" }
        ?: "the compiler cannot prove it never writes one that is a member, because ${verdict.notProvenInWords}"
    diagnostics.add(Diagnostic("V5", "$whatTheRuleDoes, and $whyReached. $fix"))
}
