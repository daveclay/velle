# How often a record could come back to the same rule in Velle's example specs

**Status (2026-12-18): done.** This note records a measurement that the project owner asked for while deciding whether a record may enter the same rule twice in one request (Velle's OQ334). The hub of the discussion is notes/z3-parity.md, follow-up 9.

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
