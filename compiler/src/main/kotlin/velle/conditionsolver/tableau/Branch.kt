package velle.conditionsolver.tableau

import velle.conditionsolver.conditions.Always
import velle.conditionsolver.conditions.And
import velle.conditionsolver.conditions.AtLeast
import velle.conditionsolver.conditions.AtMost
import velle.conditionsolver.conditions.AllOf
import velle.conditionsolver.conditions.Collection
import velle.conditionsolver.conditions.Compare
import velle.conditionsolver.conditions.CompareOp
import velle.conditionsolver.conditions.Condition
import velle.conditionsolver.conditions.ConditionPrinter
import velle.conditionsolver.conditions.Conditions
import velle.conditionsolver.conditions.Defined
import velle.conditionsolver.conditions.DerivedHolds
import velle.conditionsolver.conditions.Direction
import velle.conditionsolver.conditions.Field
import velle.conditionsolver.conditions.InRefinement
import velle.conditionsolver.conditions.Latest
import velle.conditionsolver.conditions.Literal
import velle.conditionsolver.conditions.Arithmetic
import velle.conditionsolver.conditions.DerivedValue
import velle.conditionsolver.conditions.Element
import velle.conditionsolver.conditions.Rewriter
import velle.conditionsolver.conditions.Never
import velle.conditionsolver.conditions.Not
import velle.conditionsolver.conditions.Or
import velle.conditionsolver.conditions.Placeholder
import velle.conditionsolver.conditions.Present
import velle.conditionsolver.conditions.RecordValue
import velle.conditionsolver.conditions.Related
import velle.conditionsolver.conditions.UnresolvedCondition
import velle.conditionsolver.conditions.Value
import velle.VType
import velle.conditionsolver.conditions.negate
import velle.conditionsolver.conditions.foldLiterals
import velle.conditionsolver.conditions.mayBeAbsent

/** The word that introduces a prohibition in a clash sentence. The search reads the number after the word. */
internal const val PROHIBITION_WORD = "prohibition"

/**
 * One condition in the label of a node, together with where the condition came from.
 * [rule] says which expansion rule added the condition, [causes] are the entries that made the rule fire,
 * and [part] is the number of the original part (counting from 1) when the entry was one of the parts
 * that the caller handed in. The [seq] number orders the entries and stays the same when a merge renames the placeholders.
 */
internal class Entry(val seq: Int, val cond: Condition, val rule: String, val causes: List<Entry>, val part: Int?)

/** One placeholder record of a branch. The [name] says how the tableau reached the node, such as `this.invoice`. */
internal class Node(val id: Int, val shape: String, val name: String)

/** Two requirements that cannot both hold, explained in [sentences]. */
internal class Clash(val sentences: List<String>) : RuntimeException(sentences.joinToString(" "), null, false, false)

/**
 * A rule read an optional record field, such as `this.mentor`, before the branch decided whether the field holds a
 * record. The search answers by splitting the branch into a case where the field is present and a case where the
 * field is absent. [field] is the field as the rule read it, with the node that owns the field filled in.
 */
internal class NeedsPresence(val field: Value) : RuntimeException(null, null, false, false)

/** The branch grew past the node limit. */
internal class LimitReached(why: String, val rowCap: Boolean = false) : RuntimeException(why, null, false, false)


/** Whether the field holds a single record, as `this.invoice` does, so that the tableau gives the record its own node. */
internal fun holdsOneRecord(field: Field): Boolean = !field.derived && field.type !is VType.Coll && field.type.instanceShape() != null

/** Whether the field may be absent while it still leads to a record. */
internal fun isOptionalRecord(field: Field): Boolean = holdsOneRecord(field) && field.type is VType.Optional

/** For `Present(f)` or `Not(Present(f))` on an optional record field, the field and whether the field is present. */
internal fun presenceOf(condition: Condition): Pair<Field, Boolean>? {
    val (inner, positive) = if (condition is Not) condition.inner to false else condition to true
    val field = (inner as? Present)?.value as? Field ?: return null
    return if (isOptionalRecord(field)) field to positive else null
}

internal fun isAtom(condition: Condition): Boolean = when (condition) {
    is Compare, is Present, is InRefinement, is UnresolvedCondition -> true
    is Not -> condition.inner is Compare || condition.inner is Present || condition.inner is InRefinement || condition.inner is UnresolvedCondition
    else -> false
}

/**
 * One sketch under construction: the placeholder nodes, the label of each node, the links between the
 * nodes, and the pairs of nodes that are known to be different records. Because the sketches are tiny,
 * the tableau copies a whole branch with [copy] whenever the search has to try two alternatives.
 */
