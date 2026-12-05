package velle.validation

import velle.*
import velle.translation.ConditionAnswer
import velle.translation.FiringMoment
import velle.translation.ProverVerdict

// ── whether a rule's firing keeps a `never`, asked of the solver (V10, V26, V29) ─
//
// Each of the three checks names the firings a prohibition's proof must cover:
// V10 the rules that assign a field it reads, V26 the rules that delete a
// record of another shape it reads, V29 the rules that fire with nobody asking
// and create a record it reads. For each, the solver is asked through the
// translation of the rule's body whether the prohibition held before and a
// record it forbids is there after (`translation/NeverQuestions.kt`). Only
// "proven" lets the check pass.

/**
 * When [rule] can fire: only with nobody asking, on a schedule's tick or behind `after commit`, or also inside a
 * commit's transaction, fired by an act or another rule's commit.
 */
internal fun firingMomentOf(rule: RuleDecl): FiringMoment =
    if (rule.firesOnCommit() && rule.preposition != "after") FiringMoment.ANY else FiringMoment.NO_CALLER

/**
 * Whether [rule] firing at [moment] keeps [never], with the solver's answer. The prohibitions taken to hold before
 * the body are [never] itself and the ones the runtime guarantees at that moment, none of which reads the clock. At
 * a firing with nobody asking they are the constraints and guarantees, since the stored state between two
 * transactions keeps every one of them; a refusal is not among them, since no request is in hand. At any other
 * firing they are the prohibitions the runtime checks at the act's own commit ([Validator.doorNevers]) that nothing
 * running between that commit and the firing can move ([holdsWhenFiringInsideATransaction]): the request that set the
 * rule off passed each refusal among them, and still meets it when the rule fires.
 */
internal fun Validator.keepsTheProhibition(rule: RuleDecl, never: NeverDecl, moment: FiringMoment = firingMomentOf(rule)): ProverVerdict {
    val base = model.baseOfExpr(rule.condition) ?: rule.name
    return ProverVerdict(base, conditions.keepsTheProhibition(rule, never, moment, assumedProhibitions(rule, never, moment)))
}

private fun Validator.assumedProhibitions(rule: RuleDecl, never: NeverDecl, moment: FiringMoment): List<NeverDecl> {
    val readingNoClock = model.nevers.filter { prohibition -> !model.summaryOfRefExpr(prohibition.target).readsTime }
    val held = when (moment) {
        FiringMoment.NO_CALLER -> readingNoClock.filter { prohibition -> !isRefusal(prohibition) }
        FiringMoment.ANY -> readingNoClock.filter { prohibition -> holdsWhenFiringInsideATransaction(prohibition, rule) }
    }
    return (listOf(never) + held).distinct()
}

// ── kept where the transaction closes ────────────────────────────────────
//
// A prohibition is checked when a transaction closes, so a rule may leave a
// record in the forbidden state in the middle of one, when the transaction
// always takes it out again. The compiler accepts that on three proofs, each
// asked from any state a transaction can be in, where the guarantee itself is
// not taken to hold (`translation/PutRightQuestions.kt`):
//
//  1. every record the rule leaves forbidden enters, at that commit, the
//     condition of a rule that fires on entry inside the transaction, so that
//     rule fires for it before the transaction closes (evaluation.md,
//     "Processing one commit");
//  2. that rule, fired for a record, always takes it out of the forbidden state;
//  3. every other rule that can fire inside a transaction and change what the
//     prohibition reads leaves no record forbidden that was not so before, or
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
 * The prohibitions that hold at every commit of a transaction: the constraints no rule can move, without [never]
 * itself. A refusal is left out: it is checked at its request's own commit whatever the rules change afterwards.
 */
private fun Validator.heldInsideATransaction(never: NeverDecl): List<NeverDecl> =
    doorNevers.map { ordinal -> model.nevers[ordinal] }.filter { held -> held !== never && !model.isOverRequestsOnly(held) && !model.summaryOfRefExpr(held.target).readsTime }

/**
 * What a message says of a firing the solver did not prove keeps [never]: the example that breaks it, or why the
 * compiler could not tell, as a clause that follows the rule's name.
 */
internal fun whyNotKept(verdict: ProverVerdict): String =
    verdict.exampleInWords?.let { example -> "breaks it: firing for $example, it leaves a record the prohibition forbids" }
        ?: "may break it, and the compiler cannot prove it does not, because ${verdict.notProvenInWords}"

/** Whether the check that asked adds nothing: proven, or a fault in Velle, reported on its own. */
internal val ProverVerdict.keeps: Boolean get() = checkAddsNothing

internal val ProverVerdict.shownWrong: Boolean get() = answer is ConditionAnswer.ShownWrong
