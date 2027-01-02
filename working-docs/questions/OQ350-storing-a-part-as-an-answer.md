# OQ350 — May an act do nothing except bring in the parts that are stored?

**Status:** opened 2027-01-02 from the build of OQ94 D2. Needs Dave's decision: D1 awaits him.

**In plain terms:** Velle insists that every act has an effect: a rule does something because of the act, or a `never` refuses the act. Otherwise a person could send something that disappears without a trace. This question asks whether keeping the records that came with the act is enough of an effect, or whether the author must also write a rule.

**See:** Reference §4, "Acts that are not stored" (every act gets a response) · Reference §6, "Parts that are stored when the act is not" · `checks.md` V18 (every act gets a response) · OQ94 (stored parts of an act that is not stored)

---

## 1. What runs today

The compiler refuses an act when no rule runs because of the act and no `never` refuses the act, even when the act's parts are stored. A test in `compiler/src/test/kotlin/velle/shapes/StoredPartsOfAnActTest.kt` pins the refusal. In `examples/orders/orders.velle` the rule `BookStockIn` runs when a `StockDelivery` arrives and writes a line in the goods-in book, so the compiler accepts that act.

## 2. What to decide

### D1. Whether an act needs a rule when its parts are stored

Does the compiler accept an act with no rule when every act that is let in stores at least one part?

```
shape Product as act {                            -- a stored record
    name: text
}

act StockDelivery {                               -- never stored. Refused today by V18, because no rule runs when a delivery arrives
    supplier: text
} with stockLots

shape StockLot {                                  -- a plain shape, so each lot is stored
    delivery: one StockDelivery                   -- filled in by Velle, and never stored
    product: one Product
    quantity: integer
}

never (StockDelivery where count(stockLots) == 0) -- a delivery with no lots is turned away, so every other one leaves a lot
```

The recommendation is yes, and only when the `never` on the last line, or one like it, proves that an act with no stored parts is turned away. A hypothetical author would say: "A delivery brings in lots of stock. The lots are all we keep."

**If we do it**
- Pro: the author does not have to invent a second record only to satisfy the compiler.
- Pro: the reason for the check still holds, because every act either is turned away or leaves a record.
- Con: a value that the act carries, such as `supplier` above, can be lost without a word from the compiler. Today the author writes a rule, and so has a moment to notice.
- Con: V18 must also prove that an act without stored parts is turned away.

**If we don't**
- Pro: one rule covers every act: a rule runs because of the act, or a `never` refuses the act.
- Con: an author whose act only brings in records must write a rule that stores something nobody asked for.

#### Proposed changes

- V18 accepts an act with no rule when the compiler proves that every act that is let in has at least one stored part.
- Reference §6 loses its sentence saying that storing a part is not enough, and `wiki/Normative/checks.md` V18 gains the new case.
- The test named in §1 changes to expect that the spec validates, and a second test expects the refusal when nothing turns away an act with no parts.
