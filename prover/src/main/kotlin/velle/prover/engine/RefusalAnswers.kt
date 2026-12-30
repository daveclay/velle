package velle.prover.engine

import velle.prover.conditions.Conditions
import velle.prover.tableau.Example
import velle.prover.tableau.GateAnswer
import velle.prover.tableau.GateFinding
import velle.prover.tableau.RefusalFinding
import velle.prover.tableau.RefusalKind
import velle.prover.tableau.Refusals
import velle.prover.tableau.SpecRefusals
import velle.prover.tableau.WitnessBounds
import velle.prover.tableau.WitnessResult
import velle.prover.tableau.WitnessSearch
import velle.prover.tableau.WitnessTarget
import velle.Model
import velle.proof.ConstraintVerdict
import velle.proof.GateQuestion
import velle.proof.GateVerdict
import velle.proof.RuleAgainstConstraint
import velle.proof.WitnessSearchLength

/**
 * The validator's questions that the refusal analysis answers (checks.md, "Searching for a sequence of requests"): whether a rule's write meets a member of a
 * refinement whose gate forbids the write, and whether a rule's firing ends its transaction in a state that a
 * constraint forbids. The analysis runs once for the spec, proves the facts that the rules keep, and judges a rule only
 * in the books that the requests and the rules can produce. A failure counts as reached only with a sequence of steps
 * from empty books that the runtime confirms step by step.
 */
