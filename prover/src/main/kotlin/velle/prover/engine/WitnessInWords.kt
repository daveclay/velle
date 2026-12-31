package velle.prover.engine

import velle.prover.tableau.ExText
import velle.prover.tableau.ExValue
import velle.prover.tableau.Example
import velle.prover.tableau.ExampleRecord
import velle.prover.tableau.WitnessMove
import velle.prover.tableau.WitnessResult

/**
 * The steps of a sequence that the witness search found, in a Velle author's words: "a Discard act with listing the
 * Listing from step 1", "the schedule Nightly ticks at 2026-01-02T00:00", "a Listing with price 101 is put in from
 * outside the system". A record that an earlier step made is named by its shape and that step.
 */
class WitnessInWords(private val found: WitnessResult.Found) {
    /** The step that first held each record, by the record's number in the books. */
    private val stepOfRecord = StepOfRecord()

    fun steps(): List<String> {
        val moves = found.steps.map { step -> step.move } + listOfNotNull(found.finalMove)
        val books = found.steps.map { step -> step.state }
        return moves.mapIndexed { index, move ->
            val words = moveInWords(move)
            books.getOrNull(index)?.let { state -> stepOfRecord.noteNewRecords(state, index + 1) }
            words
        }
    }

    private fun moveInWords(move: WitnessMove): String = when (move) {
        is WitnessMove.ActArrives -> {
            val act = move.records.first()
            val parts = move.records.drop(1).joinToString("") { part -> ", with ${recordInWords(part)}" }
            "${articleFor(act.shape)} ${act.shape} act${valuesInWords(act)}$parts"
        }
        is WitnessMove.Tick -> "the schedule ${move.schedule} ticks" + (move.now?.let { moment -> " at $moment" } ?: move.today?.let { day -> " on $day" } ?: "")
        is WitnessMove.Seed -> "${recordInWords(move.record)} is put in from outside the system"
    }

    private fun recordInWords(record: ExampleRecord): String = "${articleFor(record.shape)} ${record.shape}${valuesInWords(record)}"

    /** " with price 101 and listing the Listing from step 1", or nothing for a record with no values. */
    private fun valuesInWords(record: ExampleRecord): String {
        val values = record.values.map { (field, value) -> "$field ${valueInWords(value)}" }
        val links = record.links.map { (field, linked) -> "$field ${linked?.let { number -> stepOfRecord.nameOf(number) } ?: "none"}" }
        val many = record.many.map { (field, linked) -> "$field ${linked.joinToString(" and ") { number -> stepOfRecord.nameOf(number) }.ifEmpty { "none" }}" }
        val all = values + links + many
        return if (all.isEmpty()) "" else " with " + inOneList(all)
    }

    private fun valueInWords(value: ExValue?): String = when (value) {
        null -> "none"
        is ExText -> "\"${value.text}\""
        else -> value.toString()
    }

    /** The number of one record in the books, as the key that the step which first held the record is kept under. */
    private data class RecordNumber(val id: Int)

    /** The step that first held one record, and the record's shape. */
    private data class FirstHeld(val step: Int, val shape: String)

    /** Which step first held each record, and so how a later step names the record. */
    private class StepOfRecord {
        private val firstHeldByRecord = mutableMapOf<RecordNumber, FirstHeld>()

        fun noteNewRecords(books: Example, step: Int) {
            for (record in books.records) {
                val recordNumber = RecordNumber(record.id)
                if (recordNumber in firstHeldByRecord) continue
                firstHeldByRecord[recordNumber] = FirstHeld(step, record.shape)
            }
        }

        fun nameOf(recordNumber: Int): String {
            val firstHeld = firstHeldByRecord[RecordNumber(recordNumber)] ?: return "a record already in the system"
            return "the ${firstHeld.shape} from step ${firstHeld.step}"
        }
    }

    /** "a", "a and b", "a, b, and c". */
    private fun inOneList(items: List<String>): String = when (items.size) {
        1 -> items.single()
        2 -> "${items[0]} and ${items[1]}"
        else -> items.dropLast(1).joinToString(", ") + ", and " + items.last()
    }

    private fun articleFor(name: String) = if (name.first().lowercaseChar() in "aeiou") "an" else "a"
}
