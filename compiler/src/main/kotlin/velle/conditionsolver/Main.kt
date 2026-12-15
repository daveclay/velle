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
    val use = if (flagAt < 0) ProhibitionUse.ALL else prohibitionUseAfterFlag(arguments, flagAt) ?: return
    // The word after --prohibitions is the value of the flag, not the path of a spec.
    val valueFlags = listOf("--witness-seconds", "--witness-steps", "--cascade-depth").map { arguments.indexOf(it) }.filter { it >= 0 }.map { it + 1 }
    val positional = arguments.filterIndexed { position, argument -> !argument.startsWith("--") && !(flagAt >= 0 && position == flagAt + 1) && position !in valueFlags }
    val depthAt = arguments.indexOf("--cascade-depth")
    val cascadeDepth = if (depthAt < 0) velle.conditionsolver.tableau.DEFAULT_CASCADE_DEPTH else arguments.getOrNull(depthAt + 1)?.toIntOrNull() ?: 0
    if (cascadeDepth < 1) {
        System.err.println("--cascade-depth needs a whole number of at least 1 (got ${arguments.getOrNull(depthAt + 1) ?: "nothing"}).")
        return
    }
    val secondsAt = arguments.indexOf("--witness-seconds")
    val seconds = if (secondsAt < 0) 10L else arguments.getOrNull(secondsAt + 1)?.toLongOrNull() ?: 10L
    val stepsAt = arguments.indexOf("--witness-steps")
    val steps = if (stepsAt < 0) 12 else arguments.getOrNull(stepsAt + 1)?.toIntOrNull() ?: 12
    val limits = WitnessLimits(seconds, steps, cascadeDepth)
    if (runReportCommand(arguments, positional.firstOrNull(), use, limits)) return
    val specPath = positional.firstOrNull() ?: ReportFolders.SAMPLE_SPEC
    val conditions = Conditions(loadModel(File(specPath)))
    if (check) {
        check(conditions, specPath, use)
        return
    }
    printConditions(conditions, specPath, expand)
}

/** The setting of `--prohibitions` from the word after the flag at [flagAt], or null, with a message, when the word is not a setting. */
private fun prohibitionUseAfterFlag(arguments: Array<String>, flagAt: Int): ProhibitionUse? {
    val word = arguments.getOrNull(flagAt + 1)
    return ProhibitionUse.of(word.orEmpty()) ?: run {
        System.err.println("--prohibitions needs one of: off, between, all (got ${word ?: "nothing"}).")
        null
    }
}

/** The limits of the witness search that the command line sets: the time in seconds, the number of steps, and the depth of a cascade. */
private data class WitnessLimits(val seconds: Long, val steps: Int, val cascadeDepth: Int)

/**
 * Runs the report command that the flags in [arguments] choose, on the spec at [specPath] or on the examples when [specPath] is null.
 * Returns false when no flag chooses a report command, so that the caller prints or checks the conditions of one spec instead.
 */
private fun runReportCommand(arguments: Array<String>, specPath: String?, use: ProhibitionUse, limits: WitnessLimits): Boolean {
    when {
        "--map" in arguments -> mapRefinements(specPath, use)
        "--witness" in arguments && "--refusals" in arguments -> findWitnesses(specPath, limits.seconds, limits.steps, limits.cascadeDepth)
        "--cross-check" in arguments && "--refusals" in arguments -> crossCheckRefusals(specPath)
        "--cross-check" in arguments -> crossCheck(specPath)
        "--inventory" in arguments -> inventoryUnsettled(specPath)
        "--compare-readings" in arguments -> compareReadings(specPath)
        "--refusals" in arguments -> {
            val bounds = if ("--no-witness" in arguments) null
            else velle.conditionsolver.tableau.WitnessBounds(maxSteps = limits.steps, millis = limits.seconds * 1000, cascadeDepth = limits.cascadeDepth)
            findRefusals(specPath, "--all-inputs" in arguments, bounds, limits.cascadeDepth)
        }
        "--compare-prohibitions" in arguments -> compareProhibitions(specPath)
        else -> return false
    }
    return true
}

/** Prints every resolved condition of the spec, each after its names are replaced by their definitions when [expand] is set. */
private fun printConditions(conditions: Conditions, specPath: String, expand: Boolean) {
    fun show(condition: Condition) = ConditionPrinter.print(if (expand) conditions.expanded(condition) else condition, 1)
    println("${if (expand) "Expanded" else "Resolved"} conditions of $specPath")
    for (refinement in conditions.refinements) {
        println("\nrefinement ${refinement.name}, over ${refinement.bases.joinToString()}")
        println(show(refinement.condition))
    }
    for (rule in conditions.rules) {
        println("\nrule ${rule.name}, over ${rule.bases.joinToString()}")
        println(show(rule.condition))
    }
    for (prohibition in conditions.prohibitions) {
        println("\n${prohibition.keyword}: ${prohibition.written}, over ${prohibition.bases.joinToString()}")
        println(show(prohibition.condition))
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
        verdict.lines().forEachIndexed { lineIndex, line -> println(if (lineIndex == 0) "  $line" else line) }
    }
    for (refinement in conditions.refinements) report("refinement", refinement.name, refinement.bases, refinement.condition)
    for (rule in conditions.rules) report("rule", rule.name, rule.bases, rule.condition)
}