internal class RefusalAnswers(
    private val model: Model,
    /** The spec's constraints as the analysis reads them, a constraint over a union read per operand; [conditions] reads its spec. */
    private val perOperand: ConstraintsPerOperand,
    private val conditions: Conditions,
    private val examples: ExampleForVelle,
    private val searchLength: WitnessSearchLength,
    /** What the runtime says of the books of a notice, for a firing of a rule, set off from those books ([RuntimeWitness.confirmRecords]). */
    private val confirmRecords: (books: Example, rule: String, expected: ExpectedRefusal) -> RecordsConfirmation =
        { books, rule, expected -> RuntimeWitness(model).confirmRecords(books, rule, expected) },
) {
    private val searchBounds = WitnessBounds(maxSteps = searchLength.steps, maxStates = searchLength.states, millis = Long.MAX_VALUE)

    private val analysis: SpecRefusals? by lazy {
        runCatching { Refusals(conditions, witness = searchBounds, searchRefused = { false }).apply { askFills = false }.run("spec") }.getOrNull()
    }

    fun gateVerdict(question: GateQuestion): GateVerdict {
        val finding = analysis?.gates?.firstOrNull { finding ->
            finding.rule == question.rule && finding.refinement == question.refinement && finding.target == question.target
        } ?: return GateVerdict.NotAsked
        return when (finding.answer) {
            GateAnswer.SAFE -> GateVerdict.NeverMeetsAMember
            GateAnswer.ERROR -> gateReachedOrNot(finding)
            GateAnswer.COULD_NOT_TELL -> gateNotReached(finding)
        }
    }

    /**
     * The findings of the rule against the constraint, one for each write of the rule that moves the constraint, come to
     * one verdict: a reached failure first, then a failure not reached, then a question the analysis could not settle,
     * then a rule some of whose firings the constraint turns away.
     * A rule with no finding against a constraint the analysis reads does not move the constraint.
     */
    fun constraintVerdict(question: RuleAgainstConstraint): ConstraintVerdict {
        val refusals = analysis ?: return ConstraintVerdict.NotAsked
        val constraintNumber = model.nevers.indexOf(question.constraint) + 1
        if (constraintNumber == 0 || model.isOverRequestsOnly(question.constraint)) return ConstraintVerdict.NotAsked
        val readNumbers = perOperand.readNumbersOf(constraintNumber)
        if (refusals.unreadable.any { skipped -> skipped.index in readNumbers }) return ConstraintVerdict.NotAsked
        val findings = refusals.findings.filter { finding -> finding.rule == question.rule && numberOf(finding) in readNumbers }
        val verdicts = findings.map { finding -> verdictOf(finding, ConstraintNumbers(read = numberOf(finding)!!, inTheSpec = constraintNumber)) }
        val verdict = verdicts.firstOrNull { verdict -> verdict is ConstraintVerdict.Reached }
            ?: verdicts.firstOrNull { verdict -> verdict is ConstraintVerdict.NotReached }
            ?: verdicts.firstOrNull { verdict -> verdict == ConstraintVerdict.CouldNotTell }
            ?: verdicts.firstOrNull { verdict -> verdict == ConstraintVerdict.SomeFiringsRefused }
            ?: ConstraintVerdict.Kept
        return if (verdict == ConstraintVerdict.CouldNotTell && firesOnlyInsideARequest(question.rule) && keptFiringIsRun(question.rule)) ConstraintVerdict.Kept else verdict
    }

    /**
     * Whether [rule] fires only on the commit of a request, inside the request's transaction. For such a rule the check asks whether every firing ends
     * refused (V41), so one firing that keeps every constraint settles the question that the tree could not follow.
     */
    private fun firesOnlyInsideARequest(rule: String): Boolean {
        val declared = model.rules[rule] ?: return false
        return declared.preposition != "after" && declared.triggers.all { trigger -> trigger == "commit" }
    }

    /** Whether the search finds a sequence of steps from empty books that ends in a firing of [rule] keeping every constraint, and the runtime runs every step as the search said. */
    private fun keptFiringIsRun(rule: String): Boolean {
        val search = runCatching { WitnessSearch(conditions, searchBounds).search(WitnessTarget.forKeptFiring(rule), example = null, scheduled = false, targetRule = rule) }.getOrNull()
        val found = search as? WitnessResult.Found ?: return false
        return RuntimeWitness(model).confirm(found, ExpectedRefusal.NoRefusal) == RuntimeConfirmation.Confirmed
    }

    private fun numberOf(finding: RefusalFinding): Int? = finding.constraint.substringBefore(":").trim().toIntOrNull()

    private fun verdictOf(finding: RefusalFinding, constraintNumber: ConstraintNumbers): ConstraintVerdict = when {
        finding.kind == RefusalKind.ERROR || finding.kind == RefusalKind.SCHEDULED_ERROR -> constraintReachedOrNot(finding, constraintNumber)
        finding.kind == RefusalKind.COULD_NOT_TELL && finding.suspected != null -> constraintNotReached(finding, constraintNumber)
        finding.kind == RefusalKind.COULD_NOT_TELL && hasNoRequestToAnswer(finding.rule) ->
            forbiddenFiringSearched(finding, constraintNumber) ?: ConstraintVerdict.CouldNotTell
        finding.kind == RefusalKind.COULD_NOT_TELL -> ConstraintVerdict.CouldNotTell
        finding.kind == RefusalKind.REFUSED_AT_END && firesAfterCommit(finding.rule) ->
            forbiddenFiringSearched(finding, constraintNumber) ?: constraintNotReached(finding, constraintNumber)
        // A rule inside a request has some firing refused, but the tableau could not show a firing that succeeds, so whether every firing is refused stays open.
        finding.kind == RefusalKind.REFUSED_AT_END && !finding.someFiringSucceeds && firesOnlyInsideARequest(finding.rule) -> ConstraintVerdict.CouldNotTell
        finding.kind == RefusalKind.REFUSED_AT_END -> ConstraintVerdict.SomeFiringsRefused
        else -> ConstraintVerdict.Kept
    }

    /**
     * Whether [rule] fires with no request waiting for its answer: on a schedule, or after the commit of a request, in a transaction of its own.
     * One firing of such a rule that a constraint forbids is a failure, since nobody is there to be turned away (V10, V26, V29).
     */
    private fun hasNoRequestToAnswer(rule: String): Boolean {
        val declared = model.rules[rule] ?: return false
        return declared.preposition == "after" || declared.triggers.any { trigger -> trigger != "commit" }
    }

    private fun firesAfterCommit(rule: String): Boolean = model.rules[rule]?.preposition == "after"

    /**
     * The reached failure that the search finds for [finding] when the tableau leaves the question open or finds only some firings refused: a sequence of steps from
     * empty books that ends in a firing of the rule that the constraint forbids, which the runtime runs as the search said. Null when the search finds none.
     */
    private fun forbiddenFiringSearched(finding: RefusalFinding, constraintNumber: ConstraintNumbers): ConstraintVerdict.Reached? {
        val declared = model.rules[finding.rule] ?: return null
        val byTick = declared.triggers.any { trigger -> trigger != "commit" }
        val target = WitnessTarget.forFinding(finding.rule, finding.constraint, byTick)
        val search = runCatching { WitnessSearch(conditions, searchBounds).search(target, finding.witnessExample, byTick, finding.rule) }.getOrNull()
        val steps = confirmedSteps(search, ExpectedRefusal.ByConstraint(finding.rule, constraintNumber.inTheSpec)) ?: return null
        return ConstraintVerdict.Reached(steps)
    }

    private fun gateReachedOrNot(finding: GateFinding): GateVerdict {
        val steps = confirmedSteps(finding.search, ExpectedRefusal.ByGate(finding.refinement))
            ?: return gateNotReached(finding)
        return GateVerdict.Reached(steps)
    }

    /**
     * The notice of a gate finding that no sequence of requests reaches, which shows the books of the finding. When the runtime, set off from those
     * books, ends the firing otherwise than at the gate, the books are not shown and the prover could not tell. A rule that the runtime cannot set off
     * from books alone, such as a rule that another rule's write sets off, keeps the prover's books, and the notice says why the books were not tried.
     */
    private fun gateNotReached(finding: GateFinding): GateVerdict {
        val shown = shownState(finding.state, gateWordsRead(finding))
        return when (val replay = replayOf(finding.state, finding.rule, ExpectedRefusal.ByGate(finding.refinement))) {
            is RecordsConfirmation.Contradicted -> GateVerdict.CouldNotTell
            is RecordsConfirmation.NotReplayed -> GateVerdict.NotReached(shown, searchLength, untried = replay.why)
            RecordsConfirmation.Confirmed, null -> GateVerdict.NotReached(shown, searchLength)
        }
    }

    private fun constraintReachedOrNot(finding: RefusalFinding, constraintNumber: ConstraintNumbers): ConstraintVerdict {
        val steps = confirmedSteps(finding.witnessSearch, ExpectedRefusal.ByConstraint(finding.rule, constraintNumber.inTheSpec))
            ?: return constraintNotReached(finding, constraintNumber)
        return ConstraintVerdict.Reached(steps)
    }

    /**
     * The notice of a constraint finding that no sequence of requests reaches, which shows the records of the finding. When the runtime, set off from
     * those records, ends the firing otherwise than refused by the constraint, the records are not shown and the prover could not tell. A rule that the
     * runtime cannot set off from records alone, such as a rule that another rule's write sets off, keeps the prover's records, and the notice says why
     * the records were not tried.
     */
    private fun constraintNotReached(finding: RefusalFinding, constraintNumber: ConstraintNumbers): ConstraintVerdict {
        val shown = shownState(finding.witnessExample, constraintWordsRead(finding.rule, constraintNumber.read))
        return when (val replay = replayOf(finding.witnessExample, finding.rule, ExpectedRefusal.ByConstraint(finding.rule, constraintNumber.inTheSpec))) {
            is RecordsConfirmation.Contradicted -> ConstraintVerdict.CouldNotTell
            is RecordsConfirmation.NotReplayed -> ConstraintVerdict.NotReached(shown, searchLength, untried = replay.why)
            RecordsConfirmation.Confirmed, null -> ConstraintVerdict.NotReached(shown, searchLength)
        }
    }

    /** What the runtime says of [books] for a firing of [rule], or null when the prover found no books. */
    private fun replayOf(books: Example?, rule: String, expected: ExpectedRefusal): RecordsConfirmation? =
        books?.let { found -> confirmRecords(found, rule, expected) }

    /** The steps of the sequence [search] found, in words, when the runtime runs every step as the search said; otherwise null. */
    private fun confirmedSteps(search: WitnessResult?, expected: ExpectedRefusal): List<String>? {
        val found = search as? WitnessResult.Found ?: return null
        if (RuntimeWitness(model).confirm(found, expected) != RuntimeConfirmation.Confirmed) return null
        return WitnessInWords(found).steps()
    }

    /** [books] as Velle's example, trimmed to the fields named in [read], or null when the books cannot be shown. */
    private fun shownState(books: Example?, read: Set<String>): velle.proof.Example? =
        books?.let { found -> runCatching { examples.shown(examples.of(found), read, found.showClock) }.getOrNull() }

    private fun gateWordsRead(finding: GateFinding): Set<String> =
        wordsIn(listOfNotNull(ruleCondition(finding.rule), conditions.refinement(finding.refinement)?.condition).map { part -> conditions.expanded(part) })

    private fun constraintWordsRead(rule: String, constraintNumber: Int): Set<String> =
        wordsIn(listOfNotNull(ruleCondition(rule), conditions.constraints[constraintNumber - 1].condition).map { part -> conditions.expanded(part) })

    private fun ruleCondition(rule: String) = model.rules[rule]?.condition?.let { condition -> conditions.resolve(condition) }
}

/** The number of a constraint as the analysis reads the spec ([read]) and as the spec and the runtime number the constraint ([inTheSpec]), both counted from 1. */
private data class ConstraintNumbers(val read: Int, val inTheSpec: Int)
