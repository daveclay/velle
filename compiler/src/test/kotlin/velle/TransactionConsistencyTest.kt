package velle

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * checks.md V41: a rule and a prohibition that cannot both take effect, judged over an act's whole transaction.
 * The contradiction is an error. What the compiler cannot settle is a note, which never stops a spec compiling.
 */
class TransactionConsistencyTest {

    private fun orders(prohibition: String) = """
        act Order { total: decimal }

        act Payment {
            order: one Order
            amount: decimal
        }

        shape Approval { order: one Order }

        shape Shipment { order: one Order }

        shape ApprovedOrder = Order where exists Approval for this

        rule Approve when Order {
            Approval from { order: this }
        }

        rule Ship when ApprovedOrder {
            Shipment from { order: this }
        }

        $prohibition
    """.trimIndent()

    private fun notes(spec: String): List<String> = Validator.notes(spec).map { note -> note.toString() }

    private val shippedUnpaid = orders("never (Order where exists Shipment for this and not exists Payment for this)")

    @Test
    fun `a rule that always leaves its order shipped and unpaid contradicts the prohibition on that, and the spec is refused`() {
        assertEquals(
            listOf(
                "[V41] rule 'Ship' and the 'never' (Order where (exists Shipment for this) and (not (exists Payment for this))) cannot both take " +
                    "effect: whenever an Order is committed and 'Ship' fires, a record is left in the state the prohibition forbids, so 'Ship' " +
                    "never fires without its request being turned away; change the condition of 'Ship' so that it does not fire then, or change " +
                    "the prohibition",
            ),
            Validator.validate(shippedUnpaid).map { diagnostic -> diagnostic.toString() },
        )
        assertEquals(emptyList(), notes(shippedUnpaid))
    }

    @Test
    fun `the refused spec, run all the same, turns every Order away with the approval and the shipment its rules made`() {
        val system = VelleSystem(Model(Parser.parse(shippedUnpaid)))
        system.scope {
            val refused = assertIs<CommitResult.Refused>(system.commit("Order", mapOf("total" to java.math.BigDecimal("10"))))
            assertEquals(listOf("Approval", "Shipment"), refused.rejection!!.produced.map { snapshot -> snapshot.shape })
        }
    }

    @Test
    fun `a prohibition that turns only some orders away contradicts nothing`() {
        val spec = orders("never (Order where exists Shipment for this and total > 1000)")

        assertEquals(emptyList(), Validator.validate(spec))
        assertEquals(emptyList(), notes(spec))
    }

    @Test
    fun `a rule another rule can put right before the transaction closes is a note that the compiler could not tell`() {
        val spec = orders(
            """
            shape Waiver { order: one Order }

            shape ShippedOrder = Order where exists Shipment for this

            rule Waive when ShippedOrder {
                Waiver from { order: this }
            }

            never (Order where exists Shipment for this and not exists Waiver for this)
            """.trimIndent(),
        )

        val found = notes(spec)

        assertEquals(emptyList(), Validator.validate(spec), "a note is no error")
        assertEquals(emptyList(), Validator.advisories(spec), "a note is no advisory")
        assertEquals(1, found.size, found.toString())
        assertTrue(found.single().startsWith("[V41] the compiler could not tell whether rule 'Ship' and the 'never' ("), found.single())
        assertTrue(found.single().endsWith("because rule 'Waive' can change what the prohibition reads before the transaction closes, and the compiler does not yet follow that"), found.single())
    }

    /** Every note the specs under `examples/` and the survey folder draw, counted per file, so that a change in what the check finds is seen. */
    @Test
    fun `the notes the example and survey specs draw`() {
        val specs = File("../examples").walk().filter { file -> file.extension == "velle" && "output" !in file.path }.toList() +
            File("../working-docs/examples/survey").listFiles { file -> file.extension == "velle" }!!.toList()
        val notesByFile = specs.sortedBy { file -> file.path }.mapNotNull { file ->
            val found = runCatching { Validator.notes(file.readText()) }.getOrDefault(emptyList())
            if (found.isEmpty()) null else "${file.name}: ${found.size} not settled"
        }

        assertEquals(
            listOf(
                "bookings.velle: 2 not settled",
                "moderation.velle: 1 not settled",
                "peptides.velle: 5 not settled",
                "pharmacy.velle: 3 not settled",
                "03-assigned-field-workaround.velle: 1 not settled",
                "09-lookup-in-rule-never-unpaired-guarded.velle: 1 not settled",
                "09-lookup-in-rule-never-unpaired.velle: 1 not settled",
                "11-optional-key.velle: 1 not settled",
                "43-advisory-names-oq-tag-accepted.velle: 2 not settled",
                "65-ask-answer-silence-taken-three-times.velle: 1 not settled",
            ),
            notesByFile,
        )
    }
}
