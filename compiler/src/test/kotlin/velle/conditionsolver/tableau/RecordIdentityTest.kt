package velle.conditionsolver.tableau

import velle.conditionsolver.conditions.Compare
import velle.conditionsolver.conditions.Condition
import velle.conditionsolver.conditions.Field
import velle.conditionsolver.conditions.InRefinement
import velle.conditionsolver.conditions.Not
import velle.conditionsolver.conditions.Value
import velle.conditionsolver.conditions.Conditions
import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import velle.Model
import velle.Parser

/** Tests of the reasoning about `==` and `!=` between records (see Equalities.kt), and of the example that shows such a comparison possible. */
class RecordIdentityTest {
    private val spec = """
        shape Drug { name: text }
        shape Pet { name: text }
        shape Member {
          name: text
          referrer: one Member?
          buddy: one Member
          drug: one Drug
          pet: one Pet?
        }
        shape Purchase {
          member: one Member
          other: one Member
          amount: integer
        }
    """.trimIndent()

    private val conditions = Conditions(Model(Parser.parse(spec)))

    private fun probe(shape: String, predicate: String): Verdict {
        val probeConditions = Conditions(Model(Parser.parse("$spec\nshape Probe = $shape where $predicate")))
        return Tableau(probeConditions).canHold(shape, probeConditions.expanded(probeConditions.refinement("Probe")!!.condition))
    }

    private fun explanation(verdict: Verdict): String =
        assertIs<Verdict.Contradictory>(verdict, verdict.lines().joinToString("\n")).explanation.joinToString(" ")

    private fun example(verdict: Verdict): Example {
        val possible = assertIs<Verdict.Possible>(verdict, verdict.lines().joinToString("\n"))
        assertNull(possible.sketch.unchecked, "the evaluator must confirm the example: ${possible.sketch.unchecked}")
        return assertNotNull(possible.sketch.example)
    }

    private fun Example.of(shape: String) = records.filter { it.shape == shape }

    // ── Clashes between records ─────────────────────────────────────────────

    @Test
    fun `two references that must be one record and different records clash`() {
        val text = explanation(probe("Purchase", "member == other and member != other"))
        assertTrue("this.member == this.other" in text && "this.member != this.other" in text, text)
        explanation(probe("Purchase", "member == other and not member == other"))
    }

    @Test
    fun `a disequality clashes through a chain of equalities`() {
        explanation(probe("Purchase", "member == other.buddy and other.buddy == other and member != other"))
        explanation(probe("Member", "buddy == buddy.buddy and buddy.buddy == buddy.buddy.buddy and buddy != buddy.buddy.buddy"))
        // Without the disequality that closes the chain, the three references are one record, which is its own buddy.
        val foundExample = example(probe("Member", "buddy == buddy.buddy and buddy.buddy == buddy.buddy.buddy"))
        assertEquals(2, foundExample.records.size, foundExample.toString())
        val friend = foundExample.records.last()
        assertEquals(friend.id, friend.links["buddy"], foundExample.toString())
    }

    @Test
    fun `fields that are read through two equal records are one value`() {
        explanation(probe("Purchase", "member == other and member.name == \"a\" and other.name == \"b\""))
        explanation(probe("Purchase", "member == other and member.name != other.name"))
        assertIs<Verdict.Possible>(probe("Purchase", "member != other and member.name == \"a\" and other.name == \"b\""))
    }

    @Test
    fun `records of different shapes are never the same record`() {
        val text = explanation(probe("Member", "drug == this"))
        assertTrue("different shapes" in text, text)
        // A disequality between two records of different shapes holds without any fact to keep.
        assertIs<Verdict.Possible>(probe("Member", "drug != this"))
    }

    @Test
    fun `a record is never equal to a record that is absent`() {
        explanation(probe("Member", "pet is none and pet == this"))
        explanation(probe("Member", "pet == this"))
        explanation(probe("Purchase", "member.referrer is none and member.referrer == member"))
        explanation(probe("Purchase", "member.referrer is none and other.referrer is some and member.referrer == other.referrer"))
    }

