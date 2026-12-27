package conditionsolver.conditions

import velle.VType

/*
 * Negation normal form, and the small constructors that keep And, Or, AtLeast, and AtMost tidy.
 * The resolver uses these functions to read a spec, and the tableau uses `negate` to ask what it
 * means for a condition not to hold.
 */

/**
 * The condition that holds exactly when [c] does not hold. The negation is pushed inward, so the
 * result has a [Not] only around a part that cannot be negated further: a presence test, a refinement
 * name, an equality that may involve a missing value, a [Defined], a [DerivedHolds], or an
 * unresolved part.
 */
fun negate(c: Condition): Condition = nnf(c, true)

internal fun atLeast(n: Long, c: Collection): Condition = if (n <= 0) Always else AtLeast(n, c)
internal fun atMost(n: Long, c: Collection): Condition = if (n < 0) Never else AtMost(n, c)

// ── Smart constructors ──────────────────────────────────────────────────

internal fun and(parts: List<Condition>): Condition {
    val flat = parts.flatMap { if (it is And) it.parts else listOf(it) }.filter { it != Always }
    return when {
        flat.any { it == Never } -> Never
        flat.isEmpty() -> Always
        flat.size == 1 -> flat.single()
        else -> And(flat)
    }
}

internal fun or(parts: List<Condition>): Condition {
    val flat = parts.flatMap { if (it is Or) it.parts else listOf(it) }.filter { it != Never }
    return when {
        flat.any { it == Always } -> Always
        flat.isEmpty() -> Never
        flat.size == 1 -> flat.single()
        else -> Or(flat)
    }
}

// ── Negation normal form ────────────────────────────────────────────────

internal fun normalize(c: Condition): Condition = nnf(c, false)

internal fun nnf(c: Condition, negate: Boolean): Condition = when (c) {
    Always -> if (negate) Never else Always
    Never -> if (negate) Always else Never
    is Not -> nnf(c.inner, !negate)
    is And -> if (negate) or(c.parts.map { nnf(it, true) }) else and(c.parts.map { nnf(it, false) })
    is Or -> if (negate) and(c.parts.map { nnf(it, true) }) else or(c.parts.map { nnf(it, false) })
    is AtLeast -> {
        val coll = normalize(c.collection)
        if (negate) atMost(c.n - 1, coll) else AtLeast(c.n, coll)
    }
    is AtMost -> {
        val coll = normalize(c.collection)
        if (negate) atLeast(c.n + 1, coll) else AtMost(c.n, coll)
    }
    is Compare -> {
        val flat = booleanForm(Compare(c.op, normalize(c.left), normalize(c.right)))
        val folded = foldLiterals(flat)
        when {
            // A comparison of two written values has the same answer in every state, so the answer replaces the comparison.
            folded != null -> if (folded != negate) Always else Never
            flat.isBooleanForm() -> if (negate) Compare(CompareOp.EQ, flat.left, flipped(flat.right as Literal)) else flat
            !negate -> flat
            !mayBeAbsent(flat.left) && !mayBeAbsent(flat.right) -> flat.copy(op = flat.op.negated())
            // An ordered comparison with an absent side is false, so its negation holds when a side is absent or the opposite comparison holds.
            flat.op.isOrdered() -> or(
                listOfNotNull(
                    flat.left.takeIf { mayBeAbsent(it) }?.let { Not(Present(it)) },
                    flat.right.takeIf { mayBeAbsent(it) }?.let { Not(Present(it)) },
                    flat.copy(op = flat.op.negated()),
                ),
            )
            // `==` and `!=` already hold in the negated form on a mix of absent and present values (two absent values are equal), so the Not stays.
            else -> Not(flat)
        }
    }
    is Present -> if (negate) Not(Present(normalize(c.value))) else Present(normalize(c.value))
    is InRefinement -> if (negate) Not(InRefinement(normalize(c.record), c.name)) else InRefinement(normalize(c.record), c.name)
    is UnresolvedCondition -> if (negate) Not(c) else c
    // Expansion runs after resolution, so these never reach the normalizer; they are kept whole.
    is Defined, is DerivedHolds -> if (negate) Not(c) else c
}

internal fun CompareOp.isOrdered() = this != CompareOp.EQ && this != CompareOp.NE

internal fun isRequiredBoolean(v: Value) = v is Field && v.type == VType.Bool && !mayBeAbsent(v)
internal fun isBooleanLiteral(v: Value) = v is Literal && v.kind == "boolean"
internal fun Compare.isBooleanForm() = op == CompareOp.EQ && isRequiredBoolean(left) && isBooleanLiteral(right)
internal fun flipped(l: Literal) = Literal("boolean", (l.text != "true").toString())

