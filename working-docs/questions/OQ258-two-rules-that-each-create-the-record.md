# OQ258 — What V12 needs before it accepts a read that expects one record

**Status:** opened 2026-11-29 from building OQ255; file written 2026-11-30 and rewritten the same day around D1's answer. Needs no decision: D1 is decided. §3 lists the gaps the answer leaves, for Dave to read before the build. Build pending.

**In plain terms:** A spec can read "the account's open delinquency flag" as one record. Today the compiler accepts that read even when the rules can open two flags for one account, and the read then fails while the system runs. The compiler will follow the rules to see whether two flags can result, and refuse the read where they can or where it cannot tell.

**See:** `wiki/Normative/checks.md` V12, what the check proves today. `wiki/Normative/singular_references.md` "Refinements: the whole-spec singularity proof". `wiki/Normative/evaluation.md` "Processing one commit", steps 5 and 6. `compiler/src/main/kotlin/velle/validation/SingularProofCheck.kt`, the check. `compiler/src/test/kotlin/velle/SingularProofCreationGuardTest.kt` and `compiler/src/test/kotlin/velle/SiblingFiringsTest.kt`, the tests behind every claim below. OQ257 (its D1 says no proof should depend on how a condition is spelled). OQ275 (gap G8). OQ53 (gap G5).

---

## Roster

- **D1**: the decision, §2. **Options A, B, C, D**: the answers D1 offered; B was chosen and is called **the walk**.
- **Steps (a), (b), (c)**: the steps of the walk, §2.
- **G1 to G11**: the gaps, §3.
- **The specs**, each the spec of a test in `SingularProofCreationGuardTest.kt`:
  - **pair spec**: `OpenDelinquencyEpisode` (`balance < 0`) and `OpenOwingEpisode` (`balance < 10`) each create a flag.
  - **exclusive spec**: the same, with `Owing` at `balance >= 0 and balance < 10`.
  - **cleared spec**: `OpenDelinquencyEpisode` and `OpenClearedEpisode` (`balance >= 0`), beside `Forgive`, which sets a negative balance to 0.
  - **flush spec**: the cleared spec with `OpenFlushEpisode` (`balance >= 100`) in place of `OpenClearedEpisode`.
  - **recharge spec**: one creating rule, `OpenDelinquencyEpisode`, beside `Forgive` and `Recharge`, which sets a zeroed balance to -1 once.
- **The prohibition**: `never (Account where count(OpenDelinquencyFlag where account == this) > 1)`, "an account has at most one open flag".
- **V1, V2, V12, V15, V16, V29**: checks in `wiki/Normative/checks.md`. V1 refuses two rules that assign one field and can fire for one record at one commit. V2 proves a rule's body takes its record out of its condition. V12 proves that a read written `(Refinement for x)` finds at most one record. V15 refuses sibling firings whose order changes the outcome. V16 proves rules stop firing. V29 asks a rule that fires with nobody asking to keep every constraint.
- **Step 5, step 6**: the steps of `process(C)` in `evaluation.md` "Processing one commit". Step 5 chooses every firing a commit sets off; step 6 runs them.
- **OQ53, OQ257, OQ275**: questions in `working-docs/QUESTIONS.md`.

Terms from `wiki/Normative/GLOSSARY.md`: a **commit** is one change entering the state; a **transaction** is an act's commit with every commit its rules produce, kept or undone whole; **sibling firings** are two firings set off by one commit; a **constraint** is a `never` over a stored shape, holding at the end of every transaction; the **SMT solver** is the program the compiler asks whether conditions can all hold at once.

## 1. What runs today

V12 accepts `(OpenDelinquencyFlag for account)` as one record when every rule that creates a `DelinquencyFlag`, looked at on its own, tests `not exists OpenDelinquencyFlag for this`, gives the new flag `account: this`, and creates one flag per firing, and when an account cannot lose its open flag and rejoin (`SingularProofCheck.kt`). It never compares one creating rule with another, and it never looks at what runs between a rule being chosen and running.

That second point is the hole. The firings a commit sets off are all chosen before any of them runs (step 5; `pinFirings` in `CommitProcessor.kt`), and each then runs on the test it was chosen with, which is not read again (step 6). So a rule can create a flag after another rule has already created one.

### The pair spec: two rules, one commit, two flags

The spec of the test "V12 - two rules that each open a flag for this account under their own test are accepted, and the read finds two flags":

