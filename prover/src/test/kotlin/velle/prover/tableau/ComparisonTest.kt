package velle.prover.tableau

import velle.prover.conditions.Conditions
import velle.prover.loadModel
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import velle.Model
import velle.Parser

class ComparisonTest {
    private val spec = """
        shape Invoice as act {
          total: decimal
        }
        shape Payment as act {
          invoice: one Invoice
          amount: decimal
          status: text
        }
        shape Account as act {
          bonus: decimal?
          due: Date
          a: integer
          b: integer
          c: integer
          n: integer
          m: decimal
          x: integer?
          y: integer
          note: text?
        }
    """.trimIndent()

    private fun probe(shape: String, predicate: String, source: String = spec): Verdict {
        val conditions = Conditions(Model(Parser.parse("$source\nshape Probe = $shape where $predicate")))
        return Tableau(conditions).canHold(shape, conditions.expanded(conditions.refinement("Probe")!!.condition))
    }

    private fun explanation(v: Verdict): String = assertIs<Verdict.Contradictory>(v, v.lines().joinToString("\n")).explanation.joinToString(" ")

    @Test
    fun `an amount above 5 and below 3 clashes, and the explanation names both comparisons`() {
        val text = explanation(probe("Payment", "amount > 5 and amount < 3"))
        println(text)
        assertTrue("this.amount > 5" in text && "this.amount < 3" in text, text)
        assertTrue("above 5" in text && "below 3" in text, text)
    }

    @Test
    fun `5 below n below 6 is impossible for an integer and possible for a decimal`() {
        println(explanation(probe("Account", "n > 5 and n < 6")))
        assertIs<Verdict.Possible>(probe("Account", "m > 5 and m < 6"))
    }

    @Test
    fun `a cycle of three comparisons names all three`() {
        val text = explanation(probe("Account", "a < b and b < c and c < a"))
        println(text)
        assertTrue("this.a < this.b" in text && "this.b < this.c" in text && "this.c < this.a" in text, text)
    }

    @Test
    fun `two orderings that force equality clash with not-equal, even when a side is optional`() {
        println(explanation(probe("Account", "a <= b and b <= a and a != b")))
        // The ordered comparisons hold only when x is present, so x is present and equal to y, and the != fails.
        println(explanation(probe("Account", "x <= y and y <= x and x != y")))
        assertNotEquals(Verdict.Contradictory::class, probe("Account", "x != y")::class)
        assertNotEquals(Verdict.Contradictory::class, probe("Account", "a != b")::class)
    }

    @Test
    fun `an offset in a comparison is part of the cycle`() {
        println(explanation(probe("Account", "a + 2 < b and b < a")))
    }

    @Test
    fun `an absent value meets no ordered comparison`() {
        println(explanation(probe("Account", "bonus is none and bonus > 0")))
        assertNotEquals(Verdict.Contradictory::class, probe("Account", "bonus is none or bonus > 0")::class)
        println(explanation(probe("Account", "note is none and note == \"a\"")))
    }

    @Test
    fun `two values that might both be absent are not linked by equality`() {
        // Both x and a2 absent satisfies x == a2, so the tableau must not link them.
        val verdict = probe("Account", "x == y and x < 3 and y > 5")
        println(explanation(verdict))
        val noLink = probe("Account", "x == bonus2 and x < 3 and bonus2 > 5", spec.replace("note: text?", "note: text?\n  bonus2: integer?"))
        println(explanation(noLink)) // Both sides are forced present by the ordered comparisons, so the link is sound.
        assertNotEquals(Verdict.Contradictory::class, probe("Account", "x != 3 and x != 4")::class)
        // With only one ordered comparison, the other optional side may be absent and equal to nothing: no link, no clash.
        val two = spec.replace("note: text?", "note: text?\n  bonus2: integer?")
        assertNotEquals(Verdict.Contradictory::class, probe("Account", "x == bonus2", two)::class)
        assertNotEquals(Verdict.Contradictory::class, probe("Account", "x != bonus2", two)::class)
        assertIs<Verdict.Possible>(probe("Account", "x == bonus2 and x < 3", two))
    }

    @Test
    fun `a date cannot be before and after today`() {
        println(explanation(probe("Account", "due < today and due > today")))
    }

    @Test
    fun `comparisons that merge onto one payment clash`() {
        val base = "count(payments where amount > 100) >= 1 and count(payments where amount < 50) >= 1"
        println(explanation(probe("Invoice", "$base and count(payments) <= 1")))
        assertIs<Verdict.Possible>(probe("Invoice", "$base and count(payments) <= 2"))
    }

    @Test
    fun `two different text literals still clash`() {
        println(explanation(probe("Payment", "status == \"open\" and status == \"closed\"")))
    }

    @Test
    fun `a range with room is possible`() {
        assertIs<Verdict.Possible>(probe("Payment", "amount > 5 and amount < 10"))
    }

    @Test
    fun `a comparison with a derived value stays opaque but still clashes`() {
        val billing = Conditions(loadModel(File("../examples/billing/billing.velle")))
        val tableau = Tableau(billing, closeCollections = false)
        fun expanded(name: String) = billing.expanded(billing.refinement(name)!!.condition)
        val paid = expanded("PaidInvoice")
        val overdue = expanded("OverdueInvoice")
        assertIs<Verdict.NoClashFound>(tableau.canHold("Invoice", paid))
        assertIs<Verdict.NoClashFound>(tableau.canHold("Invoice", overdue))
        val text = explanation(tableau.canAllHold("Invoice", listOf(paid, overdue)))
        println(text)
        assertTrue("balance" in text, text)
    }

    @Test
    fun `a value that equals itself plus nothing is not a clash`() {
        assertIs<Verdict.Possible>(probe("Account", "a >= b and b >= a"))
        assertIs<Verdict.Possible>(probe("Account", "a == b and a <= b + 0"))
    }
}
