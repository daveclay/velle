# OQ345 — What happens when the parts of one act ask for different things of one record?

**Status:** opened 2026-12-31 from a chat investigation of a bulk change to an order. Needs no further decision: D1 and D2 are decided. Not built.

**In plain terms:** one act can carry a list of changes to an order's items. If the list names one item twice, or asks to change an item and to remove the same item, the system today keeps one change without a word or fails with an internal error. The system should refuse such an act and say why.

**See:** Reference §6, "Inline part creation" and "An act that is not kept, with its parts" (parts are the values an act arrives with) · `wiki/Normative/checks.md` V1 (two changes meet at one commit), V23 (what a delete may name), V8 (a field computed from its own value), and V15 (rules of one commit whose order matters) · OQ343 (whether V1 asks the prover about rules over different shapes) · OQ275 (rules whose result depends on the order they fire in) · OQ336 and OQ333 in the settled table of `working-docs/QUESTIONS.md` (when V23 refuses, and when V1 gives a notice)

---

## 1. What runs today

Checked against commit 2001e37f on 2026-12-31. Each spec below is in `working-docs/examples/survey/` and validates with no message. The runtime results are pinned by `compiler/src/test/kotlin/velle/rules/PartsNamingOneRecordProbeTest.kt`, which is on the branch `oq345` until the build is merged.

| Spec | One act | What the runtime does |
|---|---|---|
| `80-act-parts-change-and-remove-accepted.velle` | points at an item to remove, and carries a change of the same item | fails with an internal error; nothing is stored |
| `80-act-parts-two-kinds-write-accepted.velle` | carries a change and a cancellation of one item, and two rules write `quantity` | keeps one of the two values |
| `80-act-parts-change-twice-accepted.velle` | carries two changes of one item | keeps the last change |
| `80-act-parts-remove-twice-accepted.velle` | carries two removals of one item | fails with an internal error; nothing is stored |
| `80-act-parts-add-twice-accepted.velle` | carries two changes of one item, and the rule adds to `quantity` | counts both additions, in either order, which is right |
| `80-act-parts-order-dependent-accepted.velle` | carries two changes of one item, and the rule doubles `quantity` and then adds | gives a result that depends on the order of the parts |
| `80-act-parts-bulk-change-workaround.velle` | any of the conflicts between a change and a removal, or between two changes | refuses the act, because the author wrote a `never` for each conflict |

There are two causes for the conflicts that nobody is told about.

- **The first two specs have two rules.** V1 and V23 ask whether two rules can fire at one commit. `canGainSubject` in `compiler/src/main/kotlin/velle/validation/CoFiring.kt` answers for a transient act as if the commit held only the act, and never the act's parts. The compiler therefore takes a rule on the act and a rule on a part, or rules on two kinds of part, never to meet.
- **The specs `80-act-parts-change-twice-accepted.velle` and `80-act-parts-remove-twice-accepted.velle` have one rule, which fires once for each part.** `compiler/src/main/kotlin/velle/validation/ClosureSelfPairCheck.kt` compares such a rule with itself only when the rule writes to the record the part arrived with. A write to another record that the part points at is not looked at, and neither is a delete.

The compiler accepts `80-act-parts-order-dependent-accepted.velle` for a third reason. V8 checks that the order of the steps makes no difference only for a rule on a schedule (`checkFoldOrder` in `compiler/src/main/kotlin/velle/validation/FoldCheck.kt`).

## 2. What the checks say about two rules

V23 is stated to refuse two rules that one commit can set off, when one deletes and the other writes or deletes records of one shape, unless the prover proves that the rules never name one record. V1 is stated to refuse two rules over different shapes that one commit changes together and that write one field. An act and its parts arrive in one commit, so both statements cover the first two specs of §1, and the code does not follow them. D2 says which of the two changes.

## 3. What to decide

### D1. Who refuses an act when one rule, fired by two of its parts, would write or delete one record twice · Decided 2027-01-01

