package velle.validation

import velle.*
import velle.translation.ConditionAnswer
import velle.translation.EnteringReplayed
import velle.translation.Example
import velle.translation.Replay
import velle.translation.TakingIn

// ── V38: the rules keep a limit of one record ────────────────────────────
//
// `never (Owner where count(Refinement where field == this) > 1)` is a constraint the runtime holds at the end
// of every transaction (V12 reads it to accept `(Refinement for x)`). The rules can still tell the system to
// create two members for one owner inside one transaction, and then every request that sets them off is refused
// through no fault of the caller. A rule's firing is chosen at one commit and runs later on the condition it was
// chosen with, which is not read again (evaluation.md, "Processing one commit", steps 5 and 6), so its own
// `not exists` test does not stop it:
//
//   (a) two creating rules can be chosen for one owner at one commit;
//   (b) a rule chosen with a creating rule runs first and, itself or through a rule its commits set off, takes
//       the owner into a creating rule's condition, which then fires before the first creating rule runs.
//
// The solver finds the owner: a record that both rules fire for at one commit. For (b) it is asked first whether
// any rule that can run in between can take a record into a creating rule's condition, and nothing more is done
// when it proves none can. The owner it gives is then made in a system of its own and the rules fire, once in
// each order of sibling firings (`Replay.ofEntering`). Only a limit the runtime then finds broken is an error.
// Where the solver gives no record, or the run keeps the limit, the check says nothing and the constraint stands.
// Rules that fire with nobody asking are not looked at: each reads its condition again before its body (V29).

internal fun Validator.checkRulesKeepOneRecordLimits() {
    for ((never, limit) in oneMemberLimitsByNever()) checkRulesKeep(DeclaredLimit(never, limit))
}

/** A limit of one record with the prohibition that declares it. */
private class DeclaredLimit(val never: NeverDecl, val limit: OneMemberLimit)

/** A creating rule and the record of the base shape it creates, by name. */
private class CreatingRule(val rule: RuleDecl, val created: String)

private fun Validator.checkRulesKeep(declared: DeclaredLimit) {
    val creatingRules = creatingRulesInsideTheCommit(declared.limit)
    val pairMessages = pairsOf(creatingRules).mapNotNull { (first, second) -> pairBreaksTheLimit(declared, first, second) }
    pairMessages.forEach { message -> diagnostics.add(Diagnostic("V38", message)) }
    // a rule that runs between two creating rules already reported would be the same break said twice
    if (pairMessages.isNotEmpty()) return
    for (creatingRule in creatingRules) checkRulesChosenWith(declared, creatingRule, creatingRules)
}

/** The rules that run inside the act's transaction and create a record the limit counts. */
private fun Validator.creatingRulesInsideTheCommit(limit: OneMemberLimit): List<CreatingRule> {
    val countedBases = model.basesOf(limit.refinement)
    return onCommitRules().mapNotNull { rule ->
        rule.creations().firstOrNull { creation -> creation.shape in countedBases }?.let { creation -> CreatingRule(rule, creation.shape) }
    }
}

private fun <Element> pairsOf(elements: List<Element>): List<Pair<Element, Element>> =
    elements.flatMapIndexed { index, first -> elements.drop(index + 1).map { second -> first to second } }

/** A record both rules fire for at one commit, as the solver gave it and the evaluator confirmed it; null when there is none. */
private class OwnerOfBoth(val base: String, val example: Example)

private fun Validator.ownerBothFireFor(first: RuleDecl, second: RuleDecl): OwnerOfBoth? {
    val verdict = (firingTogether(first, second) as? FiringTogether.Asked)?.verdict ?: return null
    val example = (verdict.answer as? ConditionAnswer.ShownWrong)?.example ?: return null
    return OwnerOfBoth(verdict.base, example)
}

/** Step (a): the message when [first] and [second] are chosen for one owner at one commit and the run breaks the limit. */
private fun Validator.pairBreaksTheLimit(declared: DeclaredLimit, first: CreatingRule, second: CreatingRule): String? {
    val owner = ownerBothFireFor(first.rule, second.rule) ?: return null
    val replayed = Replay.ofEntering(model, owner.example, declared.never)
    if (!replayed.brokenInSomeOrder) return null
    return "rules '${first.rule.name}' and '${second.rule.name}' can each create a '${first.created}' for one ${owner.base} at one " +
        "commit, ${owner.example.describedInWords(owner.base)} for example, which leaves two and breaks " +
        "'${declared.never.keyword} (${Printer.prohibitionBody(declared.never)})'; ${whoIsRefused(replayed)}. Make the two " +
        "conditions exclusive, or create the '${first.created}' in one rule"
}

