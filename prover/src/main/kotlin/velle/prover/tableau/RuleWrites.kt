package velle.prover.tableau

import velle.Assignment
import velle.BodyItem
import velle.Creation
import velle.DeleteStmt
import velle.ForEach
import velle.LoopSource
import velle.Model
import velle.PathExpr
import velle.Printer
import velle.RefName
import velle.RuleDecl
import velle.SetExpr
import velle.VType
import velle.spec.Scope

/** A field that a rule assigns. [shapes] holds every shape name whose records carry the field, so that a refinement or a shape that others take is matched too. */
data class AssignedField(val rule: String, val written: String, val field: String, val shapes: Set<String>)

/** A shape of records that a rule creates, or deletes. [shapes] holds the shape and the base shapes of the shape. */
data class RecordsOfShape(val rule: String, val shape: String, val shapes: Set<String>, val written: String = "")

/**
 * Everything that the rules of a spec write: the fields that the rules assign, the shapes of the records that
 * the rules create, and the shapes of the records that the rules delete. The list is built from the bodies of the rules
 * in the Model and from nothing else.
 *
 * What the list counts:
 * - An assignment `a.b.c = v` writes the field `c` of the records that the path `a.b` reaches. The path may pass through a
 *   collection (a fan-out assignment such as `this.students.advisor = this.advisor`), and the path may start at `this`, at a
 *   field of the subject of the rule, at the name of a `for each` block, at the `as` name of a creation, or at the actor of the rule.
 *   An assignment inside a `for each` block counts the same way. An assignment to a `many` field writes the field, which is
 *   also the edge set that the inverse collection reads.
 * - A creation `X from { ... }`, inside a block or not, creates records of the shape `X`.
 * - A `delete path` deletes records of the shape that the path reaches.
 *
 * What the list cannot resolve: a rule whose condition names no single base shape, an assignment or a deletion whose path does
 * not resolve to a field or to a record shape (a `for each` name over something other than a shape or a path, for example), and the fields
 * that the language itself stores (timestamps, the actor of an act). Each write that cannot be resolved is listed in [unresolved],
 * and a reader that needs a complete list must treat the presence of any entry there as "any field may be written".
 * The `for` form of a creation and the closure of an act (`with`) are not rule bodies, so they are not counted.
 */
/** One write of a rule that [RuleWrites] could not resolve, with the sentence that says so and names the rule. */
sealed interface UnresolvedWrite {
    /** The name of the rule that has the write. */
    val rule: String

    /** The sentence that says what could not be resolved, naming the rule. */
    val sentence: String

    /** The rule names no single base shape, so none of its writes can be resolved. */
    data class NoBaseShape(override val rule: String) : UnresolvedWrite {
        override val sentence: String get() = "the rule $rule has no single base shape, so the tableau cannot tell what the rule writes"
    }

    /** The rule assigns the path [target], which does not resolve to a field. */
    data class Assignment(override val rule: String, val target: String) : UnresolvedWrite {
        override val sentence: String get() = "the rule $rule assigns $target, a path that the tableau cannot resolve"
    }

    /** The rule deletes the path [target], which does not resolve to a record. */
    data class Deletion(override val rule: String, val target: String) : UnresolvedWrite {
        override val sentence: String get() = "the rule $rule deletes $target, a path that the tableau cannot resolve to a record"
    }
}

class RuleWrites(private val model: Model) {
    val assigns: List<AssignedField>
    val creates: List<RecordsOfShape>
    val deletes: List<RecordsOfShape>

    /** Each write that could not be resolved. */
    val unresolved: List<UnresolvedWrite>

    /** The names of the rules that have a write in [unresolved]. */
    val unresolvedRules: Set<String>

    init {
        val assigned = mutableListOf<AssignedField>()
        val created = mutableListOf<RecordsOfShape>()
        val deleted = mutableListOf<RecordsOfShape>()
        val lost = mutableListOf<UnresolvedWrite>()
        val lostRules = linkedSetOf<String>()
        for (rule in model.rules.values) {
            val subject = subjectOf(rule)
            if (subject == null) {
                lost += UnresolvedWrite.NoBaseShape(rule.name)
                lostRules += rule.name
                continue
            }
            val aliases = linkedMapOf<String, String>()
            rule.by?.let { aliases[it.name] = it.shape }
            val before = lost.size
            Walk(rule, subject, assigned, created, deleted, lost).items(rule.body, aliases)
            if (lost.size > before) lostRules += rule.name
        }
        assigns = assigned
        creates = created
        deletes = deleted
        unresolved = lost
        unresolvedRules = lostRules
    }

