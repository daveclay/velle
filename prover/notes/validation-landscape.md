# The landscape of validation: one rule for every check

**Status (2026-12-24): decided.** The project owner confirmed the two rules of the section "The proposal" on 2026-12-19, as the guiding principles for every check. On 2026-12-24 a measurement found that the witness search lost the errors of Velle's check of a limit of one record, and a fix of the same day gives them back (the section "Rule 2 for the questions about what a rule sets off"). The note belongs to the discussion about replacing Z3, whose hub is notes/z3-parity.md, and the note replaces per-check questions with one view of every check.

## Why this note exists

The work toward parity with Z3 went one check at a time. Each step asked "should this check match Velle?", and the answer sometimes flipped a decision that an earlier step had made for another check. The project owner could not tell whether the project was converging or going back and forth. This note lays out every check in Velle, sorts the checks by the question that each one asks, states the decisions made so far as rules, and shows which decisions follow the rules and which do not.

## Velle's checks, sorted by the question each one asks

Velle's `wiki/Normative/checks.md` (Velle commit 96481355) lists 41 checks, V1 to V41, and 13 advisories, A1 to A13. Each check has a number and a short name in Velle. The tables below add a sentence that says what each check makes sure of, so that the number does not have to be remembered. The checks fall into three groups.

### Group 1: does the spec contradict itself? (3 checks, rule 1)

These checks ask whether a statement in the spec can never take effect, whatever the running system does. Rule 1 applies: the spec is judged as written, and an error needs no run.

| check | Velle's name | what the check makes sure of | where this project stands |
|---|---|---|---|
| V39 | A condition no record can meet | Every refinement and every rule's condition can be met by some record. `shape Odd = Deposit where amount > 5 and amount < 3` is an error. | The question is answered one for one, and the definition of a refinement is asked without constraints. |
| V40 | An act every record of which is forbidden | Some request to each act gets past the act's own constraints. `never (Deposit where amount > 5)` beside `never (Deposit where amount <= 5)` forbids every deposit. | The question is answered one for one, measured with Velle's own choice of constraints. |
| V18 | Transient totality | Every request to a transient act gets an answer from some rule or constraint, so that no request is silently ignored. | The question is answered one for one. |

The diagrams of `StateFlowGen.kt` ask the same kind of question about pairs of refinements. V18 sits at the edge of the group: the handlers of a transient act may read stored records, so a stricter reading would place V18 in group 2. Under rule 2 that reading could only remove errors, never add them.

### Group 2: can the running system go wrong? (16 checks, rule 2)

These checks ask whether some sequence of requests and ticks leads the running system into a failure. Rule 2 applies: a proof of safety may use the constraints of the moment and the facts that the rules guarantee, an error needs an example that the spec can actually produce, and everything else is a notice.

**Two changes meet at one commit.**

| check | Velle's name | what the check makes sure of | where this project stands |
|---|---|---|---|
| V1 | One-writer disjointness | Two rules that assign the same field never fire for the same record at the same commit, because the second write would silently replace the first. | The question is answered; the check that pairs the rules stays in Velle. |
| V15 | Confluence | Rules that one commit sets off together do not depend on the order in which they run, for example because one reads a field that another writes. | The question is answered; the check stays in Velle. |
| V23 | Delete statement legality | A `delete` names one stored record, and does not meet another write or delete of the same record at one commit. | The question is answered; the check stays in Velle. |

**A rule fires again and again.**

| check | Velle's name | what the check makes sure of | where this project stands |
|---|---|---|---|
| V2 | Disarm proof | A rule that runs on a schedule or after a commit, and whose condition has a `not`, takes its record out of its condition when the rule fires, so that the rule does not fire for the same record at every tick. | The question is answered (`guardOf`). The question still assumes no constraint, as Velle does; rule 2 moves the question to the rule's moment. |
| V4 | Boundary, both ways | A rule behind `after commit` with a schedule as a backup has the same guard as V2, so that a firing is neither lost nor repeated. | Reads the answer of V2. |
| V8 | Fold obligations | A value computed from its own old value, such as `balance = balance + amount`, is not applied twice by a rule that can fire again for the same record. | Reads the answer of V2. |
| V16 | Quiescence | Rules that set each other off in a cycle stop: some rule on the cycle takes its record out of its condition. | The questions are answered (`guardOf`, and `createsInto` for a cycle through a new record); the graph and the search for cycles stay in Velle. |

**A rule touches a record that it may not touch.**

