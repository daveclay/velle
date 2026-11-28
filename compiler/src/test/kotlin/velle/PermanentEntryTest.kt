package velle

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * When the state-flow diagram may say that entry to a refinement is permanent. `exists Loan for
 * this` stops holding for a member when its last loan is deleted, and also when a rule gives that
 * loan to another member or to none. The diagram says "permanent" only when no rule can do either.
 */
class PermanentEntryTest {

    private val entryIsPermanent = "one-way: entry is permanent"
    private val canNeverStopHolding = "can never stop holding"

    private fun library(loanDeclaration: String, memberWithLoan: String, rules: String) = """
        act Member { name: text }

        $loanDeclaration

        transient act Transfer {
            loan: one Loan
            receiver: one Member
        }

        $rules

        shape MemberWithLoan = Member where $memberWithLoan
    """.trimIndent()

    private val loan = """
        act Loan {
            member: one Member
            dueOn: Date
        }
    """.trimIndent()

    private val moveLoan = """
        rule MoveLoan when Transfer {
            loan.member = receiver
        }
    """.trimIndent()

    private val noRule = ""

    private fun memberStateFlow(spec: String): String =
        DiagramGen.generate(spec, "Library").substringAfter("## State flow").substringAfter("### Member").substringBefore("\n### ")

    private fun assertMayEnterAndLeave(member: String, leavingArrow: String) {
        assertTrue("**MemberWithLoan** — may enter and leave." in member, member)
        assertFalse(entryIsPermanent in member, member)
        assertFalse(canNeverStopHolding in member, member)
        assertTrue(leavingArrow in member, member)
    }

    @Test
    fun `a member with a loan may stop being one when a rule gives the loan to another member`() {
        val member = memberStateFlow(library(loan, "exists Loan for this", moveLoan))

        assertMayEnterAndLeave(member, "MemberWithLoan --> out : MoveLoan writes Loan.member — may flip")
        assertTrue("out --> MemberWithLoan : MoveLoan writes Loan.member — may flip" in member, member)
        assertTrue("out --> MemberWithLoan : commitLoan" in member, member)
    }

    @Test
    fun `entry is permanent when no rule deletes a loan and no rule sets its member`() {
        val member = memberStateFlow(library(loan, "exists Loan for this", noRule))

        assertTrue("**MemberWithLoan** — $entryIsPermanent." in member, member)
        assertTrue("exists Loan for this $canNeverStopHolding" in member, member)
        assertTrue("pre --> MemberWithLoan : commitLoan" in member, member)
        assertFalse("MemberWithLoan -->" in member, member)
    }

    @Test
    fun `entry stays permanent when a rule sets a field of the loan that does not say whose it is`() {
        val extendLoan = """
            rule ExtendLoan when Transfer {
                loan.dueOn = today
            }
        """.trimIndent()
        val member = memberStateFlow(library(loan, "exists Loan for this", extendLoan))

        assertTrue("**MemberWithLoan** — $entryIsPermanent." in member, member)
        assertFalse("MemberWithLoan -->" in member, member)
    }

    @Test
    fun `a member with a loan may stop being one when the loans are read as the member's own relationship`() {
        val member = memberStateFlow(library(loan, "exists (loans)", moveLoan))

        assertMayEnterAndLeave(member, "MemberWithLoan --> out : MoveLoan writes Loan.member — may flip")
    }

    @Test
    fun `entry is permanent for the member's own relationship when no rule sets the loan's member`() {
        val member = memberStateFlow(library(loan, "exists (loans)", noRule))

        assertTrue("**MemberWithLoan** — $entryIsPermanent." in member, member)
    }

    @Test
    fun `a member with a loan may stop being one when the loans are read as the loans naming the member`() {
        val member = memberStateFlow(library(loan, "exists (Loan where member == this)", moveLoan))

        assertMayEnterAndLeave(member, "MemberWithLoan --> out : MoveLoan writes Loan.member — may flip")
    }

    @Test
    fun `a member with a loan may stop being one when a rule sets the loan's member to none`() {
        val optionalMember = """
            act Loan {
                member: one Member?
                dueOn: Date
            }
        """.trimIndent()
        val releaseLoan = """
            rule ReleaseLoan when Transfer {
                loan.member = none
            }
        """.trimIndent()
        val member = memberStateFlow(library(optionalMember, "exists Loan for this", releaseLoan))

        assertMayEnterAndLeave(member, "MemberWithLoan --> out : ReleaseLoan writes Loan.member — may flip")
    }

    @Test
    fun `a member with a borrowing may stop being one when the member is declared on a shape the loan takes`() {
        val takenShape = """
            shape Borrowing {
                member: one Member
                dueOn: Date
            }

            act Loan is Borrowing { title: text }

            act Rental is Borrowing { fee: integer }
        """.trimIndent()
        val member = memberStateFlow(library(takenShape, "exists Borrowing for this", moveLoan))

        assertMayEnterAndLeave(member, "MemberWithLoan --> out : MoveLoan writes Loan.member — may flip")
    }

