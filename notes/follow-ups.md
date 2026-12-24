# Every open follow-up, in one list

**Status (2026-12-24): in progress.** This list counts every item that is still open across the notes, sorted by who or what each item waits on. Each item points to the note that holds its full record. When an item opens or closes anywhere, this list changes in the same commit.

## The count

| Group | Open items |
|---|---|
| Waiting on a decision by the project owner | 0 |
| Waiting for the fold into Velle, or Velle's own work | 9 |
| Not built yet, and useful to a spec that an author could plausibly write | 4 |
| Not built yet, and esoteric | 6 |
| **Total open** | **19** |

Velle's example specs were written to build and explore Velle, so they do not show every valid spec. The items that are not built yet are therefore sorted by whether a plausible spec would meet them, not by whether an example spec needs them today (sorted by the project owner on 2026-12-20). Each such item says how building the item would affect the existing checks and the decisions taken so far: none, small, large, needs a decision, or would reverse a decision. Each item also says whether the item depends on a decision that is still pending.

The list includes every item of notes/z3-parity-choices.md that is still open. Item 2 of that note (follow-up 7) is under "Not built yet, and esoteric". The second half of item 1, five kinds of rule that the prohibition checks cannot follow yet, is under "Not built yet, and useful". Items 3, 4, and 5 are decided.

Built on 2026-12-19: the questions about what a rule sets off assume the prohibitions of the rule's moment (commit f15a4cb), and each "can" answer of those questions needs a run that starts with no stored records (commit b8ef392). Decided on 2026-12-19: OQ334 (a record may not come back to a rule within one request). Closed on 2026-12-19 by the two rules of notes/validation-landscape.md: the rules themselves (confirmed), and the nine conventions of notes/prohibitions-by-moment.md (confirmed as a group). Closed so far in the discussion about replacing Z3: the 12 steps of the plan, and follow-ups 1, 2, 3, 4, 5, 6, 8 (for Velle's example specs), 10, 12, 13, 14, 15, and 16 of notes/z3-parity.md.

## Waiting on a decision by the project owner (0)

Nothing waits on the project owner.

## Waiting for the fold into Velle, or Velle's own work (9)

### 1. The graph of rules for the endless-loop check (V16)

The questions that would give V16 its edges are built here (`guardOf`, `takesOwnRecordInto`, `createsInto`), but the graph and the search for cycles belong to Velle. (notes/z3-parity.md, follow-up 9; notes/z3-parity-inventory.md)

### 2. The check that limits a request to one record (V38), as a whole check

The question is ready here, and the check around the question is Velle's. The check must pass the number of its limit to `takesOwnRecordInto` (the parameter `limit`, built on 2026-12-24), or the witness search cannot find the run of a refused request, which is the failure that the check reports. (notes/z3-parity-inventory.md, question 4)

### 3. The four questions behind the proofs of the prohibition checks (V10), and the wording of their messages

The refusal checks replace V10's three proofs with one tree, so dropping those questions is a change to V10. (notes/z3-parity-inventory.md, questions 6 to 9)

### 4. The check whether one transaction can break a prohibition (V41), compared check against check

No one-for-one comparison exists. (notes/z3-parity-inventory.md, question 10)

### 5. One judge of whether a solver's example is real

Velle reports a fault in Velle (V9) when the runtime disagrees with an example, and this project shows the same event only with `--cross-check`. (notes/z3-parity-inventory.md, gaps)

### 6. Velle's older copy of this code

The copy is in `velle.conditionsolver`, which Velle's validator does not call. (notes/z3-parity-inventory.md, gaps)

### 7. Velle's crash at the limit of chained commits

Velle's runtime throws the cascade limit (S3) as an uncaught exception, so `velle try` prints a stack trace in place of a report. (notes/z3-parity.md, follow-up 11)

### 8. The loop through another record (follow-up 11, `bill-loop`)

Under rule 2 of notes/validation-landscape.md, an endless loop is an error only with a run, and the run of this spec hits Velle's uncaught cascade limit (item 7). Moved here from the owner's decisions on 2026-12-19. (notes/z3-parity.md, follow-up 11)

### 9. Velle forbids a record to come back to a rule within one request (OQ334)

The project owner decided OQ334 on 2026-12-19. The language, the runtime, and V16 change in Velle first; the project owner expects work in Velle beyond the check. Under rule 2 of notes/validation-landscape.md the check gives an error when the checker can show a run in which a record comes back, and a notice when the checker cannot tell. This project already answers the question for a rule's own record (`takesOwnRecordInto`) and for a created record (`createsInto`). The question for a record that another rule pushes back (follow-up 11, item 8) is the missing piece, and waits until Velle has the rule. A proof that a round of a loop repeats is no longer needed, because one return is already the failure. (notes/reentry-measurement.md; notes/z3-parity.md, follow-ups 9 and 11)

