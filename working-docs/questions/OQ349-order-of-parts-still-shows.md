# OQ349 — What happens in the two cases where the order of an act's parts still shows?

**Status:** opened 2027-01-01 from the build of OQ345. Needs no further decision: D1 and D2 are decided. Not built.

**In plain terms:** one act can carry a list of changes, and the list has no order. In two cases the result still depends on which change the system handles first. An item can be reordered although the item never ends up low, and one of two conflicting corrections can be lost without a word.

**See:** Reference §6, "An act that asks for two things of one record" (what OQ345 built) · `wiki/Normative/checks.md` V15 (rules of one commit whose order matters) · `wiki/Normative/evaluation.md`, "Processing one commit" (the order in which rules fire)

---

## 1. What runs today

Both specs are in `working-docs/examples/survey/` and compile with no message. The results are pinned by `compiler/src/test/kotlin/velle/rules/OrderOfPartsProbeTest.kt`, which is on the branch `oq349`.

| Spec | One act | What the running system does |
|---|---|---|
| `81-parts-pass-through-watched-state-accepted.velle` | moves 3 lamps out and 10 in, for an item that holds 6 | ends at 13 in either order, and creates a `Reorder` only when the 3 leave first |
| `82-parts-after-commit-set-twice-accepted.velle` | carries two corrections of one item, 20 and 30, and the rule runs `after commit` | accepts the act, and the last correction wins |

In the first spec, each movement is stored before the next one is handled. The item holds 3 for a moment, `rule OrderMore when LowItem` sees that moment, and the rule fires. In the second spec, each correction is applied in a transaction of its own after the act has been accepted, so there is no act left to refuse.

## 2. What to decide

### D1. A rule that watches a record sees the record only once every part has been handled · Decided 2027-01-01

When several parts of one act change one item, does a rule that watches the item see only the item's state after all of them? The recommendation is yes.

The spec, from `working-docs/examples/survey/81-parts-pass-through-watched-state-accepted.velle`:

```
act Item {
    name: text
    quantity: integer
}

shape LowItem = Item where quantity < 5   -- the state that the rule below watches

shape Reorder {
    item: one Item
}

rule OrderMore when LowItem {             -- today: may fire between two movements
    Reorder from { item: this }
}

transient act CountStock {
    countedBy: text
} with movements                          -- the movements arrive with the act and are not kept

shape Movement {
    countStock: one CountStock            -- filled in by Velle
    item: one Item                        -- two movements may name one item
    amount: integer
}

rule MoveStock when Movement {            -- fires once for each movement, and every movement counts
    item.quantity = item.quantity + amount
}
```

**If a watching rule waits for every part**
- Pro: the result no longer depends on an order that the act does not state.
- Pro: the spec keeps its plain meaning. An item is reordered when the act leaves the item low.
- Con: this changes how the running system handles an act with parts. Today each firing is a commit of its own, and the firings for the parts would become one commit. The cost of that change has not been looked into.

**If the compiler refuses the spec instead**
- Pro: the running system stays as it is.
- Con: a sensible spec is refused, and the author has to move `OrderMore` behind `after commit`.

**If nothing changes**
- Pro: no work.
- Con: a reorder can be created for an item that is not low, and nobody is told why.

#### Proposed changes

- The running system applies the changes of every rule that the act and its parts set off, and then finds which rules those changes set off.
- `wiki/Normative/evaluation.md`, "Processing one commit", says so.

**Decided:** yes, 2027-01-01. A rule that watches a record waits until the rules on the act and on all of its child shapes have made their changes. Both rounds happen inside the act's one transaction. Rules marked `after commit` are not part of this, because they run later in transactions of their own.

### D2. The compiler refuses a rule on a part that runs `after commit` and sets a field of another record · Decided 2027-01-01

Does the compiler refuse a rule on a part that runs `after commit`, or on a schedule, and sets a field of a record that two parts can name? The recommendation is yes.

The spec, from `working-docs/examples/survey/82-parts-after-commit-set-twice-accepted.velle`:

```
act Item {
    name: text
    quantity: integer
}

act CountStock {
    countedBy: text
} with corrections                        -- the act is kept, with its corrections

shape Correction {
    countStock: one CountStock            -- filled in by Velle
    item: one Item                        -- two corrections may name one item
    quantity: integer
    applied: boolean initially false
}

rule ApplyCorrection when (Correction where not applied) after commit, Hourly {
    item.quantity = quantity              -- D2: refused, because two corrections can name one item
    this.applied = true
}
```

The author's way out is to drop `after commit, Hourly`. The rule then runs in the act's own transaction, and an act with two different corrections is refused.

**If the compiler refuses the rule**
- Pro: no correction is lost without a word.
- Con: an author who wants the work done later, and who knows that no two parts name one item, has to say so in some other way, and Velle has no short spelling for that today.

**If nothing changes**
- Pro: every rule that compiles today still compiles.
- Con: the last correction wins, and the order is one that the act does not state.

#### Proposed changes

- V15 refuses the rule. The message names the field and tells the author to let the rule run in the act's transaction.
- `wiki/Reference/Reference-06-Relationships.md`, "An act that asks for two things of one record", says that the compiler refuses such a rule.

**Decided:** yes, 2027-01-01. The compiler refuses a rule on a child shape of an act that runs `after commit` or on a schedule and sets a field of a record that two of the act's children could both name.

## 3. The build

- **The running system (D1):** `compiler/src/main/kotlin/velle/CommitProcessor.kt` handles each firing today as a commit of its own, which sets off further rules at once. For an act with child shapes, the changes of every rule that the act and its children set off are made first, and the rules that watch those changes are found afterwards, once.
- **The compiler (D2):** V15 refuses the rule, and the message says to let the rule run in the act's transaction. A rule that adds to the field is not refused, because every addition counts in either order.
- **The wiki:** `wiki/Normative/evaluation.md`, "Processing one commit"; `wiki/Normative/checks.md` V15; and `wiki/Reference/Reference-06-Relationships.md`, "An act that asks for two things of one record".
- **The tests:** the two survey files and `OrderOfPartsProbeTest` become tests of the decided results.

## 4. Work items

- [ ] Find out which example results change under D1, before the rest of D1 is built.
- [ ] Build D1.
- [ ] Build D2, with its message in the catalogue of `wiki/Normative/diagnostics.md`.
- [ ] Update the wiki pages that §3 names.
- [ ] Turn the two survey files and `OrderOfPartsProbeTest` into tests of the decided results.
