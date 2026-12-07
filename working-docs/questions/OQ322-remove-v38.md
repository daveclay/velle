# OQ322 — What the compiler says when two rules a request sets off break a limit of one record

**Status:** opened 2026-12-06 from a review of older OQs in chat, and rewritten the same day after Dave read the first draft. Needs Dave's decision: D1 is decided, and D2 awaits him. Nothing is built.

**In plain terms:** A business can say "an account has at most one open flag," and write two rules that each open a flag. When both rules fire for the same account at once, the account would get two flags, and the running system turns the request away. The question is whether the compiler should catch that before the system runs, now that the compiler leaves most such cases to the running system.

**See:** `wiki/Normative/checks.md` V38, the check this OQ is about, and V10, V29, and V41, the checks OQ311 changed or relied on; Reference §21, "What the compiler checks", which describes V38 to authors; `wiki/Normative/singular_references.md`, which mentions V38 beside the read of one record; `compiler/src/main/kotlin/velle/validation/OneRecordLimitCheck.kt`, the code of V38; `compiler/src/test/kotlin/velle/RulesKeepOneRecordLimitTest.kt`, the tests of V38; `compiler/src/test/kotlin/velle/ProblemOfAFiringInWordsTest.kt`, which holds the scheduled-rule spec of section 2; OQ311 in the settled table of `working-docs/QUESTIONS.md`, which decided how a rule and a prohibition meet; OQ279 and OQ280 in `working-docs/QUESTIONS.md`, two open questions about V38 that this OQ's answers decide.

---

## Labels used in this file

| Label | What the label names |
|---|---|
| D1 | This file's first decision: whether the compiler refuses two creating rules when one of them can never take effect. |
| D2 | This file's second decision: whether the compiler refuses two creating rules whose conditions only partly overlap. |
| OQ311 D1 | OQ311's decision that a valid spec is one whose statements are consistent with each other. |
| OQ311 D2 | OQ311's decision that a rule a request sets off is asked nothing, and the running system turns away a request that would break a prohibition. Section 2 shows the spec. |
| OQ311 D3 | OQ311's decision that the compiler refuses a rule that fires on a schedule, or after a commit, when the rule's condition and a prohibition meet. Section 2 shows the spec. |
| V10 | The check that compares a rule that assigns a field with each prohibition that reads the field. |
| V12 | The check that accepts a read of one record, such as `(OpenDelinquencyFlag for account)`, only when the spec declares a limit of one record. |
| V29 | The check that compares a rule that fires on a schedule, or after a commit through `after commit`, with the prohibitions. |
| V38 | The check that refuses rules a request sets off when the rules can create two records under a limit of one record. |
| V41 | The check that refuses a rule that can never fire without the transaction closing in a forbidden state. |

## 1. What runs today

A **limit of one record** is a prohibition that counts the members of a refinement and forbids more than one, such as `never (Account where count(OpenDelinquencyFlag where account == this) > 1)`. The limit is a constraint. The running system reads the limit where every transaction closes, and turns away a transaction that would leave two. Check V12 relies on the limit to accept a read of one record.

Check V38 looks only at rules that a request sets off, and refuses a spec in two cases (`wiki/Normative/checks.md` V38).

- Two creating rules can be chosen for one record at one commit. Each rule tested `not exists OpenDelinquencyFlag for this` before the other ran, so each creates a flag.
- A rule that runs first can take a record into the condition of a second creating rule, which then creates a flag beside the first rule's flag.

In both cases the solver gives one record that the rules fire for. The compiler builds that record in a system of its own, fires the rules in both orders, and refuses the spec when the run leaves two records. OQ280 asks whether an error may rest on a record that the compiler built and that no request may ever reach. OQ279 asks about the cases where V38 cannot answer and says nothing.

V38 has not changed since OQ276 built V38 on 2026-11-30. OQ311's file did not mention V38, so the build of OQ311 left V38 in place. `RulesKeepOneRecordLimitTest`, "no example spec draws the check", shows that no spec under `examples/` draws V38 today.

## 2. What OQ311 decided, shown on two specs

OQ311 D1 decided that a valid spec is one whose statements are consistent with each other. Dave, 2026-12-06: "rules operate with the 'protection' of prohibitions, not that rules need to meet prohibitions." Two further decisions of OQ311 split the cases where a rule meets a prohibition by who set the rule off.

