# OQ311 — What the open questions about prohibitions have in common

**Status:** opened 2026-12-06 from chat. This OQ needs Dave's decision, but no decision is put to him yet. Sections 1 to 4 are for Dave to read first. Section 5 is one reading of those sections, mine, for Dave to argue with. Nothing is built and no new spec was written. Every spec below is already on `main` and is run by a test.

**In plain terms:** An author writes one sentence, "an account is never below zero". Today a withdrawal that would overdraw the account can meet three different ends. The runtime turns the withdrawal away, or the runtime lets the withdrawal through, or the whole spec fails to compile. Which of the three happens depends on things the author did not say in that sentence: how the balance is kept, which shape the sentence names, and what rules exist elsewhere in the spec. Each open question in this group repairs one of those. This file puts the questions side by side.

**See:** The questions gathered here are OQ301, OQ305, OQ307, OQ81, OQ279, OQ280, OQ282, OQ283, and OQ53 in `working-docs/QUESTIONS.md`. Reference §21, "When a prohibition is checked" and "Three kinds of prohibition", holds the rules as documented. `wiki/Normative/evaluation.md`, "The door's moment", says when a request is turned away. `wiki/Normative/checks.md` describes V10, V29, V38, and V41, four checks that each do something different when the check cannot prove a sentence. The tests that run the specs below are `SentenceAboutTheBooksAfterARequestTest.kt`, `HeldRefusalMomentTest.kt`, `HeldRecordTest.kt`, and `RulesKeepOneRecordLimitTest.kt`, all under `compiler/src/test/kotlin/velle/`.

---

## 1. The spec the first pairs start from

Section 2 is about one small spec, `working-docs/examples/survey/73-after-handling-over-stored-field-refused.velle`. Three names are used for the parts of that spec from here on.

- **The stored account** is `Account`. The spec declares `Account` with `act`, so committing an account keeps the account as a record.
- **The request** is `Withdraw`. The spec declares `Withdraw` with `transient act`, so a withdrawal is not kept. A withdrawal exists only while the runtime is handling the withdrawal.
- **The balance** is `Account.balance`. In this spec the balance is a number kept on the record, and the rule `ApplyWithdrawal` assigns the number.

Two moments are named throughout, in the words of Reference §21. "When the request arrives" is the moment before any rule of the request has run. "Where the transaction closes" is the moment after every rule that the request set off has run.

```velle
act Account {                         -- The stored account. Committing an account keeps the account as a record.
    owner: text
    balance: decimal                  -- The balance is a number kept on the record.
}

transient act Withdraw {              -- The request. The runtime handles a Withdraw and does not keep one.
    account: one Account              -- The stored account that the withdrawal is from.
    amount: decimal
}

-- This sentence names the request, so the runtime reads the sentence when a Withdraw arrives, before any rule runs.
never (Withdraw where amount <= 0)

-- This sentence says "an account is never below zero". The sentence names the stored account,
-- so the sentence is about the records on file. A rule assigns `balance`, so the compiler must prove
-- that the rule keeps the sentence true. The compiler cannot prove that, and this spec does not compile.
-- Section 2 shows what the author can change, and what each change does.
never (Account where balance < 0)

rule ApplyWithdrawal when Withdraw {              -- This rule fires for each Withdraw that is let through.
    account.balance = account.balance - amount    -- This line assigns the balance.
}
```

## 2. Four spellings of one sentence

All four specs say "an account is never below zero", and each is tried with a withdrawal of 50 from an account that holds 10. Each spec is a file under `working-docs/examples/survey/`, and `SentenceAboutTheBooksAfterARequestTest.kt` runs all four.

| Spec | The shape the sentence is written over | How the balance is kept | What the compiler does | What happens to the withdrawal of 50 from 10 |
|---|---|---|---|---|
| A | The stored account | The balance is worked out from records. | The spec compiles, and the compiler proves nothing. | The runtime turns the withdrawal away where the transaction closes. |
| B | The stored account | The balance is a number that a rule assigns. | The spec does not compile (V10). | Nothing runs. |
| C | The request | The balance is a number that a rule assigns. | The spec compiles, and the compiler says nothing. | The withdrawal goes through and leaves a balance of -40. |
| D | Both | The balance is a number that a rule assigns. | The spec compiles, and the compiler proves the first sentence from the second. | The runtime turns the withdrawal away when the withdrawal arrives. |

