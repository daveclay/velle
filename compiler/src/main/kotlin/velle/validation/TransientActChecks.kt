package velle.validation

import velle.*
import velle.proof.Condition
import velle.proof.ProverVerdict

// ── V17/V18: transient acts (Reference §4, "Acts that are not stored") ────────────────
//
// An unstored act exists only within its own commit's transaction — an
// input to the state, not a member of it. V17 (isolation): nothing durable
// or later may depend on it. V18 (totality): every act gets a response
// — an act with no effect would be ignored with no record it ever
// arrived. The prover is asked whether an act can arrive that no rule runs
// for, no `never` rejects, and no stored part comes with; only a proof that
// none can passes.

internal fun Validator.checkTransients() {
    if (model.transients.isEmpty()) return
    checkEveryTransientShapeArrivesWithAnAct()
    checkNoFieldTypedTransient()
    checkNoExpressionReadsTransient()
    checkNoRuleCreatesTransient()
    for (rule in model.rules.values) checkRuleOverTransientFiresAtCommit(rule)
    checkEveryActHasAnEffect()
}

// ── V17: a transient shape arrives with an act ───────────────────────────

/** Nothing else brings a record of a transient shape, so one that no act carries never has a record. */
private fun Validator.checkEveryTransientShapeArrivesWithAnAct() {
    for (shape in model.shapes.values) {
        if (!shape.transient || shape.exposed) continue
        val withItsTakers = model.basesOf(shape.name) + shape.name
        if (model.exposed.any { act -> model.closureShapes(act).any { arriving -> arriving in withItsTakers } }) continue
        diagnostics.add(Diagnostic("V17", "no act carries '${shape.name}', and a transient shape arrives only with an act, named in its 'with' (Reference §6). " +
            "Name it in the 'with' of an act, or declare it 'shape ${shape.name}' when its records are stored"))
    }
}

// ── V17: no property anywhere may be typed to a transient shape ──────────

private fun Validator.checkNoFieldTypedTransient() {
    model.shapes.forEach { (name, shape) -> shape.members.forEach { member -> checkFieldNotTypedTransient(name, member) } }
    model.refinements.forEach { (name, refinement) -> refinement.members.forEach { member -> checkFieldNotTypedTransient(name, member) } }
}

private fun Validator.checkFieldNotTypedTransient(owner: String, member: Member) {
    val (fieldName, type) = when (member) {
        is StoredProp -> member.name to member.type
        is DerivedProp -> member.name to member.type
        else -> return
    }
    val relation = type as? RelType ?: return
    // a stored part's own field that points at what the part arrived with is never stored (Reference §6)
    if (StoredPartField(owner, fieldName) in model.fieldsPointingAtUnstored) return
    // a field typed with a taken shape that an unstored act takes would reference
    // the act's record (Reference §9, "Sharing a field across shapes"), unless the
    // field's owner is a part of that taker's own closure (Reference §6)
    if (relation.shape in model.sharedShapes) return checkTakenShapeField(owner, fieldName, relation.shape)
    if (relation.shape !in model.transients) return
    // a part of an unstored act's closure points at its container, and two
    // shapes of one closure may point at each other (Reference §6)
    if (model.sameTransientClosure(owner, relation.shape)) return
    diagnostics.add(Diagnostic("V17", "'$owner.$fieldName' references ${model.transientKind(relation.shape)} '${relation.shape}' — " +
        "it exists only within its own commit's transaction, so nothing durable " +
        "may point at it; copy the fields the outcome needs instead"))
}

private fun Validator.checkTakenShapeField(owner: String, fieldName: String, takenShape: String) {
    model.basesOf(takenShape)
        .filter { taker -> taker in model.transients && !model.sameTransientClosure(owner, taker) }
        .forEach { taker ->
            diagnostics.add(Diagnostic("V17", "'$owner.$fieldName' is typed with '$takenShape', and ${model.transientKind(taker)} '$taker' is $takenShape — " +
                "a record of it exists only within its own commit's transaction, so nothing durable " +
                "may point at it; copy the fields the outcome needs instead"))
        }
}

// ── V17: the transient shape's name may appear in no expression ──────────
//
// Even from its own refinement family, that is a read across acts. Two
// exceptions: a rule or refinement over a shape an unstored act takes with
// `is` runs inside that act's own commit, so narrowing to the act there
// reads the record at hand (Reference §9, "Sharing a field across shapes"),
// and a rule over the act narrows a part of its own closure the same way;
// and a derived property of the act, or of a part of its closure, that reads
// a shape of the same closure is read inside that commit too, as the inverse
// a part's back-reference infers is (Reference §6, "An act that is not
// kept, with its parts")