```velle
act Account { balance: decimal }                              -- a record committed from outside
act BalanceReport { account: one Account, reported: decimal } -- a request reporting an account's new balance
shape DelinquencyFlag { account: one Account, note: text }    -- a flag; 'account' is the field the read finds it by
shape DelinquencyResolution { flag: one DelinquencyFlag?, resolvedOn: Date initially today } -- closes a flag
shape Delinquent = Account where balance < 0                  -- below zero, worked out from current state
shape Owing = Account where balance < 10                      -- below ten; every Delinquent account is also Owing
shape OpenDelinquencyFlag = DelinquencyFlag where not exists DelinquencyResolution for this -- a flag no resolution closes

rule RecordBalance when BalanceReport { account.balance = reported } -- writes the reported balance

rule OpenDelinquencyEpisode when (Delinquent where not exists OpenDelinquencyFlag for this) {
    DelinquencyFlag from { account: this, note: "opened" }    -- V12 accepts this rule on its own
}
rule OpenOwingEpisode when (Owing where not exists OpenDelinquencyFlag for this) {
    DelinquencyFlag from { account: this, note: "owing" }     -- and this one on its own
}

shape Letter { body: text? }                                  -- a letter the system writes
act Reminder { account: one Account }                         -- a request to remind an account
rule Remind when Reminder {
    Letter from { body: (OpenDelinquencyFlag for account)?.note } -- reads the open flag as one record: V12's subject
}
```

A balance report taking an account from 20 to -5 sets the balance. At that commit the account enters both rules' conditions, both are chosen, and each opens a flag. The next `Reminder` stops with `(OpenDelinquencyFlag for ...) is not singular (2 matches) — at-most-one proof gap`, quoted as the runtime prints it.

### Two more routes to two flags, both accepted today

- **The cleared spec** ("V12 - two rules whose conditions never hold together are accepted, and a sibling that runs between them makes two flags in one order and one in the other"). The two creating rules never fire for one account at one commit. Yet an account created at -5 gets two flags when `Forgive` runs first: its write takes the account into `OpenClearedEpisode`'s condition, which opens a flag, and then `OpenDelinquencyEpisode` runs on its earlier test and opens a second.
- **The recharge spec, with one creating rule** ("V12 - one creating rule is accepted, and a sibling that takes the account out and back into its condition makes two flags in one order and one in the other"). `Forgive` sets the balance to 0, `Recharge` sets it to -1 once, the account enters `OpenDelinquencyEpisode`'s condition again and gets a flag, and the firing chosen first then runs on its earlier test and opens a second.

```velle
act Account { balance: decimal, recharged: boolean initially false } -- an account, with a one-time recharge marker
shape Delinquent = Account where balance < 0                  -- below zero
shape Zeroed = Account where balance == 0                     -- exactly zero
rule Forgive when Delinquent { balance = 0 }                  -- sets a negative balance to 0
rule Recharge when (Zeroed where not recharged) {             -- once per account, when it reaches 0
    balance = -1                                              -- takes the account back below zero
    recharged = true                                          -- so it does not fire again
}
rule OpenDelinquencyEpisode when (Delinquent where not exists OpenDelinquencyFlag for this) {
    DelinquencyFlag from { account: this, note: "opened" }    -- the only rule that creates a flag; V12 accepts it
}
-- DelinquencyFlag, DelinquencyResolution, OpenDelinquencyFlag, Letter, Reminder, and Remind as in the pair spec
```

### What the examples hold

No spec under `examples/` or `working-docs/examples/survey/` has two rules creating the base shape of a refinement read as one record. Two such reads exist, each behind one creating rule that runs inside the commit:

- `examples/membership/membership.velle`: `CloseDelinquencyEpisode` reads `(OpenDelinquencyFlag for this)`; only `OpenDelinquencyEpisode` creates `DelinquencyFlag`.
- `working-docs/examples/survey/43-advisory-names-oq-tag-accepted.velle`: `ResolveFlag` reads `(OpenFlag for ...)`; only `FlagMember` creates `Flag`.

The search that found these two was a test run once and not kept (gap G10).

## 2. What to decide

### D1. What must a spec say before V12 accepts a read that expects one record? · Decided 2026-11-30

Which of these should V12 do?

