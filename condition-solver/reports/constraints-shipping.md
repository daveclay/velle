# Constraints: shipping

The refinement map of the spec was built three times: with constraints off, with the constraints that no rule can move, which are the facts between two commits of a transaction (between), and with every constraint, which are the facts in settled states and at the arrival of an act (all). A constraint is a background fact about every record of its shape: the forbidden configuration does not hold for the record.

## Summary

| | off | between | all |
|---|---|---|---|
| empty refinements | 0 | 0 | 0 |
| base shapes with no record | 0 | 0 | 0 |
| constraints not used | 0 | 0 | 0 |
| questions | 6 | 9 | 9 |
| questions that hit the node limit | 0 | 0 | 0 |
| questions the tableau could not tell | 0 | 0 | 0 |
| time in ms | 0 | 0 | 0 |

Of the pairs that change, 1 gain a proof and 0 lose certainty: a pair "loses certainty" when a constraint adds a fact that the tableau does not reason about exactly, so that an answer that was shown possible is now only "no clash found".

Pairs that change classification: 1 pair from off to between, 0 pairs from between to all, 1 pair from off to all.

## Empty refinements and base shapes

No refinement or base shape is empty under any setting.

## Pairs whose classification changes

| base | A | B | off | between | all | effect | constraints | what changed |
|---|---|---|---|---|---|---|---|---|
| Order | CancelledOrder | ShippedOrder | partly overlap | never overlap | never overlap | proof gained | 1 | between: CancelledOrder and ShippedOrder together, now proven impossible: this must be a CancelledOrder (from part 1), and must not be one (from the constraint 1: never (Shipment where order is CancelledOrder)). |

## Constraints not used

Every constraint is used under between and all.

## Constraints of the spec

- 1: never (Shipment where order is CancelledOrder)
