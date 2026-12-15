package velle.conditionsolver.tableau

import velle.conditionsolver.conditions.Always
import velle.conditionsolver.conditions.And
import velle.conditionsolver.conditions.Arithmetic
import velle.conditionsolver.conditions.AtLeast
import velle.conditionsolver.conditions.AtMost
import velle.conditionsolver.conditions.Call
import velle.conditionsolver.conditions.Compare
import velle.conditionsolver.conditions.Condition
import velle.conditionsolver.conditions.ConditionPrinter
import velle.conditionsolver.conditions.Conditions
import velle.conditionsolver.conditions.Conditional
import velle.conditionsolver.conditions.Count
import velle.conditionsolver.conditions.Latest
import velle.conditionsolver.conditions.Defined
import velle.conditionsolver.conditions.DerivedHolds
import velle.conditionsolver.conditions.DerivedValue
import velle.conditionsolver.conditions.Field
import velle.conditionsolver.conditions.InRefinement
import velle.conditionsolver.conditions.Literal
import velle.conditionsolver.conditions.Never
import velle.conditionsolver.conditions.Not
import velle.conditionsolver.conditions.Now
import velle.conditionsolver.conditions.Or
import velle.conditionsolver.conditions.Present
import velle.conditionsolver.conditions.ResolvedProhibition
import velle.conditionsolver.conditions.RecordValue
import velle.conditionsolver.conditions.Subject
import velle.conditionsolver.conditions.Sum
import velle.conditionsolver.conditions.Today
import velle.conditionsolver.conditions.UnresolvedCondition
import velle.conditionsolver.conditions.UnresolvedValue
import velle.conditionsolver.conditions.Value
import velle.conditionsolver.conditions.negate
import velle.conditionsolver.conditions.unresolvedReasons

/**
 * Which prohibitions (`never` and `requires`, including role gates and keys) the tableau treats as background facts.
 *
 * Velle decides the conditions about a shape at the moment when every prohibition about the shape holds: a prohibition over
 * a transient act is a refusal that is checked once, when the act arrives, and a prohibition over a kept shape is a constraint that
 * holds at the end of every transaction. The map describes those moments, so the map uses every prohibition. The only weaker
 * moment is between two commits inside one transaction, where a rule may have changed what a prohibition reads and the prohibition
 * may be broken for a while. The tableau offers three settings.
 */
enum class ProhibitionUse(val word: String) {
    /** No prohibition is used. The tableau behaves as it did before prohibitions were added. */
    OFF("off"),

    /**
     * Only the prohibitions that no rule can move are used, which are the facts between two commits of a transaction. A prohibition
     * is left out when a rule assigns, creates, or deletes something that the prohibition reads. See [ProhibitionMovement].
     */
    BETWEEN_COMMITS("between"),

    /** Every prohibition whose condition the tableau can read is used: the facts in settled states and at the arrival of an act. */
    ALL("all");

    companion object {
        /** The setting that a command-line word names, or null when the word names none. */
        fun of(word: String): ProhibitionUse? = entries.firstOrNull { it.word == word }
    }
}

/**
 * A prohibition that the tableau can add to a node. [negated] is the negation of the expanded forbidden configuration,
 * written about `this`, and [base] is the shape of the records that the prohibition is about.
 */
internal class UsableProhibition(val index: Int, val label: String, val base: String, val negated: Condition, val noun: String = "prohibition") {
    /** The negation with every conditional value split into cases, which is the form that the branches of the tableau hold. [negated] is the form that the evaluator reads. */
    val lowered: Condition = Lowering.lower(negated)
}

/** A prohibition that the tableau does not use under the chosen setting, with the reason. */
data class SkippedProhibition(val index: Int, val written: String, val reason: String)

/**
 * The prohibitions of a spec, sorted by what the tableau can do with each one. A prohibition is left out of [usable]
 * when the prohibition has no single base shape, when the prohibition has a part that could not be resolved, or, under
 * [ProhibitionUse.BETWEEN_COMMITS], when a rule can move what the prohibition reads. The two reasons that hold
 * under every setting are listed in [unreadable]. The reason that holds only under [ProhibitionUse.BETWEEN_COMMITS] is
 * listed in [movable].
 *
 * The prohibitions whose numbers are in [excluded] are never used, under any setting. A proof that a prohibition already follows from the rules
 * has to leave that prohibition out, and so does a proof that a refusal at the door adds nothing, because a prohibition that is used as a fact
 * about every node of its own shape would make the prohibition true of the very state that the proof asks about. The prohibition then
 * appears in none of the lists, because the prohibition was left out on purpose.
 */
