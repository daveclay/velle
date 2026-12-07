# OQ315 — Whether the error for a scheduled rule tells the author what the problem is

**Status:** opened 2026-12-06 from the build of OQ311. Every decision, D1 to D3, is decided. None awaits Dave. Nothing is built, and section 4 is the plan for the build.

**In plain terms:** When a rule that runs on a schedule would do something that a `never` forbids, the compiler refuses the spec and says which kind of record is involved, such as "an Account". The error does not tell the author what the problem is: the rule would close an account that still holds money. This question asks whether the error should say so, and how the compiler finds the words.

**See:** Reference §21, "What the compiler checks", for the rule about scheduled rules. `wiki/Normative/checks.md` V10, V26, and V29, the three checks that print the error. `wiki/Normative/diagnostics.md`, which pins the text of each error. `compiler/src/main/kotlin/velle/validation/NeverProofs.kt`, function `reportFiringWithNobodyAsking`, which writes the error.

---

## 1. What the compiler says today

Since OQ311, a rule that a request sets off is asked nothing about the prohibitions, because the runtime turns the request away. A rule that fires with nobody asking is different: a rule on a schedule, or a rule behind `after commit`. No person is there to be told no, so the firing would be turned away at every tick. The compiler refuses such a rule when the rule applies to some record for which a `never` forbids what the rule does.

Three checks print the error, one for each thing a rule can do.

| Check | What the rule does | The spec that draws the error |
|---|---|---|
| V10 | assigns a field | `compiler/src/test/resources/diagnostics/V10-nightly-assignment-forbidden.velle` |
| V26 | deletes a record | `compiler/src/test/resources/diagnostics/V26-nightly-delete-forbidden.velle` |
| V29 | creates a record | `compiler/src/test/resources/diagnostics/V29-firing-breaks-never.velle` |

The error ends its first sentence by naming the shapes involved and saying how one points at another, as in "an Order, and a Shipment with order the Order above". The rest of this file calls that part of the error "the description of the shapes".

### The spec where the description of the shapes is enough

The V29 spec is `compiler/src/test/resources/diagnostics/V29-firing-breaks-never.velle`.

```velle
act Order { reference: text  placedOn: Date }                  -- A stored order.
act Payment { order: one Order  paidOn: Date }                 -- A stored payment for an order.
shape UnpaidOrder = Order where not exists (payments)          -- An order with no payment.
act Cancellation { order: one Order  requestedOn: Date }       -- A stored cancellation of an order.
shape CancelledOrder = Order where exists (cancellations)      -- An order with a cancellation.
act Shipment { order: one Order  shippedOn: Date }             -- A stored shipment of an order.

-- "A shipment is never for a cancelled order."
never (Shipment where order is CancelledOrder)

-- "Each night, cancel every order that has gone unpaid for a week."
-- The compiler refuses this rule with check V29.
rule CancelUnpaid
    when (UnpaidOrder where placedOn < today - 7 days and not exists (cancellations))
    on Nightly {
    Cancellation from { order: this, requestedOn: today }      -- This line creates the cancellation.
}
```

The error says that the prohibition forbids the cancellation for "an Order, and a Shipment with order the Order above". An author reads that description as "an order that has a shipment", which is the whole problem. Nothing more is needed here.

### The spec where the description of the shapes is not enough

The V10 spec is `compiler/src/test/resources/diagnostics/V10-nightly-assignment-forbidden.velle`.

```velle
act Account {
    owner: text                          -- The name of the person who owns the account.
    balance: integer                     -- The money the account holds.
    dormant: boolean initially false     -- Whether the account has been marked as unused.
    closed: boolean initially false      -- Whether the account is closed.
}

shape DormantAccount = Account where dormant and not closed   -- An unused account that is still open.

-- "A closed account never has money in it."
never (Account where closed and balance > 0)

transient act MarkDormant {
    account: one Account                 -- The account that a person marks as unused.
}

rule ApplyMarkDormant when MarkDormant {
    account.dormant = true               -- This line marks the account as unused.
}

-- "Each night, close every unused account."
-- The compiler refuses this rule with check V10.
rule CloseDormant when DormantAccount on Nightly {
    closed = true                        -- This line closes the account, whatever the balance is.
}
```

