package velle.proofrun

import velle.ClosureEdge
import velle.Model
import velle.RelType
import velle.ScalarType
import velle.StoredProp
import velle.TypeRegistry
import velle.VelleSystem
import java.math.BigDecimal
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import java.util.UUID

/** What one field of an act is given in a step. A reference names a record by its place among the records that exist then. */
internal sealed interface FieldChoice {
    /** Nothing is given: the field is absent, empty, or takes its starting value. */
    data object NotGiven : FieldChoice
    data class Constant(val value: Any) : FieldChoice
    /** The record at [position] among the current records of [shapes], in the order the store holds them. */
    data class Record(val shapes: Set<String>, val position: Int) : FieldChoice
    data class Records(val shapes: Set<String>, val positions: List<Int>) : FieldChoice
}

/** One thing that happens to a system from outside: an act committed, or a schedule's tick. */
internal sealed interface Step {
    data class Act(
        val act: String,
        val fields: Map<String, FieldChoice>,
        val actor: FieldChoice.Record?,
        /** Each closure edge to the parts that arrive at it, each part its fields. */
        val parts: Map<String, List<Map<String, FieldChoice>>>,
    ) : Step {
        override fun toString(): String {
            val given = fields.filterValues { choice -> choice != FieldChoice.NotGiven }.entries.joinToString(", ") { (field, choice) -> "$field=${describe(choice)}" }
            val actorText = actor?.let { record -> " by ${describe(record)}" }.orEmpty()
            val partsText = parts.filterValues { arriving -> arriving.isNotEmpty() }.keys.joinToString("") { edge -> " with one $edge" }
            return "$act($given)$actorText$partsText"
        }
    }

    data class Tick(val schedule: String, val period: Duration) : Step {
        override fun toString() = "tick $schedule"
    }
}

private fun describe(choice: FieldChoice): String = when (choice) {
    FieldChoice.NotGiven -> "none"
    is FieldChoice.Constant -> choice.value.toString()
    is FieldChoice.Record -> "${choice.shapes.joinToString("|")}#${choice.position}"
    is FieldChoice.Records -> choice.positions.joinToString(",", "[", "]") { position -> "${choice.shapes.joinToString("|")}#$position" }
}

/**
 * The steps tried on a spec: every act with every field at its first choice, and then each field, the actor,
 * and each part in turn at each of its other choices, the rest at their first; and a tick of each schedule.
 * The values are small sets: 0, 1, and the numbers the spec compares a field with and their neighbours; each
 * text it compares a field with; each word of a type declared by its words; true and false; a few days around
 * the clock's start; the samples a registered type declares; absent for an optional field; and the first two
 * records of the shape a reference takes.
 */
internal class StepChoices(private val model: Model, private val pools: LiteralPools, private val clockStart: Instant) {

    fun steps(): List<Step> = model.exposed.flatMap { act -> actSteps(act) } + tickSteps()

    private fun tickSteps(): List<Step> =
        model.rules.values.flatMap { rule -> rule.triggers }.filter { trigger -> trigger != "commit" }.distinct()
            .map { schedule -> Step.Tick(schedule, periodOf(schedule)) }

    private fun actSteps(act: String): List<Step> {
        val fieldChoices = storedFieldsOf(act).associate { field -> field.name to choicesFor(field) }
        val actorChoices = model.actorOf(act)?.let { actor -> recordChoices(actor.shape, ACTORS_TRIED) }
        val partChoices = model.closures[act].orEmpty().filterNot { edge -> edge.byValue }
            .associate { edge -> edge.prop to listOf(emptyList<Map<String, FieldChoice>>()) + partsArrivingAt(edge) }
        val firstStep = Step.Act(
            act,
            fieldChoices.mapValues { (_, choices) -> choices.first() },
            actorChoices?.first(),
            partChoices.mapValues { (_, choices) -> choices.first() },
        )
        val fieldVariants = fieldChoices.flatMap { (field, choices) ->
            choices.drop(1).map { choice -> firstStep.copy(fields = firstStep.fields + (field to choice)) }
        }
        val actorVariants = actorChoices.orEmpty().drop(1).map { actor -> firstStep.copy(actor = actor) }
        val partVariants = partChoices.flatMap { (edge, choices) ->
            choices.drop(1).map { arriving -> firstStep.copy(parts = firstStep.parts + (edge to arriving)) }
        }
        return listOf(firstStep) + fieldVariants + actorVariants + partVariants
    }

    /** Every stored field of [shape] at its first choice. */
    private fun firstChoicesOf(shape: String): Map<String, FieldChoice> =
        storedFieldsOf(shape).associate { field -> field.name to choicesFor(field).first() }

    /**
     * The records seeded of a shape no act and no rule creates: every field at its first choice, then each
     * field in turn at each of its other choices, so a seeded record can be a member of the refinements
     * an act's `by` clause names. A required text field left at its first choice gets a text of the seed's
     * own, so the seeds do not break a key over it.
     */
    fun seedChoicesOf(shape: String): List<Map<String, FieldChoice>> {
        val fields = storedFieldsOf(shape)
        val first = firstChoicesOf(shape)
        val variants = fields.flatMap { field -> choicesFor(field).drop(1).map { choice -> first + (field.name to choice) } }
        return (listOf(first) + variants).mapIndexed { seedNumber, seed -> seed + ownTexts(fields, seed, first, seedNumber) }
    }