**Spec A against Spec B.** The sentence is the same line in both specs. The only difference is how the number is kept.

**Spec A against Spec C.** The condition is the same in both specs. The only difference is the shape that the sentence names.

Spec A is `73-after-handling-over-derived-balance-workaround.velle`:

```velle
act Account {                         -- Account is a stored act.
    owner: text
    openingBalance: decimal
    -- The balance is worked out from the withdrawals on file. Nothing assigns the balance.
    balance: decimal = openingBalance - sum(withdrawals, amount)
}

shape Withdrawal {                    -- A Withdrawal is the record that a withdrawal leaves.
    account: one Account              -- This reference gives Account the collection `withdrawals`.
    amount: decimal
}

transient act Withdraw {              -- Withdraw is the request, and the request is not stored.
    account: one Account
    amount: decimal
}

never (Withdraw where amount <= 0)    -- This sentence is over a request, so the runtime reads the sentence when the request arrives.

-- This sentence is over a stored shape, and no rule assigns `balance`, so the sentence is a constraint.
-- The runtime reads the sentence where the transaction closes, after ApplyWithdrawal has run.
-- A withdrawal of 50 from 10 is turned away, and the Withdrawal record is not kept.
never (Account where balance < 0)

rule ApplyWithdrawal when Withdraw {
    Withdrawal from { account: account, amount: amount }    -- This line creates the record that the balance is worked out from.
}
```

Spec B is `73-after-handling-over-stored-field-refused.velle`:

```velle
act Account {
    owner: text
    balance: decimal                  -- The balance is a stored number, and the rule ApplyWithdrawal assigns the number.
}

transient act Withdraw {
    account: one Account
    amount: decimal
}

never (Withdraw where amount <= 0)    -- This sentence is over a request, so the runtime reads the sentence when the request arrives.

-- This sentence is over a stored shape, and a rule assigns `balance`, so the sentence is a guarantee.
-- The compiler must prove that ApplyWithdrawal keeps the sentence true. The compiler cannot, and the spec does not compile:
-- "[V10] ... rule 'ApplyWithdrawal' breaks it: firing for a Withdraw with ... amount 0.5, and an Account with balance 0".
-- The runtime is never asked.
never (Account where balance < 0)

rule ApplyWithdrawal when Withdraw {
    account.balance = account.balance - amount    -- This assignment is what makes the sentence above a guarantee.
}
```

Spec C is `73-after-handling-on-request-accepted.velle`:

```velle
act Account {
    owner: text
    balance: decimal                  -- The balance is a stored number, and the rule ApplyWithdrawal assigns the number.
}

transient act Withdraw {
    account: one Account
    amount: decimal
}

never (Withdraw where amount <= 0)

-- This sentence is over a request, so the sentence is a refusal. The runtime reads the sentence
-- when the request arrives, before ApplyWithdrawal runs. The sentence asks whether the account is
-- below zero already. A withdrawal of 50 from 10 goes through and leaves -40.
-- The next withdrawal, of any amount, is turned away. The compiler says nothing.
never (Withdraw where account.balance < 0)

rule ApplyWithdrawal when Withdraw {
    account.balance = account.balance - amount
}
```

Spec D is `73-after-handling-before-and-guarantee-workaround.velle`. Spec D is what an author writes today:

```velle
act Account {
    owner: text
    balance: decimal                  -- The balance is a stored number, and the rule ApplyWithdrawal assigns the number.
}

transient act Withdraw {
    account: one Account
    amount: decimal
}

never (Withdraw where amount <= 0)

-- This sentence is a refusal about the balance that the request finds.
-- The sentence repeats the arithmetic of the rule below, turned the other way round.
never (Withdraw where amount > account.balance)

-- This sentence is a guarantee. The compiler proves that ApplyWithdrawal keeps the guarantee,
-- and the proof takes the refusal above as holding when the rule runs.
never (Account where balance < 0)

rule ApplyWithdrawal when Withdraw {
    account.balance = account.balance - amount
}
```

