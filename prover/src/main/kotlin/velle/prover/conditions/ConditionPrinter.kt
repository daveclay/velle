package velle.prover.conditions

/**
 * Prints resolved conditions as indented text that shows their structure.
 *
 * An [Element] carries only a relative index, which is hard to read. So the printer gives each
 * collection a friendly label `#1`, `#2`, ... in the order that the collections are printed, and
 * prints each element reference as the label of the collection that the index points at.
 */
object ConditionPrinter {
    /** The condition as indented lines, starting at the given depth. */
    fun print(condition: Condition, depth: Int = 0, names: (Placeholder) -> String = ::defaultName): String =
        Session(names).print(condition, depth)

    /** The condition on a single line. */
    fun inline(condition: Condition, names: (Placeholder) -> String = ::defaultName): String = Session(names).inline(condition)

    fun value(value: Value, names: (Placeholder) -> String = ::defaultName): String = Session(names).value(value)

    private fun defaultName(placeholder: Placeholder) = "${placeholder.shape}#${placeholder.id}"
}

/**
 * One printing run. The run keeps the labels of the collections entered so far, innermost last, so
 * that an element reference with index `up` is the label at position `size - 1 - up`.
 */
private class Session(private val names: (Placeholder) -> String) {
    private val step = "  "
    private val stack = ArrayList<String>()
    private var printed = 0

    fun print(condition: Condition, depth: Int): String =
        buildString { lines(condition, depth, this) }.trimEnd()

    private fun lines(condition: Condition, depth: Int, out: StringBuilder) {
        val pad = step.repeat(depth)
        when (condition) {
            is And -> { out.append(pad).append("all of\n"); condition.parts.forEach { lines(it, depth + 1, out) } }
            is Or -> { out.append(pad).append("any of\n"); condition.parts.forEach { lines(it, depth + 1, out) } }
            is Not -> { out.append(pad).append("not\n"); lines(condition.inner, depth + 1, out) }
            is Defined -> {
                out.append(pad).append(value(condition.record)).append(" is ").append(condition.name).append(", which means:\n")
                lines(condition.definition, depth + 1, out)
            }
            is DerivedHolds -> {
                out.append(pad).append(value(condition.field)).append(" holds, which means:\n")
                lines(condition.definition, depth + 1, out)
            }
            is AtLeast -> collectionLines("at least ${condition.count} of", condition.collection, depth, out)
            is AtMost -> collectionLines("at most ${condition.count} of", condition.collection, depth, out)
            else -> out.append(pad).append(inline(condition)).append('\n')
        }
    }

    private fun collectionLines(label: String, collection: Collection, depth: Int, out: StringBuilder) {
        val pad = step.repeat(depth)
        entering(collection) { head ->
            out.append(pad).append(label).append(' ').append(head)
            if (collection.where == null) out.append('\n')
            else { out.append(", where\n"); lines(collection.where, depth + 1, out) }
        }
    }

    /**
     * Gives the collection the next label, makes the collection the innermost one while [body] runs,
     * and passes the text that introduces the collection to [body]. The `from` of the collection is
     * printed before the label is pushed, because the `from` is read outside the collection.
     */
    private fun <T> entering(collection: Collection, body: (String) -> T): T {
        val from = (collection.source as? Related)?.let { value(it.from) }
        val label = "#${++printed}"
        stack.add(label)
        try {
            return body(collectionHead(collection, label, from))
        } finally {
            stack.removeAt(stack.lastIndex)
        }
    }

    /** The condition on a single line. */
    fun inline(condition: Condition): String = when (condition) {
        Always -> "always"
        Never -> "never"
        is And -> condition.parts.joinToString(" and ", "(", ")") { inline(it) }
        is Or -> condition.parts.joinToString(" or ", "(", ")") { inline(it) }
        is Not -> if (condition.inner is Compare && textTest(condition.inner) != null) "not (${inline(condition.inner)})" else "not ${inline(condition.inner)}"
        is Compare -> textTest(condition) ?: "${value(condition.left)} ${condition.op.symbol} ${value(condition.right)}"
        is Present -> "${value(condition.value)} is some"
        is InRefinement -> "${value(condition.record)} is ${condition.name}"
        is Defined -> "${value(condition.record)} is ${condition.name} (which means: ${inline(condition.definition)})"
        is DerivedHolds -> "${value(condition.field)} holds (which means: ${inline(condition.definition)})"
        is AtLeast -> "at least ${condition.count} of ${collectionInline(condition.collection)}"
        is AtMost -> "at most ${condition.count} of ${collectionInline(condition.collection)}"
        is UnresolvedCondition -> "UNRESOLVED [${condition.written}] (${condition.why})"
    }

