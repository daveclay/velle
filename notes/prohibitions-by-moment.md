# Prohibitions chosen by the moment of each use

**Status (2026-12-19): decided and built.** The project owner kept the mapping on 2026-12-19, and the change is the commit "Ask each --check question with the prohibitions of its moment of use". The lost signal is follow-up 15 of notes/z3-parity.md, which the project owner closed without building a check, because the mutant's `never` is valid on its own text and `--refusals` still reports the mutant's real error, and the public name of the moment is follow-up 16.

The command `--check` now asks each refinement and each rule at the moment where the condition is used, instead of with one setting for the whole spec, and this note records the rule, the effect on every example spec, and the decisions that the rule leaves open.

## What was asked, and why

Follow-up 13 of [z3-parity.md](z3-parity.md) found that `--check` assumes every prohibition by default, while Velle's own question assumes none. One global setting cannot be right for every question, because Velle holds a prohibition at some moments and not at others. A prohibition over a kept shape holds at the end of every transaction. Between two commits of one transaction, only the prohibitions that no rule can move hold. A refusal over a transient act is checked once, when the act arrives. The project owner therefore leaned toward asking each condition question at the moment of the condition's use.

The example is the spec `chase.velle` (kept at `/private/tmp/claude-503/s/858817918762/scratchpad/fu13/chase.velle`). The constraint is `never (Account where balance < 0 and not locked)`. The refinement is `OverdrawnOpen = Overdrawn where not locked`. The rule `FreezeOverdrawn when OverdrawnOpen` fires on a commit and repairs the account so that the never holds again. That rule is correct. The rule `ChaseOverdrawn when (OverdrawnOpen where ...) on Daily` can never fire, because a schedule tick starts from a state at rest, where the never already holds, so no account is both overdrawn and unlocked. That rule is a real mistake of the author. Before the change, `--check` said Contradictory for the refinement and for both rules. With the change, the refinement and `FreezeOverdrawn` are Possible, and `ChaseOverdrawn` is reported as a rule that never fires at the tick, with the sentence naming the prohibition.

## The mapping

The first column of the table was named `Moment` when the table was written. Since the commit "Name the moment of a record in the public interface, not the prohibition setting", the enum `UseSite` names the place of use, and the public enum `Moment` (`Anytime`, `DuringTransaction`, `AtRest`, `AtArrival`) names the state of the books. The words `off`, `between`, and `all` are older names for the first three moments.

| the condition is | place of use | moment | prohibitions assumed |
|---|---|---|---|
| the definition of a refinement | `Definition` | `Anytime` | none (`off`) |
| the trigger of a rule that fires on a commit | `Commit` | `DuringTransaction` | the prohibitions that no rule can move (`between`) |
| the same, when the input sets the rule off directly (the test that `Refusals.readsBooks` applies, now shared in `commitReadsBooks`) | `Arrival` | `AtArrival` | every prohibition (`all`) |
| the trigger of a rule behind `after commit` | `AfterCommit` | `AtRest` | every prohibition (`all`) |
| the trigger of a rule on a schedule | `Tick` | `AtRest` | every prohibition (`all`) |
| the refinement map and the diagrams | unchanged | every prohibition (`all`) |

A rule that names a commit and a schedule (`on commit, Daily`) is reported at the weaker of its moments, because the rule can fire when the condition can hold at either. When the schedule alone can never fire, the report adds a line that starts with "finding:" and names the prohibition. The flag `--moment anytime|during|rest|arrival` (older spelling: `--prohibitions off|between|all`) overrides every place of use for experiments, adds no finding, and keeps the old report apart from the header line. The refusal checks and the map did not change. The code is in `CheckByMoment.kt`, and the typed answers are `CheckedItem`, `MomentVerdict`, and `UseSite`.

## What was measured

