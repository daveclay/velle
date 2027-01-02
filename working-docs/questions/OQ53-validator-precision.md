# OQ53 — Legitimate specs that a check refuses

**Status:** opened 2026-10-14 from the peptides and pharmacy passes. Brought up to date on 2027-01-02, after Velle's own prover replaced Z3 (OQ333). Needs no decision today. Entries 1 and 3 are still refused. Entry 2 is accepted and leaves a spelling to restore in an example. Entry 5 will bring one decision to Dave once its spec is written.

**In plain terms:** some checks refuse a spec that is right, and the author has to rewrite the business to get past the check. Each entry below names the check, the spelling it refuses, what an author writes today instead, and what the check would need to see. Fixing an entry only ever removes an error.

**See:** `checks.md` V6, V24, V25, and V9 (what the prover works out) · the header of `compiler/src/main/kotlin/velle/Validator.kt` (which checks ask the prover, and what is not built) · OQ289 in the settled table of `working-docs/QUESTIONS.md` (V10 takes a refusal over an act that is not stored as given) · OQ16 (calibration against realistic specs)

---

## The labels this file uses

The two passes that opened this OQ numbered their findings. S is a finding of the peptides pass, over `examples/peptides/peptides.velle`. P is a finding of the pharmacy pass, over `examples/pharmacy/pharmacy.velle`.

| Label | What it is | Where it stands |
|---|---|---|
| S6 | A capture of the base shape's own derived property is refused by V6 | Entry 1, still refused |
| S7 | A `never` over a field a rule assigns was refused by V10 | Proven since OQ257, under "What has left this file" |
| P4 | A `never` over a balance that is a `sum`, beside a rule that can only raise the balance, was refused by V29 | Settled, under "What has left this file" |
| P5 | A `never` over a field a rule assigns, where the act bounds the value | Proven since OQ289, under "What has left this file" |
| P6 | A delete whose condition rules out the holder of a reference was refused by V24 | Entry 4, accepted since OQ311 |
| P7 | A guard written through a named refinement over `is not empty` was refused by V16 | Entry 2, accepted since OQ257 |

## 1. V6 refuses a capture of the base shape's own derived property (S6)

Still refused. `working-docs/examples/survey/70-capture-own-derived-refused.velle` shows it:

```
shape Trial as act {
    name: text
    closed: boolean initially false
    meanScore: decimal = if count(scores) == 0 then 0.0 else sum(scores, value) / count(scores)   -- derived on the base shape
}

shape Score as act {
    trial: one Trial
    value: decimal
}

shape ClosedTrial = Trial where closed {
    captured meanScoreAtClose: decimal = meanScore   -- [V6]: reads Score.trial and Score.value beyond the base shape
}
```

`meanScore` is declared on `Trial` itself, so it has a value for every trial at every moment. V6 looks through it, finds it reading `Score`, and refuses because `closed` says nothing about `Score`. In `examples/peptides/peptides.velle` the first draft captured `efficacy` on `CompleteTrial` this way. The example records the value in `GreenhouseResult` from the rule `RecordGreenhouseResult` instead, which reads the same number at the same commit. The cost is that `captured` cannot be used for the most natural case in that domain.

**Wanted:** V6 accepts a capture of a derived property declared on the base shape.

## 2. A guard written through a named refinement over `is not empty` (P7)

Accepted since OQ257. The guard proof now asks the prover whether the rule's body takes the record out of its condition (`GuardProofTest`, "a refinement over an inverse collection the body adds to is a guard"):

```
shape StockLot as act {
    code: text
    recalled: boolean
}

shape Quarantine as act {
    lot: one StockLot
    reason: text
}

shape RecalledLot = StockLot where recalled

shape QuarantinedLot = StockLot where quarantines is not empty   -- true once any Quarantine points at the lot

rule QuarantineRecalled when (RecalledLot where this is not QuarantinedLot) {
    Quarantine from { lot: this, reason: "recalled" }   -- accepted: the new Quarantine makes the lot a QuarantinedLot
}
```

`examples/pharmacy/pharmacy.velle` still spells both quarantine rules, `QuarantineExpired` and `QuarantineRecalled`, with `not exists Quarantine for this`, and its comment above `QuarantineReason` says the proof does not look through a named refinement. The comment is no longer true.

**Wanted:** the example spells the guard as the business says it, and the comment goes.

## 3. V25 refuses a delete that two time windows keep apart, when the window is written inline

Half of this entry is closed. OQ37 accepted that V25 refused the spec below, since telling a 90-day condition from a 3-day one needed arithmetic over dates that the check did not have. The prover has that arithmetic. V25 now accepts the spec when the 3-day test is a named refinement (`working-docs/examples/survey/72-reminder-window-prune-workaround.velle`), and still refuses it when the test is written inline (`working-docs/examples/survey/72-reminder-window-prune-refused.velle`):

