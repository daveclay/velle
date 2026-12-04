# OQ288 — What it takes for the solver to work out `exists`, `count`, and `sum`

**Status:** opened 2026-12-04 from a conversation with Dave about the list in `checks.md` V9. Investigated the same day. Needs no decision: D1 and D2 are decided. Nothing is built; the work items in section 7 are the build.

**In plain terms:** many business rules say "there is a payment", "no more than one open flag", or "the total of the fills". The compiler can compare such statements only a little, so it refuses some specs that are right, and for some specs that are wrong it can say only "cannot prove" where it could show the mistake. This file says what the compiler does with these reads today, what each refused spec lacks, and what it would take to close the gap.

**See:** `checks.md` V9 (the list of what the solver does not work out) · `wiki/Implementation/Translation-for-the-solver.md`, sections 3, 4, and 5 (how these reads are handed to the solver today) · `compiler/src/main/kotlin/velle/translation/BodyReads.kt` (what a rule's changes do to an `exists`, a `count`, or a `sum`) · OQ53 (refusals that are one check's own) · OQ278 (V12 waits on a count) · OQ81 (a prohibition enforced while the system runs instead of proven) · OQ283 and OQ279 (the solver running out of steps)

---

## The words and labels this file uses

A **read over many records** is `exists`, `count`, `sum`, `is empty`, `is not empty`, `is held`, `first`, or `latest`: an expression whose value depends on which records there are, not on the fields of one record.

A **named record** is a record a question to the solver mentions: the record a rule fires for, a record reached from it through a reference, and a record the rule creates or deletes. The solver reasons about named records one at a time. It has no direct way to reason about "every record there is".

| Label | What it is | Section |
|---|---|---|
| C1 | A delete from a collection with a `where` | 2 |
| C2 | A delete of a record that `is not held` | 2 |
| C3 | A record that leaves the filter of a `sum` | 2 |
| C4 | `count` beside `is empty` over one collection | 2 |
| C5 | A limit of one record, written in a second spelling | 2 |
| C6 | A delete that can truly break a count | 2 |
| C7 | A rename that can truly break a rule of one name each | 2 |
| C8 | A relabel that can truly break a lookup by label | 2 |
| W1 | Facts about named records | 3 |
| W2 | Statements about every record | 3 |
| W3 | A fixed number of records | 3 |
| D1 | Which way the solver is given these reads | 4 |
| D2 | Which reads are built first | 4 |

## 1. What the solver does with these reads today

`checks.md` V9 says each of these reads is "a value the solver may choose freely". That undersells it. The compiler already tells the solver four things about them.

- **One read is one value.** The same read on the same record is the same value everywhere in a question, so `exists Payment for this` and `not exists Payment for this` never hold together (`ConditionQuestionsTest`, "exists and not exists over one collection share one unknown and never hold together").
- **A count is zero or more** (`ConditionQuestionsTest`, "a count below zero never holds").
- **A named record that meets the filter is in the collection.** So the `exists` is true and the count is at least one (`KnownMembers` in `BodyReads.kt`).
- **A rule that only adds records raises the read by what it adds.** After a rule creates a record, an `exists` is its value before or the new record meeting the filter, and a `count` or a `sum` grows by the new record (`GuardProofTest`, "a record the body creates for this is a guard"; `NeverProofTest`, "the return to stock with every quantity zero or more is proven"). A rule that only deletes from a collection with no `where` may only lower it (`NeverProofTest`, "releasing a hold can only take a hold away, so it keeps a shipped order free of holds").

What it does not tell the solver is everything else: that a true `exists` means some record is there, that `count`, `exists`, and `is empty` over one collection are tied to each other, what a delete does to a collection with a `where`, what happens when a record stops meeting a filter, and what `is held` means.

## 2. The specs refused today, and what each lacks

Five specs under `working-docs/examples/survey/` are refused through one of these reads, and three tests in `NeverProofTest` hold a refusal of the same kind. They fall in two groups.

### Specs that are right, and refused

**C1. A delete from a collection with a `where`.** `66-teardown-never-exists-deleted-refused.velle`:

```
act Environment {
    name: text unique
    owner: text
    createdOn: timestamp on create
}

act Server {
    environment: one Environment
    size: Size
    isPublic: boolean initially false
}

act Database {
    environment: one Environment
    backedUp: boolean initially false
}

never (Database where not backedUp and exists (Server where environment == this.environment and isPublic))   -- no database without backups beside a public server

shape Expired = Environment where createdOn < now - 7 days

rule TerminateServers when (Server where environment is Expired) on Nightly {
    delete this   -- [V26]: not proven, though taking a server away can never make the `exists` true
}
```

