package velle.conditionsolver.map

import velle.conditionsolver.conditions.Conditions
import velle.Model
import velle.Parser
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** The refinement map with the facts that the rules keep: a pair that a fact strengthens, a spec that no fact touches, and the option that turns the facts off. */
class RuleFactsMapTest {
    /** The rule copies the amount of a refused-at-the-door act into every order, so every order holds an amount of at least zero. */
    private val ordersSpec = """
        transient act PlaceOrder { amount: decimal }
        never (PlaceOrder where amount < 0)
        shape Order { amount: decimal }
        rule AcceptOrder when PlaceOrder { Order from { amount: amount } }
        shape Cheap = Order where amount < 5
        shape Odd = Order where amount > 10 or amount < 0
        shape Big = Order where amount > 100
    """.trimIndent()

    private val plainSpec = """
        act Item { amount: decimal }
        shape Cheap = Item where amount < 5
        shape Odd = Item where amount > 10 or amount < 0
    """.trimIndent()

    private fun build(spec: String, useFacts: Boolean = true) = RefinementMap.build(Conditions(Model(Parser.parse(spec))), "test", useFacts = useFacts)

    private fun pair(base: BaseMap, firstRefinement: String, secondRefinement: String) =
        assertNotNull(base.pairs.firstOrNull { (it.refinementA == firstRefinement && it.refinementB == secondRefinement) || (it.refinementA == secondRefinement && it.refinementB == firstRefinement) }, "no pair for $firstRefinement and $secondRefinement")

    @Test
    fun `a bound that the rules keep makes a pair of partly overlapping refinements never overlap`() {
        val map = build(ordersSpec)
        val bound = assertNotNull(map.facts.firstOrNull { it.text == "Order.amount >= 0" }, map.facts.toString())
        assertEquals(FactKind.BOUND, bound.kind)
        assertTrue(bound.source.any { "AcceptOrder" in it }, bound.source.toString())
        val order = map.bases.single { it.base == "Order" }
        val pairResult = pair(order, "Cheap", "Odd")
        // As written, a negative amount lies in both refinements.
        assertEquals(Relationship.PARTLY_OVERLAP, pairResult.relationship)
        assertTrue(pairResult.stronger)
        assertEquals(Relationship.NEVER_OVERLAP, pairResult.relationshipGivenRules)
        val given = assertNotNull(pairResult.givenRules)
        assertEquals(Fact.IMPOSSIBLE, given.both.fact)
        assertEquals(listOf(bound.id), given.facts)
        assertEquals(listOf(bound.id), given.both.facts)
        // The other answers stay as written.
        assertEquals(pairResult.aNotB, given.aNotB)
        assertEquals(pairResult.neither, given.neither)
        assertEquals(listOf(pairResult), order.stronger)
    }

    @Test
    fun `a refinement that the rules leave empty is listed and left out of the hierarchy given the rules`() {
        val spec = ordersSpec.replace("shape Big", "shape Negative = Order where amount < 0\nshape Big")
        val order = build(spec).bases.single { it.base == "Order" }
        assertTrue("Negative" in order.refinements)
        assertEquals(listOf("Negative"), order.emptyGivenRules.map { it.name })
        assertTrue(order.emptyGivenRules.single().facts.isNotEmpty())
        assertTrue(order.pairs.filter { "Negative" in listOf(it.refinementA, it.refinementB) }.all { it.givenRules == null })
        assertTrue(order.hierarchyGivenRules.entries.none { "Negative" in it.members })
        assertTrue(order.hierarchy.entries.any { "Negative" in it.members })
    }

    @Test
    fun `the report lists the facts, the stronger pairs, and the pairs in the table`() {
        val map = build(ordersSpec)
        val text = MapReport.markdown(map)
        assertTrue("## Facts that the rules keep" in text, text)
        assertTrue("Order.amount >= 0" in text)
        assertTrue("## Relationships that the rules make stronger" in text)
        assertTrue("Stronger given the rules: never overlap." in text)
        assertEquals(1, map.strongerCount)
    }

    @Test
    fun `a spec without a fact that applies keeps the map unchanged`() {
        val on = build(plainSpec)
        val off = build(plainSpec, useFacts = false)
        assertTrue(on.facts.isEmpty())
        assertEquals(0, on.strongerCount)
        assertEquals(off.bases.map { it.pairs }, on.bases.map { it.pairs })
        assertEquals(Relationship.PARTLY_OVERLAP, pair(on.bases.single(), "Cheap", "Odd").relationship)
        assertTrue(on.bases.single().pairs.all { it.givenRules == null })
        assertTrue("## Relationships that the rules make stronger" in MapReport.markdown(on))
    }

    @Test
    fun `turning the facts off gives exactly the answers as written`() {
        val on = build(ordersSpec)
        val off = build(ordersSpec, useFacts = false)
        assertEquals(false, off.usedFacts)
        assertTrue(off.facts.isEmpty())
        assertTrue(off.bases.all { baseMap -> baseMap.pairs.all { it.givenRules == null } && baseMap.emptyGivenRules.isEmpty() })
        assertTrue("## Facts that the rules keep" !in MapReport.markdown(off))
        // The answers as written do not change when the facts are on.
        assertEquals(on.bases.map { baseMap -> baseMap.pairs.map { it.copy(givenRules = null) } }, off.bases.map { it.pairs })
        assertEquals(on.bases.map { it.hierarchy }, off.bases.map { it.hierarchy })
    }

    @Test
    fun `the mermaid diagram draws a relationship that holds only given the rules as a dashed arrow`() {
        val spec = """
            transient act PlaceOrder { amount: decimal }
            never (PlaceOrder where amount < 0)
            shape Order { amount: decimal }
            rule AcceptOrder when PlaceOrder { Order from { amount: amount } }
            shape Free = Order where amount <= 0
            shape Zero = Order where amount < 1 and amount > -1 and amount <= 0
            shape Cheap = Order where amount < 5
        """.trimIndent()
        val order = build(spec).bases.single { it.base == "Order" }
        val pairResult = pair(order, "Free", "Zero")
        assertEquals(Relationship.SAME, pairResult.relationshipGivenRules)
        assertTrue(pairResult.stronger)
        val diagram = MapReport.mermaid(order)
        // The solid edges stay as written, and the dashed edge adds the direction that only the rules give.
        assertTrue("Zero --> Free" in diagram, diagram)
        assertTrue("Free -. \"same, given the rules\" .-> Zero" in diagram, diagram)
        assertTrue("given the rules" !in MapReport.mermaid(build(spec, useFacts = false).bases.single { it.base == "Order" }))
    }

    @Test
    fun `a strict bound separates refinements that a non-strict bound leaves overlapping`() {
        val spec = """
            transient act PlaceOrder { amount: decimal }
            never (PlaceOrder where amount <= 0)
            shape Order { amount: decimal }
            rule AcceptOrder when PlaceOrder { Order from { amount: amount } }
            shape Free = Order where amount <= 0
            shape Cheap = Order where amount < 5
        """.trimIndent()
        val map = build(spec)
        assertTrue(map.facts.any { it.text == "Order.amount > 0" }, map.facts.toString())
        val order = map.bases.single()
        assertEquals(listOf("Free"), order.emptyGivenRules.map { it.name })
    }
}
