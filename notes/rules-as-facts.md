# Facts that come from rules

**Status: done.** The facts that the rules keep were built, and every question in the section "Questions to decide" was decided. The decisions still frame newer work, so the note is also a reference.

The refinement map answers the question "which records do the shapes and the prohibitions allow?" In a running Velle app, records do not appear from nowhere. A record is submitted with an act, or a rule creates the record, and afterwards only rules change the record's fields. So some facts hold in every state that the app can reach, although no prohibition states them. This note explores those facts: what kinds there are, how the reasoner could prove them, what they would change, and what they reveal about the specs. The note ends with two questions to decide.

The evidence comes from a survey of the 16 main example specs (the billing variants are left out). The survey's raw tables are in the scratchpad and are not part of the repository.

## How records get their values

Over the 16 specs there are 89 acts, 56 transient acts, 139 plain shapes, and 164 rules.

- **Acts** are submitted from outside. The person who submits an act chooses every stored field, and `initially` on an act field is only a default. So the only facts about a field of an act come from the act's own prohibitions, never from rules.
- **Plain shapes** are created only by rules (126 of the 139), or arrive as parts of an act (11). Two shapes in vendors, `Staff` and `Vendor`, have no creator in the spec. Records of such shapes come from outside Velle, as the section on the first records explains.
- **Rule bodies** use five kinds of statement: creation (`X from { f: e }`, 132 times), assignment (`path = e`, 38 times), `delete` (8 times, in moderation, peptides, and pharmacy), `for each` loops, and `then` to order effects.
- **Rule timing** varies. Most rules run in the same transaction as the input that sets them off, but 31 rules run on a schedule and 5 run `after commit`. A scheduled rule and an `after commit` rule each run in a transaction of their own, so the state between the first transaction and the later rule is a settled state that others can see.

## Kinds of fact

### Copied bounds

A rule copies a value from an act whose prohibitions bound the value, and no rule changes the copy afterwards. The payments spec shows the pattern:

```velle
never (PlaceOrder where amount <= 0)

rule AcceptOrder when PlaceOrder {
    Order from { customer: customer, amount: amount, dueBy: dueBy, shippingAddress: shippingAddress }
}
```

`AcceptOrder` is the only rule that creates an Order, and no rule assigns `Order.amount`, so every Order has `amount > 0`. The survey found about a dozen facts of this kind, among them `Refund.amount > 0` and `ChargeAttempt.amount > 0` in payments, `Payment.amount > 0` in billing, `Deposit.amount > 0` in membership, and `Fill.quantity > 0` in pharmacy.

### Running values

A field starts at a known value and every rule that writes the field keeps a bound. Billing's `largestPayment` starts at 0 and is only ever replaced by `max(largestPayment, amount)`, so `largestPayment >= 0`. Membership's `lowestBalance <= 0` (a running minimum from 0), `visitCount >= 0`, and `engagementScore >= 0` work the same way. Proving these facts is a proof by induction: assume the bound on the old value, and show that every write keeps the bound.

### Facts from a trigger

A rule that fires `when R` creates a record only while `R` holds, so the trigger's condition is a fact at the moment of creation. Whether the fact lasts depends on what `R` reads:

- **Lasting:** `R` reads only fields that no rule changes, or counts records that no rule deletes. Gallery's `PopularityNotice` fires when a post has at least two comments. Comments are never deleted, so the post stays popular. In peptides, a `LabHit` stores a copy of a value that met the hit threshold, and neither the copy nor the threshold changes.
- **Only at creation:** `R` reads something that can change back. Billing's `SendReceipt when PaidInvoice` creates a Receipt, but a new line item can make the invoice unpaid again. So "every Receipt's invoice is paid" is not a fact, although "every Receipt's invoice has `total > 0`" is, because line items are never removed and are never negative.

### Facts about collections

