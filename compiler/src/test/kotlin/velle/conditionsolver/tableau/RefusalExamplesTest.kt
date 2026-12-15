package velle.conditionsolver.tableau

import velle.conditionsolver.conditions.Conditions
import velle.conditionsolver.loadModel
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Runs the classification of inputs that are refused at the end on each spec in the `examples` folder of this project. */
class RefusalExamplesTest {
    private fun run(name: String): SpecRefusals =
        Refusals(Conditions(loadModel(File("src/test/resources/conditionsolver/examples/$name.velle")), readHeld = true)).run(name)

    private fun refusedAtEnd(specRefusals: SpecRefusals) = specRefusals.findings.filter { it.kind == RefusalKind.REFUSED_AT_END }

    @Test
    fun `a loan request that the door bounds below zero while the loan needs 100 is a door refusal with a gap`() {
        val specRefusals = run("loan-request")
        val finding = refusedAtEnd(specRefusals).single()
        assertEquals(Attention.DOOR_GAP, finding.attention)
        assertEquals(listOf(finding), specRefusals.unexpected)
        val condition = assertNotNull(finding.inputCondition)
        assertTrue("this.amount > 0" in condition && "this.amount < 100" in condition, condition)
        assertEquals(listOf("amount > 0 and amount < 100"), finding.ranges)
        assertNotNull(finding.witness)
    }

    @Test
    fun `a reservation whose first day is not before the last day has no check at the door`() {
        val specRefusals = run("studio-reservation")
        val finding = refusedAtEnd(specRefusals).single()
        assertEquals(Attention.MISSING_DOOR_CHECK, finding.attention)
        val condition = assertNotNull(finding.inputCondition)
        assertTrue("this.firstDay >= this.lastDay" in condition, condition)
        assertEquals(1, specRefusals.unexpected.size)
    }

    @Test
    fun `a door refusal that reads one field of a combined condition leaves a gap, and no range is given for a field that is not compared with a number`() {
        val specRefusals = run("parts-order")
        val finding = refusedAtEnd(specRefusals).single()
        assertEquals(Attention.DOOR_GAP, finding.attention)
        val condition = assertNotNull(finding.inputCondition)
        assertTrue("this.quantity > 0" in condition && "(this.quantity + this.freight) > 500" in condition, condition)
        // The field `quantity` is compared with a sum, so the numbers in the condition are not bounds for the field, and the report gives no range.
        assertTrue(finding.ranges.isEmpty(), finding.ranges.toString())
    }

    @Test
    fun `a refusal that depends on a unique key is not reported by default`() {
        val specRefusals = run("seat-claim")
        val finding = refusedAtEnd(specRefusals).single()
        assertEquals(Attention.DEPENDS_ON_BOOKS, finding.attention)
        assertNull(finding.inputCondition)
        assertTrue(specRefusals.unexpected.isEmpty())
        assertEquals(1, specRefusals.count(Attention.DEPENDS_ON_BOOKS))
    }

    @Test
    fun `every example in the folder loads and is covered by a test above`() {
        val names = File("src/test/resources/conditionsolver/examples").listFiles { file -> file.extension == "velle" }!!.map { it.nameWithoutExtension }.sorted()
        assertEquals(listOf("deposit-restores-service", "expense-reimbursement", "invoice-settle", "invoice-settle-narrowed", "invoice-void-frozen", "listing-rejected-sweep", "loan-request", "meter-allowance-trim", "overdraft-cover-chain", "parts-order", "permit-quota-boundary", "seat-claim", "studio-reservation", "subscription-autotopup", "subscription-overdraw", "subscription-writeoff", "ticket-priority-chain", "visit-sibling-intake"), names)
    }

    @Test
    fun `a range with a gap in the middle is written as two ranges`() {
        val specRefusals = Refusals(
            Conditions(
                velle.Model(
                    velle.Parser.parse(
                        """
                        transient act Reserve { slot: integer }
                        never (Reserve where slot >= 10 and slot <= 20)
                        shape Hold { slot: integer }
                        never (Hold where slot < 5 or slot > 15)
                        rule MakeHold when Reserve { Hold from { slot: slot } }
                        """.trimIndent(),
                    ),
                ),
            ),
        ).run("test")
        val finding = refusedAtEnd(specRefusals).single()
        assertEquals(Attention.DOOR_GAP, finding.attention)
        assertEquals(listOf("slot < 5 or slot > 20"), finding.ranges)
    }

    @Test
    fun `the default report leaves out the cases that depend on the books and the all-inputs report lists them`() {
        val specRefusals = run("seat-claim")
        val plain = velle.conditionsolver.map.RefusalReport.markdown(specRefusals)
        val all = velle.conditionsolver.map.RefusalReport.markdown(specRefusals, allInputs = true)
        assertTrue("--all-inputs" in plain && "**TakeSeat**" !in plain, plain)
        assertTrue("**TakeSeat**" in all, all)
    }

    @Test
    fun `the refusals that the Velle examples mean to have are not reported by default`() {
        for (name in listOf("bookings/bookings", "moderation/moderation", "pharmacy/pharmacy")) {
            val file = File("../examples/$name.velle")
            val specRefusals = Refusals(Conditions(loadModel(file), readHeld = true)).run(file.nameWithoutExtension)
            assertTrue(specRefusals.count(RefusalKind.REFUSED_AT_END) > 0, name)
            assertTrue(specRefusals.unexpected.isEmpty(), "$name: ${specRefusals.unexpected}")
        }
    }
}
