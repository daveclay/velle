package velle.validation

import velle.*
import velle.proof.ConstraintVerdict
import velle.proof.RuleAgainstConstraint
import velle.translation.ConditionAnswer
import velle.translation.FiringMoment
import velle.translation.ProverVerdict

// ── whether a rule's firing keeps a `never`, asked of the solver (V10, V26, V29) ─
//
// Each of the three checks names the firings a constraint's proof must cover:
// V10 the rules that assign a field it reads, V26 the rules that delete a
// record of another shape it reads, V29 the rules that fire without a request
// and create a record it reads. For each, the solver is asked through the
// translation of the rule's body whether the constraint held before and a
// record it forbids is there after (`translation/NeverQuestions.kt`). Only
// "proven" lets the check pass.

/**
 * When [rule] can fire: only without a request, on a schedule's tick or behind `after commit`, or also inside a
 * commit's transaction, fired by an act or another rule's commit.
 */
internal fun firingMomentOf(rule: RuleDecl): FiringMoment =
    if (rule.firesOnCommit() && rule.preposition != "after") FiringMoment.ANY else FiringMoment.NO_CALLER

/**
 * Whether [rule] firing at [moment] keeps [never], with the solver's answer. The constraints taken to hold before
 * the body are [never] itself and the ones the runtime guarantees at that moment, none of which reads the clock. At
 * a firing without a request they are the constraints, since the stored state between two
 * transactions keeps every one of them; a refusal is not among them, since no request is in hand. At any other
 * firing they are the constraints the runtime checks at the act's own commit ([Validator.doorNevers]) that nothing
 * running between that commit and the firing can move ([holdsWhenFiringInsideATransaction]): the request that set the
 * rule off passed each refusal among them, and still meets it when the rule fires.
 */
internal fun Validator.keepsTheConstraint(rule: RuleDecl, never: NeverDecl, moment: FiringMoment = firingMomentOf(rule)): ProverVerdict {
    val base = model.baseOfExpr(rule.condition) ?: rule.name
    return ProverVerdict(base, conditions.keepsTheConstraint(rule, never, moment, assumedConstraints(rule, never, moment)))
}

/** Whether every firing of [rule] without a request leaves the record it fired for in the state [never] forbids. */
internal fun Validator.everyFiringLeavesItsRecordForbidden(rule: RuleDecl, never: NeverDecl): Boolean =
    conditions.everyFiringLeavesItsRecordForbidden(rule, never, assumedConstraints(rule, never, FiringMoment.NO_CALLER))

/** Whether every firing of [rule] without a request leaves every record [pointing] names in the state [never] forbids. */
internal fun Validator.everyFiringLeavesTheRecordsPointingAtItForbidden(rule: RuleDecl, never: NeverDecl, pointing: velle.translation.RecordsPointingAtTheRule): Boolean =
    conditions.everyFiringLeavesTheRecordsPointingAtItForbidden(rule, never, assumedConstraints(rule, never, FiringMoment.NO_CALLER), pointing)

private fun Validator.assumedConstraints(rule: RuleDecl, never: NeverDecl, moment: FiringMoment): List<NeverDecl> {
    val readingNoClock = model.nevers.filter { constraint -> !model.summaryOfRefExpr(constraint.target).readsTime }
    val held = when (moment) {
        FiringMoment.NO_CALLER -> readingNoClock.filter { constraint -> !isRefusal(constraint) }
        FiringMoment.ANY -> readingNoClock.filter { constraint -> holdsWhenFiringInsideATransaction(constraint, rule) }
    }
    return (listOf(never) + held).distinct()
}

// ── kept where the transaction closes ────────────────────────────────────
//
// A constraint is checked when a transaction closes, so a rule may leave a
// record in the forbidden state in the middle of one, when the transaction
// always takes it out again. The compiler accepts that on three proofs, each
// asked from any state a transaction can be in, where the constraint itself is
// not taken to hold (`translation/PutRightQuestions.kt`):
//
//  1. every record the rule leaves forbidden enters, at that commit, the
//     condition of a rule that fires on entry inside the transaction, so that
//     rule fires for it before the transaction closes (evaluation.md,
//     "Processing one commit");
//  2. that rule, fired for a record, always takes it out of the forbidden state;
//  3. every other rule that can fire inside a transaction and change what the
//     constraint reads leaves no record forbidden that was not so before, or
//     is itself put right by 1 and 2.
//
// Then each record in the forbidden state has a firing waiting that takes it
// out, at every commit of the transaction, and none is left when it closes.

