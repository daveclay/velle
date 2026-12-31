package velle.prover.map

import velle.prover.tableau.ReasonCounts

/** An edge of the hierarchy that holds only given the rules: the refinement [sub] is always a case of [sup], or the same records, as [label] says. */
data class RuleEdge(val sub: String, val sup: String, val label: String)

/** Turns a [SpecMap] into text for the terminal and into Markdown for the reports folder. */
object MapReport {
    private fun plural(count: Int, one: String, many: String = one + "s") = "$count ${if (count == 1) one else many}"

    /** The short paragraph, in plain words, that opens the section of a base shape. */
    fun paragraph(baseMap: BaseMap): String {
        fun pairs(count: Int, singular: String, many: String) = "${plural(count, "pair")} ${if (count == 1) singular else many}"
        val parts = mutableListOf<String>()
        if (baseMap.splits > 0) parts += pairs(baseMap.splits, "splits", "split") + " the ${baseMap.base} records between them"
        if (baseMap.neverOverlaps > 0) parts += pairs(baseMap.neverOverlaps, "never overlaps", "never overlap") + " without covering every record"
        if (baseMap.same > 0) parts += pairs(baseMap.same, "is", "are") + " the same records"
        val alwaysRefinements = baseMap.pairs.filter { it.relationship.isAlways }.map {
            if (it.relationship == Relationship.A_IN_B_STRICTLY || it.relationship == Relationship.A_IN_B_POSSIBLY_SAME) it.refinementA else it.refinementB
        }.distinct().size
        if (alwaysRefinements > 0) parts += "${plural(alwaysRefinements, "refinement")} ${if (alwaysRefinements == 1) "is" else "are"} always ${if (alwaysRefinements == 1) "a case" else "cases"} of another"
        if (baseMap.partly > 0) parts += pairs(baseMap.partly, "partly overlaps", "partly overlap")
        if (baseMap.notSettled > 0) parts += "${plural(baseMap.notSettled, "pair")} ${if (baseMap.notSettled == 1) "is" else "are"} not settled"
        val total = baseMap.refinements.size + baseMap.empty.size
        val head = "${baseMap.base} has ${plural(total, "refinement")}" + if (baseMap.empty.isNotEmpty()) " (${baseMap.empty.size} of them empty)." else "."
        if (parts.isEmpty()) return "$head There are no pairs to compare."
        val body = parts.joinToString(", ").replaceFirstChar { it.uppercase() } + "."
        return "$head $body"
    }

    /** The hierarchy as indented lines. An entry with several parents is expanded under the first one only. */
    fun hierarchyLines(hierarchy: Hierarchy): List<String> {
        val lines = mutableListOf<String>()
        val shown = mutableSetOf<String>()
        fun walk(entry: HierarchyEntry, depth: Int) {
            val again = !shown.add(entry.representative)
            val parentsNote = if (again) " (listed again, a case of several refinements)" else ""
            lines += "  ".repeat(depth) + "- " + entry.label + parentsNote
            if (!again) hierarchy.children(entry).forEach { walk(it, depth + 1) }
        }
        hierarchy.roots.forEach { walk(it, 0) }
        return lines
    }

    private fun cell(text: String) = text.replace("|", "\\|").replace("\n", " ")

    /** One of the four answers of a pair, with the case it answers in words as [what]. */
    private data class AnswerInWords(val what: String, val answer: Answer)

    /** The evidence of a pair: every proven fact with the tableau's explanation, and every shown fact with a sketch summary. */
    fun evidence(pair: PairResult): String {
        val items = listOf(
            AnswerInWords("${pair.refinementA} and ${pair.refinementB} together", pair.both),
            AnswerInWords("${pair.refinementA} outside ${pair.refinementB}", pair.aNotB),
            AnswerInWords("${pair.refinementB} outside ${pair.refinementA}", pair.bNotA),
            AnswerInWords("outside both", pair.neither),
        )
        val lines = items.map { (what, answer) ->
            val prefix = when (answer.fact) {
                Fact.IMPOSSIBLE -> "Proven impossible"
                Fact.SHOWN -> "Shown possible"
                Fact.NOT_SETTLED -> "Not settled"
            }
            "$prefix, $what: ${cell(answer.evidence)}"
        }
        // One example for the pair keeps the report short: the first case that a checked example shows.
        val shown = items.firstOrNull { item -> item.answer.example != null }
        val example = shown?.let { (what, answer) -> listOf("Example, $what: ${cell(answer.example!!)}") }.orEmpty()
        return (lines + example).joinToString("<br>")
    }

