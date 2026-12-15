package velle.conditionsolver.map

import org.junit.jupiter.api.Tag
import velle.conditionsolver.conditions.Conditions
import velle.conditionsolver.loadModel
import java.io.File
import velle.Model
import velle.Parser
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class RefinementMapTest {
    private val itemSpec = """
        act Item {
          amount: decimal
          flagged: boolean
          n: integer
          scaled: decimal = amount * n
        }
        shape Big = Item where amount > 100
        shape Huge = Item where amount > 1000
        shape Small = Item where amount <= 100
        shape Flagged = Item where flagged
        shape Calm = Item where not flagged
        shape BigToo = Item where amount > 100 and amount > 50
        shape Nothing = Item where n > 5 and n < 6
        shape Scaled = Item where scaled > 10
    """.trimIndent()

    private fun mapOf(spec: String, name: String = "test") = RefinementMap.build(Conditions(Model(Parser.parse(spec))), name)

    private fun mapOfFile(path: String) = RefinementMap.build(Conditions(loadModel(File(path))), File(path).nameWithoutExtension)

    private fun pair(base: BaseMap, firstRefinement: String, secondRefinement: String): PairResult =
        assertNotNull(base.pairs.firstOrNull { (it.refinementA == firstRefinement && it.refinementB == secondRefinement) || (it.refinementA == secondRefinement && it.refinementB == firstRefinement) }, "no pair for $firstRefinement and $secondRefinement")

    /** The relationship, read as "[sub] is always a [sup]" when that is what the pair says. */
    private fun isAlways(base: BaseMap, sub: String, sup: String, strictly: Boolean): Boolean {
        val pairResult = pair(base, sub, sup)
        val want = if (pairResult.refinementA == sub) (if (strictly) Relationship.A_IN_B_STRICTLY else Relationship.A_IN_B_POSSIBLY_SAME)
        else (if (strictly) Relationship.B_IN_A_STRICTLY else Relationship.B_IN_A_POSSIBLY_SAME)
        return pairResult.relationship == want
    }

    @Test
    fun `an inline spec shows every category on one base shape`() {
        val item = mapOf(itemSpec).bases.single { it.base == "Item" }
        assertTrue(isAlways(item, "Huge", "Big", strictly = true), pair(item, "Huge", "Big").description)
        assertEquals(Relationship.SPLIT, pair(item, "Big", "Small").relationship)
        assertEquals(Relationship.SPLIT, pair(item, "Flagged", "Calm").relationship)
        assertEquals(Relationship.PARTLY_OVERLAP, pair(item, "Big", "Flagged").relationship)
        assertEquals(Relationship.SAME, pair(item, "Big", "BigToo").relationship)
        assertEquals(listOf("Nothing"), item.empty.map { it.name })
        assertFalse(item.pairs.any { it.refinementA == "Nothing" || it.refinementB == "Nothing" })
    }

    @Test
    fun `a pair with a derived value stays not settled and says which facts are known`() {
        val item = mapOf(itemSpec).bases.single { it.base == "Item" }
        val pairResult = pair(item, "Big", "Scaled")
        assertEquals(Relationship.NOT_SETTLED, pairResult.relationship)
        println(pairResult.description)
        assertTrue("not settled" in pairResult.description, pairResult.description)
        // The derived value is a product of two fields, which the linear reasoning cannot read, so the value is an unknown that no stored field relates to.
        assertEquals(4, Regex("is not settled").findAll(pairResult.description).count(), pairResult.description)
        assertTrue(listOf(pairResult.both, pairResult.aNotB, pairResult.bNotA, pairResult.neither).all { it.fact == Fact.NOT_SETTLED })
    }

    @Test
    fun `the same records share one entry of the hierarchy`() {
        val item = mapOf(itemSpec).bases.single { it.base == "Item" }
        val entry = item.hierarchy.entryOf("Big")!!
        assertEquals(setOf("Big", "BigToo"), entry.members.toSet())
        assertTrue(item.hierarchy.hasEdge("Huge", "Big"))
        assertTrue(item.hierarchy.hasEdge("Huge", "BigToo"))
    }

    @Test
    fun `billing splits the due date changes and orders the invoices`() {
        val map = mapOfFile("../examples/billing/billing.velle")
        val change = map.bases.single { it.base == "ChangeDueDate" }
        assertEquals(Relationship.SPLIT, pair(change, "ApplicableDueChange", "RefusedDueChange").relationship)
        val invoice = map.bases.single { it.base == "Invoice" }
        assertTrue(isAlways(invoice, "ActionableOverdue", "OverdueInvoice", false) || isAlways(invoice, "ActionableOverdue", "OverdueInvoice", true))
        assertTrue(pair(invoice, "PaidInvoice", "OverdueInvoice").relationship.isDisjoint)
    }

    @Test
    fun `membership splits the tickets and orders the members by balance`() {
        val map = mapOfFile("../examples/membership/membership.velle")
        val ticket = map.bases.single { it.base == "Ticket" }
        assertEquals(Relationship.SPLIT, pair(ticket, "OpenTicket", "ClosedTicket").relationship)
        val overdueIsOpen = pair(ticket, "OverdueTicket", "OpenTicket").relationship
        assertTrue(overdueIsOpen.isAlways, overdueIsOpen.label)
        // The balance of a Member is a stored field (decimal initially 0), so the value graph relates the two thresholds.
        val member = map.bases.single { it.base == "Member" }
        assertTrue(isAlways(member, "DeepDelinquent", "Delinquent", strictly = true), pair(member, "DeepDelinquent", "Delinquent").description)
    }

    @Test
    fun `the hierarchy has no direct edge that a longer chain already gives`() {
        val spec = """
            act Item { amount: decimal }
            shape A = Item where amount > 1000
            shape B = Item where amount > 100
            shape C = Item where amount > 10
        """.trimIndent()
        val hierarchy = mapOf(spec).bases.single().hierarchy
        assertTrue(hierarchy.hasEdge("A", "B"))
        assertTrue(hierarchy.hasEdge("B", "C"))
        assertFalse(hierarchy.hasEdge("A", "C"))
        assertEquals(listOf("- C", "  - B", "    - A"), MapReport.hierarchyLines(hierarchy).map { it.trimEnd() }.map { it.replace(Regex("\\s*\\(.*\\)"), "") })
    }

    @Test
    fun `the markdown report has the paragraph, the table, and a mermaid diagram`() {
        val text = MapReport.markdown(mapOf(itemSpec))
        assertTrue("| A | B | relationship | evidence |" in text)
        assertTrue("```mermaid\ngraph TD" in text)
        assertTrue("-. split .-" in text)
        assertTrue("Item has 8 refinements (1 of them empty)." in text, text)
    }

    @Tag("slow")
    @Test
    fun `mapping every example spec runs and reports the totals`() {
        val specs = File("../examples").walkTopDown().filter { it.extension == "velle" }.sorted().toList()
        assertTrue(specs.isNotEmpty())
        val maps = specs.map { mapOfFile(it.path) }
        for (relationship in Relationship.entries) println("${relationship.label}: ${maps.sumOf { it.count(relationship) }}")
        val slowest = maps.maxBy { it.millis }
        println("slowest: ${slowest.spec}, ${slowest.millis} ms")
        assertTrue(slowest.millis < 60_000, "the slowest spec took ${slowest.millis} ms")
    }
}
