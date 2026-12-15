package velle.conditionsolver.tableau

import velle.conditionsolver.conditions.Conditions
import java.math.BigDecimal
import java.util.PriorityQueue
import velle.Assignment
import velle.Creation
import velle.ForEach
import velle.Printer
import velle.StoredProp
import velle.VType

/*
 * A witness search. A finding of the checker rests on an example: books that meet the shapes and the prohibitions and nothing more. Nothing shows that
 * acts and rules can produce those books. The search looks for a witness: a sequence of transactions that starts from empty books and reaches a state from
 * which the start of the finding ends forbidden, with every step run by `TransactionRun` and the independent `Evaluator`, and never by the tableau.
 *
 * A step is one of three kinds:
 * - an act that arrives, with its fields and the parts that arrive with it, and the actor when the act names one (a record of the books, see `isMemberOfRefinement` and `Bootstrap`);
 * - a tick of a schedule, in which every rule that names the schedule fires for every current member of its condition, each firing as a transaction of its own;
 * - a seed, which puts a record of a shape that no act and no rule creates into the books (a record from outside Velle), or the first actor of a shape that only
 *   actors of the same shape can create.
 *
 * The rules of the world that the search follows:
 * - At the door, an act that a prohibition over requests refuses is turned away and changes nothing. `TransactionRun` does not check the door, so the search does.
 * - A transaction whose settled end breaks a constraint is rolled back and changes nothing. A seed must meet every constraint, or the seed is not allowed.
 * - A firing behind `after commit` runs as a transaction of its own, after the first transaction is saved. The firing re-checks its condition on the saved state.
 * - A transaction that the run cannot run, or cuts short, ends the branch as unknown. The search never guesses what such a transaction would have done.
 * - The clock never goes backward. A tick may move the clock forward, to the reading of the guide or to a later day.
 *
 * The search is best-first. The guide is the example of the finding: a state scores higher when more records of the example, with more of their field values,
 * are present in the books, and an act or a seed is tried first when the rules that the act sets off can create the shapes or write the fields that the example
 * has and the books lack. The guide only orders the work. The target is always checked by a real run, so the guide cannot make a false witness.
 */

/** The limits of one search. */
data class WitnessBounds(
    /** At most this many steps (an act, a tick, or a seed) before the final one that reaches the target counts. */
    val maxSteps: Int = 12,
    val millis: Long = 10_000,
    /** At most this many candidate acts for an act that the guide marks as relevant, and for any other act, per state. */
    val relevantCandidates: Int = 24,
    val otherCandidates: Int = 4,
    val maxStates: Int = 20_000,
    /** The most commits that one transaction of the search may chain (see [DEFAULT_CASCADE_DEPTH]). */
    val cascadeDepth: Int = DEFAULT_CASCADE_DEPTH,
)

/** What kind of step started a transaction that the target looks at. */
enum class StepKind { ACT, TICK, AFTER_COMMIT, SEED }

/**
 * What the search looks for. [hit] is asked about every transaction that settles: [before] holds the books before the transaction, [kind] says how the
 * transaction began, and [result] is the settled run, which may have broken constraints (the transaction is then rolled back, and the target may still be met).
 */
class WitnessTarget(val describe: String, val hit: (before: Example, kind: StepKind, result: TransactionResult.Settled) -> Boolean) {
    companion object {
        /**
         * The own start of a finding: some transaction in which the rule [rule] fires and the settled end breaks the constraint [constraint]. A scheduled
         * finding needs the firing to come from a tick.
         */
        fun forFinding(rule: String, constraint: String, scheduled: Boolean) = WitnessTarget(
            "the rule $rule fires and the transaction ends breaking $constraint" + if (scheduled) " (a firing of a tick)" else "",
        ) { _, kind, result ->
            (!scheduled || kind == StepKind.TICK) && result.firings.any { it.rule == rule } && result.broken.any { sameConstraint(it.label, constraint) }
        }

        /**
         * The own start of a gate finding: some transaction in which the rule [rule] fires and, in one of its commits, deletes a record ([field] is null) or assigns [field]
         * of a record that was a member of [refinement] in the state just before that commit. [isMember] decides membership of a record in a state, and answers null when
         * the evaluator cannot tell, which does not count as a hit. [shapeOk] says whether a record of the given shape can be a member of the refinement.
         */
        fun forWrite(
            rule: String, refinement: String, field: String?,
            shapeOk: (String) -> Boolean, isMember: (Example, Int, String) -> Boolean?,
        ) = WitnessTarget(
            "the rule $rule fires and " + (if (field == null) "deletes" else "writes $field of") + " a record while the record is a member of $refinement",
        ) { _, _, result ->
            result.writes.any { write ->
                write.rule == rule && write.field == field && write.before.record(write.record)?.shape?.let(shapeOk) == true && isMember(write.before, write.record, refinement) == true
            }
        }

        /**
         * The own start of a required-field finding: some transaction in which the rule [rule] fires and gives the required field [field] an absent value (a selection that
         * matched nothing), so that the firing fails.
         */
        fun forFill(rule: String, field: String) = WitnessTarget(
            "the rule $rule fires and gives the required field $field an absent value",
        ) { _, _, result -> result.failed.any { it.rule == rule && it.field == field } }

        /** Whether the label of a broken constraint in a run names the constraint of a finding. */
        fun sameConstraint(runLabel: String, findingLabel: String) =
            runLabel.startsWith(findingLabel) || findingLabel.startsWith(runLabel.substringBefore(" (#"))
    }
}

/** One step of a witness: the words that say what happens, and the books after the step. */
data class WitnessStep(val text: String, val state: Example)

/** What a search ended with. [millis] is the time that the search took. */
sealed interface WitnessResult {
    val millis: Long