The same two pairs exist for a count. The sentence `never (Borrow where count(tool.loans where returnedOn is none) > 1)` lets a tool be lent twice, in `73-after-handling-count-on-request-accepted.velle`. The sentence `never (Tool where count(loans where returnedOn is none) > 1)` lets the tool be lent once, in `73-after-handling-count-over-tool-workaround.velle`.

## 3. Three more pairs, and one table

### A proof lost to a rule that no fill can set off

The spec is `73-after-handling-other-rule-refused.velle`. Without the last two declarations the spec compiles and the compiler proves the guarantee (`73-after-handling-prescription-proven-workaround.velle`). With the two declarations the spec does not compile. When `transient act Renewal` replaces `act Renewal`, the spec compiles again (`73-after-handling-other-rule-as-request-workaround.velle`).

```velle
act Prescription {
    drugName: text
    remaining: integer                -- A stored number. RecordFill lowers the number and AddRenewal raises the number.
}

transient act FillPrescription {      -- The request to fill a prescription.
    prescription: one Prescription
    quantity: integer
}

-- This sentence is a refusal. The runtime reads the sentence when a fill arrives.
never (FillPrescription where quantity > prescription.remaining)

-- This sentence is a guarantee. The compiler has to prove the guarantee of both rules.
never (Prescription where remaining < 0)

rule RecordFill when FillPrescription {
    -- While the spec ends here, the compiler proves from the refusal that this line keeps the guarantee.
    prescription.remaining = prescription.remaining - quantity
}

-- The difference between the two specs is this stored act and the rule over the act. No fill sets the rule off.
act Renewal {
    prescription: one Prescription
}

-- The compiler counts any rule that is not written over a request as able to run between
-- the arrival of a fill and RecordFill. So the compiler stops taking the refusal to hold
-- when RecordFill runs, and RecordFill now "breaks" the guarantee:
-- "[V10] ... rule 'RecordFill' breaks it", shown with a fill of 1 from 0 left, which the refusal turns away.
rule AddRenewal when Renewal {
    prescription.remaining = prescription.remaining + 30
}
```

Two things differ between the specs: a rule elsewhere, and whether the renewal is kept as a record. Nothing differs in either sentence.

### An `is held` sentence moved by a rule on another request

The spec is `24-held-refusal-moved-by-another-request-accepted.velle`. Without the last two declarations the spec is `24-delete-pointed-at-never.velle`. `HeldRefusalMomentTest.kt` runs both.

```velle
act Seller {
    name: text
}

act Listing {
    title: text
    seller: one Seller                -- A required reference. A listing holds the seller of the listing.
}

transient act CloseAccount {
    seller: one Seller
}

-- This sentence is over a request, so the sentence is a refusal. While the spec ends at ApplyClose,
-- the runtime reads the sentence when the request arrives. With MoveListing below, the runtime reads
-- the sentence where the transaction closes, after ApplyClose has run.
-- The answer to every request is the same either way. Two things change. The description of
-- CloseAccount loses the words "is refused when". And the compiler stops reading the sentence
-- when the compiler asks whether any CloseAccount can be accepted (V40).
never (CloseAccount where seller is held)

rule ApplyClose when CloseAccount {
    delete seller                     -- The compiler accepts this delete because of the refusal above (V24).
}

-- The difference between the two specs is this second request. No CloseAccount sets off the rule of the second request.
transient act MoveListing {
    listing: one Listing
    newSeller: one Seller
}

rule ApplyMove when MoveListing {
    -- This line assigns a reference that can hold a seller. That assignment is what moves the refusal.
    listing.seller = newSeller
}
```

The next spec shows why this one refusal is read where the transaction closes at all. The spec is `24-delete-and-hand-over-one-request.velle`, run by `HeldRecordTest.kt`:

