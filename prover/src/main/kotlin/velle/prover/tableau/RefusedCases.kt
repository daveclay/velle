package velle.prover.tableau

import velle.prover.conditions.And
import velle.prover.conditions.Arithmetic
import velle.prover.conditions.AtLeast
import velle.prover.conditions.AtMost
import velle.prover.conditions.Compare
import velle.prover.conditions.CompareOp
import velle.prover.conditions.Condition
import velle.prover.conditions.ConditionPrinter
import velle.prover.conditions.Conditions
import velle.prover.conditions.Count
import velle.prover.conditions.Defined
import velle.prover.conditions.DerivedHolds
import velle.prover.conditions.Field
import velle.prover.conditions.InRefinement
import velle.prover.conditions.Literal
import velle.prover.conditions.Not
import velle.prover.conditions.Or
import velle.prover.conditions.Placeholder
import velle.prover.conditions.Present
import velle.prover.conditions.RecordValue
import velle.prover.conditions.Rewriter
import velle.prover.conditions.Value
import java.math.BigDecimal

/*
 * The refused inputs of a finding, described as conditions in the terms of the spec.
 *
 * The tableau answers "can the end state be forbidden?" by building branches. A saturated branch that has no clash is a set of facts under which the
 * start of the finding ends forbidden. This file prints each such branch as one case. Three kinds of facts are left out, because the author knows them already:
 * the facts that only restate the trigger of the rule or the arrival of the act (they come from parts of the question that are not the written state),
 * the facts that come from the constraints (they hold in every settled state), and the facts that other printed facts imply (the definition of a refinement
 * that the case already names, a comparison of a field with itself, a weaker bound beside a stronger one).
 *
 * A case is printed as "refused when ..." only after the independent evaluator accepted a concrete state that was built from the branch (see [Refusals]).
 */

/**
 * The cases of one finding. [cases] are the cases that the evaluator confirmed, without duplicates. [complete] says that the search over the branches ended on its own,
 * and the evaluator confirmed every case, so that the cases are the whole list. [unconfirmed] counts the cases that were left out because the evaluator did not confirm them,
 * or because no concrete state could be built. [why] says what cut the search, when the search was cut.
 */
data class RefusedCases(
    val cases: List<String>,
    val complete: Boolean,
    val unconfirmed: Int,
    val why: String? = null,
)

/** Turns the branches of a question into the text of cases. */
internal class CaseDescriber(private val conditions: Conditions) {
    private val model = conditions.model

    /** The numbers of the parts of the question from which an entry of the branch descends. */
    private fun roots(e: Entry, seen: MutableSet<Int> = HashSet()): Set<Int> {
        if (!seen.add(e.seq)) return emptySet()
        e.part?.let { return setOf(it) }
        return e.causes.flatMap { roots(it, seen) }.toSet()
    }

    private fun mentioned(c: Condition): Set<Int> {
        val found = LinkedHashSet<Int>()
        object : Rewriter() {
            override fun value(v: Value): Value {
                if (v is RecordValue && v.record is Placeholder) found += (v.record as Placeholder).id
                return super.value(v)
            }
        }.condition(c)
        return found
    }

    /** The refinement of the node that the branch shows to hold, with the facts that the definition of the refinement implies. Null when the branch shows none. */
    private fun refinementOf(b: Branch, node: Int): Pair<String, Set<Condition>>? {
        val shape = b.nodes.getValue(node).shape
        val base = model.basesOf(shape).singleOrNull() ?: shape
        var best: Pair<String, Set<Condition>>? = null
        for (name in model.refinements.keys) {
            if (model.basesOf(name).singleOrNull() != base || name == shape) continue
            val definition = try {
                val expanded = conditions.expanded(InRefinement(RecordValue(b.placeholder(node)), name))
                Lowering.lower((expanded as? Defined)?.definition ?: expanded)
            } catch (e: RuntimeException) { continue }
            val parts = if (definition is And) definition.parts else listOf(definition)
            if (parts.isEmpty() || !b.holds(node, definition)) continue
            if (best == null || parts.size > best.second.size) best = name to parts.toSet()
        }
        return best
    }


