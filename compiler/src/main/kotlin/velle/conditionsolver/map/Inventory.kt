package velle.conditionsolver.map

import velle.conditionsolver.conditions.Arithmetic
import velle.conditionsolver.conditions.AtLeast
import velle.conditionsolver.conditions.AtMost
import velle.conditionsolver.conditions.Call
import velle.conditionsolver.conditions.Collection
import velle.conditionsolver.conditions.Compare
import velle.conditionsolver.conditions.CompareOp
import velle.conditionsolver.conditions.Condition
import velle.conditionsolver.conditions.Conditions
import velle.conditionsolver.conditions.Count
import velle.conditionsolver.conditions.DerivedValue
import velle.conditionsolver.conditions.Field
import velle.conditionsolver.conditions.InRefinement
import velle.conditionsolver.conditions.Literal
import velle.conditionsolver.conditions.Not
import velle.conditionsolver.conditions.Now
import velle.conditionsolver.conditions.Present
import velle.conditionsolver.conditions.RecordValue
import velle.conditionsolver.conditions.Rewriter
import velle.conditionsolver.conditions.Subject
import velle.conditionsolver.conditions.Sum
import velle.conditionsolver.conditions.Today
import velle.conditionsolver.conditions.UnresolvedCondition
import velle.conditionsolver.conditions.UnresolvedValue
import velle.conditionsolver.conditions.Value
import velle.conditionsolver.conditions.mayBeAbsent
import velle.conditionsolver.tableau.Blocker
import velle.conditionsolver.tableau.Linearizer
import velle.conditionsolver.tableau.Tableau
import velle.conditionsolver.tableau.Verdict
import velle.Printer
import velle.VType

/** What keeps a question from being settled. The letters match the categories of `reports/unsettled-inventory.md`. */
enum class Blocking(val letter: Char, val title: String) {
    FILTERED_COLLECTIONS('a', "two collections over the same records, related by filtering"),
    WITNESS('b', "a count or a sum that needs a witness to be shown possible"),
    RECORD_OR_TEXT_EQUALITY('c', "equality between records, or between texts"),
    NONLINEAR('d', "a product, a division, or a remainder"),
    NOW_AND_TODAY('e', "a comparison with `now` or `today` that the reasoning cannot read"),
    OTHER('f', "something else"),
}

/** One refinement pair that is not settled, the categories of what blocks the open questions, and the facts behind each category. */
data class BlockedPair(
    val spec: String,
    val base: String,
    val refinementA: String,
    val refinementB: String,
    val aText: String,
    val bText: String,
    /** For each category, the questions that the category blocks, each with the sentences of the conditions that block it. */
    val blocking: Map<Blocking, List<BlockedQuestion>>,
) {
    val categories: Set<Blocking> get() = blocking.keys
}

/** An open question of a pair (which of the four it is) and the sentences of the conditions in the category that block it. */
data class BlockedQuestion(val question: String, val facts: List<String>, val details: Set<String> = emptySet())

/** A category together with a short phrase that says what kind of condition in the category it is. */
private data class Tag(val category: Blocking, val detail: String)

/**
 * Lists, for every pair of refinements that the map leaves "not settled", what blocks the open questions of the pair.
 * Each open question is asked again, and each condition that the tableau did not reason about exactly is sorted into one
 * of the categories of [Blocking].
 */
object Inventory {