The whole error, as `wiki/Normative/diagnostics.md` pins the text:

> [V10] rule 'CloseDormant' assigns 'Account.closed' on Nightly with nobody asking, and the 'never' (Account where closed and (balance > 0)) forbids that for a record the rule applies to: an Account. No request is there to be turned away, so the firing would be refused at every tick. Say what happens to such a record: condition 'CloseDormant' so that the rule leaves the record alone, or add a prohibition under which the record cannot exist (Reference §21)

The description of the shapes is "an Account". The error does not say that the account in question is an unused account with a balance above zero. The author has to read the rule and the prohibition together and work that out, and then write one of the two answers: `and balance <= 0` in the rule's condition, or `never (DormantAccount where balance > 0)`.

The V26 spec has the same shortfall. The description of the shapes there is "a Payment with order the Order below, and an Order", and the error does not say that the order is a shipped one.

## 2. Six more specs, and what each wording would print

Section 3 describes two ways to word the error, which this section names option A and option B. Option A prints the rule's own condition and then the prohibition's condition as the rule leaves the record. Option B names each field that the prohibition reads and the rule's condition does not. Neither is built. To learn whether either wording comes out right, I wrote six specs that vary what the rule assigns and how the prohibition reads the assigned field. Each of the six compiles to the V10 error today, and each is checked in as a survey file. For each spec I worked out by hand what the two options would print. The compiler printed none of the texts below.

### A value worked out from the record's other fields

The spec is `working-docs/examples/survey/74-scheduled-rule-error-computed-value-refused.velle`.

```velle
act Account {
    used: integer                        -- The units the account used this month.
    fee: integer                         -- The fixed monthly fee.
    creditLimit: integer                 -- The most the account may owe.
    owed: integer initially 0            -- What the account owes.
    billed: boolean initially false      -- Whether the month has been billed.
}

shape UnbilledAccount = Account where not billed   -- An account that has not been billed yet.

-- "An account never owes more than the account's credit limit."
never (Account where owed > creditLimit)

-- "Each month, bill every account for the units used and the fee."
-- The compiler refuses this rule with check V10.
rule Bill when UnbilledAccount on Monthly {
    owed = used + fee                    -- This line works out what the account owes.
    billed = true                        -- This line marks the account as billed.
}
```

- **The record that is a problem:** an unbilled account whose units and fee together come to more than the credit limit.
- **Option A would print:** "an UnbilledAccount where used + fee > creditLimit". The compiler replaces `owed` in the prohibition with `used + fee`, which the rule assigns.
- **Option B would print:** "the condition of 'Bill' says nothing about 'creditLimit'". The prohibition reads `owed` and `creditLimit`, and the rule assigns `owed`.
- **What the spec shows:** option A states the whole condition. Option B leaves out `used` and `fee`, because the prohibition never mentions them, so the author is pointed at one of three fields.

### One field read by both statements, with different limits

The spec is `working-docs/examples/survey/74-scheduled-rule-error-same-field-two-limits-refused.velle`.

```velle
act Account {
    balance: integer                     -- The money the account holds.
    closed: boolean initially false      -- Whether the account is closed.
}

-- "A closed account never has money in it."
never (Account where closed and balance > 0)

-- "Each night, close every open account that holds less than 100."
-- The compiler refuses this rule with check V10.
rule CloseSmall when (Account where not closed and balance < 100) on Nightly {
    closed = true                        -- This line closes the account.
}
```

- **The record that is a problem:** an open account that holds more than 0 and less than 100.
- **Option A would print:** "an Account where not closed and balance < 100, where balance > 0".
- **Option B would print:** nothing, because the rule's condition already reads `balance`. The error keeps today's description of the shapes, "an Account".
- **What the spec shows:** option A is right, and the two limits stand side by side. Option B has nothing to say for this spec.

### A prohibition over another shape, read through a reference

The spec is `working-docs/examples/survey/74-scheduled-rule-error-through-a-reference-refused.velle`.