A rule that creates a record can also create the record's children. In orders, `QuoteRequest` creates one `QuoteLine` per requested item, and `never (PriceRequest where count(requestedItems) == 0)` makes every Quote have at least one line. These facts hold only when the creating rules run in the same transaction. A scheduled rule or an `after commit` rule leaves settled states in between, as with membership's `ApplyCharge`, so a Charge can exist without its ChargeApplication.

## What the reasoner would need

**The mechanical part.** The rule bodies give every write as a fixed path, so collecting the writes for each field is a single pass. A copied bound or a running value then needs one tableau question per write: "can the rule's trigger hold while the written value breaks the bound?" The tableau can already answer questions of this kind. Candidate bounds can come from every comparison with a literal in the prohibitions, plus zero for numbers. A proven fact can be added as if the spec stated the fact as a prohibition. The survey did exactly that by hand, and the map needed no new code.

**The hard part.**

- **Facts that are not bounds against a literal**, such as `ChargeAttempt.amount == order.amount` or `Fill.quantity <= prescription.quantity`. The candidate has to come from the write expression, and the fact lasts only if the other side never changes either.
- **Deciding whether a trigger's facts last**, which means sorting each part of a trigger into "never changes", "stays true once true", or "can change back".
- **Collections**, which need lemmas such as "a loop creates one record per element", and sometimes products of two fields that linear arithmetic cannot express.
- **Rules that read other records**, such as pharmacy's `AdjustCount`, whose correctness depends on arithmetic over a derived sum that includes the record being written.
- **Deletes**, which break "stays true once true" for the shapes that rules delete.

## What the facts would change in the map

Very little. The survey added the strongest copied and running facts to copies of the specs and reran the map:

- **Payments:** six pairs of Order refinements change, all from "partly overlap" to a stronger answer. Two facts are needed together, `Order.amount > 0` and `Refund.amount > 0`. For example, `SettledOrder` and `NeverCharged` now never overlap. An order with no charges has `netPaid <= 0`, and a settled order needs `netPaid >= amount > 0`. These are the six answers that `notes/filtered-collections.md` predicted.
- **Every other spec:** no change. Most of the facts are about shapes that no refinement reads.

## What the rules reveal about the specs

The same questions, asked the other way round, check the specs themselves. That check may be more valuable than the facts.

### Rules that can produce a state a prohibition refuses

When a rule creates or changes a record in a way that a prohibition forbids, the whole transaction rolls back, including the submitted act, and no record of the refusal is kept. The survey found these cases:

- **bookings:** `Book` copies the slot from the act, and the only guard is the prohibition that two standing bookings may not share a slot. A second booking for a taken slot passes the door and then rolls back. `ApplyCancel` against `booking: one Booking unique` behaves the same way for a second cancellation.
- **pharmacy:** `RecordFill` copies `fillNumber` from the act, but only `Fill requires fillNumber == count(...)` checks the number, and no prohibition on `FillPrescription` does. A request with the wrong number passes the door and rolls back. A second verification or pickup of a fill rolls back on the unique keys.
- **moderation:** `HandOverAndClose` deletes a seller who may still be held by a Payout. `CloseAccount` has a prohibition that refuses this case at the door, but `HandOverAndClose` does not.

Some of these rollbacks may be intended. A unique key that refuses a repeat request is a reasonable design. Others look like missing refusals.

### Prohibitions that the rules already guarantee

| prohibition | why the rules already guarantee the prohibition |
|---|---|
| pharmacy `never (Fill where quantity <= 0)` | Only `RecordFill` creates a Fill, the rule copies `quantity`, and `FillPrescription` forbids `quantity <= 0`. |
| pharmacy `never (SetReorderPoint where reorderPoint < 0)` | `ApplyReorderPoint` writes the value into Drug, and `never (Drug where reorderPoint < 0)` already refuses the result. The prohibition on Drug is the one that matters, because a Drug is an act and can be submitted with any value. |
| pharmacy `never (CorrectEntry where quantity <= 0)` and `never (CountLot where counted < 0)` | The same reasoning, through the prohibitions on Prescription and StockLot. |
| loyalty `never (Member where referrer == this)`, membership `never SelfReferral` | A referrer is copied once from a record that already exists and is never changed, so no member can refer to itself. |
| membership `never (Member where count(OpenDelinquencyFlag where member == this) > 1)` | The only rule that opens a flag is guarded by `not exists OpenDelinquencyFlag for this`. |

