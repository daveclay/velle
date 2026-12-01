package velle

import java.math.BigDecimal
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * What the validator says today of a flow of several rules inside one commit, beside what the runtime does with
 * it (OQ281). The validator proves a prohibition one rule's firing at a time (checks.md V10), and asks nothing
 * of a record a rule creates inside an act's transaction (checks.md V29 covers a firing with nobody asking), so
 * it accepts a flow that refuses every request and refuses a flow that ends in a state the spec allows.
 */
class WholeCommitProbeTest {

    private fun surveyFile(name: String): String {
        var directory: Path? = Path.of("").toAbsolutePath()
        while (directory != null && !Files.isDirectory(directory.resolve("working-docs"))) directory = directory.parent
        return Files.readString(directory!!.resolve("working-docs/examples/survey/$name"))
    }

    private fun messages(spec: String): List<String> = Validator.validate(spec).map { diagnostic -> diagnostic.toString() }

    @Test
    fun `an order approved and shipped by two rules at its own commit, beside a constraint that no order is shipped unpaid, validates and every Order is refused`() {
        val spec = surveyFile("69-whole-commit-chain-accepted.velle")
        assertEquals(emptyList(), messages(spec))
        val system = VelleSystem(Model(Parser.parse(spec)))
        system.scope {
            val refused = assertIs<CommitResult.Refused>(system.commit("Order", mapOf("total" to BigDecimal("10"))))
            val producedShapes = refused.rejection!!.produced.map { snapshot -> snapshot.shape }
            assertEquals(listOf("Approval", "Shipment"), producedShapes)
        }
    }

    @Test
    fun `a payment that leaves an invoice paid and unsettled until a second rule settles it in the same transaction is refused by V10, and the runtime accepts it`() {
        val spec = surveyFile("70-whole-commit-repair-refused.velle")
        val refusedByTheValidator = messages(spec)
        assertEquals(1, refusedByTheValidator.size, refusedByTheValidator.toString())
        assertTrue(refusedByTheValidator.single().startsWith("[V10]"), refusedByTheValidator.single())
        assertTrue("rule 'ApplyPayment' breaks it" in refusedByTheValidator.single(), refusedByTheValidator.single())
        val system = VelleSystem(Model(Parser.parse(spec)))
        system.scope {
            val invoice = assertIs<CommitResult.Accepted>(system.commit("Invoice", mapOf("total" to BigDecimal("10")))).id
            assertIs<CommitResult.Accepted>(system.commit("Payment", mapOf("invoice" to invoice, "amount" to BigDecimal("10"))))
            assertEquals(true, system.get(invoice, "settled"))
        }
    }

    @Test
    fun `two prohibitions that between them forbid every amount of a deposit validate, and a deposit of any amount is refused`() {
        val spec = surveyFile("71-contradicting-refusals-accepted.velle")
        assertEquals(emptyList(), messages(spec))
        assertEquals(emptyList(), Validator.advisories(spec).map { advisory -> advisory.toString() })
        val system = VelleSystem(Model(Parser.parse(spec)))
        system.scope {
            assertIs<CommitResult.Refused>(system.commit("Deposit", mapOf("amount" to BigDecimal("3"))))
            assertIs<CommitResult.Refused>(system.commit("Deposit", mapOf("amount" to BigDecimal("8"))))
        }
    }

    @Test
    fun `a refinement no record can be in, with a rule over it, validates with no error and no advisory`() {
        val spec = surveyFile("72-empty-refinement-accepted.velle")
        assertEquals(emptyList(), messages(spec))
        assertEquals(emptyList(), Validator.advisories(spec).map { advisory -> advisory.toString() })
    }
}
