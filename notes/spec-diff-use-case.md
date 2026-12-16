# A use case for comparing two versions of a spec

**Status: parked.** The use case is recorded so that the use case is not lost. Nothing here is being built.

This note belongs to the discussion after the mutation test, whose hub is notes/open-work.md (item 5). The project owner asked on 2026-12-14 for this note so that the use case is not lost. Nothing here is being built now.

## The problem

A checker that reads one spec at a time can miss a change that makes an existing finding broader. The mutation test found two such cases (notes/mutation-scorecard.md):

- **bk-slot-compare-flipped.** Constraint 1 of bookings forbids two standing bookings at the same slot. The mutant changes `other.slot == this.slot` to `other.slot <= this.slot`, which allows at most one standing booking in the whole system. The original already had a neutral finding, "Book: inputs refused at transaction end", and the mutant keeps the same finding with the same example. Only the printed constraint differs between the two reports.
- **mod-handover-write-dropped.** In the original, HandOverAndClose is refused only when the departing seller and the successor are the same seller. In the mutant, the act is refused whenever a payout still names the departing seller, which is the normal case. The report keeps the same finding and changes only the example.

In both cases the finding was correct before and after the change. What the author needed to hear was that the change made the act refused for many more inputs than before.

Two changes to the single-spec checker address part of this (item 5 of notes/open-work.md): an advisory that says what a constraint allows ("constraint 1 allows at most one StandingBooking at a time"), and a description of the refused inputs as conditions instead of one example. Both help the author who reads the report carefully. Neither says "this edit widened the refusal", which is the direct answer.

## What a comparison would answer

Given an old spec and a new spec, for each finding that both versions have (the same rule against the same constraint, or the same fill, or the same gate), the checker asks two questions with the tableau:

1. Is there an input, in a state that both versions allow, that the new version refuses and the old version does not? If so, the refusal is wider.
2. The same question the other way round. If so, the refusal is narrower.

The answer per finding is "unchanged", "wider", "narrower", or "changed both ways", each with an example of an input that one version refuses and the other does not. A finding that only one version has is reported as added or removed, as a plain diff of the reports would show.

The same questions apply to a constraint by itself: "is there a state that the new constraint forbids and the old one allows?" That catches the bookings mutant directly, as "constraint 1 now forbids states that the old constraint allowed, for example two standing bookings at slots 1 and 2".

## Where the comparison belongs

Velle already has a capability to compare two specs. The comparison above belongs there first: a person who asks Velle for the difference between two versions would get, next to the structural difference, the difference in what each version refuses.

The project owner does not want compiling to require two specs without more thought. A compiler that compares against "the last accepted version" needs an answer to where that version comes from (version control, a stored artifact, an explicit argument), and the answer changes what compiling means. So the comparison stays an explicit request for now, and making it part of compiling is a separate question for later.

## What this project could contribute

The checker already has what the comparison needs: the refusal analysis gives each finding as a question to the tableau, and two such questions can be combined ("refused by the new version and not by the old one") without new machinery, as long as the two versions have the same shapes, or the questions are asked over the shapes that both versions share. Renamed shapes, fields, and rules need a mapping, which Velle's diff would provide.

## Open questions

- How a finding is matched across versions when a rule or a constraint is renamed or split.
- Whether "a state that both versions allow" should be judged with each version's own prohibitions, or with the prohibitions that both versions share.
- Whether a wider refusal should ever be more than information: an edit that widens a refusal is often exactly what the author meant.