A redundant prohibition is not an error. A prohibition at the door gives a clean refusal instead of a rollback, so a redundant prohibition can be good style. The map could still point the redundancy out.

### Other gaps

- **vendors:** `ListProduct` lets a product start below cost, although `ChangePrice` forbids a price below cost afterwards. (Nothing in the spec creates `Staff` or `Vendor`, but that is not a gap: see the decision on the first records below.)
- **payments:** `IssueRefund` does not check the refund against `netPaid`, so `netPaid` can go negative.
- **billing:** `SendReceipt` has no guard, so an invoice that leaves `PaidInvoice` and enters `PaidInvoice` again gets a second Receipt.

Decided (Dave, 2026-12-15): the vendors and billing gaps become advisories, each reported only when the checker's evaluator finds a concrete run from empty books. The vendors advisory reports a state that one act refuses and another path reaches. The billing advisory reports a rule that creates a second linked record when a member enters a shape again. The payments gap gets no advisory. The spec never bounds `netPaid`, so an advisory would have to guess a bound of zero, and the same guess is wrong for billing's `balance`, which goes negative on purpose for an overpayment. In Dave's words: "That's just math." An author who wants the bound can state `never (Order where netPaid < 0)`, and the existing checks then report `IssueRefund`.

Built on 2026-12-15 (`SecondRecords.kt` and `UnrefusedPaths.kt`; README, "Two advisories that rest on a witness"). Across the examples the advisories report billing `SendReceipt`, vendors `ListProduct`, and the mutant `mem-open-guard-dropped`, and nothing else. A trigger that already reads the created shape (an `exists` or a count) keeps the billing kind quiet, even when the guard is incomplete; that choice errs toward silence. Payments `SendReceipt` and pharmacy `LogControlled` are dropped because the search found no run within its limits. The advisories add about 22 seconds to a `--refusals` run over all examples, and the tests turn the advisories off unless a test checks them.

## What the Reference leaves unclear

These points decide whether some facts hold:

1. **Which state a rule body reads.** The Reference says a body reads the state as the state stood before the rule wrote anything, and that firing order is unspecified. The Reference does not say whether a trigger is checked again after other rules in the same transaction have changed the state. Velle's evaluation model answers this point; see the sections after this list.
2. **How the first records come to exist**, for shapes that no rule or act creates (vendors). This point is now decided; see the section after this list.
3. **How time moves.** A tick starts a transaction in which `today` has moved, but the Reference does not say whether `today` and `now` can repeat or go backward. This point is now decided; see the sections after this list.

## What a rule reads

Dave first described this point on 2026-12-10, and Velle's evaluation model (`Normative/evaluation.md`, "Processing one commit") then showed a different picture, which Dave accepted might be the right one. This section follows the evaluation model.

A transaction is a chain of commits, and a commit is not the end of a transaction.

1. An input arrives: an act, or a tick. The input is the first commit.
2. The rules that a commit sets off are fixed from the state just before and just after that commit. Another rule's writes cannot add a rule to that set or take one away.
3. Each rule that fires makes a commit of its own. The rule's body reads the state just before its own commit lands. The firings that one commit sets off run in an order that Velle leaves undefined, and each firing's own follow-on rules run before the next firing. So a body can read the writes of a sibling firing that ran earlier, and of the commits that the sibling set off.
4. When no rule fires, the transaction ends. The prohibitions over kept shapes are checked against that settled state, and only then is the transaction written to the database.

Velle requires that the order of sibling firings never shows in the result. Two rules that fire on the same input record and write the same field make a spec invalid, and so does any other pair of siblings whose order could change the outcome.

What this means for facts from rules:

- A rule's trigger can never be undone for the current firing, because the firing set is fixed before any sibling runs.
- The step "the trigger held, so the write is bounded" is safe only when no sibling firing writes what the body reads. That is the same requirement that keeps the firing order invisible. This project can assume that requirement and leave the requirement to a separate check, as it does with ties in `latest`.
- Within one commit each field gets at most one write, so a proof can treat each write on its own.

States between commits may break a prohibition; only the settled state at the end of the transaction has to meet the prohibitions over kept shapes. A prohibition over a transient act is different: such a prohibition is checked once, when the act arrives, over the books as the act finds them.

## Decided: records that come from outside Velle

Dave decided this point on 2026-12-10. A shape that no act or rule creates, such as `Staff` or `Vendor` in vendors, usually stands for records of users or similar parties. Those records come from outside Velle, for example from an OAuth or identity-provider flow. More generally, nothing stops an engineer from inserting records into the database directly. When an engineer does that, the engineer takes on the responsibility, and Velle refuses an invalid record at runtime. What happens outside Velle is beyond what Velle can promise and beyond what the validator can determine.

So the validator assumes that a record of a shape with no creator meets every prohibition, and assumes nothing else about the record. For such a shape, the reachable records are exactly the records that the shape and the prohibitions allow, which is what the map already describes. As with an act, a record from outside starts with any values that the prohibitions allow. If a rule later changes such a record, a proof by induction about the changed field must start from the prohibitions alone, not from a creating rule. A shape with no creator is therefore not a gap to report.

## Decided: time never goes backward

Dave decided this point on 2026-12-10. `today` and `now` never go backward. Between two transactions, each value either stays the same or moves forward, so `today` stays the same for every transaction within one day. An engineer who sets the system clock back has stepped outside what Velle promises, in the same way as an engineer who inserts records directly.

Dave confirmed on 2026-12-15 that `now` has one value for a whole transaction. Every rule that fires in the transaction, and every prohibition checked at the end of the transaction, would then read the same `now`. Under that reading, a rule that stamps `createdAt = now` and a prohibition that compares `createdAt` with `now` in the same transaction see equal values. The reasoner already treats `now` as a single unknown in each question, so this reading needs no change to the map.

`now` is a date-time and `today` is a date, and `today` is always the calendar date of `now`. Every `now` falls on `today`, but most instants of `today` are not `now`. In the reasoner, which counts both in days, the link is the pair of facts `today <= now` and `now < today + 1 day`.

So a comparison between a stored date and `today` changes in only one direction. Once `d <= today` holds for a stored date `d` that no rule changes, the comparison holds in every later state. A comparison such as `d > today` can stop holding, but once the comparison has stopped holding, the comparison never holds again. A fact that rests on a `today` comparison can use this direction, for example to show that a record which has left a shape defined by a deadline never re-enters that shape.

## Decided: what this project reports

Dave decided question 2 on 2026-12-10, and question 1 on 2026-12-14 (see the decision under question 1 below).

- **A rule that every firing rolls back is an error.** Dave refined this point the same day: a spec is not invalid because someone can submit an act that is refused when the transaction ends. A spec is invalid when the spec contradicts itself whatever the input. So the error is a rule that leaves a refused state on every firing, because then no input lets the rule succeed, and the author has stated a rule and a constraint that cannot both have their way. "Refused state" means the settled state at the end of the transaction, because Velle checks constraints only there. A state between two commits that a later commit repairs is not a finding.
- **Inputs that are refused when the transaction ends are reported, but not as errors.** A second booking for a taken slot is refused by the key when the transaction ends instead of at the door. Whether that matters depends on what the author wanted, so the report says plainly which inputs are refused where, and names no one as wrong.
- **By default, the report shows only the refusals the author probably did not see coming** (Dave, 2026-12-10). The six cases in the Velle examples are refused at the end on purpose, and the spec comments say so, so a plain list of them tells the author nothing new; that list appears only on request. Two kinds of case are worth reporting by default. The first is a door refusal with a gap: the act's refusal checks a value, but some inputs pass the check and are still refused at the end, as when the door refuses `amount <= 0` and the stored record needs `amount > 10`. The second is a value check that the door could make on the input alone, but that no door refusal makes, so the input travels through the rules only to be refused at the end. A refusal that depends on the books, such as a key or a held record, is neither kind. The Velle examples have no case of either kind, so this project keeps examples of its own in `examples/`.
- **A prohibition that the rules already guarantee is an advisory**, not an error. A redundant prohibition at the door can still be good style, because the door gives a clean refusal where the rules would give a rollback.

