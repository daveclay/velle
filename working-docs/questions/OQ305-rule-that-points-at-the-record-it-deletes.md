# OQ305 — What the compiler says about a rule that points a required reference at the record the rule deletes

**Status:** opened 2026-12-04 from the costs of OQ295's decision D4, kept at Dave's request. Needs no decision: D1 and D2 are decided. The build of D2 is under way. Checked again and cut down on 2027-01-01.

**In plain terms:** A spec can hold a rule that makes a new record pointing at a seller and deletes that same seller. The new record would be left pointing at a seller who is gone, so Velle turns every such act away. The compiler accepts the spec and says nothing, and the author finds out only when the system runs.

**See:** Reference §12, "Deleting a record that others point at" (a required reference holds the record it points at) · `checks.md` V24 (what the compiler asks of a rule that deletes), V40 (an act that can never be accepted is an error), V15 (the message the same commit draws as two rules) · `compiler/src/main/kotlin/velle/validation/ReferentialCompletenessCheck.kt` (the code of V24) · OQ164 in `working-docs/QUESTIONS.md` (the same question as D2, opened 2026-11-21) · OQ311 in the settled table of `working-docs/QUESTIONS.md`

---

## 1. What runs today

A transaction that would leave a required reference pointing at a deleted record is turned away where the transaction closes. The author writes nothing for that (Reference §12).

The compiler also refuses one kind of rule that could never get past that limit. A rule that deletes `listing.seller` and keeps `listing` would have every act turned away, so the rule is an error under V24 (a required reference and a rule that deletes) (`HeldRecordTest`, "a rule that deletes the record a required reference of a record it keeps points at is refused").

The case of this OQ has the same result and no message:

| Spec | What the compiler says | What the runtime does |
|---|---|---|
| `working-docs/examples/survey/24-delete-and-point-at-one-rule-accepted.velle`, one rule creates the listing and deletes the seller | nothing | Every `CloseAccount` is turned away (`HeldRecordTest`, "a rule that points a new record at the record it deletes is refused on every request"). |
| `working-docs/examples/survey/24-delete-and-point-at-two-rules-refused.velle`, the same commit as two rules | V15 refuses the spec, because the order of the two rules is not stated. The message does not name the cause. | nothing runs |

## 2. What to decide

| Label | What the label names |
|---|---|
| D1 | When a sentence on an act that asks `is held` is read (answered by OQ311) |
| D2 | What the compiler says about a rule that points a required reference at the record the rule deletes |
| Option A, B, C | The options of D2, defined under its heading |

### D1. When a sentence on an act that asks `is held` is read · Decided 2026-12-06

Is a sentence on an act that asks `is held` always read where the transaction closes, whatever the rest of the spec holds?

**Decided:** No, by OQ311 (D7), 2026-12-06. The sentence is read when the act arrives, as every sentence on an act is. The runtime turns away a transaction that leaves a required reference pointing at a deleted record, so a hand-over followed by a delete needs no sentence (Reference §12; `HeldRefusalMomentTest`).

### D2. What the compiler says about a rule that points a required reference at the record the rule deletes · Decided 2027-01-01

Does the compiler refuse a spec whose rule deletes a record and, in the same rule, points a required reference at that same record?

**Recommendation: yes, an error under V24 (option A).** V24 already refuses a rule when every firing would leave a required reference pointing at a deleted record. This rule is the same mistake, made with a new record in place of a stored one. OQ164 asks the same question, so deciding D2 settles OQ164.

`working-docs/examples/survey/24-delete-and-point-at-one-rule-accepted.velle`:

```velle
shape Seller as act {
    name: text
}

shape Listing as act {
    title: text
    seller: one Seller                 -- a required reference: a listing holds its seller
}

act CloseAccount {                     -- never stored
    seller: one Seller
}

-- read when the act arrives: turns away a seller whom a stored listing already points at.
-- The sentence plays no part in the mistake below, which happens after the act arrives.
never (CloseAccount where seller is held)

rule ApplyClose when CloseAccount {
    Listing from { title: "Closed", seller: seller }    -- creates a listing that points at the act's seller
    delete seller                                       -- deletes that seller; the new listing still points at the seller
}
-- today: compiles with no message. Every CloseAccount is turned away where the transaction closes.
-- option A: an error under V24, naming the creation and the delete.
-- option B: an advisory with the same text.
-- option C: as today.
```

The check is narrow, so that a hand-over still compiles. The rule deletes a path, and the same rule gives that same path, spelled the same way, to a required reference of a record the rule creates or changes. `shop.manager = successor` beside `delete departing` names two paths and draws nothing. A caller who names one employee as both is still turned away only at run time (`HeldRecordTest`, "a handover naming one employee as both is refused, and nothing changes").

**Option A. An error under V24.**
- Pro: no spec ships a rule whose every act is turned away without a word from the compiler, and the message names the cause.
- Pro: the option matches what the compiler does already, in V24 for a stored record and in V40 for an act that can never be accepted.
- Con: the option leans against "the compiler errors when a statement's meaning is undefined". The meaning here is defined: every act is turned away.
- Con: the check reads the spelling, so a rule that reaches one record by two different paths draws nothing.

**Option B. An advisory.**
- Pro: the option follows the principle on errors and advisories as written.
- Con: an explicit spelling silences an advisory, and there is none to offer. No author means "turn every act away".

**Option C. Nothing, as today.**
- Pro: nothing to build.
- Con: the author finds out at run time, when every act is turned away because of a listing that the act's own rule made.

#### Proposed changes

For option A:

- `compiler/src/main/kotlin/velle/validation/ReferentialCompletenessCheck.kt`: a rule that deletes a path and points a required reference at the same path is an error under V24.
- `compiler/src/test/resources/diagnostics/`: a spec for the new message, and `wiki/Normative/diagnostics.md` regenerated.
- `wiki/Normative/checks.md` V24: "with one exception" becomes two exceptions, and the second is described.
- `compiler/src/test/kotlin/velle/shapes/HeldRecordTest.kt`: "a rule that points a new record at the record it deletes is refused on every request" becomes a test that the spec does not compile.
- `working-docs/examples/survey/24-delete-and-point-at-one-rule-accepted.velle` and `24-delete-and-point-at-two-rules-refused.velle`: deleted in the settling commit, with their README rows, through `tools/work`.
- `working-docs/QUESTIONS.md`: OQ164 is closed through `tools/work`.

**Decided:** Yes, option A (Dave, 2027-01-01). The compiler refuses the spec with an error under V24. This settles OQ164.

## 3. Work items

- [x] Build what D2 decides, from its "Proposed changes" list.
- [x] Close OQ164 when D2 is decided, since the two are one question.
