package velle.validation

import velle.*
import velle.spec.subExpressionsOf
import velle.translation.Condition
import velle.translation.ConditionAnswer
import velle.translation.FiringMoment
import velle.translation.RecordsPointingAtTheRule

// ── What the problem is, for a rule that fires without a request ─────────
//
// V10 refuses a rule that fires without a request and assigns a field a
// constraint reads, when the rule applies to a record the constraint
// forbids the assignment for. The error tells the author which records those
// are, as a condition in the author's own words: the constraint's condition
// with each field the rule assigns replaced by the value assigned. For
//
//     never (Account where closed and balance > 0)
//     rule CloseDormant when DormantAccount on Nightly { closed = true }
//
// the condition is `balance > 0`, and the error says the constraint forbids
// the assignment for "a DormantAccount where balance > 0".
//
// A condition is printed only when the solver confirms three things of it:
// the rule narrowed to the condition applies to a record the constraint
// forbids the assignment for, every firing of the rule so narrowed leaves its
// record in the forbidden state, and the rule narrowed to the records outside
// the condition keeps the constraint. So the condition names the records
// that are the problem and no others, and an author who conditions the rule
// on the opposite of what is printed has answered the error. When no
// condition is confirmed, the error names the fields the constraint reads
// and the rule's condition says nothing about.

/** The condition was not written: the constraint or the rule's body has a form the replacement does not cover. */
private class NoConditionInWords : Exception()

/** The value [rule] assigns to each field of its own record, by the field's name. A filtered or a longer left side is left out. */
private class AssignedValues private constructor(private val valueByField: Map<String, Expr>) {
    constructor(rule: RuleDecl) : this(
        rule.body.filterIsInstance<Assignment>()
            .filter { assignment -> assignment.filter == null }
            .mapNotNull { assignment -> ownFieldOf(assignment.target)?.let { field -> field to assignment.value } }
            .toMap(),
    )

    /** The values of every field but [field]. */
    fun without(field: String): AssignedValues = AssignedValues(valueByField - field)

    val fields: Set<String> get() = valueByField.keys

    fun valueOf(field: String): Expr? = valueByField[field]
}

/** The field of the rule's own record that [path] names when it names one and nothing further: `closed`, or `this.closed`. */
private fun ownFieldOf(path: PathExpr): String? = when {
    path.root == "this" && path.segs.size == 1 -> path.segs.single().name
    path.root != "this" && path.segs.isEmpty() -> path.root
    else -> null
}

/** The field of the rule's own record that [path] starts from: `plan` for `plan.limit` and for `this.plan.limit`. */
private fun firstFieldOf(path: PathExpr): String? =
    if (path.root == "this") path.segs.firstOrNull()?.name else path.root

/**
 * The records of [rule] that [never] forbids the rule's assignments for, as a condition over the rule's record, or
 * null when it is not written or the solver does not confirm it. The condition `true` says the constraint forbids
 * the assignments for every record the rule applies to.
 */
internal fun Validator.confirmedProblemCondition(rule: RuleDecl, never: NeverDecl): Expr? {
    val base = model.baseOfExpr(rule.condition) ?: return null
    val written = problemConditionAsWritten(rule, never, base) ?: return null
    val exact = ExactReplacement.of(model, rule, base)
    if (exact != null && exact.isExactFor(never.target)) {
        val halves = HalvesOfTheProblem(halvesOf(written)) { half -> canHoldBeforeAFiring(rule, base, Condition.Predicate(half, base)) }
        if (halves.allSettled) return halves.thatCanHold()
    }
    val halvesThatCanHold = halvesOf(written).filter { half -> appliesToAForbiddenRecord(rule.narrowedTo(half, "half ${Printer.expr(half)}", base), never) }
    if (halvesThatCanHold.isEmpty()) return null
    val condition = halvesThatCanHold.reduce { left, right -> Binary("or", left, right) }
    val insideTheCondition = rule.narrowedTo(condition, "inside", base)
    val confirmed = appliesToAForbiddenRecord(insideTheCondition, never) &&
        everyFiringLeavesItsRecordForbidden(insideTheCondition, never) &&
        keepsTheConstraint(rule.narrowedTo(NotExpr(condition), "outside", base), never, FiringMoment.NO_CALLER).proven
    return condition.takeIf { confirmed }
}

