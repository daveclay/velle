# OQ335 — Which of the prover's findings become checks of the validator

**Status:** opened 2026-12-27, moved out of OQ333, where the question was D3. Brought up to date on 2027-01-02. Needs Dave's decision: D1 awaits him. Nothing blocks the answer any more, because OQ333 is settled: a failure that the compiler can show step by step is an error, and a question the prover cannot settle is a notice.

**In plain terms:** the new engine that checks specs finds some problems that Velle's compiler never reports today, such as a rule that fills a required field from a lookup that can come back empty. This OQ decides which of those problems the compiler starts reporting, and how loudly.

**See:** `prover/README.md`, the design of the prover · `compiler/CLAUDE.md`, "Errors and advisories", the split the recommendations follow · `wiki/Normative/checks.md`, where each new check gets its entry · OQ334 D4, which decides whether a rule may set itself off without end

---

## 1. What runs today

The prover is the module `:prover` (`prover/`), and answers the questions that the compiler's checks ask. The prover also makes the findings below, and the validator runs none of them, so a spec that has one of these problems compiles with no message. The code of each finding is under `prover/src/main/kotlin/velle/prover/`: `tableau/RequiredFields.kt` (a required field filled from a selection that may be empty), `tableau/ConstraintAllowances.kt` (what a constraint allows), `tableau/SecondRecords.kt` (a second record for the same member), `tableau/RefusedCases.kt` (the refused inputs as conditions), `map/RefinementMap.kt` (the refinement map), and `createsInto` in `tableau/BodyQuestions.kt` (a rule whose created records set the rule off again).

A witness, in this file, is a sequence of acts and ticks, starting from an empty system, after which the failure happens. The prover searches for one.

## 2. What to decide

### D1. Which of the prover's findings become checks


Which of the findings that the prover makes and no check makes become checks, and is each one an error or an advisory?

The recommendation for each finding follows the split in `compiler/CLAUDE.md`: an error when the spec leaves a statement's meaning undefined, and an advisory when the meaning is defined and the author may not have intended the meaning.

| Finding | Recommendation | Why |
|---|---|---|
| A required field filled by a selection that may be empty | An error when the compiler can show a sequence of acts that leads to the failure | The firing fails, so the rule's statement never takes effect for that record. |
| What a constraint allows ("at most one `StandingBooking` at a time") | An advisory | The constraint has a defined meaning, which the author may not have intended. |
| A rule that can create a second record for the same member | An advisory | The author may want one record each time. |
| The refused inputs as conditions | Part of the message of each error and advisory, not a check | The list explains a finding and adds no finding. |
| The refinement map | Not a check. A matter for `velle describe` and the diagrams, to be opened as its own OQ | The map describes the spec and finds nothing wrong. |
| A rule whose body creates a record that sets the same rule off again, without end, as the rule `FollowUp` of `prover/examples/z3-parity/endless-follow-up.velle` does | Decided in OQ334 D4, not here | OQ334 asks the same question about the same rule. |

**If we do it**
- Pro: the validator reports failures that no check finds today. `working-docs/examples/survey/78-required-field-empty-selection-accepted.velle` is the membership example with one trigger narrowed, so that a rule fills the required reference `flag` from an empty selection. The validator compiles the spec today with no message, and the prover reports the empty selection.
- Con: each new check is a new message, with a spec in the diagnostics catalogue and a section in `checks.md`.

**If we don't**
- Pro: the checks stay as they are, and no spec gets a new message.
- Con: what the prover finds and no check finds stays unreported, and the prover's work on those findings is lost.

#### Proposed changes

- Written once this decision is made.

## 3. Work items

- [ ] Open an OQ for the refinement map as part of `velle describe` or the diagrams, if D1 agrees.
