package velle.validation

import velle.*
import velle.spec.partsJoinedByOr

// ── V24: a required reference and a rule that deletes ────────────────
//
// A required reference holds the record it points at (Reference §6, §12),
// and the runtime turns away a transaction that leaves one pointing at a
// deleted record. A rule that an act sets off deletes within that limit,
// and the compiler asks nothing of the rule, with two exceptions, each a rule
// that could never fire without its act being turned away: a rule that
// deletes the record a required reference of a record it keeps points at, and
// a rule that points a required reference at the record it deletes
// (RuleThatPointsAtTheRecordItDeletesCheck.kt).
//
// A rule that fires without an act has no act to turn away. Its
// delete is accepted when the rule's own condition leaves a held record
// alone, `x is not held`, or the rule deletes the pointing record too. A
// delete through a collection is accepted when its filter leaves each held
// record alone by naming a refinement of the held or the free records,
// `delete (lineItems where FreeLineItem)`. A
// reference declared `? initially required`, an optional one, and a `many`
// field hold nothing and need nothing. The deletion-side half of V24 is in
// DeletionSideReferenceCheck.kt.

internal fun Validator.checkReferentialCompleteness() {
    for (site in model.deleteSites) {
        if (reportReferencePointedAtTheDeletedRecord(site)) continue
        if (firesWithoutARequest(site.rule)) reportHeldRecordDeletedWithoutARequest(site)
        else reportDeleteThroughAReferenceTheRuleKeeps(site)
    }
}

private fun Validator.reportHeldRecordDeletedWithoutARequest(site: DeleteSite) {
    if (conditionedOnNotHeld(site)) return
    if (filteredToRecordsNotHeld(site)) return
    unresolvedHoldingFields(site).forEach { holding -> reportHeldRecordDeleted(site, holding) }
}

/** The fields that hold a record [site] deletes, leaving out the shapes the same rule also deletes. */
private fun Validator.unresolvedHoldingFields(site: DeleteSite): List<HoldingField> {
    val shapesDeletedByTheRule = shapesDeletedBy(site.rule)
    return model.holdingFields(site.shape).filter { holding -> holding.shape !in shapesDeletedByTheRule }
}

internal fun Validator.shapesDeletedBy(rule: RuleDecl): Set<String> =
    model.deleteSites.filter { other -> other.rule === rule }.map { other -> other.shape }.toSet()

/** `<target> is held`, or `<target> is R` where R is exactly the held records of its base. */
private fun Validator.testsHeld(test: Expr, target: PathExpr): Boolean {
    val isTest = test as? IsExpr ?: return false
    if (isTest.subject != target) return false
    if (isTest.kind == "held") return true
    val refinement = isTest.refinement?.let { name -> model.refinements[name] } ?: return false
    val predicate = (refinement.expr as? RefName)?.where
    return predicate == IsExpr(PathExpr("this"), "held")
}

/** Whether the deleting rule's condition has the conjunct `<target> is not held`. */
private fun Validator.conditionedOnNotHeld(site: DeleteSite): Boolean =
    conditionConjuncts(site.rule.condition).any { conjunct -> conjunct is NotExpr && testsHeld(conjunct.inner, site.stmt.target) }

/**
 * Whether the filter of the delete at [site] has, joined to its other tests by `and` only, a test that each record
 * is not held: `F`, where F is declared exactly `Shape where this is not held`, or `not H`, where H is declared
 * exactly `Shape where this is held`. Inside a filter `this` is the record the rule fires for, so the held test
 * is spelled through a refinement, whose `this` is each record of the collection.
 */
private fun Validator.filteredToRecordsNotHeld(site: DeleteSite): Boolean {
    val filter = site.stmt.filter ?: return false
    return conjunctsJoinedByAnd(filter).any { conjunct -> namesRefinementOfRecordsNotHeld(conjunct, site.shape) }
}

private fun conjunctsJoinedByAnd(test: Expr): List<Expr> =
    if (test is Binary && test.op == "and") conjunctsJoinedByAnd(test.left) + conjunctsJoinedByAnd(test.right)
    else listOf(test)

private val HELD_TEST: Expr = IsExpr(PathExpr("this"), "held")

