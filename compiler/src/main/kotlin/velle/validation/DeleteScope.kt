package velle.validation

import velle.*
import velle.proof.Condition
import velle.proof.ConditionAnswer
import velle.proof.NotProvenReason
import velle.proof.ProverVerdict

// ── V23–V28: delete (OQ37), the scope of a delete ────────────────────────
//
// Delete is instance-granularity mutation whose legality is derived from
// what the spec proves *using* the instance's existence — never banned by
// category. The boundary principle (Reference §12 "Deletion";
// checks.md V23–V28): a delete errors when it can break
// something the spec proves or declares — never merely because state
// changes; recalculation is drift, the design working. Whether a delete
// can reach a state is asked of the prover, as every comparison of
// conditions is: the deleting rule's condition beside the state's. No
// window arithmetic and no lifetime analysis. The discharge of a refusal
// is restructure, never a signature (guard re-arming is not
// `tolerates`-signable).
//
// This file holds what the delete checks share: whether a delete can reach
// a state, and how a diagnostic names the delete.

/** Whether [target] is `this` itself, the deleting rule's own subject. */
internal fun isTheSubjectItself(target: PathExpr): Boolean = target.root == "this" && target.segs.isEmpty()

/**
 * Whether the delete at [site] can reach a record that is a member of [name], a refinement or a shape. The question
 * is [ruleReaching]'s, for the record the delete names.
 */
internal fun Validator.deleteReaching(site: DeleteSite, name: String): ProverVerdict =
    ruleReaching(site.rule, site.stmt.target, name, site.stmt.filter)

/**
 * Whether, when [rule] acts, the record [target] names can be a member of [name], asked of the prover: can the
 * rule's record meet what the rule fires on, and [target] be a member of [name]? A rule that enters its condition acts
 * while its record is in it; a rule that leaves its condition acts after its record has left it (Reference §11, §13).
 * The first base of the rule's condition not proven is the answer.
 */
internal fun Validator.ruleReaching(rule: RuleDecl, target: PathExpr, name: String, filter: Expr? = null): ProverVerdict {
    val bases = model.basesOfExpr(rule.condition)
    if (bases.isEmpty()) return ProverVerdict("", ConditionAnswer.NotProven(NotProvenReason.SolverCouldNotTell))
    val whatTheRuleFiresOn = if (rule.leaving) RefNot(rule.condition) else rule.condition
    val scope = conditionScope(rule.condition)
    val targetIsMember = targetMember(target, name, filter, scope ?: bases.sorted().first())
    return bases.sorted()
        .map { base ->
            val reachedConditions = listOf(Condition.Membership(whatTheRuleFiresOn), Condition.Predicate(targetIsMember, scope ?: base))
            ProverVerdict(base, conditions.canAllHold(base, reachedConditions))
        }
        .firstOrNull { verdict -> !verdict.proven } ?: ProverVerdict.PROVEN_FOR_EVERY_BASE
}

/**
 * The predicate that [target] reaches a member of [name]: `target is name` for one record, and for a collection,
 * whether some record of the collection that meets [filter] is a member.
 */
private fun Validator.targetMember(target: PathExpr, name: String, filter: Expr?, scope: String): Expr {
    if (!goesThroughACollection(target, scope)) return IsExpr(target, "refinement", name)
    val member = IsExpr(PathExpr(DELETED_RECORD), "refinement", name)
    val picked = filter?.let { test -> Binary("and", test, member) } ?: member
    return ExistsExpr(collection = CollectionExpr(listOf(Binding(target, DELETED_RECORD)), picked))
}

/** Whether [target], read from a [scope] subject, goes through a collection. */
internal fun Validator.goesThroughACollection(target: PathExpr, scope: String): Boolean =
    model.paths.resolve(target, velle.spec.Scope(scope)).steps.any { step -> step.member.type is VType.Coll || step.member.type is VType.CollS }

/** Whether the delete at [site] deletes the records of a collection: a filter, or a path through a collection. */
internal fun Validator.deletesSeveral(site: DeleteSite): Boolean {
    if (site.stmt.filter != null) return true
    val scope = conditionScope(site.rule.condition) ?: return false
    return goesThroughACollection(site.stmt.target, scope)
}

/** The name a question gives each record of a collection a delete goes through. */
private const val DELETED_RECORD = "deleted"

/** Whether the delete at [site] provably never reaches a member of [name], or a fault in Velle stands in for the answer. */
internal fun Validator.deleteExcludes(site: DeleteSite, name: String): Boolean = deleteReaching(site, name).checkAddsNothing

/**
 * Why the delete at a site may reach a member of [name], as the clause after "and": "it can delete one, for example
 * a Listing with ...", or "the compiler cannot prove it never deletes one, because ...". Null when it is proven.
 */
internal fun Validator.deleteReachingInWords(verdict: ProverVerdict, name: String): String? {
    if (verdict.checkAddsNothing) return null
    if (name in model.shapes) return "it can delete any '$name'"
    verdict.exampleInWords?.let { example -> return "it can delete a member of '$name', for example when the rule fires for $example" }
    return "the compiler cannot prove it never deletes a member of '$name', because ${verdict.notProvenInWords}"
}

/** The shape or refinement a condition's own fields are read in: the name it gives, or its one base. */
private fun Validator.conditionScope(condition: RefExpr): String? =
    (condition as? RefName)?.name?.takeIf { name -> name in model.shapes || name in model.refinements } ?: model.baseOfExpr(condition)

/** How a diagnostic names a delete: the rule, the shape, and the statement as written. */
internal fun Validator.deleteSiteLabel(site: DeleteSite) =
    "rule '${site.rule.name}' deletes a '${site.shape}' ('delete ${Printer.deletion(site.stmt)}')"
