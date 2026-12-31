package velle.prover.tableau

import velle.prover.conditions.Conditions
import velle.prover.loadModel
import velle.prover.map.RefusalReport
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import velle.Model
import velle.Parser

/**
 * Tests of the witness search (`WitnessSearch.kt`). A witness is a sequence of transactions from empty books, every step run by `TransactionRun` and the
 * independent evaluator, and never by the tableau. The cases use the specs and the mutants of this project, and a few small specs written here.
 */
class WitnessSearchTest {
    private fun file(path: String) = Conditions(loadModel(File(path)), readHeld = true)
    private fun inline(spec: String) = Conditions(Model(Parser.parse(spec.trimIndent())))

    /** The findings of the tableau alone, as the tableau gave them: the witness rule is off, so that a test can read the example of an error and search for it. */
    private fun findingsOf(conditions: Conditions, name: String) = Refusals(conditions, witness = null).run(name).findings

    /** The findings with the witness rule on, under limits that keep the tests short. */
    private fun ruledFindingsOf(conditions: Conditions, name: String) =
        Refusals(conditions, WitnessBounds(millis = 4_000)).run(name).findings

    private fun search(conditions: Conditions, target: WitnessTarget, example: Example?, scheduled: Boolean, millis: Long = 8_000, rule: String? = null) =
        WitnessSearch(conditions, WitnessBounds(maxSteps = 8, millis = millis)).search(target, example, scheduled, rule)

    // ── The sweep ──

    @Test
    fun `the sweep of a published orphan is reached by a seller, a listing, a publication, and the closing of the seller`() {
        val spec = file("src/test/resources/witness/sweep-published.velle")
        val target = WitnessTarget("the sweep fires for a listing that is published") { before, _, result ->
            result.firings.any { it.rule == "SweepOrphans" && before.record(it.record)?.values?.get("isDraft") == ExBool(false) }
        }
        val found = assertIs<WitnessResult.Found>(search(spec, target, null, scheduled = false), "no witness")
        val words = (found.steps.map { it.text } + found.finalStep).joinToString("\n")
        // The act Listing may be committed already published (the field isDraft is an input), so the publication is not required on the way.
        val order = listOf("act Seller", "act Listing", "act CloseAccount").map { words.indexOf(it) }
        assertTrue(order.all { it >= 0 } && order == order.sorted(), words)
        assertTrue(found.steps.last().state.records.any { it.shape == "Listing" && it.values["isDraft"] == ExBool(false) }, words)
    }

    @Test
    fun `the sweep of the mutant of the moderation example is reached the same way`() {
        val spec = file("mutants/moderation/mod-sweep-all-listings.velle")
        val target = WitnessTarget("the sweep fires for a listing that is published") { before, _, result ->
            result.firings.any { it.rule == "SweepOrphanedDrafts" && before.record(it.record)?.values?.get("isDraft") == ExBool(false) }
        }
        assertIs<WitnessResult.Found>(search(spec, target, null, scheduled = false))
        // In the original example the sweep only fires for a draft, so the same target is out of reach.
        val original = file("../examples/moderation/moderation.velle")
        val none = search(original, WitnessTarget("the sweep fires for a listing that is published") { before, _, result ->
            result.firings.any { it.rule == "SweepOrphanedDrafts" && before.record(it.record)?.values?.get("isDraft") == ExBool(false) }
        }, null, scheduled = false, millis = 3_000)
        assertTrue(none !is WitnessResult.Found, none.report())
    }

    // ── Findings of the checker ──

    @Test
    fun `mem-flag-offbyone - the scheduled error for ApplyCharge has a witness`() {
        val spec = file("mutants/membership/mem-flag-offbyone.velle")
        val finding = findingsOf(spec, "mem-flag-offbyone").single { it.rule == "ApplyCharge" && it.kind == RefusalKind.SCHEDULED_ERROR }
        val result = search(spec, WitnessTarget.forFinding(finding.rule, finding.constraint, scheduled = true), finding.witnessExample, scheduled = true)
        val found = assertIs<WitnessResult.Found>(result, result.report())
        // The last transaction is a run of the real rules, and the constraint of the finding is broken by it.
        assertTrue("4: never" in found.finalRun && "ApplyCharge" in found.finalRun, found.finalRun)
        assertTrue(found.length >= 3, result.report())
    }

