# OQ311 — What the open questions about prohibitions have in common

**Status:** opened 2026-12-06 from chat. Needs Dave's decision, but none is put yet: sections 1 to 5 are for Dave to read first, and section 6 is one reading of them, mine, to argue with. Nothing is built and no new spec was written; every spec below is already on `main` and run by a test.

**In plain terms:** An author writes one sentence, "an account is never below zero". Whether the overdrawing withdrawal is turned away, let through, or the whole spec fails to compile depends today on things the author did not say about that sentence: how the balance is kept, which shape the sentence names, and what rules exist elsewhere in the spec. Each open question repairs one of those. This file puts them side by side.

**See:** OQ301, OQ305, OQ307, OQ81, OQ279, OQ280, OQ282, OQ283, and OQ53 in `working-docs/QUESTIONS.md` (the questions gathered here) · Reference §21, "When a prohibition is checked" and "Three kinds of prohibition" (the rules as documented) · `wiki/Normative/evaluation.md`, "The door's moment" · `wiki/Normative/checks.md` V10, V29, V38, V41 (four checks that each do something different when they cannot prove) · `compiler/src/test/kotlin/velle/SentenceAboutTheBooksAfterARequestTest.kt`, `HeldRefusalMomentTest.kt`, `HeldRecordTest.kt`, `RulesKeepOneRecordLimitTest.kt` (the tests that run the specs below)

---

## 1. The spec the first pairs start from

Everything in sections 2 and 3 is about this one small spec, `working-docs/examples/survey/73-after-handling-over-stored-field-refused.velle`. Three words are used for its parts from here on.

- **The stored account** is `Account`. It is declared `act`, so committing one keeps it as a record.
- **The request** is `Withdraw`. It is declared `transient act`, so it is not kept. It exists only while it is being handled.
- **The balance** is `Account.balance`. Here it is a number kept on the record, and the rule `ApplyWithdrawal` assigns it.

```velle
act Account {                         -- the stored account: committing one keeps it as a record
    owner: text
    balance: decimal                  -- the balance: a number kept on the record
}

transient act Withdraw {              -- the request: handled and not kept
    account: one Account              -- the stored account the withdrawal is from
    amount: decimal
}

never (Withdraw where amount <= 0)    -- names the request, so it is read when a Withdraw arrives, before any rule runs

-- "an account is never below zero". It names the stored account, so it is about the records on file.
-- A rule assigns `balance`, so the compiler must prove the rule keeps this sentence. It cannot,
-- and this spec does not compile. Section 3 shows what the author can change, and what each change does.
never (Account where balance < 0)

rule ApplyWithdrawal when Withdraw {              -- fires for each Withdraw that is let through
    account.balance = account.balance - amount    -- assigns the balance
}
```

## 2. The labels

| Label | What it names |
|---|---|
| P1 | Pair: the `never` over `Account` of section 1, once with `balance` assigned by a rule as it is there, and once with `balance` worked out from records of each withdrawal. Section 3, Spec B against Spec A. |
| P2 | Pair: the same condition, `balance < 0`, written once over the request `Withdraw` and once over `Account`. Section 3, Spec C against Spec A. |
| P3 | Pair: a prescription spec whose `never` is proven, with and without a rule over a stored act that no fill can set off. Section 4. |
| P4 | Pair: `never (CloseAccount where seller is held)`, with and without a rule on another request. Section 4. |
| P5 | Pair: one `never` written over the request `Withdraw` alone, and over a shape that `Withdraw` and a stored act `Fee` both take with `is`. Section 4. |
| P6 | A table, not a pair: the checks that each do something different when the compiler can neither prove a `never` nor show it broken. Section 4. |
| Spec A, B, C, D | The four spellings of "an account is never below zero" in section 3. Spec B is the spec of section 1. |
| Q1, Q2, Q3 | The three questions of section 5 |

Two moments are named throughout, in the words of Reference §21. "When the request arrives" is before any rule of the request has run. "Where the transaction closes" is after every rule the request set off has run.

## 3. Four spellings of one sentence (P1 and P2)

All four say "an account is never below zero" about a withdrawal of 50 from an account holding 10. Each is a file under `working-docs/examples/survey/`, run by `SentenceAboutTheBooksAfterARequestTest.kt`.

