# OQ72 — Whether a spec may ask the world a question: a call out of the system that decides how a request is processed

**Status:** opened 2026-10-28 at Dave's request, out of a chat about validating an email address on an incoming act. Needs Dave's decision: D1 to D6 are decided, and D7 awaits him. §6 lists what is still to be worked out.

**In plain terms:** sometimes a request can only be handled after asking a separate system something, and the answer changes what happens to the records already on the books. Today a spec can check an incoming value only against what the system already knows. The question is how a spec says "ask that other system, and process the records according to its answer".

**See:** `wiki/Guides/Extension-functions.md` (a function is pure, is evaluated as often as Velle likes, never fails, and never reads the clock) · Reference §21 (refusal at the door; V30, a constraint may not read the clock) · Reference §8 (membership is the predicate over current state and is never stored) · `wiki/Normative/evaluation.md`, "Errors, refusals, and retry" and the scheduled-firing paragraph of "Processing one commit" (a firing that fails for a reason other than a `never` is a `FiringFailure` in the tick's `TickReport`), and "The universal transaction" (an envelope that spans API calls is the engineer's to make coherent) · Reference §15 (`after commit`) and `examples/billing/billing.velle` (`ReceiptEmail`, the outgoing direction as a record the host acts on) · OQ117 (generators such as `randomUUID`, the one function that is not pure that Velle already contemplates) · OQ60 (transient acts in practice)

---

## 1. The question

Two cases raised the question.

The first case came from a chat on 2026-10-28. A sign-up should be refused when the email's domain does not accept mail. The check is a DNS lookup, and nothing in a spec can say it.

```
transient act SignUp {       -- an incoming act; the act itself is not kept on the books
    name: text               -- a field the caller supplies
    email: text              -- a field the caller supplies
}
```

The second case is Dave's, from his own work (2026-12-11), and is the one the design answers. An incoming request arrives. To decide how to handle the request, the system occasionally has to ask a separate system. The processing applies to records already in the store, not only to the request's own data, and the stored records are processed differently depending on what the separate system says. Dave: the use case exists, and Velle has no way to handle it.

The second case settles whether a real spec wants this. The case also rules out any design in which the outside call sees only the incoming act: the query may need stored records, and the answer steers what the rules do next.

## 2. Why a function or a refinement cannot be the answer

These reasons were given in chat and are kept so the question does not reopen them.

- **Velle chooses how often a predicate runs.** Membership is never stored. `Customer where validEmail(email)` is evaluated again at every read, every rule check, every `exists` or `count`, and every sweep. A network call in that position would run without limit on data that has not changed.
- **The compiler reasons as if the answer cannot change.** A refusal is checked once at the door because the rules cannot change the verdict. A guarantee is proved and never checked, and confluence requires one outcome in every order. A predicate whose answer depends on the world behaves like `today`, and `today` already needed V30 to keep constraints from reading the clock.
- **A function never fails.** A function's only way to give no answer is an absent value, which reads as false. A timeout would make an email invalid for two seconds and valid afterwards.

So the construct is not a predicate, has no spelling in a `shape ... where`, and is never asked again by a later read.

## 3. What Velle offers today

A fact about the world at a moment is an input, and inputs arrive as acts.

- The caller does the lookup and the act carries the answer: `SignUp { ... domainAcceptsMail: boolean }` with `SignUp requires domainAcceptsMail`. This works only when the caller has everything the query needs. In Dave's case the query may need stored records, which the caller does not read.
- The lookup is asynchronous. A second act, `RecordDomainCheck { customer, acceptsMail, checkedOn }`, brings the answer back, and rules over a refinement such as `UnverifiedCustomer` act on the answer. The host application writes the round trip by hand, and the spec cannot say that the check is part of processing the request.
- The outgoing direction is already a record behind `after commit` that the host application acts on (`ReceiptEmail` in `examples/billing/billing.velle`).

## 4. Shapes an answer could take

The roster of options. D1 rules out (a).

