package velle.conditionsolver.tableau

import velle.conditionsolver.conditions.Conditions
import velle.conditionsolver.loadModel
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import velle.Model
import velle.Parser

class TableauTest {
    private val base = """
        act Invoice {
          total: decimal
        }
        act Payment {
          invoice: one Invoice
          amount: decimal
        }
        act Thing {
          flag: boolean
        }
    """.trimIndent()

    /** The verdict for `shape Probe = <shape> where <predicate>` over [spec], on the expanded refinement. */
    private fun probe(shape: String, predicate: String, spec: String = base): Verdict {
        val conditions = Conditions(Model(Parser.parse("$spec\nshape Probe = $shape where $predicate")))
        val condition = conditions.expanded(conditions.refinement("Probe")!!.condition)
        return Tableau(conditions).canHold(shape, condition)
    }

    private fun load(path: String) = Conditions(loadModel(File(path)))
    private val billing by lazy { load("../examples/billing/billing.velle") }
    private val bookings by lazy { load("../examples/bookings/bookings.velle") }

    @Test
    fun `invoice with an approved refund is possible, as a chain of four nodes`() {
        val conditions = load("src/test/resources/conditionsolver/test.velle")
        val condition = conditions.expanded(conditions.refinement("InvoiceWithApprovedRefund")!!.condition)
        val verdict = assertIs<Verdict.Possible>(Tableau(conditions).canHold("Invoice", condition))
        assertEquals(listOf("Invoice", "Payment", "Refund", "Approval"), verdict.sketch.nodes.map { it.shape })
        val chain = verdict.sketch.edges.map { Triple(it.from, it.field, it.to) }
        val names = verdict.sketch.nodes.map { it.name }
        assertEquals(
            listOf(
                Triple(names[1], "invoice", names[0]),
                Triple(names[2], "payment", names[1]),
                Triple(names[3], "refund", names[2]),
            ),
            chain,
        )
    }

    @Test
    fun `no payments and a large payment cannot both hold`() {
        val verdict = assertIs<Verdict.Contradictory>(probe("Invoice", "count(payments) == 0 and count(payments where amount > 5) > 0"))
        println("Explanation for no payments: ${verdict.explanation.joinToString(" ")}")
    }

    private fun dueChange(cs: Conditions, name: String) = cs.expanded(cs.refinement(name)!!.condition)

    @Test
    fun `billing applicable and refused due changes exclude each other`() {
        val tableau = Tableau(billing)
        val applicable = dueChange(billing, "ApplicableDueChange")
        val refused = dueChange(billing, "RefusedDueChange")
        val verdict = assertIs<Verdict.Contradictory>(tableau.canAllHold("ChangeDueDate", listOf(applicable, refused)))
        val text = verdict.explanation.joinToString(" ")
        println("Explanation for the two due changes: $text")
        assertTrue("IssuedInvoice" in text, text)
        assertTrue("this.invoice" in text, text)
        assertNotEquals(Verdict.Contradictory::class, tableau.canHold("ChangeDueDate", applicable)::class)
        assertNotEquals(Verdict.Contradictory::class, tableau.canHold("ChangeDueDate", refused)::class)
    }

    @Test
    fun `two payments and at most one payment need distinctness`() {
        val verdict = assertIs<Verdict.Contradictory>(probe("Invoice", "count(payments) >= 2 and count(payments) <= 1"))
        println("Explanation for distinctness: ${verdict.explanation.joinToString(" ")}")
    }

    private val mixed = "count(payments where amount > 5) >= 1 and count(payments where not (amount > 5)) >= 1"

    @Test
    fun `two payments that must merge then clash`() {
        val verdict = assertIs<Verdict.Contradictory>(probe("Invoice", "$mixed and count(payments) <= 1"))
        println("Explanation for the merge: ${verdict.explanation.joinToString(" ")}")
    }

    @Test
    fun `room for two payments is not a contradiction`() {
        val verdict = probe("Invoice", "$mixed and count(payments) <= 2")
        assertNotEquals(Verdict.Contradictory::class, verdict::class)
    }

    @Test
    fun `a flag cannot be both true and false`() {
        assertIs<Verdict.Contradictory>(probe("Thing", "flag and not flag"))
    }

