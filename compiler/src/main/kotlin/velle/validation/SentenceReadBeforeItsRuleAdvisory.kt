package velle.validation

import velle.*

// ── A11 (advisory): a sentence about a stored record, written over an act (Reference §21) ──
//
// A `never` over an act is read when the act arrives, before any rule
// of the act runs. A sentence written that way may be meant for the
// record as the act leaves it. Three facts together mark the likely
// mistake:
//
//  - the condition reads nothing of the act but the records the act
//    points at;
//  - a rule of that act assigns a field the condition reads;
//  - the rule could fire and keep the sentence if the sentence were read
//    where the transaction closes, so both readings are consistent.
//
// `never (Withdraw where account.frozen)` beside a rule that lowers the
// balance fails the second fact. `never (CloseAccount where account.status ==
// "closed")` beside the rule that closes the account fails the third: read
// after the rule, the sentence would forbid every act.

internal fun Validator.checkSentencesReadBeforeTheirRule() {
    // a spec another check refuses is not asked: its conditions may have no reading for the prover to give
    if (diagnostics.any { diagnostic -> !diagnostic.advisory }) return
    for (never in model.nevers.filter { never -> isASentenceOverARequestOnly(never) }) {
        val assignment = assignmentTheSentenceIsReadBefore(never) ?: continue
        diagnostics.add(Diagnostic("A11", sentenceReadBeforeItsRule(never, assignment), advisory = true))
    }
}

private fun Validator.isASentenceOverARequestOnly(never: NeverDecl): Boolean =
    model.isOverRequestsOnly(never) && model.basesOfExpr(never.target).isNotEmpty() && !never.fromActorClause && never.keyDeclaration == null

/** The first assignment by a rule of the act to a field [never] reads, when the three facts hold; null otherwise. */
private fun Validator.assignmentTheSentenceIsReadBefore(never: NeverDecl): Write? {
    val reads = model.summaryOfRefExpr(never.target)
    if (reads.opaque || reads.readsTime) return null
    val requests = model.basesOfExpr(never.target)
    if (!readsOnlyTheRecordsTheRequestPointsAt(reads, requests)) return null
    val fieldsRead = reads.fields + reads.collFields
    return writes
        .filter { write -> (write.owner to write.member.name) in fieldsRead && isARuleOf(write.rule, requests) }
        // a question the prover cannot answer leaves the third fact unshown, and the advisory is not given
        .firstOrNull { write -> canFireAndKeepByTheProver(write.rule, never, requests) ?: false }
}

// ── The third fact, asked of the prover ──────────────────────────────────
//
// When the rule's body only assigns fields of the records its act points
// at, from values read before the body, and no other rule of the act
// changes what the sentence reads, the sentence read where the transaction
// closes is the sentence with each assigned path replaced by the value
// assigned, read before the body. Whether the rule can fire and keep that
// sentence is then a question about one act before the rule runs, which
// the prover answers: `Withdraw where account.balance < 0` read at the close
// is `Withdraw where (account.balance - amount) < 0` read on arrival.

/**
 * Whether [rule] can fire for one of [acts] and leave the act outside [never] read where the transaction
 * closes, asked of the prover: true or false, or null when the question is not one the prover is asked this way or
 * the prover cannot tell.
 */
private fun Validator.canFireAndKeepByTheProver(rule: RuleDecl, never: NeverDecl, requests: Set<String>): Boolean? {
    val request = requests.singleOrNull() ?: return null
    val sentence = never.target as? RefName ?: return null
    val where = sentence.where ?: return null
    if (sentence.name != request || model.baseOfExpr(rule.condition) != request) return null
    val assigned = AssignedPaths.of(model, rule, request) ?: return null
    if (anotherRuleOfTheRequestChangesWhatItReads(rule, never, requests)) return null
    val readAtTheClose = assigned.replacedIn(where) ?: return null
    val heldOnArrival = model.nevers
        .filter { held -> model.baseOfExpr(held.target) == request && !model.summaryOfRefExpr(held.target).readsTime }
        .map { held -> velle.proof.Condition.Membership(RefNot(held.target)) }
    val asked = listOf(
        velle.proof.Condition.Membership(rule.condition),
        velle.proof.Condition.Predicate(NotExpr(readAtTheClose), request),
    ) + heldOnArrival
    return when (conditions.canAllHold(request, asked)) {
        is velle.proof.ConditionAnswer.ShownWrong -> true
        velle.proof.ConditionAnswer.Proven -> false
        is velle.proof.ConditionAnswer.NotProven -> null
    }
}

