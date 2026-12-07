package velle.translation

import org.sosy_lab.java_smt.api.BooleanFormula
import org.sosy_lab.java_smt.api.Formula
import org.sosy_lab.java_smt.api.FormulaManager
import org.sosy_lab.java_smt.api.FormulaType
import org.sosy_lab.java_smt.api.NumeralFormula.IntegerFormula
import org.sosy_lab.java_smt.api.NumeralFormula.RationalFormula
import org.sosy_lab.java_smt.api.StringFormula
import velle.Access
import velle.AggCall
import velle.Binary
import velle.BoolLit
import velle.DecLit
import velle.DurationLit
import velle.EmptyLit
import velle.EnumReader
import velle.EnumType
import velle.ExistsExpr
import velle.Expr
import velle.FunCall
import velle.FunctionResolver
import velle.IfExpr
import velle.IntLit
import velle.Interpolation
import velle.IsExpr
import velle.ListLit
import velle.MemberInfo
import velle.Model
import velle.NoneLit
import velle.NotExpr
import velle.NowLit
import velle.PathExpr
import velle.Printer
import velle.RefAnd
import velle.RefExpr
import velle.RefLit
import velle.RefName
import velle.RefNot
import velle.RefOr
import velle.Seg
import velle.SetExpr
import velle.ShapeForSource
import velle.SingularFor
import velle.TextLit
import velle.TextPiece
import velle.TextRun
import velle.TodayLit
import velle.UnaryMinus
import velle.VType
import velle.Value
import velle.ValueLit
import velle.WalkExpr
import velle.ext.builtin.Abs
import velle.ext.builtin.DatePart
import velle.ext.builtin.Length
import velle.ext.builtin.Lowercase
import velle.ext.builtin.Max
import velle.ext.builtin.Min
import velle.ext.builtin.SpanInUnits
import velle.ext.builtin.TextReader
import velle.ext.builtin.TimePart
import velle.ext.builtin.Trim
import velle.ext.builtin.Uppercase
import velle.readLiteral
import velle.canonicalAny
import velle.equalAny
import velle.orderingOrNull
import velle.LiteralRead
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID

/**
 * Where an expression is read: on [record], in [scope] (a shape or a refinement), as `eval`'s `Ctx(scope, id)`.
 * [thisRecord] is the record `this` names, as `eval`'s `subjectId`: [record] itself, except inside the `where` of a
 * collection, whose bare names read the element and whose `this` reads the record outside.
 */
data class Place(val scope: String, val record: RecordTerm, val thisRecord: RecordTerm = record)

/**
 * How the state after a rule's body is read: a stored field, and a form the solver cannot decide, each in terms of
 * the state before the body ([velle.translation.StateAfterTheBody]). A translation with none reads the state as it is.
 */
interface StateAfter {
    /** The value of the stored field [declared] of [record] after the body. */
    fun storedField(record: RecordTerm, declared: MemberInfo): Term

    /**
     * The value after the body of the marked form [expression] at [place], printed [printed], of [type]; null when
     * nothing is known of it, and it is then a fresh unknown.
     */
    fun markedForm(reason: UnknownReason, expression: Expr, printed: String, place: Place, type: VType?): Term?

    /**
     * How many records [collection] holds after the body, where [expression] at [place], printed [printed], reads it;
     * null when nothing is known of it, and it is then a fresh unknown.
     */
    fun count(collection: CollectionRead, expression: Expr, printed: String, place: Place): NumberTerm?
}

/** A collection a translation counted, with how many records it holds in the state the translation reads. */
class CountedCollection(val collection: CollectionRead, val count: NumberTerm)

/** A constant of an extension type, a `uuid`, or `bytes` the translation wrote: [value] is the type's own value, [code] stands for it. */
data class OpaqueConstant(val typeName: String, val value: Any, val code: IntegerFormula)

/** A marked form [expression] read at [place], of [type], which became the unknown of [reason]. */
data class MarkedRead(val reason: UnknownReason, val expression: Expr, val place: Place, val type: VType?)

/** A marked form read in some state, with the value the translation gave it there. */
data class MarkedValue(val read: MarkedRead, val value: Term)

/** One field the translation read, so an example can say what the solver chose for it. */
data class FieldRead(val owner: String, val field: String, val record: RecordTerm, val type: VType, val term: Term)

/**
 * One captured value the translation read, [name] of the refinement [refinement], so an example can say what the
 * solver chose for it. The solver chooses it freely ([UnknownReason.CAPTURED_VALUE]).
 */
data class CapturedRead(val refinement: String, val name: String, val record: RecordTerm, val type: VType, val term: Term)

/**
 * One value an example may put among the values the `many` field [field] of [record] holds, such as `options: many
 * text`: [value], which is among them in the example exactly when [isPut] and it is there.
 */
class ValuePut(val owner: String, val field: String, val type: VType.CollS, val record: RecordTerm, val value: Term, val isPut: BooleanFormula)

/**
 * The translation of Velle's expressions into formulas for the solver: one case for each expression form of
 * `compiler/src/main/kotlin/velle/Ast.kt`, each translating its own piece and handing its parts to the other cases,
 * as `eval` in `compiler/src/main/kotlin/velle/Evaluator.kt` does. It makes no judgement about what an expression
 * is. What each form becomes is its case below; `wiki/Normative/checks.md` V9 says in words which forms are followed
 * and which become an unknown ([UnknownReason]). One translation serves one question, so the same expression read on the same record becomes the same
 * unknown in every condition of that question.
 */
