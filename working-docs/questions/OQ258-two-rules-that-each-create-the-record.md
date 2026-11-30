# OQ258 — What V12 needs before it accepts a read that expects one record

**Status:** opened 2026-11-29 from building OQ255; file written 2026-11-30. Needs Dave's decision: D1 and D2 await him (D2 matters only if D1 is D). §3 holds the context of OQ275, a question of its own.

**In plain terms:** A spec can read "the account's open delinquency flag" as one record. Today the compiler accepts that read even when the rules can open two flags for one account, and the read then fails while the system runs. Two flags may be what the author wants. What is wrong is a read that assumes one when nothing in the spec says there is at most one.

**See:** `wiki/Normative/checks.md` V12, what the check proves today, and V10, V29, how a `never` is checked. `wiki/Reference/Reference-21-never.md` "Three kinds of prohibition, by the shape it names". `wiki/Normative/singular_references.md` "Refinements: the whole-spec singularity proof". `wiki/Normative/evaluation.md` "Processing one commit", steps 5 and 6. `compiler/src/main/kotlin/velle/validation/SingularProofCheck.kt`, the check. `compiler/src/test/kotlin/velle/SingularProofCreationGuardTest.kt` and `compiler/src/test/kotlin/velle/SiblingFiringsTest.kt`, the tests that pin every claim below. OQ257 (its D1 says no proof should depend on how a condition is spelled). OQ275 (§3).

---

## Roster

- **D1, D2**: the decisions, §2. **Options A, B, C, D**: the answers to D1. **Steps (a), (b), (c)**: the steps of option B's walk.
- **The specs**, each the spec of a test in `SingularProofCreationGuardTest.kt` unless named otherwise:
  - **pair spec**: `OpenDelinquencyEpisode` (`balance < 0`) and `OpenOwingEpisode` (`balance < 10`) each create a flag.
  - **exclusive spec**: the same, with `Owing` at `balance >= 0 and balance < 10`.
  - **cleared spec**: `OpenDelinquencyEpisode` and `OpenClearedEpisode` (`balance >= 0`), beside `Forgive`, which sets a negative balance to 0.
  - **flush spec**: the cleared spec with `OpenFlushEpisode` (`balance >= 100`) in place of `OpenClearedEpisode`.
  - **recharge spec**: one creating rule, `OpenDelinquencyEpisode`, beside `Forgive` and `Recharge`, which sets a zeroed balance to -1 once.
  - **warnings spec**: `Forgive`, `Warn`, and `NoteClearing`, no flags; in `SiblingFiringsTest.kt`.
- **The prohibition**: `never (Account where count(OpenDelinquencyFlag where account == this) > 1)`, "an account has at most one open flag".
- **V1, V2, V10, V12, V15, V16, V29**: checks in `wiki/Normative/checks.md`. V1 refuses two rules that assign one field and can fire for one record at one commit. V2 proves a rule's body takes its record out of its condition. V10 proves a guarantee rule by rule. V12 proves that a read written `(Refinement for x)` finds at most one record. V15 refuses sibling firings whose order changes the outcome. V16 proves rules stop firing. V29 asks a rule that fires with nobody asking to keep every constraint.
- **Step 5, step 6**: the steps of `process(C)` in `evaluation.md` "Processing one commit". Step 5 chooses every firing a commit sets off; step 6 runs them.
- **OQ53, OQ81, OQ257, OQ275**: open or settled questions in `working-docs/QUESTIONS.md`; OQ275's context is §3.

Terms from `wiki/Normative/GLOSSARY.md`: a **commit** is one change entering the state; a **transaction** is an act's commit with every commit its rules produce, kept or undone whole; **sibling firings** are two firings set off by one commit; a **constraint** is a `never` over a stored shape, holding at the end of every transaction; a **guarantee** is a `never` the compiler proves the rules keep; the **SMT solver** is the program the compiler asks whether conditions can all hold at once.

## 1. What runs today

### What V12 proves

