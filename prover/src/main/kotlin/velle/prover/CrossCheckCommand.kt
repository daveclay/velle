package velle.prover

import velle.prover.conditions.Conditions
import velle.prover.map.RefinementMap
import velle.prover.tableau.CheckOutcome
import velle.prover.tableau.Moment
import velle.prover.tableau.RefusalKind
import velle.prover.tableau.RefusalFinding
import velle.prover.tableau.Refusals
import velle.prover.tableau.Tableau
import java.io.File

private const val CROSS_CHECK_EXAMPLES = "../examples"

/**
 * Asks the questions of the refinement map, and the question of whether each refinement and each rule can hold, under every setting
 * of the constraints, for one spec or for every example spec. Every `Possible` verdict of a branch with no count or sum is turned into
 * an example from the sketch and the witness of the comparisons, and the independent evaluator checks the example. The program prints
 * every verdict that the evaluator disagrees with, together with the example.
 */
fun crossCheck(specPath: String?) {
    val specs = if (specPath != null) listOf(File(specPath))
    else File(CROSS_CHECK_EXAMPLES).walkTopDown().filter { it.extension == "velle" }.sorted().toList()
    var checked = 0
    var closed = 0
    var disagreements = 0
    var unchecked = 0
    val reasons = java.util.TreeMap<String, Int>()
    for (spec in specs) {
        val conditions = try { Conditions(loadModel(spec)) } catch (exception: Exception) {
            println("${spec.nameWithoutExtension}: does not load: ${exception.message?.lineSequence()?.firstOrNull()}")
            continue
        }
        for (moment in listOf(Moment.Anytime, Moment.DuringTransaction, Moment.AtRest)) {
            val tableau = Tableau(conditions, moment = moment)
            RefinementMap.build(conditions, spec.nameWithoutExtension, tableau, useFacts = false)
            for (refinement in conditions.refinements) refinement.bases.singleOrNull()?.let { tableau.canHold(it, conditions.expanded(refinement.condition)) }
            for (rule in conditions.rules) rule.bases.singleOrNull()?.let { tableau.canHold(it, conditions.expanded(rule.condition)) }
            val stats = tableau.stats
            checked += stats.exactChecked
            closed += stats.closingSucceeded
            disagreements += stats.exactDisagreements.size
            unchecked += stats.exactUnchecked.size
            stats.exactUncheckedWhy.forEach { reasons.merge(it.replace(Regex("record #\\d+|#\\d+|\\bpart \\d+ of the question"), "").replace(Regex("the refinement \\w+"), "the refinement").take(110), 1, Int::plus) }
            println("${spec.nameWithoutExtension} (constraints ${moment.use.word}): ${stats.questions} questions, ${stats.exactChecked} exact Possible verdicts checked, " +
                "${stats.closingSucceeded} verdicts closed by an example, ${stats.exactDisagreements.size} disagreements, ${stats.exactUnchecked.size} unchecked")
            stats.exactDisagreements.forEach { println("  DISAGREEMENT: $it") }
        }
    }
    println("Reasons that an exact Possible verdict could not be checked, with counts:")
    reasons.entries.sortedByDescending { it.value }.forEach { println("  ${it.value} x ${it.key}") }
    println("Cross-check: $checked exact Possible verdicts, $closed verdicts closed by an example, $disagreements disagreements (the evaluator says a part is false), $unchecked unchecked (the example could not be built or the evaluator could not decide).")
}

/**
 * Asks every refusal question of every spec that `--refusals` reads (or of the one spec named), and checks every example that a finding keeps
 * with the independent evaluator. The evaluator reads the state before the write, applies the writes of the rule, and reads the state after the write
 * (see `RefusalCheck.kt`). For each spec the program prints how many examples there are, how many the evaluator checked, how many agreed,
 * how many disagreed, and how many it could not check. Every disagreement is listed with the failing step, and so is the reason for every example that was not checked.
 * An example is checked when the evaluator gave a definite answer for every step, so an example with a disagreement counts as checked.
 */
