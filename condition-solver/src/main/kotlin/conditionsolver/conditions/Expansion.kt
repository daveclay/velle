package conditionsolver.conditions

/**
 * Brings the definition of every refinement name and derived property into the place where the name
 * is used. This is called re-anchoring: the definition is written about its own `this`, so every
 * reference to that `this` is replaced by the record that the name is applied to.
 *
 * The expansion keeps each name as well as adding the definition, because a shared name is the
 * quickest evidence that two conditions mean the same thing. A name that is already being expanded,
 * or that lies deeper than [maxDepth], is left as it is, so the expansion always ends.
 */
class Expansion(private val conditions: Conditions, private val maxDepth: Int = 8) {

    /** The condition with every refinement name and derived property expanded. */
    fun expand(c: Condition): Condition = Expander().condition(c)

    /** The value with every refinement name and derived property expanded. */
    fun expandValue(v: Value): Value = Expander().value(v)

    /** Expands names while it rewrites a tree. Each call to [expand] uses a fresh instance. */
    private inner class Expander : Rewriter() {
        /** The names that are being expanded right now, outermost first. */
        private val stack = ArrayList<String>()

        private fun mayEnter(key: String) = key !in stack && stack.size < maxDepth

        private fun <T> within(key: String, body: () -> T): T {
            stack.add(key)
            try { return body() } finally { stack.removeAt(stack.lastIndex) }
        }

        private fun anchored(definition: Condition, record: Value): Condition =
            Substituter(record).condition(definition)

        private fun anchored(definition: Value, record: Value): Value =
            Substituter(record).value(definition)

        override fun condition(c: Condition): Condition = when {
            c is InRefinement -> refinement(c)
            c is Compare && c.op == CompareOp.EQ -> derivedHolds(c) ?: super.condition(c)
            else -> super.condition(c)
        }

        override fun value(v: Value): Value = if (v is Field && v.derived) derivedValue(v) else super.value(v)

        private fun refinement(c: InRefinement): Condition {
            val definition = conditions.refinement(c.name)?.condition
            val key = "refinement ${c.name}"
            if (definition == null || definition.unresolvedReasons().isNotEmpty() || !mayEnter(key)) {
                return InRefinement(value(c.record), c.name)
            }
            val body = within(key) { condition(anchored(definition, c.record)) }
            return Defined(value(c.record), c.name, body)
        }

        /** The shapes under which the derived property may be stored: the record's shape, then the field's owner. */
        private fun shapesFor(f: Field): List<String> = listOfNotNull(shapeOf(f.of), f.owner).distinct()

        private fun isCaptured(f: Field) = conditions.model.membersOf(f.owner)[f.name]?.captured == true

        private fun derivedFor(f: Field) = shapesFor(f).firstNotNullOfOrNull { conditions.derived(it, f.name) }

        private fun keyOf(f: Field) = "derived ${f.owner}.${f.name}"

        private fun derivedValue(f: Field): Value {
            val plain = super.value(f)
            if (isCaptured(f)) return plain
            val definition = derivedFor(f)?.value
            if (definition == null || definition.unresolvedReasons().isNotEmpty() || !mayEnter(keyOf(f))) return plain
            val body = within(keyOf(f)) { value(anchored(definition, f.of)) }
            return DerivedValue(plain as Field, body)
        }

        private fun derivedHolds(c: Compare): Condition? {
            val f = c.left as? Field ?: return null
            val lit = c.right as? Literal ?: return null
            if (!f.derived || lit.kind != "boolean" || isCaptured(f)) return null
            val definition = derivedFor(f)?.condition ?: return null
            if (definition.unresolvedReasons().isNotEmpty() || !mayEnter(keyOf(f))) return null
            val body = within(keyOf(f)) { condition(anchored(definition, f.of)) }
            val holds = DerivedHolds(super.value(f) as Field, body)
            return if (lit.text == "true") holds else Not(holds)
        }

        private fun shapeOf(v: Value): String? = when (v) {
            is RecordValue -> v.record.shape
            is Field -> v.type.instanceShape()
            else -> null
        }
    }

