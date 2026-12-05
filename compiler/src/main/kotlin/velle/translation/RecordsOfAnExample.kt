package velle.translation

import org.sosy_lab.java_smt.api.BooleanFormula
import org.sosy_lab.java_smt.api.FormulaManager
import org.sosy_lab.java_smt.api.NumeralFormula.IntegerFormula
import velle.Model
import velle.NeverDecl

/**
 * The records an example of a rule's firing is made of, and what the solver is told so that they are every record
 * there is: the records the question about [body] names, one more for each collection it reads, and one for each
 * shape a reference of theirs first reaches. Every other record read from them through a reference is said to be one
 * of these, so the example stays as small as the question, however many shapes and prohibitions the spec has.
 *
 * What [stated] says is true of the example and not of every state, so it is used only to look for a firing to show
 * an author, never to answer what was asked.
 */
internal class RecordsOfAnExample(
    private val model: Model,
    private val formulas: FormulaManager,
    private val body: TranslatedBody,
    private val assumed: List<NeverDecl>,
) {
    private val booleans = formulas.booleanFormulaManager
    private val integers = formulas.integerFormulaManager
    private val before = body.before

    /** The records the example may hold. A record named that is not among them is one of them under another name. */
    private val recordsThere = mutableListOf<RecordTerm>()

    /** Each record named that is among [recordsThere] or was said to be one of them, by its number and its shape. */
    private val recordsPlaced = mutableSetOf<Pair<IntegerFormula, String>>()

    private val recordsWithRequiredFieldsRead = mutableSetOf<Pair<IntegerFormula, String>>()

    private val eachOtherRecordIsOneOfThem = mutableListOf<BooleanFormula>()

    private val states = listOf(
        RecordsOfOneState(model, formulas, before, before, emptyList()) { recordsThere },
        RecordsOfOneState(model, formulas, body.after, before, listOf(body.step)) { recordsThere },
    )

    /**
     * What makes the records there every record there is: each required field of each is read, so the example gives
     * it a value the prohibitions allow; each prohibition taken to hold is stated of each; every collection form read
     * is what they make it; and every other record named is one of them. Saying so names more records. One of a shape
     * that has no record there yet joins them, and all is said again, at most [MOST_ROUNDS] times.
     */
    fun stated(): List<BooleanFormula> {
        nameOneMoreRecordForEachCollection()
        // the records the question names, and the one more of each collection, are all there
        recordsThere += recordsNamedSince()
        var statedOfTheRecordsThere = statedOnce()
        var rounds = 1
        while (placeTheRecordsNamedSince() && rounds < MOST_ROUNDS) {
            statedOfTheRecordsThere = statedOnce()
            rounds++
        }
        val statedOfTheValuesHeld = ValuesOfAnExample(model, formulas, body).stated()
        placeTheRecordsNamedSince()
        // the facts are read last, since each formula written above reads fields
        return statedOfTheRecordsThere + statedOfTheValuesHeld + eachOtherRecordIsOneOfThem + body.factsOfTheFormulas
    }

    private fun statedOnce(): List<BooleanFormula> {
        recordsThere.toList()
            .filter { record -> recordsWithRequiredFieldsRead.add(record.id to record.shape) }
            .forEach { record -> ExampleOfTheRecordsThere.readRequiredFieldsOf(model, before, record) }
        // read once first, since a prohibition is stated of the collections it reads, and those are stated in turn
        states.forEach { state -> state.stated() }
        val keptBefore = AssumedProhibitions(model, before, assumed).statedOfOnly(recordsThere.toList())
        return keptBefore + states.flatMap { state -> state.stated() }
    }

    /**
     * One more record for each collection read in either state, of the collection's shape: the record an `exists`
     * needs when the question names no other. The solver may make it one of the records already named, by giving it
     * that record's number. A collection read in both states, or read twice, is given one record. None is given to a
     * collection read on a record named for a collection that holds one ([ExpressionTranslation.recordsHeld]), which
     * is no record of an example.
     */
    private fun nameOneMoreRecordForEachCollection() {
        val collectionsGivenOne = mutableSetOf<Pair<String, List<String>>>()
        val collectionsRead = states.flatMap { state -> state.collectionsOfOneShape() }
            .filter { read -> !before.isReadFromARecordHeld(read.readOn) }
        var recordsGiven = 0
        for (read in collectionsRead) {
            val name = read.collection.name
            val givenOneAlready = name != null && !collectionsGivenOne.add(name.key to name.parameters.map { parameter -> parameter.toString() })
            if (givenOneAlready) continue
            before.records += RecordTerm(booleans.makeTrue(), integers.makeVariable("more!${recordsGiven++}!id"), read.shape)
        }
    }

    /**
     * Places each record named since the last call: the first of a shape with no record there joins [recordsThere],
     * and any other is said to be, when it is there, one of the records there of its shape. True when one joined.
     */
    private fun placeTheRecordsNamedSince(): Boolean {
        val howManyWereThere = recordsThere.size
        recordsNamedSince().forEach { record -> place(record) }
        return recordsThere.size > howManyWereThere
    }

    private fun recordsNamedSince(): List<RecordTerm> =
        before.records.toList().filter { record -> recordsPlaced.add(record.id to record.shape) }

    private fun place(record: RecordTerm) {
        val ofItsShape = recordsThereOfTheShapeOf(record)
        if (ofItsShape.isEmpty()) recordsThere += record
        else eachOtherRecordIsOneOfThem += booleans.implication(record.present, oneOf(ofItsShape, record))
    }

    private fun recordsThereOfTheShapeOf(record: RecordTerm): List<RecordTerm> {
        val shape = before.shapeOf(record) ?: return emptyList()
        return recordsThere.filter { there -> before.shapeOf(there) == shape }
    }

    private fun oneOf(candidates: List<RecordTerm>, record: RecordTerm): BooleanFormula =
        booleans.or(candidates.map { candidate -> booleans.and(candidate.present, integers.equal(candidate.id, record.id)) })

    private companion object {
        const val MOST_ROUNDS = 4
    }
}
