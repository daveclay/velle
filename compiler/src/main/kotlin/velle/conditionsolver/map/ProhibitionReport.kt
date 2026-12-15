package velle.conditionsolver.map

import velle.conditionsolver.tableau.ProhibitionUse

/** Turns a [ProhibitionComparisonResult] into Markdown for the reports folder. */
object ProhibitionReport {
    private fun cell(s: String) = s.replace("|", "\\|").replace("\n", " ")
    private fun plural(n: Int, one: String, many: String = one + "s") = "$n ${if (n == 1) one else many}"

    private val OFF = ProhibitionUse.OFF
    private val BETWEEN = ProhibitionUse.BETWEEN_COMMITS
    private val ALL = ProhibitionUse.ALL

    private fun SettingRun.emptyRefinements() = map.bases.flatMap { b -> b.empty.map { it.name } }

    /** The report of one spec. */
    fun markdown(r: ProhibitionComparisonResult): String = buildString {
        appendLine("# Prohibitions: ${r.spec}")
        appendLine()
        appendLine(
            "The refinement map of the spec was built three times: with prohibitions off, with the prohibitions that no rule can move, which are the facts between two commits of a transaction (between), " +
                "and with every prohibition, which are the facts in settled states and at the arrival of an act (all). A prohibition is a background fact about every " +
                "record of its shape: the forbidden configuration does not hold for the record.",
        )
        appendLine()
        appendLine("## Summary")
        appendLine()
        appendLine("| | off | between | all |")
        appendLine("|---|---|---|---|")
        fun row(label: String, f: (SettingRun) -> String) = appendLine("| $label | ${f(r.run(OFF))} | ${f(r.run(BETWEEN))} | ${f(r.run(ALL))} |")
        row("empty refinements") { it.emptyRefinements().size.toString() }
        row("base shapes with no record") { it.map.emptyShapes.size.toString() }
        row("prohibitions not used") { it.map.skippedProhibitions.size.toString() }
        row("questions") { it.map.limits.questions.toString() }
        row("questions that hit the node limit") { it.map.limits.nodeLimitQuestions.toString() }
        row("questions the tableau could not tell") { it.map.limits.couldNotTell.toString() }
        row("time in ms") { it.map.millis.toString() }
        appendLine()
        val gained = r.changes.count { "gained" in it.effect }
        val lost = r.changes.count { "lost" in it.effect }
        appendLine("Of the pairs that change, $gained gain a proof and $lost lose certainty: a pair \"loses certainty\" when a prohibition adds a fact that the tableau does not reason about exactly, so that an answer that was shown possible is now only \"no clash found\".")
        appendLine()
        appendLine("Pairs that change classification: ${plural(r.changedBetween(OFF, BETWEEN).size, "pair")} from off to between, " +
            "${plural(r.changedBetween(BETWEEN, ALL).size, "pair")} from between to all, " +
            "${plural(r.changedBetween(OFF, ALL).size, "pair")} from off to all.")

        appendLine()
        appendLine("## Empty refinements and base shapes")
        appendLine()
        var any = false
        for (run in r.runs) {
            for (b in run.map.bases) for (e in b.empty) {
                if (run.use == OFF) continue
                any = true
                appendLine("- ${run.use.word}: refinement ${e.name} has no member. ${cell(CompareTerse.of(e.explanation))}${used(e.prohibitions)}")
            }
            for (e in run.map.emptyShapes) {
                any = true
                appendLine("- ${run.use.word}: no ${e.name} record can exist. ${cell(CompareTerse.of(e.explanation))}${used(e.prohibitions)}")
            }
        }
        val offEmpty = r.run(OFF).emptyRefinements()
        if (offEmpty.isNotEmpty()) appendLine("- off: the refinements ${offEmpty.joinToString(", ")} have no member even without prohibitions.")
        if (!any && offEmpty.isEmpty()) appendLine("No refinement or base shape is empty under any setting.")

        appendLine()
        appendLine("## Pairs whose classification changes")
        appendLine()
        if (r.changes.isEmpty()) appendLine("No pair changes classification.") else {
            appendLine("| base | A | B | off | between | all | effect | prohibitions | what changed |")
            appendLine("|---|---|---|---|---|---|---|---|---|")
            for (c in r.changes) {
                appendLine(
                    "| ${c.base} | ${c.refinementA} | ${c.refinementB} | ${cell(c.labels.getValue(OFF))} | ${cell(c.labels.getValue(BETWEEN))} | ${cell(c.labels.getValue(ALL))} | ${c.effect} | " +
                        "${c.prohibitions.joinToString(", ")} | ${c.evidence.joinToString("<br>") { cell(it) }} |",
                )
            }
        }

        appendLine()
        appendLine("## Prohibitions not used")
        appendLine()
        val movable = r.run(BETWEEN).map.skippedProhibitions
        val all = r.run(ALL).map.skippedProhibitions
        if (movable.isEmpty() && all.isEmpty()) appendLine("Every prohibition is used under between and all.") else {
            appendLine("Under all, the tableau cannot read:")
            appendLine()
            if (all.isEmpty()) appendLine("- nothing.")
            for (s in all) appendLine("- ${s.index}: ${s.written}. Left out because ${s.reason}.")
            appendLine()
            val unreadableNumbers = all.map { it.index }.toSet()
            val onlyMovable = movable.filter { it.index !in unreadableNumbers }
            appendLine("Under between, the tableau also leaves out the prohibitions that a rule can move:")
            appendLine()
            if (onlyMovable.isEmpty()) appendLine("- nothing.")
            for (s in onlyMovable) appendLine("- ${s.index}: ${s.written}. Left out because ${s.reason}.")
        }

        appendLine()
        appendLine("## Prohibitions of the spec")
        appendLine()
        r.prohibitions.forEach { appendLine("- $it") }
    }.trimEnd()