    /** A sequence of steps from empty books, then the final transaction that meets the target. */
    data class Found(
        val steps: List<WitnessStep>,
        val finalStep: String,
        val finalRun: String,
        val before: Example,
        override val millis: Long,
    ) : WitnessResult {
        /** The number of transactions-as-steps, counting the final one. */
        val length get() = steps.size + 1

        /**
         * The witness as a short, numbered list for a report: every step with the rules that the step set off, then the last step that starts the finding, and the
         * constraints that the settled end of the last step breaks.
         */
        fun proofLines(): List<String> {
            val lines = mutableListOf<String>()
            steps.forEachIndexed { index, step -> lines += "${index + 1}. ${step.text}" }
            lines += "${steps.size + 1}. ${finalStep}"
            val run = finalRun.lines()
            val broken = run.indexOfFirst { it.trim() == "broken constraints:" }
            if (broken >= 0) {
                lines += "The last step settles with the constraint broken:"
                run.drop(broken + 1).forEach { lines += "  ${it.trim()}" }
            }
            return lines
        }
    }

    /** No witness was found. [bound] names what stopped the search, and [unknown] counts the branches that ended as unknown, by reason. */
    data class NoWitness(val bound: String, val states: Int, val unknown: Map<String, Int>, override val millis: Long) : WitnessResult

    /** The search could not be run, with the reason. */
    data class CannotSearch(val reason: String, override val millis: Long) : WitnessResult
}

fun WitnessResult.summary(): String = when (this) {
    is WitnessResult.Found -> "witness found, $length steps"
    is WitnessResult.NoWitness -> "no witness within the bound ($bound)"
    is WitnessResult.CannotSearch -> "cannot search ($reason)"
}

fun WitnessResult.report(): String = buildString {
    appendLine(summary() + " in $millis ms")
    when (val result = this@report) {
        is WitnessResult.Found -> {
            result.steps.forEachIndexed { index, step ->
                appendLine("step ${index + 1}: ${step.text}")
            }
            appendLine("step ${result.steps.size + 1} (the start of the finding): ${result.finalStep}")
            appendLine("books before the last step:")
            result.before.toString().lines().filter { it.isNotEmpty() }.forEach { appendLine("  $it") }
            appendLine("the last transaction:")
            result.finalRun.lines().forEach { appendLine("  $it") }
        }
        is WitnessResult.NoWitness -> {
            appendLine("states expanded: ${result.states}")
            if (result.unknown.isNotEmpty()) {
                appendLine("branches that ended as unknown: ${result.unknown.values.sum()}")
                result.unknown.entries.sortedByDescending { it.value }.take(5).forEach { appendLine("  ${it.value} x ${it.key}") }
            }
        }
        is WitnessResult.CannotSearch -> {}
    }
}.trimEnd()

class WitnessSearch(private val conditions: Conditions, private val bounds: WitnessBounds = WitnessBounds()) {
    private val model = conditions.model
    private val evaluator = Evaluator(conditions)
    private val runner = TransactionRun(conditions, depthBound = bounds.cascadeDepth, releaseOptionalReferences = true, readCompactFor = true)

    private fun sameShape(shape: String, otherShape: String): Boolean {
        val named = setOf(otherShape) + model.basesOf(otherShape)
        return shape in named || model.basesOf(shape).any { it in named }
    }

    // ── What the spec says: constants, creators, schedules ──────────────────

    /** The numbers and the words that the text of the spec names, which are the likely boundaries and values. */
    private val specNumbers: List<BigDecimal>
    private val specWords: List<String>

    /** For each rule, the shapes that the body of the rule creates and the fields that the body writes. */
    private class RuleBodyEffects {
        private val createdShapesByRule = HashMap<String, Set<String>>()
        private val writtenFieldsByRule = HashMap<String, Set<String>>()

        fun keep(rule: String, createdShapes: Set<String>, writtenFields: Set<String>) {
            createdShapesByRule[rule] = createdShapes
            writtenFieldsByRule[rule] = writtenFields
        }

        fun shapesCreatedBy(rule: String): Set<String> = createdShapesByRule[rule].orEmpty()

        fun fieldsWrittenBy(rule: String): Set<String> = writtenFieldsByRule[rule].orEmpty()

        /** Every shape that some rule creates, once for each rule that creates the shape. */
        val everyCreatedShape: List<String> get() = createdShapesByRule.values.flatten()
    }

    private val ruleEffects = RuleBodyEffects()

    init {
        val text = model.decls.joinToString("\n") { runCatching { Printer.print(it) }.getOrDefault("") }
        specNumbers = Regex("(?<![A-Za-z0-9_.])-?\\d+(\\.\\d+)?").findAll(text).mapNotNull { runCatching { BigDecimal(it.value) }.getOrNull() }.distinct().take(12).toList()
        specWords = Regex("\"([^\"]{1,30})\"").findAll(text).map { it.groupValues[1] }.distinct().take(6).toList()
        for (rule in model.rules.values) {
            val created = mutableSetOf<String>()
            val written = mutableSetOf<String>()
            fun walk(items: List<velle.BodyItem>) {
                for (item in items) when (item) {
                    is Assignment -> written += item.target.segs.lastOrNull()?.name ?: item.target.root
                    is Creation -> { created += item.shape; written += item.fields.map { it.name } }
                    is ForEach -> walk(item.body)
                    else -> {}
                }
            }
            walk(rule.body)
            ruleEffects.keep(rule.name, created, written)
        }
    }

    /** The shapes that some rule creates, with the shapes of their bases. */
    private val createdByRules: Set<String> = ruleEffects.everyCreatedShape.flatMap { setOf(it) + model.basesOf(it) }.toSet()

    /** The shapes that arrive as parts of some act. */
    private val partShapes: Set<String> by lazy {
        model.closures.values.flatMap { edges ->
            fun parts(edge: velle.ClosureEdge): List<String> = listOf(edge.partShape) + model.basesOf(edge.partShape) + edge.children.flatMap(::parts)
            edges.flatMap(::parts)
        }.toSet()
    }

    /** The acts that can arrive: an act is a shape that the spec declares with `act`. */
    private val acts: List<String> get() = model.exposed.toList()

    /** The shapes that no act, no part, and no rule creates: the records of such a shape come from outside Velle. */
    private val seedShapes: List<String> by lazy {
        model.shapes.keys.filter { it !in model.exposed && it !in model.transients && it !in createdByRules && it !in partShapes }
    }

