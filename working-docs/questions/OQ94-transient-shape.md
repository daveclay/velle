# OQ94 — `transient shape`: a shape that is never stored, and a transient act whose parts are stored

**Status:** opened 2026-11-11 as the build of the unstored actor that OQ33 designed; the file was written 2026-12-12, when two more uses for `transient shape` came up in the OQ72 discussion, and rewritten the same day to the current form of an OQ file. Not built. Needs Dave's decision: D1 is decided, and D2 and D3 await him.

**In plain terms:** some records arrive from outside, are read once, and are never kept: a person's identity from a sign-in service, the items of a price request, an outside system's answer. Velle should let an author say so on the shape, so that a reader can tell a kept shape from one that is never kept. And a request that is not kept should be able to arrive with items that are kept.

**See:** OQ33 in the settled table of `working-docs/QUESTIONS.md` (the actor; designed `transient shape` for the unstored actor) · Reference §22, "The actor" (names the unstored actor as the remaining slice) · Reference §4, "Transient acts" and "Transient fields of a kept act" · Reference §6, "A request that is not kept, with its parts" · `wiki/Normative/checks.md` V17 (nothing stored may point at a transient shape) · `examples/orders/orders.velle` (`PriceRequest` and `RequestedItem`; `CatalogueUpdate`) · `compiler/src/main/kotlin/velle/Model.kt` (`markTransientParts`, `transients`, the inferred inverses) · `apis/spring/src/main/kotlin/velle/api/spring/ActorResolver.kt` (the resolver returns a reference to a stored record) · OQ72 (an external's answer as a transient shape; OQ72 waits on this OQ) · OQ43 in the settled table (a transient act may carry a closure, and its parts are transient with it)

---

## 1. What runs today

Checked against HEAD on 2026-12-12.

Velle has three transient things, and no `transient shape` declaration. Nothing in the compiler parses `transient` before `shape`.

- **A transient act**, such as `transient act PriceRequest` in `examples/orders/orders.velle`. The act is an input to the state and not a member of the state: the act exists only within its own commit's transaction (Reference §4, "Transient acts").
- **A transient field of a kept act**, a field marked `transient` that is in the act's input and never in the act's record (Reference §4, "Transient fields of a kept act").
- **A part of a transient act's closure.** The part is declared with a plain `shape`, and the part is transient because a transient act carries the part in its `with` closure. `RequestedItem` in `examples/orders/orders.velle` is one, and the parts of `CatalogueUpdate` in the same file are the other in the examples. `Model.markTransientParts` marks every part of a transient act's closure as transient, with no exception, and every V17 error applies to the part by name.

A part declares a back-reference to its act, such as `request: one PriceRequest`, so a part belongs to exactly one act's closure. The plain `shape` keyword therefore declares a stored part when the act is kept, such as the lines of `Order` in `examples/orders/orders.velle`, and a transient part when the act is transient. A reader learns which by following the back-reference to the act.

What the compiler does with a transient shape, wherever the shape came from:

- V17 refuses a stored field typed `one` or `many` of a transient shape, and refuses a rule that creates one with `from`.
- `StoreGen.kt` makes no table for a shape in `model.transients`, and leaves every `transient` field out of a row, whatever shape the field is on.
- `Codegen.kt` generates no reads for a shape in `model.transients`.
- `Model.kt` infers no inverse collection from a transient shape onto a shape outside the transient shape's closure, so a stored `Product` gains no `requestedItems`.

The actor: `ActorResolver.actor` in `apis/spring/src/main/kotlin/velle/api/spring/ActorResolver.kt` returns `Ref<*>?`, a reference to a stored record. An actor that is not stored cannot be returned.

## 2. The uses

### Use 1: the unstored actor

The use OQ33 designed, and the one OQ94 was opened to build. Reference §22, "The actor": "An actor built from an identity provider's claims rather than stored (`transient shape Staff`) is the remaining slice: designed (an unstored shape the resolver builds per call, correlated to stored records by a business key, V17 restated so nothing stored references it), built by nothing yet." D1 records the decision.

### Use 2: a transient act whose parts are stored

From the OQ72 discussion with Dave on 2026-12-12. A request is not worth keeping, but the items the request arrives with are. Today the author cannot say so. Every part of a transient act's closure is transient (§1), and a stored part could not hold `request: one PriceRequest`, because V17 refuses a stored field that points at a transient act. The workaround is a rule that copies each item into a stored shape, as `QuoteRequest` copies each `RequestedItem` into a `QuoteLine` in `examples/orders/orders.velle`. D2 and D3 hold the question.

### Use 3: the answer of an external

From OQ72, §7 of its file. An external's answer is read by the rule that asked and is usually never stored, as `transient shape LoanRiskResult` in OQ72's sketch. OQ72 §6 lists what OQ72 needs from this OQ. The decisions about the answer stay in OQ72.

Records of a transient shape would come from three places, all outside the system: the caller of an act, an external's answer, and the actor resolver.

### Use 4: a named state that exists only to be prohibited

From Dave, 2026-12-19, while working on the new validator that replaces the SMT solver with a tableau (a method that proves a condition by breaking the condition into cases and closing every case). An author names a state so that a prohibition of that state reads plainly:

```
act Member {                                   -- a stored act
    name: text
    referredBy: one Member?                    -- the member who referred this one, when there is one
}

shape SelfReferral = Member where referredBy is some and referredBy == this   -- a refinement: members who referred themselves
never SelfReferral                             -- no member may ever be in SelfReferral
```

`SelfReferral` is never meant to hold a record. The refinement exists only so that the `never` reads as one word. Yet the declaration looks like any other refinement that holds records, and Velle treats the declaration as one in some cases (Dave, 2026-12-19).

One such case is the generated code. `Codegen.kt` line 53 writes read accessors for every refinement in `model.refinements`, with no exception for a refinement that only a `never` names. For the spec above, the generated `Ex.kt` offers a `selfReferrals()` list, a `selfReferrals` query, a `selfReferral(ref)` lookup, a `SelfReferral` data class, and an `isSelfReferral` flag on every `Member`. Every one of them is empty or false whenever the prohibition holds, so each one is a read that can never return anything.

The same prohibition can already be written without a name, as `never (Member where referredBy is some and referredBy == this)`. That spelling generates no reads. The author loses the one-word name, which is what makes the prohibition easy to read.

This use differs from Uses 1 to 3. A refinement is never stored even today, because the refinement's records are `Member` records. The question for Use 4 is not where records are kept. The question is how an author says that a named state exists only to be prohibited, so that neither a reader nor Velle takes the name for something that holds records. `transient` may be the wrong word for that (§5).

## 3. Whether an author can tell a transient shape from a stored one

Dave, 2026-12-12: the concern is not the runtime, since Velle already has transient shapes in all but name. The concern is whether an author reading a spec can tell whether a given shape is transient or stored.

Today the reader cannot always tell from the declaration. `RequestedItem` and `QuoteLine` in `examples/orders/orders.velle` are both plain shapes, and one is never stored while the other is.

If D2 and D3 are decided yes, the plain spelling means stored everywhere, and `transient` before a declaration means never stored: `transient act`, `transient shape`, and a `transient` field of a kept act. The one transient thing without the keyword is the closure back-reference of D2, whose type names a transient act on the same line. A refinement over a transient shape, such as `HighRisk = LoanRiskResult where risk == "high"`, names the transient base on the same line.

The cost Dave raised, 2026-12-12: today an author writes `shape RequestedItem` and the part is transient, because the part could never be stored, and requiring `transient shape RequestedItem` would be a burden when the compiler could infer the answer. D2 changes that premise. Once a transient act may have stored parts, a part of a transient act can be either, and the keyword is what says which. That is D3.

## 4. Decisions

### D1. Whether Velle has `transient shape`, for an actor built from an identity provider's claims · Decided 2026-10-15

Does Velle have a shape that is never stored, which the actor resolver builds per call from an identity provider's claims, correlated to stored records by a business key?

Recorded here from OQ33; the decision text and its reasoning are in OQ33's row of the settled table and in Reference §22, "The actor".

#### Proposed changes

- `wiki/Normative/grammar.md` and the parser accept `transient` before `shape`.
- `wiki/Normative/checks.md` V17 is restated so that nothing stored references a transient shape, while `actor` reads a transient actor.
- Codegen generates a class for a transient actor that the resolver fills from claims, and `ActorResolver` may return one.
- A durable act that cannot store its actor copies the key at arrival: `staffId: text = actor.externalId`.
- A new example spec whose tests resolve a caller from claims.

**Decided:** yes, with Dave, 2026-10-15 (OQ33). Built by nothing yet.

### D2. Whether a transient act may carry parts that are stored

May a `transient act` carry, in its `with` closure, a part declared with a plain `shape`, which is stored when the act arrives while the act is not?

Recommendation: yes. The use is legitimate (Use 2), the spelling adds no word, and V17 keeps refusing every stored reference to a transient act except the one the closure needs.

The spelling, from the discussion on 2026-12-12:

```
shape Customer {                               -- a stored shape
    name: text
}

shape Product {                                -- a stored shape
    unitPrice: integer
}

transient act PriceRequest {                   -- not kept: exists only within its own commit's transaction
    customer: one Customer
} with requestedItems                          -- the closure: the items arrive inline with the request

shape RequestedItem {                          -- a plain shape, so stored: each item is kept
    request: one PriceRequest                  -- the closure back-reference: inferred transient, holds during the commit, never stored
    product: one Product
    quantity: integer
}
```

The back-reference needs no keyword. A field that points at a transient act, and that the act names as a closure edge, can only be transient. Dave, 2026-12-12: `transient request: one PriceRequest` would be redundant, since `one PriceRequest` already points at a transient act.

What stays refused: a stored field typed with a transient act that is not a closure back-reference. After the commit such a field would be empty on every record, although `one` declares the field required. Dave, 2026-12-12: that refusal stays.

```
shape Quote {                                  -- a stored shape, created by the rule below
    customer: one Customer
    request: one PriceRequest                  -- refused by V17: not a closure back-reference, and empty after every commit
    quotedOn: timestamp on create
}

rule QuoteRequest when PriceRequest {          -- fires inside the request's commit
    Quote from { customer: customer, request: this }
}
```

**If we do it**
- Pro: an author says "the request is not kept, the items are" directly, instead of a rule that copies each item into a second stored shape.
- Pro: the reference from a stored record to a transient act stays refused everywhere but the closure back-reference, so no stored record can be left pointing at nothing.
- Con: a stored record enters the store without the act that brought the record, and without a rule creating the record. Today a stored part enters only with a kept act.
- Con: the inferred transient back-reference is a field whose storage is decided by the field's type, not by a keyword on the field. Leans on the design principle that a wrong state cannot be represented: the field cannot be stored, so no keyword is needed to say so.

**If we don't**
- Pro: the parts of a transient act stay transient, and the plain `shape` on a part keeps its meaning.
- Con: an author who wants the items kept writes a second shape and a copying rule, as `QuoteLine` and `QuoteRequest` do today.

#### Proposed changes

- `wiki/Normative/checks.md` V17 accepts the closure back-reference of a stored part, and the compiler treats the field as transient: present within the commit, never stored.
- `Model.markTransientParts` marks a part of a transient act's closure transient only when the part is declared `transient shape` (D3).
- Reference §4, "Transient acts", and Reference §6, "A request that is not kept, with its parts", say that a part declared with a plain `shape` is stored when the act arrives.
- A new example: a transient act with stored parts.

### D3. Whether a plain `shape` in a transient act's closure becomes stored

This is a change of meaning, and follows from D2. Today a plain `shape` in a transient act's closure is transient. If D2 is decided yes, does a plain `shape` there mean stored, so that a part of a transient act is transient only when the part is declared `transient shape`?

Recommendation: yes, if D2 is yes. Without the change, a transient act could not say which of its parts are kept, and the plain `shape` would mean "stored" in one place and "transient" in another.

What runs today and changes: every transient part in the examples, `RequestedItem` and the parts of `CatalogueUpdate` in `examples/orders/orders.velle`, is spelled with a plain `shape`. Under D3 each would be stored unless respelled `transient shape`. The compiler gives no error for the old spelling, because a stored part with a closure back-reference is valid under D2, so a spec written before the change would silently start storing its parts.

**If we do it**
- Pro: one rule for the reader. `transient` before a declaration means never stored, and a declaration without the word is stored (§3).
- Con: an author writes `transient shape` on a part that today needs no keyword (Dave's cost in §3).
- Con: an existing spec changes meaning without a compiler error. The examples in this repository are respelled in the same build; a spec outside the repository is not.

**If we don't**
- Pro: no existing spec changes meaning.
- Con: D2 cannot be built, since the plain spelling on a part of a transient act already means transient.

#### Proposed changes

- `examples/orders/orders.velle` respells `RequestedItem` and the parts of `CatalogueUpdate` as `transient shape`.
- Reference §6 and `wiki/Normative/checks.md` V17 say that a part of a transient act's closure is transient only when declared `transient shape`.

## 5. Still to settle

These came up while checking `transient shape` across Velle for OQ72, and are not yet decisions.

- **A part without a back-reference.** Today a part reaches its act's closure through a back-reference and the back-reference's inferred inverse. A transient shape does not need one: OQ72's `ratings: many LoanRiskResult` holds the entries without `LoanRiskResult` naming the answer. If an act could do the same, a transient act could carry `items: many LineInput`, with `LineInput` a transient shape and no `request:` field. That is a second way to give an act its parts, beside `with`.
- **A transient shape inside a kept act.** A kept act could carry a `transient` field typed with a transient shape, read at the commit and never stored. Today a transient field holds a plain value only.
- **Rules over a transient shape.** A rule fires `when` a transient act, because the act is a commit. An external's answer is not a commit, so `rule ... when LoanRiskResult` has no moment to fire at and would be refused. A refinement over a transient shape, used as a filter inside the rule that holds the records, raises no new question.
- **A `never` over a transient shape.** A `never` over a transient act is a refusal: the request is refused at the door. A `never` over an external's answer would refuse the outside system's answer, and the transaction would roll back (OQ72 D2). That is a new kind of prohibition beside a refusal and a constraint, or a refusal whose caller is the outside system. Neither is in the design principles yet.
- **A named state that only a `never` uses (Use 4).** One option is to have the compiler infer the answer: a refinement that only a `never` names, and that the `never` prohibits whole, holds no records while the system runs, so the compiler generates no reads for the refinement. Another option is a word on the declaration that says so. A third option is to tell authors to write the condition inside the `never`. Which of the three to choose, and which other parts of Velle (the validator, the diagrams, `velle describe`) take such a name for something that holds records, are not yet decisions.
- **The inputs of an external.** The input block of OQ72's `external LoanRisk { member: one Member, loans: many Loan }` is a transient shape in all but name, and could be a named one.

## 6. Work items

- [ ] Accept `transient` before `shape` in `wiki/Normative/grammar.md` and the parser (D1).
- [ ] Restate V17 so that nothing stored references a transient shape while `actor` reads a transient actor (D1), and, if D2 is decided yes, except the closure back-reference of a stored part.
- [ ] Generate a class for a transient actor that the resolver fills from claims, and let `ActorResolver` return one (D1).
- [ ] Copy the key at arrival for a durable act that cannot store its actor, `staffId: text = actor.externalId` (D1).
- [ ] Write an example spec whose tests resolve a caller from claims (D1).
- [ ] If D2 and D3 are decided yes: mark a part of a transient act's closure transient only when declared `transient shape`, infer the closure back-reference of a stored part transient, respell the transient parts in `examples/orders/orders.velle`, and add an example of a transient act with stored parts.
- [ ] When this OQ's build is merged, revisit OQ72: OQ72 §6 lists what OQ72 needs from `transient shape` for an external's answer, and OQ72 waits on this OQ.
