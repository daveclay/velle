package velle.translation

import org.sosy_lab.java_smt.api.BooleanFormula
import org.sosy_lab.java_smt.api.FormulaManager
import velle.Access
import velle.Binary
import velle.Evaluator
import velle.Expr
import velle.FunCall
import velle.IfExpr
import velle.Interpolation
import velle.IsExpr
import velle.ListLit
import velle.Model
import velle.NotExpr
import velle.Parser
import velle.PathExpr
import velle.Printer
import velle.RefAnd
import velle.RefExpr
import velle.RefName
import velle.RefNot
import velle.RefOr
import velle.TextPiece
import velle.UnaryMinus
import velle.Value
import velle.VelleSystem
import velle.ext.Cents
import velle.solver.RunningSolver
import velle.solver.Satisfiability
import velle.solver.Solver
import velle.solver.SolverStart
import java.math.BigDecimal
import java.math.BigInteger
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * The comparison of the translation with `eval` (D3 of `working-docs/questions/OQ257-proofs-by-a-solver.md`, the first
 * check on the translation). Expressions are built at random from the forms the table does not mark
 * ([RandomExpressions]), and field values are chosen at random, absent ones among them. Each expression is run through
 * the real `eval`, and the solver is asked whether the expression's formula, with those field values fixed, can be
 * anything other than what `eval` said. Any "can" is a disagreement, and names the one case that is wrong.
 */
class TranslationMatchesEvalTest {

    private val model = Model(Parser.parse(RandomExpressions.SPEC))

    private fun startedSolver(): RunningSolver = when (val start = Solver.start()) {
        is SolverStart.Started -> start.solver
        is SolverStart.CannotStart -> fail("the solver did not start on this machine: ${start.message}")
    }

    /** What happened to the expressions for which `eval` threw, by what the translation did there. */
    private val throws = mutableMapOf<String, Int>()

    @Test
    fun `the translation agrees with eval on every expression built from the unmarked forms`() {
        val seed = System.getenv("VELLE_TRANSLATION_SEED")?.toLong() ?: SEED
        val random = Random(seed)
        val expressions = RandomExpressions(random)
        val disagreements = mutableListOf<String>()
        val formsSeen = mutableSetOf<String>()
        startedSolver().use { solver ->
            repeat(WORLDS) {
                val world = randomWorld(random)
                repeat(EXPRESSIONS_PER_WORLD) {
                    val kind = RandomExpressions.Kind.entries[random.nextInt(RandomExpressions.Kind.entries.size)]
                    val expression = expressions.of(kind, random.nextInt(0, 4))
                    formsSeen += formsIn(expression)
                    disagreement(solver, world, expression)?.let { found -> disagreements += found }
                }
                val condition = randomCondition(random, expressions)
                formsSeen += refFormsIn(condition)
                membershipDisagreement(solver, world, condition)?.let { found -> disagreements += found }
            }
        }
        println("seed $seed: ${WORLDS * EXPRESSIONS_PER_WORLD} expressions and $WORLDS conditions; where eval threw: $throws")
        assertTrue(disagreements.isEmpty(), "seed $seed, ${disagreements.size} disagreements:\n" + disagreements.take(10).joinToString("\n\n"))
        val missing = UNMARKED_FORMS - formsSeen
        assertTrue(missing.isEmpty(), "seed $seed: the generator built no expression with $missing")
    }

    // ── the world ────────────────────────────────────────────────────────────

    /** The field values of one `Thing` and one `Other`, and the clock. */
    private class World(val thing: Map<String, Value>, val other: Map<String, Value>, val now: Instant, val zone: ZoneId) {
        override fun toString() = "Thing $thing, Other $other, now $now in $zone"
    }

    private fun <T> Random.pick(vararg choices: T): T = choices[nextInt(choices.size)]