/** Whether a rule of [acts] other than [rule] assigns a field [never] reads, which the replacement would not see. */
private fun Validator.anotherRuleOfTheRequestChangesWhatItReads(rule: RuleDecl, never: NeverDecl, requests: Set<String>): Boolean {
    val reads = model.summaryOfRefExpr(never.target)
    val fieldsRead = reads.fields + reads.collFields
    return writes.any { write -> write.rule !== rule && isARuleOf(write.rule, requests) && (write.owner to write.member.name) in fieldsRead }
}

/**
 * The paths a rule's body assigns, each with the value assigned, when every statement of the body assigns a path
 * from the act with no filter, and no value reads a field that another statement of the body assigns, so that each value
 * is the same read before the body or where the statement runs. Read on a record of [act].
 */
private class AssignedPaths private constructor(private val model: Model, private val request: String, private val assignments: List<Assignment>) {

    companion object {
        fun of(model: Model, rule: RuleDecl, request: String): AssignedPaths? {
            val assignments = rule.body.map { statement -> statement as? Assignment ?: return null }
            if (assignments.any { assignment -> assignment.filter != null }) return null
            val valuesReadAnotherAssignment = assignments.any { assignment ->
                val others = AssignedPaths(model, request, assignments.filter { other -> other !== assignment })
                others.readsAnAssignedField(assignment.value)
            }
            return if (valuesReadAnotherAssignment) null else AssignedPaths(model, request, assignments)
        }
    }

    /** What the assigned paths read, whose stored fields are the fields the body assigns. */
    private val readsOfTheAssignedPaths: ReadSummary by lazy {
        ReadSummary().also { summary -> assignments.forEach { assignment -> model.collectExpr(assignment.target, request, summary) } }
    }

    /** [where] with each assigned path replaced by the value assigned, or null when [where] reads an assigned field any other way. */
    fun replacedIn(where: Expr): Expr? = when (where) {
        is Binary -> replacedIn(where.left)?.let { left -> replacedIn(where.right)?.let { right -> Binary(where.op, left, right) } }
        is NotExpr -> replacedIn(where.inner)?.let(::NotExpr)
        is UnaryMinus -> replacedIn(where.inner)?.let(::UnaryMinus)
        is PathExpr -> valueAssignedTo(where) ?: where.takeIf { !readsAnAssignedField(where) }
        else -> where.takeIf { !readsAnAssignedField(where) }
    }

    private fun valueAssignedTo(path: PathExpr): Expr? =
        assignments.firstOrNull { assignment -> withoutThis(assignment.target) == withoutThis(path) }?.value

    fun readsAnAssignedField(expression: Expr): Boolean =
        ReadSummary().also { summary -> model.collectExpr(expression, request, summary) }.fields.any { field -> field in readsOfTheAssignedPaths.fields }
}

/** [path] with a leading `this.` left out, so that `this.seller` and `seller` are one spelling. */
internal fun withoutThis(path: PathExpr): PathExpr =
    if (path.root == "this" && path.segs.isNotEmpty()) PathExpr(path.segs.first().name, path.segs.drop(1)) else path

/** Whether every field of the act that [reads] names is a reference to another record, and never a value of the act's own. */
private fun Validator.readsOnlyTheRecordsTheRequestPointsAt(reads: ReadSummary, requests: Set<String>): Boolean =
    reads.fields.filter { (shape, _) -> shape in requests }.all { (shape, field) -> isAReference(shape, field) }

private fun Validator.isAReference(shape: String, field: String): Boolean =
    model.shapes[shape]?.members?.filterIsInstance<StoredProp>()?.firstOrNull { member -> member.name == field }?.type is RelType

/** Whether [rule] fires for one of [acts] itself, inside the act's transaction. */
private fun Validator.isARuleOf(rule: RuleDecl, requests: Set<String>): Boolean =
    firingMomentOf(rule) == velle.proof.FiringMoment.ANY && model.basesOfExpr(rule.condition).any { base -> base in requests }

private fun Validator.sentenceReadBeforeItsRule(never: NeverDecl, assignment: Write): String {
    val request = model.basesOfExpr(never.target).joinToString(" or ")
    val article = if (request.first().lowercaseChar() in "aeiou") "an" else "a"
    val record = assignment.owner
    return "the '${never.keyword}' (${Printer.constraintBody(never)}) is read when $article $request arrives, before rule " +
        "'${assignment.rule.name}' assigns '$record.${assignment.member.name}'. The sentence turns away $article $request that finds " +
        "the $record in that state, and does not stop $article $request that leaves the $record in that state. If the sentence " +
        "is about the $record once the $request is handled, write the sentence over '$record' (Reference §21)"
}
