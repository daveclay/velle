package conditionsolver.tableau

import conditionsolver.conditions.Always
import conditionsolver.conditions.And
import conditionsolver.conditions.Arithmetic
import conditionsolver.conditions.AtLeast
import conditionsolver.conditions.AtMost
import conditionsolver.conditions.Call
import conditionsolver.conditions.Compare
import conditionsolver.conditions.Condition
import conditionsolver.conditions.ConditionPrinter
import conditionsolver.conditions.Conditions
import conditionsolver.conditions.Conditional
import conditionsolver.conditions.Count
import conditionsolver.conditions.Latest
import conditionsolver.conditions.Defined
import conditionsolver.conditions.DerivedHolds
import conditionsolver.conditions.DerivedValue
import conditionsolver.conditions.Field
import conditionsolver.conditions.InRefinement
import conditionsolver.conditions.Literal
import conditionsolver.conditions.Never
import conditionsolver.conditions.Not
import conditionsolver.conditions.Now
import conditionsolver.conditions.Or
import conditionsolver.conditions.Present
import conditionsolver.conditions.RecordValue
import conditionsolver.conditions.Subject
import conditionsolver.conditions.Sum
import conditionsolver.conditions.Today
import conditionsolver.conditions.UnresolvedCondition
import conditionsolver.conditions.UnresolvedValue
import conditionsolver.conditions.Value
import conditionsolver.conditions.negate
import conditionsolver.conditions.unresolvedReasons

/**
 * The moment at which a record is looked at. The caller names the moment, and the tableau works out which prohibitions and proven facts hold
 * at that moment.
 *
 * Velle decides the conditions about a shape at the moment when every prohibition about the shape holds: a prohibition over
 * a transient act is a refusal that is checked once, when the act arrives, and a prohibition over a kept shape is a constraint that
 * holds at the end of every transaction. The only weaker moment is between two commits inside one transaction, where a rule may have
 * changed what a prohibition reads and the prohibition may be broken for a while.
 */
enum class Moment(internal val use: ProhibitionUse) {
    /** The condition on its own, at no particular time. Nothing is assumed. */
    Anytime(ProhibitionUse.OFF),

    /**
     * Between two commits inside a transaction. Only what no rule can change is assumed: a prohibition is left out when a rule assigns,
     * creates, or deletes something that the prohibition reads. See [ProhibitionMovement].
     */
    DuringTransaction(ProhibitionUse.BETWEEN_COMMITS),

    /** A settled state: the end of a transaction, or the start of a scheduled tick. Every prohibition holds. */
    AtRest(ProhibitionUse.ALL),

    /**
     * An act at the door: the books are at rest, and the refusals of the act itself hold.
     *
     * The tableau treats this moment exactly like [AtRest] today, because the refusals of the act are prohibitions over the act, and
     * the tableau already uses every prohibition at rest. The two moments stay separate in the interface, so that a caller says which
     * moment the caller means, and so that the tableau can tell the two apart later without a change to any caller.
     */
    AtArrival(ProhibitionUse.ALL);

    companion object {
        /** The moment that a command-line word names (`anytime`, `during`, `rest`, or `arrival`), or null when the word names none. */
        fun ofWord(word: String): Moment? = when (word) {
            "anytime" -> Anytime
            "during" -> DuringTransaction
            "rest" -> AtRest
            "arrival" -> AtArrival
            else -> null
        }

        /** The moment that the older command-line word of [ProhibitionUse] names (`off`, `between`, or `all`), or null when the word names none. */
        fun ofOldWord(word: String): Moment? = ProhibitionUse.of(word)?.let { u -> entries.first { it.use == u } }
    }
}

/**
 * Which prohibitions (`never` and `requires`, including role gates and keys) the tableau treats as background facts. The setting is the
 * mechanism behind a [Moment], and the setting is not part of the public interface. The tableau offers three settings.
 */
