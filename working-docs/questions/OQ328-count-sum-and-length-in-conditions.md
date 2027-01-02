# OQ328 — Two kinds of contradiction that V39 still misses: the length of a text, and a sum over no records

**Status:** opened 2026-12-08, when the investigation was moved out of OQ282. Rewritten 2027-01-02, because Velle's own prover replaced Z3 (OQ333) and now catches most of what this file listed. Needs no decision.

**In plain terms:** some conditions can never be true, such as a text shorter than zero characters, or payments that add up to more than zero when there are no payments. The compiler should refuse them, and accepts both today.

**See:** `wiki/Normative/checks.md` V39 (a condition no record can meet) and V9 (what the prover works out) · `prover/` (the prover) · OQ282, which decides what the compiler says when the prover cannot tell

---

## 1. What runs today

Each row is a condition that no record can meet. The specs were compiled on 2027-01-02. The four specs whose names begin `76-depth-3-count` under `working-docs/examples/survey/` are checked in, and the rows marked "no" have no checked-in spec yet (§3).

```
shape Invoice as act { total: decimal }
shape Payment as act { invoice: one Invoice, amount: decimal }
shape Post as act { body: text, title: text, first: integer, second: integer }
```

| Condition | What V39 does | Checked in |
|---|---|---|
| `Post where length(body) < 0` | Accepts, a contradiction missed | no |
| `Post where length(body) >= 40 and body == "short"` | Accepts, a contradiction missed | no |
| `Post where body == title and length(body) >= 40 and length(title) < 3` | Accepts, a contradiction missed | no |
| `Invoice where count(Payment for this) == 0 and sum(Payment for this, amount) > 0` | Accepts, a contradiction missed | no |
| `Invoice where not exists (Payment for this) and sum(Payment for this, amount) > 0` | Accepts, a contradiction missed | no |
| `Invoice where exists Payment for this and count(Payment for this) == 0` | Refuses | no |
| `Post where first == second and first / 2 > 10 and second / 2 < 3` | Refuses | no |
| `Invoice where count(Payment where invoice == this and amount > 5 and amount < 3) > 0` | Refuses | no |
| One count three levels deep, spelled in two ways, above zero and also zero | Refuses | `76-depth-3-count-same-records-accepted.velle` |

The rows with a division and with a deep count were misses under Z3. The name of the survey file still ends in `accepted`, from that time.

## 2. What the prover needs to know

- The length of a text is never below zero.
- The length of a text that the condition states is known, so `body == "short"` gives a length of five.
- Two equal texts have equal lengths.
- A sum over no records is zero.

V39 already promises to refuse a condition that no record can meet, which is why no decision is needed.

## 3. Work items

- [ ] Write a failing test for each row of §1 that V39 misses, and a passing test for each row that V39 refuses.
- [ ] Teach the prover the four facts of §2.
- [ ] Rename `working-docs/examples/survey/76-depth-3-count-same-records-accepted.velle`, which the compiler now refuses, and correct the row for that file in the survey README.
- [ ] Delete the branch `oq328` with Dave's agreement, and the Z3 probes on the branch `oq282` with that branch (OQ282).
