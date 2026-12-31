# OQ345 — Does the compiler refuse rules that can change or delete one record twice through the parts of one act?

**Status:** opened 2026-12-31 from a chat investigation of a bulk change to an order. Needs Dave's decision: D1 awaits him. The other half, §2, needs no decision, because `checks.md` already states the right result. Not built.

**In plain terms:** one act can carry a list of changes to an order's items. If the list names one item twice, or asks to change an item and to remove the same item, the system today keeps one change without a word or fails with an internal error. The compiler should tell the author that the case exists.

**See:** Reference §6, "Inline part creation" and "An act that is not kept, with its parts" (parts are the values an act arrives with) · `wiki/Normative/checks.md` V1 (two changes meet at one commit) and V23 (what a delete may name) · OQ343 (whether V1 asks the prover about rules over different shapes; its answer decides how much of §2 is refused without a question) · OQ275 (rules whose result depends on the order they fire in) · OQ336 and OQ333 in the settled table of `working-docs/QUESTIONS.md` (when V23 refuses, and when V1 gives a notice)

---

## 1. What runs today

Checked against commit 2001e37f on 2026-12-31. Each spec below is in `working-docs/examples/survey/` and validates with no message. The runtime results are pinned by `compiler/src/test/kotlin/velle/rules/PartsNamingOneRecordProbeTest.kt`, which is on the branch `oq345` until the build is merged.

| Spec | One act | What the runtime does |
|---|---|---|
| `80-act-parts-change-and-remove-accepted.velle` | points at an item to remove, and carries a change of the same item | fails with an internal error; nothing is stored |
| `80-act-parts-two-kinds-write-accepted.velle` | carries a change and a cancellation of one item, and two rules write `quantity` | keeps one of the two values |
| `80-act-parts-change-twice-accepted.velle` | carries two changes of one item | keeps the last change |
| `80-act-parts-remove-twice-accepted.velle` | carries two removals of one item | fails with an internal error; nothing is stored |
| `80-act-parts-bulk-change-workaround.velle` | any of the conflicts between a change and a removal, or between two changes | refuses the act, because the author wrote a `never` for each conflict |

There are two causes.

- **The first two specs have two rules.** V1 and V23 ask whether two rules can fire at one commit. `canGainSubject` in `compiler/src/main/kotlin/velle/validation/CoFiring.kt` answers for a transient act as if the commit held only the act, and never the act's parts. The compiler therefore takes a rule on the act and a rule on a part, or rules on two kinds of part, never to meet.
- **The next two specs have one rule, which fires once for each part.** `compiler/src/main/kotlin/velle/validation/ClosureSelfPairCheck.kt` compares such a rule with itself only when the rule writes to the record the part arrived with. A write to another record that the part points at is not looked at, and neither is a delete.

## 2. Two rules: the compiler follows what `checks.md` says

This half needs no decision. V23 is stated to refuse two rules that one commit can set off, when one deletes and the other writes or deletes records of one shape, unless the prover proves that the rules never name one record. V1 is stated to refuse two rules over different shapes that one commit changes together and that write one field. An act and its parts arrive in one commit, so both statements already cover the first two specs.

The author's way out for V23 is the sentence that `80-act-parts-bulk-change-workaround.velle` holds, `never (ChangedItem where item in reviseOrder.removedItems)`. The prover has to be able to use that sentence, or a correct spec would be refused. Whether the prover can is not yet known, and is the second work item. For V1 there is no way out by a `never` until OQ343 is decided.

## 3. What to decide

### D1. The compiler refuses a rule on a part that can write or delete one record twice in one act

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

These are the changes for the first option. The list for the second option is written if Dave chooses the second option.

- The compiler refuses a rule on a part that writes or deletes a record the part points at, unless the prover proves that two parts of one act never name one record. The message shows two parts that do, and the `never` to write.
- `wiki/Normative/checks.md` V1 and V23 state the comparison of a rule on a part with itself for any record the part points at.
- `wiki/Reference/Reference-06-Relationships.md`, "An act that is not kept, with its parts", gains a bulk change to an order with the `never`.

**Dave's note, 2026-12-31 (D1 is still open):** The example above, `80-act-parts-change-twice-accepted.velle`, reads fine to Dave as the example stands, although he understands the gap. Adding the `never` is really verbose and awkward for an edge case that normally would not happen. Two changes of one item in one act would only come from some odd bug in a UI.

## 4. Work items

- [ ] Make `canGainSubject` count the parts of an act as created in the act's commit, for a transient act and for a kept act, so that V1 and V23 compare the rules of an act and of its parts.
- [ ] Find out whether the prover uses `never (ChangedItem where item in reviseOrder.removedItems)` and the counting `never` of D1 to keep two records apart, and teach the prover when the prover does not.
- [ ] Check the other callers of `canCoFire`, among them V15 (rules of one commit that depend on their order), over every example once parts are counted.
- [ ] Build D1, once decided.
- [ ] Turn the survey files and `PartsNamingOneRecordProbeTest` into tests of the refusals.
