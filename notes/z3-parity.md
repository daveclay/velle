# The gaps that keep the condition solver from replacing Z3

This note is the hub of a discussion with the project owner that began on 2026-12-15. Velle decided, in its open question OQ333, that the condition solver replaces Velle's SMT solver, Z3. The project owner then compared Velle's validation with this project and wrote a brief that lists four gaps. The brief is copied in notes/z3-parity-brief.md. This note records, for each gap, whether the work belongs in this project, the evidence, and a plan.

**Status (2026-12-16): in progress.** All 12 steps of the order below are done, and so are follow-ups 2, 3, and 6, and follow-up 5 for the background facts. Follow-ups 7, 8, 9, and 10, and the general case of follow-up 5, remain. The section "Follow-ups found during the work" lists what must be revisited before the discussion can close.

The notes that belong to this discussion are notes/z3-parity-brief.md, notes/z3-parity-choices.md (the four items that remain, written up for the project owner to decide), and the example specs under `examples/z3-parity/`. Each example spec says in a comment what Velle's validator and the tableau answered on 2026-12-15.

## Decisions that frame the plans

- **The rule of independence from Velle's validation is lifted (2026-12-15).** The project owner allowed this project to read Velle's Z3 translation, `checks.md`, and Velle's validation tests, so that the answers can be matched. The code in this repository still takes no dependency on `velle.solver` or `velle.translation`.
- **OQ333 D1 is decided.** Where Velle's validator cannot prove a spec valid, the compile does not fail, and the validator gives a notice instead. So every question in the plans below has three answers: proven, shown wrong with an example that a concrete run confirms, and "could not tell". Velle turns "could not tell" into a notice.
- **The goal is parity or better.** A plan may settle more than Z3 settles, as long as each answer is sound. A plan never settles less than Z3 on the examples that the brief gives, unless this note gives the reason.

## How the gaps were checked

Two research passes read Velle's translation (`ExpressionTranslation.kt`, `RuleBodyQuestions.kt`, `BodyTranslation.kt`) and the two Velle test files. Every claim that bears on a plan was then checked on a spec, with Velle's compiler jar and with `--check` in this repository. The table lists the answers of both validators on the example specs.

| Refinement (file under `examples/z3-parity/`) | Velle's validator | The tableau today |
|---|---|---|
| `Odd`, `Prefix`, `Holds` (text-conditions) | refused (V39) | NoClashFound |
| `AbsOdd`, `MaxOdd`, `WeeksOdd` (number-functions) | refused | NoClashFound |
| `BlankAndAB`, `JoinedOdd`, `JoinedStarts`, `EndsOdd`, `NumReadOdd` (text-forms) | refused | NoClashFound |
| `MatchesOdd`, `LikeOdd` (text-forms) | refused | Contradictory |
| `BlankAndContains`, `LowerOdd` (text-forms) | not refused | NoClashFound |
| `TierOdd` (word-reader) | refused | Contradictory |
| `TierText` (word-reader) | refused | NoClashFound |
| `NegProduct`, `SquareNeg` (arithmetic-forms) | refused | NoClashFound |
| `SameProduct` (arithmetic-forms) | refused | Contradictory |
| `RemOdd`, `DivOdd` (arithmetic-forms) | not refused | NoClashFound |
| `NoneEq` (other-forms) | refused | NoClashFound |
| `HalfOdd`, `TimeWrap` (other-forms) | not refused | NoClashFound |

No refinement in these files can hold except `TimeWrap`. The tableau already settles `MatchesOdd` and `LikeOdd`, because the tableau sees a part and the negation of the same part, and settles `TierOdd` and `SameProduct`, because the tableau treats a product and an unread call compared with text as one unknown.

## Gap 1: values that the tableau does not read, compared with themselves — appropriate

