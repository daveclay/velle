package velle.validation

import velle.*
import velle.proof.ProverVerdict

// ── guards: a body that takes its record out of its condition (V2), boundary/apparatus (V4), captures (V7) ─

/**
 * Whether firing [rule] takes its record out of the rule's own condition, asked of the prover (checks.md V2): the condition held before the body; can it hold after? Only "proven"
 * makes the rule guarded. V2, V4, V8, V16, and A4 read this one answer.
 */
internal fun Validator.leavesItsCondition(rule: RuleDecl): ProverVerdict =
    ProverVerdict(model.baseOfExpr(rule.condition) ?: rule.name, conditions.leavesItsCondition(rule))

/**
 * Whether [rule] is guarded: firing it provably takes its record out of its condition. A fault in Velle counts as
 * guarded, since the fault is its own diagnostic and the check that asked adds nothing beside it.
 */
internal fun Validator.isGuarded(rule: RuleDecl): Boolean = leavesItsCondition(rule).checkAddsNothing

/** What the prover answered about whether [rule]'s body takes its record out of its condition. */
internal enum class GuardAnswer { GUARDED, NOT_GUARDED, COULD_NOT_TELL }

/**
 * Whether [rule] is guarded, is shown not to be, or the prover could not tell. A check refuses only a rule shown not
 * to be guarded; for a rule the prover could not judge, the check gives a notice and the spec compiles.
 */
internal fun Validator.guardAnswer(rule: RuleDecl): GuardAnswer {
    val verdict = leavesItsCondition(rule)
    return when {
        verdict.checkAddsNothing -> GuardAnswer.GUARDED
        verdict.couldNotTell -> GuardAnswer.COULD_NOT_TELL
        else -> GuardAnswer.NOT_GUARDED
    }
}

/** The clause after "because" that says why the prover could not tell whether [rule] is guarded. */
internal fun Validator.whyGuardUntold(rule: RuleDecl): String = leavesItsCondition(rule).notProvenInWords ?: ""

/**
 * Whether [rule]'s condition has a part that says something has not happened yet: a conjunct written with `not`.
 * The author's mark that the rule is meant to fire once per record, which V2 then holds the body to.
 */
internal fun Validator.marksItselfGuarded(rule: RuleDecl): Boolean =
    conditionConjuncts(rule.condition).any { conjunct -> conjunct is NotExpr } || hasNegatedPart(rule.condition)

private fun hasNegatedPart(condition: RefExpr): Boolean = when (condition) {
    is RefNot -> true
    is RefAnd -> hasNegatedPart(condition.left) || hasNegatedPart(condition.right)
    is RefName, is RefOr -> false
}

/** Why [verdict] does not make the rule guarded, as a clause: the example that stays in the condition, or what the compiler could not see through. */
private fun whyNotGuarded(verdict: ProverVerdict): String =
    verdict.exampleInWords?.let { example -> "for example $example still meets its condition after the body runs" }
        ?: "the compiler cannot prove its body takes the record out of its condition, because ${verdict.notProvenInWords}"

/**
 * V4: a rule behind the `after commit` boundary needs a guard, so a lost firing is found, and a backup schedule, so it
 * is retried. A rule is guarded when its body provably takes its record out of its condition. A rule whose condition
 * has a `not` part and is not proven is V2's to refuse, with the reason, so V4 does not say it again.
 */
private fun Validator.afterCommitProblem(rule: RuleDecl, verdict: ProverVerdict, noSchedule: Boolean): String? {
    val noGuard = !verdict.proven && !heldToItsGuardByV2(rule)
    val guardFix = "trigger the rule on a guard, a condition its body makes false by creating a record or setting a field"
    return when {
        noGuard && noSchedule -> "rule '${rule.name}' fires 'after commit', in a transaction of its own, so a firing " +
            "can be lost between the commit and the rule, and nothing would find it; $guardFix, " +
            "and add a backup schedule beside 'after commit' (Reference §18)"
        noGuard -> "rule '${rule.name}' fires 'after commit' and on a schedule without a guard, so a lost firing " +
            "would never be found and the schedule would fire it again for every record; $guardFix (Reference §18)"
        noSchedule -> "rule '${rule.name}' fires 'after commit' with a guard but no backup schedule, so a lost " +
            "firing would never be retried; add a schedule beside it, 'after commit, Hourly' (Reference §18)"
        else -> null
    }
}

/**
 * V4 for [rule], which fires `after commit`. When the prover could not tell whether the body takes the record out of
 * its condition, the guard half is a notice and only a missing backup schedule is an error.
 */
