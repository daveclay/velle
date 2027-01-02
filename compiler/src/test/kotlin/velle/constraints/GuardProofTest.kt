package velle.constraints

import velle.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * A guard is any condition a rule's body provably makes false (checks.md V2, V4, V16). The compiler asks the solver,
 * through the translation of the body, whether the rule's condition can still hold for its record after the body
 * runs, so the answer does not depend on how the guard is spelled. Each test is one spelling, or one body that does
 * not leave its condition and is refused.
 */
class GuardProofTest {

    private fun diagnostics(source: String): List<String> = Validator.validate(source).map { diagnostic -> diagnostic.toString() }

    private fun assertValidates(source: String) = assertEquals(emptyList(), diagnostics(source), source)

    private fun refusals(code: String, source: String): List<String> = diagnostics(source).filter { diagnostic -> diagnostic.startsWith("[$code]") }

    // ── the guards the spelling-based proof knew, still accepted ─────────────

    @Test
    fun `a flag the body sets to true is a guard`() = assertValidates("""
        shape Account as act {
            note: text
        }

        shape Deposit as act {
            account: one Account
            applied: boolean initially false
        }

        shape UnappliedDeposit = Deposit where not applied

        rule ApplyDeposit when UnappliedDeposit after commit, Hourly {
            account.note = "deposit applied"
            this.applied = true
        }
    """.trimIndent())

    @Test
    fun `a record the body creates for this is a guard`() = assertValidates("""
        shape Receipt as act {
            total: decimal
        }

        shape ReceiptEmail {
            receipt: one Receipt
        }

        shape UnemailedReceipt = Receipt where not exists ReceiptEmail for this

        rule EmailReceipt when UnemailedReceipt after commit, Hourly {
            ReceiptEmail from { receipt: this }
        }
    """.trimIndent())

    @Test
    fun `deleting the record is a guard`() = assertValidates("""
        shape Draft as act {
            body: text
            abandoned: boolean
        }

        shape AbandonedDraft = Draft where abandoned and not (body is empty)

        rule SweepDraft when AbandonedDraft after commit, Hourly {
            delete this
        }
    """.trimIndent())

    // ── guards the spelling-based proof refused ──────────────────────────────

    /** The spelling Reference §18 "How to write one" offers, a field absent until the body sets it (OQ177). */
    @Test
    fun `a field absent until the body sets it is a guard`() = assertValidates("""
        shape Account as act {
            note: text
        }

        shape Deposit as act {
            account: one Account
            appliedOn: DateTime?
        }

        shape UnappliedDeposit = Deposit where appliedOn is none

        rule ApplyDeposit when UnappliedDeposit after commit, Hourly {
            account.note = "deposit applied"
            this.appliedOn = now
        }
    """.trimIndent())

    /** The quarantine rule of OQ53's "V2, through it V16": a guard through a refinement over an inverse collection's `is not empty`. */
    @Test
    fun `a refinement over an inverse collection the body adds to is a guard`() = assertValidates("""
        shape StockLot as act {
            code: text
            recalled: boolean
        }

        shape Quarantine as act {
            lot: one StockLot
            reason: text
        }

        shape RecalledLot = StockLot where recalled

        shape QuarantinedLot = StockLot where quarantines is not empty

        rule QuarantineRecalled when (RecalledLot where this is not QuarantinedLot) {
            Quarantine from { lot: this, reason: "recalled" }
        }
    """.trimIndent())

    /** Reference §18's rate limit: a reminder sent today is inside the three-day window, so the guard is false after the body. */
    @Test
    fun `a time window the created record falls in is a guard`() = assertValidates("""
        shape Invoice as act {
            due: Date
        }

        shape Reminder {
            invoice: one Invoice
            sentOn: Date
        }

        shape OverdueInvoice = Invoice where due < today

        rule RemindOverdue
            when (OverdueInvoice where not exists (Reminder where invoice == this and sentOn > today - 3 days))
            on Daily {
            Reminder from { invoice: this, sentOn: today }
        }
    """.trimIndent())

    /** A condition over a shape several shapes take with `is` holds records of each taker; the proof is asked once per taker. */
    private fun asks(noticeFor: String) = """
        shape Ask {
            note: text
        }

        shape Build is Ask {}
        shape Removal is Ask {}

        shape Notice {
            about: one Ask?
        }

        shape Unnoticed = Ask where not exists (Notice where about == this)

        shape Report as act {
            build: one Build
        }

        rule TellOwner when Unnoticed on Hourly {
            Notice from { about: $noticeFor }
        }
    """.trimIndent()

    @Test
    fun `a guard over a shape several shapes take is proven for each of them`() = assertValidates(asks("this"))

