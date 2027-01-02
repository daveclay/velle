package velle.diagnostics

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import velle.Diagnostic
import velle.Validator

/**
 * The prover tries texts for the length of a text, a pattern built from pieces, a blank test, and `lowercase`, so a check over those forms
 * shows the record that breaks the spec, and the compile fails with the record in the message (checks.md, "An error shows how; what the
 * compiler cannot settle is a notice").
 */
class ErrorsShownOverTextFormsTest {
    private fun errors(spec: String): List<Diagnostic> = Validator.validate(spec).filter { diagnostic -> !diagnostic.advisory }

    private fun errorOf(code: String, spec: String): String {
        val found = errors(spec).filter { diagnostic -> diagnostic.code == code }
        assertEquals(1, found.size, "expected one $code error, got: ${errors(spec)}")
        return found.single().message
    }

    @Test
    fun `V1 - two rules that assign one field over the length of a text are refused with a code that sets off both`() {
        // V1 (two changes meet at one commit): a code of four letters is longer than three and shorter than five, so both rules fire.
        val spec = """
            shape Product as act {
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
        val message = errorOf("V1", spec)
        assertTrue("both can fire for one record, for example a Product with code \"aaaa\"" in message, message)
    }

    @Test
    fun `V2 - a guard over the length of a text is refused with a short code that keeps the record in the condition`() {
        // V2 (a rule fires too often, too late, or never): the short code can itself be longer than three letters, so the rule fires again.
        val spec = """
            shape Product as act {
                code: text
                shortCode: text
            }

            shape LongCode = Product where not (length(code) <= 3)

            rule Shorten when LongCode on Daily {
                code = shortCode
            }
        """.trimIndent()
        val message = errorOf("V2", spec)
        assertTrue("for example a Product with code \"text 1\" and shortCode \"text 2\" still meets its condition" in message, message)
    }

    @Test
    fun `V18 - answers over the length of a text are refused with a code that no rule answers`() {
        // V18 (acts and their acts): a code of exactly three letters is neither accepted nor refused.
        val spec = """
            shape Product as act { code: text }
            act Register { code: text }
            shape Registration { code: text }
            shape Rejection { code: text }
            rule Accept when (Register where length(code) > 3) {
                Registration from { code: code }
            }
            rule Refuse when (Register where length(code) < 3) {
                Rejection from { code: code }
            }
        """.trimIndent()
        val message = errorOf("V18", spec)
        assertTrue("a Register with code \"a-b\" can arrive at runtime with no rule that runs for the act and no 'never' that rejects the act" in message, message)
    }
}
