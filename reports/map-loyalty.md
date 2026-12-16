# Refinement map: loyalty

The map took 18 ms, with prohibitions set to all. Every relationship below is proven by the tableau, or shown by one of the tableau's sketches. Anything else is reported as not settled.

## Purchase

Purchase has 2 refinements. 1 pair partly overlaps.

### Hierarchy

- QualifiedPurchase
- VipPurchase

### Pairs

| A | B | relationship | evidence |
|---|---|---|---|
| QualifiedPurchase | VipPurchase | QualifiedPurchase and VipPurchase partly overlap. | Shown possible, QualifiedPurchase and VipPurchase together: a checked example of 2 records (Purchase, Member)<br>Shown possible, QualifiedPurchase outside VipPurchase: a checked example of 2 records (Purchase, Member)<br>Shown possible, VipPurchase outside QualifiedPurchase: a checked example of 2 records (Purchase, Member)<br>Shown possible, outside both: a checked example of 2 records (Purchase, Member)<br>Example, QualifiedPurchase and VipPurchase together: #0 Purchase (this): amount=100, member=#1; #1 Member (this.member): name="text 1", tier="gold", referrer=none |

### Diagram

```mermaid
graph TD
  QualifiedPurchase["QualifiedPurchase"]
  VipPurchase["VipPurchase"]
```

## Member

Member has 1 refinement. There are no pairs to compare.

### Hierarchy

- CertifiedMember

### Pairs

There are no pairs to compare.

### Diagram

```mermaid
graph TD
  CertifiedMember["CertifiedMember"]
```

## Facts that the rules keep

The map also asked its questions with the facts that the rules keep, which the checker proves by induction over the transactions (the same search that the refusal report makes). The search took 12 ms. A fact holds in every state that the acts and the rules can produce. Candidates that the search could not prove are left out (0 of them). The answers as written stay the primary answers.

- bound `Purchase.amount > 0` (id 1000000).
  - the act Purchase: the prohibitions about Purchase give amount > 0
  - no rule writes Purchase.amount

## Relationships that the rules make stronger

The facts change no relationship.
