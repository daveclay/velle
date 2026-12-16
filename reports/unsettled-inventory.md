# What blocks the pairs that are still not settled

Each of the 9 refinement pairs that the map leaves "not settled" under the setting `all` was examined again. Every open question of the pair (together, A outside B, B outside A, outside both) was asked, and each condition that the tableau did not reason about exactly was sorted into one category. A pair can be blocked by more than one category, so the counts in a row can add up to more than the number of pairs.

- a: two collections over the same records, related by filtering.
- b: a count or a sum that needs a witness to be shown possible.
- c: equality between records, or between texts.
- d: a product, a division, or a remainder.
- e: a comparison with `now` or `today` that the reasoning cannot read.
- f: something else.

The column "only" counts the pairs for which the category is the only blocker, which are the pairs that a step on that category alone could settle, as far as the open questions go.

## Counts per spec

| spec | not settled | a | b | c | d | e | f | only a | only b | only c | only d | only e | only f |
|---|---|---|---|---|---|---|---|---|---|---|---|---|---|
| enrollment | 4 | 0 | 0 | 0 | 0 | 0 | 4 | 0 | 0 | 0 | 0 | 0 | 4 |
| orders | 1 | 0 | 0 | 0 | 0 | 0 | 1 | 0 | 0 | 0 | 0 | 0 | 1 |
| pharmacy | 4 | 0 | 4 | 0 | 0 | 0 | 2 | 0 | 2 | 0 | 0 | 0 | 0 |
| total | 9 | 0 | 4 | 0 | 0 | 0 | 7 | 0 | 2 | 0 | 0 | 0 | 5 |

## Kinds of condition inside each category

Each number counts the pairs that have at least one open question blocked by a condition of that kind.

| category | kind of condition | pairs |
|---|---|---|
| b | a count | 4 |
| b | a sum | 1 |
| f | a refinement whose definition the resolver could not read | 4 |
| f | a derived value that cannot be read (a conditional value), compared with now or today | 2 |
| f | a time of day compared with a text literal | 1 |
| f | a negated comparison on a value that may be absent | 1 |
| f | a function call or an unresolved value | 1 |
| f | presence of a value that is not a stored field | 1 |

## Two examples per category

### a: two collections over the same records, related by filtering

No pair is blocked by this category.


### b: a count or a sum that needs a witness to be shown possible

- Spec `pharmacy`, base shape `Fill`, pair `Uncollected` and `InsuredFill`.
  - shape Uncollected = ReadyForPickup where readyOn < (today - 10 days)
  - shape InsuredFill = VerifiedFill where plan is some { insurer: one InsurancePlan = plan }
  - Open question "Uncollected and InsuredFill together" is blocked by: this.fillNumber == count(#1 Fill related to this.prescription by Fill.prescription where #1.fillNumber <= this.fillNumber)
  - Open question "Uncollected outside InsuredFill" is blocked by: this.fillNumber == count(#1 Fill related to this.prescription by Fill.prescription where #1.fillNumber <= this.fillNumber)
- Spec `pharmacy`, base shape `Prescription`, pair `Exhausted` and `Cleared`.
  - shape Exhausted = Prescription where refillsRemaining <= 0
  - shape Cleared = Prescription where ((this is not AllergyConflict) and (this is not InteractionConflict)) or (exists ConflictOverride for this)
  - Open question "Exhausted outside Cleared" is blocked by: this.refillsRemaining (= ((this.refillsAuthorized + 1) - count(#1 Fill related to this by Fill.prescription where #1 is ConsumingFill (which means: (not #1 is RejectedFill (which means: at least 1 of #2 Verification related to #1 by Verification.fill where #2.outcome == "rejected") and at most 0 of #3 ReturnToStock related to #1 by ReturnToStock.fill))))) <= 0

### c: equality between records, or between texts

No pair is blocked by this category.


### d: a product, a division, or a remainder

No pair is blocked by this category.


### e: a comparison with `now` or `today` that the reasoning cannot read

No pair is blocked by this category.


### f: something else

- Spec `enrollment`, base shape `Student`, pair `Overloaded` and `Untagged`.
  - shape Overloaded = Student where count(courses) > 2
  - shape Untagged = Student where tags is empty
  - Open question "Overloaded and Untagged together" is blocked by: this is Untagged (the definition of Untagged could not be read: 'tags' is a collection of values, not of records)
  - Open question "Overloaded outside Untagged" is blocked by: not this is Untagged (the definition of Untagged could not be read: 'tags' is a collection of values, not of records)
- Spec `pharmacy`, base shape `Fill`, pair `Uncollected` and `InsuredFill`.
  - shape Uncollected = ReadyForPickup where readyOn < (today - 10 days)
  - shape InsuredFill = VerifiedFill where plan is some { insurer: one InsurancePlan = plan }
  - Open question "Uncollected and InsuredFill together" is blocked by: this.readyOn (derived) < (today - 10 days); this.plan (= this.prescription.order.patient.plan) is some
  - Open question "Uncollected outside InsuredFill" is blocked by: this.readyOn (derived) < (today - 10 days); not this.plan (= this.prescription.order.patient.plan) is some

## Pairs and their categories

| spec | pair | categories |
|---|---|---|
| enrollment | Overloaded / Untagged | f |
| enrollment | Overloaded / Honors | f |
| enrollment | Untagged / Honors | f |
| enrollment | ShortCourse / EarlyCourse | f |
| orders | ProductInFamily / ProductOfFamily | f |
| pharmacy | Exhausted / InteractionConflict | b |
| pharmacy | Exhausted / Cleared | b |
| pharmacy | CounsellingDue / Uncollected | b, f |
| pharmacy | Uncollected / InsuredFill | b, f |

