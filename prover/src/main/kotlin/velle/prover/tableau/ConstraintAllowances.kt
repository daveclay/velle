package velle.prover.tableau

import velle.prover.conditions.Always
import velle.prover.conditions.And
import velle.prover.conditions.AtLeast
import velle.prover.conditions.Collection
import velle.prover.conditions.Compare
import velle.prover.conditions.CompareOp
import velle.prover.conditions.Condition
import velle.prover.conditions.Conditions
import velle.prover.conditions.AllOf
import velle.prover.conditions.Element
import velle.prover.conditions.Field
import velle.prover.conditions.InRefinement
import velle.prover.conditions.Not
import velle.prover.conditions.RecordValue
import velle.prover.conditions.Rewriter
import velle.prover.conditions.Subject
import velle.prover.conditions.Value
import velle.prover.conditions.and
import velle.prover.conditions.unresolvedReasons
import velle.RefName

/*
 * An advisory about what the constraints of a spec allow. The advisory looks at the constraints themselves, not at the rules, and it never changes the kind of any finding.
 *
 * For a shape or refinement S that a constraint `never (S where C)` names, the tableau asks two questions in the state between transactions, with every constraint of the spec
 * assumed (and no proven bound or fact, because an advisory never rests on a fact):
 * 1. Can any record of S exist? When the answer is no, the advisory says that the constraint forbids every S.
 * 2. Can two different records of S exist at the same time? When the answer is no, the advisory says that the constraint allows at most one S at a time.
 *
 * The advisory names the single constraint that causes the answer, found by asking again with that constraint alone. When no single constraint causes the answer, the advisory names
 * the smallest combination of constraints that the search finds. The advisory stays quiet when the cause says the limit in plain words: a constraint that counts or asks for
 * records of the shape and reads no field of any record, such as `never (S where count(S) > 1)`, because then the spelling does not hide the limit.
 */

/** What a constraint allows, found by [ConstraintAllowances]. */
enum class AllowanceKind(val single: String, val together: String) {
    AT_MOST_ONE("allows at most one %s at a time", "allow at most one %s at a time"),
    FORBIDS_EVERY("forbids every %s", "forbid every %s"),
}

/**
 * An advisory: the constraints numbered [causes] (counting from 1, in the order of the spec) [kind] for the shape or refinement [shape]. [constraints] holds the labels of the causes,
 * as the report prints them elsewhere.
 */
data class ConstraintAllowance(val shape: String, val kind: AllowanceKind, val causes: List<Int>, val constraints: List<String>) {
    val sentence: String
        get() {
            return if (causes.size == 1) "Constraint ${causes.single()} ${kind.single.format(shape)}." else "Constraints ${causes.joinToString(", ")} together ${kind.together.format(shape)}."
        }
}

internal class ConstraintAllowances(private val conditions: Conditions) {
    private val model = conditions.model

    /** A constraint that the tableau can read, with the shape or refinement S that the constraint names. */
    private class Named(val number: Int, val label: String, val named: String, val base: String, val condition: Condition)

    private val subjects: List<Named> = conditions.constraints.mapIndexedNotNull { index, constraint ->
        val decl = constraint.decl
        if (model.isOverRequestsOnly(decl) || decl.fromActorClause || decl.keyDeclaration != null) return@mapIndexedNotNull null
        val named = (decl.target as? RefName)?.name ?: return@mapIndexedNotNull null
        val base = constraint.bases.singleOrNull() ?: return@mapIndexedNotNull null
        if (conditions.expanded(constraint.condition).unresolvedReasons().isNotEmpty()) return@mapIndexedNotNull null
        // A shape that records arrive in from outside, or an unstored act, is not a record that rests in the books.
        val arrivals = model.exposed + model.exposed.flatMap { model.closureShapes(it) }
        if (base in model.exposed || base in model.transients || base in arrivals) return@mapIndexedNotNull null
        Named(index + 1, "${index + 1}: ${constraint.written}", named, base, constraint.condition)
    }

    private val everyNumber = subjects.map { it.number }

    private fun tableau(only: Set<Int>?): Tableau =
        Tableau(conditions, moment = Moment.AtRest, excludedConstraints = if (only == null) emptySet() else (1..conditions.constraints.size).filter { it !in only }.toSet())

    /** The condition that says "this record is a record of [named]". */
    private fun inside(named: String, base: String): Condition =
        if (named == base) Always else conditions.expanded(InRefinement(RecordValue(Subject(base)), named))

