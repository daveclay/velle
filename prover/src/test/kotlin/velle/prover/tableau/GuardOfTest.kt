package velle.prover.tableau

import velle.prover.conditions.Conditions
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import velle.Model
import velle.Parser

/**
 * The guard question, `BodyQuestions.guardOf`, on the specs of Velle's GuardProofTest (the compiler's check V2). Each test names the number that the test has in
 * GuardProofTest. Test 13 there checks the runtime and has no counterpart here.
 *
 * Where the body effects of today cannot follow a body, the test expects the honest answer of today, CouldNotTell, and names what Velle expects and which effect
 * the next step adds. Each such test fails when the effect is added, so that the test is then rewritten to Velle's answer.
 */
class GuardOfTest {
    // These tests port the tableau's own questions from Velle, so the helper runs without the witness search (`witness = null`). The tests of the search are in BodyQuestionsWitnessTest.
    private fun guard(spec: String, rule: String, assumed: AssumedConstraints = AssumedConstraints.AtTheRulesMoment): GuardAnswer =
        BodyQuestions(Conditions(Model(Parser.parse(spec.trimIndent())), readHeld = true), witness = null).guardOf(rule, assumed)

    private fun assertGuarded(spec: String, rule: String) {
        assertEquals(GuardAnswer.Guarded, guard(spec, rule), rule)
    }

    private fun notGuarded(spec: String, rule: String, assumed: AssumedConstraints = AssumedConstraints.AtTheRulesMoment): GuardAnswer.NotGuarded {
        val answer = guard(spec, rule, assumed)
        assertIs<GuardAnswer.NotGuarded>(answer, answer.toString())
        return answer
    }

    private fun couldNotTell(spec: String, rule: String, mentions: String): GuardAnswer.CouldNotTell {
        val answer = guard(spec, rule)
        assertIs<GuardAnswer.CouldNotTell>(answer, answer.toString())
        assertTrue(mentions in answer.reason, answer.reason)
        return answer
    }

    // ── Guards (tests 1 to 7 and 11 of GuardProofTest) ──

    @Test
    fun `1 a flag the body sets to true is a guard`() {
        assertGuarded(
            """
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
            """,
            "ApplyDeposit",
        )
    }

    @Test
    fun `2 a record the body creates for this is a guard`() {
        assertGuarded(
            """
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
            """,
            "EmailReceipt",
        )
    }

    @Test
    fun `3 deleting the record is a guard`() {
        assertGuarded(
            """
            shape Draft as act {
                body: text
                abandoned: boolean
            }
            shape AbandonedDraft = Draft where abandoned and not (body is empty)
            rule SweepDraft when AbandonedDraft after commit, Hourly {
                delete this
            }
            """,
            "SweepDraft",
        )
    }

    @Test
    fun `3b deleting the record together with another statement is a guard`() {
        assertGuarded(
            """
            shape Draft as act {
                body: text
                abandoned: boolean
                swept: boolean
            }
            shape AbandonedDraft = Draft where abandoned and not (body is empty)
            rule SweepDraft when AbandonedDraft after commit, Hourly {
                this.swept = true
                delete this
            }
            """,
            "SweepDraft",
        )
    }

    @Test
    fun `3c deleting another record that the condition does not read leaves the record in the condition, so the rule is not guarded`() {
        notGuarded(
            """
            shape Note as act {
                words: text
            }
            shape Draft as act {
                note: one Note
                abandoned: boolean
            }
            shape AbandonedDraft = Draft where abandoned
            rule SweepNote when AbandonedDraft after commit, Hourly {
                delete this.note
            }
            """,
            "SweepNote",
        )
    }

    @Test
    fun `3e deleting the record that an optional link leads to leaves the link absent, which is a guard`() {
        assertGuarded(
            """
            shape Shelf as act {
                label: text
            }
            shape Note as act {
                shelf: one Shelf?
                words: text
            }
            rule DropShelf when (Note where shelf is some) after commit, Hourly {
                delete shelf
            }
            """,
            "DropShelf",
        )
    }

