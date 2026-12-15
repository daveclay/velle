package velle.conditionsolver.tableau

import velle.conditionsolver.conditions.Conditions
import kotlin.test.Test
import kotlin.test.assertEquals
import velle.conditionsolver.conditions.unresolvedReasons
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import velle.Model
import velle.Parser

/**
 * Tests for the reading of unresolved parts, `latest(...)`, conditional values, and a collection with several bindings.
 * Every spec is written inline.
 */
class ExpressionFormsTest {
    private fun conditions(spec: String) = Conditions(Model(Parser.parse(spec)))

    /** The verdict for `shape Probe = <shape> where <predicate>` over [spec]. */
    private fun probe(spec: String, shape: String, predicate: String): Verdict {
        val probeConditions = conditions("$spec\nshape Probe = $shape where $predicate")
        return Tableau(probeConditions).canHold(shape, probeConditions.expanded(probeConditions.refinement("Probe")!!.condition))
    }

    private fun show(verdict: Verdict) = verdict.lines().joinToString("\n")

    // ── Unresolved parts never give Possible ────────────────────────────────

    /**
     * `Paired` counts pairs, which the resolver leaves unresolved (a count over several bindings). The real meaning of the
     * definition is impossible: no tag has a weight above 5 and below 3. A tableau that treated the name `Paired` as a
     * fact it understands would call `this is Paired` possible.
     */
    private val unresolvedSpec = """
        act Owner {
          tags: many Tag
        }
        act Tag {
          weight: integer
        }
        act Gadget {
          owner: one Owner
          tags: many Tag
          size: integer
          flagged: boolean = count(tags as a, owner.tags as b where a.weight > 5 and a.weight < 3) > 0
          score: integer = count(tags as a, owner.tags as b where a.weight > 5 and a.weight < 3)
        }
        shape Paired = Gadget where count(tags as a, owner.tags as b where a.weight > 5 and a.weight < 3) > 0
    """.trimIndent()

    private fun assertNotPossible(verdict: Verdict) {
        assertTrue(verdict !is Verdict.Possible, "a branch that relies on an unresolved part must not be Possible:\n${show(verdict)}")
    }

    private fun assertBlockedByUnresolved(verdict: Verdict) {
        val found = assertIs<Verdict.NoClashFound>(verdict, show(verdict))
        assertTrue(found.blockers.isNotEmpty(), "the unresolved part should be listed as a blocker:\n${show(verdict)}")
        assertTrue(found.opaque.any { "could not be read" in it }, "the blocker should say that a part could not be read:\n${show(verdict)}")
    }

    @Test
    fun `membership in a refinement whose definition is unresolved is not possible, only unsettled`() {
        val verdict = probe(unresolvedSpec, "Gadget", "this is Paired")
        assertNotPossible(verdict)
        assertBlockedByUnresolved(verdict)
    }

    @Test
    fun `not being in a refinement whose definition is unresolved is not possible either`() {
        assertBlockedByUnresolved(probe(unresolvedSpec, "Gadget", "not (this is Paired)"))
    }

    @Test
    fun `a refinement with an unresolved definition, together with a condition the real meaning would contradict`() {
        val verdict = probe(unresolvedSpec, "Gadget", "this is Paired and size > 5")
        assertBlockedByUnresolved(verdict)
    }

    @Test
    fun `a boolean derived property whose definition is unresolved is not possible, only unsettled`() {
        assertBlockedByUnresolved(probe(unresolvedSpec, "Gadget", "flagged"))
        assertBlockedByUnresolved(probe(unresolvedSpec, "Gadget", "not flagged"))
    }

    @Test
    fun `a derived value whose definition is unresolved is not possible, only unsettled`() {
        assertBlockedByUnresolved(probe(unresolvedSpec, "Gadget", "score > 3"))
    }

    @Test
    fun `a branch that does not touch the unresolved part is still possible`() {
        assertIs<Verdict.Possible>(probe(unresolvedSpec, "Gadget", "size > 5"))
    }

    // ── latest(...) ─────────────────────────────────────────────────────────

    private val latestSpec = """
        act Attempt {
          note: text
          outcome: text = latest(responses by respondedOn).outcome
          top: integer = latest(responses by respondedOn).score
        }
        act Response {
          attempt: one Attempt
          outcome: text
          respondedOn: Date
          score: integer
        }
    """.trimIndent()

    private fun latestProbe(predicate: String) = probe(latestSpec, "Attempt", predicate)

    private fun assertContradictory(verdict: Verdict) = assertIs<Verdict.Contradictory>(verdict, show(verdict))