    /**
     * Replaces every `this` of a definition by [record]. The definition is read from inside some number
     * of nested collections wherever it mentions `this`, so the substituted record must be shifted: each
     * element reference in [record] points at a collection outside the record, and each collection that
     * the substitution passes into adds one more step between the reference and its collection. A
     * `this` that sits under k collections of the definition therefore receives [record] with every
     * element index raised by k.
     *
     * The `from` of a collection is read outside that collection, so the rewriter does not count the
     * collection when the substitution happens in `from`.
     */
    internal class Substituter(private val record: Value) : Rewriter() {
        override fun value(v: Value): Value =
            if (v is RecordValue && v.record is Subject) Shifter(depth).value(record) else super.value(v)
    }

    /** Raises the index of every element reference in a value by [by], for a value that moves [by] collections deeper. */
    private class Shifter(private val by: Int) : Rewriter() {
        override fun element(e: Element) = if (by == 0) e else Element(e.up + by, e.shape)
    }
}

/**
 * Rebuilds a condition tree, part by part. A subclass overrides [condition], [value], or [element] to
 * change one kind of part, and calls the parent version to keep rebuilding the parts inside.
 *
 * While the rewriter walks, [depth] is the number of collections that enclose the part being rebuilt.
 * The `from` of a collection is rebuilt at the depth of the collection's surroundings, and the `where`
 * is rebuilt one level deeper.
 */
internal open class Rewriter {
    /** The number of collections that enclose the part being rebuilt. */
    protected var depth = 0
        private set

    open fun element(e: Element): Element = e

    open fun condition(c: Condition): Condition = when (c) {
        Always, Never, is UnresolvedCondition -> c
        is And -> And(c.parts.map { condition(it) })
        is Or -> Or(c.parts.map { condition(it) }, c.fromBuiltin)
        is Not -> Not(condition(c.inner))
        is Compare -> Compare(c.op, value(c.left), value(c.right))
        is Present -> Present(value(c.value))
        is InRefinement -> InRefinement(value(c.record), c.name)
        is AtLeast -> AtLeast(c.n, collection(c.collection))
        is AtMost -> AtMost(c.n, collection(c.collection))
        is Defined -> Defined(value(c.record), c.name, condition(c.definition))
        is DerivedHolds -> when (val f = value(c.field)) {
            is Field -> DerivedHolds(f, condition(c.definition))
            is DerivedValue -> DerivedHolds(f.field, condition(c.definition))
            // A subclass replaced the field read by another value, so the property is read as that value.
            else -> Compare(CompareOp.EQ, f, Literal("boolean", "true"))
        }
    }

    open fun value(v: Value): Value = when (v) {
        is RecordValue -> if (v.record is Element) RecordValue(element(v.record)) else v
        is Field -> v.copy(of = value(v.of))
        is Count -> Count(collection(v.collection))
        is Sum -> v.copy(collection = collection(v.collection))
        is Arithmetic -> Arithmetic(v.op, value(v.left), value(v.right))
        is Call -> v.copy(args = v.args.map { value(it) })
        is DerivedValue -> when (val f = value(v.field)) {
            is Field -> DerivedValue(f, value(v.definition))
            is DerivedValue -> DerivedValue(f.field, value(v.definition))
            // A subclass replaced the field read by another value, which then stands for the whole property.
            else -> f
        }
        is Latest -> Latest(collection(v.collection), v.keys, v.greatest)
        is Conditional -> Conditional(condition(v.condition), value(v.then), value(v.otherwise), v.fromBuiltin)
        is Literal, Now, Today, is UnresolvedValue -> v
    }

    fun collection(c: Collection): Collection {
        val source = when (val s = c.source) {
            is Related -> Related(value(s.from), s.relationship)
            is AllOf, is UnresolvedSource -> s
        }
        depth++
        try {
            return Collection(source, c.elementShape, c.where?.let { condition(it) })
        } finally {
            depth--
        }
    }
}
