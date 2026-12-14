package velle.prohibitions

import velle.*
import velle.validation.findDoorNevers
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * A refusal, a `never` or `requires` over transient acts only, is read when its request arrives, before any rule of
 * the request runs (Reference §21; `findDoorNevers`). No refusal is read where the transaction closes, one that reads
 * `is held` included. These tests list the refusals of the example specs by the moment each is read, and run a
 * hand-over written with `is held` and without.
 */
class RefusalsReadWhereTheTransactionClosesTest {

    private fun exampleSpecs(): List<File> =
        File("../examples").listFiles().orEmpty().filter { directory -> directory.isDirectory }
            .flatMap { directory -> directory.listFiles().orEmpty().filter { file -> file.extension == "velle" } }
            .sortedBy { file -> file.path }

    private fun isRefusal(model: Model, never: NeverDecl): Boolean {
        val bases = model.basesOfExpr(never.target)
        return bases.isNotEmpty() && bases.all { base -> base in model.transients }
    }

    private fun refusalsReadWhereTheTransactionCloses(file: File): List<String> {
        val model = Model(Parser.parse(file.readText()))
        val checkedAtTheCommit = Validator(model).findDoorNevers()
        return model.nevers.withIndex()
            .filter { (ordinal, never) -> ordinal !in checkedAtTheCommit && isRefusal(model, never) }
            .map { (_, never) -> "${file.path.removePrefix("../")} | ${Printer.prohibition(never)}" }
    }

    @Test
    fun `no refusal of the example specs is read where the transaction closes`() {
        assertEquals(emptyList(), exampleSpecs().flatMap { file -> refusalsReadWhereTheTransactionCloses(file) })
    }

    @Test
    fun `no prohibition in the example specs is over a request and a kept shape together`() {
        val overBoth = exampleSpecs().map { file -> Model(Parser.parse(file.readText())) }.flatMap { model ->
            model.nevers.filter { never ->
                val bases = model.basesOfExpr(never.target)
                bases.any { base -> base in model.transients } && bases.any { base -> base !in model.transients }
            }.map { never -> Printer.prohibition(never) }
        }
        assertEquals(emptyList(), overBoth)
    }

    @Test
    fun `the rule graph's edges name no rule for a rule written over a request itself`() {
        val model = Model(Parser.parse("""
            act Prescription { drugName: text, quantity: integer }
            transient act FillPrescription { prescription: one Prescription, quantity: integer }
            shape Fill { prescription: one Prescription, quantity: integer }
            rule RecordFill when FillPrescription { Fill from { prescription: prescription, quantity: quantity } }
            transient act CorrectEntry { prescription: one Prescription, quantity: integer }
            rule ApplyCorrection when CorrectEntry { prescription.quantity = quantity }
        """.trimIndent()))
        assertEquals(emptyList(), RuleGraphGen.mayFire(model, KindCatalog(model)))
    }

    // ── a sentence over a kept shape, beside the refusal that bounds the request ──

    private fun messages(spec: String): List<String> = Validator.validate(spec).map { diagnostic -> "[${diagnostic.code}] ${diagnostic.message}" }

    private fun idOfAccepted(result: CommitResult): Long = assertIs<CommitResult.Accepted>(result).id

    private fun fillingAPrescription(prohibitionsAndRule: String) = """
        act Prescription {
            drugName: text
            remaining: integer
        }

        transient act FillPrescription {
            prescription: one Prescription
            quantity: integer
        }

        $prohibitionsAndRule
    """.trimIndent()

    @Test
    fun `a sentence over a stored field the request's rule assigns compiles alone, and beside a refusal read when the request arrives`() {
        // no refusal: the rule works within the sentence over the record, and an overdrawing fill is turned away at run time
        val sentenceAlone = messages(fillingAPrescription("""
            never (Prescription where remaining < 0)
            rule RecordFill when FillPrescription { prescription.remaining = prescription.remaining - quantity }
        """.trimIndent()))
        assertEquals(emptyList(), sentenceAlone)

        // the refusal turns the same fill away when the request arrives, before RecordFill runs
        val withTheRefusal = messages(fillingAPrescription("""
            never (Prescription where remaining < 0)
            never (FillPrescription where quantity > prescription.remaining)
            rule RecordFill when FillPrescription { prescription.remaining = prescription.remaining - quantity }
        """.trimIndent()))
        assertEquals(emptyList(), withTheRefusal)
    }

    // ── a hand-over written with `is held` ──

    private val handOverWithoutItsRule = """
        act Employee { name: text }
        act Shop { name: text, manager: one Employee }
        transient act ReplaceManager { shop: one Shop, departing: one Employee, successor: one Employee }
        never (ReplaceManager where departing is held)
    """.trimIndent()

    private val handOver = handOverWithoutItsRule + "\n" + """
        rule ApplyReplace when ReplaceManager {
            shop.manager = successor
            delete departing
        }
    """.trimIndent()