    @Test
    fun `the latest of an empty collection is absent, so an ordered comparison on it fails`() {
        println(assertContradictory(latestProbe("count(responses) == 0 and latest(responses by respondedOn).score > 0")).explanation)
        assertContradictory(latestProbe("responses is empty and latest(responses by respondedOn).score >= 0"))
        // An equality with an absent value does not hold against a present one either.
        assertContradictory(latestProbe("responses is empty and latest(responses by respondedOn).score == 3"))
    }

    @Test
    fun `a test that the latest is none holds exactly when the collection is empty`() {
        assertContradictory(latestProbe("latest(responses by respondedOn) is none and count(responses) >= 1"))
        assertContradictory(latestProbe("latest(responses by respondedOn) is some and responses is empty"))
        assertIs<Verdict.Possible>(latestProbe("latest(responses by respondedOn) is none and responses is empty"))
    }

    @Test
    fun `the latest is a member of the collection that no other member beats`() {
        // The latest response is on day 10 or later, yet no response is on day 10 or later.
        assertContradictory(latestProbe("latest(responses by score).score >= 10 and not exists (responses where score >= 10)"))
        // A member that is later than the latest cannot exist.
        assertContradictory(
            latestProbe("exists (responses where outcome == \"declined\" and score > 5) and latest(responses by score).score <= 5"),
        )
        // The first response is the one with the least date.
        assertContradictory(
            latestProbe("first(responses by score).score <= 3 and not exists (responses where score <= 3)"),
        )
    }

    @Test
    fun `a contradiction proved through latest, the latest is approved but every response is declined`() {
        val verdict = latestProbe("latest(responses by respondedOn).outcome == \"approved\" and not exists (responses where outcome != \"declined\")")
        println(assertContradictory(verdict).explanation)
    }

    @Test
    fun `two reads of the same latest denote one record, so reads that disagree are a contradiction`() {
        assertContradictory(latestProbe("latest(responses by respondedOn).outcome == \"approved\" and latest(responses by respondedOn).outcome == \"declined\""))
        // The derived property reads the same latest, so the property and a direct read cannot disagree.
        assertContradictory(latestProbe("outcome == \"approved\" and latest(responses by respondedOn).outcome == \"declined\""))
        // A different ordering names a different selection, so the two records may differ.
        assertIs<Verdict.Possible>(
            latestProbe("latest(responses by respondedOn).outcome == \"approved\" and latest(responses by score).outcome == \"declined\""),
        )
    }

    @Test
    fun `a possible answer through latest is checked by an example in which the latest wins without a tie`() {
        val possible = assertIs<Verdict.Possible>(latestProbe("exists (responses where outcome == \"declined\") and latest(responses by respondedOn).outcome == \"approved\""), "")
        val example = assertNotNull(possible.sketch.example, "the evaluator should have checked an example")
        val responses = example.records.filter { it.shape == "Response" }
        assertTrue(responses.size >= 2, example.toString())
        val approved = responses.single { (it.values["outcome"] as ExText).text == "approved" }
        val date = { response: ExampleRecord -> (response.values["respondedOn"] as ExDate).days }
        assertTrue(responses.filter { it !== approved }.all { date(it) < date(approved) }, "the approved response should be strictly the latest:\n$example")
        println(example)
    }

    @Test
    fun `the derived property that reads the latest can be used in a possible answer`() {
        val possible = assertIs<Verdict.Possible>(latestProbe("top > 3"), "")
        assertNotNull(possible.sketch.example)
        // The property and a direct read of the same latest are one value.
        assertContradictory(latestProbe("top > 5 and latest(responses by respondedOn).score < 3"))
    }

    // ── conditional values ──────────────────────────────────────────────────

    private val conditionalSpec = """
        act Gadget {
          kind: text
          price: integer
          bonus: integer?
          limit: integer = if kind == "pro" then 100 else 10
          extra: integer? = if kind == "pro" then bonus else 0
          tier: integer = if price > 50 then 3 else if price > 20 then 2 else 1
        }
    """.trimIndent()

    private fun gadget(predicate: String) = probe(conditionalSpec, "Gadget", predicate)

    @Test
    fun `a conditional value can take either arm`() {
        val pro = assertIs<Verdict.Possible>(gadget("limit > 50"), "")
        assertNotNull(pro.sketch.example)
        assertIs<Verdict.Possible>(gadget("limit < 50"))
        assertContradictory(gadget("limit > 50 and kind != \"pro\""))
        assertContradictory(gadget("limit < 50 and kind == \"pro\""))
    }

