package velle.validation

import velle.*

// ── a creating rule that keeps a limit of one record by how it is written (V29) ──
//
// A rule that fires with nobody asking reads its condition again just before its body (`TickRunner.fireFor`,
// `Envelope.drainAfterQueue`). When that condition tests that its record has no member of the refinement, and
// the body creates one member for that record and takes none of the others back in, the record has one member
// afterwards and the limit `never (Owner where count(Refinement where field == this) > 1)` is kept. The solver
// cannot show this, since the translation does not relate a count to an `exists` test, so V29 reads it from
// the rule: the test, the field the new record is created with, and one creation for each firing.

/** Whether [rule], fired with its condition holding, keeps the limit of one record [never] declares. */
internal fun Validator.creatingRuleKeepsOneMemberLimit(rule: RuleDecl, never: NeverDecl): Boolean {
    val limit = oneMemberLimitsByNever()[never] ?: return false
    val countedBases = model.basesOf(limit.refinement)
    val countedCreations = rule.creationsWithLoops().filter { (creation, _) -> creation.shape in countedBases }
    val (creation, loopsAroundIt) = countedCreations.singleOrNull() ?: return false
    // the test is made once for a firing, so it covers one creation, written outside any `for each` block
    if (loopsAroundIt.isNotEmpty()) return false
    if (limit.field !in fieldsCountedForSubject(rule, creation, limit.refinement, creation.shape)) return false
    return !canTakeAMemberBackIn(rule, limit, creation.shape)
}

/**
 * Whether [rule]'s body does anything besides the creation that could make another record a member of the
 * refinement: a delete, a write to a field the refinement's condition reads, or a write to the field the limit
 * counts by, which gives a member to another record.
 */
private fun Validator.canTakeAMemberBackIn(rule: RuleDecl, limit: OneMemberLimit, countedBase: String): Boolean {
    if (rule.body.statements().any { statement -> statement is DeleteStmt }) return true
    val readsOfTheRefinement = model.summaryOfRefExpr(RefName(limit.refinement))
    val fieldsRead = readsOfTheRefinement.fields + readsOfTheRefinement.collFields
    return writes.filter { write -> write.rule === rule }.any { write ->
        val movesAMember = write.member.name == limit.field && model.typeAccepts(write.owner, countedBase)
        movesAMember || model.basesOrSelf(write.owner).any { writtenBase -> (writtenBase to write.member.name) in fieldsRead }
    }
}

/**
 * The fields by which [rule]'s condition counts the members of [refinement] its subject has, each of them a
 * field this [creation] gives the subject: the test and the creation then name one record through one field.
 * Accepted test spellings: `not exists R for this` (the field is the one that takes the subject) and
 * `not exists (R where field == this)`. Empty when the condition holds no such test.
 */
private fun Validator.fieldsCountedForSubject(rule: RuleDecl, creation: Creation, refinement: String, base: String): Set<String> {
    val scope = subjectScope(rule) ?: return emptySet()
    val fieldsSetToSubject = fieldsSetToSubject(creation, base, scope)
    val conjuncts = refPredicateConjuncts(rule.condition) ?: return emptySet()
    return conjuncts.mapNotNull { conjunct -> fieldCountedForSubject(conjunct, refinement, base, scope) }
        .filter { field -> field in fieldsSetToSubject }
        .toSet()
}

/** The fields [creation] sets to the subject: written `field: this`, or the one field of [base] a `for this` fills by type. */
private fun Validator.fieldsSetToSubject(creation: Creation, base: String, scope: String): Set<String> = buildSet {
    creation.fields.forEach { field -> if (field.value == thisPath) add(field.name) }
    if (creation.forExpr == thisPath) typeMatchedFields(base, thisPath, scope).singleOrNull()?.let { fieldName -> add(fieldName) }
}

/** The field [conjunct] counts the subject's members of [refinement] by, when it is `not exists R for this`
 *  or `not exists (R where field == this)`; null for any other condition. */
private fun Validator.fieldCountedForSubject(conjunct: Expr, refinement: String, base: String, scope: String): String? {
    val exists = (conjunct as? NotExpr)?.inner as? ExistsExpr ?: return null
    if (exists.shape == refinement && exists.forExpr == thisPath) return typeMatchedFields(base, thisPath, scope).singleOrNull()
    return exists.collection?.let { collection -> fieldComparedWithSubject(collection, refinement) }
}