    /**
     * The shortest path from the record that starts the rule to each node of one branch that the rule reaches through links, such as
     * `this.fill.filledBy`. One description computes its own paths, so the name of a node never depends on a branch described before.
     */
    private class ShortestPaths(private val pathByNode: Map<Int, String>) {
        /** The name that a case uses for [id]: the shortest path to the node, or the name that [branch] gave the node. */
        fun nameOf(branch: Branch, id: Int): String = pathByNode[branch.placeholder(id).id] ?: branch.nameOf(branch.placeholder(id))
    }

    /**
     * One case, as the clauses that describe it. [relevant] holds the numbers of the parts of the question that say what the rule writes.
     * A branch that shows nothing about the written state, or whose clauses are all dropped, gives an empty list.
     */
    fun describe(b: Branch, relevant: Set<Int>): List<String> {
        val live = b.nodes.keys.toList()
        // The paths from the record that starts the rule to each node that the rule can reach through links (this.departing, this.fill.filledBy). Two paths to one node say that the
        // two fields lead to the same record.
        val aliases = HashMap<Int, MutableList<String>>()
        aliases[0] = mutableListOf("this")
        repeat(6) {
            for ((key, target) in b.edges) for (a in aliases[key.first].orEmpty().toList()) {
                val path = "$a.${key.second}"
                val list = aliases.getOrPut(target) { mutableListOf() }
                if (path !in list && list.size < 6 && path.length < 80) list += path
            }
        }
        val shortest = ShortestPaths(aliases.mapValues { (_, paths) -> paths.minWithOrNull(compareBy({ it.length }, { it }))!! })
        fun best(id: Int) = aliases[id]?.minWithOrNull(compareBy({ it.length }, { it })) ?: b.nodes.getValue(id).name
        fun nameFor(id: Int, marked: Int?) = if (id == marked) "\u0001" else best(id)

        // Which existential nodes belong to the case: the nodes that a relevant part made, and the nodes that a relevant fact mentions.
        val facts = b.entries().filter { (_, e) -> roots(e).any { it in relevant } }
        // A node that a path from the rule's record reaches is named by the path. Every other node is a record that the case says exists.
        val existential = live.filter { it != 0 && aliases[it].isNullOrEmpty() }
        // The records that a relevant equality made one record: every comparison of a record with itself is what is left of such an equality after the merge.
        val identical = facts.mapNotNull { (_, e) ->
            val c = e.cond
            if (c is Compare && c.op == CompareOp.EQ && c.left == c.right && isRecordNode(c.left)) ((c.left as RecordValue).record as Placeholder).id else null
        }.toSet()
        val inCase = LinkedHashSet<Int>()
        for (id in existential) if (b.creatorOf(id)?.let { c -> roots(c).any { it in relevant } } == true) inCase += id
        // A fact that is a leaf of the definition of a refinement is implied by the name of the refinement.
        val refinements = HashMap<Int, Pair<String, Set<Condition>>>()
        for (id in live) refinementOf(b, id)?.let { refinements[id] = it }
        val implied = refinements.values.flatMap { it.second }.toSet()

        class Fact(val cond: Condition, val owner: Int)
        val leaves = mutableListOf<Fact>()
        for ((node, e) in facts) {
            val c = e.cond
            if (c is And || c is Or || c is AtLeast || c is Defined || c is DerivedHolds) continue
            if (c in implied) continue
            if (c is Compare && c.left == c.right) continue
            if (c is Compare && c.op == CompareOp.EQ && isRecordNode(c.left) && isRecordNode(c.right)) continue
            if (c is Present && (c.value as? Field)?.let { f -> isLinked(b, f) } == true) continue
            if (c is AtMost && (c.n != 0L || c.collection.where != null)) continue
            if (c is Not && (c.inner is Defined)) continue
            leaves += Fact(c, node)
        }
        val ordered = leaves.distinctBy { it.cond }
        val dropped = weaker(ordered.map { it.cond })
        val kept = ordered.filter { it.cond !in dropped }

        val general = mutableListOf<String>()
        val perNode = LinkedHashMap<Int, MutableList<String>>()
        val others = LinkedHashMap<Int, MutableList<String>>()
        for (f in kept) {
            val ids = mentioned(f.cond).map { b.placeholder(it).id }.filter { it in existential }
            val home = ids.maxOrNull()
            if (home != null) inCase += home
            val text = render(b, f.cond, home, shortest) ?: continue
            if (home == null) general += text else perNode.getOrPut(home) { mutableListOf() } += text
        }

        // Links of a record that the case says exists: a field that leads to a record other than a fresh one.
        for ((key, target) in b.edges) {
            val (owner, field) = key
            if (owner !in existential || owner !in inCase) continue
            if (target in existential && b.nodes[target]?.name == "${b.nodes.getValue(owner).name}.$field") continue
            perNode.getOrPut(owner) { mutableListOf() } += "has ${nameFor(target, null)} as its $field"
        }
        // Two paths that lead to one record, when a relevant equality said so.
        for (id in identical) {
            val paths = aliases[id]?.sortedWith(compareBy({ it.length }, { it })).orEmpty()
            if (paths.size >= 2) general += "${paths[0]} is the same record as ${paths.drop(1).joinToString(" and ")}"
        }

        val clauses = mutableListOf<String>()
        clauses += general.distinct()
        for (id in inCase) {
            val kind = refinements[id]?.first ?: b.nodes.getValue(id).shape
            val items = (perNode[id].orEmpty() + others[id].orEmpty()).distinct().sortedBy { it.startsWith("is a different record") }
            clauses += if (items.isEmpty()) "there is an existing $kind" else "an existing $kind ${joined(items)}"
        }
        return clauses
    }