    @Test
    fun `3f deleting a record of the shape that the condition counts is not followed`() {
        couldNotTell(
            """
            shape Shelf as act {
                label: text
            }
            shape Note as act {
                shelf: one Shelf?
                words: text
            }
            shape Shelved = Note where shelf is some and count(Shelf) > 0
            rule DropShelf when Shelved after commit, Hourly {
                delete shelf
            }
            """,
            "DropShelf", "collection of Shelf",
        )
    }

    @Test
    fun `3d a delete inside a for each block is not certain, so the record is not shown to be guarded`() {
        val answer = guard(
            """
            shape Draft as act {
                abandoned: boolean
            }
            shape AbandonedDraft = Draft where abandoned
            rule SweepDraft when AbandonedDraft after commit, Hourly {
                for each d in Draft {
                    delete this
                }
            }
            """,
            "SweepDraft",
        )
        assertTrue(answer !is GuardAnswer.Guarded, answer.toString())
    }

    @Test
    fun `4 a field absent until the body sets it is a guard`() {
        assertGuarded(
            """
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
            """,
            "ApplyDeposit",
        )
    }

    @Test
    fun `5 a refinement over an inverse collection the body adds to is a guard`() {
        assertGuarded(
            """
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
            """,
            "QuarantineRecalled",
        )
    }

    @Test
    fun `6 a time window the created record falls in is a guard`() {
        assertGuarded(
            """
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
            """,
            "RemindOverdue",
        )
    }

    /** A condition over a shape several shapes take with `is` holds records of each taker; the question is asked once for each taker. */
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
    """

    @Test
    fun `7 a guard over a shape several shapes take is proven for each of them`() {
        assertGuarded(asks("this"), "TellOwner")
    }

    // ── Bodies that do not leave their condition (tests 8, 9, 10, 12, 14, 15) ──

    /**
     * Test 8. Velle expects NotGuarded, with an example that names a Build. Today the answer is CouldNotTell, and the cause is not one of the effects that the note
     * lists: the creation gives `about` the value `if note == "x" then this else none`, a choice between a record and an absent value, and the tableau finds no clash
     * but reasons about a comparison with such a choice only as an opaque part, so no checked example comes out. The gap is in the reasoning about a conditional
     * record value inside a collection filter. When the tableau reads such a value, this test expects NotGuarded.
     */
    @Test
    fun `8 a body that makes the record for another shape is not a guard, shown by an Ask whose note is not x`() {
        val answer = notGuarded(asks("(if note == \"x\" then this else none)"), "TellOwner")
        val shown = answer.example.toString()
        assertTrue("note=\"x\"" !in shown, shown)
    }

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
    """

    @Test
    fun `9 setting the flag back to false is refused with the record that stays`() {
        val answer = notGuarded(remind("false"), "Remind")
        assertTrue("done=false" in answer.example.toString(), answer.example.toString())
    }

    @Test
    fun `10 setting the flag to a value that may be false is refused with the record that stays`() {
        val answer = notGuarded(remind("urgent"), "Remind")
        assertTrue("urgent=false" in answer.example.toString() && "done=false" in answer.example.toString(), answer.example.toString())
    }

    @Test
    fun `11 setting the flag to true is a guard`() {
        assertGuarded(remind("true"), "Remind")
    }

    /** Every statement of a body reads the state before the body, so `marked = ready` stores the `ready` that the record had before `ready = true`. */
    @Test
    fun `12 a statement reads the state before the body, not what an earlier statement wrote`() {
        val answer = notGuarded(
            """
            shape Job {
                ready: boolean
                marked: boolean
            }
            shape UnmarkedJob = Job where not marked
            rule Mark when UnmarkedJob on Daily {
                ready = true
                marked = ready
            }
            """,
            "Mark",
        )
        assertTrue("ready=false" in answer.example.toString(), answer.example.toString())
    }

    // Test 13 of GuardProofTest checks that the runtime stores the value read before the body. The test has no counterpart here.

    @Test
    fun `14 a body that creates a record its guard does not wait for is refused`() {
        notGuarded(
            """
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
            """,
            "Apply",
        )
    }

