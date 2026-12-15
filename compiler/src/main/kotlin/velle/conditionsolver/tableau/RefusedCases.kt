package velle.conditionsolver.tableau

import velle.conditionsolver.conditions.And
import velle.conditionsolver.conditions.Arithmetic
import velle.conditionsolver.conditions.AtLeast
import velle.conditionsolver.conditions.AtMost
import velle.conditionsolver.conditions.Compare
import velle.conditionsolver.conditions.CompareOp
import velle.conditionsolver.conditions.Condition
import velle.conditionsolver.conditions.ConditionPrinter
import velle.conditionsolver.conditions.Conditions
import velle.conditionsolver.conditions.Count
import velle.conditionsolver.conditions.Defined
import velle.conditionsolver.conditions.DerivedHolds
import velle.conditionsolver.conditions.Field
import velle.conditionsolver.conditions.InRefinement
import velle.conditionsolver.conditions.Literal
import velle.conditionsolver.conditions.Not
import velle.conditionsolver.conditions.Or
import velle.conditionsolver.conditions.Placeholder
import velle.conditionsolver.conditions.Present
import velle.conditionsolver.conditions.RecordValue
import velle.conditionsolver.conditions.Rewriter
import velle.conditionsolver.conditions.Value
import java.math.BigDecimal