private fun Validator.appliesToAForbiddenRecord(rule: RuleDecl, never: NeverDecl): Boolean =
    keepsTheConstraint(rule, never, FiringMoment.NO_CALLER).recordsOfTheCaseInWords != null

/** [this] with [extra] added to its condition, under a name of its own so that the answer is kept apart from the rule's. */
private fun RuleDecl.narrowedTo(extra: Expr, what: String, base: String): RuleDecl =
    copy(name = "$name narrowed to $what", condition = narrowed(condition, extra, base))

private fun narrowed(condition: RefExpr, extra: Expr, base: String): RefExpr =
    if (condition is RefName) RefName(condition.name, condition.where?.let { where -> Binary("and", where, extra) } ?: extra)
    else RefAnd(condition, RefName(base, extra))

/** Each half of an `or` at the top of [condition], or [condition] alone. */
private fun halvesOf(condition: Expr): List<Expr> =
    if (condition is Binary && condition.op == "or") halvesOf(condition.left) + halvesOf(condition.right) else listOf(condition)

private fun Validator.problemConditionAsWritten(rule: RuleDecl, never: NeverDecl, base: String): Expr? {
    if (model.baseOfExpr(never.target) != base) return null
    val assigned = AssignedValues(rule)
    if (assigned.fields.isEmpty()) return null
    return try {
        simplified(Replacement(model, base, assigned).conditionOf(never.target)).takeIf { condition -> condition != BoolLit(false) }
    } catch (notWritten: NoConditionInWords) {
        null
    }
}

/** Writes a constraint over [base] as a condition over one record, with each field of [assigned] replaced by its value. */
private class Replacement(private val model: Model, private val base: String, private val assigned: AssignedValues) {

    fun conditionOf(target: RefExpr): Expr = when (target) {
        is RefName -> conditionOfNamed(target)
        is RefNot -> NotExpr(conditionOf(target.inner))
        is RefAnd -> Binary("and", conditionOf(target.left), conditionOf(target.right))
        is RefOr -> Binary("or", conditionOf(target.left), conditionOf(target.right))
    }

    private fun conditionOfNamed(target: RefName): Expr {
        val where = target.where?.let(::replaced)
        val membership = membershipOf(target.name)
        return when {
            where == null -> membership
            membership == BoolLit(true) -> where
            else -> Binary("and", membership, where)
        }
    }

    /** Whether the record is a [name]: true for the base shape, the refinement's own condition when the rule assigns a field it reads, and `this is Name` otherwise. */
    private fun membershipOf(name: String): Expr {
        if (name == base) return BoolLit(true)
        val refinement = model.refinements[name] ?: throw NoConditionInWords()
        val readsAnAssignedField = model.predicateSummary(name).fields.any { (shape, field) -> shape == base && field in assigned.fields }
        return if (readsAnAssignedField) conditionOf(refinement.expr) else IsExpr(PathExpr("this"), "refinement", name)
    }

    private fun replaced(expression: Expr): Expr = when (expression) {
        is PathExpr -> replacedPath(expression)
        is Binary -> Binary(expression.op, replaced(expression.left), replaced(expression.right))
        is NotExpr -> NotExpr(replaced(expression.inner))
        is UnaryMinus -> UnaryMinus(replaced(expression.inner))
        is IsExpr -> replacedMembership(expression)
        else -> expression.also { other -> if (readsAnAssignedField(other)) throw NoConditionInWords() }
    }

    private fun replacedPath(path: PathExpr): Expr {
        val value = firstFieldOf(path)?.let(assigned::valueOf) ?: return path
        if (ownFieldOf(path) != null) return value
        throw NoConditionInWords()
    }

    private fun replacedMembership(membership: IsExpr): Expr {
        val isOfTheRecordItself = membership.subject == PathExpr("this")
        val refinement = membership.refinement
        if (isOfTheRecordItself && membership.kind == "refinement" && refinement != null) return membershipOf(refinement)
        if (readsAnAssignedField(membership)) throw NoConditionInWords()
        return membership
    }

    private fun readsAnAssignedField(expression: Expr): Boolean =
        (expression is PathExpr && firstFieldOf(expression) in assigned.fields) || subExpressionsOf(expression).any(::readsAnAssignedField)
}

