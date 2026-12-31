package velle.prover.tableau

import velle.prover.conditions.Condition
import velle.prover.conditions.ConditionPrinter
import velle.prover.conditions.Conditions
import velle.prover.conditions.Expansion
import velle.prover.conditions.Not
import velle.prover.conditions.RecordValue
import velle.prover.conditions.Subject
import velle.prover.conditions.Value
import velle.prover.conditions.unresolvedReasons
import velle.prover.conditions.Compare
import velle.prover.conditions.CompareOp
import velle.AggCall
import velle.Binary
import velle.Binding
import velle.CollectionExpr
import velle.ForEach
import velle.IntLit
import velle.LoopSource
import velle.PathExpr
import velle.RefName
import velle.RuleDecl
import velle.SetExpr

/** How the reason of a run that went past its bound begins. */
private const val CUT_SHORT = "the run of the rule on the example was cut short: "

/*
 * BodyQuestions.kt holds the questions that a rule body raises about the record that the rule fires for. The first question is [BodyQuestions.guardOf]: after the body has
 * run, can the record still meet the condition that set the rule off? A rule that fires again and again for the same record is a rule that has no guard.
 */

/**
 * The test that says a `for each` block runs no times: the first source has no element (`count(source) == 0`), or the range of the first source is backwards (`from > to`).
 * A later source may use the name of an earlier one, and the block runs once for each combination, so an empty first source is enough. The answer is null for a source that
 * the function cannot turn into such a test.
 */
internal fun emptyBlockExpr(block: ForEach): velle.Expr? = when (val source = block.bindings.firstOrNull()?.source) {
    is LoopSource.Over -> when (val sourceExpr = source.expr) {
        is PathExpr -> Binary("==", AggCall("count", CollectionExpr(listOf(Binding(sourceExpr)))), IntLit(0))
        is SetExpr -> Binary("==", AggCall("count", sourceExpr.collection), IntLit(0))
        else -> null
    }
    is LoopSource.Range -> Binary(">", source.from, source.to)
    null -> null
}

/** Which constraints (`never` declarations and requirements) a question may assume to hold in the state before the body. */
sealed interface AssumedConstraints {
    /**
     * The constraints that hold at the moment the rule fires, as [CheckByMoment] chooses the moment: every constraint for a rule behind `after commit`, for a rule on a
     * schedule, and for a rule that the input sets off directly, and only the constraints that no rule can move for a rule that fires on a commit in the middle of a
     * transaction. A rule with both a commit and a schedule takes the weaker moment. This is the default of every body question, because a check of the running system
     * may prove safety with the constraints that hold when the rule fires. The constraints constrain only the state before the body.
     */
    data object AtTheRulesMoment : AssumedConstraints

    /** No constraint. The question may pick any record, even one that a constraint forbids. This is not the default any more. This is how Velle's compiler reads its question V2 today. */
    data object None : AssumedConstraints

    /** Every constraint that the tableau can read. */
    data object All : AssumedConstraints

    /** Only the constraints with these numbers, counted from 1 in the order that the spec declares them (the numbers that [Verdict.Contradictory.constraints] uses). */
    data class Only(val numbers: Set<Int>) : AssumedConstraints
}

/** The answer to "does the rule take its record out of its own condition?". */
sealed interface GuardAnswer {
    /** Every firing of the rule provably leaves the record outside the condition that set the rule off, or deletes the record. */
    data object Guarded : GuardAnswer

    /**
     * A record exists that meets the condition, and after the body still meets the condition. [example] is a finite example, and a concrete run of the rule
     * on the example, with the independent evaluator, confirmed that the condition still holds after the firing. [base] is the base shape of the record.
     * [witness] is the sequence of transactions, from no stored records, that ends in a firing which leaves the record inside the condition. The witness is null only when
     * the question ran with the witness search off ([BodyQuestions] with `witness = null`); with the search on, an example without a witness becomes [CouldNotTell].
     */
    data class NotGuarded(val example: Example, val base: String, val witness: WitnessResult.Found? = null) : GuardAnswer

    /**
     * The question has no answer that the checker can stand behind. [reason] names what the checker could not follow, or what stopped the question. [suspected] is the
     * [NotGuarded] answer that the tableau and the confirming run reached but that the witness search could not confirm, and is null for every other reason.
     * [notReasonedAbout] holds the parts of the question, as written for the author, that the tableau does not reason about exactly, when those parts are the reason.
     */
    data class CouldNotTell(val reason: String, val suspected: NotGuarded? = null, val notReasonedAbout: List<String> = emptyList()) : GuardAnswer
}

/** The answer to "can the body of a rule take the record that the rule fires for into another condition?". */
sealed interface TakingInAnswer {
    /** No record that the rule fires for, and that is outside the other condition before the body, is inside the other condition after the body (or the body deletes the record, or the conditions share no shape). */
    data object ProvenCannot : TakingInAnswer

    /**
     * A record exists that the rule fires for, that is outside the other condition before the body, and that is inside after the body. [example] is a finite example, and a
     * concrete run of the rule on the example, with the independent evaluator, confirmed the answer. [base] is the base shape of the record. [witness] is the sequence of
     * transactions, from no stored records, that ends in a firing which takes such a record in; the witness is null only when the question ran with the witness search off.
     */
    data class CanTakeIn(val example: Example, val base: String, val witness: WitnessResult.Found? = null) : TakingInAnswer

    /**
     * The question has no answer that the checker can stand behind. [reason] names what the checker could not follow, or what stopped the question. [suspected] is the
     * [CanTakeIn] answer that the witness search could not confirm, and is null for every other reason.
     */
    data class CouldNotTell(val reason: String, val suspected: CanTakeIn? = null) : TakingInAnswer
}

/** The answer to "can a record that one firing of a rule creates be in a condition right after the commit of the rule?". */
sealed interface CreatingInAnswer {
    /** No record that the body creates can be in the condition after the commit: the body creates nothing of a shape that the condition matches, or the tableau shows that every such creation falls outside. */
    data object ProvenCannot : CreatingInAnswer

