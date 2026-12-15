package velle.conditionsolver.tableau

import velle.conditionsolver.conditions.Call
import velle.conditionsolver.conditions.Compare
import velle.conditionsolver.conditions.CompareOp
import velle.conditionsolver.conditions.Condition
import velle.conditionsolver.conditions.Conditional
import velle.conditionsolver.conditions.Conditions
import velle.conditionsolver.conditions.Field
import velle.conditionsolver.conditions.Literal
import velle.conditionsolver.conditions.Not
import velle.conditionsolver.conditions.RecordValue
import velle.conditionsolver.conditions.Rewriter
import velle.conditionsolver.conditions.Subject
import velle.conditionsolver.conditions.Value
import velle.conditionsolver.conditions.normalize
import velle.conditionsolver.conditions.unresolvedReasons
import java.math.BigDecimal
import velle.Assignment
import velle.BodyItem
import velle.Creation
import velle.ForEach
import velle.Model
import velle.PathExpr
import velle.Printer
import velle.RefName
import velle.StoredProp
import velle.VType

/**
 * Which side of a constant a bound keeps a field on. [ABOVE] and [BELOW] are the strict sides: the field never equals the constant. [fromBelow] is true for the sides
 * that keep the field from falling to or under the constant, and [strict] is true for the sides that leave the constant out.
 */
enum class BoundSide(val symbol: String, val op: CompareOp, val fromBelow: Boolean, val strict: Boolean) {
    AT_LEAST(">=", CompareOp.GE, true, false),
    AT_MOST("<=", CompareOp.LE, false, false),
    ABOVE(">", CompareOp.GT, true, true),
    BELOW("<", CompareOp.LT, false, true),
}

/**
 * A simple bound on a stored number: every record of [shape] holds a value in [field] that is [side] the constant. The field is never optional,
 * so the bound never has to say what an absent value means.
 */
data class Bound(val shape: String, val field: String, val side: BoundSide, val constant: Literal, val type: VType) {
    val text: String = "$shape.$field ${side.symbol} ${constant.text}"

    /** The fact about a record of [shape], written over `this`: the field of the record stays on the right side of the constant. */
    internal fun holds(): Condition =
        normalize(Compare(side.op, Field(RecordValue(Subject(shape)), shape, field, type, false), constant))
}

/** A bound that the rules keep, with the reasons that the proof checked, one line for each way that a record comes to exist and for each write. */
data class ProvenBound(
    val bound: Bound,
    /** The pass of the search in which the bound was proven: a bound that needs another bound has a later pass. */
    val pass: Int,
    val creators: List<String>,
    val writers: List<String>,
) {
    val text: String = bound.text
}

/** A candidate that the rules do not keep, or that the tableau could not show to be kept, with the first reason that stopped the proof. */
data class UnprovenBound(val bound: Bound, val reason: String, val fromStartingValue: Boolean)

/** What the search for bounds found in one spec. */
data class ProvenBounds(val proven: List<ProvenBound>, val unproven: List<UnprovenBound>) {
    companion object {
        val NONE = ProvenBounds(emptyList(), emptyList())
    }
}