    @Test
    fun `a guard over a shape several shapes take is refused when the body makes the record for another one`() {
        val source = asks("(if note == \"x\" then this else none)")
        val v2 = refusals("V2", source)
        assertEquals(1, v2.size, "got: ${diagnostics(source)}")
        assertTrue("for example a Build" in v2.single(), v2.single())
    }

    // ── bodies that do not leave their condition ─────────────────────────────

    private fun remind(doneValue: String) = """
        shape Task as act {
            title: text
            urgent: boolean
            done: boolean initially false
        }

        shape OpenTask = Task where not done

        shape Reminder {
            task: one Task
        }

        rule Remind when OpenTask after commit, Daily {
            done = $doneValue
            Reminder from { task: this }
        }
    """.trimIndent()

    @Test
    fun `setting the flag back to false is refused with the record that stays`() {
        assertEquals(
            listOf("[V2] rule 'Remind' never leaves its trigger state, so it would fire again for the same record: for example a Task with " +
                "done false still meets its condition after the body runs; make the body change what its condition reads so the condition " +
                "becomes false, for example by creating the record a 'not exists' waits for or by setting the field the condition tests (Reference §18)",
                "[V16] rule 'Remind' fires from what it creates itself, round and round, and never makes its own condition false; guard it so it fires once per record (Reference §18)"),
            diagnostics(remind("false")),
        )
    }

    @Test
    fun `setting the flag to a value that may be false is refused with the record that stays`() {
        val v2 = refusals("V2", remind("urgent"))
        assertEquals(1, v2.size, "got: ${diagnostics(remind("urgent"))}")
        assertTrue("for example a Task with " in v2.single() && "urgent false" in v2.single(), v2.single())
    }

    @Test
    fun `setting the flag to true is a guard`() = assertValidates(remind("true"))

    /**
     * Every statement of a body reads the state before the body (`RuleFiring.execute` evaluates them all before
     * `CommitProcessor` applies any), so `marked = ready` stores the `ready` the record had before `ready = true`. The
     * guard `not marked` stays true for a record that was not ready, and the proof must say so.
     */
    private val readsTheStateBefore = """
        shape Job {
            ready: boolean
            marked: boolean
        }

        shape UnmarkedJob = Job where not marked

        rule Mark when UnmarkedJob on Daily {
            ready = true
            marked = ready
        }
    """.trimIndent()

    @Test
    fun `a statement reads the state before the body, not what an earlier statement wrote`() {
        val v2 = refusals("V2", readsTheStateBefore)
        assertEquals(1, v2.size, "got: ${diagnostics(readsTheStateBefore)}")
        assertTrue("for example a Job with " in v2.single() && "ready false" in v2.single(), v2.single())
    }

    @Test
    fun `the runtime stores the value a statement read before the body`() {
        val model = Model(Parser.parse(readsTheStateBefore))
        val system = VelleSystem(model)
        system.scope {
            val job = system.envelope.seed("Job", mapOf("ready" to Value.VBool(false), "marked" to Value.VBool(false)))
            system.commitProcessor.applyWithNothingFired(system.ruleFiring.mutationsOf(model.rules.getValue("Mark"), job))
            assertEquals(Value.VBool(true), system.instance(job)?.fields?.get("ready"))
            assertEquals(Value.VBool(false), system.instance(job)?.fields?.get("marked"))
        }
    }

    @Test
    fun `a body that creates a record its guard does not wait for is refused`() {
        val source = """
            shape Deposit as act {
                amount: decimal
                applied: boolean initially false
            }

            shape UnappliedDeposit = Deposit where not applied

            shape Application {
                deposit: one Deposit
            }

            rule Apply when UnappliedDeposit on Hourly {
                Application from { deposit: this }
            }
        """.trimIndent()
        assertEquals(1, refusals("V2", source).size, "got: ${diagnostics(source)}")
    }

    @Test
    fun `a creation inside a for each is refused with an order the loop runs no times for`() {
        val source = """
            shape Order as act {
                total: decimal
            }

            shape Line as act {
                order: one Order
                sku: text
            }

            shape Shipment {
                order: one Order
                line: one Line
            }

            shape UnshippedOrder = Order where not exists Shipment for this

            rule Ship when UnshippedOrder on Hourly {
                for each line in lines {
                    Shipment from { order: this, line: line }
                }
            }
        """.trimIndent()
        val v2 = refusals("V2", source)
        assertEquals(1, v2.size, "got: ${diagnostics(source)}")
        assertTrue("for example an Order still meets its condition after the body runs" in v2.single(), v2.single())
    }
}
