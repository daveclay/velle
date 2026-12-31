package velle.prover.engine

import velle.prover.tableau.FieldValues
import velle.prover.tableau.ExDateTime
import velle.prover.tableau.ExNumber
import velle.prover.tableau.Example
import velle.prover.tableau.ExampleRecord
import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import velle.Model
import velle.Parser

/**
 * The runtime's check of the records a notice shows (`RuntimeWitness.confirmRecords`). A notice of V5, V27 (a rule touches a record that it may not
 * touch), V10, V26, V29, or V41 (constraints and the rules beside them) shows records with no sequence of acts that leads to them. The records are
 * seeded in a fresh runtime, the firing is set off as the rule's trigger sets the firing off, and the runtime must end the firing as the notice says.
 */
class NoticeRecordsReplayTest {
    private val nightlyGadgets = Model(Parser.parse("""
        shape Gadget { weight: integer }
        never (Gadget where weight < 0)
        rule Wear when Gadget on Nightly { weight = weight - 1 }
    """.trimIndent()))

    private val requestedGadgets = Model(Parser.parse("""
        shape Gadget { weight: integer }
        never (Gadget where weight < 0)
        transient act Use { gadget: one Gadget }
        rule Apply when Use { gadget.weight = gadget.weight - 1 }
    """.trimIndent()))

    private val afterCommitGadgets = Model(Parser.parse("""
        shape Gadget { weight: integer }
        never (Gadget where weight < 0)
        rule Wear when Gadget after commit { weight = weight - 1 }
    """.trimIndent()))

    private fun gadget(id: Int, weight: Int) = ExampleRecord(id, "Gadget", "Gadget #$id", FieldValues(mapOf("weight" to ExNumber(BigDecimal(weight), true))))

    @Test
    fun `the runtime confirms records for which a nightly firing breaks the constraint`() {
        val records = Example(listOf(gadget(0, 0)))
        assertEquals(RecordsConfirmation.Confirmed, RuntimeWitness(nightlyGadgets).confirmRecords(records, "Wear", ExpectedRefusal.ByConstraint("Wear", 1)))
    }

    @Test
    fun `the runtime contradicts records for which the nightly firing keeps the constraint`() {
        val records = Example(listOf(gadget(0, 5)))
        val answer = RuntimeWitness(nightlyGadgets).confirmRecords(records, "Wear", ExpectedRefusal.ByConstraint("Wear", 1))
        assertIs<RecordsConfirmation.Contradicted>(answer)
        assertTrue("does not refuse" in answer.why, answer.why)
    }

    @Test
    fun `the runtime confirms records whose arriving request sets off a firing the constraint refuses`() {
        val use = ExampleRecord(0, "Use", "Use #0", FieldValues(), links = FieldValues(mapOf("gadget" to 1)))
        val records = Example(listOf(use, gadget(1, 0)))
        assertEquals(RecordsConfirmation.Confirmed, RuntimeWitness(requestedGadgets).confirmRecords(records, "Apply", ExpectedRefusal.ByConstraint("Apply", 1)))
    }

    @Test
    fun `the runtime contradicts records whose arriving request the runtime accepts`() {
        val use = ExampleRecord(0, "Use", "Use #0", FieldValues(), links = FieldValues(mapOf("gadget" to 1)))
        val records = Example(listOf(use, gadget(1, 3)))
        assertIs<RecordsConfirmation.Contradicted>(RuntimeWitness(requestedGadgets).confirmRecords(records, "Apply", ExpectedRefusal.ByConstraint("Apply", 1)))
    }

    @Test
    fun `the runtime cannot set off a firing after a commit from a stored record that no request moves in itself`() {
        val records = Example(listOf(gadget(0, 0)))
        val answer = RuntimeWitness(afterCommitGadgets).confirmRecords(records, "Wear", ExpectedRefusal.ByConstraint("Wear", 1))
        assertIs<RecordsConfirmation.NotReplayed>(answer)
        assertTrue("'Wear'" in answer.why && "which act" in answer.why, answer.why)
    }

    /**
     * A rule after the commit of an act, with no schedule: the act arrives through `commit`, and the firing behind the boundary runs after it. The
     * books keep the act, since a transient act is gone before a firing behind the boundary could read it.
     */
    private val afterTheRequest = Model(Parser.parse("""
        shape Gadget { weight: integer }
        never (Gadget where weight < 0)
        act Use { gadget: one Gadget }
        rule Apply when Use after commit { gadget.weight = gadget.weight - 1 }
    """.trimIndent()))

