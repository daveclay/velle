package velle.prover.tableau

import velle.prover.conditions.Conditions
import velle.prover.loadModel
import velle.prover.map.RefusalReport
import java.io.File
import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import velle.Model
import velle.Parser

/**
 * The tree of consequences: a rule becomes safe, or is refused, only when every firing that the concrete run would make is a decision of the tree, and a path that the tree
 * cannot finish is cut with a reason. Each rule that becomes safe is also run through the whole transaction on a hand-built state, and the run must end allowed.
 */
class TreeOfConsequencesTest {
    private val FIELDS = """                        f1: boolean
                        g1: boolean
                        h1: boolean
                        f2: boolean
                        g2: boolean
                        h2: boolean
                        f3: boolean
                        g3: boolean
                        h3: boolean
                        f4: boolean
                        g4: boolean
                        h4: boolean
                        f5: boolean
                        g5: boolean
                        h5: boolean
                        f6: boolean
                        g6: boolean
                        h6: boolean
                        f7: boolean
                        g7: boolean
                        h7: boolean"""
    private val CAPS = "(g1 and not h1) or (g2 and not h2) or (g3 and not h3) or (g4 and not h4) or (g5 and not h5) or (g6 and not h6) or (g7 and not h7)"
    private val SHAPES = """            shape T1 = Account where balance < 0 and f1
            rule R1 when T1 { g1 = true }
            shape T2 = Account where balance < 0 and f2
            rule R2 when T2 { g2 = true }
            shape T3 = Account where balance < 0 and f3
            rule R3 when T3 { g3 = true }
            shape T4 = Account where balance < 0 and f4
            rule R4 when T4 { g4 = true }
            shape T5 = Account where balance < 0 and f5
            rule R5 when T5 { g5 = true }
            shape T6 = Account where balance < 0 and f6
            rule R6 when T6 { g6 = true }
            shape T7 = Account where balance < 0 and f7
            rule R7 when T7 { g7 = true }"""

    private fun n(v: Int) = ExNumber(BigDecimal(v), false)

    private fun findings(spec: String): List<RefusalFinding> {
        val found = Refusals(Conditions(Model(Parser.parse(spec.trimIndent())), readHeld = true)).run("test").findings
        for (f in found) {
            for (check in listOfNotNull(f.witnessCheck, f.complementCheck, f.runCheck, f.complementRunCheck)) {
                assertTrue(check.disagreements.isEmpty(), "${f.rule} against ${f.constraint}: ${check.disagreements}")
            }
        }
        return found
    }

    private fun only(spec: String, rule: String, kind: RefusalKind): RefusalFinding {
        val all = findings(spec).filter { it.rule == rule }
        assertEquals(1, all.size, all.toString())
        assertEquals(kind, all.single().kind, all.single().toString())
        return all.single()
    }

    private fun run(spec: String, books: List<ExampleRecord>, arrival: List<ExampleRecord>): TransactionResult {
        val clock = ExDateTime(BigDecimal("100.5")) to ExDate(BigDecimal(100))
        val conditions = Conditions(Model(Parser.parse(spec.trimIndent())), readHeld = true)
        return TransactionRun(conditions).run(Example(books, now = clock.first, today = clock.second), TransactionStart.Arrival(arrival))
    }

    private fun allowed(r: TransactionResult) {
        assertIs<TransactionResult.Settled>(r, r.report())
        assertTrue(r.broken.isEmpty(), r.report())
    }

    // ── A two-level fix ──

    private val overdraft = """
        act Account { owner: text
                      balance: integer initially 0 }
        act Withdrawal { account: one Account
                         amount: integer }
        shape OverdraftLoan { account: one Account
                              principal: integer }
        shape Overdrawn = Account where balance < 0
        never (Account where balance < 0)
        rule ApplyWithdrawal when Withdrawal { account.balance = account.balance - amount }
        rule OpenOverdraft when Overdrawn { OverdraftLoan from { account: this, principal: 0 - balance } }
        rule CoverShortfall when OverdraftLoan { account.balance = 0 }
    """

