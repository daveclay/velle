package velle.validation

import velle.*
import velle.proof.Condition
import velle.proof.ProverVerdict
import velle.spec.partsJoinedByAnd

// ── can two rules fire for one record at one commit? ─────────────────────
//
// Two rules over distinct bases never fire for one record; they meet only
// when one commit can affect both conditions. Two rules over one base are
// asked of the prover: can one
// record meet what both need at one commit? A rule entering its condition
// needs the record in it after the commit, and a rule leaving its condition
// needs the record in it before the commit and out of it after (Reference
// §11, §13). The conjunct lists below are what the guard, freeze, and
// co-firing analyses read.

internal fun Validator.firesOnCommit(rule: RuleDecl) =
    rule.preposition == null || "commit" in rule.triggers

/** The rules that run inside the act's own transaction: fired at its commit, not after it. */
internal fun Validator.onCommitRules(): List<RuleDecl> =
    model.rules.values.filter { it.preposition != "after" && firesOnCommit(it) }

/** Can one commit fire both rules? Coarse: any commit kind affecting both. */
private fun Validator.canShareCommit(first: RuleDecl, second: RuleDecl): Boolean =
    possibleCommits.any { commit -> affects(commit, first) && affects(commit, second) }

/** Whether [first] and [second] never fire for one record at one commit, proven. */
internal fun Validator.neverFireTogether(first: RuleDecl, second: RuleDecl): Boolean =
    firingTogether(first, second).checkAddsNothing

/** The answer to whether two rules can fire for one record at one commit. */
internal sealed interface FiringTogether {
    /** Whether a check that needs the two apart adds nothing: proven apart, or a fault in Velle reported on its own. */
    val checkAddsNothing: Boolean

    /** Proven: they never fire for one record at one commit. */
    data object Never : FiringTogether {
        override val checkAddsNothing get() = true
    }

    /** Their conditions are over different shapes, [firstBases] and [secondBases], that one commit can affect together. */
    data class OverDifferentShapes(val firstBases: Set<String>, val secondBases: Set<String>) : FiringTogether {
        override val checkAddsNothing get() = false
    }

    /** The prover was asked about one record of [ProverVerdict.base], and did not prove them apart. */
    data class Asked(val verdict: ProverVerdict) : FiringTogether {
        override val checkAddsNothing get() = verdict.checkAddsNothing
    }
}

/**
 * Whether [first] and [second] can fire for one record at one commit. Over distinct bases they never fire for one
 * record, and are apart unless one commit can affect both conditions; a union overlaps each of its operands
 * (Reference §9). Over one base or one union, the prover is asked about a record of each base, and the first base not
 * proven is the answer.
 */
internal fun Validator.firingTogether(first: RuleDecl, second: RuleDecl): FiringTogether {
    val firstBases = model.basesOfExpr(first.condition)
    val secondBases = model.basesOfExpr(second.condition)
    if (firstBases != secondBases || firstBases.isEmpty()) {
        val apart = firstBases.isNotEmpty() && secondBases.isNotEmpty() && !canShareCommit(first, second)
        return if (apart) FiringTogether.Never else FiringTogether.OverDifferentShapes(firstBases, secondBases)
    }
    val firingConditions = conditionsFiringBoth(first, second)
    return firstBases.sorted()
        .map { base -> ProverVerdict(base, conditions.canAllHold(base, firingConditions)) }
        .firstOrNull { verdict -> !verdict.proven }
        ?.let { verdict -> FiringTogether.Asked(verdict) } ?: FiringTogether.Never
}

/** A record a rule's body names by a path from the rule's subject: the record it deletes, or the record whose field it writes. */
internal data class RecordNamed(val rule: RuleDecl, val path: PathExpr)

/**
 * Whether the records [first] and [second] name can be one record at one commit. Over one request, which is the one
 * subject of its commit, the prover is asked whether a request can fire both rules and name one record by both paths,
 * with the constraints on the request kept, since a request that breaks one is turned away. Otherwise the answer is
 * whether the two rules can fire for one record at all ([firingTogether]), which the coarse reading takes as reaching
 * one record.
 */