    /** The schedules that some rule names. */
    private val schedules: List<String> by lazy { model.rules.values.flatMap { it.triggers }.filter { it != "commit" }.distinct() }

    /** The shapes that the act creates and the fields that the rules written by the act write, followed through the rules that the created shapes set off. */
    private class Reach(val shapes: Set<String>, val fields: Set<String>)

    /** The reach of each act, worked out once. */
    private class KeptReaches {
        private val reachByAct = HashMap<String, Reach>()

        /** The reach kept for [act], or the one [computing] gives, which is then kept. */
        fun reachOf(act: String, computing: () -> Reach): Reach = reachByAct.getOrPut(act, computing)
    }

    private val reaches = KeptReaches()

    private fun reachOf(act: String): Reach = reaches.reachOf(act) {
        val shapes = linkedSetOf(act)
        val fields = linkedSetOf<String>()
        model.membersOf(act).values.filter { it.stored }.forEach { fields += it.name }
        var grew = true
        var rounds = 0
        while (grew && rounds++ < 6) {
            grew = false
            for (rule in conditions.rules) {
                val fires = rule.bases.any { base -> shapes.any { sameShape(it, base) } }
                if (!fires) continue
                for (createdShape in ruleEffects.shapesCreatedBy(rule.name)) if (shapes.add(createdShape)) grew = true
                for (writtenField in ruleEffects.fieldsWrittenBy(rule.name)) if (fields.add(writtenField)) grew = true
            }
        }
        Reach(shapes, fields)
    }


    // ── Actors ──────────────────────────────────────────────────────────────

    /**
     * Whether the record [record] belongs to the refinement [name], which is the shape after `by` in the header of an act. The answer is null when [name] is not a
     * refinement (a plain shape or a static union gates nothing beyond its type) or the evaluator cannot decide.
     *
     * The Reference (section 22, "The actor"): "a missing actor, or one of the wrong base shape, is a type-level refusal, and one outside the named refinement is
     * the requirement's refusal". The search therefore offers only records of the right base shape, and prefers records inside the named refinement. The
     * requirement itself (`Act requires actor to be Role`) is a prohibition over requests that the door check of the search reads like any other.
     */
    private fun isMemberOfRefinement(books: Example, record: ExampleRecord, name: String): Boolean? {
        if (name !in model.refinements || model.isStaticUnion(name)) return null
        val refinement = conditions.refinements.firstOrNull { it.name == name } ?: return null
        return evaluator.holds(books, record.id, conditions.expanded(refinement.condition))
    }

    /**
     * A shape of actors that no act can create without an actor of the same shape. In pharmacy, the act HireStaff creates the Staff records and is gated by `by
     * Administrator`, so the first Administrator cannot come from the spec. [gates] names the shapes and refinements after `by` of the gated acts that create
     * the shape.
     *
     * The Reference (section 22, "The actor") settles where such a record comes from: "Bootstrapping is not the language's problem: the first administrator of a
     * system whose hiring act is gated on an administrator is seeded by the engineer outside the trust boundary, as a migration or fixture row is --
     * `VelleSystem.seed` is the in-memory form, no door, no rule, no prohibition". The search seeds a record of such a shape only when the books hold no record
     * inside any of the gates yet, and only a record inside a gate, so that every later actor is hired by the acts of the spec. A shape that some tick, or some
     * act without a gate on the actor, can create is not a bootstrap shape, because the spec reaches such a record without help.
     */
    private class Bootstrap(val shape: String, val gates: Set<String>)

    private val bootstraps: List<Bootstrap> by lazy {
        val candidates = linkedSetOf<String>()
        for (act in acts) model.actorOf(act)?.let { actor -> candidates += model.basesOf(actor.shape).filter { it in model.shapes && it !in model.exposed } }
        val free = shapesReachedWithoutAnAct()
        candidates.mapNotNull { shape ->
            if (shape !in createdByRules || free.any { sameShape(it, shape) }) return@mapNotNull null
            val gates = linkedSetOf<String>()
            for (act in acts) {
                val reached = reachOf(act).shapes + model.closureShapes(act)
                if (reached.none { sameShape(it, shape) }) continue
                val actor = model.actorOf(act)
                if (actor == null || model.basesOf(actor.shape).none { sameShape(it, shape) }) return@mapNotNull null
                gates += actor.shape
            }
            if (gates.isEmpty()) null else Bootstrap(shape, gates)
        }
    }

    /** The shapes that a tick reaches without any act: rules that name a schedule, and the rules that the created shapes set off. */
    private fun shapesReachedWithoutAnAct(): Set<String> {
        val free = linkedSetOf<String>()
        var grew = true
        var rounds = 0
        val fired = mutableSetOf<String>()
        while (grew && rounds++ < 8) {
            grew = false
            for (rule in conditions.rules) {
                if (rule.name in fired) continue
                val byTick = rule.decl.triggers.any { it != "commit" }
                val byFree = rule.bases.any { base -> free.any { sameShape(it, base) } }
                if (!byTick && !byFree) continue
                fired += rule.name
                grew = true
                for (createdShape in ruleEffects.shapesCreatedBy(rule.name)) { free += createdShape; free += model.basesOf(createdShape) }
            }
        }
        return free
    }

    /** Whether [record] is inside one of the gates of [bootstrap]: a record of a gate that is a plain shape or a union counts as inside. */
    private fun insideGate(books: Example, record: ExampleRecord, bootstrap: Bootstrap): Boolean =
        bootstrap.gates.any { gate -> isMemberOfRefinement(books, record, gate) != false && (sameShape(record.shape, gate) || model.typeAccepts(gate, record.shape)) }

    // ── The guide ───────────────────────────────────────────────────────────

    /** The records of the example that the books should come to hold, and the record that the finding starts from (excluded when the start is an act that arrives). */
    private class Guide(val records: List<ExampleRecord>, val now: ExDateTime?, val today: ExDate?, val all: List<ExampleRecord> = records)