### OQ311 D2: a rule a request sets off is asked nothing

The spec is `working-docs/examples/survey/73-after-handling-over-stored-field-refused.velle`, which compiles since OQ311.

```velle
act Account {                         -- A stored account.
    owner: text
    balance: decimal
}

transient act Withdraw {              -- The request. The system handles a Withdraw and does not keep one.
    account: one Account
    amount: decimal
}

never (Withdraw where amount <= 0)    -- Read when a Withdraw arrives, before any rule runs.

never (Account where balance < 0)     -- "An account is never below zero." Read where the transaction closes.

rule ApplyWithdrawal when Withdraw {              -- Fires for each Withdraw that is let through.
    account.balance = account.balance - amount    -- Can take the balance below zero. The compiler asks nothing of this line.
}
```

A withdrawal of 50 from an account that holds 10 is turned away when the system runs. The compiler does not object, because the prohibition is there to turn that withdrawal away. Dave, 2026-12-06: "The prohibitions are generally there on behalf of the rule." The caller asked for something the business forbids, and the caller is told no.

### OQ311 D3: the compiler refuses a scheduled rule that a prohibition forbids

The spec is the one in `compiler/src/test/kotlin/velle/ProblemOfAFiringInWordsTest.kt`, `closingDormantAccounts`.

```velle
act Account {                                       -- A stored account.
    owner: text
    balance: integer
    dormant: boolean initially false
    closed: boolean initially false
}

shape DormantAccount = Account where dormant and not closed   -- An account marked dormant and still open.

never (Account where closed and balance > 0)        -- "A closed account holds no money."

transient act MarkDormant {                         -- The request that marks an account dormant.
    account: one Account
}

rule ApplyMarkDormant when MarkDormant {
    account.dormant = true
}

rule CloseDormant when DormantAccount on Nightly {  -- Fires on the scheduler's nightly tick. No request sets the rule off.
    closed = true                                   -- For a dormant account that still holds money, the prohibition forbids this.
}
```

The compiler refuses this spec, and the message says that the prohibition forbids the closing for "a DormantAccount where balance > 0". The nightly rule has no caller to tell. The firing would be turned away every night, forever, and nobody would hear. The compiler decides from the conditions alone, without running the rule: the rule's condition and the prohibition are both the spec's own statements, and they meet for one set of accounts. OQ311's file called that meeting "a business case that the product owner and the engineer have not discussed yet." Dave, 2026-12-06: "scheduled rules do feel different from rules on incoming acts."

### What separates the two

In the D2 spec, the caller asked for the forbidden thing, and the prohibition answers the caller. In the D3 spec, the scheduler set the rule off, and no caller asked for anything. The spec told the system to do something that the spec also forbids, and the compiler can see from the conditions where that happens.

## 3. Two kinds of collision between creating rules

Two creating rules under a limit of one record collide in one of two ways. The difference decides which of OQ311's decisions applies.

### When one rule can never take effect

The spec below is `compiler/src/test/resources/diagnostics/V38-two-rules-break-the-limit.velle`, with a comment added to each line.

```velle
act Account {                                   -- A stored account. Committing an Account is the request.
    balance: decimal
}

shape Owing = Account where balance < 10        -- An account below 10 is owing.

rule OpenOwingEpisode                           -- Fires for an owing account with no open flag.
    when (Owing where not exists OpenDelinquencyFlag for this) {
    DelinquencyFlag from { account: this, note: "owing" }
}

shape DelinquencyFlag {
    account: one Account
    note: text
}

shape DelinquencyResolution {                   -- A resolution closes a flag.
    flag: one DelinquencyFlag?
    resolvedOn: Date initially today
}

shape Delinquent = Account where balance < 0    -- An account below 0. Every such account is also owing.
shape OpenDelinquencyFlag = DelinquencyFlag where not exists DelinquencyResolution for this

rule OpenDelinquencyEpisode                     -- Fires for a delinquent account with no open flag.
    when (Delinquent where not exists OpenDelinquencyFlag for this) {
    DelinquencyFlag from { account: this, note: "opened" }
}

never (Account where count(OpenDelinquencyFlag where account == this) > 1)   -- At most one open flag for an account.
```

