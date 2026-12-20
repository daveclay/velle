# Every open follow-up, in one list

**Status (2026-12-19): in progress.** This list counts every item that is still open across the notes, sorted by who or what each item waits on. Each item points to the note that holds its full record. When an item opens or closes anywhere, this list changes in the same commit.

## The count

| Group | Open items |
|---|---|
| Waiting on a decision by the project owner | 0 |
| Ready to build here, with no decision needed | 0 |
| Waiting for the fold into Velle, or Velle's own work | 9 |
| Recorded but not planned, because no spec needs them | 10 |
| **Total open** | **19** |

The list includes every item of notes/z3-parity-choices.md that is still open. Item 2 of that note (follow-up 7) is under "Recorded but not planned" since 2026-12-19. The second half of item 1, the refusal checks using the new readings of a body, is under "Recorded but not planned". Items 3, 4, and 5 are decided.

Built on 2026-12-19: the body questions ask at the moment of the rule (commit f15a4cb), and each "can" answer of the body questions needs a run that starts with no stored records (commit b8ef392). Decided on 2026-12-19: OQ334 (a record may not come back to a rule within one request). Closed on 2026-12-19 by the two rules of notes/validation-landscape.md: the rules themselves (confirmed), and the nine conventions of notes/prohibitions-by-moment.md (confirmed as a group). Closed so far in the discussion about replacing Z3: the 12 steps of the plan, and follow-ups 1, 2, 3, 4, 5, 6, 8 (for Velle's example specs), 10, 12, 13, 14, 15, and 16 of notes/z3-parity.md.

## Waiting on a decision by the project owner (0)

Nothing waits on the project owner.

## Ready to build here, with no decision needed (0)

Nothing is ready to build here without a decision.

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

## Recorded but not planned, because no spec needs them (10)

1. **Body forms that the body questions still do not read:** a write inside a `for each` block, a write through a filtered left side, `then`, a delete of another record, and a `latest` over a collection that the rule adds to. No example spec uses them. (notes/z3-parity.md, follow-up 8)
2. **The refusal checks using the new readings of a body.** The body questions read more of a body than the refusal checks do. Turning the readings on for the refusal checks is a separate choice, to be measured first. (notes/z3-parity-choices.md, item 1)
3. **An advisory for a part of the spec that never matters:** a refinement that a prohibition empties and that no rule uses as a trigger, or a read that is always empty for stored records. (notes/prohibitions-by-moment.md, open decision 1)
4. **The mutant `mem-selfreferral-widened`,** whose planted bug `--check` missed before follow-up 13 and still misses. (notes/prohibitions-by-moment.md)
5. **Answers where this project proves more than Velle:** 31 V38 answers prove "cannot" and 18 show a confirmed example where Velle says "not proven". These are not gaps, but the fold must decide which answer Velle reports. (notes/z3-parity.md, follow-up 8)
6. **A negative duration literal, such as `-90 seconds`.** The resolver reads the literal as `0 - duration`, which neither the tableau nor the evaluator reads, so a condition such as `x == -90 seconds` stays unread. No example spec writes one; a spec can write `x + 90 seconds == 0 seconds` instead. Found while the difference of two date-times was built. (notes/z3-parity.md, follow-up 4)
7. **The rest of follow-up 9: a creation inside a `for each` block answers "could not tell" in `createsInto`.** The short creation `Shape for x` is read since 2026-12-19. The loop creation needs a reading of the loop variable in `BodyEffects.effectsOf` and a run of a block that has elements in `TransactionRun`, both shared with the refusal checks, so the item stays open and no example spec needs the form. (notes/z3-parity.md, follow-up 9) Moved here on 2026-12-19: the reading needs new code in the effects and the run that the refusal checks share, and no example spec creates inside a block into a condition that a rule waits for.
8. **Follow-up 7: a created record whose field is a conditional record.** One ported guard test answers "could not tell" where Velle shows an example. Under rule 2 of notes/validation-landscape.md, "could not tell" is an allowed notice, and no example spec has the form. Moved here from the owner's decisions on 2026-12-19. (notes/z3-parity-choices.md, item 2)
9. **The witness search often runs out of time on the question whether a body takes its record into another rule's condition.** Since commit b8ef392 such an answer needs a run that starts with no stored records. Over 74 specs, 21 of 26 such answers became "could not tell", 20 of them at the limit of 10 seconds, in expense-reimbursement, membership and its mutants, and payments. None of these answers is part of an error that Velle reports today, because none of the specs has a limit of one record that the move breaks, so no error is lost. A larger limit or a better guide for the search may recover them. (notes/validation-landscape.md, "Rule 2 for the body questions")
10. **The guard question about a transient act can never find a run.** A transient act leaves the stored records when the commit that brings the act closes, so the test "the record still meets the condition after the transaction" never holds, and the answer is "could not tell" (loan-request, OpenLoan). Velle's V2 asks only rules on a schedule or behind `after commit`, which a transient act never sets off, so no check asks this question. Skipping the question for a transient base, as the V38 question already does, would make the answer exact. (notes/validation-landscape.md, "Rule 2 for the body questions")