| Spec | Sentence written over | Balance kept as | Compiler | The withdrawal of 50 from 10 |
|---|---|---|---|---|
| A | the stored account | worked out from records | compiles, proves nothing | turned away where the transaction closes |
| B | the stored account | a number a rule assigns | does not compile (V10) | nothing runs |
| C | the request | a number a rule assigns | compiles, says nothing | goes through and leaves -40 |
| D | both | a number a rule assigns | compiles, proves the first from the second | turned away when it arrives |

**P1 is A against B.** The sentence is the same line. The only difference is how the number is kept.

**P2 is A against C.** The condition is the same. The only difference is the shape the sentence names.

Spec A, `73-after-handling-over-derived-balance-workaround.velle`:

```velle
act Account {                         -- a stored act
    owner: text
    openingBalance: decimal
    balance: decimal = openingBalance - sum(withdrawals, amount)    -- worked out from the withdrawals on file; nothing assigns it
}

shape Withdrawal {                    -- the record a withdrawal leaves
    account: one Account              -- gives Account its `withdrawals`
    amount: decimal
}

transient act Withdraw {              -- the request; not stored
    account: one Account
    amount: decimal
}

never (Withdraw where amount <= 0)    -- over a request: read when the request arrives

-- over a stored shape, and no rule assigns `balance`: a constraint.
-- The runtime reads it where the transaction closes, after ApplyWithdrawal.
-- 50 from 10 is turned away and the Withdrawal record is not kept.
never (Account where balance < 0)

rule ApplyWithdrawal when Withdraw {
    Withdrawal from { account: account, amount: amount }    -- creates the record the balance is worked out from
}
```

Spec B, `73-after-handling-over-stored-field-refused.velle`:

```velle
act Account {
    owner: text
    balance: decimal                  -- a stored number; rule ApplyWithdrawal assigns it
}

transient act Withdraw {
    account: one Account
    amount: decimal
}

never (Withdraw where amount <= 0)    -- over a request: read when the request arrives

-- over a stored shape, and a rule assigns `balance`: a guarantee.
-- The compiler must prove ApplyWithdrawal keeps it, cannot, and the spec does not compile:
-- "[V10] ... rule 'ApplyWithdrawal' breaks it: firing for a Withdraw with ... amount 0.5, and an Account with balance 0".
-- The runtime is never asked.
never (Account where balance < 0)

rule ApplyWithdrawal when Withdraw {
    account.balance = account.balance - amount    -- the assignment that makes the sentence above a guarantee
}
```

Spec C, `73-after-handling-on-request-accepted.velle`:

```velle
act Account {
    owner: text
    balance: decimal                  -- a stored number; rule ApplyWithdrawal assigns it
}

transient act Withdraw {
    account: one Account
    amount: decimal
}

never (Withdraw where amount <= 0)

-- over a request: a refusal, read when the request arrives, before ApplyWithdrawal.
-- It asks whether the account is below zero already. 50 from 10 goes through and leaves -40.
-- The next withdrawal, of any amount, is turned away. The compiler says nothing.
never (Withdraw where account.balance < 0)

rule ApplyWithdrawal when Withdraw {
    account.balance = account.balance - amount
}
```

Spec D, `73-after-handling-before-and-guarantee-workaround.velle`, is what an author writes today:

```velle
act Account {
    owner: text
    balance: decimal                  -- a stored number; rule ApplyWithdrawal assigns it
}

transient act Withdraw {
    account: one Account
    amount: decimal
}

never (Withdraw where amount <= 0)

-- a refusal about the balance the request finds; it repeats the rule's arithmetic the other way round
never (Withdraw where amount > account.balance)

-- a guarantee: the compiler proves ApplyWithdrawal keeps it, taking the refusal above as holding when the rule runs
never (Account where balance < 0)

rule ApplyWithdrawal when Withdraw {
    account.balance = account.balance - amount
}
```

The same two pairs exist for a count. `never (Borrow where count(tool.loans where returnedOn is none) > 1)` lends a tool twice (`73-after-handling-count-on-request-accepted.velle`), and `never (Tool where count(loans where returnedOn is none) > 1)` lends it once (`73-after-handling-count-over-tool-workaround.velle`).

## 4. Three more pairs, and one table

### P3. A proof lost to a rule that no fill can set off

`73-after-handling-other-rule-refused.velle`. Without the last two declarations the spec compiles and the guarantee is proven (`73-after-handling-prescription-proven-workaround.velle`). With them it does not compile. With `transient act Renewal` in place of `act Renewal` it compiles again (`73-after-handling-other-rule-as-request-workaround.velle`).

