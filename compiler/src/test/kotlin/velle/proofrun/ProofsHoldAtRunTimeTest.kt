package velle.proofrun

import org.junit.jupiter.api.Tag
import velle.constraints.ConstraintsKeptAtClose
import velle.Validator
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * A check on the validator itself (checks.md, opening): every spec the validator accepts is run through the
 * runtime for every sequence of up to [DEPTH] steps, each step an act or a schedule's tick, and for every
 * sequence of up to [DEPTH_IN_GROWN_WORLD] steps from a small world grown first, and the test fails
 * when a run breaks something the validator claims to have proven ([BrokenClaim]). A refusal is an ordinary
 * outcome, except a refusal by a constraint the rules keep only where the transaction closes, which shows the
 * proof of that wrong ([ConstraintsKeptAtClose]). The specs are every system under `examples/`, every file under
 * `working-docs/examples/survey/` that validates, and the ones written here. Slow by nature, the test is tagged `slow` and runs only with the
 * slow tests (`tools/work test`, which passes `-PslowTests`).
 *
 * A claim a run is known to break is listed in [knownFindings] with the tag of the question that holds it, so
 * the test still fails on anything new, and on a listed finding that no run shows any more.
 */
@Tag("slow")
class ProofsHoldAtRunTimeTest {

    /**
     * Two rules open a flag for one account under their own `not exists OpenDelinquencyFlag for this`, and one
     * commit takes the account into both conditions, so the account gets two open flags. V12 refuses
     * the read `(OpenDelinquencyFlag for account)`, since no constraint says an account has at most one open
     * flag (`compiler/src/test/kotlin/velle/conditions/SingularProofCreationGuardTest.kt`). It is run here all the same,
     * with the read taken as one record, so the check of a read that finds two has a break to find.
     */
    private val twoOpeningRules = """
        shape Account as act { balance: decimal }
        shape BalanceReport as act { account: one Account, reported: decimal }
        shape DelinquencyFlag { account: one Account, note: text }
        shape DelinquencyResolution { flag: one DelinquencyFlag?, resolvedOn: Date initially today }
        shape Delinquent = Account where balance < 0
        shape Owing = Account where balance < 10
        shape OpenDelinquencyFlag = DelinquencyFlag where not exists DelinquencyResolution for this
        rule RecordBalance when BalanceReport { account.balance = reported }
        rule OpenDelinquencyEpisode when (Delinquent where not exists OpenDelinquencyFlag for this) {
            DelinquencyFlag from { account: this, note: "opened" }
        }
        rule OpenOwingEpisode when (Owing where not exists OpenDelinquencyFlag for this) {
            DelinquencyFlag from { account: this, note: "owing" }
        }
        shape Letter { body: text? }
        shape Reminder as act { account: one Account }
        rule Remind when Reminder { Letter from { body: (OpenDelinquencyFlag for account)?.note } }
    """.trimIndent()

    /**
     * A rule guarded by `not done` whose body sets `done` to false: the task stays in `OpenTask`, so the rule fires
     * for it again at every tick. V2 refuses it, since the body sets the flag its guard tests to something other
     * than true. It is run here with the claim V2 made before it refused this spec, that `Remind` makes its own
     * condition false ([claimThatRemindDisarmsItself]), so the check of a rule that fires twice has a break to find.
     */
    private val flagSetBackToFalse = """
        shape Task as act { title: text, done: boolean initially false }
        shape OpenTask = Task where not done
        shape Reminder { task: one Task }
        rule Remind when OpenTask after commit, Daily {
            done = false
            Reminder from { task: this }
        }
    """.trimIndent()

    /** The validator's claims about [flagSetBackToFalse], with `Remind` read as making its own condition false. */
    private fun claimThatRemindDisarmsItself(): ProvenClaims =
        provenClaims(flagSetBackToFalse).copy(rulesThatDisarmThemselves = setOf("Remind"))

    /**
     * `Settle` fires only for an invoice paid more than its total, so a payment of exactly the total leaves the
     * invoice paid and unsettled with no rule to settle it. V10 refuses the payment rule
     * (`compiler/src/test/kotlin/velle/constraints/ConstraintAtTransactionCloseTest.kt`). It is run here all the same, with the
     * claim that the constraint refuses no act ([claimThatOverpaymentSettlingKeepsTheConstraint]), so the check of
     * an act a kept constraint refuses has a break to find.
     */
    private val settlingOnlyAnOverpaidInvoice = ConstraintsKeptAtClose.invoices("paid > total and not settled")