internal class Branch private constructor(
    private val conditions: Conditions,
    private val nodeLimit: Int,
    private val reading: AbsentMembership,
    private val prohibitions: ProhibitionSet,
    /** The source of the limits on the elements of a summed collection, or null when the tableau does not use such limits. */
    val bounds: CollectionBounds?,
) {
    private var nextId = 0
    private var nextSeq = 0
    val nodes = LinkedHashMap<Int, Node>()
    private val labels = NodeLabels()

    /** The single-valued links: `(node, field)` leads to one node. */
    val edges = LinkedHashMap<Pair<Int, String>, Int>()

    /** The links of a collection field: `(owner, field, member)`. */
    val multi = LinkedHashSet<Triple<Int, String, Int>>()
    private val distinct = HashSet<Pair<Int, Int>>()

    /** For each optional record field of a node that the branch has decided, whether the field is present. */
    private val presenceDecisions = PresenceDecisions()

    /**
     * The selections (`latest(...)`) that the branch has decided. A selection is named by its collection and keys, with every record
     * in the collection written as a node, so two reads of the same selection over the same collection give the same key and lead to one
     * node: the selection is deterministic.
     */
    private val decidedSelections = DecidedSelections()

    /** Whether [addStrictOrders] already ran on this branch (or on the branch that this one was copied from). */
    private var strictOrdersAdded = false

    /** For an "at least" entry, the nodes that the entry's rule created, so that the rule can carry on after a case split. */
    private val nodesMade = NodesMadeByEntry()

    /** The [Entry.seq] numbers of the entries whose expansion rule has already run. */
    private val done = HashSet<Int>()
    private val creators = NodeCreators()

    /** The nodes that a merge removed, each with the node that took its place. */
    private val mergedNodes = MergedNodes()
    private val nameCounts = NameCounts()

    /**
     * The numbers of the prohibitions that a rule of this branch relied on without naming them in a clash: the prohibitions behind a
     * limit on a collection that led the tableau to merge two records. The search adds these to the prohibitions that a clash names.
     */
    val involved = HashSet<Int>()

    /** The pairs `(node, prohibition number)` for which the negated prohibition has already been added to the node. */
    private val appliedProhibitions = HashSet<Pair<Int, Int>>()

    /** How many members the closing step added to collections on this branch, and the index of the collection that received the last one. */
    var extraMembers = 0
    var lastExtraIndex = -1

    /** Whether the closing step already works on this branch, which means that an ancestor of the branch was inexact and read a count or a sum. */
    var closing = false

    constructor(
        conditions: Conditions,
        nodeLimit: Int,
        subjectShape: String,
        reading: AbsentMembership,
        prohibitions: ProhibitionSet,
        bounds: CollectionBounds?,
    ) : this(conditions, nodeLimit, reading, prohibitions, bounds) {
        newNode(subjectShape, "this", null, ordinal = false)
    }

    val root: Placeholder get() = placeholder(0)

    fun copy(): Branch {
        val copied = Branch(conditions, nodeLimit, reading, prohibitions, bounds)
        copied.nextId = nextId
        copied.nextSeq = nextSeq
        copied.nodes.putAll(nodes)
        copied.labels.copyFrom(labels)
        copied.edges.putAll(edges)
        copied.multi.addAll(multi)
        copied.distinct.addAll(distinct)
        copied.presenceDecisions.copyFrom(presenceDecisions)
        copied.nodesMade.copyFrom(nodesMade)
        copied.decidedSelections.copyFrom(decidedSelections)
        copied.strictOrdersAdded = strictOrdersAdded
        copied.done.addAll(done)
        copied.creators.copyFrom(creators)
        copied.mergedNodes.copyFrom(mergedNodes)
        copied.nameCounts.copyFrom(nameCounts)
        copied.appliedProhibitions.addAll(appliedProhibitions)
        copied.involved.addAll(involved)
        copied.extraMembers = extraMembers
        copied.lastExtraIndex = lastExtraIndex
        copied.closing = closing
        return copied
    }

    // ── Nodes and names ─────────────────────────────────────────────────────

    private fun find(id: Int): Int = mergedNodes.liveNodeOf(id)

    fun placeholder(id: Int): Placeholder {
        val live = find(id)
        return Placeholder(live, nodes.getValue(live).shape)
    }

    fun nameOf(placeholder: Placeholder): String = nodes.getValue(find(placeholder.id)).name

    private fun baseShape(name: String): String {
        val model = conditions.model
        return if (name in model.refinements) model.basesOf(name).singleOrNull() ?: name else name
    }

    private fun article(word: String) = if (word.first().lowercaseChar() in "aeiou") "an" else "a"

    /**
     * Adds a node. A node reached through a field is named by the path, such as `this.invoice`. Other nodes are
     * named by what they are and what they belong to, such as "a Payment of this"; when two nodes would share
     * a name, the later ones are called "a second Payment of this", and so on.
     */
    fun newNode(shape: String, described: String, by: Entry?, ordinal: Boolean = true): Int {
        if (nodes.size >= nodeLimit) throw LimitReached("more than $nodeLimit nodes in one branch")
        val id = nextId++
        val name = if (!ordinal) described else {
            val seen = nameCounts.countAnother(described)
            val lead = when (seen) {
                1 -> article(described)
                2 -> "a second"
                3 -> "a third"
                4 -> "a fourth"
                else -> "another"
            }
            "$lead $described"
        }
        nodes[id] = Node(id, shape, name)
        labels.addEmptyLabel(id)
        if (by != null) creators.record(id, by)
        return id
    }

    fun say(condition: Condition): String = ConditionPrinter.inline(condition, ::nameOf)
    fun say(value: Value): String = ConditionPrinter.value(value, ::nameOf)

    // ── Links between nodes ─────────────────────────────────────────────────

    /**
     * The node that [field] of [owner] leads to, creating the node the first time the field is read. For an optional
     * field, the branch must already have decided whether the field is present: otherwise this function throws
     * [NeedsPresence]. When the field is decided to be absent, the function returns null.
     */
    fun followCreate(owner: Placeholder, field: Field): Placeholder? {
        val key = find(owner.id) to field.name
        edges[key]?.let { return placeholder(it) }
        if (field.type is VType.Optional) {
            when (presenceDecisions.isPresent(key)) {
                null -> throw NeedsPresence(field)
                false -> return null // The field is absent, so there is no record to name. The path stays as a field.
                true -> {}
            }
        }
        val shape = baseShape(field.type.instanceShape()!!)
        val target = newNode(shape, "${nameOf(owner)}.${field.name}", null, ordinal = false)
        edges[key] = target
        return placeholder(target)
    }

    private fun followExisting(owner: Placeholder, field: Field): Placeholder? = edges[find(owner.id) to field.name]?.let { placeholder(it) }

    /** Puts every record that is read through a field into its canonical node. New nodes are made only when [create] is true. */
    fun canonical(condition: Condition, create: Boolean): Condition =
        Grounder(follow = if (create) ::followCreate else ::followExisting, select = if (create) ::selectCreate else ::selectExisting).condition(condition)

    fun canonicalValue(value: Value, create: Boolean): Value =
        Grounder(follow = if (create) ::followCreate else ::followExisting, select = if (create) ::selectCreate else ::selectExisting).value(value)

    // ── Selections ──────────────────────────────────────────────────────────

    /** The record that a decided selection leads to, the selection itself when the selection is absent, and a request for a decision otherwise. */
    private fun selectCreate(selection: Latest): Value {
        if (!decidedSelections.isDecided(selection)) throw NeedsPresence(selection)
        return selectExisting(selection)
    }

    private fun selectExisting(selection: Latest): Value = decidedSelections.nodeOf(selection)?.let { RecordValue(placeholder(it)) } ?: selection

    /** Whether the branch decided that the selection is absent, which means that the collection that it selects from is empty. */
    private fun isAbsentSelection(value: Value): Boolean = value is Latest && decidedSelections.isDecidedAbsent(value)

    /** Every selection that the branch decided to be present, with the node that the selection leads to. */
    fun selectedNodes(): List<Pair<Latest, Int>> = decidedSelections.presentSelections().map { (selection, node) -> selection to find(node) }

    /**
     * The test that [ahead] comes after (for a first selection, before) [behind] in the ordering key at [keyIndex] of [selection]. When
     * [strict] is false, the test is instead that the two values tie in that key.
     */
    private fun beats(selection: Latest, ahead: Value, behind: Value, keyIndex: Int, strict: Boolean): Condition {
        val info = conditions.model.membersOf(selection.collection.elementShape).getValue(selection.keys[keyIndex])
        fun read(of: Value) = Field(of, info.owner, selection.keys[keyIndex], info.type, info.derived != null)
        val op = if (strict) (if (selection.greatest) CompareOp.GT else CompareOp.LT) else CompareOp.EQ
        return conditions.expanded(Compare(op, read(ahead), read(behind)))
    }

    /** What the selection must meet when it leads to [node]: no member of the collection has a greater first key, and the ties are broken by the later keys. */
    private fun nobodyBeats(selection: Latest, node: Int): Condition? {
        if (selection.keys.isEmpty()) return null
        val shape = selection.collection.elementShape
        val candidate = RecordValue(Element(0, shape))
        val chosen = RecordValue(placeholder(node))
        val ranked = selection.keys.indices.map { keyIndex ->
            velle.conditionsolver.conditions.and(
                (0 until keyIndex).map { earlierKeyIndex -> beats(selection, candidate, chosen, earlierKeyIndex, strict = false) } +
                    beats(selection, candidate, chosen, keyIndex, strict = true),
            )
        }
        val better = velle.conditionsolver.conditions.or(ranked)
        val where = velle.conditionsolver.conditions.and(listOfNotNull(selection.collection.where, better))
        return AtMost(0, Collection(selection.collection.source, shape, where))
    }

    /**
     * Records that the selection leads to a record ([present]) or to none. A selection that leads to none needs an empty collection. A
     * selection that leads to a record gets a node that is a member of the collection, meets the filter of the collection, and is not beaten
     * by any member of the collection. The node is the one node for every read of the same selection.
     */
    private fun decideSelection(selection: Latest, present: Boolean) {
        decidedSelections.nodeOf(selection)?.let { if (!present) throw clash("The ${selection.collection.elementShape} selection must find no record, but a record was already chosen for it.") }
        if (decidedSelections.isDecidedAbsent(selection) && present) throw clash("The ${selection.collection.elementShape} selection must find a record, but the collection was already decided to be empty.")
        if (decidedSelections.isDecided(selection)) return
        if (!present) {
            decidedSelections.decideAbsent(selection)
            add(0, AtMost(0, selection.collection), "a case split: the selection of a ${selection.collection.elementShape} finds no record", emptyList())
            return
        }
        val coll = resolveSource(selection.collection, create = true)
            ?: throw clash("The ${selection.collection.elementShape} selection must find a record, but the collection belongs to a record that is absent.")
        val owner = ((coll.source as? Related)?.from as? RecordValue)?.record as? Placeholder
        val node = newNode(coll.elementShape, "${if (selection.greatest) "latest" else "first"} ${coll.elementShape}" + (owner?.let { " of ${nameOf(it)}" } ?: ""), null)
        link(coll, node)
        decidedSelections.decidePresent(selection, node)
        instantiate(coll, node)?.let { add(node, it, "the selection of a ${coll.elementShape} meets the filter of the collection", emptyList()) }
        nobodyBeats(selection, node)?.let { add(node, it, "no ${coll.elementShape} comes after the selected one", emptyList()) }
    }

    /**
     * Adds, for every selected node and every other member of the collection that meets the filter, the fact that the member is strictly behind the selected
     * node in the first key. The reasoner allows a tie, since the Reference does not say which tied record wins, but an example with a tie cannot be
     * decided by the evaluator, so the example builder asks for the strict order. A fact that clashes is left out.
     */
    fun addStrictOrders() {
        strictOrdersAdded = true
        for ((selection, node) in selectedNodes()) {
            if (selection.keys.isEmpty()) continue
            val coll = resolveSource(selection.collection, create = false) ?: continue
            for (member in members(coll)) {
                if (find(member) == find(node) || !meets(coll, member)) continue
                val behind = beats(selection, RecordValue(placeholder(node)), RecordValue(placeholder(member)), 0, strict = true)
                try { add(member, behind, "the example keeps the selection apart from the other records", emptyList()) } catch (clash: Clash) { }
            }
        }
    }

    /** Whether some selected node has another member of its collection that is not yet strictly behind it. */
    fun hasLooseOrder(): Boolean = !strictOrdersAdded && selectedNodes().any { (selection, node) ->
        selection.keys.isNotEmpty() && resolveSource(selection.collection, create = false)?.let { coll ->
            members(coll).any { member ->
                find(member) != find(node) && meets(coll, member) &&
                    !holds(member, beats(selection, RecordValue(placeholder(node)), RecordValue(placeholder(member)), 0, strict = true))
            }
        } == true
    }

    /**
     * The collection with its source read as a node, or null when the source cannot be read as a node. The
     * `from` of the collection may be a path such as `this.invoice`, which is turned into the node that the path leads to.
     */
    fun resolveSource(coll: Collection, create: Boolean): Collection? = when (val source = coll.source) {
        is AllOf -> coll
        is Related -> {
            val from = canonicalValue(source.from, create)
            if ((from as? RecordValue)?.record is Placeholder) coll.copy(source = Related(from, source.relationship)) else null
        }
        else -> null
    }

    /** Whether the label shows that node [member] meets the `where` of [coll]. */
    fun meets(coll: Collection, member: Int): Boolean = instantiate(coll, member)?.let { holds(member, it) } ?: true

    fun ground(condition: Condition, subject: Placeholder): Condition =
        Grounder(subject = subject).condition(condition)

    /** The condition that [coll] puts on [member], with [member] in place of the element. Null when the collection has no `where`. */
    fun instantiate(coll: Collection, member: Int): Condition? =
        Grounder(bound = placeholder(member), follow = ::followExisting).whereOf(coll)?.let { canonical(it, create = false) }

    fun madeFor(entry: Entry): List<Int>? = nodesMade.nodesMadeBy(entry.seq)?.map { find(it) }?.distinct()
    fun recordMade(entry: Entry, ids: List<Int>) { nodesMade.record(entry.seq, ids) }

    fun markDone(entry: Entry) { done.add(entry.seq) }
    fun isDone(entry: Entry) = entry.seq in done
    fun creatorOf(id: Int): Entry? = creators.creatorOf(find(id))

    fun markDistinct(first: Int, second: Int) { distinct.add(pair(find(first), find(second))) }
    private fun pair(first: Int, second: Int) = if (first <= second) first to second else second to first
    fun isDistinct(first: Int, second: Int) = pair(find(first), find(second)) in distinct

    /** Whether some [count] of the nodes are known to be different from each other, pair by pair. */
    fun hasDistinctSet(ids: List<Int>, count: Int): Boolean {
        fun pick(from: Int, chosen: List<Int>): Boolean {
            if (chosen.size == count) return true
            for (index in from until ids.size) {
                if (chosen.all { isDistinct(it, ids[index]) } && pick(index + 1, chosen + ids[index])) return true
            }
            return false
        }
        return count <= 0 || pick(0, emptyList())
    }

    /** The nodes that are in [coll] right now. */
    fun members(coll: Collection): List<Int> {
        val shape = coll.elementShape
        return when (val source = coll.source) {
            is AllOf -> nodes.values.filter { holdsRecordsOf(it.shape, source.shape) }.map { it.id }
            is Related -> {
                val owner = find(((source.from as RecordValue).record as Placeholder).id)
                val rel = source.relationship
                val found = when {
                    rel.direction == Direction.BACKWARD && !rel.many ->
                        edges.filter { (key, target) -> key.second == rel.field && find(target) == owner }.map { it.key.first }
                    rel.direction == Direction.BACKWARD ->
                        multi.filter { it.second == rel.field && find(it.third) == owner }.map { it.first }
                    else -> multi.filter { find(it.first) == owner && it.second == rel.field }.map { it.third }
                }
                found.map { find(it) }.distinct().filter { holdsRecordsOf(nodes.getValue(it).shape, shape) }
            }
            else -> emptyList()
        }
    }

    private fun known(name: String) = name in conditions.model.shapes || name in conditions.model.refinements

    /**
     * Whether a node of shape [nodeShape] is a record that a collection of [elementShape] holds. The shapes are equal, or the element shape
     * is a union (or a shape that several shapes take with `is`) and the node's shape is one of its operands, as a `ChargeResponse` is among
     * the records of `AttemptOutcome`.
     */
    private fun holdsRecordsOf(nodeShape: String, elementShape: String): Boolean =
        nodeShape == elementShape || (known(elementShape) && nodeShape in conditions.model.basesOf(elementShape))

    /** The shapes that a record of the union shape [shape] may have, or an empty set when the shape is not a union of several shapes. */
    private fun unionOperands(shape: String): Set<String> =
        if (known(shape)) conditions.model.basesOf(shape).takeIf { it.size > 1 } ?: emptySet() else emptySet()

    /**
     * A node of a union of shapes is a record of exactly one of the shapes. The new entry clashes when it says that the node is in one
     * shape while the label says that the node is in another, or when it says that the node is in none of the shapes while the label
     * has already ruled out all the others.
     */
    private fun unionClash(home: Int, entry: Entry): Clash? {
        val node = nodes[home] ?: return null
        val operands = unionOperands(node.shape)
        if (operands.isEmpty()) return null
        fun membershipIn(condition: Condition): ShapeMembership? {
            val (inner, positive) = if (condition is Not) condition.inner to false else condition to true
            val refinementTest = inner as? InRefinement ?: return null
            val owner = (refinementTest.record as? RecordValue)?.record as? Placeholder ?: return null
            if (find(owner.id) != home || refinementTest.name !in operands) return null
            return ShapeMembership(positive, refinementTest.name)
        }
        val (positive, name) = membershipIn(entry.cond) ?: return null
        val others = labels.labelOf(home).values.mapNotNull { other -> membershipIn(other.cond)?.let { it to other } }
        if (positive) {
            val clashing = others.firstOrNull { (membership, _) -> membership.isIn && membership.shape != name } ?: return null
            return Clash(listOf("${nodes.getValue(home).name} must be ${article(name)} $name${tail(entry)}, and must be ${article(clashing.first.shape)} ${clashing.first.shape}${tail(clashing.second)}, but a record of ${node.shape} has exactly one of the shapes."))
        }
        val ruledOut = operands.filter { it != name }.all { operand -> others.any { (membership, _) -> !membership.isIn && membership.shape == operand } }
        if (!ruledOut) return null
        return Clash(listOf("${nodes.getValue(home).name} must be none of the shapes ${operands.joinToString(", ")}${tail(entry)}, but a record of ${node.shape} has one of them."))
    }

    /** Puts the new node [member] into [coll]. */
    fun link(coll: Collection, member: Int) {
        val source = coll.source as? Related ?: return
        val owner = find(((source.from as RecordValue).record as Placeholder).id)
        val rel = source.relationship
        when {
            rel.direction == Direction.BACKWARD && !rel.many -> edges[member to rel.field] = owner
            rel.direction == Direction.BACKWARD -> multi.add(Triple(member, rel.field, owner))
            else -> multi.add(Triple(owner, rel.field, member))
        }
    }

    // ── Labels ──────────────────────────────────────────────────────────────

    /** The placeholder that [condition] is mostly about, which decides the label that holds [condition]. Null when no node is named. */
    private fun homePlaceholder(condition: Condition): Placeholder? = when (condition) {
        is Defined -> firstPlaceholder(condition.record)
        is DerivedHolds -> firstPlaceholder(condition.field)
        is Not -> if (condition.inner is Defined || condition.inner is DerivedHolds) homePlaceholder(condition.inner) else firstPlaceholder(condition)
        is AtLeast -> (condition.collection.source as? Related)?.let { firstPlaceholder(it.from) }
        is AtMost -> (condition.collection.source as? Related)?.let { firstPlaceholder(it.from) }
        is And, is Or -> null
        // A derived value is the same value as its definition, so the comparison is kept with the records that the definition reads.
        is Compare -> firstPlaceholder(Compare(condition.op, plain(condition.left), plain(condition.right)))
        else -> firstPlaceholder(condition)
    }

    private fun homeOf(condition: Condition, fallback: Int): Int = homePlaceholder(condition)?.let { find(it.id) } ?: fallback

    /**
     * Adds [cond] to the label of [at], or to the label of the node that the condition is about, and records where
     * the condition came from. Returns true when the label changed. Throws [Clash] when the new condition cannot
     * hold together with a condition that is already there.
     */
    fun add(at: Int, cond: Condition, rule: String, causes: List<Entry>, part: Int? = null): Boolean {
        selectionTest(cond)?.let { (selection, wanted) ->
            val key = Grounder(follow = ::followCreate).value(selection) as Latest
            if (!hasFreeElement(key)) {
                val node = decidedSelections.nodeOf(key)
                val known = decidedSelections.isDecided(key)
                when {
                    !known -> { decideSelection(key, wanted); return true }
                    (node != null) == wanted -> return false
                    else -> throw Clash(listOf("${say(key)} must ${if (wanted) "find a record" else "find no record"}${tail(Entry(-1, Always, rule, causes, part))}, but the selection was decided the other way."))
                }
            }
        }
        val presence = presenceOf(cond)
        var canonicalCondition = when {
            // Only the owner of the field is read here: the field itself is the question, not a record to name.
            presence != null -> presence.first.copy(of = canonicalValue(presence.first.of, create = true)).let {
                if (presence.second) Present(it) else Not(Present(it))
            }
            isAtom(cond) -> canonical(cond, create = true)
            else -> canonical(cond, create = false)
        }
        // A requirement to be in a refinement clashes for an absent record. A requirement not to be in one is met under
        // reading 1 and clashes under reading 2.
        if (canonicalCondition is InRefinement && isAbsentRecord(canonicalCondition.record)) {
            throw absentClash("must be ${article(canonicalCondition.name)} ${canonicalCondition.name}", canonicalCondition.record, causes, rule, part)
        }
        if (canonicalCondition is Not && canonicalCondition.inner is InRefinement && isAbsentRecord(canonicalCondition.inner.record)) {
            if (failsEitherWay) throw absentClash("must not be ${article(canonicalCondition.inner.name)} ${canonicalCondition.inner.name}", canonicalCondition.inner.record, causes, rule, part)
            return false
        }
        if (canonicalCondition is Not && !isAtom(canonicalCondition) && canonicalCondition.inner !is Defined && canonicalCondition.inner !is DerivedHolds) {
            canonicalCondition = negate(canonicalCondition.inner)
        }
        if (canonicalCondition == Always) return false
        // A comparison of two written values is true or false whatever the records hold.
        literalVerdict(canonicalCondition)?.let { holds ->
            if (holds) return false
            throw Clash(listOf("${say(canonicalCondition)} must hold${tail(Entry(-1, Always, rule, causes, part))}, but the two written values that the comparison reads give a false answer whatever the records hold."))
        }
        // A value is equal to itself, present or absent, and is never different from itself.
        (canonicalCondition as? Compare)?.let { comparison ->
            if (comparison.left == comparison.right) {
                if (comparison.op == CompareOp.EQ) return false
                if (comparison.op == CompareOp.NE) throw Clash(listOf("${say(canonicalCondition)} must hold${tail(Entry(-1, Always, rule, causes, part))}, but a value is never different from itself."))
            }
        }
        ((canonicalCondition as? Not)?.inner as? Compare)?.let { comparison ->
            if (comparison.left == comparison.right && comparison.op == CompareOp.EQ) throw Clash(listOf("${say(canonicalCondition)} must hold${tail(Entry(-1, Always, rule, causes, part))}, but a value is never different from itself."))
        }
        absentVerdict(canonicalCondition)?.let { holds ->
            if (holds) return false
            throw Clash(listOf("${say(canonicalCondition)} must hold${tail(Entry(-1, Always, rule, causes, part))}, but a value that it reads is absent because a selection finds no record, and a test like that cannot hold on an absent value."))
        }
        return insert(find(at), Entry(nextSeq++, canonicalCondition, rule, causes, part))
    }

    /** Whether a comparison of two literals, or the negation of one, holds. Null means that the condition is not such a comparison, or that the literals do not decide the answer. */
    private fun literalVerdict(condition: Condition): Boolean? {
        val negated = condition is Not
        val compare = (if (condition is Not) condition.inner else condition) as? Compare ?: return null
        val holds = foldLiterals(Compare(compare.op, plain(compare.left), plain(compare.right))) ?: return null
        return holds != negated
    }

    /** The words that a field of an enumerated type may hold, or null when the type is not an enumeration. */
    fun wordsOf(type: VType): List<String>? {
        val inner = if (type is VType.Optional) type.inner else type
        return (inner as? VType.Ext)?.let { conditions.model.enums[it.qualifiedName.substringAfter('.')]?.words }
    }

    /** For `x is some` or `x is none` about a selection, the selection and whether the test says that the selection finds a record. */
    private fun selectionTest(condition: Condition): Pair<Latest, Boolean>? {
        val (inner, positive) = if (condition is Not) condition.inner to false else condition to true
        val selection = (inner as? Present)?.value as? Latest ?: return null
        return selection to positive
    }

    /** Whether the value is absent for certain, because the value is read from a selection that finds no record. */
    private fun readsAbsentSelection(value: Value): Boolean = when (value) {
        is Field -> readsAbsentSelection(value.of)
        is Latest -> isAbsentSelection(value)
        is Arithmetic -> readsAbsentSelection(value.left) || readsAbsentSelection(value.right)
        is DerivedValue -> readsAbsentSelection(value.field)
        else -> false
    }

    /**
     * Whether an atom that reads an absent selection holds, by the rules of Velle's two-valued logic: an ordered comparison with an absent
     * side fails, `==` holds only when both sides are absent, and `!=` holds exactly when `==` does not. Null means that the atom does not
     * read an absent selection, or that the answer depends on a value that may be absent.
     */
    private fun absentVerdict(condition: Condition): Boolean? {
        val negated = condition is Not
        val atom = if (condition is Not) condition.inner else condition
        val verdict: Boolean? = when (atom) {
            is Present -> if (readsAbsentSelection(atom.value)) false else null
            is Compare -> {
                val leftAbsent = readsAbsentSelection(atom.left)
                val rightAbsent = readsAbsentSelection(atom.right)
                when {
                    !leftAbsent && !rightAbsent -> null
                    atom.op != CompareOp.EQ && atom.op != CompareOp.NE -> false
                    (leftAbsent && rightAbsent) -> atom.op == CompareOp.EQ
                    (if (leftAbsent) mayBeAbsent(atom.right) else mayBeAbsent(atom.left)) -> null
                    else -> atom.op == CompareOp.NE
                }
            }
            else -> null
        }
        return if (verdict == null) null else verdict != negated
    }

    private fun insert(at: Int, entry: Entry): Boolean {
        if (entry.cond == Never) throw Clash(listOf("A condition that can never hold is required${tail(entry)}."))
        val home = homeOf(entry.cond, at)
        val label = labels.labelOf(home)
        if (entry.cond in label) return false
        unionClash(home, entry)?.let { throw it }
        if (isAtom(entry.cond)) for (other in label.values) clashBetween(other, entry)?.let { throw it }
        presenceOf(entry.cond)?.let { (field, present) ->
            val owner = (field.of as? RecordValue)?.record as? Placeholder ?: return@let
            val key = find(owner.id) to field.name
            if (!present && edges.containsKey(key)) {
                throw Clash(listOf("${say(field)} must be absent${tail(entry)}, but a record is linked through the field."))
            }
            presenceDecisions.record(key, present, entry)
        }
        label[entry.cond] = entry
        return true
    }

    /** Every entry of every label, in the order that the entries were added, together with the node that holds the entry. */
    fun entries(): List<Pair<Int, Entry>> = labels.entriesWithNodes().sortedBy { it.second.seq }

    fun atomsOf(id: Int): List<Condition> = labels.labelOf(id).values.map { it.cond }.filter { isAtom(it) }

    /** Whether the label shows that [cond] holds. A conjunction holds when all of its parts hold. */
    fun holds(at: Int, cond: Condition): Boolean = when (cond) {
        Always -> true
        is And -> cond.parts.all { holds(at, it) }
        // A value is equal to itself, so the label never needs to hold the fact.
        is Compare -> (cond.op == CompareOp.EQ && cond.left == cond.right) || labels.hasCondition(homeOf(cond, find(at)), cond)
        else -> labels.hasCondition(homeOf(cond, find(at)), cond)
    }

    // ── Prohibitions ────────────────────────────────────────────────────────

    /**
     * Adds, to every node whose shape a prohibition is about, the negation of the prohibition's forbidden configuration,
     * written about that node. A node that already has the negation is left alone, so the function can be called again
     * after the branch grows, and it then reaches the nodes that were made in the meantime. A node whose shape is a
     * refinement, or a shape that shares its only base shape with the prohibition, receives the prohibition as well;
     * a node of any other shape does not, because the prohibition might not be about the record. Returns true when a
     * node received a prohibition.
     *
     * When the negation reads an optional record field that the branch has not decided, [NeedsPresence] is thrown
     * before the node is marked, so the search can split the branch and call the function again.
     */
    fun applyProhibitions(): Boolean {
        var changed = false
        for (id in nodes.keys.toList()) {
            if (find(id) != id) continue
            for (prohibition in prohibitions.appliesTo(conditions.model, nodes.getValue(id).shape)) {
                val key = id to prohibition.index
                if (key in appliedProhibitions) continue
                add(id, ground(prohibition.lowered, placeholder(id)), "${prohibition.noun} ${prohibition.label}", emptyList())
                appliedProhibitions.add(key)
                changed = true
            }
        }
        return changed
    }

    // ── Closing ─────────────────────────────────────────────────────────────

    /** Whether an optional record field was decided to be present, and no node has been made for the record that the field holds. */
    fun hasUnmaterializedPresence(): Boolean =
        presenceDecisions.presentFields().any { key -> !edges.containsKey(key) && find(key.first) == key.first }

    /** Makes a node for every optional record field that was decided to be present and has no node yet. */
    fun materializePresence() {
        for (key in presenceDecisions.presentFields()) {
            if (edges.containsKey(key)) continue
            val field = (presenceDecisions.entryFor(key)?.cond as? Present)?.value as? Field ?: continue
            val owner = (field.of as? RecordValue)?.record as? Placeholder ?: continue
            followCreate(placeholder(owner.id), field)
        }
    }

    /** Adds a new node of the element shape of [coll] to the collection, as the closing step does when the sketch has too few members. */
    fun addMember(coll: Collection): Int {
        val owner = ((coll.source as? Related)?.from as? RecordValue)?.record as? Placeholder
        val described = if (owner != null) "${coll.elementShape} of ${nameOf(owner)}" else coll.elementShape
        val member = newNode(coll.elementShape, described, null)
        link(coll, member)
        extraMembers++
        return member
    }

    /** Whether some node has not yet received a prohibition that applies to the node. */
    fun hasUnappliedProhibitions(): Boolean = nodes.keys.any { id ->
        find(id) == id && prohibitions.appliesTo(conditions.model, nodes.getValue(id).shape).any { (id to it.index) !in appliedProhibitions }
    }

    // ── Optional record fields ──────────────────────────────────────────────

    /**
     * Whether the value names a record that is absent: a record field that the branch decided to be absent (see [isDecidedAbsent]), or a
     * selection that the branch decided to be absent. A record field that is left as a field for any other reason, such as a link that
     * the branch has not yet decided or has decided to be present, is not called absent, so that no clash is built on a guess.
     */
    fun isAbsentRecord(value: Value): Boolean = (value is Field && holdsOneRecord(value) && isDecidedAbsent(value)) || isAbsentSelection(value)

    /**
     * Whether the branch decided that the record field [field] is absent: the innermost link on the path of [field], which is the link read
     * from a node, was decided absent, so every longer path through the link is absent as well. A path that is not read from a node, a link
     * that the branch decided to be present, and a link that the branch has not decided all give false.
     */
    fun isDecidedAbsent(field: Field): Boolean {
        val link = absentFieldOf(field) ?: return false
        val owner = (link.of as RecordValue).record as? Placeholder ?: return false
        return presenceDecisions.isPresent(find(owner.id) to link.name) == false
    }

    /** The innermost optional field on the path of an absent record, which is the field that was decided to be absent. */
    private fun absentFieldOf(value: Value): Field? {
        var current: Value = value
        while (current is Field) {
            if (current.of is RecordValue) return current
            current = current.of
        }
        return null
    }

    /** Whether the tableau follows reading 2, under which a membership test on an absent record fails whichever way the test is written. */
    val failsEitherWay: Boolean get() = reading == AbsentMembership.FAILS_EITHER_WAY

    /** The clash that arises when the requirement [wants], about the absent record [record], cannot be met. */
    fun absentClash(wants: String, record: Value, entry: Entry): Clash = absentClash(wants, record, entry.causes, entry.rule, entry.part, entry)

    private fun absentClash(wants: String, record: Value, causes: List<Entry>, rule: String, part: Int?, entry: Entry? = null): Clash {
        val source = entry ?: Entry(-1, Always, rule, causes, part)
        val field = absentFieldOf(record)
        val owner = (field?.of as? RecordValue)?.record as? Placeholder
        val reason = owner?.let { presenceDecisions.entryFor(find(it.id) to field.name) }
        val why = reason?.let { tail(it) }.orEmpty().ifEmpty { " in this case" }
        val subject = say(record)
        val membership = wants.startsWith("must be ") || wants.startsWith("must not be ") || wants.startsWith("must have the property") || wants.startsWith("must not have the property")
        val readingNote = if (failsEitherWay && membership) ", and under reading 2 a membership test on an absent record fails either way" else ""
        return Clash(listOf("$subject $wants${tail(source)}, but ${field?.let { say(it) } ?: subject} is absent$why$readingNote."))
    }

    /** Records that the optional field or the selection [subject] is present or absent, as one case of a split. */
    fun decide(subject: Value, present: Boolean) {
        if (subject is Latest) { decideSelection(subject, present); return }
        val field = subject as Field
        val owner = (field.of as RecordValue).record as Placeholder
        val word = if (present) "present" else "absent"
        add(owner.id, if (present) Present(field) else Not(Present(field)), "a case split: ${say(field)} is $word", emptyList())
    }

    /** Whether the source of [coll] is a record that is absent, so that the collection holds nothing. */
    fun isAbsentSource(coll: Collection): Boolean =
        (coll.source as? Related)?.let { isAbsentRecord(canonicalValue(it.from, create = false)) } == true

    // ── Clashes ─────────────────────────────────────────────────────────────

    /** A derived value is the same value as its definition, so the two are compared as one. */
    private fun plain(value: Value): Value = plainValue(value)

    private fun orient(comparison: Compare): Compare {
        val plainComparison = Compare(comparison.op, plain(comparison.left), plain(comparison.right))
        return if (plainComparison.left is Literal && plainComparison.right !is Literal) {
            Compare(plainComparison.op.mirrored(), plainComparison.right, plainComparison.left)
        } else {
            plainComparison
        }
    }

    private fun clashBetween(existing: Entry, added: Entry): Clash? {
        val existingCondition = existing.cond
        val addedCondition = added.cond
        if (existingCondition is Not && existingCondition.inner == addedCondition) return opposite(added, existing)
        if (addedCondition is Not && addedCondition.inner == existingCondition) return opposite(existing, added)
        if (existingCondition is Compare && addedCondition is Compare) {
            val existingOriented = orient(existingCondition)
            val addedOriented = orient(addedCondition)
            val sameSides = existingOriented.left == addedOriented.left && existingOriented.right == addedOriented.right
            if (sameSides && addedOriented.op == existingOriented.op.negated()) {
                return Clash(listOf("${say(existingCondition)} must hold${tail(existing)}, and ${say(addedCondition)} must hold${tail(added)}, but the two cannot both be true."))
            }
            if (existingOriented.op == CompareOp.EQ && addedOriented.op == CompareOp.EQ && existingOriented.left == addedOriented.left &&
                existingOriented.right is Literal && addedOriented.right is Literal && differ(existingOriented.right, addedOriented.right)
            ) {
                return Clash(listOf("${say(existingCondition)} must hold${tail(existing)}, and ${say(addedCondition)} must hold${tail(added)}, but one value cannot be both."))
            }
        }
        return null
    }

    /**
     * Whether two literals are certainly different values. Numbers are compared by value, so `5` and `5.0` are the same;
     * only literals of the same plain kind (text, boolean, or number) can be told apart this way.
     */
    private fun differ(first: Literal, second: Literal): Boolean {
        val numeric = setOf("integer", "decimal")
        return when {
            first.kind in numeric && second.kind in numeric ->
                runCatching { java.math.BigDecimal(first.text).compareTo(java.math.BigDecimal(second.text)) != 0 }.getOrDefault(false)
            first.kind == second.kind && first.kind in setOf("text", "boolean") -> first.text != second.text
            else -> false
        }
    }

    /** A clash between a condition [pos] and a requirement [neg] that the condition must not hold. */
    private fun opposite(pos: Entry, neg: Entry): Clash {
        val positive = pos.cond
        if (positive is InRefinement) {
            return Clash(listOf("${say(positive.record)} must be ${article(positive.name)} ${positive.name}${tail(pos)}, and must not be one${tail(neg)}."))
        }
        return Clash(listOf("${say(positive)} must hold${tail(pos)}, and ${say(neg.cond)} must hold${tail(neg)}, but the two cannot both be true."))
    }

    /** Records that the entry [entry] came from a prohibition, directly or through the entries that it grew from. */
    fun noteInvolved(entry: Entry) {
        fun walk(current: Entry) {
            if (current.rule.startsWith("prohibition ")) involved.add(current.rule.removePrefix("prohibition ").substringBefore(':').toInt())
            current.causes.forEach { walk(it) }
        }
        walk(entry)
    }

    /** The words that say which original parts an entry comes from, and which definitions the entry passed through. */
    fun tail(entry: Entry): String {
        val parts = sortedSetOf<Int>()
        val through = LinkedHashSet<String>()
        val prohibited = LinkedHashSet<String>()
        fun walk(current: Entry) {
            current.part?.let { parts.add(it) }
            if (current.rule.startsWith("the definition of") || current.rule.startsWith("the negation of the definition of")) through.add(current.rule)
            if (current.rule.startsWith("prohibition ")) prohibited.add("the $PROHIBITION_WORD ${current.rule.removePrefix("prohibition ")}")
            current.causes.forEach { walk(it) }
        }
        walk(entry)
        val items = buildList {
            if (parts.isNotEmpty()) {
                add(if (parts.size == 1) "from part ${parts.first()}" else "from parts ${parts.joinToString(" and ")}")
                through.forEach { add("through $it") }
            }
            prohibited.forEach { add("from $it") }
        }
        return if (items.isEmpty()) "" else " (" + items.joinToString(", ") + ")"
    }

    fun clash(vararg sentences: String) = Clash(sentences.toList())

    // ── Merging ─────────────────────────────────────────────────────────────

    /** Two shapes may describe one record when they are equal or share a base shape, as a union and one of its operands do. */
    fun sameIdentity(firstShape: String, secondShape: String): Boolean = compatible(firstShape, secondShape)

    private fun compatible(firstShape: String, secondShape: String): Boolean {
        if (firstShape == secondShape) return true
        if (!known(firstShape) || !known(secondShape)) return true
        return conditions.model.basesOf(firstShape).intersect(conditions.model.basesOf(secondShape)).isNotEmpty()
    }

    private fun union(first: Int, second: Int) {
        var kept = find(first)
        var removed = find(second)
        if (kept == removed) return
        if (!compatible(nodes.getValue(kept).shape, nodes.getValue(removed).shape)) {
            throw clash("${nodes.getValue(kept).name} and ${nodes.getValue(removed).name} would have to be the same record, but they are records of different shapes.")
        }
        if (distinct.any { (one, other) -> pair(find(one), find(other)) == pair(kept, removed) }) {
            throw clash("${nodes.getValue(kept).name} and ${nodes.getValue(removed).name} would have to be the same record, but they are known to be different records.")
        }
        if (kept > removed) {
            val swapped = kept
            kept = removed
            removed = swapped
        }
        mergedNodes.record(removed, kept)
    }

    /**
     * Treats the nodes [first] and [second] as one record. Every link that led to either node now leads to the merged node,
     * the labels are joined, and two links of the same field that now start at one node force their targets to merge too.
     */
    fun merge(first: Int, second: Int) {
        union(first, second)
        do {
            val linkTargetsMerged = mergeLinkTargets()
            val selectionTargetsMerged = mergeSelectionTargets()
        } while (linkTargetsMerged || selectionTargetsMerged)
        for (key in edges.keys.toList()) edges[key] = find(edges.getValue(key))
        val movedMulti = multi.map { Triple(find(it.first), it.second, find(it.third)) }
        multi.clear(); multi.addAll(movedMulti)
        val movedDistinct = distinct.map { pair(find(it.first), find(it.second)) }
        if (movedDistinct.any { it.first == it.second }) throw clash("Two records that must be different would be merged into one.")
        distinct.clear(); distinct.addAll(movedDistinct)
        creators.moveToLiveNodes(::find)

        val oldEntries = entries()
        presenceDecisions.clear()
        nodes.keys.removeAll { find(it) != it }
        labels.keepOnlyNodes { find(it) == it }
        labels.clearEveryLabel()
        val movedProhibitions = appliedProhibitions.map { find(it.first) to it.second }
        appliedProhibitions.clear(); appliedProhibitions.addAll(movedProhibitions)
        val renamer = Renamer { placeholder(it.id) }
        for ((node, entry) in oldEntries) {
            val renamed = renamer.condition(entry.cond)
            insert(find(node), if (renamed == entry.cond) entry else Entry(entry.seq, renamed, entry.rule, entry.causes, entry.part))
        }
    }

    /**
     * Moves every single-valued link to start at the node that its owner was merged into. When two links of the same field now start at
     * one node, their targets are merged. Returns true when the function merged two targets, so that the links must be moved again.
     */
    private fun mergeLinkTargets(): Boolean {
        var mergedTargets = false
        val targetByLink = LinkedHashMap<Pair<Int, String>, Int>()
        for ((key, target) in edges) {
            val liveKey = find(key.first) to key.second
            val existingTarget = targetByLink[liveKey]
            if (existingTarget == null) targetByLink[liveKey] = find(target)
            else if (find(existingTarget) != find(target)) { union(existingTarget, target); mergedTargets = true }
        }
        edges.clear()
        edges.putAll(targetByLink)
        return mergedTargets
    }

    /**
     * Renames the records in every decided selection to the nodes that they were merged into. Two selections that are the same
     * selection once the records are merged lead to one node. Returns true when the function merged two targets.
     */
    private fun mergeSelectionTargets(): Boolean {
        var mergedTargets = false
        val renamer = Renamer { placeholder(it.id) }
        val targetBySelection = LinkedHashMap<Latest, Int?>()
        for ((selection, node) in decidedSelections.decisions()) {
            val renamedSelection = renamer.value(selection) as Latest
            val target = node?.let { find(it) }
            if (renamedSelection !in targetBySelection) { targetBySelection[renamedSelection] = target; continue }
            val existingTarget = targetBySelection.getValue(renamedSelection)
            if ((existingTarget == null) != (target == null)) throw clash("The same selection of a ${renamedSelection.collection.elementShape} would have to find a record and find no record.")
            if (existingTarget != null && find(existingTarget) != find(target!!)) { union(existingTarget, target); mergedTargets = true }
        }
        decidedSelections.replaceWith(targetBySelection)
        return mergedTargets
    }

    // ── The result ──────────────────────────────────────────────────────────

    fun sketch(): Sketch {
        val nodeList = nodes.values.map { node -> SketchNode(node.name, node.shape, atomsOf(node.id).map { say(it) }) }
        val edgeList = edges.map { (key, target) -> SketchEdge(nodes.getValue(key.first).name, key.second, nodes.getValue(target).name, false) } +
            multi.map { SketchEdge(nodes.getValue(it.first).name, it.second, nodes.getValue(it.third).name, true) }
        return Sketch(nodeList, edgeList)
    }
}

