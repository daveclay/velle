# Refusals: pharmacy

A constraint is a `never` or a `requires` over a kept shape, and the constraint must hold in the settled state at the end of a transaction. A required reference that points at a record also holds that record in place. A rule can write a state that a constraint refuses, and Velle then rolls the whole transaction back, including the act that started the transaction, and keeps no record of the refusal. A prohibition over a transient act is different: Velle checks the prohibition once, when the act arrives, so no rule can break the prohibition. For each rule and each constraint that the rule moves, the tableau asked two questions, starting from a state that the rule can read with the trigger of the rule holding. The first question is whether the state that the rule writes can meet the forbidden configuration. When the answer is yes, the second question is whether the rule can also write a state outside the forbidden configuration. A spec is invalid only when the spec contradicts itself whatever the input, so only a rule for which the second answer is no is an error: every firing of the rule leaves a state that the constraint refuses, and the rule can never succeed. When the second answer is yes, some input is refused when the transaction ends instead of at the door, and the report sorts those inputs by what the author probably expected. The report lists two kinds by default, because the author may not have seen them coming. In the first kind, a refusal of the act checks a value that the constraint also reads, and some inputs pass that refusal and are still refused at the end. In the second kind, no refusal reads the value, although the constraint depends only on fields of the act and on literals, so the door could decide the answer from the input alone. Every other input that is refused at the end depends on the books, for example on a key, a count, a held reference, or a field of another record. Such a refusal cannot move to the door, and a spec often means it. The report counts those inputs and lists them only when the command runs with `--all-inputs`. None of these cases is an error.

## Summary

| answer | questions |
|---|---|
| error | 0 |
| inputs refused at transaction end: door refusal with a gap | 0 |
| inputs refused at transaction end: value check that the door could make | 0 |
| inputs refused at transaction end: depend on the books | 5 |
| rule can never fire | 0 |
| could not tell | 0 |
| safe | 8 |
| writes against undeletable and frozen: error | 0 |
| writes against undeletable and frozen: could not tell | 0 |
| writes against undeletable and frozen: safe | 3 |
| required fields given an empty selection: error | 0 |
| required fields given an empty selection: the act can come back refused | 0 |
| required fields given an empty selection: could not tell | 0 |
| required fields given an empty selection: safe | 2 |

The tableau took 1729 ms. The witness searches added 12022 ms (at most 12 steps and 10 seconds for each search).

The witness rule: an error or a scheduled error stays an error only when a sequence of transactions from empty books, run by the concrete run, reaches a state from which the finding ends forbidden. The sequence is the witness, and the sections below show the witness as the proof. A finding without a witness becomes "could not tell", with the reason that stopped the search. No finding of this spec was turned into "could not tell" in this way.

## Errors

None.

## Scheduled rules: a firing can end in a forbidden state

None.

## Inputs that the door check leaves to the end of the transaction: a refusal with a gap

None.

## Inputs that the door check leaves to the end of the transaction: a value check that the door could make

None.

## Inputs refused when the transaction ends because of the books

5 cases are not listed, because the refusal depends on the books and the door cannot decide the answer from the input alone. Run the command with `--all-inputs` to list the cases.

## Could not tell

None.

## Rules that can never fire

None.

## Writes that an undeletable or frozen refinement forbids

A refinement can declare `undeletable`, which forbids every rule to delete a record while the record is a member, and `frozen`, which forbids every rule to write the named fields (or every stored field, for a bare `frozen`) of a record that was a member before the commit. These gates limit what the rules may do. They do not describe a state that an act is refused into, so the test is strict: one firing of a rule that meets a member is an error, even when other firings of the rule write harmlessly. Only a firing that can happen counts. Membership is judged in the state that the firing reads, so the question for the tableau is whether the trigger of the rule can hold together with membership in the refinement. When the tableau says no, the write is safe. Otherwise the finding is a suspected error, and it is an error only when the witness search finds a sequence of transactions from empty books that reaches a state in which the rule fires on a member.

3 of 3 pairs of a write and a gate are safe.

| rule | write | refinement | gate | why safe |
|---|---|---|---|---|
| ApplyWithdrawal | the deletion of priceChange | EffectivePrice | undeletable | The trigger of the rule cannot hold together with membership in EffectivePrice, in the state that the firing reads. this.priceChange must be an EffectivePrice (from part 2), and must not be one (from part 1, through the definition of ApplicableWithdrawal). |
| ApplyCorrection | the assignment prescription.directions | FilledPrescription | frozen | The trigger of the rule cannot hold together with membership in FilledPrescription, in the state that the firing reads. this.prescription must be a FilledPrescription (from part 2), and must not be one (from part 1, through the definition of ApplicableCorrection). |
| ApplyCorrection | the assignment prescription.quantity | FilledPrescription | frozen | The trigger of the rule cannot hold together with membership in FilledPrescription, in the state that the firing reads. this.prescription must be a FilledPrescription (from part 2), and must not be one (from part 1, through the definition of ApplicableCorrection). |