class ProhibitionSet(
    conditions: Conditions,
    val use: ProhibitionUse,
    val excluded: Set<Int> = emptySet(),
    /** Bounds proven from the rules (see [InductiveFacts]). Each bound is used as a fact about every record of its shape, under every setting. */
    bounds: List<ProvenBound> = emptyList(),
    /**
     * Facts proven from the rules (see [InvariantFacts]). A fact holds in the settled books, so every setting except [ProhibitionUse.OFF] uses the fact there. A fact that
     * every commit keeps ([ProvenInvariant.everyCommit]) also holds between two commits, so [ProhibitionUse.BETWEEN_COMMITS] uses that kind of fact too.
     */
    invariants: List<ProvenInvariant> = emptyList(),
    /**
     * Whether to leave out the prohibitions whose negation reads an optional link that holds a record (a `referredBy` that must not point at the record itself, for example).
     * Such a prohibition lets the search chain new records without end, and a question that the search could settle without the prohibition runs out of nodes instead.
     * A set without these prohibitions has fewer facts, so a clash that it finds is a clash with every prohibition; the set can never show that a state is possible.
     */
    val withoutChains: Boolean = false,
) {
    /** Whether the set has a prohibition that [withoutChains] would leave out. */
    var hasChains: Boolean = false
        private set

    internal val usable: List<UsableProhibition>

    /** Prohibitions that no setting can use, because the tableau cannot read them. Empty under [ProhibitionUse.OFF]. */
    val unreadable: List<SkippedProhibition>

    /** Prohibitions that [ProhibitionUse.BETWEEN_COMMITS] leaves out because a rule can move them, each with the rule and what the rule moves. Empty under any other setting. */
    val movable: List<SkippedProhibition>

    init {
        val usableList = mutableListOf<UsableProhibition>()
        val unreadableList = mutableListOf<SkippedProhibition>()
        val movableList = mutableListOf<SkippedProhibition>()
        if (use != ProhibitionUse.OFF) {
            val movement = if (use == ProhibitionUse.BETWEEN_COMMITS) ProhibitionMovement(conditions.model, RuleWrites(conditions.model)) else null
            conditions.prohibitions.forEachIndexed { index, prohibition ->
                sortProhibition(conditions, index + 1, prohibition, movement, usableList, unreadableList, movableList)
            }
        }
        bounds.forEachIndexed { index, provenBound ->
            usableList += UsableProhibition(BOUND_INDEX_BASE + index, provenBound.text, provenBound.bound.shape, provenBound.bound.holds(), "proven bound")
        }
        if (use != ProhibitionUse.OFF) {
            invariants.forEachIndexed { index, provenInvariant ->
                if ((use == ProhibitionUse.ALL || provenInvariant.everyCommit) && !(withoutChains && readsOptionalRecord(provenInvariant.invariant.forbidden))) usableList += UsableProhibition(FACT_INDEX_BASE + index, provenInvariant.text, provenInvariant.invariant.base, negate(provenInvariant.invariant.forbidden), "proven fact")
            }
        }
        usable = usableList
        unreadable = unreadableList
        movable = movableList
    }

    /**
     * Puts the prohibition numbered [number] into the list where the prohibition belongs: [usableList], [unreadableList], or [movableList].
     * A prohibition in [excluded], and a prohibition that [withoutChains] leaves out, goes into no list.
     */
    private fun sortProhibition(
        conditions: Conditions,
        number: Int,
        prohibition: ResolvedProhibition,
        movement: ProhibitionMovement?,
        usableList: MutableList<UsableProhibition>,
        unreadableList: MutableList<SkippedProhibition>,
        movableList: MutableList<SkippedProhibition>,
    ) {
        if (number in excluded) return
        val written = prohibition.written
        val expanded = conditions.expanded(prohibition.condition)
        val unresolved = expanded.unresolvedReasons()
        val base = prohibition.bases.singleOrNull()
        when {
            base == null -> unreadableList += SkippedProhibition(number, written, "the prohibition has no single base shape")
            unresolved.isNotEmpty() -> unreadableList += SkippedProhibition(number, written, "the condition has an unresolved part: ${unresolved.first()}")
            else -> {
                val moved = movement?.reasonMoved(expanded)
                if (moved != null) {
                    movableList += SkippedProhibition(number, written, moved)
                    return
                }
                val negated = negate(expanded)
                if (readsOptionalRecord(negated)) { hasChains = true; if (withoutChains) return }
                usableList += UsableProhibition(number, "$number: $written", base, negated)
            }
        }
    }

    companion object {
        /** The numbers of the proven bounds start here, so that the numbers never meet the numbers of the prohibitions of a spec. */
        const val BOUND_INDEX_BASE = 1_000_000

        /** The numbers of the proven facts start here, apart from the numbers of the prohibitions and of the bounds. */
        const val FACT_INDEX_BASE = 2_000_000
    }

    /** The prohibitions that apply to a record of the shape [shape]. */
    internal fun appliesTo(model: velle.Model, shape: String): List<UsableProhibition> =
        usable.filter { it.base == shape || model.basesOf(shape) == setOf(it.base) }
}

