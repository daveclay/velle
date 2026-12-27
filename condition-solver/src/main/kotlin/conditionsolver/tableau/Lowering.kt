package conditionsolver.tableau

import conditionsolver.conditions.Always
import conditionsolver.conditions.Arithmetic
import conditionsolver.conditions.Call
import conditionsolver.conditions.Compare
import conditionsolver.conditions.CompareOp
import conditionsolver.conditions.Condition
import conditionsolver.conditions.Conditional
import conditionsolver.conditions.DerivedValue
import conditionsolver.conditions.Literal
import conditionsolver.conditions.Never
import conditionsolver.conditions.Not
import conditionsolver.conditions.Present
import conditionsolver.conditions.RecordValue
import conditionsolver.conditions.Rewriter
import conditionsolver.conditions.Value
import conditionsolver.conditions.mayBeAbsent
import conditionsolver.conditions.negate

/**
 * Splits every comparison that reads a conditional value (`if c then a else b`) into two cases, so that the rest of the tableau never
 * sees a conditional value. A comparison `x < (if c then a else b)` becomes `(c and x < a) or (not c and x < b)`. The same split applies when
 * the conditional sits inside arithmetic, inside a derived value, or behind a field, because the split happens at the comparison that
 * reads the value, and the conditional is replaced wherever the conditional appears in that comparison.
 *
 * The split is a rewriting of the whole comparison and is exact even when `a`, `b`, or `x` may be absent, because each case holds a
 * comparison of its own, and a comparison on an absent value is decided by the ordinary rules. A comparison under `not` is split first and
 * negated afterwards, so `not (x < if c then a else b)` is the negation of the split form, which is right for absent values.
 *
 * Before the split, a call of Velle's `abs`, `max`, or `min` over ordered values is written as a conditional value, so that the comparison
 * that reads the call is exact instead of reading one unknown. The rewrite is right because no spec can give its own function the name of
 * a builtin: Velle reports error E1 for a registered function, and for a `uses ... as` line, that takes a builtin function name.
 *
 * - `abs(x)` is `if x >= 0 then x else if x < 0 then 0 - x else none`.
 * - `max(a, b)` is `if a >= b then a else if b > a then b else none`, and `min(a, b)` is `if a <= b then a else if b < a then b else none`.
 *   The first value wins a tie, as in Velle. A call of three or more values is folded from the left: `max(a, b, c)` is `max(max(a, b), c)`.
 *
 * The last arm, `none`, keeps the rule of the runtime that a call is absent when any argument is absent. When every argument is certainly
 * present, the arm is left out, so that no branch reads `none`. A comparison that reads `none` in a branch is then decided at once: an ordered
 * comparison with an absent side is false, and `== none` and `!= none` are tests of presence. Arithmetic over an absent value is absent.
 *
 * A call of `max` or `min` over one `many` of values, a call over texts (which the tableau does not order), and a call whose types the
 * resolver could not work out stay as calls, and each is one unknown value.
 */
internal object Lowering {
    fun lower(c: Condition): Condition = Lower().condition(c)
}

private class Lower : Rewriter() {
    override fun condition(c: Condition): Condition = when {
        c is Compare || c is Present -> atom(c)
        c is Not && (c.inner is Compare || c.inner is Present) -> {
            val lowered = atom(c.inner)
            if (lowered == c.inner) c else negate(lowered)
        }
        else -> super.condition(c)
    }

    override fun value(v: Value): Value {
        val r = super.value(v)
        return if (r is Call) extremeAsConditional(r) ?: r else r
    }

    /** The atom with the conditionals that it reads split into cases. The `where` of collections inside the atom is lowered at the depth where it is read. */
    private fun atom(c: Condition): Condition {
        val rebuilt = super.condition(c)
        val finder = Finder()
        finder.condition(rebuilt)
        val found = finder.first ?: return foldAbsent(rebuilt)
        val test = condition(found.condition)
        val whenTrue = atom(Replacer(found, found.then).condition(rebuilt))
        val whenFalse = atom(Replacer(found, found.otherwise).condition(rebuilt))
        val split = conditionsolver.conditions.or(
            listOf(
                conditionsolver.conditions.and(listOf(test, whenTrue)),
                conditionsolver.conditions.and(listOf(negate(test), whenFalse)),
            ),
        )
        // The search lists the cases of a choice that the author wrote. A choice made from the definition of a built-in function is not one of them.
        return if (found.fromBuiltin && split is conditionsolver.conditions.Or) split.copy(fromBuiltin = true) else split
    }

