# Refusals in the examples

Each spec was read for the rules that can leave a state that a constraint refuses at the end of a transaction. A spec is invalid only when the spec contradicts itself whatever the input, so an error is a rule for which every firing ends its transaction in a refused state. The question follows the rule's own write and one level of the consequences that the commit sets off, and judges the state at the end of the transaction. The tableau claims an error only when no rule that may still be waiting to run in the same transaction moves what the constraint reads; otherwise the finding is "could not tell" and names those rules. The next column counts the scheduled errors: a rule that names a schedule is held to the strict test, so the rule is an error as soon as one firing, with the consequences that fire in the same transaction, can end in a forbidden state. The next two columns count the questions for which some input is refused when the transaction ends instead of at the door, and the door check leaves those inputs to the end: a refusal of the act that has a gap, and a value check that the door could make from the input alone. These are the cases that the author may not have seen coming, and they are not errors. The column after those counts the other inputs that are refused at the end, which depend on the books and are listed only with `--all-inputs`. "Could not tell" means that the written state has a form that the tableau does not follow yet, or that the tableau stopped. "Never fires" counts the rules whose trigger can never hold. The next five columns count advisories, which are not errors: a constraint that the rules already guarantee, a refusal at the door that duplicates a constraint, a constraint that allows at most one record of a shape (or forbids every record) without saying so in plain words, a rule that can create a second record for the same member, and a refusal on one act that another path to the same state lacks (the last two rest on a witness and are quiet with `--no-witness`). The two columns after those count the writes that an `undeletable` or `frozen` refinement forbids: an error when the witness search found a sequence of transactions from empty books in which the rule fires on a member, and could not tell when the tableau suspects such a firing and no witness was found. The last two columns give the time of the tableau and the time that the witness searches added. An error or a scheduled error is counted only when a witness search found a sequence of transactions from empty books that reaches the firing, and every other such finding is counted under "could not tell".

