package velle

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Probe for OQ282: a value the solver is free to choose is one value per spelling of the expression. The same spelling
 * read twice is the same value, so two reads of it that contradict each other are refused. Two spellings over inputs
 * the condition makes equal are two unrelated values, so a contradiction between them is accepted.
 */
class FreeValueBySpellingProbeTest {

    private fun messages(spec: String): List<String> = Validator.validate(spec).map { diagnostic -> diagnostic.toString() }

    private fun refinement(condition: String) = """
        act Post {
            body: text
            title: text
            first: integer
            second: integer
        }
        shape Odd = Post where $condition
    """.trimIndent()

    private fun refused(condition: String) = "[V39] no record can ever be a 'Odd': no Post meets 'Post where $condition', so " +
        "nothing written over 'Odd' ever takes effect; change its condition so that some Post can meet it, or remove 'Odd'"

    @Test
    fun `one length read twice in contradiction is refused`() {
        assertEquals(listOf(refused("(length(body) >= 40) and (length(body) < 3)")), messages(refinement("length(body) >= 40 and length(body) < 3")))
    }

    @Test
    fun `the lengths of two equal texts in contradiction are accepted`() {
        assertEquals(emptyList(), messages(refinement("body == title and length(body) >= 40 and length(title) < 3")))
    }

    @Test
    fun `one division read twice in contradiction is refused`() {
        assertEquals(listOf(refused("((first / 2) > 10) and ((first / 2) < 3)")), messages(refinement("first / 2 > 10 and first / 2 < 3")))
    }

    @Test
    fun `the halves of two equal numbers in contradiction are accepted`() {
        assertEquals(emptyList(), messages(refinement("first == second and first / 2 > 10 and second / 2 < 3")))
    }
}