private fun Validator.checkNoExpressionReadsTransient() {
    val transientSubjectsBySite = transientSubjectsBySite()
    val transientShapeBySite = model.transients.associateBy { shape -> "shape '$shape'" }
    forEachSpecExpr { site, expr ->
        val mentioned = transientMentionedBy(expr, transientSubjectsBySite[site].orEmpty()) ?: return@forEachSpecExpr
        val readingShape = transientShapeBySite[site]
        if (readingShape != null && model.sameTransientClosure(readingShape, mentioned)) return@forEachSpecExpr
        diagnostics.add(Diagnostic("V17", "$site reads ${model.transientKind(mentioned)} '$mentioned' — " +
            "it is not kept after its commit, so no expression may query it; " +
            "read the durable outcomes its rules produced instead"))
    }
}

/** The unstored act [expr] names, or null; [siteSubjects] are the unstored acts its site's subject spans. */
private fun Validator.transientMentionedBy(expr: Expr, siteSubjects: Set<String>): String? {
    fun transientOrNull(shape: String?) = shape?.takeIf { name -> name in model.transients }
    return when (expr) {
        is PathExpr -> transientOrNull(expr.root)
        is ExistsExpr -> transientOrNull(expr.shape) ?: transientOrNull(firstSourceRoot(expr))
        is SingularFor -> transientOrNull(expr.shape)
        is ShapeForSource -> transientOrNull(expr.shape)
        is IsExpr -> transientNarrowedTo(expr, siteSubjects)
        else -> null
    }
}

/** The root name of the first source `exists (...)` queries, when that source is a path. */
private fun firstSourceRoot(exists: ExistsExpr): String? =
    (exists.collection?.bindings?.firstOrNull()?.source as? PathExpr)?.root

/** The transient refinement [narrowing] narrows to, or null when it is none or lies in the closure of one of [siteSubjects]. */
private fun Validator.transientNarrowedTo(narrowing: IsExpr, siteSubjects: Set<String>): String? {
    val refinement = narrowing.refinement ?: return null
    val narrowedBase = model.baseOf(refinement) ?: refinement
    if (narrowedBase !in model.transients) return null
    if (siteSubjects.any { subject -> model.sameTransientClosure(subject, narrowedBase) }) return null
    return refinement
}

/** The unstored acts each rule's, refinement's, and `never`'s subject spans, by the site name
 *  [forEachSpecExpr] reports: non-empty only for a subject that is a shape such an act
 *  takes with `is`, or a refinement of one. */
private fun Validator.transientSubjectsBySite(): Map<String, Set<String>> {
    val bySite = mutableMapOf<String, Set<String>>()
    for (rule in model.rules.values) {
        val subject = subjectScope(rule) ?: continue
        bySite["rule '${rule.name}'"] = model.basesOf(subject).filter { base -> base in model.transients }.toSet()
    }
    for (name in model.refinements.keys)
        bySite["shape '$name'"] = model.basesOf(name).filter { base -> base in model.transients }.toSet()
    for (never in model.nevers)
        bySite[neverSite(never)] = model.basesOfExpr(never.target).filter { base -> base in model.transients }.toSet()
    return bySite
}

// ── V17: only the boundary commits an unstored act ───────────────────────

/** A rule-created instance would persist, contradicting the marker. */
private fun Validator.checkNoRuleCreatesTransient() {
    for (rule in model.rules.values) {
        rule.body.statements().filterIsInstance<Creation>().filter { creation -> creation.shape in model.transients }.forEach { creation ->
            diagnostics.add(Diagnostic("V17", "rule '${rule.name}' creates ${model.transientKind(creation.shape)} '${creation.shape}' — " +
                "a transient shape arrives as input at the boundary, never as a rule's effect"))
        }
    }
}

/** V17: rules over an unstored act fire only at its one commit. */
private fun Validator.checkRuleOverTransientFiresAtCommit(rule: RuleDecl) {
    val subject = subjectScope(rule) ?: return
    val act = model.basesOf(subject).firstOrNull { base -> base in model.transients } ?: return
    if (rule.leaving)
        diagnostics.add(Diagnostic("V17", "rule '${rule.name}' — 'when ${rule.trigger.keyword.trim()}' over ${model.transientKind(act)} '$act' " +
            "is meaningless: its refinements are evaluated exactly once, at the commit; there are no exits"))
    if (rule.preposition == "after" || rule.triggers.any { trigger -> trigger != "commit" })
        diagnostics.add(Diagnostic("V17", "rule '${rule.name}' — ${model.transientKind(act)} '$act' is gone before any " +
            "'after commit' firing or tick runs; handle it at its commit, and hang asynchronous work " +
            "off a durable intent the handling rule creates"))
}

