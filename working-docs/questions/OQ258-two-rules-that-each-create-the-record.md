# OQ258 — What V12 needs before it accepts a read that expects one record

**Status:** opened 2026-11-29 from building OQ255; file rewritten 2026-11-30. Needs no decision: D1 is decided. Build pending.

**In plain terms:** A spec can read "the account's open delinquency flag" as one record. Today the compiler accepts that read even when the rules can open two flags for one account, and the read then fails while the system runs. From now on the author gets that read only by saying in the spec that an account has at most one open flag.

**See:** `wiki/Normative/singular_references.md`, the forms of a read of one record and what licenses each today. `wiki/Normative/checks.md` V12 and V29. `compiler/src/main/kotlin/velle/validation/SingularProofCheck.kt`, the check. `compiler/src/test/kotlin/velle/SingularProofCreationGuardTest.kt`, the tests behind every claim below. OQ276, whether the compiler shows at compile time that the rules keep the declared limit. OQ275, a result that depends on the order of sibling firings when no read expects one record. OQ257, whose D1 says no proof should depend on how a condition is spelled.

---

## Roster

- **D1**: the decision, §3.
- **C1 to C6**: the costs and gaps of D1's answer, §4. C6 was found by the build.
- **The specs**, each the spec of a test in `SingularProofCreationGuardTest.kt`:
  - **pair spec**: `OpenDelinquencyEpisode` (`balance < 0`) and `OpenOwingEpisode` (`balance < 10`) each create a flag.
  - **exclusive spec**: the same, with `Owing` at `balance >= 0 and balance < 10`, so no account is in both conditions.
  - **cleared spec**: `OpenDelinquencyEpisode` and `OpenClearedEpisode` (`balance >= 0`), beside `Forgive`, which sets a negative balance to 0.
  - **recharge spec**: one creating rule, `OpenDelinquencyEpisode`, beside `Forgive` and `Recharge`, which sets a zeroed balance to -1 once.
- **The prohibition**: `never (Account where count(OpenDelinquencyFlag where account == this) > 1)`, "an account has at most one open flag".
- **The singular read**: a read written `(Refinement for x)`, defined in §1.
- **A5**: an advisory in `wiki/Normative/checks.md`, printed when a read makes every commit that touches a shape wait in one queue; it is silenced by `tolerates contention`.
- **V12, V29**: checks in `wiki/Normative/checks.md`. V12 decides whether a singular read is accepted. V29 asks a rule that fires with nobody asking, behind `after commit` or on a schedule, to keep every constraint.
- **Step 5, step 6**: the steps of `process(C)` in `wiki/Normative/evaluation.md` "Processing one commit". Step 5 chooses every firing a commit sets off; step 6 runs them.
- **OQ53, OQ257, OQ275, OQ276**: questions in `working-docs/QUESTIONS.md`.

Terms from `wiki/Normative/GLOSSARY.md`: a **commit** is one change entering the state; a **transaction** is an act's commit with every commit its rules produce, kept or undone whole; a **constraint** is a `never` over a stored shape, holding at the end of every transaction; a **guarantee** is a `never` the compiler proves the rules keep; the **SMT solver** is the program the compiler asks whether conditions can all hold at once.

## 1. What the singular read is

An author who wants one record out of several has two spellings (`singular_references.md`, "The forms"):

- `latest(OpenDelinquencyFlag for account by openedOn)` or `first(...)` picks one from however many there are. It claims nothing, so the compiler has nothing to check.
- `(OpenDelinquencyFlag for account)`, the **singular read**, says there is at most one. It is shorter and needs no order. V12 decides whether the author may write it.

So the singular read is a convenience, and V12 is the check that says when the author has earned it.

## 2. What earns it today, and where that fails

V12 accepts the singular read of a refinement when two things hold, both judged by how the rules are spelled (`singular_references.md`, "Refinements: the whole-spec singularity proof"):

1. Every rule that creates a `DelinquencyFlag` tests `not exists OpenDelinquencyFlag for this`, gives the new flag `account: this`, and creates one flag per firing.
2. A closed flag can never become open again: no rule deletes a resolution, sets a field the test reads, or moves a flag to another account.

