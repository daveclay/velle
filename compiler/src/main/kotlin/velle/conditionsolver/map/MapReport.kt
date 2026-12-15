package velle.conditionsolver.map

/** Turns a [SpecMap] into text for the terminal and into Markdown for the reports folder. */
object MapReport {
    private fun plural(n: Int, one: String, many: String = one + "s") = "$n ${if (n == 1) one else many}"

    /** The short paragraph, in plain words, that opens the section of a base shape. */
    fun paragraph(b: BaseMap): String {
        fun pairs(n: Int, singular: String, many: String) = "${plural(n, "pair")} ${if (n == 1) singular else many}"
        val parts = mutableListOf<String>()
        if (b.splits > 0) parts += pairs(b.splits, "splits", "split") + " the ${b.base} records between them"
        if (b.neverOverlaps > 0) parts += pairs(b.neverOverlaps, "never overlaps", "never overlap") + " without covering every record"
        if (b.same > 0) parts += pairs(b.same, "is", "are") + " the same records"
        val alwaysRefinements = b.pairs.filter { it.relationship.isAlways }.map {
            if (it.relationship == Relationship.A_IN_B_STRICTLY || it.relationship == Relationship.A_IN_B_POSSIBLY_SAME) it.refinementA else it.refinementB
        }.distinct().size
        if (alwaysRefinements > 0) parts += "${plural(alwaysRefinements, "refinement")} ${if (alwaysRefinements == 1) "is" else "are"} always ${if (alwaysRefinements == 1) "a case" else "cases"} of another"
        if (b.partly > 0) parts += pairs(b.partly, "partly overlaps", "partly overlap")
        if (b.notSettled > 0) parts += "${plural(b.notSettled, "pair")} ${if (b.notSettled == 1) "is" else "are"} not settled"
        val total = b.refinements.size + b.empty.size
        val head = "${b.base} has ${plural(total, "refinement")}" + if (b.empty.isNotEmpty()) " (${b.empty.size} of them empty)." else "."
        if (parts.isEmpty()) return "$head There are no pairs to compare."
        val body = parts.joinToString(", ").replaceFirstChar { it.uppercase() } + "."
        return "$head $body"
    }

    /** The hierarchy as indented lines. An entry with several parents is expanded under the first one only. */
    fun hierarchyLines(h: Hierarchy): List<String> {
        val lines = mutableListOf<String>()
        val shown = mutableSetOf<String>()
        fun walk(e: HierarchyEntry, depth: Int) {
            val again = !shown.add(e.representative)
            val parentsNote = if (again) " (listed again, a case of several refinements)" else ""
            lines += "  ".repeat(depth) + "- " + e.label + parentsNote
            if (!again) h.children(e).forEach { walk(it, depth + 1) }
        }
        h.roots.forEach { walk(it, 0) }
        return lines
    }

    private fun cell(s: String) = s.replace("|", "\\|").replace("\n", " ")

    /** The evidence of a pair: every proven fact with the tableau's explanation, and every shown fact with a sketch summary. */
    fun evidence(p: PairResult): String {
        val items = listOf(
            "${p.refinementA} and ${p.refinementB} together" to p.both,
            "${p.refinementA} outside ${p.refinementB}" to p.aNotB,
            "${p.refinementB} outside ${p.refinementA}" to p.bNotA,
            "outside both" to p.neither,
        )
        val lines = items.map { (what, ans) ->
            val prefix = when (ans.fact) {
                Fact.IMPOSSIBLE -> "Proven impossible"
                Fact.SHOWN -> "Shown possible"
                Fact.NOT_SETTLED -> "Not settled"
            }
            "$prefix, $what: ${cell(ans.evidence)}"
        }
        // One example for the pair keeps the report short: the first case that a checked example shows.
        val shown = items.firstOrNull { it.second.example != null }
        val example = shown?.let { (what, ans) -> listOf("Example, $what: ${cell(ans.example!!)}") }.orEmpty()
        return (lines + example).joinToString("<br>")
    }

    private fun mermaidId(name: String) = name.replace(Regex("[^A-Za-z0-9_]"), "_")

