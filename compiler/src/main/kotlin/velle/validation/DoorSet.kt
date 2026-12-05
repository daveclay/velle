package velle.validation

import velle.*
import velle.translation.FiringMoment

// ── the door set: prohibitions checked at the act's own commit (Reference §21) ──
//
// A refusal, a prohibition over transient acts only, is a statement about a
// request and the records it arrives at. The runtime reads it once, at the
// request's own commit before any rule runs, and not again where the
// transaction closes. So no rule ever runs on a request a refusal forbids.
//
// A refusal that reads `is held` is the exception. It asks what still points
// at a record once the request is handled, so it is read as a constraint is.
//
// A constraint, a prohibition over stored records, binds the transaction as it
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
    val readsWhatHoldsARecord = model.summaryOfRefExpr(never.target).readsHeld
    if (model.isOverRequestsOnly(never) && !readsWhatHoldsARecord) return true
    return readsNothingTheRulesChange(never, changesByAnyRule)
}

private fun Validator.readsNothingTheRulesChange(never: NeverDecl, ruleChanges: RuleChanges): Boolean {
    val reads = model.summaryOfRefExpr(never.target)
    if (reads.opaque) return false
    // a never over a union or a taken shape (Reference §9) consults each operand or taker,
    // so a rule creating a record of one keeps the never at the transaction end
    val consultedBases = (reads.touchedShapes() + model.basesOfExpr(never.target))
        .flatMap { model.basesOf(it) }.toSet()
    // an `on update` timestamp advances at every write to its shape
    val updateStampReads = reads.collFields.filter { (shape, field) -> field in updateTimestamps(model.baseOf(shape) ?: shape) }
    return (reads.fields + reads.collFields).none { it in ruleChanges.writtenFields } &&
        updateStampReads.none { it.first in ruleChanges.writtenShapes } &&
        consultedBases.none { it in ruleChanges.createdBases || it in ruleChanges.deletedShapes }
}

// ── whether a prohibition checked at the act's own commit still holds when a rule fires ──
//
// A rule that fires inside a commit's transaction runs after the act's own
// commit, and after whichever other rules of the transaction ran before it. A
// constraint in the door set reads nothing any rule changes, so it holds at
// every firing. A refusal in the door set held of the request when it arrived.
// It still holds when a rule fires only if nothing that can run in between
// changes what it reads:
//
//  - no other rule that can run inside the request's transaction changes it. A
//    rule written over another request cannot, since a transaction holds one
//    request (checks.md V17). Every other rule that fires inside a transaction
//    is counted, whether or not this request can set it off;
//  - the rule itself changes it only when it is written over a request, so
//    that it fires once, at the request's own commit, and no earlier firing of
//    it has run.

/** Whether [prohibition] holds of every record just before [rule] fires inside a commit's transaction. */
internal fun Validator.holdsWhenFiringInsideATransaction(prohibition: NeverDecl, rule: RuleDecl): Boolean {
    if (model.nevers.indexOf(prohibition) !in doorNevers) return false
    if (!model.isOverRequestsOnly(prohibition)) return true
    val requests = model.basesOfExpr(prohibition.target)
    val othersInsideTheTransaction = model.rules.values.filter { other ->
        other !== rule && firingMomentOf(other) == FiringMoment.ANY && !firesOnlyForAnotherRequest(other, requests)
    }
    if (!readsNothingTheRulesChange(prohibition, changesBy(othersInsideTheTransaction))) return false
    return firesOnlyAtARequestsOwnCommit(rule) || readsNothingTheRulesChange(prohibition, changesBy(listOf(rule)))
}

/** A rule written over transient acts only fires once for its request, at the request's own commit (Reference §4). */
private fun Validator.firesOnlyAtARequestsOwnCommit(rule: RuleDecl): Boolean {
    val bases = model.basesOfExpr(rule.condition)
    return bases.isNotEmpty() && bases.all { base -> base in model.transients }
}

private fun Validator.firesOnlyForAnotherRequest(rule: RuleDecl, requests: Set<String>): Boolean =
    firesOnlyAtARequestsOwnCommit(rule) && model.basesOfExpr(rule.condition).none { base -> base in requests }
