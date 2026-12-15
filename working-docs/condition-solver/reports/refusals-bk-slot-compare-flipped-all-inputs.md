# Refusals: bk-slot-compare-flipped

A constraint is a `never` or a `requires` over a kept shape, and the constraint must hold in the settled state at the end of a transaction. A required reference that points at a record also holds that record in place. A rule can write a state that a constraint refuses, and Velle then rolls the whole transaction back, including the act that started the transaction, and keeps no record of the refusal. A prohibition over a transient act is different: Velle checks the prohibition once, when the act arrives, so no rule can break the prohibition. For each rule and each constraint that the rule moves, the tableau asked two questions, starting from a state that the rule can read with the trigger of the rule holding. The first question is whether the state that the rule writes can meet the forbidden configuration. When the answer is yes, the second question is whether the rule can also write a state outside the forbidden configuration. A spec is invalid only when the spec contradicts itself whatever the input, so only a rule for which the second answer is no is an error: every firing of the rule leaves a state that the constraint refuses, and the rule can never succeed. When the second answer is yes, some input is refused when the transaction ends instead of at the door, and the report sorts those inputs by what the author probably expected. The report lists two kinds by default, because the author may not have seen them coming. In the first kind, a refusal of the act checks a value that the constraint also reads, and some inputs pass that refusal and are still refused at the end. In the second kind, no refusal reads the value, although the constraint depends only on fields of the act and on literals, so the door could decide the answer from the input alone. Every other input that is refused at the end depends on the books, for example on a key, a count, a held reference, or a field of another record. Such a refusal cannot move to the door, and a spec often means it. The report counts those inputs and lists them only when the command runs with `--all-inputs`. None of these cases is an error.

## Summary

| answer | questions |
|---|---|
| error | 0 |
| inputs refused at transaction end: door refusal with a gap | 0 |
| inputs refused at transaction end: value check that the door could make | 0 |
| inputs refused at transaction end: depend on the books | 2 |
| rule can never fire | 0 |
| could not tell | 0 |
| safe | 1 |
| writes against undeletable and frozen: error | 0 |
| writes against undeletable and frozen: could not tell | 0 |
| writes against undeletable and frozen: safe | 0 |
| required fields given an empty selection: error | 0 |
| required fields given an empty selection: the act can come back refused | 0 |
| required fields given an empty selection: could not tell | 0 |
| required fields given an empty selection: safe | 0 |

The tableau took 165 ms. The witness searches added 21 ms (at most 12 steps and 10 seconds for each search).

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

Each input described below is refused when the transaction ends, by the named constraint, instead of at the door. The refusal depends on the books (a key, a count, a held reference, a field of another record, or the clock), so the door cannot decide the answer from the input alone. Other inputs that set off the same rule succeed, unless the text says that the tableau could not tell. These cases are not errors.

- **Book**, through the creation of a Booking record from { slot: slot, bookedFor: bookedFor }, against 1: never (StandingBooking where exists (StandingBooking as other where (other.slot <= this.slot) and (not (other == this)))).
  An input that sets off the rule and leaves a state that the constraint refuses is refused when the transaction ends, by the constraint. Some other firing of the rule succeeds.

  An example of such an input (the state before the write, with the act and the records that the rule reads):

  ```
  #0 BookNow (this): slot=1970-01-01T00:00, bookedFor="text 1"
  #1 Booking (a Booking): slot=1970-01-01T00:00, bookedFor="text 2", bookedOn=2024-10-04T00:00
  ```

  Checked by the evaluator: the example meets every prohibition and every proven bound that the question used as a fact, and the trigger of the rule, and after the writes of the rule are applied, the refused state holds.

  Confirmed by the concrete run: the transaction settles with the constraint broken.

  An example of an input that sets off the rule and is not refused at the end (the state before the write, with the act and the records that the rule reads):

  ```
  #0 BookNow (this): slot=2024-10-04T00:00, bookedFor="text 1"
  ```

  Checked by the evaluator: the example meets every prohibition and every proven bound that the question used as a fact, and the trigger of the rule, and after the writes of the rule are applied, the state is not refused.

  Confirmed by the concrete run: the transaction settles without breaking the constraint anew.

  The refused inputs, in the terms of the spec: the rule is refused exactly when one of these holds (`this` is the record that starts the rule, and the books meet every prohibition):

  - refused when an existing StandingBooking has a slot at or below this.slot
  - refused when an existing StandingBooking has a slot at or above this.slot

  Reachable from empty books: a sequence of 2 transactions, each run by the concrete run, ends with an input that the constraint refuses at the end (14 ms):

  ```
  1. act BookNow #0 {slot=1970-01-01T00:00, bookedFor="text 1"} (Book for #0)
  2. act BookNow #2 {slot=1970-01-01T00:00, bookedFor="text 1"}
  The last step settles with the constraint broken:
    1: never (StandingBooking where exists (StandingBooking as other where (other.slot <= this.slot) and (not (other == this)))): broken by #1, #3
  ```
