package velle.prover.tableau

import velle.prover.conditions.Compare
import velle.prover.conditions.CompareOp
import velle.prover.conditions.Condition
import velle.prover.conditions.Conditions
import velle.prover.conditions.Field
import velle.prover.conditions.Literal
import velle.prover.conditions.Not
import velle.prover.conditions.RecordValue
import velle.prover.conditions.Rewriter
import velle.prover.conditions.Subject
import velle.prover.conditions.Value
import velle.prover.conditions.normalize
import velle.prover.conditions.unresolvedReasons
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
 *   has any value of `f` that the constraints about S allow, because the act's refusals are checked at the door. A record of a shape that no act and no rule
 *   creates comes from outside Velle, and meets the constraints and nothing else. In both cases the constraints about S must state the bound. A rule that creates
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
 * A proven bound holds in every state that the acts and the rules can produce, between commits too, because every write keeps the bound. A constraint on stored records
 * holds only at the end of a transaction, so the proof never uses a constraint about S as a fact about a record that a rule creates, and a rule that reads a state between commits
 * is asked with the constraints that no rule moves.
 *
 * [readsSettledBooks] says, for a rule, whether the rule reads the settled books (every constraint holds) instead of a state between commits. The default says that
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

    /** A statement of a rule body, with whether the statement sits inside a `for each` block. */
    private class Statement<T>(val item: T, val inLoop: Boolean)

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
            walk(decl.body, false)
        }

        private fun walk(items: List<BodyItem>, inLoop: Boolean) {
            for (item in items) when (item) {
                is Creation -> creations += Statement(item, inLoop)
                is Assignment -> assignments += Statement(item, inLoop)
                is ForEach -> walk(item.body, true)
                else -> {}
            }
        }

        /** The value of [expr] in the state that the rule reads, or a refusal to read it. */
        fun value(expr: velle.Expr): Value {
            val written = conditions.writtenValue(expr, subject!!, refinedAs)
            written.unresolvedReasons().firstOrNull()?.let { throw Stop("the expression ${Printer.expr(expr)} is not resolved: $it") }
            return written
        }
    }

    /** The proof of a candidate stopped for a reason, which becomes the reason in [UnprovenBound]. */
    private class Stop(why: String) : RuntimeException(why, null, false, false)

    /** The answers to the questions of one kind asked so far, each kept under its question. A question asked twice is answered once. */
    private class KeptAnswers<Question, Answer> {
        private val answerByQuestion = HashMap<Question, Answer>()

        /** The answer kept for [question], or the one [asking] gives, which is then kept. */
        fun answerTo(question: Question, asking: () -> Answer): Answer = answerByQuestion.getOrPut(question, asking)
    }

    /** One question about the body of the rule named [rule]. */
    private data class RuleQuestion(val rule: String)

    /** For each rule, the view of the rule's body, made the first time the rule is asked about. */
    private val views = KeptAnswers<RuleQuestion, RuleView>()
    private fun view(rule: String) = views.answerTo(RuleQuestion(rule)) { RuleView(rule) }

    /** The two tableaus that assume the bounds proven so far: one that reads settled books, and one that reads a state between commits. */
    private class AssumingTableaus(val atRest: Tableau, val duringTransaction: Tableau)

    /** The facts that the proofs may use: the bounds proven so far. The tableaus are built again whenever the list grows. */
    private var assumed: List<ProvenBound> = emptyList()
    private var tableaus: AssumingTableaus? = null

    private fun tableauFor(books: Boolean): Tableau {
        val made = tableaus ?: AssumingTableaus(
            Tableau(conditions, moment = Moment.AtRest, provenBounds = assumed),
            Tableau(conditions, moment = Moment.DuringTransaction, provenBounds = assumed),
        ).also { tableaus = it }
        return if (books) made.atRest else made.duringTransaction
    }

    // ── The search ──────────────────────────────────────────────────────────

    fun prove(): ProvenBounds {
        val blocked = writes.unresolved.firstOrNull { write -> write !is UnresolvedWrite.Deletion }?.sentence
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
                val provenBound = attempt(candidate, pass, reasons)
                if (provenBound != null) proven += provenBound else rest += candidate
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

    /** The proof of one candidate in the pass, or null when the proof stopped, in which case [reasons] holds why. */
    private fun attempt(candidate: Candidate, pass: Int, reasons: MutableMap<Bound, String>): ProvenBound? =
        try {
            prove(candidate.bound, pass).also { reasons.remove(candidate.bound) }
        } catch (stop: Stop) {
            reasons[candidate.bound] = stop.message ?: "the proof stopped"
            null
        } catch (error: RuntimeException) {
            reasons[candidate.bound] = "the tableau stopped with an error: ${error.message}"
            null
        }

    /** Whether every value that meets [strong] also meets [weak]. */
    private fun implies(strong: Bound, weak: Bound): Boolean {
        if (strong.shape != weak.shape || strong.field != weak.field || strong.side.fromBelow != weak.side.fromBelow) return false
        val comparison = number(strong.constant).compareTo(number(weak.constant))
        // For a lower bound, "> a" needs a >= b to give "> b" or ">= b", and ">= a" needs a > b to give "> b" (a >= b gives ">= b").
        // An upper bound is the same with the order reversed.
        val order = if (strong.side.fromBelow) comparison else -comparison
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

    /** What a candidate bound is about: the shape, the field, the side, and the constant with no trailing zeros. */
    private data class CandidateKey(val shape: String, val field: String, val side: BoundSide, val constant: BigDecimal)

    /** The candidates found so far, at most one for each [CandidateKey], in the order first found. */
    private class FoundCandidates {
        private val candidateByKey = linkedMapOf<CandidateKey, Candidate>()

        /** Every candidate found so far, in the order first found. */
        val candidates: List<Candidate> get() = candidateByKey.values.toList()

        /** The candidate found for [key], or null when none is found yet. */
        fun candidateAt(key: CandidateKey): Candidate? = candidateByKey[key]

        /** Keeps [candidate] for [key], in place of any candidate found for [key] before. */
        fun keep(key: CandidateKey, candidate: Candidate) {
            candidateByKey[key] = candidate
        }
    }

    private fun candidates(): List<Candidate> {
        val found = FoundCandidates()
        for ((shape, decl) in model.shapes) for (member in decl.members.filterIsInstance<StoredProp>()) {
            val start = member.initially ?: continue
            val value = try { conditions.writtenValue(start, shape) } catch (error: RuntimeException) { continue }
            if (value is Literal) addCandidate(found, shape, member.name, value, true)
        }
        val reader = object : Rewriter() {
            override fun condition(condition: Condition): Condition {
                if (condition is Compare) addComparedConstant(found, condition.left, condition.right)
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
            for ((shape, field) in ruleTargets(view(rule.name))) for (constant in constants) addCandidate(found, shape, field, constant, false)
        }
        return found.candidates
    }

    /** Adds a candidate for a stored field that a comparison compares with a constant, on either side of the comparison. */
    private fun addComparedConstant(found: FoundCandidates, left: Value, right: Value) {
        if (left is Field && !left.derived && right is Literal) addCandidate(found, left.owner, left.name, right, false)
        if (right is Field && !right.derived && left is Literal) addCandidate(found, right.owner, right.name, left, false)
    }

    /** A stored field: the name of the shape, and the name of the field. */
    private data class ShapeField(val shape: String, val field: String)

    /** The shape and field of every stored field that the rule creates or assigns outside a `for each` block. */
    private fun ruleTargets(ruleView: RuleView): List<ShapeField> {
        val targets = mutableListOf<ShapeField>()
        for (creation in ruleView.creations) {
            if (!creation.inLoop && creation.item.forExpr == null) creation.item.fields.forEach { field -> targets += ShapeField(creation.item.shape, field.name) }
        }
        for (assignment in ruleView.assignments) {
            if (assignment.inLoop) continue
            val target = try { ruleView.value(assignment.item.target) } catch (error: RuntimeException) { null }
            if (target is Field && !target.derived) targets += ShapeField(target.owner, target.name)
        }
        return targets
    }

    private fun addCandidate(found: FoundCandidates, shape: String, field: String, constant: Literal, start: Boolean) {
        if (constant.kind != "integer" && constant.kind != "decimal") return
        val type = fieldType(shape, field) ?: return
        if (storedField(shape, field) == null) return
        // A bound at the starting value of a field is tried on the non-strict sides only: a strict bound at the constant cannot be proven from the start of the field.
        for (side in BoundSide.entries) {
            if (start && side.strict) continue
            val key = CandidateKey(shape, field, side, number(constant).stripTrailingZeros())
            val old = found.candidateAt(key)
            if (old == null || (start && !old.fromStartingValue)) found.keep(key, Candidate(Bound(shape, field, side, constant, type), start || old?.fromStartingValue == true))
        }
    }

    /** The numbers that the constraints about the act [act] compare with a field, which are the constants that the door refusals of the act state. */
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
        for (constraint in conditions.constraints) if (constraint.bases.singleOrNull() == act) reader.condition(conditions.expanded(constraint.condition))
        return found
    }

    // ── One proof ───────────────────────────────────────────────────────────

    private fun violated(value: Value, bound: Bound): Condition = normalize(Not(Compare(bound.side.op, value, bound.constant)))
    private fun kept(value: Value, bound: Bound): Condition = normalize(Compare(bound.side.op, value, bound.constant))

    private fun prove(bound: Bound, pass: Int): ProvenBound {
        val creators = mutableListOf<String>()
        val writers = mutableListOf<String>()
        val shape = bound.shape
        if (shape in model.transients) throw Stop("${shape} is a transient act, whose records are never kept")
        val here = Field(RecordValue(Subject(shape)), shape, bound.field, bound.type, false)

        // The records that come from outside the rules: the arrival of an act or of a part, and a shape that nothing creates.
        val arrivals = model.exposed + model.exposed.flatMap { model.closureShapes(it) }
        val made = conditions.rules.flatMap { rule -> view(rule.name).creations.filter { it.item.shape == shape }.map { statement -> RuleCreation(rule.name, statement) } }
        val outside = shape in arrivals || made.isEmpty()
        if (outside) creators += outsideReason(bound, here, arrivals)

        // The records that a rule creates.
        for ((rule, statement) in made) creators += creationReason(bound, rule, statement)

        // The writes to the field.
        for (rule in conditions.rules) writers += writeReasons(bound, rule.name)
        if (writers.isEmpty()) writers += "no rule writes ${shape}.${bound.field}"
        return ProvenBound(bound, pass, creators, writers)
    }

    /** The reason that the records which come from outside the rules meet the bound, or a stop when the constraints do not state the bound. */
    private fun outsideReason(bound: Bound, here: Field, arrivals: Set<String>): String {
        val shape = bound.shape
        val who = if (shape in model.exposed) "the act $shape" else if (shape in arrivals) "the part $shape of an act" else "records of $shape, which no act and no rule creates and so come from outside Velle"
        return when (tableauFor(true).canAllHold(shape, listOf(violated(here, bound)))) {
            is Verdict.Contradictory -> "$who: the constraints about $shape give ${bound.field} ${bound.side.symbol} ${bound.constant.text}"
            else -> throw Stop("$who can carry any value that the constraints about $shape allow, and no constraint states ${bound.text}")
        }
    }

    /** The reason that the record which the rule creates meets the bound, or a stop when the creation can break the bound. */
    private fun creationReason(bound: Bound, rule: String, statement: Statement<Creation>): String {
        val shape = bound.shape
        val ruleView = view(rule)
        val creation = statement.item
        if (statement.inLoop) throw Stop("the rule $rule creates $shape inside a for each block")
        if (creation.forExpr != null) throw Stop("the rule $rule creates $shape in the compact form with for")
        val subject = ruleView.subject ?: throw Stop("the rule $rule has no single base shape")
        val given = creation.fields.firstOrNull { it.name == bound.field }
        val (value, said) = if (given != null) CreatedValue(ruleView.value(given.value), "${bound.field} = ${Printer.expr(given.value)}") else startingValue(bound, rule)
        val verdict = tableauFor(ruleView.booksRead).canAllHold(subject, ruleView.triggerParts + violated(value, bound))
        return when (verdict) {
            is Verdict.Contradictory -> "rule $rule creates $shape with $said, which never breaks the bound${named(verdict)}"
            else -> throw Stop("the rule $rule creates $shape with $said, which can break the bound")
        }
    }

    /** A creation statement of a rule: the name of the rule, and the statement. */
    private data class RuleCreation(val rule: String, val statement: Statement<Creation>)

    /** The value that a creation gives the bound's field, and the words that name the value. */
    private data class CreatedValue(val value: Value, val said: String)

    /** The starting value of the bound's field and the words that name the value, for a creation that leaves the field out. */
    private fun startingValue(bound: Bound, rule: String): CreatedValue {
        val shape = bound.shape
        val start = storedField(shape, bound.field)?.initially ?: throw Stop("the rule $rule creates $shape and leaves ${bound.field} without a value")
        val starting = conditions.writtenValue(start, shape)
        if (starting.unresolvedReasons().isNotEmpty() || readsRecords(starting)) throw Stop("the starting value of ${bound.field} reads another record, so the proof cannot tell what the rule creates")
        return CreatedValue(starting, "the starting value ${Printer.expr(start)}")
    }

    /** The reason that each write of the rule to the bound's field keeps the bound, or a stop when a write can break the bound. */
    private fun writeReasons(bound: Bound, rule: String): List<String> {
        val matched = writes.assigns.filter { it.rule == rule && it.field == bound.field && bound.shape in it.shapes }.map { it.written }.toSet()
        if (matched.isEmpty()) return emptyList()
        val ruleView = view(rule)
        val subject = ruleView.subject ?: throw Stop("the rule $rule has no single base shape")
        return ruleView.assignments.filter { Printer.expr(it.item.target) in matched }.map { statement -> writeReason(bound, rule, ruleView, subject, statement) }
    }

    private fun writeReason(bound: Bound, rule: String, ruleView: RuleView, subject: String, statement: Statement<Assignment>): String {
        val assignment = statement.item
        if (statement.inLoop) throw Stop("the rule $rule assigns ${Printer.expr(assignment.target)} inside a for each block")
        if (assignment.filter != null) throw Stop("the rule $rule assigns ${Printer.expr(assignment.target)} to many records through a filter")
        val old = ruleView.value(assignment.target)
        if (old !is Field) throw Stop("the target ${Printer.expr(assignment.target)} of the rule $rule is not a stored field of a record")
        val parts = ruleView.triggerParts + kept(old, bound) + violated(ruleView.value(assignment.value), bound)
        val verdict = tableauFor(ruleView.booksRead).canAllHold(subject, parts)
        return when (verdict) {
            is Verdict.Contradictory -> "rule $rule assigns ${Printer.expr(assignment.target)} = ${Printer.expr(assignment.value)}, which keeps the bound when the old value meets the bound${named(verdict)}"
            else -> throw Stop("the rule $rule assigns ${Printer.expr(assignment.target)} = ${Printer.expr(assignment.value)}, which can break the bound")
        }
    }

    /** The constraints that the clash of a proof names, such as the refusal of an act, as a phrase for a reason line. Empty when the clash names none. */
    private fun named(verdict: Verdict.Contradictory): String {
        val written = verdict.constraints.distinct().mapNotNull { constraintNumber -> conditions.constraints.getOrNull(constraintNumber - 1)?.let { "$constraintNumber: ${it.written}" } }
        return if (written.isEmpty()) "" else " (using the constraint ${written.joinToString("; ")})"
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
}
