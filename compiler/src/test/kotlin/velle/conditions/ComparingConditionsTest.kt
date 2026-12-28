package velle.conditions

import velle.*
import velle.solver.Platform
import velle.solver.Solver
import velle.translation.ConditionAnswer
import velle.translation.ConditionProver
import velle.translation.NotProvenReason
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Every check that compares two conditions asks the solver whether they can hold for one record, so the answer does
 * not depend on how the conditions are spelled. For each check: one spec the comparison by spelling refused and the
 * solver proves, and one it must still refuse.
 */
class ComparingConditionsTest {

    private fun diagnostics(source: String): List<String> = Validator.validate(source).map { diagnostic -> diagnostic.toString() }

    private fun advisories(source: String): List<String> = Validator.advisories(source).map { diagnostic -> diagnostic.toString() }

    private fun assertValidates(source: String) = assertEquals(emptyList(), diagnostics(source), source)

    private fun assertRefusedBy(code: String, source: String): List<String> {
        val refusals = diagnostics(source).filter { diagnostic -> diagnostic.startsWith("[$code]") }
        assertTrue(refusals.isNotEmpty(), "expected a $code for:\n$source\ngot: ${diagnostics(source)}")
        return refusals
    }

    // ── V1: two rules over `amount > 100` and `amount <= 100`, and the other spellings of the second ──

    /** Two rules that assign `Order.tier`, the second one's condition written [smallCondition]. */
    private fun orders(smallCondition: String) = """
        act Order {
            amount: integer
            tier: text?
        }

        shape LargeOrder = Order where amount > 100

        shape SmallOrder = Order where $smallCondition

        rule MarkLarge when LargeOrder {
            this.tier = "large"
        }

        rule MarkSmall when SmallOrder {
            this.tier = "small"
        }
    """.trimIndent()

    @Test
    fun `V1 - two rules over amount above 100 and amount at most 100 validate`() = assertValidates(orders("amount <= 100"))

    @Test
    fun `V1 - the same two rules with the second condition written as the first negated validate`() = assertValidates(orders("not (amount > 100)"))

    @Test
    fun `V1 - the same two rules with the second condition written amount below 101 validate`() = assertValidates(orders("amount < 101"))

    @Test
    fun `V1 - two rules over amount above 100 and amount above 50 are refused with an order that fires both`() {
        assertEquals(
            listOf("[V1] rules 'MarkLarge' and 'MarkSmall' both assign Order.tier, and both can fire for one record, for example " +
                "an Order with amount 101. Give the two rules conditions that exclude each other, such as 'P' for one and 'not P' " +
                "for the other, or assign Order.tier in one rule (Reference §12)"),
            diagnostics(orders("amount > 50")),
        )
    }

    // ── V1 over an extension type that declares an order ─────────────────────

    /** `velle.test.Price` is a test extension type that declares itself `Ordered`, as `Money` in `extensions/finance` does. */
    private fun pricedOrders(smallCondition: String) = """
        uses velle.test.Price

        act Order {
            amount: Price
            tier: text?
        }

        shape LargeOrder = Order where amount > 100

        shape SmallOrder = Order where $smallCondition

        rule MarkLarge when LargeOrder {
            this.tier = "large"
        }

        rule MarkSmall when SmallOrder {
            this.tier = "small"
        }
    """.trimIndent()

    @Test
    fun `V1 - two rules over a Price above 100 and at most 100 validate, since the type declares an order`() =
        assertValidates(pricedOrders("amount <= 100"))

    @Test
    fun `V1 - two rules over a Price above 100 and at most 99_99 validate, since the type orders its constants`() =
        assertValidates(pricedOrders("amount <= 99.99"))

    @Test
    fun `V1 - two rules over a Price above 100 and above 50 are still refused`() {
        assertRefusedBy("V1", pricedOrders("amount > 50"))
    }

    // ── V15: the co-firing gate ──────────────────────────────────────────────

    private fun siblings(readerCondition: String) = """
        act Order { amount: integer, flag: integer?, copy: integer? }
        rule SetFlag when (Order where amount > 100) { this.flag = 1 }
        rule CopyFlag when (Order where $readerCondition) { this.copy = flag }
    """.trimIndent()

