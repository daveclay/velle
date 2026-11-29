package velle.translation

import velle.Access
import velle.Binary
import velle.BoolLit
import velle.DecLit
import velle.DurationLit
import velle.Expr
import velle.FunCall
import velle.IfExpr
import velle.IntLit
import velle.Interpolation
import velle.IsExpr
import velle.ListLit
import velle.NoneLit
import velle.NotExpr
import velle.NowLit
import velle.PathExpr
import velle.Seg
import velle.TextLit
import velle.TextPiece
import velle.TextRun
import velle.TodayLit
import velle.UnaryMinus
import velle.Value
import velle.ValueLit
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import kotlin.random.Random

/**
 * Expressions built at random from the forms the table of expression forms does not mark, over the fields of
 * [RandomExpressions.SPEC]'s `Thing` and `Other`. Each kind of value has a builder; a builder picks a leaf when
 * the depth is spent and a compound form otherwise, handing its parts to the other builders, as the forms nest in a spec.
 */
internal class RandomExpressions(private val random: Random) {

    enum class Kind { NUMBER, TEXT, WORD, BOOLEAN, DATE, DATETIME, DURATION, TIME, RECORD, PRICE }

    fun of(kind: Kind, depth: Int): Expr = when (kind) {
        Kind.NUMBER -> number(depth)
        Kind.TEXT -> text(depth)
        Kind.WORD -> word(depth)
        Kind.BOOLEAN -> condition(depth)
        Kind.DATE -> date(depth)
        Kind.DATETIME -> dateTime(depth)
        Kind.DURATION -> duration(depth)
        Kind.TIME -> time(depth)
        Kind.RECORD -> record(depth)
        Kind.PRICE -> price(depth)
    }

    private fun <T> pick(vararg choices: T): T = choices[random.nextInt(choices.size)]

    private fun anyKind(): Kind = Kind.entries[random.nextInt(Kind.entries.size)]

    /**
     * Any kind but a `Price`. `eval` reads any number or text beside a `Price` through the type's literal reader, a
     * field as well as a constant, and the translation reads only a constant (a field beside one is M14), so a
     * comparison of two kinds keeps a `Price` out.
     */
    private fun anyKindButPrice(): Kind = Kind.entries.filter { kind -> kind != Kind.PRICE }.let { kinds -> kinds[random.nextInt(kinds.size)] }

    private fun orderedKind(): Kind = pick(Kind.NUMBER, Kind.DATE, Kind.DATETIME, Kind.DURATION, Kind.TIME, Kind.PRICE)

    private fun ifThen(depth: Int, kind: Kind): Expr = IfExpr(condition(depth - 1), of(kind, depth - 1), of(kind, depth - 1))

    private fun number(depth: Int): Expr {
        if (depth <= 0) return pick(
            IntLit(random.nextLong(-3, 13)), DecLit(pick("2.5", "-0.75", "0.1")), PathExpr("a"), PathExpr("d"), PathExpr("twice"),
            PathExpr("other", listOf(Seg("n", viaQdot = true))), NoneLit,
        )
        return when (random.nextInt(9)) {
            0 -> Binary(pick("+", "-"), number(depth - 1), number(depth - 1))
            1 -> Binary("*", number(depth - 1), IntLit(random.nextLong(-2, 4)))
            2 -> UnaryMinus(number(depth - 1))
            3 -> ifThen(depth, Kind.NUMBER)
            4 -> FunCall("abs", listOf(number(depth - 1)))
            5 -> FunCall(pick("max", "min"), List(random.nextInt(2, 4)) { number(depth - 1) })
            6 -> FunCall(pick("weeks", "days", "hours", "minutes", "seconds", "weeksStarted", "daysStarted", "hoursStarted", "minutesStarted"), listOf(duration(depth - 1)))
            7 -> Access(IfExpr(condition(depth - 1), PathExpr("other"), NoneLit), listOf(Seg("n", viaQdot = false)))
            else -> number(0)
        }
    }

    private fun text(depth: Int): Expr {
        if (depth <= 0) return pick(TextLit(pick("", " ", "ab", "abc", "b", "clerk")), PathExpr("t"), PathExpr("other", listOf(Seg("label", viaQdot = true))), NoneLit)
        return when (random.nextInt(3)) {
            0 -> Interpolation(listOf(TextRun(pick("x", "")), TextPiece(text(depth - 1)), TextRun(pick("", "!"))))
            1 -> ifThen(depth, Kind.TEXT)
            else -> text(0)
        }
    }

    private fun word(depth: Int): Expr {
        if (depth <= 0) return pick(PathExpr("role"), FunCall("role", listOf(text(0))))
        return if (random.nextBoolean()) ifThen(depth, Kind.WORD) else FunCall("role", listOf(text(depth - 1)))
    }

    private fun date(depth: Int): Expr {
        if (depth <= 0) return pick(PathExpr("due"), TodayLit, ValueLit(Value.VDate(LocalDate.parse("2026-01-02"))))
        return when (random.nextInt(4)) {
            0 -> Binary(pick("+", "-"), date(depth - 1), duration(depth - 1))
            1 -> ifThen(depth, Kind.DATE)
            2 -> FunCall(pick("max", "min"), listOf(date(depth - 1), date(depth - 1)))
            else -> date(0)
        }
    }

    private fun dateTime(depth: Int): Expr {
        if (depth <= 0) return pick(PathExpr("at"), NowLit, ValueLit(Value.VDateTime(Instant.parse("2026-01-01T10:00:00.5Z"))))
        return when (random.nextInt(3)) {
            0 -> Binary(pick("+", "-"), dateTime(depth - 1), duration(depth - 1))
            1 -> ifThen(depth, Kind.DATETIME)
            else -> dateTime(0)
        }
    }

