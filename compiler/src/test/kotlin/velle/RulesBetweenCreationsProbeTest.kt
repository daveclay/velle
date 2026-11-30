package velle

import velle.solver.Satisfiability
import velle.solver.Solver
import velle.translation.BodyTranslation
import velle.translation.RecordTerm
import velle.translation.TranslatedBody
import velle.validation.affects
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * What the solver answers today when asked the question the check of QUESTIONS.md OQ276 needs of a rule that can run
 * between a creating rule being chosen and running: the rule fired, an account was outside the creating rule's
 * condition before the body, and the body committed; can the account be in that condition afterwards? Each test is
 * one kind of body, asked through the translation of a body that V2 and V10 already use, with no change to it.
 */
class RulesBetweenCreationsProbeTest {

    /** What the solver said of one rule's body and one creating rule's condition. */
    private enum class Entry {
        /** No account the body leaves in the condition was outside it before. */
        PROVEN_IT_CANNOT,

        /** The solver has an example, and every value in it is one the translation works out. */
        AN_EXAMPLE,

        /** The solver has an example only through a value the translation does not work out. */
        ONLY_THROUGH_AN_UNKNOWN,

        COULD_NOT_TELL,
    }

    private val flagShapes = """
        shape DelinquencyFlag { account: one Account, note: text }
        shape DelinquencyResolution { flag: one DelinquencyFlag?, resolvedOn: Date initially today }
        shape Delinquent = Account where balance < 0
        shape OpenDelinquencyFlag = DelinquencyFlag where not exists DelinquencyResolution for this
        rule OpenDelinquencyEpisode when (Delinquent where not exists OpenDelinquencyFlag for this) {
            DelinquencyFlag from { account: this, note: "opened" }
        }
    """.trimIndent()

    private val plainAccount = "act Account { balance: decimal }"

    /**
     * Whether [ruleName]'s body can take an account into the condition of [creatingRuleName]. The account is the
     * rule's own record, or the record [pathToAccount] reaches from it.
     */
    private fun entryInto(spec: String, ruleName: String, creatingRuleName: String, pathToAccount: String? = null): Entry {
        val model = Model(Parser.parse(spec))
        val rule = model.rules.getValue(ruleName)
        val creatingCondition = model.rules.getValue(creatingRuleName).condition
        val base = model.basesOfExpr(rule.condition).single()
        return Solver.forOneQuestion().use { solver ->
            val body = BodyTranslation(model, solver.formulas).of(rule, base, scopeOf(model, rule, base))
            val account = accountOf(body, pathToAccount)
            val booleans = solver.formulas.booleanFormulaManager
            val entered = listOf(
                body.before.membership(body.subject, rule.condition),
                account.present,
                booleans.not(body.before.membership(account, creatingCondition)),
                body.after.membership(account, creatingCondition),
                booleans.not(body.subjectDeleted),
            ) + body.succeeded
            val asked = solver.ask(entered + body.facts, emptyMap())
            entryFrom(asked.satisfiability, body)
        }
    }

    private fun scopeOf(model: Model, rule: RuleDecl, base: String): String {
        val condition = rule.condition
        val named = condition is RefName && (condition.name in model.shapes || condition.name in model.refinements)
        return if (named) (condition as RefName).name else base
    }

    private fun accountOf(body: TranslatedBody, pathToAccount: String?): RecordTerm {
        if (pathToAccount == null) return body.subject
        return body.before.translate(Parser.parsePredicate(pathToAccount), body.subjectPlace) as RecordTerm
    }

    private fun entryFrom(satisfiability: Satisfiability, body: TranslatedBody): Entry = when (satisfiability) {
        Satisfiability.NeverHolds -> Entry.PROVEN_IT_CANNOT
        Satisfiability.CouldNotTell -> Entry.COULD_NOT_TELL
        is Satisfiability.CanHold -> if (body.unknownsMet.isEmpty()) Entry.AN_EXAMPLE else Entry.ONLY_THROUGH_AN_UNKNOWN
    }

    /** What the translation did not work out in [ruleName]'s body read against [creatingRuleName]'s condition. */
    private fun unknownsMet(spec: String, ruleName: String, creatingRuleName: String, pathToAccount: String? = null): List<String> {
        val model = Model(Parser.parse(spec))
        val rule = model.rules.getValue(ruleName)
        val creatingCondition = model.rules.getValue(creatingRuleName).condition
        val base = model.basesOfExpr(rule.condition).single()
        return Solver.forOneQuestion().use { solver ->
            val body = BodyTranslation(model, solver.formulas).of(rule, base, scopeOf(model, rule, base))
            val account = accountOf(body, pathToAccount)
            body.before.membership(account, creatingCondition)
            body.after.membership(account, creatingCondition)
            body.unknownsMet.map { unknown -> "${unknown.reason}: ${unknown.expression}" }
        }
    }

    // ── 1. a write to the rule's own record ──

    private fun twoCreatingRules(secondShape: String, secondRule: String) = """
        $plainAccount
        $flagShapes
        $secondShape
        rule Forgive when Delinquent { balance = 0 }
        $secondRule
    """.trimIndent()

    private val clearedSpec = twoCreatingRules(
        "shape Cleared = Account where balance >= 0",
        "rule OpenClearedEpisode when (Cleared where not exists OpenDelinquencyFlag for this) { DelinquencyFlag from { account: this, note: \"cleared\" } }",
    )

