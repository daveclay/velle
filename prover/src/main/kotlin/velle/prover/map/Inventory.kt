package velle.prover.map

import velle.prover.conditions.Arithmetic
import velle.prover.conditions.AtLeast
import velle.prover.conditions.AtMost
import velle.prover.conditions.Call
import velle.prover.conditions.Collection
import velle.prover.conditions.Compare
import velle.prover.conditions.CompareOp
import velle.prover.conditions.Condition
import velle.prover.conditions.Conditions
import velle.prover.conditions.Count
import velle.prover.conditions.DerivedValue
import velle.prover.conditions.Field
import velle.prover.conditions.InRefinement
import velle.prover.conditions.Literal
import velle.prover.conditions.Not
import velle.prover.conditions.Now
import velle.prover.conditions.Present
import velle.prover.conditions.RecordValue
import velle.prover.conditions.Rewriter
import velle.prover.conditions.Subject
import velle.prover.conditions.Sum
import velle.prover.conditions.Today
import velle.prover.conditions.UnresolvedCondition
import velle.prover.conditions.UnresolvedValue
import velle.prover.conditions.Value
import velle.prover.conditions.mayBeAbsent
import velle.prover.tableau.Blocker
import velle.prover.tableau.LimitationKind
import velle.prover.tableau.Linearizer
import velle.prover.tableau.Tableau
import velle.prover.tableau.Verdict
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
    /** Each open question with a category that blocks it and the sentences of the conditions in that category; a question blocked by several categories is listed once for each. */
    val blocked: List<BlockedQuestion>,
) {
    /** The categories that block an open question of the pair, in the order first found. */
    val categories: Set<Blocking> get() = blocked.map { question -> question.category }.toCollection(linkedSetOf())

    /** The open questions that [category] blocks. */
    fun questionsBlockedBy(category: Blocking): List<BlockedQuestion> = blocked.filter { question -> question.category == category }
}

/** An open question of a pair (which of the four it is), a category that blocks it, and the sentences of the conditions in the category that block it. */
data class BlockedQuestion(val category: Blocking, val question: String, val facts: List<String>, val details: Set<String> = emptySet())

/** A category together with a short phrase that says what kind of condition in the category it is. */
private data class Tag(val category: Blocking, val detail: String)

/** One of the four questions of a pair: its [label] in words, the [answer] the map gave, and the [parts] that the question asks can all hold. */
private data class PairQuestion(val label: String, val answer: Answer, val parts: List<Condition>)

/** One condition that blocks a question: the [text] of the condition, and the [detail] that says what kind of condition it is. */
private data class BlockingCondition(val text: String, val detail: String)

/** One kind of condition, by its [detail], that blocks an open question of [pair]. */
private data class KindInPair(val detail: String, val pair: BlockedPair)

/**
 * Lists, for every pair of refinements that the map leaves "not settled", what blocks the open questions of the pair.
 * Each open question is asked again, and each condition that the tableau did not reason about exactly is sorted into one
 * of the categories of [Blocking].
 */
object Inventory {

    fun build(conditions: Conditions, spec: String, tableau: Tableau, map: SpecMap): List<BlockedPair> {
        val out = mutableListOf<BlockedPair>()
        for (base in map.bases) for (pair in base.pairs.filter { it.relationship == Relationship.NOT_SETTLED }) {
            out += blockedPair(conditions, spec, tableau, base, pair)
        }
        return out
    }

    /** What blocks the open questions of one [pair] that is not settled. */
    private fun blockedPair(conditions: Conditions, spec: String, tableau: Tableau, base: BaseMap, pair: PairResult): BlockedPair {
        val subject = RecordValue(Subject(base.base))
        fun inside(name: String) = conditions.expanded(InRefinement(subject, name))
        fun outside(name: String) = conditions.expanded(Not(InRefinement(subject, name)))
        val questions = listOf(
            PairQuestion("${pair.refinementA} and ${pair.refinementB} together", pair.both, listOf(inside(pair.refinementA), inside(pair.refinementB))),
            PairQuestion("${pair.refinementA} outside ${pair.refinementB}", pair.aNotB, listOf(inside(pair.refinementA), outside(pair.refinementB))),
            PairQuestion("${pair.refinementB} outside ${pair.refinementA}", pair.bNotA, listOf(inside(pair.refinementB), outside(pair.refinementA))),
            PairQuestion("outside both", pair.neither, listOf(outside(pair.refinementA), outside(pair.refinementB))),
        )
        val blocked = mutableListOf<BlockedQuestion>()
        for ((label, answer, parts) in questions) {
            if (answer.fact != Fact.NOT_SETTLED) continue
            val factsByCategory = sortedFacts(tableau.canAllHold(base.base, parts))
            for ((category, facts) in factsByCategory) {
                blocked += BlockedQuestion(category, label, facts.map { fact -> fact.text }.distinct(), facts.map { fact -> fact.detail }.toSet())
            }
        }
        return BlockedPair(spec, base.base, pair.refinementA, pair.refinementB, textOf(conditions, pair.refinementA), textOf(conditions, pair.refinementB), blocked)
    }

