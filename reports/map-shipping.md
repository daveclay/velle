# Refinement map: shipping

The map took 0 ms, with prohibitions set to all. Every relationship below is proven by the tableau, or shown by one of the tableau's sketches. Anything else is reported as not settled.

## Order

Order has 2 refinements. 1 pair never overlaps without covering every record.

### Hierarchy

- CancelledOrder
- ShippedOrder

### Pairs

| A | B | relationship | evidence |
|---|---|---|---|
| CancelledOrder | ShippedOrder | CancelledOrder and ShippedOrder never overlap. | Proven impossible, CancelledOrder and ShippedOrder together: this must be a CancelledOrder (from part 1), and must not be one (from the prohibition 1: never (Shipment where order is CancelledOrder)).<br>Shown possible, CancelledOrder outside ShippedOrder: a checked example of 2 records (Order, Cancellation)<br>Shown possible, ShippedOrder outside CancelledOrder: a checked example of 2 records (Order, Shipment)<br>Shown possible, outside both: a checked example of 1 record (Order)<br>Example, CancelledOrder outside ShippedOrder: #0 Order (this): reference="text 1"; #1 Cancellation (a Cancellation of this): requestedOn=2024-10-04, order=#0 |

### Diagram

```mermaid
graph TD
  CancelledOrder["CancelledOrder"]
  ShippedOrder["ShippedOrder"]
  CancelledOrder -. never overlap .- ShippedOrder
```

## Facts that the rules keep

The map also asked its questions with the facts that the rules keep, which the checker proves by induction over the transactions (the same search that the refusal report makes). The search took 0 ms. A fact holds in every state that the acts and the rules can produce. Candidates that the search could not prove are left out (0 of them). The answers as written stay the primary answers.

The search found no fact.

## Relationships that the rules make stronger

The facts change no relationship.
