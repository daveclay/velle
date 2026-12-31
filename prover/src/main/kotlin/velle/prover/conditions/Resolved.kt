package velle.prover.conditions

import velle.VType

/*
 * Resolved conditions: the result of looking up every name in a Velle condition exactly once and
 * storing the answer. Two spellings of the same idea resolve to objects that are equal.
 */

/** A record that a condition talks about. */
sealed interface RecordRef {
    val shape: String
}

/** The record that the refinement, rule, or constraint is defined over (`this`). */
data class Subject(override val shape: String) : RecordRef

/**
 * One element of a collection, named by how far away the collection is from the place that reads
 * the element. This is a relative index, also called a de Bruijn index.
 *
 * Start at the place where the element is read, and count the collections that enclose that place,
 * from the inside outward. [up] is 0 for the innermost enclosing collection, 1 for the collection
 * around that one, and so on. A reference to `this` is not counted, because [Subject] has no index.
 *
 * Because the number depends only on the nesting around the reading place, and never on where the
 * whole condition sits inside a larger condition, the same sub-structure gets the same elements in
 * every host. One detail matters for [Related.from]: the records are related to something that
 * exists before the collection binds its own element, so the index in `from` is counted from the
 * scope outside the collection, not from inside the collection's `where`.
 *
 * Example: in `exists (payments where exists (refunds))`, the inner collection is read inside the
 * `where` of the payments collection. Its `from` is `Element(0, "Payment")`. Inside the inner
 * `where`, `Element(0, "Refund")` is the refund and `Element(1, "Payment")` is the payment.
 */
data class Element(val up: Int, override val shape: String) : RecordRef

/**
 * A stand-in record that only the tableau creates. A placeholder has no field values: the tableau
 * uses the placeholder to say "some record of this shape" and never to pick a real record.
 */
data class Placeholder(val id: Int, override val shape: String) : RecordRef

sealed interface Condition
data object Always : Condition
data object Never : Condition

/** Every part holds. The parts are flattened, so none of them is an [And]. */
data class And(val parts: List<Condition>) : Condition

/**
 * At least one part holds. The parts are flattened, so none of them is an [Or].
 * [fromBuiltin] is true when the lowering made the choice from the definition of a built-in function (`abs`, `max`, `min`), which the author did not write as a choice.
 */
data class Or(val parts: List<Condition>, val fromBuiltin: Boolean = false) : Condition
data class Not(val inner: Condition) : Condition
data class Compare(val op: CompareOp, val left: Value, val right: Value) : Condition

/** The value is present (`x is some`). `x is none` is `Not(Present(x))`. */
data class Present(val value: Value) : Condition

/** The record is a member of the named refinement (`x is Overdue`, or a bare `Overdue`). */
data class InRefinement(val record: Value, val name: String) : Condition
data class AtLeast(val count: Long, val collection: Collection) : Condition
data class AtMost(val count: Long, val collection: Collection) : Condition

/** The record is in the refinement [name], whose definition, re-anchored on [record], is [definition]. */
data class Defined(val record: Value, val name: String, val definition: Condition) : Condition

/** A boolean derived property that holds, with its definition re-anchored. */
data class DerivedHolds(val field: Field, val definition: Condition) : Condition

/** A part of the condition that this layer cannot resolve, kept with its original text. */
data class UnresolvedCondition(val written: String, val why: String) : Condition

enum class CompareOp(val symbol: String) {
    EQ("=="), NE("!="), LT("<"), LE("<="), GT(">"), GE(">=");

    /** The operator that holds exactly when this operator does not, for values that are present. */
    fun negated(): CompareOp = when (this) {
        EQ -> NE; NE -> EQ; LT -> GE; GE -> LT; LE -> GT; GT -> LE
    }

    /** The operator to use when the two sides swap places. */
    fun mirrored(): CompareOp = when (this) {
        EQ -> EQ; NE -> NE; LT -> GT; GT -> LT; LE -> GE; GE -> LE
    }

