package velle.conditionsolver.tableau

import org.junit.jupiter.api.Tag
import velle.conditionsolver.conditions.Conditions
import velle.conditionsolver.loadModel
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import velle.Model
import velle.Parser

/**
 * Tests of the check for a required field that a rule fills with a selection (Reference section 14, "A required field given an absent value"). When the selection matches
 * nothing, the value is absent and the firing fails. The check asks whether the trigger of the rule can hold together with an empty selection in the state that the firing reads,
 * with the prohibitions and the proven facts assumed. See RequiredFields.kt.
 */
class RequiredFieldTest {
    private fun file(path: String) = Conditions(loadModel(File(path)), readHeld = true)
    private fun inline(spec: String) = Conditions(Model(Parser.parse(spec.trimIndent())))
    private fun witnessed(conditions: Conditions, name: String, millis: Long = 8_000) = Refusals(conditions, WitnessBounds(millis = millis)).run(name)

    // ── The membership spec ──

    @Test
    fun `the original membership spec is safe because a delinquent member holds an open flag`() {
        val result = Refusals(file("../examples/membership/membership.velle"), witness = null).run("membership")
        val fill = result.fills.single { it.rule == "CloseDelinquencyEpisode" }
        assertEquals(FillAnswer.SAFE, fill.answer, fill.reason)
        // The answer rests on the facts that the rules keep together: a settled-only fact (the member who leaves Delinquent held a flag at the start of the transaction).
        assertTrue(result.facts.proven.any { it.text.contains("Delinquent") }, result.facts.proven.map { it.text }.toString())
        assertTrue(fill.reason.contains("starts with"), fill.reason)
    }

    @Test
    fun `without the facts the same question is not safe, so the fact is what makes the original safe`() {
        val conditions = file("../examples/membership/membership.velle")
        val noFacts = Refusals(conditions, witness = null).also { it.findFacts = false }.run("membership")
        assertTrue(noFacts.fills.single { it.rule == "CloseDelinquencyEpisode" }.answer != FillAnswer.SAFE)
    }

    @Tag("slow")
    @Test
    fun `the mutant with the trigger of Open narrowed is caught, with a witness`() {
        val result = witnessed(file("src/test/resources/conditionsolver/mutants/membership/mem-open-trigger-narrowed.velle"), "mutant", 15_000)
        val fill = result.fills.single { it.rule == "CloseDelinquencyEpisode" }
        // Some firing of CloseDelinquencyEpisode finds a flag (a member below -100 holds one), but the firing is reached from ApplyDeposit, which fires after commit.
        // The transaction of such a start is undone and the start fails again at its next try, so the strict test applies: one failing firing is an error.
        assertEquals(FillAnswer.SCHEDULED_ERROR, fill.answer, fill.reason)
        assertTrue(fill.reason.contains("The transaction is started by the schedule rule ApplyDeposit"), fill.reason)
        val witness = assertIs<WitnessResult.Found>(fill.search, fill.reason)
        assertTrue(witness.finalRun.contains("the firing of CloseDelinquencyEpisode fails"), witness.finalRun)
    }

    // ── Small specs ──

    private val header = """
        act Account { owner: text }
        act Reading { account: one Account
                      value: integer }
        shape Summary { account: one Account
                        lastValue: integer }
    """

    @Test
    fun `a scheduled rule that fills a required field with an unguarded selection is an error, with a witness`() {
        val spec = header + """
            rule Summarize when (Account where not exists (Summary where account == this)) on Nightly {
                Summary from { account: this, lastValue: latest(Reading where account == this by value).value }
            }
        """
        val fill = witnessed(inline(spec), "unguarded").fills.single()
        assertEquals(FillAnswer.SCHEDULED_ERROR, fill.answer, fill.reason)
        val witness = assertIs<WitnessResult.Found>(fill.search)
        assertTrue(witness.proofLines().joinToString("\n").contains("the required field Summary.lastValue is given an absent value"), witness.proofLines().toString())
    }

    @Test
    fun `the same rule with the guard that shows the selection to match is safe`() {
        val spec = header + """
            rule Summarize when (Account where exists (Reading where account == this) and not exists (Summary where account == this)) on Nightly {
                Summary from { account: this, lastValue: latest(Reading where account == this by value).value }
            }
        """
        val fill = witnessed(inline(spec), "guarded").fills.single()
        assertEquals(FillAnswer.SAFE, fill.answer, fill.reason)
    }

