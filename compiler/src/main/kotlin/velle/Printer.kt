package velle

/** Pretty-prints AST back to Velle source — provenance headers for generated specs. */
object Printer {

    /** The act's closure as written: `a, b` flat, braces where an entry carries its own closure. */
    private fun withClause(entries: List<WithEntry>): String = entries.joinToString(", ") {
        if (it.children.isEmpty()) it.name else "${it.name} with { ${withClause(it.children)} }"
    }

    /** What a shape's declaration opens with; a stored shape that is an act says so after its name. */
    private fun openingWords(shape: ShapeDecl): String = when {
        shape.exposed && shape.transient -> "act "
        shape.transient -> "transient shape "
        else -> "shape "
    }

    fun print(d: Decl): String = when (d) {
        is ShapeDecl -> buildString {
            append(openingWords(d))
            append(d.name)
            if (d.takes.isNotEmpty()) append(" is ${d.takes.joinToString(", ")}")
            if (d.exposed && !d.transient) append(" as act")
            d.actor?.let { append(" by ${it.shape}"); if (it.named) append(" as ${it.name}") }
            append(" {\n")
            d.members.filterNot { it is ActorProp || it.declaredOn != null }.forEach { append("    ${member(it)}\n") }
            append("}")
            if (d.with.isNotEmpty()) append(" with " + withClause(d.with))
        }
        is RefinementDecl -> buildString {
            append("shape ${d.name} = ${refExpr(d.expr)}")
            if (d.members.isNotEmpty()) {
                append(" {\n")
                d.members.forEach { append("    ${member(it)}\n") }
                append("}")
            }
        }
        is RuleDecl -> buildString {
            append("rule ${d.name} when ")
            append(d.trigger.keyword)
            append(condition(d.condition))
            if (d.preposition != null) append(" ${d.preposition} ${d.triggers.joinToString(", ")}")
            d.by?.let { append(" by ${it.shape}${if (it.optional) "?" else ""}"); if (it.named) append(" as ${it.name}") }
            if (d.toleratesLoss || d.toleratesContention) append(
                " tolerates " + listOfNotNull(
                    "loss".takeIf { d.toleratesLoss }, "contention".takeIf { d.toleratesContention }
                ).joinToString(", ")
            )
            append(" {\n")
            body(d.body, "    ")
            append("}")
        }
        is NeverDecl -> constraint(d) +
            if (d.toleratesContention) " tolerates contention" else ""
        is VisibilityDefault -> visible(d.clause)
        is UsesDecl -> "uses ${d.qualified}" + (d.alias?.let { " as $it" } ?: "")
        is EnumDecl -> "${d.name} is one of " + d.words.joinToString(", ") { word -> "\"$word\"" }
    }

    /** `visible to Staff as viewer where ...` / `visible to anyone` (Reference §22). */
    fun visible(c: VisibleClause): String = buildString {
        append("visible to ").append(c.shape ?: "anyone")
        if (c.named) append(" as ${c.name}")
        c.where?.let { append(" where ${expr(it)}") }
    }

    private fun fieldVisibility(cs: List<VisibleClause>): String = cs.joinToString("") { " " + visible(it) }

    /** The constraint as the author wrote it, without its tolerance clause:
     *  `never (X where P)` or `X requires P`. */
    fun constraint(d: NeverDecl): String =
        d.keyDeclaration
            ?: d.requirement?.let { "${it.subject} requires ${expr(it.predicate)}" }
            ?: "never ${condition(d.target)}"

    /** The constraint's body for a label: the forbidden configuration of a `never`
     *  (`X where P`, as diagnostics have always quoted it), a requirement as written,
     *  or a key as written with the shape it is on. */
    fun constraintBody(d: NeverDecl): String =
        d.keyDeclaration?.let { "$it on ${(d.target as RefName).name}" }
            ?: d.requirement?.let { "${it.subject} requires ${expr(it.predicate)}" }
            ?: refExpr(d.target)

    private fun condition(e: RefExpr): String =
        if (e is RefName && e.where == null) e.name else "(${refExpr(e)})"

