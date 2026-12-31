package velle.prover.tableau

/** The answer to the question "can this condition hold?". */
sealed interface Verdict {
    /**
     * Every branch ended in a clash. [explanation] is the clash of the last branch closed, in words.
     * [constraints] holds the numbers of the constraints (counting from 1, in the order of `Conditions.constraints`) that
     * the clash of some branch names as a source of a requirement. A constraint that shaped a branch without being named
     * in the words of the clash is not listed, so the list can be shorter than the set that the proof relied on.
     * [cases] lists every case of the `or` choices that the spec wrote, each with its own explanation. The list stays empty when the
     * condition has no such `or`, when only one case closed, when some branch closed before any choice, or when there are more than 12 cases.
     * [explanation] keeps its meaning when [cases] is filled, because other sentences quote [explanation].
     */
    data class Contradictory(
        val explanation: List<String>,
        val constraints: List<Int> = emptyList(),
        val cases: List<CaseExplanation> = emptyList(),
    ) : Verdict

    /**
     * A branch finished with no clash, and either contained no opaque atoms or gave an example that the evaluator accepted (the closing step,
     * and the value trials of ValueTrials.kt): [sketch] is a world that meets the condition.
     */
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
        val branch: List<velle.prover.conditions.Condition> = emptyList(),
        /** The reasons, other than a condition, why the branch is not called possible. */
        val limitations: List<Limitation> = emptyList(),
        /** When the closing step tried to build a checked example and failed, the reason, in words. */
        val closing: String? = null,
    ) : Verdict

    /** The node limit was reached. */
    data class CouldNotTell(val why: String) : Verdict
}

/** One case of an `or` that the spec wrote: the [label] names the chosen parts, and the [explanation] says why the case cannot hold. */
data class CaseExplanation(val label: String, val explanation: List<String>)

/** The most cases that a verdict lists. A longer list would be too long to read. */
internal const val MAX_CASES = 12

/** A reason, other than a condition, why a branch with no clash is not called possible: the kind of the reason, and the sentence that says the reason. */
data class Limitation(val kind: LimitationKind, val said: String)

/** The kinds of [Limitation]. */
enum class LimitationKind {
    /** The comparisons can hold over fractions, but no whole-number values that meet them all were found. */
    NO_WHOLE_NUMBER_VALUES,

    /** The comparisons can hold over fractions, but no whole-second values of a duration that meet them all were found. */
    NO_WHOLE_SECOND_VALUES,

    /** No values that meet all the comparisons were found, for another reason, such as texts that cannot all be told apart. */
    NO_VALUES,

    /** The branch has more `!=` comparisons than the reasoning checks. */
    TOO_MANY_DISEQUALITIES,
}

/** A condition that the tableau does not reason about exactly, with the sentence that says it. */
data class Blocker(val condition: velle.prover.conditions.Condition, val said: String)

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
        is Verdict.Contradictory -> if (verdict.cases.isEmpty()) verdict.explanation.forEach { add("  $it") } else {
            add("  None of the cases can hold:")
            verdict.cases.forEach { add("  - ${it.label}: ${it.explanation.joinToString(" ")}") }
        }
        is Verdict.Possible -> verdict.sketch.toString().lines().forEach { add("  $it") }
        is Verdict.NoClashFound -> {
            add("  not reasoned about: ${verdict.opaque.joinToString("; ")}")
            verdict.closing?.let { add("  closing the collections did not give a checked example: $it") }
            verdict.sketch.toString().lines().forEach { add("  $it") }
        }
        is Verdict.CouldNotTell -> add("  ${verdict.why}")
    }
}
