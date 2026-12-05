package velle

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

    private val reorderPoints = """
        act Drug {
            name: text
            reorderPoint: integer
        }

        transient act SetReorderPoint {
            drug: one Drug
            newPoint: integer
        }

        never (SetReorderPoint where newPoint < 0)

        never (Drug where reorderPoint < 0)

        rule ApplyReorderPoint when SetReorderPoint {
            drug.reorderPoint = newPoint
        }
    """.trimIndent()

    @Test
    fun `a request turned away below zero keeps the stored value its rule copies at zero or more`() = assertValidates(reorderPoints)

    @Test
    fun `without the refusal of the request the rule that copies its value is shown to break it`() {
        val source = reorderPoints.replace("never (SetReorderPoint where newPoint < 0)", "")
        val refused = refusals("V10", source)
        assertEquals(1, refused.size, diagnostics(source).toString())
        assertTrue("rule 'ApplyReorderPoint' breaks it: firing for a SetReorderPoint with" in refused.single(), refused.single())
    }

    @Test
    fun `a refusal that reads records its own rule creates is read when the request arrives, so it is taken to hold before the rule`() = assertValidates(
        """
            act Drug {
                name: text
                reorderPoint: integer
            }

            act ReorderPointChange {
                drug: one Drug
                setTo: integer
            }

            transient act SetReorderPoint {
                drug: one Drug
                newPoint: integer
            }

            never (SetReorderPoint where newPoint < 0 or exists (ReorderPointChange where setTo > 1000))

            never (Drug where reorderPoint < 0)

            rule ApplyReorderPoint when SetReorderPoint {
                drug.reorderPoint = newPoint
                ReorderPointChange from { drug: drug, setTo: newPoint }
            }
        """.trimIndent(),
    )

    @Test
    fun `a refusal is not taken to hold before a rule when another rule of the request changes what it reads`() {
        // each rule alone keeps `spent <= limit` when the refusal holds before it; one after the other they do not,
        // since the second runs on what the first left: spent 0, limit 5, amount 5 ends at spent 5, limit 0
        val source = """
            act Budget {
                name: text
                spent: integer
                limit: integer
            }

            transient act Spend {
                budget: one Budget
                amount: integer
            }

            never (Spend where amount < 0 or amount > budget.limit - budget.spent)

            never (Budget where spent > limit)

            rule AddToSpent when Spend {
                budget.spent = budget.spent + amount
            }

            rule LowerLimit when Spend {
                budget.limit = budget.limit - amount
            }
        """.trimIndent()
        val refused = refusals("V10", source)
        assertTrue(refused.isNotEmpty(), diagnostics(source).toString())
        assertTrue(refused.all { message -> "(Budget where spent > limit)" in message && "breaks it" in message }, refused.toString())

        // with one rule of the request the same refusal is taken to hold before it
        assertValidates(source.replace(Regex("""rule LowerLimit when Spend \{[^}]*}"""), ""))
    }

    @Test
    fun `a refusal that reads is held beside a rule that moves the reference is read where the transaction closes, so it is not taken to hold before the rule`() {
        val source = """
            act Employee { name: text }

            act Shop {
                name: text
                manager: one Employee
                handOvers: integer initially 0
            }

            transient act ReplaceManager {
                shop: one Shop
                departing: one Employee
                successor: one Employee
                handOversSoFar: integer
            }

            never (ReplaceManager where handOversSoFar < 0 or departing is held)

            never (Shop where handOvers < 0)

            rule ApplyReplace when ReplaceManager {
                shop.manager = successor
                shop.handOvers = handOversSoFar
            }
        """.trimIndent()
        val refused = refusals("V10", source)
        assertEquals(1, refused.size, diagnostics(source).toString())
        assertTrue("rule 'ApplyReplace' breaks it: firing for a ReplaceManager with" in refused.single(), refused.single())

        // the half that reads no reference, as a refusal of its own, is read when the request arrives and proves it
        assertValidates(source.replace("handOversSoFar < 0 or departing is held)", "departing is held)\nnever (ReplaceManager where handOversSoFar < 0)"))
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
    fun `a delete that leaves an order with the one line item the prohibition forbids is shown with its records`() {
        val refused = refusals("V26", """
            act Order { code: text }
            shape LineItem { order: one Order? initially required, sku: text }
            never (Order where count(lineItems) == 1)
            transient act Remove { item: one LineItem }
            rule ApplyRemove when Remove { delete item }
        """.trimIndent())
        assertEquals(1, refused.size, refused.toString())
        // the order has two line items before the delete: the one removed, and one more the example names; no record the firing does not need is shown
        assertTrue(
            "rule 'ApplyRemove' breaks it: firing for a Remove with item the first LineItem below, and a first LineItem with order the Order below and sku \"\", " +
                "and an Order with code \"\", and a second LineItem with sku \"\" and order the Order above, it leaves" in refused.single(),
            refused.single(),
        )
    }

    @Test
    fun `a delete that can only lower a count the prohibition caps is proven`() {
        assertEquals(emptyList(), refusals("V26", """
            act Order { code: text }
            shape LineItem { order: one Order? initially required, sku: text }
            never (Order where count(lineItems where sku == "bolt") > 3)
            transient act Remove { item: one LineItem }
            rule ApplyRemove when Remove { delete item }
        """.trimIndent()))
    }

    @Test
    fun `a rename to a name another record may have is shown with the two records of one shape told apart`() {
        val refused = refusals("V10", """
            act Field { kindName: text, name: text }
            act RenameField { field: one Field, newName: text }
            never (Field where count(Field where kindName == this.kindName and name == this.name) > 1)
            rule ApplyRename when RenameField { field.name = newName }
        """.trimIndent())
        assertEquals(1, refused.size, refused.toString())
        assertTrue(
            "rule 'ApplyRename' breaks it: firing for a RenameField with field the first Field below and newName \"B\", " +
                "and a first Field with kindName \"\" and name \"A\", and a second Field with kindName \"\" and name \"B\", it leaves" in refused.single(),
            refused.single(),
        )
    }

    /**
     * The lookup pattern of patterns.md, "An act that names a record by its values", inline in three prohibitions over
     * standing readings, beside a rule that assigns the name the lookups read.
     */
    private val fieldsLookedUpInline = """
            act Field {
                kindName: text
                name: text
                options: many text
            }

            act Submission {
                kindName: text
            }

            act Reading {
                submission: one Submission
                fieldName: text
                value: text?
            }

            act RenameField {
                field: one Field
                newName: text
            }

            never (Field where count(Field where kindName == this.kindName and name == this.name) > 1)
            never (Reading where not exists (Field where kindName == this.submission.kindName and name == this.fieldName))
            never (Reading where value is some
                and not exists (Field where kindName == this.submission.kindName and name == this.fieldName
                                and exists (options as o where o == this.value)))

            rule ApplyRename when RenameField {
                field.name = newName
            }
        """.trimIndent()

    @Test
    fun `a rename is shown to break each of three lookups, the last with the value its field's many values hold`() {
        val refused = refusals("V10", fieldsLookedUpInline)
        assertEquals(3, refused.size, refused.toString())
        assertEquals(emptyList(), refused.filter { message -> "breaks it: firing for" !in message }, "every prohibition is shown the records that break it")
        // the third lookup has `exists (options as o where o == this.value)` in its filter: the example gives the field the value the reading holds
        assertTrue(
            refused.any { message ->
                "firing for a RenameField with field the Field below and newName \"\", " +
                    "and a Reading with value \"\" and submission the Submission below and fieldName \"A\", and a Submission with kindName \"B\", " +
                    "and a Field with kindName \"B\" and name \"A\" and options [\"\"], it leaves" in message
            },
            refused.toString(),
        )
    }

    @Test
    fun `a rename the lookup of a reading breaks is shown with letters for the texts the solver made up`() {
        val refused = refusals("V10", fieldsLookedUpInline)
        val shownWithAnExample = refused.filter { message -> "breaks it: firing for" in message }
        assertTrue(shownWithAnExample.isNotEmpty(), refused.toString())
        assertEquals(emptyList(), refused.filter { message -> Regex("\"!\\d+!\"").containsMatchIn(message) }, "no text of the solver's own is shown")
        // the solver made up the three texts, which are shown as "A", "B", and "C" in the order the example names them
        assertTrue(
            shownWithAnExample.any { message ->
                "firing for a RenameField with field the Field below and newName \"A\", " +
                    "and a Reading with submission the Submission below and fieldName \"B\", and a Submission with kindName \"C\", " +
                    "and a Field with kindName \"C\" and name \"B\", it leaves" in message
            },
            shownWithAnExample.toString(),
        )
    }

    @Test
    fun `a count that falls through records the rule does not name is not proven, and no example is given`() {
        // deleting a zone leaves every shelf that pointed at it with no zone, so the count can only fall; the shelves are not named
        val refused = refusals("V26", """
            act Warehouse { name: text }
            act Zone { active: boolean }
            act Shelf { zone: one Zone?, label: text }
            never (Warehouse where count(Shelf where zone?.active) > 5)
            transient act CloseZone { zone: one Zone }
            rule ApplyClose when CloseZone { delete zone }
        """.trimIndent())
        assertEquals(1, refused.size, refused.toString())
        assertTrue("may break it, and the compiler cannot prove it does not, because it does not work out the value of `count(Shelf where zone?.active)`, since it counts only the records it can name, and there may be others" in refused.single(), refused.single())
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

    /** The shape of pharmacy's balance: a return to stock makes its fill leave `ConsumingFill`, the filter of the sum. [fillBound] says what holds of a fill's quantity. */
    private fun returnThatTakesAFillOutOfTheSum(fillBound: String) = """
        act StockLot {
            received: integer
            onHand: integer = received - sum(fills where ConsumingFill, quantity)
        }

        act Fill {
            lot: one StockLot
            quantity: integer
            collected: boolean initially false
        }

        $fillBound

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
    """.trimIndent()

    @Test
    fun `a return to stock that takes a fill out of the sum's filter is proven to keep the balance, since no other fill changes its place`() {
        assertEquals(emptyList(), refusals("V29", returnThatTakesAFillOutOfTheSum("never (Fill where quantity < 0)")))
    }

    @Test
    fun `the same return with nothing said of a fill's quantity breaks the balance, and is shown with a fill below zero`() {
        val refused = refusals("V29", returnThatTakesAFillOutOfTheSum(""))
        assertEquals(1, refused.size, refused.toString())
        assertTrue("the rule breaks it: firing for a first Fill with lot the StockLot below" in refused.single(), refused.single())
        assertTrue(Regex("quantity -\\d").containsMatchIn(refused.single()), refused.single())
    }

    @Test
    fun `a return of a fill that waited at the counter is shown with the day the fill captured and the verification it needs`() {
        // the rule's condition reads a captured value and an `exists` over a filtered collection, as `rule ReturnUncollected` of examples/pharmacy/pharmacy.velle does
        val refused = refusals("V29", """
            act StockLot {
                received: integer
                onHand: integer = received - sum(fills where ConsumingFill, quantity)
            }

            act Fill {
                lot: one StockLot
                quantity: integer
            }

            act Verification {
                fill: one Fill unique
                approved: boolean
            }

            shape ReturnToStock {
                fill: one Fill
                returnedOn: Date
            }

            shape ConsumingFill = Fill where not exists ReturnToStock for this

            shape VerifiedFill = Fill where exists (verifications where approved)

            shape ReadyForPickup = VerifiedFill where not exists ReturnToStock for this {
                captured readyOn: Date = today
            }

            shape Uncollected = ReadyForPickup where readyOn < today - 10 days

            never (StockLot where onHand < 0)

            rule ReturnUncollected when Uncollected on Nightly {
                ReturnToStock from { fill: this, returnedOn: today }
            }
        """.trimIndent())
        assertEquals(1, refused.size, refused.toString())
        assertTrue("the rule breaks it: firing for a first Fill with lot the StockLot below" in refused.single(), refused.single())
        assertTrue(Regex("quantity -\\d+ and readyOn \\d{4}-\\d{2}-\\d{2}").containsMatchIn(refused.single()), refused.single())
        assertTrue("a Verification with fill the first Fill above and approved true" in refused.single(), refused.single())
    }

    @Test
    fun `the pharmacy with nothing said of a fill's quantity is shown the fill below zero that its nightly return breaks the balance with`() {
        val boundOnAFill = "never (Fill where quantity <= 0)"
        val pharmacy = java.io.File("../examples/pharmacy/pharmacy.velle").readText()
        assertTrue(boundOnAFill in pharmacy, "examples/pharmacy/pharmacy.velle no longer holds `$boundOnAFill`")
        val refused = refusals("V29", pharmacy.replace(boundOnAFill, ""))
        assertEquals(1, refused.size, refused.toString())
        assertTrue("the 'never' (StockLot where onHand < 0)" in refused.single(), refused.single())
        assertTrue("the rule breaks it: firing for a first Fill with lot the StockLot below and quantity -" in refused.single(), refused.single())
        assertTrue(Regex("readyOn \\d{4}-\\d{2}-\\d{2}").containsMatchIn(refused.single()), refused.single())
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

    /** Preview environments torn down after seven days, with [policy] the prohibition that reads across them. */
    private fun teardown(policy: String) = """
        act Environment {
            name: text unique
            holdsCustomerData: boolean initially false
            createdOn: timestamp on create
        }

        act Server {
            environment: one Environment
            isPublic: boolean initially false
        }

        act Database {
            environment: one Environment
            backedUp: boolean initially false
        }

        $policy

        shape Expired = Environment where createdOn < now - 7 days

        rule TerminateServers when (Server where environment is Expired) on Nightly {
            delete this
        }

        rule DropDatabases when (Database where environment is Expired) on Nightly {
            delete this
        }

        rule RemoveEnvironment when (Expired where this is not held) on Nightly {
            delete this
        }
    """.trimIndent()

    @Test
    fun `a server removed can only take a database out of the state an exists with a filter forbids`() {
        assertEquals(emptyList(), diagnostics(teardown("never (Database where not backedUp and exists (Server where environment == this.environment and isPublic))")))
    }

    @Test
    fun `an environment removed only where nothing holds it leaves every server's environment as it was`() {
        assertEquals(emptyList(), diagnostics(teardown("never (Server where isPublic and environment.holdsCustomerData)")))
    }

    @Test
    fun `an environment removed whether or not a server holds it is not proven to keep the servers' prohibition`() {
        val removedWhileHeld = teardown("never (Server where isPublic and environment.holdsCustomerData)").replace("(Expired where this is not held)", "Expired")
        assertTrue(diagnostics(removedWhileHeld).isNotEmpty(), "the delete is accepted with nothing said of the servers that point at the environment")
    }

    // ── a collection that holds a record, and a limit of one record ──────────

    /** Orders shipped nightly once they have a line, with [saidOfEveryLine] a prohibition over the lines. */
    private fun shippedOnceItHasALine(saidOfEveryLine: String) = """
        act Order {
            onHold: boolean initially false
            shipped: boolean initially false
        }

        act Line {
            order: one Order
            quantity: integer
        }

        $saidOfEveryLine

        never (Order where shipped and onHold)

        rule ShipOrder when (Order where not shipped and exists Line for this) on Nightly {
            this.shipped = true
        }
    """.trimIndent()

    @Test
    fun `an order that has a line is an order a prohibition over every line speaks of`() =
        // the order has a line, no line is on an order on hold, so the order shipped is not on hold
        assertValidates(shippedOnceItHasALine("never (Line where order.onHold)"))

    @Test
    fun `a prohibition over the lines that says nothing of their order leaves the shipment not proven`() {
        val refused = refusals("V10", shippedOnceItHasALine("never (Line where quantity < 0)"))
        assertEquals(1, refused.size, refused.toString())
        assertTrue("rule 'ShipOrder'" in refused.single(), refused.single())
    }

    /** Pairs of flags marked nightly as flags of one account, with [limit] what is said of how many flags an account has. */
    private fun pairsOfFlagsOnOneAccount(limit: String) = """
        act Account {
            name: text
        }

        act Flag {
            account: one Account
        }

        act Pair {
            first: one Flag
            second: one Flag
            onOneAccount: boolean initially false
        }

        $limit

        never (Pair where onOneAccount and first != second)

        rule MarkPair when (Pair where not onOneAccount and first.account == second.account) on Nightly {
            this.onOneAccount = true
        }
    """.trimIndent()

    @Test
    fun `under a limit of one flag for an account, two flags found on one account are one flag`() =
        // both flags of the pair are flags of the first one's account, which has at most one, so they are the same flag
        assertValidates(pairsOfFlagsOnOneAccount("never (Account where count(Flag where account == this) > 1)"))

    @Test
    fun `without the limit two flags found on one account may be two flags`() {
        val refused = refusals("V10", pairsOfFlagsOnOneAccount(""))
        assertEquals(1, refused.size, refused.toString())
        assertTrue("rule 'MarkPair' breaks it" in refused.single(), refused.single())
    }
}
