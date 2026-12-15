package velle.conditionsolver.tableau

import org.junit.jupiter.api.Tag
import velle.conditionsolver.conditions.Conditions
import velle.conditionsolver.loadModel
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import velle.Model
import velle.Parser

/**
 * The closing step: a branch that reads counts or sums is shown possible only when a finite example, built from the sketch and
 * the solution of the comparisons, passes the independent evaluator. Every `Possible` verdict here carries such an example.
 */
class ClosedCollectionTest {
    private val base = """
        act Invoice {
          customer: text
          total: decimal = sum(items, price)
          paid: decimal = sum(payments, amount)
          balance: decimal = total - paid
        }
        act Item {
          invoice: one Invoice
          price: decimal
        }
        act Payment {
          invoice: one Invoice
          amount: decimal
          code: integer
          approved: boolean
        }
    """.trimIndent()

    private val positive = "never (Payment where amount <= 0)\nnever (Item where price <= 0)"

    private fun tableauFor(extra: String, predicate: String, spec: String = base): Pair<Tableau, Verdict> {
        val conditions = Conditions(Model(Parser.parse("$spec\n$extra\nshape Probe = Invoice where $predicate")))
        val tableau = Tableau(conditions)
        return tableau to tableau.canHold("Invoice", conditions.expanded(conditions.refinement("Probe")!!.condition))
    }

    private fun probe(extra: String, predicate: String, spec: String = base): Verdict = tableauFor(extra, predicate, spec).second

    private fun example(verdict: Verdict): Example {
        val possible = assertIs<Verdict.Possible>(verdict, verdict.lines().joinToString("\n"))
        println(possible.sketch)
        return assertNotNull(possible.sketch.example)
    }

    private fun Example.of(shape: String) = records.filter { it.shape == shape }

    private fun ExampleRecord.number(field: String) = (values.getValue(field) as ExNumber).value

    @Test
    fun `a paid invoice has one line item and one payment`() {
        val foundExample = example(probe(positive, "total > 0 and balance <= 0"))
        assertEquals(1, foundExample.of("Item").size)
        assertEquals(1, foundExample.of("Payment").size)
        assertTrue(foundExample.of("Payment").single().number("amount") >= foundExample.of("Item").single().number("price"))
    }

    @Test
    fun `the paid invoice of the billing example is possible, with a line item and a payment`() {
        val billing = Conditions(loadModel(File("../examples/billing/billing.velle")))
        val tableau = Tableau(billing)
        val verdict = tableau.canHold("Invoice", billing.expanded(billing.refinement("PaidInvoice")!!.condition))
        val foundExample = example(verdict)
        assertEquals(1, foundExample.of("LineItem").size)
        assertEquals(1, foundExample.of("Payment").size)
        val item = foundExample.of("LineItem").single()
        // The amount of a line item is its price times its quantity, and the example respects that product.
        assertEquals(item.number("price") * item.number("quantity"), foundExample.of("Payment").single().number("amount").max(item.number("price") * item.number("quantity")))
        assertEquals(1, tableau.stats.closingSucceeded)
    }

    @Test
    fun `two payments that add up to seven`() {
        val foundExample = example(probe(positive, "count(payments) == 2 and sum(payments, amount) == 7"))
        val payments = foundExample.of("Payment")
        assertEquals(2, payments.size)
        assertEquals(java.math.BigDecimal(7), payments.sumOf { it.number("amount") }.stripTrailingZeros().let { java.math.BigDecimal(it.toPlainString()) })
        assertTrue(payments.all { it.number("amount").signum() > 0 })
    }

    @Test
    fun `two payments that add up to seven, with whole amounts`() {
        val spec = base.replace("amount: decimal\n  code", "amount: integer\n  code")
        val foundExample = example(probe(positive, "count(payments) == 2 and sum(payments, amount) == 7", spec))
        val amounts = foundExample.of("Payment").map { it.number("amount") }
        assertEquals(2, amounts.size)
        assertEquals(7, amounts.sumOf { it.toInt() })
        assertTrue(amounts.all { it.signum() > 0 && it.scale() <= 0 })
    }

    @Test
    fun `more approved payments than payments is never possible`() {
        val verdict = probe(positive, "count(payments where approved) > count(payments)")
        // Showing the clash would need the fact that a filtered collection is a part of the whole, which is out of scope.
        assertNotEquals("Possible", verdict.kind, verdict.lines().joinToString("\n"))
        assertTrue(verdict is Verdict.NoClashFound || verdict is Verdict.Contradictory)
    }