    /** Two entries of a hierarchy that never overlap, by their representatives, the one first in text order as [firstRepresentative]. */
    private data class DisjointEntries(val firstRepresentative: String, val secondRepresentative: String)

    private fun mermaidId(name: String) = name.replace(Regex("[^A-Za-z0-9_]"), "_")

    /** The Mermaid diagram: arrows for the reduced hierarchy, dashed lines for disjoint pairs. */
    fun mermaid(baseMap: BaseMap): String = buildString {
        appendLine("graph TD")
        val hierarchy = baseMap.hierarchy
        for (entry in hierarchy.entries) appendLine("  ${mermaidId(entry.representative)}[\"${entry.label}\"]")
        for (entry in hierarchy.entries) for (parent in hierarchy.parentsOf(entry.representative)) {
            appendLine("  ${mermaidId(entry.representative)} --> ${mermaidId(parent)}")
        }
        // A disjoint pair of entries is drawn once. A pair is left out when the disjointness of two ancestors already implies it.
        val disjoint = linkedMapOf<DisjointEntries, Relationship>()
        for (pair in baseMap.pairs.filter { it.relationship.isDisjoint }) {
            val firstRepresentative = hierarchy.entryOf(pair.refinementA)!!.representative
            val secondRepresentative = hierarchy.entryOf(pair.refinementB)!!.representative
            val key = if (firstRepresentative <= secondRepresentative) DisjointEntries(firstRepresentative, secondRepresentative) else DisjointEntries(secondRepresentative, firstRepresentative)
            if (disjoint[key] != Relationship.SPLIT) disjoint[key] = pair.relationship
        }
        for ((key, relationship) in disjoint) {
            val firstEntry = hierarchy.entries.first { it.representative == key.firstRepresentative }
            val secondEntry = hierarchy.entries.first { it.representative == key.secondRepresentative }
            val firstAndAncestors = setOf(firstEntry) + hierarchy.ancestors(firstEntry)
            val secondAndAncestors = setOf(secondEntry) + hierarchy.ancestors(secondEntry)
            val implied = disjoint.keys.any { other ->
                val (otherFirst, otherSecond) = other
                other != key &&
                    ((firstAndAncestors.any { it.representative == otherFirst } && secondAndAncestors.any { it.representative == otherSecond }) ||
                        (firstAndAncestors.any { it.representative == otherSecond } && secondAndAncestors.any { it.representative == otherFirst }))
            }
            if (implied) continue
            appendLine("  ${mermaidId(key.firstRepresentative)} -. ${if (relationship == Relationship.SPLIT) "split" else "never overlap"} .- ${mermaidId(key.secondRepresentative)}")
        }
        // The "always a" edges that hold only given the rules are dashed arrows with a label.
        for (edge in ruleEdges(baseMap)) appendLine("  ${mermaidId(edge.sub)} -. \"${edge.label}\" .-> ${mermaidId(edge.sup)}")
    }.trimEnd()

    /**
     * The edges that hold only given the rules, over the representatives of the hierarchy as written. A pair that the rules make "the same records"
     * gives an edge for each direction that the hierarchy as written lacks. A pair that involves a refinement that the rules make empty is left out.
     */
    fun ruleEdges(baseMap: BaseMap): List<RuleEdge> {
        val gone = baseMap.emptyGivenRules.map { it.name }.toSet()
        val out = linkedSetOf<RuleEdge>()
        for (pair in baseMap.pairs) {
            val givenRules = pair.givenRules ?: continue
            if (pair.refinementA in gone || pair.refinementB in gone) continue
            val firstRepresentative = baseMap.hierarchy.entryOf(pair.refinementA)!!.representative
            val secondRepresentative = baseMap.hierarchy.entryOf(pair.refinementB)!!.representative
            if (firstRepresentative == secondRepresentative) continue
            val aInB = pair.relationship == Relationship.A_IN_B_STRICTLY || pair.relationship == Relationship.A_IN_B_POSSIBLY_SAME
            val bInA = pair.relationship == Relationship.B_IN_A_STRICTLY || pair.relationship == Relationship.B_IN_A_POSSIBLY_SAME
            when (givenRules.relationship) {
                Relationship.A_IN_B_STRICTLY, Relationship.A_IN_B_POSSIBLY_SAME -> if (!aInB) out += RuleEdge(firstRepresentative, secondRepresentative, "always a, given the rules")
                Relationship.B_IN_A_STRICTLY, Relationship.B_IN_A_POSSIBLY_SAME -> if (!bInA) out += RuleEdge(secondRepresentative, firstRepresentative, "always a, given the rules")
                Relationship.SAME -> {
                    if (!aInB) out += RuleEdge(firstRepresentative, secondRepresentative, "same, given the rules")
                    if (!bInA) out += RuleEdge(secondRepresentative, firstRepresentative, "same, given the rules")
                }
                else -> {}
            }
        }
        return out.toList()
    }

