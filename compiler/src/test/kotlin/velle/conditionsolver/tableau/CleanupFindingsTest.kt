package velle.conditionsolver.tableau

import velle.conditionsolver.conditions.Conditions
import velle.conditionsolver.loadModel
import velle.conditionsolver.map.RefusalReport
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Four small corrections to how findings are worded and answered: the wording of the refused cases for gates, required fields, and counts; the records that name the required links of an act in
 * an example; the answer for a rule that waits for no firing; and the class of an input that depends only on whether a link of the act is present.
 */
class CleanupFindingsTest {
    private fun fileRun(path: String): SpecRefusals =
        Refusals(Conditions(loadModel(File(path)), readHeld = true), witness = null).run("test")

    @Test
    fun `a case of a gate says when the delete reaches a member, and a case of a required field says when the selection is empty`() {
        val gate = RefusalReport.markdown(fileRun("src/test/resources/conditionsolver/mutants/moderation/mod-sweep-all-listings.velle"), allInputs = true)
        assertTrue("  - the delete reaches a member when this is PublishedListing" in gate, gate)
        assertTrue("refused when" !in gate.substringAfter("## Writes that an undeletable").substringBefore("## Required fields"), gate)
        val spec = """
            act Account { owner: text }
            act Reading { account: one Account
                          value: integer }
            shape Summary { account: one Account
                            lastValue: integer }
            transient act Close { account: one Account }
            rule Summarize when Close {
                Summary from { account: account, lastValue: latest(Reading where account == this.account by value).value }
            }
        """.trimIndent()
        val result = Refusals(Conditions(velle.Model(velle.Parser.parse(spec)), readHeld = true), witness = null).run("test")
        val fill = RefusalReport.markdown(result, allInputs = true)
        assertTrue("  - the selection is empty when " in fill, fill.substringAfter("## Required fields"))
    }

    @Test
    fun `a count of the records that name a record is written in words`() {
        val cases = assertNotNull(
            fileRun("../examples/pharmacy/pharmacy.velle").findings.single { it.rule == "RecordFill" && it.constraint.startsWith("23") }.refusedCases,
        )
        assertEquals(
            listOf("one more than the number of Fill records whose prescription is this.prescription and whose fillNumber is at or below this.fillNumber differs from this.fillNumber"),
            cases.cases,
        )
    }

    @Test
    fun `the example of an act names a record for each required link that the question leaves open`() {
        val finding = fileRun("src/test/resources/conditionsolver/mutants/moderation/mod-handover-write-dropped.velle").findings.single { it.rule == "ApplyHandOver" && it.constraint.startsWith("required reference Payout.seller") }
        val act = assertNotNull(finding.witnessExample).record(0)!!
        assertEquals(setOf("payout", "departing", "successor"), act.links.keys)
        assertTrue(act.links.values.all { it != null })
        assertEquals(CheckOutcome.Status.AGREED, finding.witnessCheck?.status)
    }

    @Test
    fun `an exit rule is not set off by the creation of the record that would have to leave, so the tableau no longer waits for it`() {
        // The raw answer of the tableau (no witness rule): every firing of OpenDelinquencyEpisode ends forbidden, and no rule can still be waiting to change the state back.
        val finding = fileRun("src/test/resources/conditionsolver/mutants/membership/mem-flag-offbyone.velle").findings.single { it.rule == "OpenDelinquencyEpisode" }
        assertEquals(RefusalKind.ERROR, finding.kind, finding.reason)
    }

    @Test
    fun `an input that depends only on whether a link of the act is present is a value check that the door could make`() {
        val finding = fileRun("src/test/resources/conditionsolver/mutants/membership/mem-selfreferral-widened.velle").findings.single { it.rule == "AdmitMember" && it.kind == RefusalKind.REFUSED_AT_END }
        assertEquals(Attention.MISSING_DOOR_CHECK, finding.attention)
    }
}
