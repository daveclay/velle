package velle

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * A refusal, a `never` over a transient act, that reads a field a rule assigns is refused by V10. These tests
 * hold what the validator says of such a spec, and what the runtime does with it when the validator is left out:
 * where the rule belongs to another request, and where it is fired by the refusal's own request.
 */
class RefusalReadsFieldAnotherRequestAssignsTest {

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
    fun `the validator refuses the spec for the refusal alone`() {
        val messages = Validator.validate(correctedPrescription).map { diagnostic -> "[${diagnostic.code}] ${diagnostic.message}" }
        assertEquals(
            listOf(
                "[V10] a 'never' over the request 'FillPrescription' reads 'Prescription.quantity', which rule " +
                    "'ApplyCorrection' assigns, and the compiler cannot yet check a refusal that reads a field a rule " +
                    "assigns. Read a field no rule assigns, or derive 'quantity' from the records the rule writes; a " +
                    "refusal that reads records the request's own rules create is checked after those rules run, so " +
                    "it sees them (Reference §21)",
            ),
            messages,
        )
    }

    @Test
    fun `a fill above a quantity that a correction lowered is refused and nothing of it is stored`() {
        val system = systemWithoutTheValidator(correctedPrescription)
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
    private fun fillLowersWhatIsLeft(refusal: String) = """
        act Prescription {
            drugName: text
            remaining: integer
        }

        transient act FillPrescription {
            prescription: one Prescription
            quantity: integer
        }

        $refusal

        rule RecordFill when FillPrescription {
            prescription.remaining = prescription.remaining - quantity
        }
    """.trimIndent()

    @Test
    fun `a refusal that reads a field its own request's rule assigns is read after the rule has run`() {
        val system = systemWithoutTheValidator(fillLowersWhatIsLeft("never (FillPrescription where quantity > prescription.remaining)"))
        system.scope {
            val prescription = idOfAccepted(system.commit("Prescription", mapOf("drugName" to "amoxicillin", "remaining" to 8)))

            // 5 is no more than the 8 remaining when the request arrives, and more than the 3 its rule leaves
            val fillOfFive = system.commit("FillPrescription", mapOf("prescription" to prescription, "quantity" to 5))
            assertIs<CommitResult.Refused>(fillOfFive, "the refusal reads the 3 that RecordFill leaves, not the 8 the request met")
            assertEquals(8L, (system.get(prescription, "remaining") as Number).toLong())

            // 4 is no more than the 4 its rule leaves
            idOfAccepted(system.commit("FillPrescription", mapOf("prescription" to prescription, "quantity" to 4)))
            assertEquals(4L, (system.get(prescription, "remaining") as Number).toLong())
        }
    }

    @Test
    fun `a refusal written over what its own request's rule leaves turns away the fill that would leave less than nothing`() {
        val system = systemWithoutTheValidator(fillLowersWhatIsLeft("never (FillPrescription where prescription.remaining < 0)"))
        system.scope {
            val prescription = idOfAccepted(system.commit("Prescription", mapOf("drugName" to "amoxicillin", "remaining" to 8)))

            idOfAccepted(system.commit("FillPrescription", mapOf("prescription" to prescription, "quantity" to 5)))
            assertEquals(3L, (system.get(prescription, "remaining") as Number).toLong())

            // 4 would leave -1
            val fillOfFour = system.commit("FillPrescription", mapOf("prescription" to prescription, "quantity" to 4))
            assertIs<CommitResult.Refused>(fillOfFour, "4 is more than the 3 remaining")
            assertEquals(3L, (system.get(prescription, "remaining") as Number).toLong())

            idOfAccepted(system.commit("FillPrescription", mapOf("prescription" to prescription, "quantity" to 3)))
            assertEquals(0L, (system.get(prescription, "remaining") as Number).toLong())
        }
    }

    /** The pharmacy, with the act CorrectEntry also correcting the prescription's quantity. */
    private fun pharmacyCorrectingTheQuantity(): String {
        val pharmacy = File("../examples/pharmacy/pharmacy.velle").readText()
        val correctionFields = "transient act CorrectEntry by Staff {\n    prescription: one Prescription\n    directions: text\n}"
        val correctionAssignment = "    prescription.directions = directions\n}"
        check(correctionFields in pharmacy && correctionAssignment in pharmacy) { "the act CorrectEntry of the pharmacy has changed" }
        return pharmacy
            .replace(correctionFields, correctionFields.removeSuffix("}") + "    quantity: integer\n}\n\nnever (CorrectEntry where quantity <= 0)")
            .replace(correctionAssignment, "    prescription.directions = directions\n    prescription.quantity = quantity\n}")
    }

    @Test
    fun `the pharmacy correcting a prescription's quantity is refused for the refusal alone`() {
        val messages = Validator.validate(pharmacyCorrectingTheQuantity()).map { diagnostic -> "[${diagnostic.code}] ${diagnostic.message}" }
        assertEquals(1, messages.size, messages.joinToString("\n"))
        assertTrue(messages.single().startsWith("[V10] a 'never' over the request 'FillPrescription' reads 'Prescription.quantity', which rule 'ApplyCorrection' assigns"), messages.single())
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
    fun `a refusal that reads a field another request's rule assigns is not among those checked at the request's own commit`() {
        val checkedAtTheCommit = prohibitionsCheckedAtTheRequestsOwnCommit(correctedPrescription)
        assertTrue(checkedAtTheCommit.none { prohibition -> "FillPrescription" in prohibition }, checkedAtTheCommit.toString())
        assertTrue(checkedAtTheCommit.any { prohibition -> "CorrectEntry" in prohibition }, checkedAtTheCommit.toString())
    }

    @Test
    fun `a guarantee that rests on the refusal is not proven while the refusal is checked where the transaction closes`() {
        val refusalInOneSentence = countingWhatWasDispensed("never (FillPrescription where quantity <= 0 or quantity > prescription.quantity)")
        val messages = Validator.validate(refusalInOneSentence).map { diagnostic -> diagnostic.message }
        assertEquals(2, messages.size, messages.joinToString("\n"))
        assertTrue(messages.any { message -> "the compiler cannot yet check a refusal" in message }, messages.joinToString("\n"))
        assertTrue(messages.any { message -> "(Prescription where dispensed < 0)" in message && "rule 'RecordFill'" in message }, messages.joinToString("\n"))
    }

    @Test
    fun `the same guarantee is proven once the half that reads no assigned field is a refusal of its own`() {
        val refusalInTwoSentences = countingWhatWasDispensed(
            "never (FillPrescription where quantity <= 0)\n        never (FillPrescription where quantity > prescription.quantity)",
        )
        val messages = Validator.validate(refusalInTwoSentences).map { diagnostic -> diagnostic.message }
        assertEquals(1, messages.size, messages.joinToString("\n"))
        assertTrue("the compiler cannot yet check a refusal" in messages.single(), messages.single())
    }
}