- **(a) Leave the construct out.** Reads from the world come in as acts, and writes go out as records. Ruled out by D1.
- **(b) A check bound to an act, run once at the door.** A declaration on an act names a question to ask outside. The question is asked once when the act arrives, and the answer either refuses the act or becomes a field of the record the rule creates. The check sees only the act, so the check cannot serve Dave's case, where the query may need stored records.
- **(c) A declared outgoing call whose answer comes back as an act.** The `after commit` record pattern, made first-class: the spec names the call, the host implements the call, and the result comes back as an act. The processing waits for a second act, and the spec cannot keep the call and the processing in one transaction.
- **(d) A custom rule.** Dave, 2026-12-11: "what if it was a custom rule?" A rule already fires once, when a record enters the rule's condition, rather than at every read, so Velle does not choose how often the call runs. A rule can read stored records, and a rule body runs inside a transaction, so a failed call rolls the transaction back. D2 and D3 settle how the transaction treats the call. D4 asks how much of the rule the engineer writes in Kotlin.

## 5. Decisions

### D1. Whether Velle has a way to ask an outside system during processing · Decided 2026-12-11

Does Velle need a construct with which a spec asks a separate system a question and processes stored records according to the answer?

Recommendation: yes, given the second case in §1.

**If we do it**
- Pro: a system that consults another system to decide how to process a request can be written in Velle, with the call and the processing in one spec.
- Con: Velle admits a call whose answer the compiler cannot know in advance, and every check that reasons about rule bodies has to treat the answer as an unknown input, as the checks already treat an act's fields.

**If we don't**
- Pro: Velle stays arithmetic over what the system already knows.
- Con: a real class of system cannot be written in Velle, and the workarounds in §3 do not cover a query that needs stored records.

**Decided:** yes, 2026-12-11. Dave: the use case exists, and Velle has no way to handle the use case.

### D2. What happens when the outside call fails · Decided 2026-12-11

Does an outside call follow the ordinary rules of the transaction that the call runs in?

Recommendation: yes. A call that throws an exception fails the transaction, the same as any other failure in a rule body.

**If we do it**
- Pro: no new failure kind. A rejected act already reaches the caller with what was rejected and why, and a failed scheduled firing already appears in the tick's report.
- Con: a slow call holds the transaction open while the call waits.

**If we don't**
- Pro: Velle could offer its own timeouts or a special "no answer" outcome.
- Con: the outcome would be a new kind of result that every rule, test, and caller would have to handle.

**Decided:** yes, 2026-12-11. Dave: the call may be synchronous or asynchronous, and either way the call operates inside a transaction, and the rules of transactions still apply. When the call throws an exception during an act, the transaction is rolled back and the act is rejected. When the call throws during a scheduled rule, the process fails at runtime.

### D3. Who is responsible for the reliability of the outside call · Decided 2026-12-11

Does the engineer who writes the call take responsibility for making the call reliable, with Velle promising nothing beyond what a transaction already promises?

Recommendation: yes. This matches "The universal transaction" in `wiki/Normative/evaluation.md`, which already says that an envelope spanning API calls is the engineer's to make coherent.

**If we do it**
- Pro: Velle stays out of retries, timeouts, caching, and circuit breakers, which differ for every outside system.
- Con: a spec that validates and passes its generated tests can still fail in production because of the outside system, and Velle cannot warn about that.

**If we don't**
- Pro: Velle could prove more about a system that calls out.
- Con: Velle would need a model of the outside system's failures, and the model would always be wrong for somebody's system.

**Decided:** yes, 2026-12-11. Dave: the engineer takes on the responsibility for reliably handling the external call and accepts the call's limitations in terms of what Velle provides.

### D4. What the engineer's Kotlin supplies: one field value, a whole record, or the whole rule · Decided 2026-12-11

Does the outside call return one field value (option 1), a whole record of a shape declared in the spec (option 3), or is the engineer's Kotlin the whole body of the rule (option 2)?

Recommendation: option 3, which Dave proposed on 2026-12-11: "if something is returned by the external call, Velle would need to know about its shape. I would imagine the engineer needs to write the resulting shape like `from` but the record comes from the external call." In options 1 and 3 the rule body is written in Velle. The compiler keeps seeing every record the rule creates and every field the rule sets, so V2 (whether the rule leaves its guard), the confluence check, and the proofs keep working. The answer is written onto a record, so the processing rules branch on a stored field, which the compiler already knows how to read. That fits the principle that what lasts is what the rules record.

