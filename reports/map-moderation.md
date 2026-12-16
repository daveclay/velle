# Refinement map: moderation

The map took 7 ms, with prohibitions set to all. Every relationship below is proven by the tableau, or shown by one of the tableau's sketches. Anything else is reported as not settled.

## Listing

Listing has 3 refinements. 1 pair splits the Listing records between them, 2 pairs partly overlap.

### Hierarchy

- Draft
- PublishedListing
- OrphanedListing

### Pairs

| A | B | relationship | evidence |
|---|---|---|---|
| Draft | PublishedListing | Draft and PublishedListing split the records between them: every record is in exactly one of the two. | Proven impossible, Draft and PublishedListing together: this.isDraft == true must hold (from part 1, through the definition of Draft), and this.isDraft == false must hold (from part 2, through the definition of PublishedListing), but one value cannot be both.<br>Shown possible, Draft outside PublishedListing: a checked example of 1 record (Listing)<br>Shown possible, PublishedListing outside Draft: a checked example of 1 record (Listing)<br>Proven impossible, outside both: this.isDraft == false must hold (from part 1, through the negation of the definition of Draft), and this.isDraft == true must hold (from part 2, through the negation of the definition of PublishedListing), but one val...<br>Example, Draft outside PublishedListing: #0 Listing (this): title="text 1", isDraft=true, seller=none |
| Draft | OrphanedListing | Draft and OrphanedListing partly overlap. | Shown possible, Draft and OrphanedListing together: a checked example of 1 record (Listing)<br>Shown possible, Draft outside OrphanedListing: a checked example of 1 record (Listing)<br>Shown possible, OrphanedListing outside Draft: a checked example of 1 record (Listing)<br>Shown possible, outside both: a checked example of 1 record (Listing)<br>Example, Draft and OrphanedListing together: #0 Listing (this): title="text 1", isDraft=true, seller=none |
| PublishedListing | OrphanedListing | PublishedListing and OrphanedListing partly overlap. | Shown possible, PublishedListing and OrphanedListing together: a checked example of 1 record (Listing)<br>Shown possible, PublishedListing outside OrphanedListing: a checked example of 1 record (Listing)<br>Shown possible, OrphanedListing outside PublishedListing: a checked example of 1 record (Listing)<br>Shown possible, outside both: a checked example of 1 record (Listing)<br>Example, PublishedListing and OrphanedListing together: #0 Listing (this): title="text 1", isDraft=false, seller=none |

### Diagram

```mermaid
graph TD
  Draft["Draft"]
  PublishedListing["PublishedListing"]
  OrphanedListing["OrphanedListing"]
  Draft -. split .- PublishedListing
```

## ListingReport

ListingReport has 1 refinement. There are no pairs to compare.

### Hierarchy

- OrphanReport

### Pairs

There are no pairs to compare.

### Diagram

```mermaid
graph TD
  OrphanReport["OrphanReport"]
```

## Facts that the rules keep

The map also asked its questions with the facts that the rules keep, which the checker proves by induction over the transactions (the same search that the refusal report makes). The search took 4 ms. A fact holds in every state that the acts and the rules can produce. Candidates that the search could not prove are left out (0 of them). The answers as written stay the primary answers.

The search found no fact.

## Relationships that the rules make stronger

The facts change no relationship.