    companion object {
        fun of(symbol: String): CompareOp? = entries.firstOrNull { it.symbol == symbol }
    }
}

sealed interface Value

/** A whole record, such as `this` or a collection element. */
data class RecordValue(val record: RecordRef) : Value

/** A field read from a record value. [owner] is the shape that the member belongs to. */
data class Field(val of: Value, val owner: String, val name: String, val type: VType, val derived: Boolean) : Value

/** The derived property [field], whose definition, re-anchored on the record the field is read from, is [definition]. */
data class DerivedValue(val field: Field, val definition: Value) : Value

/**
 * A literal such as an integer, decimal, text, boolean, none, duration, time, or empty. A literal of the kind "time" is a text that stands
 * beside a time of day and that [timeOfDayOf] reads, so the text of the literal is always a time of day.
 */
data class Literal(val kind: String, val text: String) : Value

/** The time of day that [text] spells, read as the runtime reads it (`java.time.LocalTime.parse`), or null when the text is not one. */
fun timeOfDayOf(text: String): java.time.LocalTime? = try {
    java.time.LocalTime.parse(text)
} catch (exception: java.time.format.DateTimeParseException) {
    null
}
data class Count(val collection: Collection) : Value
/**
 * The sum of [field] over [collection]. [money] says whether the summed field is an amount of money: true for money, false for any
 * other type, and null when the resolver could not tell. The linear reasoning needs the answer, because money times a decimal rounds to the cent.
 */
data class Sum(val collection: Collection, val field: String?, val money: Boolean? = null) : Value
data class Arithmetic(val op: String, val left: Value, val right: Value) : Value

/**
 * A call of the function [name] on [args].
 *
 * [type] is the type of the result without any optional wrapper, as the model's function resolver works it out from the types of
 * the arguments. The type is null when no function of that name exists, or when no signature of the function accepts the arguments,
 * or when the resolver could not work out the type of an argument and the result depends on that type.
 *
 * [mayBeAbsentWithArguments] is true when the matched signature says that the result can be absent even though every argument is
 * present. The readers of text, such as `number(text)`, are examples. The flag is false when no signature matched. A result is also
 * absent when an argument is absent, and the flag does not describe that case.
 *
 * A call is one unknown value, because a Velle function is a pure function of its arguments: two calls with the same name and the same
 * arguments give the same value.
 *
 * The resolver also writes a text test (`contains`, `starts with`, `ends with`, `matches`, `like`) as a call of type boolean, with the
 * name `operator ` followed by the operator, such as `operator starts with`, and the two operands as arguments. The name holds a space,
 * so no Velle function can have the name. The test is then read as `Compare(EQ, call, true)`. An absent operand makes the runtime read
 * the test as false, which is the same as a call that is absent.
 */
data class Call(val name: String, val args: List<Value>, val type: VType?, val mayBeAbsentWithArguments: Boolean) : Value {
    /** The text operator that this call stands for (`starts with`), or null when the call is a call of a function or another form that the resolver writes as a call. */
    val textOperator: String? get() = name.removePrefix(OPERATOR_PREFIX).takeIf { name.startsWith(OPERATOR_PREFIX) && it in TEXT_TESTS }

    /** Whether the call stands for a text written with pieces, such as `"${prefix}-1"`. The arguments are the runs and the pieces in order, and a run is a text literal. */
    val isJoin: Boolean get() = name == JOIN_NAME

    /**
     * Whether the call stands for a pattern written with pieces beside `matches`, such as `"^${prefix}-1$"`. The arguments are the runs and the
     * pieces in order. A run is pattern, and a text piece is its characters, quoted, as the runtime builds the pattern.
     */
    val isPattern: Boolean get() = name == PATTERN_NAME

    /** Whether the call stands for the test "this text is blank", which is true for a text that holds nothing but whitespace. The call has one argument. */
    val isBlankTest: Boolean get() = name == BLANK_NAME

    /** Whether the call stands for the test "this `many` of plain values holds nothing". The call has one argument, the field. */
    val isEmptyTest: Boolean get() = name == EMPTY_NAME

