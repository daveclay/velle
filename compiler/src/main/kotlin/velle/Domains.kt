package velle

import velle.spec.Narrowings
import velle.spec.NamesAtFilter
import velle.spec.TestedPaths
import velle.spec.PathStart
import velle.spec.ResolvedPath
import velle.spec.Scope as PathScope
import velle.spec.partsJoinedByAnd

/**
 * Serialization-domain derivation (OQ40): per act — and per
 * schedule-fired rule, per firing — the set of **queue keys** the envelope's
 * work revolves around. Two envelopes conflict iff their domains intersect;
 * U3 obligates serialization exactly between conflicting envelopes, so the
 * domain is the complete statement of what an implementation must queue
 * conflicting work on, and everything outside it is safe to run in parallel.
 *
 * The derivation walks the envelope's whole may-fire cascade (the act commit,
 * every commit-watched rule it can wake — `after commit` firings included,
 * since the act's contract covers the work it causes — plus the invariants
 * and capture refinements evaluated inside the envelope), attributing every
 * read and write to a key. The soundness structure is fail-closed, the same
 * shape ReadSummary's `opaque` already has: **every step either attributes a
 * key or widens — no branch may silently narrow.** Erring wide only makes
 * envelopes wait that didn't need to; erring narrow is the double deposit.
 *
 * Key attribution:
 *  - An instance reached from the envelope's subject by stored to-one hops
 *    keys as that path ([QueueKey.Path]) — evaluated per call, it names the
 *    row conflicting work queues on ("deposits queue per account").
 *  - An instance created inside the envelope is conflict-free by construction
 *    (no concurrent envelope can reference an uncommitted row), but each
 *    keyed instance its to-one fields reference joins the domain — the
 *    writer's half of the phantom conflict, meeting the guard read
 *    (`not exists Witness for X`) on X's key.
 *  - A correlated scan collapses to its key: reading a relationship
 *    collection (an inferred inverse), or a shape correlated back to a keyed
 *    instance (`for this`, `field == <keyed path>`), keys on the correlating
 *    instance, never on the whole shape.
 *  - A value correlation (`other.email == this.email` under a uniqueness
 *    `never`) keys on the committed **value** ([QueueKey.ValueOf]) — there is
 *    no shared row to lock, because neither row exists yet.
 *  - Everything else — an aggregate rooted at a bare shape with no path back
 *    to any key, an opaque read, a path the walker cannot resolve — widens to
 *    the whole shape ([Widening]), and the widening names the read that
 *    caused it. `tolerates contention` on the declaration carrying the read
 *    marks the width deliberate (severity ruling 2026-08-18: advisory, A5).
 *
 * A tick-fired rule's member *scan* is deliberately outside the firing's
 * domain: subject selection runs against settled state and stragglers heal at
 * the next tick (the guard-self-healing design, OQ40 "Ticks and sweeps");
 * each firing's own footprint — subject row included, it is persisted — is in.
 */
class DomainAnalysis(private val model: Model) {

    /** Per act: the derived domain of its commit envelope. */
    val actDomains: Map<String, SerializationDomain> by lazy {
        model.exposed.associateWith { act ->
            val acc = Acc()
            // the act's own creation is the writer's half of any phantom
            // conflict: a reader correlating on one of its to-one references
            // (`exists Issuance for this`) keys on the referenced row, so the
            // commit keys each reference someone can correlate on — even when
            // no rule fires in the envelope at all
            for ((field, anchor) in actAnchor(act).fields) {
                val target = (model.shapes.getValue(act).members.filterIsInstance<StoredProp>()
                    .first { it.name == field }.type as RelType).shape
                if (correlatable(act, field, target))
                    acc.key(anchor, act, "creates $act with an unkeyable '$field'", "commit$act", tolerated = false)
            }
            process(mutableListOf(Event.Create(act, actAnchor(act))), acc)
            acc.toDomain()
        }
    }

    /** Per rule: the derived domain of one firing of it on its own, as a
     *  schedule or the after-commit queue runs it, keys relative to the swept
     *  subject (`this`, `this.account`, ...). The runtime values these at
     *  admission for every firing that is its own envelope. */
    val firingDomains: Map<String, SerializationDomain> by lazy {
        model.rules.values.associate { r ->
            val acc = Acc()
            val events = mutableListOf<Event>()
            fireRule(r, Anchor.Reach(emptyList()), acc, events)
            process(events, acc)
            r.name to acc.toDomain()
        }
    }

    /** Per schedule-fired rule: the derived domain of one firing ([firingDomains] for the rules a schedule runs). */
    val scheduledRuleDomains: Map<String, SerializationDomain> by lazy {
        firingDomains.filterKeys { name -> model.rules.getValue(name).triggers.any { it != "commit" } }
    }

    /** Widenings that price per *commit* — act-envelope widths only, grouped
     *  by the declaration whose read caused them: the input to A5 and to
     *  dead-tolerance detection. A width living only in a schedule-fired
     *  rule's own firing is priced at the cadence, not per commit — that is
     *  the cadence discharge (OQ40), so it does not warn. */
    fun commitWidenings(): Map<String, List<Widening>> =
        actDomains.values.flatMap { it.widenings }.groupBy { it.declaration }

    // ── anchors: how the walker names an instance ────────────────────────────

    /** What the derivation knows about which instance an expression reaches. */
    private sealed interface Anchor {
        /** A persisted instance the subject's stored to-one path reaches; empty = the subject itself. */
        data class Reach(val segs: List<String>) : Anchor
        /** Created inside this envelope — conflict-free; to-one fields carry their
         *  anchors, and [scalars] says where each scalar field's value can be read
         *  before the envelope runs (a creation literal copying the act's own
         *  field, Reference §14), for the value keys that correlate on it. */
        data class Fresh(val fields: Map<String, Anchor>, val scalars: Map<String, ValueSource> = emptyMap()) : Anchor
        /** An element of a scan correlated to [of] — keys to [of]. When [back]
         *  names the correlating to-one field, hopping it lands exactly on
         *  [of]; every other hop is unknowable. */
        data class Corr(val of: Anchor, val back: String? = null) : Anchor
        /** Correlated on a committed value, not a row — reads of exactly that field
         *  are covered. [source] is where the envelope reads that value before its
         *  work runs; null when it cannot, and the key takes the shape's width. */
        data class ValCorr(val shape: String, val field: String, val source: ValueSource?) : Anchor
        /** No attribution — every read here widens. */
        data object Unknown : Anchor
    }

    private val maxPath = 8
    private val maxFreshDepth = 4

    private fun anchorKey(a: Anchor): String = when (a) {
        is Anchor.Reach -> "r:" + a.segs.joinToString(".")
        is Anchor.Fresh -> "f(" + a.fields.entries.sortedBy { it.key }
            .joinToString(",") { "${it.key}=${anchorKey(it.value)}" } +
            a.scalars.entries.sortedBy { it.key }.joinToString("") { ";${it.key}<${it.value}" } + ")"
        is Anchor.Corr -> "c(${anchorKey(a.of)}|${a.back})"
        is Anchor.ValCorr -> "v:${a.shape}.${a.field}<${a.source}"
        Anchor.Unknown -> "?"
    }

    /** Hop a to-one field off an anchored instance. */
    private fun extend(a: Anchor, field: String): Anchor = when (a) {
        is Anchor.Reach -> if (a.segs.size < maxPath) Anchor.Reach(a.segs + field) else Anchor.Unknown
        is Anchor.Fresh -> a.fields[field] ?: Anchor.Unknown
        is Anchor.Corr -> if (field == a.back) a.of else Anchor.Unknown
        else -> Anchor.Unknown
    }

