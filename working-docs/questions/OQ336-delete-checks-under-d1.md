# OQ336 — Which refusals of the checks of deleting a record stay errors

**Status:** opened 2026-12-30 from OQ333's build question B2, when Dave split the question into separate decisions and noted that the question has little to do with replacing Z3. Needs no decision: D1 to D7 are decided. The build of §3 is merged except for the work item that D7 decided.

**In plain terms:** The compiler checks every rule that deletes a record. Some of those checks refuse a spec because of how the spec is written, and some refuse because the prover could not prove the delete safe. This OQ decides, check by check, which refusals stay errors, which are judged record by record, and which become notices that let the spec compile.

**See:** `wiki/Normative/checks.md`, the category "Deleting a record" (V23, V24, V25, V28); Reference §12, "Deletion"; OQ333's D1, which makes a question the prover cannot settle a notice; the specs under `compiler/src/test/resources/diagnostics/` named below.

---

## 1. What runs today

OQ333's D1 decided (2026-12-15) that where the prover cannot tell whether a spec is safe, the compile does not fail, and a notice says what the compiler could not check. The four checks of deleting a record (`wiki/Normative/checks.md`, "Deleting a record": V23, V24, V25, and V28) refuse in two ways, and OQ333's D1 meets each way differently.

- **A refusal by form.** The check refuses because of how the spec is written, and asks the prover nothing. OQ333's D1 does not reach such a refusal, because no question is left open. D1, D2, and D4 ask whether each of these refusals stays.
- **A refusal because the prover could not prove something.** The check asks the prover a question and refuses when the answer is "cannot tell". OQ333's D1 turns that refusal into a notice. D3, D5, and D6 ask whether OQ333's D1 holds for each check, since each lets a different failure reach the runtime.

`checks.md` marks V23, V24, and V25 *coarse*: each check refuses a whole pattern, although some specs of the pattern would run fine, because the compiler does not yet tell those specs apart. The catalogue specs below are under `compiler/src/test/resources/diagnostics/`.

## 2. What to decide

### D1. A delete that one rule's body cannot carry out stays an error (V23) · Decided 2026-12-30

Does V23 keep refusing, as an error, a delete that a single rule's body writes in a form the runtime cannot carry out?

V23 refuses five forms in one body, and asks the prover nothing about any of them:

- a delete through a collection (`V23-delete-through-collection.velle`);
- a delete of a value that is not a record (`V23-delete-a-value.velle`);
- a delete of a transient act, which is gone when its transaction ends anyway (`V23-delete-transient-act.velle`);
- two deletes of one record in one body (`V23-delete-twice.velle`);
- a write to a record and a delete of the same record in one body (`V23-assign-and-delete.velle`).

```
act Order { code: text }                                  -- the compiler keeps each Order as a record
shape LineItem { order: one Order? initially required,    -- a stored record that points at one Order
                 sku: text }
transient act Wipe { order: one Order }                   -- a request, gone when its transaction ends
rule ApplyWipe when Wipe { delete order.lineItems }       -- V23 refuses: the delete reaches many records at once
```

A rule deletes one record per firing. A rule that should delete every line item is written over `LineItem`, with a condition that picks the line items to delete.

**Recommendation:** yes. Each form has no meaning the runtime can carry out, and the design principle "the compiler errors when a statement's meaning is undefined" makes each an error. The message already says how to restructure the spec.

**If V23 keeps the errors**
- Pro: the author learns at the compile how to restructure the spec.
- Con: none that a spec can show. No spec of these forms runs.

**If the errors become notices**
- Pro: none.
- Con: a spec compiles whose rule the runtime cannot carry out.

**Decided:** a delete through a collection is allowed (Dave, 2026-12-30). `delete order.lineItems` is the only way to delete several records, and authors need one. The compiler treats the statement as a delete of each record in the collection, and every check of deleting a record judges the statement as it judges a delete of one record. V24 (deleting a record) checks whether each record could be held by a required reference, as if any record of the collection could be. The other four forms of this decision, a delete of a value, a delete of a transient act, two deletes of one record in one body, and a write and a delete of one record in one body, stay errors (Dave, 2026-12-30). For a rule that fires without a request and deletes through a collection, V24 accepts a filter on the delete, such as `delete (order.lineItems where this is not held)`, as the way to say that records still pointed at are skipped (Dave, 2026-12-30).

