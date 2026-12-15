package velle.conditionsolver.tableau

import velle.conditionsolver.conditions.Compare
import velle.conditionsolver.conditions.CompareOp
import velle.conditionsolver.conditions.Conditions
import velle.conditionsolver.conditions.Literal
import velle.conditionsolver.conditions.foldLiterals
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import velle.Model
import velle.Parser

/** Tests of the exact reasoning about equality between texts, words of an enumeration, and booleans (see Equalities.kt). */
class EqualityTest {
    private val spec = """
        Level is one of "low", "mid", "high"

        shape Account {
          a: text
          b: text
          c: text
          d: text?
          e: text?
          level: Level
          other: Level
          third: Level
          flag: boolean
          flip: boolean
          note: text?
        }
    """.trimIndent()

    private fun probe(predicate: String, source: String = spec): Verdict {
        val conditions = Conditions(Model(Parser.parse("$source\nshape Probe = Account where $predicate")))
        return Tableau(conditions).canHold("Account", conditions.expanded(conditions.refinement("Probe")!!.condition))
    }

    private fun explanation(verdict: Verdict): String = assertIs<Verdict.Contradictory>(verdict, verdict.lines().joinToString("\n")).explanation.joinToString(" ")

    private fun example(verdict: Verdict): Example {
        val possible = assertIs<Verdict.Possible>(verdict, verdict.lines().joinToString("\n"))
        assertNull(possible.sketch.unchecked, "the evaluator must confirm the example: ${possible.sketch.unchecked}")
        return assertNotNull(possible.sketch.example)
    }

    private fun Example.field(name: String) = records.first().values.getValue(name)

    // ── Folding a comparison of two literals ────────────────────────────────

    @Test
    fun `a comparison of two literals is decided directly`() {
        fun fold(op: CompareOp, left: Literal, right: Literal) = foldLiterals(Compare(op, left, right))
        val new = Literal("text", "new")
        val bad = Literal("text", "bad")
        assertEquals(false, fold(CompareOp.EQ, new, bad))
        assertEquals(true, fold(CompareOp.NE, new, bad))
        assertEquals(true, fold(CompareOp.EQ, new, new))
        assertEquals(true, fold(CompareOp.EQ, Literal("integer", "5"), Literal("decimal", "5.0")))
        assertEquals(true, fold(CompareOp.LT, Literal("integer", "2"), Literal("integer", "10")))
        assertEquals(false, fold(CompareOp.GE, Literal("integer", "2"), Literal("integer", "10")))
        assertEquals(true, fold(CompareOp.EQ, Literal("boolean", "true"), Literal("boolean", "true")))
        assertEquals(true, fold(CompareOp.LT, Literal("duration", "2 hours"), Literal("duration", "1 days")))
        assertEquals(true, fold(CompareOp.EQ, Literal("none", "none"), Literal("none", "none")))
        assertEquals(false, fold(CompareOp.EQ, Literal("none", "none"), new))
        assertEquals(true, fold(CompareOp.NE, Literal("none", "none"), new))
        assertEquals(false, fold(CompareOp.LT, Literal("none", "none"), Literal("integer", "1")))
        // The tableau does not read an order of texts, and a text is never compared with a number here.
        assertNull(fold(CompareOp.LT, new, bad))
        assertNull(fold(CompareOp.EQ, new, Literal("integer", "1")))
    }

    @Test
    fun `two different text literals are never equal, so the condition can never hold`() {
        val text = explanation(probe("\"new\" == \"bad\""))
        println(text)
        assertTrue("can never hold" in text, text)
    }

    @Test
    fun `a comparison of two different literals that holds is not a blocker, and one that fails closes the branch`() {
        assertEquals(Verdict.Possible::class, probe("\"new\" != \"bad\"")::class)
        assertIs<Verdict.Contradictory>(probe("3 < 2"))
        assertIs<Verdict.Possible>(probe("2 < 3 and a == \"x\""))
        // A part that is false for every record leaves the other side of an `or` to decide.
        assertIs<Verdict.Possible>(probe("\"new\" == \"bad\" or a == \"x\""))
    }

    // ── Equalities and disequalities between texts ──────────────────────────

    @Test
    fun `a field equal to two different text literals clashes through another field`() {
        val text = explanation(probe("a == b and a == \"new\" and b == \"bad\""))
        println(text)
        assertTrue("this.a == this.b" in text && "this.a == \"new\"" in text && "this.b == \"bad\"" in text, text)
    }

