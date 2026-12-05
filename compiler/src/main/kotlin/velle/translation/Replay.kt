package velle.translation

import velle.Evaluator
import velle.Model
import velle.RuleDecl
import velle.Value
import velle.VelleSystem
import velle.requiredAtCreation
import java.time.Instant

/** What the evaluator said of an example. */
sealed interface Replayed {
    /** Every condition holds of the example's records. */
    data object Confirmed : Replayed

    /** [condition] does not hold of them, or the evaluator failed on it, as [said]. */
    data class Disagreed(val condition: Condition, val said: String) : Replayed
}

/** What a question about a prohibition and a rule's body asked, for its replay. */
data class NeverReplay(val rule: RuleDecl, val never: velle.NeverDecl, val conditionHeld: Boolean, val assumed: List<velle.NeverDecl>)

/** What the evaluator said of an example for a prohibition and a rule's body. */
sealed interface ProhibitionReplayed {
    /** The firing leaves a record the prohibition forbids. */
    data object Confirmed : ProhibitionReplayed

    /** The example starts from records some prohibition already forbids, [why], which no transaction leaves. */
    data class NotAStateTheRuntimeReaches(val why: String) : ProhibitionReplayed

    /** The evaluator disagrees with the question's own part of the example, as [said]. */
    data class Disagreed(val said: String) : ProhibitionReplayed
}

/** What a question about an act's whole transaction asked, for its replay: the rule that must fire, and the prohibition that must be kept. */
data class TransactionReplay(val rule: RuleDecl, val never: velle.NeverDecl)

/** In which orders of sibling firings the rules left a record a prohibition forbids, when an example's record entered their conditions. */
data class EnteringReplayed(val brokenInDeclarationOrder: Boolean, val brokenInReverseOrder: Boolean) {
    val brokenInSomeOrder: Boolean get() = brokenInDeclarationOrder || brokenInReverseOrder
    val brokenInEveryOrder: Boolean get() = brokenInDeclarationOrder && brokenInReverseOrder
}

/**
 * The replay of a solver's example through the real evaluator, the second check on the translation
 * (`wiki/Normative/checks.md` V9): the example's records are made in a system of their own, with its clock at
 * the example's moment, and each condition is read of the subject by `eval`. An example is shown to an author only when
 * the evaluator agrees.
 */
object Replay {

    fun of(model: Model, example: Example, conditions: List<Condition>): Replayed {
        // a record of a transient act is gone once the commit that made it closes, and the conditions are read after
        val system = VelleSystem(model.withEveryActKept, startTime = example.now ?: DEFAULT_MOMENT, zone = example.zone)
        return system.scope {
            val handles = madeRecords(system, example)
            val subjectHandle = handles.getValue(example.subject)
            conditions.firstNotNullOfOrNull { condition -> disagreement(system, condition, subjectHandle) } ?: Replayed.Confirmed
        }
    }

    /**
     * The replay of an example for a rule's body: the example's records are made, the rule's condition must hold for
     * the subject, the body's mutations are applied with no other rule fired, and the condition must still hold for
     * the subject, which the body must not have deleted. Confirmed means the rule would fire again for the record.
     */
    fun ofBody(model: Model, example: Example, rule: RuleDecl): Replayed {
        val system = VelleSystem(model.withEveryActKept, startTime = example.now ?: DEFAULT_MOMENT, zone = example.zone)
        val condition = Condition.Membership(rule.condition)
        return system.scope {
            val subjectHandle = madeRecords(system, example).getValue(example.subject)
            disagreement(system, condition, subjectHandle) ?: afterTheBody(system, rule, condition, subjectHandle)
        }
    }

