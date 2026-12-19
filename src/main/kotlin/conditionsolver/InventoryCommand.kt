package conditionsolver

import conditionsolver.conditions.Conditions
import conditionsolver.map.BlockedPair
import conditionsolver.map.Inventory
import conditionsolver.map.RefinementMap
import conditionsolver.tableau.Moment
import conditionsolver.tableau.Tableau
import java.io.File

private const val INVENTORY_EXAMPLES = "../velle/examples"
private const val INVENTORY_REPORT = "reports/unsettled-inventory.md"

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
        val conditions = try { Conditions(loadModel(spec)) } catch (e: Exception) { continue }
        val tableau = Tableau(conditions, moment = Moment.AtRest)
        val map = RefinementMap.build(conditions, spec.nameWithoutExtension, tableau, useFacts = false)
        names += map.spec
        all += Inventory.build(conditions, map.spec, tableau, map)
    }
    File("reports").mkdirs()
    File(INVENTORY_REPORT).writeText(Inventory.markdown(all, names) + "\n")
    println("Wrote $INVENTORY_REPORT for ${all.size} pairs that are not settled.")
}
