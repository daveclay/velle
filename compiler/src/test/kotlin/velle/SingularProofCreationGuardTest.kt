package velle

import velle.validation.canCoFire
import velle.validation.ruleEffects
import velle.validation.neverFireTogether
import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * V12 reads `(OpenDelinquencyFlag for account)` as one record only when every rule that creates a flag
 * has checked that the account the new flag is created for has no open flag yet. The read finds its
 * flag by one field, `account`. The rule's `not exists` test must count the open flags by that same
 * field, for the record the rule gives that field, and the rule must create one flag each time it fires.
 */
class SingularProofCreationGuardTest {

    private val selectFix = "select one with 'latest(OpenDelinquencyFlag where ... by ...)' or 'first(...)' instead"

    /** Flags that carry an account and a reviewer, with [rules] appended: the rules that open flags and the reads. */
    private fun flags(rules: String, flagFields: String = "account: one Account, reviewer: one Member, note: text") = """
        act Account { balance: decimal, parent: one Account?, owner: one Member }
        act Member { score: decimal, home: one Account }
        act BalanceReport { account: one Account, reported: decimal }
        act ScoreReport { member: one Member, reported: decimal }
        shape Notice { account: one Account, body: text }
        shape DelinquencyFlag { $flagFields }
        shape DelinquencyResolution { flag: one DelinquencyFlag?, resolvedOn: Date initially today }
        shape Delinquent = Account where balance < 0
        shape Struggling = Member where score < 0
        shape OpenDelinquencyFlag = DelinquencyFlag where not exists DelinquencyResolution for this
        rule RecordBalance when BalanceReport { account.balance = reported }
        rule RecordScore when ScoreReport { member.score = reported }
        shape Letter { body: text? }
    """.trimIndent() + "\n" + rules.trimIndent()

    private val readByAccount = """
        act Reminder { account: one Account }
        rule Remind when Reminder { Letter from { body: (OpenDelinquencyFlag for account)?.note } }
    """.trimIndent()

    private val readByReviewer = """
        act Review { member: one Member }
        rule Summarize when Review { Letter from { body: (OpenDelinquencyFlag for member)?.note } }
    """.trimIndent()

    /** A rule over the delinquent accounts that opens a flag under [guard] with the fields [flagValues]. */
    private fun openedPerAccount(guard: String = "not exists OpenDelinquencyFlag for this", flagValues: String = "account: this, reviewer: owner, note: \"opened\"") =
        "rule OpenDelinquencyEpisode when (Delinquent where $guard) {\n    DelinquencyFlag from { $flagValues }\n}"

    /** A rule over the struggling members that opens a flag on the member's home account under [guard]. */
    private fun openedPerReviewer(guard: String) =
        "rule OpenDelinquencyEpisode when (Struggling where $guard) {\n    DelinquencyFlag from { reviewer: this, account: home, note: \"opened\" }\n}"

    /** Whether the solver proves that `OpenDelinquencyEpisode` and `OpenOwingEpisode` never fire for one record at one commit. */
    private fun creatingRulesProvenApart(spec: String): Boolean {
        val model = Model(Parser.parse(spec))
        return Validator(model).neverFireTogether(model.rules.getValue("OpenDelinquencyEpisode"), model.rules.getValue("OpenOwingEpisode"))
    }

    private fun everyMessage(spec: String): List<String> = Validator.validate(spec).map { diagnostic -> diagnostic.message }

    private fun singularProofMessages(spec: String): List<String> =
        Validator.validate(spec).filter { diagnostic -> diagnostic.code == "V12" }.map { diagnostic -> diagnostic.message }

    /**
     * V16's refusal of a rule whose body leaves its account in its condition: the new flag is for another account, for
     * none, or made by a `for each` that may run no times, so the rule fires again from what it creates.
     */
    private val stillInItsCondition = "rule 'OpenDelinquencyEpisode' fires from what it creates itself, round and round, and never " +
        "makes its own condition false; guard it so it fires once per record (Reference §18)"

