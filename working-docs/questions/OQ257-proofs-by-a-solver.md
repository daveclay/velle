# OQ257 — Does the validator hand its proofs to an SMT solver in place of the comparisons and recognizers written by hand?

**Status:** opened 2026-11-29 from a conversation with Dave. Needs Dave's decision: D1, D2, D3, and D4 await him. Nothing is built.

**In plain terms:** the compiler proves things about a spec, such as "these two rules never fire for the same order". Today every such proof is code we wrote ourselves, and each one recognizes only the spellings we thought of. Programs that do this reasoning have existed for nearly twenty years and are used far more widely than Velle will be. This proposes that Velle hands them the reasoning and keeps only the part that is Velle's own.

**See:** `checks.md` V1, V2, V9, V10, V12, V18, V25, V26, V29 (the checks named below) · `working-docs/QUESTIONS.md` OQ53 (legitimate specs the checks refuse), OQ54 (the engine that proves every case is covered, not built), OQ16 (its work item to study prior art), OQ177, OQ255, OQ256 (each a recognizer that misread a spec) · `compiler/build.gradle.kts` (the compiler depends on nothing but Kotlin today)

---

## 1. The premise, in Dave's words

Dave, 2026-11-29: the goal is "to rely on those tools for what they can provide without having to reinvent the wheel (and thus avoiding mistakes). I assume there are always bugs in hand-written solutions, and we may not be aware of them; leaning on a tool means we can rely on those tools having solved most of those bugs." And: "Whether we use a tool or not doesn't change the fact that all code in velle's validator/compiler could and likely do have bugs."

The proposal follows from both sentences. It divides the validator's proof work into three parts:

- **The reasoning**, which a tool takes over: deciding whether a condition can be true, whether two conditions can be true together, whether one follows from another. D1 and D3.
- **The translation**, which stays ours: the code that turns a Velle condition or rule into the formula the tool reads, and the tool's answer back into a message in the author's words. A tool vouches for none of this.
- **A check on the translation**, which is new: a test that compares what the validator proved against what the runtime does. D4.

## 2. The words used here

- **SMT solver.** A program that is given a condition over numbers, true-or-false values, and named things, and answers one of three ways: it can be true, with example values that make it true; it can never be true; or it could not tell. SMT stands for "satisfiability modulo theories". Z3, from Microsoft Research, and cvc5, from Stanford and Iowa, are the two most used.
- **Translation.** Velle's own code that writes a Velle condition as a formula for the solver.
- **Invariant prover.** A tool with a language of its own in which a system is described as a state and the steps that change it. It proves that a stated property holds after every step when it held before. Dafny with Boogie, Why3, Ivy, and Event-B with Rodin are four. Each one hands its formulas to an SMT solver underneath.
- **Recognizer.** A function in the validator that looks for one way of writing something, such as a run-once guard written `not exists W for this`, and treats every other spelling as not being that thing.

