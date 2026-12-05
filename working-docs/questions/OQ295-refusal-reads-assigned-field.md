# OQ295 — What the compiler does with a refusal that reads a field a rule assigns

**Status:** opened 2026-12-04 from the build of OQ289. Investigated 2026-12-04. Needs no decision: D1 to D4 are decided, and the work items in section 6 are the build. Section 5 keeps the costs of D3 and D4 that Dave wants looked into further, with what the build found of each. Built on the branch `oq295` on 2026-12-04, examples not yet run. The settling commit waits until each cost still open has an OQ of its own.

**In plain terms:** A spec can say "turn this request away when it asks for more than the record allows". Today the compiler refuses the whole spec as soon as any rule, of any request, changes the number the sentence compares against. So a pharmacy cannot both turn away a fill above the prescription's quantity and let staff correct a mistyped quantity.

**See:** Reference §21, "Three kinds of prohibition" and "What the compiler checks" (what a refusal is and the two moments it is checked) · `checks.md` V10 (the error this OQ is about) and V40 (reads only the prohibitions checked at the door) · `evaluation.md`, "An exposed call" and "The door's moment" (the door and the transaction end) · `GLOSSARY.md`, "refusal" and "door" · `compiler/src/main/kotlin/velle/validation/NeverObligationCheck.kt` (draws the error) · `compiler/src/main/kotlin/velle/validation/DoorSet.kt` (decides which prohibitions are checked at the door) · `examples/pharmacy/pharmacy.velle`, act `CorrectEntry` (the use the error blocks) · OQ185 in the settled table of `working-docs/QUESTIONS.md` (gave the error its wording) · OQ289 in the settled table (a refusal checked at the door bounds what its rule writes) · OQ211 in `working-docs/QUESTIONS.md` (whether to advise on a refusal that reads records its own request creates) · OQ53 (the file this OQ brings up to date)

---

## 1. The premise

A refusal is a `never` over a transient act. A transient act is a request: it exists only inside its own transaction and is never stored (Reference §4; `checks.md` V17 refuses a rule that creates one). So a refusal is read only while its own request is being handled, and it binds only that request. The record the request leaves carries no trace of it (Reference §21).

Two things follow, and they are the whole premise of this OQ.

1. **No rule can break a refusal afterwards.** A guarantee is a `never` over stored records, so a rule that changes a field it reads can leave a stored record in the forbidden state, and the compiler must prove the rule does not. A refusal has no stored record. When a rule of another request later changes the field, there is nothing the refusal can be broken by. There is nothing to prove.
2. **The only thing a rule can change about a refusal is the moment it is read.** The meaning of every prohibition is the state the transaction settles to (`evaluation.md`, "The door's moment"). The door, the moment after the request is inserted and before any rule runs, is where that check is done early when the verdict cannot change. A rule fired inside the request's own transaction that changes what the refusal reads makes the two moments differ. A rule of another request cannot.

Today the compiler does not use either fact. `checkNeverReadsNoAssignedField` in `compiler/src/main/kotlin/velle/validation/NeverObligationCheck.kt` takes every field any rule in the spec assigns, and when a refusal reads one of them it adds the V10 error and stops. It does not ask which request the rule belongs to. The wording, "the compiler cannot yet check a refusal that reads a field a rule assigns", is from OQ185, which only renamed the message and left the question of accepting such a refusal open.

## 2. What runs today

Checked against HEAD (commit 70d5f33e) on 2026-12-04, with the jar built from committed source.

**The compiler refuses the spec.** `working-docs/examples/survey/73-refusal-reads-assigned-field-refused.velle` is the pharmacy cut down: a `Prescription` with `quantity`, the transient act `FillPrescription` with the refusal `never (FillPrescription where quantity <= 0 or quantity > prescription.quantity)`, and the transient act `CorrectEntry` whose rule `ApplyCorrection` assigns `prescription.quantity`. The compiler says, and says nothing else:

> [V10] a 'never' over the request 'FillPrescription' reads 'Prescription.quantity', which rule 'ApplyCorrection' assigns, and the compiler cannot yet check a refusal that reads a field a rule assigns. Read a field no rule assigns, or derive 'quantity' from the records the rule writes; a refusal that reads records the request's own rules create is checked after those rules run, so it sees them (Reference §21)

The test `the validator refuses the spec for the refusal alone` in `compiler/src/test/kotlin/velle/RefusalReadsFieldAnotherRequestAssignsTest.kt` pins it, over the same spec written into the test (`correctedPrescription`).

**The same error is the only thing between the pharmacy and a corrected quantity.** With `quantity: integer` added to the act `CorrectEntry` of `examples/pharmacy/pharmacy.velle`, `never (CorrectEntry where quantity <= 0)` beside it, and `prescription.quantity = quantity` added to rule `ApplyCorrection`, the compiler gives this one message and no other (test `the pharmacy correcting a prescription's quantity is refused for the refusal alone`, same file). The guarantee `never (Prescription where quantity <= 0)` is proven, as OQ289 left it.

**The runtime already does the right thing.** With the validator left out, the same spec runs (test `a fill above a quantity that a correction lowered is refused and nothing of it is stored`, same file):

- A prescription allows 30. A fill of 30 is accepted.
- A correction to 10 is accepted. The refusal over `FillPrescription` says nothing of it, because no `FillPrescription` exists in the correction's transaction.
- A fill of 20 is refused, quoting `quantity > prescription.quantity`. A fill of 10 is accepted.
- The stored fills are 30 and 10. The fill of 30 was right when it was accepted and stays. That is what "a refusal binds the caller, not the books" means.

