package velle.conditionsolver.tableau

import velle.conditionsolver.conditions.Conditions
import velle.conditionsolver.loadModel
import java.io.File
import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Concrete runs over the mutants. Each test starts the same transaction on the books of an original Velle example
 * and on the books of a mutant under `src/test/resources/conditionsolver/mutants`, and checks the end state that the ground truth in the header of the mutant predicts. The runs use the
 * `TransactionRun` evaluator and never the tableau, so a run is evidence that is independent of the checker's answer.
 */
class MutantRunsTest {
    private fun decimalNumber(value: Int) = ExNumber(BigDecimal(value), false)
    private fun whole(value: Int) = ExNumber(BigDecimal(value), true)
    private fun dateTimeAt(days: Int) = ExDateTime(BigDecimal(days))
    /** The moment at which every run of this file happens. */
    private data class ExampleClock(val now: ExDateTime, val today: ExDate)

    private val clock = ExampleClock(now = ExDateTime(BigDecimal("100.5")), today = ExDate(BigDecimal(100)))

    private fun books(vararg records: ExampleRecord) = Example(records.toList(), now = clock.now, today = clock.today)

    private fun original(example: String) = Conditions(loadModel(File("../examples/$example/$example.velle")), readHeld = true)
    private fun mutant(example: String, name: String) = Conditions(loadModel(File("src/test/resources/conditionsolver/mutants/$example/$name.velle")), readHeld = true)

    private fun arrive(vararg records: ExampleRecord) = TransactionStart.Arrival(records.toList())

    private fun settled(result: TransactionResult) = assertIs<TransactionResult.Settled>(result, result.report())

    private fun clean(result: TransactionResult) {
        settled(result)
        assertTrue((result as TransactionResult.Settled).broken.isEmpty(), result.report())
    }

    private fun brokenBy(result: TransactionResult, constraint: String) {
        val settledResult = settled(result)
        assertTrue(settledResult.broken.any { constraint in it.label }, "expected a broken constraint containing '$constraint':\n${result.report()}")
    }

    // ── bookings ──────────────────────────────────────────────────────────

    private fun booking(id: Int, slot: Int) = ExampleRecord(id, "Booking", "a booking", mapOf("slot" to dateTimeAt(slot), "bookedFor" to ExText("Ann"), "bookedOn" to dateTimeAt(1)))
    private fun bookNow(id: Int, slot: Int) = ExampleRecord(id, "BookNow", "the request", mapOf("slot" to dateTimeAt(slot), "bookedFor" to ExText("Bob")))

    @Test
    fun `bk-dropped-other-not-self - every booking is now forbidden, on empty books`() {
        clean(TransactionRun(original("bookings")).run(books(), arrive(bookNow(1, 20))))
        brokenBy(TransactionRun(mutant("bookings", "bk-dropped-other-not-self")).run(books(), arrive(bookNow(1, 20))), "1: never (StandingBooking")
    }

    @Test
    fun `bk-slot-compare-flipped - a second booking at another slot is now forbidden, a booking on empty books is not`() {
        val withOld = books(booking(0, 10))
        clean(TransactionRun(original("bookings")).run(withOld, arrive(bookNow(1, 20))))
        brokenBy(TransactionRun(mutant("bookings", "bk-slot-compare-flipped")).run(withOld, arrive(bookNow(1, 20))), "1: never (StandingBooking")
        clean(TransactionRun(mutant("bookings", "bk-slot-compare-flipped")).run(books(), arrive(bookNow(1, 20))))
    }

    @Test
    fun `bk-equality-swapped - the same transactions end the same way as in the original`() {
        for (spec in listOf(original("bookings"), mutant("bookings", "bk-equality-swapped"))) {
            clean(TransactionRun(spec).run(books(booking(0, 10)), arrive(bookNow(1, 20))))
            brokenBy(TransactionRun(spec).run(books(booking(0, 10)), arrive(bookNow(1, 10))), "1: never (StandingBooking")
        }
    }