    // ── An optional link ────────────────────────────────────────────────────

    @Test
    fun `a disequality holds on an absent record, so the link can be absent`() {
        val foundExample = example(probe("Purchase", "member.referrer is none and member.referrer != member"))
        assertEquals(listOf(null), foundExample.of("Member").map { it.links["referrer"] }, foundExample.toString())
        val verdict = probe("Purchase", "not member.referrer == member")
        assertIs<Verdict.Possible>(verdict, verdict.lines().joinToString("\n"))
    }

    @Test
    fun `two absent records are equal, so a disequality between them clashes and an equality holds`() {
        explanation(probe("Purchase", "member.referrer is none and other.referrer is none and member.referrer != other.referrer"))
        explanation(probe("Purchase", "member.referrer is none and other.referrer is none and not member.referrer == other.referrer"))
        val verdict = probe("Purchase", "member.referrer is none and other.referrer is none and member.referrer == other.referrer")
        assertIs<Verdict.Possible>(verdict, verdict.lines().joinToString("\n"))
    }

    @Test
    fun `an optional record that is present can be the same record as another reference`() {
        val foundExample = example(probe("Member", "referrer is some and referrer == buddy"))
        val subject = foundExample.records.first()
        assertEquals(subject.links["referrer"], subject.links["buddy"], foundExample.toString())
        assertEquals(2, foundExample.records.size, foundExample.toString())
    }

    // ── The decision of the branch about an optional link ───────────────────

    /** A branch about a Member, and the comparison that the predicate writes, with `this` replaced by the root node and no field followed. */
    private fun leftover(predicate: String): Triple<Branch, Compare, Field> {
        val probeConditions = Conditions(Model(Parser.parse("$spec\nshape Probe = Member where $predicate")))
        val branch = Branch(probeConditions, 40, "Member", AbsentMembership.NOT_IN_ANY, ProhibitionSet(probeConditions, ProhibitionUse.ALL), null)
        val compare = branch.ground(probeConditions.expanded(probeConditions.refinement("Probe")!!.condition), branch.root) as Compare
        var at: Value = compare.left
        while (at is Field && at.of is Field) at = at.of
        return Triple(branch, compare, at as Field)
    }

    @Test
    fun `a leftover record field is read as absent only when the branch decided the link absent`() {
        for (predicate in listOf("referrer == this", "referrer.referrer == this")) {
            val (undecided, compare, link) = leftover(predicate)
            assertNull(ValueAnalysis(undecided).equalities.exactness(compare, false), "undecided link in: $predicate")
            assertFalse(ValueAnalysis(undecided).equalities.readsIdentity(compare), predicate)

            val (present, _, _) = leftover(predicate)
            present.decide(link, true)
            assertFalse(present.isDecidedAbsent(compare.left as Field), predicate)
            assertNull(ValueAnalysis(present).equalities.exactness(compare, false), "present link in: $predicate")
            assertFalse(ValueAnalysis(present).equalities.readsIdentity(compare), predicate)

            val (absent, _, _) = leftover(predicate)
            absent.decide(link, false)
            assertTrue(absent.isDecidedAbsent(compare.left as Field), predicate)
            assertEquals(true, ValueAnalysis(absent).equalities.exactness(compare, false), "absent link in: $predicate")
            assertTrue(ValueAnalysis(absent).equalities.readsIdentity(compare), predicate)
        }
    }

    @Test
    fun `the branch asks for the decision before an equality names the link, and clashes once the link is absent`() {
        val (undecided, compare, _) = leftover("referrer == this")
        assertFailsWith<NeedsPresence> { undecided.add(undecided.root.id, compare, "test", emptyList()) }
        val (absent, compare2, link) = leftover("referrer == this")
        absent.decide(link, false)
        // An absent record is never equal to the node, so the equality clashes once the branch recorded the decision.
        assertFailsWith<Clash> { absent.add(absent.root.id, compare2, "test", emptyList()); ValueAnalysis(absent).equalities.check() }
    }

