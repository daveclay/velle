package velle.validation

import velle.*

// ── V1 (+ coarse V15): one writer per field per commit ───────────────────

internal fun Validator.checkOneWriter() {
    val writesByField = writes.filter { it.member.stored }.groupBy { it.owner to it.member.name }
    for ((field, fieldWrites) in writesByField) checkWritersOfField(field, fieldWrites)
    checkSiblingReadWrite()
}

/** Checks every pair of [fieldWrites], each once, in the order they were written. */
private fun Validator.checkWritersOfField(field: Pair<String, String>, fieldWrites: List<Write>) {
    for (firstIndex in fieldWrites.indices) for (secondIndex in firstIndex + 1 until fieldWrites.size)
        checkWriterPair(field, fieldWrites[firstIndex], fieldWrites[secondIndex])
}

private fun Validator.checkWriterPair(field: Pair<String, String>, first: Write, second: Write) {
    val (owner, fieldName) = field
    if (first.rule === second.rule) {
        diagnostics.add(Diagnostic("V1", "rule '${first.rule.name}' assigns $owner.$fieldName twice in one body"))
        return
    }
    if (aliasDischarged(first, second)) return
    val together = firingTogether(first.rule, second.rule)
    if (together is FiringTogether.Asked && together.verdict.couldNotTell) {
        diagnostics.add(Diagnostic.notice("V1", "rules '${first.rule.name}' and '${second.rule.name}' both assign " +
            "$owner.$fieldName, and the compiler could not tell whether they fire for the same record at one commit, because " +
            "${together.verdict.notProvenInWords}. If they do, the second write replaces the first (Reference §12)"))
        return
    }
    val whyTogether = firingTogetherInWords(together) ?: return
    diagnostics.add(Diagnostic("V1", "rules '${first.rule.name}' and '${second.rule.name}' both assign " +
        "$owner.$fieldName, and $whyTogether. Give the two rules conditions that exclude each other, " +
        "such as 'P' for one and 'not P' for the other, or assign $owner.$fieldName in one rule (Reference §12)"))
}

/**
 * The instance-aliasing discharge (OQ16's PromoteBuyer/PromoteReferrer
 * case): two writers of one field whose target routes differ by exactly
 * one to-one self-hop write provably different instances when a spendable
 * `never` forbids the hop pointing back at its own instance — the routes
 * share a prefix, so the two targets coincide exactly when `x.hop == x`,
 * the forbidden configuration.
 */
private fun Validator.aliasDischarged(first: Write, second: Write): Boolean {
    if (first.fanOut || second.fanOut) return false
    if (model.baseOfExpr(first.rule.condition) != model.baseOfExpr(second.rule.condition)) return false
    val longerRoute = longerRouteByOneHop(targetRoute(first), targetRoute(second)) ?: return false
    val hop = longerRoute.last()
    val hopMember = model.membersOf(first.owner)[hop] ?: return false
    if (!hopMember.stored || hopMember.type.instanceShape() != first.owner) return false
    return neverForbidsSelfReference(first.owner, hop)
}

/** The members a write's target passes through to reach the instance it writes. */
private fun targetRoute(write: Write): List<String> =
    listOf(write.target.root) + write.target.segs.dropLast(1).map { it.name }

/** The longer of two routes where it extends the shorter by exactly one hop; else null. */
private fun longerRouteByOneHop(firstRoute: List<String>, secondRoute: List<String>): List<String>? = when {
    firstRoute.size + 1 == secondRoute.size && secondRoute.subList(0, firstRoute.size) == firstRoute -> secondRoute
    secondRoute.size + 1 == firstRoute.size && firstRoute.subList(0, secondRoute.size) == secondRoute -> firstRoute
    else -> null
}

// ── coarse V15, read-write legs (sibling-confluence audit, channels A–D, F) ─
//
// On-commit siblings: subjects are pinned from one pre/post diff before
// any sibling runs (evaluation.md step 5), so a condition-only read of a
// sibling's write is safe — the flip it causes fires rules at its own
// commit, which is causality, not a race (probe H). What diverges is the
// BODY: bodies read the evolving state, so a body read of anything a
// sibling writes — a field, a shape's instance set (existence, aggregate),
// a timestamp any write advances — depends on the unstated order.
//
// After-commit followers of one commit are independent transactions in
// unspecified relative order (the queue's append order was itself a
// step-6 choice), and their conditions RE-CHECK at drain — so for
// after/after pairs, condition reads matter too (full summary).

private fun Validator.checkSiblingReadWrite() {
    checkOnCommitSiblings()
    checkPartsWritingLater()
    checkAfterCommitFollowers()
}

