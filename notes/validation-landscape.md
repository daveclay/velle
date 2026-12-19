# The landscape of validation: one rule for every check

**Status (2026-12-19): in progress.** This note waits for the project owner to confirm the two rules in the section "The proposal". The note belongs to the discussion about replacing Z3, whose hub is notes/z3-parity.md, and the note replaces per-check questions with one view of every check.

## Why this note exists

The work toward parity with Z3 went one check at a time. Each step asked "should this check match Velle?", and the answer sometimes flipped a decision that an earlier step had made for another check. The project owner could not tell whether the project was converging or going back and forth. This note lays out every check in Velle, sorts the checks by the question that each one asks, states the decisions made so far as rules, and shows which decisions follow the rules and which do not.

## Velle's checks, sorted by the question each one asks

Velle's `wiki/Normative/checks.md` (Velle commit 96481355) lists 41 checks, V1 to V41, and 13 advisories, A1 to A13. They fall into three groups.

**Group 1: checks of form, which never reason about records (22 checks).** These checks look at declarations, names, types, paths, and the graph of who writes what. They are V3, V6, V7, V11, V12, V13, V14, V17, V19, V20, V21, V22, V24, V30, V31, V32, V33, V34, V35, V36, and V37. V9 is in this count too, because V9 is not a check of its own: V9 is the engine that the other checks ask, which is the part that this project replaces. Replacing Z3 does not touch any check in this group.

**Group 2: does the spec contradict itself? (3 checks).** These checks ask whether a statement in the spec, such as a refinement, a rule's condition, or the prohibitions over an act, can never take effect, whatever the system does. The answer depends only on what the spec says, and nothing is run.

| check | the question |
|---|---|
| V39 | Can any record meet this refinement or this rule's condition? |
| V40 | Can any request to this act get past the act's own prohibitions? |
| V18 | Does some handler answer every request to a transient act? |

The diagrams of `StateFlowGen.kt` ask the same kind of question about pairs of refinements.

**Group 3: can the running system go wrong? (16 checks).** These checks ask whether some sequence of requests and ticks leads the running system into a failure: two rules writing one field, a rule that never stops firing, a write to a frozen field, a transaction that always rolls back, a second record under a limit of one.

| what goes wrong | checks |
|---|---|
| two writes or deletes meet at one commit | V1, V15, V23 |
| a rule fires again for the same record, or rules fire in an endless loop | V2, V4, V8, V16 |
| a rule writes a frozen field or deletes a record that may not be deleted | V5, V27 |
| a delete strands a record or re-arms another rule | V25, V28 |
| a rule and a prohibition cannot both take effect | V10, V26, V29, V41 |
| two rules create a second record under a limit of one | V38 |

The advisories A4, A6, A12, and A13 read the answers of group 3.

## The two rules that the decisions so far add up to

The decisions of the last ten days were taken one case at a time, but they add up to two rules, one for each group.

**Rule for group 2: judge the spec as written.** A question about what the spec says ranges over every record that the declarations allow, and assumes only what the statement under question brings with it. A refinement's definition assumes no prohibition, so that `never SelfReferral` beside `shape SelfReferral` does not make the refinement look empty (2026-12-19). V40 assumes the act's own door prohibitions, because those prohibitions are the statements being judged. An error in this group needs no run, because a spec that contradicts itself is wrong whatever the system does.

**Rule for group 3: judge the system by what can happen.** A question about the running system ranges over the states that the system can reach, and the answer has three outcomes:

- **Proven safe.** A proof may range over any set of states that includes every reachable state. A proof may therefore assume the prohibitions that hold at the moment of the question (the `Moment`), and the facts that the rules guarantee by induction (`InvariantFacts`). A proof over more states than the reachable ones is still a proof.
- **Error.** An error needs a run that shows the failure: a sequence of requests and ticks that starts with no stored records and ends in the failure (the witness search). An example that the shapes allow but no run can reach is not enough.
- **Could not tell.** Everything else. Velle turns this outcome into a notice, never a failed compile (OQ333, decision D1).