    private fun factRef(specMap: SpecMap, id: Int): String = specMap.fact(id)?.text ?: "fact $id"

    /** One of the four answers of a pair, with the case it answers in words as [what], the answer as written, and the answer given the rules. */
    private data class AnswerAsWrittenAndGivenRules(val what: String, val asWritten: Answer, val givenRules: Answer)

    /** The sentence that says which answers the rules changed, and with which facts. */
    private fun changeSentence(specMap: SpecMap, pair: PairResult): String {
        val givenRules = pair.givenRules!!
        val items = listOf(
            AnswerAsWrittenAndGivenRules("${pair.refinementA} and ${pair.refinementB} together", pair.both, givenRules.both),
            AnswerAsWrittenAndGivenRules("${pair.refinementA} outside ${pair.refinementB}", pair.aNotB, givenRules.aNotB),
            AnswerAsWrittenAndGivenRules("${pair.refinementB} outside ${pair.refinementA}", pair.bNotA, givenRules.bNotA),
            AnswerAsWrittenAndGivenRules("outside both", pair.neither, givenRules.neither),
        )
        return items.filter { item -> item.asWritten != item.givenRules }.joinToString("<br>") { (what, was, now) ->
            val used = now.facts.joinToString("; ") { "`${cell(factRef(specMap, it))}`" }.ifEmpty { "no fact is named by the proof" }
            "${what}: ${if (was.fact == Fact.SHOWN) "shown possible" else "not settled"} as written, proven impossible given $used. ${cell(now.evidence)}"
        }
    }

    /** The section of the proven facts, or an empty list of lines when the map used none. */
    fun factLines(specMap: SpecMap): List<String> = buildList {
        if (!specMap.usedFacts) return@buildList
        add("## Facts that the rules keep")
        add("")
        add("The map also asked its questions with the facts that the rules keep, which the checker proves by induction over the transactions (the same search that the refusal report makes). The search took ${specMap.factsMillis} ms. " +
            "A fact holds in every state that the acts and the rules can produce. Candidates that the search could not prove are left out (${specMap.unprovenFacts} of them). The answers as written stay the primary answers.")
        add("")
        if (specMap.facts.isEmpty()) add("The search found no fact.") else for (fact in specMap.facts) {
            val where = if (fact.everyCommit == false) " This fact holds at the end of a transaction and may be broken between commits." else ""
            add("- ${fact.kind.word} `${fact.text}` (id ${fact.id}).$where")
            for (source in fact.source) add("  - ${source.replace("\n", " ")}")
        }
    }

    /** One pair of a base whose relationship the facts make stronger: the [baseMap] and the [pair]. */
    private data class StrongerPair(val baseMap: BaseMap, val pair: PairResult)

    /** One refinement of a base that can hold as written and that the rules leave empty: the [baseMap] and the [emptyRefinement]. */
    private data class EmptiedRefinement(val baseMap: BaseMap, val emptyRefinement: EmptyRefinement)

