# OQ333 — Where the condition solver gives Velle better validation than the checks that ask Z3

**Status:** opened 2026-12-15, when Dave asked for the condition solver from the separate project `velle-condition-solver` to replace the SMT solver. Needs Dave's decision: D1 is decided, and D3, D4, D5, and D6 await him. D2 also awaits him, and its recommendation rests on the comparison report of stage 2 (§3). D4 also awaits him. Stage 1, which moved the solver's code into the compiler and changed no check, was merged on 2026-12-15.

**In plain terms:** Velle checks a spec by asking a general-purpose logic engine, Z3, whether certain situations can happen. Dave built a second checker, the condition solver, that reasons about Velle's own concepts directly and proves more. This OQ decides, check by check, which of Velle's checks the new solver should take over, which new checks the solver brings, and what a check does when the solver cannot tell.

**See:** `wiki/Normative/checks.md`, the opening principles ("Fail-closed") and V9, which every comparison check asks; `compiler/src/main/kotlin/velle/translation/ConditionProver.kt`, the one class through which every check asks Z3; the README of the condition solver, which stage 1 moves to `compiler/src/main/kotlin/velle/conditionsolver/README.md`; OQ271 (whether the validator replays an example through the runtime), OQ53 (legitimate specs a check refuses), OQ54 (V9 and V18), OQ328 (conditions that read `count`, `sum`, or `length`), OQ81, OQ278, OQ283, OQ296, OQ299, and OQ325, each about what the Z3 checks prove or fail to prove today.

---

## 1. What runs today

### 1.1 Velle: one engine, and the checks that ask the engine

Every question a check puts to Z3 goes through `ConditionProver`. The code that writes a Velle condition as Z3 formulas, and the code that starts Z3, are about 5,700 lines in `compiler/src/main/kotlin/velle/translation/` and `compiler/src/main/kotlin/velle/solver/`. The build downloads Z3's native libraries for each kind of machine.

The checks that ask the engine, grouped by the kind of question:

| Group | Checks | What the check asks |
|---|---|---|
| Can these conditions hold together, or do they cover every record | V9 (two rules writing one field), V18 (every request answered), V23 and V28 (deletes), V24 and V25 (references and guards a delete breaks), V5 (writes to a `frozen` field), V27 (deletes of an `undeletable` record), V39 (a condition no record meets), V40 (an act every request of which is forbidden), and the state-flow diagrams (`StateFlowGen.kt`) | One question over the conditions of one record. |
| What a rule's body does to the rule's own condition | V2, V4, and V7 (a rule that fires again must take its record out of its condition), V38 and A13 (two creating rules under a limit of one record) | The state before the body and the state after the body. |
| What a rule does to a prohibition | V10, V26, V29, and A12 (a rule that writes, deletes, or fires without a request, against a `never`), V41 (a rule that cannot fire without breaking a prohibition) | The transaction a rule fires in, and the state the transaction closes in. |

The catalogue `wiki/Normative/checks.md` opens with the principle "Fail-closed": where a proof cannot be completed, the spec is rejected. V2, V5, V9, V10, V23, V24, V25, V27, and V28 follow that principle. V39, V40, and V41 report only a definite answer and draw nothing when Z3 cannot tell. A12 and A13 turn "cannot tell" into an advisory.

When Z3 gives an example of a failure, the validator replays the example through the runtime before reporting the example (`compiler/src/main/kotlin/velle/translation/Replay.kt`; OQ271).

### 1.2 The condition solver

The condition solver is about 25,400 lines of Kotlin, built since 2026-12-09 in `/Users/daveclay/code/velle-condition-solver` against Velle's parser and `Model`, and on purpose without any of Velle's checking code. The solver has these parts:

- A layer that resolves each condition once, so that `exists Payment for this`, `count(payments) > 0`, and `payments is not empty` become the same object.
- A tableau, which answers "can one record meet every one of these conditions" by trying to draw a small sketch of records in which the conditions hold. The answer is one of four: the conditions are contradictory, the conditions can hold, no clash was found but the sketch holds facts the tableau does not read exactly, or the tableau could not tell within its limits. The tableau reasons about comparisons of numbers, dates, and durations, about whole numbers, about counts and sums of collections, and about equality of texts. The tableau does not read the content of a text (`contains`, `matches`, `length`).
- An analysis of what each rule does to each constraint, at the end of the transaction the rule fires in. The analysis answers "every firing breaks the constraint" (an error), "some firings break the constraint" (the request is refused at the end of the transaction), "no firing breaks the constraint" (safe), or "could not tell".
- Facts proven from the rules. When an answer cannot be made safe from the prohibitions alone, the solver tries to prove a fact that the rules keep, by induction over every transaction, and asks again with the fact.
- A witness search. A witness is a sequence of acts and ticks from empty books that ends in the failure. Under the rule Dave set for the solver on 2026-12-12, a finding is an error only when the search finds a witness. Otherwise the finding is "could not tell", with the reason.
- An independent evaluator, which checks every example the tableau builds.
- Analyses that Velle has no check for, listed in §1.3.

### 1.3 How the two line up

| Velle check | The solver's counterpart | How close |
|---|---|---|
| V39, V40 | The tableau's question "can this hold", over each refinement, rule, and act | Direct. |
| V9, V18, V23, V24, V25, V28, and the diagrams | The same question, asked of a set of conditions or of their negations | Direct. The solver has no caller of these questions yet. |
| V5, V27 | The write gates: "Writes that an `undeletable` or `frozen` refinement forbids" | Direct, and the solver proves more (§1.4). |
| V10, V26, V29, A12, V41 | The analysis of what a rule does to a constraint | Close. The solver also tells a refusal over a transient act from a constraint over a kept shape. |
| V38, A13 | The advisory "a rule that can create a second record for the same member" | Partial. The questions differ. |
| V2, V4, V7 | None | The solver has the parts a port needs (`ApplyWrite.kt`, `TransactionRun.kt`), and no question of this kind. |

The solver's analyses that Velle has no check for:

- A required field that a rule fills with a selection, such as `first(...)` or `(OpenDelinquencyFlag for this)`, which the selection may leave empty.
- The advisory "what a constraint allows", which says, for example, that a constraint allows at most one `StandingBooking` at a time.
- The refused inputs of a finding, written as conditions in the spec's own terms, in place of one example.
- The advisories that rest on a witness, such as a rule that can create a second record for the same member.
- The refinement map, which says how every two refinements of a shape relate.

### 1.4 A case where the solver proves a spec Velle refuses

`working-docs/examples/survey/77-undeletable-sweep-of-rejected-refused.velle` (on the branch `oq333`) is a valid spec. A rule deletes every rejected listing, and a published listing is `undeletable`. Read alone, the sweep's condition allows a listing that is both rejected and published. The rules never produce such a listing, because only a draft can be rejected and a rejected listing cannot be published.

Velle refuses the spec today, with V27: "rule 'SweepRejected' deletes a 'Listing' ('delete this'), but a member of 'PublishedListing' is undeletable, and it can delete a member of 'PublishedListing', for example when the rule fires for a Listing with rejected true and isDraft false." The condition solver proves the fact "a rejected listing is a draft" from the rules, and then proves the sweep safe.

## 2. What to decide

### D1. A check refuses a spec only when the solver shows a sequence of acts that reaches the failure · Decided 2026-12-15

Does a check that asks the solver refuse a spec only when the solver finds a witness, and say "could not tell" in an advisory otherwise, in place of today's principle that a proof that cannot be completed is an error?

Today `checks.md` says "Fail-closed": a legitimate spec that the compiler cannot prove and a dangerous spec that the compiler cannot prove draw the same error. The solver follows the opposite rule, which Dave set on 2026-12-12: "a false alarm is worse than 'not checked'", because a false alarm leaves the author with a valid spec that the author cannot run.

The spec of §1.4, with what each check does with each line:

```velle
shape Listing {                                -- a kept shape
    title: text
    isDraft: boolean initially true            -- every listing starts as a draft
    rejected: boolean initially false
}

shape PublishedListing = Listing where not isDraft {
    undeletable                                -- V27: every rule that deletes a Listing must prove the record is not a member
}

transient act OpenListing {
    title: text
}

rule ApplyOpen when OpenListing {
    Listing from { title: title }              -- creates a draft that is not rejected
}

transient act Reject {
    listing: one Listing
}

never (Reject where not listing.isDraft)       -- a refusal: only a draft can be rejected

rule ApplyReject when Reject {
    listing.rejected = true
}

transient act Publish {
    listing: one Listing
}

never (Publish where listing.rejected)         -- a refusal: a rejected listing cannot be published

rule ApplyPublish when Publish {
    listing.isDraft = false
}

rule SweepRejected when (Listing where rejected) {
    delete this                                -- Velle today: V27 refuses, from the condition alone
}                                              -- The solver: safe, since the rules keep "rejected implies isDraft"
```