```velle
act Customer {
    name: text                           -- The customer's name.
    suspended: boolean initially false   -- Whether the customer is suspended.
}

act Invoice {
    customer: one Customer               -- The customer the invoice is for.
    overdue: boolean                     -- Whether the invoice is overdue.
}

act Order {
    customer: one Customer               -- The customer the order is for.
    open: boolean                        -- Whether the order is still open.
}

-- "An open order is never for a suspended customer."
never (Order where open and customer.suspended)

-- "Each night, suspend every customer with an overdue invoice."
-- The compiler refuses this rule with check V10.
rule SuspendLate when (Customer where not suspended and exists (invoices where overdue)) on Nightly {
    suspended = true                     -- This line suspends the customer.
}
```

- **The record that is a problem:** a customer with an overdue invoice who also has an open order.
- **Option A would print:** "a Customer where not suspended and exists (invoices where overdue), and an Order where open with customer the Customer above". The words "with customer the Customer above" are the compiler's, and today's description of the shapes already writes them.
- **Option B would print:** "the condition of 'SuspendLate' says nothing about 'Order.open'".
- **What the spec shows:** option A is right, and needs the compiler's own words to say which order is meant. Option B names the field and does not say that the order is one of the customer's own.

### A prohibition that names refinements

The spec is `working-docs/examples/survey/74-scheduled-rule-error-named-refinement-refused.velle`.

```velle
act Voucher {
    issuedOn: Date                       -- The day the voucher was issued.
    paid: boolean                        -- Whether the voucher was paid for.
    used: boolean initially false        -- Whether the voucher has been used.
    expired: boolean initially false     -- Whether the voucher has expired.
}

shape ExpiredVoucher = Voucher where expired               -- A voucher that has expired.
shape UnusedPaidVoucher = Voucher where paid and not used  -- A voucher that was paid for and not used.

-- "A voucher that was paid for and not used never expires."
never (Voucher where this is ExpiredVoucher and this is UnusedPaidVoucher)

-- "Each night, expire every voucher that is more than a year old."
-- The compiler refuses this rule with check V10.
rule ExpireOld when (Voucher where not expired and issuedOn < today - 365 days) on Nightly {
    expired = true                       -- This line marks the voucher as expired.
}
```

- **The record that is a problem:** a voucher more than a year old that was paid for and not used.
- **Option A would print:** "a Voucher where not expired and issuedOn < today - 365 days, where this is UnusedPaidVoucher". The compiler has to look inside `ExpiredVoucher`, see that the rule makes the voucher one, and keep `UnusedPaidVoucher` by name.
- **Option B would print:** "the condition of 'ExpireOld' says nothing about 'paid' or 'used'".
- **What the spec shows:** option A is right when the compiler keeps the name of a refinement that the rule does not change. Option B names two fields that the author did not write in the prohibition.

### A prohibition with `or`, where the rule's condition already rules one half out

The spec is `working-docs/examples/survey/74-scheduled-rule-error-either-of-two-conditions-refused.velle`.

```velle
act Project {
    idle: boolean                        -- Whether nobody has worked on the project lately.
    archived: boolean initially false    -- Whether the project is archived.
    openTasks: integer                   -- How many tasks are still open.
    unpaidInvoices: integer              -- How many invoices are still unpaid.
}

-- "An archived project never has an open task or an unpaid invoice."
never (Project where archived and (openTasks > 0 or unpaidInvoices > 0))

-- "Each night, archive every idle project that has no open task."
-- The compiler refuses this rule with check V10.
rule ArchiveIdle when (Project where idle and not archived and openTasks == 0) on Nightly {
    archived = true                      -- This line archives the project.
}
```

- **The record that is a problem:** an idle project with no open task and an unpaid invoice.
- **Option A would print:** "a Project where idle and not archived and openTasks == 0, where openTasks > 0 or unpaidInvoices > 0".
- **Option B would print:** "the condition of 'ArchiveIdle' says nothing about 'unpaidInvoices'".
- **What the spec shows:** option A is true as printed, and longer than the problem. The half `openTasks > 0` can never hold beside `openTasks == 0`, and the author has to notice that. To drop that half, the compiler would ask the solver about each half of the `or`. Option B is exactly right here.

### A value read from another record

The spec is `working-docs/examples/survey/74-scheduled-rule-error-value-from-another-record-refused.velle`.

