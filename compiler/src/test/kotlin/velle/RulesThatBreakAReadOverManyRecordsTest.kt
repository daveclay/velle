package velle

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Three specs the validator refuses with "cannot prove", each run through the runtime with the validator left out,
 * to hold what the runtime does with the commit that breaks the prohibition. Each prohibition reads a `count`, or a
 * record found by a lookup, over records the rule changes. In all three the rule can truly leave a record the
 * prohibition forbids, so no proof exists, and the runtime refuses the commit when its transaction closes.
 */
class RulesThatBreakAReadOverManyRecordsTest {

    private fun systemWithoutTheValidator(spec: String): VelleSystem = VelleSystem(Model(Parser.parse(spec)))

    private fun accepted(result: CommitResult): Long {
        assertIs<CommitResult.Accepted>(result, "commit refused: $result")
        return result.id
    }

    @Test
    fun `a delete that leaves an order with one line item is refused when the transaction closes`() {
        // the spec of NeverProofTest, "a delete read through a count the compiler does not work out afterwards is not proven"
        val system = systemWithoutTheValidator("""
            act Order { code: text }
            shape LineItem { order: one Order? initially required, sku: text }
            never (Order where count(lineItems) == 1)
            transient act Remove { item: one LineItem }
            rule ApplyRemove when Remove { delete item }
        """.trimIndent())
        system.scope {
            val order = accepted(system.commit("Order", mapOf("code" to "A-1")))
            val firstItem = system.idOf(system.seed("LineItem", mapOf("order" to order, "sku" to "bolt")))
            val secondItem = system.idOf(system.seed("LineItem", mapOf("order" to order, "sku" to "nut")))

            val refused = system.commit("Remove", mapOf("item" to firstItem))

            assertIs<CommitResult.Refused>(refused, "the order is left with one line item, which the prohibition forbids")
            assertTrue("count(lineItems) == 1" in refused.reason, refused.reason)
            assertEquals(setOf(firstItem, secondItem), system.instancesOf("LineItem").toSet())
        }
    }

    @Test
    fun `a rename to a name another field of the kind has is refused when the transaction closes`() {
        val system = systemWithoutTheValidator(File("../working-docs/examples/survey/09-lookup-in-never-writer-refused.velle").readText())
        system.scope {
            accepted(system.commit("Field", mapOf("kindName" to "soil", "name" to "depth", "options" to emptyList<String>())))
            val moisture = accepted(system.commit("Field", mapOf("kindName" to "soil", "name" to "moisture", "options" to emptyList<String>())))

            val refused = system.commit("RenameField", mapOf("field" to moisture, "newName" to "depth"))

            assertIs<CommitResult.Refused>(refused, "two fields of one kind are left with one name, which the prohibition forbids")
            assertTrue("count(Field where" in refused.reason, refused.reason)
            assertEquals("moisture", system.get(moisture, "name"))
        }
    }

    @Test
    fun `a relabel that leaves an earlier submission with no parent is refused when the transaction closes`() {
        val system = systemWithoutTheValidator(File("../working-docs/examples/survey/03-assigned-field-refused.velle").readText())
        system.scope {
            val root = accepted(system.commit("Entry", mapOf("key" to "root", "label" to "Plot")))
            accepted(system.commit("Entry", mapOf("key" to "leaf", "label" to "Row")))
            // a stored submission that names its parent by the label the next submission changes
            accepted(system.commit("Submission", mapOf("entryKey" to "leaf", "parentLabel" to "Plot")))

            val refused = system.commit("Submission", mapOf("entryKey" to "root", "newLabel" to "Field"))

            assertIs<CommitResult.Refused>(refused, "the earlier submission names a parent no entry has any more")
            assertTrue("(parentLabel is some) and (parent is none)" in refused.reason, refused.reason)
            assertEquals("Plot", system.get(root, "label"))
        }
    }
}
