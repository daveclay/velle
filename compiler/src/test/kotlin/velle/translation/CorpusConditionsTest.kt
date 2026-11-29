package velle.translation

import velle.Model
import velle.Parser
import velle.RefExpr
import velle.RuleDecl
import velle.Validator
import velle.solver.RunningSolver
import velle.solver.Solver
import velle.solver.SolverStart
import velle.validation.provablyDisjoint
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * The translation run over every spec under `examples/`, whether or not it validates, and every file under
 * `working-docs/examples/survey/` that validates, as a report for `working-docs/questions/OQ257-proofs-by-a-solver.md`, Stage 3. Nothing in the validator
 * calls the translation yet, so this changes no answer; it measures.
 *
 * - How many rule conditions, refinement conditions, and prohibitions run through a form the table marks, and which.
 * - Every pair of rules over one base shape asked "can both conditions hold for one record?": how many the solver proves
 *   exclusive, shows can hold together, and leaves not proven, and through which marks.
 * - For every pair today's `provablyDisjoint` calls disjoint, whether the solver proves it too. Each one it does not is
 *   listed by file and rule names.
 * - The most solver steps any question took, against [Solver.STEP_LIMIT].
 */
class CorpusConditionsTest {

    /** Every example, and the survey files that validate. */
    private val specs: List<Pair<String, String>> by lazy { exampleSystems() + surveyFiles().filter { (_, source) -> validates(source) } }

    /**
     * Every spec's pairs asked twice, each spec of a solver of its own as a compile would be: the answers and the steps
     * are the same both times.
     */
    @Test
    fun `every spec gets the same answers in the same steps twice`() {
        fun answers() = specs.map { (name, source) ->
            val model = Model(Parser.parse(source))
            startedSolver().use { solver ->
                val questions = ConditionQuestions(model, solver)
                name to model.rules.values.groupBy { rule -> model.basesOfExpr(rule.condition).singleOrNull() }
                    .filterKeys { base -> base != null }
                    .flatMap { (base, rules) -> rules.flatMap { first -> rules.map { second -> questions.canAllHold(base!!, listOf(Condition.Membership(first.condition), Condition.Membership(second.condition))) } } }
            }
        }
        val first = answers()
        val second = answers()
        assertTrue(first == second, "answers differ: " + first.zip(second).filter { (one, other) -> one != other }.map { (one, _) -> one.first })
    }

    @Test
    fun `every condition of the examples and the survey through the translation`() {
        val counts = mutableListOf<String>()
        val totals = ConditionCounts()
        val pairs = PairTally()
        // each spec is asked of a solver of its own, as a compile would ask it
        for ((name, source) in specs) {
            val model = Model(Parser.parse(source))
            startedSolver().use { solver ->
                val fileCounts = countMarked(model, solver)
                totals.add(fileCounts)
                counts += "$name: ${fileCounts.line()}"
            }
            startedSolver().use { solver -> askPairs(name, model, solver, pairs) }
        }
        println("── marked forms, per file (${specs.size} files) ──")
        counts.forEach(::println)
        println("── marked forms, all files ──\n${totals.line()}")
        println("── pairs of rules over one base ──\n${pairs.summary()}")
        println("── where eval may throw (${throwingExpressions.size} expressions) ──")
        throwingExpressions.forEach { (expression, count) -> println("$count  $expression") }
        val hardest = maxOf(pairs.hardestSteps, pairs.hardestCoverageSteps)
        assertTrue(hardest < Solver.STEP_LIMIT / HEADROOM, "the hardest question took $hardest steps, within $HEADROOM times of the limit ${Solver.STEP_LIMIT}")
    }

    // ── what runs through a marked form ──────────────────────────────────────

    /** The conditions of one kind: how many, how many run through a marked form, and which forms. */
    private class Tally(var all: Int = 0, var throughMarked: Int = 0, val marks: MutableMap<String, Int> = sortedMapOf()) {
        fun add(reasons: Set<UnknownReason>) {
            all++
            val marked = reasons.filter { reason -> reason.marked }
            if (marked.isNotEmpty()) throughMarked++
            marked.forEach { reason -> marks.merge(reason.label, 1, Int::plus) }
        }

        fun add(other: Tally) {
            all += other.all
            throughMarked += other.throughMarked
            other.marks.forEach { (label, count) -> marks.merge(label, count, Int::plus) }
        }

        override fun toString() = "$throughMarked of $all" + if (marks.isEmpty()) "" else " ${marks.entries.joinToString(", ") { (label, count) -> "$label $count" }}"
    }

