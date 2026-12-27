# The validator with the prover, with and without Z3

Written by `conditionsolver.engine.ValidationComparison`.
Each spec is validated twice, both times with the prover. In the first run Z3 answers every question that the prover leaves to Z3. In the second run every question asked of Z3 is answered "could not tell", as if Z3 were gone. Every difference is a question that only Z3 settles today, which removing Z3 would lose.

## Summary

- Specs compared: 306.
- Specs whose diagnostics are the same in both runs: 296.
- Specs whose diagnostics differ: 10.
- Specs that did not reach the validator under one engine or both: 3.
  - With Z3 behind the prover, `working-docs/examples/survey/08-timestamp-field-name-refused.velle`: VelleSyntaxError: expected LIDENT, found KW('timestamp') (at 4:5)
  - With the prover alone, `working-docs/examples/survey/08-timestamp-field-name-refused.velle`: VelleSyntaxError: expected LIDENT, found KW('timestamp') (at 4:5)
  - With Z3 behind the prover, `working-docs/examples/survey/43-tolerates-names-oq-tag-refused.velle`: VelleSyntaxError: a never signs 'tolerates contention' only (OQ40), found LIDENT('loss') (at 12:44)
  - With the prover alone, `working-docs/examples/survey/43-tolerates-names-oq-tag-refused.velle`: VelleSyntaxError: a never signs 'tolerates contention' only (OQ40), found LIDENT('loss') (at 12:44)
  - With Z3 behind the prover, `working-docs/examples/survey/65-taker-without-body-refused.velle`: VelleSyntaxError: expected '{' after 'is Ask' — a shape that takes another's declarations has a body of its own, found NEWLINE('
  - With the prover alone, `working-docs/examples/survey/65-taker-without-body-refused.velle`: VelleSyntaxError: expected '{' after 'is Ask' — a shape that takes another's declarations has a body of its own, found NEWLINE('
- Time spent validating: 27 seconds with Z3 behind the prover, 23 seconds with the prover alone.
- The specs that took longest with the prover alone:
  - `condition-solver/mutants/membership/mem-flag-offbyone.velle`: 9059 ms, against 9682 ms with Z3 behind the prover.
  - `condition-solver/mutants/pharmacy/ph-fill-dispensable-received.velle`: 1472 ms, against 1539 ms with Z3 behind the prover.
  - `condition-solver/mutants/pharmacy/ph-correction-dropped-write.velle`: 1369 ms, against 2188 ms with Z3 behind the prover.
  - `condition-solver/mutants/pharmacy/ph-reorder-refusal-offbyone.velle`: 1318 ms, against 1278 ms with Z3 behind the prover.
  - `working-docs/examples/survey/78-required-field-empty-selection-accepted.velle`: 1296 ms, against 1314 ms with Z3 behind the prover.
  - `condition-solver/mutants/membership/mem-open-trigger-narrowed.velle`: 1265 ms, against 1300 ms with Z3 behind the prover.
  - `examples/pharmacy/pharmacy.velle`: 1258 ms, against 1295 ms with Z3 behind the prover.
  - `condition-solver/mutants/pharmacy/ph-reorder-write-minus-one.velle`: 1256 ms, against 1281 ms with Z3 behind the prover.

## Specs whose verdict changes

A spec compiles when the validator reports no error. Advisories and notices do not stop a spec compiling.

- `compiler/src/test/resources/diagnostics/V26-nightly-delete-forbidden.velle`: refused with Z3 behind the prover, compiles with the prover alone.

## Differences by check

A diagnostic that only one run gives is paired with a diagnostic of the same check that only the other run gives in the same spec, when there is one.
A message that says "cannot prove" is one where the run settled the question neither way.

