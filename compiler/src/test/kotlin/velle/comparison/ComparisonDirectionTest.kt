package velle.comparison

import velle.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * What the comparison of two specs says a change can make happen, under "What that changes",
 * read where the direction proofs decide it: an `exists` over a filtered collection, a rule
 * creating a record with values it gives, and a rule whose own write can only disarm its
 * condition. Each spec is compared with an empty spec, so every possible move is new.
 */
class ComparisonDirectionTest {

    private fun consequencesOf(spec: String): String {
        assertEquals(emptyList(), Validator.validate(spec), "the spec validates")
        val report = SpecComparison.report(SpecVersion("empty.velle", ""), SpecVersion("library.velle", spec))
        return report.substringAfter("## What that changes")
    }

    private fun assertSays(line: String, consequences: String) =
        assertTrue("- $line" in consequences, "expected \"$line\" in:\n$consequences")

    private fun assertDoesNotSay(line: String, consequences: String) =
        assertTrue("- $line" !in consequences, "did not expect \"$line\" in:\n$consequences")

    // ── an exists over a filtered collection moves the way its filter moves ──

    private val openAndLateLoans = """
        shape Member as act { name: text }

        shape Loan as act {
            member: one Member
            dueOn: Date
        }

        shape Return as act { loan: one Loan }

        shape Notice { member: one Member }

        shape OpenLoan = Loan where count(returns) < 1

        shape LateLoan = Loan where dueOn < today

        shape MemberWithLateLoan = Member where exists (loans where dueOn < today)

        shape MemberWithOpenLoan = Member where exists (loans where count(returns) < 1)

        rule NoticeMembers when (Member where exists (loans where count(returns) < 1) and not exists Notice for this) on Nightly {
            Notice from { member: this }
        }
    """.trimIndent()

    @Test
    fun `time passing can make a member's loan late and never not late`() {
        val consequences = consequencesOf(openAndLateLoans)

        assertSays("Time passing can now make a Loan become a LateLoan.", consequences)
        assertSays("Time passing can now make a Member become a MemberWithLateLoan.", consequences)
        assertDoesNotSay("Time passing can now make a Member stop being a MemberWithLateLoan.", consequences)
    }

    private fun lateLoans(lateLoanTest: String) = """
        shape Member as act { name: text }

        shape Loan as act {
            member: one Member
            dueOn: Date
        }

        shape MemberWithLateLoan = Member where $lateLoanTest
    """.trimIndent()

    @Test
    fun `time passing can make a member one with a late loan and never not, read as the loans naming the member`() {
        val consequences = consequencesOf(lateLoans("exists (Loan where member == this and dueOn < today)"))

        assertSays("Time passing can now make a Member become a MemberWithLateLoan.", consequences)
        assertDoesNotSay("Time passing can now make a Member stop being a MemberWithLateLoan.", consequences)
    }

    @Test
    fun `time passing can make a member one with a late loan and never not, read as the loans for the member`() {
        val consequences = consequencesOf(lateLoans("exists (Loan for this where dueOn < today)"))

        assertSays("Time passing can now make a Member become a MemberWithLateLoan.", consequences)
        assertDoesNotSay("Time passing can now make a Member stop being a MemberWithLateLoan.", consequences)
    }

    @Test
    fun `a new return can take a member's loan out of open and never put one in`() {
        val consequences = consequencesOf(openAndLateLoans)

        assertSays("A new Return can now make a Loan stop being an OpenLoan.", consequences)
        assertSays("A new Return can now make a Member stop being a MemberWithOpenLoan.", consequences)
        assertDoesNotSay("A new Return can now make a Member become a MemberWithOpenLoan.", consequences)
        assertDoesNotSay("A new Return can now cause NoticeMembers to run", consequences)
    }

    @Test
    fun `a new loan can still make a member one with an open loan and cause the notice`() {
        val consequences = consequencesOf(openAndLateLoans)

        assertSays("A new Loan can now make a Member become a MemberWithOpenLoan.", consequences)
        assertSays("A new Loan can now cause NoticeMembers to run, later rather than in the same commit.", consequences)
    }

    @Test
    fun `a rule writing the field the filter reads, with no proof of which way, moves the member both ways`() {
        val consequences = consequencesOf(
            """
            shape Member as act { name: text }

            shape Loan as act {
                member: one Member
                status: text
            }

            act MarkLost { loan: one Loan }

            rule RecordLoss when MarkLost {
                loan.status = "lost"
            }

            shape MemberWithLostLoan = Member where exists (loans where status == "lost")
            """.trimIndent()
        )

        assertSays("RecordLoss setting Loan's status can now make a Member become a MemberWithLostLoan.", consequences)
        assertSays("RecordLoss setting Loan's status can now make a Member stop being a MemberWithLostLoan.", consequences)
    }