All three options are sketched against one spec. The words `ask` and `creates` and the `uses` line for an outside call are hypothetical: today `uses` names only functions and types. The spec is an example invented for this file: an order arrives, and a separate credit service says whether the customer's account is in good standing or on hold. The query needs the customer's account number, which only the stored `Customer` holds.

**Option 1: the call inside a rule written in Velle**

```
uses com.example.credit.accountStanding        -- hypothetical: registers an outside call written in Kotlin

shape Customer {                               -- a stored shape; the store keeps one record per customer
    accountNumber: text                        -- known only to the store, never sent by the caller
}

shape Order {                                  -- a stored shape; the record each order request creates
    customer: one Customer                     -- the customer who placed the order
    status: text initially "new"               -- set by the processing rules below
}

act PlaceOrder {                               -- the incoming request
    customer: one Customer                     -- the caller names the customer
}

rule AdmitOrder when PlaceOrder {              -- fires once for each PlaceOrder, inside the act's transaction
    Order from { customer: customer }          -- creates the order
}

shape StandingCheck {                          -- the outside system's answer, kept on the books
    order: one Order                           -- the order the answer is about
    standing: text                             -- the answer
    checkedOn: timestamp on create             -- when the answer was recorded
}

shape UncheckedOrder = Order where not exists StandingCheck for this
                                               -- a refinement: orders with no answer yet, which serves as the guard

rule CheckStanding when UncheckedOrder {       -- fires when an order enters the refinement, in the same transaction
    StandingCheck from {                       -- the compiler sees that the body leaves the guard (V2)
        order: this,
        standing: ask accountStanding(customer.accountNumber)
                                               -- hypothetical: the outside call; allowed only in a rule body; an exception rolls the transaction back (D2)
    }
}

shape OnHoldCheck = StandingCheck where standing == "hold"
                                               -- a refinement over the recorded answer

rule HoldOrder when OnHoldCheck {              -- processing that branches on the stored answer
    order.status = "held"                      -- the compiler sees exactly which field changes
}
```

**Option 2: the whole rule in Kotlin**

```
uses com.example.credit.CheckStanding          -- hypothetical: registers a rule whose body is Kotlin

-- Customer, Order, PlaceOrder, and AdmitOrder are declared as in option 1.

shape StandingCheck {                          -- the shape the Kotlin rule creates, still declared in the spec
    order: one Order                           -- a reference: set by the Kotlin body
    standing: text                             -- set by the Kotlin body
    checkedOn: timestamp on create             -- supplied by Velle when the record is created
}

shape UncheckedOrder = Order where not exists StandingCheck for this
                                               -- a refinement: orders with no answer yet, which serves as the guard

rule CheckStanding when UncheckedOrder creates StandingCheck
                                               -- hypothetical: the spec declares only which shape the body creates
                                               -- the compiler cannot see which fields are set, or whether the new
                                               -- StandingCheck names this order, so V2 cannot tell whether the rule leaves its guard
```

**Option 3: the call returns a result of a declared shape, and the rule builds the record**

This is the working design, from the exploration with Dave on 2026-12-11. The spec declares the external call and the shape of the call's result. The rule asks the call, and the result is in scope in the rule body under a name, beside `this`. The rule then creates the stored record with the `from` block Velle already has, and fills each field from whichever source the author names: the record the rule is firing for, any record or field the rule can reach, or the call's result. The call's result may hold anything a shape may hold, references to other records included.

The words `call`, `returns`, `ask` and `as` are hypothetical.

```
shape Customer {                               -- a stored shape
    accountNumber: text                        -- known to Velle and to the credit service
}

shape Order {                                  -- a stored shape
    customer: one Customer
    status: text initially "new"
}

call accountStanding(account: text) returns {  -- hypothetical: declares the external call and the shape of its result
    standing: text                             -- a plain value
    creditLimit: Money?                        -- a plain value the service may leave out
    referredBy: one Customer?                  -- a reference; the service may name another customer
}

shape StandingCheck {                          -- the stored record the rule creates
    order: one Order
    standing: text
    creditLimit: Money?
    referredBy: one Customer?
    accountChecked: text
    checkedOn: timestamp on create             -- Velle fills this field itself
}

shape UncheckedOrder = Order where not exists StandingCheck for this
                                               -- the guard: orders with no answer yet

rule CheckStanding when UncheckedOrder {
    ask accountStanding(customer.accountNumber) as answer
                                               -- hypothetical: the call runs; the result is in scope as `answer`
    StandingCheck from {                       -- the from block Velle already has
        order: this,                           -- from the rule: the record the rule fires for
        accountChecked: customer.accountNumber,-- from the rule: a value reached through a stored record
        standing: answer.standing,             -- from the call
        creditLimit: answer.creditLimit,       -- from the call; allowed because both sides are optional
        referredBy: answer.referredBy          -- from the call: a reference the call returned
    }
}

shape OnHoldCheck = StandingCheck where standing == "hold"
                                               -- a refinement over the recorded answer

rule HoldOrder when OnHoldCheck {              -- processing that branches on the stored answer
    order.status = "held"                      -- the compiler sees exactly which field changes
}
```

