package conditionsolver.tableau

import conditionsolver.conditions.Call
import conditionsolver.conditions.Compare
import conditionsolver.conditions.CompareOp
import conditionsolver.conditions.Conditions
import conditionsolver.conditions.Field
import conditionsolver.conditions.Literal
import conditionsolver.conditions.RecordValue
import conditionsolver.conditions.Subject
import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import velle.Model
import velle.Parser
import velle.VType

/**
 * The evaluator runs a call through Velle's own function, and a text test as the runtime runs the test. These tests
 * check one record against conditions that read calls.
 */
class EvaluatorCallsTest {
    private val spec = """
        Tier is one of "gold", "silver"
        shape Coupon {
          code: text
          note: text?
          label: text
          opened: Date
          closed: Date
          tags: many text
          tierText: text
          balance: decimal
          limit: decimal
          extra: decimal?
        }
    """.trimIndent()

    private fun coupon(vararg values: Pair<String, ExValue?>) = ExampleRecord(
        0, "Coupon", "a coupon",
        mapOf(
            "code" to ExText("ABC-12"), "label" to ExText("x"), "opened" to ExDate(BigDecimal(100)), "closed" to ExDate(BigDecimal(120)),
            "tags" to ExMany(listOf(ExText("honors"), ExText("late"))), "tierText" to ExText("gold"),
            "balance" to ExNumber(BigDecimal("-4"), true), "limit" to ExNumber(BigDecimal("7"), true),
        ) + values,
    )

    private fun holds(predicate: String, vararg values: Pair<String, ExValue?>): Boolean? {
        val c = Conditions(Model(Parser.parse("$spec\nshape Probe = Coupon where $predicate")))
        val e = Evaluator(c)
        val answer = e.holds(Example(listOf(coupon(*values))), 0, c.expanded(c.refinement("Probe")!!.condition))
        if (answer == null) println("null for $predicate: ${e.why}")
        return answer
    }

    @Test
    fun `text functions give the text that the runtime gives`() {
        assertEquals(true, holds("uppercase(label) == \"X\""))
        assertEquals(true, holds("lowercase(code) == \"abc-12\""))
        assertEquals(true, holds("trim(label) == \"x\"", "label" to ExText("  x ")))
        assertEquals(true, holds("length(code) == 6"))
        assertEquals(false, holds("length(code) > 6"))
    }

    @Test
    fun `abs and max and min give a number`() {
        assertEquals(true, holds("abs(balance) == 4"))
        assertEquals(true, holds("max(balance, limit) == 7"))
        assertEquals(true, holds("min(balance, limit) == -4"))
        assertEquals(true, holds("max(0, balance) == 0"))
    }

    @Test
    fun `abs of a negative duration, and max with an absent argument, match the runtime`() {
        // The span from the later date to the earlier date is minus 20 days.
        assertEquals(true, holds("abs(opened - closed) == 20 days"))
        assertEquals(true, holds("max(balance, extra) is none", "extra" to null))
        assertEquals(false, holds("max(balance, extra) > -100", "extra" to null))
        assertEquals(true, holds("max(balance, extra) == 9", "extra" to ExNumber(BigDecimal("9"), true)))
    }

    @Test
    fun `a span in whole units, and in units begun`() {
        // The span is 20 days: two whole weeks and a part of a third.
        assertEquals(true, holds("weeks(closed - opened) == 2"))
        assertEquals(true, holds("weeksStarted(closed - opened) == 3"))
        assertEquals(true, holds("days(closed - opened) == 20"))
        assertEquals(true, holds("daysStarted(closed - opened) == 20"))
    }

    @Test
    fun `a text reader gives an absent value when the text is not a number`() {
        assertEquals(true, holds("number(code) is none"))
        assertEquals(false, holds("number(code) > 0"))
        assertEquals(true, holds("number(label) is none", "label" to ExText("12.5x")))
        assertEquals(true, holds("number(label) == 12.5", "label" to ExText("12.5")))
        assertEquals(true, holds("number(label) > 3 and number(label) < 13", "label" to ExText("12.5")))
    }