/** [condition] with `true` and `false` folded into `and`, `or`, and `not`. */
private fun simplified(condition: Expr): Expr = when {
    condition is Binary && condition.op == "and" -> simplifiedAnd(simplified(condition.left), simplified(condition.right))
    condition is Binary && condition.op == "or" -> simplifiedOr(simplified(condition.left), simplified(condition.right))
    condition is NotExpr -> simplifiedNot(simplified(condition.inner))
    else -> condition
}

private fun simplifiedAnd(left: Expr, right: Expr): Expr = when {
    left == BoolLit(false) || right == BoolLit(false) -> BoolLit(false)
    left == BoolLit(true) -> right
    right == BoolLit(true) -> left
    else -> Binary("and", left, right)
}

private fun simplifiedOr(left: Expr, right: Expr): Expr = when {
    left == BoolLit(true) || right == BoolLit(true) -> BoolLit(true)
    left == BoolLit(false) -> right
    right == BoolLit(false) -> left
    else -> Binary("or", left, right)
}

private fun simplifiedNot(inner: Expr): Expr = if (inner is BoolLit) BoolLit(!inner.value) else NotExpr(inner)

/** What an error says of the records a constraint forbids a firing for, beyond the shapes involved. */
internal sealed interface ProblemInWords {
    /** The records, as "a DormantAccount where balance > 0". */
    data class Records(val words: String) : ProblemInWords

    /** The fields the constraint reads and the rule's condition says nothing about, each as "'Order.shipped'". */
    data class FieldsLeftOpen(val fields: List<String>) : ProblemInWords

    /** Nothing beyond the shapes involved. */
    data object ShapesAlone : ProblemInWords
}

/** What the error for [rule] and [never] says of the problem: the confirmed condition, or the fields left open, or the shapes alone. */
internal fun Validator.problemInWords(rule: RuleDecl, never: NeverDecl): ProblemInWords {
    val condition = confirmedProblemCondition(rule, never)
    if (condition != null) return ProblemInWords.Records(recordsOfTheRuleWhere(rule, condition))
    val pointing = confirmedProblemThroughAReference(rule, never)
    if (pointing != null) return ProblemInWords.Records(recordsOfTheRuleAndThosePointingAtIt(rule, pointing))
    return fieldsLeftOpenInWords(rule, never)
}

/** What the error for a rule that deletes says of the problem: the fields left open, or the shapes alone. */
internal fun Validator.fieldsLeftOpenInWords(rule: RuleDecl, never: NeverDecl): ProblemInWords {
    val fields = fieldsTheRuleSaysNothingAbout(rule, never)
    return if (fields.isEmpty()) ProblemInWords.ShapesAlone else ProblemInWords.FieldsLeftOpen(fields)
}

/** The records [rule] applies to and [condition] holds of, in a message: "a DormantAccount where balance > 0". */
internal fun recordsOfTheRuleWhere(rule: RuleDecl, condition: Expr): String {
    val recordsOfTheRule = Sentences.withArticle(Printer.refExpr(rule.condition))
    if (condition == BoolLit(true)) return "every record the rule applies to, $recordsOfTheRule"
    val joining = if (rule.condition is RefName && (rule.condition as RefName).where == null) " where " else ", where "
    return recordsOfTheRule + joining + Printer.expr(condition)
}

/**
 * The fields [never] reads that the condition of [rule] says nothing about and the rule does not assign, as
 * "'Order.shipped'", in the order the constraint reads them; empty when the rule's condition reads every one.
 */
internal fun Validator.fieldsTheRuleSaysNothingAbout(rule: RuleDecl, never: NeverDecl): List<String> {
    val readByTheConstraint = ReadSummary().also { reads -> collectComposite(never.target, reads) }.fields
    val readByTheRule = ReadSummary().also { reads -> collectComposite(rule.condition, reads) }.fields
    val assignedByTheRule = writes.filter { write -> write.rule === rule }.map { write -> write.owner to write.member.name }.toSet()
    return (readByTheConstraint - readByTheRule - assignedByTheRule).map { (shape, field) -> "'$shape.$field'" }
}

// ── A constraint over another shape, read through a reference ────────────
//
// `never (Order where open and customer.suspended)` is over `Order`, and a
// rule over `Customer` that assigns `suspended = true` meets it through the
// reference `customer`. The problem is then two records: the rule's record,
// and a record of the other shape that points at it and meets the
// constraint's condition with `customer.suspended` replaced by the value
// assigned. The error says "a Customer where ..., and an Order where open
// with customer the Customer above".