V12 accepts `(OpenDelinquencyFlag for account)` as one record when every rule that creates a `DelinquencyFlag`, looked at on its own, tests `not exists OpenDelinquencyFlag for this`, gives the new flag `account: this`, and creates one flag per firing (`fieldsCountedForSubject`, `uncountedCreationReason`, `severalPerFiringReason` in `SingularProofCheck.kt`), and when an account cannot lose its open flag and rejoin (`antiMonotoneFailure`, `changedWitnessReason`, `deletedWitnessReason`, `movedMemberWrite`). It does not count a `never`, and it never compares one creating rule with another.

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

A balance report taking an account from 20 to -5 sets the balance; at that commit the account enters both rules' conditions and both are chosen before either runs (step 5; `pinFirings` in `CommitProcessor.kt`). Each runs on the test it was chosen with, which is not read again (step 6), so each opens a flag. The next `Reminder` stops with `(OpenDelinquencyFlag for ...) is not singular (2 matches) — at-most-one proof gap`, quoted as the runtime prints it. Either order makes two flags.

A rule written `after commit` or fired by a schedule is different: it runs as its own transaction and reads its condition again under that transaction's locks (`drainAfterQueue` in `Envelope.kt`, `fireFor` in `TickRunner.kt`), so it sees the other rule's flag. The test "two firings of one rule chosen from one commit both run, though the first makes the second's condition false" in `SiblingFiringsTest.kt` pins that a firing inside a commit does not.

### Two more routes to two flags, both accepted today

- **The cleared spec** ("V12 - two rules whose conditions never hold together are accepted, and a sibling that runs between them makes two flags in one order and one in the other"). The solver proves the two creating rules never fire for one record at one commit. Yet an account created at -5 gets two flags when `Forgive` runs first: its write takes the account into `OpenClearedEpisode`'s condition at a later commit, which opens a flag, and then `OpenDelinquencyEpisode` runs on its earlier test and opens a second.
- **The recharge spec, with one creating rule** ("V12 - one creating rule is accepted, and a sibling that takes the account out and back into its condition makes two flags in one order and one in the other"). `Forgive` sets the balance to 0, `Recharge` sets it to -1 once, the account enters `OpenDelinquencyEpisode`'s condition again at that commit and gets a flag, and the firing chosen first then runs on its earlier test and opens a second. So today's one-rule proof has the same hole.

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

### What the prohibition does today

The prohibition, `never (Account where count(OpenDelinquencyFlag where account == this) > 1)`, is a **constraint**: `Account` is a stored act (Reference §21: "A prohibition over a stored (non-transient) act is also a constraint"). It is not a guarantee, because it reads no field a rule assigns; V10 asks the solver only about such a `never` (`checkNeverReadsNoAssignedField` in `NeverObligationCheck.kt`). The validator does not try to prove it: it is checked at run time, at the end of each transaction, not at the door, since rules create the flags it reads (`evaluation.md` "The door's moment"). V12 does not count it today.

- **Pair spec** with the prohibition: accepted. The balance report from 20 to -5 is refused at the end of its transaction, "BalanceReport refused: Account#1 would be an Account where count(OpenDelinquencyFlag where account == this) > 1.", and no flag is kept. Test: "with a never limiting an account to one open flag, the pair spec is accepted, checked at the end of the transaction, and the balance report is refused naming it".
- **Exclusive spec** with it: accepted; the report opens one flag. Test: "with the same never, the exclusive spec is accepted and the balance report opens one flag".
- **Cleared spec** with it: accepted; an account created at -5 is refused in one firing order and kept with one flag in the other. Test: "with the same never, the cleared spec is accepted, and an account at -5 is refused in one firing order and kept with one flag in the other".
- **Beside a creating rule that runs `after commit` or on a schedule**, the prohibition itself is refused by V29: the firing has nobody to refuse, so the solver is asked whether it keeps the prohibition, and it "does not work out the value of one of `count(OpenDelinquencyFlag where account == this)`, `exists OpenDelinquencyFlag for this`". Without the prohibition, that one rule keeps the read today. Test: "one creating rule behind after commit keeps the read without a never, and the never written beside it is refused by V29".