    @Test
    fun `V15 - a sibling that reads what another writes, over a condition the solver proves apart, validates`() =
        assertValidates(siblings("amount <= 100"))

    @Test
    fun `V15 - a sibling that reads what another writes, over a condition that can hold with it, is refused`() {
        assertRefusedBy("V15", siblings("amount > 50"))
    }

    // ── V23: two deleters, and a writer beside a deleter ─────────────────────

    private fun deleters(secondCondition: String) = """
        act Task { name: text }
        transient act Drop { task: one Task, amount: integer }
        rule DropLarge when (Drop where amount > 100) { delete task }
        rule DropSmall when (Drop where $secondCondition) { delete task }
    """.trimIndent()

    @Test
    fun `V23 - two deleters over conditions the solver proves apart validate`() = assertValidates(deleters("amount <= 100"))

    @Test
    fun `V23 - two deleters over conditions that can both hold are refused with a record that fires both`() {
        assertEquals(
            listOf("[V23] rules 'DropLarge' and 'DropSmall' can both fire from one commit and each deletes a 'Task', and both can " +
                "fire for one record, for example a Drop with amount 101, so the two could delete one record; condition one so the " +
                "two cannot fire together (Reference §12)"),
            assertRefusedBy("V23", deleters("amount > 50")),
        )
    }

    // ── V25, V27, V28, and A6: what a delete can reach ───────────────────────

    private fun purge(purgeCondition: String) = """
        act Account { name: text }
        act Deposit { account: one Account, amount: integer }
        shape LargeDeposit = Deposit where amount > 100
        act Credit { account: one Account }
        rule ApplyLarge when (Account where not exists (LargeDeposit where account == this)) { Credit from { account: this } }
        transient act Purge { deposit: one Deposit }
        rule ApplyPurge when (Purge where $purgeCondition) { delete deposit }
    """.trimIndent()

    @Test
    fun `V25 - a delete the solver proves never reaches a guard's evidence is accepted`() {
        assertTrue(diagnostics(purge("deposit.amount <= 100")).none { diagnostic -> diagnostic.startsWith("[V25]") }, "${diagnostics(purge("deposit.amount <= 100"))}")
    }

    @Test
    fun `V25 - a delete that can reach a guard's evidence is refused`() {
        assertRefusedBy("V25", purge("deposit.amount > 50"))
    }

    private fun gate(discardCondition: String) = """
        act Listing { price: integer }
        shape PricedListing = Listing where price > 100 {
            undeletable
        }
        transient act Discard { listing: one Listing }
        rule ApplyDiscard when (Discard where $discardCondition) { delete listing }
        never (Discard where not ($discardCondition))
    """.trimIndent()

    @Test
    fun `V27 - a delete the solver proves never reaches an undeletable state validates`() = assertValidates(gate("listing.price <= 100"))

    @Test
    fun `V27 - a delete that can reach an undeletable state is refused with the record`() {
        assertEquals(
            listOf("[V27] rule 'ApplyDiscard' deletes a 'Listing' ('delete listing'), but a member of 'PricedListing' is undeletable, " +
                "and these steps from an empty system lead to a firing that deletes a member: (1) a Listing request with price 101; " +
                "(2) a Discard request with listing the Listing from step 1. Condition the rule so it deletes only records outside 'PricedListing', such as " +
                "'not (listing is PricedListing)', so a refused delete is kept as data (Reference §8, \"Frozen fields\")"),
            assertRefusedBy("V27", gate("listing.price > 50")),
        )
    }

    private fun stranding(dropCondition: String) = """
        act Task { done: boolean, name: text }
        shape OpenTask = Task where not done
        shape Closing { name: text }
        rule NoteClosed when leaving OpenTask after commit { Closing from { name: name } }
        transient act Drop { task: one Task }
        rule ApplyDrop when (Drop where $dropCondition) { delete task }
    """.trimIndent()

    @Test
    fun `V28 - a delete the solver proves never reaches a later leaving rule's state is accepted`() {
        assertTrue(diagnostics(stranding("task.done")).none { diagnostic -> diagnostic.startsWith("[V28]") }, "${diagnostics(stranding("task.done"))}")
    }

