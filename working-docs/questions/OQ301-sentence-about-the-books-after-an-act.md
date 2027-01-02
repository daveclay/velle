# OQ301 — Where a sentence about the books after an act is handled goes

**Status:** opened 2026-12-04 from the costs of OQ295's decision D3, kept at Dave's request. Needs no decision: D1 to D4 are decided. The build of D4 is pending. Checked again and cut down on 2027-01-01.

**In plain terms:** A sentence written on an act is read when the act arrives, before anything is done about the act. A product owner who says "turn the withdrawal away if it would leave the account below zero" is talking about the account after the withdrawal. One sentence can also cover an act and a stored record together. Velle will read such a sentence for the act when the act arrives, and will tell the author that the sentence has two moments.

**See:** Reference §21, "When a constraint is checked" and "Two kinds of constraint, by the shape it names" (the two moments) · `evaluation.md`, "The door's moment" (the same two moments in detail) · `checks.md` A11 (the advisory about a sentence written in the wrong place) · `patterns.md`, "Three answers to one act" (the advice an author gets today) · `compiler/src/test/kotlin/velle/constraints/SentenceAboutTheBooksAfterARequestTest.kt` (runs every survey file of this OQ) · OQ295 and OQ311 in the settled table of `working-docs/QUESTIONS.md`

---

## 1. What runs today

A constraint on an act is a `never` or a `requires` over an `act`, which is never stored. The constraint is read once, when the act arrives, before any rule runs. A constraint on stored records is read where the transaction closes, after every rule the act sets off has run.

Each survey file below is `working-docs/examples/survey/73-after-handling-<name>.velle`, and the table gives `<name>`. `SentenceAboutTheBooksAfterARequestTest` runs every one.

| Survey file | What the file says | What happens |
|---|---|---|
| `on-request-accepted` | `never (Withdraw where account.balance < 0)`, written on the act | The compiler gives advisory A11. A withdrawal of 50 from 10 goes through and leaves -40. |
| `over-derived-balance-workaround` | `never (Account where balance < 0)`, with the balance worked out from the withdrawals | A withdrawal of 50 from 10 is turned away where the transaction closes. |
| `before-and-guarantee-workaround` | `never (Withdraw where amount > account.balance)` beside `never (Account where balance < 0)` | A withdrawal of 50 from 10 is turned away when the act arrives. |
| `named-on-request-workaround` | The act works out `balanceAfterwards`, and `never (Withdraw where balanceAfterwards < 0)` reads the value | A withdrawal of 50 from 10 is turned away when the act arrives. |
| `prescription-proven-workaround` | `never (FillPrescription where quantity > prescription.remaining)` beside `never (Prescription where remaining < 0)` | The spec compiles. |
| `other-rule-as-request-workaround` | The same, beside a rule over `act Renewal` that raises `remaining` | The spec compiles. |
| `refusal-turns-nothing-away-accepted` | `never (FillPrescription where prescription.remaining < 0)` beside the same sentence over `Prescription` | The compiler gives advisory A11, since the sentence on the act can never turn a fill away. |
| `count-on-request-accepted` | `never (Borrow where count(tool.loans where returnedOn is none) > 1)`, written on the act | The compiler says nothing, and the tool is lent twice. |
| `exists-on-request-workaround` | `never (Borrow where exists (tool.loans where returnedOn is none))`, written on the act | The tool is lent once. |
| `count-over-tool-workaround` | `never (Tool where count(loans where returnedOn is none) > 1)`, over the stored tool | The tool is lent once. |
| `request-and-record-together-accepted` | One `never` over an act and a stored shape together | The sentence is read where the transaction closes, for the act too (D4). |

The sentence over the stored record also works alone when a rule assigns the value: `never (Account where balance < 0)` beside the rule that lowers a stored balance compiles, and the overdrawing withdrawal is turned away (`RulesWorkWithinConstraintsTest`, "a sentence over a stored balance beside the rule that lowers the balance compiles, and the overdrawing withdrawal is turned away where the transaction closes").

## 2. What to decide

| Label | What the label names |
|---|---|
| D1 | Whether an act gets a spelling that says "after this act is handled" |
| D2 | What the compiler does when a sentence over a stored field cannot be proven (answered by OQ311) |
| D3 | Whether the compiler says anything about a sentence written on the act that looks meant for the stored record (answered by OQ311) |
| D4 | When one `never` over an act and a stored shape together is read |
| Option A, B, C | The options of one decision, defined under that decision's heading and used only there |

### D1. Whether an act gets a spelling that says "after this act is handled" · Decided 2027-01-01

Does Velle add a spelling on an act that means "turn the act away if, once the act is handled, the books would be so"?

**Recommendation: no (option A).** A sentence about the books after an act is a sentence about the books, and the sentence over the stored record already turns the right acts away with nothing else written. An author who wants the act turned away on arrival gives a name to the value that the act would leave.