/** Whether a label says that a node is ([isIn]) or is not in the shape [shape], one of the operands of the node's union shape. */
private data class ShapeMembership(val isIn: Boolean, val shape: String)

/** The label of each node: the conditions that the node must meet, each with the entry that says where the condition came from. */
private class NodeLabels {
    private val labelByNode = LinkedHashMap<Int, LinkedHashMap<Condition, Entry>>()

    /** Adds a copy of every label of [other], so that a later change to the labels of one branch never reaches the other branch. */
    fun copyFrom(other: NodeLabels) {
        for ((node, label) in other.labelByNode) labelByNode[node] = LinkedHashMap(label)
    }

    fun addEmptyLabel(node: Int) { labelByNode[node] = LinkedHashMap() }

    /** The label of [node], which the caller may change. */
    fun labelOf(node: Int): LinkedHashMap<Condition, Entry> = labelByNode.getValue(node)

    /** Whether the label of [node] holds [condition]. False when the node has no label. */
    fun hasCondition(node: Int, condition: Condition): Boolean = labelByNode[node]?.containsKey(condition) == true

    /** Every entry of every label, label by label, together with the node that holds the entry. */
    fun entriesWithNodes(): List<Pair<Int, Entry>> = labelByNode.flatMap { (node, label) -> label.values.map { node to it } }

