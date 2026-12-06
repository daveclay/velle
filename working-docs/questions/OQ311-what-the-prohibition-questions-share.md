# OQ311 — What makes a spec valid when a rule and a prohibition meet

**Status:** opened 2026-12-06 from chat, and rewritten the same day after a conversation with Dave. This OQ needed Dave's decision, and every decision, D1 to D8, is now decided. None awaits Dave. Section 7 holds the plan for the build, which Dave reads before the build starts. Nothing is built.

**In plain terms:** An author writes "an account is never below zero" and a rule that takes a withdrawal off the balance. Today that spec does not compile, because the compiler wants the rule to keep the sentence true with no help from the sentence. Dave's view is that the sentence is there to help the rule: the sentence sets the limits, and the rule works inside them. A spec is wrong only when the statements of the spec contradict each other.

**See:** Reference §21, "When a prohibition is checked", "Three kinds of prohibition", and "What the compiler checks", holds the rules as documented today. `wiki/Normative/checks.md` describes the four checks named in this file. `compiler/src/main/kotlin/velle/validation/NeverObligationCheck.kt` and `NeverProofs.kt` in the same directory are the code of check V10. `compiler/src/test/kotlin/velle/SentenceAboutTheBooksAfterARequestTest.kt` runs the survey specs that sections 1 and 4 show. OQ301, OQ305, OQ307, OQ81, OQ279, OQ280, OQ282, OQ283, and OQ53 in `working-docs/QUESTIONS.md` are each about one result of what this file changes, and section 6 lists them.

---

## Labels used in this file

| Label | What the label names |
|---|---|
| D1 | The decision that a valid spec is one whose statements are consistent with each other. Decided. |
| D2 | The decision that the spec in section 1 compiles, and that the runtime turns the overdraft away. Decided. |
| D3 | The decision that a spec is rejected when time passing is the only thing that could bring a rule and a prohibition together. Decided. |
| D4 | The decision that "guarantee" stops being a kind of `never`. Decided. |
| D5 | The decision about what decides the reading of a sentence over a request, when a rule of the request changes what the sentence reads and both readings are consistent. Decided. |
| D6 | The decision about a compiler advisory for a sentence about a stored record that is written over a request. Decided. |
| D7 | The decision that a required reference is the limit a delete works within, so that no `is held` sentence is demanded. Decided. |
| D8 | The decision about whether the advisory of D6 has a spelling that silences the advisory in this build. Decided. |
| V10 | The check that demands a proof of every rule that assigns a field a `never` over a stored shape reads. |
| V24 | The check that refuses a rule that deletes a record a required reference can point at, unless the spec says what happens to a record that is still pointed at. |
| V26 | The check that demands the same proof as V10 of a rule that deletes a record a `never` reads. |
| V29 | The check that demands the same proof of a rule that runs on a schedule or after a commit. |
| V30 | The check that refuses a prohibition over a stored shape that reads the clock. |
| V40 | The check that refuses an act when the prohibitions over the act together forbid every request. |
| V41 | The check that refuses a rule that can never fire without the transaction closing in a forbidden state. |

Two phrases are used throughout. **The state the request finds** is the stored records as they stand when a request arrives, before any rule has run. **The state the request leaves** is the stored records after every rule that the request set off has run, at the point where the transaction closes.

## 1. What runs today

The spec is `working-docs/examples/survey/73-after-handling-over-stored-field-refused.velle`. Dave, 2026-12-06: "The example spec under Section 1 should be valid. It reads clearly."

```velle
act Account {                         -- A stored account. Committing an account keeps the account as a record.
    owner: text
    balance: decimal                  -- The balance is a number kept on the record.
}

transient act Withdraw {              -- The request. The runtime handles a Withdraw and does not keep one.
    account: one Account              -- The stored account that the withdrawal is from.
    amount: decimal
}

-- This sentence names the request and reads only the request's own field.
-- The runtime reads the sentence when a Withdraw arrives, before any rule runs.
never (Withdraw where amount <= 0)

-- "An account is never below zero." The sentence names the stored account.
-- A rule assigns `balance`, so check V10 demands a proof that the rule keeps the sentence true.
-- The proof fails, and this spec does not compile today.
never (Account where balance < 0)

rule ApplyWithdrawal when Withdraw {              -- This rule fires for each Withdraw that is let through.
    account.balance = account.balance - amount    -- This line assigns the balance.
}
```

The compiler's message shows what check V10 tests. The message reads "rule 'ApplyWithdrawal' breaks it: firing for a Withdraw with ... amount 0.5, and an Account with balance 0". A withdrawal of 0.5 from an account that holds nothing is exactly the withdrawal that the sentence exists to turn away. Check V10 reports the work of the prohibition as a failure of the rule.

The code says the same. `checkNeverReadsNoAssignedField` in `NeverObligationCheck.kt` takes every `never` that is not written over a request, finds each rule that assigns a field the `never` reads, and asks a solver whether the rule can leave a forbidden record when none was there before. Only the answer "proven" lets the spec compile. A rule passes that test in two ways. Either the rule is trivial, or the author writes a second prohibition over the request that restates the first, as `working-docs/examples/survey/73-after-handling-before-and-guarantee-workaround.velle` does with `never (Withdraw where amount > account.balance)`. In both cases the sentence over the account ends up doing no work.

Two other checks already test for consistency and nothing more, as `wiki/Normative/checks.md` describes them.

- Check V40 refuses an act that no request can satisfy, such as `never (Deposit where amount > 5)` beside `never (Deposit where amount <= 5)`. Only the answer "every request is forbidden" is an error.
- Check V41 refuses a rule that can never fire without the transaction closing in a forbidden state. The text of V41 says "a prohibition that turns some requests away is what its author wrote."

So check V10 and check V41 judge the same pair of statements by different tests. Check V41 passes a rule that takes effect for some request. Check V10 passes a rule only when the rule keeps the sentence for every request.

## 2. What Dave decided on 2026-12-06

