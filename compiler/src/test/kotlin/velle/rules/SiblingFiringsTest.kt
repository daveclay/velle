package velle.rules

import velle.*
import velle.validation.canCoFire
import velle.validation.neverFireTogether
import velle.validation.ruleEffects
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * The firings one commit sets off are chosen from that commit's change before any of them runs, and each runs
 * without its condition being read again (`CommitProcessor.apply`, evaluation.md step 5). So a firing's body can
 * run when an earlier firing of the same commit has made its condition false, and a question to the solver about
 * one rule's body that takes its condition as holding is answered only for a firing without a request, whose
 * condition is read again under its transaction's locks. These tests pin what rules that each create a record
 * under a "none exists yet" test do inside one commit, and what the solver and the co-firing check say of them
 * (QUESTIONS.md OQ275; checks.md V38). Whether a read of one record is accepted does not depend on any of it (checks.md V12).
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
    fun `asked of the solver, each of two rules that open a flag for one account keeps it to one flag only when its condition is known to hold`() {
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
                // the count of open flags and the rule's `exists` test are read from one count. A firing without a request
                // reads its condition again, so there is no open flag before it and one after. A firing inside a commit's
                // transaction runs after its sibling, which may already have opened one: the example is an account with
                // one open flag, which the firing gives a second.
                when (moment) {
                    velle.translation.FiringMoment.NO_CALLER -> assertEquals(velle.translation.ConditionAnswer.Proven, answer, "$ruleName $moment")
                    velle.translation.FiringMoment.ANY -> assertIs<velle.translation.ConditionAnswer.ShownWrong>(answer, "$ruleName $moment")
                }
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

    // ── what the solver and the co-firing check say of rules that each create a flag (checks.md V38) ──

    private val flagShapes = """
        shape DelinquencyFlag { account: one Account, note: text }
        shape DelinquencyResolution { flag: one DelinquencyFlag?, resolvedOn: Date initially today }
        shape Delinquent = Account where balance < 0
        shape OpenDelinquencyFlag = DelinquencyFlag where not exists DelinquencyResolution for this
        rule OpenDelinquencyEpisode when (Delinquent where not exists OpenDelinquencyFlag for this) {
            DelinquencyFlag from { account: this, note: "opened" }
        }
    """.trimIndent()

    /** A second creating rule over the accounts in [owing], and a balance report that sets a balance. */
    private fun pairSpec(owing: String) = """
        act Account { balance: decimal }
        act BalanceReport { account: one Account, reported: decimal }
        shape Owing = Account where $owing
        rule RecordBalance when BalanceReport { account.balance = reported }
        rule OpenOwingEpisode when (Owing where not exists OpenDelinquencyFlag for this) {
            DelinquencyFlag from { account: this, note: "owing" }
        }
    """.trimIndent() + "\n" + flagShapes

    /** A second creating rule over [secondShape], an account with [secondCondition], beside `Forgive`, which sets a negative balance to 0. */
    private fun forgivenSpec(secondShape: String, secondCondition: String) = """
        act Account { balance: decimal }
        shape $secondShape = Account where $secondCondition
        rule Forgive when Delinquent { balance = 0 }
        rule Open${secondShape}Episode when ($secondShape where not exists OpenDelinquencyFlag for this) {
            DelinquencyFlag from { account: this, note: "second" }
        }
    """.trimIndent() + "\n" + flagShapes

    private fun flagsByFiringOrder(spec: String): List<Int> = listOf(false, true).map { reversed ->
        val system = VelleSystem(Model(Parser.parse(spec)))
        if (reversed) system.firingOrder = { pending -> pending.reversed() }
        system.scope {
            assertIs<CommitResult.Accepted>(system.commit("Account", mapOf("balance" to java.math.BigDecimal(-5))))
            system.instancesOf("DelinquencyFlag").size
        }
    }

    @Test
    fun `the solver does not prove two creating rules apart when an account can be in both conditions, proves them apart when none can, and RecordBalance is chosen with neither`() {
        fun provenApart(spec: String): Boolean {
            val model = Model(Parser.parse(spec))
            return Validator(model).neverFireTogether(model.rules.getValue("OpenDelinquencyEpisode"), model.rules.getValue("OpenOwingEpisode"))
        }
        assertEquals(false, provenApart(pairSpec("balance < 10")), "an Account with balance -5 is in both conditions")
        val exclusiveSpec = pairSpec("balance >= 0 and balance < 10")
        assertEquals(true, provenApart(exclusiveSpec), "no Account is below 0 and at or above 0")
        val exclusiveModel = Model(Parser.parse(exclusiveSpec))
        for (creatingRule in listOf("OpenDelinquencyEpisode", "OpenOwingEpisode")) {
            val besideRecordBalance = Validator(exclusiveModel).canCoFire(exclusiveModel.rules.getValue("RecordBalance"), exclusiveModel.rules.getValue(creatingRule))
            assertEquals(false, besideRecordBalance, "RecordBalance fires at the report's commit, before $creatingRule is chosen")
        }
    }

    @Test
    fun `two creating rules the solver proves apart make two flags in one order when Forgive, chosen with the first, takes the account into the second's condition`() {
        val clearedSpec = forgivenSpec("Cleared", "balance >= 0")
        val model = Model(Parser.parse(clearedSpec))
        val provenApart = Validator(model).neverFireTogether(model.rules.getValue("OpenDelinquencyEpisode"), model.rules.getValue("OpenClearedEpisode"))
        assertEquals(true, provenApart, "the solver proves the two creating rules never fire for one record at one commit")
        val forgiveBesideOpening = Validator(model).canCoFire(model.rules.getValue("Forgive"), model.rules.getValue("OpenDelinquencyEpisode"))
        assertEquals(true, forgiveBesideOpening, "Forgive and OpenDelinquencyEpisode can both be chosen at one commit")
        // in declaration order Forgive runs first, OpenClearedEpisode opens a flag, and OpenDelinquencyEpisode
        // then runs without reading its test again and opens a second
        assertEquals(listOf(2, 1), flagsByFiringOrder(clearedSpec))
    }

    @Test
    fun `beside Forgive, two creating rules whose second condition Forgive's write cannot reach make one flag in either order`() {
        // Forgive writes the balance both conditions read, but it writes 0, which never reaches 100
        assertEquals(listOf(1, 1), flagsByFiringOrder(forgivenSpec("Flush", "balance >= 100")))
    }

    // ── a creating rule behind the commit reads its test again before its body ──

    /** Two creating rules over one account at -5, each written with the words of [delinquentMoment] and [owingMoment] after its condition. */
    private fun twoCreatingRulesAt(delinquentMoment: String, owingMoment: String) = """
        act Account { balance: decimal }
        shape DelinquencyFlag { account: one Account, note: text }
        shape DelinquencyResolution { flag: one DelinquencyFlag?, resolvedOn: Date initially today }
        shape Delinquent = Account where balance < 0
        shape Owing = Account where balance < 10
        shape OpenDelinquencyFlag = DelinquencyFlag where not exists DelinquencyResolution for this
        rule OpenDelinquencyEpisode when (Delinquent where not exists OpenDelinquencyFlag for this) $delinquentMoment {
            DelinquencyFlag from { account: this, note: "opened" }
        }
        rule OpenOwingEpisode when (Owing where not exists OpenDelinquencyFlag for this) $owingMoment {
            DelinquencyFlag from { account: this, note: "owing" }
        }
    """.trimIndent()

    @Test
    fun `two creating rules both behind the commit make one flag in either order, since the second reads its test again`() {
        assertEquals(listOf(1, 1), flagsByFiringOrder(twoCreatingRulesAt("after commit, Hourly", "after commit, Hourly")))
    }

    @Test
    fun `a creating rule inside the commit beside one behind it makes one flag in either order`() {
        assertEquals(listOf(1, 1), flagsByFiringOrder(twoCreatingRulesAt("", "after commit, Hourly")))
        assertEquals(listOf(1, 1), flagsByFiringOrder(twoCreatingRulesAt("after commit, Hourly", "")))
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

        assertEquals(emptyList(), chosenWithIt.filter { rule -> validator.ruleEffects(rule).assignedFields.any { field -> field in fieldsRead } }.map { rule -> rule.name })
        assertEquals(listOf("CloseDelinquencyEpisode"), chosenWithIt.filter { rule -> "DelinquencyResolution" in validator.ruleEffects(rule).createdShapes }.map { rule -> rule.name })
        // it fires for a member leaving Delinquent, and the solver proves it never fires for the member OpenDelinquencyEpisode fires for
        assertEquals(true, validator.neverFireTogether(model.rules.getValue("CloseDelinquencyEpisode"), opening))
    }
}
