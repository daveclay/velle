package velle.prover.conditions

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
import velle.EnumReader
import velle.FunCall
import velle.FunctionResolver
import velle.IntLit
import velle.Interpolation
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
import velle.TextPiece
import velle.TextRun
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

/** What the source of one binding of a collection reads, or why the source cannot be read. */
private sealed interface BindingSourceReading
private data class BindingSourceRead(val source: Source, val elementShape: String, val refinement: String?) : BindingSourceReading
private data class BindingSourceFailed(val why: String) : BindingSourceReading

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

    /** Resolves the expression of the derived property [name], with [shape] as the subject: a condition for a boolean property, otherwise a value. */
    fun resolveDerived(shape: String, name: String, expr: Expr, boolean: Boolean): Conditions.ResolvedDerived {
        val scope = newScope(Subject(shape), refinedAs = shape)
        return try {
            if (boolean) Conditions.ResolvedDerived(shape, name, null, normalize(condition(expr, scope)))
            else Conditions.ResolvedDerived(shape, name, normalizeValue(value(expr, scope)), null)
        } catch (exception: Exception) {
            val why = "internal error: ${exception.message}"
            if (boolean) Conditions.ResolvedDerived(shape, name, null, UnresolvedCondition(Printer.expr(expr), why))
            else Conditions.ResolvedDerived(shape, name, UnresolvedValue(Printer.expr(expr), why), null)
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
            val existsCollection = if (expr.collection != null) existenceCollection(expr.collection!!, scope)
            else collection(CollectionExpr(listOf(velle.Binding(ShapeForSource(expr.shape!!, expr.forExpr!!)))), scope)
            atLeast(1, existsCollection)
        }
        is PathExpr -> pathCondition(expr, scope)
        // A conditional that is itself a condition: either the condition holds and the then part holds, or the condition does not hold and the else part holds.
        is IfExpr -> {
            val test = condition(expr.condition, scope)
            or(listOf(and(listOf(test, condition(expr.thenExpr, scope))), and(listOf(Not(test), condition(expr.elseExpr, scope)))))
        }
        is FunCall -> callCondition(expr, scope)
        else -> unresolved(expr, "expression form not handled as a condition")
    }

    /**
     * A call of a function that gives a boolean, used as a condition (`where isValid(code)`). The condition holds when the call gives
     * `true`, so the call is read as `call == true`, and an absent result does not hold. A call with another type, or with an argument
     * that was not resolved, stays unresolved.
     */
    private fun callCondition(expr: FunCall, scope: Scope): Condition {
        val call = call(expr, scope) as Call
        call.args.filterIsInstance<UnresolvedValue>().firstOrNull()?.let { return unresolved(expr, it.why) }
        if (call.type != VType.Bool) return unresolved(expr, "a call of a function that does not give a boolean, used as a condition")
        return Compare(CompareOp.EQ, call, Literal("boolean", "true"))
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

    /**
     * `x in [a, b]`. The runtime makes the test false whenever `x` is absent, even when the list holds `none`, so the test is read as
     * "`x` is present and `x` equals one of the items that are not the literal `none`". An empty list, or a list of only `none`, gives `Never`.
     * `not (x in [...])` is the negation of that reading, which holds when `x` is absent or differs from every item.
     */
    private fun membership(expr: Binary, scope: Scope, negated: Boolean): Condition {
        val list = expr.right as? velle.ListLit ?: return unresolved(expr, "'in' with something other than a list")
        val left = value(expr.left, scope)
        val items = list.items.map { value(it, scope) }.filterNot { it.isNone() }
        val holds = and(listOf(Present(left), or(items.map { Compare(CompareOp.EQ, left, it) })))
        return if (negated) Not(holds) else holds
    }

    /**
     * [constant] read as a time of day when it is a plain text and [other] is a time of day. The runtime reads the text through the reader of
     * the type `time`, which is `LocalTime.parse`. A text that the reader refuses stays a text: Velle's validator refuses such a constant
     * before any spec runs (F2), and its translation to Z3 reads the comparison as an unknown value.
     */
    private fun timeBeside(constant: Value, other: Value): Value {
        if (constant !is Literal || constant.kind != "text") return constant
        val type = typeOf(other)?.let { if (it is VType.Optional) it.inner else it }
        if (type != VType.TimeT || timeOfDayOf(constant.text) == null) return constant
        return Literal("time", constant.text)
    }

    private fun Value.isNone() = this is Literal && kind == "none"

    private fun comparison(expr: Binary, scope: Scope): Condition {
        if (expr.op in TEXT_TESTS) return textTest(expr, scope)
        val op = CompareOp.of(expr.op) ?: return unresolved(expr, "operator '${expr.op}' is not handled")
        val joinedLeft = joinedBesideText(expr.left, expr.right, scope)
        val joinedRight = joinedBesideText(expr.right, expr.left, scope)
        // A text constant beside a time of day is read as a time of day, as the runtime reads it (`unify` in Velle's Evaluator).
        val left = timeBeside(joinedLeft, joinedRight)
        val right = timeBeside(joinedRight, joinedLeft)
        // A comparison with the literal `none` is a test of presence: the runtime makes `x == none` true exactly when `x` is absent.
        // An ordered comparison with `none` is left as written, because the runtime makes an ordered comparison with an absent side false.
        if (op == CompareOp.EQ || op == CompareOp.NE) {
            val equal = op == CompareOp.EQ
            when {
                left.isNone() && right.isNone() -> return if (equal) Always else Never
                right.isNone() -> return if (equal) Not(Present(left)) else Present(left)
                left.isNone() -> return if (equal) Not(Present(right)) else Present(right)
            }
        }
        val countOnLeft = left is Count && right.isInteger()
        val countOnRight = right is Count && left.isInteger()
        return when {
            countOnLeft -> countCompare(op, (left as Count).collection, (right as Literal).text.toLong())
            countOnRight -> countCompare(op.mirrored(), (right as Count).collection, (left as Literal).text.toLong())
            else -> Compare(op, left, right)
        }
    }

    /**
     * A text test (`contains`, `starts with`, `ends with`, `matches`, `like`). The test is a pure boolean function of its two operands, so the
     * test is one unknown, written as `Compare(EQ, Call("operator <op>", [left, right], Bool, false), true)`. The runtime reads the test as false
     * when an operand is absent, which is how the comparison reads a call that is absent. The same call serves `contains` on a `many` of values,
     * which is membership. When an operand was not resolved (a pattern written with pieces, or a collection of records), the whole test stays unresolved.
     */
    private fun textTest(expr: Binary, scope: Scope): Condition {
        // A literal with pieces beside `matches` is a pattern whose text pieces are characters. Beside `like` the literal stays unresolved.
        // Beside the other tests, the literal is the joined text.
        val patternOperand = expr.op == "matches" || expr.op == "like"
        val left = if (expr.left is Interpolation) joined(expr.left as Interpolation, scope)
        else (if (expr.op == "contains") valuesField(expr.left, scope) else null) ?: value(expr.left, scope)
        val right = when {
            expr.right is Interpolation && expr.op == "matches" -> joined(expr.right as Interpolation, scope, PATTERN_NAME)
            expr.right is Interpolation && !patternOperand -> joined(expr.right as Interpolation, scope)
            else -> value(expr.right, scope)
        }
        (listOf(left, right).firstOrNull { it is UnresolvedValue } as? UnresolvedValue)?.let { return unresolved(expr, "operator '${expr.op}' on a part that is not resolved: ${it.why}") }
        return Compare(CompareOp.EQ, Call("operator ${expr.op}", listOf(left, right), VType.Bool, false), Literal("boolean", "true"))
    }

    /**
     * A text written with pieces, such as `"${prefix}-1"`, as one text value: a call that holds the runs (text literals) and the pieces in order.
     * The runtime makes the text absent when any piece is absent, and otherwise puts the pieces together, which is how a call reads its arguments.
     * Returns an unresolved value when a piece is not resolved.
     */
    private fun joined(expr: Interpolation, scope: Scope, name: String = JOIN_NAME): Value {
        val parts = expr.parts.map { part ->
            when (part) {
                is TextRun -> Literal("text", part.text)
                is TextPiece -> value(part.expr, scope)
            }
        }
        parts.firstOrNull { it is UnresolvedValue }?.let { return it }
        return Call(name, parts, VType.Text, false)
    }

    /**
     * The value of [expr] beside [other] in a comparison. A literal with pieces is read as a joined text only when the other side is a text, because
     * a literal with pieces beside a value of a declared type (a `Regex`) is read as a pattern by the runtime.
     */
    private fun joinedBesideText(expr: Expr, other: Expr, scope: Scope): Value {
        if (expr !is Interpolation) return value(expr, scope)
        val otherType = if (other is Interpolation) VType.Text else typeOf(value(other, scope))?.let { if (it is VType.Optional) it.inner else it }
        return if (otherType == VType.Text) joined(expr, scope) else value(expr, scope)
    }

    /** The field that [expr] names when the field is a `many` of plain texts, or null. */
    private fun valuesField(expr: Expr, scope: Scope): Field? =
        ((expr as? PathExpr)?.let { path(it, scope, allowValues = true) } as? PathValue)?.value?.let { it as? Field }?.takeIf { it.type is VType.CollS }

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
        // Velle's runtime reads `is held` on a value that is not a record, such as a text, as false, because no record points at a value.
        val shape = shapeOf(subject) ?: return if (typeOf(subject) != null) Never else unresolved(expr, "'is held' on something that is not a record")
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
        "empty", "notEmpty" -> emptiness(expr, scope)
        else -> unresolved(expr, "'is ${expr.kind}' is not handled")
    }

    /** `x is empty` and `x is not empty`, on a `many` of plain texts, on a text, or on a collection of records. */
    private fun emptiness(expr: IsExpr, scope: Scope): Condition {
        val subject = expr.subject
        val collectionExpr = when (subject) {
            is SetExpr -> subject.collection
            is PathExpr -> CollectionExpr(listOf(velle.Binding(subject)))
            else -> null
        }
        val isValue = subject is PathExpr && path(subject, scope) is PathValue
        val subjectValue = if (subject is PathExpr && isValue) (path(subject, scope) as PathValue).value else null
        val subjectType = subjectValue?.let { typeOf(it) }?.let { if (it is VType.Optional) it.inner else it }
        val values = valuesField(subject, scope)
        return when {
            // A `many` of plain texts is empty when it holds no word. The tableau reads the one test as an unknown that it knows the facts of.
            values != null -> {
                val empty = Compare(CompareOp.EQ, Call(EMPTY_NAME, listOf(values), VType.Bool, false), Literal("boolean", "true"))
                if (expr.kind == "empty") empty else Not(empty)
            }
            // The runtime reads `x is empty` on a text as true when the text is absent or holds nothing but whitespace.
            subjectValue != null && subjectType == VType.Text -> {
                val blank = Compare(CompareOp.EQ, Call(BLANK_NAME, listOf(subjectValue), VType.Bool, false), Literal("boolean", "true"))
                // A text that cannot be absent needs no case for absence.
                val canBeAbsent = mayBeAbsent(subjectValue)
                when {
                    expr.kind == "empty" -> if (canBeAbsent) or(listOf(Not(Present(subjectValue)), blank)) else blank
                    else -> if (canBeAbsent) and(listOf(Present(subjectValue), Not(blank))) else Not(blank)
                }
            }
            collectionExpr == null || isValue -> unresolved(expr, "emptiness of something that is not a collection of records")
            expr.kind == "empty" -> atMost(0, existenceCollection(collectionExpr, scope))
            else -> atLeast(1, existenceCollection(collectionExpr, scope))
        }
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
        is FunCall -> call(expr, scope)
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
            "sum" -> collection(expr.collection, scope).let { summed ->
                val type = expr.field?.let { fieldName -> members(summed.elementShape)?.get(fieldName)?.type }
                Sum(summed, expr.field, type?.let { moneyType(it) })
            }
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

    /**
     * A call of a function. The model's function resolver picks the signature that fits the types of the arguments, and the
     * signature gives the type of the result. When the function is unknown, or no signature fits, the call keeps a null type.
     */
    private fun call(expr: FunCall, scope: Scope): Value {
        val args = expr.args.map { value(it, scope) }
        val function = model.functionScope[expr.name] ?: return Call(expr.name, args, null, false)
        val resolverArgs = expr.args.indices.map { FunctionResolver.Arg(typeOf(args[it]), FunctionResolver.isConstant(expr.args[it])) }
        val outcome = model.functionResolver.resolve(function, Printer.expr(expr), resolverArgs) { Printer.expr(expr.args[it]) }
        val ok = outcome as? FunctionResolver.Outcome.Ok ?: return Call(expr.name, args, null, false)
        val result = (ok.result as? VType.Optional)?.inner ?: ok.result
        if (function is EnumReader && args.size == 1 && args.single() !is UnresolvedValue) return wordReading(function, args.single())
        return Call(expr.name, args, result.takeIf { it != VType.Unknown }, ok.signature.optionalResult)
    }

    /**
     * A call of the reading function of a type declared by its words (`tier(t)` for `Tier is one of "gold", "silver"`). The runtime gives
     * the text when the text is exactly one of the words, and gives nothing otherwise, so the call is written as
     * `if t in ["gold", "silver"] then t else none`. The test is false when `t` is absent, so the result is then absent too. The value
     * of the conditional is the text itself, and the comparisons that read the value compare texts with words, which the equality reasoning
     * already treats as one kind. The reader is found by the function that Velle resolved, and the words come from the model's declared types.
     */
    private fun wordReading(reader: EnumReader, text: Value): Value {
        val words = model.enums.values.firstOrNull { EnumReader.readerName(it.name) == reader.name }?.words
            ?: return Call(reader.name, listOf(text), null, true)
        val test = and(listOf(Present(text), or(words.map { Compare(CompareOp.EQ, text, Literal("text", it)) })))
        return Conditional(test, text, Literal("none", "none"))
    }

    /**
     * The type of a resolved value, as far as the type is clear from the value alone, and null otherwise. A value that may be
     * absent gets an optional type, so that the function resolver sees the same types that Velle's own type checker sees.
     */
    private fun typeOf(value: Value): VType? = when (value) {
        is Field -> value.type
        is Literal -> when (value.kind) {
            "integer" -> VType.Num("integer")
            "decimal" -> VType.Num("decimal")
            "text" -> VType.Text
            "boolean" -> VType.Bool
            "duration" -> VType.DurationT
            "time" -> VType.TimeT
            else -> null
        }
        Now -> VType.DateTimeT
        Today -> VType.DateT
        is Count -> VType.Num("integer")
        is DerivedValue -> value.field.type
        is Call -> value.type?.let { if (value.mayBeAbsentWithArguments) VType.Optional(it) else it }
        is Arithmetic -> arithmeticTypeOf(value)
        else -> null
    }

    /** The type of arithmetic on two values whose types are clear: numbers give a decimal, and dates and durations follow Velle's rules. */
    private fun arithmeticTypeOf(arithmetic: Arithmetic): VType? {
        val leftRead = typeOf(arithmetic.left)
        val rightRead = typeOf(arithmetic.right)
        val left = (leftRead as? VType.Optional)?.inner ?: leftRead
        val right = (rightRead as? VType.Optional)?.inner ?: rightRead
        val plusOrMinus = arithmetic.op == "+" || arithmetic.op == "-"
        val result = when {
            left is VType.Num && right is VType.Num -> VType.Num("decimal")
            plusOrMinus && (left == VType.DateT || left == VType.DateTimeT) && right == VType.DurationT -> left
            plusOrMinus && left == VType.DurationT && right == VType.DurationT -> VType.DurationT
            arithmetic.op == "-" && left == VType.DateT && right == VType.DateT -> VType.DurationT
            arithmetic.op == "-" && left == VType.DateTimeT && right == VType.DateTimeT -> VType.DurationT
            arithmetic.op == "-" && left == VType.TimeT && right == VType.TimeT -> VType.DurationT
            else -> null
        } ?: return null
        return if (leftRead is VType.Optional || rightRead is VType.Optional) VType.Optional(result) else result
    }

    /** `latest(...)` or `first(...)`: the record of the collection with the greatest or the least ordering keys. */
    private fun selection(expr: AggCall, scope: Scope): Value {
        val selectedFrom = collection(expr.collection, scope)
        if (selectedFrom.source is UnresolvedSource) return UnresolvedValue(Printer.expr(expr), (selectedFrom.source as UnresolvedSource).why)
        return Latest(selectedFrom, expr.orderBy, expr.name == "latest")
    }

    /** A field read after a value that stands for a record, such as `latest(...).outcome`. */
    private fun access(expr: Access, scope: Scope): Value {
        val base = value(expr.target, scope)
        if (base is UnresolvedValue) return base
        var current: Value = base
        for (segment in expr.segs) {
            val shape = shapeOf(current) ?: return unresolvedValue(expr, "'${segment.name}' is read from something that is not a record")
            val info = members(shape)?.get(segment.name) ?: return unresolvedValue(expr, "'$shape' has no member '${segment.name}'")
            if (relationshipOf(shape, info) != null || info.type is VType.Coll || info.type is VType.CollS) {
                return unresolvedValue(expr, "the path continues into the collection '${segment.name}'")
            }
            current = Field(current, info.owner, segment.name, info.type, info.derived != null)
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

    private fun path(pathExpr: PathExpr, scope: Scope, allowValues: Boolean = false): PathResult {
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
        for ((index, name) in names.withIndex()) {
            val shape = shapeOf(current) ?: return PathFail("'$name' is read from something that is not a record")
            val refinedShape = if (index == 0) scope.refined[baseAnchor] else null
            val info = refinedShape?.let { members(it)?.get(name) } ?: members(shape)?.get(name) ?: return PathFail("'$shape' has no member '$name'")
            val last = index == names.lastIndex
            val relationship = relationshipOf(shape, info)
            if (relationship != null) {
                return if (last) PathCollection(current, relationship) else PathFail("the path continues past the collection '$name'")
            }
            if (info.type is VType.CollS) {
                // A `many` of plain texts may end a path that asks whether the collection is empty or holds a word.
                if (!(allowValues && last && info.derived == null && (info.type as VType.CollS).name == "text")) return PathFail("'$name' is a collection of values, not of records")
            }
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
        val reading = when (val read = readBindingSource(binding.source, sourceScope)) {
            is BindingSourceFailed -> return unresolvedCollection(written, read.why)
            is BindingSourceRead -> read
        }
        var source: Source = reading.source
        val elementShape = reading.elementShape
        val sourceRefinement = reading.refinement

        // A filter that names a refinement of the element's shape as one of its conjuncts reads the refinement's own properties on the element, as Velle's validator does.
        // The conjunct itself still reads as the test that the element is in the refinement, so the refinement adds no test of its own.
        val readAs = sourceRefinement ?: refinementNamedIn(collectionExpr.where, elementShape)
        // Inside the where, one more collection encloses the place being read, and that collection binds the element.
        val element = Anchor(scope.depth + 1, elementShape)
        val inner = scope.copy(
            depth = scope.depth + 1,
            current = element,
            refined = readAs?.let { scope.refined + (element to it) } ?: scope.refined,
            aliases = binding.alias?.let { scope.aliases + (it to element) } ?: scope.aliases,
        )
        var conjuncts = collectionExpr.where?.let { conjunctsOf(it) } ?: emptyList()
        val extra = mutableListOf<Condition>()
        val allOf = source as? AllOf
        if (allOf != null) {
            val base = allOf.shape
            for ((index, conjunct) in conjuncts.withIndex()) {
                val correlated = correlation(conjunct, base, scope, inner) ?: continue
                source = Related(correlated.record, correlated.relationship)
                conjuncts = conjuncts.filterIndexed { otherIndex, _ -> otherIndex != index }
                break
            }
        }
        sourceRefinement?.let { extra.add(InRefinement(RecordValue(inner.record(element)), it)) }
        val later = rest?.let { atLeast(1, nested(it, inner, sourceCurrent)) }
        val where = and(extra + conjuncts.map { condition(it, inner) } + listOfNotNull(later))
        return Collection(source, elementShape, where.takeUnless { it == Always })
    }

    /** Reads the source of one binding of a collection: the source of the records, the shape of the records, and the refinement that the source names. */
    private fun readBindingSource(bindingSource: Expr, sourceScope: Scope): BindingSourceReading = when (bindingSource) {
        is PathExpr ->
            if (bindingSource.segs.isEmpty() && bindingSource.root.first().isUpperCase()) readShapeName(bindingSource.root)
            else when (val pathResult = path(bindingSource, sourceScope)) {
                is PathCollection -> BindingSourceRead(Related(pathResult.from, pathResult.relationship), pathResult.relationship.elementShape, null)
                is PathValue -> BindingSourceFailed("'${bindingSource.root}' is not a collection")
                is PathFail -> BindingSourceFailed(pathResult.why)
            }
        is ShapeForSource -> readShapeFor(bindingSource, sourceScope)
        is WalkExpr -> BindingSourceFailed("walks are not handled yet")
        else -> BindingSourceFailed("collection source not handled")
    }

    /** A binding source that is a bare shape or refinement name: every record of the base shape. */
    private fun readShapeName(name: String): BindingSourceReading {
        if (!known(name)) return BindingSourceFailed("unknown shape '$name'")
        return BindingSourceRead(AllOf(baseOf(name)), baseOf(name), name.takeIf { it in model.refinements })
    }

    /** A binding source `Shape for expr`: the records of the shape that point at the record of `expr` through their one field that can. */
    private fun readShapeFor(bindingSource: ShapeForSource, sourceScope: Scope): BindingSourceReading {
        if (!known(bindingSource.shape)) return BindingSourceFailed("unknown shape '${bindingSource.shape}'")
        val from = value(bindingSource.forExpr, sourceScope)
        val fromShape = shapeOf(from) ?: return BindingSourceFailed("'for' needs a record")
        val matches = singleFieldPointingAt(bindingSource.shape, fromShape)
        if (matches.size != 1) return BindingSourceFailed(
            if (matches.isEmpty()) "no field of ${bindingSource.shape} points at $fromShape" else "several fields of ${bindingSource.shape} point at $fromShape: ${matches.joinToString()}",
        )
        val elementShape = baseOf(bindingSource.shape)
        val refinement = bindingSource.shape.takeIf { it in model.refinements }
        return BindingSourceRead(Related(from, Relationship(elementShape, matches.single(), fromShape, Direction.BACKWARD, false)), elementShape, refinement)
    }

    /**
     * The refinement of [elementShape] that a conjunct of [where] names alone, such as `LateLoan` in `loans where LateLoan and penalty > 10`, or null when no conjunct
     * does. The conjunct still reads as a test that the element is in the refinement.
     */
    private fun refinementNamedIn(where: Expr?, elementShape: String): String? {
        val conjuncts = where?.let { conjunctsOf(it) } ?: return null
        return conjuncts.filterIsInstance<PathExpr>()
            .filter { path -> path.segs.isEmpty() }
            .map { path -> path.root }
            .firstOrNull { name -> name in model.refinements && baseOf(name) == elementShape }
    }

        /** The single base shape of a refinement, or the name itself for a base shape or a union. */
    private fun baseOf(name: String): String = if (name in model.refinements) model.basesOf(name).singleOrNull() ?: name else name

    private fun conjunctsOf(expr: Expr): List<Expr> =
        if (expr is Binary && expr.op == "and") conjunctsOf(expr.left) + conjunctsOf(expr.right) else listOf(expr)

    /** The fields of [shape] that point at a record of [target], not counting derived fields or inverses. */
    private fun singleFieldPointingAt(shape: String, target: String): List<String> {
        val targetBases = model.basesOf(target)
        return members(shape).orEmpty().values.filter { member ->
            val memberShape = member.type.instanceShape()
            member.inverse == null && member.derived == null && member.type !is VType.Coll && memberShape != null && known(memberShape) &&
                (memberShape == target || memberShape in targetBases || model.basesOf(memberShape).intersect(targetBases).isNotEmpty())
        }.map { it.name }
    }

    /** The two sides of an equality as written, read one way round: the side that may be the field, and the other side. */
    private data class SidesOfEquality(val fieldSide: Expr, val otherSide: Expr)

    /** A record in the outer scope, [record], and the backward [relationship] that a filter's correlation with the record stands for. */
    private data class Correlation(val record: Value, val relationship: Relationship)

    /**
     * Reads a conjunct `f == record` where `f` is a bare to-one field of [shape] and `record` is a
     * record in the outer scope. Returns the record and the backward relationship that it stands for.
     */
    private fun correlation(conjunct: Expr, shape: String, outer: Scope, inner: Scope): Correlation? {
        if (conjunct !is Binary || conjunct.op != "==") return null
        for ((fieldSide, otherSide) in listOf(SidesOfEquality(conjunct.left, conjunct.right), SidesOfEquality(conjunct.right, conjunct.left))) {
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
