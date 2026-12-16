# Prohibitions: pharmacy

The refinement map of the spec was built three times: with prohibitions off, with the prohibitions that no rule can move, which are the facts between two commits of a transaction (between), and with every prohibition, which are the facts in settled states and at the arrival of an act (all). A prohibition is a background fact about every record of its shape: the forbidden configuration does not hold for the record.

## Summary

| | off | between | all |
|---|---|---|---|
| empty refinements | 0 | 0 | 0 |
| base shapes with no record | 0 | 0 | 0 |
| prohibitions not used | 0 | 14 | 0 |
| questions | 533 | 594 | 594 |
| questions that hit the node limit | 0 | 0 | 0 |
| questions the tableau could not tell | 0 | 0 | 0 |
| time in ms | 185 | 419 | 842 |

Of the pairs that change, 8 gain a proof and 2 lose certainty: a pair "loses certainty" when a prohibition adds a fact that the tableau does not reason about exactly, so that an answer that was shown possible is now only "no clash found".

Pairs that change classification: 3 pairs from off to between, 11 pairs from between to all, 14 pairs from off to all.

## Empty refinements and base shapes

No refinement or base shape is empty under any setting.

## Pairs whose classification changes

| base | A | B | off | between | all | effect | prohibitions | what changed |
|---|---|---|---|---|---|---|---|---|
| Prescription | Exhausted | FilledPrescription | partly overlap | A is always a B, strictly | A is always a B, strictly | proof gained | 14 | between: Exhausted outside FilledPrescription, now proven impossible: this.refillsAuthorized >= 0 (from the prohibition 14: never (Prescription where refillsAuthorized < 0)), this.refillsRemaining <= 0 (from part 1, through the definition of Exhausted), and at most 0 of #1 Fill related... |
| Prescription | Exhausted | InteractionConflict | partly overlap | not settled | not settled | certainty lost |  | between: Exhausted and InteractionConflict together, now not settled: no clash found, but the tableau did not reason about: this.refillsRemaining |
| Prescription | Exhausted | Cleared | partly overlap | not settled | not settled | certainty lost |  | between: Exhausted outside Cleared, now not settled: no clash found, but the tableau did not reason about: this.refillsRemaining |
| Fill | VerifiedFill | RejectedFill | partly overlap | partly overlap | never overlap | proof gained | 42 | all: VerifiedFill and RejectedFill together, now proven impossible: (a Verification of this).outcome == "approved" must hold (from part 1, through the definition of VerifiedFill), and (a Verification of this).outcome == "rejected" must hold (from part 2, through the definition of Reje... |
| Fill | VerifiedFill | InsuredFill | B is always an A, possibly the same records | B is always an A, possibly the same records | B is always an A, strictly | other |  | all: VerifiedFill and InsuredFill together, now shown possible: a checked example of 7 records (Fill, Prescription, Verification, PrescriberOrder, Patient, InsurancePlan, Drug)<br>all: VerifiedFill outside InsuredFill, now shown possible: a checked example of 6 records (Fill, Prescription, Verification, Drug, PrescriberOrder, Patient) |
| Fill | RejectedFill | CounsellingDue | partly overlap | partly overlap | never overlap | proof gained | 42 | all: RejectedFill and CounsellingDue together, now proven impossible: (a Verification of this).outcome == "rejected" must hold (from part 1, through the definition of RejectedFill), and (a Verification of this).outcome == "approved" must hold (from part 2, through the definition of Veri... |
| Fill | RejectedFill | ReadyForPickup | partly overlap | partly overlap | never overlap | proof gained | 42 | all: RejectedFill and ReadyForPickup together, now proven impossible: (a Verification of this).outcome == "rejected" must hold (from part 1, through the definition of RejectedFill), and (a Verification of this).outcome == "approved" must hold (from part 2, through the definition of Veri... |
| Fill | RejectedFill | Uncollected | not settled | not settled | never overlap | proof gained | 42 | all: RejectedFill and Uncollected together, now proven impossible: (a Verification of this).outcome == "rejected" must hold (from part 1, through the definition of RejectedFill), and (a Verification of this).outcome == "approved" must hold (from part 2, through the definition of Veri... |
| Fill | RejectedFill | InsuredFill | not settled | not settled | never overlap | proof gained | 42 | all: RejectedFill and InsuredFill together, now proven impossible: (a Verification of this).outcome == "rejected" must hold (from part 1, through the definition of RejectedFill), and (a Verification of this).outcome == "approved" must hold (from part 2, through the definition of Veri...<br>all: InsuredFill outside RejectedFill, now shown possible: a checked example of 7 records (Fill, Prescription, PrescriberOrder, Patient, InsurancePlan, Verification, Drug) |
| Fill | ConsumingFill | ReadyForPickup | partly overlap | partly overlap | B is always an A, strictly | proof gained | 42 | all: ReadyForPickup outside ConsumingFill, now proven impossible: this must have no ReturnToStock records related to it (from part 1, through the definition of ReadyForPickup), but a ReturnToStock of this is required (from part 2, through the negation of the definition of ConsumingF... |
| Fill | ConsumingFill | Uncollected | not settled | not settled | B is always an A, strictly | proof gained | 42 | all: Uncollected outside ConsumingFill, now proven impossible: this must have no ReturnToStock records related to it (from part 1, through the definition of ReadyForPickup, through the definition of Uncollected), but a ReturnToStock of this is required (from part 2, through the n... |
| Fill | ConsumingFill | InsuredFill | not settled | not settled | partly overlap | other |  | all: ConsumingFill and InsuredFill together, now shown possible: a checked example of 7 records (Fill, Prescription, PrescriberOrder, Patient, InsurancePlan, Verification, Drug)<br>all: InsuredFill outside ConsumingFill, now shown possible: a checked example of 8 records (Fill, Prescription, PrescriberOrder, Patient, InsurancePlan, Verification, Drug, ReturnToStock) |
| Fill | CounsellingDue | InsuredFill | not settled | not settled | partly overlap | other |  | all: CounsellingDue and InsuredFill together, now shown possible: a checked example of 9 records (Fill, Prescription, PrescriberOrder, Patient, InsurancePlan, Verification, Drug, StockLot, Drug)<br>all: CounsellingDue outside InsuredFill, now shown possible: a checked example of 8 records (Fill, Prescription, Verification, Drug, PrescriberOrder, Patient, StockLot, Drug)<br>all: InsuredFill outside CounsellingDue, now shown possible: a checked example of 9 records (Fill, Prescription, PrescriberOrder, Patient, InsurancePlan, Verification, Drug, Counselling, Staff) |
| Fill | ReadyForPickup | InsuredFill | not settled | not settled | partly overlap | other |  | all: ReadyForPickup and InsuredFill together, now shown possible: a checked example of 7 records (Fill, Prescription, PrescriberOrder, Patient, InsurancePlan, Verification, Drug)<br>all: ReadyForPickup outside InsuredFill, now shown possible: a checked example of 6 records (Fill, Prescription, Verification, Drug, PrescriberOrder, Patient)<br>all: InsuredFill outside ReadyForPickup, now shown possible: a checked example of 8 records (Fill, Prescription, PrescriberOrder, Patient, InsurancePlan, Verification, Drug, Pickup) |

## Prohibitions not used

Under all, the tableau cannot read:

- nothing.

Under between, the tableau also leaves out the prohibitions that a rule can move:

- 7: never (Drug where reorderPoint < 0). Left out because the rule ApplyReorderPoint assigns drug.reorderPoint, and the prohibition reads the field Drug.reorderPoint.
- 9: never (StockLot where onHand < 0). Left out because the rule RecordFill creates Fill records, which the prohibition reads as a collection of Fill records.
- 12: never (Prescription where quantity <= 0). Left out because the rule ApplyCorrection assigns prescription.quantity, and the prohibition reads the field Prescription.quantity.
- 21: never (FillPrescription where (lot is ExpiredLot) or (lot is QuarantinedLot)). Left out because the rule QuarantineExpired creates Quarantine records, which the prohibition reads as a collection of Quarantine records.
- 22: never (FillPrescription where (quantity <= 0) or (quantity > prescription.quantity)). Left out because the rule ApplyCorrection assigns prescription.quantity, and the prohibition reads the field Prescription.quantity.
- 23: Fill requires fillNumber == count(prescription.fills where fillNumber <= this.fillNumber). Left out because the rule RecordFill creates Fill records, which the prohibition reads as a collection of Fill records.
- 27: PickUp requires (fill to be VerifiedFill) and (not (exists ReturnToStock for fill)). Left out because the rule RecordVerification creates Verification records, which the prohibition reads as a collection of Verification records.
- 28: never (PickUp where fill is CounsellingDue). Left out because the rule RecordVerification creates Verification records, which the prohibition reads as a collection of Verification records.
- 29: never (PickUp where amountPaid < fill.amountDue). Left out because the rule SubmitClaim creates Claim records, which the prohibition reads as a collection of Claim records.
- 39: email: text unique. Left out because the rule RecordHire creates Staff records, which the prohibition reads as a collection of Staff records.
- 40: identityId: text unique. Left out because the rule RecordHire creates Staff records, which the prohibition reads as a collection of Staff records.
- 41: unique (drug, effectiveOn). Left out because the rule ApplyWithdrawal deletes PriceChange records, which the prohibition reads as a collection of PriceChange records.
- 42: fill: one Fill unique. Left out because the rule RecordVerification creates Verification records, which the prohibition reads as a collection of Verification records.
- 43: fill: one Fill unique. Left out because the rule RecordPickup creates Pickup records, which the prohibition reads as a collection of Pickup records.

## Prohibitions of the spec

- 1: LicenceRenewal requires pharmacist to be Pharmacist
- 2: never (Drug where ((schedule < 0) or (schedule == 1)) or (schedule > 5))
- 3: never (Interaction where drugA == drugB)
- 4: never (PriceChange where unitPrice < 0)
- 5: SetReorderPoint requires (actor to be Administrator) or (actor to be Pharmacist)
- 6: never (SetReorderPoint where reorderPoint < 0)
- 7: never (Drug where reorderPoint < 0)
- 8: never (StockLot where received <= 0)
- 9: never (StockLot where onHand < 0)
- 10: CountLot requires (actor to be Technician) or (actor to be Pharmacist)
- 11: never (CountLot where counted < 0)
- 12: never (Prescription where quantity <= 0)
- 13: never (Prescription where daysSupply <= 0)
- 14: never (Prescription where refillsAuthorized < 0)
- 15: never (Prescription where (drug is ScheduleTwo) and (refillsAuthorized > 0))
- 16: never (Prescription where (drug is Controlled) and (refillsAuthorized > 5))
- 17: Discontinuation requires prescriber == prescription.order.prescriber
- 18: never (CorrectEntry where quantity <= 0)
- 19: FillPrescription requires (filledBy to be Technician) or (filledBy to be Pharmacist)
- 20: FillPrescription requires lot.drug == prescription.drug
- 21: never (FillPrescription where (lot is ExpiredLot) or (lot is QuarantinedLot))
- 22: never (FillPrescription where (quantity <= 0) or (quantity > prescription.quantity))
- 23: Fill requires fillNumber == count(prescription.fills where fillNumber <= this.fillNumber)
- 24: never (FillPrescription where (lot.drug is Controlled) and (not (exists (prescription.monitoringChecks where cleared and (checkedAt > (now - 24 hours))))))
- 25: never (Fill where quantity <= 0)
- 26: never (VerifyFill where (actor == fill.filledBy) and (fill.lot.drug is Controlled))
- 27: PickUp requires (fill to be VerifiedFill) and (not (exists ReturnToStock for fill))
- 28: never (PickUp where fill is CounsellingDue)
- 29: never (PickUp where amountPaid < fill.amountDue)
- 30: never (Adjudication where (paidAmount < 0) or (patientPays < 0))
- 31: HireStaff requires actor to be Administrator
- 32: LicenceRenewal requires actor to be Administrator
- 33: WithdrawPriceChange requires actor to be Administrator
- 34: VoidEntry requires actor to be Pharmacist
- 35: ConflictOverride requires actor to be Pharmacist
- 36: MonitoringCheck requires actor to be Pharmacist
- 37: VerifyFill requires actor to be LicensedPharmacist
- 38: Counselling requires actor to be Pharmacist
- 39: email: text unique
- 40: identityId: text unique
- 41: unique (drug, effectiveOn)
- 42: fill: one Fill unique
- 43: fill: one Fill unique