    @Test
    fun `a rule putting a book on a member's list moves the member both ways, though time moves each book one way`() {
        val consequences = consequencesOf(
            """
            shape Book as act {
                title: text
                dueOn: Date
            }

            shape Member as act {
                name: text
                books: many Book
            }

            act Lend {
                member: one Member
                book: one Book
            }

            rule AddBook when Lend {
                member.books = member.books + book
            }

            shape MemberWithLateBook = Member where exists (books where dueOn < today)
            """.trimIndent()
        )

        assertSays("AddBook setting Member's books can now make a Member become a MemberWithLateBook.", consequences)
        assertSays("AddBook setting Member's books can now make a Member stop being a MemberWithLateBook.", consequences)
        assertSays("Time passing can now make a Member become a MemberWithLateBook.", consequences)
        assertDoesNotSay("Time passing can now make a Member stop being a MemberWithLateBook.", consequences)
    }

    // ── a rule re-pointing a reference moves the record on the other side ────

    private fun movingLoans(lateLoanTest: String) = """
        shape Member as act { name: text }

        shape Loan as act {
            member: one Member
            dueOn: Date
        }

        act Transfer {
            loan: one Loan
            receiver: one Member
        }

        rule MoveLoan when Transfer {
            loan.member = receiver
        }

        shape MemberWithLateLoan = Member where $lateLoanTest
    """.trimIndent()

    @Test
    fun `a rule moving a loan to another member, read through the member's loans, moves members both ways`() {
        val consequences = consequencesOf(movingLoans("exists (loans where dueOn < today)"))

        assertSays("MoveLoan setting Loan's member can now make a Member become a MemberWithLateLoan.", consequences)
        assertSays("MoveLoan setting Loan's member can now make a Member stop being a MemberWithLateLoan.", consequences)
    }

    @Test
    fun `a rule moving a loan to another member, read as the loans naming the member, moves members both ways`() {
        val consequences = consequencesOf(movingLoans("exists (Loan where member == this and dueOn < today)"))

        assertSays("MoveLoan setting Loan's member can now make a Member become a MemberWithLateLoan.", consequences)
        assertSays("MoveLoan setting Loan's member can now make a Member stop being a MemberWithLateLoan.", consequences)
    }

    @Test
    fun `a rule moving a loan to another member, read as the loans for the member, moves members both ways`() {
        val consequences = consequencesOf(movingLoans("exists Loan for this"))

        assertSays("MoveLoan setting Loan's member can now make a Member become a MemberWithLateLoan.", consequences)
        assertSays("MoveLoan setting Loan's member can now make a Member stop being a MemberWithLateLoan.", consequences)
    }

    @Test
    fun `a rule moving a loan to another member, counted as the loans for the member, moves members both ways`() {
        val consequences = consequencesOf(movingLoans("count(Loan for this) > 0"))

        assertSays("MoveLoan setting Loan's member can now make a Member become a MemberWithLateLoan.", consequences)
        assertSays("MoveLoan setting Loan's member can now make a Member stop being a MemberWithLateLoan.", consequences)
    }

    @Test
    fun `a rule moving a loan to another member, read as the late loans for the member, moves members both ways`() {
        val consequences = consequencesOf(movingLoans("exists (Loan for this where dueOn < today)"))

        assertSays("MoveLoan setting Loan's member can now make a Member become a MemberWithLateLoan.", consequences)
        assertSays("MoveLoan setting Loan's member can now make a Member stop being a MemberWithLateLoan.", consequences)
    }

    @Test
    fun `a rule moving a loan to another member, read as the one loan for the member, moves members both ways`() {
        val consequences = consequencesOf(movingLoans("(Loan for this).dueOn < today"))

        assertSays("MoveLoan setting Loan's member can now make a Member become a MemberWithLateLoan.", consequences)
        assertSays("MoveLoan setting Loan's member can now make a Member stop being a MemberWithLateLoan.", consequences)
    }

    @Test
    fun `a rule moving a fine to another loan, read as the fine for the member's one loan, moves members both ways`() {
        val consequences = consequencesOf(
            """
            shape Member as act { name: text }

            shape Loan as act {
                member: one Member
                dueOn: Date
            }

            shape Fine as act { loan: one Loan }

            act Reassign {
                fine: one Fine
                loan: one Loan
            }

            rule MoveFine when Reassign {
                fine.loan = loan
            }

            shape FinedMember = Member where (Fine for (Loan for this)) is some
            """.trimIndent()
        )

        assertSays("MoveFine setting Fine's loan can now make a Member become a FinedMember.", consequences)
        assertSays("MoveFine setting Fine's loan can now make a Member stop being a FinedMember.", consequences)
    }

    @Test
    fun `a rule moving a loan to another borrower, read as the loans for a borrower of a union, moves members and libraries both ways`() {
        val consequences = consequencesOf(
            """
            shape Member as act { name: text }

            shape Library as act { name: text }

            shape Borrower = Member or Library

            shape Loan as act {
                member: one Borrower
                dueOn: Date
            }

            act Transfer {
                loan: one Loan
                receiver: one Borrower
            }

            rule MoveLoan when Transfer {
                loan.member = receiver
            }

            shape BorrowerWithLoan = Borrower where exists Loan for this
            """.trimIndent()
        )

        for (operand in listOf("Member", "Library")) {
            assertSays("MoveLoan setting Loan's member can now make a $operand become a BorrowerWithLoan.", consequences)
            assertSays("MoveLoan setting Loan's member can now make a $operand stop being a BorrowerWithLoan.", consequences)
        }
    }

    // ── a field declared once on a shape that Loan and Rental take with `is` ──