The principle under both rules is the one decided on 2026-12-12: a false alarm is worse than an unchecked case, because a false alarm stops an author from running a valid spec.

## Each decision so far, checked against the two rules

| date | decision | group | follows the rules? |
|---|---|---|---|
| 2026-12-10 | Records of a shape that nothing in the spec creates meet every prohibition. `today` and `now` never go backward. | 3 | yes: both describe which states can be reached |
| 2026-12-10 | A spec is invalid only when a rule fails on every firing. Inputs that are refused at the end are reported neutrally. | 3 | yes |
| 2026-12-11 | Constraints are read only on the settled state at the end of a transaction, and the end state includes every firing of the transaction. | 3 | yes |
| 2026-12-11, reconfirmed 2026-12-14 | A scheduled rule that can fail once is an error, because the failure repeats at every tick. | 3 | yes: the rule decides what counts as a failure, and the error still needs a run |
| 2026-12-12 | A false alarm is worse than an unchecked case. Every error needs a run that starts with no stored records. | 3 | this decision is the rule |
| 2026-12-12 | A delete that can reach an `undeletable` member, or a write that can reach a `frozen` field, is an error, judged on states that the rules can produce. | 3 | yes |
| 2026-12-13 | Facts that the rules guarantee are proven by induction and used by the refusal checks and the write gates. | 3 | yes |
| 2026-12-14, refined 2026-12-15 | The refinement map describes the shapes as written, and shows the answer given the proven facts beside the written one. | 2 | yes: the map describes what the spec says, and shows reachability as extra information |
| 2026-12-15 | An advisory must rest on something the author wrote, and needs a concrete run. | both | yes |
| 2026-12-17 | The guard question (V2, V4, V8, V16) assumes no prohibition by default, as Velle does. | 3 | **no**: see "Where the decisions disagree", item 2 |
| 2026-12-18 | The tableau reads every date in one zone, UTC. | both | not affected |
| 2026-12-19 | `--check` asks each condition at the moment where the condition is used. A refinement's definition assumes no prohibition. | 2 and 3 | yes: the definition follows the group 2 rule, and a rule's trigger follows the group 3 rule |
| 2026-12-19 | The public interface names the moment (`Moment`), not the prohibition setting. | both | yes: no change in behaviour |

## Where the decisions disagree

The project went back and forth in two places, and nearly did so in a third.

1. **Which prohibitions `--check` assumes: a real reversal.** On 2026-12-10, `--check` and the map assumed every prohibition. On 2026-12-19, `--check` changed to the moment of use, so a refinement's definition assumes none. The reversal came from parity with Velle's V39, and the two rules explain the change: the definition of a refinement is a group 2 question, so the definition is judged as written. The map keeps every prohibition, and the header of each report says which setting the report used.

2. **The guard question against the moment of use: an open disagreement.** On 2026-12-17 the guard question took Velle's reading and assumes no prohibition, even though the decision recorded a false alarm that the reading causes. The spec `TopUp` (notes/z3-parity.md, gap 3) is a scheduled rule that reads the records as the last transaction saved them, where `never (Account where balance < -50)` holds, and Velle still reports V2 and V8 with an account at -51. Two days later the moment of use was decided for `--check`: a scheduled rule's trigger is read at rest, with every prohibition. The two decisions therefore read the same scheduled rule in two ways. Under the rule for group 3, the guard question should take the moment of the rule (at rest for a schedule or `after commit`), which removes the `TopUp` false alarm, and a "not guarded" error should need a run that starts with no stored records.