```velle
act Prescription {
    drugName: text
    remaining: integer                -- a stored number; RecordFill lowers it, AddRenewal raises it
}

transient act FillPrescription {      -- the request to fill
    prescription: one Prescription
    quantity: integer
}

never (FillPrescription where quantity > prescription.remaining)    -- a refusal: read when a fill arrives

never (Prescription where remaining < 0)                            -- a guarantee: to be proven of both rules

rule RecordFill when FillPrescription {
    prescription.remaining = prescription.remaining - quantity      -- proven to keep the guarantee, from the refusal, while the spec ends here
}

-- the difference: a stored act and a rule over it. No fill sets this rule off.
act Renewal {
    prescription: one Prescription
}

-- The compiler counts any rule not written over a request as able to run between a fill's arrival and RecordFill.
-- So it stops taking the refusal to hold when RecordFill runs, and RecordFill now "breaks" the guarantee:
-- "[V10] ... rule 'RecordFill' breaks it", shown with a fill of 1 from 0 left, which the refusal turns away.
rule AddRenewal when Renewal {
    prescription.remaining = prescription.remaining + 30
}
```

What differs is a rule elsewhere, and whether the renewal is kept as a record. Nothing differs in either sentence.

### P4. An `is held` sentence moved by a rule on another request

`24-held-refusal-moved-by-another-request-accepted.velle`. Without the last two declarations it is `24-delete-pointed-at-never.velle`. Both are run by `HeldRefusalMomentTest.kt`.

```velle
act Seller {
    name: text
}

act Listing {
    title: text
    seller: one Seller                -- a required reference: a listing holds its seller
}

transient act CloseAccount {
    seller: one Seller
}

-- over a request, so a refusal. While the spec ends at ApplyClose it is read when the request arrives.
-- With MoveListing below it is read where the transaction closes, after ApplyClose has run.
-- The answer to every request is the same. What changes: CloseAccount's description loses
-- "is refused when", and the compiler stops reading the sentence when it asks whether any CloseAccount can be accepted (V40).
never (CloseAccount where seller is held)

rule ApplyClose when CloseAccount {
    delete seller                     -- accepted because of the refusal above (V24)
}

-- the difference: another request, whose rule no CloseAccount sets off
transient act MoveListing {
    listing: one Listing
    newSeller: one Seller
}

rule ApplyMove when MoveListing {
    listing.seller = newSeller        -- assigns a reference that can hold a seller, which is what moves the refusal
}
```

Why this one refusal is read where the transaction closes at all, `24-delete-and-hand-over-one-request.velle`, run by `HeldRecordTest.kt`:

```velle
act Employee {
    name: text
}

act Shop {
    name: text
    manager: one Employee             -- a required reference: a shop holds its manager
}

transient act ReplaceManager {        -- "this employee leaves and that one takes over the shop"
    shop: one Shop
    departing: one Employee
    successor: one Employee
}

-- a sentence about the books the request leaves: "nothing may still point at the one who leaves".
-- It is written over the request because there is no stored record to write it over: the employee is deleted.
-- Read when the request arrives it would turn away every hand-over, since the shop still points at `departing`.
never (ReplaceManager where departing is held)

rule ApplyReplace when ReplaceManager {
    shop.manager = successor          -- moves the reference off the one who leaves
    delete departing                  -- accepted because of the refusal above (V24)
}
```

Set this beside Spec C. Both are a sentence about what the request leaves, written over the request. Spec C is read when the request arrives and lets the overdraft through. This one is read where the transaction closes and works. The only difference is that it reads `is held`.

### P5. One sentence over a request alone, and over a request and a stored act together

`73-after-handling-request-and-record-together-accepted.velle`.

```velle
act Account {
    owner: text
    openingBalance: decimal
    balance: decimal = openingBalance - sum(postings, amount)    -- worked out from the postings on file
}

shape Posting {                       -- the record a movement leaves
    account: one Account
    amount: decimal
}

shape Movement {                      -- declares what Withdraw and Fee share
    account: one Account
    amount: decimal
}

transient act Withdraw is Movement {  -- a request; not stored
}

act Fee is Movement {                 -- the difference: a stored act that takes the same shape
}

-- written as `never (Withdraw where amount > account.balance)` this is a refusal, read when the request arrives:
-- 5 from 8 goes through.
-- Written over Movement it is read where the transaction closes, for Withdraw too:
-- 5 from 8 is turned away, because the posting has been made and 5 is above the 3 that is left.
never (Movement where amount > account.balance)

rule ApplyWithdrawal when Withdraw {
    Posting from { account: account, amount: amount }
}

rule ApplyFee when Fee {
    Posting from { account: account, amount: amount }
}
```

