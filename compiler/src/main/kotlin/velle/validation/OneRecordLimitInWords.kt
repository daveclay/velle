package velle.validation

import velle.*
import velle.translation.ProverVerdict

// ── What V38 and A13 say ─────────────────────────────────────────────────
//
// The error says, in this order: the records that get two members, as one condition in the author's words; the
// rules that each create one; the limit that allows one; why each rule's own test for a member does not stop it;
// that the spec does not say which rule creates the member; one fix for each rule; and every condition involved.
// A test that reads other records is said by a fixed pattern, never from the meaning of a name:
// `not exists X for this` is "has no X", `exists X for this` is "has an X", and the limit is "at most one X".

/** Two creating rules both chosen for one record of [base] at one commit; [inner] is the one that never fires alone, if either. */
internal class BothChosen(val base: String, val first: CreatingRule, val second: CreatingRule, val inner: CreatingRule?)

/**
 * A rule chosen with [creating] for one record of [base], [sibling], that runs first and, itself or through [mover],
 * which its commits set off, takes the record into the condition of [entered].
 */
internal class RunningFirst(val base: String, val sibling: RuleDecl, val mover: RuleDecl, val creating: CreatingRule, val entered: CreatingRule) {
    val firesTwice: Boolean get() = entered.rule === creating.rule
}

internal fun Validator.twoRulesInWords(declared: DeclaredLimit, both: BothChosen): String {
    val first = both.first
    val second = both.second
    val records = recordsInWords(both.base, conjunctsOfEither(both.inner?.let { inner -> listOf(inner.rule) } ?: listOf(first.rule, second.rule)), declared)
    val created = "'${first.created}'"
    val lines = mutableListOf<String>()
    lines += "$records gets a $created from two rules, '${first.rule.name}' and '${second.rule.name}'."
    both.inner?.let { inner ->
        val outer = if (inner === first) second else first
        lines += "'${inner.rule.name}' can never take effect: every ${both.base} it fires for also gets a $created from " +
            "'${outer.rule.name}', so every request that sets it off is turned away."
    }
    lines += limitInWords(declared, both.base)
    testsInWords(declared, both.base, created, listOf(first.rule, second.rule))?.let { words -> lines += words }
    lines += "The spec does not say which of the two rules creates the $created."
    lines += "Say which one:"
    lines += "  for '${first.rule.name}' to create the $created, ${narrowingInWords(both.base, winner = first.rule, loser = second.rule)};"
    lines += "  for '${second.rule.name}' to create the $created, ${narrowingInWords(both.base, winner = second.rule, loser = first.rule)}."
    lines += conditionsInvolvedInWords(listOf(first.rule, second.rule))
    return lines.joinToString("\n")
}

internal fun Validator.ruleRunningFirstInWords(declared: DeclaredLimit, running: RunningFirst): String {
    val creating = running.creating.rule
    val entered = running.entered.rule
    val created = "'${running.creating.created}'"
    val records = recordsInWords(running.base, conjunctsOfEither(listOf(running.sibling, creating)), declared)
    val lines = mutableListOf<String>()
    if (running.firesTwice) {
        lines += "$records gets a $created from '${creating.name}' twice. '${creating.name}' creates one for the ${running.base}. " +
            "${moverInWords(running)}, which takes the ${running.base} out of the condition of '${creating.name}' and back in, and " +
            "'${creating.name}' then fires for it a second time."
    } else {
        lines += "$records gets a $created from two rules. '${creating.name}' creates one for the ${running.base}. " +
            "${moverInWords(running)}, which takes the ${running.base} into the condition of '${entered.name}', and " +
            "'${entered.name}' then creates another for the same ${running.base}."
    }
    lines += limitInWords(declared, running.base)
    testsInWords(declared, running.base, created, listOf(creating, entered).distinct())?.let { words -> lines += words }
    if (running.firesTwice) {
        lines += "Say that '${creating.name}' fires once for the ${running.base}: ${afterCommitInWords(running, declared)}."
    } else {
        lines += "The spec does not say which of the two rules creates the $created."
        lines += "Say which one:"
        lines += "  for '${creating.name}' to create the $created, ${afterCommitInWords(running, declared)};"
        lines += "  for '${entered.name}' to create the $created, keep '${creating.name}' from firing for ${Sentences.withArticle(running.base)} that " +
            "'${running.sibling.name}' changes: ${narrowingInWords(running.base, winner = running.sibling, loser = creating)}."
    }
    lines += conditionsInvolvedInWords(listOf(running.sibling, running.mover, creating, entered).distinct())
    return lines.joinToString("\n")
}