### D2. A write and a delete of one shape in two rules at one commit are judged by record, not by shape (V23) · Decided 2026-12-30

Does V23 stop refusing every write and delete of one shape that two rules make at one commit, and refuse only when the prover shows that the two can reach the same record?

Today V23 judges the case by shape. Two rules that one request sets off, of which one writes a field of a Task and the other deletes a Task, are refused, even when the two Tasks are always different records (`V23-writer-beside-deleter.velle`):

```
act Task { name: text, done: boolean initially false }   -- a Task record
transient act Drop { task: one Task, other: one Task }   -- a request naming two Tasks
rule Mark when Drop { other.done = true }                 -- writes the Task named "other"
rule DropIt when Drop { delete task }                     -- deletes the Task named "task": V23 refuses
```

The prover can ask whether `other` and `task` can be the same record. In this spec they can, since nothing keeps them apart, so the prover shows an example, and V23 refuses with the example in the message. In a spec whose conditions keep the two apart, such as `never (Drop where task == other)`, the prover proves the two different, and the spec compiles. When the prover cannot tell, OQ333's D1 makes the result a notice.

**Recommendation:** yes. A write and a delete of two different records have a clear meaning, and the coarse refusal turns away specs that run fine. Judging by record is what the prover now makes possible.

**If V23 judges by record**
- Pro: a spec whose rules touch different records of one shape compiles.
- Pro: a refusal shows the example in which the two rules reach one record.
- Con: when the prover cannot tell, the spec compiles with a notice, and the runtime may meet a write and a delete of one record at one commit. What the runtime does then is not pinned by any test today; the build would pin the runtime's refusal of such a transaction.

**If V23 keeps judging by shape**
- Pro: no spec with a write and a delete of one shape at one commit ever reaches the runtime.
- Con: specs that run fine stay refused, and the author must split the request in two.

**Decided:** V23 refuses unless the prover proves that the two rules reach different records (Dave, 2026-12-30). This is the stricter reading, and it replaces the recommendation's notice for the case the prover cannot tell. When the prover shows that the two rules can reach one record, the message shows the example. A spec that can say the records differ is accepted, such as this merge:

```
act Account { owner: text, balance: decimal initially 0 }       -- an Account record
transient act Merge { survivor: one Account,                    -- the account that stays
                      duplicate: one Account }                  -- the account that goes away
never (Merge where survivor == duplicate)                       -- refuses a merge of an account with itself
rule KeepTotal when Merge {
    survivor.balance = survivor.balance + duplicate.balance     -- writes the surviving account
}
rule DropDuplicate when Merge { delete duplicate }              -- deletes the other account: accepted
```

Without the `never`, the prover shows a request that names one account twice, and V23 refuses the spec with that example.

### D3. Two rules that may delete one record at one commit follow OQ333's D1 (V23) · Decided 2026-12-30

When two rules that one request sets off each delete a record of one shape, and the prover cannot tell whether the two can be the same record, is the result a notice, as OQ333's D1 decides?

```
act Task { name: text }                                    -- a Task record
transient act Drop { task: one Task, other: one Task }     -- a request naming two Tasks
rule DropFirst when Drop { delete task }                   -- deletes the Task named "task"
rule DropSecond when Drop { delete other }                 -- deletes the Task named "other"
```

In `V23-two-deleters.velle` the prover shows the example in which `task` and `other` are one Task, so V23 refuses with the example. The question is only about a spec for which the prover cannot tell.

**Recommendation:** yes, a notice, provided the runtime turns away a transaction that deletes one record twice. No test pins that today, and the build would add one. A request turned away reaches a human with what was rejected and why, so nothing is lost or corrupted.

**If D1 holds here**
- Pro: the rule of OQ333's D1 has no exception, and a spec the prover cannot judge still runs.
- Con: a request may be turned away at run time for a reason the compiler suspected.
- Con: the runtime must be shown to turn the transaction away, which no test shows today.

