package velle.conditionsolver.tableau

import velle.conditionsolver.conditions.Condition
import velle.conditionsolver.conditions.ConditionResolver
import velle.conditionsolver.conditions.Conditions
import velle.conditionsolver.conditions.unresolvedReasons
import velle.Assignment
import velle.Binary
import velle.BoolLit
import velle.Creation
import velle.DecLit
import velle.DurationLit
import velle.Expr
import velle.FunCall
import velle.IfExpr
import velle.IntLit
import velle.IsExpr
import velle.ListLit
import velle.NoneLit
import velle.NotExpr
import velle.PathExpr
import velle.Printer
import velle.RefName
import velle.Seg
import velle.TextLit
import velle.Trigger
import velle.UnaryMinus
import velle.VType
import velle.statements

/*
 * An advisory about a refusal on one act that another path to the same state lacks. The advisory never changes the kind of any finding, and the checker reports the advisory only when the
 * witness search confirms the advisory with a concrete example.
 *
 * The motivating case is a refusal `never (ChangePrice where price < product.cost)` on an act, together with a rule `when ChangePrice { product.price = price }`. The refusal
 * keeps a price below the cost out of a Product through ChangePrice, but another act (ListProduct) may create a Product whose price is below its cost.
 *
 * A candidate is a refusal `never (A where P)` on an act A and a rule `when A` that writes `link.f = x`, where `link` is a field of A that names a record of the shape X and `x`
 * is a field of A. The rule copies the value of the act field into the record. The advisory translates P into a condition Q about a record of X: the field `x` of the act becomes
 * the field `f` of the record, and `link.g` becomes `g`. Several copies in one rule (`link.f = x` and `link.h = y`) are all followed. The checker gives up, and says nothing, when
 * - P reads an old value that the rule overwrites (`link.f` itself), because then the refusal is about a change and not about a state,
 * - P reads a field of the act that the rule does not copy into X, or any other form that the translation does not follow (a collection, `now`, `today`), or
 * - the rule also writes a field that Q reads in some other way than the copy.
 * The checker also skips the candidate when a constraint already forbids Q on X.
 *
 * Every other candidate goes to the witness search, which runs acts and rules from empty books with the independent evaluator. The advisory is reported only when the search
 * finds a settled transaction, started by something other than A, after which some X satisfies Q (and did not before). With no witness the checker says nothing, and the
 * candidate is listed in [UnrefusedResult.dropped].
 */

/** A refusal on [act] that another path to the same state lacks: a record of [shape] that meets [state] can come about without the act. */
data class UnrefusedPath(
    val act: String,
    val refusal: String,
    val shape: String,
    /** The condition about a record of [shape], in Velle syntax. */
    val state: String,
    /** The act of the witness whose transaction made the state, when the transaction started with an act. */
    val starter: String?,
    /** The rules of that transaction that wrote the record. */
    val through: List<String>,
    val witness: WitnessResult.Found,
) {
    val sentence: String
        get() {
            val by = through.takeIf { it.isNotEmpty() }?.let { " (through ${it.joinToString(", ")})" } ?: ""
            return "$act refuses `${refusal}`, but ${starter ?: "another path"} can lead to ${withArticle(shape)} for which `$state` holds$by."
        }

    val suggestion: String
        get() = "If no $shape should meet `$state`, state `never ($shape where $state)`."
}

/** What the search for unrefused paths ended with: the advisories, and the candidates that were dropped, each with the reason. */
data class UnrefusedResult(val advisories: List<UnrefusedPath>, val dropped: List<String>, val millis: Long)

internal class UnrefusedPaths(private val conditions: Conditions, private val search: WitnessSearch) {
    private val model = conditions.model
    private val resolver = ConditionResolver(model, readHeld = true)
    private val evaluator = Evaluator(conditions)
    private val tableau by lazy { Tableau(conditions, prohibitionUse = ProhibitionUse.ALL) }

    /** A translation that stopped: the reason is kept for nothing but the reader of the code. */
    private class GiveUp : RuntimeException(null, null, false, false)

    /** The names of a path as a list of segments, with a leading `this` dropped. */
    private fun segments(p: PathExpr): List<Seg> = if (p.root == "this") p.segs else listOf(Seg(p.root, false)) + p.segs

    /** The condition P over the act, written about a record of X. Throws [GiveUp] when the translation cannot follow P. */
    private inner class Translator(val link: String, val copied: Map<String, String>) {
        val reads = linkedSetOf<String>()
        var readsCopied = false

        fun path(p: PathExpr): Expr {
            val segs = segments(p)
            val first = segs.first().name
            if (first in copied) {
                readsCopied = true
                reads += copied.getValue(first)
                return PathExpr(copied.getValue(first), segs.drop(1))
            }
            if (first == link) {
                if (segs.size < 2) throw GiveUp()
                val field = segs[1].name
                // The refusal reads a value that the rule overwrites: it is about a change, not a state.
                if (field in copied.values) throw GiveUp()
                reads += field
                return PathExpr(field, segs.drop(2))
            }
            throw GiveUp()
        }

        fun expr(e: Expr): Expr = when (e) {
            is IntLit, is DecLit, is TextLit, is BoolLit, NoneLit, is DurationLit -> e
            is PathExpr -> path(e)
            is UnaryMinus -> UnaryMinus(expr(e.inner))
            is Binary -> Binary(e.op, expr(e.left), expr(e.right))
            is NotExpr -> NotExpr(expr(e.inner))
            is IfExpr -> IfExpr(expr(e.condition), expr(e.thenExpr), expr(e.elseExpr))
            is IsExpr -> if (e.kind == "held") throw GiveUp() else IsExpr(expr(e.subject), e.kind, e.refinement, e.toBe)
            is FunCall -> FunCall(e.name, e.args.map { expr(it) })
            is ListLit -> ListLit(e.items.map { expr(it) })
            else -> throw GiveUp()
        }
    }