    private fun loopMessages(spec: String): List<String> =
        Validator.validate(spec).filter { diagnostic -> diagnostic.code == "V16" }.map { diagnostic -> diagnostic.message }

    private fun countedByAnotherField(reader: String, foundBy: String, countedBy: String) = listOf(
        "rule '$reader' reads '(OpenDelinquencyFlag for ...)' as one record and finds it by '$foundBy', but rule " +
            "'OpenDelinquencyEpisode' creates a 'DelinquencyFlag' after checking only that no 'OpenDelinquencyFlag' exists with " +
            "the same '$countedBy', so two could exist with the same '$foundBy'; create it with '$foundBy: this' in a rule " +
            "conditioned on 'not exists (OpenDelinquencyFlag where $foundBy == this)', or $selectFix"
    )

    private fun notChecked(reader: String) = listOf(
        "rule '$reader' reads '(OpenDelinquencyFlag for ...)' as one record, but rule 'OpenDelinquencyEpisode' creates a " +
            "'DelinquencyFlag' without checking that no 'OpenDelinquencyFlag' exists for it, so two could exist at once; " +
            "condition the rule on 'not exists OpenDelinquencyFlag for ...', or $selectFix"
    )

    private fun severalPerFiring(reader: String) = listOf(
        "rule '$reader' reads '(OpenDelinquencyFlag for ...)' as one record, but rule 'OpenDelinquencyEpisode' can create more " +
            "than one 'DelinquencyFlag' each time it fires, and it checks that no 'OpenDelinquencyFlag' exists once, before " +
            "any of them is created, so two could exist at once; create one 'DelinquencyFlag' in the rule, outside any " +
            "'for each' block, or $selectFix"
    )

    @Test
    fun `V12 - a flag created for this account under a test that counts the open flags of this account is one record`() {
        assertEquals(emptyList(), everyMessage(flags("${openedPerAccount()}\n$readByAccount")))
    }

    @Test
    fun `V12 - the test written as a filter on the field the read finds its record by is one record`() {
        val guard = "not exists (OpenDelinquencyFlag where account == this)"

        assertEquals(emptyList(), everyMessage(flags("${openedPerAccount(guard)}\n$readByAccount")))
    }

    @Test
    fun `V12 - a read by account is refused where the rule that opens a flag counts the open flags by reviewer`() {
        val guards = listOf("not exists OpenDelinquencyFlag for this", "not exists (OpenDelinquencyFlag where reviewer == this)")

        for (guard in guards)
            assertEquals(countedByAnotherField("Remind", "account", "reviewer"), everyMessage(flags("${openedPerReviewer(guard)}\n$readByAccount")), guard)
    }

    @Test
    fun `V12 - a read by reviewer is accepted where the rule that opens a flag counts the open flags by reviewer`() {
        val guard = "not exists OpenDelinquencyFlag for this"

        assertEquals(emptyList(), everyMessage(flags("${openedPerReviewer(guard)}\n$readByReviewer")))
    }

    @Test
    fun `V12 - of two reads by different fields the one the test does not count by is refused`() {
        val spec = flags("${openedPerAccount()}\n$readByAccount\n$readByReviewer")

        assertEquals(countedByAnotherField("Summarize", "reviewer", "account"), everyMessage(spec))
    }

    @Test
    fun `V12 - a flag created for another account than the one the test counted for is refused`() {
        val flagValues = "account: this.parent, reviewer: owner, note: \"opened\""
        val spec = flags("${openedPerAccount(flagValues = flagValues)}\n$readByAccount", flagFields = "account: one Account?, reviewer: one Member, note: text")

        assertEquals(notChecked("Remind"), singularProofMessages(spec))
        assertEquals(listOf(stillInItsCondition), loopMessages(spec))
    }

