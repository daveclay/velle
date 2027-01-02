# 17. Schedule triggers (`on <schedule>`)

Most rules fire when a commit changes the data. Some business rules are about time: "chase overdue invoices daily." Nothing in Velle runs just because time has passed. To run a rule on a cadence, you name a schedule in its `on` clause. This page shows how to write that clause, what a scheduled rule can remember, and when to prefer it.

"Remind the customer about each overdue invoice daily, but not more than once every three days." Shortened from `RemindOverdue` in `examples/billing/billing.velle`:

```
rule RemindOverdue
    when (OverdueInvoice where
          not exists (Reminder where invoice == this and sentOn > today - 3 days))
    on Daily {
    Reminder from { invoice: this, sentOn: today }
}
```

- `on Daily` runs the rule at each run of `Daily`.
- `OverdueInvoice` is a refinement that reads `today`. Only a scheduled rule can notice an invoice becoming overdue by the calendar, because no commit happens when a day passes.
- `not exists (Reminder ...)` is how the rule remembers it already sent a reminder: the record it creates is its memory.
- The rule fires once per matching invoice, each in its own transaction ([§16](Reference-16-Sweeps)).

## Writing the `on` clause

`on` takes comma-separated triggers, each firing the rule on its own:

- `on Daily`: at each run of the schedule.
- `on commit, Daily`: the moment a record enters the condition, and again at each run.
- `after commit, Hourly`: right after the triggering commit, in its own transaction, and again each hour ([§18](Reference-18-Run-once-guards)).

`on` versus `after` matters only for `commit`, the only trigger that can share the triggering transaction ([§11, "Transactions and `after commit`"](Reference-11-rule-when-on#transactions-and-after-commit)). A schedule's firings always start their own transactions.

`Daily`, `Hourly`, and `Nightly` are names, not built-in intervals. Velle does not define schedules; the engineer sets up cadence and timezone in whatever scheduler runs the system.

## What a scheduled rule can see

A scheduled rule sees the data as it is when it runs. It does not know what changed since the last run. Anything it must remember between runs must be a record or field the spec declares, like `Reminder` above.

Each run of the schedule is a commit whose changed value is `today`. Every firing at that run is its own transaction: one invoice's failure undoes neither another invoice's reminder nor another rule's firing. What a firing creates triggers further rules inside that firing's transaction.

## Commit or schedule: a business choice

A member's balance goes negative at 09:00 and recovers at 17:00. With `when Delinquent` on commit, suspension fires at 09:00 and restoration at 17:00: service was off for eight hours. With `on Nightly`, the night's run sees a positive balance and the dip never mattered. Neither is wrong. A commit-triggered rule reacts to every change; a scheduled rule reacts to what is still true when it runs.

## What Velle records about a tick

Velle keeps one thing about a tick: the moment each schedule last ran. The next tick of the same schedule replaces it, so there is one moment per schedule, however often the schedule runs.

A tick is not a record. No shape holds it, and a spec cannot read it in a rule, a derived property, or a query. Velle reads the moment itself, to know when a schedule last ran, which a `when leaving` rule on a schedule needs ([§13](Reference-13-Exit-triggers)): a record that left between two runs is noticed at the second run, even when the system was restarted between them, and every copy of a system over one store agrees on the previous run. An engineer reads the moment from the running system and over the API ([Act API, "Ticking a schedule"](Act-API#ticking-a-schedule)).

To keep a record of every run, write a rule on the schedule that creates one. `examples/pharmacy/pharmacy.velle` writes down the stock of every controlled drug each month:

```
shape ControlledInventorySnapshot {
    drug: one Drug
    onHand: integer
    takenOn: Date
}

rule SnapshotControlled when Controlled on Monthly {
    ControlledInventorySnapshot from { drug: this, onHand: onHand, takenOn: today }
}
```

- `SnapshotControlled` fires once for every controlled drug each time `Monthly` runs.
- Each firing creates one `ControlledInventorySnapshot` dated `today`. These records are the spec's own: they accumulate, and a rule or a query reads them like any other record.

## What the compiler checks

- **It rejects** a rule whose condition reads `today` but has no schedule in `on`, because the rule could never fire ([checks.md, V3](checks#v3--unfireable-rule)).
- **It rejects** a schedule trigger, or `after commit`, on a rule whose subject is an act that is not stored, which is gone when the schedule runs ([§4, "Acts that are not stored"](Reference-04-State-and-commits#acts-that-are-not-stored-act); [checks.md, V17](checks#v17--transient-isolation)).
