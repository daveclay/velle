package velle

import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * A `never` over stored records is kept by every rule that can change what it reads (checks.md V10, V26, V29). The
 * compiler asks the solver, through the translation of each such rule's body, whether a record the prohibition
 * forbids can be there after the body when none was before. Each test is one firing the solver proves keeps a
 * prohibition, or one it shows or cannot prove breaks it.
 */
class NeverProofTest {

    private fun diagnostics(source: String): List<String> = Validator.validate(source).map { diagnostic -> diagnostic.toString() }

    private fun assertValidates(source: String) = assertEquals(emptyList(), diagnostics(source), source)

    private fun refusals(code: String, source: String): List<String> = diagnostics(source).filter { diagnostic -> diagnostic.startsWith("[$code]") }

    // ── V10: a rule that assigns a field the prohibition reads ───────────────

    private val deposits = """
        act Account {
            balance: decimal initially 0
        }

        act Deposit {
            account: one Account
            amount: decimal
        }

        never (Deposit where amount <= 0)

        never (Account where balance < 0)
    """.trimIndent()

    @Test
    fun `a rule that only adds a positive amount keeps a balance that never goes below zero`() = assertValidates(deposits + """

        rule ApplyDeposit when Deposit {
            account.balance = account.balance + amount
        }
    """.trimIndent())

    @Test
    fun `without the bound on the amount the rule is shown to break it`() {
        val source = deposits.replace("never (Deposit where amount <= 0)", "") + """

            rule ApplyDeposit when Deposit {
                account.balance = account.balance + amount
            }
        """.trimIndent()
        val refused = refusals("V10", source)
        assertEquals(1, refused.size, diagnostics(source).toString())
        assertTrue("rule 'ApplyDeposit' breaks it: firing for a Deposit with" in refused.single(), refused.single())
    }

    @Test
    fun `a rule that takes the amount away is shown to break it`() {
        val source = deposits + """

            rule ApplyWithdrawal when Deposit {
                account.balance = account.balance - amount
            }
        """.trimIndent()
        val refused = refusals("V10", source)
        assertEquals(1, refused.size, diagnostics(source).toString())
        assertTrue("breaks it: firing for a Deposit with" in refused.single(), refused.single())
    }

    @Test
    fun `a rule that sets a flag the prohibition forbids is shown to break it`() {
        val refused = refusals("V10", """
            act Account {
                suspended: boolean initially false
            }

            act Suspend {
                account: one Account
            }

            rule ApplySuspend when Suspend {
                account.suspended = true
            }

            never (Account where suspended)
        """.trimIndent())
        assertEquals(1, refused.size, refused.toString())
        assertTrue("rule 'ApplySuspend' breaks it" in refused.single(), refused.single())
    }

    @Test
    fun `a nightly rule may read a prohibition a commit-triggered rule must not, since every prohibition holds between transactions`() {
        // the bound on the amount is not one the door checks (a rule creates Deposits), so a commit-triggered rule
        // may not take it; a nightly rule starts from a stored state, which keeps every prohibition
        val source = """
            act Account {
                balance: decimal initially 0
            }

            act Deposit {
                account: one Account
                amount: decimal
                applied: boolean initially false
            }

            transient act Pay {
                account: one Account
                amount: decimal
            }

            rule RecordPay when Pay {
                Deposit from { account: account, amount: amount }
            }

            never (Deposit where amount <= 0)

            never (Account where balance < 0)

            shape UnappliedDeposit = Deposit where not applied
        """.trimIndent()
        assertValidates(source + """

            rule ApplyDeposit when UnappliedDeposit on Nightly {
                account.balance = account.balance + amount
                this.applied = true
            }
        """.trimIndent())
        val refused = refusals("V10", source + """

            rule ApplyDeposit when UnappliedDeposit {
                account.balance = account.balance + amount
                this.applied = true
            }
        """.trimIndent())
        assertEquals(1, refused.size, refused.toString())
    }

    // ── V29: a firing with nobody asking that creates a record the prohibition reads ─

    private fun surveyFile(name: String): String {
        var directory: Path? = Path.of("").toAbsolutePath()
        while (directory != null && !Files.isDirectory(directory.resolve("working-docs"))) directory = directory.parent
        return Files.readString(directory!!.resolve("working-docs/examples/survey/$name"))
    }

    /**
     * A balance that is a sum, a prohibition that it never goes below zero, and a nightly rule that returns an
     * uncollected fill to stock, cut down from pharmacy's return to stock (OQ53, P4).
     */
    private val returnToStock = """
        act StockLot {
            received: integer
            onHand: integer = received - sum(fills, quantity) + sum(returns, quantity)
        }

        act Fill {
            lot: one StockLot
            quantity: integer
            collected: boolean initially false
        }

        act Return {
            lot: one StockLot
            fill: one Fill
            quantity: integer
        }

        shape Uncollected = Fill where not collected and not exists Return for this

        never (StockLot where onHand < 0)

        rule ReturnUncollected when Uncollected on Nightly {
            Return from { lot: lot, fill: this, quantity: quantity }
        }
    """.trimIndent()

    @Test
    fun `the return to stock as written is not proven, since a fill of a negative quantity lowers the balance`() {
        val source = returnToStock
        val refused = refusals("V29", source)
        assertEquals(1, refused.size, diagnostics(source).toString())
        assertTrue("rule 'ReturnUncollected' creates a 'Return' on Nightly" in refused.single(), refused.single())
        assertTrue("the rule may break it" in refused.single() || "the rule breaks it" in refused.single(), refused.single())
    }

    @Test
    fun `the return to stock with every quantity zero or more is proven`() {
        val source = returnToStock + "\n\nnever (Fill where quantity < 0)\n"
        assertEquals(emptyList(), refusals("V29", source), diagnostics(source).toString())
    }