```velle
act Employee {
    name: text
}

act Shop {
    name: text
    manager: one Employee             -- A required reference. A shop holds the manager of the shop.
}

transient act ReplaceManager {        -- The request says "this employee leaves and that one takes over the shop".
    shop: one Shop
    departing: one Employee
    successor: one Employee
}

-- This sentence is about the books that the request leaves: "nothing may still point at the one who leaves".
-- The sentence is written over the request because there is no stored record to write the sentence over.
-- The employee is deleted. If the runtime read the sentence when the request arrives, the sentence
-- would turn away every hand-over, since the shop still points at `departing`.
never (ReplaceManager where departing is held)

rule ApplyReplace when ReplaceManager {
    shop.manager = successor          -- This line moves the reference off the employee who leaves.
    delete departing                  -- The compiler accepts this delete because of the refusal above (V24).
}
```

Set this spec beside Spec C. Each holds a sentence about what the request leaves, written over the request. The runtime reads the sentence of Spec C when the request arrives, and the overdraft goes through. The runtime reads the sentence of this spec where the transaction closes, and the hand-over works. The only difference is that this sentence reads `is held`.

### One sentence over a request alone, and over a request and a stored act together

The spec is `73-after-handling-request-and-record-together-accepted.velle`.

```velle
act Account {
    owner: text
    openingBalance: decimal
    balance: decimal = openingBalance - sum(postings, amount)    -- The balance is worked out from the postings on file.
}

shape Posting {                       -- A Posting is the record that a movement leaves.
    account: one Account
    amount: decimal
}

shape Movement {                      -- Movement declares what Withdraw and Fee share.
    account: one Account
    amount: decimal
}

transient act Withdraw is Movement {  -- Withdraw is a request, and the request is not stored.
}

act Fee is Movement {                 -- The difference: Fee is a stored act that takes the same shape.
}

-- Written as `never (Withdraw where amount > account.balance)`, this sentence is a refusal,
-- and the runtime reads the refusal when the request arrives. A withdrawal of 5 from 8 goes through.
-- Written over Movement, the sentence is read where the transaction closes, for Withdraw too.
-- A withdrawal of 5 from 8 is turned away, because the posting has been made and 5 is above the 3 that is left.
never (Movement where amount > account.balance)

rule ApplyWithdrawal when Withdraw {
    Posting from { account: account, amount: amount }
}

rule ApplyFee when Fee {
    Posting from { account: account, amount: amount }
}
```

OQ307 is this same pair inside the compiler. Two functions answer the query "is this sentence a refusal": `Validator.isRefusal`, and `isOverRequestsOnly` in `compiler/src/main/kotlin/velle/Model.kt`. The two functions disagree over a shape that several requests take.

### What the compiler does when the compiler can neither prove a sentence nor show the sentence broken

No single small spec shows this, so this part is a table of what is decided and tested today.

| Check | The sentence the check reads | What the compiler does when the check has no answer | Where that was decided |
|---|---|---|---|
| V10 | A `never` over a stored field that a rule assigns. | The compiler refuses the spec. Nothing is checked at run time. | Reference §21, "What the compiler checks". Spec B and the prescription spec above show the refusal. |
| V10, over a walk | A `never` that follows a relationship that a rule assigns. | The compiler refuses the spec, though the runtime would turn the commit away. | OQ81. The test is in `NeverProofTest`: "a prohibition over a walk beside a rule that sets the relationship is not proven, since the walk is not followed". |
| V29 | A `never` that a rule on a schedule could break. | The compiler refuses the spec. There is no caller to turn away. | OQ48, 2026-10-11. |
| V38 | A `never` that limits a record to one of a refinement. | The compiler says nothing. The check at run time stands. | OQ276 D3, 2026-11-30. The test is in `RulesKeepOneRecordLimitTest`: "a rule that writes inside a for each is not followed by the solver and draws nothing, since the run keeps the limit". |
| V41 | A rule and a `never` that may not both take effect. | The compiler prints a note, and the spec compiles. | OQ281, 2026-12-01. OQ282 and OQ283 are about how many notes the compiler prints. |

