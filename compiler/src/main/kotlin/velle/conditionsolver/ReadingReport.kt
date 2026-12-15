package velle.conditionsolver

import velle.conditionsolver.conditions.Conditions
import velle.conditionsolver.tableau.DeclarationKind
import velle.conditionsolver.tableau.ReadingComparison
import velle.conditionsolver.tableau.ReadingComparisonResult
import velle.conditionsolver.tableau.ReadingFinding
import velle.conditionsolver.tableau.Verdict
import java.io.File

private const val EXAMPLES = ReportFolders.VELLE_EXAMPLES
private const val REPORT_PATH = "${ReportFolders.REPORTS}/readings-comparison.md"

/**
 * Compares the two readings of a membership test on an absent record over one spec, or over every spec under
 * the Velle examples when [specPath] is null. The report is printed and also written as Markdown to [REPORT_PATH].
 */
fun compareReadings(specPath: String?) {
    val specs = if (specPath != null) listOf(File(specPath))
    else File(EXAMPLES).walkTopDown().filter { it.extension == "velle" }.sorted().toList()
    val results = mutableListOf<ReadingComparisonResult>()
    val notLoaded = mutableListOf<String>()
    for (spec in specs) {
        val conditions = try { Conditions(loadModel(spec)) } catch (exception: Exception) {
            notLoaded += "${spec.path}: ${exception.message?.lineSequence()?.firstOrNull()}"
            continue
        }
        results += ReadingComparison.compare(conditions, specName(spec))
    }
    val report = readingReport(results, notLoaded)
    println(report)
    val out = File(REPORT_PATH)
    out.parentFile.mkdirs()
    out.writeText(report + "\n")
    println("\nThe report was also written to ${out.path}.")
}

/** The spec's path relative to the examples folder when the spec lives there, so that the report stays short. */
private fun specName(spec: File): String {
    val root = File(EXAMPLES).canonicalFile
    val file = spec.canonicalFile
    return if (file.startsWith(root)) file.relativeTo(root).path else spec.path
}

private fun article(word: String) = if (word.first() in "AEIOUaeiou") "an" else "a"

/** The verdict in words, for a record of [finding]'s base shape with [finding]'s optional path absent. */
private fun inWords(finding: ReadingFinding, verdict: Verdict): String {
    val subject = "${article(finding.base)} ${finding.base} with ${finding.optionalPath} absent"
    val target = if (finding.kind == DeclarationKind.REFINEMENT) "be ${article(finding.name)} ${finding.name}" else "meet the condition of rule ${finding.name}"
    return when (verdict) {
        is Verdict.Contradictory -> "$subject cannot $target, because ${verdict.explanation.joinToString(" ")}"
        is Verdict.Possible -> "$subject can $target"
        is Verdict.NoClashFound -> "$subject can $target, as far as the tableau can tell (the tableau did not reason about: ${verdict.opaque.joinToString("; ")})"
        is Verdict.CouldNotTell -> "the tableau could not tell (${verdict.why})"
    }
}

/** The text of the whole report, as Markdown. */
fun readingReport(results: List<ReadingComparisonResult>, notLoaded: List<String> = emptyList()): String = buildString {
    val findings = results.flatMap { it.findings }
    val unchecked = results.flatMap { it.unchecked }
    val different = findings.filter { it.differs }
    val same = findings.filter { !it.differs }

    appendLine("# Comparison of the two readings of a membership test on an absent record")
    appendLine()
    appendLine("Reading 1 says that an absent record is in no refinement, so `x is R` is false and `not (x is R)` is true.")
    appendLine("Reading 2 says that a membership test on an absent record fails whichever way the test is written.")
    appendLine("For each refinement and each rule that has one base shape, the tableau was asked under each reading:")
    appendLine("\"Can a record of the base shape, with the optional path absent, meet the condition?\"")
    appendLine()
    appendLine("## Summary")
    appendLine()
    appendLine("- Specs examined: ${results.size}.")
    if (notLoaded.isNotEmpty()) appendLine("- Specs that did not load: ${notLoaded.size} (${notLoaded.joinToString("; ")}).")
    appendLine("- Refinements and rules with a membership test on an optional path: ${results.sumOf { it.declarationsWithTests }}.")
    appendLine("- Pairs of a condition and an optional path that were checked: ${findings.size}.")
    appendLine("- Pairs whose verdict differs between the readings: ${different.size}.")
    appendLine("- Membership tests not checked, because they sit inside a collection: ${unchecked.size}.")
    appendLine()
    appendLine("## Pairs whose verdict differs")
    appendLine()
    if (different.isEmpty()) appendLine("No pair differs.")
    for (finding in different) {
        appendLine("### ${finding.spec}: ${finding.kind.word} ${finding.name}")
        appendLine()
        appendLine("- Condition as written: `${finding.written}`")
        appendLine("- Optional path: `${finding.optionalPath}`")
        appendLine("- Reading 1: ${inWords(finding, finding.reading1)}")
        appendLine("- Reading 2: ${inWords(finding, finding.reading2)}")
        appendLine()
    }
    appendLine("## Pairs whose verdict is the same")
    appendLine()
    if (same.isEmpty()) appendLine("No pair has the same verdict.")
    for (finding in same) {
        val both = if (finding.reading1 is Verdict.Contradictory) "contradictory under both readings" else "not contradictory under either reading"
        appendLine("- ${finding.spec}: ${finding.kind.word} ${finding.name}, path `${finding.optionalPath}`, $both.")
    }
    appendLine()
    appendLine("## Pairs not checked")
    appendLine()
    appendLine("Version 1 does not check a membership test that reads an element of a collection.")
    appendLine()
    if (unchecked.isEmpty()) appendLine("There are none.")
    for (uncheckedTest in unchecked) appendLine("- ${uncheckedTest.spec}: ${uncheckedTest.kind.word} ${uncheckedTest.name}, test `${uncheckedTest.test}`.")
}.trimEnd()
