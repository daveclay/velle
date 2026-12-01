package velle

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * V39 and V40 (checks.md): the compiler refuses a refinement or a rule's condition no record can meet, and an act
 * every record of which a prohibition checked at the act's own commit forbids. Each is two statements of one spec
 * that cannot both take effect. A prohibition that turns some requests away is not one.
 */
class ContradictingStatementsTest {

    private fun messages(spec: String): List<String> = Validator.validate(spec).map { diagnostic -> diagnostic.toString() }

    private fun notes(spec: String): List<String> = Validator.notes(spec).map { note -> note.toString() }

    private val countNotWorkedOut = "because it does not work out the value of `count(Deposit)`, since it does not reason about how many records there are"

    private val deposit = """
        act Deposit {
            amount: decimal
            flagged: boolean initially false
        }
    """.trimIndent()

    @Test
    fun `a refinement no record can be in is refused once, though a rule fires over it`() {
        val spec = """
            $deposit
            shape Odd = Deposit where amount > 5 and amount < 3
            rule Flag when Odd { flagged = true }
        """.trimIndent()
        val refused = "[V39] no record can ever be a 'Odd': no Deposit meets 'Deposit where (amount > 5) and (amount < 3)', so nothing " +
            "written over 'Odd' ever takes effect; change its condition so that some Deposit can meet it, or remove 'Odd'"
        assertEquals(listOf(refused), messages(spec))
    }

    @Test
    fun `a refinement some record can be in is accepted`() {
        val spec = """
            $deposit
            shape Large = Deposit where amount > 5 and amount < 30
            rule Flag when Large { flagged = true }
        """.trimIndent()
        assertEquals(emptyList(), messages(spec))
    }

    @Test
    fun `a rule whose own condition no record can meet is refused`() {
        val spec = """
            $deposit
            rule Flag when (Deposit where amount > 5 and amount < 3) { flagged = true }
        """.trimIndent()
        val refused = "[V39] rule 'Flag' can never fire: no Deposit meets its condition 'Deposit where (amount > 5) and (amount < 3)'; " +
            "change the condition so that some Deposit can meet it, or remove the rule"
        assertEquals(listOf(refused), messages(spec))
    }

    @Test
    fun `two prohibitions that between them forbid every deposit are refused`() {
        val spec = """
            act Deposit { amount: decimal }
            never (Deposit where amount > 5)
            never (Deposit where amount <= 5)
        """.trimIndent()
        val refused = "[V40] no 'Deposit' can ever be accepted: every Deposit meets (Deposit where amount > 5) or (Deposit where amount <= 5), " +
            "each of which the spec forbids; change one of them so that some Deposit meets neither"
        assertEquals(listOf(refused), messages(spec))
    }

    @Test
    fun `a prohibition that turns away only some deposits is accepted`() {
        val spec = """
            act Deposit { amount: decimal }
            never (Deposit where amount > 5000)
            never (Deposit where amount <= 0)
        """.trimIndent()
        assertEquals(emptyList(), messages(spec))
    }

    @Test
    fun `an act with no prohibition over it is accepted`() {
        assertEquals(emptyList(), messages("act Deposit { amount: decimal }"))
    }

    @Test
    fun `a refinement the compiler cannot settle draws a note, once, though a rule fires over it`() {
        val spec = """
            $deposit
            shape Crowded = Deposit where count(Deposit) > 5
            rule Flag when Crowded { flagged = true }
        """.trimIndent()
        assertEquals(emptyList(), messages(spec))
        assertEquals(listOf("[V39] the compiler could not tell whether any record can be a 'Crowded', $countNotWorkedOut"), notes(spec))
    }

    @Test
    fun `a rule whose own condition the compiler cannot settle draws a note`() {
        val spec = """
            $deposit
            rule Flag when (Deposit where count(Deposit) > 5) { flagged = true }
        """.trimIndent()
        assertEquals(listOf("[V39] the compiler could not tell whether rule 'Flag' can ever fire, $countNotWorkedOut"), notes(spec))
    }

    @Test
    fun `prohibitions the compiler cannot settle between them draw a note`() {
        val spec = """
            act Deposit { amount: decimal }
            never (Deposit where count(Deposit) <= 5)
        """.trimIndent()
        assertEquals(listOf("[V40] the compiler could not tell whether any 'Deposit' can ever be accepted, $countNotWorkedOut"), notes(spec))
    }

    @Test
    fun `a condition some record is shown to meet draws no note`() {
        val spec = """
            $deposit
            shape Large = Deposit where amount > 5 and amount < 30
            rule Flag when Large { flagged = true }
            never (Deposit where amount > 5000)
        """.trimIndent()
        assertEquals(emptyList(), notes(spec))
    }
}