    private fun used(numbers: List<Int>) = when (numbers.size) {
        0 -> ""
        1 -> " (prohibition ${numbers.single()})"
        else -> " (prohibitions ${numbers.joinToString(", ")})"
    }

    /** The index over every spec. */
    fun index(results: List<ProhibitionComparisonResult>, notLoaded: List<String> = emptyList()): String = buildString {
        appendLine("# Prohibitions in the examples")
        appendLine()
        appendLine(
            "Each spec was mapped with prohibitions off, with only the prohibitions that no rule can move (between), and on every prohibition (all). " +
                "The columns \"off to between\" and \"between to all\" count the pairs of refinements whose classification differs between two settings. " +
                "The columns for empty refinements, empty shapes, node-limit questions, and time give the numbers for off, between, and all, in that order.",
        )
        appendLine()
        appendLine("| spec | pairs | off to between | between to all | off to all | proof gained | certainty lost | empty refinements | empty shapes | prohibitions not used (between, all) | node-limit questions | could not tell | ms |")
        appendLine("|---|---|---|---|---|---|---|---|---|---|---|---|---|")
        fun triple(r: ProhibitionComparisonResult, f: (SettingRun) -> Number) = "${f(r.run(OFF))} / ${f(r.run(BETWEEN))} / ${f(r.run(ALL))}"
        for (r in results) {
            appendLine(
                "| [${r.spec}](prohibitions-${r.spec}.md) | ${r.run(OFF).map.pairCount} | ${r.changedBetween(OFF, BETWEEN).size} | " +
                    "${r.changedBetween(BETWEEN, ALL).size} | ${r.changedBetween(OFF, ALL).size} | " +
                    "${r.changes.count { "gained" in it.effect }} | ${r.changes.count { "lost" in it.effect }} | " +
                    "${triple(r) { it.emptyRefinements().size }} | ${triple(r) { it.map.emptyShapes.size }} | " +
                    "${r.run(BETWEEN).map.skippedProhibitions.size}, ${r.run(ALL).map.skippedProhibitions.size} | " +
                    "${triple(r) { it.map.limits.nodeLimitQuestions }} | ${triple(r) { it.map.limits.couldNotTell }} | ${triple(r) { it.map.millis }} |",
            )
        }
        fun total(f: (ProhibitionComparisonResult) -> Int) = results.sumOf(f)
        fun totalTriple(f: (SettingRun) -> Int) = "${total { f(it.run(OFF)) }} / ${total { f(it.run(BETWEEN)) }} / ${total { f(it.run(ALL)) }}"
        appendLine(
            "| total | ${total { it.run(OFF).map.pairCount }} | ${total { it.changedBetween(OFF, BETWEEN).size }} | ${total { it.changedBetween(BETWEEN, ALL).size }} | " +
                "${total { it.changedBetween(OFF, ALL).size }} | ${total { r -> r.changes.count { "gained" in it.effect } }} | ${total { r -> r.changes.count { "lost" in it.effect } }} | ${totalTriple { it.emptyRefinements().size }} | ${totalTriple { it.map.emptyShapes.size }} | " +
                "${total { it.run(BETWEEN).map.skippedProhibitions.size }}, ${total { it.run(ALL).map.skippedProhibitions.size }} | " +
                "${totalTriple { it.map.limits.nodeLimitQuestions }} | ${totalTriple { it.map.limits.couldNotTell }} | ${totalTriple { it.map.millis.toInt() }} |",
        )
        if (notLoaded.isNotEmpty()) {
            appendLine()
            appendLine("Specs that did not load: ${notLoaded.joinToString("; ")}.")
        }
    }.trimEnd()
}

/** Gives the report access to the shortening that [ProhibitionComparison] applies to evidence. */
internal object CompareTerse {
    fun of(text: String) = ProhibitionComparison.terse(text)
}