    @Test
    fun `V28 - a delete that can reach a later leaving rule's state is refused`() {
        assertRefusedBy("V28", stranding("task.name == \"old\""))
    }

    private fun bareLeaving(dropCondition: String) = """
        act Task { done: boolean, name: text }
        shape OpenTask = Task where not done
        shape Closing { name: text }
        rule NoteClosed when leaving OpenTask { Closing from { name: name } }
        transient act Drop { task: one Task }
        rule ApplyDrop when (Drop where $dropCondition) { delete task }
    """.trimIndent()

    @Test
    fun `A6 - a delete the solver proves never reaches a bare leaving rule's state draws no advice`() {
        assertTrue(advisories(bareLeaving("task.done")).none { advisory -> advisory.startsWith("[A6]") }, "${advisories(bareLeaving("task.done"))}")
    }

    @Test
    fun `A6 - a delete that can reach a bare leaving rule's state draws the advice`() {
        assertTrue(advisories(bareLeaving("task.name == \"old\"")).any { advisory -> advisory.startsWith("[A6]") })
    }

    // ── V5: a frozen field ───────────────────────────────────────────────────

    private fun frozen(changeCondition: String) = """
        act Invoice { amount: integer, due: Date }
        shape LargeInvoice = Invoice where amount > 100 {
            frozen due
        }
        transient act ChangeDue { invoice: one Invoice, newDue: Date }
        rule ApplyDue when (ChangeDue where $changeCondition) { invoice.due = newDue }
        never (ChangeDue where not ($changeCondition))
    """.trimIndent()

    @Test
    fun `V5 - a write the solver proves never reaches a frozen state validates`() = assertValidates(frozen("invoice.amount <= 100"))

    @Test
    fun `V5 - a write that can reach a frozen state is refused`() {
        assertRefusedBy("V5", frozen("invoice.amount > 50"))
    }

    // ── V18: every transient act is answered ─────────────────────────────────

    private fun requests(refusedCondition: String) = """
        act Account { name: text }
        transient act Withdraw { account: one Account, amount: integer }
        shape Withdrawal { account: one Account, amount: integer }
        rule Pay when (Withdraw where amount > 100) { Withdrawal from { account: account, amount: amount } }
        never (Withdraw where $refusedCondition)
    """.trimIndent()

    @Test
    fun `V18 - answers the solver proves cover every request validate`() = assertValidates(requests("amount <= 100"))

    /** Two rules answer a request to ship, one when the order has items and one when it has none, each with its own spelling of that. */
    private fun shipping(withItems: String, withNone: String) = """
        act Order { code: text }
        act Item { order: one Order, sku: text }
        transient act Ship { order: one Order }
        shape Shipment { order: one Order }
        shape ShipRefusal { order: one Order, reason: text }
        rule ApplyShip when (Ship where $withItems) { Shipment from { order: order } }
        rule RefuseShip when (Ship where $withNone) { ShipRefusal from { order: order, reason: "the order has no items" } }
    """.trimIndent()

    @Test
    fun `V18 - a count above zero and an emptiness test over one collection cover every request`() =
        assertValidates(shipping("count(order.items) > 0", "order.items is empty"))

    @Test
    fun `V18 - an exists and a count of zero over one collection cover every request`() =
        assertValidates(shipping("exists Item for order", "count(order.items) == 0"))

    @Test
    fun `V18 - a count above one and an emptiness test leave the order with one item unanswered`() {
        assertRefusedBy("V18", shipping("count(order.items) > 1", "order.items is empty"))
    }

    @Test
    fun `V18 - an is held on a text answers nothing, so the request is refused with an example`() {
        // the runtime reads 'is held' on a text as false, so neither the never nor the rule answers a CloseAccount
        val source = """
            act Seller { name: text }
            act Listing { title: text, seller: one Seller }
            transient act CloseAccount { seller: one Seller }
            never (CloseAccount where seller.name is held)
            rule ApplyClose when (CloseAccount where seller is not held) { delete seller }
        """.trimIndent()
        val v18 = assertRefusedBy("V18", source)
        assertTrue(v18.single().startsWith("[V18] a CloseAccount with seller the Seller below"), v18.single())
        // the Listing holds the Seller, so 'seller is not held' is false and ApplyClose does not answer: the example needs the Listing
        assertTrue("a Listing with seller the Seller above" in v18.single(), v18.single())
    }