    /**
     * Whether a refusal of the door turns the arriving act away: some prohibition over requests only, whose base is the shape of the act, holds for the act.
     * The door is not part of `TransactionRun`, so a test that wants the original to refuse an input asks this first.
     */
    private fun doorRefuses(spec: Conditions, state: Example, actId: Int): Boolean {
        val evaluator = Evaluator(spec)
        val shape = state.record(actId)!!.shape
        var refused = false
        for (prohibition in spec.prohibitions) {
            if (!spec.model.isOverRequestsOnly(prohibition.decl)) continue
            if (prohibition.bases.singleOrNull() != shape) continue
            val answer = evaluator.holds(state, actId, spec.expanded(prohibition.condition))
            assertTrue(answer != null, "the evaluator could not read ${prohibition.written}: ${evaluator.why}")
            if (answer) refused = true
        }
        return refused
    }

    private fun withArrival(books: Example, vararg arriving: ExampleRecord) = Example(books.records + arriving, now = books.now, today = books.today)

    // ── moderation ────────────────────────────────────────────────────────

    private val seller0 = ExampleRecord(0, "Seller", "a seller", mapOf("name" to ExText("Sam")))
    private fun payoutOf(id: Int, seller: Int) = ExampleRecord(id, "Payout", "a payout", mapOf("amount" to whole(5)), mapOf("seller" to seller))

    @Test
    fun `mod-close-refusal-dropped - closing a held seller is turned away at the door in the original and rolls back in the mutant`() {
        val books = books(seller0, payoutOf(1, 0))
        val close = ExampleRecord(2, "CloseAccount", "the request", emptyMap(), mapOf("seller" to 0))
        assertTrue(doorRefuses(original("moderation"), withArrival(books, close), 2))
        assertTrue(!doorRefuses(mutant("moderation", "mod-close-refusal-dropped"), withArrival(books, close), 2))
        val fromMutant = settled(TransactionRun(mutant("moderation", "mod-close-refusal-dropped")).run(books, arrive(close)))
        assertEquals(listOf(0), fromMutant.deleted)
        assertTrue(fromMutant.broken.any { "Payout.seller" in it.label }, fromMutant.report())
        // A seller that no payout holds closes cleanly in the mutant.
        clean(TransactionRun(mutant("moderation", "mod-close-refusal-dropped")).run(books(seller0), arrive(close)))
    }

    @Test
    fun `mod-handover-write-dropped - the payout of the departing seller is left pointing at the deleted seller`() {
        val departing = seller0
        val successor = ExampleRecord(1, "Seller", "a seller", mapOf("name" to ExText("Sue")))
        val books = books(departing, successor, payoutOf(2, 0))
        val handOver = ExampleRecord(3, "HandOverAndClose", "the request", emptyMap(), mapOf("payout" to 2, "departing" to 0, "successor" to 1))
        clean(TransactionRun(original("moderation")).run(books, arrive(handOver)))
        val fromMutant = settled(TransactionRun(mutant("moderation", "mod-handover-write-dropped")).run(books, arrive(handOver)))
        assertTrue(fromMutant.broken.any { "Payout.seller" in it.label }, fromMutant.report())
        assertEquals(listOf(2), fromMutant.broken.single { "Payout.seller" in it.label }.records)
    }

    @Test
    fun `mod-sweep-all-listings - the sweep fires for a published orphan in the mutant only, and the run does not read undeletable`() {
        val published = ExampleRecord(0, "Listing", "a listing", mapOf("title" to ExText("Lamp"), "isDraft" to ExBool(false)), mapOf("seller" to null))
        val books = books(published)
        val fired = settled(TransactionRun(mutant("moderation", "mod-sweep-all-listings")).run(books, TransactionStart.Direct("SweepOrphanedDrafts", 0)))
        assertEquals(listOf(0), fired.deleted)
        // The original does not fire the rule for a published listing, because the trigger needs isDraft.
        assertIs<TransactionResult.CannotRun>(TransactionRun(original("moderation")).run(books, TransactionStart.Direct("SweepOrphanedDrafts", 0)))
        // The run does not check `undeletable`, so the mutant's run ends with no broken constraint; the forbidden end rests on Reference section 8 (Deletion permission).
        assertTrue(fired.broken.isEmpty(), fired.report())
    }

