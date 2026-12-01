# OQ281 — Does the compiler check a whole commit, an act and every rule it sets off, against the spec's prohibitions?

**Status:** opened 2026-12-01 from a conversation with Dave about the validator and the solver. Investigated the same day. D1 to D5 decided 2026-12-01. Needs no decision. The two checks of D5 are built, as V39 and V40. The three stages of section 3 are not started.

**In plain terms:** A product owner writes rules one at a time, and each can read well alone. The mistakes that matter are in how several rules behave together when one request sets them all off. Today the compiler checks one rule at a time, so it misses statements that contradict each other across several rules, and it calls a set of rules that together are consistent a contradiction.

**See:** `wiki/Normative/checks.md` V10, V29, and V38, the three checks this changes. `wiki/Normative/evaluation.md`, "Processing one commit", for what the runtime does with one request. Reference §21 for what a prohibition means. `working-docs/QUESTIONS.md` for OQ53 (correct specs the checks refuse), OQ275 (the order two rules fire in), OQ279 and OQ280 (V38, the one check that follows a whole commit today).

---

## 1. What runs today

In this file, "the act's transaction" means one accepted act and every rule firing that runs before its transaction closes: the rules the act sets off, the rules their writes set off, and so on (`wiki/Normative/evaluation.md`, "Processing one commit", steps 5 and 6). A rule behind `after commit` or on a schedule runs in a transaction of its own and is not part of it.

Labels used in this file:

- D1, D2, D3, D4, D5: the five decisions in section 2.
- Survey 69: `working-docs/examples/survey/69-whole-commit-chain-accepted.velle`.
- Survey 70: the spec that was `working-docs/examples/survey/70-whole-commit-repair-refused.velle`. Stage 3 made the compiler accept it, and its spelling now stands in `compiler/src/test/kotlin/velle/GuaranteeAtTransactionCloseTest.kt`.
- Survey 71: now `compiler/src/test/resources/diagnostics/V40-every-record-of-an-act-forbidden.velle`.
- Survey 72: now `compiler/src/test/resources/diagnostics/V39-refinement-no-record-can-be-in.velle`.

### What the compiler checks across rules

- **A prohibition is proven one rule firing at a time.** V10 asks the solver, for each rule that assigns a field the prohibition reads: the prohibition held before this one body, can a forbidden record be there after it? (`NeverQuestions.keepsTheProhibition` in `compiler/src/main/kotlin/velle/translation/NeverQuestions.kt`.) For a firing inside the act's transaction the solver is not told that the rule's own condition held, and is told only the prohibitions no rule can change (`FiringMoment.ANY` and `conditionHeld` in the same file).
- **A record a rule creates inside the act's transaction is checked against nothing.** V29 covers only a rule that fires with nobody asking, on a schedule or behind `after commit` (`checkUncalledCreations` in `compiler/src/main/kotlin/velle/validation/NeverInductionChecks.kt`).
- **Two rules are compared as a pair, never as a chain.** V1 (two writers of one field), V15 (the order two rules fire in), and V16 (rules that set each other off without end) each look at two rules, mostly by the fields each reads and writes (`compiler/src/main/kotlin/velle/validation/CoFiring.kt`, `QuiescenceCheck.kt`).
- **V38 is the one check that follows the act's transaction.** It covers one spelling of one constraint, `never (Owner where count(Refinement where field == this) > 1)`. The solver gives a record, and the compiler runs the runtime on it in both firing orders (`compiler/src/main/kotlin/velle/validation/OneRecordLimitCheck.kt`; `compiler/src/test/kotlin/velle/RulesKeepOneRecordLimitTest.kt`).

### What that misses, and what it refuses wrongly

Every case here is pinned by `compiler/src/test/kotlin/velle/WholeCommitProbeTest.kt`. Surveys 71 and 72, two further contradictions the compiler accepts, are shown under D5.

**Survey 69 validates, and the runtime refuses every `Order`.** Three declarations each read well alone. Together they instruct and forbid the same thing. Test: "an order approved and shipped by two rules at its own commit, beside a constraint that no order is shipped unpaid, validates and every Order is refused".

