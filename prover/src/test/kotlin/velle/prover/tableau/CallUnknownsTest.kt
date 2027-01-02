package velle.prover.tableau

import velle.prover.conditions.Conditions
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import velle.Model
import velle.Parser

/**
 * A call of a function, and a text test such as `matches`, is read as one unknown value that is looked up by its written value.
 * Two mentions of the same call over the same records are one value. A verdict that rests on such a value is Possible only with an example
 * that the evaluator accepted, which the closing step finds by trying values (ValueTrials.kt).
 */
class CallUnknownsTest {
    private val base = """
        Tier is one of "gold", "silver"
        shape Coupon as act {
          code: text
          note: text?
          label: text
          total: decimal
        }
        shape Pair as act {
          first: one Coupon
          second: one Coupon
        }
    """.trimIndent()

    private fun probe(shape: String, predicate: String): Verdict {
        val conditions = Conditions(Model(Parser.parse("$base\nshape Probe = $shape where $predicate")))
        val condition = conditions.expanded(conditions.refinement("Probe")!!.condition)
        return Tableau(conditions).canHold(shape, condition)
    }

    private fun coupon(predicate: String) = probe("Coupon", predicate)

    private fun assertNoClash(v: Verdict) {
        assertIs<Verdict.NoClashFound>(v, "the verdict should be NoClashFound, and never Possible:\n${v.lines().joinToString("\n")}")
    }

    /** The verdict is Possible, with an example that the evaluator accepted. */
    private fun assertShown(v: Verdict) {
        val possible = assertIs<Verdict.Possible>(v, "the verdict should be Possible with a checked example:\n${v.lines().joinToString("\n")}")
        kotlin.test.assertNotNull(possible.sketch.example, v.lines().joinToString("\n"))
    }

    // ── Linear reasoning over calls ─────────────────────────────────────────

    @Test
    fun `two readings of one length clash`() {
        assertIs<Verdict.Contradictory>(coupon("length(code) > 3 and length(code) < 2"))
    }

    @Test
    fun `a text reader is one number`() {
        assertIs<Verdict.Contradictory>(coupon("number(code) > 3 and number(code) < 2"))
    }

    @Test
    fun `a verdict that rests on a call is possible only with a checked example`() {
        assertShown(coupon("length(code) > 3"))
        assertShown(coupon("number(code) > 3"))
    }

    @Test
    fun `the length of two different texts are two numbers`() {
        assertShown(coupon("length(code) > 3 and length(label) < 2"))
    }

    @Test
    fun `a call of a whole number type has no whole number between three and four`() {
        assertIs<Verdict.Contradictory>(coupon("length(code) > 3 and length(code) < 4"))
    }

    @Test
    fun `the negation of a reader that may be absent is not the opposite comparison`() {
        // number(code) is absent when the text is not a number, so both the comparison and the negation of the comparison can hold.
        assertShown(coupon("not (number(code) > 3)"))
        assertIs<Verdict.Contradictory>(coupon("number(code) > 3 and not (number(code) > 3)"))
    }

    // ── Equality reasoning over calls and text tests ────────────────────────

    @Test
    fun `a text test and its negation clash`() {
        assertIs<Verdict.Contradictory>(coupon("code matches \"[A-Z]+\" and not (code matches \"[A-Z]+\")"))
        assertIs<Verdict.Contradictory>(coupon("code starts with \"AB\" and not (code starts with \"AB\")"))
        assertIs<Verdict.Contradictory>(coupon("code like \"AB%\" and not (code like \"AB%\")"))
        assertIs<Verdict.Contradictory>(coupon("code contains \"AB\" and not (code contains \"AB\")"))
        assertIs<Verdict.Contradictory>(coupon("code ends with \"AB\" and not (code ends with \"AB\")"))
    }

    @Test
    fun `a text test alone is possible only with a checked example`() {
        assertShown(coupon("code matches \"[A-Z]+\""))
        assertShown(coupon("not (code starts with \"AB\")"))
    }

    @Test
    fun `two different tests are two unknowns`() {
        assertShown(coupon("code starts with \"AB\" and not (code starts with \"XY\")"))
    }

    @Test
    fun `lowercase is not known to give a lowercase text`() {
        assertNoClash(coupon("lowercase(code) == \"A\""))
    }

    @Test
    fun `a call that gives a word of a type clashes with a word that is not one`() {
        assertIs<Verdict.Contradictory>(coupon("tier(code) == \"gold\" and tier(code) == \"silver\""))
        assertIs<Verdict.Contradictory>(coupon("tier(code) == \"bronze\""))
    }

    @Test
    fun `two calls of different functions are two unknowns`() {
        assertShown(coupon("lowercase(code) == lowercase(label)"))
    }

    // ── Absence ─────────────────────────────────────────────────────────────

    @Test
    fun `an absent operand makes a text test false, so the negation can hold`() {
        val v = coupon("not (note matches \"x\") and note is none")
        assertTrue(v !is Verdict.Contradictory, v.lines().joinToString("\n"))
        assertShown(v)
    }

    @Test
    fun `a text test and its negation clash when the test needs the operand to be present`() {
        // The test holds, so note is present, so the negation of the test cannot hold.
        assertIs<Verdict.Contradictory>(coupon("note matches \"x\" and not (note matches \"x\")"))
        assertIs<Verdict.Contradictory>(coupon("note matches \"x\" and note is none"))
    }

    @Test
    fun `a call is present when its arguments are present`() {
        assertIs<Verdict.Contradictory>(coupon("length(note) > 3 and note is none"))
    }

    // ── Calls reached through two records that are one record ───────────────

    @Test
    fun `two calls over two links become one value when the links lead to one record`() {
        assertShown(probe("Pair", "length(first.code) > 3 and length(second.code) < 2"))
        assertIs<Verdict.Contradictory>(probe("Pair", "first == second and length(first.code) > 3 and length(second.code) < 2"))
    }

    // ── A call used as a condition ──────────────────────────────────────────

    @Test
    fun `a text test is printed as the test`() {
        val conditions = Conditions(Model(Parser.parse("$base\nshape Probe = Coupon where code starts with \"AB\" and not (code like \"X%\")")))
        val said = conditions.refinement("Probe")!!.condition.let { velle.prover.conditions.ConditionPrinter.inline(it) }
        assertEquals("(this.code starts with \"AB\" and not (this.code like \"X%\"))", said)
    }
}
