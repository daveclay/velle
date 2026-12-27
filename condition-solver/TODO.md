# For Velle

## What `x is R` means when `x` is absent

The Reference does not say what a membership test means when the record it tests is absent. The question matters wherever a refinement tests a record reached through an optional field.

In the example below, a ticket may have no assignee:

```velle
act Staff {
  name: text
  onLeave: boolean
}

act Ticket {
  title: text
  assignee: one Staff?            -- a ticket may have no assignee yet
}

shape ActiveStaff = Staff where not onLeave

shape UnassignedTicket = Ticket where assignee is none
shape StaffedTicket    = Ticket where assignee is ActiveStaff
shape UnstaffedTicket  = Ticket where assignee is not ActiveStaff

shape UnassignedAndStaffed   = UnassignedTicket and StaffedTicket
shape UnassignedAndUnstaffed = UnassignedTicket and UnstaffedTicket
```

The question is whether a ticket with no assignee belongs to `UnstaffedTicket`, which a product owner would put as "Does an unassigned ticket show up in the unstaffed queue?"

### Reading 1: an absent record is in no refinement

When the assignee is absent, `assignee is ActiveStaff` is false, so `assignee is not ActiveStaff` is true. Every unassigned ticket is also an unstaffed ticket.

- `UnassignedAndStaffed` is contradictory: the assignee must be an `ActiveStaff`, but the assignee is absent.
- `UnassignedAndUnstaffed` can hold: any ticket with no assignee meets it.

This reading is what Velle means today, and the tableau follows this reading. Reference §10, "Membership of a refinement", says that `invoice is not IssuedInvoice` is "the same as `not (invoice is IssuedInvoice)`", and the parser turns `x is not R` into `not (x is R)`. Velle's logic has two values: a test on an absent value is false, never unknown, and `not` turns false into true.

### Reading 2: a membership test on an absent record does not hold either way

When the assignee is absent, both `assignee is ActiveStaff` and `assignee is not ActiveStaff` are false. An unassigned ticket is neither staffed nor unstaffed.

- `UnassignedAndStaffed` is contradictory, as in reading 1.
- `UnassignedAndUnstaffed` is also contradictory. An author who wants unassigned tickets in the unstaffed queue writes `assignee is none or assignee is not ActiveStaff`.

This reading matches how Velle already treats ordered comparisons: `amount <= 5` is false when `amount` is absent, even though `not (amount > 5)` is true. Adopting this reading means changing the language in one of two ways:

- Make `x is not R` mean "x is present and not in R", kept apart from `not (x is R)`, which stays a true negation. The Reference's sentence above and the parser would both change.
- Refuse a membership test on an optional value unless an earlier `is some` or `is none` test establishes whether the value is present, the way a plain `.` through an optional value is refused today. The author would then always state what an absent record means.

Undecided (Dave, 2026-12-09: on the fence between the two readings).

### What the example specs show

`--compare-readings` asks, for every refinement and rule that tests membership through an optional field, whether a record with that field empty can meet the condition under each reading. Over the 23 specs under `velle/examples`, no condition tests membership through an optional field, so the choice between the readings changes the meaning of none of the example specs. The specs declare many optional record fields (`assignee`, `referrer`, `card`, `previous`, `listing`, and others), but only test their presence, with `is some` and `is none`. Every `x is R` and `x is not R` test, including the complement pairs such as `ApplyDiscard` and `RefuseDiscard` in moderation, is on a required field. The question therefore arises only for new specs, such as the ticket example above. The report is in `reports/readings-comparison.md`.

## When a constraint that reads other records must hold (decided)

Velle checks `never` and `requires` at the end of a transaction. Inside a transaction, each commit lands the results of the rules that one input set off, and those results can set off more rules and more commits. A state between two commits may break a constraint for a while, and only the settled state at the end of the transaction has to satisfy every constraint (Dave, 2026-12-09 and 2026-12-10).

The open question concerns a constraint that reads records other than its own. An example from the pharmacy spec:

```velle
never (PickUp where amountPaid < fill.amountDue)
```

