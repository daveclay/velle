package velle

import velle.spec.subExpressionsOf

/**
 * What an assignment does to the field it writes, read off how the assignment is written
 * (Reference §19). Two parts of one act that reach one record are told apart by this: two
 * that set the field must agree, and two that step the field in one direction both count.
 */
internal sealed interface FieldStep {
    /** The value takes no account of what the field holds, or not in a form whose order makes no difference. */
    data object Sets : FieldStep

    /**
     * The field's own value with a step applied, `item.quantity + quantity`. Steps of one [kind] give the
     * same result in every order. [operands] are the expressions the step reads beside the field itself.
     */
    data class Steps(val kind: String, val operands: List<Expr>) : FieldStep
}

/** What [assignment] does to a field of type [fieldType]. */
internal fun Model.fieldStepOf(assignment: Assignment, fieldType: VType): FieldStep {
    val step = StepReader(this, pathFromSubject(assignment.target), fieldType).read(assignment.value)
    val kind = step?.kind ?: return FieldStep.Sets
    return FieldStep.Steps(kind, step.operands)
}

/**
 * What [assignment] does to [field] of a record of [shape] when it runs. A field declared to tolerate reordering
 * takes any value computed from its own as a step: the author has said that the order may show (Reference §19).
 */
internal fun Model.fieldStepWhenRun(assignment: Assignment, shape: String, field: String): FieldStep {
    val member = membersOf(shape)[field] ?: return FieldStep.Sets
    val step = fieldStepOf(assignment, member.type)
    if (step is FieldStep.Steps || !toleratesReordering(shape, field)) return step
    val fieldPath = pathFromSubject(assignment.target)
    return if (readsPath(assignment.value, fieldPath)) FieldStep.Steps("in any order", emptyList()) else step
}

private fun Model.toleratesReordering(shape: String, field: String): Boolean =
    shapes[shape]?.members?.filterIsInstance<StoredProp>()?.any { prop -> prop.name == field && prop.tolerates == "reordering" } == true

private fun readsPath(expression: Expr, fieldPath: List<String>): Boolean =
    (expression is PathExpr && pathFromSubject(expression) == fieldPath) ||
        subExpressionsOf(expression).any { inner -> readsPath(inner, fieldPath) }

/** The two facts of a step written with [op] on a field of type [fieldType] (Reference §19); null when the operator claims neither. */
internal fun Model.operatorFoldFacts(fieldType: VType, op: String): TypeRegistry.FoldFacts? =
    extOf(fieldType, registry)?.let { extensionType -> registry.foldFacts(extensionType.qualifiedName, op) }
        ?: builtinOperatorFacts(fieldType, op)

private fun builtinOperatorFacts(fieldType: VType, op: String): TypeRegistry.FoldFacts? = when {
    op !in setOf("+", "-") -> null
    fieldType is VType.CollS && fieldType.ordered -> TypeRegistry.FoldFacts(commutes = false, idempotent = false)
    fieldType is VType.CollS || fieldType is VType.Coll -> TypeRegistry.FoldFacts(commutes = true, idempotent = true)
    else -> TypeRegistry.FoldFacts(commutes = true, idempotent = false)
}

/** [path] with a leading `this.` left out, so that `this.item.quantity` and `item.quantity` are one path. */
private fun pathFromSubject(path: PathExpr): List<String> {
    val names = listOf(path.root) + path.segs.map { segment -> segment.name }
    return if (names.size > 1 && names.first() == "this") names.drop(1) else names
}

/** Reads a value as steps applied to the field at [fieldPath]. */
private class StepReader(private val model: Model, private val fieldPath: List<String>, private val fieldType: VType) {
    /** The field's own value with [operands] applied to it; [kind] is null for the field's value untouched. */
    class Read(val kind: String?, val operands: List<Expr>)

    fun read(value: Expr): Read? = when (value) {
        is PathExpr -> if (pathFromSubject(value) == fieldPath) Read(null, emptyList()) else null
        is Binary -> readOperator(value)
        is FunCall -> readFunction(value)
        is IfExpr -> readBranches(value)
        else -> null
    }

    private fun readOperator(value: Binary): Read? {
        if (model.operatorFoldFacts(fieldType, value.op)?.commutes != true) return null
        read(value.left)?.let { left -> return stepped(left, kindOf(value.op), listOf(value.right)) }
        // `quantity + item.quantity` is the same step on a number, where the two sides of a sum change places
        if (value.op != "+" || fieldType !is VType.Num) return null
        return read(value.right)?.let { right -> stepped(right, kindOf(value.op), listOf(value.left)) }
    }

    /** On a collection, adding and taking away give a different result in a different order; on a number they do not. */
    private fun kindOf(op: String): String =
        if (fieldType is VType.Coll || fieldType is VType.CollS || fieldType is VType.Ext) op else "+"

    private fun readFunction(value: FunCall): Read? {
        if (model.functionScope[value.name]?.foldStepsCommute != true) return null
        val own = value.args.firstNotNullOfOrNull { argument -> read(argument)?.let { read -> argument to read } } ?: return null
        return stepped(own.second, value.name, value.args - own.first)
    }

    /** `if rush then item.quantity + 1 else item.quantity`: each branch is a step of one kind, or leaves the field as it is. */
    private fun readBranches(value: IfExpr): Read? {
        val thenRead = read(value.thenExpr) ?: return null
        val elseRead = read(value.elseExpr) ?: return null
        val kinds = setOfNotNull(thenRead.kind, elseRead.kind)
        if (kinds.size > 1) return null
        return Read(kinds.singleOrNull(), thenRead.operands + elseRead.operands + value.condition)
    }

    private fun stepped(field: Read, kind: String, operands: List<Expr>): Read? =
        if (field.kind == null || field.kind == kind) Read(kind, field.operands + operands) else null
}