Every account below 0 is also below 10, and both rules test that the account has no open flag. So whenever `OpenDelinquencyEpisode` fires, `OpenOwingEpisode` fires for the same account at the same commit, the account would get two flags, and the request is turned away. `OpenDelinquencyEpisode` can never take effect. This follows from the two conditions as written. No test pins the claim yet, and the work items include one.

By OQ311 D1 this is a contradiction: a rule and the limit can never both take effect. V41 asks exactly that question, but of one rule and one prohibition, and V41's text in `checks.md` leaves the two-rule case to V38.

### When the conditions only partly overlap

No checked-in spec shows this case yet; the work items include one. The spec below has one rule for an account below 10 and one for an account above 5.

```velle
act Account {                                     -- A stored account.
    balance: decimal
}

act BalanceReport {                               -- The request: a new balance reported for an account.
    account: one Account
    reported: decimal
}

rule RecordBalance when BalanceReport {           -- Fires for each report and sets the balance.
    account.balance = reported
}

shape DelinquencyFlag {
    account: one Account
    note: text
}

shape DelinquencyResolution {
    flag: one DelinquencyFlag?
    resolvedOn: Date initially today
}

shape OpenDelinquencyFlag = DelinquencyFlag where not exists DelinquencyResolution for this

shape Low = Account where balance < 10            -- An account below 10.
shape Watched = Account where balance > 5         -- An account above 5.

rule FlagLow                                      -- Fires for a low account with no open flag.
    when (Low where not exists OpenDelinquencyFlag for this) {
    DelinquencyFlag from { account: this, note: "low" }
}

rule FlagWatched                                  -- Fires for a watched account with no open flag.
    when (Watched where not exists OpenDelinquencyFlag for this) {
    DelinquencyFlag from { account: this, note: "watched" }
}

never (Account where count(OpenDelinquencyFlag where account == this) > 1)   -- At most one open flag for an account.
```

A report of 2 sets off `FlagLow` alone, and a report of 20 sets off `FlagWatched` alone. Each rule takes effect for most balances, so by OQ311 D1 the spec has no contradiction. A report of 7 sets off both rules, and the running system turns the report away. The caller who reported 7 is told that an account may not have two open flags, which is nothing the caller asked for.

V38's second case, a rule that runs first and takes the account into a second creating rule's condition, is usually a partial overlap as well. One answer to D2 covers both.

## 4. What to decide

### D1. Two creating rules where one can never take effect are refused as a contradiction · Decided 2026-12-06

Does the compiler refuse a spec in which a creating rule can never fire without another creating rule also firing for the same record, so that the limit of one record turns away every request that sets the first rule off?

Recommendation: yes. This is the contradiction OQ311 D1 defines, and V41 already refuses the one-rule form of it. The check moves out of V38 and into V41, and the compiler decides the case from the two conditions, without building a record and running the rules.

**If we do it**

- Pro: the rule from OQ311 D1 holds across two rules as across one. A rule that can never take effect is always an error.
- Pro: the compiler decides the case from the conditions, as V41 decides its own cases, so the error never rests on a record the compiler built itself (OQ280).
- Con: V41 must learn to look at a pair of creating rules under a limit of one record, which V41 does not do today.

**If we don't**

- Pro: V41 stays as it is.
- Con: a spec with a rule that can never take effect compiles, and the author learns of the dead rule only when the running system turns every such request away. That breaks OQ311 D1.

#### Proposed changes

- V41 refuses a creating rule that can never fire without a second creating rule firing for the same record under a limit of one record, and the message names both rules and the limit (`wiki/Normative/checks.md` V41; `compiler/src/main/kotlin/velle/validation/` where V41 is written).
- V41's sentence that leaves this case to V38 is removed from `checks.md`.
- A diagnostic spec under `compiler/src/test/resources/diagnostics/` pins the new message, and `wiki/Normative/diagnostics.md` is regenerated.

**Decided:** yes, the compiler refuses the spec (Dave, 2026-12-06: "I personally do not care which, as long as the validation is implemented"). The number the check carries, V38 or V41, is not part of the decision. The build puts the check where the validation code reads most easily: either as a check of its own, or beside the other checks of the same kind (Dave, 2026-12-06: "The validation code may be more easily read if these are separate validations, or the kind of validation lives together"). The proposed changes above that name V41 follow the build's choice.

