package conditionsolver.engine

import velle.Diagnostic
import velle.Model
import velle.Parser
import velle.Validator
import velle.proof.ConditionEngine
import velle.translation.ConditionProver
import velle.translation.Z3ConditionEngine
import velle.solver.Solver
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/** One spec's diagnostics under one engine, or why the spec gave none. */
private sealed interface Validated {
    data class Diagnostics(val found: List<Diagnostic>, val millis: Long) : Validated
    data class Failed(val why: String) : Validated
}

/**
 * The two runs a report compares: how each is named in the report, the report's title, and the paragraph that says
 * what each run asks.
 */
private data class Runs(val first: String, val second: String, val title: String, val explanation: String)

/** Z3 against the prover, which answers what it answers and leaves the rest to Z3. */
private val Z3_AGAINST_THE_PROVER = Runs(
    first = "Z3",
    second = "the tableau",
    title = "The validator with Z3 and with the tableau",
    explanation = "Each spec is validated twice. The first run asks Z3 every question about conditions. The second run asks the prover " +
        "every question the prover answers, and Z3 the rest.",
)

/** The prover with Z3 behind it against the prover with Z3 answering nothing, which measures what removing Z3 loses. */
private val THE_PROVER_WITHOUT_Z3 = Runs(
    first = "Z3 behind the prover",
    second = "the prover alone",
    title = "The validator with the prover, with and without Z3",
    explanation = "Each spec is validated twice, both times with the prover. In the first run Z3 answers every question that the prover " +
        "leaves to Z3. In the second run every question asked of Z3 is answered \"could not tell\", as if Z3 were gone. Every " +
        "difference is a question that only Z3 settles today, which removing Z3 would lose.",
)

/** How a diagnostic of one run differs from the other run's. */
private enum class DifferenceKind {
    ONLY_FIRST, ONLY_SECOND, SECOND_SETTLES, FIRST_SETTLES, NEITHER_SETTLES, WORDING;

    fun inWords(runs: Runs): String = when (this) {
        ONLY_FIRST -> "only ${runs.first} gives the diagnostic"
        ONLY_SECOND -> "only ${runs.second} gives the diagnostic"
        SECOND_SETTLES -> "${runs.second} settles a question ${runs.first} could not"
        FIRST_SETTLES -> "${runs.first} settles a question ${runs.second} could not"
        NEITHER_SETTLES -> "neither settles the question, and the reasons differ"
        WORDING -> "both settle the question, and the wording differs"
    }
}

/** A diagnostic only one engine gives, paired with one of the same check only the other gives, where there is one. */
private data class Difference(val code: String, val z3: Diagnostic?, val tableau: Diagnostic?) {
    val kind: DifferenceKind get() = when {
        z3 == null -> DifferenceKind.ONLY_SECOND
        tableau == null -> DifferenceKind.ONLY_FIRST
        unsettled(z3) && unsettled(tableau) -> DifferenceKind.NEITHER_SETTLES
        unsettled(z3) -> DifferenceKind.SECOND_SETTLES
        unsettled(tableau) -> DifferenceKind.FIRST_SETTLES
        else -> DifferenceKind.WORDING
    }

    private fun unsettled(diagnostic: Diagnostic): Boolean = "cannot prove" in diagnostic.message || "cannot tell" in diagnostic.message
}

/** One spec, and its diagnostics under Z3 and under the tableau. */
private data class Compared(val spec: String, val z3: Validated, val tableau: Validated)

/**
 * Validates every spec of the repository twice, once with Z3 and once with the tableau answering the validator's
 * questions about conditions, and writes every diagnostic that differs to a Markdown report.
 *
 * Usage: the program's arguments are the root of the repository and the path of the report, and `--without-z3` as a
 * third argument compares the prover with Z3 behind it to the prover with Z3 answering nothing. Run it with
 * `./gradlew :condition-solver:compareValidation`, or `./gradlew :condition-solver:measureWithoutZ3`.
 */
fun main(arguments: Array<String>) {
    val root = File(arguments.getOrElse(0) { ".." }).canonicalFile
    val report = File(arguments.getOrElse(1) { "reports/validation-comparison.md" })
    val withoutZ3 = "--without-z3" in arguments
    val runs = if (withoutZ3) THE_PROVER_WITHOUT_Z3 else Z3_AGAINST_THE_PROVER
    val specs = specsUnder(root)
    val compared = specs.map { spec ->
        System.err.println("comparing ${spec.relativeTo(root)}")
        val source = spec.readText()
        val first = if (withoutZ3) validated(source) { model -> TableauConditionEngine(model) } else validated(source) { model -> Z3ConditionEngine(model) }
        val second = if (withoutZ3) validated(source, z3AnswersNothing = true) { model -> TableauConditionEngine(model) } else validated(source) { model -> TableauConditionEngine(model) }
        Compared(spec.relativeTo(root).path, first, second)
    }
    report.parentFile?.mkdirs()
    report.writeText(ComparisonReport(compared, runs).markdown())
    System.err.println("wrote ${report.path}")
}

