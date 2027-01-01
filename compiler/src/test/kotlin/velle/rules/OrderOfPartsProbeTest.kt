package velle.rules

import velle.*
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/** Two cases where the order of an act's parts still shows in the result. Pins the findings of OQ349. */
class OrderOfPartsProbeTest {

    private fun survey(name: String): String = File("../working-docs/examples/survey/$name.velle").readText()

    /** Commits one act of [source] whose [edge] carries parts that name one item of quantity 6, in the order of [parts], and then reads the system. */
    private fun <T> afterCounting(source: String, edge: String, parts: List<Map<String, Any?>>, read: (VelleSystem) -> T): T {
        assertEquals(emptyList(), Validator.validate(source))
        val system = VelleSystem(Model(Parser.parse(source)))
        return system.scope {
            assertIs<CommitResult.Accepted>(system.commit("Item", mapOf("name" to "lamp", "quantity" to 6)))
            val item = system.instancesOf("Item").single()
            val partsNamingTheItem = parts.map { part -> part + ("item" to item) }
            assertIs<CommitResult.Accepted>(system.commit("CountStock", mapOf("countedBy" to "Ada"), mapOf(edge to partsNamingTheItem)))
            read(system)
        }
    }

    private fun quantity(system: VelleSystem) = system.get(system.instancesOf("Item").single(), "quantity").toString()

    @Test
    fun `whether an item is reordered depends on which movement comes first`() {
        val source = survey("81-parts-pass-through-watched-state-accepted")
        fun quantityAndReorders(vararg amounts: Int) = afterCounting(source, "movements", amounts.map { amount -> mapOf("amount" to amount) }) { system ->
            quantity(system) to system.instancesOf("Reorder").size
        }
        assertEquals("13" to 1, quantityAndReorders(-3, 10))
        assertEquals("13" to 0, quantityAndReorders(10, -3))
    }

    @Test
    fun `the last of two corrections behind an after commit boundary wins`() {
        val source = survey("82-parts-after-commit-set-twice-accepted")
        fun quantityAfter(vararg quantities: Int) =
            afterCounting(source, "corrections", quantities.map { corrected -> mapOf("quantity" to corrected) }) { system -> quantity(system) }
        assertEquals("30", quantityAfter(20, 30))
        assertEquals("20", quantityAfter(30, 20))
    }
}