    /** The section that lists every pair whose relationship the facts make stronger. */
    fun strongerLines(specMap: SpecMap): List<String> = buildList {
        if (!specMap.usedFacts) return@buildList
        add("## Relationships that the rules make stronger")
        add("")
        val all = specMap.bases.flatMap { baseMap -> baseMap.stronger.map { pair -> StrongerPair(baseMap, pair) } }
        val gone = specMap.bases.flatMap { baseMap -> baseMap.emptyGivenRules.map { emptyRefinement -> EmptiedRefinement(baseMap, emptyRefinement) } }
        if (all.isEmpty() && gone.isEmpty()) { add("The facts change no relationship."); return@buildList }
        if (all.isNotEmpty()) {
            add("| base | A | B | as written | given the rules | what changed, and the facts that made the difference |")
            add("|---|---|---|---|---|---|")
            for ((baseMap, pair) in all) add("| ${baseMap.base} | ${pair.refinementA} | ${pair.refinementB} | ${pair.relationship.label} | ${pair.givenRules!!.relationship.label} | ${changeSentence(specMap, pair)} |")
        }
        if (gone.isNotEmpty()) {
            add("")
            add("These refinements can hold as written, and the rules leave no record that can be in them:")
            add("")
            for ((baseMap, emptyRefinement) in gone) add("- ${baseMap.base}: ${emptyRefinement.name}, given ${emptyRefinement.facts.joinToString("; ") { "`${factRef(specMap, it)}`" }.ifEmpty { "the facts" }}. ${emptyRefinement.explanation}")
        }
    }

    /** One line about the closing step, or null when no question reached it. */
    fun closingLine(closing: ClosingCounts): String? {
        if (closing.tried == 0) return null
        val failures = if (closing.failures.isEmpty()) "" else closing.failures.counts.joinToString(", ", prefix = ". Failures: ") { reasonCount -> "${reasonCount.count} x ${reasonCount.reason}" }
        return "Closing: ${closing.tried} questions tried to close collections, ${closing.succeeded} ended in a checked example, ${closing.failed} did not, " +
            "${closing.membersAdded} members were added, ${closing.caps} stopped at a cap, ${closing.millis} ms$failures."
    }

    /** The Markdown report of one spec. */
    fun markdown(specMap: SpecMap): String = buildString {
        appendLine("# Refinement map: ${specMap.spec}")
        appendLine()
        appendLine("The map took ${specMap.millis} ms, with constraints set to ${specMap.moment.use.word}. Every relationship below is proven by the tableau, or shown by one of the tableau's sketches. Anything else is reported as not settled.")
        closingLine(specMap.closing)?.let { appendLine(); appendLine(it) }
        for (baseMap in specMap.bases) {
            appendLine()
            appendLine("## ${baseMap.base}")
            appendLine()
            appendLine(paragraph(baseMap))
            appendLine()
            appendLine("### Hierarchy")
            appendLine()
            val lines = hierarchyLines(baseMap.hierarchy)
            if (lines.isEmpty()) appendLine("There are no refinements to place.") else lines.forEach(::appendLine)
            appendLine()
            appendLine("### Pairs")
            appendLine()
            if (baseMap.pairs.isEmpty()) appendLine("There are no pairs to compare.") else {
                appendLine("| A | B | relationship | evidence |")
                appendLine("|---|---|---|---|")
                for (pair in baseMap.pairs) appendLine("| ${pair.refinementA} | ${pair.refinementB} | ${cell(pair.description)}${if (pair.stronger) " **Stronger given the rules: ${pair.givenRules!!.relationship.label}.**" else ""} | ${evidence(pair)} |")
            }
            appendLine()
            appendLine("### Diagram")
            appendLine()
            appendLine("```mermaid")
            appendLine(mermaid(baseMap))
            appendLine("```")
            if (baseMap.empty.isNotEmpty()) {
                appendLine()
                appendLine("### Empty refinements")
                appendLine()
                appendLine("No record can be in these refinements, so the refinements are left out of the pairs.")
                appendLine()
                for (emptyRefinement in baseMap.empty) appendLine("- ${emptyRefinement.name}: ${emptyRefinement.explanation}")
            }
        }
        for (lines in listOf(factLines(specMap), strongerLines(specMap))) if (lines.isNotEmpty()) { appendLine(); lines.forEach(::appendLine) }
        if (specMap.emptyShapes.isNotEmpty()) {
            appendLine()
            appendLine("## Base shapes with no record")
            appendLine()
            appendLine("The constraints together forbid every record of these shapes, so no record of the shape can exist at rest.")
            appendLine()
            for (emptyShape in specMap.emptyShapes) appendLine("- ${emptyShape.name}: ${emptyShape.explanation}")
        }
        if (specMap.skipped.isNotEmpty()) {
            appendLine()
            appendLine("## Skipped refinements")
            appendLine()
            appendLine("These refinements do not have exactly one base shape, so the map does not compare them.")
            appendLine()
            for (skipped in specMap.skipped) appendLine("- ${skipped.name}: over ${if (skipped.bases.isEmpty()) "no base shape" else skipped.bases.sorted().joinToString(" and ")}.")
        }
    }.trimEnd()