    private fun StringBuilder.body(items: List<BodyItem>, indent: String) {
        for (it in items) when (it) {
            ThenMarker -> append("${indent}then\n")
            is Assignment -> append("$indent${assignmentTarget(it)} = ${expr(it.value)}\n")
            is Creation -> append("$indent${creation(it)}\n")
            is DeleteStmt -> append("${indent}delete ${deletion(it)}\n")
            is ForEach -> {
                append("${indent}for each ${it.bindings.joinToString(", ") { b -> loopBinding(b) }} {\n")
                body(it.body, "$indent    ")
                append("$indent}\n")
            }
        }
    }

    /** An assignment's left side as written: `member.loans.flagged`, or `(member.loans where dueOn < this.before).flagged`. */
    fun assignmentTarget(assignment: Assignment): String {
        val collection = assignment.filteredCollection ?: return expr(assignment.target)
        return "${expr(collection)}.${assignment.target.segs.last().name}"
    }

    /** One statement of a rule's body as written, a `for each` block with its statements. */
    fun bodyItem(item: BodyItem): String = buildString { body(listOf(item), "") }.trimEnd()

    /** `name in <collection>` or `name from <a> to <b>` (Reference §14). */
    fun loopBinding(b: LoopBinding): String = when (val s = b.source) {
        is LoopSource.Over -> "${b.name} in ${expr(s.expr)}"
        is LoopSource.Range -> "${b.name} from ${expr(s.from)} to ${expr(s.to)}"
    }

    private fun creation(c: Creation): String = buildString {
        append(c.shape)
        if (c.forExpr != null) {
            append(" for ${expr(c.forExpr)}")
            c.fields.forEach { append(" ${it.name}: ${expr(it.value)}") }
        } else {
            append(" from { ")
            append(c.fields.joinToString(", ") { "${it.name}: ${expr(it.value)}" })
            append(" }")
        }
        c.alias?.let { append(" as $it") }
    }

    fun member(m: Member): String = when (m) {
        is StoredProp -> buildString {
            if (m.transient) append("transient ")
            append("${m.name}: ${type(m.type)}")
            m.initially?.let { append(" initially ${expr(it)}") }
            if (m.initiallyRequired) append(" initially required")
            m.tolerates?.let { append(" tolerates $it") }
            if (m.unique) append(" unique")
            append(fieldVisibility(m.visible))
        }
        is UniqueKey -> "unique (${m.fields.joinToString(", ")})"
        is DerivedProp -> (if (m.captured) "captured " else "") + m.name + (m.type?.let { ": ${type(it)}" } ?: "") + " = ${expr(m.expr)}" + fieldVisibility(m.visible)
        is TimestampProp -> "${m.name}: timestamp on ${m.on}" + fieldVisibility(m.visible)
        is VisibleClause -> visible(m)
        is ActorProp -> "by ${m.shape}" + if (m.named) " as ${m.name}" else ""
        is FrozenClause -> "frozen" + if (m.fields.isEmpty()) "" else " ${m.fields.joinToString(", ")}"
        UndeletableClause -> "undeletable"
    }

    fun type(t: TypeRef): String = when (t) {
        is ScalarType -> (if (t.many) "many " else "") + t.name + if (t.optional) "?" else ""
        is RelType -> (if (t.many) "many " else "one ") + t.shape + if (t.optional) "?" else ""
    }

    fun refExpr(e: RefExpr): String = when (e) {
        is RefName -> e.name + (e.where?.let { " where ${expr(it)}" } ?: "")
        is RefNot -> "not ${refOperand(e.inner)}"
        is RefAnd -> "${refOperand(e.left)} and ${refOperand(e.right)}"
        is RefOr -> "${refOperand(e.left)} or ${refOperand(e.right)}"
    }

    private fun refOperand(e: RefExpr): String =
        if (e is RefName && e.where != null) "(${refExpr(e)})"
        else if (e is RefOr || e is RefAnd) "(${refExpr(e)})"
        else refExpr(e)

    /** A run of a text literal with pieces as the lexer reads it back: the quote, the backslash,
     *  a `${` that is characters, and the line breaks escaped. */
    private fun escapeRun(text: String): String = text
        .replace("\\", "\\\\").replace("\"", "\\\"").replace("\${", "\\\${")
        .replace("\n", "\\n").replace("\t", "\\t").replace("\r", "\\r")

