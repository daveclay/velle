package velle.diagnostics

import velle.*
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ValidatorTest {

    private fun codes(source: String): List<String> = Validator.validate(source).map { it.code }
    private fun diags(source: String): List<Diagnostic> = Validator.validate(source)

    // ── the fixture is clean ─────────────────────────────────────────────────

    @Test
    fun `billing fixture validates with no diagnostics`() {
        val result = Validator.validate(File("../examples/billing/billing.velle").readText())
        assertEquals(emptyList(), result, "expected a clean fixture, got: $result")
    }

    // ── V29: a firing with no caller joins never induction ───────────────────

    private val shippingWithNightlyCancel = """
        shape Order as act { reference: text  placedOn: Date }
        shape Payment as act { order: one Order  paidOn: Date }
        shape UnpaidOrder = Order where not exists (payments)
        shape Cancellation as act { order: one Order  requestedOn: Date }
        shape CancelledOrder = Order where exists (cancellations)
        shape Shipment as act { order: one Order  shippedOn: Date }
        never (Shipment where order is CancelledOrder)
    """.trimIndent()

    @Test
    fun `V29 - a scheduled rule creating a record a constraint consults is refused`() {
        val src = shippingWithNightlyCancel + """

            rule CancelUnpaid
                when (UnpaidOrder where placedOn < today - 7 days and not exists (cancellations))
                on Nightly {
                Cancellation from { order: this, requestedOn: today }
            }
        """.trimIndent()
        val d = diags(src).filter { it.code == "V29" }
        assertEquals(1, d.size, "got: ${diags(src)}")
        assertEquals(
            "rule 'CancelUnpaid' creates a 'Cancellation' on the schedule Nightly, which no act sets off, and the 'never' " +
                "(Shipment where order is CancelledOrder) forbids that for a record the rule applies to, and these steps from " +
                "an empty system lead to such a firing: (1) an Order act with reference \"text 1\" and placedOn 1970-01-01; " +
                "(2) a Shipment act with shippedOn 2024-10-04 and order the Order from step 1; (3) the schedule Nightly ticks " +
                "at 1970-01-09T12:00. No act is there to be turned away, so the firing would be refused " +
                "at every tick. Say what happens to such a record: condition 'CancelUnpaid' so that the rule leaves the " +
                "record alone, or add a constraint under which the record cannot exist (Reference §21)",
            d.single().message)
    }

    @Test
    fun `V29 - a condition that the order has no shipment keeps the constraint`() {
        // a Shipment of the order would be one of its shipments, so the condition rules it out
        val src = shippingWithNightlyCancel + """

            rule CancelUnpaid
                when (UnpaidOrder where placedOn < today - 7 days and not exists (cancellations) and not exists (shipments))
                on Nightly {
                Cancellation from { order: this, requestedOn: today }
            }
        """.trimIndent()
        assertFalse(codes(src).contains("V29"), "got ${diags(src)}")
    }

    // ── V30: a constraint that reads the clock ───────────────────────────────

    private val permits = """
        shape Site as act { name: text }
        shape Permit as act { site: one Site  expiresOn: Date  issuedOn: Date }
        shape PermittedSite = Site where exists (Permit where site == this and expiresOn >= today)
        shape Planting as act { site: one Site  plantedOn: Date }
    """.trimIndent()

    @Test
    fun `V30 - a constraint reading the clock through a consulted refinement is refused`() {
        val src = permits + "\nnever (Planting where site is not PermittedSite)"
        val d = diags(src).filter { it.code == "V30" }
        assertEquals(1, d.size, "got: ${diags(src)}")
        assertTrue("never #1 (Planting where site is not PermittedSite) over Planting reads the clock" in d.single().message, d.single().message)
        assertTrue("state it on an act that is not stored" in d.single().message)
    }

    @Test
    fun `V30 - a constraint reading the clock directly is refused, as a requirement too`() {
        assertTrue(codes(permits + "\nnever (Planting where plantedOn > today)").contains("V30"))
        assertTrue(codes(permits + "\nPlanting requires plantedOn <= today").contains("V30"))
    }

    @Test
    fun `V30 - a refusal reads the clock once, at the request`() {
        val src = permits + """

            act PlantRequest { site: one Site  plantedOn: Date }
            never (PlantRequest where site is not PermittedSite)
            rule Record when PlantRequest { Planting from { site: site, plantedOn: plantedOn } }
        """.trimIndent()
        assertFalse(codes(src).contains("V30"), "got: ${diags(src)}")
    }

    // Reference §21, "Where the constraint is written decides which it is": one
    // business sentence, two placements. On the unstored act it is a
    // refusal and a past-due invoice stays an ordinary state; on the record it
    // is a constraint the books would age into, and V30 refuses it.
    private val invoiceSubmission = """
        shape Customer { name: text }
        act SubmitInvoice { customer: one Customer  dueOn: Date }
        shape Invoice { customer: one Customer  dueOn: Date }
        rule RecordInvoice when SubmitInvoice { Invoice from { customer: customer, dueOn: dueOn } }
    """.trimIndent()

    @Test
    fun `V30 - a due date in the past is refused on the transient request, and the past-due record is allowed`() {
        val src = invoiceSubmission + "\nnever (SubmitInvoice where dueOn < today)"
        assertEquals(emptyList(), diags(src), "got: ${diags(src)}")
        assertEquals(setOf(0), Validator(Model(Parser.parse(src))).doorNevers, "the refusal is door-checked")
    }

    @Test
    fun `V30 - the same sentence on the invoice record is a constraint the books would age into`() {
        val src = invoiceSubmission + "\nnever (Invoice where dueOn < today)"
        assertTrue(codes(src).contains("V30"), "got: ${diags(src)}")
    }

    @Test
    fun `V30 - a constraint comparing dates to each other does not read the clock`() {
        assertFalse(codes(permits + "\nnever (Permit where expiresOn < issuedOn)").contains("V30"))
    }

    @Test
    fun `V29 - an after-commit firing has no caller either`() {
        // the review is kept, so the record is still there when the rule fires after commit, in a transaction of its own
        val src = shippingWithNightlyCancel + """

            shape Review as act { order: one Order }
            rule CancelOnReview when (Review where order is UnpaidOrder) after commit {
                Cancellation from { order: order, requestedOn: today }
            }
        """.trimIndent()
        assertTrue(codes(src).contains("V29"), "got: ${diags(src)}")
    }

    @Test
    fun `V29 - a commit-triggered rule answers its act and is not refused here`() {
        val src = shippingWithNightlyCancel + """

            act Review { order: one Order }
            rule CancelOnReview when (Review where order is UnpaidOrder) {
                Cancellation from { order: order, requestedOn: today }
            }
        """.trimIndent()
        assertTrue(!codes(src).contains("V29"), "got: ${diags(src)}")
    }

    @Test
    fun `V29 - a refusal over an unstored act binds no tick - a scheduled rule creating a record it consults is allowed`() {
        val src = shippingWithNightlyCancel + """

            shape UsableOrder = Order where not exists (cancellations)
            act Ship { order: one Order }
            never (Ship where order is not UsableOrder)
            rule RecordShipment when Ship {
                Shipment from { order: order, shippedOn: today }
            }
            rule CancelUnpaid
                when (UnpaidOrder where placedOn < today - 7 days and not exists (cancellations))
                on Nightly {
                Cancellation from { order: this, requestedOn: today }
            }
        """.trimIndent()
        val v29 = diags(src).filter { it.code == "V29" }
        // the constraint over Shipment still refuses the nightly cancellation; the refusal over Ship does not join
        assertEquals(1, v29.size, "got: ${diags(src)}")
        assertTrue("(Shipment where order is CancelledOrder)" in v29.single().message, v29.single().message)
    }

    @Test
    fun `V29 - a scheduled rule creating a record no constraint consults is allowed`() {
        val src = shippingWithNightlyCancel + """

            shape Reminder { order: one Order  sentOn: Date }
            rule RemindUnpaid when (UnpaidOrder where not exists (reminders)) on Nightly {
                Reminder from { order: this, sentOn: today }
            }
        """.trimIndent()
        assertTrue(!codes(src).contains("V29"), "got: ${diags(src)}")
    }

    // ── foundations ──────────────────────────────────────────────────────────

    @Test
    fun `F1 - unknown relationship target`() {
        val src = """
            shape A {
                other: one Missing
            }
        """.trimIndent()
        assertTrue(codes(src).contains("F1"), "got: ${diags(src)}")
    }

    @Test
    fun `F1 - a filter over a shape the spec does not declare names only the names the author wrote`() {
        val src = """
            shape PickUp as act { fill: one Fill }
            shape VerifiedFill = Fill where exists (verifications where outcome == "approved")
            never (PickUp where fill is VerifiedFill)
        """.trimIndent()
        assertEquals(
            listOf(
                "[F1] 'PickUp.fill' relates to unknown shape 'Fill'",
                "[F1] unknown shape or refinement 'Fill'",
            ),
            diags(src).map { diagnostic -> "[${diagnostic.code}] ${diagnostic.message}" },
        )
    }

    private val fillAndPickUp = """
        shape Fill as act { fillNumber: integer }
        act PickUp { fill: one Fill }
    """.trimIndent()

    private fun printedMessages(source: String, code: String): List<String> =
        diags(source).filter { diagnostic -> diagnostic.code == code }.map { diagnostic -> diagnostic.message }

    @Test
    fun `F1 - exists naming a shape the spec does not declare draws one message, under a never over a refinement`() {
        val src = fillAndPickUp + """

            shape CounsellingDue = Fill where not exists Counselling for this
            never (PickUp where fill is CounsellingDue)
        """.trimIndent()
        // V18 (acts and their acts) cannot read the unknown shape, so whether every PickUp is answered is a notice, not an error.
        assertEquals(listOf("F1"), codes(src), "got: ${diags(src)}")
        assertEquals(listOf("V18"), Validator.notices(src).map { notice -> notice.code })
        assertEquals(listOf("exists names unknown shape 'Counselling'"), printedMessages(src, "F1"))
    }

    @Test
    fun `F1 - exists naming a shape the spec does not declare draws one message, in a never`() {
        val src = fillAndPickUp + "\nnever (PickUp where not exists Counselling for fill)"
        assertEquals(listOf("exists names unknown shape 'Counselling'"), printedMessages(src, "F1"))
    }

    @Test
    fun `F1 - exists naming a shape the spec does not declare draws one message, as a rule's guard`() {
        val src = fillAndPickUp + """

            shape Counsel as act { fill: one Fill }
            rule Note when (PickUp where not exists Counselling for fill) {
                Counsel from { fill: fill }
            }
        """.trimIndent()
        assertEquals(listOf("exists names unknown shape 'Counselling'"), printedMessages(src, "F1"))
    }

    @Test
    fun `F1 - the one record for a shape the spec does not declare draws one message, in a refinement`() {
        val src = fillAndPickUp + """

            shape CounsellingDue = Fill where (Counselling for this).given == false
            never (PickUp where fill is CounsellingDue)
        """.trimIndent()
        assertEquals(listOf("unknown shape 'Counselling'"), printedMessages(src, "F1"))
    }

    @Test
    fun `F1 - the one record for a shape the spec does not declare draws one message, in a never`() {
        val src = fillAndPickUp + "\nnever (PickUp where (Counselling for fill).given == false)"
        assertEquals(listOf("unknown shape 'Counselling'"), printedMessages(src, "F1"))
    }

    @Test
    fun `F1 - counting the records for a shape the spec does not declare names it where it is written`() {
        val src = fillAndPickUp + """

            shape CounsellingDue = Fill where count(Counselling for this) == 0
            never (PickUp where fill is CounsellingDue)
        """.trimIndent()
        assertEquals(listOf("unknown shape 'Counselling'"), printedMessages(src, "F1"))
    }

    @Test
    fun `F1 - counting the records for a shape the spec does not declare names it, in a never`() {
        val src = fillAndPickUp + "\nnever (PickUp where count(Counselling for fill) == 0)"
        assertEquals(listOf("unknown shape 'Counselling'"), printedMessages(src, "F1"))
    }

    @Test
    fun `F1 - counting the records for a shape the spec does not declare names it, in a derived property`() {
        val src = """
            shape Fill as act { fillNumber: integer }
            shape CountedFill = Fill where fillNumber > 0 {
                counsellings: integer = count(Counselling for this)
            }
        """.trimIndent()
        assertEquals(listOf("unknown shape 'Counselling'"), printedMessages(src, "F1"))
    }

    private fun printedDiagnostics(source: String): List<String> =
        diags(source).map { diagnostic -> "[${diagnostic.code}] ${diagnostic.message}" }

    @Test
    fun `F1 - a filter over a shape the spec does not declare draws one message, in a refinement`() {
        val src = """
            shape Fill as act { fillNumber: integer }
            shape CounsellingDue = Fill where not exists (Counselling where fill == this)
        """.trimIndent()
        assertEquals(listOf("[F1] unknown shape 'Counselling'"), printedDiagnostics(src))
    }

    @Test
    fun `F1 - a selector over a shape the spec does not declare draws one message, with its by`() {
        val src = """
            shape Fill as act { fillNumber: integer }
            shape CounsellingDue = Fill where first(Counselling where fill == this by givenOn) is none
        """.trimIndent()
        assertEquals(listOf("[F1] unknown shape 'Counselling'"), printedDiagnostics(src))
    }

    @Test
    fun `F1 - a filter over a shape the spec does not declare draws one message, in a derived property`() {
        val src = """
            shape Fill as act { fillNumber: integer }
            shape CountedFill = Fill where fillNumber > 0 {
                counsellings: integer = count(Counselling where fill == this)
            }
        """.trimIndent()
        assertEquals(listOf("[F1] unknown shape 'Counselling'"), printedDiagnostics(src))
    }

    @Test
    fun `F1 - a filter over a member the subject does not declare draws one message`() {
        val src = """
            shape Fill as act { fillNumber: integer }
            shape CounsellingDue = Fill where not exists (counsellings where fill == this)
        """.trimIndent()
        assertEquals(
            listOf("[F1] 'counsellings' is not a member of 'Fill' (bare names resolve in the innermost scope only — use this.<field> for the subject)"),
            printedDiagnostics(src),
        )
    }

    @Test
    fun `F1 - a refinement the spec does not declare, after is in a rule's condition, draws one message`() {
        val src = """
            shape Fill as act { fillNumber: integer }
            shape PickUp as act { fill: one Fill }
            shape Counsel as act { fill: one Fill }
            rule Note when (PickUp where fill is CounsellingDue) {
                Counsel from { fill: fill }
            }
        """.trimIndent()
        assertEquals(listOf("[F1] unknown shape or refinement 'CounsellingDue'"), printedDiagnostics(src))
    }

    @Test
    fun `F1 - a refinement the spec does not declare, after is in a conditional, draws one message`() {
        val src = """
            shape Fill as act { fillNumber: integer }
            shape PickUp as act {
                fill: one Fill
                number: integer = if fill is CounsellingDue then fill.fillNumber else 0
            }
        """.trimIndent()
        assertEquals(listOf("[F1] unknown shape or refinement 'CounsellingDue'"), printedDiagnostics(src))
    }

    @Test
    fun `F1 - bare name resolves in the innermost scope only`() {
        val src = """
            shape Customer as act {
                name: text
                vip: boolean initially false
            }

            shape Odd = Customer where nonexistent == "x"
        """.trimIndent()
        assertTrue(codes(src).contains("F1"), "got: ${diags(src)}")
    }

    @Test
    fun `F1 - this inside a collection filter names the outermost subject, not the element`() {
        // Reference §10: `this` is the outermost subject; a bare name is the innermost
        // element. The runtime always read it that way; the validator once resolved
        // `this` against the filter's element too (found by examples/peptides).
        val src = """
            shape Protocol as act {
                durationHours: integer
            }

            shape Assay as act {
                protocol: one Protocol
            }

            shape Reading as act {
                assay: one Assay
                hoursElapsed: integer
            }

            shape CompletedAssay = Assay where exists (readings where hoursElapsed >= this.protocol.durationHours)
        """.trimIndent()
        assertEquals(emptyList(), diags(src).filter { it.code == "F1" })
    }

    @Test
    fun `F1 - an as-alias used as a collection source resolves to its element`() {
        val src = """
            shape Trial as act {
                name: text
            }

            shape Plot as act {
                trial: one Trial
            }

            shape Scouting as act {
                plot: one Plot
                scoutedOn: Date
            }

            shape BehindOnScouting = Trial where
                exists (plots as plot where not exists (plot.scoutings where scoutedOn > today - 7 days))
        """.trimIndent()
        assertEquals(emptyList(), diags(src).filter { it.code == "F1" })
    }

    @Test
    fun `F3 - assigning a derived property fails`() {
        val src = """
            shape Account as act {
                balance: decimal = 0 + 0
            }

            shape Poke as act {
                account: one Account
            }

            rule Break when Poke {
                account.balance = 0
            }
        """.trimIndent()
        assertTrue(codes(src).contains("F3"), "got: ${diags(src)}")
    }

    @Test
    fun `F4 - from-mapping totality`() {
        val src = """
            shape Order as act {
                total: decimal
            }

            shape Receipt {
                order: one Order
                amount: decimal
            }

            rule SendReceipt when Order {
                Receipt from { order: this }
            }
        """.trimIndent()
        assertTrue(codes(src).contains("F4"), "got: ${diags(src)}")
    }

    /** A receipt with a stored, a timestamp, and a derived field, created by a rule supplying [extraField] as well. */
    private fun receiptCreationSupplying(extraField: String): String = """
        shape Order as act {
            total: decimal
        }

        shape Receipt {
            order: one Order
            amount: decimal
            issuedAt: timestamp on create
            doubled: decimal = amount * 2
        }

        rule SendReceipt when Order {
            Receipt from { order: this, amount: total$extraField }
        }
    """.trimIndent()

    @Test
    fun `F1 F3 - a creation supplying only stored fields validates`() {
        assertEquals(emptyList(), diags(receiptCreationSupplying("")))
    }

    @Test
    fun `F1 - a creation supplying a field the shape does not have`() {
        assertEquals(listOf("[F1] rule 'SendReceipt' — 'Receipt' has no field 'colour'"),
            diags(receiptCreationSupplying(", colour: \"red\"")).map { diagnostic -> diagnostic.toString() })
    }

    @Test
    fun `F3 - a creation supplying a timestamp field`() {
        assertEquals(listOf("[F3] rule 'SendReceipt' supplies 'Receipt.issuedAt' — timestamp fields are commit metadata"),
            diags(receiptCreationSupplying(", issuedAt: now")).map { diagnostic -> diagnostic.toString() })
    }

    @Test
    fun `F3 - a creation supplying a derived property`() {
        assertEquals(listOf("[F3] rule 'SendReceipt' supplies derived 'Receipt.doubled'"),
            diags(receiptCreationSupplying(", doubled: 0")).map { diagnostic -> diagnostic.toString() })
    }

    @Test
    fun `F2 - the function list is closed`() {
        val src = """
            shape Customer as act {
                name: text
                shout: text = reverse(name)
            }
        """.trimIndent()
        assertTrue(codes(src).contains("F2"), "got: ${diags(src)}")
    }

    // ── V-checks ─────────────────────────────────────────────────────────────

    @Test
    fun `V1 - two writers with coinciding triggers`() {
        val src = """
            shape Customer as act {
                email: text
            }

            shape CorrectEmail as act {
                customer: one Customer
                corrected: text
            }

            rule Apply when CorrectEmail {
                customer.email = corrected
            }

            rule Normalize when CorrectEmail {
                customer.email = lowercase(corrected)
            }
        """.trimIndent()
        assertTrue(codes(src).contains("V1"), "got: ${diags(src)}")
    }

    @Test
    fun `V1 - partitioned triggers are provably disjoint`() {
        val src = """
            shape Customer as act {
                email: text
                locked: boolean initially false
            }

            shape CorrectEmail as act {
                customer: one Customer
                corrected: text
            }

            shape ApplicableCorrection = CorrectEmail where not customer.locked
            shape RefusedCorrection = CorrectEmail where customer.locked

            rule Apply when ApplicableCorrection {
                customer.email = corrected
            }

            shape CorrectionRefusal {
                correction: one CorrectEmail
            }

            rule Refuse when RefusedCorrection {
                CorrectionRefusal from { correction: this }
            }
        """.trimIndent()
        assertEquals(emptyList(), diags(src))
    }

    @Test
    fun `V2 - forgetting the disarm is caught`() {
        val src = """
            shape Deposit as act {
                amount: decimal
                applied: boolean initially false
            }

            shape UnappliedDeposit = Deposit where not applied

            shape Application {
                deposit: one Deposit
            }

            rule Apply when UnappliedDeposit after commit, Hourly {
                Application from { deposit: this }
            }
        """.trimIndent()
        // guard atom is the flag `applied`; the body produces evidence but never assigns it
        assertTrue(codes(src).contains("V2"), "got: ${diags(src)}")
    }

    private fun remindSpec(doneValue: String) = """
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
    fun `V2 - setting the guarded flag back to false does not disarm`() {
        // the task stays in OpenTask, so Remind would fire for it again at every tick
        val v2 = diags(remindSpec("false")).filter { diagnostic -> diagnostic.code == "V2" }
        assertEquals(1, v2.size, "got: ${diags(remindSpec("false"))}")
        assertTrue(v2.single().message.contains("for example a Task with done false still meets its condition"), "got: ${v2.single().message}")
    }

    @Test
    fun `V2 - a value the compiler cannot tell is true does not disarm`() {
        assertTrue(codes(remindSpec("urgent")).contains("V2"), "got: ${diags(remindSpec("urgent"))}")
    }

    @Test
    fun `V2 - setting the guarded flag to true disarms`() {
        assertTrue(!codes(remindSpec("true")).contains("V2"), "got: ${diags(remindSpec("true"))}")
    }

    @Test
    fun `V4 - after commit without apparatus is the stranding error`() {
        val src = """
            shape Order as act {
                total: decimal
            }

            shape Confirmation {
                order: one Order
            }

            rule Confirm when Order after commit {
                Confirmation from { order: this }
            }
        """.trimIndent()
        assertTrue(codes(src).contains("V4"), "got: ${diags(src)}")
    }

    @Test
    fun `V3 - time-dependent condition with no schedule under-fires`() {
        val src = """
            shape Invoice as act {
                due: Date
            }

            shape Overdue = Invoice where due < today

            shape Alert {
                invoice: one Invoice
            }

            rule Nag when Overdue {
                Alert from { invoice: this }
            }
        """.trimIndent()
        assertTrue(codes(src).contains("V3"), "got: ${diags(src)}")
    }

    @Test
    fun `V3 - an unstored act partitioned on a time-dependent state is read at the request, not by aging`() {
        val src = """
            shape Invoice as act {
                due: Date
            }

            shape Overdue = Invoice where due < today

            act PayInvoice {
                invoice: one Invoice
                amount: decimal
            }

            shape Payment {
                invoice: one Invoice
                amount: decimal
            }

            shape LatePayment {
                invoice: one Invoice
                amount: decimal
            }

            shape OnTimePayment = PayInvoice where invoice is not Overdue
            shape OverduePayment = PayInvoice where invoice is Overdue

            rule RecordPayment when OnTimePayment {
                Payment from { invoice: invoice, amount: amount }
            }

            rule RecordLatePayment when OverduePayment {
                LatePayment from { invoice: invoice, amount: amount }
            }
        """.trimIndent()
        assertTrue(!codes(src).contains("V3"), "got: ${diags(src)}")
    }

    @Test
    fun `V3 - a rule on an uncommittable act can never fire`() {
        val src = """
            shape Ghost {
                note: text
            }

            shape Echo {
                ghost: one Ghost
            }

            rule Haunt when Ghost {
                Echo from { ghost: this }
            }
        """.trimIndent()
        assertTrue(codes(src).contains("V3"), "got: ${diags(src)}")
    }

    @Test
    fun `V5 - writing a frozen field without a partition`() {
        val src = """
            shape Invoice as act {
                due: Date
            }

            shape Issuance as act {
                invoice: one Invoice
            }

            shape IssuedInvoice = Invoice where exists Issuance for this {
                frozen due
            }

            shape ChangeDue as act {
                invoice: one Invoice
                newDue: Date
            }

            rule Apply when ChangeDue {
                invoice.due = newDue
            }
        """.trimIndent()
        assertTrue(codes(src).contains("V5"), "got: ${diags(src)}")
    }

    @Test
    fun `V8 - the unguarded fold double-counts by construction`() {
        val src = """
            shape Account as act {
                balance: decimal initially 0
            }

            shape Deposit as act {
                account: one Account
                amount: decimal
            }

            rule ApplyDeposit when Deposit on commit, Hourly {
                account.balance = account.balance + amount
            }
        """.trimIndent()
        assertTrue(codes(src).contains("V8"), "got: ${diags(src)}")
    }

    @Test
    fun `V41 - a rule that always sets the flag a constraint forbids is refused`() {
        val src = """
            shape Account as act {
                balance: decimal initially 0
                suspended: boolean initially false
            }

            shape Suspend as act {
                account: one Account
            }

            rule ApplySuspend when Suspend {
                account.suspended = true
            }

            never (Account where suspended)
        """.trimIndent()
        assertEquals(listOf("V41"), codes(src), "got: ${diags(src)}")
    }

    @Test
    fun `V16 - an unguarded creation cycle may never quiesce`() {
        val src = """
            shape Ping as act {
                note: text
            }

            shape Pong {
                ping: one Ping
            }

            rule Reply when Ping {
                Pong from { ping: this }
            }

            rule ReReply when Pong {
                Ping from { note: "again" }
            }
        """.trimIndent()
        assertTrue(codes(src).contains("V16"), "got: ${diags(src)}")
    }

    @Test
    fun `V16 - a guarded cycle quiesces`() {
        val src = """
            shape Receipt as act {
                total: decimal
            }

            shape ReceiptEmail {
                receipt: one Receipt
            }

            shape Unemailed = Receipt where not exists ReceiptEmail for this

            rule Email when Unemailed after commit, Hourly {
                ReceiptEmail from { receipt: this }
            }
        """.trimIndent()
        assertEquals(emptyList(), diags(src))
    }

    @Test
    fun `V13 - for-sugar with two matching fields is ambiguous`() {
        val src = """
            shape Customer as act {
                name: text
            }

            shape Referral as act {
                referrer: one Customer
                referee: one Customer
            }

            shape Referrer = Customer where exists Referral for this
        """.trimIndent()
        assertTrue(codes(src).contains("V13"), "got: ${diags(src)}")
    }

    private val membersTaggedAndLending = """
        shape Member as act {
            name: text
            tags: many text
        }

        shape Loan as act {
            member: one Member
            dueOn: Date
        }
    """.trimIndent()

    private fun forMatchProblems(refinement: String): List<String> =
        diags(membersTaggedAndLending + "\n\n" + refinement).filter { diagnostic -> diagnostic.code == "V13" }.map { diagnostic -> diagnostic.message }

    private fun everyForProblem(refinement: String): List<String> =
        diags(membersTaggedAndLending + "\n\n" + refinement).map { diagnostic -> "${diagnostic.code} ${diagnostic.message}" }

    @Test
    fun `F2 - the loans for a text, counted as a collection source, name the filter to write`() {
        val problems = everyForProblem("shape LabelledMember = Member where count(tags as tag where count(Loan for tag) > 0) > 0")

        assertEquals(listOf("F2 'Loan for tag' — the subject after 'for' is a record, and 'tag' is a text; " +
            "to find the records by a value, filter them: Loan where <field> == tag (Reference §10)"), problems)
    }

    @Test
    fun `F2 - the latest loan for a text, as a collection source, names the filter to write`() {
        val problems = everyForProblem("shape LabelledMember = Member where count(tags as tag where latest(Loan for tag by dueOn) is some) > 0")

        assertEquals(listOf("F2 'Loan for tag' — the subject after 'for' is a record, and 'tag' is a text; " +
            "to find the records by a value, filter them: Loan where <field> == tag (Reference §10)"), problems)
    }

    @Test
    fun `F2 - the late loans for a text, as a collection source, name the filter to write`() {
        val problems = everyForProblem("shape LabelledMember = Member where count(tags as tag where exists (Loan for tag where dueOn < today)) > 0")

        assertEquals(listOf("F2 'Loan for tag' — the subject after 'for' is a record, and 'tag' is a text; " +
            "to find the records by a value, filter them: Loan where <field> == tag (Reference §10)"), problems)
    }

    @Test
    fun `F2 - whether a loan exists for a text names the filter to write`() {
        val problems = everyForProblem("shape LabelledMember = Member where count(tags as tag where exists Loan for tag) > 0")

        assertEquals(listOf("F2 'exists Loan for tag' — the subject after 'for' is a record, and 'tag' is a text; " +
            "to find the records by a value, filter them: exists (Loan where <field> == tag) (Reference §10)"), problems)
    }

    @Test
    fun `F2 - the one loan for a text names the selection to write`() {
        val problems = everyForProblem("shape LabelledMember = Member where count(tags as tag where (Loan for tag) is some) > 0")

        assertEquals(listOf("F2 '(Loan for tag)' — the subject after 'for' is a record, and 'tag' is a text; " +
            "to find the record by a value, select it: first(Loan where <field> == tag by <field>) (Reference §10)"), problems)
    }

    @Test
    fun `V13 - the loans for a loan, as a collection source, match no field of the loan`() {
        val problems = forMatchProblems("shape LoanOfLoan = Member where count(Loan for (Loan for this)) > 0")

        assertEquals(listOf("'Loan for (Loan for this)' — 'for' matches 0 fields of 'Loan' (needs exactly one; name the field or use the where-filtered form)"), problems)
    }

    @Test
    fun `V13 - the latest loan for a loan matches no field of the loan`() {
        val problems = forMatchProblems("shape LoanOfLoan = Member where latest(Loan for (Loan for this) by dueOn) is some")

        assertEquals(listOf("'Loan for (Loan for this)' — 'for' matches 0 fields of 'Loan' (needs exactly one; name the field or use the where-filtered form)"), problems)
    }

    @Test
    fun `V13 - the late loans for a loan match no field of the loan`() {
        val problems = forMatchProblems("shape LoanOfLoan = Member where exists (Loan for (Loan for this) where dueOn < today)")

        assertEquals(listOf("'Loan for (Loan for this)' — 'for' matches 0 fields of 'Loan' (needs exactly one; name the field or use the where-filtered form)"), problems)
    }

    @Test
    fun `V13 - the one loan for a loan matches no field of the loan`() {
        val problems = forMatchProblems("shape LoanOfLoan = Member where (Loan for (Loan for this)) is some")

        assertEquals(listOf("'(Loan for (Loan for this))' — 'for' matches 0 fields of 'Loan' (needs exactly one; name the field or use the where-filtered form)"), problems)
    }

    @Test
    fun `V13 - the loans for a member, as a collection source, need one field of the loan to take the member`() {
        val src = """
            shape Customer as act {
                name: text
            }

            shape Referral as act {
                referrer: one Customer
                referee: one Customer
            }

            shape Referrer = Customer where count(Referral for this) > 0
        """.trimIndent()

        assertEquals(
            listOf("'Referral for this' — 'for' matches 2 fields of 'Referral' (needs exactly one; name the field or use the where-filtered form)"),
            diags(src).filter { diagnostic -> diagnostic.code == "V13" }.map { diagnostic -> diagnostic.message },
        )
    }

    // ── V12: a read of one record of a refinement needs a constraint that says there is at most one ─────

    /** Reference §20's episodes pattern, without the constraint that earns the closing rule's read. */
    private val episodes = """
        shape Account as act {
            balance: decimal
        }

        shape BalanceReport as act {
            account: one Account
            reported: decimal
        }

        shape DelinquencyFlag {
            account: one Account
            flaggedOn: Date initially today
        }

        shape DelinquencyResolution {
            flag: one DelinquencyFlag
            resolvedOn: Date initially today
        }

        shape Delinquent = Account where balance < 0
        shape OpenDelinquencyFlag = DelinquencyFlag where not exists DelinquencyResolution for this

        rule RecordBalance when BalanceReport {
            account.balance = reported
        }

        rule OpenDelinquencyEpisode
            when (Delinquent where not exists OpenDelinquencyFlag for this) {
            DelinquencyFlag from { account: this }
        }

        rule CloseDelinquencyEpisode when leaving Delinquent {
            DelinquencyResolution from { flag: (OpenDelinquencyFlag for this) }
        }
    """.trimIndent()

    @Test
    fun `V12 - the episodes spec with no constraint is refused the read of the open flag as one record`() {
        assertEquals(listOf("V12"), codes(episodes), "got: ${diags(episodes)}")
    }

    @Test
    fun `V12 - the episodes spec that says an account has at most one open flag validates`() {
        val limited = episodes + "\n\nnever (Account where count(OpenDelinquencyFlag where account == this) > 1)"
        assertEquals(emptyList(), diags(limited))
    }

    // ── A4 (advisory): drift-exposed act partitions ──────────────────────────

    /** The bare rejection-as-data partition: an is-refinement atom, no anchor. */
    private val barePartition = """
        shape Invoice as act {
            due: Date
        }

        shape Issuance as act {
            invoice: one Invoice
        }

        shape IssuedInvoice = Invoice where exists Issuance for this

        shape ChangeDueDate as act {
            invoice: one Invoice
            newDue: Date
        }

        shape ApplicableDueChange = ChangeDueDate where invoice is not IssuedInvoice
        shape RefusedDueChange    = ChangeDueDate where invoice is IssuedInvoice

        rule ApplyDueChange when ApplicableDueChange {
            invoice.due = newDue
        }

        shape DueChangeRefusal {
            change: one ChangeDueDate
            refusedOn: DateTime
        }

        rule RecordRefusal when RefusedDueChange {
            DueChangeRefusal from { change: this, refusedOn: now }
        }
    """.trimIndent()

    @Test
    fun `A4 - a bare act partition on mutable state is drift-exposed`() {
        val advisories = Validator.advisories(barePartition)
        assertEquals(2, advisories.count { it.code == "A4" }, "got: $advisories")
        // advisory, never a required diagnostic
        assertEquals(emptyList(), diags(barePartition))
    }

    @Test
    fun `A4 - the handled-once anchor silences the advisory`() {
        val src = barePartition
            .replace(
                "shape ApplicableDueChange = ChangeDueDate where invoice is not IssuedInvoice",
                """
                shape DueChangeApplication {
                    change: one ChangeDueDate
                }

                shape UnhandledDueChange = ChangeDueDate where
                    not exists DueChangeApplication for this and not exists DueChangeRefusal for this

                shape ApplicableDueChange = UnhandledDueChange where invoice is not IssuedInvoice
                """.trimIndent(),
            )
            .replace(
                "shape RefusedDueChange    = ChangeDueDate where invoice is IssuedInvoice",
                "shape RefusedDueChange = UnhandledDueChange where invoice is IssuedInvoice",
            )
            .replace(
                "invoice.due = newDue",
                "invoice.due = newDue\n    DueChangeApplication from { change: this }",
            )
        assertEquals(emptyList(), Validator.advisories(src).filter { it.code == "A4" })
        assertEquals(emptyList(), diags(src))
    }

    // ── V14: well-foundedness (stratify, then certify) ───────────────────────

    /** Reference §19's predecessor recurrence — the streak as derived history. */
    private val recurrence = """
        shape Account {
            note: text
        }

        shape Payment as act {
            account: one Account
            onTime: boolean
            receivedOn: timestamp on create
            previous: one Payment? = latest(Payment where account == this.account and receivedOn < this.receivedOn by receivedOn)
            streakAfter: integer =
                if not onTime then 0
                else if previous is some then previous.streakAfter + 1
                else 1
        }
    """.trimIndent()

    @Test
    fun `V14 - the streak recurrence is certified by strict descent`() {
        assertEquals(emptyList(), diags(recurrence))
    }

    @Test
    fun `V14 - a non-strict comparison is no descent certificate`() {
        val src = recurrence.replace("receivedOn < this.receivedOn", "receivedOn <= this.receivedOn")
        assertTrue(codes(src).contains("V14"), "got: ${diags(src)}")
    }

    @Test
    fun `V14 - descent needs a creation-fixed datum`() {
        // the ordering datum is a stored field a rule reassigns — descent can be undone
        val src = """
            shape Account {
                note: text
            }

            shape Payment as act {
                account: one Account
                onTime: boolean
                position: integer
                previous: one Payment? = latest(Payment where account == this.account and position < this.position by position)
                streakAfter: integer =
                    if not onTime then 0
                    else if previous is some then previous.streakAfter + 1
                    else 1
            }

            shape Reorder as act {
                payment: one Payment
                newPosition: integer
            }

            rule Apply when Reorder {
                payment.position = newPosition
            }
        """.trimIndent()
        assertTrue(codes(src).contains("V14"), "got: ${diags(src)}")
    }

    /** Reference §7's root/parent example — acyclicity supplied by a spent `never`. */
    private val rootParent = """
        shape Node as act {
            parent: one Node?
            root: one Node? =
                if parent is none then none
                else if parent.root is none then parent
                else parent.root
        }
    """.trimIndent()

    @Test
    fun `V14 - root through parent is certified by a spendable never`() {
        val src = rootParent + "\n\nnever (Node where parent == this)"
        assertEquals(emptyList(), diags(src))
    }

    @Test
    fun `V14 - a property reading itself five steps away counts the steps in a word`() {
        val src = """
            shape Kind as act {
                name: text unique
                hasLocation: boolean
                parent: one Kind?

                locationHolder: one Kind? =
                    if hasLocation then this
                    else parent?.parent?.parent?.parent?.parent?.locationHolder
            }
            never (Kind where parent == this)
        """.trimIndent()
        val messages = diags(src).filter { diagnostic -> diagnostic.code == "V14" }.map { diagnostic -> diagnostic.message }
        assertTrue(messages.any { message -> "reads itself five steps away" in message }, "got: $messages")
    }

    @Test
    fun `V14 - root through parent without the never fails closed`() {
        assertTrue(codes(rootParent).contains("V14"), "got: ${diags(rootParent)}")
    }

    @Test
    fun `V14 - a constraint a rule can move cannot be spent`() {
        val src = rootParent + """

            shape Reparent as act {
                node: one Node
                newParent: one Node?
            }

            rule Apply when Reparent {
                node.parent = newParent
            }

            never (Node where parent == this)
        """.trimIndent()
        // the never reads what 'Apply' writes, so a record can be in the forbidden state
        // in the middle of a transaction, and V14 refuses to spend the constraint
        assertTrue(codes(src).contains("V14"), "got: ${diags(src)}")
    }

    @Test
    fun `V14 - a direct self-read has no well-founded reading`() {
        val src = """
            shape Counter {
                base: integer
                next: integer = next + 1
            }
        """.trimIndent()
        assertTrue(codes(src).contains("V14"), "got: ${diags(src)}")
    }

    @Test
    fun `V14 - a refinement cycle has no well-founded reading`() {
        val src = """
            shape Item as act {
                flag: boolean
            }

            shape Odd = Item where this is Even
            shape Even = Item where this is Odd
        """.trimIndent()
        assertTrue(codes(src).contains("V14"), "got: ${diags(src)}")
    }

    // ── V15 (third leg): transition interference ─────────────────────────────

    /** OQ16's value-dependent interference case: two siblings write the two
     *  inputs of one watched predicate. */
    private val interference = """
        shape Account as act {
            balance: decimal
            creditLimit: decimal
        }

        shape AccountReview as act {
            account: one Account
            newBalance: decimal
            newLimit: decimal
        }

        shape Overextended = Account where balance > creditLimit

        rule ApplyBalance when AccountReview {
            account.balance = newBalance
        }

        rule ApplyLimit when AccountReview {
            account.creditLimit = newLimit
        }

        shape Alarm {
            account: one Account
        }

        rule Watch when Overextended {
            Alarm from { account: this }
        }
    """.trimIndent()

    @Test
    fun `V15 - sibling writes to both inputs of a watched refinement interfere`() {
        assertTrue(codes(interference).contains("V15"), "got: ${diags(interference)}")
    }

    @Test
    fun `V15 - with no watcher the mid-transaction history is not observed`() {
        val src = interference
            .substringBefore("shape Alarm")
            .replace("shape Overextended = Account where balance > creditLimit\n\n", "")
        assertEquals(emptyList(), diags(src), "got: ${diags(src)}")
    }

    @Test
    fun `V15 - disjoint siblings cannot interfere`() {
        val src = interference
            .replace("rule ApplyBalance when AccountReview {",
                "shape FullReview = AccountReview where newLimit > 0\n" +
                "shape PartialReview = AccountReview where not newLimit > 0\n\n" +
                "rule ApplyBalance when PartialReview {")
            .replace("rule ApplyLimit when AccountReview {", "rule ApplyLimit when FullReview {")
        assertEquals(emptyList(), diags(src).filter { it.code == "V15" }, "got: ${diags(src)}")
    }

    /** Two siblings on one order: one creates a ticket, the other renames the order a watched refinement of tickets reads. */
    private fun stampedTicketsWhere(stampTest: String): String = """
        shape Order as act { reference: text }
        shape Ticket { order: one Order }
        shape Stamp { ticket: one Ticket }
        shape StampedTicket = Ticket where $stampTest and order.reference != ""
        shape Sighting { ticket: one Ticket }
        rule OpenTicket when Order { Ticket from { order: this } }
        rule Rename when Order { this.reference = "renamed" }
        rule Watch when StampedTicket { Sighting from { ticket: this } }
    """.trimIndent()

    @Test
    fun `V15 - a ticket created without a stamp cannot enter a refinement needing a stamp filtered on it`() {
        assertEquals(emptyList(), diags(stampedTicketsWhere("exists (Stamp where ticket == this)")))
    }

    @Test
    fun `V15 - a stamp filter over the ticket's own stamps names no unknown shape`() {
        val src = stampedTicketsWhere("exists (stamps where ticket == this)")
        assertTrue(diags(src).none { diagnostic -> diagnostic.code == "F1" }, "got: ${diags(src)}")
    }

    @Test
    fun `V15 - a stamp filter that does not name the ticket lets a fresh ticket enter, so the siblings interfere`() {
        val src = stampedTicketsWhere("exists (Stamp where ticket.order.reference == \"x\")")
        val messages = diags(src).filter { diagnostic -> diagnostic.code == "V15" }.map { diagnostic -> diagnostic.message }
        assertTrue(messages.any { message ->
            message.startsWith("'OpenTicket' (creates 'Ticket') and sibling 'Rename' (Order.reference) each affect membership in 'StampedTicket'")
        }, "got: ${diags(src)}")
    }

    // ── V1: the instance-aliasing discharge (a spent never) ──────────────────

    /** OQ16's PromoteBuyer/PromoteReferrer aliasing case. */
    private val promotion = """
        shape Customer as act {
            tier: text
            referrer: one Customer?
        }

        shape QualifiedPurchase as act {
            customer: one Customer
        }

        rule PromoteBuyer when QualifiedPurchase {
            customer.tier = "gold"
        }

        rule PromoteReferrer when (QualifiedPurchase where customer.referrer is some) {
            customer.referrer.tier = "advocate"
        }
    """.trimIndent()

    @Test
    fun `V1 - routes differing by a self-hop collide without the invariant`() {
        assertTrue(codes(promotion).contains("V1"), "got: ${diags(promotion)}")
    }

    @Test
    fun `V1 - a spendable never discharges the aliasing`() {
        val src = promotion + "\n\nnever (Customer where referrer == this)"
        assertEquals(emptyList(), diags(src).filter { it.code == "V1" }, "got: ${diags(src)}")
    }
}