**Verdict.** The work belongs here. The tableau already does the same thing for a product of two fields: `Linearizer` turns the product into an `Atom` that is looked up by its value and marked as not exact, so that two comparisons over one product meet, and a verdict that rests on the product cannot be `Possible`. Gap 1 extends that treatment to function calls and to text operators. Velle's function contract says that a function is a pure function of its arguments (`velle/ext/VelleFunction.kt`, line 13), so two calls with the same arguments give the same value.

**One difference from Z3, on purpose.** Z3 keys an unknown by its printed form and the one record that the form is read on, so `length(a.name)` and `length(b.name)` are unrelated even when `a` and `b` are one record. The tableau would key the unknown by the resolved value after the branch has merged its nodes, so the two calls become one unknown when the two records are one. This answer is stronger than Z3's and still sound, because a function is pure.

**Plan.**

1. *Give every call a result type.* The resolver (`ConditionResolver.kt`, line 286) builds `Call(name, args)` with no type. The resolver should look the function up through the model's function scope and Velle's `FunctionResolver`, and store the result type and whether the result may be absent. `FunctionResolver` belongs to the model and the runtime, not to the validation. This commit changes no verdict.
2. *Read a call as one unknown.* `Linearizer.lin` gives a call of a number, date, date-time, or duration type an `Atom` with `exact = false`. `Equalities` makes a call of a text, word, or boolean type a term, also not exact. The call is present when every argument is present, which is the runtime's rule (`velle/Evaluator.kt`, `evalFun`). A reader such as `number(text)`, and any function whose signature says that the result may be absent, may be absent even when the arguments are present.
3. *Read a boolean form as one unknown.* `x matches p`, `x like p`, a text operator whose right side is not a literal, and a call of an extension function that returns a boolean become `Compare(EQ, call, true)` over a boolean call. The resolver leaves these unresolved today (`ConditionResolver.kt`, lines 181 and 205). A boolean form and its negation then clash through the equality reasoning, and the existing rules for an optional boolean handle an absent operand, which the runtime reads as false.
4. *Teach the condition solver's evaluator the calls.* The evaluator knows only `max`, `min`, `lowercase`, and `length` (`tableau/Evaluator.kt`, line 416). The evaluator should call Velle's own `BuiltinFunctions` and the registered extension functions, through the same signature matching that the runtime uses, so that the two cannot disagree. This also moves in the direction of OQ333 D4, which prefers the runtime's meaning.

**What a resolved boolean form changes elsewhere.** A prohibition with an unresolved part is left out of the tableau today (`Prohibitions.kt`, line 134). Once `matches` and the other forms resolve, such prohibitions take part as facts, for example `never (Order where length(cardNumber) < 12)` in Velle's orders example. That can change existing verdicts, so the commit must regenerate every report and list each changed verdict.

**Examples that this settles.** `Odd` and `NumReadOdd`. The forms that Z3 also leaves unread are covered: `length`, `lowercase`, `uppercase`, `trim`, the date and time parts, the text readers, `like`, `matches`, and calls of extension functions. `LowerOdd` stays NoClashFound, as in Z3, because nothing says that `lowercase` gives a lowercase text.

## Gap 2: forms that Z3 reads and the tableau does not — appropriate, except `/` and `%`

Each row below is one commit, with a README section, the evaluator taught the form, and the reports regenerated.

**`abs`, `max`, and `min` with two or more arguments.** The step `Lowering` already splits a conditional value into cases. A new rewrite turns each call into a conditional before the split: `abs(x)` becomes `if x >= 0 then x else if x < 0 then 0 - x else none`, and `max(a, b)` becomes `if a >= b then a else if b > a then b else none`. The last arm keeps the runtime's rule that the result is absent when an argument is absent. `InductiveFacts.SplitMaxMin` (line 385) already makes this rewrite for rule writes, but writes `if a >= b then a else b`, which gives `b` when `a` is absent. That rewrite should move into `Lowering` with the absent arm, so that there is one rewrite. `max` and `min` over one `many` stay unknowns, as in Z3. Settles `AbsOdd` and `MaxOdd`.

