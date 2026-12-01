package velle

import velle.translation.ConditionProver
import velle.translation.TakingIn
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * V38 (checks.md): the compiler refuses a spec whose rules create two records where a prohibition limits a record to
 * one, when the runtime, given the record the solver found, finds the limit broken. The second half of the class is
 * what the solver answers when asked whether a rule's body can take a record into a creating rule's condition.
 */
class RulesKeepOneRecordLimitTest {

    private val limit = "never (Account where count(OpenDelinquencyFlag where account == this) > 1)"

    private val flags = """
        shape DelinquencyFlag { account: one Account, note: text }
        shape DelinquencyResolution { flag: one DelinquencyFlag?, resolvedOn: Date initially today }
        shape Delinquent = Account where balance < 0
        shape OpenDelinquencyFlag = DelinquencyFlag where not exists DelinquencyResolution for this
        rule OpenDelinquencyEpisode when (Delinquent where not exists OpenDelinquencyFlag for this) {
            DelinquencyFlag from { account: this, note: "opened" }
        }
    """.trimIndent()

    private val plainAccount = "act Account { balance: decimal }"

    private fun everyMessage(spec: String): List<String> = Validator.validate(spec).map { diagnostic -> diagnostic.toString() }

    private fun withTheLimit(spec: String) = spec + "\n" + limit

    /** The messages of this check alone, for a spec other checks refuse for reasons that do not bear on the limit. */
    private fun limitMessages(spec: String): List<String> = everyMessage(spec).filter { message -> message.startsWith("[V38]") }

    // ── two creating rules chosen at one commit ──

    private fun pairSpec(owing: String) = """
        $plainAccount
        act BalanceReport { account: one Account, reported: decimal }
        shape Owing = Account where $owing
        rule RecordBalance when BalanceReport { account.balance = reported }
        rule OpenOwingEpisode when (Owing where not exists OpenDelinquencyFlag for this) {
            DelinquencyFlag from { account: this, note: "owing" }
        }
        $flags
    """.trimIndent()

    @Test
    fun `two rules that each open a flag for an account at one commit are refused`() {
        val refused = "[V38] rules 'OpenOwingEpisode' and 'OpenDelinquencyEpisode' can each create a 'DelinquencyFlag' for one " +
            "Account at one commit, an Account with balance -1 for example, which leaves two and breaks " +
            "'never (Account where count(OpenDelinquencyFlag where account == this) > 1)'; every request that sets off both " +
            "is refused. Make the two conditions exclusive, or create the 'DelinquencyFlag' in one rule"
        assertEquals(listOf(refused), everyMessage(withTheLimit(pairSpec("balance < 10"))))
    }

    @Test
    fun `two rules whose conditions no account meets together are accepted`() {
        assertEquals(emptyList(), everyMessage(withTheLimit(pairSpec("balance >= 0 and balance < 10"))))
    }

    @Test
    fun `without the limit nothing is said of two rules that each open a flag`() {
        assertEquals(emptyList(), everyMessage(pairSpec("balance < 10")))
    }

    // ── a rule chosen with a creating rule that runs first ──

    private fun forgivenSpec(secondShape: String, secondCondition: String) = """
        $plainAccount
        shape $secondShape = Account where $secondCondition
        rule Forgive when Delinquent { balance = 0 }
        rule Open${secondShape}Episode when ($secondShape where not exists OpenDelinquencyFlag for this) {
            DelinquencyFlag from { account: this, note: "second" }
        }
        $flags
    """.trimIndent()

    private val clearedSpec = forgivenSpec("Cleared", "balance >= 0")
    private val flushSpec = forgivenSpec("Flush", "balance >= 100")

    private val refusedOrKept = "a request that sets off both is refused or kept by the order the two happen to run in"

