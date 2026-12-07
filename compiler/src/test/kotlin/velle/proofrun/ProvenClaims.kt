package velle.proofrun

import velle.Model
import velle.Parser
import velle.RuleDecl
import velle.Validator
import velle.validation.isGuarded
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
     * The ordinals into `model.nevers` of the constraints (Reference §21), the prohibitions
     * that are not refusals, whose records stand after a transaction: no such record may be one the prohibition
     * forbids (V10, V26, V29, V30, and the door set of `evaluation.md`). A prohibition that reads a transient
     * field is left out, since it is answered once at the act's commit and the stored record has no such field
     * (V37). No firing without a request may be refused by any prohibition at all, which the run checks apart.
     */
    val prohibitionsOverStoredRecords: List<Int>,
    /**
     * The ordinals into `model.nevers` of the constraints that refuse no act: every record an act or a rule leaves
     * in the forbidden state is taken out by a rule before the transaction closes (V10, "kept where the
     * transaction closes"). The runtime checks a constraint where a transaction closes, so a rule that breaks one
     * shows as an act refused, never as a forbidden record left standing, and a refusal by one of these shows
     * the proof wrong. The validator does not say which constraints these are, since with most an act can itself
     * arrive in the forbidden state and is rightly refused; a test gives them for a spec written to have one.
     */
    val constraintsThatRefuseNoAct: List<Int> = emptyList(),
    /**
     * Whether the validator checked every rule that fires without a request against every prohibition the rule can
     * move (V10, V26, V29). A spec that draws advisory A12 has a pair the compiler could not decide, so a firing of
     * such a spec that a constraint refuses breaks no claim.
     */
    val everyFiringWithoutARequestWasChecked: Boolean = true,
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
    val everyFiringWasChecked = validator.diagnostics.none { diagnostic -> diagnostic.code == "A12" }
    return ProvenClaims(rulesThatDisarm.toSet(), singularReads, prohibitions, everyFiringWithoutARequestWasChecked = everyFiringWasChecked)
}

/**
 * A rule whose condition its own body provably makes false, asked of the solver through the translation of the
 * body (`leavesItsCondition` in `compiler/src/main/kotlin/velle/validation/GuardChecks.kt`): the answer V2, V4,
 * V8, and V16 read.
 */
private fun Validator.disarmsItself(rule: RuleDecl): Boolean =
    isGuarded(rule)
