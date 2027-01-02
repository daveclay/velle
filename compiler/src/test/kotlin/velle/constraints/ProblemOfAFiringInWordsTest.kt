package velle.constraints

import velle.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * What the error for a rule that fires without an act says of the problem (Reference §21, "What the compiler
 * checks"; checks V10, V26, V29). For a rule that assigns, the error states which of the rule's records the
 * constraint forbids the assignment for, as the rule's own condition followed by the constraint's condition with
 * each assigned field replaced by the value assigned. A constraint over another shape, which reads the assigned
 * field through a reference, is told the rule's record and the record that points at it. Where no such condition is confirmed, the error names the
 * fields the constraint reads and the rule's condition says nothing about. When the prover finds steps from an empty
 * system that lead to such a firing, the error lists them.
 */
class ProblemOfAFiringInWordsTest {

    private val closingDormantAccounts = """
        shape Account as act {
            owner: text
            balance: integer
            dormant: boolean initially false
            closed: boolean initially false
        }

        shape DormantAccount = Account where dormant and not closed

        never (Account where closed and balance > 0)

        act MarkDormant {
            account: one Account
        }

        rule ApplyMarkDormant when MarkDormant {
            account.dormant = true
        }

        rule CloseDormant when DormantAccount on Nightly {
            closed = true
        }
    """.trimIndent()

    private val billingEachMonth = """
        shape Account as act {
            used: integer
            fee: integer
            creditLimit: integer
            owed: integer initially 0
            billed: boolean initially false
        }

        shape UnbilledAccount = Account where not billed

        never (Account where owed > creditLimit)

        rule Bill when UnbilledAccount on Monthly {
            owed = used + fee
            billed = true
        }
    """.trimIndent()

    private val closingSmallAccounts = """
        shape Account as act {
            balance: integer
            closed: boolean initially false
        }

        never (Account where closed and balance > 0)

        rule CloseSmall when (Account where not closed and balance < 100) on Nightly {
            closed = true
        }
    """.trimIndent()

    private val expiringOldVouchers = """
        shape Voucher as act {
            issuedOn: Date
            paid: boolean
            used: boolean initially false
            expired: boolean initially false
        }

        shape ExpiredVoucher = Voucher where expired
        shape UnusedPaidVoucher = Voucher where paid and not used

        never (Voucher where this is ExpiredVoucher and this is UnusedPaidVoucher)

        rule ExpireOld when (Voucher where not expired and issuedOn < today - 365 days) on Nightly {
            expired = true
        }
    """.trimIndent()

    private val archivingIdleProjects = """
        shape Project as act {
            idle: boolean
            archived: boolean initially false
            openTasks: integer
            unpaidInvoices: integer
        }

        never (Project where archived and (openTasks > 0 or unpaidInvoices > 0))

        rule ArchiveIdle when (Project where idle and not archived and openTasks == 0) on Nightly {
            archived = true
        }
    """.trimIndent()

    private val applyingThePlanLimit = """
        shape Plan as act {
            name: text
            limit: integer
        }

        shape Member as act {
            plan: one Plan
            limit: integer
            borrowed: integer
        }

        never (Member where limit < borrowed)

        rule ApplyPlanLimit when (Member where limit != plan.limit) on Nightly {
            limit = plan.limit
        }
    """.trimIndent()

    private val suspendingLateCustomers = """
        shape Customer as act {
            name: text
            suspended: boolean initially false
        }

        shape Invoice as act {
            customer: one Customer
            overdue: boolean
        }

        shape Order as act {
            customer: one Customer
            open: boolean
        }

        never (Order where open and customer.suspended)

        rule SuspendLate when (Customer where not suspended and exists (invoices where overdue)) on Nightly {
            suspended = true
        }
    """.trimIndent()

    private val droppingDisputedPayments = """
        shape Order as act {
            shipped: boolean
        }

        shape Payment {
            order: one Order
            amount: decimal
            disputed: boolean
        }

        shape DisputedPayment = Payment where disputed

        never (Order where shipped and not exists Payment for this)

        act Pay {
            order: one Order
            amount: decimal
        }

        rule RecordPay when Pay {
            Payment from { order: order, amount: amount, disputed: false }
        }

        act Ship {
            order: one Order
        }

        rule ApplyShip when Ship {
            order.shipped = true
        }

        act Dispute {
            payment: one Payment
        }

        rule ApplyDispute when Dispute {
            payment.disputed = true
        }

        rule DropDisputed when DisputedPayment on Nightly {
            delete this
        }
    """.trimIndent()

    private val cancellingUnpaidOrders = """
        shape Order as act { reference: text  placedOn: Date }
        shape Payment as act { order: one Order  paidOn: Date }
        shape UnpaidOrder = Order where not exists (payments)
        shape Cancellation as act { order: one Order  requestedOn: Date }
        shape CancelledOrder = Order where exists (cancellations)
        shape Shipment as act { order: one Order  shippedOn: Date }
        never (Shipment where order is CancelledOrder)

        rule CancelUnpaid
            when (UnpaidOrder where placedOn < today - 7 days and not exists (cancellations))
            on Nightly {
            Cancellation from { order: this, requestedOn: today }
        }
    """.trimIndent()

    /**
     * What the one error of [spec] says between "forbids that for" and the steps that lead to the firing, or, when the
     * prover left the question to the check, the sentence about the act.
     */
    private fun forWhichRecords(spec: String): String {
        val error = Validator.validate(spec).single().toString()
        return error.substringAfter("forbids that for ").substringBefore(", and these steps from an empty system").substringBefore(" No act is there to be turned away")
    }

    /** The specs whose rule assigns only fields of its own record, each with the records its error names. */
    private val assigningOwnFields = listOf(
        closingDormantAccounts to "a DormantAccount where balance > 0",
        billingEachMonth to "an UnbilledAccount where (used + fee) > creditLimit",
        closingSmallAccounts to "an Account where (not closed) and (balance < 100), where balance > 0",
        expiringOldVouchers to "a Voucher where (not expired) and (issuedOn < (today - 365 days)), where this is UnusedPaidVoucher",
        archivingIdleProjects to "a Project where (idle and (not archived)) and (openTasks == 0), where unpaidInvoices > 0",
        applyingThePlanLimit to "a Member where limit != plan.limit, where plan.limit < borrowed",
        suspendingLateCustomers to "a Customer where (not suspended) and (exists (invoices where overdue)), and an Order where open with customer the Customer above",
    )

    @Test
    fun `the prover names the records when the rule assigns only fields of its own record`() {
        val named = assigningOwnFields.map { (spec, _) -> forWhichRecords(spec) }
        assertEquals(assigningOwnFields.map { (_, records) -> records }, named)
    }

    @Test
    fun `a constraint that reads the assigned field through a derived property is told the condition the property stands for`() {
        // `closedWithMoney` is a derived property of the account that reads `closed`, so the constraint is read through its definition
        val throughADerivedProperty = closingDormantAccounts
            .replace("    closed: boolean initially false\n}", "    closed: boolean initially false\n    closedWithMoney: boolean = closed and balance > 0\n}")
            .replace("never (Account where closed and balance > 0)", "never (Account where closedWithMoney)")
        assertTrue("closedWithMoney: boolean = closed and balance > 0" in throughADerivedProperty, throughADerivedProperty)
        assertEquals("a DormantAccount where balance > 0", forWhichRecords(throughADerivedProperty))
    }

    @Test
    fun `a rule that sets a flag is told which of its records the constraint forbids that for`() {
        assertEquals(
            "a DormantAccount where balance > 0",
            forWhichRecords(closingDormantAccounts),
        )
    }

    @Test
    fun `a rule that assigns a value worked out from other fields is told the condition over those fields`() {
        assertEquals(
            "an UnbilledAccount where (used + fee) > creditLimit",
            forWhichRecords(billingEachMonth),
        )
    }

    @Test
    fun `a rule whose condition reads the field the constraint reads is told both limits`() {
        assertEquals(
            "an Account where (not closed) and (balance < 100), where balance > 0",
            forWhichRecords(closingSmallAccounts),
        )
    }

    @Test
    fun `a constraint that names refinements keeps the name of the one the rule does not change`() {
        assertEquals(
            "a Voucher where (not expired) and (issuedOn < (today - 365 days)), where this is UnusedPaidVoucher",
            forWhichRecords(expiringOldVouchers),
        )
    }

    @Test
    fun `the half of an or that the rule's condition rules out is left out of the error`() {
        assertEquals(
            "a Project where (idle and (not archived)) and (openTasks == 0), where unpaidInvoices > 0",
            forWhichRecords(archivingIdleProjects),
        )
    }

    @Test
    fun `a rule that assigns a value read from another record is told the condition through that record`() {
        assertEquals(
            "a Member where limit != plan.limit, where plan.limit < borrowed",
            forWhichRecords(applyingThePlanLimit),
        )
    }

    @Test
    fun `a constraint over another shape is told the rule's record and the record that points at it, and the steps show the rest`() {
        assertEquals(
            "a Customer where (not suspended) and (exists (invoices where overdue)), and an Order where open with customer the Customer above",
            forWhichRecords(suspendingLateCustomers),
        )
    }

    @Test
    fun `a rule that deletes names the fields the rule's condition says nothing about`() {
        assertEquals("a record the rule applies to", forWhichRecords(droppingDisputedPayments))
        val error = Validator.validate(droppingDisputedPayments).single().toString()
        assertTrue(
            "The constraint reads 'Order.shipped' and 'Payment.order', and the condition of 'DropDisputed' says nothing about those fields." in error,
            error,
        )
    }

    @Test
    fun `a rule that creates is told the steps that lead to the firing and nothing more of the records`() {
        assertEquals("a record the rule applies to", forWhichRecords(cancellingUnpaidOrders))
    }

    @Test
    fun `the error lists the steps from an empty system that lead to the forbidden firing`() {
        val error = Validator.validate(closingDormantAccounts).single().toString()
        assertEquals(
            "forbids that for a DormantAccount where balance > 0, and these steps from an empty system lead to such a firing: " +
                "(1) an Account act with owner \"text 1\", balance 1, dormant true, and closed false; (2) the schedule Nightly ticks.",
            error.substringAfter("(Account where closed and (balance > 0)) ").substringBefore(" No act is there"),
        )
    }

    @Test
    fun `a suspension conditioned on the customer having no open order compiles`() {
        val answered = suspendingLateCustomers.replace("exists (invoices where overdue))", "exists (invoices where overdue) and not exists (Order where customer == this and open))")
        assertEquals(emptyList(), Validator.validate(answered).map { diagnostic -> diagnostic.toString() })
    }

    @Test
    fun `a rule conditioned on the opposite of the condition in the error compiles`() {
        val answered = closingDormantAccounts.replace("when DormantAccount on Nightly", "when (DormantAccount where not (balance > 0)) on Nightly")
        assertEquals(emptyList(), Validator.validate(answered).map { diagnostic -> diagnostic.toString() })
    }

    @Test
    fun `a constraint under which the record in the error cannot exist lets the rule compile`() {
        val answered = closingDormantAccounts + "\n\nnever (DormantAccount where balance > 0)\n"
        assertEquals(emptyList(), Validator.validate(answered).map { diagnostic -> diagnostic.toString() })
    }
}
