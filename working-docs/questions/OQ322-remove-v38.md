# OQ322 — What the compiler says when two rules a request sets off break a limit of one record

**Status:** opened 2026-12-06 from a review of older OQs in chat, and rewritten the same day after Dave read the first draft. Needs Dave's decision: D1 is decided, and D2 awaits him. Nothing is built.

**In plain terms:** A business can say "an account has at most one open flag," and write two rules that each open a flag. When both rules fire for the same account at once, the account would get two flags, and the running system turns the request away. The question is whether the compiler should catch that before the system runs, now that the compiler leaves most such cases to the running system.

**See:** `wiki/Normative/checks.md` V38, the check this OQ is about, V10, V29, and V41, the checks OQ311 changed or relied on, V15, which asks whether two rules can be chosen at one commit, and A12, the advisory for a scheduled rule the compiler cannot decide; `compiler/CLAUDE.md`, "Errors and advisories", the rule that says when a new check gives an error and when an advisory; Reference §21, "What the compiler checks", which describes V38 to authors; `wiki/Normative/singular_references.md`, which mentions V38 beside the read of one record; `compiler/src/main/kotlin/velle/validation/OneRecordLimitCheck.kt`, the code of V38; `compiler/src/test/kotlin/velle/RulesKeepOneRecordLimitTest.kt`, the tests of V38; `compiler/src/test/kotlin/velle/ProblemOfAFiringInWordsTest.kt`, which holds the scheduled-rule spec of section 2; OQ311 in the settled table of `working-docs/QUESTIONS.md`, which decided how a rule and a prohibition meet; OQ279 and OQ280 in `working-docs/QUESTIONS.md`, two open questions about V38 that this OQ's answers decide.

---

## Labels used in this file

| Label | What the label names |
|---|---|
| D1 | This file's first decision: whether the compiler refuses two creating rules when one of them can never take effect. |
| D2 | This file's second decision: whether the compiler says nothing, refuses the spec, or advises, when two creating rules' conditions only partly overlap. |
| Option A, Option B, Option C | The three answers D2 offers: the running system turns the request away, the compiler refuses the spec, or the compiler gives an advisory. |
| A12 | The advisory the compiler gives when the compiler cannot tell whether a scheduled rule meets a prohibition. |
| V15 | The check that refuses two rules chosen at one commit when their order matters. The check's question "can these two rules be chosen at one commit?" is the one D2's case 2 needs. |
| Case 1, Case 2, Case 3 | The three specs under D2, "Where Option B could go wrong": a rule that takes the account into a second creating rule's condition, two rules whose conditions overlap but which no commit sets off together, and an overlap at a balance that no request can set. |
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

## 3. Two creating rules where one can never take effect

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

## 4. Two creating rules whose conditions only partly overlap

The spec below is `working-docs/examples/survey/75-two-creating-rules-partial-overlap-refused.velle`, with a comment added to each line. The spec has one rule for an account below 10 and one for an account above 5. Today's V38 refuses the spec and names "an Account with balance 6".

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

shape DelinquencyFlag {                           -- A flag on an account. Only a rule creates one.
    account: one Account
    note: text
}

shape DelinquencyResolution {                     -- A resolution closes a flag. Nothing in this spec creates one.
    flag: one DelinquencyFlag?
    resolvedOn: Date initially today
}

shape OpenDelinquencyFlag = DelinquencyFlag where not exists DelinquencyResolution for this   -- A flag with no resolution.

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

A report of 2 sets off `FlagLow` alone, and a report of 20 sets off `FlagWatched` alone. Each rule takes effect for most balances, so by OQ311 D1 the spec has no contradiction. A first report of 7 for an account with no open flag sets off both rules, and the running system turns the report away. The caller who reported 7 is told that an account may not have two open flags, which is nothing the caller asked for.

### D2. Two creating rules whose conditions only partly overlap

When two creating rules can both fire for some records but each takes effect alone for others, as `FlagLow` and `FlagWatched` do in the spec above, does the compiler say nothing, refuse the spec, or compile the spec with an advisory?

