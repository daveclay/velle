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
        } catch (e: Exception) {
            UnresolvedCondition(written, "internal error: ${e.message}")
        }
    }

    /** Resolves a predicate over a record of [subjectShape], for callers that hold only an expression. */
    fun resolveExpr(expr: Expr, subjectShape: String): Condition {
        return try {
            normalize(condition(expr, newScope(Subject(subjectShape))))
        } catch (e: Exception) {
            UnresolvedCondition(Printer.expr(expr), "internal error: ${e.message}")
        }
    }

    /**
     * Resolves a value that a rule body writes, such as the right side of an assignment or a field of a creation, with the record the rule
     * is about as `this`. A bare name reads a field of that record. [refinedAs] is the refinement that the rule is about, when the rule is about one.
     */
    fun resolveValueExpr(expr: Expr, subjectShape: String, refinedAs: String? = null): Value {
        return try {
            normalizeValue(value(expr, newScope(Subject(subjectShape), refinedAs)))
        } catch (e: Exception) {
            UnresolvedValue(Printer.expr(expr), "internal error: ${e.message}")
        }
    }

    /** Resolves a derived property's expression, with [shape] as the subject: a condition for a boolean property, otherwise a value. */
    fun resolveDerived(shape: String, expr: Expr, boolean: Boolean): Pair<Value?, Condition?> {
        val scope = newScope(Subject(shape), refinedAs = shape)
        return try {
            if (boolean) null to normalize(condition(expr, scope)) else normalizeValue(value(expr, scope)) to null
        } catch (e: Exception) {
            val why = "internal error: ${e.message}"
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

    private fun unresolved(e: Expr, why: String) = UnresolvedCondition(Printer.expr(e), why)

    private fun condition(e: Expr, scope: Scope): Condition = when (e) {
        is BoolLit -> if (e.value) Always else Never
        is NotExpr -> {
            val inner = e.inner
            if (inner is Binary && inner.op == "in") membership(inner, scope, negated = true)
            else Not(condition(inner, scope))
        }
        is Binary -> when (e.op) {
            "and" -> and(listOf(condition(e.left, scope), condition(e.right, scope)))
            "or" -> or(listOf(condition(e.left, scope), condition(e.right, scope)))
            "in" -> membership(e, scope, negated = false)
            else -> comparison(e, scope)
        }
        is IsExpr -> isCondition(e, scope)
        is ExistsExpr -> {
            val c = if (e.collection != null) existenceCollection(e.collection!!, scope)
            else collection(CollectionExpr(listOf(velle.Binding(ShapeForSource(e.shape!!, e.forExpr!!)))), scope)
            atLeast(1, c)
        }
        is PathExpr -> pathCondition(e, scope)
        // A conditional that is itself a condition: either the condition holds and the then part holds, or the condition does not hold and the else part holds.
        is IfExpr -> {
            val test = condition(e.condition, scope)
            or(listOf(and(listOf(test, condition(e.thenExpr, scope))), and(listOf(Not(test), condition(e.elseExpr, scope)))))
        }
        is FunCall -> callCondition(e, scope)
        else -> unresolved(e, "expression form not handled as a condition")
    }

    /**
     * A call of a function that gives a boolean, used as a condition (`where isValid(code)`). The condition holds when the call gives
     * `true`, so the call is read as `call == true`, and an absent result does not hold. A call with another type, or with an argument
     * that was not resolved, stays unresolved.
     */
    private fun callCondition(e: FunCall, scope: Scope): Condition {
        val call = call(e, scope) as Call
        call.args.filterIsInstance<UnresolvedValue>().firstOrNull()?.let { return unresolved(e, it.why) }
        if (call.type != VType.Bool) return unresolved(e, "a call of a function that does not give a boolean, used as a condition")
        return Compare(CompareOp.EQ, call, Literal("boolean", "true"))
    }

    private fun pathCondition(e: PathExpr, scope: Scope): Condition {
        if (e.segs.isEmpty() && e.root.first().isUpperCase()) {
            return if (e.root in model.refinements || e.root in model.shapes)
                InRefinement(RecordValue(scope.record(scope.current)), e.root)
            else unresolved(e, "unknown name '${e.root}'")
        }
        return when (val r = path(e, scope)) {
            is PathValue -> Compare(CompareOp.EQ, r.value, Literal("boolean", "true"))
            is PathCollection -> unresolved(e, "a collection used as a condition")
            is PathFail -> unresolved(e, r.why)
        }
    }

    /**
     * `x in [a, b]`. The runtime makes the test false whenever `x` is absent, even when the list holds `none`, so the test is read as
     * "`x` is present and `x` equals one of the items that are not the literal `none`". An empty list, or a list of only `none`, gives `Never`.
     * `not (x in [...])` is the negation of that reading, which holds when `x` is absent or differs from every item.
     */
    private fun membership(e: Binary, scope: Scope, negated: Boolean): Condition {
        val list = e.right as? velle.ListLit ?: return unresolved(e, "'in' with something other than a list")
        val left = value(e.left, scope)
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

    private fun comparison(e: Binary, scope: Scope): Condition {
        if (e.op in TEXT_TESTS) return textTest(e, scope)
        val op = CompareOp.of(e.op) ?: return unresolved(e, "operator '${e.op}' is not handled")
        val joinedLeft = joinedBesideText(e.left, e.right, scope)
        val joinedRight = joinedBesideText(e.right, e.left, scope)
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
    private fun textTest(e: Binary, scope: Scope): Condition {
        // A literal with pieces beside `matches` is a pattern whose text pieces are characters. Beside `like` the literal stays unresolved.
        // Beside the other tests, the literal is the joined text.
        val patternOperand = e.op == "matches" || e.op == "like"
        val left = if (e.left is Interpolation) joined(e.left as Interpolation, scope)
        else (if (e.op == "contains") valuesField(e.left, scope) else null) ?: value(e.left, scope)
        val right = when {
            e.right is Interpolation && e.op == "matches" -> joined(e.right as Interpolation, scope, PATTERN_NAME)
            e.right is Interpolation && !patternOperand -> joined(e.right as Interpolation, scope)
            else -> value(e.right, scope)
        }
        (listOf(left, right).firstOrNull { it is UnresolvedValue } as? UnresolvedValue)?.let { return unresolved(e, "operator '${e.op}' on a part that is not resolved: ${it.why}") }
        return Compare(CompareOp.EQ, Call("operator ${e.op}", listOf(left, right), VType.Bool, false), Literal("boolean", "true"))
    }

    /**
     * A text written with pieces, such as `"${prefix}-1"`, as one text value: a call that holds the runs (text literals) and the pieces in order.
     * The runtime makes the text absent when any piece is absent, and otherwise puts the pieces together, which is how a call reads its arguments.
     * Returns an unresolved value when a piece is not resolved.
     */
    private fun joined(e: Interpolation, scope: Scope, name: String = JOIN_NAME): Value {
        val parts = e.parts.map { part ->
            when (part) {
                is TextRun -> Literal("text", part.text)
                is TextPiece -> value(part.expr, scope)
            }
        }
        parts.firstOrNull { it is UnresolvedValue }?.let { return it }
        return Call(name, parts, VType.Text, false)
    }

    /**
     * The value of [e] beside [other] in a comparison. A literal with pieces is read as a joined text only when the other side is a text, because
     * a literal with pieces beside a value of a declared type (a `Regex`) is read as a pattern by the runtime.
     */
    private fun joinedBesideText(e: Expr, other: Expr, scope: Scope): Value {
        if (e !is Interpolation) return value(e, scope)
        val otherType = if (other is Interpolation) VType.Text else typeOf(value(other, scope))?.let { if (it is VType.Optional) it.inner else it }
        return if (otherType == VType.Text) joined(e, scope) else value(e, scope)
    }

    /** The field that [e] names when the field is a `many` of plain texts, or null. */
    private fun valuesField(e: Expr, scope: Scope): Field? =
        ((e as? PathExpr)?.let { path(it, scope, allowValues = true) } as? PathValue)?.value?.let { it as? Field }?.takeIf { it.type is VType.CollS }

    private fun Value.isInteger() = this is Literal && kind == "integer" && text.toLongOrNull() != null

    private fun countCompare(op: CompareOp, c: Collection, k: Long): Condition = when (op) {
        CompareOp.GT -> atLeast(k + 1, c)
        CompareOp.GE -> atLeast(k, c)
        CompareOp.LT -> atMost(k - 1, c)
        CompareOp.LE -> atMost(k, c)
        CompareOp.EQ -> if (k == 0L) atMost(0, c) else and(listOf(atLeast(k, c), atMost(k, c)))
        CompareOp.NE -> if (k == 0L) atLeast(1, c) else or(listOf(atMost(k - 1, c), atLeast(k + 1, c)))
    }

    /**
     * `x is held`: some record of a kept shape points at `x` through a required `one` link (Reference §6, "A required reference holds its
     * target"). The test becomes an existence test over the records that point at `x`, one for each field that holds `x`.
     */
    private fun held(e: IsExpr, scope: Scope): Condition {
        val subject = value(e.subject, scope)
        if (subject is UnresolvedValue) return unresolved(e, subject.why)
        // Velle's runtime reads `is held` on a value that is not a record, such as a text, as false, because no record points at a value.
        val shape = shapeOf(subject) ?: return if (typeOf(subject) != null) Never else unresolved(e, "'is held' on something that is not a record")
        val holders = model.holdingFields(shape)
        val parts = holders.map { h ->
            atLeast(1, Collection(Related(subject, Relationship(h.shape, h.field, shape, Direction.BACKWARD, false)), h.shape, null))
        }
        return or(parts)
    }

    private fun isCondition(e: IsExpr, scope: Scope): Condition = when (e.kind) {
        "none" -> Not(Present(value(e.subject, scope)))
        "some" -> Present(value(e.subject, scope))
        "refinement" -> InRefinement(value(e.subject, scope), e.refinement ?: "?")
        "held" -> if (readHeld) held(e, scope) else unresolved(e, "'is held' is not read unless the resolver is asked to read it")
        "empty", "notEmpty" -> {
            val subject = e.subject
            val ce = when (subject) {
                is SetExpr -> subject.collection
                is PathExpr -> CollectionExpr(listOf(velle.Binding(subject)))
                else -> null
            }
            val isValue = subject is PathExpr && path(subject, scope) is PathValue
            val subjectValue = if (subject is PathExpr && isValue) (path(subject, scope) as PathValue).value else null
            val subjectType = subjectValue?.let { typeOf(it) }?.let { if (it is VType.Optional) it.inner else it }
            val values = valuesField(subject, scope)
            when {
                // A `many` of plain texts is empty when it holds no word. The tableau reads the one test as an unknown that it knows the facts of.
                values != null -> {
                    val empty = Compare(CompareOp.EQ, Call(EMPTY_NAME, listOf(values), VType.Bool, false), Literal("boolean", "true"))
                    if (e.kind == "empty") empty else Not(empty)
                }
                // The runtime reads `x is empty` on a text as true when the text is absent or holds nothing but whitespace.
                subjectValue != null && subjectType == VType.Text -> {
                    val blank = Compare(CompareOp.EQ, Call(BLANK_NAME, listOf(subjectValue), VType.Bool, false), Literal("boolean", "true"))
                    // A text that cannot be absent needs no case for absence.
                    val canBeAbsent = mayBeAbsent(subjectValue)
                    when {
                        e.kind == "empty" -> if (canBeAbsent) or(listOf(Not(Present(subjectValue)), blank)) else blank
                        else -> if (canBeAbsent) and(listOf(Present(subjectValue), Not(blank))) else Not(blank)
                    }
                }
                ce == null || isValue -> unresolved(e, "emptiness of something that is not a collection of records")
                e.kind == "empty" -> atMost(0, existenceCollection(ce, scope))
                else -> atLeast(1, existenceCollection(ce, scope))
            }
        }
        else -> unresolved(e, "'is ${e.kind}' is not handled")
    }

    // ── Values ──────────────────────────────────────────────────────────────

    private fun unresolvedValue(e: Expr, why: String) = UnresolvedValue(Printer.expr(e), why)

    private fun value(e: Expr, scope: Scope): Value = when (e) {
        is IntLit -> Literal("integer", e.value.toString())
        is DecLit -> Literal("decimal", e.text)
        is TextLit -> Literal("text", e.value)
        is BoolLit -> Literal("boolean", e.value.toString())
        NoneLit -> Literal("none", "none")
        EmptyLit -> Literal("empty", "empty")
        is DurationLit -> Literal("duration", "${e.amount} ${e.unit}")
        NowLit -> Now
        TodayLit -> Today
        is UnaryMinus -> when (val inner = value(e.inner, scope)) {
            is Literal -> if (inner.kind == "integer" || inner.kind == "decimal") Literal(inner.kind, "-" + inner.text) else Arithmetic("-", Literal("integer", "0"), inner)
            else -> Arithmetic("-", Literal("integer", "0"), inner)
        }
        is Binary ->
            if (e.op in setOf("+", "-", "*", "/", "%")) Arithmetic(e.op, value(e.left, scope), value(e.right, scope))
            else unresolvedValue(e, "operator '${e.op}' in value position")
        is FunCall -> call(e, scope)
        is IfExpr -> Conditional(condition(e.condition, scope), value(e.thenExpr, scope), value(e.elseExpr, scope))
        is Access -> access(e, scope)
        // `(Shape for expr)` reads the one record of the shape that points at the record. The reader may assume only that the value is a member of the collection of such records.
        is SingularFor -> {
            val c = collection(CollectionExpr(listOf(velle.Binding(ShapeForSource(e.shape, e.forExpr)))), scope)
            val source = c.source
            if (source is UnresolvedSource) UnresolvedValue(Printer.expr(e), source.why) else Latest(c, emptyList(), true)
        }
        is AggCall -> when (e.name) {
            "count" -> Count(collection(e.collection, scope))
            "sum" -> collection(e.collection, scope).let { c ->
                val type = e.field?.let { f -> members(c.elementShape)?.get(f)?.type }
                Sum(c, e.field, type?.let { moneyType(it) })
            }
            "latest", "first" -> selection(e, scope)
            else -> unresolvedValue(e, "'${e.name}' is not handled yet")
        }
        is PathExpr -> when {
            e.segs.isEmpty() && e.root.first().isUpperCase() -> unresolvedValue(e, "a shape name in value position")
            else -> when (val r = path(e, scope)) {
                is PathValue -> r.value
                is PathCollection -> unresolvedValue(e, "a collection in value position")
                is PathFail -> unresolvedValue(e, r.why)
            }
        }
        else -> unresolvedValue(e, "expression form not handled as a value")
    }

    /**
     * A call of a function. The model's function resolver picks the signature that fits the types of the arguments, and the
     * signature gives the type of the result. When the function is unknown, or no signature fits, the call keeps a null type.
     */
    private fun call(e: FunCall, scope: Scope): Value {
        val args = e.args.map { value(it, scope) }
        val function = model.functionScope[e.name] ?: return Call(e.name, args, null, false)
        val resolverArgs = e.args.indices.map { FunctionResolver.Arg(typeOf(args[it]), FunctionResolver.isConstant(e.args[it])) }
        val outcome = model.functionResolver.resolve(function, Printer.expr(e), resolverArgs) { Printer.expr(e.args[it]) }
        val ok = outcome as? FunctionResolver.Outcome.Ok ?: return Call(e.name, args, null, false)
        val result = (ok.result as? VType.Optional)?.inner ?: ok.result
        if (function is EnumReader && args.size == 1 && args.single() !is UnresolvedValue) return wordReading(function, args.single())
        return Call(e.name, args, result.takeIf { it != VType.Unknown }, ok.signature.optionalResult)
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
    private fun typeOf(v: Value): VType? = when (v) {
        is Field -> v.type
        is Literal -> when (v.kind) {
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
        is DerivedValue -> v.field.type
        is Call -> v.type?.let { if (v.mayBeAbsentWithArguments) VType.Optional(it) else it }
        is Arithmetic -> arithmeticTypeOf(v)
        else -> null
    }

    /** The type of arithmetic on two values whose types are clear: numbers give a decimal, and dates and durations follow Velle's rules. */
    private fun arithmeticTypeOf(v: Arithmetic): VType? {
        val leftRead = typeOf(v.left)
        val rightRead = typeOf(v.right)
        val left = (leftRead as? VType.Optional)?.inner ?: leftRead
        val right = (rightRead as? VType.Optional)?.inner ?: rightRead
        val plusOrMinus = v.op == "+" || v.op == "-"
        val result = when {
            left is VType.Num && right is VType.Num -> VType.Num("decimal")
            plusOrMinus && (left == VType.DateT || left == VType.DateTimeT) && right == VType.DurationT -> left
            plusOrMinus && left == VType.DurationT && right == VType.DurationT -> VType.DurationT
            v.op == "-" && left == VType.DateT && right == VType.DateT -> VType.DurationT
            v.op == "-" && left == VType.DateTimeT && right == VType.DateTimeT -> VType.DurationT
            v.op == "-" && left == VType.TimeT && right == VType.TimeT -> VType.DurationT
            else -> null
        } ?: return null
        return if (leftRead is VType.Optional || rightRead is VType.Optional) VType.Optional(result) else result
    }

    /** `latest(...)` or `first(...)`: the record of the collection with the greatest or the least ordering keys. */
    private fun selection(e: AggCall, scope: Scope): Value {
        val c = collection(e.collection, scope)
        if (c.source is UnresolvedSource) return UnresolvedValue(Printer.expr(e), (c.source as UnresolvedSource).why)
        return Latest(c, e.orderBy, e.name == "latest")
    }

    /** A field read after a value that stands for a record, such as `latest(...).outcome`. */
    private fun access(e: Access, scope: Scope): Value {
        val base = value(e.target, scope)
        if (base is UnresolvedValue) return base
        var cur: Value = base
        for ((i, seg) in e.segs.withIndex()) {
            val shape = shapeOf(cur) ?: return unresolvedValue(e, "'${seg.name}' is read from something that is not a record")
            val info = members(shape)?.get(seg.name) ?: return unresolvedValue(e, "'$shape' has no member '${seg.name}'")
            if (relationshipOf(shape, info) != null || info.type is VType.Coll || info.type is VType.CollS) {
                return unresolvedValue(e, "the path continues into the collection '${seg.name}'")
            }
            cur = Field(cur, info.owner, seg.name, info.type, info.derived != null)
        }
        return cur
    }

    // ── Paths ───────────────────────────────────────────────────────────────

    private fun shapeOf(v: Value): String? = when (v) {
        is RecordValue -> v.record.shape
        is Field -> v.type.instanceShape()
        is Latest -> v.collection.elementShape
        else -> null
    }

    private fun members(shape: String): Map<String, MemberInfo>? =
        if (known(shape)) model.membersOf(shape) else null

    private fun path(p: PathExpr, scope: Scope, allowValues: Boolean = false): PathResult {
        val baseAnchor: Anchor
        val names: List<String>
        when {
            p.root == "this" -> { baseAnchor = scope.subjectAnchor; names = p.segs.map { it.name } }
            p.root in scope.aliases -> { baseAnchor = scope.aliases.getValue(p.root); names = p.segs.map { it.name } }
            p.root.first().isUpperCase() -> return PathFail("'${p.root}' is a shape name, not a record")
            else -> { baseAnchor = scope.current; names = listOf(p.root) + p.segs.map { it.name } }
        }
        val base: Value = RecordValue(scope.record(baseAnchor))
        if (names.isEmpty()) return PathValue(base)
        var cur: Value = base
        for ((i, name) in names.withIndex()) {
            val shape = shapeOf(cur) ?: return PathFail("'$name' is read from something that is not a record")
            val refinedShape = if (i == 0) scope.refined[baseAnchor] else null
            val info = refinedShape?.let { members(it)?.get(name) } ?: members(shape)?.get(name) ?: return PathFail("'$shape' has no member '$name'")
            val last = i == names.lastIndex
            val rel = relationshipOf(shape, info)
            if (rel != null) {
                return if (last) PathCollection(cur, rel) else PathFail("the path continues past the collection '$name'")
            }
            if (info.type is VType.CollS) {
                // A `many` of plain texts may end a path that asks whether the collection is empty or holds a word.
                if (!(allowValues && last && info.derived == null && (info.type as VType.CollS).name == "text")) return PathFail("'$name' is a collection of values, not of records")
            }
            cur = Field(cur, info.owner, name, info.type, info.derived != null)
        }
        return PathValue(cur)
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
    private fun existenceCollection(c: CollectionExpr, scope: Scope): Collection = nested(c, scope, scope.current)

    private fun nested(c: CollectionExpr, scope: Scope, sourceCurrent: Anchor): Collection {
        if (c.bindings.size <= 1) return collection(c, scope, sourceCurrent)
        val first = CollectionExpr(listOf(c.bindings.first()), null)
        val head = collection(first, scope, sourceCurrent, rest = c.copy(bindings = c.bindings.drop(1)))
        return head
    }

    private fun collection(c: CollectionExpr, scope: Scope, sourceCurrent: Anchor = scope.current, rest: CollectionExpr? = null): Collection {
        val written = Printer.expr(SetExpr(c))
        val sourceScope = if (sourceCurrent == scope.current) scope else scope.copy(current = sourceCurrent)
        val binding = c.bindings.singleOrNull() ?: return unresolvedCollection(written, "several bindings in one collection: a count or a sum over pairs is not read")
        var source: Source
        val elementShape: String
        var sourceRefinement: String? = null
        when (val s = binding.source) {
            is PathExpr ->
                if (s.segs.isEmpty() && s.root.first().isUpperCase()) {
                    if (!known(s.root)) return unresolvedCollection(written, "unknown shape '${s.root}'")
                    source = AllOf(baseOf(s.root)); elementShape = baseOf(s.root); sourceRefinement = s.root.takeIf { it in model.refinements }
                } else when (val r = path(s, sourceScope)) {
                    is PathCollection -> { source = Related(r.from, r.relationship); elementShape = r.relationship.elementShape }
                    is PathValue -> return unresolvedCollection(written, "'${s.root}' is not a collection")
                    is PathFail -> return unresolvedCollection(written, r.why)
                }
            is ShapeForSource -> {
                if (!known(s.shape)) return unresolvedCollection(written, "unknown shape '${s.shape}'")
                val from = value(s.forExpr, sourceScope)
                val fromShape = shapeOf(from) ?: return unresolvedCollection(written, "'for' needs a record")
                val matches = singleFieldPointingAt(s.shape, fromShape)
                if (matches.size != 1) return unresolvedCollection(
                    written,
                    if (matches.isEmpty()) "no field of ${s.shape} points at $fromShape" else "several fields of ${s.shape} point at $fromShape: ${matches.joinToString()}",
                )
                elementShape = baseOf(s.shape)
                sourceRefinement = s.shape.takeIf { it in model.refinements }
                source = Related(from, Relationship(elementShape, matches.single(), fromShape, Direction.BACKWARD, false))
            }
            is WalkExpr -> return unresolvedCollection(written, "walks are not handled yet")
            else -> return unresolvedCollection(written, "collection source not handled")
        }

        // A filter that names a refinement of the element's shape as one of its conjuncts reads the refinement's own properties on the element, as Velle's validator does.
        // The conjunct itself still reads as the test that the element is in the refinement, so the refinement adds no test of its own.
        val readAs = sourceRefinement ?: refinementNamedIn(c.where, elementShape)
        // Inside the where, one more collection encloses the place being read, and that collection binds the element.
        val element = Anchor(scope.depth + 1, elementShape)
        val inner = scope.copy(
            depth = scope.depth + 1,
            current = element,
            refined = readAs?.let { scope.refined + (element to it) } ?: scope.refined,
            aliases = binding.alias?.let { scope.aliases + (it to element) } ?: scope.aliases,
        )
        var conjuncts = c.where?.let { conjunctsOf(it) } ?: emptyList()
        val extra = mutableListOf<Condition>()
        val allOf = source as? AllOf
        if (allOf != null) {
            val base = allOf.shape
            for ((i, conjunct) in conjuncts.withIndex()) {
                val correlated = correlation(conjunct, base, scope, inner) ?: continue
                source = Related(correlated.first, correlated.second)
                conjuncts = conjuncts.filterIndexed { j, _ -> j != i }
                break
            }
        }
        sourceRefinement?.let { extra.add(InRefinement(RecordValue(inner.record(element)), it)) }
        val later = rest?.let { atLeast(1, nested(it, inner, sourceCurrent)) }
        val where = and(extra + conjuncts.map { condition(it, inner) } + listOfNotNull(later))
        return Collection(source, elementShape, where.takeUnless { it == Always })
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

    private fun conjunctsOf(e: Expr): List<Expr> =
        if (e is Binary && e.op == "and") conjunctsOf(e.left) + conjunctsOf(e.right) else listOf(e)

    /** The fields of [shape] that point at a record of [target], not counting derived fields or inverses. */
    private fun singleFieldPointingAt(shape: String, target: String): List<String> {
        val targetBases = model.basesOf(target)
        return members(shape).orEmpty().values.filter { m ->
            val t = m.type.instanceShape()
            m.inverse == null && m.derived == null && m.type !is VType.Coll && t != null && known(t) &&
                (t == target || t in targetBases || model.basesOf(t).intersect(targetBases).isNotEmpty())
        }.map { it.name }
    }

    /**
     * Reads a conjunct `f == record` where `f` is a bare to-one field of [shape] and `record` is a
     * record in the outer scope. Returns the record and the backward relationship that it stands for.
     */
    private fun correlation(conjunct: Expr, shape: String, outer: Scope, inner: Scope): Pair<Value, Relationship>? {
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
            return other to Relationship(shape, name, target, Direction.BACKWARD, false)
        }
        return null
    }
}
