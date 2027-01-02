# OQ60 — Which acts should Velle store?

**Status:** opened 2026-10-14, rewritten in plain words 2027-01-01. Needs Dave's decision: D1 is decided, and D2 awaits him.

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

### D2. Velle keeps storing an act by default, and the compiler advises when nothing reads a stored act

When an author writes `act` and only a rule ever reads the act, as the act arrives, does the compiler advise the author to write `transient act`? The recommendation is yes, and that the default stays as it is.

The spec, from `examples/billing/billing.velle` as it stood before D1:

```
shape Customer {
    name: text
    email: text
}

act CorrectEmail {                        -- stored, because the author did not write `transient`
    customer: one Customer
    corrected: text
}

rule ApplyEmailCorrection when CorrectEmail {   -- the only thing that reads the act
    customer.email = corrected
}
```

The advisory would say that `CorrectEmail` is stored and that nothing in the spec reads the act after `ApplyEmailCorrection` has run.

**If the default stays and the compiler advises**
- Pro: eight of the nine acts in §1 would have been caught. The ninth, `ChangeShippingAddress`, is pointed at by its outcome records.
- Pro: a plain record that somebody enters, such as a `Customer`, still needs no rule.
- Con: an author may store an act only so that a person can look the act up. The advisory would be wrong for that author, and Velle has no spelling today that says "stored on purpose".

**If acts become transient by default**
- Pro: an author never stores an act by accident.
- Con: an author must write a word for each of the 82 acts in the examples that are records, or write a rule that copies each one into a shape.
- Con: every existing spec changes its meaning.

**If nothing changes**
- Pro: no work.
- Con: the next author who does not know about `transient` stores the act, as these examples did.

#### Proposed changes

- `wiki/Normative/checks.md` gains the advisory, and the compiler reports the act and the rule by name.
- Velle gains a spelling that says an act is stored on purpose, which silences the advisory. The spelling is not designed.

## 3. Work items

- [ ] Make the nine acts of D1 transient. This is built as the task `transient-example-acts`.
- [ ] Build D2, once decided.