The constraint certainly holds at the end of the transaction that creates the PickUp. After that, `fill.amountDue` can change. There are two readings:

1. **Every transaction.** The constraint holds at the end of every transaction, so a later transaction that would change the fill and break the constraint is refused.
2. **The record's own transaction only.** The constraint guards the door: the constraint holds when the PickUp is created, and later changes to the fill are not checked against it.

A constraint that reads only its own record's fields, such as `never (Drug where reorderPoint < 0)`, means the same thing under both readings, as long as the record's fields are checked whenever they change.

Decided (Dave, 2026-12-10), following Velle's evaluation model (`Normative/evaluation.md`). A constraint on a transient act, such as the PickUp example (`transient act PickUp`), is checked once, when the act arrives, over the books as the act finds them, and a failure refuses the act. A constraint on stored records, which is a constraint over a kept shape, holds at the end of every transaction, so reading 1 applies, and reading 2 has no counterpart.

So every constraint holds at the moment when Velle decides the conditions about its shape. A transient act's refinements are decided once, at arrival, and the map describes kept records in settled states. The tableau uses every constraint for the map. The only weaker moment is between two commits inside a transaction. There a constraint that a rule can change may be broken for a while, and only constraints that read nothing any rule writes, creates, or deletes hold. That moment matters to facts from rules (`notes/rules-as-facts.md`), not to the map.

## `requires` turns `a < b` into `a >= b` even when a side may be absent

The parser reads `X requires c` as the constraint `never (X where <the opposite of c>)`, and builds the opposite by flipping the comparison. Flipping is wrong when a side of the comparison may be absent. With `bonus: decimal?` and `Item requires bonus > 0`, an item with no bonus breaks the requirement, but the flipped form `bonus <= 0` does not hold for an absent bonus, so the constraint misses the item. The condition solver works around the problem by resolving the requirement as `not c` and doing its own negation. None of the example specs has an optional value in a `requires`, so no example is affected today.

## Ties in `latest` and `first` belong to a separate check

The Reference (§10, "`by` is required") says that `latest` and `first` name the properties to order by, that further properties break ties, as in `latest(fills by filledOn, fillNumber)`, and that the selection fails when the named properties do not single out a winner.

Whether a selection can tie is a question about the spec, and a separate check in Velle should answer that question, for example by flagging a selection whose keys do not single out one record (Dave, 2026-12-09). The contradiction reasoning in this project does not detect ties.

The condition solver needs only that a selection is deterministic: two reads of `latest(responses by respondedOn)` over the same collection in the same state give the same record, so the solver treats every such read as one record. Beyond that, the solver assumes only that the selected record is a member of the collection and that no member has a greater key (or, for `first`, a smaller one). These assumptions hold whichever record a tie would pick, and whether or not ties are allowed, so the solver's answers do not depend on how ties are settled. The example builder gives the members distinct keys, so the examples never contain a tie.

## What a member with an absent ordering key means in `latest` and `first`

The Reference does not say how `latest(c by f)` treats a member whose `f` is absent, when `f` is declared with `?`. The member might be skipped, might sort before every present value, or might make the selection fail. The condition solver reads an ordered comparison on an absent value as false, so a member with an absent key never beats another member, and the evaluator refuses to decide a selection over a collection that holds such a member.

Undecided.

## What a count or a sum over several bindings counts

A collection with several bindings, as in `exists (drug.ingredients as ing, patient.allergies as al where ing == al)`, has a clear meaning under `exists`, `is empty`, and `is not empty`: some pair of records meets the condition. The Reference (§10) says that every binding must be a relationship of the same enclosing subject, which the condition solver reads to mean that every source is read from the subject, and that a later source does not depend on an earlier alias.

The Reference does not say what `count(a as x, b as y where p)` or `sum(...)` counts. The count might be the number of pairs, the number of distinct records of the first binding, or the number of distinct records of the last binding. The condition solver leaves a count or a sum over several bindings unresolved, with the reason "several bindings in one collection: a count or a sum over pairs is not read".

Undecided.