- **A. One creating rule.** V12 accepts the read only when one rule creates the shape.
- **B. The walk.** The solver compares the creating rules' conditions, then follows every rule that can run between a creating rule being chosen and running. V12 refuses the read wherever two records can result and wherever it cannot follow.
- **C. Read the test again.** Nothing is refused; the runtime reads a rule's test again just before its body.
- **D. A declared limit.** V12 accepts the read when the prohibition is written, checked at run time, and otherwise asks the author to pick one record in the read.

Every refusal below is of the read in rule `Remind`, by V12. The walk refuses no rule for creating a flag.

| Spec | Today | Under the walk | Decided at |
|---|---|---|---|
| pair | read accepted; two flags, the read fails | refused | step (a) |
| exclusive | read accepted; one flag | accepted | steps (a) and (b) |
| cleared | read accepted; two flags or one by firing order | refused | step (b) |
| flush | read accepted; one flag in either order | accepted | step (b) |
| recharge | read accepted; two flags or one by firing order | refused | step (c) |

#### The walk

The author writes nothing new. The walk has three steps. Each either shows that no account can get two flags in one transaction or refuses the read.

**(a) The creating rules, compared.** For each pair of rules that create `DelinquencyFlag` and both run inside the act's transaction, V12 asks the solver the question V1 asks: can one record be in both conditions at one commit? The pair spec's test asserts that the solver does not prove the pair spec's rules apart (an account at -5 is in both), and does prove the exclusive spec's apart.

**(b) The rules that can run in between.** A firing is chosen at one commit and runs later, on the test it was chosen with. What runs between the two is the firings chosen with it that run first, and everything those set off, since each firing's own commits are processed before the next sibling runs (`apply` in `CommitProcessor.kt`). So the walk takes, for each creating rule:

- every rule inside the transaction that can be chosen at the same commit (`canCoFire` in `CoFiring.kt`);
- every rule that those rules' commits set off in turn (`rulesFiredByCommitsOf` in `QuiescenceCheck.kt`, which V16 walks to prove rules stop).

For each such rule that writes a field a creating rule's condition reads, or creates or deletes a record that condition consults, the solver is asked about that rule's body: with a record in a creating rule's condition before the body, can it be newly in a creating rule's condition, the same rule's or another's, after? This is the shape of the question V2 asks (`staysInItsCondition` in `RuleBodyQuestions.kt`).

- Cleared spec: `Forgive` can be chosen with `OpenDelinquencyEpisode` and writes `balance`. An account at -5 is taken into `OpenClearedEpisode`'s condition. Refused.
- Flush spec: `Forgive` writes 0, which never reaches `OpenFlushEpisode`'s `balance >= 100`. Accepted.
- Exclusive spec: `RecordBalance` writes `balance`, but it runs at the report's commit, before either creating rule is chosen (the pair spec's test asserts `canCoFire` is false for it beside each creating rule). Accepted.

**(c) Where the walk stops and refuses.** It refuses the read rather than follow:

- a chain of firings, where the record leaves and comes back through several rules' commits, as `Forgive` then `Recharge` in the recharge spec;
- a write through a reference to another record, such as `account.balance = reported`, in a rule that can run in between;
- a count over the records, which the solver's translation does not work out.

Rules written `after commit` or fired by a schedule are not walked. Each runs as a transaction of its own and reads its condition again before its body (`drainAfterQueue` in `Envelope.kt`, `fireFor` in `TickRunner.kt`), so it never runs on an earlier test.

