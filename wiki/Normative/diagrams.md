# Velle Diagrams

The design for generated diagrams — the comprehension artifacts of the
transpile output, alongside the runtime surface and the executable specs
([`testgen.md`](testgen)). Compiling a Velle spec can produce pictures that let an
engineer or a product owner *see* the system: its shapes, its states and what
moves them, what causes what, and what one act's arrival sets in motion. Every
picture is derived from the same resolved model the validator checks.

Generation is opt-in per output module: a `--diagrams` flag on the generate
entry point writes `DIAGRAMS-<System>.md`, one markdown document of Mermaid
fences. Billing opts in — `examples/billing/output/DIAGRAMS-Billing.md` is the
living example of everything described below. Emitters:
`compiler/src/main/kotlin/velle/ClassDiagramGen.kt`, `StateFlowGen.kt`,
`RuleGraphGen.kt`, and `DiagramGen.kt` (sequence diagrams and document
assembly), with the shared commit-kind vocabulary in `Kinds.kt`.

## The projection principle

Three principles anchor the family. The author writes business facts in
intuitive syntax; comprehension is served by artifacts *derived from* the
spec, never by annotations added to it. Generated tests and diagrams are the
same derivation rendered twice — a test scenario can emit its own sequence
diagram, so a product owner reviews as pictures exactly what the test suite
executes as assertions.

The third is the family's own: **every artifact is a deterministic projection
of the one description.** UML's historical failure was never the pictures — it
was that diagrams were a *second*, hand-maintained description of the system,
and a second description drifts: drawn at design time, updated by nobody, and
eventually distrusted precisely because everyone knows nobody maintains it.
Velle removes the second description rather than the pictures. The spec is the
only authored thing; the runtime, the tests, and every diagram are projections
computed from it — same spec in, same artifact out, regenerated at every
compile. A projection cannot drift, and cannot disagree with a sibling
projection, because none of them is maintained; all of them are derived. This
is the Reference's "code is fungible" stance ([§2](Reference-02-Philosophy)) extended to documentation.
Determinism also means a spec edit never leaves a diagram behind: the
regenerated diagrams always show the edited spec, with no human in the loop to
forget to update them. To review the edit itself, compare the two versions of
the spec with `velle.CompareKt` ([Comparing specs](Comparing-specs)). It reads
the same facts the diagrams are drawn from and says what changed in the
spec's own names.

One stance runs through every member: each diagram is **may**-something —
may-fire, may-cause, may-flip. The derivations over-approximate, matching the
runtime's relevance gating: a diagram that omits a possible consequence lies;
one that shows an unreachable branch merely hedges. Where a proof exists the
picture sharpens (a one-way arrow, a pruned edge, an exclusive diamond); where
it doesn't, the picture weakens honestly rather than guessing.

## The class diagram

Shapes and relationships — near-mechanical, with UML's own conventions carrying
what Velle derives:

- One class per shape, acts annotated `<<act>>`, or `<<stored act>>` for a `shape ... as act`;
  refinements annotated `<<refinement>>`, attached to their base with the
  hollow-triangle arrow, each carrying its membership predicate in a note —
  membership is decided by the predicate, instant by instant, not fixed at
  creation. Composed refinements point at their operands with dashed arrows.
- An act declared `by` draws one more association, from the act to the
  actor's base shape, labelled with the bound name and the clause
  (`actor (by LicensedPharmacist)`): who commits it, read off the diagram
  ([Reference §22](Reference-22-Open-unresolved), "The actor").
- `/name` marks a derived property — UML's marker for a derived attribute.
  Derivation expressions stay out of the class boxes (they live in the spec;
  Mermaid also treats parenthesized member lines as methods); the box says
  only that the property is derived. `captured` fields carry "captured at
  entry"; `frozen` clauses render as member lines, and so do visibility
  clauses, record-level ones as lines of their own and field-level ones on
  the field ([Reference §8](Reference-08-Refinements), "Who may see a record").
- Declared relationships are edges labeled with the declaring field and the
  inferred inverse collection where one exists (`invoice (inverse lineItems)`),
  with cardinalities from the declaration (`one` / `many` / optional).
  An unstored act's relationship gets no inverse — the instances are not kept.
