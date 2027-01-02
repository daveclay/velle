# 6. Relationships (`one`, `many`)

A relationship is a link between records: an invoice has a customer, a student takes courses. In Velle you declare a relationship once, on the shape that stores the link, and the other side appears on its own. Declaring `customer: one Customer` on `Invoice` gives every `Customer` an `invoices` collection with no declaration at all. The two keywords say how many records the declaring side points at: `one` points at a single record, `many` holds a set of them. This page shows how to declare each kind, what the other side is called, how an act supplies collections and how a rule changes them, how to name the inferred side yourself, and how an act can create a record together with its parts in one commit.

The code on this page comes from `examples/enrollment/enrollment.velle`, `examples/orders/orders.velle`, `examples/gallery/gallery.velle`, and `examples/batches/batches.velle`.

## Declaring a relationship

```
shape Invoice {
    customer: one Customer
}

shape Payment {
    invoice: one Invoice
}
```

Each line declares one relationship from the shape that stores it:

- `Invoice.customer: one Customer` says each invoice points at one customer. Many invoices may point at the same customer, so this is a one-to-many relationship, written from the many side. It is the only way to write one-to-many.
- `Customer` gets a collection called `invoices` without declaring anything. The name is the declaring shape's name, lowercased and with an `s` added. `Payment.invoice` gives `Invoice` a `payments` collection, so `sum(payments, amount)` works on an invoice.
- The inferred side is a view. Rules never assign it, and committers never supply it. Both sides can be traversed in expressions.
- A `one` field declared on a shape that other shapes take with `is` ([§9, "Sharing a field across shapes"](Reference-09-Composing-refinements#sharing-a-field-across-shapes-is)) is one declaration, so it gives its target one collection, named from the taken shape and holding every taker's records. `Contribution.author: one Member` in `examples/gallery/gallery.velle` gives `Member` a `contributions` collection of posts and photos. A taker's own `one` field to the same target is named from the taker, as any field is.

`many` declares a set of links owned by the declaring shape:

```
shape Student as act {
    name: text
    advisor: one Advisor?
    tags: many text
    courses: many Course
}
```

- `courses: many Course` says a student holds a set of courses. Nothing limits how many students hold the same course, so this is many-to-many, with no join shape needed. `Course` gets an inferred `students` collection.
- `tags: many text` is a set of values rather than links. Scalars have no identity to point at, so the shape owns the values. A collection of values that keeps duplicates and order is the same declaration with `tolerates duplication` ([§5, "Collections of values"](Reference-05-Scalars#collections-of-values-many)).
- `advisor: one Advisor?` is an optional link. The `?` means the student may have no advisor.

A `many` set carries no data about each link. If a link needs data of its own, such as when it was made or a grade, write a shape for it with a `one` field to each end. That shape is a business fact, not ceremony.

## A required reference holds its target

How a `one` link is declared says what happens when someone asks to delete the record it points at. There are two answers, and the product owner picks one for each link.

From `examples/moderation/moderation.velle`:

```
shape Listing as act {
    title: text
    seller: one Seller? initially required
    isDraft: boolean initially true
}

shape Payout as act {
    seller: one Seller
    amount: integer
}
```

- `Payout.seller: one Seller` is required, so a payout always has a seller. A required link **holds** the record it points at: a seller cannot be deleted while a payout points at it.
- `Listing.seller: one Seller? initially required` lets go. A listing must name a seller when it is created, and if that seller is later deleted the listing stays, with `seller` reading as absent.
- An optional link, `advisor: one Advisor?`, also lets go, and so does a `many` set: the deleted record leaves the set.
- A required link typed with a union ([§9](Reference-09-Composing-refinements)) holds a record of any shape in the union.

A rule that deletes works within that limit: an act that would leave a required link pointing at a deleted record is turned away. A spec asks whether a record is held with the `is held` test ([§10](Reference-10-Predicate-expressions#testing-presence-emptiness-membership-and-holding-with-is)). [§12, "Deleting a record that others point at"](Reference-12-Assignment#deleting-a-record-that-others-point-at) shows both.

### Rules the compiler enforces

- **A relationship targets a base shape, never a refinement.** `invoice: one Invoice` is allowed. `invoice: one OverdueInvoice` is rejected ([checks.md, F2](checks#f2--type-checking)). A field's type is checked once, when the field is written, but refinement membership changes with later commits that never touched the field. To say "an escalation chains only from an unacknowledged escalation", put a requirement on the act that creates the escalation ([§21](Reference-21-never)).
- **A static union is an allowed target.** A refinement that is only `or` over base shapes, with no `where` anywhere ([§9](Reference-09-Composing-refinements)), has a fixed set of members and may be a target. From `examples/gallery/gallery.velle`, `shape Content = Post or Photo` lets a comment declare `target: one Content`: one role, filled by either kind of record. The one declaration gives `comments` to `Post`, to `Photo`, and to `Content`. A committed reference to a record outside the union is refused at the boundary like any wrong-typed value. A union with a `where` on any operand is rejected as a target. `examples/batches/batches.velle` shows the same idea from the other side: `origin: one Origin` on a shared record, where `Origin` is a union of three shapes that each carry their own data. A shape other shapes take with `is` is an allowed target for the same reason: its records are exactly its takers' ([§9, "Sharing a field across shapes"](Reference-09-Composing-refinements#sharing-a-field-across-shapes-is)).
- **Declare each relationship on one side only.** Writing both `Payment.invoice: one Invoice` and `Invoice.payments: many Payment` is an error, because it could mean two different relationships or two owners of one set ([checks.md, V19](checks#v19--relationship-declaration-coherence)). To name the inferred side yourself, use the derived form under "Renamed and derived collections" below.

## Committing and assigning collections

On an act, `many Course` means the committer names several existing courses by reference, just as `one Course` names one. `many text` on an act means the committer supplies the values. The committer always supplies a `many` field, possibly as the empty set ([checks.md, F4](checks#f4--mapping-totality)). An empty set already means "none", so `many` never takes `?`.

A collection is a set: no order, no duplicates. To order records, name a field to order by ([§10](Reference-10-Predicate-expressions), selectors). A committed collection containing the same reference twice is refused at the boundary. If how many times a link occurs matters, that count is data and belongs on a link shape. A collection of values may instead keep duplicates and order by declaring `tolerates duplication` ([§5](Reference-05-Scalars#collections-of-values-many)).

A rule changes a collection in one of three ways. The rule in every case is that a statement assigns exactly the stored field it names.

**Replace the whole set.** A declared `many` is stored, so a rule can assign it. The set becomes exactly the right-hand side:

```
act SetEnrollment {
    student: one Student
    courses: many Course
}

rule ApplyEnrollmentSet when SetEnrollment {
    this.student.courses = this.courses
}
```

Links removed by the replacement simply disappear. Nothing else changes. Two acts that replace the same set are applied one after the other, and the later one wins, as with any field.

**Add or remove one link.** `+` adds to a declared `many` and `-` removes from it. The right-hand side may be one record or a collection:

```
rule ApplyEnroll when Enroll {
    this.student.courses = this.student.courses + this.course
}

rule ApplyDrop when Drop {
    this.student.courses = this.student.courses - this.course
}
```

Adding a course the student already has, or removing one they do not have, changes nothing.

**Write one field on every member.** The collection side of a one-to-many is inferred, so a rule cannot assign it. To move several invoices to a new customer, write the stored field through the collection:

```
act ReassignInvoices {
    customer: one Customer
    invoices: many Invoice       -- a selector: which children get this parent
}

rule ApplyReassignment when ReassignInvoices {
    this.invoices.customer = this.customer
}
```

- The statement writes `customer` once on each invoice in the act's collection.
- A collection path goes through one `many` and stops. `this.invoices.customer` is allowed. `this.invoices.customer.tier` is not. To write the deeper field, write a rule on the shape that owns it.
- Nothing is removed from the old customer's invoices. The invoices now point elsewhere, so they leave that collection on their own. Removing an invoice from a customer entirely is a separate act on the invoice, setting the pointer elsewhere or to `none` if it is optional.
- The value is worked out once and written on every member. To give each member a value worked out from that member, write the assignment inside a `for each` block through the block's own name ([§14, "Writing a field of each element"](Reference-14-for#writing-a-field-of-each-element)).
- To write only some members, put a filter on the collection in parentheses: `(this.invoices where status == "open").customer = this.customer` writes the open invoices only ([§12, "Writing the members a filter chooses"](Reference-12-Assignment#writing-the-members-a-filter-chooses)).

The compiler rejects assigning an inferred or derived collection, and rejects a path through more than one `many` ([checks.md, V20](checks#v20--collection-assignment-legality)). For the one-writer check, a write through a collection counts as a write to that field on every record of the member shape ([checks.md, V1](checks#v1--one-writer-disjointness)).

**`empty`** is the empty collection and may appear wherever a `many` value is expected: `tags: many text initially empty`, or `courses: empty` inside a `from { ... }` block. There is no way to write a collection of specific records inline. Collections come from the committer, from a traversal such as `this.invoices where OverdueInvoice`, or start `empty`.

## Renamed and derived collections

To give an inferred collection your own name, declare it as a derived `many` property with a formula:

```
shape Person {
    employer: one Company
}

shape Company {
    employees: many Person = (Person where employer == this)
}
```

The `=` makes it a view over the stored side, in the same way `applied: boolean = false` is a derived value and `applied: boolean initially false` is a stored one ([§5](Reference-05-Scalars)). Leave out the `=` and you have declared a second stored side, which the compiler rejects as described above. The diagnostic suggests the `=` form.

You must declare the views yourself when two `one` fields on one shape point at the same target. The inferred name would be ambiguous, so none is inferred:

```
shape Transfer {
    source: one Account
    target: one Account
}

shape Account {
    outgoing: many Transfer = (Transfer where source == this)
    incoming: many Transfer = (Transfer where target == this)
}
```

A derived collection of scalars uses the same form. Like any [derived property](Reference-07-Derived-properties), it is computed when read, never stored, and never assigned.

## Inline part creation (`with`)

Sometimes a record arrives together with its parts: an order and its line items are placed in one act. The lines do not exist yet, so the act cannot refer to them. Instead the act declares, after its body, which parts arrive with it:

```
shape Order as act {
    customer: one Customer
    placedOn: Date
} with orderLines

shape OrderLine {
    order: one Order          -- the one-to-many, declared from the many-of side
    product: one Product
    quantity: integer
}
```

- `OrderLine.order: one Order` declares the one-to-many as usual, which gives `Order` an inferred `orderLines` collection.
- `with orderLines` names that collection. From the one name the compiler knows the part shape, `OrderLine`, and the field that points back at the order, `order`.
- The generated input for the act now carries a list of line values. Each line value has every stored field of `OrderLine` except `order`, which the system fills in. The committer cannot supply a reference to a record that does not exist yet.
- A `many` field on an act still means references. Only `with` makes parts arrive as values.

The order and its lines land as one commit. A rule `when Order` fires once. A rule `when OrderLine` fires once per line, in the order's transaction, so if any line's rule fails the whole order is refused ([§20, "All-or-nothing batches"](Reference-20-State-change-patterns#all-or-nothing-batches)). For something that should happen once per order, write the rule on the order. There is never a moment when the order exists without its lines.

Parts can have their own parts, and an act can declare several part collections. Use a flat list for several collections, and braces when a part has parts of its own:

```
shape Order as act { customer: one Customer, placedOn: Date } with orderLines, shipments

shape Order as act { customer: one Customer, placedOn: Date } with {
    orderLines with { customizations }
    shipments
}
```

Each nested `with` is read against the part's shape the same way. Where no inverse was inferred, as with `Transfer` above, `with` names the declared view, and the view's formula tells the compiler which field is the back-reference: `shape Account as act { ... } with outgoing` fills in `source`.

### Rules the compiler enforces for parts

- A `with` entry must name an inferred inverse, a derived view of the exact form `(P where field == this)`, or a `one` field of the enclosing record (see "A reference supplied by value", below). Any other member is rejected ([checks.md, V22](checks#v22--closure-declaration-legality)).
- A part may point at any record arriving in the same commit, nested or part, through a `one` field (see "A reference to a record arriving elsewhere in the same commit", below). Two new records may not point at each other: no record could then be created first, and the commit is refused.
- Inline parts are not de-duplicated. Two identical line values create two distinct lines, each with its own `id`. The duplicate refusal above applies to references only.
- `with` creates records. It never updates existing ones. To change a record that exists, commit a reference to it and let a rule assign the field ([§12](Reference-12-Assignment)).
- A rule on a part may not write a field of the record it arrived under. Several lines writing one field of one order is a write conflict, and the compiler rejects it ([checks.md, V1](checks#v1--one-writer-disjointness)). Derive the aggregate on the order instead, as `examples/orders/orders.velle` does with `total: integer = sum(orderLines, quantity)`, or write a rule on the order.
- Once committed, the order and its lines are ordinary records. They are updated, frozen, exited, and referenced like any other.
- An act that is not stored may have a `with` clause. Each part's declaration says whether the part is stored (see "An act that is not stored, with its parts" and "Parts that are stored when the act is not", below). Everything that arrives with a stored act is stored.

To require at least one line, write a `never` or a gate refinement over the committed order ([§21](Reference-21-never)). An empty part list is allowed and means no parts. What the generated Kotlin carries for an act, its parts, and the references below is on the [Act API](Act-API) page.

## An act that is not stored, with its parts

An act for prices arrives with the items to price. The shop answers with a quote, and the act itself is not worth keeping ([§4, "Acts that are not stored"](Reference-04-State-and-commits#acts-that-are-not-stored-act)). From `examples/orders/orders.velle`:

```
act PriceRequest {
    customer: one Customer
} with requestedItems

transient shape RequestedItem {
    request: one PriceRequest
    product: one Product
    quantity: integer
}

shape Quote {
    customer: one Customer
    quotedOn: timestamp on create
}

shape QuoteLine {
    quote: one Quote
    product: one Product
    quantity: integer
    unitPrice: integer
}

never (PriceRequest where count(requestedItems) == 0)

rule QuoteRequest when PriceRequest {
    Quote from { customer: customer } as quote
    for each item in requestedItems {
        QuoteLine from { quote: quote, product: item.product, quantity: item.quantity, unitPrice: item.product.unitPrice }
    }
}
```

- `act PriceRequest ... with requestedItems` says that the items arrive with the act. An act is never stored.
- `transient shape RequestedItem` says that the items are not stored either. A plain `shape` here would store them (see the next section). The compiler rejects a `transient shape` that no act carries ([checks.md, V17](checks#v17--transient-isolation)).
- `RequestedItem.request: one PriceRequest` points back at the act. It is allowed because the item arrives with the act, and it gives the act its `requestedItems` collection.
- `never (PriceRequest where count(requestedItems) == 0)` reads the items at the door. An empty act is refused whole.
- `rule QuoteRequest when PriceRequest` fires once, at the commit, and runs over the items with `for each` ([§14](Reference-14-for)). Each quote line copies the product, the quantity, and the product's price at that moment. A later price change does not move a quote, which is why the copy exists.
- When the transaction closes, the act and its items are gone. The quote and its lines remain.

A `transient shape` that arrives with an act is not kept, so everything [§4](Reference-04-State-and-commits#acts-that-are-not-stored-act) says an act that is not stored may not do holds for the part: no shape may hold a relationship to it, its name appears in no expression, and a rule over it fires only at the commit ([checks.md, V17](checks#v17--transient-isolation)). The act owes one answer in every situation, as any act that is not stored does. Its parts owe none.

The parts of one act may come in several shapes. A catalogue update arrives as one list of changes, some listing a product the catalogue did not have and some changing the price of one it has. The two kinds share the SKU, the price, and the reference back to the update through one shape they take with `is` ([§9, "Sharing a field across shapes"](Reference-09-Composing-refinements#sharing-a-field-across-shapes-is)), and the update names the collection that back-reference infers as its one closure edge. From `examples/orders/orders.velle`:

```
act CatalogueUpdate {
    source: text
} with changes

transient shape Change {
    catalogueUpdate: one CatalogueUpdate
    sku: text
    unitPrice: integer
}

transient shape Listing is Change {
    name: text
}

transient shape PriceChange is Change {
    product: one Product
}

shape CatalogueLine {
    source: text
    sku: text
    kind: text
    unitPrice: integer
}

shape PriceRecord {
    product: one Product
    unitPrice: integer
    recordedOn: timestamp on create
}

never (CatalogueUpdate where count(changes) == 0)

rule RecordCatalogue when CatalogueUpdate {
    for each change in changes {
        CatalogueLine from {
            source: this.source,
            sku: change.sku,
            unitPrice: change.unitPrice,
            kind: if change is Listing then "listing" else "price change"
        }
    }
}

rule RecordPriceChange when PriceChange {
    PriceRecord from { product: this.product, unitPrice: this.unitPrice }
}
```

- `Change.catalogueUpdate: one CatalogueUpdate` is declared once, so it gives the update one collection, `changes`, holding every change of either kind, and `with changes` says the changes arrive with the update as values. Each change says which kind it is when it arrives, as a value at a union-typed field does ("A reference supplied by value", above); one that says no kind, or a kind that is not a `Change`, is refused at the door.
- `rule RecordCatalogue when CatalogueUpdate` walks every change through `changes`, reads `change.sku` and `change.unitPrice` without asking which kind the change is, and narrows with `is` where the kind matters.
- `rule RecordPriceChange when PriceChange` fires once per price change, at the update's commit, with that kind's own fields in view.
- When the kinds are better kept apart, the act declares a view over one kind, `listings: many Listing = (Listing where catalogueUpdate == this)`, and names that as the edge instead; the view reads the act's own parts inside its commit, which is allowed for a view on the act or on one of its parts and for nothing durable ([checks.md, V17](checks#v17--transient-isolation), [V22](checks#v22--closure-edge-resolution)).

## Parts that are stored when the act is not

"A supplier's delivery brings lots of stock. We keep the lots. We do not keep the delivery." Declare the part with a plain `shape`, and the part is stored when the act arrives. From `examples/orders/orders.velle`:

```
act StockDelivery {
    supplier: text
} with stockLots

shape StockLot {
    delivery: one StockDelivery
    product: one Product
    quantity: integer
    receivedOn: timestamp on create
}

shape LotSource {
    lot: one StockLot
    supplier: text
}

never (StockDelivery where count(stockLots) == 0)

rule NoteLotSource when StockLot {
    LotSource from { lot: this, supplier: delivery.supplier }
}
```

- `act StockDelivery ... with stockLots` says that the lots arrive with the delivery. The delivery is never stored.
- `shape StockLot` has no `transient` in front of it, so each lot is stored. A rejected delivery stores no lot.
- `StockLot.delivery: one StockDelivery` points back at the act. Velle fills the field in. The field is never stored, because the delivery is gone once it has been handled.
- No rule runs for `StockDelivery` itself. Storing the lots is its whole effect, just as storing the record is the whole effect of a `shape ... as act`.
- `never (StockDelivery where count(stockLots) == 0)` rejects a delivery that brings no lots. Such a delivery would have no effect and leave no trace, so without this line the compiler reports an error ([§4](Reference-04-State-and-commits#acts-that-are-not-stored-act)).
- `rule NoteLotSource when StockLot` fires once for each lot, while the delivery is being handled, so `delivery.supplier` can be read there. Copy what you need later, as this rule does. A field of the act that no rule copies is lost, and the compiler does not say so.

The compiler rejects a read of `delivery` anywhere else: in a refinement or a `never` over `StockLot`, in a rule that runs `after commit` or when a lot is deleted, or through a reference from another record ([checks.md, V37](checks#v37--transient-fields-of-a-stored-act)). To refuse a delivery for what one of its lots says, write the `never` over the act, as in `never (StockDelivery where exists (stockLots where quantity <= 0))`.

A `StockLot` arrives only with a `StockDelivery`. The compiler rejects `shape StockLot as act`, and rejects a second act that names `StockLot` in its `with`, because nothing could fill `delivery` there ([checks.md, V22](checks#v22--closure-declaration-legality)). A rule may create one when the field is declared optional, `delivery: one StockDelivery?`, and the rule gives it `none`.

## When two parts of an act change the same record

An act can carry several parts that each name a stored record, so two of them can name the same one. Velle refuses an act whose changes to one record conflict, such as an act that sets a note to two different texts, or that rewrites a note and also deletes the note. You write nothing for this.

"The customer rewrites some of the notes on an order and drops others, in one act," from `examples/orders/orders.velle`:

```
act ReviseNotes {
    order: one Order
    droppedNotes: many Customization    -- notes already on the order, named and not described
} with rewrittenNotes

transient shape RewrittenNote {
    reviseNotes: one ReviseNotes
    customization: one Customization
    note: text
}

rule RewriteNote when RewrittenNote {
    customization.note = note
}

rule DropNotes when ReviseNotes {
    delete droppedNotes
}
```

- `droppedNotes: many Customization` names notes already on the order. Dropping a note needs nothing but the note, so the act points at each one.
- `with rewrittenNotes` brings a list of changes. Each change carries the new words, so each is a part with fields of its own.
- `rule RewriteNote when RewrittenNote` fires once for each rewritten note.
- `rule DropNotes when ReviseNotes` fires once for the act and deletes every note the act points at.

What happens when two parts, or the act and one of its parts, reach one record:

| What the two do | What happens |
|---|---|
| Two different fields are written | Both are written |
| One field is set to the same value twice | The act is accepted |
| One field is set to two different values | The act is refused |
| Both add to one field or take from it, `item.quantity = item.quantity + quantity` | Both count |
| One sets a field and the other adds to it | The act is refused |
| One deletes the record and the other writes any field of it | The act is refused |
| Both delete the record | The record is deleted once |

The refusal names the record and what each part does:

```
ReviseNotes refused: the act makes conflicting changes to Customization#7.
  RewrittenNote#12 sets note to "plain paper", by rule RewriteNote
  RewrittenNote#13 sets note to "no paper", by rule RewriteNote
```

A rule that watches a record waits until the rules on the act and on all of its parts have made their changes. Suppose an item holds 6, and one act brings two movements, one that takes 3 away and one that adds 10. A rule `when LowItem`, for an item that holds fewer than 5, does not fire, because the item holds 13 when the rule looks.

All of this happens in the act's own transaction. A rule `after commit` runs once the act has been accepted ([§11](Reference-11-rule-when-on)), so there is no act left to refuse.

What the compiler checks:

- The compiler rejects a rule on a part that computes a field of another record in a way that depends on which part comes first, `item.quantity = item.quantity * 2 + quantity`, unless the field is declared with `tolerates reordering` ([checks.md, V8](checks#v8--fold-obligations-and-tolerance-coverage)).
- The compiler rejects a rule on the act or a part whose body reads what a rule on another part writes or creates ([checks.md, V15](checks#v15--confluence-coarse)). The same holds for one rule on a part that reads what it writes for the other parts, such as a count of the records it creates.
- The compiler rejects a rule on a part that runs `after commit` or on a schedule and sets a field of a record that two parts can name, since one of two values would be lost ([checks.md, V15](checks#v15--confluence-coarse)). Let the rule run in the act's transaction. Or declare a key on the part, such as `unique (countStock, item)`, which says that no two parts of one act name the same item ([§21, "Keys"](Reference-21-never#keys)).
- Two rules that fire for the same act, or for the same part, are compared when the spec is compiled, as any two rules are ([checks.md, V1](checks#v1--one-writer-disjointness) and [V23](checks#v23--delete-statement-legality-coarse)).

## A reference supplied by value (`with` naming a `one` field)

A `one` field on an act is a reference, and the committer normally supplies it by naming a record already on the books. Naming the field in `with` lets the committer supply it by value instead: a new record, nested inside the act's input, created in the same commit. Use it when the record and the one it points at are one event in the business.

"A batch of peptide arrives, and where it came from is known with it," from `examples/batches/batches.velle`:

```
shape Fermentation {
    strain: one BacteriaStrain
    run: one FermenterRun
}

shape Composition {
    mixedOn: Date
    drawnMg: decimal = sum(components, amountMg)
}

shape Origin = Fermentation or ExternalOrder or Composition {
    peptideBatches: many PeptideBatch = (PeptideBatch where origin == this)
}

shape PeptideBatch as act {
    peptide: one Peptide
    quantityMg: decimal
    origin: one Origin
} with { origin with { components } }
```

- `origin: one Origin` is an ordinary `one` field. A batch has exactly one origin because a `one` field holds one value.
- `with { origin ... }` names the field. The committer may now supply a new fermentation, order, or composition nested at `origin`, or still name an existing one.
- `origin with { components }` says a composition arriving this way brings its components as parts, in the same commit. The record under `origin` may be any of the three kinds, and `components` applies when it is a composition.
- The nested record is created first, then the batch pointing at it, in one transaction. A rule `when Fermentation` fires once, in the batch's transaction, and a `never` over either record sees both.
- `Fermentation` and the other origins are shapes, not acts. The only way one comes to exist is nested in a batch, so there is never an origin on the books without its batch, and no rule has to say so.

What the compiler checks:

- The compiler rejects a `with` entry naming a `one` field whose target is an act that is not stored, or is not a shape or a static union of shapes ([checks.md, V22](checks#v22--closure-declaration-legality)).
- The compiler rejects a commit that supplies the field both as a reference and as a value, or supplies more than one value, or a value of a shape outside the field's type. These are type-level refusals at the boundary ([Act API](Act-API)).

## A reference to a record arriving elsewhere in the same commit

A part's `one` field may point at another new record in the same commit, in another branch of the act's closure. Nothing is written in Velle for it: the compiler reads from the `with` clause which fields can, and the committer names the other value in the act's input.

"A plate design arrives with its conditions and its containers of wells, and every well names its condition," from the plate-layout spec in `compiler/src/test/kotlin/velle/shapes/ClosureTest.kt`:

```
shape ExperimentDesign as act {
    containerType: one ContainerType
    containerCount: integer
    replicates: integer
} with { containers with { wells }, conditions }

shape Condition { design: one ExperimentDesign, block: integer, value: decimal }
shape Container { design: one ExperimentDesign, replicate: integer, position: integer }
shape Well { container: one Container, position: integer, condition: one Condition }
```

- `conditions` and `containers` are two branches of the design's closure, and `wells` are parts of a container.
- `Well.condition: one Condition` points across the branches. Because a `Condition` arrives in the same closure, the committer may supply this reference as one of the act's own new conditions, or as a condition already on the books.
- The order of the branches in `with` does not matter. The conditions are created before the wells that point at them.
- `Well.container` is the back-reference and is filled in by Velle. `ExperimentDesign.containerType` targets a shape the closure never creates, so it takes a reference to an existing record only.
- A `many` field works the same way. Had the well declared `conditions: many Condition`, each element would be a condition already on the books or one of the act's own new conditions, and the set rule still holds: the same new condition twice is refused.

What the compiler checks:

- The compiler rejects, at the boundary, a reference to a new value that is not among the act's values, one value placed in two places where it would be created, and two new records pointing at each other ([checks.md, V22](checks#v22--closure-declaration-legality); [Act API](Act-API)).

## Related pages

- [§4 State and commits](Reference-04-State-and-commits), for what one commit contains.
- [§5 Scalars](Reference-05-Scalars), for `initially`, `?`, and `id`.
- [§7 Derived properties](Reference-07-Derived-properties), for the `=` form a renamed collection uses.
- [§9 Composing refinements](Reference-09-Composing-refinements), for static unions.
- [§12 Assignment](Reference-12-Assignment), for the one-writer rule and deletion.
- [Act API](Act-API), for what the generated Kotlin input carries.
- [§14 for](Reference-14-for), "Naming the record a statement creates", for a rule creating two linked records.
- [Worked patterns, "An act that names a record by its values"](patterns#an-act-that-names-a-record-by-its-values), for a reference the committer gives as a key or a name rather than as a record.