private fun Validator.checkAfterCommit(rule: RuleDecl, verdict: ProverVerdict, noSchedule: Boolean) {
    if (verdict.couldNotTell && !heldToItsGuardByV2(rule)) {
        diagnostics.add(Diagnostic.notice("V4", "rule '${rule.name}' fires 'after commit', in a transaction of its own, and the " +
            "compiler could not tell whether its body takes the record out of its condition, because ${verdict.notProvenInWords}. " +
            "If the body does not, a firing lost between the commit and the rule would never be found (Reference §18)"))
        if (noSchedule) diagnostics.add(Diagnostic("V4", "rule '${rule.name}' fires 'after commit' with no backup schedule, so a " +
            "lost firing would never be retried; add a schedule beside it, 'after commit, Hourly' (Reference §18)"))
        return
    }
    afterCommitProblem(rule, verdict, noSchedule)?.let { problem -> diagnostics.add(Diagnostic("V4", problem)) }
}

/** Whether V2 holds [rule] to taking its record out of its condition: its condition has a `not` part and it fires on entering. */
private fun Validator.heldToItsGuardByV2(rule: RuleDecl): Boolean = marksItselfGuarded(rule) && !rule.leaving

internal fun Validator.checkBoundaryAndDisarm(rule: RuleDecl) {
    val schedules = rule.triggers.filter { trigger -> trigger != "commit" }
    val reEvaluates = rule.preposition == "after" || schedules.isNotEmpty()
    if (reEvaluates) {
        val verdict = leavesItsCondition(rule)
        if (!verdict.isFault) {
            if (rule.preposition == "after") checkAfterCommit(rule, verdict, schedules.isEmpty())
            if (heldToItsGuardByV2(rule)) checkDisarm(rule, verdict)
        }
    }
    // V7: a capture-reading rule is transaction-bound
    if (rule.leaving) checkCaptureAcrossBoundary(rule, reEvaluates)
}

/**
 * V2: a rule that can fire again for the same record, after a boundary or on a schedule, and whose condition says
 * something has not happened yet, must take its record out of its condition when it fires. The prover is asked
 * whether the condition can still hold for the record after the body; any condition the body provably makes false is
 * a guard, and deleting the record is one.
 */
private fun Validator.checkDisarm(rule: RuleDecl, verdict: ProverVerdict) {
    if (verdict.checkAddsNothing) return
    if (verdict.couldNotTell) {
        diagnostics.add(Diagnostic.notice("V2", "rule '${rule.name}' says in its condition that something has not happened yet, " +
            "and the compiler could not tell whether its body takes the record out of that condition, because " +
            "${verdict.notProvenInWords}. If the body does not, the rule fires again for the same record (Reference §18)"))
        return
    }
    val message = if (verdict.exampleInWords != null) {
        "rule '${rule.name}' never leaves its trigger state, so it would fire again for the same record: ${whyNotGuarded(verdict)}; " +
            "make the body change what its condition reads so the condition becomes false, for example by creating the record " +
            "a 'not exists' waits for or by setting the field the condition tests (Reference §18)"
    } else {
        "rule '${rule.name}' may never leave its trigger state, so it may fire again for the same record: ${whyNotGuarded(verdict)}; " +
            "write the guard as a condition the compiler can follow, such as a 'not exists' of a record the body creates " +
            "or a field the body sets (Reference §18)"
    }
    diagnostics.add(Diagnostic("V2", message))
}

private fun Validator.checkCaptureAcrossBoundary(rule: RuleDecl, reEvaluates: Boolean) {
    val scope = subjectScope(rule) ?: return
    if (bodyReadsCapturedMember(rule, scope) && reEvaluates)
        diagnostics.add(Diagnostic("V7", "rule '${rule.name}' reads a captured property, which does not survive " +
            "the transaction boundary it declares (Reference §13)"))
}

private fun Validator.bodyReadsCapturedMember(rule: RuleDecl, scope: String): Boolean {
    val capturedNames = model.membersOf(scope).values.filter { it.captured }.map { it.name }.toSet()
    if (capturedNames.isEmpty()) return false
    // a delete's target route is not read for the captured value
    return rule.body.statements().filterNot { it is DeleteStmt }
        .flatMap { statementReadExpressions(it) }
        .any { readsAnyRoot(it, capturedNames) }
}

/** Does [expr] read a path rooted at one of [roots], directly or through its value operands? */
private fun readsAnyRoot(expr: Expr, roots: Set<String>): Boolean =
    if (expr is PathExpr) expr.root in roots
    else valueOperands(expr).any { readsAnyRoot(it, roots) }