```velle
-- working-docs/examples/survey/69-whole-commit-chain-accepted.velle

act Order { total: decimal }            -- a kept act: a request that is stored when accepted

act Payment {                           -- a kept act that names the order it pays
    order: one Order                    -- so no Payment can exist before its Order is stored
    amount: decimal
}

shape Approval { order: one Order }     -- a record only a rule creates
shape Shipment { order: one Order }     -- a record only a rule creates

shape ApprovedOrder = Order where exists Approval for this   -- a refinement: the orders with an approval

rule Approve when Order {               -- fires inside the Order's transaction, for every Order
    Approval from { order: this }       -- creates the approval, which takes the Order into ApprovedOrder
}

rule Ship when ApprovedOrder {          -- fires from Approve's commit, still inside the Order's transaction
    Shipment from { order: this }       -- creates the shipment
}

-- a constraint, checked when the transaction closes: no order is shipped unpaid.
-- V10 asks nothing, since no rule assigns a field it reads. V29 asks nothing, since
-- neither rule fires with nobody asking. The compiler accepts the spec.
never (Order where exists Shipment for this and not exists Payment for this)
```

**Survey 70 is refused by V10, and the runtime accepts the `Payment` and ends with the invoice settled.** One rule leaves the books in a state the guarantee forbids, and a second rule puts them right before the transaction closes, which is when a prohibition is checked (Reference §21). Test: "a payment that leaves an invoice paid and unsettled until a second rule settles it in the same transaction is refused by V10, and the runtime accepts it".

```velle
-- survey 70, as it stood before stage 3 (now in compiler/src/test/kotlin/velle/GuaranteeAtTransactionCloseTest.kt)

act Invoice {
    total: decimal
    paid: decimal initially 0           -- a stored field a rule assigns
    settled: boolean initially false    -- a stored field a rule assigns
}

act Payment {
    invoice: one Invoice
    amount: decimal
}

shape PaidUnsettled = Invoice where paid >= total and not settled   -- a refinement

rule ApplyPayment when Payment {        -- fires inside the Payment's transaction
    invoice.paid = invoice.paid + amount   -- can take the invoice into PaidUnsettled
}

rule Settle when PaidUnsettled {        -- fires from ApplyPayment's commit, in the same transaction
    settled = true                      -- takes the invoice out again
}

-- a guarantee, since rules assign the fields it reads. V10 asks the solver about
-- ApplyPayment's body alone, finds an invoice it leaves paid and not settled, and
-- refuses the spec: "rule 'ApplyPayment' breaks it".
never (Invoice where paid >= total and not settled)
```

A third case of the same kind is already pinned. In `compiler/src/test/kotlin/velle/NeverProofTest.kt`, "a nightly rule may read a prohibition a commit-triggered rule must not, since every prohibition holds between transactions", a rule that adds a deposit's amount to a balance is refused when it fires inside the transaction that created the deposit, because the proof of that one firing may not take `never (Deposit where amount <= 0)` as holding. Read over the whole transaction, either the deposit breaks that prohibition and the transaction is refused, or the amount is above zero and the balance stays at or above zero.

### What already exists to build on

- **The solver can already say whether one body takes a record into a rule's condition.** `canTakeARecordInto` in `compiler/src/main/kotlin/velle/translation/RuleBodyQuestions.kt`. That is the step that decides which rule fires next.
- **A body is translated as a state before and a state after.** `TranslatedBody` in `compiler/src/main/kotlin/velle/translation/BodyTranslation.kt`. It holds one body. A chain needs the state after one body to be the state before the next.
- **The compiler can already run the runtime on a record the solver gives.** `Replay.ofEntering` in `compiler/src/main/kotlin/velle/translation/Replay.kt`, used by V38.
- **A test already runs whole sequences of acts through the runtime.** `compiler/src/test/kotlin/velle/proofrun/SequenceExplorer.kt`, which checks the validator's own claims on every accepted spec.

### Two ways to build it

- **Find a break.** The solver proposes an act and the records around it. The compiler runs the runtime on them, as V38 does. A break the runtime confirms is an error. This can show a spec wrong. It can never show a spec right.
- **Prove there is none.** The compiler translates the act and each body in turn as one chain and asks the solver whether the transaction can close in a forbidden state. "Never" is a proof. This is what accepting survey 70 needs. It is the larger build: the chain, which rules fire and in which order, and a limit on how long a chain is followed.

