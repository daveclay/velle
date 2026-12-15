package velle.conditionsolver.tableau

import velle.conditionsolver.conditions.Arithmetic
import velle.conditionsolver.conditions.Collection
import velle.conditionsolver.conditions.Compare
import velle.conditionsolver.conditions.CompareOp
import velle.conditionsolver.conditions.Condition
import velle.conditionsolver.conditions.Conditions
import velle.conditionsolver.conditions.Count
import velle.conditionsolver.conditions.Field
import velle.conditionsolver.conditions.InRefinement
import velle.conditionsolver.conditions.Literal
import velle.conditionsolver.conditions.Not
import velle.conditionsolver.conditions.Now
import velle.conditionsolver.conditions.Placeholder
import velle.conditionsolver.conditions.Present
import velle.conditionsolver.conditions.RecordValue
import velle.conditionsolver.conditions.Rewriter
import velle.conditionsolver.conditions.Subject
import velle.conditionsolver.conditions.Sum
import velle.conditionsolver.conditions.Today
import velle.conditionsolver.conditions.Value
import velle.conditionsolver.conditions.mayBeAbsent
import velle.conditionsolver.conditions.negate
import java.math.BigDecimal
import java.math.MathContext
import velle.VType

/*
 * Closing the collections of a finished branch, so that the branch can be shown possible by a concrete example.
 *
 * A branch that reads a count or a sum is never exact, because the tableau cannot show that records exist whose
 * values add up to a chosen total. The closing step answers by treating the records of the branch as the whole database. Every
 * collection that the branch reads then holds exactly the records of the branch that belong to the collection, so a count is a
 * whole number that the branch fixes, and a sum is a sum of fields of known records. The step decides, for each record and each
 * filter that a count or a sum reads, whether the record meets the filter (the search branches on the answer), turns the counts and
 * sums into exact linear facts, solves the facts, builds a finite example from the branch and the solution, and asks the evaluator
 * (see Evaluator.kt) whether the example meets every part of the question and every prohibition in use. Only an example that the
 * evaluator accepts makes the branch possible.
 */

/** Why the closing step did not produce a checked example. */
internal enum class ClosingFailure(val label: String) {
    INFEASIBLE("the closed collections cannot meet the comparisons"),
    NO_WITNESS("no whole-number values were found for the closed collections"),
    UNREADABLE("a collection or a value could not be read as records and numbers"),
    REJECTED("the evaluator rejected the example"),
    UNEVALUABLE("the evaluator could not decide something about the example"),
    LIMIT("a limit of the closing step was reached"),
}

/** The closing step cannot state a count or a sum exactly. */
internal class CannotClose(val kind: ClosingFailure, why: String) : RuntimeException(why, null, false, false)

/** The answer of the linear reasoning for a closed branch. */
internal sealed interface ClosedSolution {
    class Solved(val values: Map<Value, Rational>) : ClosedSolution
    class Unsolved(val kind: ClosingFailure, val why: String) : ClosedSolution
}

/** The result of trying to turn a finished branch into a checked example. */
internal sealed interface ClosingOutcome {
    class Closed(val example: Example) : ClosingOutcome
    class Failed(val kind: ClosingFailure, val why: String, val example: Example? = null) : ClosingOutcome
}

/** What the search must do to a branch before the branch can be closed. */
internal sealed interface ClosingStep {
    /** Decide, for the node [node], which of the [options] holds. The search tries each option in turn. */
    class Decide(val node: Int, val options: List<Condition>) : ClosingStep

    /** Make the record that an optional link, decided to be present, leads to. */
    data object Materialize : ClosingStep

    /** Treat the nodes [firstNode] and [secondNode] as one record, because the branch says that the two records are equal. */
    class Merge(val firstNode: Int, val secondNode: Int) : ClosingStep

    /** Put every other member of a selection's collection strictly behind the selected record, so that the example has no tie. */
    data object Order : ClosingStep

    /** Make the nodes that the value [value], written about [node], reads through optional record fields. */
    class Reach(val node: Int, val value: Value) : ClosingStep
}

/** What the linear reasoning needs to state a closed branch exactly. */
internal interface Closure {
    /** The exact value of the count or sum [atom], as a linear expression, with a sentence that says why. */
    fun expression(analysis: ValueAnalysis, atom: Value, linearizer: Linearizer): Pair<Lin, String>

    /** Extra equalities, each saying that an expression is zero, that fix one factor of every product to a small number. */
    fun pins(atoms: List<Atom>, linearizer: Linearizer): List<Pair<Lin, String>>
}

/** The highest pin variant that [Closer.close] tries after the evaluator rejects an example with a product in it. */
private const val MAX_PIN_VARIANT = 6

