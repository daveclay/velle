# How often a record could come back to the same rule in Velle's example specs

**Status (2026-12-18): done.** This note records a measurement that the project owner asked for while deciding whether a record may enter the same rule twice in one request (Velle's OQ334). **Decided on 2026-12-19:** the project owner rejects re-entry, so a record may not come back to a rule within one request. The work to put the rule into the language and the runtime is Velle's. The hub of the discussion is notes/z3-parity.md, follow-up 9.

## The question

The project owner's view is that a record should probably not enter the same rule's condition twice in one request, because such a loop may end only because of the data, and the validator cannot prove that the loop ends. Before deciding, the owner wanted to know how many working specs such a rule would refuse.

## What was run

For each of the 23 specs under Velle's `examples/` folder, and for the three loop examples under `examples/z3-parity/`, the measurement asked `BodyQuestions.takesOwnRecordInto(r, o.condition)` for every pair of different rules `r` and `o`, leaving out rules that fire when a record leaves a condition. An answer of CanTakeIn means that firing `r` can move `r`'s own record into `o`'s condition, and a run of the rule confirms the move. The measurement then drew a graph with an edge for each CanTakeIn answer, and a second graph with an edge for each CanTakeIn or CouldNotTell answer, and listed the cycles of both graphs. A cycle means that a record could come back to a rule that the record has already passed. The run was a throwaway test that was not committed.

## Results

- 3,440 questions: 8 CanTakeIn, 3,406 ProvenCannot, and 26 CouldNotTell. The whole run took about 1.4 seconds.
- **No Velle example spec has a cycle of CanTakeIn edges.** The 7 edges in Velle's examples are one-way steps along a pipeline: PromoteBuyer to ThankVip (loyalty), RestoreService to RenewMembership and OpenDelinquencyEpisode to OpenAccountReview (membership), ReserveStock to ReleaseStockOnExhaustion and to ShipOrder (payments), and AdjustCount to ConfirmCount (pharmacy).
- The only cycle of CanTakeIn edges is AutoApprove and Recheck in `examples/z3-parity/approval-chain-flag.velle`, the spelling of the approval chain with a flag that flips back.
- **Two Velle specs have a cycle once CouldNotTell counts as an edge, and both cycles are false.** In pharmacy, AdjustCount and ConfirmCount fire for a `CountLot` that falls in `DiscrepantCount` or `MatchingCount`. AdjustCount creates a StockAdjustment, which changes `lot.onHand`, so after the commit the same count matches, and the question answers CanTakeIn into ConfirmCount. In peptides, ApproveGreenhouseTrial and RefuseGreenhouseTrial split a `RequestGreenhouseTrial` the same way. Both `CountLot` and `RequestGreenhouseTrial` are transient acts. Velle evaluates the rules over a transient act once, at the act's own commit (checks.md, V17 and V18), so the act never enters a second rule's condition. The question does not know this yet, so the AdjustCount to ConfirmCount edge is a false edge.
- The 26 CouldNotTell answers come from body forms that the questions do not follow yet (follow-up 8): 9 from a constraint that selects from a collection, 6 from a write inside a `for each` block, 3 from a delete of another record, 1 from a `then`, and 1 from a link that may lead back to the record. The other 6 are states that the tableau could not confirm with a run.

## What the results mean

- A rule that refuses a record coming back to a rule it has passed would refuse none of Velle's example specs, provided that the question knows about transient acts. Without that fix, a rule that refuses on CouldNotTell would refuse pharmacy and peptides by mistake.
- Velle's runtime confirms the reading: `CommitProcessor.kt`, near line 129, decides a transient act's conditions only at the commit that creates the act. So `takesOwnRecordInto` now answers ProvenCannot for a transient act, in the commit "Answer that a transient act cannot be taken into another condition".
- A rule that stays in its own condition after the body (`guardOf` answers NotGuarded) is common and harmless: 111 such answers came back over the Velle example specs, many of them for the same rules in the eight versions of the billing spec, for example a rule over an input act that does not change the act. The rule fires once, because the record never enters the condition again. Only a self-loop through a field that the condition reads, as in the plain approval chain, is a re-entry concern, and Velle's V16 already refuses that case.
- The measurement covers only a rule's own record. A cycle in which a rule over a different record writes back to the first record through a link is not measured, because no question asks about that yet.

## The run after the fix for transient acts (2026-12-18)

The same 3,440 questions gave 7 CanTakeIn, 3,415 ProvenCannot, and 18 CouldNotTell. The AdjustCount to ConfirmCount edge is gone, and neither graph has a cycle in any of Velle's example specs. The only cycle left, in both graphs, is AutoApprove and Recheck in `examples/z3-parity/approval-chain-flag.velle`. So a rule that refuses a record coming back to a rule it has passed, even on CouldNotTell, would refuse none of Velle's example specs, and would refuse the flag spelling of the approval chain.

## A record pushed back by a rule over another record (2026-12-18)

The questions above cover only a rule's own record. A record R can also come back to a rule A when a later rule C fires for a different record and pushes R back. `examples/z3-parity/bill-loop.velle` shows the case: `Bill` takes an invoice out of `OpenInvoice` and creates a payment, and `Apply` fires for the payment and writes `invoice.status = "open"`, so `Bill` fires again for the same invoice, forever. Velle's validator accepts the spec, because each rule is guarded. The loop is real at runtime: `velle try` with one invoice committed as "open" stops when Velle's runtime throws "cascade depth exceeded 500 — quiescence backstop [S3]". The runtime throws the error as an uncaught exception, so `velle try` prints a stack trace in place of a report.

**How the rough count was made.** A throwaway program used the movement analysis of the refusal checks (`ProhibitionMovement.moves`). For each rule A, the program found the rules that A's commit can set off, directly or through a chain, and listed each such rule C that can move a record other than C's own into A's condition: by a write through a link, by a change that A's condition reads through another record, or by a creation that A's condition counts through a link. Rules over a transient act (108) and rules that fire when a record leaves (17) were skipped as A. The count does not check that the pushed record is the same R, so the count is an upper bound. The program's source is kept in the scratchpad of the session, not in the repository.

**Results.**

- `bill-loop` gives the one expected candidate: (Bill, Apply), a write through a link, by the path Bill to Apply.
- Velle's 23 example specs give 74 candidates: 71 from a creation and 3 from a write through a link. The 8 versions of the billing spec repeat the same 2 candidates.
- No candidate came from a change read through another record. The movement analysis gave up on two rules of pharmacy, RecordFill and RefuseFill, whose conditions have a part that the checker cannot read.

**A reading of each candidate by hand** finds none that is a real re-entry within one request:

- 66 of the creation candidates follow the guard idiom `not exists X for this` with a body that creates `X from { link: this }`. Such a creation can only take a record out of A's condition. The direction check of the refusal checks (`Polarity` in Refusals.kt) confirms that all 66 only take records out.
- 5 creation candidates can move a record in, by direction alone. In payments, RetryCharge's own order and the order of RequestInitialCharge are different orders, because one condition needs no charge attempt and the other needs at least one. TimeOutStaleAttempt can make the same order retryable again, but the rule runs on the `QuarterHourly` schedule, for an attempt older than 15 minutes, so the return happens in a later request. In payments and peptides, CloseDunningEpisode and CloseClimateExcursion fire only in a state that excludes the condition of the rule that opened the episode, so the record cannot come back without an unrelated change.
- The 3 writes through a link: in membership, `ApplyCharge` lowers `member.balance`. A lower balance can put a different member into `Delinquent where not suspended`, but the member that SuspendDelinquents fired for is already suspended. A lower balance can only take a member out of `Member where suspended and balance >= 0`. Both rules also run on the Nightly schedule, and ApplyCharge runs after commit, so neither chain stays within one request. The third write is the one in `bill-loop`.

**What the results mean.** In Velle's examples, the blind spot of the own-record questions is empty: no record comes back to a rule through another record within one request. A precise question would need two things that the rough count lacks: the direction of each move, which the refusal checks already compute, and a check that the pushed record is the same record that A fired for, such as the invoice that `Apply` reaches through `invoice`. The second is the larger piece of work.
