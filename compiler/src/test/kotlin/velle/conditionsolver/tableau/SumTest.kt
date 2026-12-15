package velle.conditionsolver.tableau

import velle.conditionsolver.conditions.Conditions
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import velle.Model
import velle.Parser

class SumTest {
    private val base = """
        act Invoice {
          customer: text
          total: decimal = sum(items, price)
          paid: decimal = sum(payments, amount)
          balance: decimal = total - paid
        }
        act Item {
          invoice: one Invoice
          price: decimal
        }
        act Payment {
          invoice: one Invoice
          amount: decimal
        }
    """.trimIndent()

    private val positivePayments = "never (Payment where amount <= 0)"
    private val positiveItems = "never (Item where price <= 0)"

    private fun probe(
        extra: String,
        predicate: String,
        use: ProhibitionUse = ProhibitionUse.ALL,
        useSumFacts: Boolean = true,
    ): Verdict {
        val conditions = Conditions(Model(Parser.parse("$base\n$extra\nshape Probe = Invoice where $predicate")))
        return Tableau(conditions, prohibitionUse = use, useSumFacts = useSumFacts, closeCollections = false)
            .canHold("Invoice", conditions.expanded(conditions.refinement("Probe")!!.condition))
    }

    private fun explanation(verdict: Verdict): String = assertIs<Verdict.Contradictory>(verdict, verdict.lines().joinToString("\n")).explanation.joinToString(" ")

    private fun assertNoClash(verdict: Verdict) = assertIs<Verdict.NoClashFound>(verdict, verdict.lines().joinToString("\n"))

    @Test
    fun `positive amounts from a prohibition keep a sum from going below zero`() {
        for (use in listOf(ProhibitionUse.BETWEEN_COMMITS, ProhibitionUse.ALL)) {
            val text = explanation(probe(positivePayments, "sum(payments, amount) < 0", use))
            println(text)
            assertTrue(Regex("sum\\(.*, amount\\) >= 0 \\* count\\(").containsMatchIn(text), text)
            assertTrue("every Payment has amount > 0 (prohibition 1)" in text, text)
        }
        assertNoClash(probe(positivePayments, "sum(payments, amount) < 0", ProhibitionUse.OFF))
        assertNoClash(probe(positivePayments, "sum(payments, amount) >= 0"))
    }

    @Test
    fun `a rule that assigns the amount takes the limit away between commits but not in settled states`() {
        val rule = positivePayments + """
            shape Adjustment { payment: one Payment }
            rule Zero when Adjustment { payment.amount = 0 }
        """
        assertNoClash(probe(rule, "sum(payments, amount) < 0", ProhibitionUse.BETWEEN_COMMITS))
        assertIs<Verdict.Contradictory>(probe(rule, "sum(payments, amount) < 0", ProhibitionUse.ALL))
        // A rule that creates payments does not move a prohibition about the amount of one payment.
        val creating = positivePayments + """
            shape Pay { invoice: one Invoice }
            rule Charge when Pay { Payment from { invoice: invoice, amount: 5 } }
        """
        assertIs<Verdict.Contradictory>(probe(creating, "sum(payments, amount) < 0", ProhibitionUse.BETWEEN_COMMITS))
    }

    @Test
    fun `a sum that is not below zero is still a possible condition`() {
        assertNoClash(probe(positivePayments, "sum(payments, amount) > 5"))
        assertNoClash(probe(positivePayments, "sum(payments, amount) == 0"))
    }

    @Test
    fun `an empty collection adds up to zero when both limits are known`() {
        val both = "$positivePayments\nnever (Payment where amount >= 1000)"
        val text = explanation(probe(both, "count(payments) == 0 and sum(payments, amount) > 0"))
        println(text)
        assertTrue(Regex("sum\\(.*, amount\\) <= 1000 \\* count\\(").containsMatchIn(text), text)
        // With a lower limit alone, an empty collection could still add up to a positive total as far as the facts say.
        assertNoClash(probe(positivePayments, "count(payments) == 0 and sum(payments, amount) > 0"))
        assertNoClash(probe(both, "count(payments) >= 1 and sum(payments, amount) > 0"))
    }