| spec | errors | scheduled errors | door refusal with a gap | value check the door could make | other inputs refused at transaction end | could not tell | never fires | safe | guaranteed constraints | duplicated refusals | constraint allowances | second-record advisories | unrefused-path advisories | gate errors | gate could not tell | required-field errors | required-field refused | required-field could not tell | ms | witness ms |
|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|
| [batches](refusals-batches.md) | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 49 | 0 |
| [billing](refusals-billing.md) | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 1 | 0 | 0 | 0 | 0 | 0 | 0 | 45 | 193 |
| [00-billing](refusals-00-billing.md) | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 1 | 0 | 0 | 0 | 0 | 0 | 0 | 13 | 67 |
| [01-tidy](refusals-01-tidy.md) | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 1 | 0 | 0 | 0 | 0 | 0 | 0 | 13 | 40 |
| [02-discounts](refusals-02-discounts.md) | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 1 | 0 | 0 | 0 | 0 | 0 | 0 | 10 | 33 |
| [03-remind-issued](refusals-03-remind-issued.md) | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 1 | 0 | 0 | 0 | 0 | 0 | 0 | 5 | 35 |
| [04-nudge](refusals-04-nudge.md) | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 1 | 0 | 0 | 0 | 0 | 0 | 0 | 5 | 45 |
| [05-zero-total-receipts](refusals-05-zero-total-receipts.md) | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 1 | 0 | 0 | 0 | 0 | 0 | 0 | 5 | 28 |
| [06-payments-positive](refusals-06-payments-positive.md) | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 1 | 1 | 1 | 0 | 1 | 0 | 0 | 0 | 0 | 0 | 0 | 10 | 21 |
| [bookings](refusals-bookings.md) | 0 | 0 | 0 | 0 | 2 | 0 | 0 | 1 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 38 | 0 |
| [enrollment](refusals-enrollment.md) | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 2 | 0 |
| [gallery](refusals-gallery.md) | 0 | 0 | 0 | 0 | 0 | 1 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 |
| [loyalty](refusals-loyalty.md) | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 1 | 1 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 5 | 0 |
| [membership](refusals-membership.md) | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 6 | 2 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 1215 | 0 |
| [moderation](refusals-moderation.md) | 0 | 0 | 0 | 0 | 1 | 0 | 0 | 1 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 4 | 0 |
| [orders](refusals-orders.md) | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 2 | 0 |
| [partition_drift](refusals-partition_drift.md) | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 4 | 0 |
| [payments](refusals-payments.md) | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 4 | 9782 |
| [peptides](refusals-peptides.md) | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 1 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 74 | 0 |
| [pharmacy](refusals-pharmacy.md) | 0 | 0 | 0 | 0 | 5 | 0 | 0 | 8 | 1 | 2 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 1666 | 12022 |
| [platelayout](refusals-platelayout.md) | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 5 | 0 |
| [shipping](refusals-shipping.md) | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 |
| [vendors](refusals-vendors.md) | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 1 | 0 | 0 | 0 | 0 | 0 | 1 | 1 |
| [deposit-restores-service](refusals-deposit-restores-service.md) | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 2 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 2 | 0 |
| [expense-reimbursement](refusals-expense-reimbursement.md) | 2 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 34 | 0 |
| [invoice-settle-narrowed](refusals-invoice-settle-narrowed.md) | 0 | 0 | 0 | 0 | 1 | 0 | 0 | 1 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 2 | 0 |
| [invoice-settle](refusals-invoice-settle.md) | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 2 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 1 | 0 |
| [invoice-void-frozen](refusals-invoice-void-frozen.md) | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 1 | 0 |
| [listing-rejected-sweep](refusals-listing-rejected-sweep.md) | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 |
| [loan-request](refusals-loan-request.md) | 0 | 0 | 1 | 0 | 0 | 0 | 0 | 0 | 0 | 1 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 3 | 0 |
| [meter-allowance-trim](refusals-meter-allowance-trim.md) | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 2 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 8 | 0 |
| [overdraft-cover-chain](refusals-overdraft-cover-chain.md) | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 3 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 2 | 0 |
| [parts-order](refusals-parts-order.md) | 0 | 0 | 1 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 1 | 0 |
| [permit-quota-boundary](refusals-permit-quota-boundary.md) | 0 | 0 | 0 | 0 | 1 | 3 | 0 | 8 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 20 | 0 |
| [seat-claim](refusals-seat-claim.md) | 0 | 0 | 0 | 0 | 1 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 2 | 0 |
| [studio-reservation](refusals-studio-reservation.md) | 0 | 0 | 0 | 1 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 |
| [subscription-autotopup](refusals-subscription-autotopup.md) | 0 | 1 | 0 | 0 | 1 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 5 | 1 |
| [subscription-overdraw](refusals-subscription-overdraw.md) | 0 | 1 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 2 | 4 |
| [subscription-writeoff](refusals-subscription-writeoff.md) | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 2 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 2 | 0 |
| [ticket-priority-chain](refusals-ticket-priority-chain.md) | 0 | 0 | 0 | 0 | 0 | 2 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 |
| [visit-sibling-intake](refusals-visit-sibling-intake.md) | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 2 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 1 | 0 |
| [arithmetic-forms](refusals-arithmetic-forms.md) | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 |
| [number-functions](refusals-number-functions.md) | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 |
| [other-forms](refusals-other-forms.md) | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 |
| [text-conditions](refusals-text-conditions.md) | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 |
| [text-forms](refusals-text-forms.md) | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 |
| [word-reader](refusals-word-reader.md) | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 |
| total | 2 | 2 | 2 | 1 | 12 | 6 | 0 | 41 | 5 | 4 | 0 | 8 | 1 | 0 | 0 | 0 | 0 | 0 | 3261 | 22272 |

## Every error (every firing is refused)

