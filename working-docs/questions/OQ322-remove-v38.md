# OQ322 — What the compiler says when two rules a request sets off break a limit of one record

**Status:** opened 2026-12-06 from a review of older OQs in chat, and rewritten the same day after Dave read the first draft. Needs no decision now: D1 to D4 are decided, and section 6 holds the build plan for Dave to read. Nothing is built.

**In plain terms:** A business can say "an account has at most one open flag," and write two rules that each open a flag. When both rules fire for the same account at once, the account would get two flags, and the running system turns the request away. The question is whether the compiler should catch that before the system runs, now that the compiler leaves most such cases to the running system.

**See:** `wiki/Normative/checks.md` V38, the check this OQ is about, V10, whose message is the model for D2's message, V41, which refuses a rule that can never take effect, and V15, which asks whether two rules can be chosen at one commit; `compiler/CLAUDE.md`, "Errors and advisories", the rule that says when a new check gives an error and when an advisory; Reference §21, "What the compiler checks", which describes V38 to authors; `wiki/Normative/singular_references.md`, which mentions V38 beside the read of one record; `compiler/src/main/kotlin/velle/validation/OneRecordLimitCheck.kt`, the code of V38; `compiler/src/test/kotlin/velle/RulesKeepOneRecordLimitTest.kt`, the tests of V38; OQ311 in the settled table of `working-docs/QUESTIONS.md`, which decided how a rule and a prohibition meet; OQ279 and OQ280 in `working-docs/QUESTIONS.md`, two open questions about V38 that this OQ's answers decide.

---

## Labels used in this file

| Label | What the label names |
|---|---|
| D1 | This file's first decision: whether the compiler refuses two creating rules when one of them can never take effect. |
| D2 | This file's second decision: whether the compiler says nothing, refuses the spec, or advises, when two creating rules can both create a record for one account at one commit, but each rule also takes effect alone for other accounts. |
| D3 | This file's third decision: what D2's error says, so that the author can tell what is wrong and what to change. |
| D4 | This file's fourth decision: which fixes the message offers for case 1, where a rule takes the account into a second creating rule's condition. |
| V4 | The check that refuses a rule that fires `after commit` with a guard but no backup schedule. |
| V39 | The check that refuses a rule whose condition no record can meet. |
| Proposal 1, Proposal 2, Proposal 3 | The three ways D3 offers for the message to speak of `not exists OpenDelinquencyFlag for this`: the test as the author wrote the test, the test in plain words with a sentence that explains the test, and the second with every condition involved listed by line. |
| Valid reading | A result of running a spec that an author could have meant. Section 4 defines the term. |
| Option A, Option B, Option C | The three answers D2 offers: the running system turns the request away, the compiler refuses the spec, or the compiler gives an advisory. |
| V15 | The check that refuses two rules chosen at one commit when their order matters. The check's question "can these two rules be chosen at one commit?" is the one D2's case 2 needs. |
| Case 1, Case 2, Case 3 | The three specs under D2, "Where Option B could go wrong": a rule that takes the account into a second creating rule's condition, two rules whose conditions overlap but which no commit sets off together, and an overlap at a balance that no request can set. |
| OQ311 D1 | OQ311's decision that a valid spec is one whose statements are consistent with each other. |
| OQ311 D2 | OQ311's decision that a rule a request sets off is asked nothing, and the running system turns away a request that would break a prohibition. Section 2 shows the spec. |
| V10 | The check that compares a rule that assigns a field with each prohibition that reads the field. The message of V10 states the problem as a condition in the author's words. |
| V12 | The check that accepts a read of one record, such as `(OpenDelinquencyFlag for account)`, only when the spec declares a limit of one record. |
| V38 | The check that refuses rules a request sets off when the rules can create two records under a limit of one record. |
| V41 | The check that refuses a rule that can never fire without the transaction closing in a forbidden state. |

## 1. What runs today

A **limit of one record** is a prohibition that counts the members of a refinement and forbids more than one, such as `never (Account where count(OpenDelinquencyFlag where account == this) > 1)`. The limit is a constraint. The running system reads the limit where every transaction closes, and turns away a transaction that would leave two. Check V12 relies on the limit to accept a read of one record.

Check V38 looks only at rules that a request sets off, and refuses a spec in two cases (`wiki/Normative/checks.md` V38).

- Two creating rules can be chosen for one record at one commit. Each rule tested `not exists OpenDelinquencyFlag for this` before the other ran, so each creates a flag.
- A rule that runs first can take a record into the condition of a second creating rule, which then creates a flag beside the first rule's flag.

In both cases the solver gives one record that the rules fire for. The compiler builds that record in a system of its own, fires the rules in both orders, and refuses the spec when the run leaves two records. OQ280 asks whether an error may rest on a record that the compiler built and that no request may ever reach. OQ279 asks about the cases where V38 cannot answer and says nothing.

V38 has not changed since OQ276 built V38 on 2026-11-30. OQ311's file did not mention V38, so the build of OQ311 left V38 in place. `RulesKeepOneRecordLimitTest`, "no example spec draws the check", shows that no spec under `examples/` draws V38 today.

## 2. What OQ311 decided for a rule that a request sets off

OQ311 D1 decided that a valid spec is one whose statements are consistent with each other. Dave, 2026-12-06: "rules operate with the 'protection' of prohibitions, not that rules need to meet prohibitions." OQ311 D2 decided what that means for one rule that a request sets off and one prohibition.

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

OQ311 decided nothing about two rules that conflict with each other. D1 and D2 of this file take up that case.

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

The problem in this spec is not that the two conditions overlap. The problem is that both rules can create a flag for one account at one commit, and then the limit turns the request away. An overlap of conditions only stands in for that question, and the stand-in fails in both directions. In case 1 below, the rules collide although their conditions never overlap. In case 2, the conditions overlap and the rules never collide.

