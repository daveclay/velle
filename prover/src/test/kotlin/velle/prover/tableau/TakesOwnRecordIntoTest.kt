package velle.prover.tableau

import velle.prover.conditions.Conditions
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import velle.Model
import velle.Parser

/**
 * The question of Velle's check V38, `BodyQuestions.takesOwnRecordInto`, on the specs of Velle's RulesKeepOneRecordLimitTest. Velle's tests 17, 18, and 19 ask the question
 * directly and are ported as they are. The tests 2, 5, 9, 10, 11, and 12 of that class run the check, which asks the question for each rule that runs before a creating rule
 * and for each creating rule; the tests here ask the same questions of the function and name the test that depends on each answer. Velle's own answers were taken from a run
 * of `ProverAnswers.canTakeItsOwnRecordInto` on every question below (PROVEN_IT_CANNOT, or NOT_PROVEN for a record that can be taken in).
 */
class TakesOwnRecordIntoTest {
    // These tests port the tableau's own questions from Velle, so the helper runs without the witness search (`witness = null`). The tests of the search are in BodyQuestionsWitnessTest.
    private fun take(spec: String, rule: String, entered: String, chosenWith: String? = null, assumed: AssumedConstraints = AssumedConstraints.AtTheRulesMoment): TakingInAnswer {
        val model = Model(Parser.parse(spec.trimIndent()))
        val rules = model.rules
        return BodyQuestions(Conditions(model, readHeld = true), witness = null)
            .takesOwnRecordInto(rule, rules.getValue(entered).condition, chosenWith?.let { rules.getValue(it).condition }, assumed)
    }

    private fun assertCannot(spec: String, rule: String, entered: String, chosenWith: String? = null) {
        val answer = take(spec, rule, entered, chosenWith)
        assertEquals(TakingInAnswer.ProvenCannot, answer, "$rule into $entered, chosen with $chosenWith")
    }

    private fun canTake(spec: String, rule: String, entered: String, chosenWith: String? = null): TakingInAnswer.CanTakeIn {
        val answer = take(spec, rule, entered, chosenWith)
        assertIs<TakingInAnswer.CanTakeIn>(answer, "$rule into $entered, chosen with $chosenWith: $answer")
        return answer
    }

    private fun couldNotTell(spec: String, rule: String, entered: String, chosenWith: String?, mentions: String) {
        val answer = take(spec, rule, entered, chosenWith)
        assertIs<TakingInAnswer.CouldNotTell>(answer, answer.toString())
        assertTrue(mentions in answer.reason, answer.reason)
    }

    private val plainAccount = "shape Account as act { balance: decimal }"

    private val flags = """
        shape DelinquencyFlag { account: one Account, note: text }
        shape DelinquencyResolution { flag: one DelinquencyFlag?, resolvedOn: Date initially today }
        shape Delinquent = Account where balance < 0
        shape OpenDelinquencyFlag = DelinquencyFlag where not exists DelinquencyResolution for this
        rule OpenDelinquencyEpisode when (Delinquent where not exists OpenDelinquencyFlag for this) {
            DelinquencyFlag from { account: this, note: "opened" }
        }
    """

    // ── Tests 2 and 5: two creating rules chosen at one commit, and a rule that writes an account from a report ──

    private val pairSpec = """
        $plainAccount
        shape BalanceReport as act { account: one Account, reported: decimal }
        shape Owing = Account where balance > -5
        rule RecordBalance when BalanceReport { account.balance = reported }
        rule OpenOwingEpisode when (Owing where not exists OpenDelinquencyFlag for this) {
            DelinquencyFlag from { account: this, note: "owing" }
        }
        $flags
    """

    @Test
    fun `2 and 5 a rule over a report cannot take its own record into either creating rule's condition, since a report is not an account`() {
        for (entered in listOf("OpenOwingEpisode", "OpenDelinquencyEpisode")) for (chosen in listOf(null, "OpenOwingEpisode", "OpenDelinquencyEpisode")) {
            assertCannot(pairSpec, "RecordBalance", entered, chosen)
        }
    }

    @Test
    fun `2 and 5 a creating rule cannot take its own record into a condition that the creation leaves alone, since the flag it creates is the flag that the condition waits for`() {
        assertCannot(pairSpec, "OpenOwingEpisode", "OpenDelinquencyEpisode", "OpenDelinquencyEpisode")
        assertCannot(pairSpec, "OpenOwingEpisode", "OpenDelinquencyEpisode")
        assertCannot(pairSpec, "OpenDelinquencyEpisode", "OpenOwingEpisode")
    }

    // ── Tests 9, 10, 11, and 17: a rule that runs first and writes the balance of its own account ──

    private fun forgivenSpec(secondShape: String, secondCondition: String) = """
        $plainAccount
        shape $secondShape = Account where $secondCondition
        rule Forgive when Delinquent { balance = 0 }
        rule Open${secondShape}Episode when ($secondShape where not exists OpenDelinquencyFlag for this) {
            DelinquencyFlag from { account: this, note: "second" }
        }
        $flags
    """