    @Test
    fun `a withdrawal is safe when the loan that the overdraft opens is covered, two levels down`() {
        val f = only(overdraft, "ApplyWithdrawal", RefusalKind.SAFE)
        assertTrue("OpenOverdraft" in f.reason && "CoverShortfall" in f.reason, f.reason)
        // The hand-built run: a withdrawal of 20 from an account holding 5 ends allowed.
        val account = ExampleRecord(0, "Account", "the account", FieldValues(mapOf("owner" to ExText("x"), "balance" to n(5))))
        val withdrawal = ExampleRecord(1, "Withdrawal", "the withdrawal", FieldValues(mapOf("amount" to n(20))), FieldValues(mapOf("account" to 0)))
        val r = run(overdraft, listOf(account), listOf(withdrawal))
        allowed(r)
        assertEquals(listOf("ApplyWithdrawal", "OpenOverdraft", "CoverShortfall"), r.firings.map { it.rule })
    }

    // ── A created record that a consequence fires for ──

    private val hold = """
        transient act Reserve { slot: integer }
        shape Hold { slot: integer }
        never (Hold where slot < 0)
        shape Negative = Hold where slot < 0
        rule MakeHold when Reserve { Hold from { slot: slot } }
        rule Clamp when Negative { slot = 0 }
    """

    @Test
    fun `a consequence that fires for the record that the rule creates is followed`() {
        val f = only(hold, "MakeHold", RefusalKind.SAFE)
        assertTrue("Clamp" in f.reason, f.reason)
        val r = run(hold, emptyList(), listOf(ExampleRecord(1, "Reserve", "the reservation", FieldValues(mapOf("slot" to n(-3))))))
        allowed(r)
        assertEquals(listOf("MakeHold", "Clamp"), r.firings.map { it.rule })
    }

    // ── Siblings of one commit ──

    private val siblings = """
        transient act Charge { account: one Account }
        shape Account { balance: integer
                        flagged: boolean
                        noted: boolean }
        shape Negative = Account where balance < 0
        never (Account where flagged and not noted)
        rule Fee when Charge { account.balance = -1 }
    """

    @Test
    fun `two sibling consequences, one that breaks and one that repairs, end allowed in any order`() {
        val spec = siblings + "rule Flag when Negative { flagged = true }\nrule Note when Negative { noted = true }"
        only(spec, "Fee", RefusalKind.SAFE)
        val account = ExampleRecord(0, "Account", "the account", FieldValues(mapOf("balance" to n(3), "flagged" to ExBool(false), "noted" to ExBool(false))))
        allowed(run(spec, listOf(account), listOf(ExampleRecord(1, "Charge", "the charge", FieldValues(), FieldValues(mapOf("account" to 0))))))
    }

    @Test
    fun `a sibling that breaks leaves the rule refused for some inputs, whether or not a second sibling also breaks`() {
        // A record that is already negative does not enter the trigger of the siblings, so the siblings do not fire and the books decide.
        only(siblings + "rule Flag when Negative { flagged = true }", "Fee", RefusalKind.REFUSED_AT_END)
        only(siblings + "rule Flag when Negative { flagged = true }\nrule Unnote when Negative { noted = false }", "Fee", RefusalKind.REFUSED_AT_END)
    }

    // ── A second firing of the same rule ──

    private val bounce = """
        transient act Poke { target: one Target }
        shape Target { x: boolean
                       y: boolean
                       w: boolean
                       seen: boolean }
        shape Left = Target where x
        shape Right = Target where y
        never (Target where x or y)
        rule Set when Poke { target.x = true }
        rule Out when Left { x = false
                             y = if seen then false else true }
        rule Back when Right { y = false
                               x = w
                               seen = true }
    """

    @Test
    fun `a rule that fires a second time for the same record is followed within the depth bound`() {
        val f = only(bounce, "Set", RefusalKind.SAFE)
        assertTrue(f.reason.contains("Out") && f.reason.contains("Back"), f.reason)
        val books = ExampleRecord(0, "Target", "the target", FieldValues(mapOf("x" to ExBool(false), "y" to ExBool(false), "w" to ExBool(true), "seen" to ExBool(false))))
        val r = run(bounce, listOf(books), listOf(ExampleRecord(1, "Poke", "the poke", FieldValues(), FieldValues(mapOf("target" to 0)))))
        allowed(r)
        assertEquals(listOf("Set", "Out", "Back", "Out"), r.firings.map { it.rule })
    }

