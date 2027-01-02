package velle.constraints

import velle.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * A `never` over stored records is a limit the rules work within. A rule that an act sets off is asked nothing:
 * the runtime turns the act away where the transaction closes. A rule that fires without an act has no
 * act to turn away, so the compiler asks the solver, through the translation of the rule's body, whether the
 * rule applies to a record the constraint forbids its effect for (checks.md V10, V26, V29). Each test is one spec
 * that compiles, one the solver shows such a record for, or one the solver cannot tell of.
 */
class NeverProofTest {

    private fun diagnostics(source: String): List<String> = Validator.validate(source).map { diagnostic -> diagnostic.toString() }

    private fun assertValidates(source: String) = assertEquals(emptyList(), diagnostics(source), source)

    private fun refusals(code: String, source: String): List<String> = diagnostics(source).filter { diagnostic -> diagnostic.startsWith("[$code]") }

    /** The records a message names as the case the spec leaves unanswered, which are told with no value of any field. */
    private fun assertNamesNoValue(message: String) {
        val recordsOfTheCase = message.substringAfter("for a record the rule applies to: ").substringBefore(". No act is there")
        assertTrue(recordsOfTheCase.none { character -> character.isDigit() || character == '"' }, recordsOfTheCase)
    }

    // ── V10: a rule that assigns a field the constraint reads ───────────────

    private val deposits = """
        shape Account as act {
            balance: decimal initially 0
        }

        shape Deposit as act {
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
    fun `without the bound on the amount the rule a request sets off still compiles`() = assertValidates(
        deposits.replace("never (Deposit where amount <= 0)", "") + """

            rule ApplyDeposit when Deposit {
                account.balance = account.balance + amount
            }
        """.trimIndent(),
    )

    private val reorderPoints = """
        shape Drug as act {
            name: text
            reorderPoint: integer
        }

