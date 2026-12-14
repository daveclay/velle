package velle.diagnostics

import velle.*
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Every error and advisory says which lines of the spec its author goes to (checks.md, "Where a message points"):
 * the line of each rule, shape, and field the message names between quotes, and the line of each prohibition the
 * message quotes.
 */
class PlacesInTheSpecTest {

    private val closingDormantAccounts = """
        act Account {
            owner: text
            balance: integer
            dormant: boolean initially false
            closed: boolean initially false
        }

        shape DormantAccount = Account where dormant and not closed

        never (Account where closed and balance > 0)

        transient act MarkDormant {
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
    fun `an error about a rule and a prohibition points at the assigned field, the prohibition, and the rule`() {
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
        assertEquals("[V10] rule 'CloseDormant' assigns 'Account.closed' on the schedule Nightly, which no request sets off", printed.first().substringBefore(", and the"))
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
        val places = PlacesInTheSpec("act Order { reference: text  placedOn: Date }\n\nrule Stamp when Order on Nightly {\n    reference = \"x\"\n}\n")
        assertEquals(
            listOf(PlaceInSpec(1, "act Order { reference: text  placedOn: Date }"), PlaceInSpec(3, "rule Stamp when Order on Nightly")),
            places.placesNamedIn("rule 'Stamp' assigns 'Order.reference' and reads 'Order'"),
        )
    }

    @Test
    fun `a comment at the end of a line is left out of the place`() {
        val places = PlacesInTheSpec("act Account {\n    balance: integer   -- The money the account holds.\n}\n")
        assertEquals(listOf(PlaceInSpec(2, "balance: integer")), places.placesNamedIn("reads 'Account.balance'"))
    }

    @Test
    fun `an advisory points at the lines it names`() {
        val spec = """
            act Account {
                balance: integer
            }

            transient act Withdraw {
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
                PlaceInSpec(1, "act Account"),
                PlaceInSpec(2, "balance: integer"),
                PlaceInSpec(10, "never (Withdraw where account.balance < 0)"),
                PlaceInSpec(12, "rule ApplyWithdrawal when Withdraw"),
            ),
            advisory.places,
        )
    }

    @Test
    fun `a message that quotes what the author wrote and names no declaration points at the lines that hold each quoted text`() {
        val places = PlacesInTheSpec("act Loan {\n    tags: many text\n    name: text\n}\n\nshape Tagged = Loan where tags == name\n")
        assertEquals(
            listOf(PlaceInSpec(2, "tags: many text"), PlaceInSpec(6, "shape Tagged = Loan where tags == name")),
            places.placesNamedIn("'tags == name' — compares the collection 'tags' with a text"),
        )
    }

    @Test
    fun `a message that names nothing declared in the spec points at no line`() {
        assertEquals(emptyList(), PlacesInTheSpec("act Account {\n    balance: integer\n}\n").placesNamedIn("the clock is read where no clock is allowed"))
    }
}
