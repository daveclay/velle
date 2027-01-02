# 11. `rule ... when ... on ...`

A rule is how a Velle spec says "when this is true, do that." Everything a system does in response to its data is written as a rule: send a receipt when an invoice is paid, suspend a member when a balance goes negative, sync a signup to the CRM. There is no `if`, no event handler, and no function to call. A rule names a condition and the effects that follow, and the compiler works out which commits can make the condition true.

After reading this page you can write a rule header, say whether a rule reacts to a change or re-checks on a schedule, say when a rule fires a second time for the same record, decide whether its effects belong inside the triggering transaction or after it, and recognize the compile errors a rule can draw.

## The header

```
rule <name> when [leaving] <condition> [on|after <trigger>, ...] { <effects> }
```

```
rule SendReceipt when SettledInvoice {
    Receipt for invoice sentOn: now
}
```

- `when <condition>` names a [refinement](Reference-08-Refinements). The rule fires for a record that *enters* the refinement: it was not a member before the commit and is one after it. `when leaving` is the mirror, a record that stops being a member ([§13](Reference-13-Exit-triggers)).
- `on <trigger>` names what prompts the rule to look. `on commit` means any commit that can affect the condition, and is the default when the clause is omitted. A schedule name such as `on Daily` means the rule looks at every tick of that schedule ([§17](Reference-17-Schedule-triggers)). Both can be listed: `on commit, Daily`.
- `after commit` instead of `on commit` runs the effects in a new transaction after the triggering one has been saved. See "Transactions and `after commit`" below.
- The body is one or more effects: create a record, assign a field ([§12](Reference-12-Assignment)), or order effects with `then` ([§15](Reference-15-then)).

A rule fires exactly once for each record that newly satisfies its condition. Which records those are depends on the trigger:

- From `on commit`, the rule fires for each record whose membership flipped at that commit.
- From a schedule, the rule fires at the tick for every record that is *currently* a member. The tick re-checks the condition, it does not watch for a change. That is why a scheduled rule usually needs a condition that becomes false once the rule has run, such as `not exists Reminder for this`. A scheduled rule remembers nothing between ticks, so "already handled" has to be stored as data ([§17](Reference-17-Schedule-triggers), [§18](Reference-18-Run-once-guards)).

The header says nothing about how the change is detected. Whether the generated system checks at write time, listens to an event stream, or keeps an index is not part of the rule's meaning.

## The compiler finds the triggering commits for you

A Velle system never does anything on its own. It reacts only to external events: an act being committed, or a schedule ticking. A tick is just a commit whose changed value is `today`.

A rule's condition can be a refinement over data that no act mentions directly, such as `Delinquent = Member where balance < 0`. You do not say which commits can make a member delinquent. The compiler knows every rule that assigns `balance` and every act that feeds those rules ([§12](Reference-12-Assignment)), so it derives the full set of commits that can fire the rule. If next year someone adds a new rule that writes `balance`, the trigger set grows without any edit to the delinquency rule, because the business condition did not change.

Two things follow:

