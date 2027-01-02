# 21. Constraints (`never`, `requires`)

Every business has sentences of the form "this must not happen": no account is suspended while in good standing, no customer refers themselves, nobody but a licensed pharmacist verifies a fill. In Velle such a sentence is a *constraint*: a configuration of records that the system will not allow to exist. You write a constraint once, as a `never` or a `requires` declaration, and the compiler decides how to enforce it from the shape it names. A constraint on an act that is not stored turns the act away. A constraint on stored records keeps the books clean against every act and every scheduled rule. The rules of an act work within the constraints: an act whose rules would leave a forbidden record is turned away.

This page shows how to write a constraint in each of its spellings, how to choose what to write it over, and what the compiler does with it. The code comes from `examples/pharmacy/pharmacy.velle`, `examples/shipping/shipping.velle`, `examples/billing/billing.velle`, `examples/loyalty/loyalty.velle`, and `examples/peptides/peptides.velle`.

## Writing a constraint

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

A requirement that only restricts who may commit an act has a third spelling, in the act's header. `act VerifyFill by LicensedPharmacist { ... }` means `by Staff` plus `VerifyFill requires actor to be LicensedPharmacist`. The body line stays legal beside the header. Write it in the body when the condition is more than a bare role ([Authorization, "Role gates"](Authorization#role-gates)).

When a constraint rejects something, the rejection quotes the declaration as you wrote it: a requirement is reported as unmet, a `never` as reached.

