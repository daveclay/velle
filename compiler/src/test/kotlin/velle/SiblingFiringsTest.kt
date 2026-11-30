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

    // ── a sibling's write starts a firing while a chosen firing still runs on its old condition (OQ275) ──

    /** No flag and no read of one record: two rules count warnings, over conditions that never hold together. */
    private val warnings = """
        act Account { balance: decimal, warnings: integer initially 0 }
        shape Delinquent = Account where balance < 0
        shape Cleared = Account where balance >= 0
        rule Forgive when Delinquent { balance = 0 }
        rule Warn when (Delinquent where warnings == 0) { warnings = warnings + 1 }
        rule NoteClearing when (Cleared where warnings == 0) { warnings = warnings + 10 }
    """.trimIndent()

    private fun v15Messages(spec: String): List<String> =
        Validator.validate(spec).filter { diagnostic -> diagnostic.code == "V15" }.map { diagnostic -> diagnostic.message }

    @Test
    fun `with no read of one record, a sibling's write that starts another rule before a chosen firing runs gives a different result in each order, and V15 accepts it`() {
        assertEquals(emptyList(), Validator.validate(warnings).map { diagnostic -> diagnostic.message })
        val warningsByOrder = listOf(false, true).map { reversed ->
            val system = VelleSystem(Model(Parser.parse(warnings)))
            if (reversed) system.firingOrder = { pending -> pending.reversed() }
            system.scope {
                val account = assertIs<CommitResult.Accepted>(system.commit("Account", mapOf("balance" to java.math.BigDecimal(-5)))).id
                (system.instance(account)!!.fields.getValue("warnings") as Value.VNum).v.toInt()
            }
        }
        // declaration order: Forgive's commit starts NoteClearing (+10), then Warn runs on its old condition (+1);
        // reversed: Warn's write keeps the account out of NoteClearing's condition
        assertEquals(listOf(11, 1), warningsByOrder)
    }

    @Test
    fun `V15 refuses the same two specs once the watching rule's condition is a named refinement`() {
        val namedWarnings = warnings
            .replace("shape Cleared = Account where balance >= 0", "shape Cleared = Account where balance >= 0\nshape QuietCleared = Account where balance >= 0 and warnings == 0")
            .replace("rule NoteClearing when (Cleared where warnings == 0)", "rule NoteClearing when QuietCleared")
        assertEquals(
            listOf("'Forgive' (Account.balance) and sibling 'Warn' (Account.warnings) each affect membership in 'QuietCleared', and rule " +
                "'NoteClearing' watches it: whether the transaction passes through 'QuietCleared' between the two effects depends on " +
                "their unstated order; state the intent — condition one rule on the other's outcome, move both effects into one rule, " +
                "or move one rule to `after commit` so it runs as its own transaction and sees the other's outcome already settled (OQ16)"),
            v15Messages(namedWarnings),
        )
        val namedFlags = """
            act Account { balance: decimal }
            shape DelinquencyFlag { account: one Account, note: text }
            shape DelinquencyResolution { flag: one DelinquencyFlag?, resolvedOn: Date initially today }
            shape Delinquent = Account where balance < 0
            shape OpenDelinquencyFlag = DelinquencyFlag where not exists DelinquencyResolution for this
            shape ClearedUnflagged = Account where balance >= 0 and not exists OpenDelinquencyFlag for this
            rule Forgive when Delinquent { balance = 0 }
            rule OpenDelinquencyEpisode when (Delinquent where not exists OpenDelinquencyFlag for this) {
                DelinquencyFlag from { account: this, note: "opened" }
            }
            rule OpenClearedEpisode when ClearedUnflagged {
                DelinquencyFlag from { account: this, note: "cleared" }
            }
        """.trimIndent()
        assertEquals(
            listOf("'Forgive' (Account.balance) and sibling 'OpenDelinquencyEpisode' (creates 'DelinquencyFlag') each affect membership " +
                "in 'ClearedUnflagged', and rule 'OpenClearedEpisode' watches it: whether the transaction passes through " +
                "'ClearedUnflagged' between the two effects depends on their unstated order; state the intent — condition one rule " +
                "on the other's outcome, move both effects into one rule, or move one rule to `after commit` so it runs as its own " +
                "transaction and sees the other's outcome already settled (OQ16)"),
            v15Messages(namedFlags),
        )
    }

    @Test
    fun `V15 refuses loyalty's ThankVip beside PromoteBuyer once ThankVip's condition is a named refinement, though ThankVip's own note is what takes the purchase out`() {
        val loyalty = java.io.File("../examples/loyalty/loyalty.velle").readText()
        assertEquals(emptyList(), v15Messages(loyalty))
        val named = loyalty
            .replace("shape VipPurchase = Purchase where member.tier == \"gold\"",
                "shape VipPurchase = Purchase where member.tier == \"gold\"\nshape UnthankedVipPurchase = VipPurchase where not exists ThankYouNote for this")
            .replace("rule ThankVip when (VipPurchase where not exists ThankYouNote for this)", "rule ThankVip when UnthankedVipPurchase")
        val messages = v15Messages(named)
        assertTrue(messages.any { message -> message.startsWith("'PromoteBuyer' (Member.tier) and sibling 'ThankVip' (creates 'ThankYouNote')") }, messages.toString())
    }

    @Test
    fun `the cleared spec with Forgive moved after the commit is accepted and makes one flag in either order`() {
        val spec = """
            act Account { balance: decimal }
            shape DelinquencyFlag { account: one Account, note: text }
            shape DelinquencyResolution { flag: one DelinquencyFlag?, resolvedOn: Date initially today }
            shape Delinquent = Account where balance < 0
            shape Cleared = Account where balance >= 0
            shape OpenDelinquencyFlag = DelinquencyFlag where not exists DelinquencyResolution for this
            rule Forgive when Delinquent after commit, Hourly { balance = 0 }
            rule OpenDelinquencyEpisode when (Delinquent where not exists OpenDelinquencyFlag for this) {
                DelinquencyFlag from { account: this, note: "opened" }
            }
            rule OpenClearedEpisode when (Cleared where not exists OpenDelinquencyFlag for this) {
                DelinquencyFlag from { account: this, note: "cleared" }
            }
            shape Letter { body: text? }
            act Reminder { account: one Account }
            rule Remind when Reminder { Letter from { body: (OpenDelinquencyFlag for account)?.note } }
        """.trimIndent()
        assertEquals(emptyList(), Validator.validate(spec).map { diagnostic -> diagnostic.message })
        val flagsByOrder = listOf(false, true).map { reversed ->
            val system = VelleSystem(Model(Parser.parse(spec)))
            if (reversed) system.firingOrder = { pending -> pending.reversed() }
            system.scope {
                assertIs<CommitResult.Accepted>(system.commit("Account", mapOf("balance" to java.math.BigDecimal(-5))))
                system.instancesOf("DelinquencyFlag").size
            }
        }
        // the flag is opened inside the account's transaction; Forgive runs after it, and its commit finds a flag open
        assertEquals(listOf(1, 1), flagsByOrder)
    }
}
