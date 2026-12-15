# OQ333 — Where the condition solver gives Velle better validation than the checks that ask the SMT solver

**Status:** opened 2026-12-15, when Dave asked for the condition solver to replace the SMT solver. Needs Dave's decision: D1 is decided, and D3, D4, D5, D6, and D7 await him. D2 also awaits him, and its recommendation rests on the comparison of stage 2 (§4). Stage 1, which moved the condition solver's code into the compiler and changed no check, was merged on 2026-12-15.

**In plain terms:** when Velle compiles a spec, Velle checks the spec by asking a general-purpose logic engine whether certain situations can happen. Dave built a second engine that reasons about Velle's own concepts directly and proves more. This OQ decides, check by check, which of Velle's checks the new engine takes over, which new checks the new engine brings, and what Velle tells the author when the new engine cannot decide.

**See:** `wiki/Normative/checks.md`, the opening principles ("Fail-closed") and V9, which every check that compares conditions asks; `compiler/src/main/kotlin/velle/translation/ConditionProver.kt`, the one class through which every check asks the SMT solver; `compiler/src/main/kotlin/velle/conditionsolver/README.md`, the design of the condition solver; OQ271 (whether the validator replays the SMT solver's examples through the runtime on every compile), OQ53 (legitimate specs a check refuses), OQ54 (V9 and V18), OQ328 (conditions that read `count`, `sum`, or `length`), OQ81, OQ278, OQ283, OQ296, OQ299, and OQ325, each about what the checks that ask the SMT solver prove or fail to prove today.

---

## 1. Words used in this file

Each of these words means exactly one thing in this file.

- **The validator** is everything Velle checks when Velle compiles a spec: every numbered check (V1, V2, ...) and every advisory (A1, A2, ...) in `wiki/Normative/checks.md`. Some checks ask the SMT solver a question. The other checks read the spec directly and ask no engine.
- **A check** is one numbered entry of `checks.md`, such as V27.
- **The SMT solver** is Z3, the general-purpose logic engine that the validator uses today. Z3 is a library written in C, which the compiler reaches through the Java library JavaSMT. The code that writes a Velle condition in Z3's terms is in `compiler/src/main/kotlin/velle/translation/`, and the code that starts Z3 is in `compiler/src/main/kotlin/velle/solver/`. Every question goes through the class `ConditionProver`.
- **The condition solver** is the engine Dave built in the separate repository `velle-condition-solver` from 2026-12-09, and which stage 1 moved into the compiler on 2026-12-15 as the package `velle.conditionsolver`. The name is a working name until D7 is decided. The condition solver has these parts, each named in this file by the name below:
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

The condition solver is about 25,400 lines of Kotlin. The solver project built the condition solver against Velle's parser and `Model`, and on purpose without any of the validator's code. Besides the parts named in §1, the condition solver has a layer that resolves each condition once, so that `exists Payment for this`, `count(payments) > 0`, and `payments is not empty` become the same object.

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

`working-docs/examples/survey/77-undeletable-sweep-of-rejected-refused.velle` (on the branch `oq333`) is a valid spec. A rule deletes every rejected listing, and a published listing is `undeletable`. Read alone, the sweep's condition allows a listing that is both rejected and published. The rules never produce such a listing, because only a draft can be rejected and a rejected listing cannot be published.

The validator refuses the spec today, with V27: "rule 'SweepRejected' deletes a 'Listing' ('delete this'), but a member of 'PublishedListing' is undeletable, and it can delete a member of 'PublishedListing', for example when the rule fires for a Listing with rejected true and isDraft false." The condition solver proves the fact "a rejected listing is a draft" from the rules, and then proves the sweep safe.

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

### D2. The condition solver answers every question that the checks ask the SMT solver, so that the SMT solver leaves Velle

Does the condition solver answer every question that a check asks the SMT solver today, including the questions that no part of the condition solver asks yet (the guard question of V2, V4, V8, V16, and A4, and the question of V38 about a rule's body), so that the SMT solver, JavaSMT, and Z3's native libraries leave the build?

The recommendation waits on the comparison of stage 2 (§4). The comparison asks the SMT solver and the condition solver the same questions over every example spec, every survey spec, and every spec of the diagnostics catalogue. The comparison then lists each question that one of the two settles and the other does not. Two gaps are known before the comparison:

- The tableau does not read several forms that the SMT solver reads. Two survey specs on the branch `oq333` show the forms, and the validator refuses every refinement in both with V39, while the tableau answers "no clash found":
  - `working-docs/examples/survey/79-text-conditions-the-tableau-cannot-read-refused.velle`: `starts with` and `contains`, which the SMT solver reads as operations on text, and `length(code) > 3 and length(code) < 2`. The SMT solver does not read a text's length either. The SMT solver treats both mentions of `length(code)` as the same unknown number, so the two comparisons contradict each other. The tableau keeps both comparisons as facts that the tableau does not reason about, and never compares them.
  - `working-docs/examples/survey/80-number-functions-the-tableau-cannot-read-refused.velle`: `abs`, `max`, and `weeks`, which the SMT solver works out and the tableau does not read.
  The comparison of stage 2 looks for the rest of such forms.
- No part of the condition solver asks the guard question of V2 and V4, which V8, V16, and A4 also ask, or the question of V38 about what a rule's body does to another rule's condition. Each question must be written new, on the condition solver's model of a rule's writes (`ApplyWrite.kt`).

**Recommendation, pending the comparison:** yes. Each question that the SMT solver settles and the condition solver does not is either taught to the condition solver before the SMT solver leaves, or listed here as a loss that Dave accepts.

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

- Written after the comparison of stage 2.

### D3. Which of the condition solver's findings become checks

Which of the findings that the condition solver makes and no check makes become checks, and is each one an error or an advisory?

The recommendation for each finding follows the split in `compiler/CLAUDE.md`: an error when the spec leaves a statement's meaning undefined, and an advisory when the meaning is defined and the author may not have intended the meaning.

| Finding | Recommendation | Why |
|---|---|---|
| A required field filled by a selection that may be empty | An error when a witness exists (D5) | The firing fails, so the rule's statement never takes effect for that record. |
| What a constraint allows ("at most one `StandingBooking` at a time") | An advisory | The constraint has a defined meaning, which the author may not have intended. |
| A rule that can create a second record for the same member | An advisory, beside A13 | The author may want one record each time. |
| The refused inputs as conditions | Part of the message of each error and advisory, not a check | The list explains a finding and adds no finding. |
| The refinement map | Not a check. A matter for `velle describe` and the diagrams, to be opened as its own OQ | The map describes the spec and finds nothing wrong. |

**If we do it**
- Pro: the validator reports failures that no check finds today. `working-docs/examples/survey/78-required-field-empty-selection-accepted.velle` (on the branch `oq333`) is the membership example with one trigger narrowed, so that a rule fills the required reference `flag` from an empty selection. The validator compiles the spec today with no message, and the condition solver reports the empty selection.
- Con: each new check is a new message, with a spec in the diagnostics catalogue and a section in `checks.md`.

**If we don't**
- Pro: the checks stay as they are, and the move changes only the engine that the checks ask.
- Con: what the condition solver finds and no check finds stays unreported, and the solver project's work on those findings is lost.

#### Proposed changes

- Written once D1 and D3 are decided.

### D4. The condition solver confirms its examples and its witnesses through the runtime, not through the condition solver's evaluator

Once the checks ask the condition solver, does the condition solver confirm each example, and run each witness search, through the runtime, in place of the condition solver's evaluator?

Today, two pieces of code confirm an example before the author sees the example, because an engine can be wrong about what a spec means:

- **For the SMT solver,** the validator confirms through the runtime. When the SMT solver gives an example, `Replay` in `compiler/src/main/kotlin/velle/translation/Replay.kt` puts the example's records into a running system and works out each condition with the runtime's own `eval`. The validator shows the example only when the runtime agrees, so every example the author sees is one that a deployed system would produce.
- **For the condition solver,** the condition solver confirms through the condition solver's evaluator (`compiler/src/main/kotlin/velle/conditionsolver/tableau/Evaluator.kt`), which the solver project wrote apart from the runtime and apart from the tableau. The witness search (`tableau/WitnessSearch.kt`) and the check of each refused input (`tableau/RefusalCheck.kt`, `tableau/TransactionRun.kt`) also run acts, rules, and ticks through the condition solver's evaluator, never through the runtime. The condition solver's evaluator follows the tableau's rules for an absent value, which the solver project wrote down, and not the runtime's code.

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

- `compiler/src/main/kotlin/velle/conditionsolver/tableau/`: the check of each example, the check of each refused input, and the witness search run through the runtime, through `Replay` or a part of `Replay` that both share. `Evaluator.kt` is removed, or stays only for the places the build lists.
- A measurement of the witness search's time over the example specs, before and after the change, written into this section.

### D5. A failure that the condition solver shows in one state of the books, but finds no witness for, is a notice and not an error

When the condition solver finds a state of the books in which a rule breaks a prohibition or a gate, and the witness search finds no witness within the search's limits (12 steps and 10 seconds by default), does the validator report an error, or a notice that shows the state?

A failure that the condition solver proves without any state of the books stays an error under every answer. `shape Odd = Coupon where length(code) > 3 and length(code) < 2` is one: no record can ever meet the condition, so there is nothing to reach.

The question matters because a state of the books can meet every shape and every prohibition and still never occur, because no act and no rule produces the state. The solver project measured both kinds on 2026-12-12 (`working-docs/condition-solver/notes/open-work.md`, "The witness rule is in place"). Of 8 findings that the refusal analysis called errors, 6 had a witness and 2 had none. One of the 2 was a false alarm, in the mutated spec `compiler/src/test/resources/conditionsolver/mutants/membership/mem-open-guard-dropped.velle`. The other was true only because no booking could ever be saved, in `compiler/src/test/resources/conditionsolver/mutants/bookings/bk-dropped-other-not-self.velle`.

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

### D6. A notice is a third kind of message, beside errors and advisories, that no spelling silences

Is a notice a third kind of message, printed apart from the errors and the advisories, which no spelling silences, or is a notice an advisory?

The validator has two kinds of message today. An error is for a statement whose meaning the spec leaves undefined, and an error fails the compile. An advisory is for a statement whose meaning is defined but which the author may not have intended, and an explicit spelling silences the advisory (`compiler/CLAUDE.md`, "Errors and advisories"). A notice fits neither kind. The statement's meaning is defined, and nothing suggests that the author did not intend the statement. Only the validator's proof is missing. A12 and A13 are notices of this kind today, filed as advisories.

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

### D7. The new engine is called "the condition solver"

What does Velle call the engine from the solver project, in the code, in the wiki, and in messages to an author?

The name matters in three places: the package (`velle.conditionsolver` since stage 1), the pages for compiler engineers under `wiki/Implementation/`, which today describe the SMT solver, and `GLOSSARY.md`, which defines "SMT solver" today. An author never needs the name, because a message names the check, never the engine.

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
- A rename of the package and of `compiler/src/main/kotlin/velle/conditionsolver/README.md`, only if another name is chosen.

## 4. The stages

1. Move the condition solver's code into the compiler, under `velle.conditionsolver`, cleaned to the repo's Kotlin rules, with no change to any check. Merged on 2026-12-15 as 106d149e.
2. Add a checked-in comparison that asks the SMT solver and the condition solver the same questions over every example spec, every survey spec, and every spec of the diagnostics catalogue, and lists each question that one of the two settles and the other does not. The comparison is the evidence for D2.
3. Move each check to the condition solver as D1 to D7 decide.
4. Remove the SMT solver: Z3, JavaSMT, the native libraries, and the packages `velle.translation` and `velle.solver`, once no check asks the SMT solver.

## 5. Work items

- [x] Build stage 1, the move of the condition solver into the compiler (merged on 2026-12-15 as 106d149e).
- [ ] Build stage 2, the comparison of the SMT solver and the condition solver.
- [ ] Remove the private function `chainOf` and its cache in `compiler/src/main/kotlin/velle/conditionsolver/tableau/Refusals.kt`, which nothing calls.
- [ ] Correct the KDoc of `describe` in `tableau/RefusedCases.kt`, which says the function returns null, and stop `CaseDescriber` from keeping the shortest paths between calls, which makes `nameOf` depend on the branch described last.
- [ ] Remove the discarded lookup `info0` in `CollectionBounds.find` in `tableau/CollectionFacts.kt`, and the subtraction of zero in `RefusedCases.weaker`.
- [ ] Make `crossCheck` in `CrossCheckCommand.kt` report a spec that does not load, as the other report commands do.
- [ ] Finish the cleanup to the Kotlin rules that stage 1 left: the deep blocks that return or reassign outer values in `Refusals.kt`, `WitnessSearch.kt`, `FourierMotzkin.kt`, `RefusalCheck.kt`, `UnrefusedPaths.kt`, and `CollectionFacts.kt`, and the `Pair`, `Triple`, and `Map` values in signatures that are not private in `Branch.kt`, `Closing.kt`, and five other files.
- [ ] Move the specs that the condition solver's report commands read out of `compiler/src/test/resources/conditionsolver/`, since code under `main` reads them there, or decide that the report commands are a test tool.
- [ ] Write D2's proposed changes from the comparison.
- [ ] Open an OQ for what `x is R` means when `x` is absent, from `working-docs/condition-solver/TODO.md`, which Dave left undecided on 2026-12-09.
- [ ] Open an OQ for the refinement map as part of `velle describe` or the diagrams, if D3 agrees.