The snapshot covers 67 specs (18 in `examples/`, 11 in `examples/z3-parity/`, 22 in `mutants/`, and the 16 of Velle's example specs that the script reads) and 1,236 refinements and rules. The header line changed in all 67 files. Apart from the header, 311 results changed (one result is one refinement or one rule whose verdict, explanation, or example changed). The raw difference is kept at `/private/tmp/claude-503/s/858817918762/scratchpad/fu13/snapshot.diff`.

| class | meaning | examples/ | z3-parity | mutants | Velle's specs | total |
|---|---|---|---|---|---|---|
| LOST | a Contradictory that pointed at a real mistake is gone | 0 | 0 | 1 | 0 | 1 |
| REMOVED FALSE ALARM | a Contradictory that was wrong for the moment of use is gone | 16 | 0 | 8 | 1 | 25 |
| GAINED | a new finding that points at a real mistake | 0 | 0 | 0 | 0 | 0 |
| NEW FALSE ALARM | a new finding that is wrong | 0 | 0 | 0 | 0 | 0 |
| UNSURE | not classifiable | 0 | 0 | 0 | 0 | 0 |
| NEUTRAL | a different example or a shorter list of unreasoned facts, with the same verdict (and one Possible that became NoClashFound) | 5 | 0 | 215 | 65 | 285 |

No scheduled rule in the 67 specs has a Contradictory verdict at its tick, so the new finding line appears nowhere in the snapshot. The finding is tested only on the chase spec. No `Contradictory` verdict is new in any spec.

## The classified list

### LOST (1)

- `mutants/bookings/bk-dropped-other-not-self.velle`, refinement `StandingBooking`: Contradictory became Possible. The planted bug removes `and not (other == this)` from the no-double-booking constraint, so the line `never (StandingBooking where exists (StandingBooking as other where other.slot == this.slot))` forbids every standing booking. Before, `--check` said the refinement is empty ("this.slot != this.slot must hold (from the prohibition 1 ...), but a value is never different from itself"), which is the exact symptom of the planted bug, and the unmutated bookings spec says Possible. After the change, the definition is asked without prohibitions, so the symptom is gone from `--check`. The planted bug is still caught by `--refusals` (the scorecard lists an error for `Book` with a confirmed run), so no bug becomes undetected by the whole tool.

### REMOVED FALSE ALARM (25)

Each of these is a rule that repairs a state that a `never` forbids, or a refinement that a `never` forbids on purpose, so that a rule can react to the state. The rule fires on a commit, in the middle of a transaction, when the forbidden state exists for a moment.

- `examples/deposit-restores-service.velle`: refinement `SuspendedInGoodStanding` and rule `RestoreService`, both Contradictory to Possible. The spec says `never (Account where balance >= 0 and suspended)`, `shape SuspendedInGoodStanding = Account where balance >= 0 and suspended`, and `rule RestoreService when SuspendedInGoodStanding { suspended = false }`. The header of the spec says the rule clears the flag in the same transaction.
- `examples/invoice-settle.velle` and `examples/invoice-settle-narrowed.velle`: refinement `PaidUnsettled` and rule `Settle` in each file (four results). The never is `never (Invoice where paid >= total and not settled)`, and `rule Settle when PaidUnsettled { settled = true }` repairs the state inside the transaction.
- `examples/overdraft-cover-chain.velle`: refinement `Overdrawn` and rule `OpenOverdraft`. The never is `never (Account where balance < 0)`, and the header says "There is no flaw".
- `examples/permit-quota-boundary.velle`: refinements `OverQuota` and `Reinstatable`, rules `Suspend` and `Reinstate`. Both rules repair the nevers about `used` and `suspended`. The flaw of this spec is the boundary `used >= quota`, which only `--refusals` reports, and the Contradictory verdicts here would read the same way in a corrected spec.
- `examples/subscription-writeoff.velle`: refinement `PastLimit` and rule `WriteOffShortfall`. The never is `never (Account where balance + creditLimit < 0)`, and `rule WriteOffShortfall when PastLimit { balance = 0 - creditLimit }` repairs the state.
- `examples/ticket-priority-chain.velle`: refinement `OutrankedParent` and rule `RaiseParent`. The never forbids a parent with a lower priority, and `RaiseParent` raises the parent.
- `velle/examples/membership/membership.velle`: refinement `SelfReferral`. The lines `shape SelfReferral = Member where referredBy is some and referredBy == this` and `never SelfReferral` make the refinement empty on purpose.
- The same refinement `SelfReferral` in eight membership mutants (`mem-delete-close-rule`, `mem-flag-offbyone`, `mem-open-flag-created-twice`, `mem-open-guard-dropped`, `mem-open-trigger-narrowed`, `mem-restore-boundary`, `mem-selfreferral-widened`, `mem-suspend-schedule-removed`). The verdict is the same as in the original spec, so the old Contradictory never separated a mutant from the original. For `mem-selfreferral-widened`, the planted bug (the refinement widened to `referredBy is some`) was missed by `--check` before and is missed now.

### NEUTRAL (285)

- 278 results keep the verdict Possible, and only the example changes, because the example now comes from a different set of assumed prohibitions (for instance the role of a staff member changes from `admin` to `pharmacist`). By spec: pharmacy mutants 46 + 49 + 49 + 49, Velle's pharmacy 49, Velle's batches 4, peptides 5, loyalty 1, gallery 1, membership 2, the eight membership mutants 2 each, the two loyalty mutants 1 each, and in `examples/` subscription-autotopup 3, subscription-overdraw 1, subscription-writeoff 1.
- 6 results keep NoClashFound with a shorter list of facts that the tableau does not reason about (the refinement `Uncollected` in the pharmacy spec and its four mutants, and `EarlyCourse` in enrollment, which loses the line `holds: this.capacity >= 0`).
- 1 result goes from Possible to NoClashFound: the refinement `Deprioritized` in Velle's peptides spec. Asked without the prohibitions, the sketch has a derived property that the evaluator cannot read, so the example is not confirmed. Nothing is flagged either way.

The 11 specs of `examples/z3-parity/` change only in the header line.

## Parity with Velle

The parity harness (`ParityHarness.kt`, copied into `src/test` while the run lasted and removed afterwards) asks Velle's questions through the tableau directly, so the change of this note does not touch the harness's questions. The harness was run with the change and again on the last commit, and its four outputs (`canAllHold`, `bodyQuestions`, `keeps`, and `checkLevel`, 23 Velle specs plus the specs of this project) are the same line for line once the times in milliseconds are removed. No comparison with Velle changed.

## Open decisions

**Confirmed on 2026-12-19 as a group.** The project owner confirmed the two rules of notes/validation-landscape.md, and each convention below picks a moment that contains every state that can be reached at that point, so each proof stays sound under rule 2.

The owner worried that this decision chases further decisions. These are the ones that the work met. For each, the choice made is the one that follows an existing convention of `Refusals.kt`, or else the one that reports fewer Contradictory verdicts.

1. **A refinement emptied by a never.** The definition is asked without prohibitions, so a refinement that a never covers, by intent (`never SelfReferral`) or by a bug (`bk-dropped-other-not-self`), is Possible. The check cannot tell the two apart. The map still lists the empty refinements. Whether `--check` should add an advisory "the refinement is empty because of prohibition N" for a refinement that no rule uses as a trigger is not decided.
2. **Rules behind `after commit`.** They use every prohibition (the convention of `Refusals`: the rule runs in a transaction of its own, from a settled state). The conservative alternative is the setting between commits.
3. **Rules with `when leaving`, `deleted`, or both.** No special case: the moment follows the trigger clause (a commit or a schedule). The condition of such a rule describes the state before the member leaves, which may be a state between commits even when the clause names a schedule. `Refusals` has no special case either. The conservative alternative is the setting between commits for every leaving rule. The corpus holds two leaving rules (`NoticeExpiry` on a schedule, and `RecordCounterExit` on a commit), and neither changes its verdict (the example of `RecordCounterExit` changes in the pharmacy specs).
4. **Rules over a transient act, and over a part that arrives with the act.** The moment is the arrival, and every prohibition holds, as `Refusals` already does. Nothing in the corpus differs by this choice, because the settings agree for these rules.
5. **Rules that name both a commit and a schedule.** The rule is reported at the weaker moment. When the condition can hold at the commit but never at the tick, the verdict stays Possible and the finding says that the schedule alone never fires. Whether that finding is worth a line, since the rule still fires on a commit, is not decided. The corpus holds `CountVisit ... on commit, Hourly`, which has no such finding.
6. **Refinements used only inside other conditions.** The refinement has its own verdict at the definition. A rule that uses the refinement reads the refinement through the expansion at the rule's moment. The two answers can differ, as in `OverdrawnOpen` (Possible) next to `ChaseOverdrawn` (Contradictory).
7. **The map and `--check` can disagree.** The map keeps every prohibition and `--check` asks the definition without prohibitions, so the same refinement can be "empty" in one report and "Possible" in the other. The header lines say which setting each report used.
8. **The override flag.** The flag changes every moment together, and it adds no finding. A flag value per moment (for example "schedule only") was not built.
9. **The test for the arrival of an input.** `commitReadsBooks` was moved out of `Refusals` unchanged, and `--check` now relies on the same test. A change to that test changes both the refusal findings and the verdicts of `--check`.

## What is not decided

- Whether the default of `--check` should be this mapping at all. The change is one commit and can be rejected without touching the refusal checks or the map.
- Whether the one lost signal (decision 1) matters, since `--refusals` still catches the planted bug.
- Rules over several shapes. Such a rule has no single base shape, and the check skips the rule, as before.
- Whether Velle's validator should ask a similar question at the tick. That is a question for the Velle side.
