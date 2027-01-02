package velle.concurrency

import velle.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.assertFalse

/**
 * Calibration of the serialization-domain derivation (OQ40) against the
 * question's worked examples: the derived domains must reproduce the answers
 * the document derives by hand — deposit → account, transfer → {source,
 * target}, uniqueness → the email value, the branch cap collapsing to the
 * branch, and the institution-wide cap honestly widening with the advisory
 * naming the read.
 */
class DomainsTest {

    private fun analysis(src: String): DomainAnalysis {
        val model = Model(Parser.parse(src))
        check(model.diagnostics.isEmpty()) { model.diagnostics.toString() }
        return DomainAnalysis(model)
    }

    private fun keys(d: SerializationDomain, noun: String) = d.renderKeys(noun).sorted()

    // ── the deposit world (OQ40, solution 1 exercised) ───────────────────────

    private val deposits = """
        shape Account as act {
            balance: decimal initially 0
        }

        shape Deposit as act {
            account: one Account
            amount: decimal
        }

        shape DepositApplication {
            deposit: one Deposit
            appliedOn: DateTime
        }

        shape UnappliedDeposit = Deposit where not exists DepositApplication for this

        rule ApplyDeposit when UnappliedDeposit after commit, Hourly {
            account.balance = account.balance + amount
            DepositApplication from { deposit: this, appliedOn: now }
        }
    """.trimIndent()

    @Test
    fun `deposit queues per account - the act row itself is conflict-free`() {
        val a = analysis(deposits)
        val d = a.actDomains.getValue("Deposit")
        assertEquals(listOf("deposit.account"), keys(d, "deposit"), "got: ${d.paths}")
        assertFalse(d.wide, "unexpected widenings: ${d.widenings}")
    }

    @Test
    fun `the tick firing keys the swept deposit itself plus its account`() {
        // the commit envelope and the Hourly sweep of the same deposit must
        // conflict — the double-application U3 names; the sweep's subject row
        // is persisted, so it joins the domain
        val a = analysis(deposits)
        val d = a.scheduledRuleDomains.getValue("ApplyDeposit")
        assertEquals(listOf("this", "this.account"), keys(d, "this"))
        assertFalse(d.wide)
    }

    @Test
    fun `an act touching nothing beyond itself contends with nothing`() {
        val a = analysis(deposits)
        val d = a.actDomains.getValue("Account")
        assertEquals(emptyList(), keys(d, "account"))
        assertFalse(d.wide)
    }

    // ── the transfer: a domain is a key set, not one key ─────────────────────

    private val transfers = """
        shape Account as act {
            balance: decimal initially 0
        }

        shape LedgerEntry {
            account: one Account
            amount: decimal
        }

        shape Transfer as act {
            source: one Account
            target: one Account
            amount: decimal
        }

        rule PostTransfer when Transfer {
            LedgerEntry from { account: source, amount: -amount }
            LedgerEntry from { account: target, amount: amount }
        }
    """.trimIndent()

    @Test
    fun `transfer queues per source and target`() {
        val a = analysis(transfers)
        val d = a.actDomains.getValue("Transfer")
        assertEquals(listOf("transfer.source", "transfer.target"), keys(d, "transfer"))
        assertFalse(d.wide, "unexpected widenings: ${d.widenings}")
    }

    // ── uniqueness: the domain keys on a committed value ─────────────────────

    private val uniqueness = """
        shape Customer as act {
            email: text
            name: text
        }

        never (Customer where exists (Customer as other where other.email == this.email and not (other == this)))
    """.trimIndent()

    @Test
    fun `uniqueness keys on the committed value - no row exists to lock`() {
        val a = analysis(uniqueness)
        val d = a.actDomains.getValue("Customer")
        assertEquals(listOf("email value"), keys(d, "customer"))
        assertFalse(d.wide, "the value correlation must rescue the scan: ${d.widenings}")
    }

    @Test
    fun `a value key records where the envelope reads the value before it runs`() {
        val a = analysis(uniqueness)
        val d = a.actDomains.getValue("Customer")
        assertEquals(setOf(QueueKey.ValueOf("Customer", "email", ValueSource.Reach(emptyList(), "email"))), d.valueKeys,
            "the act's own field")
    }

