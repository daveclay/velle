package conditionsolver.tableau

import conditionsolver.conditions.Condition
import conditionsolver.conditions.Conditions
import conditionsolver.conditions.Value
import velle.CaptureSchema

/**
 * The values that refinements capture, kept on the records of an example as the runtime keeps them (Reference §8, "Captured values"):
 * a record that is a member of a refinement at the end of a transaction and holds no captured value of the refinement takes the value
 * of each captured property then, and a record that is no longer a member lets the values go. The run of a transaction calls [stamped]
 * on the state it settles, so that a later step reads a captured property, such as `readyOn` of a fill ready for pickup, as a stored field.
 */
internal class CapturedValues(private val conditions: Conditions, private val evaluator: Evaluator, private val sameShape: (String, String) -> Boolean) {

    /** One refinement that captures values, with its expanded condition and the definition of each captured property. */
    private class CapturingRefinement(val schema: CaptureSchema, val condition: Condition, val definitions: List<CapturedProperty>)

    /** One captured property of a refinement: its name and its definition, written about `this`. */
    private class CapturedProperty(val name: String, val definition: Value)

    private val capturing: List<CapturingRefinement> = conditions.model.captureSchemas.mapNotNull { schema -> capturingRefinementOf(schema) }

    private fun capturingRefinementOf(schema: CaptureSchema): CapturingRefinement? {
        val refinement = conditions.refinement(schema.refinement) ?: return null
        val properties = schema.props.map { property ->
            val definition = conditions.derived(schema.refinement, property.name)?.value ?: return null
            CapturedProperty(property.name, definition)
        }
        return CapturingRefinement(schema, conditions.expanded(refinement.condition), properties)
    }

    /** [books] with the captured values of every refinement brought up to date. A record whose membership the evaluator cannot decide keeps its values. */
    fun stamped(books: Example): Example {
        if (capturing.isEmpty()) return books
        var state = books
        for (refinement in capturing) state = stampedFor(state, refinement)
        return state
    }

    private fun stampedFor(books: Example, refinement: CapturingRefinement): Example {
        val records = books.records.map { record ->
            if (!sameShape(record.shape, refinement.schema.base)) record
            else when (evaluator.holds(books, record.id, refinement.condition)) {
                true -> withValuesCaptured(books, record, refinement)
                false -> withoutValuesCaptured(record, refinement)
                null -> record
            }
        }
        return Example(records, books.now, books.today, books.showClock)
    }

    private fun withValuesCaptured(books: Example, record: ExampleRecord, refinement: CapturingRefinement): ExampleRecord {
        val missing = refinement.definitions.filter { property -> !record.values.containsKey(property.name) }
        if (missing.isEmpty()) return record
        val captured = record.values.toMutableMap()
        for (property in missing) {
            val value = evaluator.valueOf(books, record.id, property.definition)
            if (value == null && evaluator.why != null) continue
            captured[property.name] = value
        }
        return ExampleRecord(record.id, record.shape, record.label, captured, record.links, record.many)
    }

    private fun withoutValuesCaptured(record: ExampleRecord, refinement: CapturingRefinement): ExampleRecord {
        val names = refinement.definitions.map { property -> property.name }.toSet()
        if (names.none { name -> record.values.containsKey(name) }) return record
        return ExampleRecord(record.id, record.shape, record.label, record.values.filterKeys { name -> name !in names }, record.links, record.many)
    }
}