    fun build(conditions: Conditions, spec: String, tableau: Tableau, map: SpecMap): List<BlockedPair> {
        val out = mutableListOf<BlockedPair>()
        for (base in map.bases) for (pair in base.pairs.filter { it.relationship == Relationship.NOT_SETTLED }) {
            val subject = RecordValue(Subject(base.base))
            fun inside(name: String) = conditions.expanded(InRefinement(subject, name))
            fun outside(name: String) = conditions.expanded(Not(InRefinement(subject, name)))
            val questions = listOf(
                Triple("${pair.refinementA} and ${pair.refinementB} together", pair.both, listOf(inside(pair.refinementA), inside(pair.refinementB))),
                Triple("${pair.refinementA} outside ${pair.refinementB}", pair.aNotB, listOf(inside(pair.refinementA), outside(pair.refinementB))),
                Triple("${pair.refinementB} outside ${pair.refinementA}", pair.bNotA, listOf(inside(pair.refinementB), outside(pair.refinementA))),
                Triple("outside both", pair.neither, listOf(outside(pair.refinementA), outside(pair.refinementB))),
            )
            val blocking = linkedMapOf<Blocking, MutableList<BlockedQuestion>>()
            for ((label, answer, parts) in questions) {
                if (answer.fact != Fact.NOT_SETTLED) continue
                val factsByCategory = sortedFacts(tableau.canAllHold(base.base, parts))
                for ((category, categoryFacts) in factsByCategory) {
                    blocking.getOrPut(category) { mutableListOf() } += BlockedQuestion(label, categoryFacts.map { it.first }.distinct(), categoryFacts.map { it.second }.toSet())
                }
            }
            out += BlockedPair(spec, base.base, pair.refinementA, pair.refinementB, textOf(conditions, pair.refinementA), textOf(conditions, pair.refinementB), blocking)
        }
        return out
    }

    private fun textOf(conditions: Conditions, name: String): String =
        conditions.refinement(name)?.decl?.let { Printer.print(it) }?.replace(Regex("\\s+"), " ")?.trim() ?: name

    /** For each category that blocks the verdict, the sentences of the conditions in the category, each with the kind of condition. */
    private fun sortedFacts(verdict: Verdict): Map<Blocking, List<Pair<String, String>>> {
        val out = linkedMapOf<Blocking, MutableList<Pair<String, String>>>()
        fun add(tag: Tag, text: String) { out.getOrPut(tag.category) { mutableListOf() } += text to tag.detail }
        when (verdict) {
            is Verdict.NoClashFound -> {
                val collections = collectionsOf(verdict.branch)
                for (blocker in verdict.blockers) for (tag in tagsOf(blocker, collections)) add(tag, blocker.said)
                for (text in verdict.limitations) {
                    add(Tag(Blocking.OTHER, if ("whole-number" in text) "no whole-number witness" else if ("!=" in text) "too many != comparisons" else "no witness for the comparisons"), text)
                }
                if (out.isEmpty()) add(Tag(Blocking.OTHER, "no blocking condition was recorded"), "no blocking condition was recorded")
            }
            is Verdict.CouldNotTell -> add(Tag(Blocking.OTHER, "the search hit a limit"), "the tableau could not tell: ${verdict.why}")
            else -> {}
        }
        return out
    }

    // ── Sorting one condition ───────────────────────────────────────────────

    private fun tagsOf(blocker: Blocker, branchCollections: Set<Collection>): List<Tag> {
        val negated = blocker.condition is Not
        return when (val atom = (blocker.condition as? Not)?.inner ?: blocker.condition) {
            is Compare -> {
                val tags = compareTags(atom, branchCollections)
                // A comparison under `not` that the tableau does not reason about: the comparison adds no inequalities.
                if (negated && tags.all { it.category == Blocking.OTHER }) listOf(Tag(Blocking.OTHER, "a negated comparison on a value that may be absent")) else tags
            }
            is Present -> listOf(Tag(Blocking.OTHER, "presence of a value that is not a stored field"))
            is UnresolvedCondition -> listOf(Tag(Blocking.OTHER, "a part that the resolver could not read"))
            is InRefinement -> listOf(Tag(Blocking.OTHER, "a refinement whose definition the resolver could not read"))
            is AtLeast, is AtMost -> listOf(Tag(Blocking.OTHER, "a collection whose source the sketch cannot read"))
            else -> listOf(Tag(Blocking.OTHER, "another kind of condition"))
        }
    }

