package velle.prover.tableau

import velle.prover.conditions.Arithmetic
import velle.prover.conditions.Collection
import velle.prover.conditions.Compare
import velle.prover.conditions.CompareOp
import velle.prover.conditions.Condition
import velle.prover.conditions.Conditions
import velle.prover.conditions.Count
import velle.prover.conditions.Field
import velle.prover.conditions.InRefinement
import velle.prover.conditions.Literal
import velle.prover.conditions.Not
import velle.prover.conditions.Now
import velle.prover.conditions.Placeholder
import velle.prover.conditions.Present
import velle.prover.conditions.RecordValue
import velle.prover.conditions.Rewriter
import velle.prover.conditions.Subject
import velle.prover.conditions.Sum
import velle.prover.conditions.Today
import velle.prover.conditions.Value
import velle.prover.conditions.mayBeAbsent
import velle.prover.conditions.negate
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
 * (see Evaluator.kt) whether the example meets every part of the question and every constraint in use. Only an example that the
 * evaluator accepts makes the branch possible.
 */

/** Why the closing step did not produce a checked example. */
internal enum class ClosingFailure(val label: String) {
    INFEASIBLE("the closed collections cannot meet the comparisons"),
    NO_WITNESS("no whole-number values were found for the closed collections"),
    UNREADABLE("a collection or a value could not be read as records and numbers"),
    REJECTED("the evaluator rejected the example"),
    UNEVALUABLE("the evaluator could not decide something about the example"),

    /** The evaluator could not read a part of the conditions at all ([UndecidedCause.UNREADABLE_PART]), so no other branch can be decided either. */
    UNEVALUABLE_IN_EVERY_BRANCH("the evaluator could not decide something about the example"),
    LIMIT("a limit of the closing step was reached"),
}

/** The closing step cannot state a count or a sum exactly. */
internal class CannotClose(val kind: ClosingFailure, why: String) : RuntimeException(why, null, false, false)

/** The number that the linear reasoning chose for each value that the facts of a branch mention. */
internal class ChosenNumbers(private val numberByValue: Map<Value, Rational>) {
    /** Every value that has a chosen number. */
    val values: Set<Value> get() = numberByValue.keys

    /** The number chosen for [value], or null when the facts do not mention the value. */
    fun numberFor(value: Value): Rational? = numberByValue[value]

    /** Calls [action] with each value and the number chosen for it. */
    fun forEach(action: (value: Value, number: Rational) -> Unit) = numberByValue.forEach { (value, number) -> action(value, number) }
}

/** A linear expression, with the sentence that says why the expression holds. */
internal data class ExplainedExpression(val expression: Lin, val why: String)

/** A collection that a count or a sum of a branch reads, which a member may be added to, and the position [readIndex] of the collection among the collections that the closer reads. */
internal data class MemberAddition(val readIndex: Int, val collection: Collection)

/** The answer of the linear reasoning for a closed branch. */
internal sealed interface ClosedSolution {
    class Solved(val numbers: ChosenNumbers) : ClosedSolution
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
    fun expression(analysis: ValueAnalysis, atom: Value, linearizer: Linearizer): ExplainedExpression

    /** Extra equalities, each saying that an expression is zero, that fix one factor of every product to a small number. */
    fun pins(atoms: List<Atom>, linearizer: Linearizer): List<ExplainedExpression>
}

/** The highest pin variant that [Closer.close] tries after the evaluator rejects an example with a product in it. */
private const val MAX_PIN_VARIANT = 6

/** The most choices of texts that [Closer.trialExample] tries for one branch. */
private const val MAX_TEXT_TRIALS = 400

/** The most combinations of shapes for the nodes of unions that [Closer] tries for one solution. */
private const val MAX_SHAPE_CHOICES = 24

/**
 * Closes the finished branches of one question. [constraints] are the constraints in use, and every record of an example must
 * meet them. [rowCap] limits the elimination, as everywhere else.
 */