    /** Test 15. Velle expects NotGuarded, with an order that has no lines, so that the loop runs no times. */
    @Test
    fun `15 a creation inside a for each is refused with an order the loop runs no times for`() {
        val answer = notGuarded(
            """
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
            """,
            "Ship",
        )
        assertEquals("Order", answer.base)
    }

    private val flagged = """
        shape Draft as act {
            published: boolean initially false
            reviewed: boolean initially false
        }
        shape Comment as act {
            draft: one Draft
            seen: boolean initially false
        }
        shape UnpublishedDraft = Draft where not published
    """

    @Test
    fun `15b a block over an empty source does nothing, so the rest of the body decides and the record stays`() {
        val answer = notGuarded(
            flagged + """
            rule Mark when UnpublishedDraft after commit, Hourly {
                this.reviewed = true
                for each c in comments {
                    c.seen = true
                }
            }
            """,
            "Mark",
        )
        assertEquals("Draft", answer.base)
    }

    @Test
    fun `15c a block that writes nothing the condition reads leaves the rest of the body to decide, which is a guard`() {
        assertGuarded(
            flagged + """
            rule Publish when UnpublishedDraft after commit, Hourly {
                this.published = true
                for each c in comments {
                    c.seen = true
                }
            }
            """,
            "Publish",
        )
    }

    @Test
    fun `15d a block that may run and writes a field the condition reads could not be told, even when the rest of the body guards`() {
        val answer = guard(
            """
            shape Draft as act {
                published: boolean initially false
                pending: boolean initially true
            }
            shape Comment as act {
                draft: one Draft
            }
            shape Waiting = Draft where pending and not published
            rule Publish when Waiting after commit, Hourly {
                this.published = true
                for each c in comments {
                    c.draft.pending = true
                }
            }
            """,
            "Publish",
        )
        assertIs<GuardAnswer.CouldNotTell>(answer, answer.toString())
        assertTrue("pending" in answer.reason, answer.reason)
    }

    @Test
    fun `15e a block that writes what the condition reads is not shown to be a guard`() {
        val answer = guard(
            """
            shape Draft as act {
                published: boolean initially false
            }
            shape Comment as act {
                draft: one Draft
            }
            shape UnpublishedDraft = Draft where not published
            rule Publish when UnpublishedDraft after commit, Hourly {
                this.published = true
                for each c in comments {
                    c.draft.published = false
                }
            }
            """,
            "Publish",
        )
        assertIs<GuardAnswer.CouldNotTell>(answer, answer.toString())
    }

    @Test
    fun `15f a block over a range that runs no times is read by the run`() {
        val answer = guard(
            """
            shape Draft as act {
                published: boolean initially false
            }
            shape Note as act {
                draft: one Draft
            }
            shape UnpublishedDraft = Draft where not published
            rule Mark when UnpublishedDraft after commit, Hourly {
                for each n from 1 to 0 {
                    Note from { draft: this }
                }
            }
            """,
            "Mark",
        )
        assertIs<GuardAnswer.NotGuarded>(answer, answer.toString())
    }

    // ── A creation that the body names with `as` ──

    private val named = """
        shape Member as act {
            name: text
        }
        shape AccountReview {
            member: one Member
        }
        shape AuditEntry {
            member: one Member
            review: one AccountReview
        }
        shape Flag {
            member: one Member
        }
    """

    @Test
    fun `16 a named creation that a later creation points at is followed, and the guard is the named record`() {
        assertGuarded(
            named + """
            shape Unreviewed = Member where not exists (AccountReview where member == this)
            rule OpenReview when Unreviewed after commit, Hourly {
                AccountReview from { member: this } as review
                AuditEntry from { member: this, review: review }
            }
            """,
            "OpenReview",
        )
    }

    @Test
    fun `16b the later creation that holds the name can be the guard, because the condition reads only its other field`() {
        assertGuarded(
            named + """
            shape Unaudited = Member where not exists (AuditEntry where member == this)
            rule OpenReview when Unaudited after commit, Hourly {
                AuditEntry from { member: this, review: review }
                AccountReview from { member: this } as review
            }
            """,
            "OpenReview",
        )
    }