    @Test
    fun `one approved payment among two is possible`() {
        val foundExample = example(probe(positive, "count(payments where approved) == 1 and count(payments) == 2"))
        val payments = foundExample.of("Payment")
        assertEquals(2, payments.size)
        assertEquals(1, payments.count { it.values["approved"] == ExBool(true) })
    }

    @Test
    fun `a closed example respects a prohibition that reads every record of a shape`() {
        val unique = "$positive\nnever (Payment where exists (Payment as other where other.code == this.code and other != this))"
        val foundExample = example(probe(unique, "count(payments) == 3 and sum(payments, amount) == 6"))
        val codes = foundExample.of("Payment").map { it.number("code") }
        assertEquals(3, codes.size)
        assertEquals(3, codes.toSet().size, "the codes must differ: $codes")
    }

    @Test
    fun `members are added when the sketch has none`() {
        val (tableau, verdict) = tableauFor(positive, "sum(payments, amount) > 0")
        val foundExample = example(verdict)
        assertEquals(1, foundExample.of("Payment").size)
        assertEquals(1, tableau.stats.membersAdded)
    }

    @Test
    fun `the evaluator can reject an example that the solver proposed`() {
        // The solver does not read a call to max, so the call is not part of the solution. The evaluator computes the call.
        val verdict = probe(positive, "count(payments) >= 1 and max(total, 5) == 3")
        val noClash = assertIs<Verdict.NoClashFound>(verdict, verdict.lines().joinToString("\n"))
        val why = noClash.closing.orEmpty()
        println(why)
        assertTrue("evaluator rejected" in why, why)
    }

    @Test
    fun `an empty collection with a positive sum still clashes`() {
        assertIs<Verdict.Contradictory>(probe("$positive\nnever (Payment where amount >= 1000)", "count(payments) == 0 and sum(payments, amount) > 0"))
    }

    @Test
    fun `when the examples need more members than the cap, the answer is no clash found`() {
        val (tableau, verdict) = tableauFor("$positive\nnever (Payment where amount >= 2)", "sum(payments, amount) > 1000")
        val noClash = assertIs<Verdict.NoClashFound>(verdict, verdict.lines().joinToString("\n"))
        println(noClash.closing)
        assertTrue("limit" in noClash.closing.orEmpty(), noClash.closing)
        assertEquals(1, tableau.stats.closingCaps)
        assertEquals(0, tableau.stats.closingSucceeded)
    }

    @Test
    fun `a question without a closing step keeps the answer of the tableau`() {
        val conditions = Conditions(Model(Parser.parse("$base\n$positive\nshape Probe = Invoice where sum(payments, amount) > 0")))
        val verdict = Tableau(conditions, closeCollections = false).canHold("Invoice", conditions.expanded(conditions.refinement("Probe")!!.condition))
        assertIs<Verdict.NoClashFound>(verdict)
    }

    @Test
    fun `a count in a nested collection is closed the same way`() {
        val spec = """
            act Order {
              customer: text
            }
            act Shipment {
              order: one Order
              weight: decimal
            }
            act Parcel {
              shipment: one Shipment
              weight: decimal
            }
            never (Parcel where weight <= 0)
            never (Shipment where weight <= 0)
            shape Heavy = Order where sum(shipments where count(parcels) == 2, weight) > 10
        """.trimIndent()
        val conditions = Conditions(Model(Parser.parse(spec)))
        val verdict = Tableau(conditions).canHold("Order", conditions.expanded(conditions.refinement("Heavy")!!.condition))
        val foundExample = example(verdict)
        val heavy = foundExample.of("Shipment").filter { shipment -> foundExample.of("Parcel").count { it.links["shipment"] == shipment.id } == 2 }
        assertTrue(heavy.sumOf { it.number("weight") } > java.math.BigDecimal(10), foundExample.toString())
    }

    @Tag("slow")
    @Test
    fun `the evaluator accepts every example that the tableau builds for the example specs`() {
        val disagreements = ArrayList<String>()
        var checked = 0
        for (spec in File("../examples").walkTopDown().filter { it.extension == "velle" }.sorted()) {
            val conditions = try { Conditions(loadModel(spec)) } catch (exception: Exception) { continue }
            val tableau = Tableau(conditions)
            velle.conditionsolver.map.RefinementMap.build(conditions, spec.nameWithoutExtension, tableau)
            checked += tableau.stats.exactChecked
            disagreements += tableau.stats.exactDisagreements.map { "${spec.name}: $it" }
        }
        println("$checked exact Possible verdicts were checked")
        assertTrue(checked > 100)
        assertEquals(emptyList(), disagreements)
    }
}