    /**
     * A firing exists that creates a record that is in the condition right after the commit. [example] is a finite example, and a concrete run of the rule on the example,
     * with the independent evaluator, confirmed the answer. [created] says in words which creation of the body makes the record, such as "the Task record that FollowUp creates".
     * [base] is the base shape of the condition that the created record matches. [witness] is the sequence of transactions, from no stored records, that ends in a firing
     * which creates such a record; the witness is null only when the question ran with the witness search off.
     */
    data class CanCreateInto(val example: Example, val created: String, val base: String, val witness: WitnessResult.Found? = null) : CreatingInAnswer

    /**
     * The question has no answer that the checker can stand behind. [reason] names what the checker could not follow, or what stopped the question. [suspected] is the
     * [CanCreateInto] answer that the witness search could not confirm, and is null for every other reason.
     */
    data class CouldNotTell(val reason: String, val suspected: CanCreateInto? = null) : CreatingInAnswer
}

/**
 * Questions about what the body of a rule does to the record that the rule fires for. The questions read the body as [BodyEffects] does, so a body that the effects
 * cannot follow gives the answer "could not tell" and never a wrong answer.
 *
 * The answers "can" ([GuardAnswer.NotGuarded], [TakingInAnswer.CanTakeIn], [CreatingInAnswer.CanCreateInto]) rest on an example that the tableau builds, and the example may be
 * a state that no act, no tick, and no rule can produce. A check of the running system may report an error only for a sequence of transactions that starts with no stored
 * records. So with [witness] bounds given, every "can" answer goes to the witness search ([WitnessSearch]), guided by the example. A found witness stays on the answer. When
 * the search finds none (or cannot run), the answer becomes the question's `CouldNotTell`, which keeps the unconfirmed answer in `suspected`. With [witness] null, no search runs
 * and the answers are those of the tableau and the confirming run alone.
 */
class BodyQuestions(private val conditions: Conditions, private val witness: WitnessBounds? = WitnessBounds()) {
    private val model = conditions.model
    private val effects = BodyEffects(conditions, RuleWrites(model), absentFromNewRecordCollections = true, splitAliasedWrites = true, followDeletes = true)
    private val evaluator = Evaluator(conditions)

    /**
     * The part of a rule that [BodyEffects] needs, for the rule fired for a record of the one base shape [subject]. A rule over a shape that several shapes take has
     * several bases, and the question is asked once for each.
     */
    private inner class GuardRule(override val name: String, override val subject: String, override val decl: RuleDecl, condition: velle.RefExpr) : BodyRule {
        override val body = bodyOf(decl.body) { deletion -> deletesSeveral(model, subject, deletion) }

        /** The test [expr], read as a condition about the record of the rule. */
        fun conditionOf(expr: velle.Expr): Condition {
            val condition = conditions.writtenCondition(expr, subject)
            condition.unresolvedReasons().firstOrNull()?.let { throw Unsupported("the test ${velle.Printer.expr(expr)} is not resolved: $it") }
            return condition
        }
        private val refinedAs: String? = (condition as? RefName)?.name?.takeIf { it in model.refinements }

        override fun value(expr: velle.Expr): Value {
            val written = conditions.writtenValue(expr, subject, refinedAs)
            written.unresolvedReasons().firstOrNull()?.let { throw Unsupported("the expression ${velle.Printer.expr(expr)} is not resolved: $it") }
            return written
        }
    }

    /**
     * Does firing the rule named [rule] take the record out of the rule's own condition? The function asks once for each base shape of the condition, and answers
     * [GuardAnswer.Guarded] only when every base is guarded. For one base, the question to the tableau is "the condition held for the record before the body, the body
     * committed, the record was not deleted, and the condition holds for the record after the body". A contradiction is a guard. A possible answer is
     * [GuardAnswer.NotGuarded] only when a concrete run of the rule on the example confirms that the condition still holds. Every other case is [GuardAnswer.CouldNotTell].
     *
     * With the witness search on, a [GuardAnswer.NotGuarded] answer also needs a witness: a sequence of transactions that starts with no stored records and ends with a firing of the
     * rule that leaves its record in the condition (a tick, for a rule on a schedule). The witness is on the answer. When the search finds none, the answer is
     * [GuardAnswer.CouldNotTell] with the unconfirmed answer in `suspected`, because the example may be a state that no act and no rule can produce. When another base shape of the
     * rule gives a confirmed answer, the confirmed answer wins.
     *
     * Every statement of the body reads the state before the body, as the runtime does, so a statement never reads what an earlier statement wrote.
     *
     * By default, the state before the body meets the constraints that hold at the moment the rule fires ([AssumedConstraints.AtTheRulesMoment]), so the question does
     * not pick a record that a `never` forbids when the rule reads settled records. The constraints never constrain the state after the body. Pass
     * [AssumedConstraints.None] to assume no constraint, which is how Velle's compiler reads its question V2 today.
     */
    fun guardOf(rule: String, assumed: AssumedConstraints = AssumedConstraints.AtTheRulesMoment): GuardAnswer {
        val resolved = conditions.rules.firstOrNull { it.name == rule } ?: throw IllegalArgumentException("the spec has no rule named $rule")
        if (resolved.decl.trigger.exit) {
            return GuardAnswer.CouldNotTell("the rule fires when a record leaves its condition, and the question is only whether a firing takes a record out of a condition")
        }
        if (resolved.bases.isEmpty()) return GuardAnswer.CouldNotTell("the condition of the rule names no shape that the checker knows")
        val trigger = conditions.expanded(resolved.condition)
        trigger.unresolvedReasons().firstOrNull()?.let { return GuardAnswer.CouldNotTell("the condition of the rule has a part that the checker cannot read: $it") }
        val tableau = tableauFor(assumed, resolved) ?: return GuardAnswer.CouldNotTell("the constraints to assume name a number that the spec does not declare")
        var unconfirmed: GuardAnswer.CouldNotTell? = null
        for (base in resolved.bases.sorted()) {
            val answer = try {
                confirmGuard(rule, trigger, guardOfBase(GuardRule(rule, base, resolved.decl, resolved.decl.condition), trigger, tableau))
            } catch (unsupported: Unsupported) {
                GuardAnswer.CouldNotTell("the checker cannot follow the body of the rule: ${unsupported.message}")
            }
            when {
                answer is GuardAnswer.Guarded -> {}
                answer is GuardAnswer.CouldNotTell && answer.suspected != null -> if (unconfirmed == null) unconfirmed = answer
                else -> return answer
            }
        }
        return unconfirmed ?: GuardAnswer.Guarded
    }


