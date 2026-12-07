package velle.validation

import velle.*
import velle.spec.subExpressionsOf
import velle.translation.FiringMoment
import velle.translation.RecordsPointingAtTheRule

// ── What the problem is, for a rule that fires with nobody asking ─────────
//
// V10 refuses a rule that fires with nobody asking and assigns a field a
// prohibition reads, when the rule applies to a record the prohibition
// forbids the assignment for. The error tells the author which records those
// are, as a condition in the author's own words: the prohibition's condition
// with each field the rule assigns replaced by the value assigned. For
//
//     never (Account where closed and balance > 0)
//     rule CloseDormant when DormantAccount on Nightly { closed = true }
//
// the condition is `balance > 0`, and the error says the prohibition forbids
// the assignment for "a DormantAccount where balance > 0".
//
// A condition is printed only when the solver confirms three things of it:
// the rule narrowed to the condition applies to a record the prohibition
// forbids the assignment for, every firing of the rule so narrowed leaves its
// record in the forbidden state, and the rule narrowed to the records outside
// the condition keeps the prohibition. So the condition names the records
// that are the problem and no others, and an author who conditions the rule
// on the opposite of what is printed has answered the error. When no
// condition is confirmed, the error names the fields the prohibition reads
// and the rule's condition says nothing about.

/** The condition was not written: the prohibition or the rule's body has a form the replacement does not cover. */
private class NoConditionInWords : Exception()

/** The value [rule] assigns to each field of its own record, by the field's name. A filtered or a longer left side is left out. */
private class AssignedValues(rule: RuleDecl) {
    private val valueByField: Map<String, Expr> = rule.body.filterIsInstance<Assignment>()
        .filter { assignment -> assignment.filter == null }
        .mapNotNull { assignment -> ownFieldOf(assignment.target)?.let { field -> field to assignment.value } }
        .toMap()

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
 * null when it is not written or the solver does not confirm it. The condition `true` says the prohibition forbids
 * the assignments for every record the rule applies to.
 */
internal fun Validator.confirmedProblemCondition(rule: RuleDecl, never: NeverDecl): Expr? {
    val base = model.baseOfExpr(rule.condition) ?: return null
    val written = problemConditionAsWritten(rule, never, base) ?: return null
    val halvesThatCanHold = halvesOf(written).filter { half -> appliesToAForbiddenRecord(rule.narrowedTo(half, "half ${Printer.expr(half)}", base), never) }
    if (halvesThatCanHold.isEmpty()) return null
    val condition = halvesThatCanHold.reduce { left, right -> Binary("or", left, right) }
    val insideTheCondition = rule.narrowedTo(condition, "inside", base)
    val confirmed = appliesToAForbiddenRecord(insideTheCondition, never) &&
        everyFiringLeavesItsRecordForbidden(insideTheCondition, never) &&
        keepsTheProhibition(rule.narrowedTo(NotExpr(condition), "outside", base), never, FiringMoment.NO_CALLER).proven
    return condition.takeIf { confirmed }
}

private fun Validator.appliesToAForbiddenRecord(rule: RuleDecl, never: NeverDecl): Boolean =
    keepsTheProhibition(rule, never, FiringMoment.NO_CALLER).recordsOfTheCaseInWords != null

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

/** Writes a prohibition over [base] as a condition over one record, with each field of [assigned] replaced by its value. */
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

/** What an error says of the records a prohibition forbids a firing for, beyond the shapes involved. */
internal sealed interface ProblemInWords {
    /** The records, as "a DormantAccount where balance > 0". */
    data class Records(val words: String) : ProblemInWords

    /** The fields the prohibition reads and the rule's condition says nothing about, each as "'Order.shipped'". */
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
 * "'Order.shipped'", in the order the prohibition reads them; empty when the rule's condition reads every one.
 */
internal fun Validator.fieldsTheRuleSaysNothingAbout(rule: RuleDecl, never: NeverDecl): List<String> {
    val readByTheProhibition = ReadSummary().also { reads -> collectComposite(never.target, reads) }.fields
    val readByTheRule = ReadSummary().also { reads -> collectComposite(rule.condition, reads) }.fields
    val assignedByTheRule = writes.filter { write -> write.rule === rule }.map { write -> write.owner to write.member.name }.toSet()
    return (readByTheProhibition - readByTheRule - assignedByTheRule).map { (shape, field) -> "'$shape.$field'" }
}

// ── A prohibition over another shape, read through a reference ────────────
//
// `never (Order where open and customer.suspended)` is over `Order`, and a
// rule over `Customer` that assigns `suspended = true` meets it through the
// reference `customer`. The problem is then two records: the rule's record,
// and a record of the other shape that points at it and meets the
// prohibition's condition with `customer.suspended` replaced by the value
// assigned. The error says "a Customer where ..., and an Order where open
// with customer the Customer above".

/**
 * The records of another shape that point at a record of [rule] and that [never] forbids the rule's assignments
 * for, or null when the prohibition is not over one other shape that reads an assigned field through one required
 * reference to the rule's shape, or the solver does not confirm the records.
 */
private fun Validator.confirmedProblemThroughAReference(rule: RuleDecl, never: NeverDecl): RecordsPointingAtTheRule? {
    val base = model.baseOfExpr(rule.condition) ?: return null
    val written = recordsPointingAsWritten(rule, never, base) ?: return null
    val halvesThatCanHold = halvesOf(written.condition).filter { half -> appliesToAForbiddenRecord(rule.withOnePointing(written.copy(condition = half), base), never) }
    if (halvesThatCanHold.isEmpty()) return null
    val pointing = written.copy(condition = halvesThatCanHold.reduce { left, right -> Binary("or", left, right) })
    val confirmed = appliesToAForbiddenRecord(rule.withOnePointing(pointing, base), never) &&
        everyFiringLeavesTheRecordsPointingAtItForbidden(rule, never, pointing) &&
        keepsTheProhibition(rule.narrowedTo(NotExpr(someRecordPointsAtIt(pointing)), "no ${pointing.shape} pointing", base), never, FiringMoment.NO_CALLER).proven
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