Both rest on one assumption: the test in a creating rule is still true when its body runs. Inside a commit it need not be. Every firing a commit sets off is chosen before any of them runs (step 5), and each then runs on the test it was chosen with, which is not read again (step 6).

### The pair spec: accepted today, and the read finds two flags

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
    Letter from { body: (OpenDelinquencyFlag for account)?.note } -- the singular read: V12's subject
}
```

A balance report taking an account from 20 to -5 puts the account in both rules' conditions at one commit. Both are chosen, and each opens a flag. The next `Reminder` stops with `(OpenDelinquencyFlag for ...) is not singular (2 matches) — at-most-one proof gap`, quoted as the runtime prints it.

Nothing is wrong with the two rules. Two open flags may be what the author wants. What is wrong is the read that says there is one when nothing in the spec says so.

Two more specs reach the same failure by other routes, and both are accepted today:

- **Cleared spec**: the two creating rules never hold for one account together, but `Forgive` runs between them and moves the account from one condition into the other. Test: "V12 - two rules whose conditions never hold together are accepted, and a sibling that runs between them makes two flags in one order and one in the other".
- **Recharge spec**: one creating rule. `Forgive` then `Recharge` take the account out of its condition and back in, so the rule is chosen twice in one transaction. Test: "V12 - one creating rule is accepted, and a sibling that takes the account out and back into its condition makes two flags in one order and one in the other".

## 3. What to decide

### D1. Does the singular read of a refinement need a declared prohibition? · Decided 2026-11-30

Does V12 accept `(OpenDelinquencyFlag for account)` only when the spec holds the prohibition, `never (Account where count(OpenDelinquencyFlag where account == this) > 1)`, and otherwise ask the author to pick with `latest` or `first`?

Under "yes", V12 stops reasoning about the rules. The two conditions of §2 no longer earn the read, for one creating rule or for several.

Without the prohibition, the author reads:

> rule 'Remind' reads '(OpenDelinquencyFlag for ...)' as one record, but nothing in the spec says an Account has at most one 'OpenDelinquencyFlag'. If it has at most one, say so: 'never (Account where count(OpenDelinquencyFlag where account == this) > 1)'. If it can have several, pick one in the read: 'latest(OpenDelinquencyFlag for account by ...)', naming properties that tell apart two flags created in one transaction

The two fixes, each added to the pair spec of §2:

```velle
-- the author intends one open flag: say so
never (Account where count(OpenDelinquencyFlag where account == this) > 1)
                                                              -- a constraint: the runtime checks it at the end of every
                                                              -- transaction and refuses one that would leave two open flags;
                                                              -- V12 finds it and accepts the read in 'Remind' as written