Lacks: a delete can only take a record out of a collection, with a `where` or without, as long as the `where` reads nothing through the deleted record.

**C2. A delete of a record that `is not held`.** `66-teardown-never-through-reference-refused.velle` has `never (Server where isPublic and environment.holdsCustomerData)` and a rule that deletes an `Environment` only where `this is not held`. Lacks: `is not held` means no named record's reference points at the record, so no `Server` reads the deleted `Environment`.

**C3. A record that leaves the filter of a `sum`.** `examples/pharmacy/pharmacy.velle` cannot state `never (StockLot where onHand < 0)`. The balance is `received - sum(fills where ConsumingFill, quantity) + ...`, and the rule `ReturnUncollected` creates a `ReturnToStock`, which takes one fill out of `ConsumingFill` (`NeverProofTest`, "a return to stock that takes a fill out of the consuming set is not proven, since a fill leaving a sum's filter is not followed"). Lacks: when one named record leaves a filter and no other record's place changes, the sum falls by that record's amount.

**C4. `count` beside `is empty`.** `74-count-and-empty-answers-refused.velle`: a rule over `count(order.items) > 0` and a rule over `order.items is empty` answer every request between them, and V18 does not see it. Lacks: a collection is empty exactly when its count is zero.

**C5. A limit of one record in a second spelling.** OQ278: V12 accepts `(OpenDelinquencyFlag for account)` only beside the limit spelled `count(OpenDelinquencyFlag where account == this) > 1`, as in `examples/membership/membership.velle`. Lacks: a count above one means two different records meet the filter, which lets the solver compare one spelling of the limit with another.

### Specs the rule can truly break

In these three the compiler says "cannot prove". The rule can leave a forbidden record, so no proof exists. What is missing is the example that shows the author the mistake. `RulesThatBreakAReadOverManyRecordsTest` runs each spec with the validator left out and holds that the runtime refuses the commit when its transaction closes.

**C6.** `NeverProofTest`, "a delete read through a count the compiler does not work out afterwards is not proven": `never (Order where count(lineItems) == 1)` beside a rule that deletes a line item. An order with two items is left with one.

**C7.** `09-lookup-in-never-writer-refused.velle`: `never (Field where count(Field where kindName == this.kindName and name == this.name) > 1)` beside a rule `field.name = newName`. Nothing stops the new name being another field's name. The spec owes a refusal such as `never (RenameField where exists (Field where kindName == field.kindName and name == newName))`. With that refusal the spec is right, and proving it needs what C5 lacks.

**C8.** `03-assigned-field-refused.velle`: `never (Submission where parentLabel is some and parent is none)`, where `parent` is found by its label, beside a rule that changes a label. An earlier submission that named the old label is left with no parent. Whether a stored submission should be judged again after a relabel is a question about what the author means, and belongs with OQ81.

## 3. Three ways to give these reads to the solver

**W1. Facts about named records.** Keep each read as one value, as today, and add facts that tie it to named records. Each fact is true of every state, so it can only let the solver prove more, never prove something false.

- A true `exists` names a record: the solver is given one more record that meets the filter. A false `exists` says each named record does not meet it.
- `is empty`, `exists`, and a `count` compared with zero are the same statement (C4).
- A `count` above a small number names that many different records. A `count` at or below it says that among any more named records that meet the filter, two are the same record (C5, C7).
- `is held` is an `exists` over every reference that can point at the record (C2).
- A delete only takes a record out (C1).
- For a rule body, the compiler first asks the solver a question of its own: can any record, other than the ones the body names, change its place in this collection? When the solver proves none can, the read after the body is its value before, less each named record that left and plus each that joined (C3).

**W2. Statements about every record.** Tell the solver what `exists` means outright: "there is a record such that". Solvers accept such statements and are not guaranteed to finish on them. The answer would more often be "could not tell" at the step limit, which is what OQ283 and OQ279 already suffer from. A `count` and a `sum` have no such statement at all.

**W3. A fixed number of records.** Ask the question for a world of, say, three records of each shape, where every read can be computed exactly. An answer of "no example with three records" proves nothing about four. This way can only find examples, as for C6, C7, and C8. It cannot accept a spec.

## 4. Decisions

### D1. The solver is given these reads as facts about named records · Decided 2026-12-04

