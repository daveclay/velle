# OQ258 — What V12 needs before it accepts a read that expects one record

**Status:** opened 2026-11-29 from building OQ255; file written 2026-11-30. Needs Dave's decision: D1, D2, and D3 await him (D2 matters only if D1 is D, D3 only if D1 is B). §3 holds the context of OQ275, a question of its own.

**In plain terms:** A spec can read "the account's open delinquency flag" as one record. Today the compiler accepts that read even when the rules can open two flags for one account, and the read then fails while the system runs. Two flags may be what the author wants. What is wrong is a read that assumes one when nothing in the spec says there is at most one.

**See:** `wiki/Normative/checks.md` V12, what the check proves today, and V10, V29, how a `never` is checked. `wiki/Reference/Reference-21-never.md` "Three kinds of prohibition, by the shape it names". `wiki/Normative/singular_references.md` "Refinements: the whole-spec singularity proof". `wiki/Normative/evaluation.md` "Processing one commit", steps 5 and 6. `compiler/src/main/kotlin/velle/validation/SingularProofCheck.kt`, the check. `compiler/src/test/kotlin/velle/SingularProofCreationGuardTest.kt` and `compiler/src/test/kotlin/velle/SiblingFiringsTest.kt`, the tests that pin every claim below. OQ257 (its D1 says no proof should depend on how a condition is spelled). OQ275 (§3).

---

## Roster

- **D1, D2, D3**: the decisions, §2. **Options A, B, C, D**: the answers to D1. **Options 1, 2, 3**: the answers to D3.
- **The specs**, each the spec of a test in `SingularProofCreationGuardTest.kt` unless named otherwise:
  - **pair spec**: `OpenDelinquencyEpisode` (`balance < 0`) and `OpenOwingEpisode` (`balance < 10`) each create a flag.
  - **exclusive spec**: the same, with `Owing` at `balance >= 0 and balance < 10`.
  - **cleared spec**: `OpenDelinquencyEpisode` and `OpenClearedEpisode` (`balance >= 0`), beside `Forgive`, which sets a negative balance to 0.
  - **flush spec**: the cleared spec with `OpenFlushEpisode` (`balance >= 100`) in place of `OpenClearedEpisode`.
  - **recharge spec**: one creating rule, `OpenDelinquencyEpisode`, beside `Forgive` and `Recharge`, which sets a zeroed balance to -1 once.
  - **warnings spec**: `Forgive`, `Warn`, and `NoteClearing`, no flags; in `SiblingFiringsTest.kt`.
- **The prohibition**: `never (Account where count(OpenDelinquencyFlag where account == this) > 1)`, "an account has at most one open flag".
- **V1, V2, V10, V12, V15, V29**: checks in `wiki/Normative/checks.md`. V1 refuses two rules that assign one field and can fire for one record at one commit. V2 proves a rule's body takes its record out of its condition. V10 proves a guarantee rule by rule. V12 proves that a read written `(Refinement for x)` finds at most one record. V15 refuses sibling firings whose order changes the outcome. V29 asks a rule that fires with nobody asking to keep every constraint.
- **Step 5, step 6**: the steps of `process(C)` in `evaluation.md` "Processing one commit". Step 5 chooses every firing a commit sets off; step 6 runs them.
- **OQ275**: the open question of §3.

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

Every refusal below is of the read in rule `Remind`, by V12. No option refuses a rule for creating a flag.

| Spec | Today | A | B | C | D, no prohibition | D, with the prohibition (and at run time) |
|---|---|---|---|---|---|---|
| pair | read accepted; two flags; read fails at run time | refused | refused | accepted; one flag, its note set by firing order | refused | accepted; the report from 20 to -5 is refused naming the prohibition |
| exclusive | read accepted; one flag | refused | accepted | accepted; one flag | refused | accepted; one flag |
| cleared | read accepted; two flags or one by order | refused | accepted unless D3 | accepted; one flag, its note set by order | refused | accepted; the account at -5 refused in one order, one flag in the other |

### D1. What must a spec say before V12 accepts a read that expects one record?