-- the author intends several: give the flag an order and pick one in the read
shape DelinquencyFlag {
    account: one Account                                      -- the field the read selects by
    note: text                                                -- "opened" or "owing"
    openedOn: timestamp on create                             -- filled at creation; two flags of one transaction share it
}
rule Remind when Reminder {
    Letter from { body: latest(OpenDelinquencyFlag for account by openedOn, note)?.note }
                                                              -- the latest open flag, 'note' breaking a tie;
                                                              -- V12 has nothing to check
}
```

What each fix does to the pair spec today:

- With the prohibition, the spec is accepted, the balance report from 20 to -5 is refused at the end of its transaction, "BalanceReport refused: Account#1 would be an Account where count(OpenDelinquencyFlag where account == this) > 1.", and no flag is kept. The read can never find two. Test: "with a never limiting an account to one open flag, the pair spec is accepted, checked at the end of the transaction, and the balance report is refused naming it". The exclusive spec with the prohibition opens one flag. Test: "with the same never, the exclusive spec is accepted and the balance report opens one flag".
- With `latest`, the second property is needed, because two flags of one transaction share a timestamp. Test: "the read written with latest is accepted beside the two rules, needs a second property since both flags share one commit's timestamp, and then finds one flag".

Which prohibitions V12 counts: one that keeps two open flags out of the store. A constraint does, as above. A guarantee does. A `never` over a transient request says nothing about the flags an account holds, and a rule that records the case as a finding leaves both flags in the store, so neither counts.

How V12 finds it: by its spelling. The `never` is over the shape of the record after `for`, and counts the refinement by the field the read finds its record by. `> 1`, `>= 2`, and `requires count(...) <= 1`, which `wiki/Normative/grammar.md` turns into the same `never`, read alike.

**If we do it**
- Pro: one rule an author can say. A read of one record needs a line that says there is one, or a pick.
- Pro: an accepted read can never find two records, by any route the rules take, since the runtime checks the constraint over the state the transaction leaves.
- Pro: V12 no longer reads how the creating rules are spelled, the direction of OQ257 D1. One reading of spelling is added, the prohibition's (C3).
- Con: every singular read of a refinement needs the line, safe specs included (C1).
- Con: the limit is checked at run time, not proven. Where the rules break it, requests are refused and nothing at compile time says why (C4, OQ276).
- Con: a creating rule behind `after commit` or on a schedule cannot back the read for now (C2).

**If we don't**
- Pro: no example changes, and a spec with one creating rule keeps its read with nothing added.
- Con: the pair, cleared, and recharge specs stay accepted with a read that fails at run time, unless the compiler follows which firings run between which, a much larger check that refuses whatever it cannot follow. That check is now OQ276, where it tells the author about rules that break a declared limit and does not decide whether a read is accepted.

#### Proposed changes

- `compiler/src/main/kotlin/velle/validation/SingularProofCheck.kt`: the singular read of a refinement is accepted when a `never` over the shape of the record after `for` counts the refinement by the field the read finds by, with `> 1`; otherwise refused with the message above. The checks of the creating rules' spelling and of a closed record never opening again are removed.
- `wiki/Normative/checks.md` V12 and `wiki/Normative/singular_references.md` "Refinements: the whole-spec singularity proof", "Worked example: episodes", and "What's illegal, and the fix": rewritten around the prohibition and the pick.
- `compiler/src/test/resources/diagnostics/V12-nothing-says-at-most-one.velle`: the pair spec; the diagnostics specs of the removed messages deleted; `wiki/Normative/diagnostics.md` regenerated.
- `examples/membership/membership.velle` gains `never (Member where count(OpenDelinquencyFlag where member == this) > 1)`; `working-docs/examples/survey/43-advisory-names-oq-tag-accepted.velle` gains `never (Member where count(OpenFlag where member == this) > 1)`; the examples' output regenerated.
- `compiler/src/test/kotlin/velle/SingularProofCreationGuardTest.kt`, `SingularProofMatchedFieldTest.kt`, `SingularProofMovedReferenceTest.kt`, `SingularProofTakenShapeTest.kt`, and `SiblingFiringsTest.kt`: reads without the prohibition or a pick are refused, with the prohibition accepted; the tests of the removed checks rewritten or deleted.

**Decided:** yes, 2026-11-30. Dave: "The singular read is a convenience to the author, and they only get that convenience if they explicitly allow for it using a prohibition." Earlier the same day he leaned to having V12 follow the rules instead ("I'm pretty sure I want option B"), then moved that check to a question of its own, OQ276, where it validates that the rules keep the prohibition. Asked on 2026-11-30 to confirm two readings of his answer, that a single creating rule needs the prohibition too and that V12 finds the prohibition by its spelling, he said "proceed for now".

## 4. Costs and gaps of this answer

- **C1. Every singular read of a refinement needs the line.** Two exist in the examples, each behind one creating rule: `CloseDelinquencyEpisode` in `examples/membership/membership.velle` reads `(OpenDelinquencyFlag for this)`, and `ResolveFlag` in `working-docs/examples/survey/43-advisory-names-oq-tag-accepted.velle` reads `(OpenFlag for ...)`. Both validate with the line added (test "membership and survey file 43 still validate with a never limiting each member to one open flag"). In membership:

  ```velle
  shape Member {                                                -- the member, a stored shape; its other fields in the
      balance: decimal initially 0                              --   file do not bear on the read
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
      when (Delinquent where not exists OpenDelinquencyFlag for this) { -- the one creating rule
      DelinquencyFlag from { member: this, flaggedOn: today }
  }
  rule CloseDelinquencyEpisode when leaving Delinquent {        -- fires when a member's balance recovers
      DelinquencyResolution from {
          flag: (OpenDelinquencyFlag for this)                  -- the singular read
          resolvedOn: today
      }
  }

  never (Member where count(OpenDelinquencyFlag where member == this) > 1)
                                                                -- the added line; V12 accepts the read because of it
  ```

- **C2. A creating rule behind `after commit` or on a schedule cannot back the read for now.** Such a firing has nobody to refuse, so V29 asks the solver whether the rule keeps the prohibition, and the solver cannot relate the count to the rule's own `not exists` test. V29 then refuses the prohibition itself, and the author must pick in the read. Today that one rule keeps the read without a prohibition. Test: "one creating rule behind after commit keeps the read without a never, and the never written beside it is refused by V29". No example has such a rule. OQ53 holds the solver's work on `count`.
- **C3. V12 finds the prohibition by its spelling.** Asking the solver whether some `never` implies "at most one" needs the same work on `count` as C2. Until then a prohibition that means the same and is written another way does not earn the read.
- **C4. Where the rules break the limit, the author finds out at run time.** In the pair spec with the prohibition, every balance report that takes an account below zero is refused, through no fault of the caller. In the cleared spec with it, an account created at -5 is refused in one firing order and kept with one flag in the other (test "with the same never, the cleared spec is accepted, and an account at -5 is refused in one firing order and kept with one flag in the other"). Whether the compiler says so at compile time is OQ276. The recharge spec with the prohibition behaves the same way (test "with the same never, the recharge spec is accepted, and an account at -5 is refused in one firing order and kept with one flag in the other").
- **C5. The search of the examples is not checked in.** `compiler/src/test/kotlin/velle/SingularReadsInExamplesTest.kt` lists every singular read of a refinement under `examples/`, one, in membership. It does not read the survey specs, since code does not cite `working-docs/`; survey file 43 holds the only such read there, found by searching the folder once during the build.
- **C6. The prohibition draws two A5 advisories in each example.** Found by the build, 2026-11-30. With the line added, `examples/membership/membership.velle` goes from 8 advisories to 10 and `working-docs/examples/survey/43-advisory-names-oq-tag-accepted.velle` from 3 to 5. The new ones say every commit touching `DelinquencyFlag` (or `Flag`) and every commit touching `DelinquencyResolution` (or `Resolution`) joins a single queue, and end "declare `tolerates contention` on the never #4 (OQ40)". In both specs the creating rule's own `not exists` test already drew the same advisory for the same shapes, so no commit waits that did not wait before. The build left them printed and did not add `tolerates contention` to the examples. Not pinned by a test of its own; `CliValidateTest` and the survey file's header hold the counts.

## 5. The build

In build order, from D1's "Proposed changes":

1. `SingularProofCheck.kt`: accept by the prohibition, refuse with the new message, remove the checks of the rules' spelling.
2. `examples/membership/membership.velle` and survey file 43 gain their line; the examples' output regenerated.
3. `checks.md` V12 and `singular_references.md` rewritten; the diagnostics spec added, the removed messages' specs deleted, `diagnostics.md` regenerated.
4. The tests: the five test files of "Proposed changes", the recharge spec with the prohibition (C4), and the list of singular reads in the examples (C5).

## 6. Work items

- [x] Change V12 in `SingularProofCheck.kt` to accept the singular read of a refinement by the prohibition and refuse it otherwise, removing the checks of the creating rules' spelling.
- [x] Add the prohibition to `examples/membership/membership.velle` and `working-docs/examples/survey/43-advisory-names-oq-tag-accepted.velle`. The examples' output is regenerated by `tools/work test` after the merge, not on the branch.
- [x] Rewrite `checks.md` V12 and the refinement sections of `singular_references.md`, add `V12-nothing-says-at-most-one.velle`, delete the removed messages' specs, and regenerate `diagnostics.md`.
- [x] Rewrite the V12 tests around the prohibition, add the recharge spec with the prohibition (C4), and check in the test that lists every singular read of a refinement in the examples (C5).