```velle
act Plan {
    name: text                           -- The plan's name.
    limit: integer                       -- How many books a member on the plan may borrow.
}

act Member {
    plan: one Plan                       -- The plan the member is on.
    limit: integer                       -- How many books this member may borrow.
    borrowed: integer                    -- How many books the member has out now.
}

-- "A member's limit is never below what the member has borrowed."
never (Member where limit < borrowed)

-- "Each night, give every member the limit of the member's plan."
-- The compiler refuses this rule with check V10.
rule ApplyPlanLimit when (Member where limit != plan.limit) on Nightly {
    limit = plan.limit                   -- This line copies the plan's limit to the member.
}
```

- **The record that is a problem:** a member who has borrowed more books than the plan's limit allows.
- **Option A would print:** "a Member where limit != plan.limit, where plan.limit < borrowed".
- **Option B would print:** "the condition of 'ApplyPlanLimit' says nothing about 'borrowed'".
- **What the spec shows:** option A states the whole condition. Option B names the right field and leaves the comparison with `plan.limit` to the author.

### What the six specs show, with the three specs of section 1

| Spec | Option A | Option B |
|---|---|---|
| `V10-nightly-assignment-forbidden`, a flag set by the rule | right: "a DormantAccount where balance > 0" | right: names `balance` |
| `74-...-computed-value-refused` | right | names one of three fields |
| `74-...-same-field-two-limits-refused` | right | prints nothing |
| `74-...-through-a-reference-refused` | right, with a linking phrase from the compiler | names the field, not which order |
| `74-...-named-refinement-refused` | right, when the name of the untouched refinement is kept | names fields the author did not write there |
| `74-...-either-of-two-conditions-refused` | true, and longer than the problem | exactly right |
| `74-...-value-from-another-record-refused` | right | names the field, not the comparison |
| `V26-nightly-delete-forbidden`, a delete | has nothing to print | names `Order.shipped` |
| `V29-firing-breaks-never`, a create | has nothing to print, and today's description of the shapes is enough | names nothing useful |

Three findings follow.

1. For a rule that assigns, option A printed a true condition in all seven specs. The reason is that option A makes no judgment. Option A copies the rule's condition, copies the prohibition's condition, and replaces each assigned field with what the rule assigns. Option A can come out longer than the problem, as the spec with `or` shows. In no spec did option A come out wrong.
2. Option B was exactly right once, was incomplete or vague four times, and printed nothing once. Option B is the only one of the two with anything to say for a delete.
3. A delete and a create give option A nothing to work with. The six specs do not test those two, because option A has no proposal there.

The six specs are assignments that I chose. A spec from a real system may assign in a way that none of the six covers, such as a prohibition that counts records. D2 says what the compiler does then.

## 3. What to decide

Roster of the decisions:

- D1: whether the error tells the author what the problem is.
- D2: how the error tells the author what the problem is.
- D3: whether an error or an advisory says which lines of the spec to go to.

### D1. Whether the error tells the author what the problem is · Decided 2026-12-06

Should the error of checks V10, V26, and V29 tell the author what the problem is, beyond naming the shapes involved?

Dave, 2026-12-06, on how to put this decision: "I don't think of the problem as 'what is true' as much as the author needs to be told what the problem is." For the V10 spec of section 1 the problem is that rule `CloseDormant` would close an unused account that still holds money, and the spec says that a closed account never holds money. Today's error leaves the author to work that out.

I recommend yes. OQ311 D3 set the goal that the error names the problem "in the author's own words, so that the author answers the case in the spec", and for the V10 spec the error does not reach that goal.

**If we do it**
- Pro: the author reads the missing condition in the error and writes one of the two answers without working the condition out.
- Pro: the product owner and the engineer see the business situation that they have not discussed yet, which is the reason the compiler refuses the spec at all.
- Con: the compiler has a second thing to get right in each of the three errors. A description that is wrong or incomplete misleads more than today's short description of the shapes does.

**If we don't**
- Pro: nothing is built, and the error never says more than the compiler has shown to be true.
- Con: for a problem that depends on a number or a flag, the author works the condition out by hand from two statements that may be far apart in the spec.
- Con: the error for the V10 spec stays short of the goal that OQ311 D3 set.

