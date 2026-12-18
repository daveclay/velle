package conditionsolver.tableau

import conditionsolver.conditions.Always
import conditionsolver.conditions.And
import conditionsolver.conditions.AtLeast
import conditionsolver.conditions.AtMost
import conditionsolver.conditions.AllOf
import conditionsolver.conditions.Collection
import conditionsolver.conditions.Compare
import conditionsolver.conditions.CompareOp
import conditionsolver.conditions.Condition
import conditionsolver.conditions.ConditionPrinter
import conditionsolver.conditions.Conditions
import conditionsolver.conditions.Defined
import conditionsolver.conditions.DerivedHolds
import conditionsolver.conditions.Direction
import conditionsolver.conditions.Field
import conditionsolver.conditions.InRefinement
import conditionsolver.conditions.Latest
import conditionsolver.conditions.Literal
import conditionsolver.conditions.Arithmetic
import conditionsolver.conditions.DerivedValue
import conditionsolver.conditions.Element
import conditionsolver.conditions.Rewriter
import conditionsolver.conditions.Never
import conditionsolver.conditions.Not
import conditionsolver.conditions.Or
import conditionsolver.conditions.Placeholder
import conditionsolver.conditions.Present
import conditionsolver.conditions.RecordValue
import conditionsolver.conditions.Related
import conditionsolver.conditions.UnresolvedCondition
import conditionsolver.conditions.Value
import velle.VType
import conditionsolver.conditions.negate
import conditionsolver.conditions.foldLiterals
import conditionsolver.conditions.mayBeAbsent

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
internal fun holdsOneRecord(f: Field): Boolean = !f.derived && f.type !is VType.Coll && f.type.instanceShape() != null

/** Whether the field may be absent while it still leads to a record. */
internal fun isOptionalRecord(f: Field): Boolean = holdsOneRecord(f) && f.type is VType.Optional

/** For `Present(f)` or `Not(Present(f))` on an optional record field, the field and whether the field is present. */
internal fun presenceOf(c: Condition): Pair<Field, Boolean>? {
    val (inner, positive) = if (c is Not) c.inner to false else c to true
    val field = (inner as? Present)?.value as? Field ?: return null
    return if (isOptionalRecord(field)) field to positive else null
}

