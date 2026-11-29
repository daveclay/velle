package velle.validation

import velle.*
import velle.translation.Condition
import velle.translation.ConditionAnswer
import velle.translation.NotProvenReason
import velle.translation.ProverVerdict

// ── V23–V28: delete (OQ37), the scope of a delete ────────────────────────
//
// Delete is instance-granularity mutation whose legality is derived from
// what the spec proves *using* the instance's existence — never banned by
// category. The boundary principle (Reference §12 "Deletion";
// checks.md V23–V28): a delete errors when it can break
// something the spec proves or declares — never merely because state
// changes; recalculation is drift, the design working. Whether a delete
// can reach a state is asked of the solver, as every comparison of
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
internal fun Validator.deleteReaching(site: DeleteSite, name: String): ProverVerdict = ruleReaching(site.rule, site.stmt.target, name)

/**
 * Whether, when [rule] acts, the record [target] names can be a member of [name], asked of the solver: can the
 * rule's record meet what the rule fires on, and [target] be a member of [name]? A rule that enters its condition acts
 * while its record is in it; a rule that leaves its condition acts after its record has left it (Reference §11, §13).
 * The first base of the rule's condition not proven is the answer.
 */
internal fun Validator.ruleReaching(rule: RuleDecl, target: PathExpr, name: String): ProverVerdict {
    val bases = model.basesOfExpr(rule.condition)
    if (bases.isEmpty()) return ProverVerdict("", ConditionAnswer.NotProven(NotProvenReason.SolverCouldNotTell))
    val whatTheRuleFiresOn = if (rule.leaving) RefNot(rule.condition) else rule.condition
    val targetIsMember = IsExpr(target, "refinement", name)
    val scope = conditionScope(rule.condition)
    return bases.sorted()
        .map { base ->
            val reachedConditions = listOf(Condition.Membership(whatTheRuleFiresOn), Condition.Predicate(targetIsMember, scope ?: base))
            ProverVerdict(base, conditions.canAllHold(base, reachedConditions))
        }
        .firstOrNull { verdict -> !verdict.proven } ?: ProverVerdict.PROVEN_FOR_EVERY_BASE
}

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

/** Does this rule's body delete its own subject? Deleting `this` leaves
 *  every trigger state — the structural disarm (V2/V16). */
internal fun Validator.deletesSubject(rule: RuleDecl): Boolean =
    rule.body.any { it is DeleteStmt && it.target == PathExpr("this") }

/** How a diagnostic names a delete: the rule, the shape, and the statement as written. */
internal fun Validator.deleteSiteLabel(site: DeleteSite) =
    "rule '${site.rule.name}' deletes a '${site.shape}' ('delete ${Printer.expr(site.stmt.target)}')"
