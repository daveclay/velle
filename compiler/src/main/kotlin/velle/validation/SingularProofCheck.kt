package velle.validation

import velle.*
import velle.spec.partsJoinedByAnd

// ── V12 (refinement slice): at-most-one proofs for (Refinement for expr) ─
//
// A singular reference to a refinement R is licensed by the whole-spec
// singularity proof (Reference §10; §20 "Episodes as data"): at most one
// member of R can reference a given subject. The proof is inductive over
// commits, with two legs — every producer of R's base carries the entry
// guard, counted by the field the read finds its record by, for the record
// the new member is created for, and R's predicate is anti-monotone (membership, once lost, can't
// return, so members only ever appear at guarded creation). v0 proves the
// coarse fail-closed slice of each leg; base-shape singular references
// stay runtime-enforced (V12 beyond this slice is TODO, checks.md).

internal fun Validator.checkSingularProofs() {
    forEachSpecExpr { site, expr ->
        if (expr is SingularFor && expr.shape in model.refinements)
            checkSingularRead(SingularRead(site, expr.shape, fieldsSingularReadsFindBy[expr].orEmpty()))
    }
}

/**
 * A `(refinement for ...)` read as one record at [site], with the two phrases every V12 message about it shares.
 * [fieldsFoundBy] holds the field of the refinement that takes the record after `for`, the field the read finds
 * its record by. It is empty when the expression checks named no one field (V13 refuses the read).
 */
private data class SingularRead(val site: String, val refinement: String, val fieldsFoundBy: Set<String>) {
    val demand get() = "$site reads '($refinement for ...)' as one record"
    val selectFix get() = "select one with 'latest($refinement where ... by ...)' or 'first(...)' instead"

    /** Whether a rule that sets [member] could change which record this read finds a member for.
     *  With no one field known, a rule setting any reference could. */
    fun findsItsRecordBy(member: MemberInfo): Boolean =
        if (fieldsFoundBy.isEmpty()) member.type.instanceShape() != null else member.name in fieldsFoundBy
}

private fun Validator.checkSingularRead(read: SingularRead) {
    // over a union the proof runs for each operand's records (Reference §9)
    for (base in model.basesOf(read.refinement)) checkSingularOverBase(read, base)
}

private fun Validator.checkSingularOverBase(read: SingularRead, base: String) {
    val refinement = read.refinement
    if (base in model.exposed)
        diagnostics.add(Diagnostic("V12", "${read.demand}, but '$base' is an act, so a caller can commit a second " +
            "'$refinement' while one exists; ${read.selectFix}"))
    antiMonotoneFailure(refinement, base)?.let { why ->
        diagnostics.add(Diagnostic("V12", "${read.demand}, but the compiler cannot see that a record is never a member " +
            "of '$refinement' twice: $why; ${read.selectFix}"))
    }
    movedMemberWrite(read, base)?.let { write ->
        diagnostics.add(Diagnostic("V12", "${read.demand}, but rule '${write.rule.name}' sets '${write.owner}.${write.member.name}', " +
            "so an '$refinement' could be given to a record that already has one; ${read.selectFix}"))
    }
    for (rule in model.rules.values) checkCreationsGuarded(read, rule, base)
}

/** The first write that sets, on a record that may be one of [base], the field [read] finds its record by.
 *  The creation guard counts the members each record has when one is created, and a member whose reference
 *  is set afterwards is counted for no one. A write to a shape [base] takes with `is`, or to a union it is
 *  an operand of, may set the field of one of its records (Reference §9). */
private fun Validator.movedMemberWrite(read: SingularRead, base: String): Write? =
    writes.firstOrNull { write -> model.typeAccepts(write.owner, base) && read.findsItsRecordBy(write.member) }

