package conditionsolver.engine

import velle.Diagnostic
import velle.Model
import velle.Parser
import velle.Validator
import velle.proof.ConditionProver
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/** One spec's diagnostics, or why the spec gave none. */
private sealed interface Validated {
    data class Diagnostics(val found: List<Diagnostic>, val millis: Long) : Validated
    data class Failed(val why: String) : Validated
}

/** One spec, by its path under the repository, and what the validator said of it. */
private data class SpecValidated(val spec: String, val validated: Validated)

/**
 * Validates every spec of the repository with the prover and writes each spec's diagnostics and the time each took
 * to the report named by the second argument. Two reports written before and after a change to the prover, such as
 * a change to the short search's limits, are compared line by line to see what the change settles or loses. Run it
 * with `./gradlew :condition-solver:validateCorpus`.
 */
fun main(arguments: Array<String>) {
    val root = File(arguments.getOrElse(0) { ".." }).canonicalFile
    val report = File(arguments.getOrElse(1) { "reports/corpus-validation.md" })
    val validated = specsUnder(root).map { spec ->
        System.err.println("validating ${spec.relativeTo(root)}")
        SpecValidated(spec.relativeTo(root).path, validated(spec.readText()))
    }
    report.parentFile?.mkdirs()
    report.writeText(CorpusReport(validated).markdown())
    System.err.println("wrote ${report.path}")
}

/** The specs the report reads: the examples, the survey, the diagnostics catalogue, and this module's examples and mutants. */
private fun specsUnder(root: File): List<File> {
    val folders = listOf(
        "examples",
        "working-docs/examples/survey",
        "compiler/src/test/resources/diagnostics",
        "condition-solver/examples",
        "condition-solver/mutants",
    )
    return folders.flatMap { folder -> velleFilesUnder(File(root, folder)) }.sortedBy { file -> file.path }
}

private fun velleFilesUnder(folder: File): List<File> =
    folder.walkTopDown().filter { file -> file.isFile && file.extension == "velle" && "/output/" !in file.path && "/out/" !in file.path }.toList()

private const val SECONDS_PER_SPEC = 180L

private const val SLOWEST_SHOWN = 8

private val worker = Executors.newCachedThreadPool { task -> Thread(task).apply { isDaemon = true } }

/** The diagnostics of [source], or why there are none. */
private fun validated(source: String): Validated {
    val started = System.currentTimeMillis()
    val future = worker.submit<Validated> {
        val model = Model(Parser.parse(source))
        Validator(model, ConditionProver(model, TableauConditionEngine(model))).run()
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

/** The report: a summary with the time taken, then each spec's diagnostics. */
private class CorpusReport(private val validated: List<SpecValidated>) {

    fun markdown(): String = buildString {
        appendLine("# The validator over every spec of the repository")
        appendLine()
        appendLine("Written by `conditionsolver.engine.CorpusValidation`. Each spec is validated once, with the prover.")
        appendLine()
        summary()
        bySpec()
    }

    private fun StringBuilder.summary() {
        appendLine("## Summary")
        appendLine()
        appendLine("- Specs validated: ${validated.size}.")
        appendLine("- Specs that compile: ${validated.count { spec -> compiles(spec.validated) == true }}.")
        appendLine("- Specs that did not reach the validator: ${validated.count { spec -> spec.validated is Validated.Failed }}.")
        val totalMillis = validated.sumOf { spec -> millisOf(spec.validated) }
        appendLine("- Time spent validating: ${totalMillis / 1000} seconds.")
        appendLine("- The specs that took longest:")
        validated.sortedByDescending { spec -> millisOf(spec.validated) }.take(SLOWEST_SHOWN)
            .forEach { spec -> appendLine("  - `${spec.spec}`: ${millisOf(spec.validated)} ms.") }
        appendLine()
    }

    private fun StringBuilder.bySpec() {
        appendLine("## Diagnostics by spec")
        appendLine()
        for (spec in validated) {
            appendLine("### `${spec.spec}`")
            appendLine()
            when (val result = spec.validated) {
                is Validated.Failed -> appendLine("- The validator did not finish: ${result.why}")
                is Validated.Diagnostics -> diagnosticLines(result.found)
            }
            appendLine()
        }
    }

    private fun StringBuilder.diagnosticLines(found: List<Diagnostic>) {
        if (found.isEmpty()) appendLine("- No diagnostic.")
        found.map { diagnostic -> "- ${kindOf(diagnostic)}: ${oneLine(diagnostic)}" }.sorted().forEach { line -> appendLine(line) }
    }

    private fun millisOf(validated: Validated): Long = (validated as? Validated.Diagnostics)?.millis ?: 0L

    private fun compiles(validated: Validated): Boolean? = (validated as? Validated.Diagnostics)?.found?.none { diagnostic -> !diagnostic.advisory }

    private fun kindOf(diagnostic: Diagnostic): String = when {
        diagnostic.notice -> "notice"
        diagnostic.advisory -> "advisory"
        else -> "error"
    }

    private fun oneLine(diagnostic: Diagnostic): String = diagnostic.toString().lines().joinToString(" ") { line -> line.trim() }
}
