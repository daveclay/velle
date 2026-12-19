# Every open follow-up, in one list

**Status (2026-12-19): in progress.** This list counts every item that is still open across the notes, sorted by who or what each item waits on. Each item points to the note that holds its full record. When an item opens or closes anywhere, this list changes in the same commit.

## The count

| Group | Open items |
|---|---|
| Waiting on a decision by the project owner | 5 |
| Ready to build here, with no decision needed | 5 |
| Waiting for the fold into Velle, or Velle's own work | 7 |
| Recorded but not planned, because no spec needs them | 5 |
| **Total open** | **22** |

The list includes every item of notes/z3-parity-choices.md that is still open. Only item 2 of that note waits (follow-up 7, below). The second half of item 1, the refusal checks using the new readings of a body, is under "Recorded but not planned". Items 3, 4, and 5 are decided.

Closed so far in the discussion about replacing Z3: the 12 steps of the plan, and follow-ups 1, 2, 3, 5, 6, 8 (for Velle's example specs), 10, 12, and 13 of notes/z3-parity.md, with the main part of follow-up 4.

## Waiting on a decision by the project owner (5)

1. **Follow-up 15: close or build the check for a `never` whose `where` part always holds.** The check would bring back one explanation that follow-up 13 lost, in one mutant spec, whose bug `--refusals` still reports as an error. The recommendation is to close the item. (notes/z3-parity.md, follow-up 15)
2. **Follow-up 7: a created record whose field is a conditional record.** One ported guard test answers "could not tell" where Velle shows an example. (notes/z3-parity-choices.md, item 2)
3. **Whether a record may enter the same rule twice in one request (Velle's OQ334).** The measurements found no such loop in Velle's example specs. The rest of follow-up 9, the proof that a round of a loop repeats, depends on this decision. (notes/z3-parity.md, follow-up 9; notes/reentry-measurement.md)
4. **Follow-up 11: the loop through another record (`bill-loop`).** The item is parked for the project owner to revisit. (notes/z3-parity.md, follow-up 11)
5. **Nine small conventions of the prohibitions by moment.** Examples are which moment an `after commit` rule uses and how a rule that names both a commit and a schedule is reported. Most follow the refusal checks, and none changes a verdict in any spec. The project owner can confirm the conventions as a group or change any of them. (notes/prohibitions-by-moment.md, "Open decisions")

## Ready to build here, with no decision needed (5)

1. **Follow-up 16: name the moment in the public interface.** `Moment` (`Anytime`, `DuringTransaction`, `AtRest`, `AtArrival`) replaces `ProhibitionUse`, the flag becomes `--moment`, and the enum in `CheckByMoment.kt` gets a name that says the kind of use. Decided on 2026-12-19. No behaviour changes. (notes/z3-parity.md, follow-up 16)
2. **Follow-up 14: two forms where the tableau shows no example and Velle does.** The forms are `tags is empty` or `tags contains "x"` on a field that holds many plain values, and a time of day compared with a text. V18, V40, and V38 need the example for their messages. (notes/z3-parity.md, follow-up 14)
3. **The rest of follow-up 4: a date-time minus a date-time.** Velle cuts the difference toward zero, to whole seconds. Exact parity needs a fact like the one for `weeks`, and the difference matters only for date-times with fractions of a second. (notes/z3-parity.md, follow-up 4)
4. **The rest of follow-up 9: `createsInto` reads fewer body forms than the other two body questions.** A creation inside a `for each` block and the short creation `Shape for x` still answer "could not tell" there. (notes/z3-parity.md, follow-up 9)
5. **The parts of the inventory that were not measured.** These are the gate findings of V5 and V27, the delete-reach questions for write sites, and V40 asked with Velle's own choice of prohibitions. (notes/z3-parity-inventory.md, "What this comparison did not settle")

## Waiting for the fold into Velle, or Velle's own work (7)

1. **V16's graph of rules.** The questions that would give V16 its edges are built here (`guardOf`, `takesOwnRecordInto`, `createsInto`), but the graph and the search for cycles belong to Velle. (notes/z3-parity.md, follow-up 9; notes/z3-parity-inventory.md)
2. **V38 as a whole check.** The question is ready here, and the check around the question is Velle's. (notes/z3-parity-inventory.md, question 4)
3. **The four questions behind V10's proofs and the wording of its messages.** The refusal checks replace V10's three proofs with one tree, so dropping those questions is a change to V10. (notes/z3-parity-inventory.md, questions 6 to 9)
4. **V41, compared check against check.** No one-for-one comparison exists. (notes/z3-parity-inventory.md, question 10)
5. **One judge of a solver's example.** Velle reports a fault in Velle (V9) when the runtime disagrees with an example, and this project shows the same event only with `--cross-check`. (notes/z3-parity-inventory.md, gaps)
6. **Velle's older copy of this code** in `velle.conditionsolver`, which Velle's validator does not call. (notes/z3-parity-inventory.md, gaps)
7. **Velle's runtime throws the cascade limit (S3) as an uncaught exception,** so `velle try` prints a stack trace in place of a report. (notes/z3-parity.md, follow-up 11)

## Recorded but not planned, because no spec needs them (5)

1. **Body forms that the body questions still do not read:** a write inside a `for each` block, a write through a filtered left side, `then`, a delete of another record, and a `latest` over a collection that the rule adds to. No example spec uses them. (notes/z3-parity.md, follow-up 8)
2. **The refusal checks using the new readings of a body.** The body questions read more of a body than the refusal checks do. Turning the readings on for the refusal checks is a separate choice, to be measured first. (notes/z3-parity-choices.md, item 1)
3. **An advisory for text that never matters:** a rule that can never fire, or a read that is always empty for stored records. (notes/prohibitions-by-moment.md, open decision 1)
4. **The mutant `mem-selfreferral-widened`,** whose planted bug `--check` missed before follow-up 13 and still misses. (notes/prohibitions-by-moment.md)
5. **Answers where this project proves more than Velle:** 31 V38 answers prove "cannot" and 18 show a confirmed example where Velle says "not proven". These are not gaps, but the fold must decide which answer Velle reports. (notes/z3-parity.md, follow-up 8)