- **ApplyCancel**, through the creation of a Cancellation record from { booking: booking }, against 3: booking: one Booking unique.
  An input that sets off the rule and leaves a state that the constraint refuses is refused when the transaction ends, by the constraint. Some other firing of the rule succeeds.

  An example of such an input (the state before the write, with the act and the records that the rule reads):

  ```
  #0 Cancel (this): booking=#1
  #1 Booking (this.booking): slot=2024-10-04T00:00, bookedFor="text 1", bookedOn=2024-10-04T00:00
  #2 Cancellation (a Cancellation of this.booking): cancelledOn=2024-10-04T00:00, booking=#1
  ```

  Checked by the evaluator: the example meets every prohibition and every proven bound that the question used as a fact, and the trigger of the rule, and after the writes of the rule are applied, the refused state holds.

  Confirmed by the concrete run: the transaction settles with the constraint broken.

  An example of an input that sets off the rule and is not refused at the end (the state before the write, with the act and the records that the rule reads):

  ```
  #0 Cancel (this): booking=#1
  #1 Booking (this.booking): slot=2024-10-04T00:00, bookedFor="text 1", bookedOn=2024-10-04T00:00
  ```

  Checked by the evaluator: the example meets every prohibition and every proven bound that the question used as a fact, and the trigger of the rule, and after the writes of the rule are applied, the state is not refused.

  Confirmed by the concrete run: the transaction settles without breaking the constraint anew.

  The refused inputs, in the terms of the spec: the rule is refused exactly when one of these holds (`this` is the record that starts the rule, and the books meet every prohibition):

  - refused when an existing Cancellation has this.booking as its booking

  Reachable from empty books: a sequence of 3 transactions, each run by the concrete run, ends with an input that the constraint refuses at the end (7 ms):

  ```
  1. act BookNow #0 {slot=2024-08-25T12:00, bookedFor="a"} (Book for #0)
  2. act Cancel #2 {booking=#1} (ApplyCancel for #2)
  3. act Cancel #4 {booking=#1}
  The last step settles with the constraint broken:
    3: booking: one Booking unique: broken by #3, #5
  ```

## Could not tell

None.

## Rules that can never fire

None.

## Writes that an undeletable or frozen refinement forbids

A refinement can declare `undeletable`, which forbids every rule to delete a record while the record is a member, and `frozen`, which forbids every rule to write the named fields (or every stored field, for a bare `frozen`) of a record that was a member before the commit. These gates limit what the rules may do. They do not describe a state that an act is refused into, so the test is strict: one firing of a rule that meets a member is an error, even when other firings of the rule write harmlessly. Only a firing that can happen counts. Membership is judged in the state that the firing reads, so the question for the tableau is whether the trigger of the rule can hold together with membership in the refinement. When the tableau says no, the write is safe. Otherwise the finding is a suspected error, and it is an error only when the witness search finds a sequence of transactions from empty books that reaches a state in which the rule fires on a member.

This spec has no write that a gate could forbid.

## Required fields that a selection may leave empty

A rule may fill a required field with a selection (`first(...)`, `latest(...)`, `(Shape for expr)`, or a key filter), by a `from` block, by an assignment, or through the `initially` of the field. When the selection matches nothing, the value is absent, and a required field cannot hold an absence, so the firing fails (Reference section 14). A firing inside the transaction of an act undoes the commit, and the act comes back refused. A firing `after commit` starts a transaction of its own: that transaction is undone, the commit of the act is kept, and the result of the act reports the failure. A firing on a schedule fails again at the next tick. The selection is read in the state before the commit of the firing, so the question for the tableau is whether the trigger of the rule can hold together with an empty selection in that state, with the prohibitions and the facts proven from the rules assumed. A rule that names a schedule (with or without `after commit`) gets the strict test, and so does a rule that fires inside a transaction that such a rule started: one reachable failing firing is an error, because the whole transaction is undone and the start fails again at its next try. Any other rule, including a rule with only `after commit`, is an error only when every firing fails; otherwise the answer is neutral, "the act can come back refused". An error needs a witness: a sequence of transactions from empty books that reaches a failing firing. Without a witness the answer is "could not tell".