Option A, `working-docs/examples/survey/73-after-handling-named-on-request-workaround.velle`, shows both ways in one spec. Either `never` is enough alone to stop an overdraft:

```velle
shape Account as act {                -- a stored record that somebody outside creates
    owner: text
    balance: decimal                  -- a stored number; rule ApplyWithdrawal assigns the number
}

act Withdraw {                        -- never stored
    account: one Account
    amount: decimal
    balanceAfterwards: decimal = account.balance - amount    -- worked out when the act arrives, from the balance the act finds
}

never (Withdraw where amount <= 0)                -- read when the act arrives

-- read when the act arrives, before ApplyWithdrawal runs: what this act would leave, by name
never (Withdraw where balanceAfterwards < 0)

-- read where the transaction closes, after ApplyWithdrawal has run
never (Account where balance < 0)

rule ApplyWithdrawal when Withdraw {              -- fires for each Withdraw the sentences on the act let through
    account.balance = balanceAfterwards
}
```

Option B against the same spec. The words `once handled` are a placeholder, and choosing the words would be part of the build:

```velle
shape Account as act {
    owner: text
    balance: decimal                  -- a stored number; rule ApplyWithdrawal assigns the number
}

act Withdraw {                        -- never stored
    account: one Account
    amount: decimal
}

-- option B: read where the transaction closes, after ApplyWithdrawal has run.
-- The runtime runs the rule, reads -40, turns the act away, and keeps nothing of the act.
never (Withdraw where account.balance < 0) once handled

rule ApplyWithdrawal when Withdraw {
    account.balance = account.balance - amount
}
```

**Option A. No new spelling.**
- Pro: a sentence on an act has one moment, and no rule ever runs on an act that such a sentence turns away.
- Pro: there is nothing to build in the compiler. A11 already points an author from the act to the stored record when a rule of the act assigns the field the sentence reads.
- Con: a product owner cannot say "this act may not leave the books so, though other acts may". The sentence over the stored record binds every act and every rule.
- Con: some sentences in the wrong place still draw no advisory. `count-on-request-accepted` lends the tool twice, and the compiler says nothing.

**Option B. A word on the sentence that moves the reading to where the transaction closes.**
- Pro: the product owner's sentence is written as said, on the act, and can bind one act alone.
- Con: a sentence on an act has two moments again. OQ295 and OQ311 removed the second one.
- Con: the rules run on an act that is then turned away, so an error raised inside a rule reaches the caller in place of the sentence (`evaluation.md`, "The door's moment").
- Con: V40 could not read such a sentence, so two of them that forbid every act between them would compile.

#### Proposed changes

For option A:

- `wiki/Normative/patterns.md`, "Three answers to one act": gains the act that names what the act would leave, with `balanceAfterwards` as the example.
- `skills/velle-design/references/constraints.md`: the same.

For option B: a trailing clause on `never` and `requires` in the grammar and `wiki/Normative/grammar.md`. `DoorSet.kt` reads the clause. Reference §21, `evaluation.md`, and `checks.md` V40 and A11 say which sentences on an act are read where the transaction closes.

**Decided:** No, there is no new spelling (Dave, 2027-01-01). `never (Account where balance < 0)` does the job alone. A limit on one act only, such as a withdrawal that may not overdraw an account while a bank fee may, is written on that act about the books the act finds: `never (Withdraw where amount > account.balance)`. The two documentation changes proposed for option A are dropped, since `patterns.md`, "Three answers to one act", already sends such a sentence to the stored record.

### D2. What the compiler does when a sentence over a stored field cannot be proven · Decided 2026-12-06

When a `never` over a stored field is not proven, does the spec still fail to compile?

**Decided:** No, by OQ311 (D1 and D2), 2026-12-06. A rule that an act sets off works within the constraints: the spec compiles, and the runtime turns away the act that would break the sentence (Reference §21, "What the compiler checks"; `checks.md` V10; `RulesWorkWithinConstraintsTest`).

### D3. Whether the compiler says anything about a sentence on the act that looks meant for the stored record · Decided 2026-12-06

Does the compiler advise on a sentence written on an act that looks meant for the stored record?

**Decided:** Yes, by OQ311 (D5, D6, and D8), 2026-12-06. Advisory A11 names the sentence, the rule, and the field, and says to write the sentence over the stored shape (`checks.md` A11; `SentenceReadBeforeItsRuleAdvisoryTest`).

### D4. When one `never` over an act and a stored shape together is read · Decided 2027-01-01

When one `never` covers an act and a stored shape together, is the sentence read for the act when the act arrives, as if the sentence were written over that act alone?

**Recommendation: yes, with an advisory (option A).** Today the act is held to the sentence after the act's own rules have run, only because a stored shape shares the sentence. That is the one case left in which a sentence over an act is not read when the act arrives.

