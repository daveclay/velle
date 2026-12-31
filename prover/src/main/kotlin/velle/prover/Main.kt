package velle.prover

import velle.prover.conditions.Condition
import velle.prover.conditions.ConditionPrinter
import velle.prover.conditions.Conditions
import velle.prover.tableau.CheckByMoment
import velle.prover.tableau.CheckedItem
import velle.prover.tableau.Moment
import velle.prover.tableau.Verdict
import velle.prover.tableau.lines
import java.io.File

/**
 * Loads the spec named on the command line and prints every resolved condition that the spec holds.
 * With the flag `--expand`, each condition is printed after its names are replaced by their definitions.
 * With the flag `--check`, the program instead asks the tableau whether each refinement and each rule can hold,
 * and prints the verdict for each one.
 * With the flag `--map`, the program maps how the refinements of one spec, or of every example spec, relate to each other.
 * The flags `--check` and `--map` accept `--moment anytime|during|rest|arrival`, which names the moment at which the tableau looks at a record
 * and so chooses the constraints that the tableau uses as background facts (`rest` when the flag is absent, except that `--check` chooses the moment of each use when the flag is absent,
 * and the flag then overrides every moment). The older flag `--constraints off|between|all` still works as a second spelling of the same choice
 * (`off` is `anytime`, `between` is `during`, and `all` is `rest`).
 * With the flag `--compare-constraints`, the program maps one spec, or every example spec, under each of the three settings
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
    val momentAt = arguments.indexOf("--moment")
    val oldFlagAt = arguments.indexOf("--constraints")
    val flagAt = if (momentAt >= 0) momentAt else oldFlagAt
    // With no flag, `--check` chooses the moment by the use of each condition. The other commands keep the moment `rest`.
    val override = if (flagAt < 0) null else {
        val word = arguments.getOrNull(flagAt + 1)
        val named = if (flagAt == momentAt) Moment.ofWord(word.orEmpty()) else Moment.ofOldWord(word.orEmpty())
        named ?: run {
            if (flagAt == momentAt) System.err.println("--moment needs one of: anytime, during, rest, arrival (got ${word ?: "nothing"}).")
            else System.err.println("--constraints needs one of: off, between, all (got ${word ?: "nothing"}).")
            return
        }
    }
    val moment = override ?: Moment.AtRest
    // The word after --moment or --constraints is the value of the flag, not the path of a spec.
    val valueFlags = listOf("--witness-seconds", "--witness-steps", "--cascade-depth").map { arguments.indexOf(it) }.filter { it >= 0 }.map { it + 1 }
    val positional = arguments.filterIndexed { index, argument -> !argument.startsWith("--") && !(flagAt >= 0 && index == flagAt + 1) && !(oldFlagAt >= 0 && index == oldFlagAt + 1) && index !in valueFlags }
    val depthAt = arguments.indexOf("--cascade-depth")
    val cascadeDepth = if (depthAt < 0) velle.prover.tableau.DEFAULT_CASCADE_DEPTH else arguments.getOrNull(depthAt + 1)?.toIntOrNull() ?: 0
    if (cascadeDepth < 1) {
        System.err.println("--cascade-depth needs a whole number of at least 1 (got ${arguments.getOrNull(depthAt + 1) ?: "nothing"}).")
        return
    }
    if ("--map" in arguments) {
        mapRefinements(positional.firstOrNull(), moment)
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
        val bounds = if ("--no-witness" in arguments) null else velle.prover.tableau.WitnessBounds(maxSteps = steps, millis = seconds * 1000, cascadeDepth = cascadeDepth)
        findRefusals(positional.firstOrNull(), "--all-inputs" in arguments, bounds, cascadeDepth)
        return
    }
    if ("--compare-constraints" in arguments) {
        compareConstraints(positional.firstOrNull())
        return
    }
    val specPath = positional.firstOrNull() ?: "src/test.velle"
    val conditions = Conditions(loadModel(File(specPath)))
    if (check) {
        check(conditions, specPath, override)
        return
    }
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
    for (constraint in conditions.constraints) {
        println("\n${constraint.keyword}: ${constraint.written}, over ${constraint.bases.joinToString()}")
        println(show(constraint.condition))
    }
}

/**
 * Asks the tableau whether each refinement and each rule of the spec can hold, and prints each answer.
 * With no [override], each answer uses the constraints that hold at the moment where the condition is used (see [CheckByMoment]).
 */
private fun check(conditions: Conditions, specPath: String, override: Moment?) {
    val checker = CheckByMoment(conditions, override)
    val how = if (override == null) "chosen by the moment of each use" else "set to ${override.use.word}"
    println("Tableau verdicts for $specPath, with constraints $how")
    fun report(label: String, item: CheckedItem) {
        println("\n$label ${item.name}")
        val answer = item.reported
        if (answer == null) {
            println("  skipped: the condition has no single base shape")
            return
        }
        answer.verdict.lines().forEachIndexed { index, line -> println(if (index == 0) "  $line" else line) }
        val tick = item.neverAtTick ?: return
        val named = item.tickConstraints.ifEmpty { listOf("a constraint of the spec") }.joinToString("; ")
        val consequence = if (item.scheduleOnly || answer.verdict is Verdict.Contradictory) "so the rule never fires" else "so the scheduled firing alone never happens, although the rule can fire on a commit"
        println("  finding: the condition of the rule can never hold at a schedule tick, $consequence. A tick starts from a state at rest, where every constraint holds, and $named rules out the condition.")
    }
    for (refinement in checker.refinements()) report("refinement", refinement)
    for (rule in checker.rules()) report("rule", rule)
}
