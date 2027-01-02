# prover

The module `:prover` is Velle's prover. The module decides whether a Velle condition can ever hold,
by the tableau method, and answers every question Velle's validator asks. The module began as the separate
repository velle-condition-solver, whose history was merged here on 2026-12-27, and took the place of the Z3
proofs on 2026-12-30. The sections below that compare the tableau with Z3 are the history of that work.
`wiki/Implementation/The-prover.md` describes the module for someone working on the compiler.

The module reuses Velle's own parser, Model and runtime through a dependency on `:compiler`. The compiler
finds the module at run time through ServiceLoader (`velle.proof.Provers`), and every project that
runs the compiler carries the module with it.

`loadModel` in `src/main/kotlin/velle/prover/LoadSpec.kt` reads a spec file, parses the text with
`velle.Parser.parse`, and resolves the declarations into a `velle.Model`.

The commands below run from the root of the repository. The program reads paths relative to
`prover/`, so the Velle examples are at `../examples`.

- `./gradlew :prover:test` runs the tests.
- `./gradlew :prover:run --args="../examples/billing/billing.velle"` loads a spec and lists its shapes.
  With no argument, the program loads `../examples/orders/orders.velle`.

## Resolved conditions

The package `velle.prover.conditions` is the first layer of an independent line of thought about
whether a Velle condition can ever hold. The layer reads a `velle.Model` and turns each refinement,
rule, and constraint into a resolved condition. Every name is looked up once and the answer is
stored, so `exists Payment for this`, `exists (Payment where invoice == this)`, `count(payments) > 0`,
and `payments is not empty` all become the same object. Each element of a collection is named by a relative index: the number of collections that
lie between the place that reads the element and the collection that owns the element. Because
the index never depends on the position inside the whole condition, the same set of records is
equal wherever the set appears. Counts against whole numbers become `AtLeast` and `AtMost`, and negation is pushed inward. A part that the
layer cannot read is kept as an unresolved item with its original text. The layer does not reason
about contradiction yet, and the layer does not use Velle's validation or solver code.

`./gradlew :prover:run` prints every resolved condition of `src/test.velle`; pass a spec path to print another.

## Re-anchoring

A reference to a refinement defined elsewhere, such as `invoice is IssuedInvoice`, starts out as a name.
The definition of `IssuedInvoice` is written about its own `this`, so the definition cannot be placed
next to the name as it stands. The class `Expansion` re-anchors the definition: every `this` in the
definition is replaced by the record that the name is applied to, here `this.invoice`, and the result is
stored in a `Defined` node beside the name. Derived properties are treated the same way and become
`DerivedValue` (or `DerivedHolds` for a boolean property). The expansion keeps the name, because a shared
name is the quickest evidence that two conditions mean the same thing, so `RefusedDueChange` and the
negation inside `ApplicableDueChange` expand to equal `Defined` objects. A captured derived property is
left alone, because its value is fixed when the record enters the refinement. A name that is already being
expanded, or that lies deeper than the depth limit (8 by default), stays a plain name, so the expansion
always ends. Each substituted record is shifted by one for every collection that the definition places between
the `this` and the top of the definition, so that the element indices in the record keep pointing at
the same collections. No renumbering is needed afterwards, and the printer shows friendly labels
`#1`, `#2`, ... that it assigns in print order. `Conditions.expanded(condition)`
returns the expanded form, and `./gradlew :prover:run --args="--expand <spec>"` prints every condition expanded.

## The tableau

The package `velle.prover.tableau` decides whether a condition can ever hold. Its question is: "Can one
record meet every one of these conditions?" The class `Tableau` answers by trying to draw a small sketch of the
world in which the condition is true. The sketch is made of placeholder records, such as "an Invoice", "a Payment
of this", and "this.invoice". The tableau never picks a real value for any field. If every attempt to draw the
sketch runs into two requirements that cannot both be true, the condition is contradictory, and the tableau
explains the clash in plain sentences. Pass expanded conditions (`Conditions.expanded`), so that the definition of
each refinement name is in place.

The tableau keeps a label for each placeholder, which lists what must be true of that record. It then applies a
rule to each entry of each label until nothing changes:

- "All of" puts every part into the label.
- "Any of" splits the work into one branch for each part. The tableau tries the branches in order.
- A refinement name adds both the fact "this record is in the refinement" and the refinement's definition. The
  negated name adds the opposite fact and the negated definition. This is how `this.invoice is IssuedInvoice` and
  `not (this.invoice is IssuedInvoice)` meet at the same placeholder and clash.
- "At least n" creates n new placeholders, links them to the record that owns the collection, marks them as
  different from each other, and gives each of them the collection's `where` condition.
- "At most 0" gives every placeholder in the collection the negation of the `where`, including placeholders that
  join the collection later.
- "At most n" decides for each placeholder whether the `where` holds, then, when too many placeholders qualify,
  either reports a clash (if the placeholders are all known to be different) or tries merging two of them.

A field that holds another record is a single link from one placeholder to another, so `this.invoice` always
means the same placeholder. When the field is optional, the tableau first splits the branch in two: one case where the
field is present, and one case where the field is absent. In the absent case there is no placeholder. A requirement
that the absent record is in a refinement clashes, a requirement that the absent record is not in a refinement is
met, a requirement for at least one record in a collection of the absent record clashes, a limit on such a collection
is met, and any other condition that reads through the absent record is kept as a fact that the tableau does not
reason about. A written `mentor is some` or `mentor is none` makes the same decision, so the opposite choice clashes.

A branch closes with a clash when a condition and its opposite are both in one label, when a comparison and its
negated form are both there, when one field must equal two different literals, when `never` is required, when
the comparisons of the branch cannot hold together (see "Linear reasoning about comparisons" below), or when more different records
qualify for a collection than the collection allows.

The answer is one of four verdicts:

- `Contradictory`: every branch clashed. The verdict carries the explanation of the last clash.
- `Possible`: a branch finished, and the branch held only facts that the tableau understands exactly. The verdict carries the sketch.
- `NoClashFound`: a branch finished, but the branch holds facts that the tableau does not understand exactly, such as
  comparisons that involve counts, sums over collections, products of values, or function calls, and unresolved parts. The tableau stores those
  facts, and still uses the comparisons among them to look for clashes, but hidden facts could still make the branch
  impossible. The verdict lists those facts.
- `CouldNotTell`: the search grew past the node limit (200 nodes in a branch by default), past the limit on branches, or past the row limit of the linear reasoning (2000 inequalities by default).

The limits of this version: the tableau does not reason about the content of a text (`contains`, `matches`, `length`), and relates a sum over
a collection to the elements of the collection only through the facts described under "Facts about counts and sums". It does not look at the effects of rules, only at their conditions. Because the tableau never picks values, a
`Possible` verdict says that no clash exists in the structure that the tableau understands, which is weaker
than saying the condition is satisfiable.

### Constraints

A `never`, a `requires`, a key (`unique`), and the role gate in an act header (`shape A as act by Administrator`, which means
`A requires actor to be Administrator`) are all constraints. Each one is resolved into the forbidden configuration: for
`never (X where c)` the configuration is `X where c`, and for `X requires c` the configuration is `X where not c`. The
resolver negates a requirement itself, instead of using the parser's complement, so that `requires bonus > 0` with an
optional `bonus` forbids a record whose bonus is absent.

Velle checks a constraint at the end of a transaction, and every sketch that the tableau builds is a record at rest. The
tableau therefore treats a constraint as a background fact about every record of its shape: for every record of the
constraint's base shape, the forbidden configuration does not hold. Whenever a node of the sketch has that shape (the
subject, a placeholder that was reached through a field, or an element that "at least n" created, including nodes made
later in the branch), the tableau adds the negation of the expanded constraint to the node, with `this` replaced by
the node. A node whose shape is a refinement of the base shape, or shares its only base shape, receives the constraint too,
and a node of any other shape does not. The clash sentences name the constraint, as in "from the constraint 1: never
(Shipment where order is CancelledOrder)", and a `Contradictory` verdict lists the numbers of the constraints that the
clashes named.

Velle decides the conditions about a shape at a moment when every constraint about the shape holds. A constraint on an
act that is not stored is checked once, when the act arrives, and the act is refused when the constraint fails. A constraint on stored records,
which is a constraint over a kept shape, holds at the end of every transaction, including a constraint that reads other records, such as
`never (PickUp where amountPaid < fill.amountDue)`. The map describes those moments, so the map uses every constraint. The
only weaker moment lies between two commits inside one transaction, because a rule may change what a constraint reads, and
the constraint may then be broken until the transaction ends. The class `Tableau` therefore takes the moment at which a record is looked at, as the
argument `moment` of the type `Moment`, and works out from the moment which constraints and proven facts hold. The default is `Moment.AtRest`. The tableau has three
ways to use constraints, and the four moments map onto the three ways:

- `Moment.Anytime` (`anytime` on the command line): the condition on its own, at no particular time. No constraint is used, and the tableau behaves as before.
- `Moment.DuringTransaction` (`during`): between two commits inside a transaction. Only the constraints that no rule can move are used. A constraint is left out when its expanded condition reads something that a rule in the spec writes,
  creates, or deletes. The condition is expanded first, so a refinement that the constraint tests, and a derived value that
  the constraint reads, count through their definitions. A rule moves a constraint when the rule:
  - assigns a field that the constraint reads, whether the constraint reads the field directly, through a path such as
    `fill.amountDue`, as the field that a sum adds up or a `latest` orders by, or as the link that a collection follows. An
    assignment counts the same inside `for each` and `then`, and when it fans out over a collection path, as in
    `this.students.advisor = this.advisor`;
  - creates, or deletes, a record of a shape that the constraint counts, sums, tests with `exists`, or follows a collection to;
  - deletes a record that the constraint reaches through a field of another record.

  Two shapes count as the same when they share a base shape, so a rule that creates a record of a refinement moves a constraint
  about the base shape, and the other way round. The clock does not change inside a transaction, so `now` and `today` move
  nothing. When the tableau cannot tell, the constraint is treated as movable and left out. The write list comes from
  `RuleWrites.kt`, and the test of one constraint from `ConstraintMovement.kt`.
- `Moment.AtRest` (`rest`, the default): a settled state, which is the end of a transaction or the start of a scheduled tick. Every constraint is used.
- `Moment.AtArrival` (`arrival`): an act at the door. The books are at rest, and the refusals of the act itself hold. The tableau treats this moment exactly like
  `Moment.AtRest` today, because the refusals of an act are constraints over the act, and the tableau already uses every constraint at rest. The two moments stay
  separate in the interface so that a caller says which moment the caller means.

The tableau keeps the older names `off`, `between`, and `all` for the three ways inside the code, and prints the words in reports (for example "with constraints set to all"),
but the names are not part of the public interface. The constructor argument `excludedConstraints`, which the refusal checks use to ask what would change if one constraint were missing, is internal too.

A constraint with no single base shape, or with an unresolved part, is never used. `Tableau.skippedConstraints` lists the
constraints that the chosen moment leaves out, each with the reason. A constraint can create nodes (the negation of
`not exists ...` asks for an element, and the element is subject to the same constraint), so the search still ends only
at the node limit; `Tableau.stats` counts the questions in which a branch hit the node limit, and the questions that
ended in `CouldNotTell`. With any constraint in use, the search also checks the comparisons of a branch before the
branch splits, so that a comparison that already clashes does not grow into a chain of new nodes, and the search tries
"the optional record is absent" before "the optional record is present".

A constraint adds facts, and a fact that the tableau does not reason about exactly (a derived value, a count) makes a
`Possible` verdict into `NoClashFound`. A refinement pair that was "partly overlap" can therefore become "not settled"
when constraints are on, even though nothing new is proven impossible.

`--map <spec> --moment anytime` chooses the moment for the map (`anytime`, `during`, `rest`, or `arrival`; the default is `rest`). The older flag `--constraints off|between|all` still works as a second spelling for the first three moments. The refinement map also lists the refinements that no record can be in and the
base shapes that no record can have, because the constraints together forbid every record of the shape.
`./gradlew :prover:run --args="--compare-constraints [spec]"` builds the map at the three moments `Anytime`, `DuringTransaction`, and `AtRest` and writes
`reports/constraints-<spec>.md`, plus `reports/constraints-index.md` when no spec is named. Each report lists every
refinement pair whose classification differs between settings, with the constraints that the proof names, the empty
refinements and shapes, the constraints that were left out, the node-limit counts, and the time.

### Linear reasoning about comparisons

Once a branch has no rule left to apply, and again after every merge of two placeholders, the tableau reads the
comparisons that the branch holds and asks whether the comparisons can all be true. The tableau never picks a number
for a field. Instead, the tableau turns each comparison into linear inequalities and decides whether the inequalities can
hold together. The code is in `Linearizer.kt` (reading a value as a sum of terms), `FourierMotzkin.kt` (the solver), and
`ValueAnalysis.kt` (the comparisons of one branch, the explanations, and the question of what counts as exact).

**Reading a value.** Every value is written as a fixed number plus a sum of terms, each term being a coefficient times an
unknown. An unknown is a stored field, a count, a sum over a collection, `now`, `today`, or a value that the reasoning
cannot look inside, such as a product of two fields. The same field of two merged placeholders is one unknown, because
the merge renames the placeholders before the comparisons are read. The reasoning looks through three kinds of
expression: a derived value is replaced by its definition (so `balance > 0` with `balance = total - paid` reads as
`total - paid > 0`); `+`, `-`, and unary minus join terms; and multiplication by a number written in the condition scales
the terms. Division by a number written in the condition also scales the terms, but only when the quotient needs no rounding
(see "Division is a decimal" below). Every other division, a product of two values that
are not numbers written in the condition, and `%` stay one unknown that the reasoning cannot look inside. A function
call and an unresolved value are not read at all.

Numbers, dates, date-times, and durations are kept apart. A date minus a date is a duration, a date plus or minus a
duration is a date, and any other mixture means that the comparison is not read. Durations and dates are counted in days
(`30 days` is 30, and `12 hours` is one half), and a date is a whole number of days. An amount of money (the extension
type `Money`) is read as a decimal number, with one exception. Velle's `Money` holds whole cents, and money times a decimal
(`price * 0.5`) is rounded to the cent, half to even, so a price of 0.01 gives 0.00. The reasoning therefore reads money times a
whole number (`price * 2`) exactly, but reads money times any other constant as one unknown that is not exact, so that
`price * 0.5 * 2 != price` is no longer called `Contradictory`. The evaluator rounds such a product to the cent in the same way.
A decimal field that is not money is not rounded, and money plus money and money minus money stay exact.

**A duration holds whole seconds.** In Velle's runtime a duration is a count of whole seconds, so no duration lies between 90 seconds and 91 seconds. The reasoning counts durations in days, and each unknown has a step, which is the smallest amount that the unknown's value moves by. A whole number has the step 1. A stored duration field, and a call whose result is a duration and whose duration arguments hold whole seconds, have the step of one second (1/86400 of a day). Inside `FourierMotzkin`, an unknown with a step g is solved as v / g, which is a whole number, and the value that the witness picks is multiplied by g when the witness leaves, so the rest of the reasoning still sees days. The condition `s > 90 seconds and s < 91 seconds` on a duration field `s` is now `Contradictory`, and the explanation says that no whole number of seconds fits between the two limits. A condition such as `s > 90 seconds and s < 92 seconds` is `Possible`, with an example of 91 seconds. The difference of two date-times, and the difference of two times of day, is read as whole seconds as well, because the runtime and Velle's Z3 translation both cut that difference toward zero to whole seconds. The class `MomentDifferences` reads `a - b` as one duration unknown `t` of whole seconds, and adds a background fact that ties `t` to the exact difference `d`: `(d >= 0 and t <= d < t + 1 second) or (d < 0 and t - 1 second < d <= t)`. The condition `a - b > 90 seconds and a - b < 91 seconds` is `Contradictory`, and `a - b >= 90 seconds and a - b < 91 seconds` is `Possible` with an example that the evaluator checks as the runtime computes the value. Each fact splits the branches in two, so a question gets the fact for at most the first 3 distinct differences. A later difference stays an unknown of whole seconds that is not exact, so the later difference never gives a wrong clash and never counts as possible. A date minus a date is whole days and needs no fact. The tests are in `WholeSecondsTest.kt` and `MomentDifferencesTest.kt`.