    private fun freshDepth(a: Anchor): Int = when (a) {
        is Anchor.Fresh -> 1 + (a.fields.values.maxOfOrNull { freshDepth(it) } ?: 0)
        is Anchor.Corr -> freshDepth(a.of)
        else -> 0
    }

    /** A created instance's anchor, with a depth cap so creation chains in
     *  rule cycles cannot mint unboundedly-nested anchors (beyond the cap the
     *  references degrade to Unknown — wide, never wrong). */
    private fun freshOf(fields: Map<String, Anchor>, scalars: Map<String, ValueSource>): Anchor.Fresh =
        if (fields.values.any { freshDepth(it) >= maxFreshDepth })
            Anchor.Fresh(fields.mapValues { Anchor.Unknown })
        else Anchor.Fresh(fields, scalars)

    /** The act's own instance: fresh, with each supplied to-one reference
     *  anchored as the path that reads it off the input, and each supplied
     *  scalar sourced from the input the same way. */
    private fun actAnchor(act: String): Anchor.Fresh {
        val props = model.shapes.getValue(act).members.filterIsInstance<StoredProp>()
        val fields = props.mapNotNull { p ->
            (p.type as? RelType)?.takeIf { !it.many }?.let { p.name to Anchor.Reach(listOf(p.name)) as Anchor }
        }.toMap()
        val scalars = props.filter { it.type !is RelType }.associate { it.name to ValueSource.Reach(emptyList(), it.name) }
        return Anchor.Fresh(fields, scalars)
    }

    // ── the cascade: events, watchers, subjects ──────────────────────────────

    private sealed interface Event {
        val shape: String

        data class Create(override val shape: String, val anchor: Anchor) : Event {
            val fieldAnchors: Map<String, Anchor>
                get() = (anchor as? Anchor.Fresh)?.fields ?: emptyMap()
        }
        data class Assign(override val shape: String, val field: String, val owner: Anchor) : Event
    }

    private class Watcher(
        val label: String,          // "rule X" | "never #1" | "refinement R"
        val condition: RefExpr,
        val base: String,
        val summary: ReadSummary,
        val sensShapes: Set<String>,
        val rule: RuleDecl?,        // null for nevers / capture refinements
        val tolerated: Boolean,
        val capturedProps: List<Pair<String, DerivedProp>> = emptyList(), // (owner refinement, prop)
    )

    /** Everything evaluated inside a commit envelope: commit-watched rules
     *  (after-commit included — the act's contract covers the work it causes),
     *  the invariants, and the capture-carrying refinements. */
    private val watchers: List<Watcher> by lazy {
        buildList {
            for (r in model.rules.values) {
                if (!(r.preposition == null || "commit" in r.triggers)) continue
                val base = model.baseOfExpr(r.condition) ?: continue
                add(watcherOf("rule ${r.name}", r.condition, base, r, r.toleratesContention))
            }
            model.nevers.forEachIndexed { i, n ->
                val base = model.baseOfExpr(n.target) ?: return@forEachIndexed
                add(watcherOf("${n.keyword} #${i + 1}", n.target, base, null, n.toleratesContention))
            }
            for ((name, r) in model.refinements) {
                val props = r.members.filterIsInstance<DerivedProp>().filter { it.captured }
                if (props.isEmpty()) continue
                val base = model.baseOf(name) ?: continue
                add(watcherOf("refinement $name", RefName(name), base, null, tolerated = false,
                    captured = props.map { name to it }))
            }
        }
    }

    private fun watcherOf(
        label: String, condition: RefExpr, base: String, rule: RuleDecl?,
        tolerated: Boolean, captured: List<Pair<String, DerivedProp>> = emptyList(),
    ): Watcher {
        val s = model.summaryOfRefExpr(condition)
        val sens = (s.existsShapes + s.collShapes).mapNotNull(model::declaredBaseOf).toSet()
        return Watcher(label, condition, base, s, sens, rule, tolerated, captured)
    }

    /** Can this event change the watcher's member set? Mirrors the runtime's
     *  relevance gating (Runtime.relevant) — an over-approximation. */
    private fun relevant(w: Watcher, e: Event): Boolean {
        if (w.summary.opaque) return true
        return when (e) {
            is Event.Create ->
                e.shape == w.base || e.shape in w.sensShapes ||
                    w.summary.fields.any { it.first == e.shape } ||
                    w.summary.collFields.any { it.first == e.shape }
            is Event.Assign ->
                e.shape in w.sensShapes ||
                    (e.shape to e.field) in w.summary.fields ||
                    (e.shape to e.field) in w.summary.collFields
        }
    }

    /**
     * The subject anchors a watcher can be evaluated at, given the event that
     * woke it. Same base: the event's own instance (cross-envelope coverage of
     * sibling subjects rests on the symmetric-evaluation argument — any
     * envelope hosting an affected sibling evaluates this watcher too and
     * records the mirrored access). Foreign shape, two correlation
     * directions:
     *  - **reverse** — the watcher consults the event's shape through a field
     *    of that shape (an inferred inverse, `for this`, `f == this`): each
     *    affected subject is the instance the field names, read off the event;
     *  - **forward** — the watcher's base points at the event's shape through
     *    its own to-one field g (`this.g is Locked`): the affected subjects
     *    are exactly the base rows whose g references the touched instance —
     *    a correlated set, anchored [Anchor.Corr] with g as the back-link.
     * No recognized correlation → [Anchor.Unknown]: the walk then widens
     * every read, which is the honest answer.
     */
    private fun subjectAnchors(w: Watcher, e: Event): List<Anchor> {
        val eventBase = model.baseOf(e.shape) ?: e.shape
        val eventAnchor = when (e) {
            is Event.Create -> e.anchor
            is Event.Assign -> e.owner
        }
        if (eventBase == w.base) return listOf(eventAnchor)
        val subjects = mutableListOf<Anchor>()
        for ((_, field) in correlationFields(w).filter { it.first == eventBase }) {
            subjects.add(
                when (e) {
                    is Event.Create -> e.fieldAnchors[field] ?: Anchor.Unknown
                    is Event.Assign -> extend(e.owner, field)
                }
            )
        }
        model.shapes[w.base]?.members?.filterIsInstance<StoredProp>()
            // a reference typed with a union or a taken shape points at each of its bases (Reference §9)
            ?.filter { (it.type as? RelType)?.let { t -> !t.many && model.namesShapeOrRefinement(t.shape) && eventBase in model.basesOf(t.shape) } == true }
            ?.forEach { subjects.add(Anchor.Corr(eventAnchor, it.name)) }
        if (subjects.isEmpty()) subjects.add(Anchor.Unknown)
        return subjects
    }

    /**
     * (foreign shape, to-one field of it) pairs through which the watcher's
     * condition consults that shape *correlated to the subject*: an inferred
     * inverse collection read off the subject, `exists T for this`,
     * `(T for this)`, or a scan filtered by `field == this`. Collected
     * syntactically; a correlation this walk misses just leaves the subject
     * Unknown — wide, never wrong.
     */
    private val correlationCache = mutableMapOf<String, Set<Pair<String, String>>>()

    private fun correlationFields(w: Watcher): Set<Pair<String, String>> =
        correlationCache.getOrPut(w.label) {
            val out = mutableSetOf<Pair<String, String>>()
            collectCorrelations(w.condition, out, mutableSetOf())
            out
        }

    private fun collectCorrelations(e: RefExpr, out: MutableSet<Pair<String, String>>, seen: MutableSet<String>) {
        when (e) {
            is RefName -> {
                if (e.name in model.refinements && seen.add(e.name))
                    collectCorrelations(model.refinements.getValue(e.name).expr, out, seen)
                e.where?.let { corrExpr(it, e.name, out, seen) }
            }
            is RefNot -> collectCorrelations(e.inner, out, seen)
            is RefAnd -> { collectCorrelations(e.left, out, seen); collectCorrelations(e.right, out, seen) }
            is RefOr -> { collectCorrelations(e.left, out, seen); collectCorrelations(e.right, out, seen) }
        }
    }

