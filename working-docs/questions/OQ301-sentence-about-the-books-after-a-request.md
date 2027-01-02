# OQ301 — Where a sentence about the books after an act is handled goes

**Status:** opened 2026-12-04 from the costs K1 to K4 of OQ295's decision D3, kept at Dave's request. Investigated 2026-12-05. Needs Dave's decision: D1, D2, D3, and D4 await him. OQ311, built 2026-12-06, has since overtaken much of this file, and sections 2 and 3 still describe the compiler of 2026-12-05. What OQ311 changed, checked 2027-01-01:

- **D1:** the sentence over the stored record now works with nothing written beside it, so the main reason to add a spelling is gone. No spelling was added.
- **D2:** a `never` over a stored field no longer has to be proven. The spec compiles, and the runtime turns away the act that would break the sentence (Reference §21, "Constraints on stored records"; `RulesWorkWithinConstraintsTest`).
- **D3:** the compiler has an advisory, A11 in `checks.md`. Both `73-after-handling-on-request-accepted.velle` and `73-after-handling-refusal-turns-nothing-away-accepted.velle` draw the advisory (`SentenceAboutTheBooksAfterARequestTest`).
- **D4:** the two moments stand. The second half is still open: one `never` over an act and a stored shape together is read where the transaction closes, for the act too (the same test).
- **The table of section 2:** the four files it says do not compile were deleted by OQ311.

**In plain terms:** Since OQ295 a sentence written on an act is read when the act arrives, before anything is done about the act. A product owner who wants "turn the withdrawal away if it would leave the account below zero" is talking about the account after the withdrawal. This OQ decides where that sentence is written, what happens when the compiler cannot prove it, and whether the compiler says anything to an author who writes it in the wrong place.

**See:** Reference §21, "When a prohibition is checked" and "What the compiler checks" (the two moments, and the prescription example) · `evaluation.md`, "The door's moment" (the two moments stated by the shape named) · `checks.md` V10 (what the compiler takes to hold before a rule), V18 (a `never` over an act as an answer), V40 and V41 (what reads the sentences checked when an act arrives) · `patterns.md`, "Three answers to one act" (the advice an author gets today) · `compiler/src/main/kotlin/velle/validation/DoorSet.kt` (`findDoorNevers`, `holdsWhenFiringInsideATransaction`) and `NeverProofs.kt` (`assumedProhibitions`) · `compiler/src/test/kotlin/velle/constraints/SentenceAboutTheBooksAfterARequestTest.kt` (runs every survey file of this OQ) · OQ295 in the settled table of `working-docs/QUESTIONS.md` (the decision whose costs these are) · OQ305 in `working-docs/QUESTIONS.md` (the `is held` refusals, which are not decided here) · OQ53 (validator precision, where a part of D2 may belong)

---

## 1. The premise

Three words from `wiki/Normative/GLOSSARY.md` are used throughout. A *refusal* is a `never` or `requires` over an `act`, which is never stored. A *constraint* is a `never` over a stored shape that the runtime checks. A *guarantee* is a `never` over a stored shape that reads a field a rule assigns, which the compiler proves and the runtime is not asked to check.

Since OQ295 a refusal is read when its act arrives, before any rule of the act runs. A constraint or a guarantee is about the books where the transaction closes, after every rule the act set off has run. So there are two kinds of sentence a product owner can mean:

- a sentence about the act and the books the act finds: "turn a fill away above what is left";
- a sentence about the books the act leaves: "turn the withdrawal away if it would leave the account below zero".

The first kind is settled. This OQ is about the second kind only.

## 2. What runs today

Checked on 2026-12-05 against the branch `oq301`, whose compiler source is the source of `main` at commit f6270fbd, with the jar built from committed source.

Every survey file below is `working-docs/examples/survey/73-after-handling-<name>.velle`, and the table gives `<name>`. Every one is run by `compiler/src/test/kotlin/velle/constraints/SentenceAboutTheBooksAfterARequestTest.kt`, which reads the file itself.