### D1. A valid spec is one whose statements are consistent with each other · Decided 2026-12-06

Is a spec valid when no statement of the spec contradicts another, with no further proof demanded?

**Decided:** yes, Dave, 2026-12-06: "my idea of what a 'valid velle spec' means in terms of 'proof' is that it is self-consistent; rules don't negate each other, prohibitions don't claim opposite things." Dave added that the test is about the conditions and not about particular values: the validator looks at a shape, the prohibitions over the shape, and the rules, and asks "whether they could negate each other (they'd always return true or false, regardless of values)". Dave named two principles for the validator at the end of the conversation. The first is that "rules operate with the 'protection' of prohibitions, not that rules need to meet prohibitions". The second is that "validation of prohibitions need to take into account what fields are read". Section 4 works the second principle out.

### D2. The spec in section 1 compiles, and the runtime turns the overdraft away · Decided 2026-12-06

Does `working-docs/examples/survey/73-after-handling-over-stored-field-refused.velle` compile, with a withdrawal of 50 from an account that holds 10 turned away at run time where the transaction closes?

#### Proposed changes

- `compiler/src/main/kotlin/velle/validation/NeverObligationCheck.kt` stops refusing a spec because a rule that fires inside a request's transaction could leave a record that a `never` forbids. The check reports only a contradiction, which is what check V41 tests.
- The runtime checks every `never` over a stored shape where a transaction closes, whether or not a rule assigns a field the sentence reads. Reference §21 says today that "a guarantee is proved, not checked at run time", so the first work item in section 8 establishes what the runtime does today.
- Reference §21, "What the compiler checks", loses "a guarantee is proved, not checked at run time" and the message that follows, and gains the definition from D1.
- `wiki/Normative/checks.md` rewrites the entry for V10 to say what remains of the check.
- `working-docs/examples/survey/73-after-handling-over-stored-field-refused.velle` becomes an accepted spec, and `SentenceAboutTheBooksAfterARequestTest.kt` asserts that the overdraft is turned away.
- `compiler/src/test/resources/diagnostics/V10-guarantee-broken.velle` and `V10-guarantee-not-proven.velle` are each either moved to check V41 or deleted, depending on whether the spec in the file holds a contradiction.

**Decided:** yes, Dave, 2026-12-06: "if the runtime ends up in a situation where at the end of a transaction, there's a record that violates a prohibition, it will throw a runtime error. That is expected and appropriate." On the proof that check V10 demands, Dave said of a rule that could break a sentence unaided: "Of course the rule could, that's true for any non-trivial rule. The prohibitions are generally there on behalf of the rule."

## 3. What the validator tests under D1

This section is my working-out of D1, for Dave to correct.

An example plays a different part under D1. Today one example of a firing that leaves a forbidden record fails the spec. Under D1 one such example means nothing, because the prohibition handles that firing. A spec is wrong only when the conditions conflict for every value. The message then names the two statements and says that the two can never both take effect, and shows no values, because no particular value is the fault.

"These conditions conflict whatever the values" and "no values satisfy both conditions" are the same statement in logic. So the compiler may still call a solver to decide the matter, and the solver works by looking for values. That search stays inside the compiler. For simple conditions, such as two comparisons of one field against fixed numbers, the compiler can decide by comparing the conditions directly.

## 4. The moment a prohibition is read

Dave raised a second point on 2026-12-06. His first thought was that whether a prohibition is read when the request arrives or where the transaction closes "shouldn't matter in terms of the evaluation of the actual logic", and that reading a prohibition early is an optimization, which matters "far, far less" than consistency. The conversation found that this holds for most prohibitions and fails for one class. What separates the cases is Dave's second principle: which fields the prohibition reads, set against which fields the rules of the same request assign. Both facts are visible from the names in the spec.

### Case 1: no rule of the request assigns anything the prohibition reads

The answer is the same at either moment, and reading early only saves work. `never (Withdraw where amount <= 0)` in the spec of section 1 is this case, since nothing changes a request's own fields.

### Case 2: a rule assigns what the prohibition reads, and only one reading is consistent

This spec was written for the conversation. No file holds the spec yet, and a work item in section 8 checks the spec in.

```velle
act Account {                          -- A stored account.
    owner: text
    status: text
}

transient act CloseAccount {           -- The request to close an account. The request is not stored.
    account: one Account
}

-- "An account that is already closed cannot be closed again."
-- The sentence reads `account.status`, and the rule below assigns `account.status`.
never (CloseAccount where account.status == "closed")

rule ApplyClose when CloseAccount {
    account.status = "closed"          -- After this line, the sentence above is true of every CloseAccount.
}
```

Read against the state the request finds, the sentence turns away a close of a closed account, and the rule closes the others. Read against the state the request leaves, the sentence forbids what the rule has just done, for every request. Only the first reading is consistent, so the validator can tell which state the author meant. Dave called this "a good example, though it has an obvious 'right' answer".

### Case 3: a rule assigns what the prohibition reads, and both readings are consistent

Two specs share one pair of shapes and one rule, and want opposite readings. The first was cut down for the conversation from `working-docs/examples/survey/73-after-handling-before-and-guarantee-workaround.velle` and is not checked in on its own. The second is `working-docs/examples/survey/73-after-handling-on-request-accepted.velle`.

```velle
act Account {                          -- A stored account.
    owner: text
    balance: decimal                   -- The balance is a number kept on the record.
}

transient act Withdraw {               -- The request. The runtime handles a Withdraw and does not keep one.
    account: one Account
    amount: decimal
}

-- First spec: "A withdrawal is never for more than the account holds."
-- The sentence reads `account.balance`, and the rule below assigns `account.balance`.
never (Withdraw where amount > account.balance)

-- Second spec, in place of the sentence above: "A withdrawal never leaves the account below zero."
-- The sentence also reads `account.balance`, and reads nothing of the withdrawal's own.
-- never (Withdraw where account.balance < 0)

rule ApplyWithdrawal when Withdraw {
    account.balance = account.balance - amount    -- This line lowers the balance by the amount.
}
```