**Where the runtime reads the refusal.** `findDoorNevers` in `compiler/src/main/kotlin/velle/validation/DoorSet.kt` puts a prohibition at the door only when it reads nothing that any rule in the whole spec writes, creates, or deletes. It does not ask which request the rule belongs to either. So in the survey spec the refusal over `FillPrescription` is read where the transaction closes, after rule `RecordFill` has run (test `a refusal that reads a field another request's rule assigns is not among those checked at the request's own commit`, same file). The verdict is the same, since `RecordFill` does not touch `Prescription.quantity`. What differs is everything that reads the list of prohibitions checked at the door. D2 is about that.

**A refusal that reads a field its own request's rule assigns is read after the rule.** With `remaining` on the prescription, rule `RecordFill` writing `prescription.remaining = prescription.remaining - quantity`, and the refusal `never (FillPrescription where quantity > prescription.remaining)`, a fill of 5 from 8 remaining is refused: the refusal reads the 3 the rule leaves (test `a refusal that reads a field its own request's rule assigns is read after the rule has run`, same file). Written over what the rule leaves, `never (FillPrescription where prescription.remaining < 0)`, the same spec accepts 5 from 8 and refuses 4 from 3 (test `a refusal written over what its own request's rule leaves turns away the fill that would leave less than nothing`, same file). D3 is about that.

**What stays as it is.** A `never` over a stored shape that reads a field a rule assigns is a guarantee and is proven rule by rule. A spec whose refusal reads through `is held` already compiles, and the refusal is read where the transaction closes (`checks.md` V10, last sentence). A spec whose refusal reads records its own request's rules create already compiles too, and that refusal is read where the transaction closes as well (`RefusalReadsAssignedFieldTest`, "a refusal derived from the returns sees the loan its own request creates"). None of the decisions below changes these.

## 3. What to decide

| Label | The decision |
|---|---|
| D1 | Whether a spec compiles when a refusal reads a field that only another request's rule assigns |
| D2 | Whether such a refusal is checked at the door |
| D3 | When a refusal is read, if a rule of its own request changes what it reads: always when the request arrives (option A), where the transaction closes (option B), or not at all, with the error kept (option C) |
| D4 | What a hand-over written with `is held` becomes, if D3 is option A |

### D1. A spec compiles when a refusal reads a field that only another request's rule assigns · Decided 2026-12-04

Does a spec compile when one of its refusals reads a field a rule assigns, and no rule that the refusal's own request can set off assigns that field? Today the compiler stops with a V10 error.

**Recommendation: yes.** The refusal is read once, while its own request is handled, and binds only that request. No rule of another request can break it afterwards, because nothing of the request is stored. The compiler has nothing to prove and the runtime has nothing new to check.

The spec, `working-docs/examples/survey/73-refusal-reads-assigned-field-refused.velle`, with what the compiler would do with each line:

```velle
act Prescription {                    -- a stored act: committing one is the record
    drugName: text
    quantity: integer                 -- how much the prescriber allows per fill; rule ApplyCorrection assigns it
}

-- a guarantee, since a rule assigns quantity: proven from the refusal over CorrectEntry (OQ289)
never (Prescription where quantity <= 0)

transient act FillPrescription {      -- the request to fill; exists only inside its own transaction
    prescription: one Prescription    -- the prescription the fill is against
    quantity: integer                 -- how much this fill asks for
}

-- a refusal: read once, when a FillPrescription arrives, against the prescription as it stands then.
-- today: the V10 error, because ApplyCorrection assigns Prescription.quantity.
-- with D1: the spec compiles. No FillPrescription is stored, so no later correction can make this false of anything.
never (FillPrescription where quantity <= 0 or quantity > prescription.quantity)

shape Fill {                          -- the record a fill leaves
    prescription: one Prescription
    quantity: integer                 -- copied from the request; says nothing about the refusal that passed
}

rule RecordFill when FillPrescription {                               -- fires at every FillPrescription's commit
    Fill from { prescription: prescription, quantity: quantity }      -- creates the record; touches no field the refusal reads
}

transient act CorrectEntry {          -- the request to correct a mistyped quantity; another request
    prescription: one Prescription
    quantity: integer
}

never (CorrectEntry where quantity <= 0)    -- a refusal that reads only the request: checked at the door

rule ApplyCorrection when CorrectEntry {    -- fires only inside a CorrectEntry's transaction, never inside a fill's
    prescription.quantity = quantity        -- the assignment that draws the V10 error today
}
```

**If we do it**
- Pro: the act `CorrectEntry` of `examples/pharmacy/pharmacy.velle` can correct a prescription's quantity, which its comment says it cannot today. Any system where one request compares itself against a field another request edits can be written: an order line against an editable stock limit, a booking against an editable capacity.
- Pro: nothing new to prove and nothing new to check. The runtime's behaviour is already right (§2, the test with the correction).
- Pro: it leans on two principles as they stand. "A `never` declares a prohibition: a refusal (binds the caller, over a transient act), a constraint (binds the books), or a guarantee (binds the spec's own rules, proven)": the error treats a refusal as if it bound the rules. "The compiler errors when a statement's meaning is undefined": the meaning here is defined, and it is the one the author intends, so neither an error nor an advisory is called for.
- Con: a product owner may read the refusal as a promise about the books: "no fill is ever above its prescription's quantity". It is not. After a correction from 30 to 10, the stored fill of 30 stands. That is what a refusal means everywhere in Velle already, and an author who wants the promise about the books writes a constraint over `Fill` (`patterns.md`, "Three answers to one request"). Accepting this spelling makes the difference easier to walk into.
- Con: the V10 error and its catalogued spec `compiler/src/test/resources/diagnostics/V10-refusal-reads-assigned-field.velle` lose this case. Whether the error survives at all depends on D3.

