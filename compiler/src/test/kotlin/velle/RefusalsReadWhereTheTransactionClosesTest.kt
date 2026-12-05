package velle

import velle.validation.findDoorNevers
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Every refusal, a `never` or `requires` over transient acts only, that the example and survey specs hold and
 * that is read where the transaction closes and not at the request's own commit (`findDoorNevers`). Each is
 * listed with what it reads that a rule writes, creates, or deletes, and whether that rule can run inside the
 * refusal's own request.
 */
class RefusalsReadWhereTheTransactionClosesTest {

    private fun specFiles(): List<File> {
        val exampleSpecs = File("../examples").listFiles().orEmpty().filter { directory -> directory.isDirectory }
            .flatMap { directory -> directory.listFiles().orEmpty().filter { file -> file.extension == "velle" } }
        val surveySpecs = File("../working-docs/examples/survey").listFiles().orEmpty().filter { file -> file.extension == "velle" }
        return (exampleSpecs + surveySpecs).sortedBy { file -> file.path }
    }

    /** The rules a commit of [act] can set off inside its own transaction: those written over the act, and those
     *  the rule graph's edges lead to from them without crossing `after commit` or a schedule. */
    private fun rulesInsideTheRequest(model: Model, act: String): Set<String> {
        val edgesInsideATransaction = RuleGraphGen.mayFire(model, KindCatalog(model)).filter { edge -> !edge.crossesBoundary }
        val writtenOverTheAct = model.rules.values
            .filter { rule -> model.baseOfExpr(rule.condition) == act && rule.preposition != "after" && (rule.triggers.isEmpty() || "commit" in rule.triggers) }
            .map { rule -> rule.name }.toSet()
        val reached = mutableSetOf<String>()
        var sources = writtenOverTheAct + "commit$act" + "env$act"
        while (sources.isNotEmpty()) {
            reached.addAll(sources)
            sources = edgesInsideATransaction.filter { edge -> edge.source in sources }.map { edge -> edge.rule }.toSet() - reached
        }
        return reached
    }

    /** What [never] reads that some rule changes, one line per read and rule. */
    private fun readsARuleChanges(model: Model, validator: Validator, never: NeverDecl): List<String> {
        val reads = model.summaryOfRefExpr(never.target)
        val requestRules = model.basesOfExpr(never.target).flatMap { act -> rulesInsideTheRequest(model, act) }.toSet()
        fun whose(rule: RuleDecl): String = if (rule.name in requestRules) "own request's rule ${rule.name}" else "another rule ${rule.name}"
        val consultedBases = (reads.touchedShapes() + model.basesOfExpr(never.target)).flatMap { shape -> model.basesOf(shape) }.toSet()
        val readFields = reads.fields + reads.collFields
        val assigned = validator.writes.filter { write -> (write.owner to write.member.name) in readFields }
            .map { write -> "${write.owner}.${write.member.name} assigned by ${whose(write.rule)}" }
        val created = model.rules.values.flatMap { rule ->
            rule.body.statements().filterIsInstance<Creation>().map { creation -> model.baseOf(creation.shape) ?: creation.shape }
                .filter { base -> base in consultedBases }.map { base -> "$base created by ${whose(rule)}" }
        }
        val deleted = model.deleteSites.filter { site -> site.shape in consultedBases }
            .map { site -> "${site.shape} deleted by ${whose(site.rule)}" }
        val opaque = if (reads.opaque) listOf("a read the compiler does not follow") else emptyList()
        return (assigned + created + deleted + opaque).distinct().sorted()
    }

    private fun refusalsReadWhereTheTransactionCloses(file: File): List<String> {
        val model = Model(Parser.parse(file.readText()))
        val validator = Validator(model)
        val checkedAtTheCommit = validator.findDoorNevers()
        return model.nevers.withIndex()
            .filter { (ordinal, never) -> ordinal !in checkedAtTheCommit && validator.isRefusalOverTransientActsOnly(model, never) }
            .map { (_, never) ->
                val where = file.path.removePrefix("../")
                "$where | ${Printer.prohibition(never)} | ${readsARuleChanges(model, validator, never).joinToString("; ")}"
            }
    }

    private fun Validator.isRefusalOverTransientActsOnly(model: Model, never: NeverDecl): Boolean {
        val bases = model.basesOfExpr(never.target)
        return bases.isNotEmpty() && bases.all { base -> base in model.transients }
    }

    private fun parsed(file: File): Model? = try { Model(Parser.parse(file.readText())) } catch (notASpec: VelleSyntaxError) { null }

    private fun isRefusal(model: Model, never: NeverDecl): Boolean = Validator(model).isRefusalOverTransientActsOnly(model, never)

