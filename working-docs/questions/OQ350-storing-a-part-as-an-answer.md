# OQ350 — May an act do nothing except bring in the parts that are stored?

**Status:** opened 2027-01-02 from the build of OQ94 D2. Needs no decision: D1 is decided, and the build is under way.

**In plain terms:** the compiler reports an error unless every act has an effect at runtime: a rule runs because of the act, or a `never` rejects the act. Otherwise a person could send something that disappears without a trace. This question asks whether keeping the records that came with the act is enough of an effect, or whether the author must also write a rule.

**See:** Reference §4, "Acts that are not stored" (every act gets a response) · Reference §6, "Parts that are stored when the act is not" · `checks.md` V18 (every act gets a response) · OQ94 (stored parts of an act that is not stored)

---

## 1. What runs today

The compiler reports an error when an act could arrive at runtime with no rule to run because of the act and no `never` to reject the act. The compiler reports the error even when the act's parts are stored. A test in `compiler/src/test/kotlin/velle/shapes/StoredPartsOfAnActTest.kt` pins the error. In `examples/orders/orders.velle` the rule `BookStockIn` runs when a `StockDelivery` arrives and writes a line in the goods-in book, so that spec compiles.

## 2. What to decide

### D1. Whether an act needs a rule when its parts are stored · Decided 2027-01-02

Should a spec compile when an act has no rule, if every act that is accepted at runtime stores at least one part?

```
shape Product as act {                            -- a stored record
    name: text
}

act StockDelivery {                               -- never stored. The compiler reports V18 (every act gets a response) here today, because no rule runs when a delivery arrives
    supplier: text
} with stockLots

shape StockLot {                                  -- a plain shape, so each lot is stored
    delivery: one StockDelivery                   -- filled in by Velle, and never stored
    product: one Product
    quantity: integer
}

never (StockDelivery where count(stockLots) == 0) -- at runtime, a delivery with no lots is rejected, so every accepted delivery leaves a lot
```

The recommendation is yes, and only when the compiler can prove, from the `never` on the last line or one like it, that an act with no stored parts is rejected at runtime. A hypothetical author would say: "A delivery brings in lots of stock. The lots are all we keep."

**If we do it**
- Pro: the author does not have to invent a second record only to satisfy the compiler.
- Pro: the reason for the check still holds, because at runtime every act either is rejected or leaves a record.
- Con: a value that the act carries, such as `supplier` above, can be lost without a word from the compiler. Today the author writes a rule, and so has a moment to notice.
- Con: the compiler must also prove that an act without stored parts is rejected at runtime.

**If we don't**
- Pro: one rule covers every act: a rule runs because of the act, or a `never` rejects the act at runtime.
- Con: an author whose act only brings in records must write a rule that stores something nobody asked for.

#### Proposed changes

- The compiler no longer reports V18 (every act gets a response) for an act with no rule, when the compiler proves that every act accepted at runtime has at least one stored part.
- Reference §6 loses its sentence saying that storing a part is not enough, and `wiki/Normative/checks.md` V18 gains the new case.
- The test named in §1 changes to expect that the spec compiles, and a second test expects the compiler error when no `never` rejects an act with no parts.

**Decided:** yes, 2027-01-02. An act that brings in shapes that are stored needs no other effect, because storing them is the whole effect, just like `shape Foo as act`. An act that could be accepted at runtime with no stored parts still has no effect, so the compiler still reports the error for that act.

## 3. Work items

- [x] Change V18 (every act gets a response) in `compiler/src/main/kotlin/velle/validation/TransientActChecks.kt`, with the tests written first.
- [x] Update Reference §4 and §6, `checks.md` V18, and the design skill.
- [x] Show an act with stored parts and no rule in `examples/orders/orders.velle`.
