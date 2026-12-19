package conditionsolver.map

import conditionsolver.conditions.Conditions
import conditionsolver.tableau.Moment
import conditionsolver.tableau.Tableau

/** The map of one spec at one [Moment]. */
data class SettingRun(val moment: Moment, val map: SpecMap)

/**
 * A pair of refinements whose classification is not the same under every setting. [labels] gives the classification
 * under each setting, [prohibitions] the numbers of the prohibitions that the proofs name for the later settings,
 * [evidence] one line for each question whose answer changed, and [effect] whether the change gained a proof, lost
 * certainty (an answer that was shown possible is now not settled), or both.
 */
data class PairChange(
    val base: String,
    val a: String,
    val b: String,
    val labels: Map<Moment, String>,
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
    fun run(moment: Moment): SettingRun = runs.first { it.moment == moment }

    /** The pairs whose classification under [from] differs from the classification under [to]. */
    fun changedBetween(from: Moment, to: Moment): List<PairChange> =
        changes.filter { it.labels[from] != it.labels[to] }
}

/**
 * Builds the refinement map of a spec three times, with prohibitions off, with the prohibitions that no rule can move
 * (between commits), and with every prohibition, and lists the pairs of refinements that the settings classify differently.
 */
object ProhibitionComparison {
    private const val EMPTY = "involves an empty refinement"

    /** The three moments that the comparison covers, from the weakest to the strongest. [Moment.AtArrival] behaves like [Moment.AtRest], so the comparison leaves the moment out. */
    private val COMPARED = listOf(Moment.Anytime, Moment.DuringTransaction, Moment.AtRest)

    fun compare(conditions: Conditions, spec: String): ProhibitionComparisonResult {
        val runs = COMPARED.map { moment ->
            SettingRun(moment, RefinementMap.build(conditions, spec, Tableau(conditions, moment = moment), useFacts = false))
        }
        val written = conditions.prohibitions.mapIndexed { i, p -> "${i + 1}: ${p.written}" }
        return ProhibitionComparisonResult(spec, written, runs, changes(runs))
    }

    private fun changes(runs: List<SettingRun>): List<PairChange> {
        val bases = runs.flatMap { r -> r.map.bases.map { it.base } }.distinct()
        val out = mutableListOf<PairChange>()
        for (base in bases) {
            val perSetting = runs.associate { it.moment to it.map.bases.firstOrNull { b -> b.base == base } }
            val names = perSetting.values.filterNotNull().flatMap { it.refinements + it.empty.map { e -> e.name } }.distinct()
            for (i in names.indices) for (j in i + 1 until names.size) {
                val a = names[i]
                val b = names[j]
                val labels = runs.associate { it.moment to labelOf(perSetting.getValue(it.moment), a, b) }
                if (labels.values.toSet().size < 2) continue
                out += describe(base, a, b, labels, runs.associate { it.moment to perSetting.getValue(it.moment) })
            }
        }
        return out
    }

    private fun pairOf(base: BaseMap?, a: String, b: String): PairResult? =
        base?.pairs?.firstOrNull { it.a == a && it.b == b }

    private fun labelOf(base: BaseMap?, a: String, b: String): String {
        if (base == null) return "not mapped"
        if (base.empty.any { it.name == a || it.name == b }) return EMPTY
        return pairOf(base, a, b)?.relationship?.label ?: "not mapped"
    }

    private fun describe(base: String, a: String, b: String, labels: Map<Moment, String>, bases: Map<Moment, BaseMap?>): PairChange {
        val uses = COMPARED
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
                    evidence += "${now.use.word}: ${e.name} is empty, because ${terse(e.explanation)}"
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
                evidence += "${now.use.word}: $what, $word: ${terse(y.evidence)}"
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
