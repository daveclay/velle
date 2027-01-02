package velle.prover.tableau

import velle.prover.conditions.Conditions
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import velle.Model
import velle.Parser

/**
 * A `latest(...)` over a collection that the new record owns, in the guard question and the V38 question. Right after a rule creates an attempt, no response points at the
 * attempt, so Velle's runtime reads the latest response as absent, and a field of the absent response is absent too. The refusal checks still stop at such a selection.
 */
class LatestOfNewRecordTest {
    private fun spec(extra: String) = """
        shape Order as act {
            name: text
        }
        shape Attempt {
            order: one Order
        }
        shape Response {
            attempt: one Attempt
            outcome: text
            respondedOn: DateTime
        }
        shape Completed = Attempt where exists Response for this {
            verdict: text = latest(Response for this by respondedOn).outcome
        }
        shape Approved = Completed where verdict == "approved"
        shape Open = Order where not exists Attempt for this
        shape Unapproved = Order where exists Attempt for this and not exists (Approved where order == this)
        shape Approving = Order where exists (Approved where order == this)
        shape Silent = Attempt where latest(Response for this by respondedOn).outcome == none
        shape Verdictless = Order where exists (Silent where order == this)
        rule Start when Open on Hourly {
            Attempt from { order: this }
        }
        $extra
    """

    private fun take(text: String, rule: String, entered: String): TakingInAnswer {
        val model = Model(Parser.parse(text.trimIndent()))
        return BodyQuestions(Conditions(model, readHeld = true)).takesOwnRecordInto(rule, model.rules.getValue(entered).condition)
    }

    @Test
    fun `a condition that needs a response is proven out of reach for a new attempt`() {
        val text = spec("rule Done when Approving on Hourly { name = \"done\" }")
        assertEquals(TakingInAnswer.ProvenCannot, take(text, "Start", "Done"))
    }

    @Test
    fun `a condition that is met by an absent latest response is reached, and the run confirms it`() {
        val text = spec("rule Quiet when Verdictless on Hourly { name = \"quiet\" }")
        val answer = take(text, "Start", "Quiet")
        assertIs<TakingInAnswer.CanTakeIn>(answer, answer.toString())
        assertEquals("Order", answer.base)
    }

    @Test
    fun `a condition that forbids an approved attempt is reached by a new attempt that has no response`() {
        val text = spec("rule Calm when Unapproved on Hourly { name = \"calm\" }")
        val answer = take(text, "Start", "Calm")
        assertIs<TakingInAnswer.CanTakeIn>(answer, answer.toString())
    }

    @Test
    fun `the guard question finds that a new attempt without a response leaves the order waiting`() {
        val text = """
            shape Order as act {
                name: text
            }
            shape Attempt {
                order: one Order
            }
            shape Response {
                attempt: one Attempt
                outcome: text
                respondedOn: DateTime
            }
            shape Approved = Attempt where latest(Response for this by respondedOn).outcome == "approved"
            shape Waiting = Order where not exists (Approved where order == this)
            rule Start when Waiting on Hourly {
                Attempt from { order: this }
            }
        """.trimIndent()
        val answer = BodyQuestions(Conditions(Model(Parser.parse(text)), readHeld = true)).guardOf("Start")
        assertIs<GuardAnswer.NotGuarded>(answer, answer.toString())
    }

    @Test
    fun `a selection from a collection that the rule adds to still stops the question with its own reason`() {
        val text = """
            shape Order as act {
                name: text
            }
            shape Attempt {
                order: one Order
                requestedOn: DateTime
                amount: integer
            }
            shape Open = Order where not exists Attempt for this
            shape Charged = Order where latest(Attempt where order == this by requestedOn).amount > 5
            rule Start when Open on Hourly {
                Attempt from { order: this, requestedOn: now, amount: 9 }
            }
            rule Bill when Charged on Hourly {
                name = "x"
            }
        """.trimIndent()
        val model = Model(Parser.parse(text))
        val answer = BodyQuestions(Conditions(model, readHeld = true)).takesOwnRecordInto("Start", model.rules.getValue("Bill").condition)
        assertIs<TakingInAnswer.CouldNotTell>(answer, answer.toString())
        assertTrue("that the rule adds to" in answer.reason, answer.reason)
    }
}
