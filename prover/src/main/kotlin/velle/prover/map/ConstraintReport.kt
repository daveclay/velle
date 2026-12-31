package velle.prover.map

import velle.prover.tableau.Moment

/** Turns a [ConstraintComparisonResult] into Markdown for the reports folder. */
object ConstraintReport {
    private fun cell(text: String) = text.replace("|", "\\|").replace("\n", " ")
    private fun plural(count: Int, one: String, many: String = one + "s") = "$count ${if (count == 1) one else many}"

    private val OFF = Moment.Anytime
    private val BETWEEN = Moment.DuringTransaction
    private val ALL = Moment.AtRest

    private fun SettingRun.emptyRefinements() = map.bases.flatMap { baseMap -> baseMap.empty.map { it.name } }

    /** The report of one spec. */
    fun markdown(result: ConstraintComparisonResult): String = buildString {
        appendLine("# Constraints: ${result.spec}")
        appendLine()
        appendLine(
            "The refinement map of the spec was built three times: with constraints off, with the constraints that no rule can move, which are the facts between two commits of a transaction (between), " +
                "and with every constraint, which are the facts in settled states and at the arrival of an act (all). A constraint is a background fact about every " +
                "record of its shape: the forbidden configuration does not hold for the record.",
        )
        appendLine()
        appendLine("## Summary")
        appendLine()
        appendLine("| | off | between | all |")
        appendLine("|---|---|---|---|")
        fun row(label: String, valueOf: (SettingRun) -> String) = appendLine("| $label | ${valueOf(result.run(OFF))} | ${valueOf(result.run(BETWEEN))} | ${valueOf(result.run(ALL))} |")
        row("empty refinements") { it.emptyRefinements().size.toString() }
        row("base shapes with no record") { it.map.emptyShapes.size.toString() }
        row("constraints not used") { it.map.skippedConstraints.size.toString() }
        row("questions") { it.map.limits.questions.toString() }
        row("questions that hit the node limit") { it.map.limits.nodeLimitQuestions.toString() }
        row("questions the tableau could not tell") { it.map.limits.couldNotTell.toString() }
        row("time in ms") { it.map.millis.toString() }
        appendLine()
        val gained = result.changes.count { it.effect.gainsProof }
        val lost = result.changes.count { it.effect.losesCertainty }
        appendLine("Of the pairs that change, $gained gain a proof and $lost lose certainty: a pair \"loses certainty\" when a constraint adds a fact that the tableau does not reason about exactly, so that an answer that was shown possible is now only \"no clash found\".")
        appendLine()
        appendLine("Pairs that change classification: ${plural(result.changedBetween(OFF, BETWEEN).size, "pair")} from off to between, " +
            "${plural(result.changedBetween(BETWEEN, ALL).size, "pair")} from between to all, " +
            "${plural(result.changedBetween(OFF, ALL).size, "pair")} from off to all.")

        appendLine()
        appendLine("## Empty refinements and base shapes")
        appendLine()
        var any = false
        for (run in result.runs) {
            for (baseMap in run.map.bases) for (emptyRefinement in baseMap.empty) {
                if (run.moment == OFF) continue
                any = true
                appendLine("- ${run.moment.use.word}: refinement ${emptyRefinement.name} has no member. ${cell(CompareTerse.of(emptyRefinement.explanation))}${used(emptyRefinement.constraints)}")
            }
            for (emptyShape in run.map.emptyShapes) {
                any = true
                appendLine("- ${run.moment.use.word}: no ${emptyShape.name} record can exist. ${cell(CompareTerse.of(emptyShape.explanation))}${used(emptyShape.constraints)}")
            }
        }
        val offEmpty = result.run(OFF).emptyRefinements()
        if (offEmpty.isNotEmpty()) appendLine("- off: the refinements ${offEmpty.joinToString(", ")} have no member even without constraints.")
        if (!any && offEmpty.isEmpty()) appendLine("No refinement or base shape is empty under any setting.")

        appendLine()
        appendLine("## Pairs whose classification changes")
        appendLine()
        if (result.changes.isEmpty()) appendLine("No pair changes classification.") else {
            appendLine("| base | A | B | off | between | all | effect | constraints | what changed |")
            appendLine("|---|---|---|---|---|---|---|---|---|")
            for (change in result.changes) {
                appendLine(
                    "| ${change.base} | ${change.refinementA} | ${change.refinementB} | ${cell(checkNotNull(change.labelAt(OFF)))} | ${cell(checkNotNull(change.labelAt(BETWEEN)))} | ${cell(checkNotNull(change.labelAt(ALL)))} | ${change.effect.label} | " +
                        "${change.constraints.joinToString(", ")} | ${change.evidence.joinToString("<br>") { cell(it) }} |",
                )
            }
        }

        appendLine()
        appendLine("## Constraints not used")
        appendLine()
        val movable = result.run(BETWEEN).map.skippedConstraints
        val all = result.run(ALL).map.skippedConstraints
        if (movable.isEmpty() && all.isEmpty()) appendLine("Every constraint is used under between and all.") else {
            appendLine("Under all, the tableau cannot read:")
            appendLine()
            if (all.isEmpty()) appendLine("- nothing.")
            for (skipped in all) appendLine("- ${skipped.index}: ${skipped.written}. Left out because ${skipped.reason}.")
            appendLine()
            val unreadableNumbers = all.map { it.index }.toSet()
            val onlyMovable = movable.filter { it.index !in unreadableNumbers }
            appendLine("Under between, the tableau also leaves out the constraints that a rule can move:")
            appendLine()
            if (onlyMovable.isEmpty()) appendLine("- nothing.")
            for (skipped in onlyMovable) appendLine("- ${skipped.index}: ${skipped.written}. Left out because ${skipped.reason}.")
        }

        appendLine()
        appendLine("## Constraints of the spec")
        appendLine()
        result.constraints.forEach { appendLine("- $it") }
    }.trimEnd()

