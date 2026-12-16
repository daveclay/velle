# Refusals: subscription-autotopup

A constraint is a `never` or a `requires` over a kept shape, and the constraint must hold in the settled state at the end of a transaction. A required reference that points at a record also holds that record in place. A rule can write a state that a constraint refuses, and Velle then rolls the whole transaction back, including the act that started the transaction, and keeps no record of the refusal. A prohibition over a transient act is different: Velle checks the prohibition once, when the act arrives, so no rule can break the prohibition. For each rule and each constraint that the rule moves, the tableau asked two questions, starting from a state that the rule can read with the trigger of the rule holding. The first question is whether the state that the rule writes can meet the forbidden configuration. When the answer is yes, the second question is whether the rule can also write a state outside the forbidden configuration. A spec is invalid only when the spec contradicts itself whatever the input, so only a rule for which the second answer is no is an error: every firing of the rule leaves a state that the constraint refuses, and the rule can never succeed. When the second answer is yes, some input is refused when the transaction ends instead of at the door, and the report sorts those inputs by what the author probably expected. The report lists two kinds by default, because the author may not have seen them coming. In the first kind, a refusal of the act checks a value that the constraint also reads, and some inputs pass that refusal and are still refused at the end. In the second kind, no refusal reads the value, although the constraint depends only on fields of the act and on literals, so the door could decide the answer from the input alone. Every other input that is refused at the end depends on the books, for example on a key, a count, a held reference, or a field of another record. Such a refusal cannot move to the door, and a spec often means it. The report counts those inputs and lists them only when the command runs with `--all-inputs`. None of these cases is an error.

## Summary

| answer | questions |
|---|---|
| error | 0 |
| inputs refused at transaction end: door refusal with a gap | 0 |
| inputs refused at transaction end: value check that the door could make | 0 |
| inputs refused at transaction end: depend on the books | 1 |
| error: a scheduled firing can end in a forbidden state | 1 |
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

The tableau took 5 ms. The witness searches added 1 ms (at most 12 steps and 10 seconds for each search).

The witness rule: an error or a scheduled error stays an error only when a sequence of transactions from empty books, run by the concrete run, reaches a state from which the finding ends forbidden. The sequence is the witness, and the sections below show the witness as the proof. A finding without a witness becomes "could not tell", with the reason that stopped the search. No finding of this spec was turned into "could not tell" in this way.

## Errors

None.

## Scheduled rules: a firing can end in a forbidden state

A rule that names a schedule is fired by a tick with nobody waiting for the answer, and a refused firing comes back at every tick until someone fixes the record or the spec. So the report holds such a rule to the strict test: the rule is an error as soon as one firing can end the transaction in a state that a constraint forbids. The transaction of a tick is the firing of the rule for a record that meets the condition of the rule on settled books (every constraint holds), plus every consequence that fires on commit, depth first, until nothing fires. Only the settled end state counts. Each case below has an example from the tableau and a concrete run of the whole transaction on that example, made without the tableau. The books of an example meet the shapes and the prohibitions and nothing more, so an example may hold a state that no act and no rule can produce.

- **Renew**, through the assignment account.balance = account.balance - price; the assignment this.paidThrough = today + 30 days, and the consequence TopUp, against 1: never (Account where (balance + creditLimit) < 0).
  The rule names a schedule, so a tick fires the rule with nobody waiting for the answer. A firing for a record that meets the condition of the rule on settled books can end the transaction of the tick in a state that the constraint refuses. The path that does so: Renew fires for the record that the rule is about; TopUp fires for the record this.account. The rules that the tree followed are TopUp.

  An example of the books and of the record that the tick fires the rule for (record #0 is the record):

  ```
  #0 Subscription (this): price=1, paidThrough=1970-01-01, account=#1
  #1 Account (this.account): owner="text 1", balance=0, creditLimit=0, autoTopUp=true, topUpAmount=0
  today = 1970-01-01
  now = 1970-01-01T12:00
  ```

  The concrete run of the whole transaction on this example:

  ```
  settled
  firings:
    Renew for #0 (Subscription)
      TopUp for #1 (Account)
  settled state:
    #0 Subscription (this): price=1, paidThrough=1970-01-31, account=#1
    #1 Account (this.account): owner="text 1", balance=-1, creditLimit=0, autoTopUp=true, topUpAmount=0
    today = 1970-01-01
    now = 1970-01-01T12:00
  broken constraints:
    1: never (Account where (balance + creditLimit) < 0): broken by #1
  ```

  Confirmed by the concrete run: the transaction settles with the constraint broken.

  Witness: a sequence of 3 transactions from empty books, each run by the concrete run, reaches a state from which this firing ends forbidden (1 ms):

  ```
  1. act Account #0 {owner="text 1", balance=0, creditLimit=0, autoTopUp=true, topUpAmount=0} (no rule fires)
  2. act Subscription #1 {price=1, paidThrough=1970-01-01, account=#0} (no rule fires)
  3. move the clock to 1970-01-01, then tick Nightly: the firing of Renew for #1
  The last step settles with the constraint broken:
    1: never (Account where (balance + creditLimit) < 0): broken by #0
  ```

## Inputs that the door check leaves to the end of the transaction: a refusal with a gap

None.

## Inputs that the door check leaves to the end of the transaction: a value check that the door could make

None.

## Inputs refused when the transaction ends because of the books

1 case is not listed, because the refusal depends on the books and the door cannot decide the answer from the input alone. Run the command with `--all-inputs` to list the case.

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

None.

## Bounds proven from the rules

Each bound below holds for every record of the shape in every state that the acts and the rules can produce, between the commits of a transaction too, although no prohibition states the bound. The proof is by induction: every way that a record of the shape comes to exist gives the field a value within the bound, and every write to the field keeps the bound when the old value meets the bound. A write that keeps the bound is asked with the trigger of the rule and the state that the rule reads. The questions above use each bound as a fact about the records involved, in the same way as a prohibition, and an example of the report meets every bound that the question used. A bound that is proven late may rest on a bound that is proven earlier.

- **Account.creditLimit >= 0**
  - Creator: the act Account: the prohibitions about Account give creditLimit >= 0.
  - Writer: no rule writes Account.creditLimit.

- **Account.topUpAmount >= 0**
  - Creator: the act Account: the prohibitions about Account give topUpAmount >= 0.
  - Writer: no rule writes Account.topUpAmount.

- **Subscription.price > 0**
  - Creator: the act Subscription: the prohibitions about Subscription give price > 0.
  - Writer: no rule writes Subscription.price.

Fields that start at a constant, where the bound at the constant was tried and not proven (5 candidates in all were not proven):

- Account.balance >= 0: the act Account can carry any value that the prohibitions about Account allow, and no prohibition states Account.balance >= 0.
- Account.balance <= 0: the act Account can carry any value that the prohibitions about Account allow, and no prohibition states Account.balance <= 0.
- Account.creditLimit <= 0: the act Account can carry any value that the prohibitions about Account allow, and no prohibition states Account.creditLimit <= 0.
- Account.topUpAmount <= 0: the act Account can carry any value that the prohibitions about Account allow, and no prohibition states Account.topUpAmount <= 0.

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