This spec has no required field that a rule fills with a selection.

## Safe

For each pair below, the tableau showed that the written state never meets the forbidden configuration, given the state that the rule reads.

| rule | constraint | write | state read |
|---|---|---|---|
| ApplyCancel | 1: never (StandingBooking where exists (StandingBooking as other where (other.slot <= this.slot) and (not (other == this)))) | creating Cancellation records | all |

## Bounds proven from the rules

None.

## Facts proven from the rules

A fact is a prohibition that no constraint of the spec states and that the rules keep together, such as "a delinquent member holds an open flag". The checker looked for such facts because some answers above could not be made safe, and it tried 4 candidates (42 ms). A candidate is proven by induction over transactions: empty books meet the candidate, and, when the settled books at the start of a transaction meet every real prohibition and every candidate that is left, every way that a transaction can start (an act that arrives, a tick, an `after commit` firing), with the whole tree of consequences that the start sets off, ends outside the forbidden configuration of the candidate. A transaction that ends by breaking a candidate is not rolled back, so the proof may not assume the candidates at the end. The candidates are proven together: a round drops every candidate with a start that can end forbidden, or that the tableau could not decide, and the rounds repeat until none is dropped. The answers above use each proven fact as a fact about the settled books, in the same way as a prohibition. A fact that is marked "every commit" is also kept by the single commit of every rule, so the questions about a rule that reads a state between commits use that fact too. The map and the advisories never use a fact.

No candidate was proven.

Candidates that were tried and not proven:

- never (Booking where this is StandingBooking and not (at least 1 of #1 Cancellation related to this by Cancellation.booking)): a transaction that starts with the rule Book: inputs refused at transaction end. The rule can leave a state that the constraint refuses.
- never (Booking where this is not StandingBooking and at least 1 of #1 Cancellation related to this by Cancellation.booking): a transaction that starts with the rule ApplyCancel: inputs refused at transaction end. The rule can leave a state that the constraint refuses.
- never (Booking where this is StandingBooking and not (at least 1 of #1 every Booking where (#1 is StandingBooking (which means: at most 0 of #2 Cancellation related to #1 by Cancellation.booking) and #1.slot <= this.slot and #1 != this))): a transaction that starts with the rule Book: inputs refused at transaction end. The rule can leave a state that the constraint refuses.
- never (Booking where this is not StandingBooking and at least 1 of #1 every Booking where (#1 is StandingBooking (which means: at most 0 of #2 Cancellation related to #1 by Cancellation.booking) and #1.slot <= this.slot and #1 != this)): a transaction that starts with the rule Book: inputs refused at transaction end. The rule can leave a state that the constraint refuses.

## Advisory: constraints that the rules already guarantee

None.

## Advisory: refusals that duplicate a constraint

None.

## Advisory: what a constraint allows

For each shape or refinement that a prohibition names, the tableau asked, in the state between transactions with every prohibition of the spec assumed, whether any record of the shape can exist, and whether two different records of the shape can exist at the same time. When the answer is no, the constraint that causes the answer is named, found by asking again with that constraint alone, or the smallest combination of constraints when no single constraint causes the answer. The report stays quiet when the limit is written in plain words, as in `never (S where count(S) > 1)`. A limit that the spelling of a constraint hides can be a slip, for example a comparison that should have been an equality, so the author may want to check that the limit is the one that the spec means. This is not an error, and no finding above depends on it.

- **Constraint 1 allows at most one StandingBooking at a time.**
  - 1: never (StandingBooking where exists (StandingBooking as other where (other.slot <= this.slot) and (not (other == this))))

## Advisory: a rule that can create a second record for the same member

None.

## Advisory: a refusal on one act that another path to the same state lacks

None.

## Advisories that the tableau could not decide

None.

## Constraints that the tableau cannot read

None.