    /**
     * The replay of an example for a prohibition and a rule's body: the example's records are made; the rule's
     * condition holds for the subject when [NeverReplay.conditionHeld] says the question took it to; no record meets
     * any of the assumed prohibitions; the body's mutations are applied with no other rule fired; and some record
     * that is still there meets the asked prohibition. Confirmed means the firing leaves the books in a state the
     * prohibition forbids, from one every prohibition allowed.
     */
    fun ofProhibition(model: Model, example: Example, asked: NeverReplay): ProhibitionReplayed {
        val system = VelleSystem(model.withEveryActKept, startTime = example.now ?: DEFAULT_MOMENT, zone = example.zone)
        return system.scope {
            val subjectHandle = madeRecords(system, example).getValue(example.subject)
            val condition = Condition.Membership(asked.rule.condition)
            val conditionFails = if (asked.conditionHeld) disagreement(system, condition, subjectHandle) else null
            when {
                conditionFails != null -> ProhibitionReplayed.Disagreed(conditionFails.said)
                else -> brokenBefore(system, asked.assumed)?.let { broken -> ProhibitionReplayed.NotAStateTheRuntimeReaches(broken) }
                    ?: prohibitionAfterTheBody(system, asked, subjectHandle)
            }
        }
    }

    /**
     * The replay of an example's record entering the conditions of the rules, with every rule fired as a commit
     * fires them: the example's other records are made, the subject is made with no field set, and one commit then
     * gives the subject every field the example names, so the subject enters each condition the example puts it in
     * and every rule that fires at a commit runs, with what it sets off. The other records are given their fields
     * inside that transaction, since opening one drops every record read before it and the store holds each record
     * as it was seeded, with no field. The transaction is then undone. Run once
     * with sibling firings in declaration order and once reversed. Broken means no record met [never] before the
     * commit and some record met it when the rules had run, which the runtime refuses at the transaction's close.
     * An example whose other records already meet [never] is not a state the runtime reaches, and shows nothing.
     */
    fun ofEntering(model: Model, example: Example, never: velle.NeverDecl): EnteringReplayed =
        EnteringReplayed(
            brokenInDeclarationOrder = brokenWhenEntered(model, example, never, reversed = false),
            brokenInReverseOrder = brokenWhenEntered(model, example, never, reversed = true),
        )

    /**
     * The replay of an example of an act's whole transaction, in which [TransactionReplay.rule] fires and
     * [TransactionReplay.never] is kept. The example's subject is the act's request, and its other records are the
     * records stored before. Each stored record is seeded as an engineer seeds one, so the runtime refuses a record no
     * store can hold; no stored record may meet any prohibition; the act is then read at its door and committed as a
     * dry run, with every rule its commit sets off. True only when the runtime accepts the commit, the rule was among
     * the rules that fired inside it, and no record meets the prohibition when the last of them has run. Anything
     * else, a failure of the runtime included, is false: the example shows nothing.
     */
    fun ofTransaction(model: Model, example: Example, asked: TransactionReplay): Boolean {
        return try {
            val system = VelleSystem(model, startTime = example.now ?: DEFAULT_MOMENT, zone = example.zone)
            system.scope { firedAndKept(system, example, asked) }
        } catch (failure: Exception) {
            false
        }
    }

    private fun firedAndKept(system: VelleSystem, example: Example, asked: TransactionReplay): Boolean {
        val storedBefore = SeededRecords(system, example)
        val request = storedBefore.suppliedFieldsOf(example.subject) ?: return false
        if (!storedBefore.seedEveryOtherRecord()) return false
        if (system.model.nevers.any { never -> forbiddenRecords(system, never).isNotEmpty() }) return false
        val act = example.subject.shape
        val actor = storedBefore.actorOf(example.subject)
        val prepared = system.actInput.prepare(act, request, emptyMap(), actor)
        val rulesFired = mutableListOf<String>()
        system.firingOrder = { pending ->
            rulesFired += pending.map { (rule, _) -> rule.name }
            pending
        }
        var keptAtClose = false
        val committed = system.envelope.dryRun(actor, keys = { system.queueKeys.ofAct(act, prepared.mutations, prepared.rootIndex) }) {
            system.commitProcessor.apply(prepared.mutations, actCommit = true)
            keptAtClose = forbiddenRecords(system, asked.never).isEmpty()
        }
        return committed.isSuccess && keptAtClose && asked.rule.name in rulesFired
    }

