package velle.prover.tableau

/*
 * Applies the writes of a rule to an example, so that the independent evaluator can read the state after the rule has run.
 * The writes carry values that are already worked out from the state before the rule, because a rule reads the state before
 * the write and every value that the rule writes is a value of that state. This file does no reasoning: it only changes the records.
 */

/**
 * One change that a rule makes to the records. A value is null for a field that is absent. [absentRequired] says that a required field was given an absent value
 * (a selection that matched nothing, Reference section 14, "A required field given an absent value"): the firing that makes the write fails.
 */
sealed interface Write {
    /** Sets the field [field] of the record [record] to [value]. A record as the value makes the field point at that record. */
    data class Assign(val record: Int, val field: String, val value: ExValue?, val absentRequired: Boolean = false) : Write

    /** Adds a record of the shape [shape]. [values] holds every field that the new record has, and a record as the value makes the field point at that record. */
    data class Create(val shape: String, val values: FieldValues<ExValue?>, val absentRequired: List<String> = emptyList()) : Write

    /** Removes the record [record]. Records that point at the removed record keep their pointers, which are then dangling. */
    data class Delete(val record: Int) : Write

    /** Sets the field [field] of the record [record], a field that holds many records, to the records [items]. */
    data class AssignMany(val record: Int, val field: String, val items: List<Int>) : Write
}

object ApplyWrite {
    /**
     * The id that the first created record gets is one more than the highest id of [example], or [firstFreshId] when that is higher. A caller
     * that removes records between two calls passes [firstFreshId], so that a new record never takes the id of a record that was removed.
     */
    fun apply(example: Example, writes: List<Write>, firstFreshId: Int = 0): Example {
        var records = example.records
        for (write in writes) {
            records = when (write) {
                is Write.Assign -> records.map { if (it.id == write.record) assigned(it, write) else it }
                is Write.Create -> records + created(maxOf(records.maxOfOrNull { it.id }?.plus(1) ?: 0, firstFreshId), write)
                is Write.Delete -> records.filter { it.id != write.record }
                is Write.AssignMany -> records.map { if (it.id == write.record) ExampleRecord(it.id, it.shape, it.label, it.values, it.links, it.many.with(write.field, write.items)) else it }
            }
        }
        return Example(records, example.now, example.today, example.showClock)
    }

    private fun assigned(record: ExampleRecord, write: Write.Assign): ExampleRecord {
        val field = write.field
        val value = write.value
        return when {
            value is ExRecordRef -> ExampleRecord(record.id, record.shape, record.label, record.values.without(setOf(field)), record.links.with(field, value.id), record.many)
            value == null && field in record.links -> ExampleRecord(record.id, record.shape, record.label, record.values, record.links.with(field, null), record.many)
            else -> ExampleRecord(record.id, record.shape, record.label, record.values.with(field, value), record.links.without(setOf(field)), record.many)
        }
    }

    private fun created(id: Int, write: Write.Create): ExampleRecord {
        val values = linkedMapOf<String, ExValue?>()
        val links = linkedMapOf<String, Int?>()
        for ((name, value) in write.values) {
            if (value is ExRecordRef) links[name] = value.id else values[name] = value
        }
        return ExampleRecord(id, write.shape, "created by the rule", FieldValues(values), FieldValues(links))
    }
}
