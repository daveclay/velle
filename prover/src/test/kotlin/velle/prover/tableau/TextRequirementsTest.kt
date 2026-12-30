package velle.prover.tableau

import velle.prover.conditions.Conditions
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import velle.Model
import velle.Parser

/**
 * Tests of the reasoning about the pieces that a text must start with, end with, and contain (TextRequirements.kt): a text test with a
 * literal piece, a text written with pieces, and `is empty` on a text. Every spec is written inline.
 */
class TextRequirementsTest {
    private val spec = """
        shape Coupon {
          code: text
          label: text
          prefix: text
          note: text?
        }
    """.trimIndent()

    private fun probe(predicate: String): Verdict {
        val c = Conditions(Model(Parser.parse("$spec\nshape Probe = Coupon where $predicate")))
        return Tableau(c).canHold("Coupon", c.expanded(c.refinement("Probe")!!.condition))
    }

    private fun assertContradictory(predicate: String) { assertIs<Verdict.Contradictory>(probe(predicate), predicate) }

    /** A text test is not read exactly, so a branch that holds is never `Possible` by the tableau's own reasoning: the verdict is NoClashFound. */
    private fun assertNoClash(predicate: String) { assertIs<Verdict.NoClashFound>(probe(predicate), predicate) }

    /** A condition that can hold: the verdict is NoClashFound, or `Possible` with an example that the evaluator accepted. */
    private fun assertFine(predicate: String) {
        val verdict = probe(predicate)
        if (verdict is Verdict.Possible) assertNotNull(verdict.sketch.example, predicate) else assertIs<Verdict.NoClashFound>(verdict, predicate)
    }

    /** A branch with no text test is read exactly, so the verdict may be `Possible`. */
    private fun assertHolds(predicate: String) { assertEquals(false, probe(predicate) is Verdict.Contradictory, predicate) }

    private fun reason(predicate: String): String = (probe(predicate) as Verdict.Contradictory).lines().joinToString("\n")

    // ── The seven shapes of the parity examples ─────────────────────────────

    @Test
    fun `two prefixes that neither starts the other clash`() = assertContradictory("code starts with \"AB\" and code starts with \"XY\"")

    @Test
    fun `a required part and a forbidden piece inside it clash`() = assertContradictory("code contains \"AB\" and not (code contains \"A\")")

    @Test
    fun `a text that is empty cannot equal a literal with letters`() = assertContradictory("code is empty and code == \"AB\"")

    @Test
    fun `a text that is empty cannot contain a letter`() = assertContradictory("code is empty and code contains \"X\"")

    @Test
    fun `two texts written with pieces that end differently cannot be equal`() = assertContradictory("\"\${prefix}-1\" == \"\${prefix}-2\"")

    @Test
    fun `a text written with pieces that ends with a dash piece contains a dash`() =
        assertContradictory("label == \"\${prefix}-x\" and not (label contains \"-\")")

    @Test
    fun `a text equal to a literal fails a test that the literal does not meet`() = assertContradictory("code ends with \"Z\" and code == \"ABC\"")

    @Test
    fun `a change of case is not read`() = assertNoClash("lowercase(code) == \"A\"")

    // ── More clashes ────────────────────────────────────────────────────────

    @Test
    fun `two suffixes that neither ends the other clash`() = assertContradictory("code ends with \"AB\" and code ends with \"XY\"")

    @Test
    fun `a prefix and a forbidden prefix that the prefix starts with clash`() = assertContradictory("code starts with \"AB\" and not (code starts with \"A\")")

    @Test
    fun `a prefix and a forbidden part inside the prefix clash`() = assertContradictory("code starts with \"AB\" and not (code contains \"B\")")

    @Test
    fun `a suffix and a forbidden suffix clash`() = assertContradictory("code ends with \"AB\" and not (code ends with \"B\")")

    @Test
    fun `a literal that meets a forbidden piece clashes`() = assertContradictory("code == \"ABC\" and not (code contains \"BC\")")

    @Test
    fun `a literal that is not blank clashes with a text that is blank`() = assertContradictory("code == \"A\" and code is empty")

    @Test
    fun `a text written with pieces is a prefix and a part of the text that is equal`() =
        assertContradictory("label == \"AB-\${prefix}\" and label starts with \"XY\"")

    @Test
    fun `a joined text equal to a literal must be one that the literal can be`() = assertContradictory("label == \"\${prefix}-x\" and label == \"ABC\"")

    @Test
    fun `the explanation names the pieces`() {
        val text = reason("code starts with \"AB\" and code starts with \"XY\"")
        assertEquals(true, "neither of \"AB\" and \"XY\" starts with the other" in text, text)
    }

    // ── Mixes that can hold ─────────────────────────────────────────────────

    @Test
    fun `a prefix that starts with another prefix is fine`() = assertFine("code starts with \"AB\" and code starts with \"ABC\"")

    @Test
    fun `a part and a forbidden piece that is not inside the part is fine`() = assertFine("code contains \"AB\" and not (code contains \"C\")")

    @Test
    fun `a literal that meets the suffix is fine`() = assertFine("code == \"ABC\" and code ends with \"C\"")

    @Test
    fun `a forbidden prefix that the required prefix does not start with is fine`() = assertFine("code starts with \"A\" and not (code starts with \"AB\")")

    @Test
    fun `a prefix and a suffix may overlap`() = assertFine("code starts with \"AB\" and code ends with \"BC\" and not (code contains \"X\")")

    @Test
    fun `a text written with pieces and a matching test is fine`() = assertFine("label == \"\${prefix}-x\" and label ends with \"x\"")

    // ── Absence ─────────────────────────────────────────────────────────────

    @Test
    fun `a forbidden piece does not clash with an absent text`() = assertFine("not (note contains \"A\") and note == none")

    @Test
    fun `a forbidden piece does not clash with a text that is only known to be optional`() = assertFine("note starts with \"AB\" or not (note contains \"A\")")

    @Test
    fun `an optional text that is empty may be absent`() = assertHolds("note is empty and note == none")

    @Test
    fun `an optional text that is empty may be absent, and then no piece is required`() = assertFine("note is empty and not (note contains \"A\")")

    @Test
    fun `a required piece makes an optional text present, so a text that is absent clashes`() = assertContradictory("note contains \"A\" and note == none")

    @Test
    fun `a text that must be blank and contain a letter clashes even when the text is optional`() = assertContradictory("note is empty and note contains \"X\"")

    @Test
    fun `an optional text that is not empty must be present`() = assertContradictory("note is not empty and note == none")

    // ── Whitespace ──────────────────────────────────────────────────────────

    @Test
    fun `a blank text may contain a space`() = assertFine("code is empty and code contains \" \"")

    @Test
    fun `a blank text may equal a space`() = assertFine("code is empty and code == \" \"")

    @Test
    fun `a text that is not empty clashes with a literal that is a space`() = assertContradictory("code is not empty and code == \" \"")
}