Is W1 the way the solver is given `exists`, `count`, `sum`, and `is held`, with no statement about every record there is?

I recommend yes.

The spec of C1, `working-docs/examples/survey/66-teardown-never-exists-deleted-refused.velle`, with what W1 changes:

```
Size is one of "small", "large"

act Environment {
    name: text unique
    owner: text
    createdOn: timestamp on create
}

shape Expired = Environment where createdOn < now - 7 days   -- an environment older than seven days

act Server {
    environment: one Environment
    size: Size
    isPublic: boolean initially false
}

act Database {
    environment: one Environment
    backedUp: boolean initially false
}

never (Database where not backedUp and exists (Server where environment == this.environment and isPublic))
    -- today: the `exists` after the delete is a new value the solver may choose, so "not proven"
    -- W1: a delete only takes a record out, so the `exists` after is true only if it was true before

rule TerminateServers when (Server where environment is Expired) on Nightly {
    delete this   -- W1: accepted, the database that was allowed before is allowed after
}
```

**If we do it**
- Pro: C1 to C5 are accepted. The pharmacy can state "stock never goes below zero" as a prohibition over the lot.
- Pro: C6 and C7 draw an example the author can read, in place of "cannot prove".
- Pro: every question still ends in a fixed number of steps, and a missing fact can only cost a proof.
- Con: the list in `checks.md` V9 becomes harder to state. Today it is "the solver does not work out `exists`". Afterwards it is "the solver works out `exists` for the records a question names", and an author whose spec is refused has less to go on.
- Con: each fact gives the solver more records and more to try. I have not measured what that does to the step limit on the specs under `examples/`. The measurement is a work item, and it comes before anything is merged.
- Con: the body question, "can any other record change its place", is a new kind of question in the proof. A fault in it could accept a spec that is wrong. `NeverTranslationMatchesRuntimeTest` and `ProofsHoldAtRunTimeTest` are the guard, and both need new cases.

**If we don't**
- Pro: nothing to build, and the list in V9 stays simple.
- Con: C1 to C5 stay refused, and an author keeps moving a rule about the books onto a request, as `examples/pharmacy/pharmacy.velle` does with `dispensable`.
- Con: OQ278 has no way forward but more spellings read by hand.

**If we take W2 instead**
- Pro: `exists` is stated once, in full.
- Con: more answers of "could not tell", and nothing for `count` or `sum`.

#### Proposed changes

- `compiler/src/main/kotlin/velle/translation/BodyReads.kt` and `ExpressionTranslation.kt`: the facts of W1.
- `compiler/src/main/kotlin/velle/translation/NeverQuestions.kt` and `RuleBodyQuestions.kt`: the body question of W1.
- `wiki/Normative/checks.md` V9: the paragraph "The translation does not work out" rewritten for these reads.
- `wiki/Implementation/Translation-for-the-solver.md`, sections 3 to 5.
- Survey files 66 and 74 validate. `examples/pharmacy/pharmacy.velle` gains `never (StockLot where onHand < 0)`.

**Decided:** yes, W1, on 2026-12-04. Dave: "OQ288 recommendations look right to me."

### D2. `exists`, `count`, `sum`, and `is held` are built, and `first` and `latest` wait · Decided 2026-12-04

Are `first`, `latest`, and a lookup by a key left as they are for now?

I recommend yes.

`first` and `latest` pick one record by an order, so working them out needs facts about the order of every record in the collection, which W1 does not give. The one refused spec that turns on them is C8, and its trouble is not the solver.

**If we leave them**
- Pro: the build is the four reads that C1 to C7 need.
- Con: a lookup by a key stays a value the solver may choose, apart from what it knows today. A spec in which two lookups of one key must agree is not proven. No spec under `examples/` or the survey folder is refused for that today.

**If we build them too**
- Pro: one pass over every read on V9's list.
- Con: a larger build for no refused spec.

**Decided:** yes, they wait, on 2026-12-04. Dave: "OQ288 recommendations look right to me."

## 5. What a message says once these reads are worked out

Every check asks the solver its own query and writes its own message from the answer, so the check, the rule, and the `never` are named as they are today (`wiki/Normative/checks.md` V9: an answer that is not a proof is an error "of the check that asked"). D1 changes the shared translation and nothing about which check asks.

