package velle.conditionsolver.tableau

import velle.conditionsolver.conditions.AtLeast
import velle.conditionsolver.conditions.AtMost
import velle.conditionsolver.conditions.Collection
import velle.conditionsolver.conditions.Condition
import velle.conditionsolver.conditions.Conditions
import velle.conditionsolver.conditions.Count
import velle.conditionsolver.conditions.Direction
import velle.conditionsolver.conditions.Latest
import velle.conditionsolver.conditions.Now
import velle.conditionsolver.conditions.RecordValue
import velle.conditionsolver.conditions.Related
import velle.conditionsolver.conditions.Relationship
import velle.conditionsolver.conditions.Rewriter
import velle.conditionsolver.conditions.Subject
import velle.conditionsolver.conditions.Sum
import velle.conditionsolver.conditions.Today
import velle.conditionsolver.conditions.Value
import velle.conditionsolver.conditions.unresolvedReasons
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
    private val movement: ProhibitionMovement,
    private val firesOnCommit: (RuleDecl) -> Boolean,
    private val ancestorsOf: (String) -> Set<String>,
) {
    private val model = conditions.model

    private fun sameShape(a: String, b: String): Boolean {
        val named = setOf(b) + model.basesOf(b)
        return a in named || model.basesOf(a).any { it in named }
    }

    /** Every shape that a record can arrive as: the kept acts, the transient acts, and every part that arrives with one of them. */
    private val arrivals: Set<String> =
        (model.exposed + model.transients).flatMap { model.closureShapes(it) + it }.toSet()

    private val memo = HashMap<String, Boolean>()

    /**
     * Whether the record that the rule fires for is certainly the record that arrives in the current transaction. That holds when:
     * - the rule runs inside the transaction (no `after commit`, no schedule) and does not fire on leaving or deletion;
     * - the rule is about one kept act (the arriving act, or a refinement of it);
     * - the only way for a record to enter the condition of the rule is the arrival of the record, or a write of a rule that is itself about the arriving
     *   record and writes only the record that the rule fires for, or creates a record that points at that record.
     * When the tableau cannot tell, the answer is false.
     */
    fun isArriving(rule: String): Boolean = decide(rule, linkedSetOf())

    private fun decide(rule: String, assumed: MutableSet<String>): Boolean {
        memo[rule]?.let { return it }
        // A cycle of rules that only write their own record adds no entry from outside, so a rule that is being decided counts as arriving while its cycle is checked.
        if (rule in assumed) return true
        assumed += rule
        val answer = try { compute(rule, assumed) } catch (e: RuntimeException) { false }
        assumed -= rule
        if (assumed.isEmpty()) memo[rule] = answer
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
        return moves.all { m -> m.shape != "?" && m.unsupported == null && entersOnlyTheRecord(m, subject, assumed) }
    }

    /**
     * Whether the condition reads only the record that the rule fires for and collections of records that point at the record. A read of the clock lets a stored
     * record enter the condition as time passes. A read through another record, or over every record of a shape, or over a shape that arrives by itself, lets a
     * stored record enter the condition when something else changes.
     */
    private fun readsOnlyTheRecord(c: Condition): Boolean {
        var clean = true
        fun source(coll: Collection) {
            val s = coll.source
            val fromTheRecord = s is Related && (s.from as? RecordValue)?.record is Subject
            if (!fromTheRecord || arrivals.any { sameShape(coll.elementShape, it) }) clean = false
        }
        object : Rewriter() {
            override fun value(v: Value): Value {
                when (v) {
                    Now, Today -> clean = false
                    is Count -> source(v.collection)
                    is Sum -> source(v.collection)
                    is Latest -> source(v.collection)
                    is velle.conditionsolver.conditions.Field -> if (v.of !is RecordValue || (v.of as RecordValue).record !is Subject) clean = false
                    else -> {}
                }
                return super.value(v)
            }

            override fun condition(c: Condition): Condition {
                when (c) {
                    is AtLeast -> source(c.collection)
                    is AtMost -> source(c.collection)
                    else -> {}
                }
                return super.condition(c)
            }
        }.condition(c)
        return clean
    }

    private class Statement<T>(val item: T, val inLoop: Boolean)

    private fun walk(items: List<BodyItem>, loop: Boolean, assigns: MutableList<Statement<Assignment>>, creates: MutableList<Statement<Creation>>, deletes: MutableList<DeleteStmt>) {
        for (item in items) when (item) {
            is Assignment -> assigns += Statement(item, loop)
            is Creation -> creates += Statement(item, loop)
            is DeleteStmt -> deletes += item
            is ForEach -> walk(item.body, true, assigns, creates, deletes)
            else -> {}
        }
    }

    /** Whether the write [m] of a rule brings a record into the condition only when the record is the record that the writing rule fires for, which is itself the arriving record. */
    private fun entersOnlyTheRecord(m: ProhibitionMovement.Move, subject: String, assumed: MutableSet<String>): Boolean {
        val writer = conditions.rules.first { it.name == m.rule }
        val writerSubject = writer.bases.singleOrNull() ?: return false
        if (!sameShape(writerSubject, subject) || !decide(m.rule, assumed)) return false
        val assigns = mutableListOf<Statement<Assignment>>()
        val creates = mutableListOf<Statement<Creation>>()
        val deletes = mutableListOf<DeleteStmt>()
        walk(writer.decl.body, false, assigns, creates, deletes)
        return when (m.kind) {
            ProhibitionMovement.Move.Kind.DELETE -> false
            ProhibitionMovement.Move.Kind.ASSIGN -> {
                val mine = assigns.filter { Printer.expr(it.item.target) == m.written }
                mine.isNotEmpty() && mine.all { s ->
                    val t = s.item.target
                    !s.inLoop && s.item.filter == null && (t.segs.isEmpty() || (t.root == "this" && t.segs.size == 1))
                }
            }
            ProhibitionMovement.Move.Kind.CREATE -> {
                val refinedAs = (writer.decl.condition as? RefName)?.name?.takeIf { it in model.refinements }
                creates.filter { sameShape(it.item.shape, m.shape) }.all { s ->
                    val c = s.item
                    if (s.inLoop || c.forExpr != null) return@all false
                    val members = model.membersOf(c.shape)
                    c.fields.all { f ->
                        val target = members[f.name]?.type?.instanceShape()
                        if (target == null || !sameShape(target, subject)) return@all true
                        val v = conditions.writtenValue(f.value, writerSubject, refinedAs)
                        (v as? RecordValue)?.record is Subject
                    }
                }
            }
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
            fun see(c: Collection) { read += c.elementShape }
            override fun value(v: Value): Value {
                when (v) {
                    is Count -> see(v.collection)
                    is Sum -> see(v.collection)
                    is Latest -> see(v.collection)
                    else -> {}
                }
                return super.value(v)
            }

            override fun condition(c: Condition): Condition {
                when (c) {
                    is AtLeast -> see(c.collection)
                    is AtMost -> see(c.collection)
                    else -> {}
                }
                return super.condition(c)
            }
        }
        about.forEach { finder.condition(it) }
        val out = mutableListOf<Condition>()
        val links = mutableListOf<ArrivalLink>()
        for (shape in read) {
            if (inline.any { sameShape(shape, it) } || earlierCreates.any { sameShape(shape, it.shape) }) continue
            val members = runCatching { model.membersOf(shape) }.getOrNull() ?: continue
            for (info in members.values) {
                if (info.inverse != null || info.derived != null || info.type is VType.Coll || info.type is VType.CollS) continue
                val target = info.type.instanceShape() ?: continue
                if (!sameShape(target, subject)) continue
                val relationship = Relationship(shape, info.name, target, Direction.BACKWARD, false)
                out += AtMost(0, Collection(Related(RecordValue(Subject(subject)), relationship), shape, null))
                links += ArrivalLink(shape, info.name)
            }
        }
        return ArrivalFacts(out, links)
    }
}