**Division is a decimal, and the reasoning reads only some quotients.** The runtime divides every pair of numbers as a decimal that is rounded to 16 significant digits, also when both numbers are whole: `3 / 2` is 1.5, and `1 / 3` is 0.3333333333333333. The evaluator divides in the same way, so a quotient is never cut toward zero, and a division by zero makes the evaluation fail, as the runtime does. The linear reasoning reads `x / c`, for a constant `c` that is not zero, as `x` times `1/c` only when `1/c` is a decimal that ends, which holds when `c` has no prime factor except 2 and 5 (for example 2, 4, 5, 0.5, or 8). Then the quotient needs no rounding, so the reading is exact for a whole `x` and for any other `x` alike, and `count == 3 and count / 2 == 1` is `Contradictory`. For any other constant (3, 7, or 0.3) the runtime rounds the quotient, so the quotient is one unknown number that is not whole and not exact, and `n / 3 * 3 != n` stays open, because the runtime gives 0.9999999999999999 for `1 / 3 * 3`. A quotient by something that is not a constant is an unknown in the same way. One limit stays: when `x` has more than about 15 significant digits, the runtime can round even `x / 2` or `x / 4`, and the reading does not claim anything for such a value. Addition and multiplication are exact in the runtime, so division is the only operation that the rounding reaches, and the reasoning assumes no bound on the size of a value. The remainder `%` stays one unknown. The tests are in `DecimalDivisionTest.kt`.

**The inequalities.** A comparison `a <= b` becomes `b - a >= 0`, a comparison `a < b` becomes `b - a > 0`, and `a == b`
becomes both `a - b >= 0` and `b - a >= 0`. Three facts that are not comparisons also become inequalities when the
unknown appears in some comparison: a count is never negative, "at least n" of a collection means that the count of the
collection is at least n, and "at most n" means that the count is at most n.

**Elimination.** The solver uses Fourier-Motzkin elimination with exact fractions. To remove an unknown, the solver
combines every inequality that bounds the unknown from below with every inequality that bounds the unknown from above.
The combination is strict when either part is strict. After each step, the solver scales every inequality into one
standard form and keeps only the strongest of the inequalities that have the same terms. The solver removes the unknown
with the smallest product of lower bounds times upper bounds first. Each inequality remembers which of the original
facts it came from, so a contradiction can be explained. When no unknown is left, each inequality is a statement about
plain numbers, and the facts are contradictory if one of the statements is false. A contradiction over fractions is a
real contradiction. The solver stops when more than 2000 inequalities are alive at once (the `rowCap` of `Tableau`); the
branch is then closed with the reason as a limit, like the node limit, so a question can end as `CouldNotTell`, and never
as a false `Contradictory`.

**Whole numbers.** The elimination itself works over fractions. A field declared `integer`, a count, and a date are whole
numbers, and the solver tightens an inequality whose unknowns are all whole numbers: it scales the inequality to whole
coefficients with no common factor, and then rounds the fixed number, so that `3 * n > 1` becomes `n >= 1`, and
`n > 5` becomes `n >= 6`. A tightened inequality is still true of every whole-number solution, so a contradiction found
with tightening is real. Fractions alone can still pass a system that has no whole-number solution, and the solver does not
guess: after elimination, the solver looks for a witness. Working backwards through the eliminated unknowns, the solver picks
a value inside the bounds that the earlier choices leave (zero if zero fits, a whole number for a whole-number unknown),
and then checks the witness against every original inequality. If no witness is found, the branch ends as
`NoClashFound` and the verdict lists the reason.

**Not equal.** A comparison `a != b` holds on an absent value, so the reasoning uses `!=` only when both sides are
present. The reasoning splits the comparison into `a < b` and `a > b`, and the facts are contradictory when every
combination of choices is. The reasoning splits at most 6 comparisons of this kind in one branch; any beyond the sixth
are not checked, and the branch cannot then be `Possible`.

**Absent values** come first, as before. Velle's logic has two values: an ordered comparison (`<`, `<=`, `>`, `>=`)
holds only when both sides are present, and `==` does not hold between an absent value and a present one, but `!=` does.
Therefore:

- An ordered comparison adds its inequality even when a side is optional, because the comparison can hold only when both
  sides are present. The same comparison also forces both sides to be present (and, for a derived value, the definition).
- An equality adds its inequalities only when one side is known to be present (a literal, a required value, or a value that
  another comparison forces to be present). Two optional values that nothing else forces to be present might both be
  absent, and two absent values are equal, so the tableau does not link them.
- A `!=` takes part in a clash only when both sides are known to be present.
- A value that must be absent (`bonus is none`) clashes with an ordered comparison on the value, and with an equality
  against a present value. A value whose type does not allow an absent value, such as a required field, cannot be made
  absent at all: `code == none` for a required `code` is a contradiction on its own, and the explanation says that the
  field is required. A required field behind an optional link can still be absent, because the link may be absent.
- A negated ordered comparison is rewritten by the resolver, so that the tableau reads the pieces. Because the runtime makes an
  ordered comparison false when a side is absent, `not (a > b)` holds when `a` is absent, or when `b` is absent, or when
  `a <= b`. The resolver writes this as an `or` of the matching "is absent" tests and the opposite comparison, and leaves out the
  test for a side that can never be absent. For a required value, `not (n >= 0)` is simply `n < 0`, as before. A negated `==` or
  `!=` is not rewritten when a side may be absent, because the runtime already treats two absent values as equal and an absent
  value as different from a present one, so no simpler exact form exists. The tableau adds no inequalities for such a comparison
  under a `not`, and the verdict then ends as `NoClashFound`. The rewrite adds up to two more branches for each negated
  comparison. The tests are in `NegatedComparisonTest.kt`.

**Exact comparisons.** A branch is `Possible` only when every comparison is exact and a witness was found. A comparison is
exact when both sides are made only of stored fields, derived values whose definitions are made of stored fields,
literals, `today`, `now`, sums and differences of those, and multiplication by a number written in the condition, and
when an equality does not compare two values that might both be absent. A comparison with a count, a sum over a
collection, a product of two values, a division that the reasoning cannot read, or a derived value that could not be
expanded still feeds the elimination, because a clash found with the comparison is sound, but the comparison stays in the
list of facts that the tableau does not understand exactly: hidden facts, such as how a count relates to the records of
its collection, could still make the branch impossible.

**Explanations.** A clash names the original comparisons that combined, with the part that each one came from. The
solver first drops each fact in turn and keeps the drop when the rest still clash, so the explanation lists a minimal
set of facts. A derived value is printed by its name, and its definition is printed once after the comparisons: "this.paid >=
this.total (from part 1) and this.balance > 0 (from part 2), where this.balance = (this.total - this.paid), cannot hold
together." The common case of one lower limit and one upper limit on a single value has a shorter sentence of its own.

**The cases of an `or`.** When a condition is `Contradictory` and the spec wrote an `or` in the condition, the sentence above would name only the branch that closed last. The verdict therefore also carries a list `cases` of `CaseExplanation` values. Each value has a `label`, which is the text of the part that the branch chose (several parts are joined with a comma), and an `explanation` that says why that case cannot hold. The command line prints the list as "None of the cases can hold:" followed by one line for each case. The list counts only the `or` that the spec wrote, including an `or` that the lowering made from a part of the spec (such as "x is absent, or ..."). An `or` that comes from a constraint, from a background fact (the sign of a product, a unit call), or from the lowering of a built-in function (`abs`, `max`, `min`) adds no label, and the explanation of a case that rests on such a fact names the fact. The list stays empty, and the verdict is printed as before, when the condition has no such `or`, when only one case closed, when a branch closed before any choice, or when there are more than 12 cases. The field `explanation` does not change, because the refusal reports and the maps quote the field in their own sentences. The tests are in `OrCasesTest.kt`.

The limits of the linear reasoning: a count is related to its collection only through "at least n" and "at most n", and a
sum is related to the elements only through the facts described next; two different collections of the same records (a
filtered one and an unfiltered one) are related to each other only through the regions that the section "Regions" describes; texts, words, and booleans
are compared by the equality reasoning of the next section; and times of day are ordered but have no arithmetic.

### Equality reasoning about texts, words, and booleans

The linear reasoning reads numbers, dates, and durations. A comparison of two texts says nothing to the linear reasoning, so `Equalities.kt`
reads the comparisons that the linear reasoning leaves alone. A comparison of two literals is also decided at once.

**Two literals.** `foldLiterals` (in `Negation.kt`) answers a comparison of two written values, and the answer replaces the comparison wherever
conditions are put into normal form, so `"new" == "bad"` becomes a condition that can never hold. The same answer is used when the tableau adds a
comparison to a branch, because a substitution (a rule that writes a literal into a field, for example) can leave two literals side by side. Numbers
are compared by value, durations by length, and two texts or two booleans only for equality. A `none` follows the two-valued logic of Velle: `==` holds
between two absent values and fails between an absent value and a present one, and `!=` holds exactly when `==` does not.

**Comparisons with `none`.** The resolver reads a comparison with the written value `none` as a test of presence: `x == none` becomes "`x` is absent", and `x != none` becomes "`x` is present", with `none` on either side. The comparison `none == none` always holds, and `none != none` never holds. A membership test `x in [a, b]` holds only when `x` is present and equals one of the items, because the runtime makes the test false for an absent `x`, even when the list holds `none`. The list items that are `none` are therefore dropped, and a list with no other item never holds. The test `not (x in [...])` is the opposite, so the test holds when `x` is absent or differs from every item. An ordered comparison with `none` is left as written, and the runtime makes such a comparison false. A presence test on a derived value reads the definition of the value, and when a conditional definition is split so that a branch picks the `none` arm (as in `if note == "x" then this else none`), the test `selfIfX is some` in that branch never holds and `selfIfX is none` always holds, so the branch is decided at once.

**Terms and classes.** A term is a stored text field, a stored field of an enumerated type (`Role is one of "pharmacist", ...`), a stored boolean
field, or a text or boolean literal. For each branch, an equality joins two terms into one class (a union-find), and a disequality is kept in a list.
The same rules about absent values apply as in the linear reasoning: an equality links its sides only when one side is certainly present (and then
both are), and a disequality can clash only when both sides are certainly present, because `!=` holds on an absent value. A comparison under `not`
counts as the opposite comparison once both sides are certainly present. A boolean is never compared with a text, so the two families do not mix.

**Clashes.** A branch closes when one class holds two different literals, when a disequality joins two terms of one class (this covers
`a == b`, `b == c`, `a != c`, and two records that share a key, where the key of a second record is equal to the key of the first and the key is `unique`),
when a class holds a literal that is not a word of the enumerated type of a field, or when the classes that must all differ need more words than the type
has (the two booleans, or the few words of an enumeration, found by a small search). The explanation names the comparisons of a minimal set, after the
set is shrunk by dropping each comparison in turn, as in the linear reasoning.

**Exactness and examples.** A comparison between two such terms is exact when an equality has one side that is certainly present, and a disequality has
a literal side or two sides that are certainly present. A branch whose comparisons are all exact can be `Possible`. The reasoning then picks a value for
each class that has a literal or only a few possible words, and the `ExampleBuilder` uses the choice: equal classes get one value, a class with a literal gets
the literal, a class of an enumeration gets a word that differs from the words of the classes that must differ from it, and every other class gets its own fresh text.
When the classes could be given different words only if an optional value that is not certainly present is present, the branch is not called exact, and the
verdict stays `NoClashFound`. The evaluator confirms the example, and `--cross-check` reports no disagreement.

**What is left out.** The reasoning does not look inside a text: the next section says how a function call and a text test such as
`contains` are read, and the answer is that each is one unknown value whose inside the reasoning does not read. The order of two texts is not read, and
records are compared by merging nodes, not by this reasoning.

### Function calls and text tests are one unknown each

The tableau does not know what any function does. A call such as `length(code)`, `number(code)`, `lowercase(code)`, or `weeks(closed - opened)` is
therefore one unknown value, and the tableau keeps only the one fact that Velle promises about every function: a function is a pure function of its
arguments (`velle/ext/VelleFunction.kt`), so two calls with the same name and the same arguments give the same value. The calls are looked up by their
resolved value, as a product of two fields is, and the lookup happens after the branch has merged the nodes that are one record. Two mentions of
`length(first.code)` and `length(second.code)` are therefore one unknown when the branch knows that `first` and `second` are one record. This reading is
stronger than the reading of the SMT solver in Velle, which keys the unknown by the written form and does not follow that two records are one.

**Where the unknown goes.** A call whose result is a number, an amount of money, a date, a date-time, a time of day, or a duration becomes an atom of the linear
reasoning, so `length(code) > 3 and length(code) < 2` clashes and `number(code) > 3 and number(code) < 2` clashes. The atom counts as a whole number
only when the type of the result is `integer` or `long` and every number that the call takes is a whole number as well. A call whose result is a text, a
boolean, a word of a declared type, or another value without an order becomes a term of the equality reasoning, so `tier(t) == "gold"` and
`tier(t) == "silver"` clash, and so does a word that is not one of the words of the type.

**A verdict that rests on a call is never `Possible`.** The tableau does not know that `lowercase` gives a lowercase text, so `lowercase(code) == "A"` is
not settled: the verdict is `NoClashFound`, as in Velle's SMT reading. Every comparison that reads a call is reported as not reasoned about exactly, in the
linear reasoning (the atom is not exact), in the equality reasoning (`exactness` answers no for a call), and in the check that treats a comparison with
a boolean literal as exact (`Tableau.isOpaque` skips that shortcut for a call).

**Presence.** The runtime makes the result of a call absent when any argument is absent, and otherwise runs the function. A function may also give an absent
result for present arguments: the readers of a text (`number`, `date`, the reader of a word type) do so, and so does any signature that says
`optionalResult`. The tableau follows the same rules. A call may be absent when an argument may be absent or when the matched signature may give an absent
result (`mayBeAbsent` in `Negation.kt`). When a branch knows that a call is present, the branch knows that every argument is present too, so
`length(note) > 3 and note is none` clashes.

**`abs`, `max`, and `min` are the exception.** The class `Lowering` writes a call of Velle's `abs`, `max`, or `min` over ordered values (numbers, amounts of money, dates, date-times, times of day, and durations) as a conditional value before the split described in "Three more forms of expression", so that no call remains and the comparison is exact. The call `abs(x)` becomes `if x >= 0 then x else if x < 0 then 0 - x else none`, and `max(a, b)` becomes `if a >= b then a else if b > a then b else none`. The call `min(a, b)` uses `<=` and `<` in the same way. The first value wins a tie, as in Velle, and a call of three or more values is folded from the left, so `max(a, b, c)` is `max(max(a, b), c)`. The last arm, `none`, keeps the rule of the runtime that the result is absent when any argument is absent. When every argument is certainly present, the lowering leaves the arm out. When the arm stays, a branch may read `none`, and the lowering decides such a comparison at once: an ordered comparison with an absent side is false, `x == none` and `x != none` are tests of presence, and arithmetic over `none` is absent. No spec can give a function the name of a builtin (Velle reports error E1), so the name `max` always means the builtin. A call of `max` or `min` over one `many` of values, a call over texts, and a call whose types the resolver could not work out stay as unknown values, as described above. The tests are in `ExtremeCallsTest.kt`. The proof of facts from the rules, described in "Facts proven from the rules", used to rewrite `max` and `min` in its own code (`SplitMaxMin`, which gave `b` when `a` was absent); the proof now sends its conditions through the same lowering, so that one rewrite is left.

