package velle.prover.tableau

import velle.prover.conditions.Conditions
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import velle.Model
import velle.Parser

/**
 * The shortcut of the V38 question for a body that leaves the condition alone. When the condition that the question is about reads the same values before and after the
 * commit of the rule, the record cannot move into the condition, even when the checker cannot reason about the condition itself (here, a count that sits in arithmetic).
 * The shortcut does not apply when the body writes or creates something that the condition reads.
 */
class UnchangedConditionTest {
    private fun spec(extra: String) = """
        shape Rx as act {
            allowed: integer
            flagged: boolean initially false
            remaining: integer = allowed + 1 - count(Fill for this)
            lastOn: Date? = latest(Fill for this by filledOn).filledOn
        }
        shape Fill {
            rx: one Rx
            filledOn: Date
        }
        shape Note {
            rx: one Rx
        }
        shape Task {
            rx: one Rx
        }
        shape Refillable = Rx where remaining > 0 and lastOn is some and lastOn <= today - 25 days and not exists Task for this
        shape Unnoted = Rx where not exists Note for this
        rule QueueRefill when Refillable on Daily {
            Task for this
        }
        $extra
    """

    private fun take(text: String, rule: String, entered: String): TakingInAnswer {
        val model = Model(Parser.parse(text.trimIndent()))
        return BodyQuestions(Conditions(model, readHeld = true)).takesOwnRecordInto(rule, model.rules.getValue(entered).condition)
    }

    @Test
    fun `a body that creates an unrelated record cannot move the record into a condition with a count`() {
        val text = spec("rule AlertNote when Unnoted on Hourly { Note for this }")
        assertEquals(TakingInAnswer.ProvenCannot, take(text, "AlertNote", "QueueRefill"))
    }

    @Test
    fun `a body that writes a field that the condition does not read cannot move the record into the condition`() {
        val text = spec("rule Mark when Unnoted on Hourly { flagged = true }")
        assertEquals(TakingInAnswer.ProvenCannot, take(text, "Mark", "QueueRefill"))
    }

    @Test
    fun `a body that creates a record that the condition counts does not take the shortcut`() {
        val text = spec("rule AddFill when Unnoted on Hourly { Fill from { rx: this, filledOn: today } }")
        assertIs<TakingInAnswer.CouldNotTell>(take(text, "AddFill", "QueueRefill"))
    }

    @Test
    fun `a body that writes a field that the condition reads does not take the shortcut`() {
        val text = spec("rule Raise when Unnoted on Hourly { allowed = allowed + 5 }")
        assertIs<TakingInAnswer.CanTakeIn>(take(text, "Raise", "QueueRefill"))
    }
}