    // ── vendors ───────────────────────────────────────────────────────────

    private val vendor0 = ExampleRecord(0, "Vendor", "a vendor", mapOf("name" to ExText("Acme")))
    private val admin1 = ExampleRecord(1, "Staff", "a staff member", mapOf("name" to ExText("Ada"), "email" to ExText("a@x"), "identityId" to ExText("i1"), "role" to ExText("admin")))
    private val staff2 = ExampleRecord(2, "Staff", "a staff member", mapOf("name" to ExText("Stu"), "email" to ExText("s@x"), "identityId" to ExText("i2"), "role" to ExText("staff")))
    private val assignment3 = ExampleRecord(3, "VendorAssignment", "an assignment", emptyMap(), mapOf("staff" to 2, "vendor" to 0))
    private val product4 = ExampleRecord(4, "Product", "a product", mapOf("name" to ExText("Lamp"), "price" to decimalNumber(20), "cost" to decimalNumber(10)), mapOf("vendor" to 0))

    @Test
    fun `ven-refusal-moved-to-constraint - a price below cost is turned away at the door in the original and rolls back in the mutant`() {
        val books = books(vendor0, admin1, staff2, assignment3, product4)
        val change = ExampleRecord(5, "ChangePrice", "the request", mapOf("price" to decimalNumber(5)), mapOf("actor" to 2, "product" to 4))
        assertTrue(doorRefuses(original("vendors"), withArrival(books, change), 5))
        assertTrue(!doorRefuses(mutant("vendors", "ven-refusal-moved-to-constraint"), withArrival(books, change), 5))
        val fromMutant = TransactionRun(mutant("vendors", "ven-refusal-moved-to-constraint")).run(books, arrive(change))
        brokenBy(fromMutant, "never (Product where price < cost)")
        // A price at or above cost ends allowed.
        val fine = ExampleRecord(5, "ChangePrice", "the request", mapOf("price" to decimalNumber(10)), mapOf("actor" to 2, "product" to 4))
        clean(TransactionRun(mutant("vendors", "ven-refusal-moved-to-constraint")).run(books, arrive(fine)))
    }

    @Test
    fun `ven-refusal-moved-to-constraint - a listing below cost is allowed by the original and rolls back in the mutant`() {
        val books = books(vendor0, admin1)
        val list = ExampleRecord(2, "ListProduct", "the request", mapOf("name" to ExText("Lamp"), "price" to decimalNumber(5), "cost" to decimalNumber(10)), mapOf("actor" to 1, "vendor" to 0))
        clean(TransactionRun(original("vendors")).run(books, arrive(list)))
        brokenBy(TransactionRun(mutant("vendors", "ven-refusal-moved-to-constraint")).run(books, arrive(list)), "never (Product where price < cost)")
    }

    // ── pharmacy: the reorder point ───────────────────────────────────────

    private val drug1 = ExampleRecord(
        1, "Drug", "a drug",
        mapOf("name" to ExText("D"), "strength" to ExText("5mg"), "form" to ExText("tab"), "schedule" to whole(0), "requiresCounselling" to ExBool(false), "reorderPoint" to whole(0)),
    )
    private val admin0 = ExampleRecord(0, "Staff", "a staff member", mapOf("name" to ExText("Ada"), "email" to ExText("a@x"), "identityId" to ExText("i1"), "role" to ExText("admin")))
    private fun setReorder(value: Int) = ExampleRecord(2, "SetReorderPoint", "the request", mapOf("reorderPoint" to whole(value)), mapOf("actor" to 0, "drug" to 1))