    private val sharedBorrowing = """
        shape Member as act { name: text }

        shape Borrowing {
            member: one Member
            dueOn: Date
        }

        shape Loan is Borrowing as act { title: text }

        shape Rental is Borrowing as act { fee: integer }

        act Transfer {
            loan: one Loan
            receiver: one Member
        }

        rule MoveLoan when Transfer {
            loan.member = receiver
        }

        shape MemberWithLateBorrowing = Member where exists (borrowings where dueOn < today)

        shape LoanOfLateMember = Loan where member.name == "late"
    """.trimIndent()

    @Test
    fun `a rule moving a loan whose member is declared on a taken shape moves members both ways`() {
        val consequences = consequencesOf(sharedBorrowing)

        assertSays("MoveLoan setting Loan's member can now make a Member become a MemberWithLateBorrowing.", consequences)
        assertSays("MoveLoan setting Loan's member can now make a Member stop being a MemberWithLateBorrowing.", consequences)
    }

    @Test
    fun `a new loan or rental, each taking its member from a taken shape, can make a member one with a late borrowing`() {
        val consequences = consequencesOf(sharedBorrowing)

        assertSays("A new Loan can now make a Member become a MemberWithLateBorrowing.", consequences)
        assertSays("A new Rental can now make a Member become a MemberWithLateBorrowing.", consequences)
    }

    @Test
    fun `a rule moving a loan whose member is declared on a taken shape moves the loan both ways`() {
        val consequences = consequencesOf(sharedBorrowing)

        assertSays("MoveLoan setting Loan's member can now make a Loan become a LoanOfLateMember.", consequences)
        assertSays("MoveLoan setting Loan's member can now make a Loan stop being a LoanOfLateMember.", consequences)
    }

    @Test
    fun `time passing moves a member into one with a late borrowing and never out, as when loan declares the field`() {
        val consequences = consequencesOf(sharedBorrowing)

        assertSays("Time passing can now make a Member become a MemberWithLateBorrowing.", consequences)
        assertDoesNotSay("Time passing can now make a Member stop being a MemberWithLateBorrowing.", consequences)
    }

    // ── a taken shape or a union counted or tested by name, with no field read ──

    private val borrowingsByName = """
        shape Member as act { name: text }

        shape Borrowing {
            member: one Member
            dueOn: Date
        }

        shape Loan is Borrowing as act { title: text }

        shape Rental is Borrowing as act { fee: integer }

        shape Purchase as act { member: one Member }

        shape Gift as act { member: one Member }

        shape Acquisition = Purchase or Gift

        shape MemberWhileAnyBorrowingCounted = Member where count(Borrowing) > 0

        shape MemberWhileAnyBorrowing = Member where exists (Borrowing)

        shape MemberWhileAnyAcquisitionCounted = Member where count(Acquisition) > 0

        shape MemberWhileAnyAcquisition = Member where exists (Acquisition)

        shape MemberWhileAnyPurchase = Member where exists (Purchase)

        shape MemberWhileAnyPurchaseCounted = Member where count(Purchase) > 0

        act Withdraw { loan: one Loan }

        rule RemoveLoan when Withdraw {
            delete loan
        }

        act Refund { purchase: one Purchase }

        rule RemovePurchase when Refund {
            delete purchase
        }
    """.trimIndent()

    @Test
    fun `a rule deleting a loan can make a member stop being one of a refinement that counts or tests the shape it takes by name`() {
        val consequences = consequencesOf(borrowingsByName)

        assertSays("RemoveLoan deleting a Loan can now make a Member stop being a MemberWhileAnyBorrowingCounted.", consequences)
        assertSays("RemoveLoan deleting a Loan can now make a Member stop being a MemberWhileAnyBorrowing.", consequences)
    }

    @Test
    fun `a rule deleting a purchase can make a member stop being one of a refinement that counts or tests its union by name`() {
        val consequences = consequencesOf(borrowingsByName)

        assertSays("RemovePurchase deleting a Purchase can now make a Member stop being a MemberWhileAnyAcquisitionCounted.", consequences)
        assertSays("RemovePurchase deleting a Purchase can now make a Member stop being a MemberWhileAnyAcquisition.", consequences)
    }

    @Test
    fun `a rule deleting a loan or a purchase cannot make a member become one of a refinement that counts or tests the records by name`() {
        val consequences = consequencesOf(borrowingsByName)

        for (refinement in listOf("MemberWhileAnyBorrowingCounted", "MemberWhileAnyBorrowing")) {
            assertDoesNotSay("RemoveLoan deleting a Loan can now make a Member become a $refinement.", consequences)
        }
        val refinementsOverPurchases = listOf(
            "MemberWhileAnyAcquisitionCounted", "MemberWhileAnyAcquisition", "MemberWhileAnyPurchase", "MemberWhileAnyPurchaseCounted",
        )
        for (refinement in refinementsOverPurchases) {
            assertSays("RemovePurchase deleting a Purchase can now make a Member stop being a $refinement.", consequences)
            assertDoesNotSay("RemovePurchase deleting a Purchase can now make a Member become a $refinement.", consequences)
        }
    }

    // ── a deleted record can only take a record out of what a condition counts or tests ──

