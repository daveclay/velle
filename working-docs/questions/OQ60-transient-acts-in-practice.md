# OQ60 — Which acts should Velle store?

**Status:** opened 2026-10-14, rewritten in plain words 2027-01-01. Needs no further decision: D1, D2, and D3 are decided.

**In plain terms:** an act is something a person or another system does, such as correcting an email address. Velle stores every act unless the author writes `transient act`. Several examples store an act that nobody ever looks at again, because they were written before `transient` existed.

**See:** Reference §4, "Transient acts" (what `transient` does) · `wiki/Normative/checks.md` A4 (the warning about a rule on a stored act that can fire again when other data changes)

---

## 1. What the examples do today

Leaving out the edited copies of billing in `examples/billing/changes/`, the specs under `examples/` declare 91 stored acts and 59 transient ones. A stored act earns its place in one of two ways:

- **The act is the record the business keeps**, such as `Customer`, `Order`, `Shipment`, or `Scouting`.
- **A condition reads the act later.** `Issuance` in `examples/billing/billing.velle` is what makes an invoice an `IssuedInvoice`. `ReopenTicket` in `examples/membership/membership.velle` is what makes a ticket stop being a `ClosedTicket`.

Nine stored acts do neither. A rule handles each one when the act arrives, and nothing needs the act afterwards:

| File | Act | What the rule does with the act |
|---|---|---|
| `examples/billing/billing.velle` | `CorrectEmail` | sets the customer's email |
| `examples/loyalty/loyalty.velle` | `Enrollment` | creates a `SafetyWaiver` and an `OrientationRecord` |
| `examples/payments/payments.velle` | `CardUpdate` | sets the customer's card |
| `examples/payments/payments.velle` | `ManualCharge` | creates a `ChargeAttempt` |
| `examples/payments/payments.velle` | `ExtensionRequest` | creates a `PaymentExtension` |
| `examples/payments/payments.velle` | `ChangeShippingAddress` | sets the order's address, or records a refusal |
| `examples/partition-drift/partition_drift.velle` | `LockNote`, `UnlockNote` | set the note's `locked` flag |
| `examples/partition-drift/partition_drift.velle` | `RenameText` | sets the note's text |

`ChangeShippingAddress` is the one that costs the author something. Because the act is stored, the spec needs an extra condition to keep an act that was handled last week from being handled again when the order changes.

Two more stored acts stay as they are. `BareEdit` and `SafeEdit` in `examples/partition-drift/partition_drift.velle` exist to show what goes wrong with a stored act, and how an author who must store the act avoids the problem.

## 2. What to decide

### D1. The nine acts become transient · Decided 2027-01-01

Should an example store an act only when the act is a record the business keeps, or when a condition reads the act later?

#### Proposed changes

- The nine acts in the table above are declared `transient act`, in their specs and in the copies of billing under `examples/billing/changes/`.
- In `examples/payments/payments.velle`, the two outcome records of an address change hold the order and the new address, in place of a reference to the act. The shape `UnhandledAddressChange` is deleted.
- `wiki/Normative/GLOSSARY.md` points at `SafeEdit` in `examples/partition-drift/partition_drift.velle` for the way to handle a stored act once.

**Decided:** yes, 2027-01-01. Dave: "Business (and therefore the examples) typically only store an `act` if it's the same as a model, or exists to fulfill an intentional guard." The stored acts were not a design choice. They were written before an act could be transient.

### D2. An act is never stored, and a stored shape that an act can create says `as act` · Decided 2027-01-01

Does Velle have three separate spellings, one for a shape that only a rule creates, one for a shape that somebody outside the system creates, and one for an act that is never stored? The recommendation is yes.

The three spellings, with shapes taken from `examples/billing/billing.velle`. The spelling `as act` is new, and `shape Customer` is created by a rule in that file today:

```
shape Receipt {                    -- stored; only a rule creates one
    invoice: one Invoice
}

shape Customer as act {            -- stored; someone outside the system creates one
    name: text
    email: text
}

act CorrectEmail {                 -- never stored; a rule handles the act as it arrives
    customer: one Customer
    corrected: text
}

rule ApplyEmailCorrection when CorrectEmail {
    customer.email = corrected
}
```

Today `act` stores the act, and `transient act` does not.

