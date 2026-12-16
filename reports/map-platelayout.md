# Refinement map: platelayout

The map took 12 ms, with prohibitions set to all. Every relationship below is proven by the tableau, or shown by one of the tableau's sketches. Anything else is reported as not settled.

Closing: 2 questions tried to close collections, 2 ended in a checked example, 0 did not, 0 members were added, 0 stopped at a cap, 0 ms.

## Facts that the rules keep

The map also asked its questions with the facts that the rules keep, which the checker proves by induction over the transactions (the same search that the refusal report makes). The search took 11 ms. A fact holds in every state that the acts and the rules can produce. Candidates that the search could not prove are left out (0 of them). The answers as written stay the primary answers.

- bound `ExperimentDesign.containerCount >= 1` (id 1000000).
  - the act ExperimentDesign: the prohibitions about ExperimentDesign give containerCount >= 1
  - no rule writes ExperimentDesign.containerCount
- bound `ExperimentDesign.replicates >= 1` (id 1000001).
  - the act ExperimentDesign: the prohibitions about ExperimentDesign give replicates >= 1
  - no rule writes ExperimentDesign.replicates
- bound `Condition.block >= 1` (id 1000002).
  - the part Condition of an act: the prohibitions about Condition give block >= 1
  - no rule writes Condition.block

## Relationships that the rules make stronger

The facts change no relationship.
