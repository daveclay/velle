package velle.validation

import velle.Diagnostic
import velle.NeverDecl
import velle.Printer
import velle.RuleDecl
import velle.Trigger
import velle.Validator
import velle.proof.ConstraintVerdict
import velle.proof.RuleAgainstConstraint

// ── V41: a rule and a constraint that cannot both take effect ───────────
//
// A rule says "do this when that holds" and a constraint says "this is never so". They contradict each other
// when the rule cannot fire inside an act's transaction without the transaction closing in the state the
// constraint forbids. A constraint that turns some requests away is the logic its author wrote: the rule
// fires for the others, and both statements take effect.
//
// For each rule that fires only inside an act's transaction, and each constraint the rule's body can change,
// the prover is asked (`velle.proof.ConstraintVerdict`): it follows every rule the act's commit sets off and
// judges the rule in the records the requests and the rules can produce, and its error needs a sequence of
// requests from an empty system. When the prover cannot follow the rule or the constraint, and an act's commit
// can set the rule off, the compiler says in a notice that it could not tell, and the spec compiles.

private const val MOST_RULES_IN_A_ROW = 4

internal fun Validator.checkRulesAgainstConstraints() {
    // a spec another check refuses is not asked: its conditions may have no reading for the prover to give
    if (diagnostics.any { diagnostic -> !diagnostic.advisory }) return
    val rulesInside = rulesFiringOnlyInsideATransaction()
    if (rulesInside.isEmpty()) return
    val firedBy = rulesInside.associateWith { rule -> rulesFiredByCommitsOf(rule, rulesInside) }
    for (never in model.nevers.filterNot { never -> model.summaryOfRefExpr(never.target).readsTime || isARefusalReadBeforeAnyRule(never) }) {
        for (rule in rulesInside.filter { rule -> changesWhatItReads(rule, never) }) {
            checkRuleAgainstConstraint(rule, never, rulesInside, firedBy)
        }
    }
}

/** A refusal checked at its request's own commit is not read again after the rules, so no rule can leave its request forbidden by it. */
private fun Validator.isARefusalReadBeforeAnyRule(never: NeverDecl): Boolean =
    model.isOverRequestsOnly(never) && model.nevers.indexOf(never) in doorNevers

/** The rules every firing of which runs inside the transaction of the act that set it off: on commit, with no schedule. */
private fun Validator.rulesFiringOnlyInsideATransaction(): List<RuleDecl> =
    onCommitRules().filter { rule -> rule.triggers.all { trigger -> trigger == "commit" } }

/** [never] read as a rule's condition, so that what can move a record into or out of it is asked as it is of a rule. */
private fun Validator.asACondition(never: NeverDecl, trigger: Trigger): RuleDecl =
    RuleDecl("the constraint ${model.nevers.indexOf(never)} ${trigger.name}", trigger, never.target, null, emptyList(), false, emptyList())

internal fun Validator.changesWhatItReads(rule: RuleDecl, never: NeverDecl): Boolean {
    val entering = asACondition(never, Trigger.ENTRY)
    return possibleCommits.any { commit -> commit.byRule === rule && affects(commit, entering) }
}

/**
 * The prover judges [rule] beside [never] in the records that the requests and the rules can produce: the two
 * contradict each other when a sequence of requests from an empty system leads to a firing, and every firing of the
 * rule ends its transaction in the state the constraint forbids. A question the prover does not answer, or cannot
 * follow, is reported in a notice when an act's commit can set the rule off.
 */
private fun Validator.checkRuleAgainstConstraint(rule: RuleDecl, never: NeverDecl, rulesInside: List<RuleDecl>, firedBy: Map<RuleDecl, List<RuleDecl>>) {
    val pair = "rule '${rule.name}' and the '${never.keyword}' (${Printer.constraintBody(never)})"
    val everyFiringForbidden = "every firing of '${rule.name}' leaves a record in the state the constraint forbids"
    when (val verdict = conditions.constraintVerdict(RuleAgainstConstraint(rule.name, never))) {
        // a request that the constraint turns away is what the constraint is for, and the rule fires for the others
        ConstraintVerdict.Kept, ConstraintVerdict.SomeFiringsRefused -> return
        is ConstraintVerdict.Reached -> diagnostics.add(Diagnostic("V41", "$pair cannot both take effect: $everyFiringForbidden, so " +
            "'${rule.name}' never fires without its request being turned away, and ${stepsLeadInWords(verdict.steps, "such a firing")}. " +
            "Change the condition of '${rule.name}' so that it does not fire then, or change the constraint"))
        is ConstraintVerdict.NotReached -> diagnostics.add(Diagnostic.notice("V41", "$pair may not both take effect. " +
            notReachedInWords(verdict.state, verdict.limit, everyFiringForbidden, verdict.untried)))
        ConstraintVerdict.CouldNotTell, ConstraintVerdict.NotAsked -> {
            // a rule that no act's commit sets off, through the rules the compiler follows, never fires inside an act's transaction
            if (model.exposed.none { act -> rowsFrom(act, rule, rulesInside, firedBy).isNotEmpty() }) return
            diagnostics.add(Diagnostic.notice("V41", "the compiler could not tell whether $pair can both take effect, because it does not " +
                "follow everything that the rule and the constraint read and write"))
        }
    }
}

/** Every row of rules from [act]'s commit that ends at [target], each rule set off by the commit of the one before it. */
private fun Validator.rowsFrom(act: String, target: RuleDecl, rulesInside: List<RuleDecl>, firedBy: Map<RuleDecl, List<RuleDecl>>): List<List<RuleDecl>> {
    val actCommits = possibleCommits.filter { commit -> commit.byRule == null && commit is PossibleCommit.Creates && commit.shape == act }
    val setOffByTheAct = rulesInside.filter { rule -> actCommits.any { commit -> affects(commit, rule) } }
    val rows = mutableListOf<List<RuleDecl>>()
    fun follow(row: List<RuleDecl>) {
        val last = row.last()
        if (last === target) return run { rows += row }
        // a rule met twice, or a row at its longest, is where the compiler stops following
        firedBy.getValue(last).filter { next -> next !in row && row.size < MOST_RULES_IN_A_ROW }.forEach { next -> follow(row + next) }
    }
    setOffByTheAct.forEach { first -> follow(listOf(first)) }
    return rows
}