To merge the two sources, Velle needs to know these things about the call's result:

- **The field names and their types.** The compiler checks `answer.standing` as the compiler checks `customer.accountNumber`, and Codegen generates the result value the engineer's Kotlin returns (D5).
- **Which fields may be missing.** A field the service may leave out, such as `creditLimit: Money?`, fills only an optional field of the record, or needs a default in the rule. The compiler checks this as the compiler checks any missing value today.
- **How a reference comes back.** The outside system does not know Velle's store keys. The system knows a record by a value both sides share, such as an account number, so a reference probably arrives as that value and Velle finds the record from the value. Velle also needs a rule for the case in which no record has that value. Under D2 that case would be a failure that rolls the transaction back.
- **Whether one result comes back or many.** A call that returns a list could feed a rule that creates one record per element. The cardinality has to be known before the `from` block can be checked.

Two consequences follow:

- **The result's shape belongs to the call, not to the stored record.** One call can feed several rules, each rule can create a different record from the same answer, and an answer can steer a rule without being stored at all.
- **The compiler's checks keep working.** Every field of the record still has one visible source in the spec, so the compiler sees that `order: this` takes the order out of the guard (V2). The only unknown values are what `answer` holds, which the compiler treats like an act's fields.

**Option 1, the call inside a rule written in Velle**
- Pro: every check that reads rule bodies keeps working. The only unknown is one field value, which the checks treat like a field of an act.
- Pro: the call's inputs, including stored records such as `customer.accountNumber`, are visible in the spec, so a reader sees what is sent outside.
- Con: Velle gains a new expression, `ask`, and a rule that every use of `ask` must stand in a rule body, never in a refinement, a derivation, or a `never`.
- Con: the answer must be recorded on a record before other rules can branch on the answer. A spec that wants the answer only for a moment still writes a record.

**Option 3, the call returns a result of a declared shape, and the rule builds the record**
- Pro: everything option 1 gains. The compiler sees every record the rule creates and the source of every field, and treats the result's fields as unknown values, like the fields of an act.
- Pro: the shape of the answer is in the spec, where a product owner reads the shape, rather than only in the Kotlin.
- Pro: an answer with several parts arrives from one call, rather than one call per field, and may include references.
- Pro: the record is created by the `from` block that exists today, so no new rule says which side fills which field.
- Con: Velle gains a declaration for an external call and the `ask ... as` statement in a rule body.
- Con: Velle needs a way to turn a reference that comes back as a shared value into a record, and a meaning for the case in which no record matches.

**Option 2, the whole rule in Kotlin**
- Pro: the engineer has full freedom in the body. Velle needs no new expression.
- Con: the compiler cannot see the body. V2, confluence, and the proofs would have to treat the rule as able to do anything within what the rule declares, or refuse the spec.
- Con: the business logic of the rule moves out of the spec, which goes against the purpose of Velle, a spec that a product owner and an engineer both read.

#### Proposed changes

- (Option 3) The Reference gains the declaration of an external call with the shape of its result, and `ask <call>(...) as <name>` in a rule body.
- (Option 3) `checks.md` gains a check that refuses `ask` outside a rule body.
- (Option 3) A new wiki guide on external calls describes the generated Kotlin interface, the contract (called once per attempt at the transaction, may be slow, may throw), and D3's statement that reliability is the engineer's.
- (Option 3) `wiki/Normative/evaluation.md` says that an exception from the call fails the transaction like any other failure in a rule body (D2).
- (Option 3) `wiki/Normative/testgen.md` says how the generated tests stand in for an external call.