    /** [atSubject] is true where a bare name is a member of the condition's subject, false inside a filter over another shape. */
    private fun corrExpr(e: Expr, scope: String, out: MutableSet<Pair<String, String>>, seen: MutableSet<String>, atSubject: Boolean = true) {
        // a refinement the subject is tested against, `Fined` or `this is Fined`, correlates as its own condition does
        fun subjectRefinement(name: String?) {
            if (name != null && name in model.refinements && seen.add(name)) collectCorrelations(model.refinements.getValue(name).expr, out, seen)
        }
        fun inverseAt(p: PathExpr) {
            // a subject-rooted read of an inferred inverse collection: `loans` /
            // `this.loans` — including one hidden behind a derived property
            // (`balance` → `total` → `sum(lineItems, …)`), which is expanded
            val name = when {
                p.root == "this" && p.segs.size == 1 -> p.segs[0].name
                p.segs.isEmpty() && p.root != "this" -> p.root
                else -> return
            }
            val m = model.membersOf(scope)[name] ?: return
            m.inverse?.let { inv -> if (!inv.many) model.basesOf(inv.shape).forEach { declaring -> out.add(declaring to inv.field) } }
            m.derived?.let { d ->
                if (seen.add("d:${m.owner}.${m.name}")) corrExpr(d.expr, m.owner, out, seen)
            }
        }
        fun forThis(shape: String?, forExpr: Expr?) {
            if (shape == null || forExpr != PathExpr("this")) return
            val subjBase = model.baseOf(scope) ?: return
            // the one field `for` names (Reference §10), on every base of the shape: a
            // taken shape's or a static union's shared field keys each operand
            val field = model.typeMatchedFields(shape, subjBase).singleOrNull() ?: return
            model.basesOf(shape).forEach { base -> out.add(base to field) }
        }
        fun collection(c: CollectionExpr) {
            for (b in c.bindings) when (val src = b.source) {
                is PathExpr ->
                    if ((src.root in model.shapes || src.root in model.refinements) && src.segs.isEmpty()) {
                        val base = model.baseOf(src.root) ?: continue
                        for (conj in partsJoinedByAnd(c.where ?: continue)) {
                            val cmp = conj as? Binary ?: continue
                            if (cmp.op != "==") continue
                            for ((l, r) in listOf(cmp.left to cmp.right, cmp.right to cmp.left)) {
                                val f = (l as? PathExpr)?.takeIf { it.segs.isEmpty() && it.root != "this" }?.root ?: continue
                                val m = model.membersOf(base)[f] ?: continue
                                if (!m.stored || m.type.instanceShape() == null) continue
                                if ((r as? PathExpr)?.root == "this") out.add(base to f)
                            }
                        }
                    } else inverseAt(src)
                is ShapeForSource -> forThis(src.shape, src.forExpr)
                else -> {}
            }
            c.where?.let { corrExpr(it, scope, out, seen, atSubject = false) }
        }
        when (e) {
            is PathExpr -> {
                if (atSubject && e.segs.isEmpty()) subjectRefinement(e.root)
                inverseAt(e)
            }
            is IsExpr -> {
                if (e.subject == PathExpr("this")) subjectRefinement(e.refinement)
                corrExpr(e.subject, scope, out, seen, atSubject)
            }
            is Binary -> { corrExpr(e.left, scope, out, seen, atSubject); corrExpr(e.right, scope, out, seen, atSubject) }
            is NotExpr -> corrExpr(e.inner, scope, out, seen, atSubject)
            is UnaryMinus -> corrExpr(e.inner, scope, out, seen)
            is IfExpr -> { corrExpr(e.condition, scope, out, seen); corrExpr(e.thenExpr, scope, out, seen); corrExpr(e.elseExpr, scope, out, seen) }
            is Interpolation -> e.pieces.forEach { piece -> corrExpr(piece, scope, out, seen) }
            is ExistsExpr -> {
                forThis(e.shape, e.forExpr)
                e.collection?.let { collection(it) }
            }
            is SingularFor -> forThis(e.shape, e.forExpr)
            is AggCall -> collection(e.collection)
            is SetExpr -> collection(e.collection)
            is WalkExpr -> e.until?.let { corrExpr(it, scope, out, seen) }
            is FunCall -> e.args.forEach { corrExpr(it, scope, out, seen) }
            is Access -> corrExpr(e.target, scope, out, seen)
            else -> {}
        }
    }

    /** Can any reader correlate rows of [shape] on [field]? True when the
     *  target shape carries the inferred inverse of this field, or when some
     *  watcher's condition — or any rule body — correlates through it: the
     *  cases where a write to such a row must also key the referenced
     *  instance. */
    private fun correlatable(shape: String, field: String, target: String): Boolean =
        model.membersOf(target).values.any {
            it.inverse?.let { inv -> shape in model.basesOf(inv.shape) && inv.field == field && !inv.many } == true
        } || (shape to field) in bodyCorrelationFields ||
            watchers.any { (shape to field) in correlationFields(it) }

    /**
     * Body-side correlation routes: (shape, to-one field) pairs through which
     * some rule *body* — or a derived property or refinement a body reaches —
     * consults that shape correlated to a specific instance: `exists T for x`
     * / `(T for x)` on any x, an inverse-collection read along a path, or a
     * scan filtered by `f == <path>`. The per-watcher collection above stays
     * subject-linked because [subjectAnchors] needs the route *back* to the
     * subject; [correlatable] only asks whether anyone correlates through the
     * field at all, so bodies contribute one anchorless union. A route missed
     * here would *narrow* a writer's keys — the unsound direction, unlike the
     * condition collector's misses — so a `for` whose target type cannot be
     * resolved routes every to-one field of the consulted shape: wide, never
     * wrong.
     */
    private val bodyCorrelationFields: Set<Pair<String, String>> by lazy {
        val out = mutableSetOf<Pair<String, String>>()
        val seen = mutableSetOf<String>()
        for (r in model.rules.values) {
            val subject = conditionScope(r.condition)
            // a path in the body may start at the rule's actor, an `as` name, or a `for each` name
            // the condition's own `is` tests count for the body (Reference §10)
            val scope = PathScope.of(subject, model.namesBoundIn(r), subject).narrowedBy(model.narrowing.shownBy(r.condition, subject))
            for (item in r.body.statements()) when (item) {
                is Assignment -> { bodyPath(item.target, scope, out, seen); item.reads.forEach { read -> bodyCorr(read, scope, out, seen) } }
                is Creation -> {
                    item.forExpr?.let { bodyCorr(it, scope, out, seen) }
                    for (f in item.fields) bodyCorr(f.value, scope, out, seen)
                }
                is ForEach -> item.sourceExprs().forEach { bodyCorr(it, scope, out, seen) }
                is DeleteStmt -> bodyCorr(item.target, scope, out, seen)
                ThenMarker -> {}
            }
        }
        out
    }