    @Test
    fun `a guard inside the value itself, an if with the same collection, is safe`() {
        val spec = header + """
            rule Summarize when (Account where not exists (Summary where account == this)) on Nightly {
                Summary from { account: this,
                               lastValue: if exists (Reading where account == this) then latest(Reading where account == this by value).value else 0 }
            }
        """
        assertEquals(FillAnswer.SAFE, witnessed(inline(spec), "if-guard").fills.single().answer)
    }

    @Test
    fun `a rule with only after commit gets the normal test, so the answer is neutral`() {
        val spec = header + """
            shape Closing { account: one Account }
            rule Summarize when Closing after commit {
                Summary from { account: account, lastValue: latest(Reading where account == this.account by value).value }
            }
            act Close { account: one Account }
            rule Begin when Close { Closing from { account: account } }
        """
        val fill = witnessed(inline(spec), "after-commit").fills.single()
        assertEquals(FillAnswer.REFUSED_AT_END, fill.answer, fill.reason)
        assertIs<WitnessResult.Found>(fill.search)
        assertTrue(fill.reason.contains("the result of the act reports the failure"), fill.reason)
        assertTrue(!fill.reason.contains("comes back refused"), fill.reason)
    }

    @Test
    fun `a rule in the transaction of an act that finds a match for some inputs is neutral`() {
        val spec = header + """
            transient act Close { account: one Account }
            rule Summarize when Close {
                Summary from { account: account, lastValue: latest(Reading where account == this.account by value).value }
            }
        """
        val fill = witnessed(inline(spec), "act").fills.single()
        assertEquals(FillAnswer.REFUSED_AT_END, fill.answer, fill.reason)
        assertTrue(fill.reason.contains("the commit is undone and the act comes back refused"), fill.reason)
        assertIs<WitnessResult.Found>(fill.search)
    }

    @Test
    fun `a refusal at the door that demands a reading makes the same rule safe`() {
        val spec = header + """
            transient act Close { account: one Account }
            never (Close where not exists (Reading where account == this.account))
            rule Summarize when Close {
                Summary from { account: account, lastValue: latest(Reading where account == this.account by value).value }
            }
        """
        val fill = witnessed(inline(spec), "door").fills.single()
        assertEquals(FillAnswer.SAFE, fill.answer, fill.reason)
    }

    @Test
    fun `an error needs a witness, so the tableau alone says error and a search that finds nothing turns the answer into could not tell`() {
        val spec = header + """
            rule Summarize when (Account where not exists (Summary where account == this)) on Nightly {
                Summary from { account: this, lastValue: latest(Reading where account == this by value).value }
            }
        """
        val tableau = Refusals(inline(spec), witness = null).run("tableau").fills.single()
        assertEquals(FillAnswer.SCHEDULED_ERROR, tableau.answer)
        assertNull(tableau.search)
        // A search that may take no step reaches no failing firing, so the answer is could not tell, with the kind that the tableau suspected.
        val ruled = Refusals(inline(spec), WitnessBounds(maxSteps = 0, millis = 2_000)).run("no-steps").fills.single()
        assertEquals(FillAnswer.COULD_NOT_TELL, ruled.answer, ruled.reason)
        assertEquals(FillAnswer.SCHEDULED_ERROR, ruled.suspected)
        assertTrue(ruled.reason.contains("only when the witness search finds"), ruled.reason)
    }

    // ── A firing in the middle of a transaction that a schedule started ──

    private val nightly = """
        act Account { owner: text }
        act Reading { account: one Account
                      value: integer }
        shape Closing { account: one Account }
        shape Summary { account: one Account
                        lastValue: integer }
        rule Summarize when Closing {
            Summary from { account: account, lastValue: latest(Reading where account == this.account by value).value }
        }
    """

    @Test
    fun `a failing fill in a transaction that a schedule started is a scheduled error, and the words name the schedule and the undone transaction`() {
        val spec = nightly + """
            rule CloseNightly when (Account where not exists (Closing where account == this)) on Nightly { Closing from { account: this } }
        """
        val fill = witnessed(inline(spec), "nightly").fills.single()
        assertEquals(FillAnswer.SCHEDULED_ERROR, fill.answer, fill.reason)
        assertIs<WitnessResult.Found>(fill.search, fill.reason)
        assertTrue(fill.reason.contains("started by the schedule rule CloseNightly"), fill.reason)
        assertTrue(fill.reason.contains("The whole transaction is undone"), fill.reason)
        assertTrue(fill.reason.contains("fails again at its next try"), fill.reason)
        assertTrue(!fill.reason.contains("comes back refused"), fill.reason)
    }