- expense-reimbursement: the rule Approve against 1: never (Claim where (exists Reimbursement for this) and (not (exists Receipt for this))).
- expense-reimbursement: the rule Reimburse against 1: never (Claim where (exists Reimbursement for this) and (not (exists Receipt for this))).

## Every write that an undeletable or frozen refinement forbids (one firing meets a member, with a witness)

None.

## Every write against undeletable or frozen that could not be told (suspected, no witness)

None.

## Every required field that a selection may leave empty (not safe)

None.

## Every scheduled error (one firing can end in a forbidden state)

- subscription-autotopup: the rule Renew against 1: never (Account where (balance + creditLimit) < 0) (confirmed by the concrete run).
- subscription-overdraw: the rule Renew against 1: never (Account where (balance + creditLimit) < 0) (confirmed by the concrete run).

## Every input that the door check leaves to the end of the transaction

- loan-request, a refusal with a gap: the rule OpenLoan against 2: never (Loan where amount < 100) (amount > 0 and amount < 100).
- parts-order, a refusal with a gap: the rule PlaceLine against 2: never (OrderLine where (quantity + freight) > 500).
- studio-reservation, a value check that the door could make: the rule ReserveStudio against 1: Reservation requires firstDay < lastDay.

## Every advisory

- billing: SendReceipt can create a second Receipt for the same Invoice. An Invoice can leave PaidInvoice and enter PaidInvoice again, and the trigger does not check for an existing Receipt.
- 00-billing: SendReceipt can create a second Receipt for the same Invoice. An Invoice can leave PaidInvoice and enter PaidInvoice again, and the trigger does not check for an existing Receipt.
- 01-tidy: SendReceipt can create a second Receipt for the same Invoice. An Invoice can leave PaidInvoice and enter PaidInvoice again, and the trigger does not check for an existing Receipt.
- 02-discounts: SendReceipt can create a second Receipt for the same Invoice. An Invoice can leave PaidInvoice and enter PaidInvoice again, and the trigger does not check for an existing Receipt.
- 03-remind-issued: SendReceipt can create a second Receipt for the same Invoice. An Invoice can leave PaidInvoice and enter PaidInvoice again, and the trigger does not check for an existing Receipt.
- 04-nudge: SendReceipt can create a second Receipt for the same Invoice. An Invoice can leave PaidInvoice and enter PaidInvoice again, and the trigger does not check for an existing Receipt.
- 05-zero-total-receipts: SendReceipt can create a second Receipt for the same Invoice. An Invoice can leave PaidInvoice and enter PaidInvoice again, and the trigger does not check for an existing Receipt.
- 06-payments-positive: the rules already guarantee 3: never (Payment where amount <= 0).
- 06-payments-positive: the refusal 2: never (SubmitPayment where amount <= 0) duplicates the constraint 3: never (Payment where amount <= 0), through the rule RecordPayment.
- 06-payments-positive: SendReceipt can create a second Receipt for the same Invoice. An Invoice can leave PaidInvoice and enter PaidInvoice again, and the trigger does not check for an existing Receipt.
- loyalty: the rules already guarantee 1: never (Member where referrer == this).
- membership: the rules already guarantee 1: never SelfReferral.
- membership: the rules already guarantee 4: never (Member where count(OpenDelinquencyFlag where member == this) > 1).
- pharmacy: the rules already guarantee 25: never (Fill where quantity <= 0).
- pharmacy: the refusal 6: never (SetReorderPoint where reorderPoint < 0) duplicates the constraint 7: never (Drug where reorderPoint < 0), through the rule ApplyReorderPoint.
- pharmacy: the refusal 11: never (CountLot where counted < 0) duplicates the constraint 9: never (StockLot where onHand < 0), through the rule AdjustCount.
- vendors: ChangePrice refuses `price < product.cost`, but ListProduct can lead to a Product for which `price < cost` holds (through RecordProduct).
- loan-request: the refusal 1: never (RequestLoan where amount <= 0) duplicates the constraint 2: never (Loan where amount < 100), through the rule OpenLoan.