    fun keepOnlyNodes(keep: (Int) -> Boolean) { labelByNode.keys.removeAll { !keep(it) } }

    fun clearEveryLabel() { for (label in labelByNode.values) label.clear() }
}

/** What a branch decided about an optional record field of a node: whether the field is present, and the entry that made the decision. */
private class PresenceDecision(val present: Boolean, val entry: Entry)

/** The decisions of a branch about optional record fields, each field written as `(node, field name)`. A missing field means no decision yet. */
private class PresenceDecisions {
    private val decisionByField = HashMap<Pair<Int, String>, PresenceDecision>()

    fun copyFrom(other: PresenceDecisions) { decisionByField.putAll(other.decisionByField) }

    /** Whether [fieldOfNode] is present, or null when the branch has not decided. */
    fun isPresent(fieldOfNode: Pair<Int, String>): Boolean? = decisionByField[fieldOfNode]?.present

    /** The entry that decided whether the field is present, or null when the branch has not decided. */
    fun entryFor(fieldOfNode: Pair<Int, String>): Entry? = decisionByField[fieldOfNode]?.entry

    fun record(fieldOfNode: Pair<Int, String>, present: Boolean, entry: Entry) { decisionByField[fieldOfNode] = PresenceDecision(present, entry) }

    /** Every field that was decided to be present. */
    fun presentFields(): List<Pair<Int, String>> = decisionByField.filter { it.value.present }.map { it.key }

