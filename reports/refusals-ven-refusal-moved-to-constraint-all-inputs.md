# Refusals: ven-refusal-moved-to-constraint

A constraint on stored records is a `never` or a `requires` over a kept shape, and the constraint must hold in the settled state at the end of a transaction. A required reference that points at a record also holds that record in place. A rule can write a state that a constraint refuses, and Velle then rolls the whole transaction back, including the act that started the transaction, and keeps no record of the refusal. A constraint over a transient act is different: Velle checks the constraint once, when the act arrives, so no rule can break the constraint. For each rule and each constraint that the rule moves, the tableau asked two questions, starting from a state that the rule can read with the trigger of the rule holding. The first question is whether the state that the rule writes can meet the forbidden configuration. When the answer is yes, the second question is whether the rule can also write a state outside the forbidden configuration. A spec is invalid only when the spec contradicts itself whatever the input, so only a rule for which the second answer is no is an error: every firing of the rule leaves a state that the constraint refuses, and the rule can never succeed. When the second answer is yes, some input is refused when the transaction ends instead of at the door, and the report sorts those inputs by what the author probably expected. The report lists two kinds by default, because the author may not have seen them coming. In the first kind, a refusal of the act checks a value that the constraint also reads, and some inputs pass that refusal and are still refused at the end. In the second kind, no refusal reads the value, although the constraint depends only on fields of the act and on literals, so the door could decide the answer from the input alone. Every other input that is refused at the end depends on the books, for example on a key, a count, a held reference, or a field of another record. Such a refusal cannot move to the door, and a spec often means it. The report counts those inputs and lists them only when the command runs with `--all-inputs`. None of these cases is an error.

## Summary

| answer | questions |
|---|---|
| error | 0 |
| inputs refused at transaction end: door refusal with a gap | 0 |
| inputs refused at transaction end: value check that the door could make | 1 |
| inputs refused at transaction end: depend on the books | 1 |
| rule can never fire | 0 |
| could not tell | 0 |
| safe | 0 |
| writes against undeletable and frozen: error | 0 |
| writes against undeletable and frozen: could not tell | 0 |
| writes against undeletable and frozen: safe | 0 |
| required fields given an empty selection: error | 0 |
| required fields given an empty selection: the act can come back refused | 0 |
| required fields given an empty selection: could not tell | 0 |
| required fields given an empty selection: safe | 0 |

The tableau took 122 ms. The witness searches added 821 ms (at most 12 steps and 10 seconds for each search).

The witness rule: an error or a scheduled error stays an error only when a sequence of transactions from empty books, run by the concrete run, reaches a state from which the finding ends forbidden. The sequence is the witness, and the sections below show the witness as the proof. A finding without a witness becomes "could not tell", with the reason that stopped the search. No finding of this spec was turned into "could not tell" in this way.

## Errors

None.

## Scheduled rules: a firing can end in a forbidden state

None.

## Inputs that the door check leaves to the end of the transaction: a refusal with a gap

None.

## Inputs that the door check leaves to the end of the transaction: a value check that the door could make

For each case below, no refusal of the act reads the values that the refused configuration reads, and the refused configuration depends only on fields of the act and on literals. The door could decide the answer from the input alone, so the input travels through the rules and is refused when the transaction ends. The author may want a refusal at the door, which gives a clean answer instead of a rollback. These cases are not errors.

- **RecordProduct**, through the creation of a Product record from { vendor: vendor, name: name, price: price, cost: cost }, against 2: never (Product where price < cost).
  An input that sets off the rule and leaves a state that the constraint refuses is refused when the transaction ends, by the constraint. Some other firing of the rule succeeds.

  The refused inputs are the inputs for which all of the following hold: the rule is set off, and the state after the write is refused. No refusal of the act reads these values.

  ```
  this.price < this.cost
  ```

  An example of such an input (the state before the write, with the act and the records that the rule reads):

  ```
  #0 ListProduct (this): name="text 1", price=0, cost=1, actor=#2, vendor=#1
  #1 Vendor (this.vendor): name="text 2"
  #2 Staff (this.actor): name="text 3", email="text 4", identityId="text 5", role="admin"
  ```

  Checked by the evaluator: the example meets every constraint and every proven bound that the question used as a fact, and the trigger of the rule, and after the writes of the rule are applied, the refused state holds, and the example meets the condition printed above.

  Confirmed by the concrete run: the transaction settles with the constraint broken.

  An example of an input that sets off the rule and is not refused at the end (the state before the write, with the act and the records that the rule reads):

  ```
  #0 ListProduct (this): name="text 1", price=0, cost=0, actor=#2, vendor=#1
  #1 Vendor (this.vendor): name="text 2"
  #2 Staff (this.actor): name="text 3", email="text 4", identityId="text 5", role="admin"
  ```

  Checked by the evaluator: the example meets every constraint and every proven bound that the question used as a fact, and the trigger of the rule, and after the writes of the rule are applied, the state is not refused.

  Confirmed by the concrete run: the transaction settles without breaking the constraint anew.

  The refused inputs, in the terms of the spec: the rule is refused exactly when one of these holds (`this` is the record that starts the rule, and the books meet every constraint):

  - refused when this.price is below this.cost

  Reachable from empty books: a sequence of 3 transactions, each run by the concrete run, ends with an input that the constraint refuses at the end (10 ms):

  ```
  1. seed Staff #0 {name="text 3", email="text 4", identityId="text 5", role="admin"} (the seed breaks no constraint)
  2. seed Vendor #1 {name="text 2"} (the seed breaks no constraint)
  3. act ListProduct #2 {name="text 1", price=0, cost=1, actor=#0, vendor=#1}
  The last step settles with the constraint broken:
    2: never (Product where price < cost): broken by #3
  ```