    private val flushSpec = twoCreatingRules(
        "shape Flush = Account where balance >= 100",
        "rule OpenFlushEpisode when (Flush where not exists OpenDelinquencyFlag for this) { DelinquencyFlag from { account: this, note: \"flush\" } }",
    )

    @Test
    fun `asked of the cleared spec, Forgive's write to its own account takes it into OpenClearedEpisode's condition`() {
        assertEquals(Entry.ONLY_THROUGH_AN_UNKNOWN, entryInto(clearedSpec, "Forgive", "OpenClearedEpisode"))
        assertEquals(listOf("EXISTS: exists OpenDelinquencyFlag for this"), unknownsMet(clearedSpec, "Forgive", "OpenClearedEpisode"))
    }

    @Test
    fun `asked of the flush spec, Forgive's write of 0 is proven not to take an account into OpenFlushEpisode's condition`() {
        assertEquals(Entry.PROVEN_IT_CANNOT, entryInto(flushSpec, "Forgive", "OpenFlushEpisode"))
    }

    // ── 2. a write through a reference ──

    private val reportSpec = """
        $plainAccount
        act BalanceReport { account: one Account, reported: decimal }
        act SmallCredit { account: one Account }
        $flagShapes
        rule RecordBalance when BalanceReport { account.balance = reported }
        rule CreditAccount when SmallCredit { account.balance = 5 }
    """.trimIndent()

    @Test
    fun `a write through a reference is followed - a reported balance can take the account into the condition, and a balance of 5 is proven not to`() {
        assertEquals(Entry.ONLY_THROUGH_AN_UNKNOWN, entryInto(reportSpec, "RecordBalance", "OpenDelinquencyEpisode", pathToAccount = "account"))
        assertEquals(Entry.PROVEN_IT_CANNOT, entryInto(reportSpec, "CreditAccount", "OpenDelinquencyEpisode", pathToAccount = "account"))
    }

    // ── 3. a record created or deleted that the creating rule's test consults ──

    private val reviewSpec = """
        $plainAccount
        act FlagReview { flag: one DelinquencyFlag }
        act FlagRemoval { flag: one DelinquencyFlag }
        act Note { account: one Account }
        shape Remark { account: one Account }
        $flagShapes
        rule ResolveReviewed when FlagReview { DelinquencyResolution from { flag: flag } }
        rule RemoveFlag when FlagRemoval { delete flag }
        rule Remark when Note { Remark from { account: account } }
    """.trimIndent()

    @Test
    fun `a resolution created for a flag can take the flag's account into the condition`() {
        assertEquals(Entry.ONLY_THROUGH_AN_UNKNOWN, entryInto(reviewSpec, "ResolveReviewed", "OpenDelinquencyEpisode", pathToAccount = "flag.account"))
    }

    @Test
    fun `a deleted flag can take the flag's account into the condition`() {
        assertEquals(Entry.ONLY_THROUGH_AN_UNKNOWN, entryInto(reviewSpec, "RemoveFlag", "OpenDelinquencyEpisode", pathToAccount = "flag.account"))
    }

    @Test
    fun `a record created that the test does not consult is proven not to take the account into the condition`() {
        assertEquals(Entry.PROVEN_IT_CANNOT, entryInto(reviewSpec, "Remark", "OpenDelinquencyEpisode", pathToAccount = "account"))
    }

    // ── 4. a chain: the account leaves the condition through one rule and comes back through the next ──

    private val rechargeSpec = """
        act Account { balance: decimal, recharged: boolean initially false }
        $flagShapes
        shape Zeroed = Account where balance == 0
        rule Forgive when Delinquent { balance = 0 }
        rule Recharge when (Zeroed where not recharged) {
            balance = -1
            recharged = true
        }
    """.trimIndent()

    @Test
    fun `asked rule by rule, the recharge spec's chain is found at Recharge, which a commit of Forgive sets off`() {
        assertEquals(Entry.PROVEN_IT_CANNOT, entryInto(rechargeSpec, "Forgive", "OpenDelinquencyEpisode"))
        assertEquals(Entry.ONLY_THROUGH_AN_UNKNOWN, entryInto(rechargeSpec, "Recharge", "OpenDelinquencyEpisode"))

        val model = Model(Parser.parse(rechargeSpec))
        val validator = Validator(model)
        val commitsOfForgive = validator.possibleCommits.filter { commit -> commit.byRule === model.rules.getValue("Forgive") }
        val setsOffRecharge = commitsOfForgive.any { commit -> validator.affects(commit, model.rules.getValue("Recharge")) }
        assertEquals(true, setsOffRecharge)
    }

    // ── 5. a write inside a `for each` ──

    private val sweepSpec = """
        $plainAccount
        act Sweep { account: one Account }
        $flagShapes
        rule CreditEveryDebtor when Sweep {
            for each debtor in (Account where balance < 0) {
                debtor.balance = 5
            }
        }
    """.trimIndent()

    @Test
    fun `a write inside a for each is not followed - a balance of 5 written there is not proven to keep the account out`() {
        assertEquals(Entry.ONLY_THROUGH_AN_UNKNOWN, entryInto(sweepSpec, "CreditEveryDebtor", "OpenDelinquencyEpisode", pathToAccount = "account"))
        val notWorkedOut = unknownsMet(sweepSpec, "CreditEveryDebtor", "OpenDelinquencyEpisode", pathToAccount = "account")
        assertEquals(true, notWorkedOut.any { unknown -> unknown.startsWith("LOOP") }, notWorkedOut.toString())
    }
}