    private class ConditionCounts(val rules: Tally = Tally(), val refinements: Tally = Tally(), val prohibitions: Tally = Tally()) {
        fun add(other: ConditionCounts) {
            rules.add(other.rules)
            refinements.add(other.refinements)
            prohibitions.add(other.prohibitions)
        }

        fun line() = "rule conditions $rules; refinement conditions $refinements; prohibitions $prohibitions"
    }

    private fun countMarked(model: Model, solver: RunningSolver): ConditionCounts {
        val counts = ConditionCounts()
        model.rules.values.forEach { rule -> counts.rules.add(reasonsMet(model, solver, rule.condition)) }
        model.refinements.values.forEach { refinement -> counts.refinements.add(reasonsMet(model, solver, refinement.expr)) }
        model.nevers.forEach { never -> counts.prohibitions.add(reasonsMet(model, solver, never.target)) }
        return counts
    }

    /** The reasons the translation wrote an unknown for [condition], on a record of each of its bases. */
    private fun reasonsMet(model: Model, solver: RunningSolver, condition: RefExpr): Set<UnknownReason> {
        val translation = ExpressionTranslation(model, solver.formulas)
        for (base in model.basesOfExpr(condition)) translation.membership(translation.subject(base), condition)
        translation.unknownsMet.filter { unknown -> unknown.reason == UnknownReason.FAILS_AT_RUN_TIME }
            .forEach { unknown -> throwingExpressions.merge("${unknown.scope}: ${unknown.expression}", 1, Int::plus) }
        return translation.unknownsMet.map { unknown -> unknown.reason }.toSet()
    }

    /** Each expression the translation wrote an unknown for because `eval` may throw there, with how often. */
    private val throwingExpressions = sortedMapOf<String, Int>()

    // ── pairs of rules ───────────────────────────────────────────────────────

    private class PairTally {
        var asked = 0
        var proven = 0
        var shownWrong = 0
        var couldNotTell = 0
        var notBuilt = 0
        var faults = mutableListOf<String>()
        val notProvenThrough = sortedMapOf<String, Int>()
        var notProven = 0
        var hardestSteps = 0L
        var hardestPair = ""
        var acrossBases = 0
        var coverageQuestions = 0
        var hardestCoverageSteps = 0L
        var hardestCoverage = ""
        var disjointToday = 0
        val disjointTodayNotProven = mutableListOf<String>()
        val provenNotDisjointToday = mutableListOf<String>()

        fun summary() = buildString {
            appendLine("asked $asked: proven exclusive $proven, shown to hold together $shownWrong, not proven $notProven")
            appendLine("    not proven, through: $notProvenThrough; the solver could not tell: $couldNotTell; example not built: $notBuilt; faults in Velle: ${faults.size} $faults")
            appendLine("today's provablyDisjoint calls $disjointToday of them disjoint; the solver does not prove ${disjointTodayNotProven.size}: $disjointTodayNotProven")
            appendLine("the solver proves ${provenNotDisjointToday.size} that today's code does not: $provenNotDisjointToday")
            appendLine("pairs of rules over different bases or a union, not asked: $acrossBases")
            appendLine("the hardest pairwise question took $hardestSteps steps ($hardestPair)")
            append("$coverageQuestions questions \"can a record meet none of the rules over its base?\"; the hardest took $hardestCoverageSteps steps ($hardestCoverage)")
        }
    }

    private fun askPairs(name: String, model: Model, solver: RunningSolver, tally: PairTally) {
        val validator = Validator(model).also { validator -> validator.run() }
        val questions = ConditionQuestions(model, solver)
        val rulesByBase = model.rules.values.groupBy { rule -> model.basesOfExpr(rule.condition).singleOrNull() }
        val allRules = model.rules.size
        val pairsOverOneBase = rulesByBase.filterKeys { base -> base != null }.values.sumOf { rules -> rules.size * (rules.size - 1) / 2 }
        tally.acrossBases += allRules * (allRules - 1) / 2 - pairsOverOneBase
        for ((base, rules) in rulesByBase) {
            if (base == null) continue
            for ((index, first) in rules.withIndex()) {
                for (second in rules.drop(index + 1)) askPair(name, base, first, second, questions, validator, tally)
            }
            askCoverage(name, base, rules, questions, tally)
        }
    }