    @Test
    fun `V18 - answers that leave a request unanswered are refused with the request`() {
        assertEquals(
            listOf("[V18] a Withdraw with amount 50 can arrive that no rule or 'never' answers, and it is transient, so an unanswered " +
                "one would be ignored with no record that it arrived. Add a rule over 'Withdraw' with no condition, refuse the rest " +
                "with 'never (Withdraw where not P)' beside a rule on 'P', or write one rule whose reason is a conditional value " +
                "(Reference §4)"),
            assertRefusedBy("V18", requests("amount < 50")),
        )
    }

    /** A gateway that answers each request by the first case that holds, each case defined as not the ones before it (OQ54 §1). */
    private val answerChain = """
        Method is one of "GET", "POST", "DELETE"
        act Route { path: text, method: Method }
        act Caller { token: text unique, perMinute: integer }
        transient act Request { method: Method, path: text, token: text }
        shape Answer { path: text, token: text, status: integer, answeredAt: timestamp on create }
        shape Unauthorized = Request where not exists (Caller where token == this.token)
        shape Known        = Request where exists (Caller where token == this.token)
        shape Throttled    = Known where count(Answer where token == this.token and answeredAt > now - 1 minutes) >= first(Caller where token == this.token by token).perMinute
        shape Admitted     = Known where not (this is Throttled)
        shape NotFound     = Admitted where not exists (Route where path == this.path)
        shape WrongMethod  = Admitted where exists (Route where path == this.path) and not exists (Route where path == this.path and method == this.method)
        shape Served       = Admitted where exists (Route where path == this.path and method == this.method)
        rule Refuse401 when Unauthorized { Answer from { path: path, token: token, status: 401 } }
        rule Refuse429 when Throttled    { Answer from { path: path, token: token, status: 429 } }
        rule Refuse404 when NotFound     { Answer from { path: path, token: token, status: 404 } }
        rule Refuse405 when WrongMethod  { Answer from { path: path, token: token, status: 405 } }
        rule Serve     when Served       { Answer from { path: path, token: token, status: 200 } }
    """.trimIndent()

    @Test
    fun `V18 - five answers that each take the requests the ones before them leave cover every request`() = assertValidates(answerChain)

    // ── the diagrams ask the same question ───────────────────────────────────

    private fun partitioned(secondCondition: String) = """
        act Account { name: text }
        transient act Withdraw { account: one Account, amount: integer }
        shape LargeWithdraw = Withdraw where amount > 100
        shape SmallWithdraw = Withdraw where $secondCondition
        shape Withdrawal { account: one Account, amount: integer }
        shape Refusal { account: one Account }
        rule Pay when LargeWithdraw { Withdrawal from { account: account, amount: amount } }
        rule Refuse when SmallWithdraw { Refusal from { account: account } }
    """.trimIndent()

    @Test
    fun `the diagrams draw exactly one branch for partitions the solver proves exclusive and covering`() {
        val doc = DiagramGen.generate(partitioned("amount < 101"), "Withdrawals")
        assertTrue("so every Withdraw takes exactly one branch" in doc, doc)
        assertTrue("yes — exactly one branch, the guards exclude each other and cover every Withdraw" in doc, doc)
    }

    @Test
    fun `the diagrams draw no total choice for partitions that can both hold`() {
        val doc = DiagramGen.generate(partitioned("amount > 50"), "Withdrawals")
        assertFalse("exactly one branch" in doc, doc)
    }

    // ── a fault in Velle ─────────────────────────────────────────────────────