| Survey file | What the file spells | What the compiler says | What the runtime does |
|---|---|---|---|
| `on-request-accepted` | Withdrawal, stored balance, `never (Withdraw where account.balance < 0)` | compiles, no advisory | 50 from 10 goes through and leaves -40. The next withdrawal is turned away. |
| `over-stored-field-refused` | The same with only `never (Account where balance < 0)` | does not compile: `[V10] ... rule 'ApplyWithdrawal' breaks it` | nothing runs |
| `before-and-guarantee-workaround` | The same with `never (Withdraw where amount > account.balance)` added | compiles, the guarantee proven | 50 from 10 is turned away on arrival |
| `over-derived-balance-workaround` | Balance worked out as `openingBalance - sum(withdrawals, amount)`, only `never (Account where balance < 0)` | compiles as a constraint, nothing proven | 50 from 10 is turned away where the transaction closes; the withdrawal record is not kept |
| `named-on-request-workaround` | `balanceAfterwards: decimal = account.balance - amount` on the act; the refusal reads it and the rule assigns it | compiles, the guarantee proven | 50 from 10 is turned away on arrival, quoting `balanceAfterwards < 0` |
| `prescription-proven-workaround` | `never (FillPrescription where quantity > prescription.remaining)` beside `never (Prescription where remaining < 0)` | compiles, the guarantee proven | 5 from 8 goes through, 9 from 8 is turned away on arrival |
| `other-rule-refused` | The same beside a rule over a stored act `Renewal` that adds 30 to `remaining` | does not compile: `[V10] ... rule 'RecordFill' breaks it`, showing a fill of 1 from 0 left | nothing runs |
| `other-rule-as-request-workaround` | The same with `act Renewal` | compiles, the guarantee proven | not run |
| `two-rules-of-one-request-refused` | A budget whose act `Spend` sets off two rules that each change what the refusal over `Spend` reads | does not compile: two `[V10]` messages, each showing a spending of 1 against a limit of 0 | nothing runs |
| `count-on-request-accepted` | Tool lending, `never (Borrow where count(tool.loans where returnedOn is none) > 1)` | compiles, no advisory | the tool is lent twice; the third borrowing is turned away |
| `exists-on-request-workaround` | Tool lending, `never (Borrow where exists (tool.loans where returnedOn is none))` | compiles, no advisory | the tool is lent once |
| `count-over-tool-workaround` | Tool lending, `never (Tool where count(loans where returnedOn is none) > 1)` | compiles, no advisory | the tool is lent once; the second borrowing is turned away where the transaction closes |
| `refusal-turns-nothing-away-accepted` | `never (FillPrescription where prescription.remaining < 0)` beside the proven `never (Prescription where remaining < 0)` | compiles, no advisory | the refusal can never turn a fill away |
| `request-and-record-together-accepted` | One `never` over a shape that an act that is not stored and a stored act both take with `is`, balance worked out from records | compiles, no advisory | the sentence is read where the transaction closes for the act too: 5 from 8 is turned away |
| `request-and-record-assigned-refused` | The same with a stored balance the rules assign | does not compile: `[V10] ... rule 'ApplyWithdrawal' breaks it` | nothing runs |

Five things follow from the table.

1. **Said on the act, the sentence about what the act leaves compiles and turns away the wrong acts.** `on-request-accepted` lets the overdrawing withdrawal through. `count-on-request-accepted` lends the tool twice. The compiler says nothing of either.
2. **Said over the stored record, the sentence works with nothing else written when the value is worked out from records.** `over-derived-balance-workaround` and `count-over-tool-workaround` are one sentence each, checked by the runtime where the transaction closes.
3. **Said over the stored record, the sentence does not compile alone when a rule assigns the value.** `over-stored-field-refused` is the same business sentence as `over-derived-balance-workaround`, and differs only in how the balance is kept. The author must add a sentence on the act about the books the act finds (`before-and-guarantee-workaround`), and the compiler then proves that the two agree.
4. **An act can already name what it leaves.** In `named-on-request-workaround` the act has a derived property `balanceAfterwards`, the refusal reads the property, and the rule stores the property. The arithmetic is written once, the act is turned away on arrival, and the guarantee is proven.
5. **The proof of point 3 is lost to a rule that has nothing to do with the act.** `other-rule-refused` does not compile because of a rule no fill can set off, and the message shows a fill that the refusal turns away. `two-rules-of-one-request-refused` does not compile either, rightly, since a spending of 5 against 0 spent and a limit of 5 does break the books, but each message shows a spending the refusal turns away.

