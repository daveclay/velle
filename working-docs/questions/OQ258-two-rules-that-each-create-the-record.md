# OQ258 — What V12 does when two rules can each create the record that a read finds as one

**Status:** opened 2026-11-29 from building OQ255; file written 2026-11-30. Needs Dave's decision: D1 awaits him.

**In plain terms:** A spec can say "an account has at most one open delinquency flag" and read that flag as one record. Today two different rules can each open a flag for the same account at the same moment, because each checks "no open flag yet" before either flag exists. The account ends up with two open flags and the read fails while the system is running. The compiler has to either refuse such specs or change how rules see each other's work.

**See:** `wiki/Normative/checks.md` V12, what the check proves today. `wiki/Normative/singular_references.md` "Refinements: the whole-spec singularity proof", the same proof for an author. `wiki/Normative/evaluation.md` "Processing one commit", steps 5 and 6, why a rule's test is read once. `compiler/src/main/kotlin/velle/validation/SingularProofCheck.kt`, the check. `compiler/src/main/kotlin/velle/validation/RuleDisjointness.kt`, the question to the solver that option B reuses. `compiler/src/test/kotlin/velle/SingularProofCreationGuardTest.kt` and `compiler/src/test/kotlin/velle/SiblingFiringsTest.kt`, the tests that pin what runs. OQ257 (its D1 says no proof should depend on how a condition is spelled; this OQ is where V12 still does).

---

## Roster

Every label this file uses.

- **D1**: the one decision, §2.
- **Option A, option B, option C**: the three answers to D1, §2.
- **V1, V2, V9, V10, V12, V15, V26, V29**: checks in `wiki/Normative/checks.md`. V1 refuses two rules that assign one field and can fire for one record at one commit. V2 proves that a rule's body takes its record out of the rule's condition. V9 compares two conditions by asking the solver. V10, V26, and V29 prove the `never` prohibitions rule by rule. V12 proves that a read written `(Refinement for x)` finds at most one record. V15 refuses two sibling firings whose order would change the outcome.
- **Step 5, step 6**: the numbered steps of `process(C)` in `wiki/Normative/evaluation.md` "Processing one commit". Step 5 chooses every firing a commit sets off. Step 6 runs them.
- **The pair spec, the exclusive spec, the cleared spec**: the three specs in §1, each a test in `SingularProofCreationGuardTest.kt`.