class ExpressionTranslation(
    private val model: Model,
    internal val formulas: FormulaManager,
    /** How the state after a rule's body is read; null for the state as it is. */
    private val stateAfter: StateAfter? = null,
    /** The translation whose `now` and `today` this one reads: one commit reads one clock. */
    private val clockOf: ExpressionTranslation? = null,
    /** Put before the name of every function this translation declares, so two translations of one question never share one. */
    private val namePrefix: String = "",
) {
    private val arithmetic = Arithmetic(formulas)
    internal val booleans = formulas.booleanFormulaManager
    private val rationals = formulas.rationalFormulaManager
    internal val integers = formulas.integerFormulaManager
    private val strings = formulas.stringFormulaManager
    private val functions = formulas.ufManager

    /** What always holds of the formulas written: whole numbers are whole, a `count` is not negative, and the like. */
    val facts = mutableListOf<BooleanFormula>()

    /** Every unknown written, with why. */
    val unknownsMet = linkedSetOf<UnknownMet>()

    /** Every field read, in the order read. */
    val fieldReads = mutableListOf<FieldRead>()

    /** Every captured value read of the state as it is, in the order read; none in a state after a body. */
    val capturedReads = mutableListOf<CapturedRead>()

    /**
     * Every value an example may put among the values a `many` field holds, in the order noted. The search for an
     * example notes them ([ValuesOfAnExample]); the translation itself notes none.
     */
    val valuesPut = mutableListOf<ValuePut>()

    /** Every marked form read, with where it was read, in a translation of the state as it is; none in a state after a body. */
    val markedReads = mutableListOf<MarkedRead>()

    /** Every marked form read in the state this translation reads, the state after a body included, with what it became. */
    val markedValues = mutableListOf<MarkedValue>()

    /** Every record named, the subject first. A record named for a collection ([recordsHeld]), and a record read from one, is not among them. */
    val records = mutableListOf<RecordTerm>()

    /** Whether any expression read `now`, or `today`, which is read from it. */
    var clockRead = false
        private set

    /** Whether any expression read `today`. */
    var todayRead = false
        private set

    /**
     * Every collection counted in the state this translation reads, in the order first counted. `exists`, `is empty`,
     * `is not empty`, and `count` over one collection are read from its one count, and `is held` from the counts of
     * the collections that can hold the record.
     */
    val countedCollections = mutableListOf<CountedCollection>()

    /** Whether this translation reads the state after a rule's body, and not the state as it is. */
    val readsAStateAfter: Boolean get() = stateAfter != null

    private val unknownNames = mutableMapOf<String, String>()
    private val countFunctions = mutableMapOf<String, String>()
    private val countsByName = mutableMapOf<Pair<String, List<String>>, NumberTerm>()
    private val opaqueConstants = mutableMapOf<Pair<String, String>, OpaqueConstant>()

    /** Every constant of an extension type, a `uuid`, or `bytes` written, with the value it stands for. */
    val constantsMet: List<OpaqueConstant> get() = opaqueConstants.values.toList()
    private var depth = 0

    /**
     * Every record named for a collection that holds one record or more ([nameARecordHeld]), in the order named. Each
     * is there exactly when its collection's count is one or more. They are kept apart from [records], so that what
     * is worked out over every pair of the records named is not worked out over them, and so that an example is
     * built of the same records with them as without.
     */
    val recordsHeld = mutableListOf<RecordTerm>()

    /** Whether no record is named for a collection counted now (the function [namingNoRecordHeld] sets it). */
    private var noRecordIsNamedNow = false

    /** The number of each record of [recordsHeld], and of each record read from one of them through a reference or a selection. */
    private val numbersReadFromARecordHeld = mutableSetOf<IntegerFormula>()

    /**
     * Whether [record] is one of [recordsHeld] or is read from one. Such a record is there only when its collection
     * holds a record, so an example leaves it out, and names the records of a collection as it does without it.
     */
    fun isReadFromARecordHeld(record: RecordTerm): Boolean = record.id in numbersReadFromARecordHeld

    private val ownNow: DateTimeTerm by lazy {
        clockRead = true
        DateTimeTerm(arithmetic.yes, rationals.makeVariable("now"))
    }

    val now: DateTimeTerm get() = clockOf?.now ?: ownNow

    val today: DateTerm get() = clockOf?.today ?: ownToday

    /** `today` is the date of [now] in some zone, and a zone is at most 18 hours from UTC (`java.time.ZoneOffset`). */
    private val ownToday: DateTerm by lazy {
        val days = rationals.makeVariable("today")
        val dayStarts = rationals.multiply(days, arithmetic.number(SECONDS_PER_DAY))
        facts += arithmetic.isWhole(days)
        facts += rationals.lessOrEquals(rationals.subtract(dayStarts, arithmetic.number(MOST_ZONE_OFFSET)), now.seconds)
        facts += rationals.lessThan(now.seconds, rationals.add(dayStarts, arithmetic.number(SECONDS_PER_DAY + MOST_ZONE_OFFSET)))
        todayRead = true
        DateTerm(arithmetic.yes, days)
    }

    /** The record a question is about, of the base shape [shape]. */
    fun subject(shape: String): RecordTerm =
        RecordTerm(arithmetic.yes, integers.makeVariable("this"), shape).also { record -> records += record }

    // ── conditions ───────────────────────────────────────────────────────────

    /** Whether [record] meets [condition], as `memberOfRefExpr` decides it. */
    fun membership(record: RecordTerm, condition: RefExpr): BooleanFormula = when (condition) {
        is RefName -> memberOfName(record, condition)
        is RefNot -> arithmetic.not(membership(record, condition.inner))
        is RefAnd -> arithmetic.and(membership(record, condition.left), membership(record, condition.right))
        is RefOr -> arithmetic.or(membership(record, condition.left), membership(record, condition.right))
    }

    /** Whether [expression] holds at [place], as `truthy(eval(...))` decides it: absent is false. */
    fun predicate(expression: Expr, place: Place): BooleanFormula = truth(translate(expression, place), expression, place)

    private fun memberOfName(record: RecordTerm, condition: RefName): BooleanFormula {
        val ofTheShape = shapeMembership(record, condition.name)
        val where = condition.where ?: return ofTheShape
        return arithmetic.and(ofTheShape, predicate(where, Place(condition.name, record)))
    }

    private fun shapeMembership(record: RecordTerm, name: String): BooleanFormula {
        val concrete = concreteShape(record)
            ?: return booleanUnknown(UnknownReason.UNION_RECORD, "is $name", Place(record.shape, record))
        if (name in model.shapes) return if (concrete == name) arithmetic.yes else arithmetic.no
        val refinement = model.refinements[name]
            ?: return booleanUnknown(UnknownReason.FAILS_AT_RUN_TIME, "is $name", Place(record.shape, record))
        if (concrete !in model.basesOf(name)) return arithmetic.no
        return guarded("is $name", Place(name, record)) { membership(record, refinement.expr) }
    }

    /** Whether the number [count] is one or more. */
    fun atLeastOne(count: NumberTerm): BooleanFormula = rationals.greaterOrEquals(count.value, arithmetic.number(java.math.BigDecimal.ONE))

    /** The record's own shape, when its static type names one; null for a union of shapes. */
    private fun concreteShape(record: RecordTerm): String? = when {
        record.shape in model.shapes && record.shape !in model.sharedShapes -> record.shape
        record.shape in model.shapes || record.shape in model.refinements -> model.baseOf(record.shape)
        // a record chosen between two shapes, `if c then this else other`
        else -> null
    }

    /** A refinement or a derived field read inside itself is refused by V14's cycle checks; here it stops as an unknown. */
    private fun guarded(printed: String, place: Place, translateInside: () -> BooleanFormula): BooleanFormula {
        if (depth > MOST_NESTED_READS) return booleanUnknown(UnknownReason.FAILS_AT_RUN_TIME, printed, place)
        depth++
        try { return translateInside() } finally { depth-- }
    }

    private fun truth(term: Term, expression: Expr, place: Place): BooleanFormula = when (term) {
        is BooleanTerm -> arithmetic.and(term.present, term.value)
        is AbsentTerm -> arithmetic.no
        // `truthy` throws on a present value that is not a boolean
        else -> arithmetic.and(term.present, booleanUnknown(UnknownReason.FAILS_AT_RUN_TIME, Printer.expr(expression), place))
    }

    // ── the expression forms ─────────────────────────────────────────────────

    /** The formula of [expression] at [place]: one case per form, with no `else`, so a form added later cannot be forgotten. */
    fun translate(expression: Expr, place: Place): Term = when (expression) {
        is IntLit -> NumberTerm(arithmetic.yes, arithmetic.number(expression.value))
        is DecLit -> NumberTerm(arithmetic.yes, arithmetic.number(BigDecimal(expression.text)))
        is TextLit -> TextTerm(arithmetic.yes, strings.makeString(expression.value))
        is Interpolation -> interpolation(expression, place)
        is BoolLit -> BooleanTerm(arithmetic.yes, booleans.makeBoolean(expression.value))
        NoneLit -> AbsentTerm(arithmetic.no)
        EmptyLit -> CollectionTerm(arithmetic.yes)
        NowLit -> now
        TodayLit -> today
        is DurationLit -> durationLiteral(expression, place)
        is ListLit -> CollectionTerm(arithmetic.yes)
        is ValueLit -> constantOfValue(expression.value) ?: unknown(UnknownReason.QUERY_RECORD, expression, place)
        is RefLit -> unknown(UnknownReason.QUERY_RECORD, expression, place)
        is PathExpr -> path(expression, place)
        is UnaryMinus -> negation(expression, place)
        is Binary -> binary(expression, place)
        is NotExpr -> BooleanTerm(arithmetic.yes, arithmetic.not(predicate(expression.inner, place)))
        is IfExpr -> choose(predicate(expression.condition, place), translate(expression.thenExpr, place), translate(expression.elseExpr, place), expression, place)
        is IsExpr -> isTest(expression, place)
        is ExistsExpr -> unknown(UnknownReason.EXISTS, expression, place, VType.Bool)
        is AggCall -> aggregate(expression, place)
        is FunCall -> call(expression, place)
        is SingularFor -> singularFor(expression, place)
        is Access -> access(expression, place)
        is SetExpr -> unknown(UnknownReason.COLLECTION, expression, place)
        is WalkExpr -> unknown(UnknownReason.WALK, expression, place)
        is ShapeForSource -> failing(expression, place)
    }

    /**
     * `(Shape for x)`: an unknown record (M7), with the one fact `evalSingularFor` makes true of it: when it is present,
     * `x` is present and the record's one reference field of `x`'s type holds `x` (`instancesReferencing`).
     */
    private fun singularFor(expression: SingularFor, place: Place): Term {
        val selected = unknown(UnknownReason.SELECTED_RECORD, expression, place)
        if (selected !is RecordTerm) return selected
        val target = translate(expression.forExpr, place) as? RecordTerm ?: return selected
        val targetShape = concreteShape(target) ?: return selected
        val field = model.typeMatchedFields(expression.shape, targetShape).singleOrNull() ?: return selected
        val held = memberOnAnyScope(selected, field, place) as? RecordTerm ?: return selected
        val linked = arithmetic.and(arithmetic.and(target.present, held.present), integers.equal(held.id, target.id))
        facts += booleans.implication(selected.present, linked)
        return selected
    }

    private fun durationLiteral(expression: DurationLit, place: Place): Term {
        val secondsPerUnit = runCatching { Value.VDuration.unitSeconds(expression.unit) }.getOrNull()
            ?: return failing(expression, place)
        return DurationTerm(arithmetic.yes, arithmetic.number(expression.amount * secondsPerUnit), expression.unit)
    }

    private fun interpolation(expression: Interpolation, place: Place): Term {
        var present = arithmetic.yes
        val parts = mutableListOf<StringFormula>()
        for (part in expression.parts) {
            when (part) {
                is TextRun -> parts += strings.makeString(part.text)
                is TextPiece -> {
                    val piece = translate(part.expr, place)
                    if (piece is AbsentTerm) return AbsentTerm(arithmetic.no)
                    if (piece !is TextTerm) return unknown(UnknownReason.TEXT_WITH_OTHER_PIECE, expression, place, VType.Optional(VType.Text))
                    present = arithmetic.and(present, piece.present)
                    parts += piece.value
                }
            }
        }
        return TextTerm(present, if (parts.isEmpty()) strings.makeString("") else strings.concat(parts))
    }

    private fun negation(expression: UnaryMinus, place: Place): Term {
        val inner = translate(expression.inner, place)
        if (inner !is NumberTerm) return failing(expression, place)
        return orFailing(inner.present, NumberTerm(arithmetic.yes, rationals.negate(inner.value)), expression, place)
    }

    // ── paths ────────────────────────────────────────────────────────────────

    private fun path(expression: PathExpr, place: Place): Term {
        val root = when {
            expression.root == "this" -> place.thisRecord
            // a bare shape or refinement name tests the record it is read on; `eval` reads nothing after it
            expression.root in model.refinements || expression.root in model.shapes ->
                return BooleanTerm(arithmetic.yes, shapeMembershipWithin(place.record, expression.root))
            else -> member(place.record, place.scope, expression.root, place)
        }
        var term: Term = root
        for ((index, segment) in expression.segs.withIndex()) {
            term = step(term, segment, PathExpr(expression.root, expression.segs.take(index + 1)), place)
        }
        return term
    }

    private fun shapeMembershipWithin(record: RecordTerm, name: String): BooleanFormula = memberOfName(record, RefName(name))

    /** A member of [record] read in [scope], as `readMember` reads it. */
    private fun member(record: RecordTerm, scope: String, name: String, place: Place): Term {
        val declared = model.membersOf(scope)[name] ?: return memberOnAnyScope(record, name, place)
        return resolved(record, declared, place)
    }

    /** A member of [record] read on its own shape, as `readMemberAnyScope` reads it: a refinement's member only while the record is in it. */
    private fun memberOnAnyScope(record: RecordTerm, name: String, place: Place): Term {
        val concrete = concreteShape(record)
            ?: return unknown(UnknownReason.UNION_RECORD, "${record.shape}.$name", place, null)
        model.membersOf(concrete)[name]?.let { declared -> return resolved(record, declared, place) }
        val candidates = model.refinements.values.filter { refinement -> concrete in model.basesOf(refinement.name) }
            .mapNotNull { refinement -> refinement.members.filterIsInstance<velle.DerivedProp>().find { property -> property.name == name }?.let { property -> refinement.name to property } }
        var term: Term = failing("$concrete.$name", place, null)
        for ((refinementName, property) in candidates.reversed()) {
            val read = if (property.captured) unknown(UnknownReason.CAPTURED_VALUE, "$refinementName.$name", Place(refinementName, record), null)
            else translate(property.expr, Place(refinementName, record))
            term = choose(shapeMembershipWithin(record, refinementName), read, term, PathExpr(name), place)
        }
        return term
    }

    private fun resolved(record: RecordTerm, declared: MemberInfo, place: Place): Term {
        val readAt = Place(declared.owner, record)
        return when {
            declared.name == "id" -> RecordTerm(arithmetic.yes, record.id, record.shape)
            declared.captured -> unknown(UnknownReason.CAPTURED_VALUE, "${declared.owner}.${declared.name}", readAt, declared.type)
                .also { captured -> if (stateAfter == null) capturedReads += CapturedRead(declared.owner, declared.name, record, declared.type, captured) }
            declared.derived != null -> derived(declared, record, readAt)
            declared.inverse != null -> CollectionTerm(arithmetic.yes)
            declared.type is VType.Coll || declared.type is VType.CollS -> CollectionTerm(arithmetic.yes)
            else -> storedField(record, declared)
        }
    }

    private fun derived(declared: MemberInfo, record: RecordTerm, readAt: Place): Term {
        val property = declared.derived!!
        if (isRegex(declared.type)) return unknown(UnknownReason.EXTENSION, "${declared.owner}.${declared.name}", readAt, declared.type)
        if (depth > MOST_NESTED_READS) return failing("${declared.owner}.${declared.name}", readAt, declared.type)
        depth++
        try { return translate(property.expr, readAt) } finally { depth-- }
    }

    private fun isRegex(type: VType): Boolean =
        ((type as? VType.Optional)?.inner ?: type) == VType.Ext(velle.ext.builtin.RegexType.QUALIFIED_NAME)

    /** A stored field: as the state after a rule's body has it, when this translation reads that state. */
    private fun storedField(record: RecordTerm, declared: MemberInfo): Term =
        stateAfter?.storedField(record, declared) ?: storedFieldAsItIs(record, declared)

    /**
     * A stored field as the state this translation reads has it: the state after a body when it reads one, else the
     * state as it is. The state after a later body reads the state before it through this, so that several bodies in
     * a row each read what the one before left.
     */
    fun storedFieldInThisState(record: RecordTerm, declared: MemberInfo): Term = storedField(record, declared)

    /** A stored field as the state has it: the field's function applied to the record's number. Required fields are present. */
    fun storedFieldAsItIs(record: RecordTerm, declared: MemberInfo): Term {
        val owner = concreteShape(record) ?: declared.owner
        val required = declared.stored && declared.type !is VType.Optional
        val type = if (required) declared.type else optional(declared.type)
        val term = termOfType(type, "$owner.${declared.name}", listOf(record.id))
        fieldReads += FieldRead(owner, declared.name, record, declared.type, term)
        return term
    }

    private fun optional(type: VType): VType = if (type is VType.Optional) type else VType.Optional(type)

    /** One `.name` or `?.name` after [term], as `access` reads it; [prefix] is the path so far, for the unknowns. */
    private fun step(term: Term, segment: Seg, prefix: Expr, place: Place): Term {
        fun whenAbsent(): Term = if (segment.viaQdot) AbsentTerm(arithmetic.no) else failing(prefix, place)
        return when {
            term is AbsentTerm -> whenAbsent()
            booleans.isTrue(term.present) && term is RecordTerm -> memberOnAnyScope(term, segment.name, place)
            term is RecordTerm -> choose(term.present, memberOnAnyScope(term, segment.name, place), whenAbsent(), prefix, place)
            else -> choose(term.present, failing(prefix, place), whenAbsent(), prefix, place)
        }
    }

    private fun access(expression: Access, place: Place): Term {
        var term = translate(expression.target, place)
        for ((index, segment) in expression.segs.withIndex()) {
            val prefix = Access(expression.target, expression.segs.take(index + 1))
            // a dot on a selection that matched nothing reads the rest as absent, as after `?.`
            term = choose(term.present, step(term, Seg(segment.name, viaQdot = true), prefix, place), AbsentTerm(arithmetic.no), prefix, place)
        }
        return term
    }

    // ── operators ────────────────────────────────────────────────────────────

    private fun binary(expression: Binary, place: Place): Term = when (expression.op) {
        "and" -> BooleanTerm(arithmetic.yes, arithmetic.and(predicate(expression.left, place), predicate(expression.right, place)))
        "or" -> BooleanTerm(arithmetic.yes, arithmetic.or(predicate(expression.left, place), predicate(expression.right, place)))
        "==", "!=" -> equality(expression, place)
        "<", "<=", ">", ">=" -> ordering(expression, place)
        "+", "-" -> sumOrDifference(expression, place)
        "*" -> product(expression, place)
        "/", "%" -> quotient(expression, place)
        "in" -> membershipIn(expression, place)
        "contains", "starts with", "ends with" -> textOperator(expression, place)
        "like", "matches" -> unknown(UnknownReason.TEXT_PATTERN, expression, place, VType.Bool)
        else -> failing(expression, place)
    }

    /** The two sides of a comparison, a constant beside a value of another type read as that type, as `unify` does. */
    private class Operands(val left: Term, val right: Term, val unknownReason: UnknownReason? = null)

    private fun comparedOperands(expression: Binary, place: Place): Operands {
        val left = translate(expression.left, place)
        val right = translate(expression.right, place)
        val leftConstant = FunctionResolver.isConstant(expression.left)
        val rightConstant = FunctionResolver.isConstant(expression.right)
        return when {
            isConstantForm(right) && !isConstantForm(left) -> readBeside(left, right, rightConstant, expression.right)?.let { read -> Operands(left, read) }
            isConstantForm(left) && !isConstantForm(right) -> readBeside(right, left, leftConstant, expression.left)?.let { read -> Operands(read, right) }
            else -> Operands(left, right)
        } ?: Operands(left, right, readingReason(if (isConstantForm(right) && !isConstantForm(left)) left else right))
    }

    /** A number or a plain text: the two forms `unify` reads as the other side's type. */
    private fun isConstantForm(term: Term): Boolean = term is NumberTerm || (term is TextTerm && term.words == null)

    /**
     * [constantForm] read as the type of [typed], as `unify` reads it at run time: unchanged beside a record, a
     * collection, or an absent value, and through the type's literal reader beside anything else. Null when the
     * reading is not one the translation can do: a field rather than a literal, or a reading that throws.
     */
    private fun readBeside(typed: Term, constantForm: Term, isLiteral: Boolean, literal: Expr): Term? {
        if (typed is RecordTerm || typed is CollectionTerm || typed is AbsentTerm) return constantForm
        if (!isLiteral) return null
        val type = registeredTypeOf(typed) ?: return null
        val read = when (constantForm) {
            is NumberTerm -> type.readLiteral(literalNumber(literal), null)
            else -> type.readLiteral(null, (literal as? TextLit)?.value ?: return null)
        }
        val value = (read as? LiteralRead.Ok)?.value ?: return null
        return constantOfRaw(value, type)
    }

    private fun readingReason(typed: Term): UnknownReason = when {
        typed is OpaqueTerm && typed.typeName !in BUILTIN_OPAQUE -> UnknownReason.EXTENSION
        else -> UnknownReason.FAILS_AT_RUN_TIME
    }

    private fun literalNumber(literal: Expr): BigDecimal? = when (literal) {
        is IntLit -> BigDecimal(literal.value)
        is DecLit -> BigDecimal(literal.text)
        is UnaryMinus -> literalNumber(literal.inner)?.negate()
        else -> null
    }

    private fun registeredTypeOf(term: Term): velle.ext.VelleType<*>? = when (term) {
        is BooleanTerm -> model.registry.typeFor(VType.Bool)
        is DateTerm -> model.registry.typeFor(VType.DateT)
        is DateTimeTerm -> model.registry.typeFor(VType.DateTimeT)
        is DurationTerm -> model.registry.typeFor(VType.DurationT)
        is TimeTerm -> model.registry.typeFor(VType.TimeT)
        is TextTerm -> term.words
        is OpaqueTerm -> when (term.typeName) {
            "uuid" -> model.registry.typeFor(VType.UuidT)
            "bytes" -> model.registry.typeFor(VType.BytesT)
            UNTYPED -> null
            else -> model.registry[term.typeName]
        }
        else -> null
    }

    private fun equality(expression: Binary, place: Place): Term {
        val operands = comparedOperands(expression, place)
        // `unify` reads a constant only beside a present value; beside an absent one the two are simply unequal
        val equal = operands.unknownReason?.let { reason -> readingUnknown(reason, operands, expression, place) }
            ?: equal(operands.left, operands.right)
            ?: booleanUnknown(equalityReason(operands.left, operands.right), Printer.expr(expression), place)
        return BooleanTerm(arithmetic.yes, if (expression.op == "==") equal else arithmetic.not(equal))
    }

    private fun readingUnknown(reason: UnknownReason, operands: Operands, expression: Binary, place: Place): BooleanFormula {
        val bothAbsent = arithmetic.and(arithmetic.not(operands.left.present), arithmetic.not(operands.right.present))
        val bothPresent = arithmetic.and(operands.left.present, operands.right.present)
        return booleans.ifThenElse(bothPresent, booleanUnknown(reason, Printer.expr(expression), place), bothAbsent)
    }

    /** `valueEquals`: both absent, or both present and the same value. Null when the values are not ones the solver can compare. */
    private fun equal(left: Term, right: Term): BooleanFormula? {
        val bothAbsent = arithmetic.and(arithmetic.not(left.present), arithmetic.not(right.present))
        if (left is AbsentTerm || right is AbsentTerm) return bothAbsent
        val same = sameValue(left, right) ?: return null
        return arithmetic.or(bothAbsent, arithmetic.and(arithmetic.and(left.present, right.present), same))
    }

    private fun sameValue(left: Term, right: Term): BooleanFormula? = when {
        left is CollectionTerm || right is CollectionTerm -> null
        isUntyped(left) || isUntyped(right) -> null
        isUntypedOrExtension(left) || isUntypedOrExtension(right) -> sameOpaque(left, right)
        left is NumberTerm && right is NumberTerm -> rationals.equal(left.value, right.value)
        left is TextTerm && right is TextTerm -> sameText(left, right)
        left is BooleanTerm && right is BooleanTerm -> booleans.equivalence(left.value, right.value)
        left is DateTerm && right is DateTerm -> rationals.equal(left.days, right.days)
        left is DateTimeTerm && right is DateTimeTerm -> rationals.equal(left.seconds, right.seconds)
        left is DurationTerm && right is DurationTerm -> rationals.equal(left.seconds, right.seconds)
        left is TimeTerm && right is TimeTerm -> rationals.equal(left.seconds, right.seconds)
        left is OpaqueTerm && right is OpaqueTerm -> if (left.typeName == right.typeName) integers.equal(left.code, right.code) else arithmetic.no
        left is RecordTerm && right is RecordTerm -> integers.equal(left.id, right.id)
        // two values of different kinds are never equal
        else -> arithmetic.no
    }

    /** Two extension values of one type are equal when their codes are; anything else beside one is read through the type at run time. */
    private fun sameOpaque(left: Term, right: Term): BooleanFormula? {
        if (left !is OpaqueTerm || right !is OpaqueTerm) return null
        if (left.typeName == UNTYPED || right.typeName == UNTYPED) return null
        return if (left.typeName == right.typeName) integers.equal(left.code, right.code) else arithmetic.no
    }

    /** A value of an extension type, or one whose type the compiler could not give: neither is compared as a builtin value. */
    private fun isUntypedOrExtension(term: Term): Boolean = term is OpaqueTerm && term.typeName != "uuid" && term.typeName != "bytes"

    private fun isUntyped(term: Term): Boolean = term is OpaqueTerm && term.typeName == UNTYPED

    /** A type declared by its words beside a plain text reads the text through the type at run time, which may throw. */
    private fun sameText(left: TextTerm, right: TextTerm): BooleanFormula? = when {
        left.words === right.words -> strings.equal(left.value, right.value)
        left.words == null || right.words == null -> null
        else -> arithmetic.no
    }

    private fun equalityReason(left: Term, right: Term): UnknownReason = when {
        left is CollectionTerm || right is CollectionTerm -> UnknownReason.COLLECTION
        (left is OpaqueTerm && left.typeName !in BUILTIN_OPAQUE && left.typeName != UNTYPED) ||
            (right is OpaqueTerm && right.typeName !in BUILTIN_OPAQUE && right.typeName != UNTYPED) -> UnknownReason.EXTENSION
        else -> UnknownReason.FAILS_AT_RUN_TIME
    }

    private fun ordering(expression: Binary, place: Place): Term {
        val operands = comparedOperands(expression, place)
        val left = operands.left
        val right = operands.right
        // an absent operand satisfies no ordered comparison, before anything is compared
        val bothPresent = arithmetic.and(left.present, right.present)
        if (left is AbsentTerm || right is AbsentTerm) return BooleanTerm(arithmetic.yes, arithmetic.no)
        val compared = operands.unknownReason?.let { reason -> booleanUnknown(reason, Printer.expr(expression), place) }
            ?: orderedValues(expression.op, left, right)
            ?: booleanUnknown(orderingReason(left, right), Printer.expr(expression), place)
        return BooleanTerm(arithmetic.yes, arithmetic.and(bothPresent, compared))
    }

    private fun orderedValues(operator: String, left: Term, right: Term): BooleanFormula? {
        if (left is OpaqueTerm && right is OpaqueTerm) return orderedExtensionValues(operator, left, right)
        val leftValue = orderedValue(left) ?: return null
        val rightValue = orderedValue(right) ?: return null
        if (left::class != right::class) return null
        return when (operator) {
            "<" -> rationals.lessThan(leftValue, rightValue)
            "<=" -> rationals.lessOrEquals(leftValue, rightValue)
            ">" -> rationals.greaterThan(leftValue, rightValue)
            else -> rationals.greaterOrEquals(leftValue, rightValue)
        }
    }

    /**
     * Two values of one extension type that declares an order (`velle.ext.Ordered`), compared as `compareValues` does,
     * by the type's own ordering. Each value's code is its place in that order: the type's `equal` agrees with the
     * ordering (`checks.md` E2), so equal codes are equal values, and any finite set of values of a total order can be
     * given whole numbers that keep it. Null for a type with no declared order, and for `uuid` and `bytes`.
     */
    private fun orderedExtensionValues(operator: String, left: OpaqueTerm, right: OpaqueTerm): BooleanFormula? {
        if (left.typeName != right.typeName || left.typeName in BUILTIN_OPAQUE) return null
        model.registry[left.typeName]?.orderingOrNull ?: return null
        return when (operator) {
            "<" -> integers.lessThan(left.code, right.code)
            "<=" -> integers.lessOrEquals(left.code, right.code)
            ">" -> integers.greaterThan(left.code, right.code)
            else -> integers.greaterOrEquals(left.code, right.code)
        }
    }

    private fun orderedValue(term: Term): RationalFormula? = when (term) {
        is NumberTerm -> term.value
        is DateTerm -> term.days
        is DateTimeTerm -> term.seconds
        is DurationTerm -> term.seconds
        is TimeTerm -> term.seconds
        else -> null
    }

    private fun orderingReason(left: Term, right: Term): UnknownReason = when {
        left is TextTerm && right is TextTerm && left.words == null && right.words == null -> UnknownReason.TEXT_ORDER_OR_LENGTH
        left is OpaqueTerm && right is OpaqueTerm && left.typeName == "bytes" && right.typeName == "bytes" -> UnknownReason.TEXT_ORDER_OR_LENGTH
        isUntypedOrExtension(left) || isUntypedOrExtension(right) -> equalityReason(left, right)
        else -> UnknownReason.FAILS_AT_RUN_TIME
    }

    private fun sumOrDifference(expression: Binary, place: Place): Term {
        val left = translate(expression.left, place)
        val right = translate(expression.right, place)
        if (left is CollectionTerm || right is CollectionTerm) return unknown(UnknownReason.COLLECTION, expression, place)
        if (isExtensionValue(left) || isExtensionValue(right)) return unknown(UnknownReason.EXTENSION, expression, place)
        val adding = expression.op == "+"
        val result = presentSum(left, right, adding, expression, place) ?: return failing(expression, place)
        return orFailing(arithmetic.and(left.present, right.present), result, expression, place)
    }

    /** An extension value, which `eval` hands to the type's operator table; a type declared by its words is one. */
    private fun isExtensionValue(term: Term): Boolean =
        (term is OpaqueTerm && term.typeName !in BUILTIN_OPAQUE) || (term is TextTerm && term.words != null)

    /** `arith` on two present values; null where it throws. */
    private fun presentSum(left: Term, right: Term, adding: Boolean, expression: Binary, place: Place): Term? {
        fun combined(first: RationalFormula, second: RationalFormula) = if (adding) rationals.add(first, second) else rationals.subtract(first, second)
        val yes = arithmetic.yes
        return when {
            left is NumberTerm && right is NumberTerm -> NumberTerm(yes, combined(left.value, right.value))
            left is DurationTerm && right is DurationTerm -> DurationTerm(yes, combined(left.seconds, right.seconds))
            !adding && left is DateTimeTerm && right is DateTimeTerm -> DurationTerm(yes, arithmetic.towardZero(rationals.subtract(left.seconds, right.seconds)))
            !adding && left is DateTerm && right is DateTerm -> DurationTerm(yes, rationals.multiply(rationals.subtract(left.days, right.days), arithmetic.number(SECONDS_PER_DAY)), "days")
            left is TimeTerm && right is DurationTerm -> TimeTerm(yes, aroundTheClock(combined(left.seconds, right.seconds)))
            !adding && left is TimeTerm && right is TimeTerm -> DurationTerm(yes, arithmetic.towardZero(rationals.subtract(left.seconds, right.seconds)))
            left is DateTerm && right is DurationTerm -> movedDate(left, right, adding, expression, place)
            left is DateTimeTerm && right is DurationTerm -> DateTimeTerm(yes, combined(left.seconds, right.seconds))
            else -> null
        }
    }

    /** A time of day moved past midnight wraps, as a clock does. */
    private fun aroundTheClock(seconds: RationalFormula): RationalFormula {
        val day = arithmetic.number(SECONDS_PER_DAY)
        return rationals.subtract(seconds, rationals.multiply(day, arithmetic.floor(rationals.divide(seconds, day))))
    }

    /**
     * A `Date` moved by a duration: by whole days when the duration is in days or weeks, a throw in any other unit.
     * A literal keeps its unit. Any other duration is read in the largest unit that divides it, which is days or
     * weeks only when it is a whole number of days and not zero, and then only when the store gave it back so;
     * where the unit is not known the result is an unknown, never a moved date the runtime might not give.
     */
    private fun movedDate(date: DateTerm, span: DurationTerm, adding: Boolean, expression: Binary, place: Place): Term {
        val days = rationals.divide(span.seconds, arithmetic.number(SECONDS_PER_DAY))
        val moved = DateTerm(arithmetic.yes, if (adding) rationals.add(date.days, days) else rationals.subtract(date.days, days))
        return when (span.literalUnit) {
            "days", "weeks" -> moved
            null -> orFailing(arithmetic.isWhole(days), moved, expression, place)
            else -> failing(expression, place)
        }
    }

    private fun product(expression: Binary, place: Place): Term {
        val left = translate(expression.left, place)
        val right = translate(expression.right, place)
        if (isExtensionValue(left) || isExtensionValue(right)) return unknown(UnknownReason.EXTENSION, expression, place)
        if (left !is NumberTerm || right !is NumberTerm) return failing(expression, place)
        val product = NumberTerm(arithmetic.yes, rationals.multiply(left.value, right.value))
        return orFailing(arithmetic.and(left.present, right.present), product, expression, place)
    }

    private fun quotient(expression: Binary, place: Place): Term {
        val left = translate(expression.left, place)
        val right = translate(expression.right, place)
        if (isExtensionValue(left) || isExtensionValue(right)) return unknown(UnknownReason.EXTENSION, expression, place)
        return unknown(UnknownReason.DIVISION, expression, place)
    }

    /** `x in [a, b]`: present, and equal to an item. `valueEquals` reads a constant only beside an extension value. */
    private fun membershipIn(expression: Binary, place: Place): Term {
        val left = translate(expression.left, place)
        val list = expression.right as? ListLit ?: return membershipInCollection(expression, left, place)
        var anyItem = arithmetic.no
        for (itemExpression in list.items) {
            val item = readItem(left, translate(itemExpression, place), itemExpression)
            val same = if (item is AbsentTerm) arithmetic.no else sameValue(left, item)
                ?: return unknown(equalityReason(left, item), expression, place, VType.Bool)
            anyItem = arithmetic.or(anyItem, arithmetic.and(item.present, same))
        }
        return BooleanTerm(arithmetic.yes, arithmetic.and(left.present, anyItem))
    }

    private fun readItem(left: Term, item: Term, itemExpression: Expr): Term {
        if (left !is TextTerm || left.words == null || !isConstantForm(item)) return item
        return readBeside(left, item, FunctionResolver.isConstant(itemExpression), itemExpression) ?: item
    }

    private fun membershipInCollection(expression: Binary, left: Term, place: Place): Term = when (translate(expression.right, place)) {
        is CollectionTerm -> unknown(UnknownReason.COLLECTION, expression, place, VType.Bool)
        is AbsentTerm -> BooleanTerm(arithmetic.yes, arithmetic.no)
        else -> failing(expression, place)
    }

    /** `contains`, `starts with`, `ends with`: both sides present texts; false when either is absent; a throw on two present values of another kind. */
    private fun textOperator(expression: Binary, place: Place): Term {
        val left = translate(expression.left, place)
        if (left is CollectionTerm && expression.op == "contains") return unknown(UnknownReason.COLLECTION, expression, place, VType.Bool)
        val right = translate(expression.right, place)
        val bothPresent = arithmetic.and(left.present, right.present)
        if (left is AbsentTerm || right is AbsentTerm) return BooleanTerm(arithmetic.yes, arithmetic.no)
        if (left !is TextTerm || right !is TextTerm || left.words != null || right.words != null) {
            return BooleanTerm(arithmetic.yes, arithmetic.and(bothPresent, booleanUnknown(UnknownReason.FAILS_AT_RUN_TIME, Printer.expr(expression), place)))
        }
        val holds = when (expression.op) {
            "contains" -> strings.contains(left.value, right.value)
            "starts with" -> strings.prefix(right.value, left.value)
            else -> strings.suffix(right.value, left.value)
        }
        return BooleanTerm(arithmetic.yes, arithmetic.and(bothPresent, holds))
    }

    // ── `is` ─────────────────────────────────────────────────────────────────

    private fun isTest(expression: IsExpr, place: Place): Term {
        if (expression.kind == "held") return unknown(UnknownReason.HELD, expression, place, VType.Bool)
        val subject = translate(expression.subject, place)
        val holds = when (expression.kind) {
            "none" -> arithmetic.not(subject.present)
            "some" -> subject.present
            "empty", "notEmpty" -> emptiness(subject, expression.kind == "empty", expression, place)
            "refinement" -> when {
                subject is RecordTerm -> arithmetic.and(subject.present, shapeMembershipWithin(subject, expression.refinement!!))
                isUntyped(subject) -> booleanUnknown(UnknownReason.FAILS_AT_RUN_TIME, Printer.expr(expression), place)
                // `eval` answers false for anything that is not a record
                else -> arithmetic.no
            }
            else -> booleanUnknown(UnknownReason.FAILS_AT_RUN_TIME, Printer.expr(expression), place)
        }
        return BooleanTerm(arithmetic.yes, holds)
    }

    /** A text is empty when absent or blank by `String.isBlank`; a collection is M8; anything else present throws. */
    private fun emptiness(subject: Term, empty: Boolean, expression: IsExpr, place: Place): BooleanFormula {
        if (subject is CollectionTerm) return (unknown(UnknownReason.COLLECTION, expression, place, VType.Bool) as BooleanTerm).value
        if (subject is AbsentTerm) return if (empty) arithmetic.yes else arithmetic.no
        if (subject is TextTerm && subject.words == null) {
            val blank = arithmetic.or(arithmetic.not(subject.present), strings.`in`(subject.value, blankText()))
            return if (empty) blank else arithmetic.not(blank)
        }
        val failure = booleanUnknown(UnknownReason.FAILS_AT_RUN_TIME, Printer.expr(expression), place)
        return booleans.ifThenElse(subject.present, failure, if (empty) arithmetic.yes else arithmetic.no)
    }

    /** Every text of nothing but the characters `Character.isWhitespace` accepts, which is what `String.isBlank` tests. */
    private fun blankText() = strings.closure(
        WHITESPACE.map { character -> strings.range(character, character) }.reduce { first, second -> strings.union(first, second) },
    )

    // ── aggregates and functions ─────────────────────────────────────────────

    private fun aggregate(expression: AggCall, place: Place): Term = when (expression.name) {
        "count" -> (unknown(UnknownReason.COUNT, expression, place, VType.Num("integer")) as NumberTerm).also { count ->
            facts += rationals.greaterOrEquals(count.value, arithmetic.zero)
        }
        "sum" -> unknown(UnknownReason.SUM, expression, place)
        else -> unknown(UnknownReason.SELECTED_RECORD, expression, place)
    }

    private fun call(expression: FunCall, place: Place): Term {
        val function = model.functionScope[expression.name] ?: return failing(expression, place)
        val arguments = expression.args.map { argument -> translate(argument, place) }
        // an absent argument makes the result absent without calling the body
        if (arguments.any { argument -> argument is AbsentTerm }) return AbsentTerm(arithmetic.no)
        val allPresent = arguments.fold(arithmetic.yes) { present, argument -> arithmetic.and(present, argument.present) }
        val result = when (function) {
            Abs -> absolute(arguments.single(), expression, place)
            is SpanInUnits -> spanInUnits(expression.name, arguments.single(), expression, place)
            Max, Min -> extreme(function == Max, arguments, expression, place)
            is EnumReader -> wordRead(expression.name, arguments.single(), expression, place)
            Length -> unknown(UnknownReason.TEXT_ORDER_OR_LENGTH, expression, place)
            Lowercase, Uppercase, Trim -> unknown(UnknownReason.CASE_OR_TRIM, expression, place)
            is DatePart, is TimePart -> unknown(UnknownReason.CALENDAR_PART, expression, place)
            is TextReader -> unknown(UnknownReason.TEXT_READ_AS_TYPE, expression, place)
            else -> unknown(UnknownReason.EXTENSION, expression, place)
        }
        return withPresence(result, arithmetic.and(allPresent, result.present))
    }

    private fun absolute(argument: Term, expression: FunCall, place: Place): Term = when (argument) {
        is NumberTerm -> NumberTerm(arithmetic.yes, arithmetic.absolute(argument.value))
        is DurationTerm -> DurationTerm(arithmetic.yes, arithmetic.absolute(argument.seconds))
        else -> if (isExtensionValue(argument)) unknown(UnknownReason.EXTENSION, expression, place) else failing(expression, place)
    }

    /** `weeks(span)` and the rest: whole units cut toward zero; the `Started` forms add the sign of what is left. */
    private fun spanInUnits(name: String, argument: Term, expression: FunCall, place: Place): Term {
        if (argument !is DurationTerm) return failing(expression, place)
        val unit = SECONDS_PER_UNIT[name.removeSuffix("Started")] ?: return failing(expression, place)
        val whole = arithmetic.wholeUnits(argument.seconds, unit)
        if (!name.endsWith("Started")) return NumberTerm(arithmetic.yes, whole)
        val left = rationals.subtract(argument.seconds, rationals.multiply(whole, arithmetic.number(unit)))
        return NumberTerm(arithmetic.yes, rationals.add(whole, arithmetic.sign(left)))
    }

    /** `max(a, b, ...)` and `min`: each next value kept when it is greater (or less), the first kept on a tie. */
    private fun extreme(greatest: Boolean, arguments: List<Term>, expression: FunCall, place: Place): Term {
        if (arguments.size < 2) return unknown(UnknownReason.COLLECTION, expression, place)
        if (arguments.any { argument -> isExtensionValue(argument) }) return unknown(UnknownReason.EXTENSION, expression, place)
        if (arguments.all { argument -> argument is TextTerm }) return unknown(UnknownReason.TEXT_ORDER_OR_LENGTH, expression, place)
        var kept = arguments.first()
        for (next in arguments.drop(1)) {
            val keptValue = orderedValue(kept) ?: return failing(expression, place)
            val nextValue = orderedValue(next) ?: return failing(expression, place)
            if (kept::class != next::class) return failing(expression, place)
            val keepFirst = if (greatest) rationals.greaterOrEquals(keptValue, nextValue) else rationals.lessOrEquals(keptValue, nextValue)
            kept = choose(keepFirst, kept, next, expression, place)
        }
        return kept
    }

    /** The reading function of a type declared by its words: the text when it is one of the words, absent otherwise. */
    private fun wordRead(name: String, argument: Term, expression: FunCall, place: Place): Term {
        val type = model.enums.values.find { declared -> EnumReader.readerName(declared.name) == name }
        if (type == null || argument !is TextTerm || argument.words != null) return failing(expression, place)
        return TextTerm(isOneOf(argument.value, type), argument.value, type)
    }

    private fun isOneOf(text: StringFormula, type: EnumType): BooleanFormula =
        type.words.map { word -> strings.equal(text, strings.makeString(word)) }.fold(arithmetic.no) { any, isWord -> arithmetic.or(any, isWord) }

    // ── what the translation of a rule's body uses ───────────────────────────

    /** The record's own shape, when its static type names one; null for a union of shapes. */
    fun shapeOf(record: RecordTerm): String? = concreteShape(record)

    /** Whether [left] and [right] are both there and are one value; null when they are not values the solver can compare. */
    fun bothThereAndTheSame(left: Term, right: Term): BooleanFormula? =
        sameValue(left, right)?.let { same -> arithmetic.and(arithmetic.and(left.present, right.present), same) }

    /** [whenTrue] where [condition] holds and [whenFalse] where it does not; [expression] names it if the two cannot be one value. */
    fun choice(condition: BooleanFormula, whenTrue: Term, whenFalse: Term, expression: Expr, place: Place): Term =
        if (booleans.isFalse(condition)) whenFalse else choose(condition, whenTrue, whenFalse, expression, place)

    /** A fresh value of [type] for [record], an unknown met for [reason] and printed [printed], the same for the same [printed] and record. */
    fun freshValue(reason: UnknownReason, printed: String, place: Place, type: VType?): Term = unknown(reason, printed, place, type)

    /** Whether [term] is a value a field of [type] holds as it is, so writing it stores it unchanged. */
    /**
     * The value [expression] stores in a field of [type], as `CommitProcessor.coerceCollection` fits it: as written when
     * it already holds as that type, and a number or text constant read through an extension type's literal reader,
     * such as `"allergy"` stored in a field of a word type. Null for any other value, which the caller makes unknown.
     */
    fun storedAs(expression: Expr, place: Place, type: VType): Term? {
        val written = translate(expression, place)
        if (holdsAsWritten(written, type)) return written
        val bare = (type as? VType.Optional)?.inner ?: type
        val registered = (bare as? VType.Ext)?.let { extension -> model.registry[extension.qualifiedName] } ?: return null
        val read = when {
            literalNumber(expression) != null -> registered.readLiteral(literalNumber(expression), null)
            expression is TextLit -> registered.readLiteral(null, expression.value)
            else -> return null
        }
        val value = (read as? LiteralRead.Ok)?.value ?: return null
        return constantOfRaw(value, registered)?.takeIf { term -> holdsAsWritten(term, type) }
    }

    fun holdsAsWritten(term: Term, type: VType): Boolean {
        val bare = (type as? VType.Optional)?.inner ?: type
        if (term is AbsentTerm) return type is VType.Optional
        return when (bare) {
            is VType.Num -> term is NumberTerm
            VType.Text -> term is TextTerm && term.words == null
            VType.Bool -> term is BooleanTerm
            VType.DateT -> term is DateTerm
            VType.DateTimeT -> term is DateTimeTerm
            VType.DurationT -> term is DurationTerm
            VType.TimeT -> term is TimeTerm
            VType.UuidT -> term is OpaqueTerm && term.typeName == "uuid"
            VType.BytesT -> term is OpaqueTerm && term.typeName == "bytes"
            is VType.Ext -> (model.registry[bare.qualifiedName] as? EnumType)?.let { words -> term is TextTerm && term.words === words }
                ?: (term is OpaqueTerm && term.typeName == bare.qualifiedName)
            is VType.Inst -> term is RecordTerm && concreteShape(term)?.let { shape -> model.typeAccepts(bare.shape, shape) } == true
            else -> false
        }
    }

    // ── terms ────────────────────────────────────────────────────────────────

    /**
     * [result] where [condition] holds, and where it does not, the unknown a throw becomes. When [condition] is plainly
     * true, as for two required fields, no unknown is written, since no run can throw there.
     */
    private fun orFailing(condition: BooleanFormula, result: Term, expression: Expr, place: Place): Term =
        if (booleans.isTrue(condition)) result else choose(condition, result, failing(expression, place), expression, place)

    /** [whenTrue] where [condition] holds and [whenFalse] where it does not: presence and value alike. */
    private fun choose(condition: BooleanFormula, whenTrue: Term, whenFalse: Term, expression: Expr, place: Place): Term {
        val present = booleans.ifThenElse(condition, whenTrue.present, whenFalse.present)
        if (whenTrue is AbsentTerm) return withPresence(whenFalse, present)
        if (whenFalse is AbsentTerm) return withPresence(whenTrue, present)
        // an unknown whose type the compiler could not give stands for a value of the other side's kind
        val first = if (isUntyped(whenTrue) && !isUntyped(whenFalse)) unknownLike(whenFalse, whenTrue as OpaqueTerm, expression, place) else whenTrue
        val second = if (isUntyped(whenFalse) && !isUntyped(whenTrue)) unknownLike(whenTrue, whenFalse as OpaqueTerm, expression, place) else whenFalse
        return sameKindChoice(condition, first, second, present) ?: failing(expression, place)
    }

    /** A fresh unknown of [template]'s kind, with [untyped]'s presence, standing for [expression]'s branch. */
    private fun unknownLike(template: Term, untyped: OpaqueTerm, expression: Expr, place: Place): Term {
        val type = typeOfTerm(template) ?: return untyped
        val made = unknown(UnknownReason.FAILS_AT_RUN_TIME, "a branch of ${Printer.expr(expression)}", place, type)
        return withPresence(made, untyped.present)
    }

    private fun typeOfTerm(term: Term): VType? = when (term) {
        is NumberTerm -> VType.Num("decimal")
        is TextTerm -> term.words?.let { words -> VType.Ext(words.qualifiedName) } ?: VType.Text
        is BooleanTerm -> VType.Bool
        is DateTerm -> VType.DateT
        is DateTimeTerm -> VType.DateTimeT
        is DurationTerm -> VType.DurationT
        is TimeTerm -> VType.TimeT
        is OpaqueTerm -> when (term.typeName) {
            "uuid" -> VType.UuidT
            "bytes" -> VType.BytesT
            UNTYPED -> null
            else -> VType.Ext(term.typeName)
        }
        is RecordTerm -> if (term.shape in model.shapes || term.shape in model.refinements) VType.Inst(term.shape) else null
        is CollectionTerm -> null
        is AbsentTerm -> null
    }

    private fun sameKindChoice(condition: BooleanFormula, first: Term, second: Term, present: BooleanFormula): Term? {
        fun <T : Formula> either(firstValue: T, secondValue: T): T = booleans.ifThenElse(condition, firstValue, secondValue)
        return when {
            first is NumberTerm && second is NumberTerm -> NumberTerm(present, either(first.value, second.value))
            first is TextTerm && second is TextTerm && first.words === second.words -> TextTerm(present, either(first.value, second.value), first.words)
            first is BooleanTerm && second is BooleanTerm -> BooleanTerm(present, either(first.value, second.value))
            first is DateTerm && second is DateTerm -> DateTerm(present, either(first.days, second.days))
            first is DateTimeTerm && second is DateTimeTerm -> DateTimeTerm(present, either(first.seconds, second.seconds))
            first is DurationTerm && second is DurationTerm ->
                DurationTerm(present, either(first.seconds, second.seconds), first.literalUnit.takeIf { unit -> unit == second.literalUnit })
            first is TimeTerm && second is TimeTerm -> TimeTerm(present, either(first.seconds, second.seconds))
            first is OpaqueTerm && second is OpaqueTerm && first.typeName == second.typeName -> OpaqueTerm(present, either(first.code, second.code), first.typeName)
            first is RecordTerm && second is RecordTerm ->
                RecordTerm(present, either(first.id, second.id), if (first.shape == second.shape) first.shape else "${first.shape} or ${second.shape}").also { chosen ->
                    if (first.id in numbersReadFromARecordHeld || second.id in numbersReadFromARecordHeld) numbersReadFromARecordHeld += chosen.id
                }
            first is CollectionTerm && second is CollectionTerm -> CollectionTerm(present)
            else -> null
        }
    }

    private fun withPresence(term: Term, present: BooleanFormula): Term = when (term) {
        is NumberTerm -> NumberTerm(present, term.value)
        is TextTerm -> TextTerm(present, term.value, term.words)
        is BooleanTerm -> BooleanTerm(present, term.value)
        is DateTerm -> DateTerm(present, term.days)
        is DateTimeTerm -> DateTimeTerm(present, term.seconds)
        is DurationTerm -> DurationTerm(present, term.seconds, term.literalUnit)
        is TimeTerm -> TimeTerm(present, term.seconds)
        is OpaqueTerm -> OpaqueTerm(present, term.code, term.typeName)
        is RecordTerm -> RecordTerm(present, term.id, term.shape)
        is CollectionTerm -> CollectionTerm(present)
        is AbsentTerm -> AbsentTerm(arithmetic.no)
    }

    /** A value of [type] that is the function [name] applied to [arguments]: the solver chooses it, the same for the same arguments. */
    private fun termOfType(type: VType?, name: String, arguments: List<IntegerFormula>): Term {
        val optional = type is VType.Optional || type == null
        val bare = (type as? VType.Optional)?.inner ?: type
        val present = if (optional) applied("$name?", FormulaType.BooleanType, arguments) else arithmetic.yes
        return when (bare) {
            is VType.Num -> NumberTerm(present, rational(name, arguments).also { value -> if (bare.name in WHOLE_NUMBERS) facts += arithmetic.isWhole(value) })
            VType.Text -> TextTerm(present, applied(name, FormulaType.StringType, arguments))
            VType.Bool -> BooleanTerm(present, applied(name, FormulaType.BooleanType, arguments))
            VType.DateT -> DateTerm(present, rational(name, arguments).also { days -> facts += arithmetic.isWhole(days) })
            VType.DateTimeT -> DateTimeTerm(present, rational(name, arguments))
            VType.DurationT -> DurationTerm(present, rational(name, arguments).also { seconds -> facts += arithmetic.isWhole(seconds) })
            VType.TimeT -> TimeTerm(present, rational(name, arguments).also { seconds -> facts += timeOfDay(seconds) })
            VType.UuidT -> OpaqueTerm(present, applied(name, FormulaType.IntegerType, arguments), "uuid")
            VType.BytesT -> OpaqueTerm(present, applied(name, FormulaType.IntegerType, arguments), "bytes")
            is VType.Ext -> extensionTerm(bare, present, name, arguments)
            is VType.Inst -> RecordTerm(present, applied(name, FormulaType.IntegerType, arguments), bare.shape).also { record -> noteRecordRead(record, arguments) }
            is VType.Coll, is VType.CollS -> CollectionTerm(present)
            VType.Id, VType.Unknown, is VType.Optional, null -> OpaqueTerm(present, applied(name, FormulaType.IntegerType, arguments), UNTYPED)
        }
    }

    private fun extensionTerm(type: VType.Ext, present: BooleanFormula, name: String, arguments: List<IntegerFormula>): Term {
        val words = model.registry[type.qualifiedName] as? EnumType
            ?: return OpaqueTerm(present, applied(name, FormulaType.IntegerType, arguments), type.qualifiedName)
        val value = applied(name, FormulaType.StringType, arguments)
        facts += isOneOf(value, words)
        return TextTerm(present, value, words)
    }

    private fun timeOfDay(seconds: RationalFormula): BooleanFormula = arithmetic.and(
        rationals.greaterOrEquals(seconds, arithmetic.zero),
        rationals.lessThan(seconds, arithmetic.number(SECONDS_PER_DAY)),
    )

    private fun rational(name: String, arguments: List<IntegerFormula>): RationalFormula = applied(name, FormulaType.RationalType, arguments)

    private fun <T : Formula> applied(name: String, type: FormulaType<T>, arguments: List<IntegerFormula>): T =
        functions.declareAndCallUF(name, type, arguments)

    // ── unknowns ─────────────────────────────────────────────────────────────

    /** The fresh unknown [expression] becomes at [place], of [type]: the same expression on the same record is the same unknown. */
    private fun unknown(reason: UnknownReason, expression: Expr, place: Place, type: VType? = typeOf(expression, place)): Term {
        val read = MarkedRead(reason, expression, place, type)
        val value = valueOfMarked(read)
        markedValues += MarkedValue(read, value)
        return value
    }

    private fun valueOfMarked(read: MarkedRead): Term {
        val printed = Printer.expr(read.expression)
        throughACount(read, printed)?.let { counted -> return counted }
        stateAfter?.markedForm(read.reason, read.expression, printed, read.place, read.type)?.let { after -> return after }
        if (stateAfter == null) markedReads += read
        return unknown(read.reason, printed, read.place, read.type)
    }

    /**
     * What the marked form [expression] is at [place] in the state this translation reads: what the state after a
     * body makes of it when it reads one, else its unknown ([unknownOf]).
     */
    fun markedFormInThisState(reason: UnknownReason, expression: Expr, place: Place, type: VType?): Term =
        throughACount(MarkedRead(reason, expression, place, type), Printer.expr(expression))
            ?: stateAfter?.markedForm(reason, expression, Printer.expr(expression), place, type)
            ?: unknown(reason, Printer.expr(expression), place, type)

    /** The unknown [expression] is at [place] in this translation, the same one every time it is asked for. */
    fun unknownOf(reason: UnknownReason, expression: Expr, place: Place, type: VType?): Term =
        throughACount(MarkedRead(reason, expression, place, type), Printer.expr(expression)) ?: unknown(reason, Printer.expr(expression), place, type)

    // ── collections read through a count ─────────────────────────────────────

    /**
     * What [read] is when it reads a collection that has a name: `exists` and `is not empty` are "its count is one or
     * more", `is empty` is "its count is zero", and `count` is the count. `x is held` is "some collection that can
     * hold `x` has a count of one or more". Null for any other read. The read is still noted among the unknowns met,
     * since the count is a value the solver chooses within what the records named say of it.
     */
    private fun throughACount(read: MarkedRead, printed: String): Term? {
        val value = when (read.reason) {
            UnknownReason.HELD -> heldThroughCounts(read, printed)
            UnknownReason.EXISTS, UnknownReason.COUNT, UnknownReason.COLLECTION -> collectionThroughItsCount(read, printed)
            else -> null
        } ?: return null
        unknownsMet += UnknownMet(read.reason, printed, read.place.scope)
        return value
    }

    private fun collectionThroughItsCount(read: MarkedRead, printed: String): Term? {
        val collection = CollectionRead.of(model, this, read.expression, read.place) ?: return null
        val count = countOf(collection, read.expression, printed, read.place) ?: return null
        return when (collection.form) {
            CollectionForm.ANY -> BooleanTerm(arithmetic.yes, atLeastOne(count))
            CollectionForm.NONE -> BooleanTerm(arithmetic.yes, rationals.equal(count.value, arithmetic.zero))
            CollectionForm.HOW_MANY -> count
            CollectionForm.SUM -> null
        }
    }

    /** `x is held`, read of the state as it is: `x` is there, and a record of some shape points at it through a reference that holds it. */
    private fun heldThroughCounts(read: MarkedRead, printed: String): Term? {
        if (stateAfter != null) return null
        val held = translate((read.expression as? IsExpr ?: return null).subject, read.place) as? RecordTerm ?: return null
        val shape = concreteShape(held) ?: return null
        val holders = model.holdingFields(shape).map { holding ->
            val collection = CollectionRead.holdingThrough(model, this, holding.shape, holding.field, held)
            atLeastOne(countOf(collection, read.expression, printed, read.place) ?: return null)
        }
        val anyHolds = if (holders.isEmpty()) arithmetic.no else booleans.or(holders)
        return BooleanTerm(arithmetic.yes, arithmetic.and(held.present, anyHolds))
    }

    /**
     * How many records [collection] holds in the state this translation reads, the same count every time it is asked
     * for by name; null for a collection with no name, and for a sum. [expression] at [place] is the read that asks.
     */
    fun countOf(collection: CollectionRead, expression: Expr, printed: String, place: Place): NumberTerm? {
        val name = collection.name ?: return null
        if (collection.form == CollectionForm.SUM) return null
        val key = name.key to name.parameters.map { parameter -> parameter.toString() }
        countsByName[key]?.let { known -> return known }
        val count = stateAfter?.count(collection, expression, printed, place) ?: countTheSolverChooses(name)
        countsByName[key] = count
        countedCollections += CountedCollection(collection, count)
        if (stateAfter == null) nameARecordHeld(collection, name, count)
        return count
    }

    /**
     * A collection that holds one record or more holds some record. That record is named for the collection [name]
     * names, counted as [count] in the state as it is: a record of the collection's one shape, the same one for the
     * same parameters, which is there exactly when the count is one or more, and is then one of the collection's
     * records. It joins [recordsHeld], and each prohibition taken to hold is stated of it ([AssumedProhibitions]).
     * None is named for a collection over records of several shapes, nor in a state after a body, where a record may
     * have left the collection. None is named for a collection read on a record that was itself named for a
     * collection, or read from one, nor for a collection first counted while what always holds is stated, so that the
     * records named are no more than the collections the question itself reads.
     */
    private fun nameARecordHeld(collection: CollectionRead, name: CollectionName, count: NumberTerm) {
        if (noRecordIsNamedNow || name.parameters.any { parameter -> parameter in numbersReadFromARecordHeld }) return
        val shape = collection.shapesOfItsRecords().singleOrNull() ?: return
        val function = "${countFunctions.getValue(name.key)}!record"
        val held = RecordTerm(atLeastOne(count), applied(function, FormulaType.IntegerType, name.parameters), shape)
        numbersReadFromARecordHeld += held.id
        recordsHeld += held
        facts += booleans.implication(held.present, collection.holdsIn(this, held))
    }

    /**
     * Runs [reading] with no record named for a collection it is the first to count. Records are named only for the
     * collections a question itself reads of the state as it is. What states a fact of every record named, such as a
     * prohibition taken to hold, reads this way, so that stating what holds of one record named for a collection
     * does not name more of them; and so does a state after a body when it reads the state before it.
     */
    fun <Read> namingNoRecordHeld(reading: () -> Read): Read {
        val wasNamingNone = noRecordIsNamedNow
        noRecordIsNamedNow = true
        try {
            return reading()
        } finally {
            noRecordIsNamedNow = wasNamingNone
        }
    }

    /**
     * Notes the record [record], read as a function of [arguments]: among [records], unless it is read from a record
     * named for a collection, which is noted as read from one and kept out of [records].
     */
    private fun noteRecordRead(record: RecordTerm, arguments: List<IntegerFormula>) {
        val readFromARecordHeld = arguments.any { argument -> argument in numbersReadFromARecordHeld }
        if (readFromARecordHeld) numbersReadFromARecordHeld += record.id else records += record
    }

    /** A whole number, zero or more, the solver chooses for the collection [name] names: one function for each key, applied to the parameters. */
    private fun countTheSolverChooses(name: CollectionName): NumberTerm {
        val function = countFunctions.getOrPut(name.key) { "${namePrefix}count!${countFunctions.size}" }
        // declared as a whole number to the solver, which costs it fewer steps than a number said to equal its own floor
        val wholeCount = applied(function, FormulaType.IntegerType, name.parameters)
        val count = NumberTerm(arithmetic.yes, rationals.sum(listOf(wholeCount)))
        facts += rationals.greaterOrEquals(count.value, arithmetic.zero)
        return count
    }

    private fun unknown(reason: UnknownReason, printed: String, place: Place, type: VType?): Term {
        unknownsMet += UnknownMet(reason, printed, place.scope)
        val key = "${reason.name}|${scopeOfNames(place)}|$printed"
        val name = unknownNames.getOrPut(key) { "${namePrefix}unknown!${unknownNames.size}" }
        return termOfType(type, name, listOf(place.record.id))
    }

    /**
     * The scope an expression's names resolve in, for the key of its unknown: the record's base shape when [place]'s
     * scope reads every name as the base does, so `exists X for this` read in a refinement and read on its base is
     * one unknown; the scope itself when it declares members of its own, which a name might mean.
     */
    private fun scopeOfNames(place: Place): String {
        val base = concreteShape(place.record) ?: return place.scope
        if (place.scope == base) return base
        val readsAsBase = runCatching { model.membersOf(place.scope) == model.membersOf(base) }.getOrDefault(false)
        return if (readsAsBase) base else place.scope
    }

    private fun booleanUnknown(reason: UnknownReason, printed: String, place: Place): BooleanFormula =
        (unknown(reason, printed, place, VType.Bool) as BooleanTerm).value

    /** What a case in which `eval` throws becomes: an unknown of the expression's type. */
    private fun failing(expression: Expr, place: Place): Term = unknown(UnknownReason.FAILS_AT_RUN_TIME, expression, place)

    private fun failing(printed: String, place: Place, type: VType?): Term = unknown(UnknownReason.FAILS_AT_RUN_TIME, printed, place, type)

    private fun typeOf(expression: Expr, place: Place): VType? = runCatching { model.types.of(expression, place.scope) }.getOrNull()

    // ── constants ────────────────────────────────────────────────────────────

    /** A value the query API supplies, as a constant; null for a record. */
    private fun constantOfValue(value: Value): Term? = when (value) {
        is Value.VNum -> NumberTerm(arithmetic.yes, arithmetic.number(value.v))
        is Value.VText -> TextTerm(arithmetic.yes, strings.makeString(value.v))
        is Value.VBool -> BooleanTerm(arithmetic.yes, booleans.makeBoolean(value.v))
        is Value.VDate -> dateConstant(value.v)
        is Value.VDateTime -> dateTimeConstant(value.v)
        is Value.VDuration -> DurationTerm(arithmetic.yes, arithmetic.number(value.seconds()), value.unit)
        is Value.VTime -> timeConstant(value.v)
        Value.VNone -> AbsentTerm(arithmetic.no)
        else -> null
    }

    /** A value a type's literal reader gave, as a constant; null for an extension type's own value. */
    private fun constantOfRaw(raw: Any, type: velle.ext.VelleType<*>): Term? = when (raw) {
        is String -> TextTerm(arithmetic.yes, strings.makeString(raw), type as? EnumType)
        is Boolean -> BooleanTerm(arithmetic.yes, booleans.makeBoolean(raw))
        is LocalDate -> dateConstant(raw)
        is Instant -> dateTimeConstant(raw)
        is java.time.Duration -> Value.VDuration.ofWholeSeconds(raw)?.let { span -> DurationTerm(arithmetic.yes, arithmetic.number(span.seconds()), span.unit) }
        is LocalTime -> timeConstant(raw)
        is UUID -> OpaqueTerm(arithmetic.yes, opaqueConstant("uuid", raw, type), "uuid")
        else -> if (type is velle.ext.builtin.BuiltinType<*>) null
        else OpaqueTerm(arithmetic.yes, opaqueConstant(type.qualifiedName, raw, type), type.qualifiedName)
    }

    private fun dateConstant(date: LocalDate) = DateTerm(arithmetic.yes, arithmetic.number(date.toEpochDay()))

    private fun dateTimeConstant(moment: Instant) =
        DateTimeTerm(arithmetic.yes, arithmetic.number(BigDecimal.valueOf(moment.epochSecond).add(BigDecimal.valueOf(moment.nano.toLong(), 9))))

    private fun timeConstant(time: LocalTime) = TimeTerm(arithmetic.yes, arithmetic.number(BigDecimal.valueOf(time.toNanoOfDay(), 9)))

    /**
     * A whole number standing for the constant [raw] of [typeName], read through [type]'s own interface only: it is
     * different from every constant of the type that the type's `equal` says is another value, and when the type
     * declares an order, it is below or above each of them as the type's ordering says.
     */
    private fun opaqueConstant(typeName: String, raw: Any, type: velle.ext.VelleType<*>): IntegerFormula {
        val key = typeName to type.canonicalAny(raw)
        opaqueConstants[key]?.let { known -> return known.code }
        val code = integers.makeVariable("constant!$typeName!${opaqueConstants.size}")
        val ordering = type.orderingOrNull
        for (other in opaqueConstants.values.filter { constant -> constant.typeName == typeName }) {
            facts += placedAgainst(code, raw, other, type, ordering)
        }
        opaqueConstants[key] = OpaqueConstant(typeName, raw, code)
        return code
    }

    @Suppress("UNCHECKED_CAST")
    private fun placedAgainst(code: IntegerFormula, raw: Any, other: OpaqueConstant, type: velle.ext.VelleType<*>, ordering: Comparator<*>?): BooleanFormula {
        if (ordering == null) return if (type.equalAny(raw, other.value)) integers.equal(code, other.code) else arithmetic.not(integers.equal(code, other.code))
        val compared = (ordering as Comparator<Any>).compare(raw, other.value)
        return when {
            compared < 0 -> integers.lessThan(code, other.code)
            compared > 0 -> integers.greaterThan(code, other.code)
            else -> integers.equal(code, other.code)
        }
    }

    companion object {
        const val SECONDS_PER_DAY = 86_400L
        /** The furthest a zone is from UTC, 18 hours, as `java.time.ZoneOffset` allows. */
        const val MOST_ZONE_OFFSET = 18 * 3_600L
        private const val MOST_NESTED_READS = 64
        const val UNTYPED = "untyped"
        private val BUILTIN_OPAQUE = setOf("uuid", "bytes", UNTYPED)
        private val WHOLE_NUMBERS = setOf("integer", "long")
        private val SECONDS_PER_UNIT = mapOf("weeks" to 604_800L, "days" to 86_400L, "hours" to 3_600L, "minutes" to 60L, "seconds" to 1L)
        /** Every character `Character.isWhitespace` accepts; none lies outside the first 65,536. */
        private val WHITESPACE: List<Char> = (0..0xFFFF).map { code -> code.toChar() }.filter { character -> Character.isWhitespace(character) }
    }
}