    /**
     * Can firing the rule named [rule] take the record that the rule fires for into [condition]? The question is the one of Velle's check V38: the record was in the rule's
     * condition and outside [condition] before the body, the body committed, the record was not deleted, and the record is in [condition] afterwards. With [chosenWith]
     * given, the record was also in that condition before the body (the rule runs at one commit with a rule that has that condition).
     *
     * [condition] and [chosenWith] are conditions as a rule writes them, such as `rule.condition` of the rule that creates the limited record. The function asks once for
     * each base shape that the rule's condition and [condition] share, and answers [TakingInAnswer.ProvenCannot] only when every base is proven. The order of the checks:
     *
     * 1. [chosenWith] is [condition]: the record cannot be both inside and outside one condition, so the answer is [TakingInAnswer.ProvenCannot].
     * 2. The rule fires when a record leaves its condition: [TakingInAnswer.CouldNotTell], because the question is about a record in the rule's condition before the body.
     * 3. [condition] is the rule's own condition: the same contradiction, [TakingInAnswer.ProvenCannot].
     * 4. The conditions share no base shape: a record has one shape, so [TakingInAnswer.ProvenCannot]. Velle's solver answers the same.
     * 5. The body deletes the rule's own record (`delete this`, outside every `for each` block): the record is gone, so [TakingInAnswer.ProvenCannot].
     * 6. The base shape of the rule's record is a transient act (or a part that arrives with one): [TakingInAnswer.ProvenCannot]. Velle's runtime sorts a transient act into
     *    the conditions of rules once, at the commit that creates the act, and never again at a later commit of the act, so a write of the body cannot bring the act into
     *    another condition. The check runs for each base on its own: a transient base is proven, and a durable base of the same rule is still asked in the next step.
     * 7. The tableau is asked. A contradiction is [TakingInAnswer.ProvenCannot]. A possible answer is [TakingInAnswer.CanTakeIn] only when a concrete run of the rule
     *    on the example confirms that the record is inside [condition] afterwards and was not deleted. Every other case is [TakingInAnswer.CouldNotTell].
     *
     * With the witness search on, the answer [TakingInAnswer.CanTakeIn] also needs a witness: a sequence of transactions that starts with no stored records, and ends in a
     * transaction where the rule fires for a record that was outside [condition] before the transaction and is inside afterwards. The test looks at the whole transaction, so
     * another rule of the same transaction may be the one that moves the record, and the search accepts that approximation. Without a witness, the answer is
     * [TakingInAnswer.CouldNotTell] with the unconfirmed answer in `suspected`.
     *
     * The body is read as in [guardOf], including a `for each` block (an empty source, and a source with elements), a creation named with `as`, and a created field that
     * the checker cannot read. By default the state before the body meets the constraints of the moment of the rule, as in [guardOf]. Pass [assumed] to choose other constraints,
     * such as [AssumedConstraints.None] for Velle's current reading.
     *
     * [limit] names the limit of one record that the question comes from, as the number of the constraint counted from 1 in the order that the spec declares the
     * constraints (the numbering of [AssumedConstraints.Only]). The default null keeps the search as described above. The number is the form that a caller can supply
     * most reliably: the caller already holds the constraint's position in the spec, whereas the label of a broken constraint in a run is text that the checker builds from
     * the number and the written constraint, and a caller that spelled the text itself could mismatch it. The function maps the number to that label. A number that no
     * constraint has throws [IllegalArgumentException].
     *
     * The failure that Velle's check of a limit of one record reports is an act that the runtime refuses, because the rules created two records under the limit.
     * A run that shows the failure therefore always ends with the limit broken, and a search that accepts only transactions without a broken constraint can never find the run.
     * With [limit] given, the search also accepts a transaction whose settled end breaks constraints, provided every broken constraint is that limit. The move itself must
     * still happen as before. The runtime rolls a refused transaction back, so the transaction changes no stored records, and the run stays one that the runtime produces
     * from no stored records. Every other question of this class, and this question without [limit], still ignores a transaction that breaks any constraint.
     */
    fun takesOwnRecordInto(rule: String, condition: velle.RefExpr, chosenWith: velle.RefExpr? = null, assumed: AssumedConstraints = AssumedConstraints.AtTheRulesMoment, limit: Int? = null): TakingInAnswer {
        val tolerated = limit?.let { constraintNumber ->
            val constraint = conditions.constraints.getOrNull(constraintNumber - 1) ?: throw IllegalArgumentException("the spec has no constraint number $constraintNumber")
            "$constraintNumber: ${constraint.written}"
        }
        val resolved = conditions.rules.firstOrNull { it.name == rule } ?: throw IllegalArgumentException("the spec has no rule named $rule")
        if (chosenWith != null && chosenWith == condition) return TakingInAnswer.ProvenCannot
        if (resolved.decl.trigger.exit) {
            return TakingInAnswer.CouldNotTell("the rule fires when a record leaves its condition, and the question is about a record that is in the condition of the rule before the body")
        }
        if (condition == resolved.decl.condition) return TakingInAnswer.ProvenCannot
        val shared = resolved.bases.filter { it in conditions.basesOf(condition) }.sorted()
        if (shared.isEmpty()) return TakingInAnswer.ProvenCannot
        val trigger = conditions.expanded(resolved.condition)
        val entered = conditions.expanded(conditions.resolve(condition))
        val chosen = chosenWith?.let { conditions.expanded(conditions.resolve(it)) }
        for (part in listOfNotNull(trigger, entered, chosen)) {
            part.unresolvedReasons().firstOrNull()?.let { return TakingInAnswer.CouldNotTell("a condition of the question has a part that the checker cannot read: $it") }
        }
        val tableau = tableauFor(assumed, resolved) ?: return TakingInAnswer.CouldNotTell("the constraints to assume name a number that the spec does not declare")
        var unconfirmed: TakingInAnswer.CouldNotTell? = null
        for (base in shared) {
            val bodyRule = GuardRule(rule, base, resolved.decl, resolved.decl.condition)
            val answer = try {
                if (deletesItsOwnRecord(bodyRule) || base in model.transients) TakingInAnswer.ProvenCannot
                else if (bodyLeavesConditionAlone(bodyRule, entered)) TakingInAnswer.ProvenCannot
                else when (val settled = staysIn(bodyRule, listOfNotNull(trigger, Not(entered), chosen), entered, tableau, atTheCommit = true)) {
                    Settled.Excluded -> TakingInAnswer.ProvenCannot
                    is Settled.Stays -> confirmTakeIn(rule, condition, entered, TakingInAnswer.CanTakeIn(settled.example, base), tolerated)
                    is Settled.Unknown -> TakingInAnswer.CouldNotTell(settled.reason)
                }
            } catch (unsupported: Unsupported) {
                TakingInAnswer.CouldNotTell("the checker cannot follow the body of the rule: ${unsupported.message}")
            }
            when {
                answer is TakingInAnswer.ProvenCannot -> {}
                answer is TakingInAnswer.CouldNotTell && answer.suspected != null -> if (unconfirmed == null) unconfirmed = answer
                else -> return answer
            }
        }
        return unconfirmed ?: TakingInAnswer.ProvenCannot
    }