    /** The Mermaid diagram: arrows for the reduced hierarchy, dashed lines for disjoint pairs. */
    fun mermaid(b: BaseMap): String = buildString {
        appendLine("graph TD")
        val h = b.hierarchy
        for (e in h.entries) appendLine("  ${mermaidId(e.representative)}[\"${e.label}\"]")
        for (e in h.entries) for (p in h.parents[e.representative].orEmpty()) {
            appendLine("  ${mermaidId(e.representative)} --> ${mermaidId(p)}")
        }
        // A disjoint pair of entries is drawn once. A pair is left out when the disjointness of two ancestors already implies it.
        val disjoint = linkedMapOf<Pair<String, String>, Relationship>()
        for (p in b.pairs.filter { it.relationship.isDisjoint }) {
            val x = h.entryOf(p.refinementA)!!.representative
            val y = h.entryOf(p.refinementB)!!.representative
            val key = if (x <= y) x to y else y to x
            if (disjoint[key] != Relationship.SPLIT) disjoint[key] = p.relationship
        }
        for ((key, rel) in disjoint) {
            val ex = h.entries.first { it.representative == key.first }
            val ey = h.entries.first { it.representative == key.second }
            val upX = setOf(ex) + h.ancestors(ex)
            val upY = setOf(ey) + h.ancestors(ey)
            val implied = disjoint.keys.any { (k1, k2) ->
                (k1 to k2) != key &&
                    ((upX.any { it.representative == k1 } && upY.any { it.representative == k2 }) ||
                        (upX.any { it.representative == k2 } && upY.any { it.representative == k1 }))
            }
            if (implied) continue
            appendLine("  ${mermaidId(key.first)} -. ${if (rel == Relationship.SPLIT) "split" else "never overlap"} .- ${mermaidId(key.second)}")
        }
        // The "always a" edges that hold only given the rules are dashed arrows with a label.
        for (e in ruleEdges(b)) appendLine("  ${mermaidId(e.first)} -. \"${e.third}\" .-> ${mermaidId(e.second)}")
    }.trimEnd()

    /**
     * The edges that hold only given the rules, as (sub, sup, label) over the representatives of the hierarchy as written. A pair that the rules make "the same records"
     * gives an edge for each direction that the hierarchy as written lacks. A pair that involves a refinement that the rules make empty is left out.
     */
    fun ruleEdges(b: BaseMap): List<Triple<String, String, String>> {
        val gone = b.emptyGivenRules.map { it.name }.toSet()
        val out = linkedSetOf<Triple<String, String, String>>()
        for (p in b.pairs) {
            val g = p.givenRules ?: continue
            if (p.refinementA in gone || p.refinementB in gone) continue
            val x = b.hierarchy.entryOf(p.refinementA)!!.representative
            val y = b.hierarchy.entryOf(p.refinementB)!!.representative
            if (x == y) continue
            val aInB = p.relationship == Relationship.A_IN_B_STRICTLY || p.relationship == Relationship.A_IN_B_POSSIBLY_SAME
            val bInA = p.relationship == Relationship.B_IN_A_STRICTLY || p.relationship == Relationship.B_IN_A_POSSIBLY_SAME
            when (g.relationship) {
                Relationship.A_IN_B_STRICTLY, Relationship.A_IN_B_POSSIBLY_SAME -> if (!aInB) out += Triple(x, y, "always a, given the rules")
                Relationship.B_IN_A_STRICTLY, Relationship.B_IN_A_POSSIBLY_SAME -> if (!bInA) out += Triple(y, x, "always a, given the rules")
                Relationship.SAME -> {
                    if (!aInB) out += Triple(x, y, "same, given the rules")
                    if (!bInA) out += Triple(y, x, "same, given the rules")
                }
                else -> {}
            }
        }
        return out.toList()
    }

    private fun factRef(m: SpecMap, id: Int): String = m.fact(id)?.text ?: "fact $id"

    /** The sentence that says which answers the rules changed, and with which facts. */
    private fun changeSentence(m: SpecMap, p: PairResult): String {
        val g = p.givenRules!!
        val items = listOf(
            Triple("${p.refinementA} and ${p.refinementB} together", p.both, g.both),
            Triple("${p.refinementA} outside ${p.refinementB}", p.aNotB, g.aNotB),
            Triple("${p.refinementB} outside ${p.refinementA}", p.bNotA, g.bNotA),
            Triple("outside both", p.neither, g.neither),
        )
        return items.filter { it.second != it.third }.joinToString("<br>") { (what, was, now) ->
            val used = now.facts.joinToString("; ") { "`${cell(factRef(m, it))}`" }.ifEmpty { "no fact is named by the proof" }
            "${what}: ${if (was.fact == Fact.SHOWN) "shown possible" else "not settled"} as written, proven impossible given $used. ${cell(now.evidence)}"
        }
    }