    @Test
    fun `bookings Unserved alone is not a contradiction`() {
        val verdict = Tableau(bookings).canHold("Waitlist", dueChange(bookings, "Unserved"))
        assertNotEquals(Verdict.Contradictory::class, verdict::class)
    }

    private val members = """
        act Member {
          name: text
          mentor: one Member?
        }
        shape Anyone = Member where count(Member where name == "x") >= 0
    """.trimIndent()

    @Test
    fun `a member with no mentor is not in Anyone-negated contradiction`() {
        // Every member with no mentor meets "not (mentor is Anyone)", because an absent record is in no refinement.
        val verdict = probe("Member", "not (mentor is Anyone)", members)
        assertNotEquals(Verdict.Contradictory::class, verdict::class, verdict.lines().joinToString("\n"))
    }

    @Test
    fun `an absent mentor cannot be in Anyone`() {
        val verdict = assertIs<Verdict.Contradictory>(probe("Member", "mentor is none and mentor is Anyone", members))
        println("Explanation for an absent mentor: ${verdict.explanation.joinToString(" ")}")
    }

    @Test
    fun `a present mentor is in Anyone, so the negation clashes`() {
        val verdict = assertIs<Verdict.Contradictory>(probe("Member", "mentor is some and not (mentor is Anyone)", members))
        println("Explanation for a present mentor: ${verdict.explanation.joinToString(" ")}")
    }

    @Test
    fun `members of an absent mentor`() {
        // With the mentor present, the first part fails. With the mentor absent, the collection of the absent mentor is empty.
        val atLeast = assertIs<Verdict.Contradictory>(
            probe("Member", "not (mentor is Anyone) and count(mentor.members) >= 1", members),
        )
        println("Explanation for members of an absent mentor: ${atLeast.explanation.joinToString(" ")}")
        // At most one member is met by the empty collection of an absent mentor, so the case with no mentor survives.
        val atMost = probe("Member", "not (mentor is Anyone) and count(mentor.members) <= 1", members)
        assertNotEquals(Verdict.Contradictory::class, atMost::class)
    }

    @Test
    fun `numbers that are equal by value do not clash`() {
        assertNotEquals(Verdict.Contradictory::class, probe("Payment", "amount == 5 and amount == 5.0")::class)
        assertIs<Verdict.Contradictory>(probe("Payment", "amount == 5 and amount == 6"))
    }

    @Test
    fun `sweep over every example spec`() {
        val counts = sortedMapOf<String, Int>()
        val contradictions = mutableListOf<String>()
        val skipped = mutableListOf<String>()
        val specs = File("../examples").walkTopDown().filter { it.extension == "velle" }.sorted().toList()
        assertTrue(specs.isNotEmpty())
        for (spec in specs) {
            val conditions = try { load(spec.path) } catch (exception: Exception) {
                skipped.add("${spec.name}: ${exception.message?.lineSequence()?.firstOrNull()}")
                continue
            }
            sweepOneSpec(conditions, spec.name, counts, contradictions)
        }
        println("Sweep over ${specs.size} specs: $counts")
        if (skipped.isNotEmpty()) println("Specs that did not load: $skipped")
        contradictions.forEach { println("CONTRADICTORY: $it") }
        // A spec under velle/examples is expected to have no contradictory refinement or rule, so a Contradictory verdict is a bug in the reasoner.
        assertTrue(contradictions.isEmpty(), contradictions.joinToString("\n"))
    }

    /**
     * Asks the tableau about every refinement and every rule of one spec. Each verdict adds one to [counts] under the kind of the verdict,
     * and each contradictory verdict adds a line to [contradictions] that names the spec, the refinement or rule, and the explanation.
     */
    private fun sweepOneSpec(conditions: Conditions, specName: String, counts: MutableMap<String, Int>, contradictions: MutableList<String>) {
        val tableau = Tableau(conditions)
        val items = conditions.refinements.map { Triple("refinement ${it.name}", it.bases, it.condition) } +
            conditions.rules.map { Triple("rule ${it.name}", it.bases, it.condition) }
        for ((label, bases, condition) in items) {
            val shape = bases.firstOrNull() ?: continue
            val verdict = tableau.canHold(shape, conditions.expanded(condition))
            counts.merge(verdict.kind, 1, Int::plus)
            if (verdict is Verdict.Contradictory) {
                contradictions.add("$specName $label\n" + verdict.explanation.joinToString("\n") { "    $it" })
            }
        }
    }
}
