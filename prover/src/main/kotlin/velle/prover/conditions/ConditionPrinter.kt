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
    fun inline(c: Condition, names: (Placeholder) -> String = ::defaultName): String = Session(names).inline(c)

    fun value(v: Value, names: (Placeholder) -> String = ::defaultName): String = Session(names).value(v)

    private fun defaultName(p: Placeholder) = "${p.shape}#${p.id}"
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

    private fun lines(c: Condition, depth: Int, out: StringBuilder) {
        val pad = step.repeat(depth)
        when (c) {
            is And -> { out.append(pad).append("all of\n"); c.parts.forEach { lines(it, depth + 1, out) } }
            is Or -> { out.append(pad).append("any of\n"); c.parts.forEach { lines(it, depth + 1, out) } }
            is Not -> { out.append(pad).append("not\n"); lines(c.inner, depth + 1, out) }
            is Defined -> {
                out.append(pad).append(value(c.record)).append(" is ").append(c.name).append(", which means:\n")
                lines(c.definition, depth + 1, out)
            }
            is DerivedHolds -> {
                out.append(pad).append(value(c.field)).append(" holds, which means:\n")
                lines(c.definition, depth + 1, out)
            }
            is AtLeast -> collectionLines("at least ${c.n} of", c.collection, depth, out)
            is AtMost -> collectionLines("at most ${c.n} of", c.collection, depth, out)
            else -> out.append(pad).append(inline(c)).append('\n')
        }
    }

    private fun collectionLines(label: String, c: Collection, depth: Int, out: StringBuilder) {
        val pad = step.repeat(depth)
        entering(c) { head ->
            out.append(pad).append(label).append(' ').append(head)
            if (c.where == null) out.append('\n')
            else { out.append(", where\n"); lines(c.where, depth + 1, out) }
        }
    }

    /**
     * Gives the collection the next label, makes the collection the innermost one while [body] runs,
     * and passes the text that introduces the collection to [body]. The `from` of the collection is
     * printed before the label is pushed, because the `from` is read outside the collection.
     */
    private fun <T> entering(c: Collection, body: (String) -> T): T {
        val from = (c.source as? Related)?.let { value(it.from) }
        val label = "#${++printed}"
        stack.add(label)
        try {
            return body(collectionHead(c, label, from))
        } finally {
            stack.removeAt(stack.lastIndex)
        }
    }

    /** The condition on a single line. */
    fun inline(c: Condition): String = when (c) {
        Always -> "always"
        Never -> "never"
        is And -> c.parts.joinToString(" and ", "(", ")") { inline(it) }
        is Or -> c.parts.joinToString(" or ", "(", ")") { inline(it) }
        is Not -> if (c.inner is Compare && textTest(c.inner) != null) "not (${inline(c.inner)})" else "not ${inline(c.inner)}"
        is Compare -> textTest(c) ?: "${value(c.left)} ${c.op.symbol} ${value(c.right)}"
        is Present -> "${value(c.value)} is some"
        is InRefinement -> "${value(c.record)} is ${c.name}"
        is Defined -> "${value(c.record)} is ${c.name} (which means: ${inline(c.definition)})"
        is DerivedHolds -> "${value(c.field)} holds (which means: ${inline(c.definition)})"
        is AtLeast -> "at least ${c.n} of ${collectionInline(c.collection)}"
        is AtMost -> "at most ${c.n} of ${collectionInline(c.collection)}"
        is UnresolvedCondition -> "UNRESOLVED [${c.written}] (${c.why})"
    }

    /**
     * A comparison of a text test with `true` or `false`, written as the test: `code starts with "AB"`, or `not (code starts with "AB")`.
     * Returns null for any other comparison.
     */
    private fun textTest(c: Compare): String? {
        val call = c.left as? Call ?: return null
        if (call.textOperator == null && !call.isBlankTest && !call.isEmptyTest) return null
        val literal = (c.right as? Literal)?.takeIf { it.kind == "boolean" && (c.op == CompareOp.EQ || c.op == CompareOp.NE) } ?: return null
        val said = value(call)
        val holds = (c.op == CompareOp.EQ) == (literal.text == "true")
        return if (holds) said else "not ($said)"
    }

    fun value(v: Value): String = when (v) {
        is RecordValue -> record(v.record)
        is Field -> {
            val owner = value(v.of)
            // A name that holds spaces, such as "a Payment of this", needs brackets before a field name.
            "${if (v.of is RecordValue && ' ' in owner) "($owner)" else owner}.${v.name}${if (v.derived) " (derived)" else ""}"
        }
        is DerivedValue -> "${value(v.field.of)}.${v.field.name} (= ${value(v.definition)})"
        is Literal -> if (v.kind == "text" || v.kind == "time") "\"${v.text}\"" else v.text
        is Count -> "count(${collectionInline(v.collection)})"
        is Sum -> "sum(${collectionInline(v.collection)}${v.field?.let { ", $it" } ?: ""})"
        is Arithmetic -> "(${value(v.left)} ${v.op} ${value(v.right)})"
        is Call -> when {
            v.textOperator != null -> "${value(v.args[0])} ${v.textOperator} ${value(v.args[1])}"
            v.isBlankTest -> "${value(v.args[0])} is blank"
            v.isEmptyTest -> "${value(v.args[0])} is empty"
            v.isJoin || v.isPattern -> "\"" + v.args.joinToString("") { if (it is Literal && it.kind == "text") it.text else "\${" + value(it) + "}" } + "\""
            else -> "${v.name}(${v.args.joinToString(", ") { value(it) }})"
        }
        is Latest -> "${if (v.greatest) "latest" else "first"}(${collectionInline(v.collection)} by ${v.keys.joinToString(", ")})"
        is Conditional -> "(if ${inline(v.condition)} then ${value(v.then)} else ${value(v.otherwise)})"
        Now -> "now"
        Today -> "today"
        is UnresolvedValue -> "UNRESOLVED [${v.written}] (${v.why})"
    }

    private fun record(r: RecordRef): String = when (r) {
        is Subject -> "this"
        // An index that reaches past every collection entered means the part was printed without its host.
        is Placeholder -> names(r)
        is Element -> stack.getOrNull(stack.size - 1 - r.up) ?: "^${r.up}"
    }

    private fun collectionHead(c: Collection, label: String, from: String?): String = when (val s = c.source) {
        is Related -> {
            val r = s.relationship
            val how = if (r.direction == Direction.BACKWARD) "related to $from by ${r.declaredOn}.${r.field}"
            else "held by $from in ${r.declaredOn}.${r.field}"
            "$label ${c.elementShape} $how"
        }
        is AllOf -> "$label every ${s.shape}"
        is UnresolvedSource -> "UNRESOLVED [${s.written}] (${s.why})"
    }

    private fun collectionInline(c: Collection): String =
        entering(c) { head -> head + (c.where?.let { " where ${inline(it)}" } ?: "") }
}
