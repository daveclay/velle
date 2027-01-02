# 12. Assignment (mutation in place)

A rule changes a stored value by assigning to it. The new value replaces the old one in the record itself, at the commit that fired the rule. The old value is gone unless you chose to keep a history. This page shows how to write an assignment, which values can be assigned, what happens when two rules could write the same value, how to keep a history instead, and how a rule deletes a record.

## Writing an assignment

A customer sends in a corrected email address, and the business wants the customer record to show the new address from then on. From `examples/billing/billing.velle`, where `CorrectEmail` is an [act](Reference-04-State-and-commits#acts-that-are-not-stored-act), which is not stored:

```
act CorrectEmail {
    customer: one Customer
    corrected: text
}

rule ApplyEmailCorrection when CorrectEmail {
    customer.email = corrected
}
```

- `CorrectEmail` is the act. It names the customer and carries the new address. Once the customer record holds the new address, nothing needs the act.
- `ApplyEmailCorrection` fires when a `CorrectEmail` is committed ([§11](Reference-11-rule-when-on)).
- `customer.email = corrected` writes the new address onto the customer. The write lands in the same commit.

Three things about the statement:

- **`=` inside a rule means "becomes, now."** Inside a shape body the same symbol means "is always defined as," which is a [derived property](Reference-07-Derived-properties). The two never meet: a rule body holds no definitions and a shape body holds no effects.
- **The left side is a fixed path written out in full.** `customer.email` names one field of one record reachable from the rule's subject. There is no way to compute which field to write. Because every write names its field, the compiler can tell you every refinement and derived property a write may change. A path through a collection may carry a filter that chooses which members are written (below).
- **The left side is a stored field.** A derived property is a formula, and a formula cannot be assigned. `invoice.balance = 0` is a compile error when `balance` is derived. Instead, commit the data the formula reads, such as a `Payment` record.

Across commits, the last write wins. Within one commit there is no "last," which is why the compiler insists on one writer per field, below.

If the right side reads the field being assigned, as in `account.balance = account.balance + amount`, the value is a running total. Running totals need extra care, covered in [§19](Reference-19-Self-referential-folds-and-tolerates).

To assign the same field on every member of a collection, see "Committing and assigning collections" in [§6](Reference-06-Relationships#committing-and-assigning-collections).

### Writing the members a filter chooses

A library asks to flag every loan of a member that fell due before a date the act names. From `compiler/src/test/kotlin/velle/rules/FilteredAssignmentTest.kt`:

```
shape Member as act { name: text }

shape Loan as act {
    member: one Member
    dueOn: Date
    renewals: integer initially 0
    flagged: boolean initially false
}

act FlagLate {
    member: one Member
    before: Date
}

rule Flag when FlagLate {
    (member.loans where dueOn < this.before).flagged = true
}
```

- `(member.loans where dueOn < this.before)` is the member's loans that fell due before the act's date. Inside the parentheses, a bare name such as `dueOn` is a field of each loan, and `this.before` is the act's field.
- `.flagged = true` writes `flagged` on each of those loans and on no other.
- The parentheses are required. The path inside them goes through one collection, as any path through a collection does ([§6](Reference-06-Relationships#committing-and-assigning-collections)).
- The filter and the value are read as the state stood before the rule wrote anything. `(member.loans where not flagged).flagged = true` writes each unflagged loan once.

When the filter is an idea the business names, name it on the shape instead, as a derived collection such as `overdue: many Loan = (loans where dueOn < today)`, and write `member.overdue.flagged = true` ([Best practices](Best-practices#name-a-filter-the-business-names)). To give each member a value of its own, use a `for each` block ([§14, "Writing a field of each element"](Reference-14-for#writing-a-field-of-each-element)).

## One writer per field, per commit

Two rules may both assign the same field, as long as no single commit can fire both. If one commit could fire both, the compiler rejects the pair, because the field would have no defined value.

```
shape CorrectEmail  { customer: one Customer, corrected: text }
shape OverrideEmail { customer: one Customer, admin: one Admin, overridden: text }

rule ApplyEmailCorrection when CorrectEmail {
    customer.email = corrected
}

rule ApplyEmailOverride when OverrideEmail {
    customer.email = overridden          -- legal: an OverrideEmail is never a CorrectEmail,
                                         -- so these always fire from different commits
}

rule NormalizeEmail when CorrectEmail {
    customer.email = lowercase(corrected)     -- compile error: same trigger shape as
                                              -- ApplyEmailCorrection — one commit fires both
}
```

- `ApplyEmailCorrection` and `ApplyEmailOverride` are fine together. A commit is either a `CorrectEmail` or an `OverrideEmail`, never both, so whichever is committed later wins. That matches the business: the admin's override stands until the customer corrects it again.
- `NormalizeEmail` is rejected. It has the same trigger as `ApplyEmailCorrection`, so one `CorrectEmail` commit would fire both and write `email` twice.

The compiler decides "could one commit fire both?" from the declarations alone:

- Same trigger shape: yes.
- A [refinement](Reference-08-Refinements) and its base shape, or two refinements that can overlap: yes.
- Two unrelated shapes: no.
- Anything the compiler cannot settle counts as yes, and the pair is rejected.

The check covers the whole spec. A second rule writing `customer.email`, added months later in another file, is reported in one diagnostic naming both rules. `then` ([§15](Reference-15-then)) cannot order two writes to one field within a rule. Write one assignment whose right side states the whole intent.

## A shape body cannot assign

An assignment belongs in a rule, never in the shape that triggers it:

```
shape CorrectEmail {
    customer: one Customer
    corrected: text
    customer.email = corrected      -- rejected
}
```

Write the rule instead, as in the first example. Committing a record already stores it, so a rule is needed only when the commit has a further consequence, and the rule's name says what that is. An [act that is not stored](Reference-04-State-and-commits#acts-that-are-not-stored-act) does nothing without a rule.

## The ledger alternative

If the business needs the history of a value, do not overwrite it. Record each change as a new record, and define the current value as the latest one:

```
shape Customer {
    signupEmail: text
    email: text = if exists EmailCorrection for this
                  then latest(EmailCorrection for this by correctedOn).corrected
                  else signupEmail
}

shape EmailCorrection {
    customer: one Customer
    corrected: text
    correctedOn: timestamp on create
}
```

- `EmailCorrection` is one change. Nothing ever edits it.
- `correctedOn` is filled in when the record is created ([§5](Reference-05-Scalars)).
- `email` is a derived property. `latest(... by correctedOn)` picks the newest correction by that field. The ordering field is always named.
- The `exists` check comes first so that `.corrected` is read only when a correction exists.

The choice is made per field. "The email changed" is an assignment. "The email changed and we need to know what it was" is a ledger.

## Deletion (`delete`)

A rule body may contain three kinds of statement: an assignment, the creation of a record, and `delete <path>`. The delete removes one record, or each record of a collection, from the state at the rule's commit.

A marketplace lets a seller discard a draft listing. The listing is removed, and the business keeps a note of what was discarded and why. From `examples/moderation/moderation.velle`:

```
shape Seller as act {
    name: text
}

shape Listing as act {
    title: text
    seller: one Seller? initially required    -- required at creation; absent once the seller is deleted
    isDraft: boolean initially true
}

shape Draft = Listing where isDraft

act DiscardDraft {
    listing: one Listing
    reason: text
}

shape DiscardRecord {
    listingTitle: text                        -- copied: the listing will not exist to reference
    reason: text
    discardedOn: timestamp on create
}

rule ApplyDiscard when (DiscardDraft where listing is Draft) {
    DiscardRecord from { listingTitle: listing.title, reason: reason }
    delete listing
}
```

- `seller: one Seller? initially required` means a listing must name a seller when created, but the field becomes absent if that seller is later deleted. No rule writes the field; it goes absent on its own.
- `DiscardDraft` is an act that is not stored: the act itself is not stored.
- `DiscardRecord` is what the business keeps. It copies the title, because the listing will not exist to point at.
- `ApplyDiscard` fires only for a draft. It creates the record from the listing's title, then deletes the listing, in one commit.

What you can and cannot write:

- The target is one record, named by a fixed path such as `delete this` or `delete listing`, or the records of a collection, such as `delete seller.listings`. See "Deleting the records of a collection" below.
- A rule may read the record it deletes, and create other records from what it reads, in the same commit.
- A commit may not both assign a field of a record and delete that record.
- A deletion leaves nothing behind: no tombstone, no `is deleted` test, no link still pointing at the deleted record. To remember a deletion, create a record for it, as `DiscardRecord` does. To react to one, use `when deleted` ([§13](Reference-13-Exit-triggers#deletion-as-a-second-exit-cause-when-deleted)).
- A refinement may declare `undeletable`, which forbids deleting a record while it is a member. It is written where `frozen` is written ([§8](Reference-08-Refinements#frozen-fields-frozen)).

Delete current-state records such as a `Customer` or a `Listing`. Records of something that happened, such as a committed act or a `DiscardRecord`, are kept.

### Deleting the records of a collection

A delete whose path goes through a collection deletes every record of the collection, in the one commit. "When a seller closes, the seller's listings go too":

```
shape Seller as act {
    name: text
}

shape Listing as act {
    title: text
    price: integer
    seller: one Seller? initially required    -- required at creation; absent once the seller is deleted
}

act CloseSeller {
    seller: one Seller
}

rule ApplyClose when CloseSeller {
    delete seller.listings                    -- deletes each listing of the seller
}
```

- `seller.listings` is the collection of listings that point at the seller. The compiler judges the delete as a delete of each listing.
- To delete some of the records, filter the collection: `delete (seller.listings where price <= 100)`. A name in the filter reads each listing, as in any filter ([§10](Reference-10-Predicate-expressions)), and `this` is the record the rule fires for.
- A filter belongs on a collection. A filter on one record, `delete (seller where closing)`, is refused; write the test in the rule's condition.
- The checks of deleting a record judge each record of the collection. When any listing could be in an `undeletable` refinement, the delete is refused, and the filter is the fix: `delete (seller.listings where not PricedListing)`.

### Deleting a record that others point at

When a user asks to delete a record that other records point at, there are two answers. Either the act is turned away while anything points at the record, or the record is deleted and the links to the record go absent. Each link says which, by how the link is declared ([§6, "A required reference holds its target"](Reference-06-Relationships#a-required-reference-holds-its-target)). A required link is a limit that a rule which deletes works within: an act that would leave a required link pointing at a deleted record is turned away, and nothing of the act is stored.

"A seller who is still owed money cannot close their account." From `examples/moderation/moderation.velle`:

```
shape Payout as act {
    seller: one Seller
    amount: integer
}

act CloseAccount {
    seller: one Seller
}

never (CloseAccount where seller is held)

rule ApplyClose when CloseAccount {
    delete seller
}
```

- `Payout.seller` is required, so a payout holds its seller.
- The `never` turns away a `CloseAccount` whose seller is held, with [`is held`](Reference-10-Predicate-expressions#testing-presence-emptiness-membership-and-holding-with-is). The sentence is read when the act arrives. The user is told the act was refused and which payout holds the seller ([§21](Reference-21-never)).
- Without the `never`, the same act is still turned away. `ApplyClose` deletes the seller, the payout is left pointing at a seller that is gone, and the system refuses the act at the end of the commit, naming the payout and the link `seller: one Seller`. The `never` says the refusal in the owner's words and before any rule runs.
- `Listing.seller` in the same file is declared `? initially required`. A listing does not hold its seller, so listings do not stop the account closing. They stay, and `seller` reads as absent.

What the author may write about a held record:

- **Nothing.** The required link turns the act away.
- **Turn the act away in words of the spec**, with a `never` over the act, as above.
- **Record the refusal.** Condition the deleting rule on `seller is not held`, and write a second rule on `seller is held` that creates a record of the act that was turned away.
- **Delete the pointing record too.** A rule that deletes the payout and the seller in one body leaves nothing pointing.

A rule that runs on a schedule has no act to turn away. Its condition must leave a held record alone, `this is not held` in the rule's `where` with `delete this` in its body, or the rule deletes the pointing record too.

A rule on a schedule that deletes through a collection leaves the held records alone with its filter. A marketplace sweeps a retiring seller's drafts every night, but keeps a draft that a buyer has disputed. From `examples/moderation/moderation.velle`:

```
shape Seller as act {
    name: text
    retiring: boolean initially false
}

shape Listing as act {
    title: text
    seller: one Seller? initially required    -- gives each Seller the collection listings
    isDraft: boolean initially true
}

shape Dispute as act {
    listing: one Listing                      -- required, so a disputed listing is held
    reason: text
}

shape UndisputedListing = Listing where this is not held

rule SweepRetiringDrafts when (Seller where retiring) on Nightly {
    delete (listings where isDraft and UndisputedListing)
}
```

- `UndisputedListing` names the listings that no record points at. Inside the refinement, `this` is each listing.
- The filter deletes each of the seller's listings that is a draft and an `UndisputedListing`. A disputed draft stays, and a later night deletes the draft once nothing points at it.
- The filter must name the refinement. Inside a filter `this` is the seller, so `delete (listings where this is not held)` would test the seller and not each listing.
- The refinement is joined to the other tests with `and`. A refinement of the held records works the same way with `not`: `delete (listings where isDraft and not DisputedListing)`, where `shape DisputedListing = Listing where this is held`.
- Without such a refinement in the filter, the delete is refused, since any listing could be held, unless the rule deletes the pointing records too.

An act may move the links and delete the record at once. "Hand this payout to another seller and close the first account," from the same file:

```
act HandOverAndClose {
    payout: one Payout
    departing: one Seller
    successor: one Seller
}

rule ApplyHandOver when HandOverAndClose {
    payout.seller = successor
    delete departing
}
```

- The rule points the payout at the successor and deletes the departing seller.
- No `never` is written. The required link `Payout.seller` is checked when the commit ends, with the payout already moved. Nothing is written to the store before the check.
- The act goes through when nothing is left pointing at the departing seller.
- The act is turned away when the departing seller is owed a second payout, and when the caller names one seller as both. In each case a payout would be left pointing at a seller that is gone, and the refusal names that payout.
- `never (HandOverAndClose where departing is held)` would be a mistake here. A `never` over an act is read when the act arrives, and the payout still points at the departing seller then, so the sentence would turn every hand-over away.

## What the compiler checks

- **Rejects** assigning a derived property, or any left side that is not a fixed path to a stored field.
- **Rejects** a filter on the left over one record rather than a collection, `(member where name == "").name`; the test belongs in the rule's condition ([checks.md, V20](checks#v20--collection-assignment-legality)). The filter is checked as any filter is ([§10](Reference-10-Predicate-expressions)).
- **Rejects** two assignments to the same field whose triggers could fire from one commit, unless it proves their conditions never hold for one record, however they are written: `amount > 100` and `amount < 101` never do. It names both rules, and either a record that fires both or the expression it does not work out ([checks.md, V1](checks#v1--one-writer-disjointness)). Two rules that one act fires for two different parts are not rejected. An act whose parts ask for different values is refused when it arrives ([§6](Reference-06-Relationships#when-two-parts-of-an-act-change-the-same-record)).
- **Rejects** an assignment in a shape body.
- **Rejects** assigning a value of another type than the field's, `note.locked = 5` on a `boolean`, and assigning a value that may be absent by declaration to a required field, naming the `is some` test to write or the `?` to declare ([checks.md, F2](checks#f2--type-checking)).
- **Rejects** a `delete` whose target is a value or an act that is not stored, a filter on a delete of one record, two deletes of one record in one rule body, and a body that both assigns a field of a record and deletes the record. Two rules that one commit sets off, one deleting records of a shape and the other writing or deleting records of the same shape, are rejected unless the compiler proves that the two never name one record. The exception is a rule on an act beside a rule on one of its parts, or rules on two parts, where the act is refused when it arrives ([checks.md, V23](checks#v23--delete-statement-legality-coarse)).
- **Rejects** a rule that points a required `one` link at the record the rule deletes, as `Listing from { title: "Closed", seller: seller }` beside `delete seller` does. The new listing would be left pointing at a seller that is gone, so every act that fires the rule would be turned away ([checks.md, V24](checks#v24--referential-completeness-coarse)).
- **Rejects** a rule on a schedule, or behind `after commit`, that deletes a record a required `one` link can point at, unless the rule's own condition says `is not held`, the filter of a delete through a collection names a refinement of the records that are not held, or the rule deletes the pointing record as well. Links that let go need nothing. There is no cascade. It also rejects a rule that deletes the record a required link points at while keeping the record that holds the link, `delete payout.seller`, since every act that fires the rule would be turned away ([checks.md, V24](checks#v24--referential-completeness-coarse)).
- **Rejects** a delete when a `not exists` guard or a singular `(Shape for ...)` read depends on the deleted shape, unless the deleting rule's condition provably excludes those records. When the compiler cannot tell, the delete is rejected ([checks.md, V25](checks#v25--existence-dependency-coarse)). A delete by a rule on a schedule, or behind `after commit`, is also rejected when a `never` forbids the delete for a record the rule applies to ([V26](checks#v26--deleters-join-never-induction)).
- **Rejects** a delete that could reach a record in an `undeletable` refinement. The usual fix is to trigger the deleting rule on the deletable subset, as `ApplyDiscard` does with `Draft` ([checks.md, V27](checks#v27--the-deletion-gate)).
- **Rejects** a `when leaving` rule with `after commit` or a schedule that a deletion could hand a record that no longer exists ([checks.md, V28](checks#v28--deletion-stranding)).
- **Warns** when `undeletable` is declared where no rule could delete the record anyway ([checks.md, A2](checks#a2--dead-machinery)).

## Related pages

- [§7 Derived properties](Reference-07-Derived-properties), for values that are computed rather than assigned.
- [§11 rule](Reference-11-rule-when-on), for what fires a rule and which commit its writes land in.
- [§19 Self-referential folds](Reference-19-Self-referential-folds-and-tolerates), for running totals and other values updated from their own previous value.
