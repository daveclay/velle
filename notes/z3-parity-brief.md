# Brief: close the gaps that keep the condition solver from replacing the SMT solver

**Status: reference.** The brief is a copy and does not change. The work on the brief is tracked in notes/z3-parity.md.

*Copied on 2026-12-15 from the brief that came with the comparison of Velle's validation with this project. The discussion and the plans are in notes/z3-parity.md.*

## Why this work exists

Velle is replacing its SMT solver, Z3, with the condition solver. The decision is recorded in Velle's open question OQ333, in `/Users/daveclay/code/velle/working-docs/questions/OQ333-condition-solver-in-place-of-z3.md`. Section 1 of that file defines the words used below, and decision D2 lists the gaps.

Before Z3 can leave Velle, the condition solver must settle every question that Velle's checks ask Z3 today. Velle's checks are the numbered entries V1, V2, ... and A1, A2, ... in `/Users/daveclay/code/velle/wiki/Normative/checks.md`. The comparison that will list every gap is not built yet. This brief covers the gaps already found. Close each gap in this repository, `/Users/daveclay/code/velle-condition-solver`.

**A copy of this code is also in Velle.** On 2026-12-15, Velle's commit 106d149e copied this repository at a8b530a into Velle's compiler, under the package `velle.conditionsolver`, and cleaned the copy to Velle's Kotlin rules. That cleanup renamed some properties: `AtLeast.n` and `AtMost.n` became `count`, `ClosingStep.Merge.a` and `.b` became `firstNode` and `secondNode`, and the `a` and `b` of `PairResult`, `BlockedPair`, and `PairChange` became `refinementA` and `refinementB`. The cleanup also replaced private maps and pairs with named classes and gave every one-letter name a full name. Everything you change here will be carried over into Velle's copy later. So keep each change in its own commit with a clear message, and keep the commits narrow, so that each commit can be ported on its own.

## How to tell what Velle does today

- The Z3 translation, which says exactly what Velle's checks can prove today: `/Users/daveclay/code/velle/compiler/src/main/kotlin/velle/translation/ExpressionTranslation.kt`. The function `call` (near line 859) handles functions. The function `binary` (near line 497) handles operators. A form that the translation turns into `unknown(...)` is one that Z3 does not read either.
- What a condition means: Velle's runtime. The functions are in `/Users/daveclay/code/velle/compiler/src/main/kotlin/velle/Functions.kt`, and the evaluation is in `/Users/daveclay/code/velle/compiler/src/main/kotlin/velle/Evaluator.kt`. The handling of absent values must follow the runtime. For example, the translation makes a call's result absent when any argument is absent (`call`, line 863).
- To see the validator's answer, compile a spec with Velle's compiler jar. First run `./gradlew :compiler:jar` in `/Users/daveclay/code/velle`, and then run:
  `java -cp "compiler/build/libs/compiler.jar:$(cat compiler/build/libs/compiler-classpath.txt)" velle.GenerateKt <spec> Ex`
  When a check refuses the spec, the command prints `[V39] ...`. Run the command from a scratch directory, because the command writes generated files into the directory it runs in.
- To see the tableau's answer, use `--check <spec>` in this repository.

## Gap 1: values the tableau does not read, compared with themselves

**What happens.** The SMT solver treats every form that the SMT solver does not read, such as `length(code)`, as an unknown value. Two mentions of the same form get the same unknown value. So `length(code) > 3 and length(code) < 2` is a contradiction for the SMT solver, without the SMT solver knowing anything about lengths. The tableau keeps both comparisons as facts that the tableau does not reason about, and never compares the two comparisons with each other.

**What to build.** Give each form that the tableau does not read an opaque value of the right type, the same value wherever the same form appears over the same records. Feed comparisons over that value to the linear reasoning and the equality reasoning, as the tableau does for a field. A boolean form, such as `code matches "[A-Z]+"`, becomes an opaque boolean, so that the form and the form's negation clash. A verdict that rests on such a value can be `Contradictory`. A verdict of `Possible` that rests on such a value must stay `NoClashFound`, because the real function may rule out the values the sketch needs.

This one change covers every form that the SMT solver also leaves unread: `length`, `lowercase`, `uppercase`, `trim`, the date and time parts, a text read as another type (`number(value)` and the like), `like` and `matches`, and calls to extension functions.

## Gap 2: forms that the SMT solver reads and the tableau does not

The tableau answers `NoClashFound` where the SMT solver proves each of these contradictory:

| Form | What the SMT solver does (`ExpressionTranslation.kt`) | Example that the validator refuses with V39 |
|---|---|---|
| `abs(x)` | Works out the absolute value of a number or a duration (`absolute`) | `abs(balance) < 0` |
| `max(a, b)`, `min(a, b)` | Works out the larger or the smaller value (`extreme`) | `max(balance, limit) < balance` |
| `weeks(span)`, `days`, `hours`, `minutes`, `seconds`, and the `...Started` forms | Whole units, cut toward zero. A `Started` form adds the sign of what is left (`spanInUnits`) | `weeks(closedOn - openedOn) > 2 and closedOn - openedOn < 7 days` |
| `x contains y`, `x starts with y`, `x ends with y` on texts | Operations on text, read character by character (`textOperator`) | `code starts with "AB" and code starts with "XY"`; `code contains "AB" and not (code contains "A")` |
| A text joined from pieces | Joins the pieces into one text | none yet |
| `x is empty` on a text | Absent, or made only of whitespace (`emptiness`) | none yet |
| The reader of a word type (`EnumReader`) | Reads a text as one of the type's words (`wordRead`) | none yet |
| `*`, `/`, `%` | Products, quotients, and remainders (`product`, `quotient`) | none yet. The README says that the tableau keeps products as facts that the tableau does not reason about exactly |

