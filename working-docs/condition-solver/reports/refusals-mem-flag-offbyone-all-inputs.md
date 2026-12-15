# Refusals: mem-flag-offbyone

A constraint is a `never` or a `requires` over a kept shape, and the constraint must hold in the settled state at the end of a transaction. A required reference that points at a record also holds that record in place. A rule can write a state that a constraint refuses, and Velle then rolls the whole transaction back, including the act that started the transaction, and keeps no record of the refusal. A prohibition over a transient act is different: Velle checks the prohibition once, when the act arrives, so no rule can break the prohibition. For each rule and each constraint that the rule moves, the tableau asked two questions, starting from a state that the rule can read with the trigger of the rule holding. The first question is whether the state that the rule writes can meet the forbidden configuration. When the answer is yes, the second question is whether the rule can also write a state outside the forbidden configuration. A spec is invalid only when the spec contradicts itself whatever the input, so only a rule for which the second answer is no is an error: every firing of the rule leaves a state that the constraint refuses, and the rule can never succeed. When the second answer is yes, some input is refused when the transaction ends instead of at the door, and the report sorts those inputs by what the author probably expected. The report lists two kinds by default, because the author may not have seen them coming. In the first kind, a refusal of the act checks a value that the constraint also reads, and some inputs pass that refusal and are still refused at the end. In the second kind, no refusal reads the value, although the constraint depends only on fields of the act and on literals, so the door could decide the answer from the input alone. Every other input that is refused at the end depends on the books, for example on a key, a count, a held reference, or a field of another record. Such a refusal cannot move to the door, and a spec often means it. The report counts those inputs and lists them only when the command runs with `--all-inputs`. None of these cases is an error.

## Summary

| answer | questions |
|---|---|
| error | 0 |
| inputs refused at transaction end: door refusal with a gap | 0 |
| inputs refused at transaction end: value check that the door could make | 0 |
| inputs refused at transaction end: depend on the books | 0 |
| error: a scheduled firing can end in a forbidden state | 1 |
| rule can never fire | 0 |
| could not tell | 2 |
| safe | 3 |
| writes against undeletable and frozen: error | 0 |
| writes against undeletable and frozen: could not tell | 0 |
| writes against undeletable and frozen: safe | 1 |
| required fields given an empty selection: error | 0 |
| required fields given an empty selection: the act can come back refused | 0 |
| required fields given an empty selection: could not tell | 0 |
| required fields given an empty selection: safe | 1 |

The tableau took 1756 ms. The witness searches added 10129 ms (at most 12 steps and 10 seconds for each search).

The witness rule: an error or a scheduled error stays an error only when a sequence of transactions from empty books, run by the concrete run, reaches a state from which the finding ends forbidden. The sequence is the witness, and the sections below show the witness as the proof. A finding without a witness becomes "could not tell", with the reason that stopped the search. 1 finding was turned into "could not tell" in this way, and is listed under "Could not tell".

## Errors

None.

## Scheduled rules: a firing can end in a forbidden state

A rule that names a schedule is fired by a tick with nobody waiting for the answer, and a refused firing comes back at every tick until someone fixes the record or the spec. So the report holds such a rule to the strict test: the rule is an error as soon as one firing can end the transaction in a state that a constraint forbids. The transaction of a tick is the firing of the rule for a record that meets the condition of the rule on settled books (every constraint holds), plus every consequence that fires on commit, depth first, until nothing fires. Only the settled end state counts. Each case below has an example from the tableau and a concrete run of the whole transaction on that example, made without the tableau. The books of an example meet the shapes and the prohibitions and nothing more, so an example may hold a state that no act and no rule can produce.