There is a further problem when the compiler does show a sentence broken. The firing that the compiler shows may be one that no request can bring about. The message for the prescription spec shows a fill that the refusal turns away, and OQ280 asks the same of V38.

## 4. What the pairs have in common

An author writes one thing: a shape and a condition. The compiler then settles four things about the sentence. In every pair above, one of the four came out differently because of something the author did not say about that sentence.

| What is settled | What settles the matter today | Which pair shows the difference |
|---|---|---|
| Which books the sentence reads: the books that the request finds, or the books that the request leaves. | The shape that the sentence names. For `is held`, every rule in the spec settles the matter as well. For a shared shape, so does whether any stored act takes the shape. | Spec A against Spec C, the `is held` pair, and the shared shape. |
| Who answers when a rule can break the sentence: the caller, who is turned away at run time, or the author, whose spec does not compile. | Whether a rule assigns a field that the condition reads. That is a fact about how the value is kept. | Spec A against Spec B. |
| What a proof may take as already true. | Which other rules the spec has, and whether each of those rules is written over a request or over a stored act. | The prescription and the renewal. |
| What happens when the compiler has no answer. | Which check is asking. | The table of checks. |

Those four rows give three questions. Every open OQ in the group is one of the three, asked about one construct.

**The first question is which books a sentence reads.** Can an author tell from the sentence alone which books the sentence reads?
- OQ301 D1: an author has no way to say "the books this request leaves" in a sentence over a request (Spec C).
- OQ305 D1: an `is held` sentence is exactly such a sentence, and the moment the sentence is read moves with rules elsewhere (the `is held` pair).
- OQ301 D4 and OQ307: a request and a stored act share one shape (the shared shape).
- OQ301 D3 and OQ305 D2: what the compiler says when the author got the moment wrong, so that the sentence turns away nothing or turns away everything.

**The second question is who is told.** When a rule can break a sentence about the books, who is told, and who chooses?
- OQ301 D2: Spec B does not compile and Spec A turns the caller away, and the author chose neither outcome.
- OQ81: the compiler refuses a `never` over a walk as not proven, though the runtime could check the sentence.
- OQ305 D1 option D and finding F1: whether the runtime turns away a transaction that leaves a reference to a deleted record, when the author wrote no sentence about the reference.

**The third question is what a proof rests on.** What does a proof start from, and what does the compiler do when the compiler has no answer?
- The two repairs in OQ301 D2: the message shows a request that the refusal turns away, and the compiler counts a rule that no request can set off (the prescription and the renewal).
- OQ280: the error from V38 rests on a state that the compiler set up itself.
- OQ279, OQ282, and OQ283: whether the compiler stays silent or prints a note, and how many notes.
- OQ53: specs that are right and that a check refuses.

**How the decisions have moved.** Each row of the table below answered one of the three questions for one construct. The row after answered the same question the other way for another construct.

| Date | OQ | What was decided | Which question the decision answered |
|---|---|---|---|
| 2026-10-11 | OQ48 | A rule with no caller that could break a `never` is a compile error. | Who is told. The author is told. |
| 2026-10-14 | OQ52 | Every `never` means the books where the transaction closes. Reading a `never` on arrival is the same check done early, where no rule can change the answer. | Which books. One moment serves every `never`. |
| 2026-11-21 | OQ162 | A refusal that reads `is held` is read where the transaction closes, so a hand-over works. | Which books. The decision follows OQ52. |
| 2026-11-27 | OQ185 | A refusal that reads a field that a rule assigns is a compile error. | Who is told. The author is told. |
| 2026-11-30 | OQ276 D3 | Where V38 has no answer, the compiler is silent and the check at run time stands. | What a proof rests on. With no answer, the caller is told. |
| 2026-12-01 | OQ281 | Where V41 has no answer, the compiler prints a note. | What a proof rests on. This is a third answer. |
| 2026-12-04 | OQ289 | A proof may take a refusal as true if the refusal is read on arrival. | What a proof rests on. The decision makes the moment a refusal is read matter to every proof. |
| 2026-12-04 | OQ295 D3 | A refusal is always read on arrival. | Which books. The decision reverses OQ52 for refusals and removes the error from OQ185. |
| 2026-12-04 | OQ295 D4 | A refusal that reads `is held` keeps the rule from OQ52. | Which books. This is the one exception. |

