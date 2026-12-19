package conditionsolver.tableau

import conditionsolver.conditions.Conditions
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import velle.Model
import velle.Parser

/** The verdict of each refinement and each rule is asked at the moment where the condition is used. */
class CheckByMomentTest {
    private fun checker(spec: String, override: ProhibitionUse? = null) = CheckByMoment(Conditions(Model(Parser.parse(spec.trimIndent()))), override)

    private val chase = """
        act Account {
            balance: decimal
            locked: boolean initially false
        }
        shape Notice {
            account: one Account
            sentOn: Date
        }
        never (Account where balance < 0 and not locked)
        shape Overdrawn = Account where balance < 0
        shape OverdrawnOpen = Overdrawn where not locked
        rule FreezeOverdrawn when OverdrawnOpen {
            locked = true
        }
        rule ChaseOverdrawn when (OverdrawnOpen where not exists Notice for this) on Daily {
            Notice from { account: this, sentOn: today }
        }
    """

    private fun item(items: List<CheckedItem>, name: String) = items.single { it.name == name }

    @Test
    fun `a refinement that a never forbids is possible, because the definition is asked without prohibitions`() {
        val c = checker(chase)
        assertIs<Verdict.Possible>(item(c.refinements(), "OverdrawnOpen").reported!!.verdict)
        assertEquals(Moment.DEFINITION, item(c.refinements(), "OverdrawnOpen").reported!!.moment)
    }

    @Test
    fun `a repair rule on commit is possible, because a commit inside a transaction may break the never`() {
        val rule = item(checker(chase).rules(), "FreezeOverdrawn")
        assertIs<Verdict.Possible>(rule.reported!!.verdict)
        assertEquals(ProhibitionUse.BETWEEN_COMMITS, rule.reported!!.use)
        assertNull(rule.neverAtTick)
    }

    @Test
    fun `a rule on a schedule whose condition the never forbids never fires at the tick, and the finding names the never`() {
        val rule = item(checker(chase).rules(), "ChaseOverdrawn")
        assertIs<Verdict.Contradictory>(rule.reported!!.verdict)
        assertEquals(Moment.TICK, rule.reported!!.moment)
        assertNotNull(rule.neverAtTick)
        assertTrue(rule.scheduleOnly)
        assertEquals(1, rule.tickProhibitions.size, rule.tickProhibitions.toString())
        assertTrue(rule.tickProhibitions.single().startsWith("prohibition 1: never"), rule.tickProhibitions.toString())
    }

    @Test
    fun `a refinement that is the whole of a never gives no complaint`() {
        val c = checker(
            """
            act Referral { patient: text
                           referrer: text }
            shape SelfReferral = Referral where patient == referrer
            never SelfReferral
            """,
        )
        assertIs<Verdict.Possible>(item(c.refinements(), "SelfReferral").reported!!.verdict)
    }

    @Test
    fun `a rule on commit and on a schedule is reported at the weaker moment, and the finding says the schedule alone never fires`() {
        val rule = item(checker(chase.replace("on Daily", "on commit, Daily")).rules(), "ChaseOverdrawn")
        assertIs<Verdict.Possible>(rule.reported!!.verdict)
        assertEquals(Moment.COMMIT, rule.reported!!.moment)
        assertIs<Verdict.Contradictory>(rule.neverAtTick!!.verdict)
        assertTrue(!rule.scheduleOnly)
    }

    @Test
    fun `a rule behind after commit is asked about a settled state`() {
        val rule = item(checker(chase.replace("on Daily", "after commit")).rules(), "ChaseOverdrawn")
        assertIs<Verdict.Contradictory>(rule.reported!!.verdict)
        assertEquals(Moment.AFTER_COMMIT, rule.reported!!.moment)
        assertNull(rule.neverAtTick)
    }

    @Test
    fun `the override asks every question with the chosen setting and adds no tick finding`() {
        val all = checker(chase, ProhibitionUse.ALL)
        assertIs<Verdict.Contradictory>(item(all.refinements(), "OverdrawnOpen").reported!!.verdict)
        assertIs<Verdict.Contradictory>(item(all.rules(), "FreezeOverdrawn").reported!!.verdict)
        assertNull(item(all.rules(), "ChaseOverdrawn").neverAtTick)
        val off = checker(chase, ProhibitionUse.OFF)
        assertIs<Verdict.Possible>(item(off.rules(), "ChaseOverdrawn").reported!!.verdict)
        assertEquals(ProhibitionUse.OFF, item(off.rules(), "ChaseOverdrawn").reported!!.use)
    }
}
