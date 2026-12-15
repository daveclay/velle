package velle.conditionsolver.tableau

import velle.conditionsolver.conditions.And
import velle.conditionsolver.conditions.AtLeast
import velle.conditionsolver.conditions.AtMost
import velle.conditionsolver.conditions.Arithmetic
import velle.conditionsolver.conditions.Call
import velle.conditionsolver.conditions.Collection
import velle.conditionsolver.conditions.Compare
import velle.conditionsolver.conditions.Condition
import velle.conditionsolver.conditions.ConditionPrinter
import velle.conditionsolver.conditions.Conditions
import velle.conditionsolver.conditions.Count
import velle.conditionsolver.conditions.Defined
import velle.conditionsolver.conditions.DerivedHolds
import velle.conditionsolver.conditions.DerivedValue
import velle.conditionsolver.conditions.Field
import velle.conditionsolver.conditions.InRefinement
import velle.conditionsolver.conditions.Not
import velle.conditionsolver.conditions.Or
import velle.conditionsolver.conditions.Present
import velle.conditionsolver.conditions.RecordValue
import velle.conditionsolver.conditions.Subject
import velle.conditionsolver.conditions.Sum
import velle.conditionsolver.conditions.Value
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
        val notInAnyTableau = Tableau(conditions, absentMembership = AbsentMembership.NOT_IN_ANY)
        val failsEitherWayTableau = Tableau(conditions, absentMembership = AbsentMembership.FAILS_EITHER_WAY)
        val findings = mutableListOf<ReadingFinding>()
        val unchecked = mutableListOf<UncheckedTest>()
        var declarations = 0

        fun visit(kind: DeclarationKind, name: String, bases: Set<String>, condition: Condition, written: String) {
            val base = bases.singleOrNull() ?: return
            val tests = TestCollector().also { it.readCondition(condition) }
            val paths = tests.outside.distinct()
            val inside = tests.inside.distinct()
            if (paths.isEmpty() && inside.isEmpty()) return
            declarations++
            val expanded = conditions.expanded(condition)
            for (path in paths) {
                val parts = listOf(expanded, Not(Present(path)))
                findings += ReadingFinding(
                    spec, kind, name, base, written, ConditionPrinter.value(path),
                    notInAnyTableau.canAllHold(base, parts), failsEitherWayTableau.canAllHold(base, parts),
                )
            }
            for (test in inside) unchecked += UncheckedTest(spec, kind, name, test)
        }
        for (refinement in conditions.refinements) {
            visit(DeclarationKind.REFINEMENT, refinement.name, refinement.bases, refinement.condition, Printer.refExpr(refinement.decl.expr))
        }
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

    fun readCondition(condition: Condition) {
        when (condition) {
            is And -> condition.parts.forEach { readCondition(it) }
            is Or -> condition.parts.forEach { readCondition(it) }
            is Not -> readCondition(condition.inner)
            is InRefinement -> readTest(condition)
            is AtLeast -> readCollection(condition.collection)
            is AtMost -> readCollection(condition.collection)
            is Compare -> { readValue(condition.left); readValue(condition.right) }
            is Present -> readValue(condition.value)
            is Defined -> readValue(condition.record)
            is DerivedHolds -> readValue(condition.field)
            else -> {}
        }
    }

    private fun readValue(value: Value) {
        when (value) {
            is Count -> readCollection(value.collection)
            is Sum -> readCollection(value.collection)
            is Arithmetic -> { readValue(value.left); readValue(value.right) }
            is Call -> value.args.forEach { readValue(it) }
            is Field -> readValue(value.of)
            is DerivedValue -> readValue(value.field)
            else -> {}
        }
    }

    private fun readCollection(collection: Collection) {
        shapes.add(collection.elementShape)
        try {
            collection.where?.let { readCondition(it) }
        } finally {
            shapes.removeLast()
        }
    }

    private fun readTest(test: InRefinement) {
        val path = optionalPrefix(test.record) ?: return
        val root = rootOf(test.record)
        if (shapes.isEmpty() && root is RecordValue && root.record is Subject) {
            outside.add(path)
        } else {
            inside.add(elementText(test.record)?.let { "$it is ${test.name}" } ?: ConditionPrinter.inline(test))
        }
    }

    /** The record's text, with each element reference named by the shape of the element that the reference points at. */
    private fun elementText(value: Value): String? = when (value) {
        is Field -> elementText(value.of)?.let { "$it.${value.name}" }
        is RecordValue -> when (val record = value.record) {
            is Subject -> "this"
            is velle.conditionsolver.conditions.Element -> "a ${shapes.getOrNull(shapes.size - 1 - record.up) ?: record.shape} in the collection"
            else -> null
        }
        else -> null
    }

    private fun rootOf(value: Value): Value = if (value is Field) rootOf(value.of) else value

    /** The shortest prefix of the path [path] that ends at an optional record field, or null when the path has none. */
    private fun optionalPrefix(path: Value): Field? {
        val fields = generateSequence(path as? Field) { it.of as? Field }.toList().reversed()
        return fields.firstOrNull { isOptionalRecord(it) }
    }
}
