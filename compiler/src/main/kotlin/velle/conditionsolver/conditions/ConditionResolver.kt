package velle.conditionsolver.conditions

import velle.Access
import velle.AggCall
import velle.IfExpr
import velle.Binary
import velle.BoolLit
import velle.CollectionExpr
import velle.DecLit
import velle.DurationLit
import velle.EmptyLit
import velle.Expr
import velle.ExistsExpr
import velle.FunCall
import velle.IntLit
import velle.IsExpr
import velle.MemberInfo
import velle.Model
import velle.NoneLit
import velle.NotExpr
import velle.NowLit
import velle.PathExpr
import velle.Printer
import velle.RefAnd
import velle.RefExpr
import velle.RefName
import velle.RefNot
import velle.RefOr
import velle.SetExpr
import velle.ShapeForSource
import velle.SingularFor
import velle.TextLit
import velle.TodayLit
import velle.UnaryMinus
import velle.VType
import velle.WalkExpr

/**
 * The place where a record was bound: either the subject (`this`, when [depth] is null) or the element
 * of a collection. For an element, [depth] is the number of collections that enclose the collection's
 * `where`, counting the collection itself. The anchor does not change when the reading place moves,
 * which is why the resolver stores anchors and turns one into an [Element] only at the moment of reading.
 */
private data class Anchor(val depth: Int?, val shape: String)

/** What the resolver knows while it reads one place in a condition. */
private data class Scope(
    val subject: Subject,
    /** The number of collections that enclose the place being read. */
    val depth: Int,
    /** The record whose fields a bare name reads. */
    val current: Anchor,
    val aliases: Map<String, Anchor>,
    /** For a record known to be in a refinement, the refinement whose own members the record may also read. */
    val refined: Map<Anchor, String> = emptyMap(),
) {
    /** The record that [anchor] stands for, as seen from the place that this scope reads. */
    fun record(anchor: Anchor): RecordRef =
        if (anchor.depth == null) Subject(anchor.shape) else Element(depth - anchor.depth, anchor.shape)

    val subjectAnchor: Anchor get() = Anchor(null, subject.shape)
}

private fun newScope(subject: Subject, refinedAs: String? = null): Scope {
    val anchor = Anchor(null, subject.shape)
    return Scope(subject, 0, anchor, emptyMap(), if (refinedAs == null) emptyMap() else mapOf(anchor to refinedAs))
}

/** The outcome of reading a dotted path. */
private sealed interface PathResult
private data class PathValue(val value: Value) : PathResult
private data class PathCollection(val from: Value, val relationship: Relationship) : PathResult
private data class PathFail(val why: String) : PathResult

/** A conjunct `f == record` read as a link: the [record] of the outer scope, and the backward [relationship] from that record to the filtered records. */
private data class Correlation(val record: Value, val relationship: Relationship)

/**
 * Turns the conditions of a [Model] into resolved conditions. The resolver never throws on a valid
 * spec: a part that it cannot read becomes an unresolved item that keeps the original text.
 */
class ConditionResolver(private val model: Model, private val readHeld: Boolean = false) {
    private fun known(name: String) = name in model.shapes || name in model.refinements

    /** The base shapes of a refinement expression, without adding any diagnostic to the Model. */
    fun basesOf(expr: RefExpr): Set<String> = when (expr) {
        is RefName -> if (known(expr.name)) model.basesOf(expr.name) else emptySet()
        is RefNot -> basesOf(expr.inner)
        is RefAnd -> basesOf(expr.left) intersect basesOf(expr.right)
        is RefOr -> basesOf(expr.left) + basesOf(expr.right)
    }

    /** Resolves one top-level condition. */
    fun resolve(expr: RefExpr): Condition {
        val written = Printer.refExpr(expr)
        return try {
            normalize(ref(expr, basesOf(expr).singleOrNull()))
        } catch (exception: Exception) {
            UnresolvedCondition(written, "internal error: ${exception.message}")
        }
    }

    /** Resolves a predicate over a record of [subjectShape], for callers that hold only an expression. */
    fun resolveExpr(expr: Expr, subjectShape: String): Condition {
        return try {
            normalize(condition(expr, newScope(Subject(subjectShape))))
        } catch (exception: Exception) {
            UnresolvedCondition(Printer.expr(expr), "internal error: ${exception.message}")
        }
    }