    private val refunds = """
        shape Member as act { name: text }

        shape Purchase as act {
            member: one Member
            amount: integer
            replaces: one Purchase?
        }

        never (Purchase where amount <= 0)

        shape Gift as act {
            member: one Member
            worth: integer
        }

        shape Voucher as act { purchase: one Purchase? }

        shape Receipt as act { purchase: one Purchase }

        shape MemberWithFewPurchases = Member where count(Purchase) < 3

        shape MemberWithNoPurchase = Member where not exists (Purchase)

        shape MemberWhileMuchIsSpent = Member where sum(Purchase, amount) > 100

        shape MemberWhileLittleIsSpent = Member where sum(Purchase, amount) < 100

        shape MemberWhileMuchIsGiven = Member where sum(Gift, worth) > 100

        shape MemberWithLargePurchase = Member where exists (Purchase where amount > 50)

        shape MemberWithOwnLargePurchase = Member where exists (Purchase where member == this and amount > 50)

        shape MemberWithManyPurchases = Member where count(purchases) > 2

        shape MemberWithAPurchase = Member where exists Purchase for this

        shape MemberWhileAFirstPurchase = Member where exists (Purchase where replaces is none)

        shape MemberWhileAPurchaseHasNoVoucher = Member where exists (Purchase where count(vouchers) < 1)

        shape MemberWhileAPurchaseIsOneOfFew = Member where exists (Purchase where count(Purchase) < 3)

        shape MemberWhileAnyReceipt = Member where exists (Receipt)

        act Refund {
            purchase: one Purchase
            receipt: one Receipt
        }

        rule RemovePurchase when Refund {
            delete receipt
            delete purchase
        }

        act Reclaim { gift: one Gift }

        rule RemoveGift when Reclaim {
            delete gift
        }

        act Cancel { voucher: one Voucher }

        rule RemoveVoucher when Cancel {
            delete voucher
        }
    """.trimIndent()

    private fun assertOnlyBecomes(cause: String, refinement: String, consequences: String) {
        assertSays("$cause can now make a Member become a $refinement.", consequences)
        assertDoesNotSay("$cause can now make a Member stop being a $refinement.", consequences)
    }

    private fun assertOnlyStops(cause: String, refinement: String, consequences: String) {
        assertSays("$cause can now make a Member stop being a $refinement.", consequences)
        assertDoesNotSay("$cause can now make a Member become a $refinement.", consequences)
    }

    private fun assertMovesBothWays(cause: String, refinement: String, consequences: String) {
        assertSays("$cause can now make a Member become a $refinement.", consequences)
        assertSays("$cause can now make a Member stop being a $refinement.", consequences)
    }

    @Test
    fun `a deleted purchase can make a member one with few purchases or with none, and never take one out`() {
        val consequences = consequencesOf(refunds)

        assertOnlyBecomes("RemovePurchase deleting a Purchase", "MemberWithFewPurchases", consequences)
        assertOnlyBecomes("RemovePurchase deleting a Purchase", "MemberWithNoPurchase", consequences)
    }

    @Test
    fun `a deleted purchase lowers a sum of amounts that are proven positive`() {
        val consequences = consequencesOf(refunds)

        assertOnlyStops("RemovePurchase deleting a Purchase", "MemberWhileMuchIsSpent", consequences)
        assertOnlyBecomes("RemovePurchase deleting a Purchase", "MemberWhileLittleIsSpent", consequences)
    }

    @Test
    fun `a deleted gift moves a sum both ways when nothing proves the sign of what it added`() {
        val consequences = consequencesOf(refunds)

        assertMovesBothWays("RemoveGift deleting a Gift", "MemberWhileMuchIsGiven", consequences)
    }

    @Test
    fun `a deleted purchase can only take a member out of a refinement that filters the purchases by their own fields`() {
        val consequences = consequencesOf(refunds)

        assertOnlyStops("RemovePurchase deleting a Purchase", "MemberWithLargePurchase", consequences)
        assertOnlyStops("RemovePurchase deleting a Purchase", "MemberWithOwnLargePurchase", consequences)
    }

    @Test
    fun `a deleted purchase can only take a member out of a refinement that counts or tests the member's own purchases`() {
        val consequences = consequencesOf(refunds)

        assertOnlyStops("RemovePurchase deleting a Purchase", "MemberWithManyPurchases", consequences)
        assertOnlyStops("RemovePurchase deleting a Purchase", "MemberWithAPurchase", consequences)
    }

    @Test
    fun `a deleted purchase moves a member both ways when the filter reads a reference the deletion turns absent`() {
        val consequences = consequencesOf(refunds)

        assertMovesBothWays("RemovePurchase deleting a Purchase", "MemberWhileAFirstPurchase", consequences)
    }

    @Test
    fun `a deleted purchase moves a member both ways when the filter counts the purchases that remain`() {
        val consequences = consequencesOf(refunds)

        assertMovesBothWays("RemovePurchase deleting a Purchase", "MemberWhileAPurchaseIsOneOfFew", consequences)
    }

    @Test
    fun `a deleted voucher can put a member into a refinement whose filter counts the vouchers of each purchase`() {
        val consequences = consequencesOf(refunds)

        assertOnlyBecomes("RemoveVoucher deleting a Voucher", "MemberWhileAPurchaseHasNoVoucher", consequences)
        assertMovesBothWays("RemovePurchase deleting a Purchase", "MemberWhileAPurchaseHasNoVoucher", consequences)
    }

