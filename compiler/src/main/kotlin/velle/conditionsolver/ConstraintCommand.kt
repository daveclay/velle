package velle.conditionsolver

import velle.conditionsolver.conditions.Conditions
import velle.conditionsolver.map.ConstraintComparison
import velle.conditionsolver.map.ConstraintComparisonResult
import velle.conditionsolver.map.ConstraintReport
import java.io.File

private const val EXAMPLES = ReportFolders.VELLE_EXAMPLES
private const val REPORTS = ReportFolders.REPORTS

/**
 * Maps the refinements of one spec, or of every spec under the Velle examples when [specPath] is null, with constraints
 * off, with only the constraints that no rule can move (between), and with every constraint (all). Each spec gets `reports/constraints-<specname>.md`. When every example
 * is mapped, `reports/constraints-index.md` is written as well.
 */
fun compareConstraints(specPath: String?) {
    val specs = if (specPath != null) listOf(File(specPath))
    else File(EXAMPLES).walkTopDown().filter { it.extension == "velle" }.sorted().toList()
    val results = mutableListOf<ConstraintComparisonResult>()
    val notLoaded = mutableListOf<String>()
    File(REPORTS).mkdirs()
    for (spec in specs) {
        val conditions = try { Conditions(loadModel(spec)) } catch (exception: Exception) {
            notLoaded += "${spec.path}: ${exception.message?.lineSequence()?.firstOrNull()}"
            continue
        }
        val result = ConstraintComparison.compare(conditions, spec.nameWithoutExtension)
        results += result
        File("$REPORTS/constraints-${result.spec}.md").writeText(ConstraintReport.markdown(result) + "\n")
        println("${result.spec}: ${result.changes.size} changed pairs, ${result.run(velle.conditionsolver.tableau.ConstraintUse.ALL).map.millis} ms under all")
    }
    if (specPath == null) {
        File("$REPORTS/constraints-index.md").writeText(ConstraintReport.index(results, notLoaded) + "\n")
        println("Wrote $REPORTS/constraints-index.md.")
    }
    notLoaded.forEach { println("Did not load: $it") }
}