**Not decided.** Dave's direction, 2026-12-11: a form of option 3 is what he wants, with Velle providing the reference to the record the rule is firing for, such as `order: this`, so the engineer's Kotlin never supplies the reference. D4 is far from settled, because how Velle provides those fields has to be worked out first. That is D6. Dave, later on 2026-12-11: the external call could return anything, references to other records included, and the rule could provide any record or field available at that point in the rule. The sketch now in option 3 is the working design that came out of that exploration, and Dave said the sketch looks right.

**Decided:** option 3, 2026-12-11. The words the sketch uses for the declaration and the statement are not decided; that is D7.

### D5. Whether Velle generates a typed Kotlin interface for each outside call · Decided 2026-12-11

Does Codegen emit, for each outside call a spec declares, a typed Kotlin interface that the engineer implements: the call's arguments in, and a generated result value out?

Recommendation: yes. Today Codegen (`compiler/src/main/kotlin/velle/Codegen.kt`) emits one typed input value per act, and the caller fills that value in. An outside call would use the same mechanism, so the link between the outside system's answer and the shape the author declared is made when the engineer's Kotlin is compiled, not by matching field names at runtime.

The result value is not an act's input value. An act's input value holds every field the act declares, references included, and the caller of an act names the records the act refers to (`customer: one Customer` in `CorrectEmail`, `examples/billing/billing.velle`). The result value of an outside call holds only the fields the call answers, and never a reference. Velle supplies the reference from the record the rule is firing for (`order: this` in option 3 of D4), so the engineer's Kotlin never receives a store key, never looks a record up, and never returns one.

**If we do it**
- Pro: a result with a missing field or a field of the wrong type cannot be written, because the Kotlin compiler refuses the code. The design makes the wrong state impossible to represent rather than checking for it.
- Pro: the engineer cannot attach an answer to the wrong record, because the engineer never names the record.
- Con: Codegen emits one more interface and one more value per outside call, and a change to the declared shape changes the generated code the engineer's Kotlin compiles against.

**If we don't**
- Pro: no generated code. The call could return an untyped map of field names to values.
- Con: a misspelled or mistyped field is found only at runtime, as a failed transaction (D2).

#### Proposed changes

- `compiler/src/main/kotlin/velle/Codegen.kt` emits, for each outside call, an interface with the call's typed arguments and a result value holding the non-reference fields the call supplies.
- `wiki/Guides/Extension-functions.md`, in the section D4 adds on outside calls, shows the generated interface and an implementation of the interface.

**Decided:** yes, 2026-12-11. Dave: Velle should emit a generated API for an outside call. Dave agreed that the call is not like an act: Velle knows which record the answer is for, which takes the burden of getting the reference right off the engineer. Dave, later on 2026-12-11: a call's result certainly can hold a reference. The sentence in the proposal above that says the result value never holds a reference does not stand. What stands is that Velle provides the reference to the record the rule is firing for, so the engineer's Kotlin never has to return that one.

### D6. Which fields of the declared shape Velle can provide, and how the spec says so · Decided 2026-12-11

Which fields of the shape that an outside call returns can Velle provide, rather than the call, and how does the rule say which ones Velle provides?

D4 depends on this decision. In option 3's sketch the rule provides `order: this` inside the braces after `from ask accountStanding(...)`, Velle provides `checkedOn` because the field is `on create`, and the call provides `standing` and `creditLimit`. The sketch shows one case and states no rule.

The kinds of field Velle could provide, as a starting list to work through:

- **(i)** a reference to the record the rule is firing for, `order: this`.
- **(ii)** a reference to another record the rule can name, such as `customer: customer`, reached from the record the rule is firing for.
- **(iii)** a plain value the rule computes from stored records, such as `accountNumber: customer.accountNumber`.
- **(iv)** a field Velle fills by itself, `on create` or `initially`, as Velle does for any record.

Not yet worked out, and to be settled before a recommendation is made:

- Whether each of (i) to (iv) is allowed.
- Whether the rule and the call may both provide the same field, or every field has exactly one source.
- Whether the call may ever provide a reference, for example by an identifying value the outside system shares with Velle.
- How the generated result value of D5 is derived from the shape once the split is known.