/**
 * The records of another shape that point at a record of [rule] and that [never] forbids the rule's assignments
 * for, or null when the constraint is not over one other shape that reads an assigned field through one required
 * reference to the rule's shape, or the solver does not confirm the records.
 */
private fun Validator.confirmedProblemThroughAReference(rule: RuleDecl, never: NeverDecl): RecordsPointingAtTheRule? {
    val base = model.baseOfExpr(rule.condition) ?: return null
    val written = recordsPointingAsWritten(rule, never, base) ?: return null
    val exact = ExactReplacement.of(model, rule, base)
    if (exact != null && exact.isExactThroughTheReference(never.target, written.reference)) {
        val halves = HalvesOfTheProblem(halvesOf(written.condition)) { half ->
            canHoldBeforeAFiring(rule, base, Condition.Predicate(someRecordPointsAtIt(written.copy(condition = half)), base))
        }
        if (halves.allSettled) return halves.thatCanHold()?.let { condition -> written.copy(condition = condition) }
    }
    val halvesThatCanHold = halvesOf(written.condition).filter { half -> appliesToAForbiddenRecord(rule.withOnePointing(written.copy(condition = half), base), never) }
    if (halvesThatCanHold.isEmpty()) return null
    val pointing = written.copy(condition = halvesThatCanHold.reduce { left, right -> Binary("or", left, right) })
    val confirmed = appliesToAForbiddenRecord(rule.withOnePointing(pointing, base), never) &&
        everyFiringLeavesTheRecordsPointingAtItForbidden(rule, never, pointing) &&
        keepsTheConstraint(rule.narrowedTo(NotExpr(someRecordPointsAtIt(pointing)), "no ${pointing.shape} pointing", base), never, FiringMoment.NO_CALLER).proven
    return pointing.takeIf { confirmed }
}

/** [this] narrowed to the records that one of [pointing] points at. */
private fun RuleDecl.withOnePointing(pointing: RecordsPointingAtTheRule, base: String): RuleDecl =
    narrowedTo(someRecordPointsAtIt(pointing), "one ${pointing.shape} where ${Printer.expr(pointing.condition)}", base)

/** `exists (Order where customer == this and (open))`, read for a record of the rule's shape. */
private fun someRecordPointsAtIt(pointing: RecordsPointingAtTheRule): Expr =
    Parser.parsePredicate("exists (${pointing.shape} where ${pointing.reference} == this and (${Printer.expr(pointing.condition)}))")

private fun Validator.recordsPointingAsWritten(rule: RuleDecl, never: NeverDecl, base: String): RecordsPointingAtTheRule? {
    val target = never.target as? RefName ?: return null
    val where = target.where ?: return null
    if (target.name == base || target.name !in model.shapes) return null
    val assigned = AssignedValues(rule)
    val references = referencesReadTo(where, target.name, base, assigned)
    val reference = references.singleOrNull() ?: return null
    return try {
        val condition = simplified(ThroughAReference(reference, assigned).replaced(where))
        RecordsPointingAtTheRule(target.name, reference, condition).takeIf { condition != BoolLit(false) }
    } catch (notWritten: NoConditionInWords) {
        null
    }
}

/** The reference fields of [shape] to [base] through which [condition] reads a field [assigned] holds, as `customer` in `customer.suspended`. */
private fun Validator.referencesReadTo(condition: Expr, shape: String, base: String, assigned: AssignedValues): Set<String> {
    val pathsRead = allExpressionsOf(condition).filterIsInstance<PathExpr>()
    return pathsRead
        .filter { path -> path.root != "this" && path.segs.size == 1 && path.segs.single().name in assigned.fields }
        .filter { path -> model.pathEndType(PathExpr(path.root), shape) == VType.Inst(base) }
        .map { path -> path.root }
        .toSet()
}

private fun allExpressionsOf(expression: Expr): List<Expr> = listOf(expression) + subExpressionsOf(expression).flatMap(::allExpressionsOf)

/** Writes a condition over a record that points at the rule's record through [reference], with each assigned field read through the reference replaced by its value. */
private class ThroughAReference(private val reference: String, private val assigned: AssignedValues) {