// ── V18: every act gets a response ───────────────────────────────────
//
// Every act has an effect: a rule runs for it, a `never` rejects it with
// nothing kept (Reference §4; §21), or a part that arrives with it is stored
// (Reference §6), which is the whole effect as it is for a stored act.

private fun Validator.checkEveryActHasAnEffect() {
    for (act in model.transients.filter { transient -> model.transientClosureOf[transient] == transient }) checkActHasAnEffect(act)
}

private fun Validator.checkActHasAnEffect(act: String) {
    // a rule or `never` over a taken shape the act takes covers the act too (Reference §9)
    val handlers = model.rules.values.filter { rule ->
        !rule.leaving && subjectScope(rule)?.let { subject -> act in model.basesOf(subject) } == true
    }
    val refusals = model.nevers.filter { never -> act in model.basesOfExpr(never.target) }
    if (handlers.any { rule -> isBareOver(act, rule.condition) } || refusals.any { never -> isBareOver(act, never.target) }) return
    val storedCollections = collectionsOfStoredParts(act)
    val effects = handlers.map { rule -> rule.condition } + refusals.map { never -> never.target } +
        storedCollections.map { collection -> RefName(act, where = NotExpr(isEmptyCollection(collection))) }
    val verdict = ProverVerdict(act, conditions.coverEvery(act, effects.map { effect -> Condition.Membership(effect) }))
    if (verdict.checkAddsNothing) return
    if (verdict.couldNotTell) {
        diagnostics.add(Diagnostic.notice("V18", "the compiler could not tell whether every '$act' that arrives at runtime has " +
            "${effectsInWords(storedCollections)}, because ${verdict.notProvenInWords}. '$act' is not stored, so one with none of these " +
            "would be ignored with no record that the act arrived (Reference §4)"))
        return
    }
    diagnostics.add(Diagnostic("V18", "${withoutEffectInWords(act, verdict, storedCollections)}. '$act' is not stored, so this one would be " +
        "ignored with no record that the act arrived. ${rejectingNoStoredParts(act, storedCollections)} a rule over '$act' with no condition, " +
        "reject the rest with 'never ($act where not P)' beside a rule on 'P', or write one rule whose reason is a conditional " +
        "value (Reference §4)"))
}

/** The collections of parts that arrive with [act] and are stored, whatever kind each part is (Reference §6). */
private fun Validator.collectionsOfStoredParts(act: String): List<String> =
    model.closures[act].orEmpty()
        .filter { edge -> !edge.byValue && model.basesOf(edge.partShape).all { part -> model.shapes[part]?.transient == false } }
        .map { edge -> edge.prop }

/** `count(this.collection) == 0` */
private fun isEmptyCollection(collection: String): Expr =
    Binary("==", AggCall("count", CollectionExpr(listOf(Binding(PathExpr("this", listOf(Seg(collection, viaQdot = false))))))), IntLit(0))

private fun effectsInWords(storedCollections: List<String>): String =
    if (storedCollections.isEmpty()) "a rule that runs for the act or a 'never' that rejects the act"
    else "a rule that runs for the act, a 'never' that rejects the act, or a stored part"

/** "an Act with outcome \"error\" can arrive at runtime with no rule ...", or why the compiler cannot prove none can. */
private fun withoutEffectInWords(act: String, verdict: ProverVerdict, storedCollections: List<String>): String {
    val orStoredPart = if (storedCollections.isEmpty()) "" else ", and with no stored part"
    verdict.exampleInWords?.let { example ->
        return "$example can arrive at runtime with no rule that runs for the act and no 'never' that rejects the act$orStoredPart"
    }
    return "the compiler cannot prove that every '$act' that arrives at runtime has ${effectsInWords(storedCollections)}, " +
        "because ${verdict.notProvenInWords}"
}

/** The start of the advice, up to its verb: how to reject an act that brings no stored part, when the act has any. */
private fun rejectingNoStoredParts(act: String, storedCollections: List<String>): String {
    if (storedCollections.isEmpty()) return "Add"
    val noParts = storedCollections.joinToString(" and ") { collection -> "count($collection) == 0" }
    return "Reject an act that brings no stored part with 'never ($act where $noParts)'. Or add"
}

/** [condition] is the bare [act], or a bare shape it takes, with no `where`. */
private fun Validator.isBareOver(act: String, condition: RefExpr): Boolean {
    val named = condition as? RefName ?: return false
    return (named.name == act || named.name in model.sharedShapes) && named.where == null
}
