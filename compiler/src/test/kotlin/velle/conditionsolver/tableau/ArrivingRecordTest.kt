package velle.conditionsolver.tableau

import velle.conditionsolver.conditions.Conditions
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import velle.Model
import velle.Parser

/**
 * An arriving record is new: no stored record can point at the instance of the arriving act, because the instance does not exist before the arrival commit. Only the inline
 * parts and the records that rules create later in the same transaction can point at the instance. A question about a rule whose subject is certainly the arriving record
 * says so, and a question about a rule whose subject may be a stored record does not.
 */
class ArrivingRecordTest {
    private fun findings(spec: String): List<RefusalFinding> {
        val found = Refusals(Conditions(Model(Parser.parse(spec.trimIndent())), readHeld = true)).run("test").findings
        for (finding in found) {
            for (check in listOfNotNull(finding.witnessCheck, finding.complementCheck, finding.runCheck, finding.complementRunCheck)) {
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

    @Test
    fun `a rule on an arriving act that reads the records pointing at the act can never find a stored receipt`() {
        val finding = only(
            """
            act Claim { amount: integer }
            act Receipt { claim: one Claim }
            shape Reimbursement { claim: one Claim }
            never (Claim where exists Reimbursement for this and not exists Receipt for this)
            rule Reimburse when Claim { Reimbursement from { claim: this } }
            """,
            "Reimburse", RefusalKind.ERROR,
        )
        assertNotNull(finding.witnessExample)
        assertEquals(CheckOutcome.Status.AGREED, finding.runCheck?.status, finding.runCheck?.let { "${it.disagreements} ${it.unchecked}" })
    }

    @Test
    fun `a count of the records pointing at the act is zero before the arrival commit`() {
        only(
            """
            act Claim { amount: integer }
            act Receipt { claim: one Claim }
            shape Reimbursement { claim: one Claim }
            never (Claim where exists Reimbursement for this and count(Receipt where claim == this) == 0)
            rule Reimburse when Claim { Reimbursement from { claim: this } }
            """,
            "Reimburse", RefusalKind.ERROR,
        )
    }

    @Test
    fun `a consequence in the cascade of the arrival reads the same fact, and the ancestor that created the record still counts`() {
        // Approve runs before Reimburse in the same transaction and creates the Approval that the trigger of Reimburse reads, so Approval must stay possible.
        val finding = only(
            """
            act Claim { amount: integer }
            act Receipt { claim: one Claim }
            shape Approval { claim: one Claim }
            shape Reimbursement { claim: one Claim }
            shape ApprovedClaim = Claim where exists Approval for this
            never (Claim where exists Reimbursement for this and not exists Receipt for this)
            rule Approve when Claim { Approval from { claim: this } }
            rule Reimburse when ApprovedClaim { Reimbursement from { claim: this } }
            """,
            "Reimburse", RefusalKind.ERROR,
        )
        assertTrue(finding.witnessExample.toString().contains("Approval"), finding.witnessExample.toString())
    }

    @Test
    fun `an inline part that arrives with the act does count`() {
        // A line arrives with the order, so some firing finds a line and ends in an accepted state.
        val finding = only(
            """
            act Order { customer: text } with lines
            shape Line { order: one Order
                         quantity: integer }
            shape Shipment { order: one Order }
            never (Order where exists Shipment for this and not exists Line for this)
            rule Ship when Order { Shipment from { order: this } }
            """,
            "Ship", RefusalKind.REFUSED_AT_END,
        )
        assertNotNull(finding.complementWitness)
        assertTrue(finding.complementCheck?.disagreements.orEmpty().isEmpty())
    }

    @Test
    fun `a rule whose subject may be a stored record gets no such fact`() {
        // Mark sets the flag on a claim that an Approval act names, so a claim stored long ago can enter the trigger of Reimburse, and a stored receipt can exist.
        val finding = only(
            """
            act Claim { amount: integer
                        approved: boolean }
            act Approval { claim: one Claim }
            act Receipt { claim: one Claim }
            shape Reimbursement { claim: one Claim }
            never (Claim where exists Reimbursement for this and not exists Receipt for this)
            shape ApprovedClaim = Claim where approved
            rule Mark when Approval { claim.approved = true }
            rule Reimburse when ApprovedClaim { Reimbursement from { claim: this } }
            """,
            "Reimburse", RefusalKind.REFUSED_AT_END,
        )
        assertNotNull(finding.complementWitness)
    }

    @Test
    fun `a rule behind after commit starts from settled books and gets no such fact`() {
        only(
            """
            act Claim { amount: integer }
            act Receipt { claim: one Claim }
            shape Reimbursement { claim: one Claim }
            never (Claim where exists Reimbursement for this and not exists Receipt for this)
            rule Reimburse when Claim after commit { Reimbursement from { claim: this } }
            """,
            "Reimburse", RefusalKind.REFUSED_AT_END,
        )
    }
}