/** The most combinations of shapes for the nodes of unions that [Closer] tries for one solution. */
private const val MAX_SHAPE_CHOICES = 24

/**
 * Closes the finished branches of one question. [prohibitions] are the prohibitions in use, and every record of an example must
 * meet them. [rowCap] limits the elimination, as everywhere else.
 */
internal class Closer(
    private val conditions: Conditions,
    private val prohibitions: ProhibitionSet,
    reading: AbsentMembership,
    private val rowCap: Int,
) {
    private val evaluator = Evaluator(conditions, reading)

    /** A field [field] of the shape [shape]. */
    private data class ShapeField(val shape: String, val field: String)

    /**
     * The value of each field of an element, written about `this` with derived values replaced by their definitions, kept once
     * the value has been read. A field that could not be read is kept as null, and is read again when asked for again.
     */
    private class ElementValues {
        private val valueByShapeField = HashMap<ShapeField, Value?>()

        /** The value kept for [shapeField], or the one that [reading] gives, which is then kept. */
        fun valueOf(shapeField: ShapeField, reading: () -> Value?): Value? = valueByShapeField.getOrPut(shapeField, reading)
    }

    // ── Which collections the branch reads ──────────────────────────────────

    private class CollectionFinder : Rewriter() {
        val found = LinkedHashSet<Collection>()
        override fun value(value: Value): Value {
            if (depth == 0) {
                if (value is Count) found.add(value.collection)
                if (value is Sum) found.add(value.collection)
            }
            return super.value(value)
        }
    }

    /** Whether the branch has an equality or inequality between two records, which the closing step can settle with an example. */
    fun comparesRecords(branch: Branch): Boolean = branch.entries().any { (_, entry) ->
        val comparison = (entry.cond as? Not)?.inner ?: entry.cond
        comparison is Compare && (comparison.left as? RecordValue)?.record is Placeholder && (comparison.right as? RecordValue)?.record is Placeholder
    }

    /** The collections that a count or a sum of the branch reads, in the order that the branch first reads them. */
    fun readCollections(branch: Branch): List<Collection> {
        val finder = CollectionFinder()
        for ((_, entry) in branch.entries()) finder.condition(entry.cond)
        return finder.found.toList()
    }

    // ── Decisions ───────────────────────────────────────────────────────────

    /** The field of an element of a shape, written about `this`, with derived values replaced by their definitions. */
    private val elementValues = ElementValues()

    private fun elementValue(shape: String, field: String): Value? = elementValues.valueOf(ShapeField(shape, field)) {
        val info = runCatching { conditions.model.membersOf(shape)[field] }.getOrNull() ?: return@valueOf null
        val member = Field(RecordValue(Subject(shape)), info.owner, field, info.type, info.derived != null)
        (conditions.expanded(Compare(CompareOp.GE, member, Literal("integer", "0"))) as? Compare)?.left
    }

    /** The summed field of the member [member], as a value about the node, with every record on the way read from the branch as far as the branch holds it. */
    private fun memberValue(branch: Branch, shape: String, field: String, member: Int): Value? =
        elementValue(shape, field)?.let { branch.canonicalValue(Grounder(subject = branch.placeholder(member)).value(it), create = false) }

    /** The sums of the branch, so that the fields that they add up can be decided. */
    private class SumFinder : Rewriter() {
        val found = LinkedHashSet<Sum>()
        override fun value(value: Value): Value {
            if (depth == 0 && value is Sum) found.add(value)
            return super.value(value)
        }
    }

    /**
     * The next change that the branch needs before it can be closed, or null when the branch is ready. A change is one of:
     * making the record behind an optional link, deciding whether a member meets the filter of a collection that a count or a sum
     * reads, making the records that the summed field of a member reads through optional links, and deciding that a summed
     * optional field is present.
     */
    fun nextStep(branch: Branch): ClosingStep? {
        if (branch.hasUnmaterializedPresence()) return ClosingStep.Materialize
        for ((_, entry) in branch.entries()) sameRecordNodes(entry.cond)?.let { (firstNode, secondNode) -> return ClosingStep.Merge(firstNode.id, secondNode.id) }
        if (branch.hasLooseOrder()) return ClosingStep.Order
        for (collection in readCollections(branch)) {
            val resolved = branch.resolveSource(collection, create = false) ?: continue
            for (member in branch.members(resolved)) {
                val where = branch.instantiate(resolved, member) ?: continue
                val notWhere = negate(where)
                if (!branch.holds(member, where) && !branch.holds(member, notWhere)) return ClosingStep.Decide(member, listOf(where, notWhere))
            }
        }
        val sums = SumFinder().also { finder -> branch.entries().forEach { finder.condition(it.second.cond) } }.found
        if (sums.isEmpty()) return null
        val analysis = ValueAnalysis(branch, rowCap)
        for (sum in sums) {
            val field = sum.field ?: continue
            val resolved = branch.resolveSource(sum.collection, create = false) ?: continue
            for (member in qualifying(branch, resolved)) {
                val value = memberValue(branch, sum.collection.elementShape, field, member) ?: continue
                if (needsReach(branch, value)) return ClosingStep.Reach(member, elementValue(sum.collection.elementShape, field)!!)
                if (mayBeAbsent(value) && !analysis.isPresent(value) && !analysis.isAbsent(value)) {
                    return ClosingStep.Decide(member, listOf(Present(value)))
                }
            }
        }
        return null
    }

    /** Whether reading [value] would make a node, or needs a decision about an optional link first. */
    private fun needsReach(branch: Branch, value: Value): Boolean {
        if (!mentionsRecordField(Compare(CompareOp.EQ, value, value))) return false
        val trial = branch.copy()
        return try {
            trial.canonicalValue(value, create = true)
            trial.nodes.size != branch.nodes.size
        } catch (needsPresence: NeedsPresence) {
            true
        } catch (clash: Clash) {
            false
        }
    }

    /** The members of the resolved collection that meet the filter, or every member when the collection has no filter. */
    private fun qualifying(branch: Branch, resolved: velle.conditionsolver.conditions.Collection): List<Int> =
        branch.members(resolved).filter { member ->
            val where = branch.instantiate(resolved, member)
            where == null || branch.holds(member, where)
        }

    /** Applies the step [step] to the branch [branch]. Used as the action of the search. */
    fun apply(branch: Branch, step: ClosingStep.Reach) {
        branch.canonicalValue(Grounder(subject = branch.placeholder(step.node)).value(step.value), create = true)
    }

    /** The branches that add one more member to a collection that a count or a sum of [branch] reads, one for each collection. */
    fun memberAdditions(branch: Branch): List<Pair<Int, Collection>> =
        readCollections(branch).mapIndexedNotNull { collectionIndex, collection ->
            if (collectionIndex < branch.lastExtraIndex) return@mapIndexedNotNull null
            branch.resolveSource(collection, create = false)?.let { collectionIndex to it }
        }

    // ── Closing ─────────────────────────────────────────────────────────────

    /**
     * The exact facts about a branch in which every collection holds the members that the branch gives it. A pin variant above zero
     * also fixes one factor of every product of two values to a small number, so that the product becomes linear.
     */
    private inner class BranchClosure(private val branch: Branch, private val variant: Int) : Closure {
        override fun expression(analysis: ValueAnalysis, atom: Value, linearizer: Linearizer): Pair<Lin, String> {
            val collection = if (atom is Count) atom.collection else (atom as Sum).collection
            val resolved = branch.resolveSource(collection, create = false)
            val members = when {
                resolved != null -> branch.members(resolved).map { member ->
                    val where = branch.instantiate(resolved, member)
                    when {
                        where == null || branch.holds(member, where) -> member to true
                        branch.holds(member, negate(where)) -> member to false
                        else -> throw CannotClose(ClosingFailure.UNREADABLE, "${branch.nodes.getValue(member).name} is not decided to meet or to miss the filter of a collection")
                    }
                }
                branch.isAbsentSource(collection) -> emptyList()
                else -> throw CannotClose(ClosingFailure.UNREADABLE, "a collection of ${collection.elementShape} records could not be read from the branch")
            }
            val inside = members.filter { it.second }.map { it.first }
            val zero = Lin(Kind.NUM, Rational.ZERO, emptyMap())
            if (atom is Count) {
                val memberCount = inside.size.toLong()
                return Lin(Kind.NUM, Rational.of(memberCount), emptyMap()) to "${branch.say(atom)} is $memberCount in the closed example, which holds ${inside.size} ${collection.elementShape} records of the collection"
            }
            val sum = atom as Sum
            val field = sum.field ?: throw CannotClose(ClosingFailure.UNREADABLE, "a sum has no field")
            var total = zero
            val named = ArrayList<String>()
            for (member in inside) {
                val value = memberValue(branch, collection.elementShape, field, member)
                    ?: throw CannotClose(ClosingFailure.UNREADABLE, "the field $field of ${collection.elementShape} could not be read")
                if (mayBeAbsent(value)) {
                    if (analysis.isAbsent(value)) continue
                    if (!analysis.isPresent(value)) throw CannotClose(ClosingFailure.UNREADABLE, "it is not decided whether $field is present")
                }
                val term = linearizer.lin(value)
                if (term == null || term.kind != Kind.NUM) throw CannotClose(ClosingFailure.UNREADABLE, "the field $field of ${collection.elementShape} is not a number that the reasoning reads")
                total += term
                named += branch.nodes.getValue(member).name
            }
            val note = if (named.isEmpty()) "${branch.say(atom)} is 0 in the closed example, which holds no ${collection.elementShape} record of the collection"
            else "${branch.say(atom)} is the total of $field over ${named.joinToString(", ")}, the records that the closed example holds in the collection"
            return total to note
        }

        override fun pins(atoms: List<Atom>, linearizer: Linearizer): List<Pair<Lin, String>> {
            if (variant == 0) return emptyList()
            val pinnedNumber = Rational.of(((variant + 1) / 2).toLong())
            val right = variant % 2 == 1
            val out = ArrayList<Pair<Lin, String>>()
            for (atom in atoms) {
                val product = atom.value as? Arithmetic ?: continue
                if (product.op != "*") continue
                val leftLin = linearizer.lin(product.left) ?: continue
                val rightLin = linearizer.lin(product.right) ?: continue
                val (pinned, other) = if (right) rightLin to leftLin else leftLin to rightLin
                val unknown = linearizer.lin(product) ?: continue
                out += (pinned - Lin(Kind.NUM, pinnedNumber, emptyMap())) to "the ${if (right) "right" else "left"} factor of ${branch.say(product)} is ${pinnedNumber.toPlain()} in the closed example"
                out += (unknown - other.scaled(pinnedNumber)) to "${branch.say(product)} is then ${pinnedNumber.toPlain()} times the other factor"
            }
            return out
        }
    }

    /**
     * Tries to turn the finished branch [branch] into an example that meets every part of the question [parts] (written about `this`,
     * the record with the id 0) and every prohibition in use. When the evaluator rejects an example that has a product in it, the
     * step tries again with one factor of every product fixed to 1, 2, or 3, because the linear reasoning cannot see how a product
     * relates to the two values.
     */
    fun close(branch: Branch, parts: List<Condition>): ClosingOutcome {
        var firstFailure: ClosingOutcome.Failed? = null
        for (variant in 0..MAX_PIN_VARIANT) {
            val solved = ValueAnalysis(branch, rowCap, BranchClosure(branch, variant)).closedSolution()
            val outcome: ClosingOutcome = when (solved) {
                is ClosedSolution.Unsolved -> ClosingOutcome.Failed(solved.kind, solved.why)
                is ClosedSolution.Solved -> checked(branch, solved.values, parts)
            }
            if (outcome is ClosingOutcome.Closed) return outcome
            if (firstFailure == null) firstFailure = outcome as ClosingOutcome.Failed
            val hasProduct = (solved as? ClosedSolution.Solved)?.values?.keys?.any { it is Arithmetic && it.op == "*" } == true
            // Without a product, another pin variant changes nothing. An unsolved variant above zero only says that the pin does not fit.
            if (variant == 0 && !hasProduct) return outcome
            if (variant == 0 && solved is ClosedSolution.Unsolved) return outcome
        }
        return firstFailure!!
    }

    /** The example for a finished branch that holds no count or sum, built from the witness of its comparisons, and checked. */
    fun exactExample(branch: Branch, parts: List<Condition>): ClosingOutcome =
        when (val solved = ValueAnalysis(branch, rowCap).closedSolution()) {
            is ClosedSolution.Unsolved -> ClosingOutcome.Failed(solved.kind, solved.why)
            is ClosedSolution.Solved -> checked(branch, solved.values, parts)
        }

    private fun checked(branch: Branch, values: Map<Value, Rational>, parts: List<Condition>): ClosingOutcome {
        // A node of a union of shapes may take any of several shapes, and the evaluator is the judge of which shape gives an example that holds.
        val candidates = branch.nodes.values.associate { it.id to ExampleBuilder(branch, conditions, values).candidateShapes(it) }.filterValues { it.size > 1 }
        var firstFailure: ClosingOutcome.Failed? = null
        for (choice in combinations(candidates)) {
            // The example of an act names a record for each required link that the branch leaves open, so that a reader can replay the act. When such an example
            // does not meet every part and every prohibition, or cannot be built, the example without the filled links is tried.
            val filled = try { ExampleBuilder(branch, conditions, values, choice, fillActs = true).build() } catch (cannotClose: CannotClose) { null }
            if (filled != null && check(filled, parts) == null) return ClosingOutcome.Closed(filled)
            val example = try {
                ExampleBuilder(branch, conditions, values, choice).build()
            } catch (cannotClose: CannotClose) {
                return ClosingOutcome.Failed(cannotClose.kind, cannotClose.message ?: "the example could not be built")
            }
            val failure = check(example, parts) ?: return ClosingOutcome.Closed(example)
            if (firstFailure == null) firstFailure = failure
        }
        return firstFailure!!
    }

    /** The choices of one shape for each node, in order, at most [MAX_SHAPE_CHOICES] of them. The first choice picks the first shape of every node. */
    private fun combinations(candidates: Map<Int, List<String>>): List<Map<Int, String>> {
        val out = ArrayList<Map<Int, String>>()
        val nodes = candidates.keys.toList()
        val shapeIndexes = IntArray(nodes.size)
        while (out.size < MAX_SHAPE_CHOICES) {
            out += nodes.indices.associate { nodes[it] to candidates.getValue(nodes[it])[shapeIndexes[it]] }
            var nodeIndex = nodes.size - 1
            while (nodeIndex >= 0 && ++shapeIndexes[nodeIndex] == candidates.getValue(nodes[nodeIndex]).size) { shapeIndexes[nodeIndex] = 0; nodeIndex-- }
            if (nodeIndex < 0) break
        }
        return out
    }

    /** Null when the example meets every part and every prohibition, and otherwise the failure. A rejection names the example. */
    fun check(example: Example, parts: List<Condition>): ClosingOutcome.Failed? {
        val failure = checkParts(example, parts) ?: return null
        if (failure.kind != ClosingFailure.REJECTED) return ClosingOutcome.Failed(failure.kind, failure.why, example)
        val shown = example.toString().lines().joinToString("; ")
        return ClosingOutcome.Failed(failure.kind, "${failure.why}. The example was: ${if (shown.length > 600) shown.take(597) + "..." else shown}", example)
    }

    private fun checkParts(example: Example, parts: List<Condition>): ClosingOutcome.Failed? {
        parts.forEachIndexed { partIndex, part ->
            when (evaluator.holds(example, 0, part)) {
                true -> {}
                false -> return ClosingOutcome.Failed(ClosingFailure.REJECTED, "part ${partIndex + 1} of the question does not hold for the subject of the example")
                null -> return ClosingOutcome.Failed(ClosingFailure.UNEVALUABLE, "part ${partIndex + 1} of the question: ${evaluator.why}")
            }
        }
        for (record in example.records) {
            for (prohibition in prohibitions.appliesTo(conditions.model, record.shape)) {
                when (evaluator.holds(example, record.id, prohibition.negated)) {
                    true -> {}
                    false -> return ClosingOutcome.Failed(ClosingFailure.REJECTED, "the prohibition ${prohibition.label} is broken by record #${record.id} (${record.shape})")
                    null -> return ClosingOutcome.Failed(ClosingFailure.UNEVALUABLE, "the prohibition ${prohibition.label} for record #${record.id}: ${evaluator.why}")
                }
            }
        }
        return null
    }
}

