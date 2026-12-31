package velle.prover.tableau

import velle.prover.conditions.ConditionResolver
import velle.prover.conditions.Conditions
import velle.prover.conditions.unresolvedReasons
import velle.Creation
import velle.Parser
import velle.PathExpr
import velle.Trigger
import velle.VType

/*
 * An advisory about a rule that can create a second record for the same member. The advisory never changes the kind of any finding, and the checker reports the advisory only when the
 * witness search confirms the advisory with a concrete example.
 *
 * A candidate is a rule that
 * - reacts to a record entering a shape or refinement (the trigger is not an act, not `leaving`, not `deleted`, and the rule names no schedule), and
 * - creates a record of a shape T whose link field is set to `this`, for example `Receipt from { invoice: this, sentOn: now }`.
 *
 * A record that leaves the shape and enters the shape again sets the rule off again, and the rule then creates a second T for the same record. The author may want that,
 * or may have forgotten the guard `not exists T for this`. Two cheap questions to the tableau drop the candidates that cannot have the problem:
 * - The trigger already excludes an existing T for the record (the guard is there, possibly through the definition of the shape), or
 * - A constraint already forbids two T that link to the same record (the existing error checks cover that case).
 *
 * Every other candidate goes to the witness search, which runs the acts and the rules from empty books with the independent evaluator. The advisory is reported only when
 * the search finds a settled transaction in which the rule fires for a record that already has a T, and the transaction creates another T for the same record. With no witness
 * the checker says nothing, and the candidate is listed in [SecondRecordResult.dropped] for the one who reads the log.
 */

/** The word with the article that fits the word: "a Receipt", "an Invoice". */
internal fun withArticle(word: String): String = (if (word.firstOrNull()?.lowercaseChar() in setOf('a', 'e', 'i', 'o', 'u')) "an " else "a ") + word

/** A rule that can create a second [created] record for the same [subject] record, with the witness. */
data class SecondRecordAdvisory(
    val rule: String,
    val created: String,
    val linkField: String,
    val subject: String,
    /** The trigger as written, such as `PaidInvoice`. */
    val trigger: String,
    val witness: WitnessResult.Found,
) {
    val sentence: String
        get() {
            val again = if (trigger == subject) "can meet the trigger again" else "can leave $trigger and enter $trigger again"
            return "$rule can create a second $created for the same $subject. ${withArticle(subject).replaceFirstChar { it.uppercase() }} $again, and the trigger does not check for an existing $created."
        }

    val suggestion: String
        get() = "If one $created per $subject is intended, add `not exists $created for this` to the trigger, or state a constraint."
}

/** What the search for second records ended with: the advisories, and the candidates that were dropped, each with the reason. */
data class SecondRecordResult(val advisories: List<SecondRecordAdvisory>, val dropped: List<String>, val millis: Long)

internal class SecondRecords(private val conditions: Conditions, private val search: WitnessSearch) {
    private val model = conditions.model
    private val resolver = ConditionResolver(model, readHeld = true)
    private val tableau by lazy { Tableau(conditions, moment = Moment.AtRest) }

    private class Candidate(val rule: String, val subject: String, val trigger: String, val created: String, val field: String)

    private fun candidates(): List<Candidate> {
        val out = mutableListOf<Candidate>()
        for (rule in conditions.rules) {
            val decl = rule.decl
            if (decl.trigger != Trigger.ENTRY || decl.triggers.any { it != "commit" } || decl.by != null) continue
            val subject = rule.bases.singleOrNull() ?: continue
            if (subject in model.exposed || subject in model.transients) continue
            // A record enters a plain base shape once, when the record is created, so the rule cannot fire twice for the same record.
            val plainShape = decl.condition as? velle.RefName
            if (plainShape != null && plainShape.where == null && plainShape.name in model.shapes) continue
            for (creation in decl.topCreationsOf()) {
                for (field in linkFieldsToThis(creation)) out += Candidate(rule.name, subject, velle.Printer.refExpr(decl.condition), creation.shape, field)
            }
        }
        return out
    }

    /** The fields of the creation that link to a record and that the creation sets to `this`. */
    private fun linkFieldsToThis(creation: Creation): List<String> {
        val fields = mutableListOf<String>()
        for (init in creation.fields) {
            val value = init.value as? PathExpr ?: continue
            if (value.root != "this" || value.segs.isNotEmpty()) continue
            val type = model.membersOf(creation.shape)[init.name]?.type ?: continue
            if ((if (type is VType.Optional) type.inner else type) !is VType.Inst) continue
            fields += init.name
        }
        return fields
    }

    private fun velle.RuleDecl.topCreationsOf(): List<Creation> = body.filterIsInstance<Creation>().filter { it.forExpr == null }

    /** Whether the tableau shows that the question has no answer (every branch ends in a clash). A question that cannot be asked counts as open. */
    private fun excluded(subject: String, parts: List<velle.prover.conditions.Condition>): Boolean =
        try { tableau.canAllHold(subject, parts) is Verdict.Contradictory } catch (error: RuntimeException) { false }