    private fun bodyCorr(e: Expr, scope: PathScope, out: MutableSet<Pair<String, String>>, seen: MutableSet<String>) {
        fun refRoutes(name: String) {
            if (name in model.refinements) collectCorrelations(RefName(name), out, seen)
        }
        fun forAny(shape: String?, forExpr: Expr?) {
            if (shape == null) return
            refRoutes(shape)
            forExpr?.let { bodyCorr(it, scope, out, seen) }
            val tbase = (forExpr as? PathExpr)
                ?.let { path -> model.paths.resolve(path, scope).endShape }?.let { model.baseOf(it) }
            val matched = tbase?.let { target -> model.typeMatchedFields(shape, target).singleOrNull() }
            for (base in model.basesOf(shape)) {
                if (matched != null) { out.add(base to matched); continue }
                model.shapes[base]?.members?.filterIsInstance<StoredProp>()
                    ?.filter { (it.type as? RelType)?.many == false }
                    ?.forEach { out.add(base to it.name) }
            }
        }
        fun collection(c: CollectionExpr) {
            for (b in c.bindings) when (val src = b.source) {
                is PathExpr ->
                    if ((src.root in model.shapes || src.root in model.refinements) && src.segs.isEmpty()) {
                        refRoutes(src.root)
                        val base = model.baseOf(src.root) ?: continue
                        for (conj in partsJoinedByAnd(c.where ?: continue)) {
                            val cmp = conj as? Binary ?: continue
                            if (cmp.op != "==") continue
                            for ((l, r) in listOf(cmp.left to cmp.right, cmp.right to cmp.left)) {
                                val f = (l as? PathExpr)?.takeIf { it.segs.isEmpty() && it.root != "this" }?.root ?: continue
                                val m = model.membersOf(base)[f] ?: continue
                                if (!m.stored || m.type.instanceShape() == null) continue
                                if (r is PathExpr) out.add(base to f)
                            }
                        }
                    } else bodyPath(src, scope, out, seen)
                is ShapeForSource -> forAny(src.shape, src.forExpr)
                else -> bodyCorr(src, scope, out, seen)
            }
            c.where?.let { bodyCorr(it, scope, out, seen) }
        }
        when (e) {
            is PathExpr -> bodyPath(e, scope, out, seen)
            is Binary -> { bodyCorr(e.left, scope, out, seen); bodyCorr(e.right, scope, out, seen) }
            is NotExpr -> bodyCorr(e.inner, scope, out, seen)
            is UnaryMinus -> bodyCorr(e.inner, scope, out, seen)
            is IfExpr -> { bodyCorr(e.condition, scope, out, seen); bodyCorr(e.thenExpr, scope, out, seen); bodyCorr(e.elseExpr, scope, out, seen) }
            is Interpolation -> e.pieces.forEach { piece -> bodyCorr(piece, scope, out, seen) }
            is IsExpr -> { bodyCorr(e.subject, scope, out, seen); e.refinement?.let { refRoutes(it) } }
            is ExistsExpr -> {
                if (e.shape != null) forAny(e.shape, e.forExpr)
                e.collection?.let { collection(it) }
            }
            is SingularFor -> forAny(e.shape, e.forExpr)
            is ShapeForSource -> forAny(e.shape, e.forExpr)
            is AggCall -> collection(e.collection)
            is SetExpr -> collection(e.collection)
            is WalkExpr -> e.until?.let { bodyCorr(it, scope, out, seen) }
            is FunCall -> e.args.forEach { bodyCorr(it, scope, out, seen) }
            is Access -> bodyCorr(e.target, scope, out, seen)
            else -> {}
        }
    }

    /** Walk a body path for routes: an inverse-collection member read anywhere
     *  along it correlates, derived members expand, and a refinement-named
     *  root contributes its predicate's routes. */
    private fun bodyPath(p: PathExpr, scope: PathScope, out: MutableSet<Pair<String, String>>, seen: MutableSet<String>) {
        val resolved = model.paths.resolve(p, scope)
        (resolved.start as? PathStart.ShapeName)?.let { named -> if (named.name in model.refinements) collectCorrelations(RefName(named.name), out, seen) }
        for (step in resolved.steps) bodyRouteThrough(step.member, out, seen)
    }

    private fun bodyRouteThrough(member: MemberInfo, out: MutableSet<Pair<String, String>>, seen: MutableSet<String>) {
        member.inverse?.let { inverse -> if (!inverse.many) model.basesOf(inverse.shape).forEach { declaring -> out.add(declaring to inverse.field) } }
        member.derived?.let { derived -> if (seen.add("d:${member.owner}.${member.name}")) bodyCorr(derived.expr, PathScope(member.owner), out, seen) }
    }

    // ── the derivation driver ────────────────────────────────────────────────

    private fun process(worklist: MutableList<Event>, acc: Acc) {
        val seenEvents = mutableSetOf<String>()
        val firedAt = mutableSetOf<String>()
        var budget = 10_000
        while (worklist.isNotEmpty()) {
            if (budget-- <= 0) {
                // a runaway cascade cannot be attributed: fail closed, everywhere
                for (shape in model.shapes.keys)
                    acc.widen(shape, "the cascade exceeded the derivation's work budget", "derivation", tolerated = false)
                return
            }
            val e = worklist.removeFirst()
            val ek = when (e) {
                is Event.Create -> "c:${e.shape}:${anchorKey(e.anchor)}"
                is Event.Assign -> "a:${e.shape}.${e.field}:${anchorKey(e.owner)}"
            }
            if (!seenEvents.add(ek)) continue
            for (w in watchers) {
                // a transient act's partitions are decided exactly once, at its
                // creation commit (Reference §4); no other event can fire them
                if (w.base in model.transients && !(e is Event.Create && e.shape == w.base)) continue
                if (!relevant(w, e)) continue
                for (subject in subjectAnchors(w, e)) {
                    if (!firedAt.add("${w.label}@${anchorKey(subject)}")) continue
                    if (w.rule != null) fireRule(w.rule, subject, acc, worklist)
                    else {
                        val walker = Walker(acc, w.label, w.tolerated)
                        walker.walkRef(w.condition, walker.ctxOf(conditionScope(w.condition), subject))
                        for ((owner, prop) in w.capturedProps)
                            walker.walkExpr(prop.expr, walker.ctxOf(owner, subject))
                    }
                }
            }
        }
    }

    private fun conditionScope(c: RefExpr): String =
        if (c is RefName && (c.name in model.shapes || c.name in model.refinements)) c.name
        else model.baseOfExpr(c) ?: "?"

    private fun fireRule(rule: RuleDecl, subject: Anchor, acc: Acc, events: MutableList<Event>) {
        val walker = Walker(acc, "rule ${rule.name}", rule.toleratesContention)
        // a rule declared `by` reads the transaction's actor (Reference §22): a
        // reference the root act carried, anchored as a reach from the act — the
        // same row every commit by that person keys on
        val ctx = walker.ctxOf(conditionScope(rule.condition), subject).let { c ->
            rule.by?.let { b -> walker.Ctx(c.subject, c.elements, c.aliases + (b.name to walker.Scope(b.shape, Anchor.Reach(listOf(b.name))))) } ?: c
        }.let { c ->
            // a record the body creates (`as name`, Reference §14) is fresh in this
            // envelope: a reference to it keys nothing
            val created = rule.creations().mapNotNull { cr -> cr.alias?.let { it to walker.Scope(cr.shape, Anchor.Fresh(emptyMap())) } }
            if (created.isEmpty()) c else walker.Ctx(c.subject, c.elements, c.aliases + created)
        }
        walker.walkRef(rule.condition, ctx)
        // the condition's own `is` tests count for the body (Reference §10)
        val shownByCondition = model.narrowing.shownBy(rule.condition, conditionScope(rule.condition))
        walkBody(rule.body, walker, ctx.readAt(ctx.pathScope().narrowedBy(shownByCondition)), events)
    }