    /**
     * Can one firing of the rule named [rule] create a record that is in [condition] right after the commit of the rule? The record that the rule fires for is in the
     * condition of the rule before the body. A guard (see [guardOf]) keeps the same record from setting the rule off twice, and says nothing about a new record that the body
     * creates. A cycle of rules in which each rule creates the record that sets off the next rule never ends, even when every rule is guarded, so Velle's check V16 needs this
     * answer for each pair of rules.
     *
     * The function asks once for each creation of the body whose shape matches a base shape of [condition], and answers [CreatingInAnswer.ProvenCannot] only when every
     * creation is proven outside. A possible answer is [CreatingInAnswer.CanCreateInto] only when a concrete run of the rule on the example confirms that the created record
     * is in [condition] right after the commit. With the witness search on, the answer [CreatingInAnswer.CanCreateInto] also needs a witness: a sequence of transactions that
     * starts with no stored records and ends in a transaction where the rule fires and a new record that meets [condition] exists (another rule of the same transaction may be
     * the one that creates the record, an accepted approximation). Without a witness, the answer is [CreatingInAnswer.CouldNotTell] with the unconfirmed answer in `suspected`.
     * The order of the checks:
     *
     * 1. The rule fires when a record leaves its condition: [CreatingInAnswer.CouldNotTell], as in [takesOwnRecordInto].
     * 2. The body creates nothing of a shape that [condition] matches: [CreatingInAnswer.ProvenCannot].
     * 3. A matching creation sits inside a `for each` block: [CreatingInAnswer.CouldNotTell], because the checker does not read the values that a block gives the creation.
     * 4. The tableau is asked once for each matching creation, with the created record read in the state after the commit, as the refusal analysis reads a created record.
     *    A contradiction proves the creation outside, a possible answer needs the confirming run, and every other case is [CreatingInAnswer.CouldNotTell].
     *
     * The body is read as in [takesOwnRecordInto]: a short creation `Shape for x` (read as the long form, in the effects and in the confirming run), a creation named with `as`, a created field that the checker cannot read, and a `for each` block (the checker adds the
     * fact that every source is empty, and a contradiction counts only when the blocks write nothing that [condition] reads). A `delete this` outside every block is read
     * as no effect on the created record, and then a contradiction is not trusted, because the deletion could change what [condition] reads. By default the
     * state before the body meets the constraints of the moment of the rule, as in [guardOf]. Pass [assumed] to choose other constraints, such as
     * [AssumedConstraints.None] for Velle's current reading. The created record is not required to meet any constraint.
     */
    fun createsInto(rule: String, condition: velle.RefExpr, assumed: AssumedConstraints = AssumedConstraints.AtTheRulesMoment): CreatingInAnswer {
        val resolved = conditions.rules.firstOrNull { it.name == rule } ?: throw IllegalArgumentException("the spec has no rule named $rule")
        if (resolved.decl.trigger.exit) {
            return CreatingInAnswer.CouldNotTell("the rule fires when a record leaves its condition, and the question is about a record that is in the condition of the rule before the body")
        }
        if (resolved.bases.isEmpty()) return CreatingInAnswer.CouldNotTell("the condition of the rule names no shape that the checker knows")
        val targetBases = conditions.basesOf(condition)
        val decl = resolved.decl
        val matching = bodyOf(decl.body).creates.filter { statement -> targetBases.any { effects.sameShape(statement.item.shape, it) } }
        if (matching.isEmpty()) return CreatingInAnswer.ProvenCannot
        matching.firstOrNull { it.inLoop }?.let { statement ->
            return CreatingInAnswer.CouldNotTell("the body creates a ${statement.item.shape} record inside a `for each` block, and the checker does not read the values that a block gives a creation")
        }
        val trigger = conditions.expanded(resolved.condition)
        val entered = conditions.expanded(conditions.resolve(condition))
        for (part in listOf(trigger, entered)) {
            part.unresolvedReasons().firstOrNull()?.let { return CreatingInAnswer.CouldNotTell("a condition of the question has a part that the checker cannot read: $it") }
        }
        val tableau = tableauFor(assumed, resolved) ?: return CreatingInAnswer.CouldNotTell("the constraints to assume name a number that the spec does not declare")
        var unknown: CreatingInAnswer.CouldNotTell? = null
        for (base in resolved.bases.sorted()) {
            val bodyRule = GuardRule(rule, base, decl, decl.condition)
            val answers = try {
                createsIntoBase(bodyRule, trigger, entered, targetBases, tableau)
            } catch (unsupported: Unsupported) {
                listOf(CreatingInAnswer.CouldNotTell("the checker cannot follow the body of the rule: ${unsupported.message}"))
            }
            for (raw in answers) when (val answer = confirmCreateInto(rule, condition, entered, targetBases, raw)) {
                is CreatingInAnswer.CanCreateInto -> return answer
                is CreatingInAnswer.CouldNotTell -> if (unknown == null) unknown = answer
                CreatingInAnswer.ProvenCannot -> {}
            }
        }
        return unknown ?: CreatingInAnswer.ProvenCannot
    }

