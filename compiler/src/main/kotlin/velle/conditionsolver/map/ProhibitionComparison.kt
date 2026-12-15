package velle.conditionsolver.map

import velle.conditionsolver.conditions.Conditions
import velle.conditionsolver.tableau.ProhibitionUse
import velle.conditionsolver.tableau.Tableau

/** The map of one spec under one setting of [ProhibitionUse]. */
data class SettingRun(val use: ProhibitionUse, val map: SpecMap)

/**
 * A pair of refinements whose classification is not the same under every setting. [labels] gives the classification
 * under each setting, [prohibitions] the numbers of the prohibitions that the proofs name for the later settings,
 * [evidence] one line for each question whose answer changed, and [effect] whether the change gained a proof, lost
 * certainty (an answer that was shown possible is now not settled), or both.
 */
data class PairChange(
    val base: String,
    val refinementA: String,
    val refinementB: String,
    val labels: Map<ProhibitionUse, String>,
    val prohibitions: List<Int>,
    val evidence: List<String>,
    val effect: String,
)

/** The maps of one spec under the three settings, and the pairs that the settings classify differently. */
data class ProhibitionComparisonResult(
    val spec: String,
    val prohibitions: List<String>,
    val runs: List<SettingRun>,
    val changes: List<PairChange>,
) {
    fun run(use: ProhibitionUse): SettingRun = runs.first { it.use == use }

    /** The pairs whose classification under [from] differs from the classification under [to]. */
    fun changedBetween(from: ProhibitionUse, to: ProhibitionUse): List<PairChange> =
        changes.filter { it.labels[from] != it.labels[to] }
}

/**
 * Builds the refinement map of a spec three times, with prohibitions off, with the prohibitions that no rule can move
 * (between commits), and with every prohibition, and lists the pairs of refinements that the settings classify differently.
 */
object ProhibitionComparison {
    private const val EMPTY = "involves an empty refinement"

    fun compare(conditions: Conditions, spec: String): ProhibitionComparisonResult {
        val runs = ProhibitionUse.entries.map { use ->
            SettingRun(use, RefinementMap.build(conditions, spec, Tableau(conditions, prohibitionUse = use), useFacts = false))
        }
        val written = conditions.prohibitions.mapIndexed { i, p -> "${i + 1}: ${p.written}" }
        return ProhibitionComparisonResult(spec, written, runs, changes(runs))
    }

    private fun changes(runs: List<SettingRun>): List<PairChange> {
        val bases = runs.flatMap { r -> r.map.bases.map { it.base } }.distinct()
        val out = mutableListOf<PairChange>()
        for (base in bases) {
            val perSetting = runs.associate { it.use to it.map.bases.firstOrNull { b -> b.base == base } }
            val names = perSetting.values.filterNotNull().flatMap { it.refinements + it.empty.map { e -> e.name } }.distinct()
            for (i in names.indices) for (j in i + 1 until names.size) {
                val a = names[i]
                val b = names[j]
                val labels = runs.associate { it.use to labelOf(perSetting.getValue(it.use), a, b) }
                if (labels.values.toSet().size < 2) continue
                out += describe(base, a, b, labels, runs.associate { it.use to perSetting.getValue(it.use) })
            }
        }
        return out
    }

    private fun pairOf(base: BaseMap?, a: String, b: String): PairResult? =
        base?.pairs?.firstOrNull { it.refinementA == a && it.refinementB == b }

    private fun labelOf(base: BaseMap?, a: String, b: String): String {
        if (base == null) return "not mapped"
        if (base.empty.any { it.name == a || it.name == b }) return EMPTY
        return pairOf(base, a, b)?.relationship?.label ?: "not mapped"
    }

    private fun describe(base: String, a: String, b: String, labels: Map<ProhibitionUse, String>, bases: Map<ProhibitionUse, BaseMap?>): PairChange {
        val uses = ProhibitionUse.entries
        val evidence = mutableListOf<String>()
        val numbers = sortedSetOf<Int>()
        var gained = false
        var lost = false
        // Compare each setting with the one before it, and say what changed at each step.
        for (k in 1 until uses.size) {
            val before = uses[k - 1]
            val now = uses[k]
            if (labels[before] == labels[now]) continue
            val empties = bases[now]?.empty?.filter { it.name == a || it.name == b }.orEmpty()
            if (labels[now] == EMPTY && labels[before] != EMPTY) {
                for (e in empties) {
                    evidence += "${now.word}: ${e.name} is empty, because ${terse(e.explanation)}"
                    numbers += e.prohibitions
                    gained = true
                }
                continue
            }
            val old = pairOf(bases[before], a, b)
            val new = pairOf(bases[now], a, b)
            if (new == null) continue
            for ((what, x, y) in listOf(
                Triple("$a and $b together", old?.both, new.both),
                Triple("$a outside $b", old?.aNotB, new.aNotB),
                Triple("$b outside $a", old?.bNotA, new.bNotA),
                Triple("outside both", old?.neither, new.neither),
            )) {
                if (x?.fact == y.fact) continue
                val word = when (y.fact) {
                    Fact.IMPOSSIBLE -> "now proven impossible"
                    Fact.SHOWN -> "now shown possible"
                    Fact.NOT_SETTLED -> "now not settled"
                }
                evidence += "${now.word}: $what, $word: ${terse(y.evidence)}"
                numbers += y.prohibitions
                if (y.fact == Fact.IMPOSSIBLE) gained = true
                if (y.fact == Fact.NOT_SETTLED) lost = true
            }
        }
        val effect = when {
            gained && lost -> "proof gained, certainty lost"
            gained -> "proof gained"
            lost -> "certainty lost"
            else -> "other"
        }
        return PairChange(base, a, b, labels, numbers.toList(), evidence, effect)
    }

    /**
     * Shortens a sentence of evidence by dropping the expansions that the tableau prints after a name: a derived value is
     * printed by its name (`this.balance`), not as `this.balance (= ...)`, and a refinement is printed by its name, not with
     * `(which means: ...)`.
     */
    internal fun terse(text: String): String {
        var out = text
        for (marker in listOf(" (= ", " (which means: ")) {
            while (true) {
                val start = out.indexOf(marker)
                if (start < 0) break
                var depth = 0
                var end = start
                while (end < out.length) {
                    when (out[end]) {
                        '(' -> depth++
                        ')' -> { depth--; if (depth == 0) break }
                    }
                    end++
                }
                out = out.substring(0, start) + if (end < out.length) out.substring(end + 1) else ""
            }
        }
        return out.replace(Regex("\\s+"), " ").trim()
    }
}
