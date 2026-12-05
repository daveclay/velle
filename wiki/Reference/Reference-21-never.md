# 21. `never`

Every business has sentences of the form "this must not happen": no account is suspended while in good standing, no customer refers themselves, nobody but a licensed pharmacist verifies a fill. In Velle such a sentence is a *prohibition*: a configuration of records that the system will not allow to exist. You write a prohibition once, as a `never` or a `requires` declaration, and the compiler decides how to enforce it from the shape it names. A prohibition over a request turns the request away. A prohibition over a stored record keeps the books clean against every act and every scheduled rule. A prohibition over something only rules can produce is proved at compile time and never checked at all.

This page shows how to write a prohibition in each of its spellings, how to choose what to write it over, and what the compiler does with it. The code comes from `examples/pharmacy/pharmacy.velle`, `examples/shipping/shipping.velle`, `examples/billing/billing.velle`, `examples/loyalty/loyalty.velle`, and `examples/peptides/peptides.velle`.

## Writing a prohibition

A `never` is a top-level declaration naming a [refinement](Reference-08-Refinements) that must always be empty. It takes an inline predicate in the ordinary [predicate grammar](Reference-10-Predicate-expressions), or the name of a refinement declared elsewhere:

```
never (Account where balance >= 0 and suspended)    -- "an account in good standing is never suspended"
never (Customer where referrer == this)             -- "no customer refers themselves"
never SuspendedInGoodStanding                       -- the same statement over a named refinement
```

A `requires` states the same thing from the other side. It names a shape or refinement and a predicate that every one of its records must satisfy:

```
VerifyFill requires actor to be LicensedPharmacist                         -- "only a licensed pharmacist verifies" (or `by LicensedPharmacist` in the header)
FillPrescription requires filledBy to be Technician or filledBy to be Pharmacist   -- the actor, bound `as filledBy`
Fill requires fillNumber == count(prescription.fills where fillNumber <= this.fillNumber)
```

Line by line:

- `VerifyFill requires actor to be LicensedPharmacist` means `never (VerifyFill where actor is not LicensedPharmacist)`. The compiler turns every requirement into the matching `never` by negating the predicate: comparisons flip, `and` and `or` swap, `is` and `is not` swap.
- `to be` is a second spelling of refinement membership, allowed only inside a `requires`. It reads as the sentence an owner says. It takes a refinement name and nothing else. Optionality, emptiness, and non-membership keep their one spelling: `is some`, `is not empty`, `is not`. Outside a requirement, `to be` is an error.
- `actor` and `filledBy` are the person who committed the act, bound by the act's `by` clause ([Authorization](Authorization)).
- The third line checks a field against a count. A field that takes one of a few words, such as a staff member's role, is not a requirement but a type: `Role is one of "pharmacist", "technician", "admin"` and `role: Role` ([§5](Reference-05-Scalars#a-field-that-takes-one-of-a-few-words)).

Choose `never` or `requires` by which sentence the owner said. "A price change is never negative" is `never (PriceChange where unitPrice < 0)`. "A fill number is its position in the series" is a `requires`. Both are the same construct underneath.

A requirement that only restricts who may commit an act has a third spelling, in the act's header. `transient act VerifyFill by LicensedPharmacist { ... }` means `by Staff` plus `VerifyFill requires actor to be LicensedPharmacist`. The body line stays legal beside the header. Write it in the body when the condition is more than a bare role ([Authorization, "Role gates"](Authorization#role-gates)).

When a prohibition rejects something, the rejection quotes the declaration as you wrote it: a requirement is reported as unmet, a `never` as reached.