    private val clearedSpec = forgivenSpec("Cleared", "balance >= 0")
    private val flushSpec = forgivenSpec("Flush", "balance >= 100")

    @Test
    fun `9 and 17 Forgive can take an account into the condition of OpenClearedEpisode, with an example that the run confirms`() {
        val answer = canTake(clearedSpec, "Forgive", "OpenClearedEpisode", chosenWith = "OpenDelinquencyEpisode")
        assertEquals("Account", answer.base)
        canTake(clearedSpec, "Forgive", "OpenClearedEpisode")
    }

    @Test
    fun `9 Forgive cannot take an account into the condition of OpenDelinquencyEpisode, which the account was in before`() {
        assertCannot(clearedSpec, "Forgive", "OpenDelinquencyEpisode", "OpenDelinquencyEpisode")
        assertCannot(clearedSpec, "Forgive", "OpenDelinquencyEpisode", "OpenClearedEpisode")
        assertCannot(clearedSpec, "Forgive", "OpenDelinquencyEpisode")
    }

    @Test
    fun `9 Forgive cannot take an account into OpenClearedEpisode when the account was chosen for that rule already`() {
        assertCannot(clearedSpec, "Forgive", "OpenClearedEpisode", "OpenClearedEpisode")
    }

    @Test
    fun `10 without the first episode the question about Forgive and OpenClearedEpisode has the same answer`() {
        val spec = clearedSpec.replace(
            "rule OpenDelinquencyEpisode when (Delinquent where not exists OpenDelinquencyFlag for this) {\n            DelinquencyFlag from { account: this, note: \"opened\" }\n        }",
            "",
        )
        assertTrue("OpenDelinquencyEpisode" !in spec)
        canTake(spec, "Forgive", "OpenClearedEpisode")
    }

    @Test
    fun `11 and 17 Forgive cannot take an account into the condition of OpenFlushEpisode, since a balance of zero is not at least 100`() {
        for (chosen in listOf(null, "OpenDelinquencyEpisode", "OpenFlushEpisode")) {
            assertCannot(flushSpec, "Forgive", "OpenFlushEpisode", chosen)
            assertCannot(flushSpec, "Forgive", "OpenDelinquencyEpisode", chosen)
        }
    }

    // ── Tests 12 and 18: a chain, where the commit of one rule sets off another ──

    private val rechargeSpec = """
        shape Account as act { balance: decimal, recharged: boolean initially false }
        shape Zeroed = Account where balance == 0
        rule Forgive when Delinquent { balance = 0 }
        rule Recharge when (Zeroed where not recharged) {
            balance = -1
            recharged = true
        }
        $flags
    """

    @Test
    fun `12 and 18 Forgive is proven not to bring its account back, and Recharge, which the commit of Forgive sets off, can`() {
        assertCannot(rechargeSpec, "Forgive", "OpenDelinquencyEpisode", chosenWith = "OpenDelinquencyEpisode")
        assertCannot(rechargeSpec, "Forgive", "OpenDelinquencyEpisode")
        val answer = canTake(rechargeSpec, "Recharge", "OpenDelinquencyEpisode")
        assertEquals("Account", answer.base)
        assertCannot(rechargeSpec, "Recharge", "OpenDelinquencyEpisode", chosenWith = "OpenDelinquencyEpisode")
    }

    // ── Test 19: a rule over another shape ──

    private val reportSpec = """
        $plainAccount
        shape BalanceReport as act { account: one Account, reported: decimal }
        rule RecordBalance when BalanceReport { account.balance = reported }
        $flags
    """

    @Test
    fun `19 a rule over another shape cannot take its own record into a condition over accounts`() {
        assertCannot(reportSpec, "RecordBalance", "OpenDelinquencyEpisode")
    }

    // ── Tests 13 and 14: a write to another record, and a for each ──

    private val partnerSpec = """
        shape Account as act { balance: decimal, partner: one Account? }
        rule DebitPartner when Delinquent { partner.balance = -1 }
        $flags
    """

    @Test
    fun `13 a rule that debits the partner is proven not to take its record into the condition of the episode it was chosen with`() {
        assertCannot(partnerSpec, "DebitPartner", "OpenDelinquencyEpisode", chosenWith = "OpenDelinquencyEpisode")
    }

    /** Velle answers "proven it cannot" without a chosen rule too. The partner may be the record itself, and the question reads both cases, so the answer is "proven cannot" as well. */
    @Test
    fun `13 without a chosen rule, a write through a link that may lead back to the record is read in two cases`() {
        assertCannot(partnerSpec, "DebitPartner", "OpenDelinquencyEpisode")
    }

    private val sweepSpec = """
        $plainAccount
        rule CreditEveryLargeDebtor when Delinquent {
            for each debtor in (Account where balance < -100) {
                debtor.balance = 5
            }
        }
        $flags
    """