**If we don't**
- Pro: nothing changes, and no author meets the difference between a refusal and a promise about the books through this spelling.
- Con: the gap stays. The author's ways round it are all worse. Drop the half of the refusal that reads the field, and fills above the prescription's quantity are accepted. Forbid the correction, as the pharmacy does today, and a typing error needs a new order. Record each correction as a record of its own and compute the quantity from the latest one, which bends the model to suit the compiler.
- Con: the compiler keeps refusing a statement whose meaning is defined, against the principle on errors.

#### Proposed changes

- `compiler/src/main/kotlin/velle/validation/NeverObligationCheck.kt`: a refusal that reads a field a rule assigns no longer draws the V10 error when no rule its own request can set off inside the transaction assigns that field.
- `wiki/Normative/checks.md` V10: the sentence "A refusal that reads a field a rule assigns is an error" is replaced with which such refusals compile and why.
- `wiki/Reference/Reference-21-never.md`, "What the compiler checks": the paragraph "A refusal may not yet read a field a rule assigns" is replaced by one saying a refusal reads the books as they stand when the request arrives, with the pharmacy's fill and correction as the example, and that the record it leaves is not held to it.
- `examples/pharmacy/pharmacy.velle`: act `CorrectEntry` gains `quantity`, rule `ApplyCorrection` assigns `prescription.quantity`, and the comment above the act loses its sentence about V10. The example's generated output is regenerated.
- `working-docs/examples/survey/73-refusal-reads-assigned-field-refused.velle` is deleted in the settling commit, and its README line removed with `tools/work`.
- `compiler/src/test/kotlin/velle/RefusalReadsFieldAnotherRequestAssignsTest.kt`: the two tests that pin the error become tests that the spec validates.

**Decided:** yes, Dave, 2026-12-04.

### D2. A refusal that only another request's rule can change is checked at the door · Decided 2026-12-04

When D1 is yes: is such a refusal checked at the door, by deciding per request which rules can change what it reads, instead of across the whole spec?

**Recommendation: yes.** The verdict is the same at either moment, which is exactly the door's condition in `evaluation.md` ("the door is where the end check can be done early with the same verdict"). Today's test, "no rule anywhere in the spec changes what it reads", is wider than that condition needs for a refusal, because a refusal is read only inside its own request's transaction. The narrower test: a refusal is at the door when no rule that its own request can set off inside the transaction writes, creates, or deletes what it reads. Rules on a schedule and rules behind `after commit` run in transactions of their own and do not count. A constraint keeps today's test, since any request can reach a stored record.

Without this, D1 alone moves the refusal to the transaction end the moment another request's rule assigns the field, and four things read the list of prohibitions checked at the door:

1. **Proofs of guarantees (OQ289).** A rule fired by a request may rest only on the refusals checked at the door. The same spec with fills counted, and what the compiler does:

```velle
act Prescription {
    drugName: text
    quantity: integer                 -- rule ApplyCorrection assigns it
    dispensed: integer initially 0    -- rule RecordFill adds each fill to it
}

never (Prescription where quantity <= 0)     -- a guarantee: proven from the refusal over CorrectEntry
never (Prescription where dispensed < 0)     -- a guarantee: needs "every fill's quantity is above zero"

transient act FillPrescription {
    prescription: one Prescription
    quantity: integer
}

-- one sentence, two halves. The second half reads Prescription.quantity, so the whole refusal
-- leaves the door once ApplyCorrection exists, and RecordFill may no longer rest on the first half.
never (FillPrescription where quantity <= 0 or quantity > prescription.quantity)

rule RecordFill when FillPrescription {
    prescription.dispensed = prescription.dispensed + quantity    -- not proven to keep dispensed >= 0
}

transient act CorrectEntry {
    prescription: one Prescription
    quantity: integer
}

never (CorrectEntry where quantity <= 0)     -- reads only the request: at the door

rule ApplyCorrection when CorrectEntry {
    prescription.quantity = quantity         -- takes the fill's refusal off the door, spec-wide
}
```

   Today this spec draws two messages: the V10 error of this OQ, and "rule 'RecordFill'" not keeping `(Prescription where dispensed < 0)` (test `a guarantee that rests on the refusal is not proven while the refusal is checked where the transaction closes` in `compiler/src/test/kotlin/velle/RefusalReadsFieldAnotherRequestAssignsTest.kt`). With D1 alone the second message would remain. The author's way out is to split the sentence in two, `never (FillPrescription where quantity <= 0)` and `never (FillPrescription where quantity > prescription.quantity)`, after which only the V10 error is left (test `the same guarantee is proven once the half that reads no assigned field is a refusal of its own`, same file). With D2 the one sentence is at the door and the guarantee is proven as written.
2. **V40.** The check that the prohibitions over an act do not between them forbid every request reads only those at the door (`checks.md` V40). A refusal moved to the end is no longer read by it.
3. **What an act's description says.** `compiler/src/main/kotlin/velle/ActDescription.kt` writes "is refused when" sentences from the prohibitions at the door only. That text is what a tool an AI assistant calls is shown. A refusal moved to the end drops out of it.
4. **What the rules see.** A rule fired by the request runs before a refusal that is read at the end. Rule `RecordFill` would create a `Fill` above the prescription's quantity before the fill is turned away. Nothing of it is stored, but an error raised inside a rule on such a state reaches the caller in place of the refusal the author wrote (`evaluation.md`, "The door's moment", the worked example of the plate).

