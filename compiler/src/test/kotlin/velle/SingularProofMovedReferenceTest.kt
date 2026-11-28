package velle

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * V12 reads `(OpenFlag for this)` as one record only when a flag that stopped being open can never
 * be open again. `OpenFlag = Flag where not exists Retirement for this` is open again when its
 * retirement is deleted, and also when a rule gives the retirement to another flag or changes
 * anything else the test reads.
 */
class SingularProofMovedReferenceTest {

    /** Flags retired by a Retirement, with the open-flag test spelled [openTest]; [rules] are appended. */
    private fun flags(openTest: String, rules: String, retirementFlag: String = "one Flag? initially required") = """
        act Account { owner: text }
        shape Flag { account: one Account, note: text }
        shape OpenFlag = Flag where $openTest
        shape Retirement { flag: $retirementFlag, note: text, endsOn: Date initially today }
        shape Flagged = Account where exists Flag for this
        rule Report when Flagged {
            Note from { body: (OpenFlag for this).note }
        }
        shape Note { body: text }
        transient act Correction { retirement: one Retirement, flag: one Flag, note: text }
    """.trimIndent() + "\n" + rules

    private val moveRetirement = "rule MoveRetirement when Correction { retirement.flag = flag }"

    private fun singularProofMessages(spec: String): List<String> =
        Validator.validate(spec).filter { diagnostic -> diagnostic.code == "V12" }.map { diagnostic -> diagnostic.message }

    private fun everyMessage(spec: String): List<String> = Validator.validate(spec).map { diagnostic -> diagnostic.message }

    private fun refusal(rule: String, field: String) = listOf(
        "rule 'Report' reads '(OpenFlag for ...)' as one record, but the compiler cannot see that a " +
            "record is never a member of 'OpenFlag' twice: rule '$rule' sets '$field', which the 'not exists' " +
            "test of 'OpenFlag' reads, so a record that left 'OpenFlag' could join it again; select one with " +
            "'latest(OpenFlag where ... by ...)' or 'first(...)' instead"
    )

    @Test
    fun `V12 - a rule giving the retirement to another flag breaks the at-most-one proof`() {
        assertEquals(refusal("MoveRetirement", "Retirement.flag"), singularProofMessages(flags("not exists Retirement for this", moveRetirement)))
    }

    @Test
    fun `V12 - a rule giving the retirement to another flag breaks the proof however the retirements are read`() {
        val spellings = listOf("not exists (Retirement where flag == this)", "not exists (retirements)", "not exists (this.retirements)",
            "not exists (Retirement for this where note == \"final\")")
        for (openTest in spellings) {
            assertEquals(refusal("MoveRetirement", "Retirement.flag"), singularProofMessages(flags(openTest, moveRetirement)), "spelled '$openTest'")
        }
    }

    @Test
    fun `V12 - a rule setting the retirement's flag to none breaks the at-most-one proof`() {
        val releaseRetirement = "rule ReleaseRetirement when Correction { retirement.flag = none }"

        assertEquals(refusal("ReleaseRetirement", "Retirement.flag"), singularProofMessages(flags("not exists Retirement for this", releaseRetirement, "one Flag?")))
    }

    @Test
    fun `V12 - a rule giving the retirement to another flag breaks the proof when the flag is declared on a shape the retirement takes`() {
        val spec = """
            act Account { owner: text }
            shape Flag { account: one Account, note: text }
            shape OpenFlag = Flag where not exists Retirement for this
            shape Closing { flag: one Flag? initially required, note: text }
            shape Retirement is Closing { reason: text }
            shape Flagged = Account where exists Flag for this
            rule Report when Flagged {
                Note from { body: (OpenFlag for this).note }
            }
            shape Note { body: text }
            transient act Correction { retirement: one Retirement, flag: one Flag }
            rule MoveRetirement when Correction { retirement.flag = flag }
        """.trimIndent()

        assertEquals(refusal("MoveRetirement", "Retirement.flag"), everyMessage(spec))
    }

    @Test
    fun `V12 - a rule setting a field the filter of the test compares breaks the at-most-one proof`() {
        val renote = "rule Renote when Correction { retirement.note = note }"

        assertEquals(refusal("Renote", "Retirement.note"), singularProofMessages(flags("not exists (retirements where note == \"final\")", renote)))
    }

    @Test
    fun `V12 - a rule setting a field of the retirement the test does not read keeps the at-most-one proof`() {
        val renote = "rule Renote when Correction { retirement.note = note }"

        assertEquals(emptyList(), everyMessage(flags("not exists Retirement for this", renote)))
        assertEquals(emptyList(), everyMessage(flags("not exists (retirements)", renote)))
    }

    @Test
    fun `V12 - a test that stops holding as time passes breaks the at-most-one proof`() {
        assertEquals(
            listOf("rule 'Report' reads '(OpenFlag for ...)' as one record, but the compiler cannot see that a " +
                "record is never a member of 'OpenFlag' twice: the 'not exists' test of 'OpenFlag' reads the date or " +
                "the time, so a record that left 'OpenFlag' could join it again as time passes; select one with " +
                "'latest(OpenFlag where ... by ...)' or 'first(...)' instead"),
            singularProofMessages(flags("not exists (retirements where endsOn >= today)", ""))
        )
    }

    @Test
    fun `V12 - a rule giving a flag to another account breaks the at-most-one proof`() {
        val spec = """
            shape Account { owner: text }
            shape Flag { account: one Account, note: text }
            shape OpenFlag = Flag where not exists Retirement for this
            shape Retirement { flag: one Flag? initially required, note: text }
            shape Flagged = Account where exists (reports) and not exists OpenFlag for this
            act Report { account: one Account }
            rule OpenFlagOnce when Flagged {
                Flag from { account: this, note: "reported" }
            }
            shape Described = Account where exists Flag for this
            rule Describe when Described {
                Note from { body: (OpenFlag for this).note }
            }
            shape Note { body: text }
            transient act Correction { flag: one Flag, account: one Account }
            rule MoveFlag when Correction { flag.account = account }
        """.trimIndent()

        assertEquals(
            listOf("rule 'Describe' reads '(OpenFlag for ...)' as one record, but rule 'MoveFlag' sets 'Flag.account', so an " +
                "'OpenFlag' could be given to a record that already has one; select one with " +
                "'latest(OpenFlag where ... by ...)' or 'first(...)' instead"),
            singularProofMessages(spec)
        )
    }
}