**Decided:** 2026-12-11, answered by the sketch in option 3 of D4. Velle can provide any record or field available at that point in the rule, as in (i) to (iv). The rule creates the record with a `from` block that gives each field exactly one expression, and that expression may read `this`, a stored record, or the call's result, so no field has two sources. The call may provide a reference (D5, Dave's later note). D5's generated result value is built from the shape the `call` declaration gives for its result, not from the stored record's shape.

### D7. How a spec spells an external call and the use of its result

What words does a spec use to declare an external call, to declare the shape of the call's result, and to ask the call in a rule body and name the result?

The option 3 sketch in D4 uses four hypothetical words. `call` declares the external call and the call's arguments. `returns` introduces the shape of the call's result. `ask` runs the call in a rule body. `as` names the result, so that the rule's `from` block can read the result's fields, such as `answer.standing`.

No recommendation yet. The spelling is a surface decision for Dave.

Dave's concern, 2026-12-11: `call` suggests a conventional programming language to the engineers who write Velle. The same holds for `returns` and for an argument list in parentheses, which together read as a function signature.

**Not decided.** Dave's direction for now, 2026-12-11: the declaration is spelled `external`, the declaration's inputs are named fields declared like an act's fields, and the rule body fills the inputs by name, as a `from` block fills a record. The words `answers`, `ask` and `as` are still placeholders. The option 3 sketch in D4, respelled:

```
shape Customer {                               -- a stored shape; the store keeps one record per customer
    accountNumber: text                        -- known to Velle and to the credit service
}

shape Order {                                  -- a stored shape; the record each order request creates
    customer: one Customer                     -- the customer who placed the order
    status: text initially "new"               -- set by the rules below
}

act PlaceOrder {                               -- the incoming request
    customer: one Customer                     -- the caller names the customer
}

rule AdmitOrder when PlaceOrder {              -- fires once for each PlaceOrder, inside the act's transaction
    Order from { customer: customer }          -- creates the order
}

external AccountStanding {                     -- a question Velle puts to an outside system
    account: text                              -- what Velle sends, declared like an act's field
} answers {                                    -- placeholder: the shape of the answer that comes back
    standing: text                             -- a plain value
    creditLimit: Money?                        -- a value the service may leave out
    referredBy: one Customer?                  -- a reference the service may return
}

shape StandingCheck {                          -- the stored record the rule creates from the answer
    order: one Order                           -- filled by the rule
    standing: text                             -- filled from the answer
    creditLimit: Money?                        -- filled from the answer
    referredBy: one Customer?                  -- filled from the answer
    checkedOn: timestamp on create             -- filled by Velle when the record is created
}

shape UncheckedOrder = Order where not exists StandingCheck for this
                                               -- orders with no answer yet; the rule's guard

rule CheckStanding when UncheckedOrder {       -- fires when an order enters the refinement, in the same transaction
    ask AccountStanding { account: customer.accountNumber } as answer
                                               -- placeholder: sends the account number; the answer is in scope as `answer`
    StandingCheck from {                       -- creates the record; each field names its source
        order: this,                           -- the order the rule is firing for
        standing: answer.standing,
        creditLimit: answer.creditLimit,
        referredBy: answer.referredBy
    }
}

shape OnHoldCheck = StandingCheck where standing == "hold"
                                               -- a refinement over the recorded answer

rule HoldOrder when OnHoldCheck {              -- processing that branches on the stored answer
    order.status = "held"
}
```

Dave, 2026-12-12: an input of an external may take a reference or a collection, as well as a plain value. `AccountStanding` above sends only `account: text`, but an external could equally declare `customer: one Customer` or `orders: many Order` among its inputs, and the rule would fill those inputs by name, as with `account`.

Two points to keep in view with `external`. Velle's design principles already use the word: a system's state changes only when something external happens to the system, a tick or an incoming act. The wiki would have to say that the word also names this declaration. Kotlin also has an `external` modifier, for a declaration whose implementation is provided elsewhere, which is close to this meaning.

## 6. Still to settle

