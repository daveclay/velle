package velle

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * A refusal, a `never` over a transient act, that reads a field a rule assigns (Reference §21). It is read when its
 * request arrives, before any rule of the request runs, whichever request the rule belongs to. These tests hold what
 * the validator says of such a spec and what the runtime does with it: where the rule belongs to another request,
 * and where it is fired by the refusal's own request.
 */
class RefusalReadsFieldAnotherRequestAssignsTest {

    private fun messages(spec: String): List<String> = Validator.validate(spec).map { diagnostic -> "[${diagnostic.code}] ${diagnostic.message}" }

    private fun validated(spec: String): VelleSystem {
        assertEquals(emptyList(), messages(spec))
        return VelleSystem(Model(Parser.parse(spec)))
    }

    private fun systemWithoutTheValidator(spec: String): VelleSystem = VelleSystem(Model(Parser.parse(spec)))

    private fun idOfAccepted(result: CommitResult): Long = assertIs<CommitResult.Accepted>(result).id

    /** The pharmacy cut down: a fill is refused above the prescription's quantity, and a correction assigns it. */
    private val correctedPrescription = """
        act Prescription {
            drugName: text
            quantity: integer
        }

        never (Prescription where quantity <= 0)

        transient act FillPrescription {
            prescription: one Prescription
            quantity: integer
        }

        never (FillPrescription where quantity <= 0 or quantity > prescription.quantity)

        shape Fill {
            prescription: one Prescription
            quantity: integer
        }

        rule RecordFill when FillPrescription {
            Fill from { prescription: prescription, quantity: quantity }
        }

        transient act CorrectEntry {
            prescription: one Prescription
            quantity: integer
        }

        never (CorrectEntry where quantity <= 0)

        rule ApplyCorrection when CorrectEntry {
            prescription.quantity = quantity
        }
    """.trimIndent()

    @Test
    fun `a fill above a quantity that a correction lowered is refused and nothing of it is stored`() {
        val system = validated(correctedPrescription)
        system.scope {
            val prescription = idOfAccepted(system.commit("Prescription", mapOf("drugName" to "amoxicillin", "quantity" to 30)))
            idOfAccepted(system.commit("FillPrescription", mapOf("prescription" to prescription, "quantity" to 30)))

            // the correction is a request of its own; the refusal over FillPrescription says nothing of it
            idOfAccepted(system.commit("CorrectEntry", mapOf("prescription" to prescription, "quantity" to 10)))
            assertEquals(10L, (system.get(prescription, "quantity") as Number).toLong())

            val fillAboveTheCorrection = system.commit("FillPrescription", mapOf("prescription" to prescription, "quantity" to 20))
            assertIs<CommitResult.Refused>(fillAboveTheCorrection, "20 is above the corrected quantity of 10")
            assertTrue("quantity > prescription.quantity" in fillAboveTheCorrection.reason, fillAboveTheCorrection.reason)

            idOfAccepted(system.commit("FillPrescription", mapOf("prescription" to prescription, "quantity" to 10)))

            // the fill of 30 was accepted while the prescription allowed 30, and stays; the fill of 20 left nothing
            val storedQuantities = system.instancesOf("Fill").map { fill -> (system.get(fill, "quantity") as Number).toLong() }.sorted()
            assertEquals(listOf(10L, 30L), storedQuantities)
        }
    }

    /** A refusal that reads a field the rule fired by its own request assigns: the rule lowers what is left. */
    private fun fillLowersWhatIsLeft(prohibition: String) = """
        act Prescription {
            drugName: text
            remaining: integer
        }

        transient act FillPrescription {
            prescription: one Prescription
            quantity: integer
        }

        $prohibition

        rule RecordFill when FillPrescription {
            prescription.remaining = prescription.remaining - quantity
        }
    """.trimIndent()

    @Test
    fun `a refusal that reads a field its own request's rule assigns is read before the rule runs`() {
        val system = validated(fillLowersWhatIsLeft("never (FillPrescription where quantity > prescription.remaining)"))
        system.scope {
            val prescription = idOfAccepted(system.commit("Prescription", mapOf("drugName" to "amoxicillin", "remaining" to 8)))

            // 5 is no more than the 8 remaining when the request arrives; that it is more than the 3 its rule leaves is not read
            idOfAccepted(system.commit("FillPrescription", mapOf("prescription" to prescription, "quantity" to 5)))
            assertEquals(3L, (system.get(prescription, "remaining") as Number).toLong())

            val fillOfNine = assertIs<CommitResult.Refused>(system.commit("FillPrescription", mapOf("prescription" to prescription, "quantity" to 9)))
            assertTrue("quantity > prescription.remaining" in fillOfNine.reason, fillOfNine.reason)
            assertEquals(3L, (system.get(prescription, "remaining") as Number).toLong())

            idOfAccepted(system.commit("FillPrescription", mapOf("prescription" to prescription, "quantity" to 3)))
            assertEquals(0L, (system.get(prescription, "remaining") as Number).toLong())
        }
    }

