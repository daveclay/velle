package conditionsolver.tableau

import conditionsolver.conditions.Call
import conditionsolver.conditions.Compare
import conditionsolver.conditions.CompareOp
import conditionsolver.conditions.Field
import conditionsolver.conditions.Condition
import conditionsolver.conditions.Literal
import conditionsolver.conditions.Not
import conditionsolver.conditions.Placeholder
import conditionsolver.conditions.RecordValue
import conditionsolver.conditions.Value
import velle.VType

/*
 * Exact reasoning about equality between values that have no order: texts, the words of an enumerated type, booleans, and records.
 *
 * The linear reasoning (see ValueAnalysis.kt) reads numbers, dates, and durations. A comparison of two texts says nothing to
 * the linear reasoning, so this file reads the comparisons that the linear reasoning leaves alone. Each value that such a
 * comparison names is a term: a stored field, or a literal written in the condition. The branch holds the comparisons as
 * equalities and disequalities between terms. The equalities join terms into classes (a union-find), and a clash is one of:
 *
 * - one class holds two different literals;
 * - a disequality joins two terms of one class;
 * - a class holds a literal that is not one of the words of its enumerated type;
 * - the classes that must differ need more different words than the type has (the two booleans, or the few words of an enumeration).
 *
 * When no clash exists, the reasoning also picks one value for every class that has a literal or only a few possible words,
 * so that the example builder can write an example that meets every comparison.
 *
 * A record is compared by identity: `a == b` says that two references lead to one record. A term of this kind is a node of the
 * branch (a record that is certainly there) or a field that still holds a record after the branch was written about nodes. The
 * second kind is a term only when the branch recorded that an optional link on the path of the field is absent (see
 * [Branch.isDecidedAbsent]), and then the term is an absent record. A leftover field whose link the branch decided to be present,
 * or has not decided, is not a term: the reasoning does not guess that the field is absent, so a comparison that names such a field
 * is not read exactly. The reasoning follows the same two-valued rule as for texts: `==` holds between two absent values and fails
 * between an absent value and a record, and `!=` holds exactly when `==` does not. Because every record term is either a node or
 * decided absent, the comparisons of records that this reasoning reads are always read exactly.
 * The clashes of the first list apply to records as well, and there are three more:
 *
 * - a class holds a record and an absent value;
 * - a class holds two nodes whose shapes cannot describe one record (two shapes that share no base shape);
 * - a `!=` joins two absent values.
 *
 * No set of records is closed, so the reasoning never says that there are too few records. Two nodes in one class are one record,
 * and the search merges them (see [sameRecordNodes]), so a field that is read through either node is one value.
 */

/** The families of value that a comparison cannot mix: a boolean is never equal to a text, and a record is never equal to either. */
private enum class TermKind { BOOLEAN, TEXTUAL, RECORD }

/**
 * The two nodes that the condition [c] says are one record, which is `a == b` or `not (a != b)` about two nodes, or null.
 * Both sides are nodes and so certainly present, which makes the negation of `!=` exactly `==`.
 */
internal fun sameRecordNodes(c: Condition): Pair<Placeholder, Placeholder>? {
    val (compare, negated) = if (c is Not) (c.inner as? Compare) to true else (c as? Compare) to false
    compare ?: return null
    val equal = if (negated) compare.op == CompareOp.NE else compare.op == CompareOp.EQ
    if (!equal) return null
    val x = (compare.left as? RecordValue)?.record as? Placeholder ?: return null
    val y = (compare.right as? RecordValue)?.record as? Placeholder ?: return null
    return if (x.id != y.id) x to y else null
}

/** The reason that a set of comparisons cannot hold together, kept apart from the sentence so that the set can be made smaller first. */
private sealed interface Conflict {
    val facts: List<EqualityFact>

    /** The text tests that the reason rests on, besides the equalities in [facts]. */
    val tests: List<Entry> get() = emptyList()

    /** Two different literals would be the same value. */
    class Literals(override val facts: List<EqualityFact>, val a: Value, val b: Value) : Conflict

    /** A disequality joins two terms that the equalities make the same value. */
    class Same(override val facts: List<EqualityFact>, val a: Value, val b: Value) : Conflict