    private fun guideOf(example: Example?, scheduled: Boolean): Guide? {
        example ?: return null
        val start = example.record(0)
        val dropped = mutableSetOf<Int>()
        if (start != null && !scheduled && start.shape in model.exposed) {
            // The act that starts the transaction is not in the books beforehand, and neither are the parts that arrive with the act.
            dropped += 0
            val closure = model.closureShapes(start.shape)
            example.records.filter { it.id != 0 && it.shape in closure && it.links.values.contains(0) }.forEach { dropped += it.id }
        }
        return Guide(example.records.filter { it.id !in dropped }, example.now, example.today, example.records)
    }

    /** How much of the guide the books hold: each record of the guide matched to a distinct record of the books, with the share of the scalar fields that agree. */
    private fun score(books: Example, guide: Guide?): Double {
        guide ?: return books.records.size.toDouble() * 0.01
        val used = mutableSetOf<Int>()
        var total = 0.0
        for (guideRecord in guide.records) {
            var best = 0.0
            var bestId = -1
            for (record in books.records) {
                if (record.id in used || !sameShape(record.shape, guideRecord.shape)) continue
                val fields = guideRecord.values.keys
                val same = fields.count { field -> record.values.containsKey(field) && record.values[field] == guideRecord.values[field] }
                val share = (1.0 + same) / (1.0 + fields.size)
                if (share > best) { best = share; bestId = record.id }
            }
            if (bestId >= 0) { used += bestId; total += best }
        }
        return total
    }

    // ── Candidate values for the fields of a record ─────────────────────────

    private class Choice(val value: ExValue? = null, val link: Int? = null, val isLink: Boolean = false)

    private class FieldChoices(val name: String, val choices: List<Choice>)

    private fun num(number: Int, whole: Boolean) = ExNumber(BigDecimal(number), whole)

    private fun clockOf(books: Example) = (books.now ?: ExDateTime(BigDecimal("20000.5"))) to (books.today ?: ExDate(BigDecimal(20000)))

    /** The values that the guide holds for the field [field] of records of [shape], in the order of the guide, and then every number the guide holds. */
    private fun guideValues(guide: Guide?, shape: String, field: String): List<ExValue?> =
        guide?.all?.filter { sameShape(it.shape, shape) && it.values.containsKey(field) }?.map { it.values[field] }.orEmpty().distinct()

    private fun guideNumbers(guide: Guide?): List<ExValue?> =
        guide?.all?.flatMap { it.values.values }?.filterIsInstance<ExNumber>()?.distinct().orEmpty()

    private fun scalarPool(type: VType, shape: String, field: String, initial: ExValue?, books: Example, guide: Guide?): List<ExValue?>? {
        val (now, today) = clockOf(books)
        val own = guideValues(guide, shape, field)
        val out = mutableListOf<ExValue?>()
        out += own
        if (initial != null) out += initial
        fun numbers(whole: Boolean): List<ExValue?> {
            val base = listOf(1, 0, 2, -1, 5, 10).map { num(it, whole) }
            val consts = specNumbers.flatMap { listOf(it, it.add(BigDecimal.ONE), it.subtract(BigDecimal.ONE)) }.map { ExNumber(it, whole && it.stripTrailingZeros().scale() <= 0) }
            val fromGuide = guideNumbers(guide).map { guideNumber -> (guideNumber as ExNumber).let { ExNumber(it.value, whole) } }
            return fromGuide + base + consts
        }
        when (type) {
            is VType.Num -> out += numbers(type.name == "integer" || type.name == "long")
            is VType.Ext -> {
                val words = model.enums[type.qualifiedName.substringAfter('.')]?.words
                when {
                    type.qualifiedName.substringAfterLast('.') == "Money" -> out += numbers(false)
                    words != null -> out += words.map { ExText(it) }
                    else -> return null
                }
            }
            VType.Text -> out += specWords.map { ExText(it) } + listOf(ExText("a"), ExText("b"))
            VType.UuidT, VType.BytesT -> out += listOf(ExText("u1"), ExText("u2"))
            VType.Bool -> out += listOf(ExBool(false), ExBool(true))
            VType.DateT -> out += listOf(today, ExDate(today.days.subtract(BigDecimal.ONE)), ExDate(today.days.add(BigDecimal(30))), ExDate(today.days.subtract(BigDecimal(30))))
            VType.DateTimeT -> out += listOf(now, ExDateTime(now.days.subtract(BigDecimal.ONE)), ExDateTime(now.days.add(BigDecimal(30))))
            VType.DurationT -> out += listOf(ExDuration(BigDecimal.ONE), ExDuration(BigDecimal.ZERO), ExDuration(BigDecimal(30)))
            VType.TimeT -> out += listOf(ExTime(BigDecimal("0.5")))
            else -> return null
        }
        return out.distinctBy { it?.toString() + (it as? ExNumber)?.whole }
    }

    /** The shapes that the search can never build, each with the first reason found. */
    private class UnbuildableShapes {
        private val reasonByShape = linkedMapOf<String, String>()

        fun clear() = reasonByShape.clear()

        /** Keeps [reason] for [shape], unless a reason for [shape] is kept already. */
        fun keepFirstReason(shape: String, reason: String) {
            reasonByShape.putIfAbsent(shape, reason)
        }

        /** The reasons, in the order the shapes were first found. */
        val reasons: List<String> get() = reasonByShape.values.toList()

        /** The reason for the first shape that [matches] accepts, or null. */
        fun reasonForFirst(matches: (String) -> Boolean): String? = reasonByShape.entries.firstOrNull { matches(it.key) }?.value
    }

    private val unbuildable = UnbuildableShapes()

    /** The value that the `initially` expression [initially] gives a new record of [shape] in [books], or null when the evaluator cannot work the value out. */
    private fun initialValue(initially: velle.Expr, shape: String, books: Example): ExValue? = runCatching {
        val writtenInitial = conditions.writtenValue(initially, shape)
        val temp = Example(books.records, books.now ?: clockOf(books).first, books.today ?: clockOf(books).second)
        evaluator.valueOf(Example(temp.records + ExampleRecord(-1, shape, "temp", emptyMap()), temp.now, temp.today), -1, writtenInitial)
    }.getOrNull()

