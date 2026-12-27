package velle.constraints

import velle.*
import velle.translation.ConditionAnswer
import velle.translation.ConditionProver
import velle.translation.NotProvenReason
import velle.translation.TakingIn
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * V38 (checks.md): the compiler refuses a spec whose rules can create two records for one record where a constraint
 * limits it to one, decided from the conditions and the bodies by the solver; advisory A13 where the solver could not
 * tell. The last part of the class is what the solver answers when asked whether a rule's body can take its own record
 * into a creating rule's condition.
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

    /** The messages of this check and its advisory alone, for a spec other checks refuse for reasons that do not bear on the limit. */
    private fun limitMessages(spec: String): List<String> =
        everyMessage(spec).filter { message -> message.startsWith("[V38]") || message.startsWith("[A13]") }

    // ── two creating rules chosen at one commit ──

    private fun pairSpec(owing: String, ownTest: String = "where not exists OpenDelinquencyFlag for this") = """
        $plainAccount
        act BalanceReport { account: one Account, reported: decimal }
        shape Owing = Account where $owing
        rule RecordBalance when BalanceReport { account.balance = reported }
        rule OpenOwingEpisode when (Owing $ownTest) {
            DelinquencyFlag from { account: this, note: "owing" }
        }
        $flags
    """.trimIndent()

    @Test
    fun `two rules whose conditions partly overlap are refused, with the accounts both fire for and one fix for each rule`() {
        val refused = listOf(
            "[V38] An Account where balance > -5 and balance < 0, and that has no OpenDelinquencyFlag, gets a 'DelinquencyFlag' " +
                "from two rules, 'OpenOwingEpisode' and 'OpenDelinquencyEpisode'.",
            "'never (Account where count(OpenDelinquencyFlag where account == this) > 1)' allows an Account at most one OpenDelinquencyFlag.",
            "Each of the two rules checks that the Account has no OpenDelinquencyFlag. Both rules check the same Account before " +
                "either rule creates its 'DelinquencyFlag', so both checks pass, and each rule creates one.",
            "The spec does not say which of the two rules creates the 'DelinquencyFlag'.",
            "Say which one:",
            "  for 'OpenOwingEpisode' to create the 'DelinquencyFlag', add 'and not (balance > -5)' to the condition of 'OpenDelinquencyEpisode';",
            "  for 'OpenDelinquencyEpisode' to create the 'DelinquencyFlag', add 'and not (balance < 0)' to the condition of 'OpenOwingEpisode'.",
            "The conditions involved:",
            "  'Owing' is Account where balance > -5",
            "  'Delinquent' is Account where balance < 0",
            "  'OpenOwingEpisode' fires when (Owing where not (exists OpenDelinquencyFlag for this))",
            "  'OpenDelinquencyEpisode' fires when (Delinquent where not (exists OpenDelinquencyFlag for this))",
        ).joinToString("\n")
        assertEquals(listOf(refused), everyMessage(withTheLimit(pairSpec("balance > -5"))))
    }

    @Test
    fun `each fix the message offers for two partly overlapping rules is accepted`() {
        val spec = withTheLimit(pairSpec("balance > -5"))
        val owingWins = spec.replace("(Delinquent where not exists OpenDelinquencyFlag for this)", "(Delinquent where not exists OpenDelinquencyFlag for this and not (balance > -5))")
        val delinquencyWins = spec.replace("(Owing where not exists OpenDelinquencyFlag for this)", "(Owing where not exists OpenDelinquencyFlag for this and not (balance < 0))")
        assertEquals(emptyList(), everyMessage(owingWins))
        assertEquals(emptyList(), everyMessage(delinquencyWins))
    }

    @Test
    fun `a rule every account of which another rule also flags can never take effect, and the message says so and offers its removal`() {
        val messageLines = everyMessage(withTheLimit(pairSpec("balance < 10"))).single().lines()
        assertEquals(
            "'OpenDelinquencyEpisode' can never take effect: every Account it fires for also gets a 'DelinquencyFlag' from " +
                "'OpenOwingEpisode', so every request that sets it off is turned away.",
            messageLines[1],
        )
        assertEquals(
            "  for 'OpenOwingEpisode' to create the 'DelinquencyFlag', 'OpenOwingEpisode' fires for every Account that " +
                "'OpenDelinquencyEpisode' fires for, so remove 'OpenDelinquencyEpisode';",
            messageLines[6],
        )
    }

    @Test
    fun `when only one rule tests for an open flag, the message says that rule's test comes before the other rule's flag`() {
        val messageLines = everyMessage(withTheLimit(pairSpec("balance > -5", ownTest = ""))).single().lines()
        assertTrue(messageLines[0].startsWith("[V38] An Account where balance > -5 and balance < 0, and that has no OpenDelinquencyFlag, gets"))
        assertEquals(
            "'OpenDelinquencyEpisode' checks that the Account has no OpenDelinquencyFlag, but checks the Account before " +
                "'OpenOwingEpisode' creates its 'DelinquencyFlag'.",
            messageLines[2],
        )
    }

    @Test
    fun `two rules whose conditions no account meets together are accepted`() {
        assertEquals(emptyList(), everyMessage(withTheLimit(pairSpec("balance >= 0 and balance < 10"))))
    }

    @Test
    fun `without the limit nothing is said of two rules that each open a flag`() {
        assertEquals(emptyList(), everyMessage(pairSpec("balance < 10")))
    }

    private val partnerFlagSpec = """
        act Account { balance: decimal, partner: one Account? }
        rule FlagThePartner when Delinquent {
            DelinquencyFlag from { account: partner, note: "partner" }
        }
        $flags
    """.trimIndent()

    @Test
    fun `a rule that creates a flag for another account is not one of the two`() {
        assertEquals(emptyList(), limitMessages(withTheLimit(partnerFlagSpec)))
    }

    /** The codes of [spec]'s messages when every question about conditions over one record is answered "could not tell". */
    private fun codesWhenTheSolverCannotTell(spec: String): List<String> {
        val model = Model(Parser.parse(spec))
        val proverThatCannotTell = ConditionProver(model, asking = { _ -> ConditionAnswer.NotProven(NotProvenReason.SolverCouldNotTell) })
        Validator(model, proverThatCannotTell).run()
        return model.diagnostics.distinct().filterNot { diagnostic -> diagnostic.notice }.map { diagnostic -> diagnostic.code }.filter { code -> code == "V38" || code == "A13" }
    }

    @Test
    fun `two rules the solver cannot tell apart draw the advisory, not the error`() {
        assertEquals(listOf("A13"), codesWhenTheSolverCannotTell(withTheLimit(pairSpec("balance > -5"))))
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

    @Test
    fun `a rule that runs first and takes the account into a second creating rule's condition is refused, with a fix for each creating rule`() {
        val messageLines = everyMessage(withTheLimit(clearedSpec)).single().lines()
        assertEquals(
            "[V38] An Account where balance < 0, and that has no OpenDelinquencyFlag, gets a 'DelinquencyFlag' from two rules. " +
                "'OpenDelinquencyEpisode' creates one for the Account. 'Forgive' runs first and writes balance = 0, which takes the " +
                "Account into the condition of 'OpenClearedEpisode', and 'OpenClearedEpisode' then creates another for the same Account.",
            messageLines[0],
        )
        assertEquals(
            "  for 'OpenDelinquencyEpisode' to create the 'DelinquencyFlag', make 'Forgive' run after the request's transaction: " +
                "'rule Forgive when Delinquent after commit, Hourly'. 'OpenDelinquencyEpisode' then creates its 'DelinquencyFlag' " +
                "first, before 'Forgive' runs, and 'OpenClearedEpisode' finds that 'DelinquencyFlag' and does not fire. 'Hourly' " +
                "runs 'Forgive' again each hour for an Account that a lost firing missed;",
            messageLines[5],
        )
        assertEquals(
            "  for 'OpenClearedEpisode' to create the 'DelinquencyFlag', keep 'OpenDelinquencyEpisode' from firing for an Account " +
                "that 'Forgive' changes: 'Forgive' fires for every Account that 'OpenDelinquencyEpisode' fires for, so remove " +
                "'OpenDelinquencyEpisode'.",
            messageLines[6],
        )
    }

    @Test
    fun `each fix the message offers for a rule that runs first is accepted`() {
        val spec = withTheLimit(clearedSpec)
        val forgiveBehindTheCommit = spec.replace("rule Forgive when Delinquent {", "rule Forgive when Delinquent after commit, Hourly {")
        val withoutTheFirstEpisode = spec.replace(
            "rule OpenDelinquencyEpisode when (Delinquent where not exists OpenDelinquencyFlag for this) {\n" +
                "    DelinquencyFlag from { account: this, note: \"opened\" }\n}",
            "",
        )
        assertEquals(emptyList(), everyMessage(forgiveBehindTheCommit))
        assertEquals(emptyList(), everyMessage(withoutTheFirstEpisode))
    }

    @Test
    fun `a rule that runs first and cannot take the account into the second creating rule's condition is accepted`() {
        assertEquals(emptyList(), everyMessage(withTheLimit(flushSpec)))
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
        val messageLines = everyMessage(withTheLimit(rechargeSpec)).single().lines()
        assertEquals(
            "[V38] An Account where balance < 0, and that has no OpenDelinquencyFlag, gets a 'DelinquencyFlag' from " +
                "'OpenDelinquencyEpisode' twice. 'OpenDelinquencyEpisode' creates one for the Account. 'Forgive' runs first, and " +
                "'Recharge', which its commit sets off, writes balance = -1 and recharged = true, which takes the Account out of the " +
                "condition of 'OpenDelinquencyEpisode' and back in, and 'OpenDelinquencyEpisode' then fires for it a second time.",
            messageLines[0],
        )
        assertTrue(messageLines[3].startsWith("Say that 'OpenDelinquencyEpisode' fires once for the Account: make 'Forgive' run after"))
    }

    // ── a rule that changes another record, or that the solver does not follow, draws nothing ──

    private val partnerSpec = """
        act Account { balance: decimal, partner: one Account? }
        rule DebitPartner when Delinquent { partner.balance = -1 }
        $flags
    """.trimIndent()

    @Test
    fun `a rule that takes another account into the condition draws nothing, since that account gets its own one flag`() {
        assertEquals(TakingIn.PROVEN_IT_CANNOT, ownRecordTakingIn(partnerSpec, "DebitPartner", "OpenDelinquencyEpisode", chosenWith = "OpenDelinquencyEpisode"))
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
    fun `a rule that writes inside a for each draws nothing`() {
        assertEquals(emptyList(), limitMessages(withTheLimit(sweepSpec)))
    }

    /** The codes of [spec]'s messages when the solver reaches its step limit on every question about a body taking its own record in. */
    private fun codesAtTheStepLimit(spec: String): List<String> {
        val model = Model(Parser.parse(spec))
        val proverAtItsLimit = ConditionProver(model, askingOfOwnRecordTakingIn = { _, _, _ -> TakingIn.COULD_NOT_TELL })
        Validator(model, proverAtItsLimit).run()
        return model.diagnostics.distinct().filterNot { diagnostic -> diagnostic.notice }.map { diagnostic -> diagnostic.code }
    }

    @Test
    fun `a solver that reaches its step limit on a rule that runs first draws the advisory, not the error`() {
        assertEquals(setOf("A13"), codesAtTheStepLimit(withTheLimit(clearedSpec)).toSet())
    }

    @Test
    fun `no example spec draws the check`() {
        val exampleSpecs = java.io.File("../examples").walk().filter { file -> file.extension == "velle" }.toList()
        val drawing = exampleSpecs.filter { file -> Validator.validate(file.readText()).any { diagnostic -> diagnostic.code == "V38" || diagnostic.code == "A13" } }
        assertEquals(true, exampleSpecs.isNotEmpty())
        assertEquals(emptyList(), drawing.map { file -> file.name })
    }

    // ── what the solver answers: can a rule's body take its own record into a creating rule's condition? ──

    private fun ownRecordTakingIn(spec: String, ruleName: String, creatingRuleName: String, chosenWith: String?): TakingIn {
        val model = Model(Parser.parse(spec))
        val rules = model.rules
        return ConditionProver(model).canTakeItsOwnRecordInto(rules.getValue(ruleName), rules.getValue(creatingRuleName), chosenWith?.let(rules::getValue))
    }

    @Test
    fun `a write to the rule's own record is followed - Forgive can take an account into OpenClearedEpisode's condition, and is proven not to take one into OpenFlushEpisode's`() {
        assertEquals(TakingIn.NOT_PROVEN, ownRecordTakingIn(clearedSpec, "Forgive", "OpenClearedEpisode", chosenWith = "OpenDelinquencyEpisode"))
        assertEquals(TakingIn.PROVEN_IT_CANNOT, ownRecordTakingIn(flushSpec, "Forgive", "OpenFlushEpisode", chosenWith = "OpenDelinquencyEpisode"))
    }

    @Test
    fun `a chain is followed rule by rule - Forgive is proven not to bring its account back, and Recharge, which its commit sets off, can`() {
        assertEquals(TakingIn.PROVEN_IT_CANNOT, ownRecordTakingIn(rechargeSpec, "Forgive", "OpenDelinquencyEpisode", chosenWith = "OpenDelinquencyEpisode"))
        assertEquals(TakingIn.NOT_PROVEN, ownRecordTakingIn(rechargeSpec, "Recharge", "OpenDelinquencyEpisode", chosenWith = null))
    }

    private val reportSpec = """
        $plainAccount
        act BalanceReport { account: one Account, reported: decimal }
        rule RecordBalance when BalanceReport { account.balance = reported }
        $flags
    """.trimIndent()

    @Test
    fun `a rule over another shape cannot take its own record into a condition over accounts`() {
        assertEquals(TakingIn.PROVEN_IT_CANNOT, ownRecordTakingIn(reportSpec, "RecordBalance", "OpenDelinquencyEpisode", chosenWith = null))
    }
}
