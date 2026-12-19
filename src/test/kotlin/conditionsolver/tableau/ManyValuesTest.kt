package conditionsolver.tableau

import conditionsolver.conditions.Conditions
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import velle.Model
import velle.Parser

/**
 * `tags is empty` and `tags contains "x"` over a field that holds many plain texts. The runtime reads the first as "the collection holds no word"
 * and the second as "some word equals the text". The tableau reads each test as a yes-or-no unknown about one field, knows that a collection
 * that holds a word is not empty, and gives the field the words that the checked example needs.
 */
class ManyValuesTest {
    private val spec = """
        shape Student {
          name: text
          tags: many text
        }
    """.trimIndent()

    private fun verdict(predicate: String): Verdict {
        val c = Conditions(Model(Parser.parse("$spec\nshape Probe = Student where $predicate")))
        return Tableau(c).canHold("Student", c.expanded(c.refinement("Probe")!!.condition))
    }

    private fun tagsOfExample(predicate: String): List<ExValue> {
        val possible = assertIs<Verdict.Possible>(verdict(predicate), predicate)
        val example = assertNotNull(possible.sketch.example, "the verdict for $predicate needs a checked example")
        return (example.record(0)!!.values["tags"] as ExMany).items
    }

    @Test
    fun `an empty collection is possible and the example holds no word`() {
        assertEquals(emptyList(), tagsOfExample("tags is empty"))
    }

    @Test
    fun `a collection that holds a word is possible and the example holds the word`() {
        assertEquals(listOf<ExValue>(ExText("x")), tagsOfExample("tags contains \"x\""))
    }

    @Test
    fun `a collection that is not empty is possible and the example holds a word`() {
        assertEquals(1, tagsOfExample("tags is not empty").size)
    }

    @Test
    fun `a collection that holds one word and not another gives the first word`() {
        assertEquals(listOf<ExValue>(ExText("x")), tagsOfExample("tags contains \"x\" and not (tags contains \"y\")"))
    }

    @Test
    fun `a collection that is not empty and lacks a word holds some other word`() {
        val items = tagsOfExample("not (tags is empty) and not (tags contains \"text 1\")")
        assertEquals(1, items.size)
        assertTrue(items.single() != ExText("text 1"), items.toString())
    }

    @Test
    fun `an empty collection that lacks a word is possible`() {
        assertEquals(emptyList(), tagsOfExample("tags is empty and not (tags contains \"x\")"))
    }

    @Test
    fun `an empty collection that holds a word is contradictory`() {
        val v = assertIs<Verdict.Contradictory>(verdict("tags is empty and tags contains \"x\""))
        assertTrue("is not empty" in v.explanation.single(), v.explanation.toString())
    }

    @Test
    fun `a collection that is not empty and holds a word is possible and the example holds the word`() {
        assertEquals(listOf<ExValue>(ExText("x")), tagsOfExample("tags is not empty and tags contains \"x\""))
    }

    @Test
    fun `a collection that holds a word and does not hold the word is contradictory`() {
        assertIs<Verdict.Contradictory>(verdict("tags contains \"x\" and not (tags contains \"x\")"))
    }

    @Test
    fun `a collection that is empty and not empty is contradictory`() {
        assertIs<Verdict.Contradictory>(verdict("tags is empty and not (tags is empty)"))
    }

    @Test
    fun `a word that comes from another field is not read, and the verdict stays unsettled`() {
        assertIs<Verdict.NoClashFound>(verdict("tags contains name"))
    }

    @Test
    fun `an example leaves the field unset when no test of the branch reads the field`() {
        val possible = assertIs<Verdict.Possible>(verdict("name == \"a\""))
        val example = assertNotNull(possible.sketch.example)
        assertEquals(null, example.record(0)!!.values["tags"])
    }
}
