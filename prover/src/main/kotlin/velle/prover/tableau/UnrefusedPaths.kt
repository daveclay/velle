package velle.prover.tableau

import velle.prover.conditions.Condition
import velle.prover.conditions.ConditionResolver
import velle.prover.conditions.Conditions
import velle.prover.conditions.unresolvedReasons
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
import velle.MemberInfo
import velle.NeverDecl
import velle.NoneLit
import velle.NotExpr
import velle.PathExpr
import velle.Printer
import velle.RefName
import velle.RuleDecl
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
    private val tableau by lazy { Tableau(conditions, moment = Moment.AtRest) }

    /** A translation that stopped: the reason is kept for nothing but the reader of the code. */
    private class GiveUp : RuntimeException(null, null, false, false)

    /** The names of a path as a list of segments, with a leading `this` dropped. */
    private fun segments(path: PathExpr): List<Seg> = if (path.root == "this") path.segs else listOf(Seg(path.root, false)) + path.segs

    /**
     * One copy `link.field = from` at the top of a rule's body: the [assignment], the [link] of the act that names the record written, the
     * [field] of that record that is written, and the field of the act, [from], whose value is copied.
     */
    private data class CopyThroughLink(val assignment: Assignment, val link: String, val field: String, val from: String)

    /** The condition P over the act, written about a record of X, for the [copies] through [link]. Throws [GiveUp] when the translation cannot follow P. */
    private inner class Translator(val link: String, val copies: List<CopyThroughLink>) {
        val reads = linkedSetOf<String>()
        var readsCopied = false

        fun path(path: PathExpr): Expr {
            val segs = segments(path)
            val first = segs.first().name
            val copiedInto = fieldCopiedFrom(first)
            if (copiedInto != null) {
                readsCopied = true
                reads += copiedInto
                return PathExpr(copiedInto, segs.drop(1))
            }
            if (first == link) {
                if (segs.size < 2) throw GiveUp()
                val field = segs[1].name
                // The refusal reads a value that the rule overwrites: it is about a change, not a state.
                if (copies.any { copy -> fieldCopiedFrom(copy.from) == field }) throw GiveUp()
                reads += field
                return PathExpr(field, segs.drop(2))
            }
            throw GiveUp()
        }

        /** The field of the record that the last copy from the act's field [actField] writes, or null when no copy reads that field. */
        private fun fieldCopiedFrom(actField: String): String? = copies.lastOrNull { copy -> copy.from == actField }?.field

        fun expr(expression: Expr): Expr = when (expression) {
            is IntLit, is DecLit, is TextLit, is BoolLit, NoneLit, is DurationLit -> expression
            is PathExpr -> path(expression)
            is UnaryMinus -> UnaryMinus(expr(expression.inner))
            is Binary -> Binary(expression.op, expr(expression.left), expr(expression.right))
            is NotExpr -> NotExpr(expr(expression.inner))
            is IfExpr -> IfExpr(expr(expression.condition), expr(expression.thenExpr), expr(expression.elseExpr))
            is IsExpr -> if (expression.kind == "held") throw GiveUp() else IsExpr(expr(expression.subject), expression.kind, expression.refinement, expression.toBe)
            is FunCall -> FunCall(expression.name, expression.args.map { expr(it) })
            is ListLit -> ListLit(expression.items.map { expr(it) })
            else -> throw GiveUp()
        }
    }

    private fun excluded(shape: String, parts: List<Condition>): Boolean =
        try { tableau.canAllHold(shape, parts) is Verdict.Contradictory } catch (exception: RuntimeException) { false }

    fun find(): UnrefusedResult {
        val started = System.nanoTime()
        val advisories = mutableListOf<UnrefusedPath>()
        val dropped = mutableListOf<String>()
        for (never in model.nevers) advisories.addAll(advisoriesFor(never, dropped))
        return UnrefusedResult(advisories, dropped, (System.nanoTime() - started) / 1_000_000)
    }

    /** The advisories about one refusal on an act, from every rule that the act sets off. */
    private fun advisoriesFor(never: NeverDecl, dropped: MutableList<String>): List<UnrefusedPath> {
        if (never.fromActorClause || never.keyDeclaration != null || never.requirement != null) return emptyList()
        val target = never.target as? RefName ?: return emptyList()
        val act = target.name
        val refusal = target.where ?: return emptyList()
        if (act !in model.exposed && act !in model.transients) return emptyList()
        val members = model.membersOf(act)
        val advisories = mutableListOf<UnrefusedPath>()
        for (rule in model.rules.values) advisories.addAll(advisoriesFor(act, refusal, members, rule, dropped))
        return advisories
    }

    /** The advisories about one refusal on [act] from one rule that the act sets off, one for each link of the act that the rule copies values through. */
    private fun advisoriesFor(act: String, refusal: Expr, members: Map<String, MemberInfo>, rule: RuleDecl, dropped: MutableList<String>): List<UnrefusedPath> {
        val trigger = rule.condition as? RefName ?: return emptyList()
        if (trigger.name != act || trigger.where != null || rule.trigger != Trigger.ENTRY || rule.triggers.any { it != "commit" } || rule.by != null) return emptyList()
        // The copies `link.f = x` at the top of the body, grouped by the link.
        val copies = rule.body.filterIsInstance<Assignment>().filter { it.filter == null }.mapNotNull { assignment ->
            val segs = assignment.target.segs
            val value = assignment.value as? PathExpr ?: return@mapNotNull null
            val from = segments(value).singleOrNull()?.name ?: return@mapNotNull null
            if (segs.size != 1 || members[from]?.stored != true || members[from]?.actor == true) return@mapNotNull null
            CopyThroughLink(assignment, assignment.target.root, segs.single().name, from)
        }
        val advisories = mutableListOf<UnrefusedPath>()
        for (link in copies.map { copy -> copy.link }.distinct()) {
            advisories.addAll(advisoriesThrough(link, act, refusal, members, rule, copies, dropped))
        }
        return advisories
    }

    /** The advisory about one refusal on [act] when [rule] copies values of the act into the record that [link] names, or nothing. */
    private fun advisoriesThrough(
        link: String,
        act: String,
        refusal: Expr,
        members: Map<String, MemberInfo>,
        rule: RuleDecl,
        copies: List<CopyThroughLink>,
        dropped: MutableList<String>,
    ): List<UnrefusedPath> {
        val shape = (members[link]?.type as? VType.Inst)?.shape ?: return emptyList()
        if (shape !in model.shapes || members[link]?.stored != true) return emptyList()
        val assignments = rule.body.statements().filterIsInstance<Assignment>()
        val mine = copies.filter { copy -> copy.link == link }
        val translator = Translator(link, mine)
        val translated = try { translator.expr(refusal) } catch (giveUp: GiveUp) { return emptyList() }
        if (!translator.readsCopied) return emptyList()
        // The rule writes a field that Q reads, other than by the copy.
        val copyAssignments = mine.map { copy -> copy.assignment }.toSet()
        if (assignments.any { assignment -> assignment !in copyAssignments && (assignment.target.segs.lastOrNull()?.name ?: assignment.target.root) in translator.reads }) {
            return emptyList()
        }
        // The copy of a field that the record gets from a creation of the same rule is not followed either.
        if (rule.body.statements().any { it is Creation && it.shape == shape && it.fields.any { field -> field.name in translator.reads } }) return emptyList()
        val state = Printer.expr(translated)
        val condition = try {
            conditions.expanded(resolver.resolve(RefName(shape, translated)))
        } catch (exception: RuntimeException) { return emptyList() }
        if (condition.unresolvedReasons().isNotEmpty()) return emptyList()
        val label = "${act}: the refusal `${Printer.expr(refusal)}`, through ${rule.name}, against `$state` on $shape"
        // A constraint already forbids the state.
        if (excluded(shape, listOf(condition))) return emptyList()
        return confirm(act, Printer.expr(refusal), shape, state, condition, rule.name, label, dropped)
    }

    /** The rules among [ruleNames] whose bodies create a record of [shape] or assign any field. */
    private fun rulesThatWrite(ruleNames: List<String>, shape: String): List<String> = ruleNames.filter { ruleName ->
        model.rules[ruleName]?.body?.statements()?.any { (it is Creation && it.shape == shape) || it is Assignment } == true
    }

    private fun confirm(act: String, refusal: String, shape: String, state: String, condition: Condition, rule: String, label: String, dropped: MutableList<String>): List<UnrefusedPath> {
        fun holds(books: Example, id: Int): Boolean? = evaluator.holds(books, id, condition)
        var starter: String? = null
        var through: List<String> = emptyList()
        val target = WitnessTarget("a $shape that meets $state comes about in a transaction that $act did not start") { before, _, result ->
            val hit = result.broken.isEmpty() && result.failed.isEmpty() && result.firings.none { it.shape == act } &&
                result.state.records.any { record ->
                    record.shape == shape && holds(result.state, record.id) == true && (before.record(record.id) == null || holds(before, record.id) == false)
                }
            if (hit) {
                starter = result.firings.firstOrNull { it.shape in model.exposed || it.shape in model.transients }?.shape
                through = rulesThatWrite(result.firings.map { it.rule }.distinct(), shape)
            }
            hit
        }
        val found = try {
            val guide = (try { tableau.canAllHold(shape, listOf(condition)) } catch (exception: RuntimeException) { null })
                ?.let { verdict -> (verdict as? Verdict.Possible)?.sketch?.example ?: (verdict as? Verdict.NoClashFound)?.sketch?.example }
            val guided = if (guide == null) null else search.search(target, guide, false, null)
            if (guided is WitnessResult.Found) guided else search.search(target, null, false, null)
        } catch (exception: RuntimeException) {
            WitnessResult.CannotSearch("the search stopped: ${exception.message ?: exception.javaClass.simpleName}", 0)
        }
        if (found is WitnessResult.Found) return listOf(UnrefusedPath(act, refusal, shape, state, starter, through, found))
        dropped += "$label (no witness: ${found.summary()})"
        return emptyList()
    }
}
