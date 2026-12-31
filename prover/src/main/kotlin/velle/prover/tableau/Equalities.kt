package velle.prover.tableau

import velle.prover.conditions.Call
import velle.prover.conditions.Compare
import velle.prover.conditions.CompareOp
import velle.prover.conditions.Field
import velle.prover.conditions.Condition
import velle.prover.conditions.Literal
import velle.prover.conditions.Not
import velle.prover.conditions.Placeholder
import velle.prover.conditions.RecordValue
import velle.prover.conditions.Value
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
 * The two nodes that the condition [condition] says are one record, which is `a == b` or `not (a != b)` about two nodes, or null.
 * Both sides are nodes and so certainly present, which makes the negation of `!=` exactly `==`.
 */
internal fun sameRecordNodes(condition: Condition): SameRecordNodes? {
    val negated = condition is Not
    val compare = (if (condition is Not) condition.inner else condition) as? Compare ?: return null
    val equal = if (negated) compare.op == CompareOp.NE else compare.op == CompareOp.EQ
    if (!equal) return null
    val leftNode = (compare.left as? RecordValue)?.record as? Placeholder ?: return null
    val rightNode = (compare.right as? RecordValue)?.record as? Placeholder ?: return null
    return if (leftNode.id != rightNode.id) SameRecordNodes(leftNode, rightNode) else null
}

/** Two different nodes that a condition says are one record. */
internal data class SameRecordNodes(val firstNode: Placeholder, val secondNode: Placeholder)

/** The word that the term [term] must have: a literal it is tied to, a word of its type, or `true` or `false` for a boolean. */
internal data class TermWord(val term: Value, val word: String)

/** A term and the first term of its class, which stands for every term with the same value. */
internal data class TermClass(val term: Value, val representative: Value)

/** The reason that a set of comparisons cannot hold together, kept apart from the sentence so that the set can be made smaller first. */
private sealed interface Conflict {
    val facts: List<EqualityFact>

    /** The text tests that the reason rests on, besides the equalities in [facts]. */
    val tests: List<Entry> get() = emptyList()

    /** Two different literals would be the same value. */
    class Literals(override val facts: List<EqualityFact>, val firstValue: Value, val secondValue: Value) : Conflict

    /** A disequality joins two terms that the equalities make the same value. */
    class Same(override val facts: List<EqualityFact>, val firstValue: Value, val secondValue: Value) : Conflict

    /** A literal that is not a word of the enumerated type of a field. */
    class NotAWord(override val facts: List<EqualityFact>, val literal: Value, val words: List<String>) : Conflict

    /** More classes must differ from each other than the type has words. */
    class TooFewWords(override val facts: List<EqualityFact>, val words: List<String>, val boolean: Boolean) : Conflict

    /** The pieces that one text must have or must not have clash (see TextRequirements.kt). */
    class Pieces(override val facts: List<EqualityFact>, override val tests: List<Entry>, val reason: String) : Conflict

    /** The equalities make a record and an absent value the same value. */
    class PresentAndAbsent(override val facts: List<EqualityFact>, val record: Value, val absent: Value) : Conflict

    /** The equalities make two records of shapes that cannot describe one record the same record. */
    class Shapes(override val facts: List<EqualityFact>, val firstValue: Value, val secondValue: Value) : Conflict