    /** [createsInto] for the condition that the rule itself waits for: can a firing create a record that sets off the same rule again? */
    fun createsIntoOwnCondition(rule: String, assumed: AssumedConstraints = AssumedConstraints.AtTheRulesMoment): CreatingInAnswer {
        val resolved = conditions.rules.firstOrNull { it.name == rule } ?: throw IllegalArgumentException("the spec has no rule named $rule")
        return createsInto(rule, resolved.decl.condition, assumed)
    }

    /** The answers of [createsInto] for the one base shape of the rule [GuardRule.subject], one answer for each creation outside the blocks that matches [targetBases]. */
    private fun createsIntoBase(bodyRule: GuardRule, trigger: Condition, entered: Condition, targetBases: Set<String>, tableau: Tableau): List<CreatingInAnswer> {
        val record = RecordValue(Subject(bodyRule.subject))
        val blocks = bodyRule.decl.body.any { it is ForEach }
        // A `delete this` outside every block is dropped from the reading, because the question is about the created record. The run that confirms an answer follows the deletion.
        val deletesThis = deletesItsOwnRecord(bodyRule)
        val read = if (deletesThis) object : BodyRule by bodyRule {
            override val body = Body(bodyRule.body.assigns, bodyRule.body.creates, bodyRule.body.deletes.filter { !(!it.inLoop && it.item.target.root == "this" && it.item.target.segs.isEmpty()) })
        } else bodyRule
        val commit = effects.effectsOf(read, Existing(record), effects.emptyState, skipLoops = blocks, followNames = true, opaqueCreatedFields = true, readCompactFor = true)
        val state = commit.applyTo(effects.emptyState)
        val conflict = if (blocks) blocksWriteWhatTheConditionReads(bodyRule, entered) else null
        val empty = bodyRule.decl.body.filterIsInstance<ForEach>().map { block ->
            val expr = emptyBlockExpr(block) ?: throw Unsupported("a `for each` block has a first source that the checker cannot test for emptiness")
            bodyRule.conditionOf(expr)
        }
        val answers = mutableListOf<CreatingInAnswer>()
        for ((index, made) in state.made.withIndex()) {
            val base = targetBases.sorted().firstOrNull { effects.sameShape(made.created.shape, it) } ?: continue
            val words = "the ${made.created.shape} record that ${bodyRule.name} creates"
            val after = effects.lower(state, entered, index, subjectIsNew = true)
            val verdict = tableau.canAllHold(bodyRule.subject, listOf(trigger, after))
            if (verdict is Verdict.Contradictory) {
                answers += when {
                    deletesThis -> CreatingInAnswer.CouldNotTell("the body deletes the record that it fires for, and the checker does not read what the deletion does to $words")
                    conflict != null -> CreatingInAnswer.CouldNotTell("the body has a `for each` block that may run, and $conflict")
                    else -> CreatingInAnswer.ProvenCannot
                }
                continue
            }
            val withBlocks = if (blocks) tableau.canAllHold(bodyRule.subject, listOf(trigger, after) + empty) else verdict
            answers += when (withBlocks) {
                is Verdict.Possible -> confirmCreation(bodyRule, trigger, entered, index, made.created.shape, withBlocks.sketch, words, base)
                is Verdict.Contradictory -> CreatingInAnswer.CouldNotTell("the tableau found no record when the blocks run no times, and the checker does not follow a block that runs")
                is Verdict.NoClashFound -> CreatingInAnswer.CouldNotTell("the tableau found no clash but cannot show a firing that creates the record: ${withBlocks.opaque.joinToString("; ").ifEmpty { withBlocks.closing ?: "some part of the condition is not reasoned about exactly" }}")
                is Verdict.CouldNotTell -> CreatingInAnswer.CouldNotTell("the tableau stopped: ${withBlocks.why}")
            }
        }
        return answers
    }

    /**
     * Fires the rule on the example and stops after the commit. The record that the creation number [index] makes is the record of the new state that the example lacks
     * (the creations of the body get consecutive new identifiers, in the order of the body). The function then asks the evaluator that [trigger] holds for the record of
     * the example, and that [entered] holds for the created record.
     */
    private fun confirmCreation(bodyRule: GuardRule, trigger: Condition, entered: Condition, index: Int, shape: String, sketch: Sketch, words: String, base: String): CreatingInAnswer {
        val example = sketch.example ?: return CreatingInAnswer.CouldNotTell("the tableau found a possible state but built no checked example" + (sketch.unchecked?.let { ": ${it.why}" } ?: ""))
        if (evaluator.holds(example, 0, trigger) == false) return CreatingInAnswer.CouldNotTell("the example does not meet the condition that the question started from, so the example does not confirm the tableau")
        val result = try {
            TransactionRun(conditions, runEmptyLoops = true, runNamedCreations = true, readCompactFor = true, stopAfterFirstCommit = true).run(example, TransactionStart.Direct(bodyRule.name, 0))
        } catch (error: RuntimeException) {
            return CreatingInAnswer.CouldNotTell("the run of the rule on the example stopped with an error: ${error.message}")
        }
        val settled = when (result) {
            is TransactionResult.CutShort -> return CreatingInAnswer.CouldNotTell("the run of the rule on the example was cut short: ${result.why}")
            is TransactionResult.CannotRun -> return CreatingInAnswer.CouldNotTell("the run of the rule on the example cannot go on: ${result.why}")
            is TransactionResult.Settled -> result
        }
        if (settled.failed.isNotEmpty()) return CreatingInAnswer.CouldNotTell("the run of the rule on the example gives a required field an absent value, so the commit does not happen")
        val known = example.records.map { it.id }.toSet()
        val fresh = settled.state.records.filter { it.id !in known }.sortedBy { it.id }
        val made = fresh.getOrNull(index)
        if (made == null || made.shape != shape) {
            return CreatingInAnswer.CouldNotTell("the run of the rule on the example does not make the ${shape} record that the question follows, so the example does not confirm the tableau")
        }
        return when (evaluator.holds(settled.state, made.id, entered)) {
            true -> CreatingInAnswer.CanCreateInto(example, words, base)
            false -> CreatingInAnswer.CouldNotTell("the run of the rule on the example makes a record that is outside the condition, so the example does not confirm the tableau")
            null -> CreatingInAnswer.CouldNotTell("the evaluator cannot decide the condition after the run: ${evaluator.why ?: "no reason given"}")
        }
    }