private fun whoIsRefused(replayed: EnteringReplayed): String =
    if (replayed.brokenInEveryOrder) "every request that sets off both is refused"
    else "a request that sets off both is refused or kept by the order the two happen to run in"

/** Step (b): each rule chosen with [creatingRule] that lets a second record be created before [creatingRule] runs. */
private fun Validator.checkRulesChosenWith(declared: DeclaredLimit, creatingRule: CreatingRule, creatingRules: List<CreatingRule>) {
    val chosenWith = onCommitRules().filter { rule -> rule !== creatingRule.rule && !rule.leaving && canCoFire(rule, creatingRule.rule) }
    for (sibling in chosenWith) {
        val message = siblingBreaksTheLimit(declared, creatingRule, sibling, creatingRules) ?: continue
        diagnostics.add(Diagnostic("V38", message))
    }
}

/** A rule that takes a record into the condition of the creating rule [entered]. */
private class TakesIn(val rule: RuleDecl, val entered: CreatingRule)

private fun Validator.siblingBreaksTheLimit(
    declared: DeclaredLimit, creatingRule: CreatingRule, sibling: RuleDecl, creatingRules: List<CreatingRule>,
): String? {
    val owner = ownerBothFireFor(creatingRule.rule, sibling) ?: return null
    val takesIn = firstThatTakesIn(rulesThatRunFrom(sibling), creatingRules) ?: return null
    val replayed = Replay.ofEntering(model, owner.example, declared.never)
    if (!replayed.brokenInSomeOrder) return null
    return "rule '${sibling.name}' can fire at the same commit as rule '${creatingRule.rule.name}' and run before it, and " +
        "${howTheSecondIsCreated(sibling, takesIn, creatingRule, owner.base)}, so two '${creatingRule.created}' are created for one " +
        "${owner.base}, ${owner.example.describedInWords(owner.base)} for example, which breaks " +
        "'${declared.never.keyword} (${Printer.prohibitionBody(declared.never)})'; ${whoIsRefused(replayed)}. Move " +
        "'${sibling.name}' behind the commit with 'after commit', so that '${creatingRule.rule.name}' runs before it"
}

private fun howTheSecondIsCreated(sibling: RuleDecl, takesIn: TakesIn, creatingRule: CreatingRule, ownerBase: String): String {
    val mover = if (takesIn.rule === sibling) "it" else "rule '${takesIn.rule.name}', which its commit sets off,"
    return if (takesIn.entered.rule === creatingRule.rule)
        "$mover takes the $ownerBase back into the condition of '${creatingRule.rule.name}', which fires for it a second time"
    else
        "$mover takes the $ownerBase into the condition of rule '${takesIn.entered.rule.name}', which creates a " +
            "'${takesIn.entered.created}' before '${creatingRule.rule.name}' creates its own"
}

/** [sibling] and every rule inside the transaction its commits set off, in turn: what runs before the next sibling does. */
private fun Validator.rulesThatRunFrom(sibling: RuleDecl): List<RuleDecl> {
    val insideTheCommit = onCommitRules()
    val reached = linkedSetOf(sibling)
    val toFollow = ArrayDeque(listOf(sibling))
    while (toFollow.isNotEmpty()) {
        val firedNext = rulesFiredByCommitsOf(toFollow.removeFirst(), insideTheCommit)
        firedNext.filter { rule -> reached.add(rule) }.forEach { rule -> toFollow.addLast(rule) }
    }
    return reached.toList()
}

/** The first of [rules] the solver does not prove unable to take a record into a creating rule's condition. */
private fun Validator.firstThatTakesIn(rules: List<RuleDecl>, creatingRules: List<CreatingRule>): TakesIn? =
    rules.firstNotNullOfOrNull { rule ->
        creatingRules.firstOrNull { entered -> conditions.canTakeARecordInto(rule, entered.rule) != TakingIn.PROVEN_IT_CANNOT }
            ?.let { entered -> TakesIn(rule, entered) }
    }