/** Whether [rule], which the proof of one firing did not show to keep [never], keeps it where the transaction closes. */
internal fun Validator.keptWhereTheTransactionCloses(rule: RuleDecl, never: NeverDecl): Boolean {
    if (model.summaryOfRefExpr(never.target).readsTime) return false
    if (!isPutRight(rule, never)) return false
    val othersInsideATransaction = model.rules.values.filter { other -> other !== rule && firingMomentOf(other) == FiringMoment.ANY && changesWhatItReads(other, never) }
    return othersInsideATransaction.all { other -> conditions.everyRecordLeftForbiddenEnters(other, never, null, heldInsideATransaction(never)) || isPutRight(other, never) }
}

/** Whether some rule fires inside the transaction for every record [rule] leaves in the state [never] forbids, and takes it out. */
private fun Validator.isPutRight(rule: RuleDecl, never: NeverDecl): Boolean {
    val held = heldInsideATransaction(never)
    return model.rules.values.any { puttingRight ->
        puttingRight !== rule && firesForEveryEntrantInsideTheTransaction(puttingRight) &&
            possibleCommits.any { commit -> commit.byRule === rule && affects(commit, puttingRight) } &&
            conditions.everyRecordLeftForbiddenEnters(rule, never, puttingRight, held) &&
            conditions.takesItsRecordOut(puttingRight, never, held) &&
            conditions.everyRecordLeftForbiddenEnters(puttingRight, never, null, held)
    }
}

/** A rule that fires once for each record entering its condition, at the commit that takes it in and inside that commit's transaction. */
private fun firesForEveryEntrantInsideTheTransaction(rule: RuleDecl): Boolean =
    rule.trigger == Trigger.ENTRY && firingMomentOf(rule) == FiringMoment.ANY && !rule.toleratesLoss

/**
 * The constraints that hold at every commit of a transaction: the constraints no rule can move, without [never]
 * itself. A refusal is left out: it is checked at its request's own commit whatever the rules change afterwards.
 */
private fun Validator.heldInsideATransaction(never: NeverDecl): List<NeverDecl> =
    doorNevers.map { ordinal -> model.nevers[ordinal] }.filter { held -> held !== never && !model.isOverRequestsOnly(held) && !model.summaryOfRefExpr(held.target).readsTime }

// ── a firing without a request that a constraint forbids (V10, V26, V29) ──
//
// A rule that a request sets off works within the limits the constraints set:
// the runtime turns the request away where the transaction closes, and the
// caller is told. A rule on a schedule, or behind `after commit`, has no
// caller. Its condition and the constraint are both the spec's own
// statements, so a record the rule applies to and the constraint forbids the
// rule's effect for is a case the spec leaves unanswered, and the firing would
// be refused at every tick. The spec is refused when the solver shows such a
// record, and compiles with a note when the solver cannot tell.

/** Whether [rule] can fire without a request: on a schedule's tick, or behind the `after commit` boundary. */
internal fun firesWithoutARequest(rule: RuleDecl): Boolean = schedulesOf(rule).isNotEmpty() || rule.preposition == "after"

/** The schedules [rule] fires on, empty for a rule fired only by a commit. */
internal fun schedulesOf(rule: RuleDecl): List<String> = rule.triggers.filter { trigger -> trigger != "commit" }

/** When [rule] fires, in a message: "on the schedule Nightly, which no request sets off", or "after commit, once the request's transaction has closed". */
internal fun whenTheRuleFiresWithoutARequest(rule: RuleDecl): String {
    val schedules = schedulesOf(rule)
    return if (schedules.isNotEmpty()) "on the schedule ${schedules.joinToString(", ")}, which no request sets off" else "after commit, once the request's transaction has closed"
}

/**
 * Reports what the solver answered of [rule], which fires without a request, and [never]: an error when the
 * solver showed a record the rule applies to and the constraint forbids the rule's effect for, a note when the
 * solver could not tell. [whatTheRuleDoes] opens the message, as "rule 'CancelUnpaid' creates a 'Cancellation' on
 * Nightly without a request". Nothing is reported for a [verdict] that keeps the constraint.
 */
internal fun Validator.reportFiringWithoutARequest(
    code: String, whatTheRuleDoes: String, rule: RuleDecl, never: NeverDecl, verdict: ProverVerdict,
    problem: (RuleDecl, NeverDecl) -> ProblemInWords = { _, _ -> ProblemInWords.ShapesAlone },
) {
    if (verdict.keeps) return
    val constraint = "the '${never.keyword}' (${Printer.constraintBody(never)})"
    val recordsOfTheCase = verdict.recordsOfTheCaseInWords
    if (recordsOfTheCase == null) {
        // notice N1: the spec compiles, and the author is told which pair the compiler could not decide
        diagnostics.add(Diagnostic.notice("N1", "$whatTheRuleDoes, and the compiler could not tell whether $constraint forbids that for a " +
            "record the rule applies to, because ${verdict.notProvenInWords}. A firing the constraint forbids would be refused at " +
            "every tick, with no request to turn away (Reference §21)"))
        return
    }
    diagnostics.add(Diagnostic(code, "$whatTheRuleDoes, and $constraint forbids that for " +
        "${forWhichRecords(problem(rule, never), rule, recordsOfTheCase)} No request is there to be turned away, so the firing would be refused at every tick. Say what happens " +
        "to such a record: condition '${rule.name}' so that the rule leaves the record alone, or add a constraint under which the " +
        "record cannot exist (Reference §21)"))
}

