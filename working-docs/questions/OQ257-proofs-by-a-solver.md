# OQ257 — Does the validator become one translation of the language handed to an SMT solver, with no proof that depends on how a spec is spelled?

**Status:** opened 2026-11-29 from a conversation with Dave, and rewritten the same day after he stated the goal in §1. Needs Dave's decision: D5 awaits him; D1, D2, D3, and D4 are decided, and D4 is built on the branch, examples not yet run (§6, "D4: the second question V2 asks"). The build plan is in §6, with B1 answered. Stages 1 to 4 are built on the branch `oq257`, and in Stage 5 the translation of a rule body and the guard proof of V2, V4, V8, V16, and A4 are built (§6, "Stage 5, the guard proof: specs whose answer changed"). V10, V26, and V29 ask the solver too (§6, "Stage 5: the never proofs"), and V12 stays on the spelling (§6, "Stage 5: V12 stays on the spelling"); no spec's answer changed from valid to refused.

**In plain terms:** the compiler proves things about a spec, such as "these two rules never fire for the same order". Today each proof is code we wrote that looks for particular spellings, so two ways of writing the same logic can get two different answers, and every spelling we did not think of costs a round of work. This proposes a validator that turns every part of a spec into logic once, by the rules of the language, and hands the reasoning to a program built for it and used far more widely than Velle will be.

