package velle.validation

import velle.*

// ── V15: a rule on a part that writes after the act is accepted ──────────
//
// A rule on a part that runs `after commit` or on a schedule fires once for each part, each firing a transaction of
// its own, in an order the act does not state. Two parts that name one record and set a field of it to different
// values leave the value of whichever ran last, and the act has been accepted by then, so nothing can be refused
// (Reference §6, "When two parts of an act change the same record"). Inside the act's own transaction the running
// system refuses such an act.

/** Refuses each write of a rule on a part that runs outside the act's transaction and sets a field of a record two parts can name. */
internal fun Validator.checkPartsWritingLater() {
    for (write in writes) {
        if (!runsOutsideTheAct(write.rule) || writesItsOwnSubject(write) || !setsAValueOfItsOwn(write)) continue
        val part = model.basesOfExpr(write.rule.condition).sorted().firstOrNull { shape -> twoCanName(shape, write) } ?: continue
        diagnostics.add(Diagnostic("V15", "rule '${write.rule.name}' sets '${write.owner}.${write.member.name}' once for each '$part' " +
            "an act carries, and runs after the act is accepted. Two of them can name one '${write.owner}', and then the value " +
            "of whichever ran last stays and the other is lost. Let the rule run in the act's own transaction, 'when " +
            "${conditionAsWritten(write.rule.condition)}' with no 'after commit' and no schedule, where an act that sets two different values is refused, " +
            "or declare a key on '$part' that keeps two of them from naming one '${write.owner}' (Reference §6)"))
    }
}

private fun runsOutsideTheAct(rule: RuleDecl): Boolean =
    rule.preposition == "after" || rule.triggers.any { trigger -> trigger != "commit" }

/** Whether two firings of [write]'s rule can set different values: not a step from the field's own value, which V8 judges, and not a constant. */
private fun Validator.setsAValueOfItsOwn(write: Write): Boolean {
    val scope = subjectScope(write.rule) ?: return false
    val reads = ReadSummary().also { summary -> model.collectExpr(write.value, scope, summary, ruleAliases(write.rule)) }
    val readsNothing = reads.touchedShapes().isEmpty() && !reads.readsTime && !reads.opaque
    return !readsNothing && (write.owner to write.member.name) !in reads.fields
}

/** Whether two records of [shape] that arrive in one act can name the record [write] writes. */
private fun Validator.twoCanName(shape: String, write: Write): Boolean =
    model.exposed.any { act -> arrivesMoreThanOnce(act, shape) && !keptApartByAKey(act, shape, write) }

/** Whether a key of [shape] says that no two parts of one [act] point at one record through the field [write] goes through. */
private fun Validator.keptApartByAKey(act: String, shape: String, write: Write): Boolean {
    val namingField = fieldNaming(write) ?: return false
    val backReferences = model.closures[act].orEmpty().filter { edge -> !edge.byValue && shape in model.basesOf(edge.partShape) }.map { edge -> edge.backRef }
    return model.keysOf(shape).any { key -> namingField in key.fields && (key.fields - namingField).all { field -> field in backReferences } }
}

/** The part's own field that names the record written, `item` in `item.quantity = ...`; null when the record is further away. */
private fun fieldNaming(write: Write): String? {
    val names = (listOf(write.target.root) + write.target.segs.map { segment -> segment.name }).let { path -> if (path.first() == "this") path.drop(1) else path }
    return if (names.size == 2 && !write.fanOut) names.first() else null
}
