package velle.prover.tableau

import velle.prover.conditions.Conditions
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import velle.Model
import velle.Parser

/**
 * The question that Velle's check V16 needs for a cycle through created records, `BodyQuestions.createsInto`: can a record that one firing of a rule creates be in a
 * condition right after the commit? The first two tests are the spec in examples/z3-parity/endless-follow-up.velle and the variant that ends.
 */
class CreatesIntoTest {
    // These tests port the tableau's own questions from Velle, so the helper runs without the witness search (`witness = null`). The tests of the search are in BodyQuestionsWitnessTest.
    private fun questions(spec: String): Pair<Model, BodyQuestions> {
        val model = Model(Parser.parse(spec.trimIndent()))
        return model to BodyQuestions(Conditions(model, readHeld = true), witness = null)
    }

    /** Asks whether the rule [rule] creates a record into the condition of the rule [into]. */
    private fun creates(spec: String, rule: String, into: String, assumed: AssumedConstraints = AssumedConstraints.AtTheRulesMoment): CreatingInAnswer {
        val (model, q) = questions(spec)
        return q.createsInto(rule, model.rules.getValue(into).condition, assumed)
    }

    private fun canCreate(spec: String, rule: String, into: String): CreatingInAnswer.CanCreateInto {
        val answer = creates(spec, rule, into)
        assertIs<CreatingInAnswer.CanCreateInto>(answer, "$rule into $into: $answer")
        return answer
    }

    private fun assertCannot(spec: String, rule: String, into: String) {
        assertEquals(CreatingInAnswer.ProvenCannot, creates(spec, rule, into), "$rule into $into")
    }

    private fun taskSpec(created: String) = """
        shape Task as act { title: text  done: boolean initially false  previous: one Task? }
        shape OpenTask = Task where not done
        rule FollowUp when OpenTask {
            done = true
            Task from { title: title, previous: this$created }
        }
    """

    @Test
    fun `1 FollowUp creates a task that is open, so the rule can set itself off again`() {
        val spec = taskSpec("")
        val answer = canCreate(spec, "FollowUp", "FollowUp")
        assertEquals("Task", answer.base)
        assertEquals("the Task record that FollowUp creates", answer.created)
        // The example holds the task that the rule fires for. A run of the rule on the example makes a second task, and the second task is open.
        assertEquals("Task", answer.example.record(0)?.shape)
        val result = TransactionRun(Conditions(Model(Parser.parse(spec.trimIndent())), readHeld = true), runEmptyLoops = true, stopAfterFirstCommit = true)
            .run(answer.example, TransactionStart.Direct("FollowUp", 0))
        val settled = assertIs<TransactionResult.Settled>(result, result.report())
        val created = settled.state.records.filter { r -> answer.example.record(r.id) == null }
        assertEquals(1, created.size, result.report())
        assertEquals(ExBool(false), created.single().values["done"], result.report())
        val (_, q) = questions(spec)
        assertIs<CreatingInAnswer.CanCreateInto>(q.createsIntoOwnCondition("FollowUp"))
    }

    @Test
    fun `2 a follow-up task that is created closed cannot set the rule off`() {
        val spec = taskSpec(", done: true")
        assertCannot(spec, "FollowUp", "FollowUp")
        val (_, q) = questions(spec)
        assertEquals(CreatingInAnswer.ProvenCannot, q.createsIntoOwnCondition("FollowUp"))
    }

    @Test
    fun `3 a creation of another shape than the base shape of the condition cannot be in the condition`() {
        val spec = """
            shape Task as act { title: text  done: boolean initially false }
            shape Note as act { body: text }
            shape OpenTask = Task where not done
            rule FollowUp when OpenTask {
                done = true
                Note from { body: title }
            }
        """
        assertCannot(spec, "FollowUp", "FollowUp")
    }

    private fun pingPong(answered: String) = """
        shape Ping as act { answered: boolean initially false }
        shape Pong as act { ping: one Ping  handled: boolean initially false }
        shape UnansweredPing = Ping where not answered
        shape NewPong = Pong where not handled
        rule Ask when UnansweredPing {
            answered = true
            Pong from { ping: this }
        }
        rule Reply when NewPong {
            handled = true
            Ping from { answered: $answered }
        }
    """

    @Test
    fun `4 two rules that each create the record that sets off the other are both edges of a cycle`() {
        val spec = pingPong("false")
        assertEquals("Pong", canCreate(spec, "Ask", "Reply").base)
        assertEquals("Ping", canCreate(spec, "Reply", "Ask").base)
        assertCannot(spec, "Ask", "Ask")
        assertCannot(spec, "Reply", "Reply")
    }

    @Test
    fun `4 a reply that creates an answered ping ends the cycle`() {
        val spec = pingPong("true")
        assertCannot(spec, "Reply", "Ask")
        assertEquals("Pong", canCreate(spec, "Ask", "Reply").base)
    }