**The unit functions `weeks`, `days`, `hours`, `minutes`, `seconds`, and the `...Started` forms are read exactly too.** Each of these builtins takes a duration and gives a whole number, and no spec can give a function such as `weeks` its own meaning. The class `UnitCalls` reads each call as a whole-number unknown `w`, and adds one background fact for each distinct call that a question reads outside the `where` of a collection. The fact is a part of the question of its own, so a `not` in the question never reaches the fact. With `d` the duration counted in days and U the length of the unit in days, the fact for `weeks`, `days`, `hours`, `minutes`, and `seconds` says that `w` is the whole number of units in `d`, and that the part of a unit that is left over is dropped toward zero: `(d >= 0 and U*w <= d < U*w + U) or (d < 0 and U*w - U < d <= U*w)`. The fact for `weeksStarted`, `daysStarted`, `hoursStarted`, and `minutesStarted` says that a part of a unit counts as one more unit away from zero: `(d > 0 and U*w - U < d <= U*w) or (d == 0 and w == 0) or (d < 0 and U*w <= d < U*w + U)`. When the duration may be absent, the fact has a third choice, in which the duration and the call are both absent, so that an absent duration never gives a false clash. A call that carries its fact is exact, so a verdict that rests on the call may be `Possible`, and the evaluator checks the example by running the call through Velle's function. A duration holds whole seconds at runtime. The reasoning knows that for a stored duration field and for the difference of two date-times, so the reasoning never picks a part of a second for the duration that a unit call takes. A call inside the `where` of a collection stays one unknown value, as described above. The tests are in `UnitCallsTest.kt`. The condition `weeks(closedOn - openedOn) > 2 and closedOn - openedOn < 7 days` in `examples/z3-parity/number-functions.velle` is now `Contradictory`.

**The sign of a product is known.** A product `a * b` of two numbers that are not constants was already read as one unknown number `p`, but nothing was known about the sign of `p`, so `quantity >= 0 and price >= 0 and quantity * price < 0` stayed open. The class `ProductSigns` now adds one background fact for each distinct product that a question reads outside the `where` of a collection. The fact is a part of the question of its own, so a `not` in the question never reaches the fact. The fact splits the values of the two factors into five cases, and exactly one case holds: both factors above zero and `p` above zero; both below zero and `p` above zero; the first above and the second below zero and `p` below zero; the first below and the second above zero and `p` below zero; and at least one factor equal to zero and `p` equal to zero. Because the cases leave no gap, a factor that equals zero forces the product to equal zero, which is why `quantity * quantity < 0` is `Contradictory`. When a factor may be absent, the fact has a sixth case, in which a factor is absent and the product is absent, so that an absent factor never gives a false clash. Each fact multiplies the branches by up to five, so a question gets the fact for at most the first three distinct products that the question reads, and later products stay plain unknowns. A product with a constant is already linear and gets no fact, and only products of integers, decimals, and money are read. The product stays an unknown that is not exact, so the fact can close a branch but never makes a verdict `Possible`. The tests are in `ProductSignTest.kt`. The conditions `NegProduct` and `SquareNeg` in `examples/z3-parity/arithmetic-forms.velle` are now `Contradictory`.

**The reading function of a type declared by its words is read exactly too.** A spec such as `Tier is one of "gold", "silver"` gives Velle a function `tier(text)`. The runtime gives the text back when the text is exactly one of the words, and gives nothing otherwise, so an absent text gives an absent result. The class `ConditionResolver` finds this function by what Velle resolves the call to (an `EnumReader`), not by the name alone, and writes the call as the conditional value `if text in ["gold", "silver"] then text else none`. The later steps then treat the call like any other conditional value: `Lowering` splits the comparison that reads the value into two cases, and the equality reasoning compares the text with the words as it compares any two texts. The word-typed field and the quoted word are both held as text, so the two kinds of value meet without a conversion. With this reading, `tier(tierText) == "gold" and tierText == "silver"` in `examples/z3-parity/word-reader.velle` is now `Contradictory`, and `tier(tierText) == "gold" and tierText == "gold"` is `Possible`. A call inside the `where` of a collection is read the same way when the lowering reaches the `where`, and otherwise stays one unknown value. The tests are in `WordReaderTest.kt`. The lowering also decides a comparison of the literal `none` with a quoted word at once: the two are never equal.

**The pieces of a text are read too.** The tests `contains`, `starts with`, and `ends with` with a literal on the right, a text written with pieces such as `"${prefix}-1"`, and `is empty` on a text are read by `TextRequirements.kt`, which works beside the equality reasoning. For each text (all the values that the branch knows to be one text), the step keeps the pieces that the text must start with, end with, and contain, which come from tests that hold. The step also keeps the pieces that the text must not start with, end with, or contain, which come from tests under a `not`. In the same way the step keeps whether the text must be blank, and the literal that the text equals, if the branch says so. A text written with pieces that is the same text as another adds requirements to that text: a literal run at the start is a prefix, a literal run at the end is a suffix, and every literal run is a part. The runtime makes a text with pieces absent when any piece is absent, so the joined text is a call that is absent when any piece is absent, and the requirements apply only when the equality makes the joined text present. The step reports a clash in four cases: two prefixes (or two suffixes) that the text must have when neither piece starts (or ends) the other; a piece that the text must have and a piece that the text must not have, when the first piece starts with, ends with, or contains the second piece as the forbidden kind says; a literal that the text equals and that fails a requirement or meets a forbidden piece; and a text that must be blank and that must also have a piece with a character that is not whitespace. `x is empty` on a text now reads as "x is absent, or x is blank", which is the rule of the runtime, and a text that cannot be absent has only the second case. Blank means nothing but whitespace, so a blank text may hold a space, and `code is empty and code contains " "` does not clash. A forbidden piece clashes only with a text that is certainly present, because the runtime makes a test under a `not` true for an absent text. The reasoning reads literal pieces only. It does not read a length, a change of case, or a pattern, so `lowercase(code) == "A"` and a `matches` test with a different pattern stay unread, as before. The step never makes a verdict `Possible`: a comparison that reads a text test is still not read exactly, so a branch without a clash ends as `NoClashFound`. The tests are in `TextRequirementsTest.kt`. The shapes `Prefix`, `Holds`, `BlankAndAB`, `BlankAndContains`, `JoinedOdd`, `JoinedStarts`, and `EndsOdd` in `examples/z3-parity` are now `Contradictory`.

**Text tests.** The five text tests `contains`, `starts with`, `ends with`, `matches`, and `like` are pure boolean functions of their two operands. The
resolver writes each test as `Compare(EQ, Call("operator <op>", [left, right], Bool), true)`. The name of the call starts with `operator ` and holds a space, so no Velle
function can have the name. The runtime reads the test as false when an operand is absent, which is the reading of a call that is absent in a comparison with `true`.
A test and its negation therefore clash when both operands are certainly present, and `not (note matches "x") and note is none` does not clash, because an
absent `note` makes the test false and the negation true. A boolean function used directly as a condition (`where isValid(code)`) is read in the same way. A
test whose operand the resolver cannot read stays unresolved, as before: a pattern written with pieces (`"^${prefix}-${p}$"`). The test `contains` on a `many` of
plain texts is read by the next paragraph. The printer writes the call back as the test, such as `code starts with "AB"`.

