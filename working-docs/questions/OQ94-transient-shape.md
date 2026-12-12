# OQ94 — `transient shape`: a shape that is never stored, and a transient act whose parts are stored

**Status:** opened 2026-11-11 as the build of the unstored actor that OQ33 designed; a file written 2026-12-12, when two more uses for `transient shape` came up in the OQ72 discussion. Not built. Needs Dave's decision: the questions in §5 are not yet put as decisions.

**In plain terms:** some records arrive from outside, are read once, and are never kept: a person's identity from a sign-in service, the items of a price request, an outside system's answer. Velle should let an author say so on the shape, so that a reader can tell a kept shape from one that is never kept. And a request that is not kept should be able to arrive with items that are.

**See:** OQ33 in the settled table of `working-docs/QUESTIONS.md` (the actor, which designed `transient shape` for the unstored actor) · Reference §22, "The actor" (names the unstored actor as the remaining slice) · Reference §4, "Transient acts" and "Transient fields of a kept act" · Reference §6, "A request that is not kept, with its parts" · `wiki/Normative/checks.md` V17 (nothing stored may point at a transient shape) and V22 (closure edges) · `examples/orders/orders.velle` (`PriceRequest` and `RequestedItem`, `CatalogueUpdate`) · `compiler/src/main/kotlin/velle/Model.kt` (`markTransientParts`, `transients`) · OQ72 (an external's answer as a transient shape) · OQ43 in the settled table (a transient act may carry a closure, and its parts are transient with it)

---

## 1. What is transient today

Velle has three transient things, and no `transient shape` declaration.

- **A transient act**, such as `transient act PriceRequest` in `examples/orders/orders.velle`. The act is an input to the state and not a member of the state: the act exists only within its own commit's transaction (Reference §4, "Transient acts").
- **A transient field of a kept act**, a field marked `transient` that is in the act's input and never in the act's record (Reference §4, "Transient fields of a kept act").
- **A part of a transient act's closure.** The part is declared with a plain `shape`, and the part is transient because a transient act carries the part in its `with` closure. `RequestedItem` in `examples/orders/orders.velle` is one, and the parts of `CatalogueUpdate` in the same file are the other in the examples. `Model.markTransientParts` in `compiler/src/main/kotlin/velle/Model.kt` marks every part of a transient act's closure as transient, with no exception, and every V17 error applies to the part by name.

A part declares a back-reference to its act, such as `request: one PriceRequest`, so a part belongs to exactly one act's closure. The plain `shape` keyword therefore declares a stored part when the act is kept, such as the lines of `Order` in `examples/orders/orders.velle`, and a transient part when the act is transient. A reader learns which by following the back-reference to the act.

## 2. Use 1: the unstored actor

This is the use OQ33 designed and OQ94 was opened to build. Reference §22, "The actor": "An actor built from an identity provider's claims rather than stored (`transient shape Staff`) is the remaining slice: designed (an unstored shape the resolver builds per call, correlated to stored records by a business key, V17 restated so nothing stored references it), built by nothing yet."

The build, as the line in `QUESTIONS.md` gave it before this file:

- `transient` in a second position, before `shape`.
- V17 restated so that nothing stored references a transient shape while `actor` reads one.
- A generated class that the resolver fills from the identity provider's claims.
- For a durable act that cannot store its actor, the key copied at arrival: `staffId: text = actor.externalId`.
- An example spec of its own, whose tests resolve a caller from claims.
- Then the starter's actor resolver may return a transient actor. Today the resolver returns a reference to a stored record only.

## 3. Use 2: a transient act whose parts are stored

From the OQ72 discussion with Dave on 2026-12-12. A request is not worth keeping, but the items it arrives with are. Today the author cannot say so: every part of a transient act's closure is transient (§1), and a stored part could not hold `request: one PriceRequest`, because V17 refuses a stored field that points at a transient act. The author's workaround is a rule that copies each item into a stored shape, as `QuoteRequest` copies each `RequestedItem` into a `QuoteLine` in `examples/orders/orders.velle`.

The spelling Dave and the session arrived at:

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

The request is not kept, and the items are. Nothing in the spelling is redundant. The plain `shape` says the item is stored. The back-reference needs no keyword: a field that points at a transient act, and that the act names as a closure edge, can only be transient. Dave, 2026-12-12: `transient request: one PriceRequest` would be redundant, since `one PriceRequest` already points at a transient act.

What changes in the compiler:

- **`Model.markTransientParts` marks a part transient only when the part is declared `transient shape`.** A plain `shape` in a transient act's closure is stored. This makes `transient shape` the one way a part of a closure becomes transient.
- **V17 accepts the closure back-reference of a stored part** and treats the field as transient: the field holds the act within the commit and is never stored. `StoreGen.kt` already leaves every transient field out of a row, whatever shape the field is on.
- **The inferred inverse holds inside the commit.** The act's `requestedItems` is the inverse of the back-reference. `Model.kt` skips an inverse from a transient shape onto a shape outside its closure, and would recognize a stored part that points at its act through the inferred transient field.
- **The stored parts enter the store when the act arrives,** as the parts of a kept act do today, without the act.

What stays refused. A stored field typed with a transient act that is not a closure back-reference is still refused by V17. For example:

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

After the commit every stored `Quote` would have an empty `request`, although `one` declares the field required. Dave, 2026-12-12: that refusal stays.

## 4. Use 3: the answer of an external

From OQ72 (§7 of its file). An external's answer is read by the rule that asked and is usually never stored: `transient shape LoanRiskResult` in OQ72's sketch. Records of a transient shape would then come from two places, both outside the system: the caller of an act, and an external's answer. The unstored actor is a third, the resolver.

## 5. Whether an author can tell a transient shape from a stored one

Dave, 2026-12-12: the concern is not the runtime, since Velle already has transient shapes in all but name. The concern is whether an author reading a spec can tell whether a given shape is transient or stored.

Today the reader cannot always tell from the declaration. `RequestedItem` and `QuoteLine` in `examples/orders/orders.velle` are both plain shapes; one is never stored and the other is.

With Use 2, the plain spelling means stored everywhere, and `transient` before a declaration means never stored: `transient act`, `transient shape`, and a `transient` field of a kept act. The one transient thing without the keyword is the closure back-reference of §3, whose type names a transient act on the same line. A refinement over a transient shape, such as `HighRisk = LoanRiskResult where risk == "high"`, names the transient base on the same line.

The cost Dave raised, 2026-12-12: today an author writes `shape RequestedItem` and the part is transient, because the part could never be stored. Requiring `transient shape RequestedItem` is a burden when the compiler could infer the answer. Use 2 changes that premise: once a transient act may have stored parts, a part of a transient act can be either, and the keyword is what says which. Every transient part in the examples today (`RequestedItem`, the parts of `CatalogueUpdate`) would gain the word.

## 6. Points `transient shape` raises elsewhere in Velle

Moved from OQ72 on 2026-12-12.

- **A part without a back-reference.** Today a part reaches its act's closure through a back-reference and its inferred inverse. A transient shape does not need one: OQ72's `ratings: many LoanRiskResult` holds the entries without `LoanRiskResult` naming the answer. If an act could do the same, a transient act could carry `items: many LineInput`, with `LineInput` a transient shape and no `request:` field. That is a second way to give an act its parts, beside `with`.
- **A transient shape inside a kept act.** A kept act could carry a `transient` field typed with a transient shape, read at the commit and never stored. Today a transient field holds a plain value only.
- **Rules over a transient shape.** A rule fires `when` a transient act, because the act is a commit. An external's answer is not a commit, so `rule ... when LoanRiskResult` has no moment to fire at and would be refused. A refinement over a transient shape, used as a filter inside the rule that holds the records, raises no new question.
- **A `never` over a transient shape.** A `never` over a transient act is a refusal: the request is refused at the door. A `never` over an external's answer would refuse the outside system's answer, and the transaction would roll back (OQ72 D2). That is a new kind of prohibition beside a refusal and a constraint, or a refusal whose caller is the outside system. Neither is in the design principles yet.
- **The inputs of an external.** The input block of OQ72's `external LoanRisk { member: one Member, loans: many Loan }` is a transient shape in all but name, and could be a named one.

## 7. Work items

- [ ] Add `transient` before `shape` in the grammar (`wiki/Normative/grammar.md`) and the parser.
- [ ] Restate V17 so that nothing stored references a transient shape, except the closure back-reference of §3, while `actor` reads a transient actor.
- [ ] Generate a class for a transient actor that the resolver fills from claims, and let the starter's actor resolver return one.
- [ ] Copy the key at arrival for a durable act that cannot store its actor (`staffId: text = actor.externalId`).
- [ ] Write an example spec whose tests resolve a caller from claims.
- [ ] Once Use 2 is decided: mark a part of a transient act's closure transient only when the part is declared `transient shape` (`Model.markTransientParts`), and infer the closure back-reference of a stored part transient.
- [ ] Once Use 2 is decided: respell the transient parts in `examples/orders/orders.velle` as `transient shape`, and add an example of a transient act with stored parts.