### What is not known

- **How many specs under `examples/` a new error would refuse.** Nothing measures it until the check exists. The first work item of a build is to run it over `examples/` and the survey folder and report every new error before any is made to block.
- **Whether a break the solver finds starts from a state the system can reach.** The solver picks any state that keeps every prohibition. OQ280 asks this of V38 and is not decided. Its answer applies here unchanged.

### What this file leaves to other OQs

- The order two rules fire in within one commit: OQ275 and OQ16.
- The cases where V38 says nothing: OQ279.
- A `count` or an `exists` the solver does not work out (`checks.md` V9): OQ53 and OQ278. Survey 69 turns on `exists`, so a proof for it needs the solver to follow an `exists` over a record a rule creates. Finding its break by running the runtime does not.

## 2. What to decide

### D1. The compiler checks the act's transaction as a whole against every constraint and guarantee · Decided 2026-12-01

Does the compiler refuse a spec in which an accepted act sets off rules that leave the transaction in a state a constraint or a guarantee forbids, as survey 69 does?

Recommendation: yes. The spec in survey 69 can never accept an `Order`, and nothing tells its author before the system runs. This is the kind of mistake the validator exists to report.

**If we do it**
- Pro: a set of rules that together refuse a request is reported at compile time, with the act and the rules by name, where today the caller is refused at run time through no fault of theirs.
- Pro: it leans on the principle that a rejection must reach a human with what was rejected and why. Today the human it reaches is the caller, who cannot fix the spec.
- Con: specs that compile today may stop compiling. How many under `examples/` is not known (section 1, "What is not known").
- Con: the error can rest on a starting state the system never reaches, until OQ280 is decided.
- Con: compile time grows with the number of acts, rules, and prohibitions. Nothing measures by how much yet.

**If we don't**
- Pro: nothing that compiles today is refused.
- Con: survey 69 and every flow like it stay accepted, and are found only when a request is refused in a running system.
- Con: V38 stays a special case for one spelling of one constraint, and OQ279 and OQ280 are answered for it alone.

#### Proposed changes

- `compiler/src/main/kotlin/velle/validation/`: a new check that, for each exposed act and each constraint or guarantee, follows the act's transaction.
- `wiki/Normative/checks.md`: a new entry for the check, and V38 described as one case of it.
- `wiki/Reference/Reference-21-never.md`, "What the compiler checks": the new check in a product owner's words.
- `working-docs/examples/survey/69-whole-commit-chain-accepted.velle`: becomes a refused spec and is renamed.
- `compiler/src/test/kotlin/velle/WholeCommitProbeTest.kt`: the first test turns from "validates" to the new error.

**Decided:** yes (Dave, 2026-12-01). The same day Dave corrected the reason given above: "The purpose of the validator is not preventing refusal, it's preventing inconsistent logic from being written." A request the spec refuses is the spec working. Read every mention above of a refused caller as how a contradiction shows at run time, not as what is wrong. D4 states the test.

### D2. The check is an error only when the runtime confirms a break, and says nothing when it cannot tell · Decided 2026-12-01

When the check cannot show a break and cannot prove there is none, does the compiler stay silent and leave the constraint to the runtime, as you decided for V38 on 2026-11-30 (OQ276, D2 and D3)?

Recommendation: yes for a constraint. A constraint is already checked when every transaction closes, so silence loses nothing the runtime does not catch. An error the compiler cannot back with a run would refuse correct specs, which is what OQ53 lists.

**If the compiler stays silent when it cannot tell**
- Pro: every error comes with an act and records the runtime was run on, so no correct spec is refused for what the solver could not follow.
- Pro: the first build is the smaller one, "find a break" in section 1.
- Con: an accepted spec is not a proven one. A flow the solver cannot follow, such as one through a `for each`, is still found only at run time.

**If the compiler refuses whatever it cannot prove**
- Pro: an accepted spec has no act that its own rules refuse, within the length of chain followed.
- Con: every flow through a form the solver does not work out (`checks.md` V9 lists them) is refused, whether or not it is wrong. Survey 69 itself reads `exists`.
- Con: it needs the larger build, "prove there is none", before it can accept anything.

