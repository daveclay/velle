# Singular references

How a Velle spec reads "*the* one instance for this subject" — the `(Shape for expr)` query form — and exactly when that claim is legal. Companion to [Reference §10](Reference-10-Predicate-expressions) (`## Predicate expressions`, the `for`-query rule) and [§20](Reference-20-State-change-patterns) ("Episodes as data"); diagnostics referenced here are [`checks.md`](checks) [V12](checks#v12--singular-reference-proofs)/[V13](checks#v13--ambiguity-is-a-connected-diagnostic).

## The forms

There are exactly three ways to use a single matching instance as a value:

```
(Shape for expr)                       -- the singular query: proof-gated
(Shape where key == expr)              -- the key filter: one record by a declared key (Reference §21, "Keys")
latest(Shape where field == expr)      -- ordered selection: the general fallback
first(Shape where field == expr)
```

- **`(Shape where key == expr)`** is one record or absent when the filter names every field of a key of `Shape` with `==` and compares each with a value that is present ([Reference §10, "Reading the one related record"](Reference-10-Predicate-expressions#reading-the-one-related-record); check [V36](checks#v36--a-filter-over-a-key-is-one-record)). The key is the proof, declared on the shape.

- **`(Shape for expr)`** says there is at most one matching record. It matches by type: the one to-one field of `Shape` whose type matches `expr`'s type is the field compared. It is legal only when exactly one field type-matches (otherwise [V13](checks#v13--ambiguity-is-a-connected-diagnostic), and the `where`-filtered form is the fix). When `Shape` is a refinement, the spec must also declare that there is at most one, with a constraint (otherwise [V12](checks#v12--singular-reference-proofs), and `latest` or `first` is the fix). The read says at most one, not one: when no record matches, the read is absent, as `latest`/`first` and the key filter are.
- **`latest(...)`/`first(...)`** say nothing about how many records match. They pick one by order, and the order is named with `by`. Whenever the spec does not say there is at most one, this is the spelling to write.

One spelling that is **not** a value: a bare parenthesized filter, `(Shape where field == expr)`, standing alone. `Shape where ...` is Velle's set-denotation — what you write inside `exists (...)`, `count(...)`, `latest(...)` — and a set expression can't stand in element position; nothing in it says "there is one." Wrap it in a selector (`latest(...)`) or, where the proof holds, use the `for` form.

## Base shapes: the to-one proof

For a base shape, at-most-one usually comes from the relationship itself — the target is to-one from the other side, or the spec proves at most one instance can reference the subject:

```
(BatchSubmission for batch)?.submittedOn     -- one submission per batch, proven
```

A key on the reference field, `batch: one Batch unique` on `BatchSubmission` ([Reference §21, "Keys"](Reference-21-never#keys)), is the declared form of that proof: the key's `never` refuses a second submission for the batch at the door, so the singular read never finds two.

*(v0 note: base-shape singularity is currently enforced at runtime — a non-singular match fails the evaluation — rather than proven at compile time; a key makes the runtime check unreachable.)*

## Refinements: a constraint says there is at most one

The record read may be a member of a **refinement**. This is the most common use, because "at most one" is usually true of a state and not of a shape: an account has at most one **open** flag, and many flags over the years.

```
shape OpenDelinquencyFlag = DelinquencyFlag where not exists DelinquencyResolution for this

flag: (OpenDelinquencyFlag for this)         -- the one open flag for this account
```

The compiler accepts the read when the spec declares the limit as a constraint ([Reference §21](Reference-21-never)):

```
never (Account where count(OpenDelinquencyFlag where account == this) > 1)
```

The constraint is read in three parts.

- `Account` is the shape of the record after `for`: the shape the field `account` is declared to hold.
- `OpenDelinquencyFlag` is the refinement the read names.
- `account` is the field the read finds its record by, the one field of the flag that takes an account.

`>= 2` in place of `> 1` is accepted. So is the same limit written as a requirement, `Account requires count(OpenDelinquencyFlag where account == this) <= 1`.

The constraint is a constraint on stored records. It is checked at the end of every transaction, and a transaction that would leave an account with two open flags is refused whole. So the read never finds two, whatever the rules of the spec do.

To accept the read, the compiler looks for the constraint and reads no rule. Separately, it rejects rules that it finds opening two flags for one account inside one transaction ([checks.md, V38](checks#v38--the-rules-keep-a-limit-of-one-record)). A spec in which an act can try to open a second flag for an account that already has one is accepted. The act that would open the second flag is refused when the system runs, with a reason that names the constraint.

A read by another field needs its own constraint. With `reviewer: one Member` also on the flag, `(OpenDelinquencyFlag for member)` needs `never (Member where count(OpenDelinquencyFlag where reviewer == this) > 1)`.

These do not earn the read:

- a constraint over a refinement of the shape, such as `never (Delinquent where count(...) > 1)`, since it limits only some accounts;
- a constraint with a further condition beside the count;
- a constraint over an act that is not stored, which refuses an act and says nothing about the flags an account holds;
- a count written another way, such as `count(OpenDelinquencyFlag for this) > 1`.

## Worked example: episodes

The delinquency-episode pattern ([Reference §20](Reference-20-State-change-patterns)), where the read of one record closes the episode:

```
-- an account is delinquent while its balance is negative
shape Delinquent = Account where balance < 0

-- one flag per delinquency episode; a resolution closes its flag
shape DelinquencyFlag {
    account: one Account
    flaggedOn: Date
}

shape DelinquencyResolution {
    flag: one DelinquencyFlag
    resolvedOn: Date
}

-- a flag is "open" while no resolution references it
shape OpenDelinquencyFlag = DelinquencyFlag where not exists DelinquencyResolution for this

-- an account has at most one open flag
never (Account where count(OpenDelinquencyFlag where account == this) > 1)

-- when an account goes delinquent with no open flag, start a new episode
rule OpenDelinquencyEpisode
    when (Delinquent where not exists OpenDelinquencyFlag for this) {
    DelinquencyFlag from { account: this, flaggedOn: today }
}

-- when the account recovers, close the episode by resolving its one open flag
rule CloseDelinquencyEpisode when leaving Delinquent {
    DelinquencyResolution from {
        flag: (OpenDelinquencyFlag for this)      -- ✔ accepted: the constraint says there is at most one
        resolvedOn: today
    }
}
```

The opening rule tests that the account has no open flag before it creates one. The constraint states the same limit for the whole spec, and it is the constraint the compiler reads.

## What's illegal, and the fix

**A refinement with no constraint.** Nothing in the spec says an account has at most one open flag:

```
rule Remind when Reminder {
    Letter from { body: (OpenDelinquencyFlag for account)?.note }
}
-- ✘ V12: "rule 'Remind' reads '(OpenDelinquencyFlag for ...)' as one record, but nothing in the spec says
--   that one 'Account' has at most one 'OpenDelinquencyFlag'"
```

There are two fixes, and the message gives both.

When an account has at most one open flag, say so:

```
never (Account where count(OpenDelinquencyFlag where account == this) > 1)
```

When an account can have several, pick one in the read:

```
shape DelinquencyFlag {
    account: one Account
    note: text
    openedOn: timestamp on create
}

rule Remind when Reminder {
    Letter from { body: latest(OpenDelinquencyFlag for account by openedOn, note)?.note }
}
```

Two flags created in one transaction carry the same `timestamp on create` ([Reference §10](Reference-10-Predicate-expressions)), so `by openedOn` alone does not tell them apart. Name a second property after it.

**A base shape with many per record.** Flags accumulate across episodes by design:

```
flag: (DelinquencyFlag for this)                      -- ✘ finds every flag the account ever had
flag: latest(DelinquencyFlag for this by flaggedOn)   -- ✔ picks one
```

**The bare filter as a value.**

```
flag: (OpenDelinquencyFlag where account == this)     -- ✘ not a value: a set expression (V36), unless `account` is a key
flag: (OpenDelinquencyFlag for this)                  -- ✔ where a constraint says there is at most one
flag: latest(OpenDelinquencyFlag where account == this)  -- ✔ always, with `by` naming the order
```

With `account: one Account unique` on `DelinquencyFlag` the first line is legal: the filter names the key, so it is one flag or absent ([Reference §21, "Keys"](Reference-21-never#keys)).

**An act that is not stored as the subject.** `(TransientShape for x)` is illegal everywhere outside the act's own transaction — an act that is not stored is not kept after its commit, so there is no instance to select (check [V17](checks#v17--transient-isolation); [Reference §4, "Acts that are not stored"](Reference-04-State-and-commits#acts-that-are-not-stored-act)). Read the durable outcomes its rules produced instead.

## `exists` needs no constraint

The same refinements work after `exists` with no constraint at all, since `exists` does not care how many there are:

```
not exists OpenDelinquencyFlag for this
```

Only a read of one record needs the spec to say there is at most one.
