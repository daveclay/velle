package velle.prover

import velle.prover.conditions.Conditions
import velle.prover.map.RefinementMap
import velle.prover.tableau.CheckOutcome
import velle.prover.tableau.Moment
import velle.prover.tableau.RefusalKind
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
        val conditions = try { Conditions(loadModel(spec)) } catch (e: Exception) {
            println("${spec.nameWithoutExtension}: does not load: ${e.message?.lineSequence()?.firstOrNull()}")
            continue
        }
        for (moment in listOf(Moment.Anytime, Moment.DuringTransaction, Moment.AtRest)) {
            val tableau = Tableau(conditions, moment = moment)
            RefinementMap.build(conditions, spec.nameWithoutExtension, tableau, useFacts = false)
            for (r in conditions.refinements) r.bases.singleOrNull()?.let { tableau.canHold(it, conditions.expanded(r.condition)) }
            for (r in conditions.rules) r.bases.singleOrNull()?.let { tableau.canHold(it, conditions.expanded(r.condition)) }
            val s = tableau.stats
            checked += s.exactChecked
            closed += s.closingSucceeded
            disagreements += s.exactDisagreements.size
            unchecked += s.exactUnchecked.size
            s.exactUncheckedWhy.forEach { reasons.merge(it.replace(Regex("record #\\d+|#\\d+|\\bpart \\d+ of the question"), "").replace(Regex("the refinement \\w+"), "the refinement").take(110), 1, Int::plus) }
            println("${spec.nameWithoutExtension} (constraints ${moment.use.word}): ${s.questions} questions, ${s.exactChecked} exact Possible verdicts checked, " +
                "${s.closingSucceeded} verdicts closed by an example, ${s.exactDisagreements.size} disagreements, ${s.exactUnchecked.size} unchecked")
            s.exactDisagreements.forEach { println("  DISAGREEMENT: $it") }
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
    var normalAgreed = 0
    var normalDisagreed = 0
    var normalUnchecked = 0
    val runReasons = java.util.TreeMap<String, Int>()
    for (spec in refusalSpecs(specPath)) {
        val result = try {
            // The cross-check compares the tableau with the evaluator, so the witness rule stays off and every finding keeps the kind that the tableau gave.
            Refusals(Conditions(loadModel(spec), readHeld = true), witness = null).run(spec.nameWithoutExtension)
        } catch (e: Exception) {
            println("${spec.nameWithoutExtension}: did not load")
            continue
        }
        var specAgreed = 0
        var specDisagreed = 0
        var specUnchecked = 0
        for (f in result.findings) {
            for ((what, check) in listOf("witness" to f.witnessCheck, "complement witness" to f.complementCheck)) {
                if (check == null) continue
                val where = "${result.spec}: rule ${f.rule}, ${f.constraint}, $what"
                when (check.status) {
                    CheckOutcome.Status.AGREED -> specAgreed++
                    CheckOutcome.Status.DISAGREED -> {
                        specDisagreed++
                        disagreements += "$where (${f.kind.word}):\n" + check.disagreements.joinToString("\n") { "    $it" } +
                            "\n    example: ${(if (what == "witness") f.witness else f.complementWitness)?.lines()?.joinToString("; ")}"
                    }
                    CheckOutcome.Status.UNCHECKED -> {
                        specUnchecked++
                        check.unchecked.forEach { reasons.merge(it.toString().replace(Regex("record #\\d+|#\\d+"), "#").take(160), 1, Int::plus) }
                    }
                }
            }
        }
        // The whole transaction has its own check: the concrete run, counted apart from the single-write checks. The strict test and the normal test are counted apart.
        var runAgreed = 0
        var runDisagreed = 0
        var runUnchecked = 0
        var normalRuns = 0
        for (f in result.findings) {
            val scheduled = f.kind == RefusalKind.SCHEDULED_ERROR
            for ((what, check) in listOf("concrete run of the whole transaction on the witness" to f.runCheck, "concrete run of the whole transaction on the complement witness" to f.complementRunCheck)) {
                if (check == null) continue
                val where = "${result.spec}: rule ${f.rule}, ${f.constraint}, $what"
                if (!scheduled) normalRuns++
                when (check.status) {
                    CheckOutcome.Status.AGREED -> if (scheduled) runAgreed++ else normalAgreed++
                    CheckOutcome.Status.DISAGREED -> {
                        if (scheduled) runDisagreed++ else normalDisagreed++
                        disagreements += "$where (${f.kind.word}):\n" + check.disagreements.joinToString("\n") { "    $it" } +
                            "\n    example: ${(if (what.endsWith("complement witness")) f.complementWitness else f.witness)?.lines()?.joinToString("; ")}"
                    }
                    CheckOutcome.Status.UNCHECKED -> {
                        if (scheduled) runUnchecked++ else normalUnchecked++
                        check.unchecked.forEach { runReasons.merge("${result.spec}: ${it.toString().replace(Regex("record #\\d+|#\\d+"), "#")}".take(240), 1, Int::plus) }
                    }
                }
            }
        }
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
