# OQ281 — Does the compiler check a whole commit, an act and every rule it sets off, against the spec's prohibitions?

**Status:** opened 2026-12-01 from a conversation with Dave about the validator and the solver. Investigated the same day. D1, D2, and D3 decided 2026-12-01. Needs Dave's decision: D4 awaits him, and the build is not planned until it is answered. Nothing is built.

**In plain terms:** A product owner writes rules one at a time, and each can read well alone. The mistakes that matter are in how several rules behave together when one request sets them all off. Today the compiler checks one rule at a time, so it misses a set of rules that together refuse every request, and it refuses a set of rules that together are fine.

**See:** `wiki/Normative/checks.md` V10, V29, and V38, the three checks this changes. `wiki/Normative/evaluation.md`, "Processing one commit", for what the runtime does with one request. Reference §21 for what a prohibition means. `working-docs/QUESTIONS.md` for OQ53 (correct specs the checks refuse), OQ275 (the order two rules fire in), OQ279 and OQ280 (V38, the one check that follows a whole commit today).

---

## 1. What runs today

In this file, "the act's transaction" means one accepted act and every rule firing that runs before its transaction closes: the rules the act sets off, the rules their writes set off, and so on (`wiki/Normative/evaluation.md`, "Processing one commit", steps 5 and 6). A rule behind `after commit` or on a schedule runs in a transaction of its own and is not part of it.

Labels used in this file:

- D1, D2, D3, D4: the four decisions in section 2.
- Survey 69: `working-docs/examples/survey/69-whole-commit-chain-accepted.velle`.
- Survey 70: `working-docs/examples/survey/70-whole-commit-repair-refused.velle`.

### What the compiler checks across rules

- **A prohibition is proven one rule firing at a time.** V10 asks the solver, for each rule that assigns a field the prohibition reads: the prohibition held before this one body, can a forbidden record be there after it? (`NeverQuestions.keepsTheProhibition` in `compiler/src/main/kotlin/velle/translation/NeverQuestions.kt`.) For a firing inside the act's transaction the solver is not told that the rule's own condition held, and is told only the prohibitions no rule can change (`FiringMoment.ANY` and `conditionHeld` in the same file).
- **A record a rule creates inside the act's transaction is checked against nothing.** V29 covers only a rule that fires with nobody asking, on a schedule or behind `after commit` (`checkUncalledCreations` in `compiler/src/main/kotlin/velle/validation/NeverInductionChecks.kt`).
- **Two rules are compared as a pair, never as a chain.** V1 (two writers of one field), V15 (the order two rules fire in), and V16 (rules that set each other off without end) each look at two rules, mostly by the fields each reads and writes (`compiler/src/main/kotlin/velle/validation/CoFiring.kt`, `QuiescenceCheck.kt`).
- **V38 is the one check that follows the act's transaction.** It covers one spelling of one constraint, `never (Owner where count(Refinement where field == this) > 1)`. The solver gives a record, and the compiler runs the runtime on it in both firing orders (`compiler/src/main/kotlin/velle/validation/OneRecordLimitCheck.kt`; `compiler/src/test/kotlin/velle/RulesKeepOneRecordLimitTest.kt`).

### What that misses, and what it refuses wrongly

Both cases are pinned by `compiler/src/test/kotlin/velle/WholeCommitProbeTest.kt`.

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
-- working-docs/examples/survey/70-whole-commit-repair-refused.velle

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

**Decided:** yes (Dave, 2026-12-01). Which broken transactions are an error is D4, found after this answer.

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

### D4. Which broken transaction is an error: one a rule's firing always leads to

D1 asked whether the compiler refuses a spec in which an accepted act sets off rules that leave the transaction in a forbidden state. Written that broadly it is wrong, and I missed it when I wrote D1. The Reference tells authors to write exactly that on purpose:

- Reference §21, "What the compiler checks": a prohibition that reads what the rules move is checked at the end of the transaction, after the request's own handling. Its example is `never (Borrow where count(tool.loans where not exists (returns)) > 1)`, which counts the loan the request's own rule created and refuses a second borrowing. Pinned by "a refusal derived from the returns sees the loan its own request creates" in `compiler/src/test/kotlin/velle/RefusalReadsAssignedFieldTest.kt`.
- `wiki/Normative/patterns.md`, "Three answers to one request": a constraint on the record the request produces is one of the three ways to answer a request.
- The spec in `compiler/src/test/kotlin/velle/StoredBeforeConstraintRuntimeTest.kt` validates: rule `RecordDeposit` creates a `Deposit` from the request, and `never (Deposit where amount > 5000)` refuses the request when the amount is too large.

In each of those the caller can send a different request and be accepted. In survey 69 no caller can: rule `Ship` leads to a refusal every time it fires. So the question is where the line sits.

Is the error a rule that, every time it fires inside an act's transaction, leaves the transaction refused?

Recommendation: yes. It is the sentence V29 already uses for a scheduled rule, that the spec instructs and forbids the same record. A request refused for its own data stays what it is today, the caller's answer.

```velle
-- working-docs/examples/survey/69-whole-commit-chain-accepted.velle, cut to the rule in question

act Order { total: decimal }            -- a kept act
act Payment { order: one Order, amount: decimal }   -- names its Order, so none exists at the Order's own commit
shape Approval { order: one Order }
shape Shipment { order: one Order }
shape ApprovedOrder = Order where exists Approval for this

rule Approve when Order { Approval from { order: this } }       -- fires for every Order
rule Ship when ApprovedOrder { Shipment from { order: this } }  -- fires for every approved Order

-- Under this decision the compiler asks, for rule Ship: can Ship fire inside an Order's
-- transaction and the transaction close with this prohibition kept? Never. That is the error.
never (Order where exists Shipment for this and not exists Payment for this)

-- The same spec with the condition below is accepted, though every large order is still refused,
-- because the prohibition reads the request's own data and some firing of Ship ends accepted:
--   never (Order where exists Shipment for this and total > 1000)
```

**If the error is a rule whose firing always ends refused**
- Pro: every spec the Reference and the patterns page tell an author to write keeps compiling.
- Pro: the message has one rule to name, and one sentence: this rule can never fire in this act's transaction without the request being refused.
- Con: it is a proof that no firing ends accepted, so it needs the chain of bodies, the larger build in section 1. Running the runtime on one record cannot show it.
- Con: a flow that refuses most requests, though not all, draws nothing. V38 keeps its own stricter test for two rules that create two records.

**If the error is an act no request of which can ever be accepted**
- Pro: the narrowest reading, and the least likely to refuse a correct spec.
- Con: a spec in which every order above 100 is approved, shipped, and so refused draws nothing, though rule `Ship` there can never succeed.

**If the error is any broken transaction the compiler can show, as D1 was first written**
- Pro: the smaller build, by running the runtime on a record the solver gives.
- Con: it refuses the Reference's own patterns named above, and goes against the principle that for each `never` the author chooses whether a violation is refused at the door or recorded, and the language never decides that.

#### Proposed changes

- `wiki/Normative/checks.md`, the new entry of D1: the error is a rule no firing of which, inside an act's transaction, ends accepted. Where the compiler cannot tell, the note of D2.
- `compiler/src/test/kotlin/velle/WholeCommitProbeTest.kt`: a test that the three specs named above still validate with the check in place.

## 3. The build

Not planned until D1 to D3 are decided.

## 4. Work items

- [ ] Run the check, once it exists, over every spec under `examples/` and `working-docs/examples/survey/` and report each new error to Dave before any blocks a compile (D1).
