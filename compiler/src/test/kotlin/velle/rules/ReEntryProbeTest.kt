package velle.rules

import velle.*
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/**
 * What Velle does today when a record enters a rule's condition a second time (OQ334).
 * These tests pin today's behaviour, which the OQ's decisions may change.
 */
class ReEntryProbeTest {

    private fun system(spec: String): VelleSystem {
        val errors = Validator.validate(spec).filter { diagnostic -> !diagnostic.advisory }
        check(errors.isEmpty()) { errors.toString() }
        return VelleSystem(Model(Parser.parse(spec)))
    }

    private fun VelleSystem.accept(shape: String, vararg fields: Pair<String, Any?>): Long =
        commit(shape, fields.toMap()).let { result -> assertIs<CommitResult.Accepted>(result, "refused: $result").id }

    private val outstandingInvoices = """
        act Invoice {
            due: Date
            paid: boolean initially false
        }

        act Payment {
            invoice: one Invoice
        }

        act Reversal {
            invoice: one Invoice
        }

        shape Notice {
            invoice: one Invoice
        }

        shape Reminder {
            invoice: one Invoice
        }

        shape Outstanding = Invoice where not paid

        rule RecordPayment when Payment {
            invoice.paid = true
        }

        rule ReversePayment when Reversal {
            invoice.paid = false
        }

        rule NoticeOnEntry when Outstanding {
            Notice from { invoice: this }
        }

        rule RemindOnSchedule when (Outstanding where not exists (Reminder where invoice == this)) on Daily {
            Reminder from { invoice: this }
        }
    """.trimIndent()

    @Test
    fun `on re-entry the rule on commit fires again and the guarded rule on a schedule does not`() {
        val system = system(outstandingInvoices)
        system.scope {
            val invoice = system.accept("Invoice", "due" to LocalDate.of(2026, 2, 1))
            system.tick("Daily")
            system.accept("Payment", "invoice" to invoice)
            system.accept("Reversal", "invoice" to invoice)
            system.advanceDays(1)
            system.tick("Daily")
        }
        assertEquals(2, system.instancesOf("Notice").size, "two entries into Outstanding, two notices")
        assertEquals(1, system.instancesOf("Reminder").size, "the first reminder still exists, so the guard stays false")
    }

    private val flickeringAccount = """
        act Account {
            balance: decimal
            recharged: boolean initially false
        }

        shape DelinquencyFlag {
            account: one Account
        }

        shape Delinquent = Account where balance < 0
        shape Zeroed = Account where balance == 0

        rule Forgive when Delinquent {
            balance = 0
        }

        rule Recharge when (Zeroed where not recharged) {
            balance = -1
            recharged = true
        }

        rule Flag when Delinquent {
            DelinquencyFlag from { account: this }
        }
    """.trimIndent()

    @Test
    fun `a record that leaves and re-enters within one transaction fires the rule twice`() {
        val system = system(flickeringAccount)
        system.scope { system.accept("Account", "balance" to (-5).toBigDecimal()) }
        assertEquals(2, system.instancesOf("DelinquencyFlag").size, "one request, two entries into Delinquent, two flags")
    }

    private val approvalLevels = """
        act Approver {
            name: text
            limit: decimal
        }

        act Level {
            rank: integer
            approver: one Approver
        }

        act PurchaseRequest {
            amount: decimal
            level: integer initially 1
        }

        shape AutoApprovable = PurchaseRequest where exists (Level where rank == this.level and approver.limit >= this.amount)

        rule AutoApprove when AutoApprovable {
            level = level + 1
        }
    """.trimIndent()

    private fun VelleSystem.seedLevels(firstLimit: Int, secondLimit: Int, thirdLimit: Int) {
        for ((rank, limit) in listOf(1 to firstLimit, 2 to secondLimit, 3 to thirdLimit)) {
            val approver = accept("Approver", "name" to "approver $rank", "limit" to limit.toBigDecimal())
            accept("Level", "rank" to rank, "approver" to approver)
        }
    }

    @Test
    fun `a rule whose body leaves the record in its condition is refused as a loop`() {
        val codes = Validator.validate(approvalLevels).filter { diagnostic -> !diagnostic.advisory }.map { diagnostic -> diagnostic.code }
        assertEquals(listOf("V16"), codes)
    }

    private val approvalLevelsWithRecheck = """
        act Approver {
            name: text
            limit: decimal
        }

        act Level {
            rank: integer
            approver: one Approver
        }

        act PurchaseRequest {
            amount: decimal
            level: integer initially 1
            checked: boolean initially false
        }

        shape AutoApprovable = PurchaseRequest where not checked and exists (Level where rank == this.level and approver.limit >= this.amount)

        rule AutoApprove when AutoApprovable {
            level = level + 1
            checked = true
        }

        rule Recheck when (PurchaseRequest where checked) {
            checked = false
        }
    """.trimIndent()

    @Test
    fun `a second rule that puts the record back runs the record through the first rule again`() {
        val system = system(approvalLevelsWithRecheck)
        system.scope {
            system.seedLevels(firstLimit = 1000, secondLimit = 1000, thirdLimit = 0)
            val request = system.accept("PurchaseRequest", "amount" to 500.toBigDecimal())
            assertEquals("3", system.get(request, "level").toString(), "two steps in one request: level 1 to 2 to 3")
        }
    }
}