    @Test
    fun `the runtime confirms records whose request sets off a firing after its commit that the constraint refuses`() {
        val use = ExampleRecord(0, "Use", "Use #0", FieldValues(), links = FieldValues(mapOf("gadget" to 1)))
        val records = Example(listOf(use, gadget(1, 0)))
        assertEquals(RecordsConfirmation.Confirmed, RuntimeWitness(afterTheRequest).confirmRecords(records, "Apply", ExpectedRefusal.ByConstraint("Apply", 1)))
    }

    @Test
    fun `the runtime contradicts records whose request sets off a firing after its commit that the constraint keeps`() {
        val use = ExampleRecord(0, "Use", "Use #0", FieldValues(), links = FieldValues(mapOf("gadget" to 1)))
        val records = Example(listOf(use, gadget(1, 4)))
        assertIs<RecordsConfirmation.Contradicted>(RuntimeWitness(afterTheRequest).confirmRecords(records, "Apply", ExpectedRefusal.ByConstraint("Apply", 1)))
    }

    /** A rule that a write sets off, over a record that an act makes: the act that makes the record moves it into the condition. */
    private val madeByARequest = Model(Parser.parse("""
        act Crate { load: integer }
        never (Crate where load > 10)
        rule Overfill when (Crate where load >= 5) { load = load + 6 }
    """.trimIndent()))

    private fun crate(load: Int) = ExampleRecord(0, "Crate", "Crate #0", FieldValues(mapOf("load" to ExNumber(BigDecimal(load), true))))

    @Test
    fun `the runtime confirms records whose request makes the record that enters the condition`() {
        val records = Example(listOf(crate(5)))
        assertEquals(RecordsConfirmation.Confirmed, RuntimeWitness(madeByARequest).confirmRecords(records, "Overfill", ExpectedRefusal.ByConstraint("Overfill", 1)))
    }

    /** A rule in the exit form on a schedule: a tick fires the rule for a record that was in the condition at the schedule's previous tick and is not now. */
    private val lapsingPasses = Model(Parser.parse("""
        shape Pass { validUntil: Date, lapses: integer initially 0 }
        shape ValidPass = Pass where validUntil >= today
        never (Pass where lapses > 1)
        rule Lapse when leaving ValidPass on Daily { lapses = lapses + 2 }
    """.trimIndent()))

    private val lapsingByHand = Model(Parser.parse("""
        shape Pass { cancelled: boolean, lapses: integer initially 0 }
        shape ValidPass = Pass where not cancelled
        never (Pass where lapses > 1)
        rule Lapse when leaving ValidPass on Daily { lapses = lapses + 2 }
    """.trimIndent()))

    private val today = velle.prover.tableau.ExDate(BigDecimal(20_000))
    private val now = ExDateTime(BigDecimal("20000.5"))

    private fun pass(validUntilDaysBefore: Int, lapses: Int) = ExampleRecord(0, "Pass", "Pass #0", FieldValues(mapOf(
        "validUntil" to velle.prover.tableau.ExDate(BigDecimal(20_000 - validUntilDaysBefore)),
        "lapses" to ExNumber(BigDecimal(lapses), true),
    )))

    @Test
    fun `the runtime confirms records whose pass lapsed since an earlier tick and the lapse breaks the constraint`() {
        val records = Example(listOf(pass(validUntilDaysBefore = 1, lapses = 0)), now, today)
        assertEquals(RecordsConfirmation.Confirmed, RuntimeWitness(lapsingPasses).confirmRecords(records, "Lapse", ExpectedRefusal.ByConstraint("Lapse", 1)))
    }

    @Test
    fun `the runtime contradicts records whose pass lapses without breaking the constraint`() {
        val records = Example(listOf(pass(validUntilDaysBefore = 1, lapses = -5)), now, today)
        assertIs<RecordsConfirmation.Contradicted>(RuntimeWitness(lapsingPasses).confirmRecords(records, "Lapse", ExpectedRefusal.ByConstraint("Lapse", 1)))
    }

    @Test
    fun `the runtime cannot replay records whose record left the condition by a change of its fields`() {
        val cancelled = ExampleRecord(0, "Pass", "Pass #0", FieldValues(mapOf("cancelled" to velle.prover.tableau.ExBool(true), "lapses" to ExNumber(BigDecimal(0), true))))
        val answer = RuntimeWitness(lapsingByHand).confirmRecords(Example(listOf(cancelled), now, today), "Lapse", ExpectedRefusal.ByConstraint("Lapse", 1))
        assertIs<RecordsConfirmation.NotReplayed>(answer)
        assertTrue("'Lapse'" in answer.why, answer.why)
    }
}

