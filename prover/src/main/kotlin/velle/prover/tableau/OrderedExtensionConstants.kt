package velle.prover.tableau

import velle.prover.conditions.Compare
import velle.prover.conditions.Condition
import velle.prover.conditions.Field
import velle.prover.conditions.Literal
import velle.prover.conditions.Present
import velle.prover.conditions.Rewriter
import velle.prover.conditions.Value
import java.math.BigDecimal
import velle.Model
import velle.VType
import velle.orderingOrNull

/**
 * Reads the fields of an extension type that declares an order (`velle.ext.Ordered`) as decimal numbers, so that the tableau can put the
 * fields and the number constants they are compared with in order, as Velle's runtime does with the type's own ordering.
 *
 * A type is read this way in one question only when every one of the following holds:
 * - The type reads a number constant (`Literals.fromNumber`), and is not `Money`, which the tableau already reads as a number.
 * - Every place in the question that reads a field of the type is a side of an ordered or equality comparison whose other side is a number
 *   constant or another field of the type, or a test of whether the field is present. A field that an operator or a function reads is not
 *   read as a number, because the type's operators need not act as arithmetic does.
 * - The type's ordering of the constants agrees with the order of the numbers they are written as. Then a number between two constants
 *   stands for a value of the type between the two values, and the comparisons of the question mean the same when read on the numbers.
 */
internal class OrderedExtensionConstants(private val model: Model) {
    fun rewrite(parts: List<Condition>): List<Condition> {
        val reads = TypeReads()
        parts.forEach { part -> reads.condition(part) }
        val numeric = reads.typesSeen.filter { typeName -> typeName !in reads.typesReadOtherwise && readsAsNumber(typeName, reads.constantsOf(typeName)) }.toSet()
        if (numeric.isEmpty()) return parts
        val asNumbers = FieldsAsNumbers(numeric)
        return parts.map { part -> asNumbers.condition(part) }
    }

    /** Whether the type [typeName] reads number constants, and orders [constants] as the numbers are ordered. */
    private fun readsAsNumber(typeName: String, constants: List<BigDecimal>): Boolean {
        if (typeName.substringAfterLast('.') == "Money") return false
        val type = model.registry[typeName] ?: return false
        val ordering = type.orderingOrNull ?: return false
        val fromNumber = type.literals.fromNumber ?: return false
        val values = try {
            constants.distinct().sorted().map { number -> ConstantRead(number, fromNumber(number)) }
        } catch (rejected: Exception) {
            return false
        }
        return values.zipWithNext().all { (lower, higher) -> orderAgrees(ordering, lower, higher) }
    }

    /** One number constant as written, [number], and the value of the extension type that the type reads the number as, [typeValue]. */
    private data class ConstantRead(val number: BigDecimal, val typeValue: Any)

    @Suppress("UNCHECKED_CAST")
    private fun orderAgrees(ordering: Comparator<*>, lower: ConstantRead, higher: ConstantRead): Boolean {
        val typeOrder = (ordering as Comparator<Any>).compare(lower.typeValue, higher.typeValue)
        return Integer.signum(typeOrder) == lower.number.compareTo(higher.number)
    }

    /** The name of one extension type that a question reads, as the key its constants are kept under. */
    private data class ExtensionTypeName(val name: String)

    /** The number constants compared with the fields of each extension type, kept under the type, in the order found. */
    private class ConstantsOfType {
        private val constantsByType = HashMap<ExtensionTypeName, MutableList<BigDecimal>>()

        /** The constants found for [type] so far. */
        fun constantsOf(type: ExtensionTypeName): List<BigDecimal> = constantsByType[type].orEmpty()

        /** Notes that [number] is compared with a field of [type]. */
        fun add(type: ExtensionTypeName, number: BigDecimal) {
            constantsByType.getOrPut(type) { mutableListOf() } += number
        }
    }

    /** Finds the extension types whose fields the question reads, the number constants compared with them, and the types read in any other way. */
    private inner class TypeReads : Rewriter() {
        val typesSeen = linkedSetOf<String>()
        val typesReadOtherwise = mutableSetOf<String>()
        private val constants = ConstantsOfType()

        fun constantsOf(typeName: String): List<BigDecimal> = constants.constantsOf(ExtensionTypeName(typeName))

        override fun condition(condition: Condition): Condition {
            if (condition is Present && extensionOf(condition.value) != null) {
                typesSeen += extensionOf(condition.value)!!
                visitInside(condition.value as Field)
                return condition
            }
            if (condition is Compare && comparisonOfOneType(condition)) return condition
            return super.condition(condition)
        }

        override fun value(value: Value): Value {
            extensionOf(value)?.let { typeName ->
                typesSeen += typeName
                typesReadOtherwise += typeName
            }
            return super.value(value)
        }

        /** Notes a comparison of a field of an extension type with a number constant or a field of the same type; false for any other comparison. */
        private fun comparisonOfOneType(compare: Compare): Boolean {
            val leftType = extensionOf(compare.left)
            val rightType = extensionOf(compare.right)
            val typeName = leftType ?: rightType ?: return false
            val leftFits = leftType == typeName || numberOf(compare.left) != null
            val rightFits = rightType == typeName || numberOf(compare.right) != null
            if (!leftFits || !rightFits) return false
            typesSeen += typeName
            listOfNotNull(numberOf(compare.left), numberOf(compare.right)).forEach { number -> constants.add(ExtensionTypeName(typeName), number) }
            listOf(compare.left, compare.right).filterIsInstance<Field>().forEach { field -> visitInside(field) }
            return true
        }

        /** Reads the record that a field is read from, which may hold other reads. */
        private fun visitInside(field: Field) {
            value(field.of)
        }
    }

    /** Gives every field of the [numeric] types the type `decimal`. */
    private inner class FieldsAsNumbers(private val numeric: Set<String>) : Rewriter() {
        override fun value(value: Value): Value {
            val rebuilt = super.value(value)
            if (rebuilt !is Field || extensionOf(rebuilt) !in numeric) return rebuilt
            val decimal = VType.Num("decimal")
            return rebuilt.copy(type = if (rebuilt.type is VType.Optional) VType.Optional(decimal) else decimal)
        }
    }

    private fun extensionOf(value: Value): String? {
        if (value !is Field) return null
        val declared = value.type
        val inner = if (declared is VType.Optional) declared.inner else declared
        return (inner as? VType.Ext)?.qualifiedName
    }

    private fun numberOf(value: Value): BigDecimal? {
        if (value !is Literal || (value.kind != "integer" && value.kind != "decimal")) return null
        return value.text.toBigDecimalOrNull()
    }
}