fun crossCheckRefusals(specPath: String?) {
    var examples = 0
    var agreed = 0
    var disagreed = 0
    var unchecked = 0
    val reasons = java.util.TreeMap<String, Int>()
    val disagreements = mutableListOf<String>()
    var scheduledAgreed = 0
    var scheduledDisagreed = 0
    var scheduledUnchecked = 0
    val normalCounts = CheckCounts()
    val runReasons = java.util.TreeMap<String, Int>()
    for (spec in refusalSpecs(specPath)) {
        val result = try {
            // The cross-check compares the tableau with the evaluator, so the witness rule stays off and every finding keeps the kind that the tableau gave.
            Refusals(Conditions(loadModel(spec), readHeld = true), witness = null).run(spec.nameWithoutExtension)
        } catch (exception: Exception) {
            println("${spec.nameWithoutExtension}: did not load")
            continue
        }
        val specCounts = CheckCounts()
        for (finding in result.findings) countSingleWriteChecks(result.spec, finding, specCounts, disagreements, reasons)
        // The whole transaction has its own check: the concrete run, counted apart from the single-write checks. The strict test and the normal test are counted apart.
        val runCounts = CheckCounts()
        var normalRuns = 0
        for (finding in result.findings) normalRuns += countWholeTransactionRuns(result.spec, finding, runCounts, normalCounts, disagreements, runReasons)
        val specAgreed = specCounts.agreed
        val specDisagreed = specCounts.disagreed
        val specUnchecked = specCounts.unchecked
        val runAgreed = runCounts.agreed
        val runDisagreed = runCounts.disagreed
        val runUnchecked = runCounts.unchecked
        val total = specAgreed + specDisagreed + specUnchecked
        println("${result.spec}: $total examples, ${specAgreed + specDisagreed} checked, $specAgreed agreed, $specDisagreed disagreed, $specUnchecked unchecked" +
            (if (runAgreed + runDisagreed + runUnchecked == 0) "" else "; scheduled runs: ${runAgreed + runDisagreed + runUnchecked}, $runAgreed agreed, $runDisagreed disagreed, $runUnchecked unchecked") +
            (if (normalRuns == 0) "" else "; whole-transaction runs: $normalRuns"))
        scheduledAgreed += runAgreed
        scheduledDisagreed += runDisagreed
        scheduledUnchecked += runUnchecked
        examples += total
        agreed += specAgreed
        disagreed += specDisagreed
        unchecked += specUnchecked
    }
    val normalAgreed = normalCounts.agreed
    val normalDisagreed = normalCounts.disagreed
    val normalUnchecked = normalCounts.unchecked
    println()
    disagreements.forEach { println("DISAGREEMENT $it") }
    println("Reasons that an example could not be checked, with counts:")
    reasons.entries.sortedByDescending { it.value }.forEach { println("  ${it.value} x ${it.key}") }
    println("Reasons that a concrete run of a whole transaction could not confirm an example, with counts:")
    runReasons.entries.sortedByDescending { it.value }.forEach { println("  ${it.value} x ${it.key}") }
    println("Scheduled cross-check: ${scheduledAgreed + scheduledDisagreed + scheduledUnchecked} concrete runs, ${scheduledAgreed + scheduledDisagreed} confirmed or refuted, $scheduledAgreed agreed, $scheduledDisagreed disagreed, $scheduledUnchecked unchecked (the run was cut short, could not go on, or the example could not be built).")
    println("Whole-transaction cross-check (normal test, forbidden and allowed witnesses): ${normalAgreed + normalDisagreed + normalUnchecked} concrete runs, ${normalAgreed + normalDisagreed} confirmed or refuted, $normalAgreed agreed, $normalDisagreed disagreed, $normalUnchecked unchecked.")
    println("Refusal cross-check (single writes): $examples examples, ${agreed + disagreed} checked, $agreed agreed, $disagreed disagreed, $unchecked unchecked (the example could not be built or the evaluator could not decide).")
}

/** How many checks of one kind the evaluator agreed with, disagreed with, and could not check. */
private class CheckCounts {
    var agreed = 0
    var disagreed = 0
    var unchecked = 0
}

