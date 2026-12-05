# How the compiler calls the solver

The compiler proves a spec with the Z3 [SMT solver](GLOSSARY#smt-solver), which it carries inside its own jar and starts afresh for every question, with a fixed limit on the solver's work.

This page describes the code in `compiler/src/main/kotlin/velle/solver/`, `compiler/src/main/kotlin/velle/translation/ConditionProver.kt`, and the checks that call them, as it is. It is for someone working on the compiler. How a condition or a rule body becomes the formulas the solver is asked about is the companion page, [How Velle is translated for the solver](Translation-for-the-solver). What each check means for an author is in [`checks.md`](checks); this page links to it rather than restating it.

## 1. Z3 through JavaSMT

The solver is Z3, version `4.17.0-1009b13`, called through JavaSMT, version `7.0.0`, a Java library that gives one interface over several SMT solvers. Both versions are set in `compiler/build.gradle.kts` (`javaSmtVersion`, `z3Version`); the Z3 build is the one JavaSMT names in its own published dependencies and is tested with. The compiler depends on `org.sosy-lab:java-smt` and on `org.sosy-lab:javasmt-solver-z3`, the jar of Z3's Java bindings.

One object starts the solver: `velle.solver.Solver`, in `Solver.kt`. No other code creates a JavaSMT context, loads a native library, or calls Z3's own Java classes (`com.microsoft.z3`); `compiler/CLAUDE.md` states that as a rule for the code.

## 2. The native library, carried in the jar

Z3 is a native library, a different file for each operating system and processor. The compiler carries it for five machines, each a folder of two files: `libz3`, the solver, and `libz3java`, the Java bindings that call it.

| Folder | Files |
|---|---|
| `macos-arm64` | `libz3.dylib`, `libz3java.dylib` |
| `macos-x64` | `libz3.dylib`, `libz3java.dylib` |
| `linux-arm64` | `libz3.so`, `libz3java.so` |
| `linux-x64` | `libz3.so`, `libz3java.so` |
| `windows-x64` | `libz3.dll`, `libz3java.dll` |

The Gradle task `packZ3Natives` copies the published files from the configuration `z3Natives` into `build/z3-native-resources/z3-natives/<folder>/`, renamed to the names each file links against, and the folder is a resource folder of the main source set. So `compiler.jar` and the skill's `velle.jar` (task `skillJar`) both hold `z3-natives/<folder>/libz3.<extension>` and `libz3java.<extension>`.

At run time:

1. `Platform.current()` reads `os.name` and `os.arch`, and `Platform.nativeFolder` names the folder: `macos`, `linux`, or `windows`, then `arm64` (`aarch64`, `arm64`) or `x64` (`amd64`, `x86_64`). Any other machine has no folder.
2. `Z3NativeFiles.unpackedFolder` copies the two files of that folder to a temporary folder `velle-z3-<n>`, once per platform for the life of the process, and marks them to be deleted when the process ends.
3. `Solver.solverContext` hands JavaSMT a loader that calls `System.load` on those files by absolute path (`Z3NativeFiles.libraryFile`). JavaSMT never searches `java.library.path` or an installed Z3.

`Z3NativeRequirementsTest` reads the carried files and pins what each machine needs: glibc 2.38 and the C++ library of GCC 13 or later on Linux, macOS 15 or later, and Microsoft's Visual C++ runtime on Windows.

## 3. A machine the solver cannot run on

`Solver.start` returns `SolverStart.CannotStart` with a message from `SolverCannotStart` in two cases:

- **No folder for this machine** (`noLibraryFor`): "The Velle compiler cannot run on this machine, SunOS on sparcv9. It proves a spec with the Z3 solver, which it carries for other machines only. It runs on macOS 15 or later on Apple and Intel processors, on Linux on x64 and arm64, and on Windows on x64."
- **The library did not load** (`libraryDidNotLoad`): JavaSMT reports it as an `InvalidConfigurationException` caused by an `UnsatisfiedLinkError`. The message names the machine, says nothing in the spec caused it, says what the operating system needs, and ends with "The system said:" and the system's own reason. Any other cause of that exception is a fault in the compiler's configuration and is thrown on.

`Solver.forOneQuestion` turns `CannotStart` into the exception `SolverUnavailable`, and remembers it, so every later question throws at once. `Cli.unlessTheMachineCannotRun` catches it and ends the command with the message and exit code 3 (`CommandOutcome.MACHINE_CANNOT_RUN`), before any diagnostic of the spec. `Generate.kt`'s `main` does the same for code generation. `SolverCannotStartTest` pins each message, and `ComparingConditionsTest`, `a solver that cannot start stops the command with exit code 3 and says nothing of the spec`, pins the exit code. A test stands in for another machine with `Solver.askingAsOn(platform) { ... }`.

## 4. A fresh solver for every question

`Solver.forOneQuestion` returns a new `RunningSolver`, a new JavaSMT `SolverContext`, each time it is called. The native files are unpacked and loaded only by the first call. `ConditionProver` calls it once for each question it has not answered before, and closes the solver when the question is answered (`askedOfAFreshSolver`, `bodyAskedOfAFreshSolver`, `keepsTheProhibition`).

The reason is that an answer must not depend on the order the questions are asked in. Z3 learns as it works, and a context asked one question can answer the next one differently, or in a different number of steps. A fresh context makes the answer, the example, and the step count a property of the question alone. `ComparingConditionsTest`, `every spec gets the same diagnostics when its questions are asked in another order`, validates every spec under `examples/` and `working-docs/examples/survey/` twice, the second time with every question asked first in the opposite order, and pins that the diagnostics are the same. `CorpusConditionsTest`, `every spec gets the same answers in the same steps twice, in either order`, pins the answers and their steps.

One `ConditionProver` question can still put several queries to its one context: a body question asks once for each base shape (`RuleBodyQuestions.staysInItsCondition`), and a prohibition question asks once for an existing record and once for each created record, for each base (`NeverQuestions.askedFor`). Each query gets a prover environment of its own (`RunningSolver.ask`, `newProverEnvironment`), and the order of those queries is fixed by the code, so the answer is still a property of the question.

## 5. The step limit

Every query is limited to 200,000 of Z3's own steps (`Solver.STEP_LIMIT`), set as Z3's `rlimit` through JavaSMT's option `solver.z3.furtherOptions`. The limit counts steps, never seconds, so the same question gets the same answer on every machine however fast it is.

A query that spends the limit is answered `Satisfiability.CouldNotTell`: JavaSMT turns Z3's reason "canceled" into an `InterruptedException`, which `RunningSolver.check` and `RunningSolver.ask` catch. That becomes "not proven" (`NotProvenReason.SolverCouldNotTell`), which no check accepts, and which a message words as "the question takes more work than the compiler allows itself" (`AnswerInWords.notProven`). `SolverTest` pins it with a question Z3 cannot decide, whether the sum of two cubes can be a cube: `a condition the solver cannot decide stops at the step limit and is answered could not tell`, `the same conditions asked twice get the same answer`, and `a spent step limit does not stop the next question to the same solver`.

`RunningSolver.ask` also returns the steps a query took. Z3 reports one running count for a context, so a query's own steps are what the count grew by (`stepsSinceLastQuestion`).

## 6. The three answers

The solver answers a query with a `Satisfiability`: `NeverHolds` ([unsatisfiable](GLOSSARY#satisfiable)), `CanHold` with a value for each formula asked for ([satisfiable](GLOSSARY#satisfiable)), or `CouldNotTell`. The question classes in `translation/` turn it into a `ConditionAnswer`, one of the three answers [`checks.md` V9](checks#v9--refinement-overlap-and-exhaustiveness) names:

| Solver's answer | What follows | `ConditionAnswer` |
|---|---|---|
| `NeverHolds` | nothing | `Proven` |
| `CouldNotTell` | nothing | `NotProven(SolverCouldNotTell)` |
| `CanHold` | the example is built and replayed (section 7); the evaluator agrees | `ShownWrong(example)` |
| `CanHold` | the evaluator disagrees, and the formulas met an unknown | `NotProven(ThroughUnknowns)` |
| `CanHold` | the evaluator disagrees, and the formulas met no unknown | `NotProven(FaultInVelle)` |
| `CanHold` | the solver's values are not ones a field can hold, such as a decimal with no end like 1/3 | `NotProven(ThroughUnknowns)` when an unknown was met, `NotProven(ExampleNotBuilt)` otherwise |
| not asked | a rule that fires on `leaving`, a prohibition that reads the clock, a condition over no known shape | `NotProven(NotAsked)` |

The table is `ConditionQuestions.canAllHold`, `answerFromExample`, and `verdictOnReplay` in `ConditionQuestion.kt`, and the same steps in `RuleBodyQuestions` and `NeverQuestions`. A prohibition question has one more case: an example whose records already break an assumed prohibition before the body is a state the runtime never reaches, and is "not proven" (`ProhibitionReplayed.NotAStateTheRuntimeReaches`).

A check reads an answer through `ProverVerdict` (`AnswerInWords.kt`):

- `proven` lets the check pass. Nothing else does.
- `exampleInWords` is the example for a `ShownWrong` answer, as "a Purchase with amount 100 and member the Member below, and a Member with tier "gold"" (`Example.describedInWords`). A reference says whether its record is described below or above it. When the example describes several records of one shape, each is named by its place among them, as "a first LineItem" and "a second LineItem", and a reference names that place, as "the first LineItem below". A captured value is told after the record's fields, by its name, as "readyOn 2026-01-02", and the values of a `many` field as a list, as "options ["A"]". `ExampleInWordsTest` pins the wording.
- `notProvenInWords` is the clause after "because" for a `NotProven` answer. For unknowns it names up to three of the expressions the translation did not work out, and the reason when there is one (`AnswerInWords.notWorkedOut`).
- `checkAddsNothing` is true for a proof and for a fault in Velle. A fault in Velle is reported once, as its own V9 diagnostic, by `Validator.reportFaultsInVelle` from `ConditionProver.faults`, with the message of `FaultInVelleMessage`; the check that asked adds nothing beside it. `ComparingConditionsTest`, `a fault in Velle is a diagnostic of its own, and the check that asked adds nothing`, pins it.

`ConditionQuestionsTest` pins the answers one by one, among them `an example the evaluator confirms is shown wrong`, `an example the evaluator disagrees with, through an unknown, is not proven`, `an example the evaluator disagrees with, through no unknown, is a fault in Velle with its own message`, and `a case in which eval throws becomes an unknown`.

## 7. The replay of the solver's example

When the solver says the formulas can hold, the compiler checks its example against the real runtime before it shows it to an author.

1. With each question, the solver is asked for the value of `this`, of each field the translation read (`read!<n>!id`, `read!<n>!present`, `read!<n>!value`), of each captured value it read (`captured!<n>`), of `now` and `today` when they were read, and of each constant of a `uuid` or extension type the conditions name (`constant!<n>`) (`ExampleValues.wanted`). The second search for an example of a broken prohibition also asks which values it put in a `many` field of values (`put!<n>`). A value the solver left open is `Unassigned`, and any value does. A text Z3 prints as a joining of single characters is read back by `JoinedCharacters`.
2. `ExampleValues.example` builds an `Example`: records named by the solver's numbers, each field's value as the evaluator holds it, each captured value by its refinement and name (`Example.captured`), and a clock. A `many` field of values holds the values the solver put there, as a `Value.VVals`. A `uuid` field whose number is a constant's is that constant, and any other is a `uuid` that is none of the spec's constants (`uuidOf`). The zone is the one that puts the solver's `now` on its `today` (`clockOf`).
3. `Replay` makes the records in a `VelleSystem` of its own, with every act kept and its clock at the example's moment (`madeRecords`), a value of a type declared by its words held by that system's own type (`heldByTheTypesOf`), and reads each condition of the subject with `eval` (`Replay.of`). A captured value is given to the runtime as the values a record captured when it entered the refinement (`giveCapturedValues`), so the runtime reads the record as one that has been in the refinement since. For a body it also applies the rule's changes with no other rule fired (`applyWithNothingFired`) and reads the condition again (`Replay.ofBody`). For a prohibition it checks that no assumed prohibition was already broken, applies the body, and looks for a remaining record the prohibition forbids (`Replay.ofProhibition`). For V38 the replay is of a whole commit and not of one condition or one body: the example's other records are made, the subject is made with no field set, one commit gives it every field the example names with every rule fired as the runtime fires them, and the transaction is undone, once with sibling firings in declaration order and once reversed (`Replay.ofEntering`). Its answer is in which orders a record the prohibition forbids was left.
4. Z3 makes up a text such as `"!2!"` when it needs one that differs from the others. Before the replay, each such text is replaced by a letter, "A" for the first one read and "B" for the next, the same letter for the same text, and never a letter the example already holds (`Example.withReadableTexts`). Every other text is kept, so a text the spec compares with a literal keeps its value. The example with letters is replayed first and is the one shown when the evaluator agrees with it. When the evaluator does not, the example is replayed as the solver gave it, and that one decides the answer (`Example.replayedWithReadableTexts`).
5. If the evaluator agrees, the answer is "shown wrong". If it disagrees, the answer depends on whether the formulas met an unknown, as section 6 says: through an unknown, the solver chose a value the runtime would not give, and the answer is "not proven"; through none, the translation and the evaluator disagree on a form both claim to read the same way, and that is a fault in Velle.

`TranslationMatchesEvalTest` is the first check on the translation, over expressions built at random. The replay is the second, over every example a real question produces. `BodyTranslationMatchesRuntimeTest` and `NeverTranslationMatchesRuntimeTest` pin it for bodies and prohibitions.

## 8. The answers kept

`ConditionProver` keeps every answer for the life of the object, so a question asked twice is asked of the solver once:

- a condition question by its base shape and its list of conditions (`answers`, keyed by `ConditionQuestion`);
- a body question by the rule's name (`bodyAnswers`);
- a prohibition question by the rule's name, the prohibition's place in the spec, and the `FiringMoment` (`prohibitionAnswers`).

`ConditionProver.asked` lists the condition questions in the order first asked. The `Validator` holds one `ConditionProver` for one run (`Validator.conditions`), so V2, V4, V8, V16, and A4 share one body answer per rule. The diagrams hold one of their own (`RefinementComparison` in `StateFlowGen.kt`), so they draw two states as exclusive only where the solver proves it. A test may hand the `Validator` a `ConditionProver` whose `asking` forces an answer, as `ComparingConditionsTest` does to produce a fault in Velle.

## 9. Which checks call the solver

Every call goes through `Validator.conditions`, the validator's `ConditionProver`.

| `ConditionProver` call | Reached through | Checks |
|---|---|---|
| `canAllHold` | `firingTogether`, `neverFireTogether` (`validation/RuleDisjointness.kt`) | [V1](checks#v1--one-writer-disjointness), [V15](checks#v15--confluence-coarse) (`OneWriterCheck.kt`, `CoFiring.kt`), [V23](checks#v23--delete-statement-legality-coarse) (`DeleteStatementChecks.kt`), [V24](checks#v24--referential-completeness-coarse) (`ReferentialCompletenessCheck.kt`) |
| `canAllHold` | `ruleReaching`, `deleteReaching`, `deleteExcludes` (`validation/DeleteScope.kt`) | [V5](checks#v5--freeze-disjointness) (`FreezeCheck.kt`), [V25](checks#v25--existence-dependency-coarse) (`ExistenceDependencyCheck.kt`), [V27](checks#v27--the-deletion-gate) (`DeletionGateChecks.kt`), [V28](checks#v28--deletion-stranding) (`DeletionStrandingCheck.kt`), A2 and A6 (`DeletionAdvisories.kt`, `DeletionGateChecks.kt`) |
| `canAllHold` | `noRecordMeets` (`validation/ContradictingStatementsCheck.kt`) | [V39](checks#v39--a-condition-no-record-can-meet) |
| `coverEvery` | `checkSomeRequestIsAccepted` (`validation/ContradictingStatementsCheck.kt`) | [V40](checks#v40--an-act-every-record-of-which-is-forbidden) |
| `coverEvery` | `TransientActChecks.kt` | [V18](checks#v18--transient-totality-every-request-gets-a-response-coarse) |
| `leavesItsCondition` | `leavesItsCondition`, `isGuarded` (`validation/GuardChecks.kt`) | [V2](checks#v2--disarm-proof), [V4](checks#v4--boundaryapparatus-both-ways) (`GuardChecks.kt`), [V8](checks#v8--fold-obligations-and-tolerance-coverage) (`FoldCheck.kt`), [V16](checks#v16--quiescence-coarse) (`QuiescenceCheck.kt`), A4 (`DriftPartitionAdvisory.kt`) |
| `keepsTheProhibition` | `keepsTheProhibition` (`validation/NeverProofs.kt`) | [V10](checks#v10--never-obligations-and-spend-tracking) (`NeverObligationCheck.kt`), [V26](checks#v26--deleters-join-never-induction) and [V29](checks#v29--a-firing-with-no-caller-joins-never-induction) (`NeverInductionChecks.kt`) |
| `canTakeARecordInto` | `firstThatTakesIn` (`validation/OneRecordLimitCheck.kt`), beside `firingTogether` for the record both rules fire for | [V38](checks#v38--the-rules-keep-a-limit-of-one-record) |
| `firingsAgainstTheProhibition` | `rowsAnswered` (`validation/TransactionConsistencyCheck.kt`), which asks `translation/TransactionQuestions.kt` about an act's commit and several rule bodies in a row, each reading the state the one before left | [V41](checks#v41--a-rule-and-a-prohibition-that-cannot-both-take-effect) |
| `faults` | `reportFaultsInVelle` | [V9](checks#v9--refinement-overlap-and-exhaustiveness) |

`ComparingConditionsTest` pins the condition questions check by check, for V1, V5, V15, V18, V23, V24, V25, V27, V28, and A6. `GuardProofTest` pins the body question and `NeverProofTest` the prohibition question. `ContradictingStatementsTest` pins V39 and V40. `TransactionQuestionsTest` pins the transaction question and `TransactionConsistencyTest` pins V41.

Two decisions still read the spelling and never ask the solver:

- **Which rules V2 holds to the question.** A rule is held when it can fire again for the same record, behind `after commit` or on a schedule, does not fire on `leaving`, and its condition has a part written with `not` (`marksItselfGuarded`, `heldToItsGuardByV2`, `checkBoundaryAndDisarm` in `GuardChecks.kt`). Whether the body then takes the record out of its condition is the solver's answer.
- **[V12](checks#v12--singular-reference-proofs)**, which accepts `(Refinement for x)` as one record, asks the solver nothing. It looks for the prohibition that limits a record to one member of the refinement, by its spelling, since the translation does not work out a count (`validation/SingularProofCheck.kt`). `SingularProofCreationGuardTest` pins it.

## Related pages

- [How Velle is translated for the solver](Translation-for-the-solver): the formulas each question hands the solver, with worked examples.
- [`checks.md` V9](checks#v9--refinement-overlap-and-exhaustiveness): the three answers and the solver's limit as an author meets them.