The author does not choose between "refused at the door" and "recorded as a finding" on a `never`: a `never` always refuses, at the door or at the end of the transaction according to what it reads. A finding is a different spelling, a refinement of the forbidden records and a rule that records them (`patterns.md` "Validation rejection is data").

### What the examples hold

No spec under `examples/` or `working-docs/examples/survey/` has two rules creating the base shape of a refinement read as one record. I looked with the compiler's model (every read V12 visits, `forEachSpecExpr`, and every rule creating its base shape, `creationsWithLoops`), in a test run once and not kept. Two such reads exist, each behind one creating rule that runs inside the commit:

- `examples/membership/membership.velle`: `CloseDelinquencyEpisode` reads `(OpenDelinquencyFlag for this)`; only `OpenDelinquencyEpisode` creates `DelinquencyFlag`.
- `working-docs/examples/survey/43-advisory-names-oq-tag-accepted.velle`: `ResolveFlag` reads `(OpenFlag for ...)`; only `FlagMember` creates `Flag`.

Both still validate with a prohibition added (test "membership and survey file 43 still validate with a never limiting each member to one open flag").

## 2. What to decide

### D1. What must a spec say before V12 accepts a read that expects one record?

Which of these should V12 do?

Every refusal in the table is of the read in rule `Remind`, by V12. No option refuses a rule for creating a flag.

| Spec | Today | A | B, the walk | C | D, no prohibition | D, with the prohibition (at run time) |
|---|---|---|---|---|---|---|
| pair | read accepted; two flags, the read fails | refused | refused | one flag, its note set by firing order | refused | accepted; the report from 20 to -5 is refused naming the prohibition |
| exclusive | read accepted; one flag | refused | accepted | one flag | refused | accepted; one flag |
| cleared | read accepted; two flags or one by order | refused | refused | one flag, its note set by order | refused | accepted; the account at -5 is refused in one order, kept with one flag in the other |
| recharge | read accepted; two flags or one by order | accepted; two flags or one by order | refused | one flag | refused under D2 "no"; accepted, as today, under "yes" | accepted; the account at -5 is refused in one order, kept with one flag in the other |

- **A. One creating rule.** V12 accepts the read only when one rule creates the shape.
- **B. The walk.** In Dave's words, "V12 walks the rules' conditions to decide whether more than one record can result." The solver compares the creating rules' conditions, then follows every rule that can run between a creating rule being chosen and running, and V12 refuses the read wherever it cannot follow. Detail below.
- **C. Read the test again.** Nothing is refused; the runtime reads a rule's test again just before its body, so a second rule does not create.
- **D. A declared limit.** Dave, 2026-11-30: "In the example spec, the OpenDelinquencyEpisode and OpenOwingEpisode seem less important to V12 than the fact that there's no prohibition written to prevent multiple OpenDelinquencyFlag records for an account. Given the spec, either the author intends more than one and need to fix the Reminder to pick one, or they intend only one and forgot to add a prohibition." V12 accepts the read when a prohibition says there is at most one, and otherwise asks the author to pick one in the read. It does not reason about the rules. Detail below.

**Recommendation: D now, with D2 "no", and the walk later as a compile-time proof of the declared prohibition** (section "B and D together"). D holds whatever route the rules take, recharge included, and gives the author one rule to follow. The walk is the larger check, and it refuses wherever it meets a chain of firings or a write through a reference. Its value is greatest as a proof that a declared limit holds, so that the run-time refusal never happens.

#### Option B in detail: the walk

The walk has three steps. Each step either proves that no account can get two flags in one transaction or refuses the read.

