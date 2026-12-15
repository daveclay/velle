package velle.conditionsolver.tableau

import velle.conditionsolver.conditions.Always
import velle.conditionsolver.conditions.And
import velle.conditionsolver.conditions.AtLeast
import velle.conditionsolver.conditions.Collection
import velle.conditionsolver.conditions.Compare
import velle.conditionsolver.conditions.CompareOp
import velle.conditionsolver.conditions.Condition
import velle.conditionsolver.conditions.Conditions
import velle.conditionsolver.conditions.AllOf
import velle.conditionsolver.conditions.Element
import velle.conditionsolver.conditions.Field
import velle.conditionsolver.conditions.InRefinement
import velle.conditionsolver.conditions.Not
import velle.conditionsolver.conditions.RecordValue
import velle.conditionsolver.conditions.Rewriter
import velle.conditionsolver.conditions.Subject
import velle.conditionsolver.conditions.Value
import velle.conditionsolver.conditions.and
import velle.conditionsolver.conditions.unresolvedReasons
import velle.RefName

/*
 * An advisory about what the prohibitions of a spec allow. The advisory looks at the prohibitions themselves, not at the rules, and it never changes the kind of any finding.
 *
 * For a shape or refinement S that a prohibition `never (S where C)` names, the tableau asks two questions in the state between transactions, with every prohibition of the spec
 * assumed (and no proven bound or fact, because an advisory never rests on a fact):
 * 1. Can any record of S exist? When the answer is no, the advisory says that the constraint forbids every S.
 * 2. Can two different records of S exist at the same time? When the answer is no, the advisory says that the constraint allows at most one S at a time.
 *
 * The advisory names the single prohibition that causes the answer, found by asking again with that prohibition alone. When no single prohibition causes the answer, the advisory names
 * the smallest combination of prohibitions that the search finds. The advisory stays quiet when the cause says the limit in plain words: a prohibition that counts or asks for
 * records of the shape and reads no field of any record, such as `never (S where count(S) > 1)`, because then the spelling does not hide the limit.
 */

/** What a constraint allows, found by [ConstraintAllowances]. */
enum class AllowanceKind(val single: String, val together: String) {
    AT_MOST_ONE("allows at most one %s at a time", "allow at most one %s at a time"),
    FORBIDS_EVERY("forbids every %s", "forbid every %s"),
}

/**
 * An advisory: the prohibitions numbered [causes] (counting from 1, in the order of the spec) [kind] for the shape or refinement [shape]. [constraints] holds the labels of the causes,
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

    /** A prohibition that the tableau can read, with the shape or refinement S that the prohibition names. */
    private class Named(val number: Int, val label: String, val named: String, val base: String, val condition: Condition)

    private val subjects: List<Named> = conditions.prohibitions.mapIndexedNotNull { i, p ->
        val decl = p.decl
        if (model.isOverRequestsOnly(decl) || decl.fromActorClause || decl.keyDeclaration != null) return@mapIndexedNotNull null
        val named = (decl.target as? RefName)?.name ?: return@mapIndexedNotNull null
        val base = p.bases.singleOrNull() ?: return@mapIndexedNotNull null
        if (conditions.expanded(p.condition).unresolvedReasons().isNotEmpty()) return@mapIndexedNotNull null
        // A shape that records arrive in from outside, or a transient act, is not a record that rests in the books.
        val arrivals = model.exposed + model.exposed.flatMap { model.closureShapes(it) }
        if (base in model.exposed || base in model.transients || base in arrivals) return@mapIndexedNotNull null
        Named(i + 1, "${i + 1}: ${p.written}", named, base, p.condition)
    }

    private val everyNumber = subjects.map { it.number }

    private fun tableau(only: Set<Int>?): Tableau =
        Tableau(conditions, prohibitionUse = ProhibitionUse.ALL, excludedProhibitions = if (only == null) emptySet() else (1..conditions.prohibitions.size).filter { it !in only }.toSet())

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

    private fun contradictory(t: Tableau, base: String, condition: Condition): Boolean =
        try { t.canHold(base, condition) is Verdict.Contradictory } catch (e: RuntimeException) { false }

    /** Whether the prohibitions numbered [only] (all of them when null) answer the question as "no record can meet the condition". */
    private fun answers(only: Set<Int>?, base: String, question: Condition): Boolean = contradictory(tableau(only), base, question)

    /**
     * The prohibitions that cause the answer: one prohibition when that prohibition alone gives the answer, otherwise the smallest combination that the search finds by
     * dropping every prohibition that the answer does not need. Null when the answer needs a fact that no prohibition states.
     */
    private fun causesOf(base: String, question: Condition, preferred: Named): List<Int>? {
        val alone = (listOf(preferred) + subjects.filter { it !== preferred }).firstOrNull { answers(setOf(it.number), base, question) }
        if (alone != null) return listOf(alone.number)
        var kept = everyNumber.toSet()
        for (n in everyNumber) if (answers(kept - n, base, question)) kept -= n
        return if (answers(kept, base, question)) kept.sorted() else null
    }

    /** Whether the prohibition states its limit in plain words: it counts or asks for records of a shape, and reads no field of any record. */
    private fun statesLimitLiterally(number: Int): Boolean {
        val condition = conditions.prohibitions[number - 1].condition
        var reads = false
        var counts = false
        object : Rewriter() {
            override fun value(v: Value): Value {
                if (v is Field) reads = true
                if (v is velle.conditionsolver.conditions.Count) counts = true
                return super.value(v)
            }
            override fun condition(c: Condition): Condition {
                if (c is AtLeast || c is velle.conditionsolver.conditions.AtMost) counts = true
                return super.condition(c)
            }
        }.condition(condition)
        return counts && !reads
    }

    fun find(): List<ConstraintAllowance> {
        val tableau = tableau(null)
        val out = LinkedHashMap<Pair<String, AllowanceKind>, ConstraintAllowance>()
        for (s in subjects.distinctBy { it.named }) {
            val here = inside(s.named, s.base)
            val kind = when {
                contradictory(tableau, s.base, here) -> AllowanceKind.FORBIDS_EVERY
                contradictory(tableau, s.base, twoRecords(s.named, s.base)) -> AllowanceKind.AT_MOST_ONE
                else -> continue
            }
            val question = if (kind == AllowanceKind.FORBIDS_EVERY) here else twoRecords(s.named, s.base)
            val causes = causesOf(s.base, question, subjects.filter { it.named == s.named }.first()) ?: continue
            if (causes.size == 1 && statesLimitLiterally(causes.single())) continue
            // `never S` says in plain words that no record of S may exist.
            if (kind == AllowanceKind.FORBIDS_EVERY && causes.size == 1 && (conditions.prohibitions[causes.single() - 1].decl.target as? RefName)?.let { it.name == s.named && it.where == null } == true) continue
            out.putIfAbsent(s.named to kind, ConstraintAllowance(s.named, kind, causes, causes.map { n -> subjects.first { it.number == n }.label }))
        }
        // An answer that every spelling gives equally is reported once: a prohibition that forbids every record also leaves room for at most one, so only the first kind counts.
        return out.values.filter { a -> a.kind == AllowanceKind.FORBIDS_EVERY || out[a.shape to AllowanceKind.FORBIDS_EVERY] == null }
    }
}