private fun Validator.checkCreationsGuarded(read: SingularRead, rule: RuleDecl, base: String) {
    val creations = rule.creationsWithLoops().filter { (creation, _) -> creation.shape == base }
    val reasonsWithLoops = creations.map { (creation, loops) -> uncountedCreationReason(read, rule, creation, base) to loops }
    val loopsOfCountedCreations = reasonsWithLoops.filter { (reason, _) -> reason == null }.map { (_, loops) -> loops }
    val reasons = reasonsWithLoops.mapNotNull { (reason, _) -> reason } +
        listOfNotNull(severalPerFiringReason(read, rule, loopsOfCountedCreations, base))
    for (reason in reasons) diagnostics.add(Diagnostic("V12", "$reason, or ${read.selectFix}"))
}

/**
 * Why [rule] could give a record a second member of the refinement with this [creation], or null when its
 * condition tests that the record the new member is created for has none. The test must count the members
 * by the field [read] finds its record by: a test by another field says nothing about that record.
 */
private fun Validator.uncountedCreationReason(read: SingularRead, rule: RuleDecl, creation: Creation, base: String): String? {
    val refinement = read.refinement
    val fieldsCounted = fieldsCountedForSubject(rule, creation, refinement, base)
    if (fieldsCounted.isEmpty())
        return "${read.demand}, but rule '${rule.name}' creates a '$base' without checking that no '$refinement' exists " +
            "for it, so two could exist at once; condition the rule on 'not exists $refinement for ...'"
    val fieldNotCounted = read.fieldsFoundBy.firstOrNull { field -> field !in fieldsCounted } ?: return null
    return "${read.demand} and finds it by '$fieldNotCounted', but rule '${rule.name}' creates a '$base' after checking only " +
        "that no '$refinement' exists with the same '${fieldsCounted.first()}', so two could exist with the same " +
        "'$fieldNotCounted'; create it with '$fieldNotCounted: this' in a rule conditioned on " +
        "'not exists ($refinement where $fieldNotCounted == this)'"
}

/**
 * Why the creations of [rule] that are each for the rule's subject, under a test that counted its members,
 * could still give the subject two: the test is made once for a firing, so it covers one creation, written
 * outside any `for each` block. [loopsOfCountedCreations] holds, for each such creation, the blocks around it.
 * Null when the rule creates at most one.
 */
private fun severalPerFiringReason(
    read: SingularRead, rule: RuleDecl, loopsOfCountedCreations: List<List<LoopBinding>>, base: String,
): String? {
    val createdInBlock = loopsOfCountedCreations.any { loops -> loops.isNotEmpty() }
    if (loopsOfCountedCreations.size < 2 && !createdInBlock) return null
    return "${read.demand}, but rule '${rule.name}' can create more than one '$base' each time it fires, and it checks " +
        "that no '${read.refinement}' exists once, before any of them is created, so two could exist at once; " +
        "create one '$base' in the rule, outside any 'for each' block"
}

/**
 * Anti-monotone: once an instance leaves R it can never re-enter, so guarded
 * creation bounds membership forever. v0's provable conjunct forms: `not
 * exists ...` (monotone while no rule deletes the witness — OQ37 — and no rule sets a field
 * the test reads, and the test does not read the date or the time), and `not <flag>`
 * where every writer assigns literal true (a one-way latch, checked against
 * the same write set V1 walks). Returns null when proven, else the reason.
 */
private fun Validator.antiMonotoneFailure(refinement: String, base: String): String? {
    val conjuncts = refPredicateConjuncts(RefName(refinement))
        ?: return "'$refinement' is defined with 'or' or 'not' around its conditions, and the compiler reads only " +
            "a plain 'and' of 'not exists ...' and 'not <flag>' tests"
    return conjuncts.firstNotNullOfOrNull { conjunct -> reentryReason(conjunct, refinement, base) }
}

