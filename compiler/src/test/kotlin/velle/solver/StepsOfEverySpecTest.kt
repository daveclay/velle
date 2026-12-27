package velle.solver

import velle.Validator
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The validator run over every spec under `examples/` and every file under `working-docs/examples/survey/`, with the
 * steps of every query its checks put to the solver. It prints, for each spec, how many queries were asked, the steps
 * of them all, the steps of the hardest, and how many reached [Solver.STEP_LIMIT]; and holds which specs under
 * `examples/` have a query that reaches the limit. A query at the limit is answered "could not tell". The one example
 * that has such a query validates, since the query looks for an example to settle a note of V41 (OQ283) and refuses
 * nothing.
 */
class StepsOfEverySpecTest {

    private class Measured(val name: String, val stepsOfEachQuery: List<Long>) {
        val reachedTheLimit: Int get() = stepsOfEachQuery.count { steps -> steps >= Solver.STEP_LIMIT }
        fun line(): String =
            "$name | ${stepsOfEachQuery.size} | ${stepsOfEachQuery.sum()} | ${stepsOfEachQuery.maxOrNull() ?: 0} | $reachedTheLimit"
    }

    @Test
    fun `no example has a query at the step limit, since the prover answers the pharmacy's transaction questions`() {
        val examples = specsUnder(Path.of("../examples"), depth = 2).map { spec -> measured(spec) }
        val survey = specsUnder(Path.of("../working-docs/examples/survey"), depth = 1).map { spec -> measured(spec) }
        println("spec | queries | steps of them all | steps of the hardest | at the limit")
        (examples + survey).forEach { spec -> println(spec.line()) }
        println("every spec | ${(examples + survey).sumOf { spec -> spec.stepsOfEachQuery.size }} | ${(examples + survey).sumOf { spec -> spec.stepsOfEachQuery.sum() }}")
        val atTheLimit = examples.filter { spec -> spec.reachedTheLimit > 0 }.map { spec -> spec.name }
        assertEquals(emptyList(), atTheLimit, "examples with a query at the step limit")
    }

    private fun measured(spec: Path): Measured {
        val (_, stepsOfEachQuery) = Solver.measuringSteps { runCatching { Validator.validate(Files.readString(spec)) } }
        return Measured(spec.fileName.toString(), stepsOfEachQuery)
    }

    private fun specsUnder(folder: Path, depth: Int): List<Path> =
        Files.walk(folder, depth).use { paths -> paths.filter { path -> path.toString().endsWith(".velle") }.sorted().toList() }
}