Under D1, a spec where the solver can neither prove the delete safe nor find a witness would compile, with an advisory that names the rule, the gate, and why the solver could not tell. At run time the runtime refuses the delete, as the runtime does today.

**Recommendation:** yes. An error requires a witness, and "could not tell" is an advisory, as A12 and A13 already are for two checks. The spelling that silences the advisory is the one today's errors name, such as `not (this is PublishedListing)`.

**If we do it**
- Pro: no valid spec is refused because the checker is weak. The listing spec compiles.
- Pro: every error comes with a sequence of acts the author can follow, which is the strongest form of explanation Velle can give.
- Pro: one rule decides every check, in place of today's mix of failing closed (V5, V27, V10) and staying silent (V39, V40, V41).
- Con: a spec that the solver cannot judge compiles, and the failure is found at run time, where the runtime refuses the commit. The author must read the advisory.
- Con: the "Fail-closed" principle of `checks.md` is withdrawn, and what Reference §1 says about compiling, which the catalogue cites for that principle, is restated. A spec that compiles is no longer proven safe at every gate. The design principle "a design in which a wrong state cannot be represented beats one in which it is checked" is not affected, since neither rule makes a wrong state unrepresentable.
- Con: an error waits on the witness search, which costs time on large specs (about 20 seconds on each pharmacy spec with every input listed, nothing on the default reports of the examples).

**If we don't**
- Pro: a spec that compiles is proven, or the author was made to restructure the spec until the spec could be proven.
- Con: the listing spec and specs like it stay refused. The author must add a guard that the rules make redundant, such as `not (this is PublishedListing)`, only to satisfy the checker. OQ53 lists other refusals of the same kind.
- Con: the solver's witness search becomes an explanation of an error rather than the condition for one.

#### Proposed changes

- `wiki/Normative/checks.md`: the principle "Fail-closed" is replaced by "An error has a witness", and each check that fails closed today (V2, V5, V9, V10, V23, V24, V25, V27, V28) says what the compiler reports when the solver cannot tell.
- `wiki/Reference/Reference-01-Principles.md`: what compiling proves is restated.
- A new advisory in `checks.md` for "the compiler could not tell", which absorbs A12 and A13, or one advisory per check.
- The diagnostics catalogue gains a spec per new message, and the specs of today's refusals that the solver proves safe move to compiler tests that assert the spec compiles.

**Decided:** where the solver cannot prove a spec valid, the compiler does not fail. The compiler gives a notice that does not fail the compile, says that the compiler could not check, and names the conditions that the compiler could not check where it can. `checks.md` changes to allow a spec that cannot be proved (Dave, 2026-12-15). Dave's reasoning: the rule of the condition solver project, that a false alarm is worse than "not checked", was specific to building that solver. The rule protected an author who wrote a spec that a human can read as valid, and whom a failure would stop from running the spec only because the proving mechanism is limited. For Velle, the goal is to tell the author as much as possible about whether the spec is valid. Where the compiler could not tell, the author can choose to run the spec or to restructure the spec. The principle that replaces "Fail-closed" is therefore not "an error has a witness". What counts as an error when the solver finds an example but no sequence of acts is D5, and what kind of message the notice is, is D6.

### D2. The tableau answers every question the checks put to Z3

