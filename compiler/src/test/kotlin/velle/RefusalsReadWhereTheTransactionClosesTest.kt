package velle

import velle.validation.findDoorNevers
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * A refusal, a `never` or `requires` over transient acts only, is read when its request arrives, before any rule of
 * the request runs (Reference §21; `findDoorNevers`). The one refusal read where the transaction closes is one that
 * reads `is held` beside a rule that can change what holds a record. These tests list the refusals of the example
 * specs by the moment each is read, and run a hand-over written with `is held`.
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
    fun `the refusals of the example specs that are read where the transaction closes all read is held`() {
        assertEquals(
            listOf(
                "examples/moderation/moderation.velle | never (CloseAccount where seller is held)",
                "examples/moderation/moderation.velle | never (HandOverAndClose where departing is held)",
            ).joinToString("\n"),
            exampleSpecs().flatMap { file -> refusalsReadWhereTheTransactionCloses(file) }.joinToString("\n"),
        )
    }

    @Test
    fun `every other refusal of the example specs is checked at the request's own commit`() {
        val models = exampleSpecs().map { file -> Model(Parser.parse(file.readText())) }
        val refusals = models.sumOf { model -> model.nevers.count { never -> isRefusal(model, never) } }
        val checkedAtTheCommit = models.sumOf { model ->
            val atTheCommit = Validator(model).findDoorNevers()
            model.nevers.withIndex().count { (ordinal, never) -> ordinal in atTheCommit && isRefusal(model, never) }
        }
        assertEquals(2, refusals - checkedAtTheCommit)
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
    fun `a sentence over a stored field the request's rule assigns is a guarantee, and the refusal read when the request arrives proves it`() {
        // no refusal: the rule is shown to break the guarantee, so the sentence over the record does not compile alone
        val guaranteeAlone = messages(fillingAPrescription("""
            never (Prescription where remaining < 0)
            rule RecordFill when FillPrescription { prescription.remaining = prescription.remaining - quantity }
        """.trimIndent()))
        assertEquals(1, guaranteeAlone.size, guaranteeAlone.joinToString("\n"))
        assertTrue("rule 'RecordFill' breaks it" in guaranteeAlone.single(), guaranteeAlone.single())

        // the refusal holds of the request before RecordFill runs, and no other rule of the request changes what it reads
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
    fun `a hand-over beside the rule that moves the reference is read where the transaction closes, and goes through when nothing is left pointing at the one who leaves`() {
        assertEquals(emptyList(), messages(handOver))
        val model = Model(Parser.parse(handOver))
        assertEquals(emptySet(), Validator(model).findDoorNevers())
        val system = VelleSystem(model)
        system.scope {
            val departing = idOfAccepted(system.commit("Employee", mapOf("name" to "Ada")))
            val successor = idOfAccepted(system.commit("Employee", mapOf("name" to "Bo")))
            val shop = idOfAccepted(system.commit("Shop", mapOf("name" to "Main", "manager" to departing)))
            idOfAccepted(system.commit("ReplaceManager", mapOf("shop" to shop, "departing" to departing, "successor" to successor)))
            assertEquals(listOf(successor), system.instancesOf("Employee"))
        }
    }

    @Test
    fun `with no is held sentence the validator refuses a rule that deletes a held record, and the runtime alone would store a required reference to a record that is gone`() {
        val deleteWithNothingAsked = """
            act Employee { name: text }
            act Shop { name: text, manager: one Employee }
            transient act DismissManager { departing: one Employee }
            rule ApplyDismissal when DismissManager {
                delete departing
            }
        """.trimIndent()
        val refusedByTheValidator = messages(deleteWithNothingAsked)
        assertEquals(1, refusedByTheValidator.size, refusedByTheValidator.joinToString("\n"))
        assertTrue(refusedByTheValidator.single().startsWith("[V24] rule 'ApplyDismissal' deletes a 'Employee' ('delete departing'), and 'Shop.manager: one Employee' holds the record it points at"), refusedByTheValidator.single())

        // the validator left out: nothing at run time turns the transaction away where it closes
        val system = VelleSystem(Model(Parser.parse(deleteWithNothingAsked)))
        system.scope {
            val departing = idOfAccepted(system.commit("Employee", mapOf("name" to "Ada")))
            val shop = idOfAccepted(system.commit("Shop", mapOf("name" to "Main", "manager" to departing)))
            idOfAccepted(system.commit("DismissManager", mapOf("departing" to departing)))
            assertEquals(emptyList(), system.instancesOf("Employee"))
            assertEquals(listOf(shop), system.instancesOf("Shop"))
            assertEquals(null, system.get(shop, "manager"), "the shop's required manager reads as absent")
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
            assertTrue("departing is held" in refused.reason, refused.reason)
            assertEquals(departing, system.get(firstPayout, "seller"))

            idOfAccepted(system.commit("SettlePayout", mapOf("payout" to secondPayout)))
            idOfAccepted(system.commit("HandOverAndClose", mapOf("payout" to firstPayout, "departing" to departing, "successor" to successor)))
            assertEquals(listOf(successor), system.instancesOf("Seller"))
            assertEquals(successor, system.get(firstPayout, "seller"))
        }
    }
}
