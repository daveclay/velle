package velle.proofrun

import velle.Model
import velle.Parser
import velle.RuleDecl
import velle.Validator
import velle.validation.deletesSubject
import velle.validation.disarmed
import velle.validation.guardAtoms
import velle.validation.isRefusal

/**
 * What the validator claims about one spec that running it can contradict, read from the validator's own
 * analyses after it has accepted the spec.
 */
internal data class ProvenClaims(
    /**
     * The rules the validator reads as making their own condition false when they fire (checks.md V2, V4,
     * V16): such a rule fires for a record again only once the record has left its condition and come back,
     * which is a new episode (Reference §20). Each fires when a record enters its condition.
     */
    val rulesThatDisarmThemselves: Set<String>,
    /** Each refinement read as one record by `(Refinement for ...)`, to the fields those reads find their record by (V12). */
    val singularReads: Map<String, Set<String>>,
    /**
     * The ordinals into `model.nevers` of the constraints and the guarantees (Reference §21), the prohibitions
     * that are not refusals, whose records stand after a transaction: no such record may be one the prohibition
     * forbids (V10, V26, V29, V30, and the door set of `evaluation.md`). A prohibition that reads a transient
     * field is left out, since it is answered once at the act's commit and the stored record has no such field
     * (V37). No firing with nobody asking may be refused by any prohibition at all, which the run checks apart.
     */
    val prohibitionsOverStoredRecords: List<Int>,
)

internal fun provenClaims(source: String): ProvenClaims {
    val model = Model(Parser.parse(source))
    val validator = Validator(model)
    validator.run()
    val rulesThatDisarm = model.rules.values.filter { rule -> !rule.leaving && validator.disarmsItself(rule) }.map { rule -> rule.name }
    val singularReads = validator.fieldsSingularReadsFindBy.entries
        .filter { (read, _) -> read.shape in model.refinements }
        .groupBy({ (read, _) -> read.shape }, { (_, fields) -> fields })
        .mapValues { (_, fieldSets) -> fieldSets.flatten().toSet() }
    val transientFields = validator.transientFieldsByShape.flatMap { (shape, fields) -> fields.map { field -> shape to field } }.toSet()
    val prohibitions = model.nevers.indices.filter { index ->
        val never = model.nevers[index]
        !validator.isRefusal(never) && model.summaryOfRefExpr(never.target).fields.none { field -> field in transientFields }
    }
    return ProvenClaims(rulesThatDisarm.toSet(), singularReads, prohibitions)
}

/**
 * A rule whose condition its own body makes false: a guard the body disarms, or a body that deletes the
 * subject. The same reading V16 gives a rule that breaks a cascade (`cascadeBroken` in
 * `compiler/src/main/kotlin/velle/validation/QuiescenceCheck.kt`), and the one V2 asks of a rule that fires
 * again after a boundary or on a schedule.
 */
private fun Validator.disarmsItself(rule: RuleDecl): Boolean =
    guardAtoms(rule).any { atom -> disarmed(rule, atom) } || deletesSubject(rule)