3. **Gap 7, the frozen invoice and the rejected listing: a decision that was nearly asked twice.** The inventory note found that Velle refuses `examples/invoice-void-frozen.velle` (V5) and `examples/listing-rejected-sweep.velle` (V27), while this project accepts both. Claude was about to ask whether V5 and V27 should judge reachable states. The project owner had already decided this on 2026-12-12: the gates are judged "in a state the rules can actually produce", and the rejected-listing sweep was the very case that the owner accepted as a legitimate spec. Gap 7 needs no new decision. The gap is the 2026-12-12 decision, seen from Velle's side.

## What the two rules mean for Velle

Velle's group 3 checks give an error today when Z3 shows an example over the states that the shapes allow, whether or not the example can be reached. Under the rule for group 3, each of those checks gives an error only with a run that starts with no stored records and reaches the failure, and otherwise gives a notice. Every difference that the measurements found between Velle and this project goes in the direction that this rule predicts:

- V5 and V27: two specs that Velle refuses are accepted here (gap 7).
- V10: `examples/meter-allowance-trim.velle` is refused by Velle and accepted here, because the rules prove that the meter's allowance never goes below zero.
- V2 and V8: `TopUp` is refused by Velle, and the moment of the rule would accept it.
- V38: in 31 questions Velle cannot prove the answer and this project proves that the rule cannot take its record in. In 18, this project shows an example that a run confirms.

One difference goes the other way. In the mutant `bk-dropped-other-not-self`, this project reports an error for `Book`, with a run, where Velle only gives a note.

The cost of the rule is bounded by the witness search. The search tries at most 8 steps and 10 seconds. A real error that the search cannot reach becomes a notice. On the mutation test the witness rule lost no true error (notes/witness-measurement.md), and Velle's 23 example specs hold no group 3 error from either side, so the measurements found no lost error. That evidence is thin, because few specs hold an error at all.

## The proposal

The project owner is asked to confirm two rules, once, in place of further per-check questions.

1. **Group 2 judges the spec as written.** A check whose question is "can this statement of the spec ever take effect?" ranges over every record that the declarations allow, and an error needs no run.
2. **Group 3 judges the system by what can happen.** A check whose question is "can the running system go wrong?" may prove safety with the prohibitions of the moment and the proven facts, and gives an error only with a run that starts with no stored records and reaches the failure. Otherwise the check gives a notice. This applies to all 16 checks of the group when this project's answers replace Z3 in Velle.

If both rules are confirmed, the open items resolve as follows.

| open item (notes/follow-ups.md) | what the rules say |
|---|---|
| The guard question's prohibitions (new, item 2 above) | The guard question takes the rule's moment. This reverses the default chosen on 2026-12-17. The effect on the example specs has not been measured yet, and would be measured before the change. |
| Gap 7 | Already decided on 2026-12-12. Nothing to add. |
| Follow-up 7, a created record with a conditional field | Group 3. The answer "could not tell" is a notice, which the rules allow. The item becomes "recorded but not planned". |
| Follow-up 11, the bill loop | Group 3. An endless loop is an error only with a run, and the run here hits Velle's runtime crash, which is Velle's item. The item becomes "waiting for the fold". |
| The nine conventions of the moment | Each convention picks a moment, and every moment that the conventions pick contains every reachable state at that point, so each proof stays sound. The conventions can be confirmed as a group. |
| OQ334, whether a record may enter a rule twice in one request | Neither rule answers this item. The item asks what Velle's language means, not how a check judges, so the item stays with the project owner. |

## What the rules do not settle

- **What counts as a failure.** The rules say how to judge a failure, not what a failure is. Whether a rule that keeps firing for the same record is a failure at all (V2) is a question about the language, as the project owner noted on 2026-12-18. So is OQ334.
- **The checks that stay in Velle.** The graph of V16, the declared limits of V38, and the rows of V41 belong to Velle. The rules describe how their verdicts should be judged once the questions come from this project.
- **The judge of an example.** Velle's runtime and this project's evaluator both run examples. The fold must pick one (notes/follow-ups.md, "Waiting for the fold").