    @Test
    fun `V12 - a test that counts for a record reached through the subject is refused`() {
        val guards = listOf("not exists OpenDelinquencyFlag for home", "not exists (OpenDelinquencyFlag where account == this.home)")

        for (guard in guards)
            assertEquals(notChecked("Remind"), everyMessage(flags("${openedPerReviewer(guard)}\n$readByAccount")), guard)
    }

    @Test
    fun `V12 - a test that counts every flag of the account through the relationship or the base shape is refused`() {
        val guards = listOf("not exists (delinquencyFlags)", "not exists (this.delinquencyFlags)", "not exists DelinquencyFlag for this")

        for (guard in guards)
            assertEquals(notChecked("Remind"), singularProofMessages(flags("${openedPerAccount(guard)}\n$readByAccount")), guard)
    }

    @Test
    fun `V12 - a flag whose account is left to its starting value is refused`() {
        val flagValues = "reviewer: owner, note: \"opened\""
        val spec = flags("${openedPerAccount(flagValues = flagValues)}\n$readByAccount", flagFields = "account: one Account? initially none, reviewer: one Member, note: text")

        assertEquals(notChecked("Remind"), singularProofMessages(spec))
        assertEquals(listOf(stillInItsCondition), loopMessages(spec))
    }

    @Test
    fun `V12 - a rule that creates a flag for this account in a for each block is refused`() {
        val opening = """
            rule OpenDelinquencyEpisode when (Delinquent where not exists OpenDelinquencyFlag for this) {
                for each notice in notices {
                    DelinquencyFlag from { account: this, reviewer: owner, note: notice.body }
                }
            }
        """.trimIndent()

        assertEquals(severalPerFiring("Remind"), singularProofMessages(flags("$opening\n$readByAccount")))
        assertEquals(listOf(stillInItsCondition), loopMessages(flags("$opening\n$readByAccount")))
    }

    @Test
    fun `V12 - a rule that creates two flags for this account is refused, whether or not the two are written alike`() {
        for (secondNote in listOf("opened again", "opened")) {
            val opening = """
                rule OpenDelinquencyEpisode when (Delinquent where not exists OpenDelinquencyFlag for this) {
                    DelinquencyFlag from { account: this, reviewer: owner, note: "opened" }
                    DelinquencyFlag from { account: this, reviewer: owner, note: "$secondNote" }
                }
            """.trimIndent()

            assertEquals(severalPerFiring("Remind"), singularProofMessages(flags("$opening\n$readByAccount")), secondNote)
        }
    }