    @Test
    fun `a rule that deletes a purchase and the receipt that holds it is read one deletion at a time`() {
        val consequences = consequencesOf(refunds)

        assertOnlyStops("RemovePurchase deleting a Receipt", "MemberWhileAnyReceipt", consequences)
        assertDoesNotSay("RemovePurchase deleting a Purchase can now make a Member become a MemberWhileAnyReceipt.", consequences)
        assertDoesNotSay("RemovePurchase deleting a Purchase can now make a Member stop being a MemberWhileAnyReceipt.", consequences)
    }

    private val resignations = """
        shape Member as act { name: text }

        shape MemberOfSmallClub = Member where count(Member) < 3

        shape MemberWithCompany = Member where count(Member) > 1

        act Resign { member: one Member }

        rule RemoveMember when Resign {
            delete member
        }
    """.trimIndent()

    @Test
    fun `a deleted member moves the members that remain one way only`() {
        val consequences = consequencesOf(resignations)

        assertOnlyBecomes("RemoveMember deleting a Member", "MemberOfSmallClub", consequences)
        assertOnlyStops("RemoveMember deleting a Member", "MemberWithCompany", consequences)
    }

    @Test
    fun `a new loan or rental can make a member one of a refinement that counts or tests the shape they take by name`() {
        val consequences = consequencesOf(borrowingsByName)

        for (taker in listOf("Loan", "Rental")) {
            assertSays("A new $taker can now make a Member become a MemberWhileAnyBorrowingCounted.", consequences)
            assertSays("A new $taker can now make a Member become a MemberWhileAnyBorrowing.", consequences)
            assertDoesNotSay("A new $taker can now make a Member stop being a MemberWhileAnyBorrowingCounted.", consequences)
            assertDoesNotSay("A new $taker can now make a Member stop being a MemberWhileAnyBorrowing.", consequences)
        }
    }

    @Test
    fun `a new purchase or gift can make a member one of a refinement that counts or tests their union by name`() {
        val consequences = consequencesOf(borrowingsByName)

        for (operand in listOf("Purchase", "Gift")) {
            assertSays("A new $operand can now make a Member become a MemberWhileAnyAcquisitionCounted.", consequences)
            assertSays("A new $operand can now make a Member become a MemberWhileAnyAcquisition.", consequences)
            assertDoesNotSay("A new $operand can now make a Member stop being a MemberWhileAnyAcquisitionCounted.", consequences)
            assertDoesNotSay("A new $operand can now make a Member stop being a MemberWhileAnyAcquisition.", consequences)
        }
    }

    // ── a new record moves a count or a test one way only when it changes nothing read of the records already there ──

    private val arrivals = """
        shape Member as act {
            name: text
            limit: integer
            purchaseCount: integer = count(purchases)
            ownPurchases: many Purchase = (Purchase where member == this)
            purchasesWhileFew: many Purchase = (Purchase where member == this and count(Purchase) < 3)
        }

        shape Purchase as act {
            member: one Member
            amount: integer
            replaces: one Purchase?
            voucherCount: integer = count(vouchers)
            purchasesInAll: integer = count(Purchase)
            vouchersWhilePurchasesAreFew: integer = count(Voucher where count(Purchase) < 3)
        }

        never (Purchase where amount <= 0)

        shape Gift as act { member: one Member }

        shape Acquisition = Purchase or Gift

        shape Borrowing { member: one Member }

        shape Loan is Borrowing as act { title: text }

        shape Voucher as act { purchase: one Purchase }

        shape PurchaseAmongFew = Purchase where count(Purchase) < 3

        shape MemberWhileAPurchaseIsOneOfFew = Member where exists (Purchase where count(Purchase) < 3)

        shape MemberWhileFewPurchasesAreCounted = Member where count(Purchase where count(Purchase) < 3) > 0

        shape MemberWhileAPurchaseSeesFew = Member where exists (Purchase where purchasesInAll < 3)

        shape MemberWhileAnAcquisitionIsOneOfFew = Member where exists (Acquisition where count(Acquisition) < 3)

        shape MemberWhileABorrowingIsOneOfFew = Member where exists (Borrowing where count(Borrowing) < 3)

        shape MemberWhileVouchersOfFewPurchases = Member where sum(Purchase, vouchersWhilePurchasesAreFew) > 5

        shape MemberWhileAPurchaseAmongFew = Member where exists (PurchaseAmongFew)

        shape MemberWhilePurchasesAmongFewAreCounted = Member where count(PurchaseAmongFew) > 0

        shape MemberWithAPurchaseWhileFew = Member where exists (purchasesWhileFew)

        shape MemberWithAPurchaseAboveTheCount = Member where exists (Purchase where amount > this.purchaseCount)

        shape MemberWhileAPurchaseHasNoVoucher = Member where exists (Purchase where count(vouchers) < 1)

        shape MemberWhileAPurchaseHasNoVoucherCounted = Member where exists (Purchase where voucherCount < 1)

        shape MemberWhileUnusedPurchasesAreCounted = Member where count(Purchase where count(vouchers) < 1) > 0

        shape MemberWithLargePurchase = Member where exists (Purchase where amount > 50)

        shape MemberWithOwnLargePurchase = Member where exists (Purchase where member == this and amount > 50)

        shape MemberWithLargePurchaseOfTheirs = Member where exists (purchases where amount > 50)

        shape MemberWhileANamedMemberBuys = Member where exists (Purchase where member.name == "late")

        shape MemberWithAnOwnPurchase = Member where exists (ownPurchases)

        shape MemberWithAPurchaseAboveTheLimit = Member where exists (Purchase where amount > this.limit)

        shape MemberWhileAFirstPurchase = Member where exists (Purchase where replaces is none)

        shape MemberWhileLargePurchasesAreMany = Member where count(Purchase where amount > 50) > 2

        shape MemberWhileMuchIsSpent = Member where sum(Purchase, amount) > 100

        shape MemberWhileMuchIsSpentOnLargePurchases = Member where sum(Purchase where amount > 50, amount) > 100
    """.trimIndent()