/**
 * What the prover says of [rule], which fires without a request, beside [never], reported under [code]: an error when
 * a sequence of requests from an empty system leads to a firing the constraint forbids, notice N1 when the prover
 * finds such a firing only in records that no sequence it tried leads to. The error names the records in the spec's
 * own terms, as [problem] words them, and lists the steps. The check asks its own question when the prover could not
 * follow the rule or the constraint, searched for no sequence, or does not answer.
 */
internal fun Validator.askTheProver(
    code: String, whatTheRuleDoes: String, rule: RuleDecl, never: NeverDecl,
    problem: (RuleDecl, NeverDecl) -> ProblemInWords = { _, _ -> ProblemInWords.ShapesAlone },
): ProverOutcome {
    val constraint = "the '${never.keyword}' (${Printer.constraintBody(never)})"
    return when (val verdict = conditions.constraintVerdict(RuleAgainstConstraint(rule.name, never))) {
        ConstraintVerdict.Kept -> ProverOutcome.KEPT
        is ConstraintVerdict.Reached -> ProverOutcome.REPORTED.also {
            val records = RecordsOfTheFiring.of(problem(rule, never), rule)
            diagnostics.add(Diagnostic(code, "$whatTheRuleDoes, and $constraint forbids that for ${records.which}, and " +
                "${stepsLeadInWords(verdict.steps, "such a firing")}.${records.afterTheSteps} No request is there to be turned away, so the firing " +
                "would be refused at every tick. Say what happens to such a record: condition '${rule.name}' so that the rule leaves the record alone, " +
                "or add a constraint under which the record cannot exist (Reference §21)"))
        }
        is ConstraintVerdict.NotReached -> ProverOutcome.REPORTED.also {
            diagnostics.add(Diagnostic.notice("N1", "$whatTheRuleDoes, and $constraint may forbid that. " +
                notReachedInWords(verdict.state, verdict.limit, "$constraint forbids what the rule does") +
                " A firing the constraint forbids would be refused at every tick, with no request to turn away (Reference §21)"))
        }
        ConstraintVerdict.CouldNotTell, ConstraintVerdict.SomeFiringsRefused, ConstraintVerdict.NotAsked -> ProverOutcome.LEFT_TO_THE_CHECK
    }
}

/** What became of a question asked of the prover: kept, reported as an error or a notice, or left to the check's own question. */
internal enum class ProverOutcome { KEPT, REPORTED, LEFT_TO_THE_CHECK }

/**
 * The records an error of the prover names: [which] ends the error's first clause, such as "a DormantAccount where
 * balance > 0", and [afterTheSteps] is a sentence after the steps, or nothing.
 */
private data class RecordsOfTheFiring(val which: String, val afterTheSteps: String) {
    companion object {
        fun of(problem: ProblemInWords, rule: RuleDecl): RecordsOfTheFiring = when (problem) {
            is ProblemInWords.Records -> RecordsOfTheFiring(problem.words, "")
            is ProblemInWords.FieldsLeftOpen -> RecordsOfTheFiring("a record the rule applies to", " The constraint reads ${listed(problem.fields)}, " +
                "and the condition of '${rule.name}' says nothing about ${if (problem.fields.size == 1) "that field" else "those fields"}.")
            ProblemInWords.ShapesAlone -> RecordsOfTheFiring("a record the rule applies to", "")
        }
    }
}

/** The end of the error's first sentence and what follows it about the records: which records the constraint forbids the firing for. */
private fun forWhichRecords(problem: ProblemInWords, rule: RuleDecl, shapesInvolved: String): String = when (problem) {
    is ProblemInWords.Records -> "${problem.words}. The shapes involved: $shapesInvolved."
    is ProblemInWords.FieldsLeftOpen -> "a record the rule applies to: $shapesInvolved. The constraint reads ${listed(problem.fields)}, " +
        "and the condition of '${rule.name}' says nothing about ${if (problem.fields.size == 1) "that field" else "those fields"}."
    ProblemInWords.ShapesAlone -> "a record the rule applies to: $shapesInvolved."
}

private fun listed(names: List<String>): String =
    if (names.size <= 2) names.joinToString(" and ") else names.dropLast(1).joinToString(", ") + ", and " + names.last()

/** Whether the check that asked adds nothing: proven, or a fault in Velle, reported on its own. */
internal val ProverVerdict.keeps: Boolean get() = checkAddsNothing
