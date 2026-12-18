# Prohibitions: bookings

The refinement map of the spec was built three times: with prohibitions off, with the prohibitions that no rule can move, which are the facts between two commits of a transaction (between), and with every prohibition, which are the facts in settled states and at the arrival of an act (all). A prohibition is a background fact about every record of its shape: the forbidden configuration does not hold for the record.

## Summary

| | off | between | all |
|---|---|---|---|
| empty refinements | 0 | 0 | 0 |
| base shapes with no record | 0 | 0 | 0 |
| prohibitions not used | 0 | 2 | 0 |
| questions | 7 | 13 | 13 |
| questions that hit the node limit | 0 | 0 | 0 |
| questions the tableau could not tell | 0 | 0 | 0 |
| time in ms | 2 | 1 | 1 |

Of the pairs that change, 0 gain a proof and 0 lose certainty: a pair "loses certainty" when a prohibition adds a fact that the tableau does not reason about exactly, so that an answer that was shown possible is now only "no clash found".

Pairs that change classification: 0 pairs from off to between, 0 pairs from between to all, 0 pairs from off to all.

## Empty refinements and base shapes

No refinement or base shape is empty under any setting.

## Pairs whose classification changes

No pair changes classification.

## Prohibitions not used

Under all, the tableau cannot read:

- nothing.

Under between, the tableau also leaves out the prohibitions that a rule can move:

- 1: never (StandingBooking where exists (StandingBooking as other where (other.slot == this.slot) and (not (other == this)))). Left out because the rule ApplyCancel creates Cancellation records, which the prohibition reads as a collection of Cancellation records.
- 3: booking: one Booking unique. Left out because the rule ApplyCancel creates Cancellation records, which the prohibition reads as a collection of Cancellation records.

## Prohibitions of the spec

- 1: never (StandingBooking where exists (StandingBooking as other where (other.slot == this.slot) and (not (other == this))))
- 2: never (Waitlist where count(Waitlist) > 20)
- 3: booking: one Booking unique