    /** A literal that is not a word of the enumerated type of a field. */
    class NotAWord(override val facts: List<EqualityFact>, val literal: Value, val words: List<String>) : Conflict

    /** More classes must differ from each other than the type has words. */
    class TooFewWords(override val facts: List<EqualityFact>, val words: List<String>, val boolean: Boolean) : Conflict

    /** The pieces that one text must have or must not have clash (see TextRequirements.kt). */
    class Pieces(override val facts: List<EqualityFact>, override val tests: List<Entry>, val reason: String) : Conflict

    /** The equalities make a record and an absent value the same value. */
    class PresentAndAbsent(override val facts: List<EqualityFact>, val record: Value, val absent: Value) : Conflict

    /** The equalities make two records of shapes that cannot describe one record the same record. */
    class Shapes(override val facts: List<EqualityFact>, val a: Value, val b: Value) : Conflict

    /** A `!=` joins two values that are both absent, and two absent values are equal. */
    class BothAbsent(override val facts: List<EqualityFact>, val a: Value, val b: Value) : Conflict
}

/**
 * One comparison of the branch between two terms. A disequality is [hard] when both sides are certainly present, because
 * `!=` holds on an absent value, so only a hard disequality can clash. An equality is kept only when one side is certainly present.
 */
internal class EqualityFact(val entry: Entry, val equal: Boolean, val left: Value, val right: Value, val hard: Boolean)

/** What the reasoning found out about the branch: a clash, or the values that meet every comparison. */
private class EqualityResult(
    val conflict: Conflict?,
    /** Set when the comparisons clash only if an optional value that is not certainly present is present, or when the search for values gave up. */
    val limitation: String?,
    val words: Map<Value, String>,
    val classes: Map<Value, Value>,
)

