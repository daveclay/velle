# Refinement map: orders

The map took 2 ms, with prohibitions set to all. Every relationship below is proven by the tableau, or shown by one of the tableau's sketches. Anything else is reported as not settled.

## Product

Product has 2 refinements. 1 pair is not settled.

### Hierarchy

- ProductInFamily
- ProductOfFamily

### Pairs

| A | B | relationship | evidence |
|---|---|---|---|
| ProductInFamily | ProductOfFamily | Not settled: whether ProductInFamily and ProductOfFamily can overlap is not settled; whether ProductInFamily is always a ProductOfFamily is not settled; whether ProductOfFamily is always a ProductInFamily is not settled; whether a record can be in neither is not settled. | Not settled, ProductInFamily and ProductOfFamily together: no clash found, but the tableau did not reason about: this is ProductInFamily (the definition of ProductInFamily could not be read: operator 'matches' is not handled); this is ProductOfFamily (the definition of ProductOfFamily could not be read: operator 'matches' is not...<br>Not settled, ProductInFamily outside ProductOfFamily: no clash found, but the tableau did not reason about: this is ProductInFamily (the definition of ProductInFamily could not be read: operator 'matches' is not handled); not this is ProductOfFamily (the definition of ProductOfFamily could not be read: operator 'matches' is...<br>Not settled, ProductOfFamily outside ProductInFamily: no clash found, but the tableau did not reason about: this is ProductOfFamily (the definition of ProductOfFamily could not be read: operator 'matches' is not handled); not this is ProductInFamily (the definition of ProductInFamily could not be read: operator 'matches' is...<br>Not settled, outside both: no clash found, but the tableau did not reason about: not this is ProductInFamily (the definition of ProductInFamily could not be read: operator 'matches' is not handled); not this is ProductOfFamily (the definition of ProductOfFamily could not be read: operator 'matches... |

### Diagram

```mermaid
graph TD
  ProductInFamily["ProductInFamily"]
  ProductOfFamily["ProductOfFamily"]
```

## Facts that the rules keep

The map also asked its questions with the facts that the rules keep, which the checker proves by induction over the transactions (the same search that the refusal report makes). The search took 1 ms. A fact holds in every state that the acts and the rules can produce. Candidates that the search could not prove are left out (0 of them). The answers as written stay the primary answers.

- bound `OrderLine.quantity > 0` (id 1000000).
  - the part OrderLine of an act: the prohibitions about OrderLine give quantity > 0
  - no rule writes OrderLine.quantity

## Relationships that the rules make stronger

The facts change no relationship.

## Skipped refinements

These refinements do not have exactly one base shape, so the map does not compare them.

- Change: over Listing and PriceChange.
