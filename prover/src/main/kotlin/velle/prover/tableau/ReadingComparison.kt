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
        for (r in conditions.refinements) visit(DeclarationKind.REFINEMENT, r.name, r.bases, r.condition, Printer.refExpr(r.decl.expr))
        for (r in conditions.rules) visit(DeclarationKind.RULE, r.name, r.bases, r.condition, Printer.refExpr(r.decl.condition))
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

    fun condition(c: Condition) {
        when (c) {
            is And -> c.parts.forEach { condition(it) }
            is Or -> c.parts.forEach { condition(it) }
            is Not -> condition(c.inner)
            is InRefinement -> test(c)
            is AtLeast -> collection(c.collection)
            is AtMost -> collection(c.collection)
            is Compare -> { value(c.left); value(c.right) }
            is Present -> value(c.value)
            is Defined -> value(c.record)
            is DerivedHolds -> value(c.field)
            else -> {}
        }
    }

    private fun value(v: Value) {
        when (v) {
            is Count -> collection(v.collection)
            is Sum -> collection(v.collection)
            is Arithmetic -> { value(v.left); value(v.right) }
            is Call -> v.args.forEach { value(it) }
            is Field -> value(v.of)
            is DerivedValue -> value(v.field)
            else -> {}
        }
    }

    private fun collection(c: Collection) {
        shapes.add(c.elementShape)
        try {
            c.where?.let { condition(it) }
        } finally {
            shapes.removeLast()
        }
    }

    private fun test(c: InRefinement) {
        val path = optionalPrefix(c.record) ?: return
        val root = rootOf(c.record)
        if (shapes.isEmpty() && root is RecordValue && root.record is Subject) {
            outside.add(path)
        } else {
            inside.add(elementText(c.record)?.let { "$it is ${c.name}" } ?: ConditionPrinter.inline(c))
        }
    }

    /** The record's text, with each element reference named by the shape of the element that the reference points at. */
    private fun elementText(v: Value): String? = when (v) {
        is Field -> elementText(v.of)?.let { "$it.${v.name}" }
        is RecordValue -> when (val r = v.record) {
            is Subject -> "this"
            is velle.prover.conditions.Element -> "a ${shapes.getOrNull(shapes.size - 1 - r.up) ?: r.shape} in the collection"
            else -> null
        }
        else -> null
    }

    private fun rootOf(v: Value): Value = if (v is Field) rootOf(v.of) else v

    /** The shortest prefix of the path [v] that ends at an optional record field, or null when the path has none. */
    private fun optionalPrefix(v: Value): Field? {
        val fields = generateSequence(v as? Field) { it.of as? Field }.toList().reversed()
        return fields.firstOrNull { isOptionalRecord(it) }
    }
}
