package velle.conditions

import velle.*
import velle.validation.forEachSpecExpr
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Every read of one record of a refinement, `(Refinement for x)`, in the systems under `examples/`. V12 accepts
 * each because its spec declares that the record after `for` has at most one member of the refinement
 * (checks.md V12). A new read of this kind is added here with the prohibition that earns it.
 */
class SingularReadsInExamplesTest {

    private fun exampleSpecs(): List<File> = File("../examples").listFiles { directory -> directory.isDirectory }!!
        .flatMap { directory -> directory.listFiles { file -> file.extension == "velle" }!!.toList() }
        .sortedBy { spec -> spec.path }

    private fun singularReadsOfRefinements(spec: File): List<String> {
        val model = Model(Parser.parse(spec.readText()))
        val reads = mutableListOf<String>()
        Validator(model).forEachSpecExpr { site, expression ->
            if (expression is SingularFor && expression.shape in model.refinements)
                reads.add("${spec.name}: $site reads ${Printer.expr(expression)}")
        }
        return reads.distinct()
    }

    @Test
    fun `the examples hold one read of one record of a refinement, in membership`() {
        assertEquals(
            listOf("membership.velle: rule 'CloseDelinquencyEpisode' reads (OpenDelinquencyFlag for this)"),
            exampleSpecs().flatMap { spec -> singularReadsOfRefinements(spec) },
        )
    }

    @Test
    fun `no example draws a V12 message`() {
        val messages = exampleSpecs().flatMap { spec ->
            Validator.validate(spec.readText()).filter { diagnostic -> diagnostic.code == "V12" }.map { diagnostic -> "${spec.name}: ${diagnostic.message}" }
        }
        assertEquals(emptyList(), messages)
    }
}