    private fun isRecordNode(v: Value) = v is RecordValue && v.record is Placeholder

    /** Whether the branch has a link behind the field, which already says that an optional field holds a record. */
    private fun isLinked(b: Branch, f: Field): Boolean {
        val owner = (f.of as? RecordValue)?.record as? Placeholder ?: return false
        return b.edges.containsKey(b.placeholder(owner.id).id to f.name)
    }

    /**
     * The text of one fact. A fact about [home] (the existing record that the clause is about) is a verb phrase that follows "an existing Shape", such as "has a slot at or below this.slot".
     * A fact about the whole case ([home] is null) is a full sentence. Null for a fact that has no useful text.
     */
    private fun render(b: Branch, c0: Condition, home: Int?, shortest: ShortestPaths): String? {
        val c = oriented(b, c0, home, shortest)
        val names = { p: Placeholder -> if (p.id == home) "\u0001" else shortest.nameOf(b, p.id) }
        fun isHome(v: Value) = home != null && isRecordNode(v) && ((v as RecordValue).record as Placeholder).id == home
        fun homeField(v: Value): String? = (v as? Field)?.takeIf { isHome(it.of) && !it.derived }?.name
        if (c is Compare && c.op == CompareOp.NE && home != null && isRecordNode(c.left) && isHome(c.left)) {
            return "is a different record from ${phrase(c.right, names)}"
        }
        if (c is Compare && c.op == CompareOp.NE && home != null && isRecordNode(c.right) && isHome(c.right)) {
            return "is a different record from ${phrase(c.left, names)}"
        }
        if (home == null) {
            return when {
                c is Not && c.inner is InRefinement -> "${phrase((c.inner as InRefinement).record, names)} is not ${article((c.inner as InRefinement).name)}"
                c is Not && c.inner is Present -> "${phrase((c.inner as Present).value, names)} is none"
                c is AtMost -> noRecords(c, names)
                c is Compare -> "${phrase(c.left, names)} ${verbOf(c.op)} ${phrase(c.right, names)}"
                else -> ConditionPrinter.inline(c, names)
            }
        }
        val text = when {
            c is Compare && homeField(c.left) != null && !mentionedIn(c.right).contains(home) ->
                "has ${article(homeField(c.left)!!)} ${wordsOf(c.op)} ${phrase(c.right, names)}"
            c is Not && c.inner is InRefinement && isHome((c.inner as InRefinement).record) -> "is not ${article((c.inner as InRefinement).name)}"
            c is Not && c.inner is Present && homeField((c.inner as Present).value) != null -> "has no ${homeField((c.inner as Present).value)}"
            c is AtMost && c.n == 0L && (c.collection.source as? velle.prover.conditions.Related)?.let { isHome(it.from) } == true -> {
                val source = c.collection.source as velle.prover.conditions.Related
                if (source.relationship.direction == velle.prover.conditions.Direction.BACKWARD) "is not the ${source.relationship.field} of any ${c.collection.elementShape}"
                else "has no ${source.relationship.field}"
            }
            else -> {
                val whole = if (c is AtMost) noRecords(c, names) else if (c is Compare) "${phrase(c.left, names)} ${verbOf(c.op)} ${phrase(c.right, names)}" else ConditionPrinter.inline(c, names)
                "is such that ${whole.replace("\u0001.", "its ").replace("\u0001", "it")}"
            }
        }
        return text.replace("\u0001.", "its ").replace("\u0001", "it")
    }