**`weeks`, `days`, `hours`, `minutes`, `seconds`, and the `...Started` forms.** A call is an integer unknown `w`, tied to its span `d` by a fact that holds in every world. For `weeks`, the fact is `(d >= 0 and 7w <= d < 7w + 7) or (d < 0 and 7w - 7 < d <= 7w)`, counted in days as the linear reasoning already counts durations. A `Started` form shifts the bounds by one unit, so that a part of a unit counts as a whole unit away from zero (`BuiltinFunctions.kt`, `unitsBegun`). The fact is added to the branch once, outside every `not`, for each such call that a question reads outside a collection. A call inside a collection's `where` stays an unknown from Gap 1. A unit call that carries its fact is exact, so a verdict that rests on the call can be `Possible`. Settles `WeeksOdd`.

**`contains`, `starts with`, and `ends with` on texts, a text joined from pieces, and `is empty` on a text.** A new reasoning step, beside `Equalities`, keeps for each text term the pieces that the text must start with, end with, and contain, and the pieces that the text must not start with, end with, or contain. The step also keeps whether the text must be blank. The clashes are:

- two required prefixes, neither of which starts the other (the same for suffixes);
- a required piece and a forbidden piece that the required piece contains, as a prefix, a suffix, or a part;
- a text equal to a literal that breaks one of the requirements;
- a blank text that must contain, start with, or end with a piece that is not whitespace, or that equals a literal that is not blank.

A text joined from pieces adds requirements to the text that it is compared with: a literal piece at the start is a prefix, a literal piece at the end is a suffix, and every literal piece is contained. `x is empty` on a text becomes "x is absent, or x is blank", which is the runtime's rule (`velle/Evaluator.kt`, `textBlank`). The step never claims `Possible` by itself: the example builder writes a text from the requirements (the prefix, the contained pieces, then the suffix), and only an example that the evaluator accepts gives `Possible`. Otherwise the verdict is NoClashFound. The README must say that the reasoning reads literal pieces only, and does not read a length, a case change, or a pattern. Settles `Prefix`, `Holds`, `EndsOdd`, `BlankAndAB`, `JoinedOdd`, and `JoinedStarts`, and also `BlankAndContains`, which Z3 does not settle.

**The reader of a word type.** The runtime's reader returns the text when the text is exactly one of the words, and is absent otherwise (`velle/EnumType.kt`, `EnumReader`). The resolver can therefore write `tier(t)` as `if t in ["gold", "silver"] then t else none`, typed as the word type. Settles `TierText`. `TierOdd` is settled already.

**`*`.** A product of two values gets a sign fact, in four cases: both factors at least zero and the product at least zero; both at most zero and the product at least zero; and the two mixed cases with the product at most zero. The fact multiplies the branches by four, so the fact is added only for the first three products that a question reads outside a collection. The product stays an unknown that is not exact. Settles `NegProduct` and `SquareNeg`. Nothing further: Z3's exact nonlinear reasoning has no counterpart here, and the examples do not need one.

**`/` and `%` — not appropriate as a gap.** Z3 leaves every quotient and remainder unread (`ExpressionTranslation.kt`, lines 762 to 767), so parity asks for nothing, and `RemOdd` and `DivOdd` stay as they are in both validators. The research found a fault in this project instead. The runtime divides as a decimal with 16 significant digits (`velle/Evaluator.kt`, `"/" -> a.divide(b, MathContext.DECIMAL64)`), also for whole numbers. The condition solver's evaluator cuts a whole quotient toward zero (`tableau/Evaluator.kt`, `divideToIntegralValue`), and the comment in `Linearizer.kt` at line 148 assumes the same. A separate commit fixes the evaluator, and lets the linear reasoning divide a whole number by a constant exactly. That commit makes `HalfOdd` Contradictory.

## Forms that the brief does not name

The comparison in Velle asked for an early list. Each item was checked on a spec where a spec could show the form.