### D2. Two creating rules whose conditions only partly overlap

When two creating rules can both fire for some records but each takes effect alone for others, as `FlagLow` and `FlagWatched` do in section 3, which of OQ311's decisions does the compiler follow?

- **Option A, as in OQ311 D2.** The spec compiles. The running system turns away the report of 7 and names the limit.
- **Option B, as in OQ311 D3.** The compiler refuses the spec from the conditions alone. The message names both rules, the limit, and the accounts that are the problem in the author's words, such as "an Account where balance > 5 and balance < 10".

Recommendation: Option B. The limit is not protecting the rules from a caller here. Both rules test `not exists OpenDelinquencyFlag for this`, which shows that the author meant the rules themselves to keep the limit. The collision is a mistake inside the spec, as in OQ311 D3, and the caller who reported 7 gets a rejection about something the caller never asked for. The design principle "A rejection, from an act or from a tick, must reach a human with what was rejected and why" is met in name only when the why is the spec's own mistake.

**Option A, as in OQ311 D2**

- Pro: every rule a request sets off is treated the same way. The compiler asks nothing of such a rule.
- Pro: V38 is removed, with `Replay.ofEntering` and `canTakeARecordInto`, which only V38 uses. OQ279 and OQ280 close.
- Con: the author learns of the collision only when a caller is turned away, and the caller is told about flags the caller did not ask for.

**Option B, as in OQ311 D3**

- Pro: the author hears of the collision before the system runs, with the accounts that are the problem written as a condition the author can add to one rule.
- Pro: the compiler decides from the conditions alone, as V10 and V29 decide for a scheduled rule, and stops building a record and running the rules. OQ280 closes.
- Con: the compiler checks a rule that a request sets off against a limit of one record, and against no other prohibition. A product owner meets two answers for a request: a limit of one record is checked by the compiler, and "an account is never below zero" is not.
- Con: V38 is rewritten rather than removed. OQ279 is answered by the rewrite: where the solver cannot tell, the compiler gives an advisory, as advisory A12 does for a scheduled rule.

#### Proposed changes

Option A:

- `compiler/src/main/kotlin/velle/validation/OneRecordLimitCheck.kt` is deleted, with its call in `compiler/src/main/kotlin/velle/Validator.kt`, and `Replay.ofEntering` and `canTakeARecordInto` are deleted with it.
- `compiler/src/test/kotlin/velle/RulesKeepOneRecordLimitTest.kt` is rewritten to pin that the spec of section 3 with a partial overlap compiles, and that the running system turns away the report of 7 and names the limit.
- The three files `compiler/src/test/resources/diagnostics/V38-*.velle` are deleted or moved to V41 under D1.
- `wiki/Normative/checks.md` loses V38 and keeps the number unused. Reference §21 loses the paragraph "Rules that create two records where a prohibition allows one are rejected". `wiki/Normative/singular_references.md` and the two pages under `wiki/Implementation/` lose what they say of V38.
- OQ279 and OQ280 move to the settled table as closed by this OQ.

Option B:

- V38 is rewritten to decide from the conditions alone, without building a record and running the rules: the compiler asks the solver whether a record can be in both creating rules' conditions at one commit, and refuses the spec when one can, with the problem stated as a condition, as V10 states the problem of a scheduled rule (`wiki/Normative/checks.md` V38; `OneRecordLimitCheck.kt`).
- Where the solver cannot tell, the compiler gives an advisory instead of saying nothing.
- `Replay.ofEntering` is deleted.
- The tests in `RulesKeepOneRecordLimitTest.kt` and the diagnostic specs `V38-*.velle` change to the new messages.
- Reference §21 and `singular_references.md` describe the rewritten check.
- OQ279 and OQ280 move to the settled table as closed by this OQ.

**Decided:**

## 5. Work items

- [ ] Get Dave's answer to D2.
- [ ] Pin with a test that `OpenDelinquencyEpisode` in `compiler/src/test/resources/diagnostics/V38-two-rules-break-the-limit.velle` can never take effect.
- [ ] Check in the partial-overlap spec of section 3 as a survey file, and pin what the compiler says of the spec today.