What changes is the reason a message gives when the answer is "not proven". Today that reason is written by `notProven` in `compiler/src/main/kotlin/velle/translation/AnswerInWords.kt`, and for these reads it is "it does not work out the value of `count(lineItems)`" (`wiki/Normative/diagnostics.md`, the rows for V1, V18, and V26). After D1 that sentence is false for `exists`, `count`, `sum`, and `is held`, because the compiler works out part of each.

- **A spec the rule can truly break (C6, C7, C8)** moves from "may break it" to "breaks it", with the example's records in the spec's words, in the form V10 prints today for a field (`diagnostics.md`, the first V10 row). This needs the example's records for the collection to be made and run through the runtime's evaluation.
- **A query that reaches the step limit** keeps today's reason, "the question takes more work than the compiler allows itself".
- **An answer that rests on a record the query does not mention** has no wording today. It is the one case W1 cannot follow. The message has to name the read and the collection and say, in the author's words, that some other record of the collection could change the answer.

No wording is proposed here. The first work item below writes each reason as a refused spec, and the generated page is where Dave reads the wording. A reason with more than one sensible wording comes to him as D3.

## 6. The measure of solver steps

`compiler/src/test/kotlin/velle/solver/StepsOfEverySpecTest.kt` runs the validator over every spec under `examples/` and every file under `working-docs/examples/survey/` and prints, for each, how many queries its checks put to the solver, the steps of them all, the steps of the hardest, and how many reached the limit of 200,000 steps. A query at the limit is answered "could not tell".

**Before the build**, at the commit that added the test. Over all 127 specs: 1002 queries and 1,775,428 steps. The one example with a query at the limit is the pharmacy. That query looks for an example to settle a note of V41 (OQ283) and refuses nothing.

| Spec | Queries | Steps of them all | Steps of the hardest | At the limit |
|---|---|---|---|---|
| `batches.velle` | 6 | 1348 | 849 | 0 |
| `billing.velle` | 22 | 5356 | 1380 | 0 |
| `bookings.velle` | 17 | 4039 | 821 | 0 |
| `enrollment.velle` | 13 | 1737 | 504 | 0 |
| `gallery.velle` | 12 | 2278 | 551 | 0 |
| `loyalty.velle` | 21 | 10124 | 2714 | 0 |
| `membership.velle` | 72 | 50084 | 6839 | 0 |
| `moderation.velle` | 52 | 20560 | 1810 | 0 |
| `orders.velle` | 11 | 1414 | 456 | 0 |
| `partition_drift.velle` | 23 | 1790 | 222 | 0 |
| `payments.velle` | 68 | 34998 | 2126 | 0 |
| `peptides.velle` | 138 | 241465 | 41292 | 0 |
| `pharmacy.velle` | 181 | 615511 | 216635 | 1 |
| `platelayout.velle` | 2 | 1511 | 1507 | 0 |
| `shipping.velle` | 3 | 261 | 119 | 0 |
| `vendors.velle` | 9 | 2165 | 524 | 0 |

The survey files of section 2:

| Spec | Queries | Steps of them all | Steps of the hardest | At the limit |
|---|---|---|---|---|
| `03-assigned-field-refused.velle` | 2 | 3098 | 3034 | 0 |
| `03-assigned-field-workaround.velle` | 20 | 519984 | 243317 | 2 |
| `09-lookup-in-never-writer-refused.velle` | 3 | 2636 | 1857 | 0 |
| `66-teardown-never-exists-deleted-refused.velle` | 4 | 2903 | 2652 | 0 |
| `66-teardown-never-through-reference-refused.velle` | 4 | 3798 | 3547 | 0 |
| `74-count-and-empty-answers-refused.velle` | 3 | 1469 | 523 | 0 |

## 7. Work items

- [ ] Before any change to the translation, write one refused spec under `compiler/src/test/resources/diagnostics/` for each reason of section 5 that a message can give for `exists`, `count`, `sum`, and `is held`, with the message each is to print, and show Dave the difference in `wiki/Normative/diagnostics.md`.

- [x] Write a test that runs C6, C7, and C8 through the runtime and holds what the runtime does with the commit that breaks each prohibition. `compiler/src/test/kotlin/velle/RulesThatBreakAReadOverManyRecordsTest.kt`: the runtime refuses all three commits when the transaction closes.
- [x] Measure, on every spec under `examples/` and the survey folder, how many solver steps each query takes today, so that the same measure after the build shows what W1 costs. Section 6 holds the numbers.
- [ ] Build the changes listed under D1, for `exists`, `count`, `sum`, and `is held`, after the two items above.