    private fun compareTags(comparison: Compare, branchCollections: Set<Collection>): List<Tag> {
        val out = linkedSetOf<Tag>()
        val linearizer = Linearizer()
        val leftLinear = linearizer.lin(comparison.left)
        val rightLinear = linearizer.lin(comparison.right)
        val sides = listOf(comparison.left, comparison.right)
        if (leftLinear == null || rightLinear == null || leftLinear.kind != rightLinear.kind) {
            // The reasoning could not read the comparison at all.
            when {
                sides.any { isRecordOrText(it) } -> out += Tag(Blocking.RECORD_OR_TEXT_EQUALITY, "equality of records or texts")
                sides.any { mentions(it) { value -> value is Now || value is Today } } -> out += Tag(Blocking.NOW_AND_TODAY, "a comparison with now or today that cannot be read")
                sides.any { mentions(it) { value -> value is Call || value is UnresolvedValue } } -> out += Tag(Blocking.OTHER, "a function call or an unresolved value")
                sides.any { it is Literal && it.kind == "text" } && sides.any { it is Field } -> out += Tag(Blocking.OTHER, "a time of day compared with a text literal")
                leftLinear != null && rightLinear != null -> out += Tag(Blocking.OTHER, "values of different kinds")
                else -> out += Tag(Blocking.OTHER, "a value that the reasoning cannot read")
            }
            return out.toList()
        }
        val atoms = (leftLinear.atoms + rightLinear.atoms).map { it.value }
        val aggregates = atoms.filter { it is Sum || it is Count }
        if (aggregates.isNotEmpty()) {
            val related = aggregates.any { aggregate ->
                val mine = (aggregate as? Sum)?.collection ?: (aggregate as Count).collection
                branchCollections.any { it != mine && sameRecords(it, mine) }
            }
            out += if (related) Tag(Blocking.FILTERED_COLLECTIONS, "a count or sum next to another collection of the same records")
            else Tag(Blocking.WITNESS, if (aggregates.any { it is Sum }) "a sum" else "a count")
        }
        if (atoms.any { it is Arithmetic }) out += Tag(Blocking.NONLINEAR, "a product, division, or remainder")
        if (atoms.any { it is DerivedValue || (it is Field && it.derived) }) {
            val withClock = sides.any { mentions(it) { value -> value is Now || value is Today } }
            out += Tag(
                Blocking.OTHER,
                if (withClock) "a derived value that cannot be read (a conditional value), compared with now or today"
                else "a derived value that cannot be read (for example a conditional value)",
            )
        }
        if (out.isEmpty()) {
            // Every atom is exact, yet the comparison is not: an equality between values that might both be absent.
            out += Tag(Blocking.OTHER, if (comparison.op == CompareOp.EQ || comparison.op == CompareOp.NE) "an equality between values that may both be absent" else "a comparison that is exact in every part but is not reasoned about exactly")
        }
        return out.toList()
    }

    /** Whether the two collections hold records of one shape that are related to the same record in the same way. */
    private fun sameRecords(firstCollection: Collection, secondCollection: Collection): Boolean =
        firstCollection.source == secondCollection.source && firstCollection.elementShape == secondCollection.elementShape

    private fun isRecordOrText(value: Value): Boolean = when (value) {
        is RecordValue -> true
        is Field -> {
            val fieldType = if (value.type is VType.Optional) (value.type as VType.Optional).inner else value.type
            fieldType is VType.Text || fieldType.instanceShape() != null
        }
        is DerivedValue -> isRecordOrText(value.field)
        else -> false
    }

    private fun mentions(value: Value, test: (Value) -> Boolean): Boolean = test(value) || when (value) {
        is Field -> mentions(value.of, test)
        is DerivedValue -> mentions(value.definition, test)
        is Arithmetic -> mentions(value.left, test) || mentions(value.right, test)
        is Call -> value.args.any { mentions(it, test) }
        else -> false
    }

    /** Every collection that the conditions of a branch read, through a count, a sum, or a limit on the collection. */
    private fun collectionsOf(conditions: List<Condition>): Set<Collection> {
        val found = linkedSetOf<Collection>()
        val reader = object : Rewriter() {
            override fun condition(condition: Condition): Condition {
                if (condition is AtLeast) found += condition.collection
                if (condition is AtMost) found += condition.collection
                return super.condition(condition)
            }

            override fun value(value: Value): Value {
                if (value is Count) found += value.collection
                if (value is Sum) found += value.collection
                return super.value(value)
            }
        }
        conditions.forEach { reader.condition(it) }
        return found
    }

    // ── The report ──────────────────────────────────────────────────────────

