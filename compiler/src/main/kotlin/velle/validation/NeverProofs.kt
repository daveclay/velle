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
 * the body are [never] itself and the ones the runtime guarantees at that moment: at a firing with nobody asking,
 * every prohibition that is not a refusal and reads no clock, since the stored state between two transactions keeps
 * every prohibition; at any other firing, those of them no rule can move ([Validator.doorNevers]).
 */
internal fun Validator.keepsTheProhibition(rule: RuleDecl, never: NeverDecl, moment: FiringMoment = firingMomentOf(rule)): ProverVerdict {
    val base = model.baseOfExpr(rule.condition) ?: rule.name
    return ProverVerdict(base, conditions.keepsTheProhibition(rule, never, moment, assumedProhibitions(never, moment)))
}

private fun Validator.assumedProhibitions(never: NeverDecl, moment: FiringMoment): List<NeverDecl> {
    val heldAtEveryStoredState = model.nevers.filter { prohibition -> !isRefusal(prohibition) && !model.summaryOfRefExpr(prohibition.target).readsTime }
    val held = when (moment) {
        FiringMoment.NO_CALLER -> heldAtEveryStoredState
        FiringMoment.ANY -> heldAtEveryStoredState.filter { prohibition -> model.nevers.indexOf(prohibition) in doorNevers }
    }
    return (listOf(never) + held).distinct()
}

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