    @Test
    fun `a new purchase moves a member both ways when the filter counts the purchases`() {
        assertMovesBothWays("A new Purchase", "MemberWhileAPurchaseIsOneOfFew", consequencesOf(refunds))

        val consequences = consequencesOf(arrivals)
        assertMovesBothWays("A new Purchase", "MemberWhileAPurchaseIsOneOfFew", consequences)
        assertMovesBothWays("A new Purchase", "MemberWhileFewPurchasesAreCounted", consequences)
    }

    @Test
    fun `a new purchase moves a member both ways when the filter reads a derived field that counts the purchases`() {
        val consequences = consequencesOf(arrivals)

        assertMovesBothWays("A new Purchase", "MemberWhileAPurchaseSeesFew", consequences)
        assertMovesBothWays("A new Purchase", "MemberWithAPurchaseAboveTheCount", consequences)
    }

    @Test
    fun `a new record of a union or of a taken shape moves a member both ways when the filter counts the records by that name`() {
        val consequences = consequencesOf(arrivals)

        assertMovesBothWays("A new Purchase", "MemberWhileAnAcquisitionIsOneOfFew", consequences)
        assertMovesBothWays("A new Gift", "MemberWhileAnAcquisitionIsOneOfFew", consequences)
        assertMovesBothWays("A new Loan", "MemberWhileABorrowingIsOneOfFew", consequences)
    }

    @Test
    fun `a new purchase moves a sum both ways when the summed field counts by a filter the purchase changes`() {
        val consequences = consequencesOf(arrivals)

        assertMovesBothWays("A new Purchase", "MemberWhileVouchersOfFewPurchases", consequences)
    }

    @Test
    fun `a new purchase moves a member both ways when the records tested are a refinement or a derived list that counts the purchases`() {
        val consequences = consequencesOf(arrivals)

        assertMovesBothWays("A new Purchase", "MemberWhileAPurchaseAmongFew", consequences)
        assertMovesBothWays("A new Purchase", "MemberWhilePurchasesAmongFewAreCounted", consequences)
        assertMovesBothWays("A new Purchase", "MemberWithAPurchaseWhileFew", consequences)
    }

    @Test
    fun `a new voucher can only take a member out of a refinement whose filter counts the vouchers of each purchase, and a new purchase only put one in`() {
        val consequences = consequencesOf(arrivals)

        val refinementsOverUnusedPurchases = listOf(
            "MemberWhileAPurchaseHasNoVoucher", "MemberWhileAPurchaseHasNoVoucherCounted", "MemberWhileUnusedPurchasesAreCounted",
        )
        for (refinement in refinementsOverUnusedPurchases) assertOnlyBecomes("A new Purchase", refinement, consequences)
        assertOnlyStops("A new Voucher", "MemberWhileAPurchaseHasNoVoucher", consequences)
        assertOnlyStops("A new Voucher", "MemberWhileAPurchaseHasNoVoucherCounted", consequences)
    }

    @Test
    fun `a new purchase can only put a member into a refinement whose filter reads what no purchase changes`() {
        val consequences = consequencesOf(arrivals)

        val refinementsANewPurchaseOnlyJoins = listOf(
            "MemberWithLargePurchase", "MemberWithOwnLargePurchase", "MemberWithLargePurchaseOfTheirs", "MemberWhileANamedMemberBuys",
            "MemberWithAnOwnPurchase", "MemberWithAPurchaseAboveTheLimit", "MemberWhileAFirstPurchase",
            "MemberWhileLargePurchasesAreMany", "MemberWhileMuchIsSpent", "MemberWhileMuchIsSpentOnLargePurchases",
        )
        for (refinement in refinementsANewPurchaseOnlyJoins) assertOnlyBecomes("A new Purchase", refinement, consequences)
    }

    // ── a new record reached only through a reference an existing record holds ──

    private fun lateMembers(condition: String, extra: String = "") = """
        shape Member as act { name: text }

        shape Loan as act {
            member: one Member
            title: text
        }
        $extra
        shape LoanOfLateMember = $condition
    """.trimIndent()