**If we do it**
- Pro: adding a rule to one request never changes when another request's refusal is read, what the compiler proves from it, or what the act's description says. Without it, adding rule `ApplyCorrection` silently changes all four items above for `FillPrescription`.
- Pro: the compiler proves more. Every guarantee that rests on such a refusal stays proven (item 1).
- Pro: it leans on "a design in which a wrong state cannot be represented beats one in which it is checked": the rules of the request never run on a request the refusal forbids.
- Con: the compiler must work out which rules a request can set off inside its transaction, and the answer must err toward naming too many rules, never too few. A rule left out wrongly would put a refusal at the door that the request's own handling changes, and the refusal would be read too early. `RuleGraphGen.mayFire` in `compiler/src/main/kotlin/velle/RuleGraphGen.kt` works this out for the rule graph; the build must show it errs the safe way before the door rests on it.
- Con: the door stops being one list for the whole spec. `velle compare` reports a prohibition that moved to or from the door (`compiler/src/main/kotlin/velle/Consequences.kt`), and it would follow the per-request answer.

**If we don't**
- Pro: D1 is then a deletion of one branch in `NeverObligationCheck.kt` and nothing else.
- Pro: the door keeps its one simple test.
- Con: the four items above. The first is a spec that stops compiling when a rule is added to an unrelated request, with a message about a guarantee that names neither that rule nor the refusal that moved. The author's way out is to split a sentence in two for a reason the business does not have.

#### Proposed changes

- `compiler/src/main/kotlin/velle/validation/DoorSet.kt`: a refusal is at the door when no rule its own request can set off inside the transaction writes, creates, or deletes what it reads. A constraint keeps today's test.
- `wiki/Normative/evaluation.md`, "An exposed call" and "The door's moment", `wiki/Normative/checks.md` V10 and V40, `wiki/Normative/GLOSSARY.md` "door" and "refusal", and `wiki/Reference/Reference-21-never.md` "What the compiler checks": "nothing any rule writes, creates, or deletes" becomes, for a refusal, "nothing a rule the request sets off writes, creates, or deletes".
- `compiler/src/test/kotlin/velle/RefusalReadsFieldAnotherRequestAssignsTest.kt`: the door test and the guarantee test turn round: the refusal is at the door, and the guarantee over `dispensed` is proven with the refusal written as one sentence.
- A test that a refusal is not at the door when a rule reached only through a second rule of its request changes what it reads.

**Decided:** yes, Dave, 2026-12-04. Later the same day D3 was decided as option A, under which every refusal is checked at the door except one that reads `is held` (D4), so the per-request test of this section is not built: a refusal that only another request's rule can change is at the door because every such refusal is.

### D3. When a refusal is read, if a rule of its own request changes what it reads · Decided 2026-12-04

Is a refusal always read against the books as they stood when the request arrived, before any rule of the request runs?

This section was rewritten on 2026-12-04, after Dave read the spelling `never (FillPrescription where quantity > prescription.remaining)` as correct and asked what a warning on it would be for. The first version asked only whether such a spec compiles with the refusal read where the transaction closes. That is option B below.

**Recommendation: option A, with D4 answered alongside it.** The sentence an author writes over a request reads as a statement about the request and the books it arrives at. Today's reading, after the request's own rules, makes the plain sentence mean something else, and a warning would only tell the author so. Option A makes the sentence mean what it says, and leaves "after the request is handled" to a sentence over the stored record.

The spec that shows the difference is `fillLowersWhatIsLeft` in `compiler/src/test/kotlin/velle/RefusalReadsFieldAnotherRequestAssignsTest.kt`:

```velle
act Prescription {
    drugName: text
    remaining: integer                -- how much is left to dispense; rule RecordFill lowers it
}

transient act FillPrescription {      -- the request to fill
    prescription: one Prescription
    quantity: integer
}

-- reads Prescription.remaining, which RecordFill, fired by this same request, assigns.
-- today: the V10 error.
-- option A: read when the request arrives. A fill of 5 from 8 goes through; a fill of 9 from 8 is turned away.
-- option B: read after RecordFill. A fill of 5 from 8 is turned away, because the refusal reads the 3 left, and 5 > 3.
never (FillPrescription where quantity > prescription.remaining)

-- the same business sentence written over what the rule leaves.
-- today: the V10 error.
-- option A: read when the request arrives, so it reads 8 and never turns a fill away. Under A this sentence
--           belongs on the record: never (Prescription where remaining < 0).
-- option B: read after RecordFill. A fill of 5 from 8 leaves 3 and goes through; a fill of 4 from 3 is turned away.
never (FillPrescription where prescription.remaining < 0)

rule RecordFill when FillPrescription {                           -- fires at every FillPrescription's commit
    prescription.remaining = prescription.remaining - quantity    -- the assignment both refusals read
}
```

The tests `a refusal that reads a field its own request's rule assigns is read after the rule has run` and `a refusal written over what its own request's rule leaves turns away the fill that would leave less than nothing`, in that file, hold what the runtime does today with the validator left out, which is option B.

**What the specs hold today.** `compiler/src/test/kotlin/velle/RefusalsReadWhereTheTransactionClosesTest.kt` lists every refusal of the specs under `examples/` and `working-docs/examples/survey/` (tests `the refusals of the example and survey specs that are read where the transaction closes` and `of the forty-six refusals in the example and survey specs twenty-four are checked at the request's own commit`). Of 46 refusals, 24 are checked at the door today and 22 are read where the transaction closes. Of those 22:

| Group | Count | Which |
|---|---|---|
| The verdict is the same at either moment | 18 | what each reads is changed only by a rule of another request or a rule on a schedule; one more, `HireStaff requires actor to be Administrator` in `examples/pharmacy/pharmacy.velle`, reads `Staff`, which its own rule creates, but the new record cannot change the actor's role |
| The author meant the books before the request | 0 | none in the specs; three in tests and documentation, below |
| The author meant the books after the request's rules | 4 | every one reads `is held`; D4 |

Three sentences an author would write for the books before the request, each of which today's reading turns against its author:

- `never (FillPrescription where quantity > prescription.remaining)`, above.
- `never (FillPrescription where fillNumber != prescription.fillsRecorded + 1)`. `wiki/Normative/evaluation.md` ("The door's moment"), `wiki/Normative/patterns.md` ("Three answers to one request"), and the comment above `FillPrescription` in `examples/pharmacy/pharmacy.velle` all tell the author not to write it, because read after the fill is recorded it turns away every correctly numbered request. The pharmacy writes `Fill requires fillNumber == count(...)` on the stored fill instead.
- `never (Borrow where exists (tool.loans where not exists (returns)))` in `compiler/src/test/kotlin/velle/RefusalReadsAssignedFieldTest.kt` ("a refusal derived from the returns sees the loan its own request creates"), which today turns away every borrowing.

**Option A. A refusal is always read when the request arrives.**
- Pro: each of the three sentences above means what it says. The pharmacy's fill number can be stated on the request.
- Pro: there is no spelling that compiles and turns away requests its author meant to let through, so nothing needs a warning. OQ211, which asks about a warning for a refusal that sees records its own request creates, is settled by it.
- Pro: no rule is ever run on a request a refusal forbids. It leans on "a design in which a wrong state cannot be represented beats one in which it is checked", on "an incoming act is an input to the state, not a member of it", and on "a refusal binds the caller".
- Pro: D2's per-request test is not needed for a refusal. Every refusal is at the door, so the compiler places one without reading any rule. The test `the rule graph's edges name no rule for a rule written over a request itself` shows that `RuleGraphGen.mayFire`, which D2 was to rest on, names no rule at all for the rule of survey file 73, so D2 as decided needs more work than its section says.
- Pro: the compiler proves more and describes more. The proofs of V10 may take every refusal that reads no clock as holding before a rule its request fires. V40 reads every refusal over an act. An act's description gains its "is refused when" sentence for the 22 refusals that lack one today (`compiler/src/main/kotlin/velle/ActDescription.kt`).
- Pro: the V10 error and its catalogued spec are deleted outright. The change to the runtime is small: `findDoorNevers` in `compiler/src/main/kotlin/velle/validation/DoorSet.kt` gains "or it is a refusal". No refusal was found that can only be read after the rules: a derived property of the request, its parts, its actor, and its `initially` fields are all in place when the request is committed. V17 forbids a rule creating a request, so "when the request arrived" is always the request's own commit.
- Con: a product owner can no longer say on the request "turn it away if, once handled, the books would be so". They say it of the books before, which repeats the rule's arithmetic (`quantity > prescription.remaining` beside `remaining - quantity`), or they say it over the stored record.
- Con: said over the stored record, a sentence that reads a field a rule assigns is a guarantee, which the compiler must prove, and there is nothing to fall back on at run time when it cannot. The test `a sentence over a stored field the request's rule assigns is a guarantee, and nothing but a refusal checked at the commit proves it` shows `never (Prescription where remaining < 0)` alone does not compile today, and that the same arithmetic is proven once a refusal at the door bounds the quantity. Under A the refusal `quantity > prescription.remaining` is at the door, so that proof is expected to go through; it cannot be tried without changing the compiler.
- Con: two spellings change what they mean with no message. `never (Borrow where count(tool.loans where not exists (returns)) > 1)`, which the V10 message and Reference §21 advise today, would let the second borrowing through and turn away the third. `never (FillPrescription where prescription.remaining < 0)` would never turn a fill away. Both are in tests, none in the specs under `examples/`. The constraint `never (Tool where count(loans where not exists (returns)) > 1)` compiles today and turns the second borrowing away (test `a constraint over the tool compiles today and turns the second borrowing away where the transaction closes`).
- Con: the four refusals that read `is held` have nothing to meet the rule with. That is D4.
- Con: it reverses a ruling. `wiki/Normative/evaluation.md` records, from 2026-10-14, that the end of the transaction is what a prohibition means and the door is an early check with the same verdict. Under A a `never` is read at a moment that depends on the shape it names: a request, when it arrives; a stored shape, where the transaction closes. V18's sentence that a `never` is "the stronger statement, refusing even the act that would create the configuration" stops being true of a refusal.

**Option B. The spec compiles, and such a refusal is read where the transaction closes.** This is what the runtime does today with the validator left out.
- Pro: one meaning for every prohibition, as ruled on 2026-10-14. No spec or test changes what it means.
- Pro: "turn it away if, once handled, the books would be so" stays a sentence over the request, checked at run time with nothing to prove. The `is held` refusals keep working.
- Con: `never (FillPrescription where quantity > prescription.remaining)` compiles and turns away fills its author meant to let through. The compiler would need an advisory for it, and an explicit spelling that silences the advisory (OQ211).
- Con: D2's per-request test is needed, with the extra work named under A.
- Con: the compiler does not prove a guarantee from a refusal read at the end, since it is not taken as holding before the rule's body (`checks.md` V10).

**Option C. The error stays for a refusal that reads what its own request's rule assigns.** D1 and D2 are built and nothing else.
- Pro: no author ships a refusal that turns away good requests, and nothing changes what it means.
- Con: neither spelling over `remaining` can be written. The message's "cannot yet check" stays untrue, since the runtime checks it today.
- Con: a refusal over records its request creates and a refusal over fields its request assigns keep different answers for the same situation.

#### Proposed changes

For option A:

- `compiler/src/main/kotlin/velle/validation/DoorSet.kt`: every refusal is checked at the door. D2's per-request test is not built.
- `compiler/src/main/kotlin/velle/validation/NeverObligationCheck.kt`: the refusal branch and `refusalReadsAssignedField` are removed; a refusal draws nothing from V10.
- `compiler/src/main/kotlin/velle/validation/NeverProofs.kt`, `assumedProhibitions`: every refusal over the act that reads no clock is taken to hold before a rule the request fires.
- `compiler/src/test/resources/diagnostics/V10-refusal-reads-assigned-field.velle` is deleted, and `wiki/Normative/diagnostics.md` regenerated.
- `compiler/src/test/kotlin/velle/RefusalReadsAssignedFieldTest.kt`, `RefusalReadsFieldAnotherRequestAssignsTest.kt`, `RefusalsReadWhereTheTransactionClosesTest.kt`, and `NeverProofTest.kt` ("a refusal that reads records the rule creates ... is not taken to hold before the rule"): each test that holds today's reading is turned round, and the two spellings that change meaning are rewritten over the stored shape.
- `wiki/Normative/evaluation.md` ("An exposed call", "The door's moment"), `wiki/Normative/checks.md` V10, V18, V40, and V41, `wiki/Normative/GLOSSARY.md` ("door", "refusal"), `wiki/Reference/Reference-21-never.md`, `wiki/Normative/patterns.md` ("Three answers to one request"), and `skills/velle-design/references/prohibitions.md` §2: a refusal is read when the request arrives; a constraint, where the transaction closes.
- `examples/pharmacy/pharmacy.velle`: the comment above `FillPrescription` loses its warning, and the fill number may be stated on the request.
- `working-docs/QUESTIONS.md`: OQ211 is settled by this, and is closed with `tools/work` in the settling commit.
- What D4 decides for the four `is held` refusals.

For option B, the list of this section's first version: the V10 branch removed, the catalogued spec deleted, the wiki text on the error replaced by "read where the transaction closes", and OQ211 reworded to cover assigned fields.

**Decided:** option A, Dave, 2026-12-04: a refusal is always read when the request arrives. He read `never (FillPrescription where quantity > prescription.remaining)` as correct and saw no use for a warning on it.

### D4. What a hand-over written with `is held` becomes, if D3 is option A · Decided 2026-12-04

If a refusal is always read when the request arrives, how does an author say "turn the hand-over away if anything still points at the one who leaves"?

This decision is asked only if D3 is option A. `examples/moderation/moderation.velle` has the case, cut down here:

```velle
act Seller {
    name: text
}

act Payout {
    seller: one Seller                 -- a required reference: while it points at a seller, that seller is held
    amount: decimal
}

transient act HandOverAndClose {       -- "hand this payout to another seller and close the first account"
    payout: one Payout
    departing: one Seller
    successor: one Seller
}

-- today: read where the transaction closes, after ApplyHandOver has moved the payout. The request goes
--        through when nothing is left pointing at the departing seller, and is turned away when the
--        departing seller is owed another payout.
-- D3 option A, with nothing else decided: read when the request arrives. The payout still points at the
--        departing seller, so every hand-over is turned away.
never (HandOverAndClose where departing is held)

rule ApplyHandOver when HandOverAndClose {
    payout.seller = successor          -- the reference is moved off the departing seller
    delete departing                   -- and the seller is deleted
}
```

The test `a hand-over read before its rule runs is turned away, since the reference it hands over still holds the one who leaves` in `compiler/src/test/kotlin/velle/RefusalsReadWhereTheTransactionClosesTest.kt` holds the second reading. The four refusals of this kind are in `examples/moderation/moderation.velle` (`HandOverAndClose`), `working-docs/examples/survey/24-delete-and-hand-over-one-request.velle` (`ReplaceManager`), and `24-delete-and-point-at-one-rule-accepted.velle` and `24-delete-and-point-at-two-rules-refused.velle` (`CloseAccount`, whose own rule creates a `Listing` that points at the seller it deletes).

There is no other spelling today. The condition form, `rule ApplyHandOver when (HandOverAndClose where departing is not held)`, is refused by V24 (`HeldRecordTest`, "a rule that deletes on a condition may not also point a required reference at that shape"). No sentence over a stored shape says "no required reference points at a deleted record".

**No recommendation yet.** What the runtime does today with a transaction that closes with a required reference pointing at a deleted record, when the spec has no `is held` sentence, has not been checked against a test. That is a work item (§6), and the recommendation follows it.

**Option A. A refusal that reads `is held` stays read where the transaction closes.**
- Pro: all four specs keep working as written. V10 already treats a read through `is held` apart.
- Con: "a refusal is always read when the request arrives" is then not always true, and an author must know which reads move the moment.
- Con: the last two refusals stay a spelling that compiles and turns away every request, as `24-delete-and-point-at-one-rule-accepted.velle` does today with no message.

**Option B. The runtime turns away any transaction that closes with a required reference pointing at a deleted record, and the author writes nothing.**
- Pro: a record left pointing at a deleted one cannot be stored, whatever the spec says. It leans on "a design in which a wrong state cannot be represented beats one in which it is checked".
- Pro: D3's rule has no exception.
- Con: the author no longer chooses how the violation is treated, which leans against "for each `never` the author chooses whether a violation is refused at the door or recorded as a finding; the language never decides that". The rejection must still reach a human with what was rejected and why.
- Con: `is held` read on a request then says only what holds when the request arrives, and the four specs are rewritten without their refusal.

#### Proposed changes

For option A:

- `compiler/src/main/kotlin/velle/validation/DoorSet.kt`: a refusal that reads `is held` is read where the transaction closes when a rule its request fires can change which records hold the one asked about. Every other refusal is checked at the door (D3).
- `wiki/Normative/evaluation.md` ("The door's moment"), `wiki/Normative/checks.md` V10 and V24, and `wiki/Reference/Reference-21-never.md`: the one read that moves a refusal to where the transaction closes is `is held`, with the hand-over of `examples/moderation/moderation.velle` as the example.
- `examples/moderation/moderation.velle` and the three survey files numbered 24 keep their refusals as written. The comment above `HandOverAndClose` says why this refusal is read after the rule.