**Decided:** yes, 2026-12-06. Dave: "it should provide as much info as needed for the author to understand the problem. Any less is insufficient."

### D2. How the error tells the author what the problem is · Decided 2026-12-06

This section first asked Dave to choose between two wordings, option A and option B. Dave answered that the two are not rivals: each serves the specs where that wording tells the author enough. The section is rewritten to say when the error uses each. Section 2 keeps the names option A and option B, and its findings stand.

**The rule.** The error tells the author enough to understand the problem. The error uses the wording that does so for the spec at hand.

1. **The condition (option A), where the compiler can state one.** For a rule that assigns, the error prints the rule's own condition and then the prohibition's condition with each assigned field replaced by what the rule assigns. For the V10 spec of section 1: "a DormantAccount where balance > 0". Where the prohibition holds an `or`, the compiler asks the solver about each half and leaves out a half that can never hold beside the rule's condition. For `working-docs/examples/survey/74-scheduled-rule-error-either-of-two-conditions-refused.velle` the error then prints "a Project where idle and not archived and openTasks == 0, where unpaidInvoices > 0".
2. **The fields (option B), where the condition is not available or does not say enough.** The error names each field that the prohibition reads and the rule's condition says nothing about. For the delete in `compiler/src/test/resources/diagnostics/V26-nightly-delete-forbidden.velle`, where no assigned field exists to replace, the error says that the condition of `DropDisputed` says nothing about `Order.shipped`.
3. **The description of the shapes stays in every error**, since the description says which records are involved and how one points at another. For the create in `compiler/src/test/resources/diagnostics/V29-firing-breaks-never.velle` the description alone tells the author the problem.

**What section 2 says about which wording serves which spec.** The condition was right for all seven specs with a rule that assigns. The fields were the only wording with anything to say for a delete.

**The compiler prints only a condition that the solver has confirmed.** This is a rule of the build and not a decision for Dave, since an error must never state something false. Before printing a condition, the compiler asks the solver two things: that a record meeting the printed condition can exist, and that the prohibition forbids the rule's effect for every such record. When the solver does not confirm both, the error uses the fields in place of the condition. Section 2 found no wrong condition in seven specs, which is not proof that none exists.

**What is not covered yet.** No spec in this file has a rule that assigns where the condition fails to tell the author enough. When a spec shows one, the error for that spec uses the fields, by the rule above, and the spec joins the survey files.

#### Proposed changes

- `compiler/src/main/kotlin/velle/validation/NeverProofs.kt`: `reportFiringWithNobodyAsking` writes the condition for a rule that assigns, the fields where no condition is available, and the description of the shapes in every error.
- `compiler/src/main/kotlin/velle/validation/NeverObligationCheck.kt`: check V10 hands over what the rule assigns, so that the condition can be written, and asks the solver one query for each half of an `or` in the prohibition.
- `wiki/Normative/diagnostics.md`: regenerated, with the new text of the V10 and V26 errors.
- `wiki/Normative/checks.md` V10, V26, V29: one sentence each on how the error tells the author what the problem is.
- `compiler/src/test/resources/diagnostics/`: the six survey specs of section 2 move here, one file per message that differs, when the build settles.
- `compiler/src/test/kotlin/velle/NeverProofTest.kt`: a test for each of the nine specs that pins what the error says.

**Decided:** both wordings are used, each where that wording tells the author enough, 2026-12-06. Dave: "I don't like splitting D2 when both are possible options depending on potential use cases. The author needs to be told enough to understand the problem, so if option A doesn't provide sufficient info because that option isn't useful for that use case, then it should provide option B if it does."

### D3. Whether an error or an advisory says which lines of the spec to go to · Decided 2026-12-06

Dave raised this decision himself while answering D1, so no question was put to him first. What follows records what runs today and what his answer changes.

**What runs today.** A message from the validator carries a check number and a text, and no line number. The type is `Diagnostic` in `compiler/src/main/kotlin/velle/Model.kt`, with the fields `code`, `message`, `advisory`, and `note`. None of the messages pinned in `wiki/Normative/diagnostics.md` holds a line number. The V10 error of section 1 names rule `CloseDormant` and quotes the `never`, and the author searches the file for both. The parser already records the first line of every top-level declaration (`LocatedDecl` in `compiler/src/main/kotlin/velle/Ast.kt`), and a syntax error already carries its line and column (`VelleSyntaxError` in `compiler/src/main/kotlin/velle/Tokens.kt`).