    @Test
    fun `a new member cannot move a loan through the member the loan already names`() {
        val consequences = consequencesOf(lateMembers("Loan where member.name == \"late\""))

        assertDoesNotSay("A new Member can now make a Loan become a LoanOfLateMember.", consequences)
        assertDoesNotSay("A new Member can now make a Loan stop being a LoanOfLateMember.", consequences)
    }

    @Test
    fun `a rule moving a loan to another member still moves it, and a rule making a member and a loan naming it moves no existing loan`() {
        val spec = lateMembers(
            "Loan where member.name == \"late\"",
            """
            act Transfer { loan: one Loan, receiver: one Member }
            rule MoveLoan when Transfer { loan.member = receiver }
            act Join { name: text }
            rule Enrol when Join {
                Member from { name: name } as joined
                Loan from { member: joined, title: "welcome" }
            }
            """.trimIndent(),
        )
        val consequences = consequencesOf(spec)

        assertSays("MoveLoan setting Loan's member can now make a Loan become a LoanOfLateMember.", consequences)
        assertSays("MoveLoan setting Loan's member can now make a Loan stop being a LoanOfLateMember.", consequences)
        // the loan that names the new member is the one Enrol creates in the same commit, which is born into
        // LoanOfLateMember or not; no existing loan names the new member
        assertDoesNotSay("Enrol creating a Member can now make a Loan become a LoanOfLateMember.", consequences)
        val model = Model(Parser.parse(spec))
        val diagram = StateFlowGen.render(model, KindCatalog(model))
        // the state-flow diagram says where a new loan starts, and draws no arrow for the new member
        assertTrue("note right of out : which side a new Loan starts on depends on its committed values" in diagram, diagram)
        assertTrue("Enrol inserts Member" !in diagram, diagram)
    }

    @Test
    fun `a rule making a member and a loan naming it at a branch is listed as creating the loan that moves the branch`() {
        val consequences = consequencesOf("""
            shape Member as act { name: text }

            shape Branch as act { name: text }

            shape Loan as act {
                member: one Member
                branch: one Branch
            }

            act Join { name: text, branch: one Branch }

            rule Enrol when Join {
                Member from { name: name } as joined
                Loan from { member: joined, branch: branch }
            }

            shape BranchWithLateMember = Branch where exists (loans where member.name == "late")
        """.trimIndent())

        // the loan Enrol creates joins the loans of a branch that already exists
        assertSays("Enrol creating a Loan can now make a Branch become a BranchWithLateMember.", consequences)
    }

    @Test
    fun `a new member is still a cause when the condition also reads members a second way`() {
        val consequences = consequencesOf(lateMembers("Loan where member.name == \"late\" or exists (Member where name == \"late\")"))

        assertSays("A new Member can now make a Loan become a LoanOfLateMember.", consequences)
    }

    @Test
    fun `a new member is no cause when the condition names a refinement of the member`() {
        val consequences = consequencesOf(lateMembers("Loan where member is LateMember", "shape LateMember = Member where name == \"late\""))

        assertDoesNotSay("A new Member can now make a Loan become a LoanOfLateMember.", consequences)
        assertDoesNotSay("A new Member can now make a Loan stop being a LoanOfLateMember.", consequences)
    }

    @Test
    fun `a new member is no cause when the condition reads it through a derived field`() {
        val consequences = consequencesOf("""
            shape Member as act { name: text }

            shape Loan as act {
                member: one Member
                memberName: text = member.name
            }

            shape LoanOfLateMember = Loan where memberName == "late"
        """.trimIndent())

        assertDoesNotSay("A new Member can now make a Loan become a LoanOfLateMember.", consequences)
        assertDoesNotSay("A new Member can now make a Loan stop being a LoanOfLateMember.", consequences)
    }

    @Test
    fun `a new member is no cause when the condition reads it inside a filter over another shape, and a new loan is`() {
        val consequences = consequencesOf("""
            shape Member as act { name: text }

            shape Branch as act { name: text }

            shape Loan as act {
                member: one Member
                branch: one Branch
            }

            shape BranchWithLateMember = Branch where exists (loans where member.name == "late")
        """.trimIndent())

        assertDoesNotSay("A new Member can now make a Branch become a BranchWithLateMember.", consequences)
        assertDoesNotSay("A new Member can now make a Branch stop being a BranchWithLateMember.", consequences)
        // the loan joins the loans of a branch that already exists
        assertSays("A new Loan can now make a Branch become a BranchWithLateMember.", consequences)
    }

    @Test
    fun `a new post is no cause when the condition reads it through a reference typed with a union`() {
        val consequences = consequencesOf("""
            shape Post as act { title: text }

            shape Photo as act { caption: text }

            shape Content = Post or Photo

            shape Comment as act { target: one Content }

            shape CommentOnLatePost = Comment where target is Post and target.title == "late"
        """.trimIndent())

        assertDoesNotSay("A new Post can now make a Comment become a CommentOnLatePost.", consequences)
        assertDoesNotSay("A new Post can now make a Comment stop being a CommentOnLatePost.", consequences)
    }

    // ── a rule's creation is read for the values it gives the record ─────────

    private fun lending(dueOn: String) = """
        shape Member as act { name: text }

        act Borrow {
            member: one Member
            until: Date
        }

        shape Loan {
            member: one Member
            dueOn: Date
        }

        rule LendTool when Borrow {
            Loan from { member: member, dueOn: $dueOn }
        }

        shape MemberWithLateLoan = Member where exists (loans where dueOn < today)

        rule ChaseLateLoans when (Loan where dueOn < today) on Nightly {
            member.name = "late"
        }
    """.trimIndent()

