package velle.conditions

import velle.*
import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * V12 accepts `(OpenDelinquencyFlag for account)` as one record only when the spec declares that an account has
 * at most one open flag, `never (Account where count(OpenDelinquencyFlag where account == this) > 1)`. The check
 * reads no rule. The constraint is a constraint on stored records, held at the end of every transaction, so an accepted read never
 * finds two flags; where the rules would open a second, the act that sets them off is refused (checks.md V12).
 */
class SingularProofCreationGuardTest {

    private val atMostOneOpenFlag = "never (Account where count(OpenDelinquencyFlag where account == this) > 1)"

    private val flagsAndTheReminder = """
        shape DelinquencyFlag { account: one Account, note: text }
        shape DelinquencyResolution { flag: one DelinquencyFlag?, resolvedOn: Date initially today }
        shape Delinquent = Account where balance < 0
        shape OpenDelinquencyFlag = DelinquencyFlag where not exists DelinquencyResolution for this
        shape Letter { body: text? }
        shape Reminder as act { account: one Account }
        rule Remind when Reminder { Letter from { body: (OpenDelinquencyFlag for account)?.note } }
    """.trimIndent()

    /** Two rules that each open a flag: one for an account below zero, one for an account in [owing]. */
    private fun pairSpec(owing: String = "balance < 10") = """
        shape Account as act { balance: decimal }
        shape BalanceReport as act { account: one Account, reported: decimal }
        shape Owing = Account where $owing
        rule RecordBalance when BalanceReport { account.balance = reported }
        rule OpenDelinquencyEpisode when (Delinquent where not exists OpenDelinquencyFlag for this) {
            DelinquencyFlag from { account: this, note: "opened" }
        }
        rule OpenOwingEpisode when (Owing where not exists OpenDelinquencyFlag for this) {
            DelinquencyFlag from { account: this, note: "owing" }
        }
    """.trimIndent() + "\n" + flagsAndTheReminder

    /** Two rules whose conditions never hold together, beside `Forgive`, which moves an account from one into the other. */
    private val clearedSpec = """
        shape Account as act { balance: decimal }
        shape Cleared = Account where balance >= 0
        rule Forgive when Delinquent { balance = 0 }
        rule OpenDelinquencyEpisode when (Delinquent where not exists OpenDelinquencyFlag for this) {
            DelinquencyFlag from { account: this, note: "opened" }
        }
        rule OpenClearedEpisode when (Cleared where not exists OpenDelinquencyFlag for this) {
            DelinquencyFlag from { account: this, note: "cleared" }
        }
    """.trimIndent() + "\n" + flagsAndTheReminder

    /** One rule opens a flag, beside `Forgive` and `Recharge`, which take an account out of its condition and back in. */
    private val rechargeSpec = """
        shape Account as act { balance: decimal, recharged: boolean initially false }
        shape Zeroed = Account where balance == 0
        rule Forgive when Delinquent { balance = 0 }
        rule Recharge when (Zeroed where not recharged) {
            balance = -1
            recharged = true
        }
        rule OpenDelinquencyEpisode when (Delinquent where not exists OpenDelinquencyFlag for this) {
            DelinquencyFlag from { account: this, note: "opened" }
        }
    """.trimIndent() + "\n" + flagsAndTheReminder

    private fun everyMessage(spec: String): List<String> = Validator.validate(spec).map { diagnostic -> diagnostic.message }

    private fun singularReadMessages(spec: String): List<String> =
        Validator.validate(spec).filter { diagnostic -> diagnostic.code == "V12" }.map { diagnostic -> diagnostic.message }

    private fun nothingSaysAtMostOne(reader: String, owner: String, field: String, recordAfterFor: String) =
        "rule '$reader' reads '(OpenDelinquencyFlag for ...)' as one record, but nothing in the spec says that one '$owner' has " +
            "at most one 'OpenDelinquencyFlag'. If it has at most one, say so: 'never ($owner where count(OpenDelinquencyFlag " +
            "where $field == this) > 1)'. If it can have several, pick one in the read: 'latest(OpenDelinquencyFlag for " +
            "$recordAfterFor by ...)', naming properties that tell apart two records created in one transaction"

    private val reminderRefused = listOf(nothingSaysAtMostOne("Remind", "Account", "account", "account"))

    /** The balance report from 20 to -5 under [spec]: its result and how many flags the store then holds. */
    private fun reportBelowZero(spec: String): Pair<CommitResult, Int> {
        val system = VelleSystem(Model(Parser.parse(spec)))
        return system.scope {
            val account = assertIs<CommitResult.Accepted>(system.commit("Account", mapOf("balance" to BigDecimal(20)))).id
            val report = system.commit("BalanceReport", mapOf("account" to account, "reported" to BigDecimal(-5)))
            report to system.instancesOf("DelinquencyFlag").size
        }
    }