    @Test
    fun `V12 - two rules that each open a flag for this account under their own test are accepted, and the read finds two flags`() {
        val spec = """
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
            shape Letter { body: text? }
            act Reminder { account: one Account }
            rule Remind when Reminder { Letter from { body: (OpenDelinquencyFlag for account)?.note } }
        """.trimIndent()

        // one report takes the account into both refinements, each rule reads its test before the other
        // has created its flag, and the account has two open flags (OQ258)
        assertEquals(emptyList(), everyMessage(spec))
        assertEquals(false, creatingRulesProvenApart(spec), "an Account with balance -5 is in both conditions")
        val exclusiveSpec = spec.replace("shape Owing = Account where balance < 10", "shape Owing = Account where balance >= 0 and balance < 10")
        assertEquals(true, creatingRulesProvenApart(exclusiveSpec), "no Account is below 0 and at or above 0")
        val exclusiveModel = Model(Parser.parse(exclusiveSpec))
        for (creatingRule in listOf("OpenDelinquencyEpisode", "OpenOwingEpisode")) {
            val besideRecordBalance = Validator(exclusiveModel).canCoFire(exclusiveModel.rules.getValue("RecordBalance"), exclusiveModel.rules.getValue(creatingRule))
            assertEquals(false, besideRecordBalance, "RecordBalance fires at the report's commit, before $creatingRule is chosen")
        }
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
    fun `V12 - two rules whose conditions never hold together are accepted, and a sibling that runs between them makes two flags in one order and one in the other`() {
        val spec = """
            act Account { balance: decimal }
            shape DelinquencyFlag { account: one Account, note: text }
            shape DelinquencyResolution { flag: one DelinquencyFlag?, resolvedOn: Date initially today }
            shape Delinquent = Account where balance < 0
            shape Cleared = Account where balance >= 0
            shape OpenDelinquencyFlag = DelinquencyFlag where not exists DelinquencyResolution for this
            rule Forgive when Delinquent { balance = 0 }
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

        // the account is created at -5: Forgive and OpenDelinquencyEpisode are both chosen at that commit. In
        // declaration order Forgive runs first, its commit takes the account into Cleared with no flag, and
        // OpenClearedEpisode opens one; OpenDelinquencyEpisode then runs without reading its test again and opens a
        // second. Reversed, OpenDelinquencyEpisode's flag keeps the account out of OpenClearedEpisode's condition (OQ258)
        assertEquals(emptyList(), everyMessage(spec))
        val model = Model(Parser.parse(spec))
        val provenApart = Validator(model).neverFireTogether(model.rules.getValue("OpenDelinquencyEpisode"), model.rules.getValue("OpenClearedEpisode"))
        assertEquals(true, provenApart, "the solver proves the two creating rules never fire for one record at one commit")
        val forgiveBesideOpening = Validator(model).canCoFire(model.rules.getValue("Forgive"), model.rules.getValue("OpenDelinquencyEpisode"))
        assertEquals(true, forgiveBesideOpening, "Forgive and OpenDelinquencyEpisode can both be chosen at one commit")
        val flagsByOrder = listOf(false, true).map { reversed ->
            val system = VelleSystem(Model(Parser.parse(spec)))
            if (reversed) system.firingOrder = { pending -> pending.reversed() }
            system.scope {
                assertIs<CommitResult.Accepted>(system.commit("Account", mapOf("balance" to BigDecimal(-5))))
                system.instancesOf("DelinquencyFlag").size
            }
        }
        assertEquals(listOf(2, 1), flagsByOrder)
    }

    @Test
    fun `the read written with latest is accepted beside the two rules, needs a second property since both flags share one commit's timestamp, and then finds one flag`() {
        fun spec(order: String) = """
            act Account { balance: decimal }
            act BalanceReport { account: one Account, reported: decimal }
            shape DelinquencyFlag { account: one Account, note: text, openedOn: timestamp on create }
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
            shape Letter { body: text? }
            act Reminder { account: one Account }
            rule Remind when Reminder { Letter from { body: latest(OpenDelinquencyFlag for account by $order)?.note } }
        """.trimIndent()

        // the read no longer claims one flag, so V12 has nothing to prove (OQ258)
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

    @Test
    fun `beside Forgive, two creating rules whose second condition Forgive's write cannot reach make one flag in either order`() {
        val spec = """
            act Account { balance: decimal }
            shape DelinquencyFlag { account: one Account, note: text }
            shape DelinquencyResolution { flag: one DelinquencyFlag?, resolvedOn: Date initially today }
            shape Delinquent = Account where balance < 0
            shape Flush = Account where balance >= 100
            shape OpenDelinquencyFlag = DelinquencyFlag where not exists DelinquencyResolution for this
            rule Forgive when Delinquent { balance = 0 }
            rule OpenDelinquencyEpisode when (Delinquent where not exists OpenDelinquencyFlag for this) {
                DelinquencyFlag from { account: this, note: "opened" }
            }
            rule OpenFlushEpisode when (Flush where not exists OpenDelinquencyFlag for this) {
                DelinquencyFlag from { account: this, note: "flush" }
            }
            shape Letter { body: text? }
            act Reminder { account: one Account }
            rule Remind when Reminder { Letter from { body: (OpenDelinquencyFlag for account)?.note } }
        """.trimIndent()

        // Forgive writes the balance both conditions read, but it writes 0, which never reaches 100 (OQ258 D2)
        assertEquals(emptyList(), everyMessage(spec))
        val flagsByOrder = listOf(false, true).map { reversed ->
            val system = VelleSystem(Model(Parser.parse(spec)))
            if (reversed) system.firingOrder = { pending -> pending.reversed() }
            system.scope {
                assertIs<CommitResult.Accepted>(system.commit("Account", mapOf("balance" to BigDecimal(-5))))
                system.instancesOf("DelinquencyFlag").size
            }
        }
        assertEquals(listOf(1, 1), flagsByOrder)
    }

    // ── a prohibition that says an account has at most one open flag (OQ258 D1, option D) ──

    private val atMostOneOpenFlag = "never (Account where count(OpenDelinquencyFlag where account == this) > 1)"

    /** The pair spec with `Owing` defined by [owing], and [atMostOneOpenFlag] after it. */
    private fun pairSpecLimited(owing: String) = """
        act Account { balance: decimal }
        act BalanceReport { account: one Account, reported: decimal }
        shape DelinquencyFlag { account: one Account, note: text }
        shape DelinquencyResolution { flag: one DelinquencyFlag?, resolvedOn: Date initially today }
        shape Delinquent = Account where balance < 0
        shape Owing = Account where $owing
        shape OpenDelinquencyFlag = DelinquencyFlag where not exists DelinquencyResolution for this
        rule RecordBalance when BalanceReport { account.balance = reported }
        rule OpenDelinquencyEpisode when (Delinquent where not exists OpenDelinquencyFlag for this) {
            DelinquencyFlag from { account: this, note: "opened" }
        }
        rule OpenOwingEpisode when (Owing where not exists OpenDelinquencyFlag for this) {
            DelinquencyFlag from { account: this, note: "owing" }
        }
        shape Letter { body: text? }
        act Reminder { account: one Account }
        rule Remind when Reminder { Letter from { body: (OpenDelinquencyFlag for account)?.note } }
    """.trimIndent() + "\n" + atMostOneOpenFlag

    /** The account's balance report from 20 to -5 under [spec]: its result and how many flags the store then holds. */
    private fun reportBelowZero(spec: String): Pair<CommitResult, Int> {
        val system = VelleSystem(Model(Parser.parse(spec)))
        return system.scope {
            val account = assertIs<CommitResult.Accepted>(system.commit("Account", mapOf("balance" to BigDecimal(20)))).id
            val report = system.commit("BalanceReport", mapOf("account" to account, "reported" to BigDecimal(-5)))
            report to system.instancesOf("DelinquencyFlag").size
        }
    }

    @Test
    fun `with a never limiting an account to one open flag, the pair spec is accepted, checked at the end of the transaction, and the balance report is refused naming it`() {
        val spec = pairSpecLimited("balance < 10")

        assertEquals(emptyList(), everyMessage(spec))
        val (report, flags) = reportBelowZero(spec)
        val refused = assertIs<CommitResult.Refused>(report)
        assertEquals("BalanceReport refused: Account#1 would be an Account where count(OpenDelinquencyFlag where account == this) > 1.",
            refused.reason.lines().first())
        assertEquals(0, flags)
    }

    @Test
    fun `with the same never, the exclusive spec is accepted and the balance report opens one flag`() {
        val spec = pairSpecLimited("balance >= 0 and balance < 10")

        assertEquals(emptyList(), everyMessage(spec))
        val (report, flags) = reportBelowZero(spec)
        assertIs<CommitResult.Accepted>(report)
        assertEquals(1, flags)
    }

    @Test
    fun `with the same never, the cleared spec is accepted, and an account at -5 is refused in one firing order and kept with one flag in the other`() {
        val spec = """
            act Account { balance: decimal }
            shape DelinquencyFlag { account: one Account, note: text }
            shape DelinquencyResolution { flag: one DelinquencyFlag?, resolvedOn: Date initially today }
            shape Delinquent = Account where balance < 0
            shape Cleared = Account where balance >= 0
            shape OpenDelinquencyFlag = DelinquencyFlag where not exists DelinquencyResolution for this
            rule Forgive when Delinquent { balance = 0 }
            rule OpenDelinquencyEpisode when (Delinquent where not exists OpenDelinquencyFlag for this) {
                DelinquencyFlag from { account: this, note: "opened" }
            }
            rule OpenClearedEpisode when (Cleared where not exists OpenDelinquencyFlag for this) {
                DelinquencyFlag from { account: this, note: "cleared" }
            }
            shape Letter { body: text? }
            act Reminder { account: one Account }
            rule Remind when Reminder { Letter from { body: (OpenDelinquencyFlag for account)?.note } }
        """.trimIndent() + "\n" + atMostOneOpenFlag

        assertEquals(emptyList(), everyMessage(spec))
        val outcomes = listOf(false, true).map { reversed ->
            val system = VelleSystem(Model(Parser.parse(spec)))
            if (reversed) system.firingOrder = { pending -> pending.reversed() }
            system.scope {
                val created = system.commit("Account", mapOf("balance" to BigDecimal(-5)))
                (created is CommitResult.Accepted) to system.instancesOf("DelinquencyFlag").size
            }
        }
        assertEquals(listOf(false to 0, true to 1), outcomes)
    }

    @Test
    fun `one creating rule behind after commit keeps the read without a never, and the never written beside it is refused by V29`() {
        val spec = """
            act Account { balance: decimal }
            shape DelinquencyFlag { account: one Account, note: text }
            shape DelinquencyResolution { flag: one DelinquencyFlag?, resolvedOn: Date initially today }
            shape Delinquent = Account where balance < 0
            shape OpenDelinquencyFlag = DelinquencyFlag where not exists DelinquencyResolution for this
            rule OpenDelinquencyEpisode when (Delinquent where not exists OpenDelinquencyFlag for this) after commit, Hourly {
                DelinquencyFlag from { account: this, note: "opened" }
            }
            shape Letter { body: text? }
            act Reminder { account: one Account }
            rule Remind when Reminder { Letter from { body: (OpenDelinquencyFlag for account)?.note } }
        """.trimIndent()

        assertEquals(emptyList(), everyMessage(spec))
        val messages = Validator.validate(spec + "\n" + atMostOneOpenFlag).map { diagnostic -> diagnostic.toString() }
        assertEquals(1, messages.size, messages.toString())
        // the solver cannot relate the count of open flags to the rule's own 'not exists' test
        assertTrue(messages.single().startsWith("[V29] rule 'OpenDelinquencyEpisode' creates a 'DelinquencyFlag' on Hourly with nobody asking"), messages.toString())
        assertTrue("does not work out the value of one of `count(OpenDelinquencyFlag where account == this)`, `exists OpenDelinquencyFlag for this`" in messages.single(), messages.toString())
    }

    @Test
    fun `V12 - one creating rule is accepted, and a sibling that takes the account out and back into its condition makes two flags in one order and one in the other`() {
        val spec = """
            act Account { balance: decimal, recharged: boolean initially false }
            shape DelinquencyFlag { account: one Account, note: text }
            shape DelinquencyResolution { flag: one DelinquencyFlag?, resolvedOn: Date initially today }
            shape Delinquent = Account where balance < 0
            shape Zeroed = Account where balance == 0
            shape OpenDelinquencyFlag = DelinquencyFlag where not exists DelinquencyResolution for this
            rule Forgive when Delinquent { balance = 0 }
            rule Recharge when (Zeroed where not recharged) {
                balance = -1
                recharged = true
            }
            rule OpenDelinquencyEpisode when (Delinquent where not exists OpenDelinquencyFlag for this) {
                DelinquencyFlag from { account: this, note: "opened" }
            }
            shape Letter { body: text? }
            act Reminder { account: one Account }
            rule Remind when Reminder { Letter from { body: (OpenDelinquencyFlag for account)?.note } }
        """.trimIndent()

        // the account is created at -5: Forgive and OpenDelinquencyEpisode are both chosen. In declaration order
        // Forgive sets 0, Recharge sets -1, the account enters OpenDelinquencyEpisode's condition again at that commit
        // and a flag is opened; the firing chosen first then runs on its earlier test and opens a second (OQ258)
        assertEquals(emptyList(), everyMessage(spec))
        val flagsByOrder = listOf(false, true).map { reversed ->
            val system = VelleSystem(Model(Parser.parse(spec)))
            if (reversed) system.firingOrder = { pending -> pending.reversed() }
            system.scope {
                assertIs<CommitResult.Accepted>(system.commit("Account", mapOf("balance" to BigDecimal(-5))))
                system.instancesOf("DelinquencyFlag").size
            }
        }
        assertEquals(listOf(2, 1), flagsByOrder)

        // with the prohibition, the account is refused in declaration order and kept with one flag in the other
        val limited = spec + "\n" + atMostOneOpenFlag
        assertEquals(emptyList(), everyMessage(limited))
        val keptByOrder = listOf(false, true).map { reversed ->
            val system = VelleSystem(Model(Parser.parse(limited)))
            if (reversed) system.firingOrder = { pending -> pending.reversed() }
            system.scope { system.commit("Account", mapOf("balance" to BigDecimal(-5))) is CommitResult.Accepted }
        }
        assertEquals(listOf(false, true), keptByOrder)
    }

    @Test
    fun `membership and survey file 43 still validate with a never limiting each member to one open flag`() {
        val membership = java.io.File("../examples/membership/membership.velle").readText() +
            "\nnever (Member where count(OpenDelinquencyFlag where member == this) > 1)\n"
        val survey43 = java.io.File("../working-docs/examples/survey/43-advisory-names-oq-tag-accepted.velle").readText() +
            "\nnever (Member where count(OpenFlag where member == this) > 1)\n"

        assertEquals(emptyList(), everyMessage(membership))
        assertEquals(emptyList(), everyMessage(survey43))
    }

    @Test
    fun `in membership, no rule that can be chosen with OpenDelinquencyEpisode writes a field its condition reads, and CloseDelinquencyEpisode creates the resolution its test consults`() {
        val model = Model(Parser.parse(java.io.File("../examples/membership/membership.velle").readText()))
        val validator = Validator(model)
        val opening = model.rules.getValue("OpenDelinquencyEpisode")
        val condition = opening.condition as RefName
        val conditionReads = ReadSummary().also { reads ->
            reads.absorb(model.predicateSummary(condition.name))
            condition.where?.let { where -> model.collectExpr(where, condition.name, reads) }
        }
        val fieldsRead = conditionReads.fields + conditionReads.collFields
        val chosenWithIt = model.rules.values.filter { rule ->
            rule !== opening && rule.preposition != "after" && validator.canCoFire(rule, opening)
        }

        // the walk of OQ258 D1 option B looks at these rules: none writes the balance or a flag's member, and one
        // creates a DelinquencyResolution, which the 'not exists' test reads
        assertEquals(emptyList(), chosenWithIt.filter { rule -> validator.ruleEffects(rule).assignedFields.any { field -> field in fieldsRead } }.map { rule -> rule.name })
        assertEquals(listOf("CloseDelinquencyEpisode"), chosenWithIt.filter { rule -> "DelinquencyResolution" in validator.ruleEffects(rule).createdShapes }.map { rule -> rule.name })
        // it fires for a member leaving Delinquent, and the solver proves it never fires for the member OpenDelinquencyEpisode fires for
        assertEquals(true, validator.neverFireTogether(model.rules.getValue("CloseDelinquencyEpisode"), opening))
    }
}
