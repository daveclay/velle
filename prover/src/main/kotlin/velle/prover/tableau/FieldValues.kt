package velle.prover.tableau

/** One field of a record, by name, and the value given for it. */
data class FieldValue<out V>(val field: String, val value: V)

/** The name of one field of a record, as the key its value is kept under in a [FieldValues]. */
@JvmInline
private value class GivenField(val name: String)

/**
 * The value given for each field of one record, by the name of the field, in the order the fields were given. A field that is
 * not given has no value here at all; where [V] allows null, a field given as null is given and absent.
 */
class FieldValues<V> private constructor(private val valueByField: LinkedHashMap<GivenField, V>) : Iterable<FieldValue<V>> {
    constructor(valueByField: Map<String, V> = emptyMap()) : this(valueByField.entries.associateTo(LinkedHashMap()) { (field, value) -> GivenField(field) to value })

    /** The names of the given fields, in order. */
    val fields: Set<String> get() = valueByField.keys.mapTo(LinkedHashSet()) { field -> field.name }

    /** The given values, in the order of their fields. */
    val values: List<V> get() = valueByField.values.toList()

    /** The value given for [field], or null when the field is not given or is given as null. */
    operator fun get(field: String): V? = valueByField[GivenField(field)]

    /** The value given for [field]; the field must be given. */
    fun getValue(field: String): V = valueByField.getValue(GivenField(field))

    /** Whether [field] is given, as a value or as null. */
    operator fun contains(field: String): Boolean = GivenField(field) in valueByField

    fun isEmpty(): Boolean = valueByField.isEmpty()

    /** These values with [field] given [value], in place of an earlier value of the field. */
    fun with(field: String, value: V): FieldValues<V> = FieldValues(LinkedHashMap(valueByField).apply { put(GivenField(field), value) })

    /** These values with every field of [other] given its value there, in place of an earlier value. */
    operator fun plus(other: FieldValues<V>): FieldValues<V> = FieldValues(LinkedHashMap(valueByField).apply { putAll(other.valueByField) })

    /** These values without the fields in [left]. */
    fun without(left: Set<String>): FieldValues<V> = FieldValues(valueByField.filterTo(LinkedHashMap()) { (field, _) -> field.name !in left })

    /** These fields, each given the value that [change] makes of its field and value. */
    fun changed(change: (field: String, value: V) -> V): FieldValues<V> =
        FieldValues(valueByField.entries.associateTo(LinkedHashMap()) { (field, value) -> field to change(field.name, value) })

    override fun iterator(): Iterator<FieldValue<V>> = valueByField.map { (field, value) -> FieldValue(field.name, value) }.iterator()

    override fun equals(other: Any?): Boolean = other is FieldValues<*> && other.valueByField == valueByField

    override fun hashCode(): Int = valueByField.hashCode()

    override fun toString(): String = joinToString(", ", "{", "}") { fieldValue -> "${fieldValue.field}=${fieldValue.value}" }
}