## Required fields that a selection may leave empty

A rule may fill a required field with a selection (`first(...)`, `latest(...)`, `(Shape for expr)`, or a key filter), by a `from` block, by an assignment, or through the `initially` of the field. When the selection matches nothing, the value is absent, and a required field cannot hold an absence, so the firing fails (Reference section 14). A firing inside the transaction of an act undoes the commit, and the act comes back refused. A firing `after commit` starts a transaction of its own: that transaction is undone, the commit of the act is kept, and the result of the act reports the failure. A firing on a schedule fails again at the next tick. The selection is read in the state before the commit of the firing, so the question for the tableau is whether the trigger of the rule can hold together with an empty selection in that state, with the prohibitions and the facts proven from the rules assumed. A rule that names a schedule (with or without `after commit`) gets the strict test, and so does a rule that fires inside a transaction that such a rule started: one reachable failing firing is an error, because the whole transaction is undone and the start fails again at its next try. Any other rule, including a rule with only `after commit`, is an error only when every firing fails; otherwise the answer is neutral, "the act can come back refused". An error needs a witness: a sequence of transactions from empty books that reaches a failing firing. Without a witness the answer is "could not tell".

2 of 2 fills are safe.

| rule | field | how the rule fills the field | why safe |
|---|---|---|---|
| NoticeRecall | reference | the creation of a RecallNotice record fills reference with latest(lot.recalls by issuedOn).reference | The trigger of the rule cannot hold together with an empty selection in any state of a transaction, given what every commit keeps. this.lot must have no Recall records related to it (from part 2), but a Recall of this.lot is required (from part 1, through the definition of RecalledLot). |
| RecordFill | unitPrice | the creation of a Fill record fills unitPrice with lot.drug.unitPrice | The trigger of the rule cannot hold together with an empty selection in the state that the firing reads. (a PriceChange of this.lot.drug).effectiveOn <= today must hold (from part 2), and (a PriceChange of this.lot.drug).effectiveOn > today must hold (from part 2), but the two cannot both be true. |

## Safe

For each pair below, the tableau showed that the written state never meets the forbidden configuration, given the state that the rule reads.

| rule | constraint | write | state read |
|---|---|---|---|
| ApplyWithdrawal | 41: unique (drug, effectiveOn) | deleting PriceChange records | all |
| ApplyReorderPoint | 7: never (Drug where reorderPoint < 0) | the assignment drug.reorderPoint = reorderPoint | all |
| AdjustCount | 9: never (StockLot where onHand < 0) | the creation of a StockAdjustment record from { lot: lot, delta: counted - lot.onHand, countedBy: actor } | all |
| ApplyCorrection | 12: never (Prescription where quantity <= 0) | the assignment prescription.quantity = quantity | all |
| RecordFill | 9: never (StockLot where onHand < 0) | the creation of a Fill record from { prescription: prescription, lot: lot, quantity: quantity, fillNumber: fillNumber, filledBy: filledBy, unitPrice: lot.drug.unitPrice } | all |
| RecordFill | 25: never (Fill where quantity <= 0) | the creation of a Fill record from { prescription: prescription, lot: lot, quantity: quantity, fillNumber: fillNumber, filledBy: filledBy, unitPrice: lot.drug.unitPrice } | all |
| RecordVerification | 9: never (StockLot where onHand < 0) | the creation of a Verification record from { fill: fill, pharmacist: actor, outcome: outcome, note: note } | all |
| ReturnUncollected | 9: never (StockLot where onHand < 0) | the creation of a ReturnToStock record from { fill: this, returnedOn: today } | all |

## Bounds proven from the rules

Each bound below holds for every record of the shape in every state that the acts and the rules can produce, between the commits of a transaction too, although no prohibition states the bound. The proof is by induction: every way that a record of the shape comes to exist gives the field a value within the bound, and every write to the field keeps the bound when the old value meets the bound. A write that keeps the bound is asked with the trigger of the rule and the state that the rule reads. The questions above use each bound as a fact about the records involved, in the same way as a prohibition, and an example of the report meets every bound that the question used. A bound that is proven late may rest on a bound that is proven earlier.

- **Drug.schedule >= 0**
  - Creator: the act Drug: the prohibitions about Drug give schedule >= 0.
  - Writer: no rule writes Drug.schedule.

- **Drug.schedule <= 5**
  - Creator: the act Drug: the prohibitions about Drug give schedule <= 5.
  - Writer: no rule writes Drug.schedule.

- **PriceChange.unitPrice >= 0**
  - Creator: the act PriceChange: the prohibitions about PriceChange give unitPrice >= 0.
  - Writer: no rule writes PriceChange.unitPrice.