    @Test
    fun `a member with a loan may stop being one when the loan's holder is typed with a union`() {
        val unionHolder = """
            act Branch { town: text }

            shape Holder = Member or Branch

            act Loan {
                holder: one Holder
                dueOn: Date
            }
        """.trimIndent()
        val moveToReceiver = """
            rule MoveLoan when Transfer {
                loan.holder = receiver
            }
        """.trimIndent()
        val member = memberStateFlow(library(unionHolder, "exists Loan for this", moveToReceiver))

        assertMayEnterAndLeave(member, "MemberWithLoan --> out : MoveLoan writes Loan.holder — may flip")
    }

    @Test
    fun `a member without a loan may become one again when a rule gives its loan to another member`() {
        val member = memberStateFlow(library(loan, "not exists Loan for this", moveLoan))

        assertTrue("**MemberWithLoan** — may enter and leave." in member, member)
        assertFalse("leaving is permanent" in member, member)
        assertFalse("now holds forever" in member, member)
        assertTrue("out --> MemberWithLoan : MoveLoan writes Loan.member — may flip" in member, member)
    }

    @Test
    fun `leaving is permanent for a member without a loan when no rule sets the loan's member`() {
        val member = memberStateFlow(library(loan, "not exists Loan for this", noRule))

        assertTrue("**MemberWithLoan** — born a member; leaving is permanent." in member, member)
        assertTrue("exists Loan for this now holds forever" in member, member)
    }

    private fun loansAndBans(rules: String) = library(
        loan + "\n\nact Ban {\n    member: one Member\n}",
        "exists Loan for this and not exists Ban for this",
        rules,
    )

    @Test
    fun `a banned member may be a member with a loan again when a rule gives the ban to another member`() {
        val moveBan = """
            transient act Pardon {
                ban: one Ban
                receiver: one Member
            }

            rule MoveBan when Pardon {
                ban.member = receiver
            }
        """.trimIndent()
        val member = memberStateFlow(loansAndBans(moveBan))

        assertTrue("**MemberWithLoan** — may enter and leave." in member, member)
        assertFalse("never again" in member, member)
        assertFalse("can never be regained" in member, member)
        assertTrue("out --> MemberWithLoan : MoveBan writes Ban.member — may flip" in member, member)
    }

    @Test
    fun `a banned member is out for good when no rule sets the member of a loan or of a ban`() {
        val member = memberStateFlow(loansAndBans(noRule))

        assertTrue("**MemberWithLoan** — once through: enter once, leave once, never again." in member, member)
        assertTrue("exists Ban for this now holds forever" in member, member)
    }

    @Test
    fun `the diagram says why entry is permanent, and names the reference only when some rule sets one`() {
        val moveBan = """
            act Ban {
                member: one Member
            }

            transient act Pardon {
                ban: one Ban
                receiver: one Member
            }

            rule MoveBan when Pardon {
                ban.member = receiver
            }
        """.trimIndent()
        val withNoReferenceSet = DiagramGen.generate(library(loan, "exists Loan for this", noRule), "Library")
        val withAnotherReferenceSet = DiagramGen.generate(library(loan, "exists Loan for this", moveBan), "Library")

        assertTrue("an `exists` can only be satisfied — v0 never deletes — and" in withNoReferenceSet, withNoReferenceSet)
        assertTrue("exists Loan for this $canNeverStopHolding (v0 never deletes)" in withNoReferenceSet, withNoReferenceSet)
        assertTrue(
            "an `exists` can only be satisfied — v0 never deletes, and where no rule sets the reference its records are found by — and" in withAnotherReferenceSet,
            withAnotherReferenceSet,
        )
        assertTrue(
            "exists Loan for this $canNeverStopHolding (v0 never deletes, and no rule sets the reference its records are found by)" in withAnotherReferenceSet,
            withAnotherReferenceSet,
        )
    }

    private fun cards(rules: String) = """
        act Member { name: text }

        act Loan {
            member: one Member
            dueOn: Date
        }

        act Card {
            member: one Member
            number: text
        }

        act Stamp {
            card: one Card
        }

        transient act Reissue {
            card: one Card
            receiver: one Member
        }

        $rules

        shape MemberWithLoan = Member where exists Loan for this

        shape CardOfBorrower = Card where exists Stamp for this and member is MemberWithLoan
    """.trimIndent()

    private fun cardStateFlow(spec: String): String =
        DiagramGen.generate(spec, "Library").substringAfter("## State flow").substringAfter("### Card").substringBefore("\n### ")

    @Test
    fun `a card of a member with a loan may stop being one when a rule gives the card to another member`() {
        val moveCard = """
            rule MoveCard when Reissue {
                card.member = receiver
            }
        """.trimIndent()
        val card = cardStateFlow(cards(moveCard))

        assertTrue("**CardOfBorrower** — may enter and leave." in card, card)
        assertFalse(canNeverStopHolding in card, card)
        assertTrue("CardOfBorrower --> out : MoveCard writes Card.member — may flip" in card, card)
    }

    @Test
    fun `entry is permanent for a card of a member with a loan when no rule sets the member of a card or of a loan`() {
        val card = cardStateFlow(cards(noRule))

        assertTrue("**CardOfBorrower** — $entryIsPermanent." in card, card)
        assertTrue("(exists Stamp for this) and (member is MemberWithLoan) $canNeverStopHolding" in card, card)
    }
}
