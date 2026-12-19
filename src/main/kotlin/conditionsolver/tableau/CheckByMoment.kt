package conditionsolver.tableau

import conditionsolver.conditions.Condition
import conditionsolver.conditions.Conditions
import velle.Model

/**
 * A moment at which a condition is asked about, and the prohibitions that hold at that moment.
 *
 * Velle keeps a prohibition over a kept shape true at the end of every transaction, and between two commits of one transaction
 * only the prohibitions that no rule can move stay true. A refusal over a transient act is checked once, when the act arrives.
 * A question about a condition is therefore only meaningful together with the moment at which the condition is used.
 */
enum class Moment(val use: ProhibitionUse, val description: String) {
    /** The definition of a refinement, asked about as a statement of its own: can any record meet the definition at all? */
    DEFINITION(ProhibitionUse.OFF, "the definition of a refinement"),

    /** A rule that fires on a commit, in the middle of a transaction, where other rules may have moved what a prohibition reads. */
    COMMIT(ProhibitionUse.BETWEEN_COMMITS, "a commit inside a transaction"),

    /** A rule that fires on a commit, when the input sets the rule off directly (the same test as [Refusals] applies). */
    ARRIVAL(ProhibitionUse.ALL, "the arrival of an act, or of a part that comes with the act"),

    /** A rule behind `after commit`, which runs in a transaction of its own, starting from a settled state. */
    AFTER_COMMIT(ProhibitionUse.ALL, "after a commit, in a transaction of its own"),

    /** A rule on a schedule, which runs at a tick, and a tick starts from a settled state. */
    TICK(ProhibitionUse.ALL, "a schedule tick, which starts from a settled state"),
}

/** The answer to one question about one condition, together with the moment and the setting that the question used. */
data class MomentVerdict(val moment: Moment, val use: ProhibitionUse, val verdict: Verdict)

/**
 * The checked answer for one refinement or one rule.
 * [reported] is the answer at the moment of use (at the weakest moment, for a rule with more than one), or null when the condition has no single base shape.
 * [neverAtTick] is set when the rule has a schedule and the condition can never hold at the tick; the question there is asked about a settled state.
 * [tickProhibitions] lists the prohibitions that make the condition impossible at the tick, as written in the spec.
 */
data class CheckedItem(
    val name: String,
    val isRule: Boolean,
    val bases: Set<String>,
    val reported: MomentVerdict?,
    val neverAtTick: MomentVerdict? = null,
    val tickProhibitions: List<String> = emptyList(),
    val scheduleOnly: Boolean = false,
)

/**
 * Whether the state that a rule fired on a commit reads is a settled state, because the input sets the rule off directly.
 * The rule is about an act or a part that arrives with the act, and no other rule can bring a record into the rule's condition later:
 * a refinement of a transient act is decided once, when the act arrives, and a refinement of a kept act counts only when no rule can move
 * what the refinement reads. Every other rule that fires on a commit reads a state between commits.
 */
internal fun commitReadsBooks(model: Model, movement: ProhibitionMovement, bases: Set<String>, trigger: Condition): Boolean {
    // A transient act, and a part that arrives with one, is never in the state, so a refinement of it is decided once, when the act arrives.
    if (bases.all { it in model.transients }) return true
    val arrivals = model.exposed + model.exposed.flatMap { model.closureShapes(it) }
    if (bases.any { it !in arrivals }) return false
    val moves = movement.moves(trigger) ?: return false
    return moves.none { it.shape != "?" }
}

/**
 * Asks, for each refinement and each rule of a spec, whether the condition can hold at the moment where the condition is used.
 *
 * - A refinement is asked about by its definition ([Moment.DEFINITION]): no prohibition is assumed.
 * - A rule that fires on a commit is asked about at [Moment.COMMIT] (the prohibitions that no rule can move), or at [Moment.ARRIVAL]
 *   when the input sets the rule off directly (every prohibition, as [Refusals] does).
 * - A rule behind `after commit` is asked about at [Moment.AFTER_COMMIT], and a rule on a schedule at [Moment.TICK]: every prohibition.
 * - A rule that has both a commit and a schedule is reported at the weaker of its moments, because the rule can fire if the condition can hold at either.
 *   When the schedule alone can never fire, [CheckedItem.neverAtTick] says so.
 *
 * With [override] set, every question uses that setting, and the checked items carry no tick finding.
 */
class CheckByMoment(private val conditions: Conditions, private val override: ProhibitionUse? = null) {
    private val model = conditions.model
    private val movement = ProhibitionMovement(model, RuleWrites(model))
    private val tableaux = HashMap<ProhibitionUse, Tableau>()

    private fun tableau(use: ProhibitionUse) = tableaux.getOrPut(use) { Tableau(conditions, prohibitionUse = use) }

    private fun ask(moment: Moment, shape: String, condition: Condition): MomentVerdict {
        val use = override ?: moment.use
        return MomentVerdict(moment, use, tableau(use).canHold(shape, conditions.expanded(condition)))
    }

    fun refinements(): List<CheckedItem> = conditions.refinements.map { r ->
        val shape = r.bases.firstOrNull()
        CheckedItem(r.name, false, r.bases, shape?.let { ask(Moment.DEFINITION, it, r.condition) })
    }

    fun rules(): List<CheckedItem> = conditions.rules.map { r ->
        val shape = r.bases.firstOrNull() ?: return@map CheckedItem(r.name, true, r.bases, null)
        val decl = r.decl
        val onCommit = "commit" in decl.triggers || decl.triggers.isEmpty()
        val scheduled = decl.triggers.any { it != "commit" }
        if (decl.preposition == "after") {
            return@map CheckedItem(r.name, true, r.bases, ask(Moment.AFTER_COMMIT, shape, r.condition))
        }
        val commitMoment = if (commitReadsBooks(model, movement, r.bases, conditions.expanded(r.condition))) Moment.ARRIVAL else Moment.COMMIT
        val commit = if (onCommit) ask(commitMoment, shape, r.condition) else null
        val tick = if (scheduled) ask(Moment.TICK, shape, r.condition) else null
        // The weaker moment decides: a rule that can fire at either moment can fire.
        val reported = listOfNotNull(commit, tick).minByOrNull { it.use.ordinal }!!
        val tickContradiction = tick?.takeIf { override == null && it.verdict is Verdict.Contradictory }
        val written = (tickContradiction?.verdict as? Verdict.Contradictory)?.prohibitions.orEmpty()
            .mapNotNull { n -> conditions.prohibitions.getOrNull(n - 1)?.let { "prohibition $n: ${it.written}" } }
        CheckedItem(r.name, true, r.bases, reported, tickContradiction, written, scheduleOnly = commit == null)
    }
}
