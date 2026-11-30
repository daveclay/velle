# 18. Run-once guards

Some rules must do their work exactly once per record, even if the system crashes midway: a deposit must land on the balance once, never twice and never zero times. In Velle that protection is not a keyword. It is a condition in the rule's `when` clause that becomes false once the body has run. That condition is a *guard*, and the record or field that makes it false is evidence the work was done. This page shows when a rule needs one, how to write it, and what the compiler checks.

## When a rule needs a guard

A rule that fires `on commit` runs inside the triggering commit's transaction ([§11, "Transactions and `after commit`"](Reference-11-rule-when-on#transactions-and-after-commit)). It fires exactly once and cannot be lost, so it needs no guard. A guard is needed in two cases:

- The rule has `after commit`. Its firing is a separate transaction, started after the triggering one finishes. It could be lost in the gap, so the unfinished work must be findable later.
- The rule runs on a [schedule](Reference-17-Schedule-triggers). It sees only current data, so "already handled" must be stored where it can read it.

A rule in either case that does no harm when it fires again needs no guard. "Every night, recompute each member's engagement score," from `examples/membership/membership.velle`:

```
rule ScoreEngagement when Member on Nightly {
    this.engagementScore = count(visits)
}
```

The second night with no new visit writes the score the field already holds, so firing again changes nothing. A rule like this is not run once; it is run as often as its schedule says, and each run writes what is true that night. A rule whose repeat changes a field the business accepts changing again, such as a count that may run high, needs no guard either when the field says so with `tolerates duplication` ([§19](Reference-19-Self-referential-folds-and-tolerates)). Every other rule that can fire again needs a guard.

## How to write one

"A receipt is emailed as soon as the payment lands, and must not be lost if the system dies right after." From `examples/billing/billing.velle`:

```
shape UnemailedReceipt = Receipt where not exists ReceiptEmail for this

shape ReceiptEmail {
    receipt: one Receipt
    queuedOn: DateTime
}

rule EmailReceipt when UnemailedReceipt after commit, Hourly {
    ReceiptEmail from { receipt: this, queuedOn: now }
}
```

- `UnemailedReceipt` is a named [refinement](Reference-08-Refinements): a receipt with no `ReceiptEmail` record pointing at it. This is the guard.
- `after commit` fires the rule right after the payment commits, in its own transaction.
- `Hourly` reruns it every hour. A receipt whose email was lost is still an `UnemailedReceipt`, so the rerun picks it up; an emailed receipt no longer matches, so the rerun is harmless.
- `ReceiptEmail from { ... }` creates the record that takes the receipt out of `UnemailedReceipt`. The effect and its evidence are one body, and a body is one commit, so they land together or not at all.

The header reads as "immediately, and self-healing hourly."

The evidence can be a stored field instead of a new record. "A deposit lands on the balance exactly once," from `examples/membership/membership.velle`:

```
shape Deposit {
    member: one Member
    amount: decimal
    applied: boolean initially false
}

shape UnappliedDeposit = Deposit where not applied

rule ApplyDeposit when UnappliedDeposit after commit, Hourly {
    member.balance = member.balance + amount
    this.applied = true
}
```

Here the guard is `not applied`, and `this.applied = true` makes it false.

A guard is any condition the body provably makes false. The spellings on this page are examples, not a list the compiler knows: it reads what the body does and asks whether the condition can still hold for the record afterwards. How much the evidence records is your choice. A boolean says *that* it happened. A field `appliedOn: DateTime?` says *when*: the guard becomes `appliedOn is none` and the body sets `this.appliedOn = now`. A record like `ReceiptEmail` can carry anything else worth keeping. A body that deletes the record takes it out of every condition, so it needs no guard of its own.

The evidence must be a record or field the spec declares; Velle keeps no hidden list of firings. An evidence record is an ordinary shape: other rules can trigger on it, and reacting to a failure record (`when FailedCharge`) works like reacting to a success.

## Once per what

The guard's condition decides what "once" means, and that is a business rule, written where a reader can see it:

```
-- identity: the witness correlates 1:1 with the trigger instance
Deposit where not exists DepositApplication for this

-- self: guard state lives on the trigger instance; no join at all
Deposit where not applied

-- chosen key: "once per customer"; the granularity is a product decision
AccountFlag where not exists (FlagNotification where customer == this.customer)

-- chosen key + time window: a rate limit; the guard expires
OverdueInvoice where
    not exists (Reminder where invoice == this and sentOn > today - 3 days)

-- paired apparatus: an episode's correlation is maintained by entry/exit rules
-- ("Counting and timing the episodes", Reference §20)
```

Once per deposit, once per customer ever, at most once every three days: each is a condition over data the spec already holds; there is no shorter spelling. For the last form, where one rule opens an episode and another closes it, see [§20, "Counting and timing the episodes"](Reference-20-State-change-patterns#counting-and-timing-the-episodes).

## What the compiler checks

Each check below applies to every rule that fires `after commit` or on a schedule, whatever its condition looks like. A rule that fires on `leaving` is not asked.

- **It proves** that the body takes the record out of the rule's condition. The compiler asks its solver: the condition held for the record before the body ran; can it still hold afterwards? Every statement of the body reads the record as it was before the body, so `this.marked = ready` after `this.ready = true` stores the old `ready`. Making any one part of the condition false is enough; the other parts are ordinary conditions ([checks.md, V2](checks#v2--disarm-proof)).
- **Otherwise, it proves** that firing the rule again changes nothing. The compiler fires the body twice in a row, at the same moment, with nothing between: the second firing must create no record, delete none, not fail, and leave every stored field as the first firing left it, apart from a field declared `tolerates duplication`. `ScoreEngagement` above passes this way. Such a rule still counts as unguarded for the checks that need a rule to fire once, such as a fold ([§19](Reference-19-Self-referential-folds-and-tolerates)).
- **It rejects** a rule that neither proof covers, with the record it would fire for again and what the second firing changes. A version of `ApplyDeposit` that forgets `this.applied = true` fails with "would fire again for the same record and change it again", naming the deposit ("for example a Deposit with applied false still meets its condition after the body runs") and the balance it adds to again, because it would apply the deposit again every hour. "Each month, write down the balance of every controlled drug" with no guard fails the same way, since each firing creates another snapshot; `examples/pharmacy/pharmacy.velle` writes `SnapshotControlled` over `Controlled where not exists (ControlledInventorySnapshot where drug == this and takenOn == today)`, which the snapshot it creates makes false for the rest of the day. The message names the two ways out: a guard the body makes false, or `tolerates duplication` on the field when the business accepts the repeat. A body the compiler cannot follow, such as a creation inside a `for each`, fails with "may fire again", naming what it could not see through; write the guard over a record the body creates or a field it sets.
- **It rejects** `after commit` on a rule with no backup schedule, because a lost firing could never be retried, and on a `leaving` rule with no guard, because a lost firing could never be found ([checks.md, V4](checks#v4--boundaryapparatus-both-ways)).
- **It checks** that a flag used as evidence has one writing rule, like any stored field ([checks.md, V1](checks#v1--one-writer-disjointness); [§12](Reference-12-Assignment)). A body like `member.balance = member.balance + amount` gets the checks in [§19](Reference-19-Self-referential-folds-and-tolerates).
