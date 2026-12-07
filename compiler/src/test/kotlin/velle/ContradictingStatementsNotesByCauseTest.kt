package velle

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import velle.translation.NotProvenReason
import velle.translation.UnknownReason

/**
 * Counts, by cause, the notes V39 and V40 add over the specs under `examples/` and `working-docs/examples/survey/`
 * when every answer that is not a proof draws a note. It is the evidence OQ282 cites for which causes there are.
 */
class ContradictingStatementsNotesByCauseTest {

    /** The kinds of value the runtime can only work out from other stored records, which the confirming step does not supply. */
    private val kindsThatReadOtherStoredRecords = setOf(
        UnknownReason.EXISTS, UnknownReason.COUNT, UnknownReason.SUM, UnknownReason.COLLECTION,
        UnknownReason.HELD, UnknownReason.SELECTED_RECORD, UnknownReason.WALK,
    )

    @Test
    fun `the causes of the notes V39 and V40 add over the example and survey specs`() {
        val specs = File("../examples").walk().filter { file -> file.extension == "velle" && "output" !in file.path }.toList() +
            File("../working-docs/examples/survey").listFiles { file -> file.extension == "velle" }!!.toList()
        val causes = specs.flatMap { file -> reasonsCouldNotTell(file) }.map { reason -> causeInWords(reason) }
        val countByCause = causes.groupingBy { cause -> cause }.eachCount().map { (cause, count) -> "$count: $cause" }.sorted()

        assertEquals(
            listOf(
                "11: the record the solver found holds a value no field can hold",
                "151: every value not worked out reads other stored records",
                "1: a value of another kind, and no value that reads other stored records: a case in which the runtime fails; the shape of a record typed as a union of shapes",
                "1: a value of another kind, beside a value that reads other stored records: a captured value",
                "1: a value of another kind, beside a value that reads other stored records: a case in which the runtime fails",
                "1: a value of another kind, beside a value that reads other stored records: the shape of a record typed as a union of shapes",
                "22: a value of another kind, beside a value that reads other stored records: what an extension type or function computes",
                "2: a value of another kind, and no value that reads other stored records: an ordering of texts or bytes, or the length of a text",
                "2: a value of another kind, beside a value that reads other stored records: a text pattern, `like` or `matches`",
                "4: a value of another kind, beside a value that reads other stored records: a division or a remainder",
                "5: a value of another kind, and no value that reads other stored records: the shape of a record typed as a union of shapes",
            ),
            countByCause,
        )
    }

    /** The reasons V39 and V40 could not tell over the spec in [file]; none when the spec does not parse. */
    private fun reasonsCouldNotTell(file: File): List<NotProvenReason> = runCatching {
        val validator = Validator(Model(Parser.parse(file.readText())))
        validator.run()
        validator.reasonsV39AndV40CouldNotTell.toList()
    }.getOrDefault(emptyList())

    private fun causeInWords(reason: NotProvenReason): String = when (reason) {
        NotProvenReason.SolverCouldNotTell -> "the solver reached its step limit"
        is NotProvenReason.ExampleNotBuilt -> "the record the solver found holds a value no field can hold"
        is NotProvenReason.ThroughUnknowns -> causeInWords(reason.unknowns.map { unknown -> unknown.reason }.toSet())
        is NotProvenReason.FaultInVelle -> "a fault in Velle"
        is NotProvenReason.NotAsked -> "not asked"
    }

    private fun causeInWords(kinds: Set<UnknownReason>): String {
        val otherKinds = kinds - kindsThatReadOtherStoredRecords
        if (otherKinds.isEmpty()) return "every value not worked out reads other stored records"
        val named = otherKinds.map { kind -> kind.words }.sorted().joinToString("; ")
        val alone = if (otherKinds.size == kinds.size) "and no value that reads other stored records" else "beside a value that reads other stored records"
        return "a value of another kind, $alone: $named"
    }
}