The first two rows of examples are checked in at:
- `/Users/daveclay/code/velle/working-docs/examples/survey/79-text-conditions-the-tableau-cannot-read-refused.velle`
- `/Users/daveclay/code/velle/working-docs/examples/survey/80-number-functions-the-tableau-cannot-read-refused.velle`

The two files are on Velle's branch `oq333`. Read them with `git -C /Users/daveclay/code/velle show oq333:<path>`. Each spec has one refinement per form, and the validator refuses every refinement with V39.

`abs`, `max`, `min`, and the whole units can become linear facts over a split into cases, which the tableau already makes for `or`. For example, `abs(x)` is `x` when `x >= 0`, and `-x` otherwise. For the operations on text, a reasonable first step is to compare literal prefixes, suffixes, and contained pieces, which is enough to settle the examples. Say in the README how far the reasoning on text goes. Teach the condition solver's evaluator (`tableau/Evaluator.kt`) each new form as well, so that an example that rests on the form can be checked. For each row without an example, write one first, check what the validator does with the example, and then decide.

## Gap 3: the guard question, which no part of the condition solver asks

Velle's checks V2 and V4 ask the SMT solver one question of a rule, and V8, V16, and A4 ask the same question to learn whether a rule has a guard:

> The rule's condition held for the rule's record before the body ran. The body committed, and the body did not delete the record. Can the condition still hold for the record afterwards?

"No" means that firing takes the record out of the rule's condition, so the rule cannot fire for the same record again until the record comes back into the condition. Velle calls such a rule guarded. V2 asks the question of a rule that can fire again for the same record, because the rule fires `after commit` or on a schedule, and whose condition has a part written with `not`. The definition is the KDoc of `RuleBodyQuestions` in `/Users/daveclay/code/velle/compiler/src/main/kotlin/velle/translation/RuleBodyQuestions.kt`, and `checks.md` describes the check under V2.

**What to build.** A function that asks this question of a rule, with the condition solver's model of a rule's writes (`ApplyWrite.kt`, `TransactionRun.kt`). The function answers one of three: the rule is guarded, the rule is not guarded (with an example), or the function could not tell.

**What the answer must get right.** `/Users/daveclay/code/velle/compiler/src/test/kotlin/velle/prohibitions/GuardProofTest.kt` has 15 tests that pin what the SMT solver proves today:
- a flag that the body sets to `true` is a guard;
- a record that the body creates for `this` is a guard;
- deleting the record is a guard;
- a field that is absent until the body sets the field is a guard;
- a refinement over an inverse collection that the body adds to is a guard;
- a time window that the created record falls in is a guard;
- a guard over a shape that several shapes take with `is` is proven for each of those shapes;
- the refusals and the remaining cases in the rest of the file.

Port the specs of those tests into this repository's tests, and make the function give the same answers. Each test's spec is written inline in the test.

## Gap 4: the question of V38 about a rule that takes its own record into another rule's condition

Velle's check V38 makes sure that the rules keep a limit of one record, such as at most one open delinquency flag for each account. Among other things, V38 asks this of each rule that can run between the moment a creating rule is chosen and the moment the creating rule runs:

> The rule fired for its record. The record was outside the creating rule's condition before the body. The body committed, and the record was not deleted. Can the record be inside the creating rule's condition afterwards?

When the question names `chosenWith`, the record was also in that rule's condition when the rules were chosen. The definition is the KDoc of `canTakeItsOwnRecordInto` in `RuleBodyQuestions.kt` (near line 52). The answers are the enum `TakingIn` in the same file: proven that the body cannot take the record in, not proven, or could not tell. The tests are in `/Users/daveclay/code/velle/compiler/src/test/kotlin/velle/prohibitions/RulesKeepOneRecordLimitTest.kt` (19 tests). The tests pin all of V38, so port only the tests whose answer depends on this question.

Gap 3 and Gap 4 are the same kind of question about a body's effect, asked of a different condition. One function with a parameter for the condition may serve both.

## What to report back

For each gap, report:
- what you built, and the commits that built it;
- the examples in this brief that the condition solver now settles, and any that the condition solver still does not settle, with the reason;
- whether the change altered any existing verdict in this repository's reports. List every changed verdict, because a changed verdict may be a new false alarm.

Report every form you found that the SMT solver reads and that this brief does not name. The comparison in Velle will look for such forms, and an early list saves a round.

Do not change anything under `/Users/daveclay/code/velle`. Velle's copy of this code is updated separately, from your commits.
