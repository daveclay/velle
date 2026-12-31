package velle.prover.tableau

import velle.prover.conditions.Always
import velle.prover.conditions.And
import velle.prover.conditions.AtLeast
import velle.prover.conditions.AtMost
import velle.prover.conditions.AllOf
import velle.prover.conditions.Collection
import velle.prover.conditions.Compare
import velle.prover.conditions.CompareOp
import velle.prover.conditions.Condition
import velle.prover.conditions.ConditionPrinter
import velle.prover.conditions.Conditions
import velle.prover.conditions.Defined
import velle.prover.conditions.DerivedHolds
import velle.prover.conditions.Direction
import velle.prover.conditions.Field
import velle.prover.conditions.InRefinement
import velle.prover.conditions.Latest
import velle.prover.conditions.Literal
import velle.prover.conditions.Arithmetic
import velle.prover.conditions.DerivedValue
import velle.prover.conditions.Element
import velle.prover.conditions.Rewriter
import velle.prover.conditions.Never
import velle.prover.conditions.Not
import velle.prover.conditions.Or
import velle.prover.conditions.Placeholder
import velle.prover.conditions.Present
import velle.prover.conditions.RecordValue
import velle.prover.conditions.Related
import velle.prover.conditions.UnresolvedCondition
import velle.prover.conditions.Value
import velle.VType
import velle.prover.conditions.negate
import velle.prover.conditions.foldLiterals
import velle.prover.conditions.mayBeAbsent

/** The word that introduces a constraint in a clash sentence. The search reads the number after the word. */
internal const val CONSTRAINT_WORD = "constraint"

/**
 * One condition in the label of a node, together with where the condition came from.
 * [rule] says which expansion rule added the condition, [causes] are the entries that made the rule fire,
 * and [part] is the number of the original part (counting from 1) when the entry was one of the parts
 * that the caller handed in. The [seq] number orders the entries and stays the same when a merge renames the placeholders.
 */
internal class Entry(val seq: Int, val cond: Condition, val rule: String, val causes: List<Entry>, val part: Int?)

/** One placeholder record of a branch. The [name] says how the tableau reached the node, such as `this.invoice`. */
internal class Node(val id: Int, val shape: String, val name: String)

/**
 * Two requirements that cannot both hold, explained in [sentences]. [used] lists the entries that the explanation names, or is null when the
 * explanation does not come from a fixed set of entries. The search reads [used] to tell which background facts a verdict rests on.
 */
internal class Clash(val sentences: List<String>, val used: List<Entry>? = null) : RuntimeException(sentences.joinToString(" "), null, false, false)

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

/** An optional record field, and whether a condition says that the field is present. */
internal data class FieldPresence(val field: Field, val present: Boolean)

/** For `Present(f)` or `Not(Present(f))` on an optional record field, the field and whether the field is present. */
internal fun presenceOf(condition: Condition): FieldPresence? {
    val inner = if (condition is Not) condition.inner else condition
    val positive = condition !is Not
    val field = (inner as? Present)?.value as? Field ?: return null
    return if (isOptionalRecord(field)) FieldPresence(field, positive) else null
}

/** The field named [field] of the node [node]: the key of a single-valued link and of the decision whether an optional field is present. */
internal data class NodeField(val node: Int, val field: String)

/** A link of the collection field [field] from the node [owner] to the node [member]. */
internal data class CollectionLink(val owner: Int, val field: String, val member: Int)

/** A selection that the branch decided to be present, and the node that the selection leads to. */
internal data class SelectedNode(val selection: Latest, val node: Int)

