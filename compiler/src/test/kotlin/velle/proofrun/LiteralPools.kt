package velle.proofrun

import velle.Assignment
import velle.Binary
import velle.DecLit
import velle.Decl
import velle.DurationLit
import velle.Expr
import velle.FieldInit
import velle.FunCall
import velle.IntLit
import velle.ListLit
import velle.PathExpr
import velle.TextLit
import velle.UnaryMinus
import java.lang.reflect.Modifier
import java.math.BigDecimal

/**
 * The constants a spec compares its fields with, by the field's name: the numbers and the texts its
 * conditions mention. A field written from another field (`account.balance = reported`, or `balance: reported`
 * in a `from` block), or compared with one, shares that field's constants, so the value an act brings can reach
 * the condition the rule writes it for.
 */
internal class LiteralPools(declarations: List<Decl>) {
    private val numbersByField = mutableMapOf<String, MutableSet<BigDecimal>>()
    private val textsByField = mutableMapOf<String, MutableSet<String>>()

    /** The whole days of every duration constant in the spec. */
    val durationDays: Set<Long>

    init {
        val nodes = declarations.flatMap { declaration -> syntaxNodes(declaration).toList() }
        nodes.filterIsInstance<Binary>().forEach { comparison -> collectComparison(comparison) }
        val sharings = nodes.flatMap { node -> sharedNames(node) }
        repeat(SHARING_PASSES) { sharings.forEach { (from, to) -> share(from, to) } }
        durationDays = nodes.filterIsInstance<DurationLit>().mapNotNull { duration -> wholeDays(duration) }.toSet()
    }

    fun numbersOf(field: String): Set<BigDecimal> = numbersByField[field].orEmpty()
    fun textsOf(field: String): Set<String> = textsByField[field].orEmpty()

    private fun collectComparison(comparison: Binary) {
        if (comparison.op !in COMPARISONS) return
        collectConstantBeside(comparison.left, comparison.right)
        collectConstantBeside(comparison.right, comparison.left)
    }

    /**
     * [constantSide] is a constant, or a list of them after `in`: every field [otherSide] reads takes each. A
     * number compared with `length(field)` gives the field a text of that length and of each neighbouring one.
     */
    private fun collectConstantBeside(constantSide: Expr, otherSide: Expr) {
        val constants = if (constantSide is ListLit) constantSide.items else listOf(constantSide)
        val fields = fieldNamesIn(otherSide)
        val measuredFields = if (otherSide is FunCall && otherSide.name == "length") fields else emptySet()
        for (constant in constants) {
            numberOf(constant)?.let { number -> fields.forEach { field -> numbersByField.getOrPut(field) { mutableSetOf() }.add(number) } }
            (constant as? TextLit)?.let { text -> fields.forEach { field -> textsByField.getOrPut(field) { mutableSetOf() }.add(text.value) } }
            numberOf(constant)?.let { length -> measuredFields.forEach { field -> textsByField.getOrPut(field) { mutableSetOf() }.addAll(textsAround(length)) } }
        }
    }

    /** Texts of digits one shorter than [length], as long, and one longer. */
    private fun textsAround(length: BigDecimal): List<String> =
        listOf(length.toInt() - 1, length.toInt(), length.toInt() + 1).filter { size -> size >= 0 }.map { size -> "4".repeat(size) }

    /** The pairs (field whose constants are shared, field that takes them) [node] states. */
    private fun sharedNames(node: Any): List<Pair<String, String>> = when (node) {
        is Assignment -> fieldNamesIn(node.value).map { source -> lastName(node.target) to source }
        is FieldInit -> fieldNamesIn(node.value).map { source -> node.name to source }
        is Binary -> if (node.op in COMPARISONS) bothWays(fieldNamesIn(node.left), fieldNamesIn(node.right)) else emptyList()
        else -> emptyList()
    }

    private fun bothWays(leftNames: Set<String>, rightNames: Set<String>): List<Pair<String, String>> =
        leftNames.flatMap { left -> rightNames.flatMap { right -> listOf(left to right, right to left) } }

    private fun share(from: String, to: String) {
        numbersByField[from]?.let { numbers -> numbersByField.getOrPut(to) { mutableSetOf() }.addAll(numbers) }
        textsByField[from]?.let { texts -> textsByField.getOrPut(to) { mutableSetOf() }.addAll(texts) }
    }

    private companion object {
        val COMPARISONS = setOf("<", "<=", ">", ">=", "==", "!=", "in")
        const val SHARING_PASSES = 3
    }
}

private fun numberOf(expression: Expr): BigDecimal? = when (expression) {
    is IntLit -> BigDecimal(expression.value)
    is DecLit -> BigDecimal(expression.text)
    is UnaryMinus -> numberOf(expression.inner)?.negate()
    else -> null
}

private fun wholeDays(duration: DurationLit): Long? = when (duration.unit.removeSuffix("s")) {
    "day" -> duration.amount
    "week" -> duration.amount * 7
    else -> null
}

/** The field each path in [expression] ends at: its last step, or its root when it has none. */
private fun fieldNamesIn(expression: Expr): Set<String> =
    syntaxNodes(expression).filterIsInstance<PathExpr>().map { path -> lastName(path) }.filter { name -> name != "this" }.toSet()

private fun lastName(path: PathExpr): String = path.segs.lastOrNull()?.name ?: path.root

/**
 * Every node of the syntax tree under [root], [root] first. The tree is made of the parser's data classes and
 * lists of them, so every field of a node in the `velle` package is walked.
 */
internal fun syntaxNodes(root: Any): Sequence<Any> = sequence {
    when {
        root is List<*> -> root.filterNotNull().forEach { element -> yieldAll(syntaxNodes(element)) }
        isSyntaxNode(root) -> {
            yield(root)
            for (child in childrenOf(root)) yieldAll(syntaxNodes(child))
        }
    }
}

/** A class the parser builds: one of the package `velle` itself, never a registered type of `velle.ext`. */
private fun isSyntaxNode(candidate: Any): Boolean =
    candidate.javaClass.packageName == "velle" && !candidate.javaClass.isEnum && candidate !is velle.Value

private fun childrenOf(node: Any): List<Any> =
    node.javaClass.declaredFields
        .filterNot { field -> Modifier.isStatic(field.modifiers) }
        .mapNotNull { field ->
            field.isAccessible = true
            field.get(node)
        }