| check | Velle's name | what the check makes sure of | where this project stands |
|---|---|---|---|
| V5 | Freeze disjointness | No rule writes a field that a `frozen` refinement locks, for a record that belongs to the refinement. | The whole check exists here (the gate findings), and rule 2 already applies. |
| V27 | The deletion gate | No rule deletes a record that belongs to an `undeletable` refinement. | The whole check exists here (the gate findings), and rule 2 already applies. |
| V25 | Existence-dependency | A delete does not re-arm a rule that is guarded by `not exists`, which would make the rule apply twice, and does not strand a lookup of one related record. | The question of which records a delete can reach is answered; the check stays in Velle. |
| V28 | Deletion stranding | A `when leaving` rule that runs after a commit or on a schedule is never handed a record that was deleted in the meantime. | The same question as V25 is answered; the check stays in Velle. |

**A rule and a constraint cannot both take effect.**

| check | Velle's name | what the check makes sure of | where this project stands |
|---|---|---|---|
| V10 | `never` obligations | A rule that runs on a schedule or after a commit, and that assigns a field, never leaves a record that a `never` forbids. Such a rule has no request to turn away, so the failure would repeat. | The whole check exists here (the refusal findings), and rule 2 already applies. Velle's three proofs would be replaced by one, which is Velle's choice. |
| V26 | Deleters join `never` induction | The same as V10, for a rule that deletes a record. | The question is answered through an adapter; the wording of the message stays in Velle. |
| V29 | A firing with no caller joins `never` induction | The same as V10, for a rule that creates a record. | The question is answered through an adapter; the wording of the message stays in Velle. |
| V41 | A rule and a constraint that cannot both take effect | A rule that fires inside a request's transaction does not leave a forbidden record on every firing, which would make the rule useless. | The whole check exists here (the refusal findings), compared with Velle check against check, and rule 2 already applies. |

**A limit of one record is broken.**

| check | Velle's name | what the check makes sure of | where this project stands |
|---|---|---|---|
| V38 | The rules keep a limit of one record | When a constraint allows at most one related record, such as one open flag per account, no two rules can create a second one. | The question is answered (`takesOwnRecordInto`); the check stays in Velle. The check must pass the number of its limit (the parameter `limit`), so that the witness search accepts the refused request that shows the error. |

Four advisories read the answers of group 2: A4 (an act whose partition of records can drift), A6 (a delete that reaches a bare `when leaving` rule), A12 (a rule without a request that the compiler cannot decide, the notice of V10, V26, and V29), and A13 (two rules that may create two records under a limit of one, the notice of V38).

### Group 3: checks of form, which never reason about records (22 checks)

These checks look at declarations, names, types, paths, and the graph of which rule writes what. Replacing Z3 does not touch them, and neither rule applies, because none of them asks whether a state can occur.

| check | Velle's name | what the check makes sure of |
|---|---|---|
| V3 | Unfireable rule | Something can set off each rule: a request, a rule's write, or a schedule. |
| V6 | Capture entry-evaluability | A value that a refinement captures can be read when a record enters the refinement. |
| V7 | Capture transaction-boundedness | A rule that reads what a leaving record captured runs in the same transaction, before the value is gone. |
| V9 | Refinement overlap and exhaustiveness | Not a check of its own: the engine that answers every question of groups 1 and 2, which is the part that this project replaces. |
| V11 | Narrowing analysis | `x is not A` narrows the type of `x` in the branch that it governs. |
| V12 | Singular-reference proofs | `(Shape for x)` reads at most one record, and the spec declares the limit of one. |
| V13 | Ambiguity is a connected diagnostic | A name that could mean two things is an error that points at both. |
| V14 | Well-foundedness | Derived properties and refinements do not define themselves in a circle. |
| V17 | Transient isolation | Nothing stored, and nothing later, depends on a transient act. |
| V19 | Relationship declaration coherence | One side of a relationship declares the relationship, and the other side is inferred. |
| V20 | Collection assignment legality | Only a declared `many` field is assigned as a whole. |
| V21 | Act field forms | The fields of an act are the fields that a request supplies. |
| V22 | Closure declaration legality | The parts that an act creates inline with `with` are declared legally. |
| V24 | Referential completeness | A delete does not leave a required reference pointing at a deleted record. |
| V30 | A constraint that reads the clock | A constraint that reads `today` or `now` is kept as time moves. |
| V31 | A rule's actor, typed by reachability | A rule reads the actor of a request only through a `by` clause, typed by the commits that can fire the rule. |
| V32 | Every readable shape declares its visibility | Once a spec has any authorization, every readable shape says who may see the shape's records. |
| V33 | A creation's `as` name | The name that a creation binds with `as` is new in its scope and is used only as a reference. |
| V34 | A `for each` block | A block loops over a collection that the rule can reach, and writes no field twice in one commit. |
| V35 | A key names stored fields | `unique` names only stored fields. |
| V36 | A filter over a key is one record | A filter written where one record is expected selects by a key. |
| V37 | Transient fields of a kept act | A `transient` field of an act is read only at the act's commit and never stored. |