/** One example of a finding to check: what the example is called in a disagreement, the check made of the example, and the example's text. */
private data class CheckedExample(val name: String, val check: CheckOutcome?, val example: String?)

/** Counts the single-write checks of the witness and the complement witness of [finding] into [specCounts]. */
private fun countSingleWriteChecks(
    specName: String,
    finding: RefusalFinding,
    specCounts: CheckCounts,
    disagreements: MutableList<String>,
    reasons: java.util.TreeMap<String, Int>,
) {
    val checkedExamples = listOf(
        CheckedExample("witness", finding.witnessCheck, finding.witness),
        CheckedExample("complement witness", finding.complementCheck, finding.complementWitness),
    )
    for ((what, check, example) in checkedExamples) {
        if (check == null) continue
        val where = "$specName: rule ${finding.rule}, ${finding.constraint}, $what"
        countSingleWriteCheck(where, finding, example, check, specCounts, disagreements, reasons)
    }
}

private fun countSingleWriteCheck(
    where: String,
    finding: RefusalFinding,
    example: String?,
    check: CheckOutcome,
    specCounts: CheckCounts,
    disagreements: MutableList<String>,
    reasons: java.util.TreeMap<String, Int>,
) {
    when (check.status) {
        CheckOutcome.Status.AGREED -> specCounts.agreed++
        CheckOutcome.Status.DISAGREED -> {
            specCounts.disagreed++
            disagreements += "$where (${finding.kind.word}):\n" + check.disagreements.joinToString("\n") { "    $it" } +
                "\n    example: ${example?.lines()?.joinToString("; ")}"
        }
        CheckOutcome.Status.UNCHECKED -> {
            specCounts.unchecked++
            check.unchecked.forEach { reasons.merge(it.toString().replace(Regex("record #\\d+|#\\d+"), "#").take(160), 1, Int::plus) }
        }
    }
}

/**
 * Counts the concrete runs of the whole transaction on the witness and the complement witness of [finding]: into [scheduledCounts]
 * when the finding is a scheduled error, and into [normalCounts] otherwise. Returns how many runs of the normal test were counted.
 */
private fun countWholeTransactionRuns(
    specName: String,
    finding: RefusalFinding,
    scheduledCounts: CheckCounts,
    normalCounts: CheckCounts,
    disagreements: MutableList<String>,
    runReasons: java.util.TreeMap<String, Int>,
): Int {
    val scheduled = finding.kind == RefusalKind.SCHEDULED_ERROR
    val counts = if (scheduled) scheduledCounts else normalCounts
    var normalRuns = 0
    val checkedExamples = listOf(
        CheckedExample("concrete run of the whole transaction on the witness", finding.runCheck, finding.witness),
        CheckedExample("concrete run of the whole transaction on the complement witness", finding.complementRunCheck, finding.complementWitness),
    )
    for ((what, check, example) in checkedExamples) {
        if (check == null) continue
        val where = "$specName: rule ${finding.rule}, ${finding.constraint}, $what"
        if (!scheduled) normalRuns++
        countWholeTransactionRun(specName, where, finding, example, check, counts, disagreements, runReasons)
    }
    return normalRuns
}

private fun countWholeTransactionRun(
    specName: String,
    where: String,
    finding: RefusalFinding,
    example: String?,
    check: CheckOutcome,
    counts: CheckCounts,
    disagreements: MutableList<String>,
    runReasons: java.util.TreeMap<String, Int>,
) {
    when (check.status) {
        CheckOutcome.Status.AGREED -> counts.agreed++
        CheckOutcome.Status.DISAGREED -> {
            counts.disagreed++
            disagreements += "$where (${finding.kind.word}):\n" + check.disagreements.joinToString("\n") { "    $it" } +
                "\n    example: ${example?.lines()?.joinToString("; ")}"
        }
        CheckOutcome.Status.UNCHECKED -> {
            counts.unchecked++
            check.unchecked.forEach { runReasons.merge("$specName: ${it.toString().replace(Regex("record #\\d+|#\\d+"), "#")}".take(240), 1, Int::plus) }
        }
    }
}