    /**
     * Resolves a value that a rule body writes, such as the right side of an assignment or a field of a creation, with the record the rule
     * is about as `this`. A bare name reads a field of that record. [refinedAs] is the refinement that the rule is about, when the rule is about one.
     */
    fun resolveValueExpr(expr: Expr, subjectShape: String, refinedAs: String? = null): Value {
        return try {
            normalizeValue(value(expr, newScope(Subject(subjectShape), refinedAs)))
        } catch (exception: Exception) {
            UnresolvedValue(Printer.expr(expr), "internal error: ${exception.message}")
        }
    }

    /** Resolves a derived property's expression, with [shape] as the subject: a condition for a boolean property, otherwise a value. */
    fun resolveDerived(shape: String, expr: Expr, boolean: Boolean): Pair<Value?, Condition?> {
        val scope = newScope(Subject(shape), refinedAs = shape)
        return try {
            if (boolean) null to normalize(condition(expr, scope)) else normalizeValue(value(expr, scope)) to null
        } catch (exception: Exception) {
            val why = "internal error: ${exception.message}"
            if (boolean) null to UnresolvedCondition(Printer.expr(expr), why) else UnresolvedValue(Printer.expr(expr), why) to null
        }
    }

    // ── Refinement expressions ──────────────────────────────────────────────

    private fun ref(expr: RefExpr, defaultBase: String?): Condition = when (expr) {
        is RefAnd -> and(listOf(ref(expr.left, defaultBase), ref(expr.right, defaultBase)))
        is RefOr -> or(listOf(ref(expr.left, defaultBase), ref(expr.right, defaultBase)))
        is RefNot -> Not(ref(expr.inner, defaultBase))
        is RefName -> when {
            expr.name in model.shapes -> {
                expr.where?.let { condition(it, newScope(Subject(expr.name))) } ?: Always
            }
            expr.name in model.refinements -> {
                val subject = Subject(defaultBase ?: model.basesOf(expr.name).singleOrNull() ?: expr.name)
                val scope = newScope(subject, refinedAs = expr.name)
                val where = expr.where?.let { condition(it, scope) } ?: Always
                and(listOf(InRefinement(RecordValue(subject), expr.name), where))
            }
            else -> UnresolvedCondition(Printer.refExpr(expr), "unknown shape or refinement '${expr.name}'")
        }
    }

    // ── Conditions ──────────────────────────────────────────────────────────

    private fun unresolved(expr: Expr, why: String) = UnresolvedCondition(Printer.expr(expr), why)

    private fun condition(expr: Expr, scope: Scope): Condition = when (expr) {
        is BoolLit -> if (expr.value) Always else Never
        is NotExpr -> {
            val inner = expr.inner
            if (inner is Binary && inner.op == "in") membership(inner, scope, negated = true)
            else Not(condition(inner, scope))
        }
        is Binary -> when (expr.op) {
            "and" -> and(listOf(condition(expr.left, scope), condition(expr.right, scope)))
            "or" -> or(listOf(condition(expr.left, scope), condition(expr.right, scope)))
            "in" -> membership(expr, scope, negated = false)
            else -> comparison(expr, scope)
        }
        is IsExpr -> isCondition(expr, scope)
        is ExistsExpr -> {
            val testedCollection = if (expr.collection != null) existenceCollection(expr.collection!!, scope)
            else collection(CollectionExpr(listOf(velle.Binding(ShapeForSource(expr.shape!!, expr.forExpr!!)))), scope)
            atLeast(1, testedCollection)
        }
        is PathExpr -> pathCondition(expr, scope)
        // A conditional that is itself a condition: either the condition holds and the then part holds, or the condition does not hold and the else part holds.
        is IfExpr -> {
            val test = condition(expr.condition, scope)
            or(listOf(and(listOf(test, condition(expr.thenExpr, scope))), and(listOf(Not(test), condition(expr.elseExpr, scope)))))
        }
        else -> unresolved(expr, "expression form not handled as a condition")
    }

    private fun pathCondition(expr: PathExpr, scope: Scope): Condition {
        if (expr.segs.isEmpty() && expr.root.first().isUpperCase()) {
            return if (expr.root in model.refinements || expr.root in model.shapes)
                InRefinement(RecordValue(scope.record(scope.current)), expr.root)
            else unresolved(expr, "unknown name '${expr.root}'")
        }
        return when (val pathResult = path(expr, scope)) {
            is PathValue -> Compare(CompareOp.EQ, pathResult.value, Literal("boolean", "true"))
            is PathCollection -> unresolved(expr, "a collection used as a condition")
            is PathFail -> unresolved(expr, pathResult.why)
        }
    }