### The spec has no valid reading

In this file, a **valid reading** of a spec is a result of running the spec that an author could have meant. The spec above has a defined result: the running system turns away the report of 7. That result is not a valid reading, for three reasons.

- The refusal depends on something the caller cannot see. A report of 7 is turned away only when the account has no open flag. After an earlier report of 2 has opened a flag, neither rule fires, and the same report of 7 is let through. An author who meant to refuse a balance above 5 and below 10 would write `never (BalanceReport where reported > 5 and reported < 10)`, as the spec of case 3 does. That author would not make the refusal depend on the account's flags.
- The caller is told the wrong reason. The caller reported a balance and hears that an account may not have two open flags. In the withdrawal spec of section 2, the caller asked for the forbidden thing, and the prohibition answers that request. Here the second flag comes from a rule, not from anything the caller asked for.
- What the author most likely meant is not written down. Both rules test `not exists OpenDelinquencyFlag for this`, which says that the author meant the account to get one flag. The spec does not say whether that one flag's note is "low" or "watched". Each of the two rules may create the one flag, and nothing in the spec chooses between them.

The same three points hold for any spec set up this way, with two rules that can each create a record for one account at one commit under a limit of one record. Dave, 2026-12-06: "if I can't find a valid reading of this spec, and I can't think of a valid way to read a spec set up like this, the author didn't intend it to happen and should be notified."

### D2. Two creating rules that can both create a record for one account at one commit · Decided 2026-12-07

When two creating rules can both create a record for the same account at one commit under a limit of one record, but each rule also takes effect alone for other accounts, as `FlagLow` and `FlagWatched` do in the spec above, does the compiler say nothing, refuse the spec, or compile the spec with an advisory?

- **Option A, the running system turns the request away.** The spec compiles. The running system turns away the report of 7 and names the limit.
- **Option B, the compiler refuses the spec.** The message names both rules, the limit, and the accounts that are the problem in the author's words, such as "an Account where balance > 5 and balance < 10", and asks the author to say which rule creates the record for those accounts.
- **Option C, an advisory.** The spec compiles, and the compiler gives an advisory with the same message as Option B. The running system still turns away the report of 7.

Recommendation: Option B. The spec has no valid reading, so the collision is always a mistake, and the author should hear of the mistake before the system runs. The rule in `compiler/CLAUDE.md`, "Errors and advisories", gives an error for a statement whose meaning the spec leaves undefined. The running system does define a result, the refusal of the report of 7, but no author means that result. The result the author did mean, one flag for the account, is left undefined, because nothing in the spec says which rule creates that flag. The author answers the error by adding a condition to one rule, which says which rule wins.

The three cases below show where the compiler can report a collision that never happens. Such a report costs less than an earlier draft of this file said. In cases 2 and 3, the author narrows one rule's condition so that the two conditions no longer meet. The narrowed spec runs exactly as before, and the spec now says which flag wins. The author is never stuck waiting for a fix to the compiler. In case 1 the collision is real, and the error is right.

Option C would need a spelling that silences the advisory. No author needs that spelling. Only an author who meant the report of 7 to be turned away would write the spelling, and the spec has no valid reading in which the report is meant to be turned away.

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

Under Option B, the author answers the error by narrowing `FlagOpened` to `Account where opened and not escalated and not exists OpenDelinquencyFlag for this`. An account is always opened before the account is escalated, so the narrowed rule fires at the same commits as before, and the system behaves the same.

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

Under Option B, the author answers the error by narrowing `Watched` to `Account where balance >= 10 and balance < 100`. No account ever holds a balance above 5 and below 10, so the narrowed rule fires for the same accounts as before, and the system behaves the same.

The claims in cases 2 and 3 that no request sets off both rules are argued from each spec's statements. No test runs the requests yet, and the work items include one.

##### What the three cases have in common

In each case the compiler reports a collision. In case 1 the report is right. In cases 2 and 3 the report is wrong, because no sequence of requests brings an account into both conditions. Under Option B a wrong report is an error, and the author answers the error by narrowing one rule's condition, as each case shows. The narrowed spec runs exactly as before. The narrowed spec also says which flag wins, which a reader of the original spec has to work out from the refusals and the order of the requests. Under Option C the same wrong report costs a warning.

The rule in `compiler/CLAUDE.md`, "Errors and advisories", decides which of the two a new check gives. An error is for a statement whose meaning the spec leaves undefined. An advisory is for a statement whose meaning is defined but that the author may not have intended. The section "The spec has no valid reading" shows that the meaning the author intended, one flag for the account, is undefined, because nothing chooses which rule creates the flag. By that rule the collision gets an error. D1's case is an error too, because a rule that can never take effect is a contradiction (OQ311 D1).

The argument for Option B does not rest on both rules testing `not exists OpenDelinquencyFlag for this`. Without the test in either rule, the two rules still create two flags for one account at one commit, and the spec still does not say which flag the account keeps. A rule without the test also breaks the limit alone, whenever the account already has an open flag. That is the one-rule case, which OQ311 D2 leaves to the running system and D1 of this file refuses when the rule can never take effect. The one-rule case is not part of D2.

#### The options weighed

**Option A, the running system turns the request away**

- Pro: every rule a request sets off is treated the same way. The compiler asks nothing of such a rule.
- Pro: V38 is removed, with `Replay.ofEntering` and `canTakeARecordInto`, which only V38 uses. OQ279 and OQ280 close.
- Con: the author learns of the collision only when a caller is turned away, and the caller is told about flags the caller did not ask for.
- Con: a spec with no valid reading compiles without a word from the compiler.