    @Test
    fun `the refusals of the example and survey specs that are read where the transaction closes`() {
        val found = specFiles().filter { file -> parsed(file) != null }.flatMap { file -> refusalsReadWhereTheTransactionCloses(file) }
        assertEquals(
            listOf(
                "examples/membership/membership.velle | never (AssignTicket where ticket is ClosedTicket) | TicketClosure created by another rule RecordTicketClosure",
                "examples/moderation/moderation.velle | never (CloseAccount where seller is held) | Payout deleted by another rule ApplySettle; Payout.seller assigned by another rule ApplyHandOver",
                "examples/moderation/moderation.velle | never (HandOverAndClose where departing is held) | Payout deleted by another rule ApplySettle; Payout.seller assigned by own request's rule ApplyHandOver",
                "examples/peptides/peptides.velle | never (PlantTrial where trial is not PermittedTrial) | FieldTrial created by another rule ApproveFieldTrial",
                "examples/pharmacy/pharmacy.velle | SetReorderPoint requires (actor to be Administrator) or (actor to be Pharmacist) | Staff created by another rule RecordHire",
                "examples/pharmacy/pharmacy.velle | CountLot requires (actor to be Technician) or (actor to be Pharmacist) | Staff created by another rule RecordHire",
                "examples/pharmacy/pharmacy.velle | FillPrescription requires (filledBy to be Technician) or (filledBy to be Pharmacist) | Staff created by another rule RecordHire",
                "examples/pharmacy/pharmacy.velle | never (FillPrescription where (lot is ExpiredLot) or (lot is QuarantinedLot)) | Quarantine created by another rule QuarantineExpired; Quarantine created by another rule QuarantineRecalled",
                "examples/pharmacy/pharmacy.velle | never (VerifyFill where (actor == fill.filledBy) and (fill.lot.drug is Controlled)) | Fill created by another rule RecordFill",
                "examples/pharmacy/pharmacy.velle | PickUp requires (fill to be VerifiedFill) and (not (exists ReturnToStock for fill)) | ReturnToStock created by another rule ReturnUncollected; Verification created by another rule RecordVerification",
                "examples/pharmacy/pharmacy.velle | never (PickUp where fill is CounsellingDue) | Fill created by another rule RecordFill; Verification created by another rule RecordVerification",
                "examples/pharmacy/pharmacy.velle | never (PickUp where amountPaid < fill.amountDue) | Claim created by another rule SubmitClaim; ClaimResponse created by another rule RecordAdjudication; Fill created by another rule RecordFill",
                "examples/pharmacy/pharmacy.velle | HireStaff requires actor to be Administrator | Staff created by own request's rule RecordHire",
                "examples/pharmacy/pharmacy.velle | WithdrawPriceChange requires actor to be Administrator | Staff created by another rule RecordHire",
                "examples/pharmacy/pharmacy.velle | VoidEntry requires actor to be Pharmacist | Staff created by another rule RecordHire",
                "examples/pharmacy/pharmacy.velle | VerifyFill requires actor to be LicensedPharmacist | Staff created by another rule RecordHire",
                "examples/vendors/vendors.velle | ChangePrice requires exists (VendorAssignment where (staff == this.actor) and (vendor == this.product.vendor)) | Product created by another rule RecordProduct; VendorAssignment created by another rule RecordAssignment",
                "examples/vendors/vendors.velle | never (ChangePrice where price < product.cost) | Product created by another rule RecordProduct",
                "working-docs/examples/survey/24-delete-and-hand-over-one-request.velle | never (ReplaceManager where departing is held) | Shop.manager assigned by own request's rule ApplyReplace",
                "working-docs/examples/survey/24-delete-and-point-at-one-rule-accepted.velle | never (CloseAccount where seller is held) | Listing created by own request's rule ApplyClose",
                "working-docs/examples/survey/24-delete-and-point-at-two-rules-refused.velle | never (CloseAccount where seller is held) | Listing created by own request's rule LeaveFarewell",
                "working-docs/examples/survey/73-refusal-reads-assigned-field-refused.velle | never (FillPrescription where (quantity <= 0) or (quantity > prescription.quantity)) | Prescription.quantity assigned by another rule ApplyCorrection",
            ).joinToString("\n"),
            found.joinToString("\n"),
        )
    }

    @Test
    fun `of the forty-six refusals in the example and survey specs twenty-four are checked at the request's own commit`() {
        val models = specFiles().mapNotNull { file -> parsed(file) }
        val refusals = models.sumOf { model -> model.nevers.count { never -> isRefusal(model, never) } }
        val checkedAtTheCommit = models.sumOf { model ->
            val atTheCommit = Validator(model).findDoorNevers()
            model.nevers.withIndex().count { (ordinal, never) -> ordinal in atTheCommit && isRefusal(model, never) }
        }
        assertEquals(46 to 24, refusals to checkedAtTheCommit)
    }

    @Test
    fun `no prohibition in the example and survey specs is over a request and a kept shape together`() {
        val overBoth = specFiles().mapNotNull { file -> parsed(file) }.flatMap { model ->
            model.nevers.filter { never ->
                val bases = model.basesOfExpr(never.target)
                bases.any { base -> base in model.transients } && bases.any { base -> base !in model.transients }
            }.map { never -> Printer.prohibition(never) }
        }
        assertEquals(emptyList(), overBoth)
    }