    private fun membership(expr: Binary, scope: Scope, negated: Boolean): Condition {
        val list = expr.right as? velle.ListLit ?: return unresolved(expr, "'in' with something other than a list")
        val left = value(expr.left, scope)
        val parts = list.items.map { Compare(if (negated) CompareOp.NE else CompareOp.EQ, left, value(it, scope)) }
        return if (negated) and(parts) else or(parts)
    }

    private fun comparison(expr: Binary, scope: Scope): Condition {
        val op = CompareOp.of(expr.op) ?: return unresolved(expr, "operator '${expr.op}' is not handled")
        val left = value(expr.left, scope)
        val right = value(expr.right, scope)
        val countOnLeft = left is Count && right.isInteger()
        val countOnRight = right is Count && left.isInteger()
        return when {
            countOnLeft -> countCompare(op, (left as Count).collection, (right as Literal).text.toLong())
            countOnRight -> countCompare(op.mirrored(), (right as Count).collection, (left as Literal).text.toLong())
            else -> Compare(op, left, right)
        }
    }

    private fun Value.isInteger() = this is Literal && kind == "integer" && text.toLongOrNull() != null

    private fun countCompare(op: CompareOp, collection: Collection, count: Long): Condition = when (op) {
        CompareOp.GT -> atLeast(count + 1, collection)
        CompareOp.GE -> atLeast(count, collection)
        CompareOp.LT -> atMost(count - 1, collection)
        CompareOp.LE -> atMost(count, collection)
        CompareOp.EQ -> if (count == 0L) atMost(0, collection) else and(listOf(atLeast(count, collection), atMost(count, collection)))
        CompareOp.NE -> if (count == 0L) atLeast(1, collection) else or(listOf(atMost(count - 1, collection), atLeast(count + 1, collection)))
    }

    /**
     * `x is held`: some record of a kept shape points at `x` through a required `one` link (Reference §6, "A required reference holds its
     * target"). The test becomes an existence test over the records that point at `x`, one for each field that holds `x`.
     */
    private fun held(expr: IsExpr, scope: Scope): Condition {
        val subject = value(expr.subject, scope)
        if (subject is UnresolvedValue) return unresolved(expr, subject.why)
        val shape = shapeOf(subject) ?: return unresolved(expr, "'is held' on something that is not a record")
        val holders = model.holdingFields(shape)
        val parts = holders.map { holder ->
            atLeast(1, Collection(Related(subject, Relationship(holder.shape, holder.field, shape, Direction.BACKWARD, false)), holder.shape, null))
        }
        return or(parts)
    }

    private fun isCondition(expr: IsExpr, scope: Scope): Condition = when (expr.kind) {
        "none" -> Not(Present(value(expr.subject, scope)))
        "some" -> Present(value(expr.subject, scope))
        "refinement" -> InRefinement(value(expr.subject, scope), expr.refinement ?: "?")
        "held" -> if (readHeld) held(expr, scope) else unresolved(expr, "'is held' is not read unless the resolver is asked to read it")
        "empty", "notEmpty" -> {
            val subject = expr.subject
            val collectionExpr = when (subject) {
                is SetExpr -> subject.collection
                is PathExpr -> CollectionExpr(listOf(velle.Binding(subject)))
                else -> null
            }
            val isValue = subject is PathExpr && path(subject, scope) is PathValue
            when {
                collectionExpr == null || isValue -> unresolved(expr, "emptiness of something that is not a collection of records")
                expr.kind == "empty" -> atMost(0, existenceCollection(collectionExpr, scope))
                else -> atLeast(1, existenceCollection(collectionExpr, scope))
            }
        }
        else -> unresolved(expr, "'is ${expr.kind}' is not handled")
    }

    // ── Values ──────────────────────────────────────────────────────────────

    private fun unresolvedValue(expr: Expr, why: String) = UnresolvedValue(Printer.expr(expr), why)