**The examples already use both working spellings.** In `examples/pharmacy/pharmacy.velle`:

- `Fill requires fillNumber == count(prescription.fills where fillNumber <= this.fillNumber)` is the sentence over the stored record, counting the fill the act's rule `RecordFill` made.
- `never (StockLot where onHand < 0)` is the sentence over the stored record, with `onHand` worked out from the fills. The act `FillPrescription` also says the sentence about the books the act finds, `quantity <= lot.onHand`, inside its derived property `dispensable`.
- `never (Drug where reorderPoint < 0)` beside `never (SetReorderPoint where reorderPoint < 0)`, and `never (Prescription where quantity <= 0)` beside `never (CorrectEntry where quantity <= 0)`, are each a guarantee over an assigned field proven from a refusal.

Elsewhere, `never (PeptideBatch where remainingMg < 0)` in `examples/batches/batches.velle` and `never (Member where count(OpenDelinquencyFlag where member == this) > 1)` in `examples/membership/membership.velle` are sentences over the stored record that count what the transaction made. No spec under `examples/` has a sentence written on an act about what the act leaves.

## 3. What to decide

| Label | What the label names |
|---|---|
| D1 | Whether an act gets a spelling that says "after this act is handled" |
| D2 | What the compiler does when a guarantee that rests on a refusal cannot be proven |
| D3 | Whether the compiler says anything about a refusal that can never turn an act away |
| D4 | Whether the two moments stand, and how a `never` over an act and a stored shape together is read |
| K1 | Cost of OQ295's decision D3: a product owner can no longer say on the act "turn it away if, once handled, the books would be so". Decided by D1. |
| K2 | Cost of OQ295's decision D3: said over the stored record, such a sentence is a guarantee the compiler must prove, with nothing checked at run time when it cannot. Decided by D2. |
| K3 | Cost of OQ295's decision D3: two spellings compile silently and mean something other than their author may think. Decided by D3. |
| K4 | Cost of OQ295's decision D3: a `never` is read at a moment that depends on the shape it names. Decided by D4. |
| Option A, B, C | The options of one decision, defined under that decision's heading and used only there |

D1 is first because D2 and D3 rest on it. If an act gets a spelling for "after", an author whose guarantee is not proven has a second place to write the sentence, and the compiler has a place to send an author who wrote it wrongly. D4 comes last: it asks whether the ruling under D1 to D3 stands, and it holds one case the first three do not reach.

### D1. Whether an act gets a spelling that says "after this act is handled"

Does Velle add a spelling on an act that means "turn it away if, once handled, the books would be so"?

**Recommendation: no (option A).** A sentence about the books after an act is a sentence about the books, and it is written over the stored record. An act that needs to be turned away on arrival for what it would leave names that value as a derived property of the act, as `named-on-request-workaround` does. Dave's rule applies: the use is legitimate and the construct on the act is awkward, so the question is whether the construct should exist. The table of section 2 shows it does not need to: every case has a spelling today that compiles and turns away the right acts.

The recommended spelling, `working-docs/examples/survey/73-after-handling-named-on-request-workaround.velle`:

```velle
shape Account as act {                -- a stored act: committing one is the record
    owner: text
    balance: decimal                  -- a stored number; rule ApplyWithdrawal assigns it
}

act Withdraw {                        -- never stored; exists only inside its own transaction
    account: one Account
    amount: decimal
    balanceAfterwards: decimal = account.balance - amount    -- worked out when the act arrives, from the balance it finds
}

never (Withdraw where amount <= 0)                -- a refusal: read when the act arrives

-- a refusal: read when the act arrives, before ApplyWithdrawal runs.
-- It reads "what this act would leave" by the name the author gave the value.
never (Withdraw where balanceAfterwards < 0)

-- a guarantee, since a rule assigns balance: the compiler proves ApplyWithdrawal keeps it,
-- from the refusal above. Weaken the refusal and the spec stops compiling.
never (Account where balance < 0)

rule ApplyWithdrawal when Withdraw {              -- fires for each Withdraw the refusals let through
    account.balance = balanceAfterwards           -- stores the value the refusal read
}
```

Option B against the same spec. The words `once handled` are a placeholder; choosing them would be part of the build.

```velle
shape Account as act {
    owner: text
    balance: decimal                  -- a stored number; rule ApplyWithdrawal assigns it
}

act Withdraw {                        -- never stored
    account: one Account
    amount: decimal
}

-- option B: a refusal marked to be read where the transaction closes, after ApplyWithdrawal.
-- The runtime runs the rule, reads -40, turns the act away, and keeps nothing of it.
-- The compiler proves nothing from this sentence.
never (Withdraw where account.balance < 0) once handled

rule ApplyWithdrawal when Withdraw {
    account.balance = account.balance - amount
}
```

**Option A. No new spelling. The sentence goes over the stored record, or the act names what it would leave.**
- Pro: a refusal keeps one moment. "No rule runs on an act a refusal turns away" stays true of every refusal but one that reads `is held` (`RefusalReadsFieldAnotherRequestAssignsTest`, "no rule runs on a request its refusal turns away").
- Pro: the compiler proves more. A refusal read on arrival is taken to hold before the act's rule, so `never (Account where balance < 0)` is proven. A refusal read where the transaction closes proves nothing (`checks.md` V10).
- Pro: it leans on "a design in which a wrong state cannot be represented beats one in which it is checked", and on "an incoming act is an input to the state, not a member of it".
- Con: a product owner cannot say "this act may not leave the books so, though other acts may" in after-terms. The stored-record sentence binds every act and every rule. The author says it of the books the act finds, or names the value as above.
- Con: naming the value works only when what the act leaves is one expression over what the act finds. When several rules run in turn, the author is left with the sentence over the stored record and D2.
- Con: the wrong placement still compiles silently (D3).

**Option B. A word on a refusal that moves its reading to where the transaction closes.**
- Pro: the product owner's sentence is written as said, on the act, with no arithmetic repeated and nothing to prove.
- Pro: the runtime already reads a `never` over an act where the transaction closes for a refusal that reads `is held` (`RefusalsReadWhereTheTransactionClosesTest`, "a hand-over beside the rule that moves the reference is read where the transaction closes, and goes through when nothing is left pointing at the one who leaves"). OQ305 could use the same word, so that the moment is always written and never worked out from the spec. That is OQ305's to decide.
- Con: the rules run on an act that is then turned away. An error raised inside a rule reaches the caller in place of the refusal (`evaluation.md`, "The door's moment", the worked example of the plate).
- Con: the compiler proves nothing from such a refusal, V40 does not read it, and the act's description loses its "is refused when" sentence (`compiler/src/main/kotlin/velle/ActDescription.kt`). An author who writes `never (Account where balance < 0)` beside it still gets the V10 message.
- Con: it brings back, behind a word, the reading OQ295 removed, and a refusal again has two moments. It leans against "a design in which a wrong state cannot be represented beats one in which it is checked".

#### Proposed changes

For option A:

- `wiki/Normative/patterns.md`, "Three answers to one act": gains the act that names what it would leave, with `balanceAfterwards` as the example.
- `wiki/Reference/Reference-21-never.md`, "A refusal reads the books as the act finds them": the last bullet gains the same spelling beside "belongs on the stored record".
- `skills/velle-design/references/prohibitions.md` §2: the same.

For option B: a trailing clause on `never` and `requires` in the grammar and `wiki/Normative/grammar.md`; `DoorSet.kt` reads the clause; `checks.md` V10, V40, V41 and `evaluation.md` say which refusals are read where the transaction closes.

