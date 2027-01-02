package velle.validation

import velle.*

// ── V42: one sentence over an act and a stored shape together (Reference §21) ──
//
// A sentence over an act is read when the act arrives, before any rule
// runs. A sentence over a stored shape is read where the transaction closes.
// A sentence over a shape that an act and a stored shape both take with `is`
// does not say which reading its author means. The two readings agree when no
// rule changes what the sentence reads, and the sentence is accepted then. An
// act's own values are never among what a rule changes.

internal fun Validator.checkSentencesOverAnActAndAStoredShape() {
    for (never in model.nevers) {
        // a refinement or a union over an act and a stored shape is refused by V17, so the sentence names the shared shape itself
        val condition = (never.target as? RefName)?.takeIf { target -> target.name in model.sharedShapes }?.where ?: continue
        val (acts, storedShapes) = model.basesOfExpr(never.target).sorted().partition { base -> base in model.transients }
        if (storedShapes.isEmpty() || acts.none { act -> aRuleChangesWhatIsRead(condition, act) }) continue
        diagnostics.add(Diagnostic("V42", sentenceOverAnActAndAStoredShape(never, acts, storedShapes)))
    }
}

/** Whether a rule that can run inside [act]'s transaction changes something [condition] reads of [act], the act's own values aside. */
private fun Validator.aRuleChangesWhatIsRead(condition: Expr, act: String): Boolean {
    val reads = ReadSummary().also { summary -> model.collectExpr(condition, act, summary) }
    reads.fields.removeAll { (shape, _) -> shape == act }
    return !readsNothingChangedInsideTheTransactionOf(setOf(act), reads)
}

private fun Validator.sentenceOverAnActAndAStoredShape(never: NeverDecl, acts: List<String>, storedShapes: List<String>): String {
    val theActs = quotedAndJoined(acts)
    val theStoredShapes = quotedAndJoined(storedShapes)
    val actsInWords = if (acts.size == 1) model.transientKind(acts.single()) else "acts"
    val storedShapesInWords = if (storedShapes.size == 1) "stored shape" else "stored shapes"
    val oneSentenceEach = (acts + storedShapes).mapIndexed { index, shape -> if (index == 0) "one sentence over '$shape'" else "one over '$shape'" }
    return "the '${never.keyword}' (${Printer.constraintBody(never)}) is over $actsInWords $theActs and $storedShapesInWords $theStoredShapes " +
        "together, and a rule changes something the sentence reads. Over $theActs the sentence would be read when the act arrives, " +
        "before any rule runs, and over $theStoredShapes where the transaction closes, after the rules have run, so the sentence " +
        "does not say which is meant. Write ${joinedByAnd(oneSentenceEach)} (Reference §21)"
}

private fun quotedAndJoined(names: List<String>): String = joinedByAnd(names.map { name -> "'$name'" })

private fun joinedByAnd(parts: List<String>): String =
    if (parts.size < 2) parts.joinToString() else parts.dropLast(1).joinToString(", ") + " and " + parts.last()