    private fun value(expr: Expr, scope: Scope): Value = when (expr) {
        is IntLit -> Literal("integer", expr.value.toString())
        is DecLit -> Literal("decimal", expr.text)
        is TextLit -> Literal("text", expr.value)
        is BoolLit -> Literal("boolean", expr.value.toString())
        NoneLit -> Literal("none", "none")
        EmptyLit -> Literal("empty", "empty")
        is DurationLit -> Literal("duration", "${expr.amount} ${expr.unit}")
        NowLit -> Now
        TodayLit -> Today
        is UnaryMinus -> when (val inner = value(expr.inner, scope)) {
            is Literal -> if (inner.kind == "integer" || inner.kind == "decimal") Literal(inner.kind, "-" + inner.text) else Arithmetic("-", Literal("integer", "0"), inner)
            else -> Arithmetic("-", Literal("integer", "0"), inner)
        }
        is Binary ->
            if (expr.op in setOf("+", "-", "*", "/", "%")) Arithmetic(expr.op, value(expr.left, scope), value(expr.right, scope))
            else unresolvedValue(expr, "operator '${expr.op}' in value position")
        is FunCall -> Call(expr.name, expr.args.map { value(it, scope) })
        is IfExpr -> Conditional(condition(expr.condition, scope), value(expr.thenExpr, scope), value(expr.elseExpr, scope))
        is Access -> access(expr, scope)
        // `(Shape for expr)` reads the one record of the shape that points at the record. The reader may assume only that the value is a member of the collection of such records.
        is SingularFor -> {
            val pointingRecords = collection(CollectionExpr(listOf(velle.Binding(ShapeForSource(expr.shape, expr.forExpr)))), scope)
            val source = pointingRecords.source
            if (source is UnresolvedSource) UnresolvedValue(Printer.expr(expr), source.why) else Latest(pointingRecords, emptyList(), true)
        }
        is AggCall -> when (expr.name) {
            "count" -> Count(collection(expr.collection, scope))
            "sum" -> Sum(collection(expr.collection, scope), expr.field)
            "latest", "first" -> selection(expr, scope)
            else -> unresolvedValue(expr, "'${expr.name}' is not handled yet")
        }
        is PathExpr -> when {
            expr.segs.isEmpty() && expr.root.first().isUpperCase() -> unresolvedValue(expr, "a shape name in value position")
            else -> when (val pathResult = path(expr, scope)) {
                is PathValue -> pathResult.value
                is PathCollection -> unresolvedValue(expr, "a collection in value position")
                is PathFail -> unresolvedValue(expr, pathResult.why)
            }
        }
        else -> unresolvedValue(expr, "expression form not handled as a value")
    }

    /** `latest(...)` or `first(...)`: the record of the collection with the greatest or the least ordering keys. */
    private fun selection(expr: AggCall, scope: Scope): Value {
        val candidates = collection(expr.collection, scope)
        if (candidates.source is UnresolvedSource) return UnresolvedValue(Printer.expr(expr), (candidates.source as UnresolvedSource).why)
        return Latest(candidates, expr.orderBy, expr.name == "latest")
    }

    /** A field read after a value that stands for a record, such as `latest(...).outcome`. */
    private fun access(expr: Access, scope: Scope): Value {
        val base = value(expr.target, scope)
        if (base is UnresolvedValue) return base
        var current: Value = base
        for (seg in expr.segs) {
            val shape = shapeOf(current) ?: return unresolvedValue(expr, "'${seg.name}' is read from something that is not a record")
            val info = members(shape)?.get(seg.name) ?: return unresolvedValue(expr, "'$shape' has no member '${seg.name}'")
            if (relationshipOf(shape, info) != null || info.type is VType.Coll || info.type is VType.CollS) {
                return unresolvedValue(expr, "the path continues into the collection '${seg.name}'")
            }
            current = Field(current, info.owner, seg.name, info.type, info.derived != null)
        }
        return current
    }

    // ── Paths ───────────────────────────────────────────────────────────────

    private fun shapeOf(value: Value): String? = when (value) {
        is RecordValue -> value.record.shape
        is Field -> value.type.instanceShape()
        is Latest -> value.collection.elementShape
        else -> null
    }

    private fun members(shape: String): Map<String, MemberInfo>? =
        if (known(shape)) model.membersOf(shape) else null

