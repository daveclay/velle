package velle.constraints

import velle.*
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * checks.md V41: a rule and a constraint that cannot both take effect, decided over an act's whole transaction.
 * The contradiction is an error. What the compiler cannot settle is a notice, which never stops a spec compiling.
 */
class TransactionConsistencyTest {

    private fun orders(constraint: String) = """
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

        $constraint
    """.trimIndent()

    private fun notices(spec: String): List<String> = Validator.notices(spec).map { notice -> notice.toString() }

    private val shippedUnpaid = orders("never (Order where exists Shipment for this and not exists Payment for this)")

    @Test
    fun `a rule that always leaves its order shipped and unpaid contradicts the constraint on that, and the spec is refused`() {
        assertEquals(
            listOf(
                "[V41] rule 'Ship' and the 'never' (Order where (exists Shipment for this) and (not (exists Payment for this))) cannot both take " +
                    "effect: whenever an Order is committed and 'Ship' fires, a record is left in the state the constraint forbids, so 'Ship' " +
                    "never fires without its request being turned away; change the condition of 'Ship' so that it does not fire then, or change " +
                    "the constraint",
            ),
            Validator.validate(shippedUnpaid).map { diagnostic -> diagnostic.toString() },
        )
        assertEquals(emptyList(), notices(shippedUnpaid))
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
    fun `a constraint that turns only some orders away contradicts nothing`() {
        val spec = orders("never (Order where exists Shipment for this and total > 1000)")

        assertEquals(emptyList(), Validator.validate(spec))
        assertEquals(emptyList(), notices(spec))
    }

    @Test
    fun `a rule another rule can put right before the transaction closes is a notice that the compiler could not tell`() {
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

        val found = notices(spec)

        assertEquals(emptyList(), Validator.validate(spec), "a notice is no error")
        assertEquals(emptyList(), Validator.advisories(spec), "a notice is no advisory")
        assertEquals(1, found.size, found.toString())
        assertTrue(found.single().startsWith("[V41] the compiler could not tell whether rule 'Ship' and the 'never' ("), found.single())
        assertTrue(found.single().endsWith("because rule 'Waive' can change what the constraint reads before the transaction closes, and the compiler does not yet follow that"), found.single())
    }

    private val cancelledOnce = """
        act Booking { slot: text }

        transient act Cancel { booking: one Booking }

        shape Cancellation { booking: one Booking unique }

        rule ApplyCancel when Cancel {
            Cancellation from { booking: booking }
        }
    """.trimIndent()

    @Test
    fun `a rule that creates a record with a unique key is settled by a run in which it fires and the key is kept`() {
        assertEquals(emptyList(), Validator.validate(cancelledOnce))
        assertEquals(emptyList(), notices(cancelledOnce))
    }

    @Test
    fun `a rule that needs a stored record its selection finds is settled by a run that starts with one`() {
        val spec = """
            act Entry {
                key: text unique
                initialLabel: text
            }

            act Submission { entryKey: text }

            shape Arrival {
                submission: one Submission
                entry: one Entry
            }

            shape Unpaired = Submission where not exists Arrival for this

            never (Unpaired)

            rule RecordArrival when Unpaired {
                Arrival from { submission: this, entry: first(Entry where key == this.entryKey by key) }
            }
        """.trimIndent()

        assertEquals(emptyList(), Validator.validate(spec))
        assertEquals(emptyList(), notices(spec))
    }

    @Test
    fun `a rule set off by an act committed by an actor is settled by a run in which that actor commits it`() {
        val spec = """
            visible to anyone

            act Hire { name: text }

            shape Clerk { name: text }

            rule Employ when Hire {
                Clerk from { name: name }
            }

            act Booking { slot: text }

            transient act Cancel by Clerk { booking: one Booking }

            shape Cancellation {
                booking: one Booking unique
                cancelledBy: one Clerk
            }

            rule ApplyCancel when Cancel {
                Cancellation from { booking: booking, cancelledBy: actor }
            }
        """.trimIndent()

        assertEquals(emptyList(), Validator.validate(spec))
        assertEquals(emptyList(), notices(spec))
    }

    @Test
    fun `a rule the runtime never lets fire without breaking a constraint the compiler cannot follow stays a notice`() {
        val spec = """
            transient act List { title: text }

            shape Listing { title: text }

            rule Publish when List {
                Listing from { title: title }
            }

            never (Listing where title like "%")
        """.trimIndent()

        val found = notices(spec)

        assertEquals(emptyList(), Validator.validate(spec))
        assertEquals(1, found.size, found.toString())
        assertTrue(found.single().startsWith("[V41] the compiler could not tell whether rule 'Publish' and the 'never' (Listing where title like \"%\") can both take effect"), found.single())
    }

    /**
     * The notices the spec in [file] draws, and none when the parser refuses it, as some survey specs are written to be.
     * Anything else thrown is a fault in the validator, and is added to [thrownByFile] with the file's name, never
     * counted as no notices.
     */
    private fun noticesOrNoneWhenTheParserRefuses(file: File, thrownByFile: MutableList<String>): List<Diagnostic> =
        try {
            Validator.notices(file.readText())
        } catch (refusedByTheParser: VelleSyntaxError) {
            emptyList()
        } catch (thrown: Throwable) {
            thrownByFile += "${file.name}: $thrown"
            emptyList()
        }

    /**
     * A run settles a rule against a constraint where another constraint of the spec would turn the first example
     * away: `rule RecordFill` of `examples/pharmacy/pharmacy.velle` beside `never (StockLot where onHand < 0)` and
     * `never (Fill where quantity <= 0)`, which a fill numbered against `Fill requires fillNumber == count(...)`
     * would refuse, and `rule AdjustCount` beside the first, whose lot needs a drug to be stored at all.
     */
    @Test
    fun `the example a run is given keeps every constraint and has every required field, so the pharmacy's fills and counts draw no notice`() {
        val notices = Validator.notices(File("../examples/pharmacy/pharmacy.velle").readText()).map { notice -> notice.toString() }

        assertEquals(emptyList(), notices.filter { notice -> "rule 'RecordFill'" in notice || "rule 'AdjustCount'" in notice })
    }

    /** Every notice the specs under `examples/` and the survey folder draw, counted per file, so that a change in what the check finds is seen. */
    @Test
    fun `the notices the example and survey specs draw`() {
        val specs = File("../examples").walk().filter { file -> file.extension == "velle" && "output" !in file.path }.toList() +
            File("../working-docs/examples/survey").listFiles { file -> file.extension == "velle" }!!.toList()
        val thrownByFile = mutableListOf<String>()
        val noticesByFile = specs.sortedBy { file -> file.path }.mapNotNull { file ->
            val found = noticesOrNoneWhenTheParserRefuses(file, thrownByFile)
            if (found.isEmpty()) null else "${file.name}: ${found.size} not settled"
        }

        assertEquals(emptyList(), thrownByFile, "the validator threw on a spec the parser accepts")
        assertEquals(
            listOf(
                "peptides.velle: 1 not settled",
                "pharmacy.velle: 3 not settled",
                "65-ask-answer-silence-taken-three-times.velle: 1 not settled",
            ),
            noticesByFile,
        )
    }
}
