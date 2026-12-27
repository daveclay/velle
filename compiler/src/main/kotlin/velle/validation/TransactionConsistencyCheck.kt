package velle.validation

import velle.Diagnostic
import velle.NeverDecl
import velle.Printer
import velle.RuleDecl
import velle.Trigger
import velle.Validator
import velle.proof.ConstraintVerdict
import velle.proof.RuleAgainstConstraint
import velle.translation.AnswerInWords
import velle.translation.ExampleSought
import velle.translation.NotProvenReason
import velle.translation.TransactionAnswer
import velle.translation.TransactionAsked
import velle.translation.TransactionVerdict
import velle.translation.UnknownMet

// ── V41: a rule and a constraint that cannot both take effect ───────────
//
// A rule says "do this when that holds" and a constraint says "this is never so". They contradict each other
// when the rule cannot fire inside an act's transaction without the transaction closing in the state the
// constraint forbids. A constraint that turns some requests away is the logic its author wrote: the rule
// fires for the others, and both statements take effect.
//
// For each rule that fires only inside an act's transaction, and each constraint the rule's body can change,
// the prover is asked first (`velle.proof.ConstraintVerdict`): it follows every rule the act's commit sets off and
// judges the rule in the records the requests and the rules can produce, and its error needs a sequence of
// requests from an empty system. What follows is how the compiler answers a question the prover cannot follow.
//
// The compiler follows every way the rule can come to fire: an act's commit, then each rule its commit sets
// off in turn, up to [MOST_RULES_IN_A_ROW]. The solver is asked of each such row whether a record the
// transaction named is always in the forbidden state once the rule's body has committed
// (`translation/TransactionQuestions.kt`). The row follows one order of firings; rules chosen at one commit
// whose order matters are V15's to refuse.
//
// The rule and the constraint contradict each other when every row that can happen always leaves a
// forbidden record and nothing the compiler did not follow could change that, which is an error. Otherwise,
// when some row always leaves one, or the solver could not tell, the compiler says so in a notice and the
// spec compiles.
//
// A row that keeps the constraint only through a value the translation did not work out, such as a `count`
// over stored records, is run: the runtime is given an example of the row and commits the act as a dry run
// (`translation/Replay.kt`, `ofTransaction`). A run in which the rule fired and the constraint was kept
// shows that both take effect, whatever the translation left out, and nothing is reported. With no such run
// the compiler says in a notice that it could not tell.

private const val MOST_RULES_IN_A_ROW = 4

/** The rows of rules that end at one rule, from one act's commit. */
private class RowsFromAnAct(val act: String, val rows: List<List<RuleDecl>>, val cutShort: Boolean)

/** One row of rules from [act]'s commit, with what the solver said of it. */
private class RowAnswered(val act: String, val answer: TransactionAnswer)

/** What the rows of one rule against one constraint came to. */
private class RowsAnswered(val rows: List<RowAnswered>, val cutShort: Boolean) {
    private fun rowsWith(verdict: TransactionVerdict) = rows.filter { row -> row.answer.verdict == verdict }

    val canKeepIt: Boolean get() = rowsWith(TransactionVerdict.CAN_KEEP_THE_CONSTRAINT).isNotEmpty()
    val alwaysLeavesOne: Boolean get() = rowsWith(TransactionVerdict.ALWAYS_LEAVES_A_FORBIDDEN_RECORD).isNotEmpty()
    val solverCouldNotTell: Boolean get() = rowsWith(TransactionVerdict.COULD_NOT_TELL).isNotEmpty()
    val actsThatAlwaysLeaveOne: List<String> get() = rowsWith(TransactionVerdict.ALWAYS_LEAVES_A_FORBIDDEN_RECORD).map { row -> row.act }.distinct()

    /**
     * The values the translation did not work out in the rows that keep the constraint; empty when one of them
     * met none, since that row keeps it whatever those values are.
     */
    val unknownsOnTheWayToKeepingIt: Set<UnknownMet> get() {
        val keeping = rowsWith(TransactionVerdict.CAN_KEEP_THE_CONSTRAINT).map { row -> row.answer.unknowns }
        return if (keeping.any { unknowns -> unknowns.isEmpty() }) emptySet() else keeping.flatten().toSet()
    }
}

