package velle.prover.tableau

import velle.prover.conditions.Condition
import velle.prover.conditions.Conditions
import velle.prover.conditions.Field
import velle.prover.conditions.InRefinement
import velle.prover.conditions.RecordValue
import velle.prover.conditions.Rewriter
import velle.prover.conditions.Value
import velle.prover.conditions.unresolvedReasons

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

    /** The reason why [condition] relies on a part that could not be read, or null when every part of [condition] was read. */
    fun reasonIn(condition: Condition): String? {
        condition.unresolvedReasons().firstOrNull()?.let { return "a part could not be read: $it" }
        val finder = Finder()
        finder.condition(condition)
        return finder.reason
    }

    /** The reason why [value] relies on a part that could not be read, or null when every part of [value] was read. */
    fun reasonIn(value: Value): String? {
        value.unresolvedReasons().firstOrNull()?.let { return "a part could not be read: $it" }
        val finder = Finder()
        finder.value(value)
        return finder.reason
    }

    private inner class Finder : Rewriter() {
        var reason: String? = null
            private set

        override fun condition(condition: Condition): Condition {
            if (reason == null && condition is InRefinement) {
                val inside = conditions.refinement(condition.name)?.condition?.unresolvedReasons()?.firstOrNull()
                if (inside != null) reason = "the definition of ${condition.name} could not be read: $inside"
            }
            return super.condition(condition)
        }

        override fun value(value: Value): Value {
            if (reason == null && value is Field && value.derived) {
                val inside = unreadInDefinition(value)
                if (inside != null) reason = "the derived property ${value.name} could not be read: $inside"
            }
            return super.value(value)
        }

        /** The first part of the definition of a derived field that could not be read, or null when the field is captured or its definition was read. */
        private fun unreadInDefinition(field: Field): String? {
            val owner = when (val of = field.of) { is RecordValue -> of.record.shape; is Field -> of.type.instanceShape(); else -> null }
            val captured = conditions.model.membersOf(field.owner)[field.name]?.captured == true
            if (captured) return null
            val definition = listOfNotNull(owner, field.owner).distinct().firstNotNullOfOrNull { conditions.derived(it, field.name) }
            return definition?.let { it.value?.unresolvedReasons() ?: it.condition?.unresolvedReasons() }?.firstOrNull()
        }
    }
}
