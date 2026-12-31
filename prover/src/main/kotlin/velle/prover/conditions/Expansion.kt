package velle.prover.conditions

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
    fun expand(condition: Condition): Condition = Expander().condition(condition)

    /** The value with every refinement name and derived property expanded. */
    fun expandValue(value: Value): Value = Expander().value(value)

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

        override fun condition(condition: Condition): Condition = when {
            condition is InRefinement -> refinement(condition)
            condition is Compare && condition.op == CompareOp.EQ -> derivedHolds(condition) ?: super.condition(condition)
            else -> super.condition(condition)
        }

        override fun value(value: Value): Value = if (value is Field && value.derived) derivedValue(value) else super.value(value)

        private fun refinement(refinement: InRefinement): Condition {
            val definition = conditions.refinement(refinement.name)?.condition
            val key = "refinement ${refinement.name}"
            if (definition == null || definition.unresolvedReasons().isNotEmpty() || !mayEnter(key)) {
                return InRefinement(value(refinement.record), refinement.name)
            }
            val body = within(key) { condition(anchored(definition, refinement.record)) }
            return Defined(value(refinement.record), refinement.name, body)
        }

        /** The shapes under which the derived property may be stored: the record's shape, then the field's owner. */
        private fun shapesFor(field: Field): List<String> = listOfNotNull(shapeOf(field.of), field.owner).distinct()

        private fun isCaptured(field: Field) = conditions.model.membersOf(field.owner)[field.name]?.captured == true

        private fun derivedFor(field: Field) = shapesFor(field).firstNotNullOfOrNull { conditions.derived(it, field.name) }

        private fun keyOf(field: Field) = "derived ${field.owner}.${field.name}"

        private fun derivedValue(field: Field): Value {
            val plain = super.value(field)
            if (isCaptured(field)) return plain
            val definition = derivedFor(field)?.value
            if (definition == null || definition.unresolvedReasons().isNotEmpty() || !mayEnter(keyOf(field))) return plain
            val body = within(keyOf(field)) { value(anchored(definition, field.of)) }
            return DerivedValue(plain as Field, body)
        }

        private fun derivedHolds(comparison: Compare): Condition? {
            val field = comparison.left as? Field ?: return null
            val literal = comparison.right as? Literal ?: return null
            if (!field.derived || literal.kind != "boolean" || isCaptured(field)) return null
            val definition = derivedFor(field)?.condition ?: return null
            if (definition.unresolvedReasons().isNotEmpty() || !mayEnter(keyOf(field))) return null
            val body = within(keyOf(field)) { condition(anchored(definition, field.of)) }
            val holds = DerivedHolds(super.value(field) as Field, body)
            return if (literal.text == "true") holds else Not(holds)
        }

        private fun shapeOf(value: Value): String? = when (value) {
            is RecordValue -> value.record.shape
            is Field -> value.type.instanceShape()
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
        override fun value(value: Value): Value =
            if (value is RecordValue && value.record is Subject) Shifter(depth).value(record) else super.value(value)
    }

    /** Raises the index of every element reference in a value by [by], for a value that moves [by] collections deeper. */
    private class Shifter(private val by: Int) : Rewriter() {
        override fun element(element: Element) = if (by == 0) element else Element(element.up + by, element.shape)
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

    open fun element(element: Element): Element = element

    open fun condition(condition: Condition): Condition = when (condition) {
        Always, Never, is UnresolvedCondition -> condition
        is And -> And(condition.parts.map { condition(it) })
        is Or -> Or(condition.parts.map { condition(it) }, condition.fromBuiltin)
        is Not -> Not(condition(condition.inner))
        is Compare -> Compare(condition.op, value(condition.left), value(condition.right))
        is Present -> Present(value(condition.value))
        is InRefinement -> InRefinement(value(condition.record), condition.name)
        is AtLeast -> AtLeast(condition.count, collection(condition.collection))
        is AtMost -> AtMost(condition.count, collection(condition.collection))
        is Defined -> Defined(value(condition.record), condition.name, condition(condition.definition))
        is DerivedHolds -> when (val rebuiltField = value(condition.field)) {
            is Field -> DerivedHolds(rebuiltField, condition(condition.definition))
            is DerivedValue -> DerivedHolds(rebuiltField.field, condition(condition.definition))
            // A subclass replaced the field read by another value, so the property is read as that value.
            else -> Compare(CompareOp.EQ, rebuiltField, Literal("boolean", "true"))
        }
    }

    open fun value(value: Value): Value = when (value) {
        is RecordValue -> if (value.record is Element) RecordValue(element(value.record)) else value
        is Field -> value.copy(of = value(value.of))
        is Count -> Count(collection(value.collection))
        is Sum -> value.copy(collection = collection(value.collection))
        is Arithmetic -> Arithmetic(value.op, value(value.left), value(value.right))
        is Call -> value.copy(args = value.args.map { value(it) })
        is DerivedValue -> when (val rebuiltField = value(value.field)) {
            is Field -> DerivedValue(rebuiltField, value(value.definition))
            is DerivedValue -> DerivedValue(rebuiltField.field, value(value.definition))
            // A subclass replaced the field read by another value, which then stands for the whole property.
            else -> rebuiltField
        }
        is Latest -> Latest(collection(value.collection), value.keys, value.greatest)
        is Conditional -> Conditional(condition(value.condition), value(value.then), value(value.otherwise), value.fromBuiltin)
        is Literal, Now, Today, is UnresolvedValue -> value
    }

    fun collection(collection: Collection): Collection {
        val source = when (val originalSource = collection.source) {
            is Related -> Related(value(originalSource.from), originalSource.relationship)
            is AllOf, is UnresolvedSource -> originalSource
        }
        depth++
        try {
            return Collection(source, collection.elementShape, collection.where?.let { condition(it) })
        } finally {
            depth--
        }
    }
}