    /** The section of the proven facts, or an empty list of lines when the map used none. */
    fun factLines(m: SpecMap): List<String> = buildList {
        if (!m.usedFacts) return@buildList
        add("## Facts that the rules keep")
        add("")
        add("The map also asked its questions with the facts that the rules keep, which the checker proves by induction over the transactions (the same search that the refusal report makes). The search took ${m.factsMillis} ms. " +
            "A fact holds in every state that the acts and the rules can produce. Candidates that the search could not prove are left out (${m.unprovenFacts} of them). The answers as written stay the primary answers.")
        add("")
        if (m.facts.isEmpty()) add("The search found no fact.") else for (f in m.facts) {
            val where = if (f.everyCommit == false) " This fact holds at the end of a transaction and may be broken between commits." else ""
            add("- ${f.kind.word} `${f.text}` (id ${f.id}).$where")
            for (s in f.source) add("  - ${s.replace("\n", " ")}")
        }
    }

    /** The section that lists every pair whose relationship the facts make stronger. */
    fun strongerLines(m: SpecMap): List<String> = buildList {
        if (!m.usedFacts) return@buildList
        add("## Relationships that the rules make stronger")
        add("")
        val all = m.bases.flatMap { b -> b.stronger.map { b to it } }
        val gone = m.bases.flatMap { b -> b.emptyGivenRules.map { b to it } }
        if (all.isEmpty() && gone.isEmpty()) { add("The facts change no relationship."); return@buildList }
        if (all.isNotEmpty()) {
            add("| base | A | B | as written | given the rules | what changed, and the facts that made the difference |")
            add("|---|---|---|---|---|---|")
            for ((b, p) in all) add("| ${b.base} | ${p.refinementA} | ${p.refinementB} | ${p.relationship.label} | ${p.givenRules!!.relationship.label} | ${changeSentence(m, p)} |")
        }
        if (gone.isNotEmpty()) {
            add("")
            add("These refinements can hold as written, and the rules leave no record that can be in them:")
            add("")
            for ((b, e) in gone) add("- ${b.base}: ${e.name}, given ${e.facts.joinToString("; ") { "`${factRef(m, it)}`" }.ifEmpty { "the facts" }}. ${e.explanation}")
        }
    }

    /** One line about the closing step, or null when no question reached it. */
    fun closingLine(c: ClosingCounts): String? {
        if (c.tried == 0) return null
        val failures = if (c.failures.isEmpty()) "" else c.failures.entries.joinToString(", ", prefix = ". Failures: ") { "${it.value} x ${it.key}" }
        return "Closing: ${c.tried} questions tried to close collections, ${c.succeeded} ended in a checked example, ${c.failed} did not, " +
            "${c.membersAdded} members were added, ${c.caps} stopped at a cap, ${c.millis} ms$failures."
    }

    /** The Markdown report of one spec. */
    fun markdown(m: SpecMap): String = buildString {
        appendLine("# Refinement map: ${m.spec}")
        appendLine()
        appendLine("The map took ${m.millis} ms, with prohibitions set to ${m.use.word}. Every relationship below is proven by the tableau, or shown by one of the tableau's sketches. Anything else is reported as not settled.")
        closingLine(m.closing)?.let { appendLine(); appendLine(it) }
        for (b in m.bases) {
            appendLine()
            appendLine("## ${b.base}")
            appendLine()
            appendLine(paragraph(b))
            appendLine()
            appendLine("### Hierarchy")
            appendLine()
            val lines = hierarchyLines(b.hierarchy)
            if (lines.isEmpty()) appendLine("There are no refinements to place.") else lines.forEach(::appendLine)
            appendLine()
            appendLine("### Pairs")
            appendLine()
            if (b.pairs.isEmpty()) appendLine("There are no pairs to compare.") else {
                appendLine("| A | B | relationship | evidence |")
                appendLine("|---|---|---|---|")
                for (p in b.pairs) appendLine("| ${p.refinementA} | ${p.refinementB} | ${cell(p.description)}${if (p.stronger) " **Stronger given the rules: ${p.givenRules!!.relationship.label}.**" else ""} | ${evidence(p)} |")
            }
            appendLine()
            appendLine("### Diagram")
            appendLine()
            appendLine("```mermaid")
            appendLine(mermaid(b))
            appendLine("```")
            if (b.empty.isNotEmpty()) {
                appendLine()
                appendLine("### Empty refinements")
                appendLine()
                appendLine("No record can be in these refinements, so the refinements are left out of the pairs.")
                appendLine()
                for (e in b.empty) appendLine("- ${e.name}: ${e.explanation}")
            }
        }
        for (lines in listOf(factLines(m), strongerLines(m))) if (lines.isNotEmpty()) { appendLine(); lines.forEach(::appendLine) }
        if (m.emptyShapes.isNotEmpty()) {
            appendLine()
            appendLine("## Base shapes with no record")
            appendLine()
            appendLine("The prohibitions together forbid every record of these shapes, so no record of the shape can exist at rest.")
            appendLine()
            for (e in m.emptyShapes) appendLine("- ${e.name}: ${e.explanation}")
        }
        if (m.skipped.isNotEmpty()) {
            appendLine()
            appendLine("## Skipped refinements")
            appendLine()
            appendLine("These refinements do not have exactly one base shape, so the map does not compare them.")
            appendLine()
            for (s in m.skipped) appendLine("- ${s.name}: over ${if (s.bases.isEmpty()) "no base shape" else s.bases.sorted().joinToString(" and ")}.")
        }
    }.trimEnd()