**A `many` of plain texts is read for `is empty` and `contains` (`tableau/ManyValues.kt`).** Take a field `tags: many text`. The runtime reads `tags is empty` as "the collection holds no word", and `tags contains "x"` as "some word of the collection equals the text" (`evalIs` and the `contains` case of `evalBinary` in Velle's Evaluator). The resolver now follows a path that ends in such a field, only for these two tests and only for a collection of texts that the record stores itself. The first test becomes the call `operator is empty` over the field, and the second test is the text test that already existed, with the field as the left operand. Each of the two calls is one yes-or-no unknown about one field of one record. The tableau knows that a collection which holds a word is not empty, so `tags is empty and tags contains "x"` is `Contradictory`, and a test that must hold and must not hold clashes through the equality reasoning, as any other test does. A word that comes from another field (`tags contains name`), a collection of anything but texts, and a collection reached through a link stay unread, and the verdict stays `NoClashFound`, as before. Because the tableau now reads these tests exactly, a branch without a clash is `Possible` with a checked example. The class `ExampleBuilder` gives each such field the words that the branch needs: every word that the branch says the field holds, and one fresh word (`"text 1"`) when the branch says only that the field is not empty. A field that no test of the branch reads stays unset in the example, as before. The evaluator reads the field as a list of words and decides both tests as the runtime does. In `enrollment.velle`, the refinements `Untagged` and `Honors` now show the examples `tags=[]` and `tags=["honors"]`, and the exclusive pair `Untagged` and `Honors` is `Contradictory`, where Velle says "not proven". The tests are in `ManyValuesTest.kt`.

**A time of day beside a text is read as a time of day (`startsAt < "09:00"`).** Velle reads a text constant beside a value of another type through the reader that the type declares (`unify` in the runtime Evaluator, and `readBeside` in the translation to Z3). The reader of the type `time` is `LocalTime.parse`, so `"09:00"` beside a time is 09:00, and `"09:01:30"` and `"09:00:30.5"` are read too. A text that the reader refuses is rejected by Velle's validator (check F2) before any spec runs, and the translation to Z3 would read such a comparison as an unknown value. The tableau does the same: `ConditionResolver` rewrites a plain text beside a time into a literal of the kind `time` only when `LocalTime.parse` accepts the text, and otherwise leaves the text, so that the comparison stays unread and the verdict stays `NoClashFound`. The linear reasoning counts a time of day as a fraction of one day, exactly to the nanosecond, so 09:00 is 3/8. The linear reasoning also adds, for every time that a question reads, the fact that the time is from 00:00 up to, and not including, 24:00, as Velle's translation does, so `endsAt < "00:00"` is `Contradictory`, and `startsAt < "09:00" and startsAt > "10:00"` is `Contradictory`. The evaluator reads the same literal with the same reader, and the display of a time now rounds to the nanosecond in place of cutting to the second. In `enrollment.velle`, the refinement `EarlyCourse` now shows an example. The tests are in `TimeOfDayTextTest.kt`. A text beside a date (`issued < "2026-01-01"`) is not read this way yet.

**The evaluator.** The evaluator that checks examples runs a call through Velle's own function, so that the two cannot disagree. The evaluator looks up the
function in the model's function scope, matches the signature with the model's function resolver as the runtime does, turns the values of the example into the
Kotlin values that the signature takes, runs the body of the signature, and turns the result back. An absent argument gives an absent result without running
the body. A function that needs the zone of the system, a value of an extension type other than `Money` and the words of a declared type, a record, or a
collection makes the evaluator say that the evaluator cannot decide. The text tests follow `textOperator` in Velle's evaluator: the tests are exact and
case-sensitive, `matches` needs a match of the whole text, `like` uses `%`, `_`, and the backslash, and `contains` on a `many` of values is membership. The
rules of `like` are a copy of Velle's private `likePattern`, because Velle does not make the function public.

### Facts about counts and sums

The code is in `CollectionFacts.kt`, and the file is the one place where the tableau relates a count or a sum to the
records of a collection. A collection is identified by its structure, so two atoms over equal collections talk about the
same records. For each count that appears, the tableau adds the facts that the count is never negative and meets the "at
least n" and "at most n" conditions of the branch. For each sum `S = sum(c, f)` that appears, the tableau adds facts that
come from limits on the field `f` of the elements.

**Finding the limits.** The class `CollectionBounds` asks the tableau small side questions: "can a record of the element
shape, that meets the parts of the collection's `where` that read only the record's own fields, have `f <= v`?" When the
answer is `Contradictory`, every element counted by the sum has `f > v`. The question has four forms (`f <= v` for a strict
lower limit, `f < v` for a lower limit that may be met, and the two mirrored forms for upper limits). The numbers `v` are zero and
the number literals that the constraints about the element shape, and the filter parts, compare with `f`. Whatever constraints
the tableau uses (chosen by its `Moment`) also apply to the record in the side question, so a lower limit that comes from
`never (Payment where amount <= 0)` exists at `AtRest`, and at `DuringTransaction` when no rule assigns `Payment.amount`, and not at `Anytime`, while a lower limit that comes from
a filter part such as `payments where amount > 0` exists under every moment. Leaving out a filter part that reads other records only
makes the side question easier to answer "yes", so a `Contradictory` answer stays true for the real collection. The answers are
remembered for each element shape, set of filter parts, and field. A side question that itself reads a sum would need more side
questions, so while one side question is being answered no other is asked, and the nested sum gets no limits: the chain ends, and
the facts are weaker but never false. `Tableau.stats.sideQuestions` counts the side questions.

**Absent values.** An element whose field `f` is absent adds nothing to the sum. Neither the parser nor the Model says what
`sum` does with an absent value, so this reading is an assumption of the tableau. When a limit was found for an optional
field and the side questions cannot show that the field is present, a positive lower limit is replaced by zero (and a
negative upper limit by zero), because an element without the field adds zero.

**The facts.** With the lower limit `lo` and the upper limit `hi`, the tableau adds `S >= lo * count(c)` and
`S <= hi * count(c)`, where `count(c)` is the count atom of the same collection (made when no comparison mentions the count).
The facts are never strict, even when the limit is strict, because an empty collection adds up to exactly zero. Together the two
facts say that an empty collection adds up to zero, so `count(payments) == 0` with `sum(payments, amount) > 0` is a clash when
both limits are known. Strictness comes from the elements that the sketch holds: when the branch has `n` records that are
known to be members of the collection (they meet the `where`), and that are known to be different from each other, for
example the records that an "at least n" rule made, the tableau also adds `S - f(e_1) - ... - f(e_n) >= lo * (count - n)`
and the matching upper fact. The comparisons that the branch holds about each `f(e_i)`, such as `f > 0` from a constraint, then
turn the result strict, so `count(payments) >= 1` with `sum(payments, amount) <= 0` is a clash when every amount must be above zero.
The element facts are added only when the field is certainly present.

**Examples make sums possible.** The facts alone only strengthen `Contradictory` answers. A branch that reads a count or a sum
becomes `Possible` only through the closing step that the next section describes.

The section "Regions" below describes the facts that relate two collections of the same records, such as `count(c where p) <=
count(c)`. `CollectionFacts.addTo` asks the regions for those facts after the facts of this section.

`Tableau` takes the parameter `useSumFacts` (true by default) so that the behaviour without the sum facts can be compared.

`./gradlew :prover:run --args="--check <spec>"` asks the tableau about every refinement and every rule of a spec, and
prints the verdict, with the explanation or the sketch, for each.

#### The constraints that `--check` assumes: chosen by the moment of each use

With no flag, `--check` does not use one moment for the whole spec. The command asks each question at the moment where the
condition is used, and the header line of the report says "with constraints chosen by the moment of each use". The class `CheckByMoment` holds the
rule and returns typed answers (`CheckedItem`, `MomentVerdict`, and `UseSite`). The enum `UseSite` names the place where a condition is used, and each place maps onto a `Moment`.

| the condition is | the place (`UseSite`) | the moment | the constraints assumed |
|---|---|---|---|
| the definition of a refinement | `Definition` | `Anytime` | none |
| the trigger of a rule that fires on a commit | `Commit` | `DuringTransaction` | the constraints that no rule can move |
| the same, when the input sets the rule off directly (the test that `--refusals` uses) | `Arrival` | `AtArrival` | every constraint |
| the trigger of a rule behind `after commit` | `AfterCommit` | `AtRest` | every constraint |
| the trigger of a rule on a schedule | `Tick` | `AtRest` | every constraint |

A rule that names both a commit and a schedule is reported at the weaker of its moments. A scheduled rule whose condition can never hold at the
tick gets one more line, which starts with "finding:" and names the constraint that rules the condition out. A tick starts from a state at rest, so
a condition that a `never` forbids can never be true when the tick arrives, even though the same condition can be true for a moment inside a
transaction. The refinement map, the refusal checks, and the guard question keep the moments that they had.

The flag `--moment anytime|during|rest|arrival` overrides every place, for experiments: with the flag, `--check` asks every question at the chosen
moment, adds no finding, and prints the report as before, apart from the header line. The older flag `--constraints off|between|all` still works and gives the same result as `--moment anytime|during|rest`. The measurement of the change on every example spec is in
[notes/constraints-by-moment.md](notes/constraints-by-moment.md).

### Regions

The code is in `Regions.kt`, and `CollectionFacts.addTo` calls the code after the facts of the previous section. The design
and the reasons for the design are in `notes/filtered-collections.md`.

**The idea.** Take the records that one collection source leads to, for example every `Fill` related to one `Prescription`, or
every record of one shape. A branch may count or sum those records under several filters at once: `count(fills where
ConsumingFill)`, `count(fills where fillNumber <= this.fillNumber)`, and `count(fills)`. The tableau groups the count atoms, the
sum atoms, and the "at least n" and "at most n" entries of the branch by the source of the collection, and ignores the filter
when the tableau groups them. The source is read through the merges of the branch, so two spellings of the same related record
land in the same group. Inside one group, the tableau collects the distinct filters (an unfiltered collection has no filter).
With `k` distinct filters, every record of the source falls into one of `2^k` regions, one for each way of meeting some of the
filters and failing the others.

**The unknowns and the facts.** Each region gets a count that is a whole number and is not negative. A count over the records is
the total of the regions that meet the filter of the count, and the count with no filter is the total of all the regions. An
"at least n" or "at most n" entry limits the total of the regions inside its filter in the same way. Fourier–Motzkin elimination
then removes the region unknowns and leaves the facts between the counts that the comparisons read. The subset fact `count(c
where p) <= count(c)`, the partition fact `count(c where p) + count(c where not p) == count(c)`, and the fact about three filters
that never overlap all follow without a special rule for each.

**Empty regions.** A region is empty when no record of the element shape can meet its combination of filters. The tableau
shows that in two ways. First, when one filter repeats every part of another filter, a record that meets the first filter and fails
the second cannot exist. Second, the tableau asks a side question, through the same `CollectionBounds` machinery that finds limits
for sums, about one record of the element shape that meets the combination, under the constraints that are in use. The question
uses only the parts of each filter that read the element and the records that the element leads to (its fields, its own
collections, and the refinements that the element is tested against). A part that reads an outer record (the record that the
collection belongs to, an outer element, or `this` of an enclosing question) is left out. Leaving a part out only makes the
question easier to answer "yes", so an answer of `Contradictory` is a sound proof that the region is empty. The negation of a
filter is used only when every part of the filter is readable, because a record that fails a part that was left out may still meet
every part that was kept. The answers are remembered for each element shape and each set of parts, and the same guard that stops
nested side questions for sums stops nested side questions for regions. One main question may ask at most 400 region side
questions; when the number runs out, the regions that are left stay unconstrained, which is sound. A region that is shown empty has
no unknown of its own: the rows that would have counted the region name the fact "this region is empty" as part of their origin,
so an explanation of a clash that used such a row names the fact and the constraints behind the fact.

**Sums.** Each region also gets a total for each summed field. The total of the region is limited by the number of records in
the region times the limits that a side question proves for the records of the region, found with the same bound search that
the previous section describes, but asked about the region instead of the whole collection. A sum over the records is the total of
the sums of the regions inside its filter. So `sum(c where p, f) <= sum(c, f)` follows when `f` is never negative for the records
that fail `p`, and the fact is not provable when a record outside the filter may have a negative `f`. A region that has no limit
on one side could still hold a total while the region holds no record, so the elimination is asked directly: for each such region,
the tableau checks whether the other facts allow even one record in the region. When the facts allow none, the total of the region
is zero, and the new fact lists the facts that were used as its origin. The check reads only the rows that share an unknown with
the region, and the check never splits a `!=`.

**Records that the branch already holds.** The sketch may already hold records that are certainly in the collection: records that
an "at least n" rule made, and records of the element shape whose relationship field points at the owner of the collection. The
subject of a question counts too, when the subject is such a record, as in pharmacy's `Fill requires fillNumber == count(prescription.fills
where fillNumber <= this.fillNumber)`. For each such record, the tableau finds the regions that agree with what the branch has
decided about the record's filters. A filter is decided to hold when the branch holds the filter on the record, decided to fail when the
branch holds the negation, and decided to hold when the filter compares a present value with itself (the record is `this`, so
`x.fillNumber <= this.fillNumber` holds). The tableau never splits the branch to decide a filter, so an open filter allows both
sides. For a set `S` of regions, the total of the regions in `S` is at least the number of records that are known to be different
from each other and whose own regions all lie in `S`. The tableau adds that fact for the set of each record and for the union of
two such sets. These facts make `count(owner.items where seq <= this.seq) >= 1` for an item that counts itself.

**The cap.** A group with more than six distinct filters would need more than 64 regions. Such a group gets only the pairwise
facts instead: `count(c where p) <= count(c)` for each filter, and the matching sum fact when every record has a field that is not
negative (or not positive), with the explanation "every record in the filtered collection is in the whole collection".
`Tableau.stats.regions` counts the groups, the largest number of filters, the side questions, the regions shown empty, the
groups over the cap, and the times that the elimination went past the row limit with the region facts. In the last case, the branch
is checked again without the region facts, which is sound, so the region facts never turn an answer into "limit reached".

**What the facts do not do.** Every region fact is true of every real set of records, so the facts only remove branches that cannot
hold. The facts never make a branch possible, and a closed branch (which states every count and sum exactly) does not use them.
The "possible" side stays with the closing step.

### Closing the collections and checking an example

A branch that reads a count or a sum is shown possible only by building a finite example and checking the example with an
independent evaluator. This step is `Closer` in `Closing.kt`. It runs only for a branch that is otherwise exact, and the verdict
stays `NoClashFound` (with the reason in `NoClashFound.closing`) whenever any step fails.

1. **Close.** The collections that the branch reads are treated as complete. For every member of a read collection, the branch
   decides by branching whether the member meets the `where` or does not. Optional links that a read value passes through are made
   present. Two records that the branch says are equal are merged into one node.
2. **Solve.** Each count becomes the exact number of qualifying members, and each sum becomes the linear total of the element
   field over those members. The rows join the Fourier-Motzkin elimination, which gives a witness. A product of two unknowns is
   made linear by pinning one factor to 1, 2, or 3, one variant after the other.
3. **Build.** `ExampleBuilder` turns every node of the branch into a record, with numbers from the witness, fresh texts, enum
   words that avoid the ruled-out literals, and a concrete shape for each union node.
4. **Check.** `Evaluator` (in `Evaluator.kt`) evaluates the question and every constraint in use for every record. The evaluator
   shares no reasoning with the tableau and is three-valued: `null` means "cannot evaluate", and `null` never counts as success.
   Only an example that passes makes the verdict `Possible`, and the `Sketch` then prints the example.

**Iterative deepening.** When the closed collections cannot meet the comparisons, the tableau adds one, then two, then three extra
members per question and tries again. Caps (`MAX_EXTRA_MEMBERS`, `MAX_CLOSING_BRANCHES`, `CLOSING_NODE_CAP`) end the search, and a
cap never gives `Contradictory`; the answer stays `NoClashFound`. Nested collections are closed by the same steps. The
constructor argument `closeCollections = false` turns the whole step off.

**Soundness fixes found by the cross-check.** The command `--cross-check [spec]` runs the evaluator on the example of every branch
that the earlier code called exactly possible. The first run showed disagreements that were real bugs in the tableau: members of a
union or taken-shape collection were ignored (`Branch.holdsRecordsOf` now reads them), a node could be in two disjoint union
shapes or in none of them (`unionClash`), and constraints were not applied to nodes made late in the search. The last run
reports 4759 exact `Possible` verdicts, 2514 of them closed by an example, 0 disagreements, and 2 that could not be checked.

The map reports print one checked example per pair, and a line with the closing statistics for each spec.

## Parts that the resolver cannot read never give `Possible`

An unresolved condition, an unresolved value, and an unresolved collection source stand for a meaning that the resolver could not
read. The expansion also leaves two other things in a shape that looks ordinary: a membership test `x is R` stays a bare name when the
definition of `R` holds an unresolved part, and a derived property stays a plain field when the definition of the property holds
an unresolved part. A bare name looks like a fact that the tableau understands, so an earlier version called a branch `Possible` when
the branch asserted `this is AllergyConflict`, although the real meaning of `AllergyConflict` might have no member at all. The class
`UnresolvedParts` (in `UnresolvedParts.kt`) finds all of these. A branch that asserts a part of this kind, or the opposite of the
part, now ends as `NoClashFound`, and the sentence of the blocker names the unread part and the reason. The only way to reach `Possible`
is a closing step whose example the evaluator checks, and the evaluator refuses to decide an unresolved part. The change moved 415 of
the 4330 exact `Possible` verdicts to `NoClashFound`, and 23 refinement pairs from a classification to "not settled".

## Three more forms of expression

**`latest(C by f)` and `first(C by f)`.** The resolver reads a selection as the value `Latest(collection, keys, greatest)`, and a field
read after the selection (`latest(...).outcome`) is a `Field` whose owner is the selection. A selection stands for a record that is
absent when the collection is empty. The tableau treats the selection like an optional link: the first time a condition reads the
selection, the branch splits into "the selection finds no record" and "the selection finds a record". In the first case the
collection must be empty, and any comparison on a value read through the selection fails (an ordered comparison and `==` against a
present value cannot hold, and `!=` against a present value holds). In the second case the branch makes one node for the
selection, puts the node in the collection, gives the node the filter of the collection, and adds "at most 0 of the collection where the
key is greater than the key of the node", written with the node as a placeholder so that the element numbering needs no shift (ties on
the first key are broken by the later keys, and `first` uses "less than"). The selection is deterministic, so the branch keeps the
node under the selection written with every record as a node, and every later read of the same selection (through a derived property
or written out) leads to the same node. Two reads that disagree, such as `latest(...).outcome == "approved"` together with
`latest(...).outcome == "declined"`, are a clash. A merge of two records renames the keys, and two selections that become equal lead to one node.
Whether a selection can tie is left to a separate check of the spec. The tableau assumes nothing about ties beyond "the same
selection is always the same record", so the answers hold however ties are settled, and the example builder makes every other
member strictly behind the selected record (the step `addStrictOrders`), so the examples never contain a tie. The evaluator reads the selection directly from
the records of the example: it returns null when records tie on every key and differ in the field that is read. See `TODO.md`.

**`if c then a else b` as a value.** The resolver reads the form as `Conditional(condition, then, otherwise)`, and a conditional that is
itself a condition as `(c and a) or (not c and b)`. The class `Lowering` splits every comparison that reads a conditional value before
the tableau sees the comparison: `x < (if c then a else b)` becomes `(c and x < a) or (not c and x < b)`. The conditional may sit inside
arithmetic, inside a derived value, or behind a field, because the split replaces the conditional wherever the conditional appears in the
comparison. A comparison under `not` is split first and negated afterwards, which keeps the negation right for values that may be absent. The
tableau lowers the conditions of a question and the negated constraints, and the evaluator reads the original conditions and
evaluates the condition and then the chosen arm.

**A collection with several bindings.** `exists`, `not exists`, `is empty`, and `is not empty` over `X as a, Y as b where p` are read by
nesting: at least 1 of X such that at least 1 of Y meets p. Every source is read from the place outside the first collection, and p reads both
aliases through the relative element numbering. A count or a sum over several bindings counts pairs, and stays unresolved with
the reason "several bindings in one collection: a count or a sum over pairs is not read".

Three smaller changes came with these forms. The tableau now makes one node of two records that an equality says are equal. A comparison
of a value with itself is dropped (`==`) or is a clash (`!=`). A derived value is compared as its definition, so
`this.outcome == "approved"` and a direct read of the same `latest` meet at one fact. A comparison under `not` is read as the opposite
comparison when both sides are known to be present. The example builder also writes numbers with 34 digits, so that a fraction such as
one twelfth is the same number in the example as in the evaluator.

The tests of these forms are in `ExpressionFormsTest.kt`.

## Comparing the two readings of a membership test on an absent record

`TODO.md` describes two readings of `x is R` when the record `x` is absent. The `Tableau` takes a parameter,
`absentMembership`, that chooses between them: `NOT_IN_ANY` is reading 1 (the default), and `FAILS_EITHER_WAY` is
reading 2. `./gradlew :prover:run --args="--compare-readings"` asks, for every refinement and rule that has one base shape and
a membership test on an optional record path, whether a record with that path absent can meet the condition under each
reading. The flag accepts one spec path, or no path to mean every spec under `../examples`. The program prints a
report and writes the same report as Markdown to `reports/readings-comparison.md`. The report lists the pairs whose
verdict differs, the pairs whose verdict is the same, and the tests that are not checked because they read an element
of a collection.

## Rules that can leave a refused state, and rules that always do

`--refusals [spec] [--all-inputs]` asks, for each rule and each constraint that the rule moves, whether the rule can leave a state that the constraint refuses
at the end of the transaction, and then whether the rule can also leave a state that the constraint accepts. A constraint on stored records is a `never` or a `requires` over a kept shape, and a required `one` reference that holds a record
is a constraint of the same kind. Velle rolls the whole transaction back when a constraint fails, and keeps no record of the refusal. A
constraint on an act that is not stored is checked once, when the act arrives, and the act is refused when the constraint fails. No rule can break such a
constraint, so the constraint is only a fact that the rule may use. A spec is invalid only when the spec contradicts itself whatever the input, so the report calls a rule an
error only when every firing of the rule leaves a refused state. An input that is refused when the transaction ends instead of at the door is not an error either, because whether that matters depends on what the author wanted, so
the report sorts such inputs by what the author probably expected (see "Which refused inputs the report shows by default" below). Each spec gets `reports/refusals-<spec>.md`, and the run over every example also writes
`reports/refusals-index.md`. The run over every example reads the Velle examples and the `examples/` folder of this project. With the flag `--all-inputs`, the files get the suffix
`-all-inputs`, so that the default reports stay as they are.

**The witness rule.** A false alarm is worse than "not checked", so an error must be certain. The tableau reasons about books that meet the shapes and the constraints and nothing more, and
such books may be a state that no act and no rule can produce. After the tableau has answered, the checker therefore runs the witness search (`tableau/WitnessSearch.kt`) for every finding of the kind error or scheduled error.
The search looks for a witness: a sequence of transactions that starts from empty books and that concrete runs (`TransactionRun` and the independent evaluator, never the tableau) carry to a state from which the start of the finding
ends forbidden. A finding that has a witness stays an error, and the report shows the witness as the proof. A finding without a witness becomes "could not tell", and the reason names what stopped the search (the limit on steps, time, or states, or the reason that the
search could not run), so an author sees that the checker suspected an error and could not confirm it. For an error, the proof of the tableau that every firing ends forbidden stays the basis, and the witness adds the certainty that a firing can happen. Inputs that are refused
at the end keep their kind, and when the search finds a witness for one, the report shows the witness (for the inputs that the report lists). The search spends at most 12 steps and 10 seconds on each finding, and the flags `--witness-steps N` and `--witness-seconds N` change the limits. The flag `--cascade-depth N` sets how many commits one transaction may chain, counting the first firing as commit 1 (the default is 4). A path that needs more commits ends as "could not tell", and the refusals report then prints a line that names the flag. A deeper limit can turn some of those findings into answers, at the cost of more time, and the witness search and the tree of consequences always use the same limit. The report
names the total time that the searches added for the spec, and `--no-witness` turns the rule off and gives the answers of the tableau alone. `--refusals --witness [path]` prints the raw search result for every finding, with no report. `--refusals --cross-check` runs without the witness rule, because the cross-check compares the tableau with the evaluator.

An act that names an actor (`shape HireStaff as act by Administrator`, `by Staff as filledBy`) carries the actor as a field that holds a record of the named shape. The search picks the record from the books, offers only records inside the named refinement, and checks the requirement of the
header at the door like any other refusal. The actors must be reachable: the acts and rules of the spec create them. A record is seeded from outside the spec only where the Reference allows it: a shape that no act and no rule creates, and the first actor of a shape that only an actor of the same shape can create (the first administrator of a system whose hiring act is gated on an administrator,
"seeded by the engineer outside the trust boundary", Reference section 22, "The actor"). The measurements are in `notes/witness-measurement.md`.

**Facts that the rules keep together.** Some answers stay "could not tell" because the tableau reads books that meet the shapes and the constraints and nothing more, and such books can hold a state that no rule produces. The checker proves the missing statements by induction over transactions and uses them as facts about the settled books. The section "Facts proven from the rules" below describes the proof, where the facts are used, and the limits.

**The limits of the witness search.** The witness search runs each transaction with the concrete run, so the search can follow only what the run can read. A branch that reaches a form that the run cannot read ends as "unknown", and `--refusals --witness` prints the counts. The forms that matter in the examples are a text with pieces that a rule writes into a record (`"${prescription.drug.name} ready for pickup"`), a field that a refinement `captured`, a collection that a rule copies as a whole (`this.allergies`), and a tick of a schedule that a rule names in the exit form. In pharmacy, these forms keep the search from finding a witness for `RecordPickup` against constraint 43. The witness needs a fill that reaches the counter, so the sequence runs `NoticeReady`, which writes a text with pieces, and `RecordCounterExit`, which reads the captured field `readyOn`. The sequence also needs 12 or more transactions. The finding is neutral, so no answer changes. Supporting the forms is separate work: a text with pieces needs a settled format for every type of piece, and a capture needs the run to remember the value that a record had when the record entered the refinement.

The code is `tableau/Refusals.kt`. Each question has two parts, both written about the record that the rule is about: the trigger of the rule
holds, and the state that the rule writes meets the forbidden configuration of the constraint. When that question is possible, a second question
asks the complement: the trigger holds, with the same facts, and the written state is outside the forbidden configuration (for a deletion, no record still points
at the deleted record). The state that the rule reads is the state at the arrival
of the act (`Moment.AtArrival`, where every constraint holds) when the input sets the rule off directly (an act, a part of an act, a refinement of an act that is not stored, a schedule, or
`after commit`), and is the state during a transaction (`Moment.DuringTransaction`, where only the constraints that no rule moves hold) otherwise.

How the written state is described, with no new kind of node in the tableau:

- An assignment `w.f = e` makes the forbidden configuration be read about `w` itself, with every read of `f` on `w` replaced by `e`.
- A creation `C from { ... }` gives two cases. The forbidden configuration holds for the new record, whose field reads are replaced by the
  expressions of the creation block (a timestamp becomes `now`, an optional field with no value becomes absent). Or the configuration holds for a record
  that exists already, and the only change is in the counts over `C`: `count(c) >= n` becomes `count(c) >= n or (the new record is in c and count(c) >= n - 1)`.
  A unique key is a count, so a key needs no special case. A collection that starts from the new record is empty, because no record can point at a record that does not exist yet.
- A delete of a record that a required reference holds asks whether a record that the rule does not delete or re-point can still hold the deleted record. The
  `is held` test is read for this command only (`Conditions(model, readHeld = true)`), so that a guard such as `never (CloseAccount where seller is held)` is a fact.
- A write that only adds records where the constraint needs fewer of them, or only removes records where the constraint needs more of them, is safe with no question.

The answers, when the first question is possible, depend on the second question:

- `error`: the second question is contradictory, so every firing of the rule leaves a refused state, and no rule that the rule sets off, directly or later, moves the constraint.
  The rule can never succeed, so the spec contradicts itself.
- `every firing rolls back unless repaired`: the second question is contradictory, and some rule in the chain moves the constraint. The report names the rule and does not follow the repair. This is not listed as an error.
- `inputs refused at transaction end`: the second question is possible, so some firing succeeds and some input is refused when the transaction ends, by the constraint. The report keeps a
  sketch as an example of such an input and names no one as wrong. When the second question is `could not tell`, the case stays here and the report says that the tableau could not tell whether some firing succeeds.
  The report then sorts the case into one of three groups, described next.

The other answers are `could not tell` (with the reason), `safe`, and `rule can never fire`. The last one is a note, not an error: the trigger of the rule alone is contradictory (the check runs for
a rule that has a safe answer), so every answer for the rule is safe for that reason. A constraint that reads the written
record through a link of another record, a selection over a collection that the rule adds to, a write inside a `for each` block, a fan-out assignment, and
several writes that one constraint reads all give `could not tell`. A sum over a collection that the rule adds to is followed (see "A sum that a rule adds to" below). A stored act that sets a rule off is assumed to meet the constraints about its own shape. The index has one
column for each answer, and the two advisory columns.

### Firings that may still be waiting to run

The answer "error" says that every firing of the rule leaves a refused state, and that nothing in the same transaction changes the state back. The second half needs care, because one transaction runs many firings, one after the other, and a firing that has not run yet could still repair the state. The code is `waitingFor` in `tableau/Refusals.kt`. For a rule that fires on commit, the checker collects the rules that may still have a firing to run after a firing of the rule. The transaction began with an arrival, which is an act or a part that arrives with an act. For each arrival whose cascade can reach the rule, every rule of that cascade may be waiting, except the rule itself and the rules that the rule sets off (the tree of consequences follows those). When one of the waiting rules moves what the constraint reads, the error becomes "could not tell", and the reason names the waiting rules.

Two facts remove a rule from that list. First, a rule that is about an act that is not stored fires once, in the commit in which the act arrives, because an act that is not stored exists only there and a transaction holds one act. When every path from the first firings to the rule runs through such a rule, that rule has already fired and cannot fire again. For example, `AdmitMember` runs on `SignUp`, and `OpenDelinquencyEpisode` can follow only `AdmitMember`, so `AdmitMember` is not waiting. Second, a rule that fires when a record leaves a state (`when leaving Delinquent`) cannot be set off by the creation of that record, because a record that did not exist before the commit was never a member that could leave. The creation of another record can still make a member leave, for example in a refinement that counts the created shape, and the test of which writes move the trigger finds that case.

With the two facts, `OpenDelinquencyEpisode` in the mutant `mem-flag-offbyone` is no longer held back by `AdmitMember` and `CloseDelinquencyEpisode`. The tableau then says that every firing fails. The witness rule decides the final kind: the witness search finds no sequence of transactions that reaches the firing within its limits, so the finding stays "could not tell", and the reason now says that the tableau suspects an error and that the search found no witness.

### A sum that a rule adds to

When a constraint reads `sum(c, f)` and the rule creates a record that may join the collection `c`, the sum after the write is the sum before the write, plus `f` of the new
record when the new record belongs to `c`, and plus nothing otherwise. For a filtered collection such as `fills where ConsumingFill`, the question decides membership from the
values that the creation block gives, and the tableau tries both cases when the values do not decide. The sum before the write is the value in the books that the firing reads, and
those books are settled, so the constraint holds there. The question then reads as a linear one: for `RecordFill` in the pharmacy example, `quantity <= onHand`, `onHand >= 0`, and
`onHand - quantity < 0` cannot hold together, so the answer is safe; and for `AdjustCount`, the new balance is `onHand + (counted - onHand) = counted`, which constraint 11 keeps
above zero. The same form lets the tree of consequences count several creations that join one sum in one transaction (one pass for each created record), so two rules that fire for
the same act and each add a record are both counted.

The reading stops, with a reason, when it would not be certain. A rule or consequence that writes the summed field, the link that the collection follows, or a field that the filter reads
is stopped by the test of which writes move the constraint (the same test as for a count), and so is a delete of a record of the collection. A summed field that is not stored, or that
the new record may leave absent, and a filter that reads the created shape, give `could not tell` with the reason.

The tableau does not reason exactly about a sum, so a question about a sum often ends without an example, because the closing step (see `Closing.kt`) treats the records of the branch as
the whole database, and a forbidden state may need an earlier record in the collection (an earlier fill that took stock from the lot). Before the question is given up, the tableau asks
a stronger form for each summed collection: the same question with the extra demand that one record of that collection already exists. An example of a stronger form is an example of the
question, so the answer stays sound. The mutant `ph-fill-dispensable-received` is found this way, and the witness search then finds a witness of 11 transactions.

### Which refused inputs the report shows by default

The six cases in the Velle examples (the keys in `bookings` and `pharmacy`, the fill number in `pharmacy`, and the hand-over in `moderation`) are refused at the end on purpose, and the spec comments say so,
so a plain list of them tells the author nothing new. The default report therefore lists only the inputs that the author probably did not see coming. The code is `Refusals.attend`, with helpers in `tableau/RefusalAttention.kt`.
A case counts only when the tableau showed that some firing succeeds, the rule is set off directly by an act (an act that is not stored, or a stored act that arrives from outside), and the rule reads the settled books.
For such a case, the classification goes in this order:

1. **The refused configuration depends on the books.** After the write, the refused configuration reads something other than scalar fields of the act and literals: a key, a count, a held reference, a field of another record, or `now` and `today`.
   The door cannot decide such a refusal from the input alone. The case is shown only with `--all-inputs`. A test of whether a link of the act holds a record at all (`this.referredBy is some`) is the one exception: the input decides the test, whichever record the link names, so such a refusal counts as a condition on the act itself, and the case goes to the second or the third group.
2. **A door refusal with a gap** (listed by default). The refused configuration depends only on scalar fields of the act and on literals, and some constraint over the act (a constraint on the act, or a constraint on the stored records of a stored act)
   reads at least one of the act fields that the refused configuration reads. The tableau has already used every refusal of the act as a fact, so the refused input that the tableau found passes every refusal. The author checked the value at the door,
   and the check leaves part of what the constraint refuses, as when the door refuses `amount <= 0` and the stored loan needs `amount >= 100`.
3. **A value check that the door could make** (listed by default). The same condition on the refused configuration, and no refusal of the act reads those fields. The input travels through the rules only to be refused at the end,
   and the door could have decided the answer from the input alone.

For the cases that the report lists, the report prints the refused inputs as a condition, with the condition printer: the conjunction of the trigger of the rule, the negation of each refusal of the act that reads the same fields (so, the inputs that pass the door),
and the refused configuration after the write, simplified by the negation normal form that the tableau already uses. The report keeps the sketch of one refused input as well. When every comparison that mentions a numeric act field compares the field with a number,
the report also gives the values that the field takes among the refused inputs. The code asks the tableau, for each cell of the number line that the compared numbers cut (each point, and each gap between the points), whether an input in the cell is refused at the end, and merges the cells
that are possible. For `amount` with the door refusal `amount <= 0` and the constraint `amount >= 100`, the answer is `amount > 0 and amount < 100`. A field that is compared with a sum or a product gets no range.

The `examples/` folder holds small specs that show each group, and each spec has a comment that explains the intended finding: `loan-request.velle` (a door refusal with a gap, with a range), `parts-order.velle` (a door refusal with a gap over a sum of two fields, with no range),
`studio-reservation.velle` (a value check that the door could make), and `seat-claim.velle` (a control: a unique key, which is not listed by default). The reasoner does not read a product of two fields, so a condition such as `quantity * unitPrice <= limit` gives `could not tell`
and the sum stands in for the combined condition. `RefusalExamplesTest` runs the classification on each example, and on the three Velle examples that have refused inputs.

### Checking the examples of the refusals with the evaluator

Every example that a refusal finding keeps is checked by the independent evaluator, the way `--cross-check` checks the Possible answers of the map. A finding keeps one example for the first
question (a state that the constraint refuses after the write), and, when some firing succeeds, a second example for the complement question (a state that the constraint accepts after the write).
The tableau reads the written state off the state before the write, by replacing the written fields with the expressions of the rule. The check does not trust that step. The code is `RefusalCheck.kt`,
and the write itself is applied by `ApplyWrite.kt`, which only changes the records of an example. The check takes the example as the state before the write and runs five steps. A failure names the step.

1. Every constraint that the question used as a fact holds for every record of its shape. The facts follow the setting of the question: every constraint when the rule reads the settled books,
   and only the constraints that no rule moves when the rule reads a state between commits. The refusals of the act are among the facts.
2. The trigger of the rule holds for the subject.
3. The writes of the rule are worked out in the state before the write (an assigned value, a created record with its defaults, a timestamp as `now`, an absent optional field, the record that a deletion removes) and applied.
4. In the state after the write, the forbidden configuration of the constraint holds for some record. For a deletion, some record still points at the deleted record. For the example of the complement question,
   the forbidden configuration holds for no record that it did not already hold for, and for a deletion no record points at the deleted record.
5. For a case that the report sorts by what the author expected, the example meets the input condition that the report prints.

The evaluator is three-valued. A step that the evaluator cannot decide makes the example unchecked, with the reason, and never makes the example agreed. The report says under each example either
"Checked by the evaluator" or "Not checked by the evaluator" with the reason, and prints a disagreement in full. The flags `--refusals --cross-check [spec]` run every refusal question over the Velle examples and the
examples of this project, write no report, and print for each spec how many examples there are, how many the evaluator checked, how many agreed, how many disagreed, and how many could not be checked, then every disagreement with the failing step,
and the reasons for the examples that were not checked.

The first run of the check found one problem in the witnesses. A deletion question such as `payout.seller = successor` followed by `delete departing` asks only whether `successor` and `departing` are the same record,
so the tableau answered with a state that holds no payout at all, and the rule has nothing to move in that state. The question now also holds parts that are true of every state and only make the tableau build the records that the
writes read (`Checking.reach` in `Refusals.kt`), so that each example holds the record that the rule writes. No verdict changed.

An example that shows an act names a record for each required link of the act, so that a reader can replay the example. The tableau builds an example from the facts of a branch, and a link that no fact mentions (the `payout` and the `successor` of a hand-over act that the changed rule no longer reads) would otherwise stay empty, and the act would miss a required field. The closing step (`ExampleBuilder` in `tableau/Closing.kt`) therefore adds a new record of the linked shape for each such link of an act, with plain values, and gives that record a new record for each of its own required links, to a depth of two. The records are labelled "a Seller that the act names". The step uses the filled example only when the evaluator still accepts the example against every part of the question and every constraint. Otherwise the step falls back to the example without the filled links. The checks of the finding then run on the filled example, like on any other example, and `--refusals --cross-check` still reports no disagreement.

### Two advisories in the same report

The same command reports two advisories, which are not errors. A third advisory, about what a constraint allows, has its own section below. Both reports leave a constraint out of the facts on purpose, through the internal `excludedConstraints`
argument of `Tableau`, so that no question is answered by the constraint that the question is about.

**A constraint that the rules already guarantee.** The constraint P over a kept shape S holds in every settled state because of the rules alone when an
induction over the commits goes through. The start of the induction is the empty system, so S must have at least one creating rule, S must not be an act
(a stored act is submitted from outside), and S must not arrive as a part of an act's closure (`with`), which also comes from outside. A shape that no rule creates
holds records that only the constraints promise, so no advisory is made for such a shape. The step is the question that the report already asks, for every write
that moves P, and the step includes every creation of S, which `ConstraintMovement.moves` counts when the base shape is given. The state before the write may meet P,
which is the induction hypothesis. The state after the write may not: the written state is described from the state before the write, and a rule that reads a state
between commits, where an earlier rule may have created a record that breaks P, does not use P at all. An answer of "could not tell" for any rule gives no advisory and a line
in the list of cases that the tableau could not decide. The proof uses every other constraint, refusals at the door included, so a guaranteed constraint may rest on a refusal
that is itself reported below, and a reader should not remove both.

**A refusal that duplicates a constraint.** The refusal Q over an act that is not stored A is redundant for a rule R that A sets off when A arrives and a constraint P that R
moves, when all of these hold, with Q left out of the facts: an act that breaks Q always sets off R (the forbidden configuration of Q and the negation of the trigger of R cannot
hold together); such an act always makes R write a state that P refuses (the forbidden configuration of Q, the trigger of R, and a written state outside the forbidden configuration
of P cannot hold together, and the state before the write meets every constraint); and no other rule that moves P is set off by R, by the rules that R sets off, or by the arrival of
A beside R. A rule that is about another act that is not stored never counts as set off, because a transaction holds one act, and a record of that act exists only in the commit of its arrival. This reading lets the advisory find that the refusal `never (CountLot where counted < 0)` in pharmacy duplicates constraint 9 for `AdjustCount`, although `RecordFill` also moves constraint 9: `RecordFill` runs only for a `FillPrescription`, which cannot arrive in the transaction of a `CountLot`. The check also asks that some act can break Q and set off R, so that a refusal that the other refusals already make idle is not reported as duplicating P. The advisory says that a
refusal at the door gives a clean answer instead of a rollback, so keeping the refusal can be good style. A rule that handles only some of the acts that Q turns away
(for example `RefuseCorrection` beside `ApplyCorrection` in pharmacy) means that Q is not redundant, because the other acts get a recorded refusal and no rollback.

### Writes that an `undeletable` or `frozen` refinement forbids

A refinement can declare `undeletable`, and it can declare `frozen` (a list of stored fields, or a bare `frozen` for every stored field). The Reference says that "while the record is a member, no rule may delete it", and that
"a write to a frozen field is illegal at any commit where the record was a member before the commit. The commit that makes it a member may still write." Neither gate describes a state that an act is refused into. Each gate limits what the rules may do,
so the test is strict: a rule is an error when one firing of the rule can delete a member, or can write a frozen field of a member, even when other firings of the rule are harmless. The code is the section "Writes against `undeletable` and `frozen`" in
`tableau/Refusals.kt`, with the declarations and the answer types in `tableau/WriteGates.kt`.

Every delete of a rule is asked against every `undeletable` refinement of the deleted record's shape, and every assignment is asked against every refinement that freezes the assigned field. A write counts when the rule assigns the field, whatever the value
(the Reference does not exempt a write of the value that the field holds already). A write to a record that the same rule creates is left out, because the record was not in the state before the commit. Membership is judged in the state that the firing reads,
which is the state just before the commit of the firing (evaluation.md, "Processing one commit"), so the tree of consequences is not needed. The question for the tableau is whether the trigger of the rule can hold together with membership of the written record in the refinement.
A contradiction makes the write safe. Anything else is a suspected error, and the witness rule applies as for every error: the finding is an error only when the witness search finds a sequence of transactions from empty books in which the rule fires, and the state just before one
of its commits holds the written record as a member (`WitnessTarget.forWrite`, which reads the new `writes` list of a settled run: `TransactionRun` now records each assignment and deletion of an existing record, with the state before the commit). Without a witness, the finding is "could not tell",
marked as a suspected error, with the bound that stopped the search. The findings have their own section in each refusal report and their own columns in the index, and the report lists them by default, because they are errors. The examples
`examples/listing-rejected-sweep.velle` and `examples/invoice-void-frozen.velle` are valid specs in which the trigger alone allows a forbidden write, and the rules make that state unreachable.

### Facts proven from the rules

Some answers stay "could not tell" because the tableau reads books that meet the shapes and the constraints and nothing more, and such books can hold a state that no act and no rule can produce. The membership example shows the problem. A member who is not delinquent yet holds an open delinquency flag is a state that the tableau accepts, because no constraint forbids the state. The rules never produce the state, because the rule that closes the flag runs in the same transaction in which the member leaves the delinquent state. A reader sees the fact at once, but the checker has to prove the fact. The code is `tableau/InvariantFacts.kt`, with the step of the proof in `tableau/Refusals.kt`.

A fact is a constraint `never (S where C)` that the spec does not state. The checker does not guess facts at random. A fact is tried only when an answer could not be made safe, and the candidates come from two places. The first place is the pair of a refinement and an exists-term over the same shape: when a trigger or a constraint names the refinement R of the shape S, and reads a collection T of records that belong to a record of S, the pair gives two candidates, "a member of R has a record in T" (`never (S where R and not exists T for this)`) and "a record outside R has none" (`never (S where not R and exists T for this)`). The second place is the goal that a failed check names. A write against an `undeletable` or `frozen` gate that is not safe gives the candidate `never (Base where <trigger of the rule> and this is Refinement)`, and a required field that a selection may leave empty gives `never (S where <trigger of the rule> and the selection is empty)`. A spec tries at most 24 candidates.

The proof is an induction over transactions, and the candidates are proven together:

- **The base case.** Empty books meet every candidate, because a constraint holds when no record exists. A record that does not come from a rule also has to meet every candidate. Such a record is the arrival of an act or of a part of an act, a record of a shape that no rule creates, or an actor that the search seeds. The constraints of the spec are the only thing that the checker knows about such a record, so the constraints must rule out the forbidden configuration.
- **The step.** The checker assumes that the settled books at the start of a transaction meet every real constraint and every candidate that is still in the set. The ordinary refusal analysis then asks, for every way that a transaction can start (an act that arrives, a tick, an `after commit` firing, a deletion), whether the transaction can end in a state that the candidate forbids. The question covers the whole tree of consequences of the start. The candidates are not assumed at the end of the transaction, because a transaction that ends by breaking a candidate is not rolled back.
- **The rounds.** A round drops every candidate that has a start which can end forbidden, or for which the tableau could not tell. The remaining candidates are tried again, and the rounds repeat until a round drops nothing. The candidates that are left are the facts.

The facts come in two tiers. A fact that every single commit also keeps is marked "every commit". The questions about a rule that reads a state between commits may use such a fact. The checker finds these facts by asking, for each rule that moves what the fact reads, whether the single commit of the rule keeps the fact, given the fact before the commit. Any other fact holds only in the settled books at the start of a transaction, because a rule may break the fact for a while inside a transaction (a member who has left `Delinquent` still holds the open flag until the closing rule has run).

The facts are used in two places: the refusal analysis (which includes the required-field check described below), and the check of writes against `undeletable` and `frozen`. The map never uses a fact, and no advisory uses a fact, because an advisory about the spec should not rest on something that the checker proved from the rules of the same spec. The report has a section "Facts proven from the rules" with the reason for each proven fact and for each candidate that was not proven. In the membership example, the two facts about delinquent members and open flags make `ApplyDeposit`, `ApplyCharge`, and `CloseDelinquencyEpisode` safe against constraint 4. In the mutant `mem-open-guard-dropped`, the same facts remove the false alarm that the checker raised before.

The limits are these. A candidate is not proven when the candidate reads `today` or `now`, when the candidate reads a field of another record through a link, when a rule that moves the candidate has a write that the tableau cannot resolve, when no transaction starts a rule that moves the candidate, or when the rule fires both on commit and on a schedule. A candidate that reads another shape that can arrive from outside Velle is not proven either, because the arrival of such a record can change what the candidate reads. A constraint whose reading needs a key-less `latest` nested inside a collection filter tends to exceed the branch budget, and a fact over such a shape may stay unproven. The search for facts stops after 20 seconds for a spec. A start that the checker answers with "could not tell" leaves the candidate unproven, and the report lists each such candidate with its reason.

### The shortcut for a rule that reads a state between commits

A rule that another rule sets off reads the state between two commits, where a constraint that only settled books keep may be broken for a while. The checker asks the question about such a rule with only the constraints that every commit keeps, and the answer is often "could not tell" or a neutral answer that the settled books would not support. The shortcut is the function `deriveFromStarts` in `tableau/Refusals.kt`. A rule is called driven when the rule fires on commit, reads no shape that can arrive from outside and no clock, and is set off only by rules that are driven or that start a transaction. The finding of a driven rule R against a constraint is called safe when every start whose tree of consequences contains R has a safe finding against the same constraint. The tree of consequences of a start includes the firing of R, and the answer for the start uses the facts about the books at the start of the transaction, so the shortcut gives the settled-books answer to a rule that reads a state between commits. A rule that an arrival, a record from outside the rules, or the clock can set off is left alone. A start that fires both on commit and on a schedule is left out too, because the tree of consequences does not follow the commit firing of such a start. The shortcut only turns "could not tell" or a neutral answer into "safe". The tests are in `MidChainShortcutTest`.

### Required fields that a selection may leave empty

The Reference (section 14, "A required field given an absent value") says that a `from` block, an assignment, or the `initially` of a field may fill a required field with a selection: `first(...)`, `latest(...)`, `(Shape for expr)`, a key filter, or the one related record `(OpenDelinquencyFlag for this)`. When the selection matches nothing, the value is absent, and a required field cannot hold an absence, so the firing fails. A firing inside the transaction of an act undoes the commit, and the act comes back refused. The code is `tableau/RequiredFields.kt`, with the questions in the section "Required fields" of `tableau/Refusals.kt`.

For each required field that a rule fills in one of these ways, the checker asks whether the trigger of the rule can hold together with an empty selection, in the state that the firing reads. The selection is read in the state before the commit of the firing (evaluation.md, "Processing one commit"), and the question assumes every real constraint and every proven fact. When the two cannot hold together, the fill is safe, and the report lists the reason in a table. When they can, a second question asks whether some firing finds a match, so that the answer can say whether every firing fails or only some. In the original membership spec the fill of the field `flag` by `CloseDelinquencyEpisode` is safe only because of the fact that a delinquent member holds an open flag. Without the facts, the same question is not safe.

The strict test follows the schedule. A rule that names a schedule, with or without `after commit`, fires at every tick for every record that meets the trigger. A firing that fails leaves the record in place, so the same firing fails again at the next tick, until an engineer fixes the data or the spec. Such a rule is a poison pill, and the checker holds the rule to the strict test: one reachable failing firing is an error. A rule that fires inside a transaction that such a rule started gets the strict test too, because the whole transaction is undone and the start fails again at its next try. Any other rule, including a rule with only `after commit`, gets the normal test. For `after commit`, the failure undoes only the transaction that the rule started, and the result of the act reports the failure. The answer is an error only when every firing fails, and otherwise the neutral answer "the act can come back refused". The constraint analysis already followed the same rule.

An error needs a witness, as for every error. The witness search looks for a sequence of transactions from empty books that reaches a failing firing, and the concrete run reports such a firing as a failed firing, in the same style as a broken constraint. The search runs twice, first without the example of the tableau as a guide and then with the guide, because the guide can lead away from a short sequence that needs no record of the example. A finding without a witness becomes "could not tell", and the report names the suspected kind and the limit that stopped the search.

The report words the consequence by the kind of start:

- **An act starts the transaction:** "The firing is part of the transaction of an act, so the commit is undone and the act comes back refused."
- **A schedule starts the transaction, or the rule names a schedule:** "The rule names a schedule, so no act waits for the answer: the record that set the rule off stays, and the firing fails again at the next tick." When a schedule rule earlier in the chain starts the transaction, the report names that rule and says that the whole transaction is undone and that the start fails again at its next try.
- **An `after commit` rule starts the transaction:** "That transaction is undone. The commit of the act is kept, and the result of the act reports the failure."

The mutant `mem-open-trigger-narrowed` shows the strict test. The rule `ApplyDeposit` is `after commit, Hourly`, so the failing firing of `CloseDelinquencyEpisode` that `ApplyDeposit` starts is a scheduled error, and the witness has 8 transactions.

The limits are these. A `for each` block and a value that combines a selection with arithmetic or a function give "could not tell". A captured field and the compact `Shape for expr` creation are not asked. A start that fires when a record leaves a state, or is deleted, gives "could not tell", because the first firing has no state to read. A rule that reads a state between commits is followed through the tree of consequences of the starts that can set the rule off. When no start is known to be the only way to set the rule off, the question is asked about any state between commits, and the answer stays "could not tell" unless the witness search finds a witness. An example of the tableau is not run by the evaluator, and only the witness is.

### The advisory: what a constraint allows

A spelling of a constraint can hide the limit that the constraint sets. The constraint `never (StandingBooking where exists (StandingBooking as other where other.slot <= this.slot and other != this))` reads like a rule about slots, and the effect is that no two standing bookings can exist at the same time. An author who meant "no two bookings in the same slot" has written a much stricter rule, which the mutant `bk-slot-compare-flipped` shows, and no other finding says so. The advisory says in plain words what such a constraint allows. The code is `tableau/ConstraintAllowances.kt`, and the advisory never changes the kind of a finding.

For each shape or refinement S that a constraint `never (S where C)` names, the tableau asks two questions in the state between transactions, with every constraint of the spec assumed and with no proven bound and no fact. The first question is whether any record of S can exist. When the answer is no, the advisory says that the constraint forbids every S. The second question is whether two different records of S can exist at the same time. When the answer is no, the advisory says that the constraint allows at most one S at a time. A shape that the first question already rules out is reported once, with the first kind only.

The advisory names the cause. The checker first asks the same question again with one constraint alone, and the first constraint that gives the answer by itself is the cause (the constraint that names S comes first in the order). When no single constraint gives the answer, the checker removes every constraint that the answer does not need, and the smallest combination that remains is the cause, in the form "Constraints 1, 3 together allow at most one S at a time". When the answer needs a fact that no constraint states, no advisory is made.

The advisory stays quiet in these cases. A constraint that states the limit in plain words is not reported: a constraint `never S`, and a constraint that counts or asks for records of the shape and reads no field of any record, such as `never (S where count(S) > 1)`. A shape that records arrive in from outside, and an act that is not stored, rest in no books, so the questions do not apply to them. A constraint over requests only, a key declaration, and a constraint with an unresolved part are not read. The original bookings spec and every Velle example are quiet. The mutant `bk-slot-compare-flipped` says "Constraint 1 allows at most one StandingBooking at a time", and the mutant `bk-dropped-other-not-self` says "Constraint 1 forbids every StandingBooking".

### The refused inputs as conditions

A finding that a constraint refuses an input shows one example, and one example can hide how wide the refusal is. The report therefore lists the refused inputs as conditions in the terms of the spec. The code is `tableau/RefusedCases.kt` (the printing of a case), `Tableau.openBranches` (the search), and `Refusals.casesOf` (the confirmation).

**The open branches.** The tableau answers a question by building branches. The ordinary search stops at the first branch that is finished without a clash. For the list of cases, the search keeps every finished branch, up to a cap of 12 branches for one finding. Each finished branch is a set of facts under which the start of the finding ends forbidden, and the printer turns the branch into one case.

**What is dropped.** The printer leaves out three kinds of facts, because the author knows them already. The first kind restates the trigger of the rule or the arrival of the act. The second kind comes from the constraints, which hold in every settled state. The third kind is implied by another fact that the case prints: the definition of a refinement that the case names, a comparison of a field with itself, a weaker bound beside a stronger bound, and a link that the printed record already states.

**The wording.** Each case is a sentence. A case names records by the shortest path from `this`, the record that starts the rule, so a record that the rule reaches through links is `this.departing`, and a record that the case says exists is "an existing Payout". A fact about such a record reads as a verb phrase: "an existing StandingBooking has a slot at or below this.slot", "an existing Payout has this.departing as its seller and is a different record from this.payout". A fact about the whole case reads as a comparison: "this.price is below this.cost". A count of the records that name a record reads in words, so that the key of the pharmacy fill number reads "one more than the number of Fill records whose prescription is this.prescription and whose fillNumber is at or below this.fillNumber differs from this.fillNumber". When every fact of a branch is dropped, the case reads "the rule is set off". The lead words depend on the kind of finding, because a write gate does not refuse an input, and a required field is about a selection. A constraint finding says "refused when ...". A gate finding says "the delete reaches a member when ..." or "the write reaches a member when ...". A required-field finding says "the selection is empty when ...".

**The confirmation.** A case is printed only after the independent evaluator accepted a concrete state that was built from the branch. For a constraint finding the evaluator runs the first four steps that check the example of the finding (see "Checking the examples of the refusals with the evaluator"); the fifth step, the input condition, does not apply. For a gate or a required field, the evaluator must accept that the state meets every part of the question and every constraint that the question used as a fact. A case that the evaluator did not confirm is counted and never printed.

**"Exactly when" and "for example".** The report says that the rule is refused "exactly when one of these holds" only when two things are true: the search over the branches ended on its own, and the evaluator confirmed every case. In every other case, the report says "Some of the refused inputs, in the terms of the spec, for example", and names what cut the search (the cap, a limit of the closing step, or the cases that the evaluator did not confirm).

**The cap.** The report prints four cases for each finding and counts the rest ("and 3 more cases"). The search keeps at most 12 branches, so a finding with more than 12 refused configurations always says "for example". The cases never change the kind of a finding. A failure while the cases are built leaves the finding without cases, and nothing else changes.


### Two advisories that rest on a witness

The two advisories below name a pattern that a valid spec may mean. Each of them is reported only when the witness search finds a concrete example, so that the report never claims a behaviour that no sequence of transactions can show. A candidate without a witness draws no advisory at all. The command `--refusals` prints such a candidate to the log ("dropped advisory candidate (no witness)"), and the report says nothing about the candidate. Both advisories are shown by default, and `--no-witness` turns both off, because neither can be confirmed without the search. Neither advisory changes the kind of any finding.

**A rule that can create a second record for the same member** (`tableau/SecondRecords.kt`). Take the rule `rule SendReceipt when PaidInvoice { Receipt from { invoice: this, sentOn: now } }`. An Invoice that leaves `PaidInvoice` (a new line item raises the total) and enters `PaidInvoice` again (a payment covers the new total) sets the rule off a second time, and the Invoice then has two Receipts. The author may want one Receipt each time, or may have forgotten the guard. A candidate is a rule whose trigger is a shape or refinement that a record enters (plain or `after commit`, never an act, never `leaving` or `deleted`, never a rule that names a schedule), and whose body creates a record with a link field set to `this`. The checker drops the candidate without a search in two cases. The first case is a trigger that already excludes an existing record of the created shape for the member, as in `rule FlagThinMargin when (ThinMargin where not exists MarginAlert for this)`. The second case is a constraint that already forbids two records of the created shape for the same member, which the checks for the constraints cover. The witness is a settled transaction in which the rule fires for a member that already has such a record, and the transaction creates another one for the same member. The report shows the steps of the witness, and then the suggestion to add `not exists Receipt for this` to the trigger, or to state a constraint. The search tries without a guide first, and then with the example of the tableau (a member that already has a record), so that the guide only orders the work and never makes a witness.

**A refusal on one act that another path to the same state lacks** (`tableau/UnrefusedPaths.kt`). Take `never (ChangePrice where price < product.cost)` together with `rule ApplyPrice when ChangePrice { product.price = price }`. The refusal keeps a price below the cost out of a Product through ChangePrice, but the act ListProduct can create a Product whose price is below the cost, and nothing refuses that Product. A candidate is a refusal `never (A where P)` on an act A, and a rule `when A` that copies fields of the act into a record, `link.f = x`, where `link` is a field of A that names one record of a shape X. The checker translates P into a condition Q about a record of X: the act field `x` becomes the field `f`, and `link.g` becomes `g`, so that the example reads `price < cost`. The translation follows plain comparisons, arithmetic, `not`, `if`, `is` tests and the builtin functions, and the checker prints Q in Velle syntax. The checker gives up, and says nothing, in these cases: P reads `link.f` itself (the old value that the rule overwrites, so the refusal is about a change and not about a state), P reads a field of the act that the rule does not copy into X, P reads `now`, `today`, or a collection, or the rule also writes a field that Q reads in some other way than the copy. The checker also skips the candidate when a constraint already forbids Q on X. The witness is a settled transaction that A did not start, after which some record of X meets Q (and did not meet Q before the transaction). The suggestion is to state `never (X where Q)`.

**Limits.** The witness search is bounded (12 steps and 10 seconds for each search by default, set with `--witness-steps` and `--witness-seconds`; the cascade of one transaction may chain 4 commits by default, set with `--cascade-depth`), so a real second record or a real unrefused path that needs a longer sequence draws no advisory. A rule that names the actor in its own header is not searched. The tests are in `SecondPathAdvisoriesTest`.

## The refinement map

`./gradlew :prover:run --args="--map [spec]"` builds a map of how the refinements of a spec relate to each other. With no spec,
the flag maps every spec under `../examples`. The code lives in the package `velle.prover.map`:
`RefinementMap.build` returns a `SpecMap`, and `MapReport` turns the `SpecMap` into text and Markdown.

For each base shape, the map takes the refinements whose single base is that shape, and lists a refinement that has
more than one base shape (a union across shapes) as skipped. For a refinement A, `in(A)` is the expanded
membership test, which keeps the name of A, and `out(A)` is the expanded negation of the test. The map first asks whether
`in(A)` can hold, and an A that is contradictory is reported as empty and left out of the pairs. For every other pair
{A, B}, the map asks the tableau four questions: can a record be in both, in A and not in B, in B and not in A, and
in neither. Each answer is proven impossible, shown possible by a sketch, or not settled. The answers sort the pair, in
this order, into: the same records; A is always a B (strictly when the opposite case is shown, "possibly the same" when
the opposite case is not settled), or the other way round; never overlap (a split when no record can be in neither);
partly overlap (all of both, A only, and B only are shown); or not settled, with a list of the facts that are known.

The hierarchy is built from the proven "always a" relation. Refinements that are the same records share one entry, and a
direct edge is dropped when a longer chain of edges gives the same fact (transitive reduction). The program prints a
summary and writes Markdown to `reports/map-<specname>.md`: a paragraph in plain words, the hierarchy, a table of
pairs with the tableau's explanation as evidence, a Mermaid diagram, and the empty and skipped refinements. When the flag
maps every example, the program also writes `reports/map-index.md`, which lists each spec with its counts, and prints
the time that each spec took. A comparison that involves a derived value or a sum is never exact, so a pair that depends on
such a comparison usually stays not settled.

### Facts that the rules keep

By default, `RefinementMap.build` also asks what the rules guarantee. The checker proves two kinds of facts from the rules by induction over
the transactions: bounds on stored numbers (`Order.amount > 0`, from `InductiveFacts`) and constraints that several rules keep together
(from `InvariantFacts`). `Refusals.proveFacts` runs the search that the refusal report makes, so the map and the refusal report show the same facts, and
`RuleFacts` (in `map/RuleFacts.kt`) turns the result into a second tableau that uses every constraint together with the facts. A candidate that the search
could not prove never reaches the map. The facts need constraints, so the second tableau does not exist under `--moment anytime`.

A bound has one of four sides against a constant: at least (`>=`), at most (`<=`), above (`>`), or below (`<`). The two strict sides let a refusal such as `never (PlaceOrder where amount <= 0)`
give `Order.amount > 0` when a rule copies the act field into the stored field. The proof of a strict bound is the proof of a non-strict bound with a strict comparison: every creation
and every write is asked whether the written value can break the bound, and a write that keeps the bound is asked with the old value inside the bound. Candidates for the strict sides come from the
constants of the conditions and of the act refusals, but not from the starting value of a field, because a field that starts at a constant cannot be strictly beyond the constant from the start.
When a strict bound is proven, the weaker bound at the same constant is left out of the list, and a strict candidate that fails is not counted in the refusal report's "not proven" total.
A strict bound that fails the proof leaves the non-strict bound as the answer, so a spec with `amount < 0` refused at the door still gives `amount >= 0`.

For each pair, the map asks the four questions again with the facts, but only the questions that were not already proven impossible as written, because a fact can
only remove possibilities. An answer counts only when the facts turn the question into a proof of impossibility. The answer as written stays the primary answer of the
pair, and the answer given the rules is shown beside the primary answer. The same second look decides whether a refinement that can hold as written is empty
given the rules. Pairs that involve such a refinement keep the answers as written, and the refinement is listed on its own.

The clash of a proof does not always name the facts that the proof needed, so the map finds the needed facts again: starting from every fact, a fact is dropped
when the question stays impossible without the fact. The facts that remain are the ones that the answer reports, and no fact of the set can be left out.

Everything is typed data, and the report only renders the data:

- `SpecMap.usedFacts` says whether the map asked with facts. `SpecMap.facts` lists the facts as `MapFact` values with an `id`, a `kind` (`BOUND` or `INVARIANT`),
  the `text`, the `source` (the reasons of the induction: the rules that create or write the field, or the base and the step of the proof), and `everyCommit`.
  `SpecMap.unprovenFacts` counts the candidates that were left out, `SpecMap.factsMillis` is the time of the search, and `SpecMap.strongerCount` counts the changed pairs.
- `PairResult.givenRules` is null when the facts change no answer of the pair. Otherwise the value is a `RuleAnswers` with the four answers given the rules, the
  relationship (`relationship`), the sentence (`description`), and the ids of the facts that the stronger answers need (`facts`). Each stronger `Answer` also carries
  these ids in `Answer.facts`. `PairResult.relationshipGivenRules` is the relationship that holds given the rules, and `PairResult.stronger` says whether the relationship differs from the one as written.
- `BaseMap.stronger` lists the changed pairs, `BaseMap.emptyGivenRules` lists the refinements that the rules leave empty (each with the needed fact ids in `EmptyRefinement.facts`),
  and `BaseMap.hierarchyGivenRules` is the hierarchy that the relationships given the rules make.
- To turn the facts off, for speed or for a test, call `RefinementMap.build(conditions, spec, tableau, useFacts = false)`. The map is then exactly the map without facts.

In `reports/map-<spec>.md`, a changed pair carries a marker in the pairs table, the section "Facts that the rules keep" lists the facts with their sources, and the
section "Relationships that the rules make stronger" lists each changed pair with both answers and the facts that made the difference. The hierarchy stays as written.
The Mermaid diagram adds the "always a" and "same" edges that hold only given the rules as dashed arrows with a label. `reports/map-index.md` counts the facts and the changed pairs.
The commands `--inventory`, `--compare-constraints`, and `--cross-check` call the map with `useFacts = false`, because they study the answers as written.

### What blocks the pairs that are not settled

`./gradlew :prover:run --args="--inventory [spec]"` maps every example spec with every constraint in use, asks the open questions of each
"not settled" pair again, and sorts each condition that the tableau does not reason about exactly into a category: (a) two
collections over the same records related by filtering, (b) a count or a sum that needs a witness, (c) equality between records or
texts, (d) a product, division, or remainder, (e) a comparison with `now` or `today` that cannot be read, and (f) something else,
with a note of the kind of condition. The program writes `reports/unsettled-inventory.md`, with counts per spec, the pairs that
a category alone blocks, two examples per category, and the category of every pair. The code is in `map/Inventory.kt`.

### Build note: the Money type

Several example specs (billing, for one) use the extension type `Money`, which Velle registers through a type library that is a module of
its own, `velle:finance`. Without the library on the classpath, the Model reads every `Money` field as an unknown type, and the tableau
cannot read the stored amounts. `build.gradle.kts` therefore adds `runtimeOnly("velle:finance")`. The library holds the type and no checking code.


## The guard question

A rule that fires after a commit or on a schedule runs again for the same record unless the body of the rule changes something that the condition reads. Velle's
compiler calls the change a guard (check V2). The class `BodyQuestions` answers the question "does the body take the record out of the rule's own condition?"
with `BodyQuestions(conditions).guardOf(ruleName)`.

### What the question asks

For each base shape of the rule's condition, the function asks the tableau whether one record can meet all of these at once: the condition held for the record
before the body, the body committed, the record was not deleted, and the condition holds for the record after the body. Every statement of the body reads the state
before the body, as the runtime does, so `ready = true` followed by `marked = ready` stores the old value of `ready`. The function builds the state after the body
with the same code that the refusal analysis uses (`BodyEffects.kt`), so a body that the refusal analysis cannot follow cannot be followed here either.

### The three answers

`guardOf` returns a `GuardAnswer`.

- `Guarded` means that every base shape is guarded: the tableau shows that the condition cannot hold after the body.
- `NotGuarded(example, base, witness)` means that a record can stay in the condition. The answer needs an example that the checker has confirmed: the independent run of
  the rule (`TransactionRun`, started with `TransactionStart.Direct`) fires the rule on the example, and the evaluator finds the condition still true for the record
  after the transaction. `base` is the base shape of the record in the example. The example is a state that the tableau built, and no request may be able to produce the state. So
  `BodyQuestions` also searches for a witness (see the witness search below): a sequence of transactions that starts with no stored records and ends with a firing of the rule
  that leaves its record in the condition (a tick, for a rule on a schedule, and the follow-up transaction, for a rule behind `after commit`). Only a transaction that settles
  with no broken constraint counts, with one addition: a run in which the same record fires the rule twice also counts, whether or not the run settles,
  because a record may not come back to a rule within one request. The witness is on the answer. `BodyQuestions(conditions, witness = null)` runs no search, and then `witness` is null.
- `CouldNotTell(reason, suspected)` is every other case. When the search finds no witness (it stopped at its bound, or it could not run), the answer is `CouldNotTell` and
  `suspected` holds the `NotGuarded` answer that the search could not confirm, so a caller can still show the example. The reason says what stopped the search. `suspected` is null in
  the cases below. The cases are: the tableau stopped, found no clash but built no checked example, the run did not confirm the example, the rule fires when
  a record leaves its condition (so the question does not apply), or the body has a statement that the effects do not follow yet. The reason names what could not be followed.

A rule is a false alarm only when the answer is `NotGuarded`. A caller that wants to report an error should do that for `NotGuarded` alone, and report `CouldNotTell`
as a notice at most.

### The default about constraints

By default the question assumes the constraints that hold at the moment the rule fires (`AssumedConstraints.AtTheRulesMoment`). The moment is the one that `CheckByMoment`
chooses for the rule: every constraint for a rule behind `after commit`, for a rule on a schedule, and for a rule that the input sets off directly, and only the
constraints that no rule can move for a rule that fires on a commit in the middle of a transaction. A rule with both a commit and a schedule takes the weaker moment. The
reason is the principle that a check of the running system may prove safety with the constraints that hold when the rule fires.

In a spec with `never (Account where balance < -50)` and a rule `TopUp` that adds 50 to an overdrawn balance on a schedule, the default answer is `Guarded`, because the
scheduled rule reads settled records, and no settled record has a balance of -51. The constraints constrain only the state before the body: the record that the rule fires
for and the records that already exist. The state after the body, and a record that the body creates, are never required to meet a constraint, because a state after the body
that breaks a constraint is the concern of another check.

Velle's compiler assumes no constraint for its question V2. To ask the question that way, or to choose the constraints by hand, pass the setting:

```kotlin
BodyQuestions(conditions).guardOf("TopUp", AssumedConstraints.None)          // no constraint: the answer is NotGuarded, with a balance of -51
BodyQuestions(conditions).guardOf("TopUp", AssumedConstraints.All)           // every constraint the tableau can read
BodyQuestions(conditions).guardOf("TopUp", AssumedConstraints.Only(setOf(1)))  // the constraints with these numbers, counted from 1
```

The three questions about what a rule sets off (whether the rule fires again for the same record, moves its record into another rule's condition, or creates a record that sets a rule off) use the same default. Whether Velle's text for V2 should assume the constraints is a question for the Velle side (see `notes/z3-parity.md`).

### Bodies with a `for each` block

A `for each` block runs once for each element of its source, so `guardOf` splits the question in two cases. In the first case, every block that is not nested in
another block has an empty first source (`count(source) == 0`, or a range with `from` above `to`), so the blocks do nothing. The tableau then asks about the
state that the statements outside the blocks leave, together with the facts that the sources are empty. A record that stays is confirmed by a run that skips the
blocks (`TransactionRun` with `runEmptyLoops`, which stops with `CannotRun` when a source is not empty), and the answer is `NotGuarded`. In the second case, some block
runs. The checker does not follow what a running block writes, so the case has an answer only when the condition reads nothing that a block writes (by field name),
creates (by shape), or deletes. Then the blocks cannot change the condition, and the statements outside the blocks decide: `Guarded` when they guard. When the condition
reads something that a block touches, the answer is `CouldNotTell`, because a clash in the empty case alone shows nothing about the case where a block runs.
Only the guard question reads blocks this way (`effectsOf(..., skipLoops = true)`). The refusal checks still stop at a block, so their reports do not change.

### Creations that the body names with `as`

A creation may end with `as review`, and a later creation of the same body may take `review` as the whole value of a field (Velle allows the name nowhere else). The state
before the body holds no record for the name, so `guardOf` reads a field that holds a name as a part that the tableau reasons about only as an opaque one
(`effectsOf(..., followNames = true)`). A condition that does not read that field is not affected: in `OpenAccountReview` of Velle's membership example, the condition waits
for an `AccountReview` of the member, and the field `review` of the `AuditEntry` is not read, so the answer is `Guarded`. A condition that reads the field gives `CouldNotTell`. The same holds for any field of a creation whose value the checker cannot read, such as the text
`"account review opened for ${name}"` (`opaqueCreatedFields = true`): the value matters only to a condition that reads the field. An assignment is not treated this way.
The run that confirms an example (`TransactionRun` with `runNamedCreations`) gives each named record the id that the landing of the writes will give, and points the field at
that id. Only the guard question follows names, so the refusal checks still stop at a named creation.

### The short creation `Shape for x`

`Reminder for this` means the same as `Reminder from { task: this }`. The word `for` fills the one stored field of the new shape whose type accepts a record of the target's shape,
the same field that Velle's runtime fills (`Model.typeMatchedFields`), and any field that the creation lists after the target is added as in the long form. The target may be `this`
or a path of links, such as `this.patient`. `guardOf` and `takesOwnRecordInto` read the short form as the long form, and the run that confirms an answer reads the short form too,
so the rule `Remind` of the example above answers `Guarded`. The checker still answers `CouldNotTell` when no field or more than one field takes the target, and when the target
is a record that the same body creates and names with `as`. The guard question, the V38 question, and `createsInto` read the short form, and the refusal checks do not read the form yet: the option `readCompactFor` of `BodyEffects.effectsOf`
(and of `TransactionRun`) is off unless a question turns the option on, so turning the form on for the refusal checks later is one switch. The tests are in
`src/test/kotlin/velle/prover/tableau/ShortCreationTest.kt`.

```velle
shape Task as act { title: text }
shape Reminder { task: one Task }
shape Unreminded = Task where not exists Reminder for this
rule Remind when Unreminded on Hourly {
    Reminder for this
}
```

### A latest selection over the responses of a new record

When a rule creates a record, no other record points at the new record yet, so a collection that starts from the new record is empty right after the commit. A count or a sum over such a collection reads as zero. A selection `latest(Response for this by respondedOn)` reads as absent, as Velle's runtime reads the selection from an empty collection, and a field read of the absent value, such as `.outcome`, is absent too. So a condition `outcome == "approved"` that reads through the selection is false for the new record, and a condition `outcome == none` is true. `guardOf` and `takesOwnRecordInto` read the selection this way, and the run that confirms an answer agrees with the reading. A selection over a collection that the rule really adds to (the rule creates a `Response` that belongs to the collection) still answers `CouldNotTell`, with a reason of its own. The refusal checks keep the old reading and stop at both cases: the option is a parameter of `BodyEffects` that only `BodyQuestions` sets. The tests are in `src/test/kotlin/velle/prover/tableau/LatestOfNewRecordTest.kt`.

### A write through a link that may lead back to the record

A rule may write a field through a link, such as `partner.balance = 100`, while the condition that the question reads has `balance` of the rule's own record. The partner may be the record itself, so the write may change the value that the condition reads, or may leave the value alone. `guardOf` and `takesOwnRecordInto` read the two cases. In the first case the link leads to the same record, and the condition reads the written value. In the second case the link leads to another record, and the condition reads the value from before the write. The checker adds the test "the link record is the read record" to each case. The answer Guarded or ProvenCannot needs both cases to hold, and the answer NotGuarded or CanTakeIn still needs the confirming run on the example, which applies the write through the link whether or not the link points back at the record. A rule `flagged = true; partner.balance = 100` guarded by `not flagged` answers Guarded, and `PromoteReferrer` in the loyalty example answers ProvenCannot into `ThankVip`. One read splits on at most two writes, and a read that meets more answers CouldNotTell with a reason. The refusal checks keep the old reading and stop at such a write: the option is a parameter of `BodyEffects` that only `BodyQuestions` sets. The tests are in `src/test/kotlin/velle/prover/tableau/AliasedWriteTest.kt`.

### What is not followed yet

A body that deletes the rule's own record with `delete this`, outside every `for each` block, is a guard at once: the record is gone, so the record cannot meet the condition again,
and the other statements of the body do not matter. A `delete this` inside a block does not count, because the block may run zero times (Velle's compiler reads the body the same way).

Today the effects of a body stop at these statements, and `guardOf` then answers `CouldNotTell` with the reason: a delete of another record, a filtered left side, and a body with `then`. A write through a link that may lead back to the record is read in two cases (see the section about that write). A body that sets the new record to a choice such as `if note == "x" then this else none` also
gives `CouldNotTell`, because the tableau reasons about a comparison with such a choice only as an opaque part. The tests in
`src/test/kotlin/velle/prover/tableau/GuardOfTest.kt` pin each of these answers, so that a test fails when the effect is added.

## The question of Velle's check V38

Velle's check V38 (rules keep a limit of one record) asks, of a rule that runs between the choice of a creating rule and the creation, whether the body of the rule can take
the rule's own record into the condition of the creating rule. The class `BodyQuestions` answers the question with
`BodyQuestions(conditions).takesOwnRecordInto(ruleName, condition, chosenWith = null, assumed = AssumedConstraints.AtTheRulesMoment)`. The arguments `condition` and `chosenWith` are
conditions as a rule writes them (`velle.RefExpr`), so that Velle's check can pass `entered.rule.condition` and `creatingRule.rule.condition`.

### What the question asks

The record was in the condition of the rule and outside `condition` before the body, the body committed, the record was not deleted, and the record is in `condition`
after the body. With `chosenWith` given, the record was also in that condition before the body. The function asks once for each base shape that the condition of the rule
and `condition` share, and reads the body as the guard question does: a `for each` block (an empty source, and a source with elements), a creation named with `as`, and a
created field that the checker cannot read. Both questions run on the same code (`staysIn` in `BodyQuestions.kt`).

### The answers

`takesOwnRecordInto` returns a `TakingInAnswer`.

- `ProvenCannot` means that no record can be taken in. Seven cases give the answer before the tableau runs or without a search: `chosenWith` is `condition` (the record cannot
  be inside and outside one condition), `condition` is the rule's own condition (the same contradiction), the two conditions share no base shape, the body deletes the rule's own
  record with `delete this` outside every block (the record is gone), the rule's record is an act that is not stored (see below), the body leaves the condition alone (see below), and the tableau shows a clash.
  The last shortcut applies when the body leaves the condition alone: the function reads `condition` for the rule's record in the state before the body and again with the writes
  and creations of the commit applied, and when the two forms are the same, the record cannot move into the condition, even if the condition holds count arithmetic that the
  tableau cannot close. The guard question does not use this shortcut. A body with a `for each` block is not examined.
  An act that is not stored is sorted into the conditions of rules once, at the commit that creates the act, and never again at a later commit of the request. So a body that
  changes what the act reads (the pharmacy rule `AdjustCount` adds a `StockAdjustment` that changes `lot.onHand`, and the same `CountLot` then meets `MatchingCount`) cannot
  bring the act into the condition of `ConfirmCount`, and the answer is `ProvenCannot`. The check applies to each base shape on its own: a durable base of the same rule is still asked.
- `CanTakeIn(example, base, witness)` means that a record can be taken in, with an example that the concrete run confirms: the run of the rule on the example (`TransactionRun`, with
  `stopAfterFirstCommit`) leaves the record in `condition` after the commit of the rule, and the record was not deleted. The run stops after the first commit because the question
  is about that commit, and a rule that the commit sets off may write the record again (in Velle's `OpenClearedEpisode` example, the creating rule would add the flag at once, and
  the record would then be outside the condition again). The answer also needs a witness from the witness search: a sequence of transactions that starts with no stored records and
  ends in a transaction where the rule fires for a record that was outside `condition` in the stored records before the transaction (a record that arrived in that same transaction does not
  count) and is inside afterwards. The test looks at the whole transaction, so another rule of the same transaction may be the one that moves the record, and the search accepts that
  approximation. A run that the cascade bound cuts short also counts when the rule fires for a record and a rule of the other condition fires for the same record later, at a greater depth
  (the rule that fires on entering shows the move). With `witness = null` the search is off, and the field is null.
- `CouldNotTell(reason, suspected)` is every other case. When the witness search finds none, `suspected` holds the `CanTakeIn` answer that the search could not confirm, and `reason` says
  what stopped the search. In the other cases `suspected` is null: the tableau stopped or found no clash but built no example, the run did not confirm the example, the rule fires when a record
  leaves its condition (the question does not apply, where Velle's check reports an error), or the body has a form that the effects do not follow yet. Velle's check turns this
  answer into the notice N2, and turns a possible answer that no run confirmed into the same notice, not an error.

Where Velle's solver answers "not proven" for any satisfying assignment, this question answers `CanTakeIn` only with a confirmed example. Of the questions that Velle's example specs
let the check ask, no answer says `CanTakeIn` where Velle proves that the record cannot be taken in. In five questions of the pharmacy example, about a body that only creates a
`Notice` or a log record and the condition `Uncollected`, Velle answers "not proven" and this question answers `ProvenCannot`, because the body writes no field that the condition
reads. The tests are in `src/test/kotlin/velle/prover/tableau/TakesOwnRecordIntoTest.kt`, and port tests 17, 18, and 19 of Velle's `RulesKeepOneRecordLimitTest`.

### The parameter `limit`

The failure that Velle's check of a limit of one record reports is a request that the runtime refuses, because the rules created two records under a limit such as
`never (Account where count(OpenDelinquencyFlag where account == this) > 1)`. A run that shows the failure therefore ends with the limit broken, and the witness search, which
accepts only transactions without a broken constraint, can never find the run. The optional parameter `limit` names the limit that the question comes from. The caller passes
the number of the constraint, counted from 1 in the order of the spec (the numbering of `AssumedConstraints.Only`), and the function maps the number to the label that the run
gives the broken constraint. With `limit` given, the search also accepts a transaction whose settled end breaks constraints, provided every broken constraint is that limit.
The move itself must still happen as before. The runtime rolls the refused transaction back, so the transaction changes no stored records, and the run is still one that the
runtime produces from no stored records. With `limit = null` (the default), a transaction with any broken constraint does not count, and every other question is unchanged.
No check passes `limit` yet. The tests are in `src/test/kotlin/velle/prover/tableau/BodyQuestionsWitnessTest.kt` (Velle's example 7, where `Forgive` takes the account into the
condition of `OpenClearedEpisode` and two creating rules then break the limit).

### What is not followed yet

The question follows the same forms as the guard question, so a body with a filtered left side, a `then`, or a delete of another record gives `CouldNotTell`. The short creation `Shape for x` is followed, as the guard question follows the form (in the effects and in the confirming run). A `for each` block that may run and writes a
field that `condition` reads also gives `CouldNotTell`, where Velle's test 14 (`CreditEveryLargeDebtor`) answers "proven" without a chosen rule. The tests of the class pin each of these answers.

## The question of Velle's check V16 about created records

Velle's check V16 (quiescence) accepts a cycle of rules when some rule on the cycle takes its own record out of its condition, which is the question that `guardOf` answers. The
guard is not enough when the cycle runs through a record that a body creates. A guard keeps the same record from setting the rule off twice, and says nothing about a new record
that the body creates. In `examples/z3-parity/endless-follow-up.velle`, the rule `FollowUp` closes its own task, so `guardOf` answers `Guarded`, yet every firing creates a new open
task, and the new task sets `FollowUp` off again without end. Velle needs one more question to draw the edges of its graph: from the rule that creates a record to each rule that the
record can set off. The class `BodyQuestions` answers the question with `BodyQuestions(conditions).createsInto(ruleName, condition, assumed = AssumedConstraints.AtTheRulesMoment)`, and
`createsIntoOwnCondition(ruleName)` asks the question for the condition of the rule itself.

### What the question asks

Can a record that one firing of the rule creates be in `condition` right after the commit of the rule? The record that the rule fires for is in the condition of the rule before the
body. The function asks once for each creation of the body whose shape matches a base shape of `condition`, and reads the created record in the state after the commit in the same way as the
refusal analysis reads a created record. The body is read as the other two questions read the body: a creation named with `as`, a created field that the checker cannot read, and a
`for each` block (the tableau gets the fact that each block has an empty source, and a clash proves the creation outside only when the blocks write nothing that `condition` reads).

### The answers

`createsInto` returns a `CreatingInAnswer`.

- `ProvenCannot` means that no record that the body creates can be in `condition`. Either the body creates nothing of a shape that `condition` matches, or the tableau shows a clash for every
  matching creation.
- `CanCreateInto(example, created, base, witness)` means that a firing can create such a record, with an example that the concrete run confirms: the run of the rule on the example
  (`TransactionRun`, with `stopAfterFirstCommit`) makes the created record, and the evaluator finds the record in `condition` in the state right after the commit. `created` says in
  words which creation makes the record, such as "the Task record that FollowUp creates", and `base` is the base shape of `condition` that the record matches. The answer also needs a witness from the witness search: a sequence of transactions that starts with no stored
  records and ends in a transaction where the rule fires and a new record that meets `condition` exists in the settled state (another rule of the same transaction may be the one that creates
  the record, an approximation that the search accepts). A transaction that the cascade bound cuts short never settles, and the search still accepts such a run when a rule of the condition fires for a
  record that the transaction created, after the rule: a record may not come back to a rule within one request, so the return is the failure itself. This is how the endless follow-up gets its witness. With `witness = null` the search is off, and the field is null.
- `CouldNotTell(reason, suspected)` is every other case. When the witness search finds none, `suspected` holds the `CanCreateInto` answer that the search could not confirm. In the other cases
  `suspected` is null: the rule fires when a record leaves its condition, a matching creation sits inside a `for each` block (the effects do not follow a creation that a block holds, and the run does not run a block that has elements),
  the body has a form that the effects do not follow (a filtered left side or a `then`, for example), the tableau stopped or found no clash but built no example, or the run did not confirm the example. A body with `delete this` outside every
  block is read as if the deletion did not exist, so a clash is not trusted there (the deletion could change what `condition` reads) and gives `CouldNotTell`, while a confirmed run still gives `CanCreateInto`.

The tests are in `src/test/kotlin/velle/prover/tableau/CreatesIntoTest.kt`: the endless follow-up and its closed variant, a creation of another shape, a ping-pong pair through two rules,
a created ticket whose level depends on the old ticket, the one-step cascade from `AdmitMember` to `SendWelcome` in the membership example, and a rule that fires on leaving a condition.
