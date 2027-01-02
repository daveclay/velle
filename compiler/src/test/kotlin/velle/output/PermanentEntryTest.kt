package velle.output

import velle.*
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
        shape Member as act { name: text }

        $loanDeclaration

        act Transfer {
            loan: one Loan
            receiver: one Member
        }

        $rules

        shape MemberWithLoan = Member where $memberWithLoan
    """.trimIndent()

    private val loan = """
        shape Loan as act {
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
            shape Loan as act {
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

            shape Loan is Borrowing as act { title: text }

            shape Rental is Borrowing as act { fee: integer }
        """.trimIndent()
        val member = memberStateFlow(library(takenShape, "exists Borrowing for this", moveLoan))

        assertMayEnterAndLeave(member, "MemberWithLoan --> out : MoveLoan writes Loan.member — may flip")
    }

    @Test
    fun `a member with a loan may stop being one when the loan's holder is typed with a union`() {
        val unionHolder = """
            shape Branch as act { town: text }

            shape Holder = Member or Branch

            shape Loan as act {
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
        loan + "\n\nshape Ban as act {\n    member: one Member\n}",
        "exists Loan for this and not exists Ban for this",
        rules,
    )

    @Test
    fun `a banned member may be a member with a loan again when a rule gives the ban to another member`() {
        val moveBan = """
            act Pardon {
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
            shape Ban as act {
                member: one Member
            }

            act Pardon {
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
        shape Member as act { name: text }

        shape Loan as act {
            member: one Member
            dueOn: Date
        }

        shape Card as act {
            member: one Member
            number: text
        }

        shape Stamp as act {
            card: one Card
        }

        act Reissue {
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

    // ── a record whose start is not known ────────────────────────────────────

    private val startIsNotKnown = "which side a new Member starts on depends on its committed values"

    /** Loans can arrive with their member, so a new member is not known to start without one. */
    private fun libraryOfLoansArrivingWithTheirMember(memberWithLoan: String, rules: String) = """
        shape Member as act { name: text } with loans

        shape Loan {
            member: one Member
            title: text
            dueOn: Date
        }

        act Transfer {
            loan: one Loan
            receiver: one Member
        }

        $rules

        shape MemberWithLoan = Member where $memberWithLoan
    """.trimIndent()

    @Test
    fun `entry is permanent for a member whose loans can arrive with it, and the diagram says its start is not known`() {
        val member = memberStateFlow(libraryOfLoansArrivingWithTheirMember("exists (loans)", noRule))

        assertTrue("**MemberWithLoan** — $entryIsPermanent." in member, member)
        assertTrue("note right of pre : $startIsNotKnown" in member, member)
        assertFalse("[*] -->" in member, member)
        assertTrue("pre --> MemberWithLoan : commitMember" in member, member)
        assertTrue("exists (loans) $canNeverStopHolding" in member, member)
        assertFalse("MemberWithLoan -->" in member, member)
    }

    @Test
    fun `leaving is permanent for a member without a loan whose loans can arrive with it, and the diagram says its start is not known`() {
        val member = memberStateFlow(libraryOfLoansArrivingWithTheirMember("not exists (loans)", noRule))

        assertTrue("**MemberWithLoan** — one-way: leaving is permanent." in member, member)
        assertFalse("born a member" in member, member)
        assertTrue("note right of post : $startIsNotKnown" in member, member)
        assertFalse("[*] -->" in member, member)
        assertTrue("MemberWithLoan --> post : commitMember" in member, member)
        assertTrue("exists (loans) now holds forever" in member, member)
        assertFalse("--> MemberWithLoan" in member, member)
    }

    @Test
    fun `a member whose loans can arrive with it may stop being one with a loan when a rule gives the loan to another member`() {
        val member = memberStateFlow(libraryOfLoansArrivingWithTheirMember("exists (loans)", moveLoan))

        assertMayEnterAndLeave(member, "MemberWithLoan --> out : MoveLoan writes Loan.member — may flip")
        assertTrue("note right of out : $startIsNotKnown" in member, member)
    }

    @Test
    fun `a member whose loans can arrive with it may stop being one with a loan when a rule deletes the loan`() {
        val deleteLoan = """
            rule DeleteLoan when Transfer {
                delete loan
            }
        """.trimIndent()
        val member = memberStateFlow(libraryOfLoansArrivingWithTheirMember("exists (loans)", deleteLoan))

        assertMayEnterAndLeave(member, "MemberWithLoan --> out : DeleteLoan deletes Loan")
    }

    @Test
    fun `a member whose loans can arrive with it may stop having a loan that is not yet due as time passes`() {
        val member = memberStateFlow(libraryOfLoansArrivingWithTheirMember("exists (loans where dueOn >= today)", noRule))

        assertMayEnterAndLeave(member, "MemberWithLoan --> out : time passes")
    }

    @Test
    fun `a member without a loan whose loans can arrive with it may become one again when a rule deletes the loan`() {
        val deleteLoan = """
            rule DeleteLoan when Transfer {
                delete loan
            }
        """.trimIndent()
        val member = memberStateFlow(libraryOfLoansArrivingWithTheirMember("not exists (loans)", deleteLoan))

        assertTrue("**MemberWithLoan** — may enter and leave." in member, member)
        assertFalse("leaving is permanent" in member, member)
        assertTrue("out --> MemberWithLoan : DeleteLoan deletes Loan" in member, member)
    }

    @Test
    fun `a card of a member with a loan is entered for good, and a new card is not known to start outside`() {
        val cardOfBorrower = cards(noRule).replace("Card where exists Stamp for this and member is MemberWithLoan", "Card where member is MemberWithLoan")
        val card = DiagramGen.generate(cardOfBorrower, "Library").substringAfter("## State flow").substringAfter("### Card").substringBefore("\n### ")

        assertTrue("**CardOfBorrower** — $entryIsPermanent." in card, card)
        assertTrue("note right of pre : which side a new Card starts on depends on its committed values" in card, card)
        assertFalse("CardOfBorrower -->" in card, card)
    }

    /** A card's member goes absent when the member is deleted, so the card stops being one of a
     *  member with a loan. The arrow out is drawn, and the title does not say permanent. */
    private fun cardsOfMembersThatCanBeDeleted(cardOfBorrower: String) = """
        shape Member as act { name: text }

        shape Loan as act {
            member: one Member? initially required
            dueOn: Date
        }

        shape Card as act {
            member: one Member? initially required
            number: text
        }

        shape Stamp as act {
            card: one Card
        }

        act Expel {
            member: one Member
        }

        rule DeleteMember when Expel {
            delete member
        }

        shape MemberWithLoan = Member where exists Loan for this

        shape CardOfBorrower = Card where $cardOfBorrower
    """.trimIndent()

    @Test
    fun `a card may stop being one of a member with a loan when a rule deletes the member, whether or not its start is known`() {
        for (cardOfBorrower in listOf("member is MemberWithLoan", "exists Stamp for this and member is MemberWithLoan")) {
            val spec = cardsOfMembersThatCanBeDeleted(cardOfBorrower)
            assertTrue(Validator.validate(spec).isEmpty(), Validator.validate(spec).toString())
            val card = cardStateFlow(spec)

            assertTrue("**CardOfBorrower** — may enter and leave." in card, card)
            assertFalse(canNeverStopHolding in card, card)
            assertTrue("CardOfBorrower --> out : DeleteMember deletes Member — may flip" in card, card)
        }
    }

    @Test
    fun `every title that says permanent has no arrow the other way, and every diagram with arrows both ways says may enter and leave`() {
        val conditions = listOf("exists (loans)", "not exists (loans)", "exists Loan for this", "not exists Loan for this")
        val deleteLoan = "rule DeleteLoan when Transfer {\n    delete loan\n}"
        for (condition in conditions) for (rules in listOf(noRule, moveLoan, deleteLoan)) {
            val member = memberStateFlow(libraryOfLoansArrivingWithTheirMember(condition, rules))
            val arrows = member.lines().filter { line -> "-->" in line && "[*]" !in line }
            val arrowsIn = arrows.filter { line -> "--> MemberWithLoan" in line }
            val arrowsOut = arrows.filter { line -> "MemberWithLoan -->" in line }
            when {
                "entry is permanent" in member -> assertTrue(arrowsOut.isEmpty(), member)
                "leaving is permanent" in member -> assertTrue(arrowsIn.isEmpty(), member)
                else -> assertTrue(arrowsIn.isNotEmpty() && arrowsOut.isNotEmpty(), member)
            }
        }
    }
}