    /** A delete's target as written: the path, or the path and its filter in parentheses. */
    fun deletion(deletion: DeleteStmt): String =
        deletion.filter?.let { filter -> "(${expr(deletion.target)} where ${expr(filter)})" } ?: expr(deletion.target)

    fun expr(e: Expr): String = when (e) {
        is IntLit -> e.value.toString()
        is DecLit -> e.text
        is TextLit -> "\"${e.value}\""
        is Interpolation -> "\"" + e.parts.joinToString("") { part ->
            when (part) {
                is TextRun -> escapeRun(part.text)
                is TextPiece -> "\${" + expr(part.expr) + "}"
            }
        } + "\""
        is BoolLit -> e.value.toString()
        NoneLit -> "none"
        EmptyLit -> "empty"
        NowLit -> "now"
        TodayLit -> "today"
        is DurationLit -> "${e.amount} ${e.unit}"
        is ListLit -> "[${e.items.joinToString(", ") { expr(it) }}]"
        is PathExpr -> e.root + e.segs.joinToString("") { (if (it.viaQdot) "?." else ".") + it.name }
        is UnaryMinus -> "-${operand(e.inner)}"
        is Binary -> "${operand(e.left)} ${e.op} ${operand(e.right)}"
        is RefLit -> e.ref.toString()
        is ValueLit -> when (val v = e.value) {
            is Value.VText -> "\"${v.v}\""
            is Value.VNum -> v.v.toPlainString()
            is Value.VBool -> v.v.toString()
            is Value.VDate -> v.v.toString()
            is Value.VDateTime -> v.v.toString()
            is Value.VRef -> "#${v.id}"
            Value.VNone -> "none"
            else -> v.toString()
        }
        is NotExpr ->
            if (e.inner is IsExpr && e.inner.kind == "refinement") "${operand(e.inner.subject)} is not ${e.inner.refinement}"
            else if (e.inner is IsExpr && e.inner.kind == "held") "${operand(e.inner.subject)} is not held"
            else "not ${operand(e.inner)}"
        is IfExpr -> "if ${expr(e.condition)} then ${expr(e.thenExpr)} else ${expr(e.elseExpr)}"
        is IsExpr -> "${operand(e.subject)} ${if (e.toBe) "to be" else "is"} ${
            when (e.kind) {
                "none" -> "none"; "some" -> "some"; "empty" -> "empty"; "notEmpty" -> "not empty"; "held" -> "held"
                else -> e.refinement ?: "?"
            }
        }"
        is ExistsExpr ->
            if (e.shape != null) "exists ${e.shape} for ${expr(e.forExpr!!)}"
            else "exists (${collection(e.collection!!)})"
        is AggCall -> if (e.keyLookup) "(${collection(e.collection)})" else
            "${e.name}(${collection(e.collection)}${e.field?.let { ", $it" } ?: ""}" +
            (if (e.orderBy.isEmpty()) "" else " by ${e.orderBy.joinToString(", ")}") + ")"
        is FunCall -> "${e.name}(${e.args.joinToString(", ") { expr(it) }})"
        is SingularFor -> "(${e.shape} for ${expr(e.forExpr)})"
        is SetExpr -> "(${collection(e.collection)})"
        is WalkExpr -> "walk ${e.rel}" + (e.steps?.let { " for $it steps" } ?: "") + (e.until?.let { " until ${expr(it)}" } ?: "")
        is Access -> operand(e.target) + e.segs.joinToString("") { (if (it.viaQdot) "?." else ".") + it.name }
        is ShapeForSource -> "${e.shape} for ${expr(e.forExpr)}"
    }

    private fun operand(e: Expr): String = when (e) {
        is Binary, is IfExpr, is IsExpr, is NotExpr, is ExistsExpr -> "(${expr(e)})"
        else -> expr(e)
    }

    private fun collection(c: CollectionExpr): String = buildString {
        append(c.bindings.joinToString(", ") { b ->
            (if (b.source is ShapeForSource) expr(b.source) else expr(b.source)) +
                (b.alias?.let { " as $it" } ?: "")
        })
        c.where?.let { append(" where ${expr(it)}") }
    }
}
