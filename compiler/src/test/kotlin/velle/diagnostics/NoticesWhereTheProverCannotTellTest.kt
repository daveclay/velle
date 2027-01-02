package velle.diagnostics

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import velle.Validator

/**
 * Where the prover cannot tell whether a spec is safe, the compile does not fail: the check gives a notice that says what the
 * compiler could not check (checks.md, "Searching for a sequence of acts"). Each spec here tests a text against a pattern of four or
 * more digits, which the prover does not reason about exactly and which none of the texts the prover tries meets, so the prover neither
 * proves the spec safe nor shows a record that breaks it.
 */
class NoticesWhereTheProverCannotTellTest {
    private fun errorCodes(spec: String) = Validator.validate(spec).filter { diagnostic -> !diagnostic.advisory }.map { diagnostic -> diagnostic.code }

    private fun noticeOf(code: String, spec: String): String {
        val notices = Validator.notices(spec).filter { notice -> notice.code == code }
        assertEquals(1, notices.size, "expected one $code notice, got: ${Validator.notices(spec)}")
        return notices.single().message
    }

    @Test
    fun `V1 - two rules that assign one field over a pattern draw a notice, not an error`() {
        // V1 (two changes meet at one commit): `MarkLong` takes a code of four or more digits, `MarkShort` one shorter than five letters.
        val spec = """
            shape Product as act {
                code: text
                label: text?
            }

            rule MarkLong when (Product where code matches "[0-9]{4,}") {
                this.label = "long"
            }

            rule MarkShort when (Product where length(code) < 5) {
                this.label = "short"
            }
        """.trimIndent()
        assertEquals(emptyList(), errorCodes(spec))
        val notice = noticeOf("V1", spec)
        assertTrue("could not tell whether they fire for the same record" in notice, notice)
        assertTrue("`code matches \"[0-9]{4,}\"`" in notice, notice)
    }

    @Test
    fun `V2 - a guard over a pattern draws a notice, not an error`() {
        // V2 (a rule fires too often, too late, or never): `Shorten` sets the code to the short code, and its condition holds while the code
        // does not match the short code as a pattern, so the body takes the record out of its condition, which the prover cannot show.
        val spec = """
            shape Product as act {
                code: text
                shortCode: text
            }

            shape LongCode = Product where not (code matches "^${'$'}{shortCode}$")

            rule Shorten when LongCode on Daily {
                code = shortCode
            }
        """.trimIndent()
        assertEquals(emptyList(), errorCodes(spec))
        val notice = noticeOf("V2", spec)
        assertTrue("could not tell whether its body takes the record out of that condition" in notice, notice)
    }

    @Test
    fun `V18 - answers over a pattern draw a notice, not an error`() {
        // V18 (acts and their acts): `Accept` takes a code of four or more digits, and `Refuse` every other code: a code of at most three
        // digits, or a code with a character that is not a digit. Every act is answered, which the prover cannot show.
        val spec = """
            shape Product as act { code: text }
            act Register { code: text }
            shape Registration { code: text }
            shape Rejection { code: text }
            rule Accept when (Register where code matches "[0-9]{4,}") {
                Registration from { code: code }
            }
            rule Refuse when (Register where code matches "[0-9]{0,3}|.*[^0-9].*") {
                Rejection from { code: code }
            }
        """.trimIndent()
        assertEquals(emptyList(), errorCodes(spec))
        val notice = noticeOf("V18", spec)
        assertTrue("could not tell whether every 'Register' that arrives at runtime has a rule that runs for the act or a 'never' that rejects the act" in notice, notice)
    }

    @Test
    fun `V4 - an after-commit rule whose guard reads a pattern draws a notice, not an error`() {
        // V4 (a rule fires too often, too late, or never): the backup schedule is there, and only the guard is in doubt.
        val spec = """
            shape Product as act {
                code: text
                shortCode: text
            }

            shape LongCode = Product where code matches "[0-9]{4,}"

            rule Shorten when LongCode after commit, Hourly {
                code = shortCode
            }
        """.trimIndent()
        assertEquals(emptyList(), errorCodes(spec))
        val notice = noticeOf("V4", spec)
        assertTrue("a firing lost between the commit and the rule would never be found" in notice, notice)
    }

    @Test
    fun `V8 - a fold by a rule whose guard reads a pattern draws a notice, not an error`() {
        // V8 (a rule fires too often, too late, or never): the balance is folded from its own value on a schedule.
        val spec = """
            shape Account as act {
                balance: decimal initially 0
            }

            shape Deposit as act {
                account: one Account
                amount: decimal
                note: text
                shortNote: text
            }

            rule ApplyDeposit when (Deposit where note matches "[0-9]{4,}") on commit, Hourly {
                account.balance = account.balance + amount
                note = shortNote
            }
        """.trimIndent()
        assertEquals(emptyList(), errorCodes(spec))
        val notice = noticeOf("V8", spec)
        assertTrue("could not tell whether the rule fires once per record" in notice, notice)
    }

    @Test
    fun `V16 - a cycle of creations whose guard reads a pattern draws a notice, not an error`() {
        // V16 (a rule fires too often, too late, or never): `Copy` creates a Ticket, which meets Copy's own condition.
        val spec = """
            shape Ticket as act {
                title: text
                shortTitle: text
            }

            rule Copy when (Ticket where title matches "[0-9]{4,}") {
                title = shortTitle
                Ticket from { title: title, shortTitle: shortTitle }
            }
        """.trimIndent()
        assertEquals(emptyList(), errorCodes(spec))
        val notice = noticeOf("V16", spec)
        assertTrue("could not tell whether 'Copy' makes its own condition false" in notice, notice)
    }
}