    private fun randomWorld(random: Random): World {
        fun <T : Value> sometimes(value: T): Value = if (random.nextInt(4) == 0) Value.VNone else value
        val startOfYear = Instant.parse("2026-01-01T00:00:00Z")
        val thing = mapOf(
            "a" to Value.VNum(BigDecimal(random.nextInt(-3, 13))),
            "d" to sometimes(Value.VNum(BigDecimal(random.pick("-1.5", "0", "2", "2.25", "10")))),
            "t" to sometimes(Value.VText(random.pick("", " ", "ab", "abc", "b", "clerk"))),
            "b" to sometimes(Value.VBool(random.nextBoolean())),
            "due" to sometimes(Value.VDate(LocalDate.parse("2026-01-01").plusDays(random.nextLong(-3, 4)))),
            "at" to sometimes(Value.VDateTime(startOfYear.plusSeconds(random.nextLong(0, 30) * 1800).plusMillis(random.pick(0L, 500L)))),
            "span" to sometimes(random.pick(Value.VDuration(1, "days"), Value.VDuration(36, "hours"), Value.VDuration(-2, "days"), Value.VDuration(90, "minutes"), Value.VDuration(2, "weeks"), Value.VDuration(0, "seconds"))),
            "clock" to sometimes(Value.VTime(LocalTime.of(random.nextInt(0, 24), random.pick(0, 30), 0, random.pick(0, 250_000_000)))),
            "role" to sometimes(Value.VExt(model.enums.getValue("Role"), random.pick("clerk", "manager"))),
            "other" to sometimes(Value.VRef(OTHER_NUMBER)),
            "price" to sometimes(priceOf(random)),
            "cost" to sometimes(priceOf(random)),
        )
        val other = mapOf(
            "n" to sometimes(Value.VNum(BigDecimal(random.nextInt(-2, 15)))),
            "label" to sometimes(Value.VText(random.pick("ab", "xyz"))),
        )
        val now = startOfYear.plusSeconds(random.nextLong(0, 48) * 1800)
        val zone = random.pick<ZoneId>(ZoneOffset.UTC, ZoneOffset.ofHours(10), ZoneOffset.ofHours(-9))
        return World(thing, other, now, zone)
    }

    private val priceType = model.registry["velle.test.Price"]!!

    /** A `Price` near the constants the generator writes, so comparisons fall either way. */
    private fun priceOf(random: Random): Value = Value.VExt(priceType, Cents(random.pick(-100L, 0L, 10L, 250L, 1000L, 1001L, 1100L)))

    /** The world's records made in a system of their own, as the replay makes an example's, and [read] run inside it. */
    private fun <T> inWorld(world: World, read: (VelleSystem, Long) -> T): T {
        val thing = ExampleRecord("Thing", BigInteger.valueOf(THING_NUMBER))
        val other = ExampleRecord("Other", BigInteger.valueOf(OTHER_NUMBER))
        val fields = mapOf(thing to world.thing.mapValues { (_, value) -> exampleValue(value, other) }, other to world.other.mapValues { (_, value) -> exampleValue(value, other) })
        val system = VelleSystem(model, startTime = world.now, zone = world.zone)
        return system.scope {
            val handles = Replay.madeRecords(system, Example(thing, fields, world.now, world.zone))
            read(system, handles.getValue(thing))
        }
    }

    private fun exampleValue(value: Value, other: ExampleRecord): ExampleValue = when (value) {
        Value.VNone -> ExampleValue.Absent
        is Value.VRef -> ExampleValue.ReferenceTo(other)
        else -> ExampleValue.Of(value)
    }

    // ── one expression ───────────────────────────────────────────────────────

    /** What `eval` said of an expression: a value, or the failure it threw. */
    private sealed interface Said {
        data class Gave(val value: Value) : Said
        data class Threw(val failure: Exception) : Said
    }

    private fun evaluated(world: World, expression: Expr): Said = inWorld(world) { system, thing ->
        try {
            val value = system.evaluator.eval(expression, Evaluator.Ctx("Thing", thing))
            Said.Gave(if (value is Value.VRef) Value.VRef(if (value.id == thing) THING_NUMBER else OTHER_NUMBER) else value)
        } catch (failure: Exception) {
            Said.Threw(failure)
        }
    }

    private fun disagreement(solver: RunningSolver, world: World, expression: Expr): String? {
        val said = evaluated(world, expression)
        val translation = ExpressionTranslation(model, solver.formulas)
        val subject = translation.subject("Thing")
        val term = translation.translate(expression, Place("Thing", subject))
        if (said is Said.Threw) {
            val what = if (translation.unknownsMet.isEmpty()) "no unknown written" else "an unknown written"
            throws.merge(what, 1, Int::plus)
            return if (translation.unknownsMet.isEmpty()) report(expression, world, "threw ${said.failure.message}", "a value with no unknown") else null
        }
        val value = (said as Said.Gave).value
        val fixed = fixedWorld(solver.formulas, translation, subject, world)
        val otherwise = solver.formulas.booleanFormulaManager.not(matches(solver.formulas, term, value))
        return when (val answer = solver.check(translation.facts + fixed + otherwise)) {
            Satisfiability.NeverHolds -> null
            Satisfiability.CouldNotTell -> report(expression, world, "gave $value", "could not tell")
            is Satisfiability.CanHold -> report(expression, world, "gave $value", "can be otherwise: ${answer.exampleValues}")
        }
    }