    /** The text for the terminal: the paragraph, the hierarchy, and one line for each pair. */
    fun text(specMap: SpecMap): String = buildString {
        appendLine("Refinement map of ${specMap.spec} (${specMap.millis} ms, constraints ${specMap.moment.use.word})")
        closingLine(specMap.closing)?.let { appendLine(it) }
        if (specMap.usedFacts) appendLine("Facts from the rules: ${specMap.facts.size} proven (${specMap.factsMillis} ms), ${specMap.strongerCount} pairs stronger given the rules.")
        for (baseMap in specMap.bases) {
            appendLine()
            appendLine("${baseMap.base}: ${paragraph(baseMap)}")
            hierarchyLines(baseMap.hierarchy).forEach { appendLine("  $it") }
            for (pair in baseMap.pairs) appendLine("  ${pair.refinementA} / ${pair.refinementB}: ${pair.relationship.label}" + if (pair.stronger) " (given the rules: ${pair.givenRules!!.relationship.label})" else "")
            for (emptyRefinement in baseMap.emptyGivenRules) appendLine("  empty given the rules: ${emptyRefinement.name}")
            for (emptyRefinement in baseMap.empty) appendLine("  empty: ${emptyRefinement.name}")
        }
        for (skipped in specMap.skipped) appendLine("skipped: ${skipped.name}")
        for (emptyShape in specMap.emptyShapes) appendLine("no record can exist: ${emptyShape.name}")
    }.trimEnd()

    /** The Markdown index that lists each spec with its counts. */
    fun index(maps: List<SpecMap>, notLoaded: List<String> = emptyList()): String = buildString {
        appendLine("# Refinement maps of the examples")
        appendLine()
        appendLine("Each row counts the pairs of refinements over one spec, sorted into the relationships that the tableau could settle. Pairs that involve an empty refinement are not counted. The counts are the answers as written; the column \"stronger given the rules\" counts the pairs whose relationship the facts that the rules keep make stronger.")
        appendLine()
        appendLine("| spec | refinements | empty | pairs | same | always a | split | never overlap | partly overlap | not settled | skipped | facts | stronger given the rules | ms |")
        appendLine("|---|---|---|---|---|---|---|---|---|---|---|---|---|---|")
        for (specMap in maps) appendLine("| [${specMap.spec}](map-${specMap.spec}.md) | ${specMap.refinementCount} | ${specMap.emptyCount} | ${specMap.pairCount} | ${specMap.same} | ${specMap.always} | ${specMap.splits} | ${specMap.neverOverlaps} | ${specMap.partly} | ${specMap.notSettled} | ${specMap.skipped.size} | ${specMap.facts.size} | ${specMap.strongerCount} | ${specMap.millis} |")
        appendLine("| total | ${maps.sumOf { it.refinementCount }} | ${maps.sumOf { it.emptyCount }} | ${maps.sumOf { it.pairCount }} | ${maps.sumOf { it.same }} | ${maps.sumOf { it.always }} | ${maps.sumOf { it.splits }} | ${maps.sumOf { it.neverOverlaps }} | ${maps.sumOf { it.partly }} | ${maps.sumOf { it.notSettled }} | ${maps.sumOf { it.skipped.size }} | ${maps.sumOf { it.facts.size }} | ${maps.sumOf { it.strongerCount }} | ${maps.sumOf { it.millis }} |")
        val closing = maps.map { it.closing }
        appendLine()
        appendLine("Closing step, over every spec: ${closing.sumOf { it.tried }} questions tried to close collections, ${closing.sumOf { it.succeeded }} ended in a checked example, " +
            "${closing.sumOf { it.failed }} did not, ${closing.sumOf { it.membersAdded }} members were added, ${closing.sumOf { it.caps }} questions stopped at a cap, ${closing.sumOf { it.millis }} ms.")
        val failures = ReasonCounts.sumOf(closing.map { closingCounts -> closingCounts.failures })
        if (failures.isNotEmpty()) appendLine("Failures by reason: " + failures.counts.joinToString(", ") { reasonCount -> "${reasonCount.count} x ${reasonCount.reason}" } + ".")
        if (notLoaded.isNotEmpty()) {
            appendLine()
            appendLine("Specs that did not load: ${notLoaded.joinToString("; ")}.")
        }
    }.trimEnd()
}