    @Test
    fun `a scheduled cancellation is shown to leave a shipment of a cancelled order`() {
        val refused = refusals("V29", """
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
        """.trimIndent())
        assertEquals(1, refused.size, refused.toString())
        assertTrue("the rule breaks it: firing for an Order" in refused.single(), refused.single())
    }

    @Test
    fun `a nightly rule creating a record the prohibition forbids only of another kind keeps it`() = assertValidates("""
        act Order {
            amount: decimal
        }

        shape Reminder {
            order: one Order
            level: integer
        }

        never (Reminder where level < 1)

        shape UnremindedOrder = Order where not exists Reminder for this

        rule Remind when UnremindedOrder on Nightly {
            Reminder from { order: this, level: 1 }
        }
    """.trimIndent())

    // ── V26: a delete of a record of another shape the prohibition reads ─────

    @Test
    fun `releasing a hold can only take a hold away, so it keeps a shipped order free of holds`() = assertValidates("""
        act Order {
            shipped: boolean
        }

        shape Hold {
            order: one Order
            reason: text
        }

        never (Order where shipped and exists Hold for this)

        transient act PlaceHold {
            order: one Order
            reason: text
        }

        rule RecordHold when PlaceHold {
            Hold from { order: order, reason: reason }
        }

        transient act Release {
            hold: one Hold
        }

        rule ApplyRelease when Release {
            delete hold
        }
    """.trimIndent())

    @Test
    fun `a delete that empties an order the prohibition requires to hold items is shown with the order it empties`() {
        // the order is a record the example only points at, and the replay reads it from the store to find it emptied
        val refused = refusals("V26", """
            act Order { code: text }
            shape LineItem { order: one Order? initially required, sku: text }
            never (Order where count(lineItems) == 0)
            transient act Remove { item: one LineItem }
            rule ApplyRemove when Remove { delete item }
        """.trimIndent())
        assertEquals(1, refused.size, refused.toString())
        assertTrue("breaks it: firing for a Remove with item the LineItem below, and a LineItem with order an Order" in refused.single(), refused.single())
    }

    @Test
    fun `a delete read through a count the compiler does not work out afterwards is not proven`() {
        val refused = refusals("V26", """
            act Order { code: text }
            shape LineItem { order: one Order? initially required, sku: text }
            never (Order where count(lineItems) == 1)
            transient act Remove { item: one LineItem }
            rule ApplyRemove when Remove { delete item }
        """.trimIndent())
        assertEquals(1, refused.size, refused.toString())
        assertTrue("may break it, and the compiler cannot prove it does not" in refused.single(), refused.single())
    }

    @Test
    fun `a reference to a deleted record reads as absent afterwards`() {
        // the body deletes the shelf the note points at, so the note has no shelf afterwards and leaves the condition
        val model = Model(Parser.parse("""
            act Shelf {
                label: text
            }

            act Note {
                shelf: one Shelf?
                words: text
            }

            rule DropShelf when (Note where shelf is some) after commit, Hourly {
                delete shelf
            }
        """.trimIndent()))
        val answer = velle.translation.ConditionProver(model).leavesItsCondition(model.rules.getValue("DropShelf"))
        assertEquals(velle.translation.ConditionAnswer.Proven, answer)
    }

    // ── what the never proofs answer of the exhibits other open questions hold ─

    @Test
    fun `a return to stock that takes a fill out of the consuming set is not proven, since a fill leaving a sum's filter is not followed`() {
        // the shape of pharmacy's balance in OQ53's exhibit P4: the return makes its fill leave ConsumingFill
        val refused = refusals("V29", """
            act StockLot {
                received: integer
                onHand: integer = received - sum(fills where ConsumingFill, quantity)
            }

            act Fill {
                lot: one StockLot
                quantity: integer
                collected: boolean initially false
            }

            never (Fill where quantity < 0)

            shape ReturnToStock {
                fill: one Fill
                returnedOn: Date
            }

            shape ConsumingFill = Fill where not exists ReturnToStock for this

            shape Uncollected = Fill where not collected and not exists ReturnToStock for this

            never (StockLot where onHand < 0)

            rule ReturnUncollected when Uncollected on Nightly {
                ReturnToStock from { fill: this, returnedOn: today }
            }
        """.trimIndent())
        assertEquals(1, refused.size, refused.toString())
        assertTrue("the rule may break it, and the compiler cannot prove it does not" in refused.single(), refused.single())
    }

    @Test
    fun `a prohibition over a walk beside a rule that sets the relationship is not proven, since the walk is not followed`() {
        val refused = refusals("V10", """
            act Kind {
                name: text
                parent: one Kind?
                ancestors: many Kind = walk parent
            }

            transient act Reparent {
                kind: one Kind
                newParent: one Kind
            }

            rule ApplyReparent when Reparent {
                this.kind.parent = this.newParent
            }

            never (Kind where this in ancestors)
        """.trimIndent())
        assertEquals(1, refused.size, refused.toString())
        assertTrue("may break it, and the compiler cannot prove it does not" in refused.single(), refused.single())
    }

    @Test
    fun `the two teardown deletes stay not proven`() {
        // a server removed can only take a database out of the forbidden state, and an environment removed only where
        // nothing holds it; the solver follows neither the filtered exists nor what 'is not held' says of the servers
        for (name in listOf("66-teardown-never-exists-deleted-refused.velle", "66-teardown-never-through-reference-refused.velle")) {
            val refused = refusals("V26", surveyFile(name))
            assertEquals(1, refused.size, "$name: $refused")
            assertTrue("may break it, and the compiler cannot prove it does not" in refused.single(), refused.single())
        }
    }
}