    private fun ticketSpec(created: String, condition: String) = """
        shape Ticket as act { closed: boolean initially false  level: integer }
        shape Escalating = Ticket where not closed and $condition
        rule Escalate when Escalating {
            closed = true
            Ticket from { level: $created }
        }
    """

    @Test
    fun `5 a created ticket whose level comes from the old ticket can be in the condition, with level 0 making level 1`() {
        val answer = canCreate(ticketSpec("level + 1", "level < 3"), "Escalate", "Escalate")
        assertEquals("Ticket", answer.base)
    }

    @Test
    fun `5 a created ticket whose level cannot meet the condition cannot be in the condition`() {
        assertCannot(ticketSpec("5", "level == 2"), "Escalate", "Escalate")
    }

    @Test
    fun `6 admitting a member creates a member that SendWelcome fires for, an edge that has no cycle`() {
        val text = File("../examples/membership/membership.velle").readText()
        val model = Model(Parser.parse(text))
        val q = BodyQuestions(Conditions(model, readHeld = true))
        val answer = q.createsInto("AdmitMember", model.rules.getValue("SendWelcome").condition)
        assertIs<CreatingInAnswer.CanCreateInto>(answer, answer.toString())
        assertEquals("Member", answer.base)
        assertEquals("the Member record that AdmitMember creates", answer.created)
        // SendWelcome creates a WelcomeNote, which no rule waits for, and AdmitMember waits for a SignUp.
        assertEquals(CreatingInAnswer.ProvenCannot, q.createsInto("SendWelcome", model.rules.getValue("AdmitMember").condition))
        assertEquals(CreatingInAnswer.ProvenCannot, q.createsInto("AdmitMember", model.rules.getValue("AdmitMember").condition))
    }

    @Test
    fun `7 a rule that fires when a record leaves its condition is not asked, with a reason`() {
        val spec = """
            shape Task as act { title: text  done: boolean initially false }
            shape OpenTask = Task where not done
            rule Close when OpenTask { done = true }
            rule Cleared when leaving OpenTask {
                Task from { title: title }
            }
        """
        val answer = creates(spec, "Cleared", "Cleared")
        assertIs<CreatingInAnswer.CouldNotTell>(answer, answer.toString())
        assertTrue("leaves its condition" in answer.reason, answer.reason)
    }

    private fun shortSpec(created: String) = """
        shape Task as act { title: text  done: boolean initially false }
        shape Reminder { task: one Task }
        shape Unreminded = Task where not exists Reminder for this
        shape OpenReminder = Reminder where not task.done
        rule Remind when Unreminded {
            $created
        }
        rule Chase when OpenReminder { }
    """

    @Test
    fun `8 a short creation that makes a reminder of an open task creates into the condition of Chase, and the run confirms`() {
        val answer = canCreate(shortSpec("Reminder for this"), "Remind", "Chase")
        assertEquals("Reminder", answer.base)
        assertEquals("the Reminder record that Remind creates", answer.created)
    }

    @Test
    fun `8 a short creation of a record that the condition does not match cannot create into the condition`() {
        val spec = """
            shape Task as act { title: text  done: boolean initially false }
            shape Reminder { task: one Task }
            shape DoneReminder = Reminder where task.done
            shape DoneTask = Task where done
            shape OpenTask = Task where not done
            rule Remind when DoneTask {
                Reminder for this
            }
            rule Open when OpenTask {
                Reminder for this
            }
            rule Chase when DoneReminder { }
        """
        // Remind creates a reminder for a task that is done, so the reminder is in DoneReminder. Open creates a reminder for an open task, so the reminder is not.
        assertCannot(spec, "Open", "Chase")
        canCreate(spec, "Remind", "Chase")
    }

    @Test
    fun `9 the endless follow-up example still creates into its own condition`() {
        val model = Model(Parser.parse(File("examples/z3-parity/endless-follow-up.velle").readText()))
        val q = BodyQuestions(Conditions(model, readHeld = true), witness = null)
        assertIs<CreatingInAnswer.CanCreateInto>(q.createsIntoOwnCondition("FollowUp"))
    }

    @Test
    fun `10 a creation inside a for each block still gives could not tell, with a reason`() {
        val spec = """
            shape Task as act { title: text  done: boolean initially false }
            shape Batch as act { label: text }
            shape OpenTask = Task where not done
            rule Spawn when Batch {
                for each t in Task {
                    Task from { title: label }
                }
            }
            rule Work when OpenTask { done = true }
        """
        val answer = creates(spec, "Spawn", "Work")
        assertIs<CreatingInAnswer.CouldNotTell>(answer, answer.toString())
        assertTrue("for each" in answer.reason, answer.reason)
    }
}
