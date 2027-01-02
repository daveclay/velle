package velle.validation

import velle.*
import velle.proof.FiringMoment

// ── the door set: constraints checked at the act's own commit (Reference §21) ──
//
// A refusal, a constraint over unstored acts only, is a statement about a
// act and the records it arrives at. The runtime reads it once, at the
// act's own commit before any rule runs, and not again where the
// transaction closes. So no rule ever runs on an act a refusal forbids.
//
// A constraint, a constraint over stored records, binds the transaction as it
// settles. One whose predicate reads nothing any rule writes, creates, or
// deletes cannot change its verdict by the rules running, so the runtime
// reads it at the act's own commit too, and skips it where the transaction
// closes: the same verdict, no second evaluation. Every other constraint is
// read where the transaction closes only. The set is by ordinal into
// `model.nevers`.

/** What a set of rules can change: the fields they assign, the shapes owning those fields, and the base shapes they create and delete. */
private class RuleChanges(
    val writtenFields: Set<Pair<String, String>>,
    val writtenShapes: Set<String>,
    val createdBases: Set<String>,
    val deletedShapes: Set<String>,
)

private fun Validator.changesBy(rules: Collection<RuleDecl>): RuleChanges {
    val writtenFields = writes.filter { write -> write.rule in rules }.map { write -> write.owner to write.member.name }.toSet()
    val createdBases = rules.flatMap { rule ->
        rule.body.statements().filterIsInstance<Creation>().map { creation -> model.baseOf(creation.shape) ?: creation.shape }
    }.toSet()
    val deletedShapes = model.deleteSites.filter { site -> site.rule in rules }.map { site -> site.shape }.toSet()
    return RuleChanges(writtenFields, writtenFields.map { (shape, _) -> shape }.toSet(), createdBases, deletedShapes)
}

internal fun Validator.findDoorNevers(): Set<Int> {
    val changesByAnyRule = changesBy(model.rules.values)
    return model.nevers.indices.filter { index -> isCheckedAtTheActsOwnCommit(model.nevers[index], changesByAnyRule) }.toSet()
}

private fun Validator.isCheckedAtTheActsOwnCommit(never: NeverDecl, changesByAnyRule: RuleChanges): Boolean {
    if (model.isOverRequestsOnly(never)) return true
    return readsNothingTheRulesChange(never, changesByAnyRule)
}

// a never over a union or a taken shape (Reference §9) consults each operand or taker,
// so a rule creating a record of one keeps the never at the transaction end
private fun Validator.readsNothingTheRulesChange(never: NeverDecl, ruleChanges: RuleChanges): Boolean =
    readsNothingTheRulesChange(model.summaryOfRefExpr(never.target), model.basesOfExpr(never.target), ruleChanges)

private fun Validator.readsNothingTheRulesChange(reads: ReadSummary, shapesNamed: Set<String>, ruleChanges: RuleChanges): Boolean {
    if (reads.opaque) return false
    val consultedBases = (reads.touchedShapes() + shapesNamed).flatMap { shape -> model.basesOf(shape) }.toSet()
    // an `on update` timestamp advances at every write to its shape
    val updateStampReads = reads.collFields.filter { (shape, field) -> field in updateTimestamps(model.baseOf(shape) ?: shape) }
    return (reads.fields + reads.collFields).none { it in ruleChanges.writtenFields } &&
        updateStampReads.none { it.first in ruleChanges.writtenShapes } &&
        consultedBases.none { it in ruleChanges.createdBases || it in ruleChanges.deletedShapes }
}

// ── whether a constraint checked at the act's own commit still holds when a rule fires ──
//
// A rule that fires inside a commit's transaction runs after the act's own
// commit, and after whichever other rules of the transaction ran before it. A
// constraint in the door set reads nothing any rule changes, so it holds at
// every firing. A refusal in the door set held of the act when it arrived.
// It still holds when a rule fires only if nothing that can run in between
// changes what it reads:
//
//  - no other rule that can run inside the act's transaction changes it. A
//    rule written over another act cannot, since a transaction holds one
//    act (checks.md V17). Every other rule that fires inside a transaction
//    is counted, whether or not this act can set it off;
//  - the rule itself changes it only when it is written over an act, so
//    that it fires once, at the act's own commit, and no earlier firing of
//    it has run.

/** Whether [constraint] holds of every record just before [rule] fires inside a commit's transaction. */
internal fun Validator.holdsWhenFiringInsideATransaction(constraint: NeverDecl, rule: RuleDecl): Boolean {
    if (model.nevers.indexOf(constraint) !in doorNevers) return false
    if (!model.isOverRequestsOnly(constraint)) return true
    val requests = model.basesOfExpr(constraint.target)
    val othersInsideTheTransaction = rulesThatCanRunInsideTheTransactionOf(requests).filter { other -> other !== rule }
    if (!readsNothingTheRulesChange(constraint, changesBy(othersInsideTheTransaction))) return false
    return firesOnlyAtARequestsOwnCommit(rule) || readsNothingTheRulesChange(constraint, changesBy(listOf(rule)))
}

/**
 * Every rule that can run inside a transaction of one of [acts]. A rule over a stored shape is counted whether or
 * not the act can set the rule off, so the answer names too many rules and never too few.
 */
private fun Validator.rulesThatCanRunInsideTheTransactionOf(acts: Set<String>): List<RuleDecl> =
    model.rules.values.filter { rule -> firingMomentOf(rule) == FiringMoment.ANY && !firesOnlyForAnotherRequest(rule, acts) }

/** Whether no rule that can run inside a transaction of one of [acts] changes anything in [reads]. */
internal fun Validator.readsNothingChangedInsideTheTransactionOf(acts: Set<String>, reads: ReadSummary): Boolean =
    readsNothingTheRulesChange(reads, emptySet(), changesBy(rulesThatCanRunInsideTheTransactionOf(acts)))

/** A rule written over unstored acts only fires once for its act, at the act's own commit (Reference §4). */
private fun Validator.firesOnlyAtARequestsOwnCommit(rule: RuleDecl): Boolean {
    val bases = model.basesOfExpr(rule.condition)
    return bases.isNotEmpty() && bases.all { base -> base in model.transients }
}

private fun Validator.firesOnlyForAnotherRequest(rule: RuleDecl, requests: Set<String>): Boolean =
    firesOnlyAtARequestsOwnCommit(rule) && model.basesOfExpr(rule.condition).none { base -> base in requests }