internal fun Validator.checkRulesAgainstConstraints() {
    // a spec another check refuses is not asked: its conditions may have no reading for the solver to give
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

/**
 * Whether [rule] can fire inside an act's transaction and leave no record in the state [never] forbids, when [never]
 * is read where the transaction closes. Asked of a refusal, which is read when the request arrives, this says whether
 * the other reading of the sentence is consistent with the rule too (advisory A11).
 */
internal fun Validator.canFireAndKeepWhenReadAtTheClose(rule: RuleDecl, never: NeverDecl): Boolean {
    val rulesInside = rulesFiringOnlyInsideATransaction()
    if (rule !in rulesInside) return false
    val firedBy = rulesInside.associateWith { other -> rulesFiredByCommitsOf(other, rulesInside) }
    return rowsAnswered(rule, never, rulesInside, firedBy).canKeepIt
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
 * rule ends its transaction in the state the constraint forbids. A question the engine does not answer, or cannot
 * follow, is left to the rows of rules that the compiler follows itself.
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
            notReachedInWords(verdict.state, verdict.limit, everyFiringForbidden)))
        // a question the prover cannot follow is asked as the rows of rules the compiler follows itself, which settle some of those
        ConstraintVerdict.CouldNotTell, ConstraintVerdict.NotAsked -> checkRuleAgainstConstraintByRows(rule, never, rulesInside, firedBy, pair)
    }
}

private fun Validator.checkRuleAgainstConstraintByRows(rule: RuleDecl, never: NeverDecl, rulesInside: List<RuleDecl>, firedBy: Map<RuleDecl, List<RuleDecl>>, pair: String) {
    val answered = rowsAnswered(rule, never, rulesInside, firedBy)
    val couldNotTell = "the compiler could not tell whether $pair can both take effect, because"
    if (answered.canKeepIt) {
        val unknowns = answered.unknownsOnTheWayToKeepingIt
        if (unknowns.isNotEmpty()) diagnostics.add(Diagnostic.notice("V41", "$couldNotTell ${AnswerInWords.notProven(NotProvenReason.ThroughUnknowns(unknowns))}"))
        return
    }
    if (!answered.alwaysLeavesOne && !answered.solverCouldNotTell) return
    val notFollowed = whatWasNotFollowed(rule, never, rulesInside, firedBy, answered)
    if (notFollowed != null) return run { diagnostics.add(Diagnostic.notice("V41", "$couldNotTell $notFollowed")) }
    diagnostics.add(Diagnostic("V41", contradiction(pair, rule, answered.actsThatAlwaysLeaveOne)))
}

private fun contradiction(pair: String, rule: RuleDecl, acts: List<String>): String =
    "$pair cannot both take effect: whenever ${actsInWords(acts)} is committed and '${rule.name}' fires, a record is left in the state the " +
        "constraint forbids, so '${rule.name}' never fires without its request being turned away; change the condition of '${rule.name}' " +
        "so that it does not fire then, or change the constraint"

private fun actsInWords(acts: List<String>): String = acts.joinToString(" or ") { act -> "${if (act.first().lowercaseChar() in "aeiou") "an" else "a"} $act" }

private fun Validator.rowsAnswered(rule: RuleDecl, never: NeverDecl, rulesInside: List<RuleDecl>, firedBy: Map<RuleDecl, List<RuleDecl>>): RowsAnswered {
    val heldBefore = model.nevers.filter { held -> !isRefusal(held) && !model.summaryOfRefExpr(held.target).readsTime }
    val fromEachAct = model.exposed.map { act -> rowsFrom(act, rule, rulesInside, firedBy) }
    val askedOfEachRow = fromEachAct.flatMap { fromAct ->
        val checkedAtItsCommit = doorNevers.map { ordinal -> model.nevers[ordinal] }.filter { door -> fromAct.act in model.basesOfExpr(door.target) }
        fromAct.rows.map { row -> TransactionAsked(fromAct.act, row, never, heldBefore, checkedAtItsCommit) }
    }
    val answered = askedOfEachRow.map { asked -> RowAnswered(asked.act, conditions.firingsAgainstTheConstraint(asked)) }
    return RowsAnswered(withASecondExampleSought(askedOfEachRow, answered), cutShort = fromEachAct.any { fromAct -> fromAct.cutShort })
}

/**
 * When every row that keeps the constraint rests on values the compiler did not work out, each such row is asked
 * once more for an example the runtime is likelier to agree with, until one row keeps it in a run. That search
 * takes more work, so it is made only when the first answers settled nothing.
 */
private fun Validator.withASecondExampleSought(askedOfEachRow: List<TransactionAsked>, answered: List<RowAnswered>): List<RowAnswered> {
    if (answered.any { row -> row.answer.keepsItWithNothingUnknown }) return answered
    for ((place, row) in answered.withIndex()) {
        if (row.answer.verdict != TransactionVerdict.CAN_KEEP_THE_CONSTRAINT) continue
        val askedAgain = askedOfEachRow[place].copy(exampleSought = ExampleSought.TIED_TO_THE_RECORDS_IT_NAMES)
        val answer = conditions.firingsAgainstTheConstraint(askedAgain)
        if (answer.keepsItWithNothingUnknown) return answered.take(place) + RowAnswered(row.act, answer) + answered.drop(place + 1)
    }
    return answered
}