    /** One level of a body; a `for each` name is an alias for its element, so
     *  reads through it are keyed where the collection's elements are. */
    private fun walkBody(items: List<BodyItem>, walker: Walker, ctx: Walker.Ctx, events: MutableList<Event>) {
        for (item in items) when (item) {
            is Assignment -> walker.walkAssignment(item, ctx, events)
            is Creation -> walker.walkCreation(item, ctx, events)
            is DeleteStmt -> walker.walkDelete(item, ctx, events)
            ThenMarker -> {}
            is ForEach -> {
                var inner = ctx
                for (b in item.bindings) {
                    val sc: Walker.Scope = when (val s = b.source) {
                        is LoopSource.Range -> {
                            walker.walkExpr(s.from, inner); walker.walkExpr(s.to, inner)
                            walker.Scope(VALUE_ALIAS, Anchor.Unknown)
                        }
                        is LoopSource.Over -> (if (s.expr is PathExpr) walker.walkCollection(CollectionExpr(listOf(Binding(s.expr))), inner)
                            else walker.walkExpr(s.expr, inner)) ?: walker.Scope("?", Anchor.Unknown)
                    }
                    inner = walker.Ctx(inner.subject, inner.elements, inner.aliases + (b.name to sc), inner.narrowed)
                }
                walkBody(item.body, walker, inner, events)
            }
        }
    }

    // ── the accumulator ──────────────────────────────────────────────────────

    private inner class Acc {
        val paths = mutableSetOf<List<String>>()
        val values = mutableSetOf<QueueKey.ValueOf>()
        val widenings = LinkedHashMap<Pair<String, String>, Widening>()

        fun key(a: Anchor, shape: String, cause: String, decl: String, tolerated: Boolean) {
            when (a) {
                is Anchor.Reach -> paths.add(a.segs)
                is Anchor.Fresh -> {} // in-envelope creation: conflict-free by construction
                is Anchor.Corr -> key(a.of, shape, cause, decl, tolerated)
                is Anchor.ValCorr -> values.add(QueueKey.ValueOf(a.shape, a.field, a.source))
                Anchor.Unknown -> widen(shape, cause, decl, tolerated)
            }
        }

        /** A width over a shape with no records of its own, one several shapes take with `is`
         *  or a static union, is a width over every shape that has them (Reference §9): the
         *  store serializes on shapes it holds rows of. A scope the walker could not resolve names
         *  no shape, and holds none: the name that left it unresolved is reported where it is written. */
        fun widen(shape: String, cause: String, decl: String, tolerated: Boolean) {
            val held = when {
                shape in model.shapes -> listOf(shape)
                model.namesShapeOrRefinement(shape) -> model.basesOf(shape).toList()
                else -> emptyList()
            }
            for (heldShape in held) widenings.putIfAbsent(decl to heldShape, Widening(heldShape, cause, decl, tolerated))
        }

        fun toDomain() = SerializationDomain(
            paths = paths.sortedBy { it.joinToString(".") }.map { QueueKey.Path(it) }.toSet(),
            valueKeys = values.sortedBy { "${it.shape}.${it.field}<${it.source}" }.toSet(),
            widenings = widenings.values.toList(),
        )
    }

    // ── the keyed expression walker ──────────────────────────────────────────

