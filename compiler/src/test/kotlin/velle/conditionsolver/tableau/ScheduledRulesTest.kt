package velle.conditionsolver.tableau

import org.junit.jupiter.api.Tag
import velle.conditionsolver.conditions.Conditions
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import velle.Model
import velle.Parser

/**
 * A rule that names a schedule is held to the strict test: one firing that can end its transaction in a forbidden state makes the rule an error.
 * Every error here must also be confirmed by the concrete run of the whole transaction, which does not use the tableau.
 */
class ScheduledRulesTest {
    private fun findings(spec: String): List<RefusalFinding> {
        val found = Refusals(Conditions(Model(Parser.parse(spec.trimIndent())), readHeld = true)).run("test").findings
        for (finding in found) {
            for (check in listOfNotNull(finding.witnessCheck, finding.complementCheck, finding.runCheck)) {
                assertTrue(check.disagreements.isEmpty(), "${finding.rule} against ${finding.constraint}: ${check.disagreements}")
            }
        }
        return found
    }

    private fun only(spec: String, rule: String, kind: RefusalKind): RefusalFinding {
        val all = findings(spec).filter { it.rule == rule }
        assertEquals(1, all.size, all.toString())
        assertEquals(kind, all.single().kind, all.single().toString())
        return all.single()
    }

    // ── One path: no consequence touches the constraint ──

    @Test
    fun `a scheduled firing that can end in a forbidden state is an error, and the concrete run confirms the example`() {
        val finding = only(
            """
            shape Account { balance: integer
                            active: boolean }
            shape Billable = Account where active
            never (Account where balance < 0)
            rule Fee when Billable on Nightly { balance = balance - 10 }
            """,
            "Fee", RefusalKind.SCHEDULED_ERROR,
        )
        assertEquals(CheckOutcome.Status.AGREED, finding.runCheck?.status, finding.runCheck?.let { "${it.disagreements} ${it.unchecked}" })
        assertNotNull(finding.runReport)
        assertTrue("Fee for #0" in finding.runReport!!, finding.runReport)
        assertTrue("broken constraints:" in finding.runReport!!, finding.runReport)
    }

    @Test
    fun `the same rule without a schedule keeps the normal test and is only refused at the end for some inputs`() {
        only(
            """
            shape Account { balance: integer
                            active: boolean }
            shape Billable = Account where active
            never (Account where balance < 0)
            rule Fee when Billable { balance = balance - 10 }
            """,
            "Fee", RefusalKind.REFUSED_AT_END,
        )
    }

    @Test
    fun `a schedule with after commit is held to the strict test too`() {
        only(
            """
            shape Account { balance: integer
                            active: boolean }
            shape Billable = Account where active
            never (Account where balance < 0)
            rule Fee when Billable after commit, Nightly { balance = balance - 10 }
            """,
            "Fee", RefusalKind.SCHEDULED_ERROR,
        )
    }

    @Test
    fun `a scheduled rule whose write stays inside the constraint is safe`() {
        only(
            """
            shape Account { balance: integer
                            active: boolean }
            shape Billable = Account where active
            never (Account where balance < 0)
            rule Credit when Billable on Nightly { balance = balance + 10 }
            """,
            "Credit", RefusalKind.SAFE,
        )
    }

    // ── One level of consequences ──

    private val flagging = """
        shape Account { balance: integer
                        active: boolean
                        flagged: boolean }
        shape Billable = Account where active
        never (Account where balance < 0 and not flagged)
        rule Fee when Billable on Nightly { balance = balance - 10 }
        shape Negative = Account where balance < 0
        shape Deep = Account where balance < -5
    """

    @Test
    fun `a consequence that changes the state back on every path makes the scheduled rule safe`() {
        val finding = only(flagging + "rule Flag when Negative { flagged = true }", "Fee", RefusalKind.SAFE)
        assertTrue("Flag" in finding.reason, finding.reason)
    }