- **Drug.reorderPoint >= 0**
  - Creator: the act Drug: the prohibitions about Drug give reorderPoint >= 0.
  - Writer: rule ApplyReorderPoint assigns drug.reorderPoint = reorderPoint, which keeps the bound when the old value meets the bound (using the prohibition 6: never (SetReorderPoint where reorderPoint < 0)).

- **StockLot.received > 0**
  - Creator: the act StockLot: the prohibitions about StockLot give received > 0.
  - Writer: no rule writes StockLot.received.

- **Prescription.quantity > 0**
  - Creator: the part Prescription of an act: the prohibitions about Prescription give quantity > 0.
  - Writer: rule ApplyCorrection assigns prescription.quantity = quantity, which keeps the bound when the old value meets the bound (using the prohibition 18: never (CorrectEntry where quantity <= 0)).

- **Prescription.daysSupply > 0**
  - Creator: the part Prescription of an act: the prohibitions about Prescription give daysSupply > 0.
  - Writer: no rule writes Prescription.daysSupply.

- **Prescription.refillsAuthorized >= 0**
  - Creator: the part Prescription of an act: the prohibitions about Prescription give refillsAuthorized >= 0.
  - Writer: no rule writes Prescription.refillsAuthorized.

- **Fill.quantity > 0**
  - Creator: rule RecordFill creates Fill with quantity = quantity, which never breaks the bound (using the prohibition 22: never (FillPrescription where (quantity <= 0) or (quantity > prescription.quantity))).
  - Writer: no rule writes Fill.quantity.

- **CountConfirmation.counted >= 0**
  - Creator: rule ConfirmCount creates CountConfirmation with counted = counted, which never breaks the bound (using the prohibition 11: never (CountLot where counted < 0)).
  - Writer: no rule writes CountConfirmation.counted.

- **Fill.unitPrice >= 0**
  - Creator: rule RecordFill creates Fill with unitPrice = lot.drug.unitPrice, which never breaks the bound (using the prohibition 4: never (PriceChange where unitPrice < 0)).
  - Writer: no rule writes Fill.unitPrice.

- **ClaimResponse.paidAmount >= 0**
  - Creator: rule RecordAdjudication creates ClaimResponse with paidAmount = paidAmount, which never breaks the bound (using the prohibition 30: never (Adjudication where (paidAmount < 0) or (patientPays < 0))).
  - Writer: no rule writes ClaimResponse.paidAmount.

- **ClaimResponse.patientPays >= 0**
  - Creator: rule RecordAdjudication creates ClaimResponse with patientPays = patientPays, which never breaks the bound (using the prohibition 30: never (Adjudication where (paidAmount < 0) or (patientPays < 0))).
  - Writer: no rule writes ClaimResponse.patientPays.

## Facts proven from the rules

None. No answer was left that a fact about the books could change.

## Advisory: constraints that the rules already guarantee

Each constraint below holds in every settled state because of the rules alone. Every rule that creates a record of the constrained shape gives the new record values outside the forbidden configuration, and every other write that can move the constraint keeps the record outside the forbidden configuration. The proof never used the constraint itself as a fact about the state after a write. A redundant constraint is not an error. The constraint still keeps the promise if a later change to the rules breaks the guarantee, and the constraint tells a reader of the spec what the author intends. The proof may rest on a refusal at the door, as on every other prohibition that holds before the write, so a constraint and the refusal that the constraint rests on should not both be removed.

- **25: never (Fill where quantity <= 0)**
  Records are created by RecordFill.
  - RecordFill, through the creation of a Fill record from { prescription: prescription, lot: lot, quantity: quantity, fillNumber: fillNumber, filledBy: filledBy, unitPrice: lot.drug.unitPrice }: The written state never meets the forbidden configuration.

## Advisory: refusals that duplicate a constraint

Each refusal below turns away only acts that would end in a refused state anyway. For each act that breaks the refusal, the named rule runs when the act arrives, the rule writes a state that the named constraint refuses, and no rule repairs the state, so the transaction would roll back. Keeping the refusal can still be good style, because a refusal at the door gives a clean answer instead of a rollback. The refusal may be the very guard that a guaranteed constraint above rests on, so the refusal and that constraint should not both be removed.

- **6: never (SetReorderPoint where reorderPoint < 0)** over the act SetReorderPoint: the rule ApplyReorderPoint, through the assignment drug.reorderPoint = reorderPoint, breaks the constraint 7: never (Drug where reorderPoint < 0).

- **11: never (CountLot where counted < 0)** over the act CountLot: the rule AdjustCount, through the creation of a StockAdjustment record from { lot: lot, delta: counted - lot.onHand, countedBy: actor }, breaks the constraint 9: never (StockLot where onHand < 0).

## Advisory: what a constraint allows

None.

## Advisory: a rule that can create a second record for the same member

None.

## Advisory: a refusal on one act that another path to the same state lacks

None.

## Advisories that the tableau could not decide

None.

## Constraints that the tableau cannot read

None.