**Decided:**

### D2. What the compiler does when a guarantee that rests on a refusal cannot be proven

When a `never` over a stored field is not proven, does the spec still fail to compile, with nothing checked at run time in its place?

This depends on D1. Under D1's option A the stored record is the only place for a sentence about the books after an act, so what happens when the proof fails decides whether the sentence can be said at all. Under option B the author has the marked refusal to fall back on, and this decision matters less.

**Recommendation: yes, the spec does not compile (option A), with two repairs.** The message stops showing an act the refusal turns away, and the compiler stops counting a rule the act cannot set off.

`working-docs/examples/survey/73-after-handling-other-rule-refused.velle`:

```velle
shape Prescription as act {
    drugName: text
    remaining: integer                -- a stored number; RecordFill lowers it, AddRenewal raises it
}

act FillPrescription {                -- the act to fill
    prescription: one Prescription
    quantity: integer
}

-- a refusal: read when a FillPrescription arrives
never (FillPrescription where quantity > prescription.remaining)

-- a guarantee: the compiler must prove it of RecordFill and of AddRenewal
never (Prescription where remaining < 0)

rule RecordFill when FillPrescription {                           -- fires at the act's own commit
    prescription.remaining = prescription.remaining - quantity    -- today: "breaks it", shown with quantity 1 and remaining 0,
}                                                                 -- a fill the refusal turns away

shape Renewal as act {                -- a stored act: the renewal is kept as a record
    prescription: one Prescription
}

-- fires inside a Renewal's transaction, never inside a fill's. It is written over a stored shape,
-- so the compiler counts it as able to run between a fill's arrival and RecordFill, and stops
-- taking the refusal to hold when RecordFill runs (holdsWhenFiringInsideATransaction, DoorSet.kt).
rule AddRenewal when Renewal {
    prescription.remaining = prescription.remaining + 30
}
```

With `act Renewal` the same spec compiles (`73-after-handling-other-rule-as-request-workaround.velle`). `73-after-handling-two-rules-of-one-request-refused.velle` is the case where the compiler is right that the books can be broken.

**Option A. The spec does not compile, as today, with the two repairs.**
- Pro: a guarantee stays a proof. An author who writes `never (Account where balance < 0)` and forgets to say who is turned away is told at compile time, with a withdrawal that breaks it, and answers by writing the refusal. That exchange is the product owner and engineer conversation Velle exists to capture.
- Pro: the act is turned away on arrival with the author's own sentence about the act, and no rule runs on it.
- Pro: it leans on "a design in which a wrong state cannot be represented beats one in which it is checked".
- Con: the same business sentence compiles alone when the value is worked out from records and does not when a rule assigns the value (`over-derived-balance-workaround` against `over-stored-field-refused`). Which one the author gets is decided by how the number is kept, not by anything the author said about the sentence.
- Con: the first repair is real work. Deciding which rules an act can set off was left unbuilt in OQ295 because `RuleGraphGen.mayFire` names no rule for a rule written over an act (`RefusalsReadWhereTheTransactionClosesTest`, "the rule graph's edges name no rule for a rule written over a request itself"). Until it is built, the author's way out is `act Renewal`, which gives up the stored renewal.

**Option B. An unproven guarantee compiles, and the runtime checks it where the transaction closes when the rule fires inside an act's transaction.**
- Pro: the sentence over the stored record can always be said once, however the value is kept. The reference runtime already reads such a sentence where the transaction closes (`RefusalReadsFieldAnotherRequestAssignsTest`, "a refusal written over what its own request's rule leaves never turns a fill away, and the sentence over the record does", run with the validator left out).
- Con: every guarantee an act's rule breaks becomes an act turned away at run time. `compiler/src/test/resources/diagnostics/V10-guarantee-broken.velle` would compile and turn away every `Suspend`. The compiler stops finding the mistake a guarantee exists to find.
- Con: it leans against "a design in which a wrong state cannot be represented beats one in which it is checked", and it removes the difference between a guarantee and a constraint that Dave's principle on the three kinds of prohibition names.
- Con: a rule on a schedule has no caller to turn away, so `checks.md` V29 would still demand the proof there, and one sentence would be proven for some rules and checked for others.