/** An entry of a label, and the node whose label holds the entry. */
internal data class NodeEntry(val node: Int, val entry: Entry)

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
    private val constraints: ConstraintSet,
    /** The source of the limits on the elements of a summed collection, or null when the tableau does not use such limits. */
    val bounds: CollectionBounds?,
) {
    private var nextId = 0
    private var nextSeq = 0
    val nodes = LinkedHashMap<Int, Node>()
    private val labels = Labels()

    /** The single-valued links: the field of a node leads to one node. */
    val edges = LinkedHashMap<NodeField, Int>()

    /** The links of a collection field. */
    val multi = LinkedHashSet<CollectionLink>()
    private val distinct = HashSet<DistinctNodes>()

    /** For an optional record field of a node, whether the field is present, and the entry that says so. A field that is not listed has no decision yet. */
    private val presence = PresenceDecisions()

    /** The unit calls (see [UnitCalls]) whose defining fact this branch holds, written as the branch reads them. */
    val unitFacts = HashSet<Value>()

    /**
     * The selections (`latest(...)`) that the branch has decided. A selection is named by its collection and keys, with every record
     * in the collection written as a node, so two reads of the same selection over the same collection give the same key and lead to one
     * node: the selection is deterministic. The value is the node that the selection leads to, or null when the selection is absent
     * because the collection is empty.
     */
    private val latests = SelectionDecisions()

    /** Whether [addStrictOrders] already ran on this branch (or on the branch that this one was copied from). */
    private var strictOrdersAdded = false

    /** For an "at least" entry, the nodes that the entry's rule created, so that the rule can carry on after a case split. */
    private val made = MadeNodes()

    /** The [Entry.seq] numbers of the entries whose expansion rule has already run. */
    private val done = HashSet<Int>()

    /** For a node that an entry's rule created, the entry. */
    private val creator = Creators()

    /** For a node that a merge removed, the node that took its place. */
    private val mergedInto = Merges()

    /** How many nodes were named with each description, so that the later ones are called "a second", "a third", and so on. */
    private val nameCounts = NameCounts()

    /**
     * The numbers of the constraints that a rule of this branch relied on without naming them in a clash: the constraints behind a
     * limit on a collection that led the tableau to merge two records. The search adds these to the constraints that a clash names.
     */
    val involved = HashSet<Int>()

    /** The nodes and constraint numbers for which the negated constraint has already been added to the node. */
    private val appliedConstraints = HashSet<AppliedConstraint>()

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
        constraints: ConstraintSet,
        bounds: CollectionBounds?,
    ) : this(conditions, nodeLimit, reading, constraints, bounds) {
        newNode(subjectShape, "this", null, ordinal = false)
    }

    val root: Placeholder get() = placeholder(0)

    /** The words of the parts of the spec's `or` choices that this branch took on the way, in order. See `Search.orChoice`. */
    var casePath: List<String> = emptyList()

    /** Whether this branch took a side of an `or` that the spec did not write (from a constraint or a background fact). */
    var tookBackgroundChoice = false

    fun copy(): Branch {
        val branchCopy = Branch(conditions, nodeLimit, reading, constraints, bounds)
        branchCopy.nextId = nextId
        branchCopy.nextSeq = nextSeq
        branchCopy.nodes.putAll(nodes)
        branchCopy.labels.copyFrom(labels)
        branchCopy.edges.putAll(edges)
        branchCopy.multi.addAll(multi)
        branchCopy.distinct.addAll(distinct)
        branchCopy.presence.copyFrom(presence)
        branchCopy.made.copyFrom(made)
        branchCopy.latests.copyFrom(latests)
        branchCopy.strictOrdersAdded = strictOrdersAdded
        branchCopy.done.addAll(done)
        branchCopy.unitFacts.addAll(unitFacts)
        branchCopy.creator.copyFrom(creator)
        branchCopy.mergedInto.copyFrom(mergedInto)
        branchCopy.nameCounts.copyFrom(nameCounts)
        branchCopy.appliedConstraints.addAll(appliedConstraints)
        branchCopy.involved.addAll(involved)
        branchCopy.extraMembers = extraMembers
        branchCopy.lastExtraIndex = lastExtraIndex
        branchCopy.closing = closing
        branchCopy.casePath = casePath
        branchCopy.tookBackgroundChoice = tookBackgroundChoice
        return branchCopy
    }

    // ── Nodes and names ─────────────────────────────────────────────────────

    private fun find(id: Int): Int = mergedInto.liveNodeOf(id)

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
        labels.startLabel(id)
        if (by != null) creator.record(id, by)
        return id
    }

    fun say(condition: Condition): String = ConditionPrinter.inline(condition, ::nameOf)
    fun say(value: Value): String = ConditionPrinter.value(value, ::nameOf)

    // ── Links between nodes ─────────────────────────────────────────────────

    /**
     * The node that the field [field] of [owner] leads to, creating the node the first time the field is read. For an optional
     * field, the branch must already have decided whether the field is present: otherwise this function throws
     * [NeedsPresence]. When the field is decided to be absent, the function returns null.
     */
    fun followCreate(owner: Placeholder, field: Field): Placeholder? {
        val key = NodeField(find(owner.id), field.name)
        edges[key]?.let { return placeholder(it) }
        if (field.type is VType.Optional) {
            when (presence.isPresent(key)) {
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

    private fun followExisting(owner: Placeholder, field: Field): Placeholder? = edges[NodeField(find(owner.id), field.name)]?.let { placeholder(it) }

    /** Puts every record that is read through a field into its canonical node. New nodes are made only when [create] is true. */
    fun canonical(condition: Condition, create: Boolean): Condition =
        Grounder(follow = if (create) ::followCreate else ::followExisting, select = if (create) ::selectCreate else ::selectExisting).condition(condition)

    fun canonicalValue(value: Value, create: Boolean): Value =
        Grounder(follow = if (create) ::followCreate else ::followExisting, select = if (create) ::selectCreate else ::selectExisting).value(value)

    // ── Selections ──────────────────────────────────────────────────────────

    /** The record that a decided selection leads to, the selection itself when the selection is absent, and an act for a decision otherwise. */
    private fun selectCreate(selection: Latest): Value {
        if (!latests.isDecided(selection)) throw NeedsPresence(selection)
        return selectExisting(selection)
    }

    private fun selectExisting(selection: Latest): Value = latests.nodeOf(selection)?.let { RecordValue(placeholder(it)) } ?: selection

    /** Whether the branch decided that the selection is absent, which means that the collection that it selects from is empty. */
    private fun isAbsentSelection(value: Value): Boolean = value is Latest && latests.isDecided(value) && latests.nodeOf(value) == null

    /** Every selection that the branch decided to be present, with the node that the selection leads to. */
    fun selectedNodes(): List<SelectedNode> = latests.all().mapNotNull { (selection, node) -> node?.let { SelectedNode(selection, find(it)) } }

    /**
     * The test that [firstRecord] comes after (for a first selection, before) [secondRecord] in the ordering key at index [key] of the
     * selection, or that the two records tie in that key when [strict] is false.
     */
    private fun beats(selection: Latest, firstRecord: Value, secondRecord: Value, key: Int, strict: Boolean): Condition {
        val info = conditions.model.membersOf(selection.collection.elementShape).getValue(selection.keys[key])
        fun read(of: Value) = Field(of, info.owner, selection.keys[key], info.type, info.derived != null)
        val op = if (strict) (if (selection.greatest) CompareOp.GT else CompareOp.LT) else CompareOp.EQ
        return conditions.expanded(Compare(op, read(firstRecord), read(secondRecord)))
    }

    /** What the selection must meet when it leads to [node]: no member of the collection has a greater first key, and the ties are broken by the later keys. */
    private fun nobodyBeats(selection: Latest, node: Int): Condition? {
        if (selection.keys.isEmpty()) return null
        val shape = selection.collection.elementShape
        val candidate = RecordValue(Element(0, shape))
        val chosen = RecordValue(placeholder(node))
        val ranked = selection.keys.indices.map { keyIndex ->
            velle.prover.conditions.and(
                (0 until keyIndex).map { beats(selection, candidate, chosen, it, strict = false) } + beats(selection, candidate, chosen, keyIndex, strict = true),
            )
        }
        val better = velle.prover.conditions.or(ranked)
        val where = velle.prover.conditions.and(listOfNotNull(selection.collection.where, better))
        return AtMost(0, Collection(selection.collection.source, shape, where))
    }

    /**
     * Records that the selection leads to a record ([present]) or to none. A selection that leads to none needs an empty collection. A
     * selection that leads to a record gets a node that is a member of the collection, meets the filter of the collection, and is not beaten
     * by any member of the collection. The node is the one node for every read of the same selection.
     */
    private fun decideSelection(selection: Latest, present: Boolean) {
        latests.nodeOf(selection)?.let { if (!present) throw clash("The ${selection.collection.elementShape} selection must find no record, but a record was already chosen for it.") }
        if (latests.isDecided(selection) && latests.nodeOf(selection) == null && present) throw clash("The ${selection.collection.elementShape} selection must find a record, but the collection was already decided to be empty.")
        if (latests.isDecided(selection)) return
        if (!present) {
            latests.decide(selection, null)
            add(0, AtMost(0, selection.collection), "a case split: the selection of a ${selection.collection.elementShape} finds no record", emptyList())
            return
        }
        val collection = resolveSource(selection.collection, create = true)
            ?: throw clash("The ${selection.collection.elementShape} selection must find a record, but the collection belongs to a record that is absent.")
        val owner = ((collection.source as? Related)?.from as? RecordValue)?.record as? Placeholder
        val node = newNode(collection.elementShape, "${if (selection.greatest) "latest" else "first"} ${collection.elementShape}" + (owner?.let { " of ${nameOf(it)}" } ?: ""), null)
        link(collection, node)
        latests.decide(selection, node)
        instantiate(collection, node)?.let { add(node, it, "the selection of a ${collection.elementShape} meets the filter of the collection", emptyList()) }
        nobodyBeats(selection, node)?.let { add(node, it, "no ${collection.elementShape} comes after the selected one", emptyList()) }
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
            val collection = resolveSource(selection.collection, create = false) ?: continue
            addStrictOrders(selection, node, collection)
        }
    }

    /** Adds the fact that every other member of [collection] that meets the filter is strictly behind [node], the node that [selection] leads to. */
    private fun addStrictOrders(selection: Latest, node: Int, collection: Collection) {
        for (member in members(collection)) {
            if (find(member) == find(node) || !meets(collection, member)) continue
            val behind = beats(selection, RecordValue(placeholder(node)), RecordValue(placeholder(member)), 0, strict = true)
            try { add(member, behind, "the example keeps the selection apart from the other records", emptyList()) } catch (clash: Clash) { }
        }
    }

    /** Whether some selected node has another member of its collection that is not yet strictly behind it. */
    fun hasLooseOrder(): Boolean = !strictOrdersAdded && selectedNodes().any { (selection, node) ->
        selection.keys.isNotEmpty() && resolveSource(selection.collection, create = false)?.let { collection -> hasLooseMember(selection, node, collection) } == true
    }

    /** Whether [collection] has a member that meets the filter and is not yet strictly behind [node], the node that [selection] leads to. */
    private fun hasLooseMember(selection: Latest, node: Int, collection: Collection): Boolean = members(collection).any { member ->
        find(member) != find(node) && meets(collection, member) &&
            !holds(member, beats(selection, RecordValue(placeholder(node)), RecordValue(placeholder(member)), 0, strict = true))
    }

    /**
     * The collection with its source read as a node, or null when the source cannot be read as a node. The
     * `from` of the collection may be a path such as `this.invoice`, which is turned into the node that the path leads to.
     */
    fun resolveSource(collection: Collection, create: Boolean): Collection? = when (val source = collection.source) {
        is AllOf -> collection
        is Related -> {
            val from = canonicalValue(source.from, create)
            if ((from as? RecordValue)?.record is Placeholder) collection.copy(source = Related(from, source.relationship)) else null
        }
        else -> null
    }

    /** Whether the label shows that node [member] meets the `where` of [collection]. */
    fun meets(collection: Collection, member: Int): Boolean = instantiate(collection, member)?.let { holds(member, it) } ?: true

    fun groundValue(value: Value, subject: Placeholder): Value = Grounder(subject = subject).value(value)

    fun ground(condition: Condition, subject: Placeholder): Condition =
        Grounder(subject = subject).condition(condition)

    /** The condition that [collection] puts on [member], with [member] in place of the element. Null when the collection has no `where`. */
    fun instantiate(collection: Collection, member: Int): Condition? =
        Grounder(bound = placeholder(member), follow = ::followExisting).whereOf(collection)?.let { canonical(it, create = false) }

    fun madeFor(entry: Entry): List<Int>? = made.nodesMadeBy(entry)?.map { find(it) }?.distinct()
    fun recordMade(entry: Entry, ids: List<Int>) { made.record(entry, ids) }

    fun markDone(entry: Entry) { done.add(entry.seq) }
    fun isDone(entry: Entry) = entry.seq in done
    fun creatorOf(id: Int): Entry? = creator.creatorOf(find(id))

    fun markDistinct(firstNode: Int, secondNode: Int) { distinct.add(DistinctNodes.of(find(firstNode), find(secondNode))) }
    fun isDistinct(firstNode: Int, secondNode: Int) = DistinctNodes.of(find(firstNode), find(secondNode)) in distinct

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

    /** The nodes that are in [collection] right now. */
    fun members(collection: Collection): List<Int> {
        val shape = collection.elementShape
        return when (val source = collection.source) {
            is AllOf -> nodes.values.filter { holdsRecordsOf(it.shape, source.shape) }.map { it.id }
            is Related -> {
                val owner = find(((source.from as RecordValue).record as Placeholder).id)
                val relationship = source.relationship
                val found = when {
                    relationship.direction == Direction.BACKWARD && !relationship.many ->
                        edges.filter { (key, target) -> key.field == relationship.field && find(target) == owner }.map { it.key.node }
                    relationship.direction == Direction.BACKWARD ->
                        multi.filter { link -> link.field == relationship.field && find(link.member) == owner }.map { link -> link.owner }
                    else -> multi.filter { link -> find(link.owner) == owner && link.field == relationship.field }.map { link -> link.member }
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
        fun test(condition: Condition, of: Entry): ShapeTest? {
            val inner = if (condition is Not) condition.inner else condition
            val refinementTest = inner as? InRefinement ?: return null
            val owner = (refinementTest.record as? RecordValue)?.record as? Placeholder ?: return null
            if (find(owner.id) != home || refinementTest.name !in operands) return null
            return ShapeTest(condition !is Not, refinementTest.name, of)
        }
        val (positive, name) = test(entry.cond, entry) ?: return null
        val others = labels.labelOf(home).entries.mapNotNull { other -> test(other.cond, other) }
        if (positive) {
            val clashing = others.firstOrNull { found -> found.positive && found.shape != name } ?: return null
            return Clash(listOf("${nodes.getValue(home).name} must be ${article(name)} $name${tail(entry)}, and must be ${article(clashing.shape)} ${clashing.shape}${tail(clashing.entry)}, but a record of ${node.shape} has exactly one of the shapes."))
        }
        val ruledOut = operands.filter { it != name }.all { operand -> others.any { found -> !found.positive && found.shape == operand } }
        if (!ruledOut) return null
        return Clash(listOf("${nodes.getValue(home).name} must be none of the shapes ${operands.joinToString(", ")}${tail(entry)}, but a record of ${node.shape} has one of them."))
    }

    /** Puts the new node [member] into [collection]. */
    fun link(collection: Collection, member: Int) {
        val source = collection.source as? Related ?: return
        val owner = find(((source.from as RecordValue).record as Placeholder).id)
        val relationship = source.relationship
        when {
            relationship.direction == Direction.BACKWARD && !relationship.many -> edges[NodeField(member, relationship.field)] = owner
            relationship.direction == Direction.BACKWARD -> multi.add(CollectionLink(member, relationship.field, owner))
            else -> multi.add(CollectionLink(owner, relationship.field, member))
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
            addSelectionTest(selection, wanted, rule, causes, part)?.let { return it }
        }
        val presence = presenceOf(cond)
        // The condition with every record that it reads put into its canonical node.
        var grounded = when {
            // Only the owner of the field is read here: the field itself is the question, not a record to name.
            presence != null -> presence.field.copy(of = canonicalValue(presence.field.of, create = true)).let {
                if (presence.present) Present(it) else Not(Present(it))
            }
            isAtom(cond) -> canonical(cond, create = true)
            else -> canonical(cond, create = false)
        }
        // A requirement to be in a refinement clashes for an absent record. A requirement not to be in one is met under
        // reading 1 and clashes under reading 2.
        if (grounded is InRefinement && isAbsentRecord(grounded.record)) throw absentClash("must be ${article(grounded.name)} ${grounded.name}", grounded.record, causes, rule, part)
        if (grounded is Not && grounded.inner is InRefinement && isAbsentRecord(grounded.inner.record)) {
            if (failsEitherWay) throw absentClash("must not be ${article(grounded.inner.name)} ${grounded.inner.name}", grounded.inner.record, causes, rule, part)
            return false
        }
        if (grounded is Not && !isAtom(grounded) && grounded.inner !is Defined && grounded.inner !is DerivedHolds) grounded = negate(grounded.inner)
        if (grounded == Always) return false
        // A comparison of two written values is true or false whatever the records hold.
        literalVerdict(grounded)?.let { holds ->
            if (holds) return false
            throw Clash(listOf("${say(grounded)} must hold${tail(Entry(-1, Always, rule, causes, part))}, but the two written values that the comparison reads give a false answer whatever the records hold."))
        }
        // A value is equal to itself, present or absent, and is never different from itself.
        if (selfComparisonHolds(grounded, rule, causes, part)) return false
        absentVerdict(grounded)?.let { holds ->
            if (holds) return false
            throw Clash(listOf("${say(grounded)} must hold${tail(Entry(-1, Always, rule, causes, part))}, but a value that it reads is absent because a selection finds no record, and a test like that cannot hold on an absent value."))
        }
        return insert(find(at), Entry(nextSeq++, grounded, rule, causes, part))
    }

    /**
     * Adds a test that the selection [selection] finds a record ([wanted]) or finds none. The answer is whether the label changed, or null
     * when the selection reads an element of a collection, so that the test is added as an ordinary condition.
     */
    private fun addSelectionTest(selection: Latest, wanted: Boolean, rule: String, causes: List<Entry>, part: Int?): Boolean? {
        val key = Grounder(follow = ::followCreate).value(selection) as Latest
        if (hasFreeElement(key)) return null
        val node = latests.nodeOf(key)
        val known = latests.isDecided(key)
        return when {
            !known -> { decideSelection(key, wanted); true }
            (node != null) == wanted -> false
            else -> throw Clash(listOf("${say(key)} must ${if (wanted) "find a record" else "find no record"}${tail(Entry(-1, Always, rule, causes, part))}, but the selection was decided the other way."))
        }
    }

    /**
     * Whether [condition] compares a value with itself and holds, which is `==` between one value. Throws a [Clash] when the comparison
     * of a value with itself cannot hold, which is `!=` between one value or the negation of `==` between one value.
     */
    private fun selfComparisonHolds(condition: Condition, rule: String, causes: List<Entry>, part: Int?): Boolean {
        fun neverDifferent() = Clash(listOf("${say(condition)} must hold${tail(Entry(-1, Always, rule, causes, part))}, but a value is never different from itself."))
        val compare = condition as? Compare
        if (compare != null && compare.left == compare.right) {
            if (compare.op == CompareOp.EQ) return true
            if (compare.op == CompareOp.NE) throw neverDifferent()
        }
        val negated = (condition as? Not)?.inner as? Compare
        if (negated != null && negated.left == negated.right && negated.op == CompareOp.EQ) throw neverDifferent()
        return false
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
    private fun selectionTest(condition: Condition): SelectionTest? {
        val inner = if (condition is Not) condition.inner else condition
        val selection = (inner as? Present)?.value as? Latest ?: return null
        return SelectionTest(selection, findsRecord = condition !is Not)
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
        if (label.holds(entry.cond)) return false
        unionClash(home, entry)?.let { throw it }
        if (isAtom(entry.cond)) for (other in label.entries) clashBetween(other, entry)?.let { throw it }
        presenceOf(entry.cond)?.let { (field, present) ->
            val owner = (field.of as? RecordValue)?.record as? Placeholder ?: return@let
            val key = NodeField(find(owner.id), field.name)
            if (!present && edges.containsKey(key)) {
                throw Clash(listOf("${say(field)} must be absent${tail(entry)}, but a record is linked through the field."))
            }
            presence.record(key, present, entry)
        }
        label.add(entry)
        return true
    }

    /** Every entry of every label, in the order that the entries were added, together with the node that holds the entry. */
    fun entries(): List<NodeEntry> =
        labels.nodeEntries().sortedBy { nodeEntry -> nodeEntry.entry.seq }

    fun atomsOf(id: Int): List<Condition> = labels.labelOf(id).entries.map { it.cond }.filter { isAtom(it) }

    /** Whether the label shows that [cond] holds. A conjunction holds when all of its parts hold. */
    fun holds(at: Int, cond: Condition): Boolean = when (cond) {
        Always -> true
        is And -> cond.parts.all { holds(at, it) }
        // A value is equal to itself, so the label never needs to hold the fact.
        is Compare -> (cond.op == CompareOp.EQ && cond.left == cond.right) || labels.labelOrNull(homeOf(cond, find(at)))?.holds(cond) == true
        else -> labels.labelOrNull(homeOf(cond, find(at)))?.holds(cond) == true
    }

    // ── Constraints ────────────────────────────────────────────────────────

    /**
     * Adds, to every node whose shape a constraint is about, the negation of the constraint's forbidden configuration,
     * written about that node. A node that already has the negation is left alone, so the function can be called again
     * after the branch grows, and it then reaches the nodes that were made in the meantime. A node whose shape is a
     * refinement, or a shape that shares its only base shape with the constraint, receives the constraint as well;
     * a node of any other shape does not, because the constraint might not be about the record. Returns true when a
     * node received a constraint.
     *
     * When the negation reads an optional record field that the branch has not decided, [NeedsPresence] is thrown
     * before the node is marked, so the search can split the branch and call the function again.
     */
    fun applyConstraints(): Boolean {
        var changed = false
        for (id in nodes.keys.toList()) {
            if (find(id) != id) continue
            if (applyConstraints(id)) changed = true
        }
        return changed
    }

    /** Adds to the node [id] every constraint for its shape that the node has not received yet. Returns true when the node received one. */
    private fun applyConstraints(id: Int): Boolean {
        var changed = false
        for (constraint in constraints.appliesTo(conditions.model, nodes.getValue(id).shape)) {
            val key = AppliedConstraint(id, constraint.index)
            if (key in appliedConstraints) continue
            add(id, ground(constraint.lowered, placeholder(id)), "${constraint.noun} ${constraint.label}", emptyList())
            appliedConstraints.add(key)
            changed = true
        }
        return changed
    }

    // ── Closing ─────────────────────────────────────────────────────────────

    /** Whether an optional record field was decided to be present, and no node has been made for the record that the field holds. */
    fun hasUnmaterializedPresence(): Boolean =
        presence.all().any { decision -> decision.present && !edges.containsKey(decision.field) && find(decision.field.node) == decision.field.node }

    /** Makes a node for every optional record field that was decided to be present and has no node yet. */
    fun materializePresence() {
        for (decision in presence.all()) {
            if (!decision.present || edges.containsKey(decision.field)) continue
            val field = (decision.entry.cond as? Present)?.value as? Field ?: continue
            val owner = (field.of as? RecordValue)?.record as? Placeholder ?: continue
            followCreate(placeholder(owner.id), field)
        }
    }

    /** Adds a new node of the element shape of [collection] to the collection, as the closing step does when the sketch has too few members. */
    fun addMember(collection: Collection): Int {
        val owner = ((collection.source as? Related)?.from as? RecordValue)?.record as? Placeholder
        val described = if (owner != null) "${collection.elementShape} of ${nameOf(owner)}" else collection.elementShape
        val member = newNode(collection.elementShape, described, null)
        link(collection, member)
        extraMembers++
        return member
    }

    /** Whether some node has not yet received a constraint that applies to the node. */
    fun hasUnappliedConstraints(): Boolean = nodes.keys.any { id ->
        find(id) == id && constraints.appliesTo(conditions.model, nodes.getValue(id).shape).any { AppliedConstraint(id, it.index) !in appliedConstraints }
    }

    // ── Optional record fields ──────────────────────────────────────────────

    /**
     * Whether the value names a record that is absent: a record field that the branch decided to be absent (see [isDecidedAbsent]), or a
     * selection that the branch decided to be absent. A record field that is left as a field for any other reason, such as a link that
     * the branch has not yet decided or has decided to be present, is not called absent, so that no clash is built on a guess.
     */
    fun isAbsentRecord(value: Value): Boolean = (value is Field && holdsOneRecord(value) && isDecidedAbsent(value)) || isAbsentSelection(value)

    /**
     * Whether the branch decided that the record field [field] is absent: the innermost link on the path of [field], which is the link read from a
     * node, was decided absent, so every longer path through the link is absent as well. A path that is not read from a node, a link that
     * the branch decided to be present, and a link that the branch has not decided all give false.
     */
    fun isDecidedAbsent(field: Field): Boolean {
        val link = absentFieldOf(field) ?: return false
        val owner = (link.of as RecordValue).record as? Placeholder ?: return false
        return presence.isPresent(NodeField(find(owner.id), link.name)) == false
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
        val reason = owner?.let { presence.entryFor(NodeField(find(it.id), field.name)) }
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

    /** Whether the source of [collection] is a record that is absent, so that the collection holds nothing. */
    fun isAbsentSource(collection: Collection): Boolean =
        (collection.source as? Related)?.let { isAbsentRecord(canonicalValue(it.from, create = false)) } == true

    // ── Clashes ─────────────────────────────────────────────────────────────

    /** A derived value is the same value as its definition, so the two are compared as one. */
    private fun plain(value: Value): Value = plainValue(value)

    private fun orient(compare: Compare): Compare {
        val plainCompare = Compare(compare.op, plain(compare.left), plain(compare.right))
        return if (plainCompare.left is Literal && plainCompare.right !is Literal) Compare(plainCompare.op.mirrored(), plainCompare.right, plainCompare.left) else plainCompare
    }

    private fun clashBetween(first: Entry, second: Entry): Clash? {
        val firstCondition = first.cond
        val secondCondition = second.cond
        if (firstCondition is Not && firstCondition.inner == secondCondition) return opposite(second, first)
        if (secondCondition is Not && secondCondition.inner == firstCondition) return opposite(first, second)
        if (firstCondition is Compare && secondCondition is Compare) {
            val firstOriented = orient(firstCondition)
            val secondOriented = orient(secondCondition)
            val sameSides = firstOriented.left == secondOriented.left && firstOriented.right == secondOriented.right
            if (sameSides && secondOriented.op == firstOriented.op.negated()) {
                return Clash(listOf("${say(firstCondition)} must hold${tail(first)}, and ${say(secondCondition)} must hold${tail(second)}, but the two cannot both be true."), listOf(first, second))
            }
            if (firstOriented.op == CompareOp.EQ && secondOriented.op == CompareOp.EQ && firstOriented.left == secondOriented.left &&
                firstOriented.right is Literal && secondOriented.right is Literal && differ(firstOriented.right, secondOriented.right)
            ) {
                return Clash(listOf("${say(firstCondition)} must hold${tail(first)}, and ${say(secondCondition)} must hold${tail(second)}, but one value cannot be both."), listOf(first, second))
            }
        }
        return null
    }

    /**
     * Whether two literals are certainly different values. Numbers are compared by value, so `5` and `5.0` are the same;
     * only literals of the same plain kind (text, boolean, or number) can be told apart this way.
     */
    private fun differ(firstLiteral: Literal, secondLiteral: Literal): Boolean {
        val numeric = setOf("integer", "decimal")
        return when {
            firstLiteral.kind in numeric && secondLiteral.kind in numeric ->
                runCatching { java.math.BigDecimal(firstLiteral.text).compareTo(java.math.BigDecimal(secondLiteral.text)) != 0 }.getOrDefault(false)
            firstLiteral.kind == secondLiteral.kind && firstLiteral.kind in setOf("text", "boolean") -> firstLiteral.text != secondLiteral.text
            else -> false
        }
    }

    /** A clash between a condition [pos] and a requirement [neg] that the condition must not hold. */
    private fun opposite(pos: Entry, neg: Entry): Clash {
        val condition = pos.cond
        if (condition is InRefinement) {
            return Clash(listOf("${say(condition.record)} must be ${article(condition.name)} ${condition.name}${tail(pos)}, and must not be one${tail(neg)}."))
        }
        return Clash(listOf("${say(condition)} must hold${tail(pos)}, and ${say(neg.cond)} must hold${tail(neg)}, but the two cannot both be true."), listOf(pos, neg))
    }

    /** Records that the entry [entry] came from a constraint, directly or through the entries that it grew from. */
    fun noteInvolved(entry: Entry) {
        fun walk(current: Entry) {
            if (current.rule.startsWith("constraint ")) involved.add(current.rule.removePrefix("constraint ").substringBefore(':').toInt())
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
            if (current.rule.startsWith("constraint ")) prohibited.add("the $CONSTRAINT_WORD ${current.rule.removePrefix("constraint ")}")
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
        val known = conditions.model.let { model -> { name: String -> name in model.shapes || name in model.refinements } }
        if (!known(firstShape) || !known(secondShape)) return true
        return conditions.model.basesOf(firstShape).intersect(conditions.model.basesOf(secondShape)).isNotEmpty()
    }

    private fun union(firstNode: Int, secondNode: Int) {
        val firstRoot = find(firstNode)
        val secondRoot = find(secondNode)
        if (firstRoot == secondRoot) return
        if (!compatible(nodes.getValue(firstRoot).shape, nodes.getValue(secondRoot).shape)) {
            throw clash("${nodes.getValue(firstRoot).name} and ${nodes.getValue(secondRoot).name} would have to be the same record, but they are records of different shapes.")
        }
        if (distinct.any { pair -> DistinctNodes.of(find(pair.lowerNode), find(pair.higherNode)) == DistinctNodes.of(firstRoot, secondRoot) }) {
            throw clash("${nodes.getValue(firstRoot).name} and ${nodes.getValue(secondRoot).name} would have to be the same record, but they are known to be different records.")
        }
        // The node with the smaller id stays, and the other node is merged into it.
        mergedInto.record(removed = maxOf(firstRoot, secondRoot), kept = minOf(firstRoot, secondRoot))
    }

    /**
     * Treats the nodes [firstNode] and [secondNode] as one record. Every link that led to either node now leads to the merged node,
     * the labels are joined, and two links of the same field that now start at one node force their targets to merge too.
     */
    fun merge(firstNode: Int, secondNode: Int) {
        union(firstNode, secondNode)
        do {
            val edgesMerged = moveEdges()
            val selectionsMerged = moveSelections()
        } while (edgesMerged || selectionsMerged)
        for (key in edges.keys.toList()) edges[key] = find(edges.getValue(key))
        val movedMulti = multi.map { link -> CollectionLink(find(link.owner), link.field, find(link.member)) }
        multi.clear(); multi.addAll(movedMulti)
        val movedDistinct = distinct.map { pair -> DistinctNodes.of(find(pair.lowerNode), find(pair.higherNode)) }
        if (movedDistinct.any { pair -> pair.lowerNode == pair.higherNode }) throw clash("Two records that must be different would be merged into one.")
        distinct.clear(); distinct.addAll(movedDistinct)
        creator.moveTo(::find)

        val oldEntries = entries()
        presence.clear()
        nodes.keys.removeAll { find(it) != it }
        labels.keepOnly { id -> find(id) == id }
        labels.clearEveryLabel()
        val movedConstraints = appliedConstraints.map { applied -> AppliedConstraint(find(applied.node), applied.constraint) }
        appliedConstraints.clear(); appliedConstraints.addAll(movedConstraints)
        val renamer = Renamer { placeholder(it.id) }
        for ((node, entry) in oldEntries) {
            val renamed = renamer.condition(entry.cond)
            insert(find(node), if (renamed == entry.cond) entry else Entry(entry.seq, renamed, entry.rule, entry.causes, entry.part))
        }
    }

    /**
     * Moves every single-valued link to start at the node that its owner was merged into. Two links of the same field that now start at
     * one node merge their targets. Returns true when such a merge happened, so that the links must be moved again.
     */
    private fun moveEdges(): Boolean {
        var merged = false
        val moved = LinkedHashMap<NodeField, Int>()
        for ((key, target) in edges) {
            val movedKey = NodeField(find(key.node), key.field)
            val earlier = moved[movedKey]
            if (earlier == null) moved[movedKey] = find(target)
            else if (find(earlier) != find(target)) { union(earlier, target); merged = true }
        }
        edges.clear()
        edges.putAll(moved)
        return merged
    }

    /**
     * Two selections that are the same selection once the records are merged lead to one node. Returns true when two nodes merged because of
     * this, so that the links and selections must be moved again.
     */
    private fun moveSelections(): Boolean {
        var merged = false
        val renamer = Renamer { placeholder(it.id) }
        val moved = SelectionDecisions()
        for ((selection, node) in latests.all()) {
            val key = renamer.value(selection) as Latest
            val target = node?.let { find(it) }
            if (!moved.isDecided(key)) { moved.decide(key, target); continue }
            val earlier = moved.nodeOf(key)
            if ((earlier == null) != (target == null)) throw clash("The same selection of a ${key.collection.elementShape} would have to find a record and find no record.")
            if (earlier != null && find(earlier) != find(target!!)) { union(earlier, target); merged = true }
        }
        latests.replaceWith(moved)
        return merged
    }

    // ── The result ──────────────────────────────────────────────────────────

    fun sketch(): Sketch {
        val nodeList = nodes.values.map { node -> SketchNode(node.name, node.shape, atomsOf(node.id).map { say(it) }) }
        val edgeList = edges.map { (key, target) -> SketchEdge(nodes.getValue(key.node).name, key.field, nodes.getValue(target).name, false) } +
            multi.map { link -> SketchEdge(nodes.getValue(link.owner).name, link.field, nodes.getValue(link.member).name, true) }
        return Sketch(nodeList, edgeList)
    }
}

/** Two nodes that are known to be different records, with the smaller id first, so that the pair is the same whichever node is named first. */
private data class DistinctNodes(val lowerNode: Int, val higherNode: Int) {
    companion object {
        fun of(firstNode: Int, secondNode: Int): DistinctNodes =
            if (firstNode <= secondNode) DistinctNodes(firstNode, secondNode) else DistinctNodes(secondNode, firstNode)
    }
}

/** A node, and the number of a constraint whose negation has already been added to the node. */
private data class AppliedConstraint(val node: Int, val constraint: Int)

/** A test that a node is ([positive]) or is not of the shape [shape], one of the shapes of its union, and the entry that holds the test. */
private data class ShapeTest(val positive: Boolean, val shape: String, val entry: Entry)

/** A test `x is some` or `x is none` about the selection [selection], and whether the test says that the selection finds a record. */
private data class SelectionTest(val selection: Latest, val findsRecord: Boolean)

/** The conditions that one node is known to meet, each with the entry that added the condition, in the order added. */
private class Label {
    private val entryByCondition = LinkedHashMap<Condition, Entry>()

    /** Every entry of the label, in the order added. */
    val entries: Iterable<Entry> get() = entryByCondition.values

    /** Whether the label holds [condition]. */
    fun holds(condition: Condition): Boolean = condition in entryByCondition

    /** Adds [entry] under its condition. */
    fun add(entry: Entry) {
        entryByCondition[entry.cond] = entry
    }

    fun clear() = entryByCondition.clear()

    /** A label of its own that holds the same entries. */
    fun copy(): Label = Label().also { labelCopy -> labelCopy.entryByCondition.putAll(entryByCondition) }
}

/** The label of each node of a branch, in the order that the nodes were made. */
private class Labels {
    private val labelByNode = LinkedHashMap<Int, Label>()

    /** The label of the node [node], which must exist. */
    fun labelOf(node: Int): Label = labelByNode.getValue(node)

    /** The label of the node [node], or null when the node has none. */
    fun labelOrNull(node: Int): Label? = labelByNode[node]

    /** Gives the new node [node] an empty label. */
    fun startLabel(node: Int) {
        labelByNode[node] = Label()
    }

    /** Every entry of every label, with the node that holds the entry, label by label. */
    fun nodeEntries(): List<NodeEntry> = labelByNode.flatMap { (node, label) -> label.entries.map { entry -> NodeEntry(node, entry) } }

    /** Removes the label of every node for which [keeps] is false. */
    fun keepOnly(keeps: (node: Int) -> Boolean) {
        labelByNode.keys.removeAll { node -> !keeps(node) }
    }

    /** Empties every label and keeps the nodes. */
    fun clearEveryLabel() {
        for (label in labelByNode.values) label.clear()
    }

    /** Adds a copy of every label of [source]. */
    fun copyFrom(source: Labels) {
        for ((node, label) in source.labelByNode) labelByNode[node] = label.copy()
    }
}

/** The decision that the optional record field [field] is present or absent, and the entry that made the decision. */
private data class PresenceDecision(val field: NodeField, val present: Boolean, val entry: Entry)

/** The decisions whether the optional record fields of the nodes are present. A field that has no decision is not listed. */
private class PresenceDecisions {
    private val decisionByField = HashMap<NodeField, PresenceDecision>()

    /** Whether [field] was decided to be present, or null when there is no decision yet. */
    fun isPresent(field: NodeField): Boolean? = decisionByField[field]?.present

    /** The entry that decided whether [field] is present, or null when there is no decision yet. */
    fun entryFor(field: NodeField): Entry? = decisionByField[field]?.entry

    /** Records that [entry] decided that [field] is [present] or absent, in place of any earlier decision. */
    fun record(field: NodeField, present: Boolean, entry: Entry) {
        decisionByField[field] = PresenceDecision(field, present, entry)
    }

    /** Every decision so far. */
    fun all(): List<PresenceDecision> = decisionByField.values.toList()

    fun clear() = decisionByField.clear()

    fun copyFrom(source: PresenceDecisions) = decisionByField.putAll(source.decisionByField)
}

/** A selection that a branch decided, and the node that the selection leads to, or null when the selection finds no record. */
private data class SelectionDecision(val selection: Latest, val node: Int?)

/** The selections that a branch decided, each with the node that the selection leads to, in the order decided. */
private class SelectionDecisions {
    private val nodeBySelection = LinkedHashMap<Latest, Int?>()

    /** Whether [selection] was decided either way. */
    fun isDecided(selection: Latest): Boolean = nodeBySelection.containsKey(selection)

    /** The node that [selection] leads to, or null when the selection finds no record or is not decided. */
    fun nodeOf(selection: Latest): Int? = nodeBySelection[selection]

    /** Records that [selection] leads to [node], or finds no record when [node] is null. */
    fun decide(selection: Latest, node: Int?) {
        nodeBySelection[selection] = node
    }

    /** Every decision so far, in the order decided. */
    fun all(): List<SelectionDecision> = nodeBySelection.map { (selection, node) -> SelectionDecision(selection, node) }

    /** Keeps exactly the decisions of [source], in its order. */
    fun replaceWith(source: SelectionDecisions) {
        nodeBySelection.clear()
        nodeBySelection.putAll(source.nodeBySelection)
    }

    fun copyFrom(source: SelectionDecisions) = nodeBySelection.putAll(source.nodeBySelection)
}

/** For an "at least" entry, the nodes that the entry's rule created. */
private class MadeNodes {
    private val nodesByEntrySeq = HashMap<Int, List<Int>>()

    /** The nodes that the rule of [entry] created, or null when the rule created none yet. */
    fun nodesMadeBy(entry: Entry): List<Int>? = nodesByEntrySeq[entry.seq]

    /** Records that the rule of [entry] created [nodes]. */
    fun record(entry: Entry, nodes: List<Int>) {
        nodesByEntrySeq[entry.seq] = nodes
    }

    fun copyFrom(source: MadeNodes) = nodesByEntrySeq.putAll(source.nodesByEntrySeq)
}

/** For each node that an entry's rule created, the entry. */
private class Creators {
    private val creatorByNode = HashMap<Int, Entry>()

    /** The entry whose rule created the node [node], or null when no entry did. */
    fun creatorOf(node: Int): Entry? = creatorByNode[node]

    /** Records that the rule of [entry] created the node [node]. */
    fun record(node: Int, entry: Entry) {
        creatorByNode[node] = entry
    }

    /** Moves each creator to the node that [liveNodeOf] gives for its node. Where two nodes now are one, the creator met first stays. */
    fun moveTo(liveNodeOf: (node: Int) -> Int) {
        for ((node, entry) in creatorByNode.entries.toList()) {
            creatorByNode.remove(node)
            creatorByNode.putIfAbsent(liveNodeOf(node), entry)
        }
    }

    fun copyFrom(source: Creators) = creatorByNode.putAll(source.creatorByNode)
}

/** For each node that a merge removed, the node that took its place. */
private class Merges {
    private val keptByRemoved = HashMap<Int, Int>()

    /** The node that stands for [node] now: the node itself, or the node that it was merged into, followed to the end. */
    fun liveNodeOf(node: Int): Int {
        var live = node
        while (true) live = keptByRemoved[live] ?: return live
    }

    /** Records that the node [removed] was merged into the node [kept]. */
    fun record(removed: Int, kept: Int) {
        keptByRemoved[removed] = kept
    }

    fun copyFrom(source: Merges) = keptByRemoved.putAll(source.keptByRemoved)
}

/** How many nodes were named with each description. */
private class NameCounts {
    private val countByDescription = HashMap<String, Int>()

    /** Counts one more node named with [description], and gives how many there are now, counting from 1. */
    fun countAnother(description: String): Int = countByDescription.merge(description, 1, Int::plus)!!

    fun copyFrom(source: NameCounts) = countByDescription.putAll(source.countByDescription)
}