/**
 * What a notice shows after the runtime's check of its records. The two specs below draw a notice under the short search: the prover finds records for the
 * failure, but no sequence of up to six steps leads to them. The runtime's answer is given to the refusal analysis, so each answer can be pinned.
 */
class NoticeAfterTheRuntimesCheckTest {
    /** A ticket closes after seven bumps, and the rule `Late` writes the frozen note of a ticket bumped seven times: only eight steps reach that write. */
    private val frozenNote = Model(Parser.parse("""
        shape Ticket {
            bumps: integer initially 0
            note: text initially ""
        }
        shape Closed = Ticket where bumps >= 7 {
            frozen note
        }
        transient act Open { title: text }
        rule ApplyOpen when Open { Ticket from { } }
        transient act Bump { ticket: one Ticket }
        rule ApplyBump when Bump { ticket.bumps = ticket.bumps + 1 }
        rule Late when (Ticket where bumps >= 7) { note = "late" }
    """.trimIndent()))

    private val twoFlags = velle.prover.loadModel(java.io.File("mutants/membership/mem-open-flag-created-twice.velle"))

    private fun answersOf(model: Model, runtimeSays: RecordsConfirmation): RefusalAnswers {
        val perOperand = ConstraintsPerOperand(model)
        val conditions = velle.prover.conditions.Conditions(perOperand.readModel, readHeld = true)
        return RefusalAnswers(model, perOperand, conditions, ExampleForVelle(model), velle.proof.WitnessSearchLength.SHORT) { _, _, _ -> runtimeSays }
    }

    private fun gateOf(runtimeSays: RecordsConfirmation) =
        answersOf(frozenNote, runtimeSays).gateVerdict(velle.proof.GateQuestion("Late", "Closed", "note"))

    private fun twoFlagsVerdictOf(runtimeSays: RecordsConfirmation): velle.proof.ConstraintVerdict {
        val limitOfOneOpenFlag = twoFlags.nevers.first { never -> "OpenDelinquencyFlag" in velle.Printer.constraintBody(never) }
        return answersOf(twoFlags, runtimeSays).constraintVerdict(velle.proof.RuleAgainstConstraint("OpenDelinquencyEpisode", limitOfOneOpenFlag))
    }

    @Test
    fun `a gate notice shows the records that the runtime stops at the gate`() {
        val verdict = assertIs<velle.proof.GateVerdict.NotReached>(gateOf(RecordsConfirmation.Confirmed))
        assertTrue(verdict.state != null, "the notice shows no records")
    }

    @Test
    fun `a gate notice whose records the runtime contradicts shows no records, and the prover could not tell`() {
        assertEquals(velle.proof.GateVerdict.CouldNotTell, gateOf(RecordsConfirmation.Contradicted("the runtime accepts the transaction")))
    }

    @Test
    fun `a gate notice keeps the prover's records when the runtime cannot set the firing off from records alone, and says why`() {
        val verdict = assertIs<velle.proof.GateVerdict.NotReached>(gateOf(RecordsConfirmation.NotReplayed("another rule's write sets the rule off")))
        assertTrue(verdict.state != null, "the notice shows no records")
        assertEquals("another rule's write sets the rule off", verdict.untried)
    }

    @Test
    fun `a constraint notice keeps the prover's records when the runtime cannot set the firing off from records alone, and says why`() {
        val verdict = assertIs<velle.proof.ConstraintVerdict.NotReached>(twoFlagsVerdictOf(RecordsConfirmation.NotReplayed("another rule's write sets the rule off")))
        assertTrue(verdict.state != null, "the notice shows no records")
        assertEquals("another rule's write sets the rule off", verdict.untried)
    }

    @Test
    fun `a notice whose records the runtime confirms says nothing of an untried run`() {
        assertEquals(null, assertIs<velle.proof.GateVerdict.NotReached>(gateOf(RecordsConfirmation.Confirmed)).untried)
    }

    @Test
    fun `a constraint notice shows the records that the runtime refuses by the constraint`() {
        val verdict = assertIs<velle.proof.ConstraintVerdict.NotReached>(twoFlagsVerdictOf(RecordsConfirmation.Confirmed))
        assertTrue(verdict.state != null, "the notice shows no records")
    }

    @Test
    fun `a constraint notice whose records the runtime contradicts shows no records, and the prover could not tell`() {
        assertEquals(velle.proof.ConstraintVerdict.CouldNotTell, twoFlagsVerdictOf(RecordsConfirmation.Contradicted("the runtime accepts the transaction")))
    }
}
