# OQ258 — What V12 does when two rules can each create the record that a read finds as one

**Status:** opened 2026-11-29 from building OQ255; file written 2026-11-30. Needs Dave's decision: D1 and D2 await him. §3 holds the context of OQ275, which is a question of its own.

**In plain terms:** A spec can read "the account's open delinquency flag" as one record. Today two different rules can each open a flag for the same account in one request, and the compiler still accepts the read as if there could only be one. The account ends up with two open flags and the read fails while the system is running. Two flags may be what the author wants; what is wrong is the read that assumes one when nothing guarantees it.

**See:** `wiki/Normative/checks.md` V12, what the check proves today. `wiki/Normative/singular_references.md` "Refinements: the whole-spec singularity proof", the same proof for an author. `wiki/Normative/evaluation.md` "Processing one commit", steps 5 and 6, why a rule's test is read once. `compiler/src/main/kotlin/velle/validation/SingularProofCheck.kt`, the check. `compiler/src/main/kotlin/velle/validation/RuleDisjointness.kt`, the question to the solver that option B reuses. `compiler/src/test/kotlin/velle/SingularProofCreationGuardTest.kt` and `compiler/src/test/kotlin/velle/SiblingFiringsTest.kt`, the tests that pin what runs. OQ257 (its D1 says no proof should depend on how a condition is spelled; this OQ is where V12 still does). OQ275 (whether an order-dependent result with no single-record read is refused; §3).

---

## Roster

Every label this file uses.

- **D1, D2**: the two decisions, §2.
- **Options A, B, C**: the three answers to D1.
- **Options 1, 2, 3**: the three answers to D2.
- **The pair spec, the exclusive spec, the cleared spec, the flush spec**: the specs of §1 and D2, each the spec of a test in `SingularProofCreationGuardTest.kt`. Their creating rules: `OpenDelinquencyEpisode` and `OpenOwingEpisode` (pair and exclusive); `OpenDelinquencyEpisode` and `OpenClearedEpisode`, beside `Forgive` (cleared); `OpenDelinquencyEpisode` and `OpenFlushEpisode`, beside `Forgive` (flush).
- **The warnings spec**: the spec of §3, with rules `Forgive`, `Warn`, and `NoteClearing`, in `SiblingFiringsTest.kt`.
- **V1, V2, V9, V10, V12, V15, V16, V26, V29**: checks in `wiki/Normative/checks.md`. V1 refuses two rules that assign one field and can fire for one record at one commit. V2 proves that a rule's body takes its record out of the rule's condition. V9 compares two conditions by asking the solver. V10, V26, and V29 prove the `never` prohibitions rule by rule. V12 proves that a read written `(Refinement for x)` finds at most one record. V15 refuses two sibling firings whose order would change the outcome. V16 proves that rules stop firing; its code holds the graph of which rule's commits can set off which rule.
- **Step 5, step 6**: the numbered steps of `process(C)` in `wiki/Normative/evaluation.md` "Processing one commit". Step 5 chooses every firing a commit sets off. Step 6 runs them.
- **OQ275**: the open question of §3.

