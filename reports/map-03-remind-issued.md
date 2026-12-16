# Refinement map: 03-remind-issued

The map took 59 ms, with prohibitions set to all. Every relationship below is proven by the tableau, or shown by one of the tableau's sketches. Anything else is reported as not settled.

Closing: 25 questions tried to close collections, 25 ended in a checked example, 0 did not, 26 members were added, 0 stopped at a cap, 23 ms.

## Invoice

Invoice has 5 refinements. 3 pairs never overlap without covering every record, 1 refinement is always a case of another, 5 pairs partly overlap.

### Hierarchy

- PaidInvoice
- OverdueInvoice
  - ActionableOverdue
- IssuedInvoice
  - ActionableOverdue (listed again, a case of several refinements)
- ArchivedInvoice

### Pairs

| A | B | relationship | evidence |
|---|---|---|---|
| PaidInvoice | OverdueInvoice | PaidInvoice and OverdueInvoice never overlap. | Proven impossible, PaidInvoice and OverdueInvoice together: this.balance (= (this.total (= sum(#1 LineItem related to this by LineItem.invoice, amount)) - sum(#2 Payment related to this by Payment.invoice, amount))) <= 0 must hold (from part 1, through the definition of PaidIn...<br>Shown possible, PaidInvoice outside OverdueInvoice: a checked example of 3 records (Invoice, LineItem, Payment)<br>Shown possible, OverdueInvoice outside PaidInvoice: a checked example of 2 records (Invoice, LineItem)<br>Shown possible, outside both: a checked example of 1 record (Invoice)<br>Example, PaidInvoice outside OverdueInvoice: #0 Invoice (this): due=2024-10-04, reference="text 1", issuedOn=2024-10-04T00:00; #1 LineItem (a LineItem of this): description="text 2", price=1, quantity=1, invoice=#0; #2 Payment (a Payment of this): amount=1, receivedOn=2024-10-04T00:00, invoice=#0 |
| PaidInvoice | ActionableOverdue | PaidInvoice and ActionableOverdue never overlap. | Proven impossible, PaidInvoice and ActionableOverdue together: this.balance (= (this.total (= sum(#1 LineItem related to this by LineItem.invoice, amount)) - sum(#2 Payment related to this by Payment.invoice, amount))) <= 0 must hold (from part 1, through the definition of PaidIn...<br>Shown possible, PaidInvoice outside ActionableOverdue: a checked example of 3 records (Invoice, LineItem, Payment)<br>Shown possible, ActionableOverdue outside PaidInvoice: a checked example of 3 records (Invoice, Issuance, LineItem)<br>Shown possible, outside both: a checked example of 1 record (Invoice)<br>Example, PaidInvoice outside ActionableOverdue: #0 Invoice (this): due=2024-10-04, reference="text 1", issuedOn=2024-10-04T00:00; #1 LineItem (a LineItem of this): description="text 2", price=1, quantity=1, invoice=#0; #2 Payment (a Payment of this): amount=1, receivedOn=2024-10-04T00:00, invoice=#0 |
| PaidInvoice | IssuedInvoice | PaidInvoice and IssuedInvoice partly overlap. | Shown possible, PaidInvoice and IssuedInvoice together: a checked example of 4 records (Invoice, Issuance, LineItem, Payment)<br>Shown possible, PaidInvoice outside IssuedInvoice: a checked example of 3 records (Invoice, LineItem, Payment)<br>Shown possible, IssuedInvoice outside PaidInvoice: a checked example of 2 records (Invoice, Issuance)<br>Shown possible, outside both: a checked example of 1 record (Invoice)<br>Example, PaidInvoice and IssuedInvoice together: #0 Invoice (this): due=2024-10-04, reference="text 1", issuedOn=2024-10-04T00:00; #1 Issuance (an Issuance of this): invoice=#0; #2 LineItem (a LineItem of this): description="text 2", price=1, quantity=1, invoice=#0; #3 Payment (a Payment of this): amount=1, receivedOn=2024-10-04T00:00, invoice=#0 |
| PaidInvoice | ArchivedInvoice | PaidInvoice and ArchivedInvoice partly overlap. | Shown possible, PaidInvoice and ArchivedInvoice together: a checked example of 4 records (Invoice, ArchiveRequest, LineItem, Payment)<br>Shown possible, PaidInvoice outside ArchivedInvoice: a checked example of 3 records (Invoice, LineItem, Payment)<br>Shown possible, ArchivedInvoice outside PaidInvoice: a checked example of 2 records (Invoice, ArchiveRequest)<br>Shown possible, outside both: a checked example of 1 record (Invoice)<br>Example, PaidInvoice and ArchivedInvoice together: #0 Invoice (this): due=2024-10-04, reference="text 1", issuedOn=2024-10-04T00:00; #1 ArchiveRequest (an ArchiveRequest of this): invoice=#0; #2 LineItem (a LineItem of this): description="text 2", price=1, quantity=1, invoice=#0; #3 Payment (a Payment of this): amount=1, receivedOn=2024-10-04T00:00, invoice=#0 |
| OverdueInvoice | ActionableOverdue | ActionableOverdue is always an OverdueInvoice, and strictly so: some OverdueInvoice is not an ActionableOverdue. | Shown possible, OverdueInvoice and ActionableOverdue together: a checked example of 3 records (Invoice, Issuance, LineItem)<br>Shown possible, OverdueInvoice outside ActionableOverdue: a checked example of 2 records (Invoice, LineItem)<br>Proven impossible, ActionableOverdue outside OverdueInvoice: this must be an OverdueInvoice (from part 1, through the definition of ActionableOverdue), and must not be one (from part 2).<br>Shown possible, outside both: a checked example of 1 record (Invoice)<br>Example, OverdueInvoice and ActionableOverdue together: #0 Invoice (this): due=1970-01-01, reference="text 1", issuedOn=2024-10-04T00:00; #1 Issuance (an Issuance of this): invoice=#0; #2 LineItem (a LineItem of this): description="text 2", price=1, quantity=1, invoice=#0; today = 1970-01-02; now = 1970-01-02T12:00 |
| OverdueInvoice | IssuedInvoice | OverdueInvoice and IssuedInvoice partly overlap. | Shown possible, OverdueInvoice and IssuedInvoice together: a checked example of 3 records (Invoice, Issuance, LineItem)<br>Shown possible, OverdueInvoice outside IssuedInvoice: a checked example of 2 records (Invoice, LineItem)<br>Shown possible, IssuedInvoice outside OverdueInvoice: a checked example of 2 records (Invoice, Issuance)<br>Shown possible, outside both: a checked example of 1 record (Invoice)<br>Example, OverdueInvoice and IssuedInvoice together: #0 Invoice (this): due=1970-01-01, reference="text 1", issuedOn=2024-10-04T00:00; #1 Issuance (an Issuance of this): invoice=#0; #2 LineItem (a LineItem of this): description="text 2", price=1, quantity=1, invoice=#0; today = 1970-01-02; now = 1970-01-02T12:00 |
| OverdueInvoice | ArchivedInvoice | OverdueInvoice and ArchivedInvoice partly overlap. | Shown possible, OverdueInvoice and ArchivedInvoice together: a checked example of 3 records (Invoice, ArchiveRequest, LineItem)<br>Shown possible, OverdueInvoice outside ArchivedInvoice: a checked example of 2 records (Invoice, LineItem)<br>Shown possible, ArchivedInvoice outside OverdueInvoice: a checked example of 2 records (Invoice, ArchiveRequest)<br>Shown possible, outside both: a checked example of 1 record (Invoice)<br>Example, OverdueInvoice and ArchivedInvoice together: #0 Invoice (this): due=1970-01-01, reference="text 1", issuedOn=2024-10-04T00:00; #1 ArchiveRequest (an ArchiveRequest of this): invoice=#0; #2 LineItem (a LineItem of this): description="text 2", price=1, quantity=1, invoice=#0; today = 1970-01-02; now = 1970-01-02T12:00 |
| ActionableOverdue | IssuedInvoice | ActionableOverdue is always an IssuedInvoice, and strictly so: some IssuedInvoice is not an ActionableOverdue. | Shown possible, ActionableOverdue and IssuedInvoice together: a checked example of 3 records (Invoice, Issuance, LineItem)<br>Proven impossible, ActionableOverdue outside IssuedInvoice: this must be an IssuedInvoice (from part 1, through the definition of ActionableOverdue), and must not be one (from part 2).<br>Shown possible, IssuedInvoice outside ActionableOverdue: a checked example of 2 records (Invoice, Issuance)<br>Shown possible, outside both: a checked example of 1 record (Invoice)<br>Example, ActionableOverdue and IssuedInvoice together: #0 Invoice (this): due=1970-01-01, reference="text 1", issuedOn=2024-10-04T00:00; #1 Issuance (an Issuance of this): invoice=#0; #2 LineItem (a LineItem of this): description="text 2", price=1, quantity=1, invoice=#0; today = 1970-01-02; now = 1970-01-02T12:00 |
| ActionableOverdue | ArchivedInvoice | ActionableOverdue and ArchivedInvoice never overlap. | Proven impossible, ActionableOverdue and ArchivedInvoice together: this must be an ArchivedInvoice (from part 2), and must not be one (from part 1, through the definition of ActionableOverdue).<br>Shown possible, ActionableOverdue outside ArchivedInvoice: a checked example of 3 records (Invoice, Issuance, LineItem)<br>Shown possible, ArchivedInvoice outside ActionableOverdue: a checked example of 2 records (Invoice, ArchiveRequest)<br>Shown possible, outside both: a checked example of 1 record (Invoice)<br>Example, ActionableOverdue outside ArchivedInvoice: #0 Invoice (this): due=1970-01-01, reference="text 1", issuedOn=2024-10-04T00:00; #1 Issuance (an Issuance of this): invoice=#0; #2 LineItem (a LineItem of this): description="text 2", price=1, quantity=1, invoice=#0; today = 1970-01-02; now = 1970-01-02T12:00 |
| IssuedInvoice | ArchivedInvoice | IssuedInvoice and ArchivedInvoice partly overlap. | Shown possible, IssuedInvoice and ArchivedInvoice together: a checked example of 3 records (Invoice, Issuance, ArchiveRequest)<br>Shown possible, IssuedInvoice outside ArchivedInvoice: a checked example of 2 records (Invoice, Issuance)<br>Shown possible, ArchivedInvoice outside IssuedInvoice: a checked example of 2 records (Invoice, ArchiveRequest)<br>Shown possible, outside both: a checked example of 1 record (Invoice)<br>Example, IssuedInvoice and ArchivedInvoice together: #0 Invoice (this): due=2024-10-04, reference="text 1", issuedOn=2024-10-04T00:00; #1 Issuance (an Issuance of this): invoice=#0; #2 ArchiveRequest (an ArchiveRequest of this): invoice=#0 |

### Diagram

```mermaid
graph TD
  PaidInvoice["PaidInvoice"]
  OverdueInvoice["OverdueInvoice"]
  ActionableOverdue["ActionableOverdue"]
  IssuedInvoice["IssuedInvoice"]
  ArchivedInvoice["ArchivedInvoice"]
  ActionableOverdue --> OverdueInvoice
  ActionableOverdue --> IssuedInvoice
  OverdueInvoice -. never overlap .- PaidInvoice
  ActionableOverdue -. never overlap .- ArchivedInvoice
```

## Receipt

Receipt has 1 refinement. There are no pairs to compare.

### Hierarchy

- UnemailedReceipt

### Pairs

There are no pairs to compare.

### Diagram

```mermaid
graph TD
  UnemailedReceipt["UnemailedReceipt"]
```

## ChangeDueDate

ChangeDueDate has 2 refinements. 1 pair splits the ChangeDueDate records between them.

### Hierarchy

- ApplicableDueChange
- RefusedDueChange

### Pairs

| A | B | relationship | evidence |
|---|---|---|---|
| ApplicableDueChange | RefusedDueChange | ApplicableDueChange and RefusedDueChange split the records between them: every record is in exactly one of the two. | Proven impossible, ApplicableDueChange and RefusedDueChange together: this.invoice must be an IssuedInvoice (from part 2, through the definition of RefusedDueChange), and must not be one (from part 1, through the definition of ApplicableDueChange).<br>Shown possible, ApplicableDueChange outside RefusedDueChange: a checked example of 2 records (ChangeDueDate, Invoice)<br>Shown possible, RefusedDueChange outside ApplicableDueChange: a checked example of 3 records (ChangeDueDate, Invoice, Issuance)<br>Proven impossible, outside both: this.invoice must be an IssuedInvoice (from part 1, through the negation of the definition of ApplicableDueChange), and must not be one (from part 2, through the negation of the definition of RefusedDueChange).<br>Example, ApplicableDueChange outside RefusedDueChange: #0 ChangeDueDate (this): newDue=2024-10-04, invoice=#1; #1 Invoice (this.invoice): due=2024-10-04, reference="text 1", issuedOn=2024-10-04T00:00 |

### Diagram

```mermaid
graph TD
  ApplicableDueChange["ApplicableDueChange"]
  RefusedDueChange["RefusedDueChange"]
  ApplicableDueChange -. split .- RefusedDueChange
```

## Facts that the rules keep

The map also asked its questions with the facts that the rules keep, which the checker proves by induction over the transactions (the same search that the refusal report makes). The search took 4 ms. A fact holds in every state that the acts and the rules can produce. Candidates that the search could not prove are left out (0 of them). The answers as written stay the primary answers.

- bound `Customer.largestPayment >= 0` (id 1000000).
  - rule AdmitCustomer creates Customer with the starting value 0, which never breaks the bound
  - rule TrackLargestPayment assigns invoice.customer.largestPayment = max(invoice.customer.largestPayment, amount), which keeps the bound when the old value meets the bound
- bound `LineItem.quantity > 0` (id 1000001).
  - the act LineItem: the prohibitions about LineItem give quantity > 0
  - no rule writes LineItem.quantity
- bound `Payment.amount > 0` (id 1000002).
  - rule RecordPayment creates Payment with amount = amount, which never breaks the bound (using the prohibition 2: never (SubmitPayment where amount <= 0))
  - no rule writes Payment.amount

## Relationships that the rules make stronger

The facts change no relationship.