    private val bookings = """
        shape BookNow as act { slot: text }
        shape Reservation { slot: text }
        never (Reservation where exists (Reservation as other where other.slot == this.slot and not (other == this)))
        rule ApplyBooking when BookNow { Reservation from { slot: slot } }

        shape Waitlist as act { slot: text }
        shape Unserved = Waitlist where not exists (Reservation where slot == this.slot)
        shape Nagged { waitlist: one Waitlist }
        rule NagWaitlist when (Unserved where not exists (Nagged where waitlist == this)) on Hourly { Nagged from { waitlist: this } }
    """.trimIndent()

    @Test
    fun `a row a rule creates from the act's field is keyed on the act's field`() {
        val a = analysis(bookings)
        val d = a.actDomains.getValue("BookNow")
        assertEquals(setOf(QueueKey.ValueOf("Reservation", "slot", ValueSource.Reach(emptyList(), "slot"))), d.valueKeys)
        assertFalse(d.wide, d.widenings.toString())
    }

    @Test
    fun `a firing correlating on the swept row's field is keyed on that field`() {
        val a = analysis(bookings)
        val d = a.firingDomains.getValue("NagWaitlist")
        assertEquals(setOf(QueueKey.ValueOf("Reservation", "slot", ValueSource.Reach(emptyList(), "slot"))), d.valueKeys)
        assertEquals(listOf("slot value", "this"), keys(d, "this"))
    }

    @Test
    fun `a value copied through one of the act's references is sourced through that reference`() {
        val a = analysis("""
            shape Account as act { code: text }
            shape Register as act { account: one Account }
            shape Tag { code: text }
            never (Tag where exists (Tag as other where other.code == this.code and not (other == this)))
            rule MakeTag when Register { Tag from { code: account.code } }
        """.trimIndent())
        val d = a.actDomains.getValue("Register")
        assertEquals(setOf(QueueKey.ValueOf("Tag", "code", ValueSource.Reach(listOf("account"), "code"))), d.valueKeys)
    }

    @Test
    fun `a value the rule computes has no source - the runtime takes the shape's width`() {
        val a = analysis("""
            shape Register as act { name: text }
            shape Tag { code: text }
            never (Tag where exists (Tag as other where other.code == this.code and not (other == this)))
            rule MakeTag when Register { Tag from { code: "fixed" } }
        """.trimIndent())
        val d = a.actDomains.getValue("Register")
        assertEquals(setOf(QueueKey.ValueOf("Tag", "code", null)), d.valueKeys)
    }

    // ── the lending cap: correlated scan collapses to the branch ─────────────

    private val branchCap = """
        shape Branch as act {
            lendingCap: decimal
        }

        shape Loan as act {
            branch: one Branch
            amount: decimal
            approved: boolean initially false
        }

        shape ApprovedLoan = Loan where approved == true

        shape ApproveLoan as act {
            loan: one Loan
        }

        rule Approve when ApproveLoan {
            loan.approved = true
        }

        never (Branch where sum(loans where ApprovedLoan, amount) > lendingCap)
    """.trimIndent()

    @Test
    fun `the correlated cap collapses to the branch key - never the Loan table`() {
        val a = analysis(branchCap)
        val approve = a.actDomains.getValue("ApproveLoan")
        assertEquals(listOf("approveLoan.loan", "approveLoan.loan.branch"), keys(approve, "approveLoan"))
        assertFalse(approve.wide, "the reverse-path walk must key the invariant: ${approve.widenings}")

        val loan = a.actDomains.getValue("Loan")
        assertEquals(listOf("loan.branch"), keys(loan, "loan"))
        assertFalse(loan.wide)
    }

    // ── the institution-wide cap: honest widening, named read ────────────────

    private val institutionCap = """
        shape Institution as act {
            lendingCap: decimal
        }

        shape Loan as act {
            amount: decimal
            approved: boolean initially false
        }

        shape ApprovedLoan = Loan where approved == true

        never (Institution where sum(ApprovedLoan, amount) > lendingCap)
    """.trimIndent()

    // ── a reference typed with a union, to a field declared on a taken shape ──

