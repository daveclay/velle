package velle

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * The firings one commit sets off are chosen from that commit's change before any of them runs, and each runs
 * without its condition being read again (`CommitProcessor.apply`, evaluation.md step 5). So a firing's body can
 * run when an earlier firing of the same commit has made its condition false. A proof about one rule's body that
 * takes its condition as holding is therefore a proof only for a firing with nobody asking, whose condition is read
 * again under its transaction's locks. The one-record proof of V12 rests on each creating rule's condition, most of
 * those rules fire inside a commit, and so it stays the reading of the spelling in `SingularProofCheck.kt` rather than
 * a question to the solver; the last test is what the solver answers of the two rules of QUESTIONS.md OQ258.
 */
class SiblingFiringsTest {

    private val spec = """
        act Account { name: text }
        transient act Split { account: one Account }
        shape Payment { account: one Account, part: integer }
        shape Flag { account: one Account }
        shape Closure { flag: one Flag }
        shape OpenFlag = Flag where not exists Closure for this

        rule SplitPayment when Split {
            Payment from { account: account, part: 1 }
            Payment from { account: account, part: 2 }
        }

        rule OpenAFlag when (Payment where not exists (OpenFlag where account == this.account)) {
            Flag from { account: account }
        }

        shape Letter { body: text? }
        transient act Remind { account: one Account }
        rule SendReminder when Remind { Letter from { body: (OpenFlag for account)?.account.name } }
    """.trimIndent()

    @Test
    fun `two firings of one rule chosen from one commit both run, though the first makes the second's condition false`() {
        val system = VelleSystem(Model(Parser.parse(spec)))
        system.scope {
            val account = assertIs<CommitResult.Accepted>(system.commit("Account", mapOf("name" to "Ada"))).id
            assertIs<CommitResult.Accepted>(system.commit("Split", mapOf("account" to account)))
            // the split's one commit makes two Payments, each enters the condition with no open flag for the account,
            // and each firing creates a flag
            assertEquals(2, system.instancesOf("Flag").size)
        }
    }

    @Test
    fun `the one-record proof refuses the read, since the creation is not for the rule's own record`() {
        val messages = Validator.validate(spec).filter { diagnostic -> diagnostic.code == "V12" }.map { diagnostic -> diagnostic.message }
        assertTrue(messages.any { message -> "rule 'OpenAFlag' creates a 'Flag' without checking that no 'OpenFlag' exists for it" in message }, messages.toString())
    }

    @Test
    fun `asked of the solver, each of two rules that open a flag for one account is not proven to keep it to one flag`() {
        val model = Model(Parser.parse("""
            act Account { balance: decimal }
            act BalanceReport { account: one Account, reported: decimal }
            shape DelinquencyFlag { account: one Account, note: text }
            shape DelinquencyResolution { flag: one DelinquencyFlag?, resolvedOn: Date initially today }
            shape Delinquent = Account where balance < 0
            shape Owing = Account where balance < 10
            shape OpenDelinquencyFlag = DelinquencyFlag where not exists DelinquencyResolution for this
            rule RecordBalance when BalanceReport { account.balance = reported }
            rule OpenDelinquencyEpisode when (Delinquent where not exists OpenDelinquencyFlag for this) {
                DelinquencyFlag from { account: this, note: "opened" }
            }
            rule OpenOwingEpisode when (Owing where not exists OpenDelinquencyFlag for this) {
                DelinquencyFlag from { account: this, note: "owing" }
            }
            never (Account where count(OpenDelinquencyFlag where account == this) > 1)
        """.trimIndent()))
        val atMostOne = model.nevers.last()
        for (ruleName in listOf("OpenDelinquencyEpisode", "OpenOwingEpisode")) {
            for (moment in velle.translation.FiringMoment.entries) {
                val answer = velle.solver.Solver.forOneQuestion().use { solver ->
                    velle.translation.NeverQuestions(model, solver).keepsTheProhibition(model.rules.getValue(ruleName), atMostOne, moment, listOf(atMostOne)).answer
                }
                // the count of open flags and the rule's `exists` test are read as unknowns the solver cannot relate
                assertIs<velle.translation.ConditionAnswer.NotProven>(answer, "$ruleName $moment")
            }
        }
    }
}