The validator can write each sentence as the sentence stands after the rule, by putting `account.balance - amount` in place of `account.balance`. No values are needed.

| The sentence | Read against the state the request finds | Read against the state the request leaves | The reading the author meant |
|---|---|---|---|
| `amount > account.balance` | `amount > account.balance` | `amount > account.balance - amount` | The state the request finds. A withdrawal of 5 from 8 is accepted. |
| `account.balance < 0` | `account.balance < 0` | `account.balance - amount < 0` | The state the request leaves. A withdrawal of 50 from 10 is turned away. |

Neither reading of either sentence is a contradiction. The first reading of the first sentence and the second reading of the second sentence are the same condition, so the two authors meant the same thing and wrote the condition from opposite ends of the transaction. Nothing in what the validator sees separates the two specs.

The second sentence stands out in one way. The sentence reads no field of the withdrawal. Dave, 2026-12-06: "it feels like a mistake that the prohibition is written in terms of the `Withdraw`. The author almost assuredly intended it to be on the `Account`." Under D2 the author can write `never (Account where balance < 0)`, which today's check V10 refuses, so the reason for the odd placement goes away.

Reading only the referenced record is not a mistake by itself. The close-account sentence of case 2 and a sentence such as `never (Withdraw where account.frozen)` have the same form and are rightly written over the request. Three facts together mark the likely mistake: the condition reads only the record the request points at, a rule of that request assigns a field the condition reads, and both readings are consistent.

Comparing the two written forms of a sentence can be done at three depths. The validator can compare the parsed expressions as they stand, can first rearrange each into a standard form so that `amount > account.balance - amount` and `2 * amount > account.balance` compare equal, or can ask a solver whether any state gives the two different answers. The first two are enough to tell that the moment may matter, and wrongly saying "these differ" costs little.

## 5. What Dave is asked to decide

### D3. A spec is rejected when time passing is the only thing that could bring a rule and a prohibition together · Decided 2026-12-06

Is a spec rejected when a rule that runs on a schedule applies to a record for which a prohibition forbids the rule's effect, with the matter judged from the conditions in the spec and never from the values a running system holds?

**The principle**, in Dave's words, 2026-12-06: "if time passing is the only thing that _could_ trigger a prohibition, reject the spec."

**The purpose.** D1 says that a rule is read together with the prohibitions, as one description. For a rule that a request sets off, the place where the rule meets a prohibition is the prohibition doing the job the author gave the prohibition: someone asked, and that person is told no. A rule on a schedule is different. Nobody asked. The rule's condition and the prohibition are both the spec's own statements, and where the two meet, the spec instructs and forbids the same thing for one record. That meeting point is a business case that the product owner and the engineer have not discussed yet. Dave, 2026-12-06: "scheduled rules do feel different from rules on incoming acts."

**The goal.** The validator finds that case from the conditions alone and names the case in the author's own words, so that the author answers the case in the spec. Dave put the challenge this way: "does that require knowing the runtime values? Or can it be worked out from the conditions alone?" The matter can be worked out from the conditions alone, as the example below shows. The validator asks what the conditions allow. The validator never asks which records exist.

