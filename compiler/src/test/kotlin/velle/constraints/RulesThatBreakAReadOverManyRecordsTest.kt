package velle.constraints

import velle.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Three specs the validator refuses, each run through the runtime with the validator left out, to hold what the
 * runtime does with the commit that breaks the constraint. Each constraint reads a `count`, or a record found by a
 * lookup, over records the rule changes. In all three the rule can truly leave a record the constraint forbids, so
 * no proof exists, and the runtime refuses the commit when its transaction closes.
 */
class RulesThatBreakAReadOverManyRecordsTest {

    private fun systemWithoutTheValidator(spec: String): VelleSystem = VelleSystem(Model(Parser.parse(spec)))

    /** A lookup by kind and name inline in a `never`, while a rule assigns the name. */
    private val renamedFields = """
        -- Probe for the lookup pattern (wiki/Normative/patterns.md, "An act that names a record by its values"): the lookup inline in a never over standing readings,
        -- while a rule assigns Field.name.
        shape Field as act {
            kindName: text
            name: text
            options: many text
        }

        shape Submission as act {
            kindName: text
        }

        shape Reading as act {
            submission: one Submission
            fieldName: text
            value: text?
        }

        shape RenameField as act {
            field: one Field
            newName: text
        }

        never (Field where count(Field where kindName == this.kindName and name == this.name) > 1)
        never (Reading where not exists (Field where kindName == this.submission.kindName and name == this.fieldName))
        never (Reading where value is some
            and not exists (Field where kindName == this.submission.kindName and name == this.fieldName
                            and exists (options as o where o == this.value)))

        rule ApplyRename when RenameField {
            field.name = newName
        }
    """.trimIndent()

    /** A submission names an entry's parent by its label, while a rule changes a label. */
    private val relabelledEntries = """
        -- An entry is one surveyed thing. A submission may relabel an entry, and a
        -- submission names an entry's parent by its label.
        shape Entry as act {
            key: text
            label: text
        }

        shape Submission as act {
            entryKey: text
            newLabel: text?
            parentLabel: text?

            entry: one Entry? =
                if exists (Entry where key == this.entryKey) then first(Entry where key == this.entryKey by key)
                else none

            parent: one Entry? =
                if parentLabel is none then none
                else if exists (Entry where label == this.parentLabel) then first(Entry where label == this.parentLabel by label)
                else none
        }

        shape Outcome {
            submission: one Submission
        }

        -- A refusal at the submission's door: the parent it names must exist.
        -- It reads Entry.label through the lookup.
        never (Submission where parentLabel is some and parent is none)

        shape Relabel = Submission where entry is some and newLabel is some and not exists Outcome for this

        rule ApplyRelabel when Relabel {
            entry.label = newLabel
            Outcome from { submission: this }
        }
    """.trimIndent()

    private fun accepted(result: CommitResult): Long {
        assertIs<CommitResult.Accepted>(result, "commit refused: $result")
        return result.id
    }

    @Test
    fun `a delete that leaves an order with one line item is refused when the transaction closes`() {
        // the spec of NeverProofTest, "a delete that leaves an order with the one line item the constraint forbids is shown with its records"
        val system = systemWithoutTheValidator("""
            shape Order as act { code: text }
            shape LineItem { order: one Order? initially required, sku: text }
            never (Order where count(lineItems) == 1)
            act Remove { item: one LineItem }
            rule ApplyRemove when Remove { delete item }
        """.trimIndent())
        system.scope {
            val order = accepted(system.commit("Order", mapOf("code" to "A-1")))
            val firstItem = system.idOf(system.seed("LineItem", mapOf("order" to order, "sku" to "bolt")))
            val secondItem = system.idOf(system.seed("LineItem", mapOf("order" to order, "sku" to "nut")))

            val refused = system.commit("Remove", mapOf("item" to firstItem))

            assertIs<CommitResult.Refused>(refused, "the order is left with one line item, which the constraint forbids")
            assertTrue("count(lineItems) == 1" in refused.reason, refused.reason)
            assertEquals(setOf(firstItem, secondItem), system.instancesOf("LineItem").toSet())
        }
    }

    @Test
    fun `a rename to a name another field of the kind has is refused when the transaction closes`() {
        val system = systemWithoutTheValidator(renamedFields)
        system.scope {
            accepted(system.commit("Field", mapOf("kindName" to "soil", "name" to "depth", "options" to emptyList<String>())))
            val moisture = accepted(system.commit("Field", mapOf("kindName" to "soil", "name" to "moisture", "options" to emptyList<String>())))

            val refused = system.commit("RenameField", mapOf("field" to moisture, "newName" to "depth"))

            assertIs<CommitResult.Refused>(refused, "two fields of one kind are left with one name, which the constraint forbids")
            assertTrue("count(Field where" in refused.reason, refused.reason)
            assertEquals("moisture", system.get(moisture, "name"))
        }
    }

    @Test
    fun `a relabel that leaves an earlier submission with no parent is refused when the transaction closes`() {
        val system = systemWithoutTheValidator(relabelledEntries)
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