    private fun used(numbers: List<Int>) = when (numbers.size) {
        0 -> ""
        1 -> " (constraint ${numbers.single()})"
        else -> " (constraints ${numbers.joinToString(", ")})"
    }

    /** The index over every spec. */
    fun index(results: List<ConstraintComparisonResult>, notLoaded: List<String> = emptyList()): String = buildString {
        appendLine("# Constraints in the examples")
        appendLine()
        appendLine(
            "Each spec was mapped with constraints off, with only the constraints that no rule can move (between), and on every constraint (all). " +
                "The columns \"off to between\" and \"between to all\" count the pairs of refinements whose classification differs between two settings. " +
                "The columns for empty refinements, empty shapes, node-limit questions, and time give the numbers for off, between, and all, in that order.",
        )
        appendLine()
        appendLine("| spec | pairs | off to between | between to all | off to all | proof gained | certainty lost | empty refinements | empty shapes | constraints not used (between, all) | node-limit questions | could not tell | ms |")
        appendLine("|---|---|---|---|---|---|---|---|---|---|---|---|---|")
        fun triple(result: ConstraintComparisonResult, valueOf: (SettingRun) -> Number) = "${valueOf(result.run(OFF))} / ${valueOf(result.run(BETWEEN))} / ${valueOf(result.run(ALL))}"
        for (result in results) {
            appendLine(
                "| [${result.spec}](constraints-${result.spec}.md) | ${result.run(OFF).map.pairCount} | ${result.changedBetween(OFF, BETWEEN).size} | " +
                    "${result.changedBetween(BETWEEN, ALL).size} | ${result.changedBetween(OFF, ALL).size} | " +
                    "${result.changes.count { it.effect.gainsProof }} | ${result.changes.count { it.effect.losesCertainty }} | " +
                    "${triple(result) { it.emptyRefinements().size }} | ${triple(result) { it.map.emptyShapes.size }} | " +
                    "${result.run(BETWEEN).map.skippedConstraints.size}, ${result.run(ALL).map.skippedConstraints.size} | " +
                    "${triple(result) { it.map.limits.nodeLimitQuestions }} | ${triple(result) { it.map.limits.couldNotTell }} | ${triple(result) { it.map.millis }} |",
            )
        }
        fun total(valueOf: (ConstraintComparisonResult) -> Int) = results.sumOf(valueOf)
        fun totalTriple(valueOf: (SettingRun) -> Int) = "${total { valueOf(it.run(OFF)) }} / ${total { valueOf(it.run(BETWEEN)) }} / ${total { valueOf(it.run(ALL)) }}"
        appendLine(
            "| total | ${total { it.run(OFF).map.pairCount }} | ${total { it.changedBetween(OFF, BETWEEN).size }} | ${total { it.changedBetween(BETWEEN, ALL).size }} | " +
                "${total { it.changedBetween(OFF, ALL).size }} | ${total { result -> result.changes.count { it.effect.gainsProof } }} | ${total { result -> result.changes.count { it.effect.losesCertainty } }} | ${totalTriple { it.emptyRefinements().size }} | ${totalTriple { it.map.emptyShapes.size }} | " +
                "${total { it.run(BETWEEN).map.skippedConstraints.size }}, ${total { it.run(ALL).map.skippedConstraints.size }} | " +
                "${totalTriple { it.map.limits.nodeLimitQuestions }} | ${totalTriple { it.map.limits.couldNotTell }} | ${totalTriple { it.map.millis.toInt() }} |",
        )
        if (notLoaded.isNotEmpty()) {
            appendLine()
            appendLine("Specs that did not load: ${notLoaded.joinToString("; ")}.")
        }
    }.trimEnd()
}

/** Gives the report access to the shortening that [ConstraintComparison] applies to evidence. */
internal object CompareTerse {
    fun of(text: String) = ConstraintComparison.terse(text)
}