    private fun brokenWhenEntered(model: Model, example: Example, never: velle.NeverDecl, reversed: Boolean): Boolean {
        val system = VelleSystem(model.withEveryActKept, startTime = example.now ?: DEFAULT_MOMENT, zone = example.zone)
        if (reversed) system.firingOrder = { pending -> pending.reversed() }
        return system.scope {
            val handles = seededWithNoField(system, example)
            val entering = enteringCommit(example, handles)
            var broken = false
            if (entering.isNotEmpty()) system.envelope.dryRun { _ ->
                giveFields(system, example, handles, toRecord = { record -> record != example.subject })
                val forbiddenBefore = forbiddenRecords(system, never).isNotEmpty()
                system.commitProcessor.apply(entering)
                broken = !forbiddenBefore && forbiddenRecords(system, never).isNotEmpty()
            }
            broken
        }
    }

    /** The one commit that gives the example's subject every field the example names for it. */
    private fun enteringCommit(example: Example, handles: Map<ExampleRecord, Long>): List<velle.Mutation> {
        val subjectHandle = handles.getValue(example.subject)
        return example.fields[example.subject].orEmpty().mapNotNull { (field, value) ->
            when (value) {
                ExampleValue.Absent -> null
                is ExampleValue.Of -> velle.Mutation.Assign(subjectHandle, field, value.value)
                is ExampleValue.ReferenceTo -> velle.Mutation.Assign(subjectHandle, field, Value.VRef(handles.getValue(value.record)))
            }
        }
    }

    /** Which assumed prohibition a record of the example already meets, in words; null when none does. */
    private fun brokenBefore(system: VelleSystem, assumed: List<velle.NeverDecl>): String? {
        val broken = try {
            assumed.firstOrNull { never -> forbiddenRecords(system, never).isNotEmpty() } ?: return null
        } catch (failure: Exception) {
            return "the runtime failed on the records it found before the rule fires: ${failure.message}"
        }
        return "the records it found already meet the prohibition (${velle.Printer.prohibitionBody(broken)}) before the rule fires"
    }

    private fun prohibitionAfterTheBody(system: VelleSystem, asked: NeverReplay, subjectHandle: Long): ProhibitionReplayed {
        try {
            system.commitProcessor.applyWithNothingFired(system.ruleFiring.mutationsOf(asked.rule, subjectHandle))
        } catch (failure: Exception) {
            return ProhibitionReplayed.Disagreed("the body failed: ${failure.message}")
        }
        val forbidden = try {
            forbiddenRecords(system, asked.never)
        } catch (failure: Exception) {
            return ProhibitionReplayed.Disagreed("the runtime failed: ${failure.message}")
        }
        return if (forbidden.isNotEmpty()) ProhibitionReplayed.Confirmed
        else ProhibitionReplayed.Disagreed("the runtime finds no record the prohibition forbids after the body")
    }

    /**
     * Every record that is there and meets [never], those the store holds read from it first: the records a
     * transaction's close would refuse. A record read before keeps the fields it was read with, so a record the
     * replay gave fields is tested with them, and a record nothing has read yet is tested as the store holds it.
     */
    private fun forbiddenRecords(system: VelleSystem, never: velle.NeverDecl): List<Long> =
        system.model.basesOfExpr(never.target).flatMap { base -> system.workingSet.idsOf(base) }
            .filter { handle -> system.evaluator.memberOfRefExpr(handle, never.target) }

    private fun afterTheBody(system: VelleSystem, rule: RuleDecl, condition: Condition, subjectHandle: Long): Replayed {
        try {
            system.commitProcessor.applyWithNothingFired(system.ruleFiring.mutationsOf(rule, subjectHandle))
        } catch (failure: Exception) {
            return Replayed.Disagreed(condition, "the body failed: ${failure.message}")
        }
        if (subjectHandle in system.workingSet.pendingDeleted) return Replayed.Disagreed(condition, "the body deletes the record")
        return disagreement(system, condition, subjectHandle) ?: Replayed.Confirmed
    }

    /**
     * Each record of the example, made as a seed is, then given every field the example names. The fields are written
     * after every record exists, so two records may name each other. Called inside the system's `scope`.
     */
    internal fun madeRecords(system: VelleSystem, example: Example): Map<ExampleRecord, Long> {
        val handles = seededWithNoField(system, example)
        giveFields(system, example, handles, toRecord = { true })
        return handles
    }