- How a reference that the call returns, which arrives as a value the outside system shares with Velle such as an account number, is turned into a record, and what happens when no record has that value.
- How the generated tests stand in for an outside call: a stub declared beside the spec, or a test case per declared answer, and whether the tests cover the call throwing.
- Whether OQ117's generators (`randomUUID`, which is not pure and runs again on retry) share the contract of an outside call. Both are calls whose answer is not known in advance.
- How the shape of an answer, and of the entries of an answer that is a collection, is declared: §7 and §8.
- Whether a call may return nothing, as an outgoing notification does, and whether that call belongs to this construct or stays the `after commit` record pattern of §3.
- Whether the email case in §1 is served by the same construct. With option 3 the sign-up's rule asks the outside system, and the exception or a `never` over the recorded answer refuses the act.

## 7. An answer that is a collection

From the exploration with Dave on 2026-12-12. An outside system may answer with something like a map of keys to data, where each key identifies a record. Velle has no map type, so the answer is a collection of entries, and each entry holds the key as a field beside the data. When the key identifies a record, the key field is a reference. The rule then walks the entries with `for each`, as `QuoteRequest` in `examples/orders/orders.velle` walks an act's `requestedItems` and creates a `QuoteLine` from each.

The words `external`, `answers` and `ask`, and the inline entry shape inside `answers`, are hypothetical.

```
shape Member {                                 -- a stored shape
    memberNumber: text                         -- known to Velle and to the risk service
}

shape Loan {                                   -- a stored shape
    member: one Member
    loanNumber: text                           -- the value the risk service knows a loan by
    dueOn: date
    flagged: boolean initially false
}

shape LoanRating {                             -- a stored record kept for each rated loan
    loan: one Loan
    risk: text
    ratedOn: timestamp on create
}

act Review {                                   -- the incoming request
    member: one Member
}

external LoanRisk {                            -- hypothetical: a question put to the risk service
    member: one Member                         -- an input that is a reference
    loans: many Loan                           -- an input that is a collection
} answers {
    ratings: many {                            -- hypothetical: the map, as a collection of entries
        loan: one Loan                         -- the key; arrives as loanNumber and Velle finds the loan
        risk: text                             -- the data for that key
    }
}

rule RateLoans when Review {
    ask LoanRisk { member: member, loans: member.loans } as answer
                                               -- sends the member and the member's loans
    for each rating in (answer.ratings where loan.member == member) {
                                               -- one pass per entry; the filter ignores any loan that is not this member's
        LoanRating from { loan: rating.loan, risk: rating.risk }
                                               -- creates a record per entry
        rating.loan.flagged = rating.risk == "high"
                                               -- or updates the loan the entry names
    }
}
```

What the sketch shows:

- The key of each entry comes back as a value the outside system knows, such as a loan number, and Velle turns the value into the stored `Loan`. That is the first item of §6.
- The outside system can name any loan, including one that is not this member's. A `where` on the collection, as `Extend` filters `member.loans where dueOn < today`, keeps the loop to the records the rule means to touch, and the compiler can see the filter.
- `as` already names a created record in a rule body (`Quote from { customer: customer } as quote` in `QuoteRequest`), so `ask ... as answer` follows a spelling Velle has.

### The answer's shape is named

Dave, 2026-12-12: the inline `many { ... }` should be a named shape, and the author should be able to say which shape an external answers with. In most cases the author wants a transient shape: the answer lives only within the rule's transaction, and the rule reads the answer to create or update stored records, as `RateLoans` creates a `LoanRating` from each entry. In a narrow but legitimate case the author wants the answer stored as the answer arrives. Then the answer is a stored shape, and the author is held to one constraint: the outside system cannot fill a field that only Velle knows, such as a reference to the record the rule is firing for or an `on create` timestamp. So either the outside system fills every field of the shape, or the rule fills the fields the outside system cannot. The generated result value of D5 leaves out the fields the rule fills.

The sketch above, with the entry shape named:

```
shape Member {                                 -- a stored shape
    memberNumber: text
}

shape Loan {                                   -- a stored shape
    member: one Member
    loanNumber: text                           -- the value the risk service knows a loan by
}

transient shape LoanRiskResult {               -- hypothetical: never stored; lives only within the rule's transaction
    loan: one Loan                             -- may point at a stored record
    risk: text
}

external LoanRisk {                            -- hypothetical
    member: one Member
    loans: many Loan
} answers {
    ratings: many LoanRiskResult               -- the entries, named by their shape
}
```

Whether the answer's shape is spelled `transient shape`, or is transient because an `answers` block carries the shape, is the subject of §8.