    /**
     * The choices for every field of a record of [shape]. Null, with [why] filled in, when a required field has no choice (a link with no record to point at,
     * or a field of a type that the search cannot fill).
     */
    private fun fieldChoices(shape: String, books: Example, guide: Guide?, cap: Int, why: MutableList<String>, pending: Set<String> = emptySet()): List<FieldChoices>? {
        val members = runCatching { model.membersOf(shape) }.getOrNull() ?: run { why += "the shape $shape has no members"; return null }
        val declared = members.values.associate { member -> member.name to model.shapes[member.owner]?.members?.filterIsInstance<StoredProp>()?.firstOrNull { storedProp -> storedProp.name == member.name } }
        val out = mutableListOf<FieldChoices>()
        for (info in members.values) {
            if (info.inverse != null || info.type is VType.Coll || info.type is VType.CollS || info.type == VType.Id) continue
            if (info.derived != null && !info.captured) continue
            if (info.timestamp) continue
            if (!info.stored && info.derived == null) continue
            if (info.name in pending) continue
            val optional = info.type is VType.Optional
            val inner = (info.type as? VType.Optional)?.inner ?: info.type
            val choices = mutableListOf<Choice>()
            val linkShape = inner.instanceShape()
            if (linkShape != null) {
                val guideTarget = guide?.records?.firstOrNull { sameShape(it.shape, shape) && it.links.containsKey(info.name) }?.links?.get(info.name)?.let { id -> guide.records.firstOrNull { it.id == id } }
                var targets = books.records.filter { sameShape(it.shape, linkShape) || model.typeAccepts(linkShape, it.shape) }
                // The actor of an act: the books hold the people who may commit the act, and the act names one of them (see `actorCandidates`).
                if (info.actor) targets = targets.filter { isMemberOfRefinement(books, it, linkShape) != false }
                    .sortedWith(compareByDescending<ExampleRecord> { candidate -> if (guideTarget != null && sameShape(candidate.shape, guideTarget.shape)) guideTarget.values.count { (fieldName, value) -> candidate.values[fieldName] == value } else 0 }.thenByDescending { it.id })
                for (target in targets.take(if (info.actor) 4 else 3)) choices += Choice(link = target.id, isLink = true)
                // `? initially required` (Reference section 12, "Deletion"): "required at creation; absent once the seller is deleted". A record that arrives
                // names the record, and only a deletion makes the field absent later.
                if (optional && declared[info.name]?.initiallyRequired != true) choices += Choice(link = null, isLink = true)
                if (choices.isEmpty()) {
                    why += if (info.actor) "no record in the books can commit the act $shape as ${info.name} (a $linkShape)" else "no record of $linkShape exists for the field ${info.name} of $shape"
                    return null
                }
            } else {
                val initial = declared[info.name]?.initially?.let { initially -> initialValue(initially, shape, books) }
                val pool = scalarPool(inner, shape, info.name, initial, books, guide) ?: run { why += "the field ${info.name} of $shape has a type that the search cannot fill"; unbuildable.keepFirstReason(shape, "the field ${info.name} of $shape has a type that the search cannot fill"); return null }
                val own = guideValues(guide, shape, info.name)
                val ordered = if (optional && null !in own) pool.take(1) + listOf(null) + pool.drop(1) else pool
                for (value in ordered.take(cap)) choices += Choice(value = value)
            }
            out += FieldChoices(info.name, choices)
        }
        return out
    }

    /** The combinations of one choice from each field, those with the lowest total rank first, at most [limit] of them. */
    private fun combinations(fields: List<FieldChoices>, limit: Int): List<List<Choice>> {
        val results = mutableListOf<List<Choice>>()
        if (fields.isEmpty()) return listOf(emptyList())
        val maxRank = fields.sumOf { it.choices.size - 1 }
        for (level in 0..maxRank) {
            fun pickFrom(fieldIndex: Int, rankLeft: Int, picked: List<Choice>) {
                if (results.size >= limit) return
                if (fieldIndex == fields.size) { if (rankLeft == 0) results += picked; return }
                val rest = fields.drop(fieldIndex + 1).sumOf { it.choices.size - 1 }
                for (choiceRank in 0 until fields[fieldIndex].choices.size) {
                    if (choiceRank > rankLeft || rankLeft - choiceRank > rest) continue
                    pickFrom(fieldIndex + 1, rankLeft - choiceRank, picked + fields[fieldIndex].choices[choiceRank])
                }
            }
            pickFrom(0, level, emptyList())
            if (results.size >= limit) break
        }
        return results
    }

    private fun recordOf(id: Int, shape: String, label: String, fields: List<FieldChoices>, picked: List<Choice>, books: Example, extraLinks: Map<String, Int> = emptyMap()): ExampleRecord {
        val values = linkedMapOf<String, ExValue?>()
        val links = linkedMapOf<String, Int?>()
        fields.forEachIndexed { fieldIndex, field ->
            val choice = picked[fieldIndex]
            if (choice.isLink) links[field.name] = choice.link else values[field.name] = choice.value
        }
        extraLinks.forEach { (fieldName, linkedId) -> links[fieldName] = linkedId }
        // A timestamp is set at creation as `now`.
        for (info in runCatching { model.membersOf(shape) }.getOrNull().orEmpty().values) {
            if (info.timestamp) values[info.name] = books.now ?: clockOf(books).first
        }
        return ExampleRecord(id, shape, label, values, links)
    }

    // ── The moves ───────────────────────────────────────────────────────────

    private sealed interface Move {
        val text: String
    }

    private class ActMove(val act: String, val records: List<ExampleRecord>, override val text: String) : Move
    private class TickMove(val schedule: String, val now: ExDateTime?, val today: ExDate?, override val text: String) : Move
    private class SeedMove(val record: ExampleRecord, override val text: String) : Move