internal class Closer(
    private val conditions: Conditions,
    private val constraints: ConstraintSet,
    reading: AbsentMembership,
    private val rowCap: Int,
) {
    private val evaluator = Evaluator(conditions, reading)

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
        val compared = (entry.cond as? Not)?.inner ?: entry.cond
        compared is Compare && (compared.left as? RecordValue)?.record is Placeholder && (compared.right as? RecordValue)?.record is Placeholder
    }

    /** The collections that a count or a sum of the branch reads, in the order that the branch first reads them. */
    fun readCollections(branch: Branch): List<Collection> {
        val finder = CollectionFinder()
        for ((_, entry) in branch.entries()) finder.condition(entry.cond)
        return finder.found.toList()
    }

    // ── Decisions ───────────────────────────────────────────────────────────

    /** The fields of elements read so far, each with its value written about `this`. */
    private val elementValues = ElementValues()

    /** The field [field] of an element of shape [shape], written about `this`, with derived values replaced by their definitions. */
    private fun elementValue(shape: String, field: String): Value? = elementValues.valueOf(ElementField(shape, field)) {
        readElementValue(shape, field)
    }

    private fun readElementValue(shape: String, field: String): Value? {
        val info = runCatching { conditions.model.membersOf(shape)[field] }.getOrNull() ?: return null
        val member = Field(RecordValue(Subject(shape)), info.owner, field, info.type, info.derived != null)
        return (conditions.expanded(Compare(CompareOp.GE, member, Literal("integer", "0"))) as? Compare)?.left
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
        for ((_, entry) in branch.entries()) {
            sameRecordNodes(entry.cond)?.let { (firstNode, secondNode) -> return ClosingStep.Merge(firstNode.id, secondNode.id) }
        }
        if (branch.hasLooseOrder()) return ClosingStep.Order
        for (collection in readCollections(branch)) {
            filterDecision(branch, collection)?.let { return it }
        }
        val sums = SumFinder().also { finder -> branch.entries().forEach { nodeEntry -> finder.condition(nodeEntry.entry.cond) } }.found
        if (sums.isEmpty()) return null
        val analysis = ValueAnalysis(branch, rowCap)
        for (sum in sums) {
            summedFieldStep(branch, analysis, sum)?.let { return it }
        }
        return null
    }

    /** The decision whether a member of [collection] meets the filter of the collection, for the first member that the branch has not decided, or null. */
    private fun filterDecision(branch: Branch, collection: Collection): ClosingStep.Decide? {
        val resolved = branch.resolveSource(collection, create = false) ?: return null
        for (member in branch.members(resolved)) {
            val filter = branch.instantiate(resolved, member) ?: continue
            val negatedFilter = negate(filter)
            if (!branch.holds(member, filter) && !branch.holds(member, negatedFilter)) return ClosingStep.Decide(member, listOf(filter, negatedFilter))
        }
        return null
    }

    /** The step that the summed field of a qualifying member of [sum] needs before the sum can be closed, or null when no member needs one. */
    private fun summedFieldStep(branch: Branch, analysis: ValueAnalysis, sum: Sum): ClosingStep? {
        val field = sum.field ?: return null
        val resolved = branch.resolveSource(sum.collection, create = false) ?: return null
        for (member in qualifying(branch, resolved)) {
            val value = memberValue(branch, sum.collection.elementShape, field, member) ?: continue
            if (needsReach(branch, value)) return ClosingStep.Reach(member, elementValue(sum.collection.elementShape, field)!!)
            if (mayBeAbsent(value) && !analysis.isPresent(value) && !analysis.isAbsent(value)) {
                return ClosingStep.Decide(member, listOf(Present(value)))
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
    private fun qualifying(branch: Branch, resolved: velle.prover.conditions.Collection): List<Int> =
        branch.members(resolved).filter { member ->
            val filter = branch.instantiate(resolved, member)
            filter == null || branch.holds(member, filter)
        }

    /** Applies the step [step] to the branch [branch]. Used as the action of the search. */
    fun apply(branch: Branch, step: ClosingStep.Reach) {
        branch.canonicalValue(Grounder(subject = branch.placeholder(step.node)).value(step.value), create = true)
    }

    /** The branches that add one more member to a collection that a count or a sum of [branch] reads, one for each collection. */
    fun memberAdditions(branch: Branch): List<MemberAddition> =
        readCollections(branch).mapIndexedNotNull { index, collection ->
            if (index < branch.lastExtraIndex) return@mapIndexedNotNull null
            branch.resolveSource(collection, create = false)?.let { resolved -> MemberAddition(index, resolved) }
        }

    // ── Closing ─────────────────────────────────────────────────────────────

    /**
     * The exact facts about a branch in which every collection holds the members that the branch gives it. A pin variant above zero
     * also fixes one factor of every product of two values to a small number, so that the product becomes linear.
     */
    private inner class BranchClosure(private val branch: Branch, private val variant: Int) : Closure {
        override fun expression(analysis: ValueAnalysis, atom: Value, linearizer: Linearizer): ExplainedExpression {
            val collection = if (atom is Count) atom.collection else (atom as Sum).collection
            val resolved = branch.resolveSource(collection, create = false)
            val members = when {
                resolved != null -> branch.members(resolved).map { member -> membership(resolved, member) }
                branch.isAbsentSource(collection) -> emptyList()
                else -> throw CannotClose(ClosingFailure.UNREADABLE, "a collection of ${collection.elementShape} records could not be read from the branch")
            }
            val inside = members.filter { membership -> membership.meetsFilter }.map { membership -> membership.member }
            val zero = Lin.constant(Kind.NUM, Rational.ZERO)
            if (atom is Count) {
                val count = inside.size.toLong()
                return ExplainedExpression(Lin.constant(Kind.NUM, Rational.of(count)), "${branch.say(atom)} is $count in the closed example, which holds ${inside.size} ${collection.elementShape} records of the collection")
            }
            val sum = atom as Sum
            val field = sum.field ?: throw CannotClose(ClosingFailure.UNREADABLE, "a sum has no field")
            var total = zero
            val named = ArrayList<String>()
            for (member in inside) {
                val term = summedTerm(analysis, linearizer, collection, field, member) ?: continue
                total += term
                named += branch.nodes.getValue(member).name
            }
            val note = if (named.isEmpty()) "${branch.say(atom)} is 0 in the closed example, which holds no ${collection.elementShape} record of the collection"
            else "${branch.say(atom)} is the total of $field over ${named.joinToString(", ")}, the records that the closed example holds in the collection"
            return ExplainedExpression(total, note)
        }

        /** The member [member] with whether the member meets the filter of the resolved collection. */
        private fun membership(resolved: Collection, member: Int): MemberMembership {
            val filter = branch.instantiate(resolved, member)
            return when {
                filter == null || branch.holds(member, filter) -> MemberMembership(member, meetsFilter = true)
                branch.holds(member, negate(filter)) -> MemberMembership(member, meetsFilter = false)
                else -> throw CannotClose(ClosingFailure.UNREADABLE, "${branch.nodes.getValue(member).name} is not decided to meet or to miss the filter of a collection")
            }
        }

        /** The summed field of the member [member] as a linear expression, or null when the field is absent and adds nothing. */
        private fun summedTerm(analysis: ValueAnalysis, linearizer: Linearizer, collection: Collection, field: String, member: Int): Lin? {
            val value = memberValue(branch, collection.elementShape, field, member)
                ?: throw CannotClose(ClosingFailure.UNREADABLE, "the field $field of ${collection.elementShape} could not be read")
            if (mayBeAbsent(value)) {
                if (analysis.isAbsent(value)) return null
                if (!analysis.isPresent(value)) throw CannotClose(ClosingFailure.UNREADABLE, "it is not decided whether $field is present")
            }
            val term = linearizer.lin(value)
            if (term == null || term.kind != Kind.NUM) throw CannotClose(ClosingFailure.UNREADABLE, "the field $field of ${collection.elementShape} is not a number that the reasoning reads")
            return term
        }

        override fun pins(atoms: List<Atom>, linearizer: Linearizer): List<ExplainedExpression> {
            if (variant == 0) return emptyList()
            val pinnedValue = Rational.of(((variant + 1) / 2).toLong())
            val pinsRight = variant % 2 == 1
            val equalities = ArrayList<ExplainedExpression>()
            for (atom in atoms) {
                val product = atom.value as? Arithmetic ?: continue
                if (product.op != "*") continue
                val leftFactor = linearizer.lin(product.left) ?: continue
                val rightFactor = linearizer.lin(product.right) ?: continue
                val pinned = if (pinsRight) rightFactor else leftFactor
                val other = if (pinsRight) leftFactor else rightFactor
                val unknown = linearizer.lin(product) ?: continue
                equalities += ExplainedExpression(pinned - Lin.constant(Kind.NUM, pinnedValue), "the ${if (pinsRight) "right" else "left"} factor of ${branch.say(product)} is ${pinnedValue.toPlain()} in the closed example")
                equalities += ExplainedExpression(unknown - other.scaled(pinnedValue), "${branch.say(product)} is then ${pinnedValue.toPlain()} times the other factor")
            }
            return equalities
        }
    }

    /**
     * Tries to turn the finished branch [branch] into an example that meets every part of the question [parts] (written about `this`,
     * the record with the id 0) and every constraint in use. When the evaluator rejects an example that has a product in it, the
     * step tries again with one factor of every product fixed to 1, 2, or 3, because the linear reasoning cannot see how a product
     * relates to the two values.
     */
    fun close(branch: Branch, parts: List<Condition>): ClosingOutcome {
        var firstFailure: ClosingOutcome.Failed? = null
        for (variant in 0..MAX_PIN_VARIANT) {
            val solved = ValueAnalysis(branch, rowCap, BranchClosure(branch, variant)).closedSolution()
            val outcome: ClosingOutcome = when (solved) {
                is ClosedSolution.Unsolved -> ClosingOutcome.Failed(solved.kind, solved.why)
                is ClosedSolution.Solved -> checked(branch, solved.numbers, parts)
            }
            if (outcome is ClosingOutcome.Closed) return outcome
            if (firstFailure == null) firstFailure = outcome as ClosingOutcome.Failed
            val hasProduct = (solved as? ClosedSolution.Solved)?.numbers?.values?.any { it is Arithmetic && it.op == "*" } == true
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
            is ClosedSolution.Solved -> checked(branch, solved.numbers, parts)
        }

    /**
     * An example for a finished branch whose only blockers are forms that the tableau reads as unknown values (see ValueTrials.kt): the
     * closing step first tries the branch as it is, with a factor of each product fixed, and then tries texts for the text fields that the
     * blockers read. Null when the blockers read something that no tried value can settle.
     */
    fun trialExample(branch: Branch, parts: List<Condition>, blockers: List<Condition>): ClosingOutcome? {
        val forms = ValueForms.of(blockers) ?: return null
        val closed = close(branch, parts)
        if (closed is ClosingOutcome.Closed || forms.textFields.isEmpty()) return closed
        val solved = ValueAnalysis(branch, rowCap).closedSolution() as? ClosedSolution.Solved ?: return closed
        return triedTexts(branch, parts, forms, solved.numbers) ?: closed
    }

    private fun triedTexts(branch: Branch, parts: List<Condition>, forms: ValueForms, values: ChosenNumbers): ClosingOutcome.Closed? {
        val baseBuilder = ExampleBuilder(branch, conditions, values)
        try { baseBuilder.build() } catch (cannot: CannotClose) { return null }
        val candidates = forms.candidates { field -> baseBuilder.textOf(field) }
        // Every field that the trials vary keeps the text of the first example unless a trial changes the field, so that changing one field
        // does not change the fresh texts that the builder would give the others.
        var baseChoices = TextChoices()
        for (field in forms.textFields) baseBuilder.textOf(field)?.let { baseChoices = baseChoices.with(field, it) }
        for (choices in trialChoices(forms.textFields, candidates, baseChoices, MAX_TEXT_TRIALS)) {
            val example = try { ExampleBuilder(branch, conditions, values, textChoices = choices).build() } catch (cannot: CannotClose) { continue }
            if (check(example, parts) == null) return ClosingOutcome.Closed(example)
        }
        return null
    }

    private fun checked(branch: Branch, values: ChosenNumbers, parts: List<Condition>): ClosingOutcome {
        // A node of a union of shapes may take any of several shapes, and the evaluator is the judge of which shape gives an example that holds.
        val candidates = branch.nodes.values.associate { node -> node.id to ExampleBuilder(branch, conditions, values).candidateShapes(node) }.filterValues { shapes -> shapes.size > 1 }
        var firstFailure: ClosingOutcome.Failed? = null
        for (choice in combinations(candidates)) {
            // The example of an act names a record for each required link that the branch leaves open, so that a reader can replay the act. When such an example
            // does not meet every part and every constraint, or cannot be built, the example without the filled links is tried.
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
    private fun combinations(candidates: Map<Int, List<String>>): List<ShapeChoice> {
        val choices = ArrayList<ShapeChoice>()
        val nodes = candidates.keys.toList()
        val shapeIndexes = IntArray(nodes.size)
        while (choices.size < MAX_SHAPE_CHOICES) {
            choices += ShapeChoice(nodes.indices.map { position -> NodeShape(nodes[position], candidates.getValue(nodes[position])[shapeIndexes[position]]) })
            var position = nodes.size - 1
            while (position >= 0 && ++shapeIndexes[position] == candidates.getValue(nodes[position]).size) { shapeIndexes[position] = 0; position-- }
            if (position < 0) break
        }
        return choices
    }

    /** Null when the example meets every part and every constraint, and otherwise the failure. A rejection names the example. */
    fun check(example: Example, parts: List<Condition>): ClosingOutcome.Failed? {
        val failure = checkParts(example, parts) ?: return null
        if (failure.kind != ClosingFailure.REJECTED) return ClosingOutcome.Failed(failure.kind, failure.why, example)
        val shown = example.toString().lines().joinToString("; ")
        return ClosingOutcome.Failed(failure.kind, "${failure.why}. The example was: ${if (shown.length > 600) shown.take(597) + "..." else shown}", example)
    }

    private fun checkParts(example: Example, parts: List<Condition>): ClosingOutcome.Failed? {
        parts.forEachIndexed { index, part ->
            when (evaluator.holds(example, 0, part)) {
                true -> {}
                false -> return ClosingOutcome.Failed(ClosingFailure.REJECTED, "part ${index + 1} of the question does not hold for the subject of the example")
                null -> return ClosingOutcome.Failed(undecidedFailure(), "part ${index + 1} of the question: ${evaluator.why}")
            }
        }
        for (record in example.records) {
            checkConstraints(example, record)?.let { return it }
        }
        return null
    }

    /** Null when the record [record] of the example meets every constraint in use for its shape, and otherwise the failure. */
    private fun checkConstraints(example: Example, record: ExampleRecord): ClosingOutcome.Failed? {
        for (constraint in constraints.appliesTo(conditions.model, record.shape)) {
            when (evaluator.holds(example, record.id, constraint.negated)) {
                true -> {}
                false -> return ClosingOutcome.Failed(ClosingFailure.REJECTED, "the constraint ${constraint.label} is broken by record #${record.id} (${record.shape})")
                null -> return ClosingOutcome.Failed(undecidedFailure(), "the constraint ${constraint.label} for record #${record.id}: ${evaluator.why}")
            }
        }
        return null
    }

    /** The failure for the last answer of null from the evaluator: a part that the evaluator cannot read fails in every branch, and anything else fails in this one. */
    private fun undecidedFailure(): ClosingFailure =
        if (evaluator.undecidedCause == UndecidedCause.UNREADABLE_PART) ClosingFailure.UNEVALUABLE_IN_EVERY_BRANCH else ClosingFailure.UNEVALUABLE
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
    private val values: ChosenNumbers,
    /** The shape that each node of a union of shapes has in the example. A node that is not listed gets the first shape that the branch allows. */
    private val shapes: ShapeChoice = ShapeChoice(emptyList()),
    /**
     * Whether an act of the example gets a fresh record for each required link that the branch leaves open (and those records get fresh records for their own required links, to a depth of two).
     * The fresh records hold plain values and no link to any other record of the branch.
     */
    private val fillActs: Boolean = false,
    /** The texts that the value trials chose for some text fields, in place of the texts that this builder would choose (see ValueTrials.kt). */
    private val textChoices: TextChoices = TextChoices(),
) {

    private fun fieldKey(value: Value): ExampleField? {
        val field = plainValue(value) as? Field ?: return null
        val owner = (field.of as? RecordValue)?.record as? Placeholder ?: return null
        return ExampleField(owner.id, field.name)
    }

    /** The number that the linear reasoning chose for each field that an unknown of the solution stands for. */
    private val numbers = FieldFacts<Rational>()

    /** The text literal that an equality of the branch ties each field to. */
    private val literalOf = FieldFacts<String>()

    /** The boolean literal that an equality of the branch ties each field to. */
    private val booleans = FieldFacts<Boolean>()
    private val absent = HashSet<ExampleField>()

    /** The text literals that the branch says each field differs from. */
    private val different = RuledOutTexts()

    /** The classes of fields that the branch says hold one value. */
    private val classes = FieldClasses()

    /** The text that each class of fields holds, kept under the field that stands for the class. */
    private val textOfClass = FieldFacts<String>()

    /** The word that the equality reasoning chose for a field, which is `true` or `false` for a boolean. */
    private val chosenWord = FieldFacts<String>()
    private var freshTexts = 0

    /** The tests of the branch that read a `many` of texts (see ManyValues.kt). */
    private val manyTests: List<ManyTest> = ManyValues.testsOf(branch.entries().map { nodeEntry -> nodeEntry.entry })

    private fun find(key: ExampleField): ExampleField = classes.representativeOf(key)

    private fun union(firstKey: ExampleField, secondKey: ExampleField) = classes.join(firstKey, secondKey)

    /** The records of the example are numbered from 0 in the order of the nodes, so that a merge of two nodes leaves no gap. */
    private val numbering = RecordNumbering(branch.nodes.keys.toList())

    private fun number(id: Int): Int = numbering.numberOf(id)

    fun build(): Example {
        values.forEach { value, chosenNumber -> fieldKey(value)?.let { key -> numbers.set(key, chosenNumber) } }
        for ((_, entry) in branch.entries()) readCondition(entry.cond)
        // The equality reasoning knows every class of texts, words, and booleans, and the value that the class must have.
        val equalities = ValueAnalysis(branch).equalities
        for ((term, representative) in equalities.classes()) {
            val termKey = fieldKey(term) ?: continue
            val representativeKey = fieldKey(representative) ?: continue
            union(termKey, representativeKey)
        }
        literalOf.forEach { key, text -> textOfClass.set(find(key), text) }
        for ((term, word) in equalities.words()) {
            val key = fieldKey(term) ?: continue
            chosenWord.set(key, word)
            textOfClass.set(find(key), word)
        }
        textChoices.forEach { field, text -> textOfClass.set(find(ExampleField(field.node, field.field)), text) }

        val records = ArrayList<ExampleRecord>()
        val freshRecords = FreshRecords(branch.nodes.size)
        for (node in branch.nodes.values) records += nodeRecord(node, freshRecords)
        records += freshRecords.made.sortedBy { it.id }
        val now = values.numberFor(Now)?.let { ExDateTime(toDecimal(it)) }
        val today = values.numberFor(Today)?.let { ExDate(toDecimal(it)) }
        val shownToday = today ?: now?.let { ExDate(it.days.setScale(0, java.math.RoundingMode.FLOOR)) } ?: ExDate(BigDecimal(CLOCK_DAY))
        val shownNow = now ?: ExDateTime(shownToday.days + BigDecimal("0.5"))
        return Example(records, shownNow, shownToday, showClock = now != null || today != null)
    }

    /** Reads one condition of the branch for the texts, booleans, and absent fields that the condition fixes. */
    private fun readCondition(condition: Condition) {
        if (condition is Compare && condition.op == CompareOp.EQ) readEquality(condition)
        if (condition is Not && condition.inner is Present) fieldKey((condition.inner as Present).value)?.let { absent.add(it) }
        // A text that must differ from a literal: either `!=` with the literal, or the negation of `==`.
        val unequal = if (condition is Not) condition.inner as? Compare else condition as? Compare
        if (unequal == null) return
        if (!((condition is Not && unequal.op == CompareOp.EQ) || (condition !is Not && unequal.op == CompareOp.NE))) return
        val key = fieldKey(unequal.left) ?: fieldKey(unequal.right)
        val literal = (unequal.left as? Literal) ?: (unequal.right as? Literal)
        if (key != null && literal != null && literal.kind == "text") different.ruleOut(key, literal.text)
    }

    /** Reads an equality of the branch: two fields that hold one value, or a field that holds a text or a boolean literal. */
    private fun readEquality(equality: Compare) {
        val leftKey = fieldKey(equality.left)
        val rightKey = fieldKey(equality.right)
        val literal = (equality.left as? Literal) ?: (equality.right as? Literal)
        if (leftKey != null && rightKey != null) union(leftKey, rightKey)
        val key = leftKey ?: rightKey
        if (key == null || literal == null) return
        if (literal.kind == "text") literalOf.set(key, literal.text)
        if (literal.kind == "boolean") booleans.set(key, literal.text == "true")
    }

    /** The records that the example adds for the required links that the branch leaves open, numbered after the nodes. */
    private inner class FreshRecords(private var nextId: Int) {
        val made = ArrayList<ExampleRecord>()
        private var nextKey = -1

        /** Adds a fresh record for a required link of the type [type], [depth] links away from the act, and gives its id. */
        fun record(type: VType, depth: Int): Int {
            val model = conditions.model
            val named = type.instanceShape() ?: throw CannotClose(ClosingFailure.UNREADABLE, "a required link has no shape")
            val shape = if (named in model.shapes) named else model.basesOf(named).singleOrNull()
                ?: throw CannotClose(ClosingFailure.UNREADABLE, "the shape $named has no single base shape")
            if (depth > 2) throw CannotClose(ClosingFailure.UNREADABLE, "the required links of $shape lead too deep")
            val members = model.membersOf(shape)
            val key = nextKey--
            val id = nextId++
            val scalars = LinkedHashMap<String, ExValue?>()
            val links = LinkedHashMap<String, Int?>()
            for (info in members.values) {
                if (info.inverse != null || info.type is VType.Coll || info.type is VType.CollS) continue
                if (info.derived != null && !info.captured) continue
                if (info.type == VType.Id) continue
                if (info.type.instanceShape() != null) {
                    links[info.name] = if (info.type is VType.Optional) null else record(info.type, depth + 1)
                    continue
                }
                val optional = info.type is VType.Optional
                scalar(ExampleField(key, info.name), if (optional) (info.type as VType.Optional).inner else info.type)?.let { scalars[info.name] = it }
            }
            made += ExampleRecord(id, shape, "a $shape that the act names", FieldValues(scalars), FieldValues(links))
            return id
        }
    }

    /** The record of the example for the node [node], with a fresh record from [freshRecords] for each required link of an act that the branch leaves open. */
    private fun nodeRecord(node: Node, freshRecords: FreshRecords): ExampleRecord {
        val model = conditions.model
        val shape = concreteShape(node)
        val members = runCatching { conditions.model.membersOf(shape) }.getOrNull()
            ?: throw CannotClose(ClosingFailure.UNREADABLE, "the shape $shape has no members to fill")
        val scalars = LinkedHashMap<String, ExValue?>()
        val links = LinkedHashMap<String, Int?>()
        for (info in members.values) {
            // A `many` of texts that a test of the branch reads gets the words that the branch needs. Any other field of that kind stays unset.
            if (info.type is VType.CollS && info.derived == null && (info.type as VType.CollS).name == "text" && manyTests.any { it.field.name == info.name && ((it.field.of as? RecordValue)?.record as? Placeholder)?.id == node.id }) {
                scalars[info.name] = ExMany(ManyValues.wordsFor(manyTests, node.id, info.name).map { ExText(it) })
                continue
            }
            if (info.inverse != null || info.type is VType.Coll || info.type is VType.CollS) continue
            if (info.derived != null && !info.captured) continue
            if (info.type == VType.Id) continue
            if (info.type.instanceShape() != null) {
                val target = branch.edges[NodeField(node.id, info.name)]?.let { number(it) }
                if (target != null) links[info.name] = target
                else if (info.type is VType.Optional) links[info.name] = null
                else if (fillActs && shape in model.exposed + model.transients) links[info.name] = freshRecords.record(info.type, 1)
                continue
            }
            val key = ExampleField(node.id, info.name)
            val optional = info.type is VType.Optional
            if (optional && key in absent) { scalars[info.name] = null; continue }
            scalar(key, if (optional) (info.type as VType.Optional).inner else info.type)?.let { scalars[info.name] = it }
        }
        val many = LinkedHashMap<String, MutableList<Int>>()
        for ((owner, field, member) in branch.multi) if (owner == node.id) many.getOrPut(field) { ArrayList() }.add(number(member))
        return ExampleRecord(number(node.id), shape, node.name, FieldValues(scalars), FieldValues(links), FieldValues(many))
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
            val negated = entry.cond as? Not
            val inner = negated?.inner ?: entry.cond
            val positive = negated == null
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

    /** The text that the example gave [field], once [build] has run, or null when the field got no text. */
    fun textOf(field: TextField): String? = textOfClass.of(find(ExampleField(field.node, field.field)))

    private fun concreteShape(node: Node): String = shapes.shapeOf(node.id) ?: candidateShapes(node).first()

    private fun toDecimal(rational: Rational): BigDecimal =
        if (rational.isInteger) BigDecimal(rational.num) else BigDecimal(rational.num).divide(BigDecimal(rational.den), MathContext.DECIMAL128)

    private fun scalar(key: ExampleField, type: VType): ExValue? {
        val number = numbers.of(key)
        return when (type) {
            is VType.Num -> ExNumber(number?.let { toDecimal(it) } ?: BigDecimal.ZERO, type.name == "integer" || type.name == "long")
            is VType.Ext -> {
                val words = conditions.model.enums[type.qualifiedName.substringAfter('.')]?.words
                when {
                    type.qualifiedName.substringAfterLast('.') == "Money" -> ExNumber(number?.let { toDecimal(it) } ?: BigDecimal.ZERO, false)
                    // A field that takes one of a few words holds a word. The word is the literal that the branch forces, or a word that the branch does not rule out.
                    words != null -> ExText(
                        textOfClass.of(find(key))
                            ?: (words.firstOrNull { word -> !different.isRuledOut(key, word) } ?: words.first()).also { word -> textOfClass.set(find(key), word) },
                    )
                    // A field of an ordered type that the question read as a number (OrderedExtensionConstants) holds the number chosen for it, and a
                    // field of a type that reads number constants, which the question does not constrain, holds zero.
                    number != null -> ExNumber(toDecimal(number), false)
                    conditions.model.registry[type.qualifiedName]?.literals?.fromNumber != null -> ExNumber(BigDecimal.ZERO, false)
                    else -> throw CannotClose(ClosingFailure.UNREADABLE, "no value was chosen for a field of the type ${type.qualifiedName}")
                }
            }
            VType.Text, VType.UuidT, VType.BytesT, VType.Id -> ExText(textOfClass.of(find(key)) ?: "text ${++freshTexts}".also { text -> textOfClass.set(find(key), text) })
            VType.Bool -> ExBool(chosenWord.of(key)?.let { word -> word == "true" } ?: booleans.of(key) ?: false)
            VType.DateT -> ExDate(number?.let { toDecimal(it) } ?: BigDecimal(CLOCK_DAY))
            VType.DateTimeT -> ExDateTime(number?.let { toDecimal(it) } ?: BigDecimal(CLOCK_DAY))
            VType.DurationT -> ExDuration(number?.let { toDecimal(it) } ?: BigDecimal.ZERO)
            VType.TimeT -> {
                val days = number?.let { toDecimal(it) } ?: BigDecimal.ZERO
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

/** One field of an element shape: the name of the shape and the name of the field. */
private data class ElementField(val shape: String, val field: String)

/** The value of each field of an element read so far, written about `this`, or null when the field could not be read. */
private class ElementValues {
    private val valueByField = HashMap<ElementField, Value?>()

    /** The value kept for [field], or the one [reading] gives, which is then kept. A null value is read again the next time. */
    fun valueOf(field: ElementField, reading: () -> Value?): Value? = valueByField.getOrPut(field, reading)
}

/** A member of a collection, and whether the member meets the filter of the collection. */
private data class MemberMembership(val member: Int, val meetsFilter: Boolean)

/** The shape that one node of a union of shapes has in an example. */
internal data class NodeShape(val node: Int, val shape: String)

/** The shapes chosen for the nodes of unions of shapes in one example. A node that is not listed has no chosen shape. */
internal class ShapeChoice(private val nodeShapes: List<NodeShape>) {
    /** The shape chosen for the node [node], or null when no shape was chosen for the node. */
    fun shapeOf(node: Int): String? = nodeShapes.firstOrNull { nodeShape -> nodeShape.node == node }?.shape
}

/**
 * One field of one record of an example: the record is the node with the id [record], or a fresh record that an act names, which has a
 * negative key in place of a node id. [field] is the name of the field.
 */
private data class ExampleField(val record: Int, val field: String)

/** One fact of the kind [Fact] for some fields of an example, at most one for each field. */
private class FieldFacts<Fact> {
    private val factByField = HashMap<ExampleField, Fact>()

    /** The fact kept for [field], or null when there is none. */
    fun of(field: ExampleField): Fact? = factByField[field]

    /** Keeps [fact] for [field], in place of any fact kept before. */
    fun set(field: ExampleField, fact: Fact) {
        factByField[field] = fact
    }

    /** Calls [action] with each field and its fact. */
    fun forEach(action: (field: ExampleField, fact: Fact) -> Unit) = factByField.forEach { (field, fact) -> action(field, fact) }
}

/** The text literals that the branch says each field of an example differs from. */
private class RuledOutTexts {
    private val textsByField = HashMap<ExampleField, MutableSet<String>>()

    /** Records that [field] differs from the text [text]. */
    fun ruleOut(field: ExampleField, text: String) {
        textsByField.getOrPut(field) { HashSet() }.add(text)
    }

    /** Whether the branch says that [field] differs from the text [text]. */
    fun isRuledOut(field: ExampleField, text: String): Boolean = textsByField[field]?.contains(text) == true
}

/** The classes of fields of an example that hold one value. Each class is kept as a tree whose root is the field that stands for the class. */
private class FieldClasses {
    private val parentByField = HashMap<ExampleField, ExampleField>()

    /** The field that stands for the class of [field]. */
    fun representativeOf(field: ExampleField): ExampleField {
        var root = field
        while (true) root = parentByField[root] ?: return root
    }

    /** Puts the classes of [firstField] and [secondField] together, with the field that stands for the class of [firstField] standing for both. */
    fun join(firstField: ExampleField, secondField: ExampleField) {
        val firstRoot = representativeOf(firstField)
        val secondRoot = representativeOf(secondField)
        if (firstRoot != secondRoot) parentByField[secondRoot] = firstRoot
    }
}

/** The number of the record of an example for each node of a branch: the position of the node among [nodeIds], counting from 0. */
private class RecordNumbering(private val nodeIds: List<Int>) {
    /** The number of the record for the node with the id [node]. */
    fun numberOf(node: Int): Int {
        val position = nodeIds.indexOf(node)
        if (position < 0) throw NoSuchElementException("Key $node is missing in the map.")
        return position
    }
}
