package velle.conditionsolver.tableau

import velle.conditionsolver.conditions.AllOf
import velle.conditionsolver.conditions.Always
import velle.conditionsolver.conditions.And
import velle.conditionsolver.conditions.Arithmetic
import velle.conditionsolver.conditions.AtLeast
import velle.conditionsolver.conditions.AtMost
import velle.conditionsolver.conditions.Collection
import velle.conditionsolver.conditions.Compare
import velle.conditionsolver.conditions.CompareOp
import velle.conditionsolver.conditions.Condition
import velle.conditionsolver.conditions.ConditionPrinter
import velle.conditionsolver.conditions.Conditional
import velle.conditionsolver.conditions.Conditions
import velle.conditionsolver.conditions.Count
import velle.conditionsolver.conditions.Defined
import velle.conditionsolver.conditions.DerivedHolds
import velle.conditionsolver.conditions.DerivedValue
import velle.conditionsolver.conditions.Direction
import velle.conditionsolver.conditions.Element
import velle.conditionsolver.conditions.Expansion
import velle.conditionsolver.conditions.Field
import velle.conditionsolver.conditions.InRefinement
import velle.conditionsolver.conditions.Latest
import velle.conditionsolver.conditions.Literal
import velle.conditionsolver.conditions.Never
import velle.conditionsolver.conditions.Not
import velle.conditionsolver.conditions.Now
import velle.conditionsolver.conditions.Or
import velle.conditionsolver.conditions.Present
import velle.conditionsolver.conditions.RecordRef
import velle.conditionsolver.conditions.RecordValue
import velle.conditionsolver.conditions.Related
import velle.conditionsolver.conditions.Rewriter
import velle.conditionsolver.conditions.Subject
import velle.conditionsolver.conditions.Sum
import velle.conditionsolver.conditions.Today
import velle.conditionsolver.conditions.UnresolvedValue
import velle.conditionsolver.conditions.Value
import velle.conditionsolver.conditions.and
import velle.conditionsolver.conditions.atLeast
import velle.conditionsolver.conditions.atMost
import velle.conditionsolver.conditions.normalize
import velle.conditionsolver.conditions.or
import velle.conditionsolver.conditions.unresolvedReasons
import velle.Assignment
import velle.BodyItem
import velle.Creation
import velle.DeleteStmt
import velle.ForEach
import velle.PathExpr
import velle.Printer
import velle.RefName
import velle.RuleDecl
import velle.StoredProp
import velle.ThenMarker
import velle.VType

/** What the tableau concludes about one rule and one constraint. */
enum class RefusalKind(val word: String) {
    /**
     * Every firing of the rule ends its transaction in a state that the constraint refuses, on every path through the consequences that the rule sets off,
     * and no firing that could still be waiting to run in the same transaction moves what the constraint reads. The rule can never succeed, so the spec
     * contradicts itself whatever the input.
     */
    ERROR("error"),

    /**
     * Some firing of the rule ends its transaction in a state that the constraint refuses, and some firing does not (or the tableau could not tell whether some firing
     * does not). An input of the first kind is refused when the transaction ends instead of at the door. That is not an error.
     */
    REFUSED_AT_END("inputs refused at transaction end"),

    /**
     * The rule names a schedule, so a tick fires the rule with nobody waiting for the answer, and the rule is held to the strict test: some firing of the
     * rule, together with every consequence that the firing sets off in the same transaction, can end in a state that a constraint forbids. A refused
     * firing comes back at every tick until someone fixes the record or the spec.
     */
    SCHEDULED_ERROR("error: a scheduled firing can end in a forbidden state"),

    /** The trigger of the rule can never hold, so the rule never fires. The finding is a note, not an error. */
    NEVER_FIRES("rule can never fire"),

    /** The tableau could not decide, and the reason says what stopped the tableau. */
    COULD_NOT_TELL("could not tell"),

    /** The tableau showed that the written state never meets the forbidden configuration. */
    SAFE("safe"),
}

/** One answer: the rule [rule], the constraint [constraint], and the write [write] that moves the constraint. */
data class RefusalFinding(
    val rule: String,
    val constraint: String,
    val write: String,
    val kind: RefusalKind,
    val reason: String,
    /** A sketch of a state that breaks the constraint: an example of an input that is refused when the transaction ends. */
    val witness: String? = null,
    /** For [RefusalKind.REFUSED_AT_END]: whether the tableau showed that some firing succeeds (true) or could not tell (false). */
    val someFiringSucceeds: Boolean = true,
    /** The constraints that the tableau assumed about the state that the rule reads: "all" or "between". */
    val readState: String = "",
    /** For [RefusalKind.REFUSED_AT_END]: how much attention the case deserves. See [Attention]. */
    val attention: Attention? = null,
    /** For the cases that the report shows by default: the conjunction that describes the refused inputs, printed with the condition printer. */
    val inputCondition: String? = null,
    /** For the cases that the report shows by default: the range of an act field among the refused inputs, one sentence for each field, when the range is cheap to find. */
    val ranges: List<String> = emptyList(),
    /** What the independent evaluator made of [witness]: the state before the write is checked, and so is the state after the write. Null when the question kept no witness. */
    val witnessCheck: CheckOutcome? = null,
    /** For [RefusalKind.REFUSED_AT_END] with a firing that succeeds: a sketch of an input that sets off the rule and leaves a state that the constraint accepts. */
    val complementWitness: String? = null,
    /** What the independent evaluator made of [complementWitness]. */
    val complementCheck: CheckOutcome? = null,
    /** The example that [witness] prints, as a state that the evaluator can read, or null when the tableau built none. */
    val witnessExample: Example? = null,
    /** For a finding that follows a consequence: the path through the consequences that ends in the forbidden state, in words. Empty for a rule with no consequence that touches the constraint. */
    val path: String = "",
    /** The concrete run of the whole transaction on [witnessExample], as [TransactionResult.report] prints the run. Null when no run was tried. */
    val runReport: String? = null,
    /** What the concrete run made of [witnessExample]: the run must settle with the constraint broken. Null when no run was tried. */
    val runCheck: CheckOutcome? = null,
    /** For [RefusalKind.REFUSED_AT_END] with a firing that succeeds: the concrete run of the whole transaction on the example of [complementWitness]. */
    val complementRunReport: String? = null,
    /** What the concrete run made of the example of [complementWitness]: the run must settle without the constraint newly broken. */
    val complementRunCheck: CheckOutcome? = null,
    /**
     * What the witness search made of the finding: for an error or a scheduled error, the sequence of transactions from empty books that proves the error, or the
     * reason that the search found none; for an input refused at the end, the sequence when one was found. Null when no search ran.
     */
    val witnessSearch: WitnessResult? = null,
    /** For a finding that the witness rule turned into [RefusalKind.COULD_NOT_TELL]: the kind that the tableau gave the finding (an error or a scheduled error). */
    val suspected: RefusalKind? = null,
    /** The refused inputs described as conditions, when the question could list them. Null when no list was made. */
    val refusedCases: RefusedCases? = null,
)

/**
 * An advisory: the constraint [constraint] already follows from the rules. [creators] names the rules that create records of the constrained shape,
 * and [steps] has one sentence for each rule that creates or changes such a record.
 */
data class GuaranteedConstraint(val constraint: String, val creators: List<String>, val steps: List<String>)

/**
 * An advisory: the refusal [refusal] over the transient act [act] turns away only acts for which the rule [rule] would write a state that the
 * constraint [constraint] refuses, so the transaction would roll back anyway. [write] says what the rule writes.
 */
data class DuplicatedRefusal(val refusal: String, val act: String, val rule: String, val constraint: String, val write: String)

/** A place where an advisory could not be decided, with the reason. */
data class AdvisoryNote(val subject: String, val why: String)

/** Every finding of one spec, with the constraints that the tableau could not read. */
data class SpecRefusals(
    val spec: String,
    val findings: List<RefusalFinding>,
    val unreadable: List<SkippedConstraint>,
    val millis: Long,
    val guaranteed: List<GuaranteedConstraint> = emptyList(),
    val duplicated: List<DuplicatedRefusal> = emptyList(),
    val notes: List<AdvisoryNote> = emptyList(),
    val bounds: ProvenBounds = ProvenBounds.NONE,
    /** The time that the witness searches of this spec took, in milliseconds (not part of [millis]). Zero when no search ran. */
    val witnessMillis: Long = 0,
    /** The limits of the witness searches, or null when no search ran. */
    val witnessBounds: WitnessBounds? = null,
    /** The answers about writes against `undeletable` and `frozen`, which are not constraints and have their own section in the report. */
    val gates: List<GateFinding> = emptyList(),
    /** The facts that several rules keep together, which the answers above use as facts about the books, and the candidates that the proof could not prove. */
    val facts: ProvenInvariants = ProvenInvariants.NONE,
    /** The answers about required fields that a rule fills with a selection, which may match nothing. */
    val fills: List<RequiredFieldFinding> = emptyList(),
    /** The advisories about what the constraints allow: a constraint that allows at most one record of a shape, or forbids every record. */
    val allowances: List<ConstraintAllowance> = emptyList(),
    /** The advisories about a rule that can create a second record for the same member. Empty when no witness search ran. */
    val secondRecords: List<SecondRecordAdvisory> = emptyList(),
    /** The advisories about a refusal on one act that another path to the same state lacks. Empty when no witness search ran. */
    val unrefusedPaths: List<UnrefusedPath> = emptyList(),
    /** The candidates of the two advisories above that the witness search could not confirm. The report says nothing about them, and the command prints them to the log. */
    val droppedCandidates: List<String> = emptyList(),
) {
    fun count(answer: FillAnswer) = fills.count { it.answer == answer }
    fun count(answer: GateAnswer) = gates.count { it.answer == answer }
    fun count(kind: RefusalKind) = findings.count { it.kind == kind }
    fun count(attention: Attention) = findings.count { it.kind == RefusalKind.REFUSED_AT_END && it.attention == attention }

    /** The inputs that are refused at the end and that the author probably did not see coming: the cases that the default report lists. */
    val unexpected: List<RefusalFinding> get() = findings.filter { it.attention == Attention.DOOR_GAP || it.attention == Attention.MISSING_DOOR_CHECK }
}

/** The bounds and the facts that the rules keep in one spec (see [InductiveFacts] and [InvariantFacts]). */
class ProvenFacts(val bounds: ProvenBounds, val invariants: ProvenInvariants)

/** A form that the first version does not follow. The message becomes the reason of a "could not tell" finding. */
private class Unsupported(why: String) : RuntimeException(why, null, false, false)

/**
 * Finds the rules that can leave a state that a constraint refuses at the end of a transaction.
 *
 * A constraint is a `never` or a `requires` over a kept shape, and the constraint must hold in the settled state at the end of the
 * transaction. A refusal is a constraint over a transient act, and Velle checks the refusal once, when the act arrives, before any rule runs, so no
 * rule can break a refusal. The required references that hold their target are constraints of the same kind.
 *
 * For each rule and each constraint that the rule moves, the analysis asks the tableau one question about the state that the
 * rule leaves behind. The question has these parts, all written about the record that the rule is about:
 * - the trigger of the rule holds;
 * - the written state meets the forbidden configuration of the constraint.
 *
 * The state that the rule reads holds the constraints of [ConstraintUse.ALL] when the input sets the rule off directly, and holds
 * the constraints of [ConstraintUse.BETWEEN_COMMITS] otherwise. See [readsBooks].
 *
 * How the written state is described, without a new kind of node in the tableau:
 * - An assignment `w.f = e` changes the field `f` of the record `w`. The forbidden configuration of the constraint is read
 *   about the record `w` itself, and every read of `f` on that record becomes `e`, which is read in the state before the write.
 * - A creation `C from { ... }` makes a record that the pre-state does not hold. The forbidden configuration may hold for the
 *   new record, in which case every field read on the record is replaced by the expression of the creation block (or by the
 *   default of the field), or the forbidden configuration may hold for a record that already exists, in which case the only
 *   change is in the counts over `C`. A count over `C` grows by one when the new record belongs to the counted collection, so
 *   `count(c) >= n` becomes `count(c) >= n or (new record belongs and count(c) >= n - 1)`.
 * - A deleted record that a required reference holds is a refused state when a record still points at the deleted record at the end.
 *
 * Anything else, such as a constraint that reads the written record through a link of another record, a sum over changed members,
 * or a write inside a `for each` block, gives "could not tell" with the reason.
 */