internal fun twoRulesCouldNotTellInWords(declared: DeclaredLimit, first: CreatingRule, second: CreatingRule, verdict: ProverVerdict): String =
    "the compiler could not tell whether rules '${first.rule.name}' and '${second.rule.name}' can each create a '${first.created}' " +
        "for one ${verdict.base} at one commit, because ${verdict.notProvenInWords}. If both do, ${declared.written} turns away the " +
        "request that set them off. Make the two conditions exclusive, so that no ${verdict.base} meets both, or create the " +
        "'${first.created}' in one rule"

internal fun ruleRunningFirstCouldNotTellInWords(declared: DeclaredLimit, running: RunningFirst): String =
    "the compiler could not tell whether rule '${running.mover.name}', which runs at the same commit as rule " +
        "'${running.creating.rule.name}', can take the ${running.base} into the condition of '${running.entered.rule.name}' " +
        "before '${running.creating.rule.name}' creates its '${running.creating.created}'. If it can, ${declared.written} turns " +
        "away the request that set them off. Move '${running.sibling.name}' behind the commit with 'after commit', with a " +
        "schedule beside it, so that '${running.creating.rule.name}' runs first"

/** What the rule that runs first does, as "'Forgive' runs first and writes balance = 0", naming the rule its commit sets off when that is the one. */
private fun moverInWords(running: RunningFirst): String {
    val writes = writesInWords(running.mover)
    if (running.mover === running.sibling) return "'${running.sibling.name}' runs first and $writes"
    return "'${running.sibling.name}' runs first, and '${running.mover.name}', which its commit sets off, $writes"
}

private fun writesInWords(rule: RuleDecl): String {
    val assignments = rule.body.filterIsInstance<Assignment>().filter { assignment -> assignment.filter == null }
    if (assignments.isEmpty()) return "changes the record"
    return "writes " + assignments.joinToString(" and ") { assignment -> "${Printer.expr(assignment.target)} = ${Printer.expr(assignment.value)}" }
}

/** The fix that lets the creating rule create the record first: the rule that runs first moved behind the commit. */
private fun Validator.afterCommitInWords(running: RunningFirst, declared: DeclaredLimit): String {
    val sibling = running.sibling
    val moved = "'rule ${sibling.name} when ${conditionAsWritten(sibling.condition)} after commit, Hourly'"
    val tested = hasTheNoMemberTest(running.entered.rule, declared.limit)
    val again = if (running.firesTwice) " again" else ""
    val enteredFindsIt = if (tested) ", and '${running.entered.rule.name}' finds that '${running.creating.created}' and does not fire$again" else ""
    return "make '${sibling.name}' run after the request's transaction: $moved. '${running.creating.rule.name}' then creates its " +
        "'${running.creating.created}' first, before '${sibling.name}' runs$enteredFindsIt. 'Hourly' runs '${sibling.name}' again each " +
        "hour for ${Sentences.withArticle(running.base)} that a lost firing missed"
}

/** A condition as it follows `when` in a rule: a refinement with a `where` in parentheses. */
private fun conditionAsWritten(condition: RefExpr): String =
    if (condition is RefName && condition.where == null) condition.name else "(${Printer.refExpr(condition)})"

/**
 * The fix that lets [winner] create the record where both fire: [loser]'s condition narrowed by the negation of what
 * [winner]'s condition asks beyond [loser]'s. When nothing is left of [loser]'s condition, the fix is to remove it.
 */
private fun Validator.narrowingInWords(base: String, winner: RuleDecl, loser: RuleDecl): String {
    val loserConjuncts = conditionConjuncts(loser.condition)
    val winnerConjuncts = conditionConjuncts(winner.condition)
    if (winnerConjuncts.isEmpty() || loserConjuncts.isEmpty()) return "make the two conditions exclusive, so that no $base meets both"
    val beyond = winnerConjuncts.filter { conjunct -> conjunct !in loserConjuncts }
    val removal = "'${winner.name}' fires for every $base that '${loser.name}' fires for, so remove '${loser.name}'"
    if (beyond.isEmpty()) return removal
    val negation = NotExpr(beyond.reduce { left, right -> Binary("and", left, right) })
    if (noRecordMeets(base, RefAnd(loser.condition, RefName(base, negation)))) return removal
    return "add 'and ${Printer.expr(negation)}' to the condition of '${loser.name}'"
}