The spec is `compiler/src/test/resources/diagnostics/V29-firing-breaks-never.velle`, laid out with comments. Check V29 refuses the spec today.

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
rule CancelUnpaid
    when (UnpaidOrder where placedOn < today - 7 days and not exists (cancellations))
    on Nightly {
    Cancellation from { order: this, requestedOn: today }      -- This line creates the cancellation.
}
```

**What would happen if the spec compiled.** The timeline follows the rules as Reference §21 and `wiki/Normative/checks.md` describe them, and has not been run.

| Date | What happens | The state afterwards |
|---|---|---|
| 2026-12-01 | An `Order` is committed with `placedOn` of 2026-12-01. No payment arrives. | The order is an `UnpaidOrder`. |
| 2026-12-03 | A `Shipment` for the order is committed. The order is not a `CancelledOrder`, so the shipment is accepted. | The order is unpaid and shipped. |
| 2026-12-09 | The nightly tick runs. The order is unpaid, more than a week old, and has no cancellation, so the rule fires and creates a `Cancellation`. The order is now a `CancelledOrder` with a shipment, which the prohibition forbids. The transaction is turned away, and the cancellation is not stored. | Unchanged. |
| 2026-12-10 and every night after | The order still meets the rule's condition, because the cancellation was never stored. The rule fires again and is turned away again. | Unchanged, until a `Payment` takes the order out of `UnpaidOrder`. |

An order that never shipped is cancelled on 2026-12-09 with no trouble. A person who then commits a `Shipment` for that order is turned away and told, which is the prohibition doing the job the author gave the prohibition. Of the order that is turned away every night, Dave said: "that use case feels like the spec should be rejected. The question is whether the validator can determine that."

**How the validator determines that from the conditions.**

1. The rule changes what the prohibition reads. The rule creates a `Cancellation`, and the prohibition reads `order is CancelledOrder`, which is defined by `exists (cancellations)`. The names show the overlap.
2. The validator writes down when the rule's effect is forbidden, in terms of the order before the rule runs. After the rule the order is a `CancelledOrder`, and the prohibition forbids a shipment for such an order. So the effect is forbidden when the order has a shipment.
3. The validator sets that beside the rule's own condition. The rule applies to an order that is unpaid, more than a week old, and has no cancellation. Nothing in that condition, and no other prohibition in the spec, says that such an order has no shipment. Both conditions can hold of one order.

The message names the case: rule `CancelUnpaid` applies to an unpaid order that has a shipment, and the cancellation is forbidden for such an order. The author answers the case in the spec, and the validator sees either answer by the same three steps.

- The author adds `and not exists (shipments)` to the rule's condition. The rule leaves a shipped order alone.
- The author adds `never (Shipment where order is UnpaidOrder)`. An unpaid order never ships, so the case cannot arise.

"Both conditions can hold of one order" is, in logic, the statement that some values satisfy both. For simple conditions the validator decides by comparing the conditions. For conditions with arithmetic or dates the validator may call a solver, and the solver's search stays inside the compiler. The message shows the case as conditions and shows no values.

**The same principle covers a prohibition that reads the clock.** `never (Invoice where dueOn < today)` over a stored invoice forbids, today, an invoice that was accepted yesterday, with no rule and no request involved. Check V30 refuses such a spec today, and the validator sees the matter from the text of the sentence.

**What stays as D1 and D2 say.** The runtime still checks every prohibition where the transaction of a tick closes. Dave, 2026-12-06: "Velle can't control the outside world beyond it's runtime: engineers still need to do migrations and fixes by hand in the db, and can make mistakes." A record that arrived by such a change can still be turned away at a tick, and the rejection reaches a human with the rule and the record.

**What is not settled.** Step 2 needs the forbidden case written as a condition on the record. When a prohibition reads something the validator cannot follow, the validator cannot write that condition and cannot say whether the two conditions overlap. Check V29 refuses the spec in that situation today. What the validator does there is the part of D3 that Dave has yet to investigate, and a work item in section 8 holds the investigation.

I recommend yes to the principle.

**If we do it**
- Pro: a rule on a schedule and a rule of a request are judged by one idea, that a rule is read together with the prohibitions, and the two come out differently for a reason an author can follow: one has someone to tell and the other has not.
- Pro: the refusal reads as the product conversation that is missing, with the case named in the author's words.
- Pro: no spec compiles in which a record is turned away at every tick by the spec's own statements.
- Con: the author must answer every case where a scheduled rule and a prohibition meet, including a case that the author knows will not come up in practice.

**If we don't**
- Pro: a rule on a schedule needs no more care from the author than a rule of a request.
- Con: the order of the timeline above is turned away every night, and the only notice is a report at run time to whoever runs the scheduler.

#### Proposed changes

- Check V29 keeps refusing a spec in which a rule on a schedule, or behind `after commit`, applies to a record for which a prohibition forbids the rule's effect. The message is reworded to name the case as conditions and to show no values, with `compiler/src/test/resources/diagnostics/V29-firing-breaks-never.velle` regenerated.
- The entry for V29 in `wiki/Normative/checks.md`, and "A rule that fires with nobody asking cannot create what a constraint forbids" in Reference §21, state the principle and the purpose above in place of the demand for a proof.
- When the validator cannot write the forbidden case as a condition, check V29 stops refusing the spec and the compiler prints an advisory in place of the error. The advisory names the rule, the prohibition, and the read that the validator could not follow. The spec in `compiler/src/test/resources/diagnostics/V29-firing-not-proven.velle` compiles and draws the advisory, and the advisory gets an entry after A10 in `wiki/Normative/checks.md`.

**Decided:** yes, Dave, 2026-12-06: "D3: yes." On the part that was not settled, Dave said: "if the validator can't prove it, maybe add an advisory for now. The purpose of the advisory is just so I am aware of future use cases where we run into this situation." So the advisory is there to bring such specs to Dave's attention, and what the validator does in that situation may be decided again once real specs have drawn the advisory. Earlier the same day Dave had answered that a rule on a schedule is judged as a rule of a request is, and then reopened the decision because "scheduled rules do feel different from rules on incoming acts". This answer replaces that one.

### D4. "Guarantee" stops being a kind of `never` · Decided 2026-12-06

Does a `never` come in two kinds, a refusal over a request and a constraint over a stored shape, with no third kind?

The root `CLAUDE.md` and Reference §21 list three kinds, and define a guarantee as a prohibition that "binds the spec's own rules, proven". Under D1 and D2 no prohibition binds the rules in that sense. The author also never chose a guarantee. The compiler made a `never` a guarantee whenever a rule assigned a field that the sentence read.

I recommend yes. The compiler may still find that no request can ever be turned away by a sentence, and may use that finding in other checks and say so in `velle describe`. That finding is information about a constraint, and is not a different kind of sentence.

**If we do it**
- Pro: the kind of a `never` follows from the shape the sentence names and from nothing else, so an author can tell the kind by reading the sentence.
- Pro: how a value is kept, as a stored number or worked out from records, stops changing what a sentence over the value does.
- Con: one of Dave's stated principles in the root `CLAUDE.md` is reworded, and the word leaves `wiki/Normative/GLOSSARY.md` and Reference §21.
- Con: a spec no longer shows, by compiling, that a sentence can never be broken. An author who wants that assurance has only what the compiler reports.

**If we don't**
- Pro: the three words stay as Dave defined them.
- Con: "guarantee" names something no check enforces, so the word describes a finding and reads as a promise.

#### Proposed changes

- The root `CLAUDE.md`, "Design principles", names two kinds of `never` in place of three.
- Reference §21, "Three kinds of prohibition, by the shape it names", becomes two kinds, and `wiki/Normative/GLOSSARY.md` changes the entry for "prohibition".
- `wiki/Normative/checks.md` and `wiki/Normative/evaluation.md` replace "guarantee" wherever the word names a kind.

**Decided:** yes, Dave, 2026-12-06: "I don't think 'guarantee' as a word with special meaning is needed in regards to prohibitions, no." Dave first said "I'm not even sure what guarantee was supposed to mean." The word was meant for a sentence about state that only the spec's rules can produce, such as `never (Account where balance >= 0 and suspended)` in Reference §21: a statement an author makes about the author's own rules, which the compiler checks. Of that idea Dave said: "Isn't that the principle I already stated? ... That principle is about velle specs in general." The principle is D1. A spec whose rules contradict a statement of the spec is refused under D1 whatever kind the statement is, so no kind of `never` is needed to ask for that.

### D5. What decides the reading of a sentence over a request when both readings are consistent · Decided 2026-12-06

A rule of the request changes a field that the sentence reads, and the sentence is consistent whether read before the rule or after. Which reading does the runtime take: does the shape that the sentence names decide, does the validator choose, or is every sentence read after the rules have run?

The spec below is the first spec of section 4, case 3. The sentence reads `amount`, which belongs to the request, and `account.balance`, which belongs to the stored account, so the sentence cannot be moved to `Account`.

```velle
act Account {                          -- A stored account.
    owner: text
    balance: decimal                   -- The balance is a number kept on the record.
}

