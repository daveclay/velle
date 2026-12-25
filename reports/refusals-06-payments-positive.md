# Refusals: 06-payments-positive

A constraint on stored records is a `never` or a `requires` over a kept shape, and the constraint must hold in the settled state at the end of a transaction. A required reference that points at a record also holds that record in place. A rule can write a state that a constraint refuses, and Velle then rolls the whole transaction back, including the act that started the transaction, and keeps no record of the refusal. A constraint over a transient act is different: Velle checks the constraint once, when the act arrives, so no rule can break the constraint. For each rule and each constraint that the rule moves, the tableau asked two questions, starting from a state that the rule can read with the trigger of the rule holding. The first question is whether the state that the rule writes can meet the forbidden configuration. When the answer is yes, the second question is whether the rule can also write a state outside the forbidden configuration. A spec is invalid only when the spec contradicts itself whatever the input, so only a rule for which the second answer is no is an error: every firing of the rule leaves a state that the constraint refuses, and the rule can never succeed. When the second answer is yes, some input is refused when the transaction ends instead of at the door, and the report sorts those inputs by what the author probably expected. The report lists two kinds by default, because the author may not have seen them coming. In the first kind, a refusal of the act checks a value that the constraint also reads, and some inputs pass that refusal and are still refused at the end. In the second kind, no refusal reads the value, although the constraint depends only on fields of the act and on literals, so the door could decide the answer from the input alone. Every other input that is refused at the end depends on the books, for example on a key, a count, a held reference, or a field of another record. Such a refusal cannot move to the door, and a spec often means it. The report counts those inputs and lists them only when the command runs with `--all-inputs`. None of these cases is an error.

## Summary

| answer | questions |
|---|---|
| error | 0 |
| inputs refused at transaction end: door refusal with a gap | 0 |
| inputs refused at transaction end: value check that the door could make | 0 |
| inputs refused at transaction end: depend on the books | 0 |
| rule can never fire | 0 |
| could not tell | 0 |
| safe | 1 |
| writes against undeletable and frozen: error | 0 |
| writes against undeletable and frozen: could not tell | 0 |
| writes against undeletable and frozen: safe | 1 |
| required fields given an empty selection: error | 0 |
| required fields given an empty selection: the act can come back refused | 0 |
| required fields given an empty selection: could not tell | 0 |
| required fields given an empty selection: safe | 0 |

The tableau took 12 ms. The witness searches added 19 ms (at most 12 steps and 10 seconds for each search).

The witness rule: an error or a scheduled error stays an error only when a sequence of transactions from empty books, run by the concrete run, reaches a state from which the finding ends forbidden. The sequence is the witness, and the sections below show the witness as the proof. A finding without a witness becomes "could not tell", with the reason that stopped the search. No finding of this spec was turned into "could not tell" in this way.

## Errors

None.

## Scheduled rules: a firing can end in a forbidden state

None.

## Inputs that the door check leaves to the end of the transaction: a refusal with a gap

None.

## Inputs that the door check leaves to the end of the transaction: a value check that the door could make

None.

## Inputs refused when the transaction ends because of the books

None.

## Could not tell

None.

## Rules that can never fire

None.

## Writes that an undeletable or frozen refinement forbids

A refinement can declare `undeletable`, which forbids every rule to delete a record while the record is a member, and `frozen`, which forbids every rule to write the named fields (or every stored field, for a bare `frozen`) of a record that was a member before the commit. These gates limit what the rules may do. They do not describe a state that an act is refused into, so the test is strict: one firing of a rule that meets a member is an error, even when other firings of the rule write harmlessly. Only a firing that can happen counts. Membership is judged in the state that the firing reads, so the question for the tableau is whether the trigger of the rule can hold together with membership in the refinement. When the tableau says no, the write is safe. Otherwise the finding is a suspected error, and it is an error only when the witness search finds a sequence of transactions from empty books that reaches a state in which the rule fires on a member.

1 of 1 pair of a write and a gate is safe.

| rule | write | refinement | gate | why safe |
|---|---|---|---|---|
| ApplyDueChange | the assignment invoice.due | IssuedInvoice | frozen | The trigger of the rule cannot hold together with membership in IssuedInvoice, in the state that the firing reads. this.invoice must be an IssuedInvoice (from part 2), and must not be one (from part 1, through the definition of ApplicableDueChange). |

## Required fields that a selection may leave empty

A rule may fill a required field with a selection (`first(...)`, `latest(...)`, `(Shape for expr)`, or a key filter), by a `from` block, by an assignment, or through the `initially` of the field. When the selection matches nothing, the value is absent, and a required field cannot hold an absence, so the firing fails (Reference section 14). A firing inside the transaction of an act undoes the commit, and the act comes back refused. A firing `after commit` starts a transaction of its own: that transaction is undone, the commit of the act is kept, and the result of the act reports the failure. A firing on a schedule fails again at the next tick. The selection is read in the state before the commit of the firing, so the question for the tableau is whether the trigger of the rule can hold together with an empty selection in that state, with the constraints and the facts proven from the rules assumed. A rule that names a schedule (with or without `after commit`) gets the strict test, and so does a rule that fires inside a transaction that such a rule started: one reachable failing firing is an error, because the whole transaction is undone and the start fails again at its next try. Any other rule, including a rule with only `after commit`, is an error only when every firing fails; otherwise the answer is neutral, "the act can come back refused". An error needs a witness: a sequence of transactions from empty books that reaches a failing firing. Without a witness the answer is "could not tell".