/** Every row of rules from [act]'s commit that ends at [target], each rule set off by the commit of the one before it. */
private fun Validator.rowsFrom(act: String, target: RuleDecl, rulesInside: List<RuleDecl>, firedBy: Map<RuleDecl, List<RuleDecl>>): RowsFromAnAct {
    val actCommits = possibleCommits.filter { commit -> commit.byRule == null && commit is PossibleCommit.Creates && commit.shape == act }
    val setOffByTheAct = rulesInside.filter { rule -> actCommits.any { commit -> affects(commit, rule) } }
    val rows = mutableListOf<List<RuleDecl>>()
    var cutShort = false
    fun follow(row: List<RuleDecl>) {
        val last = row.last()
        if (last === target) return run { rows += row }
        for (next in firedBy.getValue(last)) {
            // a rule met twice, or a row at its longest, is where the compiler stops following
            if (next in row || row.size == MOST_RULES_IN_A_ROW) cutShort = true else follow(row + next)
        }
    }
    setOffByTheAct.forEach { first -> follow(listOf(first)) }
    return RowsFromAnAct(act, rows, cutShort)
}

/**
 * Why the rows asked do not settle that [rule] and [never] contradict each other, as a clause that follows
 * "because"; null when they do settle it.
 */
private fun Validator.whatWasNotFollowed(
    rule: RuleDecl, never: NeverDecl, rulesInside: List<RuleDecl>, firedBy: Map<RuleDecl, List<RuleDecl>>, answered: RowsAnswered,
): String? = when {
    answered.solverCouldNotTell -> AnswerInWords.notProven(NotProvenReason.SolverCouldNotTell)
    answered.cutShort -> "the rules can set each other off in a longer row than the $MOST_RULES_IN_A_ROW the compiler follows"
    answered.actsThatAlwaysLeaveOne.any { act -> !model.closures[act].isNullOrEmpty() } ->
        "${actsInWords(answered.actsThatAlwaysLeaveOne.filter { act -> !model.closures[act].isNullOrEmpty() })} is committed with records of its own, which the compiler does not follow"
    firesInsideAnotherTransaction(rule, rulesInside, firedBy) ->
        "'${rule.name}' can also fire from the commit of a rule that runs on a schedule or after a commit, in a transaction the compiler does not follow"
    else -> ruleThatCanPutItRight(never, rulesInside.filter { other -> other !== rule })?.let { other ->
        "rule '${other.name}' can change what the constraint reads before the transaction closes, and the compiler does not yet follow that"
    }
}

/** Whether a rule that runs in a transaction of its own, on a schedule or after a commit, can set [rule] off, itself or through the rules its commit sets off. */
private fun Validator.firesInsideAnotherTransaction(rule: RuleDecl, rulesInside: List<RuleDecl>, firedBy: Map<RuleDecl, List<RuleDecl>>): Boolean {
    val startingOutside = model.rules.values.filter { other -> other !in rulesInside }.flatMap { other -> rulesFiredByCommitsOf(other, rulesInside) }
    val reached = linkedSetOf<RuleDecl>()
    val toFollow = ArrayDeque(startingOutside)
    while (toFollow.isNotEmpty()) {
        val next = toFollow.removeFirst()
        if (reached.add(next)) toFollow += firedBy.getValue(next)
    }
    return rule in reached
}

/**
 * The first rule inside a transaction that can take a record out of the state [never] forbids, by a write to
 * what it reads, a creation or a deletion that can only move a record out, or a deletion of the record itself.
 * With none, a record once in the forbidden state stays there until the transaction closes. The rule asked about is
 * left out by the caller: every row ends at that rule's whole body, and a row in which the rule fires twice is cut short.
 */
private fun Validator.ruleThatCanPutItRight(never: NeverDecl, rulesInside: List<RuleDecl>): RuleDecl? {
    val leaving = asACondition(never, Trigger.LEAVING)
    val forbiddenBases = model.basesOfExpr(never.target)
    return rulesInside.firstOrNull { rule ->
        possibleCommits.filter { commit -> commit.byRule === rule }.any { commit ->
            canGainSubject(commit, leaving) || (commit is PossibleCommit.Deletes && commit.shape in forbiddenBases)
        }
    }
}