/** Whether a condition reads a field that may be absent and that holds a record, which is the link that can lead the search into a chain of records. */
private fun readsOptionalRecord(condition: Condition): Boolean {
    var found = false
    object : velle.conditionsolver.conditions.Rewriter() {
        override fun value(value: Value): Value {
            if (value is Field && value.type is velle.VType.Optional && value.type.instanceShape() != null) found = true
            return super.value(value)
        }
    }.condition(condition)
    return found
}

/**
 * Why a condition reads more than the fields of its own record, or null when the condition reads only those. The tableau uses
 * this to pick the parts of a collection filter that it can test on a single record.
 *
 * The condition passes when everything it reads is one of these, and the reason names the first thing that is not:
 * - a field of the subject (`this.balance`), including a field that holds a record or may be absent, as long as the
 *   condition only tests whether the field is present or compares the field as a whole record, as in `drugA == drugB`;
 * - a literal, `now`, or `today`, and arithmetic or a function call over things that pass;
 * - a derived property of the subject, or a refinement that the subject itself is tested against, provided that the
 *   definition of the property or the refinement passes by the same rules (the definition is already written about the subject).
 *
 * The condition fails when it reads a field through a record-valued field (`fill.amountDue`), tests whether such a
 * record is in a refinement (`drug is Controlled`), reads any collection or count or sum (whether the collection comes
 * from a relation or from every record of a shape), or has a part that is unresolved.
 */
internal fun readsBeyondOwnFields(condition: Condition): String? = when (condition) {
    Always, Never -> null
    is And -> condition.parts.firstNotNullOfOrNull { readsBeyondOwnFields(it) }
    is Or -> condition.parts.firstNotNullOfOrNull { readsBeyondOwnFields(it) }
    is Not -> readsBeyondOwnFields(condition.inner)
    is Compare -> readsBeyondOwnFields(condition.left) ?: readsBeyondOwnFields(condition.right)
    is Present -> readsBeyondOwnFields(condition.value)
    is InRefinement -> ownRecord(condition.record)?.let { "$it, to test whether the record is ${article(condition.name)} ${condition.name}" }
    is Defined -> ownRecord(condition.record)?.let { "$it, to test whether the record is ${article(condition.name)} ${condition.name}" } ?: readsBeyondOwnFields(condition.definition)
    is DerivedHolds -> ownField(condition.field) ?: readsBeyondOwnFields(condition.definition)
    is AtLeast -> "the condition reads a collection of ${condition.collection.elementShape} records"
    is AtMost -> "the condition reads a collection of ${condition.collection.elementShape} records"
    is UnresolvedCondition -> "the condition has an unresolved part"
}

private fun readsBeyondOwnFields(value: Value): String? = when (value) {
    is RecordValue -> ownRecord(value)
    is Field -> ownField(value)
    is Literal, Now, Today -> null
    is Arithmetic -> readsBeyondOwnFields(value.left) ?: readsBeyondOwnFields(value.right)
    is Call -> value.args.firstNotNullOfOrNull { readsBeyondOwnFields(it) }
    is DerivedValue -> ownField(value.field) ?: readsBeyondOwnFields(value.definition)
    is Count -> "the condition counts a collection of ${value.collection.elementShape} records"
    is Sum -> "the condition sums a collection of ${value.collection.elementShape} records"
    is UnresolvedValue -> "the condition has an unresolved part"
    is Latest -> "the condition selects a ${value.collection.elementShape} record with ${if (value.greatest) "latest" else "first"}"
    is Conditional -> readsBeyondOwnFields(value.condition) ?: readsBeyondOwnFields(value.then) ?: readsBeyondOwnFields(value.otherwise)
}

/** Null when the field is read directly from the subject, otherwise the reason that the field belongs to another record. */
private fun ownField(field: Field): String? =
    if ((field.of as? RecordValue)?.record is Subject) null else "the condition reads ${say(field)}, a field of another record"

/** Null when the value is the subject itself, otherwise the reason that the value is another record. */
private fun ownRecord(value: Value): String? =
    if ((value as? RecordValue)?.record is Subject) null else "the condition reads ${say(value)}, which is another record"

private fun say(value: Value) = ConditionPrinter.value(value)

private fun article(word: String) = if (word.first().lowercaseChar() in "aeiou") "an" else "a"
