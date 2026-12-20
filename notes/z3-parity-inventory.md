# Every question Velle asks Z3, and what answers it here

**Status (2026-12-18): done.** The inventory covers all ten questions of Velle's `ConditionProver`, and the comparison is measured for the six that this project can answer one for one or through an adapter. The closing section lists the gaps found and the questions that should wait until the validator is folded into Velle. On 2026-12-19 the three parts that the first measurement had left out (the gate findings of V5 and V27, the reach questions of the write sites, and V40 with Velle's own choice of prohibitions) were measured and added to questions 1 and 2.

The brief in notes/z3-parity-brief.md said that "the comparison that will list every gap is not built yet". This note is that comparison. The hub of the discussion is notes/z3-parity.md, which lists the four gaps that the brief named and the follow-ups found while closing them. This note adds the other half: for each question that Velle's checks ask the solver, the note records which checks ask the question, what the question means, how much of the work around the question belongs to Velle and not to Z3, which code here answers the same matter, and how often the two answers agree on real specs.

## How the comparison was made

Every question that Velle sends to Z3 goes through the ten public methods of `ConditionProver` (`compiler/src/main/kotlin/velle/translation/ConditionProver.kt`). A search of Velle's main source found no other caller of the solver. `Validator.kt` and `StateFlowGen.kt` only create a `ConditionProver` and call its methods, and `translation/AnswerInWords.kt` only turns the answers into words. The list in the request is therefore complete.

The measurements come from a throwaway test, `ParityHarness.kt`, which was copied into `src/test` while the test ran and removed afterwards. The file is kept at `/private/tmp/claude-503/s/858817918762/scratchpad/parity/ParityHarness.kt`, and the raw outputs are in `/private/tmp/claude-503/s/858817918762/scratchpad/parity/out/`. The test builds each question the way Velle's checks build the question, asks Velle's prover, asks the counterpart here, and counts the pairs of answers. Four sets of specs were used:

- the 23 example specs of Velle (the main set, because these specs are what Velle must keep accepting);
- the 11 specs in `examples/z3-parity/`, which were written to hold the forms that Z3 reads and the tableau did not;
- the 18 specs in `examples/`;
- the 22 specs in `mutants/`, each with one realistic bug.

The whole run takes about a minute. Nothing was sampled. One note on fairness applies to every number below: Velle's `canAllHold` states no prohibition about the record that the question names (`ConditionQuestions.canAllHold` passes only the facts of the translation to the solver), while `Tableau` assumes every readable prohibition by default (`ProhibitionUse.ALL`). The like-for-like setting is `ProhibitionUse.OFF`, and the tables use that setting unless they say otherwise. The difference is a gap of its own and is listed at the end.

## The three classes

Class A means that the question stands alone: a condition question over one record, or a question about what a rule does, that this project answers with the same inputs and the same three-way answer, so the two answers can be compared one for one now. Class B means that the matching code here answers a broader or differently shaped question, usually a whole check, so a comparison needs an adapter or has to be made at the level of the check. Class C means that the question only makes sense inside the surrounding Velle check: the rows that the question follows, the wording that the question feeds, or the graph that decides what is asked. These are best tackled after the validator is folded into Velle, where the two projects can share the code that chooses the questions.

## The ten questions at a glance

| Question | Checks that ask | Class | Measured |
|---|---|---|---|
| `canAllHold` | V39, V1, V15, V23, V38 (first case), V5, V25, V27, V28, A6, the state diagrams | A | yes, 5,199 questions, plus 30 questions of V5's write sites and the gate findings of 46 pairs |
| `coverEvery` | V40, V18, the state diagrams | A | yes, inside the 5,199, and 168 V40 questions with Velle's own choice of prohibitions |
| `leavesItsCondition` | V2, V4, V8, V16, A4 | A (the question), C (the V16 graph) | yes, 44 rules of the examples |
| `canTakeItsOwnRecordInto` | V38 (second case), A13 | A (the question), C (the check) | yes, 7,636 questions of the examples |
| `keepsTheProhibition` | V10, V26, V29, A12, and the wording of all four | B | yes, by an adapter, 1,417 pairs |
| `everyFiringLeavesItsRecordForbidden` | the wording of V10, V26, V29 | C | no |
| `everyFiringLeavesTheRecordsPointingAtItForbidden` | the wording of V10, V26, V29 | C | no |
| `everyRecordLeftForbiddenEnters` | V10 (kept where the transaction closes) | C | no |
| `takesItsRecordOut` | V10 (kept where the transaction closes) | C | no |
| `firingsAgainstTheProhibition` | V41 | B | at the level of the check |

## 1. `canAllHold(base, conditions)`

**Which checks ask it.** V39 asks the question for the condition of each refinement and of each rule, once for each base shape (`validation/ContradictingStatementsCheck.kt`). V1, V15, V23, and the first case of V38 ask whether two rules can fire for one record at one commit, through `firingTogether` in `validation/RuleDisjointness.kt`, which `OneWriterCheck`, `CoFiring`, `DeleteStatementChecks`, and `OneRecordLimitCheck` all call. V5, V25, V27, V28, and A6 ask whether a delete can reach a member of a refinement, through `ruleReaching` in `validation/DeleteScope.kt`. The diagrams in `StateFlowGen.kt` ask whether two refinements exclude each other.