/** Writes a test of a required boolean field against `true` or `false` as `field == literal`. */
internal fun booleanForm(c: Compare): Compare {
    if (c.op != CompareOp.EQ && c.op != CompareOp.NE) return c
    val (field, lit) = when {
        isRequiredBoolean(c.left) && isBooleanLiteral(c.right) -> c.left to c.right as Literal
        isRequiredBoolean(c.right) && isBooleanLiteral(c.left) -> c.right to c.left as Literal
        else -> return c
    }
    return Compare(CompareOp.EQ, field, if (c.op == CompareOp.EQ) lit else flipped(lit))
}

internal fun normalize(c: Collection): Collection =
    c.copy(where = c.where?.let { nnf(it, false) }?.takeUnless { it == Always })

internal fun normalizeValue(v: Value): Value = normalize(v)

internal fun normalize(v: Value): Value = when (v) {
    is Count -> Count(normalize(v.collection))
    is Sum -> v.copy(collection = normalize(v.collection))
    is Arithmetic -> Arithmetic(v.op, normalize(v.left), normalize(v.right))
    is Call -> v.copy(args = v.args.map { normalize(it) })
    is Field -> v.copy(of = normalize(v.of))
    is DerivedValue -> v
    is Latest -> Latest(normalize(v.collection), v.keys, v.greatest)
    is Conditional -> Conditional(nnf(v.condition, false), normalize(v.then), normalize(v.otherwise), v.fromBuiltin)
    else -> v
}

/** Whether the value can be missing: an optional field, a path through one, or `none`. */
internal fun mayBeAbsent(v: Value): Boolean = when (v) {
    is Field -> v.type is VType.Optional || mayBeAbsent(v.of)
    is Literal -> v.kind == "none"
    is Arithmetic -> mayBeAbsent(v.left) || mayBeAbsent(v.right)
    // The runtime makes a call absent when an argument is absent, and the matched signature may also make the result absent.
    is Call -> v.mayBeAbsentWithArguments || v.args.any { mayBeAbsent(it) }
    is UnresolvedValue -> true
    is DerivedValue -> mayBeAbsent(v.field)
    is Latest -> true
    is Conditional -> mayBeAbsent(v.then) || mayBeAbsent(v.otherwise)
    is RecordValue, is Count, is Sum, Now, Today -> false
}

/**
 * Decides a comparison of two literals, or returns null when the comparison is not decided by the two written values alone.
 * Numbers are compared by value, so `5` and `5.0` are the same. Two texts, and two booleans, are compared for equality only,
 * because the tableau does not read an order of texts. Two durations are compared by length. A `none` is absent, and Velle's
 * logic says that `==` holds between two absent values and fails between an absent and a present one, that `!=` holds exactly
 * when `==` does not, and that an ordered comparison holds only when both sides are present.
 */
internal fun foldLiterals(c: Compare): Boolean? {
    val l = c.left as? Literal ?: return null
    val r = c.right as? Literal ?: return null
    if (l.kind == "none" || r.kind == "none") {
        val same = l.kind == r.kind
        return when (c.op) {
            CompareOp.EQ -> same
            CompareOp.NE -> !same
            else -> false
        }
    }
    val numeric = setOf("integer", "decimal")
    val order: Int = when {
        l.kind in numeric && r.kind in numeric ->
            runCatching { java.math.BigDecimal(l.text).compareTo(java.math.BigDecimal(r.text)) }.getOrNull() ?: return null
        l.kind == "duration" && r.kind == "duration" -> {
            val a = durationSeconds(l.text) ?: return null
            val b = durationSeconds(r.text) ?: return null
            a.compareTo(b)
        }
        (l.kind == "text" && r.kind == "text") || (l.kind == "boolean" && r.kind == "boolean") ->
            if (c.op == CompareOp.EQ || c.op == CompareOp.NE) (if (l.text == r.text) 0 else 1) else return null
        else -> return null
    }
    return when (c.op) {
        CompareOp.EQ -> order == 0
        CompareOp.NE -> order != 0
        CompareOp.LT -> order < 0
        CompareOp.LE -> order <= 0
        CompareOp.GT -> order > 0
        CompareOp.GE -> order >= 0
    }
}

private fun durationSeconds(text: String): java.math.BigDecimal? {
    val parts = text.split(" ")
    if (parts.size != 2) return null
    val unit = when (parts[1]) {
        "seconds" -> 1L; "minutes" -> 60L; "hours" -> 3600L; "days" -> 86400L; "weeks" -> 604800L
        else -> return null
    }
    return runCatching { java.math.BigDecimal(parts[0]).multiply(java.math.BigDecimal(unit)) }.getOrNull()
}