class Refusals(
    private val conditions: Conditions,
    /**
     * The limits of the witness search, or null for a checker that does not search. With the search on, a finding of the kind ERROR or SCHEDULED_ERROR stays an error
     * only when the search finds a witness, and becomes COULD_NOT_TELL otherwise (see [confirmByWitness]).
     */
    private val witness: WitnessBounds? = WitnessBounds(),
    /** Which findings of the kind REFUSED_AT_END get a search, for the report only. The default is the findings that the default report lists. */
    private val searchRefused: (RefusalFinding) -> Boolean = { it.attention == Attention.DOOR_GAP || it.attention == Attention.MISSING_DOOR_CHECK },
    /**
     * The most commits that one transaction may chain (see [DEFAULT_CASCADE_DEPTH]). The tree of consequences and every [TransactionRun] of the checker use this
     * limit, and the witness search uses it too, whatever the [witness] bounds say, so that the parts never disagree. A deeper limit can turn a "could not tell" into an answer, at the cost of time.
     */
    private val cascadeDepth: Int = DEFAULT_CASCADE_DEPTH,
) {
    private val model = conditions.model
    private val searchBounds get() = witness!!.copy(cascadeDepth = cascadeDepth)
    private val writes = RuleWrites(model)
    private val movement = ConstraintMovement(model, writes)
    private val checker = RefusalChecker(conditions)
    /** The bounds that the rules keep (see [InductiveFacts]), which hold in every state that the acts and the rules can produce, so the questions use them as facts. */
    private val bounds: ProvenBounds by lazy {
        givenBounds ?: try {
            InductiveFacts(conditions) { rule -> RuleContext(rule).booksRead }.prove()
        } catch (exception: RuntimeException) {
            ProvenBounds.NONE
        }
    }

    /**
     * The facts that several rules keep together (see [InvariantFacts]). A fact holds in the settled books, and a fact that every commit keeps holds between commits too.
     * The questions about rules and about writes use the facts like constraints. The map and the advisories never use them, so that a fact never rests on itself.
     */
    private var facts: List<ProvenInvariant> = emptyList()

    /** The bounds that a proof of facts takes as given, so that every proof round does not search for the bounds again. */
    private var givenBounds: ProvenBounds? = null
    private var settledTableau: Tableau? = null
    private var betweenTableau: Tableau? = null
    private val settled: Tableau get() = settledTableau ?: Tableau(conditions, constraintUse = ConstraintUse.ALL, provenBounds = bounds.proven, provenFacts = facts).also { settledTableau = it }

    /**
     * The tableau for the proof that a constraint already follows from the rules. The proof uses no bound from the rules: the proof of a bound may rest on a constraint,
     * and a constraint that rests on a bound would then rest on itself.
     */
    private val settledPlain by lazy { Tableau(conditions, constraintUse = ConstraintUse.ALL) }
    private val arriving by lazy {
        ArrivingRecord(conditions, writes, movement, ::firesOnCommit) { rule -> conditions.rules.map { it.name }.filter { it != rule && rule in cascadeOf(it) }.toSet() }
    }
    private val betweenCommits: Tableau get() = betweenTableau ?: Tableau(conditions, constraintUse = ConstraintUse.BETWEEN_COMMITS, provenBounds = bounds.proven, provenFacts = facts).also { betweenTableau = it }

    /** Answers that are worked out once and then kept, one for each question. */
    private class KeptAnswers<Question, Answer> {
        private val answerByQuestion = HashMap<Question, Answer>()

        /** The answer kept for [question], or the one [asking] gives, which is then kept. */
        fun answerTo(question: Question, asking: () -> Answer): Answer = answerByQuestion.getOrPut(question, asking)
    }

    /** A constraint on stored records that the tableau can read: [expanded] is the forbidden configuration, written about a record of [base]. */
    private class StoredRecordConstraint(val number: Int, val label: String, val base: String, val expanded: Condition, val invariant: Invariant? = null)

    private val storedRecordConstraints = mutableListOf<StoredRecordConstraint>()

    private companion object {
        /** The numbers of the candidates under test start here, apart from the numbers of the constraints. */
        const val PROOF_NUMBER_BASE = 3_000_000

        /** The most states that one witness search for an advisory keeps (see SecondRecords.kt and UnrefusedPaths.kt). */
        const val ADVISORY_STATES = 4_000

        /** The most time that one witness search for an advisory takes, in milliseconds. */
        const val ADVISORY_MILLIS = 6_000L
    }

    /** While the facts are proved, the candidates that are under test, in the place of the constraints of the spec. Null otherwise. See [configureProof]. */
    private var proofConstraints: List<StoredRecordConstraint>? = null

    /** Whether this checker runs the induction step for candidate facts. In that run, the answer "some firing ends forbidden" needs no example and no run of the transaction. */
    private val inProof: Boolean get() = proofConstraints != null
    private val unreadable = mutableListOf<SkippedConstraint>()

    init {
        conditions.constraints.forEachIndexed { index, constraint ->
            if (model.isOverRequestsOnly(constraint.decl)) return@forEachIndexed
            val expanded = conditions.expanded(constraint.condition)
            val base = constraint.bases.singleOrNull()
            val unresolved = expanded.unresolvedReasons()
            when {
                base == null -> unreadable += SkippedConstraint(index + 1, constraint.written, "the constraint has no single base shape")
                unresolved.isNotEmpty() -> unreadable += SkippedConstraint(index + 1, constraint.written, "the condition has an unresolved part: ${unresolved.first()}")
                else -> storedRecordConstraints += StoredRecordConstraint(index + 1, "${index + 1}: ${constraint.written}", base, expanded)
            }
        }
    }

    /** The limits of the search for facts (see [InvariantFacts]). A checker that must not search for facts sets [findFacts] to false. */
    var findFacts: Boolean = true

    /** Whether the run also looks for the two advisories that rest on a witness (see SecondRecords.kt and UnrefusedPaths.kt). Off by default, because the searches are costly; the command turns the option on. */
    var advisories: Boolean = false
    var factBudgetMillis: Long = 20_000

    private fun allFindings(): List<RefusalFinding> = conditions.rules.flatMap { ruleFindings(it.name) }

    fun run(spec: String): SpecRefusals {
        val started = System.nanoTime()
        bounds
        var findings = allFindings()
        val guaranteed = mutableListOf<GuaranteedConstraint>()
        val duplicated = mutableListOf<DuplicatedRefusal>()
        val notes = mutableListOf<AdvisoryNote>()
        findGuaranteed(guaranteed, notes)
        findDuplicated(duplicated, notes)
        val allowances = if (inProof) emptyList() else try { ConstraintAllowances(conditions).find() } catch (exception: RuntimeException) { emptyList() }
        // The facts that several rules keep together. The first answers above use no fact. When some answer is not safe, the proof of facts looks for facts about the
        // books that would make the answer safe, and the answers are asked again with the facts that it proves.
        var proven = ProvenInvariants.NONE
        if (findFacts && !inProof) {
            val factStarted = System.nanoTime()
            proven = searchForFacts(findings)
            if (proven.proven.isNotEmpty()) {
                facts = proven.proven
                settledTableau = null
                betweenTableau = null
                findings = deriveFromStarts(allFindings())
            }
            // The derivation from the starts does not rest on a fact: a rule that reads a state between commits is safe when every start that drives the rule is safe.
            if (proven.proven.isEmpty()) findings = deriveFromStarts(findings)
            proven = ProvenInvariants(proven.proven, proven.unproven, (System.nanoTime() - factStarted) / 1_000_000, proven.stoppedBy)
        }
        val tableauMillis = (System.nanoTime() - started) / 1_000_000
        val confirmed = if (witness == null) Confirmed(findings, 0) else confirmByWitness(findings)
        val gateStarted = System.nanoTime()
        val gated = gateFindings()
        val gateMillis = gated.sumOf { it.search?.millis ?: 0L }
        val filled = fillFindings()
        val fillMillis = filled.sumOf { it.search?.millis ?: 0L }
        // The two advisories that rest on a witness (see SecondRecords.kt and UnrefusedPaths.kt) run only when the witness search is on.
        // The searches of the advisories may find no witness, and a search that finds none runs to its limit, so these searches keep fewer states than the searches of the findings.
        val advisorySearch by lazy { WitnessSearch(conditions, searchBounds.copy(maxStates = minOf(searchBounds.maxStates, ADVISORY_STATES), millis = minOf(searchBounds.millis, ADVISORY_MILLIS))) }
        val second = if (witness == null || inProof || !advisories) null else try { SecondRecords(conditions, advisorySearch).find() } catch (exception: RuntimeException) { null }
        val unrefused = if (witness == null || inProof || !advisories) null else try { UnrefusedPaths(conditions, advisorySearch).find() } catch (exception: RuntimeException) { null }
        val advisoryMillis = (second?.millis ?: 0L) + (unrefused?.millis ?: 0L)
        return SpecRefusals(spec, confirmed.list, unreadable, tableauMillis + (System.nanoTime() - gateStarted) / 1_000_000 - gateMillis - fillMillis - advisoryMillis, guaranteed, duplicated, notes, bounds, confirmed.millis + gateMillis + fillMillis + advisoryMillis, witness, gated, proven, filled, allowances,
            second?.advisories.orEmpty(), unrefused?.advisories.orEmpty(), second?.dropped.orEmpty() + unrefused?.dropped.orEmpty())
    }

    /**
     * The facts that several rules keep together. The answers [findings], which use no fact, say where a fact is wanted: when some answer is not safe, the proof of
     * facts looks for facts about the books that would make the answer safe. Returns [ProvenInvariants.NONE] when no answer is unsafe.
     */
    private fun searchForFacts(findings: List<RefusalFinding>): ProvenInvariants {
        searchGates = false
        failedGates.clear()
        val before = gateFindings()
        searchGates = true
        searchFills = false
        failedFills.clear()
        val fillsBefore = try { fillFindings() } catch (exception: RuntimeException) { emptyList() }
        searchFills = true
        val failed = failuresOf(findings)
        val gates = failedGates.toList()
        val fillGaps = failedFills.toList()
        if (failed.isEmpty() && gates.isEmpty() && fillGaps.isEmpty() && before.all { it.answer == GateAnswer.SAFE } && fillsBefore.all { it.answer == FillAnswer.SAFE }) return ProvenInvariants.NONE
        val search = InvariantFacts(conditions, bounds, factBudgetMillis, cascadeDepth = cascadeDepth)
        return try {
            search.prove(search.candidates(failed, gates, fillGaps))
        } catch (exception: RuntimeException) {
            ProvenInvariants.NONE
        }
    }

    /**
     * The bounds and the facts that the rules keep, for a caller that wants them without the findings of the report (the refinement map). The search is the one
     * that [run] makes, so the map and the report show the same facts.
     */
    fun proveFacts(): ProvenFacts {
        val started = System.nanoTime()
        val found = if (findFacts && !inProof) searchForFacts(allFindings()) else ProvenInvariants.NONE
        return ProvenFacts(bounds, ProvenInvariants(found.proven, found.unproven, (System.nanoTime() - started) / 1_000_000, found.stoppedBy))
    }

    private class Confirmed(val list: List<RefusalFinding>, val millis: Long)

    /**
     * The witness rule. A finding of the kind ERROR or SCHEDULED_ERROR stays an error only when the witness search finds a witness: a sequence of transactions
     * from empty books, run by [TransactionRun] and the independent evaluator, that reaches a state from which the start of the finding ends forbidden. For an
     * error, the proof of the tableau (every firing ends forbidden) stays the basis, and the witness adds the certainty that a firing can happen at all. A finding
     * without a witness becomes COULD_NOT_TELL, and the reason names what stopped the search. A finding of the kind REFUSED_AT_END keeps the kind, and the
     * search only adds the witness to the report when the search finds one.
     */
    private fun confirmByWitness(findings: List<RefusalFinding>): Confirmed {
        val search = WitnessSearch(conditions, searchBounds)
        var millis = 0L
        val out = findings.map { finding ->
            val isError = finding.kind == RefusalKind.ERROR || finding.kind == RefusalKind.SCHEDULED_ERROR
            if (!isError && !(finding.kind == RefusalKind.REFUSED_AT_END && searchRefused(finding))) return@map finding
            val scheduled = conditions.model.rules[finding.rule]?.triggers?.any { it != "commit" } == true
            val target = WitnessTarget.forFinding(finding.rule, finding.constraint, scheduled)
            val result = try {
                search.search(target, finding.witnessExample, scheduled, finding.rule)
            } catch (exception: RuntimeException) {
                WitnessResult.CannotSearch("the search stopped: ${exception.message ?: exception.javaClass.simpleName}", 0)
            }
            millis += result.millis
            when {
                result is WitnessResult.Found -> finding.copy(witnessSearch = result)
                !isError -> finding
                else -> finding.copy(
                    kind = RefusalKind.COULD_NOT_TELL,
                    suspected = finding.kind,
                    witnessSearch = result,
                    reason = demotedReason(finding, result),
                )
            }
        }
        return Confirmed(out, millis)
    }

    private fun demotedReason(finding: RefusalFinding, result: WitnessResult): String {
        val suspicion = if (finding.kind == RefusalKind.SCHEDULED_ERROR) "one firing of the rule can end its transaction in a state that the constraint forbids"
        else "every firing of the rule ends its transaction in a state that the constraint forbids"
        val stop = when (result) {
            is WitnessResult.NoWitness -> "the search found none (the search stopped at ${result.bound}, having expanded ${result.states} states)"
            is WitnessResult.CannotSearch -> "the search could not run (${result.reason})"
            is WitnessResult.Found -> "a witness was found"
        }
        return "The tableau suspects an error: $suspicion. The checker reports an error only when the witness search finds a witness, which is a sequence of transactions from empty books " +
            "that reaches such a firing, and $stop. The books of the example may be a state that no act and no rule can produce, so the spec is allowed. The tableau's own account follows. ${finding.reason}"
    }

    // ── The rules ───────────────────────────────────────────────────────────

    private fun shapesNamed(name: String): Set<String> = setOf(name) + model.basesOf(name)
    private fun sameShape(shape: String, shapes: Set<String>): Boolean = shape in shapes || model.basesOf(shape).any { it in shapes }
    private fun sameShape(shape: String, otherShape: String): Boolean = sameShape(shape, shapesNamed(otherShape))

    /** One statement of a rule body, with whether the statement sits inside a `for each` block. */
    private class Statement<T>(val item: T, val inLoop: Boolean)

    private class Body(
        val assigns: List<Statement<Assignment>>,
        val creates: List<Statement<Creation>>,
        val deletes: List<Statement<DeleteStmt>>,
    )

    private fun bodyOf(items: List<BodyItem>): Body {
        val assignments = mutableListOf<Statement<Assignment>>()
        val creations = mutableListOf<Statement<Creation>>()
        val deletions = mutableListOf<Statement<DeleteStmt>>()
        fun walk(list: List<BodyItem>, loop: Boolean) {
            for (item in list) when (item) {
                is Assignment -> assignments += Statement(item, loop)
                is Creation -> creations += Statement(item, loop)
                is DeleteStmt -> deletions += Statement(item, loop)
                is ForEach -> walk(item.body, true)
                else -> {}
            }
        }
        walk(items, false)
        return Body(assignments, creations, deletions)
    }

    /** Everything that [ruleFindings] needs to know about the rule, so that the questions share the work. */
    private inner class RuleContext(val name: String) {
        val resolved = conditions.rules.first { it.name == name }
        val decl: RuleDecl = resolved.decl
        val subject: String? = resolved.bases.singleOrNull()
        val refinedAs: String? = (decl.condition as? RefName)?.name?.takeIf { it in model.refinements }
        val body = bodyOf(decl.body)
        val trigger: Condition = conditions.expanded(resolved.condition)
        val booksRead = subject != null && readsBooks(this)
        val use get() = if (booksRead) ConstraintUse.ALL else ConstraintUse.BETWEEN_COMMITS

        /**
         * The tableau that answers the questions about the rule. While a proof that a constraint already follows from the rules is running
         * ([proving]), a rule that reads a state between commits must not use that constraint as a fact: the constraint may be unmoved by the rule
         * and still be broken in that state, by a record that an earlier rule of the same transaction created. A rule that reads the settled books may
         * use the constraint, because the settled books are the state before the write, and the proof assumes the constraint there (see [findGuaranteed]).
         */
        val tableau get() = when {
            booksRead -> if (proving != null) settledPlain else settled
            proving != null -> betweenCommitsWithout(proving!!.number)
            else -> betweenCommits
        }
        val readState get() = if (booksRead) "all" else "between"

        /** The parts of the question that say the rule fires: the trigger holds for the record. A rule that fires on leaving or deletion reads no fact about the record. */
        val triggerParts: List<Condition> get() = if (decl.trigger.exit) emptyList() else listOf(trigger)

        fun value(expr: velle.Expr): Value {
            val writtenValue = conditions.writtenValue(expr, subject!!, refinedAs)
            writtenValue.unresolvedReasons().firstOrNull()?.let { throw Unsupported("the expression ${Printer.expr(expr)} is not resolved: $it") }
            return writtenValue
        }
    }

    /**
     * Whether the state that the rule reads is a settled state of the books (every constraint holds), as opposed to a state between commits.
     * A rule on a schedule and a rule behind `after commit` run in a transaction of their own, which starts from the settled books. A rule that
     * fires on commit reads the books when the input sets the rule off directly: the rule is about an act or a part that arrives with the
     * act, and no other rule can bring a record into the rule's condition later (a refinement of a transient act is decided once, at arrival, and a refinement
     * of a kept act counts only when no rule can move what the refinement reads). Every other rule reads a state between commits.
     */
    private fun readsBooks(ctx: RuleContext): Boolean {
        val decl = ctx.decl
        if (decl.preposition == "after" || decl.triggers.any { it != "commit" }) return true
        // A transient act, and a part that arrives with one, is never in the state, so a refinement of it is decided once, when the act arrives.
        if (ctx.resolved.bases.all { it in model.transients }) return true
        val arrivals = model.exposed + model.exposed.flatMap { model.closureShapes(it) }
        if (ctx.resolved.bases.any { it !in arrivals }) return false
        val moves = movement.moves(ctx.trigger) ?: return false
        return moves.none { it.shape != "?" }
    }

    private fun ruleFindings(ruleName: String): List<RefusalFinding> {
        val ctx = RuleContext(ruleName)
        val out = mutableListOf<RefusalFinding>()
        if (ctx.subject == null) {
            if (ctx.decl.body.isNotEmpty()) out += RefusalFinding(ruleName, "(every constraint)", "the body of the rule", RefusalKind.COULD_NOT_TELL,
                "The rule has no single base shape, so the tableau cannot tell what the rule writes.")
            return out
        }
        if (ruleName in writes.unresolvedRules) {
            out += RefusalFinding(ruleName, "(every constraint)", "a write that the tableau cannot resolve", RefusalKind.COULD_NOT_TELL,
                "The rule has a write whose path the tableau cannot resolve, so the tableau cannot tell which constraints the write moves. " +
                    writes.unresolved.filter { it.startsWith("the rule $ruleName ") }.joinToString(" ") { "$it." })
        }
        for (constraint in proofConstraints ?: storedRecordConstraints) constraintFinding(ctx, constraint)?.let { out += it }
        if (!inProof) for (deletion in ctx.body.deletes) out += deleteFindings(ctx, deletion)
        // A rule whose trigger can never hold is called safe above for the wrong reason, so the report says that the rule never fires.
        if (!inProof && out.any { it.kind == RefusalKind.SAFE } && !ctx.decl.trigger.exit) {
            val alone = try { ctx.tableau.canAllHold(ctx.subject, ctx.triggerParts) } catch (exception: RuntimeException) { null }
            if (alone is Verdict.Contradictory) out += RefusalFinding(ruleName, "(every constraint)", "the trigger of the rule", RefusalKind.NEVER_FIRES,
                "The trigger of the rule can never hold, given the facts about the state that the rule reads, so the rule never fires and every answer for the rule is safe for that reason.", readState = ctx.readState)
        }
        return out
    }

    /** The answer about one rule and one constraint, or null when neither the rule nor the rules that the rule sets off move what the constraint reads. */
    private fun constraintFinding(ctx: RuleContext, constraint: StoredRecordConstraint): RefusalFinding? {
        val ruleName = ctx.name
        val scheduled = isScheduled(ctx.decl)
        val all = movement.moves(constraint.expanded, constraint.base) ?: return null
        val moves = all.filter { it.rule == ruleName && it.shape != "?" }
        val inCascade = all.filter { it.rule in cascadeOf(ruleName) }
        val downstream = inCascade.filter { it.shape == "?" || !harmless(constraint, it) }.map { it.rule }.toSet()
        // A consequence that only adds records where the forbidden configuration needs none, or only removes records that the configuration needs, can produce no
        // forbidden state, but can change a forbidden state into an accepted one.
        val onlyHelps = inCascade.map { it.rule }.toSet() - downstream
        if (moves.isEmpty() && downstream.isEmpty()) return null
        // The rule is set off with other firings of the same arrival, which the tree follows beside the rule.
        val withSiblings = !scheduled && arrivalSiblings(ctx, relevantRules(constraint)).isNotEmpty()
        return when {
            downstream.isNotEmpty() -> followCascade(ctx, constraint, withSiblings)
            scheduled -> strictFromSingleWrite(ctx, answer(ctx, constraint.label, constraint, moves), emptySet())
            else -> {
                // A consequence or a sibling that only helps cannot make the rule unsafe, but can change a refused state into an accepted one, so the tree decides the findings that the single write leaves open.
                val single = answer(ctx, constraint.label, constraint, moves)
                val left = single.kind == RefusalKind.ERROR || single.kind == RefusalKind.REFUSED_AT_END || (single.kind == RefusalKind.COULD_NOT_TELL && waitingMark in single.reason)
                if ((onlyHelps.intersect(cascadeOf(ruleName)).isNotEmpty() || withSiblings) && left) followCascade(ctx, constraint, withSiblings) else single
            }
        }
    }

    // ── One question about a constraint ─────────────────────────────────────

    private fun answer(ctx: RuleContext, label: String, constraint: StoredRecordConstraint, allMoves: List<ConstraintMovement.Move>): RefusalFinding {
        var write = allMoves.first().written?.let { "the assignment $it" } ?: "a write of the rule"
        // A write that only adds records where the constraint needs fewer of them, or only removes records where the constraint needs more of them, cannot break the constraint.
        val (harmless, moves) = allMoves.partition { harmless(constraint, it) }
        if (moves.isEmpty()) {
            val move = harmless.first()
            val what = if (move.kind == ConstraintMovement.Move.Kind.DELETE) "deleting ${move.shape} records" else "creating ${move.shape} records"
            val effect = if (move.kind == ConstraintMovement.Move.Kind.DELETE) "only removes records that the forbidden configuration needs" else "only adds records that the forbidden configuration needs to be absent"
            return RefusalFinding(ctx.name, label, what, RefusalKind.SAFE,
                "The forbidden configuration reads ${move.shape} records only in a way that $what $effect, so the write cannot produce the forbidden configuration.", readState = ctx.readState)
        }
        return try {
            moves.firstNotNullOfOrNull { it.unsupported }?.let { throw Unsupported(it) }
            val asked = askedForConstraint(ctx, constraint, moves)
            write = asked.write
            conclude(ctx, label, asked.write, listOf(asked.post), movers = { moversOfConstraint(constraint) }, classify = true,
                checking = Checking(Goal.Forbidden(constraint.base, constraint.expanded), asked.writes), sweetened = asked.sweetened)
        } catch (exception: Unsupported) {
            RefusalFinding(ctx.name, label, write, RefusalKind.COULD_NOT_TELL, "${exception.message}.".replace("..", "."), readState = ctx.readState)
        }
    }

    /**
     * Whether the write cannot produce the forbidden configuration of the constraint, whatever the write puts in the records. A creation of
     * records of a shape is harmless when the forbidden configuration reads that shape only where the configuration needs the records to be
     * absent, and the constraint is not about the created shape itself. A deletion is harmless when the configuration reads the shape only where the
     * configuration needs the records to exist, and the configuration does not read the shape through a link of another record.
     */
    private fun harmless(constraint: StoredRecordConstraint, move: ConstraintMovement.Move): Boolean {
        val deleting = when (move.kind) {
            ConstraintMovement.Move.Kind.DELETE -> true
            ConstraintMovement.Move.Kind.CREATE -> false
            else -> return false
        }
        val shapes = shapesNamed(move.shape)
        if (!deleting && sameShape(constraint.base, shapes)) return false
        return Polarity(shapes, wanted = deleting).condition(constraint.expanded, true)
    }

    /**
     * Checks that every collection of the given shapes sits where [wanted] says: true when the collection must be read in a position that holds more
     * easily when the collection has more members, false for the opposite position. A count, a sum, or a selection over such a collection has no
     * direction, so the check fails.
     */
    private inner class Polarity(val shapes: Set<String>, val wanted: Boolean) {
        private fun touches(collection: Collection) = sameShape(collection.elementShape, shapes)

        fun condition(condition: Condition, positive: Boolean): Boolean = when (condition) {
            is And -> condition.parts.all { condition(it, positive) }
            is Or -> condition.parts.all { condition(it, positive) }
            is Not -> condition(condition.inner, !positive)
            is Compare -> value(condition.left) && value(condition.right)
            is Present -> value(condition.value)
            is AtLeast -> (!touches(condition.collection) || positive == wanted) && collection(condition.collection, positive)
            is AtMost -> (!touches(condition.collection) || !positive == wanted) && collection(condition.collection, !positive)
            is Defined -> condition(condition.definition, positive)
            is DerivedHolds -> condition(condition.definition, positive)
            else -> true
        }

        private fun collection(collection: Collection, positive: Boolean): Boolean {
            val from = (collection.source as? Related)?.from?.let { value(it) } ?: true
            return from && (collection.where?.let { condition(it, positive) } ?: true)
        }

        /** A value passes when no collection of the shapes lies inside it, and the value does not read the shapes through a link. */
        fun value(value: Value): Boolean = when (value) {
            is Field -> value(value.of) && (wanted.not() || (value.of is RecordValue) || shapeOf(value.of)?.let { !sameShape(it, shapes) } ?: true)
            is Arithmetic -> value(value.left) && value(value.right)
            is velle.conditionsolver.conditions.Call -> value.args.all { value(it) }
            is Count -> !touchesInside(value.collection)
            is Sum -> !touchesInside(value.collection)
            is Latest -> !touchesInside(value.collection)
            is Conditional -> !conditionTouches(value.condition) && value(value.then) && value(value.otherwise)
            is DerivedValue -> value(value.definition)
            else -> true
        }

        /** Whether a collection of the shapes lies anywhere inside the collection, the condition, or the value. */
        private inner class Mentions : Rewriter() {
            var found = false
            override fun condition(condition: Condition): Condition {
                if ((condition is AtLeast && touches(condition.collection)) || (condition is AtMost && touches(condition.collection))) found = true
                return super.condition(condition)
            }

            override fun value(value: Value): Value {
                if ((value is Count && touches(value.collection)) || (value is Sum && touches(value.collection)) || (value is Latest && touches(value.collection))) found = true
                return super.value(value)
            }
        }

        private fun touchesInside(collection: Collection): Boolean = touches(collection) || Mentions().also { it.value(Count(collection)) }.found
        private fun conditionTouches(condition: Condition): Boolean = Mentions().also { it.condition(condition) }.found
    }

    /** The written state, as the forbidden configuration of the constraint read after the write, and a sentence for the write. */
    private class Asked(val write: String, val post: Condition, val writes: List<PlannedWrite>, val sweetened: List<Condition> = emptyList())

    /** What the evaluator needs, beyond the question, to check an example: the writes of the rule and what the state after the writes must show. */
    private class Checking(val goal: Goal, val writes: List<PlannedWrite>) {
        /**
         * Parts that are true of every state and only make the tableau build the records that the writes read: the record that each write names, and the
         * fields that each written value reads. Without them, the question can be answered by a state that lacks a record the rule needs
         * (for `payout.seller = successor`, a state with no payout), and the example then cannot show what the rule does.
         */
        val reach: List<Condition> = buildList {
            fun record(value: Value) { if (value is Field) add(if (value.type is VType.Optional) Present(value) else Compare(CompareOp.EQ, value, value)) }
            fun read(value: Value) {
                when (value) {
                    is Field -> add(Compare(CompareOp.EQ, value, value))
                    is Arithmetic -> { read(value.left); read(value.right) }
                    is velle.conditionsolver.conditions.Call -> value.args.forEach { read(it) }
                    else -> {}
                }
            }
            for (write in writes) when (write) {
                is PlannedWrite.Assign -> { record(write.target); read(write.value) }
                is PlannedWrite.Create -> write.values.values.forEach { read(it) }
                is PlannedWrite.Delete -> record(write.target)
            }
            (goal as? Goal.HolderPoints)?.let { record(it.deleted) }
        }
    }

    private fun askedForConstraint(ctx: RuleContext, constraint: StoredRecordConstraint, moves: List<ConstraintMovement.Move>): Asked {
        val creations = ctx.body.creates.filter { statement -> moves.any { it.kind == ConstraintMovement.Move.Kind.CREATE && it.shape == statement.item.shape } }
        val assigns = ctx.body.assigns.filter { statement -> moves.any { it.kind == ConstraintMovement.Move.Kind.ASSIGN && it.written == Printer.expr(statement.item.target) } }
        if (moves.any { it.kind == ConstraintMovement.Move.Kind.DELETE }) throw Unsupported("The rule deletes records that the constraint reads")
        if ((creations + assigns).any { it.inLoop }) throw Unsupported("The write sits inside a for each block, so the rule writes many records, and the first version follows one record")
        if (assigns.any { it.item.filter != null }) throw Unsupported("The assignment has a filtered left side, so the rule writes many records")
        return when {
            creations.size == 1 && assigns.isEmpty() -> created(ctx, constraint, creations.single().item)
            creations.isEmpty() && assigns.isNotEmpty() -> assigned(ctx, constraint, assigns.map { it.item })
            creations.isEmpty() && assigns.isEmpty() -> throw Unsupported("The tableau could not match the write to a statement of the rule body")
            else -> throw Unsupported("The rule has several writes that the constraint reads (${creations.size} creations and ${assigns.size} assignments), and the first version follows one write")
        }
    }

    // ── Assignment ──────────────────────────────────────────────────────────

    private fun splitTarget(assignment: Assignment): Pair<PathExpr, String> =
        if (assignment.target.segs.isEmpty()) PathExpr("this") to assignment.target.root
        else PathExpr(assignment.target.root, assignment.target.segs.dropLast(1)) to assignment.target.segs.last().name

    private fun shapeOf(value: Value): String? = when (value) {
        is RecordValue -> value.record.shape
        is Field -> value.type.instanceShape()
        else -> null
    }

    private fun assigned(ctx: RuleContext, constraint: StoredRecordConstraint, assigns: List<Assignment>): Asked {
        val prefixes = assigns.map { Printer.expr(splitTarget(it).first) }.distinct()
        if (prefixes.size > 1) throw Unsupported("The rule assigns fields of several records (${prefixes.joinToString(", ")}), and the first version follows one record")
        val record = ctx.value(splitTarget(assigns.first()).first)
        val shape = shapeOf(record) ?: throw Unsupported("The record that the assignment writes is not a plain record")
        if (!sameShape(shape, constraint.base)) {
            throw Unsupported("The constraint is about ${constraint.base} records, and the rule writes a field of a $shape record that the constraint reaches through a link")
        }
        val values = linkedMapOf<String, Value>()
        for (assignment in assigns) values[splitTarget(assignment).second] = ctx.value(assignment.value)
        val anchored = Expansion.Substituter(record).condition(constraint.expanded)
        val post = normalize(ChangedFields(record, values).condition(anchored))
        val text = assigns.joinToString("; ") { "${Printer.expr(it.target)} = ${Printer.expr(it.value)}" }
        val planned = assigns.map { PlannedWrite.Assign(ctx.value(splitTarget(it).first), splitTarget(it).second, ctx.value(it.value)) }
        return Asked("the assignment $text", post, planned)
    }

    /** Replaces each read of a changed field on the record by the value that the rule writes, and drops the names of refinements, whose definitions say the same. */
    private class ChangedFields(val record: Value, val values: Map<String, Value>) : Unnamed() {
        override fun value(value: Value): Value =
            if (value is Field && value.of == record && value.name in values) values.getValue(value.name) else super.value(value)
    }

    /** Keeps the definitions of refinements and derived values and drops their names, so that a name never stands for the state before a write. */
    private open class Unnamed : Rewriter() {
        override fun condition(condition: Condition): Condition = when (condition) {
            is Defined -> condition(condition.definition)
            is DerivedHolds -> condition(condition.definition)
            else -> super.condition(condition)
        }

        override fun value(value: Value): Value = if (value is DerivedValue) value(value.definition) else super.value(value)
    }

    // ── Creation ────────────────────────────────────────────────────────────

    /** A record that a rule creates: the shapes that the record counts as, and the values of the fields that the creation block gives. */
    private inner class Created(val shape: String, val values: Map<String, Value>) {
        val shapes = shapesNamed(shape)
        val members = model.membersOf(shape)
    }

    private fun created(ctx: RuleContext, constraint: StoredRecordConstraint, creation: Creation): Asked {
        if (creation.forExpr != null) throw Unsupported("The creation uses the compact form with for, which the first version does not read")
        val values = linkedMapOf<String, Value>()
        for (field in creation.fields) values[field.name] = conditions.writtenValue(field.value, ctx.subject!!, ctx.refinedAs)
        val made = Created(creation.shape, values)
        val branches = mutableListOf<Condition>()
        // The forbidden configuration holds for the new record.
        if (sameShape(constraint.base, made.shapes)) branches += normalize(NewRecord(ctx, made, subjectIsNew = true, elementIsNew = false).condition(constraint.expanded))
        // The forbidden configuration holds for a record that already exists, because a count over the created shape grew.
        val existing = Element(0, constraint.base)
        val anchored = Expansion.Substituter(RecordValue(existing)).condition(constraint.expanded)
        // When the constraint reads the created shape in one place only, and that place is a test on a count, the write helps the forbidden configuration
        // only through that place, and the part of the test that does not use the new record is the configuration before the write.
        val sites = Sites(made).also { it.condition(anchored) }
        val deltaOnly = sites.sites == 1 && sites.topLevel
        val after = NewRecord(ctx, made, subjectIsNew = false, elementIsNew = false, deltaOnly = deltaOnly).condition(anchored)
        // Between commits the constraint may already be broken before the write, and the question is about the write.
        val where = if (ctx.booksRead) after else and(listOf(after, normalize(Not(anchored))))
        if (sites.sites > 0) branches += atLeast(1, Collection(AllOf(constraint.base), constraint.base, normalize(where)))
        val text = "the creation of a ${creation.shape} record from { ${creation.fields.joinToString(", ") { "${it.name}: ${Printer.expr(it.value)}" }} }"
        val sweetened = if (sites.sites > 0) sweetenedSums(constraint.base, normalize(where), made) else emptyList()
        return Asked(text, normalize(or(branches)), listOf(PlannedWrite.Create(creation.shape, values)), sweetened)
    }

    /**
     * Stronger forms of the question about an existing record, for a constraint that sums collections. [where] says that the existing record of the shape [base] meets the
     * forbidden configuration after the write. Each form adds one more demand: some other record already belongs to one of the summed collections. A form is a restriction of
     * the question, so an example that meets a form meets the question too. The tableau closes the collections of an example (see Closing.kt) by treating the records of the
     * branch as the whole database, so a question that needs the old sum to differ from zero finds no example until a record of the sum is in the branch. The forms that the
     * rule's own creation touches come first, because the old sum of that collection is what the new record changes.
     */
    private fun sweetenedSums(base: String, where: Condition, made: Created): List<Condition> {
        val sums = LinkedHashSet<Collection>()
        object : Rewriter() {
            override fun value(value: Value): Value {
                if (depth == 0 && value is Sum && value.collection.source is Related) sums += value.collection
                return super.value(value)
            }
        }.condition(where)
        return sums.sortedBy { if (sameShape(it.elementShape, made.shapes)) 0 else 1 }
            .map { normalize(atLeast(1, Collection(AllOf(base), base, normalize(and(listOf(where, atLeast(1, it))))))) }
    }

    /**
     * Rewrites a condition so that it reads the state after the creation of one record. The record shows up in the condition as the subject
     * ([subjectIsNew]), or as the element of a collection one step out ([elementIsNew], which is the element at the current depth).
     */
    private open inner class NewRecord(
        val ctx: RuleContext,
        val made: Created,
        val subjectIsNew: Boolean,
        val elementIsNew: Boolean,
        val deltaOnly: Boolean = false,
    ) : Unnamed() {
        private fun isNew(record: RecordRef): Boolean = when (record) {
            is Subject -> subjectIsNew && sameShape(record.shape, made.shapes)
            is Element -> elementIsNew && record.up == depth && sameShape(record.shape, made.shapes)
            else -> false
        }

        protected fun newRecord(value: Value) = value is RecordValue && isNew(value.record)

        /** The rewriter for the where clause of a collection, read with the collection's element as the new record. A subclass returns a rewriter of its own kind. */
        protected open fun forElement(): NewRecord = NewRecord(ctx, made, subjectIsNew, elementIsNew = true)

        private fun touches(collection: Collection) = sameShape(collection.elementShape, made.shapes)

        private val zero = Literal("integer", "0")
        private val one = Literal("integer", "1")

        /** The value that the new record holds in the field. */
        private fun fieldOf(field: Field): Value {
            made.values[field.name]?.let { given ->
                given.unresolvedReasons().firstOrNull()?.let { throw Unsupported("The creation gives ${field.name} as an expression that is not resolved: $it") }
                return given
            }
            val info = made.members[field.name] ?: throw Unsupported("The created ${made.shape} record has no member ${field.name}")
            if (info.timestamp) return Now
            if (info.actor) throw Unsupported("The constraint reads the actor of the created record")
            val declared = model.shapes[made.shape]?.members?.filterIsInstance<StoredProp>()?.firstOrNull { it.name == field.name }
            declared?.initially?.let { expr ->
                val defaultValue = conditions.writtenValue(expr, made.shape)
                if (defaultValue.unresolvedReasons().isEmpty() && !readsARecord(defaultValue)) return defaultValue
                throw Unsupported("The default of ${field.name} reads other fields of the created record")
            }
            if (info.type is VType.Optional) return Literal("none", "none")
            throw Unsupported("The creation gives no value for ${field.name}, and the field has no default")
        }

        private fun readsARecord(value: Value): Boolean = when (value) {
            is Field, is RecordValue, is Count, is Sum, is Latest -> true
            is Arithmetic -> readsARecord(value.left) || readsARecord(value.right)
            is velle.conditionsolver.conditions.Call -> value.args.any { readsARecord(it) }
            else -> false
        }

        /** Whether a collection that starts from the new record holds nothing in the state before the new record exists and nothing else is created that joins it. */
        private fun emptyBecauseNew(collection: Collection): Boolean {
            val source = collection.source as? Related ?: return false
            if (!newRecord(source.from)) return false
            val rel = source.relationship
            if (rel.direction == Direction.BACKWARD) {
                if (writes.creates.any { it.rule == ctx.name && sameShape(rel.declaredOn, it.shapes) }) {
                    throw Unsupported("The rule also creates ${rel.declaredOn} records that may point at the new record")
                }
            } else if (rel.field in made.values) {
                throw Unsupported("The creation fills the collection ${rel.field}")
            }
            return true
        }

        /** The condition under which the new record belongs to the collection, read where the collection is read. */
        private fun newMatches(collection: Collection): Condition {
            val source = collection.source
            val membership: Condition = when (source) {
                is AllOf -> Always
                is Related -> {
                    val rel = source.relationship
                    if (rel.direction != Direction.BACKWARD) throw Unsupported("The constraint reads a collection of ${rel.target} records that a many field holds, and the new record could join the collection")
                    Compare(CompareOp.EQ, fieldOf(fieldNamed(rel.declaredOn, rel.field)), value(source.from))
                }
                else -> throw Unsupported("The constraint reads a collection that is not resolved")
            }
            val filter = collection.where?.let { whereClause -> unshift(forElement().condition(whereClause)) } ?: Always
            return normalize(and(listOf(membership, filter)))
        }

        private fun fieldNamed(shape: String, name: String): Field {
            val info = model.membersOf(shape)[name] ?: throw Unsupported("The shape $shape has no member $name")
            return Field(RecordValue(Subject(shape)), info.owner, name, info.type, false)
        }

        private fun unshift(condition: Condition): Condition = Unshift().condition(condition)

        /**
         * The sum after the new record joins the books. The new value is the old sum plus what the new record adds, and the new record adds the value of the summed
         * field when the record belongs to the collection, and nothing otherwise. The old sum is read over the same collection as before, so the old sum is the value
         * that the books of the firing hold. This is sound only while the new record is the one change to the collection, which holds when no write of the transaction
         * changes a record of the collection, the link that the collection follows, or a field that the filter or the sum reads. The checks of [ConstraintMovement]
         * stop the question in each of those cases ([Move.unsupported]), and a second creation of the same shape is a second pass of [lowerers].
         */
        private fun grownSum(sum: Sum): Value {
            val name = sum.field ?: throw Unsupported("The constraint sums the ${sum.collection.elementShape} records without naming a field")
            val info = model.membersOf(made.shape)[name] ?: throw Unsupported("The shape ${made.shape} has no member $name, which the constraint sums")
            if (!info.stored || info.derived != null) throw Unsupported("The constraint sums $name of ${sum.collection.elementShape} records, and $name is not a stored field, so the tableau cannot tell what the new record adds")
            if (info.type is VType.Optional) throw Unsupported("The constraint sums $name of ${sum.collection.elementShape} records, and $name may be absent in the new record")
            if (readsCreatedShape(sum.collection.where)) throw Unsupported("The filter of the summed ${sum.collection.elementShape} records reads ${made.shape} records, which the rule adds")
            val added = fieldOf(fieldNamed(made.shape, name))
            return Arithmetic("+", Sum(collection(sum.collection), name), Conditional(newMatches(sum.collection), added, zero))
        }

        private fun readsCreatedShape(filter: Condition?): Boolean {
            if (filter == null) return false
            var found = false
            object : Rewriter() {
                override fun condition(condition: Condition): Condition {
                    if ((condition is AtLeast && touches(condition.collection)) || (condition is AtMost && touches(condition.collection))) found = true
                    return super.condition(condition)
                }

                override fun value(value: Value): Value {
                    if ((value is Count && touches(value.collection)) || (value is Sum && touches(value.collection)) || (value is Latest && touches(value.collection))) found = true
                    return super.value(value)
                }
            }.condition(filter)
            return found
        }

        override fun value(value: Value): Value = when {
            value is Field && newRecord(value.of) -> fieldOf(value)
            value is RecordValue && isNew(value.record) -> throw Unsupported("The constraint reads the created record as a whole")
            value is Count && emptyBecauseNew(value.collection) -> zero
            value is Count && touches(value.collection) ->
                Arithmetic("+", Count(collection(value.collection)), Conditional(newMatches(value.collection), one, zero))
            value is Sum && emptyBecauseNew(value.collection) -> zero
            value is Sum && touches(value.collection) -> grownSum(value)
            (value is Latest && (touches(value.collection) || emptyBecauseNew(value.collection))) -> throw Unsupported("The constraint selects from a collection of ${value.collection.elementShape} records that the rule adds to")
            else -> super.value(value)
        }

        override fun condition(condition: Condition): Condition = when (condition) {
            is AtLeast -> when {
                emptyBecauseNew(condition.collection) -> if (condition.count <= 0) Always else Never
                touches(condition.collection) -> {
                    val matches = newMatches(condition.collection)
                    val grown = collection(condition.collection)
                    if (deltaOnly) and(listOf(matches, atLeast(condition.count - 1, grown)))
                    else or(listOf(AtLeast(condition.count, grown), and(listOf(matches, atLeast(condition.count - 1, grown)))))
                }
                else -> super.condition(condition)
            }
            is AtMost -> when {
                emptyBecauseNew(condition.collection) -> Always
                touches(condition.collection) -> {
                    val matches = newMatches(condition.collection)
                    val grown = collection(condition.collection)
                    if (deltaOnly) Never
                    else and(listOf(AtMost(condition.count, grown), or(listOf(normalize(Not(matches)), atMost(condition.count - 1, grown)))))
                }
                else -> super.condition(condition)
            }
            is Compare -> compare(condition)
            is Present -> when {
                newRecord(condition.value) -> Always
                else -> when (val rewritten = value(condition.value)) {
                    is Literal -> if (rewritten.kind == "none") Never else Always
                    else -> Present(rewritten)
                }
            }
            is InRefinement ->
                if (newRecord(condition.record)) {
                    if (condition.name in made.shapes || condition.name in made.shapes.flatMap { model.basesOf(it) }) Always
                    else throw Unsupported("The constraint tests the created record against ${condition.name}, which the tableau did not expand")
                } else super.condition(condition)
            else -> super.condition(condition)
        }

        /** A new record is equal to itself and to no record that exists already. */
        private fun compare(comparison: Compare): Condition {
            val leftNew = newRecord(comparison.left)
            val rightNew = newRecord(comparison.right)
            if (!leftNew && !rightNew) return Compare(comparison.op, value(comparison.left), value(comparison.right))
            val same = leftNew && rightNew
            return when (comparison.op) {
                CompareOp.EQ -> if (same) Always else Never
                CompareOp.NE -> if (same) Never else Always
                else -> throw Unsupported("The constraint orders the created record")
            }
        }
    }

    /** Counts the places where a condition reads a collection of the created shape, and whether the one place is a test on a count at the top of the condition. */
    private inner class Sites(val made: Created) : Rewriter() {
        var sites = 0
        var topLevel = false

        private fun touches(collection: Collection) = sameShape(collection.elementShape, made.shapes)

        override fun condition(condition: Condition): Condition {
            if ((condition is AtLeast && touches(condition.collection)) || (condition is AtMost && touches(condition.collection))) {
                sites++
                if (depth == 0) topLevel = true
            }
            return super.condition(condition)
        }

        override fun value(value: Value): Value {
            if ((value is Count && touches(value.collection)) || (value is Sum && touches(value.collection)) || (value is Latest && touches(value.collection))) {
                sites += 2
            }
            return super.value(value)
        }
    }

    /** Moves every reference to a collection further out one step closer, for a condition that leaves the collection that it was read in. */
    private class Unshift : Unnamed() {
        override fun element(element: Element) = if (element.up > depth) Element(element.up - 1, element.shape) else element
    }

    // ── Deleting a record that a required reference holds ───────────────────

    private fun deleteFindings(ctx: RuleContext, deletion: Statement<DeleteStmt>): List<RefusalFinding> {
        val text = "the deletion of ${Printer.expr(deletion.item.target)}"
        val out = mutableListOf<RefusalFinding>()
        try {
            val deleted = ctx.value(deletion.item.target)
            val shape = shapeOf(deleted) ?: throw Unsupported("The deleted record is not a plain record")
            for (holder in model.holdingFields(shape)) {
                val label = "required reference ${holder.shape}.${holder.field}, which holds a $shape record"
                try {
                    if (deletion.inLoop) throw Unsupported("The deletion sits inside a for each block")
                    val post = holderLeft(ctx, deleted, holder)
                    val found = conclude(ctx, label, text, listOf(post), movers = { moversOfReference(holder) },
                        checking = Checking(Goal.HolderPoints(holder.shape, holder.field, deleted), writesOfBody(ctx)))
                    out += if (isScheduled(ctx.decl)) strictFromSingleWrite(ctx, found, moversOfReference(holder))
                    else cutByConsequence(ctx, found, moversOfReference(holder), RefusalKind.entries.toSet() - RefusalKind.NEVER_FIRES)
                } catch (exception: Unsupported) {
                    out += RefusalFinding(ctx.name, label, text, RefusalKind.COULD_NOT_TELL, "${exception.message}.".replace("..", "."), readState = ctx.readState)
                }
            }
        } catch (exception: Unsupported) {
            out += RefusalFinding(ctx.name, "(required references)", text, RefusalKind.COULD_NOT_TELL, "${exception.message}.".replace("..", "."), readState = ctx.readState)
        }
        return out
    }

    /**
     * The condition that a record still points at the deleted record when the rule has finished: a record that the rule neither deletes nor
     * writes still holds the deleted record, the record that the rule re-points still holds the deleted record (when the new value is the
     * deleted record), or a record that the rule creates holds the deleted record.
     */
    private fun holderLeft(ctx: RuleContext, deleted: Value, holder: velle.HoldingField): Condition {
        val info = model.membersOf(holder.shape)[holder.field] ?: throw Unsupported("The shape ${holder.shape} has no member ${holder.field}")
        val parts = mutableListOf<Condition>()
        val element = RecordValue(Element(0, holder.shape))
        val pointsAt = Compare(CompareOp.EQ, Field(element, info.owner, holder.field, info.type, false), deleted)

        val writers = ctx.body.assigns.filter { assignment ->
            splitTarget(assignment.item).second == holder.field && model.membersOf(holder.shape).containsKey(holder.field) &&
                run {
                    val prefix = runCatching { shapeOf(ctx.value(splitTarget(assignment.item).first)) }.getOrNull()
                    prefix == null || sameShape(prefix, holder.shape)
                }
        }
        if (writers.size > 1) throw Unsupported("The rule assigns ${holder.field} of several records")
        if (writers.any { it.inLoop || it.item.filter != null }) throw Unsupported("The rule assigns ${holder.field} of many records")
        val others = mutableListOf<Condition>(pointsAt)
        for (other in ctx.body.deletes) {
            val gone = ctx.value(other.item.target)
            val goneShape = shapeOf(gone)
            if (goneShape != null && sameShape(goneShape, holder.shape)) {
                if (other.inLoop) throw Unsupported("The rule deletes ${holder.shape} records inside a for each block")
                others += Compare(CompareOp.NE, element, gone)
            }
        }
        val writer = writers.singleOrNull()
        if (writer != null) {
            val target = ctx.value(splitTarget(writer.item).first)
            others += Compare(CompareOp.NE, element, target)
            parts += Compare(CompareOp.EQ, ctx.value(writer.item.value), deleted)
        }
        parts += atLeast(1, Collection(AllOf(holder.shape), holder.shape, normalize(and(others))))
        for (creation in ctx.body.creates) {
            if (!sameShape(creation.item.shape, holder.shape)) continue
            if (creation.inLoop || creation.item.forExpr != null) throw Unsupported("The rule creates ${holder.shape} records in a way that the first version does not follow")
            val init = creation.item.fields.firstOrNull { it.name == holder.field } ?: throw Unsupported("The creation of ${creation.item.shape} gives no value for ${holder.field}")
            parts += Compare(CompareOp.EQ, ctx.value(init.value), deleted)
        }
        return normalize(or(parts))
    }

    /**
     * Every write of the rule body that does not sit in a `for each` block or use a form that the check cannot resolve, so that the state after a deletion
     * shows what the whole rule does to the records that point at the deleted record. A statement inside a `for each` block is left out: the question
     * already gives "could not tell" when such a statement writes a record that holds the deleted record.
     */
    private fun writesOfBody(ctx: RuleContext): List<PlannedWrite> {
        val out = mutableListOf<PlannedWrite>()
        fun attempt(plan: () -> PlannedWrite) { try { out += plan() } catch (exception: Unsupported) { } }
        for (creation in ctx.body.creates) if (!creation.inLoop && creation.item.forExpr == null) attempt {
            PlannedWrite.Create(creation.item.shape, creation.item.fields.associate { it.name to conditions.writtenValue(it.value, ctx.subject!!, ctx.refinedAs) })
        }
        for (assignment in ctx.body.assigns) if (!assignment.inLoop && assignment.item.filter == null) attempt {
            PlannedWrite.Assign(ctx.value(splitTarget(assignment.item).first), splitTarget(assignment.item).second, ctx.value(assignment.item.value))
        }
        for (deletion in ctx.body.deletes) if (!deletion.inLoop) attempt { PlannedWrite.Delete(ctx.value(deletion.item.target)) }
        return out
    }

    // ── Asking, and following the rules that the rule sets off ──────────────

    private fun conclude(
        ctx: RuleContext,
        label: String,
        write: String,
        post: List<Condition>,
        movers: () -> Set<String>,
        classify: Boolean = false,
        checking: Checking? = null,
        sweetened: List<Condition> = emptyList(),
    ): RefusalFinding {
        val reach = checking?.reach.orEmpty()
        val arrival = arriving.facts(ctx.name, ctx.triggerParts + post + reach)
        val verdict = try {
            val plain = askArriving(ctx, ctx.triggerParts + post + reach, arrival, trusted = false)
            // A question that reads a sum may end without an example because the closed collections hold no record that makes the old sum differ from zero. Each stronger
            // form of the question demands such a record, and an example of a stronger form is an example of the question.
            if (plain is Verdict.NoClashFound) sweetened.firstNotNullOfOrNull { strongerForm -> (askArriving(ctx, ctx.triggerParts + strongerForm + reach, arrival, trusted = false) as? Verdict.Possible) } ?: plain
            else plain
        } catch (exception: RuntimeException) {
            return RefusalFinding(ctx.name, label, write, RefusalKind.COULD_NOT_TELL, "The tableau stopped with an error: ${exception.message}.", readState = ctx.readState)
        }
        val exit = if (ctx.decl.trigger.exit) " The rule fires when a record leaves a state or is deleted, so the question assumes nothing about the record that the rule reads." else ""
        return when (verdict) {
            is Verdict.Contradictory -> RefusalFinding(ctx.name, label, write, RefusalKind.SAFE,
                "The written state never meets the forbidden configuration.$exit", readState = ctx.readState)
            is Verdict.CouldNotTell -> RefusalFinding(ctx.name, label, write, RefusalKind.COULD_NOT_TELL, "The tableau stopped: ${verdict.why}.", readState = ctx.readState)
            is Verdict.NoClashFound -> RefusalFinding(ctx.name, label, write, RefusalKind.COULD_NOT_TELL,
                "The tableau found no clash but could not show a state, because it does not reason exactly about ${verdict.opaque.take(3).joinToString("; ")}.", readState = ctx.readState)
            is Verdict.Possible -> {
                // Some firing leaves a refused state. The complementary question asks whether some firing avoids the refused state.
                if (proving != null || inProof) {
                    return RefusalFinding(ctx.name, label, write, RefusalKind.REFUSED_AT_END, "The rule can leave a state that the constraint refuses.", witness = verdict.sketch.toString(), readState = ctx.readState)
                }
                val complement = try {
                    askArriving(ctx, ctx.triggerParts + normalize(Not(and(post))) + reach, arrival, trusted = true)
                } catch (exception: RuntimeException) {
                    Verdict.CouldNotTell("the tableau stopped with an error: ${exception.message}")
                }
                var input: Condition? = null
                val finding = when (complement) {
                    is Verdict.Contradictory -> RefusalFinding(ctx.name, label, write, RefusalKind.ERROR,
                        "Every firing of the rule leaves a state that the constraint refuses, and no rule that the rule sets off changes what the constraint reads, so the rule can never succeed.$exit",
                        witness = verdict.sketch.toString(), readState = ctx.readState)
                    is Verdict.Possible -> {
                        val found = RefusalFinding(ctx.name, label, write, RefusalKind.REFUSED_AT_END,
                            "An input that sets off the rule and leaves a state that the constraint refuses is refused when the transaction ends, by the constraint. Some other firing of the rule succeeds.$exit",
                            witness = verdict.sketch.toString(), readState = ctx.readState, attention = Attention.DEPENDS_ON_BOOKS,
                            complementWitness = complement.sketch.toString())
                        if (!classify) found else {
                            val attended = try { attend(ctx, post.single()) } catch (exception: RuntimeException) { Attended(Attention.DEPENDS_ON_BOOKS) }
                            input = attended.conjunction
                            found.copy(attention = attended.attention, inputCondition = attended.condition, ranges = attended.ranges)
                        }
                    }
                    is Verdict.CouldNotTell -> RefusalFinding(ctx.name, label, write, RefusalKind.REFUSED_AT_END,
                        "An input that sets off the rule and leaves a state that the constraint refuses is refused when the transaction ends, by the constraint. The tableau could not tell whether some firing succeeds: ${complement.why}.$exit",
                        witness = verdict.sketch.toString(), someFiringSucceeds = false, readState = ctx.readState, attention = Attention.DEPENDS_ON_BOOKS)
                    is Verdict.NoClashFound -> RefusalFinding(ctx.name, label, write, RefusalKind.REFUSED_AT_END,
                        "An input that sets off the rule and leaves a state that the constraint refuses is refused when the transaction ends, by the constraint. The tableau could not tell whether some firing succeeds, because the tableau does not reason exactly about ${complement.opaque.take(3).joinToString("; ")}.$exit",
                        witness = verdict.sketch.toString(), someFiringSucceeds = false, readState = ctx.readState, attention = Attention.DEPENDS_ON_BOOKS)
                }
                val example = verdict.sketch.example ?: verdict.sketch.unchecked?.example
                val cases = if (checking != null && (finding.kind == RefusalKind.REFUSED_AT_END || finding.kind == RefusalKind.ERROR)) {
                    refusedCases(ctx, ctx.triggerParts.size, post.size, ctx.triggerParts + post + reach, arrival, checking, input)
                } else null
                if (checking == null) finding.copy(witnessExample = example) else {
                    val (runReport, runCheck) = runWhole(ctx, example, label, checking.goal, expectBroken = true)
                    val (complementReport, complementRun) = (complement as? Verdict.Possible)?.let { possibleComplement ->
                        runWhole(ctx, possibleComplement.sketch.example ?: possibleComplement.sketch.unchecked?.example, label, checking.goal, expectBroken = false)
                    } ?: (null to null)
                    withWaiting(ctx, finding.copy(
                        witnessExample = example, refusedCases = cases,
                        witnessCheck = checkExample(ctx, verdict.sketch, checking, succeeds = false, input = input, arrival = arrival),
                        complementCheck = (complement as? Verdict.Possible)?.let { checkExample(ctx, it.sketch, checking, succeeds = true, input = null, arrival = arrival) },
                        runReport = runReport, runCheck = runCheck, complementRunReport = complementReport, complementRunCheck = complementRun,
                    ), movers())
                }
            }
        }
    }


    /** The most cases that one finding lists, and the most branches that the search for the cases keeps. */
    private val caseCap = 12

    /** Whether the findings carry the refused inputs as conditions. A test that only needs the answers turns this off. */
    var withCases: Boolean = true

    /**
     * Describes the refused inputs of a finding as cases (see [RefusedCases]). The cases are the open branches of the question that the finding was built from.
     * Each case counts only after the independent evaluator accepted a concrete state that was built from the branch, with the same check as the example of the finding.
     * The list is complete only when the search over the branches ended on its own and the evaluator accepted every case. An error here never changes a finding.
     */
    private fun refusedCases(ctx: RuleContext, triggers: Int, written: Int, parts: List<Condition>, arrival: ArrivalFacts, checking: Checking, input: Condition?): RefusedCases? =
        casesOf(ctx, triggers, written, parts, arrival) { example ->
            checkExample(ctx, Sketch(emptyList(), emptyList(), example), checking, succeeds = false, input = null, arrival = arrival).status == CheckOutcome.Status.AGREED
        }

    /**
     * The cases of a question that has no writes to apply (a write gate, a required field): a case counts when the independent evaluator accepted the concrete state that was built from
     * the branch, which means that the state meets every part of the question and every constraint that the question used as a fact.
     */
    private fun questionCases(ctx: RuleContext, triggers: Int, parts: List<Condition>, arrival: ArrivalFacts): RefusedCases? =
        casesOf(ctx, triggers, parts.size - triggers, parts, arrival) { true }

    private fun casesOf(ctx: RuleContext, triggers: Int, written: Int, parts: List<Condition>, arrival: ArrivalFacts, confirm: (Example) -> Boolean): RefusedCases? {
        if (inProof || proving != null || !withCases) return null
        return try {
            val withArrival = if (arrival.isEmpty) parts else parts + arrival.conditions
            val found = ctx.tableau.openBranches(ctx.subject!!, withArrival, caseCap)
            if (found.branches.isEmpty()) return null
            val relevant = (triggers + 1..triggers + written).toSet()
            val describer = CaseDescriber(conditions)
            val confirmed = LinkedHashSet<String>()
            val rejected = LinkedHashSet<String>()
            for (openBranch in found.branches) {
                val text = describer.describe(openBranch.branch, relevant).joinToString(" and ").ifEmpty { "the rule is set off" }
                val example = openBranch.example
                val ok = example != null && try { confirm(example) } catch (exception: RuntimeException) { false }
                if (ok) confirmed += text else rejected += text
            }
            rejected.removeAll(confirmed)
            RefusedCases(confirmed.toList(), found.complete && rejected.isEmpty(), rejected.size, found.why ?: if (rejected.isNotEmpty()) "the evaluator did not confirm ${rejected.size} case${if (rejected.size == 1) "" else "s"}" else null)
        } catch (exception: RuntimeException) {
            null
        }
    }

    /**
     * Asks the tableau whether one record of the subject of the rule can meet [parts], together with the fact that an arriving record is new ([arrival], see
     * [ArrivingRecord]). The fact is a true statement about the state that the rule reads, so a question that asks "can the end state be allowed" may rely on the fact
     * ([trusted]). A question that asks "can the end state be forbidden" may not rely on the fact when the fact makes the question impossible: a record that an earlier
     * sibling created is not modelled by the fact, and could make the forbidden state possible. Such a question falls back to the question without the fact.
     */
    private fun askArriving(ctx: RuleContext, parts: List<Condition>, arrival: ArrivalFacts, trusted: Boolean): Verdict {
        if (arrival.isEmpty) return ctx.tableau.canAllHold(ctx.subject!!, parts)
        val verdict = ctx.tableau.canAllHold(ctx.subject!!, parts + arrival.conditions)
        return if (!trusted && verdict is Verdict.Contradictory) ctx.tableau.canAllHold(ctx.subject!!, parts) else verdict
    }

    /** Runs the independent check of [sketch], the example of a question that the tableau called possible. */
    private fun checkExample(ctx: RuleContext, sketch: Sketch, checking: Checking, succeeds: Boolean, input: Condition?, arrival: ArrivalFacts): CheckOutcome {
        val example = sketch.example ?: sketch.unchecked?.example
            ?: return CheckOutcome.unchecked(sketch.unchecked?.why ?: "the tableau built no example for this answer")
        val plan = CheckPlan(ctx.tableau.constraintSet, ctx.triggerParts, checking.writes, checking.goal, input, arrival.links)
        val outcome = try {
            checker.check(example, plan, succeeds)
        } catch (exception: RuntimeException) {
            return CheckOutcome.unchecked("the check stopped with an error: ${exception.message}")
        }
        // The tableau's own check of the question rejected the example, which the steps above may not see, because the steps read the real state after the write.
        val own = sketch.unchecked?.takeIf { it.rejected && sketch.example == null }
        return if (own == null) outcome else CheckOutcome(outcome.disagreements + StepFailure(0, "the tableau's own check of the question rejected the example: ${own.why}"), outcome.unchecked)
    }

    /**
     * Sorts an input that is refused when the transaction ends, for the default report. The rule must be set off directly by an act (a transient act, or a kept
     * act that arrives from outside), and the state that the rule reads must be the settled books, so that the refusals of the act are facts about the input.
     *
     * - The refusals of the act are the constraints over the act: the refusals over a transient act, and the constraints over a kept act.
     * - A refusal is relevant when the refusal reads at least one field of the act that the refused configuration reads after the write.
     * - With a relevant refusal, the case is [Attention.DOOR_GAP]: the tableau already found an input that passes every refusal and is still refused at the end.
     *   (Listed here before the next point, which is checked first.)
     * - A refused configuration that reads anything but scalar fields of the act and literals (a key, a count, a held reference, a field of another record, the clock)
     *   is [Attention.DEPENDS_ON_BOOKS] before any refusal is considered, because the door cannot decide such a refusal from the input alone.
     * - Otherwise, with no relevant refusal, the case is [Attention.MISSING_DOOR_CHECK].
     *
     * The conjunction that describes the refused inputs is the trigger, the negation of each relevant refusal, and the refused configuration after the write.
     */
    private fun attend(ctx: RuleContext, post: Condition): Attended {
        val neutral = Attended(Attention.DEPENDS_ON_BOOKS)
        val act = ctx.subject ?: return neutral
        if (!ctx.booksRead || ctx.decl.trigger.exit || (act !in model.transients && act !in model.exposed)) return neutral
        val written = directReads(post)
        // A refused configuration that reads the books cannot move to the door, whatever the refusals of the act say.
        if (written.isEmpty() || !dependsOnScalarFieldsOnly(post)) return neutral
        val doors = conditions.constraints
            .filter { constraint -> constraint.bases == setOf(act) && (model.isOverRequestsOnly(constraint.decl) || act in model.exposed) }
            .map { conditions.expanded(it.condition) }
            .filter { it.unresolvedReasons().isEmpty() }
        val relevant = doors.filter { door -> directReads(door).any { it in written } }
        val attention = when {
            relevant.isNotEmpty() -> Attention.DOOR_GAP
            else -> Attention.MISSING_DOOR_CHECK
        }
        val conjunction = normalize(and(ctx.triggerParts + relevant.map { normalize(Not(it)) } + post))
        val fields = directFields(conjunction).filterValues { it.type.instanceShape() == null }
        val ranges = fields.mapNotNull { (name, field) ->
            rangeOf(name, field, conjunction) { cell ->
                when (ctx.tableau.canAllHold(act, ctx.triggerParts + post + cell)) {
                    is Verdict.Contradictory -> false
                    is Verdict.Possible -> true
                    else -> null
                }
            }
        }
        return Attended(attention, ConditionPrinter.print(conjunction, 0), ranges, conjunction)
    }

    // ── Rules on a schedule: the strict test ────────────────────────────────

    /** Whether the rule names a schedule in its header, with or without `after commit`. */
    private fun isScheduled(decl: RuleDecl) = decl.triggers.any { it != "commit" }

    /**
     * Turns the answer about one write of a scheduled rule into the strict answer, when no rule that the rule sets off moves what the constraint reads
     * ([movers] holds the rules that move the constraint, and the answer is only about the rule's own write). Then the end state of the tick's transaction is
     * the state that the rule's own write leaves, so a state that some firing can leave and that the constraint forbids is an error, whether or not another
     * firing succeeds. The concrete run of the whole transaction then checks the example. A rule among [movers] that the rule sets off leaves the answer
     * undecided, because this function does not follow the consequence.
     */
    private fun strictFromSingleWrite(ctx: RuleContext, finding: RefusalFinding, movers: Set<String>): RefusalFinding {
        if (inProof) return finding
        cutByConsequence(ctx, finding, movers, RefusalKind.entries.toSet() - RefusalKind.NEVER_FIRES).let { if (it !== finding) return it }
        if (finding.kind != RefusalKind.ERROR && finding.kind != RefusalKind.REFUSED_AT_END) return finding
        val exit = if (ctx.decl.trigger.exit) " The rule fires when a record leaves a state or is deleted, so the question assumes nothing about the record that the rule reads." else ""
        val error = finding.copy(
            kind = RefusalKind.SCHEDULED_ERROR,
            reason = "The rule names a schedule, so a tick fires the rule with nobody waiting for the answer. A firing for a record that meets the condition of the rule on settled books can leave a state that the constraint refuses, " +
                "and no rule that the rule sets off changes what the constraint reads, so the transaction of the tick can end in that state. A refused firing comes back at every tick until someone fixes the record or the spec.$exit",
            attention = null, inputCondition = null, ranges = emptyList(), complementWitness = null, complementCheck = null, someFiringSucceeds = true,
        )
        return confirmByRun(ctx, error)
    }

    /**
     * Ends a finding of the first kinds in [kinds] with "could not tell" when a rule among [movers] that the rule sets off also moves what the constraint reads, because
     * the answer about the rule's own write does not follow the consequence. Returns [finding] itself when no such rule exists or the finding has another kind.
     */
    private fun cutByConsequence(ctx: RuleContext, finding: RefusalFinding, movers: Set<String>, kinds: Set<RefusalKind>): RefusalFinding {
        val followed = movers.intersect(cascadeOf(ctx.name)).sorted()
        if (followed.isEmpty() || finding.kind !in kinds) return finding
        return finding.copy(kind = RefusalKind.COULD_NOT_TELL, reason = "A rule that the rule sets off (${followed.joinToString(", ")}) also moves what the constraint reads, and the first version does not follow the consequence of this write, so the path is cut here.",
            witness = null, witnessExample = null, witnessCheck = null, complementCheck = null, runCheck = null, runReport = null, complementRunCheck = null, complementRunReport = null,
            attention = null, inputCondition = null, ranges = emptyList(), complementWitness = null)
    }

    /** Runs the whole transaction on the example of [finding], with the independent run, and records what the run made of the example. */
    private fun confirmByRun(ctx: RuleContext, finding: RefusalFinding, arrival: Boolean = false): RefusalFinding {
        val (report, check) = runWhole(ctx, finding.witnessExample, finding.constraint, null, expectBroken = true, arrival = arrival)
        return finding.copy(runReport = report, runCheck = check)
    }

    private val runEvaluator = Evaluator(conditions)

    /**
     * Splits the example into the books and the arrival that starts the transaction: the act (the record #0, which the rule fires for) and the parts that arrive with the act and point
     * at the act. The arrival sets off every rule that the arrival of the act sets off, so the siblings of the rule run too.
     */
    private fun arrivalOf(ctx: RuleContext, example: Example): Pair<Example, TransactionStart.Arrival>? {
        val act = example.record(0) ?: return null
        val closure = model.closureShapes(ctx.subject ?: return null)
        val parts = example.records.filter { it.id != 0 && it.shape in closure && it.links.values.contains(0) }
        val arrival = listOf(act) + parts
        val ids = arrival.map { it.id }.toSet()
        return Example(example.records.filter { it.id !in ids }, example.now, example.today, example.showClock) to TransactionStart.Arrival(arrival)
    }

    /**
     * Fires the rule for the record #0 of [example], which is the state that the rule reads, and runs every consequence that fires on commit, without the tableau.
     * With [expectBroken], the settled state must break the constraint [label]. Without it, the settled state must hold no record that breaks the constraint and
     * that did not break the constraint in [example] already, because a state that a rule reads between commits may hold a record that the rule did not break.
     * [goal] says how to find the records that already broke the constraint, and is needed only without [expectBroken]. Returns the printed run and what the run made of the example.
     */
    private fun runWhole(ctx: RuleContext, example: Example?, label: String, goal: Goal?, expectBroken: Boolean, arrival: Boolean = false): Pair<String?, CheckOutcome> {
        if (example == null) return null to CheckOutcome.unchecked("the tableau built no example to run")
        val result = try {
            if (arrival) {
                val (books, start) = arrivalOf(ctx, example) ?: return null to CheckOutcome.unchecked("the example holds no arriving record to start the transaction with")
                TransactionRun(conditions, depthBound = cascadeDepth).run(books, start)
            } else {
                TransactionRun(conditions, depthBound = cascadeDepth).run(example, TransactionStart.Direct(ctx.name, 0))
            }
        } catch (exception: RuntimeException) {
            return null to CheckOutcome.unchecked("the run stopped with an error: ${exception.message}")
        }
        val check = when (result) {
            is TransactionResult.CutShort -> CheckOutcome.unchecked("the run was cut short: ${result.why}")
            is TransactionResult.CannotRun -> CheckOutcome.unchecked("the run cannot go on: ${result.why}")
            is TransactionResult.Settled -> {
                val mine = result.broken.filter { it.label.startsWith(label) || label.startsWith(it.label.substringBefore(" (#")) }
                if (expectBroken) {
                    if (mine.isNotEmpty()) CheckOutcome(emptyList(), emptyList())
                    else CheckOutcome(listOf(StepFailure(0, "the run settles without breaking $label" +
                        if (result.broken.isEmpty()) "" else ", and breaks ${result.broken.joinToString("; ") { it.label }} instead")), emptyList())
                } else {
                    val brokenBefore = alreadyBroken(example, label, goal)
                    val newly = mine.flatMap { it.records }.filter { it !in brokenBefore.records }
                    when {
                        newly.isNotEmpty() -> CheckOutcome(listOf(StepFailure(0, "the run settles with $label newly broken by ${newly.joinToString(", ") { "#$it" }}, although the example claims that the state is accepted")), emptyList())
                        brokenBefore.undecided != null -> CheckOutcome.unchecked(brokenBefore.undecided)
                        else -> CheckOutcome(emptyList(), emptyList())
                    }
                }
            }
        }
        return result.report() to check
    }

    /** The records of an example that already break a constraint before the run, and why the evaluator could not decide about a record, when it could not. */
    private class AlreadyBroken(val records: Set<Int>, val undecided: String?)

    /** Finds the records of [example] that already break the constraint [label] that [goal] describes. A goal that is not [Goal.Forbidden] finds none. */
    private fun alreadyBroken(example: Example, label: String, goal: Goal?): AlreadyBroken {
        val forbiddenGoal = goal as? Goal.Forbidden ?: return AlreadyBroken(emptySet(), null)
        var undecided: String? = null
        val already = mutableSetOf<Int>()
        for (record in example.records.filter { sameShape(it.shape, forbiddenGoal.base) }) {
            when (runEvaluator.holds(example, record.id, forbiddenGoal.condition)) {
                true -> already += record.id
                false -> {}
                null -> undecided = undecided ?: "the constraint $label for record #${record.id} in the example: ${runEvaluator.why ?: "the evaluator could not decide"}"
            }
        }
        return AlreadyBroken(already, undecided)
    }

    /**
     * Whether the commit of the rule [rule] can set the rule off again, for the record that fired the rule or for another record. The answer is false only when the rule
     * writes nothing but fields of the record that it fires for, and its trigger reads only fields of that record. The record is in the trigger before the commit, because
     * the rule fires for it, so the commit cannot bring the same record into the trigger a second time, and the commit changes no other record that the trigger reads.
     */
    private fun mayRefire(rule: RuleContext, subject: String): Boolean {
        if (!setsOffInCascade(rule.name, rule.name)) return false
        if (rule.name in writes.unresolvedRules || writes.creates.any { it.rule == rule.name } || writes.deletes.any { it.rule == rule.name } || rule.body.deletes.isNotEmpty()) return true
        val own = RecordValue(Subject(subject))
        if (rule.body.assigns.any { it.inLoop || it.item.filter != null || runCatching { rule.value(splitTarget(it.item).first) }.getOrNull() != own }) return true
        val moves = movement.moves(rule.trigger)?.filter { it.rule == rule.name } ?: return true
        if (moves.any { it.unsupported != null || it.kind != ConstraintMovement.Move.Kind.ASSIGN }) return true
        return triggerReadsBeyondThis(rule)
    }

    /**
     * Whether the expanded trigger of [rule] reads a field that [rule] writes in any way other than directly on the record that the rule fires for, or reads any collection,
     * count, sum or latest. A read such as `parent.flag` on a self-referential shape, or a collection of records of the same shape, lets a write to one record
     * bring another record into the trigger.
     */
    private fun triggerReadsBeyondThis(rule: RuleContext): Boolean {
        val written = rule.body.assigns.map { splitTarget(it.item).second }.toSet()
        var beyond = false
        object : Rewriter() {
            override fun value(value: Value): Value {
                when {
                    value is Count || value is Sum || value is Latest -> beyond = true
                    value is Field && value.name in written && !(value.of is RecordValue && (value.of as RecordValue).record is Subject) -> beyond = true
                }
                return super.value(value)
            }

            override fun condition(condition: Condition): Condition {
                if (condition is AtLeast || condition is AtMost) beyond = true
                return super.condition(condition)
            }
        }.condition(rule.trigger)
        return beyond
    }

    // ── The tree of consequences ────────────────────────────────────────────

    /*
     * The tree follows the commits of one transaction, one commit after another. The first commit is the firing of the rule that is being judged. Each commit
     * writes some fields and creates some records, and the commit may set off other rules. A rule that a commit could set off is a decision for each record that
     * the rule could fire for. The tree splits each decision into two paths: the rule fires for the record, or the rule does not fire. A path that ends is a leaf,
     * and the two tests of the report are questions about the leaves.
     *
     * The books after the commits of a path are described by a [StateMap]: the fields that the commits wrote and the records that the commits created. Every value in
     * the map is written about the state before the first commit, so that a question about any state of the path is a question about one starting state, which the
     * tableau answers. [Lowerer] reads a condition in the state that a [StateMap] describes, in one pass, so that a value that the map holds is never rewritten twice.
     */

    /** The deepest commit that the tree follows. The first firing is commit 1, so a consequence of commit 4 would be commit 5, and that path is cut. */
    private val depthBound get() = cascadeDepth

    /** The most branches that one question of the tree may try. The tree asks many questions in a row, and a question that needs more branches than this is answered "could not tell". */
    private var treeBranchBudget = 300

    /** The most paths (finished and cut) that the tree builds for one question. A tree that grows past the cap ends with "could not tell". */
    private val pathCap = 64

    /** A field that a commit writes: the record [target] (named by links that no rule changes), the shape of the record, the field, the new value, and the text of the statement. */
    private class AssignEntry(val target: Value, val shape: String, val field: String, val value: Value, val written: String)

    /** A record that a commit of the path creates, and the rule that creates the record. */
    private inner class Made(val created: Created, val creator: RuleContext)

    /** A write to a field of a record that an earlier commit of the path created. */
    private class NewUpdate(val index: Int, val field: String, val value: Value, val written: String)

    /** What the commits of a path did to the books: the fields written and the records created, in values that read the state before the first commit. */
    private inner class StateMap(val assigns: List<AssignEntry>, val made: List<Made>)

    private val emptyState = StateMap(emptyList(), emptyList())

    /** A record that a rule may fire for: a record of the books that a path of links names, or the record that an earlier commit created (by the position of the creation). */
    private sealed interface Candidate
    private data class Existing(val record: Value) : Candidate
    private data class NewOne(val index: Int) : Candidate

    /**
     * A rule that a commit could set off, for one record. [before] is the state before the commit that sets the rule off (null when the record did not exist),
     * [after] is the state after the commit, and [depth] is the depth that the rule's own commit would have.
     */
    private inner class Decision(val rule: String, val candidate: Candidate, val before: StateMap?, val after: StateMap, val depth: Int)

    /** The writes of one commit, with values that read the state before the commit and are then lowered to the state before the first commit. */
    private inner class Commit(val rule: String, val assigns: List<AssignEntry>, val updates: List<NewUpdate>, val creations: List<Made>, val planned: List<PlannedWrite>) {
        fun applyTo(state: StateMap): StateMap {
            val made = state.made.toMutableList()
            for (update in updates) {
                val madeRecord = made[update.index]
                made[update.index] = Made(Created(madeRecord.created.shape, madeRecord.created.values + (update.field to update.value)), madeRecord.creator)
            }
            made += creations
            var entries = state.assigns
            for (assignEntry in assigns) entries = withEntry(entries, assignEntry)
            return StateMap(entries, made)
        }
    }

    /** Whether two values name the same record, read as the same path of links. */
    private fun sameRecord(oneValue: Value, otherValue: Value): Boolean = when {
        oneValue is RecordValue && otherValue is RecordValue -> oneValue.record == otherValue.record
        oneValue is Field && otherValue is Field -> oneValue.name == otherValue.name && oneValue.owner == otherValue.owner && sameRecord(oneValue.of, otherValue.of)
        else -> oneValue == otherValue
    }

    private fun withEntry(list: List<AssignEntry>, entry: AssignEntry): List<AssignEntry> {
        val same = list.indexOfFirst { it.field == entry.field && sameRecord(it.target, entry.target) }
        if (same >= 0) return list.toMutableList().also { it[same] = entry }
        val clash = list.firstOrNull { it.field == entry.field && sameShape(it.shape, entry.shape) }
        if (clash != null) throw Unsupported("two commits write ${entry.field} of records that may be the same record (${ConditionPrinter.value(clash.target)} and ${ConditionPrinter.value(entry.target)})")
        return list + entry
    }

    /**
     * Whether a value names a record by a path that no rule can change: the record that the first rule fires for, followed by links that no rule assigns. Such a name
     * means the same record in every state of the transaction, so a value read in one state can name the record in another state.
     */
    private fun stable(value: Value): Boolean = when (value) {
        is RecordValue -> value.record is Subject
        is Field -> value.type.instanceShape() != null && stable(value.of) && writes.unresolvedRules.isEmpty() &&
            writes.assigns.none { it.field == value.name && sameShape(value.owner, it.shapes) }
        else -> false
    }

    /** Reads a field in the state that a [StateMap] describes. */
    private inner class AssignReads(val state: StateMap) {
        /**
         * The value that the field read has after the commits, or null when no commit writes a field of this name on a record of this shape. A read of a record that
         * may be the written record without being named the same is not followed, because the answer would depend on whether the two names reach one record.
         */
        fun field(fieldRead: Field, rewriteOf: (Value) -> Value): Value? {
            val entries = state.assigns.filter { it.field == fieldRead.name && (sameShape(it.shape, fieldRead.owner) || shapeOf(fieldRead.of)?.let { ofShape -> sameShape(it.shape, ofShape) } == true) }
            if (entries.isEmpty()) return null
            val of = rewriteOf(fieldRead.of)
            entries.firstOrNull { sameRecord(of, it.target) }?.let { return it.value }
            for (entry in entries) {
                val shape = shapeOf(of)
                if (shape == null || sameShape(shape, entry.shape)) {
                    throw Unsupported("the condition reads ${fieldRead.name} of ${ConditionPrinter.value(of)}, which may be the record ${ConditionPrinter.value(entry.target)} that a commit of the path writes")
                }
            }
            return fieldRead.copy(of = of)
        }

        /**
         * A commit of the path that writes the field that a sum adds up changes the sum without creating a record. The lowering of a sum reads only the records that the
         * path creates, so such a write ends the path.
         */
        fun summed(sum: Sum) {
            val field = sum.field ?: return
            state.assigns.firstOrNull { it.field == field && sameShape(it.shape, sum.collection.elementShape) }?.let { writtenEntry ->
                throw Unsupported("a commit of the path writes ${writtenEntry.field}, the field that the condition sums over ${sum.collection.elementShape} records")
            }
        }

        /** A commit that writes the link that a collection follows changes which records the collection holds, which the tree does not follow. */
        fun source(collection: Collection) {
            val relatedSource = collection.source as? Related ?: return
            val link = relatedSource.relationship
            state.assigns.firstOrNull { it.field == link.field && sameShape(link.declaredOn, it.shape) }?.let { writtenEntry ->
                throw Unsupported("a commit of the path writes ${writtenEntry.field}, the link that the condition follows to a collection of ${collection.elementShape} records")
            }
        }
    }

    /** Reads conditions in a state in which no read record was created by a commit of the path that the condition reads. */
    private inner class AssignLowering(val reads: AssignReads) : Unnamed() {
        override fun value(value: Value): Value {
            when (value) {
                is Count -> reads.source(value.collection)
                is Sum -> { reads.source(value.collection); reads.summed(value) }
                is Latest -> reads.source(value.collection)
                is Field -> reads.field(value) { value(it) }?.let { return it }
                else -> {}
            }
            return super.value(value)
        }

        override fun condition(condition: Condition): Condition {
            when (condition) {
                is AtLeast -> reads.source(condition.collection)
                is AtMost -> reads.source(condition.collection)
                else -> {}
            }
            return super.condition(condition)
        }
    }

    /** Reads conditions in a state in which one record of the path was created: the reading of [NewRecord], and the reading of the fields that the commits wrote. */
    private inner class CreateLowering(
        creator: RuleContext,
        made: Created,
        subjectIsNew: Boolean,
        elementIsNew: Boolean,
        val reads: AssignReads,
        deltaOnly: Boolean = false,
    ) : NewRecord(creator, made, subjectIsNew, elementIsNew, deltaOnly) {
        override fun forElement(): NewRecord = CreateLowering(ctx, made, subjectIsNew, true, reads)

        override fun value(value: Value): Value {
            when (value) {
                is Count -> reads.source(value.collection)
                is Sum -> { reads.source(value.collection); reads.summed(value) }
                is Latest -> reads.source(value.collection)
                is Field -> if (!newRecord(value.of)) reads.field(value) { value(it) }?.let { return it }
                else -> {}
            }
            return super.value(value)
        }

        override fun condition(condition: Condition): Condition {
            when (condition) {
                is AtLeast -> reads.source(condition.collection)
                is AtMost -> reads.source(condition.collection)
                else -> {}
            }
            return super.condition(condition)
        }
    }

    /** Whether the condition or value reads a collection of records of one of the [shapes]. */
    private fun mentionsShape(shapesRead: (Rewriter) -> Unit, shapes: Set<String>): Boolean {
        var found = false
        val finder = object : Rewriter() {
            fun see(collection: Collection) { if (sameShape(collection.elementShape, shapes)) found = true }
            override fun condition(condition: Condition): Condition {
                if (condition is AtLeast) see(condition.collection)
                if (condition is AtMost) see(condition.collection)
                return super.condition(condition)
            }

            override fun value(value: Value): Value {
                if (value is Count) see(value.collection)
                if (value is Sum) see(value.collection)
                if (value is Latest) see(value.collection)
                return super.value(value)
            }
        }
        shapesRead(finder)
        return found
    }

    /** Whether the condition or value reads a field of this name anywhere. */
    private fun mentionsField(reads: (Rewriter) -> Unit, name: String): Boolean {
        var found = false
        reads(object : Rewriter() {
            override fun value(value: Value): Value {
                if (value is Field && value.name == name) found = true
                return super.value(value)
            }
        })
        return found
    }

    /**
     * The passes that read an input in the state of a path: one pass for each created record that the input reads, and one pass for the record that the input is about ([newIndex]).
     * The first pass also reads the fields that the commits wrote. Every pass leaves the values that an earlier pass inserted alone only when no such value reads a collection of a
     * created shape (a value that does would be counted twice), so a path with such a value ends in [Unsupported].
     */
    private fun lowerers(state: StateMap, reads: (Rewriter) -> Unit, newIndex: Int?, subjectIsNew: Boolean, deltaOnly: Boolean = false): List<Rewriter> {
        val relevant = state.made.withIndex().filter { (index, madeRecord) -> index == newIndex || mentionsShape(reads, madeRecord.created.shapes) }
        if (relevant.isEmpty()) return listOf(AssignLowering(AssignReads(state)))
        if (relevant.size > 1) {
            val shapes = relevant.flatMap { it.value.created.shapes }.toSet()
            val atoms = state.assigns.map { it.value } + state.made.flatMap { it.created.values.values }
            if (atoms.any { atom -> mentionsShape({ it.value(atom) }, shapes) }) {
                throw Unsupported("the path creates ${relevant.joinToString(" and ") { it.value.created.shape }} records that the condition reads, and a written value reads such records too")
            }
        }
        // The pass for the record that the input is about comes first, because the pass turns the subject into the values of the creation.
        val ordered = relevant.sortedBy { if (it.index == newIndex) 0 else 1 }
        return ordered.mapIndexed { position, (index, madeRecord) ->
            val assignReads = AssignReads(if (position == 0) state else emptyState)
            CreateLowering(madeRecord.creator, madeRecord.created, subjectIsNew && index == newIndex, false, assignReads, deltaOnly && relevant.size == 1)
        }
    }

    /**
     * Reads the condition in the state of the path. With [deltaOnly], the condition has one place that reads the created shape, and the place is a test on a count at the top of
     * the condition: the commits then help the condition only through the new record, and the part of the test that does not use the new record is the condition before the
     * commits, which the caller has ruled out (see [createdFor]).
     */
    private fun lower(state: StateMap, condition: Condition, newIndex: Int? = null, subjectIsNew: Boolean = false, deltaOnly: Boolean = false): Condition =
        normalize(lowerers(state, { it.condition(condition) }, newIndex, subjectIsNew, deltaOnly).fold(condition) { acc, pass -> pass.condition(acc) })

    private fun lowerValue(state: StateMap, value: Value, newIndex: Int? = null, subjectIsNew: Boolean = false): Value =
        lowerers(state, { it.value(value) }, newIndex, subjectIsNew).fold(value) { acc, pass -> pass.value(acc) }

    // ── The commit of one firing ────────────────────────────────────────────

    /**
     * What the firing of the rule [rule] for the record [candidate] writes, with every value read in [state], the state before the commit, and lowered to the state before the
     * first commit. The body must be a plain list of assignments and creations: a `for each` block, a deletion, a `then`, and a creation that is named with `as` are not followed.
     */
    private fun effectsOf(rule: RuleContext, candidate: Candidate, state: StateMap): Commit {
        val subjectShape = rule.subject ?: throw Unsupported("the rule ${rule.name} has no single base shape")
        if (rule.name in writes.unresolvedRules) throw Unsupported("the rule ${rule.name} has a write that the tableau cannot resolve")
        if (rule.decl.body.any { it == ThenMarker }) throw Unsupported("the rule ${rule.name} orders its writes with then")
        if (rule.body.deletes.isNotEmpty()) throw Unsupported("the rule ${rule.name} deletes records")
        if (rule.body.assigns.any { it.inLoop || it.item.filter != null } || rule.body.creates.any { it.inLoop || it.item.forExpr != null || it.item.alias != null }) {
            throw Unsupported("the rule ${rule.name} writes inside a for each block, through a filtered left side, or names a created record with as")
        }
        fun low(value: Value): Value = when (candidate) {
            is Existing -> lowerValue(state, Expansion.Substituter(candidate.record).value(value))
            is NewOne -> lowerValue(state, value, candidate.index, subjectIsNew = true)
        }
        val assigns = mutableListOf<AssignEntry>()
        val updates = mutableListOf<NewUpdate>()
        val creations = mutableListOf<Made>()
        val planned = mutableListOf<PlannedWrite>()
        for (statement in rule.body.assigns) {
            val assignment = statement.item
            val (prefix, field) = splitTarget(assignment)
            val rhs = low(rule.value(assignment.value))
            val prefixValue = rule.value(prefix)
            val isThis = prefixValue == RecordValue(Subject(subjectShape))
            val text = Printer.expr(assignment.target)
            if (isThis && candidate is NewOne) {
                updates += NewUpdate(candidate.index, field, rhs, text)
                continue
            }
            val target = if (isThis) (candidate as Existing).record else low(prefixValue)
            if (!stable(target)) throw Unsupported("the rule ${rule.name} writes ${ConditionPrinter.value(target)}, a record that no fixed path of links names")
            val shape = shapeOf(target) ?: throw Unsupported("the record that ${rule.name} writes is not a plain record")
            assigns += AssignEntry(target, shape, field, rhs, text)
            planned += PlannedWrite.Assign(target, field, rhs)
        }
        for (statement in rule.body.creates) {
            val creation = statement.item
            val values = linkedMapOf<String, Value>()
            for (field in creation.fields) values[field.name] = low(rule.value(field.value))
            creations += Made(Created(creation.shape, values), rule)
            planned += PlannedWrite.Create(creation.shape, values)
        }
        return Commit(rule.name, assigns, updates, creations, planned)
    }

    /** Stops the tree when a write of the commit moves the constraint in a way that the lowerer does not read: a field that the constraint reads through another record or a collection. */
    private fun checkConstraintMoves(constraint: StoredRecordConstraint, commit: Commit) {
        val all = movement.moves(constraint.expanded, constraint.base) ?: throw Unsupported("the tableau cannot tell which rules move the constraint")
        all.firstOrNull { it.rule == commit.rule && it.shape == "?" }?.let { throw Unsupported("the rule ${commit.rule} has a write that the tableau cannot resolve") }
        val texts = commit.assigns.map { it.written to it.field } + commit.updates.map { it.written to it.field }
        for ((text, field) in texts) {
            all.filter { it.rule == commit.rule && it.kind == ConstraintMovement.Move.Kind.ASSIGN && it.written == text }.firstNotNullOfOrNull { it.unsupported }?.let { unsupportedReason ->
                throw Unsupported("the constraint reads $field in a way that the tree does not follow: $unsupportedReason")
            }
        }
    }

    // ── Which rules a commit sets off, and for which records ────────────────

    /** The rules that [relevantRules] found for each constraint, by the number of the constraint. */
    private val relevantRulesByConstraint = KeptAnswers<Int, Set<String>>()

    /**
     * The rules whose firing can change what the constraint reads, or what the writes of such a rule read. A rule that no path of the cascade can use is left out of the tree:
     * the rule moves nothing that the constraint, the trigger of a relevant rule, or the body of a relevant rule reads.
     */
    private fun relevantRules(constraint: StoredRecordConstraint): Set<String> = relevantRulesByConstraint.answerTo(constraint.number) { closeRelevant(moversOfConstraint(constraint)) }

    /** The rules of [seed], and every rule that sets one of them off or writes what one of them reads, and so on. */
    private fun closeRelevant(seed: Set<String>): Set<String> {
        val rel = linkedSetOf<String>()
        rel += seed
        val queue = ArrayDeque(rel.toList())
        fun add(rule: String) { if (rel.add(rule)) queue += rule }
        while (queue.isNotEmpty()) {
            val reached = queue.removeFirst()
            if (conditions.rules.none { it.name == reached }) continue
            for (otherRule in conditions.rules) if (firesOnCommit(otherRule.decl) && setsOffInCascade(otherRule.name, reached)) add(otherRule.name)
            val readers = try {
                val ctx = RuleContext(reached)
                val values = mutableListOf<Value>()
                for (statement in ctx.body.assigns) { values += ctx.value(statement.item.value); values += ctx.value(splitTarget(statement.item).first) }
                for (statement in ctx.body.creates) for (field in statement.item.fields) values += ctx.value(field.value)
                movement.moves(normalize(and(values.map { Compare(CompareOp.EQ, it, it) })))?.map { it.rule }
            } catch (exception: RuntimeException) {
                null
            }
            // A body that cannot be read ends the path when the rule fires (see [effectsOf]), so the rules that write what the body reads do not matter.
            readers?.forEach { add(it) }
        }
        return rel
    }

    /** The collections that a condition reads, including the collections inside other collections. */
    private fun collectionsOf(searched: Condition): List<Collection> {
        val out = mutableListOf<Collection>()
        object : Rewriter() {
            override fun condition(condition: Condition): Condition {
                if (condition is AtLeast) out += condition.collection
                if (condition is AtMost) out += condition.collection
                return super.condition(condition)
            }

            override fun value(value: Value): Value {
                if (value is Count) out += value.collection
                if (value is Sum) out += value.collection
                if (value is Latest) out += value.collection
                return super.value(value)
            }
        }.condition(searched)
        return out
    }

    /**
     * The records that the rule [firingRule] could fire for because of the commit [commit] of the rule [writingRule]. The candidates are the record that a write changes, a record that the
     * commit creates, and a record one link away: the record that a created record points at, when the trigger of [firingRule] counts the records of the created shape that point at it.
     * A write that could set off [firingRule] for any other record ends in [Unsupported].
     */
    private fun candidatesFor(firingRule: RuleContext, writingRule: RuleContext, commit: Commit, after: StateMap): List<Candidate> {
        val subjectShape = firingRule.subject!!
        val moves = (movement.moves(firingRule.trigger) ?: throw Unsupported("the tableau cannot tell which writes move the trigger of ${firingRule.name}")).filter { it.rule == writingRule.name }
        moves.firstOrNull { it.shape == "?" }?.let { throw Unsupported("the rule ${writingRule.name} has a write that the tableau cannot resolve") }
        val out = mutableListOf<Candidate>()
        fun add(candidate: Candidate) { if (out.none { it == candidate || (it is Existing && candidate is Existing && sameRecord(it.record, candidate.record)) }) out += candidate }
        for (entry in commit.assigns) {
            val mine = moves.filter { it.kind == ConstraintMovement.Move.Kind.ASSIGN && it.written == entry.written }
            if (mine.isEmpty()) continue
            mine.firstNotNullOfOrNull { it.unsupported }?.let { throw Unsupported("the trigger of ${firingRule.name} reads ${entry.field} through another record or a collection ($it), so ${firingRule.name} could fire for records other than the written record") }
            if (sameShape(entry.shape, subjectShape)) add(Existing(entry.target))
        }
        for (update in commit.updates) {
            val mine = moves.filter { it.kind == ConstraintMovement.Move.Kind.ASSIGN && it.written == update.written }
            if (mine.isEmpty()) continue
            mine.firstNotNullOfOrNull { it.unsupported }?.let { throw Unsupported("the trigger of ${firingRule.name} reads ${update.field} through another record or a collection ($it)") }
            if (sameShape(after.made[update.index].created.shape, subjectShape)) add(NewOne(update.index))
        }
        val collections = collectionsOf(firingRule.trigger)
        for (madeRecord in commit.creations) {
            val index = after.made.indexOf(madeRecord)
            if (sameShape(madeRecord.created.shape, subjectShape) && !firingRule.decl.trigger.exit) add(NewOne(index))
            for (collection in collections) {
                if (!sameShape(collection.elementShape, madeRecord.created.shapes)) continue
                val source = collection.source as? Related
                val link = source?.relationship
                if (source == null || link == null || link.direction != Direction.BACKWARD || (source.from as? RecordValue)?.record !is Subject || !sameShape(link.declaredOn, madeRecord.created.shapes)) {
                    // The trigger may read the created records through the records that point at the subject (a collection nested in the filter of another collection). Then the
                    // subject is named by the record that the created record points at, when the creation selects that record from the records that point at one known record.
                    val named = twoHopTarget(firingRule, collection, madeRecord)
                    if (named != null && stable(named)) { add(Existing(named)); continue }
                    throw Unsupported("the trigger of ${firingRule.name} reads the ${collection.elementShape} records in a way that does not name one record, so ${firingRule.name} could fire for a record other than the created ${madeRecord.created.shape} record or the record that it points at")
                }
                val target = madeRecord.created.values[link.field] ?: throw Unsupported("the creation of the ${madeRecord.created.shape} record gives no value for ${link.field}, the link that the trigger of ${firingRule.name} follows")
                if (!stable(target)) throw Unsupported("the ${madeRecord.created.shape} record that ${writingRule.name} creates points at ${ConditionPrinter.value(target)}, a record that no fixed path of links names")
                add(Existing(target))
            }
        }
        return out
    }

    /** The pairs (inner, outer) of collections in the condition where the inner collection sits directly in the filter of the outer collection. */
    private fun nestedPairs(searched: Condition): List<Pair<Collection, Collection>> {
        val out = mutableListOf<Pair<Collection, Collection>>()
        val stack = ArrayDeque<Collection>()
        fun <T> within(collection: Collection, body: () -> T): T {
            stack.lastOrNull()?.let { out += collection to it }
            stack.addLast(collection)
            try { return body() } finally { stack.removeLast() }
        }
        object : Rewriter() {
            override fun condition(condition: Condition): Condition = when (condition) {
                is AtLeast -> within(condition.collection) { super.condition(condition) }
                is AtMost -> within(condition.collection) { super.condition(condition) }
                else -> super.condition(condition)
            }

            override fun value(value: Value): Value = when (value) {
                is Count -> within(value.collection) { super.value(value) }
                is Sum -> within(value.collection) { super.value(value) }
                is Latest -> within(value.collection) { super.value(value) }
                else -> super.value(value)
            }
        }.condition(searched)
        return out
    }

    /**
     * The record that the subject of [rule] must be when the trigger of [rule] reads the created record [madeRecord] through a collection [inner] nested in the filter of another collection
     * [outer] of the records that point at the subject (`DelinquencyFlag related to this by member`, and in its filter `DelinquencyResolution related to the flag by flag`).
     * The created record points through the link of [inner] at a record that the creation selects with `latest` or `first` from the records that point at one record X through
     * the link of [outer]. That record then points at X, so the created record can be read only by the subject X. Returns null when the shapes of the trigger and of the creation do not fit this form.
     */
    private fun twoHopTarget(rule: RuleContext, inner: Collection, madeRecord: Made): Value? {
        val pair = nestedPairs(rule.trigger).firstOrNull { it.first == inner } ?: return null
        val outer = pair.second
        val innerSource = inner.source as? Related ?: return null
        val outerSource = outer.source as? Related ?: return null
        val innerLink = innerSource.relationship
        val outerLink = outerSource.relationship
        if (innerLink.direction != Direction.BACKWARD || outerLink.direction != Direction.BACKWARD) return null
        if (((innerSource.from as? RecordValue)?.record as? Element)?.up != 0) return null
        if ((outerSource.from as? RecordValue)?.record !is Subject) return null
        if (!sameShape(innerLink.declaredOn, madeRecord.created.shapes) || !sameShape(outer.elementShape, innerLink.target) && !sameShape(innerLink.target, outer.elementShape)) return null
        val pointed = madeRecord.created.values[innerLink.field] as? Latest ?: return null
        val source = pointed.collection.source as? Related ?: return null
        val link = source.relationship
        if (link.direction != Direction.BACKWARD || link.field != outerLink.field || link.declaredOn != outerLink.declaredOn) return null
        return source.from
    }

    private fun consequencesOf(writingRule: RuleContext, commit: Commit, before: StateMap, after: StateMap, depth: Int, rel: Set<String>): List<Decision> {
        val out = mutableListOf<Decision>()
        for (rule in conditions.rules) {
            if (rule.name !in rel || !firesOnCommit(rule.decl) || !setsOffInCascade(writingRule.name, rule.name)) continue
            if (rule.name == writingRule.name && !mayRefire(writingRule, writingRule.subject!!)) continue
            val ruleContext = RuleContext(rule.name)
            if (ruleContext.subject == null) throw Unsupported("the rule ${rule.name} has no single base shape")
            for (candidate in candidatesFor(ruleContext, writingRule, commit, after)) out += Decision(rule.name, candidate, before, after, depth + 1)
        }
        return out
    }

    /**
     * The condition, read in the state before the first commit, that the rule of the decision fires for the record. A rule that fires on entry fires when the record is in
     * the trigger after the commit and was not before. A rule that fires on leaving fires when the record was in the trigger before the commit and is not after. A deletion
     * cannot happen in a path of the tree (a rule that deletes ends the path), so the deletion half of `leaving or deleted` never fires.
     */
    private fun firesOf(decision: Decision, rule: RuleContext): Condition {
        val exit = rule.decl.trigger.exit
        if (exit && !rule.decl.trigger.onPredicateExit) return Never
        fun read(state: StateMap): Condition = when (val candidate = decision.candidate) {
            is Existing -> lower(state, Expansion.Substituter(candidate.record).condition(rule.trigger))
            is NewOne -> lower(state, rule.trigger, candidate.index, subjectIsNew = true)
        }
        val existedBefore = when (val candidate = decision.candidate) {
            is Existing -> true
            is NewOne -> decision.before != null && candidate.index < decision.before.made.size
        }
        val before = if (existedBefore) decision.before?.let { read(it) } else null
        val after = read(decision.after)
        return normalize(
            if (exit) and(listOfNotNull(before ?: Never, normalize(Not(after))))
            else and(listOfNotNull(before?.let { normalize(Not(it)) }, after)),
        )
    }

    private fun describe(candidate: Candidate, state: StateMap, first: Value): String = when (candidate) {
        is Existing -> if (sameRecord(candidate.record, first)) "the record that the rule is about" else "the record ${ConditionPrinter.value(candidate.record)}"
        is NewOne -> "the ${state.made[candidate.index].created.shape} record that ${state.made[candidate.index].creator.name} creates"
    }

    // ── The forbidden configuration at the end of a path ────────────────────

    /**
     * The forbidden configuration of the constraint, read in the state that the path ends in, written about the state before the first commit. The configuration can hold
     * for a record that a commit wrote, for a record that a commit created, and for a record whose count of created records grew.
     */
    private fun endCondition(ctx: RuleContext, constraint: StoredRecordConstraint, state: StateMap): Condition {
        val branches = mutableListOf<Condition>()
        val read = state.made.filter { mentionsShape({ rewriter -> rewriter.condition(constraint.expanded) }, it.created.shapes) }
        if (read.isEmpty()) {
            // Only the records that a commit wrote can come to meet the configuration.
            val seen = mutableListOf<Value>()
            for (entry in state.assigns) {
                if (!sameShape(entry.shape, constraint.base) || seen.any { sameRecord(it, entry.target) }) continue
                seen += entry.target
                branches += lower(state, Expansion.Substituter(entry.target).condition(constraint.expanded))
            }
        } else {
            // A record whose collection of created records grew can come to meet the configuration, whichever record the collection belongs to.
            val existing = Element(0, constraint.base)
            val anchored = Expansion.Substituter(RecordValue(existing)).condition(constraint.expanded)
            // When a commit also writes a field that the configuration reads, the configuration can hold for a record that a commit wrote (read with the writes and the creations),
            // or for another record, which no commit wrote and whose collection grew (read with the creations only). The two cases are told apart by naming the written records.
            val writtenAndRead = state.assigns.filter { sameShape(it.shape, constraint.base) && mentionsField({ rewriter -> rewriter.condition(constraint.expanded) }, it.field) }
            if (writtenAndRead.isNotEmpty()) {
                val seen = mutableListOf<Value>()
                for (entry in state.assigns) {
                    if (!sameShape(entry.shape, constraint.base) || seen.any { sameRecord(it, entry.target) }) continue
                    seen += entry.target
                    branches += lower(state, Expansion.Substituter(entry.target).condition(constraint.expanded))
                }
                val rest = StateMap(state.assigns.filter { !sameShape(it.shape, constraint.base) }, state.made)
                val others = and(listOf(lower(rest, anchored)) + seen.map { normalize(Compare(CompareOp.NE, RecordValue(existing), it)) })
                val otherWhere = if (ctx.booksRead) others else and(listOf(others, normalize(Not(anchored))))
                branches += atLeast(1, Collection(AllOf(constraint.base), constraint.base, normalize(otherWhere)))
                state.made.forEachIndexed { index, madeRecord ->
                    if (sameShape(constraint.base, madeRecord.created.shapes)) branches += lower(state, constraint.expanded, index, subjectIsNew = true)
                }
                return normalize(or(branches))
            }
            // With one created shape that the constraint reads in one place only, and no write that changes a field that the constraint reads, the configuration before the commits is
            // ruled out (by the books, or by the question below), so only the new record can bring the configuration about.
            val delta = read.size == 1 && state.assigns.none { entry -> mentionsField({ rewriter -> rewriter.condition(constraint.expanded) }, entry.field) } &&
                Sites(read.single().created).also { it.condition(anchored) }.let { it.sites == 1 && it.topLevel }
            val after = lower(state, anchored, deltaOnly = delta)
            // Between commits the constraint may already be broken before the commits, and the question is about the commits.
            val where = if (ctx.booksRead) after else and(listOf(after, normalize(Not(anchored))))
            branches += atLeast(1, Collection(AllOf(constraint.base), constraint.base, normalize(where)))
        }
        // A record that a commit created can meet the configuration itself.
        state.made.forEachIndexed { index, madeRecord ->
            if (sameShape(constraint.base, madeRecord.created.shapes)) branches += lower(state, constraint.expanded, index, subjectIsNew = true)
        }
        return normalize(or(branches))
    }

    /**
     * Lifts a selection that sits inside the `where` of a collection out of the collection, when the selection does not depend on the element of that collection.
     * A rule that reads `(OpenDelinquencyFlag for this)` and creates a record that points at the selected record leaves the selection in the lowered end condition,
     * inside the filter of a collection of the records that the new record could single out. The tableau decides a selection only at the top level of a condition,
     * so a selection inside a filter stays opaque and the question runs into the branch budget. The selection is one record that does not change while the condition is read, so the condition holds
     * exactly when it holds for some record of the selected collection that stands in the place of the selection, or when the collection is empty and every comparison with the selection
     * fails. This holds for a selection with no ordering key (any member may be selected), and the function leaves every other selection alone.
     */
    private fun hoistSelections(condition: Condition): Condition {
        var out = condition
        repeat(3) {
            val found = nestedSelection(out) ?: return out
            out = hoistOne(out, found)
        }
        return out
    }

    /** The first selection with no key and no free element that sits inside a collection of [condition] and never at the top level, or null. */
    private fun nestedSelection(condition: Condition): Latest? {
        val inside = linkedSetOf<Latest>()
        val top = linkedSetOf<Latest>()
        object : Rewriter() {
            override fun value(value: Value): Value {
                if (value is Latest) (if (depth == 0) top else inside) += value
                return super.value(value)
            }
        }.condition(condition)
        return inside.firstOrNull { it.keys.isEmpty() && it !in top && !hasFreeElement(it) }
    }

    private fun hoistOne(condition: Condition, selection: Latest): Condition {
        val shape = selection.collection.elementShape
        // Present: the selected record is some member of the collection, which stands in the place of the selection.
        val standIn = object : Rewriter() {
            override fun value(value: Value): Value = if (value == selection) RecordValue(Element(depth, shape)) else super.value(value)
        }.condition(condition)
        val present = AtLeast(1, Collection(selection.collection.source, shape, normalize(and(listOfNotNull(selection.collection.where, standIn)))))
        // Absent: the collection is empty, and a comparison or a presence test of the selection fails.
        fun mentions(searched: Value): Boolean {
            var found = false
            object : Rewriter() {
                override fun value(value: Value): Value {
                    if (value == selection) found = true
                    return super.value(value)
                }
            }.value(searched)
            return found
        }
        val failing = object : Rewriter() {
            override fun condition(condition: Condition): Condition = when {
                condition is Compare && (mentions(condition.left) || mentions(condition.right)) -> Never
                condition is Present && mentions(condition.value) -> Never
                else -> super.condition(condition)
            }
        }.condition(condition)
        val absent = and(listOf(AtMost(0, selection.collection), normalize(failing)))
        return normalize(or(listOf(present, absent)))
    }

    // ── Building the tree ───────────────────────────────────────────────────

    /** One path while the tree is built: the state, the facts that make the path (all about the state before the first commit), and the decisions that are still to be made. */
    private inner class Node(val state: StateMap, val facts: List<Condition>, val stack: List<Decision>, val words: List<String>, val planned: List<PlannedWrite>)

    /** What the tree found: one answer for each path, the rules that the tree followed, and whether the arrival's other firings were part of the tree. */
    private class Tree(val paths: List<PathAnswer>, val followed: Set<String>, val siblings: List<String>, val firstWrite: String)

    /**
     * The rules that the arrival of the act sets off beside [ctx], for the same record. They fire in the same transaction as the rule, so they are siblings in the tree.
     * The rule must be set off directly by the arrival of one record, and so must each sibling.
     */
    private fun arrivalSiblings(ctx: RuleContext, rel: Set<String>): List<String> {
        if (!ctx.booksRead || !firesOnCommit(ctx.decl) || ctx.decl.trigger.exit || !arriving.isArriving(ctx.name)) return emptyList()
        val subject = ctx.subject ?: return emptyList()
        return conditions.rules.filter { rule ->
            rule.name != ctx.name && rule.name in rel && firesOnCommit(rule.decl) && !rule.decl.trigger.exit && rule.name !in writes.unresolvedRules &&
                rule.bases.singleOrNull()?.let { sameShape(it, subject) } == true && arriving.isArriving(rule.name)
        }.map { it.name }
    }

    /** Asks the tableau about one record of the subject of the rule that meets every part, with the fact that an arriving record is new. */
    private fun ask(ctx: RuleContext, parts: List<Condition>, trusted: Boolean): Verdict = try {
        val all = ctx.triggerParts + parts
        val tableau = ctx.tableau
        val before = tableau.branchBudget
        tableau.branchBudget = treeBranchBudget
        try {
            val verdict = askArriving(ctx, all, arriving.facts(ctx.name, all), trusted)
            verdict
        } finally {
            tableau.branchBudget = before
        }
    } catch (exception: RuntimeException) {
        Verdict.CouldNotTell("the tableau stopped with an error: ${exception.message}")
    }

    private fun builtTree(ctx: RuleContext, constraint: StoredRecordConstraint, withSiblings: Boolean): Tree {
        if (ctx.decl.trigger.exit) throw Unsupported("the rule ${ctx.name} fires when a record leaves a state or is deleted, so the first firing has no state to read")
        val rel = relevantRules(constraint)
        val subject = RecordValue(Subject(ctx.subject!!))
        val first = effectsOf(ctx, Existing(subject), emptyState)
        checkConstraintMoves(constraint, first)
        val afterFirst = first.applyTo(emptyState)
        val decisions = consequencesOf(ctx, first, emptyState, afterFirst, 1, rel).toMutableList()
        val siblings = if (withSiblings) arrivalSiblings(ctx, rel) else emptyList()
        for (sibling in siblings) decisions += Decision(sibling, Existing(subject), null, emptyState, 1)
        val firstWrite = (ctx.body.assigns.map { "the assignment ${Printer.expr(it.item.target)} = ${Printer.expr(it.item.value)}" } +
            ctx.body.creates.map { creation -> "the creation of a ${creation.item.shape} record from { ${creation.item.fields.joinToString(", ") { "${it.name}: ${Printer.expr(it.value)}" }} }" }).joinToString("; ")

        val answers = mutableListOf<PathAnswer>()
        val followed = linkedSetOf(ctx.name)
        val work = ArrayDeque<Node>()
        work.addFirst(Node(afterFirst, emptyList(), decisions, listOf("${ctx.name} fires for the record that the rule is about"), first.planned))
        var count = 0
        fun cut(words: List<String>, why: String) {
            count++
            val verdict = Verdict.CouldNotTell("the path is cut: $why")
            answers += PathAnswer(words.joinToString("; "), verdict) { verdict }
        }
        while (work.isNotEmpty()) {
            if (count > pathCap) throw Unsupported("the tree has more than $pathCap paths, and the tree stops at that bound")
            val node = work.removeFirst()
            val decision = node.stack.firstOrNull()
            if (decision == null) {
                count++
                val end = try {
                    endCondition(ctx, constraint, node.state)
                } catch (unsupported: Unsupported) {
                    count--
                    cut(node.words, "${unsupported.message}")
                    continue
                }
                val reach = Checking(Goal.Forbidden(constraint.base, constraint.expanded), node.planned).reach
                val words = node.words.joinToString("; ")
                // The end condition alone is often impossible (the books already rule the configuration out), and the question without the facts of the path is much cheaper.
                val alone = ask(ctx, listOf(end) + reach, trusted = false)
                var forbidden = alone.takeIf { it is Verdict.Contradictory } ?: ask(ctx, node.facts + end + reach, trusted = false)
                // A selection inside a filter stays opaque for the tableau, which can then run out of branches. The same condition with the selection lifted out is asked once more, and
                // only a clash counts: the lifted form can show that the end state is never forbidden, and the answer "possible" always comes from the form that the tableau was given first.
                if (forbidden !is Verdict.Contradictory && forbidden !is Verdict.Possible) {
                    val lifted = hoistSelections(end)
                    if (lifted != end) {
                        val retry = ask(ctx, node.facts + lifted + reach, trusted = false)
                        if (retry is Verdict.Contradictory) forbidden = retry
                    }
                }
                answers += PathAnswer(words, forbidden) { ask(ctx, node.facts + normalize(Not(end)) + reach, trusted = true) }
                continue
            }
            val rest = node.stack.drop(1)
            val rule = RuleContext(decision.rule)
            val who = describe(decision.candidate, if (decision.candidate is NewOne) decision.after else node.state, subject)
            val fires = try {
                firesOf(decision, rule)
            } catch (unsupported: Unsupported) {
                cut(node.words + "${decision.rule} could fire for $who", "${unsupported.message}")
                continue
            }
            val fireOk = ask(ctx, node.facts + fires, trusted = false) !is Verdict.Contradictory
            val noFireOk = ask(ctx, node.facts + normalize(Not(fires)), trusted = false) !is Verdict.Contradictory
            if (noFireOk) {
                work.addFirst(Node(node.state, node.facts + normalize(Not(fires)), rest, node.words + "${decision.rule} does not fire for $who", node.planned))
            }
            if (!fireOk) continue
            val fireWords = node.words + "${decision.rule} fires for $who"
            if (decision.depth > depthBound) {
                cut(fireWords, "${decision.rule} could fire for $who as commit ${decision.depth} of the cascade, and the tree follows at most $depthBound commits")
                continue
            }
            try {
                val commit = effectsOf(rule, decision.candidate, node.state)
                checkConstraintMoves(constraint, commit)
                val next = commit.applyTo(node.state)
                val more = consequencesOf(rule, commit, node.state, next, decision.depth, rel)
                followed += rule.name
                work.addFirst(Node(next, node.facts + fires, more + rest, fireWords, node.planned + commit.planned))
            } catch (unsupported: Unsupported) {
                cut(fireWords, "${unsupported.message}")
            }
        }
        return Tree(answers, followed, siblings, firstWrite)
    }

    /**
     * The tree of consequences, followed to the depth bound. The rule fires first. Each commit sets off the rules that it could set off for the records that the tree
     * names, and for a rule set off directly by the arrival of an act, the arrival's other firings are siblings of the rule. A path that the tree cannot follow ends the
     * path with "could not tell", and the reason says where the path was cut.
     */
    private fun followCascade(ctx: RuleContext, constraint: StoredRecordConstraint, withSiblings: Boolean): RefusalFinding =
        try {
            val tree = builtTree(ctx, constraint, withSiblings)
            val followed = (tree.followed - ctx.name).sorted()
            val write = tree.firstWrite + when (followed.size) {
                0 -> ", and the consequences that the tree follows"
                1 -> ", and the consequence ${followed.single()}"
                else -> ", and the consequences ${followed.joinToString(", ")}"
            }
            if (isScheduled(ctx.decl)) strictOverPaths(ctx, constraint, write, followed, tree.paths, tree.siblings.isNotEmpty())
            else normalOverPaths(ctx, constraint, write, followed, tree.paths, tree.siblings.isNotEmpty(), modeled(ctx, tree))
        } catch (exception: Unsupported) {
            RefusalFinding(ctx.name, constraint.label, "the writes of the rule and of its consequences", RefusalKind.COULD_NOT_TELL,
                "The rule or a rule that the rule sets off moves what the constraint reads, so the end state depends on the consequences. The path is cut here: ${exception.message}.".replace("..", "."),
                readState = ctx.readState)
        }

    /** The rules whose firings the tree models, so that a firing that may still be waiting is only a firing that the tree leaves out. */
    private fun modeled(ctx: RuleContext, tree: Tree): Set<String> =
        if (tree.siblings.isEmpty()) emptySet() else (listOf(ctx.name) + tree.siblings).flatMap { setOf(it) + cascadeOf(it) }.toSet()

    /** One path through a consequence: the words for the path, the answer to "can the end state be forbidden", and the question "can the end state be allowed", asked only when needed. */
    private class PathAnswer(val words: String, val forbidden: Verdict, allowedQuestion: () -> Verdict) {
        val allowed: Verdict by lazy(allowedQuestion)
    }

    private fun exampleOf(possible: Verdict.Possible) = possible.sketch.example ?: possible.sketch.unchecked?.example

    /** Why a path cannot be decided, in words, for the paths whose verdict is neither "possible" nor "contradictory". */
    private fun undecidedWhy(paths: List<Pair<String, Verdict>>): String = paths.filter { it.second !is Verdict.Contradictory }.joinToString(" ") { (path, verdict) ->
        "On the path where $path, " + when (verdict) {
            is Verdict.CouldNotTell -> "the tableau stopped: ${verdict.why}."
            is Verdict.NoClashFound -> "the tableau found no clash but could not show a state, because it does not reason exactly about ${verdict.opaque.take(3).joinToString("; ")}."
            else -> "the tableau could not decide."
        }
    }

    /** The words for the rules that the tree followed after the first firing. */
    private fun followedWords(followed: List<String>): String =
        if (followed.isEmpty()) "no other rule fired on any path" else "the rules that the tree followed are ${followed.joinToString(", ")}"

    /** The strict test over the paths: one path that can end in a forbidden state is an error. */
    private fun strictOverPaths(ctx: RuleContext, constraint: StoredRecordConstraint, write: String, followed: List<String>, paths: List<PathAnswer>, arrival: Boolean): RefusalFinding {
        if (inProof) return pathsForProof(ctx, constraint, write, followed, paths)
        val errors = paths.mapNotNull { pathAnswer ->
            (pathAnswer.forbidden as? Verdict.Possible)?.let { found ->
                confirmByRun(ctx, RefusalFinding(ctx.name, constraint.label, write, RefusalKind.SCHEDULED_ERROR,
                    "The rule names a schedule, so a tick fires the rule with nobody waiting for the answer. A firing for a record that meets the condition of the rule on settled books can end the transaction of the tick in a state " +
                        "that the constraint refuses. The path that does so: ${pathAnswer.words}. ${followedWords(followed).replaceFirstChar { it.uppercase() }}.",
                    witness = found.sketch.toString(), readState = ctx.readState, witnessExample = exampleOf(found), path = pathAnswer.words), arrival)
            }
        }
        if (errors.isNotEmpty()) return errors.firstOrNull { it.runCheck?.status == CheckOutcome.Status.AGREED } ?: errors.first()
        if (paths.all { it.forbidden is Verdict.Contradictory }) return safeOverPaths(ctx, constraint, write, followed, paths)
        return RefusalFinding(ctx.name, constraint.label, write, RefusalKind.COULD_NOT_TELL, undecidedWhy(paths.map { it.words to it.forbidden }), readState = ctx.readState)
    }

    /**
     * The answer of the proof of a fact over the paths of the tree: safe when no path can end in the forbidden configuration, and otherwise a finding that is not safe. The proof
     * needs neither an example nor a run of the transaction, because a path that can end forbidden already means that the fact is not proven.
     */
    private fun pathsForProof(ctx: RuleContext, constraint: StoredRecordConstraint, write: String, followed: List<String>, paths: List<PathAnswer>): RefusalFinding {
        if (paths.all { it.forbidden is Verdict.Contradictory }) return safeOverPaths(ctx, constraint, write, followed, paths)
        val open = paths.first { it.forbidden !is Verdict.Contradictory }
        val why = if (open.forbidden is Verdict.Possible) "the tableau found a state in which the path where ${open.words} ends in the forbidden configuration"
        else undecidedWhy(listOf(open.words to open.forbidden)).trim()
        return RefusalFinding(ctx.name, constraint.label, write, if (open.forbidden is Verdict.Possible) RefusalKind.REFUSED_AT_END else RefusalKind.COULD_NOT_TELL, why, readState = ctx.readState)
    }

    private fun safeOverPaths(ctx: RuleContext, constraint: StoredRecordConstraint, write: String, followed: List<String>, paths: List<PathAnswer>) =
        RefusalFinding(ctx.name, constraint.label, write, RefusalKind.SAFE,
            "On every one of the ${paths.size} ${if (paths.size == 1) "path" else "paths"} through the consequences, the end state is outside the forbidden configuration; each rule that fires or may fire is a decision of the tree, and " +
                "${followedWords(followed)}.", readState = ctx.readState)

    /**
     * The normal test over the paths: the rule is an error only when no path can end allowed and some path can end forbidden. When some path can end forbidden and some path
     * can end allowed, the finding is the neutral "refused at the end". The attention class is [Attention.DEPENDS_ON_BOOKS], because the paths go through a consequence.
     * [modeled] holds the rules whose firings the tree models beside the rule, so that those rules are not counted as firings that may still be waiting.
     */
    private fun normalOverPaths(ctx: RuleContext, constraint: StoredRecordConstraint, write: String, followed: List<String>, paths: List<PathAnswer>, arrival: Boolean, modeled: Set<String>): RefusalFinding {
        if (inProof) return pathsForProof(ctx, constraint, write, followed, paths)
        val forbidden = paths.firstNotNullOfOrNull { pathAnswer -> (pathAnswer.forbidden as? Verdict.Possible)?.let { pathAnswer.words to it } }
        if (forbidden == null) {
            if (paths.all { it.forbidden is Verdict.Contradictory }) return safeOverPaths(ctx, constraint, write, followed, paths)
            return RefusalFinding(ctx.name, constraint.label, write, RefusalKind.COULD_NOT_TELL, undecidedWhy(paths.map { it.words to it.forbidden }), readState = ctx.readState)
        }
        val allowed = paths.firstNotNullOfOrNull { pathAnswer -> (pathAnswer.allowed as? Verdict.Possible)?.let { pathAnswer.words to it } }
        val (forbiddenPath, found) = forbidden
        val example = exampleOf(found)
        val goal = Goal.Forbidden(constraint.base, constraint.expanded)
        val (runReport, runCheck) = runWhole(ctx, example, constraint.label, goal, expectBroken = true, arrival = arrival)
        val base = RefusalFinding(ctx.name, constraint.label, write, RefusalKind.REFUSED_AT_END, "", witness = found.sketch.toString(), witnessExample = example, readState = ctx.readState,
            attention = Attention.DEPENDS_ON_BOOKS, path = forbiddenPath, runReport = runReport, runCheck = runCheck)
        if (allowed != null) {
            val (allowedPath, ok) = allowed
            val (complementReport, complementRun) = runWhole(ctx, exampleOf(ok), constraint.label, goal, expectBroken = false, arrival = arrival)
            return base.copy(
                reason = "An input that sets off the rule can end the transaction in a state that the constraint refuses: the path where $forbiddenPath. An input that sets off the rule can also end the transaction in an accepted state: the path where $allowedPath. " +
                    "An input of the first kind is refused when the transaction ends, by the constraint. ${followedWords(followed).replaceFirstChar { it.uppercase() }}.",
                complementWitness = ok.sketch.toString(), complementRunReport = complementReport, complementRunCheck = complementRun,
            )
        }
        val open = paths.filter { it.allowed !is Verdict.Contradictory }
        if (open.isNotEmpty()) {
            return base.copy(
                reason = "An input that sets off the rule can end the transaction in a state that the constraint refuses: the path where $forbiddenPath. " +
                    "The tableau could not tell whether some firing ends in an accepted state. ${undecidedWhy(open.map { it.words to it.allowed })}",
                someFiringSucceeds = false,
            )
        }
        return withWaiting(ctx, base.copy(
            kind = RefusalKind.ERROR,
            reason = "On every one of the ${paths.size} ${if (paths.size == 1) "path" else "paths"} through the consequences, the transaction ends in a state that the constraint refuses, so the rule can never succeed and the spec contradicts itself whatever the input. " +
                "The path that the example takes: $forbiddenPath. ${followedWords(followed).replaceFirstChar { it.uppercase() }}.",
        ), moversOfConstraint(constraint), modeled)
    }

    // ── Firings that may still be waiting ───────────────────────────────────

    /**
     * Turns an error into "could not tell" when a firing that may still be waiting to run in the same transaction moves what the constraint reads. Another firing
     * may change the end state back, and the tableau does not follow it. Any other finding stays as it is.
     */
    private fun withWaiting(ctx: RuleContext, finding: RefusalFinding, movers: Set<String>, modeled: Set<String> = emptySet()): RefusalFinding {
        if (finding.kind != RefusalKind.ERROR) return finding
        val waiting = (waitingFor(ctx.name).intersect(movers) - modeled).sorted()
        if (waiting.isEmpty()) return finding
        return finding.copy(
            kind = RefusalKind.COULD_NOT_TELL,
            reason = "Every firing of the rule that the tableau followed ends the transaction in a state that the constraint refuses. However, ${waiting.joinToString(", ")} $waitingMark in the same transaction, " +
                "and ${if (waiting.size == 1) "that rule moves" else "those rules move"} what the constraint reads, so the tableau cannot tell whether a later firing changes the state back.",
            witness = null, witnessExample = null, witnessCheck = null, complementCheck = null, runCheck = null, runReport = null,
            complementRunCheck = null, complementRunReport = null, attention = null, inputCondition = null, ranges = emptyList(), complementWitness = null,
        )
    }

    /** The words in the reason of a finding that a firing which may still be waiting turned into "could not tell". */
    private val waitingMark = "may still be waiting to run"

    /** The rules that [waitingFor] found for each rule, by the name of the rule. */
    private val waitingRulesByRule = KeptAnswers<String, Set<String>>()

    /**
     * The rules that fire on commit and may still have a firing to run after a firing of [rule]. A rule behind `after commit` only starts a transaction of its own
     * from settled books, and nothing waits for the first firing of that transaction. For any other rule, the transaction began with an arrival: an act, a part that arrives with
     * an act, or (when no act reaches the rule) a record that comes from outside Velle. For each arrival whose cascade can reach the rule, every rule of that cascade
     * that is not the rule or one of the rule's own consequences may have a firing still to run: the siblings of the rule, and the siblings of the firings that led to the rule.
     * The approximation also names the rules that led to the rule, which have already run for the record but may run again for another record.
     */
    private fun waitingFor(rule: String): Set<String> = waitingRulesByRule.answerTo(rule) {
        val self = conditions.rules.first { it.name == rule }
        if (!firesOnCommit(self.decl)) return@answerTo emptySet()
        val subtree = cascadeOf(rule) + rule
        fun cascadeFrom(shapes: Set<String>): Set<String> {
            val roots = conditions.rules.filter { resolvedRule -> firesOnCommit(resolvedRule.decl) && resolvedRule.bases.any { base -> shapes.any { sameShape(it, base) } } }.map { it.name }
            return roots.toSet() + roots.flatMap { cascadeOf(it) }
        }
        val out = linkedSetOf<String>()
        var reached = false
        for (act in model.transients + model.exposed) {
            val reach = cascadeFrom(setOf(act) + model.closureShapes(act))
            if (rule in reach) {
                reached = true
                out += reach - subtree - spentCauses(act, rule)
            }
        }
        if (!reached) out += cascadeFrom(self.bases) - subtree
        out
    }

    /**
     * The rules that have already had their only firing when [rule] fires in a transaction that [act] starts. Such a rule is triggered by the transient act itself, so the rule fires once, in the
     * commit that the act arrives in (the act exists only there), and a firing of [rule] that comes after the firing of the rule can never meet another firing of the rule. The rule counts as spent only
     * when no cascade from the roots without the rule reaches [rule]: then every path to [rule] runs through the firing of the rule, which comes first.
     */
    private fun spentCauses(act: String, rule: String): Set<String> {
        val roots = conditions.rules.filter { resolvedRule -> firesOnCommit(resolvedRule.decl) && resolvedRule.bases.any { sameShape(act, setOf(it)) } }
        val out = linkedSetOf<String>()
        for (root in roots) {
            if (root.name == rule || root.bases.isEmpty() || !root.bases.all { it == act } || act !in model.transients) continue
            val seen = linkedSetOf<String>()
            val queue = ArrayDeque(roots.map { it.name }.filter { it != root.name })
            seen += queue
            while (queue.isNotEmpty()) {
                val next = queue.removeFirst()
                for (setOffRule in conditions.rules) {
                    if (setOffRule.name == root.name || setOffRule.name in seen || !firesOnCommit(setOffRule.decl) || !setsOffInCascade(next, setOffRule.name)) continue
                    seen += setOffRule.name
                    queue += setOffRule.name
                }
            }
            if (rule !in seen) out += root.name
        }
        return out
    }

    /** The rules that [chainOf] found for each rule, by the name of the rule. */
    private val chainByRule = KeptAnswers<String, Set<String>>()

    /** The rules that [cascadeOf] found for each rule, by the name of the rule. */
    private val cascadeByRule = KeptAnswers<String, Set<String>>()

    /**
     * Like [setsOff], but a rule whose trigger is about a transient act only (or a part that arrives with one) is never set off by the writes of another
     * rule, because such a record exists only in the commit of its arrival. The rule is set off only when [writer] creates records of that shape.
     */
    private fun setsOffInCascade(writer: String, target: String): Boolean {
        val targetRule = conditions.rules.first { it.name == target }
        val subject = targetRule.bases.singleOrNull()
        if (targetRule.bases.isNotEmpty() && targetRule.bases.all { it in model.transients } && !(subject != null && writes.creates.any { it.rule == writer && sameShape(subject, it.shapes) })) {
            return writer in writes.unresolvedRules
        }
        return setsOff(writer, target)
    }

    /** The rules that fire on commit and that the commit of [rule] sets off in the same transaction, and the rules that those set off, without [rule] itself. */
    private fun cascadeOf(rule: String): Set<String> = cascadeByRule.answerTo(rule) {
        val seen = linkedSetOf<String>()
        val queue = ArrayDeque(listOf(rule))
        while (queue.isNotEmpty()) {
            val next = queue.removeFirst()
            for (setOffRule in conditions.rules) {
                if (setOffRule.name in seen || !firesOnCommit(setOffRule.decl) || !setsOffInCascade(next, setOffRule.name)) continue
                seen += setOffRule.name
                queue += setOffRule.name
            }
        }
        seen - rule
    }

    /** The constraint whose proof is running, or null. See [RuleContext.tableau]. */
    private var proving: StoredRecordConstraint? = null

    /** The tableau for a state between commits without one constraint, by the number of the constraint that is left out. */
    private val betweenCommitsTableauWithout = KeptAnswers<Int, Tableau>()

    /** The tableau for the settled books without one constraint, by the number of the constraint that is left out. */
    private val settledTableauWithout = KeptAnswers<Int, Tableau>()

    private fun betweenCommitsWithout(number: Int) =
        betweenCommitsTableauWithout.answerTo(number) { Tableau(conditions, constraintUse = ConstraintUse.BETWEEN_COMMITS, excludedConstraints = setOf(number)) }

    private fun settledWithout(number: Int) =
        settledTableauWithout.answerTo(number) { Tableau(conditions, constraintUse = ConstraintUse.ALL, excludedConstraints = setOf(number)) }

    /** The rules that the commit of [rule] can set off in the same transaction, and the rules that those set off, without [rule] itself. */
    private fun chainOf(rule: String): Set<String> = chainByRule.answerTo(rule) {
        val seen = linkedSetOf<String>()
        val queue = ArrayDeque(listOf(rule))
        while (queue.isNotEmpty()) {
            val next = queue.removeFirst()
            for (setOffRule in conditions.rules) {
                if (setOffRule.name in seen || !firesOnCommit(setOffRule.decl) || !setsOff(next, setOffRule.name)) continue
                seen += setOffRule.name
                queue += setOffRule.name
            }
        }
        seen - rule
    }

    private fun firesOnCommit(decl: RuleDecl) = decl.preposition != "after" && decl.triggers.all { it == "commit" }

    /** A rule that writes, and a rule whose condition the writes may move. */
    private data class WriterAndTarget(val writer: String, val target: String)

    /** The answers of [setsOff], by the writing rule and the target rule. */
    private val setsOffAnswers = KeptAnswers<WriterAndTarget, Boolean>()

    /** Whether a write of [writer] can bring a record into the condition of [target], or take a record out, in the commit of [writer]. */
    private fun setsOff(writer: String, target: String): Boolean = setsOffAnswers.answerTo(WriterAndTarget(writer, target)) {
        val targetRule = conditions.rules.first { it.name == target }
        if (writer in writes.unresolvedRules) return@answerTo true
        val subject = targetRule.bases.singleOrNull() ?: return@answerTo true
        // A record that a rule creates was not a member before the commit, so the creation alone cannot make the record leave a refinement. A creation can still make another record leave
        // (a refinement that counts the created shape), and then the movement test below finds the creation.
        if (!targetRule.decl.trigger.exit && writes.creates.any { it.rule == writer && sameShape(subject, it.shapes) }) return@answerTo true
        if (targetRule.decl.trigger.exit && writes.deletes.any { it.rule == writer && sameShape(subject, it.shapes) }) return@answerTo true
        val moves = movement.moves(conditions.expanded(targetRule.condition)) ?: return@answerTo true
        moves.any { it.rule == writer }
    }

    private fun moversOfConstraint(constraint: StoredRecordConstraint): Set<String> =
        (movement.moves(constraint.expanded, constraint.base) ?: emptyList()).map { it.rule }.toSet()

    private fun moversOfReference(holder: velle.HoldingField): Set<String> =
        (writes.assigns.filter { it.field == holder.field && sameShape(holder.shape, it.shapes) }.map { it.rule } +
            writes.deletes.filter { sameShape(holder.shape, it.shapes) }.map { it.rule } +
            writes.unresolvedRules).toSet()

    // ── Advisory: a constraint that the rules already guarantee ─────────────

    // ── Facts that several rules keep together ──────────────────────────────

    /**
     * Turns this checker into the host of one round of the proof of facts (see [InvariantFacts]): the candidates [under] take the place of the constraints of the spec,
     * and [assumed] are the facts about the starting books. The bounds are given, so that no round searches for them again.
     */
    internal fun configureProof(under: List<Invariant>, assumed: List<ProvenInvariant>, given: ProvenBounds) {
        givenBounds = given
        facts = assumed
        settledTableau = null
        betweenTableau = null
        proofConstraints = under.mapIndexed { index, invariant -> StoredRecordConstraint(PROOF_NUMBER_BASE + index, invariant.text, invariant.base, invariant.forbidden, invariant) }
    }

    private val plainSettled by lazy { Tableau(conditions, constraintUse = ConstraintUse.ALL, provenBounds = bounds.proven) }

    /** The rules that read the settled books, which are the rules that can start a transaction. */
    private val startRules: List<String> by lazy { conditions.rules.map { it.name }.filter { RuleContext(it).booksRead } }
    private val startCover: Set<String> by lazy { startRules.toSet() + startRules.flatMap { cascadeOf(it) } }

    /** Whether the rule fires on commit and on a schedule, so that the commit firing is not part of any tree of consequences. */
    private fun firesBoth(rule: String): Boolean {
        val decl = conditions.rules.first { it.name == rule }.decl
        return decl.preposition != "after" && "commit" in decl.triggers && decl.triggers.any { it != "commit" }
    }

    /** The shapes whose records can enter the books from outside the rules: the arrival of an act or of a part, a shape that no rule creates, and the actors that a seed may put in. */
    private val outsideShapes: Set<String> by lazy {
        val arrivals = model.exposed + model.exposed.flatMap { model.closureShapes(it) }
        val actors = (model.exposed + model.transients).mapNotNull { model.actorOf(it) }.flatMap { setOf(it.shape) + model.basesOf(it.shape) }
        val created = writes.creates.flatMap { it.shapes }.toSet()
        (model.shapes.keys.filter { shape -> shapesNamed(shape).none { it in created } } + arrivals + actors).toSet()
    }

    private fun comesFromOutside(shape: String) = shapesNamed(shape).any { it in outsideShapes }

    /** The shorter first sentence of a reason, for a line in a list of reasons. */
    private fun brief(text: String) = text.trim().let { if (it.length > 1500) it.take(1500).substringBeforeLast(' ') + " ..." else it }

    /** Why the proof does not handle the candidate at all, or null. The candidate must read only its own record, the collections of records, and no clock. */
    private fun outOfScope(constraint: StoredRecordConstraint): String? {
        var clock = false
        var link: String? = null
        object : Rewriter() {
            override fun value(value: Value): Value {
                if (value == Now || value == Today) clock = true
                if (value is Field && value.of !is RecordValue && link == null) link = ConditionPrinter.value(value)
                return super.value(value)
            }
        }.condition(constraint.expanded)
        if (clock) return "the fact reads the clock, and the passing of time alone can break such a fact"
        link?.let { return "the fact reads $it, a field of another record through a link, which the proof does not follow" }
        if (writes.unresolvedRules.isNotEmpty()) return "the rule ${writes.unresolvedRules.first()} has a write that the tableau cannot resolve, so the write might change what the fact reads"
        return null
    }

    /**
     * The base case for records that no rule creates. A record that arrives with an act, or a record of a shape that no rule creates, or an actor that a seed puts in
     * the books, meets the constraints of the spec and nothing else, so the constraints must rule out the forbidden configuration for such a record. Another shape that
     * the fact reads and that can arrive from outside Velle makes the proof fail, because such an arrival can change what the fact reads.
     */
    private fun baseCaseReason(constraint: StoredRecordConstraint): String? {
        val read = collectionsOf(constraint.expanded).map { it.elementShape }.toSet()
        read.firstOrNull { it in model.transients }?.let { return "the fact reads the transient act $it, which is never kept" }
        read.firstOrNull { !sameShape(it, constraint.base) && comesFromOutside(it) }?.let { return "records of $it can come from outside the rules (an arriving act or part, a record that no rule creates, or a seeded actor), and such a record can change what the fact reads" }
        if (comesFromOutside(constraint.base)) {
            val verdict = plainSettled.canAllHold(constraint.base, listOf(constraint.expanded))
            if (verdict !is Verdict.Contradictory) return "records of ${constraint.base} can come from outside the rules, and the constraints of the spec do not rule out the forbidden configuration for such a record"
        }
        return null
    }

    private fun guardedReason(body: () -> String?): String? = try {
        body()
    } catch (exception: Unsupported) {
        "${exception.message}".trim()
    } catch (exception: RuntimeException) {
        "the tableau stopped with an error: ${exception.message}"
    }

    /** One round of the step over whole transactions for every candidate under test: null for a candidate that every start keeps, and otherwise the first reason. */
    internal fun transactionStep(): Map<Invariant, String?> =
        proofConstraints!!.associate { constraint -> constraint.invariant!! to guardedReason { startsReason(constraint) } }

    /** One round of the step over single commits: null for a candidate that the commit of every rule keeps, and otherwise the first reason. */
    internal fun commitStep(): Map<Invariant, String?> =
        proofConstraints!!.associate { constraint -> constraint.invariant!! to guardedReason { commitReason(constraint) } }

    private fun moversOf(constraint: StoredRecordConstraint): List<ConstraintMovement.Move> {
        val all = movement.moves(constraint.expanded, constraint.base) ?: throw Unsupported("The tableau cannot tell which rules move what the fact reads")
        all.firstOrNull { it.shape == "?" }?.let { throw Unsupported("The rule ${it.rule} has a write that the tableau cannot resolve, so the write might change what the fact reads") }
        return all.filterNot { harmless(constraint, it) }
    }

    private fun startsReason(constraint: StoredRecordConstraint): String? {
        outOfScope(constraint)?.let { return it }
        baseCaseReason(constraint)?.let { return it }
        val movers = moversOf(constraint).map { it.rule }.toSet()
        movers.firstOrNull { firesBoth(it) }?.let { return "the rule $it moves what the fact reads and fires on commit and on a schedule, and the tree of consequences does not follow its firing on commit" }
        (movers - startCover).firstOrNull()?.let { return "the rule $it moves what the fact reads, and no start of a transaction sets the rule off" }
        for (start in startRules) {
            val ctx = RuleContext(start)
            if (ctx.subject == null) {
                if (start in movers || cascadeOf(start).any { it in movers }) return "the rule $start has no single base shape, so the tableau cannot follow the rule"
                continue
            }
            val found = constraintFinding(ctx, constraint) ?: continue
            if (found.kind != RefusalKind.SAFE) return "a transaction that starts with the rule $start: ${found.kind.word}. ${brief(found.reason)}"
        }
        return null
    }

    private fun commitReason(constraint: StoredRecordConstraint): String? {
        outOfScope(constraint)?.let { return it }
        baseCaseReason(constraint)?.let { return it }
        val real = moversOf(constraint)
        for (rule in real.map { it.rule }.distinct()) {
            val ctx = RuleContext(rule)
            if (ctx.subject == null) return "the rule $rule has no single base shape, so the tableau cannot follow the rule"
            val found = answer(ctx, constraint.label, constraint, real.filter { it.rule == rule })
            if (found.kind != RefusalKind.SAFE) return "the commit of the rule $rule: ${found.kind.word}. ${brief(found.reason)}"
        }
        return null
    }

    /** The shapes whose records a rule reads in its trigger. */
    private fun shapesReadBy(rule: String): Set<String> {
        val resolvedRule = conditions.rules.first { it.name == rule }
        val out = linkedSetOf<String>()
        out += resolvedRule.bases
        val expanded = conditions.expanded(resolvedRule.condition)
        collectionsOf(expanded).forEach { out += it.elementShape }
        object : Rewriter() {
            override fun value(value: Value): Value {
                if (value is Field) out += value.owner
                return super.value(value)
            }
        }.condition(expanded)
        return out
    }

    private fun readsClock(rule: String): Boolean {
        var found = false
        object : Rewriter() {
            override fun value(value: Value): Value {
                if (value == Now || value == Today) found = true
                return super.value(value)
            }
        }.condition(conditions.expanded(conditions.rules.first { it.name == rule }.condition))
        return found
    }

    /**
     * The rules that fire only inside a transaction that one of the start rules began, in the first commit or later: a rule that fires on commit, reads no shape that
     * can come from outside the rules and no clock, and is set off only by writers that are themselves such rules or starts. A start that fires on commit and on a schedule is
     * left out, because the tree of consequences does not follow its commit firing.
     */
    private val drivenRules: Set<String> by lazy {
        val driven = startRules.filter { !firesBoth(it) }.toMutableSet()
        var grew = true
        while (grew) {
            grew = false
            for (resolvedRule in conditions.rules) {
                val name = resolvedRule.name
                if (name in driven || !firesOnCommit(resolvedRule.decl) || firesBoth(name) || resolvedRule.bases.singleOrNull() == null) continue
                if (shapesReadBy(name).any { comesFromOutside(it) } || readsClock(name)) continue
                val writers = conditions.rules.map { it.name }.filter { it != name && setsOffInCascade(it, name) }
                if (writers.isEmpty() || writers.any { it !in driven }) continue
                driven += name
                grew = true
            }
        }
        driven
    }

    /**
     * A rule that reads a state between commits is asked once, with only the facts that every commit keeps. A fact that only a whole transaction keeps can be broken in that state.
     * The finding of such a rule is safe in a larger sense when every transaction that can fire the rule starts with a rule whose tree of consequences (which includes the rule) is
     * safe against the same constraint, with the facts as facts about the starting books. The tree follows each firing of the rule inside such a transaction, so no firing
     * of the rule can end the transaction in the forbidden state. A rule that some arrival, some record from outside the rules, or the clock can set off is left alone.
     */
    private fun deriveFromStarts(findings: List<RefusalFinding>): List<RefusalFinding> {
        val starts = startRules.filter { !firesBoth(it) }.toSet()
        val byPair = findings.groupBy { it.rule to it.constraint }
        return findings.map { finding ->
            if (finding.kind != RefusalKind.REFUSED_AT_END && finding.kind != RefusalKind.COULD_NOT_TELL) return@map finding
            if (finding.rule in startRules || finding.rule !in drivenRules) return@map finding
            val constraint = storedRecordConstraints.firstOrNull { it.label == finding.constraint } ?: return@map finding
            val driving = starts.filter { finding.rule in cascadeOf(it) }
            if (driving.isEmpty()) return@map finding
            if (!driving.all { start -> byPair[start to constraint.label].orEmpty().all { it.kind == RefusalKind.SAFE } }) return@map finding
            RefusalFinding(finding.rule, finding.constraint, finding.write, RefusalKind.SAFE,
                "The rule reads a state between commits, so the facts that only a whole transaction keeps do not hold there. Every transaction that fires the rule starts with " +
                    "${driving.sorted().joinToString(", ")}, and the tree of consequences of each such start, which includes the firing of this rule, never ends in the forbidden configuration, " +
                    "given the facts about the books at the start of the transaction.", readState = finding.readState)
        }
    }

    /** The constraints and the writes against gates for which the checker found no safe answer, as the places to look for facts. */
    private fun failuresOf(findings: List<RefusalFinding>): List<FailedConstraint> {
        val seen = linkedSetOf<String>()
        for (finding in findings) {
            val open = finding.kind == RefusalKind.COULD_NOT_TELL || finding.kind == RefusalKind.ERROR || finding.kind == RefusalKind.SCHEDULED_ERROR ||
                (finding.kind == RefusalKind.REFUSED_AT_END && finding.attention == Attention.DEPENDS_ON_BOOKS)
            if (open) seen += finding.constraint
        }
        return storedRecordConstraints.filter { it.label in seen }.map { constraint ->
            FailedConstraint(constraint.label, constraint.base, constraint.expanded, conditions.constraints[constraint.number - 1].condition, relevantRules(constraint))
        }
    }

    private val failedGates = mutableListOf<FailedGate>()
    private var searchGates = true

    // ── Writes against `undeletable` and `frozen` ───────────────────────────

    private val searchEngine by lazy { WitnessSearch(conditions, searchBounds) }
    private val membership by lazy { Evaluator(conditions) }

    /** The names that the rule body gives to the records that the rule creates, which are new in the commit and so were never members before it. */
    private fun creationAliases(items: List<BodyItem>): Set<String> = buildSet {
        for (item in items) when (item) {
            is Creation -> item.alias?.let { add(it) }
            is ForEach -> addAll(creationAliases(item.body))
            else -> {}
        }
    }

    /**
     * Asks, for every delete of a rule and every `undeletable` refinement, and for every assignment of a rule and every refinement that freezes the field, whether the
     * firing can happen while the written record is a member. Both gates are strict (see WriteGates.kt): one firing that meets a member is an error, even when other
     * firings write harmlessly, because the gate limits what the rules may do, and no act is refused into a state that the gate describes.
     *
     * The question for the tableau is whether the trigger of the rule can hold together with membership of the written record in the refinement, in the state that
     * the firing reads. Membership is judged in that state alone, so the tree of consequences is not needed. A contradiction makes the write safe. Anything else is
     * a suspected error, and the witness rule applies as for every error: the finding is an error only when the witness search finds a sequence of transactions from
     * empty books that reaches a state in which the rule fires on a member.
     */
    private fun gateFindings(): List<GateFinding> {
        val declared = gatesOf(model)
        if (declared.isEmpty()) return emptyList()
        val out = mutableListOf<GateFinding>()
        for (rule in conditions.rules) {
            val ctx = RuleContext(rule.name)
            if (ctx.subject == null) continue
            val made = creationAliases(ctx.decl.body)
            for (deletion in ctx.body.deletes) {
                val text = "the deletion of ${Printer.expr(deletion.item.target)}"
                if (deletion.item.target.root in made) continue
                val gates = declared.filter { it.kind == GateKind.UNDELETABLE }
                val fromWrites = writes.deletes.filter { write -> write.rule == ctx.name && write.written == Printer.expr(deletion.item.target) }.flatMap { write -> write.shapes }.toSet()
                out += askGates(ctx, text, null, gates) { ctx.value(deletion.item.target) } ?: unresolvedGate(ctx, text, null, gates, fromWrites)
            }
            for (assignment in ctx.body.assigns) {
                val (prefix, field) = splitTarget(assignment.item)
                val text = "the assignment ${Printer.expr(assignment.item.target)}"
                if (prefix.root in made) continue
                val gates = declared.filter { it.freezes(field) }
                val fromWrites = writes.assigns.filter { write -> write.rule == ctx.name && write.written == Printer.expr(assignment.item.target) }.flatMap { write -> write.shapes }.toSet()
                out += askGates(ctx, text, field, gates) { ctx.value(prefix) } ?: unresolvedGate(ctx, text, field, gates, fromWrites)
            }
        }
        return out
    }

    /**
     * One question for each gate in [gates] that applies to the shape of the written record. Returns null when the target cannot be read as a record
     * ([target] throws), so that the caller can report the write as one that the tableau cannot follow.
     */
    private fun askGates(ctx: RuleContext, text: String, field: String?, gates: List<GateDecl>, target: () -> Value): List<GateFinding>? {
        val value = try { target() } catch (exception: RuntimeException) { return null }
        val shape = shapeOf(value) ?: return null
        val out = mutableListOf<GateFinding>()
        for (gate in gates) {
            if (!sameShape(shape, shapesNamed(gate.refinement))) continue
            if (model.isStaticUnion(gate.refinement)) continue
            out += askGate(ctx, gate, text, field, value)
        }
        return out
    }

    /** A write whose target the tableau cannot read as a record, against the gates that apply to the shapes that the write may reach. The witness search may still confirm an error. */
    private fun unresolvedGate(ctx: RuleContext, text: String, field: String?, gates: List<GateDecl>, shapes: Set<String>): List<GateFinding> =
        gates.filter { gate -> shapes.any { sameShape(it, shapesNamed(gate.refinement)) } }.map { gate ->
            val why = "The tableau cannot follow the record that this write reaches (a record named inside a `for each` block, or a path that the tableau does not resolve), so the tableau cannot ask whether the trigger of the rule can hold together with membership."
            settle(ctx, gate, text, field, null, why)
        }

    private fun askGate(ctx: RuleContext, gate: GateDecl, text: String, field: String?, target: Value): GateFinding {
        val member = conditions.expanded(InRefinement(target, gate.refinement))
        val parts = ctx.triggerParts + member
        val verdict = try {
            askArriving(ctx, parts, arriving.facts(ctx.name, parts), trusted = false)
        } catch (exception: RuntimeException) {
            Verdict.CouldNotTell("the tableau stopped with an error: ${exception.message}")
        }
        if (verdict !is Verdict.Contradictory && target is RecordValue && target.record is Subject && !ctx.decl.trigger.exit) {
            failedGates += FailedGate(ctx.name, ctx.subject!!, gate.refinement, ctx.triggerParts, member)
        }
        return when (verdict) {
            is Verdict.Contradictory -> GateFinding(ctx.name, gate.kind, gate.refinement, text, field, GateAnswer.SAFE,
                "The trigger of the rule cannot hold together with membership in ${gate.refinement}, in the state that the firing reads. ${verdict.explanation.lastOrNull().orEmpty()}")
            is Verdict.Possible -> settle(ctx, gate, text, field, verdict.sketch.example ?: verdict.sketch.unchecked?.example,
                "The trigger of the rule can hold together with membership in ${gate.refinement}.", sketch = verdict.sketch.toString(), tableauPossible = true,
                cases = questionCases(ctx, ctx.triggerParts.size, parts, arriving.facts(ctx.name, parts)))
            is Verdict.NoClashFound -> settle(ctx, gate, text, field, verdict.sketch.example ?: verdict.sketch.unchecked?.example,
                "The tableau found no clash between the trigger of the rule and membership in ${gate.refinement}, but the tableau does not reason exactly about ${verdict.opaque.take(3).joinToString("; ")}.", sketch = verdict.sketch.toString())
            is Verdict.CouldNotTell -> settle(ctx, gate, text, field, null, "The tableau stopped: ${verdict.why}.")
        }
    }

    /** Applies the witness rule to a write that the tableau did not prove safe. */
    private fun settle(
        ctx: RuleContext, gate: GateDecl, text: String, field: String?, example: Example?, said: String,
        sketch: String? = null, tableauPossible: Boolean = false, cases: RefusedCases? = null,
    ): GateFinding = settleGate(ctx, gate, text, field, example, said, sketch, tableauPossible).let { if (cases == null) it else it.copy(refusedCases = cases) }

    private fun settleGate(
        ctx: RuleContext, gate: GateDecl, text: String, field: String?, example: Example?, said: String,
        sketch: String? = null, tableauPossible: Boolean = false,
    ): GateFinding {
        val gateWord = if (gate.kind == GateKind.UNDELETABLE) "deletes a record that is a member of ${gate.refinement}" else "writes the frozen field ${field} of a record that is a member of ${gate.refinement}"
        if (witness == null || !searchGates) {
            return if (tableauPossible) GateFinding(ctx.name, gate.kind, gate.refinement, text, field, GateAnswer.ERROR, "$said The rule $gateWord when its trigger holds, and the witness search was not asked to confirm that a firing can happen.", example = sketch)
            else GateFinding(ctx.name, gate.kind, gate.refinement, text, field, GateAnswer.COULD_NOT_TELL, said, example = sketch)
        }
        val scheduled = isScheduled(ctx.decl)
        val bases = shapesNamed(gate.refinement)
        val target = WitnessTarget.forWrite(ctx.name, gate.refinement, field, { shape -> sameShape(shape, bases) }) { books, id, name ->
            membership.holds(books, id, conditions.expanded(conditions.refinement(name)!!.condition))
        }
        val result = try {
            searchEngine.search(target, example, scheduled, ctx.name)
        } catch (exception: RuntimeException) {
            WitnessResult.CannotSearch("the search stopped: ${exception.message ?: exception.javaClass.simpleName}", 0)
        }
        if (result is WitnessResult.Found) {
            return GateFinding(ctx.name, gate.kind, gate.refinement, text, field, GateAnswer.ERROR,
                "$said The rule $gateWord, and the witness shows a sequence of transactions from empty books that reaches the firing. " +
                    if (gate.kind == GateKind.UNDELETABLE) "A record in an undeletable refinement may not be deleted by any rule." else "A frozen field may not be written by any rule while the record is a member.",
                example = sketch, search = result)
        }
        val stop = when (result) {
            is WitnessResult.NoWitness -> "the search found none (the search stopped at ${result.bound}, having expanded ${result.states} states)"
            is WitnessResult.CannotSearch -> "the search could not run (${result.reason})"
            is WitnessResult.Found -> "a witness was found"
        }
        return GateFinding(ctx.name, gate.kind, gate.refinement, text, field, GateAnswer.COULD_NOT_TELL,
            "The tableau suspects an error: the rule $gateWord when its trigger holds. $said The checker reports an error only when the witness search finds a sequence of transactions from empty books " +
                "that reaches a state in which the rule fires on a member, and $stop. The books of the tableau may be a state that no act and no rule can produce, so the spec is allowed.",
            suspected = true, example = sketch, search = result)
    }

    // ── A required field that a selection may leave empty ───────────────────

    /** Whether the search for a witness runs for the fills. The first pass over the fills, which only finds the candidates for facts, turns it off. */
    private var searchFills = true
    private val failedFills = mutableListOf<FailedFill>()

    /** A rule that names a schedule is held to the strict test, because no act waits for the answer and the failed firing comes back at every tick. A rule with only `after commit` gets the normal test, since the caller is told on the result of the act. */
    private fun strictRule(decl: RuleDecl) = isScheduled(decl)

    /** The required fields that the rule fills with a selection, in a creation (a `from` block or a field `initially`) or in an assignment. A fill that the checker cannot follow has [Fill.unknown] set. */
    private fun fillsOf(ctx: RuleContext): List<Fill> {
        val out = mutableListOf<Fill>()
        fun add(target: String, field: String, text: String, value: Value) {
            when (val absence = absenceOf(value)) {
                is Absence.Never -> {}
                is Absence.When -> out += Fill(ctx.name, target, field, text, absence.condition, null)
                is Absence.Unknown -> out += Fill(ctx.name, target, field, text, null, absence.why)
            }
        }
        for (statement in ctx.body.creates) {
            val creation = statement.item
            if (creation.forExpr != null) continue
            val members = runCatching { model.membersOf(creation.shape) }.getOrNull() ?: continue
            val given = linkedMapOf<String, Value>()
            for (field in creation.fields) runCatching { ctx.value(field.value) }.getOrNull()?.let { given[field.name] = it }
            val target = "the ${creation.shape} record that ${ctx.name} creates"
            for (field in creation.fields) {
                val info = members[field.name] ?: continue
                if (!requiredStored(info)) continue
                val givenValue = given[field.name] ?: continue
                add(target, field.name, "the creation of a ${creation.shape} record fills ${field.name} with ${Printer.expr(field.value)}", givenValue)
            }
            for (info in members.values) {
                if (info.name in given || info.name in creation.fields.map { it.name } || !requiredStored(info) || info.timestamp || info.actor || info.captured) continue
                val declared = model.shapes[info.owner]?.members?.filterIsInstance<StoredProp>()?.firstOrNull { it.name == info.name }
                val initially = declared?.initially ?: continue
                val defaultValue = runCatching { conditions.writtenValue(initially, creation.shape) }.getOrNull() ?: continue
                if (defaultValue.unresolvedReasons().isNotEmpty()) continue
                val read = readInCreation(defaultValue, creation.shape, given)
                val text = "the creation of a ${creation.shape} record starts ${info.name} with `initially ${Printer.expr(initially)}`"
                if (read == null) {
                    if (absenceOf(defaultValue) !is Absence.Never) out += Fill(ctx.name, target, info.name, text, null, "the default reads the new record in a way that the checker does not follow")
                } else add(target, info.name, text, read)
            }
        }
        for (statement in ctx.body.assigns) {
            val assignment = statement.item
            if (statement.inLoop || assignment.filter != null) continue
            val (prefix, field) = splitTarget(assignment)
            val record = runCatching { ctx.value(prefix) }.getOrNull() ?: continue
            val shape = shapeOf(record) ?: continue
            val info = runCatching { model.membersOf(shape)[field] }.getOrNull() ?: continue
            if (!requiredStored(info)) continue
            val assignedValue = runCatching { ctx.value(assignment.value) }.getOrNull() ?: continue
            add("the record that ${Printer.expr(prefix)} names", field, "the assignment ${Printer.expr(assignment.target)} = ${Printer.expr(assignment.value)}", assignedValue)
        }
        return out
    }

    /** Whether a member is a stored field that must hold a value: it is not declared optional (or is declared `? initially required`), and it is not derived, a collection, or a transient field. */
    private fun requiredStored(info: velle.MemberInfo): Boolean {
        if (info.derived != null || info.inverse != null || info.transient || info.type is VType.Coll || info.type is VType.CollS || info.type == VType.Id) return false
        val declared = model.shapes[info.owner]?.members?.filterIsInstance<StoredProp>()?.firstOrNull { it.name == info.name } ?: return false
        return info.type !is VType.Optional || declared.initiallyRequired
    }

    /** What the tableau decided about one fill, before the witness rule. */
    private class FillDecision(
        val kind: Kind,
        val reason: String,
        val example: Example? = null,
        val sketch: String? = null,
        /** The inputs for which the selection is empty, described as conditions (only for a rule that reads the settled books). */
        val cases: RefusedCases? = null,
        /** True when every firing fails, false when some firing succeeds, null when the tableau could not tell. */
        val every: Boolean? = null,
        /** False when the failing state comes from a weaker question than the standard of the refusal analysis (a state between commits of a rule that no start is known to drive). */
        val sound: Boolean = true,
        /** The words of the transaction that fails, for the report. */
        val path: String = "",
        /** The start of the failing transaction when that start names a schedule, so that the fill is held to the strict test. */
        val strictStart: String? = null,
        /** The start of the failing transaction, whatever kind of start it is, for the wording of the neutral answer. */
        val failingStart: String? = null,
    ) {
        enum class Kind { SAFE, FAILS, UNKNOWN }
    }

    private fun fillFindings(): List<RequiredFieldFinding> {
        val out = mutableListOf<RequiredFieldFinding>()
        for (rule in conditions.rules) {
            val ctx = RuleContext(rule.name)
            if (ctx.subject == null) continue
            for (fill in fillsOf(ctx)) out += askFill(ctx, fill)
        }
        return out
    }

    private fun askFill(ctx: RuleContext, fill: Fill): RequiredFieldFinding {
        var cases: RefusedCases? = null
        fun finding(answer: FillAnswer, reason: String, example: String? = null, suspected: FillAnswer? = null, search: WitnessResult? = null) =
            RequiredFieldFinding(ctx.name, fill.target, fill.field, fill.text, answer, reason, suspected, example, search, cases)
        val absent = fill.absent ?: return finding(FillAnswer.COULD_NOT_TELL, "The checker does not follow this value: ${fill.unknown}.")
        val decision = try {
            decideFill(ctx, absent)
        } catch (exception: Unsupported) {
            FillDecision(FillDecision.Kind.UNKNOWN, "${exception.message}.".replace("..", "."))
        } catch (exception: RuntimeException) {
            FillDecision(FillDecision.Kind.UNKNOWN, "The tableau stopped with an error: ${exception.message}.")
        }
        cases = decision.cases
        if (decision.kind != FillDecision.Kind.SAFE && !inProof) {
            val forbidden = and(listOf(ctx.trigger, absent))
            failedFills += FailedFill(ctx.name, ctx.subject!!, forbidden, "never (${ctx.subject} where ${ConditionPrinter.inline(forbidden)})")
        }
        when (decision.kind) {
            FillDecision.Kind.SAFE -> return finding(FillAnswer.SAFE, decision.reason)
            FillDecision.Kind.UNKNOWN -> return finding(FillAnswer.COULD_NOT_TELL, decision.reason)
            FillDecision.Kind.FAILS -> {}
        }
        val strictStart = decision.strictStart
        val strict = strictRule(ctx.decl) || strictStart != null
        val everyFails = decision.every == true
        val errorKind = when {
            strict -> FillAnswer.SCHEDULED_ERROR
            everyFails -> FillAnswer.ERROR
            else -> null
        }
        val neutral = FillAnswer.REFUSED_AT_END
        val afterStart = decision.failingStart?.let { RuleContext(it).decl.preposition == "after" } == true
        val consequence = if (strictStart != null) {
            "The transaction is started by the schedule rule $strictStart. No act waits for the answer. The whole transaction is undone, so the records that the transaction would store are not kept, and the start fails again at its next try."
        } else if (strict) {
            "The rule names a schedule, so no act waits for the answer: the record that set the rule off stays, and the firing fails again at the next tick."
        } else if (ctx.decl.preposition == "after" || afterStart) {
            "The firing is part of a transaction that ${if (ctx.decl.preposition == "after") "the rule ${ctx.name}, which fires after commit," else "the rule ${decision.failingStart}, which fires after commit,"} starts. That transaction is undone. The commit of the act is kept, and the result of the act reports the failure."
        } else "The firing is part of the transaction of an act, so the commit is undone and the act comes back refused."
        val said = "${decision.reason} $consequence"
        if (witness == null || !searchFills) {
            val answer = errorKind ?: neutral
            return finding(answer, said, decision.sketch)
        }
        val scheduled = isScheduled(ctx.decl)
        val result = try {
            // The example of the tableau guides the search toward the records that the example holds, which can lead away from a short sequence that needs no such record. The search
            // therefore tries without the guide first, and then with the guide.
            val target = WitnessTarget.forFill(ctx.name, fill.field)
            searchEngine.search(target, null, scheduled, ctx.name).takeIf { it is WitnessResult.Found }
                ?: searchEngine.search(target, decision.example, scheduled, ctx.name)
        } catch (exception: RuntimeException) {
            WitnessResult.CannotSearch("the search stopped: ${exception.message ?: exception.javaClass.simpleName}", 0)
        }
        if (result is WitnessResult.Found) {
            return finding(errorKind ?: neutral, said, decision.sketch, search = result)
        }
        val stop = when (result) {
            is WitnessResult.NoWitness -> "the search found none (the search stopped at ${result.bound}, having expanded ${result.states} states)"
            is WitnessResult.CannotSearch -> "the search could not run (${result.reason})"
            is WitnessResult.Found -> "a witness was found"
        }
        if (errorKind == null && decision.sound) return finding(neutral, said, decision.sketch, search = result)
        val suspect = errorKind ?: neutral
        return finding(FillAnswer.COULD_NOT_TELL,
            "The tableau suspects that the firing can fail (${suspect.word}). $said The checker reports ${if (errorKind != null) "an error" else "this answer"} only when the witness search finds a sequence of transactions from empty books " +
                "that reaches a failing firing, and $stop. The books of the tableau may be a state that no act and no rule can produce, so the spec is allowed.",
            decision.sketch, suspected = suspect, search = result)
    }

    /** Asks whether the rule can fire while the selection is empty in the state that the firing reads. */
    private fun decideFill(ctx: RuleContext, absent: Condition): FillDecision {
        if (ctx.booksRead) {
            if (ctx.decl.trigger.exit) throw Unsupported("The rule fires when a record leaves a state or is deleted, so the first firing has no state to read")
            return decideDirect(ctx, absent)
        }
        // A rule that reads a state between commits: the questions about any state of a transaction come first, with only what every commit keeps.
        val parts = ctx.triggerParts + absent
        val between = try { askArriving(ctx, parts, arriving.facts(ctx.name, parts), trusted = false) } catch (exception: RuntimeException) { Verdict.CouldNotTell("the tableau stopped with an error: ${exception.message}") }
        if (between is Verdict.Contradictory) {
            return FillDecision(FillDecision.Kind.SAFE, "The trigger of the rule cannot hold together with an empty selection in any state of a transaction, given what every commit keeps. ${between.explanation.lastOrNull().orEmpty()}")
        }
        if (ctx.name in drivenRules) return decideThroughStarts(ctx, absent)
        return when (between) {
            is Verdict.Possible -> FillDecision(FillDecision.Kind.FAILS, "The rule reads a state between commits, and no start of a transaction is known to be the only way to set the rule off, so the question is asked about any state between commits. The trigger of the rule can hold together with an empty selection.",
                example = between.sketch.example ?: between.sketch.unchecked?.example, sketch = between.sketch.toString(), every = null, sound = false)
            is Verdict.NoClashFound -> FillDecision(FillDecision.Kind.FAILS, "The rule reads a state between commits, and the tableau found no clash between the trigger of the rule and an empty selection, but the tableau does not reason exactly about ${between.opaque.take(3).joinToString("; ")}.",
                example = between.sketch.example ?: between.sketch.unchecked?.example, sketch = between.sketch.toString(), every = null, sound = false)
            is Verdict.CouldNotTell -> FillDecision(FillDecision.Kind.UNKNOWN, "The tableau stopped: ${between.why}.")
            is Verdict.Contradictory -> error("handled above")
        }
    }

    /** A rule that reads the settled books (an arrival, a schedule, or `after commit`): the question is about the settled books and the arriving record. */
    private fun decideDirect(ctx: RuleContext, absent: Condition): FillDecision {
        val parts = ctx.triggerParts + absent
        val verdict = askArriving(ctx, parts, arriving.facts(ctx.name, parts), trusted = false)
        return when (verdict) {
            is Verdict.Contradictory -> FillDecision(FillDecision.Kind.SAFE, "The trigger of the rule cannot hold together with an empty selection in the state that the firing reads. ${verdict.explanation.lastOrNull().orEmpty()}")
            is Verdict.CouldNotTell -> FillDecision(FillDecision.Kind.UNKNOWN, "The tableau stopped: ${verdict.why}.")
            is Verdict.NoClashFound -> FillDecision(FillDecision.Kind.FAILS, "The tableau found no clash between the trigger of the rule and an empty selection, but the tableau does not reason exactly about ${verdict.opaque.take(3).joinToString("; ")}.",
                example = verdict.sketch.example ?: verdict.sketch.unchecked?.example, sketch = verdict.sketch.toString(), sound = false)
            is Verdict.Possible -> {
                val good = ctx.triggerParts + normalize(Not(absent))
                val succeeds = try { askArriving(ctx, good, arriving.facts(ctx.name, good), trusted = true) } catch (exception: RuntimeException) { Verdict.CouldNotTell("the tableau stopped with an error: ${exception.message}") }
                val every = when (succeeds) { is Verdict.Contradictory -> true; is Verdict.Possible -> false; else -> null }
                FillDecision(FillDecision.Kind.FAILS, "The trigger of the rule can hold together with an empty selection in the state that the firing reads. " +
                    when (every) { true -> "No firing finds a match, so every firing fails."; false -> "Some other firing finds a match."; null -> "The tableau could not tell whether some firing finds a match." },
                    example = verdict.sketch.example ?: verdict.sketch.unchecked?.example, sketch = verdict.sketch.toString(), every = every,
                    cases = questionCases(ctx, ctx.triggerParts.size, parts, arriving.facts(ctx.name, parts)))
            }
        }
    }

    /** One firing of the rule in the tree of a start, with the answer to "can the selection be empty here" and, asked only when needed, "can the selection match here". */
    private class FireAnswer(val words: String, val fails: Verdict, matchQuestion: () -> Verdict) {
        /** The start of the transaction whose tree holds this firing. */
        var start: String = ""
        val matches: Verdict by lazy(matchQuestion)
    }

    /**
     * A rule that fires inside a transaction that one of the start rules began. Every way to fire the rule goes through the tree of consequences of a start that can set it off,
     * the same closure that [deriveFromStarts] relies on, so the state that the firing reads is the settled books of the start with the commits before the firing applied.
     */
    private fun decideThroughStarts(ctx: RuleContext, absent: Condition): FillDecision {
        val starts = startRules.filter { !firesBoth(it) && ctx.name in cascadeOf(it) }
        if (starts.isEmpty()) throw Unsupported("No start of a transaction is known to set the rule off")
        val movers = (movement.moves(and(listOf(ctx.trigger, absent))) ?: throw Unsupported("The tableau cannot tell which rules move what the rule reads")).map { it.rule }.toSet()
        val rel = closeRelevant(movers + ctx.name)
        val answers = mutableListOf<FireAnswer>()
        val cuts = mutableListOf<String>()
        for (start in starts) {
            val tree = firingTree(RuleContext(start), ctx, absent, rel)
            tree.first.forEach { it.start = start }
            answers += tree.first
            cuts += tree.second
        }
        // A failing firing under a start that names a schedule comes first, because that start is held to the strict test.
        val failing = answers.firstOrNull { it.fails is Verdict.Possible && isScheduled(RuleContext(it.start).decl) } ?: answers.firstOrNull { it.fails is Verdict.Possible }
        val undecided = answers.filter { it.fails !is Verdict.Contradictory && it.fails !is Verdict.Possible }
        if (failing == null) {
            if (cuts.isEmpty() && undecided.isEmpty()) {
                return FillDecision(FillDecision.Kind.SAFE,
                    if (answers.isEmpty()) "No transaction that starts with ${starts.sorted().joinToString(", ")} fires the rule, on any path through the consequences."
                    else "In every transaction that starts with ${starts.sorted().joinToString(", ")}, the selection is never empty when the rule fires: on each of the ${answers.size} ${if (answers.size == 1) "path" else "paths"} through the consequences, " +
                        "the trigger of the rule and an empty selection cannot hold together, given the facts about the books at the start of the transaction.")
            }
            val why = (undecided.map { "On the path where ${it.words}, the tableau could not decide." } + cuts.map { "A path is cut: $it." }).joinToString(" ")
            return FillDecision(FillDecision.Kind.UNKNOWN, why)
        }
        val found = failing.fails as Verdict.Possible
        val matchAnswers = answers.map { it.matches }
        val every = when {
            undecided.isNotEmpty() || cuts.isNotEmpty() -> null
            matchAnswers.any { it is Verdict.Possible } -> false
            matchAnswers.all { it is Verdict.Contradictory } -> true
            else -> null
        }
        return FillDecision(FillDecision.Kind.FAILS,
            "On the path where ${failing.words}, the trigger of the rule can hold together with an empty selection in the state that the firing reads. " +
                when (every) { true -> "No path finds a match, so every firing fails."; false -> "Some path finds a match."; null -> "The tableau could not tell whether every firing fails." },
            example = found.sketch.example ?: found.sketch.unchecked?.example, sketch = found.sketch.toString(), every = every, path = failing.words,
            strictStart = failing.start.takeIf { isScheduled(RuleContext(it).decl) }, failingStart = failing.start)
    }

    /** Reads [condition], which is written about the record that a rule fires for, in [state], for the record that [candidate] names. */
    private fun lowerFor(candidate: Candidate, state: StateMap, condition: Condition): Condition = when (candidate) {
        is Existing -> lower(state, Expansion.Substituter(candidate.record).condition(condition))
        is NewOne -> lower(state, condition, candidate.index, subjectIsNew = true)
    }

    /** Whether a decision can lead to a firing of [target], directly or through the rules that it sets off. */
    private fun leadsTo(decision: Decision, target: String) = decision.rule == target || target in cascadeOf(decision.rule)

    /**
     * The tree of consequences of the start [start], followed for the firings of [target]. At each firing of [target] the tree asks whether the trigger and an empty
     * [failure] can hold together in the state that the firing reads. The result holds one answer for each firing of [target] on some path, and the paths that were cut where
     * a firing of [target] might still follow. A cut that cannot lead to a firing of [target] is dropped, because no later firing of the rule depends on it.
     */
    private fun firingTree(start: RuleContext, target: RuleContext, failure: Condition, rel: Set<String>): Pair<List<FireAnswer>, List<String>> {
        if (start.decl.trigger.exit) throw Unsupported("The rule ${start.name} fires when a record leaves a state or is deleted, so the first firing has no state to read")
        val subject = RecordValue(Subject(start.subject!!))
        val first = effectsOf(start, Existing(subject), emptyState)
        val afterFirst = first.applyTo(emptyState)
        val decisions = consequencesOf(start, first, emptyState, afterFirst, 1, rel).toMutableList()
        val siblings = if (!isScheduled(start.decl)) arrivalSiblings(start, rel) else emptyList()
        for (sibling in siblings) decisions += Decision(sibling, Existing(subject), null, emptyState, 1)
        val answers = mutableListOf<FireAnswer>()
        val cuts = mutableListOf<String>()
        val work = ArrayDeque<Node>()
        work.addFirst(Node(afterFirst, emptyList(), decisions, listOf("${start.name} fires for the record that the rule is about"), first.planned))
        var count = 0
        while (work.isNotEmpty()) {
            if (count > pathCap) throw Unsupported("The tree has more than $pathCap paths, and the tree stops at that bound")
            val node = work.removeFirst()
            val decision = node.stack.firstOrNull()
            if (decision == null) { count++; continue }
            val rest = node.stack.drop(1)
            fun cut(words: List<String>, why: String, relevant: Boolean) {
                if (!relevant) return
                count++
                cuts += "${words.joinToString("; ")}: $why"
            }
            val rule = RuleContext(decision.rule)
            val who = describe(decision.candidate, if (decision.candidate is NewOne) decision.after else node.state, subject)
            val reachesTarget = leadsTo(decision, target.name) || rest.any { leadsTo(it, target.name) }
            val fires = try {
                firesOf(decision, rule)
            } catch (unsupported: Unsupported) {
                cut(node.words + "${decision.rule} could fire for $who", "${unsupported.message}", reachesTarget)
                continue
            }
            val fireOk = ask(start, node.facts + fires, trusted = false) !is Verdict.Contradictory
            val noFireOk = ask(start, node.facts + normalize(Not(fires)), trusted = false) !is Verdict.Contradictory
            if (noFireOk) work.addFirst(Node(node.state, node.facts + normalize(Not(fires)), rest, node.words + "${decision.rule} does not fire for $who", node.planned))
            if (!fireOk) continue
            val fireWords = node.words + "${decision.rule} fires for $who"
            if (decision.depth > depthBound) {
                cut(fireWords, "${decision.rule} could fire for $who as commit ${decision.depth} of the cascade, and the tree follows at most $depthBound commits", reachesTarget)
                continue
            }
            if (decision.rule == target.name) {
                val empty = try {
                    lowerFor(decision.candidate, node.state, failure)
                } catch (unsupported: Unsupported) {
                    cut(fireWords, "${unsupported.message}", true)
                    continue
                }
                val facts = node.facts + fires
                answers += FireAnswer(fireWords.joinToString("; "), ask(start, facts + empty, trusted = false)) { ask(start, facts + normalize(Not(empty)), trusted = true) }
            }
            try {
                val commit = effectsOf(rule, decision.candidate, node.state)
                val next = commit.applyTo(node.state)
                val more = consequencesOf(rule, commit, node.state, next, decision.depth, rel)
                work.addFirst(Node(next, node.facts + fires, more + rest, fireWords, node.planned + commit.planned))
            } catch (unsupported: Unsupported) {
                val later = rest.any { leadsTo(it, target.name) } || (if (decision.rule == target.name) target.name in cascadeOf(target.name) else leadsTo(decision, target.name))
                cut(fireWords, "${unsupported.message}", later)
            }
        }
        return answers to cuts
    }

    /**
     * Finds the constraints that hold in every settled state because of the rules alone. The proof is an induction over the commits of the transactions.
     *
     * - Base: no record of the constrained shape S exists when the system starts. Every record of S then comes from a rule, so S must have a creator,
     *   S must not be an act (the system takes in a kept act from outside), and S must not arrive as a part of an act's closure (which also comes from
     *   outside). A shape that nothing in Velle creates holds records that only the constraints promise, and no rule can speak for those records.
     * - Step: every write of every rule that can move the constraint is safe in the sense of [answer], and that includes the creation of a record of S,
     *   which [ConstraintMovement.moves] counts when it is given the base shape. The state before the write may meet the constraint, since the step
     *   assumes the constraint there. The state after the write may not, and the proof never states the constraint about the written state: the written
     *   state is described from the state before the write, and a rule that reads a state between commits does not use the constraint at all (see [RuleContext.tableau]).
     *
     * An answer of "could not tell" for any rule, and a write that [ConstraintMovement] cannot place, gives no advisory and a note.
     */
    private fun findGuaranteed(out: MutableList<GuaranteedConstraint>, notes: MutableList<AdvisoryNote>) {
        val arrivals = model.exposed + model.exposed.flatMap { model.closureShapes(it) }
        for (constraint in storedRecordConstraints) {
            val shapes = shapesNamed(constraint.base)
            if (shapes.any { it in model.exposed || it in model.transients || it in arrivals }) continue
            val creators = writes.creates.filter { sameShape(constraint.base, it.shapes) }.map { it.rule }.distinct()
            if (creators.isEmpty()) continue
            try {
                guarantee(constraint, creators)?.let { out += it }
            } catch (exception: Unsupported) {
                notes += AdvisoryNote(constraint.label, "${exception.message}.".replace("..", "."))
            }
        }
    }

    private fun guarantee(constraint: StoredRecordConstraint, creators: List<String>): GuaranteedConstraint? {
        val all = movement.moves(constraint.expanded, constraint.base) ?: throw Unsupported("The tableau cannot tell which rules move the constraint")
        all.firstOrNull { it.shape == "?" }?.let { throw Unsupported("The rule ${it.rule} has a write that the tableau cannot resolve, and the write may create or change a record") }
        val byRule = all.groupBy { it.rule }
        for (rule in creators) {
            if (byRule[rule].orEmpty().none { it.kind == ConstraintMovement.Move.Kind.CREATE }) {
                throw Unsupported("The rule $rule creates records of ${constraint.base}, and the tableau did not place the creation among the writes that move the constraint")
            }
        }
        val steps = mutableListOf<String>()
        val unknown = mutableListOf<String>()
        var broken = false
        val before = proving
        proving = constraint
        try {
            for ((rule, moves) in byRule) {
                val ctx = RuleContext(rule)
                if (ctx.subject == null) throw Unsupported("The rule $rule has no single base shape")
                val finding = answer(ctx, constraint.label, constraint, moves)
                when (finding.kind) {
                    RefusalKind.SAFE -> steps += "$rule, through ${finding.write}: ${finding.reason}"
                    RefusalKind.COULD_NOT_TELL -> unknown += "$rule: ${finding.reason}"
                    else -> broken = true
                }
            }
        } finally {
            proving = before
        }
        if (broken) return null
        if (unknown.isNotEmpty()) throw Unsupported("The tableau could not decide for every rule that writes records of ${constraint.base}. ${unknown.joinToString(" ")}")
        return GuaranteedConstraint(constraint.label, creators, steps)
    }

    // ── Advisory: a refusal that duplicates a constraint ────────────────────

    /**
     * Finds the refusals over a transient act that turn away only acts which would end in a refused state anyway. Take the refusal Q over the act A, a
     * rule R that A sets off when A arrives, and a constraint P that R moves. Q is redundant for R and P when all of these hold, where every question is
     * asked with Q left out of the facts (a refusal that is used as a fact about the act would make every question trivial):
     * 1. An act that breaks Q always sets off R: the forbidden configuration of Q and the negation of the trigger of R cannot hold together.
     * 2. An act that breaks Q always makes R write a state that P refuses: the forbidden configuration of Q, the trigger of R, and a written state
     *    outside the forbidden configuration of P cannot hold together. The state before the write meets every constraint, P included.
     * 3. No rule repairs the state: no other rule that moves P is set off by R, by the rules that R sets off, or by the arrival of A beside R.
     * A question that is not contradictory ends the check quietly. A question that the tableau cannot decide leaves a note.
     * The check also asks whether an act can break Q and set off R at all. When the other refusals already rule such acts out, Q is redundant for a
     * different reason, and the advisory would mislead.
     */
    private fun findDuplicated(out: MutableList<DuplicatedRefusal>, notes: MutableList<AdvisoryNote>) {
        conditions.constraints.forEachIndexed { index, constraint ->
            if (!model.isOverRequestsOnly(constraint.decl)) return@forEachIndexed
            val act = constraint.bases.singleOrNull() ?: return@forEachIndexed
            if (model.transientClosureOf[act] != act) return@forEachIndexed
            val number = index + 1
            val label = "$number: ${constraint.written}"
            val forbidden = conditions.expanded(constraint.condition)
            if (forbidden.unresolvedReasons().isNotEmpty()) return@forEachIndexed
            val tableau = settledWithout(number)
            val setOff = conditions.rules.filter { it.bases.singleOrNull() == act && firesOnCommit(it.decl) && !it.decl.trigger.exit }
            for (rule in setOff) {
                val ctx = RuleContext(rule.name)
                if (!ctx.booksRead || ctx.subject == null) continue
                findDuplicatedForRule(ctx, number, label, forbidden, tableau, setOff.map { it.name }, out, notes)
            }
        }
    }

    /** Checks the refusal [number] against every constraint that the rule of [ctx] moves, for [findDuplicated]. */
    private fun findDuplicatedForRule(
        ctx: RuleContext,
        number: Int,
        label: String,
        forbidden: Condition,
        tableau: Tableau,
        arrivalRules: List<String>,
        out: MutableList<DuplicatedRefusal>,
        notes: MutableList<AdvisoryNote>,
    ) {
        for (constraint in storedRecordConstraints) {
            val moves = (movement.moves(constraint.expanded, constraint.base) ?: continue).filter { it.rule == ctx.name && it.shape != "?" }
            val real = moves.filterNot { harmless(constraint, it) }
            if (real.isEmpty()) continue
            try {
                duplicate(ctx, number, label, forbidden, tableau, constraint, real, arrivalRules, notes)?.let { out += it }
            } catch (exception: Unsupported) {
                notes += AdvisoryNote("$label, rule ${ctx.name}, ${constraint.label}", "${exception.message}.".replace("..", "."))
            }
        }
    }

    private fun duplicate(
        ctx: RuleContext,
        number: Int,
        label: String,
        forbidden: Condition,
        tableau: Tableau,
        constraint: StoredRecordConstraint,
        moves: List<ConstraintMovement.Move>,
        arrivalRules: List<String>,
        notes: MutableList<AdvisoryNote>,
    ): DuplicatedRefusal? {
        val act = ctx.subject!!
        val where = "$label, rule ${ctx.name}, ${constraint.label}"
        fun ask(parts: List<Condition>, what: String): Boolean? = when (val verdict = tableau.canAllHold(act, parts)) {
            is Verdict.Contradictory -> true
            is Verdict.Possible -> false
            is Verdict.CouldNotTell -> { notes += AdvisoryNote(where, "The tableau stopped while it checked $what: ${verdict.why}."); null }
            is Verdict.NoClashFound -> { notes += AdvisoryNote(where, "The tableau found no clash while it checked $what, and could not show a state."); null }
        }
        // 1. An act that breaks the refusal always sets off the rule.
        if (ask(listOf(forbidden, normalize(Not(ctx.trigger))), "that an act which breaks the refusal sets off the rule") != true) return null
        // 2. Such an act always makes the rule write a state that the constraint refuses.
        moves.firstNotNullOfOrNull { it.unsupported }?.let { throw Unsupported(it) }
        val asked = askedForConstraint(ctx, constraint, moves)
        if (ask(listOf(forbidden) + ctx.triggerParts + normalize(Not(asked.post)), "that the written state breaks the constraint") != true) return null
        // The refusal must also turn away some act, or the refusal is redundant for another reason.
        if (ask(listOf(forbidden) + ctx.triggerParts, "that some act breaks the refusal and sets off the rule") != false) return null
        // 3. No rule repairs the state. Rules that fire beside the rule on the same arrival count, and so do the rules that those set off.
        val movers = moversOfConstraint(constraint) - ctx.name
        // A rule that is about a transient act is set off only by the arrival of that act, so a write of a rule in this transaction never brings the rule in (the transaction holds one act).
        // That is why the chain is the cascade, which leaves such rules out, and not the larger chain of rules that a write might set off by its fields.
        val reached = (arrivalRules + arrivalRules.flatMap { cascadeOf(it) }).toSet() - ctx.name
        val repair = movers.intersect(reached)
        if (repair.isNotEmpty()) return null
        return DuplicatedRefusal(label, act, ctx.name, constraint.label, asked.write)
    }
}