**Option C. The author says, per sentence, that the runtime may check it.** A trailing clause on the `never`, by a word to be chosen, makes the sentence a constraint for rules that fire inside an act's transaction.
- Pro: the author chooses, and a guarantee stays the default.
- Con: it is a marker that silences a proof, where `compiler/CLAUDE.md` asks for an explicit spelling. The explicit spelling exists today: keep the value as records and work the number out, as `over-derived-balance-workaround` does.
- Con: one more word on `never` whose only meaning is "the compiler could not prove this".

#### Proposed changes

For option A:

- `compiler/src/main/kotlin/velle/validation/NeverObligationCheck.kt` and `NeverProofs.kt`: when a rule is shown to break a guarantee only because a refusal over its act was not taken to hold, the message says so and names the rule that changes what the refusal reads. A new catalogued spec under `compiler/src/test/resources/diagnostics/`, and `wiki/Normative/diagnostics.md` regenerated.
- `compiler/src/main/kotlin/velle/validation/DoorSet.kt`, `holdsWhenFiringInsideATransaction`: a rule the act cannot set off inside its transaction is not counted. The answer must name too many rules, never too few. This may be better opened as an OQ of its own under "Validator proofs", beside OQ53.
- `wiki/Normative/checks.md` V10: the sentence "no other rule that fires inside a transaction does, a rule written over another act aside" follows the narrower test.
- `compiler/src/test/kotlin/velle/constraints/SentenceAboutTheBooksAfterARequestTest.kt`: the test over `other-rule-refused` turns round to "compiles", and the test over `two-rules-of-one-request-refused` holds the new message.

For option B or C: `NeverObligationCheck.kt` stops adding the V10 error for a rule that fires inside an act's transaction (for C, only under the clause); Reference §21 and `checks.md` V10 say which sentences are proven and which are checked.

**Decided:**

### D3. Whether the compiler says anything about a refusal that can never turn an act away

Does the compiler advise on a refusal that the spec's own sentences about the books show can never turn an act away?

This depends on D1. Under D1's option A the advisory sends the author to the stored record. Under option B it can also name the marked spelling.

Dave has already turned down a warning on `never (FillPrescription where quantity > prescription.remaining)`, which reads correct. Nothing here brings one back: the advisory proposed is drawn only by a refusal that does nothing.

**Recommendation: yes, for that one case, and nothing wider (option B).**

`working-docs/examples/survey/73-after-handling-refusal-turns-nothing-away-accepted.velle`:

```velle
shape Prescription as act {
    drugName: text
    remaining: integer                -- a stored number; rule RecordFill lowers it
}

act FillPrescription {                -- the act to fill
    prescription: one Prescription
    quantity: integer
}

-- a refusal about what the act finds: read on arrival; turns a fill of 9 from 8 away
never (FillPrescription where quantity > prescription.remaining)

-- a refusal its author meant as "after this fill". Read on arrival, it asks whether the stored
-- prescription is below zero. The guarantee below says no stored prescription ever is.
-- today: compiles with no message. option B: an advisory that it can never turn a fill away.
never (FillPrescription where prescription.remaining < 0)

-- a guarantee: proven from the first refusal, so it holds of the books every act finds
never (Prescription where remaining < 0)

rule RecordFill when FillPrescription {
    prescription.remaining = prescription.remaining - quantity
}
```

**Option A. The compiler says nothing.**
- Pro: nothing to build, and no advisory to get wrong.
- Con: a sentence that does nothing stays in the spec looking like a rule of the business.