    /** The shape of V18's question in stage 4, to measure the steps it takes: can a record meet none of [rules]? */
    private fun askCoverage(name: String, base: String, rules: List<RuleDecl>, questions: ConditionQuestions, tally: PairTally) {
        if (rules.size < 2) return
        val answered = questions.canAllHold(base, rules.map { rule -> Condition.Membership(velle.RefNot(rule.condition)) })
        tally.coverageQuestions++
        if (answered.steps > tally.hardestCoverageSteps) {
            tally.hardestCoverageSteps = answered.steps
            tally.hardestCoverage = "$name, the ${rules.size} rules over $base"
        }
    }

    private fun askPair(name: String, base: String, first: RuleDecl, second: RuleDecl, questions: ConditionQuestions, validator: Validator, tally: PairTally) {
        val label = "$name ${first.name} and ${second.name}"
        val answered = questions.canAllHold(base, listOf(Condition.Membership(first.condition), Condition.Membership(second.condition)))
        tally.asked++
        if (answered.steps > tally.hardestSteps) {
            tally.hardestSteps = answered.steps
            tally.hardestPair = label
        }
        val disjointToday = validator.provablyDisjoint(first, second)
        if (disjointToday) tally.disjointToday++
        val proven = answered.answer == ConditionAnswer.Proven
        if (disjointToday && !proven) tally.disjointTodayNotProven += "$label (${describe(answered.answer)})"
        if (proven && !disjointToday) tally.provenNotDisjointToday += label
        when (val answer = answered.answer) {
            ConditionAnswer.Proven -> tally.proven++
            is ConditionAnswer.ShownWrong -> tally.shownWrong++
            is ConditionAnswer.NotProven -> countNotProven(answer.reason, label, tally)
        }
    }

    private fun countNotProven(reason: NotProvenReason, label: String, tally: PairTally) {
        tally.notProven++
        when (reason) {
            NotProvenReason.SolverCouldNotTell -> tally.couldNotTell++
            is NotProvenReason.ExampleNotBuilt -> tally.notBuilt++
            is NotProvenReason.FaultInVelle -> tally.faults += label
            is NotProvenReason.ThroughUnknowns -> reason.unknowns.map { unknown -> unknown.reason.label }.toSet()
                .forEach { mark -> tally.notProvenThrough.merge(mark, 1, Int::plus) }
        }
    }

    private fun describe(answer: ConditionAnswer): String = when (answer) {
        ConditionAnswer.Proven -> "proven"
        is ConditionAnswer.ShownWrong -> "shown to hold together: ${answer.example.describedInWords(answer.example.subject.shape)}"
        is ConditionAnswer.NotProven -> when (val reason = answer.reason) {
            is NotProvenReason.ThroughUnknowns -> "not proven, through ${reason.unknowns.map { unknown -> "${unknown.reason.label} `${unknown.expression}`" }.toSet()}"
            else -> "not proven: $reason"
        }
    }

    // ── the specs ────────────────────────────────────────────────────────────

    private fun startedSolver(): RunningSolver = when (val start = Solver.start()) {
        is SolverStart.Started -> start.solver
        is SolverStart.CannotStart -> fail("the solver did not start on this machine: ${start.message}")
    }

    private fun validates(source: String): Boolean = runCatching { Validator.validate(source).isEmpty() }.getOrDefault(false)

    private fun exampleSystems(): List<Pair<String, String>> {
        val examples = repositoryRoot().resolve("examples")
        // every spec in each system's folder: `examples/partition-drift/` holds `partition_drift.velle`
        return Files.list(examples).use { directories -> directories.toList() }.sorted()
            .filter { directory -> Files.isDirectory(directory) }
            .flatMap { directory -> Files.list(directory).use { files -> files.toList() }.sorted() }
            .filter { spec -> spec.fileName.toString().endsWith(".velle") }
            .map { spec -> "examples/${spec.fileName}" to Files.readString(spec) }
    }

    private fun surveyFiles(): List<Pair<String, String>> {
        val survey = repositoryRoot().resolve("working-docs/examples/survey")
        return Files.list(survey).use { files -> files.toList() }.sorted()
            .filter { file -> file.fileName.toString().endsWith(".velle") }
            .map { file -> "survey/${file.fileName}" to Files.readString(file) }
    }

    private fun repositoryRoot(): Path {
        var directory: Path? = Path.of("").toAbsolutePath()
        while (directory != null && !Files.isDirectory(directory.resolve("examples"))) directory = directory.parent
        return directory ?: error("examples/ not found above the working directory")
    }

    private companion object {
        /** The hardest question must take less than this fraction of the step limit, so the limit has room. */
        const val HEADROOM = 10
    }
}
