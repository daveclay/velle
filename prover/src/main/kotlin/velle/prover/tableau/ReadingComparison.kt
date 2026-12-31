package velle.prover.tableau

import velle.prover.conditions.And
import velle.prover.conditions.AtLeast
import velle.prover.conditions.AtMost
import velle.prover.conditions.Arithmetic
import velle.prover.conditions.Call
import velle.prover.conditions.Collection
import velle.prover.conditions.Compare
import velle.prover.conditions.Condition
import velle.prover.conditions.ConditionPrinter
import velle.prover.conditions.Conditions
import velle.prover.conditions.Count
import velle.prover.conditions.Defined
import velle.prover.conditions.DerivedHolds
import velle.prover.conditions.DerivedValue
import velle.prover.conditions.Field
import velle.prover.conditions.InRefinement
import velle.prover.conditions.Not
import velle.prover.conditions.Or
import velle.prover.conditions.Present
import velle.prover.conditions.RecordValue
import velle.prover.conditions.Subject
import velle.prover.conditions.Sum
import velle.prover.conditions.Value
import velle.Printer

/** What a declaration is, so that a report can say "refinement" or "rule". */
enum class DeclarationKind(val word: String) { REFINEMENT("refinement"), RULE("rule") }

/**
 * One membership test on an optional path, checked under both readings.
 *
 * [optionalPath] is the shortest prefix of the record's path that goes through an optional record field.
 * [reading1] and [reading2] answer the question "can a record of the base shape, with the optional path
 * absent, meet the condition?".
 */
data class ReadingFinding(
    val spec: String,
    val kind: DeclarationKind,
    val name: String,
    val base: String,
    val written: String,
    val optionalPath: String,
    val reading1: Verdict,
    val reading2: Verdict,
) {
    /** Whether exactly one of the readings says that the condition cannot hold with the path absent. */
    val differs: Boolean get() = (reading1 is Verdict.Contradictory) != (reading2 is Verdict.Contradictory)
}

/** A membership test on an optional path that sits inside a collection, which version 1 does not check. */
data class UncheckedTest(
    val spec: String,
    val kind: DeclarationKind,
    val name: String,
    val test: String,
)

/** The outcome of comparing the two readings over one spec. */
data class ReadingComparisonResult(
    val spec: String,
    /** Refinements and rules that hold at least one membership test on an optional path, checked or not. */
    val declarationsWithTests: Int,
    val findings: List<ReadingFinding>,
    val unchecked: List<UncheckedTest>,
)

/**
 * Finds the places where the two readings of a membership test on an absent record give different answers.
 *
 * For each refinement and each rule that has exactly one base shape, the comparison looks at the resolved
 * condition as written, and collects every membership test whose record is reached from `this` through an
 * optional record field. For each such optional path, the comparison asks the tableau under each reading
 * whether a record with that path absent can meet the condition.
 */
object ReadingComparison {
    fun compare(conditions: Conditions, spec: String): ReadingComparisonResult {
        val one = Tableau(conditions, absentMembership = AbsentMembership.NOT_IN_ANY)
        val two = Tableau(conditions, absentMembership = AbsentMembership.FAILS_EITHER_WAY)
        val findings = mutableListOf<ReadingFinding>()
        val unchecked = mutableListOf<UncheckedTest>()
        var declarations = 0

        fun visit(kind: DeclarationKind, name: String, bases: Set<String>, condition: Condition, written: String) {
            val base = bases.singleOrNull() ?: return
            val tests = TestCollector().also { it.condition(condition) }
            val paths = tests.outside.distinct()
            val inside = tests.inside.distinct()
            if (paths.isEmpty() && inside.isEmpty()) return
            declarations++
            val expanded = conditions.expanded(condition)
            for (path in paths) {
                val parts = listOf(expanded, Not(Present(path)))
                findings += ReadingFinding(
                    spec, kind, name, base, written, ConditionPrinter.value(path),
                    one.canAllHold(base, parts), two.canAllHold(base, parts),
                )
            }
            for (test in inside) unchecked += UncheckedTest(spec, kind, name, test)
        }
        for (refinement in conditions.refinements) visit(DeclarationKind.REFINEMENT, refinement.name, refinement.bases, refinement.condition, Printer.refExpr(refinement.decl.expr))
        for (rule in conditions.rules) visit(DeclarationKind.RULE, rule.name, rule.bases, rule.condition, Printer.refExpr(rule.decl.condition))
        return ReadingComparisonResult(spec, declarations, findings, unchecked)
    }
}

/**
 * Walks a resolved condition and collects the membership tests whose record goes through an optional record field.
 * A test outside every collection, with a record path that starts at `this`, adds its optional path to [outside].
 * A test inside a collection adds a printed form to [inside].
 */
private class TestCollector {
    val outside = mutableListOf<Field>()
    val inside = mutableListOf<String>()

    /** The element shapes of the collections that enclose the place being read, innermost last. */
    private val shapes = ArrayList<String>()

    fun condition(condition: Condition) {
        when (condition) {
            is And -> condition.parts.forEach { condition(it) }
            is Or -> condition.parts.forEach { condition(it) }
            is Not -> condition(condition.inner)
            is InRefinement -> test(condition)
            is AtLeast -> collection(condition.collection)
            is AtMost -> collection(condition.collection)
            is Compare -> { value(condition.left); value(condition.right) }
            is Present -> value(condition.value)
            is Defined -> value(condition.record)
            is DerivedHolds -> value(condition.field)
            else -> {}
        }
    }

    private fun value(value: Value) {
        when (value) {
            is Count -> collection(value.collection)
            is Sum -> collection(value.collection)
            is Arithmetic -> { value(value.left); value(value.right) }
            is Call -> value.args.forEach { value(it) }
            is Field -> value(value.of)
            is DerivedValue -> value(value.field)
            else -> {}
        }
    }

    private fun collection(collection: Collection) {
        shapes.add(collection.elementShape)
        try {
            collection.where?.let { condition(it) }
        } finally {
            shapes.removeLast()
        }
    }

    private fun test(membership: InRefinement) {
        val path = optionalPrefix(membership.record) ?: return
        val root = rootOf(membership.record)
        if (shapes.isEmpty() && root is RecordValue && root.record is Subject) {
            outside.add(path)
        } else {
            inside.add(elementText(membership.record)?.let { "$it is ${membership.name}" } ?: ConditionPrinter.inline(membership))
        }
    }

    /** The record's text, with each element reference named by the shape of the element that the reference points at. */
    private fun elementText(value: Value): String? = when (value) {
        is Field -> elementText(value.of)?.let { "$it.${value.name}" }
        is RecordValue -> when (val record = value.record) {
            is Subject -> "this"
            is velle.prover.conditions.Element -> "a ${shapes.getOrNull(shapes.size - 1 - record.up) ?: record.shape} in the collection"
            else -> null
        }
        else -> null
    }

    private fun rootOf(value: Value): Value = if (value is Field) rootOf(value.of) else value

    /** The shortest prefix of the path [value] that ends at an optional record field, or null when the path has none. */
    private fun optionalPrefix(value: Value): Field? {
        val fields = generateSequence(value as? Field) { it.of as? Field }.toList().reversed()
        return fields.firstOrNull { isOptionalRecord(it) }
    }
}