## Not built yet, and useful to a spec that an author could plausibly write (4)

Each of these items concerns a form or a case that an ordinary spec can contain. Today each gives "could not tell", which under rule 2 of notes/validation-landscape.md is a notice. A valid spec therefore gets a notice that it does not deserve, and a wrong spec can lose the error that it deserves. Building an item turns notices into proofs, or into errors that come with a run, and adds no false alarm.

### 1. A rule that creates a record inside a `for each` loop

This is the rest of follow-up 9. Today `createsInto` answers "could not tell" about such a rule. A rule that creates one record for each member of a collection is common, and such a loop is exactly how a record could come back to its rule within one request, which OQ334 forbids. The reading needs the loop variable as an unknown record of the collection's shape in `BodyEffects.effectsOf`, and a run of a block that has members in `TransactionRun`. Both pieces of code are shared with the prohibition checks and the witness search. The short creation `Shape for x` is read since 2026-12-19. (notes/z3-parity.md, follow-up 9)

**Effect on existing checks and decisions: none expected.** The reading changes code that the prohibition checks share, so the reading is switched on only for the questions about what a rule sets off, as decided on 2026-12-18 for every new kind of rule, and the prohibition checks keep their verdicts. No example spec creates inside a loop into a condition that a rule waits for, so no verdict of the example specs should move. In a new spec, a "could not tell" can become a proof, or an error with a run that shows a record coming back to its rule, which is what rule 2 and OQ334 ask for.

**Depends on a pending decision: no.** OQ334 is decided, and the work in Velle that OQ334 needs does not block the question here.

### 2. Other kinds of rule that the checker cannot follow yet

No check that follows what a rule does can follow these kinds of rule yet: a rule that writes inside a `for each` block to a field that a condition reads, a rule that writes through a filtered left side, a rule that uses `then`, a rule that deletes a record other than its own record, and a rule that takes the `latest` of a collection that the same rule adds to. A rule that writes inside a loop and a rule that deletes a related record are ordinary rules to write. Each kind is one commit, and each commit measures how many answers move. The loop kind shares its reading with item 1, so the two items are best built together. (notes/z3-parity.md, follow-up 8)

**Effect on existing checks and decisions: none expected.** The decision of 2026-12-18 already covers these kinds of rule: one kind per commit, switched on only for the questions about what a rule sets off, with the change of answers measured before each commit. The measurement of follow-up 8 found no answer over the example specs that needs these kinds, so no verdict there should move.

**Depends on a pending decision: no.**

### 3. Five kinds of rule that the prohibition checks cannot follow yet, although other checks can

The prohibition checks (the refusal checks, `Refusals.kt`) ask whether a rule can leave a `never` broken, which is the core of the validator. The questions about what a rule sets off ask whether a rule fires again for the same record, moves its record into another rule's condition, or creates a record that sets a rule off. Since 2026-12-18 those questions follow five kinds of rule that the prohibition checks still answer "could not tell" about: a rule that creates with the short form `Reminder for this`, a rule that names a creation with `as`, a rule with a `for each` loop over a collection that may be empty, a rule that writes through a link that may lead back to the rule's own record (`partner.balance`), and a rule that reads the `latest` response of a record that the same rule just created. Turning the readings on for the prohibition checks is a switch. The value grows with items 1 and 2. (notes/z3-parity-choices.md, item 1)

