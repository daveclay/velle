package velle

/**
 * The commit-kind vocabulary shared by the diagram generators (diagrams.md):
 * every observable change in a running Velle system is a
 * creation, a rule's field write, or the passage of time (`today`/`now`
 * advancing, schedule ticks). Each generator asks the same two questions —
 * which kinds can this spec produce, and can a given kind change what a given
 * predicate reads — so the answers live here. Both are deliberate
 * over-approximations, matching the runtime's relevance gating: a diagram that
 * omits a possible cause lies, one that shows an unreachable one merely hedges.
 */
internal sealed interface CommitKind {
    data class Create(val shape: String) : CommitKind
    data class Assign(val shape: String, val field: String) : CommitKind
    /** A rule's `delete` of an instance of [shape] (OQ37). */
    data class Delete(val shape: String) : CommitKind
    data object TimePasses : CommitKind
}

/** A commit kind paired with a human-readable origin that can produce it. For a rule's
 *  creation, [creations] are the rule's creation statements of that shape, read for the values
 *  they give; empty for every other cause, an act arriving among them. [act] is the act whose
 *  commit holds the new record, the act's own or one that arrives with it as a part; null for
 *  every other cause. */
internal data class Cause(val kind: CommitKind, val label: String, val creations: List<Creation> = emptyList(), val act: String? = null)

internal class KindCatalog(private val model: Model) {

    /** Every kind a running system can produce, each with its origin: the
     *  acts, the rule bodies, and time itself. */
    val causes: List<Cause> by lazy {
        buildList {
            for (act in model.exposed) for (newRecord in recordsArrivingWith(act)) add(Cause(newRecord, "commit$act", act = act))
            for (rule in model.rules.values) for (k in producedKinds(rule)) when (k) {
                is CommitKind.Create -> add(Cause(k, "${rule.name} inserts ${k.shape}", creationsOf(rule, k.shape)))
                is CommitKind.Assign -> add(Cause(k, "${rule.name} writes ${k.shape}.${k.field}"))
                is CommitKind.Delete -> add(Cause(k, "${rule.name} deletes ${k.shape}"))
                CommitKind.TimePasses -> {}
            }
            add(Cause(CommitKind.TimePasses, "time passes"))
        }.distinct()
    }

    /**
     * The new records one commit of [act] can hold: the act's own, and a record of every shape
     * that can arrive with it as a part, the parts of parts among them (Reference §6, "Inline part
     * creation"). A part that may be left out is listed, since it may arrive.
     */
    fun recordsArrivingWith(act: String): List<CommitKind.Create> =
        model.closureShapes(act).map { shape -> CommitKind.Create(shape) }

    /** The creation statements of [rule]'s body that create a record of [shape]. */
    fun creationsOf(rule: RuleDecl, shape: String): List<Creation> =
        rule.creations().filter { creation -> creation.shape == shape }

    /** The commit kinds a rule's body performs, at owner-shape granularity. */
    fun producedKinds(rule: RuleDecl): List<CommitKind> {
        val subject = (rule.condition as? RefName)?.name ?: model.baseOfExpr(rule.condition)
        val out = mutableListOf<CommitKind>()
        // an assignment writes through any name the rule binds: a `for each` name, the actor, a creation's `as` name
        val shapeByName = model.namesBoundIn(rule)
        for (item in rule.body.statements()) when (item) {
            is ForEach -> {} // its statements follow, flattened
            is Creation -> out.add(CommitKind.Create(item.shape))
            is Assignment -> {
                val t = item.target
                val ownerScope =
                    if (t.segs.isEmpty()) subject
                    else model.pathElementShape(PathExpr(t.root, t.segs.dropLast(1)), subject ?: continue, shapeByName)
                val owner = ownerScope?.let { model.baseOf(it) } ?: continue
                val field = if (t.segs.isEmpty()) t.root else t.segs.last().name
                out.add(CommitKind.Assign(owner, field))
            }
            is DeleteStmt -> {
                val t = item.target
                val shape =
                    if (t.root == "this" && t.segs.isEmpty()) subject?.let { model.baseOf(it) }
                    else subject?.let { model.pathElementShape(t, it, shapeByName) }?.let { model.baseOf(it) }
                shape?.let { out.add(CommitKind.Delete(it)) }
            }
            ThenMarker -> {}
        }
        return out
    }

    /**
     * Can deleting an instance of [k]'s shape change what a predicate over that
     * same shape reads for OTHER instances? The deleted instance's own fields
     * vanish with it — that is exit by deletion, not a predicate flip (Reference
     * §13), so a predicate-exit rule sees such a deletion only through the
     * consults the predicate makes of the shape.
     */
    fun deletionTouchesOthers(k: CommitKind.Delete, s: ReadSummary): Boolean = s.opaque ||
        k.shape in shapesConsulted(s) ||
        (s.fields + s.collFields).any { (o, f) ->
            model.membersOf(o)[f]?.type?.instanceShape()?.let { k.shape in model.basesOf(it) } == true
        }

    /**
     * Can creating a record of [creation]'s shape change what a predicate reads on a record that
     * was already there? A creation writes no field of another record. It joins every count and
     * test of its shape by name, and the inverse relationship of each record it names, so the
     * predicate changes only where it counts or tests records of that shape.
     */
    fun creationTouchesOthers(creation: CommitKind.Create, reads: ReadSummary): Boolean =
        reads.opaque || creation.shape in shapesConsulted(reads)

    /**
     * The base shapes whose records a predicate counts or tests by name. A name is recorded as the author
     * wrote it, and a shape others take with `is`, a union, or a refinement stands for the base shapes
     * whose records it holds, which are the shapes a new or a deleted record names (Reference §9).
     */
    private fun shapesConsulted(s: ReadSummary): Set<String> =
        (s.existsShapes + s.collShapes).flatMap { nameWritten -> model.basesOrSelf(nameWritten) }.toSet()

    /**
     * Can this kind change the value of a predicate with this read summary on a record that was already
     * there? A new record can only where the predicate counts or tests its shape ([creationTouchesOthers]),
     * which is the test the running system makes of what a commit created (`ConditionWatcher.canChangeUnder`).
     * A field of the new record's shape read through a reference changes nothing: no record that was already
     * there names the new one. Whether a new record of the predicate's own subject is born holding it is
     * asked apart, by each caller.
     */
    fun touches(k: CommitKind, s: ReadSummary): Boolean = s.opaque || when (k) {
        is CommitKind.Create -> creationTouchesOthers(k, s)
        is CommitKind.Assign ->
            (k.shape to k.field) in s.fields || (k.shape to k.field) in s.collFields
        // a deletion flips existence/aggregate consults of the shape and turns
        // reference reads at it absent (OQ37): the consults, every field read on the shape, and the ref-target check
        is CommitKind.Delete ->
            k.shape in shapesConsulted(s) ||
                s.fields.any { it.first == k.shape } || s.collFields.any { it.first == k.shape } ||
                (s.fields + s.collFields).any { (o, f) ->
                    model.membersOf(o)[f]?.type?.instanceShape()?.let { k.shape in model.basesOf(it) } == true
                }
        CommitKind.TimePasses -> s.readsTime
    }
}

/** Mermaid line-content hygiene: '#' opens an entity code, ';' ends a statement. */
internal fun mermaidEsc(s: String) = s.replace("#", "no.").replace(";", ",")