    /** Each record of the example, those it only points at included, seeded with no field. */
    private fun seededWithNoField(system: VelleSystem, example: Example): Map<ExampleRecord, Long> {
        val referenced = example.fields.values.flatMap { fields -> fields.values.filterIsInstance<ExampleValue.ReferenceTo>().map { reference -> reference.record } }
        val records = (listOf(example.subject) + example.fields.keys + referenced).distinct()
        return records.associateWith { record -> system.envelope.seed(record.shape, emptyMap()) }
    }

    /**
     * Gives each record [toRecord] admits every field the example names for it, in the records the runtime has read
     * and not in the store: the fields last until a transaction opens or a record is seeded.
     */
    private fun giveFields(system: VelleSystem, example: Example, handles: Map<ExampleRecord, Long>, toRecord: (ExampleRecord) -> Boolean) {
        for ((record, fields) in example.fields) {
            if (!toRecord(record)) continue
            val instance = system.instance(handles.getValue(record)) ?: continue
            for ((field, value) in fields) {
                when (value) {
                    ExampleValue.Absent -> instance.fields.remove(field)
                    is ExampleValue.Of -> instance.fields[field] = heldByTheTypesOf(system, value.value)
                    is ExampleValue.ReferenceTo -> instance.fields[field] = Value.VRef(handles.getValue(value.record))
                }
            }
        }
        giveCapturedValues(system, example, handles, toRecord)
    }

    /**
     * Gives each record [toRecord] admits every captured value the example names for it, as the runtime holds the
     * values a record captured when it entered a refinement: read with them, the record has been in the refinement
     * since they were captured. They last as long as the fields do.
     */
    private fun giveCapturedValues(system: VelleSystem, example: Example, handles: Map<ExampleRecord, Long>, toRecord: (ExampleRecord) -> Boolean) {
        for ((record, capturedValues) in example.captured) {
            if (!toRecord(record)) continue
            val handle = handles[record] ?: continue
            val valuesByRefinement = capturedValues.entries.groupBy({ (capturedName, _) -> capturedName.refinement }, { (capturedName, value) -> capturedName.name to heldByTheTypesOf(system, value) })
            for ((refinement, values) in valuesByRefinement) system.workingSet.captures[handle to refinement] = values.toMap()
        }
    }

    /**
     * [value] as [system] holds it. The replay runs on a copy of the model, in which a type the spec declares by its
     * words is an object of its own, and the runtime tells two values apart by the type object each carries.
     */
    private fun heldByTheTypesOf(system: VelleSystem, value: Value): Value {
        if (value is Value.VVals) return value.copy(values = value.values.map { held -> heldByTheTypesOf(system, held) })
        val declaredValue = value as? Value.VExt ?: return value
        val typeOfTheSystem = system.model.registry[declaredValue.type.qualifiedName] ?: return value
        return Value.VExt(typeOfTheSystem, declaredValue.v)
    }

    private fun disagreement(system: VelleSystem, condition: Condition, subjectHandle: Long): Replayed.Disagreed? {
        val evaluator = system.evaluator
        val holds = try {
            when (condition) {
                is Condition.Membership -> evaluator.memberOfRefExpr(subjectHandle, condition.condition)
                is Condition.Predicate -> evaluator.truthy(evaluator.eval(condition.expression, Evaluator.Ctx(condition.scope, subjectHandle)))
            }
        } catch (failure: Exception) {
            return Replayed.Disagreed(condition, "the runtime failed: ${failure.message}")
        }
        return if (holds) null else Replayed.Disagreed(condition, "the runtime says it does not hold")
    }

    private val DEFAULT_MOMENT: Instant = Instant.parse("2026-01-01T09:00:00Z")
}

/**
 * The records of an example seeded into [system] through `seed`, the way an engineer's own code puts a record in the
 * store: the runtime reads every field as its type and refuses a record with a required field missing. A required
 * field the example does not name is given a value of its type, and a required reference one more record, made
 * the same way, since any value there is one a store can hold.
 */
private class SeededRecords(private val system: VelleSystem, private val example: Example) {
    private val model = system.model
    private val handles = mutableMapOf<ExampleRecord, Long>()
    private val beingSeeded = mutableSetOf<ExampleRecord>()
    private val recordsAdded = mutableMapOf<String, ExampleRecord>()
    private var textsGiven = 0