**If V23 refuses here**
- Pro: no such request is ever turned away.
- Con: a spec that may be fine is refused for a reason the compiler cannot show.

**Decided:** V23 refuses unless the prover proves that the two rules delete different records (Dave, 2026-12-30), as D2 decides for a write and a delete. When the prover cannot tell, the spec is refused, not given a notice: no sensible spec has two rules delete one record at one commit, since each delete would set off a `when deleted` rule and nothing says whether that rule fires once or twice.

### D4. A rule without a request that deletes a record others may point at stays an error unless the rule says what happens to them (V24) · Decided 2026-12-30

Does V24 keep refusing, as an error, a rule that fires without a request and deletes a record that another record may still point at through a required reference, unless the rule's condition says `this is not held` or the rule deletes the pointing records too?

```
act Seller { name: text, closing: boolean initially false }  -- a Seller record
act Listing { title: text, seller: one Seller }               -- every Listing must point at a Seller
rule SweepClosing when (Seller where closing) on Nightly {    -- a nightly rule over closing sellers
    delete this                                               -- V24 refuses: a Listing may still point at this Seller
}
```

This is `V24-delete-a-held-record.velle`. The runtime turns away a transaction that leaves a Listing pointing at a deleted Seller. A request that does so is turned away and reported. A nightly rule has no request, so the rule's transaction is turned away at every tick, for as long as the Seller is closing and held. The spec does not say what happens to the Listing: whether the Seller waits, the Listing goes too, or the Listing moves to another Seller. The accepted spellings are `when (Seller where closing and this is not held)`, or a delete of the Seller's listings in the same rule.

The prover could also look for a sequence of requests that leads to a held, closing Seller, and V24 could refuse only then.

**Recommendation:** yes, the error stays, and V24 asks the prover nothing. The author has not said what happens to the records that point at the deleted one, which leaves the rule's meaning undefined, and the explicit spelling says so in one condition.

**If the error stays**
- Pro: every nightly delete says what happens to the records that point at the deleted one.
- Con: a spec whose rules never let a closing Seller be held must still write `this is not held`.

**If V24 asks the prover**
- Pro: a spec whose rules keep the case away compiles without the extra condition.
- Con: when the prover cannot tell, the spec compiles with a notice, and the nightly rule may be turned away at every tick.

**Decided:** yes (Dave, 2026-12-30). V24 keeps refusing a rule that fires without a request and deletes a record that others may point at through a required reference, unless the rule's condition says `this is not held` or the rule deletes the records that point at it. V24 asks the prover nothing for this case.

### D5. A delete that may re-arm a guard follows OQ333's D1 (V25) · Decided 2026-12-30

When a rule deletes a record that another rule's guard reads with `not exists`, and the prover cannot tell whether the delete and the guard can meet, is the result a notice, as OQ333's D1 decides?

```
act Account { owner: text, balance: decimal initially 0 }
act Deposit { account: one Account, amount: decimal }
shape DepositApplication { deposit: one Deposit? initially required, note: text }  -- marks a deposit as applied
shape UnappliedDeposit = Deposit where not exists DepositApplication for this      -- a deposit with no such mark
rule ApplyDeposit when UnappliedDeposit after commit, Hourly {
    account.balance = account.balance + amount                -- adds the deposit to the balance
    DepositApplication from { deposit: this, note: "applied" } -- marks the deposit, so the rule stops
}
transient act PurgeApplication { application: one DepositApplication }
rule ApplyPurge when PurgeApplication { delete application }  -- V25 refuses: the deposit is unapplied again
```

This is `V25-delete-guard-evidence.velle`. Deleting the mark makes the deposit unapplied again, and `ApplyDeposit` adds the same deposit to the balance a second time. In this spec the prover shows the example, so V25 refuses with the example. `V25-delete-singular-read.velle` shows the second case of V25: a delete that leaves a read of one record, such as `(OpenFlag for this)`, with nothing to read. The question is only about a spec for which the prover cannot tell.