    /**
     * The fill with a rule that cannot run on a request the refusal forbids: it divides by what would be left plus
     * one, which is zero for a fill of one more than is left.
     */
    private fun fillWithARuleThatFailsOnAForbiddenRequest(refusal: String) = """
        act Prescription {
            drugName: text
            remaining: integer
        }

        transient act FillPrescription {
            prescription: one Prescription
            quantity: integer
        }

        $refusal

        shape FillNote {
            prescription: one Prescription
            shareOfOne: decimal
        }

        rule RecordFill when FillPrescription {
            FillNote from { prescription: prescription, shareOfOne: 1 / (prescription.remaining + 1 - quantity) }
            prescription.remaining = prescription.remaining - quantity
        }
    """.trimIndent()

    @Test
    fun `no rule runs on a request its refusal turns away`() {
        val refused = systemWithoutTheValidator(fillWithARuleThatFailsOnAForbiddenRequest("never (FillPrescription where quantity > prescription.remaining)"))
        refused.scope {
            val prescription = idOfAccepted(refused.commit("Prescription", mapOf("drugName" to "amoxicillin", "remaining" to 8)))
            idOfAccepted(refused.commit("FillPrescription", mapOf("prescription" to prescription, "quantity" to 5)))
            val fillOfNine = assertIs<CommitResult.Refused>(refused.commit("FillPrescription", mapOf("prescription" to prescription, "quantity" to 9)))
            assertTrue("quantity > prescription.remaining" in fillOfNine.reason, fillOfNine.reason)
            assertEquals(1, refused.instancesOf("FillNote").size)
        }

        // the same request with no refusal reaches the rule, which fails on it
        val notRefused = systemWithoutTheValidator(fillWithARuleThatFailsOnAForbiddenRequest(""))
        notRefused.scope {
            val prescription = idOfAccepted(notRefused.commit("Prescription", mapOf("drugName" to "amoxicillin", "remaining" to 8)))
            assertFailsWith<ArithmeticException> { notRefused.commit("FillPrescription", mapOf("prescription" to prescription, "quantity" to 9)) }
        }
    }

    @Test
    fun `a refusal written over what its own request's rule leaves never turns a fill away, and the sentence over the record does`() {
        // the validator is left out: the refusal is read before RecordFill, so it reads what was left before this fill
        val overTheRequest = systemWithoutTheValidator(fillLowersWhatIsLeft("never (FillPrescription where prescription.remaining < 0)"))
        overTheRequest.scope {
            val prescription = idOfAccepted(overTheRequest.commit("Prescription", mapOf("drugName" to "amoxicillin", "remaining" to 3)))
            idOfAccepted(overTheRequest.commit("FillPrescription", mapOf("prescription" to prescription, "quantity" to 4)))
            assertEquals(-1L, (overTheRequest.get(prescription, "remaining") as Number).toLong())
        }

        // over the stored record the sentence is read where the transaction closes, after RecordFill
        val overTheRecord = systemWithoutTheValidator(fillLowersWhatIsLeft("never (Prescription where remaining < 0)"))
        overTheRecord.scope {
            val prescription = idOfAccepted(overTheRecord.commit("Prescription", mapOf("drugName" to "amoxicillin", "remaining" to 3)))
            val fillOfFour = assertIs<CommitResult.Refused>(overTheRecord.commit("FillPrescription", mapOf("prescription" to prescription, "quantity" to 4)))
            assertTrue("Prescription where remaining < 0" in fillOfFour.reason, fillOfFour.reason)
            assertEquals(3L, (overTheRecord.get(prescription, "remaining") as Number).toLong())
            idOfAccepted(overTheRecord.commit("FillPrescription", mapOf("prescription" to prescription, "quantity" to 3)))
        }
    }

    /** Fills numbered 1, 2, 3: the sentence on the request counts the fills before it, the one on the record counts the fill too. */
    private val numberedFills = """
        act Prescription {
            drugName: text
            fillsRecorded: integer = count(fills)
        }

        transient act FillPrescription {
            prescription: one Prescription
            fillNumber: integer
        }

        FillPrescription requires fillNumber == prescription.fillsRecorded + 1

        shape Fill {
            prescription: one Prescription
            fillNumber: integer
        }

        Fill requires fillNumber == count(prescription.fills where fillNumber <= this.fillNumber)

        rule RecordFill when FillPrescription {
            Fill from { prescription: prescription, fillNumber: fillNumber }
        }
    """.trimIndent()

    @Test
    fun `a fill number stated on the request is read against the fills on file before the request's own fill is recorded`() {
        val system = validated(numberedFills)
        system.scope {
            val prescription = idOfAccepted(system.commit("Prescription", mapOf("drugName" to "amoxicillin")))
            idOfAccepted(system.commit("FillPrescription", mapOf("prescription" to prescription, "fillNumber" to 1)))

            val outOfTurn = assertIs<CommitResult.Refused>(system.commit("FillPrescription", mapOf("prescription" to prescription, "fillNumber" to 3)))
            assertTrue("FillPrescription requires fillNumber == (prescription.fillsRecorded + 1)" in outOfTurn.reason, outOfTurn.reason)

            idOfAccepted(system.commit("FillPrescription", mapOf("prescription" to prescription, "fillNumber" to 2)))
            assertIs<CommitResult.Refused>(system.commit("FillPrescription", mapOf("prescription" to prescription, "fillNumber" to 2)), "2 is taken")
            assertEquals(listOf(1L, 2L), system.instancesOf("Fill").map { fill -> (system.get(fill, "fillNumber") as Number).toLong() }.sorted())
        }
    }