/** Why a record that left [refinement] could join it again through [conjunct], or null when it cannot. */
private fun Validator.reentryReason(conjunct: Expr, refinement: String, base: String): String? {
    val tested = (conjunct as? NotExpr)?.inner
    return when {
        tested is ExistsExpr -> deletedWitnessReason(tested, refinement, base) ?: changedWitnessReason(tested, refinement, base)
        tested is PathExpr && tested.segs.isEmpty() -> unlatchedFlagReason(tested.root, refinement, base)
        else -> "a condition of '$refinement' is not a 'not exists ...' or 'not <flag>' test, so a record " +
            "that leaves '$refinement' could join it again"
    }
}

/** `not exists W`: the reason it fails when a rule deletes a record W can be, else null. W may be a shape
 *  others take with `is`, or a union, and then any of their records is one. [base] is the shape whose
 *  records the refinement holds, where a path in the test starts. */
private fun Validator.deletedWitnessReason(exists: ExistsExpr, refinement: String, base: String): String? {
    // 'not exists W' was anti-monotone because facts persisted; a
    // deleter of W makes re-entry by deletion possible (OQ37)
    val witnessBases = witnessShape(exists, base)?.let { shape -> model.basesOrSelf(shape) } ?: return null
    val witnessBase = witnessBases.firstOrNull { witnessBase -> witnessBase in model.deletedShapes } ?: return null
    return "a rule deletes '$witnessBase', so a record that left '$refinement' because a '$witnessBase' existed " +
        "could join it again when that '$witnessBase' is deleted"
}

/** `not exists W`: the reason it fails when a rule sets a field the test reads, or the test reads
 *  the date or the time, else null. `W for this` and a relationship such as `retirements` read the
 *  reference that says which record a W is for, so a rule setting it is found here. */
private fun Validator.changedWitnessReason(exists: ExistsExpr, refinement: String, base: String): String? {
    val reads = ReadSummary().also { summary -> model.collectExpr(exists, base, summary) }
    if (reads.readsTime)
        return "the 'not exists' test of '$refinement' reads the date or the time, so a record that left " +
            "'$refinement' could join it again as time passes"
    val fieldsRead = reads.fields + reads.collFields
    val changingWrite = writes.firstOrNull { write -> fieldsWritten(write).any { field -> field in fieldsRead } } ?: return null
    return "rule '${changingWrite.rule.name}' sets '${changingWrite.owner}.${changingWrite.member.name}', which the " +
        "'not exists' test of '$refinement' reads, so a record that left '$refinement' could join it again"
}

/** The field [write] sets, under each base shape the written record can be: a write made on a shape others
 *  take with `is`, or on a union, sets the field on a record of any of them (Reference §9). A read is
 *  recorded the same way (`Model.recordsHolding`), so the two are compared base shape by base shape. */
private fun Validator.fieldsWritten(write: Write): List<Pair<String, String>> =
    model.basesOrSelf(write.owner).map { writtenBase -> writtenBase to write.member.name }

/** The shape of the records `exists W for ...` or `exists (<source> where ...)` tests for: a shape
 *  named bare, the records a path from [base] reaches (`this.retirements`, `retirements`), or a
 *  `(W for ...)`. Those are the only sources the parser accepts in an `exists` (`parseBinding`).
 *  Null when a path does not resolve, which is refused with F1 elsewhere. */
private fun Validator.witnessShape(exists: ExistsExpr, base: String): String? {
    if (exists.shape != null) return exists.shape
    return when (val source = exists.collection?.bindings?.firstOrNull()?.source) {
        is PathExpr ->
            if (source.segs.isEmpty() && model.namesShapeOrRefinement(source.root)) source.root
            else model.pathElementShape(source, base)
        is ShapeForSource -> source.shape
        else -> null
    }
}

/** `not flag`: the reason it fails when a rule sets [flag] to anything but true on a record that may be
 *  one of [base], else null. */
private fun Validator.unlatchedFlagReason(flag: String, refinement: String, base: String): String? {
    val falseWriter = writes.firstOrNull { write ->
        model.typeAccepts(write.owner, base) && write.member.name == flag && write.value != BoolLit(true)
    } ?: return null
    return "rule '${falseWriter.rule.name}' sets '$flag' to something other than true, " +
        "so a record that left '$refinement' could join it again"
}