**Option B, the compiler refuses the spec**

- Pro: the author hears of the collision before the system runs, with the accounts that are the problem written as a condition the author can add to one rule.
- Pro: the error follows the rule in `compiler/CLAUDE.md`, "Errors and advisories". The meaning the author intended, one record for the account, is undefined until the spec says which rule creates the record.
- Pro: no spelling to silence the error is needed, because no author means the collision to happen.
- Pro: the fix the error asks for also states a business fact, which rule wins for the accounts both rules cover.
- Pro: for two rules that the solver can show are chosen at one commit for one account, the compiler decides from the conditions and stops building a record and running the rules. OQ280 closes for that case.
- Con: the conditions alone do not show case 1. Case 1 either keeps today's reasoning about rule bodies and today's run of the rules, or is left to the running system.
- Con: in cases 2 and 3, the compiler refuses a spec that never collides. The author must narrow one rule's condition before the spec compiles, although the narrowed spec runs exactly as before.
- Con: the compiler checks a rule that a request sets off against a limit of one record, and against no other prohibition. A product owner meets two answers for a request: a limit of one record is checked by the compiler, and "an account is never below zero" is not. The difference has a reason that the product owner can be told. A balance below zero is something a caller can ask for, and the prohibition answers the caller. A second record from two rules at one commit is something no caller asked for.
- Con: V38 is rewritten rather than removed. OQ279 is answered by the rewrite: where the solver cannot tell, the compiler gives an advisory.

**Option C, an advisory**

- Pro: the author hears of the collision before the system runs, with the accounts that are the problem written as a condition the author can add to one rule, as under Option B.
- Pro: a wrong report from the compiler, in case 2 or case 3, costs a warning, and the author need not change the spec.
- Pro: case 1 can be advised wherever the solver cannot prove that a rule never takes the account into a creating rule's condition. The compiler then has no need to build a record and run the rules, so `Replay.ofEntering` is deleted and OQ280 closes. OQ279 is answered: where the solver cannot tell, the compiler advises.
- Con: an advisory is for a meaning that is defined but may not be intended. The meaning the author intended here is undefined, so an advisory goes against the rule in `compiler/CLAUDE.md`, "Errors and advisories".
- Con: the advisory needs a spelling that silences the advisory, and no author has a reason to write that spelling.
- Con: a spec with no valid reading compiles. An author who ignores the advisory meets the rejection only when the system runs, as under Option A.
- Con: the same uneven answer as Option B. A limit of one record draws a word from the compiler, and "an account is never below zero" does not.

#### Proposed changes

Option A:

- `compiler/src/main/kotlin/velle/validation/OneRecordLimitCheck.kt` is deleted, with its call in `compiler/src/main/kotlin/velle/Validator.kt`, and `Replay.ofEntering` and `canTakeARecordInto` are deleted with it.
- `compiler/src/test/kotlin/velle/RulesKeepOneRecordLimitTest.kt` is rewritten to pin that the spec at the top of this section compiles, and that the running system turns away the report of 7 and names the limit.
- The three files `compiler/src/test/resources/diagnostics/V38-*.velle` are deleted or moved to D1's check.
- `wiki/Normative/checks.md` loses V38 and keeps the number unused. Reference §21 loses the paragraph "Rules that create two records where a prohibition allows one are rejected". `wiki/Normative/singular_references.md` and the two pages under `wiki/Implementation/` lose what they say of V38.
- OQ279 and OQ280 move to the settled table as closed by this OQ.

Option B:

- V38 is rewritten to decide from the conditions, without building a record and running the rules. The compiler asks the solver whether both creating rules can be chosen for one record at one commit, the question V15 asks through `canCoFire`. The compiler refuses the spec when they can, with the problem stated as a condition in the author's words. The message of V10 is the model for that wording. The message asks the author to say which rule creates the record for those records (`wiki/Normative/checks.md` V38; `OneRecordLimitCheck.kt`).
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

**Decided:** Option B, the compiler refuses the spec (Dave, 2026-12-07: "go with option B"). Dave, 2026-12-06: "if I can't find a valid reading of this spec, and I can't think of a valid way to read a spec set up like this, the author didn't intend it to happen and should be notified." What the error says is D3.

## 5. What the error says

D2's error is hard to explain. Two rules are involved, and in case 1 three are. The limit of one record reads a refinement, `OpenDelinquencyFlag`, and not the shape the rules create. The accounts that are the problem are the accounts in both rules' conditions, which the author never wrote down as one condition. And the reason the spec is wrong is something the spec leaves out, which rule creates the one record, not something the spec says.

### What V38 says today

For the spec of section 3, `compiler/src/test/resources/diagnostics/V38-two-rules-break-the-limit.velle`, today's V38 prints this message (`wiki/Normative/diagnostics.md`, V38, the third row):

```
[V38] rules 'OpenOwingEpisode' and 'OpenDelinquencyEpisode' can each create a 'DelinquencyFlag' for one Account at one commit, an Account with balance -1 for example, which leaves two and breaks 'never (Account where count(OpenDelinquencyFlag where account == this) > 1)'; every request that sets off both is refused. Make the two conditions exclusive, or create the 'DelinquencyFlag' in one rule
```

For the spec of case 1, `compiler/src/test/resources/diagnostics/V38-a-rule-between-two-creations.velle`, today's message is the first V38 row of the same page. That message is one long sentence, and the message advises moving `Forgive` behind the commit with `after commit`.

Four things make these messages hard to act on.

