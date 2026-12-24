package velle.conditionsolver.map

import velle.conditionsolver.tableau.ConstraintUse

/** Turns a [ConstraintComparisonResult] into Markdown for the reports folder. */
object ConstraintReport {
    private fun cell(text: String) = text.replace("|", "\\|").replace("\n", " ")
    private fun plural(count: Int, one: String, many: String = one + "s") = "$count ${if (count == 1) one else many}"

    private val OFF = ConstraintUse.OFF
    private val BETWEEN = ConstraintUse.BETWEEN_COMMITS
    private val ALL = ConstraintUse.ALL

    private fun SettingRun.emptyRefinements() = map.bases.flatMap { baseMap -> baseMap.empty.map { it.name } }

    /** The report of one spec. */
    fun markdown(comparison: ConstraintComparisonResult): String = buildString {
        appendLine("# Constraints: ${comparison.spec}")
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
        fun row(label: String, columnText: (SettingRun) -> String) =
            appendLine("| $label | ${columnText(comparison.run(OFF))} | ${columnText(comparison.run(BETWEEN))} | ${columnText(comparison.run(ALL))} |")
        row("empty refinements") { it.emptyRefinements().size.toString() }
        row("base shapes with no record") { it.map.emptyShapes.size.toString() }
        row("constraints not used") { it.map.skippedConstraints.size.toString() }
        row("questions") { it.map.limits.questions.toString() }
        row("questions that hit the node limit") { it.map.limits.nodeLimitQuestions.toString() }
        row("questions the tableau could not tell") { it.map.limits.couldNotTell.toString() }
        row("time in ms") { it.map.millis.toString() }
        appendLine()
        val gained = comparison.changes.count { "gained" in it.effect }
        val lost = comparison.changes.count { "lost" in it.effect }
        appendLine("Of the pairs that change, $gained gain a proof and $lost lose certainty: a pair \"loses certainty\" when a constraint adds a fact that the tableau does not reason about exactly, so that an answer that was shown possible is now only \"no clash found\".")
        appendLine()
        appendLine("Pairs that change classification: ${plural(comparison.changedBetween(OFF, BETWEEN).size, "pair")} from off to between, " +
            "${plural(comparison.changedBetween(BETWEEN, ALL).size, "pair")} from between to all, " +
            "${plural(comparison.changedBetween(OFF, ALL).size, "pair")} from off to all.")

        appendLine()
        appendLine("## Empty refinements and base shapes")
        appendLine()
        var any = false
        for (run in comparison.runs) {
            for (baseMap in run.map.bases) for (emptyRefinement in baseMap.empty) {
                if (run.use == OFF) continue
                any = true
                appendLine("- ${run.use.word}: refinement ${emptyRefinement.name} has no member. ${cell(CompareTerse.of(emptyRefinement.explanation))}${used(emptyRefinement.constraints)}")
            }
            for (emptyShape in run.map.emptyShapes) {
                any = true
                appendLine("- ${run.use.word}: no ${emptyShape.name} record can exist. ${cell(CompareTerse.of(emptyShape.explanation))}${used(emptyShape.constraints)}")
            }
        }
        val offEmpty = comparison.run(OFF).emptyRefinements()
        if (offEmpty.isNotEmpty()) appendLine("- off: the refinements ${offEmpty.joinToString(", ")} have no member even without constraints.")
        if (!any && offEmpty.isEmpty()) appendLine("No refinement or base shape is empty under any setting.")

        appendLine()
        appendLine("## Pairs whose classification changes")
        appendLine()
        if (comparison.changes.isEmpty()) appendLine("No pair changes classification.") else {
            appendLine("| base | A | B | off | between | all | effect | constraints | what changed |")
            appendLine("|---|---|---|---|---|---|---|---|---|")
            for (change in comparison.changes) {
                appendLine(
                    "| ${change.base} | ${change.refinementA} | ${change.refinementB} | ${cell(change.labels.getValue(OFF))} | ${cell(change.labels.getValue(BETWEEN))} | ${cell(change.labels.getValue(ALL))} | ${change.effect} | " +
                        "${change.constraints.joinToString(", ")} | ${change.evidence.joinToString("<br>") { cell(it) }} |",
                )
            }
        }

        appendLine()
        appendLine("## Constraints not used")
        appendLine()
        val movable = comparison.run(BETWEEN).map.skippedConstraints
        val all = comparison.run(ALL).map.skippedConstraints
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
        comparison.constraints.forEach { appendLine("- $it") }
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
        fun triple(result: ConstraintComparisonResult, columnValue: (SettingRun) -> Number) =
            "${columnValue(result.run(OFF))} / ${columnValue(result.run(BETWEEN))} / ${columnValue(result.run(ALL))}"
        for (result in results) {
            appendLine(
                "| [${result.spec}](constraints-${result.spec}.md) | ${result.run(OFF).map.pairCount} | ${result.changedBetween(OFF, BETWEEN).size} | " +
                    "${result.changedBetween(BETWEEN, ALL).size} | ${result.changedBetween(OFF, ALL).size} | " +
                    "${result.changes.count { "gained" in it.effect }} | ${result.changes.count { "lost" in it.effect }} | " +
                    "${triple(result) { it.emptyRefinements().size }} | ${triple(result) { it.map.emptyShapes.size }} | " +
                    "${result.run(BETWEEN).map.skippedConstraints.size}, ${result.run(ALL).map.skippedConstraints.size} | " +
                    "${triple(result) { it.map.limits.nodeLimitQuestions }} | ${triple(result) { it.map.limits.couldNotTell }} | ${triple(result) { it.map.millis }} |",
            )
        }
        fun total(columnValue: (ConstraintComparisonResult) -> Int) = results.sumOf(columnValue)
        fun totalTriple(columnValue: (SettingRun) -> Int) =
            "${total { columnValue(it.run(OFF)) }} / ${total { columnValue(it.run(BETWEEN)) }} / ${total { columnValue(it.run(ALL)) }}"
        appendLine(
            "| total | ${total { it.run(OFF).map.pairCount }} | ${total { it.changedBetween(OFF, BETWEEN).size }} | ${total { it.changedBetween(BETWEEN, ALL).size }} | " +
                "${total { it.changedBetween(OFF, ALL).size }} | ${total { result -> result.changes.count { "gained" in it.effect } }} | ${total { result -> result.changes.count { "lost" in it.effect } }} | ${totalTriple { it.emptyRefinements().size }} | ${totalTriple { it.map.emptyShapes.size }} | " +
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
