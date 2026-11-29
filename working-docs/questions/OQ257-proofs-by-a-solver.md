# OQ257 — Does the validator become one translation of the language handed to an SMT solver, with no proof that depends on how a spec is spelled?

**Status:** opened 2026-11-29 from a conversation with Dave, and rewritten the same day after he stated the goal in §1. Needs Dave's decision: D1, D2, D3, and D4 await him. Nothing is built.

**In plain terms:** the compiler proves things about a spec, such as "these two rules never fire for the same order". Today each proof is code we wrote that looks for particular spellings, so two ways of writing the same logic can get two different answers, and every spelling we did not think of costs a round of work. This proposes a validator that turns every part of a spec into logic once, by the rules of the language, and hands the reasoning to a program built for it and used far more widely than Velle will be.

**See:** `checks.md` V1, V2, V9, V10, V12, V18, V25, V26, V29 (the checks named below) · `working-docs/QUESTIONS.md` OQ53 (legitimate specs the checks refuse), OQ54 (the general comparison of conditions, not built), OQ16 (its work item to study prior art), OQ177, OQ255, OQ256 (each a recognizer that misread a spec) · `compiler/src/main/kotlin/velle/Evaluator.kt` (the runtime's reading of every expression, which the translation mirrors) · `compiler/build.gradle.kts` (the compiler depends on nothing but Kotlin today)

---

## 1. The goal, in Dave's words

Dave, 2026-11-29, on why a tool: the goal is "to rely on those tools for what they can provide without having to reinvent the wheel (and thus avoiding mistakes). I assume there are always bugs in hand-written solutions, and we may not be aware of them; leaning on a tool means we can rely on those tools having solved most of those bugs." And: "Whether we use a tool or not doesn't change the fact that all code in velle's validator/compiler could and likely do have bugs."

On what the validator should be: "I want velle's validator to be a proof machine that isn't dependent on the syntax of velle spec (someone can write an expression multiple ways but have it be the same logic). If we have to do these things one-by-one, we'll always be behind." And: "I want to avoid chasing down different syntax and having to 'translate' or prove each slightly different syntax each time when ultimately it's the same underlying logic."

On a mistake in the translation: "the translator isn't chasing every little thing, but the flip side is that if it makes a mistake, it's a universal mistake. I would hope a mistake would be an obvious bug, and then solving it means solving a whole range of potential expressions rather than each individual expression."

On a spec whose answer changes: "I understand that moving to a solver might change which specs are currently valid or not; that's acceptable and expected. I also expect that if that happens, I'll need to rule on whether it _should_ be valid or not."

On what the solver cannot decide: "the sum, count, walk etc behavior will need to be supported, even if the SMT validator can't make a ruling about it. Authors accept that velle can't prove everything - velle still provides sufficient validation and proof that it is still useful."

These are his directions. The four decisions in §5 are my proposal for meeting them and are not decided.

## 2. The words used here

- **SMT solver.** A program that is given a condition over numbers, true-or-false values, and named things, and answers one of three ways: it can be true, with example values that make it true; it can never be true; or it could not tell. SMT stands for "satisfiability modulo theories". Z3, from Microsoft Research, and cvc5, from Stanford and Iowa, are the two most used.
- **Construct.** One form the language's grammar offers: `and`, `>`, `is none`, `exists`, an assignment, a `delete`. An author's expression is built by combining constructs.
- **Translation.** Velle's own code that writes a Velle expression or rule body as a formula for the solver. It has one case per construct. Each case translates its own piece and passes its parts to the other cases, as the runtime's evaluator does.
- **Recognizer.** A function in the validator that looks for one way of writing something, such as a run-once guard written `not exists W for this`, and treats every other spelling as not being that thing. It is written per combination of constructs, and combinations have no end.
- **Invariant prover.** A tool with a language of its own in which a system is described as a state and the steps that change it. It proves that a stated property holds after every step when it held before. Dafny with Boogie, Why3, Ivy, and Event-B with Rodin are four. Each hands its formulas to an SMT solver underneath.

The checks are named by their numbers in `checks.md`: V1 (two rules that assign one field never fire together), V2 (a guarded rule's body makes its own trigger false), V4 (a rule that fires after commit and on a schedule has a guard), V5 (no rule writes a frozen field), V9 (whether two refinements overlap, and whether a set of them covers a shape), V10 (what each `never` owes), V12 (a read of one record finds at most one), V14 (well-foundedness), V15 (rules fired by one commit do not depend on their order), V16 (rules that fire each other come to rest), V18 (every transient act gets an answer), V23 (a `delete` is legal), V24 (a delete strands no reference), V25 (a delete re-arms no guard), V26 (a delete keeps every `never`), V27 (the deletion gate), V29 (a firing with no caller keeps every `never`), E2 (a type's declared facts hold on its samples).

The decisions are D1 (the validator is one translation and a solver, and the recognizers go), D2 (which solver, and whether a native library is acceptable), D3 (three checks on the translation itself), D4 (what the compiler does with what the solver can neither prove nor show wrong).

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
5. The answer is one of three. **Proven:** the solver answered "never", and the check passes. **Shown wrong:** the solver gave example values and the evaluator confirms them (D3), and they are printed in the author's words as the case that breaks the check. **Not proven:** the solver could not tell, or its example is not a real record, which happens when the formula runs through a construct the solver knows only as an unknown function. What the compiler does with "not proven" is D4.

There is no step that decides which spellings count. Two spellings of one logic become two formulas, and the solver, not Velle, knows they are the same.

The work is bounded by the size of the language. It grows when a construct is added to Velle, by one case, once.

**Where the machine is still behind, and why respelling does not help**

- **Constructs a solver cannot decide.** A `sum` or `count` over a collection of unknown size, a walk over a relationship (OQ81's case), a text pattern, and anything an extension type computes in Kotlin. Each translates to a function the solver knows little about, plus whatever facts are declared for it (`checks.md` E2 for an extension type). Many formulas over them come back not proven. These constructs stay in the language and keep running as they do today (Dave, §1). What the compiler says when a proof runs through one is D4.
- **The remedy in a diagnostic.** The solver supplies example values. The sentence that names the fix ("guard it so it fires once per record") is written per check.
- **The checks about the shape of the rule graph.** V14 and the cycle search in V16 are graph searches, not proofs about conditions, and stay as they are.

## 5. What to decide

Nothing proposed here stops a spec author writing anything the Reference admits. A spec that validates today can still get a different answer from the solver, and §6 says how each such spec reaches Dave.

### D1. The validator is one translation of the language and a solver, and the recognizers are deleted

Does the validator stop deciding by spelling altogether: every condition and rule body translated once, every check a fixed thing asked of an SMT solver, and each recognizer deleted when its check has moved?

I recommend yes. It is the machine of §4, and it is what `checks.md` V9 set out to be for conditions, extended to rule bodies.

It is built in two stages of the same translation, and the order is the only thing staged. Conditions come first, since they need no account of what a commit does. Rule bodies come second. No check keeps a recognizer for "what the translation does not cover": the translation covers every construct, and a formula the solver cannot decide is not proven, which D4 handles.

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
- Con: formulas about "every record" are where a solver most often cannot tell, and a spec that meets one is not proven, with no respelling that gets it proven. The cases are listed in §4, and D4 says what follows.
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

### D2. The compiler may carry a native library for each platform, to get the most used solver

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

This leans against no design principle that I can see. The principle "a binding is a library, chosen by the owner of the spec" is about stores and types at run time. The solver decides what the language accepts, so two owners with two solvers would have two languages. One solver, chosen by Velle.

#### Proposed changes

- `compiler/build.gradle.kts` gains JavaSMT and the chosen solver, and the `skillJar` task carries them.
- The compiler reports a solver that cannot start as its own message, naming the platform.
- `compiler/CLAUDE.md` says that the validator reaches the solver only through JavaSMT.

### D3. Three checks make a mistake in the translation show itself

Does the machine carry these three checks on its own translation, the first two built with the translation and the third before it?

I recommend yes to all three.

A mistake in a translation case errs one of two ways. If it makes a condition look possible that is not, legitimate specs are refused, and every example using the construct stops validating the same day. That kind is loud. If it makes a condition look impossible that is possible, wrong specs are accepted and nothing fails. That kind is quiet, and it is the kind OQ255 and OQ256 are. It is most likely where Velle's meaning differs from ordinary arithmetic: a comparison against an absent value, whole numbers beside decimals, dates and durations, `today` and `now`. The three checks exist for the quiet kind.

- **The translation is compared with the evaluator, construct by construct.** A test builds expressions and field values at random, runs each through `eval`, and asks the solver for the same expression with those values fixed. A disagreement names the one case that is wrong. This is possible only because the translation and the evaluator have a case for the same constructs.
- **Every example the solver hands back is replayed.** When the solver says "both can hold, for an Order with amount 101", the compiler runs that record through `eval` before printing it. If the evaluator disagrees, the compiler reports a fault in itself and never blames the author's spec. This runs on every compile.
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

### D4. A spec the solver can neither prove nor show wrong is accepted, and the compiler says what it did not prove

When a check comes back not proven, is the spec accepted with a notice that names what was not proven and what checks it at run time, in place of today's refusal?

I recommend yes, with the two conditions below. Dave's direction in §1 is that `sum`, `count`, and walks are supported even where the solver cannot rule, and that authors accept Velle cannot prove everything. This decision is about how that is carried out, because it replaces a rule the wiki states today. `checks.md` opens with fail-closed: "uncertainty is an error, never a warning". Under this decision uncertainty is a notice, and only a spec shown wrong is an error.

The two conditions:

- **Shown wrong is still an error.** When the solver gives example values and the evaluator confirms them, the spec is refused with that example. Only "not proven" is accepted.
- **Something at run time stands behind every accepted "not proven".** For a prohibition that already exists: the runtime checks every `never` when a transaction ends (`evaluation.md` S5), so an unproven guarantee is enforced as a constraint is, and the commit that would break it is refused. For V16 a limit on how deep rules may fire each other already stops the transaction (`evaluation.md` S3). For a check with nothing behind it at run time, the spec stays refused until a run-time check exists. I found none for V1, two rules assigning one field in one commit. The second work item in §7 is to list them all.

Against `working-docs/examples/survey/68-never-over-sum-refused.velle`:

```
act StockLot {                                    -- a stored shape
    received: integer                             -- given when the lot is recorded
    onHand: integer = received - sum(fills, quantity) + sum(returns, quantity)
                                                  -- derived: the solver sees each `sum` as an unknown
}                                                 --   number, since the collection has no fixed size

act Fill {                                        -- a stored shape; `fills` on StockLot is its inverse
    lot: one StockLot                             -- a required reference
    quantity: integer
    collected: boolean initially false            -- false until the customer collects
}

act Return {                                      -- a stored shape; `returns` on StockLot is its inverse
    lot: one StockLot
    fill: one Fill
    quantity: integer
}

shape Uncollected = Fill where not collected and not exists Return for this
                                                  -- the rule's trigger state, left when a Return exists

never (StockLot where onHand < 0)                 -- the prohibition: stock never goes below zero

rule ReturnUncollected when Uncollected on Nightly {
    Return from { lot: lot, fill: this, quantity: quantity }
}                                                 -- today: V29 sees that the rule creates a Return the
                                                  --   prohibition reads, and refuses the rule
                                                  -- proposed: the solver is asked "onHand was not below
                                                  --   zero, a Return was created; can onHand be below
                                                  --   zero?". If it answers "never", the rule passes
                                                  --   with nothing said. If it cannot tell, the spec is
                                                  --   accepted with the notice: "not proven: rule
                                                  --   'ReturnUncollected' keeps 'never (StockLot where
                                                  --   onHand < 0)'; checked when each transaction ends"
```

Whether the solver proves this one depends on how much the translation tells it about a `sum` when one record is added. The fifth work item in §7 is to find out, on the exhibit this file is cut down from.

**The case this leaves open: a rule that fires with nobody asking.** `ReturnUncollected` fires on a schedule. If a firing ever did break the prohibition, the run-time check would refuse it with no caller to tell, the rule's guard would not have changed, and the same record would be refused at every tick. That is the reason V29 refuses the spec today. Accepting it on "not proven" means accepting that this can happen in a running system, and that the refusal must reach a person some other way. The principle is that a rejection, from an act or from a tick, must reach a human with what was rejected and why.

**If we do it**
- Pro: an author can state a rule of the business over a total, a count, or a chain of records, and the system enforces it, which they cannot do today. The pharmacy pass gave up "stock never goes below zero" for this reason (OQ53).
- Pro: OQ81 is answered: a prohibition over a walk is enforced at run time where it is not proven.
- Pro: the notice is honest about the difference between proven and enforced, and the author sees which of their prohibitions are which.
- Con: it gives up fail-closed as `checks.md` states it. A spec that compiles no longer means every check was proven. "Proven" and "not proven, checked at run time" must stay visibly apart in everything the compiler prints, or the word "guarantee" in `GLOSSARY.md` stops meaning what it says.
- Con: it leans against the principle that a design in which a wrong state cannot be represented beats one in which it is checked. For these prohibitions the state is checked.
- Con: a scheduled rule can be refused at every tick, as above.
- Con: a notice an author sees on every compile is soon not read. The principle for an advisory is that an explicit spelling silences it, so each unproven item may want a word the author writes to accept it. I have not proposed that word.

**If we don't, and "not proven" stays a refusal**
- Pro: a spec that compiles means every check was proven, with no second class.
- Con: it goes against Dave's direction in §1: a prohibition or a guard whose proof runs through a `sum`, a `count`, or a walk cannot be written, however sound.
- Con: the author's only remedies are to restructure the spec or to remove the prohibition, which loses the business rule.

#### Proposed changes

- `checks.md` replaces the fail-closed paragraph: a check ends proven, shown wrong, or not proven, and says for each check what stands behind "not proven" at run time.
- `GLOSSARY.md` rewrites "fail-closed" and "guarantee" to match, and gains "not proven".
- The compiler gains the notice, printed apart from errors and advisories, one line per unproven item, naming the rule, the prohibition or the check, and the run-time check behind it.
- `evaluation.md` S5 says a `never` broken at run time is a bug only for a prohibition the compiler proved, and is a rejection for one it reported as not proven.
- `68-never-over-sum-refused.velle` validates with the notice and moves to a test.

## 6. The build, once decided

Not written until the decisions are answered. The order I would propose: D3's third check, then D2's check of the Z3 package, then the translation for expressions with D3's first two checks, then stage one of D1, then the translation for rule bodies, then stage two of D1 check by check.

**A spec whose answer changes is ruled on by Dave** (his direction, §1). Each check moves to the solver on its own branch, and the hand-written code for that check is deleted on that branch. Before the branch is merged, every file under `examples/` and `working-docs/examples/survey/` is compiled both ways, and each file whose answer changed is reported to Dave with the check, the old answer, the new answer, and the solver's example values when it gave any. A change is one of three kinds:

- **Refused before, valid now.** The solver saw what the hand-written code could not. This is the purpose, and the report only lists it.
- **Valid before, refused now, with example values.** The solver shows a case that breaks what the check proves, so the hand-written code was wrong to accept the spec, as in OQ255 and OQ256.
- **Valid before, not proven now.** The spec may be sound, with a proof that runs through a `sum`, a `count`, a walk, or a formula about every record. What the compiler does with it follows D4.

Dave rules on each file of the second kind, and of the third kind where D4 leaves it refused: the spec is rewritten, or the language or the translation changes so that it validates. The branch is merged after his rulings are carried out, so `main` never holds an example that does not validate.

## 7. Work items

- [ ] Decide D1, D2, D3, and D4.
- [ ] Before D4 is built, list for every check what the runtime does today when the thing the check proves is false, as `evaluation.md` S3 and S5 do for V16 and for a `never`, and name the checks with nothing behind them.
- [ ] Before D2 is built, confirm which platforms the published Z3 package for Java carries a native library for, and how much it adds to `skills/velle-design/scripts/velle.jar`.
- [ ] Before D1 is built, list every expression form of `Ast.kt` with the formula it becomes, and mark the ones a solver cannot decide. Then count the files under `examples/` and `working-docs/examples/survey/` whose prohibitions and guards run through a marked form.
- [ ] Before stage two of D1 is built, translate OQ53's V25 exhibit (the 90-day delete against the 3-day guard) and its V29 exhibit (the return to stock) by hand and record whether the solver answers each.

## 8. Where the facts about the tools came from

Read on 2026-11-29 and not tried:

- JavaSMT, its licence and the solvers it reaches: https://github.com/sosy-lab/java-smt
- SMTInterpol, its licence and what it reasons about: https://ultimate.informatik.uni-freiburg.de/smtinterpol/
- The Z3 package that carries its native libraries: https://github.com/tudo-aqua/z3-turnkey
- Boogie and Why3 as the languages other verifiers translate to: https://arxiv.org/abs/1601.00516