    fun clear() { decisionByField.clear() }
}

/** The selections that a branch decided, each with the node that the selection leads to, or with null when the selection finds no record. */
private class DecidedSelections {
    private val nodeBySelection = LinkedHashMap<Latest, Int?>()

    fun copyFrom(other: DecidedSelections) { nodeBySelection.putAll(other.nodeBySelection) }

    fun isDecided(selection: Latest): Boolean = selection in nodeBySelection

    /** The node that the selection leads to, or null when the selection finds no record or is not decided. */
    fun nodeOf(selection: Latest): Int? = nodeBySelection[selection]

    /** Whether the branch decided that the selection finds no record. */
    fun isDecidedAbsent(selection: Latest): Boolean = nodeBySelection.containsKey(selection) && nodeBySelection[selection] == null

    fun decideAbsent(selection: Latest) { nodeBySelection[selection] = null }

    fun decidePresent(selection: Latest, node: Int) { nodeBySelection[selection] = node }

    /** Every selection that finds a record, with the node that the selection leads to, in the order that the selections were decided. */
    fun presentSelections(): List<Pair<Latest, Int>> = nodeBySelection.mapNotNull { (selection, node) -> node?.let { selection to it } }

    /** Every decided selection with its node, in the order that the selections were decided. */
    fun decisions(): List<Pair<Latest, Int?>> = nodeBySelection.map { (selection, node) -> selection to node }

