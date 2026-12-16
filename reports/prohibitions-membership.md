# Prohibitions: membership

The refinement map of the spec was built three times: with prohibitions off, with the prohibitions that no rule can move, which are the facts between two commits of a transaction (between), and with every prohibition, which are the facts in settled states and at the arrival of an act (all). A prohibition is a background fact about every record of its shape: the forbidden configuration does not hold for the record.

## Summary

| | off | between | all |
|---|---|---|---|
| empty refinements | 0 | 1 | 1 |
| base shapes with no record | 0 | 0 | 0 |
| prohibitions not used | 0 | 2 | 0 |
| questions | 186 | 187 | 187 |
| questions that hit the node limit | 0 | 0 | 0 |
| questions the tableau could not tell | 0 | 0 | 0 |
| time in ms | 42 | 26 | 29 |

Of the pairs that change, 6 gain a proof and 0 lose certainty: a pair "loses certainty" when a prohibition adds a fact that the tableau does not reason about exactly, so that an answer that was shown possible is now only "no clash found".

Pairs that change classification: 6 pairs from off to between, 0 pairs from between to all, 6 pairs from off to all.

## Empty refinements and base shapes

- between: refinement SelfReferral has no member. this must be a SelfReferral (from part 1), and must not be one (from the prohibition 1: never SelfReferral). (prohibition 1)
- all: refinement SelfReferral has no member. this must be a SelfReferral (from part 1), and must not be one (from the prohibition 1: never SelfReferral). (prohibition 1)

## Pairs whose classification changes

| base | A | B | off | between | all | effect | prohibitions | what changed |
|---|---|---|---|---|---|---|---|---|
| Member | SelfReferral | ActiveMember | partly overlap | involves an empty refinement | involves an empty refinement | proof gained | 1 | between: SelfReferral is empty, because this must be a SelfReferral (from part 1), and must not be one (from the prohibition 1: never SelfReferral). |
| Member | SelfReferral | Delinquent | partly overlap | involves an empty refinement | involves an empty refinement | proof gained | 1 | between: SelfReferral is empty, because this must be a SelfReferral (from part 1), and must not be one (from the prohibition 1: never SelfReferral). |
| Member | SelfReferral | DeepDelinquent | partly overlap | involves an empty refinement | involves an empty refinement | proof gained | 1 | between: SelfReferral is empty, because this must be a SelfReferral (from part 1), and must not be one (from the prohibition 1: never SelfReferral). |
| Member | SelfReferral | ChronicDelinquent | partly overlap | involves an empty refinement | involves an empty refinement | proof gained | 1 | between: SelfReferral is empty, because this must be a SelfReferral (from part 1), and must not be one (from the prohibition 1: never SelfReferral). |
| Member | SelfReferral | MemberWithDisputedCharge | partly overlap | involves an empty refinement | involves an empty refinement | proof gained | 1 | between: SelfReferral is empty, because this must be a SelfReferral (from part 1), and must not be one (from the prohibition 1: never SelfReferral). |
| Member | SelfReferral | LateEscalatedMember | partly overlap | involves an empty refinement | involves an empty refinement | proof gained | 1 | between: SelfReferral is empty, because this must be a SelfReferral (from part 1), and must not be one (from the prohibition 1: never SelfReferral). |

## Prohibitions not used

Under all, the tableau cannot read:

- nothing.

Under between, the tableau also leaves out the prohibitions that a rule can move:

- 4: never (Member where count(OpenDelinquencyFlag where member == this) > 1). Left out because the rule OpenDelinquencyEpisode creates DelinquencyFlag records, which the prohibition reads as a collection of DelinquencyFlag records.
- 5: never (AssignTicket where ticket is ClosedTicket). Left out because the rule RecordTicketClosure creates TicketClosure records, which the prohibition reads as a collection of TicketClosure records.

## Prohibitions of the spec

- 1: never SelfReferral
- 2: never (Visit where minutes <= 0)
- 3: never (MakeDeposit where amount <= 0)
- 4: never (Member where count(OpenDelinquencyFlag where member == this) > 1)
- 5: never (AssignTicket where ticket is ClosedTicket)