`working-docs/examples/survey/73-after-handling-request-and-record-together-accepted.velle`:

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

shape Fee is Movement as act {        -- a stored record that somebody outside creates
}

-- one sentence over an act and a stored shape together.
-- today: read where the transaction closes, for Withdraw too. A withdrawal of 5 from 8 is turned
--        away, because the posting has been made, the balance is 3, and 5 is above 3.
-- option A: for Withdraw, read when the act arrives, and 5 from 8 goes through, as happens when
--        the sentence is written over Withdraw alone. For Fee nothing changes.
never (Movement where amount > account.balance)

rule ApplyWithdrawal when Withdraw {
    Posting from { account: account, amount: amount }
}

rule ApplyFee when Fee {
    Posting from { account: account, amount: amount }
}
```

`SentenceAboutTheBooksAfterARequestTest` pins both readings ("a sentence over a request and a kept record together is read after the request's rule, and over the request alone before it"). The same holds when the balance is a stored field that the rules assign (`RulesWorkWithinConstraintsTest`, "a sentence over a request and a kept record together that reads a field the request's rule assigns compiles, and is read after the rule"). No spec under `examples/` has such a sentence (`RefusalsReadWhereTheTransactionClosesTest`, "no constraint in the example specs is over a request and a kept shape together").

**Option A. Each shape is read as if the sentence were written over that shape alone, and the compiler advises that the sentence has two moments.** Writing the sentence once per shape silences the advisory and changes nothing else.
- Pro: a sentence over an act is always read when the act arrives, with no exception.
- Pro: the option leans on the principle on advisories. The meaning is defined, the author may not have meant two moments, and the explicit spelling is two sentences.
- Con: one line of the spec is read at two moments. The advisory is what tells the author.
- Con: the compiler keeps one list of the sentences that are checked on arrival. The list would have to name the sentence and the shape.

**Option B. Leave the whole sentence to be read where the transaction closes, as today.**
- Pro: nothing to build.
- Con: the same words mean one thing over an act alone and another when a stored shape shares them, with no message.

**Option C. The spec does not compile, and the message asks for one sentence per shape.**
- Pro: no line of a spec has two moments.
- Con: the meaning is defined, so an error goes against the principle on errors. A sentence that reads nothing a rule changes, such as `never (Movement where amount <= 0)`, means the same at both moments and would have to be exempted.

#### Proposed changes

For option A:

- `compiler/src/main/kotlin/velle/validation/DoorSet.kt`, and the runtime that reads its list: a `never` over a shape taken with `is` is placed once for each shape that takes the named shape.
- A new advisory, with its number and entry in `wiki/Normative/checks.md` and its test. The advisory is drawn only when the two halves are read at different moments and the sentence reads something a rule changes.
- `wiki/Reference/Reference-21-never.md`, and `wiki/Reference/Reference-09-Composing-refinements.md`, "Sharing a field across shapes": one sentence each.
- The two tests named above are turned round.

**Decided:** Option A (Dave, 2027-01-01). Each shape is read as if the sentence were written over that shape alone, and the compiler advises that the sentence has two moments. Dave's reason: such a sentence is problematic, because it is hard to know what the author would have meant.

## 3. The build, once decided

Only D4 needs anything built. In order:

1. `compiler/src/main/kotlin/velle/validation/DoorSet.kt`, and the runtime that reads its list: the list of sentences checked when an act arrives names the sentence and the shape. A `never` over a shape taken with `is` is placed once for each shape that takes the named shape.
2. A new advisory, drawn when a sentence covers an act and a stored shape together, the two halves are read at different moments, and the sentence reads something a rule changes. The message names the act, the stored shape, and both moments, and says to write the sentence once per shape.
3. `wiki/Normative/checks.md` (the advisory's entry), `wiki/Normative/evaluation.md`, "The door's moment", `wiki/Reference/Reference-21-never.md`, and `wiki/Reference/Reference-09-Composing-refinements.md`, "Sharing a field across shapes".
4. Tests: one that draws the advisory; one in which a sentence that reads nothing a rule changes, such as `never (Movement where amount <= 0)`, draws nothing; and the two tests named in D4, turned round.

## 4. Work items

- [ ] Read a `never` over a shared shape once for each shape that takes the shape, in the compiler and in the runtime.
- [ ] Add the advisory and its entry in `wiki/Normative/checks.md`.
- [ ] Update Reference §21, Reference §9, and `evaluation.md`.
- [ ] Write the new tests, and turn round the two tests named in D4.
- [ ] In the settling commit, delete the eleven survey files numbered 73 and their README rows with `tools/work`, and rewrite `SentenceAboutTheBooksAfterARequestTest.kt` to hold its specs itself.