    @Test
    fun `14 a for each that writes the balance is proven not to take its record into the condition of the episode it was chosen with`() {
        assertCannot(sweepSpec, "CreditEveryLargeDebtor", "OpenDelinquencyEpisode", chosenWith = "OpenDelinquencyEpisode")
    }

    /** Velle answers "proven it cannot" without a chosen rule too, because the block touches no flag. The checker does not follow what a block that runs writes, so the condition that reads the balance leaves the case open. */
    @Test
    fun `14 without a chosen rule, a block that may run and writes what the condition reads is not followed yet`() {
        couldNotTell(sweepSpec, "CreditEveryLargeDebtor", "OpenDelinquencyEpisode", null, "block writes balance")
    }

    // ── The forms that the question reads, as the guard question does ──

    @Test
    fun `a rule that deletes its own record cannot take the record into any condition`() {
        val spec = """
            $plainAccount
            shape Zeroed = Account where balance == 0
            rule Sweep when Delinquent {
                delete this
            }
            rule Open when (Zeroed where balance == 0) {
                balance = 0
            }
            $flags
        """
        assertCannot(spec, "Sweep", "Open")
    }

    @Test
    fun `a rule that fires when a record leaves its condition is not asked, with a reason`() {
        val spec = """
            $plainAccount
            shape Delinquent = Account where balance < 0
            shape Zeroed = Account where balance == 0
            rule Cleared when leaving Delinquent {
                balance = 0
            }
            rule Open when (Zeroed where balance == 0) {
                balance = 1
            }
        """
        couldNotTell(spec, "Cleared", "Open", null, "leaves its condition")
    }

    @Test
    fun `a condition that is the rule's own condition cannot be entered, and a chosen condition that is the entered condition cannot either`() {
        assertCannot(clearedSpec, "OpenClearedEpisode", "OpenClearedEpisode")
        assertCannot(clearedSpec, "Forgive", "OpenClearedEpisode", chosenWith = "OpenClearedEpisode")
    }

    @Test
    fun `a for each that runs no times leaves the rest of the body to decide, so the record can be taken in`() {
        val spec = """
            shape Account as act { balance: decimal }
            shape Note as act { account: one Account }
            shape Delinquent = Account where balance < 0
            shape Zeroed = Account where balance == 0
            rule Forgive when Delinquent {
                balance = 0
                for each n in notes {
                    n.account.balance = -1
                }
            }
            rule Open when Zeroed {
                balance = 0
            }
        """
        canTake(spec, "Forgive", "Open")
    }

    @Test
    fun `a for each that writes nothing the entered condition reads leaves the rest of the body to decide, even when the block runs`() {
        val spec = """
            shape Account as act { balance: decimal, tag: text }
            shape Note as act { account: one Account }
            shape Delinquent = Account where balance < 0
            shape Zeroed = Account where balance == 0
            rule Mark when Delinquent {
                this.tag = "marked"
                for each n in notes {
                    n.account.tag = "noted"
                }
            }
            rule Open when Zeroed {
                tag = "open"
            }
        """
        assertCannot(spec, "Mark", "Open")
    }

    // ── A transient act is sorted into rule conditions once, at the commit that creates the act ──

    private fun countSpec(countLot: String) = """
        shape Lot as act {
            received: integer
            onHand: integer = received + sum(stockAdjustments, delta)
        }
        $countLot {
            lot: one Lot
            counted: integer
        }
        shape StockAdjustment { lot: one Lot, delta: integer }
        shape CountConfirmation { lot: one Lot, counted: integer }
        shape MatchingCount = CountLot where counted == lot.onHand
        shape DiscrepantCount = CountLot where not counted == lot.onHand
        rule ConfirmCount when MatchingCount {
            CountConfirmation from { lot: lot, counted: counted }
        }
        rule AdjustCount when DiscrepantCount {
            StockAdjustment from { lot: lot, delta: counted - lot.onHand }
        }
    """

    @Test
    fun `a rule over an unstored act cannot take the act into another condition, since the runtime sorts the act only once`() {
        assertCannot(countSpec("act CountLot"), "AdjustCount", "ConfirmCount")
    }

    @Test
    fun `the same count as a stored act can be taken into the other condition, so the transient check changes the answer`() {
        canTake(countSpec("shape CountLot as act"), "AdjustCount", "ConfirmCount")
    }

    @Test
    fun `the adjustment of a count in the pharmacy example cannot take the count into the confirmation`() {
        val model = Model(Parser.parse(java.io.File("../examples/pharmacy/pharmacy.velle").readText()))
        val answer = BodyQuestions(Conditions(model, readHeld = true))
            .takesOwnRecordInto("AdjustCount", model.rules.getValue("ConfirmCount").condition)
        assertEquals(TakingInAnswer.ProvenCannot, answer)
    }
}