    @Test
    fun `ph-reorder-refusal-offbyone - a reorder point of -1 is turned away by the original and ends forbidden in the mutant`() {
        val books = books(admin0, drug1)
        assertTrue(doorRefuses(original("pharmacy"), withArrival(books, setReorder(-1)), 2))
        val mutantSpec = mutant("pharmacy", "ph-reorder-refusal-offbyone")
        assertTrue(!doorRefuses(mutantSpec, withArrival(books, setReorder(-1)), 2))
        brokenBy(TransactionRun(mutantSpec).run(books, arrive(setReorder(-1))), "never (Drug where reorderPoint < 0)")
        clean(TransactionRun(mutantSpec).run(books, arrive(setReorder(3))))
    }

    @Test
    fun `ph-reorder-write-minus-one - a reorder point of 0 passes the door and ends forbidden in the mutant only`() {
        val books = books(admin0, drug1)
        val original = original("pharmacy")
        assertTrue(!doorRefuses(original, withArrival(books, setReorder(0)), 2))
        clean(TransactionRun(original).run(books, arrive(setReorder(0))))
        val mutantSpec = mutant("pharmacy", "ph-reorder-write-minus-one")
        assertTrue(!doorRefuses(mutantSpec, withArrival(books, setReorder(0)), 2))
        brokenBy(TransactionRun(mutantSpec).run(books, arrive(setReorder(0))), "never (Drug where reorderPoint < 0)")
        clean(TransactionRun(mutantSpec).run(books, arrive(setReorder(3))))
    }

    // ── membership ────────────────────────────────────────────────────────

    private val plan0 = ExampleRecord(0, "Plan", "a plan", mapOf("name" to ExText("Basic"), "price" to decimalNumber(10)))
    private fun member(id: Int, balance: Int, referredBy: Int? = null) = ExampleRecord(
        id, "Member", "a member",
        mapOf(
            "name" to ExText("Mia"), "signupEmail" to ExText("m@x"), "joinedOn" to dateTimeAt(1), "lastChangedOn" to dateTimeAt(1), "balance" to decimalNumber(balance),
            "lowestBalance" to decimalNumber(minOf(balance, 0)), "visitCount" to whole(0), "suspended" to ExBool(false), "engagementScore" to decimalNumber(0),
        ),
        mapOf("plan" to 0, "referredBy" to referredBy),
    )
    private fun charge(id: Int, member: Int, amount: Int) =
        ExampleRecord(id, "Charge", "a charge", mapOf("amount" to decimalNumber(amount), "reference" to ExText("r$id"), "requestedOn" to ExDate(BigDecimal(90))), mapOf("member" to member))
    private fun deposit(id: Int, member: Int, amount: Int) =
        ExampleRecord(id, "Deposit", "a deposit", mapOf("amount" to decimalNumber(amount), "applied" to ExBool(false)), mapOf("member" to member))
    private fun flag(id: Int, member: Int) = ExampleRecord(id, "DelinquencyFlag", "a flag", mapOf("flaggedOn" to ExDate(BigDecimal(90))), mapOf("member" to member))

    @Test
    fun `mem-flag-offbyone - a renewal charge that takes a member below zero opens a flag, which the mutant forbids`() {
        val books = books(plan0, member(1, 0), charge(2, 1, 1))
        val fromOriginal = settled(TransactionRun(original("membership")).run(books, TransactionStart.Scheduled("ApplyCharge", 2)))
        assertTrue(fromOriginal.firings.any { it.rule == "OpenDelinquencyEpisode" }, fromOriginal.report())
        assertTrue(fromOriginal.broken.isEmpty(), fromOriginal.report())
        val fromMutant = TransactionRun(mutant("membership", "mem-flag-offbyone")).run(books, TransactionStart.Scheduled("ApplyCharge", 2))
        assertTrue(settled(fromMutant).firings.any { it.rule == "OpenDelinquencyEpisode" }, fromMutant.report())
        brokenBy(fromMutant, "4: never (Member where count(OpenDelinquencyFlag where member == this) > 0)")
    }