    private fun claimThatOverpaymentSettlingKeepsTheConstraint(): ProvenClaims {
        val claims = provenClaims(settlingOnlyAnOverpaidInvoice)
        return claims.copy(constraintsThatRefuseNoAct = claims.constraintsOverStoredRecords)
    }

    /** Each claim a run is known to break, to the tag of the question that holds it. */
    private val knownFindings: Map<Finding, String> = emptyMap()

    @Test
    fun `no run of an accepted spec breaks what the validator proved`() {
        val corpus = exampleSystems() + surveyFiles()
        val reports = corpus.filter { (_, source) -> validates(source) }
            .map { (name, source) -> explored(name, source) }
        val shown = reports.flatMap { report -> report.findings.entries }.associate { (finding, steps) -> finding to steps }
        shown.forEach { (finding, steps) -> println("$finding (${knownFindings[finding] ?: "new"})\n    after ${steps.joinToString(", then ")}") }

        val newFindings = shown.filterKeys { finding -> finding !in knownFindings }
        val noLongerShown = knownFindings.filterKeys { finding -> finding !in shown }
        assertTrue(newFindings.isEmpty() && noLongerShown.isEmpty(), failureMessage(newFindings, noLongerShown))
    }

    /**
     * checks.md V10, "kept where the transaction closes": each spec of [ConstraintsKeptAtClose.accepted] has a rule
     * whose own firing leaves a record in the state a constraint forbids, accepted on the proof that another rule
     * takes it out before the transaction closes. A run shows the proof wrong when the constraint refuses an act or
     * a firing, since the runtime checks it where the transaction closes, or when a forbidden record stands.
     */
    @Test
    fun `no run breaks a constraint the rules keep only where the transaction closes`() {
        val shown = ConstraintsKeptAtClose.accepted.flatMap { (name, source) ->
            assertTrue(validates(source), "$name is no longer accepted")
            val claims = provenClaims(source)
            explored(name, source, claims.copy(constraintsThatRefuseNoAct = claims.constraintsOverStoredRecords)).findings.entries
        }.associate { (finding, steps) -> finding to steps }

        assertTrue(shown.isEmpty(), failureMessage(shown, emptyMap()))
    }

    /** [DEPTH], or another depth to try by hand, given as `VELLE_PROOF_RUN_DEPTH`. */
    private val depth: Int = System.getenv("VELLE_PROOF_RUN_DEPTH")?.toInt() ?: DEPTH

    /** A spec that parses and draws no error from the validator. */
    private fun validates(source: String): Boolean =
        runCatching { Validator.validate(source).isEmpty() }.getOrDefault(false)

    /** The report of [name], printed as soon as it is done, with how long it took. */
    private fun explored(name: String, source: String, claims: ProvenClaims = provenClaims(source)): ExplorationReport {
        val started = System.nanoTime()
        val report = try {
            SequenceExplorer(name, source, depth, DEPTH_IN_GROWN_WORLD, claims).explore()
        } catch (failure: Exception) {
            throw AssertionError("$name could not be run: ${failure.message}", failure)
        }
        println("${report.summary()} in ${(System.nanoTime() - started) / 1_000_000} ms")
        if (System.getenv("VELLE_PROOF_RUN_REFUSALS") != null) println(report.refusalSummary())
        return report
    }

    // ── each check finds what it looks for ───────────────────────────────────

    /** A rule on a schedule creates a `Notice` that a constraint over `Notice` reads, which V29 refuses. */
    private val noticeWithoutARequest = """
        shape Account as act { balance: decimal }
        shape Notice { account: one Account }
        never (Notice where account.balance < 0)
        rule Notify when (Account where not exists Notice for this) on Daily {
            Notice from { account: this }
        }
    """.trimIndent()

    /**
     * A constraint that reads the clock, which V30 refuses: an invoice ages into it with no act to refuse. The
     * rule on `Daily` gives the run a tick, which moves the clock a day.
     */
    private val invoiceAgingIntoAConstraint = """
        shape Invoice as act { due: Date }
        never (Invoice where due < today)
        shape Note as act { body: text }
        shape Filed { note: one Note }
        rule File when (Note where not exists Filed for this) on Daily {
            Filed from { note: this }
        }
    """.trimIndent()