internal enum class ProhibitionUse(val word: String) {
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
 * [Moment.DuringTransaction], when a rule can move what the prohibition reads. The two reasons that hold
 * under every setting are listed in [unreadable]. The reason that holds only under [Moment.DuringTransaction] is
 * listed in [movable].
 *
 * The prohibitions whose numbers are in [excluded] are never used, under any setting. A proof that a prohibition already follows from the rules
 * has to leave that prohibition out, and so does a proof that a refusal at the door adds nothing, because a prohibition that is used as a fact
 * about every node of its own shape would make the prohibition true of the very state that the proof asks about. The prohibition then
 * appears in none of the lists, because the prohibition was left out on purpose.
 */
internal class ProhibitionSet(
    conditions: Conditions,
    val use: ProhibitionUse,
    val excluded: Set<Int> = emptySet(),
    /** Bounds proven from the rules (see [InductiveFacts]). Each bound is used as a fact about every record of its shape, under every setting. */
    bounds: List<ProvenBound> = emptyList(),
    /**
     * Facts proven from the rules (see [InvariantFacts]). A fact holds in the settled books, so every setting except [Moment.Anytime] uses the fact there. A fact that
     * every commit keeps ([ProvenInvariant.everyCommit]) also holds between two commits, so [Moment.DuringTransaction] uses that kind of fact too.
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

    /** Prohibitions that no setting can use, because the tableau cannot read them. Empty under [Moment.Anytime]. */
    val unreadable: List<SkippedProhibition>

    /** Prohibitions that [Moment.DuringTransaction] leaves out because a rule can move them, each with the rule and what the rule moves. Empty under any other setting. */
    val movable: List<SkippedProhibition>

    init {
        val usableList = mutableListOf<UsableProhibition>()
        val unreadableList = mutableListOf<SkippedProhibition>()
        val movableList = mutableListOf<SkippedProhibition>()
        if (use != ProhibitionUse.OFF) {
            val movement = if (use == ProhibitionUse.BETWEEN_COMMITS) ProhibitionMovement(conditions.model, RuleWrites(conditions.model)) else null
            conditions.prohibitions.forEachIndexed { i, p ->
                val number = i + 1
                if (number in excluded) return@forEachIndexed
                val written = p.written
                val expanded = conditions.expanded(p.condition)
                val unresolved = expanded.unresolvedReasons()
                val base = p.bases.singleOrNull()
                when {
                    base == null -> unreadableList += SkippedProhibition(number, written, "the prohibition has no single base shape")
                    unresolved.isNotEmpty() -> unreadableList += SkippedProhibition(number, written, "the condition has an unresolved part: ${unresolved.first()}")
                    else -> {
                        val moved = movement?.reasonMoved(expanded)
                        if (moved != null) movableList += SkippedProhibition(number, written, moved)
                        else {
                            val negated = negate(expanded)
                            if (readsOptionalRecord(negated)) { hasChains = true; if (withoutChains) return@forEachIndexed }
                            usableList += UsableProhibition(number, "$number: $written", base, negated)
                        }
                    }
                }
            }
        }
        bounds.forEachIndexed { i, b -> usableList += UsableProhibition(BOUND_INDEX_BASE + i, b.text, b.bound.shape, b.bound.holds(), "proven bound") }
        if (use != ProhibitionUse.OFF) {
            invariants.forEachIndexed { i, f ->
                if ((use == ProhibitionUse.ALL || f.everyCommit) && !(withoutChains && readsOptionalRecord(f.invariant.forbidden))) usableList += UsableProhibition(FACT_INDEX_BASE + i, f.text, f.invariant.base, negate(f.invariant.forbidden), "proven fact")
            }
        }
        usable = usableList
        unreadable = unreadableList
        movable = movableList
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
private fun readsOptionalRecord(c: Condition): Boolean {
    var found = false
    object : conditionsolver.conditions.Rewriter() {
        override fun value(v: Value): Value {
            if (v is Field && v.type is velle.VType.Optional && v.type.instanceShape() != null) found = true
            return super.value(v)
        }
    }.condition(c)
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
internal fun readsBeyondOwnFields(c: Condition): String? = when (c) {
    Always, Never -> null
    is And -> c.parts.firstNotNullOfOrNull { readsBeyondOwnFields(it) }
    is Or -> c.parts.firstNotNullOfOrNull { readsBeyondOwnFields(it) }
    is Not -> readsBeyondOwnFields(c.inner)
    is Compare -> readsBeyondOwnFields(c.left) ?: readsBeyondOwnFields(c.right)
    is Present -> readsBeyondOwnFields(c.value)
    is InRefinement -> ownRecord(c.record)?.let { "$it, to test whether the record is ${article(c.name)} ${c.name}" }
    is Defined -> ownRecord(c.record)?.let { "$it, to test whether the record is ${article(c.name)} ${c.name}" } ?: readsBeyondOwnFields(c.definition)
    is DerivedHolds -> ownField(c.field) ?: readsBeyondOwnFields(c.definition)
    is AtLeast -> "the condition reads a collection of ${c.collection.elementShape} records"
    is AtMost -> "the condition reads a collection of ${c.collection.elementShape} records"
    is UnresolvedCondition -> "the condition has an unresolved part"
}

private fun readsBeyondOwnFields(v: Value): String? = when (v) {
    is RecordValue -> ownRecord(v)
    is Field -> ownField(v)
    is Literal, Now, Today -> null
    is Arithmetic -> readsBeyondOwnFields(v.left) ?: readsBeyondOwnFields(v.right)
    is Call -> v.args.firstNotNullOfOrNull { readsBeyondOwnFields(it) }
    is DerivedValue -> ownField(v.field) ?: readsBeyondOwnFields(v.definition)
    is Count -> "the condition counts a collection of ${v.collection.elementShape} records"
    is Sum -> "the condition sums a collection of ${v.collection.elementShape} records"
    is UnresolvedValue -> "the condition has an unresolved part"
    is Latest -> "the condition selects a ${v.collection.elementShape} record with ${if (v.greatest) "latest" else "first"}"
    is Conditional -> readsBeyondOwnFields(v.condition) ?: readsBeyondOwnFields(v.then) ?: readsBeyondOwnFields(v.otherwise)
}

/** Null when the field is read directly from the subject, otherwise the reason that the field belongs to another record. */
private fun ownField(f: Field): String? =
    if ((f.of as? RecordValue)?.record is Subject) null else "the condition reads ${say(f)}, a field of another record"

/** Null when the value is the subject itself, otherwise the reason that the value is another record. */
private fun ownRecord(v: Value): String? =
    if ((v as? RecordValue)?.record is Subject) null else "the condition reads ${say(v)}, which is another record"

private fun say(v: Value) = ConditionPrinter.value(v)

private fun article(word: String) = if (word.first().lowercaseChar() in "aeiou") "an" else "a"