**Recommendation:** no. V25 refuses when the prover cannot tell, as D2 and D3 refuse for two rules at one commit (recommendation changed on 2026-12-30, after D2 and D3). A deposit applied twice is a silent failure: nothing turns the transaction away, and the balance is wrong. The message names the delete and the guard, and the author fixes the spec with a condition on the deleting rule that keeps the delete away from records the guard reads. An advisory does not fit either: no author intends a guard re-armed by a delete, and `checks.md` says under V25 that such a guard is not signable with `tolerates`. An author who wants the rule to fire again after the delete records the reversal as data.

**If D1 holds here**
- Pro: the rule of OQ333's D1 has no exception.
- Con: unlike D3, the failure here is silent. A deposit applied twice is not turned away by the runtime; the balance is wrong.

**If V25 refuses here**
- Pro: a silent double application never reaches the runtime.
- Con: a spec that may be fine is refused for a reason the compiler cannot show, which OQ333's D1 set out to stop.

**Decided:** V25 refuses when the prover cannot tell (Dave, 2026-12-30), as the changed recommendation says.

### D6. A rule that may be handed a deleted record later follows OQ333's D1 (V28) · Decided 2026-12-30

When a `when leaving` rule that runs after commit or on a schedule may be handed a record that a delete removed, and the prover cannot tell whether the delete can reach a member of the condition, is the result a notice, as OQ333's D1 decides?

```
act Task { name: text, done: boolean initially false }  -- a Task record
shape OpenTask = Task where not done                     -- a Task not yet done
transient act Drop { task: one Task }                    -- a request naming a Task
rule ApplyDrop when Drop { delete task }                 -- deletes the Task, which leaves OpenTask
rule LogExit when leaving OpenTask after commit, Daily { -- runs after the commit, when the Task is gone
    ExitLog from { name: name }                          -- V28 refuses: reads the name of a deleted Task
}
shape ExitLog { name: text }
```

This spec is from `compiler/src/test/kotlin/velle/rules/DeleteValidatorTest.kt`, "C11 - an after-commit exit rule cannot read a deletion's leaver". The prover shows the example of an open Task that is dropped, so V28 refuses. Written without `after commit, Daily`, the rule runs inside the deleting transaction and reads the Task before the Task is gone, and V28 accepts the spec. The question is only about a spec for which the prover cannot tell.

**Recommendation:** no. V28 refuses when the prover cannot tell, for the same reason as D2, D3, and D5 (recommendation changed on 2026-12-30). The failure costs less than D5's, because the runtime turns away the later rule's transaction rather than writing a wrong value, but the author has not said what the rule does with a record that is gone. The author fixes the spec by running the rule inside the deleting transaction, without `after commit` or a schedule, or by giving the deleting rule a condition that keeps the delete away from members of the condition.

**If D1 holds here**
- Pro: the rule of OQ333's D1 has no exception.
- Con: the runtime may hand the rule a record that is gone, and the rule's transaction is turned away.

**If V28 refuses here**
- Pro: no rule is ever handed a deleted record.
- Con: a spec that may be fine is refused for a reason the compiler cannot show.

**Decided:** V28 refuses when the prover cannot tell (Dave, 2026-12-30), as the changed recommendation says.

### D7. A nightly delete through a collection skips held records with a refinement in its filter, `delete (order.lineItems where FreeLineItem)` · Decided 2026-12-31

How does a rule that fires without a request say, in the filter of a delete through a collection, that it skips the records still pointed at?

D1 accepted the spelling `delete (order.lineItems where this is not held)`. The build found that the spelling does not mean that. Inside a filter, `this` is the record the rule fires for, not each record of the collection: `(prescription.fills where fillNumber <= this.fillNumber)` in `examples/pharmacy/pharmacy.velle` reads `fillNumber` on each fill and `this.fillNumber` on the rule's own record. So `where this is not held` asks whether the order is held, and keeps or skips every line item at once.

Velle has no word for "each record" inside a filter. A filter names a refinement to test each record, as `(this.invoices where Overdue)` does, and V24 already reads a refinement declared exactly `Shape where this is held` as the held test (`checks.md`, V24). The spelling that follows from both:

```
act Order { code: text, closing: boolean initially false }      -- an Order record
act LineItem { order: one Order? initially required, sku: text } -- a line item of an order
act Shipment { item: one LineItem }                              -- every Shipment must point at a line item
shape FreeLineItem = LineItem where this is not held             -- a line item that no record points at
rule SweepClosing when (Order where closing) on Nightly {        -- a nightly rule over closing orders
    delete (lineItems where FreeLineItem)                        -- deletes each line item no Shipment points at
}
```

V24 accepts the delete, because the filter names a refinement declared exactly `LineItem where this is not held`. Without the filter, V24 refuses the delete and names `Shipment.item`.

**Recommendation:** accept a filter that names a refinement declared exactly `Shape where this is not held`, alone or joined to other tests with `and`. The spelling uses only what Velle already has, and the refinement's name says in the author's words which records the rule keeps.

**If V24 accepts the refinement in the filter**
- Pro: the author says which records are skipped, in a name of the author's own.
- Con: the author declares a refinement for the purpose.

**If Velle adds a word for each record inside a filter**
- Pro: `where this is not held` could be written in place.
- Con: a new word in every filter, and `this` in a filter would mean two things; that is a larger language question than OQ336.

#### Proposed changes

- `compiler/src/main/kotlin/velle/validation/ReferentialCompletenessCheck.kt`: V24 accepts a nightly delete through a collection whose filter names a refinement declared exactly `Shape where this is not held`, or says `not R` where `R` is declared exactly `Shape where this is held`, alone or joined to other tests with `and`. A filter that joins the test with `or`, or that says `this is not held`, is refused as an unfiltered delete is.
- `compiler/src/test/kotlin/velle/rules/DeleteThroughACollectionTest.kt` pins each accepted form and each refused one.
- `wiki/Reference/Reference-12-Assignment.md` and `checks.md` V24 show the spelling.

**Decided:** Dave accepted the recommendation on 2026-12-31: V24 accepts a filter that names a refinement declared exactly `Shape where this is not held`, alone or joined with `and`. He also accepted the form `not R`, where `R` is declared exactly `Shape where this is held`, so that one refinement serves both a rule's condition and a delete's filter.

## 3. The build

1. A delete through a collection (D1). The parser and the validator accept `delete order.lineItems`, and the runtime deletes each record of the collection in the one transaction. Every check of deleting a record judges each record as it judges a delete of one record. For a rule that fires without a request, V24 refuses the unfiltered delete when a record of the collection may be held, and accepts a filter that names a refinement declared exactly `Shape where this is not held`, or says `not R` where `R` is declared exactly `Shape where this is held`, alone or joined to other tests with `and` (D7).
2. V23's other four forms in one body stay errors (D1). Their catalogue specs stay as they are.
3. Two rules at one commit (D2, D3). V23 asks the prover whether the two rules can reach the same record. V23 refuses unless the prover proves the records different, and the message shows the example when the prover has one. A spec whose constraints keep the records apart, such as the merge spec of D2, compiles.
4. V24 (D4) keeps refusing a rule without a request that deletes a record others may point at, unless the rule says `this is not held` or deletes the pointing records. A test pins the refusal.
5. V25 and V28 (D5, D6) refuse when the prover cannot tell, and show the example when the prover has one. A test pins each refusal of each kind.
6. `wiki/Normative/checks.md`, the category "Deleting a record": V23, V24, V25, and V28 say what each check asks the prover and when each refuses. Reference §12, "Deletion", shows the delete through a collection and the filter. `compiler/src/test/resources/diagnostics/V23-delete-through-collection.velle` leaves the catalogue for a compiler test that asserts the spec compiles, and the catalogue gains a spec for each new message.
7. An example under `examples/` deletes through a collection.

## 4. Work items

- [x] Accept and run a delete through a collection, judged record by record (§3, item 1; commit c152c02f).
- [ ] Accept, in V24 (deleting a record), the filter that skips held records in a nightly delete through a collection, as D7 decides.
- [x] Judge two rules at one commit by record through the prover in V23, refusing unless the prover proves the records different (§3, item 3).
- [x] Pin V24's refusal, and V25's and V28's refusals when the prover cannot tell (§3, items 4 and 5).
- [x] Rewrite the category "Deleting a record" in `checks.md` and Reference §12, move the catalogue spec, and add an example (§3, items 6 and 7), commit c152c02f.
