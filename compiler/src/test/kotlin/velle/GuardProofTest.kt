package velle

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
        act Account {
            note: text
        }

        act Deposit {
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
        act Receipt {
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
        act Draft {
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
        act Account {
            note: text
        }

        act Deposit {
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
        act StockLot {
            code: text
            recalled: boolean
        }

        act Quarantine {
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
        act Invoice {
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

        act Report {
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
        act Task {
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
            listOf("[V2] rule 'Remind' would fire again for the same record and change it again: for example a Task with done false " +
                "still meets its condition after the body runs, and firing again creates another Reminder; give the rule a condition its " +
                "body makes false, such as a 'not exists' of the Reminder it creates, so it fires once per record (Reference §18)",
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
            act Deposit {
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
            act Order {
                total: decimal
            }

            act Line {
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

    // ── which rules V2 asks: every rule that can fire again, whatever its condition's spelling ──

    /** A rule on a schedule whose condition has no part written with `not`, and whose body makes a record each time. */
    private val snapshotEveryMonth = """
        act Drug {
            schedule: integer
        }

        shape Controlled = Drug where schedule >= 2

        shape Snapshot {
            drug: one Drug
            takenOn: Date
        }

        rule TakeSnapshot when Controlled on Monthly {
            Snapshot from { drug: this, takenOn: today }
        }
    """.trimIndent()

    @Test
    fun `a rule with no not part that makes a record each time it fires is refused with the record it makes again`() {
        val v2 = refusals("V2", snapshotEveryMonth)
        assertEquals(1, v2.size, "got: ${diagnostics(snapshotEveryMonth)}")
        assertTrue("would fire again for the same record and change it again: for example a Drug with schedule " in v2.single(), v2.single())
        assertTrue("firing again creates another Snapshot" in v2.single(), v2.single())
    }

    /** The guard `examples/pharmacy/pharmacy.velle` gives `SnapshotControlled`: once per day it was taken, a condition the body makes false. */
    @Test
    fun `a snapshot taken once per day is a guard`() = assertValidates(snapshotEveryMonth.replace(
        "rule TakeSnapshot when Controlled on Monthly {",
        "rule TakeSnapshot when (Controlled where not exists (Snapshot where drug == this and takenOn == today)) on Monthly {",
    ))

    // ── a second firing that changes nothing ─────────────────────────────────

    @Test
    fun `a field set to a constant every night repeats harmlessly`() = assertValidates("""
        shape Member {
            name: text
            reviewed: boolean initially false
        }

        rule Review when Member on Nightly {
            this.reviewed = true
        }
    """.trimIndent())

    /** `ScoreEngagement` in `examples/membership/membership.velle`: a second firing writes the count the field already holds. */
    @Test
    fun `a score recomputed from a count every night repeats harmlessly`() = assertValidates("""
        shape Member {
            name: text
            engagementScore: double initially 0
        }

        act Visit {
            member: one Member
            minutes: integer
        }

        rule ScoreEngagement when Member on Nightly {
            this.engagementScore = count(visits)
        }
    """.trimIndent())

    private fun countVisit(declaration: String) = """
        shape Member {
            name: text
            visitCount: long initially 0$declaration
        }

        act Visit {
            member: one Member
            minutes: integer
        }

        rule CountVisit when Visit on commit, Hourly {
            member.visitCount = member.visitCount + 1
        }
    """.trimIndent()

    /** `CountVisit` in `examples/membership/membership.velle`: each firing adds one again, and the field says the business accepts it. */
    @Test
    fun `a repeat into a field declared tolerates duplication passes`() = assertValidates(countVisit(" tolerates duplication"))

    @Test
    fun `a repeat that adds to a field again is refused with the field it changes`() {
        val source = countVisit("")
        val v2 = refusals("V2", source)
        assertEquals(1, v2.size, "got: ${diagnostics(source)}")
        assertTrue("firing again changes 'Member.visitCount' from " in v2.single(), v2.single())
        assertTrue("declare 'visitCount' with 'tolerates duplication' (Reference §19)" in v2.single(), v2.single())
    }

    @Test
    fun `a repeat the translation cannot follow is refused as not proven`() {
        val source = """
            act Order {
                total: decimal
                reviewed: boolean initially false
            }

            act Line {
                order: one Order
                checked: boolean initially false
            }

            rule CheckLines when Order on Hourly {
                for each line in lines {
                    line.checked = true
                }
            }
        """.trimIndent()
        val v2 = refusals("V2", source)
        assertEquals(1, v2.size, "got: ${diagnostics(source)}")
        assertTrue("may fire again for the same record and change it again" in v2.single(), v2.single())
        assertTrue("cannot prove that firing it again changes nothing, because" in v2.single() && "for each" in v2.single(), v2.single())
    }

    /** `SuspendDelinquents` and `RestoreService` in `examples/membership/membership.velle`: mirror images, and each leaves its condition. */
    @Test
    fun `the two nightly suspension rules are both proven to leave their condition`() {
        val source = """
            shape Member {
                name: text
                balance: decimal initially 0
                suspended: boolean initially false
            }

            shape Delinquent = Member where balance < 0

            rule SuspendDelinquents when (Delinquent where not suspended) on Nightly {
                this.suspended = true
            }

            rule RestoreService when (Member where suspended and balance >= 0) on Nightly {
                this.suspended = false
            }
        """.trimIndent()
        assertValidates(source)
        val model = Model(Parser.parse(source))
        val prover = velle.translation.ConditionProver(model)
        for (name in listOf("SuspendDelinquents", "RestoreService")) {
            assertEquals(velle.translation.ConditionAnswer.Proven, prover.leavesItsCondition(model.rules.getValue(name)), name)
        }
    }

    private fun remindersOverTwoShapes(dated: String, refinements: String, rules: String) = """
        shape Site {
            name: text unique
        }

        shape SiteVisit {
            site: one Site
            due: Date
        }

        shape PlotInspection {
            site: one Site
            plot: text
            due: Date
        }

        shape Dated = $dated

        $refinements

        shape Reminder {
            about: one Dated
            sentOn: Date
        }

        $rules
    """.trimIndent()

    /** A reminder once per record, `not exists Reminder for this`, over one refinement per shape of a union. */
    @Test
    fun `a reminder once per record over a refinement of each shape is a guard`() = assertValidates(remindersOverTwoShapes(
        "SiteVisit or PlotInspection",
        "shape OverdueVisit = SiteVisit where due < today\nshape OverdueInspection = PlotInspection where due < today",
        "rule RemindOverdueVisit when (OverdueVisit where not exists Reminder for this) on Daily {\n    Reminder from { about: this, sentOn: today }\n}\n" +
            "rule RemindOverdueInspection when (OverdueInspection where not exists Reminder for this) on Daily {\n    Reminder from { about: this, sentOn: today }\n}",
    ))

    /** The same guard over a refinement of the union that reads `due`, which F1 refuses, leaves F1 the only refusal. */
    @Test
    fun `a reminder once per record over a refinement F1 refuses draws F1 alone`() {
        val source = remindersOverTwoShapes(
            "SiteVisit or PlotInspection",
            "shape Overdue = Dated where due < today",
            "rule RemindOverdue when (Overdue where not exists Reminder for this) on Daily {\n    Reminder from { about: this, sentOn: today }\n}",
        )
        assertEquals(listOf("F1"), diagnostics(source).map { diagnostic -> diagnostic.substringAfter("[").substringBefore("]") }.distinct(), diagnostics(source).toString())
    }
}
