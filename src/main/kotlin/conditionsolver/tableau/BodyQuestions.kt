package conditionsolver.tableau

import conditionsolver.conditions.Condition
import conditionsolver.conditions.Conditions
import conditionsolver.conditions.Expansion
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
        if (q.decl.body.any { it is ForEach }) return guardOfBaseWithBlocks(q, trigger, tableau)
        val record = RecordValue(Subject(q.subject))
        val cand = Existing(record)
        val commit = effects.effectsOf(q, cand, effects.emptyState, followNames = true, opaqueCreatedFields = true)
        val state = commit.applyTo(effects.emptyState)
        val before = Expansion.Substituter(record).condition(trigger)
        val after = effects.lower(state, before)
        return when (val verdict = tableau.canAllHold(q.subject, listOf(trigger, after))) {
            is Verdict.Contradictory -> GuardAnswer.Guarded
            is Verdict.Possible -> confirm(q, trigger, verdict.sketch)
            is Verdict.NoClashFound -> GuardAnswer.CouldNotTell("the tableau found no clash but cannot show a record that stays: ${verdict.opaque.joinToString("; ").ifEmpty { verdict.closing ?: "some part of the condition is not reasoned about exactly" }}")
            is Verdict.CouldNotTell -> GuardAnswer.CouldNotTell("the tableau stopped: ${verdict.why}")
        }
    }

    /**
     * The question for a rule whose body has `for each` blocks. A block runs once for each element of its source, so the question splits in two cases.
     *
     * In the first case every outer block has an empty source and does nothing, so the state after the body is the state that the statements outside the blocks leave.
     * The tableau is asked with the empty sources as extra facts, and a possible answer is confirmed by a run that skips the blocks ([TransactionRun] with `runEmptyLoops`).
     * A record found there stays in the condition, and the answer is [GuardAnswer.NotGuarded].
     *
     * In the second case some block runs, and the checker does not follow what the block writes. The checker can still answer when the condition reads nothing that the
     * blocks write or create, because then the blocks do not change the condition, and the statements outside the blocks decide. When the condition reads something that a
     * block writes, creates, or deletes, the second case has no answer, and a clash in the first case alone shows nothing.
     */
    private fun guardOfBaseWithBlocks(q: GuardRule, trigger: Condition, tableau: Tableau): GuardAnswer {
        val record = RecordValue(Subject(q.subject))
        val commit = effects.effectsOf(q, Existing(record), effects.emptyState, skipLoops = true, followNames = true, opaqueCreatedFields = true)
        val state = commit.applyTo(effects.emptyState)
        val before = Expansion.Substituter(record).condition(trigger)
        val after = effects.lower(state, before)
        val conflict = blocksWriteWhatTheConditionReads(q, trigger)
        if (conflict == null) {
            // The blocks cannot change the condition, so the statements outside the blocks decide for every number of runs.
            if (tableau.canAllHold(q.subject, listOf(trigger, after)) is Verdict.Contradictory) return GuardAnswer.Guarded
        }
        val empty = q.decl.body.filterIsInstance<ForEach>().map { block ->
            val expr = emptyBlockExpr(block) ?: throw Unsupported("a `for each` block has a first source that the checker cannot test for emptiness")
            q.conditionOf(expr)
        }
        return when (val verdict = tableau.canAllHold(q.subject, listOf(trigger, after) + empty)) {
            is Verdict.Possible -> confirm(q, trigger, verdict.sketch)
            is Verdict.Contradictory -> GuardAnswer.CouldNotTell(conflict?.let { "the body has a `for each` block that may run, and $it" } ?: "the tableau found no record that stays when the blocks run no times, and the checker does not follow a block that runs")
            is Verdict.NoClashFound -> GuardAnswer.CouldNotTell("the tableau found no clash but cannot show a record that stays: ${verdict.opaque.joinToString("; ").ifEmpty { verdict.closing ?: "some part of the condition is not reasoned about exactly" }}")
            is Verdict.CouldNotTell -> GuardAnswer.CouldNotTell("the tableau stopped: ${verdict.why}")
        }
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

    /** Fires the rule on the example with the independent run, and asks the evaluator whether the condition still holds for the record afterwards. */
    private fun confirm(q: GuardRule, trigger: Condition, sketch: Sketch): GuardAnswer {
        val example = sketch.example ?: return GuardAnswer.CouldNotTell("the tableau found a possible state but built no checked example" + (sketch.unchecked?.let { ": ${it.why}" } ?: ""))
        val result = try {
            TransactionRun(conditions, runEmptyLoops = true, runNamedCreations = true).run(example, TransactionStart.Direct(q.name, 0))
        } catch (e: RuntimeException) {
            return GuardAnswer.CouldNotTell("the run of the rule on the example stopped with an error: ${e.message}")
        }
        return when (result) {
            is TransactionResult.CutShort -> GuardAnswer.CouldNotTell("the run of the rule on the example was cut short: ${result.why}")
            is TransactionResult.CannotRun -> GuardAnswer.CouldNotTell("the run of the rule on the example cannot go on: ${result.why}")
            is TransactionResult.Settled -> when {
                0 in result.deleted -> GuardAnswer.CouldNotTell("the run of the rule on the example deleted the record, which the question did not expect")
                else -> when (evaluator.holds(result.state, 0, trigger)) {
                    true -> GuardAnswer.NotGuarded(example, q.subject)
                    false -> GuardAnswer.CouldNotTell("the run of the rule on the example leaves the record outside the condition, so the example does not confirm the tableau")
                    null -> GuardAnswer.CouldNotTell("the evaluator cannot decide the condition after the run: ${evaluator.why ?: "no reason given"}")
                }
            }
        }
    }
}