## Decided: only the settled end state counts

A constraint is read once, on the settled state at the end of a transaction, and never after the commits inside the transaction (Dave, 2026-12-11, confirmed against how Velle works). A rule may leave a forbidden state for a moment, and the transaction still goes through when a later consequence in the same transaction changes the state back. Reference §21 gives two cases: a deposit leaves a suspended account with a non-negative balance until the rule that restores service clears the flag, and `Settle` marks an invoice settled after `ApplyPayment` pays the invoice in full. Velle calls a later firing a consequence (evaluation.md, "consequence commits"). The checker therefore ignores every state in the middle of a transaction and judges only the end.

A rule behind `after commit` is not a consequence of the transaction that sets the rule off. The rule's firing runs in a transaction of its own, which begins only after the first transaction is saved, and which sets off rules of its own (Dave, 2026-12-11; evaluation.md, "`after commit`"). The refusal analysis already treats such a rule this way: the rule starts from settled books, and the rule never counts as a consequence that could change the first transaction's end state.

## Questions to decide

1. **Which question should the map answer?** The map can describe every record the shapes and prohibitions allow, as the map does today. Or the map can describe only the states that the rules can reach. Facts that come from rules change only six pairs in the examples, and the facts depend on the unclear points above. So I recommend keeping the map as written by default, and adding the reachable-state facts as a setting, the way prohibitions have one. The comparison report would then show which relationships depend on the rules. Decided (Dave, 2026-12-14): the map keeps describing the records that the shapes and prohibitions allow, as written, by default. Since 2026-12-13 the checker proves facts from the rules by induction over transactions (notes/open-work.md, item 2), and those facts feed only the refusal analysis and the write checks, not the map. Whether to add the facts to the map as a setting was not decided. Decided (Dave, 2026-12-15): the map is for people to read, so "the more info the better". The map keeps the answer as written as the main answer of each pair, and also shows the answer given the facts that the rules guarantee, with the facts that made the difference. Dave added that the command line is not a priority: this project will more likely run inside the Velle compiler, so every answer must be available through the API as typed data, not only in report text. Built the same day: `RefinementMap.build` asks each question again with the proven facts (`map/RuleFacts.kt`), and the bound prover in `InductiveFacts.kt` now proves strict bounds such as `Order.amount > 0`. The six payments pairs predicted above now show as stronger given the rules, and no other spec changes. The strict bounds changed no refusal finding.

2. **Decided: which firings shape the end state of a transaction?** The refusal analysis today looks only at the rules that follow from one firing, the firing's own chain of consequences. Sibling firings that the same commit sets off, and the consequences of those siblings, also shape the end state. Siblings cannot write the same field, but a sibling can create or delete a record that a constraint counts. I recommend judging the end state of the whole transaction: the input, every firing inside the transaction, and all their consequences, but no `after commit` firing. This follows from the decision above. Decided (Dave, 2026-12-11): the checker judges the end state of the whole transaction.

3. **Decided: should a rule with no caller be held to a stricter test?** A request whose transaction ends in a forbidden state is turned away, and the caller is told, so such a rule is an error only when every firing ends in a forbidden state. A rule behind `after commit` or on a schedule has no request to turn away. The act that set the rule off is already saved, the refusal is only recorded on the system, and the backstop schedule retries a firing that will be refused again (Reference §21: "the firing would be refused at every tick"). The question is whether such a rule should be reported as soon as one firing can end in a forbidden state. Decided for rules on a schedule (Dave, 2026-12-11): yes. An act has a caller to turn away, but a scheduled firing has none, so a firing that can be refused once is refused at every tick until someone fixes the record or the spec. That is a bug the engineer has to fix, so the checker reports a scheduled rule as an error as soon as one firing can end in a forbidden state. The stricter test follows the schedule, not `after commit` (Dave, 2026-12-11). A rule with only `after commit` gets the normal test: a refused firing is reported to the caller on the act's result, and the firing does not come back by itself. A rule that names a schedule gets the stricter test, whether or not the rule also says `after commit`, because the schedule fires the rule with nobody waiting for the answer.

