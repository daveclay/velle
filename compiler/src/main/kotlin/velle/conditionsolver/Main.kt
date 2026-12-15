package velle.conditionsolver

import velle.conditionsolver.conditions.Condition
import velle.conditionsolver.conditions.ConditionPrinter
import velle.conditionsolver.conditions.Conditions
import velle.conditionsolver.tableau.ProhibitionUse
import velle.conditionsolver.tableau.Tableau
import velle.conditionsolver.tableau.lines
import java.io.File

/**
 * Loads the spec named on the command line and prints every resolved condition that the spec holds.
 * With the flag `--expand`, each condition is printed after its names are replaced by their definitions.
 * With the flag `--check`, the program instead asks the tableau whether each refinement and each rule can hold,
 * and prints the verdict for each one.
 * With the flag `--map`, the program maps how the refinements of one spec, or of every example spec, relate to each other.
 * The flags `--check` and `--map` accept `--prohibitions off|between|all`, which chooses the prohibitions that the tableau
 * uses as background facts (`all` when the flag is absent).
 * With the flag `--compare-prohibitions`, the program maps one spec, or every example spec, under each of the three settings
 * and reports the pairs of refinements that the settings classify differently.
 * With the flag `--refusals`, the program looks for the rules that can leave a state that a constraint refuses at the end of a transaction,
 * and writes `reports/refusals-<specname>.md` for each spec. The report lists the inputs that the author probably did not see coming, and the flag `--all-inputs`
 * adds the inputs that are refused at the end because of the books.
 * With the flag `--cross-check`, the program builds a finite example for every `Possible` verdict of a branch without counts or sums and
 * checks the example with the independent evaluator.
 * With the flags `--refusals --cross-check`, the program asks every refusal question over the Velle examples and the examples of this project,
 * and checks every example that a finding keeps with the independent evaluator, by applying the writes of the rule to the example. No report is written.
 * With the flags `--refusals --witness`, the program searches for a witness of every error and scheduled error (and, listed apart, every input refused at the end):
 * a sequence of transactions from empty books after which the start of the finding ends in the forbidden state. The flags `--witness-seconds N` and `--witness-steps N`
 * set the limits of the search (10 seconds and 12 steps by default). No finding and no report changes. The path may be a spec or a folder; with no path the program reads
 * the Velle examples, the examples of this project, and the mutants.
 * The flag `--refusals` runs the witness rule: an error or a scheduled error stays an error only when the witness search finds a witness, and becomes
 * "could not tell" otherwise. The flags `--witness-seconds N` and `--witness-steps N` set the limits (10 seconds and 12 steps by default), and `--no-witness` turns the
 * rule off, which gives the answers of the tableau alone. With `--refusals --witness`, the program prints the raw search results instead, without any report.
 * With the flag `--inventory`, the program writes `reports/unsettled-inventory.md`, which sorts the pairs that the map leaves
 * not settled by what blocks them.
 */