    /** An account created at -5 under [spec], in declaration order and then reversed: whether it was kept, and the flags held. */
    private fun accountBelowZeroByFiringOrder(spec: String): List<Pair<Boolean, Int>> = listOf(false, true).map { reversed ->
        val system = VelleSystem(Model(Parser.parse(spec)))
        if (reversed) system.firingOrder = { pending -> pending.reversed() }
        system.scope {
            val kept = system.commit("Account", mapOf("balance" to BigDecimal(-5))) is CommitResult.Accepted
            kept to system.instancesOf("DelinquencyFlag").size
        }
    }

    // ── without the constraint the read is refused, however the rules are written ──

    @Test
    fun `V12 - two rules that each open a flag for this account are refused the read, which run all the same finds two flags`() {
        val spec = pairSpec()

        assertEquals(reminderRefused, everyMessage(spec))
        // one report takes the account into both conditions, each rule was chosen before the other created its flag
        val system = VelleSystem(Model(Parser.parse(spec)))
        system.scope {
            val account = assertIs<CommitResult.Accepted>(system.commit("Account", mapOf("balance" to BigDecimal(20)))).id
            assertIs<CommitResult.Accepted>(system.commit("BalanceReport", mapOf("account" to account, "reported" to BigDecimal(-5))))

            assertEquals(2, system.instancesOf("DelinquencyFlag").size)
            val failure = assertFailsWith<VelleRuntimeError> { system.commit("Reminder", mapOf("account" to account)) }
            assertEquals("(OpenDelinquencyFlag for ...) is not singular (2 matches) — at-most-one proof gap", failure.message)
        }
    }

    @Test
    fun `V12 - two rules whose conditions never hold together are refused the read, and a sibling that runs between them makes two flags in one order`() {
        assertEquals(reminderRefused, everyMessage(clearedSpec))
        assertEquals(listOf(true to 2, true to 1), accountBelowZeroByFiringOrder(clearedSpec))
    }

    @Test
    fun `V12 - one creating rule is refused the read, and a sibling that takes the account out and back into its condition makes two flags in one order`() {
        assertEquals(reminderRefused, everyMessage(rechargeSpec))
        assertEquals(listOf(true to 2, true to 1), accountBelowZeroByFiringOrder(rechargeSpec))
    }

    private val behindTheCommit = """
        shape Account as act { balance: decimal }
        rule OpenDelinquencyEpisode when (Delinquent where not exists OpenDelinquencyFlag for this) after commit, Hourly {
            DelinquencyFlag from { account: this, note: "opened" }
        }
    """.trimIndent() + "\n" + flagsAndTheReminder

    @Test
    fun `V12 and V29 - one creating rule behind after commit is refused the read without the never, and keeps the never written beside it by how it is spelled`() {
        assertEquals(reminderRefused, everyMessage(behindTheCommit))
        // the rule reads its test again before its body, tests that this account has no open flag, and creates one for it
        assertEquals(emptyList(), everyMessage(behindTheCommit + "\n" + atMostOneOpenFlag))
    }

    /**
     * V29 speaks of the never of [spec] beside `OpenDelinquencyEpisode`: an error when the solver shows a record the
     * rule's creation is forbidden for, notice N1 when the solver cannot show that the rule keeps a count.
     */
    private fun assertV29SpeaksOfTheRule(spec: String) {
        val errors = Validator.validate(spec).filter { diagnostic -> diagnostic.code == "V29" }
        val couldNotTell = Validator.notices(spec).filter { diagnostic -> diagnostic.code == "N1" }
        val messages = (errors + couldNotTell).map { diagnostic -> diagnostic.message }
        assertTrue(messages.isNotEmpty(), "V29 says nothing")
        val whatTheRuleDoes = "rule 'OpenDelinquencyEpisode' creates a 'DelinquencyFlag' on the schedule Hourly, which no act sets off"
        assertTrue(messages.all { message -> whatTheRuleDoes in message }, messages.toString())
    }

    @Test
    fun `V29 - a creating rule behind after commit that does not test for an open flag, creates two, or creates one in a for each block draws an error from V29 or notice N1`() {
        val limited = behindTheCommit + "\n" + atMostOneOpenFlag
        val creation = "DelinquencyFlag from { account: this, note: \"opened\" }"
        assertV29SpeaksOfTheRule(limited.replace("(Delinquent where not exists OpenDelinquencyFlag for this)", "Delinquent"))
        assertV29SpeaksOfTheRule(limited.replace(creation, "$creation\n$creation"))
        assertV29SpeaksOfTheRule(limited.replace(creation, "for each other in (Account where balance > 100) { $creation }"))
    }