    private val gallery = """
        shape Member as act { name: text }

        shape Contribution { author: one Member }

        shape Post is Contribution as act { body: text }

        shape Photo is Contribution as act { caption: text }

        shape Content = Post or Photo

        shape Comment as act {
            target: one Content
            author: one Member
            body: text
        }

        never (Comment where target is Post and target.author == author)
    """.trimIndent()

    @Test
    fun `a new post read through a comment's target typed with a union keys on the comments naming it`() {
        val a = analysis(gallery)
        val d = a.actDomains.getValue("Post")
        assertFalse(d.wide, "unexpected widenings: ${d.widenings}")
    }

    @Test
    fun `an uncorrelated read widens to the whole shape and names itself`() {
        val a = analysis(institutionCap)
        val d = a.actDomains.getValue("Loan")
        assertTrue(d.wide)
        val w = d.widenings.first { it.shape == "Loan" }
        assertEquals("never #1", w.declaration)
        assertTrue("reads every Loan" in w.cause, w.cause)
        assertFalse(w.tolerated)
    }

    @Test
    fun `A5 warns on the unexamined width and names the policy options`() {
        val advisories = Validator.advisories(institutionCap).filter { it.code == "A5" }
        assertTrue(advisories.isNotEmpty(), "expected an A5 advisory")
        val msg = advisories.first().message
        assertTrue("every commit touching Loan joins a single queue" in msg, msg)
        assertTrue("tolerates contention" in msg, msg)
        // it is an advisory, never a required diagnostic (severity ruling 2026-08-18)
        assertTrue(Validator.validate(institutionCap).none { it.code == "A5" })
    }

    @Test
    fun `tolerates contention on the never silences A5 and marks the width deliberate`() {
        val tolerated = institutionCap.replace(
            "never (Institution where sum(ApprovedLoan, amount) > lendingCap)",
            "never (Institution where sum(ApprovedLoan, amount) > lendingCap) tolerates contention",
        )
        assertTrue(Validator.advisories(tolerated).none { it.code == "A5" },
            "got: ${Validator.advisories(tolerated)}")
        val d = analysis(tolerated).actDomains.getValue("Loan")
        assertTrue(d.wide && d.exposed.isEmpty(), "the width stays visible but is tolerated")
    }

    @Test
    fun `a dead tolerance is flagged - no width to tolerate`() {
        val dead = branchCap.replace(
            "never (Branch where sum(loans where ApprovedLoan, amount) > lendingCap)",
            "never (Branch where sum(loans where ApprovedLoan, amount) > lendingCap) tolerates contention",
        )
        val advisories = Validator.advisories(dead).filter { it.code == "A5" }
        assertTrue(advisories.any { "remove the tolerance" in it.message }, "got: $advisories")
    }

    // ── the cadence discharge: on a schedule, the width leaves the commits ───

    private fun complianceSpec(header: String) = """
        shape Institution as act {
            alertThreshold: decimal
        }

        shape Loan as act {
            amount: decimal
            approved: boolean initially false
        }

        shape ApprovedLoan = Loan where approved == true

        shape ComplianceAlert {
            institution: one Institution
            raisedOn: DateTime
        }

        shape BreachedInstitution = Institution where sum(ApprovedLoan, amount) > alertThreshold

        rule NotifyCompliance when BreachedInstitution $header {
            ComplianceAlert from { institution: this, raisedOn: now }
        }
    """.trimIndent()

    @Test
    fun `a commit-triggered global condition widens every loan commit`() {
        val a = analysis(complianceSpec(""))
        assertTrue(a.actDomains.getValue("Loan").wide)
        val advisories = Validator.advisories(complianceSpec("")).filter { it.code == "A5" }
        assertTrue(advisories.any { "rule NotifyCompliance" in it.message && "schedule" in it.message },
            "a rule's diagnostic lists the cadence discharge: $advisories")
    }

    @Test
    fun `on a schedule the read leaves every commit's footprint`() {
        val a = analysis(complianceSpec("on Nightly"))
        assertFalse(a.actDomains.getValue("Loan").wide,
            "the cadence discharge: ${a.actDomains.getValue("Loan").widenings}")
        // the firing's own width is priced at the cadence, not warned
        assertTrue(a.scheduledRuleDomains.getValue("NotifyCompliance").wide)
        assertTrue(Validator.advisories(complianceSpec("on Nightly")).none { it.code == "A5" })
    }