transient act Withdraw {               -- The request. The runtime handles a Withdraw and does not keep one.
    account: one Account
    amount: decimal
}

-- "A withdrawal is never for more than the account holds."
-- The sentence reads `account.balance`, and the rule below assigns `account.balance`.
never (Withdraw where amount > account.balance)

rule ApplyWithdrawal when Withdraw {
    account.balance = account.balance - amount    -- This line lowers the balance by the amount.
}
```

Take a withdrawal of 5 from an account that holds 8.

- Read against the state the request finds, the sentence compares 5 with 8. The withdrawal is accepted and leaves 3.
- Read against the state the request leaves, the sentence compares 5 with 3. The withdrawal is turned away.

A withdrawal of 1 from 10 is accepted under both readings, so neither reading is a contradiction. The validator can see that the two readings differ, as section 4 shows, and consistency cannot choose between them. Something else has to decide.

- **Option A: the shape that the sentence names decides.** A sentence over a request reads the state the request finds. A sentence over a stored shape reads the state the request leaves. The withdrawal of 5 from 8 is accepted. Reference §21 says this today.
  - Pro: an author and a product owner can tell the reading from the sentence alone.
  - Pro: the sentence above and the close-account sentence of case 2 both mean what their authors meant.
  - Pro: D2 lets an author write `never (Account where balance < 0)`, so a sentence about the result has a place to be written.
  - Con: `never (Withdraw where account.balance < 0)` compiles and lets an overdraft through. D6 is about telling the author.
  - Con: a sentence about the state a request leaves that also needs a field which only the request carries cannot be moved to a stored shape. With a field `keepAtLeast` on `Withdraw`, the author who means the balance after the withdrawal writes `never (Withdraw where account.balance - amount < keepAtLeast)`, which repeats the arithmetic of the rule. Dave, 2026-12-06: "that feels like it's a small gap, and an awkward thing to say." No checked-in spec needs this.
  - The `is held` sentence, which is read where the transaction closes today as an exception, is the subject of D7.
- **Option B: the validator chooses the consistent reading.** The validator tries both readings and takes the one that is not a contradiction, as in case 2.
  - Pro: the close-account sentence needs no rule about shapes.
  - Con: the sentence above has two consistent readings, so this option decides nothing here, and a second rule is needed for exactly this case.
  - Con: what a sentence means would depend on the rules elsewhere in the spec. Adding a rule could change the meaning of a sentence that the author did not touch.
- **Option C: every `never` reads the state the request leaves.** Reading a sentence early is only an optimization, as Dave first thought. The withdrawal of 5 from 8 is turned away.
  - Pro: one moment serves every sentence.
  - Con: the sentence above no longer means what the words say. An author would have to write `amount > account.balance + amount` to say "not more than the account holds".
  - Con: the close-account sentence turns away every close, and "you cannot close a closed account" cannot be said.

I recommend option A.

**Decided:** option A, Dave, 2026-12-06: "D5 is option A". The shape that the sentence names decides. Dave first checked the two gaps of option A. Of the `keepAtLeast` gap Dave said "that feels like it's a small gap, and an awkward thing to say", and the `is held` sentence was settled as D7 so that the answer here is not reversed later.

### D6. The compiler advises when a sentence about a stored record is written over a request · Decided 2026-12-06

Does the compiler print an advisory for a sentence over a request when the three facts of case 3 hold together: the condition reads only the record the request points at, a rule of that request assigns a field the condition reads, and both readings are consistent?

The advisory would name the sentence and the rule, say that the sentence is read before the rule runs, and suggest writing the sentence over the stored shape. `never (Withdraw where account.balance < 0)` is the case.

I recommend yes. The design principle in the root `CLAUDE.md` fits: the compiler "advises when the meaning is defined but the author may not have intended it, and the advisory is silenced by an explicit spelling". The spelling that silences the advisory is not designed here. An author can mean "no withdrawal from an account that is already overdrawn" and nothing more, and that author needs a way to say so. If D6 is yes, that spelling becomes a decision of its own in this file.

**If we do it**
- Pro: the one remaining way to write an overdraft check that turns nothing away is pointed out at compile time.
- Con: a new spelling is needed to silence the advisory, and the language grows by that spelling.

**If we don't**
- Pro: nothing is added to the language.
- Con: the spec of case 3 compiles in silence and lets the overdraft through, as the spec does today.

#### Proposed changes

- A new advisory in `compiler/src/main/kotlin/velle/Validator.kt`, with an entry in `wiki/Normative/checks.md` and a fixture under `compiler/src/test/resources/diagnostics/`.
- `working-docs/examples/survey/73-after-handling-on-request-accepted.velle` draws the advisory, asserted in `SentenceAboutTheBooksAfterARequestTest.kt`.

**Decided:** yes, Dave, 2026-12-06: "go with the advisory". Dave first asked whether the sentence draws the advisory alone or only beside `never (Withdraw where amount <= 0)`. The sentence draws the advisory alone: each of the three facts is about one `never` and the rules of the request that the `never` names, and no other sentence takes part. The advisory is the next after A10 in `wiki/Normative/checks.md`. The wording shown to Dave was: "the 'never' (Withdraw where account.balance < 0) is read when a Withdraw arrives, before rule 'ApplyWithdrawal' assigns 'Account.balance'. The sentence turns away a withdrawal from an account that is already below zero. The sentence does not stop a withdrawal that takes the account below zero. If the sentence is about the account after the withdrawal, write 'never (Account where balance < 0)'." The spelling that silences the advisory is D8.

### D7. A required reference is the limit that a delete works within, and no `is held` sentence is demanded · Decided 2026-12-06

Does the compiler accept a rule that deletes a record which a required reference can point at, with no `is held` sentence demanded, and does the runtime turn away a transaction that leaves a required reference pointing at a deleted record?

Dave asked on 2026-12-06 that `is held` be settled in this file, so that the answer to D5 is not reversed later: "let's make sure it fits." The spec is cut down from `examples/moderation/moderation.velle`.

```velle
act Seller {
    name: text
}