- **One example instead of the accounts that are the problem.** "An Account with balance -1 for example" names one account. The author has to work out which other accounts collide. For the spec of section 4, today's message names "an Account with balance 6", where the problem is every account above 5 and below 10.
- **Words the author did not write.** "At one commit" and "sets off" describe how the system runs, not the business. The author wrote two rules and a limit.
- **The reason is about the running system.** "Every request that sets off both is refused" says what happens, not what is wrong. What is wrong is that the spec does not say which rule creates the one flag.
- **The fix is abstract.** "Make the two conditions exclusive" leaves the author to write the new condition. For case 1, the advice to move `Forgive` behind the commit is a fix in how the system runs, and the advice may not match what the business wants.

### D3. What the error says when two rules can both create the one record · Decided 2026-12-07

Does the error state the problem in the following order, in the author's own words, and end with a concrete fix for each rule, as the drafts below do?

1. The accounts that are the problem, as one condition built from the two rules' conditions.
2. The two rules that each create a record for those accounts, and the limit that allows one.
3. What the spec leaves unsaid: which of the two rules creates the record.
4. One fix for each rule. Each fix lets that rule win, by adding to the other rule's condition the negation of this rule's condition, written out in full.

D3 also asks which of Proposals 1, 2, and 3, in the subsection "How the message speaks of `not exists OpenDelinquencyFlag for this`", the message follows.

Recommendation: yes, and draft the message for each checked-in spec before the build, so that Dave reads the real text. The drafts below are the starting point. Two points are open, and the work items in section 7 investigate both.

- Whether `not (balance < 10)` in a rule's condition compiles today, or whether the fix has to be written another way.
- What the fix for case 1 is. In case 1 no narrowing of a condition is enough on its face, because `Forgive` changes the balance during the commit. The account is in the condition of `OpenDelinquencyEpisode` before `Forgive` runs and in the condition of `OpenClearedEpisode` after.

**A draft for the spec of section 4**, `working-docs/examples/survey/75-two-creating-rules-partial-overlap-refused.velle`:

```
[V38] An Account where balance > 5 and balance < 10 gets a 'DelinquencyFlag' from two rules,
'FlagLow' and 'FlagWatched', and 'never (Account where count(OpenDelinquencyFlag where account == this) > 1)'
allows that Account one open flag. The spec does not say which of the two rules creates the flag.
Say which one:
  for 'FlagLow' to create the flag, add 'and not (balance < 10)' to the condition of 'FlagWatched';
  for 'FlagWatched' to create the flag, add 'and not (balance > 5)' to the condition of 'FlagLow'.
```

**A draft for case 1**, `compiler/src/test/resources/diagnostics/V38-a-rule-between-two-creations.velle`. The fix is left open:

```
[V38] An Account where balance < 0 gets a 'DelinquencyFlag' from two rules. 'OpenDelinquencyEpisode'
creates one for the Account. 'Forgive' sets the balance to 0, and 'OpenClearedEpisode' then creates
another for the same Account. 'never (Account where count(OpenDelinquencyFlag where account == this) > 1)'
allows that Account one open flag. The spec does not say which of the two rules creates the flag.
Say which one: <the fix, open>
```

Dave, 2026-12-07, on the two drafts: "the examples look good to me. I prefer more verbose over terse and not enough info, even if more verbose may be difficult to read for now." Before deciding D3, Dave asked to see how the message speaks of `not exists OpenDelinquencyFlag for this`.

#### How the message speaks of `not exists OpenDelinquencyFlag for this`

In every spec of section 4, both creating rules test `not exists OpenDelinquencyFlag for this`. The two drafts above leave that test out of the message. The test matters to the author for two reasons.

- **The test narrows the accounts that are the problem.** Only an account with no open flag collides. An account that already has an open flag sets off neither rule, so the condition in the message is incomplete without the test.
- **The test looks like the guard that should have stopped the second flag.** An author who reads the drafts above will ask: "each rule checks that the account has no open flag first, so how can the account get two?" The answer is that both rules look at the same account before either rule has created its flag (`wiki/Normative/checks.md` V38). Each check passes, and each rule creates a flag. Unless the message says so, the author is left to work that out alone.

Three proposals follow, each shown on the spec of section 4, `working-docs/examples/survey/75-two-creating-rules-partial-overlap-refused.velle`. The fix lines are the same in all three. Each fix adds only the part of the other rule's condition that differs, the balance. The shared test stays as the author wrote the test in both rules. A fix that negated the whole condition, `not (balance < 10 and not exists OpenDelinquencyFlag for this)`, would mean "balance >= 10, or the account already has an open flag". That fix has the same effect, because the rule tests for an open flag anyway, but the fix is much harder to read.

**Proposal 1: the test in the condition, as the author wrote the test.**

```
[V38] An Account where balance > 5 and balance < 10 and not exists OpenDelinquencyFlag for this
gets a 'DelinquencyFlag' from two rules, 'FlagLow' and 'FlagWatched', and
'never (Account where count(OpenDelinquencyFlag where account == this) > 1)' allows that Account
one OpenDelinquencyFlag. The spec does not say which of the two rules creates the flag.
Say which one:
  for 'FlagLow' to create the flag, add 'and not (balance < 10)' to the condition of 'FlagWatched';
  for 'FlagWatched' to create the flag, add 'and not (balance > 5)' to the condition of 'FlagLow'.
```

**Proposal 2: the test in plain words, with a sentence that says why the test does not stop the second flag.**

```
[V38] An Account where balance > 5 and balance < 10, and that has no OpenDelinquencyFlag,
gets a 'DelinquencyFlag' from two rules, 'FlagLow' and 'FlagWatched'.
'never (Account where count(OpenDelinquencyFlag where account == this) > 1)' allows an Account
at most one OpenDelinquencyFlag.
Each of the two rules checks that the Account has no OpenDelinquencyFlag. Both rules check the same
Account before either rule creates its flag, so both checks pass, and each rule creates a flag.
The spec does not say which of the two rules creates the flag.
Say which one:
  for 'FlagLow' to create the flag, add 'and not (balance < 10)' to the condition of 'FlagWatched';
  for 'FlagWatched' to create the flag, add 'and not (balance > 5)' to the condition of 'FlagLow'.
```

