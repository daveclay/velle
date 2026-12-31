package velle.prover.tableau

import velle.prover.conditions.Always
import velle.prover.conditions.Arithmetic
import velle.prover.conditions.Call
import velle.prover.conditions.Compare
import velle.prover.conditions.CompareOp
import velle.prover.conditions.Condition
import velle.prover.conditions.Conditional
import velle.prover.conditions.DerivedValue
import velle.prover.conditions.Literal
import velle.prover.conditions.Never
import velle.prover.conditions.Not
import velle.prover.conditions.Present
import velle.prover.conditions.RecordValue
import velle.prover.conditions.Rewriter
import velle.prover.conditions.Value
import velle.prover.conditions.mayBeAbsent
import velle.prover.conditions.negate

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
    fun lower(condition: Condition): Condition = Lower().condition(condition)
}

private class Lower : Rewriter() {
    override fun condition(condition: Condition): Condition = when {
        condition is Compare || condition is Present -> atom(condition)
        condition is Not && (condition.inner is Compare || condition.inner is Present) -> {
            val lowered = atom(condition.inner)
            if (lowered == condition.inner) condition else negate(lowered)
        }
        else -> super.condition(condition)
    }

    override fun value(value: Value): Value {
        val rebuilt = super.value(value)
        return if (rebuilt is Call) extremeAsConditional(rebuilt) ?: rebuilt else rebuilt
    }

    /** The atom with the conditionals that it reads split into cases. The `where` of collections inside the atom is lowered at the depth where it is read. */
    private fun atom(condition: Condition): Condition {
        val rebuilt = super.condition(condition)
        val finder = Finder()
        finder.condition(rebuilt)
        val found = finder.first ?: return foldAbsent(rebuilt)
        val test = condition(found.condition)
        val whenTrue = atom(Replacer(found, found.then).condition(rebuilt))
        val whenFalse = atom(Replacer(found, found.otherwise).condition(rebuilt))
        val split = velle.prover.conditions.or(
            listOf(
                velle.prover.conditions.and(listOf(test, whenTrue)),
                velle.prover.conditions.and(listOf(negate(test), whenFalse)),
            ),
        )
        // The search lists the cases of a choice that the author wrote. A choice made from the definition of a built-in function is not one of them.
        return if (found.fromBuiltin && split is velle.prover.conditions.Or) split.copy(fromBuiltin = true) else split
    }

    /** The first conditional value that the atom reads outside every nested collection. */
    private class Finder : Rewriter() {
        var first: Conditional? = null
            private set

        override fun value(value: Value): Value {
            if (first == null && depth == 0 && value is Conditional) first = value
            return super.value(value)
        }
    }

    private class Replacer(private val target: Conditional, private val by: Value) : Rewriter() {
        override fun value(value: Value): Value = if (depth == 0 && value == target) by else super.value(value)
    }

    /** The conditional value that [call] stands for when the call is `abs`, `max`, or `min` over ordered values, and null for any other call. */
    private fun extremeAsConditional(call: Call): Value? {
        val kind = call.type?.let { kindOf(it) } ?: return null
        if (call.name == "abs" && call.args.size == 1 && (kind == Kind.NUM || kind == Kind.DURATION)) {
            val argument = call.args.single()
            val zero = if (kind == Kind.DURATION) Literal("duration", "0 days") else Literal("integer", "0")
            return pick(listOf(argument), Compare(CompareOp.GE, argument, zero), argument, Compare(CompareOp.LT, argument, zero), Arithmetic("-", zero, argument))
        }
        if ((call.name != "max" && call.name != "min") || call.args.size < 2) return null
        val first = if (call.name == "max") CompareOp.GE else CompareOp.LE
        val second = if (call.name == "max") CompareOp.GT else CompareOp.LT
        return call.args.reduce { soFar, next -> pick(listOf(soFar, next), Compare(first, soFar, next), soFar, Compare(second, next, soFar), next) }
    }

    /** `if firstTest then first else if secondTest then second else none`, without the `none` arm when no argument can be absent. */
    private fun pick(arguments: List<Value>, firstTest: Condition, first: Value, secondTest: Condition, second: Value): Value =
        if (arguments.none { mayBeAbsent(it) }) Conditional(firstTest, first, second, fromBuiltin = true)
        else Conditional(firstTest, first, Conditional(secondTest, second, Literal("none", "none"), fromBuiltin = true), fromBuiltin = true)

    /** Whether the value is the literal `none`, or arithmetic over such a value, which the prover reads as absent. */
    private fun isAbsent(value: Value): Boolean = (value is Literal && value.kind == "none") || (value is Arithmetic && (isAbsent(value.left) || isAbsent(value.right)))

    /** Decides a test that reads an absent value written in the spec. The conditionals of the test have been split already. */
    private fun foldAbsent(test: Condition): Condition {
        // A derived value is present exactly when its definition is, so the test reads the definition, which the tableau can reason about.
        // The definition can be the literal `none` once the split has chosen the `none` arm of a conditional, so the test is folded again.
        // A record that the question names (the subject, an element, a second record) always exists, so the record is present.
        if (test is Present) return when {
            isAbsent(test.value) -> Never
            test.value is RecordValue -> Always
            test.value is DerivedValue -> foldAbsent(Present(plainValue(test.value)))
            else -> test
        }
        if (test !is Compare) return test
        val leftAbsent = isAbsent(test.left)
        val rightAbsent = isAbsent(test.right)
        if (!leftAbsent && !rightAbsent) return test
        val equal = test.op == CompareOp.EQ
        return when {
            test.op != CompareOp.EQ && test.op != CompareOp.NE -> Never
            leftAbsent && rightAbsent -> if (equal) Always else Never
            else -> {
                val other = if (leftAbsent) test.right else test.left
                // A literal written in the spec is always present, so it never equals an absent value.
                if (other is Literal && other.kind != "none") return if (equal) Never else Always
                if (equal) Not(Present(other)) else Present(other)
            }
        }
    }
}