    /** The first conditional value that the atom reads outside every nested collection. */
    private class Finder : Rewriter() {
        var first: Conditional? = null
            private set

        override fun value(v: Value): Value {
            if (first == null && depth == 0 && v is Conditional) first = v
            return super.value(v)
        }
    }

    private class Replacer(private val target: Conditional, private val by: Value) : Rewriter() {
        override fun value(v: Value): Value = if (depth == 0 && v == target) by else super.value(v)
    }

    /** The conditional value that [call] stands for when the call is `abs`, `max`, or `min` over ordered values, and null for any other call. */
    private fun extremeAsConditional(call: Call): Value? {
        val kind = call.type?.let { kindOf(it) } ?: return null
        if (call.name == "abs" && call.args.size == 1 && (kind == Kind.NUM || kind == Kind.DURATION)) {
            val x = call.args.single()
            val zero = if (kind == Kind.DURATION) Literal("duration", "0 days") else Literal("integer", "0")
            return pick(listOf(x), Compare(CompareOp.GE, x, zero), x, Compare(CompareOp.LT, x, zero), Arithmetic("-", zero, x))
        }
        if ((call.name != "max" && call.name != "min") || call.args.size < 2) return null
        val first = if (call.name == "max") CompareOp.GE else CompareOp.LE
        val second = if (call.name == "max") CompareOp.GT else CompareOp.LT
        return call.args.reduce { a, b -> pick(listOf(a, b), Compare(first, a, b), a, Compare(second, b, a), b) }
    }

    /** `if firstTest then first else if secondTest then second else none`, without the `none` arm when no argument can be absent. */
    private fun pick(arguments: List<Value>, firstTest: Condition, first: Value, secondTest: Condition, second: Value): Value =
        if (arguments.none { mayBeAbsent(it) }) Conditional(firstTest, first, second, fromBuiltin = true)
        else Conditional(firstTest, first, Conditional(secondTest, second, Literal("none", "none"), fromBuiltin = true), fromBuiltin = true)

    /** Whether the value is the literal `none`, or arithmetic over such a value, which the condition solver reads as absent. */
    private fun isAbsent(v: Value): Boolean = (v is Literal && v.kind == "none") || (v is Arithmetic && (isAbsent(v.left) || isAbsent(v.right)))

    /** Decides a test that reads an absent value written in the spec. The conditionals of the test have been split already. */
    private fun foldAbsent(c: Condition): Condition {
        // A derived value is present exactly when its definition is, so the test reads the definition, which the tableau can reason about.
        // The definition can be the literal `none` once the split has chosen the `none` arm of a conditional, so the test is folded again.
        // A record that the question names (the subject, an element, a second record) always exists, so the record is present.
        if (c is Present) return when {
            isAbsent(c.value) -> Never
            c.value is RecordValue -> Always
            c.value is DerivedValue -> foldAbsent(Present(plainValue(c.value)))
            else -> c
        }
        if (c !is Compare) return c
        val leftAbsent = isAbsent(c.left)
        val rightAbsent = isAbsent(c.right)
        if (!leftAbsent && !rightAbsent) return c
        val equal = c.op == CompareOp.EQ
        return when {
            c.op != CompareOp.EQ && c.op != CompareOp.NE -> Never
            leftAbsent && rightAbsent -> if (equal) Always else Never
            else -> {
                val other = if (leftAbsent) c.right else c.left
                // A literal written in the spec is always present, so it never equals an absent value.
                if (other is Literal && other.kind != "none") return if (equal) Never else Always
                if (equal) Not(Present(other)) else Present(other)
            }
        }
    }
}