    /** The text for the terminal: the paragraph, the hierarchy, and one line for each pair. */
    fun text(m: SpecMap): String = buildString {
        appendLine("Refinement map of ${m.spec} (${m.millis} ms, prohibitions ${m.use.word})")
        closingLine(m.closing)?.let { appendLine(it) }
        if (m.usedFacts) appendLine("Facts from the rules: ${m.facts.size} proven (${m.factsMillis} ms), ${m.strongerCount} pairs stronger given the rules.")
        for (b in m.bases) {
            appendLine()
            appendLine("${b.base}: ${paragraph(b)}")
            hierarchyLines(b.hierarchy).forEach { appendLine("  $it") }
            for (p in b.pairs) appendLine("  ${p.refinementA} / ${p.refinementB}: ${p.relationship.label}" + if (p.stronger) " (given the rules: ${p.givenRules!!.relationship.label})" else "")
            for (e in b.emptyGivenRules) appendLine("  empty given the rules: ${e.name}")
            for (e in b.empty) appendLine("  empty: ${e.name}")
        }
        for (s in m.skipped) appendLine("skipped: ${s.name}")
        for (e in m.emptyShapes) appendLine("no record can exist: ${e.name}")
    }.trimEnd()

    /** The Markdown index that lists each spec with its counts. */
    fun index(maps: List<SpecMap>, notLoaded: List<String> = emptyList()): String = buildString {
        appendLine("# Refinement maps of the examples")
        appendLine()
        appendLine("Each row counts the pairs of refinements over one spec, sorted into the relationships that the tableau could settle. Pairs that involve an empty refinement are not counted. The counts are the answers as written; the column \"stronger given the rules\" counts the pairs whose relationship the facts that the rules keep make stronger.")
        appendLine()
        appendLine("| spec | refinements | empty | pairs | same | always a | split | never overlap | partly overlap | not settled | skipped | facts | stronger given the rules | ms |")
        appendLine("|---|---|---|---|---|---|---|---|---|---|---|---|---|---|")
        for (m in maps) appendLine("| [${m.spec}](map-${m.spec}.md) | ${m.refinementCount} | ${m.emptyCount} | ${m.pairCount} | ${m.same} | ${m.always} | ${m.splits} | ${m.neverOverlaps} | ${m.partly} | ${m.notSettled} | ${m.skipped.size} | ${m.facts.size} | ${m.strongerCount} | ${m.millis} |")
        appendLine("| total | ${maps.sumOf { it.refinementCount }} | ${maps.sumOf { it.emptyCount }} | ${maps.sumOf { it.pairCount }} | ${maps.sumOf { it.same }} | ${maps.sumOf { it.always }} | ${maps.sumOf { it.splits }} | ${maps.sumOf { it.neverOverlaps }} | ${maps.sumOf { it.partly }} | ${maps.sumOf { it.notSettled }} | ${maps.sumOf { it.skipped.size }} | ${maps.sumOf { it.facts.size }} | ${maps.sumOf { it.strongerCount }} | ${maps.sumOf { it.millis }} |")
        val closing = maps.map { it.closing }
        appendLine()
        appendLine("Closing step, over every spec: ${closing.sumOf { it.tried }} questions tried to close collections, ${closing.sumOf { it.succeeded }} ended in a checked example, " +
            "${closing.sumOf { it.failed }} did not, ${closing.sumOf { it.membersAdded }} members were added, ${closing.sumOf { it.caps }} questions stopped at a cap, ${closing.sumOf { it.millis }} ms.")
        val failures = closing.flatMap { it.failures.entries }.groupBy({ it.key }, { it.value }).mapValues { it.value.sum() }
        if (failures.isNotEmpty()) appendLine("Failures by reason: " + failures.entries.joinToString(", ") { "${it.value} x ${it.key}" } + ".")
        if (notLoaded.isNotEmpty()) {
            appendLine()
            appendLine("Specs that did not load: ${notLoaded.joinToString("; ")}.")
        }
    }.trimEnd()
}