    fun replaced(expression: Expr): Expr = when (expression) {
        is PathExpr -> replacedPath(expression)
        is Binary -> Binary(expression.op, replaced(expression.left), replaced(expression.right))
        is NotExpr -> NotExpr(replaced(expression.inner))
        is UnaryMinus -> UnaryMinus(replaced(expression.inner))
        else -> expression.also { other -> if (readsThroughTheReference(other)) throw NoConditionInWords() }
    }

    private fun replacedPath(path: PathExpr): Expr {
        if (path.root != reference || path.segs.isEmpty()) return path
        val value = assigned.valueOf(path.segs.first().name) ?: return path
        if (path.segs.size > 1) throw NoConditionInWords()
        return readThroughTheReference(value)
    }

    /** [value], written over the rule's record, as a record that points at it reads it: `plan.limit` becomes `member.plan.limit`. */
    private fun readThroughTheReference(value: Expr): Expr = when (value) {
        is BoolLit, is IntLit, is DecLit, is TextLit -> value
        is PathExpr -> PathExpr(reference, (if (value.root == "this") emptyList() else listOf(Seg(value.root, false))) + value.segs)
        is Binary -> Binary(value.op, readThroughTheReference(value.left), readThroughTheReference(value.right))
        is NotExpr -> NotExpr(readThroughTheReference(value.inner))
        is UnaryMinus -> UnaryMinus(readThroughTheReference(value.inner))
        else -> throw NoConditionInWords()
    }

    private fun readsThroughTheReference(expression: Expr): Boolean =
        allExpressionsOf(expression).any { read -> read is PathExpr && read.root == reference && read.segs.isNotEmpty() }
}

/** The rule's records and the records pointing at them, in a message: "a Customer where ..., and an Order where open with customer the Customer above". */
private fun Validator.recordsOfTheRuleAndThosePointingAtIt(rule: RuleDecl, pointing: RecordsPointingAtTheRule): String {
    val base = model.baseOfExpr(rule.condition)
    val where = if (pointing.condition == BoolLit(true)) "" else " where ${Printer.expr(pointing.condition)}"
    return "${Sentences.withArticle(Printer.refExpr(rule.condition))}, and ${Sentences.withArticle(pointing.shape)}$where with ${pointing.reference} the $base above"
}

// ── The records named without a solver ───────────────────────────────────
//
// When a rule's body only assigns fields of the rule's own record, from values
// read before the body, the replacement above is exact: a firing leaves a
// record forbidden exactly when the written condition held of the record
// before the firing, and the firing touches no other record. Then two of the
// three things the solver confirms hold by construction, and the third, which
// halves of the condition can hold of a record the rule fires for, is a
// question about one record before the firing, which the prover answers.

/**
 * The fields that [rule] assigns, when the rule's body only assigns fields of its own record from values that read no
 * field another statement assigns, and the rule fires for a record that meets its condition; otherwise no [ExactReplacement] is made.
 */
private class ExactReplacement private constructor(private val model: Model, private val base: String, private val assigned: AssignedValues) {

    companion object {
        fun of(model: Model, rule: RuleDecl, base: String): ExactReplacement? {
            if (rule.leaving) return null
            val assignsOnlyOwnFields = rule.body.all { statement ->
                statement is Assignment && statement.filter == null && ownFieldOf(statement.target) != null
            }
            if (!assignsOnlyOwnFields) return null
            val assigned = AssignedValues(rule)
            val valuesReadAnotherAssignment = assigned.fields.any { field ->
                val others = ExactReplacement(model, base, assigned.without(field))
                others.readsAnAssignedField(assigned.valueOf(field)!!, base)
            }
            return if (valuesReadAnotherAssignment) null else ExactReplacement(model, base, assigned)
        }
    }

    /** Whether [target], a constraint over the rule's own shape, reads an assigned field only where [Replacement] writes the assigned value. */
    fun isExactFor(target: RefExpr): Boolean = when (target) {
        is RefName -> isExactForNamed(target)
        is RefNot -> isExactFor(target.inner)
        is RefAnd -> isExactFor(target.left) && isExactFor(target.right)
        is RefOr -> isExactFor(target.left) && isExactFor(target.right)
    }

