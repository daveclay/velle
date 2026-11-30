package velle

import velle.validation.isGuarded
import velle.validation.leavesItsCondition
import velle.validation.repeatsHarmlessly
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Which rules V2 holds, and how each passes (checks.md V2). V2 asks every rule that can fire again for the same record,
 * `after commit` or on a schedule, and does not fire on `leaving`, whatever its condition's spelling. A rule passes
 * when its body takes the record out of its condition, which makes it fire once per record, or when firing it again
 * changes nothing but fields declared `tolerates duplication`, which does not.
 */
class GuardScopeTest {

    /** The four rules of `examples/` that V2 did not hold while it asked only of a condition with a `not` part. */
    @Test
    fun `the four rules with no not part, under the scope of every rule that can fire again`() {
        val answers = exampleSystems().flatMap { (name, source) -> answersOf(name, source) }.toMap()
        assertEquals(
            mapOf(
                "examples/membership/membership.velle CountVisit" to "repeats harmlessly",
                "examples/membership/membership.velle RestoreService" to "fires once",
                "examples/membership/membership.velle ScoreEngagement" to "repeats harmlessly",
                "examples/pharmacy/pharmacy.velle SnapshotControlled" to "fires once",
            ),
            answers.filterKeys { rule -> rule.substringAfterLast(' ') in setOf("CountVisit", "RestoreService", "ScoreEngagement", "SnapshotControlled") },
        )
    }

    @Test
    fun `every rule of the examples that V2 holds passes it`() {
        val refused = exampleSystems().flatMap { (name, source) -> answersOf(name, source) }.filter { (_, answer) -> answer == "refused" }
        assertEquals(emptyList(), refused)
    }

    /**
     * A rule that repeats harmlessly is not a rule that fires once. V16 asks whether a cascade comes to rest, and
     * `ScoreEver`, which writes the score it reads in its own condition, passes V2 and is still refused by V16.
     */
    @Test
    fun `a rule that repeats harmlessly is not guarded for V16`() {
        val source = """
            shape Member {
                name: text
                score: integer initially 0
            }

            rule ScoreEver when (Member where score >= 0) after commit, Hourly {
                this.score = 1
            }
        """.trimIndent()
        val model = Model(Parser.parse(source))
        val validator = Validator(model)
        validator.run()
        val rule = model.rules.getValue("ScoreEver")
        assertTrue(validator.repeatsHarmlessly(rule).proven, "a second firing writes the 1 already there")
        assertFalse(validator.isGuarded(rule), "it never leaves its condition")
        val codes = validator.diagnostics.map { diagnostic -> diagnostic.code }
        assertFalse("V2" in codes, validator.diagnostics.toString())
        assertTrue("V16" in codes, validator.diagnostics.toString())
    }

    /** The claims the slow run of every spec checks (`velle.proofrun.ProvenClaims`) list a harmless repeat as no rule that disarms itself. */
    @Test
    fun `a rule that repeats harmlessly is not claimed to fire once`() {
        val membership = exampleSystems().single { (name, _) -> name == "examples/membership/membership.velle" }.second
        val claims = velle.proofrun.provenClaims(membership)
        assertTrue("RestoreService" in claims.rulesThatDisarmThemselves)
        assertFalse("ScoreEngagement" in claims.rulesThatDisarmThemselves)
        assertFalse("CountVisit" in claims.rulesThatDisarmThemselves)
    }

    /** Each rule V2 holds in [source], with how it passes: it fires once, it repeats harmlessly, or it is refused. */
    private fun answersOf(name: String, source: String): List<Pair<String, String>> {
        val model = Model(Parser.parse(source))
        val validator = Validator(model)
        validator.run()
        return model.rules.values
            .filter { rule -> rule.preposition == "after" || rule.triggers.any { trigger -> trigger != "commit" } }
            .filter { rule -> !rule.leaving }
            .map { rule -> "$name ${rule.name}" to answerOf(validator, rule) }
    }

    private fun answerOf(validator: Validator, rule: RuleDecl): String = when {
        validator.leavesItsCondition(rule).checkAddsNothing -> "fires once"
        validator.repeatsHarmlessly(rule).checkAddsNothing -> "repeats harmlessly"
        else -> "refused"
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
}