- **`x == none` and `x != none`.** Z3 reads the two as absence tests, and the tableau does not read them: `NoneEq` is refused by Z3 and NoClashFound here. The fix is a small resolver commit that writes the two forms as `Not(Present(x))` and `Present(x)`. The same commit should align `x in [a, none]`, which the tableau reads as true for an absent `x`, while the runtime reads the test as false (`velle/Evaluator.kt`, `"in"`).
- **Time of day plus a duration.** Z3 wraps a time at midnight, and so `TimeWrap` can hold. The tableau leaves the form unread, which is safe. Reading the form would need the same case split as the whole units. This is low priority, because no example spec uses the form.
- **Ordered extension types other than `Money`.** Z3 compares any ordered extension value by codes that keep the type's order. The tableau reads only `Money`, as a number. A plan would give each ordered extension type its own kind of value in the linear reasoning, with no arithmetic. No example spec uses such a type, so the plan waits for one.
- **A date-time minus a date-time.** Z3 cuts the difference toward zero, to whole seconds. The tableau keeps fractions. The tableau's reading can differ only for date-times with fractions of a second.
- **Arithmetic on an absent value, and `.` on an absent record.** The runtime fails the evaluation, and Z3 makes the form an unknown. The tableau reads the form as absent. A verdict that rests on such a reading could disagree with the runtime. The fix is to treat the form as not exact. The fix is small, but the fix touches `Negation.kt` and needs its own measurement.
- **`today` against `now`.** Z3 lets `today` be the date of `now` in any zone within 18 hours of UTC. The tableau assumes that today <= now < today + 1 day, which was decided in this project. The two readings differ only when the system's zone is not UTC. Velle refuses a direct comparison of a date with a date-time, so no spec that was tried showed a difference. The project owner may want to say whether the tableau's tie assumes UTC.
- **Not gaps.** Z3 does not read `contains` on a `many` of values, `record in records`, `max` or `min` over a `many`, `sum`, `latest`, walks, or text order. A comparison of a date with a quoted text is refused by Velle's type checker (F2), so the typed text constants that the translation reads never reach a condition.

## Gap 3: the guard question — appropriate

**Verdict.** The work belongs here. The question is one tableau question over the state before a body and the state after the body, and the refusal analysis already builds that kind of question: `Refusals.firesOf` (line 1961) builds "outside before and inside after" for a rule's own trigger, from `effectsOf` (line 1738) and `lower` (line 1726). OQ333 lists V2, V4, V8, V16, and A4 as checks that no part of the condition solver serves yet.

**What Velle does today.** Velle asks the question once for each base shape of the rule's condition, assumes no prohibition, and models one commit: no consequence of the body is followed. A delete of `this` is a guard. "Not guarded" needs an example that Velle's `Replay` confirms on the runtime; otherwise the answer is "not proven". V2, V4, V8, and V16 treat every "not proven" answer as an error today, and A4 as an advisory. Under D1 that changes to a notice.

**Plan.**

1. *Move the body's effect into its own file.* `effectsOf`, `StateMap`, `Commit`, and the lowerers are private parts of `Refusals.kt`. A refactoring commit moves them into `tableau/BodyEffects.kt`, with no change in behaviour, so that both questions can use them. This commit is also the one that Velle's copy needs first.
2. *Add `BodyQuestions.guardOf(rule)`.* The answer is `Guarded`, `NotGuarded(example)`, or `CouldNotTell(reason)`. The function asks once for each base shape, and is `Guarded` only when every base is guarded (GuardProofTest tests 7 and 8). For one base, the function asks the tableau for "the trigger held before, the body committed, the record was not deleted, and the trigger holds after". A Contradictory verdict is `Guarded`. A `Possible` verdict is `NotGuarded` only when `TransactionRun` fires the rule on the example (`TransactionStart.Direct`) and the evaluator finds the trigger still true. Anything else is `CouldNotTell`.
3. *Widen the effects that the tableau follows.* `effectsOf` stops today at each of these, and the guard tests need them:
   - `delete this` makes the answer `Guarded` at once, and a delete of another record makes the references to that record absent;
   - a write through a link that may lead back to the record (`partner.balance`) splits into two cases, "the link leads to the record" and "the link leads to another record", in place of Unsupported;
   - a `for each` splits into two cases, "the collection is empty", where the loop does nothing, and "the collection is not empty", where the answer is `CouldNotTell` unless the condition reads nothing the loop writes. Test 15 needs the empty case, and the concrete run must also learn to run a loop over an empty collection;
   - a `for` creation and an `as` name, which the run and the tableau both need.