**Decided:** option A, Dave, 2026-12-04: a refusal that reads `is held` stays read where the transaction closes.

## 4. The build, once decided

The build is the "Proposed changes" list of D3 for option A, the list of D4 for option A, and from D1's list the changes to `examples/pharmacy/pharmacy.velle` (act `CorrectEntry` corrects a quantity), the survey file, and the tests. D2's list is not built. In order:

1. Tests first: each test that holds today's reading is rewritten to the reading decided, and fails.
2. `DoorSet.kt`, then `NeverObligationCheck.kt` and `NeverProofs.kt`, then the runtime's check at the door and at the close, which follow `DoorSet.kt`.
3. The two spellings that change meaning are rewritten over the stored shape wherever a test, a wiki page, a message, or the design skill's references advise them.
4. The wiki pages and the design skill's references.
5. The examples: the pharmacy's `CorrectEntry` and its fill number, and the moderation comment.

## 5. Costs of D3 and D4 to look into further

Dave, 2026-12-04: the cons of the options chosen for D3 and D4 warrant further investigation and are kept here. Each has a label. The build does not settle them; the settling commit gives each one that is still open an OQ of its own (§6), so that none is lost when this file is deleted.

| Label | The cost | From |
|---|---|---|
| K1 | A product owner can no longer say on the request "turn it away if, once handled, the books would be so". They say it of the books before, which repeats the rule's arithmetic, or over the stored record. | D3, option A |
| K2 | Said over the stored record, a sentence that reads a field a rule assigns is a guarantee the compiler must prove, with nothing to fall back on at run time when it cannot. `never (Prescription where remaining < 0)` beside a refusal at the door is expected to be proven and has not been tried. | D3, option A |
| K3 | Two spellings change what they mean with no message: `never (Borrow where count(tool.loans where not exists (returns)) > 1)`, which the V10 message and Reference §21 advise today, and `never (FillPrescription where prescription.remaining < 0)`. A spec written before the change gets no word from the compiler. | D3, option A |
| K4 | The ruling of 2026-10-14 in `wiki/Normative/evaluation.md` is reversed for a refusal: a `never` is read at a moment that depends on the shape it names. V18's sentence that a `never` is the stronger statement stops being true of a refusal. | D3, option A |
| K5 | "A refusal is always read when the request arrives" is not always true: one that reads `is held` is read where the transaction closes, and an author must know that this read moves the moment. | D4, option A |
| K6 | A refusal that reads `is held` whose own rule creates a record pointing at the one it deletes compiles and turns away every request, with no message (`working-docs/examples/survey/24-delete-and-point-at-one-rule-accepted.velle`). | D4, option A |
| K7 | What the runtime does with a transaction that closes with a required reference pointing at a deleted record, in a spec with no `is held` sentence, is not held by any test. D4's option B rested on it and was not chosen; the answer still says whether K5's exception is needed at all. | D4 |

### What the build found

Found on 2026-12-04, with the build of section 6 committed on the branch `oq295`. Each row names the test that shows it, under `compiler/src/test/kotlin/velle/`.

| Label | Where it stands | What the build found |
|---|---|---|
| K1 | Still open | A sentence about what the request leaves, said on the request, turns nothing away. `TransientActTest`, "a never over the request reads the account as the request finds it, and a request it refuses commits nothing": a withdrawal that overdraws the account goes through, and the next request is turned away. "a never over the account turns away the request whose withdrawal would overdraw it" holds the spelling over the stored record. |
| K2 | Settled for the case named, open beyond it | `never (Prescription where remaining < 0)` beside `never (FillPrescription where quantity > prescription.remaining)` is proven (`RefusalsReadWhereTheTransactionClosesTest`, "a sentence over a stored field the request's rule assigns is a guarantee, and the refusal read when the request arrives proves it"). The refusal is taken to hold before a rule only when nothing that can run between the request's commit and the rule changes what the refusal reads. Any other rule that fires inside a transaction and changes it, unless it is written over another request, leaves the guarantee unproven, whether or not the request can set that rule off (`NeverProofTest`, "a refusal is not taken to hold before a rule when another rule of the request changes what it reads"). |
| K3 | Still open | Both spellings compile with no message and mean something else. `RefusalReadsAssignedFieldTest`, "a refusal that counts on the request's own loan being there lets a second borrowing through, since it is read before the loan is made". `RefusalReadsFieldAnotherRequestAssignsTest`, "a refusal written over what its own request's rule leaves never turns a fill away, and the sentence over the record does". |
| K4 | Still open | `wiki/Normative/evaluation.md` ("The door's moment") and `checks.md` V18 now state the two moments by the shape named. V18 still counts a `never` over the act as an answer, and the rule's condition and the `never` now read one state. |
| K5 | Still open, and wider than written | A refusal that reads `is held` keeps the test every prohibition had before the build. So its moment depends on the whole spec: with no rule that changes what holds a record it is read when the request arrives, and adding such a rule to any request moves it to where the transaction closes (`RefusalsReadWhereTheTransactionClosesTest`, "a hand-over read before its rule runs is turned away, since the reference it hands over still holds the one who leaves", and "a hand-over beside the rule that moves the reference is read where the transaction closes, and goes through when nothing is left pointing at the one who leaves"). |
| K6 | Still open | Unchanged by the build (`HeldRecordTest`, "a rule that points a new record at the record it deletes is refused on every request"). |
| K7 | The test is written; the question it feeds is open | With no `is held` sentence the validator refuses the rule (V24). With the validator left out, the runtime accepts the request, deletes the record, and stores the pointing record, whose required reference then reads as absent (`RefusalsReadWhereTheTransactionClosesTest`, "with no is held sentence the validator refuses a rule that deletes a held record, and the runtime alone would store a required reference to a record that is gone"). So nothing at run time stands in for the refusal, and D4's option B would need a new check where the transaction closes. |