    private fun path(pathExpr: PathExpr, scope: Scope): PathResult {
        val baseAnchor: Anchor
        val names: List<String>
        when {
            pathExpr.root == "this" -> { baseAnchor = scope.subjectAnchor; names = pathExpr.segs.map { it.name } }
            pathExpr.root in scope.aliases -> { baseAnchor = scope.aliases.getValue(pathExpr.root); names = pathExpr.segs.map { it.name } }
            pathExpr.root.first().isUpperCase() -> return PathFail("'${pathExpr.root}' is a shape name, not a record")
            else -> { baseAnchor = scope.current; names = listOf(pathExpr.root) + pathExpr.segs.map { it.name } }
        }
        val base: Value = RecordValue(scope.record(baseAnchor))
        if (names.isEmpty()) return PathValue(base)
        var current: Value = base
        for ((position, name) in names.withIndex()) {
            val shape = shapeOf(current) ?: return PathFail("'$name' is read from something that is not a record")
            val refinedShape = if (position == 0) scope.refined[baseAnchor] else null
            val info = refinedShape?.let { members(it)?.get(name) } ?: members(shape)?.get(name) ?: return PathFail("'$shape' has no member '$name'")
            val last = position == names.lastIndex
            val relationship = relationshipOf(shape, info)
            if (relationship != null) {
                return if (last) PathCollection(current, relationship) else PathFail("the path continues past the collection '$name'")
            }
            if (info.type is VType.CollS) return PathFail("'$name' is a collection of values, not of records")
            current = Field(current, info.owner, name, info.type, info.derived != null)
        }
        return PathValue(current)
    }

    private fun relationshipOf(shape: String, info: MemberInfo): Relationship? {
        val inverse = info.inverse
        if (inverse != null) {
            val target = members(inverse.shape)?.get(inverse.field)?.type?.instanceShape() ?: info.owner
            return Relationship(inverse.shape, inverse.field, target, Direction.BACKWARD, inverse.many)
        }
        val type = info.type
        if (type is VType.Coll) return Relationship(info.owner, info.name, type.shape, Direction.FORWARD, true)
        return null
    }

    // ── Collections ─────────────────────────────────────────────────────────

    private fun unresolvedCollection(written: String, why: String) =
        Collection(UnresolvedSource(written, why), "?", null)

    /**
     * The collection that `exists`, `is empty`, and `is not empty` read. With several bindings, `X as a, Y as b where p` is read by nesting:
     * a record of X for which some record of Y meets p. The source of every later binding is read from the place outside the first
     * collection, so a bare name in the source names a field of the same record that the first source reads from, and p reads
     * both aliases through the relative element numbering. A count or a sum over several bindings counts pairs, which this layer does
     * not read, so [collection] leaves that case unresolved.
     */
    private fun existenceCollection(collectionExpr: CollectionExpr, scope: Scope): Collection = nested(collectionExpr, scope, scope.current)

    private fun nested(collectionExpr: CollectionExpr, scope: Scope, sourceCurrent: Anchor): Collection {
        if (collectionExpr.bindings.size <= 1) return collection(collectionExpr, scope, sourceCurrent)
        val first = CollectionExpr(listOf(collectionExpr.bindings.first()), null)
        val head = collection(first, scope, sourceCurrent, rest = collectionExpr.copy(bindings = collectionExpr.bindings.drop(1)))
        return head
    }