    private inner class Walker(val acc: Acc, val decl: String, val tolerated: Boolean) {

        private val expanding = mutableSetOf<String>() // refinement / derived-property cycle guard

        inner class Scope(val name: String, val anchor: Anchor)

        inner class Ctx(
            val subject: Scope,
            val elements: List<Scope> = emptyList(),
            val aliases: Map<String, Scope> = emptyMap(),
            /** What the `is` tests governing this point show about the shape of a path's record (Reference §10). */
            val narrowed: Narrowings = emptyMap(),
        ) {
            fun innermost(): Scope = elements.lastOrNull() ?: subject
            fun push(s: Scope, alias: String?): Ctx {
                val aliasesInside = if (alias != null) aliases + (alias to s) else aliases
                // what a test showed is kept as it is spelled inside the filter (`velle.spec.TestedPaths`)
                val narrowedInside = TestedPaths.insideFilterEntered(narrowed, insideFilter = elements.isNotEmpty(), NamesAtFilter(aliases.keys, setOfNotNull(alias)))
                return Ctx(subject, elements + s, aliasesInside, narrowedInside)
            }

            /** The same point with one more name bound. */
            fun withAlias(named: Pair<String, Scope>) = Ctx(subject, elements, aliases + named, narrowed)

            /** The same point read at [scope]: what its tests show is in force. */
            fun readAt(scope: PathScope) = Ctx(subject, elements, aliases, scope.narrowed)

            /** The same point with its innermost element read as a record of [shape], at the same key. */
            fun withInnermostAs(shape: String) = Ctx(subject, elements.dropLast(1) + Scope(shape, innermost().anchor), aliases, narrowed)

            /** This point as `velle.spec.PathResolver` and `velle.spec.ScopeRules` read it. */
            fun pathScope() = PathScope(
                element = innermost().name,
                subject = subject.name,
                recordNames = aliases.filterValues { bound -> bound.name != VALUE_ALIAS }.mapValues { (_, bound) -> bound.name },
                valueNames = aliases.filterValues { bound -> bound.name == VALUE_ALIAS }.keys,
                narrowed = narrowed,
                inFilter = elements.isNotEmpty(),
            )
        }

        fun ctxOf(scope: String, anchor: Anchor) = Ctx(Scope(scope, anchor))

        // ── refinement expressions ───────────────────────────────────────────

        fun walkRef(e: RefExpr, ctx: Ctx) {
            when (e) {
                is RefName -> {
                    val at = ctx.innermost().anchor
                    if (e.name in model.refinements && expanding.add("ref:${e.name}"))
                        walkRef(model.refinements.getValue(e.name).expr, ctxOf(e.name, at))
                    e.where?.let { walkExpr(it, ctxOf(e.name, at)) }
                }
                is RefNot -> walkRef(e.inner, ctx)
                is RefAnd -> { walkRef(e.left, ctx); walkRef(e.right, ctx) }
                is RefOr -> { walkRef(e.left, ctx); walkRef(e.right, ctx) }
            }
        }

        // ── expressions ──────────────────────────────────────────────────────

        /** Walks [e], recording keyed reads; returns the instance scope the
         *  expression denotes when it denotes one (for hop continuation). */
        /** A delete is an instance-granularity write (OQ37): key the deleted
         *  row like a write to it, and propagate the drift it causes coarsely —
         *  at shape granularity a deletion poses watchers the same relevance
         *  question a creation does (existence and aggregate consults flip),
         *  so it re-uses Create's event shape. */
        fun walkDelete(d: DeleteStmt, ctx: Ctx, events: MutableList<Event>) {
            val sc = if (d.target.root == "this" && d.target.segs.isEmpty()) ctx.subject
            else walkExpr(d.target, ctx)
            val shape = sc?.let { scope -> model.declaredBaseOf(scope.name) } ?: return
            acc.key(sc.anchor, shape, "deletes a $shape with no path back to any key", decl, tolerated)
            events.add(Event.Create(shape, sc.anchor))
        }

        fun walkExpr(e: Expr, ctx: Ctx): Scope? {
            when (e) {
                is PathExpr -> return walkPath(e, ctx)
                is UnaryMinus -> walkExpr(e.inner, ctx)
                // the right side and each branch are read under what the test before them shows (`velle.spec.ScopeRules`)
                is Binary -> { walkExpr(e.left, ctx); walkExpr(e.right, ctx.readAt(model.scopes.ofRightSide(e, ctx.pathScope()))) }
                is NotExpr -> walkExpr(e.inner, ctx)
                is IfExpr -> {
                    walkExpr(e.condition, ctx)
                    walkExpr(e.thenExpr, ctx.readAt(model.scopes.ofThen(e, ctx.pathScope())))
                    walkExpr(e.elseExpr, ctx.readAt(model.scopes.ofElse(e, ctx.pathScope())))
                }
                is Interpolation -> e.pieces.forEach { piece -> walkExpr(piece, ctx) }
                is IsExpr -> {
                    val subj = walkExpr(e.subject, ctx)
                    e.refinement?.let { r ->
                        if (r in model.refinements && expanding.add("is:$r"))
                            walkRef(model.refinements.getValue(r).expr,
                                ctxOf(r, subj?.anchor ?: ctx.innermost().anchor))
                    }
                }
                is ExistsExpr -> {
                    if (e.shape != null) correlatedSource(e.shape, e.forExpr!!, ctx)
                    e.collection?.let { walkCollection(it, ctx) }
                }
                is AggCall -> {
                    val elem = walkCollection(e.collection, ctx)
                    for (f in listOfNotNull(e.field) + e.orderBy) {
                        val m = elem?.let { model.membersOf(it.name)[f] }
                        if (m != null) read(m, elem)
                        else acc.widen(elem?.name ?: ctx.innermost().name,
                            "an aggregate selects '$f', which the derivation cannot attribute", decl, tolerated)
                    }
                    return if (e.name == "latest" || e.name == "first") elem else null
                }
                is FunCall -> e.args.forEach { walkExpr(it, ctx) }
                is SingularFor -> return correlatedSource(e.shape, e.forExpr, ctx)
                is Access -> return walkNames(walkExpr(e.target, ctx), e.segs.map { seg -> seg.name })
                is ShapeForSource -> return correlatedSource(e.shape, e.forExpr, ctx)
                is SetExpr -> return walkCollection(e.collection, ctx)
                // a walk reads the whole connected part of its shape: no key reaches
                // every record it may touch, so the read widens to the shape (A5)
                is WalkExpr -> {
                    val at = ctx.innermost()
                    val shape = model.declaredBaseOf(at.name) ?: at.name
                    acc.widen(shape, "'walk ${e.rel}' reads the whole connected part of '$shape'", decl, tolerated)
                    // the condition is asked of each record reached, keyed by nothing
                    e.until?.let { condition ->
                        val until = model.scopes.ofUntil(e, ctx.pathScope())
                        walkExpr(condition, Ctx(Scope(until.element, Anchor.Unknown), emptyList(), ctx.aliases, until.narrowed))
                    }
                    // the walk reaches records of its relationship's target, keyed by nothing
                    return model.walkTarget(e, at.name)?.let { target -> Scope(target, Anchor.Unknown) } ?: unknownScope()
                }
                else -> {}
            }
            return null
        }

        /** `exists T for x` / `(T for x)`: consults T's instances correlated to
         *  x — keys on x's anchor; elements are correlated rows of T. */
        private fun correlatedSource(shape: String, forExpr: Expr, ctx: Ctx): Scope {
            val target = walkExpr(forExpr, ctx)
            val anchor = target?.anchor ?: Anchor.Unknown
            val base = model.declaredBaseOf(shape) ?: shape
            acc.key(anchor, base,
                "consults $shape through a path the derivation cannot key", decl, tolerated)
            val back = target?.let { t ->
                model.declaredBaseOf(t.name)?.let { targetBase -> model.typeMatchedFields(shape, targetBase).singleOrNull() }
            }
            val elem = Scope(shape, Anchor.Corr(anchor, back))
            if (shape in model.refinements && expanding.add("src:$shape"))
                walkRef(model.refinements.getValue(shape).expr, Ctx(elem))
            return elem
        }

        /** Reads a path as `velle.spec.PathResolver` resolves it at this point, and steps the key along each name. */
        private fun walkPath(p: PathExpr, ctx: Ctx): Scope? {
            val resolved = model.paths.resolve(p, ctx.pathScope())
            if (resolved.start is PathStart.ShapeName) return walkShapeName(p, ctx)
            val start = startOf(resolved, p, ctx) ?: return null
            val segmentNames = p.segs.map { seg -> seg.name }
            return walkSteps(start, resolved, if (resolved.start is PathStart.Element) listOf(p.root) + segmentNames else segmentNames)
        }

        /** The record a resolved path starts from, with its key: the subject, a named record, or the innermost element. */
        private fun startOf(resolved: ResolvedPath, p: PathExpr, ctx: Ctx): Scope? = when (resolved.start) {
            is PathStart.Subject -> ctx.subject
            is PathStart.RecordName, is PathStart.ValueName -> ctx.aliases.getValue(p.root)
            is PathStart.Element -> ctx.innermost()
            is PathStart.ShapeName, is PathStart.FoundRecord -> null
        }

        /** A shape or refinement named on its own: a membership atom of the innermost element. */
        private fun walkShapeName(p: PathExpr, ctx: Ctx): Scope? {
            if (p.root in model.refinements && expanding.add("atom:${p.root}"))
                walkRef(model.refinements.getValue(p.root).expr, ctxOf(p.root, ctx.innermost().anchor))
            if (p.segs.isNotEmpty())
                acc.widen(model.baseOf(p.root) ?: p.root, "'${Printer.expr(p)}' reads through a bare shape name", decl, tolerated)
            return null
        }

        /**
         * Reads the steps of [resolved] one after another from [start], each on the shape the resolver read it
         * on, and steps the key along each. A name of [names] the resolver did not resolve goes to [hop].
         */
        private fun walkSteps(start: Scope, resolved: ResolvedPath, names: List<String>): Scope? {
            var scope: Scope? = start
            for (step in resolved.steps) {
                val before = scope ?: return null
                scope = memberScope(step.member, Scope(step.readOn, before.anchor))
            }
            for (name in names.drop(resolved.steps.size)) scope = hop(scope, name)
            val reached = scope ?: return null
            // a path a test narrowed ends on a record of the shape the test showed
            return if (resolved.resolves) Scope(resolved.endShape ?: reached.name, reached.anchor) else reached
        }

        /**
         * Reads [names] one after another from a record of [start], as `velle.spec.PathResolver` resolves
         * them, and steps the anchor along each. A name no member resolves to, one only some operands of a
         * union declare, goes to [hop], which reads it on each operand that does.
         */
        private fun walkNames(start: Scope?, names: List<String>): Scope? {
            if (start == null || names.isEmpty()) return start
            return walkSteps(start, model.paths.resolveAfter(start.name, names), names)
        }

        /** Read a member and step to its instance scope (to-one) or its
         *  correlated element scope (collection). */
        private fun memberScope(m: MemberInfo, at: Scope): Scope? {
            read(m, at)
            m.type.instanceShape()?.let { return Scope(it, extend(at.anchor, m.name)) }
            (m.type as? VType.Coll)?.let { coll ->
                // a relationship collection is a correlated scan keyed by its owner
                acc.key(at.anchor, coll.shape,
                    "consults ${coll.shape} through '${m.name}' with no keyable owner", decl, tolerated)
                val back = m.inverse?.takeIf { !it.many }?.field
                return Scope(coll.shape, Anchor.Corr(at.anchor, back))
            }
            return null
        }

        private fun hop(scope: Scope?, field: String): Scope? {
            if (scope == null) return null
            val m = model.membersOf(scope.name)[field]
            if (m == null) {
                val narrowed = narrowedOnUnion(field, scope) ?: run {
                    acc.widen(model.declaredBaseOf(scope.name) ?: scope.name,
                        "'$field' cannot be resolved on '${scope.name}'", decl, tolerated)
                    return null
                }
                return narrowed.scope
            }
            return memberScope(m, scope)
        }

        /** A read resolved by narrowing: [scope] is where the path continues, null when the member is a scalar. */
        inner class NarrowedRead(val scope: Scope?)

        /**
         * A read the validator licensed by narrowing (`target is Post` governing
         * `target.author`, Reference §9): the name is no shared member of the union, but
         * an operand's own. Attribute the read to every operand that declares it,
         * at the same anchor — the over-approximation of the one operand the
         * branch actually reads, which is all the derivation ever claims. Null
         * when no operand declares the name; a scalar member resolves with no
         * scope to continue from, which is not the same as unresolved.
         */
        private fun narrowedOnUnion(field: String, at: Scope): NarrowedRead? {
            if (!model.namesShapeOrRefinement(at.name)) return null
            val operands = model.basesOf(at.name)
            if (operands.size < 2) return null
            val declaring = operands.mapNotNull { operand -> model.membersOf(operand)[field]?.let { member -> operand to member } }
            if (declaring.isEmpty()) return null
            val scopes = declaring.map { (operand, member) -> memberScope(member, Scope(operand, at.anchor)) }
            return NarrowedRead(scopes.firstOrNull { scope -> scope != null })
        }

        /** Record one member read at an anchor — the attribution point. Every
         *  stored/timestamp read either keys or widens; derived members expand. */
        private fun read(m: MemberInfo, at: Scope) {
            val anchor = at.anchor
            // a field declared on a taken shape is read on the records of the takers (Reference §9)
            if (m.stored || m.timestamp) for (owner in model.recordsHolding(at.name, m)) {
                if (anchor is Anchor.ValCorr && (anchor.shape == owner || anchor.shape == m.owner) && anchor.field == m.name)
                    continue // the correlating field itself: covered by the value key
                acc.key(anchor, owner,
                    "reads $owner.${m.name} with no path back to any key", decl, tolerated)
            }
            m.derived?.let { d ->
                if (expanding.add("d:${m.owner}.${m.name}"))
                    walkExpr(d.expr, ctxOf(m.owner, anchor))
            }
        }

        // ── collections: where correlation is found or width is born ─────────

        /**
         * Returns the last binding's element scope. Each source is read on the record the collection is
         * written on, with the names of the bindings before it, and the `where` on the last binding's
         * element with every name (`velle.spec.ScopeRules`).
         */
        fun walkCollection(c: CollectionExpr, ctx: Ctx): Scope? {
            var elem: Scope? = null
            var sourceCtx = ctx
            var inner = ctx
            for (b in c.bindings) {
                val bScope = bindingScope(b, c, ctx, sourceCtx)
                if (bScope == null) {
                    // a binding over a `many` of values names a value, not a record (Reference §5): its
                    // `as` name is an alias only, and a bare field in the `where` still reads the record
                    val valueName = b.alias!! to Scope(VALUE_ALIAS, Anchor.Unknown)
                    sourceCtx = sourceCtx.withAlias(valueName)
                    inner = inner.withAlias(valueName)
                    continue
                }
                b.alias?.let { alias -> sourceCtx = sourceCtx.withAlias(alias to bScope) }
                inner = inner.push(bScope, b.alias)
                elem = bScope
            }
            // a filter that names a refinement reads its `where` on that refinement's members
            val whereElement = model.scopes.ofFilter(c, ctx.pathScope()).element
            if (elem != null && whereElement != null && whereElement != elem.name) inner = inner.withInnermostAs(whereElement)
            c.where?.let { walkExpr(it, inner) }
            return elem
        }

        /** The element scope one binding gives, its source read at [sourceCtx]; null when it names each value of a `many` of values. */
        private fun bindingScope(b: Binding, c: CollectionExpr, ctx: Ctx, sourceCtx: Ctx): Scope? = when (val src = b.source) {
            is PathExpr -> when {
                (src.root in model.shapes || src.root in model.refinements) && src.segs.isEmpty() -> bareShapeSource(src.root, b, c, ctx)
                b.alias != null && namesValues(src, sourceCtx) -> { walkPath(src, sourceCtx); null }
                else -> walkPath(src, sourceCtx) ?: unknownScope()
            }
            is ShapeForSource -> correlatedSource(src.shape, src.forExpr, sourceCtx)
            else -> {
                walkExpr(src, sourceCtx)
                unknownScope()
            }
        }

        /** Whether a binding path names a `many` of values, so its `as` name is a value (Reference §5). */
        private fun namesValues(src: PathExpr, ctx: Ctx): Boolean =
            model.pathEndType(src, ctx.innermost().name, ctx.aliases.mapValues { entry -> entry.value.name }, ctx.subject.name) is VType.CollS

        /** Fail-closed element scope for a binding the walker cannot attribute:
         *  no members resolve on it, so every read under it widens. */
        private fun unknownScope() = Scope("?", Anchor.Unknown)

        /**
         * A bare-shape binding quantifies over the whole shape — the one place
         * width is born. A correlation conjunct in the shared `where` rescues
         * it: `field == <keyed path>` collapses the scan to the keyed instance;
         * `elemField == <subject scalar>` keys on the committed value. With no
         * correlation the domain honestly widens to the whole shape, and the
         * widening names this read.
         */
        private fun bareShapeSource(root: String, b: Binding, c: CollectionExpr, ctx: Ctx): Scope {
            val base = model.baseOf(root) ?: root
            var anchor: Anchor? = null
            if (c.bindings.size == 1 && c.where != null) {
                outer@ for (conj in partsJoinedByAnd(c.where)) {
                    val cmp = conj as? Binary ?: continue
                    if (cmp.op != "==") continue
                    for ((l, r) in listOf(cmp.left to cmp.right, cmp.right to cmp.left)) {
                        val fieldName = elemField(l, base, b.alias) ?: continue
                        val m = model.membersOf(base)[fieldName] ?: continue
                        if (!m.stored) continue
                        val rp = r as? PathExpr ?: continue
                        if (rp.root != "this" && rp.root !in ctx.aliases) continue
                        if (m.type.instanceShape() != null) {
                            // instance correlation: the scan collapses to the keyed row
                            val target = walkExpr(rp, ctx)
                            val ta = target?.anchor ?: Anchor.Unknown
                            acc.key(ta, base, "consults $base correlated through '$fieldName'", decl, tolerated)
                            anchor = Anchor.Corr(ta, fieldName)
                        } else {
                            // value correlation: conflict keys on the committed value,
                            // read at admission from where the subject side gets it
                            walkExpr(rp, ctx)
                            anchor = Anchor.ValCorr(base, fieldName, sourceOf(rp, ctx))
                            acc.key(anchor, base, "", decl, tolerated)
                        }
                        break@outer
                    }
                }
            }
            if (anchor == null) {
                acc.widen(base,
                    "`${Printer.expr(PathExpr(root))}` reads every $base and correlates to no key",
                    decl, tolerated)
                anchor = Anchor.Unknown
            }
            val elem = Scope(root, anchor)
            if (root in model.refinements && expanding.add("src:$root"))
                walkRef(model.refinements.getValue(root).expr, Ctx(elem))
            return elem
        }

        /** The element-field half of a correlation conjunct: `f` (bare, a member
         *  of the element base) or `<alias>.f`. */
        private fun elemField(e: Expr, base: String, alias: String?): String? {
            val p = e as? PathExpr ?: return null
            return when {
                p.root == alias && p.segs.size == 1 -> p.segs[0].name
                p.segs.isEmpty() && p.root != "this" && model.membersOf(base).containsKey(p.root) -> p.root
                else -> null
            }
        }

        /**
         * Where the envelope can read the value a scalar path denotes before its
         * work runs: the stored to-one hops from the envelope's subject, then the
         * stored scalar field (`this.account.owner.email`), or the place a fresh
         * row's creation literal copied the value from. Null when the path reads
         * anything else — a derived member, a correlated element, an alias of a
         * created row's computed field — and the key takes the shape's width.
         * Records nothing: the reads were attributed by the walk that led here.
         */
        private fun sourceOf(p: PathExpr, ctx: Ctx): ValueSource? {
            val resolved = model.paths.resolve(p, ctx.pathScope())
            if (!resolved.resolves || resolved.steps.isEmpty()) return null
            var anchor = startOf(resolved, p, ctx)?.anchor ?: return null
            for (step in resolved.steps.dropLast(1)) {
                if (!step.member.stored || step.member.type.instanceShape() == null) return null
                anchor = extend(anchor, step.name)
            }
            val m = resolved.steps.last().member
            if (!m.stored || m.type.instanceShape() != null || m.type is VType.Coll || m.type is VType.CollS) return null
            return when (anchor) {
                is Anchor.Reach -> ValueSource.Reach(anchor.segs, m.name)
                is Anchor.Fresh -> anchor.scalars[m.name]
                else -> null
            }
        }

        // ── rule bodies: the write side ──────────────────────────────────────

        fun walkAssignment(a: Assignment, ctx: Ctx, events: MutableList<Event>) {
            val value = walkExpr(a.value, ctx)
            a.filteredCollection?.let { collection -> walkExpr(collection, ctx) } // the filter reads the members it chooses from
            // resolve the route to the written field; a collection at the
            // penultimate hop fans out — memberScope keys the collection's
            // owner and yields the correlated element scope, so the final
            // write keys back to the owner
            // a `for each` name is an alias for its element: the route starts at the element's scope
            val loopScope = ctx.aliases[a.target.root]
            val route = if (a.target.root == "this" || loopScope != null) a.target.segs.map { it.name }
            else listOf(a.target.root) + a.target.segs.map { it.name }
            var scope: Scope? = loopScope ?: ctx.subject
            for ((i, name) in route.withIndex()) {
                if (i == route.lastIndex) {
                    val sc = scope ?: return
                    val m = model.membersOf(sc.name)[name]
                    // a field declared on a taken shape is written on the records of the takers (Reference §9)
                    val owners = m?.let { member -> model.recordsHolding(sc.name, member) } ?: setOf(model.baseOf(sc.name) ?: sc.name)
                    for (owner in owners) keyWrite(owner, name, sc, value, events)
                    return
                }
                scope = hop(scope, name)
            }
        }

        /** Keys a write of [owner].[name] on a record at [sc]'s anchor, and the events it raises. */
        private fun keyWrite(owner: String, name: String, sc: Scope, value: Scope?, events: MutableList<Event>) {
            acc.key(sc.anchor, owner,
                "writes $owner.$name with no path back to any key", decl, tolerated)
            // the writer's half of a correlated scan: a predicate that
            // reads "rows of $owner correlated to X via g" keys on X, so
            // a write to this row also keys the row's correlatable
            // to-one references — where they can be correlated on at all
            model.shapes[owner]?.members?.filterIsInstance<StoredProp>()
                ?.filter { p -> (p.type as? RelType)?.let { t -> !t.many && correlatable(owner, p.name, t.shape) } == true }
                ?.forEach { p ->
                    acc.key(extend(sc.anchor, p.name), owner,
                        "writes a $owner whose '${p.name}' reference the derivation cannot key", decl, tolerated)
                    // reassigning the correlated field itself: the
                    // pre-state extension above keys the row the field
                    // *leaves*; correlated readers also meet at the row
                    // it now names, so the incoming value keys too
                    if (p.name == name)
                        acc.key(value?.anchor ?: Anchor.Unknown, owner,
                            "assigns $owner.$name a reference the derivation cannot key", decl, tolerated)
                }
            events.add(Event.Assign(owner, name, sc.anchor))
            // any stored write also advances the shape's `on update` timestamps
            model.shapes[owner]?.members?.filterIsInstance<TimestampProp>()
                ?.filter { it.on == "update" }
                ?.forEach { events.add(Event.Assign(owner, it.name, sc.anchor)) }
        }

        fun walkCreation(cr: Creation, ctx: Ctx, events: MutableList<Event>) {
            val fresh = mutableMapOf<String, Anchor>()
            val scalars = mutableMapOf<String, ValueSource>()
            cr.forExpr?.let { forE ->
                val target = walkExpr(forE, ctx)
                val anchor = target?.anchor ?: Anchor.Unknown
                val targetBase = target?.let { model.baseOf(it.name) }
                val matched = model.shapes[cr.shape]?.members?.filterIsInstance<StoredProp>()
                    ?.singleOrNull { p ->
                        (p.type as? RelType)?.let { t -> !t.many && t.shape == targetBase } == true
                    }
                if (matched != null) fresh[matched.name] = anchor
                // the writer's half of the phantom conflict: creating a row
                // referencing X meets any guard read correlated on X
                acc.key(anchor, cr.shape,
                    "creates ${cr.shape} referencing an instance the derivation cannot key", decl, tolerated)
            }
            for (f in cr.fields) {
                val v = walkExpr(f.value, ctx)
                val member = model.membersOf(cr.shape)[f.name]
                if (member?.type?.instanceShape() != null) {
                    val anchor = v?.anchor ?: Anchor.Unknown
                    fresh[f.name] = anchor
                    acc.key(anchor, cr.shape,
                        "creates ${cr.shape} referencing an instance the derivation cannot key", decl, tolerated)
                } else if (member != null && member.stored && f.value is PathExpr) {
                    // the created row's scalar is a copy: a value key correlating on
                    // it is read where the copy came from
                    sourceOf(f.value, ctx)?.let { scalars[f.name] = it }
                }
            }
            events.add(Event.Create(cr.shape, freshOf(fresh, scalars)))
        }
    }
}

