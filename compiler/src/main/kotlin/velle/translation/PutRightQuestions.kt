package velle.translation

import org.sosy_lab.java_smt.api.BooleanFormula
import velle.Model
import velle.NeverDecl
import velle.RefName
import velle.RuleDecl
import velle.solver.RunningSolver
import velle.solver.Satisfiability

/**
 * The questions that let a constraint be checked where the transaction closes (checks.md V10), each through the
 * translation of one rule's body and each from any state a transaction can be in: the constraint itself is not taken
 * to hold before the body, since a record may be waiting for the rule that puts it right. [heldBefore] are the
 * prohibitions that do hold in every such state. Each answer is true only when the solver proved it.
 */
class PutRightQuestions(private val model: Model, private val solver: RunningSolver, private val heldBefore: List<NeverDecl>) {
    private val booleans = solver.formulas.booleanFormulaManager
    private val integers = solver.formulas.integerFormulaManager

    /**
     * Whether every record [rule]'s body leaves in the state [never] forbids, that was not in it before, enters the
     * condition of [entered] at the body's commit, so that [entered] fires for it inside the same transaction. With
     * [entered] null: whether the body leaves no such record at all.
     */
    fun everyRecordLeftForbiddenEnters(rule: RuleDecl, never: NeverDecl, entered: RuleDecl?): Boolean =
        model.basesOfExpr(rule.condition).sorted().all { base ->
            model.basesOfExpr(never.target).sorted().all { forbiddenBase ->
                noStoredRecordLeftForbidden(rule, base, never, forbiddenBase, entered) && noCreatedRecordLeftForbidden(rule, base, never, forbiddenBase, entered)
            }
        }

    /** Whether [rule], fired for a record from any state, always leaves that record outside the state [never] forbids, or deletes it. */
    fun takesItsRecordOut(rule: RuleDecl, never: NeverDecl): Boolean {
        val forbiddenBases = model.basesOfExpr(never.target)
        return model.basesOfExpr(rule.condition).filter { base -> base in forbiddenBases }.all { base ->
            val body = bodyOf(rule, base)
            val stillForbidden = listOf(body.after.membership(body.subject, never.target), booleans.not(body.subjectDeleted))
            neverHolds(body, stillForbidden)
        }
    }

    private fun noStoredRecordLeftForbidden(rule: RuleDecl, base: String, never: NeverDecl, forbiddenBase: String, entered: RuleDecl?): Boolean {
        val body = bodyOf(rule, base)
        val forbidden = RecordTerm(booleans.makeTrue(), integers.makeVariable("forbidden"), forbiddenBase)
        body.before.records += forbidden
        val notDeleted = body.effects.filterIsInstance<Effect.Deleted>()
            .filter { deleted -> mayBeOf(deleted.shape, forbiddenBase) }
            .map { deleted -> booleans.not(integers.equal(deleted.target.id, forbidden.id)) }
        val leftForbidden = listOf(
            booleans.not(body.before.membership(forbidden, never.target)),
            body.after.membership(forbidden, never.target),
        )
        val doesNotEnter = entered?.takeIf { firing -> forbiddenBase in model.basesOfExpr(firing.condition) }?.let { firing ->
            val entersItsCondition = booleans.and(booleans.not(body.before.membership(forbidden, firing.condition)), body.after.membership(forbidden, firing.condition))
            listOf(booleans.not(entersItsCondition))
        } ?: emptyList()
        return neverHolds(body, leftForbidden + notDeleted + doesNotEnter)
    }

    private fun noCreatedRecordLeftForbidden(rule: RuleDecl, base: String, never: NeverDecl, forbiddenBase: String, entered: RuleDecl?): Boolean {
        val probe = bodyOf(rule, base)
        if (probe.effects.any { effect -> effect is Effect.CreatedSomewhere && mayBeOf(effect.shape, forbiddenBase) }) return false
        val createdCount = probe.effects.count { effect -> effect is Effect.Created && mayBeOf(effect.record.shape, forbiddenBase) }
        return (0 until createdCount).all { index ->
            val body = bodyOf(rule, base)
            val created = body.effects.filterIsInstance<Effect.Created>().filter { effect -> mayBeOf(effect.record.shape, forbiddenBase) }[index].record
            val asCreated = RecordTerm(created.term.present, created.term.id, created.shape)
            // a record the body creates enters every condition it meets afterwards
            val doesNotEnter = entered?.takeIf { firing -> forbiddenBase in model.basesOfExpr(firing.condition) }
                ?.let { firing -> listOf(booleans.not(body.after.membership(asCreated, firing.condition))) } ?: emptyList()
            neverHolds(body, listOf(body.after.membership(asCreated, never.target)) + doesNotEnter)
        }
    }

    private fun mayBeOf(shape: String, forbiddenBase: String): Boolean = shape == forbiddenBase || forbiddenBase in model.basesOf(shape)

    private fun bodyOf(rule: RuleDecl, base: String): TranslatedBody {
        val condition = rule.condition
        // the scope `RuleFiring.conditionScopeName` reads the body in
        val scope = if (condition is RefName && (condition.name in model.shapes || condition.name in model.refinements)) condition.name else base
        return BodyTranslation(model, solver.formulas, solver::neverHolds).of(rule, base, scope)
    }

    /** Whether the body commits with [conditions] holding in no state at all. Only that answer is a proof. */
    private fun neverHolds(body: TranslatedBody, conditions: List<BooleanFormula>): Boolean {
        // stated last, once every record the question names is known
        val held = AssumedProhibitions(model, body.before, heldBefore).statedForEveryRecord()
        return solver.ask(body.succeeded + conditions + held + body.facts, emptyMap()).satisfiability == Satisfiability.NeverHolds
    }
}
