package velle.rules

import velle.*
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * When a rule fires a second time, and when the compiler refuses a rule that would
 * (Reference §11, "When a rule fires again"). Each spec here is an example on that
 * page, spelled the same.
 */
class RuleFiresAgainTest {

    private fun errorCodes(spec: String) = Validator.validate(spec).filter { diagnostic -> !diagnostic.advisory }.map { diagnostic -> diagnostic.code }

    private fun system(spec: String): VelleSystem {
        val errors = Validator.validate(spec).filter { diagnostic -> !diagnostic.advisory }
        check(errors.isEmpty()) { errors.toString() }
        return VelleSystem(Model(Parser.parse(spec)))
    }

    private fun VelleSystem.accept(shape: String, vararg fields: Pair<String, Any?>): Long =
        assertIs<CommitResult.Accepted>(commit(shape, fields.toMap()), "refused").id

    private val delinquency = """
        shape Member as act {
            name: text
            balance: decimal initially 0
            flaggedOn: DateTime?
        }

        shape Entry as act {
            member: one Member
            amount: decimal
        }

        shape DelinquencyNotice {
            member: one Member
        }

        shape Delinquent = Member where balance < 0

        rule Post when Entry {
            member.balance = member.balance + amount
        }

        rule FlagDelinquent when Delinquent {
            this.flaggedOn = now
            DelinquencyNotice from { member: this }
        }
    """.trimIndent()

    @Test
    fun `a body that changes its own record, which stays in the condition, does not fire the rule again`() {
        val system = system(delinquency)
        system.scope {
            val ada = system.accept("Member", "name" to "Ada")
            system.accept("Entry", "member" to ada, "amount" to (-50).toBigDecimal())
            assertEquals(1, system.instancesOf("DelinquencyNotice").size, "one firing at the entry into Delinquent")
            system.accept("Entry", "member" to ada, "amount" to (-20).toBigDecimal())
            assertEquals(1, system.instancesOf("DelinquencyNotice").size, "still delinquent: no new entry, no new firing")
        }
    }

    @Test
    fun `a record that leaves the condition and enters again fires the rule again`() {
        val system = system(delinquency)
        system.scope {
            val ada = system.accept("Member", "name" to "Ada")
            system.accept("Entry", "member" to ada, "amount" to (-50).toBigDecimal())
            system.accept("Entry", "member" to ada, "amount" to 80.toBigDecimal())
            system.accept("Entry", "member" to ada, "amount" to (-40).toBigDecimal())
            assertEquals(2, system.instancesOf("DelinquencyNotice").size, "two entries into Delinquent, two firings")
        }
    }

    private val billing = """
        shape Order as act {
            total: decimal
        }

        shape Invoice {
            order: one Order
        }

        shape Receipt {
            invoice: one Invoice
        }

        rule Bill when Order {
            Invoice from { order: this }
        }

        rule SendReceipt when Invoice {
            Receipt from { invoice: this }
        }
    """.trimIndent()

    @Test
    fun `a chain of rules over different conditions fires each rule once`() {
        val system = system(billing)
        system.scope {
            system.accept("Order", "total" to 10.toBigDecimal())
            assertEquals(1, system.instancesOf("Invoice").size)
            assertEquals(1, system.instancesOf("Receipt").size)
        }
    }

    private val reminders = """
        shape Invoice as act {
            due: Date
        }

        shape Reminder {
            invoice: one Invoice
            sentOn: Date
        }

        shape Unreminded = Invoice where due < today and not exists (Reminder where invoice == this)

        rule Remind when Unreminded on Daily {
            Reminder from { invoice: this, sentOn: today }
        }
    """.trimIndent()

    @Test
    fun `a scheduled rule whose body takes its record out of the condition fires once for the record`() {
        val system = system(reminders)
        system.scope { system.accept("Invoice", "due" to LocalDate.of(2025, 12, 1)) }
        system.tick("Daily")
        system.advanceDays(1)
        system.tick("Daily")
        assertEquals(1, system.instancesOf("Reminder").size, "the second tick finds the reminder and does not fire")
    }

    @Test
    fun `a scheduled rule with no guard fires at every tick for every record in its condition`() {
        val spec = """
            shape Invoice as act {
                due: Date
            }

            shape Nag {
                invoice: one Invoice
                sentOn: Date
            }

            shape Overdue = Invoice where due < today

            rule SendNag when Overdue on Daily {
                Nag from { invoice: this, sentOn: today }
            }
        """.trimIndent()
        val system = system(spec)
        system.scope { system.accept("Invoice", "due" to LocalDate.of(2025, 12, 1)) }
        system.tick("Daily")
        system.advanceDays(1)
        system.tick("Daily")
        assertEquals(2, system.instancesOf("Nag").size, "one nag per tick while the invoice is overdue")
    }

    @Test
    fun `a scheduled rule with a guard its body never makes false is refused`() {
        val spec = """
            shape Invoice as act {
                due: Date
            }

            shape Reminder {
                invoice: one Invoice
                sentOn: Date
            }

            shape Note {
                invoice: one Invoice
            }

            shape Unreminded = Invoice where due < today and not exists (Reminder where invoice == this)

            rule Remind when Unreminded on Daily {
                Note from { invoice: this }
            }
        """.trimIndent()
        assertEquals(listOf("V2"), errorCodes(spec))
    }

    @Test
    fun `a rule whose body creates a record that meets its own condition is refused`() {
        val spec = """
            shape Ticket as act {
                title: text
            }

            rule Copy when Ticket {
                Ticket from { title: title }
            }
        """.trimIndent()
        assertEquals(listOf("V16"), errorCodes(spec))
    }

    @Test
    fun `two rules that each create the other's trigger are refused even when the data would end the loop`() {
        val spec = """
            shape Ping as act {
                note: text
                fromReply: boolean initially false
            }

            shape Pong {
                ping: one Ping
            }

            shape OriginalPing = Ping where not fromReply

            rule Reply when Ping {
                Pong from { ping: this }
            }

            rule ReReply when (Pong where ping is OriginalPing) {
                Ping from { note: "again", fromReply: true }
            }
        """.trimIndent()
        assertEquals(listOf("V16"), errorCodes(spec))
    }

    @Test
    fun `a loop that keeps creating new records is stopped and nothing it wrote is kept`() {
        val spec = """
            shape Task as act {
                title: text
                previous: one Task?
            }

            shape LastTask = Task where not exists (Task where previous == this)

            rule FollowUp when LastTask {
                Task from { title: "follow up", previous: this }
            }
        """.trimIndent()
        val system = system(spec)
        val error = assertFailsWith<VelleRuntimeError> { system.commit("Task", mapOf("title" to "first")) }
        assertTrue(error.message!!.contains("cascade depth exceeded"), error.message)
        assertEquals(0, system.instancesOf("Task").size, "the whole transaction rolled back, the act included")
    }
}
