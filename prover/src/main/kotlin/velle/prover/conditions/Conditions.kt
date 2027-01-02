package velle.prover.conditions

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
 * A constraint: [condition] describes the forbidden configuration, that is, the records that break the constraint.
 * For `never (X where c)`, the forbidden configuration is `X where c`. For `X requires c`, the forbidden
 * configuration is `X where not c`, and a role gate such as `shape A as act by Administrator` is the requirement
 * `A requires actor to be Administrator`, so that the gate gets the same treatment.
 */
data class ResolvedConstraint(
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

    val constraints: List<ResolvedConstraint> = model.nevers.map { decl ->
        ResolvedConstraint(
            keyword = decl.keyword,
            written = Printer.constraint(decl),
            bases = resolver.basesOf(decl.target),
            condition = resolver.resolve(forbidden(decl)),
            decl = decl,
        )
    }

    /**
     * The forbidden configuration of a constraint. A `never` states the configuration itself. For a requirement,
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

    /** One derived property as read on one shape or refinement: the [shape] and the property's [name]. */
    private data class DerivedProperty(val shape: String, val name: String)

    /** The resolved expression of each derived property of the spec, kept under the property as read on its shape. */
    private class ResolvedDerivedProperties {
        private val resolvedByProperty = LinkedHashMap<DerivedProperty, ResolvedDerived>()

        /** The resolved expression kept for [property], or null when there is none. */
        fun resolvedOf(property: DerivedProperty): ResolvedDerived? = resolvedByProperty[property]

        /** Keeps [resolved] for [property]. */
        fun keep(property: DerivedProperty, resolved: ResolvedDerived) {
            resolvedByProperty[property] = resolved
        }
    }

    private val resolvedDerivedProperties = ResolvedDerivedProperties().apply {
        for (shape in model.shapes.keys + model.refinements.keys) {
            for (info in model.membersOf(shape).values) {
                val prop = info.derived ?: continue
                val boolean = info.type == velle.VType.Bool || (info.type as? velle.VType.Optional)?.inner == velle.VType.Bool
                keep(DerivedProperty(shape, info.name), resolver.resolveDerived(shape, info.name, prop.expr, boolean))
            }
        }
    }

    /** The resolved expression of the derived property [name] as read on [shape], or null when there is none. */
    fun derived(shape: String, name: String): ResolvedDerived? = resolvedDerivedProperties.resolvedOf(DerivedProperty(shape, name))

    /** Every top-level condition of the spec. */
    val all: List<Condition> get() = refinements.map { it.condition } + rules.map { it.condition } + constraints.map { it.condition }

    private val expansion = Expansion(this)
    /** Each condition expanded so far, kept with its expansion. */
    private class ExpandedConditions {
        private val expansionByCondition = HashMap<Condition, Condition>()

        /** The expansion kept for [condition], or the one [expanding] gives, which is then kept for the condition. */
        fun expansionOf(condition: Condition, expanding: () -> Condition): Condition = expansionByCondition.getOrPut(condition, expanding)
    }

    private val expandedConditions = ExpandedConditions()

    /** The condition with every refinement name and derived property replaced by its re-anchored definition. */
    fun expanded(condition: Condition): Condition = expandedConditions.expansionOf(condition) { expansion.expand(condition) }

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

private fun collect(condition: Condition, out: MutableList<String>) {
    when (condition) {
        Always, Never -> {}
        is And -> condition.parts.forEach { collect(it, out) }
        is Or -> condition.parts.forEach { collect(it, out) }
        is Not -> collect(condition.inner, out)
        is Compare -> { collect(condition.left, out); collect(condition.right, out) }
        is Present -> collect(condition.value, out)
        is InRefinement -> collect(condition.record, out)
        is AtLeast -> collect(condition.collection, out)
        is AtMost -> collect(condition.collection, out)
        is UnresolvedCondition -> out.add(condition.why)
        is Defined -> { collect(condition.record, out); collect(condition.definition, out) }
        is DerivedHolds -> { collect(condition.field, out); collect(condition.definition, out) }
    }
}

/** Every unresolved condition, value, and source that appears anywhere inside this value. */
fun Value.unresolvedReasons(): List<String> = buildList { collect(this@unresolvedReasons, this) }

private fun collect(value: Value, out: MutableList<String>) {
    when (value) {
        is Field -> collect(value.of, out)
        is Count -> collect(value.collection, out)
        is Sum -> collect(value.collection, out)
        is Arithmetic -> { collect(value.left, out); collect(value.right, out) }
        is Call -> value.args.forEach { collect(it, out) }
        is UnresolvedValue -> out.add(value.why)
        is DerivedValue -> { collect(value.field, out); collect(value.definition, out) }
        is Latest -> collect(value.collection, out)
        is Conditional -> { collect(value.condition, out); collect(value.then, out); collect(value.otherwise, out) }
        is RecordValue, is Literal, Now, Today -> {}
    }
}

private fun collect(collection: Collection, out: MutableList<String>) {
    when (val source = collection.source) {
        is Related -> collect(source.from, out)
        is UnresolvedSource -> out.add(source.why)
        is AllOf -> {}
    }
    collection.where?.let { collect(it, out) }
}
