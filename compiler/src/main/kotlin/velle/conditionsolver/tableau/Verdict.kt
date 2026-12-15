package velle.conditionsolver.tableau

/** The answer to the question "can this condition hold?". */
sealed interface Verdict {
    /**
     * Every branch ended in a clash. [explanation] is the clash of the last branch closed, in words.
     * [prohibitions] holds the numbers of the prohibitions (counting from 1, in the order of `Conditions.prohibitions`) that
     * the clash of some branch names as a source of a requirement. A prohibition that shaped a branch without being named
     * in the words of the clash is not listed, so the list can be shorter than the set that the proof relied on.
     */
    data class Contradictory(val explanation: List<String>, val prohibitions: List<Int> = emptyList()) : Verdict

    /** A branch finished with no clash and contained no opaque atoms: [sketch] is a world that meets the condition. */
    data class Possible(val sketch: Sketch) : Verdict

    /**
     * A branch finished with no clash, but the branch holds atoms this version cannot reason about
     * (value comparisons, sums, unresolved parts). Those might still conflict.
     */
    data class NoClashFound(
        val sketch: Sketch,
        val opaque: List<String>,
        /** The conditions of the branch that the tableau does not reason about exactly, each with its sentence. */
        val blockers: List<Blocker> = emptyList(),
        /** Every condition in the labels of the branch, so that a report can see which collections the branch reads. */
        val branch: List<velle.conditionsolver.conditions.Condition> = emptyList(),
        /** The reasons, other than a condition, why the branch is not called possible. */
        val limitations: List<String> = emptyList(),
        /** When the closing step tried to build a checked example and failed, the reason, in words. */
        val closing: String? = null,
    ) : Verdict

    /** The node limit was reached. */
    data class CouldNotTell(val why: String) : Verdict
}

/** A condition that the tableau does not reason about exactly, with the sentence that says it. */
data class Blocker(val condition: velle.conditionsolver.conditions.Condition, val said: String)

/**
 * A small world of placeholder records that meets a condition, as far as the tableau can tell. When [example] is not null,
 * the world was turned into a finite example with real values, and an independent evaluator accepted the example.
 */
data class Sketch(
    val nodes: List<SketchNode>,
    val edges: List<SketchEdge>,
    val example: Example? = null,
    /** Set when the tableau called the question possible and the example that was meant to check the verdict did not pass the evaluator. */
    val unchecked: UncheckedExample? = null,
) {
    override fun toString(): String = example?.toString() ?: buildString {
        for (node in nodes) {
            append(node.name).append(" (").append(node.shape).append(")\n")
            for (edge in edges.filter { it.from == node.name }) {
                append("  ").append(edge.field).append(if (edge.many) " includes " else " is ").append(edge.to).append('\n')
            }
            for (atom in node.atoms) append("  holds: ").append(atom).append('\n')
        }
    }.trimEnd()
}

/**
 * Why a `Possible` verdict has no checked example. [rejected] is true when the evaluator said that some part is false, and false when
 * the example could not be built or the evaluator could not decide. [example] is the example that was built, when one was built.
 */
data class UncheckedExample(val rejected: Boolean, val why: String, val example: Example? = null)

/** One placeholder record of a [Sketch], with the conditions on the record that the tableau stores as they are. */
data class SketchNode(val name: String, val shape: String, val atoms: List<String>)

/** A link between two nodes of a [Sketch]. A [many] edge is one of several records held in a collection field. */
data class SketchEdge(val from: String, val field: String, val to: String, val many: Boolean)

/** A short word for the kind of verdict. */
val Verdict.kind: String
    get() = when (this) {
        is Verdict.Contradictory -> "Contradictory"
        is Verdict.Possible -> "Possible"
        is Verdict.NoClashFound -> "NoClashFound"
        is Verdict.CouldNotTell -> "CouldNotTell"
    }

/** The verdict as lines of text: the kind first, then the explanation, the opaque atoms, or the sketch, indented. */
fun Verdict.lines(): List<String> = buildList {
    add(kind)
    when (val verdict = this@lines) {
        is Verdict.Contradictory -> verdict.explanation.forEach { add("  $it") }
        is Verdict.Possible -> verdict.sketch.toString().lines().forEach { add("  $it") }
        is Verdict.NoClashFound -> {
            add("  not reasoned about: ${verdict.opaque.joinToString("; ")}")
            verdict.closing?.let { add("  closing the collections did not give a checked example: $it") }
            verdict.sketch.toString().lines().forEach { add("  $it") }
        }
        is Verdict.CouldNotTell -> add("  ${verdict.why}")
    }
}