The checks are named by their numbers in `checks.md`: V1 (two rules that assign one field never fire together), V2 (a guarded rule's body makes its own trigger false), V4 (a rule that fires after commit and on a schedule has a guard), V9 (whether two refinements overlap, and whether a set of them covers a shape), V10 (what each `never` owes), V12 (a read of one record finds at most one), V16 (rules that fire each other come to rest), V18 (every transient act gets an answer), V24 (a delete strands no reference), V25 (a delete re-arms no guard), V26 (a delete keeps every `never`), V27 (the deletion gate), V29 (a firing with no caller keeps every `never`).

The decisions are D1 (hand condition comparison to a solver), D2 (which solver, and whether a native library is acceptable), D3 (prove what a rule does to the records with the same solver), D4 (a test that runs accepted specs through the runtime).

## 3. What runs today

Checked against the compiler built from the committed source on 2026-11-29.

**Comparing two conditions is written three times, and the three disagree.**

- `provablyDisjoint` at `compiler/src/main/kotlin/velle/validation/RuleDisjointness.kt:24` accepts two rules as never firing together only when one condition contains `P` and the other contains `not P`, spelled identically. V1, V15's co-firing gate, V23, and V24 call it.
- `areComplements` at `compiler/src/main/kotlin/velle/validation/DeleteScope.kt:62` is the same test again, for V25, V27, and the deletion advisories.
- `complementary` at `compiler/src/main/kotlin/velle/StateFlowGen.kt:428` is a third copy for the diagrams. It also knows that `<=` excludes `>`, `<` excludes `>=`, and `==` excludes `!=`. So a diagram may draw two refinements as exclusive that the validator refuses to treat as exclusive.

`working-docs/examples/survey/67-exclusive-comparisons-refused.velle` shows the cost. Two rules assign `Order.tier`, one over `amount > 100` and one over `amount <= 100`, and V1 refuses them: "rules 'MarkLarge' and 'MarkSmall' both assign Order.tier and their triggers are not provably disjoint". `67-exclusive-comparisons-workaround.velle` passes with the second condition written `not (amount > 100)`.

**The general comparison was designed and never built.** `checks.md` V9 names "the predicate-level engine: can two refinements overlap; does a set of refinements partition a base shape", one shared piece for V1, V5, and V18 to call, and V18's entry says "The full proof is V9's exhaustiveness engine, once built." OQ54 waits on it. The three comparisons above stand in its place. It is about two conditions, not about what a rule's body does, so it is what D1 would get from a solver, and it was never meant to cover the recognizers below, which are D3's.

**Proofs about what a rule does are recognizers.**

- `working-docs/examples/survey/27-guard-field-absent-refused.velle`: a guard written `appliedOn is none` whose body sets `this.appliedOn = now` is refused by V4 and V16 as unguarded. The body plainly makes the condition false. The recognizer knows `not exists` and `not` a boolean field and nothing else (OQ177).
- OQ255: `creationGuarded` in `compiler/src/main/kotlin/velle/validation/SingularProofCheck.kt` accepts any `not exists Refinement for this` on the creating rule, including one that counts by a different field than the read uses. The validator accepts a spec it should refuse.
- OQ256: `changedWitnessReason` in the same file compares shapes by name and misses a field declared on a shape taken with `is`. Again it accepts a spec it should refuse.
- OQ53 holds eleven work items. Most are a legitimate spec refused, written up with a "Wanted:" that names one more spelling to teach one check.

**The compiler has no dependency.** `compiler/build.gradle.kts` declares none outside tests, and the skill's jar, `skills/velle-design/scripts/velle.jar`, is the compiler, the Kotlin standard library, and Velle's own libraries. It runs wherever Java 21 runs.

## 4. What to decide

Nothing proposed here stops a spec author writing anything the Reference admits. Every change accepts more specs, with one exception named in D3: a spec the validator accepts today through a recognizer's mistake would be refused.

### D1. The validator asks an SMT solver whether two conditions can hold for the same record

Does the validator stop comparing conditions by their spelling and ask an SMT solver instead?

I recommend yes. This is the engine `checks.md` V9 describes, bought and not built.

What changes for an author, against `working-docs/examples/survey/67-exclusive-comparisons-refused.velle`:

```
act Order {                                       -- a stored shape, created by a caller
    amount: integer                               -- the solver reads this as a whole number
    tier: text?                                   -- optional, so a rule may assign it later
}

shape LargeOrder = Order where amount > 100       -- translated to the formula: amount > 100

shape SmallOrder = Order where amount <= 100      -- translated to the formula: amount <= 100

rule MarkLarge when LargeOrder {                  -- V1 pairs this rule with MarkSmall: both assign tier
    this.tier = "large"                           -- today: V1 looks for `not (amount > 100)` in the
}                                                 --   other condition, does not find it, and refuses

rule MarkSmall when SmallOrder {                  -- proposed: V1 asks the solver "can amount > 100 and
    this.tier = "small"                           --   amount <= 100 both hold?". The solver answers
}                                                 --   "never", and V1 accepts the pair
```

When the two conditions can both hold, the solver hands back values that show it. For conditions `amount > 100` and `amount > 50` the message can say "an Order with amount 101 fires both rules", which today's message cannot.

**If we do it**
- Pro: one comparison replaces the three in §3, so the validator and the diagrams can no longer disagree.
- Pro: the solver's handling of numbers, dates as numbers, `and`, `or`, `not`, and a field that takes one of a few words has been exercised by thousands of users. Ours has been exercised by sixteen example systems.
- Pro: OQ54's engine for "every case is covered" is the same solver call asked the other way: "is there a record that none of these conditions holds for?" V18 grows past the pair `P` and `not P` with no new reasoning code.
- Pro: OQ53's V25 item (the 90-day delete against the 3-day guard) and its V24 item become solver calls. I have not translated either one to confirm it.
- Pro: a refusal names example values. This serves the principle that a rejection reaches a human with what was rejected and why.
- Con: the translation is new hand-written code, and a mistake in it affects every check that compares conditions. Today a mistake affects one check. D4 is the answer to this.
- Con: the solver can answer "could not tell". Under the fail-closed rule in `GLOSSARY.md` that is a refusal, as today. The translation must stay within what a solver always decides: equality, order, addition, and multiplication by a constant. A condition outside that, such as two fields multiplied together or a text pattern, keeps today's comparison by spelling.
- Con: the same spec must get the same answer on every machine. The limit on how long the solver may work must therefore count the solver's steps, never seconds.
- Con: the solver's version becomes part of what Velle accepts. An upgrade is tested against every example and survey file before it is taken.
- Con: the compiler gains its first dependency. D2.

**If we don't**
- Pro: the compiler stays one jar with no dependency, and every refusal is explained by code we can read.
- Con: each legitimate spelling a check does not know costs an OQ, a decision, and a build. OQ53 holds eleven such items and gains more with each example system.
- Con: OQ54's engine is still to be written by hand, and it is the largest piece of reasoning the validator has not got.
- Con: the three comparisons in §3 stay three.

#### Proposed changes

- `compiler/src/main/kotlin/velle/validation/` gains the translation of a condition to a formula and one function that asks the solver whether two conditions can hold together.
- `provablyDisjoint` in `RuleDisjointness.kt`, `areComplements` in `DeleteScope.kt`, and `complementary` in `StateFlowGen.kt` call that function. A condition the translation does not cover keeps the comparison by spelling.
- `checks.md` V9 says the engine is an SMT solver and names what the translation covers. Each entry that says "syntactic complement" says what the solver decides instead.
- `GLOSSARY.md` gains "SMT solver".
- `working-docs/examples/survey/67-exclusive-comparisons-refused.velle` validates and moves to a test.

### D2. The compiler may carry a native library for each platform, to get the most used solver

Is it acceptable that the compiler's jar carries Z3's native library for macOS, Linux, and Windows, and no longer runs on a platform it carries no library for?

I recommend yes, on one condition checked before any code is written: that a published Z3 package covers macOS on Apple and Intel processors, Linux, and Windows. Your premise is that a tool is worth leaning on because its bugs have been found by its users, and Z3 has by far the most users.

Whichever solver is chosen, I recommend Velle calls it through JavaSMT, a library from the Software Systems Lab in Munich under the Apache 2.0 licence that gives one Kotlin-callable interface to Z3, cvc5, SMTInterpol, and others. The translation is then written once, and the tests can run a second solver beside the first and fail when the two disagree, which is a check on the solver itself.

The options, with what I found on 2026-11-29 and have not tried:

| Solver | Licence | Runs as | What it costs Velle |
|---|---|---|---|
| Z3 | MIT | native library with Java bindings | A library per platform inside the jar. The `z3-turnkey` package on Maven Central unpacks the right one at run time. I could not confirm its list of platforms. |
| cvc5 | BSD, 3-clause | native library with Java bindings | The same as Z3, with fewer users. |
| SMTInterpol | LGPL version 3 | plain Java | Nothing native, so the jar still runs anywhere. Its site lists numbers, named functions, arrays, and records, and no reasoning about text. Its licence puts conditions on a jar that contains it, which you would want to read before shipping the skill's jar. |

**If we carry a native library (Z3)**
- Pro: the solver with the most users, the most documentation, and the best handling of the "for every record" formulas D3 needs.
- Con: the skill's jar grows by the size of several native libraries, and a platform outside the list cannot compile a spec at all.
- Con: a native library that fails to load is a failure no Velle message explains today. The compiler would have to catch it and say so plainly.

**If we stay in plain Java (SMTInterpol)**
- Pro: nothing changes about where the compiler runs.
- Con: a much smaller body of users, which weakens the premise.
- Con: the LGPL conditions on the skill's jar.
- Con: weaker on the formulas D3 needs. Its own description says it cannot give example values for a formula with "for every" in it.

This leans against no design principle that I can see. The principle "a binding is a library, chosen by the owner of the spec" is about stores and types at run time. The solver decides what the language accepts, so two owners with two solvers would have two languages. One solver, chosen by Velle.

#### Proposed changes

- `compiler/build.gradle.kts` gains JavaSMT and the chosen solver, and the `skillJar` task carries them.
- The compiler reports a solver that cannot start as its own message, naming the platform.
- `compiler/CLAUDE.md` says that the validator reaches the solver only through JavaSMT.

### D3. What a rule does to the records is proven by the same solver, from one translation of the rule

Do the proofs about what a rule's body does (that it keeps a `never`, that it makes its own trigger false, that it leaves at most one record) move from recognizers to the solver, one check at a time?

I recommend yes, built on D1's solver, and not by adopting an invariant prover.

The method is the one every invariant prover uses. For each rule and each `never` the rule could affect, Velle writes one formula: the `never` held before, the rule's condition held, the body's assignments, creations, and deletions happened, and the `never` is broken afterwards. If the solver answers "never", the rule keeps the prohibition. If it answers with example values, those values are the counterexample in the diagnostic. If it could not tell, the spec is refused as today. V2's proof is the same formula with "the rule's condition still holds afterwards" in place of the broken `never`.

What changes for an author, against `working-docs/examples/survey/27-guard-field-absent-refused.velle`:

```
act Account {                                     -- a stored shape
    note: text                                    -- assigned by the rule below
}

act Deposit {                                     -- a stored shape
    account: one Account                          -- a required reference
    appliedOn: DateTime?                          -- absent until the rule sets it
}

shape UnappliedDeposit = Deposit where appliedOn is none   -- the rule's trigger state

rule ApplyDeposit when UnappliedDeposit after commit, Hourly {
                                                  -- today: V4 and V16 look for a guard spelled
                                                  --   `not exists ...` or `not <boolean field>`, find
                                                  --   neither, and refuse the rule as unguarded
    account.note = "deposit applied"              -- does not touch what the condition reads
    this.appliedOn = now                          -- proposed: the solver is asked "appliedOn was absent,
}                                                 --   appliedOn is now set to a value; can appliedOn still
                                                  --   be absent?". It answers "never", so the body leaves
                                                  --   the trigger state, and the rule is guarded
```

No rule about which spellings count as a guard is involved, so OQ177 would need no decision. Reference §18 already says this spelling is a guard.

Why not an invariant prover. Dafny runs on .NET, Why3 on OCaml, Ivy on Python, and Rodin inside Eclipse. Everyone who compiles a spec would install one. What each adds over the solver is turning a program in its own language into formulas, and Velle would still write, by hand, a translation of a rule into that language. A Velle rule body has no loops beyond `for each` and no memory shared between names, which are the two things those tools exist to handle. The method is taken from them. The machinery is not needed.

**If we do it**
- Pro: OQ53's items on V2 (the guard behind a named refinement), V10 (a `never` over a field a rule assigns), and V26 and V29 (a change in the safe direction) stop being one recognizer each. I have not translated any of them to confirm it.
- Pro: the mistakes of OQ255 and OQ256 have no place to happen. There is no `creationGuarded` deciding by the look of a rule whether it counts.
- Pro: a guarantee becomes provable for the ordinary cases. OQ81's line in `working-docs/QUESTIONS.md` says V10 refuses "every guarantee today". This serves the principle that a design in which a wrong state cannot be represented beats one in which it is checked.
- Con: this is the larger piece of work by a wide margin. The translation must say what a commit is, what creating and deleting a record does to every `exists` and every inverse collection, and what the clock does. Each of those is a place for a mistake that makes the validator accept a wrong spec. D4 is the answer, and I would not build D3 without it.
- Con: a spec accepted today through a recognizer's mistake is refused. That is the correction OQ255 and OQ256 already ask for, arriving for every such case at once, including ones nobody has found. An example system could stop validating.
- Con: formulas about "every record" are where a solver most often cannot tell. Each check moves only when every example and survey file gets the answer it gets today or a better one.
- Con: the diagnostic still has to name the remedy in the author's words (guard it, restructure it, retract it). The solver supplies the example values and nothing else. That part of every check stays hand-written.

**What it cannot do, and what stays as it is**
- A prohibition over a `sum` or a `count` of a collection, such as `never (StockLot where onHand < 0)` over `onHand: integer = received - sum(fills where ConsumingFill, quantity) + sum(stockAdjustments, delta)`, the exhibit OQ53 records from the pharmacy pass. A solver does not reason about a total over a collection of unknown size. These stay refused or stay with their hand-written check.
- A prohibition over a walk, OQ81's case. "Reachable by any number of steps" is outside what a solver decides.
- A text pattern, and anything an extension type computes in Kotlin. The solver sees a function it knows nothing about, plus the facts the type's author declared (`checks.md` E2).
- The checks that are about the shape of the rule graph and not about conditions: V14 and the cycle search in V16. They are graph searches and stay.

**If we don't**
- Pro: D1 alone is a small, contained change, and the validator's proofs stay readable as code.
- Con: the recognizers stay, and by your premise so do mistakes in them that nobody has found. OQ255 and OQ256 are two that were found.
- Con: OQ53's "Wanted:" list keeps growing by one spelling at a time.

#### Proposed changes

- `compiler/src/main/kotlin/velle/validation/` gains the translation of a rule's body to a formula over the records before and after.
- V2's disarm proof moves first, since `27-guard-field-absent-refused.velle` and OQ53's quarantine case are its exhibits. `GuardChecks.kt` keeps its recognizer only for what the translation does not cover.
- V10, V26, and V29 move next: a `never` over a field or an `exists` that a rule changes is proven or refused with the example values.
- V12's at-most-one proof moves last, replacing `creationGuarded` and `changedWitnessReason` in `SingularProofCheck.kt`.
- `checks.md` rewrites each moved check's entry: what is proven, by the solver, and what is still refused.
- Each move is its own commit, with the old check kept beside the new one in a test until every example and survey file gets the same answer or a better one.

### D4. A test runs every accepted example through the real runtime and fails when something the validator proved is broken

Does the suite gain a test that takes each spec the validator accepts, commits every sequence of a few acts over a few records through the real runtime, and fails when a guarantee is broken, a guarded rule fires twice for one record, or a read of one record finds two?

I recommend yes, built first, before D1.

This is the part of the proposal that answers your second sentence. A solver vouches for its reasoning. Nothing vouches for the validator's own code, whether that is today's recognizers or tomorrow's translation. The runtime is a second, independent statement of what a spec means, so a spec the validator accepted and the runtime breaks is a mistake in one of the two, found by a machine.

**If we do it**
- Pro: it would have found OQ255 and OQ256, which are both "accepted, and should be refused", without anyone reading `SingularProofCheck.kt`.
- Pro: it makes D1 and D3 safe to build one check at a time, since each move is tested against what the runtime does and not only against what the old check said.
- Pro: it needs no solver and no dependency, so it stands whatever you decide in D1 to D3.
- Con: it proves nothing. It tries short sequences over few records and misses a mistake that needs a longer one.
- Con: it needs field values to try. Small sets (0, 1, the numbers a condition mentions and their neighbours, each word of a field that takes one of a few words) reach most conditions and not all.
- Con: it is slow, so it belongs with the slow example tests that `tools/work test` runs.
- Con: it cannot check a refusal in the other direction. A legitimate spec the validator refuses never reaches the runtime.

**If we don't**
- Pro: the slow tests stay as long as they are.
- Con: a mistake that makes the validator accept a wrong spec is found only when someone reads the code or a real system breaks a guarantee at run time, which `GLOSSARY.md` calls a bug.

#### Proposed changes

- `compiler/src/test/kotlin/velle/` gains the test: for each spec under `examples/` and each passing file under `working-docs/examples/survey/`, every sequence of up to a fixed number of acts.
- It checks three things after every commit: no guarantee's forbidden record exists, no rule with a proven guard has fired twice for one record, no read the validator proved singular finds two records.
- `checks.md` names the test in its opening as the check on the validator itself.

## 5. The build, once decided

Not written until the decisions are answered. The order I would propose: D4's test, then D2's check of the Z3 package, then D1, then D3 one check at a time.

## 6. Work items

- [ ] Decide D1, D2, D3, and D4.
- [ ] Before D2 is built, confirm which platforms the published Z3 package for Java carries a native library for, and how much it adds to `skills/velle-design/scripts/velle.jar`.
- [ ] Before D1 is built, translate the conditions of `examples/pharmacy/pharmacy.velle` and `examples/peptides/peptides.velle` by hand and list the ones outside what a solver always decides.
- [ ] Before D3 is built, translate OQ53's V25 exhibit (the 90-day delete against the 3-day guard) and its V29 exhibit (the return to stock) by hand and record whether the solver answers each.

## 7. Where the facts about the tools came from

Read on 2026-11-29 and not tried:

- JavaSMT, its licence and the solvers it reaches: https://github.com/sosy-lab/java-smt
- SMTInterpol, its licence and what it reasons about: https://ultimate.informatik.uni-freiburg.de/smtinterpol/
- The Z3 package that carries its native libraries: https://github.com/tudo-aqua/z3-turnkey
- Boogie and Why3 as the languages other verifiers translate to: https://arxiv.org/abs/1601.00516