    @Test
    fun `the rule graph's edges name no rule for a rule written over a request itself`() {
        // rule RecordFill is written over the bare request FillPrescription, and ApplyCorrection over CorrectEntry
        val model = Model(Parser.parse(File("../working-docs/examples/survey/73-refusal-reads-assigned-field-refused.velle").readText()))
        assertEquals(emptyList(), RuleGraphGen.mayFire(model, KindCatalog(model)))
        assertEquals(setOf("RecordFill"), rulesInsideTheRequest(model, "FillPrescription") - "commitFillPrescription" - "envFillPrescription")
    }

    // ── what the author of a refusal that reads what its own request changes would write over a kept shape ──

    private fun messages(spec: String): List<String> = Validator.validate(spec).map { diagnostic -> "[${diagnostic.code}] ${diagnostic.message}" }

    private fun idOfAccepted(result: CommitResult): Long = assertIs<CommitResult.Accepted>(result).id

    /** The tool lending of `RefusalReadsAssignedFieldTest`, with the sentence written over the tool and not over the request. */
    private val lendingConstrainedOnTheTool = """
        act Tool { name: text }
        transient act Borrow { tool: one Tool }
        shape Loan { tool: one Tool }
        shape Return { loan: one Loan  returnedOn: Date }
        rule LendTool when Borrow { Loan from { tool: tool } }
        transient act ReturnTool { loan: one Loan }
        rule TakeBackTool when ReturnTool { Return from { loan: loan, returnedOn: today } }
        never (Tool where count(loans where not exists (returns)) > 1)
    """.trimIndent()

    @Test
    fun `a constraint over the tool compiles today and turns the second borrowing away where the transaction closes`() {
        assertEquals(emptyList(), messages(lendingConstrainedOnTheTool))
        val system = VelleSystem(Model(Parser.parse(lendingConstrainedOnTheTool)))
        system.scope {
            val tool = idOfAccepted(system.commit("Tool", mapOf("name" to "drill")))
            idOfAccepted(system.commit("Borrow", mapOf("tool" to tool)))
            val secondBorrowing = assertIs<CommitResult.Refused>(system.commit("Borrow", mapOf("tool" to tool)))
            assertTrue("Tool where count(loans where not (exists (returns))) > 1" in secondBorrowing.reason, secondBorrowing.reason)
        }
    }

    private fun fillingAPrescription(prohibitionsAndRule: String) = """
        act Prescription {
            drugName: text
            allowed: integer
            remaining: integer
        }

        transient act FillPrescription {
            prescription: one Prescription
            quantity: integer
        }

        $prohibitionsAndRule
    """.trimIndent()

    @Test
    fun `a sentence over a stored field the request's rule assigns is a guarantee, and nothing but a refusal checked at the commit proves it`() {
        // no refusal: the rule is shown to break the guarantee, so the sentence over the record does not compile alone
        val guaranteeAlone = messages(fillingAPrescription("""
            never (Prescription where remaining < 0)
            rule RecordFill when FillPrescription { prescription.remaining = prescription.remaining - quantity }
        """.trimIndent()))
        assertEquals(1, guaranteeAlone.size, guaranteeAlone.joinToString("\n"))
        assertTrue("rule 'RecordFill' breaks it" in guaranteeAlone.single(), guaranteeAlone.single())

        // the refusal an author would write under "a refusal reads the books before its rules": today it is the V10
        // error, and being read where the transaction closes it proves nothing, so the guarantee is still broken
        val withTheRefusalReadAtTheEnd = messages(fillingAPrescription("""
            never (Prescription where remaining < 0)
            never (FillPrescription where quantity > prescription.remaining)
            rule RecordFill when FillPrescription { prescription.remaining = prescription.remaining - quantity }
        """.trimIndent()))
        assertEquals(2, withTheRefusalReadAtTheEnd.size, withTheRefusalReadAtTheEnd.joinToString("\n"))
        assertTrue(withTheRefusalReadAtTheEnd.any { message -> "rule 'RecordFill' breaks it" in message })
        assertTrue(withTheRefusalReadAtTheEnd.any { message -> "the compiler cannot yet check a refusal" in message })

        // the same arithmetic with the refusal checked at the commit today, since no rule assigns `allowed`: proven
        val withARefusalCheckedAtTheCommit = messages(fillingAPrescription("""
            never (Prescription where remaining < 0)
            never (FillPrescription where quantity > prescription.allowed)
            rule RecordFill when FillPrescription { prescription.remaining = prescription.allowed - quantity }
        """.trimIndent()))
        assertEquals(emptyList(), withARefusalCheckedAtTheCommit)
    }

    @Test
    fun `a hand-over read before its rule runs is turned away, since the reference it hands over still holds the one who leaves`() {
        // `working-docs/examples/survey/24-delete-and-hand-over-one-request.velle` without rule ApplyReplace: with no
        // rule the refusal is checked at the request's own commit, which is the books before the hand-over
        val handOverWithoutItsRule = """
            act Employee { name: text }
            act Shop { name: text, manager: one Employee }
            transient act ReplaceManager { shop: one Shop, departing: one Employee, successor: one Employee }
            never (ReplaceManager where departing is held)
        """.trimIndent()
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
}