    // ── with the constraint the read is accepted, the rules that break it are refused (V38), and the runtime keeps every account to one open flag ──

    /** The one message of [spec], which is V38's and opens with [opening]. */
    private fun assertRulesBreakTheLimit(spec: String, opening: String) {
        val messages = Validator.validate(spec).map { diagnostic -> diagnostic.toString() }
        assertEquals(1, messages.size, messages.toString())
        assertTrue(messages.single().startsWith("[V38] $opening"), messages.toString())
    }

    @Test
    fun `with a never limiting an account to one open flag, the pair spec's two rules are refused, and run all the same the balance report is refused naming the never`() {
        val spec = pairSpec() + "\n" + atMostOneOpenFlag

        assertRulesBreakTheLimit(spec, "An Account where balance < 0, and that has no OpenDelinquencyFlag, gets a 'DelinquencyFlag' from two rules, 'OpenDelinquencyEpisode' and 'OpenOwingEpisode'.")
        val (report, flags) = reportBelowZero(spec)
        val refused = assertIs<CommitResult.Refused>(report)
        assertEquals("BalanceReport refused: Account#1 would be an Account where count(OpenDelinquencyFlag where account == this) > 1.",
            refused.reason.lines().first())
        assertEquals(0, flags)
    }

    @Test
    fun `with the same never, the exclusive spec is accepted and the balance report opens one flag`() {
        val spec = pairSpec(owing = "balance >= 0 and balance < 10") + "\n" + atMostOneOpenFlag

        assertEquals(emptyList(), everyMessage(spec))
        val (report, flags) = reportBelowZero(spec)
        assertIs<CommitResult.Accepted>(report)
        assertEquals(1, flags)
    }

    @Test
    fun `with the same never, the cleared spec's Forgive is refused, and run all the same an account at -5 is refused in one firing order and kept with one flag in the other`() {
        val spec = clearedSpec + "\n" + atMostOneOpenFlag

        assertRulesBreakTheLimit(spec, "An Account where balance < 0, and that has no OpenDelinquencyFlag, gets a 'DelinquencyFlag' from two rules. 'OpenDelinquencyEpisode' creates one for the Account. 'Forgive' runs first and writes balance = 0, which takes the Account into the condition of 'OpenClearedEpisode'")
        assertEquals(listOf(false to 0, true to 1), accountBelowZeroByFiringOrder(spec))
    }

    @Test
    fun `with Forgive behind the commit, as the message offers, an account at -5 is kept with the one flag 'opened' and is forgiven to 0`() {
        val spec = clearedSpec.replace("rule Forgive when Delinquent {", "rule Forgive when Delinquent after commit, Hourly {") + "\n" + atMostOneOpenFlag

        assertEquals(emptyList(), everyMessage(spec))
        for (reversed in listOf(false, true)) {
            val system = VelleSystem(Model(Parser.parse(spec)))
            if (reversed) system.firingOrder = { pending -> pending.reversed() }
            system.scope {
                val account = assertIs<CommitResult.Accepted>(system.commit("Account", mapOf("balance" to BigDecimal(-5)))).id
                val notes = system.instancesOf("DelinquencyFlag").map { flag -> system.get(flag, "note") }
                assertEquals(listOf<Any?>("opened"), notes, "reversed: $reversed")
                assertEquals(0, BigDecimal.ZERO.compareTo(system.get(account, "balance") as BigDecimal), "reversed: $reversed")
            }
        }
    }

    @Test
    fun `with the same never, the recharge spec's Forgive is refused, and run all the same an account at -5 is refused in one firing order and kept with one flag in the other`() {
        val spec = rechargeSpec + "\n" + atMostOneOpenFlag

        assertRulesBreakTheLimit(spec, "An Account where balance < 0, and that has no OpenDelinquencyFlag, gets a 'DelinquencyFlag' from 'OpenDelinquencyEpisode' twice. 'OpenDelinquencyEpisode' creates one for the Account. 'Forgive' runs first, and 'Recharge', which its commit sets off,")
        assertEquals(listOf(false to 0, true to 1), accountBelowZeroByFiringOrder(spec))
    }

    // ── how the constraint is spelled ──

    @Test
    fun `V12 - the limit written with two or more, as a requirement, or with this on the left earns the read`() {
        val spellings = listOf(
            "never (Account where count(OpenDelinquencyFlag where account == this) >= 2)",
            "Account requires count(OpenDelinquencyFlag where account == this) <= 1",
            "never (Account where count(OpenDelinquencyFlag where this == account) > 1)",
        )
        for (spelling in spellings) assertEquals(emptyList(), singularReadMessages(pairSpec() + "\n" + spelling), spelling)
    }

