package velle.validation

import velle.*

// ── V24: a rule that points a required reference at the record it deletes ──
//
// The reference would be left pointing at a deleted record at every firing
// (Reference §12), so the delete and the reference cannot both take effect.
// Only what the rule does at every firing is counted: a statement in a
// `for each` block, a delete with a filter, and a write through a collection
// may each run for no record. Two paths are one record when they are spelled
// the same way, so `delete departing` beside `shop.manager = successor` is
// accepted, and the runtime turns away an act that names one record as both.

/** A required reference that a rule points at a record the rule deletes, and [howInWords] the rule does so. */
private class ReferenceToTheDeletedRecord(val holding: HoldingField, val howInWords: String)

/** Reports the first required reference that the rule of [site] points at the record [site] deletes. True when there is one. */
internal fun Validator.reportReferencePointedAtTheDeletedRecord(site: DeleteSite): Boolean {
    if (site.stmt !in site.rule.body || site.stmt.filter != null) return false
    if (assignsAlongThePath(site.rule, site.stmt.target)) return false
    val reference = referenceSetByACreation(site) ?: referenceSetByAnAssignment(site) ?: return false
    diagnostics.add(Diagnostic("V24", referencePointedAtTheDeletedRecord(site, reference)))
    return true
}

/** Whether [rule] assigns [path] or a reference on the way to the record, so that the path may name two records in one firing. */
private fun assignsAlongThePath(rule: RuleDecl, path: PathExpr): Boolean {
    val deleted = withoutThis(path)
    return rule.body.statements().filterIsInstance<Assignment>().map { assignment -> withoutThis(assignment.target) }.any { assigned ->
        assigned.root == deleted.root && assigned.segs == deleted.segs.take(assigned.segs.size)
    }
}

private fun Validator.referenceSetByACreation(site: DeleteSite): ReferenceToTheDeletedRecord? =
    site.rule.topCreations().firstNotNullOfOrNull { creation ->
        model.holdingFields(site.shape)
            .firstOrNull { holding -> holding.shape == creation.shape && namesTheDeletedRecord(valueGivenTo(holding, creation, site.shape), site) }
            ?.let { holding -> ReferenceToTheDeletedRecord(holding, "creates a '${holding.shape}' that points at the same record") }
    }

/** What [creation] gives the field of [holding]: the value written for the field, or the record of the compact `Shape for record` form. */
private fun Validator.valueGivenTo(holding: HoldingField, creation: Creation, deletedShape: String): Expr? {
    creation.fields.firstOrNull { field -> field.name == holding.field }?.let { field -> return field.value }
    return creation.forExpr?.takeIf { holding.field in model.typeMatchedFields(creation.shape, deletedShape) }
}

private fun Validator.referenceSetByAnAssignment(site: DeleteSite): ReferenceToTheDeletedRecord? {
    val shapesDeleted = shapesDeletedBy(site.rule)
    val assignedAtEveryFiring = site.rule.body.filterIsInstance<Assignment>().filter { assignment -> assignment.filter == null }.map { assignment -> assignment.target }
    return writes
        .filter { write -> write.rule === site.rule && !write.fanOut && write.target in assignedAtEveryFiring && write.owner !in shapesDeleted }
        .filter { write -> namesTheDeletedRecord(write.value, site) }
        .firstNotNullOfOrNull { write ->
            model.holdingFields(site.shape)
                .firstOrNull { holding -> holding.shape == write.owner && holding.field == write.member.name }
                ?.let { holding -> ReferenceToTheDeletedRecord(holding, "assigns the same record to '${Printer.expr(write.target)}'") }
        }
}

private fun namesTheDeletedRecord(value: Expr?, site: DeleteSite): Boolean =
    value is PathExpr && withoutThis(value) == withoutThis(site.stmt.target)

private fun Validator.referencePointedAtTheDeletedRecord(site: DeleteSite, reference: ReferenceToTheDeletedRecord): String {
    val holding = reference.holding
    val declaration = "${holding.field}: one ${holding.declaredType}"
    val whatIsRefused = if (firesWithoutARequest(site.rule)) "the firing would be refused" else "its act would be turned away"
    return "${deleteSiteLabel(site)} and ${reference.howInWords}, and '${holding.shape}.$declaration' is a required reference, so every " +
        "firing of '${site.rule.name}' would leave the '${holding.shape}' pointing at a deleted record and $whatIsRefused: point " +
        "'${holding.shape}.${holding.field}' at another '${holding.declaredType}', copy the values the '${holding.shape}' needs into " +
        "fields of its own, or declare the reference '$declaration? initially required' so that the reference goes absent when the " +
        "'${site.shape}' is deleted (Reference §12)"
}
