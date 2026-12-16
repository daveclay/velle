# Filtered and unfiltered collections over the same records

**Status: done.** The regions that relate filtered and unfiltered collections were built on 2026-12-09, and the README describes them.

This note explores step 2: how the reasoner should relate two collections that hold the same kind of records but apply different filters, such as `count(fills where ConsumingFill)` and `count(fills)`. The note starts from the 19 refinement pairs that the inventory (`reports/unsettled-inventory.md`) put in that category, and from a scan of every example spec for the pattern.

## What actually blocks the 19 pairs

The inventory sorted the pairs with a rough rule: a pair landed in the category whenever a count or a sum sat next to another collection of the same records. A question-by-question analysis shows that the rule overstated the problem. Of the 37 questions that the 19 pairs leave open, only one depends on how two collections relate. Three unrelated gaps block the other 36, and every one of those 36 questions has the answer "possible".

| What stops the reasoner | Open questions | Pairs |
|---|---|---|
| Payments: the derived `outcome = latest(ChargeResponse for this by respondedOn).outcome` cannot be read, because the resolver does not read `latest(...)` | 22 | 12 |
| Pharmacy: the derived `expiresOn = if drug is Controlled then ... else ...` cannot be read, because the resolver does not read a conditional value | 10 | 4 |
| Pharmacy: `AllergyConflict` names several records in one `exists`, which the resolver leaves unresolved | 6 | 3 |
| Pharmacy: a filtered count and the unfiltered count of the same fills are not related | 1 | 1 |

(Two questions in the pair FilledPrescription and Fillable are blocked by both of the pharmacy gaps in the second and third rows, so the rows add up to 39 rather than 37.)

Each blocker was confirmed by rewriting a copy of the spec so that the blocked part became readable, and then asking all the questions again. With all three gaps replaced, 18 of the 19 pairs are fully settled.

So most of the work that would settle these pairs is not about collections at all. The resolver and the evaluator need to read three more forms of expression: `latest(...)`, `if ... then ... else ...`, and an `exists` that names several records. A conditional value also needs the linear reasoning to split into two branches, one for each arm of the condition.

## The one real case

The pharmacy question "can a prescription be Exhausted without being a FilledPrescription?" has the answer "no", for this reason:

- `refillsRemaining = refillsAuthorized + 1 - count(fills where ConsumingFill)`.
- An Exhausted prescription has `refillsRemaining <= 0`, and `never (Prescription where refillsAuthorized < 0)` makes `refillsAuthorized >= 0`. So the prescription has at least one consuming fill.
- A consuming fill is a fill, so the prescription has a fill, which makes the prescription a FilledPrescription (`fills is not empty`).

The reasoner fails at the third step. The reasoner already knows that "no fills" means `count(fills) <= 0`, but the reasoner treats `count(fills where ConsumingFill)` as an unrelated number. The single fact `count(fills where ConsumingFill) <= count(fills)` settles the question. That was verified by adding the fact to a copy of the spec as a prohibition: the question became a contradiction, with an explanation that names the four facts above.

## How common the pattern is

The scan of the example specs found about 5 conditions that put two filters on one collection inside a single condition, and about 24 relationships across 8 specs that are filtered in different ways by different conditions. Nearly all of them compare counts with literals, as in `count(FailedCharge where order == this) >= 3` or `not exists (claimResponses where outcome == "paid")`.

The tableau already handles comparisons with literals well, because the tableau turns them into records. `count(p) >= 3` creates three distinct member records, and each member record is then decided against every other filter. That is already a way of reasoning about the regions of a collection, and the probes confirm it. For example, `count(ok) >= 2 and count(not ok) >= 2 and count(items) <= 3` is correctly a contradiction.

The gap appears only when a count or a sum is used as a number in arithmetic, or is compared with another count or sum. In the example specs, that happens in three places:

- pharmacy's `refillsRemaining` and `fillsRecorded`, over the same fills;
- pharmacy's `Fill requires fillNumber == count(prescription.fills where fillNumber <= this.fillNumber)`;
- payments' `netPaid`, which sums only the successful charge attempts.

## Two ways to supply the missing facts

### Hand-picked facts

The reasoner could add specific facts whenever two collections over the same records appear on a branch: a subset fact (`count(c where p) <= count(c)`), a partition fact (`count(c where p) + count(c where not p) == count(c)`), and a disjointness fact (`count(c where p) + count(c where q) <= count(c)` when no record meets both `p` and `q`).

Hand-picked facts are easy to add, but they are not complete. Take three filters that never overlap. The three pairwise facts `P + Q <= C`, `P + R <= C`, and `Q + R <= C` allow `P = Q = R = 2` with `C = 4`, but the true fact `P + Q + R <= C` rules that out. Every new combination of filters needs another special rule.

### Regions

The general construction treats a collection as split into regions. If a branch reads k filters on one collection, the members fall into 2^k regions, one for each combination of "meets the filter" and "does not meet the filter". The reasoner then works as follows:

1. Each region gets a count variable that is at least 0.
2. `count(c)` is the total of all region variables, and `count(c where p)` is the total of the regions inside `p`.
3. A region is set to 0 when a side question shows that no member can be in that region. The `CollectionBounds` side questions that the sum facts use already ask questions of this kind. For example, the side question shows that no fill can be consuming and also rejected.
4. Records that the sketch already has as members give lower bounds on their regions. This covers the case where the subject itself is a member of the collection that the subject counts, as in the `fillNumber` prohibition.
5. Sums work the same way. Each region also gets a sum variable, bounded by the region's count times the bounds that the side questions prove for the region's members. So `sum(c where p, f) <= sum(c, f)` needs `f >= 0` only on the members that fail `p`.
6. Fourier–Motzkin elimination, which is already in place, removes the region variables and leaves the facts between the counts and sums that the conditions actually read.

The subset, partition, and disjointness facts all fall out of this construction as special cases, and so does the case of three filters that never overlap. The cost is 2^k rows per collection. The largest k in the examples is 5, on payments' `chargeAttempts`, which gives at most 32 regions, and many of those are empty because filters such as PendingAttempt and CompletedAttempt exclude each other. A cap on k, with the hand-picked facts as a fallback beyond the cap, keeps the cost bounded.

Nested collections, such as platelayout's `sum(containers, wellCount)` with `wellCount = count(wells)`, were not explored. They probably need regions inside each member of the outer collection.

## Recommendation

Build the region view as the design, rather than the subset fact alone. Hand-picked facts would settle the one real case in the examples, but the region view is not much more code: the subset fact is the region view with one filter. The region view is also the version that stays correct as specs combine more filters.

The region view only settles questions whose answer is "impossible". The "possible" side is already covered by closing, which builds the members of each collection explicitly.

## Two findings outside the question

**Possible answers may rest on unresolved definitions.** In pharmacy, some answers of "possible" involving `AllergyConflict` print `this is AllergyConflict` without expanding the definition, because the definition is unresolved. If the tableau treats an unresolved definition as an exact fact, then those answers claim more than the reasoner knows: an unresolved refinement might have no members at all. This has not been checked yet. These answers are among the 417 "possible" answers that the evaluator cannot check.

**Shapes as written, or states that rules can reach.** Some payments answers of "possible" use an Order with `amount = 0`. The spec forbids `PlaceOrder where amount <= 0`, and an Order is only ever created by a rule that copies the amount from a PlaceOrder. So in every state that the spec's rules can actually reach, every Order has `amount > 0`, but no prohibition on Order itself says so. Six answers in the 19 pairs change if the reasoner uses facts like this. This raises a broader question: should the map describe the shapes as written, or only the states that the rules can produce? Rules would then become a source of facts in the same way that prohibitions are.

## Proposed order

1. Check whether an unresolved definition can make an answer "possible", and fix the reasoner if so. This one is about correctness, so it comes first.
2. Read `latest(...)`, conditional values, and an `exists` that names several records in the resolver, the linear reasoning, and the evaluator. This settles about 18 of the 19 pairs.
3. Build the region view for collections.
4. Explore facts that come from rules: which values can records have in the states that rules reach?

## Outcome

The region view was built as described in the section "Regions", in `Regions.kt`, and the facts of the view are added by `CollectionFacts.addTo`. The README has a section "Regions" that describes the built version, and `RegionTest.kt` holds the cases that the version settles and the cases that must stay possible.

What was built. Counts, sums, and "at least n" and "at most n" entries over one collection source are grouped, and each group with at least one filter gets one count unknown per region. A region is dropped when a side question about one record of the element shape (or the repeated parts of two filters) shows that the region is empty. Each region also gets a total for each summed field, limited by the number of records in the region. Records that the sketch already holds give lower limits for the regions that the records can lie in. Groups with more than six filters get only the pairwise part-of-the-whole facts.

Choices that the design left open. For a filter that reads an outer record, only the parts that read the element are used in a side question, and the negation of a filter is used only when every part is readable, so that an answer of "empty" stays sound. A known record is placed in the regions that agree with what the branch has already decided about the record, including the decision that a value compared with itself is equal to itself; the version does not split the branch to decide an open filter. A region that has no limit on one side for a summed field is checked with the elimination ("do the other facts allow one record here?"), because a total above zero with no record cannot be shown by the limits alone.

What the view settled. Of the 16 pairs that the map left not settled, exactly one became settled: pharmacy's `Exhausted` is always a `FilledPrescription`. The proof is the one that this note predicted, with the regions of `fills` supplying the missing step: `refillsRemaining <= 0` and `refillsAuthorized >= 0` force `count(fills where ConsumingFill) >= 1`, the prescription outside `FilledPrescription` has `at most 0` fills, and the regions `ConsumingFill` and not `ConsumingFill` make the filtered count at most the whole count. The other 15 pairs are blocked by the three gaps that this note lists (the resolver does not read `latest(...)`, conditional values, or an `exists` over several records), which the region view does not touch. The synthetic cases in `RegionTest.kt` (subset, partition, two and three disjoint filters, sum subset, a filtered sum with an empty collection, and the two rank cases with a known record) are all contradictions now.

What the view cost. The map of every example takes about a quarter longer, because the elimination carries the region unknowns on every branch that reads two collections of the same records, and because each region may need a side question. No `--cross-check` verdict changed.

