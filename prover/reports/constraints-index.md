# Constraints in the examples

Each spec was mapped with constraints off, with only the constraints that no rule can move (between), and on every constraint (all). The columns "off to between" and "between to all" count the pairs of refinements whose classification differs between two settings. The columns for empty refinements, empty shapes, node-limit questions, and time give the numbers for off, between, and all, in that order.

| spec | pairs | off to between | between to all | off to all | proof gained | certainty lost | empty refinements | empty shapes | constraints not used (between, all) | node-limit questions | could not tell | ms |
|---|---|---|---|---|---|---|---|---|---|---|---|---|
| [batches](constraints-batches.md) | 6 | 0 | 0 | 0 | 0 | 0 | 0 / 0 / 0 | 0 / 0 / 0 | 2, 2 | 0 / 0 / 0 | 0 / 0 / 0 | 54 / 81 / 35 |
| [billing](constraints-billing.md) | 11 | 0 | 0 | 0 | 0 | 0 | 0 / 0 / 0 | 0 / 0 / 0 | 0, 0 | 0 / 0 / 0 | 0 / 0 / 0 | 80 / 59 / 41 |
| [00-billing](constraints-00-billing.md) | 11 | 0 | 0 | 0 | 0 | 0 | 0 / 0 / 0 | 0 / 0 / 0 | 0, 0 | 0 / 0 / 0 | 0 / 0 / 0 | 40 / 42 / 37 |
| [01-tidy](constraints-01-tidy.md) | 11 | 0 | 0 | 0 | 0 | 0 | 0 / 0 / 0 | 0 / 0 / 0 | 0, 0 | 0 / 0 / 0 | 0 / 0 / 0 | 24 / 38 / 31 |
| [02-discounts](constraints-02-discounts.md) | 11 | 0 | 0 | 0 | 0 | 0 | 0 / 0 / 0 | 0 / 0 / 0 | 0, 0 | 0 / 0 / 0 | 0 / 0 / 0 | 23 / 27 / 21 |
| [03-remind-issued](constraints-03-remind-issued.md) | 11 | 0 | 0 | 0 | 0 | 0 | 0 / 0 / 0 | 0 / 0 / 0 | 0, 0 | 0 / 0 / 0 | 0 / 0 / 0 | 25 / 18 / 25 |
| [04-nudge](constraints-04-nudge.md) | 11 | 0 | 0 | 0 | 0 | 0 | 0 / 0 / 0 | 0 / 0 / 0 | 0, 0 | 0 / 0 / 0 | 0 / 0 / 0 | 17 / 22 / 20 |
| [05-zero-total-receipts](constraints-05-zero-total-receipts.md) | 11 | 0 | 0 | 0 | 0 | 0 | 0 / 0 / 0 | 0 / 0 / 0 | 0, 0 | 0 / 0 / 0 | 0 / 0 / 0 | 12 / 16 / 14 |
| [06-payments-positive](constraints-06-payments-positive.md) | 11 | 0 | 0 | 0 | 0 | 0 | 0 / 0 / 0 | 0 / 0 / 0 | 0, 0 | 0 / 0 / 0 | 0 / 0 / 0 | 11 / 15 / 16 |
| [bookings](constraints-bookings.md) | 1 | 0 | 0 | 0 | 0 | 0 | 0 / 0 / 0 | 0 / 0 / 0 | 2, 0 | 0 / 0 / 0 | 0 / 0 / 0 | 2 / 1 / 1 |
| [enrollment](constraints-enrollment.md) | 4 | 0 | 0 | 0 | 0 | 0 | 0 / 0 / 0 | 0 / 0 / 0 | 0, 0 | 0 / 0 / 0 | 0 / 0 / 0 | 4 / 6 / 12 |
| [gallery](constraints-gallery.md) | 1 | 0 | 0 | 0 | 0 | 0 | 0 / 0 / 0 | 0 / 0 / 0 | 1, 1 | 0 / 0 / 0 | 0 / 0 / 0 | 2 / 1 / 6 |
| [loyalty](constraints-loyalty.md) | 1 | 0 | 0 | 0 | 0 | 0 | 0 / 0 / 0 | 0 / 0 / 0 | 0, 0 | 0 / 0 / 0 | 0 / 0 / 0 | 2 / 3 / 2 |
| [membership](constraints-membership.md) | 42 | 6 | 0 | 6 | 6 | 0 | 0 / 1 / 1 | 0 / 0 / 0 | 2, 0 | 0 / 0 / 0 | 0 / 0 / 0 | 48 / 29 / 29 |
| [moderation](constraints-moderation.md) | 3 | 0 | 0 | 0 | 0 | 0 | 0 / 0 / 0 | 0 / 0 / 0 | 1, 1 | 0 / 0 / 0 | 0 / 0 / 0 | 1 / 2 / 4 |
| [orders](constraints-orders.md) | 1 | 0 | 0 | 0 | 0 | 0 | 0 / 0 / 0 | 0 / 0 / 0 | 0, 0 | 0 / 0 / 0 | 0 / 0 / 0 | 1 / 1 / 0 |
| [partition_drift](constraints-partition_drift.md) | 5 | 0 | 0 | 0 | 0 | 0 | 0 / 0 / 0 | 0 / 0 / 0 | 0, 0 | 0 / 0 / 0 | 0 / 0 / 0 | 10 / 2 / 2 |
| [payments](constraints-payments.md) | 97 | 0 | 0 | 0 | 0 | 0 | 0 / 0 / 0 | 0 / 0 / 0 | 0, 0 | 0 / 0 / 0 | 0 / 0 / 0 | 322 / 275 / 249 |
| [peptides](constraints-peptides.md) | 61 | 4 | 0 | 4 | 0 | 0 | 0 / 0 / 0 | 0 / 0 / 0 | 1, 0 | 0 / 0 / 0 | 0 / 0 / 0 | 270 / 252 / 273 |
| [pharmacy](constraints-pharmacy.md) | 120 | 3 | 7 | 10 | 8 | 2 | 0 / 0 / 0 | 0 / 0 / 0 | 14, 0 | 0 / 0 / 0 | 0 / 0 / 0 | 107 / 431 / 872 |
| [platelayout](constraints-platelayout.md) | 0 | 0 | 0 | 0 | 0 | 0 | 0 / 0 / 0 | 0 / 0 / 0 | 0, 0 | 0 / 0 / 0 | 0 / 0 / 0 | 0 / 0 / 0 |
| [shipping](constraints-shipping.md) | 1 | 1 | 0 | 1 | 1 | 0 | 0 / 0 / 0 | 0 / 0 / 0 | 0, 0 | 0 / 0 / 0 | 0 / 0 / 0 | 0 / 0 / 0 |
| [vendors](constraints-vendors.md) | 0 | 0 | 0 | 0 | 0 | 0 | 0 / 0 / 0 | 0 / 0 / 0 | 1, 0 | 0 / 0 / 0 | 0 / 0 / 0 | 0 / 0 / 1 |
| total | 431 | 14 | 7 | 21 | 15 | 2 | 0 / 1 / 1 | 0 / 0 / 0 | 24, 4 | 0 / 0 / 0 | 0 / 0 / 0 | 1055 / 1321 / 1691 |