**The scope.** D3 covers every error and every advisory of the validator, and not only checks V10, V26, and V29. For an error about a rule and a prohibition, the error gives two lines: the line of the rule and the line of the `never`.

#### Proposed changes

- `compiler/src/main/kotlin/velle/Model.kt`: a `Diagnostic` holds the places in the spec that the message is about, each a file name, a line, and the declaration found there.
- `compiler/src/main/kotlin/velle/Parser.kt`: the line of each declaration is kept where the validator can reach the line, including a declaration inside a block, such as a `never` written inside a shape.
- Every check under `compiler/src/main/kotlin/velle/validation/`: each message names the declarations that the message is about, so that the printed message shows their lines.
- `compiler/src/main/kotlin/velle/Generate.kt` and the script `skills/velle-design/scripts/velle`: the printed form of a message shows the file and the lines.
- `wiki/Normative/diagnostics.md`: regenerated, with the lines in every pinned message.
- `wiki/Normative/checks.md`: one paragraph at the top on how a message says where to go.

**Decided:** yes, 2026-12-06. Dave: "the errors and warnings need line numbers; authors need to know where to go to find the relevant parts". Dave confirmed the scope above the same day: "that is what I meant."

## 4. The build

The build has two parts, and the second is the larger.

**Part 1, from D2: the three errors tell the author what the problem is.**

1. `compiler/src/main/kotlin/velle/validation/NeverObligationCheck.kt`: check V10 hands over what the rule assigns, and asks the solver one query for each half of an `or` in the prohibition.
2. `compiler/src/main/kotlin/velle/validation/NeverProofs.kt`: `reportFiringWithNobodyAsking` writes the condition for a rule that assigns, once the solver has confirmed the condition, the fields where no confirmed condition is available, and the description of the shapes in every error.
3. `compiler/src/test/kotlin/velle/NeverProofTest.kt`: a test for each of the nine specs of section 2 that pins what the error says.
4. The six survey specs of section 2 move to `compiler/src/test/resources/diagnostics/`, one file per message that differs, and `wiki/Normative/diagnostics.md` is regenerated.
5. `wiki/Normative/checks.md` V10, V26, V29: one sentence each on how the error tells the author what the problem is.

**Part 2, from D3: every error and advisory says which lines of the spec to go to.**

6. `compiler/src/main/kotlin/velle/Parser.kt`: the line of each declaration is kept where the validator can reach the line, including a declaration inside a block.
7. `compiler/src/main/kotlin/velle/Model.kt`: a `Diagnostic` holds the places in the spec that the message is about, each a file name, a line, and the declaration found there.
8. Every check under `compiler/src/main/kotlin/velle/validation/`: each message names the declarations that the message is about.
9. `compiler/src/main/kotlin/velle/Generate.kt` and the script `skills/velle-design/scripts/velle`: the printed form of a message shows the file and the lines.
10. `wiki/Normative/diagnostics.md` regenerated with the lines in every pinned message, and one paragraph at the top of `wiki/Normative/checks.md` on how a message says where to go.

## 5. Work items

- [x] Build part 1 of section 4: steps 1 to 5. The compiler now prints the texts that section 2 worked out by hand, pinned by `compiler/src/test/kotlin/velle/ProblemOfAFiringInWordsTest.kt`. Two things differ from section 2. A prohibition over another shape, read through a reference, draws the fields and not a condition. The solver confirms that the rule conditioned on the opposite of the printed condition keeps the prohibition, and that some record inside the condition is a problem.
- [x] Build part 2 of section 4: steps 6 to 10. The build differs from steps 6 to 8. No check was changed to name its declarations. `compiler/src/main/kotlin/velle/PlacesInTheSpec.kt` reads each message and finds the declarations that the message names between quotes, and the prohibitions that the message quotes, and gives the line of each. All 105 messages in `wiki/Normative/diagnostics.md` point at one line or more. A place is a line number and the line as written, with no file name, since the command that prints the message names the file once.
