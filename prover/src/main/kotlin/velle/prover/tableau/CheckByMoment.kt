package velle.prover.tableau

import velle.prover.conditions.Condition
import velle.prover.conditions.Conditions
import velle.Model

/**
 * A place where a condition is used, which decides the [Moment] at which the condition is looked at.
 *
 * Velle keeps a constraint on stored records true at the end of every transaction, and between two commits of one transaction
 * only the constraints that no rule can move stay true. A constraint on a transient act is checked once, when the act arrives.
 * A question about a condition is therefore only meaningful together with the place where the condition is used.
 */
enum class UseSite(val moment: Moment, val description: String) {
    /** The definition of a refinement, asked about as a statement of its own: can any record meet the definition at all? */
    Definition(Moment.Anytime, "the definition of a refinement"),

    /** A rule that fires on a commit, in the middle of a transaction, where other rules may have moved what a constraint reads. */
    Commit(Moment.DuringTransaction, "a commit inside a transaction"),

    /** A rule that fires on a commit, when the input sets the rule off directly (the same test as [Refusals] applies). */
    Arrival(Moment.AtArrival, "the arrival of an act, or of a part that comes with the act"),

    /** A rule behind `after commit`, which runs in a transaction of its own, starting from a settled state. */
    AfterCommit(Moment.AtRest, "after a commit, in a transaction of its own"),

    /** A rule on a schedule, which runs at a tick, and a tick starts from a settled state. */
    Tick(Moment.AtRest, "a schedule tick, which starts from a settled state"),
}

/** The answer to one question about one condition, together with the place of use and the moment that the question used. */
data class MomentVerdict(val site: UseSite, val moment: Moment, val verdict: Verdict)

/**
 * The checked answer for one refinement or one rule.
 * [reported] is the answer at the moment of use (at the weakest moment, for a rule with more than one), or null when the condition has no single base shape.
 * [neverAtTick] is set when the rule has a schedule and the condition can never hold at the tick; the question there is asked about a settled state.
 * [tickConstraints] lists the constraints that make the condition impossible at the tick, as written in the spec.
 */
data class CheckedItem(
    val name: String,
    val isRule: Boolean,
    val bases: Set<String>,
    val reported: MomentVerdict?,
    val neverAtTick: MomentVerdict? = null,
    val tickConstraints: List<String> = emptyList(),
    val scheduleOnly: Boolean = false,
)

/**
 * Whether the state that a rule fired on a commit reads is a settled state, because the input sets the rule off directly.
 * The rule is about an act or a part that arrives with the act, and no other rule can bring a record into the rule's condition later:
 * a refinement of a transient act is decided once, when the act arrives, and a refinement of a kept act counts only when no rule can move
 * what the refinement reads. Every other rule that fires on a commit reads a state between commits.
 */
internal fun commitReadsBooks(model: Model, movement: ConstraintMovement, bases: Set<String>, trigger: Condition): Boolean {
    // A transient act, and a part that arrives with one, is never in the state, so a refinement of it is decided once, when the act arrives.
    if (bases.all { it in model.transients }) return true
    val arrivals = model.exposed + model.exposed.flatMap { model.closureShapes(it) }
    if (bases.any { it !in arrivals }) return false
    val moves = movement.moves(trigger) ?: return false
    return moves.all { it.kind == ConstraintMovement.Move.Kind.UNRESOLVED }
}

/**
 * The places of use that belong to one rule: the place for the commit trigger, and the place for the schedule trigger. A rule behind `after commit` has only a commit place
 * ([UseSite.AfterCommit]). A rule that has no commit trigger has a null [commit], and a rule that has no schedule has a null [tick].
 */
internal class RuleSites(val commit: UseSite?, val tick: UseSite?) {
    /** The weaker of the moments, because a rule that can fire at either moment can fire. */
    val weakest: UseSite get() = listOfNotNull(commit, tick).minByOrNull { it.moment.use.ordinal }!!
}

