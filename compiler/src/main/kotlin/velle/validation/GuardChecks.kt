package velle.validation

import velle.*
import velle.translation.ProverVerdict
import velle.translation.RepeatChange

// ── guards: a body that takes its record out of its condition (V2), boundary/apparatus (V4), captures (V7) ─

/**
 * Whether firing [rule] takes its record out of the rule's own condition, asked of the solver through the
 * translation of the body (checks.md V2): the condition held before the body; can it hold after? Only "proven"
 * makes the rule guarded, which means it fires once per record. V2, V4, V8, V16, and A4 read this answer; V2 alone
 * also reads [repeatsHarmlessly].
 */
internal fun Validator.leavesItsCondition(rule: RuleDecl): ProverVerdict =
    ProverVerdict(model.baseOfExpr(rule.condition) ?: rule.name, conditions.leavesItsCondition(rule))

/**
 * Whether [rule] is guarded: firing it provably takes its record out of its condition, so it fires once per record.
 * A fault in Velle counts as guarded, since the fault is its own diagnostic and the check that asked adds nothing
 * beside it. A rule that only repeats harmlessly ([repeatsHarmlessly]) is not guarded.
 */
internal fun Validator.isGuarded(rule: RuleDecl): Boolean = leavesItsCondition(rule).checkAddsNothing

/**
 * Whether firing [rule] a second time for the same record, at the same moment, changes nothing but fields declared
 * `tolerates duplication` (checks.md V2): asked of the solver through two firings of the body. Only V2 reads it.
 */
internal fun Validator.repeatsHarmlessly(rule: RuleDecl): ProverVerdict =
    ProverVerdict(model.baseOfExpr(rule.condition) ?: rule.name, conditions.repeatsHarmlessly(rule))

/**
 * V4: a rule behind the `after commit` boundary needs a guard, so a lost firing is found, and a backup schedule, so it
 * is retried. A rule is guarded when its body provably takes its record out of its condition. A rule that fires on
 * entering is V2's to refuse when it is neither guarded nor repeats harmlessly, so V4 asks only for its schedule.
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
        noSchedule -> "rule '${rule.name}' fires 'after commit' with no backup schedule, so a lost " +
            "firing would never be retried; add a schedule beside it, 'after commit, Hourly' (Reference §18)"
        else -> null
    }
}

/** Whether V2 holds [rule] to firing once per record or repeating harmlessly: it can fire again, and it fires on entering. */
private fun Validator.heldToItsGuardByV2(rule: RuleDecl): Boolean = !rule.leaving

internal fun Validator.checkBoundaryAndDisarm(rule: RuleDecl) {
    val schedules = rule.triggers.filter { trigger -> trigger != "commit" }
    val reEvaluates = rule.preposition == "after" || schedules.isNotEmpty()
    if (reEvaluates) {
        val verdict = leavesItsCondition(rule)
        if (!verdict.isFault) {
            if (rule.preposition == "after") afterCommitProblem(rule, verdict, schedules.isEmpty())?.let { problem -> diagnostics.add(Diagnostic("V4", problem)) }
            if (heldToItsGuardByV2(rule)) checkFiresOnceOrRepeatsHarmlessly(rule, verdict)
        }
    }
    // V7: a capture-reading rule is transaction-bound
    if (rule.leaving) checkCaptureAcrossBoundary(rule, reEvaluates)
}

/**
 * V2: a rule that can fire again for the same record, after a boundary or on a schedule, must either take its record
 * out of its condition when it fires ([leaves], any condition the body provably makes false, deleting the record
 * included) or change nothing when it fires again ([repeatsHarmlessly]), apart from fields declared
 * `tolerates duplication`. Nothing about the spelling of the condition decides which rules are held.
 */
private fun Validator.checkFiresOnceOrRepeatsHarmlessly(rule: RuleDecl, leaves: ProverVerdict) {
    if (leaves.checkAddsNothing) return
    val repeat = repeatsHarmlessly(rule)
    if (repeat.checkAddsNothing) return
    diagnostics.add(Diagnostic("V2", repeatMessage(rule, leaves, repeat)))
}

private const val GUARD_FIX = "give the rule a condition its body makes false, so it fires once per record (Reference §18)"

/** [GUARD_FIX] with the guard that fits a body that creates [shape]. */
private fun guardFixFor(shape: String) =
    "give the rule a condition its body makes false, such as a 'not exists' of the $shape it creates, so it fires once per record (Reference §18)"

/** The V2 message: the record the rule fires for again and what the second firing changes, or why neither could be proven. */
private fun repeatMessage(rule: RuleDecl, leaves: ProverVerdict, repeat: ProverVerdict): String {
    val opening = "rule '${rule.name}' would fire again for the same record and change it again"
    val stays = repeat.exampleInWords?.let { example -> "for example $example still meets its condition after the body runs" }
    return when (val change = repeat.repeatChange) {
        is RepeatChange.FieldChanged ->
            "$opening: $stays, and firing again changes '${change.shape}.${change.field}' from ${valueOrNone(change.before)} " +
                "to ${valueOrNone(change.after)}; $GUARD_FIX, or, if the business accepts the repeat, declare " +
                "'${change.field}' with 'tolerates duplication' (Reference §19)"
        is RepeatChange.RecordCreated ->
            "$opening: $stays, and firing again creates another ${change.shape}; ${guardFixFor(change.shape)}"
        is RepeatChange.RecordDeleted ->
            "$opening: $stays, and firing again deletes another ${change.shape}; $GUARD_FIX"
        is RepeatChange.Failed ->
            "$opening: $stays, and firing again fails, so the rule would be refused each time it fires for the record again; $GUARD_FIX"
        null ->
            "rule '${rule.name}' may fire again for the same record and change it again: ${whyNotProven(leaves, repeat)}; $GUARD_FIX, " +
                "or, if the business accepts the repeat, declare each field the body changes with 'tolerates duplication' (Reference §19)"
    }
}

/** Why neither question was proven, as a clause: the record that stays in its condition when there is one, and why the repeat was not proven. */
private fun whyNotProven(leaves: ProverVerdict, repeat: ProverVerdict): String {
    val repeatReason = repeat.notProvenInWords
    val example = leaves.exampleInWords
        ?: return "the compiler cannot prove its body takes the record out of its condition, nor that firing it again changes nothing, because $repeatReason"
    return "for example $example still meets its condition after the body runs, and the compiler cannot prove that firing it again changes nothing, because $repeatReason"
}

private fun valueOrNone(value: Value?): String = if (value == null || value == Value.VNone) "none" else velle.translation.printedValue(value)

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