// ── the derived object ───────────────────────────────────────────────────────

/** One member of a serialization domain — what conflicting work queues on. */
sealed interface QueueKey {
    /** The instance the subject's stored to-one path reaches at commit time;
     *  empty = the subject row itself (tick firings only — an act's own row is
     *  fresh and conflict-free within its commit envelope). */
    data class Path(val segs: List<String>) : QueueKey
    /** Conflict correlates on a committed value, not an existing row
     *  (the uniqueness case): queue per equal committed value. [source] is where
     *  the runtime reads that value at admission; null when the value is not
     *  known until the envelope runs, and the envelope takes the shape's width. */
    data class ValueOf(val shape: String, val field: String, val source: ValueSource? = null) : QueueKey
}

/** Where an envelope reads the value a value key correlates on, before its work runs. */
sealed interface ValueSource {
    /** Hop the stored to-one members [segs] from the envelope's subject (an
     *  act's own supplied fields, or a firing's swept row), then read the stored
     *  scalar [field]. Empty [segs] reads the subject's own field. */
    data class Reach(val segs: List<String>, val field: String) : ValueSource {
        override fun toString() = (segs + field).joinToString(".")
    }
}

/** A whole-shape widening: every commit touching [shape] shares one queue. */
data class Widening(
    val shape: String,
    /** the read that caused the width, in a human sentence */
    val cause: String,
    /** the declaration carrying the read: "rule X" / "never #1" / "refinement R" */
    val declaration: String,
    /** the declaration signs `tolerates contention`: the width is deliberate */
    val tolerated: Boolean,
)

/**
 * The derived serialization domain of one envelope shape (OQ40): its queue
 * keys, plus any whole-shape widenings. Two envelopes conflict iff their
 * domains intersect — path keys by the row they evaluate to, value keys by
 * equal committed values, widenings with anything touching the shape.
 */
class SerializationDomain(
    val paths: Set<QueueKey.Path>,
    val valueKeys: Set<QueueKey.ValueOf>,
    val widenings: List<Widening>,
) {
    val wide: Boolean get() = widenings.isNotEmpty()

    /** Untolerated widenings — the ⚠ rows. */
    val exposed: List<Widening> get() = widenings.filterNot { it.tolerated }

    /** Keys rendered against a subject noun: `deposit.account`, `this`, `email value`. */
    fun renderKeys(subjectNoun: String): List<String> =
        paths.map { p -> if (p.segs.isEmpty()) subjectNoun else "$subjectNoun.${p.segs.joinToString(".")}" } +
            valueKeys.map { "${it.field} value" }.distinct()
}