    @Test
    fun `16c a body that names a record but leaves the condition alone is not a guard, and the run confirms the example`() {
        val answer = notGuarded(
            named + """
            shape Unflagged = Member where not exists (Flag where member == this)
            rule OpenReview when Unflagged after commit, Hourly {
                AccountReview from { member: this } as review
                AuditEntry from { member: this, review: review }
            }
            """,
            "OpenReview",
        )
        assertEquals("Member", answer.base)
    }

    @Test
    fun `16e a created field that the checker cannot read is harmless when the condition does not read the field`() {
        assertGuarded(
            """
            shape Member as act {
                name: text
            }
            shape AccountReview {
                member: one Member
            }
            shape AuditEntry {
                member: one Member
                review: one AccountReview
                note: text
            }
            shape Unreviewed = Member where not exists (AccountReview where member == this)
            rule OpenReview when Unreviewed after commit, Hourly {
                AccountReview from { member: this } as review
                AuditEntry from { member: this, review: review, note: "review opened for ${'$'}{name}" }
            }
            """,
            "OpenReview",
        )
    }

    @Test
    fun `16d a condition that reads the field that holds the name cannot be settled, and the answer is could not tell`() {
        val answer = guard(
            named + """
            shape Unaudited = Member where not exists (AuditEntry where member == this and review is some)
            rule OpenReview when Unaudited after commit, Hourly {
                AccountReview from { member: this } as review
                AuditEntry from { member: this, review: review }
            }
            """,
            "OpenReview",
        )
        assertIs<GuardAnswer.CouldNotTell>(answer, answer.toString())
    }

    // ── The default about constraints ──

    private val topUp = """
        shape Account {
            balance: decimal
            paused: boolean
        }
        never (Account where balance < -50)
        shape Overdrawn = Account where balance < 0 and not paused
        rule TopUp when Overdrawn on Daily {
            balance = balance + 50
        }
    """

    @Test
    fun `16 the top up rule is not guarded when no constraint is assumed, with an example that the never forbids`() {
        // The purpose of the test is Velle's reading of V2, which assumes no constraint, so the test passes None. The default now assumes the constraints of the rule's moment.
        val answer = notGuarded(topUp, "TopUp", AssumedConstraints.None)
        assertTrue("balance=-" in answer.example.toString(), answer.example.toString())
    }

    @Test
    fun `17 the top up rule is guarded when every constraint is assumed`() {
        assertEquals(GuardAnswer.Guarded, guard(topUp, "TopUp", AssumedConstraints.All))
    }

    @Test
    fun `18 the top up rule is guarded when the one constraint is named by its number`() {
        assertEquals(GuardAnswer.Guarded, guard(topUp, "TopUp", AssumedConstraints.Only(setOf(1))))
    }

    @Test
    fun `19 naming a constraint that the spec does not declare is could not tell`() {
        assertIs<GuardAnswer.CouldNotTell>(guard(topUp, "TopUp", AssumedConstraints.Only(setOf(2))))
    }

    @Test
    fun `20 a rule that fires when a record leaves its condition is could not tell`() {
        val answer = guard(
            """
            shape Account {
                balance: decimal
            }
            shape Overdrawn = Account where balance < 0
            rule Notify when leaving Overdrawn on Daily {
                balance = 0
            }
            """,
            "Notify",
        )
        assertIs<GuardAnswer.CouldNotTell>(answer)
    }

    @Test
    fun `a rule over every record that creates another record of its shape is not guarded, though the run of its cascade never ends`() {
        // V16's RuleFiresAgainTest: the cascade of Copy never ends, so the run that confirms follows only the rule's own commit.
        notGuarded(
            """
            shape Ticket as act {
                title: text
            }

            rule Copy when Ticket {
                Ticket from { title: title }
            }
            """,
            "Copy",
            AssumedConstraints.None,
        )
    }
}