| Check | What differs | Diagnostics |
|---|---|---|
| A11 | only Z3 behind the prover gives the diagnostic | 2 |
| N1 | only the prover alone gives the diagnostic | 1 |
| V10 | both settle the question, and the wording differs | 2 |
| V26 | only Z3 behind the prover gives the diagnostic | 1 |
| V41 | only the prover alone gives the diagnostic | 6 |

## Differences by spec

### `compiler/src/test/resources/diagnostics/V10-nightly-assignment-forbidden.velle`

- V10, both settle the question, and the wording differs:
  - With Z3 behind the prover, error: [V10] rule 'CloseDormant' assigns 'Account.closed' on the schedule Nightly, which no request sets off, and the 'never' (Account where closed and (balance > 0)) forbids that for a DormantAccount where balance > 0, and these steps from an empty system lead to such a firing: (1) an Account request with owner "text 1", balance 1, dormant true, and closed false; (2) the schedule Nightly ticks. No request is there to be turned away, so the firing would be refused at every tick. Say what happens to such a record: condition 'CloseDormant' so that the rule leaves the record alone, or add a constraint under which the record cannot exist (Reference §21)
  - With the prover alone, error: [V10] rule 'CloseDormant' assigns 'Account.closed' on the schedule Nightly, which no request sets off, and the 'never' (Account where closed and (balance > 0)) forbids that for a record the rule applies to, and these steps from an empty system lead to such a firing: (1) an Account request with owner "text 1", balance 1, dormant true, and closed false; (2) the schedule Nightly ticks. The constraint reads 'Account.balance', and the condition of 'CloseDormant' says nothing about that field. No request is there to be turned away, so the firing would be refused at every tick. Say what happens to such a record: condition 'CloseDormant' so that the rule leaves the record alone, or add a constraint under which the record cannot exist (Reference §21)

### `compiler/src/test/resources/diagnostics/V10-nightly-assignment-reads-another-shape.velle`

- V10, both settle the question, and the wording differs:
  - With Z3 behind the prover, error: [V10] rule 'SuspendLate' assigns 'Customer.suspended' on the schedule Nightly, which no request sets off, and the 'never' (Order where open and customer.suspended) forbids that for a Customer where (not suspended) and (exists (invoices where overdue)), and an Order where open with customer the Customer above, and these steps from an empty system lead to such a firing: (1) a Customer request with name "text 1" and suspended false; (2) an Invoice request with overdue true and customer the Customer from step 1; (3) an Order request with open true and customer the Customer from step 1; (4) the schedule Nightly ticks. No request is there to be turned away, so the firing would be refused at every tick. Say what happens to such a record: condition 'SuspendLate' so that the rule leaves the record alone, or add a constraint under which the record cannot exist (Reference §21)
  - With the prover alone, error: [V10] rule 'SuspendLate' assigns 'Customer.suspended' on the schedule Nightly, which no request sets off, and the 'never' (Order where open and customer.suspended) forbids that for a record the rule applies to, and these steps from an empty system lead to such a firing: (1) a Customer request with name "text 1" and suspended false; (2) an Invoice request with overdue true and customer the Customer from step 1; (3) an Order request with open true and customer the Customer from step 1; (4) the schedule Nightly ticks. The constraint reads 'Order.open' and 'Order.customer', and the condition of 'SuspendLate' says nothing about those fields. No request is there to be turned away, so the firing would be refused at every tick. Say what happens to such a record: condition 'SuspendLate' so that the rule leaves the record alone, or add a constraint under which the record cannot exist (Reference §21)

### `compiler/src/test/resources/diagnostics/V26-nightly-delete-forbidden.velle`

- V26, only Z3 behind the prover gives the diagnostic:
  - With Z3 behind the prover, error: [V26] rule 'DropDisputed' deletes a 'Payment' ('delete this') on the schedule Nightly, which no request sets off, and the 'never' (Order where shipped and (not (exists Payment for this))) forbids that for a record the rule applies to: a Payment with order the Order below, and an Order. The constraint reads 'Order.shipped' and 'Payment.order', and the condition of 'DropDisputed' says nothing about those fields. No request is there to be turned away, so the firing would be refused at every tick. Say what happens to such a record: condition 'DropDisputed' so that the rule leaves the record alone, or add a constraint under which the record cannot exist (Reference §21)