4. *Port the tests.* GuardProofTest has 15 tests. Tests 1 to 12, 14, and 15 become tests of `guardOf`, with Velle's expected answer: tests 1 to 7 and 11 are guarded, and tests 8, 9, 10, 12, 14, and 15 are not guarded with an example. Test 13 checks the runtime and has no counterpart here.

**Prohibitions in the guard question: decided (2026-12-17).** V2's text in `checks.md` does not say which records the question may pick before the body, so the text has a gap. Velle's code fills the gap by assuming no prohibition: `ConditionProver.leavesItsCondition(rule)` takes no list of prohibitions, while the neighbouring questions `keepsTheProhibition` and `everyFiringLeavesItsRecordForbidden` take an `assumed` list. A run of Velle's compiler (the jar in `skills/velle-design/scripts/`, built 2026-12-13, with no change to V2 since) on this spec shows the effect:

```
shape Account {
    balance: decimal
    paused: boolean
}
never (Account where balance < -50)
shape Overdrawn = Account where balance < 0 and not paused
rule TopUp when Overdrawn on Daily {
    balance = balance + 50
}
```

Velle reports V2, "rule 'TopUp' never leaves its trigger state, ... for example an Account with balance -51 and paused false", and also V8, which reads the same answer. The example breaks the `never`, and the spec without the `never` gets the same two messages word for word. A rule that runs on a schedule reads settled books, where every `never` holds, so both messages are false alarms for this spec. The project owner noted that an author rarely means a rule to fire twice, and would usually guard the rule in its body, so the case is rare. The decision: `guardOf` assumes no prohibition by default, as Velle does, and takes the prohibitions as an optional parameter. The ported tests use the default. Whether V2's text should assume the prohibitions is left to the project owner on the Velle side.

## Gap 4: the question of V38 — appropriate as a question, not as a check

**Verdict.** The question belongs here, as a second use of the function of Gap 3 with a parameter for the condition. The V38 check itself, with its two cases, its search for rules that run between the choice and the creation, and its messages, stays in Velle. Velle's copy will call the question from its own check.

**What Velle does today.** `canTakeItsOwnRecordInto(rule, condition, chosenWith)` asks for "the record was in the rule's condition and outside `condition` before the body, the body committed, the record was not deleted, and the record is in `condition` afterwards", plus "the record was in `chosenWith` before" when that is given. When the two conditions share no base shape, the answer is "proven it cannot". A rule that fires when a record leaves a condition (`leaving`) gets "not proven" at once. Any satisfying assignment from Z3 is "not proven" too, with no example confirmed on the runtime, and V38 turns "not proven" into an error.

**Plan.**

1. Add `BodyQuestions.takesOwnRecordInto(rule, condition, chosenWith)`, with the answers `ProvenCannot`, `CanTakeIn(example)`, and `CouldNotTell(reason)`, on the parts of Gap 3. The function answers `ProvenCannot` at once when `chosenWith` is `condition`, or when `condition` is the rule's own condition, because the record cannot then be both inside and outside one condition before the body.
2. `CanTakeIn` needs an example that the concrete run confirms. An unconfirmed `Possible` answer is `CouldNotTell`, which V38 turns into the advisory A13. Today Velle turns that answer into an error, and that path can raise a false alarm.
3. A `leaving` rule gets `CouldNotTell` with a reason, not "can take in". Velle's V38 today errors on a `leaving` rule in a chain, without asking anything.
4. Port the tests of RulesKeepOneRecordLimitTest that ask the question directly (tests 17, 18, and 19), and write the questions on which tests 2, 5, 9, 10, 11, and 12 depend as direct tests of the function. Tests 1, 3, 4, 6, and 8 pin V38's first case, which asks no body question. Tests 7, 13, and 14 ask only questions that answer themselves. Test 15 pins Velle's mapping from "could not tell" to A13, and test 16 sweeps Velle's examples; neither has a counterpart here.