    @Test
    fun `one known element makes a positive sum strictly positive`() {
        val text = explanation(probe(positivePayments, "count(payments) >= 1 and sum(payments, amount) <= 0"))
        println(text)
        assertTrue("sum(" in text && "amount" in text, text)
        assertNoClash(probe(positivePayments, "sum(payments, amount) <= 0"))
        assertNoClash(probe(positivePayments, "count(payments) >= 1 and sum(payments, amount) <= 1"))
    }

    @Test
    fun `a part of the filter gives the limit even with prohibitions off`() {
        val verdict = probe("", "sum(payments where amount > 0, amount) < 0", ProhibitionUse.OFF)
        val text = explanation(verdict)
        println(text)
        assertTrue("from the filter of the collection" in text, text)
        // A filter that does not bound the amount gives nothing.
        assertNoClash(probe("", "sum(payments where amount != 3, amount) < 0", ProhibitionUse.OFF))
        // A part that reads another record is not used.
        assertNoClash(probe("", "sum(payments where invoice.customer == \"a\", amount) < 0", ProhibitionUse.OFF))
    }

    @Test
    fun `an upper limit bounds the sum from above`() {
        val text = explanation(probe("never (Payment where amount > 100)", "count(payments) == 0 and sum(payments, amount) > 0"))
        println(text)
        assertNoClash(probe("never (Payment where amount > 100)", "sum(payments, amount) > 1000"))
    }

    @Test
    fun `a derived balance cannot exceed the total when payments are positive`() {
        // balance = total - paid, and paid is the sum of the payments, so a balance above the total needs a negative sum.
        val text = explanation(probe(positivePayments, "balance > total"))
        println(text)
        assertTrue("sum(" in text && "amount" in text, text)
        assertNoClash(probe("", "balance > total"))
        // With positive items as well, a paid invoice with a positive total and a payment is not forced to be settled.
        assertNoClash(probe("$positivePayments\n$positiveItems", "balance <= 0 and total > 0"))
        // Elements of the sketch: one item and a zero total clash.
        assertIs<Verdict.Contradictory>(probe(positiveItems, "count(items) >= 1 and total <= 0"))
    }

    @Test
    fun `an absent field adds nothing to a sum`() {
        val optional = """
            act Invoice { customer: text }
            act Payment { invoice: one Invoice
                          amount: decimal? }
            never (Payment where amount <= 0)
            shape Probe = Invoice where
        """.trimIndent()
        fun check(predicate: String): Verdict {
            val conditions = Conditions(Model(Parser.parse("$optional $predicate")))
            return Tableau(conditions, closeCollections = false).canHold("Invoice", conditions.expanded(conditions.refinement("Probe")!!.condition))
        }
        // Every amount that is present is positive, and an absent amount adds nothing, so the total is never negative.
        assertIs<Verdict.Contradictory>(check("sum(payments, amount) < 0"))
        // A payment may have no amount, so one payment does not make the total positive.
        assertNoClash(check("count(payments) >= 1 and sum(payments, amount) <= 0"))
    }

    @Test
    fun `a side question that reads another sum gives up on that sum and ends`() {
        val spec = """
            act Refund { payment: one Payment
                         amount: decimal }
            act Payment { invoice: one Invoice
                          amount: decimal }
            never (Refund where amount <= 0)
            never (Payment where amount < sum(refunds, amount))
        """.trimIndent()
        val conditions = Conditions(Model(Parser.parse("$base\n$spec\nshape Probe = Invoice where sum(payments, amount) < 0")))
        val tableau = Tableau(conditions, closeCollections = false)
        val verdict = tableau.canHold("Invoice", conditions.expanded(conditions.refinement("Probe")!!.condition))
        // The lower limit of a payment would need the limit of the refunds, which is given up, so no fact about the payments exists.
        assertNoClash(verdict)
        assertTrue(tableau.stats.sideQuestions > 0)
        assertEquals(0, tableau.stats.couldNotTell)
    }

    @Test
    fun `without any limit the behaviour is the one without sum facts`() {
        for (predicate in listOf("sum(payments, amount) < 0", "count(payments) == 0 and sum(payments, amount) > 0", "balance > total")) {
            val with = probe("", predicate)
            val without = probe("", predicate, useSumFacts = false)
            assertEquals(with.kind, without.kind, predicate)
            assertNoClash(with)
        }
    }
}
