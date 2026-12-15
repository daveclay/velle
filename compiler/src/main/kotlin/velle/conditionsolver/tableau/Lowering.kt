package velle.conditionsolver.tableau

import velle.conditionsolver.conditions.Compare
import velle.conditionsolver.conditions.Condition
import velle.conditionsolver.conditions.Conditional
import velle.conditionsolver.conditions.Not
import velle.conditionsolver.conditions.Present
import velle.conditionsolver.conditions.Rewriter
import velle.conditionsolver.conditions.Value
import velle.conditionsolver.conditions.negate

/**
 * Splits every comparison that reads a conditional value (`if c then a else b`) into two cases, so that the rest of the tableau never
 * sees a conditional value. A comparison `x < (if c then a else b)` becomes `(c and x < a) or (not c and x < b)`. The same split applies when
 * the conditional sits inside arithmetic, inside a derived value, or behind a field, because the split happens at the comparison that
 * reads the value, and the conditional is replaced wherever the conditional appears in that comparison.
 *
 * The split is a rewriting of the whole comparison and is exact even when `a`, `b`, or `x` may be absent, because each case holds a
 * comparison of its own, and a comparison on an absent value is decided by the ordinary rules. A comparison under `not` is split first and
 * negated afterwards, so `not (x < if c then a else b)` is the negation of the split form, which is right for absent values.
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

    /** The atom with the conditionals that it reads split into cases. The `where` of collections inside the atom is lowered at the depth where it is read. */
    private fun atom(c: Condition): Condition {
        val rebuilt = super.condition(c)
        val finder = Finder()
        finder.condition(rebuilt)
        val found = finder.first ?: return rebuilt
        val test = condition(found.condition)
        val whenTrue = atom(Replacer(found, found.then).condition(rebuilt))
        val whenFalse = atom(Replacer(found, found.otherwise).condition(rebuilt))
        return velle.conditionsolver.conditions.or(
            listOf(
                velle.conditionsolver.conditions.and(listOf(test, whenTrue)),
                velle.conditionsolver.conditions.and(listOf(negate(test), whenFalse)),
            ),
        )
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
}
