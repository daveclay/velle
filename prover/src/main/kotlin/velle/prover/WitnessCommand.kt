package velle.prover

import velle.prover.conditions.Conditions
import velle.prover.tableau.Refusals
import velle.prover.tableau.RefusalFinding
import velle.prover.tableau.RefusalKind
import velle.prover.tableau.DEFAULT_CASCADE_DEPTH
import velle.prover.tableau.WitnessBounds
import velle.prover.tableau.WitnessResult
import velle.prover.tableau.WitnessSearch
import velle.prover.tableau.WitnessTarget
import velle.prover.tableau.report
import velle.prover.tableau.summary
import java.io.File

private const val MUTANTS = "mutants"

/** The spec named on the command line (a file, or a folder whose specs are all read), or every Velle example, every example of this project, and every mutant. */
internal fun witnessSpecs(path: String?): List<File> {
    if (path != null) {
        val file = File(path)
        return if (file.isDirectory) file.walkTopDown().filter { it.extension == "velle" }.sorted().toList() else listOf(file)
    }
    return listOf("../examples", "examples", MUTANTS).flatMap { folder ->
        File(folder).walkTopDown().filter { it.extension == "velle" }.sorted().toList()
    }
}

/** One finding with the result of the search for the finding. */
data class WitnessRow(val spec: String, val finding: RefusalFinding, val result: WitnessResult)

/**
 * For every finding of the kind ERROR or SCHEDULED_ERROR (and, listed apart, REFUSED_AT_END) in the specs, searches for a witness: a sequence of transactions from
 * empty books after which the start of the finding ends in the forbidden state. Nothing about a finding changes. The program prints one line per finding and
 * the sequence of each witness that was found, and the totals at the end.
 */
fun findWitnesses(path: String?, seconds: Long, maxSteps: Int, cascadeDepth: Int = DEFAULT_CASCADE_DEPTH) {
    val errors = mutableListOf<WitnessRow>()
    val refused = mutableListOf<WitnessRow>()
    for (spec in witnessSpecs(path)) {
        val conditions = try { Conditions(loadModel(spec), readHeld = true) } catch (exception: Exception) { println("${spec.path}: did not load"); continue }
        val name = spec.nameWithoutExtension
        val result = try { Refusals(conditions, witness = null, cascadeDepth = cascadeDepth).run(name) } catch (exception: Exception) { println("$name: the checker stopped: ${exception.message}"); continue }
        val search = WitnessSearch(conditions, WitnessBounds(maxSteps = maxSteps, millis = seconds * 1000, cascadeDepth = cascadeDepth))
        for (finding in result.findings) {
            if (finding.kind != RefusalKind.ERROR && finding.kind != RefusalKind.SCHEDULED_ERROR && finding.kind != RefusalKind.REFUSED_AT_END) continue
            val ruleDeclaration = conditions.model.rules[finding.rule]
            val scheduled = ruleDeclaration != null && ruleDeclaration.triggers.any { it != "commit" }
            val target = WitnessTarget.forFinding(finding.rule, finding.constraint, scheduled)
            val witnessResult = search.search(target, finding.witnessExample, scheduled, finding.rule)
            val row = WitnessRow(name, finding, witnessResult)
            (if (finding.kind == RefusalKind.REFUSED_AT_END) refused else errors) += row
            println("${finding.kind.name} | $name | ${finding.rule} | ${finding.constraint} | ${witnessResult.summary()} | ${witnessResult.millis} ms")
            witnessResult.report().lines().drop(1).forEach { println("    $it") }
        }
    }
    fun totals(label: String, rows: List<WitnessRow>) {
        val found = rows.count { it.result is WitnessResult.Found }
        val none = rows.count { it.result is WitnessResult.NoWitness }
        val cannot = rows.count { it.result is WitnessResult.CannotSearch }
        println("$label: ${rows.size} findings, $found witness found, $none no witness within the bound, $cannot cannot search")
    }
    totals("ERROR and SCHEDULED_ERROR", errors)
    totals("REFUSED_AT_END", refused)
}
