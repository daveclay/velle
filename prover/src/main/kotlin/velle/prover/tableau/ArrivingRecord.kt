package velle.prover.tableau

import velle.prover.conditions.AtLeast
import velle.prover.conditions.AtMost
import velle.prover.conditions.Collection
import velle.prover.conditions.Condition
import velle.prover.conditions.Conditions
import velle.prover.conditions.Count
import velle.prover.conditions.Direction
import velle.prover.conditions.Latest
import velle.prover.conditions.Now
import velle.prover.conditions.RecordValue
import velle.prover.conditions.Related
import velle.prover.conditions.Relationship
import velle.prover.conditions.Rewriter
import velle.prover.conditions.Subject
import velle.prover.conditions.Sum
import velle.prover.conditions.Today
import velle.prover.conditions.Value
import velle.prover.conditions.unresolvedReasons
import velle.Assignment
import velle.BodyItem
import velle.Creation
import velle.DeleteStmt
import velle.ForEach
import velle.Printer
import velle.RefName
import velle.RuleDecl
import velle.VType

/*
 * The fact "an arriving record is new".
 *
 * The door of a commit is "the books before, plus the act" (evaluation.md). The instance of the arriving act does not exist before the arrival
 * commit, so no stored record can point at the instance. Only two kinds of record can point at the instance in the state that a rule reads:
 * the inline parts that arrive with the act (Reference section 6, "Inline part creation"), and the records that rules create later in the same transaction.
 *
 * A question about a rule whose subject is certainly the arriving record may therefore say: for each shape E with a link field that points at the subject,
 * the collection of E records that point at the subject holds no record, unless E can arrive inline with the act or an earlier rule of the cascade creates E.
 * The fact is a plain condition (`at most 0` over the collection that follows the link backward), so it goes into the question next to the other parts. The tableau,
 * the example that the tableau builds, and the run of the whole transaction on the example then respect the fact without any change of their own.
 *
 * Three groups of records are left out of the fact, so that the fact never forbids a state that the transaction can reach:
 * - a shape that can arrive inline with the act, because the inline parts count;
 * - a shape that a rule creates and that leads to the rule (an ancestor in the cascade), because that earlier rule has already run when the rule fires;
 * - every shape, when some rule has a write that the tableau cannot resolve, because the unresolved write may create any shape.
 *
 * A sibling rule that creates E, and that may have run earlier, is not left out. The question does not model what a sibling does. Instead, the caller turns a
 * finding that depends on the fact into "could not tell" when a firing that may still be waiting moves the constraint (see `withWaiting` in [Refusals]).
 */

/** The records that the fact forbids: no stored record of [shape] points through [field] at the subject. */
internal data class ArrivalLink(val shape: String, val field: String)

/** The conditions to add to a question, and the links that the independent check must find empty in the example. */
internal class ArrivalFacts(val conditions: List<Condition>, val links: List<ArrivalLink>) {
    val isEmpty get() = conditions.isEmpty()

    companion object {
        val NONE = ArrivalFacts(emptyList(), emptyList())
    }
}

/**
 * Decides which rules fire for a record that is certainly the arriving record, and builds the fact for such a rule.
 * [firesOnCommit] says whether a rule runs inside the transaction, and [ancestorsOf] lists the rules whose cascade reaches the given rule.
 */