#### Proposed changes

- `wiki/Normative/checks.md`, the new entry: the check errors on a confirmed break and says nothing otherwise, in the words V38 uses.

**Decided:** not silent. For now the compiler emits a note when it cannot tell, and the note does not stop the compile (Dave, 2026-12-01). His reason: "I want to know when that happens while I'm working on velle itself, so we can potentially close gaps instead of not knowing when they are hit." My reading, not his words: the note names the act, the prohibition, and what the compiler could not follow, it prints on every compile, and whether authors other than Dave see it is decided before Velle is published, as OQ271 is for the replay.

### D3. A guarantee is judged where the transaction closes, not after each rule · Decided 2026-12-01

Does the compiler accept survey 70, in which rule `ApplyPayment` leaves an invoice paid and not settled and rule `Settle` settles it before the transaction closes?

Recommendation: yes, as a second step after D1. Reference §21 says a prohibition is about the transaction as it closes. V10 holds each rule to it alone, which is stricter than the meaning, and its message tells the author to put the books right "in the same commit" when the runtime already lets a second rule do so.

**If we do it**
- Pro: a product owner can say "a payment is applied" and "a paid invoice is settled" as two rules, which is how they would say it, and not fold both into one body to satisfy the compiler.
- Pro: the case in `NeverProofTest` named in section 1 is accepted for the same reason.
- Con: it needs the larger build, "prove there is none". A guarantee is a prohibition the compiler proves, so finding no break is not enough to accept one.
- Con: a guarantee proven over a chain is proven only up to the length of chain followed. Past that the compiler must refuse, as V10 does today, or the word "guarantee" stops meaning proven.
- Con: one rule's error becomes harder to read. Today V10 names one rule and one record. A chain's error names an act and several rules.

**If we don't**
- Pro: V10 stays simple to explain: each rule keeps each guarantee by itself.
- Con: survey 70 stays refused, and its author must write the settling into `ApplyPayment`'s body.
- Con: the compiler stays stricter than the runtime about what a prohibition means, and a spec the runtime would run correctly does not compile.

#### Proposed changes

- `compiler/src/main/kotlin/velle/translation/`: a translation of several bodies in a row, the state after one being the state before the next.
- `compiler/src/main/kotlin/velle/validation/NeverObligationCheck.kt` (V10): a rule shown to break a guarantee is refused only when no rule that fires after it in the same transaction is proven to put it right.
- `wiki/Normative/checks.md` V10 and `wiki/Reference/Reference-21-never.md`: the proof described over the transaction.
- `working-docs/examples/survey/70-whole-commit-repair-refused.velle`: becomes an accepted spec and moves to a test.

**Decided:** yes (Dave, 2026-12-01).

### D4. The error is two statements that cannot both take effect · Decided 2026-12-01

D1 as first written would refuse a spec whenever an accepted act sets off rules that leave the transaction in a forbidden state. The Reference tells authors to write that on purpose:

- Reference §21, "What the compiler checks": a prohibition that reads what the rules change is checked at the end of the transaction, after the request's own handling. Pinned by "a refusal derived from the returns sees the loan its own request creates" in `compiler/src/test/kotlin/velle/RefusalReadsAssignedFieldTest.kt`.
- `wiki/Normative/patterns.md`, "Three answers to one request": a constraint on the record the request produces is one of the three ways to answer a request.
- The spec in `compiler/src/test/kotlin/velle/StoredBeforeConstraintRuntimeTest.kt` validates: rule `RecordDeposit` creates a `Deposit` from the request, and `never (Deposit where amount > 5000)` refuses the request when the amount is too large.

Those specs are consistent. The rule and the limit can both be true of the same books, as they are for a deposit of 100. Turning away a deposit of 6000 is the logic the author wrote.

Is a spec in error when a rule and a prohibition cannot both take effect, meaning there is no state of the books in which the rule has fired inside an act's transaction and every prohibition holds when the transaction closes?

Recommendation: yes. What the compiler asks the solver is "can this rule fire and every prohibition still hold when the transaction closes?" The answer "never" is a contradiction between the rule and a prohibition.

