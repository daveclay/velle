# The validator with Z3 and with the tableau

Written by `./gradlew :condition-solver:compareValidation` (`conditionsolver.engine.ValidationComparison`).
Each spec is validated twice. The first run asks Z3 every question about conditions. The second run asks the tableau
the three questions that the tableau answers one for one (whether conditions can hold together, whether a rule's body
takes its record out of its condition, and whether a body takes its own record into another rule's condition), and Z3 the rest.

## Summary

- Specs compared: 306.
- Specs whose diagnostics are the same under both engines: 272.
- Specs whose diagnostics differ: 34.
- Specs that did not reach the validator under one engine or both: 3.
  - With Z3, `working-docs/examples/survey/08-timestamp-field-name-refused.velle`: VelleSyntaxError: expected LIDENT, found KW('timestamp') (at 4:5)
  - With the tableau, `working-docs/examples/survey/08-timestamp-field-name-refused.velle`: VelleSyntaxError: expected LIDENT, found KW('timestamp') (at 4:5)
  - With Z3, `working-docs/examples/survey/43-tolerates-names-oq-tag-refused.velle`: VelleSyntaxError: a never signs 'tolerates contention' only (OQ40), found LIDENT('loss') (at 12:44)
  - With the tableau, `working-docs/examples/survey/43-tolerates-names-oq-tag-refused.velle`: VelleSyntaxError: a never signs 'tolerates contention' only (OQ40), found LIDENT('loss') (at 12:44)
  - With Z3, `working-docs/examples/survey/65-taker-without-body-refused.velle`: VelleSyntaxError: expected '{' after 'is Ask' — a shape that takes another's declarations has a body of its own, found NEWLINE('
  - With the tableau, `working-docs/examples/survey/65-taker-without-body-refused.velle`: VelleSyntaxError: expected '{' after 'is Ask' — a shape that takes another's declarations has a body of its own, found NEWLINE('
- Time spent validating: 18 seconds with Z3, 26 seconds with the tableau.
- The specs that took longest with the tableau:
  - `condition-solver/mutants/membership/mem-flag-offbyone.velle`: 10226 ms, against 142 ms with Z3.
  - `condition-solver/mutants/pharmacy/ph-correction-dropped-write.velle`: 1999 ms, against 1660 ms with Z3.
  - `condition-solver/mutants/pharmacy/ph-fill-dispensable-received.velle`: 1520 ms, against 1544 ms with Z3.
  - `condition-solver/mutants/pharmacy/ph-reorder-refusal-offbyone.velle`: 1389 ms, against 1533 ms with Z3.
  - `condition-solver/mutants/membership/mem-open-flag-created-twice.velle`: 1325 ms, against 335 ms with Z3.
  - `condition-solver/mutants/membership/mem-open-trigger-narrowed.velle`: 1301 ms, against 329 ms with Z3.
  - `working-docs/examples/survey/78-required-field-empty-selection-accepted.velle`: 1253 ms, against 289 ms with Z3.
  - `examples/pharmacy/pharmacy.velle`: 1252 ms, against 1509 ms with Z3.

## Specs whose verdict changes

A spec compiles when the validator reports no error. Advisories and notices do not stop a spec compiling.

- `condition-solver/examples/invoice-void-frozen.velle`: refused with Z3, compiles with the tableau.
- `condition-solver/examples/listing-rejected-sweep.velle`: refused with Z3, compiles with the tableau.
- `condition-solver/examples/meter-allowance-trim.velle`: refused with Z3, compiles with the tableau.
- `condition-solver/mutants/bookings/bk-dropped-other-not-self.velle`: compiles with Z3, refused with the tableau.
- `working-docs/examples/survey/76-depth-3-count-same-records-accepted.velle`: compiles with Z3, refused with the tableau.
- `working-docs/examples/survey/77-undeletable-sweep-of-rejected-refused.velle`: refused with Z3, compiles with the tableau.

## Differences by check

A diagnostic that only one engine gives is paired with a diagnostic of the same check that only the other engine gives in the same spec, when there is one.
A message that says "cannot prove" is one where the engine settled the question neither way.

| Check | What differs | Diagnostics |
|---|---|---|
| V1 | the tableau settles a question Z3 could not | 1 |
| V1 | neither settles the question, and the reasons differ | 1 |
| V10 | only Z3 gives the diagnostic | 1 |
| V10 | both settle the question, and the wording differs | 3 |
| V18 | the tableau settles a question Z3 could not | 1 |
| V18 | neither settles the question, and the reasons differ | 1 |
| V18 | both settle the question, and the wording differs | 1 |
| V2 | the tableau settles a question Z3 could not | 1 |
| V2 | neither settles the question, and the reasons differ | 1 |
| V27 | only Z3 gives the diagnostic | 2 |
| V27 | both settle the question, and the wording differs | 2 |
| V29 | both settle the question, and the wording differs | 1 |
| V39 | only the tableau gives the diagnostic | 4 |
| V41 | only Z3 gives the diagnostic | 20 |
| V41 | both settle the question, and the wording differs | 3 |
| V5 | only Z3 gives the diagnostic | 1 |
| V5 | both settle the question, and the wording differs | 1 |

## Differences by spec

### `compiler/src/test/resources/diagnostics/F2-is-held-on-a-value.velle`

- V18, both settle the question, and the wording differs:
  - With Z3, error: [V18] a CloseAccount with seller the Seller below, and a Seller with name "" can arrive that no rule or 'never' answers, and it is transient, so an unanswered one would be ignored with no record that it arrived. Add a rule over 'CloseAccount' with no condition, refuse the rest with 'never (CloseAccount where not P)' beside a rule on 'P', or write one rule whose reason is a conditional value (Reference §4)
  - With the tableau, error: [V18] a CloseAccount with seller the Seller below, and a Seller with name "text 1", and a Listing with seller the Seller above can arrive that no rule or 'never' answers, and it is transient, so an unanswered one would be ignored with no record that it arrived. Add a rule over 'CloseAccount' with no condition, refuse the rest with 'never (CloseAccount where not P)' beside a rule on 'P', or write one rule whose reason is a conditional value (Reference §4)

### `compiler/src/test/resources/diagnostics/V1-rules-not-proven-apart-by-text-length.velle`

- V1, neither settles the question, and the reasons differ:
  - With Z3, error: [V1] rules 'MarkLong' and 'MarkShort' both assign Product.label, and the compiler cannot prove they never fire for the same record, because it does not work out the value of `length(code)`, since it does not reason about the order or the length of texts. Give the two rules conditions that exclude each other, such as 'P' for one and 'not P' for the other, or assign Product.label in one rule (Reference §12)
  - With the tableau, error: [V1] rules 'MarkLong' and 'MarkShort' both assign Product.label, and the compiler cannot prove they never fire for the same record, because it does not reason exactly about `length(Product#0.code) > 3`, `length(Product#0.code) < 5`. Give the two rules conditions that exclude each other, such as 'P' for one and 'not P' for the other, or assign Product.label in one rule (Reference §12)

### `compiler/src/test/resources/diagnostics/V1-rules-not-proven-apart.velle`

- V1, the tableau settles a question Z3 could not:
  - With Z3, error: [V1] rules 'MarkPaid' and 'MarkFew' both assign Invoice.status, and the compiler cannot prove they never fire for the same record, because it does not work out the value of one of `count(Payment where invoice == this)`, `exists Payment for this`. Give the two rules conditions that exclude each other, such as 'P' for one and 'not P' for the other, or assign Invoice.status in one rule (Reference §12)
  - With the tableau, error: [V1] rules 'MarkPaid' and 'MarkFew' both assign Invoice.status, and both can fire for one record, for example an Invoice, and a Payment with invoice the Invoice above. Give the two rules conditions that exclude each other, such as 'P' for one and 'not P' for the other, or assign Invoice.status in one rule (Reference §12)

### `compiler/src/test/resources/diagnostics/V10-nightly-assignment-forbidden.velle`

- V10, both settle the question, and the wording differs:
  - With Z3, error: [V10] rule 'CloseDormant' assigns 'Account.closed' on the schedule Nightly, which no request sets off, and the 'never' (Account where closed and (balance > 0)) forbids that for a DormantAccount where balance > 0. The shapes involved: an Account. No request is there to be turned away, so the firing would be refused at every tick. Say what happens to such a record: condition 'CloseDormant' so that the rule leaves the record alone, or add a constraint under which the record cannot exist (Reference §21)
  - With the tableau, error: [V10] rule 'CloseDormant' assigns 'Account.closed' on the schedule Nightly, which no request sets off, and the 'never' (Account where closed and (balance > 0)) forbids that for a DormantAccount where balance > 0, and these steps from an empty system lead to such a firing: (1) an Account request with owner "text 1", balance 1, dormant true, and closed false; (2) the schedule Nightly ticks. No request is there to be turned away, so the firing would be refused at every tick. Say what happens to such a record: condition 'CloseDormant' so that the rule leaves the record alone, or add a constraint under which the record cannot exist (Reference §21)

### `compiler/src/test/resources/diagnostics/V18-answers-not-proven-over-text-length.velle`

- V18, neither settles the question, and the reasons differ:
  - With Z3, error: [V18] the compiler cannot prove that a rule or a 'never' answers every 'Register', because it does not work out the value of `length(code)`, since it does not reason about the order or the length of texts, and it is transient, so an unanswered one would be ignored with no record that it arrived. Add a rule over 'Register' with no condition, refuse the rest with 'never (Register where not P)' beside a rule on 'P', or write one rule whose reason is a conditional value (Reference §4)
  - With the tableau, error: [V18] the compiler cannot prove that a rule or a 'never' answers every 'Register', because it does not reason exactly about `length(Register#0.code) <= 3`, `length(Register#0.code) >= 3`, and it is transient, so an unanswered one would be ignored with no record that it arrived. Add a rule over 'Register' with no condition, refuse the rest with 'never (Register where not P)' beside a rule on 'P', or write one rule whose reason is a conditional value (Reference §4)

### `compiler/src/test/resources/diagnostics/V18-answers-not-proven.velle`

- V18, the tableau settles a question Z3 could not:
  - With Z3, error: [V18] the compiler cannot prove that a rule or a 'never' answers every 'Withdraw', because it does not work out the value of one of `count(account.deposits)`, `sum(account.deposits, amount)`, and it is transient, so an unanswered one would be ignored with no record that it arrived. Add a rule over 'Withdraw' with no condition, refuse the rest with 'never (Withdraw where not P)' beside a rule on 'P', or write one rule whose reason is a conditional value (Reference §4)
  - With the tableau, error: [V18] a Withdraw with amount 1 and account the Account below, and an Account with name "text 1", and a Deposit with amount 0 and account the Account above can arrive that no rule or 'never' answers, and it is transient, so an unanswered one would be ignored with no record that it arrived. Add a rule over 'Withdraw' with no condition, refuse the rest with 'never (Withdraw where not P)' beside a rule on 'P', or write one rule whose reason is a conditional value (Reference §4)

### `compiler/src/test/resources/diagnostics/V2-guard-not-proven-over-text-length.velle`

- V2, neither settles the question, and the reasons differ:
  - With Z3, error: [V2] rule 'Shorten' may never leave its trigger state, so it may fire again for the same record: the compiler cannot prove its body takes the record out of its condition, because it does not work out the value of `length(code)`, since it does not reason about the order or the length of texts; write the guard as a condition the compiler can follow, such as a 'not exists' of a record the body creates or a field the body sets (Reference §18)
  - With the tableau, error: [V2] rule 'Shorten' may never leave its trigger state, so it may fire again for the same record: the compiler cannot prove its body takes the record out of its condition, because it does not reason exactly about `length(Product#0.shortCode) > 3`, `length(Product#0.code) > 3`; write the guard as a condition the compiler can follow, such as a 'not exists' of a record the body creates or a field the body sets (Reference §18)

### `compiler/src/test/resources/diagnostics/V2-guard-not-proven.velle`

- V2, the tableau settles a question Z3 could not:
  - With Z3, error: [V2] rule 'Settle' may never leave its trigger state, so it may fire again for the same record: the compiler cannot prove its body takes the record out of its condition, because it does not work out the value of one of `Payment from { ... } inside a `for each``, `sum(payments, amount)`; write the guard as a condition the compiler can follow, such as a 'not exists' of a record the body creates or a field the body sets (Reference §18)
  - With the tableau, error: [V2] rule 'Settle' never leaves its trigger state, so it would fire again for the same record: for example an Invoice with total 1 still meets its condition after the body runs; make the body change what its condition reads so the condition becomes false, for example by creating the record a 'not exists' waits for or by setting the field the condition tests (Reference §18)

### `compiler/src/test/resources/diagnostics/V27-undeletable-reached.velle`

- V27, both settle the question, and the wording differs:
  - With Z3, error: [V27] rule 'ApplyDiscard' deletes a 'Listing' ('delete listing'), but a member of 'PricedListing' is undeletable, and it can delete a member of 'PricedListing', for example when the rule fires for a Discard with listing the Listing below, and a Listing with price 101. Condition the rule so it deletes only records outside 'PricedListing', such as 'not (listing is PricedListing)', so a refused delete is kept as data (Reference §8, "Frozen fields")
  - With the tableau, error: [V27] rule 'ApplyDiscard' deletes a 'Listing' ('delete listing'), but a member of 'PricedListing' is undeletable, and these steps from an empty system lead to a firing that deletes a member: (1) a Listing request with price 101; (2) a Discard request with listing the Listing from step 1. Condition the rule so it deletes only records outside 'PricedListing', such as 'not (listing is PricedListing)', so a refused delete is kept as data (Reference §8, "Frozen fields")

### `compiler/src/test/resources/diagnostics/V29-firing-breaks-never.velle`

- V29, both settle the question, and the wording differs:
  - With Z3, error: [V29] rule 'CancelUnpaid' creates a 'Cancellation' on the schedule Nightly, which no request sets off, and the 'never' (Shipment where order is CancelledOrder) forbids that for a record the rule applies to: an Order, and a Shipment with order the Order above. No request is there to be turned away, so the firing would be refused at every tick. Say what happens to such a record: condition 'CancelUnpaid' so that the rule leaves the record alone, or add a constraint under which the record cannot exist (Reference §21)
  - With the tableau, error: [V29] rule 'CancelUnpaid' creates a 'Cancellation' on the schedule Nightly, which no request sets off, and the 'never' (Shipment where order is CancelledOrder) forbids that for a record the rule applies to, and these steps from an empty system lead to such a firing: (1) an Order request with reference "text 1" and placedOn 1970-01-01; (2) a Shipment request with shippedOn 2024-10-04 and order the Order from step 1; (3) the schedule Nightly ticks at 1970-01-09T12:00. No request is there to be turned away, so the firing would be refused at every tick. Say what happens to such a record: condition 'CancelUnpaid' so that the rule leaves the record alone, or add a constraint under which the record cannot exist (Reference §21)

### `compiler/src/test/resources/diagnostics/V41-rule-and-constraint-cannot-both-take-effect.velle`

- V41, both settle the question, and the wording differs:
  - With Z3, error: [V41] rule 'Ship' and the 'never' (Order where (exists Shipment for this) and (not (exists Payment for this))) cannot both take effect: whenever an Order is committed and 'Ship' fires, a record is left in the state the constraint forbids, so 'Ship' never fires without its request being turned away; change the condition of 'Ship' so that it does not fire then, or change the constraint
  - With the tableau, error: [V41] rule 'Ship' and the 'never' (Order where (exists Shipment for this) and (not (exists Payment for this))) cannot both take effect: every firing of 'Ship' leaves a record in the state the constraint forbids, so 'Ship' never fires without its request being turned away, and these steps from an empty system lead to such a firing: (1) an Order request with total 0. Change the condition of 'Ship' so that it does not fire then, or change the constraint

### `compiler/src/test/resources/diagnostics/V5-frozen-field-written.velle`

- V5, both settle the question, and the wording differs:
  - With Z3, error: [V5] rule 'ApplyDue' writes Invoice.due, frozen while a member of 'LargeInvoice', and it can write one that is a member, for example when the rule fires for a ChangeDue with invoice the Invoice below, and an Invoice with amount 101. Condition the rule so the record it writes is never in 'LargeInvoice', such as 'not (invoice is LargeInvoice)' (Reference §8, "Frozen fields")
  - With the tableau, error: [V5] rule 'ApplyDue' writes Invoice.due, frozen while a member of 'LargeInvoice', and these steps from an empty system lead to a firing that writes one that is a member: (1) an Invoice request with amount 101 and due 2024-10-04; (2) a ChangeDue request with newDue 2024-10-04 and invoice the Invoice from step 1. Condition the rule so the record it writes is never in 'LargeInvoice', such as 'not (invoice is LargeInvoice)' (Reference §8, "Frozen fields")

### `condition-solver/examples/expense-reimbursement.velle`

- V41, both settle the question, and the wording differs:
  - With Z3, error: [V41] rule 'Reimburse' and the 'never' (Claim where (exists Reimbursement for this) and (not (exists Receipt for this))) cannot both take effect: whenever a Claim is committed and 'Reimburse' fires, a record is left in the state the constraint forbids, so 'Reimburse' never fires without its request being turned away; change the condition of 'Reimburse' so that it does not fire then, or change the constraint
  - With the tableau, error: [V41] rule 'Reimburse' and the 'never' (Claim where (exists Reimbursement for this) and (not (exists Receipt for this))) cannot both take effect: every firing of 'Reimburse' leaves a record in the state the constraint forbids, so 'Reimburse' never fires without its request being turned away, and these steps from an empty system lead to such a firing: (1) a Claim request with employee "text 1" and amount 0. Change the condition of 'Reimburse' so that it does not fire then, or change the constraint

### `condition-solver/examples/invoice-void-frozen.velle`

- V5, only Z3 gives the diagnostic:
  - With Z3, error: [V5] rule 'ZeroVoided' writes Invoice.total, frozen while a member of 'IssuedInvoice', and it can write one that is a member, for example when the rule fires for an Invoice with voided true and isIssued true. Condition the rule so the record it writes is never in 'IssuedInvoice', such as 'not (this is IssuedInvoice)' (Reference §8, "Frozen fields")

### `condition-solver/examples/listing-rejected-sweep.velle`

- V27, only Z3 gives the diagnostic:
  - With Z3, error: [V27] rule 'SweepRejected' deletes a 'Listing' ('delete this'), but a member of 'PublishedListing' is undeletable, and it can delete a member of 'PublishedListing', for example when the rule fires for a Listing with rejected true and isDraft false. Condition the rule so it deletes only records outside 'PublishedListing', such as 'not (this is PublishedListing)', so a refused delete is kept as data (Reference §8, "Frozen fields")

### `condition-solver/examples/meter-allowance-trim.velle`

- V10, only Z3 gives the diagnostic:
  - With Z3, error: [V10] rule 'Trim' assigns 'Meter.allowance' on the schedule Nightly, which no request sets off, and the 'never' (Meter where allowance < 0) forbids that for an Untrimmed where peak < 0. The shapes involved: a Meter. No request is there to be turned away, so the firing would be refused at every tick. Say what happens to such a record: condition 'Trim' so that the rule leaves the record alone, or add a constraint under which the record cannot exist (Reference §21)

### `condition-solver/examples/subscription-autotopup.velle`

- V10, both settle the question, and the wording differs:
  - With Z3, error: [V10] rule 'Renew' assigns 'Account.balance' on the schedule Nightly, which no request sets off, and the 'never' (Account where (balance + creditLimit) < 0) forbids that for a record the rule applies to: a Subscription with account the Account below, and an Account. The constraint reads 'Account.creditLimit', and the condition of 'Renew' says nothing about that field. No request is there to be turned away, so the firing would be refused at every tick. Say what happens to such a record: condition 'Renew' so that the rule leaves the record alone, or add a constraint under which the record cannot exist (Reference §21)
  - With the tableau, error: [V10] rule 'Renew' assigns 'Account.balance' on the schedule Nightly, which no request sets off, and the 'never' (Account where (balance + creditLimit) < 0) forbids that for a record the rule applies to, and these steps from an empty system lead to such a firing: (1) an Account request with owner "text 1", balance 0, creditLimit 0, autoTopUp true, and topUpAmount 0; (2) a Subscription request with price 1, paidThrough 1970-01-01, and account the Account from step 1; (3) the schedule Nightly ticks at 1970-01-01T12:00. The constraint reads 'Account.creditLimit', and the condition of 'Renew' says nothing about that field. No request is there to be turned away, so the firing would be refused at every tick. Say what happens to such a record: condition 'Renew' so that the rule leaves the record alone, or add a constraint under which the record cannot exist (Reference §21)

### `condition-solver/examples/subscription-overdraw.velle`

- V10, both settle the question, and the wording differs:
  - With Z3, error: [V10] rule 'Renew' assigns 'Account.balance' on the schedule Nightly, which no request sets off, and the 'never' (Account where (balance + creditLimit) < 0) forbids that for a record the rule applies to: a Subscription with account the Account below, and an Account. The constraint reads 'Account.creditLimit', and the condition of 'Renew' says nothing about that field. No request is there to be turned away, so the firing would be refused at every tick. Say what happens to such a record: condition 'Renew' so that the rule leaves the record alone, or add a constraint under which the record cannot exist (Reference §21)
  - With the tableau, error: [V10] rule 'Renew' assigns 'Account.balance' on the schedule Nightly, which no request sets off, and the 'never' (Account where (balance + creditLimit) < 0) forbids that for a record the rule applies to, and these steps from an empty system lead to such a firing: (1) an Account request with owner "text 1", balance 0, and creditLimit 0; (2) a Subscription request with price 1, paidThrough 1970-01-01, and account the Account from step 1; (3) the schedule Nightly ticks at 1970-01-01T12:00. The constraint reads 'Account.creditLimit', and the condition of 'Renew' says nothing about that field. No request is there to be turned away, so the firing would be refused at every tick. Say what happens to such a record: condition 'Renew' so that the rule leaves the record alone, or add a constraint under which the record cannot exist (Reference §21)

### `condition-solver/examples/visit-sibling-intake.velle`

- V41, only Z3 gives the diagnostic:
  - With Z3, notice: [V41] the compiler could not tell whether rule 'AssignRoom' and the 'never' (Visit where (exists Room for this) and (not (exists IntakeForm for this))) can both take effect, because rule 'OpenIntake' can change what the constraint reads before the transaction closes, and the compiler does not yet follow that

### `condition-solver/examples/z3-parity/arithmetic-forms.velle`

- V39, only the tableau gives the diagnostic:
  - With the tableau, error: [V39] no record can ever be a 'DivOdd': no Line meets 'Line where (quantity >= 0) and ((quantity / 2) < 0)', so nothing written over 'DivOdd' ever takes effect; change its condition so that some Line can meet it, or remove 'DivOdd'

### `condition-solver/examples/z3-parity/other-forms.velle`

- V39, only the tableau gives the diagnostic:
  - With the tableau, error: [V39] no record can ever be a 'HalfOdd': no Task meets 'Task where (count == 3) and ((count / 2) == 1)', so nothing written over 'HalfOdd' ever takes effect; change its condition so that some Task can meet it, or remove 'HalfOdd'

### `condition-solver/examples/z3-parity/text-forms.velle`

- V39, only the tableau gives the diagnostic:
  - With the tableau, error: [V39] no record can ever be a 'BlankAndContains': no Coupon meets 'Coupon where (code is empty) and (code contains "X")', so nothing written over 'BlankAndContains' ever takes effect; change its condition so that some Coupon can meet it, or remove 'BlankAndContains'

### `condition-solver/mutants/bookings/bk-dropped-other-not-self.velle`

- V41, both settle the question, and the wording differs:
  - With Z3, notice: [V41] the compiler could not tell whether rule 'Book' and the 'never' (StandingBooking where exists (StandingBooking as other where other.slot == this.slot)) can both take effect, because it does not work out the value of one of `exists (Cancellation where booking == this)`, `exists (StandingBooking as other where other.slot == this.slot)`
  - With the tableau, error: [V41] rule 'Book' and the 'never' (StandingBooking where exists (StandingBooking as other where other.slot == this.slot)) cannot both take effect: every firing of 'Book' leaves a record in the state the constraint forbids, so 'Book' never fires without its request being turned away, and these steps from an empty system lead to such a firing: (1) a BookNow request with slot 2024-10-04T00:00 and bookedFor "text 1". Change the condition of 'Book' so that it does not fire then, or change the constraint
- V41, only Z3 gives the diagnostic:
  - With Z3, notice: [V41] the compiler could not tell whether rule 'ApplyCancel' and the 'unique' (booking: one Booking unique on Cancellation) can both take effect, because it does not work out the value of `count(Cancellation where booking == this.booking)`, since it counts only the records it can name, and there may be others

### `condition-solver/mutants/moderation/mod-sweep-all-listings.velle`

- V27, both settle the question, and the wording differs:
  - With Z3, error: [V27] rule 'SweepOrphanedDrafts' deletes a 'Listing' ('delete this'), but a member of 'PublishedListing' is undeletable, and it can delete a member of 'PublishedListing', for example when the rule fires for a Listing with no seller and isDraft false. Condition the rule so it deletes only records outside 'PublishedListing', such as 'not (this is PublishedListing)', so a refused delete is kept as data (Reference §8, "Frozen fields")
  - With the tableau, error: [V27] rule 'SweepOrphanedDrafts' deletes a 'Listing' ('delete this'), but a member of 'PublishedListing' is undeletable, and these steps from an empty system lead to a firing that deletes a member: (1) a Seller request with name "a"; (2) a Listing request with title "text 1", isDraft false, and seller the Seller from step 1; (3) a CloseAccount request with seller the Seller from step 1. Condition the rule so it deletes only records outside 'PublishedListing', such as 'not (this is PublishedListing)', so a refused delete is kept as data (Reference §8, "Frozen fields")

### `condition-solver/mutants/pharmacy/ph-correction-dropped-write.velle`

- V41, only Z3 gives the diagnostic:
  - With Z3, notice: [V41] the compiler could not tell whether rule 'RecordVerification' and the 'never' (StockLot where onHand < 0) can both take effect, because it does not work out the value of `exists (licenceRenewals where expiresOn >= today)`, since it looks only at the records it can name, and there may be others
- V41, only Z3 gives the diagnostic:
  - With Z3, notice: [V41] the compiler could not tell whether rule 'RecordVerification' and the 'unique' (fill: one Fill unique on Verification) can both take effect, because it does not work out the value of one of `count(Verification where fill == this.fill)`, `exists (licenceRenewals where expiresOn >= today)`
- V41, only Z3 gives the diagnostic:
  - With Z3, notice: [V41] the compiler could not tell whether rule 'RecordPickup' and the 'unique' (fill: one Fill unique on Pickup) can both take effect, because it does not work out the value of one of `count(Pickup where fill == this.fill)`, `exists (claims where PaidClaim)`, `exists (verifications where outcome == "approved")`, and 3 more

### `condition-solver/mutants/pharmacy/ph-fill-dispensable-received.velle`

- V41, only Z3 gives the diagnostic:
  - With Z3, notice: [V41] the compiler could not tell whether rule 'RecordVerification' and the 'never' (StockLot where onHand < 0) can both take effect, because it does not work out the value of `exists (licenceRenewals where expiresOn >= today)`, since it looks only at the records it can name, and there may be others
- V41, only Z3 gives the diagnostic:
  - With Z3, notice: [V41] the compiler could not tell whether rule 'RecordVerification' and the 'unique' (fill: one Fill unique on Verification) can both take effect, because it does not work out the value of one of `count(Verification where fill == this.fill)`, `exists (licenceRenewals where expiresOn >= today)`
- V41, only Z3 gives the diagnostic:
  - With Z3, notice: [V41] the compiler could not tell whether rule 'RecordPickup' and the 'unique' (fill: one Fill unique on Pickup) can both take effect, because it does not work out the value of one of `count(Pickup where fill == this.fill)`, `exists (claims where PaidClaim)`, `exists (verifications where outcome == "approved")`, and 3 more

### `condition-solver/mutants/pharmacy/ph-reorder-refusal-offbyone.velle`

- V41, only Z3 gives the diagnostic:
  - With Z3, notice: [V41] the compiler could not tell whether rule 'RecordVerification' and the 'never' (StockLot where onHand < 0) can both take effect, because it does not work out the value of `exists (licenceRenewals where expiresOn >= today)`, since it looks only at the records it can name, and there may be others
- V41, only Z3 gives the diagnostic:
  - With Z3, notice: [V41] the compiler could not tell whether rule 'RecordVerification' and the 'unique' (fill: one Fill unique on Verification) can both take effect, because it does not work out the value of one of `count(Verification where fill == this.fill)`, `exists (licenceRenewals where expiresOn >= today)`
- V41, only Z3 gives the diagnostic:
  - With Z3, notice: [V41] the compiler could not tell whether rule 'RecordPickup' and the 'unique' (fill: one Fill unique on Pickup) can both take effect, because it does not work out the value of one of `count(Pickup where fill == this.fill)`, `exists (claims where PaidClaim)`, `exists (verifications where outcome == "approved")`, and 3 more

### `condition-solver/mutants/pharmacy/ph-reorder-write-minus-one.velle`

- V41, only Z3 gives the diagnostic:
  - With Z3, notice: [V41] the compiler could not tell whether rule 'RecordVerification' and the 'never' (StockLot where onHand < 0) can both take effect, because it does not work out the value of `exists (licenceRenewals where expiresOn >= today)`, since it looks only at the records it can name, and there may be others
- V41, only Z3 gives the diagnostic:
  - With Z3, notice: [V41] the compiler could not tell whether rule 'RecordVerification' and the 'unique' (fill: one Fill unique on Verification) can both take effect, because it does not work out the value of one of `count(Verification where fill == this.fill)`, `exists (licenceRenewals where expiresOn >= today)`
- V41, only Z3 gives the diagnostic:
  - With Z3, notice: [V41] the compiler could not tell whether rule 'RecordPickup' and the 'unique' (fill: one Fill unique on Pickup) can both take effect, because it does not work out the value of one of `count(Pickup where fill == this.fill)`, `exists (claims where PaidClaim)`, `exists (verifications where outcome == "approved")`, and 3 more

### `condition-solver/mutants/vendors/ven-refusal-moved-to-constraint.velle`

- V41, only Z3 gives the diagnostic:
  - With Z3, notice: [V41] the compiler could not tell whether rule 'ApplyPrice' and the 'never' (Product where price < cost) can both take effect, because it does not work out the value of `exists (VendorAssignment where (staff == this.actor) and (vendor == this.product.vendor))`, since it looks only at the records it can name, and there may be others

### `examples/peptides/peptides.velle`

- V41, only Z3 gives the diagnostic:
  - With Z3, notice: [V41] the compiler could not tell whether rule 'ApplyCancel' and the 'never' (CollectionTask where dayMark < 0) can both take effect, because it does not work out the value of one of `count(FieldPlot where (trial == this.trial) and (not (exists (scoutings where daysAfterPlanting >= this.dayMark))))`, `count(GreenhousePlot where (trial == this.trial) and (not (exists (plotObservations where dayAfterTreatment >= this.dayMark))))`

### `examples/pharmacy/pharmacy.velle`

- V41, only Z3 gives the diagnostic:
  - With Z3, notice: [V41] the compiler could not tell whether rule 'RecordVerification' and the 'never' (StockLot where onHand < 0) can both take effect, because it does not work out the value of `exists (licenceRenewals where expiresOn >= today)`, since it looks only at the records it can name, and there may be others
- V41, only Z3 gives the diagnostic:
  - With Z3, notice: [V41] the compiler could not tell whether rule 'RecordVerification' and the 'unique' (fill: one Fill unique on Verification) can both take effect, because it does not work out the value of one of `count(Verification where fill == this.fill)`, `exists (licenceRenewals where expiresOn >= today)`
- V41, only Z3 gives the diagnostic:
  - With Z3, notice: [V41] the compiler could not tell whether rule 'RecordPickup' and the 'unique' (fill: one Fill unique on Pickup) can both take effect, because it does not work out the value of one of `count(Pickup where fill == this.fill)`, `exists (claims where PaidClaim)`, `exists (verifications where outcome == "approved")`, and 3 more

### `working-docs/examples/survey/65-ask-answer-silence-taken-three-times.velle`

- V41, only Z3 gives the diagnostic:
  - With Z3, notice: [V41] the compiler could not tell whether rule 'TellOwner' and the 'unique' (about: one Ask unique on Notice) can both take effect, because it does not work out the value of one of `Answer.ask`, `count(Notice where about == this.about)`, `exists (Answer where (ask == this) and (outcome == "succeeded"))`, and 2 more

### `working-docs/examples/survey/76-depth-3-count-same-records-accepted.velle`

- V39, only the tableau gives the diagnostic:
  - With the tableau, error: [V39] no record can ever be a 'Odd': no Invoice meets 'Invoice where (count(payments where count(refunds where count(approvals) > 0) > 0) > 0) and (count(payments where count(refunds where exists (approvals)) >= 1) == 0)', so nothing written over 'Odd' ever takes effect; change its condition so that some Invoice can meet it, or remove 'Odd'

### `working-docs/examples/survey/77-undeletable-sweep-of-rejected-refused.velle`

- V27, only Z3 gives the diagnostic:
  - With Z3, error: [V27] rule 'SweepRejected' deletes a 'Listing' ('delete this'), but a member of 'PublishedListing' is undeletable, and it can delete a member of 'PublishedListing', for example when the rule fires for a Listing with rejected true and isDraft false. Condition the rule so it deletes only records outside 'PublishedListing', such as 'not (this is PublishedListing)', so a refused delete is kept as data (Reference §8, "Frozen fields")