internal class ArrivingRecord(
    private val conditions: Conditions,
    private val writes: RuleWrites,
    private val movement: ConstraintMovement,
    private val firesOnCommit: (RuleDecl) -> Boolean,
    private val ancestorsOf: (String) -> Set<String>,
) {
    private val model = conditions.model

    private fun sameShape(shape: String, base: String): Boolean {
        val named = setOf(base) + model.basesOf(base)
        return shape in named || model.basesOf(shape).any { it in named }
    }

    /** Every shape that a record can arrive as: the stored acts, the unstored acts, and every part that arrives with one of them. */
    private val arrivals: Set<String> =
        (model.exposed + model.transients).flatMap { model.closureShapes(it) + it }.toSet()

    /** One question whether the record that a rule fires for is certainly the arriving record: the name of the rule. */
    private data class ArrivingQuestion(val rule: String)

    /** The answer to each question decided outside a cycle of rules, kept under its question. */
    private class ArrivingAnswers {
        private val answerByQuestion = HashMap<ArrivingQuestion, Boolean>()

        /** The answer kept for [question], or null when the question was not decided yet. */
        fun answerTo(question: ArrivingQuestion): Boolean? = answerByQuestion[question]

        /** Keeps [answer] for [question]. */
        fun keep(question: ArrivingQuestion, answer: Boolean) {
            answerByQuestion[question] = answer
        }
    }

    private val arrivingAnswers = ArrivingAnswers()

    /**
     * Whether the record that the rule fires for is certainly the record that arrives in the current transaction. That holds when:
     * - the rule runs inside the transaction (no `after commit`, no schedule) and does not fire on leaving or deletion;
     * - the rule is about one stored act (the arriving act, or a refinement of it);
     * - the only way for a record to enter the condition of the rule is the arrival of the record, or a write of a rule that is itself about the arriving
     *   record and writes only the record that the rule fires for, or creates a record that points at that record.
     * When the tableau cannot tell, the answer is false.
     */
    fun isArriving(rule: String): Boolean = decide(rule, linkedSetOf())

    private fun decide(rule: String, assumed: MutableSet<String>): Boolean {
        arrivingAnswers.answerTo(ArrivingQuestion(rule))?.let { return it }
        // A cycle of rules that only write their own record adds no entry from outside, so a rule that is being decided counts as arriving while its cycle is checked.
        if (rule in assumed) return true
        assumed += rule
        val answer = try { compute(rule, assumed) } catch (error: RuntimeException) { false }
        assumed -= rule
        if (assumed.isEmpty()) arrivingAnswers.keep(ArrivingQuestion(rule), answer)
        return answer
    }

    private fun compute(rule: String, assumed: MutableSet<String>): Boolean {
        val resolved = conditions.rules.first { it.name == rule }
        val decl = resolved.decl
        if (!firesOnCommit(decl) || decl.trigger.exit) return false
        val subject = resolved.bases.singleOrNull() ?: return false
        if (subject !in model.exposed) return false
        val trigger = conditions.expanded(resolved.condition)
        if (trigger.unresolvedReasons().isNotEmpty() || !readsOnlyTheRecord(trigger)) return false
        val moves = movement.moves(trigger) ?: return false
        return moves.all { move -> move.kind != ConstraintMovement.Move.Kind.UNRESOLVED && move.unsupported == null && entersOnlyTheRecord(move, subject, assumed) }
    }

    /**
     * Whether the condition reads only the record that the rule fires for and collections of records that point at the record. A read of the clock lets a stored
     * record enter the condition as time passes. A read through another record, or over every record of a shape, or over a shape that arrives by itself, lets a
     * stored record enter the condition when something else changes.
     */
    private fun readsOnlyTheRecord(trigger: Condition): Boolean {
        var clean = true
        fun source(collection: Collection) {
            val collectionSource = collection.source
            val fromTheRecord = collectionSource is Related && (collectionSource.from as? RecordValue)?.record is Subject
            if (!fromTheRecord || arrivals.any { sameShape(collection.elementShape, it) }) clean = false
        }
        object : Rewriter() {
            override fun value(value: Value): Value {
                when (value) {
                    Now, Today -> clean = false
                    is Count -> source(value.collection)
                    is Sum -> source(value.collection)
                    is Latest -> source(value.collection)
                    is velle.prover.conditions.Field -> if (value.of !is RecordValue || (value.of as RecordValue).record !is Subject) clean = false
                    else -> {}
                }
                return super.value(value)
            }

            override fun condition(condition: Condition): Condition {
                when (condition) {
                    is AtLeast -> source(condition.collection)
                    is AtMost -> source(condition.collection)
                    else -> {}
                }
                return super.condition(condition)
            }
        }.condition(trigger)
        return clean
    }

    private class Statement<T>(val item: T, val inLoop: Boolean)

    private fun walk(items: List<BodyItem>, inLoop: Boolean, assigns: MutableList<Statement<Assignment>>, creates: MutableList<Statement<Creation>>, deletes: MutableList<DeleteStmt>) {
        for (item in items) when (item) {
            is Assignment -> assigns += Statement(item, inLoop)
            is Creation -> creates += Statement(item, inLoop)
            is DeleteStmt -> deletes += item
            is ForEach -> walk(item.body, true, assigns, creates, deletes)
            else -> {}
        }
    }

    /** Whether the write [move] of a rule brings a record into the condition only when the record is the record that the writing rule fires for, which is itself the arriving record. */
    private fun entersOnlyTheRecord(move: ConstraintMovement.Move, subject: String, assumed: MutableSet<String>): Boolean {
        val writer = conditions.rules.first { it.name == move.rule }
        val writerSubject = writer.bases.singleOrNull() ?: return false
        if (!sameShape(writerSubject, subject) || !decide(move.rule, assumed)) return false
        val assigns = mutableListOf<Statement<Assignment>>()
        val creates = mutableListOf<Statement<Creation>>()
        val deletes = mutableListOf<DeleteStmt>()
        walk(writer.decl.body, false, assigns, creates, deletes)
        return when (move.kind) {
            ConstraintMovement.Move.Kind.DELETE, ConstraintMovement.Move.Kind.UNRESOLVED -> false
            ConstraintMovement.Move.Kind.ASSIGN -> {
                val mine = assigns.filter { Printer.expr(it.item.target) == move.written }
                mine.isNotEmpty() && mine.all { writesOnlyTheRecord(it) }
            }
            ConstraintMovement.Move.Kind.CREATE -> {
                val refinedAs = (writer.decl.condition as? RefName)?.name?.takeIf { it in model.refinements }
                creates.filter { sameShape(it.item.shape, move.shape) }.all { pointsOnlyAtTheRecord(it, subject, writerSubject, refinedAs) }
            }
        }
    }

    /** Whether the assignment writes a field of the record that the rule fires for, outside every block and without a filter. */
    private fun writesOnlyTheRecord(statement: Statement<Assignment>): Boolean {
        val target = statement.item.target
        return !statement.inLoop && statement.item.filter == null && (target.segs.isEmpty() || (target.root == "this" && target.segs.size == 1))
    }

    /** Whether every field of the creation that points at a record of [subject] points at the record that the writing rule fires for. */
    private fun pointsOnlyAtTheRecord(statement: Statement<Creation>, subject: String, writerSubject: String, refinedAs: String?): Boolean {
        val creation = statement.item
        if (statement.inLoop || creation.forExpr != null) return false
        val members = model.membersOf(creation.shape)
        return creation.fields.all { field ->
            val target = members[field.name]?.type?.instanceShape()
            if (target == null || !sameShape(target, subject)) return@all true
            val written = conditions.writtenValue(field.value, writerSubject, refinedAs)
            (written as? RecordValue)?.record is Subject
        }
    }

    /** The shapes of records that can arrive together with a record of [subject], and so may point at the record from the commit of the arrival. */
    private fun arrivesWith(subject: String): Set<String> = buildSet {
        for (act in model.exposed + model.transients) {
            val closure = model.closureShapes(act)
            if (act == subject) addAll(closure - act)
            else if (subject in closure) addAll(closure)
        }
    }

    /**
     * The fact for a question about the rule [rule] that mentions [about]. The result holds one condition for each link that points at the subject from a shape that
     * [about] reads as a collection, and that no inline part and no earlier rule of the cascade can fill. It is empty when the subject is not certainly the arriving record.
     */
    fun facts(rule: String, about: List<Condition>): ArrivalFacts {
        if (!isArriving(rule) || writes.unresolvedRules.isNotEmpty()) return ArrivalFacts.NONE
        val subject = conditions.rules.first { it.name == rule }.bases.single()
        val inline = arrivesWith(subject)
        val earlier = ancestorsOf(rule)
        val earlierCreates = writes.creates.filter { it.rule in earlier }
        val read = linkedSetOf<String>()
        val finder = object : Rewriter() {
            fun see(collection: Collection) { read += collection.elementShape }
            override fun value(value: Value): Value {
                when (value) {
                    is Count -> see(value.collection)
                    is Sum -> see(value.collection)
                    is Latest -> see(value.collection)
                    else -> {}
                }
                return super.value(value)
            }

            override fun condition(condition: Condition): Condition {
                when (condition) {
                    is AtLeast -> see(condition.collection)
                    is AtMost -> see(condition.collection)
                    else -> {}
                }
                return super.condition(condition)
            }
        }
        about.forEach { finder.condition(it) }
        val out = mutableListOf<Condition>()
        val links = mutableListOf<ArrivalLink>()
        for (shape in read) {
            if (inline.any { sameShape(shape, it) } || earlierCreates.any { sameShape(shape, it.shape) }) continue
            val members = runCatching { model.membersOf(shape) }.getOrNull() ?: continue
            for (info in members.values) {
                val target = linkTarget(info, subject) ?: continue
                val relationship = Relationship(shape, info.name, target, Direction.BACKWARD, false)
                out += AtMost(0, Collection(Related(RecordValue(Subject(subject)), relationship), shape, null))
                links += ArrivalLink(shape, info.name)
            }
        }
        return ArrivalFacts(out, links)
    }

    /** The shape that the member points at, when the member is a stored link to one record of [subject], and null otherwise. */
    private fun linkTarget(info: velle.MemberInfo, subject: String): String? {
        if (info.inverse != null || info.derived != null || info.type is VType.Coll || info.type is VType.CollS) return null
        val target = info.type.instanceShape() ?: return null
        return if (sameShape(target, subject)) target else null
    }
}