```velle
-- working-docs/examples/survey/69-whole-commit-chain-accepted.velle, cut to the rule in question

act Order { total: decimal }            -- a kept act
act Payment { order: one Order, amount: decimal }   -- names its Order, so none exists at the Order's own commit
shape Approval { order: one Order }
shape Shipment { order: one Order }
shape ApprovedOrder = Order where exists Approval for this

rule Approve when Order { Approval from { order: this } }       -- says: every Order is approved
rule Ship when ApprovedOrder { Shipment from { order: this } }  -- says: every approved Order is shipped

-- says: no order is shipped unpaid. There is no state in which Ship has fired inside an
-- Order's transaction and this holds, so Ship and this statement contradict each other.
never (Order where exists Shipment for this and not exists Payment for this)

-- With the statement below in its place the spec is consistent. Ship can fire for an order
-- of 50 and the statement holds. An order of 2000 is turned away, as the author wrote.
--   never (Order where exists Shipment for this and total > 1000)
```

**If we do it**
- Pro: every spec the Reference and the patterns page tell an author to write keeps compiling.
- Pro: the message names two statements, a rule and a prohibition, and says they cannot both hold.
- Con: it is a proof that no firing ends with the prohibitions kept, so it needs the chain of bodies, the larger build in section 1. Running the runtime on one record cannot show it.
- Con: it leans against the principle that the compiler errors only when a statement's meaning is undefined. A rule that can never take effect has a defined meaning. The case for an error is that the spec as a whole says two things that cannot both be true, and V29 already errors on the same contradiction for a scheduled rule.

**If we don't, and any broken transaction the compiler can show is an error**
- Pro: the smaller build, by running the runtime on a record the solver gives.
- Con: it refuses the Reference's own patterns named above, and goes against the principle that for each `never` the author chooses whether a violation is refused at the door or recorded, and the language never decides that.

#### Proposed changes

- `wiki/Normative/checks.md`, the new entry of D1: the error is a rule and a prohibition that cannot both take effect. Where the compiler cannot tell, the note of D2.
- `compiler/src/test/kotlin/velle/WholeCommitProbeTest.kt`: a test that the three specs named above still validate with the check in place.

**Decided:** yes (Dave, 2026-12-01). He confirmed the understanding in these words of mine: a spec is inconsistent when two of its statements cannot both take effect, and a refused request is the system working. That it is an error and not an advisory is my reading of his word "preventing".

### D5. The same test for an act against the prohibitions, and for a refinement no record can be in · Decided 2026-12-01

Two more contradictions fall under the understanding of D4. The compiler accepts both today and says nothing.

```velle
-- working-docs/examples/survey/71-contradicting-refusals-accepted.velle

act Deposit { amount: decimal }         -- a kept act

never (Deposit where amount > 5)        -- says: no deposit above 5
never (Deposit where amount <= 5)       -- says: no deposit of 5 or less. No Deposit meets both.
                                        -- The compiler accepts the spec, and every Deposit is refused.
```

```velle
-- working-docs/examples/survey/72-empty-refinement-accepted.velle

act Deposit {
    amount: decimal
    flagged: boolean initially false
}

shape Odd = Deposit where amount > 5 and amount < 3   -- a refinement no record can be in

rule Flag when Odd {                    -- a rule that can never fire
    flagged = true                      -- the compiler accepts the spec with no error and no advisory
}
```

Tests: "two prohibitions that between them forbid every amount of a deposit validate, and a deposit of any amount is refused" and "a refinement no record can be in, with a rule over it, validates with no error and no advisory", both in `compiler/src/test/kotlin/velle/WholeCommitProbeTest.kt`.

Does the compiler refuse, as an error, an act that no request can ever satisfy and a refinement that no record can ever be in?

Recommendation: yes to both, as errors. Each is one thing to ask the solver that it can already answer, since neither involves a rule's body: "can a record meet none of the act's prohibitions?" and "can a record meet this condition?" (`canAllHold` in `compiler/src/main/kotlin/velle/translation/ConditionProver.kt`).