private fun Validator.checkOnCommitSiblings() {
    val commitRules = onCommitRules()
    for (writer in commitRules) for (reader in commitRules) {
        if (writer === reader || !canInterfereForOneRecord(writer, reader)) {
            checkPartsReadWrite(writer, reader)
            continue
        }
        for (what in readConflicts(writer, bodyReads(reader)))
            diagnostics.add(Diagnostic("V15", "'${writer.name}' writes $what, which sibling '${reader.name}' reads in its body — " +
                "outcome depends on unstated order; state the intent (OQ16)"))
    }
}

/**
 * The same leg for two records of one act, the act and a part or two parts (Reference §6), where [writer] and
 * [reader] may be one rule. Two things differ from two rules over one record. Writes that meet in one field, and a
 * write that meets a delete, are refused by the running system ([ChangesAsked]), so a step on the field a statement
 * writes is no conflict here. And a record that one of these firings deletes is still read by the others, so a
 * delete is no conflict either.
 */
private fun Validator.checkPartsReadWrite(writer: RuleDecl, reader: RuleDecl) {
    if (!canFireForTwoPartsOfOneAct(writer, reader)) return
    val reads = readsOfAnotherPartsWrites(reader)
    val who = if (writer === reader) "'${writer.name}' fires once for each part an act carries, and writes" else "'${writer.name}' writes"
    val whose = if (writer === reader) "which its body reads for the other parts" else "which '${reader.name}' reads in its body, and one act can fire both"
    for (what in writtenOrCreatedConflicts(writer, reads))
        diagnostics.add(Diagnostic("V15", "$who $what, $whose. An act and its parts have no order, so the " +
            "outcome depends on which runs first. Write both effects in one rule on the act, or read a value that no part's rule writes (Reference §6)"))
}

/** What [rule]'s body reads that a firing for another record of the act could have written: not a field a
 *  statement reads only to write it, and not a field of its own record. */
private fun Validator.readsOfAnotherPartsWrites(rule: RuleDecl): ReadSummary {
    val reads = ReadSummary()
    val scope = subjectScope(rule) ?: return reads
    val aliases = ruleAliases(rule)
    val writesOfRule = writes.filter { write -> write.rule === rule }
    for (statement in rule.body.statements()) {
        val ofStatement = ReadSummary().also { summary -> collectStatementBodyReads(statement, scope, summary, aliases) }
        writesOfRule.filter { write -> statement is Assignment && write.target == statement.target && write.value == statement.value }
            .forEach { write -> ofStatement.fields.remove(write.owner to write.member.name) }
        reads.absorb(ofStatement)
    }
    writesOfRule.filter { write -> writesItsOwnSubject(write) }.forEach { write -> reads.fields.remove(write.owner to write.member.name) }
    return reads
}

private fun Validator.checkAfterCommitFollowers() {
    val afterRules = model.rules.values.filter { it.preposition == "after" }
    for (writer in afterRules) for (reader in afterRules) {
        if (writer === reader || !canInterfere(writer, reader)) continue
        for (what in readConflicts(writer, ruleReads(reader)))
            diagnostics.add(Diagnostic("V15", "'${writer.name}' and '${reader.name}' follow the same commit as independent " +
                "after-commit transactions in unspecified relative order, and '${reader.name}' reads $what, " +
                "which '${writer.name}' writes — outcome depends on that order; state the intent (OQ16)"))
    }
}

/** Reads of a rule's body only — assignment values and their target
 *  routes, creation field values and `for` expressions. Condition reads
 *  are deliberately absent: subjects are pinned per commit (the section
 *  comment above). */
private fun Validator.bodyReads(rule: RuleDecl): ReadSummary = bodyReadsByRuleName.getOrPut(rule.name) {
    val reads = ReadSummary()
    val scope = subjectScope(rule)
    if (scope != null) {
        val aliases = ruleAliases(rule)
        rule.body.statements().forEach { statement -> collectStatementBodyReads(statement, scope, reads, aliases) }
    }
    reads
}

private fun Validator.collectStatementBodyReads(statement: BodyItem, scope: String, reads: ReadSummary, aliases: Map<String, String>) {
    when (statement) {
        is Assignment -> {
            statement.reads.forEach { read -> model.collectExpr(read, scope, reads, aliases) }
            if (statement.target.segs.isNotEmpty())
                model.collectExpr(PathExpr(statement.target.root, statement.target.segs.dropLast(1)), scope, reads, aliases)
        }
        is Creation -> {
            statement.forExpr?.let { model.collectExpr(it, scope, reads, aliases) }
            statement.fields.forEach { model.collectExpr(it.value, scope, reads, aliases) }
        }
        is ForEach -> statement.sourceExprs().forEach { model.collectExpr(it, scope, reads, aliases) }
        is DeleteStmt -> model.collectExpr(statement.target, scope, reads, aliases) // the route to the target
        ThenMarker -> {}
    }
}