internal fun isAtom(c: Condition): Boolean = when (c) {
    is Compare, is Present, is InRefinement, is UnresolvedCondition -> true
    is Not -> c.inner is Compare || c.inner is Present || c.inner is InRefinement || c.inner is UnresolvedCondition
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
    private val labels = LinkedHashMap<Int, LinkedHashMap<Condition, Entry>>()

    /** The single-valued links: `(node, field)` leads to one node. */
    val edges = LinkedHashMap<Pair<Int, String>, Int>()

    /** The links of a collection field: `(owner, field, member)`. */
    val multi = LinkedHashSet<Triple<Int, String, Int>>()
    private val distinct = HashSet<Pair<Int, Int>>()

    /** For an optional record field of a node, `(node, field)`, whether the field is present. A missing key means no decision yet. */
    private val presence = HashMap<Pair<Int, String>, Boolean>()
    private val presenceEntry = HashMap<Pair<Int, String>, Entry>()

    /** The unit calls (see [UnitCalls]) whose defining fact this branch holds, written as the branch reads them. */
    val unitFacts = HashSet<Value>()

    /**
     * The selections (`latest(...)`) that the branch has decided. A selection is named by its collection and keys, with every record
     * in the collection written as a node, so two reads of the same selection over the same collection give the same key and lead to one
     * node: the selection is deterministic. The value is the node that the selection leads to, or null when the selection is absent
     * because the collection is empty.
     */
    private val latests = LinkedHashMap<Latest, Int?>()

    /** Whether [addStrictOrders] already ran on this branch (or on the branch that this one was copied from). */
    private var strictOrdersAdded = false

    /** For an "at least" entry, the nodes that the entry's rule created, so that the rule can carry on after a case split. */
    private val made = HashMap<Int, List<Int>>()

    /** The [Entry.seq] numbers of the entries whose expansion rule has already run. */
    private val done = HashSet<Int>()
    private val creator = HashMap<Int, Entry>()

    /** For a node that a merge removed, the node that took its place. */
    private val mergedInto = HashMap<Int, Int>()
    private val nameCounts = HashMap<String, Int>()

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

    /** The words of the parts of the spec's `or` choices that this branch took on the way, in order. See `Search.orChoice`. */
    var casePath: List<String> = emptyList()

    /** Whether this branch took a side of an `or` that the spec did not write (from a prohibition or a background fact). */
    var tookBackgroundChoice = false

    fun copy(): Branch {
        val c = Branch(conditions, nodeLimit, reading, prohibitions, bounds)
        c.nextId = nextId
        c.nextSeq = nextSeq
        c.nodes.putAll(nodes)
        for ((id, label) in labels) c.labels[id] = LinkedHashMap(label)
        c.edges.putAll(edges)
        c.multi.addAll(multi)
        c.distinct.addAll(distinct)
        c.presence.putAll(presence)
        c.made.putAll(made)
        c.presenceEntry.putAll(presenceEntry)
        c.latests.putAll(latests)
        c.strictOrdersAdded = strictOrdersAdded
        c.done.addAll(done)
        c.unitFacts.addAll(unitFacts)
        c.creator.putAll(creator)
        c.mergedInto.putAll(mergedInto)
        c.nameCounts.putAll(nameCounts)
        c.appliedProhibitions.addAll(appliedProhibitions)
        c.involved.addAll(involved)
        c.extraMembers = extraMembers
        c.lastExtraIndex = lastExtraIndex
        c.closing = closing
        c.casePath = casePath
        c.tookBackgroundChoice = tookBackgroundChoice
        return c
    }

    // ── Nodes and names ─────────────────────────────────────────────────────

    private fun find(id: Int): Int {
        var x = id
        while (true) x = mergedInto[x] ?: return x
    }

    fun placeholder(id: Int): Placeholder {
        val live = find(id)
        return Placeholder(live, nodes.getValue(live).shape)
    }

    fun nameOf(p: Placeholder): String = nodes.getValue(find(p.id)).name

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
            val seen = nameCounts.merge(described, 1, Int::plus)!!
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
        labels[id] = LinkedHashMap()
        if (by != null) creator[id] = by
        return id
    }

    fun say(c: Condition): String = ConditionPrinter.inline(c, ::nameOf)
    fun say(v: Value): String = ConditionPrinter.value(v, ::nameOf)

    // ── Links between nodes ─────────────────────────────────────────────────

    /**
     * The node that the field of [x] leads to, creating the node the first time the field is read. For an optional
     * field, the branch must already have decided whether the field is present: otherwise this function throws
     * [NeedsPresence]. When the field is decided to be absent, the function returns null.
     */
    fun followCreate(x: Placeholder, f: Field): Placeholder? {
        val key = find(x.id) to f.name
        edges[key]?.let { return placeholder(it) }
        if (f.type is VType.Optional) {
            when (presence[key]) {
                null -> throw NeedsPresence(f)
                false -> return null // The field is absent, so there is no record to name. The path stays as a field.
                true -> {}
            }
        }
        val shape = baseShape(f.type.instanceShape()!!)
        val z = newNode(shape, "${nameOf(x)}.${f.name}", null, ordinal = false)
        edges[key] = z
        return placeholder(z)
    }

    private fun followExisting(x: Placeholder, f: Field): Placeholder? = edges[find(x.id) to f.name]?.let { placeholder(it) }

    /** Puts every record that is read through a field into its canonical node. New nodes are made only when [create] is true. */
    fun canonical(c: Condition, create: Boolean): Condition =
        Grounder(follow = if (create) ::followCreate else ::followExisting, select = if (create) ::selectCreate else ::selectExisting).condition(c)

    fun canonicalValue(v: Value, create: Boolean): Value =
        Grounder(follow = if (create) ::followCreate else ::followExisting, select = if (create) ::selectCreate else ::selectExisting).value(v)

    // ── Selections ──────────────────────────────────────────────────────────

    /** The record that a decided selection leads to, the selection itself when the selection is absent, and a request for a decision otherwise. */
    private fun selectCreate(l: Latest): Value {
        if (l !in latests) throw NeedsPresence(l)
        return selectExisting(l)
    }

    private fun selectExisting(l: Latest): Value = latests[l]?.let { RecordValue(placeholder(it)) } ?: l

    /** Whether the branch decided that the selection is absent, which means that the collection that it selects from is empty. */
    private fun isAbsentSelection(v: Value): Boolean = v is Latest && latests.containsKey(v) && latests[v] == null

    /** Every selection that the branch decided to be present, with the node that the selection leads to. */
    fun selectedNodes(): List<Pair<Latest, Int>> = latests.mapNotNull { (l, n) -> n?.let { l to find(it) } }

    /** The test that [y] comes after (for a first selection, before) [node] in the first ordering key, or null when the selection has no key. */
    private fun beats(l: Latest, a: Value, b: Value, key: Int, strict: Boolean): Condition {
        val info = conditions.model.membersOf(l.collection.elementShape).getValue(l.keys[key])
        fun read(of: Value) = Field(of, info.owner, l.keys[key], info.type, info.derived != null)
        val op = if (strict) (if (l.greatest) CompareOp.GT else CompareOp.LT) else CompareOp.EQ
        return conditions.expanded(Compare(op, read(a), read(b)))
    }

    /** What the selection must meet when it leads to [node]: no member of the collection has a greater first key, and the ties are broken by the later keys. */
    private fun nobodyBeats(l: Latest, node: Int): Condition? {
        if (l.keys.isEmpty()) return null
        val shape = l.collection.elementShape
        val candidate = RecordValue(Element(0, shape))
        val chosen = RecordValue(placeholder(node))
        val ranked = l.keys.indices.map { i ->
            conditionsolver.conditions.and(
                (0 until i).map { beats(l, candidate, chosen, it, strict = false) } + beats(l, candidate, chosen, i, strict = true),
            )
        }
        val better = conditionsolver.conditions.or(ranked)
        val where = conditionsolver.conditions.and(listOfNotNull(l.collection.where, better))
        return AtMost(0, Collection(l.collection.source, shape, where))
    }

    /**
     * Records that the selection leads to a record ([present]) or to none. A selection that leads to none needs an empty collection. A
     * selection that leads to a record gets a node that is a member of the collection, meets the filter of the collection, and is not beaten
     * by any member of the collection. The node is the one node for every read of the same selection.
     */
    private fun decideSelection(l: Latest, present: Boolean) {
        latests[l]?.let { if (!present) throw clash("The ${l.collection.elementShape} selection must find no record, but a record was already chosen for it.") }
        if (l in latests && latests[l] == null && present) throw clash("The ${l.collection.elementShape} selection must find a record, but the collection was already decided to be empty.")
        if (l in latests) return
        if (!present) {
            latests[l] = null
            add(0, AtMost(0, l.collection), "a case split: the selection of a ${l.collection.elementShape} finds no record", emptyList())
            return
        }
        val coll = resolveSource(l.collection, create = true)
            ?: throw clash("The ${l.collection.elementShape} selection must find a record, but the collection belongs to a record that is absent.")
        val owner = ((coll.source as? Related)?.from as? RecordValue)?.record as? Placeholder
        val node = newNode(coll.elementShape, "${if (l.greatest) "latest" else "first"} ${coll.elementShape}" + (owner?.let { " of ${nameOf(it)}" } ?: ""), null)
        link(coll, node)
        latests[l] = node
        instantiate(coll, node)?.let { add(node, it, "the selection of a ${coll.elementShape} meets the filter of the collection", emptyList()) }
        nobodyBeats(l, node)?.let { add(node, it, "no ${coll.elementShape} comes after the selected one", emptyList()) }
    }

    /**
     * Adds, for every selected node and every other member of the collection that meets the filter, the fact that the member is strictly behind the selected
     * node in the first key. The reasoner allows a tie, since the Reference does not say which tied record wins, but an example with a tie cannot be
     * decided by the evaluator, so the example builder asks for the strict order. A fact that clashes is left out.
     */
    fun addStrictOrders() {
        strictOrdersAdded = true
        for ((l, node) in selectedNodes()) {
            if (l.keys.isEmpty()) continue
            val coll = resolveSource(l.collection, create = false) ?: continue
            for (y in members(coll)) {
                if (find(y) == find(node) || !meets(coll, y)) continue
                val behind = beats(l, RecordValue(placeholder(node)), RecordValue(placeholder(y)), 0, strict = true)
                try { add(y, behind, "the example keeps the selection apart from the other records", emptyList()) } catch (c: Clash) { }
            }
        }
    }

    /** Whether some selected node has another member of its collection that is not yet strictly behind it. */
    fun hasLooseOrder(): Boolean = !strictOrdersAdded && selectedNodes().any { (l, node) ->
        l.keys.isNotEmpty() && resolveSource(l.collection, create = false)?.let { coll ->
            members(coll).any { y ->
                find(y) != find(node) && meets(coll, y) &&
                    !holds(y, beats(l, RecordValue(placeholder(node)), RecordValue(placeholder(y)), 0, strict = true))
            }
        } == true
    }

    /**
     * The collection with its source read as a node, or null when the source cannot be read as a node. The
     * `from` of the collection may be a path such as `this.invoice`, which is turned into the node that the path leads to.
     */
    fun resolveSource(coll: Collection, create: Boolean): Collection? = when (val s = coll.source) {
        is AllOf -> coll
        is Related -> {
            val from = canonicalValue(s.from, create)
            if ((from as? RecordValue)?.record is Placeholder) coll.copy(source = Related(from, s.relationship)) else null
        }
        else -> null
    }

    /** Whether the label shows that node [y] meets the `where` of [coll]. */
    fun meets(coll: Collection, y: Int): Boolean = instantiate(coll, y)?.let { holds(y, it) } ?: true

    fun groundValue(v: Value, subject: Placeholder): Value = Grounder(subject = subject).value(v)

    fun ground(c: Condition, subject: Placeholder): Condition =
        Grounder(subject = subject).condition(c)

    /** The condition that [coll] puts on [y], with [y] in place of the element. Null when the collection has no `where`. */
    fun instantiate(coll: Collection, y: Int): Condition? =
        Grounder(bound = placeholder(y), follow = ::followExisting).whereOf(coll)?.let { canonical(it, create = false) }

    fun madeFor(e: Entry): List<Int>? = made[e.seq]?.map { find(it) }?.distinct()
    fun recordMade(e: Entry, ids: List<Int>) { made[e.seq] = ids }

    fun markDone(e: Entry) { done.add(e.seq) }
    fun isDone(e: Entry) = e.seq in done
    fun creatorOf(id: Int): Entry? = creator[find(id)]

    fun markDistinct(a: Int, b: Int) { distinct.add(pair(find(a), find(b))) }
    private fun pair(a: Int, b: Int) = if (a <= b) a to b else b to a
    fun isDistinct(a: Int, b: Int) = pair(find(a), find(b)) in distinct

    /** Whether some [k] of the nodes are known to be different from each other, pair by pair. */
    fun hasDistinctSet(ids: List<Int>, k: Int): Boolean {
        fun pick(from: Int, chosen: List<Int>): Boolean {
            if (chosen.size == k) return true
            for (i in from until ids.size) {
                if (chosen.all { isDistinct(it, ids[i]) } && pick(i + 1, chosen + ids[i])) return true
            }
            return false
        }
        return k <= 0 || pick(0, emptyList())
    }

    /** The nodes that are in [coll] right now. */
    fun members(coll: Collection): List<Int> {
        val shape = coll.elementShape
        return when (val s = coll.source) {
            is AllOf -> nodes.values.filter { holdsRecordsOf(it.shape, s.shape) }.map { it.id }
            is Related -> {
                val x = find(((s.from as RecordValue).record as Placeholder).id)
                val rel = s.relationship
                val found = when {
                    rel.direction == Direction.BACKWARD && !rel.many ->
                        edges.filter { (k, t) -> k.second == rel.field && find(t) == x }.map { it.key.first }
                    rel.direction == Direction.BACKWARD ->
                        multi.filter { it.second == rel.field && find(it.third) == x }.map { it.first }
                    else -> multi.filter { find(it.first) == x && it.second == rel.field }.map { it.third }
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
    private fun unionClash(home: Int, e: Entry): Clash? {
        val node = nodes[home] ?: return null
        val operands = unionOperands(node.shape)
        if (operands.isEmpty()) return null
        fun test(c: Condition): Pair<Boolean, String>? {
            val (inner, positive) = if (c is Not) c.inner to false else c to true
            val t = inner as? InRefinement ?: return null
            val owner = (t.record as? RecordValue)?.record as? Placeholder ?: return null
            if (find(owner.id) != home || t.name !in operands) return null
            return positive to t.name
        }
        val (positive, name) = test(e.cond) ?: return null
        val others = labels.getValue(home).values.mapNotNull { other -> test(other.cond)?.let { it to other } }
        if (positive) {
            val clashing = others.firstOrNull { (t, _) -> t.first && t.second != name } ?: return null
            return Clash(listOf("${nodes.getValue(home).name} must be ${article(name)} $name${tail(e)}, and must be ${article(clashing.first.second)} ${clashing.first.second}${tail(clashing.second)}, but a record of ${node.shape} has exactly one of the shapes."))
        }
        val ruledOut = operands.filter { it != name }.all { o -> others.any { (t, _) -> !t.first && t.second == o } }
        if (!ruledOut) return null
        return Clash(listOf("${nodes.getValue(home).name} must be none of the shapes ${operands.joinToString(", ")}${tail(e)}, but a record of ${node.shape} has one of them."))
    }

    /** Puts the new node [y] into [coll]. */
    fun link(coll: Collection, y: Int) {
        val s = coll.source as? Related ?: return
        val x = find(((s.from as RecordValue).record as Placeholder).id)
        val rel = s.relationship
        when {
            rel.direction == Direction.BACKWARD && !rel.many -> edges[y to rel.field] = x
            rel.direction == Direction.BACKWARD -> multi.add(Triple(y, rel.field, x))
            else -> multi.add(Triple(x, rel.field, y))
        }
    }

    // ── Labels ──────────────────────────────────────────────────────────────

    /** The placeholder that [c] is mostly about, which decides the label that holds [c]. Null when no node is named. */
    private fun homePlaceholder(c: Condition): Placeholder? = when (c) {
        is Defined -> firstPlaceholder(c.record)
        is DerivedHolds -> firstPlaceholder(c.field)
        is Not -> if (c.inner is Defined || c.inner is DerivedHolds) homePlaceholder(c.inner) else firstPlaceholder(c)
        is AtLeast -> (c.collection.source as? Related)?.let { firstPlaceholder(it.from) }
        is AtMost -> (c.collection.source as? Related)?.let { firstPlaceholder(it.from) }
        is And, is Or -> null
        // A derived value is the same value as its definition, so the comparison is kept with the records that the definition reads.
        is Compare -> firstPlaceholder(Compare(c.op, plain(c.left), plain(c.right)))
        else -> firstPlaceholder(c)
    }

    private fun homeOf(c: Condition, fallback: Int): Int = homePlaceholder(c)?.let { find(it.id) } ?: fallback

    /**
     * Adds [cond] to the label of [at], or to the label of the node that the condition is about, and records where
     * the condition came from. Returns true when the label changed. Throws [Clash] when the new condition cannot
     * hold together with a condition that is already there.
     */
    fun add(at: Int, cond: Condition, rule: String, causes: List<Entry>, part: Int? = null): Boolean {
        selectionTest(cond)?.let { (selection, wanted) ->
            val key = Grounder(follow = ::followCreate).value(selection) as Latest
            if (!hasFreeElement(key)) {
                val node = latests[key]
                val known = key in latests
                when {
                    !known -> { decideSelection(key, wanted); return true }
                    (node != null) == wanted -> return false
                    else -> throw Clash(listOf("${say(key)} must ${if (wanted) "find a record" else "find no record"}${tail(Entry(-1, Always, rule, causes, part))}, but the selection was decided the other way."))
                }
            }
        }
        val presence = presenceOf(cond)
        var c = when {
            // Only the owner of the field is read here: the field itself is the question, not a record to name.
            presence != null -> presence.first.copy(of = canonicalValue(presence.first.of, create = true)).let {
                if (presence.second) Present(it) else Not(Present(it))
            }
            isAtom(cond) -> canonical(cond, create = true)
            else -> canonical(cond, create = false)
        }
        // A requirement to be in a refinement clashes for an absent record. A requirement not to be in one is met under
        // reading 1 and clashes under reading 2.
        if (c is InRefinement && isAbsentRecord(c.record)) throw absentClash("must be ${article(c.name)} ${c.name}", c.record, causes, rule, part)
        if (c is Not && c.inner is InRefinement && isAbsentRecord(c.inner.record)) {
            if (failsEitherWay) throw absentClash("must not be ${article(c.inner.name)} ${c.inner.name}", c.inner.record, causes, rule, part)
            return false
        }
        if (c is Not && !isAtom(c) && c.inner !is Defined && c.inner !is DerivedHolds) c = negate(c.inner)
        if (c == Always) return false
        // A comparison of two written values is true or false whatever the records hold.
        literalVerdict(c)?.let { holds ->
            if (holds) return false
            throw Clash(listOf("${say(c)} must hold${tail(Entry(-1, Always, rule, causes, part))}, but the two written values that the comparison reads give a false answer whatever the records hold."))
        }
        // A value is equal to itself, present or absent, and is never different from itself.
        (c as? Compare)?.let { if (it.left == it.right) { if (it.op == CompareOp.EQ) return false; if (it.op == CompareOp.NE) throw Clash(listOf("${say(c)} must hold${tail(Entry(-1, Always, rule, causes, part))}, but a value is never different from itself.")) } }
        ((c as? Not)?.inner as? Compare)?.let { if (it.left == it.right && it.op == CompareOp.EQ) throw Clash(listOf("${say(c)} must hold${tail(Entry(-1, Always, rule, causes, part))}, but a value is never different from itself.")) }
        absentVerdict(c)?.let { holds ->
            if (holds) return false
            throw Clash(listOf("${say(c)} must hold${tail(Entry(-1, Always, rule, causes, part))}, but a value that it reads is absent because a selection finds no record, and a test like that cannot hold on an absent value."))
        }
        return insert(find(at), Entry(nextSeq++, c, rule, causes, part))
    }

    /** Whether a comparison of two literals, or the negation of one, holds. Null means that the condition is not such a comparison, or that the literals do not decide the answer. */
    private fun literalVerdict(c: Condition): Boolean? {
        val negated = c is Not
        val compare = (if (c is Not) c.inner else c) as? Compare ?: return null
        val holds = foldLiterals(Compare(compare.op, plain(compare.left), plain(compare.right))) ?: return null
        return holds != negated
    }

    /** The words that a field of an enumerated type may hold, or null when the type is not an enumeration. */
    fun wordsOf(type: VType): List<String>? {
        val inner = if (type is VType.Optional) type.inner else type
        return (inner as? VType.Ext)?.let { conditions.model.enums[it.qualifiedName.substringAfter('.')]?.words }
    }

    /** For `x is some` or `x is none` about a selection, the selection and whether the test says that the selection finds a record. */
    private fun selectionTest(c: Condition): Pair<Latest, Boolean>? {
        val (inner, positive) = if (c is Not) c.inner to false else c to true
        val l = (inner as? Present)?.value as? Latest ?: return null
        return l to positive
    }

    /** Whether the value is absent for certain, because the value is read from a selection that finds no record. */
    private fun readsAbsentSelection(v: Value): Boolean = when (v) {
        is Field -> readsAbsentSelection(v.of)
        is Latest -> isAbsentSelection(v)
        is Arithmetic -> readsAbsentSelection(v.left) || readsAbsentSelection(v.right)
        is DerivedValue -> readsAbsentSelection(v.field)
        else -> false
    }

    /**
     * Whether an atom that reads an absent selection holds, by the rules of Velle's two-valued logic: an ordered comparison with an absent
     * side fails, `==` holds only when both sides are absent, and `!=` holds exactly when `==` does not. Null means that the atom does not
     * read an absent selection, or that the answer depends on a value that may be absent.
     */
    private fun absentVerdict(c: Condition): Boolean? {
        val negated = c is Not
        val atom = if (c is Not) c.inner else c
        val verdict: Boolean? = when (atom) {
            is Present -> if (readsAbsentSelection(atom.value)) false else null
            is Compare -> {
                val l = readsAbsentSelection(atom.left)
                val r = readsAbsentSelection(atom.right)
                when {
                    !l && !r -> null
                    atom.op != CompareOp.EQ && atom.op != CompareOp.NE -> false
                    (l && r) -> atom.op == CompareOp.EQ
                    (if (l) mayBeAbsent(atom.right) else mayBeAbsent(atom.left)) -> null
                    else -> atom.op == CompareOp.NE
                }
            }
            else -> null
        }
        return if (verdict == null) null else verdict != negated
    }

    private fun insert(at: Int, e: Entry): Boolean {
        if (e.cond == Never) throw Clash(listOf("A condition that can never hold is required${tail(e)}."))
        val home = homeOf(e.cond, at)
        val label = labels.getValue(home)
        if (e.cond in label) return false
        unionClash(home, e)?.let { throw it }
        if (isAtom(e.cond)) for (other in label.values) clashBetween(other, e)?.let { throw it }
        presenceOf(e.cond)?.let { (f, present) ->
            val owner = (f.of as? RecordValue)?.record as? Placeholder ?: return@let
            val key = find(owner.id) to f.name
            if (!present && edges.containsKey(key)) {
                throw Clash(listOf("${say(f)} must be absent${tail(e)}, but a record is linked through the field."))
            }
            presence[key] = present
            presenceEntry[key] = e
        }
        label[e.cond] = e
        return true
    }

    /** Every entry of every label, in the order that the entries were added, together with the node that holds the entry. */
    fun entries(): List<Pair<Int, Entry>> =
        labels.flatMap { (id, label) -> label.values.map { id to it } }.sortedBy { it.second.seq }

    fun atomsOf(id: Int): List<Condition> = labels.getValue(id).values.map { it.cond }.filter { isAtom(it) }

    /** Whether the label shows that [cond] holds. A conjunction holds when all of its parts hold. */
    fun holds(at: Int, cond: Condition): Boolean = when (cond) {
        Always -> true
        is And -> cond.parts.all { holds(at, it) }
        // A value is equal to itself, so the label never needs to hold the fact.
        is Compare -> (cond.op == CompareOp.EQ && cond.left == cond.right) || labels[homeOf(cond, find(at))]?.containsKey(cond) == true
        else -> labels[homeOf(cond, find(at))]?.containsKey(cond) == true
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
            for (p in prohibitions.appliesTo(conditions.model, nodes.getValue(id).shape)) {
                val key = id to p.index
                if (key in appliedProhibitions) continue
                add(id, ground(p.lowered, placeholder(id)), "${p.noun} ${p.label}", emptyList())
                appliedProhibitions.add(key)
                changed = true
            }
        }
        return changed
    }

    // ── Closing ─────────────────────────────────────────────────────────────

    /** Whether an optional record field was decided to be present, and no node has been made for the record that the field holds. */
    fun hasUnmaterializedPresence(): Boolean =
        presence.any { (key, present) -> present && !edges.containsKey(key) && find(key.first) == key.first }

    /** Makes a node for every optional record field that was decided to be present and has no node yet. */
    fun materializePresence() {
        for ((key, present) in presence.entries.toList()) {
            if (!present || edges.containsKey(key)) continue
            val field = (presenceEntry[key]?.cond as? Present)?.value as? Field ?: continue
            val owner = (field.of as? RecordValue)?.record as? Placeholder ?: continue
            followCreate(placeholder(owner.id), field)
        }
    }

    /** Adds a new node of the element shape of [coll] to the collection, as the closing step does when the sketch has too few members. */
    fun addMember(coll: Collection): Int {
        val owner = ((coll.source as? Related)?.from as? RecordValue)?.record as? Placeholder
        val described = if (owner != null) "${coll.elementShape} of ${nameOf(owner)}" else coll.elementShape
        val y = newNode(coll.elementShape, described, null)
        link(coll, y)
        extraMembers++
        return y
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
    fun isAbsentRecord(v: Value): Boolean = (v is Field && holdsOneRecord(v) && isDecidedAbsent(v)) || isAbsentSelection(v)

    /**
     * Whether the branch decided that the record field [f] is absent: the innermost link on the path of [f], which is the link read from a
     * node, was decided absent, so every longer path through the link is absent as well. A path that is not read from a node, a link that
     * the branch decided to be present, and a link that the branch has not decided all give false.
     */
    fun isDecidedAbsent(f: Field): Boolean {
        val link = absentFieldOf(f) ?: return false
        val owner = (link.of as RecordValue).record as? Placeholder ?: return false
        return presence[find(owner.id) to link.name] == false
    }

    /** The innermost optional field on the path of an absent record, which is the field that was decided to be absent. */
    private fun absentFieldOf(v: Value): Field? {
        var cur: Value = v
        while (cur is Field) {
            if (cur.of is RecordValue) return cur
            cur = cur.of
        }
        return null
    }

    /** Whether the tableau follows reading 2, under which a membership test on an absent record fails whichever way the test is written. */
    val failsEitherWay: Boolean get() = reading == AbsentMembership.FAILS_EITHER_WAY

    /** The clash that arises when the requirement [wants], about the absent record [record], cannot be met. */
    fun absentClash(wants: String, record: Value, e: Entry): Clash = absentClash(wants, record, e.causes, e.rule, e.part, e)

    private fun absentClash(wants: String, record: Value, causes: List<Entry>, rule: String, part: Int?, entry: Entry? = null): Clash {
        val source = entry ?: Entry(-1, Always, rule, causes, part)
        val field = absentFieldOf(record)
        val owner = (field?.of as? RecordValue)?.record as? Placeholder
        val reason = owner?.let { presenceEntry[find(it.id) to field.name] }
        val why = reason?.let { tail(it) }.orEmpty().ifEmpty { " in this case" }
        val subject = say(record)
        val membership = wants.startsWith("must be ") || wants.startsWith("must not be ") || wants.startsWith("must have the property") || wants.startsWith("must not have the property")
        val readingNote = if (failsEitherWay && membership) ", and under reading 2 a membership test on an absent record fails either way" else ""
        return Clash(listOf("$subject $wants${tail(source)}, but ${field?.let { say(it) } ?: subject} is absent$why$readingNote."))
    }

    /** Records that the optional field [f] is present or absent, as one case of a split. */
    fun decide(subject: Value, present: Boolean) {
        if (subject is Latest) { decideSelection(subject, present); return }
        val f = subject as Field
        val owner = (f.of as RecordValue).record as Placeholder
        val word = if (present) "present" else "absent"
        add(owner.id, if (present) Present(f) else Not(Present(f)), "a case split: ${say(f)} is $word", emptyList())
    }

    /** Whether the source of [coll] is a record that is absent, so that the collection holds nothing. */
    fun isAbsentSource(coll: Collection): Boolean =
        (coll.source as? Related)?.let { isAbsentRecord(canonicalValue(it.from, create = false)) } == true

    // ── Clashes ─────────────────────────────────────────────────────────────

    /** A derived value is the same value as its definition, so the two are compared as one. */
    private fun plain(v: Value): Value = plainValue(v)

    private fun orient(c0: Compare): Compare {
        val c = Compare(c0.op, plain(c0.left), plain(c0.right))
        return if (c.left is Literal && c.right !is Literal) Compare(c.op.mirrored(), c.right, c.left) else c
    }

    private fun clashBetween(x: Entry, y: Entry): Clash? {
        val a = x.cond
        val b = y.cond
        if (a is Not && a.inner == b) return opposite(y, x)
        if (b is Not && b.inner == a) return opposite(x, y)
        if (a is Compare && b is Compare) {
            val p = orient(a)
            val q = orient(b)
            val sameSides = p.left == q.left && p.right == q.right
            if (sameSides && q.op == p.op.negated()) {
                return Clash(listOf("${say(a)} must hold${tail(x)}, and ${say(b)} must hold${tail(y)}, but the two cannot both be true."), listOf(x, y))
            }
            if (p.op == CompareOp.EQ && q.op == CompareOp.EQ && p.left == q.left &&
                p.right is Literal && q.right is Literal && differ(p.right, q.right)
            ) {
                return Clash(listOf("${say(a)} must hold${tail(x)}, and ${say(b)} must hold${tail(y)}, but one value cannot be both."), listOf(x, y))
            }
        }
        return null
    }

    /**
     * Whether two literals are certainly different values. Numbers are compared by value, so `5` and `5.0` are the same;
     * only literals of the same plain kind (text, boolean, or number) can be told apart this way.
     */
    private fun differ(a: Literal, b: Literal): Boolean {
        val numeric = setOf("integer", "decimal")
        return when {
            a.kind in numeric && b.kind in numeric ->
                runCatching { java.math.BigDecimal(a.text).compareTo(java.math.BigDecimal(b.text)) != 0 }.getOrDefault(false)
            a.kind == b.kind && a.kind in setOf("text", "boolean") -> a.text != b.text
            else -> false
        }
    }

    /** A clash between a condition [pos] and a requirement [neg] that the condition must not hold. */
    private fun opposite(pos: Entry, neg: Entry): Clash {
        val p = pos.cond
        if (p is InRefinement) {
            return Clash(listOf("${say(p.record)} must be ${article(p.name)} ${p.name}${tail(pos)}, and must not be one${tail(neg)}."))
        }
        return Clash(listOf("${say(p)} must hold${tail(pos)}, and ${say(neg.cond)} must hold${tail(neg)}, but the two cannot both be true."), listOf(pos, neg))
    }

    /** Records that the entry [e] came from a prohibition, directly or through the entries that it grew from. */
    fun noteInvolved(e: Entry) {
        fun walk(x: Entry) {
            if (x.rule.startsWith("prohibition ")) involved.add(x.rule.removePrefix("prohibition ").substringBefore(':').toInt())
            x.causes.forEach { walk(it) }
        }
        walk(e)
    }

    /** The words that say which original parts an entry comes from, and which definitions the entry passed through. */
    fun tail(e: Entry): String {
        val parts = sortedSetOf<Int>()
        val through = LinkedHashSet<String>()
        val prohibited = LinkedHashSet<String>()
        fun walk(x: Entry) {
            x.part?.let { parts.add(it) }
            if (x.rule.startsWith("the definition of") || x.rule.startsWith("the negation of the definition of")) through.add(x.rule)
            if (x.rule.startsWith("prohibition ")) prohibited.add("the $PROHIBITION_WORD ${x.rule.removePrefix("prohibition ")}")
            x.causes.forEach { walk(it) }
        }
        walk(e)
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
    fun sameIdentity(a: String, b: String): Boolean = compatible(a, b)

    private fun compatible(a: String, b: String): Boolean {
        if (a == b) return true
        val known = conditions.model.let { m -> { n: String -> n in m.shapes || n in m.refinements } }
        if (!known(a) || !known(b)) return true
        return conditions.model.basesOf(a).intersect(conditions.model.basesOf(b)).isNotEmpty()
    }

    private fun union(x: Int, y: Int) {
        var a = find(x)
        var b = find(y)
        if (a == b) return
        if (!compatible(nodes.getValue(a).shape, nodes.getValue(b).shape)) {
            throw clash("${nodes.getValue(a).name} and ${nodes.getValue(b).name} would have to be the same record, but they are records of different shapes.")
        }
        if (distinct.any { (p, q) -> pair(find(p), find(q)) == pair(a, b) }) {
            throw clash("${nodes.getValue(a).name} and ${nodes.getValue(b).name} would have to be the same record, but they are known to be different records.")
        }
        if (a > b) { val t = a; a = b; b = t }
        mergedInto[b] = a
    }

    /**
     * Treats the nodes [a] and [b] as one record. Every link that led to either node now leads to the merged node,
     * the labels are joined, and two links of the same field that now start at one node force their targets to merge too.
     */
    fun merge(a: Int, b: Int) {
        union(a, b)
        do {
            var again = false
            val fresh = LinkedHashMap<Pair<Int, String>, Int>()
            for ((k, t) in edges) {
                val key = find(k.first) to k.second
                val old = fresh[key]
                if (old == null) fresh[key] = find(t)
                else if (find(old) != find(t)) { union(old, t); again = true }
            }
            edges.clear()
            edges.putAll(fresh)
            // Two selections that are the same selection once the records are merged lead to one node.
            val renamer0 = Renamer { placeholder(it.id) }
            val moved = LinkedHashMap<Latest, Int?>()
            for ((k, node) in latests) {
                val key = renamer0.value(k) as Latest
                val target = node?.let { find(it) }
                if (key !in moved) { moved[key] = target; continue }
                val old = moved.getValue(key)
                if ((old == null) != (target == null)) throw clash("The same selection of a ${key.collection.elementShape} would have to find a record and find no record.")
                if (old != null && find(old) != find(target!!)) { union(old, target); again = true }
            }
            latests.clear()
            latests.putAll(moved)
        } while (again)
        for (k in edges.keys.toList()) edges[k] = find(edges.getValue(k))
        val movedMulti = multi.map { Triple(find(it.first), it.second, find(it.third)) }
        multi.clear(); multi.addAll(movedMulti)
        val movedDistinct = distinct.map { pair(find(it.first), find(it.second)) }
        if (movedDistinct.any { it.first == it.second }) throw clash("Two records that must be different would be merged into one.")
        distinct.clear(); distinct.addAll(movedDistinct)
        for ((id, e) in creator.entries.toList()) { creator.remove(id); creator.putIfAbsent(find(id), e) }

        val old = entries()
        presence.clear()
        presenceEntry.clear()
        nodes.keys.removeAll { find(it) != it }
        labels.keys.removeAll { find(it) != it }
        for (label in labels.values) label.clear()
        val movedProhibitions = appliedProhibitions.map { find(it.first) to it.second }
        appliedProhibitions.clear(); appliedProhibitions.addAll(movedProhibitions)
        val renamer = Renamer { placeholder(it.id) }
        for ((node, e) in old) {
            val renamed = renamer.condition(e.cond)
            insert(find(node), if (renamed == e.cond) e else Entry(e.seq, renamed, e.rule, e.causes, e.part))
        }
    }

    // ── The result ──────────────────────────────────────────────────────────

    fun sketch(): Sketch {
        val nodeList = nodes.values.map { n -> SketchNode(n.name, n.shape, atomsOf(n.id).map { say(it) }) }
        val edgeList = edges.map { (k, t) -> SketchEdge(nodes.getValue(k.first).name, k.second, nodes.getValue(t).name, false) } +
            multi.map { SketchEdge(nodes.getValue(it.first).name, it.second, nodes.getValue(it.third).name, true) }
        return Sketch(nodeList, edgeList)
    }
}