- **A rule nothing can fire is a compile error.** If no commit in the spec, and no schedule in the rule's `on` clause, can make a record enter the condition, the compiler rejects the rule ([checks.md, V3](checks#v3--unfireable-rule)). The common case is time. `OverdueInvoice = Invoice where due < today` depends on `today`, and no act changes `today`. A rule `when OverdueInvoice` with no schedule fires for an invoice created already overdue, but never for one that ages into overdue. The error says so and asks for a schedule in `on`.
- **"When does this run?" has an answer the compiler can print.** Forward: if this commit lands, these rules may fire. Backward: this rule fires as a consequence of withdrawals, deposits, and the daily tick ([checks.md, A3](checks#a3--impact-analysis-surfaces)).

## Entering and leaving happen at a commit

"Newly satisfies" is defined per commit. A commit is a discrete moment with a before-state and an after-state, and `when Delinquent` means "the commit at which this member went from not delinquent to delinquent." Consequences:

- **Re-entry fires again.** A member who recovers and goes delinquent again in September enters `Delinquent` a second time, so the rule fires a second time. You need no extra machinery to react once per occurrence. A [run-once guard](Reference-18-Run-once-guards) is for surviving a transaction boundary or a schedule, not for entry itself.
- **A rule on an act fires once per act.** `when CorrectEmail` fires once for each `CorrectEmail` committed. It is never re-checked by a tick, so no scheduled sweep can apply an old correction twice.
- **Aging is an entry too.** With `on commit, Daily`, an invoice whose due date passes at the daily tick enters `OverdueInvoice` at that tick, exactly as it would enter at a payment-reversal commit.

## When a rule fires again

A rule can fire more than once for the same record, and a rule's body can set off further firings. This section lists each way that happens, says which ones Velle allows, and shows the error for each one the compiler refuses. Every example here is checked by `compiler/src/test/kotlin/velle/rules/RuleFiresAgainTest.kt`, except the delete, which is checked by `compiler/src/test/resources/diagnostics/V25-delete-guard-evidence.velle`.

The short answer: a rule's body never makes the rule fire again for the record the rule just handled. The rule fires again only when a schedule ticks, or when a record enters the condition anew. A record enters anew when the record left the condition and came back, or when the record is a *different* one, which the body created or changed.

### Allowed: the body changes its own record, and the record stays in the condition

```
shape Member as act {
    name: text
    balance: decimal initially 0
    flaggedOn: DateTime?
}

shape Entry as act {
    member: one Member
    amount: decimal
}

shape DelinquencyNotice {
    member: one Member
}

shape Delinquent = Member where balance < 0

rule Post when Entry {
    member.balance = member.balance + amount
}

rule FlagDelinquent when Delinquent {
    this.flaggedOn = now
    DelinquencyNotice from { member: this }
}
```

Take a member named Ada with a balance of 0. An `Entry` of -50 takes Ada's balance below zero, so Ada enters `Delinquent` and `FlagDelinquent` fires once. The body sets `flaggedOn` on Ada and creates one `DelinquencyNotice`. Ada is still delinquent after the body runs, but the rule does not fire again. The rule fires for a record that *enters* the condition, and Ada was already a member before the body's commit, so the body's commit is not an entry.

A second `Entry` of -20 leaves Ada delinquent. Ada was a member before that commit and is a member after the commit, so again nothing enters, and no second notice is created.

### Allowed: the record leaves the condition and comes back

Take the same spec. Ada's balance goes to -50, then an `Entry` of 80 brings the balance to 30, and then an `Entry` of -40 brings the balance to -10. Ada left `Delinquent` at the second entry and entered again at the third, so `FlagDelinquent` fires a second time and creates a second `DelinquencyNotice`. Each time a record enters the condition is a new occurrence, and the rule reacts to each one. You need nothing extra to get this behaviour.

### Allowed: a chain of rules over different conditions

```
shape Order as act {
    total: decimal
}

shape Invoice {
    order: one Order
}

shape Receipt {
    invoice: one Invoice
}

rule Bill when Order {
    Invoice from { order: this }
}

rule SendReceipt when Invoice {
    Receipt from { invoice: this }
}
```

An `Order` fires `Bill`, which creates an `Invoice`. The new `Invoice` fires `SendReceipt`, which creates a `Receipt`. Creating a `Receipt` fires nothing, so the chain stops. One order produces one invoice and one receipt. A chain is always allowed when no rule in the chain leads back to a rule earlier in the chain.

### Allowed: a scheduled rule with no guard fires at every tick

```
shape Invoice as act {
    due: Date
}

shape Nag {
    invoice: one Invoice
    sentOn: Date
}

shape Overdue = Invoice where due < today

rule SendNag when Overdue on Daily {
    Nag from { invoice: this, sentOn: today }
}
```

A schedule does not wait for a record to enter the condition. At each tick of `Daily`, the rule fires for every invoice that is overdue at that moment ([§17](Reference-17-Schedule-triggers)). An invoice that stays overdue for two days gets two `Nag` records. That is the meaning of this spec, and the compiler accepts the spec, because the condition says nothing about what was already sent.

### Allowed: a scheduled rule whose body takes its record out of the condition

```
shape Invoice as act {
    due: Date
}

shape Reminder {
    invoice: one Invoice
    sentOn: Date
}

shape Unreminded = Invoice where due < today and not exists (Reminder where invoice == this)

rule Remind when Unreminded on Daily {
    Reminder from { invoice: this, sentOn: today }
}
```

This is the spec to write when each overdue invoice should get one reminder. The condition includes `not exists (Reminder where invoice == this)`, and the body creates that `Reminder`. After the first tick the invoice is no longer in `Unreminded`, so the next tick passes the invoice by. The invoice gets one reminder however many days pass. A condition part like this, which the body makes false, is called a [run-once guard](Reference-18-Run-once-guards).

### Refused: a guard that the body never makes false

```
shape Invoice as act {
    due: Date
}

shape Reminder {
    invoice: one Invoice
    sentOn: Date
}

shape Note {
    invoice: one Invoice
}

shape Unreminded = Invoice where due < today and not exists (Reminder where invoice == this)

rule Remind when Unreminded on Daily {
    Note from { invoice: this }
}
```

The condition waits for a `Reminder`, but the body creates a `Note`. The invoice stays in `Unreminded` after the body runs, so the rule would fire for the same invoice at every tick. The author wrote a guard, which says the rule is meant to run once, and the body defeats the guard. The compiler refuses the rule:

```
[V2] rule 'Remind' never leaves its trigger state, so it would fire again for the same record: for example an Invoice with due 1969-12-31 at 1970-01-01T00:00:00Z still meets its condition after the body runs; make the body change what its condition reads so the condition becomes false, for example by creating the record a 'not exists' waits for or by setting the field the condition tests (Reference §18)
```

The compiler asks this of every rule that runs on a schedule or `after commit` and whose condition has a part written with `not`. The fix is to create the record the guard waits for, as the previous example does ([checks.md, V2](checks#v2--disarm-proof)). The `SendNag` rule above has no part written with `not`, so the compiler does not ask the question of `SendNag`.

### Refused: the body creates a record that meets the rule's own condition

```
shape Ticket as act {
    title: text
}

rule Copy when Ticket {
    Ticket from { title: title }
}
```

Each `Ticket` fires `Copy`, which creates a new `Ticket`, which fires `Copy` again, without end. The compiler refuses the rule:

```
[V16] rule 'Copy' fires from what it creates itself, round and round, and never makes its own condition false; guard it so it fires once per record (Reference §18)
```

### Refused: two rules that each create the other's trigger

```
shape Ping as act {
    note: text
    fromReply: boolean initially false
}

shape Pong {
    ping: one Ping
}

shape OriginalPing = Ping where not fromReply

rule Reply when Ping {
    Pong from { ping: this }
}

rule ReReply when (Pong where ping is OriginalPing) {
    Ping from { note: "again", fromReply: true }
}
```

`Reply` creates a `Pong` for each `Ping`, and `ReReply` creates a `Ping` for a `Pong`. The two rules form a loop. The compiler draws a map of which rule's effects can set off which other rule, and refuses a loop on that map unless some rule in the loop takes its own record out of its own condition when the rule fires:

```
[V16] rules 'Reply' and 'ReReply' each fire from what the other creates, round and round, and neither makes its own condition false; guard one of them so it fires once per record (Reference §18)
```

The data in this spec would actually stop the loop after one round, because `ReReply` answers only an original ping and the ping that `ReReply` creates is marked `fromReply: true`. The compiler does not follow field values around a loop, so the compiler refuses the spec anyway. Write the loop out as a chain instead: give the reply its own shape, such as `PingReply`, so that no rule leads back to `Reply` ([checks.md, V16](checks#v16--quiescence-coarse)).

### Refused: a delete that makes a guarded rule fire again

```
shape Account as act { owner: text, balance: decimal initially 0 }
shape Deposit as act { account: one Account, amount: decimal }
shape DepositApplication { deposit: one Deposit? initially required, note: text }
shape UnappliedDeposit = Deposit where not exists DepositApplication for this

rule ApplyDeposit when UnappliedDeposit after commit, Hourly {
    account.balance = account.balance + amount
    DepositApplication from { deposit: this, note: "applied" }
}

act PurgeApplication { application: one DepositApplication }
rule ApplyPurge when PurgeApplication { delete application }
```

`ApplyDeposit` is guarded by the `DepositApplication` the rule creates. Deleting that record puts the deposit back into `UnappliedDeposit`, and the next hourly run would add the deposit to the balance a second time. The compiler refuses the delete. If the business means "undo this application and apply the deposit again", record the reversal as a record of its own instead of deleting the evidence ([§12, "Deletion"](Reference-12-Assignment#deletion-delete); [checks.md, V25](checks#v25--existence-dependency-coarse)).

### Refused: another rule takes the record out and back in, against a `never`

One rule's commit can set off a second rule that takes a record out of a third rule's condition and puts the record back, all in one transaction. The third rule then fires twice for the same record. When a [`never`](Reference-21-never) allows only one of what the third rule creates, the compiler refuses the spec and names every rule on the path. [§21, "What the compiler checks"](Reference-21-never#what-the-compiler-checks) shows the full example.

### A loop that keeps making new records is stopped while the system runs

```
shape Task as act {
    title: text
    previous: one Task?
}

shape LastTask = Task where not exists (Task where previous == this)

rule FollowUp when LastTask {
    Task from { title: "follow up", previous: this }
}
```

`FollowUp` takes its own task out of `LastTask`, because the new task points back at the old one. But the new task is itself a `LastTask`, so `FollowUp` fires for the new task, and so on without end. Each rule in this loop does take its own record out of its condition, so the check described above passes, and the compiler does not catch this loop.

The system stops such a loop. When one transaction nests more than 500 commits deep, the system fails the whole transaction, and nothing the transaction wrote is kept, the act included. Do not rely on that limit. Write each loop so that the loop ends because of what the records say, as in the chain examples above.

## Transactions and `after commit`

A rule's body is **one commit**. Every effect in the body lands, or none does. A body is never half applied. The body's effects are themselves a new commit, and that commit may fire further rules the same way an act's commit does.

By default, an act's commit and every commit its rules produce share one all-or-nothing **transaction**. The word is descriptive, not a keyword. If anything fails anywhere in that set, the whole set rolls back, the act included, and resubmitting the act produces the same commits again. This default is what makes a plain rule reliable. A record's entry into a refinement exists only at the commit that caused it. Afterwards, "was restored" and "was never delinquent" look the same in the data. A rule that fires outside the causing transaction and fails would have nothing to retry from, because the thing that triggered it is not stored anywhere.

What the transaction guarantees, such as snapshot reads, atomic landing, and serialization of conflicting commits, is the [universal-transaction contract](evaluation#the-universal-transaction) in evaluation.md. Delivering it over real storage is the engineer's job, and one serializable database transaction per Velle transaction delivers all of it.

A rule opts out of the shared transaction with `after commit`. Its effects run as a new transaction, entered only after the triggering transaction is durably saved. The act stands even if this rule's firing then fails. A schedule in the same clause is the backup that re-runs anything the gap lost:

```
rule SyncToCrm when UnsyncedSignup after commit, Hourly {
    CrmSync from { signup: this, syncedOn: now }
}
```

Read a header this way: `on commit` means part of the act; `after commit` means follows the act, healed on the stated cadence; `on Nightly` means follows on its own clock.

A transaction boundary arises in three ways:

- **Declared.** The rule says `after commit`.
- **Inherent.** The rule runs on a schedule. A tick is a fresh commit and the originating act's transaction is long gone, so there is no `on` versus `after` distinction for schedules.
- **Forced.** The rule makes an external call, such as charging a card. The call happens in the world, outside any transaction, so the rule cannot share the triggering transaction. Writing such a rule with plain `on commit` is a compile error. The fix is `after commit` with a guard and a backup schedule, or `tolerates loss` on the rule for an effect the business does not mind losing, such as an analytics ping ([§19](Reference-19-Self-referential-folds-and-tolerates)).

Boundaries nest. An `after commit` rule's own consequences share *its* transaction by default. A chain of rules is therefore a tree of transactions, each subtree all-or-nothing, with each boundary's guard and backup healing the gap above it.

**The compiler checks that a boundary and its guard go together, both ways** ([checks.md, V4](checks#v4--boundaryapparatus-both-ways)). An `after commit` rule without a [run-once guard](Reference-18-Run-once-guards) and a backup schedule is rejected: its firing can be lost at the boundary and nothing would find it again. A guard and backup schedule on a plain `on commit` rule is also rejected: inside a transaction there is no gap to lose a firing in, so the guard protects nothing.

## Reading who committed the act

A rule that runs inside an act's transaction may read who committed the act, the [actor](GLOSSARY#acts-and-the-trust-boundary) ([§22](Reference-22-Open-unresolved), "The actor"). When the rule's subject is the act itself, `actor` is already in scope. When the subject is a record the transaction produced, the rule names the actor with a `by` clause in its header:

```
rule LogQuarantine when Quarantine by Staff? { ... }
```

The compiler types the clause by which commits can reach the rule ([checks.md, V31](checks#v31--a-rules-actor-typed-by-reachability)). If some path to the trigger starts at a tick, an `after commit` rule, or an act without a `by` clause, no actor is present on that path, and the clause must be optional (`by Staff?`).

An `after commit` or scheduled rule may not declare `by`, because it fires when nobody is asking. It reads the actor a durable act stored instead, as `this.actor` when the act is its subject or `this.request.actor` through a reference. That value is the same whether the prompt firing or the backup firing ran.

## Calling out to the world: commit the intent first

No system can call a card processor and be guaranteed that the record of the attempt also lands in the database. The call and the record live in different worlds. Velle does not try to make that atomic. Instead, the idiom is ordering: **commit the intent before the effect.**

```
shape ChargeIntent {
    order: one Order
    requestedOn: DateTime initially now
}

shape ChargeResolution {
    intent: one ChargeIntent
    resolvedOn: DateTime
}

shape UnchargedOrder   = Order where not exists ChargeIntent for this
shape UnresolvedCharge = ChargeIntent where not exists ChargeResolution for this

rule RecordChargeIntent when UnchargedOrder {         -- pure data — durable before any call
    ChargeIntent from { order: this }
}

rule ResolveCharge when UnresolvedCharge after commit, Hourly {
    -- the processor interaction happens here; what it learns lands as the resolving fact
    ChargeResolution from { intent: this, resolvedOn: now }
}
```

Line by line:

- `ChargeIntent` records that a charge is wanted. `RecordChargeIntent` creates it inside the order's transaction, so it is saved before any call goes out.
- `UnresolvedCharge` is an intent with no outcome yet. That is honest state: a charge may have gone out, and its result is unknown.
- `ResolveCharge` runs `after commit`, makes the call, and records what it learned. If the process crashes between the call and the record, the intent still stands, and the hourly backup revisits it.

What the backup does with an unresolved intent is a business decision: ask the processor what became of this attempt, record the outcome, or reverse the charge. Recognizing your attempt among the processor's records needs an identity the data already carries, the intent's `id` or a generated key such as `processorKey: text initially randomUUID` ([§5](Reference-05-Scalars)).

A retry budget is memory across transactions, so it is data too. Create a record for each try, such as `ResolutionAttempt`, write the failure outcomes as refinements, guard the retry with `count(ResolutionAttempt for this) < 3`, and let a separate rule react to the exhausted state.

## Firing order is never specified

When one commit matches several rules, the generated system may fire them in any order, or at the same time. Where one rule's effect feeds another's condition, the data flow orders them ([§15](Reference-15-then)). Where it does not, the result must be the same in every order. A spec whose outcome depends on an unstated order is rejected, naming the rules involved ([checks.md, V15](checks#v15--confluence-coarse)). Two rules that write the same field in one transaction are the one-writer error ([§12](Reference-12-Assignment), [checks.md, V1](checks#v1--one-writer-disjointness)).

## Related pages

- [§13 Exit triggers](Reference-13-Exit-triggers), for `when leaving` and `when deleted`.
- [§15 then](Reference-15-then), for ordering effects within a body.
- [§16 Sweeps](Reference-16-Sweeps) and [§17 Schedule triggers](Reference-17-Schedule-triggers), for how a scheduled rule runs once per matching record.
- [§18 Run-once guards](Reference-18-Run-once-guards), for the guard and backup an `after commit` rule needs.
- [§19 Self-referential folds and tolerates](Reference-19-Self-referential-folds-and-tolerates), for `tolerates loss` and `tolerates contention`, the two clauses a rule header may carry.