    /** "This record is a record of [named], and another, different record of [named] exists." */
    private fun twoRecords(named: String, base: String): Condition {
        val subject = RecordValue(Subject(base))
        val other = RecordValue(Element(0, base))
        val differs = Not(Compare(CompareOp.EQ, other, subject))
        val otherIn = if (named == base) differs else and(listOf(InRefinement(other, named), differs))
        val exists = AtLeast(1, Collection(AllOf(base), base, otherIn))
        return conditions.expanded(and(listOf(InRefinement(subject, named).takeIf { named != base } ?: Always, exists)))
    }

    private fun contradictory(tableau: Tableau, base: String, condition: Condition): Boolean =
        try { tableau.canHold(base, condition) is Verdict.Contradictory } catch (error: RuntimeException) { false }

    /** Whether the constraints numbered [only] (all of them when null) answer the question as "no record can meet the condition". */
    private fun answers(only: Set<Int>?, base: String, question: Condition): Boolean = contradictory(tableau(only), base, question)

    /**
     * The constraints that cause the answer: one constraint when that constraint alone gives the answer, otherwise the smallest combination that the search finds by
     * dropping every constraint that the answer does not need. Null when the answer needs a fact that no constraint states.
     */
    private fun causesOf(base: String, question: Condition, preferred: Named): List<Int>? {
        val alone = (listOf(preferred) + subjects.filter { it !== preferred }).firstOrNull { answers(setOf(it.number), base, question) }
        if (alone != null) return listOf(alone.number)
        var kept = everyNumber.toSet()
        for (number in everyNumber) if (answers(kept - number, base, question)) kept -= number
        return if (answers(kept, base, question)) kept.sorted() else null
    }

    /** Whether the constraint states its limit in plain words: it counts or asks for records of a shape, and reads no field of any record. */
    private fun statesLimitLiterally(number: Int): Boolean {
        val condition = conditions.constraints[number - 1].condition
        var reads = false
        var counts = false
        object : Rewriter() {
            override fun value(value: Value): Value {
                if (value is Field) reads = true
                if (value is velle.prover.conditions.Count) counts = true
                return super.value(value)
            }
            override fun condition(condition: Condition): Condition {
                if (condition is AtLeast || condition is velle.prover.conditions.AtMost) counts = true
                return super.condition(condition)
            }
        }.condition(condition)
        return counts && !reads
    }

    /** One allowance asked about: the [shape] named and the [kind] of allowance. */
    private data class AllowanceQuestion(val shape: String, val kind: AllowanceKind)

    fun find(): List<ConstraintAllowance> {
        val tableau = tableau(null)
        val out = LinkedHashMap<AllowanceQuestion, ConstraintAllowance>()
        for (subject in subjects.distinctBy { it.named }) {
            val here = inside(subject.named, subject.base)
            val kind = when {
                contradictory(tableau, subject.base, here) -> AllowanceKind.FORBIDS_EVERY
                contradictory(tableau, subject.base, twoRecords(subject.named, subject.base)) -> AllowanceKind.AT_MOST_ONE
                else -> continue
            }
            val question = if (kind == AllowanceKind.FORBIDS_EVERY) here else twoRecords(subject.named, subject.base)
            val causes = causesOf(subject.base, question, subjects.filter { it.named == subject.named }.first()) ?: continue
            if (causes.size == 1 && statesLimitLiterally(causes.single())) continue
            // `never S` says in plain words that no record of S may exist.
            if (kind == AllowanceKind.FORBIDS_EVERY && causes.size == 1 && saysNeverInPlainWords(causes.single(), subject.named)) continue
            out.putIfAbsent(AllowanceQuestion(subject.named, kind), ConstraintAllowance(subject.named, kind, causes, causes.map { number -> subjects.first { it.number == number }.label }))
        }
        // An answer that every spelling gives equally is reported once: a constraint that forbids every record also leaves room for at most one, so only the first kind counts.
        return out.values.filter { allowance -> allowance.kind == AllowanceKind.FORBIDS_EVERY || out[AllowanceQuestion(allowance.shape, AllowanceKind.FORBIDS_EVERY)] == null }
    }

    /** Whether the constraint numbered [number] is `never S` for [named], with no `where`. */
    private fun saysNeverInPlainWords(number: Int, named: String): Boolean =
        (conditions.constraints[number - 1].decl.target as? RefName)?.let { it.name == named && it.where == null } == true
}