    /**
     * The field of a `many` of plain texts that the call tests, when the call is `tags is empty` or `tags contains "x"` with a text literal, and the field
     * is stored on a record that the branch names. The tableau reads such a call exactly, because the only facts about the call are about the one field.
     */
    val manyField: Field? get() {
        val tested = when {
            isEmptyTest -> args.singleOrNull()
            textOperator == "contains" && args.size == 2 && (args[1] as? Literal)?.kind == "text" -> args[0]
            else -> null
        }
        return (tested as? Field)?.takeIf { it.of is RecordValue && !it.derived && (it.type as? VType.CollS)?.name == "text" }
    }
}

/** The name of the call that stands for a text written with pieces. The name holds a space, so no function can have the name. */
internal const val JOIN_NAME = "operator join"

/** The name of the call that stands for a pattern written with pieces. The name holds a space, so no function can have the name. */
internal const val PATTERN_NAME = "operator pattern"

/** The name of the call that stands for the test that a text is blank. */
internal const val BLANK_NAME = "operator is blank"

/** The name of the call that stands for the test that a `many` of plain values holds nothing. */
internal const val EMPTY_NAME = "operator is empty"

/** The start of the name of a call that stands for a text test. No function name holds a space, so no function can have such a name. */
internal const val OPERATOR_PREFIX = "operator "

/** The text tests that the resolver reads as calls. */
internal val TEXT_TESTS = setOf("contains", "starts with", "ends with", "matches", "like")

/**
 * `latest(C by f1, f2)`, or `first(C by f1, f2)` when [greatest] is false: the record of [collection] with the greatest (or least)
 * ordering keys, compared by the first key, then by the second to break a tie, and so on. The value stands for a record, and
 * the value is absent when the collection is empty. The selection is deterministic: two reads of the same selection over the same
 * collection give the same record. The Reference does not say which of several tied records wins, so a reasoner may assume only that
 * the record is a member of the collection and that no member has a greater key.
 */
data class Latest(val collection: Collection, val keys: List<String>, val greatest: Boolean) : Value

/** `if condition then then else otherwise` used as a value: the value of [then] when the condition holds, and the value of [otherwise] when the condition does not hold. */
data class Conditional(val condition: Condition, val then: Value, val otherwise: Value, val fromBuiltin: Boolean = false) : Value
data object Now : Value
data object Today : Value
data class UnresolvedValue(val written: String, val why: String) : Value

enum class Direction { FORWARD, BACKWARD }

/**
 * A relationship between two shapes, named by the field that declares the link.
 * For BACKWARD, [declaredOn] holds the field that points at [target]; the related records are of
 * [declaredOn]. For FORWARD, [declaredOn] holds a `many` field whose records are of [target].
 * Example: `payments` on an Invoice is `Relationship("Payment", "invoice", "Invoice", BACKWARD, false)`.
 */
data class Relationship(
    val declaredOn: String,
    val field: String,
    val target: String,
    val direction: Direction,
    val many: Boolean,
) {
    /** The shape of the records that the relationship leads to. */
    val elementShape: String get() = if (direction == Direction.BACKWARD) declaredOn else target
}

/**
 * A set of records of shape [elementShape]. While the [where] condition is read, each record in turn
 * is the element of this collection, which the where condition names as `Element(0, elementShape)`.
 */
data class Collection(val source: Source, val elementShape: String, val where: Condition?)

sealed interface Source

/** The records related to [from] through [relationship]. */
data class Related(val from: Value, val relationship: Relationship) : Source

/** Every record of a shape, with no link to any other record. */
data class AllOf(val shape: String) : Source
data class UnresolvedSource(val written: String, val why: String) : Source

/** Whether [type], or the type inside an optional [type], is Velle's extension type `Money`. */
fun moneyType(type: VType): Boolean {
    val inner = if (type is VType.Optional) type.inner else type
    return inner is VType.Ext && inner.qualifiedName.substringAfterLast('.') == "Money"
}
