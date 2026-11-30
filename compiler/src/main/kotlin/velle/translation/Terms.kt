package velle.translation

import org.sosy_lab.java_smt.api.BooleanFormula
import org.sosy_lab.java_smt.api.NumeralFormula.IntegerFormula
import org.sosy_lab.java_smt.api.NumeralFormula.RationalFormula
import org.sosy_lab.java_smt.api.StringFormula
import velle.EnumType

/**
 * A Velle value as the solver sees it: whether it is present, and what it is when it is. One class per kind of
 * value `eval` produces (`compiler/src/main/kotlin/velle/Value.kt`), with the representation [ExpressionTranslation]
 * gives each type.
 */
sealed interface Term {
    val present: BooleanFormula
}

/** An `integer`, `long`, `decimal`, or `double`: a rational number, kept whole by a fact when the type is whole. */
class NumberTerm(override val present: BooleanFormula, val value: RationalFormula) : Term

/** A `text`, or a value of a type declared by its words when [words] is that type. */
class TextTerm(override val present: BooleanFormula, val value: StringFormula, val words: EnumType? = null) : Term

class BooleanTerm(override val present: BooleanFormula, val value: BooleanFormula) : Term

/** A `Date`: whole days since 1970-01-01. */
class DateTerm(override val present: BooleanFormula, val days: RationalFormula) : Term

/** A `DateTime`: seconds since 1970-01-01T00:00Z, a part of a second kept. */
class DateTimeTerm(override val present: BooleanFormula, val seconds: RationalFormula) : Term

/**
 * A `duration`: whole seconds. [literalUnit] is the unit a duration literal was written in, which `eval` keeps
 * and which decides whether a `Date` may be moved by it; null for any other duration.
 */
class DurationTerm(override val present: BooleanFormula, val seconds: RationalFormula, val literalUnit: String? = null) : Term

/** A `time`: seconds since midnight, a part of a second kept, at least 0 and below 86,400. */
class TimeTerm(override val present: BooleanFormula, val seconds: RationalFormula) : Term

/**
 * A `uuid`, `bytes`, or extension type value: a whole number standing for it, within [typeName]. Two codes are compared
 * for equality, and, for an extension type that declares an order (`velle.ext.Ordered`), by `<`, `<=`, `>`, `>=` too,
 * since each code keeps its value's place in that order.
 */
class OpaqueTerm(override val present: BooleanFormula, val code: IntegerFormula, val typeName: String) : Term

/** A reference to a record of [shape] (a shape, a refinement, or a union of shapes), named by a whole number. */
class RecordTerm(override val present: BooleanFormula, val id: IntegerFormula, val shape: String) : Term

/** A collection of records or of values. Nothing is known of what it holds (the table's M8). */
class CollectionTerm(override val present: BooleanFormula) : Term

/** `none`, or a value known only to be absent. */
class AbsentTerm(override val present: BooleanFormula) : Term
