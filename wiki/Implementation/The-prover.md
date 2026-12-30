# The prover

The prover is the part of Velle that answers the validator's questions about conditions and rules. An author meets the prover only through the checks in [`checks.md`](checks): an error that shows how a statement goes wrong, or a notice that says what the compiler could not settle. This page is for someone working on the compiler. The page describes how the prover is built, names the source files and the tests, and links to `checks.md` for what each check means.

## Where the prover sits

The prover is the Gradle module `:prover`, in the directory `prover/`, with the package `velle.prover`. The compiler depends on the module at run time only. No class of the compiler names a class of the prover: the compiler asks through the interface `velle.proof.Prover`, and `velle.proof.Provers` finds the implementation through Java's `ServiceLoader`. The service file is `prover/src/main/resources/META-INF/services/velle.proof.ProverProvider`, and the implementation is `velle.prover.engine.TableauProver`. A check asks its questions through `velle.proof.ProverAnswers`, which asks each question once and keeps the answer. When no prover is on the classpath, the validator stops with an error that says so.

The prover reads the compiler through its public classes: the parser, `velle.Model`, and the runtime.

## The questions

`velle.proof.Prover` has five questions.

- `canAllHold`: can some conditions over one record all hold at once? Most checks ask this question, through [V9](checks#v9--refinement-overlap-and-exhaustiveness).
- `staysInItsCondition`: does a rule's body take its record out of the rule's own condition? [V2](checks#v2--disarm-proof), [V4](checks#v4--boundaryapparatus-both-ways), [V8](checks#v8--fold-obligations-and-tolerance-coverage), and [V16](checks#v16--quiescence-coarse) read this answer.
- `canTakeItsOwnRecordInto`: can a rule's body take its own record into another rule's condition? [V38](checks#v38--the-rules-keep-a-limit-of-one-record) asks this question.
- `gateVerdict`: can a rule write a `frozen` field or delete an `undeletable` record in the records that the requests and the rules can produce? [V5](checks#v5--freeze-disjointness) and [V27](checks#v27--the-deletion-gate) ask this question.
- `constraintVerdict`: can a rule leave a record that a constraint forbids? [V10](checks#v10--never-obligations-and-spend-tracking), [V26](checks#v26--deleters-join-never-induction), [V29](checks#v29--a-firing-with-no-caller-joins-never-induction), and [V41](checks#v41--a-rule-and-a-constraint-that-cannot-both-take-effect) ask this question.

Each answer is one of three kinds. A **proven** answer lets the check pass. A **shown wrong** answer comes with records, or with a sequence of requests, that the runtime confirms; the check reports an error. Every other answer means that the prover could not tell, and the check gives a notice.

## How the prover works inside

The core of the prover is the **tableau solver**, in `velle.prover.tableau`. A tableau is a method from logic that decides whether some statements can all be true by trying to draw a small world in which they are. The class `Tableau` draws placeholder records, such as "an Invoice" and "a Payment of this", and splits into cases at each `or`. A case in which two statements clash closes. When every case closes, the conditions cannot hold together, which is a proof. When a case stays open, the tableau builds an example from the case, and the example is checked before anyone sees it. A case that holds a form the tableau reads only as an unknown value, such as the length of a text, `lowercase`, a pattern built from pieces, or a product of two fields, is shown possible only when tried values give an example that the evaluator accepts (`ValueTrials.kt`).

Before the tableau runs, `velle.prover.conditions` reads each refinement, rule, and constraint once and turns it into a resolved condition, so that `exists Payment for this` and `count(payments) > 0` become the same object. A part that the prover cannot read, such as a `like` pattern built from pieces, stays an unresolved item with its original text, and an answer that depends on such a part names the part in the notice.

The questions about a rule's body are in `BodyQuestions`. The questions about what a rule does to a constraint or a gate are the **refusal analysis**, in `Refusals`, `RefusalCheck`, and `RefusalAnswers`. The refusal analysis follows every rule that a transaction sets off and decides whether the transaction can end in a forbidden state.

## Searching for a sequence of requests

For the gate question and the constraint question, a forbidden state is an error only when a sequence of requests leads to the state. `WitnessSearch` looks for such a sequence: a list of steps from an empty system, each a request, a tick of a schedule, or a record put in from outside. `velle.prover.engine.RuntimeWitness` then runs each step through Velle's runtime, and the sequence counts only when the runtime ends each step with the records the search said. When no sequence is found, `RuntimeWitness.confirmRecords` puts the records of the notice into a fresh runtime and sets the rule off from them, through a request, a tick, or a tick at an earlier moment for a rule that fires when a record leaves its condition. [Searching for a sequence of requests](checks#searching-for-a-sequence-of-requests) in `checks.md` says what the author reads.

Every compile tries sequences of up to 6 steps, and `velle validate --search-longer` tries up to 12. Every limit of the prover counts steps or states, never seconds, so a spec gets the same answer on every machine.

## Examples in the author's terms

`velle.prover.engine.ExampleForVelle` turns an example of the tableau into the records of Velle's runtime, and keeps only the fields that the question reads. The compiler confirms each example through `velle.proof.Replay` before a message shows the example, and the words of the message never name a part of the prover.

## Tests and reports

- `./gradlew :prover:test` runs the prover's own tests, under `prover/src/test/`.
- The compiler's tests under `compiler/src/test/kotlin/velle/` pin what each check reports with the prover on the classpath. `compiler/src/test/kotlin/velle/diagnostics/NoticesWhereTheProverCannotTellTest.kt` pins the notices.
- `./gradlew :prover:validateCorpus` validates every spec under `examples/`, `working-docs/examples/survey/`, `compiler/src/test/resources/diagnostics/`, `prover/examples/`, and `prover/mutants/`, and writes `prover/reports/corpus-validation.md`. A change to the prover is read against that report.