    @Test
    fun `a rule that runs first and takes the account into a second creating rule's condition is refused`() {
        val refused = "[V38] rule 'Forgive' can fire at the same commit as rule 'OpenDelinquencyEpisode' and run before it, and it " +
            "takes the Account into the condition of rule 'OpenClearedEpisode', which creates a 'DelinquencyFlag' before " +
            "'OpenDelinquencyEpisode' creates its own, so two 'DelinquencyFlag' are created for one Account, an Account with " +
            "balance -1 for example, which breaks 'never (Account where count(OpenDelinquencyFlag where account == this) > 1)'; " +
            "$refusedOrKept. Move 'Forgive' behind the commit with 'after commit', so that 'OpenDelinquencyEpisode' runs before it"
        assertEquals(listOf(refused), everyMessage(withTheLimit(clearedSpec)))
    }

    @Test
    fun `a rule that runs first and cannot take the account into the second creating rule's condition is accepted`() {
        assertEquals(emptyList(), everyMessage(withTheLimit(flushSpec)))
    }

    @Test
    fun `the rule moved behind the commit, as the message says, is accepted`() {
        val forgiveBehindTheCommit = clearedSpec.replace("rule Forgive when Delinquent {", "rule Forgive when Delinquent after commit, Hourly {")
        assertEquals(emptyList(), everyMessage(withTheLimit(forgiveBehindTheCommit)))
    }

    private val rechargeSpec = """
        act Account { balance: decimal, recharged: boolean initially false }
        shape Zeroed = Account where balance == 0
        rule Forgive when Delinquent { balance = 0 }
        rule Recharge when (Zeroed where not recharged) {
            balance = -1
            recharged = true
        }
        $flags
    """.trimIndent()

    @Test
    fun `a rule whose commit sets off another that brings the account back into the one creating rule's condition is refused`() {
        val refused = "[V38] rule 'Forgive' can fire at the same commit as rule 'OpenDelinquencyEpisode' and run before it, and rule " +
            "'Recharge', which its commit sets off, takes the Account back into the condition of 'OpenDelinquencyEpisode', which " +
            "fires for it a second time, so two 'DelinquencyFlag' are created for one Account, an Account with balance -1 for " +
            "example, which breaks 'never (Account where count(OpenDelinquencyFlag where account == this) > 1)'; $refusedOrKept. " +
            "Move 'Forgive' behind the commit with 'after commit', so that 'OpenDelinquencyEpisode' runs before it"
        assertEquals(listOf(refused), everyMessage(withTheLimit(rechargeSpec)))
    }

    // ── where the check has no answer it says nothing, and the runtime holds the limit ──

    private val partnerSpec = """
        act Account { balance: decimal, partner: one Account? }
        rule DebitPartner when Delinquent { partner.balance = -1 }
        $flags
    """.trimIndent()

    @Test
    fun `a rule that takes another account into the condition is not proven harmless by the solver and draws nothing, since the run keeps the limit`() {
        assertEquals(TakingIn.NOT_PROVEN, takingIn(partnerSpec, "DebitPartner", "OpenDelinquencyEpisode"))
        assertEquals(emptyList(), limitMessages(withTheLimit(partnerSpec)))
    }

    private val sweepSpec = """
        $plainAccount
        rule CreditEveryLargeDebtor when Delinquent {
            for each debtor in (Account where balance < -100) {
                debtor.balance = 5
            }
        }
        $flags
    """.trimIndent()

    @Test
    fun `a rule that writes inside a for each is not followed by the solver and draws nothing, since the run keeps the limit`() {
        assertEquals(TakingIn.NOT_PROVEN, takingIn(sweepSpec, "CreditEveryLargeDebtor", "OpenDelinquencyEpisode"))
        assertEquals(emptyList(), limitMessages(withTheLimit(sweepSpec)))
    }

    /** The messages of [spec] when the solver reaches its step limit on every question about a body taking a record in. */
    private fun messagesAtTheStepLimit(spec: String): List<String> {
        val model = Model(Parser.parse(spec))
        val proverAtItsLimit = ConditionProver(model, askingOfTakingIn = { _, _ -> TakingIn.COULD_NOT_TELL })
        Validator(model, proverAtItsLimit).run()
        return model.diagnostics.distinct().filterNot { diagnostic -> diagnostic.note }.map { diagnostic -> diagnostic.code }
    }