**What the question means.** Can one record of the base shape meet every condition at once? "Proven" says that no record can, and "shown wrong" says that a record can and that Velle's own runtime confirmed an example. Anything else is "not proven".

**What Velle's own logic adds.** Velle chooses what to ask: only pairs of rules over the same base shapes, and only after cheaper filters (`canShareCommit`, `canCoFire`, `enterLeaveExclusive`) have not already settled the pair. Velle swaps a condition for its negation when one rule enters and the other leaves. Velle asks once for each base shape and stops at the first base that is not proven. A V39 error needs the answer "proven", whereas the V1 and V38 messages need the example of "shown wrong". The check also skips a spec that another check already refuses.

**The counterpart here.** `Tableau.canAllHold(subjectShape, parts)` answers the same question. The answers map as follows: Contradictory is "proven", Possible is "shown wrong", and NoClashFound or CouldNotTell is "not proven". A Possible verdict rests on an example that this project's evaluator accepts, where Velle's example is replayed through Velle's runtime.

**Class A.** The tableau takes the same inputs and gives a three-way answer.

**Measured.** The table counts the pairs of answers with `ProhibitionUse.OFF`.

| Set of specs | Questions | Both prove | Both show an example | Neither settles | Here proves, Velle does not | Here shows an example, Velle does not prove | Velle shows an example, here could not tell | Velle proves, here could not tell | Wrong direction |
|---|---|---|---|---|---|---|---|---|---|
| Velle's 23 examples | 1,731 | 265 | 746 | 35 | 26 | 646 | 10 | 0 | 0 |
| `examples/z3-parity/` | 168 | 83 | 18 | 2 | 7 | 4 | 54 | 0 | 0 |
| `examples/` | 95 | 12 | 80 | 0 | 0 | 3 | 0 | 0 | 0 |
| `mutants/` | 3,205 | 428 | 1,699 | 54 | 16 | 1,008 | 0 | 0 | 0 |

Three further delete-reach questions on Velle's examples (rule `ApplyCancel` in the peptides spec) could not be asked, because the tableau throws; see the gaps.

On Velle's examples the questions split by kind as follows: 273 refinements asked whether they are empty (V39), 242 rule conditions, 158 pairs of rules, 443 pairs of refinements for "exclusive" and 443 for "cover", 69 for V40, 84 for V18, and 19 for deletes. The tableau proves every one of the 265 questions that Z3 proves, so no spec that Velle accepts through a proof would lose that proof. The questions that Z3 leaves unproven are mostly those that read a `sum`, an `exists`, a `count`, or a collection, which Velle's translation treats as unknown values: the tableau shows an example for 646 of them, and for 26 the tableau proves a clash that Z3 could not see. The reasons that Velle gives for its unproven answers are a `sum`, an `exists`, a `count`, or a collection test that the translation leaves as an unknown value. Two typical cases are a union (the tableau knows that a record of `Origin` has exactly one of the shapes, which Z3 does not know) and a count of related records (the tableau sees that a `ChargeAttempt` with no `ChargeResponse` cannot be the same record as one that has a `ChargeResponse`, where Z3 treats the count as an unknown).

The tableau is less decisive than Velle in 6 questions of Velle's examples and in 54 of the z3-parity specs. None of the 60 is a wrong answer. (When the harness first measured this, the counts were 10 and 54. Follow-up 14 of notes/z3-parity.md then taught the tableau two forms, `tags is empty` and `tags contains "honors"` over a field that holds several plain texts, and a time of day compared with a text such as `startsAt < "09:00"`, which removed 4 questions of Velle's examples: the refinements `Untagged` and `EarlyCourse` (V39), the cover question `Overloaded or Honors`, and the exclusive pair `ShortCourse` and `EarlyCourse`. The pair `Untagged` and `Honors` also became `Contradictory`, where Velle says "not proven".) In each of the 60 Velle shows an example and the tableau does not reach a checked example, because the condition holds a form that the tableau reads only as an unknown value: `length(this.body) >= 40`, a `matches` pattern built from pieces (`"^${prefix}-${skuPattern}$"`), a negated blank test (`not (code is blank)`), `lowercase(code) != "A"`, a joined text compared with another joined text, and `quantity * price > 0`. These matter only where Velle's message needs the example. V18 and V40 print one, and V38 turns "not proven without an example" into an advisory.

**Wrong-direction cases.** With `ProhibitionUse.OFF` there are none in any of the 5,199 questions. With the default setting `ProhibitionUse.ALL`, the tableau proves some conditions empty that Velle shows an example for, because the tableau assumes a prohibition that Velle's question does not assume. That is a different question and not a defect, but a caller that passed the default would change Velle's verdicts. There are 53 such cases: 4 in Velle's examples, 16 in `examples/`, 33 in `mutants/`, and none in the z3-parity specs. All 4 of Velle's are in `membership/membership.velle`, where the prohibition is `never SelfReferral`, so the refinement `SelfReferral` becomes empty, and so does each pair that names `SelfReferral`:

1. V39, refinement `SelfReferral` over `Member`. Velle shows a member whose `referredBy` is the member itself. The tableau says: "this must be a SelfReferral (from part 1), and must not be one (from the prohibition 1: never SelfReferral)".
2. Exclusive pair `SelfReferral` and `ActiveMember`. Velle shows a self-referred member with `suspended` false. The tableau gives the same clash.
3. Exclusive pair `SelfReferral` and `Delinquent`. Velle shows a self-referred member with balance -1. The tableau gives the same clash.
4. Exclusive pair `SelfReferral` and `DeepDelinquent`. Velle shows a self-referred member with balance -101. The tableau gives the same clash.

The other 49 cases have one of two shapes. In the first, a refinement is empty because a `never` forbids the same condition (`SuspendedInGoodStanding`, `PaidUnsettled`, `Overdrawn`, `PastLimit`, `OverQuota`, `Reinstatable`, `OutrankedParent`, `StandingBooking`, and the same `SelfReferral` pair in the seven mutants of the membership spec). In the second, a rule is empty for the same reason. They are all in the raw output file `canAllHold-all2.txt`.

### The reach questions of V5's write sites

The first harness asked the delete-reach questions only for the delete sites of the examples. V5 asks the same form of question for each assignment to a field that a `frozen` clause names: `checkFrozenWrite` in `validation/FreezeCheck.kt` calls `ruleReaching` (`validation/DeleteScope.kt`, lines 46 to 60) for the record that the assignment writes, with the refinement that freezes the field. The harness (`ParityUnmeasured.kt`, test `writeSites`) copies that choice: the assignments that sit directly in a rule body (the logic of `resolveWrite` in `Writes.kt`, lines 25 to 48), the refinements whose `frozen` clause names the field (or every stored field for a bare `frozen`, `FreezeCheck.kt` lines 8 to 19), the written record as `this` or as the path without its last name, and one question for each base shape of the rule's condition. The replica of the list of writes does not read the assignments inside `for each` blocks, which Velle's list adds through `blockWrites`. The count of questions equals the count of V5 pairs that the gate comparison below found on both sides (14 in Velle's examples, 1 in `examples/`, 15 in the mutants), so no write was missed in these sets.

| Set of specs | Questions | Both prove | Both show an example | Neither settles | Here proves, Velle does not | Here shows an example, Velle does not prove | Velle shows an example, here could not tell | Velle proves, here could not tell | Wrong direction |
|---|---|---|---|---|---|---|---|---|---|
| Velle's 23 examples | 14 | 14 | 0 | 0 | 0 | 0 | 0 | 0 | 0 |
| `examples/z3-parity/` | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 |
| `examples/` | 1 | 0 | 1 | 0 | 0 | 0 | 0 | 0 | 0 |
| `mutants/` | 15 | 15 | 0 | 0 | 0 | 0 | 0 | 0 | 0 |

The counts are the same with `ProhibitionUse.OFF` and with the default. The one question of `examples/` is the write of `total` in `invoice-void-frozen.velle`: both sides show a voided invoice that is also issued. Only 30 questions exist because few specs freeze a field. The check at the level of the gate (next section) shows what the default of the tableau adds on top of this question.

### The gate findings against V5 and V27

V5 (a write to a field that a `frozen` refinement names) and V27 (a delete of a record that an `undeletable` refinement covers) both ask the reach question above and turn anything but "proven" into an error. Velle's message says "it can write one that is a member, for example when the rule fires for ..." when the answer is "shown wrong", and "the compiler cannot prove it never writes one that is a member" otherwise. The counterpart here is the gate section of the refusal report (`Refusals.gateFindings`, `tableau/WriteGates.kt`, the section "Writes that an `undeletable` or `frozen` refinement forbids" of the README). The checker asks the same pairs, one for each write (or delete) and each gate that applies to the written record's shape, with the trigger of the rule and the membership of the record in the refinement. The checker differs from Velle's question in two ways. First, the checker reads the state with the prohibitions that hold before the commit and with the facts that the rules prove (`InvariantFacts`). Second, the finding is an error only when a witness search finds a sequence of transactions from empty books in which the rule fires on a member, and otherwise the finding is "could not tell" or "safe".

The harness (test `gates`) runs Velle's `Validator`, reads the V5 and V27 diagnostics, runs `Refusals` as the command `--check` runs the refusal checks (`readHeld = true`, the default witness search, the default search for facts), and matches each pair by the rule, the field (or the deleted record), and the refinement. When Velle gives no diagnostic for a pair, the pair counts as "proven".

| Set of specs | Pairs asked here | Both say safe | Both give an error | Here proves safe, Velle gives an error without an example | Velle proves, here gives an error or could not tell | Velle gives an error, here could not tell | Velle gives an error, here has no pair | Wrong direction |
|---|---|---|---|---|---|---|---|---|
| Velle's 23 examples (14 V5, 5 V27) | 19 | 19 | 0 | 0 | 0 | 0 | 0 | 0 |
| `examples/z3-parity/` | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 |
| `examples/` (1 V5, 1 V27) | 2 | 0 | 0 | 0 | 0 | 0 | 0 | 2 |
| `mutants/` (15 V5, 10 V27) | 25 | 24 | 1 | 0 | 0 | 0 | 0 | 0 |

Neither side gives an error on Velle's examples, and neither side gives a notice about a gate there (the advisory A2 for a gate that no write can trip does not appear in any of the four sets). The one error that both sides give is the V27 error of `mutants/moderation/mod-sweep-all-listings.velle`, rule `SweepOrphanedDrafts`: Velle shows an example and the checker finds a witness.

**The two wrong-direction cases.** Both are specs of `examples/` that were written to be valid, and Velle refuses both of them.

1. `examples/invoice-void-frozen.velle`, V5, rule `ZeroVoided` writes `total`, which `IssuedInvoice` freezes. Velle shows an invoice that is both voided and issued, so the rule writes a frozen field. The checker says safe.
2. `examples/listing-rejected-sweep.velle`, V27, rule `SweepRejected` deletes `this`, and `PublishedListing` is `undeletable`. Velle shows a listing that is both rejected and published. The checker says safe.

The cause is the same in both. The state that Velle shows meets the shapes and the conditions, and no sequence of acts can produce the state: a refusal turns away the act that would make a voided invoice issued (and the act that would make an issued invoice voided), and likewise for the listing. The checker proves that fact by induction over the transactions (`InvariantFacts`) and so proves the rule safe. Velle's question never reads a fact about reachable states, so the question shows the impossible record and V5 and V27 report an error. When the search for facts is turned off in the harness, the checker's answer for both pairs becomes "could not tell", marked as a suspected error, so the difference comes from the facts and not from the witness search. The two specs are therefore specs that the checker accepts and Velle refuses, which is the opposite of a missed error. Whether Velle should accept them is a decision for the fold (gap 7 below).

## 2. `coverEvery(base, conditions)`

**Which checks ask it.** V40 asks whether every request to an act meets one of the prohibitions that are checked at the act's own commit (`ContradictingStatementsCheck.kt`). V18 asks whether the rules and prohibitions over a transient act answer every request (`TransientActChecks.kt`). The diagrams ask whether two refinements split their shape (`StateFlowGen.kt`).

**What the question means.** Does every record of the base shape meet at least one of the conditions? Velle asks "can a record meet none of them?" through `canAllHold` with each condition negated, so that "proven" means every record meets one.

**What Velle's own logic adds.** V40 needs the list of prohibitions checked at the door (`Validator.doorNevers`), which comes from Velle's analysis of when each prohibition is read. V18 needs the list of handlers: the rules over the act or over a shape that the act takes with `is`, and the prohibitions over the act, with a shortcut when one of them is bare. V40 turns only "proven" into an error, and V18 turns anything but "proven" into an error with an example or a reason.

**The counterpart here.** There is no method of this name. The same answer comes from `Tableau.canAllHold` with each part negated (`normalize(Not(part))`). The negation must be normalized first: the first run of the harness passed the raw `Not`, and 68 V40 questions came out as "could not tell" for that reason alone, which the corrected run removed.

**Class A.** The question is a condition question.

**Measured.** The harness asked V18 exactly as Velle asks and V40 with every prohibition over the act, which is a superset of the prohibitions checked at the door. On Velle's examples V18 was asked 84 times, and both sides prove all 84. V40 was asked 69 times: both show an example in 46, here shows an example and Velle does not in 20, and neither settles 3. The diagram's "cover" question appears in the table of the first question. Nothing is wrong in either direction.

**V40 with Velle's own choice of prohibitions.** The numbers above used every prohibition over the act. Velle takes only the prohibitions that are checked at the act's own commit, `Validator.doorNevers` (`Validator.kt`, line 208, which `DoorSet.kt` lines 38 to 41 computes: a prohibition over requests only, or a prohibition that reads nothing that any rule writes, creates, or deletes). The set is a public property of `Validator`, so the harness (test `v40`) reads `Validator(model).doorNevers` directly and asks `coverEvery(act, door prohibitions over the act)` exactly as `checkSomeRequestIsAccepted` does (`ContradictingStatementsCheck.kt`, lines 69 to 77), for each act in `model.exposed` that has at least one door prohibition. The harness does not reproduce the rule that the check is skipped for a spec that another check refuses. The tableau side negates and normalizes each part and asks `canAllHold`.

| Set of specs | Questions | Both prove | Both show an example | Neither settles | Here proves, Velle does not | Here shows an example, Velle does not prove | Velle shows an example, here could not tell | Velle proves, here could not tell | Wrong direction |
|---|---|---|---|---|---|---|---|---|---|
| Velle's 23 examples | 61 | 0 | 39 | 3 | 0 | 19 | 0 | 0 | 0 |
| `examples/z3-parity/` | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 |
| `examples/` | 14 | 0 | 14 | 0 | 0 | 0 | 0 | 0 | 0 |
| `mutants/` | 93 | 0 | 81 | 2 | 0 | 10 | 0 | 0 | 0 |

With the default prohibition setting of the tableau the counts are the same. On Velle's examples the choice of prohibitions changes the set of questions from 69 to 61 (eight acts have no prohibition checked at the door), and the split changes from 46, 20, and 3 to 39, 19, and 3. No question in any set is proven by either side, so no spec gets a V40 error from either side. The 19 questions where the tableau shows an example and Velle does not prove have two causes. In 11 (the acts `LineItem` and `SubmitPayment` in the billing spec and its six changed copies) Velle's solver found a model but the prover could not build a record from the value (`ExampleNotBuilt`: "the value the prover chose for LineItem.price is not one the field can hold"). In 8 the translation leaves a `count`, an `exists`, or a union of shapes as an unknown value (the `orders`, `peptides`, `pharmacy`, `platelayout`, `vendors`, and `gallery` specs). The 3 questions that neither side settles hold `is held` (`moderation`), the length of a text (`orders`), or a union with a `sum` and an `exists` (`batches`). The 10 questions of the mutants where the tableau is ahead repeat the pharmacy and vendors causes.

## 3. `leavesItsCondition(rule)`

**Which checks ask it.** V2 (a rule that fires again and whose condition has a `not` part must take its record out of the condition), V4 (the guard of a rule behind `after commit`), V8 (a value that a rule computes from its own value), V16 (a cycle of rules must be broken by a guard), and A4 (a partition that drifts). The callers are `GuardChecks.kt`, `FoldCheck.kt`, `QuiescenceCheck.kt`, and `DriftPartitionAdvisory.kt`, which all read the one answer through `isGuarded`.

**What the question means.** The rule's condition held for its record before the body, the body committed, and the record was not deleted. Can the condition still hold afterwards? "Proven" says that firing takes the record out of its condition.

**What Velle's own logic adds.** Velle decides which rules are asked: V2 asks only a rule that fires after a commit or on a schedule, has a `not` part in its condition, and does not fire on leaving. V4 and V2 change their wording depending on whether the other applies. V16 builds its own graph: `possibleCommits` and `affects` find the commits that each rule's body can produce and the rules whose conditions those commits can enter, and `cyclesIn` finds the cycles. A cycle is accepted when some rule on the cycle is guarded. None of that graph exists here.

**The counterpart here.** `BodyQuestions.guardOf(rule)` is the same question, with the same default of assuming no prohibition. A second function, `createsInto`, answers a question that Velle's V16 does not ask yet but needs: can a record that a body creates enter the condition of a rule (follow-up 9 of notes/z3-parity.md).

**Class A for the question, C for the V16 graph.** The graph and the cycle search are Velle's logic, and the guard question is only one test inside the check.

**Measured.** On Velle's examples the question was asked of the 44 rules that fire again: 41 are guarded on both sides, and 3 are not guarded on both sides. On the examples of this project, 4 of 4 agree, and on the mutants 107 of 107 agree (87 guarded, 20 not guarded). No gap and no wrong answer. The existing comparison in notes/z3-parity.md (follow-up 8) reported the same 41 and 3, and this run reproduces the numbers.

## 4. `canTakeItsOwnRecordInto(rule, entered, chosenWith)`

**Which checks ask it.** The second case of V38, and A13 when the answer is "could not tell" (`OneRecordLimitCheck.kt`, function `firstThatTakesItsRecordIn`).

**What the question means.** The rule fired for its record. The record was outside the condition of the creating rule `entered` before the body (and, when `chosenWith` is given, inside the condition of that rule). Can the same record be inside `entered` afterwards? "Proven" says no.

**What Velle's own logic adds.** A large part of V38. Velle finds the declared limit of one record by the spelling that V12 accepts, finds the creating rules, finds the rules that can be chosen at the same commit as a creating rule (`canCoFire`), follows the rules that run in turn from each such rule (`rulesThatRunFrom`), asks the question for each of those rules and each creating rule, and builds a message that gives one fix for each rule. Velle turns "not proven" into an error and "could not tell" into A13.

**The counterpart here.** `BodyQuestions.takesOwnRecordInto(rule, condition, chosenWith)`, which shares its machinery with `guardOf`. The answers `ProvenCannot`, `CanTakeIn(example)`, and `CouldNotTell(reason)` match "proven", "not proven with a confirmed example", and "could not tell". Velle's "not proven" has no confirmed example, so Velle's error is here a `CouldNotTell`, which Velle would show as A13.

**Class A for the question, C for the check.** The question compares one for one. The V38 check that surrounds the question is Velle's own and stays in Velle.

**Measured.** The harness asks every pair of rules that fire on entering, plus the pairs with a third rule chosen at the same commit. That is a superset of what V38 asks, because V38 asks only creating rules as `entered`. On Velle's examples, 7,636 questions give 7,587 where both prove "cannot", 31 where Velle does not prove and the tableau proves "cannot", and 18 where Velle does not prove and the tableau shows an example that the concrete run confirms. There is no case where Velle proves and the tableau could not tell, and none where the two disagree in direction. The mutants give 23,146 questions with no gap and no wrong answer.

## 5. `keepsTheProhibition(rule, never, moment, assumed)`

**Which checks ask it.** V10 (`NeverObligationCheck.kt`), V26 (`NeverInductionChecks.checkNeverDeleters`), V29 (`checkUncalledCreations`), and the A12 advisory that follows them. `ProblemOfAFiring.kt` asks the question five more times to build the message.

**What the question means.** The prohibitions in `assumed` held before the body. The body committed. Can a record that `never` forbids exist afterwards? "Proven" says that the single firing keeps the prohibition.

**What Velle's own logic adds.** Most of the work. Velle asks only about a rule that fires without a request (on a schedule or after a commit) and writes, deletes, or creates something that the prohibition reads. Velle builds the `assumed` list (every prohibition over stored records that reads no clock, and no refusal), accepts a creating rule that keeps a limit of one record by the way the rule is written, and gives a rule a second chance through the three proofs of "kept where the transaction closes" (questions 8 and 9). The message names the records that are the problem in the author's words (questions 6 and 7).

**The counterpart here.** `Refusals.run` returns one finding for each rule and each constraint that the rule moves. The finding answers a broader question: the same rule and constraint, but over the whole transaction, with the rules that the commit sets off, with the bounds and facts that the rules keep, and with the witness search that decides whether an error stays an error. The finding kinds correspond roughly as follows: SAFE to "proven", ERROR, SCHEDULED_ERROR, and REFUSED_AT_END to "a firing leaves a forbidden record", and COULD_NOT_TELL to "not proven".

**Class B.** The matching code is a whole check, not a question.

**Measured.** An adapter asked Velle's question for every rule that fires without a request and every prohibition that is neither a refusal nor a reader of the clock, and looked up the findings of `Refusals` for the same pair. The tableau ran without the witness search and without the search for facts, so the comparison is between one firing and the first answer of the tableau. On Velle's examples, 318 pairs were asked. Velle keeps the prohibition in all 318, and the tableau finds no firing that breaks the prohibition (3 SAFE, 315 pairs where no write moves the constraint). On `examples/`, 11 pairs were asked, and on `mutants/`, 1,088.

Four pairs differ in direction, and each has a reason that comes from the extra reach of `Refusals`:

1. `examples/meter-allowance-trim.velle`, rule `Trim` against `never (Meter where allowance < 0)`. Velle shows a firing that breaks the prohibition (a meter with a negative peak). The tableau says SAFE, because the rules prove that the peak is never negative (the proven bound). Velle's check V10 reports an error for the spec, which the header of the spec describes as a false alarm candidate.
2. `examples/subscription-writeoff.velle`, rule `Renew` against `never (Account where balance + creditLimit < 0)`. Velle shows a firing that breaks the prohibition. The tableau says SAFE, because the rule `WriteOffShortfall` fires in the same transaction and puts the balance right. Velle's validator reports nothing for the spec, so the second chance of V10 (questions 8 and 9) must accept the spec, and both sides pass.
3. `mutants/membership/mem-flag-offbyone.velle`, rule `ApplyCharge` against `never (Member where count(OpenDelinquencyFlag where member == this) > 0)`. Velle keeps the prohibition for the single firing. The tableau finds a firing that ends forbidden through the consequence `OpenDelinquencyEpisode`, which creates the flag. With the witness search and the facts turned on, the finding stays a SCHEDULED_ERROR. This is the mutant's real bug, and Velle catches the bug with a different check (V12).
4. `mutants/membership/mem-open-guard-dropped.velle`, the same rule and prohibition. Without the facts, the tableau gives a SCHEDULED_ERROR. This is the known false alarm of notes/open-work.md. With the facts and the witness search, the finding is SAFE, and the full product agrees with Velle.

The remaining pairs agree, except one: in `mutants/membership/mem-open-flag-created-twice.velle`, rule `ApplyCharge` against the same prohibition, the tableau could not tell and Velle keeps the prohibition.

At the level of the whole check, the 23 examples give no error from either side. Velle gives four notes (V41, three in pharmacy and one in peptides) and ours gives nine REFUSED_AT_END findings (bookings 2, moderation 2, pharmacy 5) and one COULD_NOT_TELL, which is the rule `NotePopularity` in the gallery spec, whose condition has no single base shape. With the witness search and the facts turned on, Velle reports 9 errors in 8 of the 18 specs of `examples/` (V41 once, V10 three times, V16 twice, and V5, V27, and V18 once each). The findings here agree for the V41 error (ERROR) and for two of the three V10 errors (SCHEDULED_ERROR), say SAFE for the third (the meter spec of the first list above), and have no counterpart in `Refusals` for V16 and V18. V5 and V27 are answered by the gate section of the refusals report, which question 1 compares ("The gate findings against V5 and V27"). On the mutants, Velle reports an error in two specs (V12 in `mem-flag-offbyone`, V27 in `mod-sweep-all-listings`), and the tableau reports a finding of kind ERROR or SCHEDULED_ERROR in `mem-flag-offbyone` and `bk-dropped-other-not-self`, where Velle gives only two V41 notes.

## 6 and 7. `everyFiringLeavesItsRecordForbidden` and `everyFiringLeavesTheRecordsPointingAtItForbidden`

**Which checks ask them.** Only `ProblemOfAFiring.kt`, which builds the message of V10, V26, and V29.

**What the questions mean.** Whether every firing of a rule that has no request leaves the record that the rule fired for in the forbidden state, and whether every firing leaves the records that point at the rule's record in the forbidden state.

**What Velle's own logic adds.** All of the meaning. Velle writes the condition that names the problem records in the author's words: the prohibition's condition with each assigned field replaced by the assigned value, split into halves, narrowed into synthetic rule declarations, and confirmed by three solver questions before the condition is printed. The two questions here are only one step of that confirmation.

**The counterpart here.** None for the same question. `RefusedCases.kt` also describes refused inputs as conditions, but from the branch of the tableau, not by rewriting the rule.

**Class C.** The questions exist only to confirm a piece of wording. Folding the validator into Velle lets both sides decide whether the message should come from Velle's rewriting or from the tableau's description of the refused inputs.

**Measured.** Not measured, because no code here asks the same thing, and the answer is meaningful only with the narrowed rule that Velle builds.

## 8 and 9. `everyRecordLeftForbiddenEnters` and `takesItsRecordOut`

**Which checks ask them.** V10, through `keptWhereTheTransactionCloses` in `NeverProofs.kt`.

**What the questions mean.** The first asks whether every record that a rule leaves forbidden enters the condition of another rule at that commit (or, with no rule named, whether the rule leaves none). The second asks whether the rule that fires for such a record always takes the record out of the forbidden state. Both are asked from a state in the middle of a transaction, where the prohibition itself is not assumed.

**What Velle's own logic adds.** The three-proof structure: the first rule leaves a record forbidden, a second rule fires for every entrant inside the transaction (`firesForEveryEntrantInsideTheTransaction`, which reads the trigger and `toleratesLoss`), the second rule takes the record out, and every other rule that can change what the prohibition reads is itself put right. The choice of the second rule uses `possibleCommits` and `affects`.

**The counterpart here.** The whole structure is inside `Refusals`: the tree of consequences, `waitingFor`, and `TransactionRun` follow the commits of one transaction and decide whether the state at the end is forbidden. No part of the code asks the two questions separately.

**Class C.** The answers carry meaning only as parts of the three proofs, and the tableau replaces the three proofs with one tree.

**Measured.** Not measured one for one, because no piece here asks them. The behaviour of the whole shows in the `subscription-writeoff` pair of the previous section, where the tableau and Velle's three proofs both accept the spec.

## 10. `firingsAgainstTheProhibition(asked)`

**Which checks ask it.** V41 (`TransactionConsistencyCheck.kt`).

**What the question means.** Do the firings that `asked` names (one act's commit, then rules set off one after another, the last one being the rule in question) always leave a record that the prohibition forbids once the last body has committed?

**What Velle's own logic adds.** A large part of V41. Velle enumerates the rows (an act's commit, then each rule that commit sets off, up to four rules in a row), assumes the prohibitions that hold before the act and those checked at the act's commit, runs the dry commit through Velle's runtime for rows that keep the prohibition only through a value the translation does not read, asks a second time for a tighter example, and decides between an error and one of five kinds of note.

**The counterpart here.** `Refusals` answers the same matter for a rule and a constraint: ERROR means that every path through the consequences ends forbidden, and REFUSED_AT_END means that some path does and some does not. `TransactionRun` is the counterpart of Velle's dry run.

**Class B.** The matching code is a whole check, and its rows are found by `cascadeOf`, which differs from Velle's `rowsFrom`.

**Measured.** At the level of the check, because no question here matches one row. On the 18 specs of `examples/` Velle gives V41 as an error once (`expense-reimbursement.velle`, rule `Reimburse`), and the tableau gives ERROR for the same rule and also for `Approve`, which is a rule that the commit of `Reimburse` follows. Velle gives V41 as a note once (`visit-sibling-intake.velle`), and the tableau says SAFE. On Velle's 23 examples, Velle gives 4 V41 notes (pharmacy: `RecordVerification` against `never (StockLot where onHand < 0)` and against a unique key, `RecordPickup` against a unique key; peptides: `ApplyCancel` against `never (CollectionTask where dayMark < 0)`), and the tableau settles all four: the two unique keys are REFUSED_AT_END, which is a neutral finding, and the other two have no finding that is refused or could-not-tell. The `bk-dropped-other-not-self` mutant has 2 V41 notes, and the tableau gives one ERROR, for `Book` against the first prohibition, which settles a case that Velle leaves as a note.

## Gaps found, and what should wait for the fold

**New gaps** (none of these is in notes/z3-parity.md):

1. **The default prohibition setting differs from Velle's question.** Velle's `canAllHold` assumes no prohibition, and `Tableau` assumes all of them by default. The first answer is a V39 verdict that changes: a `never SelfReferral` beside the refinement `SelfReferral` makes the tableau say "empty", where Velle accepts the spec. There are 53 such wrong-direction answers over the four sets of specs. The comparison above uses `ProhibitionUse.OFF`. The decision to take is the one that the guard question took on 2026-12-17 (the section "Prohibitions in the guard question: decided" of notes/z3-parity.md): assume none by default, and let a caller ask for the prohibitions. Whether Velle should assume prohibitions in V39 is a question for the project owner on the Velle side, because a refinement that `never` forbids is a case that an author may want flagged.
2. **A crash in the expansion of a membership test.** Asking whether the record that `delete task` names is a member of `DoneTask`, `OpenTask`, or `OverdueTask` in the peptides example (rule `ApplyCancel`) throws a `ClassCastException` at `Rewriter.value` (`conditions/Expansion.kt`, line 150: `value(v.field) as Field`). The delete-reach question of V5, V25, V27, V28, and A6 would hit the same crash. The three failures were 3 of 19 delete questions of Velle's examples. **Fixed on 2026-12-19** (follow-up 12 of notes/z3-parity.md): the expansion crashed when a condition that was already expanded was expanded again. After the fix, `DoneTask` is Contradictory, as Velle proves, and `OpenTask` and `OverdueTask` are Possible, where Velle says "not proven".
3. **Forms that stop the tableau from showing an example.** Where Velle shows an example, the tableau could not tell in 10 questions of Velle's examples and 54 of the z3-parity specs. The forms are listed in the first section. Two of them were new: a collection of plain values read with `is empty` or `contains` (`tags`), and a time of day compared with a text (`startsAt < "09:00"`). Follow-up 14 taught the tableau both forms, and the count on Velle's examples is now 6. The others follow from the rule that a verdict resting on an unread call is never Possible. The effect is on messages: V18, V40, and V38 would give an advisory where Velle gives an error with an example. Decision D1 of OQ333 accepts that change.
4. **An example that Velle's runtime does not confirm is a Velle error, and nothing here says so.** Velle reports a "fault in Velle" (V9) when the solver's example runs through no unknown and the runtime disagrees. Here the same event gives a Possible verdict with an `UncheckedExample`, which only `--cross-check` lists. The two projects use different judges of an example (Velle's runtime and the evaluator of this project), so the fold must pick one.
5. **The V16 loop has no counterpart in Velle's question list.** `BodyQuestions.createsInto` exists here and is not one of the ten questions, so nothing in `ConditionProver` can take its place. This is follow-up 9, listed here so that the inventory is complete.
6. **Velle carries an older copy of this code.** `compiler/src/main/kotlin/velle/conditionsolver/` in Velle holds the copy that the brief mentions (commit 106d149e). `Validator` does not call the copy, so every measurement above ran the Z3 path.
7. **The checker accepts two specs that Velle's V5 and V27 refuse, because the checker reads facts about reachable states.** In `examples/invoice-void-frozen.velle` and `examples/listing-rejected-sweep.velle`, the state that makes the write reach a frozen or undeletable member cannot occur, since the refusals of the specs keep the two fields apart. Velle's question shows the impossible record and reports an error, and the checker proves the fact by induction and says safe. The measurement found no other difference over 46 pairs. This is the same direction as the other cases where the project proves more than Velle (the proven bounds of question 5), but here the effect is a verdict: replacing V5 and V27 with the gate findings would accept two specs that Velle refuses today. The two specs were written as valid, so the checker's answer is the intended one; whether Velle wants the stronger reading is a decision for the project owner on the Velle side. Settled on 2026-12-19: the project owner had already decided on 2026-12-12 that the gates are judged in a state the rules can actually produce, and rule 2 of notes/validation-landscape.md repeats that decision (that note, "Where the decisions disagree", item 3).

**Questions that should wait for the fold, and why.**

- Questions 6 and 7 wait. They exist to confirm Velle's wording, and the wording is built by rewriting the rule.
- Questions 8 and 9 wait. The tableau replaces the three proofs of V10 with one tree, so Velle must decide whether to drop the proofs, which is a change of the check.
- Question 10 waits for the check-level work. The rows of V41 and the tree of consequences here are two enumerations of the same transaction.
- The V16 use of question 3 waits, because the cycle search and the graph of `possibleCommits` and `affects` belong to Velle. The question itself is ready.
- The V38 use of question 4 waits for the same reason: the declared limits, the creating rules, `rulesThatRunFrom`, and the fixes are Velle's. The question is ready.
- Question 5 can be compared now at the level of the pair, but the replacement is a decision for the fold, because `Refusals` follows consequences that Velle's question deliberately does not.

**Questions that can be tackled before the fold.** Questions 1, 2, 3, and 4 are class A and agree on every measured case. Questions 1 and 2 need the decision about prohibitions (gap 1) and the fix of the crash (gap 2). Question 3 and question 4 are ready as they stand.

## What this comparison did not settle

- The V38 numbers are a superset of what Velle's check asks, because the real check asks only about creating rules.
- Velle's examples hold no error from either side for V40, V5, and V27, so the comparison of verdicts that lead to an error rests on the mutants and on the specs in `examples/`, which are few: 3 gate errors from Velle (2 in `examples/` and 1 in the mutants), no V40 error anywhere, and one V41 error.
- The replica of Velle's list of writes (the reach questions of V5's write sites) leaves out the assignments inside `for each` blocks. The gate comparison, which uses Velle's own diagnostics, found no V5 or V27 error without a pair here, so no such write mattered in these sets.
- The harness for V40 does not reproduce the rule that Velle skips the check for a spec that another check refuses.
- Questions 6 to 9 have no counterpart that could be measured.