## Order of work and commits

Each step is one narrow commit, so that Velle's copy can take each commit on its own. Each commit regenerates every report and lists every verdict that changed, since a changed verdict may be a new false alarm.

1. Call result types in the resolver (no verdict change). Done in 63c0f8d.
2. Calls and boolean forms as unknowns, and the evaluator through Velle's functions (Gap 1). Done in b27c116.
3. `x == none`, `x != none`, and `in` with `none`. Done in a1a2583.
4. `abs`, `max`, and `min` as conditionals, with `SplitMaxMin` moved into `Lowering`. Done in 14897c8.
5. The whole units. Done in 15ef7b3.
6. The text requirements: the operators, joined texts, and `is empty` on a text. Done in b950dd1.
7. The reader of a word type. Done in the commit "Read the reader of a word type as the text when the text is one of the words".
8. The sign of a product. Done in the commit "Know the sign of a product from the signs of its factors". The plan's four cases overlapped at zero and could not settle `SquareNeg`, so the fact uses five cases that do not overlap.
9. Division as a decimal in the evaluator and the linear reasoning. Done in the commit "Divide as a decimal with 16 digits, as the runtime does". `HalfOdd` and `DivOdd` are Contradictory.
10. `BodyEffects.kt` moved out of `Refusals.kt` (no verdict change). Done in the commit "Move the effects of a rule body out of Refusals.kt into BodyEffects.kt". The moved code reaches a rule through the new interface `BodyRule`, which `Refusals.RuleContext` implements.
11. The guard question, in two commits. 11a: `guardOf` on the body effects of step 10, with the 14 ported tests of GuardProofTest and tests of the prohibitions parameter. Done in the commit "Ask whether a rule's body takes its record out of the rule's condition". Of the 26 rules in Velle's example specs that V2 asks about, 25 are guarded and `OpenAccountReview` (membership) is "could not tell", which matches Velle with no false alarm. Ported test 8 answers "could not tell" for now (follow-up 7). 11b, one commit for each form: `delete this` outside every `for each` block makes the answer Guarded at once, inside the guard question only, so the refusal checks do not change (commit "Count a body that deletes its own record as a guard"); a `for each` block, split into an empty collection and a collection with members, again in the guard question only (commit "Follow a for each block in the guard question"), which settles ported test 15; a creation named with `as`, and a created field whose value the checker cannot read, again in the guard question only (commit "Follow a creation named with as in the guard question"), which makes all 26 V2 rules of Velle's example specs Guarded, as in Velle. The other forms of plan item 3 wait (follow-up 8). the wider effects of a body, which the refusal checks also use, so 11b is measured on its own.
12. `takesOwnRecordInto` with the ported tests. Done in the commit "Ask whether a rule's body can take its own record into a condition". The confirming run stops after the rule's own commit. Against Velle's `canTakeItsOwnRecordInto` over about 3,200 questions on Velle's example specs: no "can take in" where Velle proves "cannot"; five "proven cannot" in pharmacy where Velle says "not proven" (checked by hand for NoticeRecall into ReturnUncollected: the body creates only a RecallNotice, which `Uncollected` does not read); about 60 "could not tell" where Velle proves, from forms that are not followed yet (follow-up 8). The three questions that V38 asks of the example specs answer themselves on both sides.

## Follow-ups found during the work