    @Test
    fun `mem-open-flag-created-twice - a renewal charge that takes a member below zero opens two flags through the mid-chain rule, which constraint 4 forbids`() {
        val books = books(plan0, member(1, 0), charge(2, 1, 1))
        val fromOriginal = settled(TransactionRun(original("membership")).run(books, TransactionStart.Scheduled("ApplyCharge", 2)))
        assertEquals(1, fromOriginal.state.records.count { it.shape == "DelinquencyFlag" }, fromOriginal.report())
        assertTrue(fromOriginal.broken.isEmpty(), fromOriginal.report())
        val fromMutant = settled(TransactionRun(mutant("membership", "mem-open-flag-created-twice")).run(books, TransactionStart.Scheduled("ApplyCharge", 2)))
        // OpenDelinquencyEpisode fires at depth 2, in the transaction that the scheduled firing of ApplyCharge started (TrackLowestBalance fires there too).
        assertTrue(fromMutant.firings.any { it.rule == "OpenDelinquencyEpisode" && it.depth == 2 }, fromMutant.report())
        assertEquals(2, fromMutant.state.records.count { it.shape == "DelinquencyFlag" }, fromMutant.report())
        brokenBy(fromMutant, "4: never (Member where count(OpenDelinquencyFlag where member == this) > 1)")
    }

    @Test
    fun `mem-flag-offbyone - the rule itself ends forbidden for a member who is already delinquent without a flag`() {
        val books = books(plan0, member(1, -5))
        brokenBy(TransactionRun(mutant("membership", "mem-flag-offbyone")).run(books, TransactionStart.Direct("OpenDelinquencyEpisode", 1)), "> 0")
        clean(TransactionRun(original("membership")).run(books, TransactionStart.Direct("OpenDelinquencyEpisode", 1)))
    }

    @Test
    fun `mem-open-guard-dropped - the states that the rules produce stay clean, and the checker's example state is not one of them`() {
        val mutant = mutant("membership", "mem-open-guard-dropped")
        // A reachable settled state: the member is delinquent and holds the one open flag. A deposit lifts the balance above zero, so the member leaves
        // Delinquent, and CloseDelinquencyEpisode resolves the flag inside the same transaction.
        val books = books(plan0, member(1, -1), flag(2, 1), deposit(3, 1, 5))
        val recovered = settled(TransactionRun(mutant).run(books, TransactionStart.Scheduled("ApplyDeposit", 3)))
        assertTrue(recovered.firings.any { it.rule == "CloseDelinquencyEpisode" }, recovered.report())
        assertTrue(recovered.broken.isEmpty(), recovered.report())
        // The next charge takes the member below zero again. The flag from the first episode is resolved, so the new flag is the only open one.
        val next = Example(recovered.state.records + charge(10, 1, 20), now = clock.now, today = clock.today)
        val again = settled(TransactionRun(mutant).run(next, TransactionStart.Scheduled("ApplyCharge", 10)))
        assertTrue(again.firings.any { it.rule == "OpenDelinquencyEpisode" }, again.report())
        assertTrue(again.broken.isEmpty(), again.report())
        // The state that the checker's example uses: a member with a balance of 0 who still holds an open flag. The run ends forbidden in the mutant,
        // and also in none of the transactions above, because no rule leaves a non-delinquent member with an open flag.
        val unreachable = books(plan0, member(1, 0), flag(2, 1), charge(3, 1, 1))
        brokenBy(TransactionRun(mutant).run(unreachable, TransactionStart.Scheduled("ApplyCharge", 3)), "4: never")
        clean(TransactionRun(original("membership")).run(unreachable, TransactionStart.Scheduled("ApplyCharge", 3)))
    }

