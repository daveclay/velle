package conditionsolver

import conditionsolver.conditions.Conditions
import conditionsolver.map.ProhibitionComparison
import conditionsolver.map.ProhibitionComparisonResult
import conditionsolver.map.ProhibitionReport
import java.io.File

private const val EXAMPLES = "../velle/examples"
private const val REPORTS = "reports"

/**
 * Maps the refinements of one spec, or of every spec under the Velle examples when [specPath] is null, with prohibitions
 * off, with only the prohibitions that no rule can move (between), and with every prohibition (all). Each spec gets `reports/prohibitions-<specname>.md`. When every example
 * is mapped, `reports/prohibitions-index.md` is written as well.
 */
fun compareProhibitions(specPath: String?) {
    val specs = if (specPath != null) listOf(File(specPath))
    else File(EXAMPLES).walkTopDown().filter { it.extension == "velle" }.sorted().toList()
    val results = mutableListOf<ProhibitionComparisonResult>()
    val notLoaded = mutableListOf<String>()
    File(REPORTS).mkdirs()
    for (spec in specs) {
        val conditions = try { Conditions(loadModel(spec)) } catch (e: Exception) {
            notLoaded += "${spec.path}: ${e.message?.lineSequence()?.firstOrNull()}"
            continue
        }
        val result = ProhibitionComparison.compare(conditions, spec.nameWithoutExtension)
        results += result
        File("$REPORTS/prohibitions-${result.spec}.md").writeText(ProhibitionReport.markdown(result) + "\n")
        println("${result.spec}: ${result.changes.size} changed pairs, ${result.run(conditionsolver.tableau.Moment.AtRest).map.millis} ms under all")
    }
    if (specPath == null) {
        File("$REPORTS/prohibitions-index.md").writeText(ProhibitionReport.index(results, notLoaded) + "\n")
        println("Wrote $REPORTS/prohibitions-index.md.")
    }
    notLoaded.forEach { println("Did not load: $it") }
}
