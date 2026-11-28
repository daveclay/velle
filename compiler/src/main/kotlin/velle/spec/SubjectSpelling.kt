package velle.spec

import velle.Access
import velle.AggCall
import velle.Binary
import velle.CollectionExpr
import velle.ExistsExpr
import velle.Expr
import velle.FunCall
import velle.IfExpr
import velle.Interpolation
import velle.IsExpr
import velle.ListLit
import velle.NotExpr
import velle.PathExpr
import velle.SetExpr
import velle.ShapeForSource
import velle.SingularFor
import velle.TextPiece
import velle.UnaryMinus
import velle.WalkExpr

// ── An expression that reads the subject alone, in one spelling (Reference §10) ──
//
// At the top of a condition `first(comments by words)` and `first(this.comments by words)`
// are one selection from the subject. Inside a filter's `where` only the second is: a bare
// name there is a field of the filter's record. What a test shows of an expression is kept
// under the expression as written, so a test on the subject and a read of the subject meet
// only when both are spelled one way. [SubjectSpelling] gives that spelling, the one without
// `this`, or says the expression is not about the subject alone.

/**
 * Respells expressions read at a point that is [insideFilter] or not, where [boundNames] are bound
 * to records or values and [namesShape] says whether a name is a shape's or a refinement's.
 */
class SubjectSpelling(
    private val insideFilter: Boolean,
    private val boundNames: Set<String>,
    private val namesShape: (String) -> Boolean,
) {
    /**
     * [expression] with every path of the subject spelled without `this`. Null when the expression
     * reads another record as well: a bare name inside a filter, a walk inside a filter, or a bound
     * name, which a filter may bind again to its own record. The `where` of a collection inside
     * the expression is left as written, since `this` and a bare name mean there what they mean in
     * either spelling.
     */
    fun of(expression: Expr): Expr? = when (expression) {
        is PathExpr -> ofPath(expression)
        is WalkExpr -> expression.takeUnless { insideFilter }
        is Binary -> both(expression.left, expression.right) { left, right -> expression.copy(left = left, right = right) }
        is NotExpr -> of(expression.inner)?.let { inner -> expression.copy(inner = inner) }
        is UnaryMinus -> of(expression.inner)?.let { inner -> expression.copy(inner = inner) }
        is IsExpr -> of(expression.subject)?.let { subject -> expression.copy(subject = subject) }
        is Access -> of(expression.target)?.let { target -> expression.copy(target = target) }
        is IfExpr -> ofConditional(expression)
        is FunCall -> each(expression.args)?.let { arguments -> expression.copy(args = arguments) }
        is ListLit -> each(expression.items)?.let { items -> expression.copy(items = items) }
        is Interpolation -> ofInterpolation(expression)
        is SingularFor -> of(expression.forExpr)?.let { subject -> expression.copy(forExpr = subject) }
        is ShapeForSource -> of(expression.forExpr)?.let { subject -> expression.copy(forExpr = subject) }
        is SetExpr -> ofCollection(expression.collection)?.let { collection -> expression.copy(collection = collection) }
        is AggCall -> ofCollection(expression.collection)?.let { collection -> expression.copy(collection = collection) }
        is ExistsExpr -> ofExists(expression)
        // a literal reads no record
        else -> expression
    }

    private fun ofPath(path: PathExpr): PathExpr? = when {
        path.root == SUBJECT -> withoutSubjectName(path)
        namesShape(path.root) -> path
        path.root in boundNames || insideFilter -> null
        else -> path
    }

    /** `this.comments` as `comments`; null when the bare name would name something else. */
    private fun withoutSubjectName(path: PathExpr): PathExpr? {
        val firstStep = path.segs.firstOrNull() ?: return path
        if (firstStep.viaQdot || firstStep.name in boundNames || namesShape(firstStep.name)) return null
        return PathExpr(firstStep.name, path.segs.drop(1))
    }

    private fun both(left: Expr, right: Expr, rebuilt: (Expr, Expr) -> Expr): Expr? {
        val leftRespelled = of(left) ?: return null
        val rightRespelled = of(right) ?: return null
        return rebuilt(leftRespelled, rightRespelled)
    }

    private fun each(expressions: List<Expr>): List<Expr>? =
        expressions.map { expression -> of(expression) ?: return null }

    private fun ofConditional(conditional: IfExpr): Expr? {
        val branches = each(listOf(conditional.condition, conditional.thenExpr, conditional.elseExpr)) ?: return null
        return IfExpr(branches[0], branches[1], branches[2])
    }

    private fun ofInterpolation(interpolation: Interpolation): Expr? {
        val parts = interpolation.parts.map { part -> if (part is TextPiece) TextPiece(of(part.expr) ?: return null) else part }
        return Interpolation(parts)
    }

    /** A collection names its records with `as`, which the sources after it and its `where` read: only one with no `as` name is respelled. */
    private fun ofCollection(collection: CollectionExpr): CollectionExpr? {
        if (collection.bindings.any { binding -> binding.alias != null }) return null
        val bindings = collection.bindings.map { binding -> binding.copy(source = of(binding.source) ?: return null) }
        return collection.copy(bindings = bindings)
    }

    private fun ofExists(exists: ExistsExpr): Expr? {
        val subject = exists.forExpr?.let { forExpr -> of(forExpr) ?: return null }
        val collection = exists.collection?.let { collection -> ofCollection(collection) ?: return null }
        return exists.copy(forExpr = subject, collection = collection)
    }

    private companion object {
        const val SUBJECT = "this"
    }
}