    /** Replaces every decision with the decisions in [decisions], in their order. */
    fun replaceWith(decisions: Map<Latest, Int?>) {
        nodeBySelection.clear()
        nodeBySelection.putAll(decisions)
    }
}

/** For each "at least" entry, by its [Entry.seq] number, the nodes that the entry's rule created. */
private class NodesMadeByEntry {
    private val nodesByEntry = HashMap<Int, List<Int>>()

    fun copyFrom(other: NodesMadeByEntry) { nodesByEntry.putAll(other.nodesByEntry) }

    fun nodesMadeBy(entrySeq: Int): List<Int>? = nodesByEntry[entrySeq]

    fun record(entrySeq: Int, nodes: List<Int>) { nodesByEntry[entrySeq] = nodes }
}

/** For each node that a rule created, the entry of the rule that created the node. */
private class NodeCreators {
    private val creatorByNode = HashMap<Int, Entry>()

    fun copyFrom(other: NodeCreators) { creatorByNode.putAll(other.creatorByNode) }

    fun record(node: Int, creator: Entry) { creatorByNode[node] = creator }

    fun creatorOf(node: Int): Entry? = creatorByNode[node]

    /** Moves each creator to the node that [liveNodeOf] gives for its node. When two creators reach one node, the first one moved is kept. */
    fun moveToLiveNodes(liveNodeOf: (Int) -> Int) {
        for ((node, creator) in creatorByNode.entries.toList()) {
            creatorByNode.remove(node)
            creatorByNode.putIfAbsent(liveNodeOf(node), creator)
        }
    }
}

/** The nodes that a merge removed, each with the node that took its place. */
private class MergedNodes {
    private val keptByRemoved = HashMap<Int, Int>()

    fun copyFrom(other: MergedNodes) { keptByRemoved.putAll(other.keptByRemoved) }

    fun record(removed: Int, kept: Int) { keptByRemoved[removed] = kept }

    /** The node that stands for [node] now: the node itself, or the node that the merges led to. */
    fun liveNodeOf(node: Int): Int {
        var live = node
        while (true) live = keptByRemoved[live] ?: return live
    }
}

/** How many nodes of a branch were given each description, so that a later node of the same description gets an ordinal word. */
private class NameCounts {
    private val countByDescription = HashMap<String, Int>()

    fun copyFrom(other: NameCounts) { countByDescription.putAll(other.countByDescription) }

    /** Counts one more node with [described] as its description, and returns the count including that node. */
    fun countAnother(described: String): Int = countByDescription.merge(described, 1, Int::plus)!!
}