- **A.** Only one rule may create the shape; otherwise the read is refused.
- **B.** Two creating rules are allowed when the solver proves they never fire for one record at one commit; what runs between them is D3.
- **C.** Nothing is refused; the runtime reads a rule's test again before its body, so the second rule does not create.
- **D.** Dave, 2026-11-30: "In the example spec, the OpenDelinquencyEpisode and OpenOwingEpisode seem less important to V12 than the fact that there's no prohibition written to prevent multiple OpenDelinquencyFlag records for an account. Given the spec, either the author intends more than one and need to fix the Reminder to pick one, or they intend only one and forgot to add a prohibition." V12 accepts the read when a prohibition says there is at most one; otherwise the author picks one in the read. V12 does not reason about which creating rules overlap or what runs between them.

Which should V12 do?

**Recommendation: D, with the prohibition required always (D2: no).** It refuses the read in all three specs until the author says which case they mean, it is the only option that also closes the recharge spec's hole, and it replaces V12's readings of how rules are spelled with one reading of the prohibition.

#### Option D in detail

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

Which prohibitions V12 can count: one that keeps two open flags out of the store. A constraint does: the transaction that would leave two is refused and nothing of it is kept (the pair spec's test). A guarantee does, once V10 proves it. A refusal, a `never` over a transient request, says nothing about the flags an account holds. A finding records the case and leaves both flags in the store, so it cannot count.

How V12 recognises the prohibition: by its spelling, `never (Account where count(OpenDelinquencyFlag where account == this) > 1)`, the field after `where` being the one the read finds its record by; `> 1` and `>= 2` and the `requires count(...) <= 1` spelling (`grammar.md`, which turns it into the same `never`) read alike. Asking the solver instead does not work today: the translation does not work out a count over a refinement, as the V29 message in the after-commit test says. So D adds one reading of spelling to V12, and only one.

- Pro: one rule an author can say: a read of one record needs a prohibition that says so, or a pick. It matches the two cases a product owner would name.
- Pro: refuses the read in the pair, exclusive, and cleared specs alike until the author says which case they mean; under D2's "no", also the recharge spec.
- Pro: V12 stops reasoning about rule pairs, siblings, and order; the constraint is checked over the settled state, whatever route the rules took.
- Con: the exclusive spec's read, safe today, needs a one-line prohibition.
- Con: the prohibition is checked at run time, not proven. Where the rules do create two, as in the pair spec, every such balance report is refused at its commit naming the prohibition, and nothing at compile time tells the author that the rules break the limit they declared. In the cleared spec the refusal depends on firing order (OQ275).
- Con: beside a creating rule that runs `after commit` or on a schedule, V29 refuses the prohibition, because the solver cannot relate the count to the rule's own `not exists` test. Such a read must pick until that is solved. No example has one.

#### Options A, B, C in brief

- **A.** Message on the pair spec: "rule 'Remind' reads '(OpenDelinquencyFlag for ...)' as one record, but more than one rule creates a 'DelinquencyFlag' ('OpenDelinquencyEpisode' and 'OpenOwingEpisode'), and the compiler proves at most one only when one rule creates it; select one with 'latest(...)' or 'first(...)' instead, or, if an account is to have one, create the 'DelinquencyFlag' in one rule". Pro: simple; refuses the cleared spec's read with no D3. Con: refuses the exclusive spec's read, which is safe ("The compiler errors when a statement's meaning is undefined"); counts rules, a reading of spelling; leaves the recharge spec's hole.
- **B.** For each pair of creating rules that both run inside the transaction (`onCommitRules` in `RuleDisjointness.kt`), V12 asks `firingTogether`, the question V1 asks: can one record be in both conditions at one commit? Rules `after commit` or on a schedule are left out, since they read their condition again. The pair spec's test asserts the solver does not prove the pair apart and does prove the exclusive spec's apart. Message on the pair spec: "rule 'Remind' reads '(OpenDelinquencyFlag for ...)' as one record, but nothing keeps an account to one 'OpenDelinquencyFlag': rules 'OpenDelinquencyEpisode' and 'OpenOwingEpisode' can each create one for the same record at one commit, for example an Account with balance -1 (the solver's example), each before the other's exists; select one with 'latest(...)' or 'first(...)' instead, or, if an account is to have one, give the two rules conditions that exclude each other or create the 'DelinquencyFlag' in one rule". Pro: accepts the exclusive spec; a question to the solver. Con: needs D3 for the cleared spec; leaves the recharge spec's hole; keeps every one-rule reading of spelling.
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

Option A: `SingularProofCheck.kt` refuses the read when more than one rule creates the base shape; `checks.md` V12 and `singular_references.md` say one rule creates it; diagnostics spec `V12-two-rules-create-the-record.velle`; the pair, cleared, and flush spec tests become refusals.

Option B: `SingularProofCheck.kt` asks `firingTogether` of each pair of creating rules in `onCommitRules()` and refuses unless `Never`; `checks.md` V12 and `singular_references.md` gain the sentence; diagnostics spec `V12-two-rules-fire-together.velle`; the pair spec's test becomes a refusal.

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

### D3. Under B, how does V12 account for a sibling that writes between two creating rules?

This matters only if D1 is B. Dave, 2026-11-30, on the cleared spec: "I would like the validator to flag this", and "The invalid part is `(OpenDelinquencyFlag for account)?.note` where it expects a single one for `account`, but nothing has enforced that." Under B the cleared spec's two rules are proven apart, so B alone accepts its read.

| Spec | Option 1 | Option 2 | Option 3 (D1's A) |
|---|---|---|---|
| exclusive | read accepted | read accepted | refused |
| cleared | refused | refused | refused |
| flush (safe; test "beside Forgive, two creating rules whose second condition Forgive's write cannot reach make one flag in either order") | refused | read accepted | refused |

- **Option 1.** A pair proven apart counts only when no rule that can run after one is chosen and before it runs (chosen at the same commit, `canCoFire` in `CoFiring.kt`, or set off in turn, the graph in `QuiescenceCheck.kt`) changes what the other's condition reads. The cleared spec's test asserts `canCoFire` for `Forgive` and `OpenDelinquencyEpisode`; the pair spec's test asserts it is false for `RecordBalance` beside each creating rule, so the exclusive spec's read is accepted. Message on the cleared spec: "rule 'Remind' reads '(OpenDelinquencyFlag for ...)' as one record, but nothing keeps an account to one 'OpenDelinquencyFlag': rules 'OpenDelinquencyEpisode' and 'OpenClearedEpisode' each create one, and rule 'Forgive', which can fire at the same commit as 'OpenDelinquencyEpisode', sets 'Account.balance', which the condition of 'OpenClearedEpisode' reads; select one with 'latest(...)' or 'first(...)' instead, or, if an account is to have one, move 'Forgive' to 'after commit' or create the 'DelinquencyFlag' in one rule". Con: refuses the flush spec, a write of `balance` counting whatever value it writes.
- **Option 2.** Option 1, with the solver asked whether the writer's body can take a record from one creating rule's condition into the other's (the shape of V2's question, `staysInItsCondition` in `RuleBodyQuestions.kt`, which states a body over the rule's own record). Accepts the flush spec; a write through a reference or a chain falls back to option 1.
- **Option 3.** D1's A.

**Recommendation: option 1**, if D1 is B. Moving `Forgive` behind the commit fixes the rules (test "the cleared spec with Forgive moved after the commit is accepted and makes one flag in either order" in `SiblingFiringsTest.kt`).

#### Proposed changes

Option 1: `SingularProofCheck.kt` looks for such a rule for each pair proven apart; `checks.md` V12 and `singular_references.md` gain the sentence; diagnostics spec `V12-a-rule-between-two-creations.velle`; the cleared and flush spec tests become refusals. Option 2: those, and the question in `RuleBodyQuestions.kt`. Option 3: D1's A.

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

Depends on D1, and D2 or D3 according to D1. Once Dave answers, this section gathers the chosen options' "Proposed changes" in build order: code, wiki pages, examples and their regenerated output, the diagnostics spec and `diagnostics.md`, tests.

## 5. Work items

- [ ] Build D1, and D2 or D3, once decided, from §4.