    // ── The depth bound and the path cap ──

    private val loop = """
        transient act Poke { target: one Target }
        shape Target { x: boolean
                       y: boolean
                       z: boolean }
        shape Left = Target where x
        shape Right = Target where y
        never (Target where x and y)
        rule Set when Poke { target.x = true }
        rule Out when Left { x = false
                             y = true }
        rule Back when Right { y = false
                               x = true }
    """

    @Test
    fun `a path that needs more commits than the depth bound is cut, and the reason says where`() {
        val f = only(loop, "Set", RefusalKind.COULD_NOT_TELL)
        assertTrue("commit 5" in f.reason && "at most 4 commits" in f.reason, f.reason)
    }

    private val chain = """
        transient act Poke { target: one Target }
        shape Target { a1: boolean
                       a2: boolean
                       a3: boolean
                       a4: boolean
                       a5: boolean
                       a6: boolean }
        shape S1 = Target where a1
        shape S2 = Target where a2
        shape S3 = Target where a3
        shape S4 = Target where a4
        shape S5 = Target where a5
        never (Target where a6)
        rule Set when Poke { target.a1 = true }
        rule R1 when S1 { a2 = true }
        rule R2 when S2 { a3 = true }
        rule R3 when S3 { a4 = true }
        rule R4 when S4 { a5 = true }
        rule R5 when S5 { a6 = true }
    """

    private fun chainFinding(depth: Int?): RefusalFinding {
        val conditions = Conditions(Model(Parser.parse(chain.trimIndent())), readHeld = true)
        val refusals = if (depth == null) Refusals(conditions, witness = null) else Refusals(conditions, witness = null, cascadeDepth = depth)
        return refusals.run("test").findings.single { it.rule == "Set" }
    }

    @Test
    fun `a chain of six commits is could not tell at the default depth and an answer with a deeper limit`() {
        val shallow = chainFinding(null)
        assertEquals(RefusalKind.COULD_NOT_TELL, shallow.kind, shallow.toString())
        assertTrue("at most 4 commits" in shallow.reason, shallow.reason)
        // The finding carries the cut as its cause, and the report reads the cause, never the words of the reason.
        assertEquals(CouldNotTellCause.CASCADE_LIMIT, shallow.couldNotTellCause)
        assertTrue(RefusalReport.cutByCascade(SpecRefusals("test", listOf(shallow), emptyList(), 0)))
        val deep = chainFinding(8)
        assertEquals(RefusalKind.REFUSED_AT_END, deep.kind, deep.toString())
        assertEquals(null, deep.couldNotTellCause)
        assertFalse(RefusalReport.cutByCascade(SpecRefusals("test", listOf(deep), emptyList(), 0)))
    }

    @Test
    fun `the witness bounds carry the cascade depth to the runner`() {
        val conditions = Conditions(Model(Parser.parse(chain.trimIndent())), readHeld = true)
        val target = WitnessTarget("the last rule of the chain fires") { _, _, result -> result.firings.any { it.rule == "R5" } }
        fun run(bounds: WitnessBounds) = WitnessSearch(conditions, bounds).search(target, null, false, null)
        assertIs<WitnessResult.NoWitness>(run(WitnessBounds(maxSteps = 4, millis = 5_000)))
        assertIs<WitnessResult.Found>(run(WitnessBounds(maxSteps = 4, millis = 5_000, cascadeDepth = 8)))
    }

    @Test
    fun `a search that the cascade depth stops on the way to the target says which bound stopped the search`() {
        val conditions = Conditions(Model(Parser.parse(chain.trimIndent())), readHeld = true)
        val target = WitnessTarget("the last rule of the chain fires") { _, _, result -> result.firings.any { firing -> firing.rule == "R5" } }
        // R2 fires as the third commit of the cascade, which a depth of 2 cuts, so the run that would reach the target rule never settles.
        val result = WitnessSearch(conditions, WitnessBounds(maxSteps = 4, millis = 5_000, cascadeDepth = 2)).search(target, null, false, "R2")
        val cannotSearch = assertIs<WitnessResult.CannotSearch>(result)
        assertEquals(RunBound.CASCADE_DEPTH, cannotSearch.bound)
    }