    private fun membershipDisagreement(solver: RunningSolver, world: World, condition: RefExpr): String? {
        val said = inWorld(world) { system, thing -> runCatching { system.evaluator.memberOfRefExpr(thing, condition) } }
        val translation = ExpressionTranslation(model, solver.formulas)
        val subject = translation.subject("Thing")
        val formula = translation.membership(subject, condition)
        val holds = said.getOrElse { failure ->
            throws.merge("membership", 1, Int::plus)
            return if (translation.unknownsMet.isEmpty()) "condition `${Printer.refExpr(condition)}`\n    on $world\n    eval threw ${failure.message}; the formula has no unknown" else null
        }
        val booleans = solver.formulas.booleanFormulaManager
        val otherwise = if (holds) booleans.not(formula) else formula
        val answer = solver.check(translation.facts + fixedWorld(solver.formulas, translation, subject, world) + otherwise)
        if (answer == Satisfiability.NeverHolds) return null
        return "condition `${Printer.refExpr(condition)}`\n    on $world\n    eval said $holds; the formula $answer"
    }

    private fun report(expression: Expr, world: World, evalSaid: String, formulaSaid: String) =
        "expression `${Printer.expr(expression)}`\n    on $world\n    eval $evalSaid; the formula $formulaSaid"

    /** The subject is the `Thing`, and every field the translation read is the world's value of it on the record its number names. */
    private fun fixedWorld(formulas: FormulaManager, translation: ExpressionTranslation, subject: RecordTerm, world: World): List<BooleanFormula> {
        val integers = formulas.integerFormulaManager
        val booleans = formulas.booleanFormulaManager
        val fixed = mutableListOf(integers.equal(subject.id, integers.makeNumber(THING_NUMBER)))
        for (read in translation.fieldReads) {
            val (number, fields) = if (read.owner == "Thing") THING_NUMBER to world.thing else OTHER_NUMBER to world.other
            val value = fields[read.field] ?: Value.VNone
            fixed += booleans.implication(integers.equal(read.record.id, integers.makeNumber(number)), matches(formulas, read.term, value))
        }
        for (constant in translation.constantsMet) {
            fixed += integers.equal(constant.code, integers.makeNumber((constant.value as Cents).cents))
        }
        if (translation.clockRead) fixed += matches(formulas, translation.now, Value.VDateTime(world.now))
        if (translation.todayRead) fixed += matches(formulas, translation.today, Value.VDate(world.now.atZone(world.zone).toLocalDate()))
        return fixed
    }

    /** The formula that [term] is [value]: absent when it is absent, and present with the same value otherwise. */
    private fun matches(formulas: FormulaManager, term: Term, value: Value): BooleanFormula {
        val booleans = formulas.booleanFormulaManager
        if (value == Value.VNone) return booleans.not(term.present)
        val same = sameValue(formulas, term, value) ?: return booleans.makeFalse()
        return booleans.and(term.present, same)
    }

    private fun sameValue(formulas: FormulaManager, term: Term, value: Value): BooleanFormula? {
        val rationals = formulas.rationalFormulaManager
        val strings = formulas.stringFormulaManager
        return when {
            term is NumberTerm && value is Value.VNum -> rationals.equal(term.value, rationals.makeNumber(value.v))
            term is TextTerm && value is Value.VText && term.words == null -> strings.equal(term.value, strings.makeString(value.v))
            term is TextTerm && value is Value.VExt && term.words != null -> strings.equal(term.value, strings.makeString(value.v as String))
            term is BooleanTerm && value is Value.VBool -> formulas.booleanFormulaManager.equivalence(term.value, formulas.booleanFormulaManager.makeBoolean(value.v))
            term is DateTerm && value is Value.VDate -> rationals.equal(term.days, rationals.makeNumber(value.v.toEpochDay()))
            term is DateTimeTerm && value is Value.VDateTime -> rationals.equal(term.seconds, rationals.makeNumber(secondsOf(value.v)))
            term is DurationTerm && value is Value.VDuration -> rationals.equal(term.seconds, rationals.makeNumber(value.seconds()))
            term is TimeTerm && value is Value.VTime -> rationals.equal(term.seconds, rationals.makeNumber(BigDecimal.valueOf(value.v.toNanoOfDay(), 9)))
            // a `Price`'s code is its cents, an order the type's own ordering keeps
            term is OpaqueTerm && value is Value.VExt && value.v is Cents ->
                formulas.integerFormulaManager.equal(term.code, formulas.integerFormulaManager.makeNumber((value.v as Cents).cents))
            term is RecordTerm && value is Value.VRef -> formulas.integerFormulaManager.equal(term.id, formulas.integerFormulaManager.makeNumber(value.id))
            else -> null
        }
    }