**Effect on existing checks and decisions: large.** This is the item that changes the verdicts of the central check. On 2026-12-18 the project owner chose to keep the prohibition checks unchanged until the new readings were measured, so this item is the later decision that the choice left open, not a reversal. Turning the readings on can move existing verdicts from "could not tell" to safe, or to an error with a run, in specs that use any of the five kinds of rule (membership's `SendWelcome` is one). The change is measured over every example spec and every mutant first.

**Depends on a pending decision: no, but the item ends in one.** The project owner reviews every changed verdict before the commit.

### 4. A negative duration, such as `-90 seconds`

An author can write the literal naturally. The resolver reads the literal as `0 - duration`, which neither the tableau nor the evaluator reads, so a condition such as `x == -90 seconds` stays unread and gives a notice. A spec can write `x + 90 seconds == 0 seconds` instead. Found while the difference of two date-times was built. (notes/z3-parity.md, follow-up 4)

**Effect on existing checks and decisions: none.** No example spec writes a negative duration, so no verdict moves, and no decision touches the form.

**Depends on a pending decision: no.**

## Not built yet, and esoteric (6)

These items concern a form that an author rarely writes, a question that no check asks, or no missing capability at all.

### 1. A created record whose field is a conditional record (follow-up 7)

An example of such a field is `if note == "x" then this else none`. One ported guard test (GuardProofTest test 8) answers "could not tell" where Velle shows an example. Under rule 2, "could not tell" is an allowed notice, and the form is unusual. (notes/z3-parity-choices.md, item 2)

**Effect on existing checks and decisions: small.** The ported test would move from "could not tell" to the answer that Velle gives, and under rule 2 that answer would need a run. On 2026-12-19 rule 2 settled the item as an allowed notice, and building the reading keeps to that decision.

**Depends on a pending decision: no.**

### 2. Whether a rule on a transient act fires again

The question whether a rule on a transient act fires again for the same record can never find a run. A transient act leaves the stored records when the commit that brings the act closes, so the test "the record still meets the condition after the transaction" never holds, and the answer is "could not tell" (OpenLoan in loan-request). Velle asks the question only of rules on a schedule or behind `after commit` (V2), which a transient act never sets off, so no check asks this question. (notes/validation-landscape.md, "Rule 2 for the questions about what a rule sets off")

**Effect on existing checks and decisions: small.** Skipping the question for a transient record would make the answer for OpenLoan "does not fire again", which is exact, and no check asks the question. The question whether a rule moves its record into another rule's condition already skips a transient record, so the change copies an existing choice.

**Depends on a pending decision: no.**

### 3. A notice for a part of the spec that never matters

The notice would cover a refinement that a prohibition empties and that no rule uses as a trigger, or a read that is always empty for stored records. Authors often name a bad state and forbid the state (`never SelfReferral`), so such a notice would mostly report what the author meant. A rule that can never fire is already reported. (notes/prohibitions-by-moment.md, open decision 1)

**Effect on existing checks and decisions: needs a decision.** The notice would add new lines to existing specs, such as membership's `never SelfReferral`. The notice must also keep to rule 1, under which a definition is judged as the spec writes the definition, without the prohibitions.

**Depends on a pending decision: yes.** Open decision 1 of notes/prohibitions-by-moment.md asks whether to add the notice, and the decision is not taken.

### 4. The mutant `mem-selfreferral-widened`

The condition check of `--check` misses the planted bug of this mutant. The prohibition checks already catch the bug with the right example (notes/mutation-scorecard.md), so the spec is not accepted in silence. (notes/prohibitions-by-moment.md)

**Effect on existing checks and decisions: would reverse a decision.** For the condition check to catch the bug, the check would have to judge the refinement with the prohibitions applied, which goes against rule 1 and the convention that a definition is asked without prohibitions. The item should stay as it is.

**Depends on a pending decision: no.**

### 5. Answers where this project proves more than Velle

On the question whether a rule moves its record into another rule's condition (V38), 31 answers here prove "cannot" and 18 show a confirmed example where Velle says "not proven". These are not gaps and need no code. (notes/z3-parity.md, follow-up 8)

**Effect on existing checks and decisions: none here.** Nothing is built in this project.

**Depends on a pending decision: yes.** When the checker moves into Velle, someone decides which answer Velle reports.

### 6. Answers of "could not tell" to a question that no check asks: whether a rule moves its record into another rule's condition

A run is a sequence of requests and clock ticks that starts with no stored records, that Velle's runtime accepts step by step, and that ends in the failure that a check reports. Under rule 2 a check of the running system gives an error only with such a run, and the witness search (`WitnessSearch.kt`) looks for one. Since commit b8ef392 the answer "moves the record in" needs such a run. Over 74 specs, 21 of 26 such answers became "could not tell", in expense-reimbursement, membership and its mutants, and payments. The question matters to any spec that limits a request to one record and has a rule that moves records into a condition, because there a real error becomes a notice.

**What the investigation of 2026-12-23 found.** The 21 answers come from four questions, and a longer time limit is not the answer: twelve times the budget (two minutes for each question) found nothing more.

- *Payments, `ReserveStock` into `ShipOrder` and into `ReleaseStockOnExhaustion`.* No run exists. The tableau's example is an order that was stored before the transaction and has no stock reservation, and the spec can never produce such an order, because `ReserveStock` gives every order its reservation in the transaction that brings the order in. The true answer is "cannot". The way to reach it is a proof that uses a fact the rules prove ("every stored order has a reservation"), which rule 2 allows; a better search can never help.
- *Membership, `RestoreService` into `RenewMembership`.* A run of 8 steps exists: a plan, a sign-up, the monthly charge, the charge applied, the nightly suspension, a deposit, the deposit applied, and a nightly tick more than 30 days after the charge. The search never finds the run, because the search spends its states adding more plans and sign-ups. A prototype that keeps a new state only when the state shows a value, or a pair of values, not seen before found the run in about 20 seconds (kept outside the project). The project owner judged on 2026-12-23 that a second, longer search is not a good answer and is unlikely to give insight, so the prototype is not built.
- *Membership, `OpenDelinquencyEpisode` into `OpenAccountReview`.* The member must go delinquent three times, which needs more than the limit of 12 steps.
- *Expense-reimbursement, `Approve` into `Reimburse`.* No run exists, because the spec rolls back every transaction, as the spec intends.

So the insight is that half of the questions are about states no run produces, and these call for a proof of "cannot", not for a search. 

**What the reading of 2026-12-23 found about such a proof.** The checker already proves facts of this kind: `InvariantFacts.kt` proves a fact `never (S where C)` by induction over the transactions, and the prohibition checks use the proven facts. Two things stand in the way of using those facts here. First, the proof only tries a fact that a failed prohibition check asks for, and no check asks for "every stored order has a reservation". Second, and more deeply, `ReserveStock` fires during the transaction that brings the order in, when the order has no reservation yet, so the fact does not hold at the moment of the rule. The fact that would settle the question is "every order that was stored before the transaction has a reservation, at every commit", which is a new kind of fact. So the proof is new reasoning, not a small change.

**What the reading found about the questions themselves.** None of the 21 answers is part of a question that a check asks. Velle's check of a limit of one record (V38) asks only about a rule that creates a record under such a limit and runs inside the transaction of a request, and the check says that a creating rule on a schedule or behind `after commit` "is not looked at here". `RenewMembership`, `ShipOrder`, and `ReleaseStockOnExhaustion` run on a schedule or behind `after commit`. The only limit of one record in these specs counts membership's open delinquency flags, and the rule that creates the flags is not one of the four targets. The endless-loop check (V16) needs the answer only when the edge closes a loop within one request, and none of these edges does. The 21 answers came from a sweep that asked every pair of rules, which is wider than any check (notes/z3-parity-inventory.md already says that its V38 numbers are a superset of what Velle's check asks). A target that the check does ask about runs inside one request, so the run that the search needs is the history that puts a record in place plus one request, not months of ticks. (notes/validation-landscape.md, "Rule 2 for the questions about what a rule sets off")

**What the measurement of 2026-12-24 found.** A throwaway probe asked only the questions that Velle's check of a limit of one record asks. The probe covered membership, its 8 mutants, the 18 exhibit specs of Velle's test of the check (`RulesKeepOneRecordLimitTest.kt`, copied outside both projects), and one spec built from the check's own example in checks.md. The probe asked 78 questions with the default search limits. The tableau alone proved "cannot" for 70 of them, and the search changed none of those 70. Membership and every mutant were proven on every question. Two answers of "moves the record in" kept a run, and each run is one request. The search lost four answers, and every one of the four is a case where Velle reports an error: the `Forgive` rule of exhibit ex07, and the same rule in the spec built from checks.md. The four searches stopped at the limit of 20,000 states after 2 to 4 seconds, not at the time limit.

The cause is in the target of the search, not in its budget. `WitnessTarget.forTakeIn` counts a transaction only when the transaction settles with no broken constraint (`result.broken.isEmpty()`). The failure that this check reports is a request that the runtime refuses because the request's rules created two records under the limit, so the run that shows the error always ends in a broken constraint, and the target rules that run out. A larger budget would never find the run. Exhibit ex07b, where only one creating rule is left, shows the other side: the move leaves one record, the transaction settles, and the search finds the run in 6 milliseconds. This is a reading of the code (WitnessSearch.kt, lines 124 to 131) that fits all four results; no probe has yet confirmed it by changing the target.

**What was built on 2026-12-24 (commits 38f40c3 and 2010156).** `takesOwnRecordInto` takes an optional `limit`, the number of the prohibition that the question comes from, counted from 1. With the limit given, the search also accepts a transaction whose broken constraints are all that limit, and the move must still happen. A refused transaction changes no stored records, so the run is still one that the runtime produces from no stored records, as rule 2 asks. With the limit given, the four lost answers of the measurement become "moves the record in" with a run of one request, and a run that also breaks another constraint still does not count. Without the limit nothing changes, and the snapshot of every spec is the same as before. No check passes the limit yet, because the check of a limit of one record waits for the fold (item 2 of the fold section).

**What is left.** The 21 answers of the sweep stay "could not tell": the payments questions about an order that no run produces, which call for a proof of "cannot" from facts the rules prove, and the membership questions whose runs are longer than the search goes. No check asks any of these questions.

**Effect on existing checks and decisions: none.** What is left changes only answers that no check asks for. A proof of "cannot" from facts would be new reasoning in the questions about what a rule sets off, and the prohibition checks would not change.

**Depends on a pending decision: no.** Rule 2 already allows a proof to use the facts that the rules prove.

The owner moved this item from the useful list to the esoteric list on 2026-12-24, after the measurement showed that no check asks the questions that are left.
