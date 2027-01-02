package velle.conditions

import velle.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * `x in values` inside an `exists (... as r where ...)` (Reference §10; checks.md F2): the right
 * side resolves in the element's scope, through an optional derived reference narrowed by
 * `is some`, and the constraint refuses a value outside the options at the door.
 * The spelling is the reading example under Reference §10, "Naming a level with `as`".
 */
class InInsideExistsTest {

    private fun VelleSystem.mustCommit(shape: String, vararg fields: Pair<String, Any?>): Long =
        when (val result = commit(shape, mapOf(*fields))) {
            is CommitResult.Accepted -> result.id
            is CommitResult.Refused -> error(result.reason)
        }

    private val spec = """
        shape Field as act {
            kindName: text
            name: text
            options: many text
        }

        shape Submission as act {
            kindName: text
            readings: many Reading = (Reading where submission == this)
        }

        shape Reading as act {
            submission: one Submission
            fieldName: text
            value: text?
            field: one Field? =
                if exists (Field where kindName == this.submission.kindName and name == this.fieldName) then first(Field where kindName == this.submission.kindName and name == this.fieldName by name)
                else none
        }

        never (Submission where exists (readings as r where
               r.field is some and r.value is some and r.value not in r.field.options))
    """.trimIndent()

    @Test
    fun `the membership test inside the exists validates`() {
        assertEquals(emptyList(), Validator.validate(Parser.parse(spec)).map { it.toString() })
    }

    @Test
    fun `a reading outside the field's options is refused, one inside is accepted`() {
        val sys = VelleSystem(Model(Parser.parse(spec)))
        sys.scope {
            sys.mustCommit("Field", "kindName" to "survey", "name" to "colour", "options" to listOf("red", "blue"))
            val submission = sys.mustCommit("Submission", "kindName" to "survey")
            sys.mustCommit("Reading", "submission" to submission, "fieldName" to "colour", "value" to "red")
            val outside = sys.commit("Reading", mapOf("submission" to submission, "fieldName" to "colour", "value" to "green"))
            val refused = assertIs<CommitResult.Refused>(outside)
            assertTrue("Submission" in refused.reason, refused.reason)
        }
    }

    // ── a `where` over a `many` of values with an alias (Reference §5) ──

    private val aliasSpec = spec.replace(
        "r.value not in r.field.options",
        "not exists (r.field.options as o where o == r.value)",
    )

    @Test
    fun `a many of values filtered with an alias validates and runs`() {
        assertEquals(emptyList(), Validator.validate(Parser.parse(aliasSpec)).map { it.toString() })
        val sys = VelleSystem(Model(Parser.parse(aliasSpec)))
        sys.scope {
            sys.mustCommit("Field", "kindName" to "survey", "name" to "colour", "options" to listOf("red", "blue"))
            val submission = sys.mustCommit("Submission", "kindName" to "survey")
            sys.mustCommit("Reading", "submission" to submission, "fieldName" to "colour", "value" to "red")
            val outside = sys.commit("Reading", mapOf("submission" to submission, "fieldName" to "colour", "value" to "green"))
            assertIs<CommitResult.Refused>(outside)
        }
    }

    @Test
    fun `a count over the values that pass an alias filter reads the values`() {
        val counting = """
            shape Field as act {
                name: text
                options: many text
                shortOptions: many text = (options as o where o starts with "b")
                shortOptionCount = count(options as o where o starts with "b")
            }
        """.trimIndent()
        assertEquals(emptyList(), Validator.validate(Parser.parse(counting)).map { it.toString() })
        val sys = VelleSystem(Model(Parser.parse(counting)))
        sys.scope {
            val field = sys.mustCommit("Field", "name" to "colour", "options" to listOf("red", "blue", "black"))
            assertEquals(listOf("blue", "black"), sys.get(field, "shortOptions"))
            assertEquals(java.math.BigDecimal(2), sys.get(field, "shortOptionCount"))
        }
    }

    @Test
    fun `a sum over the values that pass a filter stays refused`() {
        val diags = Validator.validate(Parser.parse("""
            shape Order as act {
                amounts: many decimal
                large = sum(amounts as a where a > 10)
            }
        """.trimIndent())).map { it.toString() }
        assertEquals(1, diags.size, diags.toString())
        assertTrue("a sum adds a whole `many` of values" in diags.single(), diags.single())
    }

    @Test
    fun `a where over a many of values with no alias stays refused`() {
        val diags = Validator.validate(Parser.parse("""
            shape Field as act {
                name: text
                options: many text
                named = count(options where name == "x")
            }
        """.trimIndent())).map { it.toString() }
        assertEquals(1, diags.size, diags.toString())
        assertTrue("'options' is a collection of values, not of records" in diags.single(), diags.single())
    }

    @Test
    fun `an as name ends with its collection even when the collection is refused`() {
        val strayRead = "stray = other.name"
        val withoutCollection = Validator.validate(Parser.parse("""
            shape Field as act {
                name: text
                others: many Field
                $strayRead
            }
        """.trimIndent())).map { diagnostic -> diagnostic.toString() }
        val afterRefusedCollection = Validator.validate(Parser.parse("""
            shape Field as act {
                name: text
                options: many text
                others: many Field
                named = exists (others as other, options where name == "x")
                $strayRead
            }
        """.trimIndent())).map { diagnostic -> diagnostic.toString() }
        assertTrue(withoutCollection.isNotEmpty(), "'other' outside any collection names nothing")
        assertTrue(afterRefusedCollection.any { diagnostic -> "'options' is a collection of values, not of records" in diagnostic },
            afterRefusedCollection.toString())
        assertTrue(afterRefusedCollection.containsAll(withoutCollection),
            "expected $withoutCollection among $afterRefusedCollection")
    }

    // ── a value filter reading a bare field of the enclosing record (Reference §10) ──

    private val bareFieldSpec = """
        shape Item as act { kind: text, relations: many text }
        never (Item where exists (relations as r where r == kind))
    """.trimIndent()

    @Test
    fun `a value filter comparing the value with a bare field of the record validates`() {
        assertEquals(emptyList(), Validator.validate(Parser.parse(bareFieldSpec)).map { it.toString() })
    }

    @Test
    fun `the same inside a filter over another shape, reached through an outer as name, validates`() {
        val spec = """
            shape Item as act { kind: text }
            shape Attr as act { relations: many text }
            shape Request as act { note: text }
            shape Value as act { request: one Request, attr: one Attr? }
            never (Request where exists (values as v where v.attr is some
                and not exists (Item where exists (v.attr.relations as r where r == kind))))
        """.trimIndent()
        assertEquals(emptyList(), Validator.validate(Parser.parse(spec)).map { it.toString() })
    }

    @Test
    fun `an item whose relations name its own kind is refused, one whose relations do not is accepted`() {
        val sys = VelleSystem(Model(Parser.parse(bareFieldSpec)))
        sys.scope {
            assertIs<CommitResult.Refused>(sys.commit("Item", mapOf("kind" to "a", "relations" to listOf("a"))))
            assertIs<CommitResult.Accepted>(sys.commit("Item", mapOf("kind" to "a", "relations" to listOf("b"))))
        }
    }
}
