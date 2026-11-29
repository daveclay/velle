package velle

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * V12 reads `(OpenDelinquencyFlag for this)` as one record only while a flag that was closed stays closed.
 * A flag is closed by a record that points at it, or by a flag of its own set to true. A rule that changes
 * either one on a shape other shapes take with `is`, or on a union, changes it on a record of each shape
 * that takes it or is an operand of it, so the proof is refused as it is for a rule written on the shape
 * the open test names.
 */
class SingularProofTakenShapeTest {

    /** Delinquency episodes, one open flag per account. A flag is open until a record of [closedBy] points at it. */
    private fun episodes(closingShapes: String, closedBy: String, rules: String) = """
        act Account { balance: decimal }
        act BalanceReport { account: one Account, reported: decimal }
        shape DelinquencyFlag { account: one Account, note: text }
    """.trimIndent() + "\n" + closingShapes.trimIndent() + "\n" + """
        shape Delinquent = Account where balance < 0
        shape OpenDelinquencyFlag = DelinquencyFlag where not exists $closedBy for this
        rule RecordBalance when BalanceReport { account.balance = reported }
        rule OpenDelinquencyEpisode when (Delinquent where not exists OpenDelinquencyFlag for this) {
            DelinquencyFlag from { account: this, note: "opened" }
        }
        rule CloseDelinquencyEpisode when leaving Delinquent {
            DelinquencyResolution from { flag: (OpenDelinquencyFlag for this), note: "closed" }
        }
        transient act Correction { closing: one Closing, resolution: one DelinquencyResolution, flag: one DelinquencyFlag, note: text }
    """.trimIndent() + "\n" + rules.trimIndent()

    /** A resolution takes the flag it closes from `Closing`, which a write-off takes too. */
    private val takenClosing = """
        shape Closing { flag: one DelinquencyFlag?, note: text }
        shape DelinquencyResolution is Closing { resolvedOn: Date initially today }
        shape WriteOff is Closing { amount: decimal }
    """

    /** A resolution and a write-off each declare the flag they close, and `Closing` is either of them. */
    private val unionClosing = """
        shape DelinquencyResolution { flag: one DelinquencyFlag?, note: text, resolvedOn: Date initially today }
        shape WriteOff { flag: one DelinquencyFlag?, note: text }
        shape Closing = DelinquencyResolution or WriteOff
    """

    private fun everyMessage(spec: String): List<String> = Validator.validate(spec).map { diagnostic -> diagnostic.message }

    private fun singularProofMessages(spec: String): List<String> =
        Validator.validate(spec).filter { diagnostic -> diagnostic.code == "V12" }.map { diagnostic -> diagnostic.message }

    private fun reopenedRefusal(reason: String) = listOf(
        "rule 'CloseDelinquencyEpisode' reads '(OpenDelinquencyFlag for ...)' as one record, but the compiler cannot see " +
            "that a record is never a member of 'OpenDelinquencyFlag' twice: $reason; select one with " +
            "'latest(OpenDelinquencyFlag where ... by ...)' or 'first(...)' instead"
    )

    private fun changedTestRefusal(rule: String, field: String) = reopenedRefusal(
        "rule '$rule' sets '$field', which the 'not exists' test of 'OpenDelinquencyFlag' reads, so a record that left " +
            "'OpenDelinquencyFlag' could join it again"
    )

    private fun deletedRecordRefusal(shape: String) = reopenedRefusal(
        "a rule deletes '$shape', so a record that left 'OpenDelinquencyFlag' because a '$shape' existed could join it " +
            "again when that '$shape' is deleted"
    )

    private val moveClosing = "rule MoveClosing when Correction { closing.flag = flag }"
    private val moveResolution = "rule MoveResolution when Correction { resolution.flag = flag }"
    private val renoteClosing = "rule RenoteClosing when Correction { closing.note = note }"
    private val deleteEveryClosing = "rule Reopen when Closing { delete this }"
    private val deleteResolution = "rule Reopen when Correction { delete resolution }"

    @Test
    fun `V12 - a rule setting another field through the taken shape keeps the at-most-one proof`() {
        assertEquals(emptyList(), everyMessage(episodes(takenClosing, closedBy = "DelinquencyResolution", rules = renoteClosing)))
        assertEquals(emptyList(), everyMessage(episodes(takenClosing, closedBy = "Closing", rules = renoteClosing)))
    }