On the cleared spec the author reads (the account in the example is the solver's):

> rule 'Remind' reads '(OpenDelinquencyFlag for ...)' as one record, but nothing keeps an account to one 'OpenDelinquencyFlag': rule 'Forgive', which can fire at the same commit as 'OpenDelinquencyEpisode', takes an Account with balance -5 into the condition of 'OpenClearedEpisode', so both can create one before 'OpenDelinquencyEpisode' runs on its earlier test; select one with 'latest(...)' or 'first(...)' instead, or, if an account is to have one, move 'Forgive' to 'after commit' or create the 'DelinquencyFlag' in one rule

The two fixes an author has, against the cleared spec:

```velle
-- intends one flag: move the rule that runs in between behind the commit
rule Forgive after commit when Delinquent { balance = 0 }     -- runs as its own transaction, after the flag is opened;
                                                              -- OpenClearedEpisode then reads a fresh test and sees the flag

-- intends several: give the flag an order and pick one in the read
shape DelinquencyFlag {
    account: one Account                                      -- the field the read selects by
    note: text                                                -- "opened" or "cleared"
    openedOn: timestamp on create                             -- filled at creation; two flags of one transaction share it
}
rule Remind when Reminder {
    Letter from { body: latest(OpenDelinquencyFlag for account by openedOn, note)?.note }
                                                              -- the latest open flag, 'note' breaking a tie; V12 has nothing to prove
}
```

Tests: "the cleared spec with Forgive moved after the commit is accepted and makes one flag in either order" in `SiblingFiringsTest.kt`; "the read written with latest is accepted beside the two rules, needs a second property since both flags share one commit's timestamp, and then finds one flag".

**If we do the walk**
- Pro: the author writes nothing new, and safe specs, the exclusive and flush specs, keep their reads.
- Pro: every ruling is a question to the solver about what the rules do, the direction of OQ257 D1.
- Pro: a read the compiler accepts cannot fail at run time through any route the walk follows.
- Con: the largest of the four checks. V12 must reason about which firings run between which, and a new solver question is needed.
- Con: it refuses whatever it cannot follow, whether or not two records can result there (gaps G1 to G3).
- Con: it keeps V12's readings of how the one creating rule is spelled (gap G5).

**If we don't**
- A: simple, but refuses the exclusive spec's read, which is safe, and accepts the recharge spec's read, which can find two.
- C: nothing is refused, but the second rule's flag is silently not created and which flag survives depends on firing order, against `evaluation.md` "Ordering within step 6 is never observable in a valid spec".
- D: one rule an author can say, but the limit is checked at run time. Where the rules do create two, every such request is refused at the end of its transaction, and nothing at compile time says the rules break the declared limit.

#### Proposed changes

- `compiler/src/main/kotlin/velle/validation/SingularProofCheck.kt`: step (a) asks the solver of each pair of creating rules that run inside the transaction; step (b) collects the rules that can run in between and asks the solver about each that changes what a creating condition reads; step (c) refuses a chain, a write through a reference, and a count.
- `compiler/src/main/kotlin/velle/validation/QuiescenceCheck.kt`: `rulesFiredByCommitsOf` made reachable from V12.
- `compiler/src/main/kotlin/velle/translation/RuleBodyQuestions.kt`: the question whether a body can take its record newly into another rule's condition.
- `wiki/Normative/checks.md` V12 and `wiki/Normative/singular_references.md` "Refinements: the whole-spec singularity proof": the walk, with the pair and cleared specs and their fixes in "What's illegal, and the fix".
- `compiler/src/test/resources/diagnostics/`: one refused spec per message, `V12-two-rules-fire-together.velle`, `V12-a-rule-between-two-creations.velle`, and one for each refusal of step (c); `wiki/Normative/diagnostics.md` regenerated.
- `compiler/src/test/kotlin/velle/SingularProofCreationGuardTest.kt`: the pair, cleared, and recharge spec reads refused; the exclusive and flush spec reads accepted.

**Decided:** B, the walk, 2026-11-30. Dave: "V12 walks the rules' conditions to decide whether more than one record can result", and, on choosing, "I'm pretty sure I want option B". He asked for the gaps to be documented; they are §3.

## 3. Gaps

Each gap says what the walk leaves open and whether a checked-in test shows it. "Not pinned" means no test shows it yet; §5 holds the work item that will.

### What the walk refuses though it may be safe

- **G1. A chain of firings.** The walk refuses when a record can leave a creating condition and come back through more than one rule's commits. The recharge spec does make two flags, so that refusal is right. A spec with a chain that can never make two flags is refused too, and its author must move a rule behind the commit or pick in the read. Not pinned: no test holds a safe chain.
- **G2. A write through a reference.** A rule that can run in between and writes `account.balance` from another record is refused without being examined, because the solver's translation of a body covers the rule's own record only. Rules that write a balance from a payment or an order are common in specs. Not pinned, and not measured against `examples/`.
- **G3. A record created or deleted that the test consults.** A rule that can run in between and creates a `DelinquencyResolution`, or deletes a flag, reopens the creating rule's `not exists` test. In `examples/membership/membership.velle` the solver proves `CloseDelinquencyEpisode` never fires for the member `OpenDelinquencyEpisode` fires for (test "in membership, no rule that can be chosen with OpenDelinquencyEpisode writes a field its condition reads, and CloseDelinquencyEpisode creates the resolution its test consults"). Where that proof fails, whether the solver can answer the question of step (b) about a created or deleted record is not known. If it cannot, the read is refused.
- **G4. A declared prohibition does not help.** An author who writes the prohibition beside the pair spec still has the read refused, since the walk does not count a `never`. The prohibition keeps working as a constraint at run time (test "with a never limiting an account to one open flag, the pair spec is accepted, checked at the end of the transaction, and the balance report is refused naming it"), but it does not license the read. The author who is content with the run-time check has no way to say so, and must pick in the read.

### What stays as it is

- **G5. V12 keeps reading how the creating rule is spelled.** The walk rests on today's one-rule proof: the `not exists` test, `account: this`, one creation per firing, the record never rejoining. Those stay readings of spelling, against the direction of OQ257 D1, because the solver cannot relate a count of flags to an `exists` test (test "asked of the solver, each of two rules that open a flag for one account is not proven to keep it to one flag" in `SiblingFiringsTest.kt`). OQ53 holds the solver's work on `count`.
- **G6. The step limit.** A question the solver cannot answer within its step limit is "could not tell" (`compiler/CLAUDE.md`, "The solver"), and the walk then refuses the read. Not pinned.

### What is predicted and not yet shown

- **G7. The new solver question does not exist.** The cleared spec's refusal and the flush spec's acceptance in the table of D1 are what the walk should answer. The tests pin what the runtime does with those specs (two flags or one; one in either order) and that `Forgive` can be chosen with `OpenDelinquencyEpisode`. No test asks the solver whether `Forgive`'s body takes an account into `OpenClearedEpisode`'s or `OpenFlushEpisode`'s condition.
- **G8. A mix of rules inside and behind the commit.** That a rule behind the commit never runs on an earlier test is pinned for one creating rule ("one creating rule behind after commit keeps the read without a never, and the never written beside it is refused by V29"). Two creating rules, one inside the commit and one behind it, are not pinned.
- **G9. The examples under the whole walk.** For `examples/membership/membership.velle` only the rules that can be chosen with `OpenDelinquencyEpisode` were measured. The rules those set off in turn were not, and `working-docs/examples/survey/43-advisory-names-oq-tag-accepted.velle` was not measured at all. Either read may be refused under G1 or G2 once the walk runs. If one is, that is a finding to bring to Dave before the example is changed.
- **G10. The search of the examples is not checked in.** The claim in §1 that only two reads of this kind exist came from a test that was not kept.
- **G11. Messages for step (c).** Only the cleared spec's message is drafted. The messages for a chain, a write through a reference, and a count are not written. Each must name the rule the walk stopped at and the two fixes.

### What belongs to another question

- **OQ275.** A result that depends on the order of sibling firings when no read assumes one record. The walk says nothing about it: it runs only where a read expects one record.

## 4. The build

In build order, from D1's "Proposed changes":

1. Tests that pin the gaps that can be pinned before the walk exists: the search of the examples (G10), a safe chain (G1), a write through a reference in a rule that runs in between (G2), a resolution created in between (G3), a creating rule inside the commit beside one behind it (G8).
2. `RuleBodyQuestions.kt`: the new question, with tests asking it of the cleared and flush specs (G7).
3. `SingularProofCheck.kt` and `QuiescenceCheck.kt`: steps (a), (b), (c), with the messages (G11).
4. Every example and survey spec validated under the walk; any read newly refused is brought to Dave (G9).
5. `checks.md` V12, `singular_references.md`, the diagnostics specs, and `diagnostics.md` regenerated.
6. `SingularProofCreationGuardTest.kt`: the pair, cleared, and recharge spec reads refused; the exclusive and flush spec reads accepted.

## 5. Work items

- [ ] Check in the test that lists every read V12 visits in `examples/` and the survey specs with the rules that create its base shape (G10).
- [ ] Pin G1, G2, G3, and G8 with a spec and a test each, showing what the runtime does today.
- [ ] Write the solver question of step (b) and ask it of the cleared and flush specs (G7).
- [ ] Build steps (a), (b), and (c) in V12, with a message and a diagnostics spec for each refusal (G11), and pin the step limit's refusal (G6).
- [ ] Validate every example and survey spec under the walk and report any read newly refused to Dave (G9).
- [ ] Rewrite `checks.md` V12 and `singular_references.md` around the walk and regenerate `diagnostics.md`.