    private fun collection(collectionExpr: CollectionExpr, scope: Scope, sourceCurrent: Anchor = scope.current, rest: CollectionExpr? = null): Collection {
        val written = Printer.expr(SetExpr(collectionExpr))
        val sourceScope = if (sourceCurrent == scope.current) scope else scope.copy(current = sourceCurrent)
        val binding = collectionExpr.bindings.singleOrNull() ?: return unresolvedCollection(written, "several bindings in one collection: a count or a sum over pairs is not read")
        var source: Source
        val elementShape: String
        var sourceRefinement: String? = null
        when (val bindingSource = binding.source) {
            is PathExpr ->
                if (bindingSource.segs.isEmpty() && bindingSource.root.first().isUpperCase()) {
                    if (!known(bindingSource.root)) return unresolvedCollection(written, "unknown shape '${bindingSource.root}'")
                    source = AllOf(baseOf(bindingSource.root)); elementShape = baseOf(bindingSource.root); sourceRefinement = bindingSource.root.takeIf { it in model.refinements }
                } else when (val pathResult = path(bindingSource, sourceScope)) {
                    is PathCollection -> { source = Related(pathResult.from, pathResult.relationship); elementShape = pathResult.relationship.elementShape }
                    is PathValue -> return unresolvedCollection(written, "'${bindingSource.root}' is not a collection")
                    is PathFail -> return unresolvedCollection(written, pathResult.why)
                }
            is ShapeForSource -> {
                if (!known(bindingSource.shape)) return unresolvedCollection(written, "unknown shape '${bindingSource.shape}'")
                val from = value(bindingSource.forExpr, sourceScope)
                val fromShape = shapeOf(from) ?: return unresolvedCollection(written, "'for' needs a record")
                val matches = singleFieldPointingAt(bindingSource.shape, fromShape)
                if (matches.size != 1) return unresolvedCollection(
                    written,
                    if (matches.isEmpty()) "no field of ${bindingSource.shape} points at $fromShape" else "several fields of ${bindingSource.shape} point at $fromShape: ${matches.joinToString()}",
                )
                elementShape = baseOf(bindingSource.shape)
                sourceRefinement = bindingSource.shape.takeIf { it in model.refinements }
                source = Related(from, Relationship(elementShape, matches.single(), fromShape, Direction.BACKWARD, false))
            }
            is WalkExpr -> return unresolvedCollection(written, "walks are not handled yet")
            else -> return unresolvedCollection(written, "collection source not handled")
        }

        // Inside the where, one more collection encloses the place being read, and that collection binds the element.
        val element = Anchor(scope.depth + 1, elementShape)
        val inner = scope.copy(
            depth = scope.depth + 1,
            current = element,
            refined = sourceRefinement?.let { scope.refined + (element to it) } ?: scope.refined,
            aliases = binding.alias?.let { scope.aliases + (it to element) } ?: scope.aliases,
        )
        var conjuncts = collectionExpr.where?.let { conjunctsOf(it) } ?: emptyList()
        val extra = mutableListOf<Condition>()
        val allOf = source as? AllOf
        if (allOf != null) {
            val base = allOf.shape
            for ((conjunctIndex, conjunct) in conjuncts.withIndex()) {
                val correlated = correlation(conjunct, base, scope, inner) ?: continue
                source = Related(correlated.record, correlated.relationship)
                conjuncts = conjuncts.filterIndexed { index, _ -> index != conjunctIndex }
                break
            }
        }
        sourceRefinement?.let { extra.add(InRefinement(RecordValue(inner.record(element)), it)) }
        val later = rest?.let { atLeast(1, nested(it, inner, sourceCurrent)) }
        val where = and(extra + conjuncts.map { condition(it, inner) } + listOfNotNull(later))
        return Collection(source, elementShape, where.takeUnless { it == Always })
    }

    /** The single base shape of a refinement, or the name itself for a base shape or a union. */
    private fun baseOf(name: String): String = if (name in model.refinements) model.basesOf(name).singleOrNull() ?: name else name

    private fun conjunctsOf(expr: Expr): List<Expr> =
        if (expr is Binary && expr.op == "and") conjunctsOf(expr.left) + conjunctsOf(expr.right) else listOf(expr)

    /** The fields of [shape] that point at a record of [target], not counting derived fields or inverses. */
    private fun singleFieldPointingAt(shape: String, target: String): List<String> {
        val targetBases = model.basesOf(target)
        return members(shape).orEmpty().values.filter { member ->
            val pointedShape = member.type.instanceShape()
            member.inverse == null && member.derived == null && member.type !is VType.Coll && pointedShape != null && known(pointedShape) &&
                (pointedShape == target || pointedShape in targetBases || model.basesOf(pointedShape).intersect(targetBases).isNotEmpty())
        }.map { it.name }
    }

    /**
     * Reads a conjunct `f == record` where `f` is a bare to-one field of [shape] and `record` is a
     * record in the outer scope. Returns the record and the backward relationship that the conjunct stands for.
     */
    private fun correlation(conjunct: Expr, shape: String, outer: Scope, inner: Scope): Correlation? {
        if (conjunct !is Binary || conjunct.op != "==") return null
        for ((fieldSide, otherSide) in listOf(conjunct.left to conjunct.right, conjunct.right to conjunct.left)) {
            if (fieldSide !is PathExpr || fieldSide.segs.isNotEmpty() || otherSide !is PathExpr) continue
            val name = fieldSide.root
            if (name == "this" || name in inner.aliases || name.first().isUpperCase()) continue
            val info = members(shape)?.get(name) ?: continue
            val target = info.type.instanceShape() ?: continue
            if (info.type is VType.Coll || info.inverse != null || info.derived != null) continue
            // A bare name inside the filter reads the filter's element, so only `this` or an enclosing alias reaches the outer scope.
            if (otherSide.root != "this" && otherSide.root !in outer.aliases) continue
            // The other side is read in the outer scope, because the record ends up in Related.from, which sits outside the collection.
            val other = (path(otherSide, outer) as? PathValue)?.value ?: continue
            if (shapeOf(other) == null) continue
            return Correlation(other, Relationship(shape, name, target, Direction.BACKWARD, false))
        }
        return null
    }
}
