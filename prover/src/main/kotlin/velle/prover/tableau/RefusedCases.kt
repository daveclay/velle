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
    private fun roots(entry: Entry, seen: MutableSet<Int> = HashSet()): Set<Int> {
        if (!seen.add(entry.seq)) return emptySet()
        entry.part?.let { return setOf(it) }
        return entry.causes.flatMap { roots(it, seen) }.toSet()
    }

    private fun mentioned(condition: Condition): Set<Int> {
        val found = LinkedHashSet<Int>()
        object : Rewriter() {
            override fun value(value: Value): Value {
                if (value is RecordValue && value.record is Placeholder) found += (value.record as Placeholder).id
                return super.value(value)
            }
        }.condition(condition)
        return found
    }

    /** The refinement [name] that a branch shows the node [node] to be in, with the facts that the definition of the refinement implies. */
    private data class NodeRefinement(val node: Int, val name: String, val impliedFacts: Set<Condition>)

    /** The refinement of the node that the branch shows to hold, with the facts that the definition of the refinement implies. Null when the branch shows none. */
    private fun refinementOf(branch: Branch, node: Int): NodeRefinement? {
        val shape = branch.nodes.getValue(node).shape
        val base = model.basesOf(shape).singleOrNull() ?: shape
        var best: NodeRefinement? = null
        for (name in model.refinements.keys) {
            if (model.basesOf(name).singleOrNull() != base || name == shape) continue
            val definition = try {
                val expanded = conditions.expanded(InRefinement(RecordValue(branch.placeholder(node)), name))
                Lowering.lower((expanded as? Defined)?.definition ?: expanded)
            } catch (exception: RuntimeException) { continue }
            val parts = if (definition is And) definition.parts else listOf(definition)
            if (parts.isEmpty() || !branch.holds(node, definition)) continue
            if (best == null || parts.size > best.impliedFacts.size) best = NodeRefinement(node, name, parts.toSet())
        }
        return best
    }


    /**
     * The shortest path from the record that starts the rule to each node of one branch that the rule reaches through links, such as
     * `this.fill.filledBy`. One description computes its own paths, so the name of a node never depends on a branch described before.
     */
    private class ShortestPaths(private val paths: List<NodePath>) {
        /** The name that a case uses for [id]: the shortest path to the node, or the name that [branch] gave the node. */
        fun nameOf(branch: Branch, id: Int): String {
            val node = branch.placeholder(id).id
            return paths.firstOrNull { nodePath -> nodePath.node == node }?.path ?: branch.nameOf(branch.placeholder(id))
        }
    }

    /** The shortest path, such as `this.fill.filledBy`, from the record that starts the rule to the node [node] of a branch. */
    private data class NodePath(val node: Int, val path: String)

    /**
     * One case, as the clauses that describe it. [relevant] holds the numbers of the parts of the question that say what the rule writes.
     * A branch that shows nothing about the written state, or whose clauses are all dropped, gives an empty list.
     */
    fun describe(branch: Branch, relevant: Set<Int>): List<String> {
        val live = branch.nodes.keys.toList()
        // The paths from the record that starts the rule to each node that the rule can reach through links (this.departing, this.fill.filledBy). Two paths to one node say that the
        // two fields lead to the same record.
        val aliases = HashMap<Int, MutableList<String>>()
        aliases[0] = mutableListOf("this")
        repeat(6) {
            for ((key, target) in branch.edges) for (knownPath in aliases[key.node].orEmpty().toList()) {
                val path = "$knownPath.${key.field}"
                val list = aliases.getOrPut(target) { mutableListOf() }
                if (path !in list && list.size < 6 && path.length < 80) list += path
            }
        }
        val shortest = ShortestPaths(aliases.map { (node, paths) -> NodePath(node, paths.minWithOrNull(compareBy({ it.length }, { it }))!!) })
        fun best(id: Int) = aliases[id]?.minWithOrNull(compareBy({ it.length }, { it })) ?: branch.nodes.getValue(id).name
        fun nameFor(id: Int, marked: Int?) = if (id == marked) "\u0001" else best(id)

        // Which existential nodes belong to the case: the nodes that a relevant part made, and the nodes that a relevant fact mentions.
        val facts = branch.entries().filter { (_, entry) -> roots(entry).any { it in relevant } }
        // A node that a path from the rule's record reaches is named by the path. Every other node is a record that the case says exists.
        val existential = live.filter { it != 0 && aliases[it].isNullOrEmpty() }
        // The records that a relevant equality made one record: every comparison of a record with itself is what is left of such an equality after the merge.
        val identical = facts.mapNotNull { (_, entry) ->
            val condition = entry.cond
            if (condition is Compare && condition.op == CompareOp.EQ && condition.left == condition.right && isRecordNode(condition.left)) ((condition.left as RecordValue).record as Placeholder).id else null
        }.toSet()
        val inCase = LinkedHashSet<Int>()
        for (id in existential) if (branch.creatorOf(id)?.let { creator -> roots(creator).any { it in relevant } } == true) inCase += id
        // A fact that is a leaf of the definition of a refinement is implied by the name of the refinement.
        val refinements = live.mapNotNull { id -> refinementOf(branch, id) }
        val implied = refinements.flatMap { refinement -> refinement.impliedFacts }.toSet()

        class Fact(val cond: Condition, val owner: Int)
        val leaves = mutableListOf<Fact>()
        for ((node, entry) in facts) {
            val condition = entry.cond
            if (condition is And || condition is Or || condition is AtLeast || condition is Defined || condition is DerivedHolds) continue
            if (condition in implied) continue
            if (condition is Compare && condition.left == condition.right) continue
            if (condition is Compare && condition.op == CompareOp.EQ && isRecordNode(condition.left) && isRecordNode(condition.right)) continue
            if (condition is Present && (condition.value as? Field)?.let { field -> isLinked(branch, field) } == true) continue
            if (condition is AtMost && (condition.count != 0L || condition.collection.where != null)) continue
            if (condition is Not && (condition.inner is Defined)) continue
            leaves += Fact(condition, node)
        }
        val ordered = leaves.distinctBy { it.cond }
        val dropped = weaker(ordered.map { it.cond })
        val kept = ordered.filter { it.cond !in dropped }

        val general = mutableListOf<String>()
        val perNode = LinkedHashMap<Int, MutableList<String>>()
        val differentRecords = LinkedHashMap<Int, MutableList<String>>()
        for (fact in kept) {
            val ids = mentioned(fact.cond).map { branch.placeholder(it).id }.filter { it in existential }
            val home = ids.maxOrNull()
            if (home != null) inCase += home
            val differentRecord = home?.let { differentRecordText(branch, fact.cond, it, shortest) }
            if (home != null && differentRecord != null) {
                differentRecords.getOrPut(home) { mutableListOf() } += differentRecord
                continue
            }
            val text = render(branch, fact.cond, home, shortest) ?: continue
            if (home == null) general += text else perNode.getOrPut(home) { mutableListOf() } += text
        }

        // Links of a record that the case says exists: a field that leads to a record other than a fresh one.
        for ((key, target) in branch.edges) {
            val (owner, field) = key
            if (owner !in existential || owner !in inCase) continue
            if (target in existential && branch.nodes[target]?.name == "${branch.nodes.getValue(owner).name}.$field") continue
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
            val kind = refinements.firstOrNull { refinement -> refinement.node == id }?.name ?: branch.nodes.getValue(id).shape
            // The clauses that say the record is a different record from another come last.
            val items = perNode[id].orEmpty().distinct() + differentRecords[id].orEmpty().distinct()
            clauses += if (items.isEmpty()) "there is an existing $kind" else "an existing $kind ${joined(items)}"
        }
        return clauses
    }

    private fun isRecordNode(value: Value) = value is RecordValue && value.record is Placeholder

    /** Whether the branch has a link behind the field, which already says that an optional field holds a record. */
    private fun isLinked(branch: Branch, field: Field): Boolean {
        val owner = (field.of as? RecordValue)?.record as? Placeholder ?: return false
        return branch.edges.containsKey(NodeField(branch.placeholder(owner.id).id, field.name))
    }

    /**
     * The verb phrase of a fact about [home] that says the existing record is a different record from another, such as "is a different record from
     * this.owner", or null when the fact says something else.
     */
    private fun differentRecordText(branch: Branch, fact: Condition, home: Int, shortest: ShortestPaths): String? {
        val condition = oriented(branch, fact, home, shortest)
        val names = { placeholder: Placeholder -> if (placeholder.id == home) "\u0001" else shortest.nameOf(branch, placeholder.id) }
        fun isHome(value: Value) = isRecordNode(value) && ((value as RecordValue).record as Placeholder).id == home
        if (condition !is Compare || condition.op != CompareOp.NE) return null
        if (isRecordNode(condition.left) && isHome(condition.left)) return "is a different record from ${phrase(condition.right, names)}"
        if (isRecordNode(condition.right) && isHome(condition.right)) return "is a different record from ${phrase(condition.left, names)}"
        return null
    }

    /**
     * The text of one fact that [differentRecordText] does not give. A fact about [home] (the existing record that the clause is about) is a verb phrase that follows "an existing Shape", such as "has a slot at or below this.slot".
     * A fact about the whole case ([home] is null) is a full sentence. Null for a fact that has no useful text.
     */
    private fun render(branch: Branch, fact: Condition, home: Int?, shortest: ShortestPaths): String? {
        val condition = oriented(branch, fact, home, shortest)
        val names = { placeholder: Placeholder -> if (placeholder.id == home) "\u0001" else shortest.nameOf(branch, placeholder.id) }
        fun isHome(value: Value) = home != null && isRecordNode(value) && ((value as RecordValue).record as Placeholder).id == home
        fun homeField(value: Value): String? = (value as? Field)?.takeIf { isHome(it.of) && !it.derived }?.name
        if (home == null) {
            return when {
                condition is Not && condition.inner is InRefinement -> "${phrase((condition.inner as InRefinement).record, names)} is not ${article((condition.inner as InRefinement).name)}"
                condition is Not && condition.inner is Present -> "${phrase((condition.inner as Present).value, names)} is none"
                condition is AtMost -> noRecords(condition, names)
                condition is Compare -> "${phrase(condition.left, names)} ${verbOf(condition.op)} ${phrase(condition.right, names)}"
                else -> ConditionPrinter.inline(condition, names)
            }
        }
        val text = when {
            condition is Compare && homeField(condition.left) != null && !mentionedIn(condition.right).contains(home) ->
                "has ${article(homeField(condition.left)!!)} ${wordsOf(condition.op)} ${phrase(condition.right, names)}"
            condition is Not && condition.inner is InRefinement && isHome((condition.inner as InRefinement).record) -> "is not ${article((condition.inner as InRefinement).name)}"
            condition is Not && condition.inner is Present && homeField((condition.inner as Present).value) != null -> "has no ${homeField((condition.inner as Present).value)}"
            condition is AtMost && condition.count == 0L && (condition.collection.source as? velle.prover.conditions.Related)?.let { isHome(it.from) } == true -> {
                val source = condition.collection.source as velle.prover.conditions.Related
                if (source.relationship.direction == velle.prover.conditions.Direction.BACKWARD) "is not the ${source.relationship.field} of any ${condition.collection.elementShape}"
                else "has no ${source.relationship.field}"
            }
            else -> {
                val whole = if (condition is AtMost) noRecords(condition, names) else if (condition is Compare) "${phrase(condition.left, names)} ${verbOf(condition.op)} ${phrase(condition.right, names)}" else ConditionPrinter.inline(condition, names)
                "is such that ${whole.replace("\u0001.", "its ").replace("\u0001", "it")}"
            }
        }
        return text.replace("\u0001.", "its ").replace("\u0001", "it")
    }

    private fun noRecords(condition: AtMost, names: (Placeholder) -> String): String {
        val source = condition.collection.source
        return if (source is velle.prover.conditions.Related && source.relationship.direction == velle.prover.conditions.Direction.BACKWARD)
            "no ${condition.collection.elementShape} has ${ConditionPrinter.value(source.from, names)} as its ${source.relationship.field}"
        else if (source is velle.prover.conditions.Related) "${ConditionPrinter.value(source.from, names)} holds no ${condition.collection.elementShape} in ${source.relationship.field}"
        else "there is no ${condition.collection.elementShape}"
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
    private fun phrase(value: Value, names: (Placeholder) -> String): String {
        if (value is Arithmetic && (value.op == "+" || value.op == "-")) {
            fun whole(operand: Value) = (operand as? Literal)?.takeIf { it.kind == "integer" }?.text?.toLongOrNull()
            fun count(number: Long) = when (number) { 1L -> "one"; 2L -> "two"; else -> number.toString() }
            val right = whole(value.right)
            val left = whole(value.left)
            if (right != null && left == null) return "${count(right)} ${if (value.op == "+") "more" else "less"} than ${phrase(value.left, names)}"
            if (value.op == "+" && left != null && right == null) return "${count(left)} more than ${phrase(value.right, names)}"
        }
        if (value is Count) countPhrase(value.collection, names)?.let { return it }
        return ConditionPrinter.value(value, names)
    }

    /** A count of the records that point at a record, in words, or null when the collection is not of that kind or its filter does not read as words. */
    private fun countPhrase(collection: velle.prover.conditions.Collection, names: (Placeholder) -> String): String? {
        val source = collection.source as? velle.prover.conditions.Related ?: return null
        if (source.relationship.direction != velle.prover.conditions.Direction.BACKWARD) return null
        val where = collection.where
        val parts = if (where == null) emptyList() else if (where is And) where.parts else listOf(where)
        val tests = parts.map { elementTest(it, names) }
        if (!tests.all { it != null }) return null
        val from = ConditionPrinter.value(source.from, names)
        val all = listOf("whose ${source.relationship.field} is $from") + tests.map { "whose $it" }
        return "the number of ${collection.elementShape} records ${all.joinToString(" and ")}"
    }

    /** A comparison of a field of the collection element with another value, as "fillNumber is at or below this.fillNumber". Null for any other condition. */
    private fun elementTest(condition: Condition, names: (Placeholder) -> String): String? {
        if (condition !is Compare) return null
        val field = condition.left as? Field ?: return null
        if (field.of !is RecordValue || (field.of as RecordValue).record !is velle.prover.conditions.Element || field.derived) return null
        if ((condition.right as? Field)?.of?.let { it is RecordValue && it.record is velle.prover.conditions.Element } == true) return null
        return "${field.name} ${verbOf(condition.op)} ${phrase(condition.right, names)}"
    }

    /**
     * The comparison written the same way whichever side the tableau read first: the record that the clause is about goes to the left, and a comparison between two other things
     * puts the side with the smaller text first. A comparison with an order (`<=`) keeps its meaning when the sides swap and the operator is mirrored.
     */
    private fun oriented(branch: Branch, condition: Condition, home: Int?, shortest: ShortestPaths): Condition {
        if (condition !is Compare) return condition
        fun text(value: Value) = ConditionPrinter.value(value) { placeholder -> shortest.nameOf(branch, placeholder.id) }
        val swap = if (home != null) {
            val left = mentionedIn(condition.left).contains(home)
            val right = mentionedIn(condition.right).contains(home)
            right && !left
        } else condition.op in listOf(CompareOp.EQ, CompareOp.NE) && text(condition.left) > text(condition.right)
        return if (swap) Compare(condition.op.mirrored(), condition.right, condition.left) else condition
    }

    private fun mentionedIn(value: Value): Set<Int> = mentioned(Compare(CompareOp.EQ, value, value))

    /** The comparisons of a field with a number that another comparison of the same field already implies. */
    private fun weaker(factConditions: List<Condition>): Set<Condition> {
        class Bound(val comparison: Compare, val left: Value, val op: CompareOp, val number: BigDecimal)
        val bounds = factConditions.mapNotNull { condition ->
            if (condition !is Compare) return@mapNotNull null
            val right = (condition.right as? Literal)?.takeIf { it.kind == "integer" || it.kind == "decimal" }?.text?.toBigDecimalOrNull()
            if (right != null) Bound(condition, condition.left, condition.op, right) else null
        }
        val out = mutableSetOf<Condition>()
        for (bound in bounds) for (otherBound in bounds) {
            if (bound === otherBound || bound.left != otherBound.left) continue
            // The bound implies the other bound when every value that meets the bound meets the other bound.
            val implies = when (bound.op) {
                CompareOp.GT ->
                    (otherBound.op == CompareOp.GT && bound.number >= otherBound.number) ||
                        (otherBound.op == CompareOp.GE && bound.number >= otherBound.number) ||
                        (otherBound.op == CompareOp.NE && bound.number >= otherBound.number)
                CompareOp.GE ->
                    (otherBound.op == CompareOp.GE && bound.number >= otherBound.number) ||
                        (otherBound.op == CompareOp.GT && bound.number > otherBound.number)
                CompareOp.LT ->
                    (otherBound.op == CompareOp.LT && bound.number <= otherBound.number) ||
                        (otherBound.op == CompareOp.LE && bound.number <= otherBound.number) ||
                        (otherBound.op == CompareOp.NE && bound.number <= otherBound.number)
                CompareOp.LE ->
                    (otherBound.op == CompareOp.LE && bound.number <= otherBound.number) ||
                        (otherBound.op == CompareOp.LT && bound.number < otherBound.number)
                CompareOp.EQ -> false
                CompareOp.NE -> false
            }
            // The two comparisons imply each other only when they are equal, and then the first one stays.
            val mutual = bound.op == otherBound.op && bound.number == otherBound.number
            if (implies && (!mutual || bounds.indexOf(bound) > bounds.indexOf(otherBound))) out += otherBound.comparison
        }
        return out
    }
}