private fun Validator.namesRefinementOfRecordsNotHeld(test: Expr, deletedShape: String): Boolean = when (test) {
    is PathExpr -> refinementTest(test, deletedShape) == NotExpr(HELD_TEST)
    is NotExpr -> (test.inner as? PathExpr)?.let { name -> refinementTest(name, deletedShape) } == HELD_TEST
    else -> false
}

/** The test of the refinement [name] names, when [name] is a bare refinement of [deletedShape]'s base; else null. */
private fun Validator.refinementTest(name: PathExpr, deletedShape: String): Expr? {
    if (name.segs.isNotEmpty()) return null
    val refinement = model.refinements[name.root]?.expr as? RefName ?: return null
    if (refinement.name !in model.basesOf(deletedShape) && refinement.name != deletedShape) return null
    return refinement.where
}

/** The V24 error for a delete without an act, naming [holding] and every spelling that would accept the delete. */
private fun Validator.reportHeldRecordDeleted(site: DeleteSite, holding: HoldingField) {
    val target = Printer.expr(site.stmt.target)
    val reference = "${holding.field}: one ${holding.declaredType}"
    diagnostics.add(Diagnostic("V24", "${deleteSiteLabel(site)} ${whenTheRuleFiresWithoutARequest(site.rule)}, and " +
        "'${holding.shape}.$reference' is a required reference, so a '${site.shape}' cannot be deleted while a " +
        "'${holding.shape}' points at it. No act is there to be turned away, so the firing would be refused at every " +
        "tick: ${leaveHeldRecordsAlone(site)}, delete the '${holding.shape}' in the same rule, " +
        "or declare the reference '$reference? initially required' so that the reference goes absent " +
        "when the '${site.shape}' is deleted (Reference §12)"))
}

/** The spelling that leaves held records alone: a filter for a delete of several records, a condition for one. */
private fun Validator.leaveHeldRecordsAlone(site: DeleteSite): String {
    val target = Printer.expr(site.stmt.target)
    if (!deletesSeveral(site)) return "condition the rule on '$target is not held'"
    val freeRecords = "Free${site.shape}"
    val filter = site.stmt.filter?.let { authorsFilter -> "${Printer.expr(authorsFilter)} and $freeRecords" } ?: freeRecords
    return "declare 'shape $freeRecords = ${site.shape} where this is not held' and delete only those records, " +
        "'delete ($target where $filter)'"
}

/**
 * A rule that an act sets off and that deletes `owner.field`, where `field` is a required reference of a
 * record the rule keeps and does not point elsewhere: the owner is left pointing at the deleted record at
 * every firing, so the rule and the reference cannot both take effect.
 */
private fun Validator.reportDeleteThroughAReferenceTheRuleKeeps(site: DeleteSite) {
    val target = site.stmt.target
    val referenceName = target.segs.lastOrNull()?.name ?: return
    val owner = PathExpr(target.root, target.segs.dropLast(1))
    val ownerBases = basesOfTheRecordAt(owner, site.rule)
    val holding = model.holdingFields(site.shape).firstOrNull { field -> field.field == referenceName && field.shape in ownerBases } ?: return
    if (holding.shape in shapesDeletedBy(site.rule)) return
    if (writes.any { write -> write.rule === site.rule && write.owner == holding.shape && write.member.name == holding.field }) return
    val reference = "${holding.field}: one ${holding.declaredType}"
    val ownerInWords = Printer.expr(owner)
    diagnostics.add(Diagnostic("V24", "${deleteSiteLabel(site)} and keeps the '${holding.shape}' that points at it, and " +
        "'${holding.shape}.$reference' is a required reference, so every firing of '${site.rule.name}' would leave " +
        "'$ownerInWords' pointing at a deleted record and its act would be turned away: delete '$ownerInWords' in the " +
        "same rule, assign '${Printer.expr(target)}' another '${holding.declaredType}' in the same rule, or declare the reference " +
        "'$reference? initially required' so that the reference goes absent when the '${site.shape}' is deleted (Reference §12)"))
}

/** The base shapes of the record [owner] names inside [rule], empty when the path does not resolve to a record. */
private fun Validator.basesOfTheRecordAt(owner: PathExpr, rule: RuleDecl): Set<String> {
    val scope = model.baseOfExpr(rule.condition) ?: return emptySet()
    if (owner.root == "this" && owner.segs.isEmpty()) return model.basesOf(scope)
    return model.pathElementShape(owner, scope)?.let { shape -> model.basesOf(shape) } ?: emptySet()
}