    private fun noRecords(c: AtMost, names: (Placeholder) -> String): String {
        val source = c.collection.source
        return if (source is velle.prover.conditions.Related && source.relationship.direction == velle.prover.conditions.Direction.BACKWARD)
            "no ${c.collection.elementShape} has ${ConditionPrinter.value(source.from, names)} as its ${source.relationship.field}"
        else if (source is velle.prover.conditions.Related) "${ConditionPrinter.value(source.from, names)} holds no ${c.collection.elementShape} in ${source.relationship.field}"
        else "there is no ${c.collection.elementShape}"
    }

    /** The verb that joins two sides of a comparison: "this.price is below this.cost". */
    private fun verbOf(op: CompareOp) = when (op) {
        CompareOp.EQ -> "equals"
        CompareOp.NE -> "differs from"
        CompareOp.LT -> "is below"
        CompareOp.LE -> "is at or below"
        CompareOp.GT -> "is above"
        CompareOp.GE -> "is at or above"
    }

    /** The words that follow "a field": "has a slot at or below this.slot". */
    private fun wordsOf(op: CompareOp) = when (op) {
        CompareOp.EQ -> "equal to"
        CompareOp.NE -> "different from"
        CompareOp.LT -> "below"
        CompareOp.LE -> "at or below"
        CompareOp.GT -> "above"
        CompareOp.GE -> "at or above"
    }

    private fun article(word: String) = (if (word.first().lowercaseChar() in "aeiou") "an " else "a ") + word

    /** Joins verb phrases: "has a, has b, and is c". */
    private fun joined(items: List<String>) = when (items.size) {
        1 -> items[0]
        2 -> "${items[0]} and ${items[1]}"
        else -> items.dropLast(1).joinToString(", ") + ", and " + items.last()
    }

    /**
     * A value in words. A count of the records that point at a record reads "the number of Fill records whose prescription is this.prescription and whose fillNumber is at or below this.fillNumber",
     * and a sum with a number reads "one more than ...". Every other value keeps the text of the condition printer.
     */
    private fun phrase(v: Value, names: (Placeholder) -> String): String {
        if (v is Arithmetic && (v.op == "+" || v.op == "-")) {
            fun whole(x: Value) = (x as? Literal)?.takeIf { it.kind == "integer" }?.text?.toLongOrNull()
            fun count(n: Long) = when (n) { 1L -> "one"; 2L -> "two"; else -> n.toString() }
            val right = whole(v.right)
            val left = whole(v.left)
            if (right != null && left == null) return "${count(right)} ${if (v.op == "+") "more" else "less"} than ${phrase(v.left, names)}"
            if (v.op == "+" && left != null && right == null) return "${count(left)} more than ${phrase(v.right, names)}"
        }
        if (v is Count) {
            val c = v.collection
            val source = c.source as? velle.prover.conditions.Related
            if (source != null && source.relationship.direction == velle.prover.conditions.Direction.BACKWARD) {
                val where = c.where
                val parts = if (where == null) emptyList() else if (where is And) where.parts else listOf(where)
                val tests = parts.map { elementTest(it, names) }
                if (tests.all { it != null }) {
                    val from = ConditionPrinter.value(source.from, names)
                    val all = listOf("whose ${source.relationship.field} is $from") + tests.map { "whose $it" }
                    return "the number of ${c.elementShape} records ${all.joinToString(" and ")}"
                }
            }
        }
        return ConditionPrinter.value(v, names)
    }

