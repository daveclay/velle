package velle.spec

import velle.Binary
import velle.CollectionExpr
import velle.Expr
import velle.IsExpr
import velle.Model
import velle.NotExpr
import velle.PathExpr
import velle.RefAnd
import velle.RefExpr
import velle.RefName
import velle.RefNot
import velle.RefOr

// ── What an `is` test shows about a record's shape (Reference §10) ────────────
//
// `target is Post` governing a branch means `target` holds a Post there, so a name only Post
// declares can be read on it: on the right of an `and`, in the `then` of an `if`. Over a static
// union the test failing shows the rest of the union: in `Content = Post or Photo`, `target is
// not Post` holding shows a Photo.

/** A path, named as [TestedPaths] names it, and the shape a test shows its record to be. */
typealias Narrowings = Map<List<String>, String>

/**
 * The names a fact about a path is kept under: the path as it is spelled from the point the fact is
 * read at. At the top of a condition `this.target` and `target` are one field of one record, and both
 * are kept as `target`. Inside a filter's `where` a bare `target` is the filter's record's and
 * `this.target` is the subject's, so the subject's keeps its `this`. A name bound to a record,
 * `comment` in `(comments as comment where ...)`, is the first name of its paths everywhere.
 */
/** The names in scope where a filter is entered: those [boundAround] it, and those it binds itself with `as`. */
class NamesAtFilter(val boundAround: Set<String>, val boundByFilter: Set<String>) {
    companion object {
        /** No name bound: where the subject's own condition is read. */
        val NONE = NamesAtFilter(emptySet(), emptySet())

        /** The names [collection] binds with `as`, entered where [boundAround] are bound. */
        fun of(collection: CollectionExpr, boundAround: Set<String>): NamesAtFilter =
            NamesAtFilter(boundAround, collection.bindings.mapNotNullTo(linkedSetOf()) { binding -> binding.alias })
    }
}

object TestedPaths {
    private const val SUBJECT = "this"

    /** The names a fact about the subject itself is kept under. */
    fun ofSubject(insideFilter: Boolean): List<String> = if (insideFilter) listOf(SUBJECT) else emptyList()

    /** The names a fact about [path] is kept under. */
    fun of(path: PathExpr, insideFilter: Boolean): List<String> =
        (if (path.root == SUBJECT) ofSubject(insideFilter) else listOf(path.root)) + path.segs.map { seg -> seg.name }

    /**
     * The names [path] is kept under inside the `where` of a filter entered from a point that is
     * itself [insideFilter] or not. [names] says which names are bound around the filter and which
     * the filter binds itself. A path from a name bound around the filter is kept, unless the filter
     * binds that name to its own record, when it is null. A path of the subject gains `this`. A path
     * of the record of a filter around this one can no longer be spelled without a name, and is null.
     */
    fun insideFilterEntered(path: List<String>, insideFilter: Boolean, names: NamesAtFilter): List<String>? = when {
        path.firstOrNull() in names.boundAround -> path.takeUnless { path.firstOrNull() in names.boundByFilter }
        !insideFilter -> listOf(SUBJECT) + path
        path.firstOrNull() == SUBJECT -> path
        else -> null
    }

    /** [facts] as they are kept inside the `where` of a filter: each path respelled by [insideFilterEntered], or dropped. */
    fun <Fact> insideFilterEntered(facts: Map<List<String>, Fact>, insideFilter: Boolean, names: NamesAtFilter): Map<List<String>, Fact> =
        facts.entries.mapNotNull { (path, fact) -> insideFilterEntered(path, insideFilter, names)?.let { respelled -> respelled to fact } }.toMap()

    /** Whether [path] starts at a name in [boundNames]: the facts that hold wherever the name is in scope. */
    fun startsAtBoundName(path: List<String>, boundNames: Set<String>): Boolean = path.firstOrNull() in boundNames
}

/** Works out what a condition shows about the shape of the records its paths reach. */
class ShapeNarrowing(private val model: Model, private val paths: PathResolver) {

    /** What [condition] shows where it [holds], or where it fails when [holds] is false, read at [scope]. */
    fun shownBy(condition: Expr, holds: Boolean, scope: Scope): Narrowings = when {
        // `x is not A` holding is `x is A` failing
        condition is NotExpr && condition.inner is IsExpr -> shownBy(condition.inner, !holds, scope)
        // a conjunction holding is both sides holding
        condition is Binary && condition.op == "and" && holds -> shownBy(condition.left, true, scope) + shownBy(condition.right, true, scope)
        // a disjunction failing is both sides failing
        condition is Binary && condition.op == "or" && !holds -> shownBy(condition.left, false, scope) + shownBy(condition.right, false, scope)
        condition is IsExpr && condition.kind == "refinement" -> shownByTest(condition, holds, scope)
        else -> emptyMap()
    }

    private val shownByConditionOfRefinement = mutableMapOf<String, Narrowings>()

    private val conditionsBeingRead = mutableSetOf<String>()

    /**
     * What the own condition of the refinement [name] shows of every record of it, so that everything
     * the condition governs reads it: `PostComment = Comment where target is Post` shows `target` a
     * `Post` to its properties and to each rule, refinement and `never` over it (Reference §10).
     * Nothing for a name that is no refinement.
     */
    fun shownByConditionOf(name: String): Narrowings {
        shownByConditionOfRefinement[name]?.let { shown -> return shown }
        val refinement = model.refinements[name] ?: return emptyMap()
        // an `is not` test in the condition resolves its path, which asks for this again: meanwhile nothing is shown
        if (!conditionsBeingRead.add(name)) return emptyMap()
        val shown = try { shownBy(refinement.expr, name) } finally { conditionsBeingRead.remove(name) }
        shownByConditionOfRefinement[name] = shown
        return shown
    }

    /** What [condition], a refinement's or a rule's, shows of each record of [subject] it holds for. */
    fun shownBy(condition: RefExpr, subject: String): Narrowings = when (condition) {
        is RefName -> shownByConditionOf(condition.name) + (condition.where?.let { where -> shownBy(where, holds = true, Scope(subject)) } ?: emptyMap())
        is RefAnd -> shownBy(condition.left, subject) + shownBy(condition.right, subject)
        // either side may be the one that holds, so only what both show is shown
        is RefOr -> shownBy(condition.left, subject).filter { (path, shape) -> shownBy(condition.right, subject)[path] == shape }
        is RefNot -> emptyMap()
    }

    private fun shownByTest(test: IsExpr, holds: Boolean, scope: Scope): Narrowings {
        val path = test.subject as? PathExpr ?: return emptyMap()
        val named = test.refinement ?: return emptyMap()
        // a name the spec does not declare is refused where it is written, and narrows nothing
        if (!model.namesShapeOrRefinement(named)) return emptyMap()
        if (holds) return mapOf(TestedPaths.of(path, scope.inFilter) to named)
        val declared = paths.resolve(path, scope).endShape ?: return emptyMap()
        val rest = model.residualOf(declared, named) ?: return emptyMap()
        return mapOf(TestedPaths.of(path, scope.inFilter) to rest)
    }
}