**See:** `checks.md` V1, V2, V9, V10, V12, V18, V25, V26, V29 (the checks named below) · `working-docs/QUESTIONS.md` OQ53 (legitimate specs the checks refuse), OQ54 (the general comparison of conditions, not built), OQ16 (its work item to study prior art), OQ177, OQ255, OQ256 (each a recognizer that misread a spec) · `compiler/src/main/kotlin/velle/Evaluator.kt` (the runtime's reading of every expression, which the translation mirrors) · `compiler/build.gradle.kts` (the compiler depends on nothing but Kotlin today)

---

## 1. The goal, in Dave's words

Dave, 2026-11-29, on why a tool: the goal is "to rely on those tools for what they can provide without having to reinvent the wheel (and thus avoiding mistakes). I assume there are always bugs in hand-written solutions, and we may not be aware of them; leaning on a tool means we can rely on those tools having solved most of those bugs." And: "Whether we use a tool or not doesn't change the fact that all code in velle's validator/compiler could and likely do have bugs."

On what the validator should be: "I want velle's validator to be a proof machine that isn't dependent on the syntax of velle spec (someone can write an expression multiple ways but have it be the same logic). If we have to do these things one-by-one, we'll always be behind." And: "I want to avoid chasing down different syntax and having to 'translate' or prove each slightly different syntax each time when ultimately it's the same underlying logic."

On a mistake in the translation: "the translator isn't chasing every little thing, but the flip side is that if it makes a mistake, it's a universal mistake. I would hope a mistake would be an obvious bug, and then solving it means solving a whole range of potential expressions rather than each individual expression."

On a spec whose answer changes: "I understand that moving to a solver might change which specs are currently valid or not; that's acceptable and expected. I also expect that if that happens, I'll need to rule on whether it _should_ be valid or not."

On what the solver cannot decide: "the sum, count, walk etc behavior will need to be supported, even if the SMT validator can't make a ruling about it. Authors accept that velle can't prove everything - velle still provides sufficient validation and proof that it is still useful."

And, when I read that as a change to what Velle refuses: "I didn't expect anything I said to change what velle does today". Asked whether a spec that validates today through a `sum`, a `count`, or a walk keeps its hand-written check when the solver cannot prove it, or is reported to him to rule on, he chose the report. And on that report: "If it's supported today, and fails using the solver, I will want to be able to ask questions about whether we were proving that thing today but the solver cannot. If we are able to prove something that the solver cannot, we'll want to keep that proof mechanism."

These are his directions. D1, D2, and D3 in §5 are my proposal for meeting them.

## 2. The words used here

- **SMT solver.** A program that is given a condition over numbers, true-or-false values, and named things, and answers one of three ways: it can be true, with example values that make it true; it can never be true; or it could not tell. SMT stands for "satisfiability modulo theories". Z3, from Microsoft Research, and cvc5, from Stanford and Iowa, are the two most used.
- **Construct.** One form the language's grammar offers: `and`, `>`, `is none`, `exists`, an assignment, a `delete`. An author's expression is built by combining constructs.
- **Translation.** Velle's own code that writes a Velle expression or rule body as a formula for the solver. It has one case per construct. Each case translates its own piece and passes its parts to the other cases, as the runtime's evaluator does.
- **Recognizer.** A function in the validator that looks for one way of writing something, such as a run-once guard written `not exists W for this`, and treats every other spelling as not being that thing. It is written per combination of constructs, and combinations have no end.
- **Invariant prover.** A tool with a language of its own in which a system is described as a state and the steps that change it. It proves that a stated property holds after every step when it held before. Dafny with Boogie, Why3, Ivy, and Event-B with Rodin are four. Each hands its formulas to an SMT solver underneath.

The checks are named by their numbers in `checks.md`: V1 (two rules that assign one field never fire together), V2 (a guarded rule's body makes its own trigger false), V4 (a rule that fires after commit and on a schedule has a guard), V5 (no rule writes a frozen field), V9 (whether two refinements overlap, and whether a set of them covers a shape), V10 (what each `never` owes), V12 (a read of one record finds at most one), V14 (well-foundedness), V15 (rules fired by one commit do not depend on their order), V16 (rules that fire each other come to rest), V18 (every transient act gets an answer), V23 (a `delete` is legal), V24 (a delete strands no reference), V25 (a delete re-arms no guard), V26 (a delete keeps every `never`), V27 (the deletion gate), V29 (a firing with no caller keeps every `never`), E2 (a type's declared facts hold on its samples).

The decisions are D1 (the validator is one translation and a solver, and the recognizers go), D2 (which solver, and whether a native library is acceptable), D3 (three checks on the translation itself), D4 (which rules V2 holds to the guard proof, decided as option C), D5 (how the three survey files whose daily reminder V2 now refuses are handled). B1 is a build question in §6: whether each stage of the build is merged on its own.

## 3. What runs today

Checked against the compiler built from the committed source on 2026-11-29.

**Comparing two conditions is written three times, and the three disagree.**

- `provablyDisjoint` at `compiler/src/main/kotlin/velle/validation/RuleDisjointness.kt:24` accepts two rules as never firing together only when one condition contains `P` and the other contains `not P`, spelled identically. V1, V15's co-firing gate, V23, and V24 call it.
- `areComplements` at `compiler/src/main/kotlin/velle/validation/DeleteScope.kt:62` is the same test again, for V25, V27, and the deletion advisories.
- `complementary` at `compiler/src/main/kotlin/velle/StateFlowGen.kt:428` is a third copy for the diagrams. It also knows that `<=` excludes `>`, `<` excludes `>=`, and `==` excludes `!=`. So a diagram may draw two refinements as exclusive that the validator refuses to treat as exclusive.

`working-docs/examples/survey/67-exclusive-comparisons-refused.velle` shows the cost. Two rules assign `Order.tier`, one over `amount > 100` and one over `amount <= 100`, and V1 refuses them: "rules 'MarkLarge' and 'MarkSmall' both assign Order.tier and their triggers are not provably disjoint". `67-exclusive-comparisons-workaround.velle` passes with the second condition written `not (amount > 100)`. The logic is the same and the answer differs.

**The general comparison was designed and never built.** `checks.md` V9 names "the predicate-level engine: can two refinements overlap; does a set of refinements partition a base shape", one shared piece for V1, V5, and V18 to call, and V18's entry says "The full proof is V9's exhaustiveness engine, once built." OQ54 waits on it. The three comparisons above stand in its place.

**Proofs about what a rule does are recognizers.**

- `working-docs/examples/survey/27-guard-field-absent-refused.velle`: a guard written `appliedOn is none` whose body sets `this.appliedOn = now` is refused by V4 and V16 as unguarded. The body plainly makes the condition false. The recognizer knows `not exists` and `not` a boolean field and nothing else (OQ177).
- OQ255: `creationGuarded` in `compiler/src/main/kotlin/velle/validation/SingularProofCheck.kt` accepts any `not exists Refinement for this` on the creating rule, including one that counts by a different field than the read uses. The validator accepts a spec it should refuse.
- OQ256: `changedWitnessReason` in the same file compares shapes by name and misses a field declared on a shape taken with `is`. Again it accepts a spec it should refuse.
- OQ53 holds eleven work items. Most are a legitimate spec refused, written up with a "Wanted:" that names one more spelling to teach one check.

**The runtime already reads every spelling, one construct at a time.** `eval` at `compiler/src/main/kotlin/velle/Evaluator.kt:143` is one `when` over the expression forms declared from `compiler/src/main/kotlin/velle/Ast.kt:355`, about thirty of them. A rule body is built from five forms (`BodyItem` in the same file): an assignment, a creation, a `for each`, a `delete`, and the `then` marker. Nobody adds a case to the evaluator when an author finds a new way to combine them.

**The compiler has no dependency.** `compiler/build.gradle.kts` declares none outside tests, and the skill's jar, `skills/velle-design/scripts/velle.jar`, is the compiler, the Kotlin standard library, and Velle's own libraries. It runs wherever Java 21 runs.

## 4. The machine

Five steps, the first two of which exist.

1. The spec is parsed to the syntax tree (`Parser.kt`, `Ast.kt`).
2. The Model is built from the tree (`Model.kt`).
3. **The translation** turns every condition and every rule body into a formula, one construct at a time. It makes no judgement about what a rule "is". It has about thirty cases for expressions and five for rule bodies, the same count as the evaluator.
4. **Each check asks the solver one fixed thing** about those formulas. V1 asks "can these two conditions both hold for one record?". V18 asks "is there an act none of these conditions holds for?". V2 asks "can the trigger still hold after the body ran?". V10 asks "the `never` held before, the rule fired; can the `never` be broken after?". The number of these is the number of checks, not the number of spellings.
5. The answer is one of three. **Proven:** the solver answered "never", and the check passes. **Shown wrong:** the solver gave example values and the evaluator confirms them (D3), and they are printed in the author's words as the case that breaks the check. **Not proven:** the solver could not tell, or its example is not a real record, which happens when the formula runs through a construct the solver knows only as an unknown function. A check that is not proven refuses the spec, as today. The fail-closed rule that opens `checks.md` ("uncertainty is an error, never a warning") is not changed by this proposal.

There is no step that decides which spellings count. Two spellings of one logic become two formulas, and the solver, not Velle, knows they are the same.

The work is bounded by the size of the language. It grows when a construct is added to Velle, by one case, once.

**Where the machine is still behind, and why respelling does not help**

- **Constructs a solver cannot decide.** A `sum` or `count` over a collection of unknown size, a walk over a relationship (OQ81's case), a text pattern, and anything an extension type computes in Kotlin. Each translates to a function the solver knows little about, plus whatever facts are declared for it (`checks.md` E2 for an extension type). Many formulas over them come back not proven. These constructs stay in the language and keep running as they do today (Dave, §1). This proposal changes nothing about them. `working-docs/examples/survey/68-never-over-sum-refused.velle` is one that is refused today, by V29, and stays refused unless the solver proves it.
- **The remedy in a diagnostic.** The solver supplies example values. The sentence that names the fix ("guard it so it fires once per record") is written per check.
- **The checks about the shape of the rule graph.** V14 and the cycle search in V16 are graph searches, not proofs about conditions, and stay as they are.

## 5. What to decide

Nothing proposed here stops a spec author writing anything the Reference admits. A spec that validates today can still get a different answer from the solver, and §6 says how each such spec reaches Dave.

### D1. The validator is one translation of the language and a solver, and the recognizers are deleted · Decided 2026-11-29

Does the validator stop deciding by spelling altogether: every condition and rule body translated once, every check a fixed thing asked of an SMT solver, and each recognizer deleted when its check has moved?

I recommend yes. It is the machine of §4, and it is what `checks.md` V9 set out to be for conditions, extended to rule bodies.

It is built in two stages of the same translation, and the order is the only thing staged. Conditions come first, since they need no account of what a commit does. Rule bodies come second. The translation covers every construct, and a formula the solver cannot decide is not proven, and is refused as today. A hand-written proof stays in one case only: Dave rules, from the report in §6, that it proves something the solver cannot (his direction, §1).

Stage one, against `working-docs/examples/survey/67-exclusive-comparisons-refused.velle`:

```
act Order {                                       -- a stored shape, created by a caller
    amount: integer                               -- the solver reads this as a whole number
    tier: text?                                   -- optional, so a rule may assign it later
}

shape LargeOrder = Order where amount > 100       -- translated, construct by construct: amount > 100

shape SmallOrder = Order where amount <= 100      -- translated the same way: amount <= 100

rule MarkLarge when LargeOrder {                  -- V1 pairs this rule with MarkSmall: both assign tier
    this.tier = "large"                           -- today: V1 looks for `not (amount > 100)` in the
}                                                 --   other condition, does not find it, and refuses

rule MarkSmall when SmallOrder {                  -- proposed: V1 asks the solver "can amount > 100 and
    this.tier = "small"                           --   amount <= 100 both hold?". The solver answers
}                                                 --   "never", and V1 accepts the pair
```

Written `not (amount > 100)`, `amount < 101`, or `amount <= 100`, the second condition gets the same answer. When two conditions can both hold, as `amount > 100` and `amount > 50` can, the message names a record that shows it: "an Order with amount 101 fires both rules".

Stage two, against `working-docs/examples/survey/27-guard-field-absent-refused.velle`:

```
act Account {                                     -- a stored shape
    note: text                                    -- assigned by the rule below
}

act Deposit {                                     -- a stored shape
    account: one Account                          -- a required reference
    appliedOn: DateTime?                          -- absent until the rule sets it
}

shape UnappliedDeposit = Deposit where appliedOn is none   -- translated: appliedOn is absent

rule ApplyDeposit when UnappliedDeposit after commit, Hourly {
                                                  -- today: V4 and V16 look for a guard spelled
                                                  --   `not exists ...` or `not <boolean field>`, find
                                                  --   neither, and refuse the rule as unguarded
    account.note = "deposit applied"              -- translated: note afterwards is this text
    this.appliedOn = now                          -- translated: appliedOn afterwards is a value.
}                                                 --   proposed: V2 asks "can appliedOn still be absent
                                                  --   afterwards?". The solver answers "never", so the
                                                  --   rule leaves its trigger state and is guarded
```

No rule about which spellings count as a guard is involved, so OQ177 needs no decision. Reference §18 already says this spelling is a guard.

**Why the solver directly, and not an invariant prover.** The method of stage two is the one every invariant prover uses. But Dafny runs on .NET, Why3 on OCaml, Ivy on Python, and Rodin inside Eclipse, and everyone who compiles a spec would install one. What each adds over the solver is turning a program in its own language into formulas, and Velle would still write a translation of a rule into that language. A Velle rule body has no loop beyond `for each` and no memory shared between names, which are the two things those tools exist to handle.

**If we do it**
- Pro: a spec's answer no longer depends on how it is spelled, which is the goal in §1.
- Pro: the reasoning is the solver's, exercised by thousands of users. Ours has been exercised by sixteen example systems.
- Pro: one comparison of conditions replaces the three in §3, so the validator and the diagrams cannot disagree.
- Pro: OQ54's general comparison is stage one. "Every case is covered" is the solver asked "is there a record none of these holds for?".
- Pro: the mistakes of OQ255 and OQ256 have no place to happen, since no function decides by the look of a rule whether it counts.
- Pro: a guarantee becomes provable for the ordinary cases. OQ81's line in `working-docs/QUESTIONS.md` says V10 refuses "every guarantee today". This serves the principle that a design in which a wrong state cannot be represented beats one in which it is checked.
- Pro: a refusal names example values, which serves the principle that a rejection reaches a human with what was rejected and why.
- Pro: OQ53's items on V2, V10, V24, V25, V26, and V29 become things asked of the solver. I have not translated any of them to confirm the solver answers.
- Con: a mistake in one case of the translation is a mistake in every check and every spec that uses the construct. Dave has said this is the trade he wants. D3 is what makes such a mistake show itself.
- Con: stage two is the larger piece of work by a wide margin. The translation must say what a commit is, what creating and deleting a record does to every `exists` and every inverse collection, and what the clock does.
- Con: formulas about "every record" are where a solver most often cannot tell, and a spec that meets one is not proven, with no respelling that gets it proven. The cases are listed in §4.
- Con: the same spec must get the same answer on every machine, so the limit on how long the solver may work counts the solver's steps, never seconds.
- Con: the solver's version becomes part of what Velle accepts. An upgrade is tested against every example and survey file before it is taken.
- Con: the compiler gains its first dependency. D2.

**If we don't**
- Pro: the compiler stays one jar with no dependency, and every refusal is explained by code we can read.
- Con: each legitimate spelling a check does not know costs an OQ, a decision, and a build, and the list never ends. OQ53 holds eleven such items.
- Con: by the premise in §1, the recognizers hold mistakes nobody has found. OQ255 and OQ256 are two that were found.
- Con: OQ54's comparison is still to be written by hand.

#### Proposed changes

- `compiler/src/main/kotlin/velle/validation/` gains the translation: one case per expression form of `Ast.kt` and one per `BodyItem`.
- Stage one: `provablyDisjoint` in `RuleDisjointness.kt`, `areComplements` in `DeleteScope.kt`, and `complementary` in `StateFlowGen.kt` are replaced by one function that asks the solver whether two conditions can hold together. V18 asks whether a set of conditions covers every act.
- Stage two: the guard recognizer in `GuardChecks.kt` that V2, V4, and V16 share, V10, V26, and V29's refusals by shape in `NeverObligationCheck.kt` and `NeverInductionChecks.kt`, and `creationGuarded` and `changedWitnessReason` in `SingularProofCheck.kt` are replaced by what each check asks of the solver, and deleted.
- `checks.md` rewrites each moved check's entry: what is asked of the solver, and what is refused because the solver cannot tell. V9 says the engine is an SMT solver.
- `GLOSSARY.md` gains "SMT solver" and "translation".
- `67-exclusive-comparisons-refused.velle` and `27-guard-field-absent-refused.velle` validate and move to tests.

**Decided:** yes (Dave, 2026-11-29). A hand-written proof that he rules, from the report in §6, proves something the solver cannot is kept beside the solver (his direction, §1).

### D2. The compiler may carry a native library for each platform, to get the most used solver · Decided 2026-11-29

Is it acceptable that the compiler's jar carries Z3's native library for macOS, Linux, and Windows, and no longer runs on a platform it carries no library for?

I recommend yes, on one condition checked before any code is written: that a published Z3 package covers macOS on Apple and Intel processors, Linux, and Windows. The premise in §1 is that a tool is worth leaning on because its bugs have been found by its users, and Z3 has by far the most users.

Whichever solver is chosen, I recommend Velle calls it through JavaSMT, a library from the Software Systems Lab in Munich under the Apache 2.0 licence that gives one interface to Z3, cvc5, SMTInterpol, and others. The translation is then written once, and the tests can run a second solver beside the first and fail when the two disagree, which is a check on the solver itself.

The options, with what I found on 2026-11-29 and have not tried:

| Solver | Licence | Runs as | What it costs Velle |
|---|---|---|---|
| Z3 | MIT | native library with Java bindings | A library per platform inside the jar. The `z3-turnkey` package on Maven Central unpacks the right one at run time. I could not confirm its list of platforms. |
| cvc5 | BSD, 3-clause | native library with Java bindings | The same as Z3, with fewer users. |
| SMTInterpol | LGPL version 3 | plain Java | Nothing native, so the jar still runs anywhere. Its site lists numbers, named functions, arrays, and records, and no reasoning about text. Its licence puts conditions on a jar that contains it, which you would want to read before shipping the skill's jar. |

**If we carry a native library (Z3)**
- Pro: the solver with the most users, the most documentation, and the best handling of the "for every record" formulas stage two needs.
- Con: the skill's jar grows by the size of several native libraries, and a platform outside the list cannot compile a spec at all.
- Con: a native library that fails to load is a failure no Velle message explains today. The compiler would have to catch it and say so plainly.

**If we stay in plain Java (SMTInterpol)**
- Pro: nothing changes about where the compiler runs.
- Con: a much smaller body of users, which weakens the premise.
- Con: the LGPL conditions on the skill's jar.
- Con: weaker on the formulas stage two needs. Its own description says it cannot give example values for a formula with "for every" in it.

**Dave, 2026-11-29: no for SMTInterpol.** The solver is Z3. What stays open is how the compiler carries it.

**A third way to carry Z3, raised by Dave on 2026-11-29 and not tried by anyone I could find.** Z3 publishes a build of its own C++ source as WebAssembly, a portable compiled form made for browsers. Chicory, now a Bytecode Alliance project named Endive, is a WebAssembly runtime written in plain Java that turns such a file into JVM bytecode. A pure-Java SQLite driver, `sqlite4j`, is built this way from SQLite's C source. Z3 carried this way would be the same Z3, with the bugs its users have found already fixed, running wherever Java runs with no native library. The unknowns are whether Z3's build loads at all outside a browser, since it expects threads and a browser's supporting code, and how much slower it runs. The second work item in §7 is to try it.

This leans against no design principle that I can see. The principle "a binding is a library, chosen by the owner of the spec" is about stores and types at run time. The solver decides what the language accepts, so two owners with two solvers would have two languages. One solver, chosen by Velle.

#### Proposed changes

- `compiler/build.gradle.kts` gains JavaSMT and the chosen solver, and the `skillJar` task carries them.
- The compiler reports a solver that cannot start as its own message, naming the platform.
- `compiler/CLAUDE.md` says that the validator reaches the solver only through JavaSMT.

**Decided:** yes: Z3, called through JavaSMT (Dave, 2026-11-29). SMTInterpol was ruled out the same day. The trial of Z3's WebAssembly build on the JVM was run the same day and its result is kept outside Velle, at `/Users/daveclay/code/jvm-z3`, as a project of its own: Z3 5.4.1 built from source answers there with no native library, and it is not what the compiler uses.

### D3. Three checks make a mistake in the translation show itself · Decided 2026-11-29

Does the machine carry these three checks on its own translation, the first two built with the translation and the third before it?

I recommend yes to all three.

A mistake in a translation case errs one of two ways. If it makes a condition look possible that is not, legitimate specs are refused, and every example using the construct stops validating the same day. That kind is loud. If it makes a condition look impossible that is possible, wrong specs are accepted and nothing fails. That kind is quiet, and it is the kind OQ255 and OQ256 are. It is most likely where Velle's meaning differs from ordinary arithmetic: a comparison against an absent value, whole numbers beside decimals, dates and durations, `today` and `now`. The three checks exist for the quiet kind.

- **The translation is compared with the evaluator, construct by construct.** A test builds expressions and field values at random, runs each through `eval`, and asks the solver for the same expression with those values fixed. A disagreement names the one case that is wrong. This is possible only because the translation and the evaluator have a case for the same constructs.
- **Every example the solver hands back is replayed.** When the solver says "both can hold, for an Order with amount 101", the compiler runs that record through `eval` before printing it. If the evaluator disagrees, the compiler reports a fault in itself and never blames the author's spec. The spec still does not compile: Velle cannot trust its own verdict on that check, so under fail-closed it cannot accept the spec, and the author is blocked by a bug in Velle until Velle is fixed. This runs on every compile, and it is the only one of the three checks an author's machine runs. The other two run in Velle's own tests.
- **Every accepted example runs through the real runtime.** A test takes each spec the validator accepts, commits every sequence of a few acts over a few records, and fails when a guarantee is broken, a guarded rule fires twice for one record, or a read proven to find one record finds two. It is the backstop behind the first two, and the only one of the three that also checks today's recognizers, so it is built first.

**If we do it**
- Pro: the quiet kind of mistake is found by a machine, in a named case, and one fix repairs every expression that uses the construct.
- Pro: the third check would have found OQ255 and OQ256, and it stands whatever is decided in D1 and D2, since it needs no solver.
- Pro: the second check means a wrong example never reaches an author.
- Con: the first check cannot cover a formula about "every record", since there is no single set of values to fix. Stage two's account of a commit is covered only by the third check.
- Con: the second check cannot cover a "never" answer, since the solver hands back nothing to replay.
- Con: the third check proves nothing. It tries short sequences over few records and misses a mistake that needs a longer one. It is also slow, and belongs with the tests `tools/work test` runs.
- Con: none of the three finds a legitimate spec that is wrongly refused. That kind stays visible only through the examples and the survey files.

**If we don't**
- Pro: less test code, and the slow tests stay as long as they are.
- Con: a mistake that makes the validator accept a wrong spec is found only when someone reads the code or a real system breaks a guarantee at run time, which `GLOSSARY.md` calls a bug. With one translation behind every check, that is a mistake in every check at once.

#### Proposed changes

- `compiler/src/test/kotlin/velle/` gains the test that compares the translation with `eval` over random expressions and values.
- The function that turns a solver's example into a diagnostic runs the example through `eval` first, and a disagreement is a compiler fault with its own message.
- `compiler/src/test/kotlin/velle/` gains the test that runs each spec under `examples/` and each passing file under `working-docs/examples/survey/` through the runtime for every sequence of up to a fixed number of acts.
- `checks.md` names the three in its opening as the checks on the validator itself.

**Decided:** yes (Dave, 2026-11-29). On the replay, the same day: he is the only one writing Velle and wants to find these bugs, so it runs on every compile now. He is not sure the whole runtime belongs in the validator "just so some poor engineer gets blocked by velle's own logic", and when Velle is published he may leave the replay out for end users or make it a mode of the validator that is chosen.

### D4. Which rules V2 holds to the guard proof stops depending on how the condition is spelled · Decided 2026-11-29

Which rules must prove that firing takes their record out of their condition: only those whose condition has a part written with `not`, as today, or every rule that can fire again for the same record, with some way for a rule that repeats on purpose to pass?

I recommend option C below: every rule that can fire again is held to the proof, and a rule that is not proven passes when the solver proves that firing it a second time changes nothing, or when every field it changes again is declared `tolerates duplication`. It is the only option in which no spelling of the condition and no new keyword decides anything.

**What runs today.** The guard proof itself reads no spelling (§6, "Stage 5: the translation of a rule body"). Which rules it is asked of does. V2 asks it of a rule that fires `after commit` or on a schedule, does not fire on `leaving`, and has a part of its condition written with `not` (`marksItselfGuarded` in `compiler/src/main/kotlin/velle/validation/GuardChecks.kt`). V4 asks it of every `after commit` rule, whatever its spelling. `compiler/src/test/kotlin/velle/GuardScopeTest.kt` lists the four rules under `examples/` that can fire again and have no `not` part, with what the proof says of each:

| Rule | File | The proof | Why it fires again |
|---|---|---|---|
| `CountVisit` | `examples/membership/membership.velle` | shown wrong | it adds each visit to the counter again every hour |
| `ScoreEngagement` | `examples/membership/membership.velle` | shown wrong | it sets the score again every night |
| `SnapshotControlled` | `examples/pharmacy/pharmacy.velle` | shown wrong | it takes a new snapshot every month |
| `RestoreService` | `examples/membership/membership.velle` | proven | it does not; it sets `suspended` to false |

The two nightly suspension rules of `examples/membership/membership.velle` show what the spelling decides. They are mirror images, and only one is held:

```
shape Member {                                    -- a stored shape
    name: text                                    -- the member's name
    balance: decimal initially 0                  -- moved by deposits and charges
    suspended: boolean initially false            -- written by the two rules below
    visitCount: long initially 0 tolerates duplication
                                                  -- the author accepts a count that may run high
    engagementScore: double initially 0           -- written by ScoreEngagement
}                                                 -- (other fields of the file left out)

act Visit {                                       -- a stored act, made by a caller
    member: one Member                            -- the member visiting; `visits` on a Member is the
    minutes: integer                              --   Visits whose member is that Member
}

shape Delinquent = Member where balance < 0       -- translated: balance < 0

rule SuspendDelinquents when (Delinquent where not suspended) on Nightly {
                                                  -- today: held by V2, since `not suspended` is a `not` part
    this.suspended = true                         -- the proof: suspended is true afterwards, so the
}                                                 --   condition cannot hold; proven

rule RestoreService when (Member where suspended and balance >= 0) on Nightly {
                                                  -- today: not held, since no part is written with `not`
    this.suspended = false                        -- the proof would say: suspended is false afterwards;
}                                                 --   proven, though nothing asks

rule ScoreEngagement when Member on Nightly {     -- today: not held; every member, every night
    this.engagementScore = count(visits)          -- the proof: a member stays a Member; shown wrong.
}                                                 --   Firing again writes the same score, so it changes nothing
```

And the two that repeat and change something each time, with `Member` and `Visit` as above:

```
rule CountVisit when Visit on commit, Hourly {    -- today: not held; fires on the visit's commit and
                                                  --   again every hour for every visit
    member.visitCount = member.visitCount + 1     -- the proof: a Visit stays a Visit; shown wrong. Each firing
}                                                 --   adds one again, and visitCount says `tolerates duplication`
```

```
act Drug {                                        -- in examples/pharmacy/pharmacy.velle, a stored act
    schedule: integer                             -- the controlled-substance schedule, 0 to 5
    onHand: integer = sum(stockLots, onHand)      -- derived from the drug's stock lots
}                                                 -- (other fields of the file left out)

shape Controlled = Drug where schedule >= 2       -- translated: schedule >= 2

shape ControlledInventorySnapshot {               -- a stored shape, made only by the rule below
    drug: one Drug                                -- the drug counted
    onHand: integer                               -- the count, copied
    takenOn: Date                                 -- the day it was taken
}

rule SnapshotControlled when Controlled on Monthly {
                                                  -- today: not held; every controlled drug, every month
    ControlledInventorySnapshot from { drug: this, onHand: onHand, takenOn: today }
                                                  -- the proof: a Controlled drug stays one; shown wrong.
}                                                 --   Each firing creates one more snapshot
```

The options:

- **A. Keep today's scope.** V2 holds a rule to the proof when its condition has a `not` part.
- **B. Hold every rule that can fire again, and give the language a clause that says a rule repeats on purpose**, written in the rule's header as `tolerates loss` is. The three rules shown wrong gain the clause.
- **C. Hold every rule that can fire again, and accept a second firing that does no harm.** A rule that is not proven to leave its condition passes when the solver proves that firing it again, in the state its first firing left, changes nothing, or when every field the second firing changes is declared `tolerates duplication` ([Reference §19](Reference-19-Self-referential-folds-and-tolerates)). Anything else is refused, and the author writes what "once" means as a guard, as Reference §18 says: "The guard's condition decides what 'once' means, and that is a business rule". Under C, `RestoreService` is proven, `ScoreEngagement` passes because a second firing writes the score it already holds, `CountVisit` passes through `visitCount: long initially 0 tolerates duplication`, and `SnapshotControlled` is refused until its condition says how often a snapshot is taken, such as `Controlled where not exists (ControlledInventorySnapshot where drug == this and takenOn == today)`, which the body makes false.
- **D. Hold by trigger.** A rule that fires `on commit` or `after commit` and also on a schedule has the schedule as a backup, so it means once per record and is held; a rule on a schedule alone repeats with its trigger and is held only when its condition has a `not` part. This decides by the trigger's spelling instead of the condition's, and still lets `RestoreService` and `ScoreEngagement` go unasked.

**A. Keep today's scope**
- Pro: nothing changes; no spec changes its answer.
- Con: the answer depends on how a condition is spelled, which is what §1 asks to end. `RestoreService` and `SuspendDelinquents` above are the same rule turned around, and only one is checked.
- Con: an author who writes `appliedOn is none` instead of `not applied`, and whose body forgets to set it, gets no V2 error on a schedule-only rule. The fault shows only at run time, as a deposit applied twice.

**B. A clause that says a rule repeats**
- Pro: every rule that can fire again is checked, and the author states the intent in one visible word.
- Con: a new keyword, and a marker that silences a check, which the design principles prefer an explicit spelling of the logic to.
- Con: the clause says nothing about whether repeating is harmless. `ScoreEngagement`, which is harmless, and a rule that charges a member every night by mistake would both be written with it.
- Con: `examples/membership/membership.velle` and `examples/pharmacy/pharmacy.velle` gain the clause on three rules.

**C. Accept a second firing that does no harm**
- Pro: nothing about the spelling of a condition or a new keyword decides anything; the solver answers a question about what the body does.
- Pro: it uses a clause the language already has. `tolerates duplication` already says, on the field, that the business accepts a value counted twice, and V8 already reads it.
- Pro: a harmless repeat, such as a score recomputed every night, passes with no change to the spec.
- Con: a second question for the solver to answer, the body run twice in a row, which is new work in the translation of a body. A body whose second firing the translation cannot follow, such as one with a `for each`, is not proven and is refused.
- Con: `SnapshotControlled` in `examples/pharmacy/pharmacy.velle` is refused until its condition says once per day or per month. So would be any spec under `working-docs/examples/survey/` with a schedule-only rule that creates a record each tick; `GuardScopeTest` lists only `examples/`, and the survey files are not yet counted.
- Con: `CountVisit` passes, and it counts every visit again every hour. The file's comment calls the hazard "a rare double-count"; under C the compiler accepts what the field's declaration says and does not judge it.

**D. Hold by trigger**
- Pro: the rules with a backup schedule are the ones Reference §18 names as needing a guard, and V4 already treats `after commit` this way.
- Con: it still decides by spelling, the trigger's instead of the condition's.
- Con: `CountVisit` is held and refused, though its field says `tolerates duplication`; it would need C's acceptance as well.

#### Proposed changes

- Under C: `compiler/src/main/kotlin/velle/validation/GuardChecks.kt` loses `marksItselfGuarded`, and V2 asks every rule that fires `after commit` or on a schedule and not on `leaving`.
- Under C: `compiler/src/main/kotlin/velle/translation/RuleBodyQuestions.kt` gains the question "the body fired once; can firing it again in the state it left change a stored field, other than one declared `tolerates duplication`, or create or delete a record?".
- Under C: `examples/pharmacy/pharmacy.velle` `SnapshotControlled` gains a guard on the day it was taken.
- Under C: `wiki/Normative/checks.md` V2 and `wiki/Reference/Reference-18-Run-once-guards.md` "What the compiler checks" say which rules are held and that a harmless repeat passes.
- Under C: `compiler/src/test/kotlin/velle/GuardScopeTest.kt` is replaced by a test of the four rules' answers under the new scope.

**Decided:** Dave, 2026-11-29: option C.

### D5. How the three survey files whose daily reminder V2 now refuses are handled

Do the three survey files under `working-docs/examples/survey/` whose rule `RemindOverdue` creates a `Reminder` every day each gain the guard "once per record", `not exists Reminder for this`, so that they draw what they drew before D4?

I recommend yes, for all three. Each file is about how several shapes share the field `due` (Reference §9, "Sharing a field across shapes"), and the reminder rule is there only to read the refinement. A guard keeps that point and says what "once" means as Reference §18 asks. `compiler/src/test/kotlin/velle/SharedShapeTest.kt`, which runs the same spelling as `17-shared-field-is-direct.velle`, was given this guard by this build (§6, "D4: specs whose answer changed"). The alternative is a guard on a time window, `not exists (Reminder where about == this and sentOn > today - 3 days)`, which says "at most every three days"; it is a different business rule and none of the files is about it.

The rule of `working-docs/examples/survey/17-shared-field-is-direct.velle`, as it stands:

```
shape Dated {                                     -- a shape taken with `is`; it has no records of its own
    due: Date                                     -- the one declaration of `due` the two acts take
}

act SiteVisit is Dated {                          -- a stored act that takes `due` from Dated
    site: one Site
}

act PlotInspection is Dated {                     -- the same, for a plot inspection
    site: one Site
    plot: text
}

shape Overdue = Dated where due < today           -- translated per base: due < today

shape Reminder {                                  -- a stored shape, made only by the rule below
    about: one Dated                              -- the visit or inspection it reminds of
    sentOn: Date                                  -- the day it was sent
}

rule RemindOverdue when Overdue on Daily {        -- V2 now asks it: it fires on a schedule
    Reminder from { about: this, sentOn: today }  -- the second question: firing again creates another
}                                                 --   Reminder, so V2 refuses it with that example
```

With the recommended guard, the one changed line:

```
rule RemindOverdue when (Overdue where not exists Reminder for this) on Daily {
                                                  -- the Reminder the body creates for this makes the
                                                  --   condition false, so V2's first question is proven
    Reminder from { about: this, sentOn: today }  -- unchanged
}
```

The three files and what each becomes:

- `17-shared-field-is-direct.velle`: valid before D4, refused now by V2 for `RemindOverdue`. With the guard it validates again, as the same spelling does in `SharedShapeTest`, "a taken shape is a static union of its takers, and its field is one declaration on each". Recommended: the guard.
- `17-shared-field-per-shape-workaround.velle`: valid before, refused now by V2 for `RemindOverdueVisit` and `RemindOverdueInspection`, each over its own refinement (`OverdueVisit`, `OverdueInspection`). With the guard on each, `(OverdueVisit where not exists Reminder for this)` and `(OverdueInspection where not exists Reminder for this)`, it validates again (`GuardProofTest`, "a reminder once per record over a refinement of each shape is a guard"). Recommended: the guard.
- `17-shared-field-union-predicate-refused.velle`: refused before and now by F1, for `due` read over the union `SiteVisit or PlotInspection`, and now refused by V2 as well. With the guard it draws F1 alone, as its README line says (`GuardProofTest`, "a reminder once per record over a refinement F1 refuses draws F1 alone"). Recommended: the guard.

**Guard all three**
- Pro: each file shows what its README line says again, and the rule reads as Reference §18 says a scheduled rule is written.
- Con: three files change in a line that is not what they are about.

**Leave them as they are**
- Pro: no survey file is touched.
- Con: two files said to pass no longer pass, and their README lines are untrue until they are respelled.

## 6. The build, once decided

The build is five stages on one branch, merged into `main` once, after the last stage (B1). The branch takes in `main` at the start of each stage, so that changes to the hand-written checks made meanwhile are met one stage at a time. Within a stage the order is the `implement` skill's: code, wiki, examples, tests.

**Stage 1. The run of every accepted spec through the runtime (D3, third check).** It needs no solver and also checks today's hand-written code, so it comes first.

- `compiler/src/test/kotlin/velle/`: the test. For each spec under `examples/` and each passing file under `working-docs/examples/survey/`, every sequence of up to a fixed number of acts over a few records. After each commit it checks that no guarantee's forbidden record exists, that no rule with a proven guard has fired twice for one record, and that no read proven to find one record finds two.
- It runs with the slow tests of `tools/work test`.
- What it finds in today's validator is opened as an OQ per finding, each needing no decision when the wiki already says what is right.
- `checks.md`: its opening names the test as a check on the validator itself.

**Stage 2. The solver in the build (D2).**

- Confirm which platforms the published Z3 package for Java carries a native library for, and what it adds to the size of `skills/velle-design/scripts/velle.jar`. If macOS on Apple or Intel processors, Linux, or Windows is missing, stop and report to Dave before going on.
- `compiler/build.gradle.kts`: JavaSMT and Z3 as dependencies, carried by the `skillJar` task.
- The compiler reports a solver that cannot start as its own message, naming the platform. A test pins the message.
- `compiler/CLAUDE.md`: the validator reaches the solver only through JavaSMT.

**What Stage 2 confirmed, 2026-11-29.** Built on the branch; nothing in the validator calls the solver yet.

- The versions are JavaSMT 7.0.0 and the Z3 build `org.sosy-lab:javasmt-solver-z3:4.17.0-1009b13`, the one JavaSMT 7.0.0 names in its own POM. Both are named in `compiler/build.gradle.kts`.
- Every platform D2 asked for is carried: macOS on Apple and Intel processors, Linux on x64 and arm64, and Windows on x64. `compiler/build.gradle.kts` packs the five pairs of native files into the jar at `z3-natives/<platform>/`. Windows on Arm processors is not published by JavaSMT and is not carried; `SolverCannotStartTest` pins its message.
- The skill's jar, `skills/velle-design/scripts/velle.jar`, was 4,651,306 bytes before and is 65,999,858 bytes after, built by `./gradlew :compiler:skillJar` on this branch. The native files are 138,225,304 bytes before compression. The authoring server's jar, `apis/mcp/build/libs/velle-authoring-mcp.jar`, carries them too and is 72,308,552 bytes. Neither jar is checked in.
- The Linux library asks for glibc 2.38 and the C++ library of GCC 13 (`GLIBCXX_3.4.32`), which Ubuntu 24.04 and later have. `Z3NativeRequirementsTest` reads both from the library files.
- The Windows library links against `VCRUNTIME140.dll` and `MSVCP140.dll`, so it needs Microsoft's Visual C++ Redistributable installed. `Z3NativeRequirementsTest` pins it.
- The macOS libraries need macOS 15 or later, on both processors. `Z3NativeRequirementsTest` reads it from each library's build version. A Mac on macOS 14 or earlier cannot run the compiler once the validator calls the solver.
- The solver is started in one place, `Solver.start` in `compiler/src/main/kotlin/velle/solver/Solver.kt`. It unpacks the pair for this machine to a temporary folder and hands JavaSMT a loader that loads them by full path, since JavaSMT never unpacks a native library from inside a jar. `SkillJarTest` ("the jar alone starts the solver ...") runs the jar copied into an empty folder and asks it one question, so the packaging is checked and not only the build's classpath.
- The step limit is Z3's `rlimit`, passed as the JavaSMT option `solver.z3.furtherOptions`, and is 200,000 steps (`Solver.STEP_LIMIT`). A spent limit comes back from JavaSMT as `InterruptedException("canceled")` and is answered "could not tell". The limit holds for each question, not for the solver as a whole: a question after a spent one is still answered. `SolverTest` pins the contradiction, the example amount, the spent limit, the same answer twice, and the question after a spent limit.
- A library that does not load comes back from JavaSMT as an `InvalidConfigurationException` caused by an `UnsatisfiedLinkError`, and becomes the message of `SolverCannotStart`, naming the machine and what it needs. `SolverCannotStartTest` pins each message by loading another platform's files on this machine, which fails the way an old glibc or a missing Visual C++ runtime fails.
- The annotation-only libraries `spotbugs-annotations` (LGPL 2.1) and `jsr305` are left out of every jar the compiler is built into, with no effect on the tests. The comment on the dependency in `compiler/build.gradle.kts` names the licences of what remains.
- This build ran on macOS 15 on an Apple processor only. The trial before it also ran Linux. Neither ran macOS on Intel processors or Windows, so those two platforms are carried and not yet seen to start.

**Stage 3. The translation of expressions, with its two checks (D1, D3).**

- A table in this file, written first: every expression form of `Ast.kt` with the formula it becomes, and a mark on each form the solver cannot decide.
- `compiler/src/main/kotlin/velle/validation/`: the translation, one case per expression form. Nothing calls it yet.
- `compiler/src/test/kotlin/velle/`: the test that compares the translation with `eval` over random expressions and values (D3, first check).
- The function that turns a solver's example into a diagnostic, which replays the example through `eval` first and reports a disagreement as a fault in Velle (D3, second check). A test pins the fault's message.
- The limit on the solver's work is set in solver steps, never seconds, and a test shows the same spec gets the same answer twice.

#### The table of expression forms, written 2026-11-29 before the translation

The translation follows `eval` in `compiler/src/main/kotlin/velle/Evaluator.kt` construct by construct. Every row below says what `eval` does and what formula the translation writes. A form marked **M** is one the solver cannot decide: it becomes a fresh unknown of its static type, and the same expression over the same record always becomes the same unknown, so `exists (X where p)` in one condition and `not exists (X where p)` in another are still seen as exclusive. The marks are named M1 to M18 so the counts below can name them.

**How each value is represented.** Every value is a pair: whether it is present, and what it is when it is. A required field is always present. An optional field (`?`) has a presence of its own, which the solver chooses. Required references are taken as present, as the validator's other checks do (V24 forbids a delete that strands one).

| Type | Its value in the formula |
|---|---|
| `integer`, `long` | a number the solver must keep whole |
| `decimal`, `double` | a rational number, exact. `eval` holds every number as a `BigDecimal`, also exact, until a division |
| `boolean` | true or false |
| `text` | a string of the solver's string theory |
| `Date` | a whole number of days since 1970-01-01 |
| `DateTime` | a rational number of seconds since 1970-01-01T00:00Z, so a part of a second is kept |
| `duration` | a whole number of seconds, as `Value.VDuration.seconds()` |
| `time` | a rational number of seconds since midnight, at least 0 and below 86,400 |
| `uuid`, `bytes` | a whole number standing for the value, compared only for equality |
| a type declared by its words, `Role is one of "a", "b"` | a string that is one of the words |
| an extension type such as `Money` | a whole number standing for the value, compared for equality between two values of the type, and ordered as whole numbers when the type declares itself `Ordered`. A constant of the type is a whole number placed against every other constant of the type in the question by the type's own `equal` and ordering (M14 for everything else) |
| a reference to a record | a whole number naming the record, with the record's shape known from the static type. Each field of each shape is a function from that number to the field's value, so two paths that reach one record read one value |
| a collection, of records or of values | M8: nothing is known of it but what its unknowns say |
| absent | the presence is false and the value is ignored |

`today` and `now` are two unknowns for each question, the same everywhere in it. The only fact tying them is that `today` is the date of `now` in some zone, that is, within 18 hours of it, since `effectiveToday` is `effectiveNow` read in the system's zone (`compiler/src/main/kotlin/velle/Runtime.kt:76`) and a zone's offset is at most 18 hours.

**Where `eval` throws.** A case in which `eval` throws a `VelleRuntimeError` or an `ArithmeticException` becomes, under the condition that it throws, a fresh unknown of its type. A formula that is false under every value of that unknown is false in every run that does not throw, so a "never" answer is still sound, and a "can hold" example through such a case is never confirmed by the replay, which runs `eval` and sees it throw.

| Form | What `eval` does | The formula |
|---|---|---|
| `IntLit`, `DecLit` | the number, as a `BigDecimal` | the rational constant |
| `TextLit` | the text | the string constant |
| `BoolLit` | the boolean | the constant |
| `NoneLit` | absent | presence false |
| `DurationLit`, `3 days` | `VDuration(3, "days")`, which keeps its unit | `3 * 86,400` seconds, with its unit remembered for `Date + duration` |
| `NowLit`, `TodayLit` | the clock's moment, and its date in the system's zone | the question's `now` and `today` unknowns |
| `EmptyLit` | the empty collection | M8 |
| `ListLit`, `[a, b]` | the values, legal only on the right of `in` | the list of its items' formulas, used by `in` |
| `Interpolation`, `"INV-${n}"` | each piece in its type's canonical text, absent when any piece is | the concatenation when every piece is a text; **M16** when a piece is another type, since the canonical text of a number or a date is not a formula the solver has |
| `ValueLit` | the value the query API supplies | the constant of a scalar value; **M17** for a record |
| `RefLit` | the record the query API supplies | **M17** |
| `PathExpr` rooted at `this` | the subject | the subject's number |
| `PathExpr`, a bare shape or refinement name | whether the innermost record is a member | the membership formula below |
| `PathExpr`, a field | `readMember`: a stored field's value, absent when unset; a derived field's own expression on that record; an inverse or a stored `many`, a collection | a stored field is the field's function applied to the record's number; a derived field is its expression translated on that record; a collection is M8; a captured value is **M15**; the record's `id` is the record's number |
| `Seg`, `.name` | on a record, that record's member; on an absent value, a `VelleRuntimeError` | the member of the record the number names; absent through `.` is a throw, an unknown |
| `Seg`, `?.name` | on an absent value, absent | absent when the left is absent |
| a member found only on a refinement the record is in | the refinement's derived field when the record is a member, a throw otherwise | the derived field's formula when the membership formula holds, an unknown otherwise |
| `UnaryMinus` | the negated number; a `VelleRuntimeError` on anything else | the negation |
| `NotExpr` | `!truthy(inner)`: true when the inner is false or absent | not (present and true) |
| `and`, `or` | `truthy` of each side, the right not read when the left decides | the conjunction or disjunction of `present and true` |
| `IfExpr` | the then-value when the condition is `truthy`, the else-value otherwise | if-then-else, presence and value alike |
| `==`, `!=` | `valueEquals` after a constant beside another type is read as that type (`unify`). Two absent values are equal; an absent and a present one are not. Two numbers are equal by value, so `1 == 1.0`. Two durations are equal by seconds, so `1 days == 24 hours`. Two values of different kinds are not equal | both absent, or both present and equal. A text or number literal beside a value of another type is read at translation time through that type's literal reader, as `unify` does at run time; a refused literal is a throw |
| `<`, `<=`, `>`, `>=` | false when either side is absent (Reference §10); otherwise `compareValues`, which throws on two values it cannot order, such as two booleans | both present and the ordering of the two values. **M13** for two texts, since `String.compareTo` orders by UTF-16 units and the solver by code points, which disagree on characters outside the first 65,536 |
| `+`, `-` on numbers | exact sum or difference | the same |
| `+`, `-` on durations | seconds added or taken away | the same |
| `-` on two `Date`s | the days between, as a duration in days | the difference in days, times 86,400 seconds |
| `-` on two `DateTime`s, or two `time`s | `Duration.between`, cut to whole seconds toward zero | the difference, cut toward zero |
| `Date + duration`, `Date - duration` | days or weeks added; a duration in any other unit throws. A duration literal keeps its unit; a stored or computed one is read in the largest unit that divides it, so `72 hours` written as such throws and a zero duration computed throws | for a literal, the days added or a throw by its unit; for anything else, the days added when the seconds are a whole number of days, and an unknown otherwise, since the unit is not part of the value |
| `DateTime ± duration` | seconds added or taken away | the same |
| `time ± duration` | wrapped past midnight | the sum less the whole days in it |
| `+`, `-` on collections | union or removal | M8 |
| `*` | product of two numbers | the product. Two unknown factors make the formula nonlinear, which the solver decides for decimals and may answer "could not tell" for whole numbers |
| `/` | `BigDecimal.divide` rounded to 16 significant digits (`MathContext.DECIMAL64`); an `ArithmeticException` when the divisor is zero | **M1**, since the rounding is not exact arithmetic: `1 / 3 * 3 == 1` is false under `eval` and true over rationals |
| `%` | `BigDecimal.remainder`, keeping the sign of the left; throws on zero | **M1** |
| `+`, `-`, `*`, `/` with an extension value | the type's declared operator table | **M14** |
| `in [a, b]` | false when the left is absent; otherwise whether it equals some item (`valueEquals`, with no reading of constants) | present, and equal to one of the items |
| `in` a collection of records or values | membership by identity or by value | **M8** |
| `contains`, `starts with`, `ends with` on texts | Kotlin's `contains`, `startsWith`, `endsWith`; false when either side is absent | the string theory's `contains`, `prefixof`, `suffixof`, both sides present |
| `contains` on a `many` of values | membership | **M8** |
| `like`, `matches` | a pattern match | **M2** |
| `is none`, `is some` | whether the value is absent | the presence, negated or not |
| `is empty`, `is not empty` on a text | absent, or nothing but whitespace by `String.isBlank` | absent, or every character one of those `Character.isWhitespace` accepts, as a regular expression over those characters |
| `is empty`, `is not empty` on a collection | the collection's size is zero | **M8** |
| `is <Refinement>` | false when the subject is not a record; otherwise membership | present, and the membership formula on that record |
| `is held` | some record that still exists points at it through a required reference | **M3** |
| membership of a record in a refinement | the record's shape is one of the refinement's bases and the refinement's condition holds on it, then its `where` | the same, the condition translated on that record. A shape name is the record's shape |
| `RefAnd`, `RefOr`, `RefNot` | conjunction, disjunction, negation of memberships | the same |
| `ExistsExpr`, `exists Shape for x` | false when `x` is absent; otherwise whether a record of the shape points at `x` | **M4** |
| `ExistsExpr`, `exists (collection)` | whether some combination passes the `where` | **M4** |
| `AggCall` `count` | the number of combinations or values | **M5**, with the facts that it is whole and not negative |
| `AggCall` `sum` | the sum; no time for an empty `many duration`; the type's own sum for an extension type | **M6** |
| `AggCall` `latest`, `first` | the record with the greatest or least ordering values; absent over nothing; throws on a tie | **M7**, a record unknown whose fields are then read as any record's are |
| `SingularFor`, `(Shape for x)` | the one record pointing at `x`, absent when none, a throw when two | **M7** |
| `Access`, `latest(...).field` | the target, then each member; absent once a step is absent | the target's formula, then each member as for a path |
| `SetExpr`, `(Shape where p)` | a collection | **M8** |
| `WalkExpr` | records reached by following a relationship | **M9** |
| `ShapeForSource` | a throw: it is a collection source, not a value | an unknown; it only appears inside M4 to M8 |
| `lowercase`, `uppercase`, `trim` | Kotlin's own, by Unicode case rules | **M10** |
| `length` | the text's length in UTF-16 units | **M13**, since the solver counts code points |
| `abs` | the absolute value of a number or a duration | if-then-else on the sign |
| `year`, `month`, `day`, `dayOfWeek`, `hour`, `minute` | a part of the calendar date or time of day, a `DateTime` read in the system's zone | **M11** |
| `weeks`, `days`, `hours`, `minutes`, `seconds` | the whole units, cut toward zero | the seconds divided by the unit, cut toward zero |
| `weeksStarted`, `daysStarted`, `hoursStarted`, `minutesStarted` | the whole units plus the sign of what is left | the same |
| `max`, `min` of two or more values | the greatest or least; absent when any argument is absent | if-then-else over the arguments; absent when any is |
| `max`, `min` of a `many` | the greatest or least value, absent when empty | **M8** |
| `number`, `date`, `datetime`, `regex` | a text read as another type, absent when it is not one | **M12** |
| the reading function of a type declared by its words, `role(value)` | the word when the text is one, absent otherwise | the text when it is one of the words, absent otherwise |
| a function an extension library registers | its Kotlin | **M14** |
| any argument absent, any function | absent, without calling the body | absent |

**The truth of a condition.** `truthy` in `eval` reads an absent value as false and throws on anything but a boolean. The formula of a condition is "present and true".

**The marks.** M1 division and remainder. M2 a text pattern, `like` or `matches`. M3 `is held`. M4 `exists`. M5 `count`. M6 `sum`. M7 a selected record: `latest`, `first`, a key lookup, `(Shape for x)`. M8 a collection read as a value: an inverse, a stored `many`, `(Shape where p)`, `empty`, and `in`, `contains`, `is empty`, `==`, `+`, `-`, `max`, `min` over one. M9 a walk. M10 a change of case or a trim. M11 a part of the calendar or the clock. M12 a text read as another type. M13 an ordering of texts or of `bytes`, or the length of a text. M14 anything an extension type or an extension function computes. M15 a captured value. M16 a text with a piece that is not a text. M17 a record supplied by the query API. M18 the shape of a record whose static type is a union of shapes (Reference §9), which the translation does not know, so a test of its shape is an unknown.

#### What Stage 3 built and found, 2026-11-29

Built on the branch; nothing in the validator calls the translation yet, and the examples were not run.

- **The translation** is `compiler/src/main/kotlin/velle/translation/ExpressionTranslation.kt`, with the values of the table in `Terms.kt` and the marks in `Unknowns.kt`. Its `translate` is one `when` over the sealed `Expr` with no `else`, so a form added to `Ast.kt` later does not compile until it has a case. `membership` reads a rule's or a refinement's condition as `memberOfRefExpr` does.
- **The question and its answer** are `ConditionQuestions.canAllHold` in `ConditionQuestion.kt`: proven (the solver answered "never"), shown wrong (an example the evaluator confirms), or not proven (the solver could not tell, the example ran through unknowns and the evaluator did not confirm it, or it holds a value no field can hold). A confirmed example is shown wrong even when the formulas ran through an unknown, since the evaluator ran it on real records; `ConditionQuestionsTest` pins each outcome.
- **The replay** is `Replay.kt`: the example's records are made in a system of their own, with the clock at the example's moment and a zone that gives the example's `today`, and every condition is read by `eval`. A disagreement through no unknown is a fault in Velle, `NotProvenReason.FaultInVelle`, with the message pinned by `ConditionQuestionsTest` ("an example the evaluator disagrees with, through no unknown, is a fault in Velle with its own message"). Nothing prints it yet.
- **The comparison with `eval`** is `TranslationMatchesEvalTest`, in the fast suite: 5,000 expressions at random from every unmarked form, over a spec with a field of each type, absent values among them, run through `eval` and asked of the solver with the values fixed. It takes about 3 seconds, fails when any unmarked form was never built, prints its seed, and takes another as `VELLE_TRANSLATION_SEED`. Where `eval` throws, it requires that the translation wrote an unknown; it did for all 603 such expressions of the fixed seed. Seeds 1 to 6 also pass. Its first runs found four faults in the translation, each fixed: a constant beside a value of another type is read as that type only when both are present; a choice between records of two shapes stays a record; an unknown of no known type in a branch not taken no longer spoils the other branch; and a throw is written as an unknown only where its guard is not plainly true.
- **The counts and the pairs** come from `CorpusConditionsTest`, in the fast suite, about 3 seconds. It reads every spec under `examples/`, whether or not it validates, and the 56 survey files that validate, each spec asked of a solver of its own as a compile would ask it.

**How much of real specs runs through a marked form.** Of the 72 files, 102 of 216 rule conditions, 188 of 256 refinement conditions, and 89 of 152 prohibitions run through at least one marked form, counting a refinement a condition names. `exists` (M4) is by far the commonest: 79 rule conditions, 119 refinement conditions, 27 prohibitions. Next are `count` (M5: 19, 35, 46; most of the 46 are the count prohibition a key stands for), `sum` (M6: 18, 22, 2), and a collection read as a value (M8: 18, 41, 5). The rest are few: a division (M1) 2 and 3, a text ordering or length (M13) 0, 2, 1, an extension type (M14) 2, 3, 2, a captured value (M15) 1, 1, 0, `is held` (M3) 3, 1, 6, a selected record (M7) 5, 9, 8, a text read as another type (M12) 0, 0, 2, a walk (M9) 0, 0, 2, a record of a union (M18) 0, 5, 2. Per file, as "conditions through a marked form of all conditions":

| File | Rule conditions | Refinement conditions | Prohibitions | Marks met |
|---|---|---|---|---|
| `examples/batches/batches.velle` | 1 of 1 | 4 of 5 | 4 of 6 | M4, M5, M6, M8, M9, M18 |
| `examples/billing/billing.velle` | 6 of 11 | 8 of 8 | 2 of 3 | M4, M6, M14 |
| `examples/bookings/bookings.velle` | 1 of 3 | 3 of 3 | 3 of 3 | M4, M5 |
| `examples/enrollment/enrollment.velle` | 0 of 6 | 3 of 5 | 0 of 1 | M5, M8 |
| `examples/gallery/gallery.velle` | 1 of 2 | 5 of 8 | 1 of 2 | M5, M13, M18 |
| `examples/loyalty/loyalty.velle` | 2 of 7 | 1 of 3 | 0 of 2 | M4 |
| `examples/membership/membership.velle` | 7 of 21 | 11 of 18 | 1 of 4 | M4, M5 |
| `examples/moderation/moderation.velle` | 1 of 11 | 0 of 4 | 2 of 3 | M3, M4 |
| `examples/orders/orders.velle` | 0 of 5 | 2 of 3 | 3 of 4 | M4, M5, M13 |
| `examples/partition-drift/partition_drift.velle` | 2 of 10 | 3 of 8 | 0 of 0 | M4 |
| `examples/payments/payments.velle` | 13 of 19 | 24 of 27 | 0 of 2 | M4, M5, M6, M7, M8 |
| `examples/peptides/peptides.velle` | 23 of 25 | 44 of 46 | 8 of 19 | M1, M4, M5, M6, M7, M8 |
| `examples/pharmacy/pharmacy.velle` | 27 of 38 | 43 of 55 | 12 of 39 | M4, M5, M6, M7, M8, M15 |
| `examples/platelayout/platelayout.velle` | 0 of 1 | 0 of 0 | 3 of 4 | M5 |
| `examples/shipping/shipping.velle` | 0 of 0 | 2 of 2 | 1 of 1 | M4 |
| `examples/vendors/vendors.velle` | 1 of 4 | 0 of 2 | 3 of 6 | M4, M5 |
| `working-docs/examples/survey/02-lookup-recursion-stored-accepted.velle` | 0 of 0 | 0 of 0 | 2 of 2 | M5, M8, M9 |
| `working-docs/examples/survey/03-assigned-field-workaround.velle` | 1 of 1 | 1 of 1 | 1 of 1 | M4, M7 |
| `working-docs/examples/survey/04-transient-field.velle` | 0 of 1 | 0 of 0 | 2 of 2 | M4, M5 |
| `working-docs/examples/survey/04-transient-with-parts.velle` | 0 of 1 | 0 of 0 | 1 of 1 | M5 |
| `working-docs/examples/survey/05-text-as-number-function.velle` | 0 of 0 | 0 of 0 | 2 of 2 | M4, M7, M12 |
| `working-docs/examples/survey/05-text-as-number-workaround.velle` | 0 of 0 | 0 of 0 | 4 of 4 | M4, M7 |
| `working-docs/examples/survey/09-lookup-in-never-no-writer.velle` | 0 of 0 | 0 of 0 | 3 of 3 | M4, M5 |
| `working-docs/examples/survey/09-lookup-in-rule-after-commit.velle` | 1 of 1 | 1 of 1 | 1 of 1 | M4, M5 |
| `working-docs/examples/survey/09-lookup-in-rule-first.velle` | 1 of 1 | 1 of 1 | 2 of 2 | M4, M5 |
| `working-docs/examples/survey/09-lookup-in-rule-guarded-no-never.velle` | 1 of 1 | 1 of 1 | 1 of 1 | M4, M5 |
| `working-docs/examples/survey/09-lookup-in-rule-never-unpaired-guarded.velle` | 1 of 1 | 1 of 1 | 2 of 2 | M4, M5 |
| `working-docs/examples/survey/09-lookup-in-rule-never-unpaired.velle` | 1 of 1 | 1 of 1 | 2 of 2 | M4, M5 |
| `working-docs/examples/survey/09-lookup-in-rule-no-existence.velle` | 1 of 1 | 1 of 1 | 1 of 1 | M4, M5 |
| `working-docs/examples/survey/11-optional-key.velle` | 1 of 1 | 1 of 1 | 2 of 2 | M4, M5 |
| `working-docs/examples/survey/14-presence-through-path.velle` | 0 of 0 | 0 of 0 | 1 of 1 | M5 |
| `working-docs/examples/survey/16-enumeration-declared.velle` | 0 of 0 | 0 of 1 | 2 of 2 | M4, M5, M7 |
| `working-docs/examples/survey/16-enumeration-per-word-answers.velle` | 0 of 2 | 0 of 0 | 1 of 1 | M5 |
| `working-docs/examples/survey/17-shared-field-inverted-workaround.velle` | 0 of 1 | 0 of 1 | 1 of 1 | M5 |
| `working-docs/examples/survey/17-shared-field-is-direct.velle` | 0 of 2 | 0 of 3 | 2 of 2 | M5 |
| `working-docs/examples/survey/17-shared-field-per-shape-workaround.velle` | 0 of 2 | 0 of 3 | 1 of 1 | M5 |
| `working-docs/examples/survey/17-shared-field-union-branch-workaround.velle` | 0 of 1 | 0 of 1 | 1 of 1 | M5 |
| `working-docs/examples/survey/18-presence-optional-comparison.velle` | 0 of 0 | 0 of 0 | 1 of 1 | M8 |
| `working-docs/examples/survey/24-delete-and-hand-over-one-request.velle` | 0 of 1 | 0 of 0 | 1 of 1 | M3 |
| `working-docs/examples/survey/24-delete-and-point-at-one-rule-accepted.velle` | 0 of 1 | 0 of 0 | 1 of 1 | M3 |
| `working-docs/examples/survey/24-delete-pointed-at-condition.velle` | 2 of 2 | 0 of 0 | 0 of 0 | M3 |
| `working-docs/examples/survey/24-delete-pointed-at-never.velle` | 0 of 1 | 0 of 0 | 1 of 1 | M3 |
| `working-docs/examples/survey/24-delete-pointed-at-refinement.velle` | 1 of 1 | 1 of 1 | 1 of 1 | M3 |
| `working-docs/examples/survey/33-positive-payment-enters-overdue-accepted.velle` | 0 of 0 | 2 of 2 | 0 of 1 | M6 |
| `working-docs/examples/survey/40-nested-this-message-workaround.velle` | 0 of 0 | 2 of 2 | 0 of 0 | M4 |
| `working-docs/examples/survey/41-act-called-request-accepted.velle` | 0 of 0 | 0 of 0 | 1 of 1 | M5 |
| `working-docs/examples/survey/43-advisory-names-oq-tag-accepted.velle` | 1 of 3 | 1 of 2 | 0 of 0 | M4 |
| `working-docs/examples/survey/46-unique-field-contention-line-accepted.velle` | 0 of 0 | 0 of 0 | 1 of 1 | M5 |
| `working-docs/examples/survey/62-compare-time-field-of-this-accepted.velle` | 0 of 0 | 1 of 1 | 0 of 0 | M4 |
| `working-docs/examples/survey/64-answer-chain-workaround.velle` | 0 of 2 | 6 of 6 | 2 of 2 | M4, M5, M7 |
| `working-docs/examples/survey/65-ask-answer-silence-taken-three-times.velle` | 4 of 6 | 14 of 16 | 2 of 2 | M4, M5 |
| `working-docs/examples/survey/65-for-over-union-of-takers-workaround.velle` | 1 of 3 | 0 of 4 | 0 of 0 | M4 |

The other 20 survey files that validate run through no marked form: `04-transient-branch-fields.velle`, `04-transient-variants-one-list.velle`, `04-transient-variants-read-batch.velle`, `12-declared-type-decimal-in-integer-accepted.velle`, `18-presence-or-right-side.velle`, `19-template-that-is-data.velle`, `20-part-kind-rules-workaround.velle`, `21-first-into-required-guarded.velle`, `21-first-into-required-qdot.velle`, `21-max-into-required-guarded.velle`, `22-initially-later-field.velle`, `22-initially-own-collection.velle`, `22-initially-own-shape.velle`, `22-initially-selection-guarded.velle`, `22-initially-selection-in-from-workaround.velle`, `27-guard-not-flag-workaround.velle`, `44-describe-tautology-and-boolean-accepted.velle`, `45-example-test-skips-boundary-accepted.velle`, `46-unique-field-contention-line-before.velle`, `67-exclusive-comparisons-workaround.velle`.

**The pairs of rules.** The 72 files hold 137 pairs of rules whose conditions are over one base shape, and 1,485 pairs over two bases or a union, which are not asked, since no one record is of two shapes. Of the 137:

- 34 are proven exclusive.
- 39 are shown to hold together, each with an example the evaluator confirmed.
- 64 are not proven, all through unknowns: through `exists` (M4) in all 64, `count` (M5) in 25, `sum` (M6) in 17, a collection (M8) in 13, a captured value (M15) in 6, a selected record (M7) in 5, an extension type (M14) in 2, and a possible throw in 5. The solver never ran out of steps, every example could be built, and no fault in Velle was found.
- Which of "shown" and "not proven" a pair through an unknown gets depends on which example the solver picks: an example that sets an `exists` to false can be confirmed, one that sets it to true cannot. One pair moved between the two when the questions before it were asked of the same solver. Each spec asked of a fresh solver gets the same answers in the same steps twice (`CorpusConditionsTest`, "every spec gets the same answers in the same steps twice").

**The solver and today's `provablyDisjoint`.** Today's code calls 24 of the 137 pairs disjoint, and the solver proves every one of them. The first run did not: `ReserveStock` and `ReleaseStockOnExhaustion` in `examples/payments/payments.velle` read `exists StockReservation for this` once on `Order` and once inside `ExhaustedOrder`, and the translation keyed the unknown by the scope it was read in, so the two were two unknowns. It now keys by the base shape when the scope declares no names of its own, and `ConditionQuestionsTest` pins the case ("exists read on a shape and inside a refinement of it is one unknown"). The solver also proves 10 pairs exclusive that today's code does not:

- `examples/billing/billing.velle`: `RemindOverdue` and `NoteUnarchival`. `NoteUnarchival` fires on `leaving ArchivedInvoice`, so its condition is the state it leaves; what Stage 4 asks for a `leaving` rule is its own question.
- `examples/membership/membership.velle`: `TrackLowestBalance` and `RestoreService`, `RestoreService` and `OpenDelinquencyEpisode`, `RestoreService` and `CloseDelinquencyEpisode`.
- `examples/moderation/moderation.velle`: `NoteDiscard` and `SweepOrphanedDrafts`.
- `examples/payments/payments.velle`: `ShipOrder` and `RemindPayment`, `ShipOrder` and `OpenDunningEpisode`, `NoteSettlementReversal` and `RemindPayment`, `NoteSettlementReversal` and `OpenDunningEpisode`.
- `working-docs/examples/survey/16-enumeration-per-word-answers.velle`: `RecordApproval` (`outcome == "approved"`) and `RecordFailure` (`outcome in ["declined", "error"]`).

**The step limit stays at 200,000 steps** (`Solver.STEP_LIMIT`). The hardest pairwise question took 2,586 steps (`AlertAllergy` and `QueueAutoRefill` in `examples/pharmacy/pharmacy.velle`). The question Stage 4 will ask for V18, "can a record meet none of these rules?", was asked for each of the 39 bases with two rules or more, and the hardest took 4,033 steps (the 8 rules over `Order` in `examples/payments/payments.velle`). The limit is about 50 times the hardest, which leaves room for Stage 5's questions about rule bodies, and `CorpusConditionsTest` fails when any question takes a tenth of the limit or more, so a harder spec is seen before it reaches the limit. Z3 reports one running count of steps for every question asked of one solver, so `RunningSolver.ask` gives each question the growth of the count.

**What `eval` does that the Reference does not say.** Each is an open question of its own, needing Dave's decision.

- OQ266: a `Date` moved by a duration in any unit but days or weeks throws, and a stored duration keeps the unit it was written in or read back in, so `72 hours` throws where `3 days` does not.
- OQ267: `-total` on a `Money` passes the validator and throws in `eval`.
- OQ268: `/` rounds to 16 significant digits, and a zero divisor throws Java's `ArithmeticException`.

Two more are not faults but are worth knowing. `not (amount > 100)` and `amount <= 100` differ when `amount` is absent: the first holds, the second does not, as Reference §10 says. And a derived field of a type declared by its words, `status: Status = if ... then "paid" else ...` in `examples/billing/billing.velle`, holds a plain text, where a stored one holds the type's value; `eval` compares the two as equal, and so does the translation.

**Stage 4. Comparing conditions (D1, stage one).**

- One function asks the solver whether two conditions can hold together. `provablyDisjoint` in `RuleDisjointness.kt`, `areComplements` in `DeleteScope.kt`, and `complementary` in `StateFlowGen.kt` are replaced by it and deleted.
- V18 asks the solver whether a set of conditions covers every act. This is the engine OQ54 waits on. OQ54's D1 and its `states of` section are not part of this build.
- The report of every file whose answer changed, as below, and Dave's rulings carried out.
- `checks.md`: V9 says the engine is an SMT solver and what the translation covers. Each entry that says "syntactic complement" says what the solver decides. `GLOSSARY.md` gains "SMT solver" and "translation".
- `working-docs/examples/survey/67-exclusive-comparisons-refused.velle` and its workaround become a test in `compiler/src/test/kotlin/velle/` and leave the survey folder.

#### Stage 4: specs whose answer changed

No spec went from valid to refused, so there is nothing for Dave to rule on from Stage 4 and no decision section for it. The comparison is `tools/compare-answers`, which builds the skill's jar from `main` in a temporary worktree and from the branch, validates every file under `examples/` and `working-docs/examples/survey/` with each, and prints each file whose output differs. Run on 2026-11-29 against commit `7e7a951b` of the branch:

- **Refused before, valid now: 2 files.**
  - `working-docs/examples/survey/64-answer-chain-refused.velle`, refused before by V18. Its answers cover every request, which the comparison by spelling did not see.
  - `working-docs/examples/survey/67-exclusive-comparisons-refused.velle`, refused before by V1 for `LargeOrder` (`amount > 100`) and `SmallOrder` (`amount <= 100`). It is removed with its workaround, and `ComparingConditionsTest` holds the three spellings, each asserted to validate.
- **Valid before, refused now, with an example: none.**
- **Valid before, not proven now: none.**
- **Refused both times, with another message: 2 files.**
  - `working-docs/examples/survey/17-shared-field-transient-union-refused.velle` loses its two V18 messages, for `RenameEntry` and `MoveEntry`: the rule over the union `EntryChange` answers both. It is still refused by V17 and F1.
  - `working-docs/examples/survey/20-part-kind-rules-refused.velle` has the new V18 text, "an Upload can arrive that no rule or 'never' answers ...".
- **Every file under `examples/`** gives the same output both times.

**The diagrams.** Of the examples, `examples/billing/billing.velle` and `examples/bookings/bookings.velle` write diagrams. Bookings' are unchanged. Billing's change in three places:

- The state-flow diagram of `Invoice` draws `PaidInvoice` (`total > 0 and balance <= 0`) and `OverdueInvoice` (`balance > 0 and due < today`) as two axes of their own, where `main` drew them as one. `balance` is `Money`, and the translation does not order two values of an extension type (M14), so the solver does not prove the two apart. The comparison by spelling took `balance <= 0` and `balance > 0` as opposites whatever the type. OQ269 translates the ordering of an `Ordered` extension type; see the next paragraph.
- **OQ269 is built on this branch, 2026-11-29, and its line in `working-docs/QUESTIONS.md` retires with OQ257's merge.** The ordering of two values of an extension type that declares itself `Ordered` (`velle.ext.Ordered`) is translated as an order over each value's whole-number code (`orderedExtensionValues` in `compiler/src/main/kotlin/velle/translation/ExpressionTranslation.kt`), and a constant of the type, such as the `0` of `balance <= 0`, is read through the type's own literal reader and placed below, above, or at every other constant of the question by the type's own ordering (`opaqueConstant`). This is sound because `checks.md` E2 makes a type's `equal` agree with its ordering, and any finite set of values of a total order can be numbered in order. Nothing names `Money`. `StateFlowGenTest` is back to one axis, "**PaidInvoice / OverdueInvoice**", as on `main`. `ComparingConditionsTest` holds the V1 pair over `velle.test.Price` (a test extension type that declares an order) written `amount <= 100` and `amount <= 99.99`, both valid, and `amount > 50`, still refused. `TranslationMatchesEvalTest` gains two `Price` fields and the ordering of a `Price` against another and against a number constant, and fails if the generator built none; with `<=` translated as `<` it finds 2 disagreements in the fixed seed.
- The sentence under the `ChangeDueDate` choice reads "The two guards exclude each other and between them cover every ChangeDueDate, so every ChangeDueDate takes exactly one branch: each request gets a decision."
- The rule graph's edge reads "yes — exactly one branch, the guards exclude each other and cover every ChangeDueDate".

**The time it takes.** Measured on 2026-11-29 on Dave's machine:

- `./gradlew :compiler:cleanTest :compiler:test`: 19 s before, at commit `9a4bba24`, and 37 s after, each the second of two runs. 27 of the 1,437 tests are new. The rest is spread over every test that validates a spec, since each now asks the solver.
- `java -jar velle.jar validate examples/pharmacy/pharmacy.velle`: 0.54 s before, 1.75 s after. About 0.6 s of it is the solver's first start in the process, measured in Stage 3; the rest is the questions.
- `java -jar velle.jar validate examples/peptides/peptides.velle`: 0.44 s before, 1.37 s after.

**Stage 5. What a rule's body does (D1, stage two).** One check at a time, each with its own report.

- Translate OQ53's V25 exhibit and its V29 exhibit by hand first, and record in this file whether the solver answers each.
- `compiler/src/main/kotlin/velle/validation/`: the translation of a rule body, one case per `BodyItem`, with what a commit, a creation, a deletion, and the clock do to the records. Stage 1's test is its check, since the comparison with `eval` cannot cover a formula about every record.
- V2, V4, and V16: the guard recognizer in `GuardChecks.kt` is replaced by "can the trigger still hold after the body ran?". `27-guard-field-absent-refused.velle` becomes a test and leaves the survey folder. OQ177 is answered by this.
- V10, V26, and V29: the refusals by shape in `NeverObligationCheck.kt` and `NeverInductionChecks.kt` are replaced by "the `never` held before, the rule fired; can it be broken after?". `68-never-over-sum-refused.velle` becomes a test of whichever answer the solver gives.
- V12: `creationGuarded` and `changedWitnessReason` in `SingularProofCheck.kt` are replaced by "can two records match after any rule fired?".
- `checks.md`: each moved check's entry says what is asked of the solver and what is refused as not proven. `evaluation.md` and the Reference are not changed, since no meaning changes.
- The settled row for OQ257, and a tagged line for each item of OQ53 and for OQ81 that the build did or did not answer.

#### Stage 5: two exhibits translated by hand, 2026-11-29

The solver answers both, and the second answer is that the spec as written can break its prohibition. Each formula is SMT-LIB text in `compiler/src/test/kotlin/velle/solver/HandTranslatedExhibitsTest.kt`, asked through `RunningSolver.ask`; the test pins each answer. A record is a whole number, a field is a function from it the solver chooses, and a date is a whole number of days.

**V25, the 90-day delete against the 3-day guard** (OQ53, "V25"). `rule RemindOverdue` fires while `not exists (Reminder where invoice == this and sentOn > today - 3 days)`, and `rule PruneOldReminders` deletes a Reminder `r` with `sentOn < today - 90 days`.

```
(declare-fun inStoreBefore (Int) Bool)            ; which records are in the store before the delete
(declare-fun invoice (Int) Int)                   ; Reminder.invoice
(declare-fun sentOn (Int) Int)                    ; Reminder.sentOn, in days
(declare-const r Int)                             ; the Reminder the prune deletes
(declare-const i Int)                             ; any Invoice
(declare-const pruneDay Int)                      ; `today` when the prune runs
(declare-const guardDay Int)                      ; `today` when the guard is read again
(define-fun inStoreAfter ((m Int)) Bool (and (inStoreBefore m) (not (= m r))))
(define-fun meetsGuardFilter ((m Int) (day Int)) Bool (and (= (invoice m) i) (> (sentOn m) (- day 3))))
(assert (inStoreBefore r))
(assert (< (sentOn r) (- pruneDay 90)))           ; the prune's condition held for r
(assert (>= guardDay pruneDay))                   ; the guard is read on the same day or later
(assert (exists ((m Int)) (and (inStoreBefore m) (meetsGuardFilter m guardDay))))       ; the guard was false
(assert (not (exists ((m Int)) (and (inStoreAfter m) (meetsGuardFilter m guardDay)))))  ; and is true after
```

The solver answers "never" in 1,610 steps. What it took: the `exists` written as what it is, a quantifier over the records in the store, and the store after a delete written as the store before less the deleted record. No fact about the window was added; the solver finds that `r` cannot meet both `sentOn > guardDay - 3` and `sentOn < pruneDay - 90` with `guardDay >= pruneDay`. The two days are two unknowns because the guard is read on a later tick than the delete, which is what V25 asks about.

**V29, the return to stock** (OQ53, "V29, V10, V26", cut down to `working-docs/examples/survey/68-never-over-sum-refused.velle`). `onHand = received - sum(fills, quantity) + sum(returns, quantity)`, `never (StockLot where onHand < 0)`, and `rule ReturnUncollected` creates `Return from { lot: lot, fill: this, quantity: quantity }`.

```
(declare-fun received (Int) Int)                  ; StockLot.received
(declare-fun fillSumBefore (Int) Int)             ; sum(fills, quantity) of each lot, an unknown (M6)
(declare-fun returnSumBefore (Int) Int)           ; sum(returns, quantity) of each lot, an unknown (M6)
(declare-fun lotOfFill (Int) Int)                 ; Fill.lot
(declare-fun quantityOfFill (Int) Int)            ; Fill.quantity
(declare-const f Int)                             ; the Fill the rule fires for
(declare-const l Int)                             ; any StockLot
(define-fun returnQuantity () Int (quantityOfFill f))   ; the created Return's quantity: quantity
(define-fun returnLot () Int (lotOfFill f))             ; the created Return's lot: lot
(define-fun returnSumAfter ((lot Int)) Int (+ (returnSumBefore lot) (ite (= lot returnLot) returnQuantity 0)))
(define-fun onHandBefore ((lot Int)) Int (+ (- (received lot) (fillSumBefore lot)) (returnSumBefore lot)))
(define-fun onHandAfter ((lot Int)) Int (+ (- (received lot) (fillSumBefore lot)) (returnSumAfter lot)))
(assert (>= (onHandBefore l) 0))                  ; the prohibition held for l before
(assert (< (onHandAfter l) 0))                    ; and is broken after
```

The solver answers "can hold" in 456 steps: a Fill of negative quantity is returned, and its Return lowers the lot's balance. The survey file declares no bound on `Fill.quantity`, so the comment in it, "The return can only raise the balance", is not true of the spec as written. With `(assert (>= returnQuantity 0))` added, or `(assert (forall ((fill Int)) (>= (quantityOfFill fill) 0)))`, the stand-in for a prohibition `never (Fill where quantity < 0)`, it answers "never" (878 steps for the second). What it took: the one fact about adding a record to a sum, that the sum of a lot's `returns` after the body is the sum before plus the created Return's quantity when the Return points at that lot and unchanged for every other lot, and that `sum(fills, quantity)` is unchanged because the body creates, deletes, and assigns no Fill. Both sums stay unknowns; only how each moves across the body is stated. Pharmacy's own spelling, `sum(fills where ConsumingFill, quantity)`, needs one more fact of the same kind: a record that leaves the filter of a sum takes its amount out of it.

**What this says about the body translation.** A time window needs nothing special: `today` read twice is two unknowns ordered in time, and the arithmetic does the rest. A sum needs a statement per body of how it moves, in terms of the records the body creates, deletes, and changes, and the sums before can stay unknown. A prohibition over records the body does not touch must be known to be unchanged, which is a statement over every record, as `exists` is.

#### The table of a rule body, written 2026-11-29 before the translation

**What the runtime does with a body**, read from `RuleFiring.fire` and `CommitProcessor.apply` in `compiler/src/main/kotlin/velle/`:

- Every statement reads the state before the body. `RuleFiring.execute` evaluates each value, target, and `from` block and adds a `Mutation` to a list; nothing is written until `CommitProcessor.apply` takes the whole list as one commit. So `this.a = 1` and then `this.b = a` gives `b` the old `a`.
- The mutations are applied in the order `orderedItems` gives (`BodyOrder.kt`: the body's order, with a creation named by `as` moved before the statements that read its name). Two writes of one field of one record leave the last one.
- A commit that writes a stored field of a record advances every `on update` timestamp of that record to `now`. A created record gets its `initially` values, computed before it joins its shape, and its timestamps set to `now`.
- A firing that fails commits nothing: a required field given an absent value (`FiringFailed` in `addCreation`), an assignment through an absent reference (`resolveTarget`), a delete of an absent record, or any `VelleRuntimeError` while the body is evaluated. A failed firing is not a firing that did its work, and `ProofsHoldAtRunTimeTest` counts only committed firings.
- The commit fires other rules, each a firing and a commit of its own. They are not part of this body.
- `today` and `now` are read once per commit (`Session.clock`), so they are the same before and after the body.

**The question V2, V4, V8, V16, and A4 ask.** For a rule, with `this` its subject: the rule's condition holds for `this` before the body; the body succeeded; `this` was not deleted by it; can the condition hold for `this` after the body? "Never" is proven: firing makes the record leave the condition, so it fires again only for a new entry. Shown wrong needs the solver's example to be confirmed by the runtime: the example's records are made, the body's mutations are applied with no other rule fired, and the condition is read again. Anything else is not proven.

**One case per body form** (`BodyItem` in `Ast.kt`). Values, targets, and `from` blocks are translated in the state before the body, at the rule's subject.

| Form | What it does to the state after |
|---|---|
| `target = value`, a plain path | the field of the record the target names is the value; the body succeeds only when that record is present. A value of a kind the field does not hold as written (a number into a `Money`, a text into a type declared by its words, a collection) is a fresh unknown of the field's type, since the runtime reads it through the field's type |
| `target = value` through a `many` (fan-out) or with a filtered left side | every record of any shape with a field of that name may have it written: the field is a fresh unknown where a fresh "written" unknown holds, and unchanged elsewhere |
| `Shape from { ... }` or `Shape for x`, outside a `for each` | one new record, named by a fresh number different from every record read before the body, with each given field the translated value, a field with an `initially` that reads no record (`today`, `now`, a constant) that value, any other `initially` a fresh unknown, every timestamp the commit's `now`, `for x` the one reference field whose type takes `x`'s shape, and any other field absent. The body succeeds only when every required field given is present |
| `for each ... { ... }` | the number of times it runs is not known. Every assignment inside is the fan-out row above. Every creation inside makes records of its shape that the solver knows nothing of. Every delete inside may delete any record |
| `delete this` | `this` is gone, so the question is not asked of it |
| `delete <path>` | the record the path names is gone; a field read through it afterwards is a fresh unknown |
| `then` | nothing; it orders statements and the commit is one |

**A field read after the body.** A stored field of record `r` is its value before, then, in the body's order, the value of each write whose target may be `r` (an if-then-else on the two numbers being equal), with a fresh unknown where `r` may be a deleted record. A field of a created record starts from its `from` block instead. An `on update` timestamp of a record the body writes is the commit's `now`. A derived field is its expression read after the body, so it follows the stored fields it reads.

**A marked form read after the body** (the marks of the table of expression forms):

| Form | Its value after the body |
|---|---|
| any marked form whose reads the body does not touch: no record created or deleted of a shape it ranges over, and no field written that it reads, by `ReadSummary` of `Model.collectExpr`, the summary the runtime itself uses to decide which commits can change a condition | its value before, the same unknown |
| `exists Shape for x`, `exists (Shape where p)` over one shape or refinement, and `is empty` or `is not empty`, `exists`, or `count` over an inverse collection, when the body only creates records of that shape outside a `for each`, and writes and deletes nothing the filter, the reference field, or `x` reads | `exists` and `is not empty`: its value before, or some created record meets the filter (the shape, the refinement's condition, the reference field pointing at the record, the `where` read on the created record with `this` the outer record). `is empty`: the negation. `count`: its value before plus one for each created record that meets the filter |
| any other marked form | a fresh unknown, sound because the solver may choose it freely |

What this leaves unknown: a `sum` changed by the body, a `count` or `exists` changed by a delete or by a write to a field its filter reads, every collection read as a value, a `latest` or `first` whose records change, a captured value, and anything a `for each` creates or writes.

#### Stage 5: the translation of a rule body, built 2026-11-29

The translation of a rule's body is built, and V2, V4, V8, V16, and A4 ask the solver of it. The recognizer of guards in `GuardChecks.kt` (`GuardAtom`, `guardAtoms`, `disarmed`, `setsFlagTrue`, `witnessShapes`, `disarmingAction`) and `deletesSubject` in `DeleteScope.kt` are deleted.

**The entry point.** `BodyTranslation(model, formulas).of(rule, base, scope)` in `compiler/src/main/kotlin/velle/translation/BodyTranslation.kt` takes a rule, the base shape of its subject, and the scope `RuleFiring.conditionScopeName` reads the body in, and gives a `TranslatedBody`:

- `subject`, the rule's record; `before` and `after`, two `ExpressionTranslation`s that translate any expression or condition in the state before and after the body (`translate`, `predicate`, `membership`), sharing one clock;
- `succeeded`, the conditions under which the body commits (every written record present, every required field given a present value);
- `subjectDeleted`, the condition under which the body deletes the subject;
- `facts`, the formulas that must be asserted with any question, and `unknownsMet`, every unknown either state met and every change of the body the translation does not follow.

A question is a list of formulas built from these, asked with `RunningSolver.ask(question + body.facts, wanted)`. The guard proof is `RuleBodyQuestions.staysInItsCondition` in `RuleBodyQuestions.kt`: the condition held for the subject before, the body succeeded, the subject was not deleted, and the condition holds after. A check reaches it through `ConditionProver.leavesItsCondition(rule)`, which asks each rule once of a fresh solver and keeps the answer. A condition over several base shapes, such as a shape several shapes take with `is`, is asked once per base, and is proven only when every base is.

**What it covers.** Every `BodyItem` form, one case each, as the table above says. A creation's given fields are read through the field's type as `CommitProcessor` reads them, so `kind: "allergy"` into a field of a word type is that word. A created record's timestamps, and the `on update` timestamps of a record the body writes, are the commit's `now`. `(Shape for x)` carries the one fact `evalSingularFor` makes true of it: when present, its reference field holds `x`.

**What it makes unknown.** A `sum` the body changes; a `count` or `exists` a delete or a write to a field its filter reads changes; every collection read as a value; a `latest` or `first` whose records change; a captured value; every write, creation, and delete inside a `for each`; a value stored in a field that does not hold it as written and is not a constant the field's type reads. Each is a fresh unknown, so a question through one is not proven, and the message names it.

**Which rules V2 asks of.** The proof does not depend on spelling, and which rules V2 holds to it still does: a rule that fires `after commit` or on a schedule, does not fire on `leaving`, and has a part of its condition written with `not`, the mark that the rule means to fire once per record. The deleted recognizer asked of a rule with a `not exists` or a `not <flag>` part, so no rule that V2 held before is let go. Of the rules under `examples/` that can fire again and have no `not` part, `compiler/src/test/kotlin/velle/GuardScopeTest.kt` lists four: `CountVisit` and `ScoreEngagement` in `examples/membership/membership.velle` and `SnapshotControlled` in `examples/pharmacy/pharmacy.velle` fire again by design, and the proof shows each wrong; `RestoreService` in `examples/membership/membership.velle` is proven. Holding every rule that can fire again to the proof would refuse the three. Which rules V2 should hold is D4, for Dave. V4 holds every `after commit` rule to the proof, whatever its spelling.

**The checks on it.** `compiler/src/test/kotlin/velle/translation/BodyTranslationMatchesRuntimeTest.kt` builds 150 small bodies and conditions at random (seed 20261129, printed), asks each the guard proof, and commits each body through the runtime on 40 random records when the answer is "proven": no proven body leaves a record in its condition. Every example the solver gives is replayed through the runtime before it is printed (`Replay.ofBody`). Changing the created record's filter to "always meets" in `StateAfterTheBody.combined` makes the test fail at case 55. `compiler/src/test/kotlin/velle/GuardProofTest.kt` pins each spelling of a guard, that a statement reads the state before the body, and the refusals with their examples.

#### Stage 5, the guard proof: specs whose answer changed

No spec went from valid to refused, so the guard proof asks no ruling of Dave about a spec. The comparison is `tools/compare-answers cb0fa61e`, the last commit before the guard proof, run on 2026-11-29 after the commit "the guard proof asked once per base shape"; the comparison against `main` lists, besides these, the changes of Stage 4, which "Stage 4: specs whose answer changed" reports.

- **Refused before, valid now: 1.** `working-docs/examples/survey/27-guard-field-absent-refused.velle`, refused before by V4 and V16. Its guard `appliedOn is none`, with the body setting `this.appliedOn = now`, is proven. The file is deleted and its spelling stands in `GuardProofTest`, "a field absent until the body sets it is a guard"; its workaround `27-guard-not-flag-workaround.velle`, valid before and after, is deleted with it (the `implement` skill, "Moving the survey examples"). This answers OQ177.
- **Valid before, refused now, with example values: 0.**
- **Valid before, not proven now: 0.** Two survey files were not proven by the first build and are proven since: `65-ask-answer-silence-taken-three-times.velle` and `65-for-over-union-of-takers-workaround.velle`, whose rules `GiveUpWaiting` and `TellOwner` have conditions over a shape several shapes take with `is`, and whose rule `Look` reads a created record's `timestamp on create`. The question is now asked once per base shape, and a created record's timestamps are the commit's `now`.
- **Message changed: 2 diagnostics specs.** `compiler/src/test/resources/diagnostics/V2-guard-never-made-false.velle` and `V2-guard-over-taken-shape-never-made-false.velle` draw V2 with an example in place of the action the deleted recognizer named ("its body must set 'applied' to true"). `V2-guard-not-proven.velle` is new. `wiki/Normative/diagnostics.md` is regenerated.

#### Stage 5: the never proofs, built 2026-11-29

V10, V26, and V29 ask the solver whether a rule's firing keeps a prohibition, through the translation of the rule's body. Each check still names the same firings it named before: V10 each rule that assigns a field a guarantee reads, V26 each rule that deletes a record of another shape a prohibition reads, V29 each rule that fires with nobody asking and creates a record a prohibition reads. Where each refused every such firing outright, it now refuses only the firings the solver does not prove. So no spec can go from valid to refused through these three checks. A refusal over a transient act that reads a field a rule assigns is refused as before.

**The question.** For a prohibition `never P` and a rule: no record met P before the body; the body succeeded; can a record meet P after it? It is asked once for a record that existed before (named `forbidden` in the question) and was not deleted by the body, and once for each record the body creates of a shape P is over. "Never" is proven. A rule whose condition is over several base shapes is asked once per base. The question is `NeverQuestions.keepsTheProhibition` in `compiler/src/main/kotlin/velle/translation/NeverQuestions.kt`, reached through `ConditionProver.keepsTheProhibition`, which asks each question of a fresh solver; the checks read it through `Validator.keepsTheProhibition` in `compiler/src/main/kotlin/velle/validation/NeverProofs.kt`.

**What may be taken as holding before the body, and why.** A prohibition may be used as a fact only where the runtime guarantees it holds at that firing. `FiringMoment` in `NeverQuestions.kt` names the two moments:

- A firing with nobody asking (a schedule's tick, or `after commit`). It is the first commit of a transaction of its own, from a stored state, with the rule's condition read again under the transaction's locks (`TickRunner.fireFor`, `Envelope.drainAfterQueue`). Every transaction that breaks a prohibition is rolled back (`Prohibitions.checkAtClose`, called from `Envelope.run`), so a stored state keeps every prohibition. The question takes every prohibition that is not a refusal and reads no clock as holding, and the rule's own condition, unless the rule fires on `leaving`.
- A firing inside a commit. It runs after other commits of its transaction, which no prohibition has been checked against yet, and after the other firings its commit chose, which run without their conditions read again (`CommitProcessor.apply`; `compiler/src/test/kotlin/velle/SiblingFiringsTest.kt`, the first test). The question takes as holding only the prohibitions no rule can move, which the runtime checks at the act's own commit (`Validator.doorNevers`), and the asked prohibition itself as the step of the induction. It does not take the rule's condition.
- A prohibition that reads the clock is not asked: the clock moves between two firings, and V30 refuses such a constraint anyway.

The prohibitions taken to hold are stated for every record the question names, over up to three rounds (`AssumedProhibitions`), so the solver may use one prohibition to prove another: `never (Deposit where amount <= 0)` lets it prove that adding a deposit's amount keeps `never (Account where balance < 0)` (`compiler/src/test/kotlin/velle/NeverProofTest.kt`, "a rule that only adds a positive amount keeps a balance that never goes below zero").

**How firings combine.** Each firing is asked alone. A firing with nobody asking starts from a state that keeps every prohibition, so a proof for each such firing is a proof for any order of them. Firings inside one commit are proven only through what the door guarantees and the prohibition itself; the transaction's end check stays the run-time backstop for those, as before.

**What the translation of a body gains** (`compiler/src/main/kotlin/velle/translation/BodyTranslation.kt` and `BodyReads.kt`):

- A sum the body only adds records to is the sum before plus, for each created record that meets its filter, that record's amount. This is exact: `CommitProcessor` adds each created record to the collection, and `evalAgg` adds its amount.
- A collection the body only deletes from shrinks: `exists` after holds only where it held before, `count` after is between zero and the count before, and each is unchanged when no deleted record was one of its records. The value after is otherwise a fresh unknown.
- A reference to a deleted record reads as absent afterwards, as `normalizeRead` makes it. The guard proof had this wrong, and the replay reported it as a fault in Velle; `NeverProofTest`, "a reference to a deleted record reads as absent afterwards", pins it.
- A record known to be one of a collection's records makes `exists` of it true and its `count` at least one.

What it still does not follow: a record leaving the filter of a sum, a walk, a count or `exists` over a refinement whose filter the body changes, anything a `for each` creates, and a sum the body takes records from.

**What was deleted, and what is kept.** The three checks had no hand-written proof to delete: each refused every firing in its scope. Each check's scope, the reading of which firings can change what a prohibition reads, is kept, since it is the check's claim and is not a proof. No proof the solver cannot make is kept beside it.

**The checks on it.** `compiler/src/test/kotlin/velle/translation/NeverTranslationMatchesRuntimeTest.kt` builds 400 small specs at random (seed 20261130, printed): a prohibition, a second one taken to hold, a condition, a body, and whether the rule fires on a schedule or on commit. For each the solver proves, it commits the body through the runtime on 40 random sets of records that every prohibition taken to hold allows, and fails when one is left in the forbidden state. Every example the solver gives is replayed the same way before it is printed (`Replay.ofProhibition`). Breaking the translation on purpose: a sum that ignores the created record's amount fails at case 4, and a delete that leaves `exists` and `count` unchanged fails at case 160.

#### Stage 5: V12 stays on the spelling

V12 is not moved to the solver, because a solver question about one creating rule is sound only at a firing with nobody asking. The one-record proof rests on each creating rule's condition, `not exists Refinement for this`, holding when the rule fires. A firing inside a commit runs without its condition read again: one commit that makes two `Payment`s fires `OpenAFlag` twice, and the account gets two flags though the first firing made the second's condition false (`SiblingFiringsTest`, "two firings of one rule chosen from one commit both run, though the first makes the second's condition false"). Asking the solver at a firing inside a commit, which may not take the condition, would refuse every commit-triggered creating rule V12 accepts today. Asking it with the condition taken would be no sounder than the spelling it replaced. `creationGuarded` and `changedWitnessReason` in `SingularProofCheck.kt` stay as they are, and OQ258's two rules are accepted as before (`SingularProofCreationGuardTest`).

What the solver would answer for OQ258: the at-most-one prohibition `never (Account where count(OpenDelinquencyFlag where account == this) > 1)`, asked of `OpenDelinquencyEpisode` and of `OpenOwingEpisode` at either moment, is not proven, since the count of open flags and the rule's `exists` test are unknowns the solver cannot relate (`SiblingFiringsTest`, the third test).

#### Stage 5, the never proofs and the one-record proof: specs whose answer changed

No spec changed from valid to refused or to not proven, so this build asks no ruling of Dave about a spec. The comparison is `tools/compare-answers a22ee5aa`, the commit before this work, run on 2026-11-29 after the commit "V12 stays the reading of the spelling".

- **Refused before, valid now: 0.**
- **Valid before, refused now, with example values: 0.**
- **Valid before, not proven now: 0.**
- **Message changed: 5 survey files.** Each is refused as before, and its message now says the rule may break the prohibition and names the reads the solver could not follow: `working-docs/examples/survey/03-assigned-field-refused.velle` (V10, `exists` and `first` over `Entry`), `09-lookup-in-never-writer-refused.velle` (V10, three prohibitions, each through a `count` or `exists` over `Field`), `66-teardown-never-exists-deleted-refused.velle` and `66-teardown-never-through-reference-refused.velle` (V26), and `68-never-over-sum-refused.velle` (V29, below).

The comparison against `main` lists the same five and three more, `17-shared-field-transient-union-refused.velle`, `20-part-kind-rules-refused.velle`, and `64-answer-chain-refused.velle`, whose V18 messages changed in commits before `a22ee5aa`; the comparison against `a22ee5aa` does not list them.

The diagnostics specs under `compiler/src/test/resources/diagnostics/`: `V10-never-reads-assigned-field.velle` is now `V10-guarantee-broken.velle`, `V26-delete-record-never-reads.velle` is now `V26-delete-not-proven.velle`, `V29-scheduled-rule-creates-forbidden-record.velle` is now `V29-firing-breaks-never.velle`, and `V10-guarantee-not-proven.velle`, `V26-delete-breaks-never.velle`, and `V29-firing-not-proven.velle` are new. `V2-guard-not-proven.velle` is now a `for each` body, since the guard proof now follows the sum it read. `wiki/Normative/diagnostics.md` is regenerated.

**Survey file 68.** As written it is not proven: nothing bounds `Fill.quantity`, so the solver finds a firing that lowers the balance. The sums before the body are values it chooses freely, so its example is not confirmed as records the runtime replays, and the message says "may break it" rather than "breaks it" (`NeverProofTest`, "the return to stock as written is not proven, since a fill of a negative quantity lowers the balance"). With `never (Fill where quantity < 0)` added it is proven (`NeverProofTest`, "the return to stock with every quantity zero or more is proven").

**Two tests changed their answer.** In `compiler/src/test/kotlin/velle/ValidatorTest.kt`, the V29 test "a guard the prover cannot see through does not discharge it" now validates, since a condition that the order has no shipment rules out a shipment of the cancelled order; it is renamed "a condition that the order has no shipment keeps the prohibition". The test "a refusal over a transient act binds no tick" loses the same condition part, so it still draws V29 from the constraint.

#### What this build answers in other OQs

- **OQ53, P4 (a creation whose only effect on a sum is in the safe direction).** Answered where the creation joins the sum: survey file 68 with the fill quantity bounded is proven (above). Not answered for pharmacy's spelling, where the return takes its fill out of the filter of the sum, `sum(fills where ConsumingFill, quantity)`: `NeverProofTest`, "a return to stock that takes a fill out of the consuming set is not proven, since a fill leaving a sum's filter is not followed".
- **OQ53, the two teardown deletes.** Not answered: both survey files stay refused by V26, not proven (`NeverProofTest`, "the two teardown deletes stay not proven").
- **OQ53, V10 over any rule-written field (S7, P5).** Answered: a guarantee over a field a rule assigns is proven rule by rule (`NeverProofTest`, the V10 tests). Survey files 03 and 09 stay refused, through `exists`, `first`, and `count` the solver does not follow.
- **OQ81 (a prohibition over a walk beside a rule that sets the relationship).** Not answered: the walk is not followed, so V10 refuses the rule as not proven (`NeverProofTest`, "a prohibition over a walk beside a rule that sets the relationship is not proven, since the walk is not followed"). Whether such a prohibition is enforced at the transaction end instead stays OQ81's decision.
- **OQ177 (a run-once guard that is a field going absent).** Answered by the guard proof earlier in Stage 5: `GuardProofTest`, "a field absent until the body sets it is a guard".

#### D4: the second question V2 asks, built 2026-11-29

V2 holds every rule that fires `after commit` or on a schedule and not on `leaving`, whatever its condition's spelling; `marksItselfGuarded` in `compiler/src/main/kotlin/velle/validation/GuardChecks.kt` is deleted. A rule passes when the first question, the guard proof, is proven, as before. When it is not, V2 asks the second question, `RuleBodyQuestions.changesWhenFiredAgain` in `compiler/src/main/kotlin/velle/translation/RuleBodyQuestions.kt`, reached through `ConditionProver.repeatsHarmlessly`.

**The claim it proves.** For a record `this` of the rule's base shape and any state S: the condition holds for `this` in S, the body succeeds in S and does not delete `this`, giving the state S1; the condition still holds for `this` in S1; then the body, fired again in S1 at the same moment, succeeds, creates no record, deletes no record, and leaves every stored field it writes, and every `on update` timestamp of each record it writes, as S1 has it, apart from fields declared `tolerates duplication` on the written shape. The question asks the negation, "can the second firing fail, create or delete a record, or change such a field?", and "never" is the proof. In words: firing the rule twice in a row, with nothing between, is firing it once, apart from the tolerated fields.

**How it is built.** `BodyTranslation.again(first)` translates the body a second time, one case per body form as `of` does, with every value, target, and `from` block read in the state the first firing left (`first.after`) and the state after it read in terms of that one. Two helpers let `StateAfterTheBody` read a state that is itself the state after a body: `ExpressionTranslation.storedFieldRead` and `markedFormRead`, which for the state as it is are exactly the reads used before. A change the translation does not follow in the second firing, anything a `for each` does or a write through a collection, makes the answer "not proven" without asking the solver. An example the solver gives is replayed by `Replay.ofRepeat`, which makes the records, fires the body through the runtime, checks the record still meets its condition, fires it again, and compares every stored field of every record that is still there, leaving out the tolerated fields; the change it finds is what the message names.

**Why it is sound.**

- The claim is over every state that meets the condition, not only the states the system reaches, so it applies again to S1: a third firing changes nothing either, and so on, by induction.
- The body has no conditional statement (`BodyItem` in `compiler/src/main/kotlin/velle/Ast.kt`), and every value it writes is computed from what it reads. A later firing in a state that agrees with S1 on everything the body reads, the clock included, writes what the second firing writes. A later firing after a commit or a clock change that changes what the body reads writes a value for the new state: that is the rule working on a new input, as `ScoreEngagement` recomputes the score after a new visit, and not a repeat.
- The second firing is at the same moment as the first. The claim says nothing about a body whose written value reads the clock at a later tick: `this.lastRun = today` passes and writes a later date each day. That is the field holding what the body says for that day, the same as a recompute. A clock that moves between the two firings would have to read every form whose value depends on the clock afresh in the second state, which the translation of a marked form, keyed by its text, does not; the same moment keeps every form the two firings read the same.
- A failed second firing counts as a change, since a rule refused at every tick reaches a human each time.
- The `on update` timestamps of the records the body writes are compared too. At the same moment they are equal whenever the first firing wrote the same records. At a later tick the runtime advances them at every write, even a write of the value already there, so `Member.lastChangedOn` in `examples/membership/membership.velle` moves every night through `ScoreEngagement`. That is not a business change V2 refuses, and whether a write of the same value should move the timestamp is opened as its own question (§6, "D4: what this build opened").

**What a harmless repeat is not.** It is not a rule that fires once. `isGuarded` reads only the first question, so V4, V8, V16, A4, and the claims the slow run checks (`compiler/src/test/kotlin/velle/proofrun/ProvenClaims.kt`) treat a rule that passes V2 by the second question as unguarded. `compiler/src/test/kotlin/velle/GuardScopeTest.kt` pins it: `ScoreEver`, which writes the 1 its own condition reads, passes V2 and is still refused by V16, and `ScoreEngagement` and `CountVisit` are not among the rules `ProvenClaims` says disarm themselves. V8 stays consistent without a change: a fold that a second firing changes passes V2 only through `tolerates duplication`, which V8 also accepts.

**The messages.** Each names what the second firing changes and the two ways out, in `compiler/src/test/resources/diagnostics/`: `V2-repeat-changes-a-field.velle` ("firing again changes 'Account.interest' from 1 to 2; ... or, if the business accepts the repeat, declare 'interest' with 'tolerates duplication'"), `V2-guard-never-made-false.velle` and `V2-guard-over-taken-shape-never-made-false.velle` ("firing again creates another Application"; the guard alone, since a record created again is not a field), `V2-repeat-fails.velle` ("firing again fails"), and `V2-guard-not-proven.velle` (not proven, naming what the compiler could not see through). The message for a second firing that deletes another record has no spec: a `delete` reaches only a static path (V23), and a path to a record that is still there after the first delete is not one I could write. V4's message for an `after commit` rule with no backup schedule no longer says "with a guard", since a rule that passes V2 by the second question has none; its two other messages are reached only by a `leaving` rule now, and their specs, `V4-after-commit-bare.velle` and `V4-after-commit-schedule-no-guard.velle`, are spelled with one. `wiki/Normative/diagnostics.md` is regenerated.

**The checks on it.** `compiler/src/test/kotlin/velle/translation/RepeatTranslationMatchesRuntimeTest.kt` builds 150 small bodies and conditions at random (seed 20261201, printed), with a field declared `tolerates duplication`, asks each the second question, and for each the solver proves fires the body twice through the runtime on 40 random sets of records: the state after the second firing must equal the state after the first, apart from the tolerated field. Its last run answered 101 proven, 27 shown wrong, 22 not proven. Walking the second firing in the state before the first, `Walk(first.before, ...)` in `BodyTranslation.again`, makes it fail at case 10, a body with `done = not done` proven harmless that the runtime flips again. `compiler/src/test/kotlin/velle/GuardProofTest.kt` pins the constant set every night, the score recomputed from a count, the tolerated field, a field added to again with its message, a creation with its example, a `for each` refused as not proven, the pharmacy guard, and the mirror pair `SuspendDelinquents` and `RestoreService`, each proven by the first question.

**What changed in the examples.** `SnapshotControlled` in `examples/pharmacy/pharmacy.velle` is written `when (Controlled where not exists (ControlledInventorySnapshot where drug == this and takenOn == today)) on Monthly`, which the snapshot it creates makes false for the rest of the day. `examples/pharmacy/output/src/test/kotlin/velle/PharmacyFlowTest.kt` expected four snapshots from two ticks on one day; it now expects two after the second tick that day, and four after a tick thirty days later. `CountVisit`, `ScoreEngagement`, and `RestoreService` in `examples/membership/membership.velle` pass unchanged (`GuardScopeTest`).

**Compiler tests changed.** Four test specs whose rule creates a record at every tick, and which are about something else, gain a `not exists ... for this` guard: two in `MovedReferenceRuntimeTest`, one in `SharedShapeTest`, and the nightly case of `NewRecordMovingOneWayTest`. `ForEachAssignmentTest`, "a block's running total draws the same check as a plain one", now compares the V8 messages alone, since V2 refuses both of its folds as well. `GuardProofTest`, "setting the flag back to false is refused with the record that stays", expects the new message.

#### D4: specs whose answer changed

The comparison is `tools/compare-answers 5842ccac`, the last commit before this build, run on 2026-11-29 after the commit "SnapshotControlled takes one snapshot a day". No file under `examples/` changed its answer. Three survey files did, each a daily `RemindOverdue` that creates a `Reminder` at every tick; D5 asks Dave how each is handled.

- **Refused before, valid now: 0.**
- **Valid before, refused now, with example values: 2.**
  - `working-docs/examples/survey/17-shared-field-is-direct.velle`, rule `RemindOverdue`: "for example a PlotInspection with due 1969-12-31 at 1970-01-01T00:00:00Z still meets its condition after the body runs, and firing again creates another Reminder". The way out that fits is a condition the body makes false; `tolerates duplication` does not apply to a created record.
  - `working-docs/examples/survey/17-shared-field-per-shape-workaround.velle`, rules `RemindOverdueVisit` and `RemindOverdueInspection`, the same example for a SiteVisit and a PlotInspection. The same way out.
- **Valid before, not proven now: 0.**
- **Message changed: 1.** `working-docs/examples/survey/17-shared-field-union-predicate-refused.velle`, refused by F1 before and now, draws V2 for `RemindOverdue` as well, with the same example.

#### D4: timings

Measured on 2026-11-29, one machine. `./gradlew :compiler:cleanTest :compiler:test`, with the test classes compiled beforehand: 52 seconds at `5842ccac`, 50 seconds after this build, which runs 1494 tests. `velle validate` of `examples/pharmacy/pharmacy.velle`, three runs each: 2.00, 1.97, and 1.98 seconds before, 2.01, 1.95, and 1.93 after. Of `examples/peptides/peptides.velle`: 1.49, 1.48, and 1.48 before, 1.52, 1.50, and 1.42 after. Each time includes starting the JVM; the jars are the two `tools/compare-answers 5842ccac` built, and both validated the spec with the guarded `SnapshotControlled`.

One more test spec outside the compiler changed: the weekly `OfferRenewal` of `stores/sql/src/testFixtures/kotlin/velle/sql/SqlStoreConformance.kt`, which made a `Renewal` every week, gains `not exists Renewal for this`.

#### D4: what this build opened

- OQ270, needing Dave's decision: whether a rule's write of the value a field already holds moves the record's `timestamp on update`. Today it does, so `ScoreEngagement` moves `Member.lastChangedOn` every night.

#### Stage 5: timings

Measured on 2026-11-29, one machine. `./gradlew :compiler:cleanTest :compiler:test`, with the test classes compiled beforehand: 51.3 seconds at `a22ee5aa`, 46.0 seconds after this build, which runs 1480 tests. `velle validate` of `examples/pharmacy/pharmacy.velle`, three runs each: 1.98, 1.89, and 2.25 seconds before, 2.02, 1.96, and 1.95 after. Of `examples/peptides/peptides.velle`: 1.51, 1.49, and 1.43 before, 1.38, 1.50, and 1.47 after. Each time includes starting the JVM; the jars are the two `tools/compare-answers a22ee5aa` built.

**B1. Is each stage merged on its own?** `tools/work finish` merges an OQ's branch once and gives the OQ back. Five stages on one branch would keep everything off `main` until the last check has moved, which could be weeks, and the hand-written code would change underneath it in the meantime (OQ255 is being built now). I recommended each stage as an OQ of its own, built and merged alone. The alternative was one long branch.

**Answered:** merge after all the stages are done (Dave, 2026-11-29). One branch, one merge. The reports of files whose answer changed still reach Dave stage by stage, on the branch, before the merge.

**A spec whose answer changes is ruled on by Dave** (his direction, §1). Each check moves to the solver on its own branch, and the hand-written code for that check is deleted on that branch. Before the branch is merged, every file under `examples/` and `working-docs/examples/survey/` is compiled both ways, and each file whose answer changed is reported to Dave with the check, the old answer, the new answer, and the solver's example values when it gave any. A change is one of three kinds:

- **Refused before, valid now.** The solver saw what the hand-written code could not. This is the purpose, and the report only lists it.
- **Valid before, refused now, with example values.** The solver shows a case that breaks what the check proves, so the hand-written code was wrong to accept the spec, as in OQ255 and OQ256.
- **Valid before, not proven now.** The spec may be sound, with a proof that runs through a `sum`, a `count`, a walk, or a formula about every record. For each such file the report also says what today's hand-written check relies on to accept it, in a sentence Dave can question, with the function and line that does it. That argument is one of two things: a proof, which holds for every spec the check accepts, or an acceptance by spelling, which holds for this spec and not for another written the same way. 

Dave rules on each file of the second and third kinds: the spec is rewritten, or the language or the translation changes so that it validates, or, for the third kind, today's proof is kept. A proof Dave keeps (§1) stays in the validator beside the solver for that check, and `checks.md` names it in the check's entry with what it proves that the solver cannot. An acceptance by spelling is not kept. The branch is merged after his rulings are carried out, so `main` never holds an example that does not validate.

## 7. Work items

- [x] Try Z3's WebAssembly build on the JVM before D2 is decided. Done 2026-11-29; the result is at `/Users/daveclay/code/jvm-z3`, outside Velle, and D2 does not use it.
- [x] Stage 1: write the test that runs every accepted spec through the runtime, and open an OQ for each thing it finds.
- [x] Stage 2: confirm the platforms and the size of the published Z3 package for Java, then add JavaSMT and Z3 to the compiler's build and the skill's jar, with the message for a solver that cannot start.
- [x] Stage 4: before the validator first calls the solver, give `working-docs/examples/survey/check.sh` JavaSMT's jars on its classpath, which today holds only `compiler.jar` and the Kotlin standard library, and turn `SolverStart.CannotStart` into the command's exit code 3, which `skills/velle-design/scripts/velle` already uses for a machine that cannot run the compiler.
- [x] Stage 3: write the table of every expression form of `Ast.kt` with the formula it becomes, marking the forms a solver cannot decide, and count the files under `examples/` and `working-docs/examples/survey/` whose prohibitions and guards run through a marked form.
- [x] Stage 3: write the translation of expressions, the test that compares it with `eval`, and the replay of the solver's examples.
- [x] Stage 4: `ProofsHoldAtRunTimeTest`, stage 1's run, finds a system's spec by its folder's name, so it misses `examples/partition-drift/partition_drift.velle`. List every `.velle` file in each folder, as `CorpusConditionsTest` does, and add any finding it shows.
- [x] Stage 4: replace the three comparisons of two conditions with one solver call, give V18 its coverage check, report every file whose answer changed to Dave, and carry out his rulings.
- [x] Stage 5: translate OQ53's V25 exhibit (the 90-day delete against the 3-day guard) and its V29 exhibit (the return to stock) by hand and record whether the solver answers each.
- [x] Stage 5: write the translation of a rule body.
- [x] Stage 5: move V2, V4, and V16's guard proof to the solver, with its report.
- [x] Stage 5: move V10, V26, and V29 to the solver, with their report.
- [x] Stage 5: move V12 to the solver, with its report. Not moved: a question about one creating rule is sound only at a firing with nobody asking (§6, "Stage 5: V12 stays on the spelling").
- [x] D4: build option C. V2 asks every rule that fires `after commit` or on a schedule and not on `leaving`, and a rule not proven to leave its condition passes when the solver proves that firing it again changes nothing but fields declared `tolerates duplication`.
- [ ] Before Velle is published to authors other than Dave, decide whether the replay of the solver's examples through `eval` runs for them, is a mode they choose, or is left out (D3). Left out, the validator an author runs does not need the evaluator, which bears on OQ264.

## 8. Where the facts about the tools came from

Read on 2026-11-29 and not tried:

- JavaSMT, its licence and the solvers it reaches: https://github.com/sosy-lab/java-smt
- SMTInterpol, its licence and what it reasons about: https://ultimate.informatik.uni-freiburg.de/smtinterpol/
- The Z3 package that carries its native libraries: https://github.com/tudo-aqua/z3-turnkey
- Boogie and Why3 as the languages other verifiers translate to: https://arxiv.org/abs/1601.00516
- Chicory, the WebAssembly runtime in plain Java, and what is built on it: https://github.com/dylibso/chicory
- `sqlite4j`, SQLite compiled to WebAssembly and run on the JVM: https://quarkus.io/blog/sqlite4j-pure-java-sqlite/
