package conditionsolver.tableau

import conditionsolver.conditions.Conditions
import kotlin.test.Test
import kotlin.test.assertIs
import kotlin.test.assertTrue
import velle.Model
import velle.Parser

/**
 * Tests that a value whose type does not allow an absent value (a required field) is never read as absent.
 * A condition that makes such a field absent is a contradiction. Every spec is written inline. Each test has a block body,
 * because JUnit skips a test method that returns a value.
 */
class RequiredPresenceTest {
    private val spec = """
        Tier is one of "gold", "silver"
        shape Target {
          name: text
        }
        shape Coupon {
          code: text
          n: integer
          flag: boolean
          day: Date
          price: decimal
          tier: Tier
          tierText: text
          note: text?
          link: one Target?
          core: one Target
        }
    """.trimIndent()

    private fun probe(predicate: String): Verdict {
        val c = Conditions(Model(Parser.parse("$spec\nshape Probe = Coupon where $predicate")))
        return Tableau(c).canHold("Coupon", c.expanded(c.refinement("Probe")!!.condition))
    }

    private fun assertContradictory(predicate: String) { assertIs<Verdict.Contradictory>(probe(predicate), predicate) }

    private fun assertPossible(predicate: String) { assertIs<Verdict.Possible>(probe(predicate), predicate) }

    @Test
    fun `a required text cannot be none`() {
        assertContradictory("code == none")
    }

    @Test
    fun `a required text cannot be none and a word at once`() {
        assertContradictory("code == none and code == \"gold\"")
    }

    @Test
    fun `a required integer cannot be none`() {
        assertContradictory("n == none")
        assertContradictory("n == none and n > 3")
    }

    @Test
    fun `a required word type field cannot be none`() {
        assertContradictory("tier == none")
    }

    @Test
    fun `a required boolean cannot be none`() {
        assertContradictory("flag == none")
    }

    @Test
    fun `a required date cannot be none`() {
        assertContradictory("day == none")
    }

    @Test
    fun `a required decimal cannot be none`() {
        assertContradictory("price == none")
    }

    @Test
    fun `a required field behind a required link cannot be none`() {
        assertContradictory("core.name == none")
    }

    @Test
    fun `an optional text can be none`() {
        assertPossible("note == none")
    }

    @Test
    fun `an optional text that is none cannot be a word`() {
        assertContradictory("note == none and note == \"x\"")
    }

    @Test
    fun `a required field behind an optional link can still be absent`() {
        // The tableau may answer NoClashFound here, because the absent link is not decided; the answer must not be Contradictory.
        assertTrue(probe("link.name == none") !is Verdict.Contradictory)
    }

    @Test
    fun `a reading of a required text that is none clashes with the text being a word`() {
        assertContradictory("tier(tierText) == none and tierText == \"gold\"")
    }

    @Test
    fun `the explanation says that the type makes the field required`() {
        val v = probe("code == none")
        assertIs<Verdict.Contradictory>(v)
        assertTrue(v.toString().contains("cannot be absent"), v.toString())
    }
}