    @Test
    fun `V12 - a limit over some accounts, with a further condition, above another number, or counted another way does not earn the read`() {
        val spellings = listOf(
            "never (Delinquent where count(OpenDelinquencyFlag where account == this) > 1)",
            "never (Account where balance < 0 and count(OpenDelinquencyFlag where account == this) > 1)",
            "never (Account where count(OpenDelinquencyFlag where account == this) > 2)",
            "never (Account where count(DelinquencyFlag where account == this) > 1)",
            "never (Account where count(OpenDelinquencyFlag for this) > 1)",
        )
        for (spelling in spellings) assertEquals(reminderRefused, singularReadMessages(pairSpec() + "\n" + spelling), spelling)
    }

    @Test
    fun `V12 - of two reads by different fields each needs the limit that counts by its own field`() {
        val spec = """
            shape Account as act { balance: decimal }
            shape Member as act { score: decimal }
            shape DelinquencyFlag { account: one Account, reviewer: one Member, note: text }
            shape DelinquencyResolution { flag: one DelinquencyFlag?, resolvedOn: Date initially today }
            shape OpenDelinquencyFlag = DelinquencyFlag where not exists DelinquencyResolution for this
            shape Letter { body: text? }
            shape Reminder as act { account: one Account }
            rule Remind when Reminder { Letter from { body: (OpenDelinquencyFlag for account)?.note } }
            shape Review as act { member: one Member }
            rule Summarize when Review { Letter from { body: (OpenDelinquencyFlag for member)?.note } }
        """.trimIndent()
        val byReviewer = "never (Member where count(OpenDelinquencyFlag where reviewer == this) > 1)"
        val summaryRefused = nothingSaysAtMostOne("Summarize", "Member", "reviewer", "member")

        assertEquals(reminderRefused + summaryRefused, singularReadMessages(spec))
        assertEquals(listOf(summaryRefused), singularReadMessages(spec + "\n" + atMostOneOpenFlag))
        assertEquals(reminderRefused, singularReadMessages(spec + "\n" + byReviewer))
        assertEquals(emptyList(), singularReadMessages(spec + "\n" + atMostOneOpenFlag + "\n" + byReviewer))
    }

    @Test
    fun `V12 - a read by a field typed with a union is earned by the limit over the union`() {
        val spec = """
            shape Person as act { name: text }
            shape Club as act { name: text }
            shape Holder = Person or Club
            shape DelinquencyFlag { holder: one Holder, note: text }
            shape DelinquencyResolution { flag: one DelinquencyFlag?, resolvedOn: Date initially today }
            shape OpenDelinquencyFlag = DelinquencyFlag where not exists DelinquencyResolution for this
            shape Letter { body: text? }
            shape Reminder as act { person: one Person }
            rule Remind when Reminder { Letter from { body: (OpenDelinquencyFlag for person)?.note } }
        """.trimIndent()

        assertEquals(listOf(nothingSaysAtMostOne("Remind", "Holder", "holder", "person")), singularReadMessages(spec))
        assertEquals(emptyList(), singularReadMessages(spec + "\nnever (Holder where count(OpenDelinquencyFlag where holder == this) > 1)"))
    }

    // ── the other fix: pick one in the read ──

    @Test
    fun `the read written with latest is accepted beside the two rules, needs a second property since both flags share one commit's timestamp, and then finds one flag`() {
        fun spec(order: String) = pairSpec()
            .replace("shape DelinquencyFlag { account: one Account, note: text }", "shape DelinquencyFlag { account: one Account, note: text, openedOn: timestamp on create }")
            .replace("(OpenDelinquencyFlag for account)?.note", "latest(OpenDelinquencyFlag for account by $order)?.note")

        // the read no longer says there is one flag, so V12 has nothing to check
        val reminderByOrder = listOf("openedOn", "openedOn, note").map { order ->
            assertEquals(emptyList(), everyMessage(spec(order)), order)
            val system = VelleSystem(Model(Parser.parse(spec(order))))
            system.scope {
                val account = assertIs<CommitResult.Accepted>(system.commit("Account", mapOf("balance" to BigDecimal(20)))).id
                assertIs<CommitResult.Accepted>(system.commit("BalanceReport", mapOf("account" to account, "reported" to BigDecimal(-5))))
                system.commit("Reminder", mapOf("account" to account))
            }
        }
        val refused = assertIs<CommitResult.Refused>(reminderByOrder[0])
        assertEquals("rule 'Remind' did not fire: latest(... by openedOn) does not discriminate: 2 instances share the ordering datum — " +
            "declare a further criterion (Reference §10)", refused.reason)
        assertIs<CommitResult.Accepted>(reminderByOrder[1])
    }
}
