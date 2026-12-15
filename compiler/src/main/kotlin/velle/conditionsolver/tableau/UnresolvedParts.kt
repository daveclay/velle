package velle.conditionsolver.tableau

import velle.conditionsolver.conditions.Condition
import velle.conditionsolver.conditions.Conditions
import velle.conditionsolver.conditions.Field
import velle.conditionsolver.conditions.InRefinement
import velle.conditionsolver.conditions.RecordValue
import velle.conditionsolver.conditions.Rewriter
import velle.conditionsolver.conditions.Value
import velle.conditionsolver.conditions.unresolvedReasons

/**
 * Finds the parts of a condition whose meaning the resolver could not read, so that the tableau does not mistake the part
 * for a fact that the tableau understands.
 *
 * Three kinds of part count. The first kind is an unresolved condition, value, or collection source that is written in the
 * condition itself. The second kind is a membership test `x is R` where the definition of `R` holds an unresolved part: the
 * expansion cannot put the definition next to the name, so the condition keeps the bare name, and the bare name looks like an
 * ordinary test. The third kind is a derived property whose definition holds an unresolved part, which the expansion leaves
 * as a plain field for the same reason. In each case the real meaning of the part is unknown, so a branch that asserts the
 * part (or the opposite of the part) cannot be called possible. The part might be impossible, or might hold for every record.
 */
internal class UnresolvedParts(private val conditions: Conditions) {

    /** The reason why [c] relies on a part that could not be read, or null when every part of [c] was read. */
    fun reasonIn(c: Condition): String? {
        c.unresolvedReasons().firstOrNull()?.let { return "a part could not be read: $it" }
        val finder = Finder()
        finder.condition(c)
        return finder.reason
    }

    /** The reason why [v] relies on a part that could not be read, or null when every part of [v] was read. */
    fun reasonIn(v: Value): String? {
        v.unresolvedReasons().firstOrNull()?.let { return "a part could not be read: $it" }
        val finder = Finder()
        finder.value(v)
        return finder.reason
    }

    private inner class Finder : Rewriter() {
        var reason: String? = null
            private set

        override fun condition(c: Condition): Condition {
            if (reason == null && c is InRefinement) {
                val inside = conditions.refinement(c.name)?.condition?.unresolvedReasons()?.firstOrNull()
                if (inside != null) reason = "the definition of ${c.name} could not be read: $inside"
            }
            return super.condition(c)
        }

        override fun value(v: Value): Value {
            if (reason == null && v is Field && v.derived) {
                val owner = when (val of = v.of) { is RecordValue -> of.record.shape; is Field -> of.type.instanceShape(); else -> null }
                val captured = conditions.model.membersOf(v.owner)[v.name]?.captured == true
                if (!captured) {
                    val definition = listOfNotNull(owner, v.owner).distinct().firstNotNullOfOrNull { conditions.derived(it, v.name) }
                    val inside = definition?.let { it.value?.unresolvedReasons() ?: it.condition?.unresolvedReasons() }?.firstOrNull()
                    if (inside != null) reason = "the derived property ${v.name} could not be read: $inside"
                }
            }
            return super.value(v)
        }
    }
}
