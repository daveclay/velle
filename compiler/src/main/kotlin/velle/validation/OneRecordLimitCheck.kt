package velle.validation

import velle.*
import velle.translation.ConditionAnswer
import velle.translation.TakingIn

// ── V38: the rules keep a limit of one record ────────────────────────────
//
// `never (Owner where count(Refinement where field == this) > 1)` is a constraint the runtime holds at the end
// of every transaction (V12 reads it to accept `(Refinement for x)`). The rules can still create two members for
// one owner inside one transaction, and then the request that set them off is refused though its caller asked for
// nothing the business forbids. Such a spec has no reading an author could have meant: the spec does not say which
// rule creates the one record. A rule's firing is chosen at one commit and runs later on the condition it was
// chosen with, which is not read again (evaluation.md, "Processing one commit", steps 5 and 6), so its own
// `not exists` test does not stop it. Two cases:
//
//   (a) two rules that create a member for their own record can be chosen for one owner at one commit;
//   (b) a rule chosen with a creating rule runs first and, itself or through a rule its commits set off, takes
//       its own record into a creating rule's condition, which then fires before the first creating rule runs.
//
// Both are decided from the conditions and the bodies, by the solver: (a) asks whether one record can meet both
// conditions at one commit, and (b) asks whether the rule's body can take its own record, chosen with the creating
// rule, into the other creating rule's condition. A record shown is an error; an answer the solver could not give
// is advisory A13. Rules that fire without a request are not looked at: each reads its condition again before its
// body (V29). The words of the messages are in `OneRecordLimitInWords.kt`.

internal fun Validator.checkRulesKeepOneRecordLimits() {
    for ((never, limit) in oneMemberLimitsByNever()) checkRulesKeep(DeclaredLimit(never, limit))
}

/** A limit of one record with the prohibition that declares it. */
internal class DeclaredLimit(val never: NeverDecl, val limit: OneMemberLimit) {
    /** The prohibition as the author wrote it, between quotes. */
    val written: String get() = "'${never.keyword} (${Printer.prohibitionBody(never)})'"
}

/** A rule that creates a record the limit counts, for its own record, and the shape it creates. */
internal class CreatingRule(val rule: RuleDecl, val created: String)

/** Two creating rules under one limit. */
private data class TwoCreatingRules(val first: CreatingRule, val second: CreatingRule)

private fun Validator.checkRulesKeep(declared: DeclaredLimit) {
    val creatingRules = creatingRulesForTheirOwnRecord(declared.limit)
    val reportedPairs = twoCreatingRulesOf(creatingRules).filter { pair -> reportedTwoCreatingRules(declared, pair) }
    // a rule that runs between two creating rules already reported would be the same break said twice
    if (reportedPairs.isNotEmpty()) return
    for (creatingRule in creatingRules) checkRulesChosenWith(declared, creatingRule, creatingRules)
}

/** The rules that run inside the act's transaction and create a record the limit counts for the record they fire for. */
private fun Validator.creatingRulesForTheirOwnRecord(limit: OneMemberLimit): List<CreatingRule> {
    val countedBases = model.basesOf(limit.refinement)
    return onCommitRules()
        .filter { rule -> limit.owner in model.basesOfExpr(rule.condition) }
        .mapNotNull { rule ->
            rule.creations()
                .firstOrNull { creation -> creation.shape in countedBases && createsForItsOwnRecord(creation, limit.field) }
                ?.let { creation -> CreatingRule(rule, creation.shape) }
        }
}

/** Whether [creation] sets the field the limit counts by, [field], to the record the rule fires for. */
private fun createsForItsOwnRecord(creation: Creation, field: String): Boolean {
    val ownRecord = PathExpr("this")
    if (creation.forExpr == ownRecord) return true
    return creation.fields.any { initial -> initial.name == field && initial.value == ownRecord }
}

private fun twoCreatingRulesOf(creatingRules: List<CreatingRule>): List<TwoCreatingRules> =
    creatingRules.flatMapIndexed { index, first -> creatingRules.drop(index + 1).map { second -> TwoCreatingRules(first, second) } }

/**
 * Case (a): reports [pair] when the solver shows a record both rules are chosen for at one commit, or gives the
 * advisory when it could not tell. True when something was reported.
 */