Does the tableau answer every question that a check asks Z3 today, including the questions that have no counterpart in the solver yet (V2, V4, V7, and the questions of V38 about a rule's body), so that Z3 leaves the build?

The recommendation waits on the comparison report of stage 2 (§3), which runs both engines over every example, every survey spec, and every spec of the diagnostics catalogue, and lists each question that one engine settles and the other does not. Two gaps are known before the report:

- The tableau does not read the content of a text: `contains`, `matches`, and `length`. Z3 reads a text as a sequence of characters. Velle today refuses `shape Odd = Coupon where length(code) > 3 and length(code) < 2` with V39, and the tableau's README says that the tableau cannot settle such a condition. The comparison of stage 2 pins this case.
- V2, V4, and V7 have no counterpart. Each needs a question written on the tableau's model of a rule's writes (`ApplyWrite.kt`).

**Recommendation, pending the report:** yes, with each question that Z3 settles and the tableau does not either ported before Z3 leaves, or listed here as a loss that Dave accepts.

**If we do it**
- Pro: one engine that reasons in Velle's terms answers every check, and the Z3 native libraries leave the build. Those libraries are about 130 MB of the compiler's jar before compression, and the whole jar is 58 MB compressed.
- Pro: answers do not depend on Z3's step limit or on how a condition is spelled for Z3.
- Con: the content of a text is not reasoned about until the tableau learns to.
- Con: the port of V2, V4, and V7 is new code with no tests of its own yet.

**If we don't**
- Pro: Z3 stays as a second engine for the questions the tableau does not settle.
- Con: two engines answer the same kind of question in different terms, and a check may get different answers depending on which engine is asked.

#### Proposed changes

- Written after the stage 2 report.

### D3. The solver's own analyses that become checks

Which of the solver's analyses with no Velle counterpart become checks, and is each one an error or an advisory?

Recommendation for each, by the split in `compiler/CLAUDE.md` (an error when the meaning is undefined, an advisory when the meaning is defined and may not be intended):

| Analysis | Recommendation | Why |
|---|---|---|
| A required field filled by a selection that may be empty | An error, with a witness under D1 | The firing fails, so the rule's statement never takes effect for that record. |
| What a constraint allows ("at most one `StandingBooking` at a time") | An advisory | The constraint has a defined meaning, which the author may not have intended. |
| A rule that can create a second record for the same member | An advisory, beside A13 | The author may want one record each time. |
| The refused inputs as conditions | Part of the message of each error and advisory, not a check | The list explains a finding and adds no finding. |
| The refinement map | Not a check. A matter for `velle describe` and the diagrams, to be opened as its own OQ | The map describes the spec and finds nothing wrong. |

**If we do it**
- Pro: Velle reports failures that no check finds today. `working-docs/examples/survey/78-required-field-empty-selection-accepted.velle` (on the branch `oq333`) is the membership example with one trigger narrowed, so that a rule fills the required reference `flag` from an empty selection. Velle compiles the spec with no message, and the solver's required-field check reports the failure.
- Con: each new check is a new message, with a spec in the diagnostics catalogue and a section in `checks.md`.

**If we don't**
- Pro: the checks Velle has stay as they are, and the move is only a change of engine.
- Con: what the solver finds and Velle does not stays unreported, and the solver's work on those analyses is lost.

#### Proposed changes

- Written once D1 and D3 are decided.

### D4. The condition solver confirms its examples by running them through Velle's runtime, not through an evaluator of its own

Once the condition solver is Velle's checker, does the solver confirm each example and run each witness search through Velle's runtime, the code that runs a deployed system, in place of the evaluator that the solver project wrote for itself?

Both checkers confirm an example before showing the example to the author, because a checker can be wrong about what a spec means. Each confirms with different code today:

- **Velle's current validator, the one that asks Z3.** When Z3 gives an example, `Replay` in `compiler/src/main/kotlin/velle/translation/Replay.kt` puts the example's records into a running system and reads each condition with the runtime's own `eval`. The example is shown only when the runtime agrees. So the example is checked against what a deployed system would actually do.
- **The condition solver.** The solver confirms an example with `Evaluator` in `compiler/src/main/kotlin/velle/conditionsolver/tableau/Evaluator.kt`, which the solver project wrote apart from Velle's runtime and apart from the tableau. The witness search (`tableau/WitnessSearch.kt`) and the check of each refusal (`tableau/RefusalCheck.kt`, `tableau/TransactionRun.kt`) run acts, rules, and ticks with that evaluator, and never with the runtime. The evaluator states its own rules for an absent value, which follow the tableau's rules, not the runtime's code.

So, inside Velle, two pieces of code would say what a condition means: the runtime and the solver's evaluator. When the two differ, the solver could confirm an example, or a sequence of acts, that a deployed system would never produce.

OQ271 asks a broader question: whether the validator confirms examples on every compile at all. This decision is only about which code confirms, when an example is confirmed.

**Recommendation:** yes, the runtime. The solver's evaluator is kept only where the runtime cannot do the job, and each such place is listed in the build.

**If we do it**
- Pro: one piece of code says what a condition means, so an example that the compiler shows is one that a deployed system would produce.
- Pro: about the code of `Evaluator.kt`, `TransactionRun.kt`, and the parts of `WitnessSearch.kt` that run acts leaves the compiler, and with them a second copy of Velle's evaluation rules that would have to follow every change to the runtime.
- Con: the witness search tries thousands of states for one finding (4,396 for one mutant of the membership example), and the runtime may be much slower per state than the solver's evaluator. The time is unmeasured.
- Con: the runtime refuses a record with a required field missing, so each example must be complete before the runtime reads the example. `Replay` already fills such fields.

**If we don't**
- Pro: the witness search keeps its speed, and the solver works as the solver project measured.
- Con: a difference between the solver's evaluator and the runtime gives the author a wrong example or a wrong sequence of acts, with no check that catches the difference.
- Con: every change to how the runtime evaluates must also be made in the solver's evaluator.

#### Proposed changes

- `compiler/src/main/kotlin/velle/conditionsolver/tableau/`: the example checks, the refusal checks, and the witness search run through the runtime, through `Replay` or a shared part of `Replay`. `Evaluator.kt` is removed, or kept only for the places the build lists.
- A measurement of the witness search's time over the example specs, before and after, written into this section.

### D5. A failure the solver shows in one state of the books, but cannot reach by a sequence of acts, is a notice and not an error

When the solver finds a state of the books in which a rule breaks a prohibition or a gate, and the witness search finds no sequence of acts and ticks from empty books that reaches that state within its limits (12 steps and 10 seconds by default), does the compiler report an error, or a notice that the compiler could not check, which shows the state?

A failure that the solver proves without any state of the books stays an error under every answer. `shape Odd = Coupon where length(code) > 3 and length(code) < 2` is one: the condition can never hold, so nothing needs to be reached.

The question matters because a state of the books can meet every shape and every prohibition and still never occur, since no act and no rule produces the state. The solver's own measurement on 2026-12-12 (`working-docs/condition-solver/notes/open-work.md`, "The witness rule is in place") showed both cases among 8 findings that the tableau called errors. Six had a witness. Two had none: one was a false alarm, in the mutant `compiler/src/test/resources/conditionsolver/mutants/membership/mem-open-guard-dropped.velle`, and the other was true only because no booking could ever be saved, in `mutants/bookings/bk-dropped-other-not-self.velle`.

**Recommendation:** a notice. The notice shows the state, says that the compiler found no sequence of acts that reaches the state within its limits, and names the limit. This follows D1: the compiler does not fail where the compiler cannot tell, and the author decides.

**If we do it**
- Pro: no false alarm of the kind in `mem-open-guard-dropped` fails a compile.
- Pro: every error shows a sequence of acts the author can follow from empty books.
- Con: a real failure whose sequence is longer than the search's limits compiles, with a notice. Such sequences exist: for the pharmacy rule `RecordPickup`, the search finds no sequence within 14 steps and 60 seconds, because the sequence needs 12 or more transactions and forms the search cannot run yet (the same notes, "Pharmacy witness"). That finding is a request refused at the end of the transaction, not an error, so the case shows the limit and not a lost error.

**If we don't**
- Pro: every failure the solver can show in some state is an error, whether or not the state can be reached.
- Con: a spec with a false alarm cannot run, which D1 rules out for a proof that the compiler cannot complete.

#### Proposed changes

- `wiki/Normative/checks.md`: each check that reports a failure in a state of the books says that the failure is an error when a sequence of acts reaches the state, and a notice otherwise.

### D6. "Could not check" is a third kind of message, beside errors and advisories, that no spelling silences

Is the notice of D1 a third kind of message, printed apart from the errors and the advisories, which no spelling silences, or is it an advisory?

Velle has two kinds of message today. An error is for a statement whose meaning the spec leaves undefined, and fails the compile. An advisory is for a statement whose meaning is defined but which the author may not have intended, and an explicit spelling silences the advisory (`compiler/CLAUDE.md`, "Errors and advisories"). A notice that the compiler could not check fits neither kind. The statement's meaning is defined, and nothing suggests that the author did not intend the statement. Only the compiler's proof is missing. A12 and A13 are such notices today, filed as advisories.

The notice names what the compiler could not check, where the solver can say so:
- the parts of a condition the solver does not read, such as a `matches` on a text or a call to a registered function;
- the facts the solver kept but could not reason about exactly, such as a product of two values;
- the limit the solver reached, such as its limit on branches or the witness search's limit on steps.

**Recommendation:** a third kind, named "not checked", printed after the errors and the advisories, and not silenced by any spelling. A12 and A13 move into the new kind.

**If we do it**
- Pro: the author sees at once which messages ask for a change of the spec (the advisories) and which only report the compiler's limits (the notices).
- Pro: an author who chooses to run the spec does not have to write anything to silence the notice.
- Con: a notice reappears at every compile until the solver learns to check the case or the author restructures the spec.
- Con: a third kind of message is new to every tool that reads the compiler's output, such as the skill and `velle try`.

**If we don't** (the notice is an advisory)
- Pro: Velle keeps two kinds of message.
- Con: an advisory needs a spelling that silences the advisory, and a notice has none, since nothing in the spec is wrong. The rule of `compiler/CLAUDE.md` for advisories would have an exception.

#### Proposed changes

- `wiki/Normative/checks.md`: a section for the notices, with A12 and A13 moved into the section under new labels.
- `compiler/CLAUDE.md`, "Errors and advisories": the third kind and what the third kind is for.
- The compiler's output, the skill under `skills/`, and `velle try` print the notices apart from the errors and the advisories.

## 3. The stages

1. Move the code of the solver into the compiler, under `velle.conditionsolver`, cleaned to the repo's Kotlin rules, with no change to any check. This is the task `condition-solver-module`, built by a worker since 2026-12-15.
2. Add a checked-in comparison that runs Z3 and the tableau over every example spec, every survey spec, and every spec of the diagnostics catalogue, and lists each question that one engine settles and the other does not. The report is the evidence for D2.
3. Move each check as D1 to D3 decide.
4. Remove Z3, JavaSMT, the native libraries, and `velle.translation` and `velle.solver`, once no check asks Z3.

## 4. Work items

- [x] Build stage 1, the move of the solver into the compiler (merged on 2026-12-15 as 106d149e).
- [ ] Build stage 2, the comparison of the two engines.
- [ ] Remove the private function `chainOf` and its cache in `compiler/src/main/kotlin/velle/conditionsolver/tableau/Refusals.kt`, which nothing calls.
- [ ] Correct the KDoc of `describe` in `tableau/RefusedCases.kt`, which says the function returns null, and stop `CaseDescriber` from keeping the shortest paths between calls, which makes `nameOf` depend on the branch described last.
- [ ] Remove the discarded lookup `info0` in `CollectionBounds.find` in `tableau/CollectionFacts.kt`, and the subtraction of zero in `RefusedCases.weaker`.
- [ ] Make `crossCheck` in `CrossCheckCommand.kt` report a spec that does not load, as the other report commands do.
- [ ] Finish the cleanup to the Kotlin rules that stage 1 left: the deep blocks that return or reassign outer values in `Refusals.kt`, `WitnessSearch.kt`, `FourierMotzkin.kt`, `RefusalCheck.kt`, `UnrefusedPaths.kt`, and `CollectionFacts.kt`, and the `Pair`, `Triple`, and `Map` values in signatures that are not private in `Branch.kt`, `Closing.kt`, and five other files.
- [ ] Move the specs that the report commands read out of `compiler/src/test/resources/conditionsolver/`, since code under `main` reads them there, or decide that the report commands are a test tool.
- [ ] Write D2's proposed changes from the comparison.
- [ ] Open an OQ for what `x is R` means when `x` is absent, from the solver's `TODO.md` (now `working-docs/condition-solver/TODO.md`, once stage 1 is merged), which Dave left undecided on 2026-12-09.
- [ ] Open an OQ for the refinement map as part of `velle describe` or the diagrams, if D3 agrees.
