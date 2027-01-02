package velle.constraints

import velle.*

/**
 * Specs whose constraint is kept only where the transaction closes (checks.md V10): a rule's own firing leaves a
 * record in the forbidden state, and another rule, fired by that commit inside the same transaction, takes it out.
 * `ConstraintAtTransactionCloseTest` pins what the compiler says of each, and `proofrun/ProofsHoldAtRunTimeTest`
 * runs the accepted ones ([accepted]) through the runtime to try to break the proof.
 */
internal object ConstraintsKeptAtClose {

    const val SETTLE = "rule Settle when PaidUnsettled { settled = true }"

    /** Invoices a payment can leave paid and unsettled, with the rule that settles them and any further declarations. */
    fun invoices(settleCondition: String = "paid >= total and not settled", settleRule: String = SETTLE, more: String = "") = """
        shape Invoice as act {
            total: decimal
            paid: decimal initially 0
            settled: boolean initially false
            noted: boolean initially false
            byPayment: boolean initially false
        }

        shape Payment as act {
            invoice: one Invoice
            amount: decimal
        }

        shape PaidUnsettled = Invoice where $settleCondition

        rule ApplyPayment when Payment {
            invoice.paid = invoice.paid + amount
            invoice.byPayment = true
        }

        $settleRule

        $more

        never (Invoice where paid >= total and not settled)
    """.trimIndent()

    /** One body takes every unsettled invoice into the forbidden state at once, and `Settle` fires for each. */
    const val PAY_EVERY_INVOICE = """
        shape PayAll as act { note: text }

        rule PayEverything when PayAll {
            for each invoice in (Invoice where not settled) {
                invoice.paid = invoice.total
            }
        }
    """

    /** Two more writers of what the constraint reads, each put right by `Settle`: one lowers the total, one unsettles. */
    const val DISCOUNT_AND_REOPEN = """
        shape Discount as act { invoice: one Invoice }
        shape Reopen as act { invoice: one Invoice }

        rule ApplyDiscount when Discount { invoice.total = invoice.total - 1 }
        rule ReopenInvoice when Reopen { invoice.settled = false }
    """

    /**
     * `Settle` settles an invoice, which takes it into the condition of `Unsettle`, which unsettles it inside the
     * same transaction; the invoice enters `PaidUnsettled` again and `Settle` fires for it a second time.
     */
    const val UNSETTLE_ONCE_SETTLED = """
        shape SettledUnnoted = Invoice where settled and not noted

        rule Unsettle when SettledUnnoted {
            settled = false
            noted = true
        }
    """

    /**
     * One write, to an account, takes every invoice of the account into the forbidden state; a rule creates an
     * invoice that is in it from the start; and a release takes a held invoice back into it. `Hold` puts each right.
     */
    val blockedAccounts = """
        shape Account as act { blocked: boolean initially false }
        shape Invoice { account: one Account, held: boolean initially false }
        shape Block as act { account: one Account }
        shape Charge as act { account: one Account }
        shape Release as act { invoice: one Invoice }

        shape BlockedUnheld = Invoice where account.blocked and not held

        rule BlockAccount when Block { account.blocked = true }
        rule OpenInvoice when Charge { Invoice from { account: account } }
        rule ReleaseInvoice when Release { invoice.held = false }
        rule Hold when BlockedUnheld { held = true }

        never (Invoice where account.blocked and not held)
    """.trimIndent()

    /** The record left in the forbidden state is the act being committed, by a rule fired at the act's own commit. */
    val orderPaidUpFront = """
        shape Order as act { total: decimal, paid: decimal initially 0, settled: boolean initially false, prepaid: boolean }

        shape Prepaid = Order where prepaid and paid < total
        shape PaidUnsettled = Order where paid >= total and not settled

        rule PayUpFront when Prepaid { paid = total }
        rule Settle when PaidUnsettled { settled = true }

        never (Order where paid >= total and not settled)
    """.trimIndent()

    /** The record is taken out of the forbidden state by a record created for it, not by a field of its own. */
    val receiptForAPaidInvoice = """
        shape Invoice as act { total: decimal, paid: decimal initially 0 }
        shape Payment as act { invoice: one Invoice, amount: decimal }
        shape Receipt { invoice: one Invoice }

        shape PaidNoReceipt = Invoice where paid >= total and not exists Receipt for this

        rule ApplyPayment when Payment { invoice.paid = invoice.paid + amount }
        rule IssueReceipt when PaidNoReceipt { Receipt from { invoice: this } }

        never (Invoice where paid >= total and not exists Receipt for this)
    """.trimIndent()

    /** The rule that leaves the invoice forbidden fires behind `after commit`, in a transaction without an act. */
    val paymentAppliedAfterCommit = """
        shape Invoice as act { total: decimal, paid: decimal initially 0, settled: boolean initially false }
        shape Payment as act { invoice: one Invoice, amount: decimal, applied: boolean initially false }

        shape Unapplied = Payment where not applied
        shape PaidUnsettled = Invoice where paid >= total and not settled

        rule ApplyPayment when Unapplied after commit, Hourly {
            invoice.paid = invoice.paid + amount
            applied = true
        }
        rule Settle when PaidUnsettled { settled = true }

        never (Invoice where paid >= total and not settled)
    """.trimIndent()

    /** The rule that leaves the invoice forbidden fires on a schedule's tick, in a transaction without an act. */
    val invoicePaidOnASchedule = """
        shape Invoice as act { total: decimal, paid: decimal initially 0, settled: boolean initially false, swept: boolean initially false }

        shape Unswept = Invoice where not swept
        shape PaidUnsettled = Invoice where paid >= total and not settled

        rule Sweep when Unswept on Daily {
            paid = total
            swept = true
        }
        rule Settle when PaidUnsettled { settled = true }

        never (Invoice where paid >= total and not settled)
    """.trimIndent()

    /**
     * The specs the compiler accepts through the three proofs, by name. In each, the rule that puts a record right
     * fires for every record that enters the forbidden state, one an act brings in that state included, so the
     * constraint refuses no act and no firing.
     */
    val accepted: Map<String, String> = mapOf(
        "invoices settled at close" to invoices(),
        "invoices with two more writers and a body over every invoice" to invoices(more = DISCOUNT_AND_REOPEN + PAY_EVERY_INVOICE),
        "invoices unsettled once settled" to invoices(more = UNSETTLE_ONCE_SETTLED),
        "blocked accounts" to blockedAccounts,
        "order paid up front" to orderPaidUpFront,
        "receipt for a paid invoice" to receiptForAPaidInvoice,
        "payment applied after commit" to paymentAppliedAfterCommit,
        "invoice paid on a schedule" to invoicePaidOnASchedule,
    )
}