Terms used, each in `wiki/Normative/GLOSSARY.md`: a **commit** is one change entering the state (an act, one rule firing's effects, or a tick); a **transaction** is an act's commit with every commit its rules produce, kept or undone whole; **sibling firings** are two firings set off by the same commit; the **SMT solver** is the program the compiler asks whether some conditions can all hold at once, and which gives an example when they can.

## 1. What runs today

### What V12 proves

`(OpenDelinquencyFlag for account)` reads the account's open flag as one record. V12 accepts that read only when it can prove at most one open flag exists per account. Today the proof looks at each rule that creates a `DelinquencyFlag` on its own (`checkCreationsGuarded` in `SingularProofCheck.kt`), and accepts the rule when:

- its condition holds `not exists OpenDelinquencyFlag for this` or `not exists (OpenDelinquencyFlag where account == this)`, a test that counts the open flags of the rule's own record (`fieldsCountedForSubject`);
- that test counts by `account`, the field the read finds its flag by, and the new flag is given `account: this` (`uncountedCreationReason`);
- the rule creates one flag each time it fires, outside any `for each` block (`severalPerFiringReason`).

Separately, V12 proves that an account that once had an open flag cannot "lose" it and gain a second through some other route: no rule deletes a `DelinquencyResolution`, no rule sets a field the `not exists` test reads, the test does not read the date (`antiMonotoneFailure`, `deletedWitnessReason`, `changedWitnessReason`), and no rule moves a flag to another account (`movedMemberWrite`).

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

The order of steps 3 and 4 does not matter: either order makes two flags. So V15, which refuses only pairs whose order changes the outcome, has nothing to refuse.

### Why the test in step 4 is not read again

`wiki/Normative/evaluation.md`, "Processing one commit": step 5 says "firings := for every rule whose trigger set includes C", chosen from the commit's before and after; step 6 says "for each in-transaction firing, in any order [S3]: apply its body as a new commit C'". Nothing between them reads a condition again. The test "two firings of one rule chosen from one commit both run, though the first makes the second's condition false" in `compiler/src/test/kotlin/velle/SiblingFiringsTest.kt` pins it for two firings of one rule.

This holds only for rules that run inside the act's transaction, written with no preposition or `on commit`. A rule written `after commit`, and a rule fired by a schedule's tick, runs as a transaction of its own and reads its condition again under that transaction's locks before its body runs (`drainAfterQueue` in `compiler/src/main/kotlin/velle/Envelope.kt`, `fireFor` in `compiler/src/main/kotlin/velle/TickRunner.kt`; `evaluation.md` "Ticks"). Such a rule sees the first rule's flag and does nothing. The gap is only between two rules that both run inside the transaction.

### A second route: two rules that never hold together, and a sibling that runs between them

The test "V12 - two rules whose conditions never hold together are accepted, and a sibling that runs between them makes two flags in one order and one in the other" in `SingularProofCreationGuardTest.kt`, added with this file, pins the cleared spec:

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

The solver proves that `OpenDelinquencyEpisode` and `OpenClearedEpisode` never fire for one record at one commit (the test asserts `neverFireTogether`). Yet an account committed at -5 gets two flags when the runtime runs `Forgive` first: `Forgive` and `OpenDelinquencyEpisode` are both chosen at the account's commit; `Forgive` sets the balance to 0, which at its own commit takes the account into `Cleared` with no flag, so `OpenClearedEpisode` opens one; then `OpenDelinquencyEpisode` runs without reading its test again and opens a second. In the other order `OpenDelinquencyEpisode`'s flag keeps the account out of `OpenClearedEpisode`'s condition, and there is one flag.

Here the order of the firings changes the outcome, two flags or one. `evaluation.md` says "Ordering within step 6 is never observable in a valid spec: the validator rejected any pair of sibling firings that could conflict (V1, V15)", and V15 accepts this spec. That is a gap in V15, not in V12: whenever a rule's firing runs late because a sibling's work ran first, putting it first is also an order the runtime may choose, and in that order its flag stops the other rule. So this route always shows up as two orders with different outcomes, which is what V15 exists to refuse. It needs an OQ of its own (§4). D1 is about the pair spec, where the order does not matter.

### What the examples hold

No spec under `examples/` or `working-docs/examples/survey/` has two rules that create the base shape of a refinement read as one record. I looked with the compiler's own model, not by searching the text: for every `.velle` file in both folders, every expression V12 visits (`forEachSpecExpr`) that reads a refinement as one record, and for its base shape every rule whose body creates it (`creationsWithLoops`). Three survey files do not parse and were skipped (`08-timestamp-field-name-refused.velle`, `43-tolerates-names-oq-tag-refused.velle`, `65-taker-without-body-refused.velle`; each is refused before V12 runs). There are two such reads, and each base shape has one creating rule:

- `examples/membership/membership.velle`: rule `CloseDelinquencyEpisode` reads `(OpenDelinquencyFlag for this)`; `DelinquencyFlag` is created only by `OpenDelinquencyEpisode`.
- `working-docs/examples/survey/43-advisory-names-oq-tag-accepted.velle`: rule `ResolveFlag` reads `(OpenFlag for ...)`; `Flag` is created only by `FlagMember`.

So none of options A, B, or C changes what the compiler says about any example, or how any example runs.

## 2. What to decide

### D1. What V12 does with two rules that can each create the record the read finds

When two rules can each create the flag that `(OpenDelinquencyFlag for account)` reads as one, should the compiler refuse the read whenever there are two such rules (A), refuse it only when it cannot prove the two never fire for one account at one commit (B), or accept it and have the second rule check its test again after the first has run (C)?

**Recommendation: B.** It refuses exactly the specs that can make two flags at one commit, it asks the solver the question V1 already asks, and it leaves how a commit runs unchanged. C does not avoid a refusal: on the pair spec it makes the outcome depend on the order of the two rules, which V15 would then have to refuse.

#### Option A: refuse the read whenever two rules create the base shape

V12 accepts the read only when one rule creates `DelinquencyFlag`. On the pair spec the compiler says:

> rule 'Remind' reads '(OpenDelinquencyFlag for ...)' as one record, but rules 'OpenDelinquencyEpisode' and 'OpenOwingEpisode' both create a 'DelinquencyFlag', and the compiler proves at most one only when one rule creates it; create the 'DelinquencyFlag' in one rule, or select one with 'latest(OpenDelinquencyFlag where ... by ...)' or 'first(...)' instead

It says the same about the exclusive spec, where `Owing` is changed so the two rules can never fire together:

```velle
shape Delinquent = Account where balance < 0                  -- below zero
shape Owing = Account where balance >= 0 and balance < 10     -- zero up to ten; no account is in both
```

The solver proves these two rules never fire for one record at one commit (the test "V12 - two rules that each open a flag for this account under their own test are accepted, and the read finds two flags" asserts it for this spec). A refuses it anyway.

- Pro: the simplest rule to state and to read in a message: one creating rule per refinement read as one.
- Pro: no question to the solver, and nothing about the order of firings matters, so it also refuses the cleared spec, where V15 has its gap.
- Con: refuses specs whose meaning is defined and that can never make two flags, such as the exclusive spec. That leans against the principle "The compiler errors when a statement's meaning is undefined".
- Con: the author must merge rules that a product owner would describe as two separate business rules ("open a flag when an account goes negative" and "open one when it is owing but not negative") into one rule with an `if` in its body.
- Con: it is a reading of how many rules create the shape, not a question of what the rules do, the opposite direction from OQ257 D1.

#### Option B: refuse the read only where the compiler cannot prove the two rules never fire for one record at one commit

For each pair of rules that create `DelinquencyFlag` and both run inside the act's transaction, V12 asks the solver the question V1 asks: can one account be in both rules' conditions at one commit? That question is `firingTogether` in `RuleDisjointness.kt`. It asks, for two rules that fire on entering their conditions, whether one record can be in both conditions after the commit; for two that fire on leaving, whether it can be in both before; for one of each, whether it can be in the first and out of the second after. Over two different base shapes it does not ask the solver and answers "apart" only when no commit can change both conditions.

What it asks is wider than "both rules fire": a rule fires on entering, so it also needs the record to have been outside the condition before the commit, and `firingTogether` does not ask that. The answer can be "not proven" for two rules that cannot both be entered at one commit. That errs toward refusing, never toward accepting.

`firingTogether` ignores how a rule fires (`after commit`, a schedule, or inside the transaction). For V1 that is right. For V12 it is not the same question: two rules can make two flags only when both run inside one transaction, with no preposition or `on commit` (`onCommitRules` in `RuleDisjointness.kt`). A rule written `after commit` or fired by a schedule reads its condition again under its own transaction's locks and sees the other rule's flag (§1). So B asks `firingTogether` only of pairs where both rules run inside the transaction, and does not ask it of a pair where either runs after the commit or on a tick.

On the pair spec the compiler says (the example after "for example" is the solver's, as in V1's message; "an Account with balance -1" is a placeholder):

> rule 'Remind' reads '(OpenDelinquencyFlag for ...)' as one record, but rules 'OpenDelinquencyEpisode' and 'OpenOwingEpisode' each create a 'DelinquencyFlag' for the account they fire for, and both can fire for one record, for example an Account with balance -1; each checks that no 'OpenDelinquencyFlag' exists before either has created one, so two could exist at once; give the two rules conditions that exclude each other, or create the 'DelinquencyFlag' in one rule, or select one with 'latest(OpenDelinquencyFlag where ... by ...)' or 'first(...)' instead

The test "V12 - two rules that each open a flag for this account under their own test are accepted, and the read finds two flags" asserts that the solver does not prove the pair spec's rules apart, and does prove the exclusive spec's rules apart. Under B the exclusive spec is accepted. The author fixes a refusal in one of two ways, against the same spec:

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

- Pro: refuses exactly the pair spec and its kind, where one commit can make two flags in every order, and accepts the exclusive spec.
- Pro: the refusal is a question to the solver about what the rules do, not about how they are spelled, as V1 and V9 already are (OQ257 D1).
- Pro: leaves `evaluation.md` and the runtime unchanged.
- Pro: the author keeps two business rules as two rules where the business keeps them apart.
- Con: a rule written `after commit` or on a schedule beside a rule that runs inside the transaction is accepted on the strength of the runtime reading the condition again under locks. That is a fact of the runtime (`Envelope.kt`, `TickRunner.kt`) the proof now depends on.
- Con: does not reach the cleared spec, where the two rules never hold together at one commit. That stays V15's gap (§1, §4) until it is closed.
- Con: a refusal can come from "the compiler cannot prove it", for conditions the solver reads as unknowns, and the author must then rewrite conditions the business already considers exclusive.

**What becomes of V12's readings of spelling under B.** Two remain: the reading of the rule's own `not exists` test (`fieldsCountedForSubject`, which replaced `creationGuarded` in OQ255), and the reading of the refinement's own test that a record cannot rejoin it (`antiMonotoneFailure` with `changedWitnessReason` and `deletedWitnessReason`). Both stay. B adds a solver question between rules; it does not replace the question about one rule. Two reasons:

1. The solver cannot answer the one-rule question today. The test "asked of the solver, each of two rules that open a flag for one account is not proven to keep it to one flag" in `SiblingFiringsTest.kt` asks the `never` proof's solver question of each rule of the pair spec against `never (Account where count(OpenDelinquencyFlag where account == this) > 1)`, at both moments, and both come back not proven: the solver treats the count of open flags and the rule's `exists` test as two unknown values it cannot relate.
2. Even a solver that could relate them would be asked the wrong question inside a commit. Asking "if this account has no open flag when the rule's body runs, does the body leave it at most one?" assumes the condition still holds when the body runs. That is true for a firing with nobody asking, an `after commit` or scheduled firing that reads its condition again under its locks (`FiringMoment.NO_CALLER` in `compiler/src/main/kotlin/velle/translation/NeverQuestions.kt`). Inside a commit it is not: in the test "two firings of one rule chosen from one commit both run, though the first makes the second's condition false" (`SiblingFiringsTest.kt`), two `Payment` records for one account each enter `OpenAFlag`'s condition at one commit, each firing was chosen while the account had no flag, and the second runs after the first created one; the account gets two flags. The spelling V12 requires, the flag created for the rule's own record with `account: this` and once per firing, rules that out: one record enters a condition at most once per commit, so one rule fires at most once for one account at one commit. B covers what is left, two different rules.

So under B, OQ257 D1's "no proof depends on spelling" is still not complete for V12: the one-rule legs remain readings of the spelling for as long as the solver cannot relate a count to an `exists` test and rules inside a commit run on a condition read once.

#### Option C: the second rule reads its test again after the first has run

The runtime reads a rule's condition again just before its body runs inside a transaction, as it already does for `after commit` and scheduled firings, and skips the firing when its record is no longer in the condition (for a leaving rule, when it is back in). Nothing is refused. On the pair spec, in declaration order `OpenDelinquencyEpisode` creates the "opened" flag and `OpenOwingEpisode` is skipped; reversed, the account gets only the "owing" flag. One flag either way, and the read always works.

It changes these sentences of `wiki/Normative/evaluation.md`:

- "Processing one commit", step 6, "for each in-transaction firing, in any order [S3]: apply its body as a new commit C'": gains "if its record is still in its condition, read over the state as it stands".
- The paragraph after it, "Ordering within step 6 is never observable in a valid spec: the validator rejected any pair of sibling firings that could conflict (V1, V15)": no longer true for the pair spec, whose flag is noted "opened" in one order and "owing" in the other.
- "Transient acts", "the act's partitions are decided exactly once, at C0": a rule over a transient act must be exempt, or a withdrawal whose own effects move the balance would be refused by the same request, which that paragraph forbids.

What else would see earlier firings' writes: every rule that runs inside the transaction would see its siblings' writes in its condition, not only creations. A sibling that sets a field another rule's condition reads would cancel that rule's firing. V15's read-and-write leg says "condition reads are exempt (subjects are pinned per commit ...)" (`checks.md` V15); under C they are not exempt, and V15 must start refusing pairs where one sibling's write takes the other's record out of its condition with a different outcome, which includes the pair spec itself unless both bodies are the same. That is B's refusal again, made by V15 and worded as a conflict of order.

Which checks rely on a condition being read once, checked in the code:

- V15 (above): its exemption of condition reads rests on firings being chosen once (`checks.md` V15).
- The `never` proofs of V10, V26, and V29 do not assume the condition holds inside a commit: `FiringMoment.ANY` in `NeverQuestions.kt` says "the rule's condition is not taken to hold". Under C they could take it to hold at every firing and would prove more. That is a gain.
- V1 and V9 ask about conditions at one commit and are unchanged. V2 asks whether a body takes its record out of its condition and is unchanged.
- The tests that pin today's behaviour flip: "two firings of one rule chosen from one commit both run, though the first makes the second's condition false" (`SiblingFiringsTest.kt`) and both OQ258 tests in `SingularProofCreationGuardTest.kt`.

- Pro: no refusal for the pair spec in its own words; the read always finds one flag.
- Pro: closes the cleared spec's route too, since the late firing reads its test again.
- Pro: firings inside a commit would behave as `after commit` and scheduled firings already do, and the `never` proofs could take a rule's condition as holding everywhere.
- Con: the order of firings becomes visible (which note the flag carries), against `evaluation.md`'s statement that it never is, and against the checks that audit it (`CommutationSweepTest.kt`, `SiblingConfluenceAuditTest.kt`). V15 must then refuse what B would refuse, with a message about order instead of about two flags.
- Con: changes what every rule's condition sees within a commit, a change to the language's meaning reaching every spec, made to settle one check.
- Con: needs an exemption for transient acts, a second rule about when conditions are read.

#### Not offered: the author declares the limit as a `never`

An author can write `never (Account where count(OpenDelinquencyFlag where account == this) > 1)` today. V12 does not count a `never` as a proof, and with it the pair spec's balance report would be refused at the end of the transaction, refusing a valid business request because of how the rules were written. That is not a fourth answer to D1.

#### Proposed changes

Option A:
- `compiler/src/main/kotlin/velle/validation/SingularProofCheck.kt`: `checkSingularOverBase` refuses the read when more than one rule creates the base shape, with the message drafted above.
- `wiki/Normative/checks.md` V12: "Every rule that creates the base shape must test ..." becomes "One rule creates the base shape, and it must test ...".
- `wiki/Normative/singular_references.md` "Refinements: the whole-spec singularity proof", item 1: the same change, and "What's illegal, and the fix" gains the two-rule case.
- `compiler/src/test/resources/diagnostics/V12-two-rules-create-the-record.velle`: the pair spec, and `wiki/Normative/diagnostics.md` regenerated.
- `compiler/src/test/kotlin/velle/SingularProofCreationGuardTest.kt`: both OQ258 tests become refusals.

Option B:
- `compiler/src/main/kotlin/velle/validation/SingularProofCheck.kt`: for each pair of rules among `onCommitRules()` that create the base shape under a counted test, ask `firingTogether`; refuse the read unless it answers `Never`, with the message drafted above, its reason from `firingTogetherInWords`.
- `wiki/Normative/checks.md` V12: a sentence saying two rules that create the base shape inside one transaction are refused unless the solver proves they never fire for one record at one commit, and that a rule after the commit or on a schedule reads its condition again.
- `wiki/Normative/singular_references.md`: item 1 gains the same sentence, and "What's illegal, and the fix" gains the pair spec with both fixes.
- `compiler/src/test/resources/diagnostics/V12-two-rules-fire-together.velle`: the pair spec, and `wiki/Normative/diagnostics.md` regenerated.
- `compiler/src/test/kotlin/velle/SingularProofCreationGuardTest.kt`: the pair spec is refused, the exclusive spec accepted, the pair spec with `OpenOwingEpisode` written `after commit` accepted and run to one flag; the cleared-spec test stays, pointing at the V15 OQ.

Option C:
- `wiki/Normative/evaluation.md` "Processing one commit": step 6 reads each firing's condition again before its body; the ordering paragraph gains the case; "Transient acts" says rules over a transient act are exempt.
- `compiler/src/main/kotlin/velle/CommitProcessor.kt` `apply`: the loop over `ordered(pending)` skips a firing whose record is no longer in its condition, except over a transient act.
- `wiki/Normative/checks.md` V15 and `compiler/src/main/kotlin/velle/validation/OneWriterCheck.kt`, `TransitionInterferenceCheck.kt`: condition reads are no longer exempt; a sibling whose write takes another's record out of its condition with a different outcome is refused.
- `compiler/src/main/kotlin/velle/translation/NeverQuestions.kt`: `FiringMoment.ANY` takes the rule's condition as holding.
- `compiler/src/test/kotlin/velle/SiblingFiringsTest.kt` and `SingularProofCreationGuardTest.kt`: the tests pinning two flags become one.

## 3. The build, once decided

Depends on D1. Once Dave answers, this section gathers the chosen option's "Proposed changes" in build order: code, wiki pages, the diagnostics spec and regenerated `diagnostics.md`, tests.

## 4. Work items

- [ ] Open an OQ for V15 accepting the cleared spec (`SingularProofCreationGuardTest.kt`, the test "V12 - two rules whose conditions never hold together are accepted, and a sibling that runs between them makes two flags in one order and one in the other"), where the order of two sibling firings decides between one flag and two.
- [ ] Build D1 once decided, from §3.