/**
 * Proves simple bounds on stored numbers from the rules, by induction.
 *
 * A candidate is `f >= c` or `f <= c` for a stored, non-optional number `f` of a shape `S` and a constant `c`. The candidates are the starting value of
 * every field with `initially c` (both sides), and every constant that the conditions of the spec compare with the field (both sides),
 * and every constant in the refusals of an act that a rule triggers on, for each field that the rule creates or writes. The refusals of the act are facts about the act record
 * in the proof, because Velle checks them when the act arrives, so a rule that copies an act field into a stored field keeps the bound that the refusal states.
 * A candidate is proven when all of these hold:
 *
 * - **Every way that a record of S comes to exist gives `f` a value within the bound.** A record that arrives with an act, or as a part of an act,
 *   has any value of `f` that the prohibitions about S allow, because the act's refusals are checked at the door. A record of a shape that no act and no rule
 *   creates comes from outside Velle, and meets the prohibitions and nothing else. In both cases the prohibitions about S must state the bound. A rule that creates
 *   S gives `f` the value of its creation block, or the starting value of the field when the block leaves the field out. The tableau is asked whether that value can break the
 *   bound, given the trigger of the rule and the state that the rule reads. A creation inside a `for each` block, or in the compact `for` form, fails the candidate.
 * - **Every write to `f` keeps the bound.** The tableau is asked whether the value that the assignment writes can break the bound, given the trigger of the rule, the state
 *   that the rule reads, and the bound on the value before the write. A write inside a `for each` block, a filtered write, or a write through a path that does not resolve fails
 *   the candidate. A write that [RuleWrites] cannot resolve at all fails every candidate, because the write might be to any field.
 * - Deleting a record changes nothing about the records that remain, so deletions are not part of the proof.
 *
 * Each candidate is proven alone: the proof assumes only its own bound on the old state. The bounds that a pass proves are then used as facts in the proofs of the
 * next pass, and the search repeats until a pass proves nothing new. Using a bound that is already proven is sound, and using candidates that are not proven is not.
 *
 * A proven bound holds in every state that the acts and the rules can produce, between commits too, because every write keeps the bound. A prohibition over a kept shape
 * holds only at the end of a transaction, so the proof never uses a prohibition about S as a fact about a record that a rule creates, and a rule that reads a state between commits
 * is asked with the prohibitions that no rule moves.
 *
 * [readsSettledBooks] says, for a rule, whether the rule reads the settled books (every prohibition holds) instead of a state between commits. The default says that
 * no rule does, which uses fewer facts and is always sound.
 *
 * The component reads the Model and the resolved conditions and nothing else. Velle's own validation is not used.
 */