- **Option A, as in OQ311 D2.** The spec compiles. The running system turns away the report of 7 and names the limit.
- **Option B, as in OQ311 D3.** The compiler refuses the spec. The message names both rules, the limit, and the accounts that are the problem in the author's words, such as "an Account where balance > 5 and balance < 10".
- **Option C, an advisory.** The spec compiles, and the compiler gives an advisory with the same message as Option B. The running system still turns away the report of 7.

Recommendation: Option C. Option C keeps what made Option B feel right. The limit is not protecting the rules from a caller here. Both rules test `not exists OpenDelinquencyFlag for this`, which shows that the author meant the rules themselves to keep the limit. The collision is a mistake inside the spec, and the author hears of the collision before the system runs. The difference from Option B is the cost of a wrong answer from the compiler. The three cases below show where the check can report a collision that never happens. Under Option C, such a report costs a warning. Under Option B, the report refuses a correct spec. Two of the three cases are mistakes that today's V38 already makes.

Option C leaves one point open. An advisory must have an explicit spelling that silences the advisory, and none is proposed yet. Excluding the overlap from one rule's condition is the fix, and the fix also ends the advisory. An author who means the report of 7 to be turned away has no spelling yet. If no such author can exist, the collision is always a mistake, and that is an argument for Option B.

#### Where Option B could go wrong

Dave, 2026-12-06: "While option B feels right, I'm wary of choosing this and running into several edge cases after this is built." Each case below is a checked-in spec.

##### Case 1: a rule takes the account into a second creating rule's condition

The spec below is `compiler/src/test/resources/diagnostics/V38-a-rule-between-two-creations.velle`, with a comment added to each line. Today's V38 refuses the spec, and the refusal is right.

```velle
act Account {                                     -- A stored account. Committing an Account is the request.
    balance: decimal
}

shape Cleared = Account where balance >= 0        -- An account at 0 or above.

rule Forgive when Delinquent {                    -- Fires for an account below 0 and sets the balance to 0.
    balance = 0
}

rule OpenClearedEpisode                           -- Fires for a cleared account with no open flag.
    when (Cleared where not exists OpenDelinquencyFlag for this) {
    DelinquencyFlag from { account: this, note: "cleared" }
}

shape DelinquencyFlag {                           -- A flag on an account. Only a rule creates one.
    account: one Account
    note: text
}

shape DelinquencyResolution {                     -- A resolution closes a flag.
    flag: one DelinquencyFlag?
    resolvedOn: Date initially today
}

shape Delinquent = Account where balance < 0      -- An account below 0.
shape OpenDelinquencyFlag = DelinquencyFlag where not exists DelinquencyResolution for this   -- A flag with no resolution.

rule OpenDelinquencyEpisode                       -- Fires for a delinquent account with no open flag.
    when (Delinquent where not exists OpenDelinquencyFlag for this) {
    DelinquencyFlag from { account: this, note: "opened" }
}

never (Account where count(OpenDelinquencyFlag where account == this) > 1)   -- At most one open flag for an account.
```

An account committed at -5 sets off `Forgive` and `OpenDelinquencyEpisode` at one commit. `Forgive` sets the balance to 0, which takes the account into `OpenClearedEpisode`'s condition, and `OpenClearedEpisode` creates a flag. `OpenDelinquencyEpisode` then creates a second flag. No balance meets both `balance < 0` and `balance >= 0`, so the two creating rules' conditions never overlap. The compiler sees this collision only by reasoning about what the body of `Forgive` writes. Today `OneRecordLimitCheck.kt` asks `canTakeARecordInto` for that, and then runs the rules on a record the compiler builds, through `Replay.ofEntering`.

An Option B that decides "from the conditions alone" therefore misses this case. Option B must either keep the reasoning about rule bodies, which keeps most of today's machinery and the question OQ280 asks, or leave this case to the running system, as Option A does.

##### Case 2: the conditions overlap, but no commit sets off both rules

