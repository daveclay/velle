package velle.validation

import velle.*
import velle.spec.partsJoinedByOr

// ── V24: a required reference and a rule that deletes ────────────────
//
// A required reference holds the record it points at (Reference §6, §12),
// and the runtime turns away a transaction that leaves one pointing at a
// deleted record. A rule that a request sets off deletes within that limit,
// and the compiler asks nothing of the rule, with one exception: a rule that
// deletes the record a required reference of a record it keeps points at
// could never fire without its request being turned away.
//
// A rule that fires with nobody asking has no request to turn away. Its
// delete is accepted when the rule's own condition leaves a held record
// alone, `x is not held`, or the rule deletes the pointing record too. A
// reference declared `? initially required`, an optional one, and a `many`
// field hold nothing and need nothing. The deletion-side half of V24 is in
// DeletionSideReferenceCheck.kt.

internal fun Validator.checkReferentialCompleteness() {
    for (site in model.deleteSites) {
        if (firesWithNobodyAsking(site.rule)) reportHeldRecordDeletedWithNobodyAsking(site)
        else reportDeleteThroughAReferenceTheRuleKeeps(site)
    }
}

private fun Validator.reportHeldRecordDeletedWithNobodyAsking(site: DeleteSite) {
    if (conditionedOnNotHeld(site)) return
    unresolvedHoldingFields(site).forEach { holding -> reportHeldRecordDeleted(site, holding) }
}

/** The fields that hold a record [site] deletes, leaving out the shapes the same rule also deletes. */
private fun Validator.unresolvedHoldingFields(site: DeleteSite): List<HoldingField> {
    val shapesDeletedByTheRule = shapesDeletedBy(site.rule)
    return model.holdingFields(site.shape).filter { holding -> holding.shape !in shapesDeletedByTheRule }
}

private fun Validator.shapesDeletedBy(rule: RuleDecl): Set<String> =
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

/** The V24 error for a delete with nobody asking, naming [holding] and every spelling that would accept the delete. */
private fun Validator.reportHeldRecordDeleted(site: DeleteSite, holding: HoldingField) {
    val target = Printer.expr(site.stmt.target)
    val reference = "${holding.field}: one ${holding.declaredType}"
    diagnostics.add(Diagnostic("V24", "${deleteSiteLabel(site)} ${momentWithNobodyAsking(site.rule)} with nobody asking, and " +
        "'${holding.shape}.$reference' is a required reference, so a '${site.shape}' cannot be deleted while a " +
        "'${holding.shape}' points at it. No request is there to be turned away, so the firing would be refused at every " +
        "tick: condition the rule on '$target is not held', delete the '${holding.shape}' in the same rule, " +
        "or declare the reference '$reference? initially required' so that the reference goes absent " +
        "when the '${site.shape}' is deleted (Reference §12)"))
}

/**
 * A rule that a request sets off and that deletes `owner.field`, where `field` is a required reference of a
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
        "'$ownerInWords' pointing at a deleted record and its request would be turned away: delete '$ownerInWords' in the " +
        "same rule, assign '${Printer.expr(target)}' another '${holding.declaredType}' in the same rule, or declare the reference " +
        "'$reference? initially required' so that the reference goes absent when the '${site.shape}' is deleted (Reference §12)"))
}

/** The base shapes of the record [owner] names inside [rule], empty when the path does not resolve to a record. */
private fun Validator.basesOfTheRecordAt(owner: PathExpr, rule: RuleDecl): Set<String> {
    val scope = model.baseOfExpr(rule.condition) ?: return emptySet()
    if (owner.root == "this" && owner.segs.isEmpty()) return model.basesOf(scope)
    return model.pathElementShape(owner, scope)?.let { shape -> model.basesOf(shape) } ?: emptySet()
}