**Proposal 3: Proposal 2, followed by every condition involved, each quoted from the spec with its line.**

```
[V38] An Account where balance > 5 and balance < 10, and that has no OpenDelinquencyFlag,
gets a 'DelinquencyFlag' from two rules, 'FlagLow' and 'FlagWatched'.
'never (Account where count(OpenDelinquencyFlag where account == this) > 1)' allows an Account
at most one OpenDelinquencyFlag.
Each of the two rules checks that the Account has no OpenDelinquencyFlag. Both rules check the same
Account before either rule creates its flag, so both checks pass, and each rule creates a flag.
The spec does not say which of the two rules creates the flag.
Say which one:
  for 'FlagLow' to create the flag, add 'and not (balance < 10)' to the condition of 'FlagWatched';
  for 'FlagWatched' to create the flag, add 'and not (balance > 5)' to the condition of 'FlagLow'.
The conditions involved:
  line 28: shape Low = Account where balance < 10
  line 29: shape Watched = Account where balance > 5
  line 32: rule FlagLow when (Low where not exists OpenDelinquencyFlag for this)
  line 37: rule FlagWatched when (Watched where not exists OpenDelinquencyFlag for this)
  line 41: never (Account where count(OpenDelinquencyFlag where account == this) > 1)
```

The same as Proposal 3, for case 1, `compiler/src/test/resources/diagnostics/V38-a-rule-between-two-creations.velle`. The fix is still open:

```
[V38] An Account where balance < 0, and that has no OpenDelinquencyFlag, gets a 'DelinquencyFlag'
from two rules. 'OpenDelinquencyEpisode' creates one for the Account. 'Forgive' sets the balance
to 0, which makes the Account a Cleared, and 'OpenClearedEpisode' then creates another for the same Account.
'never (Account where count(OpenDelinquencyFlag where account == this) > 1)' allows an Account
at most one OpenDelinquencyFlag.
Each of the two creating rules checks that the Account has no OpenDelinquencyFlag. Both rules check
the same Account before either rule creates its flag, so both checks pass, and each rule creates a flag.
The spec does not say which of the two rules creates the flag.
Say which one: <the fix, open>
The conditions involved:
  line 7:  shape Cleared = Account where balance >= 0
  line 9:  rule Forgive when Delinquent
  line 10:     balance = 0
  line 14: rule OpenClearedEpisode when (Cleared where not exists OpenDelinquencyFlag for this)
  line 28: shape Delinquent = Account where balance < 0
  line 32: rule OpenDelinquencyEpisode when (Delinquent where not exists OpenDelinquencyFlag for this)
  line 36: never (Account where count(OpenDelinquencyFlag where account == this) > 1)
```

In Proposals 2 and 3, the plain words come from the spec by a fixed pattern, and never from the meaning of a name. `not exists X for this` reads "has no X". `exists X for this` reads "has an X". The limit `count(X where account == this) > 1` reads "at most one X". The compiler prints the name of the refinement as the author wrote the name, `OpenDelinquencyFlag`, and never shortens the name to "open flag". The first two drafts above say "one open flag", and Proposals 2 and 3 correct that.

When only one of the two rules tests for an open flag, the sentence that explains the test names only that rule: "'FlagLow' checks that the Account has no OpenDelinquencyFlag, but 'FlagLow' checks the Account before 'FlagWatched' creates its flag." When neither rule has the test, the sentence is left out. A rule without the test also breaks the limit alone whenever the account already has an open flag, which is the one-rule case of section 4. That case is not part of this message.

**Proposal 1**

- Pro: the condition in the message is exactly what the author wrote, so the author can find the condition in the spec by searching.
- Pro: the compiler needs no pattern to turn a test into words.
- Con: the message does not explain why the test fails to stop the second flag, which is the first thing the author will ask.

**Proposal 2**

- Pro: the message answers the author's first question, how two rules that each check for an open flag can both create one.
- Pro: the plain words come from a fixed pattern, so the compiler never guesses at the meaning of a name.
- Con: the compiler needs one pattern for each kind of test that reads other records, starting with `exists`, `not exists`, and `count`. A test with no pattern has to be printed as the author wrote the test, as in Proposal 1.

**Proposal 3**

- Pro: everything in Proposal 2, and the author sees every line the problem involves, including the definitions of `Low` and `Watched`, without opening the spec.
- Pro: the list of conditions follows V10's message, which lists "The shapes involved".
- Con: the message is the longest of the three, about fifteen lines for the spec of section 4.

Recommendation: Proposal 3. Dave prefers too much information to too little, and the list of conditions costs the author nothing but length.

**If we do it**

- Pro: the author reads the problem in the terms of the spec: the accounts, the rules, and the limit, each written as the author wrote them.
- Pro: the fix the author picks also states a business fact, which rule wins. The message asks a question the product owner can answer.
- Pro: the message no longer depends on one example account, so the author sees every account that collides at once.
- Con: the compiler must build a condition from two rules' conditions and print the condition readably. A condition that reads other records, such as `not exists OpenDelinquencyFlag for this`, makes that harder. The subsection "How the message speaks of `not exists OpenDelinquencyFlag for this`" proposes how.
- Con: the message runs over several lines. The messages on `wiki/Normative/diagnostics.md` are each printed as one line today. The diagnostics page and the console must show a message of several lines well.
- Con: case 1 has no draft fix yet.

**If we don't**

- Pro: the build keeps today's message shape, and no new way of printing a condition is needed.
- Con: the author gets one example account and an abstract fix, and has to work out the rest from a long sentence about commits.

