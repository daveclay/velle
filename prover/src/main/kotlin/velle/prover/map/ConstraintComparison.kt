package velle.prover.map

import velle.prover.conditions.Conditions
import velle.prover.tableau.Moment
import velle.prover.tableau.Tableau

/** The map of one spec at one [Moment]. */
data class SettingRun(val moment: Moment, val map: SpecMap)

/**
 * A pair of refinements whose classification is not the same under every setting. [labels] gives the classification
 * under each setting, in the order of the settings, [constraints] the numbers of the constraints that the proofs name for the later settings,
 * [evidence] one line for each question whose answer changed, and [effect] whether the change gained a proof, lost
 * certainty (an answer that was shown possible is now not settled), or both.
 */
data class PairChange(
    val base: String,
    val refinementA: String,
    val refinementB: String,
    val labels: List<MomentLabel>,
    val constraints: List<Int>,
    val evidence: List<String>,
    val effect: ChangeEffect,
) {
    /** The classification of the pair under the setting [moment], or null when the comparison did not run that setting. */
    fun labelAt(moment: Moment): String? = labels.firstOrNull { momentLabel -> momentLabel.moment == moment }?.label
}

/** The classification [label] of a pair of refinements under the setting [moment]. */
data class MomentLabel(val moment: Moment, val label: String)

/** What a change of classification did to the answers of a pair: gained a proof, lost certainty, both, or neither. */
enum class ChangeEffect(val label: String, val gainsProof: Boolean, val losesCertainty: Boolean) {
    GAINED_AND_LOST("proof gained, certainty lost", true, true),
    GAINED("proof gained", true, false),
    LOST("certainty lost", false, true),
    OTHER("other", false, false);

    override fun toString(): String = label
}

/** The maps of one spec under the three settings, and the pairs that the settings classify differently. */
data class ConstraintComparisonResult(
    val spec: String,
    val constraints: List<String>,
    val runs: List<SettingRun>,
    val changes: List<PairChange>,
) {
    fun run(moment: Moment): SettingRun = runs.first { it.moment == moment }

    /** The pairs whose classification under [from] differs from the classification under [to]. */
    fun changedBetween(from: Moment, to: Moment): List<PairChange> =
        changes.filter { change -> change.labelAt(from) != change.labelAt(to) }
}

/**
 * Builds the refinement map of a spec three times, with constraints off, with the constraints that no rule can move
 * (between commits), and with every constraint, and lists the pairs of refinements that the settings classify differently.
 */
object ConstraintComparison {
    private const val EMPTY = "involves an empty refinement"

    /** The three moments that the comparison covers, from the weakest to the strongest. [Moment.AtArrival] behaves like [Moment.AtRest], so the comparison leaves the moment out. */
    private val COMPARED = listOf(Moment.Anytime, Moment.DuringTransaction, Moment.AtRest)

    fun compare(conditions: Conditions, spec: String): ConstraintComparisonResult {
        val runs = COMPARED.map { moment ->
            SettingRun(moment, RefinementMap.build(conditions, spec, Tableau(conditions, moment = moment), useFacts = false))
        }
        val written = conditions.constraints.mapIndexed { index, constraint -> "${index + 1}: ${constraint.written}" }
        return ConstraintComparisonResult(spec, written, runs, changes(runs))
    }

    private fun changes(runs: List<SettingRun>): List<PairChange> {
        val bases = runs.flatMap { run -> run.map.bases.map { it.base } }.distinct()
        val out = mutableListOf<PairChange>()
        for (base in bases) {
            val perSetting = runs.associate { run -> run.moment to run.map.bases.firstOrNull { baseMap -> baseMap.base == base } }
            val names = perSetting.values.filterNotNull().flatMap { baseMap -> baseMap.refinements + baseMap.empty.map { empty -> empty.name } }.distinct()
            out += changedPairs(base, names, runs, perSetting)
        }
        return out
    }

    /** The pairs of [names] whose classification is not the same under every run. */
    private fun changedPairs(base: String, names: List<String>, runs: List<SettingRun>, perSetting: Map<Moment, BaseMap?>): List<PairChange> {
        val out = mutableListOf<PairChange>()
        for (firstIndex in names.indices) for (secondIndex in firstIndex + 1 until names.size) {
            val first = names[firstIndex]
            val second = names[secondIndex]
            val labels = runs.associate { it.moment to labelOf(perSetting.getValue(it.moment), first, second) }
            if (labels.values.toSet().size < 2) continue
            out += describe(base, first, second, labels, runs.associate { it.moment to perSetting.getValue(it.moment) })
        }
        return out
    }

    private fun pairOf(base: BaseMap?, first: String, second: String): PairResult? =
        base?.pairs?.firstOrNull { it.refinementA == first && it.refinementB == second }