    private fun secondsOf(moment: Instant): BigDecimal = BigDecimal.valueOf(moment.epochSecond).add(BigDecimal.valueOf(moment.nano.toLong(), 9))

    // ── conditions and coverage ──────────────────────────────────────────────

    private fun randomCondition(random: Random, expressions: RandomExpressions): RefExpr {
        fun leaf(): RefExpr = RefName(random.pick("Thing", "Big", "Labelled", "Other"), if (random.nextBoolean()) expressions.condition(1) else null)
        return when (random.nextInt(4)) {
            0 -> RefAnd(leaf(), leaf())
            1 -> RefOr(leaf(), leaf())
            2 -> RefNot(leaf())
            else -> leaf()
        }
    }

    /** The names of the forms [expression] is built from, as the table names them. */
    private fun formsIn(expression: Expr): Set<String> {
        val own = when (expression) {
            is Binary -> setOf("Binary ${expression.op}") + (if (expression.op in ORDERINGS && readsAPrice(expression)) setOf("ordering of an ordered extension type") else emptySet())
            is IsExpr -> setOf("IsExpr ${expression.kind}")
            is FunCall -> setOf("FunCall ${expression.name}")
            is PathExpr -> setOf("PathExpr") + expression.segs.map { segment -> if (segment.viaQdot) "Seg ?." else "Seg ." } +
                (if (expression.root == "twice") setOf("derived field") else emptySet()) +
                (if (expression.root == "Big" || expression.root == "Labelled") setOf("refinement name") else emptySet())
            is Access -> setOf("Access") + expression.segs.map { segment -> if (segment.viaQdot) "Seg ?." else "Seg ." }
            else -> setOf(expression::class.simpleName!!)
        }
        return own + partsOf(expression).flatMap { part -> formsIn(part) }
    }

    private fun readsAPrice(comparison: Binary): Boolean =
        listOf(comparison.left, comparison.right).any { side -> side is PathExpr && (side.root == "price" || side.root == "cost") }

    private fun partsOf(expression: Expr): List<Expr> = when (expression) {
        is Binary -> listOf(expression.left, expression.right)
        is UnaryMinus -> listOf(expression.inner)
        is NotExpr -> listOf(expression.inner)
        is IfExpr -> listOf(expression.condition, expression.thenExpr, expression.elseExpr)
        is IsExpr -> listOf(expression.subject)
        is FunCall -> expression.args
        is Access -> listOf(expression.target)
        is ListLit -> expression.items
        is Interpolation -> expression.parts.filterIsInstance<TextPiece>().map { piece -> piece.expr }
        else -> emptyList()
    }

    private fun refFormsIn(condition: RefExpr): Set<String> = when (condition) {
        is RefName -> setOf("RefName") + (condition.where?.let { where -> formsIn(where) } ?: emptySet())
        is RefNot -> setOf("RefNot") + refFormsIn(condition.inner)
        is RefAnd -> setOf("RefAnd") + refFormsIn(condition.left) + refFormsIn(condition.right)
        is RefOr -> setOf("RefOr") + refFormsIn(condition.left) + refFormsIn(condition.right)
    }

    private companion object {
        const val SEED = 20261129L
        const val WORLDS = 1000
        const val EXPRESSIONS_PER_WORLD = 5
        const val THING_NUMBER = 1L
        const val OTHER_NUMBER = 2L

        /** Every form the table of expression forms does not mark, each of which the generator must have built. */
        val UNMARKED_FORMS = setOf(
            "IntLit", "DecLit", "TextLit", "Interpolation", "BoolLit", "NoneLit", "NowLit", "TodayLit", "DurationLit", "ListLit", "ValueLit",
            "PathExpr", "Seg .", "Seg ?.", "derived field", "refinement name", "UnaryMinus", "NotExpr", "IfExpr", "Access",
            "Binary and", "Binary or", "Binary ==", "Binary !=", "Binary <", "Binary <=", "Binary >", "Binary >=",
            "Binary +", "Binary -", "Binary *", "Binary in", "Binary contains", "Binary starts with", "Binary ends with",
            "IsExpr none", "IsExpr some", "IsExpr empty", "IsExpr notEmpty", "IsExpr refinement",
            "FunCall abs", "FunCall max", "FunCall min", "FunCall role",
            "FunCall weeks", "FunCall days", "FunCall hours", "FunCall minutes", "FunCall seconds",
            "FunCall weeksStarted", "FunCall daysStarted", "FunCall hoursStarted", "FunCall minutesStarted",
            "RefName", "RefAnd", "RefOr", "RefNot", "ordering of an ordered extension type",
        )
        val ORDERINGS = setOf("<", "<=", ">", ">=")
    }
}