    @Test
    fun `mem-selfreferral-widened - the member that AdmitMember would create is forbidden when the sign-up names a referrer`() {
        // The run of a whole sign-up cannot go on, because SendWelcome uses the compact `for` form. The test therefore builds the state that AdmitMember writes
        // and asks the evaluator whether constraint 1 holds for the new member.
        val referred = Example(listOf(plan0, member(1, 0), member(2, 0, referredBy = 1)), now = clock.now, today = clock.today)
        val unreferred = Example(listOf(plan0, member(1, 0), member(2, 0, referredBy = null)), now = clock.now, today = clock.today)
        fun forbidden(spec: Conditions, example: Example): Boolean {
            val prohibition = spec.prohibitions.single { "SelfReferral" in it.written }
            return Evaluator(spec).holds(example, 2, spec.expanded(prohibition.condition))!!
        }
        val mutantSpec = mutant("membership", "mem-selfreferral-widened")
        assertTrue(forbidden(mutantSpec, referred))
        assertTrue(!forbidden(mutantSpec, unreferred))
        assertTrue(!forbidden(original("membership"), referred))
        val signUp = ExampleRecord(5, "SignUp", "the request", mapOf("name" to ExText("Mia"), "signupEmail" to ExText("m@x")), mapOf("plan" to 0, "referredBy" to 1))
        val cannot = assertIs<TransactionResult.CannotRun>(TransactionRun(mutantSpec).run(books(plan0, member(1, 0)), arrive(signUp)))
        assertTrue("compact form `for`" in cannot.why, cannot.why)
    }

    @Test
    fun `mem-open-trigger-narrowed - a member between -100 and 0 gets no flag, and the member's recovery then resolves a flag that does not exist`() {
        val inMutant = settled(
            TransactionRun(mutant("membership", "mem-open-trigger-narrowed")).run(books(plan0, member(1, -50), deposit(2, 1, 60)), TransactionStart.Scheduled("ApplyDeposit", 2)),
        )
        assertEquals(listOf("ApplyDeposit#2@1", "CloseDelinquencyEpisode#1@2"), inMutant.firings.map { "${it.rule}#${it.record}@${it.depth}" })
        // The resolution that the rule creates points at no flag, although the field `flag: one DelinquencyFlag` is required.
        val resolution = inMutant.state.records.single { it.shape == "DelinquencyResolution" }
        assertEquals(null, resolution.links["flag"])
        // The run now reports a firing that gives a required field an absent value (Reference section 14, "A required field given an absent value"): the firing of
        // CloseDelinquencyEpisode fails, so the transaction cannot be kept. The record that the run built still shows flag=none, because the run goes on to the end of the cascade.
        assertEquals(listOf(FailedFiring("CloseDelinquencyEpisode", 1, "DelinquencyResolution", "flag")), inMutant.failed, inMutant.report())
        assertTrue(inMutant.broken.single().label.contains("the firing of CloseDelinquencyEpisode fails"), inMutant.report())
        // The original, from its own reachable state (the member holds the flag that its rule opened), resolves that flag.
        val inOriginal = settled(
            TransactionRun(original("membership")).run(books(plan0, member(1, -50), flag(3, 1), deposit(2, 1, 60)), TransactionStart.Scheduled("ApplyDeposit", 2)),
        )
        assertEquals(3, inOriginal.state.records.single { it.shape == "DelinquencyResolution" }.links["flag"])
        // The original's end is clean, and no firing fails. The mutant also leaves the flag count at zero for a delinquent member, which the original never does.
        assertTrue(inOriginal.broken.isEmpty() && inOriginal.failed.isEmpty(), inOriginal.report())
    }

    // ── pharmacy: the fill ────────────────────────────────────────────────

