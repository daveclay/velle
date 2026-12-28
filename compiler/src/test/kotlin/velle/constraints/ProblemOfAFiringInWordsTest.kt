package velle.constraints

import velle.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * What the error for a rule that fires without a request says of the problem (Reference §21, "What the compiler
 * checks"; checks V10, V26, V29). For a rule that assigns, the error states which of the rule's records the
 * constraint forbids the assignment for, as the rule's own condition followed by the constraint's condition with
 * each assigned field replaced by the value assigned. A constraint over another shape, which reads the assigned
 * field through a reference, is told the rule's record and the record that points at it. Where no such condition is confirmed, the error names the
 * fields the constraint reads and the rule's condition says nothing about. When the prover finds steps from an empty
 * system that lead to such a firing, the error lists them.
 */
class ProblemOfAFiringInWordsTest {

    private val closingDormantAccounts = """
        act Account {
            owner: text
            balance: integer
            dormant: boolean initially false
            closed: boolean initially false
        }

        shape DormantAccount = Account where dormant and not closed

        never (Account where closed and balance > 0)

        transient act MarkDormant {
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
        act Account {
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
        act Account {
            balance: integer
            closed: boolean initially false
        }

        never (Account where closed and balance > 0)

        rule CloseSmall when (Account where not closed and balance < 100) on Nightly {
            closed = true
        }
    """.trimIndent()

    private val expiringOldVouchers = """
        act Voucher {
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
        act Project {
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
        act Plan {
            name: text
            limit: integer
        }

        act Member {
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
        act Customer {
            name: text
            suspended: boolean initially false
        }

        act Invoice {
            customer: one Customer
            overdue: boolean
        }

        act Order {
            customer: one Customer
            open: boolean
        }

        never (Order where open and customer.suspended)

        rule SuspendLate when (Customer where not suspended and exists (invoices where overdue)) on Nightly {
            suspended = true
        }
    """.trimIndent()

    private val droppingDisputedPayments = """
        act Order {
            shipped: boolean
        }

        shape Payment {
            order: one Order
            amount: decimal
            disputed: boolean
        }

        shape DisputedPayment = Payment where disputed

        never (Order where shipped and not exists Payment for this)

        transient act Pay {
            order: one Order
            amount: decimal
        }

        rule RecordPay when Pay {
            Payment from { order: order, amount: amount, disputed: false }
        }

        transient act Ship {
            order: one Order
        }

        rule ApplyShip when Ship {
            order.shipped = true
        }

        transient act Dispute {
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
        act Order { reference: text  placedOn: Date }
        act Payment { order: one Order  paidOn: Date }
        shape UnpaidOrder = Order where not exists (payments)
        act Cancellation { order: one Order  requestedOn: Date }
        shape CancelledOrder = Order where exists (cancellations)
        act Shipment { order: one Order  shippedOn: Date }
        never (Shipment where order is CancelledOrder)

        rule CancelUnpaid
            when (UnpaidOrder where placedOn < today - 7 days and not exists (cancellations))
            on Nightly {
            Cancellation from { order: this, requestedOn: today }
        }
    """.trimIndent()

    /**
     * What the one error of [spec] says between "forbids that for" and the steps that lead to the firing, or, when the
     * prover left the question to the check, the sentence about the request.
     */
    private fun forWhichRecords(spec: String): String {
        val error = Validator.validate(spec).single().toString()
        return error.substringAfter("forbids that for ").substringBefore(", and these steps from an empty system").substringBefore(" No request is there to be turned away")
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
    fun `the prover names the records without Z3 when the rule assigns only fields of its own record`() {
        val namedWithoutZ3 = velle.solver.Solver.answeringNothing { assigningOwnFields.map { (spec, _) -> forWhichRecords(spec) } }
        assertEquals(assigningOwnFields.map { (_, records) -> records }, namedWithoutZ3)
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
                "(1) an Account request with owner \"text 1\", balance 1, dormant true, and closed false; (2) the schedule Nightly ticks.",
            error.substringAfter("(Account where closed and (balance > 0)) ").substringBefore(" No request is there"),
        )
    }

    /** Whether every firing of the nightly rule of [spec] leaves the account it fired for in the state the spec's one `never` forbids. */
    private fun everyNightlyFiringLeavesItsAccountForbidden(spec: String): Boolean {
        val model = Model(Parser.parse(spec))
        val nightlyRule = model.rules.values.single { rule -> "Nightly" in rule.triggers }
        return Validator(model).conditions.everyFiringLeavesItsRecordForbidden(nightlyRule, model.nevers.single(), model.nevers)
    }

    @Test
    fun `a condition wider than the problem is not confirmed, since some firing inside it keeps the constraint`() {
        // closing a dormant account with no money is allowed, so "a DormantAccount" alone is too wide a condition
        assertEquals(false, everyNightlyFiringLeavesItsAccountForbidden(closingDormantAccounts))
    }

    @Test
    fun `the condition in the error is confirmed, since every firing inside it is forbidden`() {
        val narrowed = closingDormantAccounts.replace("when DormantAccount on Nightly", "when (DormantAccount where balance > 0) on Nightly")
        assertEquals(true, everyNightlyFiringLeavesItsAccountForbidden(narrowed))
    }

    /** Whether every nightly suspension leaves every order that points at the customer and meets [conditionOverTheOrder] forbidden. */
    private fun everySuspensionLeavesTheOrdersForbidden(conditionOverTheOrder: String): Boolean {
        val model = Model(Parser.parse(suspendingLateCustomers))
        val pointing = velle.translation.RecordsPointingAtTheRule("Order", "customer", Parser.parsePredicate(conditionOverTheOrder))
        return Validator(model).conditions.everyFiringLeavesTheRecordsPointingAtItForbidden(model.rules.values.single(), model.nevers.single(), model.nevers, pointing)
    }

    @Test
    fun `every open order of a suspended customer is forbidden, so the condition over the order is confirmed`() {
        assertEquals(true, everySuspensionLeavesTheOrdersForbidden("open"))
    }

    @Test
    fun `an order that is not open is allowed for a suspended customer, so a condition that takes in every order is not confirmed`() {
        assertEquals(false, everySuspensionLeavesTheOrdersForbidden("open or not open"))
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