    @Test
    fun `more paths than the cap are cut`() {
        val spec = """
            transient act Hit { account: one Account }
            shape Account { balance: integer
%s }
            never (Account where %s)
            rule Fee when Hit { account.balance = -1 }
%s
        """.format(FIELDS, CAPS, SHAPES)
        val f = only(spec, "Fee", RefusalKind.COULD_NOT_TELL)
        assertTrue("64" in f.reason || "cap" in f.reason || "paths" in f.reason, f.reason)
    }

    // ── The example specs: each rule that became safe is run on a hand-built state ──

    private fun runFile(file: String, books: List<ExampleRecord>, arrival: List<ExampleRecord>): TransactionResult {
        val clock = ExDateTime(BigDecimal("100.5")) to ExDate(BigDecimal(100))
        return TransactionRun(Conditions(loadModel(File(file)), readHeld = true)).run(Example(books, now = clock.first, today = clock.second), TransactionStart.Arrival(arrival))
    }

    private fun permit(quota: Int, used: Int, suspended: Boolean) =
        ExampleRecord(0, "Permit", "the permit", FieldValues(mapOf("holder" to ExText("h"), "quota" to n(quota), "used" to n(used), "suspended" to ExBool(suspended))))

    @Test
    fun `the permit reset that reinstates a suspended permit ends allowed`() {
        val r = runFile("examples/permit-quota-boundary.velle", listOf(permit(3, 5, true)), listOf(ExampleRecord(1, "Reset", "the reset", FieldValues(), FieldValues(mapOf("permit" to 0)))))
        allowed(r)
        assertEquals(listOf("ApplyReset", "Reinstate"), r.firings.map { it.rule })
    }

    @Test
    fun `an entry that stays within the quota ends allowed, and an entry that reaches the quota is refused only by constraint 2`() {
        val entry = listOf(ExampleRecord(1, "Entry", "the entry", FieldValues(), FieldValues(mapOf("permit" to 0))))
        allowed(runFile("examples/permit-quota-boundary.velle", listOf(permit(3, 1, false)), entry))
        val r = runFile("examples/permit-quota-boundary.velle", listOf(permit(3, 2, false)), entry)
        val settled = assertIs<TransactionResult.Settled>(r, r.report())
        assertTrue(settled.broken.isNotEmpty() && settled.broken.all { it.label.startsWith("2:") }, r.report())
    }

    @Test
    fun `admitting a member ends allowed, with the welcome note created by the consequence`() {
        // The run does not read the compact `for` creation form, so the welcome note is written out in full for this hand-built run.
        val text = File("../examples/membership/membership.velle").readText().replace("WelcomeNote for this sentOn: now", "WelcomeNote from { member: this, sentOn: now }")
        val plan = ExampleRecord(0, "Plan", "the plan", FieldValues(mapOf("name" to ExText("basic"), "price" to n(10))))
        val signUp = ExampleRecord(1, "SignUp", "the sign-up", FieldValues(mapOf("name" to ExText("a"), "signupEmail" to ExText("a@b.c"))), FieldValues(mapOf("plan" to 0)))
        val clock = ExDateTime(BigDecimal("100.5")) to ExDate(BigDecimal(100))
        val r = TransactionRun(Conditions(Model(Parser.parse(text)), readHeld = true)).run(Example(listOf(plan), now = clock.first, today = clock.second), TransactionStart.Arrival(listOf(signUp)))
        allowed(r)
        assertTrue(r.firings.map { it.rule }.containsAll(listOf("AdmitMember", "SendWelcome")), r.report())
    }

    @Test
    fun `a visit is given a room and an intake form in the same transaction`() {
        val r = runFile("examples/visit-sibling-intake.velle", emptyList(), listOf(ExampleRecord(0, "Visit", "the visit", FieldValues(mapOf("patient" to ExText("p"), "reason" to ExText("r"))))))
        allowed(r)
        assertEquals(setOf("AssignRoom", "OpenIntake"), r.firings.map { it.rule }.toSet())
    }
}
