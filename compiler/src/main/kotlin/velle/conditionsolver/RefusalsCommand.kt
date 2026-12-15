package velle.conditionsolver

import velle.conditionsolver.conditions.Conditions
import velle.conditionsolver.map.RefusalReport
import velle.conditionsolver.tableau.Attention
import velle.conditionsolver.tableau.Refusals
import velle.conditionsolver.tableau.DEFAULT_CASCADE_DEPTH
import velle.conditionsolver.tableau.WitnessBounds
import velle.conditionsolver.tableau.SpecRefusals
import java.io.File

private const val EXAMPLES = ReportFolders.VELLE_EXAMPLES

/** The example specs of this project, which show the cases that the Velle examples do not have. */
private const val OWN_EXAMPLES = ReportFolders.SOLVER_EXAMPLES
private const val REPORTS = ReportFolders.REPORTS

/** The spec named on the command line, or every spec under the Velle examples and the examples of this project. */
internal fun refusalSpecs(specPath: String?): List<File> =
    if (specPath != null) listOf(File(specPath))
    else listOf(EXAMPLES, OWN_EXAMPLES).flatMap { folder -> File(folder).walkTopDown().filter { it.extension == "velle" }.sorted().toList() }

/**
 * Looks for the rules that can leave a state that a constraint refuses, in one spec or in every spec under the Velle examples when [specPath]
 * is null, and in the `examples` folder of this project. Each spec gets `reports/refusals-<specname>.md`. When every example is read, `reports/refusals-index.md` is written as well.
 * By default the report lists only the inputs that the author probably did not see coming. With [allInputs], the report also lists the inputs that are refused at the end
 * because of the books, and the files get the suffix `-all-inputs`, so that the default reports stay as they are.
 */
fun findRefusals(specPath: String?, allInputs: Boolean = false, witness: WitnessBounds? = WitnessBounds(), cascadeDepth: Int = DEFAULT_CASCADE_DEPTH) {
    val suffix = if (allInputs) "-all-inputs" else ""
    val specs = refusalSpecs(specPath)
    val results = mutableListOf<SpecRefusals>()
    val notLoaded = mutableListOf<String>()
    File(REPORTS).mkdirs()
    for (spec in specs) {
        val result = try {
            // The condition layer reads `is held` here, because a deletion is refused while a required reference holds the record.
            // Without `--all-inputs` the report lists only the inputs that the door could catch, so only those get a search for the report.
            Refusals(Conditions(loadModel(spec), readHeld = true), witness, searchRefused = { finding -> allInputs || finding.attention == Attention.DOOR_GAP || finding.attention == Attention.MISSING_DOOR_CHECK }, cascadeDepth = cascadeDepth)
                .also { it.advisories = true }.run(spec.nameWithoutExtension)
        } catch (exception: Exception) {
            notLoaded += "${spec.path}: ${exception.message?.lineSequence()?.firstOrNull()}"
            continue
        }
        results += result
        File("$REPORTS/refusals-${result.spec}$suffix.md").writeText(RefusalReport.markdown(result, allInputs) + "\n")
        println(RefusalReport.summaryLine(result))
        if (RefusalReport.cutByCascade(result)) println("  Some could-not-tell findings were cut by the cascade limit of $cascadeDepth commits. Raise the limit with --cascade-depth N.")
        if (RefusalReport.stoppedBySteps(result)) println("  Some could-not-tell findings were stopped by the limit of the witness search on steps. Raise the limit with --witness-steps N (the limit was ${witness?.maxSteps} steps).")
        result.droppedCandidates.forEach { println("  dropped advisory candidate (no witness): $it") }
    }
    if (specPath == null) {
        File("$REPORTS/refusals-index$suffix.md").writeText(RefusalReport.index(results, notLoaded, suffix) + "\n")
        println("Wrote $REPORTS/refusals-index$suffix.md.")
    }
    notLoaded.forEach { println("Did not load: $it") }
}