## Inputs refused when the transaction ends because of the books

Each input described below is refused when the transaction ends, by the named constraint, instead of at the door. The refusal depends on the books (a key, a count, a held reference, a field of another record, or the clock), so the door cannot decide the answer from the input alone. Other inputs that set off the same rule succeed, unless the text says that the tableau could not tell. These cases are not errors.

- **ApplyPrice**, through the assignment product.price = price, against 2: never (Product where price < cost).
  An input that sets off the rule and leaves a state that the constraint refuses is refused when the transaction ends, by the constraint. Some other firing of the rule succeeds.

  An example of such an input (the state before the write, with the act and the records that the rule reads):

  ```
  #0 ChangePrice (this): price=-1, actor=#2, product=#1
  #1 Product (this.product): name="text 1", price=0, cost=0, vendor=#4
  #2 Staff (this.actor): name="text 2", email="text 3", identityId="text 4", role="staff"
  #3 VendorAssignment (a VendorAssignment of this.actor): staff=#2, vendor=#4
  #4 Vendor (a VendorAssignment of this.actor.vendor): name="text 5"
  ```

  Checked by the evaluator: the example meets every constraint and every proven bound that the question used as a fact, and the trigger of the rule, and after the writes of the rule are applied, the refused state holds.

  Confirmed by the concrete run: the transaction settles with the constraint broken.

  An example of an input that sets off the rule and is not refused at the end (the state before the write, with the act and the records that the rule reads):

  ```
  #0 ChangePrice (this): price=0, actor=#2, product=#1
  #1 Product (this.product): name="text 1", price=0, cost=0, vendor=#4
  #2 Staff (this.actor): name="text 2", email="text 3", identityId="text 4", role="staff"
  #3 VendorAssignment (a VendorAssignment of this.actor): staff=#2, vendor=#4
  #4 Vendor (a VendorAssignment of this.actor.vendor): name="text 5"
  ```

  Checked by the evaluator: the example meets every constraint and every proven bound that the question used as a fact, and the trigger of the rule, and after the writes of the rule are applied, the state is not refused.

  Confirmed by the concrete run: the transaction settles without breaking the constraint anew.

  The refused inputs, in the terms of the spec: the rule is refused exactly when one of these holds (`this` is the record that starts the rule, and the books meet every constraint):

  - refused when this.price is below this.product.cost

  Reachable from empty books: a sequence of 5 transactions, each run by the concrete run, ends with an input that the constraint refuses at the end (810 ms):

  ```
  1. seed Vendor #0 {name="text 5"} (the seed breaks no constraint)
  2. seed Staff #1 {name="text 2", email="text 3", identityId="text 4", role="admin"} (the seed breaks no constraint)
  3. act AssignVendor #2 {actor=#1, staff=#1, vendor=#0} (RecordAssignment for #2)
  4. act ListProduct #4 {name="staff", price=0, cost=0, actor=#1, vendor=#0} (RecordProduct for #4, FlagThinMargin for #5)
  5. act ChangePrice #7 {price=-1, actor=#1, product=#5}
  The last step settles with the constraint broken:
    2: never (Product where price < cost): broken by #5
  ```

## Could not tell

None.

## Rules that can never fire

None.

## Writes that an undeletable or frozen refinement forbids

A refinement can declare `undeletable`, which forbids every rule to delete a record while the record is a member, and `frozen`, which forbids every rule to write the named fields (or every stored field, for a bare `frozen`) of a record that was a member before the commit. These gates limit what the rules may do. They do not describe a state that an act is refused into, so the test is strict: one firing of a rule that meets a member is an error, even when other firings of the rule write harmlessly. Only a firing that can happen counts. Membership is judged in the state that the firing reads, so the question for the tableau is whether the trigger of the rule can hold together with membership in the refinement. When the tableau says no, the write is safe. Otherwise the finding is a suspected error, and it is an error only when the witness search finds a sequence of transactions from empty books that reaches a state in which the rule fires on a member.

This spec has no write that a gate could forbid.

## Required fields that a selection may leave empty

A rule may fill a required field with a selection (`first(...)`, `latest(...)`, `(Shape for expr)`, or a key filter), by a `from` block, by an assignment, or through the `initially` of the field. When the selection matches nothing, the value is absent, and a required field cannot hold an absence, so the firing fails (Reference section 14). A firing inside the transaction of an act undoes the commit, and the act comes back refused. A firing `after commit` starts a transaction of its own: that transaction is undone, the commit of the act is kept, and the result of the act reports the failure. A firing on a schedule fails again at the next tick. The selection is read in the state before the commit of the firing, so the question for the tableau is whether the trigger of the rule can hold together with an empty selection in that state, with the constraints and the facts proven from the rules assumed. A rule that names a schedule (with or without `after commit`) gets the strict test, and so does a rule that fires inside a transaction that such a rule started: one reachable failing firing is an error, because the whole transaction is undone and the start fails again at its next try. Any other rule, including a rule with only `after commit`, is an error only when every firing fails; otherwise the answer is neutral, "the act can come back refused". An error needs a witness: a sequence of transactions from empty books that reaches a failing firing. Without a witness the answer is "could not tell".

This spec has no required field that a rule fills with a selection.

## Safe

None.

## Bounds proven from the rules

None.

## Facts proven from the rules

None. No answer was left that a fact about the books could change.

## Advisory: constraints that the rules already guarantee

None.

## Advisory: refusals that duplicate a constraint

None.

## Advisory: what a constraint allows

None.

## Advisory: a rule that can create a second record for the same member

None.

## Advisory: a refusal on one act that another path to the same state lacks

None.

## Advisories that the tableau could not decide

None.

## Constraints that the tableau cannot read

None.
