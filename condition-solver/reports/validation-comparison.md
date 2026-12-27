# The validator with Z3 and with the tableau

Written by `./gradlew :condition-solver:compareValidation` (`conditionsolver.engine.ValidationComparison`).
Each spec is validated twice. The first run asks Z3 every question about conditions. The second run asks the tableau
the three questions that the tableau answers one for one (whether conditions can hold together, whether a rule's body
takes its record out of its condition, and whether a body takes its own record into another rule's condition), and Z3 the rest.

## Summary

- Specs compared: 306.
- Specs whose diagnostics are the same under both engines: 289.
- Specs whose diagnostics differ: 17.
- Specs that did not reach the validator under one engine or both: 3.
  - With Z3, `working-docs/examples/survey/08-timestamp-field-name-refused.velle`: VelleSyntaxError: expected LIDENT, found KW('timestamp') (at 4:5)
  - With the tableau, `working-docs/examples/survey/08-timestamp-field-name-refused.velle`: VelleSyntaxError: expected LIDENT, found KW('timestamp') (at 4:5)
  - With Z3, `working-docs/examples/survey/43-tolerates-names-oq-tag-refused.velle`: VelleSyntaxError: a never signs 'tolerates contention' only (OQ40), found LIDENT('loss') (at 12:44)
  - With the tableau, `working-docs/examples/survey/43-tolerates-names-oq-tag-refused.velle`: VelleSyntaxError: a never signs 'tolerates contention' only (OQ40), found LIDENT('loss') (at 12:44)
  - With Z3, `working-docs/examples/survey/65-taker-without-body-refused.velle`: VelleSyntaxError: expected '{' after 'is Ask' — a shape that takes another's declarations has a body of its own, found NEWLINE('
  - With the tableau, `working-docs/examples/survey/65-taker-without-body-refused.velle`: VelleSyntaxError: expected '{' after 'is Ask' — a shape that takes another's declarations has a body of its own, found NEWLINE('
- Time spent validating: 18 seconds with Z3, 11 seconds with the tableau.

## Specs whose verdict changes

A spec compiles when the validator reports no error. Advisories and notices do not stop a spec compiling.

- `condition-solver/examples/invoice-void-frozen.velle`: refused with Z3, compiles with the tableau.
- `condition-solver/examples/listing-rejected-sweep.velle`: refused with Z3, compiles with the tableau.
- `working-docs/examples/survey/76-depth-3-count-same-records-accepted.velle`: compiles with Z3, refused with the tableau.
- `working-docs/examples/survey/77-undeletable-sweep-of-rejected-refused.velle`: refused with Z3, compiles with the tableau.

## Differences by check

A diagnostic that only one engine gives is paired with a diagnostic of the same check that only the other engine gives in the same spec, when there is one.
A message that says "cannot prove" is one where the engine settled the question neither way.

| Check | What differs | Diagnostics |
|---|---|---|
| V1 | the tableau settles a question Z3 could not | 1 |
| V1 | neither settles the question, and the reasons differ | 1 |
| V18 | the tableau settles a question Z3 could not | 1 |
| V18 | neither settles the question, and the reasons differ | 1 |
| V18 | both settle the question, and the wording differs | 1 |
| V2 | the tableau settles a question Z3 could not | 1 |
| V2 | neither settles the question, and the reasons differ | 1 |
| V27 | only Z3 gives the diagnostic | 2 |
| V27 | both settle the question, and the wording differs | 2 |
| V39 | only the tableau gives the diagnostic | 4 |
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

### `compiler/src/test/resources/diagnostics/V5-frozen-field-written.velle`

- V5, both settle the question, and the wording differs:
  - With Z3, error: [V5] rule 'ApplyDue' writes Invoice.due, frozen while a member of 'LargeInvoice', and it can write one that is a member, for example when the rule fires for a ChangeDue with invoice the Invoice below, and an Invoice with amount 101. Condition the rule so the record it writes is never in 'LargeInvoice', such as 'not (invoice is LargeInvoice)' (Reference §8, "Frozen fields")
  - With the tableau, error: [V5] rule 'ApplyDue' writes Invoice.due, frozen while a member of 'LargeInvoice', and these steps from an empty system lead to a firing that writes one that is a member: (1) an Invoice request with amount 101 and due 2024-10-04; (2) a ChangeDue request with newDue 2024-10-04 and invoice the Invoice from step 1. Condition the rule so the record it writes is never in 'LargeInvoice', such as 'not (invoice is LargeInvoice)' (Reference §8, "Frozen fields")

### `condition-solver/examples/invoice-void-frozen.velle`

- V5, only Z3 gives the diagnostic:
  - With Z3, error: [V5] rule 'ZeroVoided' writes Invoice.total, frozen while a member of 'IssuedInvoice', and it can write one that is a member, for example when the rule fires for an Invoice with voided true and isIssued true. Condition the rule so the record it writes is never in 'IssuedInvoice', such as 'not (this is IssuedInvoice)' (Reference §8, "Frozen fields")

### `condition-solver/examples/listing-rejected-sweep.velle`

- V27, only Z3 gives the diagnostic:
  - With Z3, error: [V27] rule 'SweepRejected' deletes a 'Listing' ('delete this'), but a member of 'PublishedListing' is undeletable, and it can delete a member of 'PublishedListing', for example when the rule fires for a Listing with rejected true and isDraft false. Condition the rule so it deletes only records outside 'PublishedListing', such as 'not (this is PublishedListing)', so a refused delete is kept as data (Reference §8, "Frozen fields")

### `condition-solver/examples/z3-parity/arithmetic-forms.velle`

- V39, only the tableau gives the diagnostic:
  - With the tableau, error: [V39] no record can ever be a 'DivOdd': no Line meets 'Line where (quantity >= 0) and ((quantity / 2) < 0)', so nothing written over 'DivOdd' ever takes effect; change its condition so that some Line can meet it, or remove 'DivOdd'

### `condition-solver/examples/z3-parity/other-forms.velle`

- V39, only the tableau gives the diagnostic:
  - With the tableau, error: [V39] no record can ever be a 'HalfOdd': no Task meets 'Task where (count == 3) and ((count / 2) == 1)', so nothing written over 'HalfOdd' ever takes effect; change its condition so that some Task can meet it, or remove 'HalfOdd'

### `condition-solver/examples/z3-parity/text-forms.velle`

- V39, only the tableau gives the diagnostic:
  - With the tableau, error: [V39] no record can ever be a 'BlankAndContains': no Coupon meets 'Coupon where (code is empty) and (code contains "X")', so nothing written over 'BlankAndContains' ever takes effect; change its condition so that some Coupon can meet it, or remove 'BlankAndContains'

### `condition-solver/mutants/moderation/mod-sweep-all-listings.velle`

- V27, both settle the question, and the wording differs:
  - With Z3, error: [V27] rule 'SweepOrphanedDrafts' deletes a 'Listing' ('delete this'), but a member of 'PublishedListing' is undeletable, and it can delete a member of 'PublishedListing', for example when the rule fires for a Listing with no seller and isDraft false. Condition the rule so it deletes only records outside 'PublishedListing', such as 'not (this is PublishedListing)', so a refused delete is kept as data (Reference §8, "Frozen fields")
  - With the tableau, error: [V27] rule 'SweepOrphanedDrafts' deletes a 'Listing' ('delete this'), but a member of 'PublishedListing' is undeletable, and these steps from an empty system lead to a firing that deletes a member: (1) a Seller request with name "a"; (2) a Listing request with title "text 1", isDraft false, and seller the Seller from step 1; (3) a CloseAccount request with seller the Seller from step 1. Condition the rule so it deletes only records outside 'PublishedListing', such as 'not (this is PublishedListing)', so a refused delete is kept as data (Reference §8, "Frozen fields")

### `working-docs/examples/survey/76-depth-3-count-same-records-accepted.velle`

- V39, only the tableau gives the diagnostic:
  - With the tableau, error: [V39] no record can ever be a 'Odd': no Invoice meets 'Invoice where (count(payments where count(refunds where count(approvals) > 0) > 0) > 0) and (count(payments where count(refunds where exists (approvals)) >= 1) == 0)', so nothing written over 'Odd' ever takes effect; change its condition so that some Invoice can meet it, or remove 'Odd'

### `working-docs/examples/survey/77-undeletable-sweep-of-rejected-refused.velle`

- V27, only Z3 gives the diagnostic:
  - With Z3, error: [V27] rule 'SweepRejected' deletes a 'Listing' ('delete this'), but a member of 'PublishedListing' is undeletable, and it can delete a member of 'PublishedListing', for example when the rule fires for a Listing with rejected true and isDraft false. Condition the rule so it deletes only records outside 'PublishedListing', such as 'not (this is PublishedListing)', so a refused delete is kept as data (Reference §8, "Frozen fields")