So the reversals are real, and the reversals run along two lines. On which books a sentence reads, the answer went from "one moment for every `never`" to "the shape decides". On the other two questions, the answer has gone back and forth between "the compiler must prove the sentence" and "the runtime checks the sentence", once per check.

## 5. One reading, mine, to argue with

This section is not a decision, and the reading is not Dave's. The section is written so that Dave has something definite to disagree with.

The first two questions are separate, and the language answers each through the other. Which books a sentence reads is part of what the sentence means. Whether the sentence is proven or checked is how the sentence is upheld. Spec B fails because how the balance is kept settled how the sentence is upheld. Spec C exists because an author who hit that failure moved the sentence to the request, where the sentence means something else.

The reading is three statements.

1. **The shape decides which books, with no exception.** A sentence over a request reads the books that the request finds. A sentence over a stored shape reads the books that the transaction leaves. This is OQ295 as decided.
2. **A sentence over a stored shape is always upheld at run time when there is a caller to turn away.** A proof is then something the compiler found out about the sentence, namely "no request is ever turned away by this sentence". A proven sentence is not a different kind of sentence. The compiler demands a proof only where there is no caller, on a schedule or after a commit, as V29 does today.
3. **When the compiler has no answer, the compiler says so in a note, and the check at run time stands.** That is one answer for V10, V38, and V41.

The reading would change the pairs in these ways.
- Spec B compiles and turns the overdraft away where the transaction closes, as Spec A does. Spec D is still what an author writes to have the request turned away on arrival with no rule run, and the compiler reports the guarantee as proven.
- Spec C still means what Spec C says. The need that produced Spec C is gone, since the sentence over the account can always be written. The answer to OQ301 D1 becomes "no new spelling".
- The prescription spec compiles with the renewal in place. The renewal no longer decides whether the sentence about a fill compiles.
- The table of checks, and OQ81, get one answer.
- The `is held` sentence is what the reading leaves over. "Nothing points at a deleted record" is a sentence about the books that a request leaves, and the sentence has no stored record to be written over. Under statement 1 the sentence cannot stay on the request. Either the language keeps the sentence true itself (OQ305 D1 option D, which also closes finding F1), or the sentence needs a stored subject. This is the one place that the reading does not settle.

The reading has these costs, and some of them I have not checked.
- `compiler/src/test/resources/diagnostics/V10-guarantee-broken.velle`, in which a rule sets the very flag that a `never` forbids, would no longer be a V10 error. No test says whether V41 refuses that spec as a rule and a prohibition that cannot both take effect. If V41 does not refuse the spec, then a spec that turns away every `Suspend` compiles.
- The rules of a request run before the request is turned away. So an error raised inside a rule can reach the caller in place of the refusal (`evaluation.md`, "The door's moment", the worked example of the plate).
- The reading leans against the principle "a design in which a wrong state cannot be represented beats one in which it is checked". The wrong state still never reaches the books. What the author gives up is being told at compile time.
- The reading changes one of Dave's stated principles. "A guarantee binds the spec's own rules, proven" would describe what the compiler found out about a constraint. A guarantee would no longer be a third kind of `never` that the author is held to.
- The reading leans on the principle "for each `never` the author chooses whether a violation is refused at the door or recorded as a finding; the language never decides that". Today the language decides between the outcome of Spec A and the outcome of Spec B.

## 6. Work items

- [ ] After Dave has read sections 1 to 4, write the decision that Dave wants put to him, as a `### D<n>.` section, before any decision in OQ301, OQ305, or OQ81 is decided.
- [ ] If section 5 is taken further, try `V10-guarantee-broken.velle` with the V10 error removed, and record in a test whether V41 refuses the spec.
- [ ] Correct sections 2 and 5 of the OQ301 file, which say that the survey files numbered 73 and `SentenceAboutTheBooksAfterARequestTest.kt` are on the branch `oq301` only. Both are on `main`. The session that holds OQ301 makes the edit.
