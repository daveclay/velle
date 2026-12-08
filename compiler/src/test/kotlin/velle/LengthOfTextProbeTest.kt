package velle

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Probe for OQ282: what V39 says of a refinement that reads `length(body)`. The translation gives `length(body)` a
 * value the solver is free to choose (UnknownReason.TEXT_ORDER_OR_LENGTH), the same value each time the condition
 * reads it, and tied neither to the text `body` holds nor to a length being zero or more. So V39 relates two reads of
 * the length to each other, and misses a contradiction between the length and the text, or a length below zero.
 */
class LengthOfTextProbeTest {

    private fun messages(spec: String): List<String> = Validator.validate(spec).map { diagnostic -> diagnostic.toString() }

    private fun refinement(condition: String) = "act Post { body: text }\nshape LongPost = Post where $condition"

    @Test
    fun `a length of 40 or more is accepted`() {
        assertEquals(emptyList(), messages(refinement("length(body) >= 40")))
    }

    @Test
    fun `a length of 40 or more beside a body of five characters contradicts itself and is accepted`() {
        assertEquals(emptyList(), messages(refinement("length(body) >= 40 and body == \"short\"")))
    }

    @Test
    fun `a length below zero contradicts itself and is accepted`() {
        assertEquals(emptyList(), messages(refinement("length(body) < 0")))
    }

    @Test
    fun `two reads of the length that contradict each other are refused`() {
        val refused = "[V39] no record can ever be a 'LongPost': no Post meets 'Post where (length(body) >= 40) and " +
            "(length(body) < 3)', so nothing written over 'LongPost' ever takes effect; change its condition so that some " +
            "Post can meet it, or remove 'LongPost'"
        assertEquals(listOf(refused), messages(refinement("length(body) >= 40 and length(body) < 3")))
    }
}