private fun Validator.reportedTwoCreatingRules(declared: DeclaredLimit, pair: TwoCreatingRules): Boolean {
    val verdict = (firingTogether(pair.first.rule, pair.second.rule) as? FiringTogether.Asked)?.verdict ?: return false
    if (verdict.checkAddsNothing) return false
    if (verdict.answer !is ConditionAnswer.ShownWrong) {
        diagnostics.add(Diagnostic("A13", twoRulesCouldNotTellInWords(declared, pair.first, pair.second, verdict), advisory = true))
        return true
    }
    val bothChosen = BothChosen(verdict.base, pair.first, pair.second, oneInsideTheOther(verdict.base, pair.first, pair.second))
    diagnostics.add(Diagnostic("V38", twoRulesInWords(declared, bothChosen)))
    return true
}

/** The rule whose condition every record of the other rule's condition meets, so that it never fires alone; null when neither. */
private fun Validator.oneInsideTheOther(base: String, first: CreatingRule, second: CreatingRule): CreatingRule? = when {
    insideTheOther(base, first.rule, second.rule) -> first
    insideTheOther(base, second.rule, first.rule) -> second
    else -> null
}

/** Whether every record of [base] that meets the condition of [inner] meets the condition of [outer] too. */
private fun Validator.insideTheOther(base: String, inner: RuleDecl, outer: RuleDecl): Boolean =
    noRecordMeets(base, RefAnd(inner.condition, RefNot(outer.condition)))

/** Whether the solver proves that no record of [base] meets [condition], as V39 asks of a condition. */
internal fun Validator.noRecordMeets(base: String, condition: RefExpr): Boolean =
    conditions.canAllHold(base, listOf(velle.translation.Condition.Membership(condition))) == ConditionAnswer.Proven

/** Case (b): each rule chosen with [creatingRule] that lets a second record be created for the same owner. */
private fun Validator.checkRulesChosenWith(declared: DeclaredLimit, creatingRule: CreatingRule, creatingRules: List<CreatingRule>) {
    val chosenWith = onCommitRules().filter { rule -> rule !== creatingRule.rule && !rule.leaving && canCoFire(rule, creatingRule.rule) }
    for (sibling in chosenWith) reportRuleRunningFirst(declared, creatingRule, sibling, creatingRules)
}

private fun Validator.reportRuleRunningFirst(declared: DeclaredLimit, creatingRule: CreatingRule, sibling: RuleDecl, creatingRules: List<CreatingRule>) {
    val found = firstThatTakesItsRecordIn(sibling, creatingRule, creatingRules) ?: return
    val base = model.baseOfExpr(creatingRule.rule.condition) ?: declared.limit.owner
    val runningFirst = RunningFirst(base, sibling, found.rule, creatingRule, found.entered)
    when (found.answer) {
        TakingIn.COULD_NOT_TELL -> diagnostics.add(Diagnostic("A13", ruleRunningFirstCouldNotTellInWords(declared, runningFirst), advisory = true))
        else -> diagnostics.add(Diagnostic("V38", ruleRunningFirstInWords(declared, runningFirst)))
    }
}

/** A rule the solver does not prove unable to take its own record into the condition of [entered], with its answer. */
private class TakesItsRecordIn(val rule: RuleDecl, val entered: CreatingRule, val answer: TakingIn)

/**
 * The first rule, of [sibling] and every rule its commits set off in turn, that can take its own record into a
 * creating rule's condition. [sibling] is asked of a record also chosen for [creatingRule], since the two fire for
 * one record at one commit; a rule set off later is asked of its own record alone.
 */
private fun Validator.firstThatTakesItsRecordIn(sibling: RuleDecl, creatingRule: CreatingRule, creatingRules: List<CreatingRule>): TakesItsRecordIn? =
    rulesThatRunFrom(sibling).firstNotNullOfOrNull { rule ->
        val chosenWith = if (rule === sibling) creatingRule.rule else null
        creatingRules.firstNotNullOfOrNull { entered ->
            val answer = conditions.canTakeItsOwnRecordInto(rule, entered.rule, chosenWith)
            if (answer == TakingIn.PROVEN_IT_CANNOT) null else TakesItsRecordIn(rule, entered, answer)
        }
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