    /** The shape whose members a bare name in the body of [rule] names, or null when the rule has no single base shape. */
    fun subjectShape(rule: RuleDecl): String? = subjectOf(rule)

    /** The shape whose members a bare name in the rule body names: the shape or refinement that the rule is about. */
    private fun subjectOf(rule: RuleDecl): String? =
        (rule.condition as? RefName)?.name?.takeIf { it in model.shapes || it in model.refinements }
            ?: model.baseOfExpr(rule.condition)

    private fun shapesNamed(name: String): Set<String> = setOf(name) + model.basesOf(name)

    private inner class Walk(
        val rule: RuleDecl,
        val subject: String,
        val assigned: MutableList<AssignedField>,
        val created: MutableList<RecordsOfShape>,
        val deleted: MutableList<RecordsOfShape>,
        val lost: MutableList<UnresolvedWrite>,
    ) {
        /** Records the writes of [body], with [aliases] naming the records that the enclosing blocks, creations, and actor bind. */
        fun items(body: List<BodyItem>, aliases: MutableMap<String, String>) {
            for (item in body) when (item) {
                is Assignment -> assignment(item, aliases)
                is Creation -> {
                    created += RecordsOfShape(rule.name, item.shape, shapesNamed(item.shape))
                    item.alias?.let { aliases[it] = item.shape }
                }
                is DeleteStmt -> deletion(item, aliases)
                is ForEach -> items(item.body, loopAliases(item, aliases))
                else -> {}
            }
        }

        /** The aliases inside the block: the enclosing aliases, with each name that the block binds naming the shape of its source, or removed when the shape is unknown. */
        private fun loopAliases(block: ForEach, aliases: Map<String, String>): MutableMap<String, String> {
            val inner = LinkedHashMap(aliases)
            for (binding in block.bindings) {
                val shape = loopShape(binding.source, inner)
                if (shape != null) inner[binding.name] = shape else inner.remove(binding.name)
            }
            return inner
        }

        private fun assignment(assignment: Assignment, aliases: Map<String, String>) {
            val resolved = model.paths.resolve(assignment.target, Scope.of(subject, aliases, subject))
            val step = resolved.steps.lastOrNull()
            if (!resolved.resolves || step == null) {
                lost += UnresolvedWrite.Assignment(rule.name, Printer.expr(assignment.target))
                return
            }
            val shapes = (step.recordsOf + step.readOn + step.member.owner).flatMap { shapesNamed(it) }.toSet()
            assigned += AssignedField(rule.name, Printer.expr(assignment.target), step.member.name, shapes)
        }

        private fun deletion(deletion: DeleteStmt, aliases: Map<String, String>) {
            val resolved = model.paths.resolve(deletion.target, Scope.of(subject, aliases, subject))
            val shape = if (resolved.resolves) resolved.endShape else null
            if (shape == null) {
                lost += UnresolvedWrite.Deletion(rule.name, Printer.expr(deletion.target))
                return
            }
            deleted += RecordsOfShape(rule.name, shape, shapesNamed(shape), Printer.expr(deletion.target))
        }

        /** The shape of the records that a `for each` source yields, or null for a source of numbers or of plain values. */
        private fun loopShape(source: LoopSource, aliases: Map<String, String>): String? {
            if (source !is LoopSource.Over) return null
            val expr = source.expr
            val path = when (expr) {
                is PathExpr -> expr
                is SetExpr -> expr.collection.bindings.firstOrNull()?.source as? PathExpr
                else -> null
            } ?: return null
            if (path.segs.isEmpty() && path.root.firstOrNull()?.isUpperCase() == true) return path.root
            val resolved = model.paths.resolve(path, Scope.of(subject, aliases, subject))
            if (!resolved.resolves) return null
            val type = resolved.endType
            return if (type is VType.CollS) null else resolved.endShape
        }
    }
}