act Payout {
    seller: one Seller                 -- A required reference. This line says "a payout always has a seller".
    amount: integer
}

transient act HandOverAndClose {       -- "Reassign this payout to another seller and delete the first seller."
    payout: one Payout
    departing: one Seller
    successor: one Seller
}

-- Today check V24 demands this sentence before the compiler accepts `delete departing` below.
-- The runtime reads the sentence where the transaction closes, as the one exception to the rule for requests.
-- Under D7 the author deletes this sentence.
never (HandOverAndClose where departing is held)

rule ApplyHandOver when HandOverAndClose {
    payout.seller = successor          -- This line moves the payout's reference to the successor.
    delete departing                   -- This line deletes the seller who leaves.
}
```

This spec is the spec of section 1 with a delete in place of an assignment.

| | The withdrawal of section 1 | The spec above |
|---|---|---|
| The limit, stated over a stored shape | `never (Account where balance < 0)` | `seller: one Seller` on `Payout` |
| The rule that could break the limit unaided | `account.balance = account.balance - amount` | `delete departing` |
| What the compiler does today | Check V10 refuses the spec. | Check V24 refuses the spec. |
| What the author writes to get past the check | A second sentence over the request that restates the limit. | A second sentence over the request that restates the limit. |

Dave, 2026-12-06, on the sentence beside the rule: "the case where there's a `never` on an `act` with `is held` then fires a `rule` that explicitly deletes that record is goofy." The use Dave named as legitimate is a migration that moves several records and deletes the old one, all or nothing. Dave also said how the validator must not serve that use: "I don't want the validator to implement that small gap in a way that it becomes a big hole and I go chasing down edge cases just to satisfy it."

I recommend yes. Under D7 nothing in the validator mentions `is held` together with `delete`.

- The runtime checks every required reference where a transaction closes. The spec above, with the sentence deleted, gives the three answers that Reference §12 describes today. The request goes through when nothing is left pointing at the departing seller. The request is turned away when the departing seller is owed a second payout, and when the caller names one seller as both, and the rejection names the payout that would be left pointing at a deleted seller.
- The compiler refuses only a contradiction under D1, such as a rule that deletes the seller of a payout and always keeps the payout.
- `is held` in a sentence over a request reads the state the request finds, as option A of D5 says of every such sentence. `never (CloseAccount where seller is held)` in `examples/moderation/moderation.velle` keeps working, because the rule of that request does not change what refers to the seller.
- An author who keeps the sentence in the spec above gets every reassignment turned away, since the payout still points at the departing seller when the request arrives. The spec is not a contradiction, because a request that names a seller nothing refers to still passes. The advisory of D6 covers the case with no rule of its own.

**If we do it**
- Pro: one rule serves every sentence over a request, and the exception in Reference §21, "A refusal that asks `is held` is read at the end of the transaction", is removed.
- Pro: a reference to a deleted record cannot be stored, whatever the spec says. This leans on the principle "a design in which a wrong state cannot be represented beats one in which it is checked".
- Pro: a rule added elsewhere in the spec no longer changes when a sentence is read, which is the trouble that OQ305 lists.
- Con: the runtime does not make this check today. The OQ305 file cites a test in `RefusalsReadWhereTheTransactionClosesTest` showing that the runtime alone would store the reference, which then reads as absent.
- Con: a spec written for today's compiler that keeps the sentence starts turning requests away, and the advisory is the only notice. `HandOverAndClose` in `examples/moderation/moderation.velle` and `working-docs/examples/survey/24-delete-and-hand-over-one-request.velle` are the two specs with such a sentence. No other file under `examples/` uses `is held`.
- Con: the request is turned away by the declaration `seller: one Seller` and by no `never`. Reference §12 already says that each reference states, by how the reference is declared, whether a request is turned away.

**If we don't**
- Pro: nothing changes in the runtime or in check V24.
- Con: D5 keeps one exception, and the meaning of an `is held` sentence keeps depending on the rules elsewhere in the spec.
- Con: an author keeps restating, over each request that deletes, a limit that the reference already declares.

#### Proposed changes

- The runtime turns away a transaction that leaves a required reference pointing at a deleted record, and the rejection names the record still pointing.
- Check V24, in `compiler/src/main/kotlin/velle/validation/ReferentialCompletenessCheck.kt` and `DeletionSideReferenceCheck.kt` beside that file, stops demanding an `is held` sentence or condition of a rule that deletes, and `wiki/Normative/checks.md` rewrites the entry for V24.
- `compiler/src/main/kotlin/velle/validation/DoorSet.kt` drops the branch that reads an `is held` sentence where the transaction closes.
- Reference §21 loses "A refusal that asks `is held` is read at the end of the transaction", and Reference §12, "Deleting a record that others point at", is rewritten around the required reference.
- `examples/moderation/moderation.velle` loses `never (HandOverAndClose where departing is held)`, and `working-docs/examples/survey/24-delete-and-hand-over-one-request.velle` loses the same kind of sentence.
- OQ305 D1 is answered by this decision, as option D of that file, and the session that holds OQ305 is told.

**Decided:** yes, Dave, 2026-12-06. Of the reasoning above, and of the spec with the sentence deleted, Dave said "that makes sense to me", and then answered the two decisions together: "D5 is option A, then yes?"

### D8. Whether the advisory of D6 has a spelling that silences it now · Decided 2026-12-06

Does Velle gain, in this build, a spelling by which an author says "this sentence means the record as the request finds the record", so that the advisory of D6 is not printed for that sentence?

D6 is decided, and D6 left this open. The spec is `working-docs/examples/survey/73-after-handling-on-request-accepted.velle`.

```velle
act Account {                          -- A stored account.
    owner: text
    balance: decimal                   -- The balance is a number kept on the record.
}

