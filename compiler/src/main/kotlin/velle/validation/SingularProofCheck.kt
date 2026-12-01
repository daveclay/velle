package velle.validation

import velle.*
import velle.spec.partsJoinedByAnd

// ── V12: a read of one record of a refinement needs a prohibition that says there is at most one ─
//
// `(Refinement for x)` says the record after `for` has at most one member of the refinement. The author earns
// that read by declaring the limit, `never (Owner where count(Refinement where field == this) > 1)`, a
// constraint the runtime holds at the end of every transaction, so the read never finds two. Without it the
// author picks one with `latest` or `first` (checks.md V12; singular_references.md). The check reads no rule.
// A read of a base shape is checked while the system runs.

internal fun Validator.checkSingularProofs() {
    val limits = oneMemberLimitsByNever().values.toSet()
    forEachSpecExpr { site, expr ->
        if (expr is SingularFor && expr.shape in model.refinements) checkSingularRead(site, expr, limits)
    }
}

/** What a prohibition written `never (Owner where count(Refinement where field == this) > 1)` says: a record
 *  of [owner] has at most one member of [refinement] whose [field] names it. A read is earned by the limit
 *  whose [owner] is the shape its field is declared to hold, so a limit over a refinement of that shape,
 *  which leaves some of its records out, earns nothing. */
internal data class OneMemberLimit(val owner: String, val refinement: String, val field: String)

/** Each prohibition of the spec that declares such a limit, with the limit it declares. */
internal fun Validator.oneMemberLimitsByNever(): Map<NeverDecl, OneMemberLimit> =
    model.nevers.mapNotNull { never -> oneMemberLimitOf(never)?.let { limit -> never to limit } }.toMap()

/** The limit [never] declares when it is spelled as a count of a refinement's members above one, else null. */
private fun Validator.oneMemberLimitOf(never: NeverDecl): OneMemberLimit? {
    val target = never.target as? RefName ?: return null
    if (target.name in model.transients) return null
    val comparison = target.where as? Binary ?: return null
    val counted = (comparison.left as? AggCall)?.takeIf { call -> call.name == "count" && saysMoreThanOne(comparison) } ?: return null
    val refinement = (counted.collection.bindings.singleOrNull()?.source as? PathExpr)?.root ?: return null
    val field = fieldComparedWithSubject(counted.collection, refinement) ?: return null
    return OneMemberLimit(target.name, refinement, field)
}

/** `... > 1` or `... >= 2`. `Owner requires count(...) <= 1` reaches here as the first (grammar.md). */
private fun saysMoreThanOne(comparison: Binary): Boolean =
    (comparison.op == ">" && comparison.right == IntLit(1)) || (comparison.op == ">=" && comparison.right == IntLit(2))

/** Refuses [read] at [site] for each field it finds its record by that no limit in [limits] covers.
 *  A read that names no one field is refused by V13 and draws nothing here. */
private fun Validator.checkSingularRead(site: String, read: SingularFor, limits: Set<OneMemberLimit>) {
    for (field in fieldsSingularReadsFindBy[read].orEmpty()) {
        val owner = model.membersOf(read.shape)[field]?.type?.instanceShape() ?: continue
        val limit = OneMemberLimit(owner, read.shape, field)
        if (limit !in limits) diagnostics.add(Diagnostic("V12", nothingSaysAtMostOne(site, read, limit)))
    }
}

private fun nothingSaysAtMostOne(site: String, read: SingularFor, limit: OneMemberLimit): String {
    val refinement = limit.refinement
    val recordAfterFor = Printer.expr(read.forExpr)
    return "$site reads '($refinement for ...)' as one record, but nothing in the spec says that one '${limit.owner}' has at most " +
        "one '$refinement'. If it has at most one, say so: 'never (${limit.owner} where count($refinement where " +
        "${limit.field} == this) > 1)'. If it can have several, pick one in the read: 'latest($refinement for " +
        "$recordAfterFor by ...)', naming properties that tell apart two records created in one transaction"
}

/** Flattened conjuncts of a refinement expression's predicates; null on or/not composition (fail closed). */
internal fun Validator.refPredicateConjuncts(refinementExpr: RefExpr): List<Expr>? = when (refinementExpr) {
    is RefName -> namedConjuncts(refinementExpr)
    is RefAnd -> {
        val leftConjuncts = refPredicateConjuncts(refinementExpr.left) ?: return null
        val rightConjuncts = refPredicateConjuncts(refinementExpr.right) ?: return null
        leftConjuncts + rightConjuncts
    }
    else -> null
}

/** A shape's or refinement's name with its `where`: the refinement's own conjuncts, then the `where`'s. */
private fun Validator.namedConjuncts(named: RefName): List<Expr>? {
    val definitionConjuncts = when (named.name) {
        in model.shapes -> emptyList()
        in model.refinements -> refPredicateConjuncts(model.refinements.getValue(named.name).expr)
        else -> null
    } ?: return null
    return definitionConjuncts + named.where?.let(::partsJoinedByAnd).orEmpty()
}

/** `this`: the record a prohibition or a rule is written over. */
internal val thisPath = PathExpr("this")

/** The field of `(R where field == this)` or `(R where this == field)`; null for any other collection. */
internal fun fieldComparedWithSubject(collection: CollectionExpr, refinement: String): String? {
    if (collection.bindings.singleOrNull()?.source != PathExpr(refinement)) return null
    val equality = collection.where as? Binary ?: return null
    if (equality.op != "==") return null
    return bareFieldBesideSubject(equality.left, equality.right) ?: bareFieldBesideSubject(equality.right, equality.left)
}

/** The name [fieldSide] spells when it is a bare field and [subjectSide] is `this`. */
private fun bareFieldBesideSubject(fieldSide: Expr, subjectSide: Expr): String? =
    (fieldSide as? PathExpr)?.takeIf { path -> subjectSide == thisPath && path.segs.isEmpty() }?.root