    /** Whether [target], a constraint over another shape, reads an assigned field only as `reference.field`, where [ThroughAReference] writes the value. */
    fun isExactThroughTheReference(target: RefExpr, reference: String): Boolean {
        val named = target as? RefName ?: return false
        val where = named.where ?: return false
        return isExactExpression(where, named.name) { path -> path.root == reference && path.segs.size == 1 && path.segs.single().name in assigned.fields }
    }

    private fun isExactForNamed(target: RefName): Boolean {
        val membershipIsExact = target.name == base || isExactMembership(target.name)
        val scope = if (target.name in model.shapes || target.name in model.refinements) target.name else base
        val whereIsExact = target.where?.let { where -> isExactExpression(where, scope) { path -> ownFieldOf(path) in assigned.fields } } ?: true
        return membershipIsExact && whereIsExact
    }

    /** A refinement that reads no assigned field is unchanged by the body; one that does is replaced by its own condition, which must be exact too. */
    private fun isExactMembership(refinementName: String): Boolean {
        val refinement = model.refinements[refinementName] ?: return false
        val readsAnAssignedField = model.predicateSummary(refinementName).fields.any { (shape, field) -> shape == base && field in assigned.fields }
        return !readsAnAssignedField || isExactFor(refinement.expr)
    }

    private fun isExactExpression(expression: Expr, scope: String, isReplaced: (PathExpr) -> Boolean): Boolean = when (expression) {
        is Binary -> isExactExpression(expression.left, scope, isReplaced) && isExactExpression(expression.right, scope, isReplaced)
        is NotExpr -> isExactExpression(expression.inner, scope, isReplaced)
        is UnaryMinus -> isExactExpression(expression.inner, scope, isReplaced)
        is PathExpr -> isReplaced(expression) || !readsAnAssignedField(expression, scope)
        is IsExpr -> isExactTest(expression, scope)
        else -> !readsAnAssignedField(expression, scope)
    }

    /** `this is Refinement` is replaced as a membership is; any other test must read no assigned field. */
    private fun isExactTest(test: IsExpr, scope: String): Boolean {
        val refinement = test.refinement
        val isOfTheRecordItself = test.subject == PathExpr("this") && test.kind == "refinement" && refinement != null && scope == base
        return if (isOfTheRecordItself) isExactMembership(refinement!!) else !readsAnAssignedField(test, scope)
    }

    /** Whether [expression], read on a record of [scope], reads an assigned field of the rule's shape, through a derived property or a collection too. */
    fun readsAnAssignedField(expression: Expr, scope: String): Boolean {
        val reads = ReadSummary().also { summary -> model.collectExpr(expression, scope, summary) }
        return reads.fields.any { (shape, field) -> shape == base && field in assigned.fields }
    }
}

/** Each half of a written condition, with whether the half can hold of a record the rule fires for: true, false, or null when the prover cannot tell. */
private class HalvesOfTheProblem(halves: List<Expr>, canHold: (Expr) -> Boolean?) {
    private val answers: List<HalfAnswer> = halves.map { half -> HalfAnswer(half, canHold(half)) }

    private data class HalfAnswer(val half: Expr, val canHold: Boolean?)

    val allSettled: Boolean get() = answers.all { answer -> answer.canHold != null }

    /** The halves that can hold, joined by `or`, or null when none can. */
    fun thatCanHold(): Expr? =
        answers.filter { answer -> answer.canHold == true }.map { answer -> answer.half }.reduceOrNull { left, right -> Binary("or", left, right) }
}

/**
 * Whether [extra] can hold of a record that [rule] fires for, before the firing, with every constraint over the rule's
 * shape kept: true when the prover shows such a record, false when none can be, and null when the prover cannot tell.
 */
private fun Validator.canHoldBeforeAFiring(rule: RuleDecl, base: String, extra: Condition): Boolean? {
    val constraintsKept = model.nevers
        .filter { never -> model.baseOfExpr(never.target) == base && !model.summaryOfRefExpr(never.target).readsTime }
        .map { never -> Condition.Membership(RefNot(never.target)) }
    return when (conditions.canAllHold(base, listOf(Condition.Membership(rule.condition), extra) + constraintsKept)) {
        is ConditionAnswer.ShownWrong -> true
        ConditionAnswer.Proven -> false
        is ConditionAnswer.NotProven -> null
    }
}