V3, V24, and V30 guard the running system, as group 2 does, but they decide by the form of the spec alone and ask Z3 nothing. They would move to group 2 only if Velle wanted a finer answer from them.

## The two rules that the decisions so far add up to

The decisions of the last ten days were taken one case at a time, but they add up to two rules, one for each group.

**Rule 1, for group 1: judge the spec as written.** A question about what the spec says ranges over every record that the declarations allow, and assumes only what the statement under question brings with it. A refinement's definition assumes no constraint, so that `never SelfReferral` beside `shape SelfReferral` does not make the refinement look empty (2026-12-19). V40 assumes the act's own door constraints, because those constraints are the statements being judged. An error in this group needs no run, because a spec that contradicts itself is wrong whatever the system does.

**Rule 2, for group 2: judge the system by what can happen.** A question about the running system ranges over the states that the system can reach, and the answer has three outcomes:

- **Proven safe.** A proof may range over any set of states that includes every reachable state. A proof may therefore assume the constraints that hold at the moment of the question (the `Moment`), and the facts that the rules guarantee by induction (`InvariantFacts`). A proof over more states than the reachable ones is still a proof.
- **Error.** An error needs a run that shows the failure: a sequence of requests and ticks that starts with no stored records and ends in the failure (the witness search). An example that the shapes allow but no run can reach is not enough.
- **Could not tell.** Everything else. Velle turns this outcome into a notice, never a failed compile (`wiki/Normative/checks.md`, "An error shows how; what the compiler cannot settle is a notice").

The principle under both rules is the one decided on 2026-12-12: a false alarm is worse than an unchecked case, because a false alarm stops an author from running a valid spec.

## Each decision so far, checked against the two rules

| date | decision | group | follows the rules? |
|---|---|---|---|
| 2026-12-10 | Records of a shape that nothing in the spec creates meet every constraint. `today` and `now` never go backward. | 2 | yes: both describe which states can be reached |
| 2026-12-10 | A spec is invalid only when a rule fails on every firing. Inputs that are refused at the end are reported neutrally. | 2 | yes |
| 2026-12-11 | Constraints are read only on the settled state at the end of a transaction, and the end state includes every firing of the transaction. | 2 | yes |
| 2026-12-11, reconfirmed 2026-12-14 | A scheduled rule that can fail once is an error, because the failure repeats at every tick. | 2 | yes: the rule decides what counts as a failure, and the error still needs a run |
| 2026-12-12 | A false alarm is worse than an unchecked case. Every error needs a run that starts with no stored records. | 2 | this decision is the rule |
| 2026-12-12 | A delete that can reach an `undeletable` member, or a write that can reach a `frozen` field, is an error, judged on states that the rules can produce. | 2 | yes |
| 2026-12-13 | Facts that the rules guarantee are proven by induction and used by the refusal checks and the write gates. | 2 | yes |
| 2026-12-14, refined 2026-12-15 | The refinement map describes the shapes as written, and shows the answer given the proven facts beside the written one. | 1 | yes: the map describes what the spec says, and shows reachability as extra information |
| 2026-12-15 | An advisory must rest on something the author wrote, and needs a concrete run. | both | yes |
| 2026-12-17 | The guard question (V2, V4, V8, V16) assumes no constraint by default, as Velle does. | 2 | **no**: see "Where the decisions disagree", item 2; reversed by rule 2 on 2026-12-19 |
| 2026-12-18 | The tableau reads every date in one zone, UTC. | both | not affected |
| 2026-12-19 | `--check` asks each condition at the moment where the condition is used. A refinement's definition assumes no constraint. | 1 and 2 | yes: the definition follows the group 1 rule, and a rule's trigger follows the group 2 rule |
| 2026-12-19 | The public interface names the moment (`Moment`), not the constraint setting. | both | yes: no change in behaviour |

## Where the decisions disagree

The project went back and forth in two places, and nearly did so in a third.

1. **Which constraints `--check` assumes: a real reversal.** On 2026-12-10, `--check` and the map assumed every constraint. On 2026-12-19, `--check` changed to the moment of use, so a refinement's definition assumes none. The reversal came from parity with Velle's V39, and the two rules explain the change: the definition of a refinement is a group 1 question, so the definition is judged as written. The map keeps every constraint, and the header of each report says which setting the report used.