        act SetReorderPoint {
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
    fun `without the refusal of the request the rule that copies its value still compiles`() =
        assertValidates(reorderPoints.replace("never (SetReorderPoint where newPoint < 0)", ""))

    @Test
    fun `a refusal that reads records its own rule creates is read when the request arrives, so it is taken to hold before the rule`() = assertValidates(
        """
            shape Drug as act {
                name: text
                reorderPoint: integer
            }

            shape ReorderPointChange as act {
                drug: one Drug
                setTo: integer
            }

            act SetReorderPoint {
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
    fun `two rules of one request that each change what a constraint over a stored record reads compile`() = assertValidates("""
        shape Budget as act {
            name: text
            spent: integer
            limit: integer
        }

        act Spend {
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
    """.trimIndent())

    @Test
    fun `a rule that assigns a field a constraint reads, beside a refusal that reads is held, compiles whichever sentence holds the bound`() {
        val source = """
            shape Employee as act { name: text }

            shape Shop as act {
                name: text
                manager: one Employee
                handOvers: integer initially 0
            }

            act ReplaceManager {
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
        assertValidates(source)
        assertValidates(source.replace("handOversSoFar < 0 or departing is held)", "departing is held)\nnever (ReplaceManager where handOversSoFar < 0)"))
    }

    @Test
    fun `a rule a request sets off that takes the amount away compiles, since the request that overdraws is turned away`() = assertValidates(deposits + """

        rule ApplyWithdrawal when Deposit {
            account.balance = account.balance - amount
        }
    """.trimIndent())

    @Test
    fun `a rule that always sets the flag a constraint forbids cannot take effect beside the constraint, and the spec is refused`() {
        val refused = refusals("V41", """
            shape Account as act {
                suspended: boolean initially false
            }

            shape Suspend as act {
                account: one Account
            }

            rule ApplySuspend when Suspend {
                account.suspended = true
            }

            never (Account where suspended)
        """.trimIndent())
        assertEquals(1, refused.size, refused.toString())
        assertTrue("rule 'ApplySuspend' and the 'never' (Account where suspended) cannot both take effect" in refused.single(), refused.single())
    }

    @Test
    fun `a nightly rule rests on every constraint over stored records, and the same rule set off by a commit is asked nothing`() {
        // a nightly rule starts from a stored state, which keeps every constraint, so the bound on the amount shows
        // that adding the amount keeps the balance; a rule a commit sets off works within the constraint at run time
        val source = """
            shape Account as act {
                balance: decimal initially 0
            }

            shape Deposit as act {
                account: one Account
                amount: decimal
                applied: boolean initially false
            }

            act Pay {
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
        assertValidates(source + """

            rule ApplyDeposit when UnappliedDeposit {
                account.balance = account.balance + amount
                this.applied = true
            }
        """.trimIndent())
    }

    // ── V29: a firing without an act that creates a record the constraint reads ─

    /**
     * A balance that is a sum, a constraint that it never goes below zero, and a nightly rule that returns an
     * uncollected fill to stock, cut down from pharmacy's return to stock (OQ53, P4).
     */
    private val returnToStock = """
        shape StockLot as act {
            received: integer
            onHand: integer = received - sum(fills, quantity) + sum(returns, quantity)
        }

        shape Fill as act {
            lot: one StockLot
            quantity: integer
            collected: boolean initially false
        }

        shape Return as act {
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
    fun `the return to stock as written is refused, since a fill of a negative quantity lowers the balance`() {
        val source = returnToStock
        val refused = refusals("V29", source)
        assertEquals(1, refused.size, diagnostics(source).toString())
        assertTrue(refused.single().startsWith("[V29] rule 'ReturnUncollected' creates a 'Return' on the schedule Nightly, which no act sets off, and the 'never' (StockLot where onHand < 0) forbids that for a record the rule applies to, and these steps from an empty system lead to such a firing: (1) a StockLot act with received 1; (2) a Fill act with quantity -1"), refused.single())
    }

    @Test
    fun `the return to stock with every quantity zero or more is proven`() {
        val source = returnToStock + "\n\nnever (Fill where quantity < 0)\n"
        assertEquals(emptyList(), refusals("V29", source), diagnostics(source).toString())
    }

    @Test
    fun `a scheduled cancellation is refused for the order that has a shipment, which its condition does not rule out`() {
        val refused = refusals("V29", """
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
        """.trimIndent())
        assertEquals(1, refused.size, refused.toString())
        assertTrue("forbids that for a record the rule applies to, and these steps from an empty system lead to such a firing: (1) an Order act" in refused.single(), refused.single())
        assertTrue("(2) a Shipment act with shippedOn 2024-10-04 and order the Order from step 1; (3) the schedule Nightly ticks" in refused.single(), refused.single())
    }

    @Test
    fun `the same cancellation compiles once its condition leaves a shipped order alone, or once no unpaid order can ship`() {
        val cancellations = """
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
        assertValidates(cancellations.replace("and not exists (cancellations))", "and not exists (cancellations) and not exists (shipments))"))
        assertValidates(cancellations + "\n\nnever (Shipment where order is UnpaidOrder)")
    }

    @Test
    fun `a nightly rule creating a record the constraint forbids only of another kind keeps it`() = assertValidates("""
        shape Order as act {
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

    // ── V26: a delete of a record of another shape the constraint reads ─────

    @Test
    fun `releasing a hold can only take a hold away, so it keeps a shipped order free of holds`() = assertValidates("""
        shape Order as act {
            shipped: boolean
        }

        shape Hold {
            order: one Order
            reason: text
        }

        never (Order where shipped and exists Hold for this)

        act PlaceHold {
            order: one Order
            reason: text
        }

        rule RecordHold when PlaceHold {
            Hold from { order: order, reason: reason }
        }

        act Release {
            hold: one Hold
        }

        rule ApplyRelease when Release {
            delete hold
        }
    """.trimIndent())

    @Test
    fun `a delete a request sets off that could empty an order a constraint requires to hold items compiles`() = assertValidates("""
        shape Order as act { code: text }
        shape LineItem { order: one Order? initially required, sku: text }
        never (Order where count(lineItems) == 0)
        act Remove { item: one LineItem }
        rule ApplyRemove when Remove { delete item }
    """.trimIndent())

    @Test
    fun `a delete a request sets off that could leave an order with the one line item a constraint forbids compiles`() = assertValidates("""
        shape Order as act { code: text }
        shape LineItem { order: one Order? initially required, sku: text }
        never (Order where count(lineItems) == 1)
        act Remove { item: one LineItem }
        rule ApplyRemove when Remove { delete item }
    """.trimIndent())

    @Test
    fun `a delete that can only lower a count the constraint caps is proven`() {
        assertEquals(emptyList(), refusals("V26", """
            shape Order as act { code: text }
            shape LineItem { order: one Order? initially required, sku: text }
            never (Order where count(lineItems where sku == "bolt") > 3)
            act Remove { item: one LineItem }
            rule ApplyRemove when Remove { delete item }
        """.trimIndent()))
    }

    @Test
    fun `a rename a request sets off to a name another record may have compiles`() = assertValidates("""
        shape Field as act { kindName: text, name: text }
        shape RenameField as act { field: one Field, newName: text }
        never (Field where count(Field where kindName == this.kindName and name == this.name) > 1)
        rule ApplyRename when RenameField { field.name = newName }
    """.trimIndent())

    /**
     * The lookup pattern of patterns.md, "An act that names a record by its values", inline in three constraints over
     * standing readings, beside a rule that assigns the name the lookups read.
     */
    private val fieldsLookedUpInline = """
            shape Field as act {
                kindName: text
                name: text
                options: many text
            }

            shape Submission as act {
                kindName: text
            }

            shape Reading as act {
                submission: one Submission
                fieldName: text
                value: text?
            }

            shape RenameField as act {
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
    fun `a rename that a request sets off and that could break a lookup compiles, since the request is turned away where the transaction closes`() =
        assertValidates(fieldsLookedUpInline)

    @Test
    fun `a delete a request sets off beside a count the compiler does not work out compiles`() = assertValidates("""
        shape Warehouse as act { name: text }
        shape Zone as act { active: boolean }
        shape Shelf as act { zone: one Zone?, label: text }
        never (Warehouse where count(Shelf where zone?.active) > 5)
        act CloseZone { zone: one Zone }
        rule ApplyClose when CloseZone { delete zone }
    """.trimIndent())

    @Test
    fun `a reference to a deleted record reads as absent afterwards`() {
        // the body deletes the shelf the note points at, so the note has no shelf afterwards and leaves the condition
        val model = Model(Parser.parse("""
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
        """.trimIndent()))
        val answer = velle.proof.ProverAnswers(model).leavesItsCondition(model.rules.getValue("DropShelf"))
        assertEquals(velle.proof.ConditionAnswer.Proven, answer)
    }

    // ── what the never proofs answer of the exhibits other open questions hold ─

    /** The shape of pharmacy's balance: a return to stock makes its fill leave `ConsumingFill`, the filter of the sum. [fillBound] says what holds of a fill's quantity. */
    private fun returnThatTakesAFillOutOfTheSum(fillBound: String) = """
        shape StockLot as act {
            received: integer
            onHand: integer = received - sum(fills where ConsumingFill, quantity)
        }

        shape Fill as act {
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
    fun `the same return with nothing said of a fill's quantity is refused, and the message names the fills and the lot with no values`() {
        val refused = refusals("V29", returnThatTakesAFillOutOfTheSum(""))
        assertEquals(1, refused.size, refused.toString())
        assertTrue("forbids that for a record the rule applies to, and these steps from an empty system lead to such a firing: (1) a StockLot act with received 1; (2) a Fill act with quantity -1" in refused.single(), refused.single())
    }

    @Test
    fun `a return of a fill that waited at the counter is refused, and the steps name the fill, the lot, and the verification`() {
        // the rule's condition reads a captured value and an `exists` over a filtered collection, as `rule ReturnUncollected` of examples/pharmacy/pharmacy.velle does
        val refused = refusals("V29", """
            shape StockLot as act {
                received: integer
                onHand: integer = received - sum(fills where ConsumingFill, quantity)
            }

            shape Fill as act {
                lot: one StockLot
                quantity: integer
            }

            shape Verification as act {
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
        // the prover cannot follow the sum over the fills that no return names, so the search finds the steps: a fill of negative quantity, its
        // approved verification, a second fill, and the nightly tick that returns the first fill and takes the lot below 0
        assertTrue("these steps from an empty system lead to such a firing" in refused.single(), refused.single())
        assertTrue("a Fill act with quantity -1" in refused.single(), refused.single())
        assertTrue("a Verification act with approved true and fill the Fill from step" in refused.single(), refused.single())
        assertTrue("the schedule Nightly ticks" in refused.single(), refused.single())
    }

    @Test
    fun `the pharmacy without its bound on a fill compiles, since the request a fill is made from is bounded`() {
        // RecordFill makes each Fill from a FillPrescription, whose quantity the act's own constraint keeps above 0,
        // so the prover finds no fill of a quantity that the nightly return could take the lot below 0 with
        val pharmacy = java.io.File("../examples/pharmacy/pharmacy.velle").readText()
        assertTrue(boundOnAFill in pharmacy, "examples/pharmacy/pharmacy.velle no longer holds `$boundOnAFill`")
        assertEquals(emptyList(), refusals("V29", pharmacy.replace(boundOnAFill, "")))
    }

    @Test
    fun `the pharmacy with nothing said of a fill's quantity compiles with a notice, since the prover cannot tell and finds no sequence of requests`() {
        // the prover cannot follow the sum over the fills that no return names, and the search for a sequence of acts, which runs every rule of the
        // pharmacy, finds none within its limits: a failing return needs a lot, a prescription, two fills, a verification, and ten days, which is longer than
        // the search tries, so the compiler says in a notice that it could not tell (checks.md, "An error shows how; what the compiler cannot settle is a notice")
        val pharmacy = java.io.File("../examples/pharmacy/pharmacy.velle").readText()
        assertTrue(boundOnARequest in pharmacy, "examples/pharmacy/pharmacy.velle no longer holds `$boundOnARequest`")
        val unbounded = pharmacy.replace(boundOnAFill, "").replace(boundOnARequest, "never (FillPrescription where quantity > prescription.quantity)")
        assertEquals(emptyList(), refusals("V29", unbounded))
        val notices = Validator.notices(unbounded).map { notice -> notice.toString() }.filter { notice -> "rule 'ReturnUncollected'" in notice }
        assertEquals(1, notices.size, notices.toString())
        assertTrue(notices.single().startsWith("[N1]") && "the 'never' (StockLot where onHand < 0)" in notices.single(), notices.single())
    }

    private val boundOnAFill = "never (Fill where quantity <= 0)"

    private val boundOnARequest = "never (FillPrescription where quantity <= 0 or quantity > prescription.quantity)"

    @Test
    fun `a constraint over a walk beside a rule a request sets off that assigns the relationship compiles`() = assertValidates("""
        shape Kind as act {
            name: text
            parent: one Kind?
            ancestors: many Kind = walk parent
        }

        act Reparent {
            kind: one Kind
            newParent: one Kind
        }

        rule ApplyReparent when Reparent {
            this.kind.parent = this.newParent
        }

        never (Kind where this in ancestors)
    """.trimIndent())

    /** Preview environments torn down after seven days, with [policy] the constraint that reads across them. */
    private fun teardown(policy: String) = """
        shape Environment as act {
            name: text unique
            holdsCustomerData: boolean initially false
            createdOn: timestamp on create
        }

        shape Server as act {
            environment: one Environment
            isPublic: boolean initially false
        }

        shape Database as act {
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
    fun `an environment removed whether or not a server holds it is not proven to keep the servers' constraint`() {
        val removedWhileHeld = teardown("never (Server where isPublic and environment.holdsCustomerData)").replace("(Expired where this is not held)", "Expired")
        assertTrue(diagnostics(removedWhileHeld).isNotEmpty(), "the delete is accepted with nothing said of the servers that point at the environment")
    }

    // ── a collection that holds a record, and a limit of one record ──────────

    /** Orders shipped nightly once they have a line, with [saidOfEveryLine] a constraint over the lines. */
    private fun shippedOnceItHasALine(saidOfEveryLine: String) = """
        shape Order as act {
            onHold: boolean initially false
            shipped: boolean initially false
        }

        shape Line as act {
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
    fun `an order that has a line is an order a constraint over every line speaks of`() =
        // the order has a line, no line is on an order on hold, so the order shipped is not on hold
        assertValidates(shippedOnceItHasALine("never (Line where order.onHold)"))

    @Test
    fun `a constraint over the lines that says nothing of their order leaves the shipment not proven`() {
        val refused = refusals("V10", shippedOnceItHasALine("never (Line where quantity < 0)"))
        assertEquals(1, refused.size, refused.toString())
        assertTrue("rule 'ShipOrder'" in refused.single(), refused.single())
    }

    /** Pairs of flags marked nightly as flags of one account, with [limit] what is said of how many flags an account has. */
    private fun pairsOfFlagsOnOneAccount(limit: String) = """
        shape Account as act {
            name: text
        }

        shape Flag as act {
            account: one Account
        }

        shape Pair as act {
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
    fun `without the limit a nightly rule is refused for the pair of two flags on one account`() {
        val refused = refusals("V10", pairsOfFlagsOnOneAccount(""))
        assertEquals(1, refused.size, refused.toString())
        assertTrue(refused.single().startsWith("[V10] rule 'MarkPair' assigns 'Pair.onOneAccount' on the schedule Nightly, which no act sets off"), refused.single())
        assertTrue("forbids that for a Pair where (not onOneAccount) and (first.account == second.account), where first != second, and these steps" in refused.single(), refused.single())
        assertTrue("(5) a Pair act with onOneAccount false, first the Flag from step 2, and second the Flag from step 4; (6) the schedule Nightly ticks." in refused.single(), refused.single())
    }
}