    private fun textOf(conditions: Conditions, name: String): String =
        conditions.refinement(name)?.decl?.let { Printer.print(it) }?.replace(Regex("\\s+"), " ")?.trim() ?: name

    /** For each category that blocks the verdict, the sentences of the conditions in the category, each with the kind of condition. */
    private fun sortedFacts(verdict: Verdict): Map<Blocking, List<BlockingCondition>> {
        val out = linkedMapOf<Blocking, MutableList<BlockingCondition>>()
        fun add(tag: Tag, text: String) { out.getOrPut(tag.category) { mutableListOf() } += BlockingCondition(text, tag.detail) }
        when (verdict) {
            is Verdict.NoClashFound -> {
                val collections = collectionsOf(verdict.branch)
                for (blocker in verdict.blockers) for (tag in tagsOf(blocker, collections)) add(tag, blocker.said)
                for (limitation in verdict.limitations) add(Tag(Blocking.OTHER, detailOf(limitation.kind)), limitation.said)
                if (out.isEmpty()) add(Tag(Blocking.OTHER, "no blocking condition was recorded"), "no blocking condition was recorded")
            }
            is Verdict.CouldNotTell -> add(Tag(Blocking.OTHER, "the search hit a limit"), "the tableau could not tell: ${verdict.why}")
            else -> {}
        }
        return out
    }

    /** The detail that the inventory shows for a limitation of the kind [kind]. */
    private fun detailOf(kind: LimitationKind): String = when (kind) {
        LimitationKind.NO_WHOLE_NUMBER_VALUES -> "no whole-number witness"
        LimitationKind.TOO_MANY_DISEQUALITIES -> "too many != comparisons"
        LimitationKind.NO_WHOLE_SECOND_VALUES, LimitationKind.NO_VALUES -> "no witness for the comparisons"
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
        val left = linearizer.lin(comparison.left)
        val right = linearizer.lin(comparison.right)
        val sides = listOf(comparison.left, comparison.right)
        if (left == null || right == null || left.kind != right.kind) {
            // The reasoning could not read the comparison at all.
            when {
                sides.any { isRecordOrText(it) } -> out += Tag(Blocking.RECORD_OR_TEXT_EQUALITY, "equality of records or texts")
                sides.any { mentions(it) { value -> value is Now || value is Today } } -> out += Tag(Blocking.NOW_AND_TODAY, "a comparison with now or today that cannot be read")
                sides.any { mentions(it) { value -> value is Call || value is UnresolvedValue } } -> out += Tag(Blocking.OTHER, "a function call or an unresolved value")
                sides.any { it is Literal && it.kind == "text" } && sides.any { it is Field } -> out += Tag(Blocking.OTHER, "a time of day compared with a text literal")
                left != null && right != null -> out += Tag(Blocking.OTHER, "values of different kinds")
                else -> out += Tag(Blocking.OTHER, "a value that the reasoning cannot read")
            }
            return out.toList()
        }
        val atoms = (left.atoms + right.atoms).map { it.value }
        val aggregates = atoms.filter { it is Sum || it is Count }
        if (aggregates.isNotEmpty()) {
            val related = aggregates.any { aggregate ->
                val aggregated = (aggregate as? Sum)?.collection ?: (aggregate as Count).collection
                branchCollections.any { it != aggregated && sameRecords(it, aggregated) }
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
    private fun sameRecords(first: Collection, second: Collection): Boolean = first.source == second.source && first.elementShape == second.elementShape

    private fun isRecordOrText(value: Value): Boolean = when (value) {
        is RecordValue -> true
        is Field -> {
            val type = if (value.type is VType.Optional) (value.type as VType.Optional).inner else value.type
            type is VType.Text || type.instanceShape() != null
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
            val kinds = pairs.flatMap { pair -> pair.questionsBlockedBy(category).flatMap { it.details }.distinct().map { detail -> KindInPair(detail, pair) } }.groupBy({ kindInPair -> kindInPair.detail }, { kindInPair -> kindInPair.pair })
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
            for (pair in chosen) appendExample(pair, category)
            appendLine()
        }
        appendLine("## Pairs and their categories")
        appendLine()
        appendLine("| spec | pair | categories |")
        appendLine("|---|---|---|")
        for (pair in pairs) appendLine("| ${pair.spec} | ${pair.refinementA} / ${pair.refinementB} | ${pair.categories.map { it.letter }.sorted().joinToString(", ")} |")
    }

    /** One example pair of [category]: the pair, the texts of its refinements, and up to two of its open questions that [category] blocks. */
    private fun StringBuilder.appendExample(pair: BlockedPair, category: Blocking) {
        appendLine("- Spec `${pair.spec}`, base shape `${pair.base}`, pair `${pair.refinementA}` and `${pair.refinementB}`.")
        appendLine("  - ${pair.aText}")
        appendLine("  - ${pair.bText}")
        for (question in pair.questionsBlockedBy(category).take(2)) {
            appendLine("  - Open question \"${question.question}\" is blocked by: ${question.facts.take(3).joinToString("; ") { shorten(it) }}")
        }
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
