package velle.constraints

import velle.*
import velle.validation.leavesItsCondition
import velle.validation.marksItselfGuarded
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Which rules of the systems under `examples/` V2 holds to the guard proof, and what the proof says of the others.
 * V2 asks only of a rule that can fire again for the same record, `after commit` or on a schedule, and whose
 * condition has a part written with `not`. This test lists each such rule outside V2, with the proof's answer for it,
 * so the effect of widening V2 to every rule that can fire again is read here.
 */
class GuardScopeTest {

    @Test
    fun `the rules that can fire again and have no not part, with the guard proof's answer`() {
        val outside = exampleSystems().flatMap { (name, source) -> rulesOutsideV2(name, source) }
        println(outside.joinToString("\n"))
        assertEquals(EXPECTED, outside.joinToString("\n"))
    }

    private fun rulesOutsideV2(name: String, source: String): List<String> {
        val model = Model(Parser.parse(source))
        val validator = Validator(model)
        validator.run()
        return model.rules.values
            .filter { rule -> rule.preposition == "after" || rule.triggers.any { trigger -> trigger != "commit" } }
            .filter { rule -> !rule.leaving && !validator.marksItselfGuarded(rule) }
            .map { rule -> "$name ${rule.name}: ${answerOf(validator.leavesItsCondition(rule))}" }
    }

    private fun answerOf(verdict: velle.proof.ProverVerdict): String = when {
        verdict.proven -> "proven"
        verdict.exampleInWords != null -> "shown wrong"
        else -> "not proven"
    }

    private fun exampleSystems(): List<Pair<String, String>> {
        val examples = repositoryRoot().resolve("examples")
        return Files.list(examples).use { directories -> directories.toList() }.sorted()
            .filter { directory -> Files.isDirectory(directory) }
            .flatMap { directory -> Files.list(directory).use { files -> files.toList() }.sorted() }
            .filter { spec -> spec.fileName.toString().endsWith(".velle") }
            .map { spec -> "examples/${spec.parent.fileName}/${spec.fileName}" to Files.readString(spec) }
    }

    private fun repositoryRoot(): Path {
        var directory: Path? = Path.of("").toAbsolutePath()
        while (directory != null && !Files.isDirectory(directory.resolve("examples"))) directory = directory.parent
        return directory ?: error("examples/ not found above the working directory")
    }

    private companion object {
        /** Three fire again by design, a count, a nightly score, and a monthly snapshot; the fourth is proven anyway. */
        val EXPECTED = listOf(
            "examples/membership/membership.velle CountVisit: shown wrong",
            "examples/membership/membership.velle RestoreService: proven",
            "examples/membership/membership.velle ScoreEngagement: shown wrong",
            "examples/moderation/moderation.velle SweepRetiringDrafts: not proven",
            "examples/pharmacy/pharmacy.velle SnapshotControlled: shown wrong",
        ).joinToString("\n")
    }
}