- **ApplyCharge**, through the assignment member.balance = member.balance - amount; the creation of a ChargeApplication record from { charge: this, appliedOn: now }, and the consequence OpenDelinquencyEpisode, against 4: never (Member where count(OpenDelinquencyFlag where member == this) > 0).
  The rule names a schedule, so a tick fires the rule with nobody waiting for the answer. A firing for a record that meets the condition of the rule on settled books can end the transaction of the tick in a state that the constraint refuses. The path that does so: ApplyCharge fires for the record that the rule is about; OpenDelinquencyEpisode fires for the record this.member; OpenDelinquencyEpisode does not fire for the record this.member; CloseDelinquencyEpisode does not fire for the record this.member. The rules that the tree followed are OpenDelinquencyEpisode.

  An example of the books and of the record that the tick fires the rule for (record #0 is the record):

  ```
  #0 Charge (this): amount=1, reference="text 1", requestedOn=2024-10-04, member=#1
  #1 Member (this.member): name="text 2", signupEmail="text 3", joinedOn=2024-10-04T00:00, lastChangedOn=2024-10-04T00:00, balance=0, lowestBalance=0, visitCount=0, suspended=false, engagementScore=0, referredBy=none
  ```

  The concrete run of the whole transaction on this example:

  ```
  settled
  firings:
    ApplyCharge for #0 (Charge)
      TrackLowestBalance for #1 (Member)
      OpenDelinquencyEpisode for #1 (Member)
  settled state:
    #0 Charge (this): amount=1, reference="text 1", requestedOn=2024-10-04, member=#1
    #1 Member (this.member): name="text 2", signupEmail="text 3", joinedOn=2024-10-04T00:00, lastChangedOn=2024-10-04T00:00, balance=-1, lowestBalance=-1, visitCount=0, suspended=false, engagementScore=0, referredBy=none
    #2 ChargeApplication (created by the rule): appliedOn=2024-10-04T12:00, charge=#0
    #3 DelinquencyFlag (created by the rule): flaggedOn=2024-10-04, member=#1
  broken constraints:
    4: never (Member where count(OpenDelinquencyFlag where member == this) > 0): broken by #1
  ```

  Confirmed by the concrete run: the transaction settles with the constraint broken.

  Witness: a sequence of 4 transactions from empty books, each run by the concrete run, reaches a state from which this firing ends forbidden (127 ms):

  ```
  1. act Plan #0 {name="low", price=1} (no rule fires)
  2. act SignUp #1 {name="low", signupEmail="low", plan=#0, referredBy=none} (AdmitMember for #1, SendWelcome for #2)
  3. move the clock to 2024-10-04, then tick Monthly (RenewMembership for #2)
  4. tick Hourly at the current clock: the firing of ApplyCharge for #4
  The last step settles with the constraint broken:
    4: never (Member where count(OpenDelinquencyFlag where member == this) > 0): broken by #2
  ```

## Inputs that the door check leaves to the end of the transaction: a refusal with a gap

None.

## Inputs that the door check leaves to the end of the transaction: a value check that the door could make

None.

## Inputs refused when the transaction ends because of the books

None.

## Could not tell

For each rule below, the checker could not decide, and the reason says what stopped the checker. A rule that the tableau suspected of an error, and for which the witness search found no witness, is listed here with the reason that stopped the search.

- **OpenDelinquencyEpisode**, through the creation of a DelinquencyFlag record from { member: this, flaggedOn: today }, against 4: never (Member where count(OpenDelinquencyFlag where member == this) > 0). The tableau suspected an error, and the witness search found no witness.
  The tableau suspects an error: every firing of the rule ends its transaction in a state that the constraint forbids. The checker reports an error only when the witness search finds a witness, which is a sequence of transactions from empty books that reaches such a firing, and the search found none (the search stopped at the time limit of 10 seconds, having expanded 3045 states). The books of the example may be a state that no act and no rule can produce, so the spec is allowed. The tableau's own account follows. Every firing of the rule leaves a state that the constraint refuses, and no rule that the rule sets off changes what the constraint reads, so the rule can never succeed.

  A state that the tableau found (the state before the write, with the act and the records that the rule reads):

  ```
  #0 Member (this): name="text 1", signupEmail="text 2", joinedOn=2024-10-04T00:00, lastChangedOn=2024-10-04T00:00, balance=-1, lowestBalance=0, visitCount=0, suspended=false, engagementScore=0, referredBy=none
  ```

  Checked by the evaluator: the example meets every prohibition and every proven bound that the question used as a fact, and the trigger of the rule, and after the writes of the rule are applied, the refused state holds.

  Confirmed by the concrete run: the transaction settles with the constraint broken.

  Some of the refused inputs, in the terms of the spec, for example (the list may be incomplete: more than 12 cases; `this` is the record that starts the rule, and the books meet every prohibition):

  - refused when the rule is set off

  The witness search ran for 10001 ms and expanded 3045 states. It stopped at the time limit of 10 seconds.
- **CloseDelinquencyEpisode**, through the writes of the rule and of its consequences, against 4: never (Member where count(OpenDelinquencyFlag where member == this) > 0).
  The rule or a rule that the rule sets off moves what the constraint reads, so the end state depends on the consequences. The path is cut here: the rule CloseDelinquencyEpisode fires when a record leaves a state or is deleted, so the first firing has no state to read.

## Rules that can never fire

None.

## Writes that an undeletable or frozen refinement forbids

A refinement can declare `undeletable`, which forbids every rule to delete a record while the record is a member, and `frozen`, which forbids every rule to write the named fields (or every stored field, for a bare `frozen`) of a record that was a member before the commit. These gates limit what the rules may do. They do not describe a state that an act is refused into, so the test is strict: one firing of a rule that meets a member is an error, even when other firings of the rule write harmlessly. Only a firing that can happen counts. Membership is judged in the state that the firing reads, so the question for the tableau is whether the trigger of the rule can hold together with membership in the refinement. When the tableau says no, the write is safe. Otherwise the finding is a suspected error, and it is an error only when the witness search finds a sequence of transactions from empty books that reaches a state in which the rule fires on a member.

1 of 1 pair of a write and a gate is safe.

| rule | write | refinement | gate | why safe |
|---|---|---|---|---|
| ApplyAssignment | the assignment ticket.assignee | ClosedTicket | frozen | The trigger of the rule cannot hold together with membership in ClosedTicket, in the state that the firing reads. this.ticket must be a ClosedTicket (from part 2), and must not be one (from the prohibition 5: never (AssignTicket where ticket is ClosedTicket)). |

## Required fields that a selection may leave empty

A rule may fill a required field with a selection (`first(...)`, `latest(...)`, `(Shape for expr)`, or a key filter), by a `from` block, by an assignment, or through the `initially` of the field. When the selection matches nothing, the value is absent, and a required field cannot hold an absence, so the firing fails (Reference section 14). A firing inside the transaction of an act undoes the commit, and the act comes back refused. A firing `after commit` starts a transaction of its own: that transaction is undone, the commit of the act is kept, and the result of the act reports the failure. A firing on a schedule fails again at the next tick. The selection is read in the state before the commit of the firing, so the question for the tableau is whether the trigger of the rule can hold together with an empty selection in that state, with the prohibitions and the facts proven from the rules assumed. A rule that names a schedule (with or without `after commit`) gets the strict test, and so does a rule that fires inside a transaction that such a rule started: one reachable failing firing is an error, because the whole transaction is undone and the start fails again at its next try. Any other rule, including a rule with only `after commit`, is an error only when every firing fails; otherwise the answer is neutral, "the act can come back refused". An error needs a witness: a sequence of transactions from empty books that reaches a failing firing. Without a witness the answer is "could not tell".

1 of 1 fill is safe.

| rule | field | how the rule fills the field | why safe |
|---|---|---|---|
| CloseDelinquencyEpisode | flag | the creation of a DelinquencyResolution record fills flag with (OpenDelinquencyFlag for this) | No transaction that starts with ApplyCharge, ApplyDeposit fires the rule, on any path through the consequences. |

## Safe

For each pair below, the tableau showed that the written state never meets the forbidden configuration, given the state that the rule reads.

| rule | constraint | write | state read |
|---|---|---|---|
| AdmitMember | 1: never SelfReferral | the creation of a Member record from { name: name, signupEmail: signupEmail, plan: plan, referredBy: referredBy } | all |
| AdmitMember | 4: never (Member where count(OpenDelinquencyFlag where member == this) > 0) | the creation of a Member record from { name: name, signupEmail: signupEmail, plan: plan, referredBy: referredBy }, and the consequences that the tree follows | all |
| ApplyDeposit | 4: never (Member where count(OpenDelinquencyFlag where member == this) > 0) | the assignment member.balance = member.balance + amount; the assignment this.applied = true, and the consequences that the tree follows | all |

## Bounds proven from the rules

Each bound below holds for every record of the shape in every state that the acts and the rules can produce, between the commits of a transaction too, although no prohibition states the bound. The proof is by induction: every way that a record of the shape comes to exist gives the field a value within the bound, and every write to the field keeps the bound when the old value meets the bound. A write that keeps the bound is asked with the trigger of the rule and the state that the rule reads. The questions above use each bound as a fact about the records involved, in the same way as a prohibition, and an example of the report meets every bound that the question used. A bound that is proven late may rest on a bound that is proven earlier.

- **Member.lowestBalance <= 0**
  - Creator: rule AdmitMember creates Member with the starting value 0, which never breaks the bound.
  - Writer: rule TrackLowestBalance assigns this.lowestBalance = min(this.lowestBalance, this.balance), which keeps the bound when the old value meets the bound.

- **Member.visitCount >= 0**
  - Creator: rule AdmitMember creates Member with the starting value 0, which never breaks the bound.
  - Writer: rule CountVisit assigns member.visitCount = member.visitCount + 1, which keeps the bound when the old value meets the bound.

- **Member.engagementScore >= 0**
  - Creator: rule AdmitMember creates Member with the starting value 0, which never breaks the bound.
  - Writer: rule ScoreEngagement assigns this.engagementScore = count(visits), which keeps the bound when the old value meets the bound.

- **Visit.minutes >= 0**
  - Creator: the act Visit: the prohibitions about Visit give minutes >= 0.
  - Writer: no rule writes Visit.minutes.

- **Deposit.amount >= 0**
  - Creator: rule RecordDeposit creates Deposit with amount = amount, which never breaks the bound (using the prohibition 3: never (MakeDeposit where amount <= 0)).
  - Writer: no rule writes Deposit.amount.

Fields that start at a constant, where the bound at the constant was tried and not proven (9 candidates in all were not proven):

- Member.balance >= 0: the rule ApplyCharge assigns member.balance = member.balance - amount, which can break the bound.
- Member.balance <= 0: the rule ApplyDeposit assigns member.balance = member.balance + amount, which can break the bound.
- Member.lowestBalance >= 0: the rule TrackLowestBalance assigns this.lowestBalance = min(this.lowestBalance, this.balance), which can break the bound.
- Member.visitCount <= 0: the rule CountVisit assigns member.visitCount = member.visitCount + 1, which can break the bound.
- Member.engagementScore <= 0: the rule ScoreEngagement assigns this.engagementScore = count(visits), which can break the bound.

## Facts proven from the rules

A fact is a prohibition that no constraint of the spec states and that the rules keep together, such as "a delinquent member holds an open flag". The checker looked for such facts because some answers above could not be made safe, and it tried 2 candidates (133 ms). A candidate is proven by induction over transactions: empty books meet the candidate, and, when the settled books at the start of a transaction meet every real prohibition and every candidate that is left, every way that a transaction can start (an act that arrives, a tick, an `after commit` firing), with the whole tree of consequences that the start sets off, ends outside the forbidden configuration of the candidate. A transaction that ends by breaking a candidate is not rolled back, so the proof may not assume the candidates at the end. The candidates are proven together: a round drops every candidate with a start that can end forbidden, or that the tableau could not decide, and the rounds repeat until none is dropped. The answers above use each proven fact as a fact about the settled books, in the same way as a prohibition. A fact that is marked "every commit" is also kept by the single commit of every rule, so the questions about a rule that reads a state between commits use that fact too. The map and the advisories never use a fact.

- **never (Member where this is Delinquent and not (at least 1 of #1 DelinquencyFlag related to this by DelinquencyFlag.member where #1 is OpenDelinquencyFlag (which means: at most 0 of #2 DelinquencyResolution related to #1 by DelinquencyResolution.flag)))** (kept by every transaction; may be broken between commits)
  - Base: empty books meet the fact. Step: every start of a transaction ends outside the forbidden configuration. The fact can be broken between commits, because the commit of the rule ApplyCharge: inputs refused at transaction end. The rule can leave a state that the constraint refuses.

- **never (Member where this is not Delinquent and at least 1 of #1 DelinquencyFlag related to this by DelinquencyFlag.member where #1 is OpenDelinquencyFlag (which means: at most 0 of #2 DelinquencyResolution related to #1 by DelinquencyResolution.flag))** (every commit keeps the fact)
  - Base: empty books meet the fact. Step: every start of a transaction ends outside the forbidden configuration, and the single commit of every rule that moves what the fact reads keeps the fact, so the fact holds between commits too.

## Advisory: constraints that the rules already guarantee

Each constraint below holds in every settled state because of the rules alone. Every rule that creates a record of the constrained shape gives the new record values outside the forbidden configuration, and every other write that can move the constraint keeps the record outside the forbidden configuration. The proof never used the constraint itself as a fact about the state after a write. A redundant constraint is not an error. The constraint still keeps the promise if a later change to the rules breaks the guarantee, and the constraint tells a reader of the spec what the author intends. The proof may rest on a refusal at the door, as on every other prohibition that holds before the write, so a constraint and the refusal that the constraint rests on should not both be removed.

- **1: never SelfReferral**
  Records are created by AdmitMember.
  - AdmitMember, through the creation of a Member record from { name: name, signupEmail: signupEmail, plan: plan, referredBy: referredBy }: The written state never meets the forbidden configuration.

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