Terms used, each in `wiki/Normative/GLOSSARY.md`: a **commit** is one change entering the state (an act, one rule firing's effects, or a tick); a **transaction** is an act's commit with every commit its rules produce, kept or undone whole; **sibling firings** are two firings set off by the same commit; the **SMT solver** is the program the compiler asks whether some conditions can all hold at once, and which gives an example when they can.

## 1. What runs today

### What V12 proves

`(OpenDelinquencyFlag for account)` reads the account's open flag as one record. V12 accepts that read only when it can prove at most one open flag exists per account. Today the proof looks at each rule that creates a `DelinquencyFlag` on its own (`checkCreationsGuarded` in `SingularProofCheck.kt`), and accepts the rule when:

- its condition holds `not exists OpenDelinquencyFlag for this` or `not exists (OpenDelinquencyFlag where account == this)`, a test that counts the open flags of the rule's own record (`fieldsCountedForSubject`);
- that test counts by `account`, the field the read finds its flag by, and the new flag is given `account: this` (`uncountedCreationReason`);
- the rule creates one flag each time it fires, outside any `for each` block (`severalPerFiringReason`).

Separately, V12 proves that an account that once had an open flag cannot lose it and gain a second through some other route: no rule deletes a `DelinquencyResolution`, no rule sets a field the `not exists` test reads, the test does not read the date (`antiMonotoneFailure`, `deletedWitnessReason`, `changedWitnessReason`), and no rule moves a flag to another account (`movedMemberWrite`).

Nothing compares one creating rule with another. That is the gap.

### The pair spec: two rules, one commit, two flags

This is the spec of the test "V12 - two rules that each open a flag for this account under their own test are accepted, and the read finds two flags" in `compiler/src/test/kotlin/velle/SingularProofCreationGuardTest.kt`.

```velle
act Account { balance: decimal }                              -- a record committed from outside; one stored decimal
act BalanceReport { account: one Account, reported: decimal } -- a request that reports an account's new balance
shape DelinquencyFlag { account: one Account, note: text }    -- a flag on an account; 'account' is the field the read finds it by
shape DelinquencyResolution { flag: one DelinquencyFlag?, resolvedOn: Date initially today } -- closes a flag
shape Delinquent = Account where balance < 0                  -- the accounts below zero, worked out from current state
shape Owing = Account where balance < 10                      -- the accounts below ten; every Delinquent account is also Owing
shape OpenDelinquencyFlag = DelinquencyFlag where not exists DelinquencyResolution for this -- a flag no resolution closes

rule RecordBalance when BalanceReport {                       -- fires once for each BalanceReport committed
    account.balance = reported                                -- writes the reported balance on the account
}

rule OpenDelinquencyEpisode when (Delinquent where not exists OpenDelinquencyFlag for this) {
                                                              -- fires when an account enters "below zero with no open flag"
    DelinquencyFlag from { account: this, note: "opened" }    -- opens a flag for that account; V12 accepts this rule on its own
}

rule OpenOwingEpisode when (Owing where not exists OpenDelinquencyFlag for this) {
                                                              -- fires when an account enters "below ten with no open flag"
    DelinquencyFlag from { account: this, note: "owing" }     -- opens a flag for that account; V12 accepts this rule on its own too
}

shape Letter { body: text? }                                  -- a letter the system writes
act Reminder { account: one Account }                         -- a request to remind an account
rule Remind when Reminder {
    Letter from { body: (OpenDelinquencyFlag for account)?.note } -- reads the account's open flag as one record: V12's subject
}
```

The compiler accepts this spec with no message. Walking one balance report, with the account at a balance of 20:

1. `BalanceReport { account, reported: -5 }` is committed. `RecordBalance` fires and its body is a commit that sets the balance to -5.
2. At that commit the runtime compares the state before and after (step 5). The account was in neither condition and is now in both: below zero with no open flag, and below ten with no open flag. Both `OpenDelinquencyEpisode` and `OpenOwingEpisode` are chosen to fire for the account, before either runs (`pinFirings` in `compiler/src/main/kotlin/velle/CommitProcessor.kt`).
3. `OpenDelinquencyEpisode` runs and creates a flag noted "opened".
4. `OpenOwingEpisode` runs. Its condition is not read again, so it does not see the flag step 3 created. It creates a second flag, noted "owing".
5. The transaction ends and is kept. The account has two open flags.
6. A `Reminder` for the account is committed. `(OpenDelinquencyFlag for account)` finds two records and the runtime stops with the error `(OpenDelinquencyFlag for ...) is not singular (2 matches) — at-most-one proof gap`, quoted as the runtime prints it.

The order of steps 3 and 4 does not matter: either order makes two flags.

Two flags may be what the author meant; the rules are not at fault. The read in `Remind` is: it claims one flag where nothing keeps the account to one.

### Why the test in step 4 is not read again

`wiki/Normative/evaluation.md`, "Processing one commit": step 5 says "firings := for every rule whose trigger set includes C", chosen from the commit's before and after; step 6 says "for each in-transaction firing, in any order [S3]: apply its body as a new commit C'". Nothing between them reads a condition again. The test "two firings of one rule chosen from one commit both run, though the first makes the second's condition false" in `compiler/src/test/kotlin/velle/SiblingFiringsTest.kt` pins it for two firings of one rule.

This holds only for rules that run inside the act's transaction, written with no preposition or `on commit`. A rule written `after commit`, and a rule fired by a schedule's tick, runs as a transaction of its own and reads its condition again under that transaction's locks before its body runs (`drainAfterQueue` in `compiler/src/main/kotlin/velle/Envelope.kt`, `fireFor` in `compiler/src/main/kotlin/velle/TickRunner.kt`; `evaluation.md` "Ticks"). Such a rule sees the first rule's flag and does nothing. The gap is only between two rules that both run inside the transaction.

### The cleared spec: two rules that never hold together, and a sibling that runs between them

The test "V12 - two rules whose conditions never hold together are accepted, and a sibling that runs between them makes two flags in one order and one in the other" in `SingularProofCreationGuardTest.kt` pins this spec:

```velle
act Account { balance: decimal }                              -- a record committed from outside
shape DelinquencyFlag { account: one Account, note: text }    -- a flag on an account
shape DelinquencyResolution { flag: one DelinquencyFlag?, resolvedOn: Date initially today } -- closes a flag
shape Delinquent = Account where balance < 0                  -- below zero
shape Cleared = Account where balance >= 0                    -- zero or above; no account is in both Delinquent and Cleared
shape OpenDelinquencyFlag = DelinquencyFlag where not exists DelinquencyResolution for this

rule Forgive when Delinquent {                                -- fires when an account goes below zero
    balance = 0                                               -- writes the balance back to zero
}
rule OpenDelinquencyEpisode when (Delinquent where not exists OpenDelinquencyFlag for this) {
    DelinquencyFlag from { account: this, note: "opened" }    -- opens a flag for a delinquent account
}
rule OpenClearedEpisode when (Cleared where not exists OpenDelinquencyFlag for this) {
    DelinquencyFlag from { account: this, note: "cleared" }   -- opens a flag for a cleared account
}

shape Letter { body: text? }
act Reminder { account: one Account }
rule Remind when Reminder { Letter from { body: (OpenDelinquencyFlag for account)?.note } } -- the read V12 must prove
```

The solver proves that `OpenDelinquencyEpisode` and `OpenClearedEpisode` never fire for one record at one commit (the test asserts `neverFireTogether`). Yet an account committed at -5 gets two flags when the runtime runs `Forgive` first:

1. `Forgive` and `OpenDelinquencyEpisode` are both chosen at the account's commit (the test asserts `canCoFire` for the two).
2. `Forgive` sets the balance to 0. At its own commit the account enters `Cleared` with no flag, so `OpenClearedEpisode` opens one.
3. `OpenDelinquencyEpisode` then runs without reading its test again and opens a second.

In the other order, `OpenDelinquencyEpisode`'s flag keeps the account out of `OpenClearedEpisode`'s condition, and there is one flag. Either way the read in `Remind` assumes one flag where nothing guarantees it, which is D2.

### What the examples hold

No spec under `examples/` or `working-docs/examples/survey/` has two rules that create the base shape of a refinement read as one record. I looked with the compiler's own model, not by searching the text: for every `.velle` file in both folders, every expression V12 visits (`forEachSpecExpr`) that reads a refinement as one record, and for its base shape every rule whose body creates it (`creationsWithLoops`). Three survey files do not parse and were skipped (`08-timestamp-field-name-refused.velle`, `43-tolerates-names-oq-tag-refused.velle`, `65-taker-without-body-refused.velle`; each is refused before V12 runs). There are two such reads, and each base shape has one creating rule:

- `examples/membership/membership.velle`: rule `CloseDelinquencyEpisode` reads `(OpenDelinquencyFlag for this)`; `DelinquencyFlag` is created only by `OpenDelinquencyEpisode`.
- `working-docs/examples/survey/43-advisory-names-oq-tag-accepted.velle`: rule `ResolveFlag` reads `(OpenFlag for ...)`; `Flag` is created only by `FlagMember`.

So no option of D1 or D2 changes what the compiler says about any example, or how any example runs. The scan was a test run once and deleted, so it is not checked in.

## 2. What to decide

What each option of D1 does with each spec. Every refusal is of the read in rule `Remind`, by V12; no option refuses a rule for creating a flag.

| Spec, by its two creating rules | Today | A | B | C (at run time) |
|---|---|---|---|---|
| pair spec: `OpenDelinquencyEpisode` (`balance < 0`) and `OpenOwingEpisode` (`balance < 10`) | read accepted; two flags, and the read fails at run time | read in `Remind` refused, by V12 | read in `Remind` refused, by V12 | read accepted; one flag, noted "opened" or "owing" by firing order |
| exclusive spec: `OpenDelinquencyEpisode` (`balance < 0`) and `OpenOwingEpisode` (`balance >= 0 and balance < 10`) | read accepted; never two flags | read in `Remind` refused, by V12 | read accepted | read accepted; one flag |
| cleared spec: `OpenDelinquencyEpisode` (`balance < 0`) and `OpenClearedEpisode` (`balance >= 0`), beside `Forgive` | read accepted; two flags or one by firing order | read in `Remind` refused, by V12 | read accepted; two flags or one by firing order (D2) | read accepted; one flag, noted "opened" or "cleared" by firing order |

### D1. What V12 does with two rules that can each create the record the read finds

When two rules can each create the flag that `(OpenDelinquencyFlag for account)` reads as one, should the compiler refuse the read whenever there are two such rules (A), refuse it only when it cannot prove the two never fire for one account at one commit (B), or accept it and have the second rule check its test again after the first has run (C)?

**Recommendation: B.** It refuses the read exactly where one commit can make two flags in every order, it asks the solver the question V1 already asks, and it leaves how a commit runs unchanged. C does not avoid a refusal: on the pair spec it makes the outcome depend on the order of the two rules, and it drops a flag the author may have meant to create.

Whichever option, the first fix the message offers is to the read, since two flags may be intended: select one by an order. The test "the read written with latest is accepted beside the two rules, needs a second property since both flags share one commit's timestamp, and then finds one flag" in `SingularProofCreationGuardTest.kt` pins that the read must name a second property:

```velle
shape DelinquencyFlag {
    account: one Account                                      -- the field the read selects by
    note: text                                                -- "opened" or "owing"
    openedOn: timestamp on create                             -- filled when the flag is created; both flags of one transaction get the same value
}
rule Remind when Reminder {
    Letter from { body: latest(OpenDelinquencyFlag for account by openedOn, note)?.note }
                                                              -- selects the latest open flag; 'note' breaks the tie between two
                                                              -- flags created in one transaction; V12 has nothing to prove
}
```

With `by openedOn` alone, the reminder is refused at run time: "rule 'Remind' did not fire: latest(... by openedOn) does not discriminate: 2 instances share the ordering datum". Reference §10 says the same: "Two records committed in one transaction carry identical commit timestamps, so telling them apart needs a property the business supplies".

#### Option A: refuse the read whenever two rules create the base shape

V12 accepts the read only when one rule creates `DelinquencyFlag`. On the pair spec the compiler says:

> rule 'Remind' reads '(OpenDelinquencyFlag for ...)' as one record, but more than one rule creates a 'DelinquencyFlag' ('OpenDelinquencyEpisode' and 'OpenOwingEpisode'), and the compiler proves at most one only when one rule creates it; select one with 'latest(OpenDelinquencyFlag where ... by ...)' or 'first(...)' instead, or, if an account is to have one, create the 'DelinquencyFlag' in one rule

It says the same about the exclusive spec, where `Owing` is changed so the two rules can never fire together:

```velle
shape Delinquent = Account where balance < 0                  -- below zero
shape Owing = Account where balance >= 0 and balance < 10     -- zero up to ten; no account is in both
```

The solver proves these two rules never fire for one record at one commit (the pair spec's test asserts it). A refuses the read anyway.

- Pro: the simplest rule to state and to read in a message: a refinement read as one is created by one rule.
- Pro: no question to the solver, and nothing about the order of firings matters, so it also refuses the read in the cleared spec, and D2 is not needed.
- Con: refuses reads that are safe, such as the exclusive spec's, whose meaning is defined. That leans against the principle "The compiler errors when a statement's meaning is undefined".
- Con: an author who wants one flag per account and two business rules ("open a flag when an account goes negative" and "open one when it is owing but not negative") must merge them into one rule with an `if` in its body.
- Con: it is a reading of how many rules create the shape, not a question of what the rules do, the opposite direction from OQ257 D1.

#### Option B: refuse the read only where the compiler cannot prove the two rules never fire for one record at one commit

For each pair of rules that create `DelinquencyFlag` and both run inside the act's transaction, V12 asks the solver the question V1 asks: can one account be in both rules' conditions at one commit? That question is `firingTogether` in `RuleDisjointness.kt`. It asks, for two rules that fire on entering their conditions, whether one record can be in both conditions after the commit; for two that fire on leaving, whether it can be in both before; for one of each, whether it can be in the first and out of the second after. Over two different base shapes it does not ask the solver and answers "apart" only when no commit can change both conditions.

What it asks is wider than "both rules fire": a rule fires on entering, so it also needs the record to have been outside the condition before the commit, and `firingTogether` does not ask that. The answer can be "not proven" for two rules that cannot both be entered at one commit. That errs toward refusing the read, never toward accepting it.

`firingTogether` ignores how a rule fires (`after commit`, a schedule, or inside the transaction). For V1 that is right. For V12 it is not the same question: two rules can make two flags at one commit only when both run inside one transaction, with no preposition or `on commit` (`onCommitRules` in `RuleDisjointness.kt`). A rule written `after commit` or fired by a schedule reads its condition again under its own transaction's locks and sees the other rule's flag (§1). So B asks `firingTogether` only of pairs where both rules run inside the transaction.

On the pair spec the compiler says (the example after "for example" is the solver's, as in V1's message; "an Account with balance -1" is a placeholder):

> rule 'Remind' reads '(OpenDelinquencyFlag for ...)' as one record, but nothing keeps an account to one 'OpenDelinquencyFlag': rules 'OpenDelinquencyEpisode' and 'OpenOwingEpisode' can each create one for the same record at one commit, for example an Account with balance -1, each before the other's exists; select one with 'latest(OpenDelinquencyFlag where ... by ...)' or 'first(...)' instead, or, if an account is to have one, give the two rules conditions that exclude each other or create the 'DelinquencyFlag' in one rule

The pair spec's test asserts that the solver does not prove the pair spec's rules apart, and does prove the exclusive spec's rules apart. Under B the exclusive spec's read is accepted. The author fixes a refusal on the read, as shown above, or, if one flag is meant, on the rules:

```velle
-- either: make the conditions exclude each other
shape Delinquent = Account where balance < 0                  -- below zero
shape Owing = Account where balance >= 0 and balance < 10     -- zero up to ten; the solver proves no account is in both

-- or: one rule creates the flag, with the note chosen in its body
shape Owing = Account where balance < 10                      -- below ten, negative included
rule OpenOwingEpisode when (Owing where not exists OpenDelinquencyFlag for this) {
                                                              -- the only rule that creates a DelinquencyFlag
    DelinquencyFlag from { account: this, note: if balance < 0 then "opened" else "owing" }
                                                              -- the 'if' picks the note; one flag per firing
}
```

- Pro: refuses the read exactly where one commit can make two flags in every order, and accepts the exclusive spec's read.
- Pro: the refusal is a question to the solver about what the rules do, not about how they are spelled, as V1 and V9 already are (OQ257 D1).
- Pro: leaves `evaluation.md` and the runtime unchanged, and the rules make every flag the author wrote.
- Con: a rule written `after commit` or on a schedule beside a rule that runs inside the transaction is accepted on the strength of the runtime reading the condition again under locks. That is a fact of the runtime (`Envelope.kt`, `TickRunner.kt`) the proof now depends on.
- Con: by itself it accepts the read in the cleared spec, where a sibling's write lets the second rule fire at a later commit of the same transaction. D2 is how V12 closes that.
- Con: a refusal can come from "the compiler cannot prove it", for conditions the solver reads as unknowns.

**What becomes of V12's readings of spelling under B.** Two remain: the reading of the rule's own `not exists` test (`fieldsCountedForSubject`, which replaced `creationGuarded` in OQ255), and the reading of the refinement's own test that a record cannot rejoin it (`antiMonotoneFailure` with `changedWitnessReason` and `deletedWitnessReason`). Both stay. B adds a solver question between rules; it does not replace the question about one rule. Two reasons:

1. The solver cannot answer the one-rule question today. The test "asked of the solver, each of two rules that open a flag for one account is not proven to keep it to one flag" in `SiblingFiringsTest.kt` asks the `never` proof's solver question of each rule of the pair spec against `never (Account where count(OpenDelinquencyFlag where account == this) > 1)`, at both moments, and both come back not proven: the solver treats the count of open flags and the rule's `exists` test as two unknown values it cannot relate.
2. Even a solver that could relate them would be asked the wrong question inside a commit. Asking "if this account has no open flag when the rule's body runs, does the body leave it at most one?" assumes the condition still holds when the body runs. That is true for a firing with nobody asking, an `after commit` or scheduled firing that reads its condition again under its locks (`FiringMoment.NO_CALLER` in `compiler/src/main/kotlin/velle/translation/NeverQuestions.kt`). Inside a commit it is not: in the test "two firings of one rule chosen from one commit both run, though the first makes the second's condition false" (`SiblingFiringsTest.kt`), two `Payment` records for one account each enter `OpenAFlag`'s condition at one commit, each firing was chosen while the account had no flag, and the second runs after the first created one; the account gets two flags. The spelling V12 requires, the flag created for the rule's own record with `account: this` and once per firing, rules that out: one record enters a condition at most once per commit, so one rule fires at most once for one account at one commit. B covers two different rules at one commit, and D2 covers a sibling's write between them.

So under B, OQ257 D1's "no proof depends on spelling" is still not complete for V12: the one-rule legs remain readings of the spelling for as long as the solver cannot relate a count to an `exists` test and rules inside a commit run on a condition read once.

#### Option C: the second rule reads its test again after the first has run

The runtime reads a rule's condition again just before its body runs inside a transaction, as it already does for `after commit` and scheduled firings, and skips the firing when its record is no longer in the condition (for a leaving rule, when it is back in). Nothing is refused. On the pair spec, in declaration order `OpenDelinquencyEpisode` creates the "opened" flag and `OpenOwingEpisode` is skipped; reversed, the account gets only the "owing" flag. One flag either way, and the read always works. On the cleared spec the late `OpenDelinquencyEpisode` firing finds the balance at 0 and is skipped, so there is one flag, noted by order.

It changes these sentences of `wiki/Normative/evaluation.md`:

- "Processing one commit", step 6, "for each in-transaction firing, in any order [S3]: apply its body as a new commit C'": gains "if its record is still in its condition, read over the state as it stands".
- The paragraph after it, "Ordering within step 6 is never observable in a valid spec: the validator rejected any pair of sibling firings that could conflict (V1, V15)": no longer true for the pair spec, whose flag is noted "opened" in one order and "owing" in the other.
- "Transient acts", "the act's partitions are decided exactly once, at C0": a rule over a transient act must be exempt, or a withdrawal whose own effects move the balance would be refused by the same request, which that paragraph forbids.

What else would see earlier firings' writes: every rule that runs inside the transaction would see its siblings' writes in its condition, not only creations. A sibling that sets a field another rule's condition reads would cancel that rule's firing. V15's read-and-write leg says "condition reads are exempt (subjects are pinned per commit ...)" (`checks.md` V15); under C they are not exempt, and V15 must start refusing pairs where one sibling's write takes the other's record out of its condition with a different outcome, which includes the pair spec itself unless both bodies are the same.

Which checks rely on a condition being read once, checked in the code:

- V15 (above): its exemption of condition reads rests on firings being chosen once (`checks.md` V15).
- The `never` proofs of V10, V26, and V29 do not assume the condition holds inside a commit: `FiringMoment.ANY` in `NeverQuestions.kt` says "the rule's condition is not taken to hold". Under C they could take it to hold at every firing and would prove more. That is a gain.
- V1 and V9 ask about conditions at one commit and are unchanged. V2 asks whether a body takes its record out of its condition and is unchanged.
- The tests that pin today's behaviour flip: "two firings of one rule chosen from one commit both run, though the first makes the second's condition false" (`SiblingFiringsTest.kt`) and the pair and cleared spec tests in `SingularProofCreationGuardTest.kt`.

- Pro: no refusal of the read; it always finds one flag, in the cleared spec too, so D2 is not needed.
- Pro: firings inside a commit would behave as `after commit` and scheduled firings already do, and the `never` proofs could take a rule's condition as holding everywhere.
- Con: the second rule's flag is silently not created. An author who meant two flags gets one, and which one depends on the order of firings, against `evaluation.md`'s statement that the order is never visible.
- Con: changes what every rule's condition sees within a commit, a change to the language's meaning reaching every spec, made to settle one check.
- Con: needs an exemption for transient acts, a second rule about when conditions are read.

#### Not offered: the author declares the limit as a `never`

An author can write `never (Account where count(OpenDelinquencyFlag where account == this) > 1)` today. V12 does not count a `never` as a proof, and with it the pair spec's balance report would be refused at the end of the transaction, refusing a valid business request because of how the rules were written. That is not a fourth answer to D1.

#### Proposed changes

Option A:
- `compiler/src/main/kotlin/velle/validation/SingularProofCheck.kt`: `checkSingularOverBase` refuses the read when more than one rule creates the base shape, with the message drafted above.
- `wiki/Normative/checks.md` V12: "Every rule that creates the base shape must test ..." becomes "One rule creates the base shape, and it must test ...".
- `wiki/Normative/singular_references.md` "Refinements: the whole-spec singularity proof", item 1: the same change, and "What's illegal, and the fix" gains the two-rule case with the `latest(... by openedOn, note)` read.
- `compiler/src/test/resources/diagnostics/V12-two-rules-create-the-record.velle`: the pair spec, and `wiki/Normative/diagnostics.md` regenerated.
- `compiler/src/test/kotlin/velle/SingularProofCreationGuardTest.kt`: the pair, cleared, and flush spec tests become refusals of the read.

Option B:
- `compiler/src/main/kotlin/velle/validation/SingularProofCheck.kt`: for each pair of rules among `onCommitRules()` that create the base shape under a counted test, ask `firingTogether`; refuse the read unless it answers `Never`, with the message drafted above, its reason from `firingTogetherInWords`.
- `wiki/Normative/checks.md` V12: a sentence saying the read is refused when two rules that create the base shape inside one transaction are not proven never to fire for one record at one commit, and that a rule after the commit or on a schedule reads its condition again.
- `wiki/Normative/singular_references.md`: item 1 gains the same sentence, and "What's illegal, and the fix" gains the pair spec with the read fix first and the two rule fixes after.
- `compiler/src/test/resources/diagnostics/V12-two-rules-fire-together.velle`: the pair spec, and `wiki/Normative/diagnostics.md` regenerated.
- `compiler/src/test/kotlin/velle/SingularProofCreationGuardTest.kt`: the pair spec's read is refused, the exclusive spec's accepted, the pair spec with `OpenOwingEpisode` written `after commit, Hourly` accepted and run to one flag.

Option C:
- `wiki/Normative/evaluation.md` "Processing one commit": step 6 reads each firing's condition again before its body; the ordering paragraph gains the case; "Transient acts" says rules over a transient act are exempt.
- `compiler/src/main/kotlin/velle/CommitProcessor.kt` `apply`: the loop over `ordered(pending)` skips a firing whose record is no longer in its condition, except over a transient act.
- `wiki/Normative/checks.md` V15 and `compiler/src/main/kotlin/velle/validation/OneWriterCheck.kt`, `TransitionInterferenceCheck.kt`: condition reads are no longer exempt; a sibling whose write takes another's record out of its condition with a different outcome is refused.
- `compiler/src/main/kotlin/velle/translation/NeverQuestions.kt`: `FiringMoment.ANY` takes the rule's condition as holding.
- `compiler/src/test/kotlin/velle/SiblingFiringsTest.kt` and `SingularProofCreationGuardTest.kt`: the tests pinning two flags become one.

### D2. How V12 knows that nothing keeps the cleared spec's account to one flag

Dave, 2026-11-30, on the cleared spec: "the example with OpenDelinquencyEpisode and OpenClearedEpisode makes sense to me as an 'invalid' spec that an author could accidentally write. I would like the validator to flag this." And, the same day: "to clarify: the two rules aren't invalid between themselves. Creating two DeliquencyFlags could be what the author intends. The invalid part is `(OpenDelinquencyFlag for account)?.note` where it expects a single one for `account`, but nothing has enforced that."

So the read in `Remind` is to be refused, by V12, and the rules are not. Under option B of D1 the two creating rules are proven apart at one commit, and V12 accepts the read. The question: how should V12's proof account for a sibling, here `Forgive`, whose write in the same transaction lets the second creating rule fire while the first still runs on its earlier test?

D2 matters only if D1 is B. Option A of D1 refuses the cleared spec's read already, and option C makes one flag.

**Recommendation: option 1.** It refuses the cleared spec's read with what V12 and V16 already know, keeps the exclusive spec's read, and its one needless refusal, the flush spec, has no counterpart in any example. D2 does not change the recommendation for D1: B with option 1 still accepts the exclusive spec's read, which A refuses.

What each option accepts. The cost of each is the reads it refuses that are in fact safe.

| Spec | Option 1 | Option 2 | Option 3 (D1's A) |
|---|---|---|---|
| pair spec | read in `Remind` refused, by V12 (D1's B) | refused, by V12 (D1's B) | refused, by V12 |
| exclusive spec | read accepted | read accepted | refused, by V12 |
| cleared spec | read in `Remind` refused, by V12 | refused, by V12 | refused, by V12 |
| flush spec (safe) | read in `Remind` refused, by V12 | read accepted | refused, by V12 |

The flush spec is the cleared spec with `OpenClearedEpisode` replaced by a rule over balances of 100 or more. `Forgive` writes the balance that both conditions read, but it writes 0, which never reaches 100. The test "beside Forgive, two creating rules whose second condition Forgive's write cannot reach make one flag in either order" in `SingularProofCreationGuardTest.kt` pins that it makes one flag in both orders:

```velle
act Account { balance: decimal }                              -- a record committed from outside
shape DelinquencyFlag { account: one Account, note: text }    -- a flag on an account
shape DelinquencyResolution { flag: one DelinquencyFlag?, resolvedOn: Date initially today } -- closes a flag
shape Delinquent = Account where balance < 0                  -- below zero
shape Flush = Account where balance >= 100                    -- 100 or more
shape OpenDelinquencyFlag = DelinquencyFlag where not exists DelinquencyResolution for this
rule Forgive when Delinquent { balance = 0 }                  -- sets the balance to 0, a value Flush never holds
rule OpenDelinquencyEpisode when (Delinquent where not exists OpenDelinquencyFlag for this) {
    DelinquencyFlag from { account: this, note: "opened" }    -- one creating rule
}
rule OpenFlushEpisode when (Flush where not exists OpenDelinquencyFlag for this) {
    DelinquencyFlag from { account: this, note: "flush" }     -- the other; Forgive's write never takes an account into its condition
}
shape Letter { body: text? }
act Reminder { account: one Account }
rule Remind when Reminder { Letter from { body: (OpenDelinquencyFlag for account)?.note } } -- the read
```

The author fixes the cleared spec's refused read, under any option, on the read first: `latest(OpenDelinquencyFlag for account by openedOn, note)?.note` as in D1. If an account is to have one flag, on the rules: move `Forgive` behind the commit, so it runs after the flag is opened. The test "the cleared spec with Forgive moved after the commit is accepted and makes one flag in either order" in `SiblingFiringsTest.kt` pins it:

```velle
rule Forgive when Delinquent after commit, Hourly {           -- runs as its own transaction after the account's commit,
                                                              -- and again on the Hourly schedule if that firing is lost
    balance = 0                                               -- by now OpenDelinquencyEpisode's flag exists, so the
                                                              -- account enters Cleared with a flag and OpenClearedEpisode
                                                              -- does not fire
}
```

#### Option 1: a pair proven apart counts only when no rule that can run between them changes what either condition reads

When D1's B proves two creating rules apart, V12 also looks for a rule that can run after one creating rule is chosen and before it runs: a rule that can be chosen at the same commit (`canCoFire` in `compiler/src/main/kotlin/velle/validation/CoFiring.kt`), or a rule that such a rule's commits set off in turn (the graph `rulesFiredByCommitsOf` in `compiler/src/main/kotlin/velle/validation/QuiescenceCheck.kt` builds for V16). If such a rule writes a field the other creating rule's condition reads, or creates or deletes a record it tests, the read is refused. Both directions are checked, since either creating rule can be the late one.

On the cleared spec: `Forgive` can be chosen at the same commit as `OpenDelinquencyEpisode` (the cleared spec's test asserts `canCoFire`), and writes `balance`, which `Cleared` reads. On the exclusive spec: `RecordBalance` writes `balance`, but it fires at the report's commit, before either creating rule is chosen; the pair spec's test asserts `canCoFire` is false for it beside each creating rule, so the read is accepted.

The author reads, on the cleared spec:

> rule 'Remind' reads '(OpenDelinquencyFlag for ...)' as one record, but nothing keeps an account to one 'OpenDelinquencyFlag': rules 'OpenDelinquencyEpisode' and 'OpenClearedEpisode' each create one, and rule 'Forgive', which can fire at the same commit as 'OpenDelinquencyEpisode', sets 'Account.balance', which the condition of 'OpenClearedEpisode' reads, so 'OpenClearedEpisode' can create one before 'OpenDelinquencyEpisode' runs on its earlier check; select one with 'latest(OpenDelinquencyFlag where ... by ...)' or 'first(...)' instead, or, if an account is to have one, move 'Forgive' to 'after commit' or create the 'DelinquencyFlag' in one rule

- Pro: refuses the cleared spec's read with two facts the compiler already computes, which rules can run at one commit and what each rule writes, and accepts the exclusive spec's read.
- Pro: it never accepts a read that can find two flags this way: any write the late rule's condition can see is counted.
- Con: refuses reads that are safe, as in the flush spec, because a write of `balance` counts whatever value it writes. That leans against "The compiler errors when a statement's meaning is undefined".
- Con: it is again a reading of which fields rules write, not a question of what they do (OQ257 D1).

#### Option 2: as option 1, with the solver asked whether the write can take a record into the other rule's condition

For each rule option 1 finds, V12 asks the solver about that rule's body: with a record in the first creating rule's condition and not in the second's before the body, can it be in the second's after? That is the shape of the question V2 asks through the body translation (`staysInItsCondition` in `compiler/src/main/kotlin/velle/translation/RuleBodyQuestions.kt`, with `BodyTranslation`), which states one firing's body over the rule's own record (`body.subject`). On the flush spec, `Forgive`'s body leaves the balance at 0, never 100 or more, so the read is accepted. On the cleared spec the solver finds an account at -5 that `Forgive` takes into `Cleared`, and the message gains "for example an Account with balance -5" (a placeholder for the solver's example). A write through a reference to another record, or a chain of firings, is outside what the body translation states today, and falls back to option 1's refusal.

- Pro: accepts the flush spec's read; the refusal is a question of what the rules do, in the direction of OQ257 D1.
- Pro: the message carries an example of a record that gets two flags.
- Con: a new question for the body translation, whose own limits (a write through a reference, a chain) still fall back to option 1.
- Con: no spec in `examples/` or the survey has two creating rules, so nothing shows the flush spec's case arises in practice.

#### Option 3: D1's option A

Counting creating rules refuses all three reads, the cleared spec's included, without asking which rules run between them. Its message is the one under D1's option A. Its pros and cons are A's; in D2's terms it refuses the exclusive and flush spec's reads, which are safe.

#### Proposed changes

Option 1:
- `compiler/src/main/kotlin/velle/validation/SingularProofCheck.kt`: for a pair proven apart, find the rules that can run between them (`canCoFire`, and the rules their commits set off, from the graph in `QuiescenceCheck.kt` made reachable to V12), and refuse the read when one changes what either condition reads, with the message drafted above.
- `wiki/Normative/checks.md` V12 and `wiki/Normative/singular_references.md`: a sentence saying a rule that can run in the same transaction and changes what either creating rule's condition reads leaves the read refused, with the cleared spec and both fixes in "What's illegal, and the fix".
- `compiler/src/test/resources/diagnostics/V12-a-rule-between-two-creations.velle`: the cleared spec, and `wiki/Normative/diagnostics.md` regenerated.
- `compiler/src/test/kotlin/velle/SingularProofCreationGuardTest.kt`: the cleared and flush spec tests become refusals of the read.

Option 2: option 1's changes, and:
- `compiler/src/main/kotlin/velle/translation/RuleBodyQuestions.kt`: a question whether a body can take its record from one condition into another, asked for each rule option 1 finds.
- `compiler/src/test/kotlin/velle/SingularProofCreationGuardTest.kt`: the flush spec's read stays accepted.

Option 3: D1's option A's changes.

## 3. OQ275: an order-dependent result with no single-record read

This is OQ275's question, not decided here and not part of D2: whether the compiler refuses a spec where the order of two sibling firings decides the result, when no read assumes one record. Dave said two flags may be intended; he has not said whether a count that depends on firing order is acceptable.

The route is not tied to flags or to single reads. The test "with no read of one record, a sibling's write that starts another rule before a chosen firing runs gives a different result in each order, and V15 accepts it" in `SiblingFiringsTest.kt` pins the warnings spec:

```velle
act Account { balance: decimal, warnings: integer initially 0 } -- an account with a warning count starting at 0
shape Delinquent = Account where balance < 0                  -- below zero
shape Cleared = Account where balance >= 0                    -- zero or above
rule Forgive when Delinquent { balance = 0 }                  -- sets a delinquent balance to 0
rule Warn when (Delinquent where warnings == 0) {             -- the first warning for a delinquent account
    warnings = warnings + 1
}
rule NoteClearing when (Cleared where warnings == 0) {        -- a cleared account with no warnings
    warnings = warnings + 10
}
```

An account committed at -5 ends with 11 warnings in declaration order and 1 in the other order, and the compiler accepts the spec. `evaluation.md` says "Ordering within step 6 is never observable in a valid spec".

What V15 sees: its transition leg (`TransitionInterferenceCheck.kt`) looks at each named refinement a rule watches. `NoteClearing`'s condition `(Cleared where warnings == 0)` is not a named refinement, so the leg never looks at it. The test "V15 refuses the same two specs once the watching rule's condition is a named refinement" in `SiblingFiringsTest.kt` pins that V15 refuses both the warnings spec and the cleared spec once the condition is written as `shape QuietCleared = Account where balance >= 0 and warnings == 0` (and `ClearedUnflagged` for the cleared spec). Looking at every rule's whole condition the same way also refuses `examples/loyalty/loyalty.velle`, `ThankVip` beside `PromoteBuyer`, where `ThankVip`'s own note is what takes a purchase out of its condition (the test "V15 refuses loyalty's ThankVip beside PromoteBuyer once ThankVip's condition is a named refinement, though ThankVip's own note is what takes the purchase out"). With a throwaway change that did not count the watching rule's own effects on its own condition, no spec under `examples/` or `working-docs/examples/survey/` was newly refused; without it, loyalty's `ThankVip` and `examples/membership/membership.velle`'s `OpenAccountReview` were. That measurement is not checked in.

## 4. The build, once decided

Depends on D1 and D2. Once Dave answers, this section gathers the chosen options' "Proposed changes" in build order: code, wiki pages, the diagnostics specs and regenerated `diagnostics.md`, tests.

## 5. Work items

- [ ] Build D1 and D2 once decided, from §4.
