# Refinement maps of the examples

Each row counts the pairs of refinements over one spec, sorted into the relationships that the tableau could settle. Pairs that involve an empty refinement are not counted. The counts are the answers as written; the column "stronger given the rules" counts the pairs whose relationship the facts that the rules keep make stronger.

| spec | refinements | empty | pairs | same | always a | split | never overlap | partly overlap | not settled | skipped | facts | stronger given the rules | ms |
|---|---|---|---|---|---|---|---|---|---|---|---|---|---|
| [batches](map-batches.md) | 4 | 0 | 6 | 0 | 0 | 0 | 3 | 3 | 0 | 1 | 2 | 0 | 178 |
| [billing](map-billing.md) | 8 | 0 | 11 | 0 | 1 | 1 | 3 | 6 | 0 | 0 | 4 | 0 | 211 |
| [00-billing](map-00-billing.md) | 8 | 0 | 11 | 0 | 1 | 1 | 3 | 6 | 0 | 0 | 4 | 0 | 104 |
| [01-tidy](map-01-tidy.md) | 8 | 0 | 11 | 0 | 1 | 1 | 3 | 6 | 0 | 0 | 4 | 0 | 66 |
| [02-discounts](map-02-discounts.md) | 8 | 0 | 11 | 0 | 1 | 1 | 3 | 6 | 0 | 0 | 3 | 0 | 51 |
| [03-remind-issued](map-03-remind-issued.md) | 8 | 0 | 11 | 0 | 2 | 1 | 3 | 5 | 0 | 0 | 3 | 0 | 45 |
| [04-nudge](map-04-nudge.md) | 8 | 0 | 11 | 0 | 2 | 1 | 3 | 5 | 0 | 0 | 3 | 0 | 38 |
| [05-zero-total-receipts](map-05-zero-total-receipts.md) | 8 | 0 | 11 | 0 | 2 | 1 | 3 | 5 | 0 | 0 | 3 | 0 | 28 |
| [06-payments-positive](map-06-payments-positive.md) | 8 | 0 | 11 | 0 | 2 | 1 | 3 | 5 | 0 | 0 | 3 | 0 | 35 |
| [bookings](map-bookings.md) | 3 | 0 | 1 | 0 | 1 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 57 |
| [enrollment](map-enrollment.md) | 5 | 0 | 4 | 0 | 0 | 0 | 0 | 0 | 4 | 0 | 1 | 0 | 11 |
| [gallery](map-gallery.md) | 4 | 0 | 1 | 0 | 0 | 1 | 0 | 0 | 0 | 4 | 0 | 0 | 5 |
| [loyalty](map-loyalty.md) | 3 | 0 | 1 | 0 | 0 | 0 | 0 | 1 | 0 | 0 | 1 | 0 | 10 |
| [membership](map-membership.md) | 18 | 1 | 36 | 0 | 6 | 1 | 1 | 28 | 0 | 0 | 7 | 0 | 796 |
| [moderation](map-moderation.md) | 4 | 0 | 3 | 0 | 0 | 1 | 0 | 2 | 0 | 0 | 0 | 0 | 7 |
| [orders](map-orders.md) | 2 | 0 | 1 | 0 | 0 | 0 | 0 | 0 | 1 | 1 | 1 | 0 | 5 |
| [partition_drift](map-partition_drift.md) | 8 | 0 | 5 | 0 | 2 | 2 | 1 | 0 | 0 | 0 | 0 | 0 | 5 |
| [payments](map-payments.md) | 25 | 0 | 97 | 0 | 11 | 1 | 17 | 68 | 0 | 2 | 2 | 6 | 1018 |
| [peptides](map-peptides.md) | 44 | 0 | 61 | 0 | 14 | 8 | 2 | 37 | 0 | 2 | 18 | 0 | 626 |
| [pharmacy](map-pharmacy.md) | 53 | 0 | 120 | 0 | 20 | 7 | 35 | 54 | 4 | 2 | 13 | 0 | 2469 |
| [platelayout](map-platelayout.md) | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 3 | 0 | 4 |
| [shipping](map-shipping.md) | 2 | 0 | 1 | 0 | 0 | 0 | 1 | 0 | 0 | 0 | 0 | 0 | 0 |
| [vendors](map-vendors.md) | 2 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 |
| total | 241 | 1 | 425 | 0 | 66 | 29 | 84 | 237 | 9 | 12 | 75 | 6 | 5769 |

Closing step, over every spec: 842 questions tried to close collections, 784 ended in a checked example, 58 did not, 226 members were added, 6 questions stopped at a cap, 1392 ms.
Failures by reason: 6 x a limit of the closing step was reached, 43 x the closed collections cannot meet the comparisons, 9 x the evaluator could not decide something about the example.
