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

- **`(Shape for expr)`** claims there is *at most one* matching instance, and the compiler must be able to prove it. It matches by type: the one to-one field of `Shape` whose type matches `expr`'s type is the field compared. It is legal only when exactly one field type-matches (otherwise [V13](checks#v13--ambiguity-is-a-connected-diagnostic) — use the `where`-filtered form) *and* the at-most-one proof holds (otherwise [V12](checks#v12--singular-reference-proofs) — use `latest`/`first`). The claim is at most one, not one: when no instance matches, the read is absent, as `latest`/`first` and the key filter are.
- **`latest(...)`/`first(...)`** make no singularity claim — they select from possibly-many by order (the element shape's `timestamp on create` by default). Whenever the proof doesn't hold, this is the honest spelling.

One spelling that is **not** a value: a bare parenthesized filter, `(Shape where field == expr)`, standing alone. `Shape where ...` is Velle's set-denotation — what you write inside `exists (...)`, `count(...)`, `latest(...)` — and a set expression can't stand in element position; nothing in it says "there is one." Wrap it in a selector (`latest(...)`) or, where the proof holds, use the `for` form.

## Base shapes: the to-one proof

For a base shape, at-most-one usually comes from the relationship itself — the target is to-one from the other side, or the spec proves at most one instance can reference the subject:

```
(BatchSubmission for batch)?.submittedOn     -- one submission per batch, proven
```

A key on the reference field, `batch: one Batch unique` on `BatchSubmission` ([Reference §21, "Keys"](Reference-21-never#keys)), is the declared form of that proof: the key's `never` refuses a second submission for the batch at the door, so the singular read never finds two.

*(v0 note: base-shape singularity is currently enforced at runtime — a non-singular match fails the evaluation — rather than proven at compile time; a key makes the runtime check unreachable.)*

## Refinements: the whole-spec singularity proof

The subject of a singular reference may be a **refinement** — and this is the form's flagship use, because "at most one" is usually a property of a *state*, not a shape: at most one **open** flag per account, while flags across episodes are deliberately many.

```
shape OpenDelinquencyFlag = DelinquencyFlag where not exists DelinquencyResolution for this

flag: (OpenDelinquencyFlag for this)         -- the one open flag for this account
```

The license is an inductive proof over commits with two legs, both checked whole-spec:

1. **Every producer is guarded.** Every rule that creates the base shape tests that the record the new flag is created for has no open flag yet. Its condition holds `not exists OpenDelinquencyFlag for this`, and its creation gives `this` to the field the read finds its flag by, `account: this`. The test may also be written `not exists (OpenDelinquencyFlag where account == this)`. The rule creates one flag each time it fires, outside any `for each` block, because the test is made once per firing. And the base must not be an `act`: no guard can stop an external committer from landing a second instance.
2. **Membership can't recur.** The refinement's predicate must be *anti-monotone* — once an instance leaves, it can never re-enter — so members only ever appear at guarded creation. Two predicate forms are provably anti-monotone:
   - `not exists W for this` — the **evidence pair**. Once the resolution is committed, the flag is closed for good, provided nothing can take the resolution away from it: no rule deletes a W, no rule sets a field the test reads, the reference from a W to its flag among them, and the test does not read the date or the time.
   - `not <flag>` where **every** writer assigns `true` — a **one-way latch**. The compiler walks the writers (every assignment targets a literal static path, so it knows them all) and verifies none can re-open.

   A rule written on a shape that W or the flag takes with `is` ([§9](Reference-09-Composing-refinements)) counts as written on W or the flag itself. With `shape DelinquencyResolution is Closing` and `flag` declared on `Closing`, a rule that sets `closing.flag` or deletes a `Closing` can take a resolution away from its flag. A test that names the taken shape, `not exists Closing for this`, reads every shape that takes it, so a rule that sets `resolution.flag` or deletes a resolution ends the proof there too.

A rule that sets the field the read finds its flag by also ends the proof. `(OpenDelinquencyFlag for this)` on an account finds the flag by `account`, the one field of the flag that takes an account. A rule that sets `flag.account` gives the flag to another account. The guard counted the open flags of each account when the flag was created, so a flag moved afterwards could join an account that already has one. A rule that sets any other field of the flag keeps the proof: with `reviewer: one Member?` on the flag, a rule may set `flag.reviewer`.

The test in the creating rule counts the open flags by that same field. With `reviewer: one Member` on the flag, a rule over a member that creates a flag with `reviewer: this` under `not exists OpenDelinquencyFlag for this` counts the open flags of the reviewer. That rule keeps `(OpenDelinquencyFlag for member)` to one flag. It says nothing about the account: two members can each open a flag on one account, so `(OpenDelinquencyFlag for account)` is refused. A spec that reads the open flag both ways is refused for the read whose field the test does not count by.

Everything else fails closed: use `latest`/`first`.

## Worked example: episodes

The delinquency-episode pattern ([Reference §20](Reference-20-State-change-patterns)), where the singular reference closes the episode:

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

-- when an account goes delinquent with no open flag, start a new episode;
-- the "no open flag" guard is what proves at-most-one open flag per account
rule OpenDelinquencyEpisode
    when (Delinquent where not exists OpenDelinquencyFlag for this) {
    DelinquencyFlag from { account: this, flaggedOn: today }
}

-- when the account recovers, close the episode by resolving its one open flag
rule CloseDelinquencyEpisode when leaving Delinquent {
    DelinquencyResolution from {
        flag: (OpenDelinquencyFlag for this)      -- ✔ licensed
        resolvedOn: today
    }
}
```

Both legs hold: one producer, literally guarded, base not an act; predicate is an evidence pair. The proof even leans on the reference's own context — the entry rule's guard is what makes the exit rule's singular reference legal, a whole-spec property.

## What's illegal, and the fix

**A base shape with many per subject.** Flags accumulate across episodes by design, so nothing proves at-most-one:

```
flag: (DelinquencyFlag for this)          -- ✘ V12: nothing proves at-most-one
flag: latest(DelinquencyFlag for this)    -- ✔ the honest spelling
```

**A base declared `act`.** An external committer defeats any guard:

```
act DelinquencyFlag { ... }
-- ✘ V12 at every `(OpenDelinquencyFlag for this)` in the spec:
--   "an external committer can create a second member while one exists"
```

Note this can break *at a distance*: declaring the base `act` (or adding a second, unguarded producing rule) months later, in another file, makes an untouched singular reference stop compiling — deliberately. The claim was whole-spec; the diagnostic connects the new declaration to the reference it invalidates.

**An unguarded producer.** Any rule creating the base without the entry guard:

```
rule FlagManually when ManualFlag {
    DelinquencyFlag from { account: account }     -- no `not exists OpenDelinquencyFlag ...` guard
}
-- ✘ V12: "rule 'FlagManually' creates 'DelinquencyFlag' without the entry guard"
```

Guard the rule's condition, or switch the singular references to `latest`/`first`.

**A producer that counts by another field.** The flag is read by its account, and the rule counts the open flags of the reviewer:

```
shape DelinquencyFlag {
    account: one Account
    reviewer: one Member
}

rule OpenDelinquencyEpisode
    when (Struggling where not exists OpenDelinquencyFlag for this) {      -- this is a Member: counts by reviewer
    DelinquencyFlag from { reviewer: this, account: home }
}

flag: (OpenDelinquencyFlag for account)
-- ✘ V12: "finds it by 'account', but rule 'OpenDelinquencyEpisode' creates a 'DelinquencyFlag' after
--   checking only that no 'OpenDelinquencyFlag' exists with the same 'reviewer'"
```

Create the flag in a rule over the account, with `account: this` under `not exists OpenDelinquencyFlag for this`, or select with `latest`/`first`.

**A producer that creates several.** The test is made once, before the rule creates anything, so it covers one creation:

```
rule OpenDelinquencyEpisode
    when (Delinquent where not exists OpenDelinquencyFlag for this) {
    for each sent in notices {
        DelinquencyFlag from { account: this, notice: sent }     -- one open flag per notice, all on this account
    }
}
-- ✘ V12: "rule 'OpenDelinquencyEpisode' can create more than one 'DelinquencyFlag' each time it fires"
```

Two creations of the flag for `this` written one after the other in the rule are refused the same way.

**A re-openable flag.** The boolean spelling of "open" is fine — until something writes it back:

```
shape OpenDelinquencyFlag = DelinquencyFlag where not resolved

rule ReopenFlag when FlagDispute {
    flag.resolved = false        -- re-entry by drift, bypassing the creation guard
}
-- ✘ V12: "rule 'ReopenFlag' writes 'resolved' non-true, re-entry by drift is possible"
```

The failure is `ReopenFlag`'s, not the boolean's: with only `resolved = true` writers the flag is a one-way latch and the proof holds. When the business genuinely needs re-opening, use the evidence pair — a dispute becomes a *new* flag (a new episode), history intact — and the singular reference stays legal.

**The bare filter as a value.**

```
flag: (OpenDelinquencyFlag where account == this)     -- ✘ not a value: a set expression (V36), unless `account` is a key
flag: (OpenDelinquencyFlag for this)                  -- ✔ where the proof holds
flag: latest(OpenDelinquencyFlag where account == this)  -- ✔ always
```

With `account: one Account unique` on `DelinquencyFlag` the first line is legal: the filter names the key, so it is one flag or absent ([Reference §21, "Keys"](Reference-21-never#keys)).

**A transient act as the subject.** `(TransientShape for x)` is illegal everywhere outside the act's own transaction — a transient act is not kept after its commit, so there is no instance to select (check [V17](checks#v17--transient-isolation); [Reference §4, "Transient acts"](Reference-04-State-and-commits#transient-acts-transient-act)). Read the durable outcomes its rules produced instead.

## `exists` needs no proof

The same refinement subjects work in the `exists` sugar with no singularity proof at all — existence doesn't care how many:

```
not exists OpenDelinquencyFlag for this      -- the entry guard itself uses the form
```

Only the *singular value* position demands the at-most-one proof.

## The fail-closed residue

The compiler proves the forms above and rejects the rest — including legitimate specs it can't yet see into: a producer whose condition *implies* the guard without literally containing it, predicates over values (`where balance < 0` can recur by arithmetic drift), aliasing. In every such case `latest`/`first` remains expressible and honest; growing the provable set is calibration work, and a sharper prover only ever removes errors.
