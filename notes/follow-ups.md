# Every open follow-up, in one list

**Status (2026-12-20): in progress.** This list counts every item that is still open across the notes, sorted by who or what each item waits on. Each item points to the note that holds its full record. When an item opens or closes anywhere, this list changes in the same commit.

## The count

| Group | Open items |
|---|---|
| Waiting on a decision by the project owner | 0 |
| Waiting for the fold into Velle, or Velle's own work | 9 |
| Not built yet, and useful to a spec that an author could plausibly write | 5 |
| Not built yet, and esoteric | 5 |
| **Total open** | **19** |

Velle's example specs were written to build and explore Velle, so they do not show every valid spec. The items that are not built yet are therefore sorted by whether a plausible spec would meet them, not by whether an example spec needs them today (sorted by the project owner on 2026-12-20). Each such item gives its scope: small (one commit with a few tests), medium (a few commits, or one change that must be measured over every example spec before the commit), or large (new reasoning in code that other checks share).

The list includes every item of notes/z3-parity-choices.md that is still open. Item 2 of that note (follow-up 7) is under "Not built yet, and esoteric". The second half of item 1, the refusal checks using the new readings of a body, is under "Not built yet, and useful". Items 3, 4, and 5 are decided.

Built on 2026-12-19: the body questions ask at the moment of the rule (commit f15a4cb), and each "can" answer of the body questions needs a run that starts with no stored records (commit b8ef392). Decided on 2026-12-19: OQ334 (a record may not come back to a rule within one request). Closed on 2026-12-19 by the two rules of notes/validation-landscape.md: the rules themselves (confirmed), and the nine conventions of notes/prohibitions-by-moment.md (confirmed as a group). Closed so far in the discussion about replacing Z3: the 12 steps of the plan, and follow-ups 1, 2, 3, 4, 5, 6, 8 (for Velle's example specs), 10, 12, 13, 14, 15, and 16 of notes/z3-parity.md.

## Waiting on a decision by the project owner (0)

Nothing waits on the project owner.

## Waiting for the fold into Velle, or Velle's own work (9)

1. **V16's graph of rules.** The questions that would give V16 its edges are built here (`guardOf`, `takesOwnRecordInto`, `createsInto`), but the graph and the search for cycles belong to Velle. (notes/z3-parity.md, follow-up 9; notes/z3-parity-inventory.md)
2. **V38 as a whole check.** The question is ready here, and the check around the question is Velle's. (notes/z3-parity-inventory.md, question 4)
3. **The four questions behind V10's proofs and the wording of its messages.** The refusal checks replace V10's three proofs with one tree, so dropping those questions is a change to V10. (notes/z3-parity-inventory.md, questions 6 to 9)
4. **V41, compared check against check.** No one-for-one comparison exists. (notes/z3-parity-inventory.md, question 10)
5. **One judge of a solver's example.** Velle reports a fault in Velle (V9) when the runtime disagrees with an example, and this project shows the same event only with `--cross-check`. (notes/z3-parity-inventory.md, gaps)
6. **Velle's older copy of this code** in `velle.conditionsolver`, which Velle's validator does not call. (notes/z3-parity-inventory.md, gaps)
7. **Velle's runtime throws the cascade limit (S3) as an uncaught exception,** so `velle try` prints a stack trace in place of a report. (notes/z3-parity.md, follow-up 11)
8. **Follow-up 11: the loop through another record (`bill-loop`).** Under rule 2 of notes/validation-landscape.md, an endless loop is an error only with a run, and the run of this spec hits Velle's uncaught cascade limit (item 7). Moved here from the owner's decisions on 2026-12-19. (notes/z3-parity.md, follow-up 11)
9. **Velle forbids a record to come back to a rule within one request (OQ334, decided by the project owner on 2026-12-19).** The language, the runtime, and V16 change in Velle first; the project owner expects work in Velle beyond the check. Under rule 2 of notes/validation-landscape.md the check gives an error when the checker can show a run in which a record comes back, and a notice when the checker cannot tell. This project already answers the question for a rule's own record (`takesOwnRecordInto`) and for a created record (`createsInto`). The question for a record that another rule pushes back (follow-up 11, item 8) is the missing piece, and waits until Velle has the rule. A proof that a round of a loop repeats is no longer needed, because one return is already the failure. (notes/reentry-measurement.md; notes/z3-parity.md, follow-ups 9 and 11)

## Not built yet, and useful to a spec that an author could plausibly write (5)

Each of these items concerns a form or a case that an ordinary spec can contain. Today each gives "could not tell", which under rule 2 of notes/validation-landscape.md is a notice. A valid spec therefore gets a notice that it does not deserve, and a wrong spec can lose the error that it deserves. Building an item turns notices into proofs, or into errors that come with a run, and adds no false alarm.

1. **A creation inside a `for each` block answers "could not tell" in `createsInto`** (the rest of follow-up 9). *Scope: large.* A rule that creates one record for each member of a collection is common, and such a loop is exactly how a record could come back to its rule within one request, which OQ334 forbids. The reading needs the loop variable as an unknown record of the collection's shape in `BodyEffects.effectsOf`, and a run of a block that has members in `TransactionRun`. Both pieces of code are shared with the refusal checks and the witness search. The short creation `Shape for x` is read since 2026-12-19. (notes/z3-parity.md, follow-up 9)
2. **Body forms that the body questions still do not read:** a `for each` block that writes what a condition reads, a write through a filtered left side, `then`, a delete of another record, and a `latest` over a collection that the rule adds to. *Scope: large in all, medium for each form.* A write inside a loop and a delete of a related record are ordinary ways to write a body. Each form is one commit, and each commit measures how many answers move. The `for each` form shares its reading with item 1, so the two items are best built together. (notes/z3-parity.md, follow-up 8)
3. **The refusal checks using the new readings of a body.** *Scope: medium.* The refusal checks ask whether a rule can break a `never`, which is the core of the validator, and they read less of a body than the body questions do. Turning the readings on is a switch, but the switch changes the central verdicts, so the change is measured over every example spec first. The value grows with items 1 and 2. (notes/z3-parity-choices.md, item 1)
4. **The witness search often runs out of time on the question whether a body takes its record into another rule's condition.** *Scope: medium.* The question matters to any spec that limits a request to one record and has a rule that moves records into a condition, and there a real error becomes a notice when the search runs out of time. Since commit b8ef392 such an answer needs a run that starts with no stored records. Over 74 specs, 21 of 26 such answers became "could not tell", 20 of them at the limit of 10 seconds, in expense-reimbursement, membership and its mutants, and payments. None of these answers is part of an error that Velle reports today, because none of the specs has a limit of one record that the move breaks. A better guide for the search, or a larger limit, may recover them. (notes/validation-landscape.md, "Rule 2 for the body questions")
5. **A negative duration literal, such as `-90 seconds`.** *Scope: small.* An author can write the literal naturally. The resolver reads the literal as `0 - duration`, which neither the tableau nor the evaluator reads, so a condition such as `x == -90 seconds` stays unread and gives a notice. A spec can write `x + 90 seconds == 0 seconds` instead. Found while the difference of two date-times was built. (notes/z3-parity.md, follow-up 4)

## Not built yet, and esoteric (5)

These items concern a form that an author rarely writes, a question that no check asks, or no missing capability at all.

1. **Follow-up 7: a created record whose field is a conditional record,** such as `if note == "x" then this else none`. *Scope: medium.* One ported guard test answers "could not tell" where Velle shows an example. Under rule 2, "could not tell" is an allowed notice, and the form is unusual. (notes/z3-parity-choices.md, item 2)
2. **The guard question about a transient act can never find a run.** *Scope: small.* A transient act leaves the stored records when the commit that brings the act closes, so the test "the record still meets the condition after the transaction" never holds, and the answer is "could not tell" (loan-request, OpenLoan). Velle's V2 asks only rules on a schedule or behind `after commit`, which a transient act never sets off, so no check asks this question. Skipping the question for a transient base, as the V38 question already does, would make the answer exact. (notes/validation-landscape.md, "Rule 2 for the body questions")
3. **An advisory for a part of the spec that never matters:** a refinement that a prohibition empties and that no rule uses as a trigger, or a read that is always empty for stored records. *Scope: small.* Authors often name a bad state and forbid the state (`never SelfReferral`), so such an advisory would mostly report what the author meant. A rule that can never fire is already reported. (notes/prohibitions-by-moment.md, open decision 1)
4. **The mutant `mem-selfreferral-widened`,** whose planted bug the condition check of `--check` misses. *Scope: none here.* The refusal checks already catch the bug with the right example (notes/mutation-scorecard.md), so the spec is not accepted in silence. (notes/prohibitions-by-moment.md)
5. **Answers where this project proves more than Velle:** 31 V38 answers prove "cannot" and 18 show a confirmed example where Velle says "not proven". *Scope: none here.* These are not gaps and need no code. The fold must decide which answer Velle reports. (notes/z3-parity.md, follow-up 8)