## The plan for the findings

The errors come first, then the advisories, then (if question 1 is answered that way) the facts for the map.

**Errors: rules that can leave a refused state.** For each rule and each constraint that the rule moves (the list from `RuleWrites` and `ProhibitionMovement`), the reasoner asks one question: can the rule's writes, starting from a state the rule can read with its trigger holding, produce the configuration that the constraint forbids?

- The state the rule reads depends on where the rule sits in the transaction. A rule that the input sets off directly reads the books as the input found them, where every constraint holds, plus the input itself, where the act's refusals hold. A rule further down the chain reads a state between commits, where only the prohibitions that no rule moves hold.
- The written state is described from the read state: an assigned field takes the value of its expression, and a created record has the fields of its creation block. A count over the created shape grows by one when the new record matches the count's filter, which is what unique keys need.
- A deleted record that a required reference still points at is a refused state too, since Velle refuses such a transaction at the end.
- When the answer is "possible", the reasoner looks down the rule's chain: the rules that the rule's commit can set off, and the rules those set off. If no rule in the chain moves the constraint, the finding is an error. If some rule does, the finding says that the transaction rolls back unless the named rule repairs the state; following the repair is later work.
- A prohibition that reads records the rule does not write through a path the reasoner cannot follow gives "could not tell", with the reason.

The first version reads assignments and creations against the constraints on the written or created record itself, and counts and keys over the created shape. The survey's cases are the first test: bookings `Book` and `ApplyCancel`, pharmacy `RecordFill` and the unique keys on verifications and pickups, and the moderation hand-over.

**Advisories: prohibitions that the rules already guarantee.** A constraint is guaranteed when the reasoner can show, without using the constraint itself, that every rule that creates a record of the shape creates the record outside the forbidden configuration, and that every rule that moves the constraint keeps the record outside. A constraint over an act, or over a shape whose records come from outside Velle, is never guaranteed, because nothing but the constraint itself speaks for those records. A refusal at the door is redundant in a different sense: every act that the refusal turns away would end in a refused state anyway, so the refusal gives a clean answer early. That case is worth reporting with a sentence that says so.

**Built (2026-12-10).** `--refusals` now also reports the two advisories. The notes above were a survey, and the tool differs from the survey in three places. First, `never (CorrectEntry where quantity <= 0)` is not redundant: `Prescription` is a kept shape that arrives as a part of the act `PrescriberOrder`, so records of the shape are not guaranteed by rules, and an act that breaks the refusal and meets a filled prescription sets off `RefuseCorrection`, which records a refusal and does not roll back. Second, `never (CountLot where counted < 0)` could not be decided, because `StockLot.onHand` is a sum over the adjustments that the rule creates. Third, the guarantee of a constraint and the redundancy of the refusal that bounds the act can lean on each other (payments-positive), so both should not be removed. The facts that the tool relies on are in the README, in "Two advisories in the same report".

**Built (2026-12-10), the default report.** `--refusals` now shows by default only the two kinds of refused input that Dave named, and shows the list of inputs that depend on the books only with `--all-inputs`. One choice goes beyond the decision: a case whose refused configuration reads the books is never a door refusal with a gap, even when a refusal of the act reads the same field. Otherwise a key such as the one in `seat-claim.velle` would be listed whenever the door also checks the seat number. The Velle examples have no case of either kind, and the four specs in `examples/` cover each kind and a control. The details are in the README, in "Which refused inputs the report shows by default".
