package velle.prover.tableau

import velle.prover.conditions.Conditions
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import velle.Model
import velle.Parser

/**
 * The short creation `Shape for x` in the guard question and the V38 question. `Reminder for this` means `Reminder from { task: this }`, where `task` is the one stored
 * field of `Reminder` that holds a record of the target's shape. Both questions follow the short form exactly as they follow the long form, and the confirming run of a
 * rule reads the short form too. The refusal checks still stop at the short form (the snapshot of the examples shows that nothing changed there).
 */
class ShortCreationTest {
    private fun questions(spec: String) = BodyQuestions(Conditions(Model(Parser.parse(spec.trimIndent())), readHeld = true))

    private fun guard(spec: String, rule: String): GuardAnswer = questions(spec).guardOf(rule)

    private fun take(spec: String, rule: String, entered: String): TakingInAnswer {
        val model = Model(Parser.parse(spec.trimIndent()))
        return BodyQuestions(Conditions(model, readHeld = true)).takesOwnRecordInto(rule, model.rules.getValue(entered).condition)
    }

    private val remind = """
        shape Task as act {
            title: text
        }
        shape Reminder {
            task: one Task
        }
        shape Unreminded = Task where not exists Reminder for this
        rule Remind when Unreminded on Hourly {
            Reminder for this
        }
    """

    @Test
    fun `a short creation that fills the link of the condition is a guard`() {
        assertEquals(GuardAnswer.Guarded, guard(remind, "Remind"))
    }

    @Test
    fun `the long form of the same creation gives the same answer`() {
        val long = remind.replace("{\n            Reminder for this", "{\n            Reminder from { task: this }")
        assertEquals(GuardAnswer.Guarded, guard(long, "Remind"))
    }

    @Test
    fun `a short creation that the condition does not wait for is not a guard, and the run confirms the example`() {
        val spec = """
            shape Task as act {
                title: text
                done: boolean initially false
            }
            shape Reminder {
                task: one Task
            }
            shape OpenTask = Task where not done
            rule Remind when OpenTask on Hourly {
                Reminder for this
            }
        """
        val answer = guard(spec, "Remind")
        assertIs<GuardAnswer.NotGuarded>(answer, answer.toString())
    }

    @Test
    fun `a short creation with a field of its own is read like the long form`() {
        val spec = """
            shape Task as act {
                title: text
            }
            shape Reminder {
                task: one Task
                sentOn: DateTime
            }
            shape Unreminded = Task where not exists Reminder for this
            rule Remind when Unreminded on Hourly {
                Reminder for this sentOn: now
            }
        """
        assertEquals(GuardAnswer.Guarded, guard(spec, "Remind"))
    }

    @Test
    fun `a short creation for a record that a link reaches fills the field for that record's shape`() {
        val spec = """
            shape Patient as act {
                name: text
            }
            shape Visit as act {
                patient: one Patient
            }
            shape Greeting {
                patient: one Patient
            }
            shape UngreetedVisit = Visit where not exists Greeting for this.patient
            rule Greet when UngreetedVisit on Hourly {
                Greeting for this.patient
            }
        """
        assertEquals(GuardAnswer.Guarded, guard(spec, "Greet"))
    }

    private val takingIn = """
        shape Task as act {
            title: text
        }
        shape Reminder {
            task: one Task
        }
        shape Thanks {
            task: one Task
        }
        shape Reminded = Task where exists Reminder for this
        shape Titled = Task where title == "x"
        shape Unreminded = Task where not exists Reminder for this
        rule Remind when Unreminded on Hourly {
            Reminder for this
        }
        rule Thank when Reminded on Hourly {
            Thanks for this
        }
        rule Retitle when Titled on Hourly {
            Thanks for this
        }
    """

    @Test
    fun `a short creation takes the record into a condition that waits for the new record, and the run confirms it`() {
        val answer = take(takingIn, "Remind", "Thank")
        assertIs<TakingInAnswer.CanTakeIn>(answer, answer.toString())
        assertEquals("Task", answer.base)
    }

    @Test
    fun `a short creation cannot take the record into a condition that reads another field`() {
        assertEquals(TakingInAnswer.ProvenCannot, take(takingIn, "Remind", "Retitle"))
    }

    @Test
    fun `two fields that take the record leave the short creation unread`() {
        val spec = """
            shape Task as act {
                title: text
            }
            shape Link {
                first: one Task
                second: one Task
            }
            shape Unlinked = Task where not exists Link for this
            rule Make when Unlinked on Hourly {
                Link for this
            }
        """
        val answer = guard(spec, "Make")
        assertIs<GuardAnswer.CouldNotTell>(answer, answer.toString())
        assertTrue("fields of the Link" in answer.reason, answer.reason)
    }
}