**If we do it**
- Pro: the three kinds of contradiction are reported the same way: a rule against a prohibition (D4), an act against its prohibitions, and a condition against itself.
- Pro: small. It needs none of the chain of bodies.
- Con: the same lean against the principle as D4. An empty refinement has a defined meaning, and by that principle it would be an advisory, silenced by an explicit spelling. There is no spelling today that says "I mean this refinement to be empty".
- Con: where a condition reads something the solver does not work out (`checks.md` V9), the compiler cannot tell. By D2 that is a note, so the number of notes grows.

**If we don't**
- Pro: nothing that compiles today is refused.
- Con: surveys 71 and 72 stay accepted, and an author finds the first only when every request is turned away and the second never.

#### Proposed changes

- `compiler/src/main/kotlin/velle/validation/`: two checks, each one call to `canAllHold`.
- `wiki/Normative/checks.md`: an entry for each, and V3, which today finds a rule that can never fire only by what the rules read and write, pointing at the second.
- Surveys 71 and 72: each becomes a refused spec and is renamed.

**Decided:** yes to both (Dave, 2026-12-01).

## 3. The build

D5 is built first, since it needs nothing of the chain. Then D1 to D4 in three stages, each merged on its own, so that what the first one reports can change the next.

### The two checks of D5

- `compiler/src/main/kotlin/velle/validation/`: a check that asks, for each refinement and each rule's condition, whether any record can meet it, and for each act, whether any record can meet none of the prohibitions over it that are checked at the door (`doorNevers`), which all read one state. Only the solver's "never" is an error. A step limit reached or a value the solver does not work out draws nothing until the note of stage 1 exists, and a note from then on.
- `wiki/Normative/checks.md`: an entry for each, and V3 pointing at the first for a rule's condition. `wiki/Reference/Reference-08-Refinements.md` and `wiki/Reference/Reference-21-never.md`: one paragraph each.
- `compiler/src/test/resources/diagnostics/`: surveys 71 and 72 move here as refused specs, and `wiki/Normative/diagnostics.md` is regenerated.
- A spec under `examples/` or a test that the new errors refuse is reported to Dave with the error, and changed only where the error is right.

### Stage 1. A transaction as a chain, and the contradiction of D4 reported as a note only

1. `compiler/src/main/kotlin/velle/translation/BodyTranslation.kt`: a body is translated from a state it is given, where today it always starts from a state of its own. The state after one body is then the state before the next. `StateAfterTheBody` already works out an `exists` and a `count` over records a body creates, which survey 69 needs.
2. `compiler/src/main/kotlin/velle/translation/`: a new class that translates one act's transaction. The first link is the act's own commit, a record no stored record points at yet. Each further link is one rule's body, for a rule the link before takes a record into the condition of (`canTakeARecordInto` asks this today for one step). It follows a chain up to a fixed number of links.
3. The same class asks the solver, for each rule that fires inside an act's transaction and each prohibition: every prohibition held before the act, the chain ran as far as this rule's firing and on to its end, can the prohibition hold when the transaction closes? "Never" is the contradiction of D4.
4. `compiler/src/main/kotlin/velle/validation/`: a new check that asks it for each act, rule, and prohibition, after a test by what the rules read and write that leaves out every rule that cannot change what the prohibition reads (`affects` in `PossibleCommits.kt`).
5. In this stage the check reports a contradiction as a note, not an error. The work item below runs it over every spec under `examples/` and the survey folder and brings the list to Dave.
6. `compiler/src/main/kotlin/velle/Model.kt` (`Diagnostic`) and `compiler/src/main/kotlin/velle/Cli.kt`: a third kind of finding beside an error and an advisory, a note, which `velle validate` prints and which does not stop the compile (D2). The check emits one when the solver cannot tell: the chain is longer than the limit, the solver reaches its step limit, or the answer rests on a value the translation does not work out (`checks.md` V9).

What the stage rests on, and where it can be wrong:

- **The order of sibling firings.** Two rules chosen at one commit run in either order. The chain follows one order and rests on V15, which is meant to refuse a spec where the order matters. OQ275 is a known case V15 accepts. A chain with two such rules in it draws a note, not an error, until OQ275 is decided.
- **The starting state.** The solver may start from any state that keeps every prohibition. For this check a state the system never reaches can only hide a contradiction, never invent one, since the error is that no state at all works. So OQ280 does not bear on the error. It bears on any example a note shows.
- **Whether a body can be translated from a given state is not yet known.** It reads as possible from `BodyTranslation.of`, which makes its own starting state in one line. If it is not, the stage stops and reports.