    @Test
    fun `tolerates contention on the commit-triggered rule accepts the width`() {
        val src = complianceSpec("tolerates contention")
        assertTrue(Validator.advisories(src).none { it.code == "A5" },
            "got: ${Validator.advisories(src)}")
        val d = analysis(src).actDomains.getValue("Loan")
        assertTrue(d.wide && d.exposed.isEmpty())
    }

    // ── the phantom writer with no envelope work of its own ──────────────────

    @Test
    fun `an act that only flips a membership still keys the row readers correlate on`() {
        // creating an Issuance is the writer's half of `exists Issuance for
        // this` — its commit must share the invoice key with every envelope
        // whose guard reads that membership, even though no rule fires inside
        // the issuance envelope at all
        val src = """
            shape Invoice as act {
                due: Date
            }

            shape Issuance as act {
                invoice: one Invoice
            }

            shape IssuedInvoice = Invoice where exists Issuance for this

            act ChangeDueDate {
                invoice: one Invoice
                newDue: Date
            }

            shape ApplicableDueChange = ChangeDueDate where invoice is not IssuedInvoice

            rule ApplyDueChange when ApplicableDueChange {
                invoice.due = newDue
            }
        """.trimIndent()
        val a = analysis(src)
        assertEquals(listOf("issuance.invoice"), keys(a.actDomains.getValue("Issuance"), "issuance"))
        val change = a.actDomains.getValue("ChangeDueDate")
        assertTrue(QueueKey.Path(listOf("invoice")) in change.paths, "got: ${change.paths}")
        assertFalse(change.wide, "got: ${change.widenings}")
    }

    // ── body-side correlation: a reader in a rule body still keys the writer ─

    private val audits = """
        shape Account as act {
            balance: decimal initially 0
        }

        shape Transfer as act {
            source: one Account
            target: one Account
            amount: decimal
        }

        shape AuditRequest as act {
            account: one Account
        }

        shape AuditReport {
            request: one AuditRequest
            outbound: decimal
        }

        rule ReportAudit when AuditRequest {
            AuditReport from { request: this, outbound: sum(Transfer where source == this.account, amount) }
        }
    """.trimIndent()

    @Test
    fun `a correlated read in a rule body keys the writer - the transfer keys its source`() {
        // Account infers no `transfers` collection (two Transfer fields target
        // it), and no watcher *condition* consults Transfer — the only
        // correlated reader is ReportAudit's body. The transfer commit must
        // still key the source row, or the audit's sum and a concurrent
        // transfer to the same account race (OQ42 item 2).
        val a = analysis(audits)
        val d = a.actDomains.getValue("Transfer")
        assertEquals(listOf("transfer.source"), keys(d, "transfer"), "got: ${d.paths}")
        assertFalse(d.wide, "unexpected widenings: ${d.widenings}")
    }

    @Test
    fun `the audit keys the account it snapshots`() {
        val a = analysis(audits)
        val d = a.actDomains.getValue("AuditRequest")
        assertEquals(listOf("auditRequest.account"), keys(d, "auditRequest"))
        assertFalse(d.wide)
    }

    // ── the contention map renders both audiences' view ──────────────────────

    @Test
    fun `the contention map states keys in business words and marks width`() {
        val narrow = Model(Parser.parse(deposits))
        val map = ContentionMapGen.render(narrow)
        assertTrue("commitDeposit" in map && "`deposit.account`" in map, map)
        assertTrue("ApplyDeposit (each Hourly firing)" in map && "`this.account`" in map, map)

        val wideMap = ContentionMapGen.render(Model(Parser.parse(institutionCap)))
        assertTrue("⚠ commitLoan" in wideMap, wideMap)
        assertTrue("one queue over `Loan`" in wideMap || "one queue over `Institution`, `Loan`" in wideMap
            || "system-wide" in wideMap, wideMap)
    }

    @Test
    fun `the generated commit function carries the queue-key contract`() {
        val code = Codegen.generate(deposits, "Bank")
        assertTrue("Queue key: [deposit.account]." in code, code.lines().filter { "Queue" in it }.toString())
        assertTrue(code.indexOf("Queue key: [deposit.account].") < code.indexOf("fun commit(input: NewDeposit)"))
    }
}