    /** A `!=` joins two values that are both absent, and two absent values are equal. */
    class BothAbsent(override val facts: List<EqualityFact>, val firstValue: Value, val secondValue: Value) : Conflict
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
    private val branch: Branch,
    entries: List<Entry>,
    private val isPresent: (Value) -> Boolean,
) {
    private val facts: List<EqualityFact> = entries.mapNotNull { factOf(it) }

    /** The tests of a text against a literal piece, which the pieces of a text are kept from (see TextRequirements.kt). */
    private val textTests: List<TextTest> = entries.mapNotNull { TextRequirements.read(it, ::termOf) }

    private val result: EqualityResult by lazy { solve() }

    // ── Reading the comparisons ─────────────────────────────────────────────

    /** The term that a value stands for, or null when the value is not a text, a word of an enumeration, or a boolean that this reasoning reads. */
    private fun termOf(value: Value): Value? {
        val plain = plainValue(value)
        return when {
            plain is Literal && (plain.kind == "text" || plain.kind == "boolean") -> plain
            plain is Field && isStoredScalar(plain) && kindOf(plain.type) == null && scalarKind(plain.type) != null -> plain
            // A call is one unknown value of its own, because a function gives one result for one list of arguments.
            plain is Call && plain.type.let { it != null && kindOf(it) == null && scalarKind(it) != null } -> plain
            plain is RecordValue && plain.record is Placeholder -> plain
            plain is Field && holdsOneRecord(plain) && rootsInNode(plain) && branch.isDecidedAbsent(plain) -> plain
            else -> null
        }
    }

    /** Whether the path of the field starts at a node, so that two terms with equal paths are about the same records. */
    private fun rootsInNode(field: Field): Boolean {
        var at: Value = field.of
        while (at is Field) at = at.of
        return at is RecordValue && at.record is Placeholder
    }

    private fun scalarKind(type: VType): TermKind? = when (if (type is VType.Optional) type.inner else type) {
        VType.Bool -> TermKind.BOOLEAN
        VType.Text, VType.UuidT, VType.BytesT, is VType.Ext -> TermKind.TEXTUAL
        else -> null
    }

    private fun kindOfTerm(term: Value): TermKind = when (term) {
        is Literal -> if (term.kind == "boolean") TermKind.BOOLEAN else TermKind.TEXTUAL
        is RecordValue -> TermKind.RECORD
        is Field -> if (holdsOneRecord(term)) TermKind.RECORD else scalarKind(term.type) ?: TermKind.TEXTUAL
        is Call -> term.type?.let { scalarKind(it) } ?: TermKind.TEXTUAL
        else -> TermKind.TEXTUAL
    }

    /** The comparison of an entry, read as an equality or a disequality between two terms of one kind, or null when the entry is not one. */
    private fun factOf(entry: Entry): EqualityFact? {
        val condition = entry.cond
        val compare = (if (condition is Not) condition.inner else condition) as? Compare ?: return null
        if (compare.op != CompareOp.EQ && compare.op != CompareOp.NE) return null
        val op = if (condition is Not) compare.op.negated() else compare.op
        val leftTerm = termOf(compare.left) ?: return null
        val rightTerm = termOf(compare.right) ?: return null
        if (kindOfTerm(leftTerm) != kindOfTerm(rightTerm)) return null
        if (kindOfTerm(leftTerm) == TermKind.RECORD) return recordFactOf(entry, op, leftTerm, rightTerm)
        // A comparison under `not` is the opposite comparison once both sides are certainly present, because then neither side can be absent.
        if (condition is Not && !(isPresent(compare.left) && isPresent(compare.right))) return null
        val bothPresent = isPresent(compare.left) && isPresent(compare.right)
        return when (op) {
            // Two values that might both be absent can be equal to each other, so only a present side links them.
            CompareOp.EQ -> if (isPresent(compare.left) || isPresent(compare.right)) EqualityFact(entry, true, leftTerm, rightTerm, true) else null
            else -> EqualityFact(entry, false, leftTerm, rightTerm, bothPresent)
        }
    }

    /**
     * The comparison of two records. A node is certainly present and a field that is a term is decided absent, so the answer is known
     * for every pair. Two absent values are equal, which makes the equality a fact that says nothing. An absent value and a node are never
     * equal, which makes the disequality a fact that says nothing, and the equality a clash that the search for classes finds.
     */
    private fun recordFactOf(entry: Entry, op: CompareOp, leftTerm: Value, rightTerm: Value): EqualityFact? {
        val bothAbsent = leftTerm is Field && rightTerm is Field
        val neitherAbsent = leftTerm !is Field && rightTerm !is Field
        return when (op) {
            CompareOp.EQ -> if (bothAbsent) null else EqualityFact(entry, true, leftTerm, rightTerm, true)
            else -> if (bothAbsent || neitherAbsent) EqualityFact(entry, false, leftTerm, rightTerm, true) else null
        }
    }

    /**
     * Whether the tableau reasons exactly about the comparison [compare], and null when this reasoning does not read the comparison.
     * [negated] says that the comparison sits under a `not`.
     */
    fun exactness(compare: Compare, negated: Boolean): Boolean? {
        if (compare.op != CompareOp.EQ && compare.op != CompareOp.NE) return null
        val leftTerm = termOf(compare.left) ?: return null
        val rightTerm = termOf(compare.right) ?: return null
        if (kindOfTerm(leftTerm) != kindOfTerm(rightTerm)) return null
        // Every record term is a node or a decided absent record, so the comparison is exact whichever way the comparison is written.
        if (kindOfTerm(leftTerm) == TermKind.RECORD) return true
        // The tableau does not know what a function does, so a comparison that reads a call is never exact.
        if ((leftTerm is Call && leftTerm.manyField == null) || (rightTerm is Call && rightTerm.manyField == null)) return false
        val leftPresent = isPresent(compare.left)
        val rightPresent = isPresent(compare.right)
        if (negated) return leftPresent && rightPresent
        return if (compare.op == CompareOp.EQ) leftPresent || rightPresent else leftTerm is Literal || rightTerm is Literal || (leftPresent && rightPresent)
    }

    /** Whether the condition [condition], an atom or the negation of an atom, compares two records by identity, so that this reasoning reads the condition exactly. */
    fun readsIdentity(condition: Condition): Boolean {
        val compare = (if (condition is Not) condition.inner else condition) as? Compare ?: return false
        return exactness(compare, condition is Not) == true && (termOf(compare.left)?.let { kindOfTerm(it) } == TermKind.RECORD)
    }

    // ── The answers ─────────────────────────────────────────────────────────

    /** Throws a [Clash] when the comparisons cannot hold together. */
    fun check() {
        result.conflict?.let { conflict -> throw Clash(listOf(sentence(conflict)), (conflict.facts.map { fact -> fact.entry } + conflict.tests).distinct()) }
    }

    /** A reason why the branch cannot be called possible although no clash was found, or null. */
    val limitation: String? get() = result.limitation

    /** The value that each term must have, for the terms in a class that holds a literal or has few possible words. A boolean is the word `true` or `false`. */
    fun words(): List<TermWord> = result.words.map { (term, word) -> TermWord(term, word) }

    /** The first term of the class of each term, so that two terms with one value share one entry. */
    fun classes(): List<TermClass> = result.classes.map { (term, representative) -> TermClass(term, representative) }

    // ── Solving ─────────────────────────────────────────────────────────────

    private fun solve(): EqualityResult {
        val hardFacts = facts.filter { it.equal || it.hard }
        analyse(hardFacts, false).let { (conflict, _) ->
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
            analyse(rest, soft).conflict?.let { current = it }
        }
        return current
    }

    private class Found(val words: Map<Value, String>, val classes: Map<Value, Value>)

    /** What [analyse] finds: the [conflict] among the facts, or null when none, and the words [found] for the classes, or null when none were looked for or the search gave up. */
    private data class AnalysedFacts(val conflict: Conflict?, val found: Found?)

    /** A term joined to another by an equality: the [term], and the [fact] that joins them, or null when the join is not a fact of the question. */
    private data class JoinedTerm(val term: Value, val fact: EqualityFact?)

    /**
     * Joins the terms of the equalities into classes and looks for a clash. When there is none, picks a word for every class that
     * has a literal or has only a few possible words. A disequality counts only when it is hard, or when [soft] is true.
     * The second part of the answer is null when the search for words gave up.
     */
    private fun analyse(allFacts: List<EqualityFact>, soft: Boolean): AnalysedFacts {
        val (identities, given) = allFacts.partition { kindOfTerm(it.left) == TermKind.RECORD }
        recordConflict(identities)?.let { return AnalysedFacts(it, null) }
        val parent = HashMap<Value, Value>()
        fun find(term: Value): Value { var root = term; while (true) root = parent[root] ?: return root }
        val adjacent = HashMap<Value, MutableList<JoinedTerm>>()
        val terms = LinkedHashSet<Value>()
        for (fact in given) {
            terms += fact.left; terms += fact.right
            if (!fact.equal) continue
            adjacent.getOrPut(fact.left) { ArrayList() }.add(JoinedTerm(fact.right, fact))
            adjacent.getOrPut(fact.right) { ArrayList() }.add(JoinedTerm(fact.left, fact))
            val leftRoot = find(fact.left)
            val rightRoot = find(fact.right)
            if (leftRoot != rightRoot) parent[rightRoot] = leftRoot
        }

        /** The equalities that join two terms of one class, along a shortest chain. */
        fun path(from: Value, to: Value): List<EqualityFact> {
            val before = HashMap<Value, JoinedTerm?>()
            before[from] = null
            val queue = ArrayDeque(listOf(from))
            while (queue.isNotEmpty()) {
                val term = queue.removeFirst()
                if (term == to) break
                for ((neighbour, fact) in adjacent[term].orEmpty()) if (neighbour !in before) { before[neighbour] = JoinedTerm(term, fact); queue.addLast(neighbour) }
            }
            val chain = ArrayList<EqualityFact>()
            var at: Value = to
            while (true) { val step = before[at] ?: break; step.fact?.let { chain += it }; at = step.term }
            return chain.reversed()
        }

        val classes = LinkedHashMap<Value, MutableList<Value>>()
        for (term in terms) classes.getOrPut(find(term)) { ArrayList() }.add(term)

        // One class holds two different literals.
        val literalOf = HashMap<Value, Literal>()
        for ((representative, members) in classes) {
            val literals = members.filterIsInstance<Literal>()
            val first = literals.firstOrNull() ?: continue
            literalOf[representative] = first
            literals.firstOrNull { it.text != first.text }?.let { other ->
                return AnalysedFacts(Conflict.Literals(path(first, other), first, other), null)
            }
        }
        // A literal that is not a word of the enumeration that the class belongs to.
        val domainOf = HashMap<Value, List<String>>()
        for ((representative, members) in classes) {
            val field = members.firstOrNull { it is Field || (it is Call && it.type != null) } ?: continue
            val type = (field as? Field)?.type ?: (field as Call).type!!
            val words = when (scalarKind(type)) {
                TermKind.BOOLEAN -> listOf("false", "true")
                else -> branch.wordsOf(type)
            } ?: continue
            domainOf[representative] = words
            val literal = literalOf[representative] ?: continue
            if (literal.text !in words) return AnalysedFacts(Conflict.NotAWord(path(field, literal), literal, words), null)
        }
        // The pieces that a text must have or must not have, from the tests of the text and from the texts that are the same text.
        val testsOf = textTests.groupBy { find(it.subject) }
        val joined = classes.filter { (_, members) -> members.any { it is Call && it.isJoin } }.keys
        for (representative in testsOf.keys + joined) {
            val tests = testsOf[representative].orEmpty()
            val members = classes[representative] ?: listOf(tests.first().subject)
            val literal = literalOf[representative] ?: (tests.firstOrNull()?.subject as? Literal)
            val clash = TextRequirements.clashOf(tests, members, literal) { branch.say(it) } ?: continue
            val chain = given.filter { it.equal && find(it.left) == representative }
            return AnalysedFacts(Conflict.Pieces(chain, clash.tests, clash.reason), null)
        }
        // A disequality between two terms of one class.
        val unequal = given.filter { !it.equal && (it.hard || soft) }
        for (fact in unequal) {
            if (find(fact.left) == find(fact.right)) return AnalysedFacts(Conflict.Same(path(fact.left, fact.right) + fact, fact.left, fact.right), null)
        }
        // The classes that must differ need different words.
        val neighbours = HashMap<Value, MutableSet<Value>>()
        for (fact in unequal) {
            neighbours.getOrPut(find(fact.left)) { HashSet() }.add(find(fact.right))
            neighbours.getOrPut(find(fact.right)) { HashSet() }.add(find(fact.left))
        }
        val chosen = HashMap<Value, String>()
        for ((representative, literal) in literalOf) chosen[representative] = literal.text
        // A class with a word list and no literal needs a word that differs from the words of its neighbours.
        val variables = domainOf.keys.filter { it !in literalOf }.sortedBy { representative ->
            domainOf.getValue(representative).size - (neighbours[representative]?.size ?: 0)
        }
        var steps = 0
        var gaveUp = false
        fun assign(index: Int): Boolean {
            if (index == variables.size) return true
            if (++steps > SEARCH_LIMIT) { gaveUp = true; return false }
            val variable = variables[index]
            for (word in domainOf.getValue(variable)) {
                if (neighbours[variable].orEmpty().any { chosen[it] == word }) continue
                chosen[variable] = word
                if (assign(index + 1)) return true
                if (gaveUp) return false
            }
            chosen.remove(variable)
            return false
        }
        if (!assign(0)) {
            if (gaveUp) return AnalysedFacts(null, null)
            val size = variables.firstOrNull()?.let { domainOf.getValue(it) } ?: emptyList()
            val boolean = variables.all { representative ->
                classes.getValue(representative).any { member ->
                    (member is Field && scalarKind(member.type) == TermKind.BOOLEAN) || (member is Call && member.type?.let { type -> scalarKind(type) } == TermKind.BOOLEAN)
                }
            }
            return AnalysedFacts(Conflict.TooFewWords(given, size, boolean), null)
        }
        val words = LinkedHashMap<Value, String>()
        val representativeOf = LinkedHashMap<Value, Value>()
        for ((representative, members) in classes) {
            for (member in members) {
                representativeOf[member] = representative
                chosen[representative]?.let { words[member] = it }
            }
        }
        return AnalysedFacts(null, Found(words, representativeOf))
    }

    /**
     * Joins the records of the equalities into classes, and looks for a clash. Every absent record joins the class of the value `none`,
     * and the records of one class are one record, so the class cannot hold both a node and an absent record.
     */
    private fun recordConflict(given: List<EqualityFact>): Conflict? {
        if (given.isEmpty()) return null
        val none = Literal("none", "none")
        val parent = HashMap<Value, Value>()
        fun find(term: Value): Value { var root = term; while (true) root = parent[root] ?: return root }
        val adjacent = HashMap<Value, MutableList<JoinedTerm>>()
        fun join(firstTerm: Value, secondTerm: Value, fact: EqualityFact?) {
            adjacent.getOrPut(firstTerm) { ArrayList() }.add(JoinedTerm(secondTerm, fact))
            adjacent.getOrPut(secondTerm) { ArrayList() }.add(JoinedTerm(firstTerm, fact))
            val firstRoot = find(firstTerm)
            val secondRoot = find(secondTerm)
            if (firstRoot != secondRoot) parent[secondRoot] = firstRoot
        }
        val terms = LinkedHashSet<Value>()
        for (fact in given) {
            terms += fact.left; terms += fact.right
            if (fact.equal) join(fact.left, fact.right, fact)
        }
        for (term in terms) if (term is Field) join(term, none, null)

        /** The equalities that join two terms of one class, along a shortest chain. */
        fun path(from: Value, to: Value): List<EqualityFact> {
            val before = HashMap<Value, JoinedTerm?>()
            before[from] = null
            val queue = ArrayDeque(listOf(from))
            while (queue.isNotEmpty()) {
                val term = queue.removeFirst()
                if (term == to) break
                for ((neighbour, fact) in adjacent[term].orEmpty()) if (neighbour !in before) { before[neighbour] = JoinedTerm(term, fact); queue.addLast(neighbour) }
            }
            val chain = ArrayList<EqualityFact>()
            var at: Value = to
            while (true) { val step = before[at] ?: break; step.fact?.let { chain += it }; at = step.term }
            return chain.reversed()
        }

        val classes = LinkedHashMap<Value, MutableList<Value>>()
        for (term in terms) classes.getOrPut(find(term)) { ArrayList() }.add(term)
        for (members in classes.values) {
            val nodes = members.filterIsInstance<RecordValue>()
            val absent = members.firstOrNull { it is Field }
            if (absent != null && nodes.isNotEmpty()) return Conflict.PresentAndAbsent(path(nodes.first(), absent), nodes.first(), absent)
            val first = nodes.firstOrNull() ?: continue
            nodes.firstOrNull { !branch.sameIdentity(shapeOf(first), shapeOf(it)) }?.let { other ->
                return Conflict.Shapes(path(first, other), first, other)
            }
        }
        for (fact in given) {
            if (fact.equal || find(fact.left) != find(fact.right)) continue
            if (fact.left is Field && fact.right is Field) return Conflict.BothAbsent(listOf(fact), fact.left, fact.right)
            return Conflict.Same(path(fact.left, fact.right) + fact, fact.left, fact.right)
        }
        return null
    }

    private fun shapeOf(node: Value): String = ((node as RecordValue).record as Placeholder).shape

    // ── Explaining a clash ──────────────────────────────────────────────────

    private fun sentence(conflict: Conflict): String {
        val shown = (conflict.facts.map { it.entry } + conflict.tests).distinct()
        val said = names(shown.map { "${branch.say(it.cond)}${branch.tail(it)}" })
        val because = when (conflict) {
            is Conflict.Pieces -> conflict.reason
            is Conflict.Literals -> "the comparisons would make ${branch.say(conflict.firstValue)} and ${branch.say(conflict.secondValue)} the same value, and they are different values"
            is Conflict.Same -> "the equalities make ${branch.say(conflict.firstValue)} and ${branch.say(conflict.secondValue)} the same value, and a != needs its two sides to differ"
            is Conflict.NotAWord -> "${branch.say(conflict.literal)} is not one of the words of the type of the field (${conflict.words.joinToString(", ") { "\"$it\"" }})"
            is Conflict.PresentAndAbsent -> "${branch.say(conflict.record)} is a record, and ${branch.say(conflict.absent)} is absent because the optional link on the way is absent, so the two cannot be the same record"
            is Conflict.Shapes -> "${branch.say(conflict.firstValue)} and ${branch.say(conflict.secondValue)} would be the same record, but they are records of different shapes"
            is Conflict.BothAbsent -> "${branch.say(conflict.firstValue)} and ${branch.say(conflict.secondValue)} are both absent, and two absent values are equal, so a != cannot hold between them"
            is Conflict.TooFewWords ->
                if (conflict.boolean) "the values that must differ from each other are more than the two values that a boolean has"
                else "the values that must differ from each other are more than the ${conflict.words.size} words of the type (${conflict.words.joinToString(", ") { "\"$it\"" }})"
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