class InductiveFacts(
    private val conditions: Conditions,
    private val readsSettledBooks: (String) -> Boolean = { false },
) {
    private val model: Model = conditions.model
    private val writes = RuleWrites(model)
    private val maxMin = SplitMaxMin()

    /** A statement of a rule body, with whether the statement sits inside a `for each` block. */
    private class Statement<Item>(val item: Item, val inLoop: Boolean)

    private inner class RuleView(val name: String) {
        val resolved = conditions.rules.first { it.name == name }
        val decl = resolved.decl
        val subject: String? = resolved.bases.singleOrNull()
        val refinedAs: String? = (decl.condition as? RefName)?.name?.takeIf { it in model.refinements }
        val triggerParts: List<Condition> = if (decl.trigger.exit) emptyList() else listOf(conditions.expanded(resolved.condition))
        val booksRead = subject != null && readsSettledBooks(name)
        val creations = mutableListOf<Statement<Creation>>()
        val assignments = mutableListOf<Statement<Assignment>>()

        init {
            fun walk(list: List<BodyItem>, loop: Boolean) {
                for (item in list) when (item) {
                    is Creation -> creations += Statement(item, loop)
                    is Assignment -> assignments += Statement(item, loop)
                    is ForEach -> walk(item.body, true)
                    else -> {}
                }
            }
            walk(decl.body, false)
        }

        /** The value of [expr] in the state that the rule reads, or a refusal to read it. */
        fun value(expr: velle.Expr): Value {
            val writtenValue = conditions.writtenValue(expr, subject!!, refinedAs)
            writtenValue.unresolvedReasons().firstOrNull()?.let { throw Stop("the expression ${Printer.expr(expr)} is not resolved: $it") }
            return writtenValue
        }
    }

    /** The proof of a candidate stopped for a reason, which becomes the reason in [UnprovenBound]. */
    private class Stop(why: String) : RuntimeException(why, null, false, false)

    /** The view of each rule that a proof has looked at, made the first time that the rule is asked for. */
    private inner class RuleViews {
        private val viewByRule = HashMap<String, RuleView>()

        fun viewOf(rule: String): RuleView = viewByRule.getOrPut(rule) { RuleView(rule) }
    }

    private val views = RuleViews()
    private fun view(rule: String) = views.viewOf(rule)

    /** The two tableaus of the proofs: one that uses every prohibition, and one that uses the prohibitions that hold between commits. */
    private class BookTableaus(val settledBooks: Tableau, val betweenCommits: Tableau)

    /** The facts that the proofs may use: the bounds proven so far. The tableaus are built again whenever the list grows. */
    private var assumed: List<ProvenBound> = emptyList()
    private var tableaus: BookTableaus? = null

    private fun tableauFor(books: Boolean): Tableau {
        val made = tableaus ?: BookTableaus(
            Tableau(conditions, prohibitionUse = ProhibitionUse.ALL, provenBounds = assumed),
            Tableau(conditions, prohibitionUse = ProhibitionUse.BETWEEN_COMMITS, provenBounds = assumed),
        ).also { tableaus = it }
        return if (books) made.settledBooks else made.betweenCommits
    }

    // ── The search ──────────────────────────────────────────────────────────

    fun prove(): ProvenBounds {
        val blocked = writes.unresolved.firstOrNull { " deletes " !in it }
        val candidates = candidates()
        val proven = mutableListOf<ProvenBound>()
        val reasons = linkedMapOf<Bound, String>()
        var pending = candidates
        var pass = 0
        while (pending.isNotEmpty()) {
            pass++
            val before = proven.size
            val rest = mutableListOf<Candidate>()
            for (candidate in pending) {
                if (blocked != null) { reasons[candidate.bound] = "$blocked, so a write might change any field"; continue }
                try {
                    proven += prove(candidate.bound, pass)
                    reasons.remove(candidate.bound)
                } catch (stop: Stop) {
                    reasons[candidate.bound] = stop.message ?: "the proof stopped"
                    rest += candidate
                } catch (exception: RuntimeException) {
                    reasons[candidate.bound] = "the tableau stopped with an error: ${exception.message}"
                    rest += candidate
                }
            }
            if (blocked != null || proven.size == before) break
            // The bounds of this pass become facts only now, so a bound with a later pass number really needed a bound of an earlier pass.
            assumed = proven.toList()
            tableaus = null
            pending = rest
        }
        val kept = proven.filter { provenBound ->
            proven.none { other -> other !== provenBound && implies(other.bound, provenBound.bound) && !implies(provenBound.bound, other.bound) }
        }
        val fromStart = candidates.filter { it.fromStartingValue }.map { it.bound }.toSet()
        val unproven = reasons.map { (bound, why) -> UnprovenBound(bound, why, bound in fromStart) }
            .filter { unprovenBound -> kept.none { implies(it.bound, unprovenBound.bound) } }
        return ProvenBounds(kept, unproven)
    }

    /** Whether every value that meets [strong] also meets [weak]. */
    private fun implies(strong: Bound, weak: Bound): Boolean {
        if (strong.shape != weak.shape || strong.field != weak.field || strong.side.fromBelow != weak.side.fromBelow) return false
        val constantOrder = number(strong.constant).compareTo(number(weak.constant))
        // For a lower bound, "> a" needs a >= b to give "> b" or ">= b", and ">= a" needs a > b to give "> b" (a >= b gives ">= b").
        // An upper bound is the same with the order reversed.
        val order = if (strong.side.fromBelow) constantOrder else -constantOrder
        return when {
            order > 0 -> true
            order < 0 -> false
            else -> !weak.side.strict || strong.side.strict
        }
    }

    private fun number(literal: Literal): BigDecimal = BigDecimal(literal.text)

    // ── The candidates ──────────────────────────────────────────────────────

    private class Candidate(val bound: Bound, val fromStartingValue: Boolean)

    private fun numeric(type: VType) = type is VType.Num || (type is VType.Ext && type.qualifiedName.substringAfterLast('.') == "Money")

    private fun storedField(shape: String, name: String): StoredProp? =
        model.shapes[shape]?.takeIf { it.name !in model.sharedShapes && it.name !in model.transients }
            ?.members?.filterIsInstance<StoredProp>()?.firstOrNull { it.name == name }

    private fun fieldType(shape: String, name: String): VType? =
        model.membersOf(shape)[name]?.takeIf { it.stored && it.derived == null && !it.timestamp }?.type?.takeIf { numeric(it) }

    private fun candidates(): List<Candidate> {
        val found = linkedMapOf<Triple<String, String, Pair<BoundSide, BigDecimal>>, Candidate>()
        fun add(shape: String, field: String, constant: Literal, start: Boolean) {
            if (constant.kind != "integer" && constant.kind != "decimal") return
            val type = fieldType(shape, field) ?: return
            if (storedField(shape, field) == null) return
            // A bound at the starting value of a field is tried on the non-strict sides only: a strict bound at the constant cannot be proven from the start of the field.
            for (side in BoundSide.entries) {
                if (start && side.strict) continue
                val key = Triple(shape, field, side to number(constant).stripTrailingZeros())
                val old = found[key]
                if (old == null || (start && !old.fromStartingValue)) found[key] = Candidate(Bound(shape, field, side, constant, type), start || old?.fromStartingValue == true)
            }
        }
        for ((shape, decl) in model.shapes) for (member in decl.members.filterIsInstance<StoredProp>()) {
            val start = member.initially ?: continue
            val value = try { conditions.writtenValue(start, shape) } catch (exception: RuntimeException) { continue }
            if (value is Literal) add(shape, member.name, value, true)
        }
        val reader = object : Rewriter() {
            override fun condition(condition: Condition): Condition {
                if (condition is Compare) {
                    val (left, right) = condition.left to condition.right
                    if (left is Field && !left.derived && right is Literal) add(left.owner, left.name, right, false)
                    if (right is Field && !right.derived && left is Literal) add(right.owner, right.name, left, false)
                }
                return super.condition(condition)
            }
        }
        for (condition in conditions.all) reader.condition(conditions.expanded(condition))

        // The refusals of an act are facts about every act record that a rule reads. A rule that triggers on the act copies a field of the act into a stored field,
        // and the constants in the refusals of the act are the bounds that the stored field may keep. Constants that appear nowhere else would be missed otherwise.
        for (rule in conditions.rules) {
            val act = rule.bases.singleOrNull()?.takeIf { it in model.transients } ?: continue
            val constants = actConstants(act)
            if (constants.isEmpty()) continue
            val ruleView = view(rule.name)
            val targets = mutableListOf<Pair<String, String>>()
            for (creation in ruleView.creations) {
                if (!creation.inLoop && creation.item.forExpr == null) creation.item.fields.forEach { targets += creation.item.shape to it.name }
            }
            for (assignment in ruleView.assignments) if (!assignment.inLoop) {
                val target = try { ruleView.value(assignment.item.target) } catch (exception: RuntimeException) { null }
                if (target is Field && !target.derived) targets += target.owner to target.name
            }
            for ((shape, field) in targets) for (constant in constants) add(shape, field, constant, false)
        }
        return found.values.toList()
    }

    /** The numbers that the prohibitions about the act [act] compare with a field, which are the constants that the door refusals of the act state. */
    private fun actConstants(act: String): List<Literal> {
        val found = mutableListOf<Literal>()
        val reader = object : Rewriter() {
            override fun condition(condition: Condition): Condition {
                if (condition is Compare) {
                    if (condition.left is Field && condition.right is Literal) found += condition.right as Literal
                    if (condition.right is Field && condition.left is Literal) found += condition.left as Literal
                }
                return super.condition(condition)
            }
        }
        for (prohibition in conditions.prohibitions) {
            if (prohibition.bases.singleOrNull() == act) reader.condition(conditions.expanded(prohibition.condition))
        }
        return found
    }

    // ── One proof ───────────────────────────────────────────────────────────

    private fun violated(value: Value, bound: Bound): Condition = maxMin.condition(normalize(Not(Compare(bound.side.op, value, bound.constant))))
    private fun kept(value: Value, bound: Bound): Condition = maxMin.condition(normalize(Compare(bound.side.op, value, bound.constant)))

    private fun prove(bound: Bound, pass: Int): ProvenBound {
        val creators = mutableListOf<String>()
        val writers = mutableListOf<String>()
        val shape = bound.shape
        if (shape in model.transients) throw Stop("${shape} is a transient act, whose records are never kept")
        val here = Field(RecordValue(Subject(shape)), shape, bound.field, bound.type, false)

        // The records that come from outside the rules: the arrival of an act or of a part, and a shape that nothing creates.
        val arrivals = model.exposed + model.exposed.flatMap { model.closureShapes(it) }
        val made = conditions.rules.flatMap { resolvedRule -> view(resolvedRule.name).creations.filter { it.item.shape == shape }.map { resolvedRule.name to it } }
        val outside = shape in arrivals || made.isEmpty()
        if (outside) {
            val who = if (shape in model.exposed) "the act $shape" else if (shape in arrivals) "the part $shape of an act" else "records of $shape, which no act and no rule creates and so come from outside Velle"
            when (tableauFor(true).canAllHold(shape, listOf(violated(here, bound)))) {
                is Verdict.Contradictory -> creators += "$who: the prohibitions about $shape give ${bound.field} ${bound.side.symbol} ${bound.constant.text}"
                else -> throw Stop("$who can carry any value that the prohibitions about $shape allow, and no prohibition states ${bound.text}")
            }
        }

        // The records that a rule creates.
        for ((rule, statement) in made) {
            val ruleView = view(rule)
            val creation = statement.item
            if (statement.inLoop) throw Stop("the rule $rule creates $shape inside a for each block")
            if (creation.forExpr != null) throw Stop("the rule $rule creates $shape in the compact form with for")
            val subject = ruleView.subject ?: throw Stop("the rule $rule has no single base shape")
            val given = creation.fields.firstOrNull { it.name == bound.field }
            val (value, said) = if (given != null) ruleView.value(given.value) to "${bound.field} = ${Printer.expr(given.value)}" else {
                val start = storedField(shape, bound.field)?.initially ?: throw Stop("the rule $rule creates $shape and leaves ${bound.field} without a value")
                val starting = conditions.writtenValue(start, shape)
                if (starting.unresolvedReasons().isNotEmpty() || readsRecords(starting)) throw Stop("the starting value of ${bound.field} reads another record, so the proof cannot tell what the rule creates")
                starting to "the starting value ${Printer.expr(start)}"
            }
            val verdict = tableauFor(ruleView.booksRead).canAllHold(subject, ruleView.triggerParts + violated(value, bound))
            when (verdict) {
                is Verdict.Contradictory -> creators += "rule $rule creates $shape with $said, which never breaks the bound${named(verdict)}"
                else -> throw Stop("the rule $rule creates $shape with $said, which can break the bound")
            }
        }

        // The writes to the field.
        for (rule in conditions.rules) {
            val matched = writes.assigns.filter { it.rule == rule.name && it.field == bound.field && shape in it.shapes }.map { it.written }.toSet()
            if (matched.isEmpty()) continue
            val ruleView = view(rule.name)
            val subject = ruleView.subject ?: throw Stop("the rule ${rule.name} has no single base shape")
            for (statement in ruleView.assignments.filter { Printer.expr(it.item.target) in matched }) {
                val assignment = statement.item
                if (statement.inLoop) throw Stop("the rule ${rule.name} assigns ${Printer.expr(assignment.target)} inside a for each block")
                if (assignment.filter != null) throw Stop("the rule ${rule.name} assigns ${Printer.expr(assignment.target)} to many records through a filter")
                val old = ruleView.value(assignment.target)
                if (old !is Field) throw Stop("the target ${Printer.expr(assignment.target)} of the rule ${rule.name} is not a stored field of a record")
                val parts = ruleView.triggerParts + kept(old, bound) + violated(ruleView.value(assignment.value), bound)
                val verdict = tableauFor(ruleView.booksRead).canAllHold(subject, parts)
                when (verdict) {
                    is Verdict.Contradictory -> writers += "rule ${rule.name} assigns ${Printer.expr(assignment.target)} = ${Printer.expr(assignment.value)}, which keeps the bound when the old value meets the bound${named(verdict)}"
                    else -> throw Stop("the rule ${rule.name} assigns ${Printer.expr(assignment.target)} = ${Printer.expr(assignment.value)}, which can break the bound")
                }
            }
        }
        if (writers.isEmpty()) writers += "no rule writes ${shape}.${bound.field}"
        return ProvenBound(bound, pass, creators, writers)
    }

    /** The prohibitions that the clash of a proof names, such as the refusal of an act, as a phrase for a reason line. Empty when the clash names none. */
    private fun named(verdict: Verdict.Contradictory): String {
        val written = verdict.prohibitions.distinct().mapNotNull { prohibitionNumber ->
            conditions.prohibitions.getOrNull(prohibitionNumber - 1)?.let { "$prohibitionNumber: ${it.written}" }
        }
        return if (written.isEmpty()) "" else " (using the prohibition ${written.joinToString("; ")})"
    }

    /** Whether the value reads any record, which a starting value must not do when it is read from the state of another record. */
    private fun readsRecords(value: Value): Boolean {
        var found = false
        object : Rewriter() {
            override fun value(value: Value): Value {
                if (value is RecordValue) found = true
                return super.value(value)
            }
        }.value(value)
        return found
    }

    /** Writes `max(a, b)` and `min(a, b)` as conditional values, which the tableau splits into cases. */
    private class SplitMaxMin : Rewriter() {
        override fun value(value: Value): Value {
            val rebuilt = super.value(value)
            if (rebuilt !is Call || rebuilt.args.size < 2 || (rebuilt.name != "max" && rebuilt.name != "min")) return rebuilt
            val op = if (rebuilt.name == "max") CompareOp.GE else CompareOp.LE
            return rebuilt.args.reduce { accumulated, next -> Conditional(Compare(op, accumulated, next), accumulated, next) }
        }
    }
}