- A shape other shapes take with `is` ([Reference §9](Reference-09-Composing-refinements),
  "Sharing a field across shapes") is one class annotated `<<taken>>`, holding
  the properties it declares and the relationships they draw; each taker points
  at it with a dotted hollow-triangle arrow labelled `is`, and lists only what it
  declares itself.
- A union of shapes ([Reference §9](Reference-09-Composing-refinements)) is one
  class annotated `<<union>>`, listing what every operand shares, and each
  operand points at it with a hollow-triangle arrow labelled `or`. A refinement
  over the union is attached to the union's class, as a refinement of one shape
  is attached to that shape. A union of refinements, with no union of shapes
  behind it, is left out.

## State-flow diagrams

A state is membership in a refinement — and memberships overlap (an invoice
can be Issued *and* Overdue *and* Archived at once), so the honest rendering is
not one flat state machine but one small machine per **axis** of membership,
one section per base shape; a refinement over a union of shapes is an axis in
the section of each operand. Refinements share an axis only when the compiler
proves their conditions can never hold for one record, however they are
spelled ([`checks.md` V9](checks#v9--refinement-overlap-and-exhaustiveness)):
`amount <= 100` against `amount > 100`, or `exists X for this` against
`not exists X for this`. Everything else gets its own two-state axis. Where a proof is
missing the diagram gets weaker, never wrong. The author-declared state
partition ([Reference §22](Reference-22-Open-unresolved)) is the future sharpener — it would name the else-state
and turn proved-disjoint axes into declared ones.

Arrow directions are proven, not guessed, from five sources:

- **Monotone `exists` atoms.** `exists X for this` can only be satisfied,
  never unsatisfied, when no rule deletes an X and no rule sets a field the
  test reads. `X for this` and a relationship such as `loans` read the
  reference that says which record an X belongs to, so a rule that gives a
  loan to another member, `loan.member = receiver`, or to none, lets
  `exists Loan for this` stop holding, and the diagram draws that member as
  one that may enter and leave. When no rule does either, a refinement guarded by one
  is a one-way state, a negated one is born-a-member with a one-way exit, and
  a conjunction of a positive and a negated atom is a **once-through chain**:
  never a member → member → out permanently, with the terminal state drawn
  explicitly.
- **Sign-pinned folds.** `never (Payment where amount <= 0)` proves every
  payment amount positive, so `sum(payments, amount)` only grows and `balance`
  only falls — the boundary rejection is what licenses drawing the
  Payment arrow toward Paid and never away. Where the senses conflict, the
  edge honestly says *may flip* and is drawn in both directions. A deleted
  record takes its own contribution away, so it moves a fold the opposite
  way to a new record: a rule deleting a Purchase can only take a member out
  of `Member where count(Purchase) > 0` and can only put one into `Member
  where count(Purchase) < 3`, and it lowers a sum whose field is proven
  positive. A deletion moves a sum both ways when the sign of the field is
  not proven. A new record moves a fold one way when it can only add its own
  contribution: it joins the collection, and it changes nothing the `where`
  or the summed field reads on the records already there. A new Purchase can
  only put a member into `Member where count(Purchase where amount > 50) >
  2`. It moves `Member where count(Purchase where count(Purchase) < 3) > 0`
  both ways, because a third purchase takes every purchase out of the
  `where`. The collection may be a refinement named on its own. With `shape
  LargePurchase = Purchase where amount > 50`, a new Purchase can only put a
  member into `Member where count(LargePurchase) > 0`. A change that cannot
  add a record to the collection, remove one, or move one in or out leaves
  the same records in it. The fold then moves the way the `where` moves on
  each record. A new Voucher can only take a member out of `Member where
  count(Purchase where count(vouchers) < 1) > 0`, because a voucher can only
  take a purchase out of the `where`. A sum is read this way when the change
  leaves the summed field as it was and the sign of the field is proven. A
  `where` the change moves both ways keeps both arrows: a new Voucher moves
  `count(Purchase where count(vouchers) < 1 or count(vouchers) > 2) > 0`
  both ways.
- **Time as a commit kind.** A predicate reading `today` gets a "time passes"
  edge in the direction the clock can move it — `due < today` can only be
  satisfied by time, never unsatisfied.
- **An `exists` over a filtered collection.** Some changes cannot add a
  record to the collection, remove one, or move one in or out by changing the
  reference that puts it there. After such a change the collection holds the
  same records, so the `exists` moves the way its `where` moves on each
  record. The collection is one relationship of the record, such as `loans`,
  or the records of one shape, such as `Loan` or `Loan for this`. Its `where`
  may compare a field with `this`, as `member == this` does, but may not
  read a field of `this`. So `exists (Loan where member == this and dueOn <
  today)` moves as `exists (loans where dueOn < today)` does: time passing can
  only make it hold. In `examples/payments/payments.velle`, `InGracePeriod = Order where
  exists (paymentExtensions where endsOn >= today)` can only stop holding as
  time passes. In `examples/peptides/peptides.velle`, a new
  PhytotoxicityReport can only put a trial into `HaltedTrial`. A new record
  of the collection can only make the `exists` hold when it can only join
  the collection. Its `where`, when it has one, must read nothing the new
  record changes on the records already there. A new record changes no field
  of another record. It changes each count and each test of the records of
  its shape, and the relationship of each record it names. So a new Purchase
  can only put a member into `Member where exists (Purchase where amount >
  50)`, and into `Member where exists (Purchase where count(vouchers) < 1)`,
  which a new Voucher can only take a member out of. A new Purchase moves
  `Member where exists (Purchase where count(Purchase) < 3)` both ways: a
  third purchase takes every purchase out of the `where`. A `where` that
  reads a derived field counting the purchases moves both ways too. A
  collection with several sources, and a source that is a derived list, are
  read the same way, source by source. A new record of any source can only
  make the `exists` hold, the first source as much as the last. In
  `examples/membership/membership.velle`, `MemberWithDisputedCharge = Member
  where exists (tickets as tix, charges as ch where tix.subject ==
  ch.reference)`, and the rule FileTicket creating a Ticket can only put a
  member in, as a new Charge can. A `where` that counts the tickets, such as
  `count(Ticket where subject == ch.reference) < 2`, moves both ways for a
  new Ticket. A source may be a refinement named on its own. With `shape
  LargePurchase = Purchase where amount > 50`, a new Purchase can only put a
  member into `Member where exists (LargePurchase)`. The refinement's own
  condition is read as a `where` is: a new Purchase moves `Member where
  exists (PurchaseAmongFew)` both ways when `shape PurchaseAmongFew =
  Purchase where count(Purchase) < 3`. A deleted record of the
  collection can only make it stop holding: a rule deleting a Purchase can
  only take a member out of `Member where exists (Purchase)`, and a
  `not exists` moves the other way. This is read for a collection with one
  source: the records of one name, a shape others take with `is` and a union
  among them, the records of one shape `for this`, or one relationship of
  the record. Its `where`, when it has one, must read nothing the deletion
  changes on the records that remain. `exists (Purchase where replaces is
  none)`, with `replaces: one Purchase?`, moves both ways when a Purchase is
  deleted, because the deletion turns `replaces` absent on the purchase that
  named the deleted one. So does a `where` that counts or tests the records
  of the deleted shape. A deletion of any other collection, and a change to
  the reference that puts a record in the collection, keep the arrow in both
  directions.
- **The values a rule gives the record it creates.** A rule's creation
  is read for the values it gives the new record's fields. A value is known
  when it is a constant, or `today` or `now` moved by a constant span of
  time. A value is compared only with one on the same clock: `today` with
  `today`, `now` with `now`. A rule that creates a loan with `dueOn: today + 7
  days` makes a loan that is not due before today. That creation cannot make
  `exists (loans where dueOn < today)` hold for the loan's member, so it draws
  no arrow into a refinement that asks for it. Any other value, such as one read from the act, counts as able
  to make the `where` hold. So does every value of a record that arrives as
  an act, since the caller chooses it.
- **The parts that arrive with an act.** An act declared `with` parts
  ([Reference §6, "Inline part creation"](Reference-06-Relationships#inline-part-creation-with))
  lands as one commit that creates the act's record and a record of each
  part, the parts of parts among them. Every diagram, and `velle compare`,
  counts all of them as new records of that one commit. With `shape Member as act {
  name: text } with loans`, the commit of a Member draws the arrow into
  `Branch where exists (loans where title == "late")`, because a loan can
  arrive with the member. The arrow is labelled `commitMember`, the one
  commit. When the member and the loan move the state different ways, the
  arrow says "may flip". A record whose parts can arrive with it does not
  start with none of them: for `Member where not exists (loans)`, the diagram
  says which side a new Member starts on depends on its committed values.
- **A new record and the records already there.** A new record moves the
  condition of a record that was already there only when the condition counts
  or tests the records of the new record's shape. It may name the shape, as
  `exists (Member where name == "late")` does, or read a collection of it, as
  `count(loans) > 2` does. Reading a field through a reference is neither. In
  `Loan where member.name == "late"`, a loan's condition reads the member the
  loan names. A loan names its member when it is created, or when a rule sets
  its `member`. So a new member is named by no loan that already exists. A new
  Member draws no arrow into or out of that refinement, and `velle compare`
  lists no such change. The same holds wherever the condition reads the
  field. In `Branch where exists (loans where member.name == "late")` a new
  Loan draws the arrow, because the condition tests the branch's loans, and a
  new Member draws none. A loan that arrives with its member is a new Loan of
  the member's commit, and is counted as one. A condition can count or test
  records of its own subject's shape. In `Loan where exists (member.loans as
  other where other != this)` a new Loan draws an arrow for the loans already
  there. The running system makes the same test of each new record when it
  decides which conditions to look at again.

Each diagram of one refinement has a title that says what is proven of its
arrows:

- **one-way: entry is permanent.** A record can enter and can never leave. No
  arrow out is drawn.
- **born a member; leaving is permanent.** Every new record starts as a
  member. A record can leave and can never come back. No arrow in is drawn.
- **one-way: leaving is permanent.** A record can leave and can never come
  back, and a new record may start on either side. No arrow in is drawn.
- **once through: enter once, leave once, never again.** A new record starts
  outside, can enter, and can then leave for good.
- **may enter and leave.** Every other refinement. The arrows drawn say which
  ways a record can move.

A title says permanent only when no arrow the other way is drawn. A change
that may move a record either way is drawn "may flip" in both directions, and
the title is then "may enter and leave".

The diagram draws a start arrow when every new record starts on the same
side. When the side depends on the values the record is created with, the
diagram has no start arrow and a note says so: "which side a new Member
starts on depends on its committed values". With `shape Member as act { name: text }
with loans`, a new member may arrive with loans or with none. So `Member
where exists (loans)` is titled "one-way: entry is permanent" and `Member
where not exists (loans)` is titled "one-way: leaving is permanent", each
with that note.

Entry and exit decorate the states: `when X` rules as entry actions, `when
leaving X` as exit actions, `captured` fields as entry captures, `frozen` as a
property of being in the state. An act that is not stored renders as UML's choice
pseudostate — partitions decided once, at the commit, the final state being
the instance's removal — and when the compiler proves that the partition
guards exclude each other and between them cover every act, the
diagram states the totality outright: every commit takes exactly one branch,
[V18](checks#v18--transient-totality-every-act-gets-a-response-coarse) as a picture.

The first build demonstrated that these are analyses, not illustrations: the
once-through classifier noticed that billing's `ArchivedInvoice = exists
ArchiveRequest for this and not exists UnarchiveRequest for this` has a
**terminal** third state — once unarchived, `not exists UnarchiveRequest` is
false forever, so no later ArchiveRequest can ever re-archive the invoice. A
latent spec fact no sequence view could surface, found by the projection.

## The rule graph

The whole system's cause map on one page: a Mermaid flowchart whose nodes are
the acts and the rules, where an edge means "this commit's writes can
change that rule's condition" — the sequence diagrams' may-fire derivation
rendered once, globally, instead of per act. Velle has no control flow, so it
is deliberately *not* a flowchart of steps; the notation is bent to the
semantics:

- **Fan-out is conjunctive, never a choice.** Every outgoing edge whose guard
  holds fires, in no order — so guards ride the edges as labels ("when
  PaidInvoice"), and no diamond is drawn for them. Classic flowcharts only
  have exclusive branching; drawing Velle's fan-out that way would fabricate a
  decision nobody makes.
- **A diamond is a claim of exclusivity, drawn only where proven.** Two places
  qualify: the accept/refuse split a refusal or constraint compiles to (a
  `never` targeting the act and reading only its own stored fields
  becomes a boundary diamond — violated means refused, nothing begins), and a
  partitions of an act that is not stored when their guards are provably exclusive
  (two guards proven to exclude each other and cover every act get a
  yes/no diamond annotated "exactly one branch").
- **Edge style is transaction structure.** Solid fires inside the same
  envelope; dotted crosses a boundary — `after commit`, or armed now and swept
  at the labeled tick.
- **The direction proofs prune impossible edges.** Reusing the state-flow
  analyses: a write that provably moves a condition toward false cannot arm
  the rule (a Payment only lowers `balance`, so no edge from the payment
  envelope to `RemindOverdue` — a payment quiets reminders, never causes
  them), a creation moving a membership toward true cannot fire a `when
  leaving` rule, and a condition provably false at birth drops the birth edge
  (`commitInvoice` is inert — a new invoice wakes no rule, visibly). A record
  a rule creates is read with the values the rule gives it, so a rule that
  creates a loan due seven days from today draws no edge to a rule over loans
  due before today.
- **An edge from a new record carries the rule's guard unless the rule runs
  for every new record.** A commit that creates a record of the shape a rule
  is written over is asked whether the rule's condition holds for the record
  at the moment it is created. There are three answers. When the condition
  is proven to hold, the edge has no guard. In `examples/billing/billing.velle`
  no `ReceiptEmail` names a `Receipt` that is only now being created, so
  every new receipt is an `UnemailedReceipt`, and the edge from `SendReceipt`
  to `EmailReceipt` reads "inserts Receipt" and the timing alone. When the
  condition is proven not to hold, no edge is drawn for the new record. When
  neither is proven, the edge carries the guard. In
  `examples/pharmacy/pharmacy.velle` the shape `Controlled` is
  `Drug where schedule >= 2`, and the committer gives a new drug its
  schedule, so the edge to `SnapshotControlled` ends "when Controlled". An
  edge from an act, from a part that arrives with an act, and from a rule
  that creates the record are all labelled this way.
- **An act's edges cover the parts that arrive with it.** In
  `examples/orders/orders.velle` the act `Order` is declared `with`
  `orderLines`, so the order's commit has an edge to `ReserveStock`, the rule
  over `OrderLine`: each line that arrives runs that rule in the order's
  commit. One edge is drawn to each rule, whichever of the commit's records
  reaches it. An act that is not stored has an edge to each rule written over one of
  its parts.
- **Guard-disarm is a labeled self-loop.** A rule whose own write provably
  moves its own condition toward false gets a self-edge reading "disarms its
  own guard" — the canonical-guard pattern ([Reference §13](Reference-13-Exit-triggers)) made visible as
  negative feedback, for both the after-commit disarm and the
  sweep-with-memory. The self-loop is drawn although the write cannot make
  the rule run. The [comparison of two specs](Comparing-specs) leaves it out
  of the rules a change can cause to run.

Conditions too long for an edge label truncate to their refinement head with
the full predicate in a legend under the fence.

## Sequence diagrams

Velle has no call graph — rules react to commits, nothing calls anything — but
everything a sequence diagram needs is statically derived, and Velle's
semantics map onto notation UML already has for exactly the right distinctions.
One diagram per act, showing the act's **may-fire cascade**:

- **Lifelines** — the committer, the system, each schedule, and any external
  party the cascade involves.
- **The transaction envelope is a frame** — UML's `critical` region means
  "everything in this box is one atomic unit," which is exactly what an
  envelope is: the act's commit, its in-transaction firings, and the
  transaction-end `never` check, standing or falling together. An act
  declared `with` parts shows one `insert` line for the act and one for each
  shape that can arrive with it, such as "insert each OrderLine that arrives
  with the Order". The rules and the checks in the frame are those any of
  these records can reach.
- **A frame lists the constraints its commit can break.** A constraint is
  listed when the frame creates a record of the shape the constraint is
  over, or changes what its condition reads of a record that was already
  there, by the test the state-flow diagram makes. In
  `examples/gallery/gallery.velle`, `never (Comment where target is Post and
  target.author == author)` is listed in the frame of a new Comment. It is
  not listed in the frame of a new Post, because no comment that exists names
  the new post. A constraint over an act that is not stored is listed in the frame of
  that act alone, since the act's record is there in no other commit.
- **`after commit` is an async arrow** — UML's open arrowhead means "the
  sender does not wait for this," which is exactly the declared boundary: the
  arrow leaves the triggering frame and starts a new one, entered only after
  the first is durable.
- **Independent sibling firings are a `par` fragment** — and Velle is the rare
  system where drawing that is *provably honest*: [V16](checks#v16--quiescence-coarse) requires sibling order
  not to matter, so the diagram never has to invent a false sequence.
- **A partition or outcome dispatch is an `alt` fragment**, with the
  refinement predicates as the branch guards.
- **A backstop cadence is a loop on the schedule's lifeline** — "and this
  re-checks every Hourly tick until the guard disarms."

Boundary validation renders ahead of the envelope (a violation is a refusal
and nothing begins), and unresolved conditions stay visible as "when
⟨condition⟩" notes — the diagram says what *may* happen, never what will.

## Three tiers of concreteness

1. **Static, per act** (compile time — built): the may-fire cascade
   from the derived trigger sets, with unresolved conditions left as guards.
   Complete, but branchy for deep cascades.
2. **Example-grounded** (future — rides the `example` construct, [Reference §22](Reference-22-Open-unresolved);
   [`testgen.md`](testgen) phase 3): spec-carried example instances collapse every `alt`,
   diamond, and guard to the branch actually taken — one clean diagram per
   named scenario, generated alongside the test that executes it. Drift
   between "what the picture says" and "what the test asserts" becomes
   structurally impossible, since both render from the same derivation.
3. **Runtime trace** (future — rides the deferred `why`/provenance item): a
   firing record mapped back to source is precisely the data needed to render
   *what actually happened* for one real commit — provenance's most legible
   output form.

## Notation

Notation is presentation, not semantics: the load-bearing content is the
derived structure — frames, arrows, guards. The default target is **Mermaid**:
it renders natively wherever markdown is browsed (GitHub, GitLab, IDE
previews) with no toolchain, its syntax carries the whole mapping above
(`critical` frames, `-)` async arrows, `par`/`alt`/`loop`, statechart choice
pseudostates, flowchart diamonds), and one format covers every family member.
**PlantUML** is the designated opt-in second target where richer frame
labeling, activation bars, and lifeline destruction (a natural rendering for
acts that are not stored — a lifeline that ends at its frame's close *is* `transient
act`) earn the Java dependency. Both being text formats serves the
determinism principle directly: the same spec always draws the same text.

## Limits and future members

- **Time stays symbolic** ("next `Hourly` tick") until the schedule-definition
  construct lands (OQ34) — Velle knows cadence names, not durations, so no
  artifact may imply wall-clock timing.
- **Branch explosion** in deep cascades is real for tier 1; tier 2
  (example-grounded) is the answer, not more compact notation.
- **The contention map** (OQ40, built — `ContentionMapGen.kt`, emitted in
  `DIAGRAMS-<System>.md` after the rule graph) is the family's *between*-envelope
  member: which acts queue on which keys, and where a system-wide queue forms.
  Per act and per schedule-fired rule, it states the derived queue keys
  in business words, marks an unexamined system-wide width ⚠ (the [A5](checks#a5--contention-width) advisory's
  row), and shows a tolerated width as accepted, naming the declaration that
  carries `tolerates contention`.
  A sequence diagram is the *within*-envelope view; together they answer "what
  does this system do when things happen," and neither substitutes for the
  other.
- **UML's timing diagram proper** (state versus a time axis) maps to a
  *different* artifact than cascades: one instance's refinement memberships
  over its lifetime — the episode machinery would render it naturally, but it
  is its own diagram kind, not yet designed.