The spec below is `working-docs/examples/survey/75-two-creating-rules-never-chosen-together-refused.velle`, with a comment added to each line. Today's V38 refuses the spec, and the refusal is wrong.

```velle
shape Account {                                   -- A stored account. Only a rule creates one.
    owner: text
    opened: boolean initially false
    escalated: boolean initially false
}

transient act CreateAccount {                     -- The request that creates an account.
    owner: text
}

transient act OpenAccount {                       -- The request that opens an account.
    account: one Account
}

transient act Escalate {                          -- The request that escalates an account.
    account: one Account
}

never (Escalate where not account.opened)         -- Read when an Escalate arrives: an account is escalated only once opened.

rule ApplyCreateAccount when CreateAccount {      -- Creates the account, neither opened nor escalated.
    Account from { owner: owner }
}

rule ApplyOpenAccount when OpenAccount {          -- Opens the account.
    account.opened = true
}

rule ApplyEscalate when Escalate {                -- Escalates the account.
    account.escalated = true
}

shape DelinquencyFlag {                           -- A flag on an account. Only a rule creates one.
    account: one Account
    note: text
}

shape DelinquencyResolution {                     -- A resolution closes a flag. Nothing in this spec creates one.
    flag: one DelinquencyFlag?
    resolvedOn: Date initially today
}

shape OpenDelinquencyFlag = DelinquencyFlag where not exists DelinquencyResolution for this   -- A flag with no resolution.

rule FlagOpened                                   -- Fires for an opened account with no open flag.
    when (Account where opened and not exists OpenDelinquencyFlag for this) {
    DelinquencyFlag from { account: this, note: "opened" }
}

rule FlagEscalated                                -- Fires for an escalated account with no open flag.
    when (Account where escalated and not exists OpenDelinquencyFlag for this) {
    DelinquencyFlag from { account: this, note: "escalated" }
}

never (Account where count(OpenDelinquencyFlag where account == this) > 1)   -- At most one open flag for an account.
```

An account can be both opened and escalated, so the two conditions overlap. The rules still never collide. The refusal on `Escalate` means that an account is opened before the account is escalated. Opening the account sets off `FlagOpened`, which opens a flag, and nothing in the spec ever resolves that flag. Whenever the account is escalated, `FlagEscalated` finds an open flag and does not fire. Today's V38 refuses the spec all the same, and names "an Account with opened true and escalated true".

So the check must ask whether the two rules can be chosen together at one commit for one account, which is the question V15 asks of two rules (`canCoFire`). Asking only whether the conditions overlap is not enough. A check that asks about one commit is where a wrong answer from the compiler is most likely to hide.

##### Case 3: the overlap is a balance that no request can set

The spec below is `working-docs/examples/survey/75-two-creating-rules-overlap-no-request-reaches-refused.velle`, with a comment added to each line. Today's V38 refuses the spec, and the refusal is wrong.