    @Test
    fun `a contradiction that needs both arms`() {
        // Neither 100 nor 10 is below 5, so the condition fails whichever arm applies.
        assertContradictory(gadget("limit < 5"))
        assertContradictory(gadget("limit > 100"))
        assertContradictory(gadget("limit == 50"))
    }

    @Test
    fun `a chain of else if has three arms`() {
        assertContradictory(gadget("tier == 3 and price < 30"))
        assertContradictory(gadget("tier == 1 and price > 20"))
        assertContradictory(gadget("tier == 4"))
        assertIs<Verdict.Possible>(gadget("tier == 2 and price == 30"))
    }

    @Test
    fun `a negated comparison with a conditional is split before it is negated`() {
        // `extra` is the bonus for a pro gadget, which may be absent, and 0 otherwise. Not being above 5 holds for an absent bonus.
        assertTrue(gadget("not (extra > 5) and kind == \"pro\" and bonus is none") !is Verdict.Contradictory)
        assertTrue(gadget("not (extra > 5) and kind != \"pro\"") !is Verdict.Contradictory)
        // A pro gadget with a bonus of 7 is above 5, so the negation fails.
        assertContradictory(gadget("not (extra > 5) and kind == \"pro\" and bonus > 7"))
        // And for a gadget that is not pro, `extra` is 0, which is not above 5, so the negation cannot fail there.
        assertContradictory(gadget("not (not (extra > 5)) and kind != \"pro\""))
    }

    @Test
    fun `a conditional inside arithmetic is split where the comparison reads it`() {
        assertContradictory(gadget("limit + 1 > 200"))
        assertContradictory(gadget("price + limit < 10 and price >= 0"))
        assertIs<Verdict.Possible>(gadget("price + limit == 105 and kind == \"pro\""))
    }

    @Test
    fun `a conditional used as a condition is read as its two cases`() {
        assertContradictory(gadget("(if kind == \"pro\" then price > 50 else price < 5) and price == 20"))
        assertIs<Verdict.Possible>(gadget("(if kind == \"pro\" then price > 50 else price < 5) and price == 70"))
    }

    // ── several bindings in one collection ──────────────────────────────────

    private val pairSpec = """
        act Ingredient {
          name: text
        }
        act Drug {
          ingredients: many Ingredient
        }
        act Patient {
          allergies: many Ingredient
        }
        act Rx {
          drug: one Drug
          patient: one Patient
        }
    """.trimIndent()

    private fun rx(predicate: String) = probe(pairSpec, "Rx", predicate)

    private val conflict = "exists (drug.ingredients as ing, patient.allergies as al where ing == al)"

    @Test
    fun `an exists over two bindings is possible, and the example shares one ingredient`() {
        val possible = assertIs<Verdict.Possible>(rx(conflict), "")
        val example = assertNotNull(possible.sketch.example, "the evaluator should have checked an example")
        println(example)
        val drug = example.records.single { it.shape == "Drug" }
        val patient = example.records.single { it.shape == "Patient" }
        assertTrue(drug.many.getValue("ingredients").intersect(patient.many.getValue("allergies").toSet()).isNotEmpty(), example.toString())
    }

    @Test
    fun `an exists over two bindings whose condition cannot hold is contradictory`() {
        // The shared ingredient cannot be named "x" and "y" at once.
        assertContradictory(rx("exists (drug.ingredients as ing, patient.allergies as al where ing == al and ing.name == \"x\" and al.name == \"y\")"))
        // Without the equality, two different ingredients may have the two names.
        assertIs<Verdict.Possible>(rx("exists (drug.ingredients as ing, patient.allergies as al where ing.name == \"x\" and al.name == \"y\")"))
    }

    @Test
    fun `not exists over two bindings is the negation of the nesting`() {
        assertContradictory(rx("$conflict and not $conflict"))
        assertTrue(rx("not $conflict") !is Verdict.Contradictory)
    }

    @Test
    fun `a count over two bindings counts pairs and stays unresolved, with a reason`() {
        val probeConditions = conditions("$pairSpec\nshape Probe = Rx where count(drug.ingredients as i, patient.allergies as a where i == a) > 0")
        val reasons = probeConditions.refinement("Probe")!!.condition.unresolvedReasons()
        assertTrue(reasons.any { "several bindings" in it && "pairs" in it }, reasons.toString())
        assertTrue(probe(pairSpec, "Rx", "count(drug.ingredients as i, patient.allergies as a where i == a) > 0") !is Verdict.Possible)
    }
}
