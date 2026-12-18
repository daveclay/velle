package conditionsolver.conditions

import velle.Model
import velle.NeverDecl
import velle.NotExpr
import velle.Printer
import velle.RefExpr
import velle.RefName
import velle.RefinementDecl
import velle.RuleDecl

data class ResolvedRefinement(
    val name: String,
    val bases: Set<String>,
    val condition: Condition,
    val decl: RefinementDecl,
)

data class ResolvedRule(
    val name: String,
    val bases: Set<String>,
    val condition: Condition,
    val decl: RuleDecl,
)

/**
 * A prohibition: [condition] describes the forbidden configuration, that is, the records that break the prohibition.
 * For `never (X where c)`, the forbidden configuration is `X where c`. For `X requires c`, the forbidden
 * configuration is `X where not c`, and a role gate such as `act A by Administrator` is the requirement
 * `A requires actor to be Administrator`, so that the gate gets the same treatment.
 */
data class ResolvedProhibition(
    val keyword: String,
    val written: String,
    val bases: Set<String>,
    val condition: Condition,
    val decl: NeverDecl,
)

/**
 * Every condition of a spec, resolved. With [readHeld] set, `x is held` is read as the existence of a record that points at `x` through a required link;
 * otherwise `is held` stays unresolved, as it has been for the map. The definition of a refinement stays under its own name in
 * [refinements], so a later layer can expand an [InRefinement] by looking the name up here.
 */
class Conditions(val model: Model, readHeld: Boolean = false) {
    private val resolver = ConditionResolver(model, readHeld)

    val refinements: List<ResolvedRefinement> = model.refinements.values.map { decl ->
        ResolvedRefinement(decl.name, resolver.basesOf(decl.expr), resolver.resolve(decl.expr), decl)
    }

    val rules: List<ResolvedRule> = model.rules.values.map { decl ->
        ResolvedRule(decl.name, resolver.basesOf(decl.condition), resolver.resolve(decl.condition), decl)
    }

    val prohibitions: List<ResolvedProhibition> = model.nevers.map { decl ->
        ResolvedProhibition(
            keyword = decl.keyword,
            written = Printer.prohibition(decl),
            bases = resolver.basesOf(decl.target),
            condition = resolver.resolve(forbidden(decl)),
            decl = decl,
        )
    }

    /**
     * The forbidden configuration of a prohibition. A `never` states the configuration itself. For a requirement,
     * the configuration is the subject with the whole predicate negated by the resolver, which knows that a
     * comparison with an absent value fails both ways. The parser's own complement of the predicate turns
     * `a < b` into `a >= b`, which is not the opposite when `a` or `b` may be absent: with `a` absent, the
     * requirement `a < b` is broken, yet `a >= b` is also false, so the parser's form would miss the broken record.
     */
    private fun forbidden(decl: NeverDecl): RefExpr {
        val requirement = decl.requirement ?: return decl.target
        return RefName(requirement.subject, NotExpr(requirement.predicate))
    }

    /** A derived property's resolved expression: [value] for most properties, [condition] for a boolean one. */
    data class ResolvedDerived(val shape: String, val name: String, val value: Value?, val condition: Condition?)

    private val derivedByKey: Map<Pair<String, String>, ResolvedDerived> = buildMap {
        for (shape in model.shapes.keys + model.refinements.keys) {
            for (info in model.membersOf(shape).values) {
                val prop = info.derived ?: continue
                val boolean = info.type == velle.VType.Bool || (info.type as? velle.VType.Optional)?.inner == velle.VType.Bool
                val (value, condition) = resolver.resolveDerived(shape, prop.expr, boolean)
                put(shape to info.name, ResolvedDerived(shape, info.name, value, condition))
            }
        }
    }

    /** The resolved expression of the derived property [name] as read on [shape], or null when there is none. */
    fun derived(shape: String, name: String): ResolvedDerived? = derivedByKey[shape to name]

    /** Every top-level condition of the spec. */
    val all: List<Condition> get() = refinements.map { it.condition } + rules.map { it.condition } + prohibitions.map { it.condition }

    private val expansion = Expansion(this)
    private val expandedCache = HashMap<Condition, Condition>()

    /** The condition with every refinement name and derived property replaced by its re-anchored definition. */
    fun expanded(condition: Condition): Condition = expandedCache.getOrPut(condition) { expansion.expand(condition) }

    /** The value that a rule body writes, resolved with the record that the rule is about as `this`, and expanded. */
    fun writtenValue(expr: velle.Expr, subjectShape: String, refinedAs: String? = null): Value =
        expansion.expandValue(resolver.resolveValueExpr(expr, subjectShape, refinedAs))

    /** The condition that a rule body reads, such as the test that a `for each` block runs no times, resolved with the record that the rule is about as `this`, and expanded. */
    fun writtenCondition(expr: velle.Expr, subjectShape: String): Condition =
        expansion.expand(resolver.resolveExpr(expr, subjectShape))

    /** The base shapes of the records that the condition [expr] holds, as for a rule. */
    fun basesOf(expr: RefExpr): Set<String> = resolver.basesOf(expr)

    /** The condition [expr], resolved as the condition of a rule is. The result is not expanded. */
    fun resolve(expr: RefExpr): Condition = resolver.resolve(expr)

    fun refinement(name: String): ResolvedRefinement? = refinements.firstOrNull { it.name == name }
}

/** Every unresolved condition, value, and source that appears anywhere inside this condition. */
fun Condition.unresolvedReasons(): List<String> = buildList { collect(this@unresolvedReasons, this) }

private fun collect(c: Condition, out: MutableList<String>) {
    when (c) {
        Always, Never -> {}
        is And -> c.parts.forEach { collect(it, out) }
        is Or -> c.parts.forEach { collect(it, out) }
        is Not -> collect(c.inner, out)
        is Compare -> { collect(c.left, out); collect(c.right, out) }
        is Present -> collect(c.value, out)
        is InRefinement -> collect(c.record, out)
        is AtLeast -> collect(c.collection, out)
        is AtMost -> collect(c.collection, out)
        is UnresolvedCondition -> out.add(c.why)
        is Defined -> { collect(c.record, out); collect(c.definition, out) }
        is DerivedHolds -> { collect(c.field, out); collect(c.definition, out) }
    }
}

/** Every unresolved condition, value, and source that appears anywhere inside this value. */
fun Value.unresolvedReasons(): List<String> = buildList { collect(this@unresolvedReasons, this) }

private fun collect(v: Value, out: MutableList<String>) {
    when (v) {
        is Field -> collect(v.of, out)
        is Count -> collect(v.collection, out)
        is Sum -> collect(v.collection, out)
        is Arithmetic -> { collect(v.left, out); collect(v.right, out) }
        is Call -> v.args.forEach { collect(it, out) }
        is UnresolvedValue -> out.add(v.why)
        is DerivedValue -> { collect(v.field, out); collect(v.definition, out) }
        is Latest -> collect(v.collection, out)
        is Conditional -> { collect(v.condition, out); collect(v.then, out); collect(v.otherwise, out) }
        is RecordValue, is Literal, Now, Today -> {}
    }
}

private fun collect(c: Collection, out: MutableList<String>) {
    when (val s = c.source) {
        is Related -> collect(s.from, out)
        is UnresolvedSource -> out.add(s.why)
        is AllOf -> {}
    }
    c.where?.let { collect(it, out) }
}