A constraint that only forbids an optional field absent on every record of a shape is the required declaration said the long way round. `never (Act where key is none)` beside `key: text?` admits nothing `key: text` does not, and a state the type admits is one the books never hold; the compiler advises `declare 'key: text' and drop the constraint` ([checks.md, A8](checks#a8--a-constraint-that-is-a-required-declaration)). A constraint with a condition says what no type can: "whenever a parent label was given, the parent is resolved" is `never (Submission where parentLabel is some and parent is none)`, and the compiler reads it as a fact wherever the condition holds, below.

## Keys

Many business sentences of the form "no two records share this" are about one value or one set of values: no two kinds share a name, no two readings of one assay sit at the same hour mark, one origin yields one batch. Such a sentence is a *key*, and Velle spells it with `unique` in the shape's body instead of a `never` with a count in it. From `examples/peptides/peptides.velle`, `examples/batches/batches.velle`, and `compiler/src/test/kotlin/velle/shapes/UniqueKeyTest.kt`:

```
shape Kind as act {
    name: text unique                     -- no two kinds share a name
    parent: one Kind?
}

shape AssayReading as act {
    assay: one Assay
    hoursElapsed: integer
    inhibitionPercent: decimal
    unique (assay, hoursElapsed)          -- no two readings of one assay share an hour mark
}

shape PeptideBatch as act {
    origin: one Origin unique             -- one batch per origin
    quantityMg: decimal
}
```

- `name: text unique` on a field is the one-field key. `unique (assay, hoursElapsed)` as a line of the body is a key of several fields, and the word on a field is the short form of that line with one field.
- A key of several fields is not several keys. `unique (assay, hoursElapsed)` lets two assays each have a reading at hour 24; `assay: one Assay unique` and `hoursElapsed: integer unique` as two keys would allow one reading per assay and one reading per hour mark across every assay.
- A key field may be optional, `key: text? unique`. Absent values do not collide: any number of records may have no value while no two present values are equal.
- A key field is a stored value of the shape: a scalar, a reference, or the act's actor. A derived property, a timestamp, or a collection cannot be a key field.

A key is a constraint like any other, and the compiler treats it as the `never` it stands for. `unique (assay, hoursElapsed)` is `never (AssayReading where count(AssayReading where assay == this.assay and hoursElapsed == this.hoursElapsed) > 1)`, and `key: text? unique` is the same count with `key is some` guarding both sides. Everything on this page about when a constraint is checked and what the compiler checks applies to the emitted `never`. What the word adds:

- The rejection quotes the key as you wrote it: "this AssayReading, AssayReading#3 share one value of the key unique (assay, hoursElapsed)", with the records and the values read.
- A filter that names every field of a key is one record, so a spec may write `(Entry where key == this.entryKey)` where one record is expected and leave the `by` of a selection off ([§10, "Reading the one related record"](Reference-10-Predicate-expressions#reading-the-one-related-record)).
- A key on a reference field, `origin: one Origin unique`, is the proof that `(PeptideBatch for this)` reads at most one record from the origin's side ([`singular_references.md`](singular_references)).
- A store that can keep a key does: the SQL store declares each key as a unique constraint on the table, so two commits racing from separate processes cannot both land ([Store API](Store-API)).
- The generated read API has one read per key, `read.entryByKey("PLOT-0417")`, returning the record or absent ([Read API](Read-API#reading-a-record)).

A key says at most one, never at least one. An act that names a record by its key still needs the `never` that refuses a key no record has, which [patterns.md, "An act that names a record by its values"](patterns#an-act-that-names-a-record-by-its-values) shows beside it.

## When a constraint is checked

A constraint on an act that is not stored is read once, when the act arrives, before any rule the act sets off has run. It reads the act and the books as the act finds them.

A constraint on stored records holds over the *settled* state at the end of each transaction. It is not checked after every commit inside a transaction. Suppose `never (Account where balance >= 0 and suspended)` is declared and a $50 deposit arrives for a suspended account at −$20. At the deposit's commit the account briefly has a non-negative balance and is still suspended. The rule that restores service fires as a consequence inside the same transaction and clears the flag. The transaction ends clean, so the deposit is valid. A rule that watches a transition may observe the forbidden configuration mid-transaction. A constraint over stored records promises only what the state settles to.

## Two kinds of constraint, by the shape it names

A constraint is one of two kinds, depending on who could violate it ([GLOSSARY](GLOSSARY), "constraint"). You choose the kind by choosing the shape the constraint names.

### Constraints on an act that is not stored

A constraint on an act that is not stored binds the caller. The constraint names an [act that is not stored](Reference-04-State-and-commits#acts-that-are-not-stored-act): an act that is not itself stored. The constraint is checked once, when the act arrives and before any rule runs, and the act is refused if the constraint fails. Such a failure is a *refusal*. Whatever record a rule creates from an accepted act carries no trace of the check. `never (SubmitPayment where amount <= 0)` in `examples/billing/billing.velle` is a constraint on an act that is not stored.

### Constraints on stored records

A constraint on stored records binds the books. The constraint names a stored shape. The constraint holds at the end of every transaction for as long as the record exists, and any act or scheduled rule that would leave the books in the forbidden configuration is rejected. `never (Member where referrer == this)` in `examples/loyalty/loyalty.velle` is a constraint on stored records. A constraint over a stored (non-transient) act is also a constraint on stored records, because committing a stored act is the record.

A constraint on stored records may read a field that a rule assigns. The rule works within the constraint. `never (Account where balance < 0)` beside a rule that lowers the balance by a withdrawal's amount says that no withdrawal overdraws an account: the withdrawal that would is turned away, and its rule's change is undone with it. You do not restate the limit over the act.

The same business sentence changes meaning with its placement. Take "nobody submits an invoice with a due date in the past":

- Over the act, `never (SubmitInvoice where dueOn < today)` is a constraint on an act that is not stored. The clock is read once, at the moment of the act. An invoice may age past its due date freely afterwards, which is an ordinary state the business acts on (the `OverdueInvoice` refinement and `RemindOverdue` rule in `examples/billing/billing.velle`).
- Over the record, `never (Invoice where dueOn < today)` is a constraint on stored records that no invoice could keep satisfying once its due date passes. The compiler rejects the declaration ([checks.md, V30](checks#v30--a-constraint-that-reads-the-clock-coarse)).

So a constraint on an act that is not stored needs the act and the record to be two shapes: an act that is not stored, and a rule that creates the record from it. That is the ordinary transient pattern of [§4](Reference-04-State-and-commits); billing's `BillCustomer` act and its `OpenInvoice` rule are the worked case. Both placements of the invoice sentence sit side by side in `compiler/src/test/kotlin/velle/diagnostics/ValidatorTest.kt`.

A constraint names the record the sentence is about, whichever side arrives last. `never (Shipment where order is CancelledOrder)` in `examples/shipping/shipping.velle` rejects a shipment arriving for a cancelled order and a cancellation arriving for a shipped order alike, and names the shipment either way. An author who means only to turn away an act writes the constraint over an act that is not stored.

A rejection is data, not just a message. A refusal carries the act, the records that would be in the forbidden state, the record the act was about, and the evaluation that found it, and a readable message is rendered from that data. A scheduled rule's rejection carries the rule and the record it ran for, and reaches the code that called the tick as an exception ([evaluation.md, "Errors, refusals, and retry"](evaluation#errors-refusals-and-retry)).

## What the compiler checks

A spec is valid when its statements are consistent with each other: the rules do not undo each other, and no rule and constraint say opposite things. The compiler does not ask a rule to prove that it can never meet a constraint. A constraint is there to stop what the rule would otherwise do.

**A rule that an act sets off works within the constraints.** The compiler accepts the rule, and the system turns away each act whose rules would leave a forbidden record:

```velle
shape Account as act {
    owner: text
    balance: decimal                  -- what the account holds; rule ApplyWithdrawal lowers it
}

act Withdraw {              -- the act to withdraw; it is not stored
    account: one Account
    amount: decimal
}

-- a constraint on an act that is not stored: read when a Withdraw arrives
never (Withdraw where amount <= 0)

-- a constraint on stored records: read where the transaction closes, after ApplyWithdrawal has run
never (Account where balance < 0)

-- fires for each Withdraw the constraint on the act let through
rule ApplyWithdrawal when Withdraw {
    account.balance = account.balance - amount
}
```

- With 10 in the account, a withdrawal of 10 goes through and leaves 0.
- A withdrawal of 50 is turned away. The rule ran and left the balance at -40, the constraint was read where the transaction closed, and everything the act did was undone. The caller is told which constraint was reached and for which account (`compiler/src/test/kotlin/velle/constraints/RulesWorkWithinConstraintsTest.kt`).

**A constraint on stored records is read where the transaction closes.** A rule may leave a record in the forbidden state in the middle of a transaction when another rule puts the record right before the transaction closes:

```velle
shape Invoice as act {
    total: decimal                    -- what the invoice asks for
    paid: decimal initially 0         -- what has been paid so far
    settled: boolean initially false  -- set once the invoice is paid in full
}

shape Payment as act {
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

-- a constraint on stored records: no transaction closes with such an invoice
never (Invoice where paid >= total and not settled)
```

`ApplyPayment` leaves an invoice paid and not settled. That invoice enters `PaidUnsettled` at the same commit, so `Settle` fires for the invoice inside the same transaction, and the constraint is read after both rules. A payment in full goes through. Narrow `PaidUnsettled` to `paid > total and not settled` and `Settle` no longer fires for an invoice paid exactly, so a payment that pays an invoice exactly is turned away (`compiler/src/test/kotlin/velle/constraints/ConstraintAtTransactionCloseTest.kt`).

**A rule and a constraint that cannot both take effect are an error.** The compiler follows an act's whole transaction, the act's commit and every rule it sets off, and refuses a spec in which a rule can never fire without the transaction closing in a forbidden state:

```velle
shape Order as act { total: decimal }          -- an act for an order

shape Payment as act {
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

> rule 'Ship' and the 'never' (Order where (exists Shipment for this) and (not (exists Payment for this))) cannot both take effect: every firing of 'Ship' leaves a record in the state the constraint forbids, so 'Ship' never fires without its act being turned away, and these steps from an empty system lead to such a firing: (1) an Order act with total 0. Change the condition of 'Ship' so that it does not fire then, or change the constraint

A constraint that turns some acts away is not a contradiction. With `never (Order where exists Shipment for this and total > 1000)` in its place the spec compiles: `Ship` fires for an order of 50, and an order of 2000 is turned away, as its author wrote. The spec is refused only when a sequence of acts from an empty system leads to such a firing. Where the compiler finds records for which every firing leaves a forbidden record, but no sequence it tried leads to them, or cannot settle the question at all, `velle validate` says so in a notice and the spec compiles ([checks.md, V41](checks#v41--a-rule-and-a-constraint-that-cannot-both-take-effect)).

**Every constraint is compiled into the generated code.** No compile-time proof can stop tomorrow's act, so the generated system evaluates the constraint against incoming data and rejects a violating act. The check runs at one of two moments:

- *At the door*, meaning at the act's own commit before any rule runs. Every constraint on an act that is not stored is read here, over the act and the books as the act finds them, so no rule ever runs on an act that such a constraint turns away. A constraint on stored records is read here too when its predicate reads nothing any rule writes, creates, or deletes: the rules cannot change the verdict, so it is evaluated once over the state as it would stand with the act landed, and not again at the end. The key `unique (assay, hoursElapsed)` on `AssayReading` in `examples/peptides/peptides.velle` counts the arriving reading among its assay's readings at the door, so no rule ever runs against a duplicate and the caller gets the refusal the author wrote.
- *At the end of the transaction*, after every rule the act set off has run. Every other constraint is read here.

Nothing is checked twice.

**A constraint on an act that is not stored reads the books as the act finds them.** The constraint may read a field a rule assigns, the act's own rule included:

```velle
shape Prescription as act {
    drugName: text
    remaining: integer                -- how much is left to dispense; rule RecordFill lowers it
}

act FillPrescription {      -- the act to fill; it is not stored
    prescription: one Prescription
    quantity: integer
}

-- a constraint on an act that is not stored: read when a FillPrescription arrives, before RecordFill runs
never (FillPrescription where quantity > prescription.remaining)

-- fires for each FillPrescription the constraint on the act let through
rule RecordFill when FillPrescription {
    prescription.remaining = prescription.remaining - quantity
}

-- a constraint on stored records: read after RecordFill, where the transaction closes
never (Prescription where remaining < 0)
```

- With 8 remaining, a fill of 5 goes through and leaves 3. The constraint read the 8 the act found, not the 3 its rule leaves.
- A fill of 9 is turned away, and `RecordFill` does not run for it.
- The constraint on the act says nothing about the stored prescription afterwards. Nothing of an act is stored, so no later rule can break a constraint on an act that is not stored, and the compiler asks nothing of the rules on its account. In `examples/pharmacy/pharmacy.velle` a fill is turned away above `prescription.quantity`, and the act `CorrectEntry` may later lower that quantity: the fills already accepted stand.
- A sentence about what the act leaves behind belongs on the stored record. `never (Prescription where remaining < 0)` is read after the rule, and would turn the fill of 9 away by itself. Written over the act, `never (FillPrescription where prescription.remaining < 0)` reads the 8 the act found and never turns a fill away.

The same choice decides how to say "a tool is lent to one borrower at a time". `never (Borrow where exists (tool.loans where returnedOn is none))` turns away an act to borrow a tool that is out when the act arrives. `never (Tool where count(loans where returnedOn is none) > 1)` says it of the books, and counts the loan the act's own rule made (`compiler/src/test/kotlin/velle/constraints/RefusalReadsAssignedFieldTest.kt`, `compiler/src/test/kotlin/velle/constraints/RefusalReadsFieldAnotherRequestAssignsTest.kt`).

**The compiler advises when a sentence over an act looks meant for the stored record.** `never (Withdraw where account.balance < 0)` beside rule `ApplyWithdrawal` above is read before the rule lowers the balance. The sentence turns away a withdrawal from an account that is already below zero, and does not stop a withdrawal that takes the account below zero. The compiler advises when three things hold together: the sentence reads nothing of the act but the records the act points at, a rule of the act assigns a field the sentence reads, and the rule could fire and keep the sentence read either way.

> the 'never' (Withdraw where account.balance < 0) is read when a Withdraw arrives, before rule 'ApplyWithdrawal' assigns 'Account.balance'. The sentence turns away a Withdraw that finds the Account in that state, and does not stop a Withdraw that leaves the Account in that state. If the sentence is about the Account once the Withdraw is handled, write the sentence over 'Account' (Reference §21)

`never (Withdraw where amount > account.balance)` draws nothing, since the sentence reads the withdrawal's own amount. `never (CloseAccount where account.status == "closed")` beside the rule that closes the account draws nothing, since that sentence read after the rule would forbid every act ([checks.md, A11](checks#a11--a-sentence-about-a-stored-record-written-over-an-act); `compiler/src/test/kotlin/velle/constraints/SentenceReadBeforeItsRuleAdvisoryTest.kt`).

**One constraint may not cover an act and a stored shape when the two readings could differ.** A shape can be taken with `is` by both ([§9](Reference-09-Composing-refinements#sharing-a-field-across-shapes-is)):

```velle
shape Movement {                      -- what a withdrawal and a fee have in common
    account: one Account
    amount: decimal
}

act Withdraw is Movement {            -- never stored
}

shape Fee is Movement as act {        -- a stored record
}

never (Movement where amount > account.balance)    -- an error beside a rule that lowers the balance
```

Over `Withdraw` the sentence would be read when the act arrives, and over `Fee` where the transaction closes. When a rule changes the balance in between, the two readings differ, and the sentence does not say which one you mean. Write one sentence over each shape: `never (Withdraw where amount > account.balance)` turns away a withdrawal larger than the balance the withdrawal finds, and `never (Fee where account.balance < 0)` turns away a fee that leaves the balance below zero. A sentence that reads nothing a rule changes, such as `never (Movement where amount <= 0)`, means the same at both moments and is accepted ([checks.md, V42](checks#v42--one-sentence-over-an-act-and-a-stored-shape-coarse)).

**A constraint on an `act` that asks `is held` is read when the act arrives, like every constraint on an act that is not stored.** [`is held`](Reference-10-Predicate-expressions) asks whether a required reference points at a record. `never (CloseAccount where seller is held)` in `examples/moderation/moderation.velle` turns away the act to close a seller a payout points at. A rule that deletes needs no such sentence: a required reference is itself a limit, and an act that would leave one pointing at a deleted record is turned away at the end of the transaction ([§12, "Deleting a record that others point at"](Reference-12-Assignment#deleting-a-record-that-others-point-at)).

**A rule that fires without an act must not meet a constraint.** A rule of an act that meets a constraint is the constraint doing its job: someone asked, and that person is told no. A scheduled rule, or one behind an `after commit` boundary, has nobody to tell. The rule's condition and the constraint are both your own statements, and a record the rule applies to, for which the constraint forbids what the rule does, is a business case the spec has not answered. The firing for that record would be turned away tonight and again every night. From `compiler/src/test/resources/diagnostics/V29-firing-breaks-never.velle`:

```velle
shape Order as act { reference: text  placedOn: Date }
shape Payment as act { order: one Order  paidOn: Date }
shape UnpaidOrder = Order where not exists (payments)          -- an order with no payment
shape Cancellation as act { order: one Order  requestedOn: Date }
shape CancelledOrder = Order where exists (cancellations)      -- an order with a cancellation
shape Shipment as act { order: one Order  shippedOn: Date }

-- "a shipment is never for a cancelled order"
never (Shipment where order is CancelledOrder)

-- "each night, cancel every order that has gone unpaid for a week"
rule CancelUnpaid
    when (UnpaidOrder where placedOn < today - 7 days and not exists (cancellations))
    on Nightly {
    Cancellation from { order: this, requestedOn: today }
}
```

Nothing says that an unpaid order has no shipment. An unpaid order that has shipped would be cancelled, which the constraint forbids, so the compiler rejects the spec and names the case:

> rule 'CancelUnpaid' creates a 'Cancellation' on the schedule Nightly, which no act sets off, and the 'never' (Shipment where order is CancelledOrder) forbids that for a record the rule applies to: an Order, and a Shipment with order the Order above. No act is there to be turned away, so the firing would be refused at every tick. Say what happens to such a record: condition 'CancelUnpaid' so that the rule leaves the record alone, or add a constraint under which the record cannot exist (Reference §21)

You answer the case in the spec. Add `and not exists (shipments)` to the rule's condition, and the rule leaves a shipped order alone. Or add `never (Shipment where order is UnpaidOrder)`, and an unpaid order never ships. The compiler works the case out from the conditions you wrote, and never from the records a running system holds. A rule that assigns a field a constraint reads, or deletes a record a constraint reads, is checked the same way ([checks.md, V29](checks#v29--a-firing-with-no-caller-joins-never-induction), [V10](checks#v10--never-obligations-and-spend-tracking), [V26](checks#v26--deleters-join-never-induction)). When the compiler cannot tell whether such a record can exist, the spec compiles and the compiler says in a notice which rule and which constraint it could not decide ([checks.md, N1](checks#n1--a-firing-without-an-act-that-the-compiler-cannot-decide)).

**Rules that create two records where a constraint allows one are rejected.** A constraint can limit a record to one of something: `never (Account where count(OpenDelinquencyFlag where account == this) > 1)` says an account has at most one open flag. The declaration is a constraint on stored records, so an act that would add a second flag is refused. The compiler also checks the rules against it. Two rules that each open a flag, `FlagLow` for an account below 10 and `FlagWatched` for an account above 5, both fire when a report sets an account to 7. Each rule tests `not exists OpenDelinquencyFlag for this`, but both tests are read before either rule has run, so each rule opens a flag. The report would be refused for a reason the caller did not ask about, and the spec never says which of the two rules should open the one flag. The compiler rejects the spec, names the accounts both rules fire for, and offers one fix for each rule (`compiler/src/test/resources/diagnostics/V38-two-rules-partly-overlap.velle`):

> An Account where balance < 10 and balance > 5, and that has no OpenDelinquencyFlag, gets a 'DelinquencyFlag' from two rules, 'FlagLow' and 'FlagWatched'.
> 'never (Account where count(OpenDelinquencyFlag where account == this) > 1)' allows an Account at most one OpenDelinquencyFlag.
> Each of the two rules checks that the Account has no OpenDelinquencyFlag. Both rules check the same Account before either rule creates its 'DelinquencyFlag', so both checks pass, and each rule creates one.
> The spec does not say which of the two rules creates the 'DelinquencyFlag'.
> Say which one:
>   for 'FlagLow' to create the 'DelinquencyFlag', add 'and not (balance < 10)' to the condition of 'FlagWatched';
>   for 'FlagWatched' to create the 'DelinquencyFlag', add 'and not (balance > 5)' to the condition of 'FlagLow'.
> The conditions involved:
>   'Low' is Account where balance < 10
>   'Watched' is Account where balance > 5
>   'FlagLow' fires when (Low where not (exists OpenDelinquencyFlag for this))
>   'FlagWatched' fires when (Watched where not (exists OpenDelinquencyFlag for this))

Each fix says which rule opens the flag for an account between 5 and 10, and the spec then compiles. When every account one rule fires for is one the other rule fires for too, the first rule can never take effect, and the message says so and offers to remove that rule.

The compiler also rejects a rule that fires at the same commit as a rule that opens a flag and, by running first, takes the account into the condition of a second rule that opens one. A rule that sets a negative balance to 0 does this beside a rule that opens a flag for an account at 0 or above. The message offers two fixes. Move the rule that runs first behind the commit with a backup schedule, `after commit, Hourly`, so that the first flag exists before that rule runs. Or keep the first rule from firing for the accounts the rule that runs first changes. A rule that opens a flag on a schedule or behind `after commit` tests its condition again just before it runs, so it is accepted when it tests `not exists OpenDelinquencyFlag for this` and creates one flag for `this`. When the compiler cannot tell whether two rules collide, the spec compiles with a notice, and the limit is still held while the system runs ([checks.md, V38](checks#v38--the-rules-keep-a-limit-of-one-record) and [N2](checks#n2--two-rules-that-may-create-two-records-under-a-limit-of-one); `compiler/src/test/kotlin/velle/constraints/RulesKeepOneRecordLimitTest.kt`).

**Constraints that between them forbid every act are rejected.** `never (Deposit where amount > 5)` beside `never (Deposit where amount <= 5)` leaves no amount a `Deposit` may have, so no deposit could ever be accepted. The two sentences cannot both be meant, and the compiler rejects the spec and names both:

> no 'Deposit' can ever be accepted: every Deposit meets (Deposit where amount > 5) or (Deposit where amount <= 5), each of which the spec forbids; change one of them so that some Deposit meets neither

A constraint that turns away some acts and accepts others is what you wrote, and the compiler says nothing about it. `never (Deposit where amount > 5000)` beside `never (Deposit where amount <= 0)` accepts a deposit of 100. The compiler reads only the constraints checked at the door for this ([checks.md, V40](checks#v40--an-act-every-record-of-which-is-forbidden); `compiler/src/test/kotlin/velle/conditions/ContradictingStatementsTest.kt`).

**A constraint may not read the clock.** Time advancing is a tick without an act, so a constraint over a stored shape whose predicate reads `today` or `now`, directly or through a refinement it names, is an error ([checks.md, V30](checks#v30--a-constraint-that-reads-the-clock-coarse)). The books could age into the forbidden state with no act to refuse. Three ways out:

- State it on an act that is not stored, where the clock is read once at the moment of the act. `never (PlantTrial where trial is not PermittedTrial)` in `examples/peptides/peptides.velle` names the planting act, not the planting record.
- Record the decision as a field the constraint reads instead of the clock.
- Retract it, when the sentence is really a state the business acts on. "An invoice is never unpaid past its due date" is an `OverdueInvoice` refinement and a scheduled rule, not a constraint.

**A constraint that reads a whole shape makes every commit on it take turns.** `never (Waitlist where count(Waitlist) > 20)` in `examples/bookings/bookings.velle` reads every waitlist entry, so two people joining at once are decided one after the other. The compiler warns about such a read unless the `never` or `requires` ends with `tolerates contention`, which says the waiting is intended ([§19](Reference-19-Self-referential-folds-and-tolerates#a-read-over-a-whole-shape-tolerates-contention); [checks.md, A5](checks#a5--contention-width)).

**A key names stored fields.** The compiler rejects `unique` over a field the shape does not declare, a derived property, a timestamp, or a collection, naming the field ([checks.md, V35](checks#v35--a-key-names-stored-fields)).

**A record that arrived without an act is still checked.** A seeded row that already violates a constraint, or has aged into one, is rejected at the next act that reaches it, or thrown at the next tick.

**A constraint the rules cannot move shows a field present.** `never (Submission where parentLabel is some and parent is none)` says `parent` is present on every submission where `parentLabel is some` holds. A rule or property over `Submission`, or over a refinement within it, whose own conditions establish `parentLabel is some`, spelled the same, reads `parent.key` with a plain dot there, and a key filter may compare with `parent.key` ([§10, "Reaching through relationships"](Reference-10-Predicate-expressions#reaching-through-relationships); [checks.md, V11](checks#v11--narrowing-analysis), [V36](checks#v36--a-filter-over-a-key-is-one-record)). Over a static union, or over a shape several shapes take with `is` ([§9, "Sharing a field across shapes"](Reference-09-Composing-refinements#sharing-a-field-across-shapes-is)), the constraint is enforced on every operand or taker and shows the field present on each of them: `never (Content where creditLine is some and source is none)` lets a property of `Post` read `source.name` where `creditLine is some` holds (`examples/gallery/gallery.velle`):

```
shape Submission as act {
    parentLabel: text?
    parent: one Entry?
}

never (Submission where parentLabel is some and parent is none)

rule LinkParent when (Submission where parentLabel is some) {
    Link from { submission: this, parentKey: parent.key }    -- `parent` is present here: the rule's `where` establishes the constraint's condition
}
```

The constraint counts only when no rule can move it: no rule assigns a field it reads, no shape it reads through is deleted, and every part of its predicate is a test, with no `exists` or selection in it. Otherwise the rule restates the consequence, `where parentLabel is some and parent is some`. A condition spelled differently from the constraint's, `not (parentLabel is none)` against `parentLabel is some`, is not matched; the diagnostic that refuses the read names the test to write.

**A constraint the rules cannot move is used by other proofs.** `never (Customer where referrer == this)` is what lets the compiler prove that writes to `customer.tier` and `customer.referrer.tier` from one commit can never land on the same record, which the one-writer check needs ([§12](Reference-12-Assignment); [checks.md, V1](checks#v1--one-writer-disjointness)). A constraint is available to other proofs only when no rule assigns a field the constraint reads and no rule deletes a record of another shape the constraint consults, so that the constraint holds at every moment ([checks.md, V10](checks#v10--never-obligations-and-spend-tracking)).

## Related pages

- [Authorization](Authorization), for constraints on who may commit an act.
- [§4 State and commits](Reference-04-State-and-commits), for acts that are not stored and the act-then-record pattern.
- [§8 Refinements](Reference-08-Refinements), for the `frozen` declaration, which follows the same declare-once model.
- [§11 rule](Reference-11-rule-when-on), for transactions and `after commit`.
- [§19 Self-referential folds and tolerates](Reference-19-Self-referential-folds-and-tolerates), for `tolerates contention` on a constraint that reads a whole shape.
- [patterns.md, "Three answers to one act"](patterns#three-answers-to-one-act), for choosing between refusing an act, recording its refusal, and constraining its result.