## 6. Work items

- [x] Bring `working-docs/questions/OQ53-validator-precision.md` up to date: its finding P5 (the roster row and the entry under "What has left this file") was built by OQ289 and `never (Drug where reorderPoint < 0)` is proven; its line citing `working-docs/examples/survey/73-transient-refusal-not-assumed-refused.velle` names a file that no longer exists, and number 73 now belongs to this OQ's survey file.
- [x] Check whether anything under `apis/` commits several requests in one transaction, which would change what "when the request arrives" means, and report it before building if so. Checked 2026-12-04: nothing does. REST (`apis/spring/src/main/kotlin/velle/api/spring/VelleRestController.kt`), GraphQL (`apis/graphql/src/main/kotlin/velle/api/graphql/VelleGraphQL.kt`, one call per mutation field), the tools an AI assistant calls (`apis/mcp/src/main/kotlin/velle/api/mcp/ActTools.kt`), and a scenario (`apis/json/src/main/kotlin/velle/api/scenario/ScenarioRun.kt`) all go through `VelleApi.commit` or `VelleApi.check` in `apis/json/src/main/kotlin/velle/api/VelleApi.kt`, one request per call. Each call is one transaction of its own (`ActCommitter.commit` in `compiler/src/main/kotlin/velle/ActCommitter.kt`), and `Envelope.open` refuses a transaction opened inside another.
- [x] Rewrite the tests to the reading decided (§4, step 1). The tests that sections 2 and 3 cite by name were rewritten in place in `RefusalReadsAssignedFieldTest.kt`, `RefusalReadsFieldAnotherRequestAssignsTest.kt`, `RefusalsReadWhereTheTransactionClosesTest.kt`, and `NeverProofTest.kt`, so several of those names no longer exist; the listing of refusals now reads the specs under `examples/` only.
- [x] Build `DoorSet.kt`, `NeverObligationCheck.kt`, `NeverProofs.kt`, and the runtime's checks (§4, step 2), with the `is held` reading of D4. Deciding which rules a request fires can change who holds a record must name too many rules, never too few; `RuleGraphGen.mayFire` names no rule for a rule written over a request itself (`RefusalsReadWhereTheTransactionClosesTest`, "the rule graph's edges name no rule for a rule written over a request itself"), so it cannot be rested on alone. Built 2026-12-04 with this reading of D4: a refusal that reads `is held` keeps the test every prohibition had before this build, so it is read where the transaction closes when any rule of the spec, of whichever request, writes, creates, or deletes what it reads, and at the request's own commit otherwise, where the verdict is the same. No rule is left out, since none is asked which request fires it. `never (CloseAccount where seller is held)` in `examples/moderation/moderation.velle` therefore stays read where the transaction closes, though only rules of other requests change what it reads. The proofs of V10 take a refusal checked at the commit as holding before a rule only when nothing that can run between the commit and the rule changes what the refusal reads (`holdsWhenFiringInsideATransaction` in `DoorSet.kt`; `NeverProofTest`, "a refusal is not taken to hold before a rule when another rule of the request changes what it reads"). V41 no longer asks a rule against a refusal checked at the commit.
- [x] Rewrite the two spellings that change meaning, wherever they are advised (§4, step 3). The count over the request's loans was advised by the V10 message, which is gone, and by Reference §21, which now gives the refusal with `exists` and the constraint over `Tool`. The tests hold each spelling as it now reads (`RefusalReadsAssignedFieldTest`, `RefusalReadsFieldAnotherRequestAssignsTest`). The design skill's `prohibitions.md` §2 and `relationships.md` §3 say the same.
- [x] Update the wiki pages and the design skill's references (§4, step 4).
- [x] Update `examples/pharmacy/pharmacy.velle` and `examples/moderation/moderation.velle` (§4, step 5). The pharmacy's act `CorrectEntry` corrects the quantity. Its fill number stays on the record `Fill` and is not also stated on the request: with `FillPrescription requires fillNumber == prescription.fillsRecorded + 1` added, V41 can no longer settle rule `RecordFill` against three prohibitions and says so in three notes, which `TransactionConsistencyTest`, "the example a run is given keeps every prohibition and has every required field, so the pharmacy's fills and counts draw no note", forbids. The sentence on the request is run in `RefusalReadsFieldAnotherRequestAssignsTest`, "a fill number stated on the request is read against the fills on file before the request's own fill is recorded". The hand-written callers of `NewCorrectEntry` (`examples/pharmacy/output/src/test/kotlin/velle/PharmacyFlowTest.kt`, `Givens.kt`, and `examples/pharmacy/app/src/main/kotlin/velle/pharmacy/PharmacySeed.kt`) pass a quantity; they are not compiled on the branch.
- [x] Report to the managing session that OQ211 is settled by this build, for it to close with `tools/work`. Reported 2026-12-04: its spelling, `never (Borrow where exists (tool.loans where not exists (returns)))`, now lets the first borrowing through and turns the second away (`RefusalReadsAssignedFieldTest`).
- [x] Try K2 once the build allows it: a test that `never (Prescription where remaining < 0)` beside the refusal `quantity > prescription.remaining` is proven, or the message it draws. It is proven (section 5, "What the build found").
- [x] Write the test K7 asks for (section 5, "What the build found").
- [x] Before the settling commit, report to the managing session what the build found of K1 to K7, for it to open an OQ with `tools/work open` for each that is still open. The settling commit is not made until each has its tag. Reported 2026-12-04; the findings are in section 5, "What the build found". The settling commit waits on the tags.
- [ ] Delete `working-docs/examples/survey/73-refusal-reads-assigned-field-refused.velle` and its README line in the settling commit.