/**
 * Builds a finite example from a finished branch and the values that the linear reasoning chose. Each node of the branch becomes a
 * record. A link of the branch becomes a link of the record. A stored field that some unknown of the solution stands for gets the value of
 * the unknown, a text gets a fresh text unless an equality in the branch ties the text to a literal or to another text, a boolean
 * gets the value that the branch holds, and every other field gets a plain value of its type.
 */
internal class ExampleBuilder(
    private val branch: Branch,
    private val conditions: Conditions,
    values: Map<Value, Rational>,
    /** The shape that each node of a union of shapes has in the example. A node that is not listed gets the first shape that the branch allows. */
    shapes: Map<Int, String> = emptyMap(),
    /**
     * Whether an act of the example gets a fresh record for each required link that the branch leaves open (and those records get fresh records for their own required links, to a depth of two).
     * The fresh records hold plain values and no link to any other record of the branch.
     */
    private val fillActs: Boolean = false,
) {

    /** The values that the linear reasoning chose, one number for each unknown of the solution. */
    private class SolvedValues(private val numberByValue: Map<Value, Rational>) {
        /** The number chosen for [value], or null when the solution has no number for [value]. */
        fun numberOf(value: Value): Rational? = numberByValue[value]

        /** Gives each value of the solution and the number chosen for the value to [action], in the order of the solution. */
        fun forEachValue(action: (Value, Rational) -> Unit) {
            for ((value, number) in numberByValue) action(value, number)
        }
    }

    /** The shape that the example gives each node of a union of shapes. */
    private class ChosenShapes(private val shapeByNode: Map<Int, String>) {
        /** The shape chosen for the node with the id [nodeId], or null when no shape was chosen for the node. */
        fun shapeOf(nodeId: Int): String? = shapeByNode[nodeId]
    }

    /** The values that the linear reasoning chose. */
    private val solvedValues = SolvedValues(values)

    /** The shape that each node of a union of shapes has in the example. */
    private val chosenShapes = ChosenShapes(shapes)

    /** The field [field] of the node with the id [node]: one field of one record of an example. */
    private data class FieldKey(val node: Int, val field: String)

    /** One thing kept for each field of the records of an example, such as the number that the solution gives the field. */
    private class KeptPerField<Kept> {
        private val keptByField = HashMap<FieldKey, Kept>()

        /** The thing kept for [field], or null when nothing is kept for [field]. */
        fun keptFor(field: FieldKey): Kept? = keptByField[field]

        /** The thing kept for [field], or the one that [making] gives, which is then kept. */
        fun keptFor(field: FieldKey, making: () -> Kept): Kept = keptByField.getOrPut(field, making)

        /** Keeps [kept] for [field], in place of anything kept for [field] before. */
        fun keep(field: FieldKey, kept: Kept) {
            keptByField[field] = kept
        }

        /** Gives each field and the thing kept for the field to [action], in the order of the fields in the table. */
        fun forEachKept(action: (FieldKey, Kept) -> Unit) {
            for ((field, kept) in keptByField) action(field, kept)
        }
    }

    /**
     * The classes of fields that must hold the same value, found by joining two fields at a time. Each class is named by one of its
     * fields, its root.
     */
    private class FieldClasses {
        private val parentOfField = HashMap<FieldKey, FieldKey>()

        /** The root of the class that [field] belongs to. */
        fun rootOf(field: FieldKey): FieldKey {
            var current = field
            while (true) current = parentOfField[current] ?: return current
        }

        /** Puts the classes of [first] and [second] together. The root of the class of [first] becomes the root of both. */
        fun join(first: FieldKey, second: FieldKey) {
            val firstRoot = rootOf(first)
            val secondRoot = rootOf(second)
            if (firstRoot != secondRoot) parentOfField[secondRoot] = firstRoot
        }
    }

    /** The number that each node of a branch has as a record of the example: the nodes are numbered from 0 in their order. */
    private class RecordNumbers(nodeIds: Iterable<Int>) {
        private val recordNumberByNode = nodeIds.withIndex().associate { (recordNumber, nodeId) -> nodeId to recordNumber }

        /** The record number of the node with the id [nodeId]. */
        fun numberOf(nodeId: Int): Int = recordNumberByNode.getValue(nodeId)
    }

    private fun fieldKey(value: Value): FieldKey? {
        val field = plainValue(value) as? Field ?: return null
        val owner = (field.of as? RecordValue)?.record as? Placeholder ?: return null
        return FieldKey(owner.id, field.name)
    }

    /** The number that the solution gives each field. */
    private val numbers = KeptPerField<Rational>()

    /** The text literal that an equality of the branch ties each field to. */
    private val literalOf = KeptPerField<String>()

    /** The boolean literal that an equality of the branch ties each field to. */
    private val booleans = KeptPerField<Boolean>()

    /** The fields that the branch says are absent. */
    private val absent = HashSet<FieldKey>()

    /** The text literals that each field must differ from. */
    private val different = KeptPerField<MutableSet<String>>()

    /** The classes of fields that must hold the same text. */
    private val classes = FieldClasses()

    /** The text of each class of fields, kept under the root of the class. */
    private val textOfClass = KeptPerField<String>()

    /** The word that the equality reasoning chose for a field, which is `true` or `false` for a boolean. */
    private val chosenWord = KeptPerField<String>()
    private var freshTexts = 0

    /** The records of the example are numbered from 0 in the order of the nodes, so that a merge of two nodes leaves no gap. */
    private val numbering = RecordNumbers(branch.nodes.keys)

    private fun number(id: Int): Int = numbering.numberOf(id)

    fun build(): Example {
        solvedValues.forEachValue { value, solvedNumber -> fieldKey(value)?.let { numbers.keep(it, solvedNumber) } }
        for ((_, entry) in branch.entries()) {
            val condition = entry.cond
            if (condition is Compare && condition.op == CompareOp.EQ) {
                val leftKey = fieldKey(condition.left)
                val rightKey = fieldKey(condition.right)
                val literal = (condition.left as? Literal) ?: (condition.right as? Literal)
                if (leftKey != null && rightKey != null) classes.join(leftKey, rightKey)
                val key = leftKey ?: rightKey
                if (key != null && literal != null) {
                    if (literal.kind == "text") literalOf.keep(key, literal.text)
                    if (literal.kind == "boolean") booleans.keep(key, literal.text == "true")
                }
            }
            if (condition is Not && condition.inner is Present) fieldKey((condition.inner as Present).value)?.let { absent.add(it) }
            // A text that must differ from a literal: either `!=` with the literal, or the negation of `==`.
            val unequal = if (condition is Not) condition.inner as? Compare else condition as? Compare
            if (unequal != null && ((condition is Not && unequal.op == CompareOp.EQ) || (condition !is Not && unequal.op == CompareOp.NE))) {
                val key = fieldKey(unequal.left) ?: fieldKey(unequal.right)
                val literal = (unequal.left as? Literal) ?: (unequal.right as? Literal)
                if (key != null && literal != null && literal.kind == "text") different.keptFor(key) { HashSet() }.add(literal.text)
            }
        }
        // The equality reasoning knows every class of texts, words, and booleans, and the value that the class must have.
        val equalities = ValueAnalysis(branch).equalities
        for ((term, representative) in equalities.classes()) {
            val termKey = fieldKey(term) ?: continue
            val representativeKey = fieldKey(representative) ?: continue
            classes.join(termKey, representativeKey)
        }
        literalOf.forEachKept { key, text -> textOfClass.keep(classes.rootOf(key), text) }
        for ((term, word) in equalities.words()) {
            val key = fieldKey(term) ?: continue
            chosenWord.keep(key, word)
            textOfClass.keep(classes.rootOf(key), word)
        }

        val records = ArrayList<ExampleRecord>()
        val fresh = ArrayList<ExampleRecord>()
        var nextId = branch.nodes.size
        var nextFreshNode = -1
        val model = conditions.model
        fun freshRecord(type: VType, depth: Int): Int {
            val named = type.instanceShape() ?: throw CannotClose(ClosingFailure.UNREADABLE, "a required link has no shape")
            val shape = if (named in model.shapes) named else model.basesOf(named).singleOrNull()
                ?: throw CannotClose(ClosingFailure.UNREADABLE, "the shape $named has no single base shape")
            if (depth > 2) throw CannotClose(ClosingFailure.UNREADABLE, "the required links of $shape lead too deep")
            val members = model.membersOf(shape)
            val freshNode = nextFreshNode--
            val id = nextId++
            val scalars = LinkedHashMap<String, ExValue?>()
            val links = LinkedHashMap<String, Int?>()
            for (info in members.values) {
                if (info.inverse != null || info.type is VType.Coll || info.type is VType.CollS) continue
                if (info.derived != null && !info.captured) continue
                if (info.type == VType.Id) continue
                if (info.type.instanceShape() != null) {
                    links[info.name] = if (info.type is VType.Optional) null else freshRecord(info.type, depth + 1)
                    continue
                }
                val optional = info.type is VType.Optional
                scalar(FieldKey(freshNode, info.name), if (optional) (info.type as VType.Optional).inner else info.type)?.let { scalars[info.name] = it }
            }
            fresh += ExampleRecord(id, shape, "a $shape that the act names", scalars, links)
            return id
        }
        for (node in branch.nodes.values) {
            val shape = concreteShape(node)
            val members = runCatching { conditions.model.membersOf(shape) }.getOrNull()
                ?: throw CannotClose(ClosingFailure.UNREADABLE, "the shape $shape has no members to fill")
            val scalars = LinkedHashMap<String, ExValue?>()
            val links = LinkedHashMap<String, Int?>()
            for (info in members.values) {
                if (info.inverse != null || info.type is VType.Coll || info.type is VType.CollS) continue
                if (info.derived != null && !info.captured) continue
                if (info.type == VType.Id) continue
                if (info.type.instanceShape() != null) {
                    val target = branch.edges[node.id to info.name]?.let { number(it) }
                    if (target != null) links[info.name] = target
                    else if (info.type is VType.Optional) links[info.name] = null
                    else if (fillActs && shape in model.exposed + model.transients) links[info.name] = freshRecord(info.type, 1)
                    continue
                }
                val key = FieldKey(node.id, info.name)
                val optional = info.type is VType.Optional
                if (optional && key in absent) { scalars[info.name] = null; continue }
                scalar(key, if (optional) (info.type as VType.Optional).inner else info.type)?.let { scalars[info.name] = it }
            }
            val many = LinkedHashMap<String, MutableList<Int>>()
            for ((owner, field, member) in branch.multi) if (owner == node.id) many.getOrPut(field) { ArrayList() }.add(number(member))
            records += ExampleRecord(number(node.id), shape, node.name, scalars, links, many)
        }
        records += fresh.sortedBy { it.id }
        val now = solvedValues.numberOf(Now)?.let { ExDateTime(toDecimal(it)) }
        val today = solvedValues.numberOf(Today)?.let { ExDate(toDecimal(it)) }
        val shownToday = today ?: now?.let { ExDate(it.days.setScale(0, java.math.RoundingMode.FLOOR)) } ?: ExDate(BigDecimal(CLOCK_DAY))
        val shownNow = now ?: ExDateTime(shownToday.days + BigDecimal("0.5"))
        return Example(records, shownNow, shownToday, showClock = now != null || today != null)
    }

    /**
     * The shapes that a record of the example may have for [node], best first. A node of a union of shapes stands for a record of one of the
     * shapes. The branch names the shape with a test such as `x is Fermentation`, or rules shapes out with a negated test, and the other
     * shapes remain candidates. A node that is not of a union has the one shape that it has.
     */
    fun candidateShapes(node: Node): List<String> {
        val model = conditions.model
        if (node.shape !in model.shapes && node.shape !in model.refinements) return listOf(node.shape)
        val operands = model.basesOf(node.shape).filter { it in model.shapes }
        if (operands.size < 2) return listOf(operands.singleOrNull() ?: node.shape)
        val named = ArrayList<String>()
        val ruledOut = HashSet<String>()
        for ((_, entry) in branch.entries()) {
            val (inner, positive) = (entry.cond as? Not)?.let { it.inner to false } ?: (entry.cond to true)
            val test = inner as? InRefinement ?: continue
            val owner = (test.record as? RecordValue)?.record as? Placeholder ?: continue
            if (owner.id != node.id) continue
            val bases = when {
                test.name in model.shapes -> setOf(test.name)
                test.name in model.refinements -> model.basesOf(test.name)
                else -> emptySet()
            }
            val shape = bases.singleOrNull()?.takeIf { it in operands } ?: continue
            if (positive) named += shape else ruledOut += shape
        }
        if (named.isNotEmpty()) return named.distinct()
        return operands.filter { it !in ruledOut }.ifEmpty { operands }
    }

    private fun concreteShape(node: Node): String = chosenShapes.shapeOf(node.id) ?: candidateShapes(node).first()

    private fun toDecimal(rational: Rational): BigDecimal =
        if (rational.isInteger) BigDecimal(rational.num) else BigDecimal(rational.num).divide(BigDecimal(rational.den), MathContext.DECIMAL128)

    private fun scalar(key: FieldKey, type: VType): ExValue? {
        val solvedNumber = numbers.keptFor(key)
        return when (type) {
            is VType.Num -> ExNumber(solvedNumber?.let { toDecimal(it) } ?: BigDecimal.ZERO, type.name == "integer" || type.name == "long")
            is VType.Ext -> {
                val words = conditions.model.enums[type.qualifiedName.substringAfter('.')]?.words
                when {
                    type.qualifiedName.substringAfterLast('.') == "Money" -> ExNumber(solvedNumber?.let { toDecimal(it) } ?: BigDecimal.ZERO, false)
                    // A field that takes one of a few words holds a word. The word is the literal that the branch forces, or a word that the branch does not rule out.
                    words != null -> ExText(
                        textOfClass.keptFor(classes.rootOf(key))
                            ?: (words.firstOrNull { it !in different.keptFor(key).orEmpty() } ?: words.first()).also { textOfClass.keep(classes.rootOf(key), it) },
                    )
                    else -> throw CannotClose(ClosingFailure.UNREADABLE, "no value was chosen for a field of the type ${type.qualifiedName}")
                }
            }
            VType.Text, VType.UuidT, VType.BytesT, VType.Id ->
                ExText(textOfClass.keptFor(classes.rootOf(key)) ?: "text ${++freshTexts}".also { textOfClass.keep(classes.rootOf(key), it) })
            VType.Bool -> ExBool(chosenWord.keptFor(key)?.let { it == "true" } ?: booleans.keptFor(key) ?: false)
            VType.DateT -> ExDate(solvedNumber?.let { toDecimal(it) } ?: BigDecimal(CLOCK_DAY))
            VType.DateTimeT -> ExDateTime(solvedNumber?.let { toDecimal(it) } ?: BigDecimal(CLOCK_DAY))
            VType.DurationT -> ExDuration(solvedNumber?.let { toDecimal(it) } ?: BigDecimal.ZERO)
            VType.TimeT -> {
                val days = solvedNumber?.let { toDecimal(it) } ?: BigDecimal.ZERO
                if (days.signum() < 0 || days >= BigDecimal.ONE) throw CannotClose(ClosingFailure.UNREADABLE, "the solution needs a time of day outside one day")
                ExTime(days)
            }
            else -> null
        }
    }

    private companion object {
        /** A day to use for a date that nothing constrains: 2024-10-04. */
        const val CLOCK_DAY = 20000
    }
}