    @Test
    fun `mem-open-guard-dropped - ApplyCharge is no longer a finding once the rules' facts are proven`() {
        val spec = file("mutants/membership/mem-open-guard-dropped.velle")
        // Without the proven facts the tableau raised a false alarm for ApplyCharge. With the facts, no rule has a finding at all.
        assertTrue(findingsOf(spec, "mem-open-guard-dropped").none { it.rule == "ApplyCharge" && it.kind != RefusalKind.SAFE }, "ApplyCharge still has a finding")
    }

    @Test
    fun `subscription-overdraw - the scheduled error for Renew has a witness`() {
        val spec = file("examples/subscription-overdraw.velle")
        val finding = findingsOf(spec, "subscription-overdraw").single { it.kind == RefusalKind.SCHEDULED_ERROR }
        val result = search(spec, WitnessTarget.forFinding(finding.rule, finding.constraint, scheduled = true), finding.witnessExample, scheduled = true)
        assertIs<WitnessResult.Found>(result, result.report())
    }

    // ── Seeds, the door, and rollbacks ──

    private val gadgets = """
        shape Gadget { weight: integer }
        never (Gadget where weight < 0)
        transient act Use { gadget: one Gadget }
        rule Apply when Use { gadget.weight = gadget.weight - 1 }
    """

    @Test
    fun `a record from outside Velle is seeded, and a seed that breaks a constraint is not allowed`() {
        val spec = inline(gadgets)
        val target = WitnessTarget.forFinding("Apply", "1: never (Gadget where weight < 0)", scheduled = false)
        val found = assertIs<WitnessResult.Found>(search(spec, target, null, scheduled = false))
        assertTrue(found.steps.first().text.startsWith("seed Gadget"), found.report())
        // No state on the way holds a gadget with a negative weight.
        for (step in found.steps) assertTrue(step.state.records.none { (it.values["weight"] as? ExNumber)?.value?.signum() == -1 }, found.report())
    }

    @Test
    fun `an act that a refusal turns away at the door changes nothing`() {
        val spec = """
            transient act Poke { n: integer }
            never (Poke where n < 0)
            shape Cell { v: integer }
            rule Apply when Poke { Cell from { v: n } }
            never (Cell where v < -100)
        """
        val target = WitnessTarget("a cell below zero is created") { _, _, result ->
            result.state.records.any { it.shape == "Cell" && (it.values["v"] as? ExNumber)?.value?.signum() == -1 }
        }
        // Without the refusal, a poke of -1 creates a cell below zero.
        val open = spec.replace("never (Poke where n < 0)\n", "")
        assertIs<WitnessResult.Found>(search(inline(open), target, null, scheduled = false, millis = 3_000))
        // With the refusal, the door turns every such poke away.
        val closed = search(inline(spec), target, null, scheduled = false, millis = 3_000)
        assertTrue(closed !is WitnessResult.Found, closed.report())
    }

    @Test
    fun `a transaction that ends forbidden is rolled back and leaves the books as they were`() {
        // A Use of a gadget that weighs 0 would leave a weight below zero, so the transaction is rolled back. No saved state ever holds such a gadget.
        val spec = inline(
            """
            shape Gadget { weight: integer }
            never (Gadget where weight < 0)
            transient act Use { gadget: one Gadget }
            rule Apply when Use { gadget.weight = gadget.weight - 1 }
            shape Mark { n: integer }
            transient act Touch { n: integer }
            rule Note when Touch { Mark from { n: n } }
            """,
        )
        val target = WitnessTarget("a gadget goes below zero in a saved state") { _, _, result -> result.broken.isEmpty() && result.state.records.any { it.shape == "Gadget" && (it.values["weight"] as? ExNumber)?.value?.signum() == -1 } }
        val result = search(spec, target, null, scheduled = false, millis = 3_000)
        assertTrue(result !is WitnessResult.Found, result.report())
    }

    // ── The witness rule ──