Does the compiler refuse a rule on a part that writes a field of a record the part points at, or deletes that record, unless a `never` keeps two parts of one act from naming the same record?

There are two options, and neither is recommended over the other. The first is the refusal by the compiler, described here. The second is a refusal by the running system, described under "Another option" below.

Under the first option, where the prover cannot tell, a delete would be refused, as V23 does for two rules, and a write would compile with a notice, as V1 does for two rules over one shape.

The spec that would be refused, `working-docs/examples/survey/80-act-parts-change-twice-accepted.velle`:

```
act Order {
    customerName: text
} with orderItems                    -- an order arrives with its first items

shape OrderItem {
    order: one Order                 -- gives every Order an `orderItems` collection
    quantity: integer
}

shape OrderRevision {
    order: one Order                 -- what the business keeps of each act
}

rule RecordRevision when ReviseOrder {
    OrderRevision from { order: order }
}

transient act ReviseOrder {
    order: one Order
} with changedItems

shape ChangedItem {
    reviseOrder: one ReviseOrder     -- filled in by Velle
    item: one OrderItem              -- nothing keeps two changes from naming one item
    quantity: integer
}

rule ChangeItem when ChangedItem {   -- fires once for each changed item, all at one commit
    item.quantity = quantity         -- D1: refused, because two changes can name one item
}
```

The same spec would compile with this sentence added:

```
-- an act that changes one item twice is refused
never (ChangedItem where count(reviseOrder.changedItems where item == this.item) > 1)
```

**If the compiler refuses the rule**
- Pro: a wrong result that nobody is told about, the lost change, becomes a question the author answers in the spec.
- Pro: one act that removes an item twice is refused in the words of the spec, and no longer fails with an internal error.
- Pro: a rule compared with itself is treated as two rules are, so the checks have one principle.
- Con: every spec with a list of changes must hold one more sentence, even when the author would not think of the case.
- Con: the prover must learn to use a `never` that counts the parts of one act. Until the prover can, the sentence above leaves the notice standing for a write, and a delete has no spelling that compiles.

**If nothing changes**
- Pro: a bulk change is spelled with fewer sentences.
- Con: the lost change stays silent, and the double removal stays an internal error.
- Con: the result depends on the order of the parts, although `wiki/Normative/evaluation.md` says that the order in which the rules of one commit fire is never observable in a valid spec.

No system under `examples/` has a rule that would be refused: the rules on parts in `examples/orders/orders.velle` only create records.

**Another option: the running system refuses the act**

The compiler accepts `rule ChangeItem` as the rule is written above, with no message and no `never`. When an act arrives whose parts write different values to one field of one record, the running system refuses the act, and the refusal names the record, the field, and the values. Parts that write the same value agree, so the act goes through. Two parts that remove the same item also agree, and the item is removed once.

- Pro: the author writes no extra sentence for a case that normally would not happen.
- Pro: a bug in a UI that sends two different changes of one item is reported, and no change is lost silently.
- Pro: an act that removes an item twice no longer fails with an internal error.
- Con: the author learns of the case when an act is refused, and not when the spec is compiled.
- Con: the spec does not say that such an act is refused. The rule would be Velle's own, stated in the wiki.

#### Proposed changes

- The running system refuses an act when one rule, fired by two parts of the act, sets one field of one record to different values. The refusal names the record, the field, and the values. The same value twice is accepted.
- A rule that adds to a field or subtracts from a field is not refused. Every part counts, as `80-act-parts-add-twice-accepted.velle` shows today.
- Two parts that delete one record delete the record once.
- V8 refuses a rule on a part when the field is computed from its own value and the order of the steps shows, as in `80-act-parts-order-dependent-accepted.velle`. The running system cannot see this case, because the act produces one ordinary value.
- V1 still refuses a rule on a part that writes a field of the act the part arrived with.

