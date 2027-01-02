package velle.diagnostics

import velle.*
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Every error and advisory says which lines of the spec its author goes to (checks.md, "Where a message points"):
 * the line of each rule, shape, and field the message names between quotes, and the line of each constraint the
 * message quotes.
 */
class PlacesInTheSpecTest {

    private val closingDormantAccounts = """
        shape Account as act {
            owner: text
            balance: integer
            dormant: boolean initially false
            closed: boolean initially false
        }

        shape DormantAccount = Account where dormant and not closed

        never (Account where closed and balance > 0)

        act MarkDormant {
            account: one Account
        }

        rule ApplyMarkDormant when MarkDormant {
            account.dormant = true
        }

        rule CloseDormant when DormantAccount on Nightly {
            closed = true
        }
    """.trimIndent()

    @Test
    fun `an error about a rule and a constraint points at the assigned field, the constraint, and the rule`() {
        val error = Validator.validate(closingDormantAccounts).single()
        assertEquals(
            listOf(
                PlaceInSpec(5, "closed: boolean initially false"),
                PlaceInSpec(10, "never (Account where closed and balance > 0)"),
                PlaceInSpec(20, "rule CloseDormant when DormantAccount on Nightly"),
            ),
            error.places,
        )
    }

    @Test
    fun `the printed error ends with one line for each place`() {
        val printed = Validator.validate(closingDormantAccounts).single().withPlaces().lines()
        assertEquals("[V10] rule 'CloseDormant' assigns 'Account.closed' on the schedule Nightly, which no act sets off", printed.first().substringBefore(", and the"))
        assertEquals(
            listOf(
                "    line 5: closed: boolean initially false",
                "    line 10: never (Account where closed and balance > 0)",
                "    line 20: rule CloseDormant when DormantAccount on Nightly",
            ),
            printed.drop(1),
        )
    }

    @Test
    fun `a field declared on the line of its shape points at that line once`() {
        val places = PlacesInTheSpec("shape Order as act { reference: text  placedOn: Date }\n\nrule Stamp when Order on Nightly {\n    reference = \"x\"\n}\n")
        assertEquals(
            listOf(PlaceInSpec(1, "shape Order as act { reference: text  placedOn: Date }"), PlaceInSpec(3, "rule Stamp when Order on Nightly")),
            places.placesNamedIn("rule 'Stamp' assigns 'Order.reference' and reads 'Order'"),
        )
    }

    @Test
    fun `a comment at the end of a line is left out of the place`() {
        val places = PlacesInTheSpec("shape Account as act {\n    balance: integer   -- The money the account holds.\n}\n")
        assertEquals(listOf(PlaceInSpec(2, "balance: integer")), places.placesNamedIn("reads 'Account.balance'"))
    }

    @Test
    fun `an advisory points at the lines it names`() {
        val spec = """
            shape Account as act {
                balance: integer
            }

            act Withdraw {
                account: one Account
                amount: integer
            }

            never (Withdraw where account.balance < 0)

            rule ApplyWithdrawal when Withdraw {
                account.balance = account.balance - amount
            }
        """.trimIndent()
        val advisory = Validator.advisories(spec).single { diagnostic -> diagnostic.code == "A11" }
        assertEquals(
            listOf(
                PlaceInSpec(1, "shape Account as act"),
                PlaceInSpec(2, "balance: integer"),
                PlaceInSpec(10, "never (Withdraw where account.balance < 0)"),
                PlaceInSpec(12, "rule ApplyWithdrawal when Withdraw"),
            ),
            advisory.places,
        )
    }

    @Test
    fun `a message that quotes what the author wrote and names no declaration points at the lines that hold each quoted text`() {
        val places = PlacesInTheSpec("shape Loan as act {\n    tags: many text\n    name: text\n}\n\nshape Tagged = Loan where tags == name\n")
        assertEquals(
            listOf(PlaceInSpec(2, "tags: many text"), PlaceInSpec(6, "shape Tagged = Loan where tags == name")),
            places.placesNamedIn("'tags == name' — compares the collection 'tags' with a text"),
        )
    }

    @Test
    fun `a message that names nothing declared in the spec points at no line`() {
        assertEquals(emptyList(), PlacesInTheSpec("shape Account as act {\n    balance: integer\n}\n").placesNamedIn("the clock is read where no clock is allowed"))
    }
}
