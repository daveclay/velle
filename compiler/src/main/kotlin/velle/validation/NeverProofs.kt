package velle.validation

import velle.*
import velle.proof.ConstraintVerdict
import velle.proof.RuleAgainstConstraint
import velle.proof.ConditionAnswer
import velle.proof.FiringMoment
import velle.proof.ProverVerdict

/**
 * When [rule] can fire: only without a request, on a schedule's tick or behind `after commit`, or also inside a
 * commit's transaction, fired by an act or another rule's commit.
 */
internal fun firingMomentOf(rule: RuleDecl): FiringMoment =
    if (rule.firesOnCommit() && rule.preposition != "after") FiringMoment.ANY else FiringMoment.NO_CALLER

// ── a firing without a request that a constraint forbids (V10, V26, V29) ──
//
// A rule that a request sets off works within the limits the constraints set:
// the runtime turns the request away where the transaction closes, and the
// caller is told. A rule on a schedule, or behind `after commit`, has no
// caller. Its condition and the constraint are both the spec's own
// statements, so a record the rule applies to and the constraint forbids the
// rule's effect for is a case the spec leaves unanswered, and the firing would
// be refused at every tick. The spec is refused when the prover finds a
// sequence of requests that leads to such a firing, and compiles with a
// notice when the prover finds none or cannot tell.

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
 * Notice N1 for [rule], which fires without a request, beside [never], when the prover leaves the question open: it
 * could not follow everything the rule and the constraint read and write, or the constraint is one it does not read.
 * The spec compiles, and the author is told which pair the compiler could not decide.
 */
internal fun Validator.reportLeftOpen(whatTheRuleDoes: String, never: NeverDecl) {
    val constraint = "the '${never.keyword}' (${Printer.constraintBody(never)})"
    diagnostics.add(Diagnostic.notice("N1", "$whatTheRuleDoes, and the compiler could not tell whether $constraint forbids that for a " +
        "record the rule applies to, because it does not follow everything that the rule and the constraint read and write. A firing " +
        "the constraint forbids would be refused at every tick, with no request to turn away (Reference §21)"))
}

/**
 * What the prover says of [rule], which fires without a request, beside [never], reported under [code]: an error when
 * a sequence of requests from an empty system leads to a firing the constraint forbids, notice N1 when the prover
 * finds such a firing only in records that no sequence it tried leads to. The error names the records in the spec's
 * own terms, as [problem] words them, and lists the steps. The question is left open when the prover could not
 * follow the rule or the constraint, or does not answer.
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
                notReachedInWords(verdict.state, verdict.limit, "$constraint forbids what the rule does", verdict.untried) +
                " A firing the constraint forbids would be refused at every tick, with no request to turn away (Reference §21)"))
        }
        ConstraintVerdict.CouldNotTell, ConstraintVerdict.SomeFiringsRefused, ConstraintVerdict.NotAsked -> ProverOutcome.LEFT_OPEN
    }
}

/** What became of a question asked of the prover: kept, reported as an error or a notice, or left open. */
internal enum class ProverOutcome { KEPT, REPORTED, LEFT_OPEN }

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

private fun listed(names: List<String>): String =
    if (names.size <= 2) names.joinToString(" and ") else names.dropLast(1).joinToString(", ") + ", and " + names.last()