    @Test
    fun `V12 - a resolution given to another flag through the shape it takes its flag from is refused`() {
        assertEquals(
            changedTestRefusal("MoveClosing", "Closing.flag"),
            everyMessage(episodes(takenClosing, closedBy = "DelinquencyResolution", rules = moveClosing)),
        )
    }

    @Test
    fun `V12 - a resolution given to another flag is refused when the open test reads the shape it takes its flag from`() {
        assertEquals(
            changedTestRefusal("MoveResolution", "DelinquencyResolution.flag"),
            everyMessage(episodes(takenClosing, closedBy = "Closing", rules = moveResolution)),
        )
        assertEquals(
            changedTestRefusal("MoveClosing", "Closing.flag"),
            everyMessage(episodes(takenClosing, closedBy = "Closing", rules = moveClosing)),
        )
    }

    @Test
    fun `V12 - a field two shapes each declare is not set through their union, so no such rule reaches the open test`() {
        assertEquals(
            listOf("rule 'MoveClosing' assigns through unknown member 'flag' of 'Closing'"),
            everyMessage(episodes(unionClosing, closedBy = "DelinquencyResolution", rules = moveClosing)),
        )
    }

    @Test
    fun `V12 - a resolution deleted through the shape it takes its flag from, or through a union, is refused`() {
        for (closingShapes in listOf(takenClosing, unionClosing)) {
            val spec = episodes(closingShapes, closedBy = "DelinquencyResolution", rules = deleteEveryClosing)

            assertEquals(deletedRecordRefusal("DelinquencyResolution"), singularProofMessages(spec), closingShapes)
        }
    }

    @Test
    fun `V12 - a resolution deleted is refused when the open test reads the shape it takes its flag from`() {
        for (deletion in listOf(deleteResolution, deleteEveryClosing)) {
            val spec = episodes(takenClosing, closedBy = "Closing", rules = deletion)

            assertEquals(deletedRecordRefusal("DelinquencyResolution"), singularProofMessages(spec), deletion)
        }
    }

    /** One open flag per account, where a flag is closed by `resolved`, a field it takes from `Closable`. */
    private fun latchedEpisodes(closableShapes: String, rules: String) = """
        act Account { balance: decimal }
        act BalanceReport { account: one Account, reported: decimal }
    """.trimIndent() + "\n" + closableShapes.trimIndent() + "\n" + """
        shape Delinquent = Account where balance < 0
        shape OpenDelinquencyFlag = DelinquencyFlag where not resolved
        rule RecordBalance when BalanceReport { account.balance = reported }
        rule OpenDelinquencyEpisode when (Delinquent where not exists OpenDelinquencyFlag for this) {
            DelinquencyFlag from { account: this }
        }
        rule CloseFlag when (OpenDelinquencyFlag where account is not Delinquent) { this.resolved = true }
        shape Reportable = Account where (OpenDelinquencyFlag for this).resolved == false
        transient act Dispute { closable: one Closable }
    """.trimIndent() + "\n" + rules.trimIndent()

    private val takenClosable = """
        shape Closable { resolved: boolean initially false }
        shape DelinquencyFlag is Closable { account: one Account }
        shape Hold is Closable { amount: decimal }
    """

    private val setBackRefusal = listOf(
        "shape 'Reportable' reads '(OpenDelinquencyFlag for ...)' as one record, but the compiler cannot see that a record " +
            "is never a member of 'OpenDelinquencyFlag' twice: rule 'Reopen' sets 'resolved' to something other than true, " +
            "so a record that left 'OpenDelinquencyFlag' could join it again; select one with " +
            "'latest(OpenDelinquencyFlag where ... by ...)' or 'first(...)' instead"
    )

    @Test
    fun `V12 - a closing flag set back to false through the shape it is taken from is refused`() {
        val settle = "rule Settle when Dispute { closable.resolved = true }"
        val reopen = "rule Reopen when Dispute { closable.resolved = false }"

        assertEquals(emptyList(), singularProofMessages(latchedEpisodes(takenClosable, settle)))
        assertEquals(setBackRefusal, singularProofMessages(latchedEpisodes(takenClosable, reopen)))
    }
}
