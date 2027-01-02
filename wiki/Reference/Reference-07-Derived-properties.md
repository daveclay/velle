# 7. Derived properties

Some values in a system are never entered or set. An invoice's balance is its total minus what has been paid. A member's founding referrer is the first person up the referral chain with no referrer of their own. A derived property is how Velle expresses such a value: a formula over other data, computed from current records every time it is read, and never stored. This page shows how to declare one, how to name a walk along a relationship when the value lies several records away, and what the compiler checks.

## A formula over the record's data

A product owner says "the balance is what is owed less what has been paid". Nobody types the balance in, and no rule updates it. It is a fact that follows from other facts.

From `examples/billing/billing.velle`:

```
balance: decimal = total - sum(payments, amount)
```

- `= expression` after the type makes the property derived. Compare `applied: boolean initially false`, which stores a starting value a rule may later change ([§5](Reference-05-Scalars)).
- The value is recomputed from current data on every read. It is never stale and never cached.
- A rule cannot assign a derived property, and a committer never supplies one. On an act, a derived property is allowed but is not part of the generated input ([checks.md, V21](checks#v21--act-field-forms)).
- Because derived values track the data, a record can enter or leave a [refinement](Reference-08-Refinements) such as `Invoice where balance <= 0` without any rule acting.

A derived property may also be a collection, written as a filtered set: `recruits: many Member = (Member where referrer == this)` names the members who name this one as their referrer ([§6, "Renamed and derived collections"](Reference-06-Relationships#renamed-and-derived-collections)).

## The type may be left out

When the expression says what it makes, the type need not be written. From `examples/loyalty/loyalty.velle`:

```
recruits = (Member where referrer == this)
onTime = paidOn <= dueBy
```

- The compiler reads the type off the expression: a filtered set of `Member` is a `many Member`, a comparison is a `boolean`, `total - sum(payments, amount)` is a `decimal`, `first(Entry where ... by name)` is a `one Entry?`, and `parentName` with `parentName: text?` is a `text?`. Every reader of the record sees that type, the generated code and the API description included.
- Declaring the type is still right where the declaration is the clearer sentence, and wherever the expression does not say it: a whole number the arithmetic types `decimal`, `count: integer = total / 2`; a collection or an absence with no element to read, `empty` and `none`, which take their type from a declaration.
- Two properties that take their type from each other, neither declaring one, have no type to start from, and the compiler refuses them until one of them declares it. A property that reads itself along a relationship, `runningPeak` in `examples/peptides/peptides.velle`, declares its type for the same reason.

## A boolean property is its condition

A product owner says "a dues payment is on time when it was paid by its due date". The property is the condition, so it is written as one. A condition is a value of type `boolean` wherever a value is written: a derived property, a field in a `from` block ([§14](Reference-14-Rules)), an assignment ([§12](Reference-12-Assignment)).

From `examples/loyalty/loyalty.velle`, on `DuesPayment`:

```
onTime: boolean = paidOn <= dueBy
```

From `examples/pharmacy/pharmacy.velle`, on `FillPrescription`:

```
dispensable: boolean = prescription is Fillable and quantity <= lot.onHand
```

- Any condition of [§10](Reference-10-Predicate-expressions) is a value: a comparison, `is`, `exists`, `and`, `or`, `not`, and a boolean field on its own. `if paidOn <= dueBy then true else false` says the same thing at twice the length.
- A condition as the operand of a comparison is parenthesized: `(a < b) == expected`. Without the parentheses, `a < b == expected` has no meaning and is refused.
- In `if p then a else b`, each branch reaches to the end of its text: `if p then 1 else q == 2` is `if p then 1 else (q == 2)`.

## Walks: a value found along a relationship

Some values are not on the record, and not one link away, but somewhere along a chain of records of the same kind. A member's referrer has a referrer of their own. A batch was mixed from batches that were themselves mixed from others. The business sentence is "everyone above me", "every batch behind this one", or "the first one up the chain that has a location". A **walk** is how Velle says it. You name the relationship, and Velle follows it from the record, step after step, visiting each record once. Because each record is visited once, a walk ends over any data, including data that loops back on itself, and there is nothing for you to prove.

A relationship name on its own is one step and gives the flat list. `walk` in front of the name is every step.

From `examples/loyalty/loyalty.velle`:

```
Tier is one of "basic", "gold", "advocate"

shape Member {
    name: text
    referrer: one Member?
    tier: Tier initially "basic"

    upline: many Member = walk referrer
    foundingReferrer: one Member? = walk referrer until referrer is none
    recruits: many Member = (Member where referrer == this)
    downline: many Member = walk recruits
    closeDownline: many Member = walk recruits for 2 steps
    goldInDownline: integer = count(walk recruits where tier == "gold")
}
```

- `walk referrer` is every member reached by following `referrer` one or more times. The member themself is in it only when the chain comes back to them. Its type is `many Member`: a collection like any other, so `count(upline)`, `(upline where tier == "gold")`, and a membership test with `in` all apply.
- `walk referrer until referrer is none` is the nearest-match form. Velle checks the condition at the member themself first, then at each member up the chain, and answers the first at which it holds. A founder has no referrer, so a founder is their own founding referrer. When the condition holds nowhere, the value is `none`, so the type is `one Member?`. Inside the condition, bare names and `this` name the record being looked at.
- `recruits` is an ordinary derived collection, one step down. `walk recruits` follows it every step. The relationship a walk follows may be stored or derived, `one` or `many`.
- `walk recruits for 2 steps` is the same set cut off after two steps: recruits and their recruits. The number is a business fact and part of the meaning.
- `count(walk recruits where tier == "gold")` counts a walk written in place. A walk's set may stand wherever a function takes a collection: in `count`, `sum`, `latest`, `first`, and `exists (...)` ([§10](Reference-10-Predicate-expressions)), with a `where` to keep only some of the records reached. No property has to name the walk first.

A walk may follow a relationship typed with a union of shapes ([§9](Reference-09-Composing-refinements)). An escalation points at what it escalates, an alert or an earlier escalation. This example is not in the example files:

```
shape Alert as act {
    title: text
}

shape Escalation as act {
    source: one Trail
    reason: text
}

shape Trail = Alert or Escalation

shape Chain = Escalation {
    above: many Trail = walk source
    root: one Trail? = walk source until this is Alert
}
```

- `walk source` reaches every escalation up the chain and the alert at its root. An alert has no `source`, so the walk ends there.
- `walk source until this is Alert` answers the root. The condition is asked of each record reached, with `this` naming that record, so it reads what every shape of `Trail` shares and narrows with `is` for the rest ([§10](Reference-10-Predicate-expressions)). `until source is Alert` is refused, since an alert has no `source` to read.

To walk only some of a relationship's records, declare the filtered collection as a derived property and walk that. To keep only some of the records a walk reaches, filter its set: `(walk recruits where tier == "gold")`. Inside a function the same filter needs no brackets of its own: `count(walk recruits where tier == "gold")`.

A walk's set may be read by a constraint. From `examples/batches/batches.velle`, where a batch may be mixed from other batches:

```
    drawnFrom: many PeptideBatch = (PeptideBatch where exists (components where composition == this.origin))
    lineage: many PeptideBatch = walk drawnFrom
```

```
never (PeptideBatch where this in lineage) tolerates contention
```

- `drawnFrom` is the batches one step behind this one: those with a component in this batch's composition.
- `lineage` is every batch behind those, at any remove.
- The constraint says a batch is never in its own lineage. A batch is in its own lineage only when the chain of `drawnFrom` comes back to it, so the constraint refuses the commit that would close that ring. `in` with a collection of records on the right asks whether the record on the left is one of them ([§10](Reference-10-Predicate-expressions)).
- A walk reads every record it can reach, so nothing ties the constraint's read to one key and every commit on the shape takes turns. `tolerates contention` says the business accepts that ([§19, "A read over a whole shape"](Reference-19-Self-referential-folds-and-tolerates#a-read-over-a-whole-shape-tolerates-contention)).

## A property that reads itself

A formula may read the same property on one related record of the same shape, one step away. The compiler accepts that only when it can see the chain of records ends, which it can in two cases.

The step is a stored `one` that may be absent, and a constraint says a record is never its own step:

```
shape Kind as act {
    name: text unique
    parent: one Kind?
    hasLocation: boolean

    locationHolder: one Kind? =
        if hasLocation then this
        else parent?.locationHolder
}

never (Kind where parent == this)
```

- `parent` may be absent, so a kind at the top of the tree ends the chain.
- `locationHolder` reads itself on the parent, one step away.
- The constraint keeps a kind from being its own parent, so the chain cannot come back to its start. The compiler relies on it only while no rule assigns `parent` ([§21](Reference-21-never)).

In the other case the step is `latest` or `first` over the same shape, picking a record strictly earlier by a field fixed at creation. `previous` in [§19](Reference-19-Self-referential-folds-and-tolerates) picks the latest payment with an earlier `receivedOn`, and `streakAfter` reads itself through it; `DuesPayment` in `examples/loyalty/loyalty.velle` is the full example.

In every other case the compiler rejects the property and says why: the step is required, so no record ends the chain; nothing forbids a record being its own step; the step is computed by some other formula; the comparison is not strict, so two records with the same value could pick each other; the property reads itself more than one step away. A walk needs no such proof, so `walk parent until hasLocation` is the plainer spelling for `locationHolder` above.

## What the compiler checks

- The compiler rejects a derived property whose expression makes a type other than the declared one, a condition in a `text`, a `DateTime` in a `Date`, one value in a `many`, and names the type to declare or the type to compute. The four number types are one kind here ([checks.md, F2](checks#f2--type-checking)).
- The compiler rejects a required declaration computed from a value that may be absent: an optional field not tested with `is some`, a `none` branch, a function whose result may be absent, a field declared with `?` read off any record. The message names the `?` to add and the test to write ([checks.md, F2](checks#f2--type-checking)).
- The compiler rejects a required derived or captured property computed through a selection, `first`, `latest`, or `(Shape for expr)`, unless a test shows the selection matches. `yieldKgPerHa: decimal = if harvests is empty then 0.0 else latest(harvests by harvestedOn).yieldKgPerHa` in `examples/peptides/peptides.velle` is accepted, because the `else` branch runs only for a plot with a harvest. Without the test, declare the property with `?`. The message names the selection and the test to write ([§10, "A selection that may match nothing"](Reference-10-Predicate-expressions#a-selection-that-may-match-nothing); [checks.md, F2](checks#f2--type-checking)).
- The compiler rejects a property that states no type when it reads none off the expression, `empty`, `none`, or a function whose result depends on an untyped argument, and two or more untyped properties that take their type from one another ([checks.md, F2](checks#f2--type-checking)).
- The compiler rejects a walk whose relationship is not a member of the shape the walk is written on ([checks.md, F1](checks#f1--name-resolution-and-casing)), or is not a relationship that points back at that shape ([checks.md, F2](checks#f2--type-checking)).
- The compiler rejects an `until` condition over a walk through a union-typed relationship that reads a field only one shape of the union declares; narrow with `is` first ([checks.md, F1](checks#f1--name-resolution-and-casing)).
- The compiler rejects `walk R until P` when `R` is a `many`. Two records at the same distance may both satisfy the condition, and "the nearest" has no single answer. The message says to walk a `one`, or to declare the set with `walk R` and select from it with `first(... by ...)` ([checks.md, F2](checks#f2--type-checking)).
- The compiler rejects `walk R until P` written as a function's collection, as in `count(walk referrer until gold)`. That form names one record, and the message says to write `walk R` there and filter it with `where`.
- The compiler rejects `for 0 steps`, and warns on `for 1 steps`, which is the relationship itself ([checks.md, F2](checks#f2--type-checking); [A2](checks#a2--dead-machinery)).
- The compiler rejects a walk property declared with a type other than the walk's: `many S` for a set, `one S?` for `until` ([checks.md, F2](checks#f2--type-checking)).
- The compiler rejects `x in records` when `x` is a value rather than a record, or a record of another shape ([checks.md, F2](checks#f2--type-checking)).
- A `never` may read, through a walk as through any other read, a field a rule assigns. `never (Kind where this in ancestors)` beside a rule that assigns `parent` turns away the act that would close a ring ([checks.md, V10](checks#v10--never-obligations-and-spend-tracking); `compiler/src/test/kotlin/velle/shapes/WalkTest.kt`).
- The compiler rejects a derived property that reads itself unless the step is one of the two forms under "A property that reads itself", and rejects two or more properties computed from each other. The message names the property, the step, why the compiler cannot see the chain ends, and the spelling that passes, the walk among them ([checks.md, V14](checks#v14--well-foundedness-coarse)).
- The compiler warns when a constraint or a rule reads a walk without `tolerates contention` ([checks.md, A5](checks#a5--contention-width)).

## Related pages

- [§6 Relationships](Reference-06-Relationships), for the relationships a walk follows and derived collections such as `recruits`.
- [§10 Predicate expressions](Reference-10-Predicate-expressions), for what a formula and a walk's condition may contain.
- [§19 Self-referential folds](Reference-19-Self-referential-folds-and-tolerates), for a running value each record derives from its predecessor's, and for `tolerates contention`.
- [§21 `never`](Reference-21-never), for the constraint that reads a walk.
