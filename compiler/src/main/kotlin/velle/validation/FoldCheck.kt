package velle.validation

import velle.*

// ── V8: folds ────────────────────────────────────────────────────────────

internal fun Validator.checkFolds() {
    for (write in writes) {
        if (!readsItsOwnField(write)) continue
        val toleration = (model.shapes[write.owner]?.members
            ?.filterIsInstance<StoredProp>()?.find { field -> field.name == write.member.name })?.tolerates
        checkStepsOfParts(write, toleration)
        val facts = foldFacts(write.member.type, write.value)
        if (facts?.idempotent == true) continue
        checkFoldFiresOnce(write, toleration)
        checkFoldOrder(write, facts, toleration)
    }
}

/** Whether [write]'s value reads the field it writes, a fold; a `for each` name reads its records' fields (Reference §14). */
private fun Validator.readsItsOwnField(write: Write): Boolean {
    val scope = subjectScope(write.rule) ?: return false
    val valueReads = ReadSummary().also { summary -> model.collectExpr(write.value, scope, summary, loopAliases(write.rule)) }
    return (write.owner to write.member.name) in valueReads.fields
}

/**
 * The step's two facts (Reference §19): `max`/`min` are idempotent and commute for any
 * ordered type; `+`/`-` commute; on a `many` they are also idempotent (adding a value
 * twice is adding it once) unless it `tolerates duplication`, where `+` appends, so
 * the order of steps shows and a repeated step shows; an extension type's operator
 * declares its own (OQ65).
 */
private fun Validator.foldFacts(fieldType: VType, step: Expr): TypeRegistry.FoldFacts? = when (step) {
    // a function's own two claims (`velle.ext.VelleFunction`): `max`/`min` commute and repeat harmlessly
    is FunCall -> model.functionScope[step.name]?.let { function ->
        TypeRegistry.FoldFacts(commutes = function.foldStepsCommute, idempotent = function.foldIdempotent)
    }
    is Binary -> model.operatorFoldFacts(fieldType, step.op)
    else -> null
}

/** A fold whose rule can fire twice for one record folds that record in twice, unless the field tolerates duplication. */
private fun Validator.checkFoldFiresOnce(write: Write, toleration: String?) {
    val rule = write.rule
    val onSchedule = rule.triggers.any { trigger -> trigger != "commit" }
    val firesAgain = rule.preposition == "after" || onSchedule
    if (!firesAgain || toleration == "duplication") return
    when (guardAnswer(rule)) {
        GuardAnswer.GUARDED -> return
        GuardAnswer.COULD_NOT_TELL -> diagnostics.add(Diagnostic.notice("V8", "'${write.owner}.${write.member.name}' is computed " +
            "from its own value by rule '${rule.name}', which runs again after a boundary or on a schedule, and the compiler could " +
            "not tell whether the rule fires once per record, because ${whyGuardUntold(rule)}. If it does not, the same record " +
            "could be folded in twice (Reference §18, §19)"))
        GuardAnswer.NOT_GUARDED -> diagnostics.add(Diagnostic("V8", "'${write.owner}.${write.member.name}' is computed from its own value by rule " +
            "'${rule.name}', which can fire more than once for one record, so the same record could be " +
            "folded in twice; guard the rule so it fires once per record (Reference §18), derive " +
            "'${write.member.name}' from the records instead, add a scheduled rule that recomputes it, " +
            "or declare '${write.member.name}' with 'tolerates duplication' (Reference §19)"))
    }
}

/** A fold on a schedule meets its records in no order, so its steps must commute, unless the field tolerates reordering. */
private fun Validator.checkFoldOrder(write: Write, facts: TypeRegistry.FoldFacts?, toleration: String?) {
    val onSchedule = write.rule.triggers.any { trigger -> trigger != "commit" }
    // +/- folds commute with each other ((x-a)-b == (x-b)-a); only genuinely
    // order-dependent forms (streaks, resets) fail this
    val orderSafe = facts?.commutes == true
    if (onSchedule && !orderSafe && toleration != "reordering")
        diagnostics.add(Diagnostic("V8", "'${write.owner}.${write.member.name}' is computed from its own value by rule " +
            "'${write.rule.name}', which runs on a schedule, and the records one run handles have no order, " +
            "so the result depends on which is folded in first; compute it from the records in order, " +
            "as 'streakAfter' does from its predecessor in Reference §19, or declare " +
            "'${write.member.name}' with 'tolerates reordering'"))
}

/**
 * A rule on a part of an act fires once for each part, and the parts have no order. Where the rule
 * writes a record that two parts can name, its steps must give one result in every order, unless the
 * field tolerates reordering. The running system cannot see this case: the act produces one value.
 */
private fun Validator.checkStepsOfParts(write: Write, toleration: String?) {
    if (toleration == "reordering" || writesItsOwnSubject(write) || !canFireForTwoPartsOfOneAct(write.rule, write.rule)) return
    val step = model.fieldStepOf(Assignment(write.target, write.value), write.member.type)
    if (step is FieldStep.Steps && step.operands.none { operand -> readsField(write, operand) }) return
    val field = Printer.expr(write.target)
    val part = model.basesOfExpr(write.rule.condition).sorted().joinToString(" or ")
    diagnostics.add(Diagnostic("V8", "'${write.owner}.${write.member.name}' is computed from its own value by rule " +
        "'${write.rule.name}', which fires once for each '$part' an act carries. The parts of one act have no order, " +
        "so when two of them reach one '${write.owner}' the result depends on which is computed first; " +
        "use one step that gives the same result in every order, as in '$field = $field + ...', or declare " +
        "'${write.member.name}' with 'tolerates reordering' (Reference §19)"))
}

/** Whether [write] is to a field of the record its rule fires for. */
internal fun writesItsOwnSubject(write: Write): Boolean =
    write.target.segs.isEmpty() || (write.target.root == "this" && write.target.segs.size == 1)

/** Whether [expression], in the body of [write]'s rule, reads the field [write] writes. */
private fun Validator.readsField(write: Write, expression: Expr): Boolean {
    val scope = subjectScope(write.rule) ?: return false
    val reads = ReadSummary().also { summary -> model.collectExpr(expression, scope, summary, ruleAliases(write.rule)) }
    return (write.owner to write.member.name) in reads.fields + reads.collFields
}