These items came up while the steps were built. Each one stays here until the work is done or the project owner drops the item.

1. **Tests that never ran.** JUnit 5 skips a test method that returns a value, and a test written as `fun name() = assertIs<...>(...)` returns one. Because of that, most tests in `NoneComparisonTest` (step 3) and `ExtremeCallsTest` (step 4), and one test in `UnitCallsTest` (step 5), never ran. **Done in 90ed782.** Every test now returns nothing, and every test that a file holds runs. Every Contradictory expectation passed, and two tests in `ExtremeCallsTest` failed, as item 2 explains.
2. **A negated comparison with a side that may be absent. Done in the commit "Read a negated ordered comparison over a value that may be absent".** `not (a >= b)` now becomes "a is absent, or b is absent, or a < b", and the two tests in `ExtremeCallsTest` expect Possible. A negated `==` or `!=` stays as written, because the runtime treats two absent values as equal and no simpler exact form exists. No verdict in the checker output changed; four pharmacy map pairs and two in the Course map went from not settled to settled with checked examples, and one explanation in ticket-priority-chain reads better. The problem was: `Negation.kt` (the `Compare` case, near line 71) leaves `not (a >= b)` as it is when either side may be absent, and the tableau does not reason about that form. The answer then falls back to NoClashFound, which is safe but not precise. Two tests in `ExtremeCallsTest` show the gap: `max(balance, extra) > 0 and extra is some and balance < 0`, and `not (max(balance, extra) > 0) and extra is none`, where `extra` is optional. Both should be Possible. Until the gap is fixed, the two tests expect NoClashFound and carry a comment that points here, so the tests fail as soon as the answer changes. The planned fix rewrites `not (a >= b)` as "a is absent, or b is absent, or a < b". The rewrite touches every negated comparison over an optional value, so the rewrite needs its own step and its own measurement of the reports.
3. **An absent required field (gave wrong answers). Done in the commit "Close a branch that needs a required value to be absent".** The reasoning now closes a branch at once when a value must be absent and the value's type does not allow an absent value. No verdict in the reports changed. The problem was: On a required text field, `code == none` comes back Possible, and so does `code == none and code == "gold"`, with an example that contradicts itself. A required field is never absent, so both answers are wrong. A wrong Possible can show a state that no record reaches, which could become a false alarm. On a required number field, `n == none and n > 3` is correctly Contradictory, so the cause is in the reasoning about texts and words: the equality loop in `ValueAnalysis` skips `markPresent` for a value that is present because of its type. Step 6 avoided the problem for `is empty`, and step 7's tests use optional fields to avoid the problem.
4. **Whole seconds in a duration.** The linear reasoning does not know that a duration holds whole seconds, so `s > 90 seconds and s < 91 seconds` can come back Possible. The evaluator then marks the example as unchecked. The gap predates step 5, and is related to the gap about date-time differences in Gap 2.

5. **An explanation that rests on a fact with several cases. Done for the background facts in the commit "Explain a clash that needs a background fact by every case".** NegProduct now reads "this.quantity >= 0, this.price >= 0, and (this.quantity * this.price) < 0 cannot hold together, because the sign of a product follows from the signs of its factors", and WeeksOdd and SquareNeg read in the same way. Still open: an `or` written in a spec is explained by the case closed last, so `quantity > 5 and (quantity < 2 or quantity < 3)` names only `< 3`. A general fix needs wording for "in every case of an or", and a branch that closes without a fixed list of entries makes the combined sentence give up. The problem was: When a verdict needs a fact that splits into cases (the sign of a product, or the meaning of a unit call), the explanation shows only the case that the tableau closed last. `NegProduct` reads "`(quantity * price) < 0` and `(quantity * price) == 0` cannot hold together", although the real reason is that both factors are at least zero, so that every case clashes with "below zero". Every such sentence is true, but none tells the whole story. Any `or` that a spec writes is explained the same way, so the weakness predates step 8. A fix would gather the reasons from every case, and belongs in the code that writes explanations. Step 8 already asks a question without the facts first, so a clash that needs no fact keeps its plain explanation.