#### Proposed changes

- The message of D2's error follows the order above (`compiler/src/main/kotlin/velle/validation/OneRecordLimitCheck.kt`; `wiki/Normative/checks.md` V38).
- The diagnostic specs `V38-*.velle` and the survey specs of section 4 pin the new messages, and `wiki/Normative/diagnostics.md` is regenerated.
- Reference §21 shows one message as an example of what the author reads.

**Decided:** yes, the message follows the order above and Proposal 3 (Dave, 2026-12-07: "Proposal 3"). Dave, 2026-12-07, on the drafts: "I prefer more verbose over terse and not enough info, even if more verbose may be difficult to read for now." Two points stay open as work items in section 7: whether `not (balance < 10)` compiles in a rule's condition, and the fix the message offers for case 1.

### What the fixes compile to

Each fix the messages offer is checked in as a survey spec, and each compiles or is refused as the file's name says. The compiler used is the one built from the branch `oq322` on 2026-12-07.

| Survey spec under `working-docs/examples/survey/` | What the spec changes | What the compiler says |
|---|---|---|
| `75-two-creating-rules-partial-overlap-flaglow-wins-workaround.velle` | The spec of section 4, with `and not (balance < 10)` added to the condition of `FlagWatched`. | The spec compiles, and V38 says nothing. |
| `75-two-creating-rules-partial-overlap-flagwatched-wins-workaround.velle` | The spec of section 4, with `and not (balance > 5)` added to the condition of `FlagLow`. | The spec compiles, and V38 says nothing. |
| `75-a-rule-between-two-creations-after-commit-refused.velle` | The spec of case 1, with `Forgive` moved behind `after commit` and no backup schedule. This is the fix today's V38 message gives. | V4 refuses the rule: a rule that fires `after commit` with a guard needs a backup schedule, such as `after commit, Hourly`. |
| `75-a-rule-between-two-creations-after-commit-hourly-workaround.velle` | The spec of case 1, with `rule Forgive when Delinquent after commit, Hourly`. | The spec compiles, and V38 says nothing. |
| `75-a-rule-between-two-creations-narrowed-to-nothing-refused.velle` | The spec of case 1, with `and not (balance < 0)`, the negation of the condition of `Forgive`, added to the condition of `OpenDelinquencyEpisode`. | V39 refuses the rule: no Account meets the narrowed condition, so `OpenDelinquencyEpisode` can never fire. |
| `75-a-rule-between-two-creations-one-creating-rule-workaround.velle` | The spec of case 1, without `OpenDelinquencyEpisode`. | The spec compiles, and V38 says nothing. |

So the fixes in the drafts for the spec of section 4 compile as written. Today's fix for case 1 does not: `after commit` alone draws V4, and the fix must name a backup schedule.

### D4. Which fixes the message offers for case 1 · Decided 2026-12-07

In case 1 the two creating rules' conditions never overlap, so neither fix can be a narrowed condition in the way D3 describes. The spec is `compiler/src/test/resources/diagnostics/V38-a-rule-between-two-creations.velle`, shown in full under D2, "Case 1". An account committed at -5 sets off `Forgive` and `OpenDelinquencyEpisode` together. Both rules are chosen before either runs (`wiki/Normative/checks.md` V38). When `Forgive` runs first, `Forgive` sets the balance to 0, the account enters the condition of `OpenClearedEpisode`, and `OpenClearedEpisode` creates a flag before `OpenDelinquencyEpisode` creates its own.

Does the message for case 1 offer the following two fixes, one for each creating rule?

- **For `OpenDelinquencyEpisode` to create the flag:** move `Forgive` behind the commit, with a backup schedule. `OpenDelinquencyEpisode` then creates its flag inside the request's own transaction. `Forgive` runs afterwards, in a transaction of its own. When `Forgive` sets the balance to 0, `OpenClearedEpisode` finds the open flag and does not fire.

```velle
shape Delinquent = Account where balance < 0          -- An account below 0.

rule Forgive when Delinquent after commit, Hourly {    -- Runs after the request's transaction closes, and again each hour for any account a lost firing missed.
    balance = 0                                        -- By now OpenDelinquencyEpisode has created its flag.
}

rule OpenClearedEpisode                                -- Unchanged. Finds the open flag when Forgive sets the balance to 0, and does not fire.
    when (Cleared where not exists OpenDelinquencyFlag for this) {
    DelinquencyFlag from { account: this, note: "cleared" }
}
```

- **For `OpenClearedEpisode` to create the flag:** keep `OpenDelinquencyEpisode` from firing for an account that `Forgive` sets to 0, by adding the negation of the condition of `Forgive` to the condition of `OpenDelinquencyEpisode`. In this spec, `Forgive` fires for every account that `OpenDelinquencyEpisode` fires for, so the narrowed condition holds for no account, and V39 would refuse the narrowed rule. The compiler can tell that before printing the fix, by asking the question V39 asks. When the narrowed condition holds for no account, the message says to remove `OpenDelinquencyEpisode` instead.

```velle
shape Delinquent = Account where balance < 0          -- An account below 0.

rule Forgive when Delinquent {                         -- Unchanged. Sets every account below 0 to 0, inside the request's transaction.
    balance = 0
}

rule OpenClearedEpisode                                -- Unchanged. Creates the one flag once Forgive has set the balance to 0.
    when (Cleared where not exists OpenDelinquencyFlag for this) {
    DelinquencyFlag from { account: this, note: "cleared" }
}

-- rule OpenDelinquencyEpisode is removed.
```

The message for case 1, following Proposal 3, with the two fixes filled in:

