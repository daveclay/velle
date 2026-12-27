package conditionsolver.engine

import velle.Diagnostic
import velle.Model
import velle.Parser
import velle.Validator
import velle.proof.ConditionEngine
import velle.translation.ConditionProver
import velle.translation.Z3ConditionEngine
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/** One spec's diagnostics under one engine, or why the spec gave none. */
private sealed interface Validated {
    data class Diagnostics(val found: List<Diagnostic>, val millis: Long) : Validated
    data class Failed(val why: String) : Validated
}

/** How a diagnostic of one engine differs from the other engine's. */
private enum class DifferenceKind(val inWords: String) {
    ONLY_Z3("only Z3 gives the diagnostic"),
    ONLY_TABLEAU("only the tableau gives the diagnostic"),
    TABLEAU_SETTLES("the tableau settles a question Z3 could not"),
    Z3_SETTLES("Z3 settles a question the tableau could not"),
    NEITHER_SETTLES("neither settles the question, and the reasons differ"),
    WORDING("both settle the question, and the wording differs"),
}

/** A diagnostic only one engine gives, paired with one of the same check only the other gives, where there is one. */
private data class Difference(val code: String, val z3: Diagnostic?, val tableau: Diagnostic?) {
    val kind: DifferenceKind get() = when {
        z3 == null -> DifferenceKind.ONLY_TABLEAU
        tableau == null -> DifferenceKind.ONLY_Z3
        unsettled(z3) && unsettled(tableau) -> DifferenceKind.NEITHER_SETTLES
        unsettled(z3) -> DifferenceKind.TABLEAU_SETTLES
        unsettled(tableau) -> DifferenceKind.Z3_SETTLES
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
 * Usage: the program's arguments are the root of the repository and the path of the report. Run it with
 * `./gradlew :condition-solver:compareValidation`.
 */
fun main(arguments: Array<String>) {
    val root = File(arguments.getOrElse(0) { ".." }).canonicalFile
    val report = File(arguments.getOrElse(1) { "reports/validation-comparison.md" })
    val specs = specsUnder(root)
    val compared = specs.map { spec ->
        System.err.println("comparing ${spec.relativeTo(root)}")
        val source = spec.readText()
        Compared(spec.relativeTo(root).path, validated(source) { model -> Z3ConditionEngine(model) }, validated(source) { model -> TableauConditionEngine(model) })
    }
    report.parentFile?.mkdirs()
    report.writeText(ComparisonReport(compared).markdown())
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
private fun validated(source: String, engineFor: (Model) -> ConditionEngine): Validated {
    val started = System.currentTimeMillis()
    val future = worker.submit<Validated> {
        val model = Model(Parser.parse(source))
        Validator(model, ConditionProver(model, engineFor(model))).run()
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
private class ComparisonReport(private val compared: List<Compared>) {

    fun markdown(): String = buildString {
        appendLine("# The validator with Z3 and with the tableau")
        appendLine()
        appendLine("Written by `./gradlew :condition-solver:compareValidation` (`conditionsolver.engine.ValidationComparison`).")
        appendLine("Each spec is validated twice. The first run asks Z3 every question about conditions. The second run asks the tableau")
        appendLine("the three questions that the tableau answers one for one (whether conditions can hold together, whether a rule's body")
        appendLine("takes its record out of its condition, and whether a body takes its own record into another rule's condition), and Z3 the rest.")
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
        appendLine("- Specs whose diagnostics are the same under both engines: ${compared.size - differing.size}.")
        appendLine("- Specs whose diagnostics differ: ${differing.size}.")
        appendLine("- Specs that did not reach the validator under one engine or both: $failures.")
        for (comparison in compared) {
            failureItem("Z3", comparison.spec, comparison.z3)
            failureItem("the tableau", comparison.spec, comparison.tableau)
        }
        appendLine("- Time spent validating: ${millis { comparison -> comparison.z3 } / 1000} seconds with Z3, ${millis { comparison -> comparison.tableau } / 1000} seconds with the tableau.")
        appendLine("- The specs that took longest with the tableau:")
        slowestWithTheTableau().forEach { comparison -> appendLine("  - `${comparison.spec}`: ${millisOf(comparison.tableau)} ms, against ${millisOf(comparison.z3)} ms with Z3.") }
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
            appendLine("- `${comparison.spec}`: ${verdictInWords(comparison.z3)} with Z3, ${verdictInWords(comparison.tableau)} with the tableau.")
        }
        appendLine()
    }

    private fun StringBuilder.byCheck() {
        appendLine("## Differences by check")
        appendLine()
        appendLine("A diagnostic that only one engine gives is paired with a diagnostic of the same check that only the other engine gives in the same spec, when there is one.")
        appendLine("A message that says \"cannot prove\" is one where the engine settled the question neither way.")
        appendLine()
        appendLine("| Check | What differs | Diagnostics |")
        appendLine("|---|---|---|")
        val counted = differing.flatMap { comparison -> differencesOf(comparison) }
            .groupingBy { difference -> difference.code to difference.kind }.eachCount()
            .toSortedMap(compareBy<Pair<String, DifferenceKind>>({ key -> key.first }, { key -> key.second }))
        for ((key, count) in counted) appendLine("| ${key.first} | ${key.second.inWords} | $count |")
        appendLine()
    }

    private fun StringBuilder.bySpec() {
        appendLine("## Differences by spec")
        appendLine()
        for (comparison in differing) {
            appendLine("### `${comparison.spec}`")
            appendLine()
            failureLine("Z3", comparison.z3)
            failureLine("the tableau", comparison.tableau)
            for (difference in differencesOf(comparison)) {
                appendLine("- ${difference.code}, ${difference.kind.inWords}:")
                difference.z3?.let { diagnostic -> appendLine("  - With Z3, ${kindOf(diagnostic)}: ${oneLine(diagnostic)}") }
                difference.tableau?.let { diagnostic -> appendLine("  - With the tableau, ${kindOf(diagnostic)}: ${oneLine(diagnostic)}") }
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