    /** The fill with what is left lowered by a rule that runs after the request's commit, in a transaction of its own. */
    private val fillCountedAfterItsCommit = """
        act Prescription {
            drugName: text
            remaining: integer
        }

        transient act FillPrescription {
            prescription: one Prescription
            quantity: integer
        }

        never (FillPrescription where quantity > prescription.remaining)

        shape Fill {
            prescription: one Prescription
            quantity: integer
            counted: boolean initially false
        }

        shape UncountedFill = Fill where not counted

        rule RecordFill when FillPrescription {
            Fill from { prescription: prescription, quantity: quantity }
        }

        rule CountFill when UncountedFill after commit, Hourly {
            prescription.remaining = prescription.remaining - quantity
            counted = true
        }
    """.trimIndent()

    @Test
    fun `a rule that runs after the request's commit and changes what the refusal reads is not held to the refusal`() {
        val system = validated(fillCountedAfterItsCommit)
        system.scope {
            val prescription = idOfAccepted(system.commit("Prescription", mapOf("drugName" to "amoxicillin", "remaining" to 8)))
            val fillOfFive = assertIs<CommitResult.Accepted>(system.commit("FillPrescription", mapOf("prescription" to prescription, "quantity" to 5)))
            assertEquals(emptyList(), fillOfFive.afterCommitRejections)
            assertEquals(emptyList(), fillOfFive.afterCommitFailures)
            assertEquals(3L, (system.get(prescription, "remaining") as Number).toLong())
        }
    }

    @Test
    fun `the pharmacy corrects a prescription's quantity beside the refusal of a fill above it, and compiles`() {
        val pharmacy = File("../examples/pharmacy/pharmacy.velle").readText()
        assertTrue("    prescription.quantity = quantity\n" in pharmacy, "rule ApplyCorrection of the pharmacy no longer assigns the quantity")
        assertTrue("never (FillPrescription where quantity <= 0 or quantity > prescription.quantity)" in pharmacy)
        assertEquals(emptyList(), messages(pharmacy))
    }

    /** The cut-down pharmacy, with the fills counted on the prescription and a guarantee over the count. */
    private fun countingWhatWasDispensed(refusals: String) = """
        act Prescription {
            drugName: text
            quantity: integer
            dispensed: integer initially 0
        }

        never (Prescription where quantity <= 0)
        never (Prescription where dispensed < 0)

        transient act FillPrescription {
            prescription: one Prescription
            quantity: integer
        }

        $refusals

        rule RecordFill when FillPrescription {
            prescription.dispensed = prescription.dispensed + quantity
        }

        transient act CorrectEntry {
            prescription: one Prescription
            quantity: integer
        }

        never (CorrectEntry where quantity <= 0)

        rule ApplyCorrection when CorrectEntry {
            prescription.quantity = quantity
        }
    """.trimIndent()

    private fun prohibitionsCheckedAtTheRequestsOwnCommit(spec: String): List<String> {
        val model = Model(Parser.parse(spec))
        return Validator(model).doorNevers.map { ordinal -> Printer.prohibition(model.nevers[ordinal]) }
    }

    @Test
    fun `a refusal that reads a field another request's rule assigns is among those checked at the request's own commit`() {
        val checkedAtTheCommit = prohibitionsCheckedAtTheRequestsOwnCommit(correctedPrescription)
        assertTrue(checkedAtTheCommit.any { prohibition -> "FillPrescription" in prohibition }, checkedAtTheCommit.toString())
        assertTrue(checkedAtTheCommit.any { prohibition -> "CorrectEntry" in prohibition }, checkedAtTheCommit.toString())
    }

    @Test
    fun `a refusal that reads a field its own request's rule assigns is among those checked at the request's own commit`() {
        val checkedAtTheCommit = prohibitionsCheckedAtTheRequestsOwnCommit(fillLowersWhatIsLeft("never (FillPrescription where quantity > prescription.remaining)"))
        assertEquals(listOf("never (FillPrescription where quantity > prescription.remaining)"), checkedAtTheCommit)
    }

    @Test
    fun `a guarantee that rests on the refusal is proven with the refusal written as one sentence, though another request's rule assigns a field it reads`() {
        assertEquals(emptyList(), messages(countingWhatWasDispensed("never (FillPrescription where quantity <= 0 or quantity > prescription.quantity)")))
    }

    @Test
    fun `without the refusal the same guarantee is shown to be broken`() {
        val withoutTheRefusal = messages(countingWhatWasDispensed(""))
        assertEquals(1, withoutTheRefusal.size, withoutTheRefusal.joinToString("\n"))
        assertTrue("(Prescription where dispensed < 0)" in withoutTheRefusal.single() && "rule 'RecordFill' breaks it" in withoutTheRefusal.single(), withoutTheRefusal.single())
    }
}