    fun markdown(pairs: List<BlockedPair>, specs: List<String>): String = buildString {
        val notSettled = pairs.size
        appendLine("# What blocks the pairs that are still not settled")
        appendLine()
        appendLine(
            "Each of the $notSettled refinement pairs that the map leaves \"not settled\" under the setting `all` was examined again. " +
                "Every open question of the pair (together, A outside B, B outside A, outside both) was asked, and each condition that the " +
                "tableau did not reason about exactly was sorted into one category. A pair can be blocked by more than one category, " +
                "so the counts in a row can add up to more than the number of pairs.",
        )
        appendLine()
        for (category in Blocking.entries) appendLine("- ${category.letter}: ${category.title}.")
        appendLine()
        appendLine("The column \"only\" counts the pairs for which the category is the only blocker, which are the pairs that a step on that category alone could settle, as far as the open questions go.")
        appendLine()
        appendLine("## Counts per spec")
        appendLine()
        appendLine("| spec | not settled | " + Blocking.entries.joinToString(" | ") { it.letter.toString() } + " | " + Blocking.entries.joinToString(" | ") { "only ${it.letter}" } + " |")
        appendLine("|---|---|" + "---|".repeat(Blocking.entries.size * 2))
        val bySpec = pairs.groupBy { it.spec }
        for (spec in specs) {
            val rows = bySpec[spec].orEmpty()
            if (rows.isEmpty()) continue
            appendLine("| $spec | ${rows.size} | " + counts(rows) + " |")
        }
        appendLine("| total | $notSettled | " + counts(pairs) + " |")
        appendLine()
        appendLine("## Kinds of condition inside each category")
        appendLine()
        appendLine("Each number counts the pairs that have at least one open question blocked by a condition of that kind.")
        appendLine()
        appendLine("| category | kind of condition | pairs |")
        appendLine("|---|---|---|")
        for (category in Blocking.entries) {
            val kinds = pairs.flatMap { blockedPair -> blockedPair.blocking[category].orEmpty().flatMap { it.details }.distinct().map { it to blockedPair } }.groupBy({ it.first }, { it.second })
            for ((kind, rows) in kinds.entries.sortedByDescending { it.value.size }) appendLine("| ${category.letter} | $kind | ${rows.size} |")
        }
        appendLine()
        appendLine("## Two examples per category")
        appendLine()
        for (category in Blocking.entries) {
            appendLine("### ${category.letter}: ${category.title}")
            appendLine()
            val chosen = examples(pairs, category)
            if (chosen.isEmpty()) appendLine("No pair is blocked by this category.\n")
            for (blockedPair in chosen) {
                appendLine("- Spec `${blockedPair.spec}`, base shape `${blockedPair.base}`, pair `${blockedPair.refinementA}` and `${blockedPair.refinementB}`.")
                appendLine("  - ${blockedPair.aText}")
                appendLine("  - ${blockedPair.bText}")
                for (blockedQuestion in blockedPair.blocking.getValue(category).take(2)) {
                    appendLine("  - Open question \"${blockedQuestion.question}\" is blocked by: ${blockedQuestion.facts.take(3).joinToString("; ") { shorten(it) }}")
                }
            }
            appendLine()
        }
        appendLine("## Pairs and their categories")
        appendLine()
        appendLine("| spec | pair | categories |")
        appendLine("|---|---|---|")
        for (blockedPair in pairs) appendLine("| ${blockedPair.spec} | ${blockedPair.refinementA} / ${blockedPair.refinementB} | ${blockedPair.categories.map { it.letter }.sorted().joinToString(", ")} |")
    }

    private fun counts(rows: List<BlockedPair>): String =
        Blocking.entries.joinToString(" | ") { category -> rows.count { category in it.categories }.toString() } + " | " +
            Blocking.entries.joinToString(" | ") { category -> rows.count { it.categories == setOf(category) }.toString() }

    /** Two pairs that [category] blocks, taken from different specs when possible and with the shortest texts first. */
    private fun examples(pairs: List<BlockedPair>, category: Blocking): List<BlockedPair> {
        val candidates = pairs.filter { category in it.categories }.sortedBy { it.aText.length + it.bText.length }
        val first = candidates.firstOrNull() ?: return emptyList()
        val second = candidates.firstOrNull { it.spec != first.spec } ?: candidates.getOrNull(1)
        return listOfNotNull(first, second)
    }

    private fun shorten(text: String): String {
        val flat = text.replace(Regex("\\s+"), " ").trim()
        return if (flat.length <= 420) flat else flat.take(417).trimEnd() + "..."
    }
}
