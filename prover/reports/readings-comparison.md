# Comparison of the two readings of a membership test on an absent record

Reading 1 says that an absent record is in no refinement, so `x is R` is false and `not (x is R)` is true.
Reading 2 says that a membership test on an absent record fails whichever way the test is written.
For each refinement and each rule that has one base shape, the tableau was asked under each reading:
"Can a record of the base shape, with the optional path absent, meet the condition?"

## Summary

- Specs examined: 23.
- Refinements and rules with a membership test on an optional path: 0.
- Pairs of a condition and an optional path that were checked: 0.
- Pairs whose verdict differs between the readings: 0.
- Membership tests not checked, because they sit inside a collection: 0.

## Pairs whose verdict differs

No pair differs.
## Pairs whose verdict is the same

No pair has the same verdict.

## Pairs not checked

Version 1 does not check a membership test that reads an element of a collection.

There are none.