    @Test
    fun `the reader of a word type gives the word, or an absent value`() {
        assertEquals(true, holds("tier(tierText) == \"gold\""))
        assertEquals(true, holds("tier(tierText) is none", "tierText" to ExText("bronze")))
        assertEquals(true, holds("tier(tierText) is some"))
    }

    @Test
    fun `an absent argument gives an absent result without running the function`() {
        val absent = arrayOf<Pair<String, ExValue?>>("note" to null)
        assertEquals(true, holds("length(note) is none", *absent))
        assertEquals(false, holds("length(note) > 0", *absent))
        assertEquals(true, holds("lowercase(note) == none", *absent))
    }

    @Test
    fun `starts with, ends with, and contains are exact and case-sensitive`() {
        assertEquals(true, holds("code starts with \"ABC\""))
        assertEquals(false, holds("code starts with \"abc\""))
        assertEquals(true, holds("code ends with \"12\""))
        assertEquals(false, holds("code ends with \"ABC\""))
        assertEquals(true, holds("code contains \"C-1\""))
        assertEquals(false, holds("code contains \"c-1\""))
        assertEquals(true, holds("not (code contains \"zz\")"))
    }

    @Test
    fun `matches must match the whole text`() {
        assertEquals(true, holds("code matches \"[A-Z]+-[0-9]+\""))
        assertEquals(false, holds("code matches \"[A-Z]+\""))
        assertEquals(true, holds("code matches \"ABC.*\""))
    }

    @Test
    fun `like uses percent and underscore`() {
        assertEquals(true, holds("code like \"ABC%\""))
        assertEquals(true, holds("code like \"A_C-1_\""))
        assertEquals(false, holds("code like \"ABC\""))
        assertEquals(true, holds("code like \"%12\""))
        assertEquals(true, holds("label like \"a.b\\\\%\"", "label" to ExText("a.b%")))
        assertEquals(false, holds("label like \"a.b\\\\%\"", "label" to ExText("a.b!")))
    }

    @Test
    fun `an absent operand makes a text test false`() {
        val absent = arrayOf<Pair<String, ExValue?>>("note" to null)
        assertEquals(false, holds("note starts with \"x\"", *absent))
        assertEquals(false, holds("note matches \"x\"", *absent))
        assertEquals(true, holds("not (note like \"x\")", *absent))
    }

    /** The resolver leaves a `many` of values unresolved, so the test is written by hand: `this.tags contains <word>`, as a text test of two operands. */
    private fun membership(word: String, tags: ExValue?): Boolean? {
        val field = Field(RecordValue(Subject("Coupon")), "Coupon", "tags", VType.CollS("text"), false)
        val test = Compare(CompareOp.EQ, Call("operator contains", listOf(field, Literal("text", word)), VType.Bool, false), Literal("boolean", "true"))
        val c = Conditions(Model(Parser.parse(spec)))
        return Evaluator(c).holds(Example(listOf(coupon("tags" to tags))), 0, test)
    }

    @Test
    fun `contains on a many of values is membership`() {
        assertEquals(true, membership("honors", ExMany(listOf(ExText("honors"), ExText("late")))))
        assertEquals(false, membership("honor", ExMany(listOf(ExText("honors"), ExText("late")))))
        assertEquals(false, membership("x", ExMany(emptyList())))
        assertEquals(true, membership("7.0", ExMany(listOf(ExText("7.0")))))
    }

    @Test
    fun `the resolver reads a many of texts, and the evaluator decides the test on the collection of the example`() {
        assertEquals(true, holds("tags contains \"honors\""))
        assertEquals(false, holds("tags contains \"other\""))
        assertEquals(false, holds("tags is empty"))
        assertEquals(true, holds("tags is empty", "tags" to ExMany(emptyList())))
        assertEquals(true, holds("tags is not empty"))
    }

    @Test
    fun `a pattern that is not a regular expression cannot be decided`() {
        assertNull(holds("code matches \"[\""))
    }
}