    @Test
    fun `a loan created due seven days from today cannot make its member one with a late loan`() {
        val consequences = consequencesOf(lending("today + 7 days"))

        assertDoesNotSay("LendTool creating a Loan can now make a Member become a MemberWithLateLoan.", consequences)
        assertSays("Time passing can now make a Member become a MemberWithLateLoan.", consequences)
        assertDoesNotSay("Time passing can now make a Member stop being a MemberWithLateLoan.", consequences)
    }

    @Test
    fun `a loan created due seven days from today cannot cause the rule over late loans`() {
        val consequences = consequencesOf(lending("today + 7 days"))

        assertDoesNotSay("LendTool can now cause ChaseLateLoans to run", consequences)
    }

    @Test
    fun `a loan created already overdue can make its member one with a late loan and cause the rule over late loans`() {
        val consequences = consequencesOf(lending("today - 1 days"))

        assertSays("LendTool creating a Loan can now make a Member become a MemberWithLateLoan.", consequences)
        assertSays("LendTool can now cause ChaseLateLoans to run, later rather than in the same commit.", consequences)
    }

    @Test
    fun `a loan created with the due date the borrower asked for can make its member one with a late loan`() {
        val consequences = consequencesOf(lending("until"))

        assertSays("LendTool creating a Loan can now make a Member become a MemberWithLateLoan.", consequences)
        assertSays("LendTool can now cause ChaseLateLoans to run, later rather than in the same commit.", consequences)
    }

    // ── a rule whose own write disarms its condition does not cause itself ───

    @Test
    fun `a rule whose own creation can only take a member out of its condition does not cause itself to run`() {
        val consequences = consequencesOf(
            """
            shape Member as act { name: text }

            shape Suspension { member: one Member }

            rule SuspendMembers when (Member where not exists Suspension for this) on Nightly {
                Suspension from { member: this }
            }
            """.trimIndent()
        )

        assertSays("A new Member can now cause SuspendMembers to run, later rather than in the same commit.", consequences)
        assertDoesNotSay("SuspendMembers can now cause SuspendMembers to run", consequences)
    }

    @Test
    fun `the rule graph still draws the rule that disarms its own guard`() {
        val spec = """
            shape Member as act { name: text }

            shape Suspension { member: one Member }

            rule SuspendMembers when (Member where not exists Suspension for this) on Nightly {
                Suspension from { member: this }
            }
        """.trimIndent()
        val graph = RuleGraphGen.render(Model(Parser.parse(spec)), KindCatalog(Model(Parser.parse(spec))))

        assertTrue("SuspendMembers -.->|\"inserts Suspension — disarms its own guard" in graph, graph)
    }

    // ── the value a created record's field has at the moment it is created ──

    private val loanSpec = """
        shape Member as act { name: text }

        act Borrow {
            member: one Member
            until: Date
        }

        shape Loan {
            member: one Member
            dueOn: Date
        }
    """.trimIndent()

    private val analysis = Model(Parser.parse(loanSpec)).let { model -> FlowAnalysis(model, KindCatalog(model)) }

    private val dueBeforeToday = Binary("<", PathExpr("dueOn"), TodayLit)

    private fun dueBeforeTodayWhenCreatedWith(dueOn: Expr): Boolean? =
        analysis.initTruth(dueBeforeToday, "Loan", mapOf("dueOn" to dueOn))

    @Test
    fun `a loan due seven days after today is not due before today when it is created`() {
        assertEquals(false, dueBeforeTodayWhenCreatedWith(Binary("+", TodayLit, DurationLit(7, "days"))))
    }

    @Test
    fun `a loan due one day before today is due before today when it is created`() {
        assertEquals(true, dueBeforeTodayWhenCreatedWith(Binary("-", TodayLit, DurationLit(1, "days"))))
    }

    @Test
    fun `a loan due a week after today is not due before today plus six days`() {
        val dueBeforeSixDaysOn = Binary("<", PathExpr("dueOn"), Binary("+", TodayLit, DurationLit(6, "days")))

        assertEquals(false, analysis.initTruth(dueBeforeSixDaysOn, "Loan", mapOf("dueOn" to Binary("+", TodayLit, DurationLit(1, "weeks")))))
    }

    @Test
    fun `a loan due on the date the borrower gave is unknown when it is created`() {
        assertNull(dueBeforeTodayWhenCreatedWith(PathExpr("until")))
    }

    @Test
    fun `a loan due a month after today is unknown against a date in days`() {
        assertNull(dueBeforeTodayWhenCreatedWith(Binary("+", TodayLit, DurationLit(1, "months"))))
    }

    @Test
    fun `a value on the clock of now is unknown against today`() {
        assertNull(dueBeforeTodayWhenCreatedWith(Binary("+", NowLit, DurationLit(1, "days"))))
    }

    @Test
    fun `a loan whose due date the creation does not give is unknown when it is created`() {
        assertNull(analysis.initTruth(dueBeforeToday, "Loan", emptyMap()))
    }
}