## 8. Whether `transient shape` makes sense across Velle

Dave, 2026-12-12: before the spelling is final, check that a `transient shape` declaration makes sense across Velle and not only for the answer of an external.

### What is transient today

Velle has three transient things, and no `transient shape` declaration.

- **A transient act**, `transient act PriceRequest` in `examples/orders/orders.velle`. The act is an input to the state and not a member of the state: the act exists only within its own commit's transaction (Reference §4, "Transient acts"; `GLOSSARY.md`, "transient act").
- **A transient field of a kept act**, a field marked `transient` that is in the act's input and never in the act's record (Reference §4, "Transient fields of a kept act").
- **A part of a transient act's closure.** The part is declared with a plain `shape`, and the part is transient because a transient act carries the part in its `with` closure. `RequestedItem` in `examples/orders/orders.velle` is one; the parts of `CatalogueUpdate` in the same file are the other in the examples. The compiler marks such a part transient in `Model.markTransientParts` (`compiler/src/main/kotlin/velle/Model.kt`), and every V17 error applies to the part by name (`checks.md`, V17).

A part shape declares a back-reference to its act, such as `request: one PriceRequest`, so a part shape belongs to exactly one act's closure. The same plain `shape` keyword therefore declares a stored part when the act is kept, such as the lines of `Order` in `examples/orders/orders.velle`, and a transient part when the act is transient. A reader learns which by finding the act.

### What one meaning of `transient shape` would cover

The three transient things above share one meaning: a value with parts that arrives from outside, is read within one transaction, and is never stored. A `transient shape` declaration would name that meaning directly. Records of such a shape would come from exactly two places, and both are outside the system:

- the caller of a transient act, as the act's parts;
- an external, as the external's answer.

What V17 already says of a transient act and its parts would hold for every transient shape, and the compiler's code for the closure parts already enforces it:

- No stored field may be typed `one` or `many` of a transient shape. What is kept is copied into a stored record.
- A rule never creates a record of a transient shape with `from`.
- The store has no table for a transient shape (`StoreGen.kt` skips `model.transients`), and the read API has no reads for one (`Codegen.kt` skips the same set).

### Points this raises outside the external

- **The parts of a transient act.** If `transient shape` exists, `RequestedItem` could be declared `transient shape RequestedItem`, and a reader would see that the shape is never stored without finding the act. Whether the keyword is then required on such a part, allowed, or refused changes `examples/orders/orders.velle`, Reference §6, and V17. A plain `shape` that is transient only by context would sit beside a declared `transient shape`, which is two spellings of one meaning.
- **A part without a back-reference.** Today a part reaches its act's closure through a back-reference and its inferred inverse. A `transient shape` would not need one: `ratings: many LoanRiskResult` holds the entries without `LoanRiskResult` naming the answer. If an act could do the same, a transient act could carry `items: many LineInput` with `LineInput` a transient shape and no `request:` field. That is a second way to give an act its parts, beside `with`.
- **A transient shape inside a kept act.** A kept act could carry a field typed with a transient shape, marked `transient`, so the field is read at the commit and never stored. Today a transient field holds a plain value only.
- **Rules over a transient shape.** A rule fires `when` a transient act, because the act is a commit. An answer is not a commit, so `rule ... when LoanRiskResult` has no moment to fire at and would be refused. A refinement over a transient shape, used as a filter inside the rule that holds the records, as in `answer.ratings where risk == "high"`, raises no new question.
- **A `never` over a transient shape.** A `never` over a transient act is a refusal: the request is refused at the door. A `never` over the answer of an external would refuse the outside system's answer, for example an answer whose `risk` is not one of the expected words, and the transaction would roll back under D2. That is a fourth kind of prohibition beside a refusal, a constraint, and a guarantee, or a refusal whose caller is the outside system. Neither is in the design principles yet.
- **The inputs of an external.** The input block of `external LoanRisk { member: one Member, loans: many Loan }` is itself a transient shape in all but name. An external could name a transient shape for its inputs as the answer names one for its output.

## 9. Work items

- [ ] Write an example spec in which an external answers with a simple shape, as `AccountStanding` does in D7.
- [ ] Write an example spec in which an external answers with a collection of entries keyed by records and the rule walks the entries with `for each`, as `LoanRisk` does in §7.
