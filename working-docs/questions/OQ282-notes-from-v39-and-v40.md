# OQ282 — Whether V39 and V40 say so when the compiler cannot tell if a statement contradicts itself

**Status:** opened 2026-12-01 as residue of OQ281. Rewritten 2027-01-02, because Velle's own prover replaced Z3 (OQ333) and the counts this file rested on no longer hold. Needs Dave's decision: D1 awaits him.

**In plain terms:** the compiler refuses a condition that no record can ever meet, and an act that is always turned away. Sometimes the compiler cannot work out whether a condition is one of those. Today the compiler says nothing when that happens, so the author believes the condition was checked.

**See:** `wiki/Normative/checks.md` V39 (a condition no record can meet), V40 (an act every record of which is forbidden), and V9 (what the prover works out) · `compiler/src/main/kotlin/velle/validation/ContradictingStatementsCheck.kt`, where both checks are written · OQ328, which closes two of the gaps in what the prover works out

---

## 1. What runs today

V39 refuses a refinement, or a rule's condition, that no record can ever meet. V40 refuses an act when the constraints over the act turn every one away. Each check asks the prover, and the prover gives one of three answers:

- **No record can meet the condition.** The compiler refuses the spec.
- **Some record meets the condition.** The runtime confirms the record, and the compiler rightly says nothing.
- **The prover cannot tell.** The compiler says nothing here either. `checks.md` states this for both checks.

Other checks speak up in the third case. Since OQ333, a question that the prover cannot settle compiles with a notice, which is a message that only informs. V39 and V40 are left out of that.

### How often the prover cannot tell

Counted on 2027-01-02 over every spec that validates under `examples/` and `working-docs/examples/survey/`. The test that counted is not checked in, so the first work item pins the numbers. The count for V40 also asked about constraints that V40 itself leaves out, so the real number may be a little lower.

| Check | The prover shows a record | The prover cannot tell |
|---|---|---|
| V39 | 696 | 26 |
| V40 | 107 | 6 |

About half of the 32 are conditions with a part the prover does not work out, such as the pattern in `ProductInFamily` in `examples/orders/orders.velle`. In the others the prover found a record, and the runtime did not confirm that record, as for `AllergyConflict` in `examples/pharmacy/pharmacy.velle`.

With Z3, a notice for every open answer would have printed 201 notices, and 151 of those came from harmless conditions such as `exists Issuance for this`. The prover now answers such a condition, so there is no longer a large harmless group to keep quiet about.

## 2. What to decide

### D1. V39 and V40 give a notice when the prover cannot tell

When the prover cannot tell whether a condition can ever be met, or whether an act can ever be accepted, does the compiler say so in a notice?

```
shape Post as act {
    body: text
}

shape LongPost = Post where length(body) >= 40   -- fine, and the compiler says nothing
shape OddPost = Post where length(body) < 0      -- no post can meet this, and the compiler says nothing
```

The recommendation is yes. The same silence covers both lines today, and the author cannot tell them apart.

**If we do it**
- Pro: V39 and V40 follow the same rule as the other checks that ask the prover.
- Pro: an author learns that a condition was not checked, and can test the condition by hand.
- Con: up to 32 new notices on the example and survey specs, most of them on conditions that are fine.

**If we don't**
- Pro: no new messages.
- Con: a contradiction that the prover misses stays hidden, as in `OddPost`.
- Con: silence keeps meaning two things: "checked and fine", and "not checked".

#### Proposed changes

- `compiler/src/main/kotlin/velle/validation/ContradictingStatementsCheck.kt`: V39 and V40 give a notice when the prover cannot tell, with the prover's reason.
- `wiki/Normative/checks.md`, V39 and V40: the sentences that say an unsettled question draws nothing are replaced.

**Decided:**

## 3. Work items

- [ ] Write a test that counts the open answers of V39 and V40 over the example and survey specs, so that the table in §1 is pinned.
- [ ] Build what D1 decides.
- [ ] Delete the branches `oq282` and `oq282-every-answer-noted` with Dave's agreement. Both were written against Z3.