A prohibition that only forbids an optional field absent on every record of a shape is the required declaration said the long way round. `never (Request where key is none)` beside `key: text?` admits nothing `key: text` does not, and a state the type admits is one the books never hold; the compiler advises `declare 'key: text' and drop the prohibition` ([checks.md, A8](checks#a8--a-prohibition-that-is-a-required-declaration)). A prohibition with a condition says what no type can: "whenever a parent label was given, the parent is resolved" is `never (Submission where parentLabel is some and parent is none)`, and the compiler reads it as a fact wherever the condition holds, below.

## Keys

Many business sentences of the form "no two records share this" are about one value or one set of values: no two kinds share a name, no two readings of one assay sit at the same hour mark, one origin yields one batch. Such a sentence is a *key*, and Velle spells it with `unique` in the shape's body instead of a `never` with a count in it. From `examples/peptides/peptides.velle`, `examples/batches/batches.velle`, and `compiler/src/test/kotlin/velle/UniqueKeyTest.kt`:

```
act Kind {
    name: text unique                     -- no two kinds share a name
    parent: one Kind?
}

act AssayReading {
    assay: one Assay
    hoursElapsed: integer
    inhibitionPercent: decimal
    unique (assay, hoursElapsed)          -- no two readings of one assay share an hour mark
}

act PeptideBatch {
    origin: one Origin unique             -- one batch per origin
    quantityMg: decimal
}
```

- `name: text unique` on a field is the one-field key. `unique (assay, hoursElapsed)` as a line of the body is a key of several fields, and the word on a field is the short form of that line with one field.
- A key of several fields is not several keys. `unique (assay, hoursElapsed)` lets two assays each have a reading at hour 24; `assay: one Assay unique` and `hoursElapsed: integer unique` as two keys would allow one reading per assay and one reading per hour mark across every assay.
- A key field may be optional, `key: text? unique`. Absent values do not collide: any number of records may have no value while no two present values are equal.
- A key field is a stored value of the shape: a scalar, a reference, or the act's actor. A derived property, a timestamp, or a collection cannot be a key field.

A key is a prohibition like any other, and the compiler treats it as the `never` it stands for. `unique (assay, hoursElapsed)` is `never (AssayReading where count(AssayReading where assay == this.assay and hoursElapsed == this.hoursElapsed) > 1)`, and `key: text? unique` is the same count with `key is some` guarding both sides. Everything on this page about when a prohibition is checked and what the compiler proves applies to the emitted `never`. What the word adds:

- The rejection quotes the key as you wrote it: "this AssayReading, AssayReading#3 share one value of the key unique (assay, hoursElapsed)", with the records and the values read.
- A filter that names every field of a key is one record, so a spec may write `(Entry where key == this.entryKey)` where one record is expected and leave the `by` of a selection off ([§10, "Reading the one related record"](Reference-10-Predicate-expressions#reading-the-one-related-record)).
- A key on a reference field, `origin: one Origin unique`, is the proof that `(PeptideBatch for this)` reads at most one record from the origin's side ([`singular_references.md`](singular_references)).
- A store that can keep a key does: the SQL store declares each key as a unique constraint on the table, so two commits racing from separate processes cannot both land ([Store API](Store-API)).
- The generated read API has one read per key, `read.entryByKey("PLOT-0417")`, returning the record or absent ([Read API](Read-API#reading-a-record)).

A key says at most one, never at least one. An act that names a record by its key still needs the `never` that refuses a key no record has, which [patterns.md, "An act that names a record by its values"](patterns#an-act-that-names-a-record-by-its-values) shows beside it.

## When a prohibition is checked

A prohibition over a request is read once, when the request arrives, before any rule the request sets off has run. It reads the request and the books as the request finds them.

A prohibition over stored records holds over the *settled* state at the end of each transaction. It is not checked after every commit inside a transaction. Suppose `never (Account where balance >= 0 and suspended)` is declared and a $50 deposit arrives for a suspended account at −$20. At the deposit's commit the account briefly has a non-negative balance and is still suspended. The rule that restores service fires as a consequence inside the same transaction and clears the flag. The transaction ends clean, so the deposit is valid. A rule that watches a transition may observe the forbidden configuration mid-transaction. A prohibition over stored records promises only what the state settles to.

## Three kinds of prohibition, by the shape it names

A prohibition is one of three things, depending on who could violate it ([GLOSSARY](GLOSSARY), "prohibition"). You choose which by choosing the shape the prohibition names.

**A refusal** binds the caller. It is a prohibition over a [transient act](Reference-04-State-and-commits#transient-acts-transient-act): a request that is not itself stored. It is checked once, when the request arrives and before any rule runs, and the request is turned away if it fails. Whatever record a rule creates from an accepted request carries no trace of the check. `never (SubmitPayment where amount <= 0)` in `examples/billing/billing.velle` is a refusal.

**A constraint** binds the books. It is a prohibition over a stored shape. It holds at the end of every transaction for as long as the record exists, and any act or scheduled rule that would leave the books in the forbidden configuration is rejected. `never (Member where referrer == this)` in `examples/loyalty/loyalty.velle` is a constraint. A prohibition over a stored (non-transient) act is also a constraint, because committing a stored act is the record.

**A guarantee** binds the spec's own rules. It is a prohibition over state that only rules can produce, such as `never (Account where balance >= 0 and suspended)` where only rules write `balance` and `suspended`. Nobody is ever refused. The compiler proves at compile time that the rules cannot reach the configuration, and a violation at run time would be a bug.

The same business sentence changes meaning with its placement. Take "nobody submits an invoice with a due date in the past":

- Over the request, `never (SubmitInvoice where dueOn < today)` is a refusal. The clock is read once, at the moment of the request. An invoice may age past its due date freely afterwards, which is an ordinary state the business acts on (the `OverdueInvoice` refinement and `RemindOverdue` rule in `examples/billing/billing.velle`).
- Over the record, `never (Invoice where dueOn < today)` is a constraint that no invoice could keep satisfying once its due date passes. The compiler rejects the declaration ([checks.md, V30](checks#v30--a-constraint-that-reads-the-clock-coarse)).

So a refusal needs the request and the record to be two shapes: a transient act, and a rule that creates the record from it. That is the ordinary transient pattern of [§4](Reference-04-State-and-commits); billing's `BillCustomer` act and its `OpenInvoice` rule are the worked case. Both placements of the invoice sentence sit side by side in `compiler/src/test/kotlin/velle/ValidatorTest.kt`.

A constraint names the record the sentence is about, whichever side arrives last. `never (Shipment where order is CancelledOrder)` in `examples/shipping/shipping.velle` rejects a shipment arriving for a cancelled order and a cancellation arriving for a shipped order alike, and names the shipment either way. An author who means only to turn away a request writes the prohibition over a transient act.

A rejection is data, not just a message. A refusal carries the act, the records that would be in the forbidden state, the record the act was about, and the evaluation that found it, and a readable message is rendered from that data. A scheduled rule's rejection carries the rule and the record it ran for, and reaches the code that called the tick as an exception ([evaluation.md, "Errors, refusals, and retry"](evaluation#errors-refusals-and-retry)).

## What the compiler checks

**A guarantee is proved, not checked at run time.** The compiler examines every rule that writes a field the prohibition reads. For each one it asks: if no record was in the forbidden state before the rule fired, can one be there after? A rule it proves keeps the prohibition passes. `never (Account where balance < 0)` beside a rule that adds a deposit's amount passes when `never (Deposit where amount <= 0)` says every amount is positive. Without that second prohibition the compiler rejects the rule and shows a firing that breaks it:

> the 'never' (Account where suspended) reads 'Account.suspended', which rule 'ApplySuspend' assigns, so it is a guarantee the rules must keep, and rule 'ApplySuspend' breaks it: firing for a Suspend with account the Account below, and an Account with suspended false, it leaves a record the prohibition forbids; change what rule 'ApplySuspend' writes so the prohibition still holds after it, or condition the rule so it does not fire then (Reference §21)

When the compiler can neither prove the rule keeps the prohibition nor show a firing that breaks it, the message says which values it could not work out. It works out a sum that the rule only adds records to, and a collection that the rule only deletes from. The rule may rest on another prohibition only where every firing of the rule sees it hold: a scheduled rule may rest on any prohibition over stored records. A rule that fires inside a request's transaction may rest on a constraint no rule can move, and on a refusal over the request when no other rule that can run before it changes what the refusal reads ([checks.md, V10](checks#v10--never-obligations-and-spend-tracking)).

**A guarantee is judged where the transaction closes.** A rule may leave a record in the forbidden state in the middle of a transaction when another rule always puts it right before the transaction closes:

```velle
act Invoice {
    total: decimal                    -- what the invoice asks for
    paid: decimal initially 0         -- what has been paid so far
    settled: boolean initially false  -- set once the invoice is paid in full
}

act Payment {
    invoice: one Invoice              -- the invoice the payment is for
    amount: decimal                   -- what it pays
}

-- an invoice paid in full that nobody has settled yet
shape PaidUnsettled = Invoice where paid >= total and not settled

-- fires for each Payment; its last payment leaves the invoice paid and not settled
rule ApplyPayment when Payment {
    invoice.paid = invoice.paid + amount
}

-- fires at that same commit, inside the same transaction, for the invoice that became PaidUnsettled
rule Settle when PaidUnsettled {
    settled = true
}

-- a guarantee: the compiler proves that no transaction closes with such an invoice
never (Invoice where paid >= total and not settled)
```

`ApplyPayment` alone breaks the guarantee, and the compiler accepts it because of `Settle`. It proves three things. Every invoice `ApplyPayment` leaves paid and not settled enters `PaidUnsettled` at that commit, so `Settle` fires for it inside the same transaction. `Settle` always leaves its invoice settled. No other rule that can fire inside a transaction leaves an invoice paid and not settled without being put right the same way. When one of the three fails, the rule is refused with the message above. Narrow `PaidUnsettled` to `paid > total and not settled` and an invoice paid exactly is never settled, so `ApplyPayment` is refused (`compiler/src/test/kotlin/velle/GuaranteeAtTransactionCloseTest.kt`).

**A rule and a prohibition that cannot both take effect are an error.** The compiler follows an act's whole transaction, the act's commit and every rule it sets off, and refuses a spec in which a rule can never fire without the transaction closing in a forbidden state:

```velle
act Order { total: decimal }          -- a request for an order

act Payment {
    order: one Order                  -- names its Order, so no Payment exists when the Order is committed
    amount: decimal
}

shape Approval { order: one Order }   -- made by rule Approve
shape Shipment { order: one Order }   -- made by rule Ship

-- an order that has an approval
shape ApprovedOrder = Order where exists Approval for this

-- fires at every Order's commit
rule Approve when Order {
    Approval from { order: this }
}

-- fires at the commit of Approve, inside the Order's transaction
rule Ship when ApprovedOrder {
    Shipment from { order: this }
}

-- refused: Ship always leaves its order shipped with no payment, so every Order would be turned away
never (Order where exists Shipment for this and not exists Payment for this)
```

> rule 'Ship' and the 'never' (Order where (exists Shipment for this) and (not (exists Payment for this))) cannot both take effect: whenever an Order is committed and 'Ship' fires, a record is left in the state the prohibition forbids, so 'Ship' never fires without its request being turned away; change the condition of 'Ship' so that it does not fire then, or change the prohibition

A prohibition that turns some requests away is not a contradiction. With `never (Order where exists Shipment for this and total > 1000)` in its place the spec compiles: `Ship` fires for an order of 50, and an order of 2000 is turned away, as its author wrote. Where the compiler cannot settle whether a rule and a prohibition can both take effect, `velle validate` says so in a note and the spec compiles ([checks.md, V41](checks#v41--a-rule-and-a-prohibition-that-cannot-both-take-effect)).

**A refusal or a constraint is compiled into the generated code.** No compile-time proof can stop tomorrow's request, so the generated system evaluates the prohibition against incoming data and rejects a violating act. The check runs at one of two moments:

- *At the door*, meaning at the act's own commit before any rule runs. Every refusal is read here, over the request and the books as the request finds them, so no rule ever runs on a request a refusal turns away. A constraint is read here too when its predicate reads nothing any rule writes, creates, or deletes: the rules cannot change the verdict, so it is evaluated once over the state as it would stand with the act landed, and not again at the end. The key `unique (assay, hoursElapsed)` on `AssayReading` in `examples/peptides/peptides.velle` counts the arriving reading among its assay's readings at the door, so no rule ever runs against a duplicate and the caller gets the refusal the author wrote.
- *At the end of the transaction*, after every rule the act set off has run. Every other constraint is read here.

Nothing is checked twice.

**A refusal reads the books as the request finds them.** It may read a field a rule assigns, the request's own rule included:

```velle
act Prescription {
    drugName: text
    remaining: integer                -- how much is left to dispense; rule RecordFill lowers it
}

transient act FillPrescription {      -- the request to fill; it is not stored
    prescription: one Prescription
    quantity: integer
}

-- a refusal: read when a FillPrescription arrives, before RecordFill runs
never (FillPrescription where quantity > prescription.remaining)

-- fires for each FillPrescription the refusal let through
rule RecordFill when FillPrescription {
    prescription.remaining = prescription.remaining - quantity
}

-- a guarantee about the books: the compiler proves RecordFill keeps it, from the refusal
never (Prescription where remaining < 0)
```

- With 8 remaining, a fill of 5 goes through and leaves 3. The refusal read the 8 the request found, not the 3 its rule leaves.
- A fill of 9 is turned away, and `RecordFill` does not run for it.
- The refusal says nothing about the stored prescription afterwards. Nothing of a request is stored, so no later rule can break a refusal, and the compiler asks nothing of the rules on its account. In `examples/pharmacy/pharmacy.velle` a fill is turned away above `prescription.quantity`, and the act `CorrectEntry` may later lower that quantity: the fills already accepted stand.
- A sentence about what the request leaves behind belongs on the stored record. `never (Prescription where remaining < 0)` is read after the rule. Written over the request, `never (FillPrescription where prescription.remaining < 0)` reads the 8 the request found and never turns a fill away.

The same choice decides how to say "a tool is lent to one borrower at a time". `never (Borrow where exists (tool.loans where returnedOn is none))` turns away a request to borrow a tool that is out when the request arrives. `never (Tool where count(loans where returnedOn is none) > 1)` says it of the books, and counts the loan the request's own rule made (`compiler/src/test/kotlin/velle/RefusalReadsAssignedFieldTest.kt`, `compiler/src/test/kotlin/velle/RefusalReadsFieldAnotherRequestAssignsTest.kt`).

**A refusal that asks `is held` is read at the end of the transaction.** [`is held`](Reference-10-Predicate-expressions) asks whether a required reference still points at a record, and a request that hands a reference over and deletes the record it pointed at means the answer once that is done. `never (HandOverAndClose where departing is held)` in `examples/moderation/moderation.velle` is read after rule `ApplyHandOver` has pointed the payout at the successor, so the request goes through when nothing is left pointing at the departing seller ([§12, "Deleting a record that others point at"](Reference-12-Assignment#deleting-a-record-that-others-point-at)). This is the one read that moves a refusal to the end of the transaction, and it does so only in a spec where some rule assigns such a reference or creates or deletes a record that has one.

**A rule that fires with nobody asking cannot create what a constraint forbids.** A scheduled rule, or one behind an `after commit` boundary, has no caller to receive a refusal. If such a rule creates a record of a shape a constraint consults, the compiler asks whether the firing keeps the constraint, as it does for a guarantee. It rejects a firing it cannot prove keeps it, because that firing would be refused at every tick. A nightly rule that returns an uncollected fill to stock, under `never (StockLot where onHand < 0)` with `onHand` computed as `received - sum(fills, quantity) + sum(returns, quantity)`, passes once `never (Fill where quantity < 0)` says no fill is negative (`compiler/src/test/kotlin/velle/NeverProofTest.kt`). A rule that deletes a record the prohibition reads is asked the same question. The ways out are three: a condition the prohibition cannot reach, restoring the books within the firing, or retracting the prohibition ([checks.md, V29](checks#v29--a-firing-with-no-caller-joins-never-induction); deletions join the same proof under [V26](checks#v26--deleters-join-never-induction)).

**Rules that create two records where a prohibition allows one are rejected.** A prohibition can limit a record to one of something: `never (Account where count(OpenDelinquencyFlag where account == this) > 1)` says an account has at most one open flag. It is a constraint, so a request that would add a second flag is refused. The compiler also checks the rules against it. Two rules that each open a flag, one for an account below zero and one for an account below ten, both fire when an account drops from 20 to -5. Each tested `not exists OpenDelinquencyFlag for this` when it was chosen, before the other had run, so each opens a flag, and the report that lowered the balance would be refused every time. The compiler rejects the spec and names both rules:

> rules 'OpenOwingEpisode' and 'OpenDelinquencyEpisode' can each create a 'DelinquencyFlag' for one Account at one commit, an Account with balance -1 for example, which leaves two and breaks 'never (Account where count(OpenDelinquencyFlag where account == this) > 1)'; every request that sets off both is refused. Make the two conditions exclusive, or create the 'DelinquencyFlag' in one rule

It also rejects a rule that fires at the same commit as a rule that opens a flag and, by running first, makes a second flag appear before the first rule opens its own. The fix it names is to move that rule behind `after commit`. A rule that opens a flag on a schedule or behind `after commit` tests its condition again just before it runs, so it is accepted when it tests `not exists OpenDelinquencyFlag for this` and creates one flag for `this`. The compiler tries the rules on a record it has found, so it reports only a limit it has seen broken; a spec it accepts is still held to the limit while the system runs ([checks.md, V38](checks#v38--the-rules-keep-a-limit-of-one-record); `compiler/src/test/kotlin/velle/RulesKeepOneRecordLimitTest.kt`).

**Prohibitions that between them forbid every request are rejected.** `never (Deposit where amount > 5)` beside `never (Deposit where amount <= 5)` leaves no amount a `Deposit` may have, so no deposit could ever be accepted. The two sentences cannot both be meant, and the compiler rejects the spec and names both:

> no 'Deposit' can ever be accepted: every Deposit meets (Deposit where amount > 5) or (Deposit where amount <= 5), each of which the spec forbids; change one of them so that some Deposit meets neither

A prohibition that turns away some requests and accepts others is what you wrote, and the compiler says nothing about it. `never (Deposit where amount > 5000)` beside `never (Deposit where amount <= 0)` accepts a deposit of 100. The compiler reads only the prohibitions checked at the door for this ([checks.md, V40](checks#v40--an-act-every-record-of-which-is-forbidden); `compiler/src/test/kotlin/velle/ContradictingStatementsTest.kt`).

**A constraint may not read the clock.** Time advancing is a tick with nobody asking, so a constraint over a stored shape whose predicate reads `today` or `now`, directly or through a refinement it names, is an error ([checks.md, V30](checks#v30--a-constraint-that-reads-the-clock-coarse)). The books could age into the forbidden state with no act to refuse. Three ways out:

- State it on a transient request, where the clock is read once at the moment of the act. `never (PlantTrial where trial is not PermittedTrial)` in `examples/peptides/peptides.velle` names the planting request, not the planting record.
- Record the decision as a field the prohibition reads instead of the clock.
- Retract it, when the sentence is really a state the business acts on. "An invoice is never unpaid past its due date" is an `OverdueInvoice` refinement and a scheduled rule, not a prohibition.

**A prohibition that reads a whole shape makes every commit on it take turns.** `never (Waitlist where count(Waitlist) > 20)` in `examples/bookings/bookings.velle` reads every waitlist entry, so two people joining at once are decided one after the other. The compiler warns about such a read unless the `never` or `requires` ends with `tolerates contention`, which says the waiting is intended ([§19](Reference-19-Self-referential-folds-and-tolerates#a-read-over-a-whole-shape-tolerates-contention); [checks.md, A5](checks#a5--contention-width)).

**A key names stored fields.** The compiler rejects `unique` over a field the shape does not declare, a derived property, a timestamp, or a collection, naming the field ([checks.md, V35](checks#v35--a-key-names-stored-fields)).

**A record that arrived without an act is still checked.** A seeded row that already violates a constraint, or has aged into one, is rejected at the next act that reaches it, or thrown at the next tick.

**A prohibition the rules cannot move shows a field present.** `never (Submission where parentLabel is some and parent is none)` says `parent` is present on every submission where `parentLabel is some` holds. A rule or property over `Submission`, or over a refinement within it, whose own conditions establish `parentLabel is some`, spelled the same, reads `parent.key` with a plain dot there, and a key filter may compare with `parent.key` ([§10, "Reaching through relationships"](Reference-10-Predicate-expressions#reaching-through-relationships); [checks.md, V11](checks#v11--narrowing-analysis), [V36](checks#v36--a-filter-over-a-key-is-one-record)). Over a static union, or over a shape several shapes take with `is` ([§9, "Sharing a field across shapes"](Reference-09-Composing-refinements#sharing-a-field-across-shapes-is)), the prohibition is enforced on every operand or taker and shows the field present on each of them: `never (Content where creditLine is some and source is none)` lets a property of `Post` read `source.name` where `creditLine is some` holds (`examples/gallery/gallery.velle`):

```
act Submission {
    parentLabel: text?
    parent: one Entry?
}

never (Submission where parentLabel is some and parent is none)

rule LinkParent when (Submission where parentLabel is some) {
    Link from { submission: this, parentKey: parent.key }    -- `parent` is present here: the rule's `where` establishes the prohibition's condition
}
```

The prohibition counts only when no rule can move it: no rule assigns a field it reads, no shape it reads through is deleted, and every part of its predicate is a test, with no `exists` or selection in it. Otherwise the rule restates the consequence, `where parentLabel is some and parent is some`. A condition spelled differently from the prohibition's, `not (parentLabel is none)` against `parentLabel is some`, is not matched; the diagnostic that refuses the read names the test to write.

**A proved prohibition is used by other proofs.** `never (Customer where referrer == this)` is what lets the compiler prove that writes to `customer.tier` and `customer.referrer.tier` from one commit can never land on the same record, which the one-writer check needs ([§12](Reference-12-Assignment); [checks.md, V1](checks#v1--one-writer-disjointness)). A prohibition is available to other proofs only once the compiler has finished enforcing it ([checks.md, V10](checks#v10--never-obligations-and-spend-tracking)).

## Related pages

- [Authorization](Authorization), for prohibitions on who may commit an act.
- [§4 State and commits](Reference-04-State-and-commits), for transient acts and the request-then-record pattern.
- [§8 Refinements](Reference-08-Refinements), for the `frozen` declaration, which follows the same declare-once model.
- [§11 rule](Reference-11-rule-when-on), for transactions and `after commit`.
- [§19 Self-referential folds and tolerates](Reference-19-Self-referential-folds-and-tolerates), for `tolerates contention` on a prohibition that reads a whole shape.
- [patterns.md, "Three answers to one request"](patterns#three-answers-to-one-request), for choosing between refusing a request, recording its refusal, and constraining its result.