    /**
     * Each check finds the break it looks for when the validator's claim is false: on the two specs above
     * and on [twoOpeningRules], which the validator refuses and which are run here all the same, on
     * [flagSetBackToFalse] with the claim V2 once made about it, and on [settlingOnlyAnOverpaidInvoice] with the
     * claim that its constraint refuses no act. A check that found nothing would pass the test above while checking nothing.
     */
    @Test
    fun `each check finds the break it looks for`() {
        val expected = mapOf(
            "notice-without-a-request" to (noticeWithoutARequest to BrokenClaim.FIRING_WITHOUT_A_REQUEST_REFUSED),
            "invoice-aging-into-a-constraint" to (invoiceAgingIntoAConstraint to BrokenClaim.RECORD_A_CONSTRAINT_FORBIDS),
            "flag-set-back-to-false" to (flagSetBackToFalse to BrokenClaim.RULE_FIRED_TWICE_FOR_ONE_RECORD),
            "two-opening-rules" to (twoOpeningRules to BrokenClaim.SINGULAR_READ_FINDS_TWO),
            "settling-only-an-overpaid-invoice" to (settlingOnlyAnOverpaidInvoice to BrokenClaim.ACT_REFUSED_BY_A_CONSTRAINT_THE_RULES_KEEP),
        )
        val claimsGiven = mapOf(
            "flag-set-back-to-false" to claimThatRemindDisarmsItself(),
            "settling-only-an-overpaid-invoice" to claimThatOverpaymentSettlingKeepsTheConstraint(),
        )
        for ((name, specAndClaim) in expected) {
            val (source, claim) = specAndClaim
            val claims = claimsGiven[name] ?: provenClaims(source)
            val claimsBroken = explored(name, source, claims).findings.keys.map { finding -> finding.claim }
            assertTrue(claim in claimsBroken, "$name: expected '${claim.sentence}', found $claimsBroken")
        }
    }

    /**
     * `Settle` fires for an invoice, `Unsettle` takes the invoice back into the condition of `Settle` inside the
     * same transaction, and `Settle` fires for it again ([ConstraintsKeptAtClose.UNSETTLE_ONCE_SETTLED]). The
     * invoice left the condition between the two firings, so the second is a new episode and breaks no claim.
     */
    @Test
    fun `a rule that fires twice in one transaction for a record that left its condition in between breaks no claim`() {
        val source = ConstraintsKeptAtClose.invoices(more = ConstraintsKeptAtClose.UNSETTLE_ONCE_SETTLED)
        assertTrue("Settle" in provenClaims(source).rulesThatDisarmThemselves, "Settle is no longer read as making its own condition false")

        val shown = explored("unsettle once settled", source).findings

        assertTrue(shown.isEmpty(), failureMessage(shown, emptyMap()))
    }

    private fun failureMessage(newFindings: Map<Finding, List<Step>>, noLongerShown: Map<Finding, String>): String =
        newFindings.entries.joinToString("\n") { (finding, steps) -> "$finding\n    after ${steps.joinToString(", then ")}" } +
            noLongerShown.entries.joinToString("\n", prefix = "\n") { (finding, tag) -> "no run shows $finding any more; remove its line ($tag)" }

    // ── the specs ────────────────────────────────────────────────────────────

    /** Every `.velle` file in each folder under `examples/`, whatever its name. */
    private fun exampleSystems(): List<Pair<String, String>> {
        val examples = repositoryRoot().resolve("examples")
        return Files.list(examples).use { directories -> directories.toList() }.sorted()
            .filter { directory -> Files.isDirectory(directory) }
            .flatMap { directory -> velleFilesIn(directory) }
            .map { spec -> "examples/${spec.fileName}" to Files.readString(spec) }
    }

    private fun velleFilesIn(directory: Path): List<Path> =
        Files.list(directory).use { files -> files.toList() }.sorted()
            .filter { file -> file.fileName.toString().endsWith(".velle") }

    /** Every file under `working-docs/examples/survey/`; the ones that do not validate are left out by the caller. */
    private fun surveyFiles(): List<Pair<String, String>> {
        val survey = repositoryRoot().resolve("working-docs/examples/survey")
        return Files.list(survey).use { files -> files.toList() }.sorted()
            .filter { file -> file.fileName.toString().endsWith(".velle") }
            .map { file -> "survey/${file.fileName}" to Files.readString(file) }
    }

    private fun repositoryRoot(): Path {
        var directory: Path? = Path.of("").toAbsolutePath()
        while (directory != null && !Files.isDirectory(directory.resolve("examples"))) directory = directory.parent
        return directory ?: error("examples/ not found above the working directory")
    }

    private companion object {
        /** Every sequence of up to this many steps is tried. */
        const val DEPTH = 4
        /** And every sequence of up to this many steps from a world grown by committing each act in turn. */
        const val DEPTH_IN_GROWN_WORLD = 2
    }
}