    private fun duration(depth: Int): Expr {
        if (depth <= 0) return pick(
            PathExpr("span"), DurationLit(random.nextLong(-2, 4), pick("days", "weeks", "hours", "minutes", "seconds")),
        )
        return when (random.nextInt(7)) {
            0 -> Binary(pick("+", "-"), duration(depth - 1), duration(depth - 1))
            1 -> Binary("-", date(depth - 1), date(depth - 1))
            2 -> Binary("-", dateTime(depth - 1), dateTime(depth - 1))
            3 -> Binary("-", time(depth - 1), time(depth - 1))
            4 -> FunCall("abs", listOf(duration(depth - 1)))
            5 -> ifThen(depth, Kind.DURATION)
            else -> duration(0)
        }
    }

    private fun time(depth: Int): Expr {
        if (depth <= 0) return pick(PathExpr("clock"), ValueLit(Value.VTime(LocalTime.parse("10:30:00.25"))))
        return if (random.nextBoolean()) Binary(pick("+", "-"), time(depth - 1), duration(depth - 1)) else ifThen(depth, Kind.TIME)
    }

    /** A `Price`, the test extension type that declares an order: a field, or a choice between two. */
    private fun price(depth: Int): Expr {
        if (depth <= 0) return pick(PathExpr("price"), PathExpr("cost"), NoneLit)
        return if (random.nextBoolean()) ifThen(depth, Kind.PRICE) else price(0)
    }

    /** A number constant the type reads as a `Price`: whole, or in cents. */
    private fun priceConstant(): Expr = pick(IntLit(random.nextLong(-1, 12)), DecLit(pick("2.5", "0.1", "10.01", "-1.00")))

    /**
     * A record of one shape, `Other` or `Thing`. A choice between records of two shapes is M18, a marked form, so a
     * record expression keeps to the shape it starts with.
     */
    private fun record(depth: Int): Expr = recordOf(pick(PathExpr("other"), PathExpr("this")), depth)

    private fun recordOf(leaf: PathExpr, depth: Int): Expr =
        if (depth <= 0 || random.nextBoolean()) pick(leaf, NoneLit) else IfExpr(condition(depth - 1), recordOf(leaf, depth - 1), recordOf(leaf, depth - 1))

    fun condition(depth: Int): Expr {
        if (depth <= 0) return pick(BoolLit(random.nextBoolean()), PathExpr("b"), PathExpr("Big"), PathExpr("Labelled"), comparison(0))
        return when (random.nextInt(11)) {
            0 -> Binary(pick("and", "or"), condition(depth - 1), condition(depth - 1))
            1 -> NotExpr(condition(depth - 1))
            2 -> ifThen(depth, Kind.BOOLEAN)
            3 -> IsExpr(of(anyKind(), depth - 1), pick("none", "some"))
            4 -> IsExpr(text(depth - 1), pick("empty", "notEmpty"))
            5 -> IsExpr(record(depth - 1), "refinement", pick("Big", "Labelled", "Named"))
            6 -> membershipInList(depth)
            7 -> Binary(pick("contains", "starts with", "ends with"), text(depth - 1), text(depth - 1))
            else -> comparison(depth)
        }
    }

    private fun membershipInList(depth: Int): Expr {
        val kind = pick(Kind.NUMBER, Kind.TEXT, Kind.WORD)
        val items = List(random.nextInt(1, 4)) { if (kind == Kind.WORD) TextLit(pick("clerk", "manager")) else of(kind, 0) }
        return Binary("in", of(kind, depth - 1), ListLit(items))
    }

    private fun comparison(depth: Int): Expr {
        val operator = pick("==", "!=", "<", "<=", ">", ">=")
        return when (random.nextInt(7)) {
            // an ordered extension value beside a number constant, which the type reads as one of its own
            6 -> if (random.nextBoolean()) Binary(operator, price(depth - 1), priceConstant()) else Binary(operator, priceConstant(), price(depth - 1))
            // a constant beside a value of another type, read as that type
            0 -> Binary(pick("==", "!="), word(depth - 1), TextLit(pick("clerk", "manager", "boss")))
            1 -> Binary(operator, date(depth - 1), TextLit(pick("2026-01-01", "2026-01-03")))
            2 -> Binary(operator, time(depth - 1), TextLit(pick("09:00", "12:00")))
            3 -> Binary(pick("==", "!="), of(anyKindButPrice(), depth - 1), of(anyKindButPrice(), depth - 1))
            else -> {
                val kind = if (operator == "==" || operator == "!=") anyKind() else orderedKind()
                Binary(operator, of(kind, depth - 1), of(kind, depth - 1))
            }
        }
    }

    companion object {
        /** The spec the expressions are read on: one field of each type, an optional reference, a derived field, and three refinements. */
        val SPEC = """
            uses velle.test.Price
            Role is one of "clerk", "manager"
            act Other { n: integer?, label: text? }
            shape Named = Other where label is some
            act Thing {
                a: integer
                d: decimal?
                t: text?
                b: boolean?
                due: Date?
                at: DateTime?
                span: duration?
                clock: time?
                role: Role?
                other: one Other?
                price: Price?
                cost: Price?
                twice: integer = a * 2
            }
            shape Big = Thing where a > 10
            shape Labelled = Thing where other?.label is some
        """.trimIndent()
    }
}
