package velle

import java.io.File
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class StateFlowGenTest {

    private val doc = DiagramGen.generate(File("../examples/billing/billing.velle").readText(), "Billing")
    private val flow = doc.substringAfter("## State flow").substringBefore("## Sequence diagrams")
    private val invoice = flow.substringAfter("### Invoice").substringBefore("\n### ")
    private val receipt = flow.substringAfter("### Receipt").substringBefore("\n### ")
    private val change = flow.substringAfter("### ChangeDueDate")

    /** `balance` is `Money`, and the solver does not order two values of an extension type (OQ269), so it does not
     *  prove `balance <= 0` and `balance > 0` apart, and PaidInvoice and OverdueInvoice are drawn as two axes. */
    @Test
    fun `payment memberships the solver does not prove apart get an axis each, with directed and hedged edges`() {
        assertTrue("**PaidInvoice** — may enter and leave." in invoice)
        assertTrue("**OverdueInvoice** — may enter and leave." in invoice)
        // a LineItem with a positive quantity and no negative price only raises the balance: one way into Overdue
        assertTrue("out --> OverdueInvoice : commitLineItem\n" in invoice)
        assertFalse("OverdueInvoice --> out : commitLineItem" in invoice, "a LineItem can never clear an overdue balance")
        // a LineItem moves total and balance in opposite senses — no proof, hedge both ways
        assertTrue("out --> PaidInvoice : commitLineItem — may flip" in invoice)
        assertTrue("PaidInvoice --> out : commitLineItem — may flip" in invoice)
        // `due < today` can only be satisfied by the clock advancing
        assertTrue("out --> OverdueInvoice : time passes" in invoice)
        // a rule's write with no provable direction hedges too
        assertTrue("ApplyDueChange writes Invoice.due — may flip" in invoice)
    }

    /** OQ158: a payment only moves an invoice toward paid. That was proven while
     *  `never (Payment where amount <= 0)` stood on the record. The refusal now stands on the
     *  transient SubmitPayment and the proof does not follow the amount through rule
     *  RecordPayment, so every payment edge is hedged both ways. This pins what is drawn today. */
    @Test
    fun `a payment is drawn as able to un-pay an invoice`() {
        assertTrue("out --> PaidInvoice : RecordPayment inserts Payment — may flip" in invoice)
        assertTrue("PaidInvoice --> out : RecordPayment inserts Payment — may flip" in invoice)
        assertTrue("out --> OverdueInvoice : RecordPayment inserts Payment — may flip" in invoice)
        assertTrue("OverdueInvoice --> out : RecordPayment inserts Payment — may flip" in invoice)
    }

    @Test
    fun `a monotone exists renders as a one-way axis`() {
        assertTrue("**IssuedInvoice** — one-way" in invoice)
        assertTrue("pre --> IssuedInvoice : commitIssuance" in invoice)
        assertFalse("IssuedInvoice -->" in invoice, "nothing can leave IssuedInvoice")
        assertTrue("due frozen" in invoice)
    }

    @Test
    fun `the archival chain is once-through with a terminal state`() {
        assertTrue("**ArchivedInvoice** — once through" in invoice)
        assertTrue("pre --> ArchivedInvoice : commitArchiveRequest" in invoice)
        assertTrue("ArchivedInvoice --> post : commitUnarchiveRequest" in invoice)
        assertTrue("terminal" in invoice)
        assertTrue("captured archivedOn" in invoice)
        assertTrue("on exit — NoteUnarchival" in invoice)
    }

    @Test
    fun `a negated exists is born a member and leaves one way`() {
        assertTrue("**UnemailedReceipt** — born a member" in receipt)
        assertTrue("[*] --> UnemailedReceipt" in receipt)
        assertTrue("UnemailedReceipt --> post : EmailReceipt inserts ReceiptEmail" in receipt)
        assertTrue("healed at every Hourly tick" in receipt)
    }

    @Test
    fun `a transient act renders as a decided-once total choice`() {
        assertTrue("state decide <<choice>>" in change)
        assertTrue("decide --> ApplicableDueChange" in change)
        assertTrue("decide --> RefusedDueChange" in change)
        assertTrue("ApplicableDueChange --> [*] : ApplyDueChange" in change)
        assertTrue("RefusedDueChange --> [*] : RecordDueChangeRefusal" in change)
        assertTrue("exactly one branch" in change, "complement guards should be reported as total")
        assertFalse("no partition applies" in change)
    }

    @Test
    fun `composed refinements and their rules are views, not states`() {
        assertTrue("**ActionableOverdue** = OverdueInvoice and not ArchivedInvoice" in invoice)
        assertTrue("**RemindOverdue** — runs at every Weekly tick" in invoice)
        assertFalse("--> ActionableOverdue" in invoice, "a composition is not a state")
    }

    private fun movingLoans(lateLoanTest: String) = """
        act Member { name: text }

        act Loan {
            member: one Member
            dueOn: Date
        }

        transient act Transfer {
            loan: one Loan
            receiver: one Member
        }

        rule MoveLoan when Transfer {
            loan.member = receiver
        }

        shape MemberWithLateLoan = Member where $lateLoanTest
    """.trimIndent()

    @Test
    fun `a rule moving a loan to another member draws the member moving both ways`() {
        val member = memberStateFlow(movingLoans("exists (loans where dueOn < today)"))

        assertTrue("out --> MemberWithLateLoan : MoveLoan writes Loan.member — may flip" in member, member)
        assertTrue("MemberWithLateLoan --> out : MoveLoan writes Loan.member — may flip" in member, member)
    }

    @Test
    fun `a rule moving a loan to another member draws the member moving both ways when the loans are read with for`() {
        val member = memberStateFlow(movingLoans("exists (Loan for this where dueOn < today)"))

        assertTrue("out --> MemberWithLateLoan : MoveLoan writes Loan.member — may flip" in member, member)
        assertTrue("MemberWithLateLoan --> out : MoveLoan writes Loan.member — may flip" in member, member)
    }

    @Test
    fun `time passing draws the member into one with a late loan and never out, read as the loans naming the member`() {
        val member = memberStateFlow(movingLoans("exists (Loan where member == this and dueOn < today)"))

        assertTrue("out --> MemberWithLateLoan : time passes\n" in member, member)
        assertFalse("MemberWithLateLoan --> out : time passes" in member, member)
    }

    @Test
    fun `time passing draws the member into one with a late loan and never out, read as the loans for the member`() {
        val member = memberStateFlow(movingLoans("exists (Loan for this where dueOn < today)"))

        assertTrue("out --> MemberWithLateLoan : time passes\n" in member, member)
        assertFalse("MemberWithLateLoan --> out : time passes" in member, member)
    }

    @Test
    fun `a rule moving a loan whose member is declared on a taken shape draws the member moving both ways`() {
        val member = memberStateFlow(
            """
            act Member { name: text }

            shape Borrowing {
                member: one Member
                dueOn: Date
            }

            act Loan is Borrowing { title: text }

            act Rental is Borrowing { fee: integer }

            transient act Transfer {
                loan: one Loan
                receiver: one Member
            }

            rule MoveLoan when Transfer {
                loan.member = receiver
            }

            shape MemberWithLateBorrowing = Member where exists (borrowings where dueOn < today)
            """.trimIndent()
        )

        assertTrue("out --> MemberWithLateBorrowing : MoveLoan writes Loan.member — may flip" in member, member)
        assertTrue("MemberWithLateBorrowing --> out : MoveLoan writes Loan.member — may flip" in member, member)
        assertTrue("out --> MemberWithLateBorrowing : commitLoan" in member, member)
        assertTrue("out --> MemberWithLateBorrowing : commitRental" in member, member)
        assertFalse("MemberWithLateBorrowing --> out : time passes" in member, member)
    }

    @Test
    fun `a new record of a shape taken with is, or of an operand of a union, is drawn into a refinement that tests the name alone`() {
        val member = memberStateFlow(
            """
            act Member { name: text }

            shape Borrowing {
                member: one Member
                dueOn: Date
            }

            act Loan is Borrowing { title: text }

            act Rental is Borrowing { fee: integer }

            act Purchase { member: one Member }

            act Gift { member: one Member }

            shape Acquisition = Purchase or Gift

            shape MemberWhileAnyBorrowing = Member where count(Borrowing) > 0

            shape MemberWhileAnyAcquisition = Member where exists (Acquisition)
            """.trimIndent()
        )

        assertTrue("out --> MemberWhileAnyBorrowing : commitLoan" in member, member)
        assertTrue("out --> MemberWhileAnyBorrowing : commitRental" in member, member)
        assertTrue("out --> MemberWhileAnyAcquisition : commitPurchase" in member, member)
        assertTrue("out --> MemberWhileAnyAcquisition : commitGift" in member, member)
    }

    @Test
    fun `a rule deleting a record is drawn only out of a refinement that counts or tests the records by name`() {
        val member = memberStateFlow(
            """
            act Member { name: text }

            shape Borrowing {
                member: one Member
                dueOn: Date
            }

            act Loan is Borrowing { title: text }

            act Purchase { member: one Member }

            act Gift { member: one Member }

            shape Acquisition = Purchase or Gift

            shape MemberWhileAnyBorrowing = Member where exists (Borrowing)

            shape MemberWithABorrowing = Member where exists Borrowing for this

            shape MemberWhileAnyAcquisition = Member where count(Acquisition) > 0

            shape MemberWhileAnyPurchase = Member where exists (Purchase)

            shape MemberWithFewPurchases = Member where count(Purchase) < 3

            transient act Withdraw { loan: one Loan }

            rule RemoveLoan when Withdraw {
                delete loan
            }

            transient act Refund { purchase: one Purchase }

            rule RemovePurchase when Refund {
                delete purchase
            }
            """.trimIndent()
        )

        assertTrue("MemberWhileAnyBorrowing --> out : RemoveLoan deletes Loan\n" in member, member)
        assertTrue("MemberWithABorrowing --> out : RemoveLoan deletes Loan\n" in member, member)
        assertTrue("MemberWhileAnyAcquisition --> out : RemovePurchase deletes Purchase\n" in member, member)
        assertTrue("MemberWhileAnyPurchase --> out : RemovePurchase deletes Purchase\n" in member, member)
        assertTrue("out --> MemberWithFewPurchases : RemovePurchase deletes Purchase\n" in member, member)
        assertFalse("may flip" in member.substringBefore("## Rule graph"), member)
    }

    @Test
    fun `a new record is drawn both ways for a refinement whose filter counts the records, and one way in when the filter reads its own fields`() {
        val member = memberStateFlow(
            """
            act Member { name: text }

            act Purchase {
                member: one Member
                amount: integer
            }

            shape MemberWhileAPurchaseIsOneOfFew = Member where exists (Purchase where count(Purchase) < 3)

            shape MemberWhileFewPurchasesAreCounted = Member where count(Purchase where count(Purchase) < 3) > 0

            shape MemberWithLargePurchase = Member where exists (Purchase where amount > 50)
            """.trimIndent()
        )

        assertTrue("out --> MemberWhileAPurchaseIsOneOfFew : commitPurchase — may flip\n" in member, member)
        assertTrue("MemberWhileAPurchaseIsOneOfFew --> out : commitPurchase — may flip\n" in member, member)
        assertTrue("out --> MemberWhileFewPurchasesAreCounted : commitPurchase — may flip\n" in member, member)
        assertTrue("MemberWhileFewPurchasesAreCounted --> out : commitPurchase — may flip\n" in member, member)
        assertTrue("out --> MemberWithLargePurchase : commitPurchase\n" in member, member)
        assertFalse("MemberWithLargePurchase --> out" in member, member)
    }

    private fun memberStateFlow(spec: String): String =
        DiagramGen.generate(spec, "Library").substringAfter("## State flow").substringAfter("### Member").substringBefore("\n### ")
}