    private val search: WitnessSearch? by lazy { witness?.let { WitnessSearch(conditions, it) } }

    /** The steps that may start a firing of [rule] in a witness: a tick for a rule on a schedule, a follow-up transaction for a rule behind `after commit`, null for any step. */
    private fun kindsOf(rule: String): Set<StepKind>? {
        val decl = conditions.rules.first { it.name == rule }.decl
        val kinds = mutableSetOf<StepKind>()
        if (decl.triggers.any { it != "commit" }) kinds += StepKind.TICK
        if (decl.preposition == "after") kinds += StepKind.AFTER_COMMIT
        return kinds.ifEmpty { null }
    }

    /** The names of the rules whose condition is [condition]: the rules that fire when a record enters the condition. */
    private fun rulesOf(condition: velle.RefExpr): Set<String> = conditions.rules.filter { it.decl.condition == condition && !it.decl.trigger.exit }.map { it.name }.toSet()

    /** Whether the evaluator says that [condition] holds for the record [id] of [state]. An error or an answer of "cannot tell" is false, so the search never counts it as a hit. */
    private fun holdsIn(condition: Condition): (Example, Int) -> Boolean? = { state, id -> try { evaluator.holds(state, id, condition) } catch (error: RuntimeException) { null } }

    /** Runs the search for [target], guided by [example]. A search that throws is a [WitnessResult.CannotSearch], as in the refusal checks. */
    private fun searchFor(rule: String, target: WitnessTarget, example: Example): WitnessResult {
        val scheduled = model.rules[rule]?.triggers?.any { it != "commit" } == true
        return try {
            search!!.search(target, example, scheduled, rule)
        } catch (error: RuntimeException) {
            WitnessResult.CannotSearch("the search stopped: ${error.message ?: error.javaClass.simpleName}", 0)
        }
    }

    /** The reason of a "can" answer that the witness search could not confirm. [claim] says what the tableau's example shows. */
    private fun unconfirmedReason(claim: String, result: WitnessResult): String {
        val stop = when (result) {
            is WitnessResult.NoWitness -> "the search found none (the search stopped at ${result.bound}, having expanded ${result.states} states)"
            is WitnessResult.CannotSearch -> "the search could not run (${result.reason})"
            is WitnessResult.Found -> "a witness was found"
        }
        return "The tableau's example says that $claim. The checker reports this only with a sequence of transactions that starts with no stored records, and $stop. " +
            "The example may be a state that no act and no rule can produce, so the spec may be fine."
    }

    /** Sends a [GuardAnswer.NotGuarded] to the witness search. Every other answer, and every answer of a question with the search off, passes through. */
    private fun confirmGuard(rule: String, trigger: Condition, answer: GuardAnswer): GuardAnswer {
        if (search == null || answer !is GuardAnswer.NotGuarded) return answer
        val target = WitnessTarget.forGuard(rule, kindsOf(rule), { effects.sameShape(it, answer.base) }, holdsIn(trigger))
        return when (val result = searchFor(rule, target, answer.example)) {
            is WitnessResult.Found -> answer.copy(witness = result)
            else -> GuardAnswer.CouldNotTell(unconfirmedReason("a record of the rule can stay in the condition after a firing", result), answer)
        }
    }

    private fun confirmTakeIn(rule: String, condition: velle.RefExpr, entered: Condition, answer: TakingInAnswer, tolerated: String?): TakingInAnswer {
        if (search == null || answer !is TakingInAnswer.CanTakeIn) return answer
        val target = WitnessTarget.forTakeIn(rule, kindsOf(rule), { effects.sameShape(it, answer.base) }, rulesOf(condition), tolerated, holdsIn(entered))
        return when (val result = searchFor(rule, target, answer.example)) {
            is WitnessResult.Found -> answer.copy(witness = result)
            else -> TakingInAnswer.CouldNotTell(unconfirmedReason("a firing of the rule can take a record into the other condition", result), answer)
        }
    }

    private fun confirmCreateInto(rule: String, condition: velle.RefExpr, entered: Condition, targetBases: Set<String>, answer: CreatingInAnswer): CreatingInAnswer {
        if (search == null || answer !is CreatingInAnswer.CanCreateInto) return answer
        val target = WitnessTarget.forCreateInto(rule, kindsOf(rule), { effects.sameShape(it, targetBases) }, rulesOf(condition), holdsIn(entered))
        return when (val result = searchFor(rule, target, answer.example)) {
            is WitnessResult.Found -> answer.copy(witness = result)
            else -> CreatingInAnswer.CouldNotTell(unconfirmedReason("a firing of the rule can create ${answer.created}, and the record is in the condition right after the commit", result), answer)
        }
    }

    private val movement = ConstraintMovement(model, RuleWrites(model))
    /** The answers to the questions of one kind asked so far, each kept under its question. A question asked twice is answered once. */
    private class KeptAnswers<Question, Answer> {
        private val answerByQuestion = HashMap<Question, Answer>()