**(a) The creating rules, compared.** For each pair of rules that create `DelinquencyFlag` and both run inside the act's transaction (`onCommitRules` in `RuleDisjointness.kt`), V12 asks the solver the question V1 asks, `firingTogether`: can one record be in both conditions at one commit? The pair spec's test asserts that the solver does not prove the pair spec's rules apart (an account at -5 is in both), and does prove the exclusive spec's apart. So the pair spec's read is refused and the exclusive spec's passes this step.

**(b) The rules that can run in between.** A firing is chosen at one commit and runs later, on the test it was chosen with (step 6). Between the two, other rules can run. The walk takes, for each creating rule:

- every rule inside the transaction that can be chosen at the same commit (`canCoFire` in `CoFiring.kt`);
- every rule that those rules' commits set off in turn (the graph `rulesFiredByCommitsOf` in `QuiescenceCheck.kt`, which V16 walks to prove rules stop).

For each such rule that writes a field a creating rule's condition reads, or creates or deletes a record that condition consults, the solver is asked about that rule's body: with a record in a creating rule's condition before the body, can it be newly in a creating rule's condition (the same rule's or another's) after? This is the shape of the question V2 asks through the body translation (`staysInItsCondition` in `RuleBodyQuestions.kt`).

- Cleared spec: `Forgive` can be chosen with `OpenDelinquencyEpisode` (the cleared spec's test asserts `canCoFire`) and writes `balance`. The solver finds an account at -5 that `Forgive` takes into `OpenClearedEpisode`'s condition. Refused.
- Flush spec: `Forgive` writes 0, which never reaches `OpenFlushEpisode`'s `balance >= 100`. Accepted. The flush spec's test shows it makes one flag in either order.
- Exclusive spec: `RecordBalance` writes `balance`, but it runs at the report's commit, before either creating rule is chosen. The pair spec's test asserts `canCoFire` is false for it beside each creating rule. Accepted.
- Recharge spec: `Forgive`'s own body only takes the account out of the condition. But its commit sets off `Recharge`, which writes `balance` again, a chain. Refused at step (c).
- `examples/membership/membership.velle`: no rule that can be chosen with `OpenDelinquencyEpisode` writes a field its condition reads. `CloseDelinquencyEpisode` creates the resolution its `not exists` test consults, but the solver proves the two never fire for one member, since one fires on leaving `Delinquent` and the other on entering it (test "in membership, no rule that can be chosen with OpenDelinquencyEpisode writes a field its condition reads, and CloseDelinquencyEpisode creates the resolution its test consults"). The rules those set off in turn were not measured.

**(c) Where the walk stops and refuses.** It refuses the read rather than follow:

- a chain of firings, where the record leaves and comes back through several rules' commits, as in the recharge spec;
- a write through a reference to another record. The body translation states a body over the rule's own record (`body.subject`), so `account.balance = reported` from a report is outside it;
- a count over the records, which the translation does not work out (the V29 message in the test "one creating rule behind after commit keeps the read without a never, and the never written beside it is refused by V29").

Rules written `after commit` or fired by a schedule are not walked and need not be. Each runs as a transaction of its own and reads its condition again under that transaction's locks before its body (`drainAfterQueue` in `Envelope.kt`, `fireFor` in `TickRunner.kt`). So it never runs on a stale test, and anything it writes is seen by the next firing's fresh test.

On the cleared spec the author reads (the account in the example is the solver's):

> rule 'Remind' reads '(OpenDelinquencyFlag for ...)' as one record, but nothing keeps an account to one 'OpenDelinquencyFlag': rule 'Forgive', which can fire at the same commit as 'OpenDelinquencyEpisode', takes an Account with balance -5 into the condition of 'OpenClearedEpisode', so both can create one before 'OpenDelinquencyEpisode' runs on its earlier test; select one with 'latest(...)' or 'first(...)' instead, or, if an account is to have one, move 'Forgive' to 'after commit' or create the 'DelinquencyFlag' in one rule

Moving `Forgive` behind the commit fixes the rules (test "the cleared spec with Forgive moved after the commit is accepted and makes one flag in either order" in `SiblingFiringsTest.kt`).

- Pro: the author writes nothing new. Safe specs, the exclusive and flush specs, keep their reads.
- Pro: every ruling is a question to the solver about what the rules do, in the direction of OQ257 D1.
- Con: the largest of the four checks: V12 must reason about which firings run between which, and a new solver question is needed.
- Con: it refuses whatever it cannot follow, a chain or a write through a reference, whether or not two records can result there.
- Con: it keeps V12's one-rule readings of spelling (the `not exists` test, one creation per firing, the record never rejoining), which the walk relies on.

#### Option D in detail: a declared limit

When neither a prohibition nor a picking read is there, the author reads:

> rule 'Remind' reads '(OpenDelinquencyFlag for ...)' as one record, but nothing in the spec says an Account has at most one 'OpenDelinquencyFlag'. If it has at most one, say so: 'never (Account where count(OpenDelinquencyFlag where account == this) > 1)'. If it can have several, pick one in the read: 'latest(OpenDelinquencyFlag for account by ...)', naming properties that tell apart two flags created in one transaction

The two fixes, against the pair spec:

```velle
-- intends one: add the prohibition, a constraint checked at the end of every transaction
never (Account where count(OpenDelinquencyFlag where account == this) > 1)

-- intends several: give the flag an order and pick one in the read
shape DelinquencyFlag {
    account: one Account                                      -- the field the read selects by
    note: text                                                -- "opened" or "owing"
    openedOn: timestamp on create                             -- filled at creation; two flags of one transaction share it
}
rule Remind when Reminder {
    Letter from { body: latest(OpenDelinquencyFlag for account by openedOn, note)?.note }
                                                              -- the latest open flag, 'note' breaking a tie; nothing to prove
}
```

The second property is needed: with `by openedOn` alone the reminder is refused at run time, "latest(... by openedOn) does not discriminate: 2 instances share the ordering datum" (test "the read written with latest is accepted beside the two rules, needs a second property since both flags share one commit's timestamp, and then finds one flag"; Reference §10 says two records of one transaction carry the same commit timestamp).

Which prohibitions V12 can count: one that keeps two open flags out of the store. A constraint does: the transaction that would leave two is refused and nothing of it is kept (the pair spec's prohibition test). A guarantee does, once V10 proves it. A refusal, a `never` over a transient request, says nothing about the flags an account holds. A finding records the case and leaves both flags in the store, so it cannot count.

How V12 recognises the prohibition: by its spelling, `never (Account where count(OpenDelinquencyFlag where account == this) > 1)`, the field after `where` being the one the read finds its record by; `> 1`, `>= 2`, and the `requires count(...) <= 1` spelling (`grammar.md`, which turns it into the same `never`) read alike. Asking the solver instead does not work today: the translation does not work out a count over a refinement, as the V29 message says. So D adds one reading of spelling to V12, and only one.

- Pro: one rule an author can say: a read of one record needs a prohibition that says so, or a pick. It matches the two cases a product owner would name.
- Pro: holds whatever route the rules take, since the constraint is checked over the settled state; under D2 "no", the recharge spec too.
- Con: the exclusive spec's read, safe today, needs a one-line prohibition.
- Con: the prohibition is checked at run time, not proven. Where the rules do create two, as in the pair spec, every such balance report is refused at the end of its transaction naming the prohibition, and nothing at compile time tells the author the rules break the limit they declared. In the cleared and recharge specs the refusal depends on firing order (OQ275).
- Con: beside a creating rule that runs `after commit` or on a schedule, V29 refuses the prohibition, because the solver cannot relate the count to the rule's own `not exists` test. Such a read must pick until that is solved. No example has one.

#### B and D together

They are not rivals. D says what the author must declare; the walk could later prove that the declared prohibition holds, so that the compiler reports the rules that break it instead of the runtime refusing a request. In the pair spec the compiler would then name `OpenDelinquencyEpisode` and `OpenOwingEpisode` as breaking the prohibition, where today the balance report is refused.

What that takes: the prohibition would be proven rule by rule, as V10 proves a guarantee and V29 a firing with nobody asking. Each creating rule's question is whether, with at most one open flag before its body, there is at most one after; the solver must work out `count(OpenDelinquencyFlag where account == this)` and relate it to the rule's `not exists` test, which it does not do today (the V29 message above). The walk's steps (a) to (c) cover the firings that run on a stale test. OQ53 already lists specs refused because the solver does not work out `count` (survey files 03 and 09); that is where the count belongs. OQ81 asks the neighbouring question for a prohibition over a walk of a relationship, whether it may be enforced at run time rather than proven; it does not ask about counts.

What is asked now is D1 only: B alone, D alone, or D now with the walk left as that later proof. The last is D; the later proof would be a work item under OQ53, not decided here.

#### Options A and C in brief

- **A.** Message on the pair spec: "rule 'Remind' reads '(OpenDelinquencyFlag for ...)' as one record, but more than one rule creates a 'DelinquencyFlag' ('OpenDelinquencyEpisode' and 'OpenOwingEpisode'), and the compiler proves at most one only when one rule creates it; select one with 'latest(...)' or 'first(...)' instead, or, if an account is to have one, create the 'DelinquencyFlag' in one rule". Pro: simple; refuses the cleared spec's read. Con: refuses the exclusive spec's read, which is safe ("The compiler errors when a statement's meaning is undefined"); counts rules, a reading of spelling; accepts the recharge spec's read, which can find two.
- **C.** Step 6 reads each firing's condition again before its body (except over a transient act, `evaluation.md` "Transient acts"). Pro: the read always finds one flag. Con: the second rule's flag is silently not created, and which flag survives depends on firing order, against `evaluation.md` "Ordering within step 6 is never observable in a valid spec"; V15's exemption of condition reads (`checks.md` V15) no longer holds; changes what every rule sees inside a commit. A gain: the `never` proofs could take a rule's condition as holding at every firing (`FiringMoment.ANY` in `NeverQuestions.kt`).

#### What becomes of OQ257 D1's readings of spelling in V12

- Under D with D2 "no": the one-rule readings go (`fieldsCountedForSubject`, `uncountedCreationReason`, `severalPerFiringReason`, `antiMonotoneFailure` and its legs, `movedMemberWrite`, the "base is an act" refusal), since the constraint holds over the settled state however the rules got there. One reading remains: the prohibition's count spelling, until the solver can work out a count.
- Under D with D2 "yes": those readings stay for a single creating rule, and the prohibition's spelling is added.
- Under A or B: they all stay. They cannot be asked of the solver: it cannot relate a count to an `exists` test ("asked of the solver, each of two rules that open a flag for one account is not proven to keep it to one flag" in `SiblingFiringsTest.kt`), and inside a commit a rule's condition is not read again, so a question that takes it as holding is asked of the wrong state.

#### Proposed changes

Option D:
- `compiler/src/main/kotlin/velle/validation/SingularProofCheck.kt`: the read of a refinement is accepted when a `never` counts its records by the field the read finds by, over the record after `for`, with `> 1`; otherwise refused with the message above. Under D2 "no", the one-rule legs are removed; under "yes", they run when one rule creates the shape.
- `wiki/Normative/checks.md` V12 and `wiki/Normative/singular_references.md` "Refinements: the whole-spec singularity proof": rewritten around the prohibition and the pick, with the pair spec and both fixes in "What's illegal, and the fix".
- `compiler/src/test/resources/diagnostics/V12-nothing-says-at-most-one.velle`: the pair spec, and `wiki/Normative/diagnostics.md` regenerated.
- Under D2 "no": `examples/membership/membership.velle` gains `never (Member where count(OpenDelinquencyFlag where member == this) > 1)`, `working-docs/examples/survey/43-advisory-names-oq-tag-accepted.velle` gains `never (Member where count(OpenFlag where member == this) > 1)`, and the examples' output is regenerated.
- `compiler/src/test/kotlin/velle/SingularProofCreationGuardTest.kt`: reads without a prohibition or a pick are refused; with the prohibition, accepted.

Option B:
- `compiler/src/main/kotlin/velle/validation/SingularProofCheck.kt`: step (a) asks `firingTogether` of each pair of creating rules in `onCommitRules()`; step (b) collects the rules that can run between (`canCoFire`, and `rulesFiredByCommitsOf` made reachable from `QuiescenceCheck.kt`) and asks the solver about each that changes what a creating condition reads; step (c) refuses a chain or a write through a reference; messages as drafted above.
- `compiler/src/main/kotlin/velle/translation/RuleBodyQuestions.kt`: the question whether a body can take its record newly into another rule's condition.
- `wiki/Normative/checks.md` V12 and `wiki/Normative/singular_references.md`: the walk, with the pair and cleared specs and their fixes.
- `compiler/src/test/resources/diagnostics/V12-two-rules-fire-together.velle` and `V12-a-rule-between-two-creations.velle`, and `wiki/Normative/diagnostics.md` regenerated.
- `compiler/src/test/kotlin/velle/SingularProofCreationGuardTest.kt`: the pair, cleared, and recharge spec reads refused; the exclusive and flush spec reads accepted.

Option A: `SingularProofCheck.kt` refuses the read when more than one rule creates the base shape; `checks.md` V12 and `singular_references.md` say one rule creates it; diagnostics spec `V12-two-rules-create-the-record.velle`; the pair, cleared, and flush spec tests become refusals.

Option C: `evaluation.md` step 6, its ordering paragraph, and "Transient acts"; `CommitProcessor.kt` `apply` skips a firing whose record left its condition; `checks.md` V15 and `OneWriterCheck.kt`, `TransitionInterferenceCheck.kt` stop exempting condition reads; `NeverQuestions.kt` `FiringMoment.ANY` takes the condition as holding; the tests that pin two flags become one.

### D2. Under D, does a read behind one creating rule keep passing without a prohibition?

This matters only if D1 is D. Should V12 keep today's one-rule proof, so a read whose shape one rule creates under its own `not exists` test needs no prohibition (yes), or require the prohibition for every read that expects one record (no)?

**Recommendation: no.** The recharge spec shows the one-rule proof accepts a read that can find two flags, and D's prohibition closes that; the cost is one line in each of two example files.

What each answer does to `CloseDelinquencyEpisode` in `examples/membership/membership.velle`:

```velle
shape Member {                                                -- the member, a stored shape; its other fields in the file
    balance: decimal initially 0                              --   (name, plan, deposits, and so on) do not bear on the read
}
shape Delinquent = Member where balance < 0                   -- below zero
shape DelinquencyFlag {
    member: one Member                                        -- the field the read finds the flag by
    flaggedOn: Date
}
shape DelinquencyResolution {
    flag: one DelinquencyFlag                                 -- closes a flag
    resolvedOn: Date
}
shape OpenDelinquencyFlag = DelinquencyFlag where not exists DelinquencyResolution for this

rule OpenDelinquencyEpisode
    when (Delinquent where not exists OpenDelinquencyFlag for this) { -- the one creating rule, inside the commit
    DelinquencyFlag from { member: this, flaggedOn: today }
}
rule CloseDelinquencyEpisode when leaving Delinquent {        -- fires when a member's balance recovers
    DelinquencyResolution from {
        flag: (OpenDelinquencyFlag for this)                  -- the read V12 must license
        resolvedOn: today
    }
}

never (Member where count(OpenDelinquencyFlag where member == this) > 1)
                                                              -- added under "no"; a constraint, checked at the end of
                                                              -- every transaction; absent under "yes"
```

`working-docs/examples/survey/43-advisory-names-oq-tag-accepted.velle` is the same shape of spec (`act Member`, `rule FlagMember when (Delinquent where not exists OpenFlag for this) { Flag from { member: this } }`, `ResolveFlag` reading `(OpenFlag for ...)`) and gains `never (Member where count(OpenFlag where member == this) > 1)` under "no". Both validate with the line added (test "membership and survey file 43 still validate with a never limiting each member to one open flag").

**Yes (keep the one-rule proof)**
- Pro: no example changes; a single creating rule behind `after commit` or a schedule keeps its read, which V29 would otherwise block (test "one creating rule behind after commit keeps the read without a never, and the never written beside it is refused by V29").
- Con: the recharge spec's read stays accepted and can find two flags, until OQ275 refuses the order-dependent route.
- Con: V12 keeps its readings of rule spelling beside the new one, and two rules for authors to learn.

**No (always require the prohibition)**
- Pro: no accepted read can find two records; one rule for authors.
- Pro: V12's readings of rule spelling go (D1, "What becomes of OQ257 D1's readings").
- Con: membership and survey 43 each gain a line; every such spec does.
- Con: a single creating rule behind `after commit` or a schedule cannot back the read until the solver can relate a count to an `exists` test; the author picks in the read. No example has one.

#### Proposed changes

Under "no": the membership and survey 43 lines above, the one-rule legs removed from `SingularProofCheck.kt`, and the tests of those legs in `SingularProofCreationGuardTest.kt`, `SingularProofMatchedFieldTest.kt`, `SingularProofMovedReferenceTest.kt`, and `SingularProofTakenShapeTest.kt` rewritten as "refused without a prohibition, accepted with one". Under "yes": nothing beyond D1's list.

## 3. OQ275: an order-dependent result with no single-record read

OQ275's question, not decided here: whether the compiler refuses a spec where the order of two sibling firings decides the result, when no read assumes one record. Dave said two flags may be intended; he has not said whether a count that depends on order is acceptable.

The warnings spec ("with no read of one record, a sibling's write that starts another rule before a chosen firing runs gives a different result in each order, and V15 accepts it", `SiblingFiringsTest.kt`):

```velle
act Account { balance: decimal, warnings: integer initially 0 } -- a warning count starting at 0
shape Delinquent = Account where balance < 0                  -- below zero
shape Cleared = Account where balance >= 0                    -- zero or above
rule Forgive when Delinquent { balance = 0 }                  -- sets a negative balance to 0
rule Warn when (Delinquent where warnings == 0) { warnings = warnings + 1 }      -- first warning
rule NoteClearing when (Cleared where warnings == 0) { warnings = warnings + 10 } -- cleared with no warnings
```

An account created at -5 ends with 11 warnings in declaration order and 1 in the other; the compiler accepts it, though `evaluation.md` says "Ordering within step 6 is never observable in a valid spec". V15's transition leg (`TransitionInterferenceCheck.kt`) looks only at named refinements a rule watches, and `(Cleared where warnings == 0)` is not one. With the condition named (`QuietCleared`, and `ClearedUnflagged` for the cleared spec), V15 refuses both ("V15 refuses the same two specs once the watching rule's condition is a named refinement"). Looking at every rule's whole condition that way also refuses `ThankVip` beside `PromoteBuyer` in `examples/loyalty/loyalty.velle`, where `ThankVip`'s own note takes the purchase out ("V15 refuses loyalty's ThankVip beside PromoteBuyer once ThankVip's condition is a named refinement, though ThankVip's own note is what takes the purchase out"). A throwaway change that did not count the watching rule's own effects on its condition newly refused no example or survey spec; this measurement is not checked in.

## 4. The build, once decided

Depends on D1, and on D2 if D1 is D. Once Dave answers, this section gathers the chosen options' "Proposed changes" in build order: code, wiki pages, examples and their regenerated output, the diagnostics spec and `diagnostics.md`, tests.

## 5. Work items

- [ ] Build D1, and D2 if D1 is D, once decided, from §4.
