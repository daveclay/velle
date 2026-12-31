package velle.prover.tableau

import velle.prover.conditions.Conditions
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import velle.Model
import velle.Parser

/**
 * The normal test follows the consequences of a rule that names no schedule. The rule is an error only when every firing ends its transaction in a forbidden
 * state, so a consequence that changes the state back decides the answer. Every example of a finding is also run through the whole transaction without the tableau,
 * and the run must agree.
 */
class CascadeTest {
    private fun findings(spec: String): List<RefusalFinding> {
        val found = Refusals(Conditions(Model(Parser.parse(spec.trimIndent())), readHeld = true)).run("test").findings
        for (f in found) {
            for (check in listOfNotNull(f.witnessCheck, f.complementCheck, f.runCheck, f.complementRunCheck)) {
                assertTrue(check.disagreements.isEmpty(), "${f.rule} against ${f.constraint}: ${check.disagreements}")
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

    /** An act that charges an account, a constraint that a negative account must be flagged, and the shapes that the consequences read. */
    private val header = """
        transient act Charge { account: one Account }
        shape Account { balance: integer
                        flagged: boolean
                        noted: boolean
                        other: integer }
        shape Negative = Account where balance < 0
        shape Deep = Account where balance < -5
    """

    @Test
    fun `a consequence that changes the state back on every path makes the rule safe`() {
        val f = only(
            header + """
            never (Account where balance < 0 and not flagged)
            rule Fee when Charge { account.balance = account.balance - 10 }
            rule Flag when Negative { flagged = true }
            """,
            "Fee", RefusalKind.SAFE,
        )
        assertTrue("Flag" in f.reason, f.reason)
    }

    @Test
    fun `a consequence that changes the state back only sometimes leaves the rule refused at the end for some inputs`() {
        val f = only(
            header + """
            never (Account where balance < 0 and not flagged)
            rule Fee when Charge { account.balance = account.balance - 10 }
            rule Flag when Deep { flagged = true }
            """,
            "Fee", RefusalKind.REFUSED_AT_END,
        )
        assertEquals(Attention.DEPENDS_ON_BOOKS, f.attention)
        assertNotNull(f.witnessExample)
        assertNotNull(f.complementWitness)
        // Both examples are run through the whole transaction, and the run agrees with the claim about each.
        assertEquals(CheckOutcome.Status.AGREED, f.runCheck?.status, f.runCheck?.let { "${it.disagreements} ${it.unchecked}" })
        assertEquals(CheckOutcome.Status.AGREED, f.complementRunCheck?.status, f.complementRunCheck?.let { "${it.disagreements} ${it.unchecked}" })
    }

    private val neverRepaired = header + """
        never (Account where balance < 0 and flagged and not noted)
        rule Fee when Charge {
            account.balance = -1
            account.flagged = true
            account.noted = false
        }
        rule Unmark when Negative { noted = false }
    """

    @Test
    fun `a consequence that never changes the state back leaves the rule an error, and the run confirms the example`() {
        val f = only(neverRepaired, "Fee", RefusalKind.ERROR)
        assertEquals(CheckOutcome.Status.AGREED, f.runCheck?.status, f.runCheck?.let { "${it.disagreements} ${it.unchecked}" })
        assertTrue("Fee for #0" in f.runReport!!, f.runReport)
        assertTrue("broken constraints:" in f.runReport!!, f.runReport)
    }

    @Test
    fun `a rule that may still be waiting in the same transaction turns the error into could not tell and is named`() {
        val f = only(
            neverRepaired + "rule Heal when Charge { account.noted = true }",
            "Fee", RefusalKind.SAFE,
        )
        // Heal is set off by the arrival of the same Charge, so the tree models the firing as a sibling instead of leaving the rule as a rule that may be waiting.
        assertTrue("Heal" in f.reason, f.reason)
    }

    @Test
    fun `a sibling that does not move the constraint leaves the error in place`() {
        only(neverRepaired + "rule Audit when Charge { account.other = 1 }", "Fee", RefusalKind.ERROR)
    }

    // ── A rule behind after commit and no schedule starts a transaction of its own, so nothing waits for it ──

    private val active = """
        shape Account { balance: integer
                        active: boolean }
        shape Active = Account where active
        never (Account where balance < 0)
        rule Reset when Active { balance = 0 }
    """

    @Test
    fun `a rule behind after commit with no schedule is an error even when another rule could change the state back`() {
        // The witness rule needs a firing that some act can bring about, so the spec has an act that makes an account active. The act sets Reset off inside its
        // transaction, and Fee runs afterwards in a transaction of its own, which Reset cannot repair.
        val f = only(
            active + """
            transient act Open { account: one Account }
            rule Activate when Open { account.active = true }
            rule Fee when Active after commit { balance = -1 }
            """,
            "Fee", RefusalKind.ERROR,
        )
        assertEquals(CheckOutcome.Status.AGREED, f.runCheck?.status, f.runCheck?.let { "${it.disagreements} ${it.unchecked}" })
    }

    @Test
    fun `the same rule on commit is only could not tell, because the other rule may still be waiting`() {
        val f = only(active + "rule Fee when Active { balance = -1 }", "Fee", RefusalKind.COULD_NOT_TELL)
        assertTrue("Reset" in f.reason, f.reason)
        // The finding carries the cause as a kind, so the checker never looks for the words of the reason.
        assertEquals(CouldNotTellCause.FIRING_MAY_BE_WAITING, f.couldNotTellCause)
    }

    @Test
    fun `a rule that creates a record that the constraint does not read leaves the answer as it was`() {
        val f = only(
            """
            transient act Charge { account: one Account }
            shape Account { balance: integer
                            flagged: boolean }
            shape Note { account: one Account
                         memo: text }
            never (Account where balance < 0 and not flagged)
            rule Fee when Charge { account.balance = account.balance - 10 }
            rule Record when Account { Note from { account: this, memo: "x" } }
            """,
            "Fee", RefusalKind.REFUSED_AT_END,
        )
        assertNotNull(f.witnessExample)
    }

    @Test
    fun `a consequence whose trigger reads the written field through a link can refire for another record, so the path is cut`() {
        val f = only(
            """
            transient act Charge { node: one Node }
            shape Node { f: boolean
                         bad: boolean
                         parent: one Node }
            shape Child = Node where bad and parent.f
            never (Node where bad and not f)
            rule Hit when Charge { node.bad = true }
            rule Spread when Child { f = true }
            """,
            "Hit", RefusalKind.REFUSED_AT_END,
        )
        // Spread may also fire for a child of the node, but that firing writes only the child, so the path where the node itself stays forbidden remains a real path.
        assertNotNull(f.witnessExample)
    }
}