2. **The guard question against the moment of use: a disagreement, settled by rule 2 on 2026-12-19.** On 2026-12-17 the guard question took Velle's reading and assumes no constraint, even though the decision recorded a false alarm that the reading causes. The spec `TopUp` (notes/z3-parity.md, gap 3) is a scheduled rule that reads the records as the last transaction saved them, where `never (Account where balance < -50)` holds, and Velle still reports V2 and V8 with an account at -51. Two days later the moment of use was decided for `--check`: a scheduled rule's trigger is read at rest, with every constraint. The two decisions therefore read the same scheduled rule in two ways. Under the rule for group 2, the guard question should take the moment of the rule (at rest for a schedule or `after commit`), which removes the `TopUp` false alarm, and a "not guarded" error should need a run that starts with no stored records. **Built on 2026-12-19** in the commit "Ask the body questions at the moment of the rule by default". The default of `guardOf`, `takesOwnRecordInto`, and `createsInto` is now `AssumedConstraints.AtTheRulesMoment`, and `None` keeps Velle's reading. Over 74 specs (Velle's examples, `examples/`, and the mutants), 10 answers changed, all of the guard question, and no answer of the other two questions changed. Nine `NotGuarded` answers became `CouldNotTell`, because the constraints of the rule's moment removed the example: ApplyPayment in `invoice-settle` and `invoice-settle-narrowed`, ApplyReset in `permit-quota-boundary`, ApplyCancel in the mutant `bk-dropped-other-not-self`, TakePayment, QuoteRequest, and RecordCatalogue in Velle's orders, ApplyCorrection in peptides, and LayOut in platelayout. One `CouldNotTell` became `NotGuarded` with a confirmed example: RecordPlanting in peptides, where the constraint `never (PlantTrial where trial is not PermittedTrial)` let the tableau build an example that the run accepts. No answer became `Guarded` in these specs, because no rule there needs a constraint to be guarded; `TopUp` is the test of that case. Every change follows rule 2: an example that a constraint forbids at the rule's moment is gone.

3. **Gap 7, the frozen invoice and the rejected listing: a decision that was nearly asked twice.** The inventory note found that Velle refuses `examples/invoice-void-frozen.velle` (V5) and `examples/listing-rejected-sweep.velle` (V27), while this project accepts both. Claude was about to ask whether V5 and V27 should judge reachable states. The project owner had already decided this on 2026-12-12: the gates are judged "in a state the rules can actually produce", and the rejected-listing sweep was the very case that the owner accepted as a legitimate spec. Gap 7 needs no new decision. The gap is the 2026-12-12 decision, seen from Velle's side.

## Rule 2 for the questions about what a rule sets off (built 2026-12-19)

The three questions about what a rule sets off (`guardOf`, `takesOwnRecordInto`, and `createsInto`) now follow rule 2 on both sides. A proof of safety assumes the constraints of the rule's moment (commit f15a4cb), and a "can" answer carries a run that starts with no stored records and shows the failure (commit b8ef392). Without such a run, the answer is "could not tell", with the unconfirmed answer kept. Because a record may not come back to a rule within one request (OQ334), a run that Velle's cascade bound cuts short counts as the failure when the run shows the record coming back. Without that, every real endless loop would have lost its error, since an endless loop never settles.

Over 74 specs, the questions that Velle's checks actually ask lost nothing that those specs hold: every rule that V2 selects is proven guarded, the 23 scheduled rules without a `not` part that fire again keep their run, and the endless follow-up keeps its run. The real loops in `approval-chain-flag` and `approval-chain-plain` keep theirs too. The answers that changed are questions no Velle check asks today (72 rules that fire on a commit), and 21 answers about a rule that moves its record into another rule's condition, most of which ran out of the search's 10 seconds (notes/follow-ups.md, "Not built yet, and esoteric", item 6).

The 74 specs hold no error of Velle's check of a limit of one record, so they could not show whether that check loses errors. A measurement on 2026-12-24 asked only the 78 questions that the check asks, over membership, its 8 mutants, the 18 specs of Velle's test of the check, and one spec built from the check's example in checks.md. The tableau proved "cannot" for 70 questions, and two kept a run of one request. Four answers were lost, and all four are cases where Velle reports an error (example 7 of Velle's test, and the spec built from checks.md). The cause was the target of the search, not its budget: the search counted only a transaction that breaks no constraint, while the failure that this check reports is a request that the runtime refuses because the request's rules created two records under the limit. Since commits 38f40c3 and 2010156, `takesOwnRecordInto` takes an optional `limit`, the number of the constraint. With the limit given, the search also accepts a transaction whose only broken constraint is that limit, and the four answers keep their runs. A refused transaction changes no stored records, so the run still starts with no stored records and ends in the failure, as rule 2 asks. Without the limit nothing changes, and the snapshot of every spec stayed the same. No check passes the limit yet, because the check stays in Velle until the fold.

