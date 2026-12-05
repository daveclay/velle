package velle.translation

import org.sosy_lab.java_smt.api.BooleanFormula
import org.sosy_lab.java_smt.api.FormulaManager
import velle.Binary
import velle.ExistsExpr
import velle.Expr
import velle.Model
import velle.PathExpr
import velle.VType

/**
 * The values the `many` fields of values hold in an example of a rule's firing, such as `options: many text`. The
 * translation does not work out `exists (options as o where o == this.value)`: it is a value the solver chooses
 * ([UnknownReason.EXISTS]), and the runtime, which finds the field empty, then disagrees with the solver's example.
 *
 * Here each such read, in the state before the body [body] was translated from, names a value the example may put
 * among the field's values ([ExpressionTranslation.valuesPut]), and [stated] says that every such read, in either
 * state, is true exactly when the value it looks for is one of the values put. It is true of the example and not of
 * every state, so it is used only to look for a firing to show an author, never to answer what was asked.
 */
internal class ValuesOfAnExample(private val model: Model, formulas: FormulaManager, private val body: TranslatedBody) {
    private val booleans = formulas.booleanFormulaManager
    private val integers = formulas.integerFormulaManager
    private val before = body.before

    /** One read of whether [value] is among the values the field [field] of [record] holds, which the solver answered [isAmong]. */
    private class ValueLookedFor(val owner: String, val field: String, val type: VType.CollS, val record: RecordTerm, val value: Term, val isAmong: BooleanFormula)

    fun stated(): List<BooleanFormula> {
        val lookedForBefore = valuesLookedForIn(before)
        // a record named for a collection that holds one is no record of an example, so no value is put on it
        for (lookedFor in lookedForBefore.filter { lookedFor -> !before.isReadFromARecordHeld(lookedFor.record) }) {
            val isPut = booleans.makeVariable("put!${before.valuesPut.size}")
            before.valuesPut += ValuePut(lookedFor.owner, lookedFor.field, lookedFor.type, lookedFor.record, lookedFor.value, isPut)
        }
        val lookedForAfter = valuesLookedForIn(body.after).filter { lookedFor -> bodyLeavesAlone(lookedFor.field) }
        return (lookedForBefore + lookedForAfter).map { lookedFor -> booleans.equivalence(lookedFor.isAmong, isOneOfTheValuesPut(lookedFor)) }
    }

    /** Each value looked for among a `many` field's values in [state], a read made twice of the same records taken once. */
    private fun valuesLookedForIn(state: ExpressionTranslation): List<ValueLookedFor> = state.markedValues.toList()
        .distinctBy { marked -> Triple(marked.read.expression, marked.read.place.scope, marked.read.place.record.id to marked.read.place.thisRecord.id) }
        .mapNotNull { marked -> valueLookedFor(marked, state) }

    private fun isOneOfTheValuesPut(lookedFor: ValueLookedFor): BooleanFormula {
        val putAndTheSame = before.valuesPut
            .filter { put -> put.owner == lookedFor.owner && put.field == lookedFor.field }
            .mapNotNull { put -> putAndTheSame(put, lookedFor) }
        return if (putAndTheSame.isEmpty()) booleans.makeFalse() else booleans.or(putAndTheSame)
    }

    private fun putAndTheSame(put: ValuePut, lookedFor: ValueLookedFor): BooleanFormula? {
        val sameValue = before.bothThereAndTheSame(put.value, lookedFor.value) ?: return null
        return booleans.and(put.isPut, integers.equal(put.record.id, lookedFor.record.id), sameValue)
    }

    /**
     * What [marked] looks for when it is `exists (field as alias where alias == value)` over a `many` field of values
     * of the record it is read on, read in [state]; null for any other form.
     */
    private fun valueLookedFor(marked: MarkedValue, state: ExpressionTranslation): ValueLookedFor? {
        val place = marked.read.place
        val collection = (marked.read.expression as? ExistsExpr)?.collection ?: return null
        val binding = collection.bindings.singleOrNull() ?: return null
        val source = (binding.source as? PathExpr)?.takeIf { path -> path.segs.isEmpty() } ?: return null
        val declared = runCatching { model.membersOf(place.scope)[source.root] }.getOrNull()?.takeIf { member -> member.stored } ?: return null
        val type = declared.type as? VType.CollS ?: return null
        val owner = state.shapeOf(place.record) ?: return null
        val comparedWith = comparedWithTheAlias(collection.where, binding.alias ?: return null) ?: return null
        val value = runCatching { state.translate(comparedWith, place) }.getOrNull() ?: return null
        val isAmong = (marked.value as? BooleanTerm)?.let { answer -> booleans.and(answer.present, answer.value) } ?: return null
        return ValueLookedFor(owner, source.root, type, place.record, value, isAmong)
    }

    /** The other side of `alias == value` or `value == alias`; null for any other filter. */
    private fun comparedWithTheAlias(where: Expr?, alias: String): Expr? {
        val compared = (where as? Binary)?.takeIf { binary -> binary.op == "==" } ?: return null
        val aliasRead = PathExpr(alias)
        return when (aliasRead) {
            compared.left -> compared.right
            compared.right -> compared.left
            else -> null
        }
    }

    /**
     * Whether the body writes no field named [field] and creates no record that has one, so every record's field
     * holds after the body what it held before.
     */
    private fun bodyLeavesAlone(field: String): Boolean = body.effects.none { effect ->
        when (effect) {
            is Effect.Written -> effect.field == field
            is Effect.WrittenSomewhere -> effect.field == field
            is Effect.Created -> hasTheField(effect.record.shape, field)
            is Effect.CreatedSomewhere -> hasTheField(effect.shape, field)
            is Effect.Deleted, Effect.DeletedSomewhere -> false
        }
    }

    private fun hasTheField(shape: String, field: String): Boolean =
        runCatching { field in model.membersOf(shape) }.getOrDefault(true)
}
