# OQ315 — Whether the error for a scheduled rule says which condition makes a record a problem

**Status:** opened 2026-12-06 from the build of OQ311. Needs Dave's decision: D1 and D2 await him. Nothing is built.

**In plain terms:** When a rule that runs on a schedule would do something that a `never` forbids, the compiler refuses the spec and says which kind of record is involved, such as "an Account". The error does not say what is true of that account, such as "an account that still holds money". This question asks whether the error should say so, and how the compiler finds the words.

**See:** Reference §21, "What the compiler checks", for the rule about scheduled rules. `wiki/Normative/checks.md` V10, V26, and V29, the three checks that print the error. `wiki/Normative/diagnostics.md`, which pins the text of each error. `compiler/src/main/kotlin/velle/validation/NeverProofs.kt`, function `reportFiringWithNobodyAsking`, which writes the error.

---

## 1. What the compiler says today

Since OQ311, a rule that a request sets off is asked nothing about the prohibitions, because the runtime turns the request away. A rule that fires with nobody asking is different: a rule on a schedule, or a rule behind `after commit`. No person is there to be told no, so the firing would be turned away at every tick. The compiler refuses such a rule when the rule applies to some record for which a `never` forbids what the rule does.

Three checks print the error, one for each thing a rule can do.

| Check | What the rule does | The spec that draws the error |
|---|---|---|
| V10 | assigns a field | `compiler/src/test/resources/diagnostics/V10-nightly-assignment-forbidden.velle` |
| V26 | deletes a record | `compiler/src/test/resources/diagnostics/V26-nightly-delete-forbidden.velle` |
| V29 | creates a record | `compiler/src/test/resources/diagnostics/V29-firing-breaks-never.velle` |

**Where the records in the error come from.** No record exists while a spec is compiled. To decide whether a rule can apply to a record that a prohibition forbids the rule's effect for, the compiler asks the SMT solver, a program that searches for values that make a set of conditions true. When such a record can exist, the solver answers with one made-up example: a few records, with a value that the solver chose for every field. This file calls that answer "the solver's example".

The error ends its first sentence by describing the records of the solver's example. The description names the shape of each record and says how the records point at each other, as in "an Order, and a Shipment with order the Order above". The description leaves out the values that the solver chose, which OQ311 D3 decided. Before OQ311 the V29 error printed them: "an Order with placedOn 1970-01-02, and a Shipment with order the Order above at 1970-01-09T06:00:00Z". Those dates were the solver's choices and meant nothing to an author.

The rest of this file calls that part of the error "the description of the records".

### The spec where the description of the records is enough

The V29 spec is `compiler/src/test/resources/diagnostics/V29-firing-breaks-never.velle`.

```velle
act Order { reference: text  placedOn: Date }                  -- A stored order.
act Payment { order: one Order  paidOn: Date }                 -- A stored payment for an order.
shape UnpaidOrder = Order where not exists (payments)          -- An order with no payment.
act Cancellation { order: one Order  requestedOn: Date }       -- A stored cancellation of an order.
shape CancelledOrder = Order where exists (cancellations)      -- An order with a cancellation.
act Shipment { order: one Order  shippedOn: Date }             -- A stored shipment of an order.

-- "A shipment is never for a cancelled order."
never (Shipment where order is CancelledOrder)

-- "Each night, cancel every order that has gone unpaid for a week."
-- The compiler refuses this rule with check V29.
rule CancelUnpaid
    when (UnpaidOrder where placedOn < today - 7 days and not exists (cancellations))
    on Nightly {
    Cancellation from { order: this, requestedOn: today }      -- This line creates the cancellation.
}
```

The error says that the prohibition forbids the cancellation for "an Order, and a Shipment with order the Order above". An author reads that description as "an order that has a shipment", which is the whole problem. Nothing more is needed here.

### The spec where the description of the records is not enough

The V10 spec is `compiler/src/test/resources/diagnostics/V10-nightly-assignment-forbidden.velle`.

```velle
act Account {
    owner: text                          -- The name of the person who owns the account.
    balance: integer                     -- The money the account holds.
    dormant: boolean initially false     -- Whether the account has been marked as unused.
    closed: boolean initially false      -- Whether the account is closed.
}

shape DormantAccount = Account where dormant and not closed   -- An unused account that is still open.

-- "A closed account never has money in it."
never (Account where closed and balance > 0)

transient act MarkDormant {
    account: one Account                 -- The account that a person marks as unused.
}

rule ApplyMarkDormant when MarkDormant {
    account.dormant = true               -- This line marks the account as unused.
}

-- "Each night, close every unused account."
-- The compiler refuses this rule with check V10.
rule CloseDormant when DormantAccount on Nightly {
    closed = true                        -- This line closes the account, whatever the balance is.
}
```

The whole error, as `wiki/Normative/diagnostics.md` pins the text:

> [V10] rule 'CloseDormant' assigns 'Account.closed' on Nightly with nobody asking, and the 'never' (Account where closed and (balance > 0)) forbids that for a record the rule applies to: an Account. No request is there to be turned away, so the firing would be refused at every tick. Say what happens to such a record: condition 'CloseDormant' so that the rule leaves the record alone, or add a prohibition under which the record cannot exist (Reference §21)