/** The specs the comparison reads: the examples, the survey, the diagnostics catalogue, and this module's examples and mutants. */
private fun specsUnder(root: File): List<File> {
    val folders = listOf(
        "examples",
        "working-docs/examples/survey",
        "compiler/src/test/resources/diagnostics",
        "condition-solver/examples",
        "condition-solver/mutants",
    )
    return folders.flatMap { folder -> File(root, folder).walkTopDown().filter { file -> file.isFile && file.extension == "velle" && "/output/" !in file.path && "/out/" !in file.path }.toList() }
        .sortedBy { file -> file.path }
}

private const val SECONDS_PER_SPEC = 180L

private const val SLOWEST_SHOWN = 8

private val worker = Executors.newCachedThreadPool { task -> Thread(task).apply { isDaemon = true } }

/** The diagnostics of [source] with the engine [engineFor] gives, or why there are none. */
private fun validated(source: String, z3AnswersNothing: Boolean = false, engineFor: (Model) -> ConditionEngine): Validated {
    val started = System.currentTimeMillis()
    val future = worker.submit<Validated> {
        val model = Model(Parser.parse(source))
        val validation = { Validator(model, ConditionProver(model, engineFor(model))).run() }
        if (z3AnswersNothing) Solver.answeringNothing(validation) else validation()
        Validated.Diagnostics(model.diagnostics.distinct(), System.currentTimeMillis() - started)
    }
    return try {
        future.get(SECONDS_PER_SPEC, TimeUnit.SECONDS)
    } catch (timeout: TimeoutException) {
        future.cancel(true)
        Validated.Failed("did not finish within $SECONDS_PER_SPEC seconds")
    } catch (failure: Exception) {
        val cause = failure.cause ?: failure
        Validated.Failed("${cause::class.simpleName}: ${cause.message?.lines()?.firstOrNull()}")
    }
}

/** The report of [compared]: a summary, the specs whose verdict changes, and each spec's differing diagnostics. */
private class ComparisonReport(private val compared: List<Compared>, private val runs: Runs) {

    fun markdown(): String = buildString {
        appendLine("# ${runs.title}")
        appendLine()
        appendLine("Written by `conditionsolver.engine.ValidationComparison`.")
        appendLine(runs.explanation)
        appendLine()
        summary()
        verdictChanges()
        byCheck()
        bySpec()
    }

    private val differing = compared.filter { comparison -> lines(comparison.z3) != lines(comparison.tableau) }

    private fun StringBuilder.summary() {
        val failures = compared.count { comparison -> comparison.z3 is Validated.Failed || comparison.tableau is Validated.Failed }
        appendLine("## Summary")
        appendLine()
        appendLine("- Specs compared: ${compared.size}.")
        appendLine("- Specs whose diagnostics are the same in both runs: ${compared.size - differing.size}.")
        appendLine("- Specs whose diagnostics differ: ${differing.size}.")
        appendLine("- Specs that did not reach the validator under one engine or both: $failures.")
        for (comparison in compared) {
            failureItem(runs.first, comparison.spec, comparison.z3)
            failureItem(runs.second, comparison.spec, comparison.tableau)
        }
        appendLine("- Time spent validating: ${millis { comparison -> comparison.z3 } / 1000} seconds with ${runs.first}, ${millis { comparison -> comparison.tableau } / 1000} seconds with ${runs.second}.")
        appendLine("- The specs that took longest with ${runs.second}:")
        slowestWithTheTableau().forEach { comparison -> appendLine("  - `${comparison.spec}`: ${millisOf(comparison.tableau)} ms, against ${millisOf(comparison.z3)} ms with ${runs.first}.") }
        appendLine()
    }

    private fun slowestWithTheTableau(): List<Compared> = compared.sortedByDescending { comparison -> millisOf(comparison.tableau) }.take(SLOWEST_SHOWN)

    private fun millisOf(validated: Validated): Long = (validated as? Validated.Diagnostics)?.millis ?: 0L

    private fun millis(engine: (Compared) -> Validated): Long = compared.sumOf { comparison -> (engine(comparison) as? Validated.Diagnostics)?.millis ?: 0L }

