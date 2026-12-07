# How Velle is translated for the solver

The compiler writes each Velle condition and each rule body as a formula over numbers, texts, booleans, and functions, and asks an [SMT solver](GLOSSARY#smt-solver) whether the formulas can all be true at once.

This page describes the code in `compiler/src/main/kotlin/velle/translation/` as it is. It is for someone working on the compiler. What the checks mean for an author, and which checks pass or fail on which answer, is in [`checks.md` V9](checks#v9--refinement-overlap-and-exhaustiveness) and the checks that cite it; this page does not restate it. How the solver is started and asked is the companion page, [Calling the solver](Calling-the-solver).

Every formula on this page is in [SMT-LIB](GLOSSARY#smt-lib), the text format SMT solvers read and print. The formulas in the worked examples were printed by JavaSMT's `FormulaManager.dumpFormula` from the formulas the translation built for the named example specs, and they are not written by hand. `WorkedExamplesTest` asserts them (section 6, "The test that pins these examples").

## 1. The pieces

| File | What it holds |
|---|---|
| `Terms.kt` | `Term`, the solver's view of one Velle value: whether it is present, and what it is. One class per kind of value. |
| `ExpressionTranslation.kt` | `ExpressionTranslation`, one case per expression form of `Ast.kt`, as `eval` in `Evaluator.kt` has one case per form. |
| `Arithmetic.kt` | The arithmetic the cases share: floor, cut toward zero, sign, absolute value, "is whole". |
| `Unknowns.kt` | `UnknownReason`, why the translation wrote an [unknown](GLOSSARY#unknown-translation) in place of a formula, and `UnknownMet`, one unknown with the expression it stands for. |
| `BodyTranslation.kt` | `BodyTranslation` and `StateAfterTheBody`: a rule's body as a state before and a state after. |
| `BodyReads.kt` | `BodyTouches`, `CollectionRead`, and `KnownMembers`: what a body's changes do to an `exists`, a `count`, a `sum`, or an `is held`, and the name by which one collection has one count. |
| `ConditionQuestion.kt` | `Condition`, `ConditionAnswer`, `NotProvenReason`, and `ConditionQuestions.canAllHold`. |
| `RuleBodyQuestions.kt` | `RuleBodyQuestions.staysInItsCondition`: does a firing take its record out of its condition ([§18](Reference-18-Run-once-guards)). `RuleBodyQuestions.canTakeItsOwnRecordInto`: can a firing take its own record into another rule's condition ([`checks.md` V38](checks#v38--the-rules-keep-a-limit-of-one-record)). |
| `NeverQuestions.kt` | `NeverQuestions.keepsTheProhibition` and `FiringMoment`: does a firing keep a `never` ([§21](Reference-21-never)). |
| `ConditionProver.kt` | `ConditionProver`, the one object the checks ask; it keeps each answer. |
| `Example.kt` | `ExampleValues`: the values asked of the solver with a question, and the `Example` built from its answer. |
| `RecordsOfAnExample.kt` | `RecordsOfAnExample`: the records a second search for an example of a broken prohibition holds, and what makes them every record there is. |
| `ValuesOfAnExample.kt` | `ValuesOfAnExample`: the values a `many` field of values holds in that example. |
| `Replay.kt` | `Replay`: the solver's example made as records and run through the real evaluator. |
| `AnswerInWords.kt` | `ProverVerdict` and `AnswerInWords`: what a check reads of an answer, and the clause its message uses. |

The solver's formula objects come from JavaSMT (see [Calling the solver](Calling-the-solver)). The translation uses its managers for booleans, rationals, integers, strings, and [uninterpreted functions](GLOSSARY#uninterpreted-function) (`ExpressionTranslation`'s fields `booleans`, `rationals`, `integers`, `strings`, `functions`).

## 2. What each type becomes

Every Velle value is a `Term` with a `present` formula, a boolean that is false when the value is absent, and a value formula of a solver [sort](GLOSSARY#sort). The table is `Terms.kt` and `ExpressionTranslation.termOfType`.

| Velle type | `Term` class | Sort of the value | Facts the translation adds |
|---|---|---|---|
| `integer`, `long` | `NumberTerm` | `Real` | the value is whole (`Arithmetic.isWhole`, which states `floor(x) = x`) |
| `decimal`, `double` | `NumberTerm` | `Real` | none |
| `text` | `TextTerm` | `String` | none |
| a type declared by its words, `Tier is one of "basic", "gold"` | `TextTerm` with `words` set | `String` | the value is one of the words (`isOneOf`) |
| `boolean` | `BooleanTerm` | `Bool` | none |
| `Date` | `DateTerm` | `Real`, whole days since 1970-01-01 | the value is whole |
| `DateTime` | `DateTimeTerm` | `Real`, seconds since 1970-01-01T00:00Z, a part of a second kept | none |
| `duration` | `DurationTerm` | `Real`, seconds | the value is whole; a literal keeps its unit (`literalUnit`) |
| `time` | `TimeTerm` | `Real`, seconds since midnight | at least 0 and below 86,400 (`timeOfDay`) |
| `uuid`, `bytes` | `OpaqueTerm` | `Int`, a number standing for the value | none |
| an extension type, such as `Money` | `OpaqueTerm` with the type's qualified name | `Int`, a number standing for the value | see "Constants of an extension type" below |
| `one Shape` | `RecordTerm` | `Int`, the record's number | none |
| `many Shape`, `many text`, an inverse | `CollectionTerm` | no value formula | none |
| `none` | `AbsentTerm` | no value formula; `present` is `false` | none |

A record is a whole number. A stored field is an uninterpreted function from the record's number to the field's sort, named `<Shape>.<field>` (`storedFieldAsItIs`). An optional field has a second function, `<Shape>.<field>?`, from the record's number to `Bool`, which is its `present` formula. A required field's `present` is plainly `true`, and no function is written for it. The solver chooses every function freely, so a question is answered for every possible set of records at once.

The record a question is about is the integer constant `this` (`ExpressionTranslation.subject`). `now` is the real constant `now`, seconds. `today` is the real constant `today`, whole days, with two facts that put `now` on that day in some zone at most 18 hours from UTC (`ownToday`, `MOST_ZONE_OFFSET`). A body's state after reads the same clock as its state before (`clockOf`).

**Constants of an extension type.** A literal compared with an extension value is read through the type's own literal reader, as `unify` reads it at run time (`readBeside`). The value it gives becomes an integer constant `constant!<type>!<n>` (`opaqueConstant`). Two constants of one type are stated equal or different as the type's `equal` says. When the type declares an order (`velle.ext.Ordered`), each new constant is stated below, equal to, or above each earlier one as the type's ordering says (`placedAgainst`). Two values of one ordered type are then compared by their numbers with `<`, `<=`, `>`, `>=` (`orderedExtensionValues`). Arithmetic on an extension value, such as `total - paid` over `Money`, is an unknown.

## 3. How each expression form translates

`ExpressionTranslation.translate` has one case per form and no `else`, so a form added to `Ast.kt` does not compile until it has a case here. Each case mirrors the case of `eval` for the same form.

**A condition.** `membership(record, condition)` is how a rule's `when` ([§11](Reference-11-rule-when-on)) and a refinement's `=` ([§8](Reference-08-Refinements)) are read, as `memberOfRefExpr` reads them. A shape name is `true` when it is the record's own shape and `false` otherwise. A refinement name is `false` when the record's shape is not one of the refinement's bases, and otherwise the refinement's own condition read on the record (`shapeMembership`). `and`, `or`, and `not` of conditions are the solver's `and`, `or`, and `not`. `predicate(expression, place)` is an expression read as true or false as `truthy` reads it: an absent value is false (`truth`).

**A field read.** A path `a.b.c` starts from `this`, from a member of the scope the expression is read in, or, for a bare shape or refinement name, from a membership test (`path`). Each `.name` is one `step`:

- on a record known to be present, the member is read on the record's own shape (`memberOnAnyScope`);
- on a record that may be absent, the result is `ite(present, member, absent)` after `?.`, and `ite(present, member, unknown)` after `.`, since `eval` throws on `.` over an absent value;
- a member that belongs to a refinement is read only while the record is in that refinement, as `readMemberAnyScope` reads it.

`id` is the record's own number. An inverse collection or a `many` field is a `CollectionTerm` (`resolved`).

**A derived property.** Its defining expression is translated in place, read on the record in the scope that declares it (`derived`). A derived property read inside itself, which V14 refuses, stops after 64 nested reads as an unknown (`MOST_NESTED_READS`). A captured property is an unknown (`CAPTURED_VALUE`). Each one read of the state as it is, in a scope that declares it, is noted in `capturedReads`, so an example can say what the solver chose for it.

**A refinement and `is`.** `x is Refinement` is `present(x) and membership(x, Refinement)` for a record, `false` for any other present value, as `eval` answers (`isTest`). `is none` is `not present`, `is some` is `present`. `is empty` on a text is "absent, or every character is whitespace", written as membership in a regular language of the characters `Character.isWhitespace` accepts (`emptiness`, `blankText`). `is held` is an unknown.

**Operators.** One function per family in `binary`:

| Form | What it becomes |
|---|---|
| `and`, `or`, `not` | the solver's `and`, `or`, `not`, over each side read as true or false |
| `==`, `!=` | both absent, or both present and the same value (`equality`, `equal`); two values of different kinds are never equal |
| `<`, `<=`, `>`, `>=` | both present and compared (`ordering`); an absent side makes it false |
| `+`, `-` | numbers, durations, a `DateTime` and a duration, two `DateTime`s, two `Date`s (a duration in days), a `time` and a duration wrapping around midnight (`aroundTheClock`), and a `Date` moved by a duration in days or weeks (`movedDate`) |
| `*` | numbers only |
| `/`, `%` | an unknown (`DIVISION`) |
| `in [a, b]` | present and equal to one item (`membershipIn`) |
| `contains`, `starts with`, `ends with` | the solver's `str.contains`, `str.prefixof`, `str.suffixof` over two present texts (`textOperator`) |
| `like`, `matches` | an unknown (`TEXT_PATTERN`) |
| `if c then a else b` | `ite` over presence and value alike (`choose`) |
| a text with pieces, `"${a}-${b}"` | `str.++` of the pieces when every piece is a text; absent when any piece is absent (`interpolation`) |

A number or text constant beside a value of another type is read as that type first, as `unify` does at run time: `due < "2026-01-01"` compares two dates (`comparedOperands`, `readBeside`).

**Functions.** `abs`, `max` and `min` of two or more values, the whole-unit functions `weeks`, `days`, `hours`, `minutes`, `seconds` and their `Started` forms, and the reading function of a type declared by its words translate directly (`call`). `length`, `lowercase`, `uppercase`, `trim`, a part of the calendar or the clock such as `year`, a text read as another type such as `number(...)`, and every extension function are unknowns. An absent argument makes the result absent without calling the body, as at run time.

**Collections.** Every collection the translation can name has one count, a whole number of zero or more that the solver chooses (`countOf`, `countTheSolverChooses`). The count is declared to the solver as a whole number, which costs it fewer steps than a number with the fact that it equals its own floor. The name is the collection's shape, the field it is reached through or its filter as written, and the records it is read for (`CollectionName`): `order.items`, `(Item for order)`, and `(Item where order == this)` read on the order are one name, so one count. `count(...)` is that count, `exists` and `is not empty` are "the count is one or more", and `is empty` is "the count is zero" (`collectionThroughItsCount`). `x is held` is "`x` is present, and one of the collections of records that hold `x`, one per reference field `Model.holdingFields` lists, has a count of one or more" (`heldThroughCounts`). Each is still listed in `unknownsMet`, since the count is a value the solver chooses within what the records the question names say of it.

A collection that holds one record or more holds some record, and the translation names one (`nameARecordHeld`). The record is the function `count!<n>!record` applied to the parameters of the collection's name, so one collection has one such record. It is a record of the collection's one shape, it is present exactly when the count is one or more, and a fact says it is then one of the collection's records (`CollectionRead.holdsIn`). It is kept in `recordsHeld`, apart from `records`, and a record read from it through a reference is kept in neither, so the facts worked out over every pair of the records named do not grow with it. A record is named only for a collection that a question itself reads of the state as it is. None is named:

- for a collection whose records can be of several shapes;
- for a collection read on a record of `recordsHeld`, or on a record read from one;
- in a state after a body, where the record may have left the collection;
- for a collection first counted while a fact is stated of every record named, or while a state after a body reads the state before it (`namingNoRecordHeld`).

A collection with no name, `sum`, `latest`, `first`, a collection read as a value, and a walk are unknowns. A key lookup, `(Entry where key == this.entryKey)` over a shape whose key it names, is read by the parser as `first` over the filter (`Keys.kt`, `AggCall.keyLookup`), and is the same unknown as a `first`. `(Shape for x)` is an unknown record, with the one fact `evalSingularFor` makes true of it: when it is present, its reference field of `x`'s type holds `x` (`singularFor`).

**A case in which `eval` throws** becomes an unknown too (`failing`, reason `FAILS_AT_RUN_TIME`): a `.` over an absent value, a `-` on something that is not a number, a sum of two values `arith` refuses. The solver may then choose any value there, so no proof rests on a case the runtime would fail on.

## 4. Unknowns

An unknown is a fresh uninterpreted function from the record's number to the expression's sort, named `unknown!<n>`, or `after!unknown!<n>` in a body's state after (`ExpressionTranslation.unknown`). The solver may choose its value freely for each record.

The same expression read on the same record is the same unknown everywhere in one question. The key is the reason, the scope the expression's names resolve in, and the expression as `Printer.expr` prints it (`unknownNames`). The scope is the record's base shape whenever the refinement the expression is read in declares no members of its own (`scopeOfNames`), so `exists ReceiptEmail for this` read on `Receipt` and inside a refinement of `Receipt` is one unknown. That is why `exists X for this` and `not exists X for this` still exclude each other. `ConditionQuestionsTest` pins both: `exists and not exists over one collection share one unknown and never hold together`, and `exists read on a shape and inside a refinement of it is one unknown`.

Every unknown written is kept in `unknownsMet` with its `UnknownReason`, the complete list of which is:

| Label | `UnknownReason` | What it stands for |
|---|---|---|
| M1 | `DIVISION` | a division or a remainder |
| M2 | `TEXT_PATTERN` | `like` or `matches` |
| M3 | `HELD` | `is held` |
| M4 | `EXISTS` | `exists` |
| M5 | `COUNT` | `count` |
| M6 | `SUM` | `sum` |
| M7 | `SELECTED_RECORD` | `latest`, `first`, a key lookup, or `(Shape for x)` |
| M8 | `COLLECTION` | a collection read as a value |
| M9 | `WALK` | a walk |
| M10 | `CASE_OR_TRIM` | `lowercase`, `uppercase`, or `trim` |
| M11 | `CALENDAR_PART` | a part of the calendar or the clock |
| M12 | `TEXT_READ_AS_TYPE` | a text read as another type |
| M13 | `TEXT_ORDER_OR_LENGTH` | an ordering of texts or bytes, or the length of a text |
| M14 | `EXTENSION` | what an extension type or function computes |
| M15 | `CAPTURED_VALUE` | a captured value |
| M16 | `TEXT_WITH_OTHER_PIECE` | a text with a piece that is not a text |
| M17 | `QUERY_RECORD` | a record the query API supplies |
| M18 | `UNION_RECORD` | the shape of a record typed as a union of shapes |
| body | `LOOP` | what a `for each` does |
| body | `WRITE_THROUGH_COLLECTION` | a write to every record of a collection |
| body | `STARTING_VALUE` | the starting value of a field of a created record |
| body | `VALUE_READ_AS_FIELD_TYPE` | a value written to a field of another type, which the field's type reads |
| body | `DELETED_RECORD` | a field of a record the body deletes |
| body | `CHANGED_BY_THE_BODY` | a value the body changes in a way the translation does not follow |
| throw | `FAILS_AT_RUN_TIME` | a case in which the runtime fails |

The labels M1 to M18 are the code's own; no author reads them. `AnswerInWords.reasonInWords` turns each reason into the clause a diagnostic uses, such as "since it counts only the records it can name, and there may be others".

`TranslationMatchesEvalTest` checks the forms that are not unknowns against `eval`: it builds expressions at random from them (`RandomExpressions`), fixes the field values, and asks the solver whether the formula can be anything other than what `eval` said.

## 5. A rule body as a state before and a state after

`BodyTranslation.of(rule, base, scope)` translates a rule's body for one record of `base`. It makes two translations of expressions over one set of formulas:

- `before` reads the state as it is, with the record `this`;
- `after` reads the state after the body, through `StateAfterTheBody`, with the same clock.

Every value, target, and `from` block in the body is translated in the state before, since the runtime reads them all before it applies any. A walk over the body (`Walk.items`, in the order `orderedItems` gives) turns each statement into an `Effect`:

| Statement | `Effect` |
|---|---|
| `this.field = value`, `a.b.field = value` | `Written`: one record's field becomes the value, read through the field's type (`storedAs`); the body commits only when the record written through is present |
| an assignment with a filter or through a collection | `WrittenSomewhere`, reason `WRITE_THROUGH_COLLECTION` |
| `Shape from { ... }`, `Shape for x` | `Created`: a new record numbered by a fresh integer `created!<n>`, each given field translated in the state before, each timestamp set to `now`, an `initially` that reads no record computed, any other starting value an unknown; a required field given an absent value fails the commit |
| `delete this`, `delete <path>` | `Deleted`; the body commits only when the record is present |
| anything inside `for each` | `WrittenSomewhere`, `CreatedSomewhere`, or `DeletedSomewhere`, reason `LOOP` |

In the state after, a stored field of a record is its value before, then each `Written` effect in order as `ite(target = record, written value, value so far)` (`StateAfterTheBody.storedField`, `afterEffect`). An `on update` timestamp of a record the body writes becomes `now`. A field of a record the body creates is what its creation gave it. A field of a deleted record is an unknown, and a reference to a deleted record reads as absent. A form that is an unknown in the state before keeps the same unknown after when the body touches nothing it reads (`BodyTouches.leavesUnchanged`).

A count, or a sum, of a collection the body changes is worked out in this order (`StateAfterTheBody.changed`):

1. The body only adds records to the collection. The value after is the value before, plus each created record that is among its records (`combined`).
2. The body writes or deletes records the question names. The solver is first asked a query of its own: can a record that is none of the named ones be in the collection before the body and out of it after, or the other way round, or add a different amount to a sum (`OtherRecords.keepTheirPlace`)? When it proves that none can, the value after is the value before, less each named record that was in the collection and has left it, plus each that has joined it (`followed`). Deleting a record another record points at through an optional reference is a case in which the proof fails, since every record that pointed at it now reads no reference.
3. The body only takes records out. The value after is no more than the value before (`shrunk`).
4. Anything else is a fresh unknown, reason `CHANGED_BY_THE_BODY`.

The query of step 2 is asked only when the state before is the state as it is, not the state after an earlier body, so the questions of [V41](checks#v41--a-rule-and-a-prohibition-that-cannot-both-take-effect) over several firings do not ask it.

`TranslatedBody.facts` adds that each created record's number differs from every record read and from each other (`distinctness`), and that each counted collection holds at least as many records as the different named records that are among its records (`KnownMembers.atLeastTheMembersNamed`). The state before carries, among its own facts, that the record named for each collection it counted is one of that collection's records when the count is one or more (section 3, "Collections"). With a prohibition taken to hold that puts a count at one or less, the two facts together make two named records of the collection one record: `NeverProofTest`, `under a limit of one flag for an account, two flags found on one account are one flag`.

An example holds no record of `recordsHeld` and no field read of one (`ExampleValues.example`): it names the records of a collection as it does without them.

**The second search for an example.** When the solver's example of a broken prohibition does not replay, `NeverQuestions.shownWrongByTheRecordsNamed` asks once more, with what `RecordsOfAnExample.stated` adds to the question. What it adds is true of the example and not of every state, so no answer rests on it, and only an example the runtime confirms is shown to the author. The formulas of the first question are not changed.

`RecordsOfAnExample` keeps a list of the records the example may hold, `recordsThere`:

1. the records the question already names;
2. one more record for each collection read in either state, of the collection's shape (`nameOneMoreRecordForEachCollection`). A collection read twice, or in both states, gets one. A collection read on a record of `recordsHeld` gets none;
3. the first record of a shape that a reference of these reaches, when no record of that shape is there yet (`place`).

Every other record named is said to be, when it is there, one of the records there of its shape (`eachOtherRecordIsOneOfThem`). So the list does not grow with the references the records hold. Of the records there, and of no other:

- each required field is read, so the example gives it a value the prohibitions allow (`ExampleOfTheRecordsThere.readRequiredFieldsOf`);
- each prohibition taken to hold is stated (`AssumedProhibitions.statedOfOnly`);
- every collection form read in either state is said to be what they make it: a count is the number of them among the collection's records, an `exists` is true exactly when one is, a sum is the sum of their amounts (`RecordsOfOneState.stated`).

Stating these names more records. When one joins the list under point 3, all of it is stated again, at most four times (`MOST_ROUNDS`). The facts are `TranslatedBody.factsOfTheFormulas`, which leaves out what `KnownMembers` says, since the counts are stated exactly.

`ValuesOfAnExample.stated` adds the values of a `many` field of values, such as `options: many text`. The translation leaves `exists (options as o where o == this.value)` as a value the solver chooses. For each such read of the state before the body, on a record that is not of `recordsHeld`, a boolean the solver chooses says whether the example puts the value among the field's values (`ExpressionTranslation.valuesPut`). Every such read, before the body and after a body that writes no field of that name and creates no record with one, is then said to be true exactly when its value is one of those put on the same record. The example gives the field the values put. Any other form over a `many` field of values, such as `contains`, is left as the solver pleases.

The example the runtime confirmed is shown without each record the runtime confirms it without (`NeverQuestions.withOnlyTheRecordsNeeded`, `Example.without`). A record another record refers to is kept. `NeverProofTest` pins the search: `the pharmacy with nothing said of a fill's quantity is shown the fill below zero that its nightly return breaks the balance with`, over `examples/pharmacy/pharmacy.velle`, `a return of a fill that waited at the counter is shown with the day the fill captured and the verification it needs`, and `a rename is shown to break each of three lookups, the last with the value its field's many values hold`.

`BodyTranslationMatchesRuntimeTest` and `NeverTranslationMatchesRuntimeTest` pin that no body is proven to leave its condition, and no firing is proven to keep a prohibition, when the runtime finds otherwise.

## 6. Worked examples

### A condition question: `examples/loyalty/loyalty.velle`, `QualifiedPurchase` and `VipPurchase`

Can one `Purchase` be both a `QualifiedPurchase` and a `VipPurchase`? This is the question V1 asks of two rules over those refinements.

```velle
Tier is one of "basic", "gold", "advocate"   -- a word type: a String with the fact that it is one of the three words

shape Member {
    name: text                                -- not read by the question; no function is written for it
    referrer: one Member?                     -- not read here; an optional reference would add Member.referrer?
    tier: Tier initially "basic"              -- read as the uninterpreted function Member.tier from a record's number to String
}

act Purchase {
    member: one Member                        -- a required reference: Purchase.member, from a record's number to a record's number
    amount: decimal                           -- a decimal: Purchase.amount, from a record's number to Real
}

shape QualifiedPurchase = Purchase where amount >= 100     -- membership becomes (>= (Purchase.amount this) 100.0)
shape VipPurchase = Purchase where member.tier == "gold"   -- membership becomes (= (Member.tier (Purchase.member this)) "gold")
```

`ConditionQuestions.canAllHold("Purchase", [QualifiedPurchase, VipPurchase])` hands the solver the two memberships and the translation's facts:

```smt2
(declare-fun Member.tier (Int) String)
(declare-fun Purchase.member (Int) Int)
(declare-fun this () Int)
(declare-fun Purchase.amount (Int) Real)
(assert (and (>= (Purchase.amount this) 100.0)
     (= (Member.tier (Purchase.member this)) "gold")))

(assert (or (= (Member.tier (Purchase.member this)) "basic")
    (= (Member.tier (Purchase.member this)) "gold")
    (= (Member.tier (Purchase.member this)) "advocate")))
```

Both fields are required, so neither has a presence function, and `Purchase` is the record's own shape, so the shape tests are plainly `true` and drop out. The solver answers that the formulas can hold, and gives values that show it: when this page was written, `this = 2`, `Purchase.amount(2) = 100`, `Purchase.member(2) = 3`, `Member.tier(3) = "gold"`. `ExampleValues.example` builds the records, `Replay.of` makes them and reads both refinements with `eval`, the evaluator agrees, and the answer is `ShownWrong`. A message reads that example as "a Purchase with amount 100 and member the Member below, and a Member with tier "gold"" (`Example.describedInWords`). No unknown was met.

An optional field adds a presence function. The condition of `rule PromoteReferrer when (QualifiedPurchase where member.referrer is some)` in the same file becomes:

```smt2
(declare-fun Member.referrer? (Int) Bool)
(declare-fun Purchase.member (Int) Int)
(declare-fun this () Int)
(declare-fun Purchase.amount (Int) Real)
(assert (and (>= (Purchase.amount this) 100.0)
     (Member.referrer? (Purchase.member this))))
```

### A body that sets a flag: `examples/membership/membership.velle`, `rule ApplyDeposit`

Does firing `ApplyDeposit` take its deposit out of `UnappliedDeposit`? This is the question V2 asks.

```velle
shape Member {
    name: text                       -- not read by the question
    signupEmail: text                -- not read by the question
    plan: one Plan                   -- not read by the question
    referredBy: one Member?          -- not read by the question
    joinedOn: timestamp on create    -- not read by the question
    lastChangedOn: timestamp on update   -- advanced by the write to balance; the condition does not read it
    balance: decimal initially 0     -- written by the body; the condition does not read it
    -- the file declares more fields and derived properties; the question reads none of them
}

shape Deposit {
    member: one Member               -- the record the body writes balance through
    amount: decimal                  -- read by the body's value, not by the condition
    applied: boolean initially false -- read by the condition as the function Deposit.applied, from a record's number to Bool
}

shape UnappliedDeposit = Deposit where not applied   -- before the body: (not (Deposit.applied this))

rule ApplyDeposit when UnappliedDeposit after commit, Hourly {   -- after commit and a schedule, with a `not`: V2 asks
    member.balance = member.balance + amount   -- a Written effect on Member.balance, which the condition does not read
    this.applied = true                        -- a Written effect on Deposit.applied of this: after, applied is (ite (= this this) true (Deposit.applied this))
}
```

`RuleBodyQuestions.staysInItsCondition` asks whether the condition held before, holds after, and the record was not deleted:

```smt2
;; the condition before the body
(declare-fun Deposit.applied (Int) Bool)
(declare-fun this () Int)
(assert (not (Deposit.applied this)))

;; the condition after the body
(assert (not (ite (= this this) true (Deposit.applied this))))

;; the record was not deleted, and the body committed
(assert true)
```

The `ite` is the write: where the written record is `this`, `applied` is `true`; elsewhere it is what it was. The solver answers that these never hold together, and the answer is `Proven`: the rule is guarded. `GuardProofTest`, `a flag the body sets to true is a guard`, pins the same case.

### A body that creates a record: `examples/billing/billing.velle`, `rule EmailReceipt`

Does firing `EmailReceipt` take its receipt out of `UnemailedReceipt`? The condition reads `exists`, which the translation reads as "the collection's count is at least one".

```velle
shape Receipt {
    invoice: one Invoice             -- not read by the question
    sentOn: DateTime                 -- not read by the question
}

shape ReceiptEmail {
    receipt: one Receipt             -- given `this` by the body; the created record's receipt is this record's number
    queuedOn: DateTime               -- given `now` by the body; not read by the condition
}

shape UnemailedReceipt = Receipt where not exists ReceiptEmail for this   -- before: (not (>= (count!0 this) 1)), the count of this receipt's emails

rule EmailReceipt when UnemailedReceipt after commit, Hourly {   -- after commit and a schedule, with a `not`: V2 asks
    ReceiptEmail from { receipt: this, queuedOn: now }             -- a Created effect: a record created!0 with receipt = this
}
```

```smt2
;; the condition before the body
(declare-fun count!0 (Int) Int)
(declare-fun this () Int)
(assert (not (>= (to_real (count!0 this)) 1.0)))

;; the condition after the body
(assert (let ((a!1 (>= (+ (to_real (count!0 this)) (ite (= this this) 1.0 0.0)) 1.0)))
  (not a!1)))

;; a count is not below zero, a receipt with an email has an email that names it, and the created record is a record of its own
(declare-fun ReceiptEmail.receipt (Int) Int)
(declare-fun count!0!record (Int) Int)
(declare-fun created!0 () Int)
(assert (let ((a!1 (=> (>= (to_real (count!0 this)) 1.0)
               (= (ReceiptEmail.receipt (count!0!record this)) this))))
  (and (>= (to_real (count!0 this)) 0.0) a!1 (not (= created!0 this)))))
```

`count!0` is how many `ReceiptEmail` records this receipt has in the state before. `count!0!record` is the record named for that collection: when the count is one or more, it is a `ReceiptEmail` whose `receipt` is this receipt. The body only adds records to the collection, so the count after is the count before plus one for each created record that is among its records. The created `ReceiptEmail`'s `receipt` is `this`, which is the `(= this this)`. The solver answers that the formulas never hold together: `Proven`. `GuardProofTest`, `a record the body creates for this is a guard`, pins the same case.

### The test that pins these examples

`compiler/src/test/kotlin/velle/translation/WorkedExamplesTest.kt` builds each formula above from the example spec named, prints it with `dumpFormula`, and asserts the `assert` lines as this section shows them and the names they declare. It also asserts each answer: `ShownWrong` for `QualifiedPurchase` with `VipPurchase`, with an amount of at least 100 and a member whose tier is `"gold"`, and `Proven` for `ApplyDeposit` and `EmailReceipt`. The values in the solver's example and the step counts are not asserted. When the translation changes what it writes for one of these questions, the test fails, and this section is to be updated with it.

## 7. The questions built on the translation

Each question below is asked through `ConditionProver`, which gives it a solver of its own. [Calling the solver](Calling-the-solver) says how, and what each answer becomes.

**Can these conditions all hold?** `ConditionProver.canAllHold(base, conditions)` asks `ConditionQuestions.canAllHold`: one record `this` of `base`, each condition as a membership (`Condition.Membership`) or as a predicate read in a scope (`Condition.Predicate`), and the translation's facts.

**Do these conditions cover every record?** `ConditionProver.coverEvery(base, conditions)` asks whether a record can meet none of them: `canAllHold` of each condition negated (`ConditionProver.negated`). "Never" means every record meets one.

**Does the body take the record out of its condition?** `ConditionProver.leavesItsCondition(rule)` asks `RuleBodyQuestions.staysInItsCondition`, once for each base shape the condition's records can have. For each, the formulas are the condition in the state before, the condition in the state after, "the body did not delete the record", what the body needs to commit (`succeeded`), and the facts. A rule that fires on `leaving` is not asked, and neither is a rule whose condition names no shape the compiler knows (`NotAsked`).

**Does a firing keep a `never`?** `ConditionProver.keepsTheProhibition(rule, never, moment, assumed)` asks `NeverQuestions.keepsTheProhibition`, for each base of the rule's condition and each base of the prohibition:

- once for a record `forbidden` that was there before, did not meet the prohibition then, was not deleted, and meets it after (`askedOfAnExistingRecord`);
- once for each record the body creates of a shape the prohibition is over, which meets it after (`askedOfTheCreatedRecords`). A creation inside a `for each` makes this "not proven".

`assumed` are the prohibitions taken to hold of every record before the body, the asked one always among them. `AssumedProhibitions.statedForEveryRecord` states each, for every record the question names, as `present(r) implies not membership(r, prohibition)`, for up to three rounds, since stating one names more records. It states each once more for each record of `recordsHeld`, the record named for a collection that holds one or more, which is there exactly when its collection is not empty. `NeverProofTest`, `an order that has a line is an order a prohibition over every line speaks of`, pins a proof that rests on it. Which others are assumed depends on the `FiringMoment` (`assumedProhibitions` and `firingMomentOf` in `validation/NeverProofs.kt`). At `NO_CALLER`, a firing on a schedule or behind `after commit`, it is every prohibition that is not a refusal and reads no clock, and the rule's own condition is also taken to hold before the body unless the rule fires on `leaving` (`Asked.conditionHeld`). At `ANY`, a firing inside a commit's transaction, it is every prohibition that reads no clock, is checked at the act's own commit (`Validator.doorNevers`), and still holds when the rule fires (`holdsWhenFiringInsideATransaction` in `validation/DoorSet.kt`). A constraint checked there reads nothing any rule changes, so it always does. A refusal checked there held of the request that set the rule off, and is assumed only when nothing that can run between the request's commit and the rule changes what it reads: no other rule that fires inside a transaction, a rule written over another request aside, and the rule itself only when it is written over a request and so fires once. A refusal that asks `is held` and is checked where the transaction closes is not assumed. A prohibition that reads the clock is not asked. `NeverProofTest` pins the cases, among them `a nightly rule may read a prohibition a commit-triggered rule must not, since every prohibition holds between transactions` `a request turned away below zero keeps the stored value its rule copies at zero or more`, and `a refusal is not taken to hold before a rule when another rule of the request changes what it reads`.

**Can the body take its own record into another rule's condition?** `ConditionProver.canTakeItsOwnRecordInto(rule, entered, chosenWith)` asks `RuleBodyQuestions.canTakeItsOwnRecordInto`, for each base that the rule's condition and the entered rule's condition share. The formulas are the rule's condition for its record in the state before, the record outside the entered condition before and in it after, the record not deleted, and the body committed. When `chosenWith` is given, the record is also in that rule's condition before, since the two rules were chosen for it at one commit. Only the rule's own record is asked about: a write through a reference takes another record in, and that record gets its own firing. The answer is one of three, `TakingIn`: proven it cannot, not proven, or could not tell. V38 reports the second as an error and the third as advisory A13, and builds no example from either.

## Related pages

- [Calling the solver](Calling-the-solver): how the solver is started, asked, and limited, and what each answer becomes.
- [`checks.md` V9](checks#v9--refinement-overlap-and-exhaustiveness): what the translation covers and does not, in words, and the three answers as an author meets them.
- [`evaluation.md`](evaluation): what the runtime does, which each case of the translation mirrors.