    @Test
    fun `a disequality clashes through a chain of equalities`() {
        val text = explanation(probe("a == b and b == c and a != c"))
        println(text)
        assertTrue("this.a == this.b" in text && "this.b == this.c" in text && "this.a != this.c" in text, text)
    }

    @Test
    fun `a chain of equalities without a disequality that closes it is possible`() {
        assertIs<Verdict.Possible>(probe("a == b and b == c and a != \"x\""))
    }

    @Test
    fun `optional texts that nothing forces to be present are not linked`() {
        // Two absent values are equal, so d != e can hold by making both absent only when the other facts allow it; the tableau does not claim exactness.
        val verdict = probe("d == e and d != e")
        assertTrue(verdict !is Verdict.Possible, verdict.lines().joinToString("\n"))
    }

    @Test
    fun `an equality with a present optional text makes both sides present and clashes with a disequality`() {
        explanation(probe("d == \"x\" and e == d and e != \"x\""))
    }

    @Test
    fun `the same function call required both ways in one branch clashes without any reading of the function`() {
        val text = explanation(probe("lowercase(a) == \"x\" and lowercase(a) != \"x\""))
        println(text)
        assertTrue("lowercase(this.a)" in text, text)
        assertTrue(probe("lowercase(a) == \"x\"") !is Verdict.Possible)
    }

    // ── Words of an enumeration, and booleans ───────────────────────────────

    @Test
    fun `three fields that must all differ cannot take two words, but can take three`() {
        assertIs<Verdict.Contradictory>(probe("level != other and other != third and level != third and third != \"high\" and level != \"high\" and other != \"high\""))
        assertIs<Verdict.Possible>(probe("level != other and other != third and level != third"))
    }

    @Test
    fun `a word that the enumeration does not have clashes`() {
        val text = explanation(probe("level == \"nonsense\""))
        println(text)
        assertTrue("not one of the words" in text, text)
    }

    @Test
    fun `an example picks the words that the disequalities leave`() {
        val verdict = probe("level != \"low\" and level != \"mid\"")
        assertEquals("high", (example(verdict).field("level") as ExText).text)
    }

    @Test
    fun `two booleans that must differ, and both differ from true, cannot be, and the example of a possible case differs`() {
        assertIs<Verdict.Contradictory>(probe("flag != flip and flag == true and flip == true"))
        val foundExample = example(probe("flag != flip and flag == true"))
        assertEquals(true, (foundExample.field("flag") as ExBool).value)
        assertEquals(false, (foundExample.field("flip") as ExBool).value)
    }

    // ── An exact Possible whose example the evaluator confirms ──────────────

    @Test
    fun `equal fields share one text, a text with a literal gets the literal, and different classes get different texts`() {
        val foundExample = example(probe("a == b and b == \"new\" and c != a and c != \"bad\""))
        val textOfA = (foundExample.field("a") as ExText).text
        assertEquals("new", textOfA)
        assertEquals(textOfA, (foundExample.field("b") as ExText).text)
        val textOfC = (foundExample.field("c") as ExText).text
        assertTrue(textOfC != textOfA && textOfC != "bad", textOfC)
    }

    // ── Two records that share a key ────────────────────────────────────────

    private fun refusals(source: String): List<RefusalFinding> {
        val found = Refusals(Conditions(Model(Parser.parse(source.trimIndent())), true)).run("test").findings
        for (finding in found) for (check in listOfNotNull(finding.witnessCheck, finding.complementCheck)) {
            assertTrue(check.disagreements.isEmpty(), "${finding.rule} against ${finding.constraint}: ${check.disagreements}")
        }
        return found
    }

    @Test
    fun `a rule that copies a text key from an act can create two records that share the key, and the evaluator confirms the example`() {
        val found = refusals(
            """
            shape Staff {
              email: text unique
              identityId: text unique
            }
            transient act Hire { email: text
                                 identityId: text }
            rule RecordHire when Hire { Staff from { email: email, identityId: identityId } }
            """,
        ).filter { it.rule == "RecordHire" }
        assertEquals(2, found.size, found.toString())
        for (finding in found) {
            assertEquals(RefusalKind.REFUSED_AT_END, finding.kind, finding.toString())
            assertTrue(finding.someFiringSucceeds)
            assertNotNull(finding.witness)
            assertNotNull(finding.witnessCheck)
            assertEquals(CheckOutcome.Status.AGREED, finding.witnessCheck!!.status, finding.witnessCheck.toString())
        }
    }
}
