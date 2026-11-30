package velle.validation

import velle.*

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

/** [write] to a field frozen by [refinementName] needs a condition excluding that refinement's members. */
private fun Validator.checkFrozenWrite(write: Write, refinementName: String, base: String) {
    // `amount = 0` and `this.amount = 0` write the rule's own record; `order.amount = 0` writes the record `order` names
    val written = if (write.target.segs.isEmpty()) PathExpr("this") else PathExpr(write.target.root, write.target.segs.dropLast(1))
    val verdict = ruleReaching(write.rule, written, refinementName)
    if (verdict.checkAddsNothing) return
    val whyReached = verdict.exampleInWords?.let { example -> "it can write one that is a member, for example when the rule fires for $example" }
        ?: "the compiler cannot prove it never writes one that is a member, because ${verdict.notProvenInWords}"
    diagnostics.add(Diagnostic("V5", "rule '${write.rule.name}' writes $base.${write.member.name}, frozen while a member of " +
        "'$refinementName', and $whyReached. Condition the rule so the record it writes is never in '$refinementName', " +
        "such as 'not (${Printer.expr(written)} is $refinementName)' (Reference §8, \"Frozen fields\")"))
}
