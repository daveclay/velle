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

    /** Treat the nodes [a] and [b] as one record, because the branch says that the two records are equal. */
    class Merge(val a: Int, val b: Int) : ClosingStep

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
        override fun value(v: Value): Value {
            if (depth == 0) {
                if (v is Count) found.add(v.collection)
                if (v is Sum) found.add(v.collection)
            }
            return super.value(v)
        }
    }

    /** Whether the branch has an equality or inequality between two records, which the closing step can settle with an example. */
    fun comparesRecords(b: Branch): Boolean = b.entries().any { (_, e) ->
        val c = (e.cond as? Not)?.inner ?: e.cond
        c is Compare && (c.left as? RecordValue)?.record is Placeholder && (c.right as? RecordValue)?.record is Placeholder
    }

    /** The collections that a count or a sum of the branch reads, in the order that the branch first reads them. */
    fun readCollections(b: Branch): List<Collection> {
        val finder = CollectionFinder()
        for ((_, e) in b.entries()) finder.condition(e.cond)
        return finder.found.toList()
    }

    // ── Decisions ───────────────────────────────────────────────────────────

    /** The field [field] of an element of shape [shape], written about `this`, with derived values replaced by their definitions. */
    private val elementValues = HashMap<Pair<String, String>, Value?>()

    private fun elementValue(shape: String, field: String): Value? = elementValues.getOrPut(shape to field) {
        val info = runCatching { conditions.model.membersOf(shape)[field] }.getOrNull() ?: return@getOrPut null
        val member = Field(RecordValue(Subject(shape)), info.owner, field, info.type, info.derived != null)
        (conditions.expanded(Compare(CompareOp.GE, member, Literal("integer", "0"))) as? Compare)?.left
    }

    /** The summed field of the member [y], as a value about the node, with every record on the way read from the branch as far as the branch holds it. */
    private fun memberValue(b: Branch, shape: String, field: String, y: Int): Value? =
        elementValue(shape, field)?.let { b.canonicalValue(Grounder(subject = b.placeholder(y)).value(it), create = false) }

    /** The sums of the branch, so that the fields that they add up can be decided. */
    private class SumFinder : Rewriter() {
        val found = LinkedHashSet<Sum>()
        override fun value(v: Value): Value {
            if (depth == 0 && v is Sum) found.add(v)
            return super.value(v)
        }
    }

    /**
     * The next change that the branch needs before it can be closed, or null when the branch is ready. A change is one of:
     * making the record behind an optional link, deciding whether a member meets the filter of a collection that a count or a sum
     * reads, making the records that the summed field of a member reads through optional links, and deciding that a summed
     * optional field is present.
     */
    fun nextStep(b: Branch): ClosingStep? {
        if (b.hasUnmaterializedPresence()) return ClosingStep.Materialize
        for ((_, e) in b.entries()) sameRecordNodes(e.cond)?.let { (x, y) -> return ClosingStep.Merge(x.id, y.id) }
        if (b.hasLooseOrder()) return ClosingStep.Order
        for (coll in readCollections(b)) {
            val resolved = b.resolveSource(coll, create = false) ?: continue
            for (y in b.members(resolved)) {
                val where = b.instantiate(resolved, y) ?: continue
                val not = negate(where)
                if (!b.holds(y, where) && !b.holds(y, not)) return ClosingStep.Decide(y, listOf(where, not))
            }
        }
        val sums = SumFinder().also { f -> b.entries().forEach { f.condition(it.second.cond) } }.found
        if (sums.isEmpty()) return null
        val analysis = ValueAnalysis(b, rowCap)
        for (sum in sums) {
            val field = sum.field ?: continue
            val resolved = b.resolveSource(sum.collection, create = false) ?: continue
            for (y in qualifying(b, resolved)) {
                val value = memberValue(b, sum.collection.elementShape, field, y) ?: continue
                if (needsReach(b, value)) return ClosingStep.Reach(y, elementValue(sum.collection.elementShape, field)!!)
                if (mayBeAbsent(value) && !analysis.isPresent(value) && !analysis.isAbsent(value)) {
                    return ClosingStep.Decide(y, listOf(Present(value)))
                }
            }
        }
        return null
    }

    /** Whether reading [value] would make a node, or needs a decision about an optional link first. */
    private fun needsReach(b: Branch, value: Value): Boolean {
        if (!mentionsRecordField(Compare(CompareOp.EQ, value, value))) return false
        val trial = b.copy()
        return try {
            trial.canonicalValue(value, create = true)
            trial.nodes.size != b.nodes.size
        } catch (n: NeedsPresence) {
            true
        } catch (c: Clash) {
            false
        }
    }

    /** The members of the resolved collection that meet the filter, or every member when the collection has no filter. */
    private fun qualifying(b: Branch, resolved: velle.prover.conditions.Collection): List<Int> =
        b.members(resolved).filter { y ->
            val where = b.instantiate(resolved, y)
            where == null || b.holds(y, where)
        }

    /** Applies the step [step] to the branch [c]. Used as the action of the search. */
    fun apply(c: Branch, step: ClosingStep.Reach) {
        c.canonicalValue(Grounder(subject = c.placeholder(step.node)).value(step.value), create = true)
    }

    /** The branches that add one more member to a collection that a count or a sum of [b] reads, one for each collection. */
    fun memberAdditions(b: Branch): List<Pair<Int, Collection>> =
        readCollections(b).mapIndexedNotNull { i, coll ->
            if (i < b.lastExtraIndex) return@mapIndexedNotNull null
            b.resolveSource(coll, create = false)?.let { i to it }
        }

    // ── Closing ─────────────────────────────────────────────────────────────

    /**
     * The exact facts about a branch in which every collection holds the members that the branch gives it. A pin variant above zero
     * also fixes one factor of every product of two values to a small number, so that the product becomes linear.
     */
    private inner class BranchClosure(private val b: Branch, private val variant: Int) : Closure {
        override fun expression(analysis: ValueAnalysis, atom: Value, linearizer: Linearizer): Pair<Lin, String> {
            val coll = if (atom is Count) atom.collection else (atom as Sum).collection
            val resolved = b.resolveSource(coll, create = false)
            val members = when {
                resolved != null -> b.members(resolved).map { y ->
                    val where = b.instantiate(resolved, y)
                    when {
                        where == null || b.holds(y, where) -> y to true
                        b.holds(y, negate(where)) -> y to false
                        else -> throw CannotClose(ClosingFailure.UNREADABLE, "${b.nodes.getValue(y).name} is not decided to meet or to miss the filter of a collection")
                    }
                }
                b.isAbsentSource(coll) -> emptyList()
                else -> throw CannotClose(ClosingFailure.UNREADABLE, "a collection of ${coll.elementShape} records could not be read from the branch")
            }
            val inside = members.filter { it.second }.map { it.first }
            val zero = Lin(Kind.NUM, Rational.ZERO, emptyMap())
            if (atom is Count) {
                val n = inside.size.toLong()
                return Lin(Kind.NUM, Rational.of(n), emptyMap()) to "${b.say(atom)} is $n in the closed example, which holds ${inside.size} ${coll.elementShape} records of the collection"
            }
            val sum = atom as Sum
            val field = sum.field ?: throw CannotClose(ClosingFailure.UNREADABLE, "a sum has no field")
            var total = zero
            val named = ArrayList<String>()
            for (y in inside) {
                val value = memberValue(b, coll.elementShape, field, y)
                    ?: throw CannotClose(ClosingFailure.UNREADABLE, "the field $field of ${coll.elementShape} could not be read")
                if (mayBeAbsent(value)) {
                    if (analysis.isAbsent(value)) continue
                    if (!analysis.isPresent(value)) throw CannotClose(ClosingFailure.UNREADABLE, "it is not decided whether $field is present")
                }
                val term = linearizer.lin(value)
                if (term == null || term.kind != Kind.NUM) throw CannotClose(ClosingFailure.UNREADABLE, "the field $field of ${coll.elementShape} is not a number that the reasoning reads")
                total += term
                named += b.nodes.getValue(y).name
            }
            val note = if (named.isEmpty()) "${b.say(atom)} is 0 in the closed example, which holds no ${coll.elementShape} record of the collection"
            else "${b.say(atom)} is the total of $field over ${named.joinToString(", ")}, the records that the closed example holds in the collection"
            return total to note
        }

        override fun pins(atoms: List<Atom>, linearizer: Linearizer): List<Pair<Lin, String>> {
            if (variant == 0) return emptyList()
            val k = Rational.of(((variant + 1) / 2).toLong())
            val right = variant % 2 == 1
            val out = ArrayList<Pair<Lin, String>>()
            for (atom in atoms) {
                val product = atom.value as? Arithmetic ?: continue
                if (product.op != "*") continue
                val l = linearizer.lin(product.left) ?: continue
                val r = linearizer.lin(product.right) ?: continue
                val (pinned, other) = if (right) r to l else l to r
                val unknown = linearizer.lin(product) ?: continue
                out += (pinned - Lin(Kind.NUM, k, emptyMap())) to "the ${if (right) "right" else "left"} factor of ${b.say(product)} is ${k.toPlain()} in the closed example"
                out += (unknown - other.scaled(k)) to "${b.say(product)} is then ${k.toPlain()} times the other factor"
            }
            return out
        }
    }

    /**
     * Tries to turn the finished branch [b] into an example that meets every part of the question [parts] (written about `this`,
     * the record with the id 0) and every constraint in use. When the evaluator rejects an example that has a product in it, the
     * step tries again with one factor of every product fixed to 1, 2, or 3, because the linear reasoning cannot see how a product
     * relates to the two values.
     */
    fun close(b: Branch, parts: List<Condition>): ClosingOutcome {
        var first: ClosingOutcome.Failed? = null
        for (variant in 0..MAX_PIN_VARIANT) {
            val solved = ValueAnalysis(b, rowCap, BranchClosure(b, variant)).closedSolution()
            val outcome: ClosingOutcome = when (solved) {
                is ClosedSolution.Unsolved -> ClosingOutcome.Failed(solved.kind, solved.why)
                is ClosedSolution.Solved -> checked(b, solved.values, parts)
            }
            if (outcome is ClosingOutcome.Closed) return outcome
            if (first == null) first = outcome as ClosingOutcome.Failed
            val hasProduct = (solved as? ClosedSolution.Solved)?.values?.keys?.any { it is Arithmetic && it.op == "*" } == true
            // Without a product, another pin variant changes nothing. An unsolved variant above zero only says that the pin does not fit.
            if (variant == 0 && !hasProduct) return outcome
            if (variant == 0 && solved is ClosedSolution.Unsolved) return outcome
        }
        return first!!
    }

    /** The example for a finished branch that holds no count or sum, built from the witness of its comparisons, and checked. */
    fun exactExample(b: Branch, parts: List<Condition>): ClosingOutcome =
        when (val solved = ValueAnalysis(b, rowCap).closedSolution()) {
            is ClosedSolution.Unsolved -> ClosingOutcome.Failed(solved.kind, solved.why)
            is ClosedSolution.Solved -> checked(b, solved.values, parts)
        }

    /**
     * An example for a finished branch whose only blockers are forms that the tableau reads as unknown values (see ValueTrials.kt): the
     * closing step first tries the branch as it is, with a factor of each product fixed, and then tries texts for the text fields that the
     * blockers read. Null when the blockers read something that no tried value can settle.
     */
    fun trialExample(b: Branch, parts: List<Condition>, blockers: List<Condition>): ClosingOutcome? {
        val forms = ValueForms.of(blockers) ?: return null
        val closed = close(b, parts)
        if (closed is ClosingOutcome.Closed || forms.textFields.isEmpty()) return closed
        val solved = ValueAnalysis(b, rowCap).closedSolution() as? ClosedSolution.Solved ?: return closed
        return triedTexts(b, parts, forms, solved.values) ?: closed
    }

    private fun triedTexts(b: Branch, parts: List<Condition>, forms: ValueForms, values: Map<Value, Rational>): ClosingOutcome.Closed? {
        val baseBuilder = ExampleBuilder(b, conditions, values)
        try { baseBuilder.build() } catch (cannot: CannotClose) { return null }
        val candidates = forms.candidates { field -> baseBuilder.textOf(field) }
        // Every field that the trials vary keeps the text of the first example unless a trial changes the field, so that changing one field
        // does not change the fresh texts that the builder would give the others.
        var baseChoices = TextChoices()
        for (field in forms.textFields) baseBuilder.textOf(field)?.let { baseChoices = baseChoices.with(field, it) }
        for (choices in trialChoices(forms.textFields, candidates, baseChoices, MAX_TEXT_TRIALS)) {
            val example = try { ExampleBuilder(b, conditions, values, textChoices = choices).build() } catch (cannot: CannotClose) { continue }
            if (check(example, parts) == null) return ClosingOutcome.Closed(example)
        }
        return null
    }

    private fun checked(b: Branch, values: Map<Value, Rational>, parts: List<Condition>): ClosingOutcome {
        // A node of a union of shapes may take any of several shapes, and the evaluator is the judge of which shape gives an example that holds.
        val candidates = b.nodes.values.associate { it.id to ExampleBuilder(b, conditions, values).candidateShapes(it) }.filterValues { it.size > 1 }
        var first: ClosingOutcome.Failed? = null
        for (choice in combinations(candidates)) {
            // The example of an act names a record for each required link that the branch leaves open, so that a reader can replay the act. When such an example
            // does not meet every part and every constraint, or cannot be built, the example without the filled links is tried.
            val filled = try { ExampleBuilder(b, conditions, values, choice, fillActs = true).build() } catch (c: CannotClose) { null }
            if (filled != null && check(filled, parts) == null) return ClosingOutcome.Closed(filled)
            val example = try {
                ExampleBuilder(b, conditions, values, choice).build()
            } catch (c: CannotClose) {
                return ClosingOutcome.Failed(c.kind, c.message ?: "the example could not be built")
            }
            val check = check(example, parts) ?: return ClosingOutcome.Closed(example)
            if (first == null) first = check
        }
        return first!!
    }

    /** The choices of one shape for each node, in order, at most [MAX_SHAPE_CHOICES] of them. The first choice picks the first shape of every node. */
    private fun combinations(candidates: Map<Int, List<String>>): List<Map<Int, String>> {
        val out = ArrayList<Map<Int, String>>()
        val nodes = candidates.keys.toList()
        val at = IntArray(nodes.size)
        while (out.size < MAX_SHAPE_CHOICES) {
            out += nodes.indices.associate { nodes[it] to candidates.getValue(nodes[it])[at[it]] }
            var i = nodes.size - 1
            while (i >= 0 && ++at[i] == candidates.getValue(nodes[i]).size) { at[i] = 0; i-- }
            if (i < 0) break
        }
        return out
    }

    /** Null when the example meets every part and every constraint, and otherwise the failure. A rejection names the example. */
    fun check(example: Example, parts: List<Condition>): ClosingOutcome.Failed? {
        val failure = checkParts(example, parts) ?: return null
        if (failure.kind != ClosingFailure.REJECTED) return ClosingOutcome.Failed(failure.kind, failure.why, example)
        val shown = example.toString().lines().joinToString("; ")
        return ClosingOutcome.Failed(failure.kind, "${failure.why}. The example was: ${if (shown.length > 600) shown.take(597) + "..." else shown}", example)
    }

    private fun checkParts(example: Example, parts: List<Condition>): ClosingOutcome.Failed? {
        parts.forEachIndexed { i, part ->
            when (evaluator.holds(example, 0, part)) {
                true -> {}
                false -> return ClosingOutcome.Failed(ClosingFailure.REJECTED, "part ${i + 1} of the question does not hold for the subject of the example")
                null -> return ClosingOutcome.Failed(ClosingFailure.UNEVALUABLE, "part ${i + 1} of the question: ${evaluator.why}")
            }
        }
        for (record in example.records) {
            for (p in constraints.appliesTo(conditions.model, record.shape)) {
                when (evaluator.holds(example, record.id, p.negated)) {
                    true -> {}
                    false -> return ClosingOutcome.Failed(ClosingFailure.REJECTED, "the constraint ${p.label} is broken by record #${record.id} (${record.shape})")
                    null -> return ClosingOutcome.Failed(ClosingFailure.UNEVALUABLE, "the constraint ${p.label} for record #${record.id}: ${evaluator.why}")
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
    private val b: Branch,
    private val conditions: Conditions,
    private val values: Map<Value, Rational>,
    /** The shape that each node of a union of shapes has in the example. A node that is not listed gets the first shape that the branch allows. */
    private val shapes: Map<Int, String> = emptyMap(),
    /**
     * Whether an act of the example gets a fresh record for each required link that the branch leaves open (and those records get fresh records for their own required links, to a depth of two).
     * The fresh records hold plain values and no link to any other record of the branch.
     */
    private val fillActs: Boolean = false,
    /** The texts that the value trials chose for some text fields, in place of the texts that this builder would choose (see ValueTrials.kt). */
    private val textChoices: TextChoices = TextChoices(),
) {

    private fun fieldKey(v: Value): Pair<Int, String>? {
        val f = plainValue(v) as? Field ?: return null
        val owner = (f.of as? RecordValue)?.record as? Placeholder ?: return null
        return owner.id to f.name
    }

    private val numbers = HashMap<Pair<Int, String>, Rational>()
    private val literalOf = HashMap<Pair<Int, String>, String>()
    private val booleans = HashMap<Pair<Int, String>, Boolean>()
    private val absent = HashSet<Pair<Int, String>>()
    private val different = HashMap<Pair<Int, String>, MutableSet<String>>()
    private val parent = HashMap<Pair<Int, String>, Pair<Int, String>>()
    private val textOfClass = HashMap<Pair<Int, String>, String>()

    /** The word that the equality reasoning chose for a field, which is `true` or `false` for a boolean. */
    private val chosenWord = HashMap<Pair<Int, String>, String>()
    private var freshTexts = 0

    /** The tests of the branch that read a `many` of texts (see ManyValues.kt). */
    private val manyTests: List<ManyTest> = ManyValues.testsOf(b.entries().map { it.second })

    private fun find(k: Pair<Int, String>): Pair<Int, String> {
        var x = k
        while (true) x = parent[x] ?: return x
    }

    private fun union(x: Pair<Int, String>, y: Pair<Int, String>) {
        val a = find(x)
        val c = find(y)
        if (a != c) parent[c] = a
    }

    /** The records of the example are numbered from 0 in the order of the nodes, so that a merge of two nodes leaves no gap. */
    private val numbering: Map<Int, Int> = b.nodes.keys.withIndex().associate { (i, id) -> id to i }

    private fun number(id: Int): Int = numbering.getValue(id)

    fun build(): Example {
        for ((v, r) in values) fieldKey(v)?.let { numbers[it] = r }
        for ((_, e) in b.entries()) {
            val c = e.cond
            if (c is Compare && c.op == CompareOp.EQ) {
                val lk = fieldKey(c.left)
                val rk = fieldKey(c.right)
                val lit = (c.left as? Literal) ?: (c.right as? Literal)
                if (lk != null && rk != null) union(lk, rk)
                val key = lk ?: rk
                if (key != null && lit != null) {
                    if (lit.kind == "text") literalOf[key] = lit.text
                    if (lit.kind == "boolean") booleans[key] = lit.text == "true"
                }
            }
            if (c is Not && c.inner is Present) fieldKey((c.inner as Present).value)?.let { absent.add(it) }
            // A text that must differ from a literal: either `!=` with the literal, or the negation of `==`.
            val unequal = if (c is Not) c.inner as? Compare else c as? Compare
            if (unequal != null && ((c is Not && unequal.op == CompareOp.EQ) || (c !is Not && unequal.op == CompareOp.NE))) {
                val key = fieldKey(unequal.left) ?: fieldKey(unequal.right)
                val lit = (unequal.left as? Literal) ?: (unequal.right as? Literal)
                if (key != null && lit != null && lit.kind == "text") different.getOrPut(key) { HashSet() }.add(lit.text)
            }
        }
        // The equality reasoning knows every class of texts, words, and booleans, and the value that the class must have.
        val equalities = ValueAnalysis(b).equalities
        for ((term, rep) in equalities.classes()) {
            val a = fieldKey(term) ?: continue
            val c = fieldKey(rep) ?: continue
            union(a, c)
        }
        for ((k, text) in literalOf) textOfClass[find(k)] = text
        for ((term, word) in equalities.words()) {
            val key = fieldKey(term) ?: continue
            chosenWord[key] = word
            textOfClass[find(key)] = word
        }
        textChoices.forEach { field, text -> textOfClass[find(field.node to field.field)] = text }

        val records = ArrayList<ExampleRecord>()
        val fresh = ArrayList<ExampleRecord>()
        var nextId = b.nodes.size
        var freshKey = -1
        val model = conditions.model
        fun freshRecord(type: VType, depth: Int): Int {
            val named = type.instanceShape() ?: throw CannotClose(ClosingFailure.UNREADABLE, "a required link has no shape")
            val shape = if (named in model.shapes) named else model.basesOf(named).singleOrNull()
                ?: throw CannotClose(ClosingFailure.UNREADABLE, "the shape $named has no single base shape")
            if (depth > 2) throw CannotClose(ClosingFailure.UNREADABLE, "the required links of $shape lead too deep")
            val members = model.membersOf(shape)
            val key = freshKey--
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
                scalar(key to info.name, if (optional) (info.type as VType.Optional).inner else info.type)?.let { scalars[info.name] = it }
            }
            fresh += ExampleRecord(id, shape, "a $shape that the act names", scalars, links)
            return id
        }
        for (node in b.nodes.values) {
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
                    val target = b.edges[node.id to info.name]?.let { number(it) }
                    if (target != null) links[info.name] = target
                    else if (info.type is VType.Optional) links[info.name] = null
                    else if (fillActs && shape in model.exposed + model.transients) links[info.name] = freshRecord(info.type, 1)
                    continue
                }
                val key = node.id to info.name
                val optional = info.type is VType.Optional
                if (optional && key in absent) { scalars[info.name] = null; continue }
                scalar(key, if (optional) (info.type as VType.Optional).inner else info.type)?.let { scalars[info.name] = it }
            }
            val many = LinkedHashMap<String, MutableList<Int>>()
            for ((owner, field, member) in b.multi) if (owner == node.id) many.getOrPut(field) { ArrayList() }.add(number(member))
            records += ExampleRecord(number(node.id), shape, node.name, scalars, links, many)
        }
        records += fresh.sortedBy { it.id }
        val now = values[Now]?.let { ExDateTime(toDecimal(it)) }
        val today = values[Today]?.let { ExDate(toDecimal(it)) }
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
        for ((_, e) in b.entries()) {
            val (inner, positive) = (e.cond as? Not)?.let { it.inner to false } ?: (e.cond to true)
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
    fun textOf(field: TextField): String? = textOfClass[find(field.node to field.field)]

    private fun concreteShape(node: Node): String = shapes[node.id] ?: candidateShapes(node).first()

    private fun toDecimal(r: Rational): BigDecimal =
        if (r.isInteger) BigDecimal(r.num) else BigDecimal(r.num).divide(BigDecimal(r.den), MathContext.DECIMAL128)

    private fun scalar(key: Pair<Int, String>, type: VType): ExValue? {
        val number = numbers[key]
        return when (type) {
            is VType.Num -> ExNumber(number?.let { toDecimal(it) } ?: BigDecimal.ZERO, type.name == "integer" || type.name == "long")
            is VType.Ext -> {
                val words = conditions.model.enums[type.qualifiedName.substringAfter('.')]?.words
                when {
                    type.qualifiedName.substringAfterLast('.') == "Money" -> ExNumber(number?.let { toDecimal(it) } ?: BigDecimal.ZERO, false)
                    // A field that takes one of a few words holds a word. The word is the literal that the branch forces, or a word that the branch does not rule out.
                    words != null -> ExText(
                        textOfClass[find(key)]
                            ?: (words.firstOrNull { it !in different[key].orEmpty() } ?: words.first()).also { textOfClass[find(key)] = it },
                    )
                    // A field of an ordered type that the question read as a number (OrderedExtensionConstants) holds the number chosen for it, and a
                    // field of a type that reads number constants, which the question does not constrain, holds zero.
                    number != null -> ExNumber(toDecimal(number), false)
                    conditions.model.registry[type.qualifiedName]?.literals?.fromNumber != null -> ExNumber(BigDecimal.ZERO, false)
                    else -> throw CannotClose(ClosingFailure.UNREADABLE, "no value was chosen for a field of the type ${type.qualifiedName}")
                }
            }
            VType.Text, VType.UuidT, VType.BytesT, VType.Id -> ExText(textOfClass[find(key)] ?: "text ${++freshTexts}".also { textOfClass[find(key)] = it })
            VType.Bool -> ExBool(chosenWord[key]?.let { it == "true" } ?: booleans[key] ?: false)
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