This spec has no required field that a rule fills with a selection.

## Safe

For each pair below, the tableau showed that the written state never meets the forbidden configuration, given the state that the rule reads.

| rule | constraint | write | state read |
|---|---|---|---|
| RecordPayment | 3: never (Payment where amount <= 0) | the creation of a Payment record from { invoice: invoice, amount: amount } | all |

## Bounds proven from the rules

Each bound below holds for every record of the shape in every state that the acts and the rules can produce, between the commits of a transaction too, although no constraint states the bound. The proof is by induction: every way that a record of the shape comes to exist gives the field a value within the bound, and every write to the field keeps the bound when the old value meets the bound. A write that keeps the bound is asked with the trigger of the rule and the state that the rule reads. The questions above use each bound as a fact about the records involved, in the same way as a constraint, and an example of the report meets every bound that the question used. A bound that is proven late may rest on a bound that is proven earlier.

- **Customer.largestPayment >= 0**
  - Creator: rule AdmitCustomer creates Customer with the starting value 0, which never breaks the bound.
  - Writer: rule TrackLargestPayment assigns invoice.customer.largestPayment = max(invoice.customer.largestPayment, amount), which keeps the bound when the old value meets the bound (using the constraint 3: never (Payment where amount <= 0)).

- **LineItem.quantity > 0**
  - Creator: the act LineItem: the constraints about LineItem give quantity > 0.
  - Writer: no rule writes LineItem.quantity.

- **Payment.amount > 0**
  - Creator: rule RecordPayment creates Payment with amount = amount, which never breaks the bound (using the constraint 2: never (SubmitPayment where amount <= 0)).
  - Writer: no rule writes Payment.amount.

Fields that start at a constant, where the bound at the constant was tried and not proven (3 candidates in all were not proven):

- Customer.largestPayment <= 0: the rule TrackLargestPayment assigns invoice.customer.largestPayment = max(invoice.customer.largestPayment, amount), which can break the bound.

## Facts proven from the rules

None. No answer was left that a fact about the books could change.

## Advisory: constraints that the rules already guarantee

Each constraint below holds in every settled state because of the rules alone. Every rule that creates a record of the constrained shape gives the new record values outside the forbidden configuration, and every other write that can move the constraint keeps the record outside the forbidden configuration. The proof never used the constraint itself as a fact about the state after a write. A redundant constraint is not an error. The constraint still keeps the promise if a later change to the rules breaks the guarantee, and the constraint tells a reader of the spec what the author intends. The proof may rest on a refusal at the door, as on every other constraint that holds before the write, so a constraint and the refusal that the constraint rests on should not both be removed.

- **3: never (Payment where amount <= 0)**
  Records are created by RecordPayment.
  - RecordPayment, through the creation of a Payment record from { invoice: invoice, amount: amount }: The written state never meets the forbidden configuration.

## Advisory: refusals that duplicate a constraint

Each refusal below turns away only acts that would end in a refused state anyway. For each act that breaks the refusal, the named rule runs when the act arrives, the rule writes a state that the named constraint refuses, and no rule repairs the state, so the transaction would roll back. Keeping the refusal can still be good style, because a refusal at the door gives a clean answer instead of a rollback. The refusal may be the very guard that a guaranteed constraint above rests on, so the refusal and that constraint should not both be removed.

- **2: never (SubmitPayment where amount <= 0)** over the act SubmitPayment: the rule RecordPayment, through the creation of a Payment record from { invoice: invoice, amount: amount }, breaks the constraint 3: never (Payment where amount <= 0).

## Advisory: what a constraint allows

None.

## Advisory: a rule that can create a second record for the same member

A rule that reacts to a record entering a shape, and creates a record that links back to the member with `this`, runs again when the member leaves the shape and enters the shape again. Each advisory below rests on a witness: a sequence of transactions from empty books, run by the independent evaluator, in which the rule fires for a member that already has such a record and creates another. The advisory is not an error. Some specs want one record for each time that the member enters the shape.

- **Advisory: SendReceipt can create a second Receipt for the same Invoice. An Invoice can leave PaidInvoice and enter PaidInvoice again, and the trigger does not check for an existing Receipt.**
  - 1. act SignUp #0 {name="paid", email="paid"} (AdmitCustomer for #0)
  - 2. act BillCustomer #2 {due=2024-07-26, customer=#1} (OpenInvoice for #2, SendReceipt for #3)
  - 3. act LineItem #5 {description="paid", price=1, quantity=1, invoice=#3} (no rule fires)
  - 4. act SubmitPayment #6 {amount=1, invoice=#3}
  If one Receipt per Invoice is intended, add `not exists Receipt for this` to the trigger, or state a constraint.

## Advisory: a refusal on one act that another path to the same state lacks

None.

## Advisories that the tableau could not decide

None.

## Constraints that the tableau cannot read

None.
