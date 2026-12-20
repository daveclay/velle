# Notes

This folder holds the design notes, measurements, and discussions behind the condition solver. Each note starts with a status line, and this index repeats the status so that the state of the work can be seen in one place. When a note changes status, both the note and this index change.

The statuses mean the following:

- **In progress:** the work is still being done. A hub note in progress lists what is left.
- **Done:** the work that the note describes is built or decided. The note stays as the record of why.
- **Answered:** the note asked a question, and the answer is in the note.
- **Parked:** the note records an idea that nobody is building now.
- **Reference:** the note is a copy or a source, and does not change.

A discussion with the project owner has one hub note. The hub lists the other notes of the discussion and the items that are still open.

## Every open item

[follow-ups.md](follow-ups.md) (in progress) counts every item that is still open across the notes, sorted by who or what each item waits on, and points to the note that holds each item's record.

## The discussion about replacing Z3 (began 2026-12-15)

| note | status | what the note holds |
|---|---|---|
| [z3-parity.md](z3-parity.md) | in progress (hub) | The gaps that keep the condition solver from replacing Velle's SMT solver, a plan for each gap, the order of the work, and the follow-ups found during the work. |
| [validation-landscape.md](validation-landscape.md) | decided | Every check in Velle sorted by the question the check asks, the two rules that the decisions so far add up to, where decisions disagreed, and the rules that the owner confirmed on 2026-12-19 as the principles for every check. |
| [z3-parity-choices.md](z3-parity-choices.md) | done | The items that were left, each with an example, the choice, and a recommendation. Items 1, 3, 4, and 5 are decided, and item 2 is not built yet and is sorted as esoteric in notes/follow-ups.md. |
| [reentry-measurement.md](reentry-measurement.md) | done | How often a record could come back to the same rule in Velle's example specs, measured for OQ334. |
| [z3-parity-inventory.md](z3-parity-inventory.md) | done | Every question that Velle asks Z3, the checks that ask the question, the counterpart here, the answers measured on Velle's example specs, and the questions that should wait until the validator is folded into Velle. |
| [prohibitions-by-moment.md](prohibitions-by-moment.md) | decided | Asking each `--check` question with the prohibitions that hold at the moment where the condition is used (follow-up 13), the effect on every example spec, and the decisions that remain open. |
| [z3-parity-brief.md](z3-parity-brief.md) | reference | A copy of the brief that listed the gaps. |

## The discussion after the mutation test (2026-12-12 to 2026-12-14)

| note | status | what the note holds |
|---|---|---|
| [open-work.md](open-work.md) | done (hub) | The gaps that the mutation test found, and what was decided and built for each gap. |
| [mutation-scorecard.md](mutation-scorecard.md) | done | The measurement of `--refusals` on 21 specs with one realistic bug each. |
| [witness-measurement.md](witness-measurement.md) | done | What would happen if every error needed a witness from empty books. |
| [spec-diff-use-case.md](spec-diff-use-case.md) | parked | The use case of comparing two versions of a spec. |

## Earlier design notes

| note | status | what the note holds |
|---|---|---|
| [rules-as-facts.md](rules-as-facts.md) | done | The facts that hold because of how the rules write, and the decisions that still frame newer work. |
| [cascade.md](cascade.md) | done | The design for judging a rule by the state that the rule's whole transaction settles to. |
| [question-frozen-tidy.md](question-frozen-tidy.md) | answered | Whether a rule that reacts to the commit that freezes a field may still write the field. |
| [filtered-collections.md](filtered-collections.md) | done | How the reasoner relates a filtered collection and an unfiltered collection over the same records. |