OQ307 is this pair inside the compiler: two functions answer "is this sentence a refusal", `Validator.isRefusal` and `isOverRequestsOnly` in `compiler/src/main/kotlin/velle/Model.kt`, and they disagree over a shape that several requests take.

### P6. What the compiler does when it can neither prove a sentence nor show it broken

There is no single small spec for this, so it is a table of what is decided and tested today.

| Check | The sentence | With no answer, the compiler | Where decided |
|---|---|---|---|
| V10 | a `never` over a stored field a rule assigns | refuses the spec; nothing is checked at run time | Reference §21, "What the compiler checks"; Spec B and P3 |
| V10, over a walk | a `never` that follows a relationship a rule assigns | refuses the spec, though the runtime would turn the commit away | OQ81; `NeverProofTest`, "a prohibition over a walk beside a rule that sets the relationship is not proven, since the walk is not followed" |
| V29 | a `never` a rule on a schedule could break | refuses the spec; there is no caller to turn away | OQ48, 2026-10-11 |
| V38 | a `never` that limits a record to one of a refinement | says nothing; the runtime check stands | OQ276 D3, 2026-11-30; `RulesKeepOneRecordLimitTest`, "a rule that writes inside a for each is not followed by the solver and draws nothing, since the run keeps the limit" |
| V41 | a rule and a `never` that may not both take effect | prints a note; the spec compiles | OQ281, 2026-12-01; OQ282 and OQ283 are about how many notes |

And when it does show a sentence broken, the firing it shows may be one no request can bring about: P3's message shows a fill the refusal turns away, and OQ280 asks the same of V38.

## 5. What the pairs have in common

An author writes one thing: a shape and a condition. The compiler then settles four things about the sentence. In every pair, one of the four came out differently because of something the author did not say about that sentence.

| What is settled | What settles it today | Pairs |
|---|---|---|
| Which books the sentence reads: the books the request finds, or the books it leaves | The shape named. For `is held`, every rule in the spec as well. For a shared shape, whether any stored act takes it. | P2, P4, P5 |
| Who answers when a rule can break it: the caller, turned away at run time, or the author, whose spec does not compile | Whether a rule assigns a field the condition reads, which is how the value is kept | P1 |
| What a proof may take as already true | Which other rules the spec has, and whether each is written over a request or over a stored act | P3 |
| What happens when the compiler has no answer | Which check is asking | P6 |

That gives three questions, and every open OQ in the group is one of them asked about one construct.

**Q1. Can an author tell from the sentence alone which books it reads?**
- OQ301 D1: there is no way to say "the books this request leaves" on a request (Spec C).
- OQ305 D1: `is held` is that very sentence, and it moves with rules elsewhere (P4).
- OQ301 D4 and OQ307: a shape that a request and a stored act share (P5).
- OQ301 D3 and OQ305 D2: what the compiler says when the author got the moment wrong, and the sentence turns away nothing or everything.

**Q2. When a rule can break a sentence about the books, who is told, and who chooses?**
- OQ301 D2: Spec B does not compile and Spec A turns the caller away, and the author chose neither.
- OQ81: a `never` over a walk is refused as not proven though the runtime could check it.
- OQ305 D1 option D and finding F1: whether the runtime turns away a transaction that leaves a reference to a deleted record, with no sentence from the author.

**Q3. What does a proof start from, and what does the compiler do when it has no answer?**
- OQ301 D2's two repairs: the message shows a request the refusal turns away, and a rule no request can set off is counted (P3).
- OQ280: V38's error rests on a state the compiler set up itself.
- OQ279, OQ282, OQ283: silence, or a note, and how many.
- OQ53: specs that are right and that a check refuses.

**How the decisions have moved.** Each row answered one of the three questions for one construct, and the next row answered it the other way for another.