    @Test
    fun `the witness rule - an error with a witness stays an error and carries the witness`() {
        val findings = ruledFindingsOf(file("mutants/bookings/bk-dropped-other-not-self.velle"), "bk-dropped-other-not-self")
        val book = findings.single { it.rule == "Book" && it.kind == RefusalKind.ERROR }
        val found = assertIs<WitnessResult.Found>(book.witnessSearch)
        assertTrue(found.proofLines().first().contains("act BookNow"), found.proofLines().toString())
        assertTrue(found.proofLines().any { "broken" in it }, found.proofLines().toString())
    }

    @Test
    fun `the witness rule - bk-dropped-other-not-self ApplyCancel is safe once the rules' facts are proven`() {
        // Every booking breaks constraint 1, so Book always rolls back and no booking is ever saved. The proven facts say so, and the finding that was true only vacuously is gone.
        val findings = ruledFindingsOf(file("mutants/bookings/bk-dropped-other-not-self.velle"), "bk-dropped-other-not-self")
        assertTrue(findings.none { it.rule == "ApplyCancel" && it.kind != RefusalKind.SAFE }, findings.map { "${it.rule} ${it.kind}" }.toString())
    }

    @Test
    fun `the witness rule - mem-open-guard-dropped ApplyCharge, the former false alarm, is safe`() {
        val findings = ruledFindingsOf(file("mutants/membership/mem-open-guard-dropped.velle"), "mem-open-guard-dropped")
        assertTrue(findings.none { it.kind == RefusalKind.SCHEDULED_ERROR || it.kind == RefusalKind.ERROR || it.kind == RefusalKind.COULD_NOT_TELL }, findings.map { "${it.rule} ${it.kind}" }.toString())
    }

    @Test
    fun `the witness rule - a real scheduled error keeps the kind`() {
        val findings = ruledFindingsOf(file("mutants/membership/mem-flag-offbyone.velle"), "mem-flag-offbyone")
        val charge = findings.single { it.rule == "ApplyCharge" && it.kind == RefusalKind.SCHEDULED_ERROR }
        assertIs<WitnessResult.Found>(charge.witnessSearch)
    }

    @Test
    fun `the witness rule - an error whose witness needs more steps than the limit is could not tell, and carries the step limit as its cause`() {
        // the witness of ApplyCharge takes at least three steps (the case above), so a limit of one step stops the search
        val spec = file("mutants/membership/mem-flag-offbyone.velle")
        val limited = Refusals(spec, WitnessBounds(maxSteps = 1, millis = 8_000)).run("mem-flag-offbyone").findings
            .single { finding -> finding.rule == "ApplyCharge" && finding.suspected == RefusalKind.SCHEDULED_ERROR }
        assertEquals(RefusalKind.COULD_NOT_TELL, limited.kind, limited.reason)
        val noWitness = assertIs<WitnessResult.NoWitness>(limited.witnessSearch)
        assertEquals(SearchStop.StepLimit(1), noWitness.stop)
        assertTrue("the limit of 1 steps" in limited.reason, limited.reason)
        // the report reads the cause, never the words of the reason
        assertEquals(CouldNotTellCause.WITNESS_STEP_LIMIT, limited.couldNotTellCause)
        assertTrue(RefusalReport.stoppedBySteps(SpecRefusals("mem-flag-offbyone", listOf(limited), emptyList(), 0)))
        val confirmed = ruledFindingsOf(spec, "mem-flag-offbyone").single { finding -> finding.rule == "ApplyCharge" && finding.kind == RefusalKind.SCHEDULED_ERROR }
        assertFalse(RefusalReport.stoppedBySteps(SpecRefusals("mem-flag-offbyone", listOf(confirmed), emptyList(), 0)))
    }

    // ── Actors ──

    private val staffed = """
        Role is one of "staff", "admin"
        shape Person { name: text
                       role: Role }
        shape Admin = Person where role == "admin"
        shape Gadget { weight: integer }
        never (Gadget where weight < 0)
        transient act Hire by Admin { name: text
                                      role: Role }
        rule Record when Hire { Person from { name: name, role: role } }
        transient act Use by Person { gadget: one Gadget }
        rule Apply when Use { gadget.weight = gadget.weight - 1 }
    """