    @Test
    fun `a consequence that changes the state back only sometimes leaves the scheduled rule an error`() {
        val finding = only(flagging + "rule Flag when Deep { flagged = true }", "Fee", RefusalKind.SCHEDULED_ERROR)
        assertEquals(CheckOutcome.Status.AGREED, finding.runCheck?.status, finding.runCheck?.let { "${it.disagreements} ${it.unchecked}" })
        assertTrue("does not fire" in finding.path, finding.path)
        // The run shows the rule that fired and the state that stayed forbidden.
        assertTrue("Fee for #0" in finding.runReport!!, finding.runReport)
        assertTrue("Flag" !in finding.runReport!!, finding.runReport)
    }

    @Test
    fun `a consequence that moves the constraint and does not change it back is an error through the path where the consequence fires`() {
        val finding = only(
            """
            shape Account { balance: integer
                            active: boolean
                            penalty: integer }
            shape Billable = Account where active
            shape Negative = Account where balance < 0
            never (Account where penalty > 5)
            rule Fee when Billable on Nightly { balance = balance - 10 }
            rule Penalize when Negative { penalty = penalty + 10 }
            """,
            "Fee", RefusalKind.SCHEDULED_ERROR,
        )
        assertEquals(CheckOutcome.Status.AGREED, finding.runCheck?.status, finding.runCheck?.let { "${it.disagreements} ${it.unchecked}" })
        assertTrue("fires" in finding.path && "does not fire" !in finding.path, finding.path)
        assertTrue("Penalize" in finding.runReport!!, finding.runReport)
    }

    // ── A path that is cut short ──

    @Test
    fun `two consequences that move the constraint cut the path, and the finding names the rules`() {
        val finding = only(
            flagging + """
            rule Flag when Negative { flagged = true }
            shape Marked = Account where flagged
            rule Unflag when Marked { flagged = false }
            """,
            "Fee", RefusalKind.SCHEDULED_ERROR,
        )
        assertTrue("Flag" in finding.reason && "Unflag" in finding.reason, finding.reason)
    }

    @Test
    fun `a consequence that is set off by another consequence cuts the path`() {
        val finding = only(
            """
            shape Account { balance: integer
                            active: boolean
                            penalty: integer
                            noted: boolean }
            shape Billable = Account where active
            shape Negative = Account where balance < 0
            shape Noted = Account where noted
            never (Account where penalty > 5)
            rule Fee when Billable on Nightly { balance = balance - 10 }
            rule Note when Negative { noted = true }
            rule Penalize when Noted { penalty = penalty + 10 }
            """,
            "Fee", RefusalKind.SCHEDULED_ERROR,
        )
        // The tree follows Note, and then Penalize, which Note sets off.
        assertTrue("Penalize" in finding.reason, finding.reason)
    }

    @Tag("slow")
    @Test
    fun `an error whose concrete run reaches the depth bound is not confirmed, so the witness rule makes it could not tell, and the finding is not hidden`() {
        // The tableau suspects a scheduled error, but every run of the firing is cut short at the depth bound (TurnOn and TurnOff set each other off), so the witness
        // search cannot reach a settled end either. Without a witness the finding is "could not tell", and the finding still names the suspicion and keeps the example.
        val finding = only(
            """
            shape Account { balance: integer
                            active: boolean
                            lit: boolean }
            shape Billable = Account where active and not lit
            shape IsOn = Account where lit
            shape IsOff = Account where not lit
            never (Account where balance < 0)
            rule Fee when Billable on Nightly {
                balance = balance - 10
                lit = true
            }
            rule TurnOff when IsOn { lit = false }
            rule TurnOn when IsOff { lit = true }
            """,
            "Fee", RefusalKind.COULD_NOT_TELL,
        )
        assertEquals(RefusalKind.SCHEDULED_ERROR, finding.suspected)
        assertEquals(CheckOutcome.Status.UNCHECKED, finding.runCheck?.status, finding.runCheck?.let { "${it.disagreements} ${it.unchecked}" })
        assertTrue("cut short" in finding.runReport!!, finding.runReport)
        assertTrue("witness" in finding.reason, finding.reason)
    }
}
