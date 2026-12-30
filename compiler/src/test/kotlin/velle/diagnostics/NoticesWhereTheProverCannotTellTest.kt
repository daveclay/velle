package velle.diagnostics

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import velle.Validator

/**
 * Where the prover cannot tell whether a spec is safe, the compile does not fail: the check gives a notice that says what the
 * compiler could not check (checks.md, "Searching for a sequence of requests"). Each spec here reads the length of a text,
 * which the prover does not reason about exactly, so the prover neither proves the spec safe nor shows a record that breaks it.
 */
class NoticesWhereTheProverCannotTellTest {
    private fun errorCodes(spec: String) = Validator.validate(spec).filter { diagnostic -> !diagnostic.advisory }.map { diagnostic -> diagnostic.code }

    private fun noticeOf(code: String, spec: String): String {
        val notices = Validator.notices(spec).filter { notice -> notice.code == code }
        assertEquals(1, notices.size, "expected one $code notice, got: ${Validator.notices(spec)}")
        return notices.single().message
    }

    @Test
    fun `V1 - two rules that assign one field over the length of a text draw a notice, not an error`() {
        // V1 (two changes meet at one commit): `MarkLong` takes a code longer than three letters, `MarkShort` one shorter than five.
        val spec = """
            act Product {
                code: text
                label: text?
            }

            rule MarkLong when (Product where length(code) > 3) {
                this.label = "long"
            }

            rule MarkShort when (Product where length(code) < 5) {
                this.label = "short"
            }
        """.trimIndent()
        assertEquals(emptyList(), errorCodes(spec))
        val notice = noticeOf("V1", spec)
        assertTrue("could not tell whether they fire for the same record" in notice, notice)
        assertTrue("`length(code) > 3`" in notice, notice)
    }

    @Test
    fun `V2 - a guard over the length of a text draws a notice, not an error`() {
        // V2 (a rule fires too often, too late, or never): `Shorten` sets the code that its condition reads through its length.
        val spec = """
            act Product {
                code: text
                shortCode: text
            }

            shape LongCode = Product where not (length(code) <= 3)

            rule Shorten when LongCode on Daily {
                code = shortCode
            }
        """.trimIndent()
        assertEquals(emptyList(), errorCodes(spec))
        val notice = noticeOf("V2", spec)
        assertTrue("could not tell whether its body takes the record out of that condition" in notice, notice)
    }

    @Test
    fun `V18 - answers over the length of a text draw a notice, not an error`() {
        // V18 (acts and their requests): `Accept` takes a code longer than three letters, `Refuse` one shorter than three.
        val spec = """
            act Product { code: text }
            transient act Register { code: text }
            shape Registration { code: text }
            shape Rejection { code: text }
            rule Accept when (Register where length(code) > 3) {
                Registration from { code: code }
            }
            rule Refuse when (Register where length(code) < 3) {
                Rejection from { code: code }
            }
        """.trimIndent()
        assertEquals(emptyList(), errorCodes(spec))
        val notice = noticeOf("V18", spec)
        assertTrue("could not tell whether a rule or a 'never' answers every 'Register'" in notice, notice)
    }

    @Test
    fun `V4 - an after-commit rule whose guard reads the length of a text draws a notice, not an error`() {
        // V4 (a rule fires too often, too late, or never): the backup schedule is there, and only the guard is in doubt.
        val spec = """
            act Product {
                code: text
                shortCode: text
            }

            shape LongCode = Product where length(code) > 3

            rule Shorten when LongCode after commit, Hourly {
                code = shortCode
            }
        """.trimIndent()
        assertEquals(emptyList(), errorCodes(spec))
        val notice = noticeOf("V4", spec)
        assertTrue("a firing lost between the commit and the rule would never be found" in notice, notice)
    }

    @Test
    fun `V8 - a fold by a rule whose guard reads the length of a text draws a notice, not an error`() {
        // V8 (a rule fires too often, too late, or never): the balance is folded from its own value on a schedule.
        val spec = """
            act Account {
                balance: decimal initially 0
            }

            act Deposit {
                account: one Account
                amount: decimal
                note: text
                shortNote: text
            }

            rule ApplyDeposit when (Deposit where length(note) > 3) on commit, Hourly {
                account.balance = account.balance + amount
                note = shortNote
            }
        """.trimIndent()
        assertEquals(emptyList(), errorCodes(spec))
        val notice = noticeOf("V8", spec)
        assertTrue("could not tell whether the rule fires once per record" in notice, notice)
    }

    @Test
    fun `V16 - a cycle of creations whose guard reads the length of a text draws a notice, not an error`() {
        // V16 (a rule fires too often, too late, or never): `Copy` creates a Ticket, which meets Copy's own condition.
        val spec = """
            act Ticket {
                title: text
                shortTitle: text
            }

            rule Copy when (Ticket where length(title) > 3) {
                title = shortTitle
                Ticket from { title: title, shortTitle: shortTitle }
            }
        """.trimIndent()
        assertEquals(emptyList(), errorCodes(spec))
        val notice = noticeOf("V16", spec)
        assertTrue("could not tell whether 'Copy' makes its own condition false" in notice, notice)
    }
}