    private fun describe(record: ExampleRecord) = buildString {
        append(record.shape).append(" #").append(record.id).append(" {")
        append((record.values.entries.map { "${it.key}=${it.value ?: "none"}" } + record.links.entries.map { "${it.key}=${it.value?.let { linkedId -> "#$linkedId" } ?: "none"}" }).joinToString(", "))
        append("}")
    }

    private fun freshId(books: Example, taken: Collection<ExampleRecord> = emptyList()) =
        maxOf(books.records.maxOfOrNull { it.id } ?: -1, taken.maxOfOrNull { it.id } ?: -1) + 1

    /** The arrivals of an act: the act with its fields chosen, and the parts that arrive with the act. */
    private fun actMoves(act: String, books: Example, guide: Guide?, limit: Int, why: MutableList<String>): List<ActMove> {
        val closure = model.closures[act].orEmpty()
        val actFields = fieldChoices(act, books, guide, capFor(limit), why, pending = closure.filter { it.byValue }.map { it.prop }.toSet()) ?: return emptyList()
        val own = combinations(actFields, limit)
        val moves = mutableListOf<ActMove>()
        for (variantWithParts in if (closure.isEmpty()) listOf(false) else listOf(true, false)) {
            for (picked in own) {
                val id = freshId(books)
                var next = id + 1
                val records = mutableListOf<ExampleRecord>()
                val extra = mutableMapOf<String, Int>()
                val partRecords = mutableListOf<ExampleRecord>()
                if (variantWithParts) {
                    fun parts(edges: List<velle.ClosureEdge>, owner: Int, ownerShape: String) {
                        for (edge in edges) {
                            val partShape = edge.partShape
                            val partChoices = fieldChoices(partShape, books, guide, 3, why, pending = setOfNotNull(edge.backRef.ifEmpty { null })) ?: continue
                            val choice = combinations(partChoices, 1).firstOrNull() ?: continue
                            val partId = next++
                            val links = if (edge.byValue || edge.backRef.isEmpty()) emptyMap() else mapOf(edge.backRef to owner)
                            val partRecord = recordOf(partId, partShape, "a $partShape of the $ownerShape", partChoices, choice, books, links)
                            if (edge.byValue) extra[edge.prop] = partId else partRecords += partRecord
                            if (edge.byValue) partRecords += partRecord
                            parts(edge.children, partId, partShape)
                        }
                    }
                    parts(closure, id, act)
                }
                records += recordOf(id, act, "the arriving $act", actFields, picked, books, extra)
                records += partRecords
                moves += ActMove(act, records, "act ${describe(records.first())}" + if (records.size > 1) " with " + records.drop(1).joinToString(", ") { describe(it) } else "")
            }
        }
        return moves.take(limit)
    }

    private fun capFor(limit: Int) = if (limit >= 16) 5 else 3

    private fun seedMoves(shape: String, books: Example, guide: Guide?, limit: Int, why: MutableList<String>, keep: (ExampleRecord) -> Boolean = ANY): List<SeedMove> {
        val fields = fieldChoices(shape, books, guide, capFor(limit), why) ?: return emptyList()
        // A bootstrap seed is filtered after the fields are chosen, so the search looks at more combinations than it keeps.
        val pool = if (keep === ANY) limit else limit * 12
        return combinations(fields, pool).map { picked ->
            val seededRecord = recordOf(freshId(books), shape, "a seeded $shape", fields, picked, books)
            SeedMove(seededRecord, "seed ${describe(seededRecord)}")
        }.filter { keep(it.record) }.take(limit)
    }

    private val ANY: (ExampleRecord) -> Boolean = { true }

    private fun tickMoves(schedule: String, books: Example, guide: Guide?): List<TickMove> {
        val (now, today) = clockOf(books)
        val moves = mutableListOf(TickMove(schedule, null, null, "tick $schedule at the current clock"))
        val later = mutableListOf<Pair<ExDateTime, ExDate>>()
        guide?.now?.let { guideNow -> guide.today?.let { guideToday -> if (guideNow.days > now.days) later += guideNow to guideToday } }
        later += ExDateTime(now.days.setScale(0, java.math.RoundingMode.FLOOR).add(BigDecimal(31)).add(BigDecimal("0.5"))) to ExDate(today.days.add(BigDecimal(31)))
        for ((laterNow, laterToday) in later.distinctBy { it.second }) moves += TickMove(schedule, laterNow, laterToday, "move the clock to $laterToday, then tick $schedule")
        return moves
    }

    // ── Running a move ──────────────────────────────────────────────────────

    private sealed interface Outcome {
        class Hit(val kind: StepKind, val before: Example, val result: TransactionResult.Settled, val what: String, val logBefore: String) : Outcome
        class Moved(val books: Example, val log: String, val queued: List<Firing> = emptyList()) : Outcome
        data object Unchanged : Outcome
        class Unknown(val why: String) : Outcome
    }

    private fun doorRefusal(books: Example, records: List<ExampleRecord>): String? {
        val withArrival = Example(books.records + records, books.now, books.today, books.showClock)
        for (prohibition in conditions.prohibitions) {
            if (!model.isOverRequestsOnly(prohibition.decl)) continue
            val expanded = conditions.expanded(prohibition.condition)
            for (record in records) {
                if (prohibition.bases.none { sameShape(record.shape, it) }) continue
                when (evaluator.holds(withArrival, record.id, expanded)) {
                    true -> return "the door refuses the act: ${prohibition.written}"
                    false -> {}
                    null -> return "?" + (evaluator.why ?: "the door check could not be decided for ${prohibition.written}")
                }
            }
        }
        return null
    }

    private inner class Session(val target: WitnessTarget) {
        var settledRuns = 0
        val unknown = java.util.TreeMap<String, Int>()
        var blockedOnTarget: String? = null
        var targetRule: String? = null

        fun noteUnknown(why: String) {
            val key = why.replace(Regex("#\\d+"), "#").take(200)
            unknown.merge(key, 1, Int::plus)
            if (blockedOnTarget == null && targetRule != null && why.contains(targetRule!!)) blockedOnTarget = why
        }

        /** Runs one transaction. Returns a hit, a new books state, or nothing. */
        fun transaction(books: Example, start: TransactionStart, kind: StepKind, what: String): Outcome {
            val result = runner.run(books, start)
            return when (result) {
                is TransactionResult.CutShort -> Outcome.Unknown("the run was cut short: ${result.why}")
                is TransactionResult.CannotRun -> Outcome.Unknown("the run cannot go on: ${result.why}")
                is TransactionResult.Settled -> {
                    settledRuns++
                    if (target.hit(books, kind, result)) return Outcome.Hit(kind, books, result, what, "")
                    if (result.broken.isNotEmpty()) Outcome.Unchanged
                    else Outcome.Moved(result.state, result.firings.joinToString(", ") { "${it.rule} for #${it.record}" }.ifEmpty { "no rule fires" }, result.queued)
                }
            }
        }

        /** Runs the `after commit` firings that a saved transaction queued, each as a transaction of its own, and follows the firings that those queue. */
        fun afterCommit(books: Example, queued: List<Firing>, log: StringBuilder): Outcome {
            var state = books
            val work = ArrayDeque(queued)
            var ran = 0
            while (work.isNotEmpty()) {
                if (ran++ >= 25) return Outcome.Unknown("more than 25 firings behind after commit")
                val firing = work.removeFirst()
                val member = runner.isMember(state, firing.rule, firing.record)
                when (member) {
                    null -> return Outcome.Unknown("the condition of the queued rule ${firing.rule} for #${firing.record}: ${runner.membershipWhy}")
                    false -> continue
                    true -> {}
                }
                val result = runner.run(state, TransactionStart.Direct(firing.rule, firing.record))
                when (result) {
                    is TransactionResult.CutShort -> return Outcome.Unknown("the run was cut short: ${result.why}")
                    is TransactionResult.CannotRun -> return Outcome.Unknown("the run cannot go on: ${result.why}")
                    is TransactionResult.Settled -> {
                        settledRuns++
                        if (target.hit(state, StepKind.AFTER_COMMIT, result)) return Outcome.Hit(StepKind.AFTER_COMMIT, state, result, "after commit: ${firing.rule} for #${firing.record}", log.toString())
                        if (result.broken.isEmpty()) {
                            state = result.state
                            log.append("; after commit ${firing.rule} for #${firing.record}")
                            work.addAll(result.queued)
                        }
                    }
                }
            }
            return Outcome.Moved(state, log.toString())
        }

        fun runMove(books: Example, move: Move): Outcome = when (move) {
            is ActMove -> runAct(books, move)
            is SeedMove -> runSeed(books, move)
            is TickMove -> runTick(books, move)
        }

        private fun runAct(books: Example, move: ActMove): Outcome {
            when (val refusal = doorRefusal(books, move.records)) {
                null -> {}
                else -> return if (refusal.startsWith("?")) Outcome.Unknown(refusal.drop(1)) else Outcome.Unchanged
            }
            val first = transaction(books, TransactionStart.Arrival(move.records), StepKind.ACT, move.text)
            if (first is Outcome.Moved && first.queued.isNotEmpty()) return afterCommit(first.books, first.queued, StringBuilder(first.log))
            return first
        }

        private fun runSeed(books: Example, move: SeedMove): Outcome {
            val withSeed = Example(books.records + move.record, books.now, books.today, books.showClock)
            // A seed meets every prohibition about its shape: the settled books must break nothing.
            val check = runner.run(withSeed, TransactionStart.Arrival(emptyList()))
            return when (check) {
                is TransactionResult.CutShort -> Outcome.Unknown("the check of the seed was cut short: ${check.why}")
                is TransactionResult.CannotRun -> Outcome.Unknown("the check of the seed cannot go on: ${check.why}")
                is TransactionResult.Settled -> if (check.broken.isEmpty()) Outcome.Moved(withSeed, "the seed breaks no constraint") else Outcome.Unchanged
            }
        }

        private fun runTick(books: Example, move: TickMove): Outcome {
            var state = if (move.now != null) Example(books.records, move.now, move.today, books.showClock) else books
            val plan = runner.scheduledFirings(state, move.schedule)
            if (plan.unsupported.isNotEmpty()) return Outcome.Unknown("a tick of ${move.schedule} is not run: ${plan.unsupported.first()}")
            val log = StringBuilder()
            var changed = move.now != null
            for ((rule, id) in plan.firings) {
                when (runner.isMember(state, rule, id)) {
                    null -> return Outcome.Unknown("the condition of $rule for #$id: ${runner.membershipWhy}")
                    false -> continue
                    true -> {}
                }
                val result = runner.run(state, TransactionStart.Scheduled(rule, id))
                when (result) {
                    is TransactionResult.CutShort -> return Outcome.Unknown("the run was cut short: ${result.why}")
                    is TransactionResult.CannotRun -> return Outcome.Unknown("the run cannot go on: ${result.why}")
                    is TransactionResult.Settled -> {
                        settledRuns++
                        if (target.hit(state, StepKind.TICK, result)) return Outcome.Hit(StepKind.TICK, state, result, "the firing of $rule for #$id", log.toString())
                        if (result.broken.isEmpty()) {
                            state = result.state
                            changed = true
                            log.append(if (log.isEmpty()) "" else "; ").append("$rule for #$id")
                            if (result.queued.isNotEmpty()) {
                                val afterCommitOutcome = afterCommit(state, result.queued, log)
                                when (afterCommitOutcome) {
                                    is Outcome.Hit -> return afterCommitOutcome
                                    is Outcome.Moved -> state = afterCommitOutcome.books
                                    is Outcome.Unknown -> return afterCommitOutcome
                                    Outcome.Unchanged -> {}
                                }
                            }
                        }
                    }
                }
            }
            return if (changed) Outcome.Moved(state, log.toString().ifEmpty { "the clock moves, no rule fires" }) else Outcome.Unchanged
        }
    }

    // ── The search ──────────────────────────────────────────────────────────

    private class Node(val books: Example, val steps: List<WitnessStep>, val score: Double)

    private fun fingerprint(books: Example): String =
        books.records.sortedBy { it.id }.joinToString("|") { record -> "${record.shape}:${record.values.entries.joinToString(",") { "${it.key}=${it.value}" }}:${record.links}:${record.many}" } +
            "@${books.today}${books.now}"

    /**
     * Searches for a witness of [target], guided by [example] (the books of the finding, whose record #0 is the record that the finding starts from). [scheduled]
     * says whether the finding starts from a tick, in which case the record #0 is in the books beforehand.
     */
    fun search(target: WitnessTarget, example: Example?, scheduled: Boolean, targetRule: String? = null): WitnessResult {
        val begun = System.nanoTime()
        fun elapsed() = (System.nanoTime() - begun) / 1_000_000
        val guide = guideOf(example, scheduled)
        val session = Session(target)
        unbuildable.clear()
        session.targetRule = targetRule
        val startClock = (guide?.now?.let { guideNow -> guide.today?.let { guideToday -> ExDateTime(guideNow.days.subtract(BigDecimal(40))) to ExDate(guideToday.days.subtract(BigDecimal(40))) } })
            ?: (ExDateTime(BigDecimal("20000.5")) to ExDate(BigDecimal(20000)))
        val root = Example(emptyList(), startClock.first, startClock.second, showClock = true)
        val queue = PriorityQueue<Node>(compareByDescending<Node> { it.score }.thenBy { it.steps.size })
        queue.add(Node(root, emptyList(), score(root, guide)))
        val seen = hashSetOf(fingerprint(root))
        var expanded = 0
        var stoppedBy: String? = null
        var skippedAtDepth = false
        var anyMove = false
        var capped = false

        while (queue.isNotEmpty()) {
            if (elapsed() > bounds.millis) { stoppedBy = "the time limit of ${bounds.millis / 1000} seconds"; break }
            if (expanded >= bounds.maxStates) { stoppedBy = "the limit of ${bounds.maxStates} states"; break }
            val node = queue.poll()
            if (node.steps.size >= bounds.maxSteps) { skippedAtDepth = true; continue }
            expanded++
            val moves = movesFor(node.books, guide, node.steps.size)
            if (moves.isEmpty()) continue
            anyMove = true
            for (move in moves) {
                if (elapsed() > bounds.millis) { stoppedBy = "the time limit of ${bounds.millis / 1000} seconds"; break }
                when (val outcome = session.runMove(node.books, move)) {
                    is Outcome.Hit -> return WitnessResult.Found(node.steps, when (outcome.kind) { StepKind.ACT, StepKind.SEED -> move.text; StepKind.TICK -> "${move.text}: ${outcome.what}"; StepKind.AFTER_COMMIT -> "${move.text}, then ${outcome.what}" }, outcome.result.report(), outcome.before, elapsed())
                    is Outcome.Moved -> {
                        if (!seen.add(fingerprint(outcome.books))) continue
                        val step = WitnessStep("${move.text} (${outcome.log})", outcome.books)
                        queue.add(Node(outcome.books, node.steps + step, score(outcome.books, guide)))
                    }
                    Outcome.Unchanged -> {}
                    is Outcome.Unknown -> session.noteUnknown(outcome.why)
                }
            }
            if (stoppedBy != null) break
        }
        val millis = elapsed()
        unbuildable.reasons.forEach { reason -> session.noteUnknown(reason) }
        val ruleBases = conditions.rules.firstOrNull { it.name == targetRule }?.bases.orEmpty()
        unbuildable.reasonForFirst { shape -> ruleBases.any { sameShape(shape, it) } }?.let { reason ->
            return WitnessResult.CannotSearch("the start of the finding cannot be built: $reason", millis)
        }
        session.blockedOnTarget?.let { return WitnessResult.CannotSearch("a rule on the way to the target cannot be run: $it", millis) }
        if (!anyMove && stoppedBy == null) return WitnessResult.CannotSearch("no act, tick, or seed can be built from empty books", millis)
        if (session.settledRuns == 0 && session.unknown.isNotEmpty()) {
            return WitnessResult.CannotSearch("no transaction could be run: ${session.unknown.entries.maxByOrNull { it.value }!!.key}", millis)
        }
        val bound = stoppedBy ?: if (skippedAtDepth) "the limit of ${bounds.maxSteps} steps" else "every candidate within the pools was tried (at most ${bounds.relevantCandidates} values for an act that the example makes relevant, ${bounds.otherCandidates} for another)"
        return WitnessResult.NoWitness(bound, expanded, session.unknown.toMap(), millis)
    }

    private fun movesFor(books: Example, guide: Guide?, depth: Int): List<Move> {
        val moves = mutableListOf<Move>()
        val why = mutableListOf<String>()
        val missing = guide?.records.orEmpty().filter { guideRecord -> books.records.none { record -> sameShape(record.shape, guideRecord.shape) && guideRecord.values.all { (fieldName, value) -> record.values[fieldName] == value } } }
        fun relevance(shape: String): Int {
            val reach = reachOf(shape)
            return missing.count { guideRecord -> reach.shapes.any { sameShape(it, guideRecord.shape) } || guideRecord.values.keys.any { it in reach.fields } }
        }
        val actOrder = acts.sortedByDescending { relevance(it) }
        for (act in actOrder) {
            val limit = if (guide == null || relevance(act) > 0) bounds.relevantCandidates else bounds.otherCandidates
            moves += actMoves(act, books, guide, limit, why)
        }
        for (shape in seedShapes.sortedByDescending { seedShape -> missing.count { sameShape(it.shape, seedShape) } }) {
            val wanted = missing.any { sameShape(it.shape, shape) }
            moves += seedMoves(shape, books, guide, if (wanted || guide == null) 8 else 2, why)
        }
        // The first actor of a shape that only actors of the same shape can create comes from outside the spec (see `Bootstrap`).
        for (bootstrap in bootstraps) {
            if (books.records.any { insideGate(books, it, bootstrap) }) continue
            moves += seedMoves(bootstrap.shape, books, guide, 4, why) { seededRecord -> insideGate(Example(books.records + seededRecord, books.now, books.today, books.showClock), seededRecord, bootstrap) }
        }
        for (schedule in schedules) moves += tickMoves(schedule, books, guide)
        return moves
    }
}