    private fun StringBuilder.verdictChanges() {
        appendLine("## Specs whose verdict changes")
        appendLine()
        appendLine("A spec compiles when the validator reports no error. Advisories and notices do not stop a spec compiling.")
        appendLine()
        val changes = compared.filter { comparison -> compiles(comparison.z3) != compiles(comparison.tableau) }
        if (changes.isEmpty()) appendLine("None.")
        for (comparison in changes) {
            appendLine("- `${comparison.spec}`: ${verdictInWords(comparison.z3)} with ${runs.first}, ${verdictInWords(comparison.tableau)} with ${runs.second}.")
        }
        appendLine()
    }

    private fun StringBuilder.byCheck() {
        appendLine("## Differences by check")
        appendLine()
        appendLine("A diagnostic that only one run gives is paired with a diagnostic of the same check that only the other run gives in the same spec, when there is one.")
        appendLine("A message that says \"cannot prove\" is one where the run settled the question neither way.")
        appendLine()
        appendLine("| Check | What differs | Diagnostics |")
        appendLine("|---|---|---|")
        val counted = differing.flatMap { comparison -> differencesOf(comparison) }
            .groupingBy { difference -> difference.code to difference.kind }.eachCount()
            .toSortedMap(compareBy<Pair<String, DifferenceKind>>({ key -> key.first }, { key -> key.second }))
        for ((key, count) in counted) appendLine("| ${key.first} | ${key.second.inWords(runs)} | $count |")
        appendLine()
    }

    private fun StringBuilder.bySpec() {
        appendLine("## Differences by spec")
        appendLine()
        for (comparison in differing) {
            appendLine("### `${comparison.spec}`")
            appendLine()
            failureLine(runs.first, comparison.z3)
            failureLine(runs.second, comparison.tableau)
            for (difference in differencesOf(comparison)) {
                appendLine("- ${difference.code}, ${difference.kind.inWords(runs)}:")
                difference.z3?.let { diagnostic -> appendLine("  - With ${runs.first}, ${kindOf(diagnostic)}: ${oneLine(diagnostic)}") }
                difference.tableau?.let { diagnostic -> appendLine("  - With ${runs.second}, ${kindOf(diagnostic)}: ${oneLine(diagnostic)}") }
            }
            appendLine()
        }
    }

    /** The diagnostics of [comparison] that only one engine gives, each paired with one of the same check from the other engine where there is one. */
    private fun differencesOf(comparison: Compared): List<Difference> {
        val onlyZ3 = onlyIn(comparison.z3, comparison.tableau)
        val onlyTableau = onlyIn(comparison.tableau, comparison.z3).toMutableList()
        val paired = onlyZ3.map { z3Diagnostic ->
            val partner = onlyTableau.firstOrNull { tableauDiagnostic -> tableauDiagnostic.code == z3Diagnostic.code }
            partner?.let { found -> onlyTableau.remove(found) }
            Difference(z3Diagnostic.code, z3Diagnostic, partner)
        }
        return paired + onlyTableau.map { tableauDiagnostic -> Difference(tableauDiagnostic.code, null, tableauDiagnostic) }
    }

    private fun StringBuilder.failureItem(engine: String, spec: String, validated: Validated) {
        if (validated is Validated.Failed) appendLine("  - With $engine, `$spec`: ${validated.why}")
    }

    private fun StringBuilder.failureLine(engine: String, validated: Validated) {
        if (validated is Validated.Failed) appendLine("- With $engine the validator did not finish: ${validated.why}")
    }

    private fun onlyIn(first: Validated, second: Validated): List<Diagnostic> {
        val others = diagnostics(second).map { diagnostic -> diagnostic.toString() }.toMutableList()
        return diagnostics(first).filter { diagnostic -> !others.remove(diagnostic.toString()) }
    }

    private fun diagnostics(validated: Validated): List<Diagnostic> = (validated as? Validated.Diagnostics)?.found ?: emptyList()

    private fun lines(validated: Validated): List<String> = when (validated) {
        is Validated.Diagnostics -> validated.found.map { diagnostic -> diagnostic.toString() }.sorted()
        is Validated.Failed -> listOf("failed")
    }

    private fun compiles(validated: Validated): Boolean? = (validated as? Validated.Diagnostics)?.found?.none { diagnostic -> !diagnostic.advisory }

    private fun verdictInWords(validated: Validated): String = when (compiles(validated)) {
        true -> "compiles"
        false -> "refused"
        null -> "not validated"
    }

    private fun kindOf(diagnostic: Diagnostic): String = when {
        diagnostic.notice -> "notice"
        diagnostic.advisory -> "advisory"
        else -> "error"
    }

    private fun oneLine(diagnostic: Diagnostic): String = diagnostic.toString().lines().joinToString(" ") { line -> line.trim() }
}