    @Test
    fun `a record field that is not decided absent is not an absent record and gives no absent-record clash`() {
        val (undecided, compare, link) = leftover("referrer == this")
        val field = compare.left as Field
        // The grounded comparison leaves the field unfollowed, so the branch has not read the link yet.
        assertFalse(undecided.isAbsentRecord(field))
        assertFailsWith<NeedsPresence> { undecided.add(undecided.root.id, InRefinement(field, "Probe"), "test", emptyList()) }
        assertFailsWith<NeedsPresence> { undecided.add(undecided.root.id, Not(InRefinement(field, "Probe")), "test", emptyList()) }

        val (present, _, presentLink) = leftover("referrer == this")
        present.decide(presentLink, true)
        assertFalse(present.isAbsentRecord(field))
        // A link decided present is followed to a node, so neither requirement meets an absent record.
        present.add(present.root.id, InRefinement(field, "Probe"), "test", emptyList())
        val (present2, _, presentLink2) = leftover("referrer == this")
        present2.decide(presentLink2, true)
        present2.add(present2.root.id, Not(InRefinement(field, "Probe")), "test", emptyList())

        val (absent, _, _) = leftover("referrer == this")
        absent.decide(link, false)
        assertTrue(absent.isAbsentRecord(field))
        assertFailsWith<Clash> { absent.add(absent.root.id, InRefinement(field, "Probe"), "test", emptyList()) }
    }

    // ── Examples ────────────────────────────────────────────────────────────

    @Test
    fun `records that are forced equal are one record of the example`() {
        val foundExample = example(probe("Purchase", "member == other"))
        val purchase = foundExample.of("Purchase").single()
        assertEquals(purchase.links["member"], purchase.links["other"], foundExample.toString())
        assertEquals(1, foundExample.of("Member").size, foundExample.toString())
        // The negation of a disequality is an equality too.
        val negatedExample = example(probe("Purchase", "not (member != other)"))
        assertEquals(1, negatedExample.of("Member").size, negatedExample.toString())
    }

    @Test
    fun `records that are forced different are distinct records of the example`() {
        val foundExample = example(probe("Purchase", "member != other"))
        val purchase = foundExample.of("Purchase").single()
        assertTrue(purchase.links["member"] != purchase.links["other"], foundExample.toString())
        assertEquals(2, foundExample.of("Member").size, foundExample.toString())
        val negatedExample = example(probe("Purchase", "not member == other"))
        assertEquals(2, negatedExample.of("Member").size, negatedExample.toString())
    }

    // ── The independent evaluator ───────────────────────────────────────────

    private fun member(id: Int, referrer: Int?, buddy: Int) =
        ExampleRecord(id, "Member", "a member", mapOf("name" to ExText("m$id")), mapOf("referrer" to referrer, "buddy" to buddy, "drug" to 5))

    private fun holds(example: Example, condition: String): Boolean? {
        val probeConditions = Conditions(Model(Parser.parse("$spec\nshape Probe = Member where $condition")))
        val expanded: Condition = probeConditions.expanded(probeConditions.refinement("Probe")!!.condition)
        return Evaluator(probeConditions).holds(example, 0, expanded)
    }

    @Test
    fun `the evaluator compares records by identity, and an absent record equals only an absent record`() {
        val drug = ExampleRecord(5, "Drug", "a drug", mapOf("name" to ExText("d")))
        val example = Example(listOf(member(0, 1, 0), member(1, null, 0), drug))
        assertEquals(true, holds(example, "buddy == this"))
        assertEquals(false, holds(example, "buddy != this"))
        assertEquals(true, holds(example, "referrer != this"))
        assertEquals(false, holds(example, "referrer == this"))
        assertEquals(true, holds(example, "not referrer == buddy"))
        assertEquals(true, holds(example, "referrer.buddy == this"))
        // The second member has no referrer, and an absent record is not the member itself.
        val second = Example(listOf(member(1, null, 1), member(0, 1, 1), drug))
        assertEquals(true, holds(second, "referrer != this"))
        assertEquals(false, holds(second, "referrer == this"))
        assertEquals(true, holds(second, "referrer == referrer"))
    }
}