**Option B. An advisory when a refusal can never turn an act away.** The compiler asks whether any act can meet the refusal's condition while every constraint and guarantee of the spec holds of the books the act finds. When none can, the advisory names the refusal and the sentence that rules it out, and says that a sentence about what an act leaves belongs over the stored record. Removing the refusal silences the advisory.
- Pro: it leans on "the compiler advises when the meaning is defined but the author may not have intended it". The meaning is defined: the refusal is read on arrival and is never met.
- Pro: it cannot be drawn by a refusal that turns even one act away, so it cannot be drawn by the spelling Dave read as correct.
- Pro: V41 already takes the prohibitions over stored records to hold before an act (`checks.md` V41), so the question is one the compiler already knows how to put.
- Con: it catches less than K3 names. `never (Withdraw where account.balance < 0)` with no guarantee beside it does turn an act away, the one after the overdraft (`on-request-accepted`). `never (Borrow where count(tool.loans where returnedOn is none) > 1)` turns the third borrowing away (`count-on-request-accepted`). Neither is useless, so neither draws the advisory. Both stay silent.
- Con: which refusals in `examples/` would draw it is not known until the check exists. That is a work item, to be run before the advisory is merged.

**Option C. An advisory on any refusal that reads only what its own act's rule changes.**
- Pro: it would catch both spellings of K3.
- Con: it is drawn by `never (Borrow where exists (tool.loans where returnedOn is none))` (`exists-on-request-workaround`), which is the correct spelling. This is the warning Dave turned down, in a wider form.

#### Proposed changes

For option B:

- A new advisory in `compiler/src/main/kotlin/velle/validation/`, with the next free number in `wiki/Normative/checks.md` (A11), its test, and its entry in the page.
- `wiki/Reference/Reference-21-never.md`, "A refusal reads the books as the act finds them": one sentence saying the compiler advises on a refusal that the sentences about the books show is never met.
- `compiler/src/test/kotlin/velle/constraints/SentenceAboutTheBooksAfterARequestTest.kt`: the test over `refusal-turns-nothing-away-accepted` holds the advisory's text.

**Decided:**

### D4. Whether the two moments stand, and how a `never` over an act and a stored shape together is read

Does it stand that a `never` over an act is read when the act arrives, and a `never` over a stored shape where the transaction closes? And is a `never` over both together read for each as if written over that shape alone?

This depends on D1 only in wording: under D1's option B, "when the act arrives" gains "unless the refusal is marked".

**Recommendation: yes to both.**

*The first half.* The wiki already states the two moments by the shape named (`evaluation.md`, "The door's moment"; Reference §21, "When a prohibition is checked"). V18's sentence that a `never` is "the stronger statement" is gone: `checks.md` V18 now says a `never` over the act and a rule's condition read one state, and that a sentence which must also turn away the act whose own consequences would create the configuration is a constraint over the stored shape. No page under `wiki/` or `skills/` still holds the old sentence. So the first half changes nothing if the answer is yes. If the answer is no, OQ295's decision D3 is reopened, and D1 to D3 of this file fall away.

- Pro of standing: every sentence on an act means what its words say, no rule runs on an act turned away, and the compiler proves guarantees from refusals (D1, option A).
- Con of standing: an author must know that the shape a `never` names decides the moment. The table of section 2 is what that costs: two spellings that compile and turn away the wrong acts.
- Pro of reversing: one meaning for every `never`, as ruled on 2026-10-14.
- Con of reversing: `never (FillPrescription where quantity > prescription.remaining)` again turns away fills its author meant to let through, which is why Dave chose as he did.

*The second half.* One case does not follow the ruling today. `working-docs/examples/survey/73-after-handling-request-and-record-together-accepted.velle`:

```velle
shape Account as act {
    owner: text
    openingBalance: decimal
    balance: decimal = openingBalance - sum(postings, amount)    -- worked out from the postings on file
}

shape Posting {                       -- the record a movement leaves
    account: one Account
    amount: decimal
}

shape Movement {                      -- declares what Withdraw and Fee share (Reference §9)
    account: one Account
    amount: decimal
}

act Withdraw is Movement {            -- never stored
}

shape Fee is Movement as act {        -- a stored act
}

-- one sentence over an act and a stored act together.
-- today: the compiler treats the whole sentence as a constraint, since Movement is not over
--        acts only (isOverRequestsOnly, Model.kt). The runtime reads it where the transaction
--        closes, for Withdraw too: 5 from 8 is turned away, because the posting has been made
--        and 5 is above 3.
-- recommended: for Withdraw the sentence is read when the act arrives, and 5 from 8 goes
--        through, as it does when the sentence is written over Withdraw alone. For Fee nothing changes.
never (Movement where amount > account.balance)

rule ApplyWithdrawal when Withdraw {
    Posting from { account: account, amount: amount }
}

rule ApplyFee when Fee {
    Posting from { account: account, amount: amount }
}
```