- N1, only the prover alone gives the diagnostic:
  - With the prover alone, notice: [N1] rule 'DropDisputed' deletes a 'Payment' ('delete this') on the schedule Nightly, which no request sets off, and the compiler could not tell whether the 'never' (Order where shipped and (not (exists Payment for this))) forbids that for a record the rule applies to, because the question takes more work than the compiler allows itself. A firing the constraint forbids would be refused at every tick, with no request to turn away (Reference §21)

### `condition-solver/examples/permit-quota-boundary.velle`

- V41, only the prover alone gives the diagnostic:
  - With the prover alone, notice: [V41] the compiler could not tell whether rule 'Suspend' and the 'never' (Entry where permit.suspended) can both take effect, because the question takes more work than the compiler allows itself
- V41, only the prover alone gives the diagnostic:
  - With the prover alone, notice: [V41] the compiler could not tell whether rule 'Reinstate' and the 'never' (Entry where permit.suspended) can both take effect, because the question takes more work than the compiler allows itself

### `condition-solver/mutants/membership/mem-open-flag-created-twice.velle`

- V41, only the prover alone gives the diagnostic:
  - With the prover alone, notice: [V41] the compiler could not tell whether rule 'OpenDelinquencyEpisode' and the 'never' (Member where count(OpenDelinquencyFlag where member == this) > 1) can both take effect, because the question takes more work than the compiler allows itself

### `working-docs/examples/survey/03-assigned-field-workaround.velle`

- V41, only the prover alone gives the diagnostic:
  - With the prover alone, notice: [V41] the compiler could not tell whether rule 'ApplyRelabel' and the 'never' (Submission where (parentLabel is some) and (parent is none)) can both take effect, because the question takes more work than the compiler allows itself

### `working-docs/examples/survey/43-advisory-names-oq-tag-accepted.velle`

- V41, only the prover alone gives the diagnostic:
  - With the prover alone, notice: [V41] the compiler could not tell whether rule 'ResolveFlag' and the 'never' (Member where count(OpenFlag where member == this) > 1) can both take effect, because the question takes more work than the compiler allows itself

### `working-docs/examples/survey/73-after-handling-count-over-tool-workaround.velle`

- V41, only the prover alone gives the diagnostic:
  - With the prover alone, notice: [V41] the compiler could not tell whether rule 'TakeBackTool' and the 'never' (Tool where count(loans where returnedOn is none) > 1) can both take effect, because the question takes more work than the compiler allows itself

### `working-docs/examples/survey/73-after-handling-on-request-accepted.velle`

- A11, only Z3 behind the prover gives the diagnostic:
  - With Z3 behind the prover, advisory: [A11] the 'never' (Withdraw where account.balance < 0) is read when a Withdraw arrives, before rule 'ApplyWithdrawal' assigns 'Account.balance'. The sentence turns away a Withdraw that finds the Account in that state, and does not stop a Withdraw that leaves the Account in that state. If the sentence is about the Account once the Withdraw is handled, write the sentence over 'Account' (Reference §21)

### `working-docs/examples/survey/73-after-handling-refusal-turns-nothing-away-accepted.velle`

- A11, only Z3 behind the prover gives the diagnostic:
  - With Z3 behind the prover, advisory: [A11] the 'never' (FillPrescription where prescription.remaining < 0) is read when a FillPrescription arrives, before rule 'RecordFill' assigns 'Prescription.remaining'. The sentence turns away a FillPrescription that finds the Prescription in that state, and does not stop a FillPrescription that leaves the Prescription in that state. If the sentence is about the Prescription once the FillPrescription is handled, write the sentence over 'Prescription' (Reference §21)

