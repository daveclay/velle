package velle.generated.moderation

import velle.generated.ModerationSystem
import velle.generated.*

/**
 * The human-owned scenarios the generated moderation specs demand (testgen.md).
 * A listing enters as a draft under a seller; it leaves Draft by publication
 * (the predicate flips) or by discard (the row is deleted) — the two exit
 * causes the spec's trigger family tells apart (Reference §13).
 */
class Givens(private val sys: ModerationSystem) : RequiredGivens {

    private fun seller(): Seller {
        sys.commit(NewSeller("Ada"))
        return sys.sellers().last()
    }

    private fun newDraft(seller: Seller = seller()): Listing {
        sys.commit(NewListing("brass lamp", seller))
        return sys.listings().last()
    }

    override fun publish() {
        sys.commit(NewPublish(newDraft()))
    }

    override fun draft(): Listing = newDraft()

    override fun exitDraft(listing: Listing) {
        sys.commit(NewPublish(listing))
    }

    override fun listingForNoteDiscard(): Listing = newDraft()

    override fun deleteForNoteDiscard(listing: Listing) {
        sys.commit(NewDiscardDraft(listing, "duplicate"))
    }

    /** A report on a draft, then the draft discarded: the report's reference absorbs the deletion. */
    override fun listingReportForNotifyReporter(): ListingReport {
        val draft = newDraft()
        sys.commit(NewListingReport(draft, sys.read(draft).title, "spam"))
        val report = sys.listingReports().last()
        sys.commit(NewDiscardDraft(draft, "spam"))
        return report
    }

    override fun discardDraftForApplyDiscard() {
        sys.commit(NewDiscardDraft(newDraft(), "duplicate"))
    }

    override fun discardDraftForRefuseDiscard() {
        val listing = newDraft()
        sys.commit(NewPublish(listing))
        sys.commit(NewDiscardDraft(listing, "too late"))
    }

    /** A seller with a draft clears every draft at once. */
    override fun clearDrafts() {
        val seller = seller()
        newDraft(seller)
        sys.commit(NewClearDrafts(seller))
    }

    /** A seller marked as retiring. */
    override fun retireSeller() {
        sys.commit(NewRetireSeller(seller()))
    }

    /** A retiring seller with one draft that nothing points at and one draft under dispute. */
    override fun sellerForSweepRetiringDrafts(): Seller {
        val retiringSeller = seller()
        newDraft(retiringSeller)
        val disputedDraft = newDraft(retiringSeller)
        sys.commit(NewDispute(disputedDraft, "never arrived"))
        sys.commit(NewRetireSeller(retiringSeller))
        return sys.read(retiringSeller)
    }

    /** A payout owed to a seller, then paid out. */
    override fun settlePayout() {
        sys.commit(NewPayout(seller(), 40))
        sys.commit(NewSettlePayout(sys.payouts().last()))
    }

    /** A payout owed to one seller, handed to another as the first closes. */
    override fun handOverAndClose() {
        val departing = seller()
        sys.commit(NewPayout(departing, 40))
        sys.commit(NewHandOverAndClose(sys.payouts().last(), departing, seller()))
    }

    override fun closeAccount() {
        sys.commit(NewCloseAccount(seller()))
    }

    /** A published listing survives its seller's closure as an orphan; a draft
     *  would be swept in the same commit and could not be returned. */
    override fun listingForSweepOrphanedDrafts(): Listing {
        val ada = seller()
        val listing = newDraft(ada)
        sys.commit(NewPublish(listing))
        sys.commit(NewCloseAccount(ada))
        return listing
    }
}