        /** The answer kept for [question], or the one [asking] gives, which is then kept. */
        fun answerTo(question: Question, asking: () -> Answer): Answer = answerByQuestion.getOrPut(question, asking)
    }

    /** For each use of the constraints, the tableau that reads the moment of a rule with the constraints that hold there. */
    private val tableauxByUse = KeptAnswers<ConstraintUse, Tableau>()

    private fun tableauFor(assumed: AssumedConstraints, rule: velle.prover.conditions.ResolvedRule): Tableau? = when (assumed) {
        AssumedConstraints.AtTheRulesMoment -> {
            val moment = momentOfRule(model, movement, conditions, rule)
            tableauxByUse.answerTo(moment.use) { Tableau(conditions, moment = moment) }
        }
        AssumedConstraints.None -> Tableau(conditions, moment = Moment.Anytime)
        AssumedConstraints.All -> Tableau(conditions, moment = Moment.AtRest)
        is AssumedConstraints.Only -> {
            val all = conditions.constraints.indices.map { it + 1 }.toSet()
            if (!all.containsAll(assumed.numbers)) null
            else Tableau(conditions, moment = Moment.AtRest, excludedConstraints = all - assumed.numbers)
        }
    }

    /**
     * Whether the body deletes the rule's own record on every path: a `delete this` that no `for each` block holds. A block may run zero times, so a delete inside a
     * block is not certain. Velle's compiler reads the body the same way. A body has no `if` statement, so a delete outside every block runs whenever the body commits.
     */
    private fun deletesItsOwnRecord(bodyRule: GuardRule): Boolean =
        bodyRule.body.deletes.any { !it.inLoop && it.item.target.root == "this" && it.item.target.segs.isEmpty() }

    private fun guardOfBase(bodyRule: GuardRule, trigger: Condition, tableau: Tableau): GuardAnswer {
        // A record that the body deletes cannot meet the condition again, whatever else the body does, so the question needs no state after the body.
        if (deletesItsOwnRecord(bodyRule)) return GuardAnswer.Guarded
        return when (val settled = staysIn(bodyRule, listOf(trigger), trigger, tableau)) {
            Settled.Excluded -> GuardAnswer.Guarded
            is Settled.Stays -> GuardAnswer.NotGuarded(settled.example, bodyRule.subject)
            is Settled.Unknown -> GuardAnswer.CouldNotTell(settled.reason, notReasonedAbout = settled.notReasonedAbout)
        }
    }

    /** The answer of the question "can a record that meets every part of [before] meet [target] after the body?", for the one base shape of the rule [GuardRule.subject]. */
    private sealed interface Settled {
        /** No record can: the tableau shows a clash, with the body read as far as the checker follows the body. */
        data object Excluded : Settled

        /** A record can, and a concrete run of the rule on [example] confirms it. */
        class Stays(val example: Example) : Settled

        /** The checker cannot say, for the reason [reason]. [notReasonedAbout] holds the parts that the tableau does not reason about exactly, when those parts are the reason. */
        class Unknown(val reason: String, val notReasonedAbout: List<String> = emptyList()) : Settled
    }

    /**
     * Asks the tableau whether a record that meets every condition of [before] (each about the record of the rule, in the state before the body) can meet [target] in the
     * state after the body, and the record is not deleted. This is the one question under both [guardOf] (where [before] is the condition of the rule, and [target] is the
     * same condition; the run that confirms follows the whole cascade) and [takesOwnRecordInto] (where [before] holds the condition of the rule and the opposite of another condition, and [target] is the other condition).
     *
     * A body with `for each` blocks splits the question in two cases. In the first case every outer block has an empty source and does nothing, so the state after the body
     * is the state that the statements outside the blocks leave. The tableau is asked with the empty sources as extra facts, and a possible answer is confirmed by a run
     * that skips the blocks ([TransactionRun] with `runEmptyLoops`). In the second case some block runs, and the checker does not follow what the block writes. The checker
     * can still answer when [target] reads nothing that the blocks write or create, because then the blocks do not change [target], and the statements outside the blocks
     * decide. When [target] reads something that a block writes, creates, or deletes, the second case has no answer, and a clash in the first case alone shows nothing.
     */
    private fun staysIn(bodyRule: GuardRule, before: List<Condition>, target: Condition, tableau: Tableau, atTheCommit: Boolean = false): Settled {
        val record = RecordValue(Subject(bodyRule.subject))
        val blocks = bodyRule.decl.body.any { it is ForEach }
        val commit = effects.effectsOf(bodyRule, Existing(record), effects.emptyState, skipLoops = blocks, followNames = true, opaqueCreatedFields = true, readCompactFor = true)
        val state = commit.applyTo(effects.emptyState)
        val after = effects.lower(state, Expansion.Substituter(record).condition(target))
        val conflict = if (blocks) blocksWriteWhatTheConditionReads(bodyRule, target) else null
        if (!blocks || conflict == null) {
            // With no block, the state after the body is known. With blocks that cannot change the target, the statements outside the blocks decide for every number of runs.
            val verdict = tableau.canAllHold(bodyRule.subject, before + after)
            if (verdict is Verdict.Contradictory) return Settled.Excluded
            if (!blocks) return settled(verdict, bodyRule, before, target, "the tableau found no record, which should have settled the question", atTheCommit)
        }
        val empty = bodyRule.decl.body.filterIsInstance<ForEach>().map { block ->
            val expr = emptyBlockExpr(block) ?: throw Unsupported("a `for each` block has a first source that the checker cannot test for emptiness")
            bodyRule.conditionOf(expr)
        }
        val ifBlocksRun = conflict?.let { "the body has a `for each` block that may run, and $it" } ?: "the tableau found no record that stays when the blocks run no times, and the checker does not follow a block that runs"
        return settled(tableau.canAllHold(bodyRule.subject, before + after + empty), bodyRule, before, target, ifBlocksRun, atTheCommit)
    }

