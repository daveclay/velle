package velle.conditionsolver

import velle.conditionsolver.conditions.Conditions
import velle.conditionsolver.map.BlockedPair
import velle.conditionsolver.map.Inventory
import velle.conditionsolver.map.RefinementMap
import velle.conditionsolver.tableau.ProhibitionUse
import velle.conditionsolver.tableau.Tableau
import java.io.File

private const val INVENTORY_EXAMPLES = ReportFolders.VELLE_EXAMPLES
private const val INVENTORY_REPORT = "${ReportFolders.REPORTS}/unsettled-inventory.md"

/**
 * Maps every example spec (or the one spec named) with every prohibition in use, and writes
 * `reports/unsettled-inventory.md`, which sorts the pairs that remain "not settled" by what blocks them.
 */
fun inventoryUnsettled(specPath: String?) {
    val specs = if (specPath != null) listOf(File(specPath))
    else File(INVENTORY_EXAMPLES).walkTopDown().filter { it.extension == "velle" }.sorted().toList()
    val all = mutableListOf<BlockedPair>()
    val names = mutableListOf<String>()
    for (spec in specs) {
        val conditions = try { Conditions(loadModel(spec)) } catch (exception: Exception) { continue }
        val tableau = Tableau(conditions, prohibitionUse = ProhibitionUse.ALL)
        val map = RefinementMap.build(conditions, spec.nameWithoutExtension, tableau, useFacts = false)
        names += map.spec
        all += Inventory.build(conditions, map.spec, tableau, map)
    }
    File(ReportFolders.REPORTS).mkdirs()
    File(INVENTORY_REPORT).writeText(Inventory.markdown(all, names) + "\n")
    println("Wrote $INVENTORY_REPORT for ${all.size} pairs that are not settled.")
}