    private fun fillBooks(): List<ExampleRecord> {
        val staff = ExampleRecord(0, "Staff", "a technician", mapOf("name" to ExText("Tom"), "email" to ExText("t@x"), "identityId" to ExText("i1"), "role" to ExText("technician")))
        val drug = ExampleRecord(
            1, "Drug", "a drug",
            mapOf("name" to ExText("D"), "strength" to ExText("5mg"), "form" to ExText("tab"), "schedule" to whole(0), "requiresCounselling" to ExBool(false), "reorderPoint" to whole(0)),
            emptyMap(), mapOf("ingredients" to emptyList()),
        )
        val patient = ExampleRecord(
            2, "Patient", "a patient", mapOf("name" to ExText("Pat"), "birthDate" to ExDate(BigDecimal(-9000)), "phone" to ExText("1")),
            mapOf("plan" to null), mapOf("allergies" to emptyList()),
        )
        val prescriber = ExampleRecord(3, "Prescriber", "a prescriber", mapOf("name" to ExText("Dr"), "deaNumber" to ExText("d"), "fax" to ExText("f")))
        val order = ExampleRecord(4, "PrescriberOrder", "an order", mapOf("writtenOn" to ExDate(BigDecimal(90))), mapOf("prescriber" to 3, "patient" to 2, "enteredBy" to 0))
        val prescription = ExampleRecord(
            5, "Prescription", "a prescription",
            mapOf("quantity" to whole(10), "daysSupply" to whole(10), "refillsAuthorized" to whole(3), "directions" to ExText("daily")),
            mapOf("order" to 4, "drug" to 1),
        )
        val lot = ExampleRecord(
            6, "StockLot", "a lot", mapOf("lotNumber" to ExText("L1"), "expiresOn" to ExDate(BigDecimal(500)), "received" to whole(10)),
            mapOf("drug" to 1, "purchaseOrder" to null),
        )
        // An earlier fill took 8 of the 10 units, so the lot holds 2.
        val earlier = ExampleRecord(
            7, "Fill", "an earlier fill",
            mapOf("quantity" to whole(8), "fillNumber" to whole(1), "unitPrice" to decimalNumber(0), "filledOn" to ExDate(BigDecimal(95)), "filledAt" to dateTimeAt(95)),
            mapOf("prescription" to 5, "lot" to 6, "filledBy" to 0),
        )
        return listOf(staff, drug, patient, prescriber, order, prescription, lot, earlier)
    }

    private fun fillRequest(quantity: Int) = ExampleRecord(
        10, "FillPrescription", "the request",
        mapOf("requestKey" to ExText("k"), "quantity" to whole(quantity), "fillNumber" to whole(2)),
        mapOf("filledBy" to 0, "prescription" to 5, "lot" to 6),
    )

    @Test
    fun `ph-fill-dispensable-received - a fill of 5 from a lot that holds 2 is recorded by the mutant and routed to the refusal by the original`() {
        val books = Example(fillBooks(), now = clock.now, today = clock.today)
        val fromMutant = settled(TransactionRun(mutant("pharmacy", "ph-fill-dispensable-received")).run(books, arrive(fillRequest(5))))
        assertEquals(listOf("RecordFill"), fromMutant.firings.map { it.rule })
        assertTrue(fromMutant.broken.any { "9: never (StockLot where onHand < 0)" in it.label }, fromMutant.report())
        assertEquals(listOf(6), fromMutant.broken.single { "9: never" in it.label }.records)
        // The original routes the same request to RefuseFill, so no Fill is recorded. The run stops there only because RefuseFill builds its reason from a text form that the run does not read.
        val fromOriginal = assertIs<TransactionResult.CannotRun>(TransactionRun(original("pharmacy")).run(books, arrive(fillRequest(5))))
        assertEquals(listOf("RefuseFill"), fromOriginal.firings.map { it.rule })
        // A fill of 2 is allowed by both.
        clean(TransactionRun(mutant("pharmacy", "ph-fill-dispensable-received")).run(books, arrive(fillRequest(2))))
    }

    @Test
    fun `mem-flag-offbyone - the scheduled error for ApplyDeposit rests on a deposit that no rule can create`() {
        val mutantSpec = mutant("membership", "mem-flag-offbyone")
        // The checker's example for ApplyDeposit has a Deposit of -1. RecordDeposit copies the amount from MakeDeposit, and the door refuses amount <= 0.
        val negative = ExampleRecord(9, "MakeDeposit", "the request", mapOf("amount" to decimalNumber(-1)), mapOf("member" to 1))
        assertTrue(doorRefuses(mutantSpec, Example(listOf(plan0, member(1, 0), negative), now = clock.now, today = clock.today), 9))
        // A deposit that RecordDeposit can create (a positive amount) never takes a member below zero, so the run ends clean in the mutant too.
        val books = books(plan0, member(1, 0), deposit(2, 1, 3))
        clean(TransactionRun(mutantSpec).run(books, TransactionStart.Scheduled("ApplyDeposit", 2)))
    }
}
