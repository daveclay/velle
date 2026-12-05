# Worked patterns

Worked spellings the normative documents cite and the Reference does not carry: each section states a settled idiom with one complete example and the reasoning that makes it the served spelling. Cited from [Reference §8](Reference-08-Refinements), [`evaluation.md`](evaluation), [`checks.md`](checks), and the example specs.

## A cascade, concretely

*The transaction shape [Reference §11](Reference-11-rule-when-on) defines: one act, the commits its rules fire, all-or-nothing. This is the shape the sibling-firing checks ([`checks.md`](checks) [V15](checks#v15--confluence-coarse), [V16](checks#v16--quiescence-coarse)) reason about.*

```
shape Account {
    balance: Money
}

shape Deposit {
    account: one Account
    amount: Money
    applied: boolean initially false
}

shape UnappliedDeposit = Deposit where not applied
shape Delinquent = Account where balance < 0

rule ApplyDeposit when UnappliedDeposit {
    account.balance = account.balance + amount
    this.applied = true
}

rule RestoreService when leaving Delinquent {
    ServiceRestoration from { account: this, restoredOn: now }
}

rule NotifyRestored when ServiceRestoration {
    RestorationEmail from { account: account, queuedOn: now }
}
```

A $50 `Deposit` against a −$20 account is **one transaction containing four commits**: the `Deposit` act; `ApplyDeposit`'s effects (at this commit the transition out of `Delinquent` occurs); `RestoreService`'s `ServiceRestoration`; `NotifyRestored`'s `RestorationEmail`. An unexpected error at any of them rolls back the whole envelope — the deposit never happened, and retrying the act re-produces the same sequence of commits intact.

Because each firing is its own commit, transitions inside a transaction are ordinary commit-local transitions — nothing new to define. A mid-transaction blip is real: if a later commit in the same transaction (a reinstatement fee, say) drops the balance negative again, the account genuinely left and re-entered `Delinquent`, and rules watching either transition fire — the same stance [Reference §17](Reference-17-Schedule-triggers) takes ("commit-triggered rules observe every membership the commit stream produces").

## Conditioned acceptance is a definition

*The first of two patterns showing why most "reject the commit" sentences need no rejection machinery.*

"Don't accept the order unless the payment authorizes" is not a transaction statement — it is the definition of *accepted*, owned by the errors-are-refinements pattern:

```
shape Order {
    placedOn: Date initially now
}

shape AuthResponse {
    order: one Order
    approved: boolean
    respondedOn: Date
}

shape PendingOrder  = Order where not exists AuthResponse for this
shape AcceptedOrder = Order where exists (AuthResponse where order == this and approved)
shape DeclinedOrder = Order where exists (AuthResponse where order == this and not approved)
```

Fulfillment rules hang off `AcceptedOrder`, never `Order`. The order landing as a fact ("placed, authorization pending") is honest; nothing downstream can act until membership says so. Exhaustiveness checking ([Reference §8](Reference-08-Refinements)) proves the partition covers every order.

## Validation rejection is data

*The second pattern. Also referenced from [Reference §8](Reference-08-Refinements) ("Frozen fields") and [`evaluation.md`](evaluation).*

There is nothing to throw and nowhere to throw it — Velle has no stack and no functions, so exception propagation doesn't exist; a validation failure is a shape or a refinement membership, never a control-flow event. A validate-and-reject flow needs no transaction machinery:

```
transient act VoidPayment {
    payment: one Payment
}

shape ReceiptedInvoice = Invoice where exists Receipt for this

shape ApplicableVoid = VoidPayment where payment.invoice is not ReceiptedInvoice
shape RefusedVoid    = VoidPayment where payment.invoice is ReceiptedInvoice

rule ApplyVoid when ApplicableVoid {
    payment.voided = true
}

rule RecordRefusal when RefusedVoid {
    VoidRefusal from { payment: payment, reason: "invoice is settled and receipted", refusedOn: now }
}
```

The request is answered in its own transaction: the consequence never fires for the refused subset, and the refusal lands as a record the caller reads back (delivery is compilation's job), carrying what it needs to say from the request, since the request itself leaves nothing but its consequences ([Reference §4](Reference-04-State-and-commits)). `ApplicableVoid`/`RefusedVoid` partition `VoidPayment`, exhaustiveness-checked — the forgotten `catch` block becomes a compile-time uncovered-subset error. Three levels of "invalid," only the first pre-commit: **(1)** can't inhabit the shape's type at all — rejected below the language, at the trust/input boundary, the `act` surface ([Reference §22](Reference-22-Open-unresolved), "External input (`act`)"); **(2)** well-shaped, business-invalid — rejection-as-data, above; **(3)** well-shaped, valid, consequence forbidden — resolved as the `frozen` write-gate ([Reference §8, "Frozen fields"](Reference-08-Refinements#frozen-fields-frozen)).

*`VoidPayment` is a `transient act` ([Reference §4](Reference-04-State-and-commits)), so its partition is evaluated once, at its own commit, and cannot drift as the invoice's state moves. A bare state partition over a **persistent** act is drift-exposed ([`checks.md`](checks) [A4](checks#a4--drift-exposed-act-partition)): the act persists, so its partition is re-evaluated at every later change to the state it reads. Where the request itself must be a durable record, the partition is scoped to unhandled requests and anchored by each side's outcome evidence (the handled-once act partition, `examples/payments/payments.velle`).*

## Three answers to one request

*Which of three mechanisms a sentence about a request belongs to ([Reference §21](Reference-21-never)). From the fill counter in `examples/pharmacy/pharmacy.velle`.*

A request can be answered three ways, and they are not interchangeable:

- A **refusal** — a `never` or `requires` over the transient request — for a request that is wrong as it arrives: the caller is told and nothing is kept. `FillPrescription requires lot.drug == prescription.drug`; `never (FillPrescription where quantity <= 0 or quantity > prescription.quantity)`.
- A **refusal recorded as data** — a partition of the request, with a rule recording the refusal (above, "Validation rejection is data") — for the patient's situation, which the counter must be able to read back with a reason: `ApplicableFill = FillPrescription where dispensable` / `RefusedFill = FillPrescription where not dispensable`, and a `FillRefusal` record from the refused side.
- A **constraint** on the record the request produces — for a sentence about the books that the request's own handling makes true: `never (Fill where fillNumber != count(prescription.fills where fillNumber <= this.fillNumber))` counts the arriving fill among its siblings and catches gaps and repeats in one sentence.

One question decides between the first and the third: is the sentence about the books as the request finds them, or as the request leaves them? A refusal is evaluated at the door, before the request's handling ([`evaluation.md`, "An exposed call"](evaluation#an-exposed-call)). Said on the request, the fill counter is `FillPrescription requires fillNumber == prescription.fillsRecorded + 1`: it reads the count before the handling records the fill, so the next number is the count plus one. A constraint is evaluated at the settled transaction, so on `Fill` the count already holds the arriving fill, and the pharmacy states the counter there, where it also catches gaps and repeats among the fills on file. A sentence that only the handling makes true or false, such as "the lot never goes below zero", cannot be said on the request: over the request it would read the shelf before the fill and turn nothing away. It belongs on the record the handling changes.

## Materialize, then decide

*The transient-act idiom for asynchronous work and external effects ([Reference §4](Reference-04-State-and-commits), [§11](Reference-11-rule-when-on)).*

A bid over $10,000 cannot be accepted until the fraud service answers, and a transient act must be fully handled in its own transaction. That is not a wall: the handler materializes the *undecided state* synchronously, and the decision machinery hangs off the durable intent:

```
transient act PlaceBid {
    auction: one Auction
    bidder: text
    amount: decimal
    requestKey: text            -- client-supplied correlation key, copied forward
}

shape BidReview {
    auction: one Auction
    bidder: text
    amount: decimal
    requestKey: text
}

rule HoldBigBid when (PlaceBid where amount > 10000) {
    BidReview from { auction: auction, bidder: bidder, amount: amount, requestKey: requestKey }
}

shape PendingReview = BidReview where not exists FraudVerdict for this

act FraudVerdict {                    -- the service's answer: a later, ordinary act
    review: one BidReview
    approved: boolean
}

rule ApplyReviewedBid when (BidReview where exists (FraudVerdict where review == this and approved)) {
    BidRecord from { auction: auction, bidder: bidder, amount: amount, requestKey: requestKey }
}
```

The transient act *was* fully handled at its commit: its handling produced the pending review. Everything asynchronous happens to the durable intent, which is intent-before-effect ([Reference §11](Reference-11-rule-when-on)). The same move answers external effects (notify the winner: materialize a `SettlementIntent`, and the `after commit` plus backstop machinery hangs off it, since an `after commit` rule can never be triggered by the act itself, the act being gone). History acts, evidence acts, and idempotent ingestion each use the same idiom: materialize a durable record and copy the payload forward, so the durable/transient split is an explicit authoring decision.

## An act that names a record by its values

An act often carries values a person uses to say which record they mean: the key printed on a plot's tag, or a field's name together with the name of its kind. The person filling in the act does not have the record itself. This section shows how a spec turns those values into a stored reference. A [key](Reference-21-never#keys) on the target shape and a [`never`](Reference-21-never) on the act say what the values mean, and a rule finds the record once and keeps the reference on a record of its own. Afterwards you can write any rule or prohibition that needs "the entry this submission is about" without searching for it again.

A field team surveys plots. Every plot has a key printed on its tag, such as PLOT-0417, and no two tags carry the same key. A surveyor's submission says which plot it is about by that key, and may ask for the plot's label to change. The office wants a submission naming a key no plot has refused, and every accepted submission tied to its plot.

The spec, from `compiler/src/test/kotlin/velle/UniqueKeyTest.kt`:

```
act Entry {
    key: text unique
    initialLabel: text
    arrivals: many Arrival = (Arrival where entry == this)
}

act Submission {
    entryKey: text
    newLabel: text?
}

never (Submission where not exists (Entry where key == this.entryKey))

shape Arrival {
    submission: one Submission
    entry: one Entry
}

shape Unpaired = Submission where not exists Arrival for this

rule RecordArrival when Unpaired {
    Arrival from { submission: this, entry: (Entry where key == this.entryKey) }
}

shape Outcome {
    submission: one Submission
    entry: one Entry
    label: text
}

shape Relabel = Submission where newLabel is some and exists Arrival for this and not exists Outcome for this

rule ApplyRelabel when Relabel {
    Outcome from { submission: this, entry: (Arrival for this).entry, label: newLabel }
}
```

- `entryKey: text` is what the surveyor wrote down. It is a plain value. The submission does not reference the entry, and the generated input takes the key as text ([Act API](Act-API)).
- `key: text unique` is a [key](Reference-21-never#keys): no two entries share a key, so a key means at most one entry. A second entry with a key already on record is refused at the door.
- The `never` refuses, at the door, a submission whose key no entry has. The refusal carries the reason as data. The key says at most one entry; this `never` says at least one.
- `Arrival` is the record "this submission is about that entry". Its `entry` is a stored [reference](Reference-06-Relationships), so `Entry.arrivals` lists every submission about an entry, and deleting an entry that has arrivals is refused like deleting any referenced record.
- `Unpaired` and `RecordArrival` run once per submission, in the submission's own commit ([§18](Reference-18-Run-once-guards)). `(Entry where key == this.entryKey)` finds the entry: a filter naming every field of a key is one record or absent, with no order to name ([§10, "Reading the one related record"](Reference-10-Predicate-expressions#reading-the-one-related-record)). For a shape with no key, select instead, `first(Entry where key == this.entryKey by key)`, naming the order as every selection does.
- `Relabel` and `ApplyRelabel` read the entry through the arrival, `(Arrival for this).entry`. No second search.

Why a record of its own and not a derived field. A derived `entry: one Entry? = (Entry where key == this.entryKey)` is computed again at every read. Retire PLOT-0417 and give the key to a new plot, and every old submission points at the new plot. The arrival's reference was stored when the rule fired and stays with the plot that had the key then. A derived reference also has no inverse and no deletion check.

Where one rule is the only user of the lookup, write the selection in that rule's `from` block and leave the pairing record out.

What the compiler checks, and what happens at run time:

- The compiler rejects `(Entry for this.entryKey)`. The subject after `for` is a record, never a value ([checks.md, F2](checks#f2--type-checking)).
- The compiler rejects a `never` that reads a field a rule writes, unless it proves the rule keeps it ([checks.md, V10](checks#v10--never-obligations-and-spend-tracking)). If a rule renames entries, the compiler cannot prove that a `never` which looks an entry up by its key still holds after the rename, so it is refused, and so is the key, which is a `never` over `Entry.key`. The arrival's stored reference is the spelling that survives a rename.
- The compiler rejects `(Entry where key == this.entryKey)` where one record is expected when the filter names only part of a key, or when `entryKey` could be absent, since two absent values compare equal ([checks.md, V36](checks#v36--a-filter-over-a-key-is-one-record)). An optional `entryKey` is tested with `entryKey is some` in the refinement the rule is declared on, as the test "a refinement's is some makes the compared value present in the rule's body" in `compiler/src/test/kotlin/velle/UniqueKeyTest.kt` shows.
- Without the `never`, a submission naming a key no entry has makes the filter absent. The firing fails, the commit is undone, and the committer is told ([§14](Reference-14-for)). The key and the `never` together keep both the duplicate and the missing entry out at the door.

The office may want the refusal to say what the business wants, that every submission is tied to its plot. State that as the prohibition, and let the rule fire only when an entry has the key:

```
never (Unpaired)

rule RecordArrival when (Unpaired where exists (Entry where key == this.entryKey)) {
    Arrival from { submission: this, entry: (Entry where key == this.entryKey) }
}
```

- `never (Unpaired)` replaces the `never` on `Submission`. Every submission is `Unpaired` when it arrives and the rule changes that, so the prohibition is checked when the commit ends, after the rule has fired.
- The rule's condition holds only when an entry has the key. For a key no entry has, the rule does not fire, the submission is still `Unpaired` when the commit ends, and the prohibition refuses it: `Submission refused: this Submission would be an Unpaired`.
- Write both lines or neither. The condition without the `never` accepts a submission that names no entry and leaves it unpaired, with nobody told. The `never` without the condition is never heard, because the failed firing refuses the submission first.

The test "a never on Unpaired with a guarded rule over a unique key" in `compiler/src/test/kotlin/velle/LookupProbeTest.kt` runs this spelling.

## A wide domain: the two authors

*The consequence of the serialization-domain design ([`evaluation.md`](evaluation) [U3](evaluation#the-universal-transaction); [`checks.md`](checks) [A5](checks#a5--contention-width)) that decides why the width warning is an advisory.*

A **wide domain** (a *widening*) is the fail-closed answer the derivation gives when a read correlates to no key: rather than guess which rows the read depends on, the compiler declares that every commit touching this shape shares one queue. The [A5](checks#a5--contention-width) check warns, naming the read and the declaration carrying it, and lists the discharges: correlate the read (a model fact the model was missing), move the rule to a schedule, or declare `tolerates contention`. Two very different authors receive that warning, and advisory-versus-required is a decision about which of them to serve by default.

**The author who meant it: serialization is the feature.** Some computations are serial by nature, and no compiler setting can make them concurrent:

```
act Order {
    amount: decimal
}

shape OrderNumber {
    order: one Order
    n: int
}

rule AssignOrderNumber when Order {
    OrderNumber from { order: this, n: count(OrderNumber) + 1 }
}
```

Handing out sequential numbers cannot run two at a time; if it did, two orders would read the same count and take the same number. The `count(OrderNumber)` read must see every row, the domain widens to the whole `OrderNumber` shape, and the resulting global queue is not a defect: it is the requirement, stated in the only vocabulary the requirement has. The advisory tells this author what they already know, and `tolerates contention` turns the knowledge into record: the warning goes quiet, and the contention map shows the queue as deliberate rather than suspicious.

**The author who didn't: a global lock hiding in a guard.** The other author writes a read that looks nothing like a lock:

```
act Order {
    amount: decimal
}

act Promotion {
    startsOn: Date
    endsOn: Date
}

shape Discount {
    order: one Order
    rate: decimal
}

rule ApplyPromotion
    when (Order where exists (Promotion where startsOn <= today and endsOn >= today)) {
    Discount from { order: this, rate: 0.1 }
}
```

The intent is "orders placed while a promotion is live get a discount." But the promotion read correlates to no key (nothing links an order to a promotion, and date comparisons are not correlations), so every order commit widens to the whole `Promotion` shape, and since every order commit carries the same widening, the entire order intake shares one queue: a global lock nobody asked for, hiding inside a guard that reads like a harmless config check. Under the advisory ruling the compiler will not stop them from shipping it; the warning is the only line of defense. The natural discharge is the schedule move: a rule fired on a tick prices the wide read once per tick instead of inside every commit, and a width living only in a schedule-fired rule's own firing never warns (the cadence discharge).

**Why the dial stays at advisory** (ruled 2026-08-18): a wide domain's failure is throughput, not a wrong value, so failing open costs less here than anywhere else in the tolerance family. The *required* position remains arguable, with the accidental author as its whole case, and the ruling is held revisitable once calibration has run realistic specs against it. An author meets a width on three surfaces: the [A5](checks#a5--contention-width) warning at compile time, the ⚠-marked rows of the contention map ([`diagrams.md`](diagrams)), and the queue-key contract on the generated commit function ("Queue key: [...]"), whose evaluation moment is part of the contract ([`evaluation.md`](evaluation) [U3](evaluation#the-universal-transaction): keys resolve at admission against pre-commit state plus the act's inputs, captures included).