**Dave's note, 2026-12-31:** The example above, `80-act-parts-change-twice-accepted.velle`, reads fine to Dave as the example stands, although he understands the gap. Adding the `never` is really verbose and awkward for an edge case that normally would not happen. Two changes of one item in one act would only come from some odd bug in a UI.

**Decided:** the running system refuses the act, and the author writes nothing extra, 2027-01-01. One act that sets one field to two different values makes no sense in any business, so the author has no choice to state. Dave also set aside the key `item: one OrderItem unique` on the part, because the word is disconnected from the act the part belongs to.

### D2. Whether the running system also refuses a conflict between two rules that one act and its parts set off · Decided 2027-01-01

Does the running system, and not the compiler, refuse the conflict when two rules are set off by an act and one of its parts, or by parts of two kinds? The recommendation is yes.

**If the running system refuses the act**
- Pro: one principle covers D1 and D2. An act may not ask for two different things of one record.
- Pro: `80-act-parts-change-and-remove-accepted.velle` and `80-act-parts-two-kinds-write-accepted.velle` stay as they are written. Neither needs a `never`.
- Con: the compiler does not warn the author that an act could contain such a conflict.
- Con: two rules on the act itself stay a refusal by the compiler. A merge act that names a `survivor` and a `duplicate` still needs its `never`, and the wiki has to explain the difference.

**If the compiler refuses the spec, as `checks.md` says**
- Pro: the author learns of the case when the spec is compiled.
- Con: the spec that changes and removes items needs an awkward `never`, and the spec that changes and cancels items has no spelling that compiles until OQ343 is decided.

What happens when two such rules reach one record in one act:

| What the two rules do | Result |
|---|---|
| They write different fields | Both writes take effect |
| They set one field to the same value | The act goes through |
| They set one field to different values | The act is refused |
| They both add to one field | Both additions count |
| One sets a field and the other adds to the field | The act is refused, because the result depends on which rule goes first |
| One deletes the record and the other writes any field of the record | The act is refused |
| They both delete the record | The record is deleted once |

#### Proposed changes

- The running system refuses an act as the table says, and the refusal names the record and what each rule asked of the record.
- `wiki/Normative/checks.md` V1 and V23 say that the running system handles an act and its parts, and parts of two kinds. Two rules on one act, and every other pair, stay with the compiler.
- V15 is unchanged in the wiki, and the code is fixed to follow V15 for an act and its parts. This could refuse a spec that compiles today.

**Decided:** yes, the running system refuses the act, 2027-01-01. Dave accepts that the compiler gives no early warning for V1 and V23.

## 4. The build

- **The running system:** the refusals of D1 and D2, for a kept act and for an act that is not kept.
- **The compiler:** V8 for a rule on a part, and V15 for an act and its parts. V1 and V23 leave those pairs to the running system.
- **The wiki:** `wiki/Normative/checks.md` V1, V8, and V23; `wiki/Normative/evaluation.md`, where the page says that the order of the rules of one commit is never observable; `wiki/Reference/Reference-12-Assignment.md`, what the compiler rejects; and `wiki/Reference/Reference-06-Relationships.md`, "An act that is not kept, with its parts", which gains a bulk change to an order.
- **The tests:** the survey files and `PartsNamingOneRecordProbeTest` become tests of the results above.

## 5. Work items

- [ ] Refuse, in the running system, an act whose rules ask for different things of one record, as D1 and D2 say, with a refusal that names the record, the field, and the values.
- [ ] Delete a record once when two parts of one act delete the record.
- [ ] Make V8 refuse a rule on a part whose steps give a different result in a different order.
- [ ] Make `canGainSubject` count the parts of an act as created in the act's commit, for V15, and keep V1 and V23 silent about those pairs.
- [ ] Check every other caller of `canCoFire`, and compile every example, once parts are counted.
- [ ] Update the wiki pages that §4 names.
- [ ] Turn the survey files and `PartsNamingOneRecordProbeTest` into tests of the decided results.