    /**
     * Whether the body of the rule leaves [target] exactly as the state before the body reads [target]. The condition is read twice for the record of the rule: once in the
     * state before the body (no write applied), and once with the writes and creations of the commit applied, as [staysIn] does. When the two forms are the same condition, every
     * value that [target] reads is the same before and after the commit, so a record that is outside [target] before the body is outside [target] afterwards. A write or a
     * creation that [target] reads makes the forms differ, and the function answers false. A body with a `for each` block is not examined, and an unreadable body answers false.
     * The function is used by [takesOwnRecordInto] only. In the guard question the same equality would show that the record stays in the condition, which a confirming run must
     * show, so the guard question does not use the function.
     */
    private fun bodyLeavesConditionAlone(bodyRule: GuardRule, target: Condition): Boolean {
        if (bodyRule.decl.body.any { it is ForEach }) return false
        return try {
            val record = RecordValue(Subject(bodyRule.subject))
            val commit = effects.effectsOf(bodyRule, Existing(record), effects.emptyState, skipLoops = false, followNames = true, opaqueCreatedFields = true, readCompactFor = true)
            val read = Expansion.Substituter(record).condition(target)
            effects.lower(commit.applyTo(effects.emptyState), read) == effects.lower(effects.emptyState, read)
        } catch (unsupported: Unsupported) {
            false
        }
    }

    private fun settled(verdict: Verdict, bodyRule: GuardRule, before: List<Condition>, target: Condition, whenContradictory: String, atTheCommit: Boolean): Settled = when (verdict) {
        is Verdict.Possible -> confirm(bodyRule, before, target, verdict.sketch, atTheCommit)
        is Verdict.Contradictory -> Settled.Unknown(whenContradictory)
        is Verdict.NoClashFound -> Settled.Unknown(
            "the tableau found no clash but cannot show a record that stays: ${verdict.opaque.joinToString("; ").ifEmpty { verdict.closing ?: "some part of the condition is not reasoned about exactly" }}",
            verdict.blockers.map { blocker -> ConditionPrinter.print(blocker.condition) },
        )
        is Verdict.CouldNotTell -> Settled.Unknown("the tableau stopped: ${verdict.why}")
    }

    /**
     * What a `for each` block of the body writes, creates, or deletes that the condition reads, as a sentence, or null when the blocks touch nothing that the condition
     * reads. The test is by name and by shape, so that a block of another record that has a field of the same name counts too. A condition that names another refinement
     * is not unfolded here, so any such name counts as read.
     */
    private fun blocksWriteWhatTheConditionReads(bodyRule: GuardRule, trigger: Condition): String? {
        for (statement in bodyRule.body.assigns.filter { it.inLoop }) {
            val field = splitTarget(statement.item).field
            if (effects.mentionsField({ it.condition(trigger) }, field)) return "the block writes $field, which the condition reads"
        }
        for (statement in bodyRule.body.creates.filter { it.inLoop }) {
            if (effects.mentionsShape({ it.condition(trigger) }, effects.shapesNamed(statement.item.shape))) return "the block creates ${statement.item.shape} records, which the condition reads"
        }
        if (bodyRule.body.deletes.any { it.inLoop }) return "the block deletes records, which may change what the condition reads"
        var names = false
        object : velle.prover.conditions.Rewriter() {
            override fun condition(condition: Condition): Condition {
                if (condition is velle.prover.conditions.InRefinement) names = true
                return super.condition(condition)
            }
        }.condition(trigger)
        return if (names) "the condition names a refinement of a record that a block may change" else null
    }

    /**
     * Fires the rule on the example with the independent run, and asks the evaluator two things: that every condition of [before] holds for the record in the example
     * (a disagreement means the example is not what the tableau claimed), and that [target] holds for the record after the run.
     *
     * When the run of the whole cascade is cut short, the cascade goes past its bound, which is itself a cascade that may not end. The record is then judged after
     * the rule's own commit: a record that the rule's own firing leaves in [target] stays there through a cascade that never ends.
     */
    private fun confirm(bodyRule: GuardRule, before: List<Condition>, target: Condition, sketch: Sketch, atTheCommit: Boolean): Settled {
        val example = sketch.example ?: return Settled.Unknown("the tableau found a possible state but built no checked example" + (sketch.unchecked?.let { ": ${it.why}" } ?: ""))
        for (condition in before) {
            if (evaluator.holds(example, 0, condition) == false) return Settled.Unknown("the example does not meet the condition that the question started from, so the example does not confirm the tableau")
        }
        val settled = confirmedByRun(bodyRule, target, example, atTheCommit)
        if (atTheCommit || settled !is Settled.Unknown || !settled.reason.startsWith(CUT_SHORT)) return settled
        return confirmedByRun(bodyRule, target, example, stopAfterFirstCommit = true)
    }

    /** The run of the rule named by [bodyRule] on [example], and whether [target] holds for the record afterwards. */
    private fun confirmedByRun(bodyRule: GuardRule, target: Condition, example: Example, stopAfterFirstCommit: Boolean): Settled {
        val result = try {
            TransactionRun(conditions, runEmptyLoops = true, runNamedCreations = true, readCompactFor = true, stopAfterFirstCommit = stopAfterFirstCommit).run(example, TransactionStart.Direct(bodyRule.name, 0))
        } catch (error: RuntimeException) {
            return Settled.Unknown("the run of the rule on the example stopped with an error: ${error.message}")
        }
        return when (result) {
            is TransactionResult.CutShort -> Settled.Unknown("$CUT_SHORT${result.why}")
            is TransactionResult.CannotRun -> Settled.Unknown("the run of the rule on the example cannot go on: ${result.why}")
            is TransactionResult.Settled -> when {
                0 in result.deleted -> Settled.Unknown("the run of the rule on the example deleted the record, which the question did not expect")
                else -> when (evaluator.holds(result.state, 0, target)) {
                    true -> Settled.Stays(example)
                    false -> Settled.Unknown("the run of the rule on the example leaves the record outside the condition, so the example does not confirm the tableau")
                    null -> Settled.Unknown("the evaluator cannot decide the condition after the run: ${evaluator.why ?: "no reason given"}")
                }
            }
        }
    }
}