    /**
     * A comparison of a text test with `true` or `false`, written as the test: `code starts with "AB"`, or `not (code starts with "AB")`.
     * Returns null for any other comparison.
     */
    private fun textTest(comparison: Compare): String? {
        val call = comparison.left as? Call ?: return null
        if (call.textOperator == null && !call.isBlankTest && !call.isEmptyTest) return null
        val literal = (comparison.right as? Literal)?.takeIf { it.kind == "boolean" && (comparison.op == CompareOp.EQ || comparison.op == CompareOp.NE) } ?: return null
        val said = value(call)
        val holds = (comparison.op == CompareOp.EQ) == (literal.text == "true")
        return if (holds) said else "not ($said)"
    }

    fun value(resolvedValue: Value): String = when (resolvedValue) {
        is RecordValue -> record(resolvedValue.record)
        is Field -> {
            val owner = value(resolvedValue.of)
            // A name that holds spaces, such as "a Payment of this", needs brackets before a field name.
            "${if (resolvedValue.of is RecordValue && ' ' in owner) "($owner)" else owner}.${resolvedValue.name}${if (resolvedValue.derived) " (derived)" else ""}"
        }
        is DerivedValue -> "${value(resolvedValue.field.of)}.${resolvedValue.field.name} (= ${value(resolvedValue.definition)})"
        is Literal -> if (resolvedValue.kind == "text" || resolvedValue.kind == "time") "\"${resolvedValue.text}\"" else resolvedValue.text
        is Count -> "count(${collectionInline(resolvedValue.collection)})"
        is Sum -> "sum(${collectionInline(resolvedValue.collection)}${resolvedValue.field?.let { ", $it" } ?: ""})"
        is Arithmetic -> "(${value(resolvedValue.left)} ${resolvedValue.op} ${value(resolvedValue.right)})"
        is Call -> when {
            resolvedValue.textOperator != null -> "${value(resolvedValue.args[0])} ${resolvedValue.textOperator} ${value(resolvedValue.args[1])}"
            resolvedValue.isBlankTest -> "${value(resolvedValue.args[0])} is blank"
            resolvedValue.isEmptyTest -> "${value(resolvedValue.args[0])} is empty"
            resolvedValue.isJoin || resolvedValue.isPattern -> "\"" + resolvedValue.args.joinToString("") { if (it is Literal && it.kind == "text") it.text else "\${" + value(it) + "}" } + "\""
            else -> "${resolvedValue.name}(${resolvedValue.args.joinToString(", ") { value(it) }})"
        }
        is Latest -> "${if (resolvedValue.greatest) "latest" else "first"}(${collectionInline(resolvedValue.collection)} by ${resolvedValue.keys.joinToString(", ")})"
        is Conditional -> "(if ${inline(resolvedValue.condition)} then ${value(resolvedValue.then)} else ${value(resolvedValue.otherwise)})"
        Now -> "now"
        Today -> "today"
        is UnresolvedValue -> "UNRESOLVED [${resolvedValue.written}] (${resolvedValue.why})"
    }

    private fun record(recordRef: RecordRef): String = when (recordRef) {
        is Subject -> "this"
        // An index that reaches past every collection entered means the part was printed without its host.
        is Placeholder -> names(recordRef)
        is Element -> stack.getOrNull(stack.size - 1 - recordRef.up) ?: "^${recordRef.up}"
    }

    private fun collectionHead(collection: Collection, label: String, from: String?): String = when (val source = collection.source) {
        is Related -> {
            val relationship = source.relationship
            val how = if (relationship.direction == Direction.BACKWARD) "related to $from by ${relationship.declaredOn}.${relationship.field}"
            else "held by $from in ${relationship.declaredOn}.${relationship.field}"
            "$label ${collection.elementShape} $how"
        }
        is AllOf -> "$label every ${source.shape}"
        is UnresolvedSource -> "UNRESOLVED [${source.written}] (${source.why})"
    }

    private fun collectionInline(collection: Collection): String =
        entering(collection) { head -> head + (collection.where?.let { " where ${inline(it)}" } ?: "") }
}