```
[V38] An Account where balance < 0, and that has no OpenDelinquencyFlag, gets a 'DelinquencyFlag'
from two rules. 'OpenDelinquencyEpisode' creates one for the Account. 'Forgive' sets the balance
to 0, which makes the Account a Cleared, and 'OpenClearedEpisode' then creates another for the same Account.
'never (Account where count(OpenDelinquencyFlag where account == this) > 1)' allows an Account
at most one OpenDelinquencyFlag.
Each of the two creating rules checks that the Account has no OpenDelinquencyFlag. Both rules check
the same Account before either rule creates its flag, so both checks pass, and each rule creates a flag.
The spec does not say which of the two rules creates the flag.
Say which one:
  for 'OpenDelinquencyEpisode' to create the flag, make 'Forgive' run after the request's transaction:
    'rule Forgive when Delinquent after commit, Hourly'. 'OpenDelinquencyEpisode' then creates its flag
    first, and when 'Forgive' sets the balance to 0, 'OpenClearedEpisode' finds that flag and does not fire.
    'Hourly' runs 'Forgive' again each hour for an Account a lost firing missed.
  for 'OpenClearedEpisode' to create the flag, keep 'OpenDelinquencyEpisode' from firing for an Account
    that 'Forgive' sets to 0. 'Forgive' fires for every Account that 'OpenDelinquencyEpisode' fires for,
    so remove 'OpenDelinquencyEpisode'.
The conditions involved:
  line 7:  shape Cleared = Account where balance >= 0
  line 9:  rule Forgive when Delinquent
  line 10:     balance = 0
  line 14: rule OpenClearedEpisode when (Cleared where not exists OpenDelinquencyFlag for this)
  line 28: shape Delinquent = Account where balance < 0
  line 32: rule OpenDelinquencyEpisode when (Delinquent where not exists OpenDelinquencyFlag for this)
  line 36: never (Account where count(OpenDelinquencyFlag where account == this) > 1)
```

When `Forgive` fires for only some of the accounts that `OpenDelinquencyEpisode` fires for, the second fix is a narrowed condition after all: "add 'and not (<the condition of Forgive>)' to the condition of 'OpenDelinquencyEpisode'". `OpenDelinquencyEpisode` then flags the accounts that `Forgive` leaves alone, and `OpenClearedEpisode` flags the ones `Forgive` sets to 0.

Recommendation: yes, offer both fixes, as the draft does. Each fix states a business fact: whether a forgiven account carries the flag "opened" or the flag "cleared".

**If we do it**

- Pro: the author can choose either rule to win, as in the spec of section 4.
- Pro: the first fix is spelled so that the spec compiles. Today's message offers `after commit` without a schedule, which V4 refuses (`75-a-rule-between-two-creations-after-commit-refused.velle`).
- Pro: the second fix never suggests a condition that V39 would refuse, because the compiler checks the narrowed condition first.
- Con: the first fix changes when `Forgive` takes effect. Between the request's transaction and the run of `Forgive`, the account is stored below 0 with its flag, and a read in that moment sees the account below 0. The message says only that `Forgive` runs after the transaction. The author must judge whether that delay matters to the business.
- Con: the message grows by four lines over the drafts of D3.
- Con: the claim that `OpenClearedEpisode` finds the flag and does not fire is argued from `checks.md` V38. No test runs the requests yet, and the work items include one.

**If we don't**, and the message offers only the fix that removes or narrows `OpenDelinquencyEpisode`:

- Pro: every fix the message offers is a change to a condition or a removal, as in D3, and no fix changes when a rule runs.
- Con: an author who wants the flag "opened" on a forgiven account gets no help from the message, and must find `after commit, Hourly` alone.

#### Proposed changes

- For a rule that takes a record into a creating rule's condition, the message of D2's error offers the two fixes above, and `OneRecordLimitCheck.kt` asks V39's question of a narrowed condition before offering the narrowing (`compiler/src/main/kotlin/velle/validation/OneRecordLimitCheck.kt`; `wiki/Normative/checks.md` V38).
- The fix `after commit` in today's message is spelled with a backup schedule, `after commit, Hourly`.
- `compiler/src/test/resources/diagnostics/V38-a-rule-between-two-creations.velle` pins the new message, and `wiki/Normative/diagnostics.md` is regenerated.

**Decided:** yes, the message offers both fixes (Dave, 2026-12-07: "D4: yes").

## 6. The build

Every decision is decided. This section gathers the proposed changes of D1, of D2's Option B, of D3, and of D4, in the order the build makes them. Dave reads this section before the build starts.

One point is the build's to settle, and the build reports the choice. Option B left case 1 two ways: keep `canTakeARecordInto` and `Replay.ofEntering`, or leave case 1 to the running system. D4 keeps case 1 checked by the compiler, so `canTakeARecordInto` stays. The plan below deletes `Replay.ofEntering` all the same. The compiler refuses case 1 when the solver shows that a rule chosen with a creating rule can take the record into a second creating rule's condition, and advises where the solver cannot tell. An error then never rests on a record the compiler built and ran, which closes OQ280. If deleting the run makes the compiler refuse a checked-in spec that never collides, the build stops and brings the case back to Dave in this file.

### Code