    /**
     * When the solver's example runs through no unknown and the evaluator disagrees with it, the spec does not compile,
     * and the only diagnostic is the fault, never one that blames the spec. A prover that answers every question with a
     * fault stands in for a translation that is wrong.
     */
    @Test
    fun `a fault in Velle is a diagnostic of its own, and the check that asked adds nothing`() {
        val faultMessage = "Velle could not check this spec, because of a fault in Velle itself, not in the spec. " +
            "Velle's prover found an Order with amount 101, and reported that it meets `LargeOrder`; " +
            "Velle's own runtime says it does not. Until the fault is fixed Velle cannot trust its own answer, so the spec does not compile. " +
            "Please report this to the people who maintain Velle, with the spec."
        val model = Model(Parser.parse(orders("amount <= 100")))
        val faultyProver = ConditionProver(model) { ConditionAnswer.NotProven(NotProvenReason.FaultInVelle(faultMessage)) }
        Validator(model, faultyProver).run()
        assertEquals(listOf("[V9] $faultMessage"), model.diagnostics.distinct().map { diagnostic -> diagnostic.toString() })
    }

    // ── a solver that cannot start ───────────────────────────────────────────

    @Test
    fun `a solver that cannot start stops the command with exit code 3 and says nothing of the spec`() {
        // the records of a V10 error are confirmed through Z3 when the rule's body does more than assign fields of its own record,
        // so the spec needs the solver whichever engine answers the rest
        val nightlyCloseThatAlsoNotes = """
            act Account {
                owner: text
                balance: integer
                dormant: boolean initially false
                closed: boolean initially false
            }
            shape ClosingNote {
                account: one Account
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
                ClosingNote from { account: this }
            }
        """.trimIndent()
        val spec = Files.createTempFile("nightly", ".velle").also { file -> Files.writeString(file, nightlyCloseThatAlsoNotes) }
        val outcome = Solver.askingAsOn(Platform("SunOS", "sparcv9")) { Cli.run(listOf("validate", spec.toString())) }
        assertEquals(3, outcome.exitCode)
        assertEquals(
            "The Velle compiler cannot run on this machine, SunOS on sparcv9. " +
                "It proves a spec with the Z3 solver, which it carries for other machines only. " +
                "It runs on macOS 15 or later on Apple and Intel processors, on Linux on x64 and arm64, and on Windows on x64.\n",
            outcome.text,
        )
        Files.delete(spec)
    }

    // ── the same answer whatever was asked before ────────────────────────────

    /**
     * Every spec under `examples/` and `working-docs/examples/survey/` is validated twice. The second time, every
     * question the first run asked is asked first, in the opposite order, and the checks then read those answers. The
     * diagnostics, text included, are the same both times.
     */
    @Test
    fun `every spec gets the same diagnostics when its questions are asked in another order`() {
        val differing = corpus().filter { (name, source) -> !sameDiagnosticsInEitherOrder(source) }.map { (name, _) -> name }
        assertEquals(emptyList(), differing)
    }

    private fun sameDiagnosticsInEitherOrder(source: String): Boolean {
        val declarations = runCatching { Parser.parse(source) }.getOrNull() ?: return true
        val firstModel = Model(declarations)
        val firstValidator = Validator(firstModel).also { validator -> validator.run() }
        val secondModel = Model(declarations)
        val secondProver = ConditionProver(secondModel)
        firstValidator.conditions.asked.reversed().forEach { question -> secondProver.answer(question) }
        Validator(secondModel, secondProver).run()
        fun printed(model: Model) = model.diagnostics.distinct().map { diagnostic -> diagnostic.toString() }
        return printed(firstModel) == printed(secondModel)
    }

    private fun corpus(): List<Pair<String, String>> {
        val root = repositoryRoot()
        val examples = Files.list(root.resolve("examples")).use { folders -> folders.toList() }.sorted()
            .filter { folder -> Files.isDirectory(folder) }
            .flatMap { folder -> Files.list(folder).use { files -> files.toList() }.sorted() }
        val survey = Files.list(root.resolve("working-docs/examples/survey")).use { files -> files.toList() }.sorted()
        return (examples + survey).filter { file -> file.fileName.toString().endsWith(".velle") }
            .map { file -> root.relativize(file).toString() to Files.readString(file) }
    }

    private fun repositoryRoot(): Path {
        var directory: Path? = Path.of("").toAbsolutePath()
        while (directory != null && !Files.isDirectory(directory.resolve("examples"))) directory = directory.parent
        return directory ?: error("examples/ not found above the working directory")
    }
}