```
shape Invoice as act {
    code: text
    due: Date
}

shape OverdueInvoice = Invoice where due < today

shape Reminder {
    invoice: one Invoice? initially required   -- goes absent if the invoice is deleted
    sentOn: Date
}

rule RemindOverdue
    when (OverdueInvoice where
          not exists (Reminder where invoice == this and sentOn > today - 3 days))   -- fires only while no reminder of the last 3 days exists
    on Daily {
    Reminder from { invoice: this, sentOn: today }   -- the reminder is the record that stops the rule firing again
}

rule PruneOldReminders when (Reminder where sentOn < today - 90 days) on Monthly {
    delete this   -- [V25]: "it can delete any 'Reminder'", though one older than 90 days is outside the 3-day test
}
```

The workaround names the window and reads it:

```
shape RecentReminder = Reminder where sentOn > today - 3 days   -- the 3-day window, given a name

rule RemindOverdue
    when (OverdueInvoice where not exists RecentReminder for this)   -- V25 asks the prover about RecentReminder, and the delete is accepted
    on Daily {
    Reminder from { invoice: this, sentOn: today }
}
```

V25 asks the prover whether the delete can reach the shape the `exists` names. For the inline spelling that shape is `Reminder`, and the filter after `where` is not part of what it asks. `checks.md` V25 already says the delete is accepted when its condition and "the deleted record's membership in what the read reads" never hold together, so the inline filter is within what the page states.

OQ37 also asked for a data point: whether realistic specs force the other rewrite, a `lastRemindedOn` field on the invoice, often enough to justify a sharper check. No pass has produced one, and the named refinement makes that rewrite unnecessary for this case.

**Wanted:** V25 reads the filter of an inline `exists` as it reads a named refinement.

## 4. V24 and a delete whose condition rules out the holder (P6)

Closed. V24 (a required reference and a rule that deletes) accepts `working-docs/examples/survey/71-delete-condition-excludes-holder-refused.velle` since OQ311: the compiler asks nothing of a rule that an act sets off, and the runtime turns away a delete that would leave a fill pointing at nothing.

## 5. A delete beside a stored total or a nightly copy

Not checked since it was written, and no example exercises it. A derived property is worked out again when a record it adds up is deleted: `balance = amount - sum(payments, amount)` jumps when a `Payment` goes, and the invoice may be overdue again and reminded again. That is right for a derived property. What OQ37 flagged and left without a ruling is a value that was stored from such a sum, a running total a rule keeps or a copy a nightly rule takes (Reference §19, §20). The stored value is not worked out again, and no check says so.

**Wanted:** a spec that deletes a record such a stored value was computed from, and then a decision from Dave on whether V25 names the stored value as it names a guard.

## 6. Smaller gaps

- The header of `compiler/src/main/kotlin/velle/Validator.kt` lists what is not built: V12 for a read of one record of a base shape, which is checked while the system runs (`singular_references.md`), and the advisories A1 and A3.
- A `latest` or `first` that finds two candidates made in one transaction fails at runtime (Reference §10). No check finds it at compile time.
- A comparison that holds does not show a read through a selection present. After `first(rows by key).newKey == "a"`, the read `first(rows by key).newKey` is still treated as possibly absent. Only `is some` on the read shows it present (`selectionNarrowingOf` in `compiler/src/main/kotlin/velle/ExprTypes.kt`).

## What has left this file

- **S7, a `never` over a field a rule assigns.** Proven rule by rule since OQ257 (`NeverProofTest`, "a rule that only adds a positive amount keeps a balance that never goes below zero").
- **P5, the same where the act bounds the value.** Proven since OQ289: `never (Drug where reorderPoint < 0)` stands in `examples/pharmacy/pharmacy.velle` beside the refusal `never (SetReorderPoint where reorderPoint < 0)`, and V10's proof takes that refusal as holding before the rule that copies the value (`NeverProofTest`, "a request turned away below zero keeps the stored value its rule copies at zero or more").
- **P4, a balance that is a `sum`.** Settled by OQ288 and OQ311. `examples/pharmacy/pharmacy.velle` keeps its constraint on the stock balance and compiles with no notice.
- **The lookups by name of survey files 03 and 09, and the two deletes of survey files 66.** Settled by OQ288 and OQ311. They validate, except for two of the files numbered 09, which F2 (type checking) refuses because a text stands where a record belongs.

## Work items

- [ ] Let V6 accept a capture of a derived property declared on the base shape, and move `70-capture-own-derived-refused.velle` to accepted (entry 1).
- [ ] Spell the guards of `QuarantineExpired` and `QuarantineRecalled` in `examples/pharmacy/pharmacy.velle` as `this is not QuarantinedLot`, remove the comment that says the proof does not look through the refinement, and regenerate the example's output (entry 2).
- [ ] Let V25 read the filter of an inline `exists` as it reads a named refinement, so that `72-reminder-window-prune-refused.velle` validates (entry 3).
- [ ] Take `71-delete-condition-excludes-holder-refused.velle` out of the survey folder, or rename the file, now that the spec validates (entry 4).
- [ ] Write a spec that deletes a record a stored total or a nightly copy was computed from, and bring Dave the decision on whether V25 names the stored value (entry 5).
- [ ] Build what the header of `Validator.kt` lists as not built: V12 for a read of one record of a base shape, and the advisories A1 and A3 (entry 6).
- [ ] Add a compile-time check that a `latest` or `first` cannot find two candidates made in one transaction (entry 6).
- [ ] Read a comparison that holds as showing a read through a selection present, as `is some` does (entry 6; residue of OQ143, settled table).
