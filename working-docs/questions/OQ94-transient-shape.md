# OQ94 — May an act that is not stored arrive with parts that are, and may an actor be a shape that is never stored?

**Status:** opened 2026-11-11 as the build of the unstored actor that OQ33 designed. Brought up to date on 2027-01-02, after OQ60 built `transient shape` for the parts of an act. Needs no decision: D1 and D2 are decided, and OQ60 answered D3. D2 is built (`compiler/src/test/kotlin/velle/shapes/StoredPartsOfAnActTest.kt`, and `StockDelivery` in `examples/orders/orders.velle`), and D1 is not.

**In plain terms:** an act such as a price request arrives, is handled, and is gone. Velle lets the act arrive with items that are also gone afterwards. This OQ asks whether the act may arrive with items that Velle keeps. The OQ also holds the build of an actor who comes from a sign-in service and is never stored.

**See:** Reference §6, "An act that is not stored, with its parts" · Reference §4, "Acts that are not stored" · Reference §22, "The actor" · `wiki/Normative/checks.md` V17 (an act that is not stored is isolated) and V22 (what may arrive with an act) · `examples/orders/orders.velle` (`PriceRequest` and `RequestedItem`) · `apis/spring/src/main/kotlin/velle/api/spring/ActorResolver.kt` · OQ60 in the settled table of `working-docs/QUESTIONS.md` (the three spellings) · OQ72 (an outside system's answer, which may also be a `transient shape`)

---

## 1. What runs today

Checked on 2027-01-02. OQ60 gave Velle three spellings:

- **`act PriceRequest`** is never stored. The act exists only while the act is being handled.
- **`shape Order as act`** is a stored record that somebody outside the system creates.
- **`transient shape RequestedItem`** arrives with an act and is never stored.

The compiler holds the parts of an act to this:

- A plain `shape` that arrives with an act that is not stored is refused by V22 (what may arrive with an act). The message says: "'Item' arrives with the act 'PriceRequest', which is never stored, and so is not stored either. Declare it 'transient shape Item'".
- A `transient shape` that no act carries is refused by V17 (an act that is not stored is isolated).
- No stored shape may point at an act that is not stored, or at a `transient shape`.

The actor: `ActorResolver.actor` in `apis/spring/src/main/kotlin/velle/api/spring/ActorResolver.kt` returns a reference to a stored record, so an actor who is not stored cannot be returned.

## 2. The uses

### Use 1: the unstored actor

The use OQ33 designed, and the one OQ94 was opened to build. Reference §22, "The actor": "An actor built from an identity provider's claims rather than stored (`transient shape Staff`) is the remaining slice: designed (an unstored shape the resolver builds per call, correlated to stored records by a business key, V17 restated so nothing stored references it), built by nothing yet." D1 records the decision.

### Use 2: an act that is not stored, with parts that are

From the OQ72 discussion with Dave on 2026-12-12. An act is not worth keeping, but the items that the act arrives with are. Today the author cannot say so. The workaround is a rule that copies each item into a stored shape, as `QuoteRequest` copies each `RequestedItem` into a `QuoteLine` in `examples/orders/orders.velle`. D2 holds the question.

### Use 3: the answer of an external

From OQ72, §7 of its file. An external's answer is read by the rule that asked and is usually never stored, as `transient shape LoanRiskResult` in OQ72's sketch. OQ72 §6 lists what OQ72 needs from this OQ. The decisions about the answer stay in OQ72.

Records of a transient shape would come from three places, all outside the system: the caller of an act, an external's answer, and the actor resolver.

### Use 4: a named state that exists only to be prohibited

From Dave, 2026-12-19, while working on Velle's own prover. An author names a state so that a prohibition of that state reads plainly:

```
shape Member as act {                          -- a stored record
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

## 3. Whether an author can tell what is stored

Dave, 2026-12-12: the concern is whether an author reading a spec can tell whether a given shape is stored. OQ60 settled that. The word in front of a declaration says so: `act` and `transient shape` are never stored, and `shape` always is.

## 4. Decisions

### D1. Whether Velle has `transient shape`, for an actor built from an identity provider's claims · Decided 2026-10-15

Does Velle have a shape that is never stored, which the actor resolver builds per call from an identity provider's claims, correlated to stored records by a business key?

Recorded here from OQ33; the decision text and its reasoning are in OQ33's row of the settled table and in Reference §22, "The actor".

#### Proposed changes

- `wiki/Normative/grammar.md` and the parser accept `transient` before `shape`. Built by OQ60.
- `wiki/Normative/checks.md` V17 is restated so that nothing stored references a transient shape, while `actor` reads a transient actor.
- Codegen generates a class for a transient actor that the resolver fills from claims, and `ActorResolver` may return one.
- A durable act that cannot store its actor copies the key at arrival: `staffId: text = actor.externalId`.
- A new example spec whose tests resolve a caller from claims.

**Decided:** yes, with Dave, 2026-10-15 (OQ33). Built by nothing yet.

### D2. Whether an act that is not stored may arrive with parts that are · Decided 2027-01-02

May an `act` name a plain `shape` in its `with`, so that the part is stored when the act arrives and the act is not?

```
shape Customer as act {                        -- a stored record
    name: text
}

shape Product as act {                         -- a stored record
    unitPrice: integer
}

act PriceRequest {                             -- never stored
    customer: one Customer
} with requestedItems                          -- the items arrive with the act

shape RequestedItem {                          -- a plain shape, so each item would be stored. Refused today by V22
    request: one PriceRequest                  -- readable while the act is being handled, and never stored
    product: one Product
    quantity: integer
}
```

The field `request` needs no extra word, because a field that points at an act that is not stored can never be stored (Dave, 2026-12-12).

Any other stored field that points at such an act stays refused (Dave, 2026-12-12). After the act is handled, the field would be empty on every record, although `one` says the field is required:

```
shape Quote {                                  -- a stored shape, created by a rule
    customer: one Customer
    request: one PriceRequest                  -- refused by V17, and would stay refused
}
```

The recommendation is yes. The use is a real one, no new word is needed, and since OQ60 the plain `shape` already says "stored" everywhere else.

**If we do it**
- Pro: an author says directly that the items are kept and the act is not, with no second shape and no copying rule.
- Pro: no spec that compiles today changes meaning, because this spelling is refused today.
- Con: a stored record would enter the system with no rule creating the record and no stored act behind the record. Nothing would show where the record came from.
- Con: an author who forgets `transient` would store the items without a word from the compiler, where today the compiler asks.
- Con: a stored record would have a declared field, `request`, that is empty on every later read. The compiler would have to refuse every read of `request` outside the handling of the act.

**If we don't**
- Pro: what an act leaves behind is always something a rule recorded, which is one of Velle's design principles.
- Con: an author who wants the items kept writes a second shape and a copying rule, as `QuoteLine` and `QuoteRequest` do in `examples/orders/orders.velle`.

#### Proposed changes

- `wiki/Normative/checks.md` V22 accepts a plain `shape` as a part of an act that is not stored, and V17 accepts the part's own field that points back at the act.
- The compiler refuses a read of that field anywhere but while the act is being handled.
- Reference §4 and §6 say that such a part is stored when the act arrives.
- An example gains an act that is not stored with parts that are.

**Decided:** Yes (Dave, 2027-01-02). A plain `shape` that arrives with an act that is not stored is stored.

### D3. Whether a plain `shape` that arrives with an act is stored · Decided 2027-01-01

Does a plain `shape` always mean stored, so that a part that is not stored must be declared `transient shape`?

**Decided:** yes, answered by OQ60. A part of an act that is not stored is declared `transient shape`, and the compiler refuses a plain `shape` there. D2 asks whether to lift that refusal.

## 5. Still to settle

These came up while checking `transient shape` across Velle for OQ72, and are not yet decisions.

- **A part without a back-reference.** Today a part reaches its act's closure through a back-reference and the back-reference's inferred inverse. A transient shape does not need one: OQ72's `ratings: many LoanRiskResult` holds the entries without `LoanRiskResult` naming the answer. If an act could do the same, a transient act could carry `items: many LineInput`, with `LineInput` a transient shape and no field that points back at the act. That is a second way to give an act its parts, beside `with`.
- **A transient shape inside a stored record.** A `shape Order as act` may carry a `transient` field, which is read when the record is created and never stored. Today such a field holds a plain value only, and could hold a `transient shape`.
- **Rules over an outside system's answer.** A rule may be written over a `transient shape` that arrives with an act, because the act gives the rule its moment. An outside system's answer arrives in the middle of a rule, so a rule over the answer has no moment to fire at, and would be refused.
- **A `never` over an outside system's answer.** A `never` over an act turns the act away when the act arrives. A `never` over an outside system's answer would refuse the answer, and everything the transaction did would be undone (OQ72 D2). The design principles name two kinds of constraint, and this is neither.
- **A named state that only a `never` uses (Use 4).** One option is to have the compiler infer the answer: a refinement that only a `never` names, and that the `never` prohibits whole, holds no records while the system runs, so the compiler generates no reads for the refinement. Another option is a word on the declaration that says so. A third option is to tell authors to write the condition inside the `never`. Which of the three to choose, and which other parts of Velle (the validator, the diagrams, `velle describe`) take such a name for something that holds records, are not yet decisions.
- **The inputs of an external.** The input block of OQ72's `external LoanRisk { member: one Member, loans: many Loan }` is a transient shape in all but name, and could be a named one.

## 6. Work items

- [ ] Let a `transient shape` be an actor: V17 accepts one that an act names after `by`, while nothing stored may point at the actor (D1).
- [ ] Generate a class for an actor who is not stored, which the resolver fills from the sign-in service, and let `ActorResolver` return one (D1).
- [ ] Copy the actor's key when a stored record is created, `staffId: text = actor.externalId` (D1).
- [ ] Write an example spec whose tests find the caller from a sign-in service (D1).
- [x] Accept a plain `shape` as a part of an act that is not stored, and add an example (D2).
- [ ] When this OQ's build is merged, revisit OQ72 §6, which lists what OQ72 needs from `transient shape`.
