package conditionsolver.tableau

import conditionsolver.conditions.Conditions
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import velle.Model
import velle.Parser

/**
 * The default of the body questions: the prohibitions that hold at the moment the rule fires ([AssumedProhibitions.AtTheRulesMoment]), where `CheckByMoment` chooses the
 * moment. The prohibitions constrain only the state before the body.
 */
class MomentOfRuleTest {
    // These tests port the tableau's own questions from Velle, so the helper runs without the witness search (`witness = null`). The tests of the search are in BodyQuestionsWitnessTest.
    private fun questions(spec: String): Pair<Model, BodyQuestions> {
        val model = Model(Parser.parse(spec.trimIndent()))
        return model to BodyQuestions(Conditions(model, readHeld = true), witness = null)
    }

    private fun accounts(rule: String) = """
        shape Account {
            balance: decimal
            limit: decimal
            paused: boolean
        }
        never (Account where balance < -50)
        never (Account where limit < 0)
        shape Overdrawn = Account where balance < 0 and not paused
        shape Broke = Account where balance < -150
        shape Limited = Account where balance < 0 and limit < 0
        rule Watch when Broke on Daily {
            paused = true
        }
        $rule
    """

    private val topUpBody = "{ balance = balance + 50 }"
    private val drainBody = "{ balance = balance - 100 }"

    private fun guard(rule: String, assumed: AssumedProhibitions? = null): GuardAnswer {
        val (_, q) = questions(accounts(rule))
        val name = Regex("rule (\\w+)").find(rule)!!.groupValues[1]
        return if (assumed == null) q.guardOf(name) else q.guardOf(name, assumed)
    }

    private fun take(rule: String, assumed: AssumedProhibitions? = null): TakingInAnswer {
        val (model, q) = questions(accounts(rule))
        val name = Regex("rule (\\w+)").find(rule)!!.groupValues[1]
        val entered = model.rules.getValue("Watch").condition
        return if (assumed == null) q.takesOwnRecordInto(name, entered) else q.takesOwnRecordInto(name, entered, assumed = assumed)
    }

    private fun create(rule: String, assumed: AssumedProhibitions? = null): CreatingInAnswer {
        val (model, q) = questions(accounts(rule))
        val name = Regex("rule (\\w+)").find(rule)!!.groupValues[1]
        val entered = model.rules.getValue("Watch").condition
        return if (assumed == null) q.createsInto(name, entered) else q.createsInto(name, entered, assumed)
    }

    @Test
    fun `1 a scheduled rule is guarded by default and not guarded when no prohibition is assumed`() {
        val rule = "rule TopUp when Overdrawn on Daily $topUpBody"
        assertEquals(GuardAnswer.Guarded, guard(rule))
        assertIs<GuardAnswer.NotGuarded>(guard(rule, AssumedProhibitions.None))
    }

    @Test
    fun `2 a rule behind after commit is guarded by default and not guarded when no prohibition is assumed`() {
        val rule = "rule TopUp when Overdrawn after commit $topUpBody"
        assertEquals(GuardAnswer.Guarded, guard(rule))
        assertIs<GuardAnswer.NotGuarded>(guard(rule, AssumedProhibitions.None))
    }

    @Test
    fun `3 a rule on a commit does not assume a prohibition that a rule can move`() {
        // The rule TopUp writes balance, so the prohibition on balance may be broken between two commits.
        val rule = "rule TopUp when Overdrawn $topUpBody"
        assertIs<GuardAnswer.NotGuarded>(guard(rule))
    }

    @Test
    fun `4 a rule on a commit assumes a prohibition that no rule can move`() {
        // No rule writes limit, so the prohibition on limit holds between two commits, and the condition of the rule cannot hold.
        val rule = "rule TopUp when Limited $topUpBody"
        assertEquals(GuardAnswer.Guarded, guard(rule))
        assertIs<GuardAnswer.NotGuarded>(guard(rule, AssumedProhibitions.None))
    }

    @Test
    fun `5 a rule with a commit and a schedule takes the weaker moment`() {
        val rule = "rule TopUp when Overdrawn on commit, Daily $topUpBody"
        assertIs<GuardAnswer.NotGuarded>(guard(rule))
    }

    @Test
    fun `6 takesOwnRecordInto uses the moment by default`() {
        // The body takes 100 off the balance, and only a balance below -50 before the body ends below -150. The prohibition forbids such a balance at rest.
        val scheduled = "rule Drain when Overdrawn on Daily $drainBody"
        assertEquals(TakingInAnswer.ProvenCannot, take(scheduled))
        assertIs<TakingInAnswer.CanTakeIn>(take(scheduled, AssumedProhibitions.None))
        // On a commit, a rule can move the balance, so the prohibition is not assumed.
        assertIs<TakingInAnswer.CanTakeIn>(take("rule Drain when Overdrawn $drainBody"))
    }

    @Test
    fun `7 createsInto uses the moment by default`() {
        val scheduled = "rule Spawn when Overdrawn on Daily { Account from { balance: balance - 100, limit: limit, paused: false } }"
        assertEquals(CreatingInAnswer.ProvenCannot, create(scheduled))
        assertIs<CreatingInAnswer.CanCreateInto>(create(scheduled, AssumedProhibitions.None))
    }

    @Test
    fun `8 a prohibition does not constrain the state after the body or a created record`() {
        // The body sets the balance to -200, which the prohibition forbids, and the guard question still finds that the record stays in the condition.
        assertIs<GuardAnswer.NotGuarded>(guard("rule Sink when Overdrawn on Daily { balance = -200 }"))
        // The body creates a record with a balance of -200, which the prohibition forbids, and the question still finds that the created record is in the condition.
        assertIs<CreatingInAnswer.CanCreateInto>(create("rule Spawn when Overdrawn on Daily { Account from { balance: -200, limit: 1, paused: false } }"))
    }
}