### Stage 2. The contradiction becomes an error

7. After Dave has read the list from stage 1: the check's contradiction is an error, with a number in `wiki/Normative/checks.md` and a message that names the rule and the prohibition and says they cannot both hold.
8. `compiler/src/test/resources/diagnostics/`: a refused spec for the message, and `wiki/Normative/diagnostics.md` regenerated.
9. `wiki/Normative/checks.md`: the new entry, with V38 described as the case of two creating rules. `wiki/Reference/Reference-21-never.md`, "What the compiler checks": the check in a product owner's words, with survey 69's spec.
10. Survey 69 becomes a refused spec and is renamed. `WholeCommitProbeTest` turns its first test to the error and gains a test that the three specs D4 names still validate.

### Stage 3. A guarantee judged where the transaction closes (D3)

11. `compiler/src/main/kotlin/velle/validation/NeverObligationCheck.kt` (V10): when the proof of one firing fails for a rule that fires inside an act's transaction, the compiler asks the chain of stage 1: the guarantee held before the act, can it be broken when the transaction closes? "Never" for every act whose transaction reaches the rule accepts the rule. Anything else is refused as today, with today's message, so a guarantee stays proven.
12. `wiki/Normative/checks.md` V10 and `wiki/Reference/Reference-21-never.md`: the proof described over the transaction.
13. Survey 70 becomes an accepted spec and moves to a test. The test in `NeverProofTest` named in section 1 turns from refused to accepted.

### After each stage

Regenerate the examples and run the full suite (`tools/work test`), as the `implement` skill says. The settled row and the deletion of this file come with the last stage.

## 4. Work items

- [x] D5: the two checks, their messages, the wiki, surveys 71 and 72. Built as V39 and V40 (`checks.md`; `compiler/src/test/kotlin/velle/ContradictingStatementsTest.kt`). No spec under `examples/` or the survey folder draws either. The checks found two faults in how a solver's example is made into records, both fixed and pinned by `compiler/src/test/kotlin/velle/translation/ExampleOfOpaqueValuesTest.kt`: a `uuid` equal to a constant of the spec, and a value of a type declared by its words.
- [x] Stage 1, steps 1 to 3: translate a body from a given state, and one act's transaction as a chain, with the solver asked whether a rule can fire and a prohibition hold when the transaction closes.
- [x] Stage 1, steps 4 and 5: the check, reporting a contradiction as a note.
- [x] Stage 1, step 6: the note as a third kind of finding, printed by `velle validate`.
- [x] Run the check over every spec under `examples/` and `working-docs/examples/survey/` and report each contradiction and each note to Dave before any blocks a compile (D1).
  Built as V41 (`wiki/Normative/checks.md`; `compiler/src/main/kotlin/velle/validation/TransactionConsistencyCheck.kt`; `compiler/src/main/kotlin/velle/translation/TransactionQuestions.kt`). The test "the notes the example and survey specs draw" in `compiler/src/test/kotlin/velle/TransactionConsistencyTest.kt` holds the whole list: one contradiction, in `working-docs/examples/survey/69-whole-commit-chain-accepted.velle`, and 18 notes that the compiler could not tell, in 10 files. No spec under `examples/` draws a contradiction.
- [ ] Stage 2, steps 7 to 10: the contradiction as an error, its message, the wiki, survey 69.
- [x] Stage 3, steps 11 to 13: V10 over the transaction, the wiki, survey 70.
  Built in `compiler/src/main/kotlin/velle/validation/NeverProofs.kt` ("kept where the transaction closes") and `compiler/src/main/kotlin/velle/translation/PutRightQuestions.kt`. It is not the chain of stage 1, which follows one row of rules and cannot show that every way a transaction runs ends well. It is three proofs about single bodies that together cover every way: the records a rule leaves forbidden enter a second rule's condition at that commit, that rule takes its record out, and no other rule inside a transaction adds a forbidden record without being put right the same way. `compiler/src/test/kotlin/velle/GuaranteeAtTransactionCloseTest.kt` holds the accepted spec and three variants that stay refused. `NeverProofTest` held no case of this spec, so none changed.
