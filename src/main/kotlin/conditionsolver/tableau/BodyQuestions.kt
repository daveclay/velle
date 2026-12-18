package conditionsolver.tableau

import conditionsolver.conditions.Condition
import conditionsolver.conditions.Conditions
import conditionsolver.conditions.Expansion
import conditionsolver.conditions.Not
import conditionsolver.conditions.RecordValue
import conditionsolver.conditions.Subject
import conditionsolver.conditions.Value
import conditionsolver.conditions.unresolvedReasons
import conditionsolver.conditions.Compare
import conditionsolver.conditions.CompareOp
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
    is LoopSource.Over -> when (val e = source.expr) {
        is PathExpr -> Binary("==", AggCall("count", CollectionExpr(listOf(Binding(e)))), IntLit(0))
        is SetExpr -> Binary("==", AggCall("count", e.collection), IntLit(0))
        else -> null
    }
    is LoopSource.Range -> Binary(">", source.from, source.to)
    null -> null
}

/** Which prohibitions (`never` declarations and requirements) a question may assume to hold in the state before the body. */
sealed interface AssumedProhibitions {
    /** No prohibition. The question may pick any record, even one that a prohibition forbids. This is the default, and matches what Velle's compiler assumes for its question V2. */
    data object None : AssumedProhibitions

    /** Every prohibition that the tableau can read. */
    data object All : AssumedProhibitions

    /** Only the prohibitions with these numbers, counted from 1 in the order that the spec declares them (the numbers that [Verdict.Contradictory.prohibitions] uses). */
    data class Only(val numbers: Set<Int>) : AssumedProhibitions
}

/** The answer to "does the rule take its record out of its own condition?". */
sealed interface GuardAnswer {
    /** Every firing of the rule provably leaves the record outside the condition that set the rule off, or deletes the record. */
    data object Guarded : GuardAnswer

    /**
     * A record exists that meets the condition, and after the body still meets the condition. [example] is a finite example, and a concrete run of the rule
     * on the example, with the independent evaluator, confirmed that the condition still holds after the firing. [base] is the base shape of the record.
     */
    data class NotGuarded(val example: Example, val base: String) : GuardAnswer

    /** The question has no answer that the checker can stand behind. [reason] names what the checker could not follow, or what stopped the question. */
    data class CouldNotTell(val reason: String) : GuardAnswer
}

/** The answer to "can the body of a rule take the record that the rule fires for into another condition?". */
sealed interface TakingInAnswer {
    /** No record that the rule fires for, and that is outside the other condition before the body, is inside the other condition after the body (or the body deletes the record, or the conditions share no shape). */
    data object ProvenCannot : TakingInAnswer

    /**
     * A record exists that the rule fires for, that is outside the other condition before the body, and that is inside after the body. [example] is a finite example, and a
     * concrete run of the rule on the example, with the independent evaluator, confirmed the answer. [base] is the base shape of the record.
     */
    data class CanTakeIn(val example: Example, val base: String) : TakingInAnswer

    /** The question has no answer that the checker can stand behind. [reason] names what the checker could not follow, or what stopped the question. */
    data class CouldNotTell(val reason: String) : TakingInAnswer
}

/**
 * Questions about what the body of a rule does to the record that the rule fires for. The questions read the body as [BodyEffects] does, so a body that the effects
 * cannot follow gives the answer "could not tell" and never a wrong answer.
 */
class BodyQuestions(private val conditions: Conditions) {
    private val model = conditions.model
    private val effects = BodyEffects(conditions, RuleWrites(model))
    private val evaluator = Evaluator(conditions)