    @Test
    fun `the same schedule with a guard that demands a reading is safe`() {
        val spec = nightly + """
            rule CloseNightly when (Account where exists (Reading where account == this) and not exists (Closing where account == this)) on Nightly { Closing from { account: this } }
        """
        assertEquals(FillAnswer.SAFE, witnessed(inline(spec), "nightly-guarded").fills.single().answer)
    }

    @Test
    fun `a failing fill in a transaction that a rule with only after commit started gets the normal test`() {
        val spec = nightly + """
            shape Request { account: one Account }
            rule CloseLater when Request after commit { Closing from { account: account } }
            act Ask { account: one Account }
            rule Begin when Ask { Request from { account: account } }
        """
        val fill = witnessed(inline(spec), "after-commit-start").fills.single()
        assertEquals(FillAnswer.REFUSED_AT_END, fill.answer, fill.reason)
        assertTrue(fill.reason.contains("the rule CloseLater, which fires after commit"), fill.reason)
        assertTrue(fill.reason.contains("the result of the act reports the failure"), fill.reason)
        assertTrue(!fill.reason.contains("comes back refused"), fill.reason)
    }

    @Test
    fun `a fill reached only from the start of an act stays neutral`() {
        val spec = nightly + """
            transient act Close { account: one Account }
            rule CloseNow when Close { Closing from { account: account } }
            rule Seed when (Account where not exists (Closing where account == this)) on Nightly { Closing from { account: this } }
            never (Reading where value < 0)
        """
        // The schedule rule Seed also reaches Summarize, so this spec is strict. The act-only version follows.
        assertEquals(FillAnswer.SCHEDULED_ERROR, witnessed(inline(spec), "both").fills.single().answer)
        val actOnly = nightly + """
            transient act Close { account: one Account }
            rule CloseNow when Close { Closing from { account: account } }
        """
        val fill = witnessed(inline(actOnly), "act-only").fills.single()
        assertEquals(FillAnswer.REFUSED_AT_END, fill.answer, fill.reason)
        assertTrue(fill.reason.contains("comes back refused"), fill.reason)
    }

    // ── A field that starts with `initially` ──

    private val initial = """
        act Account { owner: text }
        act Reading { account: one Account
                      value: integer }
        shape Summary { account: one Account
                        lastValue: integer initially latest(account.readings by value).value }
    """

    @Test
    fun `a required initially that reads through an unguarded selection is held to the same rule`() {
        val spec = initial + """
            rule Summarize when (Account where not exists (Summary where account == this)) on Nightly {
                Summary from { account: this }
            }
        """
        val fill = witnessed(inline(spec), "initially").fills.single()
        assertEquals("lastValue", fill.field)
        assertEquals(FillAnswer.SCHEDULED_ERROR, fill.answer, fill.reason)
        assertIs<WitnessResult.Found>(fill.search)
    }

    @Test
    fun `a required initially with a guard in the default is safe`() {
        val spec = """
            act Account { owner: text }
            act Reading { account: one Account
                          value: integer }
            shape Summary { account: one Account
                            lastValue: integer initially if exists (account.readings) then latest(account.readings by value).value else 0 }
            rule Summarize when (Account where not exists (Summary where account == this)) on Nightly {
                Summary from { account: this }
            }
        """
        assertEquals(FillAnswer.SAFE, witnessed(inline(spec), "initially-guarded").fills.single().answer)
    }

    // ── An assignment ──

    @Test
    fun `an assignment of an unguarded selection to a required field is asked the same way`() {
        val spec = """
            act Account { owner: text
                          lastValue: integer initially 0 }
            act Reading { account: one Account
                          value: integer }
            rule Refresh when Account on Nightly {
                this.lastValue = latest(Reading where account == this by value).value
            }
        """
        val fill = witnessed(inline(spec), "assign").fills.single()
        assertEquals("lastValue", fill.field)
        assertEquals(FillAnswer.SCHEDULED_ERROR, fill.answer, fill.reason)
    }

    @Test
    fun `a spec with no selection in a required field has no fill`() {
        assertTrue(Refusals(file("../examples/billing/billing.velle"), witness = null).run("billing").fills.isEmpty())
    }
}