    private fun labelOf(base: BaseMap?, first: String, second: String): String {
        if (base == null) return "not mapped"
        if (base.empty.any { it.name == first || it.name == second }) return EMPTY
        return pairOf(base, first, second)?.relationship?.label ?: "not mapped"
    }

    /** The evidence that [describe] collects over the steps from one setting to the next. */
    private class ChangeEvidence {
        val lines = mutableListOf<String>()
        val numbers = sortedSetOf<Int>()
        var gained = false
        var lost = false
    }

    private fun describe(base: String, first: String, second: String, labels: Map<Moment, String>, bases: Map<Moment, BaseMap?>): PairChange {
        val uses = COMPARED
        val found = ChangeEvidence()
        // Compare each setting with the one before it, and say what changed at each step.
        for (step in 1 until uses.size) {
            val before = uses[step - 1]
            val now = uses[step]
            if (labels[before] == labels[now]) continue
            if (labels[now] == EMPTY && labels[before] != EMPTY) {
                val empties = bases[now]?.empty?.filter { it.name == first || it.name == second }.orEmpty()
                addEmpties(now, empties, found)
                continue
            }
            val old = pairOf(bases[before], first, second)
            val new = pairOf(bases[now], first, second) ?: continue
            addAnswerChanges(now, first, second, old, new, found)
        }
        val effect = when {
            found.gained && found.lost -> ChangeEffect.GAINED_AND_LOST
            found.gained -> ChangeEffect.GAINED
            found.lost -> ChangeEffect.LOST
            else -> ChangeEffect.OTHER
        }
        val momentLabels = labels.map { (moment, label) -> MomentLabel(moment, label) }
        return PairChange(base, first, second, momentLabels, found.numbers.toList(), found.lines, effect)
    }

    /** Adds to [found] that each of [empties] became empty at [now]. */
    private fun addEmpties(now: Moment, empties: List<EmptyRefinement>, found: ChangeEvidence) {
        for (empty in empties) {
            found.lines += "${now.use.word}: ${empty.name} is empty, because ${terse(empty.explanation)}"
            found.numbers += empty.constraints
            found.gained = true
        }
    }

    /** One of the four answers of a pair, in words as [what], before the change as [oldAnswer] when there was one, and after it as [newAnswer]. */
    private data class AnswerBeforeAndAfter(val what: String, val oldAnswer: Answer?, val newAnswer: Answer)

    /** Adds to [found] each of the four answers of the pair that changed from [old] to [new] at [now]. */
    private fun addAnswerChanges(now: Moment, first: String, second: String, old: PairResult?, new: PairResult, found: ChangeEvidence) {
        for ((what, oldAnswer, newAnswer) in listOf(
            AnswerBeforeAndAfter("$first and $second together", old?.both, new.both),
            AnswerBeforeAndAfter("$first outside $second", old?.aNotB, new.aNotB),
            AnswerBeforeAndAfter("$second outside $first", old?.bNotA, new.bNotA),
            AnswerBeforeAndAfter("outside both", old?.neither, new.neither),
        )) {
            if (oldAnswer?.fact == newAnswer.fact) continue
            val word = when (newAnswer.fact) {
                Fact.IMPOSSIBLE -> "now proven impossible"
                Fact.SHOWN -> "now shown possible"
                Fact.NOT_SETTLED -> "now not settled"
            }
            found.lines += "${now.use.word}: $what, $word: ${terse(newAnswer.evidence)}"
            found.numbers += newAnswer.constraints
            if (newAnswer.fact == Fact.IMPOSSIBLE) found.gained = true
            if (newAnswer.fact == Fact.NOT_SETTLED) found.lost = true
        }
    }

    /**
     * Shortens a sentence of evidence by dropping the expansions that the tableau prints after a name: a derived value is
     * printed by its name (`this.balance`), not as `this.balance (= ...)`, and a refinement is printed by its name, not with
     * `(which means: ...)`.
     */
    internal fun terse(text: String): String {
        var out = text
        for (marker in listOf(" (= ", " (which means: ")) out = withoutExpansions(out, marker)
        return out.replace(Regex("\\s+"), " ").trim()
    }

    /** [text] with every expansion that starts with [marker] dropped, up to and including the parenthesis that closes the expansion. */
    private fun withoutExpansions(text: String, marker: String): String {
        var out = text
        while (true) {
            val start = out.indexOf(marker)
            if (start < 0) break
            val end = closingParenthesisAt(out, start)
            out = out.substring(0, start) + if (end < out.length) out.substring(end + 1) else ""
        }
        return out
    }

    /** The index of the parenthesis that closes the first one at or after [start] in [text], or the length of [text] when none closes. */
    private fun closingParenthesisAt(text: String, start: Int): Int {
        var depth = 0
        var end = start
        while (end < text.length) {
            when (text[end]) {
                '(' -> depth++
                ')' -> { depth--; if (depth == 0) break }
            }
            end++
        }
        return end
    }
}