internal fun Validator.namingOneRecord(first: RecordNamed, second: RecordNamed): FiringTogether {
    val together = firingTogether(first.rule, second.rule)
    if (together !is FiringTogether.Asked) return together
    val base = together.verdict.base
    if (base !in model.transients) return together
    val sameRecord = Condition.Predicate(Binary("==", first.path, second.path), base)
    val question = conditionsFiringBoth(first.rule, second.rule) + sameRecord + constraintsKeptOn(base)
    val verdict = ProverVerdict(base, conditions.canAllHold(base, question))
    return if (verdict.proven) FiringTogether.Never else FiringTogether.Asked(verdict)
}

/** What every request of [base] that reaches its commit meets: the complement of each `never` over [base] alone. */
private fun Validator.constraintsKeptOn(base: String): List<Condition> =
    model.nevers.filter { never -> model.basesOfExpr(never.target) == setOf(base) }
        .map { never -> Condition.Membership(RefNot(never.target)) }

/**
 * What one record must meet for both rules to fire for it at one commit. Two rules that enter their conditions need
 * it in both after the commit, and two that leave need it in both before. A rule that enters one condition and a rule
 * that leaves another need it in the first and out of the second after the commit.
 */
private fun conditionsFiringBoth(first: RuleDecl, second: RuleDecl): List<Condition> = when {
    first.leaving == second.leaving -> listOf(Condition.Membership(first.condition), Condition.Membership(second.condition))
    first.leaving -> listOf(Condition.Membership(second.condition), Condition.Membership(RefNot(first.condition)))
    else -> listOf(Condition.Membership(first.condition), Condition.Membership(RefNot(second.condition)))
}

/**
 * Why [together] is not proven apart, as the clause after "and": "both fire for one record: an Order with amount 101
 * meets both conditions", or "the compiler cannot prove they never fire for the same record, because ...". Null when
 * the check adds nothing.
 */
internal fun firingTogetherInWords(together: FiringTogether): String? = when (together) {
    FiringTogether.Never -> null
    is FiringTogether.OverDifferentShapes ->
        "they are over different shapes, ${shapesInWords(together.firstBases)} and ${shapesInWords(together.secondBases)}, " +
            "that one commit can change together, so the compiler cannot prove they never act on the same record"
    is FiringTogether.Asked -> verdictInWords(together.verdict)
}

private fun verdictInWords(verdict: ProverVerdict): String? {
    if (verdict.checkAddsNothing) return null
    verdict.exampleInWords?.let { example -> return "both can fire for one record, for example $example" }
    return "the compiler cannot prove they never fire for the same record, because ${verdict.notProvenInWords}"
}

private fun shapesInWords(bases: Set<String>): String =
    if (bases.isEmpty()) "no shape" else bases.sorted().joinToString(" or ") { base -> "'$base'" }

/** The conjuncts a condition requires: a refinement's inherited ones, then its own `where`'s. */
internal fun Validator.conditionConjuncts(condition: RefExpr): List<Expr> = when (condition) {
    is RefName -> {
        val inherited = model.refinements[condition.name]?.let { conditionConjuncts(it.expr) } ?: emptyList()
        inherited + (condition.where?.let { partsJoinedByAnd(it) } ?: emptyList())
    }
    is RefAnd -> conditionConjuncts(condition.left) + conditionConjuncts(condition.right)
    else -> emptyList()
}


/**
 * V9: each fault in Velle a question found, as a diagnostic of its own. The prover's example ran through no unknown
 * and the evaluator disagreed with it, so Velle cannot trust its own answer and the spec does not compile; the check
 * that asked added nothing, since the spec is not at fault.
 */
internal fun Validator.reportFaultsInVelle() {
    conditions.faults.forEach { message -> diagnostics.add(Diagnostic("V9", message)) }
}