    @Test
    fun `a hand-over read before its rule runs is turned away, since the reference it hands over still holds the one who leaves`() {
        // with no rule nothing can change what holds a record, so the refusal is checked at the request's own commit
        val model = Model(Parser.parse(handOverWithoutItsRule))
        assertEquals(setOf(0), Validator(model).findDoorNevers())
        val system = VelleSystem(model)
        system.scope {
            val departing = idOfAccepted(system.commit("Employee", mapOf("name" to "Ada")))
            val successor = idOfAccepted(system.commit("Employee", mapOf("name" to "Bo")))
            val shop = idOfAccepted(system.commit("Shop", mapOf("name" to "Main", "manager" to departing)))
            val handOver = system.commit("ReplaceManager", mapOf("shop" to shop, "departing" to departing, "successor" to successor))
            assertIs<CommitResult.Refused>(handOver, "the shop still points at the departing employee before any rule runs")
        }
    }

    @Test
    fun `a hand-over written with is held is turned away beside its rule too, since the sentence reads the shop the request finds`() {
        assertEquals(emptyList(), messages(handOver))
        val model = Model(Parser.parse(handOver))
        assertEquals(setOf(0), Validator(model).findDoorNevers())
        val system = VelleSystem(model)
        system.scope {
            val departing = idOfAccepted(system.commit("Employee", mapOf("name" to "Ada")))
            val successor = idOfAccepted(system.commit("Employee", mapOf("name" to "Bo")))
            val shop = idOfAccepted(system.commit("Shop", mapOf("name" to "Main", "manager" to departing)))
            val refused = assertIs<CommitResult.Refused>(system.commit("ReplaceManager", mapOf("shop" to shop, "departing" to departing, "successor" to successor)))
            assertTrue("ReplaceManager where departing is held" in refused.reason, refused.reason)
        }
    }

    @Test
    fun `the same hand-over with no is held sentence goes through when nothing is left pointing at the one who leaves`() {
        val withNoSentence = handOver.lines().filter { line -> "is held" !in line }.joinToString("\n")
        assertEquals(emptyList(), messages(withNoSentence))
        val system = VelleSystem(Model(Parser.parse(withNoSentence)))
        system.scope {
            val departing = idOfAccepted(system.commit("Employee", mapOf("name" to "Ada")))
            val successor = idOfAccepted(system.commit("Employee", mapOf("name" to "Bo")))
            val shop = idOfAccepted(system.commit("Shop", mapOf("name" to "Main", "manager" to departing)))
            idOfAccepted(system.commit("ReplaceManager", mapOf("shop" to shop, "departing" to departing, "successor" to successor)))
            assertEquals(listOf(successor), system.instancesOf("Employee"))
        }
    }

    @Test
    fun `with no is held sentence a rule that deletes a held record compiles, and the runtime turns away the request that would leave the shop pointing at a record that is gone`() {
        val deleteWithNothingAsked = """
            act Employee { name: text }
            act Shop { name: text, manager: one Employee }
            transient act DismissManager { departing: one Employee }
            rule ApplyDismissal when DismissManager {
                delete departing
            }
        """.trimIndent()
        assertEquals(emptyList(), messages(deleteWithNothingAsked))
        val system = VelleSystem(Model(Parser.parse(deleteWithNothingAsked)))
        system.scope {
            val departing = idOfAccepted(system.commit("Employee", mapOf("name" to "Ada")))
            val free = idOfAccepted(system.commit("Employee", mapOf("name" to "Bo")))
            val shop = idOfAccepted(system.commit("Shop", mapOf("name" to "Main", "manager" to departing)))
            val refused = assertIs<CommitResult.Refused>(system.commit("DismissManager", mapOf("departing" to departing)))
            assertTrue("would be left pointing at a deleted record through the required reference manager: one Employee" in refused.reason, refused.reason)
            assertEquals(departing, system.get(shop, "manager"))

            idOfAccepted(system.commit("DismissManager", mapOf("departing" to free)))
            assertEquals(listOf(departing), system.instancesOf("Employee"))
        }
    }

    @Test
    fun `the hand-over of the moderation example goes through when nothing is left pointing at the departing seller, and is turned away while another payout is`() {
        val moderation = File("../examples/moderation/moderation.velle").readText()
        assertEquals(emptyList(), Validator.validate(moderation).filter { diagnostic -> !diagnostic.advisory })
        val system = VelleSystem(Model(Parser.parse(moderation)))
        system.scope {
            val departing = idOfAccepted(system.commit("Seller", mapOf("name" to "Ada")))
            val successor = idOfAccepted(system.commit("Seller", mapOf("name" to "Bo")))
            val firstPayout = idOfAccepted(system.commit("Payout", mapOf("seller" to departing, "amount" to 40)))
            val secondPayout = idOfAccepted(system.commit("Payout", mapOf("seller" to departing, "amount" to 25)))

            val whileAnotherPayoutIsOwed = system.commit("HandOverAndClose", mapOf("payout" to firstPayout, "departing" to departing, "successor" to successor))
            val refused = assertIs<CommitResult.Refused>(whileAnotherPayoutIsOwed)
            assertTrue("would be left pointing at a deleted record through the required reference seller: one Seller" in refused.reason, refused.reason)
            assertEquals(departing, system.get(firstPayout, "seller"))

            idOfAccepted(system.commit("SettlePayout", mapOf("payout" to secondPayout)))
            idOfAccepted(system.commit("HandOverAndClose", mapOf("payout" to firstPayout, "departing" to departing, "successor" to successor)))
            assertEquals(listOf(successor), system.instancesOf("Seller"))
            assertEquals(successor, system.get(firstPayout, "seller"))
        }
    }
}
