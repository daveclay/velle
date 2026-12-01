# OQ276 — Does the compiler say at compile time that the rules can break a declared limit of one record?

**Status:** opened 2026-11-30 from OQ258, which is settled and built. Needs no decision: D1 to D4 are decided. Build pending. What the check can follow was measured on 2026-11-30 (§2, step (b)).

**In plain terms:** An author can declare "an account has at most one open delinquency flag". Today nothing checks that declaration against the rules until the system runs, so two rules that each open a flag are accepted, and every request that sets both off is refused. The compiler could follow the rules and say so before the system runs.

**See:** `wiki/Normative/checks.md` V12 and `wiki/Normative/singular_references.md` "Refinements: a prohibition says there is at most one" (V12 requires this declaration before a read of one record), V29 (the same question, asked of a rule that fires with nobody asking), V10 (how a `never` is proven rule by rule). `wiki/Reference/Reference-21-never.md` "Three kinds of prohibition, by the shape it names". `wiki/Normative/evaluation.md` "Processing one commit", steps 5 and 6. `compiler/src/main/kotlin/velle/validation/SingularProofCheck.kt`, how V12 finds the limit. `compiler/src/test/kotlin/velle/SingularProofCreationGuardTest.kt`, `compiler/src/test/kotlin/velle/SiblingFiringsTest.kt`, and `compiler/src/test/kotlin/velle/RulesBetweenCreationsProbeTest.kt`, the tests named below. OQ53 (the solver's work on `count`). OQ275 (results that depend on firing order with no limit declared). OQ278 (which other spellings of the limit V12 accepts).

---

## Roster

- **D1 to D4**: the decisions, §3.
- **Parts 1, 2, 3**: the parts of the check, §2. **Steps (a), (b), (c)**: the steps of part 3, called **the walk**.
- **G1 to G10**: the gaps, §4.
- **The limit**: `never (Account where count(OpenDelinquencyFlag where account == this) > 1)`, "an account has at most one open flag".
- **The specs**, each the spec of a test in `SingularProofCreationGuardTest.kt` or `SiblingFiringsTest.kt`, each taken here with the limit written into it:
  - **pair spec**: `OpenDelinquencyEpisode` (`balance < 0`) and `OpenOwingEpisode` (`balance < 10`) each create a flag.
  - **exclusive spec**: the same, with `Owing` at `balance >= 0 and balance < 10`.
  - **cleared spec**: `OpenDelinquencyEpisode` and `OpenClearedEpisode` (`balance >= 0`), beside `Forgive`, which sets a negative balance to 0.
  - **flush spec**: the cleared spec with `OpenFlushEpisode` (`balance >= 100`) in place of `OpenClearedEpisode`.
  - **recharge spec**: one creating rule, `OpenDelinquencyEpisode`, beside `Forgive` and `Recharge`, which sets a zeroed balance to -1 once.
- **V1, V2, V10, V12, V16, V29**: checks in `wiki/Normative/checks.md`. V1 refuses two rules that assign one field and can fire for one record at one commit. V2 proves a rule's body takes its record out of its condition. V10 proves a guarantee rule by rule. V12 accepts a read written `(Refinement for x)` only when the spec declares the limit. V16 proves rules stop firing. V29 asks a rule that fires with nobody asking to keep every constraint.
- **Step 5, step 6**: the steps of `process(C)` in `evaluation.md` "Processing one commit". Step 5 chooses every firing a commit sets off; step 6 runs them.
- **OQ53, OQ257, OQ258, OQ275, OQ278, OQ279**: questions in `working-docs/QUESTIONS.md`. OQ279 investigates whether the cases of D3 can be closed. OQ257, settled, made the validator ask the solver through one translation. OQ258, settled, made V12 require the limit.

Terms from `wiki/Normative/GLOSSARY.md`: a **commit** is one change entering the state; a **transaction** is an act's commit with every commit its rules produce, kept or undone whole; a **constraint** is a `never` over a stored shape, holding at the end of every transaction; a **guarantee** is a `never` the compiler proves the rules keep; the **SMT solver** is the program the compiler asks whether conditions can all hold at once.

## 1. What runs today

The limit is a constraint. The compiler does not try to prove it: it reads no field a rule assigns, and V10 asks the solver only about a `never` that does (`checkNeverReadsNoAssignedField` in `NeverObligationCheck.kt`). The runtime checks it at the end of each transaction.

The pair spec with the limit, the spec of the test "with a never limiting an account to one open flag, the pair spec is accepted, checked at the end of the transaction, and the balance report is refused naming it" in `SingularProofCreationGuardTest.kt`:

```velle
act Account { balance: decimal }                              -- a record committed from outside
act BalanceReport { account: one Account, reported: decimal } -- a request reporting an account's new balance
shape DelinquencyFlag { account: one Account, note: text }    -- a flag; 'account' is the field the limit counts by
shape DelinquencyResolution { flag: one DelinquencyFlag?, resolvedOn: Date initially today } -- closes a flag
shape Delinquent = Account where balance < 0                  -- below zero, worked out from current state
shape Owing = Account where balance < 10                      -- below ten; every Delinquent account is also Owing
shape OpenDelinquencyFlag = DelinquencyFlag where not exists DelinquencyResolution for this -- a flag no resolution closes

rule RecordBalance when BalanceReport { account.balance = reported } -- writes the reported balance

rule OpenDelinquencyEpisode when (Delinquent where not exists OpenDelinquencyFlag for this) {
    DelinquencyFlag from { account: this, note: "opened" }    -- opens a flag when the account has none
}
rule OpenOwingEpisode when (Owing where not exists OpenDelinquencyFlag for this) {
    DelinquencyFlag from { account: this, note: "owing" }     -- and so does this rule
}

never (Account where count(OpenDelinquencyFlag where account == this) > 1)
                                                              -- the limit: a constraint, checked by the runtime
                                                              -- at the end of every transaction; the compiler
                                                              -- accepts it without looking at the two rules
```

The compiler accepts this spec. A balance report taking an account from 20 to -5 sets the balance. At that commit the account enters both rules' conditions, and both are chosen before either runs (step 5; `pinFirings` in `CommitProcessor.kt`). Each runs on the test it was chosen with, which is not read again (step 6), so each opens a flag. The transaction ends with two open flags and is refused: "BalanceReport refused: Account#1 would be an Account where count(OpenDelinquencyFlag where account == this) > 1." No flag is kept. Every report that takes an account from 10 or more to below zero is refused the same way, and the caller did nothing wrong.

Two more specs break the limit by other routes, and both are accepted:

- **Cleared spec** (test "with the same never, the cleared spec is accepted, and an account at -5 is refused in one firing order and kept with one flag in the other" in `SingularProofCreationGuardTest.kt`). The two creating rules never fire for one account at one commit. `Forgive` runs between them and takes the account from one rule's condition into the other's.
- **Recharge spec** (test "with the same never, the recharge spec is accepted, and an account at -5 is refused in one firing order and kept with one flag in the other" in `SingularProofCreationGuardTest.kt`). One creating rule. `Forgive` then `Recharge` take the account out of its condition and back in, so it is chosen twice in one transaction.

A creating rule that fires with nobody asking, written `after commit` or on a schedule, is treated differently today. V29 asks the solver whether it keeps the limit, the solver cannot say, and the limit is refused at compile time (test "V12 - one creating rule behind after commit is refused the read, and the never written beside it is refused by V29" in `SingularProofCreationGuardTest.kt`). So such a spec cannot have a read of one record today. D4 is about that case.

## 2. The check

The check applies to a `never` of the spelling V12 looks for (`singular_references.md` "Refinements: a prohibition says there is at most one"): a count of a refinement's records by one field, over the record that field refers to, compared with `> 1`. Whether V12 comes to accept other spellings is OQ278, and the check covers whatever V12 accepts. It has three parts.

**Part 1. Find the creating rules.** Every rule that creates the refinement's base shape, here `DelinquencyFlag`.

**Part 2. Each creating rule keeps the limit when its test holds.** This is what V12 read from the rules until OQ258 was built. The code and its tests were removed from `main` then (commits `422dd189` and `6e8c1bb8`), so part 2 is rebuilt from them and is not pinned by any test on `main` today (gap G5):

- the rule tests `not exists OpenDelinquencyFlag for this`, gives the new flag `account: this`, and creates one flag per firing;
- a closed flag can never become open again: no rule deletes a resolution, sets `resolution.flag`, or sets `flag.account`.

These stay readings of how the rule is spelled. The solver cannot relate a count of flags to an `exists` test (test "asked of the solver, each of two rules that open a flag for one account is not proven to keep it to one flag" in `SiblingFiringsTest.kt`). OQ53 holds that work.

**Part 3. The walk: the test is not out of date when the body runs.** Part 2 assumes the rule's test still holds when its body runs. Inside a commit it may not. The walk has three steps.

**(a) The creating rules, compared.** For each pair of creating rules that both run inside the act's transaction, the solver is asked what V1 asks: can one record be in both conditions at one commit? For the pair spec it can (an account at -5). For the exclusive spec it cannot. Both answers are asserted in the test "the solver does not prove two creating rules apart when an account can be in both conditions, proves them apart when none can, and RecordBalance is chosen with neither" in `SiblingFiringsTest.kt`.

**(b) The rules that can run in between.** A firing is chosen at one commit and runs later. What runs between the two is the firings chosen with it that run first, and everything those set off, since each firing's own commits are processed before the next one runs (`apply` in `CommitProcessor.kt`). The walk takes, for each creating rule:

- every rule inside the transaction that can be chosen at the same commit (`canCoFire` in `CoFiring.kt`);
- every rule that those rules' commits set off in turn (`rulesFiredByCommitsOf` in `QuiescenceCheck.kt`, which V16 walks).

Each such rule is asked one question of the solver: the rule fired, an account was outside a creating rule's condition before the body, and the body committed; can the account be in that condition afterwards? The question is asked through the translation of a body that V2 and V10 use. It exists today only in a test, `compiler/src/test/kotlin/velle/RulesBetweenCreationsProbeTest.kt`, whose tests show what the solver answers:

- **A write to the rule's own record is followed.** `Forgive` in the cleared spec can take an account into `OpenClearedEpisode`'s condition, and in the flush spec is proven not to take one into `OpenFlushEpisode`'s (tests "asked of the cleared spec, Forgive's write to its own account takes it into OpenClearedEpisode's condition" and "asked of the flush spec, Forgive's write of 0 is proven not to take an account into OpenFlushEpisode's condition").
- **A write through a reference is followed.** `account.balance = reported` from a report can take the account in, and `account.balance = 5` is proven not to (test "a write through a reference is followed - a reported balance can take the account into the condition, and a balance of 5 is proven not to").
- **A record created or deleted is followed.** A resolution created for a flag, or a flag deleted, can take the flag's account in, and a record the test does not consult is proven not to (tests "a resolution created for a flag can take the flag's account into the condition", "a deleted flag can take the flag's account into the condition", "a record created that the test does not consult is proven not to take the account into the condition").
- **A chain is found rule by rule.** In the recharge spec `Forgive` is proven not to bring an account back and `Recharge` can, and a commit of `Forgive` sets off `Recharge`, so the walk reaches it (test "asked rule by rule, the recharge spec's chain is found at Recharge, which a commit of Forgive sets off"). No bodies need to be combined.

**(c) Where the walk cannot follow.** Three things, and no others that a test shows:

- a write inside a `for each`, or through a collection, in a rule that can run in between. A balance of 5 written there is not proven to keep the account out, though the same write outside a `for each` is (test "a write inside a for each is not followed - a balance of 5 written there is not proven to keep the account out");
- a count of the records, which is why part 2 reads the rule's spelling;
- a question the solver does not answer within its step limit (`compiler/CLAUDE.md`, "The solver"). Not pinned.

An earlier draft of this file listed a chain, a write through a reference, and a created or deleted record here. That was asserted and not measured, and the tests above show all three are followed.

Rules that fire with nobody asking are not walked. Each runs as a transaction of its own and reads its condition again before its body (`drainAfterQueue` in `Envelope.kt`, `fireFor` in `TickRunner.kt`). The test "the cleared spec with Forgive moved after the commit is accepted and makes one flag in either order" in `SiblingFiringsTest.kt` shows it for a rule that writes; for a rule that creates the flag it is not pinned (gap G7).

| Spec, with the limit | Today | What the check finds | Where |
|---|---|---|---|
| pair | accepted; the report is refused every time | the two rules break the limit | step (a) |
| exclusive | accepted; one flag | nothing | steps (a), (b) |
| cleared | accepted; refused or kept by firing order | `Forgive` lets the two rules break the limit | step (b) |
| flush | accepted; one flag in either order | nothing | step (b) |
| recharge | accepted; refused or kept by firing order | `Recharge` brings the account back into the condition | step (b) |

**What "can take the account in" does and does not show.** It shows that the rule is not proven harmless. It does not yet show a break of the limit, for two reasons (gap G3). Every example the solver gives passes through the value of `exists OpenDelinquencyFlag for this`, which the translation does not work out, so no example is confirmed by running it. And the account a rule takes in need not be the account a waiting firing was chosen for. D2's error needs a confirmed example, so the build adds one: the solver's example run through the runtime in both firing orders.

**What keeping the walk out of V12 gains.** A walk that decided whether a read is accepted would have to refuse the read wherever it could not follow, safe or not. Here V12 accepts the read by the declared limit alone and the runtime enforces the limit whatever the check finds, so no read is lost where the check has no answer. What the compiler says there is D3.

## 3. What to decide

### D1. Does the compiler check at compile time that the rules keep a limit of one record? · Decided 2026-11-30

Should the compiler run the check of §2 on every such limit, or does the limit stay a constraint the runtime alone checks?

**Recommendation: yes.** The pair spec is a spec that cannot work, and today the author learns it from a refused request.

**If we do it**
- Pro: the author of the pair spec is told at compile time which two rules break the limit, with an example account.
- Pro: where the check finds nothing and could follow every rule, the limit is known to hold, and no request is ever refused for it.
- Pro: V12 requires the limit before every read of one record of a refinement (`checks.md` V12), so every spec with such a read meets this.
- Con: a large check. It reasons about which firings run between which, and needs a new question to the solver (G10).
- Con: part 2 keeps reading how the creating rule is spelled, against the direction of OQ257's D1, until OQ53's work on `count` (G5).

**If we don't**
- Pro: nothing to build. Every accepted read is still right, because the runtime enforces the limit.
- Con: rules that break a declared limit are found only when a request is refused, and in the cleared and recharge specs only in one firing order.
- Con: a refused request names the limit, not the rules that broke it. "A rejection must reach a human with what was rejected and why" is met only in part.

#### Proposed changes

- `compiler/src/main/kotlin/velle/validation/`: a new check with its own number in `checks.md`, running parts 1 to 3 for each limit.
- `compiler/src/main/kotlin/velle/validation/`: the readings of part 2, which OQ258's build removed from `SingularProofCheck.kt`, are rebuilt in the new check with their tests.
- `compiler/src/main/kotlin/velle/validation/QuiescenceCheck.kt`: `rulesFiredByCommitsOf` made reachable from the new check.
- `compiler/src/main/kotlin/velle/translation/RuleBodyQuestions.kt`: the question whether a body can take its record newly into another rule's condition.
- `wiki/Normative/checks.md`: the new check's entry. `wiki/Reference/Reference-21-never.md`: what the compiler checks of a limit of one record.
- `compiler/src/test/resources/diagnostics/`: one spec per message, and `wiki/Normative/diagnostics.md` regenerated.

**Decided:** yes, 2026-11-30. Dave: "D1: yes". He gave no reasoning.

### D2. Is a spec whose rules break the limit refused, or does it draw an advisory? · Decided 2026-11-30

When the solver has an example in which the rules leave two records, as in the pair and cleared specs, is that an error or an advisory?

**Recommendation: an error.** The spec tells the rules to create two flags and forbids two flags, for the same account. V29 already calls that an error for a rule that fires with nobody asking ("the spec instructs and forbids the same record").

On the pair spec the author would read (the account is the solver's example):

> rules 'OpenDelinquencyEpisode' and 'OpenOwingEpisode' can each create a 'DelinquencyFlag' for one Account at one commit, an Account with balance -5 for example, which leaves two and breaks 'never (Account where count(OpenDelinquencyFlag where account == this) > 1)'; every request that sets off both is refused. Make the two conditions exclusive, or create the 'DelinquencyFlag' in one rule

**An error**
- Pro: a spec in which a kind of request is always refused through no fault of the caller does not run.
- Pro: one posture with V29, which refuses the same contradiction.
- Con: it leans against "the compiler errors when a statement's meaning is undefined". The meaning here is defined: the request is refused.
- Con: an author who meant the limit to refuse such requests must say so another way, as a `never` over the request itself.

**An advisory**
- Pro: follows the principle to the letter: defined, but perhaps not intended.
- Con: an advisory is silenced by an explicit spelling, and there is none to offer. Every spelling that removes it changes the rules (exclusive conditions, one creating rule) and so fixes the spec; none says "I mean the refusal".
- Con: the spec runs, and a caller's valid report is refused.

#### Proposed changes

- The new check's messages for steps (a) and (b), each naming the rules, the solver's example, the limit, and the fixes; one diagnostics spec each, `<check>-two-rules-break-the-limit.velle` and `<check>-a-rule-between-two-creations.velle`.

**Decided:** an error, 2026-11-30. Dave: "D2: error". He gave no reasoning.

### D3. What does the compiler say where the check has no answer? · Decided 2026-11-30

Where a rule that can run in between is not proven harmless and the compiler has no confirmed example of a break, does the compiler stay silent, advise, or refuse the limit?

That happens in three cases only: the rule writes inside a `for each` or through a collection, the solver reaches its step limit, or the solver's example is not confirmed when run (§2, step (c) and the paragraph after the table). A chain, a write through a reference, and a created or deleted record are followed and are not among them.

**Recommendation: stay silent.** The compiler then calls an error only what it has run and seen break (D2), and the runtime enforces the limit as it does today. How often the three cases arise in `examples/` is not measured (G8), so the cost of the other two answers is not known yet.

**Stay silent**
- Pro: no safe spec is refused, and no message is printed that the author can do nothing about.
- Con: the author cannot tell a limit the compiler has shown to hold from one it had no answer for.

**Advise**
- Pro: the author knows the limit is checked at run time only, and which rule the check had no answer for.
- Con: no spelling silences it short of moving a rule behind the commit or taking the write out of the `for each`, which changes the rules.

**Refuse**
- Pro: every accepted limit is known to hold. It becomes a guarantee, in line with "a design in which a wrong state cannot be represented beats one in which it is checked".
- Con: a safe spec with a `for each` in a rule that runs in between is refused, and its author loses the limit and with it the read of one record (`checks.md` V12).
- Con: a fault in the compiler's own example, the third case, would refuse a correct spec.

#### Proposed changes

- Under "stay silent": none beyond D1. Under "advise": an advisory with its own number in `checks.md` and a diagnostics spec for each of the three cases. Under "refuse": an error message for each of the three cases.

**Decided:** stay silent, 2026-11-30. Dave: "D3 stay silent. But I'd like to file an OQ to investigate whether that gap can be closed somehow." That investigation is OQ279 in `working-docs/QUESTIONS.md`.

### D4. Does part 2 let a creating rule that fires with nobody asking keep the limit? · Decided 2026-11-30

When the only creating rule runs `after commit` or on a schedule, should V29 accept the limit on the strength of part 2's reading of the rule, where today it refuses it?

The spec of the test "V12 - one creating rule behind after commit is refused the read, and the never written beside it is refused by V29" in `SingularProofCreationGuardTest.kt`, with the limit:

```velle
act Account { balance: decimal }                              -- a record committed from outside
shape DelinquencyFlag { account: one Account, note: text }    -- a flag
shape DelinquencyResolution { flag: one DelinquencyFlag?, resolvedOn: Date initially today } -- closes a flag
shape Delinquent = Account where balance < 0                  -- below zero
shape OpenDelinquencyFlag = DelinquencyFlag where not exists DelinquencyResolution for this -- a flag no resolution closes

rule OpenDelinquencyEpisode
    when (Delinquent where not exists OpenDelinquencyFlag for this) after commit, Hourly {
                                                              -- runs as its own transaction and reads its test
                                                              -- again just before its body
    DelinquencyFlag from { account: this, note: "opened" }    -- so it never opens a second flag
}

never (Account where count(OpenDelinquencyFlag where account == this) > 1)
                                                              -- V29 refuses this line today: the solver cannot
                                                              -- relate the count to the rule's 'not exists' test
```

**Recommendation: yes.** The rule cannot break the limit, since its test is fresh when its body runs, and part 2 is the argument V12 accepted for it until OQ258 was built.

**If we do it**
- Pro: this spec can have its read of one record. Without this, its author cannot write the limit, since V29 refuses it, and so must pick with `latest` or `first`, as the test above shows today.
- Con: V29 gains a reading of spelling beside its question to the solver, until OQ53's work on `count`.

**If we don't**
- Pro: V29 stays a question to the solver only.
- Con: a safe spec stays without the read of one record, as it is since OQ258 was built. No spec under `examples/` has this shape today (`SingularReadsInExamplesTest.kt`).

#### Proposed changes

- `compiler/src/main/kotlin/velle/validation/`: V29 accepts a limit beside a creating rule that fires with nobody asking when part 2 holds for that rule. `checks.md` V29 says so.

**Decided:** yes, 2026-11-30. Dave: "D4: yes". He gave no reasoning.

## 4. Gaps

Each gap says what is open and whether a checked-in test shows it. "Not pinned" means no test shows it yet; §6 holds the work item. The probe tests are in `compiler/src/test/kotlin/velle/RulesBetweenCreationsProbeTest.kt`.

### Where the walk has no answer (D3 says what the compiler does there)

- **G1. A write inside a `for each` or through a collection.** Not followed (test "a write inside a for each is not followed - a balance of 5 written there is not proven to keep the account out").
- **G2. The step limit.** A question the solver cannot answer within its step limit is "could not tell". Not pinned.

### What the solver's answer does not yet show

- **G3. "Can take the account in" is not yet a break.** Every example passes through the value of `exists OpenDelinquencyFlag for this`, which the translation does not work out; the probe tests assert that. No code runs such an example through the runtime to confirm it. And the question does not tie the account taken in to the account a waiting firing was chosen for, so a rule that takes a different account in would be reported though it is harmless. Not pinned: no test holds such a rule.
- **G4. How exact the answer is for a created or deleted record.** A resolution for a flag is shown to take that flag's account in. Whether a resolution for another account's flag is proven harmless is not measured.

### What stays as it is

- **G5. Part 2 reads how the creating rule is spelled.** Until the solver relates a count to an `exists` test (OQ53). Not pinned on `main`: the readings and their tests were removed when OQ258 was built, and the build of this check brings them back.
- **G6. Only a limit of one, in the spelling V12 finds.** A limit of two or more, or a count compared any other way, is not checked. It stays a run-time constraint. OQ278 asks which other spellings V12 accepts.

### What is not yet built or measured

- **G7. A mix of rules inside and behind the commit.** That a rule behind the commit never runs on an earlier test is pinned for a rule that writes ("the cleared spec with Forgive moved after the commit is accepted and makes one flag in either order" in `SiblingFiringsTest.kt`). It is not pinned for a creating rule behind the commit: the test of D4 validates its spec and does not run it. Two creating rules, one inside the commit and one behind it, are not pinned either.
- **G8. The examples under the whole check.** For `examples/membership/membership.velle` only the rules that can be chosen with `OpenDelinquencyEpisode` were measured (test "in membership, no rule that can be chosen with OpenDelinquencyEpisode writes a field its condition reads, and CloseDelinquencyEpisode creates the resolution its test consults" in `SiblingFiringsTest.kt`), not the rules those set off in turn. `working-docs/examples/survey/43-advisory-names-oq-tag-accepted.velle` was not measured at all, and no example was measured for rules that write through a reference or inside a `for each` beside a creating rule. Either example may draw a message under D2 or D3. If one does, that is a finding to bring to Dave before the example is changed.
- **G9. Messages.** Only the pair spec's message is drafted, in D2. The cleared and recharge specs' and any for D3 are not written.
- **G10. The question lives in a test.** The question of step (b) is asked by the probe test's own helper. `RuleBodyQuestions.kt` does not hold it yet.

### What belongs to another question

- **OQ275.** A result that depends on the order of sibling firings when no limit is declared. This check runs only where a limit is written.
- **V12, settled by OQ258.** A read of one record needs the limit (`checks.md` V12). This check does not license a read.
- **OQ278.** Which other spellings of the limit V12 accepts.

## 5. The build

D1 to D4 are decided. In build order, from their "Proposed changes":

1. **Tests that pin today's behaviour first** (work items 2 and 3): a rule that takes a different account in (G3), a resolution for another account's flag (G4), a creating rule behind the commit, and one inside the commit beside one behind it (G7).
2. **Part 2, the readings of the creating rule** (D1): rebuilt in the new check from commits `422dd189` and `6e8c1bb8`, with their tests (G5).
3. **The solver question of step (b)** (D1): moved from the probe test into `compiler/src/main/kotlin/velle/translation/RuleBodyQuestions.kt` (G10), tied to the account a waiting firing was chosen for, and each example it gives confirmed by running it in both firing orders (G3).
4. **The new check** (D1, D2, D3) under `compiler/src/main/kotlin/velle/validation/`, with `rulesFiredByCommitsOf` in `QuiescenceCheck.kt` made reachable from it: parts 1 to 3 for each limit. A break confirmed when run is an error (D2). A `for each`, the step limit, or an example not confirmed draws nothing (D3), and a test pins the step limit's case (G2).
5. **V29** (D4): accepts a limit beside a creating rule that fires with nobody asking when part 2 holds for that rule.
6. **Every example and survey spec validated under the check** (G8); any message is reported to Dave before an example is changed.
7. **The wiki**: the new check's entry in `wiki/Normative/checks.md`, V29's entry there, and what the compiler checks of a limit of one record in `wiki/Reference/Reference-21-never.md`.
8. **Diagnostics**: one refused spec per message under `compiler/src/test/resources/diagnostics/` (G9), and `wiki/Normative/diagnostics.md` regenerated.
9. **The settled row**, and this file deleted in the settling commit.

## 6. Work items

- [x] Ask the solver the question of step (b) of each kind of body, in a probe test (`RulesBetweenCreationsProbeTest.kt`).
- [x] Pin G3 and G4 with a spec and a test each: a rule that takes a different account in, and a resolution for another account's flag.
- [x] Pin G7 with a spec and a test each showing what the runtime does today: a creating rule behind the commit, and one inside the commit beside one behind it.
- [x] Rebuild part 2's readings of the creating rule and their tests from commits `422dd189` and `6e8c1bb8` (G5).
- [x] Move the question of step (b) into `RuleBodyQuestions.kt` (G10) and confirm its examples by running them in both firing orders (G3).
- [x] Build parts 1 to 3 of the check, an error for a confirmed break and nothing where the check has no answer, with a diagnostics spec per message (G9), and pin what the step limit does (G2).
- [x] Validate every example and survey spec under the check and report any message to Dave (G8).
- [x] Build D4 in V29.

## 7. What the build did, where it differs from §2

The check is V38 in `wiki/Normative/checks.md`; its tests are `compiler/src/test/kotlin/velle/RulesKeepOneRecordLimitTest.kt`, which took over the probe test's cases.

- **The run decides, not the solver's question.** D2 asks for a break confirmed by running. The solver's question of step (b), `canTakeARecordInto` in `RuleBodyQuestions.kt`, is asked of any record a body can reach, and only filters: when it proves no rule that can run in between takes a record in, nothing more is done. Otherwise the record the solver gives for "both rules fire for it at one commit" is made in a system of its own and the rules fire in both orders (`Replay.ofEntering`). So G3's two doubts are settled by the run: a rule that takes another account in draws nothing (test "a rule that takes another account into the condition is not proven harmless by the solver and draws nothing, since the run keeps the limit").
- **How the record enters.** The run makes the record with no field set and gives it the solver's fields in one commit. That stands for whatever commit brings an account to that state; the compiler does not look for the request that does.
- **Part 2 is read by V29 only** (D4), in `validation/OneRecordLimitCreation.kt`. Inside a commit the run needs no reading of the rule, and a creating rule with no test is not an error by that alone, since refusing a second record is what the constraint is for. Only the readings of the creating rule came back (its test, `account: this`, one creation per firing); the readings that a closed flag never opens again did not, since the rule that would reopen one is asked of V29 or refused at run time on its own.
- **Where the check says nothing, beyond D3's three cases:** the rule that runs first fires for another record than the creating rule's, such as a rule over a payment, or fires on leaving its condition; and the record the solver gives does not happen to set off a chain that another record would. Each is a case for OQ279.
- **A `for each` is an error when the run breaks the limit.** D3's "stay silent" holds where the run keeps it (test "a rule that writes inside a for each is not followed by the solver and draws nothing, since the run keeps the limit").
