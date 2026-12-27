# OQ335 — Which of the condition solver's findings become checks of the validator

**Status:** opened 2026-12-27, moved out of OQ333, where the question was D3. Needs Dave's decision: D1 awaits him. Whether each finding is an error or an advisory waits on OQ333's D5 and D6.

**In plain terms:** the new engine that checks specs finds some problems that Velle's compiler never reports today, such as a rule that fills a required field from a lookup that can come back empty. This OQ decides which of those problems the compiler starts reporting, and how loudly.

**See:** `working-docs/QUESTIONS.md`, OQ333 (the condition solver in place of the SMT solver: D5 decides what a failure with no witness is, and D6 whether a notice is a third kind of message, beside errors and advisories); `condition-solver/README.md`, the design of the condition solver; `compiler/CLAUDE.md`, "Errors and advisories", the split the recommendations follow; `wiki/Normative/checks.md`, where each new check gets its entry.

---

## 1. What runs today

The condition solver is the engine of the module `:condition-solver` (`condition-solver/`). The engine makes the findings below, and the validator runs none of them, so a spec that has one of these problems compiles with no message. The code of each finding is under `condition-solver/src/main/kotlin/conditionsolver/`: `tableau/RequiredFields.kt` (a required field filled from a selection that may be empty), `tableau/ConstraintAllowances.kt` (what a constraint allows), `tableau/SecondRecords.kt` (a second record for the same member), `tableau/RefusedCases.kt` (the refused inputs as conditions), `map/RefinementMap.kt` (the refinement map), and `createsInto` in `tableau/BodyQuestions.kt` (a rule whose created records set the rule off again).

A witness, in this file, is a sequence of acts and ticks, starting from empty books, after which the failure happens. The condition solver's witness search looks for one.

## 2. What to decide

### D1. Which of the condition solver's findings become checks


Which of the findings that the condition solver makes and no check makes become checks, and is each one an error or an advisory?

The recommendation for each finding follows the split in `compiler/CLAUDE.md`: an error when the spec leaves a statement's meaning undefined, and an advisory when the meaning is defined and the author may not have intended the meaning.

| Finding | Recommendation | Why |
|---|---|---|
| A required field filled by a selection that may be empty | An error when a witness exists (OQ333 D5) | The firing fails, so the rule's statement never takes effect for that record. |
| What a constraint allows ("at most one `StandingBooking` at a time") | An advisory | The constraint has a defined meaning, which the author may not have intended. |
| A rule that can create a second record for the same member | An advisory, beside A13 | The author may want one record each time. |
| The refused inputs as conditions | Part of the message of each error and advisory, not a check | The list explains a finding and adds no finding. |
| The refinement map | Not a check. A matter for `velle describe` and the diagrams, to be opened as its own OQ | The map describes the spec and finds nothing wrong. |
| A rule whose body creates a record that sets the same rule off again, round and round, as the rule `FollowUp` of `condition-solver/examples/z3-parity/endless-follow-up.velle` does (item 5 of `condition-solver/notes/z3-parity-choices.md`) | An error when a witness exists (OQ333 D5), checked by V16 | The rules never stop, and the runtime refuses the whole transaction after 500 nested commits, so no record of the act is ever stored. |

**If we do it**
- Pro: the validator reports failures that no check finds today. `working-docs/examples/survey/78-required-field-empty-selection-accepted.velle` is the membership example with one trigger narrowed, so that a rule fills the required reference `flag` from an empty selection. The validator compiles the spec today with no message, and the condition solver reports the empty selection.
- Con: each new check is a new message, with a spec in the diagnostics catalogue and a section in `checks.md`.

**If we don't**
- Pro: the checks stay as they are, and the move of OQ333 changes only the engine that the checks ask.
- Con: what the condition solver finds and no check finds stays unreported, and the solver project's work on those findings is lost.

#### Proposed changes

- Written once OQ333 D1, D5, and D6 and this decision are decided.

## 3. Work items

- [ ] Open an OQ for the refinement map as part of `velle describe` or the diagrams, if D1 agrees.