**If we do it**
- Pro: the word says what happens. `shape` always means stored, and `act` alone never does. This is the design principle that an incoming act is an input to the state and not a member of the state.
- Pro: an author cannot store an act by leaving a word out.
- Pro: most old specs are refused, so the change of meaning is noticed. An `act` that no rule answers is refused by V18 (every act that is not stored gets an answer), and an `act` that a record points at is refused by V17 (nothing later depends on an act that is not stored).
- Con: every spec is rewritten. In the examples, 82 stored acts become `shape ... as act`, and 68 transient acts lose the word `transient`.
- Con: an old `act` that a rule answers, and that nothing reads later, changes from stored to not stored with no message.
- Con: `transient` stays in the language for a field, because a stored order still carries a card number that is not stored.

**If we don't**
- Pro: no spec changes.
- Con: an author who leaves out `transient` stores the act, as the nine examples in §1 did.

#### Proposed changes

- The grammar accepts `shape Name is Other as act by Staff { ... } with parts`. The words `is`, `by`, and `with` stay optional and keep today's meaning. `by` and `with` are allowed on a shape only where they are allowed on an act today.
- `act Name { ... }` declares an act that is never stored.
- `transient act` is no longer accepted. The message says to write `act`.
- `transient` on a field is accepted in a `shape ... as act`.
- Every spec, page of the wiki, compiler message, and page of the design skill uses the new spellings.

**Decided:** yes, 2027-01-01. Dave: "an act that's also a stored shape needs to be explicit: `shape Foo as act {`". He confirmed that a plain `act` is never stored and that `transient act` is removed. This replaces the first proposal of D2, which was an advisory from the compiler.

### D3. A child shape of an act is written `transient shape` · Decided 2027-01-01

Does a shape that arrives with an act, and is not stored, say so with `transient shape`, and does the compiler refuse a plain `shape` there? The recommendation is yes.

The spec, from `examples/orders/orders.velle`, shortened and in the new spelling:

```
act PriceRequest {                 -- submitted from outside, and not stored
    customer: one Customer
} with requestedItems

transient shape RequestedItem {    -- arrives inside a PriceRequest, and is not stored
    priceRequest: one PriceRequest
    product: one Product
    quantity: integer
}
```

A child is not `as act`, because nobody submits a `RequestedItem` alone. The children of a stored shape stay plain, because the children are stored with their parent.

**If we do it**
- Pro: a plain `shape` always means stored, with no exception for the children of an act.
- Pro: an author who forgets the word gets an error, and never stores a child by accident.
- Con: the author writes one more word on each child of an act.

**If we don't**
- Pro: no extra word.
- Con: a reader learns that `RequestedItem` is not stored only by finding the parent and seeing that the parent is an act.

#### Proposed changes

- The grammar accepts `transient shape Name { ... }`.
- The compiler refuses a plain `shape` in the `with` of an `act`. The message says to write `transient shape`.
- The compiler refuses a `transient shape` that no `act` carries. What else a `transient shape` may be is for OQ94 to decide.

**Decided:** yes, 2027-01-01. Dave: "`transient shape` implies the same concept: a shape that isn't stored. I'm hesitant to call it `as act` because it's not an `act` itself." A plain `shape` under an act is refused for now. Whether such a child may be stored while the act is not stays with OQ94 D2.

## 3. The build

About 320 files declare an act, in `examples/`, `wiki/`, `skills/`, `compiler/src/test/`, `prover/`, and `working-docs/`. A script rewrites them in one pass, from the old spelling to the new one, and the meaning of every spec stays the same. The generated Kotlin changes only where the generated text quotes the spec.

## 4. Work items

- [x] Make the nine acts of D1 transient, as the task `transient-example-acts`.
- [x] Change the grammar, the parser, and the printer, and give `transient act` a message that says what to write.
- [x] Rewrite every spec and every spec quoted in a test, with a script that leaves each spec's meaning the same.
- [x] Change the words of the compiler's messages, `velle describe`, and the diagrams where they name a transient act or a stored act.
- [x] Update the wiki, with Reference §3 and §4 first, and the design skill.
- [x] Pin with tests the new spellings, the message for `transient act`, the refusal of a plain `shape` under an act, and the refusal of an old stored act that nothing answers.
