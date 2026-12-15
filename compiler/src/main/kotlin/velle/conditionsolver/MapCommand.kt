package velle.conditionsolver

import velle.conditionsolver.conditions.Conditions
import velle.conditionsolver.map.MapReport
import velle.conditionsolver.map.RefinementMap
import velle.conditionsolver.map.SpecMap
import velle.conditionsolver.tableau.ProhibitionUse
import velle.conditionsolver.tableau.RegionStats
import velle.conditionsolver.tableau.Tableau
import java.io.File

private const val MAP_EXAMPLES = ReportFolders.VELLE_EXAMPLES
private const val REPORTS = ReportFolders.REPORTS

/**
 * Maps the refinements of one spec, or of every spec under the Velle examples when [specPath] is null. Each map
 * is printed and written to `reports/map-<specname>.md`. When every example is mapped, the index
 * `reports/map-index.md` is written as well. [use] chooses the prohibitions that the tableau treats as background facts.
 */
fun mapRefinements(specPath: String?, use: ProhibitionUse = ProhibitionUse.ALL) {
    val specs = if (specPath != null) listOf(File(specPath))
    else File(MAP_EXAMPLES).walkTopDown().filter { it.extension == "velle" }.sorted().toList()
    val maps = mutableListOf<SpecMap>()
    val notLoaded = mutableListOf<String>()
    val regionLines = mutableListOf<String>()
    val regionTotals = RegionStats()
    File(REPORTS).mkdirs()
    for (spec in specs) {
        val conditions = try { Conditions(loadModel(spec)) } catch (exception: Exception) {
            notLoaded += "${spec.path}: ${exception.message?.lineSequence()?.firstOrNull()}"
            continue
        }
        val tableau = Tableau(conditions, prohibitionUse = use)
        val map = RefinementMap.build(conditions, spec.nameWithoutExtension, tableau)
        maps += map
        regionLines += "  ${map.spec}: ${tableau.stats.regions.line()}"
        regionTotals.add(tableau.stats.regions)
        println(MapReport.text(map))
        println()
        File("$REPORTS/map-${map.spec}.md").writeText(MapReport.markdown(map) + "\n")
    }
    if (specPath == null) {
        File("$REPORTS/map-index.md").writeText(MapReport.index(maps, notLoaded) + "\n")
        println("Wrote $REPORTS/map-index.md.")
    }
    println("Time per spec:")
    for (specMap in maps) println("  ${specMap.spec}: ${specMap.millis} ms")
    println("Regions per spec:")
    regionLines.forEach { println(it) }
    println("Regions, over every spec: ${regionTotals.line()}")
    notLoaded.forEach { println("Did not load: $it") }
}