    /**
     * The part of a rule that [BodyEffects] needs, for the rule fired for a record of the one base shape [subject]. A rule over a shape that several shapes take has
     * several bases, and the question is asked once for each.
     */
    private inner class GuardRule(override val name: String, override val subject: String, override val decl: RuleDecl, condition: velle.RefExpr) : BodyRule {
        override val body = bodyOf(decl.body)

        /** The test [expr], read as a condition about the record of the rule. */
        fun conditionOf(expr: velle.Expr): Condition {
            val c = conditions.writtenCondition(expr, subject)
            c.unresolvedReasons().firstOrNull()?.let { throw Unsupported("the test ${velle.Printer.expr(expr)} is not resolved: $it") }
            return c
        }
        private val refinedAs: String? = (condition as? RefName)?.name?.takeIf { it in model.refinements }

        override fun value(expr: velle.Expr): Value {
            val v = conditions.writtenValue(expr, subject, refinedAs)
            v.unresolvedReasons().firstOrNull()?.let { throw Unsupported("the expression ${velle.Printer.expr(expr)} is not resolved: $it") }
            return v
        }
    }

    /**
     * Does firing the rule named [rule] take the record out of the rule's own condition? The function asks once for each base shape of the condition, and answers
     * [GuardAnswer.Guarded] only when every base is guarded. For one base, the question to the tableau is "the condition held for the record before the body, the body
     * committed, the record was not deleted, and the condition holds for the record after the body". A contradiction is a guard. A possible answer is
     * [GuardAnswer.NotGuarded] only when a concrete run of the rule on the example confirms that the condition still holds. Every other case is [GuardAnswer.CouldNotTell].
     *
     * Every statement of the body reads the state before the body, as the runtime does, so a statement never reads what an earlier statement wrote.
     *
     * By default, no prohibition is assumed in the state before the body, as in Velle's compiler: the question may then pick a record that a `never` forbids. Pass
     * [assumed] to make the state before the body meet the prohibitions too.
     */
    fun guardOf(rule: String, assumed: AssumedProhibitions = AssumedProhibitions.None): GuardAnswer {
        val resolved = conditions.rules.firstOrNull { it.name == rule } ?: throw IllegalArgumentException("the spec has no rule named $rule")
        if (resolved.decl.trigger.exit) {
            return GuardAnswer.CouldNotTell("the rule fires when a record leaves its condition, and the question is only whether a firing takes a record out of a condition")
        }
        if (resolved.bases.isEmpty()) return GuardAnswer.CouldNotTell("the condition of the rule names no shape that the checker knows")
        val trigger = conditions.expanded(resolved.condition)
        trigger.unresolvedReasons().firstOrNull()?.let { return GuardAnswer.CouldNotTell("the condition of the rule has a part that the checker cannot read: $it") }
        val tableau = tableauFor(assumed) ?: return GuardAnswer.CouldNotTell("the prohibitions to assume name a number that the spec does not declare")
        for (base in resolved.bases.sorted()) {
            val answer = try {
                guardOfBase(GuardRule(rule, base, resolved.decl, resolved.decl.condition), trigger, tableau)
            } catch (e: Unsupported) {
                GuardAnswer.CouldNotTell("the checker cannot follow the body of the rule: ${e.message}")
            }
            if (answer !is GuardAnswer.Guarded) return answer
        }
        return GuardAnswer.Guarded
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
     * 6. The tableau is asked. A contradiction is [TakingInAnswer.ProvenCannot]. A possible answer is [TakingInAnswer.CanTakeIn] only when a concrete run of the rule
     *    on the example confirms that the record is inside [condition] afterwards and was not deleted. Every other case is [TakingInAnswer.CouldNotTell].
     *
     * The body is read as in [guardOf], including a `for each` block (an empty source, and a source with elements), a creation named with `as`, and a created field that
     * the checker cannot read. By default no prohibition is assumed in the state before the body, as in [guardOf]. Pass [assumed] to assume the prohibitions.
     */
    fun takesOwnRecordInto(rule: String, condition: velle.RefExpr, chosenWith: velle.RefExpr? = null, assumed: AssumedProhibitions = AssumedProhibitions.None): TakingInAnswer {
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
        val tableau = tableauFor(assumed) ?: return TakingInAnswer.CouldNotTell("the prohibitions to assume name a number that the spec does not declare")
        for (base in shared) {
            val q = GuardRule(rule, base, resolved.decl, resolved.decl.condition)
            val answer = try {
                if (deletesItsOwnRecord(q)) TakingInAnswer.ProvenCannot
                else when (val settled = staysIn(q, listOfNotNull(trigger, Not(entered), chosen), entered, tableau, atTheCommit = true)) {
                    Settled.Excluded -> TakingInAnswer.ProvenCannot
                    is Settled.Stays -> TakingInAnswer.CanTakeIn(settled.example, base)
                    is Settled.Unknown -> TakingInAnswer.CouldNotTell(settled.reason)
                }
            } catch (e: Unsupported) {
                TakingInAnswer.CouldNotTell("the checker cannot follow the body of the rule: ${e.message}")
            }
            if (answer !is TakingInAnswer.ProvenCannot) return answer
        }
        return TakingInAnswer.ProvenCannot
    }

    private fun tableauFor(assumed: AssumedProhibitions): Tableau? = when (assumed) {
        AssumedProhibitions.None -> Tableau(conditions, prohibitionUse = ProhibitionUse.OFF)
        AssumedProhibitions.All -> Tableau(conditions, prohibitionUse = ProhibitionUse.ALL)
        is AssumedProhibitions.Only -> {
            val all = conditions.prohibitions.indices.map { it + 1 }.toSet()
            if (!all.containsAll(assumed.numbers)) null
            else Tableau(conditions, prohibitionUse = ProhibitionUse.ALL, excludedProhibitions = all - assumed.numbers)
        }
    }

    /**
     * Whether the body deletes the rule's own record on every path: a `delete this` that no `for each` block holds. A block may run zero times, so a delete inside a
     * block is not certain. Velle's compiler reads the body the same way. A body has no `if` statement, so a delete outside every block runs whenever the body commits.
     */
    private fun deletesItsOwnRecord(q: GuardRule): Boolean =
        q.body.deletes.any { !it.inLoop && it.item.target.root == "this" && it.item.target.segs.isEmpty() }

    private fun guardOfBase(q: GuardRule, trigger: Condition, tableau: Tableau): GuardAnswer {
        // A record that the body deletes cannot meet the condition again, whatever else the body does, so the question needs no state after the body.
        if (deletesItsOwnRecord(q)) return GuardAnswer.Guarded
        return when (val settled = staysIn(q, listOf(trigger), trigger, tableau)) {
            Settled.Excluded -> GuardAnswer.Guarded
            is Settled.Stays -> GuardAnswer.NotGuarded(settled.example, q.subject)
            is Settled.Unknown -> GuardAnswer.CouldNotTell(settled.reason)
        }
    }

    /** The answer of the question "can a record that meets every part of [before] meet [target] after the body?", for the one base shape of the rule [GuardRule.subject]. */
    private sealed interface Settled {
        /** No record can: the tableau shows a clash, with the body read as far as the checker follows the body. */
        data object Excluded : Settled

        /** A record can, and a concrete run of the rule on [example] confirms it. */
        class Stays(val example: Example) : Settled

        /** The checker cannot say, for the reason [reason]. */
        class Unknown(val reason: String) : Settled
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
    private fun staysIn(q: GuardRule, before: List<Condition>, target: Condition, tableau: Tableau, atTheCommit: Boolean = false): Settled {
        val record = RecordValue(Subject(q.subject))
        val blocks = q.decl.body.any { it is ForEach }
        val commit = effects.effectsOf(q, Existing(record), effects.emptyState, skipLoops = blocks, followNames = true, opaqueCreatedFields = true)
        val state = commit.applyTo(effects.emptyState)
        val after = effects.lower(state, Expansion.Substituter(record).condition(target))
        val conflict = if (blocks) blocksWriteWhatTheConditionReads(q, target) else null
        if (!blocks || conflict == null) {
            // With no block, the state after the body is known. With blocks that cannot change the target, the statements outside the blocks decide for every number of runs.
            val verdict = tableau.canAllHold(q.subject, before + after)
            if (verdict is Verdict.Contradictory) return Settled.Excluded
            if (!blocks) return settled(verdict, q, before, target, "the tableau found no record, which should have settled the question", atTheCommit)
        }
        val empty = q.decl.body.filterIsInstance<ForEach>().map { block ->
            val expr = emptyBlockExpr(block) ?: throw Unsupported("a `for each` block has a first source that the checker cannot test for emptiness")
            q.conditionOf(expr)
        }
        val ifBlocksRun = conflict?.let { "the body has a `for each` block that may run, and $it" } ?: "the tableau found no record that stays when the blocks run no times, and the checker does not follow a block that runs"
        return settled(tableau.canAllHold(q.subject, before + after + empty), q, before, target, ifBlocksRun, atTheCommit)
    }

    private fun settled(verdict: Verdict, q: GuardRule, before: List<Condition>, target: Condition, whenContradictory: String, atTheCommit: Boolean): Settled = when (verdict) {
        is Verdict.Possible -> confirm(q, before, target, verdict.sketch, atTheCommit)
        is Verdict.Contradictory -> Settled.Unknown(whenContradictory)
        is Verdict.NoClashFound -> Settled.Unknown("the tableau found no clash but cannot show a record that stays: ${verdict.opaque.joinToString("; ").ifEmpty { verdict.closing ?: "some part of the condition is not reasoned about exactly" }}")
        is Verdict.CouldNotTell -> Settled.Unknown("the tableau stopped: ${verdict.why}")
    }

    /**
     * What a `for each` block of the body writes, creates, or deletes that the condition reads, as a sentence, or null when the blocks touch nothing that the condition
     * reads. The test is by name and by shape, so that a block of another record that has a field of the same name counts too. A condition that names another refinement
     * is not unfolded here, so any such name counts as read.
     */
    private fun blocksWriteWhatTheConditionReads(q: GuardRule, trigger: Condition): String? {
        for (s in q.body.assigns.filter { it.inLoop }) {
            val field = splitTarget(s.item).second
            if (effects.mentionsField({ it.condition(trigger) }, field)) return "the block writes $field, which the condition reads"
        }
        for (s in q.body.creates.filter { it.inLoop }) {
            if (effects.mentionsShape({ it.condition(trigger) }, effects.shapesNamed(s.item.shape))) return "the block creates ${s.item.shape} records, which the condition reads"
        }
        if (q.body.deletes.any { it.inLoop }) return "the block deletes records, which may change what the condition reads"
        var names = false
        object : conditionsolver.conditions.Rewriter() {
            override fun condition(c: Condition): Condition {
                if (c is conditionsolver.conditions.InRefinement) names = true
                return super.condition(c)
            }
        }.condition(trigger)
        return if (names) "the condition names a refinement of a record that a block may change" else null
    }

    /**
     * Fires the rule on the example with the independent run, and asks the evaluator two things: that every condition of [before] holds for the record in the example
     * (a disagreement means the example is not what the tableau claimed), and that [target] holds for the record after the run.
     */
    private fun confirm(q: GuardRule, before: List<Condition>, target: Condition, sketch: Sketch, atTheCommit: Boolean): Settled {
        val example = sketch.example ?: return Settled.Unknown("the tableau found a possible state but built no checked example" + (sketch.unchecked?.let { ": ${it.why}" } ?: ""))
        for (c in before) {
            if (evaluator.holds(example, 0, c) == false) return Settled.Unknown("the example does not meet the condition that the question started from, so the example does not confirm the tableau")
        }
        val result = try {
            TransactionRun(conditions, runEmptyLoops = true, runNamedCreations = true, stopAfterFirstCommit = atTheCommit).run(example, TransactionStart.Direct(q.name, 0))
        } catch (e: RuntimeException) {
            return Settled.Unknown("the run of the rule on the example stopped with an error: ${e.message}")
        }
        return when (result) {
            is TransactionResult.CutShort -> Settled.Unknown("the run of the rule on the example was cut short: ${result.why}")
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