internal class EqualityReasoning(
    private val b: Branch,
    entries: List<Entry>,
    private val isPresent: (Value) -> Boolean,
) {
    private val facts: List<EqualityFact> = entries.mapNotNull { factOf(it) }

    /** The tests of a text against a literal piece, which the pieces of a text are kept from (see TextRequirements.kt). */
    private val textTests: List<TextTest> = entries.mapNotNull { TextRequirements.read(it, ::termOf) }

    private val result: EqualityResult by lazy { solve() }

    // ── Reading the comparisons ─────────────────────────────────────────────

    /** The term that a value stands for, or null when the value is not a text, a word of an enumeration, or a boolean that this reasoning reads. */
    private fun termOf(v: Value): Value? {
        val p = plainValue(v)
        return when {
            p is Literal && (p.kind == "text" || p.kind == "boolean") -> p
            p is Field && isStoredScalar(p) && kindOf(p.type) == null && scalarKind(p.type) != null -> p
            // A call is one unknown value of its own, because a function gives one result for one list of arguments.
            p is Call && p.type.let { it != null && kindOf(it) == null && scalarKind(it) != null } -> p
            p is RecordValue && p.record is Placeholder -> p
            p is Field && holdsOneRecord(p) && rootsInNode(p) && b.isDecidedAbsent(p) -> p
            else -> null
        }
    }

    /** Whether the path of the field starts at a node, so that two terms with equal paths are about the same records. */
    private fun rootsInNode(f: Field): Boolean {
        var at: Value = f.of
        while (at is Field) at = at.of
        return at is RecordValue && at.record is Placeholder
    }

    private fun scalarKind(type: VType): TermKind? = when (if (type is VType.Optional) type.inner else type) {
        VType.Bool -> TermKind.BOOLEAN
        VType.Text, VType.UuidT, VType.BytesT, is VType.Ext -> TermKind.TEXTUAL
        else -> null
    }

    private fun kindOfTerm(t: Value): TermKind = when (t) {
        is Literal -> if (t.kind == "boolean") TermKind.BOOLEAN else TermKind.TEXTUAL
        is RecordValue -> TermKind.RECORD
        is Field -> if (holdsOneRecord(t)) TermKind.RECORD else scalarKind(t.type) ?: TermKind.TEXTUAL
        is Call -> t.type?.let { scalarKind(it) } ?: TermKind.TEXTUAL
        else -> TermKind.TEXTUAL
    }

    /** The comparison of an entry, read as an equality or a disequality between two terms of one kind, or null when the entry is not one. */
    private fun factOf(e: Entry): EqualityFact? {
        val c = e.cond
        val compare = (if (c is Not) c.inner else c) as? Compare ?: return null
        if (compare.op != CompareOp.EQ && compare.op != CompareOp.NE) return null
        val op = if (c is Not) compare.op.negated() else compare.op
        val l = termOf(compare.left) ?: return null
        val r = termOf(compare.right) ?: return null
        if (kindOfTerm(l) != kindOfTerm(r)) return null
        if (kindOfTerm(l) == TermKind.RECORD) return recordFactOf(e, op, l, r)
        // A comparison under `not` is the opposite comparison once both sides are certainly present, because then neither side can be absent.
        if (c is Not && !(isPresent(compare.left) && isPresent(compare.right))) return null
        val both = isPresent(compare.left) && isPresent(compare.right)
        return when (op) {
            // Two values that might both be absent can be equal to each other, so only a present side links them.
            CompareOp.EQ -> if (isPresent(compare.left) || isPresent(compare.right)) EqualityFact(e, true, l, r, true) else null
            else -> EqualityFact(e, false, l, r, both)
        }
    }

    /**
     * The comparison of two records. A node is certainly present and a field that is a term is decided absent, so the answer is known
     * for every pair. Two absent values are equal, which makes the equality a fact that says nothing. An absent value and a node are never
     * equal, which makes the disequality a fact that says nothing, and the equality a clash that the search for classes finds.
     */
    private fun recordFactOf(e: Entry, op: CompareOp, l: Value, r: Value): EqualityFact? {
        val bothAbsent = l is Field && r is Field
        val neither = l !is Field && r !is Field
        return when (op) {
            CompareOp.EQ -> if (bothAbsent) null else EqualityFact(e, true, l, r, true)
            else -> if (bothAbsent || neither) EqualityFact(e, false, l, r, true) else null
        }
    }

    /**
     * Whether the tableau reasons exactly about the comparison [c], and null when this reasoning does not read the comparison.
     * [negated] says that the comparison sits under a `not`.
     */
    fun exactness(c: Compare, negated: Boolean): Boolean? {
        if (c.op != CompareOp.EQ && c.op != CompareOp.NE) return null
        val l = termOf(c.left) ?: return null
        val r = termOf(c.right) ?: return null
        if (kindOfTerm(l) != kindOfTerm(r)) return null
        // Every record term is a node or a decided absent record, so the comparison is exact whichever way the comparison is written.
        if (kindOfTerm(l) == TermKind.RECORD) return true
        // The tableau does not know what a function does, so a comparison that reads a call is never exact.
        if ((l is Call && l.manyField == null) || (r is Call && r.manyField == null)) return false
        val left = isPresent(c.left)
        val right = isPresent(c.right)
        if (negated) return left && right
        return if (c.op == CompareOp.EQ) left || right else l is Literal || r is Literal || (left && right)
    }

    /** Whether the condition [c], an atom or the negation of an atom, compares two records by identity, so that this reasoning reads the condition exactly. */
    fun readsIdentity(c: Condition): Boolean {
        val compare = (if (c is Not) c.inner else c) as? Compare ?: return false
        return exactness(compare, c is Not) == true && (termOf(compare.left)?.let { kindOfTerm(it) } == TermKind.RECORD)
    }

    // ── The answers ─────────────────────────────────────────────────────────

    /** Throws a [Clash] when the comparisons cannot hold together. */
    fun check() {
        result.conflict?.let { throw Clash(listOf(sentence(it)), (it.facts.map { f -> f.entry } + it.tests).distinct()) }
    }

    /** A reason why the branch cannot be called possible although no clash was found, or null. */
    val limitation: String? get() = result.limitation

    /** The value that each term must have, for the terms in a class that holds a literal or has few possible words. A boolean is the word `true` or `false`. */
    fun words(): Map<Value, String> = result.words

    /** The first term of the class of each term, so that two terms with one value share one entry. */
    fun classes(): Map<Value, Value> = result.classes

    // ── Solving ─────────────────────────────────────────────────────────────

    private fun solve(): EqualityResult {
        val hard = facts.filter { it.equal || it.hard }
        analyse(hard, false).let { (conflict, _) ->
            if (conflict != null) return EqualityResult(minimise(conflict, false), null, emptyMap(), emptyMap())
        }
        val (conflict, found) = analyse(facts, true)
        if (conflict != null) {
            return EqualityResult(
                null,
                "the texts that must differ cannot all be given different values if every optional value that a comparison names is present",
                emptyMap(), emptyMap(),
            )
        }
        if (found == null) return EqualityResult(null, "the search for values of the texts and words gave up", emptyMap(), emptyMap())
        return EqualityResult(null, null, found.words, found.classes)
    }

    /** Drops each comparison in turn and keeps the drop when the rest still clash, so that the explanation names few comparisons. */
    private fun minimise(first: Conflict, soft: Boolean): Conflict {
        var current = first
        for (fact in first.facts) {
            if (fact !in current.facts) continue
            val rest = current.facts - fact
            analyse(rest, soft).first?.let { current = it }
        }
        return current
    }

    private class Found(val words: Map<Value, String>, val classes: Map<Value, Value>)

    /**
     * Joins the terms of the equalities into classes and looks for a clash. When there is none, picks a word for every class that
     * has a literal or has only a few possible words. A disequality counts only when it is hard, or when [soft] is true.
     * The second part of the answer is null when the search for words gave up.
     */
    private fun analyse(all: List<EqualityFact>, soft: Boolean): Pair<Conflict?, Found?> {
        val (identities, given) = all.partition { kindOfTerm(it.left) == TermKind.RECORD }
        recordConflict(identities)?.let { return it to null }
        val parent = HashMap<Value, Value>()
        fun find(t: Value): Value { var x = t; while (true) x = parent[x] ?: return x }
        val adjacent = HashMap<Value, MutableList<Pair<Value, EqualityFact>>>()
        val terms = LinkedHashSet<Value>()
        for (f in given) {
            terms += f.left; terms += f.right
            if (!f.equal) continue
            adjacent.getOrPut(f.left) { ArrayList() }.add(f.right to f)
            adjacent.getOrPut(f.right) { ArrayList() }.add(f.left to f)
            val a = find(f.left)
            val c = find(f.right)
            if (a != c) parent[c] = a
        }

        /** The equalities that join two terms of one class, along a shortest chain. */
        fun path(from: Value, to: Value): List<EqualityFact> {
            val before = HashMap<Value, Pair<Value, EqualityFact>?>()
            before[from] = null
            val queue = ArrayDeque(listOf(from))
            while (queue.isNotEmpty()) {
                val x = queue.removeFirst()
                if (x == to) break
                for ((y, f) in adjacent[x].orEmpty()) if (y !in before) { before[y] = x to f; queue.addLast(y) }
            }
            val chain = ArrayList<EqualityFact>()
            var at: Value = to
            while (true) { val step = before[at] ?: break; chain += step.second; at = step.first }
            return chain.reversed()
        }

        val classes = LinkedHashMap<Value, MutableList<Value>>()
        for (t in terms) classes.getOrPut(find(t)) { ArrayList() }.add(t)

        // One class holds two different literals.
        val literalOf = HashMap<Value, Literal>()
        for ((rep, members) in classes) {
            val literals = members.filterIsInstance<Literal>()
            val first = literals.firstOrNull() ?: continue
            literalOf[rep] = first
            literals.firstOrNull { it.text != first.text }?.let { other ->
                return Conflict.Literals(path(first, other), first, other) to null
            }
        }
        // A literal that is not a word of the enumeration that the class belongs to.
        val domainOf = HashMap<Value, List<String>>()
        for ((rep, members) in classes) {
            val field = members.firstOrNull { it is Field || (it is Call && it.type != null) } ?: continue
            val type = (field as? Field)?.type ?: (field as Call).type!!
            val words = when (scalarKind(type)) {
                TermKind.BOOLEAN -> listOf("false", "true")
                else -> b.wordsOf(type)
            } ?: continue
            domainOf[rep] = words
            val literal = literalOf[rep] ?: continue
            if (literal.text !in words) return Conflict.NotAWord(path(field, literal), literal, words) to null
        }
        // The pieces that a text must have or must not have, from the tests of the text and from the texts that are the same text.
        val testsOf = textTests.groupBy { find(it.subject) }
        val joined = classes.filter { (_, members) -> members.any { it is Call && it.isJoin } }.keys
        for (rep in testsOf.keys + joined) {
            val tests = testsOf[rep].orEmpty()
            val members = classes[rep] ?: listOf(tests.first().subject)
            val literal = literalOf[rep] ?: (tests.firstOrNull()?.subject as? Literal)
            val clash = TextRequirements.clashOf(tests, members, literal) { b.say(it) } ?: continue
            val chain = given.filter { it.equal && find(it.left) == rep }
            return Conflict.Pieces(chain, clash.tests, clash.reason) to null
        }
        // A disequality between two terms of one class.
        val unequal = given.filter { !it.equal && (it.hard || soft) }
        for (f in unequal) {
            if (find(f.left) == find(f.right)) return Conflict.Same(path(f.left, f.right) + f, f.left, f.right) to null
        }
        // The classes that must differ need different words.
        val neighbours = HashMap<Value, MutableSet<Value>>()
        for (f in unequal) {
            neighbours.getOrPut(find(f.left)) { HashSet() }.add(find(f.right))
            neighbours.getOrPut(find(f.right)) { HashSet() }.add(find(f.left))
        }
        val chosen = HashMap<Value, String>()
        for ((rep, literal) in literalOf) chosen[rep] = literal.text
        // A class with a word list and no literal needs a word that differs from the words of its neighbours.
        val variables = domainOf.keys.filter { it !in literalOf }.sortedBy { r ->
            domainOf.getValue(r).size - (neighbours[r]?.size ?: 0)
        }
        var steps = 0
        var gaveUp = false
        fun assign(i: Int): Boolean {
            if (i == variables.size) return true
            if (++steps > SEARCH_LIMIT) { gaveUp = true; return false }
            val v = variables[i]
            for (word in domainOf.getValue(v)) {
                if (neighbours[v].orEmpty().any { chosen[it] == word }) continue
                chosen[v] = word
                if (assign(i + 1)) return true
                if (gaveUp) return false
            }
            chosen.remove(v)
            return false
        }
        if (!assign(0)) {
            if (gaveUp) return null to null
            val size = variables.firstOrNull()?.let { domainOf.getValue(it) } ?: emptyList()
            val boolean = variables.all { r ->
                classes.getValue(r).any { (it is Field && scalarKind(it.type) == TermKind.BOOLEAN) || (it is Call && it.type?.let { t -> scalarKind(t) } == TermKind.BOOLEAN) }
            }
            return Conflict.TooFewWords(given, size, boolean) to null
        }
        val words = LinkedHashMap<Value, String>()
        val representative = LinkedHashMap<Value, Value>()
        for ((rep, members) in classes) {
            for (t in members) {
                representative[t] = rep
                chosen[rep]?.let { words[t] = it }
            }
        }
        return null to Found(words, representative)
    }

    /**
     * Joins the records of the equalities into classes, and looks for a clash. Every absent record joins the class of the value `none`,
     * and the records of one class are one record, so the class cannot hold both a node and an absent record.
     */
    private fun recordConflict(given: List<EqualityFact>): Conflict? {
        if (given.isEmpty()) return null
        val none = Literal("none", "none")
        val parent = HashMap<Value, Value>()
        fun find(t: Value): Value { var x = t; while (true) x = parent[x] ?: return x }
        val adjacent = HashMap<Value, MutableList<Pair<Value, EqualityFact?>>>()
        fun join(a: Value, c: Value, fact: EqualityFact?) {
            adjacent.getOrPut(a) { ArrayList() }.add(c to fact)
            adjacent.getOrPut(c) { ArrayList() }.add(a to fact)
            val x = find(a)
            val y = find(c)
            if (x != y) parent[y] = x
        }
        val terms = LinkedHashSet<Value>()
        for (f in given) {
            terms += f.left; terms += f.right
            if (f.equal) join(f.left, f.right, f)
        }
        for (t in terms) if (t is Field) join(t, none, null)

        /** The equalities that join two terms of one class, along a shortest chain. */
        fun path(from: Value, to: Value): List<EqualityFact> {
            val before = HashMap<Value, Pair<Value, EqualityFact?>?>()
            before[from] = null
            val queue = ArrayDeque(listOf(from))
            while (queue.isNotEmpty()) {
                val x = queue.removeFirst()
                if (x == to) break
                for ((y, f) in adjacent[x].orEmpty()) if (y !in before) { before[y] = x to f; queue.addLast(y) }
            }
            val chain = ArrayList<EqualityFact>()
            var at: Value = to
            while (true) { val step = before[at] ?: break; step.second?.let { chain += it }; at = step.first }
            return chain.reversed()
        }

        val classes = LinkedHashMap<Value, MutableList<Value>>()
        for (t in terms) classes.getOrPut(find(t)) { ArrayList() }.add(t)
        for (members in classes.values) {
            val nodes = members.filterIsInstance<RecordValue>()
            val absent = members.firstOrNull { it is Field }
            if (absent != null && nodes.isNotEmpty()) return Conflict.PresentAndAbsent(path(nodes.first(), absent), nodes.first(), absent)
            val first = nodes.firstOrNull() ?: continue
            nodes.firstOrNull { !b.sameIdentity(shapeOf(first), shapeOf(it)) }?.let { other ->
                return Conflict.Shapes(path(first, other), first, other)
            }
        }
        for (f in given) {
            if (f.equal || find(f.left) != find(f.right)) continue
            if (f.left is Field && f.right is Field) return Conflict.BothAbsent(listOf(f), f.left, f.right)
            return Conflict.Same(path(f.left, f.right) + f, f.left, f.right)
        }
        return null
    }

    private fun shapeOf(node: Value): String = ((node as RecordValue).record as Placeholder).shape

    // ── Explaining a clash ──────────────────────────────────────────────────

    private fun sentence(c: Conflict): String {
        val shown = (c.facts.map { it.entry } + c.tests).distinct()
        val said = names(shown.map { "${b.say(it.cond)}${b.tail(it)}" })
        val because = when (c) {
            is Conflict.Pieces -> c.reason
            is Conflict.Literals -> "the comparisons would make ${b.say(c.a)} and ${b.say(c.b)} the same value, and they are different values"
            is Conflict.Same -> "the equalities make ${b.say(c.a)} and ${b.say(c.b)} the same value, and a != needs its two sides to differ"
            is Conflict.NotAWord -> "${b.say(c.literal)} is not one of the words of the type of the field (${c.words.joinToString(", ") { "\"$it\"" }})"
            is Conflict.PresentAndAbsent -> "${b.say(c.record)} is a record, and ${b.say(c.absent)} is absent because the optional link on the way is absent, so the two cannot be the same record"
            is Conflict.Shapes -> "${b.say(c.a)} and ${b.say(c.b)} would be the same record, but they are records of different shapes"
            is Conflict.BothAbsent -> "${b.say(c.a)} and ${b.say(c.b)} are both absent, and two absent values are equal, so a != cannot hold between them"
            is Conflict.TooFewWords ->
                if (c.boolean) "the values that must differ from each other are more than the two values that a boolean has"
                else "the values that must differ from each other are more than the ${c.words.size} words of the type (${c.words.joinToString(", ") { "\"$it\"" }})"
        }
        return if (shown.size == 1) "$said cannot hold, because $because." else "$said cannot hold together, because $because."
    }

    private fun names(parts: List<String>): String = when (parts.size) {
        1 -> parts[0]
        2 -> "${parts[0]} and ${parts[1]}"
        else -> parts.dropLast(1).joinToString(", ") + ", and " + parts.last()
    }

    private companion object {
        /** The most choices of a word that the search makes before the search gives up. */
        const val SEARCH_LIMIT = 100_000
    }
}
