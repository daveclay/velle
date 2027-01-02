package velle.prover.tableau

import velle.prover.conditions.Conditions
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import velle.Model
import velle.Parser

/**
 * A write through a link that may lead back to the record that a condition reads, in the guard question and the V38 question. The question splits into two cases: the link
 * leads to the record (the condition reads the written value), and the link leads to another record (the condition is unchanged). An answer of "guarded" or "cannot" needs
 * both cases. The refusal checks still stop at such a write.
 */
class AliasedWriteTest {
    // These tests port the tableau's own questions from Velle, so the helper runs without the witness search (`witness = null`). The tests of the search are in BodyQuestionsWitnessTest.
    private fun questions(text: String) = BodyQuestions(Conditions(Model(Parser.parse(text.trimIndent())), readHeld = true), witness = null)

    private fun take(text: String, rule: String, entered: String): TakingInAnswer {
        val model = Model(Parser.parse(text.trimIndent()))
        return BodyQuestions(Conditions(model, readHeld = true), witness = null).takesOwnRecordInto(rule, model.rules.getValue(entered).condition)
    }

    private fun account(rule: String) = """
        shape Account as act {
            balance: decimal
            partner: one Account
            flagged: boolean initially false
        }
        shape Overdrawn = Account where balance < 0 and not flagged
        $rule
    """

    @Test
    fun `a rule that flags the record is a guard whatever the partner is`() {
        val spec = account("rule WarnPartner when Overdrawn on Hourly { flagged = true\n partner.balance = 100 }")
        assertEquals(GuardAnswer.Guarded, questions(spec).guardOf("WarnPartner"))
    }

    @Test
    fun `without the flag the rule is not a guard, and the run confirms an example`() {
        val spec = account("rule WarnPartner when Overdrawn on Hourly { partner.balance = 100 }")
        val answer = questions(spec).guardOf("WarnPartner")
        assertIs<GuardAnswer.NotGuarded>(answer, answer.toString())
    }

    @Test
    fun `a write that may lead back and sets a value inside the condition is not a guard`() {
        val spec = account("rule WarnPartner when Overdrawn on Hourly { partner.balance = -5 }")
        val answer = questions(spec).guardOf("WarnPartner")
        assertIs<GuardAnswer.NotGuarded>(answer, answer.toString())
    }

    private val loyalty = """
        shape Join as act { name: text }
        shape Member {
            referrer: one Member?
            tier: text initially "basic"
        }
        shape Purchase as act {
            member: one Member
            amount: decimal
        }
        shape Qualified = Purchase where amount >= 100
        shape VipPurchase = Purchase where member.tier == "gold"
        rule PromoteReferrer when (Qualified where member.referrer is some) {
            member.referrer.tier = "advocate"
        }
        rule ThankVip when VipPurchase { amount = amount }
    """

    @Test
    fun `a promotion of the referrer cannot take the purchase into a gold member's purchases`() {
        assertEquals(TakingInAnswer.ProvenCannot, take(loyalty, "PromoteReferrer", "ThankVip"))
    }

    private val tiers = """
        shape Account as act {
            tier: text initially "basic"
            partner: one Account
            seen: boolean initially false
        }
        shape Gold = Account where tier == "gold"
        shape Plain = Account where not seen and tier == "basic"
        rule Promote when Plain on Hourly {
            partner.tier = "gold"
        }
        rule Celebrate when Gold on Hourly { seen = true }
    """

    @Test
    fun `a write that reaches the record only when the partner is the record takes the record in, and the run confirms`() {
        val answer = take(tiers, "Promote", "Celebrate")
        assertIs<TakingInAnswer.CanTakeIn>(answer, answer.toString())
    }

    @Test
    fun `the same write is not a guard of the condition that the write sets`() {
        val answer = questions(tiers).guardOf("Promote")
        assertIs<GuardAnswer.NotGuarded>(answer, answer.toString())
    }
}