/** The conjuncts of the conditions of [rules], each once, in the order the rules ask them. */
private fun Validator.conjunctsOfEither(rules: List<RuleDecl>): List<Expr> =
    rules.flatMap { rule -> conditionConjuncts(rule.condition) }.distinct()

/** The records as the opening of a sentence: "An Account where balance > 5 and balance < 10, and that has no OpenDelinquencyFlag,". */
private fun recordsInWords(base: String, conjuncts: List<Expr>, declared: DeclaredLimit): String {
    val plain = conjuncts.filter { conjunct -> recordTestInWords(conjunct) == null }
    val tests = conjuncts.mapNotNull(::recordTestInWords)
    val opening = Sentences.withArticle(base).replaceFirstChar { letter -> letter.uppercase() }
    val where = if (plain.isEmpty()) "" else " where " + plain.joinToString(" and ") { conjunct -> Printer.expr(conjunct) }
    if (tests.isEmpty()) return opening + where
    if (plain.isEmpty()) return opening + " that " + tests.joinToString(" and ")
    return opening + where + ", and that " + tests.joinToString(" and ") + ","
}

/** A test that reads other records, in words by its pattern: "has no OpenDelinquencyFlag"; null for any other conjunct. */
private fun recordTestInWords(conjunct: Expr): String? {
    if (conjunct is NotExpr) return memberOfItsOwn(conjunct.inner)?.let { member -> "has no $member" }
    return memberOfItsOwn(conjunct)?.let { member -> "has ${Sentences.withArticle(member)}" }
}

/** The shape [test] asks for, when [test] is `exists Shape for this`. */
private fun memberOfItsOwn(test: Expr): String? {
    val exists = test as? ExistsExpr ?: return null
    if (exists.forExpr != PathExpr("this")) return null
    return exists.shape
}

private fun limitInWords(declared: DeclaredLimit, base: String): String =
    "${declared.written} allows ${Sentences.withArticle(base)} at most one ${declared.limit.refinement}."

/** Why each rule's own test for a member does not stop it; null when no rule of [rules] tests for one. */
private fun Validator.testsInWords(declared: DeclaredLimit, base: String, created: String, rules: List<RuleDecl>): String? {
    val testing = rules.filter { rule -> hasTheNoMemberTest(rule, declared.limit) }
    val member = declared.limit.refinement
    return when {
        testing.isEmpty() -> null
        testing.size == 1 && rules.size == 2 -> {
            val other = rules.first { rule -> rule !== testing.single() }
            "'${testing.single().name}' checks that the $base has no $member, but checks the $base before '${other.name}' creates its $created."
        }
        rules.size == 1 -> "'${testing.single().name}' checks that the $base has no $member each time it is chosen, and it is chosen " +
            "again before its first $created is created."
        else -> "Each of the two rules checks that the $base has no $member. Both rules check the same $base before either rule " +
            "creates its $created, so both checks pass, and each rule creates one."
    }
}

/** Whether [rule]'s condition asks `not exists <the counted refinement> for this`. */
private fun Validator.hasTheNoMemberTest(rule: RuleDecl, limit: OneMemberLimit): Boolean =
    conditionConjuncts(rule.condition).any { conjunct -> conjunct is NotExpr && memberOfItsOwn(conjunct.inner) == limit.refinement }

/** Every refinement the conditions of [rules] name, and each rule's condition, one line each, under "The conditions involved:". */
private fun Validator.conditionsInvolvedInWords(rules: List<RuleDecl>): List<String> {
    val refinements = rules.flatMap { rule -> refinementsNamedIn(rule.condition) }.distinct()
    val refinementLines = refinements.map { name -> "  '$name' is ${Printer.refExpr(model.refinements.getValue(name).expr)}" }
    val ruleLines = rules.map { rule -> "  '${rule.name}' fires when ${conditionAsWritten(rule.condition)}" }
    return listOf("The conditions involved:") + refinementLines + ruleLines
}

private fun Validator.refinementsNamedIn(condition: RefExpr): List<String> = when (condition) {
    is RefName -> if (condition.name in model.refinements) listOf(condition.name) + refinementsNamedIn(model.refinements.getValue(condition.name).expr) else emptyList()
    is RefAnd -> refinementsNamedIn(condition.left) + refinementsNamedIn(condition.right)
    is RefOr -> refinementsNamedIn(condition.left) + refinementsNamedIn(condition.right)
    is RefNot -> refinementsNamedIn(condition.inner)
}
