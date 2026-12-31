package velle.prover.conditions

import velle.VType

/*
 * Negation normal form, and the small constructors that keep And, Or, AtLeast, and AtMost tidy.
 * The resolver uses these functions to read a spec, and the tableau uses `negate` to ask what it
 * means for a condition not to hold.
 */

/**
 * The condition that holds exactly when [condition] does not hold. The negation is pushed inward, so the
 * result has a [Not] only around a part that cannot be negated further: a presence test, a refinement
 * name, an equality that may involve a missing value, a [Defined], a [DerivedHolds], or an
 * unresolved part.
 */
fun negate(condition: Condition): Condition = nnf(condition, true)

internal fun atLeast(count: Long, collection: Collection): Condition = if (count <= 0) Always else AtLeast(count, collection)
internal fun atMost(count: Long, collection: Collection): Condition = if (count < 0) Never else AtMost(count, collection)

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

internal fun normalize(condition: Condition): Condition = nnf(condition, false)

internal fun nnf(condition: Condition, negate: Boolean): Condition = when (condition) {
    Always -> if (negate) Never else Always
    Never -> if (negate) Always else Never
    is Not -> nnf(condition.inner, !negate)
    is And -> if (negate) or(condition.parts.map { nnf(it, true) }) else and(condition.parts.map { nnf(it, false) })
    is Or -> if (negate) and(condition.parts.map { nnf(it, true) }) else or(condition.parts.map { nnf(it, false) })
    is AtLeast -> {
        val collection = normalize(condition.collection)
        if (negate) atMost(condition.count - 1, collection) else AtLeast(condition.count, collection)
    }
    is AtMost -> {
        val collection = normalize(condition.collection)
        if (negate) atLeast(condition.count + 1, collection) else AtMost(condition.count, collection)
    }
    is Compare -> {
        val flat = booleanForm(Compare(condition.op, normalize(condition.left), normalize(condition.right)))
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
    is Present -> if (negate) Not(Present(normalize(condition.value))) else Present(normalize(condition.value))
    is InRefinement -> if (negate) Not(InRefinement(normalize(condition.record), condition.name)) else InRefinement(normalize(condition.record), condition.name)
    is UnresolvedCondition -> if (negate) Not(condition) else condition
    // Expansion runs after resolution, so these never reach the normalizer; they are kept whole.
    is Defined, is DerivedHolds -> if (negate) Not(condition) else condition
}

internal fun CompareOp.isOrdered() = this != CompareOp.EQ && this != CompareOp.NE

internal fun isRequiredBoolean(value: Value) = value is Field && value.type == VType.Bool && !mayBeAbsent(value)
internal fun isBooleanLiteral(value: Value) = value is Literal && value.kind == "boolean"
internal fun Compare.isBooleanForm() = op == CompareOp.EQ && isRequiredBoolean(left) && isBooleanLiteral(right)
internal fun flipped(literal: Literal) = Literal("boolean", (literal.text != "true").toString())

/** Writes a test of a required boolean field against `true` or `false` as `field == literal`. */
internal fun booleanForm(comparison: Compare): Compare {
    if (comparison.op != CompareOp.EQ && comparison.op != CompareOp.NE) return comparison
    val (field, literal) = when {
        isRequiredBoolean(comparison.left) && isBooleanLiteral(comparison.right) -> comparison.left to comparison.right as Literal
        isRequiredBoolean(comparison.right) && isBooleanLiteral(comparison.left) -> comparison.right to comparison.left as Literal
        else -> return comparison
    }
    return Compare(CompareOp.EQ, field, if (comparison.op == CompareOp.EQ) literal else flipped(literal))
}

internal fun normalize(collection: Collection): Collection =
    collection.copy(where = collection.where?.let { nnf(it, false) }?.takeUnless { it == Always })

internal fun normalizeValue(value: Value): Value = normalize(value)

internal fun normalize(value: Value): Value = when (value) {
    is Count -> Count(normalize(value.collection))
    is Sum -> value.copy(collection = normalize(value.collection))
    is Arithmetic -> Arithmetic(value.op, normalize(value.left), normalize(value.right))
    is Call -> value.copy(args = value.args.map { normalize(it) })
    is Field -> value.copy(of = normalize(value.of))
    is DerivedValue -> value
    is Latest -> Latest(normalize(value.collection), value.keys, value.greatest)
    is Conditional -> Conditional(nnf(value.condition, false), normalize(value.then), normalize(value.otherwise), value.fromBuiltin)
    else -> value
}

/** Whether the value can be missing: an optional field, a path through one, or `none`. */
internal fun mayBeAbsent(value: Value): Boolean = when (value) {
    is Field -> value.type is VType.Optional || mayBeAbsent(value.of)
    is Literal -> value.kind == "none"
    is Arithmetic -> mayBeAbsent(value.left) || mayBeAbsent(value.right)
    // The runtime makes a call absent when an argument is absent, and the matched signature may also make the result absent.
    is Call -> value.mayBeAbsentWithArguments || value.args.any { mayBeAbsent(it) }
    is UnresolvedValue -> true
    is DerivedValue -> mayBeAbsent(value.field)
    is Latest -> true
    is Conditional -> mayBeAbsent(value.then) || mayBeAbsent(value.otherwise)
    is RecordValue, is Count, is Sum, Now, Today -> false
}

/**
 * Decides a comparison of two literals, or returns null when the comparison is not decided by the two written values alone.
 * Numbers are compared by value, so `5` and `5.0` are the same. Two texts, and two booleans, are compared for equality only,
 * because the tableau does not read an order of texts. Two durations are compared by length. A `none` is absent, and Velle's
 * logic says that `==` holds between two absent values and fails between an absent and a present one, that `!=` holds exactly
 * when `==` does not, and that an ordered comparison holds only when both sides are present.
 */
internal fun foldLiterals(comparison: Compare): Boolean? {
    val left = comparison.left as? Literal ?: return null
    val right = comparison.right as? Literal ?: return null
    if (left.kind == "none" || right.kind == "none") {
        val same = left.kind == right.kind
        return when (comparison.op) {
            CompareOp.EQ -> same
            CompareOp.NE -> !same
            else -> false
        }
    }
    val numeric = setOf("integer", "decimal")
    val order: Int = when {
        left.kind in numeric && right.kind in numeric ->
            runCatching { java.math.BigDecimal(left.text).compareTo(java.math.BigDecimal(right.text)) }.getOrNull() ?: return null
        left.kind == "duration" && right.kind == "duration" -> {
            val leftSeconds = durationSeconds(left.text) ?: return null
            val rightSeconds = durationSeconds(right.text) ?: return null
            leftSeconds.compareTo(rightSeconds)
        }
        (left.kind == "text" && right.kind == "text") || (left.kind == "boolean" && right.kind == "boolean") ->
            if (comparison.op == CompareOp.EQ || comparison.op == CompareOp.NE) (if (left.text == right.text) 0 else 1) else return null
        else -> return null
    }
    return when (comparison.op) {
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