The description of the records is "an Account". The error does not say that the account in question is an unused account with a balance above zero. The author has to read the rule and the prohibition together and work that out, and then write one of the two answers: `and balance <= 0` in the rule's condition, or `never (DormantAccount where balance > 0)`.

The V26 spec has the same shortfall. The description of the records there is "a Payment with order the Order below, and an Order", and the error does not say that the order is a shipped one.

## 2. What to decide

Roster of the decisions:

- D1: whether the error says what is true of the record.
- D2: where the compiler gets the words.

### D1. Whether the error says what is true of the record

Should the error of checks V10, V26, and V29 say what is true of the record that makes the record a problem, beyond naming the record's shape?

I recommend yes. OQ311 D3 set the goal that the error names the problem "in the author's own words, so that the author answers the case in the spec", and for the V10 spec the error does not reach that goal.

**If we do it**
- Pro: the author reads the missing condition in the error and writes one of the two answers without working the condition out.
- Pro: the product owner and the engineer see the business situation that they have not discussed yet, which is the reason the compiler refuses the spec at all.
- Con: the compiler has a second thing to get right in each of the three errors. A description that is wrong or incomplete misleads more than today's short description of the records does.

**If we don't**
- Pro: nothing is built, and the error never says more than the compiler has shown to be true.
- Con: for a problem that depends on a number or a flag, the author works the condition out by hand from two statements that may be far apart in the spec.
- Con: the error for the V10 spec stays short of the goal that OQ311 D3 set.

**Decided:**

### D2. Where the compiler gets the words

D2 matters only if D1 is yes. Which of the three sources below should the compiler use? Each is shown against the V10 spec of section 1. None of the three is built, so each proposed text is a sketch.

**Option A: the prohibition, read as the rule leaves the record.** The compiler takes the prohibition's condition, `closed and balance > 0`, and puts in what the rule assigns, `closed = true`. What remains is `balance > 0`. The error names the record by the rule's own condition and adds what remains:

> ... forbids that for a record the rule applies to: a DormantAccount where balance > 0.

- Pro: every word comes from the spec, and the condition is the one that the author negates to answer the error.
- Pro: none of the solver's chosen values appears, as OQ311 D3 decided.
- Con: this works for an assignment. For a delete or a create, nothing is put in for a field. The compiler would need a sentence of its own for each kind, such as "an Order where shipped, whose only Payment is the one that the rule deletes". Those errors would keep today's description of the records until such sentences are designed.
- Con: when the rule assigns a computed value, what remains reads less plainly. For a rule that assigns `balance = balance - fee` beside `never (Account where balance < 0)`, what remains is `balance - fee < 0`, which is correct and takes a moment to read.

**Option B: the solver's example, with the values that the solver chose.** The error describes the account of the solver's example, values included:

> ... forbids that for a record the rule applies to: an Account with dormant true, closed false, and balance 1.

- Pro: the same code serves all three checks, because the solver always returns an example.
- Pro: the example is concrete, and an author can check the example against the spec by hand.
- Con: the error shows a value that the solver chose, which OQ311 D3 decided against. The value 1 is the solver's choice, and an author may read the error as being about a balance of 1.
- Con: fields that have nothing to do with the problem appear too, since the solver gives every field a value. The compiler would have to choose which fields to print.

**Option C: the fields that the rule's condition says nothing about.** The compiler names each field that the prohibition reads and the rule's condition does not:

> ... forbids that for a record the rule applies to: an Account. The prohibition reads 'Account.balance', and the condition of 'CloseDormant' says nothing about 'balance'.

- Pro: the same code serves all three checks. For the V26 spec the error would say that the condition of `DropDisputed` says nothing about `Order.shipped`.
- Pro: none of the solver's chosen values appears, and the error points at the exact word that is missing from the rule's condition.
- Con: the error names a field and does not state the condition. The author still works out that the condition is `balance > 0`.
- Con: when both statements read the same field with different limits, such as a rule on `balance > -5` beside a prohibition on `balance > 0`, no field is left to name, and the error falls back to today's description of the records. That spec has not been run.

I recommend option A for assignments, with today's description of the records kept for a delete and a create until a spec shows that the description falls short there. Option A is the only one that states the condition in the author's words, and the V10 spec is the one where today's error falls short most plainly. Options A and C can also be combined, with C used where A has nothing to put in.

#### Proposed changes

- `compiler/src/main/kotlin/velle/validation/NeverProofs.kt`: `reportFiringWithNobodyAsking` writes the record's description from the chosen source.
- `wiki/Normative/diagnostics.md`: regenerated, with the new text of the V10 error and of any other error that changes.
- `wiki/Normative/checks.md` V10, V26, V29: one sentence each on what the error says of the record.
- `compiler/src/test/kotlin/velle/NeverProofTest.kt`: a test for each kind of rule that pins what the error says of the record.

**Decided:**

## 3. Work items

- [ ] Build D2's chosen source once D1 and D2 are decided.