    private fun ownTexts(fields: List<StoredProp>, seed: Map<String, FieldChoice>, first: Map<String, FieldChoice>, seedNumber: Int): Map<String, FieldChoice> =
        fields.filter { field -> field.type == ScalarType("text", optional = false) && seed[field.name] == first[field.name] }
            .associate { field -> field.name to FieldChoice.Constant("seed $seedNumber") }

    /** One part of each shape that can arrive at [edge]: the shape itself, or each operand or taker of it,
     *  named with the key the runtime reads a part's concrete shape from. */
    private fun partsArrivingAt(edge: ClosureEdge): List<List<Map<String, FieldChoice>>> {
        if (edge.partShape in model.shapes && edge.partShape !in model.sharedShapes) return listOf(listOf(firstChoicesOf(edge.partShape) - edge.backRef))
        return model.basesOf(edge.partShape).sorted().map { concrete ->
            listOf(firstChoicesOf(concrete) - edge.backRef + (VelleSystem.SHAPE_KEY to FieldChoice.Constant(concrete)))
        }
    }

    private fun storedFieldsOf(shape: String): List<StoredProp> =
        model.shapes.getValue(shape).members.filterIsInstance<StoredProp>()

    /** The choices of [field], the one an ordinary act gives first. */
    private fun choicesFor(field: StoredProp): List<FieldChoice> {
        val given = givenChoices(field)
        return when {
            field.initially != null -> listOf(FieldChoice.NotGiven) + given
            mayBeLeftOut(field) -> given + FieldChoice.NotGiven
            else -> given
        }
    }

    private fun givenChoices(field: StoredProp): List<FieldChoice> = when (val type = field.type) {
        is RelType -> if (type.many) listOf(FieldChoice.Records(basesOf(type.shape), listOf(0))) else recordChoices(type.shape)
        is ScalarType -> scalarChoices(type, field.name)
    }

    /** An optional field is absent when left out, and a `many` field empty. */
    private fun mayBeLeftOut(field: StoredProp): Boolean = when (val type = field.type) {
        is RelType -> type.optional || type.many
        is ScalarType -> type.optional || type.many
    }

    private fun recordChoices(shape: String, records: Int = RECORDS_REFERRED_TO): List<FieldChoice.Record> =
        (0 until records).map { position -> FieldChoice.Record(basesOf(shape), position) }

    private fun basesOf(shape: String): Set<String> = model.basesOf(shape).ifEmpty { setOf(shape) }

    private fun scalarChoices(type: ScalarType, field: String): List<FieldChoice> {
        val values = scalarValues(type.name, field)
        if (!type.many) return values.map { value -> FieldChoice.Constant(value) }
        return listOf(FieldChoice.Constant(listOf(values.first())))
    }

    private fun scalarValues(typeName: String, field: String): List<Any> = when (typeName) {
        "integer", "long" -> numbers(field).filter { number -> number.stripTrailingZeros().scale() <= 0 }
        in TypeRegistry.NUMBER_NAMES -> numbers(field)
        "text" -> (listOf("a", "b") + pools.textsOf(field).sorted()).distinct()
        "boolean" -> listOf(false, true)
        "Date" -> dayOffsets().map { offset -> clockStartDate().plusDays(offset) }
        "DateTime" -> listOf(clockStart, clockStart.minusSeconds(3600), clockStart.plusSeconds(3600))
        "time" -> listOf(LocalTime.of(9, 0))
        "duration" -> listOf(Duration.ofHours(1), Duration.ZERO)
        "uuid" -> listOf(UUID.fromString("00000000-0000-0000-0000-000000000001"))
        "bytes" -> listOf(byteArrayOf(1))
        else -> registeredTypeValues(typeName)
    }

    /** 1 first, which clears a `never` over a value that is not positive; then 0; then each compared number and its neighbours. */
    private fun numbers(field: String): List<BigDecimal> {
        val compared = pools.numbersOf(field).flatMap { number -> listOf(number - BigDecimal.ONE, number, number + BigDecimal.ONE) }
        return (listOf(BigDecimal.ONE, BigDecimal.ZERO) + compared.sorted()).distinctBy { number -> number.stripTrailingZeros() }
    }

    private fun dayOffsets(): List<Long> {
        val fromDurations = pools.durationDays.flatMap { days -> listOf(-days - 1, -days, days) }
        return (listOf(0L, -1L, 1L) + fromDurations.sorted()).distinct()
    }

    private fun clockStartDate(): LocalDate = clockStart.atOffset(ZoneOffset.UTC).toLocalDate()

    /** A type declared by its words gives each word; any other registered type gives its samples. */
    private fun registeredTypeValues(typeName: String): List<Any> {
        model.enums[typeName]?.let { declared -> return declared.words }
        val samples = model.typeScope[typeName]?.samples ?: error("no values to try for the type '$typeName'")
        @Suppress("UNCHECKED_CAST")
        val neighbours = samples as velle.ext.Samples<Any>
        return listOfNotNull(neighbours.sample, neighbours.below?.invoke(neighbours.sample), neighbours.above?.invoke(neighbours.sample))
    }

    private companion object {
        /** A reference is given the first or the second record of its shape. */
        const val RECORDS_REFERRED_TO = 2
        /** An act is committed by each of the first six records of its actor's shape, which are seeded in their variety. */
        const val ACTORS_TRIED = 6
    }
}

/** How far the clock moves before a tick of [schedule]. */
private fun periodOf(schedule: String): Duration = when (schedule) {
    "QuarterHourly" -> Duration.ofMinutes(15)
    "Hourly" -> Duration.ofHours(1)
    "Weekly" -> Duration.ofDays(7)
    "Monthly" -> Duration.ofDays(30)
    else -> Duration.ofDays(1)
}