    @Test
    fun `an actor is a record of the books, the first administrator is seeded, and the others are hired`() {
        val spec = inline(staffed)
        val target = WitnessTarget.forFinding("Apply", "1: never (Gadget where weight < 0)", scheduled = false)
        val found = assertIs<WitnessResult.Found>(search(spec, target, null, scheduled = false))
        val steps = (found.steps.map { it.text } + found.finalStep)
        // The only Person that the books can start with is a seeded administrator, and the final act names a person as its actor.
        assertTrue(steps.any { it.startsWith("seed Person") && "role=\"admin\"" in it }, steps.toString())
        assertTrue("actor=#" in found.finalStep, found.finalStep)
    }

    @Test
    fun `an act that a role gate guards is committed only by a person inside the role`() {
        // Person has no creator, so the books may seed people of either role, and the gate of Use allows only an administrator to commit the act.
        val spec = inline(
            """
            Role is one of "staff", "admin"
            shape Person { name: text
                           role: Role }
            shape Admin = Person where role == "admin"
            shape Gadget { weight: integer }
            never (Gadget where weight < 0)
            transient act Use by Admin { gadget: one Gadget }
            rule Apply when Use { gadget.weight = gadget.weight - 1 }
            """,
        )
        val target = WitnessTarget.forFinding("Apply", "1: never (Gadget where weight < 0)", scheduled = false)
        val found = assertIs<WitnessResult.Found>(search(spec, target, null, scheduled = false))
        val actor = Regex("actor=#(\\d+)").find(found.finalStep)!!.groupValues[1].toInt()
        assertEquals(ExText("admin"), found.before.record(actor)!!.values["role"], found.report())
    }

    @Test
    fun `a shape that a tick creates is not seeded as an actor`() {
        // Person records come from a tick, so no seed is allowed: the search must wait for the tick to create the person.
        val spec = inline(
            """
            Role is one of "staff", "admin"
            shape Person { name: text }
            shape Gadget { weight: integer }
            never (Gadget where weight < 0)
            shape Seed { n: integer }
            transient act Use by Person { gadget: one Gadget }
            rule Apply when Use { gadget.weight = gadget.weight - 1 }
            rule Grow when Seed on Daily { Person from { name: "p" } }
            """,
        )
        val target = WitnessTarget("a person exists") { _, _, result -> result.state.records.any { it.shape == "Person" } }
        val found = assertIs<WitnessResult.Found>(search(spec, target, null, scheduled = false, millis = 3_000))
        assertTrue(found.steps.none { it.text.startsWith("seed Person") } && !found.finalStep.startsWith("seed Person"), found.report())
    }

    // ── A rule that the run cannot follow ──

    /** Two rules whose names share a beginning: the run follows `Apply`, and cannot follow the `for each` block of `ApplyPacking`. */
    private val rulesSharingABeginning = """
        shape Gadget { weight: integer }
        shape Box { gadgets: many Gadget }
        transient act Use { gadget: one Gadget }
        transient act Pack { box: one Box }
        rule Apply when Use { gadget.weight = gadget.weight - 1 }
        rule ApplyPacking when Pack {
            for each gadget in box.gadgets {
                gadget.weight = 0
            }
        }
        """

    /** A target that no transaction meets, so that the search ends by saying why it found nothing. */
    private val unreachable = WitnessTarget("no transaction meets this target") { _, _, _ -> false }

    @Test
    fun `a search whose own rule cannot be followed by the run says that the rule cannot be run`() {
        val result = search(inline(rulesSharingABeginning), unreachable, null, scheduled = false, millis = 2_000, rule = "ApplyPacking")
        val cannotSearch = assertIs<WitnessResult.CannotSearch>(result, result.report())
        assertTrue("a rule on the way to the target cannot be run" in cannotSearch.reason && "ApplyPacking" in cannotSearch.reason, cannotSearch.reason)
    }

    @Test
    fun `a rule that the run cannot follow does not block the search of another rule whose name the first one begins with`() {
        // the reason names ApplyPacking, whose name holds the text Apply; the search for Apply reads the rule that the reason is about, not its words
        val result = search(inline(rulesSharingABeginning), unreachable, null, scheduled = false, millis = 2_000, rule = "Apply")
        assertIs<WitnessResult.NoWitness>(result, result.report())
    }
}