```velle
shape Account {                                   -- A stored account. Only a rule creates one.
    owner: text
    balance: decimal initially 200                -- A new account starts at 200, where neither flagging rule fires.
}

transient act CreateAccount {                     -- The request that creates an account.
    owner: text
}

transient act BalanceReport {                     -- The request: a new balance reported for an account.
    account: one Account
    reported: decimal
}

never (BalanceReport where reported > 5 and reported < 10)   -- Read when a report arrives: a balance above 5 and below 10 is turned away.

rule ApplyCreateAccount when CreateAccount {      -- Creates the account at 200.
    Account from { owner: owner }
}

rule RecordBalance when BalanceReport {           -- Fires for each report that is let through and sets the balance.
    account.balance = reported
}

shape DelinquencyFlag {                           -- A flag on an account. Only a rule creates one.
    account: one Account
    note: text
}

shape DelinquencyResolution {                     -- A resolution closes a flag. Nothing in this spec creates one.
    flag: one DelinquencyFlag?
    resolvedOn: Date initially today
}

shape OpenDelinquencyFlag = DelinquencyFlag where not exists DelinquencyResolution for this   -- A flag with no resolution.

shape Low = Account where balance < 10                        -- An account below 10.
shape Watched = Account where balance > 5 and balance < 100   -- An account above 5 and below 100.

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

The two conditions overlap for a balance above 5 and below 10. No account can come to hold such a balance: a new account starts at 200, and the refusal turns away every report of such a balance. Today's V38 refuses the spec all the same, and names "an Account with balance 6". The solver asks about stored accounts, not about the states that requests can reach. With the refusal on reports removed, the same message is right. Option B would ask the solver the same way and make the same mistake. This is the question that OQ280 asks of V38 today, in a new form.

The claims in cases 2 and 3 that no request sets off both rules are argued from each spec's statements. No test runs the requests yet, and the work items include one.

##### What the three cases have in common

Each case can make Option B report a collision that never happens. Under Option B, that report is an error. An error has no spelling that silences the error, so the author of a correct spec is stuck until the compiler is fixed. Under Option C, the same mistake costs a warning, and the spec still compiles.

The rule in `compiler/CLAUDE.md`, "Errors and advisories", already decides which of the two a new check gives. An error is for a statement whose meaning the spec leaves undefined. An advisory is for a statement whose meaning is defined but that the author may not have intended. The spec at the top of this section has a defined meaning: the running system turns away the report of 7. By that rule the partial overlap gets an advisory. D1's case stays an error, because a rule that can never take effect is a contradiction (OQ311 D1).

A smaller point: the argument for Option B rests on both rules testing `not exists OpenDelinquencyFlag for this`. A check built on that argument must say what happens when only one of the two rules has the test, or when neither does.

#### The options weighed

**Option A, as in OQ311 D2**

- Pro: every rule a request sets off is treated the same way. The compiler asks nothing of such a rule.
- Pro: V38 is removed, with `Replay.ofEntering` and `canTakeARecordInto`, which only V38 uses. OQ279 and OQ280 close.
- Con: the author learns of the collision only when a caller is turned away, and the caller is told about flags the caller did not ask for.

**Option B, as in OQ311 D3**

- Pro: the author hears of the collision before the system runs, with the accounts that are the problem written as a condition the author can add to one rule.
- Pro: for a plain overlap, the compiler decides from the conditions alone, as V10 and V29 decide for a scheduled rule, and stops building a record and running the rules. OQ280 closes for that case.
- Con: the conditions alone do not show case 1. Case 1 either keeps today's reasoning about rule bodies and today's run of the rules, or is left to the running system.
- Con: each of the three cases can make the compiler refuse a spec that never collides, and an error has no spelling that silences the error.
- Con: an error here goes against the rule in `compiler/CLAUDE.md`, "Errors and advisories", because the spec's meaning is defined: the running system turns the report of 7 away.
- Con: the compiler checks a rule that a request sets off against a limit of one record, and against no other prohibition. A product owner meets two answers for a request: a limit of one record is checked by the compiler, and "an account is never below zero" is not.
- Con: V38 is rewritten rather than removed. OQ279 is answered by the rewrite: where the solver cannot tell, the compiler gives an advisory, as advisory A12 does for a scheduled rule.

**Option C, an advisory**

- Pro: the author hears of the collision before the system runs, with the accounts that are the problem written as a condition the author can add to one rule, as under Option B.
- Pro: a wrong answer from the compiler, in any of the three cases, costs a warning and never refuses a correct spec.
- Pro: the option follows the rule in `compiler/CLAUDE.md`, "Errors and advisories", and the design principle that the compiler advises when a statement's meaning is defined but the author may not have intended the statement.
- Pro: case 1 can be advised wherever the solver cannot prove that a rule never takes the account into a creating rule's condition. The compiler then has no need to build a record and run the rules, so `Replay.ofEntering` is deleted and OQ280 closes. OQ279 is answered: where the solver cannot tell, the compiler advises.
- Con: the advisory needs a spelling that silences the advisory, and none is proposed yet.
- Con: a spec with a real collision compiles. An author who ignores the advisory meets the rejection only when the system runs, as under Option A.
- Con: the same uneven answer as Option B. A limit of one record draws a word from the compiler, and "an account is never below zero" does not.

#### Proposed changes

Option A:

- `compiler/src/main/kotlin/velle/validation/OneRecordLimitCheck.kt` is deleted, with its call in `compiler/src/main/kotlin/velle/Validator.kt`, and `Replay.ofEntering` and `canTakeARecordInto` are deleted with it.
- `compiler/src/test/kotlin/velle/RulesKeepOneRecordLimitTest.kt` is rewritten to pin that the spec at the top of this section compiles, and that the running system turns away the report of 7 and names the limit.
- The three files `compiler/src/test/resources/diagnostics/V38-*.velle` are deleted or moved to D1's check.
- `wiki/Normative/checks.md` loses V38 and keeps the number unused. Reference §21 loses the paragraph "Rules that create two records where a prohibition allows one are rejected". `wiki/Normative/singular_references.md` and the two pages under `wiki/Implementation/` lose what they say of V38.
- OQ279 and OQ280 move to the settled table as closed by this OQ.

Option B:

- V38 is rewritten to decide from the conditions alone, without building a record and running the rules: the compiler asks the solver whether a record can be in both creating rules' conditions at one commit, and refuses the spec when one can, with the problem stated as a condition, as V10 states the problem of a scheduled rule (`wiki/Normative/checks.md` V38; `OneRecordLimitCheck.kt`).
- Where the solver cannot tell, the compiler gives an advisory instead of saying nothing.
- For case 1, either `canTakeARecordInto` and `Replay.ofEntering` stay, or the case is left to the running system. In the second form, `Replay.ofEntering` is deleted.
- The tests in `RulesKeepOneRecordLimitTest.kt` and the diagnostic specs `V38-*.velle` change to the new messages.
- Reference §21 and `singular_references.md` describe the rewritten check.
- OQ279 and OQ280 move to the settled table as closed by this OQ.

Option C:

- V38 becomes an advisory with the next number in the A series (`wiki/Normative/checks.md`; `OneRecordLimitCheck.kt`). The compiler advises when the solver cannot prove that two creating rules are never chosen at one commit for one record. The compiler also advises when the solver cannot prove that a rule chosen with a creating rule never takes the record into another creating rule's condition. The message names both rules, the limit, and the accounts that are the problem, written as a condition.
- The spelling that silences the advisory is written into `checks.md` once the spelling is decided.
- `Replay.ofEntering` is deleted.
- `RulesKeepOneRecordLimitTest.kt` pins the advisory. The diagnostic specs `V38-*.velle` are deleted or moved to D1's check.
- Reference §21 and `singular_references.md` describe the advisory.
- OQ279 and OQ280 move to the settled table as closed by this OQ.

**Decided:**

## 5. Work items

- [x] Check in the partial-overlap spec of section 4 as a survey file, and pin what the compiler says of the spec today: `75-two-creating-rules-partial-overlap-refused.velle`.
- [x] Make the worktree for this OQ's survey specs with `tools/work worktree oq322`.
- [x] Check in a spec for D2's case 1. The diagnostic spec `V38-a-rule-between-two-creations.velle` is that spec already.
- [x] Check in a survey spec for D2's case 2: `75-two-creating-rules-never-chosen-together-refused.velle`.
- [x] Check in a survey spec for D2's case 3: `75-two-creating-rules-overlap-no-request-reaches-refused.velle`.
- [ ] Pin with a test that `OpenDelinquencyEpisode` in `compiler/src/test/resources/diagnostics/V38-two-rules-break-the-limit.velle` can never take effect.
- [ ] Pin with a test that no sequence of requests sets off both creating rules for one account in the specs of D2's cases 2 and 3.
- [ ] Propose the spelling that silences Option C's advisory, or show that no author needs one.
- [ ] Get Dave's answer to D2.