/** The places of use of [rule], chosen from the triggers of the rule. [CheckByMoment] and [BodyQuestions] both use this one choice. */
internal fun sitesOfRule(model: Model, movement: ConstraintMovement, conditions: Conditions, rule: velle.prover.conditions.ResolvedRule): RuleSites {
    val decl = rule.decl
    if (decl.preposition == "after") return RuleSites(UseSite.AfterCommit, null)
    val onCommit = "commit" in decl.triggers || decl.triggers.isEmpty()
    val scheduled = decl.triggers.any { it != "commit" }
    val commitSite = if (commitReadsBooks(model, movement, rule.bases, conditions.expanded(rule.condition))) UseSite.Arrival else UseSite.Commit
    return RuleSites(if (onCommit) commitSite else null, if (scheduled) UseSite.Tick else null)
}

/** The moment at which [rule] fires: the moment of the weakest place of use of the rule. */
internal fun momentOfRule(model: Model, movement: ConstraintMovement, conditions: Conditions, rule: velle.prover.conditions.ResolvedRule): Moment =
    sitesOfRule(model, movement, conditions, rule).weakest.moment

/**
 * Asks, for each refinement and each rule of a spec, whether the condition can hold at the moment that belongs to the place where the condition is used.
 *
 * - A refinement is asked about by its definition ([UseSite.Definition]): no constraint is assumed.
 * - A rule that fires on a commit is asked about at [UseSite.Commit] (the constraints that no rule can move), or at [UseSite.Arrival]
 *   when the input sets the rule off directly (every constraint, as [Refusals] does).
 * - A rule behind `after commit` is asked about at [UseSite.AfterCommit], and a rule on a schedule at [UseSite.Tick]: every constraint.
 * - A rule that has both a commit and a schedule is reported at the weaker of its moments, because the rule can fire if the condition can hold at either.
 *   When the schedule alone can never fire, [CheckedItem.neverAtTick] says so.
 *
 * With [override] set, every question uses that moment, and the checked items carry no tick finding.
 */
class CheckByMoment(private val conditions: Conditions, private val override: Moment? = null) {
    private val model = conditions.model
    private val movement = ConstraintMovement(model, RuleWrites(model))
    /** The tableau made for each use of the constraints so far, kept under the use. */
    private class TableauOfUse {
        private val tableauByUse = HashMap<ConstraintUse, Tableau>()

        /** The tableau kept for [use], or the one [making] gives, which is then kept for the use. */
        fun tableauFor(use: ConstraintUse, making: () -> Tableau): Tableau = tableauByUse.getOrPut(use, making)
    }

    private val tableaux = TableauOfUse()

    // Two moments that use the same constraints share one tableau.
    private fun tableau(moment: Moment) = tableaux.tableauFor(moment.use) { Tableau(conditions, moment = moment) }

    private fun ask(site: UseSite, shape: String, condition: Condition): MomentVerdict {
        val moment = override ?: site.moment
        return MomentVerdict(site, moment, tableau(moment).canHold(shape, conditions.expanded(condition)))
    }

    fun refinements(): List<CheckedItem> = conditions.refinements.map { refinement ->
        val shape = refinement.bases.firstOrNull()
        CheckedItem(refinement.name, false, refinement.bases, shape?.let { ask(UseSite.Definition, it, refinement.condition) })
    }

    fun rules(): List<CheckedItem> = conditions.rules.map { rule ->
        val shape = rule.bases.firstOrNull() ?: return@map CheckedItem(rule.name, true, rule.bases, null)
        val sites = sitesOfRule(model, movement, conditions, rule)
        val commit = sites.commit?.let { ask(it, shape, rule.condition) }
        val tick = sites.tick?.let { ask(it, shape, rule.condition) }
        if (rule.decl.preposition == "after") return@map CheckedItem(rule.name, true, rule.bases, commit)
        // The weaker moment decides: a rule that can fire at either moment can fire.
        val reported = listOfNotNull(commit, tick).minByOrNull { it.moment.use.ordinal }!!
        val tickContradiction = tick?.takeIf { override == null && it.verdict is Verdict.Contradictory }
        val written = (tickContradiction?.verdict as? Verdict.Contradictory)?.constraints.orEmpty()
            .mapNotNull { constraintNumber -> conditions.constraints.getOrNull(constraintNumber - 1)?.let { "constraint $constraintNumber: ${it.written}" } }
        CheckedItem(rule.name, true, rule.bases, reported, tickContradiction, written, scheduleOnly = commit == null)
    }
}
