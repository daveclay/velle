package conditionsolver.tableau

import conditionsolver.conditions.Conditions
import kotlin.test.Test
import kotlin.test.assertIs
import velle.Model
import velle.Parser

/**
 * Tests that the reading function of a type declared by its words (`tier(text)`) is read as `if text in [words] then text else none`.
 * Every spec is written inline. Each test has a block body, because JUnit skips a test method that returns a value.
 */
class WordReaderTest {
    private val spec = """
        Tier is one of "gold", "silver"
        shape Member {
          tierText: text
          maybeText: text?
          tier: Tier
          maybeTier: Tier?
        }
    """.trimIndent()

    private fun probe(predicate: String): Verdict {
        val c = Conditions(Model(Parser.parse("$spec\nshape Probe = Member where $predicate")))
        return Tableau(c).canHold("Member", c.expanded(c.refinement("Probe")!!.condition))
    }

    private fun assertContradictory(predicate: String) { assertIs<Verdict.Contradictory>(probe(predicate), predicate) }

    private fun assertPossible(predicate: String) { assertIs<Verdict.Possible>(probe(predicate), predicate) }

    @Test
    fun `two different words for the same reading clash`() {
        assertContradictory("tier(tierText) == \"gold\" and tier(tierText) == \"silver\"")
    }

    @Test
    fun `the reading of a text and the text itself must agree`() {
        assertContradictory("tier(tierText) == \"gold\" and tierText == \"silver\"")
    }

    @Test
    fun `the reading of a text that is gold can be gold`() {
        assertPossible("tier(tierText) == \"gold\" and tierText == \"gold\"")
    }

    @Test
    fun `a reading that is absent clashes with a text that is a word`() {
        assertContradictory("tier(maybeText) == none and maybeText == \"gold\"")
    }

    @Test
    fun `a reading that is absent is possible for a text that is not a word`() {
        assertPossible("tier(tierText) == none and tierText == \"bronze\"")
    }

    @Test
    fun `a reading that is present needs a present text`() {
        assertContradictory("tier(maybeText) == \"gold\" and maybeText == none")
    }

    @Test
    fun `an absent text gives an absent reading`() {
        assertContradictory("tier(maybeText) != none and maybeText == none")
    }

    @Test
    fun `a reading that is present means the text is a word`() {
        assertContradictory("tier(tierText) != none and tierText == \"bronze\"")
    }

    @Test
    fun `the reading can equal a field of the word type`() {
        assertPossible("tier(tierText) == tier")
    }

    @Test
    fun `the reading equal to a field means the text equals the field`() {
        assertContradictory("tier(tierText) == maybeTier and maybeTier == \"gold\" and tierText == \"silver\"")
    }
}