With a stored balance the same sentence does not compile at all, because the act's half is asked of the rules as a guarantee (`73-after-handling-request-and-record-assigned-refused.velle`). A union with an act in it does not compile for another reason (V17, `compiler/src/main/kotlin/velle/validation/RelationshipCoherenceCheck.kt`), so a shape taken with `is` is the only way to write such a sentence. No spec under `examples/` has one (`RefusalsReadWhereTheTransactionClosesTest`, "no constraint in the example specs is over a request and a kept shape together").

**Option A. Each shape that takes the named shape is read as if the sentence were written over that shape alone, and the compiler advises that the sentence has two moments.** Writing the sentence once per shape silences the advisory and changes nothing else.
- Pro: the ruling has no exception by this route. An act is never held to a sentence after its own rules because a stored shape happens to share the sentence.
- Pro: it leans on the principle on advisories: the meaning is defined, the author may not have meant two moments, and the explicit spelling is two sentences.
- Con: one line of the spec is read at two moments. The advisory is what tells the author.
- Con: the compiler keeps its list of sentences checked on arrival per `never`. It would have to keep the list per `never` and shape.

**Option B. Leave it: the whole sentence is read where the transaction closes.**
- Pro: nothing to build.
- Con: the same words over an act mean one thing alone and another when a stored shape shares them, with no message.

**Option C. The spec does not compile, and the message asks for one sentence per shape.**
- Pro: no line of a spec has two moments.
- Con: it is an error on a statement whose meaning is defined, against the principle on errors. A sentence that reads only the shared fields and nothing a rule changes, such as `never (Movement where amount <= 0)`, means the same at both moments and would have to be exempted.

#### Proposed changes

For the first half, answered yes: none.

For the second half, option A:

- `compiler/src/main/kotlin/velle/validation/DoorSet.kt`: a `never` over a shape taken with `is` is placed for each shape that takes it; for an act that is not stored, as a refusal.
- `compiler/src/main/kotlin/velle/validation/NeverObligationCheck.kt`: the act's half asks no proof of the rules.
- A new advisory, with its number and entry in `wiki/Normative/checks.md` and its test, drawn only when the two halves are read at different moments and the sentence reads something a rule changes.
- `wiki/Reference/Reference-21-never.md` and `wiki/Reference/Reference-09-Composing-refinements.md`, "Sharing a field across shapes": one sentence each.
- `compiler/src/test/kotlin/velle/constraints/SentenceAboutTheBooksAfterARequestTest.kt`: the two tests over the `request-and-record` survey files turn round.

**Decided:**

## 4. The build, once decided

Not written until D1 to D4 are decided. It gathers the "Proposed changes" lists of the options chosen.

## 5. Work items

- [ ] After Dave answers D1 to D4, write section 4 from the lists of the options chosen, and mirror it here.
- [ ] If D2 is option A, ask the managing session whether the narrower test in `holdsWhenFiringInsideATransaction` is built here or opened as an OQ of its own under "Validator proofs".
- [ ] If D3 is option B, run the new check over every spec under `examples/` before the advisory is merged, and list each refusal that draws it.
- [x] Merge the branch `oq301`, which held the survey files numbered 73 and `SentenceAboutTheBooksAfterARequestTest.kt`.
- [ ] In the settling commit, delete the eleven survey files numbered 73 that are left and their README rows with `tools/work`, and rewrite `SentenceAboutTheBooksAfterARequestTest.kt` to hold its specs itself.