6. **Rounding that the reasoning does not see (could give a wrong Contradictory). Money done in the commit "Read money times a decimal as rounded to the cent".** The reasoning now reads money times a constant that is not whole as an unknown that is not exact, and the evaluator rounds such a product to the cent, half to even. Of the example specs, only Velle's billing spec uses Money, and the spec multiplies no money by a decimal, so no report changed. The problem was: Velle's Money type has no `/`, and money times a decimal rounds to the cent, half to even (`velle/finance/Money.kt`, line 21). The tableau and the evaluator read money as an exact decimal, so `price * 0.5 * 2 != price` comes back Contradictory, although a price of 0.01 makes the condition hold at runtime (0.005 rounds to 0.00). A fix reads money times a constant that is not whole as an unknown that is not exact, and makes the evaluator round to the cent as the runtime does. A smaller limit: the runtime divides with 16 significant digits, so even `x / 2` rounds when `x` has about 15 or more significant digits. The code and the README state that limit.

7. **A created record whose field is a conditional record (GuardProofTest test 8).** A body that creates a record with a field such as `if note == "x" then this else none` reaches the tableau as a comparison that the tableau treats as opaque, so `guardOf` answers "could not tell" where Velle answers "not guarded" with an example. The cause is not a missing effect, so step 11b alone does not settle the test. A plan is needed.

8. **Forms of a body that the guard question and the V38 question do not follow yet.** A write through a link that may lead back to the record (`partner.balance`), a `for` creation, a delete of another record, a write through a filtered left side, a `then`, and a constraint over a collection that the rule adds to. Each gives "could not tell". No ported test and no rule that V2 or V38 asks about in Velle's example specs needs them; the wider sweep of step 12 has about 60 such answers where Velle proves "cannot". Each form would be added in its own commit, guard question first, and only then measured in the refusal checks.

9. **A loop through created records that never ends (found by the Velle agent on 2026-12-18).** Velle's V16 accepts a cycle of rules when some rule on the cycle takes its own record out of its condition, which is V2's question. That rule is not enough when the cycle runs through a record that a body creates. In `examples/z3-parity/endless-follow-up.velle`, `FollowUp` sets `done = true` on its task, so the rule is guarded, but the body also creates a new open task, and the new task fires the rule again. Velle's validator accepts the spec, and at runtime every such transaction hits the limit of 500 nested commits and rolls back. Here, `guardOf` answers Guarded, which is right for the question that the function answers, `--refusals` finds nothing, and a transaction run from one arriving task is cut short at the cascade bound. The gap is in the statement of V16 in Velle's checks.md, not only in Velle's code. The opposite case also exists: Velle refuses a Reply and ReReply loop that the data stops after one round, because V16 does not follow field values. The choices are written up in notes/z3-parity-choices.md, item 5.

10. **`none is some` is not folded.** When a conditional value is split into its cases, a case whose value is `none` can leave the part `not none is some` in the branch, and the tableau does not read the part. `Ask where note == "y" and selfIfX is none`, with `selfIfX: one Ask? = if note == "x" then this else none`, answers NoClashFound where the answer should be Possible. The answer is safe. The fix is likely one more rule in `Lowering.foldAbsent`, which already folds `none == literal`.

## Open questions for the project owner

1. Decided on 2026-12-17: the guard question assumes no prohibition by default, with the prohibitions as an optional parameter (Gap 3). Whether V2's text should change is a question for Velle.
2. Decided on 2026-12-18: the tie "today <= now < today + 1 day" is correct. Velle reads every date and date-time in one zone, the system's zone, which is usually UTC. The record and the prior work are in notes/z3-parity-choices.md, item 4. The tableau assumes UTC, where every day lasts 24 hours. Days on which the clocks change are work for Velle's runtime and syntax, not for the tableau.