    private fun excluded(shape: String, parts: List<Condition>): Boolean =
        try { tableau.canAllHold(shape, parts) is Verdict.Contradictory } catch (e: RuntimeException) { false }

    fun find(): UnrefusedResult {
        val started = System.nanoTime()
        val advisories = mutableListOf<UnrefusedPath>()
        val dropped = mutableListOf<String>()
        for (never in model.nevers) {
            if (never.fromActorClause || never.keyDeclaration != null || never.requirement != null) continue
            val target = never.target as? RefName ?: continue
            val act = target.name
            val refusal = target.where ?: continue
            if (act !in model.exposed && act !in model.transients) continue
            val members = model.membersOf(act)
            for (rule in model.rules.values) {
                val trigger = rule.condition as? RefName ?: continue
                if (trigger.name != act || trigger.where != null || rule.trigger != Trigger.ENTRY || rule.triggers.any { it != "commit" } || rule.by != null) continue
                val assignments = rule.body.statements().filterIsInstance<Assignment>()
                // The copies `link.f = x` at the top of the body, grouped by the link.
                val copies = rule.body.filterIsInstance<Assignment>().filter { it.filter == null }.mapNotNull { a ->
                    val segs = a.target.segs
                    val value = a.value as? PathExpr ?: return@mapNotNull null
                    val from = segments(value).singleOrNull()?.name ?: return@mapNotNull null
                    if (segs.size != 1 || members[from]?.stored != true || members[from]?.actor == true) return@mapNotNull null
                    Triple(a, a.target.root, segs.single().name to from)
                }
                for (link in copies.map { it.second }.distinct()) {
                    val shape = (members[link]?.type as? VType.Inst)?.shape ?: continue
                    if (shape !in model.shapes || members[link]?.stored != true) continue
                    val mine = copies.filter { it.second == link }
                    val copied = mine.associate { it.third.second to it.third.first }
                    val translator = Translator(link, copied)
                    val q = try { translator.expr(refusal) } catch (e: GiveUp) { continue }
                    if (!translator.readsCopied) continue
                    // The rule writes a field that Q reads, other than by the copy.
                    val copyAssignments = mine.map { it.first }.toSet()
                    if (assignments.any { a -> a !in copyAssignments && (a.target.segs.lastOrNull()?.name ?: a.target.root) in translator.reads }) continue
                    // The copy of a field that the record gets from a creation of the same rule is not followed either.
                    if (rule.body.statements().any { it is Creation && it.shape == shape && it.fields.any { f -> f.name in translator.reads } }) continue
                    val state = Printer.expr(q)
                    val condition = try {
                        conditions.expanded(resolver.resolve(RefName(shape, q)))
                    } catch (e: RuntimeException) { continue }
                    if (condition.unresolvedReasons().isNotEmpty()) continue
                    val label = "${act}: the refusal `${Printer.expr(refusal)}`, through ${rule.name}, against `$state` on $shape"
                    // A constraint already forbids the state.
                    if (excluded(shape, listOf(condition))) continue
                    advisories.addAll(confirm(act, Printer.expr(refusal), shape, state, condition, rule.name, label, dropped))
                }
            }
        }
        return UnrefusedResult(advisories, dropped, (System.nanoTime() - started) / 1_000_000)
    }

    private fun confirm(act: String, refusal: String, shape: String, state: String, condition: Condition, rule: String, label: String, dropped: MutableList<String>): List<UnrefusedPath> {
        fun holds(books: Example, id: Int): Boolean? = evaluator.holds(books, id, condition)
        var starter: String? = null
        var through: List<String> = emptyList()
        val target = WitnessTarget("a $shape that meets $state comes about in a transaction that $act did not start") { before, _, result ->
            val hit = result.broken.isEmpty() && result.failed.isEmpty() && result.firings.none { it.shape == act } &&
                result.state.records.any { r ->
                    r.shape == shape && holds(result.state, r.id) == true && (before.record(r.id) == null || holds(before, r.id) == false)
                }
            if (hit) {
                starter = result.firings.firstOrNull { it.shape in model.exposed || it.shape in model.transients }?.shape
                through = result.firings.map { it.rule }.distinct().filter { r ->
                    model.rules[r]?.body?.statements()?.any { (it is Creation && it.shape == shape) || it is Assignment } == true
                }
            }
            hit
        }
        val found = try {
            val guide = (try { tableau.canAllHold(shape, listOf(condition)) } catch (e: RuntimeException) { null })
                ?.let { v -> (v as? Verdict.Possible)?.sketch?.example ?: (v as? Verdict.NoClashFound)?.sketch?.example }
            val guided = if (guide == null) null else search.search(target, guide, false, null)
            if (guided is WitnessResult.Found) guided else search.search(target, null, false, null)
        } catch (e: RuntimeException) {
            WitnessResult.CannotSearch("the search stopped: ${e.message ?: e.javaClass.simpleName}", 0)
        }
        if (found is WitnessResult.Found) return listOf(UnrefusedPath(act, refusal, shape, state, starter, through, found))
        dropped += "$label (no witness: ${found.summary()})"
        return emptyList()
    }
}