/** Flattened conjuncts of a refinement expression's predicates; null on or/not composition (fail closed). */
internal fun Validator.refPredicateConjuncts(refinementExpr: RefExpr): List<Expr>? = when (refinementExpr) {
    is RefName -> namedConjuncts(refinementExpr)
    is RefAnd -> {
        val leftConjuncts = refPredicateConjuncts(refinementExpr.left) ?: return null
        val rightConjuncts = refPredicateConjuncts(refinementExpr.right) ?: return null
        leftConjuncts + rightConjuncts
    }
    else -> null
}

/** A shape's or refinement's name with its `where`: the refinement's own conjuncts, then the `where`'s. */
private fun Validator.namedConjuncts(named: RefName): List<Expr>? {
    val definitionConjuncts = when (named.name) {
        in model.shapes -> emptyList()
        in model.refinements -> refPredicateConjuncts(model.refinements.getValue(named.name).expr)
        else -> null
    } ?: return null
    return definitionConjuncts + named.where?.let(::partsJoinedByAnd).orEmpty()
}

/** `this`: the rule's subject. */
private val thisPath = PathExpr("this")

/**
 * The fields by which [rule]'s condition counts the members of [refinement] its subject has, each of them a
 * field this [creation] gives the subject: the test and the creation then name one record through one field.
 * Accepted test spellings: `not exists R for this` (the field is the one that takes the subject) and
 * `not exists (R where field == this)`. Empty when the condition holds no such test.
 */
private fun Validator.fieldsCountedForSubject(rule: RuleDecl, creation: Creation, refinement: String, base: String): Set<String> {
    val scope = subjectScope(rule) ?: return emptySet()
    val fieldsSetToSubject = fieldsSetToSubject(creation, base, scope)
    val conjuncts = refPredicateConjuncts(rule.condition) ?: return emptySet()
    return conjuncts.mapNotNull { conjunct -> fieldCountedForSubject(conjunct, refinement, base, scope) }
        .filter { field -> field in fieldsSetToSubject }
        .toSet()
}

/** The fields [creation] sets to the subject: written `field = this`, or the one field of [base] a `for this` fills by type. */
private fun Validator.fieldsSetToSubject(creation: Creation, base: String, scope: String): Set<String> = buildSet {
    creation.fields.forEach { field -> if (field.value == thisPath) add(field.name) }
    if (creation.forExpr == thisPath) typeMatchedFields(base, thisPath, scope).singleOrNull()?.let { fieldName -> add(fieldName) }
}

/** The field [conjunct] counts the subject's members of [refinement] by, when it is `not exists R for this`
 *  or `not exists (R where field == this)`; null for any other condition. */
private fun Validator.fieldCountedForSubject(conjunct: Expr, refinement: String, base: String, scope: String): String? {
    val exists = (conjunct as? NotExpr)?.inner as? ExistsExpr ?: return null
    if (exists.shape == refinement && exists.forExpr == thisPath) return typeMatchedFields(base, thisPath, scope).singleOrNull()
    return exists.collection?.let { collection -> fieldComparedWithSubject(collection, refinement) }
}

/** The field of `(R where field == this)` or `(R where this == field)`; null for any other collection. */
private fun fieldComparedWithSubject(collection: CollectionExpr, refinement: String): String? {
    if (collection.bindings.singleOrNull()?.source != PathExpr(refinement)) return null
    val equality = collection.where as? Binary ?: return null
    if (equality.op != "==") return null
    return bareFieldBesideSubject(equality.left, equality.right) ?: bareFieldBesideSubject(equality.right, equality.left)
}

/** The name [fieldSide] spells when it is a bare field and [subjectSide] is `this`. */
private fun bareFieldBesideSubject(fieldSide: Expr, subjectSide: Expr): String? =
    (fieldSide as? PathExpr)?.takeIf { path -> subjectSide == thisPath && path.segs.isEmpty() }?.root