## What the two rules mean for Velle

Velle's group 2 checks give an error today when Z3 shows an example over the states that the shapes allow, whether or not the example can be reached. Under the rule for group 2, each of those checks gives an error only with a run that starts with no stored records and reaches the failure, and otherwise gives a notice. Every difference that the measurements found between Velle and this project goes in the direction that this rule predicts:

- V5 and V27: two specs that Velle refuses are accepted here (gap 7).
- V10: `examples/meter-allowance-trim.velle` is refused by Velle and accepted here, because the rules prove that the meter's allowance never goes below zero.
- V2 and V8: `TopUp` is refused by Velle, and the moment of the rule would accept it.
- V38: in 31 questions Velle cannot prove the answer and this project proves that the rule cannot take its record in. In 18, this project shows an example that a run confirms.

One difference goes the other way. In the mutant `bk-dropped-other-not-self`, this project reports an error for `Book`, with a run, where Velle only gives a note.

The cost of the rule is bounded by the witness search. By default the search tries at most 12 steps (transactions) and 10 seconds. A real error that the search cannot reach becomes a notice. On the mutation test the witness rule lost no true error (notes/witness-measurement.md), and Velle's 23 example specs hold no group 2 error from either side. That evidence was thin, because few specs hold an error at all, and the specs of Velle's own tests did show a loss: the search lost the four errors of the check of a limit of one record, until the fix of 2026-12-24 described above. A search target that requires a clean end can miss a check whose failure is a refused request, so a new check that uses the search needs a measurement on specs that hold its error.

## The proposal

The project owner was asked to confirm two rules, once, in place of further per-check questions. The project owner confirmed both on 2026-12-19.

1. **Group 1 judges the spec as written.** A check whose question is "can this statement of the spec ever take effect?" ranges over every record that the declarations allow, and an error needs no run.
2. **Group 2 judges the system by what can happen.** A check whose question is "can the running system go wrong?" may prove safety with the constraints of the moment and the proven facts, and gives an error only with a run that starts with no stored records and reaches the failure. Otherwise the check gives a notice. This applies to all 16 checks of the group when this project's answers replace Z3 in Velle.

The project owner confirmed both rules on 2026-12-19, and the open items resolve as follows.

| open item (notes/follow-ups.md) | what the rules say |
|---|---|
| The guard question's constraints (new, item 2 above) | Decided: the guard question takes the rule's moment, which reverses the default chosen on 2026-12-17. Built on 2026-12-19 (commit f15a4cb), with the 10 changed answers listed in item 2 above. |
| Gap 7 | Already decided on 2026-12-12. Nothing to add. |
| Follow-up 7, a created record with a conditional field | Group 2. The answer "could not tell" is a notice, which the rules allow. Moved to "recorded but not planned", and sorted as esoteric on 2026-12-20. |
| Follow-up 11, the bill loop | Group 2. An endless loop is an error only with a run, and the run here hits Velle's runtime crash, which is Velle's item. Moved to "waiting for the fold". |
| The nine conventions of the moment | Each convention picks a moment, and every moment that the conventions pick contains every reachable state at that point, so each proof stays sound. Confirmed as a group. |
| OQ334, whether a record may enter a rule twice in one request | Neither rule answers this item, because the item asks what Velle's language means. The project owner decided on 2026-12-19 that a record may not come back to a rule within one request. The check then belongs to group 2: an error with a run in which a record comes back, a notice otherwise. The work starts in Velle. |

## What the rules do not settle

- **What counts as a failure.** The rules say how to judge a failure, not what a failure is. Whether a rule that keeps firing for the same record is a failure at all (V2) is a question about the language, as the project owner noted on 2026-12-18. So was OQ334, which the project owner decided on 2026-12-19: a record may not come back to a rule within one request.
- **The checks that stay in Velle.** The graph of V16, the declared limits of V38, and the rows of V41 belong to Velle. The rules describe how their verdicts should be judged once the questions come from this project.
- **The judge of an example.** Velle's runtime and this project's evaluator both run examples. The fold must pick one (notes/follow-ups.md, "Waiting for the fold").
