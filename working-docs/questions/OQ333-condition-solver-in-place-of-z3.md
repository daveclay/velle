# OQ333 — Where the condition solver gives Velle better validation than the checks that ask the SMT solver

**Status:** opened 2026-12-15, when Dave asked for the condition solver to replace the SMT solver. Needs Dave's decision on the build question B2 in §6. Every decision, D1 to D9, and B1 are decided, and D3 moved to OQ335. The build is under way. Stage 1 is done. Stage 2 is built on the branch `tableau-prover` and is not merged (§2.5, §4).

**In plain terms:** when Velle compiles a spec, Velle checks the spec by asking a general-purpose logic engine whether certain situations can happen. Dave built a second engine that reasons about Velle's own concepts directly and proves more. This OQ decides, check by check, which of Velle's checks the new engine takes over, which new checks the new engine brings, and what Velle tells the author when the new engine cannot decide.

**See:** `wiki/Normative/checks.md`, the opening principles ("Fail-closed") and V9, which every check that compares conditions asks; `compiler/src/main/kotlin/velle/translation/ConditionProver.kt`, the one class through which every check asks the SMT solver; `condition-solver/README.md`, the design of the condition solver; OQ271 (whether the validator replays the SMT solver's examples through the runtime on every compile), OQ53 (legitimate specs a check refuses), OQ54 (V9 and V18), OQ328 (conditions that read `count`, `sum`, or `length`), OQ81, OQ278, OQ283, OQ296, OQ299, and OQ325, each about what the checks that ask the SMT solver prove or fail to prove today.

---

## 1. Words used in this file

Each of these words means exactly one thing in this file.

- **The validator** is everything Velle checks when Velle compiles a spec: every numbered check (V1, V2, ...) and every advisory (A1, A2, ...) in `wiki/Normative/checks.md`. Some checks ask the SMT solver a question. The other checks read the spec directly and ask no engine.
- **A check** is one numbered entry of `checks.md`, such as V27.
- **The SMT solver** is Z3, the general-purpose logic engine that the validator uses today. Z3 is a library written in C, which the compiler reaches through the Java library JavaSMT. The code that writes a Velle condition in Z3's terms is in `compiler/src/main/kotlin/velle/translation/`, and the code that starts Z3 is in `compiler/src/main/kotlin/velle/solver/`. Every question goes through the class `ConditionProver`.
- **The condition solver** is the engine Dave built in the separate repository `velle-condition-solver` from 2026-12-09, and which lives in the module `:condition-solver` since 2026-12-27: the directory `condition-solver/` and the Kotlin package `conditionsolver`. Nothing in the compiler or the runtime depends on the module. The name is a working name until D7 is decided. The condition solver has these parts, each named in this file by the name below:
  - **The tableau** answers one question: can one record meet every one of these conditions? The tableau answers by trying to draw a small sketch of records in which the conditions hold.
  - **The refusal analysis** asks, for each rule and each prohibition, whether the rule's firing can leave the books in a state that the prohibition forbids at the end of the transaction.
  - **The proof of facts from the rules** proves a fact that no prohibition states but every rule keeps, such as "a rejected listing is always a draft", so that the refusal analysis can use the fact.
  - **The witness search** looks for a witness, defined below.
  - **The condition solver's evaluator** (`tableau/Evaluator.kt`) works out whether a condition holds for a given set of records. The condition solver's evaluator is code of its own, apart from the runtime.
- **The solver project** is the repository `velle-condition-solver` itself, where the condition solver was built and where Dave decided some rules for the condition solver alone.
- **The runtime** is the code that runs a deployed Velle system: it evaluates conditions, fires rules, and commits records.
- **A witness** is a sequence of acts and ticks, starting from empty books, after which a rule breaks a prohibition or a gate. A witness shows that a failure can really happen.
- **A notice** is the message of D1 that says the validator could not check something and does not fail the compile. D6 decides what kind of message a notice is.

## 2. What runs today

### 2.1 The validator and the SMT solver

The code that writes a Velle condition in Z3's terms, and the code that starts Z3, are about 5,700 lines. The build downloads Z3's native libraries for each kind of machine.

The checks that ask the SMT solver, grouped by the kind of question:

| Group | Checks | What the check asks the SMT solver |
|---|---|---|
| Can these conditions hold together, or do they cover every record | V9 (two rules writing one field), V18 (every request answered), V23 and V28 (deletes), V24 and V25 (references and guards that a delete breaks), V5 (writes to a `frozen` field), V27 (deletes of an `undeletable` record), V39 (a condition no record meets), V40 (an act every request of which is forbidden), and the state-flow diagrams (`StateFlowGen.kt`) | One question over the conditions of one record. |
| What a rule's body does to the rule's own condition | V2 and V4 (a rule that fires again must take its record out of its condition); V8, V16, and A4, which ask the same question of a rule to learn whether the rule has a guard; V38 and A13 (two creating rules under a limit of one record) | One question over the state before the body and the state after the body. |
| What a rule does to a prohibition | V10, V26, V29, and A12 (a rule that writes, deletes, or fires without a request, against a `never`), V41 (a rule that cannot fire without breaking a prohibition) | One question over the transaction a rule fires in, and the state the transaction closes in. |

`checks.md` opens with the principle "Fail-closed": where a proof cannot be completed, the validator rejects the spec. V2, V5, V9, V10, V23, V24, V25, V27, and V28 follow that principle. V39, V40, and V41 report only a definite answer, and draw nothing when the SMT solver cannot tell. A12 and A13 turn "the SMT solver cannot tell" into an advisory.

When the SMT solver gives an example of a failure, the validator runs the example through the runtime before showing the example to the author (`compiler/src/main/kotlin/velle/translation/Replay.kt`; OQ271).

### 2.2 The condition solver

The condition solver is about 20,700 lines of Kotlin, not counting its tests. The solver project built the condition solver against Velle's parser and `Model`, and on purpose without any of the validator's code. Besides the parts named in §1, the condition solver has a layer that resolves each condition once, so that `exists Payment for this`, `count(payments) > 0`, and `payments is not empty` become the same object.

The tableau gives one of four answers: the conditions are contradictory; the conditions can hold; no clash was found, but the sketch holds facts the tableau does not read exactly; or the tableau could not tell within its limits. The tableau reasons about comparisons of numbers, dates, and durations, about whole numbers, about counts and sums of collections, and about equality of texts. The tableau does not read the content of a text (`contains`, `matches`, `length`).

The refusal analysis answers "every firing breaks the prohibition", "some firings break the prohibition" (the request is refused at the end of the transaction), "no firing breaks the prohibition", or "could not tell". When an answer cannot be made safe from the prohibitions alone, the refusal analysis asks the proof of facts from the rules for a fact, and asks again with the fact.

In the solver project, Dave set a rule on 2026-12-12: a finding of the condition solver is an error only when the witness search finds a witness, and is "could not tell" otherwise.

### 2.3 How the checks line up with the condition solver

| Check | The part of the condition solver that asks the same question | How close |
|---|---|---|
| V39, V40 | The tableau, over each refinement, rule, and act | The same question. |
| V9, V18, V23, V24, V25, V28, and the diagrams | The tableau, over a set of conditions or over their negations | The same question. Nothing in the condition solver asks these questions yet. |
| V5, V27 | The refusal analysis's check of writes that an `undeletable` or `frozen` refinement forbids | The same question, and the condition solver proves more (§2.4). |
| V10, V26, V29, A12, V41 | The refusal analysis | A close question. The refusal analysis also tells a refusal over a transient act apart from a constraint over a kept shape. |
| V38, A13 | The condition solver's advisory "a rule that can create a second record for the same member" | A different question about the same failure. |
| V2, V4, V8, V16, A4 | None | The condition solver has the parts that such a question needs (`ApplyWrite.kt`, `TransactionRun.kt`), and asks no such question. |

What the condition solver finds that no check finds:

- A required field that a rule fills with a selection, such as `first(...)` or `(OpenDelinquencyFlag for this)`, which the selection may leave empty.
- The advisory "what a constraint allows", which says, for example, that a constraint allows at most one `StandingBooking` at a time.
- The refused inputs of a finding, written as conditions in the spec's own terms, in place of one example.
- The advisories that the condition solver reports only with a witness, such as a rule that can create a second record for the same member.
- The refinement map, which says how every two refinements of a shape relate.

### 2.4 A case where the condition solver proves a spec that the validator refuses

`working-docs/examples/survey/77-undeletable-sweep-of-rejected-refused.velle` is a valid spec. A rule deletes every rejected listing, and a published listing is `undeletable`. Read alone, the sweep's condition allows a listing that is both rejected and published. The rules never produce such a listing, because only a draft can be rejected and a rejected listing cannot be published.

The validator refuses the spec today, with V27: "rule 'SweepRejected' deletes a 'Listing' ('delete this'), but a member of 'PublishedListing' is undeletable, and it can delete a member of 'PublishedListing', for example when the rule fires for a Listing with rejected true and isDraft false." The condition solver proves the fact "a rejected listing is a draft" from the rules, and then proves the sweep safe.

### 2.5 What changes when the tableau answers the validator's questions

On 2026-12-27 the branch `tableau-prover` made the validator ask the tableau the three questions that the tableau answers one for one: whether some conditions can hold together for one record, whether a rule's body takes its record out of the rule's condition, and whether a body takes its own record into another rule's condition. The compiler asks through the interface `velle.proof.ConditionEngine` (`compiler/src/main/kotlin/velle/proof/ConditionEngine.kt`). The module `:condition-solver` registers the tableau as the engine (`condition-solver/src/main/kotlin/conditionsolver/engine/TableauConditionEngine.kt`), and Z3 answers whenever the module is not on the classpath. The compiler's tests, the skill's jar, and each example's `generate` task carry the module. The questions of V10, V26, V29, A12, and V41 still go to Z3, because nothing in the condition solver answers those questions one for one (D8).

The tableau is asked the question that Z3 is asked. The tableau assumes no constraint and runs no witness search. The runtime confirms each example of the tableau before an author sees the example, as the runtime confirms Z3's examples (`Replay`). Where the tableau settles a question neither way, the answer is "not proven", with a reason of its own (`NotProvenReason.ConditionSolverCouldNotTell`), so every check treats the answer as the check treats Z3's "not proven" today. D1 is not built yet.

Two artifacts on the branch `tableau-prover` show what changes:

- `condition-solver/reports/validation-comparison.md`, written by `./gradlew :condition-solver:compareValidation`, validates 303 specs with each engine: every example spec, every survey spec, every spec of the diagnostics catalogue, and the condition solver's own examples and mutants. The diagnostics of 291 specs are the same under both engines. The validator took 8 seconds over the 303 specs with the tableau, and 19 seconds with Z3.
- The compiler's own tests, run with the tableau as the engine. Of 1,651 tests, 8 fail.

| What changes | Where the change shows | Count |
|---|---|---|
| A spec that compiled is refused, rightly | survey file 76, V39 | 1 |
| The tableau proves a condition empty that Z3 does not | V39, in survey file 76 and in three specs under `condition-solver/examples/z3-parity/` | 4 |
| The tableau shows an example where Z3 could not prove anything | V1, V2, and V18 in the diagnostics catalogue; V5 in `FrozenFieldTakenShapeTest` and in the skill's `language.md` (`SkillReferenceTest`) | 5 |
| Z3 settles a question that the tableau leaves open, as `condition-solver/notes/z3-parity-choices.md` expected | `GuardProofTest`, `NeverProofTest` | 2 |
| Z3 settles a question that the tableau leaves open, and nothing expected the loss | `ComparingConditionsTest` (V1), `PathResolutionDisagreementTest` (V16), the V18 question of `F2-is-held-on-a-value.velle` | 3 |
| Only the wording of an example changes | V5 and V27, in four specs | 4 |
| Z3 is never started | `ComparingConditionsTest` | 1 |

**The spec that changes verdict.** `working-docs/examples/survey/76-depth-3-count-same-records-accepted.velle` states one count of the invoice's payments above zero, and a second count of the same payments, spelled differently, at zero. No invoice can meet both. Z3 gives each count an unknown value keyed by the count's text, so Z3 misses the contradiction (OQ328 §1). The tableau resolves both counts to the same set of records and proves the refinement empty, so V39 refuses the spec.

**The examples where Z3 could not prove anything.** One case shows what the change gives an author. In `compiler/src/test/resources/diagnostics/V2-guard-not-proven.velle`, the rule `Settle` records a payment for each of an invoice's charges, and the rule's condition reads the sum of the invoice's payments. Z3 says that the compiler cannot prove the guard, because Z3 does not work out the sum or follow the `for each`. The tableau says that "an Invoice with total 1 still meets its condition after the body runs". An invoice with no charges gets no payment, so the rule fires for the invoice again every day. One side effect follows: the diagnostics catalogue has no spec left that draws the "cannot prove" wording of V1, V2, or V18.

**The losses that `condition-solver/notes/z3-parity-choices.md` expected.**

- `GuardProofTest`, "a guard over a shape several shapes take is refused when the body makes the record for another one", is item 2 of that note. A body creates a record whose field holds `if note == "x" then this else none`. Z3 shows an ask whose note is not "x", and the tableau cannot tell.
- `NeverProofTest`, "a reference to a deleted record reads as absent afterwards", asks the guard question of a rule that deletes a record other than the rule's own record. That form belongs to item 1 of the note, and the guard question does not follow the form yet. Z3 proves the guard, and the tableau cannot tell. Because V2 still refuses what the compiler cannot prove, a guarded rule with such a delete is now refused.

**The losses that nothing expected.**

- `ComparingConditionsTest`, "V1 - two rules over a Price above 100 and at most 99_99 validate, since the type orders its constants". The amount is of an extension type whose constants are ordered (`velle.test.Price`). Z3 orders the constants and proves that no amount is both above 100 and at most 99.99. The tableau keeps both comparisons as facts that the tableau does not reason about, so V1 refuses a valid spec.
- `PathResolutionDisagreementTest`, "the serialization domain reads a filter that names a refinement on that refinement's own properties, as the validator does". The rule `Flag` fires for `Member where not flagged and exists (loans where LateLoan and penalty > 10)`, and `penalty` is a property of the refinement `LateLoan`. The tableau's resolver looks for `penalty` on `Loan` and fails, so the guard question cannot be asked, and V16 refuses a spec whose body sets `flagged = true`.
- `compiler/src/test/resources/diagnostics/F2-is-held-on-a-value.velle` writes `is held` on a text, which F2 refuses. Z3 still shows V18's example beside the F2 error. The tableau cannot read that `is held`, so V18's question stays open. The spec is refused under both engines.

**Z3 is never started.** `ComparingConditionsTest`, "a solver that cannot start stops the command with exit code 3 and says nothing of the spec", expects the command to stop when Z3 cannot start on the machine. The tableau answers every question that the test's spec asks, so Z3 is never started, and the command validates the spec.

**What the swap does not change.** `condition-solver/examples/invoice-void-frozen.velle` and `condition-solver/examples/listing-rejected-sweep.velle`, which holds the spec of §2.4, are still refused with V5 and V27 under both engines. The tableau proves both writes safe only with the facts that the proof of facts from the rules gives, and the swap asks the tableau the question that Z3 is asked, without those facts. Judging a gate in a state the rules can reach is a change to V5 and V27 (D8). Item 5 of `condition-solver/notes/z3-parity-choices.md`, a loop through records that a body creates, needs a question that V16 does not ask, which OQ335 proposes.

## 3. What to decide

### D1. A check refuses a spec only when the condition solver finds a witness · Decided 2026-12-15

Once the checks ask the condition solver, does a check refuse a spec only when the witness search finds a witness, and say "could not tell" in an advisory otherwise, in place of the principle "Fail-closed", under which a proof that the validator cannot complete is an error?

Today `checks.md` says "Fail-closed": a legitimate spec that the validator cannot prove and a dangerous spec that the validator cannot prove draw the same error. The solver project follows the opposite rule, which Dave set on 2026-12-12: "a false alarm is worse than 'not checked'", because a false alarm leaves the author with a valid spec that the author cannot run.

The spec of §2.4, with what the validator and the condition solver do with each line:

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
    delete this                                -- the validator today: V27 refuses, from the condition alone
}                                              -- the condition solver: safe, since the rules keep "rejected implies isDraft"
```

Under D1, a spec for which the condition solver can neither prove the delete safe nor find a witness would compile, with an advisory that names the rule, the gate, and why the condition solver could not tell. When a deployed system runs, the runtime refuses such a delete, as the runtime does today.

**Recommendation:** yes. An error requires a witness, and "could not tell" is an advisory, as A12 and A13 already are. The spelling that silences the advisory is the one that today's errors name, such as `not (this is PublishedListing)`.

**If we do it**
- Pro: the validator refuses no valid spec only because the condition solver cannot prove the spec. The listing spec compiles.
- Pro: every error comes with a sequence of acts the author can follow, which is the strongest explanation Velle can give.
- Pro: one rule decides every check, in place of today's mix of checks that fail closed (V5, V27, V10) and checks that stay silent (V39, V40, V41).
- Con: a spec that the condition solver cannot judge compiles, and the failure is found when the deployed system runs, where the runtime refuses the commit. The author must read the advisory.
- Con: the principle "Fail-closed" is withdrawn, and what Reference §1 says about compiling, which `checks.md` cites for that principle, is restated. A spec that compiles is no longer proven safe at every gate. The design principle "a design in which a wrong state cannot be represented beats one in which it is checked" is not affected, since neither rule makes a wrong state impossible to write.
- Con: an error waits on the witness search, which costs time on large specs. In the solver project, the search added about 20 seconds to each pharmacy spec with every input listed, and nothing to the default reports of the examples.

**If we don't**
- Pro: a spec that compiles is proven, or the author restructured the spec until the spec could be proven.
- Con: the listing spec and specs like the listing spec stay refused. The author must add a guard that the rules make redundant, such as `not (this is PublishedListing)`, only to satisfy the validator. OQ53 lists other refusals of the same kind.
- Con: the witness search only explains an error, and does not decide whether a finding is an error.

#### Proposed changes

- `wiki/Normative/checks.md`: the principle "Fail-closed" is replaced by "An error has a witness", and each check that fails closed today (V2, V5, V9, V10, V23, V24, V25, V27, V28) says what the validator reports when the condition solver cannot tell.
- `wiki/Reference/Reference-01-Principles.md`: what compiling proves is restated.
- A new advisory in `checks.md` for "the validator could not tell", which takes in A12 and A13, or one advisory per check.
- The diagnostics catalogue gains a spec for each new message. The specs of today's refusals that the condition solver proves safe move to compiler tests that assert the spec compiles.

**Decided:** where the validator cannot prove a spec valid, the compile does not fail. The validator gives a notice that does not fail the compile, says that the validator could not check, and names the conditions that the validator could not check, where the validator can name them. `checks.md` changes to allow a spec that cannot be proved (Dave, 2026-12-15). Dave's reasoning: the solver project's rule, that a false alarm is worse than "not checked", was specific to building the condition solver. The rule protected an author who wrote a spec that a human can read as valid, and whom a failure would stop from running the spec only because the proving mechanism is limited. For Velle, the goal is to tell the author as much as possible about whether the spec is valid. Where the validator could not tell, the author can choose to run the spec or to restructure the spec. The principle that replaces "Fail-closed" is therefore not "an error has a witness". D5 decides what counts as an error when the condition solver finds a failing state but no witness, and D6 decides what kind of message a notice is.

### D2. The condition solver answers every question that the checks ask the SMT solver, so that the SMT solver leaves Velle · Decided 2026-12-27

Does the condition solver answer every question that a check asks the SMT solver today, including the questions that no part of the condition solver asks yet (the guard question of V2, V4, V8, V16, and A4, and the question of V38 about a rule's body), so that the SMT solver, JavaSMT, and Z3's native libraries leave the build?

The recommendation waits on the comparison of stage 2 (§4). The comparison asks the SMT solver and the condition solver the same questions over every example spec, every survey spec, and every spec of the diagnostics catalogue. The comparison then lists each question that one of the two settles and the other does not. Two gaps are known before the comparison:

- The tableau does not read several forms that the SMT solver reads. Two survey specs show the forms, and the validator refuses every refinement in both with V39, while the tableau answers "no clash found":
  - `working-docs/examples/survey/79-text-conditions-the-tableau-cannot-read-refused.velle`: `starts with` and `contains`, which the SMT solver reads as operations on text, and `length(code) > 3 and length(code) < 2`. The SMT solver does not read a text's length either. The SMT solver treats both mentions of `length(code)` as the same unknown number, so the two comparisons contradict each other. The tableau keeps both comparisons as facts that the tableau does not reason about, and never compares them.
  - `working-docs/examples/survey/80-number-functions-the-tableau-cannot-read-refused.velle`: `abs`, `max`, and `weeks`, which the SMT solver works out and the tableau does not read.
  The comparison of stage 2 looks for the rest of such forms.
- No part of the condition solver asks the guard question of V2 and V4, which V8, V16, and A4 also ask, or the question of V38 about what a rule's body does to another rule's condition. Each question must be written new, on the condition solver's model of a rule's writes (`ApplyWrite.kt`).

The comparison of stage 2 is in §2.5. Over the questions that the tableau answers one for one, the tableau settles more than Z3, and loses five questions. Two of the five are items 1 and 2 of `condition-solver/notes/z3-parity-choices.md`. The other three are listed in no note: an extension type with ordered constants, a refinement's property read inside a filter, and `is held` on a text. The questions of V10, V26, V29, A12, and V41 are not part of the comparison, because the condition solver answers those checks only through the refusal analysis (D8).

**Recommendation:** yes, for the questions of §2.5. Before the branch `tableau-prover` is merged, teach the tableau the three losses that refuse a valid spec: the delete of a record other than the rule's own, the extension type with ordered constants, and the refinement's property inside a filter. Accept the conditional record field and `is held` on a text as losses, since neither refuses a spec that compiles today, and each draws D1's notice once D1 is built. Z3 leaves the build only after D8 moves the remaining checks.

**If we do it**
- Pro: one engine, which reasons in Velle's own terms, answers every check.
- Pro: Z3's native libraries leave the build. Those libraries are about 130 MB of the compiler's jar before compression, and the whole jar is 58 MB compressed.
- Pro: an answer no longer depends on the SMT solver's step limit or on how a condition is written in Z3's terms.
- Con: the validator stops reasoning about the content of a text until the tableau learns to.
- Con: the guard question and the question of V38 are new code, with no tests yet.

**If we don't**
- Pro: the SMT solver stays, as a second engine for the questions that the condition solver does not settle.
- Con: two engines answer the same kind of question in different terms, and a check may get different answers depending on which engine the check asks.

#### Proposed changes

- `condition-solver/src/main/kotlin/conditionsolver/tableau/BodyQuestions.kt` and `BodyEffects.kt`: the guard question follows a delete of a record other than the rule's own record.
- `condition-solver/src/main/kotlin/conditionsolver/`: the tableau orders the constants of an extension type, and the resolver reads a refinement's property inside a filter that names the refinement.
- Merge the branch `tableau-prover`: the interface `velle.proof.ConditionEngine`, the tableau as the engine whenever `:condition-solver` is on the classpath, and the comparison report.
- `compiler/src/test/kotlin/velle/`: `FrozenFieldTakenShapeTest` expects V5's example; `GuardProofTest` pins the tableau's answer for the conditional record field and names item 2 of `z3-parity-choices.md`; the test of a solver that cannot start uses a spec that still asks Z3.
- `compiler/src/test/resources/diagnostics/`: one spec each for V1, V2, and V18 that the tableau also leaves open, so the catalogue keeps the "cannot prove" wording, and `wiki/Normative/diagnostics.md` regenerated.
- `skills/velle-design/references/language.md`: the V5 message quoted at line 471 becomes the message with an example.

**Decided:** yes (Dave, 2026-12-27). The condition solver is meant to replace the SMT solver, and the condition solver is taught to read every form that the SMT solver reads today. No question that the SMT solver settles is accepted as a loss, so the conditional record field and `is held` on a text are taught as well, where the recommendation accepted them as losses.

### D3. Which of the condition solver's findings become checks

Moved to OQ335 on 2026-12-27.

### D4. The condition solver confirms its examples and its witnesses through the runtime, not through the condition solver's evaluator · Decided 2026-12-27

Once the checks ask the condition solver, does the condition solver confirm each example, and run each witness search, through the runtime, in place of the condition solver's evaluator?

Today, two pieces of code confirm an example before the author sees the example, because an engine can be wrong about what a spec means:

- **For the SMT solver,** the validator confirms through the runtime. When the SMT solver gives an example, `Replay` in `compiler/src/main/kotlin/velle/translation/Replay.kt` puts the example's records into a running system and works out each condition with the runtime's own `eval`. The validator shows the example only when the runtime agrees, so every example the author sees is one that a deployed system would produce.
- **For the condition solver,** the condition solver confirms through the condition solver's evaluator (`condition-solver/src/main/kotlin/conditionsolver/tableau/Evaluator.kt`), which the solver project wrote apart from the runtime and apart from the tableau. The witness search (`tableau/WitnessSearch.kt`) and the check of each refused input (`tableau/RefusalCheck.kt`, `tableau/TransactionRun.kt`) also run acts, rules, and ticks through the condition solver's evaluator, never through the runtime. The condition solver's evaluator follows the tableau's rules for an absent value, which the solver project wrote down, and not the runtime's code.

Once the condition solver is part of the validator, two pieces of code would say what a condition means: the runtime and the condition solver's evaluator. Where the two differ, the condition solver could confirm an example, or a witness, that a deployed system would never produce.

OQ271 asks a broader question: whether the validator confirms examples on every compile at all. D4 asks only which code confirms an example, when an example is confirmed.

**Recommendation:** yes, the runtime. The condition solver's evaluator stays only where the runtime cannot do the job, and the build lists each such place.

**If we do it**
- Pro: one piece of code says what a condition means, so every example the author sees is one that a deployed system would produce.
- Pro: `Evaluator.kt`, `TransactionRun.kt`, and the parts of `WitnessSearch.kt` that run acts leave the compiler, and with them a second copy of Velle's rules of evaluation that would have to follow every change to the runtime.
- Con: the witness search tries thousands of states for one finding (4,396 for one mutated copy of the membership example), and the runtime may be much slower for each state than the condition solver's evaluator. Nobody has measured the time yet.
- Con: the runtime refuses a record with a required field missing, so each example must be complete before the runtime reads the example. `Replay` already fills such fields.

**If we don't**
- Pro: the witness search keeps its speed, as the solver project measured.
- Con: where the condition solver's evaluator and the runtime differ, the author sees a wrong example or a wrong witness, and no check catches the difference.
- Con: every change to how the runtime evaluates must also be made in the condition solver's evaluator.

#### Proposed changes

- `condition-solver/src/main/kotlin/conditionsolver/tableau/`: the check of each example, the check of each refused input, and the witness search run through the runtime, through `Replay` or a part of `Replay` that both share. `Evaluator.kt` is removed, or stays only for the places the build lists.
- A measurement of the witness search's time over the example specs, before and after the change, written into this section.

**Decided:** yes (Dave, 2026-12-27). The runtime confirms the condition solver's examples and witnesses. Dave suspects that the search for a witness should be a switch the author gives the compiler, so that the author decides whether to spend the time on the search; D9 asks how the switch meets D5.

### D5. A failure that the condition solver shows in one state of the books, but finds no witness for, is a notice and not an error · Decided 2026-12-27

When the condition solver finds a state of the books in which a rule breaks a prohibition or a gate, and the witness search finds no witness within the search's limits (12 steps and 10 seconds by default), does the validator report an error, or a notice that shows the state?

A failure that the condition solver proves without any state of the books stays an error under every answer. `shape Odd = Coupon where length(code) > 3 and length(code) < 2` is one: no record can ever meet the condition, so there is nothing to reach.

The question matters because a state of the books can meet every shape and every prohibition and still never occur, because no act and no rule produces the state. The solver project measured both kinds on 2026-12-12 (`working-docs/condition-solver/notes/open-work.md`, "The witness rule is in place"). Of 8 findings that the refusal analysis called errors, 6 had a witness and 2 had none. One of the 2 was a false alarm, in the mutated spec `condition-solver/mutants/membership/mem-open-guard-dropped.velle`. The other was true only because no booking could ever be saved, in `condition-solver/mutants/bookings/bk-dropped-other-not-self.velle`.

**Recommendation:** a notice. The notice shows the state, says that the witness search found no sequence of acts that reaches the state, and names the limit that stopped the search. The recommendation follows D1: the compile does not fail where the validator cannot tell, and the author decides.

**If we do it**
- Pro: no false alarm of the kind in `mem-open-guard-dropped.velle` fails a compile.
- Pro: every error comes with a witness the author can follow from empty books.
- Con: a real failure whose witness is longer than the search's limits compiles, with a notice. Such witnesses exist. For the pharmacy rule `RecordPickup`, the search finds no witness within 14 steps and 60 seconds, because the witness needs 12 or more transactions and forms that the search cannot run yet (the same notes, "Pharmacy witness"). That finding is a request refused at the end of the transaction and not an error, so the case shows the search's limit and not a lost error.

**If we don't**
- Pro: every failure that the condition solver shows in some state of the books is an error, whether or not any sequence of acts reaches the state.
- Con: a spec with a false alarm cannot run, which D1 rules out for a proof that the validator cannot complete.

#### Proposed changes

- `wiki/Normative/checks.md`: each check that reports a failure in a state of the books says that the failure is an error when a witness reaches the state, and a notice otherwise.

**Decided:** yes (Dave, 2026-12-27). A failure that the condition solver shows in a state of the books, with no witness that reaches the state, is a notice and not an error.

### D6. A notice is a third kind of message, beside errors and advisories, that no spelling silences · Decided 2026-12-27

Is a notice a third kind of message, printed apart from the errors and the advisories, which no spelling silences, or is a notice an advisory?

The validator has two kinds of message today. An error is for a statement whose meaning the spec leaves undefined, and an error fails the compile. An advisory is for a statement whose meaning is defined but which the author may not have intended, and an explicit spelling silences the advisory (`compiler/CLAUDE.md`, "Errors and advisories"). A notice fits neither kind. The statement's meaning is defined, and nothing suggests that the author did not intend the statement. Only the validator's proof is missing. A12 and A13 are notices of this kind today, filed as advisories.

A third kind already exists in the compiler, and one check uses the kind. A note (`Diagnostic.note` in `compiler/src/main/kotlin/velle/Model.kt`) is something the compiler could not settle. A note never stops a spec compiling, no spelling silences a note, and `velle validate` prints the notes apart, under "What the compiler could not settle" (`wiki/Normative/checks.md`, the opening paragraph and V41). Only V41 (constraints and the rules beside them) reports notes today, in `compiler/src/main/kotlin/velle/validation/TransactionConsistencyCheck.kt`. So D6 asks whether the notices of D1 and D5 are notes, and whether A12 (constraints and the rules beside them) and A13 (a read of one record) move from the advisories into the notes. The existing name, "note", would serve in place of "not checked", and the tools that read the compiler's output already know the kind.

A notice names what the validator could not check, where the condition solver can say:
- the parts of a condition that the condition solver does not read, such as a `matches` on a text or a call to a registered function;
- the facts that the tableau kept but could not reason about exactly, such as a product of two values;
- the limit that the condition solver reached, such as the tableau's limit on branches or the witness search's limit on steps.

**Recommendation:** a third kind, named "not checked", printed after the errors and the advisories, and not silenced by any spelling. A12 and A13 move into the new kind.

**If we do it**
- Pro: the author sees at once which messages ask for a change to the spec (the advisories) and which only report the validator's limits (the notices).
- Pro: an author who chooses to run the spec does not have to write anything to silence a notice.
- Con: a notice comes back at every compile until the condition solver learns to check the case or the author restructures the spec.
- Con: every tool that reads the compiler's output, such as the skill and `velle try`, must learn the third kind.

**If we don't** (a notice is an advisory)
- Pro: the validator keeps two kinds of message.
- Con: an advisory needs a spelling that silences the advisory, and a notice has none, since nothing in the spec is wrong. The rule of `compiler/CLAUDE.md` for advisories would need an exception.

#### Proposed changes

- `wiki/Normative/checks.md`: a section for the notices, with A12 and A13 moved into the section under new labels.
- `compiler/CLAUDE.md`, "Errors and advisories": the third kind, and what the third kind is for.
- The compiler's output, the skill under `skills/`, and `velle try` print the notices apart from the errors and the advisories.

**Decided:** yes (Dave, 2026-12-27). A notice is a third kind of message. An error halts the compile, an advisory warns the author, and a notice only informs. A12 and A13 move into the notices. The kind the compiler calls a note today is renamed a notice everywhere (Dave, 2026-12-27).

### D7. The new engine is called "the condition solver" · Decided 2026-12-27

What does Velle call the engine from the solver project, in the code, in the wiki, and in messages to an author?

The name matters in three places: the package (`conditionsolver` since 2026-12-27), the pages for compiler engineers under `wiki/Implementation/`, which today describe the SMT solver, and `GLOSSARY.md`, which defines "SMT solver" today. An author never needs the name, because a message names the check, never the engine.

The options:

- **"The condition solver"**, the solver project's name and the package's name today. The name says what the engine reasons about: Velle's conditions. "Solver" suggests that the engine finds values, which only the witness search does. The tableau never picks a value.
- **"The tableau solver"**, after the method of the engine's central part. The name is accurate for the tableau and says nothing about the refusal analysis, the proof of facts from the rules, or the witness search. "Tableau" is a term from logic that `GLOSSARY.md` would have to explain.
- **"The prover"**, the role the engine plays for the validator. The name fits the questions the validator asks. The name says less than the other two about how the engine works, and `ConditionProver` already uses the word for the class that asks the SMT solver, until that class leaves in stage 4.

**Recommendation:** "the condition solver". The package already has the name, and the name describes the engine by what the engine reads rather than by one part's method.

**If we do it**
- Pro: no rename in the code, and the name matches the solver project's README and notes.
- Con: "solver" suggests that the engine finds values.

**If we don't**
- Pro: a name such as "the prover" may describe the engine's job for the validator better.
- Con: a rename of the package and of the README, and a second name in the solver project's notes under `working-docs/condition-solver/`.

#### Proposed changes

- `wiki/Normative/GLOSSARY.md`: an entry for the chosen name, which the pages under `wiki/Implementation/` cite.
- A rename of the package and of `condition-solver/README.md`, only if another name is chosen.

**Decided:** "the prover" (Dave, 2026-12-27). The wiki calls the behaviour as a whole "the prover", and says "the tableau solver" only where a page describes how the prover works inside. A reader learning Velle meets "the prover" first, and meets the tableau solver only when the reader wants the internal workings, or wants to dig into why an error, an advisory, or a notice came back.

### D8. V5, V10, V26, V27, V29, A12, and V41 ask the refusal analysis in place of the SMT solver · Decided 2026-12-27

Do the checks that judge what a rule does to a constraint (V10, V26, V29, A12, V41) and the checks of a `frozen` field and an `undeletable` record (V5, V27) ask the refusal analysis, with the facts that the proof of facts from the rules gives, in place of the questions they ask the SMT solver today?

The SMT solver answers ten kinds of question for the validator (`condition-solver/notes/z3-parity-inventory.md`). The tableau answers three of them one for one, and stage 2 moved those three (§2.5). The other seven have no counterpart in the condition solver. Each is one step inside a check: V10 proves a constraint kept through three proofs about the state in the middle of a transaction, and V41 follows a fixed list of firings that an act's commit sets off. The refusal analysis answers the whole check instead. The analysis follows one tree of everything the transaction sets off, decides whether the transaction can end in a state that the constraint forbids, and asks the proof of facts from the rules for a fact when the constraints alone do not settle the answer. For V5 and V27, the refusal analysis judges a gate only in a state that the rules can produce. The spec of D1, in which a rule sweeps rejected listings while a published listing is `undeletable`, is such a case.

The solver project measured the two sides on 2026-12-19 (`condition-solver/notes/z3-parity-inventory.md`, sections 5 and 10 and "The gate findings against V5 and V27"):

- On Velle's 23 example specs, neither side reports an error.
- On the 18 specs under `condition-solver/examples/`, the validator reports 9 errors in 8 specs. The refusal analysis agrees on the V41 error and on two of the three V10 errors. The refusal analysis says the third V10 error is safe: `condition-solver/examples/meter-allowance-trim.velle`, where the rules keep the meter's peak from going below zero, and the validator's error is a false alarm. The refusal analysis also says the two gate errors of §2.5 are safe.
- The validator's V16 and V18 errors have no counterpart in the refusal analysis, and stay with the tableau's questions of §2.5.

**Recommendation:** yes, one check at a time, each move measured with `./gradlew :condition-solver:compareValidation` before the move merges. V5 and V27 go first, since the gate findings are small and Dave decided on 2026-12-12 that a gate is judged in a state the rules can produce. V41 goes next, then V10, V26, and V29 with their messages. Z3 leaves the build after the last move (stage 4).

**If we do it**
- Pro: Z3, JavaSMT, and Z3's native libraries leave the build. The machines that the compiler cannot run on today (OQ272) stop mattering.
- Pro: one engine answers every check, in Velle's own terms.
- Pro: the listing spec of D1 and the invoice spec compile, and the false alarm of the meter spec goes.
- Pro: the refusal analysis follows every firing that a transaction sets off, where V41 stops after four rules in a row.
- Con: the messages of V10, V26, and V29 are written anew. Today the compiler rewrites the rule to name the records that are the problem (`ProblemOfAFiring.kt`), and the refusal analysis describes the refused inputs as conditions instead (`RefusedCases.kt`). Each changed message needs its spec in the diagnostics catalogue.
- Con: the refusal analysis runs acts and rules through the condition solver's evaluator, not the runtime, until D4 is built.
- Con: the refusal analysis takes longer on a large spec. In the solver project, the pharmacy spec with every input listed took about 20 seconds more.

**If we don't**
- Pro: the checks keep the messages and the proofs they have today.
- Con: Z3 stays in the build as a second engine for seven checks, with its native libraries and its machine limits.
- Con: the listing spec, the invoice spec, and the meter spec stay refused, and an author must add a guard that the rules make redundant.

#### Proposed changes

- `compiler/src/main/kotlin/velle/proof/ConditionEngine.kt`: the engine answers the gate question of V5 and V27 and the constraint question of V10, V26, V29, and V41, and the condition solver answers both through the refusal analysis.
- `compiler/src/main/kotlin/velle/validation/FreezeCheck.kt` and the delete checks of V27: ask the gate question.
- `compiler/src/main/kotlin/velle/validation/TransactionConsistencyCheck.kt` (V41), `NeverObligationCheck.kt` (V10), and `NeverInductionChecks.kt` (V26, V29): ask the constraint question, and word each message from the refused inputs.
- `wiki/Normative/checks.md`: each moved check says what the check asks and when the check reports an error, as D1 and D5 decide.
- Stage 4: Z3, JavaSMT, the native libraries, and the packages `velle.translation` and `velle.solver` are removed.

**Decided:** yes (Dave, 2026-12-27). The seven checks ask the refusal analysis in place of the SMT solver.

### D9. The search for a witness runs by default within a short limit, and the author can ask the compiler to search longer · Decided 2026-12-27

Does the compiler search for a witness on every compile, within a short limit, and let the author ask for a longer search with a switch, or does the search run only when the author gives the switch?

Dave raised the switch while deciding D4 (2026-12-27): the compiler reports a problem with some part of the spec, and an author who wants to know how the problem can happen runs the compiler again and asks the compiler to find an example. The author then decides whether to spend the time on the search.

The switch meets D5. Under D5, a failure that the condition solver shows in a state of the books is an error only when a witness reaches the state, and is a notice otherwise. With no search, no failure of that kind has a witness. So where the search runs decides whether such a failure can ever be an error on a plain compile. The failures in question come from three categories of `wiki/Normative/checks.md`: a rule touches a record that it may not touch (V5, V27), constraints and the rules beside them (V10, V26, V29, V41), and, once OQ335 decides, the new checks proposed there. A failure that needs no state of the books, such as a condition no record can meet (V39, a statement never takes effect), is an error under every option.

The search's default limits are 12 steps and 10 seconds for each finding. A finding with a witness is usually settled quickly, and a finding with no witness takes the whole limit: `mem-open-guard-dropped` and the pharmacy rule `RecordPickup` each took 10 seconds and found none (`condition-solver/notes/witness-measurement.md`). D1 records the solver project's total: the search added nothing to the default reports of the example specs, and about 20 seconds to the pharmacy spec with every input listed.

The options:

- **A. A short search on every compile, and a switch for a longer one.** A found witness makes the failure an error, with the witness in the message. A failure with no witness within the short limit is a notice that shows the state, names the limit, and names the switch that searches longer.
  - Pro: a failure that a short sequence of acts reaches fails the compile with no switch, so an author who never gives a switch still learns of the problem as an error.
  - Pro: the author chooses whether to spend more time, as Dave asked.
  - Con: every compile pays for the short search, which is small on the example specs and longer on a large spec.
- **B. No search unless the author gives the switch.** A plain compile reports every failure of these categories as a notice that shows the state and names the switch. With the switch, the search runs, and a found witness makes the failure an error.
  - Pro: a plain compile is as fast as the tableau alone.
  - Con: on a plain compile, no failure of these categories is ever an error, so a real failure compiles with a notice until the author asks.
- **C. No search unless the author gives the switch, and the failure is an error on a plain compile.** The switch only finds the example that explains the error.
  - Pro: every failure the condition solver shows fails the compile, which is the reading of Dave's words closest to the letter.
  - Con: D5 is reversed: a state that no act can reach, such as the false alarm of `condition-solver/mutants/membership/mem-open-guard-dropped.velle`, fails the compile, and the author cannot run a valid spec.

**Recommendation:** A. A keeps D5 and gives the author the choice Dave described, and a short search costs little on the example specs. The limits of the short search and the name of the switch are chosen in the build and measured over the example specs.

#### Proposed changes

- The compiler runs the witness search within a short limit on every compile, and `velle validate` takes a switch that runs the search with a longer limit.
- Each notice of D5 names the limit that stopped the search and the switch that searches longer.
- `wiki/Normative/checks.md`: the opening section says what the search is, when the search runs, and what the switch does.
- OQ271, whether the validator replays examples through the runtime on every compile, is read beside this decision: the replay of one example is cheap, and the search is what costs time.

**Decided:** option A (Dave, 2026-12-27). The compiler runs a short search for a witness on every compile, and the author can give a switch for a longer search.

## 4. The stages

1. Move the condition solver's code into Velle, with no change to any check. Merged into the compiler on 2026-12-15 as 106d149e, cleaned to the repo's Kotlin rules. Redone on 2026-12-27 as the module `:condition-solver`, with the solver project's history and its work after 2026-12-15. The branch `tableau-prover` removes the copy inside the compiler.
2. Add a checked-in comparison that asks the SMT solver and the condition solver the same questions over every example spec, every survey spec, and every spec of the diagnostics catalogue, and lists each question that one of the two settles and the other does not. The comparison is built on the branch `tableau-prover` (§2.5) and is the evidence for D2.
3. Move each check to the condition solver as D1 to D9 decide.
4. Remove the SMT solver: Z3, JavaSMT, the native libraries, and the packages `velle.translation` and `velle.solver`, once no check asks the SMT solver.

## 5. Work items

- [x] Build stage 1, the move of the condition solver into Velle (merged on 2026-12-15 as 106d149e, and redone on 2026-12-27 as the module `:condition-solver`).
- [x] Build stage 2, the comparison of the SMT solver and the condition solver (the branch `tableau-prover`, 2026-12-27).
- [x] Teach the guard question to follow a delete of a record other than the rule's own record (`NeverProofTest`, "a reference to a deleted record reads as absent afterwards").
- [x] Teach the tableau to order the constants of an extension type (`ComparingConditionsTest`, "V1 - two rules over a Price above 100 and at most 99_99 validate").
- [x] Teach the resolver to read a refinement's property inside a filter that names the refinement (`PathResolutionDisagreementTest`).
- [x] Teach the guard question to read a created record whose field holds a conditional record (`GuardProofTest`, "a guard over a shape several shapes take is refused when the body makes the record for another one").
- [x] Teach the tableau the V18 question of `compiler/src/test/resources/diagnostics/F2-is-held-on-a-value.velle`, which reads `is held` on a text.
- [x] Update the tests and the skill's `language.md` whose messages now carry an example, give the catalogue a spec each for V1, V2, and V18 that the tableau leaves open, and regenerate `wiki/Normative/diagnostics.md`.
- [x] Merge the branch `tableau-prover` as D2 decides.
- [x] Word the V2 message (a rule fires too often, too late, or never) for a guard question the tableau leaves open for a reason other than parts it does not reason about, in the author's terms: today the message prints "the condition solver cannot follow the rule:" and the tableau's own reason, which `compiler/CLAUDE.md` ("Diagnostics") forbids.
- [x] Leave out of the tableau's examples a record that the conditions do not read: the V18 example (acts and their requests) of `compiler/src/test/resources/diagnostics/F2-is-held-on-a-value.velle` shows a Listing that Z3's example leaves out. No change: the Listing holds the Seller, which is why `ApplyClose` does not answer, so the Listing belongs in the example. `ComparingConditionsTest` pins the Listing.
- [ ] Teach the tableau to show an example for the forms where Z3 shows one and the tableau cannot: `length` of a text, a `matches` pattern built from pieces, `not (code is blank)`, `lowercase`, a joined text compared with a joined text, and a product such as `quantity * price > 0` (`prover/notes/z3-parity-inventory.md`, gap 3).
- [x] Remove the private function `chainOf` and its cache in `prover/src/main/kotlin/velle/prover/tableau/Refusals.kt`, which nothing calls.
- [x] Correct the KDoc of `describe` in `tableau/RefusedCases.kt`, which says the function returns null, and stop `CaseDescriber` from keeping the shortest paths between calls, which makes `nameOf` depend on the branch described last.
- [x] Remove the discarded lookup `info0` in `CollectionBounds.find` in `tableau/CollectionFacts.kt`, and the subtraction of zero in `RefusedCases.weaker`.
- [x] Make `crossCheck` in `CrossCheckCommand.kt` report a spec that does not load, as the other report commands do.
- [ ] Clean the module `:prover` to the repo's Kotlin rules, since the cleaned copy inside the compiler is removed, and finish what that cleanup left: the deep blocks that return or reassign outer values in `Refusals.kt`, `WitnessSearch.kt`, `FourierMotzkin.kt`, `RefusalCheck.kt`, `UnrefusedPaths.kt`, and `CollectionFacts.kt`, and the `Pair`, `Triple`, and `Map` values in signatures that are not private in `Branch.kt`, `Closing.kt`, and five other files.
- [ ] Decide whether the prover's report commands are a test tool, since code under `prover/src/main/` reads the specs under `prover/examples/` and `prover/mutants/`.
- [ ] Keep one copy of the solver project's notes: `prover/notes/` and `prover/TODO.md`, merged on 2026-12-27, or the older copy under `working-docs/condition-solver/`.
- [x] Write D2's proposed changes from the comparison.
- [x] Move A12 and A13 into the notices, with a section for the notices in `checks.md` and the third kind in `compiler/CLAUDE.md` (§6, item 1).
- [x] Confirm the prover's witnesses through the runtime (§6, item 2): `condition-solver/src/main/kotlin/conditionsolver/engine/RuntimeWitness.kt`, pinned by `RuntimeWitnessTest`.
- [ ] Confirm through the runtime the example of each notice that the moved checks report, as each check moves (§6, item 2).
- [x] Run a short search for a witness on every compile, and give `velle validate` a switch for a longer search (§6, item 3).
- [x] Make a failure in a state of the books an error with its witness, or a notice that names the limit and the switch (§6, item 4).
- [x] Move V5 and V27 to the prover's gate question, measured with the comparison (§6, item 5).
- [x] Move V41 to the prover's constraint question, measured with the comparison (§6, item 6).
- [x] Move V10, V26, and V29 to the prover's constraint question, with each message worded from the refused inputs, measured with the comparison (§6, item 7).
- [x] Word the errors of V10, V26, and V29 (constraints and the rules beside them) in the author's terms, as a condition over the rule's refinement ("a DormantAccount where balance > 0"), and not in the tableau solver's terms (commit 316c7c2b).
- [ ] Make each question that the prover leaves open a notice in place of an error, as D1 decides: the "cannot prove" messages of V1 (two changes meet at one commit), V2 (a rule fires too often, too late, or never), and V18 (acts and their requests), and every other check that refuses because the prover could not tell. The catalogue specs of those messages move to compiler tests that assert the notice.
- [ ] Rewrite `checks.md`, Reference §1, the glossary, the pages under `wiki/Implementation/`, and `wiki/CLAUDE.md` for the prover (§6, items 8 to 10).
- [x] Confirm the condition in the errors of V10 and V26 (constraints and the rules beside them) through the prover, in place of the SMT solver: `confirmedProblemCondition` in `compiler/src/main/kotlin/velle/validation/ProblemOfAFiring.kt` writes the condition from the constraint and the rule, and asks the SMT solver three questions to confirm the condition. Stage 4 needs the prover to answer them first.
- [x] Number the records of a notice with correct English ordinals: the records of notice N1 read "21th", "22th", and "23th" (`describedInWords` of the example).
- [x] Measure what removing Z3 would lose (`./gradlew :condition-solver:measureWithoutZ3`, §6.4).
- [x] Teach the refusal analysis a constraint that reads a field through another record (V10 and V41, constraints and the rules beside them; §6.4).
- [x] Teach the refusal analysis a delete of records that the constraint reads as a collection (V26, constraints and the rules beside them; §6.4).
- [x] Teach the refusal analysis a rule with several creations, within its limit of branches (V41; §6.4).
- [x] Teach the refusal analysis a new record that may join a collection a many field holds (V41; §6.4).
- [x] Teach the prover the question behind A11 (constraints and the rules beside them: a sentence about a stored record, written over a request), which draws two advisories in survey 73 only with Z3 (§6.4).
- [x] Remove Z3, JavaSMT, the native libraries, and the packages `velle.translation` and `velle.solver` (§6, item 11; §6.4, round 7).
- [x] Rename the module to `:prover` and the package to `velle.prover` (§6, item 12).
- [x] Teach the search for a sequence of requests a rule that names a schedule where a record leaves a state, and a rule that writes a collection, so that the pharmacy with nothing said of a fill's quantity is refused with its steps (§6.4, round 7). Found on 2026-12-27 (round 8): the runtime fires a `when leaving ... on <schedule>` rule for each record that was a member under the clock of the schedule's previous tick and is not a member now (`compiler/src/main/kotlin/velle/TickRunner.kt`, `subjectsOf`). The search keeps one state of the books with no record of each schedule's previous tick, so `TransactionRun.scheduledFirings` refuses the exit form; the search's state must carry the time of each schedule's last tick. `ApplyAllergies` assigns a `many` field from the request (`this.patient.allergies = this.allergies`), which `TransactionRun` does not apply. Built on 2026-12-27 (round 9, commit d6364515): the search carries the moment each schedule last ticked and fires a rule in the exit form for the records that left, and the run writes a field holding many records; the runtime confirms both (`TransactionRunTest`, `RuntimeWitnessTest`). The pharmacy with nothing said of a fill's quantity still compiles with notice N1, now for a reason of length alone: the search runs every pharmacy rule and leaves no branch unknown, and finds no sequence within 12 steps and 60 seconds, since a failing return needs a lot, a prescription, two fills, a verification, and ten days. A search of 18 steps and 30,000 states ran out of the test's memory before an answer. Z3 refused the spec with no sequence to show, which D1 replaced with a notice, so the notice is the decided answer and no error is lost.
- [x] Make the tableau solver's own search for an advisory stop at a count of states and never at a time: `ADVISORY_MILLIS` in `prover/src/main/kotlin/velle/prover/tableau/Refusals.kt` stops the search after 6 seconds, so the answer can depend on the machine.
- [ ] Open an OQ for what `x is R` means when `x` is absent, from `working-docs/condition-solver/TODO.md`, which Dave left undecided on 2026-12-09.

## 6. The build

This section gathers the proposed changes of the decided decisions into the order of the build. Stage 2 and D2's teaching are merged (§5). What follows is stage 3 and stage 4.

### 6.1 The prover's answers

1. The notices (D6). A12 (constraints and the rules beside them: a rule with no request that the compiler cannot decide) and A13 (a read of one record: two rules that may create two records under a limit of one) move from the advisories into the notices. `checks.md` gains a section for the notices, and `compiler/CLAUDE.md`, "Errors and advisories", describes the third kind: an error halts the compile, an advisory warns the author, and a notice only informs.
2. The runtime confirms the prover's examples and witnesses (D4). The check of each example, the check of each refused input, and the witness search run through `Replay` or a part of `Replay`. The tableau solver's own evaluator, `Evaluator.kt`, is removed, or stays only where the build lists. The witness search is measured over the example specs before and after.
   Built on 2026-12-27 for the witnesses. The witness search still proposes its steps with the tableau solver's evaluator, because the search tries up to 20,000 states, and the runtime replays every witness the search finds before the prover shows the witness (`condition-solver/src/main/kotlin/conditionsolver/engine/RuntimeWitness.kt`). Each step seeds the books before the step into a fresh runtime, runs the step through the runtime's public surface, and compares the records the runtime then holds with the records the search said. The final step must be refused by the constraint the finding names, or stopped at the gate of the refinement the finding names. `RuntimeWitnessTest` pins a witness of an act, the scheduled witness of `condition-solver/mutants/membership/mem-flag-offbyone.velle`, the gate witness of `condition-solver/mutants/moderation/mod-sweep-all-listings.velle`, and three witnesses the runtime refuses to confirm. The search itself is unchanged, so its time is the same: 54 milliseconds for the witness of four steps of `mem-flag-offbyone`, and the runtime's replay of that witness adds a few hundred milliseconds. The examples of the notices are confirmed through `Replay` as each check moves.
3. The search for a witness (D9). Every compile runs a short search, and `velle validate` takes a switch that searches longer. The limits and the switch's name are chosen in the build and measured over the example specs.
4. An error has a witness (D1, D5). A failure that the prover shows in a state of the books is an error when a witness reaches the state, with the witness in the message. Otherwise the failure is a notice that shows the state, names the limit that stopped the search, and names the switch.

### 6.2 The checks that move (D8)

Each move is measured with `./gradlew :condition-solver:compareValidation` before the move merges, and each changed message gets its spec in the diagnostics catalogue.

5. V5 and V27 (a rule touches a record that it may not touch) ask the prover's gate question. `FreezeCheck.kt` and the delete checks of V27 change. The listing spec and the invoice spec of D1 compile.
6. V41 (constraints and the rules beside them: a rule that leaves a forbidden record on every firing) asks the prover's constraint question in `TransactionConsistencyCheck.kt`.
7. V10, V26, and V29 (constraints and the rules beside them: a rule with no request that writes, deletes, or creates a forbidden record) ask the constraint question in `NeverObligationCheck.kt` and `NeverInductionChecks.kt`, and each message is worded from the refused inputs. The false alarm of `condition-solver/examples/meter-allowance-trim.velle` goes.

**Measured 2026-12-27, items 3 to 5 (commit d622ffac).** V5 and V27 (a rule touches a record that it may not touch) now ask the prover's gate question. Every compile searches sequences of up to 6 steps and 4,000 sets of records, and `velle validate --search-longer` searches up to 12 steps and 50,000 sets; neither limit is a time, so the answer is the same on every machine. `./gradlew :condition-solver:compareValidation` over 306 specs: three specs change from refused to compiles, `condition-solver/examples/invoice-void-frozen.velle`, `condition-solver/examples/listing-rejected-sweep.velle`, and `working-docs/examples/survey/77-undeletable-sweep-of-rejected-refused.velle`, each a gate that the rules keep. The catalogue's V5 and V27 specs and `mod-sweep-all-listings` stay refused, and each message now lists the steps from an empty system. Validation took 18 seconds with Z3 alone and 11 seconds with the prover. Survey 77 leaves the survey folder when OQ333 settles.

**Measured 2026-12-27, item 6 (commit b1a5f1ad).** V41 (constraints and the rules beside them: a rule that leaves a forbidden record on every firing) asks the prover's constraint question, and asks the compiler's own rows of rules when the prover cannot follow the rule or the constraint. The comparison over 306 specs: the prover settles 20 V41 notices that Z3 left open, among them every notice of `examples/pharmacy/pharmacy.velle`, `examples/peptides/peptides.velle`, and survey 65, so no example or survey spec draws a V41 notice. Both V41 errors stay. One verdict changes: the mutant `condition-solver/mutants/bookings/bk-dropped-other-not-self.velle`, which breaks a constraint, is now refused with a sequence of steps that the runtime confirms. Validation took 18 seconds with Z3 alone and 26 seconds with the prover; the slowest spec, `mem-flag-offbyone`, takes 10 seconds, most of the time in the search for its scheduled firing, which V10 will read.

**Measured 2026-12-27, item 7 (commit 316c7c2b).** V10, V26, and V29 (constraints and the rules beside them: a rule with no request that writes, deletes, or creates a record a `never` forbids) ask the prover first. An error lists the steps from an empty system that lead to the forbidden firing, and names the records in the spec's terms, such as "a DormantAccount where balance > 0", as the check's own wording writes them. A firing that no sequence of up to 6 steps reaches is notice N1, which shows the records and names `--search-longer`. The check keeps its own question when the prover cannot follow the rule or the constraint. The comparison over 306 specs: `condition-solver/examples/meter-allowance-trim.velle`, the false alarm of V10, now compiles, and the V10 and V29 errors that both engines give differ only in wording. Validation took 18 seconds with Z3 alone and 26 seconds with the prover. 2,487 compiler and solver tests pass.

Two errors of Z3 are gone, and the prover is right in both:

- `examples/pharmacy/pharmacy.velle` without its constraint `never (Fill where quantity <= 0)` was refused its nightly return `ReturnUncollected` (V29). The spec now compiles. Each Fill is made by `RecordFill` from a `FillPrescription`, whose own constraint `never (FillPrescription where quantity <= 0 or quantity > prescription.quantity)` keeps the quantity above 0, so no Fill can lower the lot when the nightly return takes the fill back. The constraint on a Fill restates what the request already guarantees. With the request's bound on the quantity removed too, the spec is still refused (`compiler/src/test/kotlin/velle/constraints/NeverProofTest.kt`, the two pharmacy tests).
- The nightly rule `CloseIdle` beside `never (Warehouse where count(Shelf where zone is OpenZone) > 5)` drew a notice that Z3 could not tell. Closing a zone takes the zone's shelves out of the count, so no firing raises the count, and the prover proves the constraint kept; the spec compiles with no notice (`compiler/src/test/kotlin/velle/constraints/FiringTheCompilerCannotDecideTest.kt`, which also pins notice N1 with a spec whose forbidden firing needs more steps than the short search tries).

The test of a solver that cannot start still passes with the V10 catalogue spec, since the wording of V10's records still asks the SMT solver to confirm the condition (the work item above).

### 6.3 The wiki

8. `wiki/Normative/checks.md`: the principle "Fail-closed" is replaced as D1 decides: where the compiler cannot prove a spec valid, the compile does not fail, and a notice says what the compiler could not check. D1 rules out "An error has a witness" as the new principle. The opening section says what the search for a witness is, when the search runs, and what the switch does. Each moved check says what the check asks, when the check reports an error, and when a notice. Each check that fails closed today (V2, V5, V9, V10, V23, V24, V25, V27, V28) says what the compiler reports when the prover cannot tell.
9. `wiki/Reference/Reference-01-Principles.md` restates what compiling proves.
10. The prover's name (D7). `GLOSSARY.md` gains an entry for "the prover", which every page for authors uses, and an entry for "the tableau solver", which only the pages that describe the prover's workings use. The pages under `wiki/Implementation/` that describe the SMT solver are rewritten for the prover. `wiki/CLAUDE.md` gains the rule of D7.

### 6.4 Stage 4

**Measured on 2026-12-27.** `./gradlew :condition-solver:measureWithoutZ3` validates every spec with the prover twice: once with Z3 behind the prover, and once with every question to Z3 answered "could not tell", as if Z3 were gone. The report is `condition-solver/reports/validation-without-z3.md`. Of 306 specs, 296 give the same diagnostics, and 10 differ. Each difference is a question only Z3 settles today:

In each case the prover's refusal analysis declines the question and the check falls back to its own question for Z3; with Z3 answering nothing, the check reports "the question takes more work than the compiler allows itself". The refusal analysis gives these reasons (`./gradlew :condition-solver:run --args="--refusals <spec>"`):

- **A constraint that reads a field through another record.** `V10-nightly-assignment-reads-another-shape.velle` (V10, constraints and the rules beside them: refused with Z3, notice N1 without), where `never (Order where open and customer.suspended)` reads `Customer.suspended` through the order's customer; `condition-solver/examples/permit-quota-boundary.velle` (two V41 notices), which reads `Permit.suspended` through `permit`; and survey 73, `73-after-handling-count-over-tool-workaround.velle` (one V41 notice), which reads `Loan.returnedOn` through the tool's loans.
- **A delete of records that the constraint reads as a collection.** `V26-nightly-delete-forbidden.velle` (V26, constraints and the rules beside them: refused with Z3, notice N1 without), where the rule deletes payments and the constraint reads `exists Payment for this`.
- **Several creations, and a tree of more than 300 branches.** `condition-solver/mutants/membership/mem-open-flag-created-twice.velle` (one V41 notice), and survey 43, `43-advisory-names-oq-tag-accepted.velle` (one V41 notice).
- **A new record that may join a collection a many field holds.** Survey 03, `03-assigned-field-workaround.velle` (one V41 notice).
- **The records named in the spec's terms.** `V10-nightly-assignment-forbidden.velle` stays refused, but the message says "a record the rule applies to" in place of "a DormantAccount where balance > 0", because Z3 confirms that condition (`confirmedProblemCondition` in `ProblemOfAFiring.kt`).
- **A11** (constraints and the rules beside them: a sentence about a stored record, written over a request). Two advisories of survey 73 (`73-after-handling-on-request-accepted.velle` and `73-after-handling-refusal-turns-nothing-away-accepted.velle`) come only from Z3.

The measurement covers the diagnostics only. The diagrams of `StateFlowGen.kt` ask `canAllHold`, which the prover already answers. Z3 leaves when each of the ten reaches zero.

**Measured again on 2026-12-27, after round 5.** Of 306 specs, 300 give the same diagnostics and 6 differ, and no spec changes verdict. What changed, each pinned in `condition-solver/src/test/kotlin/conditionsolver/engine/ConstraintVerdictTest.kt`:

- The constraint question follows a write of a field that the constraint reads on another record, through a link or inside a collection, by splitting each read on whether the read record is the written record. The V10 spec that reads `customer.suspended` is refused with the steps that lead to the firing; the permit spec and survey 73's count of open loans are settled.
- The constraint question follows a delete of a record that the constraint reads as a collection, by reading each collection without the deleted record. `V26-nightly-delete-forbidden.velle` had no request that ships an order, so no sequence of requests reached the forbidden delete, and under D5 the prover reported a notice. The spec gained a `Ship` request, and the error now lists the five steps that lead to the delete.
- The tree follows a rule that fires on commit when a record leaves its condition, which settles survey 43. The reason the earlier measurement gave for survey 43 was wrong: the tree refused every rule that fires on leaving.

What still differs:

- **Several creations.** In `mem-open-flag-created-twice.velle`, `OpenDelinquencyEpisode` creates two open flags, and the tree passes 300 branches on the path where the rule fires once. A budget of 5000 branches ran for minutes without an answer, so the cost is the question's shape, not the budget.
- **A new record that may join a collection a many field holds**, survey 03. Creating an `Outcome` changes the derived `Entry.label` through a `latest` of the entry's outcomes, which changes which entry a submission's derived `parent` selects. V41 needs only one firing that keeps the constraint to stay silent, so a confirmed run of one such firing would settle the question.
- **The records named in the spec's terms**, the two V10 catalogue specs: `confirmedProblemCondition` still asks Z3.
- **A11**, the two advisories of survey 73.

**Measured again on 2026-12-27, after the first part of round 6.** Of 306 specs, 304 give the same diagnostics and 2 differ: `mem-open-flag-created-twice.velle` and survey 03. The two questions taught, each pinned with Z3 answering nothing:

- **The records named in the spec's terms.** When a rule's body only assigns fields of its own record, from values that no other statement of the body assigns, the replacement of each assigned field by its value is exact: a firing leaves a record forbidden exactly when the written condition held before the firing. The three things Z3 confirmed then reduce to one question about a record before the firing, which halves of the condition can hold, and the prover answers that question. A constraint that reads an assigned field any other way, through a derived property or a collection, still goes to the old question. `ProblemOfAFiringInWordsTest`, "the prover names the records without Z3 when the rule assigns only fields of its own record", covers all seven assigning specs of that test.
- **A11.** The same exact replacement, over the paths a rule's body assigns through its request, writes the sentence read at the close as a sentence read on arrival: `Withdraw where account.balance < 0` becomes `Withdraw where (account.balance - amount) < 0`. Whether the rule can fire and keep the sentence is then a question about one request, which the prover answers. `SentenceAboutTheBooksAfterARequestTest`, "the prover gives the advisory without Z3, for the withdrawal and for the prescription".

A scan of every spec of the corpus under a machine that cannot start Z3 found only the two specs above asking Z3.

**Measured again on 2026-12-27, at the end of round 6.** Of 306 specs, all 306 give the same diagnostics with Z3 behind the prover and with Z3 answering nothing. Removing Z3 now loses no diagnostic of the corpus. What changed, each pinned in `ConstraintVerdictTest`:

- **Several creations.** The refusal analysis declined a body that creates more than one record the constraint reads. The question now reads the state after the body through one pass for each created record, as the tree already reads the state of a path, with the pass for the record the question is about first. In `mem-open-flag-created-twice.velle` the tree proves that every firing of `OpenDelinquencyEpisode` leaves two open flags. The short search finds no sequence of requests within its 4000 states, because the firing needs a plan, a sign-up, and a monthly charge among many other requests, so V41 (constraints and the rules beside them) reports the notice that names `--search-longer`, as D5 and D9 decide. Z3 had said nothing of this mutant, which breaks the limit on every firing, so the notice is a gain and not a loss. The reason that round 5 gave, a tree of more than 300 branches, was the route through the tree that round 5 tried; the refusal analysis itself declined the body.
- **A rule the tree cannot follow, set off inside a request.** When the refusal analysis cannot tell, and the rule fires only on a request's commit, the witness search looks for one firing that keeps every constraint, and the runtime must accept the final step. V41 asks whether every firing is refused, so one such firing answers the question. Survey 03 is settled this way.

Two costs came with these answers. Validating the corpus takes 55 seconds with the prover alone, against 19 before, and the mutant takes 36 of those seconds, spent in the search that finds no sequence. The same search needs more than 512 MB of memory on that mutant, so the solver's tests run with 1 GB; the `generate` task of each example runs with 512 MB, and no example spec meets the search on that scale. Each compile of a spec with a suspected failure that no short sequence reaches pays the same cost, since the short search is the one D9 runs on every compile.

The test of a solver that cannot start uses a spec of its own whose V10 error (constraints and the rules beside them) is worded through Z3: the rule's body also creates a record, which the prover's wording does not read. The test leaves with Z3 in stage 4.

**Z3 removed on 2026-12-27, round 7.** Velle no longer carries Z3, JavaSMT, or the native libraries, and every question the validator asks goes to the prover. Before the removal, every remaining caller of Z3 was run with Z3 answering nothing over the compiler's and the prover's tests, which found four tests that lost an answer, and each was taught or shown to lose nothing:

- **A nightly return of a fill that waited at the counter** (V29, constraints and the rules beside them: a rule with no request that creates a record a `never` forbids). The prover could not follow a sum over a filtered collection, and the search for a sequence of requests could not read the date the fill captured when it entered `ReadyForPickup`. The search now gives each record the values it captures when it enters a refinement (`condition-solver/src/main/kotlin/conditionsolver/tableau/CapturedValues.kt`), the runtime seeds those values when it replays the sequence (`Runtime.seedCapture`), and the error now lists the six steps that lead to the forbidden firing (`NeverProofTest`, "a return of a fill that waited at the counter is refused, and the steps name the fill, the lot, and the verification").
- **A rule that fires after commit** (V29). The test's `Review` was a transient act, so the review was gone before the rule ran, and V17 already refused the spec; no sequence of requests reaches such a firing. The test now keeps the review, and the prover finds the steps, since the runtime's replay now reads a refusal that an after-commit rule meets (`ValidatorTest`, "V29 - an after-commit firing has no caller either").
- **A nightly rule that writes on one shape of a union that a `never` reads** (V10). The prover read no constraint over a union. A `never` over a union is now read as one `never` for each shape of the union (`ConstraintsPerOperand.kt`), and the error is the same (`UnionStressTest`).
- **The pharmacy with nothing said of a fill's quantity** (V29). Z3 refused the nightly return with no sequence of requests to show. The prover cannot follow the sum, and the search for a sequence cannot run the pharmacy's other rules: `NoticeExpiry` names the schedule `Daily` where a record leaves a state, and `ApplyAllergies` writes a collection. The spec now compiles with notice N1, which D1 decides for a failure with no witness (`NeverProofTest`, "the pharmacy with nothing said of a fill's quantity compiles with a notice"). Teaching the search those two forms is a work item below.

Two callers that no spec of the corpus reached were given a spec each and taught:

- **The V10 wording when the rule also creates a record.** The records are now named as a condition ("a DormantAccount where balance > 0") when the created record is of a shape the constraint does not read (`ComparingConditionsTest`, "V10 - a nightly close that also writes a note is told which accounts the constraint forbids it for, and the steps"). This is the spec of the old test of a solver that cannot start, which left with Z3.
- **The V10 wording when the constraint reads the assigned field through a derived property.** The derived property is read through its definition, so the message names "a DormantAccount where balance > 0" (`ProblemOfAFiringInWordsTest`, "a constraint that reads the assigned field through a derived property is told the condition the property stands for"). Z3 named only the field the rule's condition says nothing about here, since the property itself meets no dormant account before the firing.

The rest of the Z3 paths are gone without a loss. When the prover leaves a question of V10, V26, or V29 open, the spec compiles with notice N1, which says that the compiler "does not follow everything that the rule and the constraint read and write"; with Z3 answering nothing, that question already ended in N1 for every spec of the corpus. V41 (a rule that leaves a forbidden record on every firing) reports a notice where the prover cannot follow the rule and an act's commit can set the rule off, which is what its rows of rules gave with Z3 answering nothing. The rule that puts a record right inside the same transaction is still honoured, because the runtime replays each sequence the prover finds with every rule of the transaction, and refuses to confirm a sequence that ends kept.

What was removed: JavaSMT, Z3, the native files and the task that packed them; the packages `velle.translation` and `velle.solver`, whose surviving types (the conditions and answers, the examples, the replay, `ConditionProver`) moved to `velle.proof`; `Z3ConditionEngine` and the fallback to it; the handling of a solver that cannot start, in `velle validate`, `velle try`, and `generate`; the tests that exercised Z3 alone; the comparison of Z3 with the prover and `measureWithoutZ3`, replaced by `./gradlew :condition-solver:validateCorpus`, which validates every spec with the prover and writes `condition-solver/reports/corpus-validation.md`; the glossary entries for the SMT solver and its terms; and the two pages under `wiki/Implementation/`, with their links.

The module boundary: `:compiler` depends on `:condition-solver` at run time only, through `runtimeOnly`, and finds the prover through ServiceLoader. No code of the compiler names a class of the prover, every project that runs the compiler carries the prover, and the root build no longer adds the prover to each example's `generate`. The validator stops with an error that names the missing module when no prover is on the classpath.

**The cost of the short search, measured on 2026-12-27.** `./gradlew :condition-solver:validateCorpus` over the 306 specs, with the short search's limit of states changed and every diagnostic compared:

| Short search | Time for the corpus | `mem-open-flag-created-twice.velle` | `mem-flag-offbyone.velle` | Diagnostics changed |
|---|---|---|---|---|
| 6 steps, 4,000 states | 59 s | 36.5 s | 10.6 s | none (the measure) |
| 6 steps, 2,000 states | 50 s | 33.3 s | 4.6 s | none |
| 6 steps, 1,000 states | 45 s | 30.7 s | 2.6 s | none |
| 6 steps, 500 states | 43 s | 28.5 s | 1.5 s | none |
| 5 steps, 1,000 states | 45 s | 30.6 s | 2.6 s | only the limit the notice names |

Times vary by several seconds from one run to the next on the same machine: the report committed with the change (`condition-solver/reports/corpus-validation.md`, commit c0213d30) took 54 seconds at 1,000 states. The longest sequence the corpus finds has five steps, and no witness needs more than 500 states. The short search now keeps 1,000 states and stays at 6 steps. That limit loses no witness of the corpus, and the limit is twice the smallest one measured, which leaves room for a spec outside the corpus. The prover's tests now run in Gradle's default of 512 MB. Most of the time on `mem-open-flag-created-twice.velle`, about 29 seconds, is not the search: the time barely moves with the limit, nor with the 6-second limit of the tableau solver's own search for an advisory. The time is spent in the question about a body with several creations, which round 6 taught.

Item 8 rewrites the wiki for the prover. Until then, `wiki/Normative/checks.md` still describes Z3's translation in V9 (which forms the translation reads), the V10 text says the compiler confirms a condition through three questions, the glossary entry "fail-closed" says a spec the prover cannot decide is rejected, and `wiki/Implementation/` holds no page.


11. Z3, JavaSMT, the native libraries, and the packages `velle.translation` and `velle.solver` are removed, once no check asks the SMT solver. The glossary entries for the SMT solver and its terms go with them.
12. The module `:condition-solver` becomes `:prover`, the package `conditionsolver` becomes `velle.prover`, and the classes, the README, the notes, and every path that cites the module follow (B1).

### B1. Is the module renamed from "condition solver" to "prover"? · Decided 2026-12-27

D7 names the behaviour "the prover" in the wiki. The code still says "condition solver": the module `:condition-solver`, the package `conditionsolver`, and the class `TableauConditionEngine`. The compiler's own class `velle.translation.ConditionProver`, which asks the SMT solver today, leaves in stage 4. Does the build rename the module to `:prover` and the package to `velle.prover`, with the tableau solver as a part inside the package, or does the code keep the name "condition solver"?

**Recommendation:** rename after stage 4, when `ConditionProver` is gone and no second "prover" stands in the code. A reader of the code then meets the same name the wiki uses.

**If we rename**
- Pro: the code and the wiki use one name.
- Con: a rename of every file in the module, its tests, its notes, and every path that cites the module.

**If we don't**
- Pro: no rename.
- Con: a reader who follows the wiki's "the prover" into the code finds a module with another name.

**Decided:** yes (Dave, 2026-12-27). The code uses "prover", because "condition" is overused and "prover" is more specific and distinct. The module becomes `:prover` and the package `velle.prover`, after stage 4 removes `ConditionProver`.

### B2. Does D1 reach the coarse checks, which refuse a pattern by its form?

D1 decided that where the compiler cannot prove a spec valid, the compile does not fail and a notice says what the compiler could not check. The build turns into notices the questions that the prover leaves open, such as the "cannot prove" messages of V1 (two changes meet at one commit), V2 (a rule fires too often, too late, or never), and V18 (acts and their requests). D1's proposed changes also list checks that fail closed by the form of the spec, with no question to the prover: V23, V24, V25, and V28 (deleting a record), which `checks.md` marks *coarse*. Those checks refuse a pattern that a finer analysis might accept, such as a delete inside a `for each` block. Does D1 turn the refusals of the coarse checks into notices too, or only the questions the prover leaves open?

**Recommendation:** only the questions the prover leaves open. A coarse check refuses a form whose meaning the compiler does not define, which the design principle "the compiler errors when a statement's meaning is undefined" keeps an error. Each coarse check is widened later, one form at a time, as `checks.md` says calibration does.

**If D1 reaches the coarse checks**
- Pro: every refusal that a finer analysis might lift stops failing the compile.
- Con: a spec whose meaning is undefined, such as a delete and a write of one record at one commit, compiles, and the runtime meets the case.

**If D1 stays with the prover's questions**
- Pro: a refusal of a form keeps telling the author to restructure, as today.
- Con: a legitimate spec that a coarse check refuses still cannot run until the check is refined.