    /** Whether the condition asks about a collection of records of [shape] anywhere inside. */
    private fun readsShape(condition: velle.prover.conditions.Condition, shape: String): Boolean {
        var found = false
        object : velle.prover.conditions.Rewriter() {
            override fun condition(condition: velle.prover.conditions.Condition): velle.prover.conditions.Condition {
                val collection = when (condition) {
                    is velle.prover.conditions.AtLeast -> condition.collection
                    is velle.prover.conditions.AtMost -> condition.collection
                    else -> null
                }
                if (collection != null && (collection.elementShape == shape || shape in model.basesOf(collection.elementShape))) found = true
                return super.condition(condition)
            }
            override fun value(value: velle.prover.conditions.Value): velle.prover.conditions.Value {
                val collection = when (value) {
                    is velle.prover.conditions.Count -> value.collection
                    is velle.prover.conditions.Sum -> value.collection
                    is velle.prover.conditions.Latest -> value.collection
                    else -> null
                }
                if (collection != null && (collection.elementShape == shape || shape in model.basesOf(collection.elementShape))) found = true
                return super.value(value)
            }
        }.condition(condition)
        return found
    }

    fun find(): SecondRecordResult {
        val started = System.nanoTime()
        val advisories = mutableListOf<SecondRecordAdvisory>()
        val dropped = mutableListOf<String>()
        for (candidate in candidates()) {
            val rule = conditions.rules.first { it.name == candidate.rule }
            val trigger = conditions.expanded(rule.condition)
            if (trigger.unresolvedReasons().isNotEmpty()) continue
            val existing = conditions.expanded(resolver.resolveExpr(Parser.parsePredicate("exists (${candidate.created} where ${candidate.field} == this)"), candidate.subject))
            if (existing.unresolvedReasons().isNotEmpty()) continue
            // The trigger already looks at the records of the created shape (an `exists`, or a count), so the author has thought about the records that exist.
            if (readsShape(trigger, candidate.created)) continue
            // The trigger already excludes an existing record of the created shape for this record.
            if (excluded(candidate.subject, listOf(trigger, existing))) continue
            // A constraint already forbids two records of the created shape that link to the same record.
            val twice = conditions.expanded(
                resolver.resolveExpr(Parser.parsePredicate("exists (${candidate.created} as other where other.${candidate.field} == this.${candidate.field} and not (other == this))"), candidate.created),
            )
            if (excluded(candidate.created, listOf(twice))) continue
            val label = "${candidate.rule}: a second ${candidate.created} for the same ${candidate.subject}"
            val found = searchForSecond(candidate, trigger, existing)
            if (found is WitnessResult.Found) advisories += SecondRecordAdvisory(candidate.rule, candidate.created, candidate.field, candidate.subject, candidate.trigger, found)
            else dropped += "$label (no witness: ${found.summary()})"
        }
        return SecondRecordResult(advisories, dropped, (System.nanoTime() - started) / 1_000_000)
    }

    /** The target of the search: a settled transaction in which the rule fires for a record that already has a created record, and creates another for the same record. */
    private fun secondRecordTarget(candidate: Candidate): WitnessTarget =
        WitnessTarget("the rule ${candidate.rule} fires for a ${candidate.subject} that already has a ${candidate.created} and creates another") { before, _, result ->
            result.broken.isEmpty() && result.failed.isEmpty() && result.firings.any { firing ->
                firing.rule == candidate.rule && before.records.any { it.shape == candidate.created && it.links[candidate.field] == firing.record } &&
                    result.state.records.any { it.shape == candidate.created && it.links[candidate.field] == firing.record && before.record(it.id) == null }
            }
        }

    /** Runs the witness search for the candidate, guided by the example of the tableau when the tableau gives one, and unguided otherwise. */
    private fun searchForSecond(candidate: Candidate, trigger: velle.prover.conditions.Condition, existing: velle.prover.conditions.Condition): WitnessResult {
        val target = secondRecordTarget(candidate)
        return try {
            // The example of the tableau (a record with a created record already linked to it) guides the search toward the right books. The search tries without the guide first.
            val guide = (try { tableau.canAllHold(candidate.subject, listOf(trigger, existing)) } catch (error: RuntimeException) { null })
                ?.let { verdict -> (verdict as? Verdict.Possible)?.sketch?.example ?: (verdict as? Verdict.NoClashFound)?.sketch?.example }
            val guided = if (guide == null) null else search.search(target, guide, false, candidate.rule)
            if (guided is WitnessResult.Found) guided else search.search(target, null, false, candidate.rule)
        } catch (error: RuntimeException) {
            WitnessResult.CannotSearch("the search stopped: ${error.message ?: error.javaClass.simpleName}", 0)
        }
    }
}