    /** A comparison of a field of the collection element with another value, as "fillNumber is at or below this.fillNumber". Null for any other condition. */
    private fun elementTest(c: Condition, names: (Placeholder) -> String): String? {
        if (c !is Compare) return null
        val field = c.left as? Field ?: return null
        if (field.of !is RecordValue || (field.of as RecordValue).record !is velle.prover.conditions.Element || field.derived) return null
        if ((c.right as? Field)?.of?.let { it is RecordValue && it.record is velle.prover.conditions.Element } == true) return null
        return "${field.name} ${verbOf(c.op)} ${phrase(c.right, names)}"
    }

    /**
     * The comparison written the same way whichever side the tableau read first: the record that the clause is about goes to the left, and a comparison between two other things
     * puts the side with the smaller text first. A comparison with an order (`<=`) keeps its meaning when the sides swap and the operator is mirrored.
     */
    private fun oriented(b: Branch, c: Condition, home: Int?, shortest: ShortestPaths): Condition {
        if (c !is Compare) return c
        fun text(v: Value) = ConditionPrinter.value(v) { p -> shortest.nameOf(b, p.id) }
        val swap = if (home != null) {
            val left = mentionedIn(c.left).contains(home)
            val right = mentionedIn(c.right).contains(home)
            right && !left
        } else c.op in listOf(CompareOp.EQ, CompareOp.NE) && text(c.left) > text(c.right)
        return if (swap) Compare(c.op.mirrored(), c.right, c.left) else c
    }

    private fun mentionedIn(v: Value): Set<Int> = mentioned(Compare(CompareOp.EQ, v, v))

    /** The comparisons of a field with a number that another comparison of the same field already implies. */
    private fun weaker(conds: List<Condition>): Set<Condition> {
        class Bound(val c: Compare, val left: Value, val op: CompareOp, val n: BigDecimal)
        val bounds = conds.mapNotNull { c ->
            if (c !is Compare) return@mapNotNull null
            val right = (c.right as? Literal)?.takeIf { it.kind == "integer" || it.kind == "decimal" }?.text?.toBigDecimalOrNull()
            if (right != null) Bound(c, c.left, c.op, right) else null
        }
        val out = mutableSetOf<Condition>()
        for (a in bounds) for (b in bounds) {
            if (a === b || a.left != b.left) continue
            // a implies b when every value that meets a meets b.
            val implies = when (a.op) {
                CompareOp.GT -> (b.op == CompareOp.GT && a.n >= b.n) || (b.op == CompareOp.GE && a.n >= b.n) || (b.op == CompareOp.NE && a.n >= b.n)
                CompareOp.GE -> (b.op == CompareOp.GE && a.n >= b.n) || (b.op == CompareOp.GT && a.n > b.n)
                CompareOp.LT -> (b.op == CompareOp.LT && a.n <= b.n) || (b.op == CompareOp.LE && a.n <= b.n) || (b.op == CompareOp.NE && a.n <= b.n)
                CompareOp.LE -> (b.op == CompareOp.LE && a.n <= b.n) || (b.op == CompareOp.LT && a.n < b.n)
                CompareOp.EQ -> false
                CompareOp.NE -> false
            }
            // The two comparisons imply each other only when they are equal, and then the first one stays.
            val mutual = a.op == b.op && a.n == b.n
            if (implies && (!mutual || bounds.indexOf(a) > bounds.indexOf(b))) out += b.c
        }
        return out
    }
}