1. D1: the compiler refuses a creating rule that can never fire without a second creating rule firing for the same record under a limit of one record. The message names both rules and the limit, follows Proposal 3 of D3, and offers one fix for each rule. The build puts the check beside V41 or in a check of its own, whichever reads more easily, and names the place in `checks.md` (`compiler/src/main/kotlin/velle/validation/`).
2. D2: V38 is rewritten to decide from the conditions. The compiler asks the solver whether both creating rules can be chosen for one record at one commit, the question V15 asks through `canCoFire`, and refuses the spec when they can. Where the solver cannot tell, the compiler gives an advisory instead of saying nothing (`compiler/src/main/kotlin/velle/validation/OneRecordLimitCheck.kt`).
3. D2 and D4: for a rule that takes a record into a creating rule's condition, the compiler asks `canTakeARecordInto` and decides from the answer, without running the rules. `Replay.ofEntering` is deleted.
4. D3: the message follows the order of D3 and Proposal 3. The accounts that are the problem are printed as one condition. A test that reads other records is printed by the fixed patterns of Proposal 2, `not exists X for this` as "has no X", `exists X for this` as "has an X", and the limit as "at most one X", and any other test is printed as the author wrote the test. The message lists every condition involved, each with its line.
5. D3: each fix for two overlapping rules adds to one rule's condition the negation of the part of the other rule's condition that differs.
6. D4: for a rule that takes a record into a creating rule's condition, the message offers `after commit, Hourly` on that rule, and the narrowing of the other creating rule by the negation of that rule's condition. The compiler asks V39's question of the narrowed condition first, and offers the removal of the rule when no record meets the narrowed condition.

### Tests and diagnostic specs

7. `compiler/src/test/kotlin/velle/RulesKeepOneRecordLimitTest.kt` pins the new messages, the advisory where the solver cannot tell, and that the narrowed specs compile.
8. The three diagnostic specs `compiler/src/test/resources/diagnostics/V38-*.velle` pin the new messages. `V38-two-rules-break-the-limit.velle` moves to D1's check. A diagnostic spec for the partial overlap of section 4 is added. `wiki/Normative/diagnostics.md` is regenerated by `DiagnosticCatalogTest`.
9. The tests of the work items below that pin a runtime claim: that `OpenDelinquencyEpisode` in `V38-two-rules-break-the-limit.velle` can never take effect, that no sequence of requests sets off both rules in cases 2 and 3, and that `75-a-rule-between-two-creations-after-commit-hourly-workaround.velle` leaves one flag, "opened".

### Wiki

10. `wiki/Normative/checks.md`: V38 describes the rewritten check, with the advisory, the fixes, and no run of the rules. D1's case is described where the build puts the check, and V41's sentence that leaves the case to V38 is removed.
11. `wiki/Reference/Reference-21-never.md`, "What the compiler checks", describes the rewritten check for an author and shows the message for the spec of section 4 as an example.
12. `wiki/Normative/singular_references.md` describes V38 as rewritten.
13. `wiki/Implementation/Calling-the-solver.md` and `wiki/Implementation/Translation-for-the-solver.md` lose what they say of `Replay.ofEntering` and describe the questions V38 now asks the solver.

### Survey specs and working documents

14. The survey specs numbered 75 under `working-docs/examples/survey/` are rewritten by `tools/work survey --replace` to what the compiler says after the build.
15. OQ279 and OQ280 move to the settled table as closed by this OQ, with OQ322.

## 7. Work items

- [x] Check in the partial-overlap spec of section 4 as a survey file, and pin what the compiler says of the spec today: `75-two-creating-rules-partial-overlap-refused.velle`.
- [x] Make the worktree for this OQ's survey specs with `tools/work worktree oq322`.
- [x] Check in a spec for D2's case 1. The diagnostic spec `V38-a-rule-between-two-creations.velle` is that spec already.
- [x] Check in a survey spec for D2's case 2: `75-two-creating-rules-never-chosen-together-refused.velle`.
- [x] Check in a survey spec for D2's case 3: `75-two-creating-rules-overlap-no-request-reaches-refused.velle`.
- [x] Pin with a test that `OpenDelinquencyEpisode` in `compiler/src/test/resources/diagnostics/V38-two-rules-break-the-limit.velle` can never take effect: `SingularProofCreationGuardTest`, "the pair spec's two rules are refused, and run all the same the balance report is refused naming the never", and the message's own line, pinned by `RulesKeepOneRecordLimitTest`.
- [x] Pin with a test that no sequence of requests sets off both creating rules for one account in the specs of D2's cases 2 and 3. Not written: D2 decided that the compiler refuses those specs, and that the author answers the error by narrowing one rule, so the claim no longer decides anything.
- [x] Propose the spelling that silences Option C's advisory, or show that no author needs one. Section 4, "The spec has no valid reading", shows that no author needs one.
- [x] Pin with a test that the narrowed specs compile under Option B: `RulesKeepOneRecordLimitTest`, "each fix the message offers for two partly overlapping rules is accepted". The part about running the same requests to the same results was not written, for the reason given in the item above.
- [x] Get Dave's answer to D2.
- [x] Check whether a condition such as `Watched where not (balance < 10)` compiles today, and pin the answer with a survey spec: `75-two-creating-rules-partial-overlap-flaglow-wins-workaround.velle` and `75-two-creating-rules-partial-overlap-flagwatched-wins-workaround.velle`.
- [x] Work out the fix that D3's message offers for case 1, and write the message out in full: D4.
- [x] Pin with a test that, with `Forgive` behind `after commit, Hourly`, an account committed at -5 ends with one flag, the flag "opened", and a balance of 0: `SingularProofCreationGuardTest`, "with Forgive behind the commit, as the message offers, an account at -5 is kept with the one flag 'opened' and is forgiven to 0", in both firing orders.
- [x] Get Dave's answer to D4.
- [x] Build the plan of section 6: the code, the tests, the diagnostic specs, and the wiki, committed on the branch `oq322`.
- [x] Draft D3's message for the specs of cases 2 and 3. The build prints them: each has the shape of the message for the spec of section 4, with the fixes `add 'and not opened' to the condition of 'FlagEscalated'` and `add 'and not escalated' to the condition of 'FlagOpened'` for case 2.
- [x] Get Dave's answer to D3.