| Date | OQ | What was decided | Question |
|---|---|---|---|
| 2026-10-11 | OQ48 | A rule with no caller that could break a `never` is a compile error | Q2: the author |
| 2026-10-14 | OQ52 | Every `never` means the books where the transaction closes. Reading it on arrival is the same check done early, where no rule can change the answer | Q1: one moment for all |
| 2026-11-21 | OQ162 | A refusal that reads `is held` is read where the transaction closes, so a hand-over works | Q1: follows OQ52 |
| 2026-11-27 | OQ185 | A refusal that reads a field a rule assigns is a compile error | Q2: the author |
| 2026-11-30 | OQ276 D3 | Where V38 has no answer the compiler is silent and the runtime check stands | Q3: the caller |
| 2026-12-01 | OQ281 | Where V41 has no answer the compiler prints a note | Q3: a third answer |
| 2026-12-04 | OQ289 | A proof may take a refusal as true if the refusal is read on arrival | Q3, and it makes the answer to Q1 matter to every proof |
| 2026-12-04 | OQ295 D3 | A refusal is always read on arrival | Q1: reverses OQ52 for refusals, and removes OQ185's error |
| 2026-12-04 | OQ295 D4 | A refusal that reads `is held` keeps OQ52's rule | Q1: the one exception |

So the reversals are real, and they are along two lines. On Q1 the answer went from "one moment for every `never`" to "the shape decides". On Q2 and Q3 it has gone back and forth between "the compiler must prove it" and "the runtime checks it", once per check.

## 6. One reading, mine, to argue with

Not a decision and not Dave's. It is written so there is something definite to disagree with.

Q1 and Q2 are separate questions that the language answers through each other. Which books a sentence reads is part of what the sentence means. Whether it is proven or checked is how it is upheld. Spec B fails because how the sentence is upheld was settled by how the balance is kept, and Spec C exists because an author who hit that failure moved the sentence to the request, where it means something else.

The reading is three statements.

1. **The shape decides which books, with no exception.** Over a request: the books the request finds. Over a stored shape: the books the transaction leaves. This is OQ295 as decided.
2. **A sentence over a stored shape is always upheld at run time when there is a caller to turn away.** A proof is then something the compiler found out about the sentence, "no request is ever turned away by this", and not a different kind of sentence. A proof is demanded only where there is no caller, on a schedule or after a commit, as V29 does today.
3. **When the compiler has no answer it says so in a note, and the run-time check stands.** One answer for V10, V38, and V41.

What it would do to the pairs:
- P1: Spec B compiles and turns the overdraft away where the transaction closes, as Spec A does. Spec D is still what an author writes to have the request turned away on arrival with no rule run, and the compiler reports the guarantee proven.
- P2: Spec C still means what it says. The need that produced it is gone, since the sentence over the account can always be written. OQ301 D1 becomes "no new spelling".
- P3: the spec compiles. The renewal no longer decides whether a fill's sentence compiles.
- P6 and OQ81: one answer.
- P4 is what is left over. "Nothing points at a deleted record" is a sentence about the books a request leaves that has no stored record to be written over. Under statement 1 it cannot stay on the request. Either the language keeps it itself (OQ305 D1 option D, which also closes finding F1), or it needs a stored subject. This is the one place the reading does not settle.

What it costs, and what I have not checked:
- `compiler/src/test/resources/diagnostics/V10-guarantee-broken.velle`, where a rule sets the very flag a `never` forbids, would no longer be a V10 error. Whether V41 refuses it, as a rule and a prohibition that cannot both take effect, is not tested. If V41 does not, a spec that turns away every `Suspend` compiles.
- A request's rules run before it is turned away, so an error raised inside a rule can reach the caller in place of the refusal (`evaluation.md`, "The door's moment", the worked example of the plate).
- It leans against "a design in which a wrong state cannot be represented beats one in which it is checked". The wrong state still never reaches the books. What is given up is being told at compile time.
- It changes one of Dave's stated principles. "A guarantee binds the spec's own rules, proven" would describe what the compiler found about a constraint, not a third kind of `never` that the author is held to.
- It leans on "for each `never` the author chooses whether a violation is refused at the door or recorded as a finding; the language never decides that". Today the language decides between Spec A's outcome and Spec B's.

## 7. Work items

- [ ] After Dave has read sections 1 to 5, write the decision he wants put, as a `### D<n>.` section, before anything in OQ301, OQ305, or OQ81 is decided.
- [ ] If section 6 is taken further, try `V10-guarantee-broken.velle` with V10's error removed and record in a test whether V41 refuses it.
- [ ] Correct OQ301's file, section 2 and section 5, which say the survey files numbered 73 and `SentenceAboutTheBooksAfterARequestTest.kt` are on the branch `oq301` only. Both are on `main`. OQ301's holder makes the edit.
