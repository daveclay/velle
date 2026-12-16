# Prohibitions: orders

The refinement map of the spec was built three times: with prohibitions off, with the prohibitions that no rule can move, which are the facts between two commits of a transaction (between), and with every prohibition, which are the facts in settled states and at the arrival of an act (all). A prohibition is a background fact about every record of its shape: the forbidden configuration does not hold for the record.

## Summary

| | off | between | all |
|---|---|---|---|
| empty refinements | 0 | 0 | 0 |
| base shapes with no record | 0 | 0 | 0 |
| prohibitions not used | 0 | 0 | 0 |
| questions | 6 | 23 | 23 |
| questions that hit the node limit | 0 | 0 | 0 |
| questions the tableau could not tell | 0 | 0 | 0 |
| time in ms | 2 | 1 | 0 |

Of the pairs that change, 0 gain a proof and 0 lose certainty: a pair "loses certainty" when a prohibition adds a fact that the tableau does not reason about exactly, so that an answer that was shown possible is now only "no clash found".

Pairs that change classification: 0 pairs from off to between, 0 pairs from between to all, 0 pairs from off to all.

## Empty refinements and base shapes

No refinement or base shape is empty under any setting.

## Pairs whose classification changes

No pair changes classification.

## Prohibitions not used

Every prohibition is used under between and all.

## Prohibitions of the spec

- 1: never (Order where length(cardNumber) < 12)
- 2: never (OrderLine where quantity <= 0)
- 3: never (PriceRequest where count(requestedItems) == 0)
- 4: never (CatalogueUpdate where count(changes) == 0)