    /** Seeds every record of the example but its subject, each after the records it points at; false when one cannot be seeded. */
    fun seedEveryOtherRecord(): Boolean =
        example.fields.keys.filter { record -> record != example.subject }.all { record -> handleOf(record) != null }

    /** The handle of [record], seeded on first asking; null when it cannot be: a shape with no records of its own, or two records that need each other first. */
    private fun handleOf(record: ExampleRecord): Long? {
        handles[record]?.let { handle -> return handle }
        if (record == example.subject || !beingSeeded.add(record)) return null
        val fields = suppliedFieldsOf(record) ?: return null
        return system.envelope.seed(record.shape, system.actInput.prepareSeed(record.shape, fields)).also { handle -> handles[record] = handle }
    }

    /** The fields of [record] as a caller supplies them: every stored field the example names, and a value for each required one it does not. */
    fun suppliedFieldsOf(record: ExampleRecord): Map<String, Any?>? {
        val declaration = model.shapes[record.shape] ?: return null
        val named = example.fields[record].orEmpty()
        val supplied = mutableMapOf<String, Any?>()
        for (field in declaration.members.filterIsInstance<velle.StoredProp>()) {
            val value = named[field.name].takeUnless { value -> value == ExampleValue.Absent && field.requiredAtCreation() }
            if (value == null && !field.requiredAtCreation()) continue
            supplied[field.name] = when (value) {
                null -> anyValueFor(record.shape, field) ?: return null
                ExampleValue.Absent -> continue
                is ExampleValue.Of -> velle.unwrapped(value.value)
                is ExampleValue.ReferenceTo -> handleOf(value.record) ?: return null
            }
        }
        return supplied
    }

    /**
     * The record that commits the act [record] is the request of, for an act declared `by`: the one the example names
     * as its actor, or one more record of the actor's shape when it names none. Null for an act with no `by`.
     */
    fun actorOf(record: ExampleRecord): Long? {
        val actorField = model.shapes[record.shape]?.actor ?: return null
        val named = example.fields[record].orEmpty()[actorField.name] as? ExampleValue.ReferenceTo
        return (named?.record ?: recordAddedFor(actorField.shape))?.let { actor -> handleOf(actor) }
    }

    /** A value a required field the example does not name can hold; null when the compiler has none to give. */
    private fun anyValueFor(shape: String, field: velle.StoredProp): Any? = when (val type = field.type) {
        is velle.RelType -> recordAddedFor(type.shape)?.let { added -> handleOf(added) }
        is velle.ScalarType -> model.membersOf(shape)[field.name]?.let { member -> ExampleValues.anyValueOf(model, member.type) }?.let { value -> ofItsOwn(value) }
    }

    /**
     * [value] as a caller supplies it, a text made one no other record was given and a number made 1: a prohibition
     * more often forbids an empty text, a zero, or two records with one text than it forbids these.
     */
    private fun ofItsOwn(value: Value): Any? = when (value) {
        is Value.VText -> "any text ${++textsGiven}"
        is Value.VNum -> java.math.BigDecimal.ONE
        else -> velle.unwrapped(value)
    }

    /**
     * One more record, of a shape a reference of the type [referenced] can hold: the same record every time one of
     * that shape is asked for, so a long chain of required references adds one record a shape. Null when no shape
     * has records of its own.
     */
    private fun recordAddedFor(referenced: String): ExampleRecord? {
        val candidates = if (referenced in model.shapes && referenced !in model.sharedShapes) listOf(referenced) else model.basesOf(referenced).sorted()
        val shape = candidates.firstOrNull { candidate -> candidate in model.shapes && candidate !in model.transients } ?: return null
        return recordsAdded.getOrPut(shape) { ExampleRecord(shape, FIRST_NUMBER_ADDED - java.math.BigInteger.valueOf(recordsAdded.size.toLong())) }
    }

    private companion object {
        val FIRST_NUMBER_ADDED: java.math.BigInteger = java.math.BigInteger.valueOf(-1_000_000_000L)
    }
}
