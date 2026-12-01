package velle.translation

import velle.Model
import velle.Parser
import velle.Value
import java.math.BigDecimal
import java.math.BigInteger
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The replay of an example of an act's whole transaction ([Replay.ofTransaction]), which lets checks.md V41 say a
 * rule and a prohibition can both take effect: only a run the runtime accepts, from stored records every
 * prohibition allows, in which the rule fired, counts.
 */
class TransactionReplayTest {

    private val model = Model(
        Parser.parse(
            """
            act Order { total: decimal }

            shape Mark { order: one Order }

            shape Waiver { order: one Order }

            shape LargeOrder = Order where total > 1000

            rule MarkIt when Order {
                Mark from { order: this }
            }

            rule WaiveIt when LargeOrder {
                Waiver from { order: this }
            }

            never (Order where total < 0)
            """.trimIndent(),
        ),
    )

    private val negativeTotals = model.nevers.single()

    private fun order(number: Long) = ExampleRecord("Order", BigInteger.valueOf(number))

    private fun total(amount: String): Map<String, ExampleValue> = mapOf("total" to ExampleValue.Of(Value.VNum(BigDecimal(amount))))

    private fun example(requestTotal: String, storedTotals: List<String> = emptyList()): Example {
        val stored = storedTotals.withIndex().associate { (place, amount) -> order(place + 2L) to total(amount) }
        return Example(order(1), mapOf(order(1) to total(requestTotal)) + stored, now = null, zone = ZoneOffset.UTC)
    }

    private fun replayed(example: Example, rule: String): Boolean =
        Replay.ofTransaction(model, example, TransactionReplay(model.rules.getValue(rule), negativeTotals))

    @Test
    fun `a run the runtime accepts in which the rule fired is confirmed`() {
        assertTrue(replayed(example("5", storedTotals = listOf("7")), "MarkIt"))
    }

    @Test
    fun `a request the runtime turns away confirms nothing`() {
        assertFalse(replayed(example("-5"), "MarkIt"))
    }

    @Test
    fun `stored records a prohibition already forbids confirm nothing`() {
        assertFalse(replayed(example("5", storedTotals = listOf("-1")), "MarkIt"))
    }

    @Test
    fun `a run in which the asked rule did not fire confirms nothing`() {
        assertFalse(replayed(example("5"), "WaiveIt"))
        assertTrue(replayed(example("5000"), "WaiveIt"))
    }
}
