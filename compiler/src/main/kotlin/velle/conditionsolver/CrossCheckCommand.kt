package velle.conditionsolver

import velle.conditionsolver.conditions.Conditions
import velle.conditionsolver.map.RefinementMap
import velle.conditionsolver.tableau.CheckOutcome
import velle.conditionsolver.tableau.ProhibitionUse
import velle.conditionsolver.tableau.RefusalFinding
import velle.conditionsolver.tableau.RefusalKind
import velle.conditionsolver.tableau.Refusals
import velle.conditionsolver.tableau.Tableau
import java.io.File

private const val CROSS_CHECK_EXAMPLES = ReportFolders.VELLE_EXAMPLES

/**
 * Asks the questions of the refinement map, and the question of whether each refinement and each rule can hold, under every setting
 * of the prohibitions, for one spec or for every example spec. Every `Possible` verdict of a branch with no count or sum is turned into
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
        val conditions = try { Conditions(loadModel(spec)) } catch (exception: Exception) { continue }
        for (use in ProhibitionUse.entries) {
            val tableau = Tableau(conditions, prohibitionUse = use)
            RefinementMap.build(conditions, spec.nameWithoutExtension, tableau, useFacts = false)
            for (refinement in conditions.refinements) refinement.bases.singleOrNull()?.let { tableau.canHold(it, conditions.expanded(refinement.condition)) }
            for (rule in conditions.rules) rule.bases.singleOrNull()?.let { tableau.canHold(it, conditions.expanded(rule.condition)) }
            val stats = tableau.stats
            checked += stats.exactChecked
            closed += stats.closingSucceeded
            disagreements += stats.exactDisagreements.size
            unchecked += stats.exactUnchecked.size
            stats.exactUncheckedWhy.forEach { reasons.merge(it.replace(Regex("record #\\d+|#\\d+|\\bpart \\d+ of the question"), "").replace(Regex("the refinement \\w+"), "the refinement").take(110), 1, Int::plus) }
            println("${spec.nameWithoutExtension} (prohibitions ${use.word}): ${stats.questions} questions, ${stats.exactChecked} exact Possible verdicts checked, " +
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
    val normalRunCounts = CheckCounts()
    val runReasons = java.util.TreeMap<String, Int>()
    for (spec in refusalSpecs(specPath)) {
        val result = try {
            // The cross-check compares the tableau with the evaluator, so the witness rule stays off and every finding keeps the kind that the tableau gave.
            Refusals(Conditions(loadModel(spec), readHeld = true), witness = null).run(spec.nameWithoutExtension)
        } catch (exception: Exception) {
            println("${spec.nameWithoutExtension}: did not load")
            continue
        }
        val singleWriteCounts = CheckCounts()
        for (finding in result.findings) countSingleWriteChecks(result.spec, finding, singleWriteCounts, reasons, disagreements)
        // The whole transaction has its own check: the concrete run, counted apart from the single-write checks. The strict test and the normal test are counted apart.
        val scheduledRunCounts = CheckCounts()
        var normalRuns = 0
        for (finding in result.findings) {
            normalRuns += countWholeTransactionRuns(result.spec, finding, scheduledRunCounts, normalRunCounts, runReasons, disagreements)
        }
        val specAgreed = singleWriteCounts.agreed
        val specDisagreed = singleWriteCounts.disagreed
        val specUnchecked = singleWriteCounts.unchecked
        val runAgreed = scheduledRunCounts.agreed
        val runDisagreed = scheduledRunCounts.disagreed
        val runUnchecked = scheduledRunCounts.unchecked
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
    val normalAgreed = normalRunCounts.agreed
    val normalDisagreed = normalRunCounts.disagreed
    val normalUnchecked = normalRunCounts.unchecked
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

/** How many checks of examples the evaluator agreed with, disagreed with, and could not decide, counted as the checks are read. */
private class CheckCounts {
    var agreed = 0
    var disagreed = 0
    var unchecked = 0
}

/**
 * Counts the evaluator's checks of the witness and of the complement witness of [finding], each applied as a single write, into [counts].
 * Each disagreement is added to [disagreements] with its example, and each reason that a check could not decide is counted in [reasons].
 */
private fun countSingleWriteChecks(
    spec: String,
    finding: RefusalFinding,
    counts: CheckCounts,
    reasons: java.util.TreeMap<String, Int>,
    disagreements: MutableList<String>,
) {
    for ((what, check) in listOf("witness" to finding.witnessCheck, "complement witness" to finding.complementCheck)) {
        if (check == null) continue
        val where = "$spec: rule ${finding.rule}, ${finding.constraint}, $what"
        when (check.status) {
            CheckOutcome.Status.AGREED -> counts.agreed++
            CheckOutcome.Status.DISAGREED -> {
                counts.disagreed++
                val example = if (what == "witness") finding.witness else finding.complementWitness
                disagreements += disagreement(where, finding, check, example)
            }
            CheckOutcome.Status.UNCHECKED -> {
                counts.unchecked++
                check.unchecked.forEach { reasons.merge(it.toString().replace(Regex("record #\\d+|#\\d+"), "#").take(160), 1, Int::plus) }
            }
        }
    }
}

/**
 * Counts the concrete runs of the whole transaction on the witness and on the complement witness of [finding]. A run of a scheduled error is
 * counted into [scheduledCounts] and any other run into [normalCounts]. Each disagreement is added to [disagreements] with its example, and each
 * reason that a run could not decide is counted in [runReasons]. Returns the number of runs of a finding that is not a scheduled error.
 */
private fun countWholeTransactionRuns(
    spec: String,
    finding: RefusalFinding,
    scheduledCounts: CheckCounts,
    normalCounts: CheckCounts,
    runReasons: java.util.TreeMap<String, Int>,
    disagreements: MutableList<String>,
): Int {
    var normalRuns = 0
    val scheduled = finding.kind == RefusalKind.SCHEDULED_ERROR
    val counts = if (scheduled) scheduledCounts else normalCounts
    for ((what, check) in listOf("concrete run of the whole transaction on the witness" to finding.runCheck, "concrete run of the whole transaction on the complement witness" to finding.complementRunCheck)) {
        if (check == null) continue
        val where = "$spec: rule ${finding.rule}, ${finding.constraint}, $what"
        if (!scheduled) normalRuns++
        when (check.status) {
            CheckOutcome.Status.AGREED -> counts.agreed++
            CheckOutcome.Status.DISAGREED -> {
                counts.disagreed++
                val example = if (what.endsWith("complement witness")) finding.complementWitness else finding.witness
                disagreements += disagreement(where, finding, check, example)
            }
            CheckOutcome.Status.UNCHECKED -> {
                counts.unchecked++
                check.unchecked.forEach { runReasons.merge("$spec: ${it.toString().replace(Regex("record #\\d+|#\\d+"), "#")}".take(240), 1, Int::plus) }
            }
        }
    }
    return normalRuns
}

/** The text of one disagreement: where the check was made, the kind of [finding], each failing step of [check], and the [example] on one line. */
private fun disagreement(where: String, finding: RefusalFinding, check: CheckOutcome, example: String?): String =
    "$where (${finding.kind.word}):\n" + check.disagreements.joinToString("\n") { "    $it" } +
        "\n    example: ${example?.lines()?.joinToString("; ")}"