transient act Withdraw {               -- The request. The runtime handles a Withdraw and does not keep one.
    account: one Account
    amount: decimal
}

-- The compiler prints the advisory of D6 for this sentence.
-- One author meant "an account is never below zero" and moves the sentence to `Account`. The advisory stops.
-- Another author meant "no withdrawal from an account that is already overdrawn", which is what the sentence does.
-- That second author has nothing to change, and the advisory is printed at every compile.
never (Withdraw where account.balance < 0)

rule ApplyWithdrawal when Withdraw {
    account.balance = account.balance - amount    -- This line lowers the balance by the amount.
}
```

- **Option A, recommended: no spelling in this build.** The advisory is printed for the second author until a spec that needs the spelling is found, and the spelling is designed against that spec.
  - Pro: nothing is added to the language without a use to test the addition against. No spec under `examples/` or `working-docs/examples/survey/` is written by the second author.
  - Pro: an advisory never stops a spec compiling.
  - Con: this leans against the design principle in the root `CLAUDE.md` that an advisory "is silenced by an explicit spelling". The second author reads a message that the author cannot make go away.
- **Option B: a word in the sentence.** The sentence gains a closing phrase, sketched here as `never (Withdraw where account.balance < 0 on arrival)`. The wording of the phrase is a sketch and would be decided with this option.
  - Pro: the principle is kept, and the sentence says its own moment to every reader.
  - Con: the language gains a phrase that changes nothing about what the runtime does. A reader may take a sentence without the phrase to mean something else, when both mean the same.
  - Con: OQ301 D1 asks for the mirror of this phrase, a way to say "the state the request leaves" over a request, and D5 answered that no such way is needed. One phrase without the other is an odd half.

**Decided:** option A, Dave, 2026-12-06: "wait for a breaking spec." No spelling is added in this build. The spelling is designed when a spec is found whose author means the record as the request finds the record and has no way to quiet the advisory.

## 6. What the decisions do to the other open questions

This table is my reading. Each row is checked with the session that holds that OQ before anything is closed.

| OQ | What the OQ is about | What D1 and D2 do to the OQ |
|---|---|---|
| OQ301 | An author cannot say "the state this request leaves" in a sentence over a request, and the spec of section 1 does not compile. | D2 removes the refusal. Option A of D5 answers the first part with "write the sentence over the stored shape". |
| OQ81 | The compiler refuses a `never` that follows a relationship a rule assigns, as not proven. | The refusal goes with check V10. |
| OQ53 | Specs that are right and that a check refuses. | The specs refused by check V10 leave the list. |
| OQ279, OQ282, OQ283 | Whether a check that has no answer stays silent or prints a note, and how many notes. | A spec never waits on a proof, so a check with no answer has nothing to report. OQ282 D1 awaits Dave today and is worth reading again in that light. |
| OQ280 | The error from the check on a limit of one record rests on a state the compiler set up itself. | Unchanged in substance. The same definition from D1 applies. |
| OQ305 | A sentence that reads `is held` is about the state a request leaves and is written over the request. | D7 answers OQ305 D1 with option D of the OQ305 file. |
| OQ307 | Two functions in the compiler disagree on whether a sentence over a shared shape is a refusal. | Unchanged. |

## 7. The build

This section is the plan for D1 to D8. D5 keeps the rule that Reference §21 states today, and D8 adds nothing in this build, so neither changes a file by itself.

1. Establish what the runtime does today with a `never` over a stored shape whose field a rule assigns, in a test, and make the runtime check the sentence where the transaction closes if the runtime does not.
2. Change `checkNeverReadsNoAssignedField` in `compiler/src/main/kotlin/velle/validation/NeverObligationCheck.kt` so that a rule of a request that could leave a forbidden record is no longer an error.
3. Confirm in a test that check V41 refuses `compiler/src/test/resources/diagnostics/V10-guarantee-broken.velle`, in which a rule sets the flag that a `never` forbids for every request. If check V41 does not, extend check V41, since that spec holds a contradiction under D1.
4. Find what the other checks lose. `wiki/Normative/checks.md` says that only a proven prohibition is used as a starting fact by checks V1, V5, V15, and V16, and as a fact about presence by checks V11 and V36. A prohibition that the runtime enforces where every transaction closes holds of the stored records at the start of the next transaction, and may not hold in the middle of one. Each of the six checks is read for which of the two the check needs. Result: the six checks lose nothing. `findSpendableNevers` in `compiler/src/main/kotlin/velle/validation/SpendableNevers.kt` lets a check rely on a prohibition only when no rule assigns a field the prohibition reads, so a prohibition that check V10 had to prove was never one that another check relied on.
5. Decide the fate of the code in `NeverProofs.kt` under "kept where the transaction closes". That code accepts a rule that leaves a forbidden record when another rule always puts the record right. Under D2 the spec compiles without that proof.
6. Update the fourteen test files under `compiler/src/test/kotlin/velle/` that mention V10, among them `NeverProofTest.kt`, `GuaranteesKeptAtClose.kt`, `GuaranteeAtTransactionCloseTest.kt`, `RefusalReadsAssignedFieldTest.kt`, and `proofrun/ProofsHoldAtRunTimeTest.kt`.
7. Rewrite Reference §21, "What the compiler checks", and the entry for V10 in `wiki/Normative/checks.md`.
8. Rename the survey files whose result changes, starting with `73-after-handling-over-stored-field-refused.velle` and `73-after-handling-other-rule-refused.velle`, and rewrite their rows in the survey README through `tools/work survey --replace`.
9. Read `examples/` for sentences over a request that only restate a sentence over a stored shape, as `examples/pharmacy/pharmacy.velle` may hold, and report them to Dave. Whether an example keeps both sentences is his choice.
10. Make the runtime turn away a transaction that leaves a required reference pointing at a deleted record, with a rejection that names the record still pointing, and pin the three answers of D7 in a test.
11. Change check V24, in `compiler/src/main/kotlin/velle/validation/ReferentialCompletenessCheck.kt` and `DeletionSideReferenceCheck.kt`, so that a rule that deletes is refused only for a contradiction under D1.
12. Remove from `compiler/src/main/kotlin/velle/validation/DoorSet.kt` the branch that reads an `is held` sentence where the transaction closes.
13. Rewrite Reference §12, "Deleting a record that others point at", remove "A refusal that asks `is held` is read at the end of the transaction" from Reference §21, and rewrite the entry for V24 in `wiki/Normative/checks.md`.
14. Delete `never (HandOverAndClose where departing is held)` from `examples/moderation/moderation.velle` and the matching sentence from `working-docs/examples/survey/24-delete-and-hand-over-one-request.velle`, and read the other survey files numbered 24 for results that change.
15. Add the advisory of D6 after A10: the test of the three facts in the validator, an entry in `wiki/Normative/checks.md`, a fixture under `compiler/src/test/resources/diagnostics/`, and tests that `never (Withdraw where account.frozen)`, the close-account sentence, and `never (Withdraw where amount > account.balance)` draw nothing.
16. Reword the message of check V29 so that the message names the case as conditions, in the author's words, and shows no values, and regenerate `compiler/src/test/resources/diagnostics/V29-firing-breaks-never.velle` and `wiki/Normative/diagnostics.md`.
17. Rewrite the entry for V29 in `wiki/Normative/checks.md` and "A rule that fires with nobody asking cannot create what a constraint forbids" in Reference §21 around the principle and the purpose of D3.
18. Confirm in a test that the rejection of a tick reaches the code that called the tick with the rule and the record the rule ran for, as `wiki/Normative/evaluation.md`, "Errors, refusals, and retry", says.
19. Change check V29 so that a spec is no longer refused when the validator cannot write the forbidden case as a condition. The compiler prints an advisory that names the rule, the prohibition, and the read the validator could not follow. Add the entry after A10 in `wiki/Normative/checks.md` and a test that `compiler/src/test/resources/diagnostics/V29-firing-not-proven.velle` compiles and draws the advisory. Check V26 judges a rule that deletes by the same proof, and is read for whether the same change applies.
20. Reword the design principle in the root `CLAUDE.md` so that a `never` is a refusal, which binds the caller over a transient act, or a constraint, which binds the stored records over a persistent shape, and show Dave the new wording before the commit, since the principle is his.
21. Rewrite Reference §21, "Three kinds of prohibition, by the shape it names", as two kinds, change the entry for "prohibition" in `wiki/Normative/GLOSSARY.md`, and replace "guarantee" in `wiki/Normative/checks.md`, `wiki/Normative/evaluation.md`, the other wiki pages that use the word for a kind, the comments of `examples/pharmacy/pharmacy.velle`, and the names and messages in the compiler, among them `guaranteeNotKept` in `NeverObligationCheck.kt` and the test files `GuaranteesKeptAtClose.kt` and `GuaranteeAtTransactionCloseTest.kt`.

## 8. Work items

- [x] Write a test that says whether the runtime turns away a transaction that leaves a record forbidden by a `never` over a stored shape whose field a rule assigns. The runtime already does, with no change: `compiler/src/test/kotlin/velle/RulesWorkWithinProhibitionsTest.kt`.
- [x] Check in the close-account spec of section 4, case 2, as a survey file, with a test that closes an open account and is turned away on a second close. The spec is held in `compiler/src/test/kotlin/velle/SentenceReadBeforeItsRuleAdvisoryTest.kt`, "a sentence that would forbid every request if read after the rule draws nothing, and a second close of one account is turned away", where a spec that compiles belongs once the question settles.
- [x] Check in the first spec of section 4, case 3, as a survey file, with a test that a withdrawal of 5 from 8 is accepted. The spec is held in the same test file, "a sentence that reads the withdrawal's own amount beside the balance draws nothing, and a withdrawal of 5 from 8 is accepted".
- [x] Record in a test what check V41 says of `compiler/src/test/resources/diagnostics/V10-guarantee-broken.velle` with check V10 out of the way. Check V41 said nothing at first, because the check did not count a record that a rule assigns through a path such as `account.suspended`. Check V41 now counts such a record and refuses the spec: `NeverProofTest.kt`, "a rule that always sets the flag a prohibition forbids cannot take effect beside the prohibition, and the spec is refused".
- [x] Read checks V1, V5, V15, V16, V11, and V36 for what each takes from a proven prohibition, and write the result into section 7, step 4.
- [x] Write a test that says what the runtime does today with a transaction that leaves a required reference pointing at a deleted record. The runtime stored the reference, which then read as absent. The runtime now turns the transaction away: `compiler/src/test/kotlin/velle/RefusalsReadWhereTheTransactionClosesTest.kt`, "with no is held sentence a rule that deletes a held record compiles, and the runtime turns away the request that would leave the shop pointing at a record that is gone".
- [x] Tell the session that holds OQ305 that D7 answers OQ305 D1, and the session that holds OQ301 that D2 and D5 answer OQ301 D1 and D2. No session holds OQ305, OQ301, or OQ53 (`tools/work status`, 2026-12-06), so the report to Dave says which decisions of each are answered here.
- [x] Report to Dave each spec under `examples/` and `working-docs/examples/survey/` that draws the advisory of D3 once the advisory is built, since the advisory exists to show him those cases. No spec under `examples/` or `working-docs/examples/survey/` draws the advisory, which is A12 in `wiki/Normative/checks.md`. The spec that draws A12 is in `compiler/src/test/kotlin/velle/FiringTheCompilerCouldNotJudgeTest.kt`.
- [x] Build section 7 once every decision is decided, by the `implement` skill. Built on branch `oq311` in six commits. Two parts are left to questions of their own: OQ315 holds how a message names a case that turns on a value (step 16), and OQ316 holds the wording of the principle in the root `CLAUDE.md` (step 20).