/*
 * The refused inputs of a finding, described as conditions in the terms of the spec.
 *
 * The tableau answers "can the end state be forbidden?" by building branches. A saturated branch that has no clash is a set of facts under which the
 * start of the finding ends forbidden. This file prints each such branch as one case. Three kinds of facts are left out, because the author knows them already:
 * the facts that only restate the trigger of the rule or the arrival of the act (they come from parts of the question that are not the written state),
 * the facts that come from the prohibitions (they hold in every settled state), and the facts that other printed facts imply (the definition of a refinement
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

/** The shortest path from the record that starts the rule to each node that a path reaches, found by the id of the node. */
private class ShortestPaths(private val pathByNode: Map<Int, String> = emptyMap()) {
    /** The shortest path to [node], or null when no path reaches the node. */
    fun pathTo(node: Int): String? = pathByNode[node]
}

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

    /** The refinement of the node that the branch shows to hold, with the facts that the definition of the refinement implies. Null when the branch shows none. */
    private fun refinementOf(branch: Branch, node: Int): Pair<String, Set<Condition>>? {
        val shape = branch.nodes.getValue(node).shape
        val base = model.basesOf(shape).singleOrNull() ?: shape
        var best: Pair<String, Set<Condition>>? = null
        for (name in model.refinements.keys) {
            if (model.basesOf(name).singleOrNull() != base || name == shape) continue
            val definition = try {
                val expanded = conditions.expanded(InRefinement(RecordValue(branch.placeholder(node)), name))
                Lowering.lower((expanded as? Defined)?.definition ?: expanded)
            } catch (exception: RuntimeException) { continue }
            val parts = if (definition is And) definition.parts else listOf(definition)
            if (parts.isEmpty() || !branch.holds(node, definition)) continue
            if (best == null || parts.size > best.second.size) best = name to parts.toSet()
        }
        return best
    }


    /** The shortest path to each node of the branch that [describe] last described. */
    private var shortestPaths = ShortestPaths()

    /** The name that a case uses for a node: the shortest path from the record that starts the rule, or the name that the branch gave. */
    private fun nameOf(branch: Branch, id: Int): String = shortestPaths.pathTo(branch.placeholder(id).id) ?: branch.nameOf(branch.placeholder(id))

    /**
     * The paths from the record that starts the rule to each node that the rule can reach through links (this.departing, this.fill.filledBy). Two paths to one node say that the
     * two fields lead to the same record.
     */
    private fun pathsFromRuleRecord(branch: Branch): HashMap<Int, MutableList<String>> {
        val aliases = HashMap<Int, MutableList<String>>()
        aliases[0] = mutableListOf("this")
        repeat(6) {
            for ((key, target) in branch.edges) for (ownerPath in aliases[key.first].orEmpty().toList()) {
                val path = "$ownerPath.${key.second}"
                val list = aliases.getOrPut(target) { mutableListOf() }
                if (path !in list && list.size < 6 && path.length < 80) list += path
            }
        }
        return aliases
    }

    /**
     * One case, as the clauses that describe it, or null when the branch shows nothing about the written state. [relevant] holds the numbers of the parts of the question
     * that say what the rule writes. A branch whose clauses are all dropped gives an empty list.
     */
    fun describe(branch: Branch, relevant: Set<Int>): List<String> {
        val live = branch.nodes.keys.toList()
        val aliases = pathsFromRuleRecord(branch)
        shortestPaths = ShortestPaths(aliases.mapValues { (_, paths) -> paths.minWithOrNull(compareBy({ it.length }, { it }))!! })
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
        val refinements = HashMap<Int, Pair<String, Set<Condition>>>()
        for (id in live) refinementOf(branch, id)?.let { refinements[id] = it }
        val implied = refinements.values.flatMap { it.second }.toSet()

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
        val others = LinkedHashMap<Int, MutableList<String>>()
        for (fact in kept) {
            val ids = mentioned(fact.cond).map { branch.placeholder(it).id }.filter { it in existential }
            val home = ids.maxOrNull()
            if (home != null) inCase += home
            val text = render(branch, fact.cond, home) ?: continue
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
            val kind = refinements[id]?.first ?: branch.nodes.getValue(id).shape
            val items = (perNode[id].orEmpty() + others[id].orEmpty()).distinct().sortedBy { it.startsWith("is a different record") }
            clauses += if (items.isEmpty()) "there is an existing $kind" else "an existing $kind ${joined(items)}"
        }
        return clauses
    }

    private fun isRecordNode(value: Value) = value is RecordValue && value.record is Placeholder

    /** Whether the branch has a link behind the field, which already says that an optional field holds a record. */
    private fun isLinked(branch: Branch, field: Field): Boolean {
        val owner = (field.of as? RecordValue)?.record as? Placeholder ?: return false
        return branch.edges.containsKey(branch.placeholder(owner.id).id to field.name)
    }

    /**
     * The text of one fact. A fact about [home] (the existing record that the clause is about) is a verb phrase that follows "an existing Shape", such as "has a slot at or below this.slot".
     * A fact about the whole case ([home] is null) is a full sentence. Null for a fact that has no useful text.
     */
    private fun render(branch: Branch, readCondition: Condition, home: Int?): String? {
        val condition = oriented(branch, readCondition, home)
        val names = { placeholder: Placeholder -> if (placeholder.id == home) "\u0001" else nameOf(branch, placeholder.id) }
        fun isHome(value: Value) = home != null && isRecordNode(value) && ((value as RecordValue).record as Placeholder).id == home
        fun homeField(value: Value): String? = (value as? Field)?.takeIf { isHome(it.of) && !it.derived }?.name
        if (condition is Compare && condition.op == CompareOp.NE && home != null && isRecordNode(condition.left) && isHome(condition.left)) {
            return "is a different record from ${phrase(condition.right, names)}"
        }
        if (condition is Compare && condition.op == CompareOp.NE && home != null && isRecordNode(condition.right) && isHome(condition.right)) {
            return "is a different record from ${phrase(condition.left, names)}"
        }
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
            condition is AtMost && condition.count == 0L && (condition.collection.source as? velle.conditionsolver.conditions.Related)?.let { isHome(it.from) } == true -> {
                val source = condition.collection.source as velle.conditionsolver.conditions.Related
                if (source.relationship.direction == velle.conditionsolver.conditions.Direction.BACKWARD) "is not the ${source.relationship.field} of any ${condition.collection.elementShape}"
                else "has no ${source.relationship.field}"
            }
            else -> {
                val whole = if (condition is AtMost) noRecords(condition, names) else if (condition is Compare) "${phrase(condition.left, names)} ${verbOf(condition.op)} ${phrase(condition.right, names)}" else ConditionPrinter.inline(condition, names)
                "is such that ${whole.replace("\u0001.", "its ").replace("\u0001", "it")}"
            }
        }
        return text.replace("\u0001.", "its ").replace("\u0001", "it")
    }

    private fun noRecords(atMost: AtMost, names: (Placeholder) -> String): String {
        val source = atMost.collection.source
        return if (source is velle.conditionsolver.conditions.Related && source.relationship.direction == velle.conditionsolver.conditions.Direction.BACKWARD)
            "no ${atMost.collection.elementShape} has ${ConditionPrinter.value(source.from, names)} as its ${source.relationship.field}"
        else if (source is velle.conditionsolver.conditions.Related) "${ConditionPrinter.value(source.from, names)} holds no ${atMost.collection.elementShape} in ${source.relationship.field}"
        else "there is no ${atMost.collection.elementShape}"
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
        if (value is Count) {
            val collection = value.collection
            val source = collection.source as? velle.conditionsolver.conditions.Related
            if (source != null && source.relationship.direction == velle.conditionsolver.conditions.Direction.BACKWARD) {
                val where = collection.where
                val parts = if (where == null) emptyList() else if (where is And) where.parts else listOf(where)
                val tests = parts.map { elementTest(it, names) }
                if (tests.all { it != null }) {
                    val from = ConditionPrinter.value(source.from, names)
                    val all = listOf("whose ${source.relationship.field} is $from") + tests.map { "whose $it" }
                    return "the number of ${collection.elementShape} records ${all.joinToString(" and ")}"
                }
            }
        }
        return ConditionPrinter.value(value, names)
    }

    /** A comparison of a field of the collection element with another value, as "fillNumber is at or below this.fillNumber". Null for any other condition. */
    private fun elementTest(condition: Condition, names: (Placeholder) -> String): String? {
        if (condition !is Compare) return null
        val field = condition.left as? Field ?: return null
        if (field.of !is RecordValue || (field.of as RecordValue).record !is velle.conditionsolver.conditions.Element || field.derived) return null
        if ((condition.right as? Field)?.of?.let { it is RecordValue && it.record is velle.conditionsolver.conditions.Element } == true) return null
        return "${field.name} ${verbOf(condition.op)} ${phrase(condition.right, names)}"
    }

    /**
     * The comparison written the same way whichever side the tableau read first: the record that the clause is about goes to the left, and a comparison between two other things
     * puts the side with the smaller text first. A comparison with an order (`<=`) keeps its meaning when the sides swap and the operator is mirrored.
     */
    private fun oriented(branch: Branch, condition: Condition, home: Int?): Condition {
        if (condition !is Compare) return condition
        fun text(value: Value) = ConditionPrinter.value(value) { placeholder -> nameOf(branch, placeholder.id) }
        val swap = if (home != null) {
            val left = mentionedIn(condition.left).contains(home)
            val right = mentionedIn(condition.right).contains(home)
            right && !left
        } else condition.op in listOf(CompareOp.EQ, CompareOp.NE) && text(condition.left) > text(condition.right)
        return if (swap) Compare(condition.op.mirrored(), condition.right, condition.left) else condition
    }

    private fun mentionedIn(value: Value): Set<Int> = mentioned(Compare(CompareOp.EQ, value, value))

    /** The comparisons of a field with a number that another comparison of the same field already implies. */
    private fun weaker(conds: List<Condition>): Set<Condition> {
        class Bound(val comparison: Compare, val left: Value, val op: CompareOp, val number: BigDecimal)
        val bounds = conds.mapNotNull { condition ->
            if (condition !is Compare) return@mapNotNull null
            val right = (condition.right as? Literal)?.takeIf { it.kind == "integer" || it.kind == "decimal" }?.text?.toBigDecimalOrNull()
            if (right != null) Bound(condition, condition.left, condition.op, right) else null
        }
        val out = mutableSetOf<Condition>()
        for (bound in bounds) for (otherBound in bounds) {
            if (bound === otherBound || bound.left != otherBound.left) continue
            // The bound implies the other bound when every value that meets the bound meets the other bound.
            val implies = when (bound.op) {
                CompareOp.GT -> (otherBound.op == CompareOp.GT && bound.number >= otherBound.number) || (otherBound.op == CompareOp.GE && bound.number >= otherBound.number - BigDecimal.ZERO) || (otherBound.op == CompareOp.NE && bound.number >= otherBound.number)
                CompareOp.GE -> (otherBound.op == CompareOp.GE && bound.number >= otherBound.number) || (otherBound.op == CompareOp.GT && bound.number > otherBound.number)
                CompareOp.LT -> (otherBound.op == CompareOp.LT && bound.number <= otherBound.number) || (otherBound.op == CompareOp.LE && bound.number <= otherBound.number) || (otherBound.op == CompareOp.NE && bound.number <= otherBound.number)
                CompareOp.LE -> (otherBound.op == CompareOp.LE && bound.number <= otherBound.number) || (otherBound.op == CompareOp.LT && bound.number < otherBound.number)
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
