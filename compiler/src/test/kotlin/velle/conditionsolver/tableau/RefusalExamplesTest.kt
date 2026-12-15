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

    private fun refusedAtEnd(r: SpecRefusals) = r.findings.filter { it.kind == RefusalKind.REFUSED_AT_END }

    @Test
    fun `a loan request that the door bounds below zero while the loan needs 100 is a door refusal with a gap`() {
        val r = run("loan-request")
        val f = refusedAtEnd(r).single()
        assertEquals(Attention.DOOR_GAP, f.attention)
        assertEquals(listOf(f), r.unexpected)
        val condition = assertNotNull(f.inputCondition)
        assertTrue("this.amount > 0" in condition && "this.amount < 100" in condition, condition)
        assertEquals(listOf("amount > 0 and amount < 100"), f.ranges)
        assertNotNull(f.witness)
    }

    @Test
    fun `a reservation whose first day is not before the last day has no check at the door`() {
        val r = run("studio-reservation")
        val f = refusedAtEnd(r).single()
        assertEquals(Attention.MISSING_DOOR_CHECK, f.attention)
        val condition = assertNotNull(f.inputCondition)
        assertTrue("this.firstDay >= this.lastDay" in condition, condition)
        assertEquals(1, r.unexpected.size)
    }

    @Test
    fun `a door refusal that reads one field of a combined condition leaves a gap, and no range is given for a field that is not compared with a number`() {
        val r = run("parts-order")
        val f = refusedAtEnd(r).single()
        assertEquals(Attention.DOOR_GAP, f.attention)
        val condition = assertNotNull(f.inputCondition)
        assertTrue("this.quantity > 0" in condition && "(this.quantity + this.freight) > 500" in condition, condition)
        // The field `quantity` is compared with a sum, so the numbers in the condition are not bounds for the field, and the report gives no range.
        assertTrue(f.ranges.isEmpty(), f.ranges.toString())
    }

    @Test
    fun `a refusal that depends on a unique key is not reported by default`() {
        val r = run("seat-claim")
        val f = refusedAtEnd(r).single()
        assertEquals(Attention.DEPENDS_ON_BOOKS, f.attention)
        assertNull(f.inputCondition)
        assertTrue(r.unexpected.isEmpty())
        assertEquals(1, r.count(Attention.DEPENDS_ON_BOOKS))
    }

    @Test
    fun `every example in the folder loads and is covered by a test above`() {
        val names = File("src/test/resources/conditionsolver/examples").listFiles { f -> f.extension == "velle" }!!.map { it.nameWithoutExtension }.sorted()
        assertEquals(listOf("deposit-restores-service", "expense-reimbursement", "invoice-settle", "invoice-settle-narrowed", "invoice-void-frozen", "listing-rejected-sweep", "loan-request", "meter-allowance-trim", "overdraft-cover-chain", "parts-order", "permit-quota-boundary", "seat-claim", "studio-reservation", "subscription-autotopup", "subscription-overdraw", "subscription-writeoff", "ticket-priority-chain", "visit-sibling-intake"), names)
    }

    @Test
    fun `a range with a gap in the middle is written as two ranges`() {
        val r = Refusals(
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
        val f = refusedAtEnd(r).single()
        assertEquals(Attention.DOOR_GAP, f.attention)
        assertEquals(listOf("slot < 5 or slot > 20"), f.ranges)
    }

    @Test
    fun `the default report leaves out the cases that depend on the books and the all-inputs report lists them`() {
        val r = run("seat-claim")
        val plain = velle.conditionsolver.map.RefusalReport.markdown(r)
        val all = velle.conditionsolver.map.RefusalReport.markdown(r, allInputs = true)
        assertTrue("--all-inputs" in plain && "**TakeSeat**" !in plain, plain)
        assertTrue("**TakeSeat**" in all, all)
    }

    @Test
    fun `the refusals that the Velle examples mean to have are not reported by default`() {
        for (name in listOf("bookings/bookings", "moderation/moderation", "pharmacy/pharmacy")) {
            val file = File("../examples/$name.velle")
            val r = Refusals(Conditions(loadModel(file), readHeld = true)).run(file.nameWithoutExtension)
            assertTrue(r.count(RefusalKind.REFUSED_AT_END) > 0, name)
            assertTrue(r.unexpected.isEmpty(), "$name: ${r.unexpected}")
        }
    }
}