fun main(arguments: Array<String>) {
    val expand = "--expand" in arguments
    val check = "--check" in arguments
    val flagAt = arguments.indexOf("--prohibitions")
    val use = if (flagAt < 0) ProhibitionUse.ALL else {
        val word = arguments.getOrNull(flagAt + 1)
        ProhibitionUse.of(word.orEmpty()) ?: run {
            System.err.println("--prohibitions needs one of: off, between, all (got ${word ?: "nothing"}).")
            return
        }
    }
    // The word after --prohibitions is the value of the flag, not the path of a spec.
    val valueFlags = listOf("--witness-seconds", "--witness-steps", "--cascade-depth").map { arguments.indexOf(it) }.filter { it >= 0 }.map { it + 1 }
    val positional = arguments.filterIndexed { i, a -> !a.startsWith("--") && !(flagAt >= 0 && i == flagAt + 1) && i !in valueFlags }
    val depthAt = arguments.indexOf("--cascade-depth")
    val cascadeDepth = if (depthAt < 0) velle.conditionsolver.tableau.DEFAULT_CASCADE_DEPTH else arguments.getOrNull(depthAt + 1)?.toIntOrNull() ?: 0
    if (cascadeDepth < 1) {
        System.err.println("--cascade-depth needs a whole number of at least 1 (got ${arguments.getOrNull(depthAt + 1) ?: "nothing"}).")
        return
    }
    if ("--map" in arguments) {
        mapRefinements(positional.firstOrNull(), use)
        return
    }
    val secondsAt = arguments.indexOf("--witness-seconds")
    val seconds = if (secondsAt < 0) 10L else arguments.getOrNull(secondsAt + 1)?.toLongOrNull() ?: 10L
    val stepsAt = arguments.indexOf("--witness-steps")
    val steps = if (stepsAt < 0) 12 else arguments.getOrNull(stepsAt + 1)?.toIntOrNull() ?: 12
    if ("--witness" in arguments && "--refusals" in arguments) {
        findWitnesses(positional.firstOrNull(), seconds, steps, cascadeDepth)
        return
    }
    if ("--cross-check" in arguments && "--refusals" in arguments) {
        crossCheckRefusals(positional.firstOrNull())
        return
    }
    if ("--cross-check" in arguments) {
        crossCheck(positional.firstOrNull())
        return
    }
    if ("--inventory" in arguments) {
        inventoryUnsettled(positional.firstOrNull())
        return
    }
    if ("--compare-readings" in arguments) {
        compareReadings(positional.firstOrNull())
        return
    }
    if ("--refusals" in arguments) {
        val bounds = if ("--no-witness" in arguments) null else velle.conditionsolver.tableau.WitnessBounds(maxSteps = steps, millis = seconds * 1000, cascadeDepth = cascadeDepth)
        findRefusals(positional.firstOrNull(), "--all-inputs" in arguments, bounds, cascadeDepth)
        return
    }
    if ("--compare-prohibitions" in arguments) {
        compareProhibitions(positional.firstOrNull())
        return
    }
    val specPath = positional.firstOrNull() ?: ReportFolders.SAMPLE_SPEC
    val conditions = Conditions(loadModel(File(specPath)))
    if (check) {
        check(conditions, specPath, use)
        return
    }
    fun show(c: Condition) = ConditionPrinter.print(if (expand) conditions.expanded(c) else c, 1)
    println("${if (expand) "Expanded" else "Resolved"} conditions of $specPath")
    for (r in conditions.refinements) {
        println("\nrefinement ${r.name}, over ${r.bases.joinToString()}")
        println(show(r.condition))
    }
    for (r in conditions.rules) {
        println("\nrule ${r.name}, over ${r.bases.joinToString()}")
        println(show(r.condition))
    }
    for (p in conditions.prohibitions) {
        println("\n${p.keyword}: ${p.written}, over ${p.bases.joinToString()}")
        println(show(p.condition))
    }
}

/** Asks the tableau whether each refinement and each rule of the spec can hold, and prints each answer. */
private fun check(conditions: Conditions, specPath: String, use: ProhibitionUse) {
    val tableau = Tableau(conditions, prohibitionUse = use)
    println("Tableau verdicts for $specPath, with prohibitions set to ${use.word}")
    fun report(label: String, name: String, bases: Set<String>, condition: Condition) {
        println("\n$label $name")
        val shape = bases.firstOrNull()
        if (shape == null) {
            println("  skipped: the condition has no single base shape")
            return
        }
        val verdict = tableau.canHold(shape, conditions.expanded(condition))
        verdict.lines().forEachIndexed { i, line -> println(if (i == 0) "  $line" else line) }
    }
    for (r in conditions.refinements) report("refinement", r.name, r.bases, r.condition)
    for (r in conditions.rules) report("rule", r.name, r.bases, r.condition)
}