    @Test
    fun `a solver that reaches its step limit draws nothing where the run keeps the limit, and the run still finds a break`() {
        assertEquals(emptyList(), messagesAtTheStepLimit(withTheLimit(flushSpec)))
        assertEquals(listOf("V38"), messagesAtTheStepLimit(withTheLimit(clearedSpec)))
    }

    @Test
    fun `no example spec draws the check`() {
        val exampleSpecs = java.io.File("../examples").walk().filter { file -> file.extension == "velle" }.toList()
        val drawing = exampleSpecs.filter { file -> Validator.validate(file.readText()).any { diagnostic -> diagnostic.code == "V38" } }
        assertEquals(true, exampleSpecs.isNotEmpty())
        assertEquals(emptyList(), drawing.map { file -> file.name })
    }

    // ── what the solver answers: can a rule's body take a record into a creating rule's condition? ──

    private fun takingIn(spec: String, ruleName: String, creatingRuleName: String): TakingIn {
        val model = Model(Parser.parse(spec))
        return ConditionProver(model).canTakeARecordInto(model.rules.getValue(ruleName), model.rules.getValue(creatingRuleName))
    }

    @Test
    fun `a write to the rule's own record is followed - Forgive can take an account into OpenClearedEpisode's condition, and is proven not to take one into OpenFlushEpisode's`() {
        assertEquals(TakingIn.NOT_PROVEN, takingIn(clearedSpec, "Forgive", "OpenClearedEpisode"))
        assertEquals(TakingIn.PROVEN_IT_CANNOT, takingIn(flushSpec, "Forgive", "OpenFlushEpisode"))
    }

    private val reportSpec = """
        $plainAccount
        act BalanceReport { account: one Account, reported: decimal }
        act SmallCredit { account: one Account }
        rule RecordBalance when BalanceReport { account.balance = reported }
        rule CreditAccount when SmallCredit { account.balance = 5 }
        $flags
    """.trimIndent()

    @Test
    fun `a write through a reference is followed - a reported balance can take the account into the condition, and a balance of 5 is proven not to`() {
        assertEquals(TakingIn.NOT_PROVEN, takingIn(reportSpec, "RecordBalance", "OpenDelinquencyEpisode"))
        assertEquals(TakingIn.PROVEN_IT_CANNOT, takingIn(reportSpec, "CreditAccount", "OpenDelinquencyEpisode"))
    }

    private val reviewSpec = """
        $plainAccount
        act FlagReview { flag: one DelinquencyFlag }
        act FlagRemoval { flag: one DelinquencyFlag }
        act Note { account: one Account }
        shape Remark { account: one Account }
        rule ResolveReviewed when FlagReview { DelinquencyResolution from { flag: flag } }
        rule RemoveFlag when FlagRemoval { delete flag }
        rule Remark when Note { Remark from { account: account } }
        $flags
    """.trimIndent()

    @Test
    fun `a record created or deleted is followed - a resolution or a deleted flag can take an account into the condition, and a record the test does not consult is proven not to`() {
        assertEquals(TakingIn.NOT_PROVEN, takingIn(reviewSpec, "ResolveReviewed", "OpenDelinquencyEpisode"))
        assertEquals(TakingIn.NOT_PROVEN, takingIn(reviewSpec, "RemoveFlag", "OpenDelinquencyEpisode"))
        assertEquals(TakingIn.PROVEN_IT_CANNOT, takingIn(reviewSpec, "Remark", "OpenDelinquencyEpisode"))
    }

    @Test
    fun `a rule over a request that resolves a flag is not chosen with the creating rule, and the limit beside it is accepted`() {
        assertEquals(emptyList(), limitMessages(withTheLimit(reviewSpec)))
    }

    @Test
    fun `a chain is found rule by rule - Forgive is proven not to bring an account back, and Recharge, which its commit sets off, can`() {
        assertEquals(TakingIn.PROVEN_IT_CANNOT, takingIn(rechargeSpec, "Forgive", "OpenDelinquencyEpisode"))
        assertEquals(TakingIn.NOT_PROVEN, takingIn(rechargeSpec, "Recharge", "OpenDelinquencyEpisode"))
    }
}
