# The validator over every spec of the repository

Written by `conditionsolver.engine.CorpusValidation`. Each spec is validated once, with the prover.

## Summary

- Specs validated: 306.
- Specs that compile: 134.
- Specs that did not reach the validator: 3.
- Time spent validating: 54 seconds.
- The specs that took longest:
  - `condition-solver/mutants/membership/mem-open-flag-created-twice.velle`: 32884 ms.
  - `condition-solver/mutants/membership/mem-flag-offbyone.velle`: 3418 ms.
  - `condition-solver/mutants/pharmacy/ph-correction-dropped-write.velle`: 3007 ms.
  - `condition-solver/mutants/pharmacy/ph-fill-dispensable-received.velle`: 2254 ms.
  - `condition-solver/mutants/pharmacy/ph-reorder-write-minus-one.velle`: 1969 ms.
  - `condition-solver/mutants/pharmacy/ph-reorder-refusal-offbyone.velle`: 1663 ms.
  - `examples/pharmacy/pharmacy.velle`: 1552 ms.
  - `condition-solver/mutants/membership/mem-open-guard-dropped.velle`: 1356 ms.

## Diagnostics by spec

### `compiler/src/test/resources/diagnostics/E1-declared-type-builtin-name.velle`

- error: [E1] 'Date is one of ...': 'Date' is a builtin type name (Reference §5)

### `compiler/src/test/resources/diagnostics/E1-reading-function-builtin-name.velle`

- error: [E1] 'Number is one of ...': its reading function 'number' is a builtin function name; choose another name

### `compiler/src/test/resources/diagnostics/F1-creates-a-union.velle`

- error: [F1] rule 'Make' creates 'Content', which has no records of its own: a record of it is a Post or a Photo; create one of them (Reference §9)

### `compiler/src/test/resources/diagnostics/F1-creates-taken-shape.velle`

- error: [F1] rule 'Mint' creates 'Dated', which has no records of its own: SiteVisit and PlotInspection are Dated; create one of them

### `compiler/src/test/resources/diagnostics/F1-exists-names-unknown-shape.velle`

- error: [F1] exists names unknown shape 'Counselling'

### `compiler/src/test/resources/diagnostics/F1-field-relates-to-unknown-shape.velle`

- error: [F1] 'PickUp.fill' relates to unknown shape 'Fill'

### `compiler/src/test/resources/diagnostics/F1-for-names-unknown-shape.velle`

- error: [F1] unknown shape 'Counselling'

### `compiler/src/test/resources/diagnostics/F1-reads-a-field-the-operands-declare-separately.velle`

- error: [F1] 'views' is declared on 'Post' and 'Photo' separately, so it is not a member of 'Content'; read it after narrowing, 'if this is Post then this.views else ...', or declare 'views' once on a shape they take with 'is' (Reference §9)

### `compiler/src/test/resources/diagnostics/F1-refines-unknown-shape.velle`

- error: [F1] unknown shape or refinement 'Fil'

### `compiler/src/test/resources/diagnostics/F1-shape-named-like-declared-type.velle`

- error: [F1] 'Role' is both a shape and a type declared with 'Role is one of ...'; rename one of them

### `compiler/src/test/resources/diagnostics/F1-takes-unknown-shape.velle`

- error: [F1] 'SiteVisit is Dated' names unknown shape 'Dated'

### `compiler/src/test/resources/diagnostics/F1-word-listed-twice.velle`

- error: [F1] 'Role is one of ...' lists "pharmacist" twice

### `compiler/src/test/resources/diagnostics/F1-words-declared-twice.velle`

- error: [F1] 'Role' is declared twice with 'is one of'; declare it once

### `compiler/src/test/resources/diagnostics/F1-words-one-kotlin-entry.velle`

- error: [F1] 'State is one of ...': "in-progress" and "in progress" would be one entry, 'in_progress', in the generated Kotlin; spell one of them differently

### `compiler/src/test/resources/diagnostics/F2-assigns-through-collection-reading-every-member.velle`

- error: [F2] rule 'Extend' assigns 'Loan.renewals' — declared an integer, given a many of decimal; assign an integer

### `compiler/src/test/resources/diagnostics/F2-collection-beside-one-record.velle`

- error: [F2] 'inheritedBy == this' — compares the collection 'inheritedBy' with a record; a collection is not compared with one value. Write 'this in inheritedBy' to ask whether it is one of them

### `compiler/src/test/resources/diagnostics/F2-collection-beside-one-value.velle`

- error: [F2] 'tags == name' — compares the collection 'tags' with a text; a collection is not compared with one value. Write 'name in tags' to ask whether it is one of them

### `compiler/src/test/resources/diagnostics/F2-collection-has-no-order.velle`

- error: [F2] 'inheritedBy < this' — compares the collection 'inheritedBy' with a record; a collection has no order

### `compiler/src/test/resources/diagnostics/F2-duration-multiplied.velle`

- error: [F2] '2 * (returnedOn - dueOn)' — '*' is not defined on a duration; read it as a number first, 'days(returnedOn - dueOn)' (Reference §5)

### `compiler/src/test/resources/diagnostics/F2-duration-where-a-number-is-declared.velle`

- error: [F2] 'Return.daysLate' is declared an integer and computed as a duration; declare it 'daysLate: duration', or compute an integer, such as 'days(returnedOn - dueOn)' (Reference §5)

### `compiler/src/test/resources/diagnostics/F2-is-held-on-a-value.velle`

- error: [F2] 'seller.name is held' — 'is held' tests one record of a kept shape, and 'seller.name' is not one
- error: [V18] a CloseAccount with seller the Seller below, and a Seller with name "text 1", and a Listing with seller the Seller above can arrive that no rule or 'never' answers, and it is transient, so an unanswered one would be ignored with no record that it arrived. Add a rule over 'CloseAccount' with no condition, refuse the rest with 'never (CloseAccount where not P)' beside a rule on 'P', or write one rule whose reason is a conditional value (Reference §4)

### `compiler/src/test/resources/diagnostics/F2-max-over-words.velle`

- error: [F2] 'max(priority, priority)' — the words of 'Priority' have no order, so 'max' is not defined on them (Reference §5)

### `compiler/src/test/resources/diagnostics/F2-optional-field-off-a-selected-record.velle`

- error: [F2] rule 'Keep' supplies 'Kept.label' — declared a text, given a value that may be absent; test it with 'is some' first, or declare the field 'label: text?'

### `compiler/src/test/resources/diagnostics/F2-required-initially-through-a-selection.velle`

- error: [F2] 'Chart.opened' is declared a Date and may start absent: 'first(patient.visits by seenOn)' may match nothing; declare it 'opened: Date?', or start it where a test shows the selection matches, such as 'exists (patient.visits)' (Reference §10)

### `compiler/src/test/resources/diagnostics/F2-required-property-through-a-selection.velle`

- error: [F2] 'Other.keyFromFirst' is declared a text and may be absent: 'first(upload.rows by key)' may match nothing; declare it 'keyFromFirst: text?', or compute it where a test shows the selection matches, such as 'exists (upload.rows)' (Reference §10)

### `compiler/src/test/resources/diagnostics/F2-value-after-for-as-collection.velle`

- error: [F2] 'Loan for tag' — the subject after 'for' is a record, and 'tag' is a text; to find the records by a value, filter them: Loan where <field> == tag (Reference §10)

### `compiler/src/test/resources/diagnostics/F2-value-after-for-in-exists.velle`

- error: [F2] 'exists Loan for tag' — the subject after 'for' is a record, and 'tag' is a text; to find the records by a value, filter them: exists (Loan where <field> == tag) (Reference §10)

### `compiler/src/test/resources/diagnostics/F2-word-not-listed.velle`

- error: [F2] '"pharmcist"' — 'Role' rejects this constant: "pharmcist" is not one of "pharmacist", "technician", "admin"

### `compiler/src/test/resources/diagnostics/F2-words-have-no-order.velle`

- error: [F2] 'priority < "high"' — the words of 'Priority' have no order, so '<' is not defined on them; compare with '==', '!=', or 'in' (Reference §5)

### `compiler/src/test/resources/diagnostics/F3-declares-and-takes-one-name.velle`

- error: [F3] 'SiteVisit' declares 'due' and takes it from 'Dated'; keep one of the two

### `compiler/src/test/resources/diagnostics/F3-taken-shape-is-an-act.velle`

- error: [F3] 'Dated' is declared an act, and 'SiteVisit' is Dated. A shape other shapes take has no records of its own, so it cannot be committed; declare it 'shape Dated'

### `compiler/src/test/resources/diagnostics/F3-takes-in-a-cycle.velle`

- error: [F3] 'Dated' is Scheduled and 'Scheduled' is Dated: a shape cannot take a shape that takes it; drop one of the two

### `compiler/src/test/resources/diagnostics/F3-takes-one-name-from-two-shapes.velle`

- error: [F3] 'SiteVisit' takes 'due' from both 'Dated' and 'Deadlined'; a shape has one declaration per name, so take one of them, or rename the field on one

### `compiler/src/test/resources/diagnostics/V1-rules-fire-together.velle`

- error: [V1] rules 'MarkLarge' and 'MarkMiddle' both assign Order.tier, and both can fire for one record, for example an Order with amount 101. Give the two rules conditions that exclude each other, such as 'P' for one and 'not P' for the other, or assign Order.tier in one rule (Reference §12)

### `compiler/src/test/resources/diagnostics/V1-rules-not-proven-apart-by-text-length.velle`

- error: [V1] rules 'MarkLong' and 'MarkShort' both assign Product.label, and the compiler cannot prove they never fire for the same record, because it does not reason exactly about `length(code) > 3`, `length(code) < 5`. Give the two rules conditions that exclude each other, such as 'P' for one and 'not P' for the other, or assign Product.label in one rule (Reference §12)

### `compiler/src/test/resources/diagnostics/V1-rules-not-proven-apart.velle`

- error: [V1] rules 'MarkPaid' and 'MarkFew' both assign Invoice.status, and both can fire for one record, for example an Invoice, and a Payment with invoice the Invoice above. Give the two rules conditions that exclude each other, such as 'P' for one and 'not P' for the other, or assign Invoice.status in one rule (Reference §12)

### `compiler/src/test/resources/diagnostics/V1-rules-over-different-shapes.velle`

- error: [V1] rules 'MarkOpen' and 'MarkPaid' both assign Invoice.status, and they are over different shapes, 'Invoice' and 'Payment', that one commit can change together, so the compiler cannot prove they never act on the same record. Give the two rules conditions that exclude each other, such as 'P' for one and 'not P' for the other, or assign Invoice.status in one rule (Reference §12)

### `compiler/src/test/resources/diagnostics/V10-nightly-assignment-forbidden.velle`

- error: [V10] rule 'CloseDormant' assigns 'Account.closed' on the schedule Nightly, which no request sets off, and the 'never' (Account where closed and (balance > 0)) forbids that for a DormantAccount where balance > 0, and these steps from an empty system lead to such a firing: (1) an Account request with owner "text 1", balance 1, dormant true, and closed false; (2) the schedule Nightly ticks. No request is there to be turned away, so the firing would be refused at every tick. Say what happens to such a record: condition 'CloseDormant' so that the rule leaves the record alone, or add a constraint under which the record cannot exist (Reference §21)

### `compiler/src/test/resources/diagnostics/V10-nightly-assignment-reads-another-shape.velle`

- error: [V10] rule 'SuspendLate' assigns 'Customer.suspended' on the schedule Nightly, which no request sets off, and the 'never' (Order where open and customer.suspended) forbids that for a Customer where (not suspended) and (exists (invoices where overdue)), and an Order where open with customer the Customer above, and these steps from an empty system lead to such a firing: (1) a Customer request with name "text 1" and suspended false; (2) an Invoice request with overdue true and customer the Customer from step 1; (3) an Order request with open true and customer the Customer from step 1; (4) the schedule Nightly ticks. No request is there to be turned away, so the firing would be refused at every tick. Say what happens to such a record: condition 'SuspendLate' so that the rule leaves the record alone, or add a constraint under which the record cannot exist (Reference §21)

### `compiler/src/test/resources/diagnostics/V11-optional-step-after-a-selection.velle`

- error: [V11] 'first(upload.rows by key).parent.name' reads through 'first(upload.rows by key).parent', which may be absent; test 'first(upload.rows by key).parent is some' first, or write 'first(upload.rows by key).parent?.name' to read absent when it is (Reference §10)

### `compiler/src/test/resources/diagnostics/V12-nothing-says-at-most-one.velle`

- advisory: [A10] '(OpenDelinquencyFlag for account)?.note' — the '?' after '(OpenDelinquencyFlag for account)' adds nothing: a read through a selection is absent when the selection matched nothing; write '(OpenDelinquencyFlag for account).note' (Reference §10)
- error: [V12] rule 'Remind' reads '(OpenDelinquencyFlag for ...)' as one record, but nothing in the spec says that one 'Account' has at most one 'OpenDelinquencyFlag'. If it has at most one, say so: 'never (Account where count(OpenDelinquencyFlag where account == this) > 1)'. If it can have several, pick one in the read: 'latest(OpenDelinquencyFlag for account by ...)', naming properties that tell apart two records created in one transaction

### `compiler/src/test/resources/diagnostics/V13-for-matches-no-field.velle`

- error: [V13] 'Loan for (Loan for this)' — 'for' matches 0 fields of 'Loan' (needs exactly one; name the field or use the where-filtered form)

### `compiler/src/test/resources/diagnostics/V13-singular-reference-matches-two-fields.velle`

- error: [V13] '(Comment for this)' — 'for' matches 'Comment.target' and 'Comment.post', and a singular reference names one field; select the record through the field meant, first(Comment where <field> == this by <field>) (Reference §14)

### `compiler/src/test/resources/diagnostics/V14-computed-from-itself.velle`

- error: [V14] 'Counter.next' is computed from itself, and there is nothing to start from; compute it from other fields, or read it on a related record one step away

### `compiler/src/test/resources/diagnostics/V14-initially-reads-its-own-field.velle`

- error: [V14] 'Chart.total' starts from its own value, which it does not have until it has started; start it without 'total'

### `compiler/src/test/resources/diagnostics/V14-initially-values-read-each-other.velle`

- error: [V14] 'Chart.doubled' starts from 'Chart.base', which starts from 'Chart.doubled', so neither can be computed first; start one of them without the other

### `compiler/src/test/resources/diagnostics/V14-read-five-steps-away.velle`

- error: [V14] 'Kind.locationHolder' reads itself five steps away, through 'parent.parent.parent.parent.parent'; the compiler can see the chain ends only when the property reads itself one step away. Read 'parent.locationHolder', or write the walk 'walk parent' (Reference §7)

### `compiler/src/test/resources/diagnostics/V14-read-through-selection.velle`

- error: [F2] 'Payment.streakAfter' is declared an integer and may be absent: 'latest(Payment where (account == this.account) and (receivedOn < this.receivedOn) by receivedOn)' may match nothing; declare it 'streakAfter: integer?', or compute it where a test shows the selection matches, such as 'exists (Payment where (account == this.account) and (receivedOn < this.receivedOn))' (Reference §10)
- error: [V14] 'Payment.streakAfter' reads itself through a selection; the compiler can see the chain ends only when the property reads itself one step away, through a field of Payment holding one Payment

### `compiler/src/test/resources/diagnostics/V14-read-two-steps-away.velle`

- error: [V14] 'Kind.locationHolder' reads itself two steps away, through 'parent.parent'; the compiler can see the chain ends only when the property reads itself one step away. Read 'parent.locationHolder', or write the walk 'walk parent' (Reference §7)

### `compiler/src/test/resources/diagnostics/V14-step-comparison-not-strict.velle`

- error: [V14] 'Payment.streakAfter' reads itself on its 'previous', so the chain through 'previous' must end. 'previous' picks by 'receivedOn <= this.receivedOn', which can pick a record with the same 'receivedOn', so the chain can come back to this record; write 'receivedOn < this.receivedOn'

### `compiler/src/test/resources/diagnostics/V14-step-computed.velle`

- error: [V14] 'Kind.locationHolder' reads itself on its 'parent', so the chain through 'parent' must end, and 'parent' is computed, so the compiler cannot see that it does. It can when 'parent' is 'latest' or 'first' over Kind picking a record strictly earlier by a field fixed at creation, as 'previous' does in Reference §19, or when 'parent' is a stored field and the spec says 'never (Kind where parent == this)'; write one of those, or write the walk 'walk parent' (Reference §7)

### `compiler/src/test/resources/diagnostics/V14-step-constraint-assigned.velle`

- error: [V14] 'Kind.locationHolder' reads itself on its 'parent', so the chain through 'parent' must end. 'never (Kind where parent == this)' says so, but rule 'Apply' assigns 'parent', so the compiler cannot rely on it; leave 'parent' as set at creation, or write the walk 'walk parent' (Reference §7)

### `compiler/src/test/resources/diagnostics/V14-step-order-field-assigned.velle`

- error: [V14] 'Payment.streakAfter' reads itself on its 'previous', so the chain through 'previous' must end. 'previous' picks by 'position < this.position', and rule 'Apply' assigns 'position', so the order can change after the fact; pick by a field no rule assigns, or by a 'timestamp on create'

### `compiler/src/test/resources/diagnostics/V14-step-required.velle`

- error: [V14] 'Kind.locationHolder' reads itself on its 'parent', and every record has one, so the chain through 'parent' never ends; declare 'parent: one Kind?' so the record at the top of the chain has none

### `compiler/src/test/resources/diagnostics/V14-step-stored-no-constraint.velle`

- error: [V14] 'Kind.locationHolder' reads itself on its 'parent', so the chain through 'parent' must end, and nothing says a record is never its own 'parent'; write 'never (Kind where parent == this)', or write the walk 'walk parent' (Reference §7)

### `compiler/src/test/resources/diagnostics/V14-two-properties.velle`

- error: [V14] 'Kind.label' is computed from 'Kind.path', which is computed from 'Kind.label', so neither can be computed first; define one of them without the other

### `compiler/src/test/resources/diagnostics/V14-two-refinements.velle`

- error: [V14] shape 'Odd' is defined by 'Even', which is defined by 'Odd', so neither can be decided first; define one of them without the other

### `compiler/src/test/resources/diagnostics/V16-two-rules-create-each-other.velle`

- error: [V16] rules 'Reply' and 'ReReply' each fire from what the other creates, round and round, and neither makes its own condition false; guard one of them so it fires once per record (Reference §18)

### `compiler/src/test/resources/diagnostics/V17-rule-creates-transient-act.velle`

- error: [V17] rule 'Spread' creates transient act 'RenewLoan' — a transient shape arrives as input at the boundary, never as a rule's effect

### `compiler/src/test/resources/diagnostics/V17-typed-with-taken-shape-of-transient-act.velle`

- error: [V17] 'Touch.change' is typed with 'EntryChange', and transient act 'RenameEntry' is EntryChange — a record of it exists only within its own commit's transaction, so nothing durable may point at it; copy the fields the outcome needs instead

### `compiler/src/test/resources/diagnostics/V18-answers-not-proven-over-text-length.velle`

- error: [V18] the compiler cannot prove that a rule or a 'never' answers every 'Register', because it does not reason exactly about `length(code) <= 3`, `length(code) >= 3`, and it is transient, so an unanswered one would be ignored with no record that it arrived. Add a rule over 'Register' with no condition, refuse the rest with 'never (Register where not P)' beside a rule on 'P', or write one rule whose reason is a conditional value (Reference §4)

### `compiler/src/test/resources/diagnostics/V18-answers-not-proven.velle`

- error: [V18] a Withdraw with amount 1 and account the Account below, and an Account with name "text 1", and a Deposit with amount 0 and account the Account above can arrive that no rule or 'never' answers, and it is transient, so an unanswered one would be ignored with no record that it arrived. Add a rule over 'Withdraw' with no condition, refuse the rest with 'never (Withdraw where not P)' beside a rule on 'P', or write one rule whose reason is a conditional value (Reference §4)

### `compiler/src/test/resources/diagnostics/V18-transient-act-unanswered.velle`

- error: [V18] a WithdrawRequest with account the Account below, and an Account with balance -1 can arrive that no rule or 'never' answers, and it is transient, so an unanswered one would be ignored with no record that it arrived. Add a rule over 'WithdrawRequest' with no condition, refuse the rest with 'never (WithdrawRequest where not P)' beside a rule on 'P', or write one rule whose reason is a conditional value (Reference §4)

### `compiler/src/test/resources/diagnostics/V18-word-unanswered.velle`

- error: [V18] a Review with outcome "error" can arrive that no rule or 'never' answers, and it is transient, so an unanswered one would be ignored with no record that it arrived. Add a rule over 'Review' with no condition, refuse the rest with 'never (Review where not P)' beside a rule on 'P', or write one rule whose reason is a conditional value (Reference §4)

### `compiler/src/test/resources/diagnostics/V2-guard-never-made-false.velle`

- error: [V2] rule 'Apply' never leaves its trigger state, so it would fire again for the same record: for example a Deposit with applied false still meets its condition after the body runs; make the body change what its condition reads so the condition becomes false, for example by creating the record a 'not exists' waits for or by setting the field the condition tests (Reference §18)

### `compiler/src/test/resources/diagnostics/V2-guard-not-proven-over-text-length.velle`

- error: [V2] rule 'Shorten' may never leave its trigger state, so it may fire again for the same record: the compiler cannot prove its body takes the record out of its condition, because it does not reason exactly about `length(shortCode) > 3`, `length(code) > 3`; write the guard as a condition the compiler can follow, such as a 'not exists' of a record the body creates or a field the body sets (Reference §18)

### `compiler/src/test/resources/diagnostics/V2-guard-not-proven.velle`

- error: [V2] rule 'Settle' never leaves its trigger state, so it would fire again for the same record: for example an Invoice with total 1 still meets its condition after the body runs; make the body change what its condition reads so the condition becomes false, for example by creating the record a 'not exists' waits for or by setting the field the condition tests (Reference §18)

### `compiler/src/test/resources/diagnostics/V2-guard-over-taken-shape-never-made-false.velle`

- error: [V2] rule 'Sweep' never leaves its trigger state, so it would fire again for the same record: for example a ChargeAttempt still meets its condition after the body runs; make the body change what its condition reads so the condition becomes false, for example by creating the record a 'not exists' waits for or by setting the field the condition tests (Reference §18)

### `compiler/src/test/resources/diagnostics/V20-filters-one-record-on-left.velle`

- error: [V20] rule 'ApplyRename' assigns '(member where name == "").name', and 'member' is one record, not a collection; a filter on the left chooses which members of a collection are written, so write 'member.name = ...' and put the test in the rule's condition (Reference §12)

### `compiler/src/test/resources/diagnostics/V23-assign-and-delete.velle`

- error: [V23] rule 'ApplyDrop' both assigns 'task.done' and deletes 'task' in one commit, and a record cannot be changed and removed at once; drop the assignment, or keep the record (Reference §12)

### `compiler/src/test/resources/diagnostics/V23-delete-a-value.velle`

- error: [V23] rule 'ApplyDrop' deletes 'task.name', which does not name one record through 'one' fields; a delete removes one record, named by a fixed path such as 'delete this' or 'delete listing' (Reference §12)

### `compiler/src/test/resources/diagnostics/V23-delete-through-collection.velle`

- advisory: [A2] 'LineItem.order' is '? initially required' but nothing can make it absent — no rule deletes 'Order' and no rule assigns the field; did you mean the plain required form? (OQ37)
- error: [V23] rule 'ApplyWipe' deletes 'order.lineItems', which goes through a collection; a delete removes one record, so write a rule whose subject is each record to delete, and it fires once per record (Reference §12)

### `compiler/src/test/resources/diagnostics/V23-delete-transient-act.velle`

- error: [V17] 'Purge.ping' references transient act 'Ping' — it exists only within its own commit's transaction, so nothing durable may point at it; copy the fields the outcome needs instead
- error: [V18] a Ping can arrive that no rule or 'never' answers, and it is transient, so an unanswered one would be ignored with no record that it arrived. Add a rule over 'Ping' with no condition, refuse the rest with 'never (Ping where not P)' beside a rule on 'P', or write one rule whose reason is a conditional value (Reference §4)
- error: [V23] rule 'ApplyPurge' deletes the transient act 'Ping', which is not kept after its commit, so there is nothing to delete (Reference §4)

### `compiler/src/test/resources/diagnostics/V23-delete-twice.velle`

- error: [V23] rule 'ApplyDrop' deletes 'task' twice in one body; delete it once

### `compiler/src/test/resources/diagnostics/V23-two-deleters.velle`

- error: [V15] 'DropFirst' writes instances of 'Task' (a delete the read consults), which sibling 'DropSecond' reads in its body — outcome depends on unstated order; state the intent (OQ16)
- error: [V15] 'DropSecond' writes instances of 'Task' (a delete the read consults), which sibling 'DropFirst' reads in its body — outcome depends on unstated order; state the intent (OQ16)
- error: [V23] rules 'DropFirst' and 'DropSecond' can both fire from one commit and each deletes a 'Task', and both can fire for one record, for example a Drop, so the two could delete one record; condition one so the two cannot fire together (Reference §12)

### `compiler/src/test/resources/diagnostics/V23-writer-beside-deleter.velle`

- error: [V15] 'DropIt' writes instances of 'Task' (a delete the read consults), which sibling 'Mark' reads in its body — outcome depends on unstated order; state the intent (OQ16)
- error: [V23] rule 'Mark' assigns 'Task.done' and rule 'DropIt' deletes a 'Task', both can fire from one commit, and both can fire for one record, for example a Drop, so one record could be changed and removed at once; condition one so the two cannot fire together (Reference §12)

### `compiler/src/test/resources/diagnostics/V24-delete-a-held-record.velle`

- error: [V24] rule 'SweepClosing' deletes a 'Seller' ('delete this') on the schedule Nightly, which no request sets off, and 'Listing.seller: one Seller' is a required reference, so a 'Seller' cannot be deleted while a 'Listing' points at it. No request is there to be turned away, so the firing would be refused at every tick: condition the rule on 'this is not held', delete the 'Listing' in the same rule, or declare the reference 'seller: one Seller? initially required' so that the reference goes absent when the 'Seller' is deleted (Reference §12)

### `compiler/src/test/resources/diagnostics/V24-delete-through-a-kept-reference.velle`

- error: [V24] rule 'ApplyDrop' deletes a 'Seller' ('delete listing.seller') and keeps the 'Listing' that points at it, and 'Listing.seller: one Seller' is a required reference, so every firing of 'ApplyDrop' would leave 'listing' pointing at a deleted record and its request would be turned away: delete 'listing' in the same rule, assign 'listing.seller' another 'Seller' in the same rule, or declare the reference 'seller: one Seller? initially required' so that the reference goes absent when the 'Seller' is deleted (Reference §12)

### `compiler/src/test/resources/diagnostics/V25-delete-guard-evidence.velle`

- advisory: [A2] 'DepositApplication.deposit' is '? initially required' but nothing can make it absent — no rule deletes 'Deposit' and no rule assigns the field; did you mean the plain required form? (OQ37)
- advisory: [A5] every commit touching Account joins a single queue. Reads Account.balance with no path back to any key (rule ApplyDeposit), so any two such commits conflict. State the policy: - correlate the read (relate Account to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule ApplyDeposit (OQ40)
- advisory: [A5] every commit touching Deposit joins a single queue. Reads Deposit.account with no path back to any key (rule ApplyDeposit), so any two such commits conflict. State the policy: - correlate the read (relate Deposit to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule ApplyDeposit (OQ40)
- advisory: [A5] every commit touching DepositApplication joins a single queue. Consults DepositApplication through a path the derivation cannot key (rule ApplyDeposit), so any two such commits conflict. State the policy: - correlate the read (relate DepositApplication to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule ApplyDeposit (OQ40)
- error: [V25] rule 'ApplyPurge' deletes a 'DepositApplication' ('delete application'), and rule 'ApplyDeposit' fires only while none exists ('not exists DepositApplication ...'), and it can delete any 'DepositApplication', so the delete would make 'ApplyDeposit' fire again for the same record; keep the evidence of 'ApplyDeposit' as a field on the record instead, condition 'ApplyPurge' so it never deletes one the guard reads, or record the reversal as data if the rule is meant to fire again (Reference §18)

### `compiler/src/test/resources/diagnostics/V25-delete-singular-read.velle`

- advisory: [A5] every commit touching DelinquencyFlag joins a single queue. Consults DelinquencyFlag through a path the derivation cannot key (rule Escalate), so any two such commits conflict. State the policy: - correlate the read (relate DelinquencyFlag to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule Escalate (OQ40)
- advisory: [A5] every commit touching Resolution joins a single queue. Consults Resolution through a path the derivation cannot key (rule Escalate), so any two such commits conflict. State the policy: - correlate the read (relate Resolution to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule Escalate (OQ40)
- error: [V12] rule 'Escalate' reads '(OpenFlag for ...)' as one record, but nothing in the spec says that one 'Account' has at most one 'OpenFlag'. If it has at most one, say so: 'never (Account where count(OpenFlag where account == this) > 1)'. If it can have several, pick one in the read: 'latest(OpenFlag for this by ...)', naming properties that tell apart two records created in one transaction
- error: [V25] rule 'ApplyPurge' deletes a 'DelinquencyFlag' ('delete flag'), and rule 'Escalate' reads '(OpenFlag for ...)' as the one record, and it can delete a member of 'OpenFlag', for example when the rule fires for a Purge with flag a DelinquencyFlag, so the delete could remove it while the read still needs it; condition 'ApplyPurge' so it deletes only records that are not in 'OpenFlag', or keep the record (Reference §12)

### `compiler/src/test/resources/diagnostics/V26-nightly-delete-forbidden.velle`

- error: [V26] rule 'DropDisputed' deletes a 'Payment' ('delete this') on the schedule Nightly, which no request sets off, and the 'never' (Order where shipped and (not (exists Payment for this))) forbids that for a record the rule applies to, and these steps from an empty system lead to such a firing: (1) an Order request with shipped false; (2) a Pay request with amount 0 and order the Order from step 1; (3) a Ship request with order the Order from step 1; (4) a Dispute request with payment the Payment from step 2; (5) the schedule Nightly ticks. The constraint reads 'Order.shipped' and 'Payment.order', and the condition of 'DropDisputed' says nothing about those fields. No request is there to be turned away, so the firing would be refused at every tick. Say what happens to such a record: condition 'DropDisputed' so that the rule leaves the record alone, or add a constraint under which the record cannot exist (Reference §21)

### `compiler/src/test/resources/diagnostics/V27-undeletable-reached.velle`

- error: [V18] a Discard with listing the Listing below, and a Listing with price 0 can arrive that no rule or 'never' answers, and it is transient, so an unanswered one would be ignored with no record that it arrived. Add a rule over 'Discard' with no condition, refuse the rest with 'never (Discard where not P)' beside a rule on 'P', or write one rule whose reason is a conditional value (Reference §4)
- error: [V27] rule 'ApplyDiscard' deletes a 'Listing' ('delete listing'), but a member of 'PricedListing' is undeletable, and these steps from an empty system lead to a firing that deletes a member: (1) a Listing request with price 101; (2) a Discard request with listing the Listing from step 1. Condition the rule so it deletes only records outside 'PricedListing', such as 'not (listing is PricedListing)', so a refused delete is kept as data (Reference §8, "Frozen fields")

### `compiler/src/test/resources/diagnostics/V29-firing-breaks-never.velle`

- advisory: [A5] every commit touching Cancellation joins a single queue. Consults Cancellation through 'cancellations' with no keyable owner (never #1), so any two such commits conflict. State the policy: - correlate the read (relate Cancellation to the shape that partitions it), or - declare `tolerates contention` on the never #1 (OQ40)
- advisory: [A5] every commit touching Shipment joins a single queue. Reads Shipment.order with no path back to any key (never #1), so any two such commits conflict. State the policy: - correlate the read (relate Shipment to the shape that partitions it), or - declare `tolerates contention` on the never #1 (OQ40)
- error: [V29] rule 'CancelUnpaid' creates a 'Cancellation' on the schedule Nightly, which no request sets off, and the 'never' (Shipment where order is CancelledOrder) forbids that for a record the rule applies to, and these steps from an empty system lead to such a firing: (1) an Order request with reference "text 1" and placedOn 1970-01-01; (2) a Shipment request with shippedOn 2024-10-04 and order the Order from step 1; (3) the schedule Nightly ticks at 1970-01-09T12:00. No request is there to be turned away, so the firing would be refused at every tick. Say what happens to such a record: condition 'CancelUnpaid' so that the rule leaves the record alone, or add a constraint under which the record cannot exist (Reference §21)

### `compiler/src/test/resources/diagnostics/V34-assigns-in-block-of-two-names-over-filter.velle`

- error: [V34] rule 'Extend' assigns 'loan.flagged' within 'for each loan in (member.loans where dueOn < today), step from 1 to times', which has more than one name, so one loan is met more than once and 'loan.flagged' could be written twice in one commit; an assignment stands in blocks of one name; to write 'flagged' on the members of '(member.loans where dueOn < today)', write '(member.loans where dueOn < today).flagged = true' in the rule, outside the block (Reference §12)

### `compiler/src/test/resources/diagnostics/V34-assigns-in-block-of-two-names.velle`

- error: [V34] rule 'Extend' assigns 'loan.flagged' within 'for each loan in member.loans, step from 1 to times', which has more than one name, so one loan is met more than once and 'loan.flagged' could be written twice in one commit; an assignment stands in blocks of one name; to write 'flagged' on every member of 'member.loans', write 'member.loans.flagged = true' in the rule, outside the block (Reference §6)

### `compiler/src/test/resources/diagnostics/V34-assigns-in-inner-block-not-from-outer-name.velle`

- advisory: [A5] every commit touching Book joins a single queue. `Book` reads every Book and correlates to no key (rule LabelBooks), so any two such commits conflict. State the policy: - correlate the read (relate Book to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule LabelBooks (OQ40)
- error: [V34] rule 'LabelBooks' assigns 'book.label' within 'for each book in Book', whose collection does not start from 'shelf', so one book can be met under more than one shelf and written once for each; a block inside another assigns only when it runs over the records that point at 'shelf' through a 'one' field (Reference §14)

### `compiler/src/test/resources/diagnostics/V34-assigns-in-inner-block-over-declared-many.velle`

- error: [V34] rule 'LabelBooks' assigns 'book.label' within 'for each book in shelf.books', and 'shelf.books' is a declared 'many', so one book can be met under more than one shelf and written once for each; a block inside another assigns only when it runs over the records that point at 'shelf' through a 'one' field (Reference §14)

### `compiler/src/test/resources/diagnostics/V34-assigns-in-inner-block-over-derived.velle`

- advisory: [A5] every commit touching Book joins a single queue. Writes a Book whose 'shelf' reference the derivation cannot key (rule LabelBooks), so any two such commits conflict. State the policy: - correlate the read (relate Book to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule LabelBooks (OQ40)
- error: [V34] rule 'LabelBooks' assigns 'book.label' within 'for each book in shelf.unlabelled', and 'shelf.unlabelled' is derived, so one book can be met under more than one shelf and written once for each; a block inside another assigns only when it runs over the records that point at 'shelf' through a 'one' field (Reference §14)

### `compiler/src/test/resources/diagnostics/V34-assigns-in-inner-block-over-other-side-of-many.velle`

- error: [V34] rule 'LabelShelves' assigns 'shelf.label' within 'for each shelf in book.shelfs', and 'book.shelfs' is the other side of a 'many', so one shelf can be met under more than one book and written once for each; a block inside another assigns only when it runs over the records that point at 'book' through a 'one' field (Reference §14)

### `compiler/src/test/resources/diagnostics/V34-assigns-the-record-itself.velle`

- error: [V34] rule 'Extend' assigns 'loan' within 'for each loan in member.loans', which names the record itself; the left side is one stored field of 'loan' (Reference §14)

### `compiler/src/test/resources/diagnostics/V34-assigns-through-other-name.velle`

- error: [V34] rule 'Extend' assigns 'member.lastRenewed' within 'for each loan in member.loans', which would write it once for each loan; an assignment in a block writes a field of the block's own name, here 'loan', and any other is written in the rule, outside the block (Reference §14)

### `compiler/src/test/resources/diagnostics/V34-assigns-through-outer-block-name.velle`

- error: [V34] rule 'LabelShelves' assigns 'shelf.label' within 'for each book in shelf.books', so one shelf would be written once for each book; an assignment in a block writes a field of that block's own name, here 'book' (Reference §14)

### `compiler/src/test/resources/diagnostics/V34-assigns-through-record-reached.velle`

- error: [V34] rule 'Extend' assigns 'loan.member.lastRenewed' within 'for each loan in member.loans', and one record reached through 'loan' can be reached from more than one loan and written once for each; the left side is one stored field of 'loan' (Reference §14)

### `compiler/src/test/resources/diagnostics/V34-assigns-within-block-over-numbers.velle`

- error: [V34] rule 'Extend' assigns 'loan.renewals' within 'for each step from 1 to times', which runs over numbers, not records, so 'loan.renewals' could be written once for each number; an assignment stands in blocks over collections of records (Reference §14)

### `compiler/src/test/resources/diagnostics/V34-assigns-within-block-over-values.velle`

- error: [V34] rule 'Extend' assigns 'loan.note' within 'for each tag in tags', which runs over values, not records, so 'loan.note' could be written once for each value; an assignment stands in blocks over collections of records (Reference §14)

### `compiler/src/test/resources/diagnostics/V38-a-rule-between-two-creations.velle`

- error: [V38] An Account where balance < 0, and that has no OpenDelinquencyFlag, gets a 'DelinquencyFlag' from two rules. 'OpenDelinquencyEpisode' creates one for the Account. 'Forgive' runs first and writes balance = 0, which takes the Account into the condition of 'OpenClearedEpisode', and 'OpenClearedEpisode' then creates another for the same Account. 'never (Account where count(OpenDelinquencyFlag where account == this) > 1)' allows an Account at most one OpenDelinquencyFlag. Each of the two rules checks that the Account has no OpenDelinquencyFlag. Both rules check the same Account before either rule creates its 'DelinquencyFlag', so both checks pass, and each rule creates one. The spec does not say which of the two rules creates the 'DelinquencyFlag'. Say which one: for 'OpenDelinquencyEpisode' to create the 'DelinquencyFlag', make 'Forgive' run after the request's transaction: 'rule Forgive when Delinquent after commit, Hourly'. 'OpenDelinquencyEpisode' then creates its 'DelinquencyFlag' first, before 'Forgive' runs, and 'OpenClearedEpisode' finds that 'DelinquencyFlag' and does not fire. 'Hourly' runs 'Forgive' again each hour for an Account that a lost firing missed; for 'OpenClearedEpisode' to create the 'DelinquencyFlag', keep 'OpenDelinquencyEpisode' from firing for an Account that 'Forgive' changes: 'Forgive' fires for every Account that 'OpenDelinquencyEpisode' fires for, so remove 'OpenDelinquencyEpisode'. The conditions involved: 'Delinquent' is Account where balance < 0 'Cleared' is Account where balance >= 0 'Forgive' fires when Delinquent 'OpenDelinquencyEpisode' fires when (Delinquent where not (exists OpenDelinquencyFlag for this)) 'OpenClearedEpisode' fires when (Cleared where not (exists OpenDelinquencyFlag for this))

### `compiler/src/test/resources/diagnostics/V38-a-rule-brings-the-record-back.velle`

- error: [V38] An Account where balance < 0, and that has no OpenDelinquencyFlag, gets a 'DelinquencyFlag' from 'OpenDelinquencyEpisode' twice. 'OpenDelinquencyEpisode' creates one for the Account. 'Forgive' runs first, and 'Recharge', which its commit sets off, writes balance = -1 and recharged = true, which takes the Account out of the condition of 'OpenDelinquencyEpisode' and back in, and 'OpenDelinquencyEpisode' then fires for it a second time. 'never (Account where count(OpenDelinquencyFlag where account == this) > 1)' allows an Account at most one OpenDelinquencyFlag. 'OpenDelinquencyEpisode' checks that the Account has no OpenDelinquencyFlag each time it is chosen, and it is chosen again before its first 'DelinquencyFlag' is created. Say that 'OpenDelinquencyEpisode' fires once for the Account: make 'Forgive' run after the request's transaction: 'rule Forgive when Delinquent after commit, Hourly'. 'OpenDelinquencyEpisode' then creates its 'DelinquencyFlag' first, before 'Forgive' runs, and 'OpenDelinquencyEpisode' finds that 'DelinquencyFlag' and does not fire again. 'Hourly' runs 'Forgive' again each hour for an Account that a lost firing missed. The conditions involved: 'Delinquent' is Account where balance < 0 'Zeroed' is Account where balance == 0 'Forgive' fires when Delinquent 'Recharge' fires when (Zeroed where not recharged) 'OpenDelinquencyEpisode' fires when (Delinquent where not (exists OpenDelinquencyFlag for this))

### `compiler/src/test/resources/diagnostics/V38-two-rules-break-the-limit.velle`

- error: [V38] An Account where balance < 0, and that has no OpenDelinquencyFlag, gets a 'DelinquencyFlag' from two rules, 'OpenOwingEpisode' and 'OpenDelinquencyEpisode'. 'OpenDelinquencyEpisode' can never take effect: every Account it fires for also gets a 'DelinquencyFlag' from 'OpenOwingEpisode', so every request that sets it off is turned away. 'never (Account where count(OpenDelinquencyFlag where account == this) > 1)' allows an Account at most one OpenDelinquencyFlag. Each of the two rules checks that the Account has no OpenDelinquencyFlag. Both rules check the same Account before either rule creates its 'DelinquencyFlag', so both checks pass, and each rule creates one. The spec does not say which of the two rules creates the 'DelinquencyFlag'. Say which one: for 'OpenOwingEpisode' to create the 'DelinquencyFlag', 'OpenOwingEpisode' fires for every Account that 'OpenDelinquencyEpisode' fires for, so remove 'OpenDelinquencyEpisode'; for 'OpenDelinquencyEpisode' to create the 'DelinquencyFlag', add 'and not (balance < 0)' to the condition of 'OpenOwingEpisode'. The conditions involved: 'Owing' is Account where balance < 10 'Delinquent' is Account where balance < 0 'OpenOwingEpisode' fires when (Owing where not (exists OpenDelinquencyFlag for this)) 'OpenDelinquencyEpisode' fires when (Delinquent where not (exists OpenDelinquencyFlag for this))

### `compiler/src/test/resources/diagnostics/V38-two-rules-partly-overlap.velle`

- error: [V38] An Account where balance < 10 and balance > 5, and that has no OpenDelinquencyFlag, gets a 'DelinquencyFlag' from two rules, 'FlagLow' and 'FlagWatched'. 'never (Account where count(OpenDelinquencyFlag where account == this) > 1)' allows an Account at most one OpenDelinquencyFlag. Each of the two rules checks that the Account has no OpenDelinquencyFlag. Both rules check the same Account before either rule creates its 'DelinquencyFlag', so both checks pass, and each rule creates one. The spec does not say which of the two rules creates the 'DelinquencyFlag'. Say which one: for 'FlagLow' to create the 'DelinquencyFlag', add 'and not (balance < 10)' to the condition of 'FlagWatched'; for 'FlagWatched' to create the 'DelinquencyFlag', add 'and not (balance > 5)' to the condition of 'FlagLow'. The conditions involved: 'Low' is Account where balance < 10 'Watched' is Account where balance > 5 'FlagLow' fires when (Low where not (exists OpenDelinquencyFlag for this)) 'FlagWatched' fires when (Watched where not (exists OpenDelinquencyFlag for this))

### `compiler/src/test/resources/diagnostics/V39-refinement-no-record-can-be-in.velle`

- error: [V39] no record can ever be a 'Odd': no Deposit meets 'Deposit where (amount > 5) and (amount < 3)', so nothing written over 'Odd' ever takes effect; change its condition so that some Deposit can meet it, or remove 'Odd'

### `compiler/src/test/resources/diagnostics/V39-rule-condition-no-record-can-meet.velle`

- error: [V39] rule 'Flag' can never fire: no Deposit meets its condition 'Deposit where (amount > 5) and (amount < 3)'; change the condition so that some Deposit can meet it, or remove the rule

### `compiler/src/test/resources/diagnostics/V4-after-commit-bare.velle`

- error: [V4] rule 'Confirm' fires 'after commit', in a transaction of its own, so a firing can be lost between the commit and the rule, and nothing would find it; trigger the rule on a guard, a condition its body makes false by creating a record or setting a field, and add a backup schedule beside 'after commit' (Reference §18)

### `compiler/src/test/resources/diagnostics/V4-after-commit-guard-no-schedule.velle`

- error: [V4] rule 'Apply' fires 'after commit' with a guard but no backup schedule, so a lost firing would never be retried; add a schedule beside it, 'after commit, Hourly' (Reference §18)

### `compiler/src/test/resources/diagnostics/V4-after-commit-schedule-no-guard.velle`

- error: [V4] rule 'Confirm' fires 'after commit' and on a schedule without a guard, so a lost firing would never be found and the schedule would fire it again for every record; trigger the rule on a guard, a condition its body makes false by creating a record or setting a field (Reference §18)

### `compiler/src/test/resources/diagnostics/V40-every-record-of-an-act-forbidden.velle`

- error: [V40] no 'Deposit' can ever be accepted: every Deposit meets (Deposit where amount > 5) or (Deposit where amount <= 5), each of which the spec forbids; change one of them so that some Deposit meets neither

### `compiler/src/test/resources/diagnostics/V41-rule-and-constraint-cannot-both-take-effect.velle`

- error: [V41] rule 'Ship' and the 'never' (Order where (exists Shipment for this) and (not (exists Payment for this))) cannot both take effect: every firing of 'Ship' leaves a record in the state the constraint forbids, so 'Ship' never fires without its request being turned away, and these steps from an empty system lead to such a firing: (1) an Order request with total 0. Change the condition of 'Ship' so that it does not fire then, or change the constraint

### `compiler/src/test/resources/diagnostics/V5-frozen-field-written.velle`

- error: [V18] a ChangeDue with invoice the Invoice below, and an Invoice with amount 0 can arrive that no rule or 'never' answers, and it is transient, so an unanswered one would be ignored with no record that it arrived. Add a rule over 'ChangeDue' with no condition, refuse the rest with 'never (ChangeDue where not P)' beside a rule on 'P', or write one rule whose reason is a conditional value (Reference §4)
- error: [V5] rule 'ApplyDue' writes Invoice.due, frozen while a member of 'LargeInvoice', and these steps from an empty system lead to a firing that writes one that is a member: (1) an Invoice request with amount 101 and due 2024-10-04; (2) a ChangeDue request with newDue 2024-10-04 and invoice the Invoice from step 1. Condition the rule so the record it writes is never in 'LargeInvoice', such as 'not (invoice is LargeInvoice)' (Reference §8, "Frozen fields")

### `compiler/src/test/resources/diagnostics/V8-fold-applied-twice.velle`

- error: [V8] 'Account.balance' is computed from its own value by rule 'ApplyDeposit', which can fire more than once for one record, so the same record could be folded in twice; guard the rule so it fires once per record (Reference §18), derive 'balance' from the records instead, add a scheduled rule that recomputes it, or declare 'balance' with 'tolerates duplication' (Reference §19)

### `compiler/src/test/resources/diagnostics/V8-fold-order-dependent.velle`

- error: [V8] 'Account.streak' is computed from its own value by rule 'TrackStreak', which runs on a schedule, and the records one run handles have no order, so the result depends on which is folded in first; compute it from the records in order, as 'streakAfter' does from its predecessor in Reference §19, or declare 'streak' with 'tolerates reordering'

### `condition-solver/examples/deposit-restores-service.velle`

- No diagnostic.

### `condition-solver/examples/expense-reimbursement.velle`

- error: [V41] rule 'Reimburse' and the 'never' (Claim where (exists Reimbursement for this) and (not (exists Receipt for this))) cannot both take effect: every firing of 'Reimburse' leaves a record in the state the constraint forbids, so 'Reimburse' never fires without its request being turned away, and these steps from an empty system lead to such a firing: (1) a Claim request with employee "text 1" and amount 0. Change the condition of 'Reimburse' so that it does not fire then, or change the constraint

### `condition-solver/examples/invoice-settle-narrowed.velle`

- No diagnostic.

### `condition-solver/examples/invoice-settle.velle`

- No diagnostic.

### `condition-solver/examples/invoice-void-frozen.velle`

- No diagnostic.

### `condition-solver/examples/listing-rejected-sweep.velle`

- No diagnostic.

### `condition-solver/examples/loan-request.velle`

- No diagnostic.

### `condition-solver/examples/meter-allowance-trim.velle`

- No diagnostic.

### `condition-solver/examples/overdraft-cover-chain.velle`

- error: [V16] rules 'OpenOverdraft' and 'CoverShortfall' each fire from what the other creates, round and round, and neither makes its own condition false; guard one of them so it fires once per record (Reference §18)

### `condition-solver/examples/parts-order.velle`

- No diagnostic.

### `condition-solver/examples/permit-quota-boundary.velle`

- No diagnostic.

### `condition-solver/examples/seat-claim.velle`

- No diagnostic.

### `condition-solver/examples/studio-reservation.velle`

- No diagnostic.

### `condition-solver/examples/subscription-autotopup.velle`

- error: [V10] rule 'Renew' assigns 'Account.balance' on the schedule Nightly, which no request sets off, and the 'never' (Account where (balance + creditLimit) < 0) forbids that for a record the rule applies to, and these steps from an empty system lead to such a firing: (1) an Account request with owner "text 1", balance 0, creditLimit 0, autoTopUp true, and topUpAmount 0; (2) a Subscription request with price 1, paidThrough 1970-01-01, and account the Account from step 1; (3) the schedule Nightly ticks at 1970-01-01T12:00. The constraint reads 'Account.creditLimit', and the condition of 'Renew' says nothing about that field. No request is there to be turned away, so the firing would be refused at every tick. Say what happens to such a record: condition 'Renew' so that the rule leaves the record alone, or add a constraint under which the record cannot exist (Reference §21)
- error: [V16] rule 'TopUp' fires from what it creates itself, round and round, and never makes its own condition false; guard it so it fires once per record (Reference §18)

### `condition-solver/examples/subscription-overdraw.velle`

- error: [V10] rule 'Renew' assigns 'Account.balance' on the schedule Nightly, which no request sets off, and the 'never' (Account where (balance + creditLimit) < 0) forbids that for a record the rule applies to, and these steps from an empty system lead to such a firing: (1) an Account request with owner "text 1", balance 0, and creditLimit 0; (2) a Subscription request with price 1, paidThrough 1970-01-01, and account the Account from step 1; (3) the schedule Nightly ticks at 1970-01-01T12:00. The constraint reads 'Account.creditLimit', and the condition of 'Renew' says nothing about that field. No request is there to be turned away, so the firing would be refused at every tick. Say what happens to such a record: condition 'Renew' so that the rule leaves the record alone, or add a constraint under which the record cannot exist (Reference §21)

### `condition-solver/examples/subscription-writeoff.velle`

- No diagnostic.

### `condition-solver/examples/ticket-priority-chain.velle`

- advisory: [A5] every commit touching Ticket joins a single queue. Reads Ticket.priority with no path back to any key (never #1), so any two such commits conflict. State the policy: - correlate the read (relate Ticket to the shape that partitions it), or - declare `tolerates contention` on the never #1 (OQ40)
- advisory: [A5] every commit touching Ticket joins a single queue. Writes a Ticket whose 'parent' reference the derivation cannot key (rule RaiseParent), so any two such commits conflict. State the policy: - correlate the read (relate Ticket to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule RaiseParent (OQ40)
- error: [V18] an Escalate with priority 0 and ticket the Ticket below, and a Ticket with priority 0 can arrive that no rule or 'never' answers, and it is transient, so an unanswered one would be ignored with no record that it arrived. Add a rule over 'Escalate' with no condition, refuse the rest with 'never (Escalate where not P)' beside a rule on 'P', or write one rule whose reason is a conditional value (Reference §4)

### `condition-solver/examples/visit-sibling-intake.velle`

- No diagnostic.

### `condition-solver/examples/z3-parity/approval-chain-flag.velle`

- advisory: [A5] every commit touching Approver joins a single queue. Reads Approver.limit with no path back to any key (rule AutoApprove), so any two such commits conflict. State the policy: - correlate the read (relate Approver to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AutoApprove (OQ40)
- advisory: [A5] every commit touching PurchaseRequest joins a single queue. Reads PurchaseRequest.checked with no path back to any key (rule AutoApprove), so any two such commits conflict. State the policy: - correlate the read (relate PurchaseRequest to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AutoApprove (OQ40)
- advisory: [A5] every commit touching PurchaseRequest joins a single queue. Reads PurchaseRequest.checked with no path back to any key (rule Recheck), so any two such commits conflict. State the policy: - correlate the read (relate PurchaseRequest to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule Recheck (OQ40)

### `condition-solver/examples/z3-parity/approval-chain-plain.velle`

- advisory: [A5] every commit touching Approver joins a single queue. Reads Approver.limit with no path back to any key (rule AutoApprove), so any two such commits conflict. State the policy: - correlate the read (relate Approver to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AutoApprove (OQ40)
- advisory: [A5] every commit touching PurchaseRequest joins a single queue. Reads PurchaseRequest.level with no path back to any key (rule AutoApprove), so any two such commits conflict. State the policy: - correlate the read (relate PurchaseRequest to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AutoApprove (OQ40)
- error: [V16] rule 'AutoApprove' fires from what it creates itself, round and round, and never makes its own condition false; guard it so it fires once per record (Reference §18)

### `condition-solver/examples/z3-parity/arithmetic-forms.velle`

- error: [V39] no record can ever be a 'DivOdd': no Line meets 'Line where (quantity >= 0) and ((quantity / 2) < 0)', so nothing written over 'DivOdd' ever takes effect; change its condition so that some Line can meet it, or remove 'DivOdd'
- error: [V39] no record can ever be a 'NegProduct': no Line meets 'Line where ((quantity >= 0) and (price >= 0)) and ((quantity * price) < 0)', so nothing written over 'NegProduct' ever takes effect; change its condition so that some Line can meet it, or remove 'NegProduct'
- error: [V39] no record can ever be a 'SameProduct': no Line meets 'Line where ((quantity * price) > 3) and ((quantity * price) < 2)', so nothing written over 'SameProduct' ever takes effect; change its condition so that some Line can meet it, or remove 'SameProduct'
- error: [V39] no record can ever be a 'SquareNeg': no Line meets 'Line where (quantity * quantity) < 0', so nothing written over 'SquareNeg' ever takes effect; change its condition so that some Line can meet it, or remove 'SquareNeg'

### `condition-solver/examples/z3-parity/bill-loop.velle`

- No diagnostic.

### `condition-solver/examples/z3-parity/endless-follow-up.velle`

- advisory: [A5] every commit touching Task joins a single queue. Writes a Task whose 'previous' reference the derivation cannot key (rule FollowUp), so any two such commits conflict. State the policy: - correlate the read (relate Task to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule FollowUp (OQ40)

### `condition-solver/examples/z3-parity/number-functions.velle`

- error: [V39] no record can ever be a 'AbsOdd': no Account meets 'Account where abs(balance) < 0', so nothing written over 'AbsOdd' ever takes effect; change its condition so that some Account can meet it, or remove 'AbsOdd'
- error: [V39] no record can ever be a 'EndsOdd': no Account meets 'Account where (balance > 3) and (balance < 2)', so nothing written over 'EndsOdd' ever takes effect; change its condition so that some Account can meet it, or remove 'EndsOdd'
- error: [V39] no record can ever be a 'MaxOdd': no Account meets 'Account where max(balance, limit) < balance', so nothing written over 'MaxOdd' ever takes effect; change its condition so that some Account can meet it, or remove 'MaxOdd'
- error: [V39] no record can ever be a 'WeeksOdd': no Account meets 'Account where (weeks(closedOn - openedOn) > 2) and ((closedOn - openedOn) < 7 days)', so nothing written over 'WeeksOdd' ever takes effect; change its condition so that some Account can meet it, or remove 'WeeksOdd'

### `condition-solver/examples/z3-parity/or-cases.velle`

- error: [V39] no record can ever be a 'AbsOdd': no Order meets 'Order where abs(price) < 0', so nothing written over 'AbsOdd' ever takes effect; change its condition so that some Order can meet it, or remove 'AbsOdd'
- error: [V39] no record can ever be a 'Odd': no Order meets 'Order where (quantity > 5) and ((quantity < 2) or (quantity < 3))', so nothing written over 'Odd' ever takes effect; change its condition so that some Order can meet it, or remove 'Odd'
- error: [V39] no record can ever be a 'Whole': no Order meets 'Order where ((((quantity > 5) and (price >= 0)) and (discount <= price)) and (shipBy >= placedOn)) and (((((quantity * price) < 0) or ((status == "open") and (status == "closed"))) or ((quantity < 3) and (discount > 0))) or ((shipBy < (placedOn - 2 days)) or ((price + quantity) < 0)))', so nothing written over 'Whole' ever takes effect; change its condition so that some Order can meet it, or remove 'Whole'

### `condition-solver/examples/z3-parity/other-forms.velle`

- error: [V39] no record can ever be a 'HalfOdd': no Task meets 'Task where (count == 3) and ((count / 2) == 1)', so nothing written over 'HalfOdd' ever takes effect; change its condition so that some Task can meet it, or remove 'HalfOdd'
- error: [V39] no record can ever be a 'NoneEq': no Task meets 'Task where (note == none) and (note is some)', so nothing written over 'NoneEq' ever takes effect; change its condition so that some Task can meet it, or remove 'NoneEq'

### `condition-solver/examples/z3-parity/text-conditions.velle`

- error: [V39] no record can ever be a 'Holds': no Coupon meets 'Coupon where (code contains "AB") and (not (code contains "A"))', so nothing written over 'Holds' ever takes effect; change its condition so that some Coupon can meet it, or remove 'Holds'
- error: [V39] no record can ever be a 'Odd': no Coupon meets 'Coupon where (length(code) > 3) and (length(code) < 2)', so nothing written over 'Odd' ever takes effect; change its condition so that some Coupon can meet it, or remove 'Odd'
- error: [V39] no record can ever be a 'Prefix': no Coupon meets 'Coupon where (code starts with "AB") and (code starts with "XY")', so nothing written over 'Prefix' ever takes effect; change its condition so that some Coupon can meet it, or remove 'Prefix'

### `condition-solver/examples/z3-parity/text-forms.velle`

- error: [V39] no record can ever be a 'BlankAndAB': no Coupon meets 'Coupon where (code is empty) and (code == "AB")', so nothing written over 'BlankAndAB' ever takes effect; change its condition so that some Coupon can meet it, or remove 'BlankAndAB'
- error: [V39] no record can ever be a 'BlankAndContains': no Coupon meets 'Coupon where (code is empty) and (code contains "X")', so nothing written over 'BlankAndContains' ever takes effect; change its condition so that some Coupon can meet it, or remove 'BlankAndContains'
- error: [V39] no record can ever be a 'EndsOdd': no Coupon meets 'Coupon where (code ends with "Z") and (code == "ABC")', so nothing written over 'EndsOdd' ever takes effect; change its condition so that some Coupon can meet it, or remove 'EndsOdd'
- error: [V39] no record can ever be a 'JoinedOdd': no Coupon meets 'Coupon where "${prefix}-1" == "${prefix}-2"', so nothing written over 'JoinedOdd' ever takes effect; change its condition so that some Coupon can meet it, or remove 'JoinedOdd'
- error: [V39] no record can ever be a 'JoinedStarts': no Coupon meets 'Coupon where (label == "${prefix}-x") and (not (label contains "-"))', so nothing written over 'JoinedStarts' ever takes effect; change its condition so that some Coupon can meet it, or remove 'JoinedStarts'
- error: [V39] no record can ever be a 'LikeOdd': no Coupon meets 'Coupon where (code like "AB%") and (not (code like "AB%"))', so nothing written over 'LikeOdd' ever takes effect; change its condition so that some Coupon can meet it, or remove 'LikeOdd'
- error: [V39] no record can ever be a 'MatchesOdd': no Coupon meets 'Coupon where (code matches "[A-Z]+") and (not (code matches "[A-Z]+"))', so nothing written over 'MatchesOdd' ever takes effect; change its condition so that some Coupon can meet it, or remove 'MatchesOdd'
- error: [V39] no record can ever be a 'NumReadOdd': no Coupon meets 'Coupon where (number(code) > 3) and (number(code) < 2)', so nothing written over 'NumReadOdd' ever takes effect; change its condition so that some Coupon can meet it, or remove 'NumReadOdd'

### `condition-solver/examples/z3-parity/word-reader.velle`

- error: [V39] no record can ever be a 'TierOdd': no Member meets 'Member where (tier(tierText) == "gold") and (tier(tierText) == "silver")', so nothing written over 'TierOdd' ever takes effect; change its condition so that some Member can meet it, or remove 'TierOdd'
- error: [V39] no record can ever be a 'TierText': no Member meets 'Member where (tier(tierText) == "gold") and (tierText == "silver")', so nothing written over 'TierText' ever takes effect; change its condition so that some Member can meet it, or remove 'TierText'

### `condition-solver/mutants/bookings/bk-dropped-other-not-self.velle`

- error: [V41] rule 'Book' and the 'never' (StandingBooking where exists (StandingBooking as other where other.slot == this.slot)) cannot both take effect: every firing of 'Book' leaves a record in the state the constraint forbids, so 'Book' never fires without its request being turned away, and these steps from an empty system lead to such a firing: (1) a BookNow request with slot 2024-10-04T00:00 and bookedFor "text 1". Change the condition of 'Book' so that it does not fire then, or change the constraint

### `condition-solver/mutants/bookings/bk-equality-swapped.velle`

- No diagnostic.

### `condition-solver/mutants/bookings/bk-slot-compare-flipped.velle`

- advisory: [A5] every commit touching Booking joins a single queue. `StandingBooking` reads every Booking and correlates to no key (never #1), so any two such commits conflict. State the policy: - correlate the read (relate Booking to the shape that partitions it), or - declare `tolerates contention` on the never #1 (OQ40)
- advisory: [A5] every commit touching Cancellation joins a single queue. Consults Cancellation correlated through 'booking' (never #1), so any two such commits conflict. State the policy: - correlate the read (relate Cancellation to the shape that partitions it), or - declare `tolerates contention` on the never #1 (OQ40)

### `condition-solver/mutants/loyalty/loy-keycard-schedule-added.velle`

- No diagnostic.

### `condition-solver/mutants/loyalty/loy-qualified-boundary.velle`

- No diagnostic.

### `condition-solver/mutants/membership/mem-delete-close-rule.velle`

- advisory: [A5] every commit touching ReopenNotice joins a single queue. Creates ReopenNotice referencing an instance the derivation cannot key (rule NoticeReopen), so any two such commits conflict. State the policy: - correlate the read (relate ReopenNotice to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule NoticeReopen (OQ40)

### `condition-solver/mutants/membership/mem-flag-offbyone.velle`

- advisory: [A5] every commit touching AccountReview joins a single queue. Consults AccountReview correlated through 'member' (rule OpenAccountReview), so any two such commits conflict. State the policy: - correlate the read (relate AccountReview to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule OpenAccountReview (OQ40)
- advisory: [A5] every commit touching AuditEntry joins a single queue. Creates AuditEntry referencing an instance the derivation cannot key (rule OpenAccountReview), so any two such commits conflict. State the policy: - correlate the read (relate AuditEntry to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule OpenAccountReview (OQ40)
- advisory: [A5] every commit touching DelinquencyFlag joins a single queue. Consults DelinquencyFlag correlated through 'member' (never #4), so any two such commits conflict. State the policy: - correlate the read (relate DelinquencyFlag to the shape that partitions it), or - declare `tolerates contention` on the never #4 (OQ40)
- advisory: [A5] every commit touching DelinquencyFlag joins a single queue. Consults DelinquencyFlag correlated through 'member' (rule OpenAccountReview), so any two such commits conflict. State the policy: - correlate the read (relate DelinquencyFlag to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule OpenAccountReview (OQ40)
- advisory: [A5] every commit touching DelinquencyFlag joins a single queue. Consults OpenDelinquencyFlag through a path the derivation cannot key (rule OpenDelinquencyEpisode), so any two such commits conflict. State the policy: - correlate the read (relate DelinquencyFlag to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule OpenDelinquencyEpisode (OQ40)
- advisory: [A5] every commit touching DelinquencyResolution joins a single queue. Consults DelinquencyResolution through a path the derivation cannot key (never #4), so any two such commits conflict. State the policy: - correlate the read (relate DelinquencyResolution to the shape that partitions it), or - declare `tolerates contention` on the never #4 (OQ40)
- advisory: [A5] every commit touching DelinquencyResolution joins a single queue. Consults DelinquencyResolution through a path the derivation cannot key (rule OpenDelinquencyEpisode), so any two such commits conflict. State the policy: - correlate the read (relate DelinquencyResolution to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule OpenDelinquencyEpisode (OQ40)
- advisory: [A5] every commit touching Member joins a single queue. Reads Member.balance with no path back to any key (rule OpenDelinquencyEpisode), so any two such commits conflict. State the policy: - correlate the read (relate Member to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule OpenDelinquencyEpisode (OQ40)
- advisory: [A5] every commit touching Member joins a single queue. Reads Member.name with no path back to any key (rule OpenAccountReview), so any two such commits conflict. State the policy: - correlate the read (relate Member to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule OpenAccountReview (OQ40)
- advisory: [A5] every commit touching ReopenNotice joins a single queue. Creates ReopenNotice referencing an instance the derivation cannot key (rule NoticeReopen), so any two such commits conflict. State the policy: - correlate the read (relate ReopenNotice to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule NoticeReopen (OQ40)
- error: [V12] rule 'CloseDelinquencyEpisode' reads '(OpenDelinquencyFlag for ...)' as one record, but nothing in the spec says that one 'Member' has at most one 'OpenDelinquencyFlag'. If it has at most one, say so: 'never (Member where count(OpenDelinquencyFlag where member == this) > 1)'. If it can have several, pick one in the read: 'latest(OpenDelinquencyFlag for this by ...)', naming properties that tell apart two records created in one transaction

### `condition-solver/mutants/membership/mem-open-flag-created-twice.velle`

- advisory: [A5] every commit touching AccountReview joins a single queue. Consults AccountReview correlated through 'member' (rule OpenAccountReview), so any two such commits conflict. State the policy: - correlate the read (relate AccountReview to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule OpenAccountReview (OQ40)
- advisory: [A5] every commit touching AuditEntry joins a single queue. Creates AuditEntry referencing an instance the derivation cannot key (rule OpenAccountReview), so any two such commits conflict. State the policy: - correlate the read (relate AuditEntry to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule OpenAccountReview (OQ40)
- advisory: [A5] every commit touching DelinquencyFlag joins a single queue. Consults DelinquencyFlag correlated through 'member' (never #4), so any two such commits conflict. State the policy: - correlate the read (relate DelinquencyFlag to the shape that partitions it), or - declare `tolerates contention` on the never #4 (OQ40)
- advisory: [A5] every commit touching DelinquencyFlag joins a single queue. Consults DelinquencyFlag correlated through 'member' (rule OpenAccountReview), so any two such commits conflict. State the policy: - correlate the read (relate DelinquencyFlag to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule OpenAccountReview (OQ40)
- advisory: [A5] every commit touching DelinquencyFlag joins a single queue. Consults OpenDelinquencyFlag through a path the derivation cannot key (rule OpenDelinquencyEpisode), so any two such commits conflict. State the policy: - correlate the read (relate DelinquencyFlag to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule OpenDelinquencyEpisode (OQ40)
- advisory: [A5] every commit touching DelinquencyResolution joins a single queue. Consults DelinquencyResolution through a path the derivation cannot key (never #4), so any two such commits conflict. State the policy: - correlate the read (relate DelinquencyResolution to the shape that partitions it), or - declare `tolerates contention` on the never #4 (OQ40)
- advisory: [A5] every commit touching DelinquencyResolution joins a single queue. Consults DelinquencyResolution through a path the derivation cannot key (rule OpenDelinquencyEpisode), so any two such commits conflict. State the policy: - correlate the read (relate DelinquencyResolution to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule OpenDelinquencyEpisode (OQ40)
- advisory: [A5] every commit touching Member joins a single queue. Reads Member.balance with no path back to any key (rule OpenDelinquencyEpisode), so any two such commits conflict. State the policy: - correlate the read (relate Member to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule OpenDelinquencyEpisode (OQ40)
- advisory: [A5] every commit touching Member joins a single queue. Reads Member.name with no path back to any key (rule OpenAccountReview), so any two such commits conflict. State the policy: - correlate the read (relate Member to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule OpenAccountReview (OQ40)
- advisory: [A5] every commit touching ReopenNotice joins a single queue. Creates ReopenNotice referencing an instance the derivation cannot key (rule NoticeReopen), so any two such commits conflict. State the policy: - correlate the read (relate ReopenNotice to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule NoticeReopen (OQ40)
- notice: [V41] rule 'OpenDelinquencyEpisode' and the 'never' (Member where count(OpenDelinquencyFlag where member == this) > 1) may not both take effect. The compiler found records for which every firing of 'OpenDelinquencyEpisode' leaves a record in the state the constraint forbids, but no sequence of requests and ticks of up to 6 steps from an empty system that it tried leads to them, so the spec compiles. The records were a Member with balance -1. `velle validate --search-longer` tries longer sequences.

### `condition-solver/mutants/membership/mem-open-guard-dropped.velle`

- advisory: [A5] every commit touching DelinquencyFlag joins a single queue. Consults DelinquencyFlag correlated through 'member' (never #4), so any two such commits conflict. State the policy: - correlate the read (relate DelinquencyFlag to the shape that partitions it), or - declare `tolerates contention` on the never #4 (OQ40)
- advisory: [A5] every commit touching DelinquencyResolution joins a single queue. Consults DelinquencyResolution through a path the derivation cannot key (never #4), so any two such commits conflict. State the policy: - correlate the read (relate DelinquencyResolution to the shape that partitions it), or - declare `tolerates contention` on the never #4 (OQ40)
- advisory: [A5] every commit touching ReopenNotice joins a single queue. Creates ReopenNotice referencing an instance the derivation cannot key (rule NoticeReopen), so any two such commits conflict. State the policy: - correlate the read (relate ReopenNotice to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule NoticeReopen (OQ40)

### `condition-solver/mutants/membership/mem-open-trigger-narrowed.velle`

- advisory: [A5] every commit touching AccountReview joins a single queue. Consults AccountReview correlated through 'member' (rule OpenAccountReview), so any two such commits conflict. State the policy: - correlate the read (relate AccountReview to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule OpenAccountReview (OQ40)
- advisory: [A5] every commit touching AuditEntry joins a single queue. Creates AuditEntry referencing an instance the derivation cannot key (rule OpenAccountReview), so any two such commits conflict. State the policy: - correlate the read (relate AuditEntry to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule OpenAccountReview (OQ40)
- advisory: [A5] every commit touching DelinquencyFlag joins a single queue. Consults DelinquencyFlag correlated through 'member' (never #4), so any two such commits conflict. State the policy: - correlate the read (relate DelinquencyFlag to the shape that partitions it), or - declare `tolerates contention` on the never #4 (OQ40)
- advisory: [A5] every commit touching DelinquencyFlag joins a single queue. Consults DelinquencyFlag correlated through 'member' (rule OpenAccountReview), so any two such commits conflict. State the policy: - correlate the read (relate DelinquencyFlag to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule OpenAccountReview (OQ40)
- advisory: [A5] every commit touching DelinquencyFlag joins a single queue. Consults OpenDelinquencyFlag through a path the derivation cannot key (rule OpenDelinquencyEpisode), so any two such commits conflict. State the policy: - correlate the read (relate DelinquencyFlag to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule OpenDelinquencyEpisode (OQ40)
- advisory: [A5] every commit touching DelinquencyResolution joins a single queue. Consults DelinquencyResolution through a path the derivation cannot key (never #4), so any two such commits conflict. State the policy: - correlate the read (relate DelinquencyResolution to the shape that partitions it), or - declare `tolerates contention` on the never #4 (OQ40)
- advisory: [A5] every commit touching DelinquencyResolution joins a single queue. Consults DelinquencyResolution through a path the derivation cannot key (rule OpenDelinquencyEpisode), so any two such commits conflict. State the policy: - correlate the read (relate DelinquencyResolution to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule OpenDelinquencyEpisode (OQ40)
- advisory: [A5] every commit touching Member joins a single queue. Reads Member.balance with no path back to any key (rule OpenDelinquencyEpisode), so any two such commits conflict. State the policy: - correlate the read (relate Member to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule OpenDelinquencyEpisode (OQ40)
- advisory: [A5] every commit touching Member joins a single queue. Reads Member.name with no path back to any key (rule OpenAccountReview), so any two such commits conflict. State the policy: - correlate the read (relate Member to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule OpenAccountReview (OQ40)
- advisory: [A5] every commit touching ReopenNotice joins a single queue. Creates ReopenNotice referencing an instance the derivation cannot key (rule NoticeReopen), so any two such commits conflict. State the policy: - correlate the read (relate ReopenNotice to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule NoticeReopen (OQ40)

### `condition-solver/mutants/membership/mem-restore-boundary.velle`

- advisory: [A5] every commit touching AccountReview joins a single queue. Consults AccountReview correlated through 'member' (rule OpenAccountReview), so any two such commits conflict. State the policy: - correlate the read (relate AccountReview to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule OpenAccountReview (OQ40)
- advisory: [A5] every commit touching AuditEntry joins a single queue. Creates AuditEntry referencing an instance the derivation cannot key (rule OpenAccountReview), so any two such commits conflict. State the policy: - correlate the read (relate AuditEntry to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule OpenAccountReview (OQ40)
- advisory: [A5] every commit touching DelinquencyFlag joins a single queue. Consults DelinquencyFlag correlated through 'member' (never #4), so any two such commits conflict. State the policy: - correlate the read (relate DelinquencyFlag to the shape that partitions it), or - declare `tolerates contention` on the never #4 (OQ40)
- advisory: [A5] every commit touching DelinquencyFlag joins a single queue. Consults DelinquencyFlag correlated through 'member' (rule OpenAccountReview), so any two such commits conflict. State the policy: - correlate the read (relate DelinquencyFlag to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule OpenAccountReview (OQ40)
- advisory: [A5] every commit touching DelinquencyFlag joins a single queue. Consults OpenDelinquencyFlag through a path the derivation cannot key (rule OpenDelinquencyEpisode), so any two such commits conflict. State the policy: - correlate the read (relate DelinquencyFlag to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule OpenDelinquencyEpisode (OQ40)
- advisory: [A5] every commit touching DelinquencyResolution joins a single queue. Consults DelinquencyResolution through a path the derivation cannot key (never #4), so any two such commits conflict. State the policy: - correlate the read (relate DelinquencyResolution to the shape that partitions it), or - declare `tolerates contention` on the never #4 (OQ40)
- advisory: [A5] every commit touching DelinquencyResolution joins a single queue. Consults DelinquencyResolution through a path the derivation cannot key (rule OpenDelinquencyEpisode), so any two such commits conflict. State the policy: - correlate the read (relate DelinquencyResolution to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule OpenDelinquencyEpisode (OQ40)
- advisory: [A5] every commit touching Member joins a single queue. Reads Member.balance with no path back to any key (rule OpenDelinquencyEpisode), so any two such commits conflict. State the policy: - correlate the read (relate Member to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule OpenDelinquencyEpisode (OQ40)
- advisory: [A5] every commit touching Member joins a single queue. Reads Member.name with no path back to any key (rule OpenAccountReview), so any two such commits conflict. State the policy: - correlate the read (relate Member to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule OpenAccountReview (OQ40)
- advisory: [A5] every commit touching ReopenNotice joins a single queue. Creates ReopenNotice referencing an instance the derivation cannot key (rule NoticeReopen), so any two such commits conflict. State the policy: - correlate the read (relate ReopenNotice to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule NoticeReopen (OQ40)

### `condition-solver/mutants/membership/mem-selfreferral-widened.velle`

- advisory: [A5] every commit touching AccountReview joins a single queue. Consults AccountReview correlated through 'member' (rule OpenAccountReview), so any two such commits conflict. State the policy: - correlate the read (relate AccountReview to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule OpenAccountReview (OQ40)
- advisory: [A5] every commit touching AuditEntry joins a single queue. Creates AuditEntry referencing an instance the derivation cannot key (rule OpenAccountReview), so any two such commits conflict. State the policy: - correlate the read (relate AuditEntry to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule OpenAccountReview (OQ40)
- advisory: [A5] every commit touching DelinquencyFlag joins a single queue. Consults DelinquencyFlag correlated through 'member' (never #4), so any two such commits conflict. State the policy: - correlate the read (relate DelinquencyFlag to the shape that partitions it), or - declare `tolerates contention` on the never #4 (OQ40)
- advisory: [A5] every commit touching DelinquencyFlag joins a single queue. Consults DelinquencyFlag correlated through 'member' (rule OpenAccountReview), so any two such commits conflict. State the policy: - correlate the read (relate DelinquencyFlag to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule OpenAccountReview (OQ40)
- advisory: [A5] every commit touching DelinquencyFlag joins a single queue. Consults OpenDelinquencyFlag through a path the derivation cannot key (rule OpenDelinquencyEpisode), so any two such commits conflict. State the policy: - correlate the read (relate DelinquencyFlag to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule OpenDelinquencyEpisode (OQ40)
- advisory: [A5] every commit touching DelinquencyResolution joins a single queue. Consults DelinquencyResolution through a path the derivation cannot key (never #4), so any two such commits conflict. State the policy: - correlate the read (relate DelinquencyResolution to the shape that partitions it), or - declare `tolerates contention` on the never #4 (OQ40)
- advisory: [A5] every commit touching DelinquencyResolution joins a single queue. Consults DelinquencyResolution through a path the derivation cannot key (rule OpenDelinquencyEpisode), so any two such commits conflict. State the policy: - correlate the read (relate DelinquencyResolution to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule OpenDelinquencyEpisode (OQ40)
- advisory: [A5] every commit touching Member joins a single queue. Reads Member.balance with no path back to any key (rule OpenDelinquencyEpisode), so any two such commits conflict. State the policy: - correlate the read (relate Member to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule OpenDelinquencyEpisode (OQ40)
- advisory: [A5] every commit touching Member joins a single queue. Reads Member.name with no path back to any key (rule OpenAccountReview), so any two such commits conflict. State the policy: - correlate the read (relate Member to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule OpenAccountReview (OQ40)
- advisory: [A5] every commit touching ReopenNotice joins a single queue. Creates ReopenNotice referencing an instance the derivation cannot key (rule NoticeReopen), so any two such commits conflict. State the policy: - correlate the read (relate ReopenNotice to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule NoticeReopen (OQ40)

### `condition-solver/mutants/membership/mem-suspend-schedule-removed.velle`

- advisory: [A5] every commit touching AccountReview joins a single queue. Consults AccountReview correlated through 'member' (rule OpenAccountReview), so any two such commits conflict. State the policy: - correlate the read (relate AccountReview to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule OpenAccountReview (OQ40)
- advisory: [A5] every commit touching AuditEntry joins a single queue. Creates AuditEntry referencing an instance the derivation cannot key (rule OpenAccountReview), so any two such commits conflict. State the policy: - correlate the read (relate AuditEntry to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule OpenAccountReview (OQ40)
- advisory: [A5] every commit touching DelinquencyFlag joins a single queue. Consults DelinquencyFlag correlated through 'member' (never #4), so any two such commits conflict. State the policy: - correlate the read (relate DelinquencyFlag to the shape that partitions it), or - declare `tolerates contention` on the never #4 (OQ40)
- advisory: [A5] every commit touching DelinquencyFlag joins a single queue. Consults DelinquencyFlag correlated through 'member' (rule OpenAccountReview), so any two such commits conflict. State the policy: - correlate the read (relate DelinquencyFlag to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule OpenAccountReview (OQ40)
- advisory: [A5] every commit touching DelinquencyFlag joins a single queue. Consults OpenDelinquencyFlag through a path the derivation cannot key (rule OpenDelinquencyEpisode), so any two such commits conflict. State the policy: - correlate the read (relate DelinquencyFlag to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule OpenDelinquencyEpisode (OQ40)
- advisory: [A5] every commit touching DelinquencyResolution joins a single queue. Consults DelinquencyResolution through a path the derivation cannot key (never #4), so any two such commits conflict. State the policy: - correlate the read (relate DelinquencyResolution to the shape that partitions it), or - declare `tolerates contention` on the never #4 (OQ40)
- advisory: [A5] every commit touching DelinquencyResolution joins a single queue. Consults DelinquencyResolution through a path the derivation cannot key (rule OpenDelinquencyEpisode), so any two such commits conflict. State the policy: - correlate the read (relate DelinquencyResolution to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule OpenDelinquencyEpisode (OQ40)
- advisory: [A5] every commit touching Member joins a single queue. Reads Member.balance with no path back to any key (rule OpenDelinquencyEpisode), so any two such commits conflict. State the policy: - correlate the read (relate Member to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule OpenDelinquencyEpisode (OQ40)
- advisory: [A5] every commit touching Member joins a single queue. Reads Member.name with no path back to any key (rule OpenAccountReview), so any two such commits conflict. State the policy: - correlate the read (relate Member to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule OpenAccountReview (OQ40)
- advisory: [A5] every commit touching ReopenNotice joins a single queue. Creates ReopenNotice referencing an instance the derivation cannot key (rule NoticeReopen), so any two such commits conflict. State the policy: - correlate the read (relate ReopenNotice to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule NoticeReopen (OQ40)

### `condition-solver/mutants/moderation/mod-close-refusal-dropped.velle`

- No diagnostic.

### `condition-solver/mutants/moderation/mod-handover-write-dropped.velle`

- No diagnostic.

### `condition-solver/mutants/moderation/mod-sweep-all-listings.velle`

- error: [V27] rule 'SweepOrphanedDrafts' deletes a 'Listing' ('delete this'), but a member of 'PublishedListing' is undeletable, and these steps from an empty system lead to a firing that deletes a member: (1) a Seller request with name "a"; (2) a Listing request with title "text 1", isDraft false, and seller the Seller from step 1; (3) a CloseAccount request with seller the Seller from step 1. Condition the rule so it deletes only records outside 'PublishedListing', such as 'not (this is PublishedListing)', so a refused delete is kept as data (Reference §8, "Frozen fields")

### `condition-solver/mutants/pharmacy/ph-correction-dropped-write.velle`

- advisory: [A5] every commit touching AuthorisationRequest joins a single queue. Consults AuthorisationRequest through a path the derivation cannot key (rule AskPrescriber), so any two such commits conflict. State the policy: - correlate the read (relate AuthorisationRequest to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AskPrescriber (OQ40)
- advisory: [A5] every commit touching Claim joins a single queue. Consults Claim through a path the derivation cannot key (rule SubmitClaim), so any two such commits conflict. State the policy: - correlate the read (relate Claim to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule SubmitClaim (OQ40)
- advisory: [A5] every commit touching ConflictOverride joins a single queue. Reads ConflictOverride.actor with no path back to any key (requires #35), so any two such commits conflict. State the policy: - correlate the read (relate ConflictOverride to the shape that partitions it), or - declare `tolerates contention` on the requires #35 (OQ40)
- advisory: [A5] every commit touching ControlledLogEntry joins a single queue. Creates ControlledLogEntry referencing an instance the derivation cannot key (rule LogControlled), so any two such commits conflict. State the policy: - correlate the read (relate ControlledLogEntry to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule LogControlled (OQ40)
- advisory: [A5] every commit touching Counselling joins a single queue. Reads Counselling.actor with no path back to any key (requires #38), so any two such commits conflict. State the policy: - correlate the read (relate Counselling to the shape that partitions it), or - declare `tolerates contention` on the requires #38 (OQ40)
- advisory: [A5] every commit touching CountConfirmation joins a single queue. Creates CountConfirmation referencing an instance the derivation cannot key (rule ConfirmCount), so any two such commits conflict. State the policy: - correlate the read (relate CountConfirmation to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule ConfirmCount (OQ40)
- advisory: [A5] every commit touching CounterAlert joins a single queue. Consults CounterAlert through a path the derivation cannot key (rule AlertCounter), so any two such commits conflict. State the policy: - correlate the read (relate CounterAlert to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertCounter (OQ40)
- advisory: [A5] every commit touching Discontinuation joins a single queue. Consults Discontinuation through 'discontinuations' with no keyable owner (rule AlertInteraction), so any two such commits conflict. State the policy: - correlate the read (relate Discontinuation to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertInteraction (OQ40)
- advisory: [A5] every commit touching Discontinuation joins a single queue. Reads Discontinuation.prescriber with no path back to any key (requires #17), so any two such commits conflict. State the policy: - correlate the read (relate Discontinuation to the shape that partitions it), or - declare `tolerates contention` on the requires #17 (OQ40)
- advisory: [A5] every commit touching Drug joins a single queue. Reads Drug.ingredients with no path back to any key (rule AlertAllergy), so any two such commits conflict. State the policy: - correlate the read (relate Drug to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertAllergy (OQ40)
- advisory: [A5] every commit touching Drug joins a single queue. Reads Drug.ingredients with no path back to any key (rule AlertCounter), so any two such commits conflict. State the policy: - correlate the read (relate Drug to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertCounter (OQ40)
- advisory: [A5] every commit touching Drug joins a single queue. Reads Drug.name with no path back to any key (rule AskPrescriber), so any two such commits conflict. State the policy: - correlate the read (relate Drug to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AskPrescriber (OQ40)
- advisory: [A5] every commit touching Drug joins a single queue. Reads Drug.schedule with no path back to any key (rule LogControlled), so any two such commits conflict. State the policy: - correlate the read (relate Drug to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule LogControlled (OQ40)
- advisory: [A5] every commit touching EntryVoid joins a single queue. Consults EntryVoid through 'entryVoids' with no keyable owner (rule AlertInteraction), so any two such commits conflict. State the policy: - correlate the read (relate EntryVoid to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertInteraction (OQ40)
- advisory: [A5] every commit touching EntryVoid joins a single queue. Creates EntryVoid referencing an instance the derivation cannot key (rule ApplyVoid), so any two such commits conflict. State the policy: - correlate the read (relate EntryVoid to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule ApplyVoid (OQ40)
- advisory: [A5] every commit touching Fill joins a single queue. Consults Fill through 'fills' with no keyable owner (never #9), so any two such commits conflict. State the policy: - correlate the read (relate Fill to the shape that partitions it), or - declare `tolerates contention` on the never #9 (OQ40)
- advisory: [A5] every commit touching Fill joins a single queue. Consults Fill through 'fills' with no keyable owner (rule AlertInteraction), so any two such commits conflict. State the policy: - correlate the read (relate Fill to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertInteraction (OQ40)
- advisory: [A5] every commit touching Fill joins a single queue. Creates Fill referencing an instance the derivation cannot key (rule RecordFill), so any two such commits conflict. State the policy: - correlate the read (relate Fill to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule RecordFill (OQ40)
- advisory: [A5] every commit touching Fill joins a single queue. Reads Fill.lot with no path back to any key (rule LogControlled), so any two such commits conflict. State the policy: - correlate the read (relate Fill to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule LogControlled (OQ40)
- advisory: [A5] every commit touching Fill joins a single queue. Reads Fill.lot with no path back to any key (rule NoticeRecall), so any two such commits conflict. State the policy: - correlate the read (relate Fill to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule NoticeRecall (OQ40)
- advisory: [A5] every commit touching Fill joins a single queue. Reads Fill.prescription with no path back to any key (rule AlertCounter), so any two such commits conflict. State the policy: - correlate the read (relate Fill to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertCounter (OQ40)
- advisory: [A5] every commit touching Fill joins a single queue. Reads Fill.prescription with no path back to any key (rule SubmitClaim), so any two such commits conflict. State the policy: - correlate the read (relate Fill to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule SubmitClaim (OQ40)
- advisory: [A5] every commit touching Ingredient joins a single queue. Consults Ingredient through 'ingredients' with no keyable owner (rule AlertAllergy), so any two such commits conflict. State the policy: - correlate the read (relate Ingredient to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertAllergy (OQ40)
- advisory: [A5] every commit touching Ingredient joins a single queue. Consults Ingredient through 'ingredients' with no keyable owner (rule AlertCounter), so any two such commits conflict. State the policy: - correlate the read (relate Ingredient to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertCounter (OQ40)
- advisory: [A5] every commit touching Interaction joins a single queue. `Interaction` reads every Interaction and correlates to no key (rule AlertInteraction), so any two such commits conflict. State the policy: - correlate the read (relate Interaction to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertInteraction (OQ40)
- advisory: [A5] every commit touching Interaction joins a single queue. `Interaction` reads every Interaction and correlates to no key (rule RecordFill), so any two such commits conflict. State the policy: - correlate the read (relate Interaction to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule RecordFill (OQ40)
- advisory: [A5] every commit touching Interaction joins a single queue. `Interaction` reads every Interaction and correlates to no key (rule RefuseFill), so any two such commits conflict. State the policy: - correlate the read (relate Interaction to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule RefuseFill (OQ40)
- advisory: [A5] every commit touching LicenceRenewal joins a single queue. Consults LicenceRenewal through 'licenceRenewals' with no keyable owner (requires #37), so any two such commits conflict. State the policy: - correlate the read (relate LicenceRenewal to the shape that partitions it), or - declare `tolerates contention` on the requires #37 (OQ40)
- advisory: [A5] every commit touching MonitoringCheck joins a single queue. Reads MonitoringCheck.actor with no path back to any key (requires #36), so any two such commits conflict. State the policy: - correlate the read (relate MonitoringCheck to the shape that partitions it), or - declare `tolerates contention` on the requires #36 (OQ40)
- advisory: [A5] every commit touching Notice joins a single queue. Creates Notice referencing an instance the derivation cannot key (rule AskPrescriber), so any two such commits conflict. State the policy: - correlate the read (relate Notice to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AskPrescriber (OQ40)
- advisory: [A5] every commit touching Patient joins a single queue. Reads Patient.allergies with no path back to any key (rule AlertAllergy), so any two such commits conflict. State the policy: - correlate the read (relate Patient to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertAllergy (OQ40)
- advisory: [A5] every commit touching Patient joins a single queue. Reads Patient.allergies with no path back to any key (rule AlertCounter), so any two such commits conflict. State the policy: - correlate the read (relate Patient to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertCounter (OQ40)
- advisory: [A5] every commit touching Patient joins a single queue. Reads Patient.plan with no path back to any key (rule SubmitClaim), so any two such commits conflict. State the policy: - correlate the read (relate Patient to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule SubmitClaim (OQ40)
- advisory: [A5] every commit touching PharmacistAlert joins a single queue. Consults PharmacistAlert correlated through 'prescription' (rule AlertAllergy), so any two such commits conflict. State the policy: - correlate the read (relate PharmacistAlert to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertAllergy (OQ40)
- advisory: [A5] every commit touching PharmacistAlert joins a single queue. Consults PharmacistAlert correlated through 'prescription' (rule AlertInteraction), so any two such commits conflict. State the policy: - correlate the read (relate PharmacistAlert to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertInteraction (OQ40)
- advisory: [A5] every commit touching Pickup joins a single queue. Consults Pickup through a path the derivation cannot key (rule AlertCounter), so any two such commits conflict. State the policy: - correlate the read (relate Pickup to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertCounter (OQ40)
- advisory: [A5] every commit touching PrescriberOrder joins a single queue. Reads PrescriberOrder.patient with no path back to any key (rule AlertAllergy), so any two such commits conflict. State the policy: - correlate the read (relate PrescriberOrder to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertAllergy (OQ40)
- advisory: [A5] every commit touching PrescriberOrder joins a single queue. Reads PrescriberOrder.patient with no path back to any key (rule AlertCounter), so any two such commits conflict. State the policy: - correlate the read (relate PrescriberOrder to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertCounter (OQ40)
- advisory: [A5] every commit touching PrescriberOrder joins a single queue. Reads PrescriberOrder.patient with no path back to any key (rule AlertInteraction), so any two such commits conflict. State the policy: - correlate the read (relate PrescriberOrder to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertInteraction (OQ40)
- advisory: [A5] every commit touching PrescriberOrder joins a single queue. Reads PrescriberOrder.patient with no path back to any key (rule NoticeRecall), so any two such commits conflict. State the policy: - correlate the read (relate PrescriberOrder to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule NoticeRecall (OQ40)
- advisory: [A5] every commit touching PrescriberOrder joins a single queue. Reads PrescriberOrder.patient with no path back to any key (rule RecordFill), so any two such commits conflict. State the policy: - correlate the read (relate PrescriberOrder to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule RecordFill (OQ40)
- advisory: [A5] every commit touching PrescriberOrder joins a single queue. Reads PrescriberOrder.patient with no path back to any key (rule RefuseFill), so any two such commits conflict. State the policy: - correlate the read (relate PrescriberOrder to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule RefuseFill (OQ40)
- advisory: [A5] every commit touching PrescriberOrder joins a single queue. Reads PrescriberOrder.patient with no path back to any key (rule SubmitClaim), so any two such commits conflict. State the policy: - correlate the read (relate PrescriberOrder to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule SubmitClaim (OQ40)
- advisory: [A5] every commit touching PrescriberOrder joins a single queue. Reads PrescriberOrder.prescriber with no path back to any key (requires #17), so any two such commits conflict. State the policy: - correlate the read (relate PrescriberOrder to the shape that partitions it), or - declare `tolerates contention` on the requires #17 (OQ40)
- advisory: [A5] every commit touching PrescriberOrder joins a single queue. Reads PrescriberOrder.prescriber with no path back to any key (rule AskPrescriber), so any two such commits conflict. State the policy: - correlate the read (relate PrescriberOrder to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AskPrescriber (OQ40)
- advisory: [A5] every commit touching Prescription joins a single queue. Reads Prescription.drug with no path back to any key (rule AlertAllergy), so any two such commits conflict. State the policy: - correlate the read (relate Prescription to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertAllergy (OQ40)
- advisory: [A5] every commit touching Prescription joins a single queue. Reads Prescription.drug with no path back to any key (rule AlertCounter), so any two such commits conflict. State the policy: - correlate the read (relate Prescription to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertCounter (OQ40)
- advisory: [A5] every commit touching Prescription joins a single queue. Reads Prescription.order with no path back to any key (requires #17), so any two such commits conflict. State the policy: - correlate the read (relate Prescription to the shape that partitions it), or - declare `tolerates contention` on the requires #17 (OQ40)
- advisory: [A5] every commit touching Prescription joins a single queue. Reads Prescription.order with no path back to any key (rule AlertInteraction), so any two such commits conflict. State the policy: - correlate the read (relate Prescription to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertInteraction (OQ40)
- advisory: [A5] every commit touching Prescription joins a single queue. Reads Prescription.order with no path back to any key (rule AskPrescriber), so any two such commits conflict. State the policy: - correlate the read (relate Prescription to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AskPrescriber (OQ40)
- advisory: [A5] every commit touching Prescription joins a single queue. Reads Prescription.order with no path back to any key (rule NoticeRecall), so any two such commits conflict. State the policy: - correlate the read (relate Prescription to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule NoticeRecall (OQ40)
- advisory: [A5] every commit touching Prescription joins a single queue. Reads Prescription.order with no path back to any key (rule SubmitClaim), so any two such commits conflict. State the policy: - correlate the read (relate Prescription to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule SubmitClaim (OQ40)
- advisory: [A5] every commit touching Prescription joins a single queue. `Prescription` reads every Prescription and correlates to no key (rule RecordFill), so any two such commits conflict. State the policy: - correlate the read (relate Prescription to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule RecordFill (OQ40)
- advisory: [A5] every commit touching Prescription joins a single queue. `Prescription` reads every Prescription and correlates to no key (rule RefuseFill), so any two such commits conflict. State the policy: - correlate the read (relate Prescription to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule RefuseFill (OQ40)
- advisory: [A5] every commit touching Recall joins a single queue. Consults Recall through 'recalls' with no keyable owner (rule NoticeRecall), so any two such commits conflict. State the policy: - correlate the read (relate Recall to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule NoticeRecall (OQ40)
- advisory: [A5] every commit touching RecallNotice joins a single queue. Consults RecallNotice through a path the derivation cannot key (rule NoticeRecall), so any two such commits conflict. State the policy: - correlate the read (relate RecallNotice to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule NoticeRecall (OQ40)
- advisory: [A5] every commit touching RefillRefusal joins a single queue. Reads RefillRefusal.reason with no path back to any key (rule AskPrescriber), so any two such commits conflict. State the policy: - correlate the read (relate RefillRefusal to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AskPrescriber (OQ40)
- advisory: [A5] every commit touching ReturnToStock joins a single queue. Consults ReturnToStock through a path the derivation cannot key (never #9), so any two such commits conflict. State the policy: - correlate the read (relate ReturnToStock to the shape that partitions it), or - declare `tolerates contention` on the never #9 (OQ40)
- advisory: [A5] every commit touching ReturnToStock joins a single queue. Consults ReturnToStock through a path the derivation cannot key (rule AlertCounter), so any two such commits conflict. State the policy: - correlate the read (relate ReturnToStock to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertCounter (OQ40)
- advisory: [A5] every commit touching ReturnToStock joins a single queue. Consults ReturnToStock through a path the derivation cannot key (rule AlertInteraction), so any two such commits conflict. State the policy: - correlate the read (relate ReturnToStock to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertInteraction (OQ40)
- advisory: [A5] every commit touching ReturnToStock joins a single queue. Consults ReturnToStock through a path the derivation cannot key (rule LogControlled), so any two such commits conflict. State the policy: - correlate the read (relate ReturnToStock to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule LogControlled (OQ40)
- advisory: [A5] every commit touching Staff joins a single queue. Reads Staff.role with no path back to any key (requires #10), so any two such commits conflict. State the policy: - correlate the read (relate Staff to the shape that partitions it), or - declare `tolerates contention` on the requires #10 (OQ40)
- advisory: [A5] every commit touching Staff joins a single queue. Reads Staff.role with no path back to any key (requires #19), so any two such commits conflict. State the policy: - correlate the read (relate Staff to the shape that partitions it), or - declare `tolerates contention` on the requires #19 (OQ40)
- advisory: [A5] every commit touching Staff joins a single queue. Reads Staff.role with no path back to any key (requires #31), so any two such commits conflict. State the policy: - correlate the read (relate Staff to the shape that partitions it), or - declare `tolerates contention` on the requires #31 (OQ40)
- advisory: [A5] every commit touching Staff joins a single queue. Reads Staff.role with no path back to any key (requires #32), so any two such commits conflict. State the policy: - correlate the read (relate Staff to the shape that partitions it), or - declare `tolerates contention` on the requires #32 (OQ40)
- advisory: [A5] every commit touching Staff joins a single queue. Reads Staff.role with no path back to any key (requires #33), so any two such commits conflict. State the policy: - correlate the read (relate Staff to the shape that partitions it), or - declare `tolerates contention` on the requires #33 (OQ40)
- advisory: [A5] every commit touching Staff joins a single queue. Reads Staff.role with no path back to any key (requires #34), so any two such commits conflict. State the policy: - correlate the read (relate Staff to the shape that partitions it), or - declare `tolerates contention` on the requires #34 (OQ40)
- advisory: [A5] every commit touching Staff joins a single queue. Reads Staff.role with no path back to any key (requires #35), so any two such commits conflict. State the policy: - correlate the read (relate Staff to the shape that partitions it), or - declare `tolerates contention` on the requires #35 (OQ40)
- advisory: [A5] every commit touching Staff joins a single queue. Reads Staff.role with no path back to any key (requires #36), so any two such commits conflict. State the policy: - correlate the read (relate Staff to the shape that partitions it), or - declare `tolerates contention` on the requires #36 (OQ40)
- advisory: [A5] every commit touching Staff joins a single queue. Reads Staff.role with no path back to any key (requires #37), so any two such commits conflict. State the policy: - correlate the read (relate Staff to the shape that partitions it), or - declare `tolerates contention` on the requires #37 (OQ40)
- advisory: [A5] every commit touching Staff joins a single queue. Reads Staff.role with no path back to any key (requires #38), so any two such commits conflict. State the policy: - correlate the read (relate Staff to the shape that partitions it), or - declare `tolerates contention` on the requires #38 (OQ40)
- advisory: [A5] every commit touching Staff joins a single queue. Reads Staff.role with no path back to any key (requires #5), so any two such commits conflict. State the policy: - correlate the read (relate Staff to the shape that partitions it), or - declare `tolerates contention` on the requires #5 (OQ40)
- advisory: [A5] every commit touching StockAdjustment joins a single queue. Consults StockAdjustment through 'stockAdjustments' with no keyable owner (never #9), so any two such commits conflict. State the policy: - correlate the read (relate StockAdjustment to the shape that partitions it), or - declare `tolerates contention` on the never #9 (OQ40)
- advisory: [A5] every commit touching StockAdjustment joins a single queue. Consults StockAdjustment through 'stockAdjustments' with no keyable owner (rule LogControlled), so any two such commits conflict. State the policy: - correlate the read (relate StockAdjustment to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule LogControlled (OQ40)
- advisory: [A5] every commit touching StockAdjustment joins a single queue. Creates StockAdjustment referencing an instance the derivation cannot key (rule AdjustCount), so any two such commits conflict. State the policy: - correlate the read (relate StockAdjustment to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AdjustCount (OQ40)
- advisory: [A5] every commit touching StockLot joins a single queue. Reads StockLot.drug with no path back to any key (rule LogControlled), so any two such commits conflict. State the policy: - correlate the read (relate StockLot to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule LogControlled (OQ40)
- advisory: [A5] every commit touching StockLot joins a single queue. Reads StockLot.received with no path back to any key (never #9), so any two such commits conflict. State the policy: - correlate the read (relate StockLot to the shape that partitions it), or - declare `tolerates contention` on the never #9 (OQ40)
- advisory: [A5] every commit touching Verification joins a single queue. Consults Verification through 'verifications' with no keyable owner (never #9), so any two such commits conflict. State the policy: - correlate the read (relate Verification to the shape that partitions it), or - declare `tolerates contention` on the never #9 (OQ40)
- advisory: [A5] every commit touching Verification joins a single queue. Consults Verification through 'verifications' with no keyable owner (rule AlertCounter), so any two such commits conflict. State the policy: - correlate the read (relate Verification to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertCounter (OQ40)
- advisory: [A5] every commit touching Verification joins a single queue. Consults Verification through 'verifications' with no keyable owner (rule AlertInteraction), so any two such commits conflict. State the policy: - correlate the read (relate Verification to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertInteraction (OQ40)
- advisory: [A5] every commit touching Verification joins a single queue. Consults Verification through 'verifications' with no keyable owner (rule LogControlled), so any two such commits conflict. State the policy: - correlate the read (relate Verification to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule LogControlled (OQ40)
- advisory: [A5] every commit touching Verification joins a single queue. Consults Verification through 'verifications' with no keyable owner (rule SubmitClaim), so any two such commits conflict. State the policy: - correlate the read (relate Verification to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule SubmitClaim (OQ40)
- advisory: [A5] every commit touching Verification joins a single queue. Creates Verification referencing an instance the derivation cannot key (rule RecordVerification), so any two such commits conflict. State the policy: - correlate the read (relate Verification to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule RecordVerification (OQ40)

### `condition-solver/mutants/pharmacy/ph-fill-dispensable-received.velle`

- advisory: [A5] every commit touching AuthorisationRequest joins a single queue. Consults AuthorisationRequest through a path the derivation cannot key (rule AskPrescriber), so any two such commits conflict. State the policy: - correlate the read (relate AuthorisationRequest to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AskPrescriber (OQ40)
- advisory: [A5] every commit touching Claim joins a single queue. Consults Claim through a path the derivation cannot key (rule SubmitClaim), so any two such commits conflict. State the policy: - correlate the read (relate Claim to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule SubmitClaim (OQ40)
- advisory: [A5] every commit touching ConflictOverride joins a single queue. Reads ConflictOverride.actor with no path back to any key (requires #35), so any two such commits conflict. State the policy: - correlate the read (relate ConflictOverride to the shape that partitions it), or - declare `tolerates contention` on the requires #35 (OQ40)
- advisory: [A5] every commit touching ControlledLogEntry joins a single queue. Creates ControlledLogEntry referencing an instance the derivation cannot key (rule LogControlled), so any two such commits conflict. State the policy: - correlate the read (relate ControlledLogEntry to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule LogControlled (OQ40)
- advisory: [A5] every commit touching Counselling joins a single queue. Reads Counselling.actor with no path back to any key (requires #38), so any two such commits conflict. State the policy: - correlate the read (relate Counselling to the shape that partitions it), or - declare `tolerates contention` on the requires #38 (OQ40)
- advisory: [A5] every commit touching CountConfirmation joins a single queue. Creates CountConfirmation referencing an instance the derivation cannot key (rule ConfirmCount), so any two such commits conflict. State the policy: - correlate the read (relate CountConfirmation to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule ConfirmCount (OQ40)
- advisory: [A5] every commit touching CounterAlert joins a single queue. Consults CounterAlert through a path the derivation cannot key (rule AlertCounter), so any two such commits conflict. State the policy: - correlate the read (relate CounterAlert to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertCounter (OQ40)
- advisory: [A5] every commit touching Discontinuation joins a single queue. Consults Discontinuation through 'discontinuations' with no keyable owner (rule AlertInteraction), so any two such commits conflict. State the policy: - correlate the read (relate Discontinuation to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertInteraction (OQ40)
- advisory: [A5] every commit touching Discontinuation joins a single queue. Reads Discontinuation.prescriber with no path back to any key (requires #17), so any two such commits conflict. State the policy: - correlate the read (relate Discontinuation to the shape that partitions it), or - declare `tolerates contention` on the requires #17 (OQ40)
- advisory: [A5] every commit touching Drug joins a single queue. Reads Drug.ingredients with no path back to any key (rule AlertAllergy), so any two such commits conflict. State the policy: - correlate the read (relate Drug to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertAllergy (OQ40)
- advisory: [A5] every commit touching Drug joins a single queue. Reads Drug.ingredients with no path back to any key (rule AlertCounter), so any two such commits conflict. State the policy: - correlate the read (relate Drug to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertCounter (OQ40)
- advisory: [A5] every commit touching Drug joins a single queue. Reads Drug.name with no path back to any key (rule AskPrescriber), so any two such commits conflict. State the policy: - correlate the read (relate Drug to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AskPrescriber (OQ40)
- advisory: [A5] every commit touching Drug joins a single queue. Reads Drug.schedule with no path back to any key (rule LogControlled), so any two such commits conflict. State the policy: - correlate the read (relate Drug to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule LogControlled (OQ40)
- advisory: [A5] every commit touching EntryVoid joins a single queue. Consults EntryVoid through 'entryVoids' with no keyable owner (rule AlertInteraction), so any two such commits conflict. State the policy: - correlate the read (relate EntryVoid to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertInteraction (OQ40)
- advisory: [A5] every commit touching EntryVoid joins a single queue. Creates EntryVoid referencing an instance the derivation cannot key (rule ApplyVoid), so any two such commits conflict. State the policy: - correlate the read (relate EntryVoid to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule ApplyVoid (OQ40)
- advisory: [A5] every commit touching Fill joins a single queue. Consults Fill through 'fills' with no keyable owner (never #9), so any two such commits conflict. State the policy: - correlate the read (relate Fill to the shape that partitions it), or - declare `tolerates contention` on the never #9 (OQ40)
- advisory: [A5] every commit touching Fill joins a single queue. Consults Fill through 'fills' with no keyable owner (rule AlertInteraction), so any two such commits conflict. State the policy: - correlate the read (relate Fill to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertInteraction (OQ40)
- advisory: [A5] every commit touching Fill joins a single queue. Creates Fill referencing an instance the derivation cannot key (rule RecordFill), so any two such commits conflict. State the policy: - correlate the read (relate Fill to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule RecordFill (OQ40)
- advisory: [A5] every commit touching Fill joins a single queue. Reads Fill.lot with no path back to any key (rule LogControlled), so any two such commits conflict. State the policy: - correlate the read (relate Fill to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule LogControlled (OQ40)
- advisory: [A5] every commit touching Fill joins a single queue. Reads Fill.lot with no path back to any key (rule NoticeRecall), so any two such commits conflict. State the policy: - correlate the read (relate Fill to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule NoticeRecall (OQ40)
- advisory: [A5] every commit touching Fill joins a single queue. Reads Fill.prescription with no path back to any key (rule AlertCounter), so any two such commits conflict. State the policy: - correlate the read (relate Fill to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertCounter (OQ40)
- advisory: [A5] every commit touching Fill joins a single queue. Reads Fill.prescription with no path back to any key (rule SubmitClaim), so any two such commits conflict. State the policy: - correlate the read (relate Fill to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule SubmitClaim (OQ40)
- advisory: [A5] every commit touching Ingredient joins a single queue. Consults Ingredient through 'ingredients' with no keyable owner (rule AlertAllergy), so any two such commits conflict. State the policy: - correlate the read (relate Ingredient to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertAllergy (OQ40)
- advisory: [A5] every commit touching Ingredient joins a single queue. Consults Ingredient through 'ingredients' with no keyable owner (rule AlertCounter), so any two such commits conflict. State the policy: - correlate the read (relate Ingredient to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertCounter (OQ40)
- advisory: [A5] every commit touching Interaction joins a single queue. `Interaction` reads every Interaction and correlates to no key (rule AlertInteraction), so any two such commits conflict. State the policy: - correlate the read (relate Interaction to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertInteraction (OQ40)
- advisory: [A5] every commit touching Interaction joins a single queue. `Interaction` reads every Interaction and correlates to no key (rule RecordFill), so any two such commits conflict. State the policy: - correlate the read (relate Interaction to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule RecordFill (OQ40)
- advisory: [A5] every commit touching Interaction joins a single queue. `Interaction` reads every Interaction and correlates to no key (rule RefuseFill), so any two such commits conflict. State the policy: - correlate the read (relate Interaction to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule RefuseFill (OQ40)
- advisory: [A5] every commit touching LicenceRenewal joins a single queue. Consults LicenceRenewal through 'licenceRenewals' with no keyable owner (requires #37), so any two such commits conflict. State the policy: - correlate the read (relate LicenceRenewal to the shape that partitions it), or - declare `tolerates contention` on the requires #37 (OQ40)
- advisory: [A5] every commit touching MonitoringCheck joins a single queue. Reads MonitoringCheck.actor with no path back to any key (requires #36), so any two such commits conflict. State the policy: - correlate the read (relate MonitoringCheck to the shape that partitions it), or - declare `tolerates contention` on the requires #36 (OQ40)
- advisory: [A5] every commit touching Notice joins a single queue. Creates Notice referencing an instance the derivation cannot key (rule AskPrescriber), so any two such commits conflict. State the policy: - correlate the read (relate Notice to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AskPrescriber (OQ40)
- advisory: [A5] every commit touching Patient joins a single queue. Reads Patient.allergies with no path back to any key (rule AlertAllergy), so any two such commits conflict. State the policy: - correlate the read (relate Patient to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertAllergy (OQ40)
- advisory: [A5] every commit touching Patient joins a single queue. Reads Patient.allergies with no path back to any key (rule AlertCounter), so any two such commits conflict. State the policy: - correlate the read (relate Patient to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertCounter (OQ40)
- advisory: [A5] every commit touching Patient joins a single queue. Reads Patient.plan with no path back to any key (rule SubmitClaim), so any two such commits conflict. State the policy: - correlate the read (relate Patient to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule SubmitClaim (OQ40)
- advisory: [A5] every commit touching PharmacistAlert joins a single queue. Consults PharmacistAlert correlated through 'prescription' (rule AlertAllergy), so any two such commits conflict. State the policy: - correlate the read (relate PharmacistAlert to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertAllergy (OQ40)
- advisory: [A5] every commit touching PharmacistAlert joins a single queue. Consults PharmacistAlert correlated through 'prescription' (rule AlertInteraction), so any two such commits conflict. State the policy: - correlate the read (relate PharmacistAlert to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertInteraction (OQ40)
- advisory: [A5] every commit touching Pickup joins a single queue. Consults Pickup through a path the derivation cannot key (rule AlertCounter), so any two such commits conflict. State the policy: - correlate the read (relate Pickup to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertCounter (OQ40)
- advisory: [A5] every commit touching PrescriberOrder joins a single queue. Reads PrescriberOrder.patient with no path back to any key (rule AlertAllergy), so any two such commits conflict. State the policy: - correlate the read (relate PrescriberOrder to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertAllergy (OQ40)
- advisory: [A5] every commit touching PrescriberOrder joins a single queue. Reads PrescriberOrder.patient with no path back to any key (rule AlertCounter), so any two such commits conflict. State the policy: - correlate the read (relate PrescriberOrder to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertCounter (OQ40)
- advisory: [A5] every commit touching PrescriberOrder joins a single queue. Reads PrescriberOrder.patient with no path back to any key (rule AlertInteraction), so any two such commits conflict. State the policy: - correlate the read (relate PrescriberOrder to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertInteraction (OQ40)
- advisory: [A5] every commit touching PrescriberOrder joins a single queue. Reads PrescriberOrder.patient with no path back to any key (rule NoticeRecall), so any two such commits conflict. State the policy: - correlate the read (relate PrescriberOrder to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule NoticeRecall (OQ40)
- advisory: [A5] every commit touching PrescriberOrder joins a single queue. Reads PrescriberOrder.patient with no path back to any key (rule RecordFill), so any two such commits conflict. State the policy: - correlate the read (relate PrescriberOrder to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule RecordFill (OQ40)
- advisory: [A5] every commit touching PrescriberOrder joins a single queue. Reads PrescriberOrder.patient with no path back to any key (rule RefuseFill), so any two such commits conflict. State the policy: - correlate the read (relate PrescriberOrder to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule RefuseFill (OQ40)
- advisory: [A5] every commit touching PrescriberOrder joins a single queue. Reads PrescriberOrder.patient with no path back to any key (rule SubmitClaim), so any two such commits conflict. State the policy: - correlate the read (relate PrescriberOrder to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule SubmitClaim (OQ40)
- advisory: [A5] every commit touching PrescriberOrder joins a single queue. Reads PrescriberOrder.prescriber with no path back to any key (requires #17), so any two such commits conflict. State the policy: - correlate the read (relate PrescriberOrder to the shape that partitions it), or - declare `tolerates contention` on the requires #17 (OQ40)
- advisory: [A5] every commit touching PrescriberOrder joins a single queue. Reads PrescriberOrder.prescriber with no path back to any key (rule AskPrescriber), so any two such commits conflict. State the policy: - correlate the read (relate PrescriberOrder to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AskPrescriber (OQ40)
- advisory: [A5] every commit touching Prescription joins a single queue. Reads Prescription.drug with no path back to any key (rule AlertAllergy), so any two such commits conflict. State the policy: - correlate the read (relate Prescription to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertAllergy (OQ40)
- advisory: [A5] every commit touching Prescription joins a single queue. Reads Prescription.drug with no path back to any key (rule AlertCounter), so any two such commits conflict. State the policy: - correlate the read (relate Prescription to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertCounter (OQ40)
- advisory: [A5] every commit touching Prescription joins a single queue. Reads Prescription.order with no path back to any key (requires #17), so any two such commits conflict. State the policy: - correlate the read (relate Prescription to the shape that partitions it), or - declare `tolerates contention` on the requires #17 (OQ40)
- advisory: [A5] every commit touching Prescription joins a single queue. Reads Prescription.order with no path back to any key (rule AlertInteraction), so any two such commits conflict. State the policy: - correlate the read (relate Prescription to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertInteraction (OQ40)
- advisory: [A5] every commit touching Prescription joins a single queue. Reads Prescription.order with no path back to any key (rule AskPrescriber), so any two such commits conflict. State the policy: - correlate the read (relate Prescription to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AskPrescriber (OQ40)
- advisory: [A5] every commit touching Prescription joins a single queue. Reads Prescription.order with no path back to any key (rule NoticeRecall), so any two such commits conflict. State the policy: - correlate the read (relate Prescription to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule NoticeRecall (OQ40)
- advisory: [A5] every commit touching Prescription joins a single queue. Reads Prescription.order with no path back to any key (rule SubmitClaim), so any two such commits conflict. State the policy: - correlate the read (relate Prescription to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule SubmitClaim (OQ40)
- advisory: [A5] every commit touching Prescription joins a single queue. `Prescription` reads every Prescription and correlates to no key (rule RecordFill), so any two such commits conflict. State the policy: - correlate the read (relate Prescription to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule RecordFill (OQ40)
- advisory: [A5] every commit touching Prescription joins a single queue. `Prescription` reads every Prescription and correlates to no key (rule RefuseFill), so any two such commits conflict. State the policy: - correlate the read (relate Prescription to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule RefuseFill (OQ40)
- advisory: [A5] every commit touching Recall joins a single queue. Consults Recall through 'recalls' with no keyable owner (rule NoticeRecall), so any two such commits conflict. State the policy: - correlate the read (relate Recall to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule NoticeRecall (OQ40)
- advisory: [A5] every commit touching RecallNotice joins a single queue. Consults RecallNotice through a path the derivation cannot key (rule NoticeRecall), so any two such commits conflict. State the policy: - correlate the read (relate RecallNotice to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule NoticeRecall (OQ40)
- advisory: [A5] every commit touching RefillRefusal joins a single queue. Reads RefillRefusal.reason with no path back to any key (rule AskPrescriber), so any two such commits conflict. State the policy: - correlate the read (relate RefillRefusal to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AskPrescriber (OQ40)
- advisory: [A5] every commit touching ReturnToStock joins a single queue. Consults ReturnToStock through a path the derivation cannot key (never #9), so any two such commits conflict. State the policy: - correlate the read (relate ReturnToStock to the shape that partitions it), or - declare `tolerates contention` on the never #9 (OQ40)
- advisory: [A5] every commit touching ReturnToStock joins a single queue. Consults ReturnToStock through a path the derivation cannot key (rule AlertCounter), so any two such commits conflict. State the policy: - correlate the read (relate ReturnToStock to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertCounter (OQ40)
- advisory: [A5] every commit touching ReturnToStock joins a single queue. Consults ReturnToStock through a path the derivation cannot key (rule AlertInteraction), so any two such commits conflict. State the policy: - correlate the read (relate ReturnToStock to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertInteraction (OQ40)
- advisory: [A5] every commit touching ReturnToStock joins a single queue. Consults ReturnToStock through a path the derivation cannot key (rule LogControlled), so any two such commits conflict. State the policy: - correlate the read (relate ReturnToStock to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule LogControlled (OQ40)
- advisory: [A5] every commit touching Staff joins a single queue. Reads Staff.role with no path back to any key (requires #10), so any two such commits conflict. State the policy: - correlate the read (relate Staff to the shape that partitions it), or - declare `tolerates contention` on the requires #10 (OQ40)
- advisory: [A5] every commit touching Staff joins a single queue. Reads Staff.role with no path back to any key (requires #19), so any two such commits conflict. State the policy: - correlate the read (relate Staff to the shape that partitions it), or - declare `tolerates contention` on the requires #19 (OQ40)
- advisory: [A5] every commit touching Staff joins a single queue. Reads Staff.role with no path back to any key (requires #31), so any two such commits conflict. State the policy: - correlate the read (relate Staff to the shape that partitions it), or - declare `tolerates contention` on the requires #31 (OQ40)
- advisory: [A5] every commit touching Staff joins a single queue. Reads Staff.role with no path back to any key (requires #32), so any two such commits conflict. State the policy: - correlate the read (relate Staff to the shape that partitions it), or - declare `tolerates contention` on the requires #32 (OQ40)
- advisory: [A5] every commit touching Staff joins a single queue. Reads Staff.role with no path back to any key (requires #33), so any two such commits conflict. State the policy: - correlate the read (relate Staff to the shape that partitions it), or - declare `tolerates contention` on the requires #33 (OQ40)
- advisory: [A5] every commit touching Staff joins a single queue. Reads Staff.role with no path back to any key (requires #34), so any two such commits conflict. State the policy: - correlate the read (relate Staff to the shape that partitions it), or - declare `tolerates contention` on the requires #34 (OQ40)
- advisory: [A5] every commit touching Staff joins a single queue. Reads Staff.role with no path back to any key (requires #35), so any two such commits conflict. State the policy: - correlate the read (relate Staff to the shape that partitions it), or - declare `tolerates contention` on the requires #35 (OQ40)
- advisory: [A5] every commit touching Staff joins a single queue. Reads Staff.role with no path back to any key (requires #36), so any two such commits conflict. State the policy: - correlate the read (relate Staff to the shape that partitions it), or - declare `tolerates contention` on the requires #36 (OQ40)
- advisory: [A5] every commit touching Staff joins a single queue. Reads Staff.role with no path back to any key (requires #37), so any two such commits conflict. State the policy: - correlate the read (relate Staff to the shape that partitions it), or - declare `tolerates contention` on the requires #37 (OQ40)
- advisory: [A5] every commit touching Staff joins a single queue. Reads Staff.role with no path back to any key (requires #38), so any two such commits conflict. State the policy: - correlate the read (relate Staff to the shape that partitions it), or - declare `tolerates contention` on the requires #38 (OQ40)
- advisory: [A5] every commit touching Staff joins a single queue. Reads Staff.role with no path back to any key (requires #5), so any two such commits conflict. State the policy: - correlate the read (relate Staff to the shape that partitions it), or - declare `tolerates contention` on the requires #5 (OQ40)
- advisory: [A5] every commit touching StockAdjustment joins a single queue. Consults StockAdjustment through 'stockAdjustments' with no keyable owner (never #9), so any two such commits conflict. State the policy: - correlate the read (relate StockAdjustment to the shape that partitions it), or - declare `tolerates contention` on the never #9 (OQ40)
- advisory: [A5] every commit touching StockAdjustment joins a single queue. Consults StockAdjustment through 'stockAdjustments' with no keyable owner (rule LogControlled), so any two such commits conflict. State the policy: - correlate the read (relate StockAdjustment to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule LogControlled (OQ40)
- advisory: [A5] every commit touching StockAdjustment joins a single queue. Creates StockAdjustment referencing an instance the derivation cannot key (rule AdjustCount), so any two such commits conflict. State the policy: - correlate the read (relate StockAdjustment to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AdjustCount (OQ40)
- advisory: [A5] every commit touching StockLot joins a single queue. Reads StockLot.drug with no path back to any key (rule LogControlled), so any two such commits conflict. State the policy: - correlate the read (relate StockLot to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule LogControlled (OQ40)
- advisory: [A5] every commit touching StockLot joins a single queue. Reads StockLot.received with no path back to any key (never #9), so any two such commits conflict. State the policy: - correlate the read (relate StockLot to the shape that partitions it), or - declare `tolerates contention` on the never #9 (OQ40)
- advisory: [A5] every commit touching Verification joins a single queue. Consults Verification through 'verifications' with no keyable owner (never #9), so any two such commits conflict. State the policy: - correlate the read (relate Verification to the shape that partitions it), or - declare `tolerates contention` on the never #9 (OQ40)
- advisory: [A5] every commit touching Verification joins a single queue. Consults Verification through 'verifications' with no keyable owner (rule AlertCounter), so any two such commits conflict. State the policy: - correlate the read (relate Verification to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertCounter (OQ40)
- advisory: [A5] every commit touching Verification joins a single queue. Consults Verification through 'verifications' with no keyable owner (rule AlertInteraction), so any two such commits conflict. State the policy: - correlate the read (relate Verification to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertInteraction (OQ40)
- advisory: [A5] every commit touching Verification joins a single queue. Consults Verification through 'verifications' with no keyable owner (rule LogControlled), so any two such commits conflict. State the policy: - correlate the read (relate Verification to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule LogControlled (OQ40)
- advisory: [A5] every commit touching Verification joins a single queue. Consults Verification through 'verifications' with no keyable owner (rule SubmitClaim), so any two such commits conflict. State the policy: - correlate the read (relate Verification to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule SubmitClaim (OQ40)
- advisory: [A5] every commit touching Verification joins a single queue. Creates Verification referencing an instance the derivation cannot key (rule RecordVerification), so any two such commits conflict. State the policy: - correlate the read (relate Verification to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule RecordVerification (OQ40)

### `condition-solver/mutants/pharmacy/ph-reorder-refusal-offbyone.velle`

- advisory: [A5] every commit touching AuthorisationRequest joins a single queue. Consults AuthorisationRequest through a path the derivation cannot key (rule AskPrescriber), so any two such commits conflict. State the policy: - correlate the read (relate AuthorisationRequest to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AskPrescriber (OQ40)
- advisory: [A5] every commit touching Claim joins a single queue. Consults Claim through a path the derivation cannot key (rule SubmitClaim), so any two such commits conflict. State the policy: - correlate the read (relate Claim to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule SubmitClaim (OQ40)
- advisory: [A5] every commit touching ConflictOverride joins a single queue. Reads ConflictOverride.actor with no path back to any key (requires #35), so any two such commits conflict. State the policy: - correlate the read (relate ConflictOverride to the shape that partitions it), or - declare `tolerates contention` on the requires #35 (OQ40)
- advisory: [A5] every commit touching ControlledLogEntry joins a single queue. Creates ControlledLogEntry referencing an instance the derivation cannot key (rule LogControlled), so any two such commits conflict. State the policy: - correlate the read (relate ControlledLogEntry to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule LogControlled (OQ40)
- advisory: [A5] every commit touching Counselling joins a single queue. Reads Counselling.actor with no path back to any key (requires #38), so any two such commits conflict. State the policy: - correlate the read (relate Counselling to the shape that partitions it), or - declare `tolerates contention` on the requires #38 (OQ40)
- advisory: [A5] every commit touching CountConfirmation joins a single queue. Creates CountConfirmation referencing an instance the derivation cannot key (rule ConfirmCount), so any two such commits conflict. State the policy: - correlate the read (relate CountConfirmation to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule ConfirmCount (OQ40)
- advisory: [A5] every commit touching CounterAlert joins a single queue. Consults CounterAlert through a path the derivation cannot key (rule AlertCounter), so any two such commits conflict. State the policy: - correlate the read (relate CounterAlert to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertCounter (OQ40)
- advisory: [A5] every commit touching Discontinuation joins a single queue. Consults Discontinuation through 'discontinuations' with no keyable owner (rule AlertInteraction), so any two such commits conflict. State the policy: - correlate the read (relate Discontinuation to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertInteraction (OQ40)
- advisory: [A5] every commit touching Discontinuation joins a single queue. Reads Discontinuation.prescriber with no path back to any key (requires #17), so any two such commits conflict. State the policy: - correlate the read (relate Discontinuation to the shape that partitions it), or - declare `tolerates contention` on the requires #17 (OQ40)
- advisory: [A5] every commit touching Drug joins a single queue. Reads Drug.ingredients with no path back to any key (rule AlertAllergy), so any two such commits conflict. State the policy: - correlate the read (relate Drug to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertAllergy (OQ40)
- advisory: [A5] every commit touching Drug joins a single queue. Reads Drug.ingredients with no path back to any key (rule AlertCounter), so any two such commits conflict. State the policy: - correlate the read (relate Drug to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertCounter (OQ40)
- advisory: [A5] every commit touching Drug joins a single queue. Reads Drug.name with no path back to any key (rule AskPrescriber), so any two such commits conflict. State the policy: - correlate the read (relate Drug to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AskPrescriber (OQ40)
- advisory: [A5] every commit touching Drug joins a single queue. Reads Drug.schedule with no path back to any key (rule LogControlled), so any two such commits conflict. State the policy: - correlate the read (relate Drug to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule LogControlled (OQ40)
- advisory: [A5] every commit touching EntryVoid joins a single queue. Consults EntryVoid through 'entryVoids' with no keyable owner (rule AlertInteraction), so any two such commits conflict. State the policy: - correlate the read (relate EntryVoid to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertInteraction (OQ40)
- advisory: [A5] every commit touching EntryVoid joins a single queue. Creates EntryVoid referencing an instance the derivation cannot key (rule ApplyVoid), so any two such commits conflict. State the policy: - correlate the read (relate EntryVoid to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule ApplyVoid (OQ40)
- advisory: [A5] every commit touching Fill joins a single queue. Consults Fill through 'fills' with no keyable owner (never #9), so any two such commits conflict. State the policy: - correlate the read (relate Fill to the shape that partitions it), or - declare `tolerates contention` on the never #9 (OQ40)
- advisory: [A5] every commit touching Fill joins a single queue. Consults Fill through 'fills' with no keyable owner (rule AlertInteraction), so any two such commits conflict. State the policy: - correlate the read (relate Fill to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertInteraction (OQ40)
- advisory: [A5] every commit touching Fill joins a single queue. Creates Fill referencing an instance the derivation cannot key (rule RecordFill), so any two such commits conflict. State the policy: - correlate the read (relate Fill to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule RecordFill (OQ40)
- advisory: [A5] every commit touching Fill joins a single queue. Reads Fill.lot with no path back to any key (rule LogControlled), so any two such commits conflict. State the policy: - correlate the read (relate Fill to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule LogControlled (OQ40)
- advisory: [A5] every commit touching Fill joins a single queue. Reads Fill.lot with no path back to any key (rule NoticeRecall), so any two such commits conflict. State the policy: - correlate the read (relate Fill to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule NoticeRecall (OQ40)
- advisory: [A5] every commit touching Fill joins a single queue. Reads Fill.prescription with no path back to any key (rule AlertCounter), so any two such commits conflict. State the policy: - correlate the read (relate Fill to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertCounter (OQ40)
- advisory: [A5] every commit touching Fill joins a single queue. Reads Fill.prescription with no path back to any key (rule SubmitClaim), so any two such commits conflict. State the policy: - correlate the read (relate Fill to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule SubmitClaim (OQ40)
- advisory: [A5] every commit touching Ingredient joins a single queue. Consults Ingredient through 'ingredients' with no keyable owner (rule AlertAllergy), so any two such commits conflict. State the policy: - correlate the read (relate Ingredient to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertAllergy (OQ40)
- advisory: [A5] every commit touching Ingredient joins a single queue. Consults Ingredient through 'ingredients' with no keyable owner (rule AlertCounter), so any two such commits conflict. State the policy: - correlate the read (relate Ingredient to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertCounter (OQ40)
- advisory: [A5] every commit touching Interaction joins a single queue. `Interaction` reads every Interaction and correlates to no key (rule AlertInteraction), so any two such commits conflict. State the policy: - correlate the read (relate Interaction to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertInteraction (OQ40)
- advisory: [A5] every commit touching Interaction joins a single queue. `Interaction` reads every Interaction and correlates to no key (rule RecordFill), so any two such commits conflict. State the policy: - correlate the read (relate Interaction to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule RecordFill (OQ40)
- advisory: [A5] every commit touching Interaction joins a single queue. `Interaction` reads every Interaction and correlates to no key (rule RefuseFill), so any two such commits conflict. State the policy: - correlate the read (relate Interaction to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule RefuseFill (OQ40)
- advisory: [A5] every commit touching LicenceRenewal joins a single queue. Consults LicenceRenewal through 'licenceRenewals' with no keyable owner (requires #37), so any two such commits conflict. State the policy: - correlate the read (relate LicenceRenewal to the shape that partitions it), or - declare `tolerates contention` on the requires #37 (OQ40)
- advisory: [A5] every commit touching MonitoringCheck joins a single queue. Reads MonitoringCheck.actor with no path back to any key (requires #36), so any two such commits conflict. State the policy: - correlate the read (relate MonitoringCheck to the shape that partitions it), or - declare `tolerates contention` on the requires #36 (OQ40)
- advisory: [A5] every commit touching Notice joins a single queue. Creates Notice referencing an instance the derivation cannot key (rule AskPrescriber), so any two such commits conflict. State the policy: - correlate the read (relate Notice to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AskPrescriber (OQ40)
- advisory: [A5] every commit touching Patient joins a single queue. Reads Patient.allergies with no path back to any key (rule AlertAllergy), so any two such commits conflict. State the policy: - correlate the read (relate Patient to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertAllergy (OQ40)
- advisory: [A5] every commit touching Patient joins a single queue. Reads Patient.allergies with no path back to any key (rule AlertCounter), so any two such commits conflict. State the policy: - correlate the read (relate Patient to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertCounter (OQ40)
- advisory: [A5] every commit touching Patient joins a single queue. Reads Patient.plan with no path back to any key (rule SubmitClaim), so any two such commits conflict. State the policy: - correlate the read (relate Patient to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule SubmitClaim (OQ40)
- advisory: [A5] every commit touching PharmacistAlert joins a single queue. Consults PharmacistAlert correlated through 'prescription' (rule AlertAllergy), so any two such commits conflict. State the policy: - correlate the read (relate PharmacistAlert to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertAllergy (OQ40)
- advisory: [A5] every commit touching PharmacistAlert joins a single queue. Consults PharmacistAlert correlated through 'prescription' (rule AlertInteraction), so any two such commits conflict. State the policy: - correlate the read (relate PharmacistAlert to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertInteraction (OQ40)
- advisory: [A5] every commit touching Pickup joins a single queue. Consults Pickup through a path the derivation cannot key (rule AlertCounter), so any two such commits conflict. State the policy: - correlate the read (relate Pickup to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertCounter (OQ40)
- advisory: [A5] every commit touching PrescriberOrder joins a single queue. Reads PrescriberOrder.patient with no path back to any key (rule AlertAllergy), so any two such commits conflict. State the policy: - correlate the read (relate PrescriberOrder to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertAllergy (OQ40)
- advisory: [A5] every commit touching PrescriberOrder joins a single queue. Reads PrescriberOrder.patient with no path back to any key (rule AlertCounter), so any two such commits conflict. State the policy: - correlate the read (relate PrescriberOrder to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertCounter (OQ40)
- advisory: [A5] every commit touching PrescriberOrder joins a single queue. Reads PrescriberOrder.patient with no path back to any key (rule AlertInteraction), so any two such commits conflict. State the policy: - correlate the read (relate PrescriberOrder to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertInteraction (OQ40)
- advisory: [A5] every commit touching PrescriberOrder joins a single queue. Reads PrescriberOrder.patient with no path back to any key (rule NoticeRecall), so any two such commits conflict. State the policy: - correlate the read (relate PrescriberOrder to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule NoticeRecall (OQ40)
- advisory: [A5] every commit touching PrescriberOrder joins a single queue. Reads PrescriberOrder.patient with no path back to any key (rule RecordFill), so any two such commits conflict. State the policy: - correlate the read (relate PrescriberOrder to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule RecordFill (OQ40)
- advisory: [A5] every commit touching PrescriberOrder joins a single queue. Reads PrescriberOrder.patient with no path back to any key (rule RefuseFill), so any two such commits conflict. State the policy: - correlate the read (relate PrescriberOrder to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule RefuseFill (OQ40)
- advisory: [A5] every commit touching PrescriberOrder joins a single queue. Reads PrescriberOrder.patient with no path back to any key (rule SubmitClaim), so any two such commits conflict. State the policy: - correlate the read (relate PrescriberOrder to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule SubmitClaim (OQ40)
- advisory: [A5] every commit touching PrescriberOrder joins a single queue. Reads PrescriberOrder.prescriber with no path back to any key (requires #17), so any two such commits conflict. State the policy: - correlate the read (relate PrescriberOrder to the shape that partitions it), or - declare `tolerates contention` on the requires #17 (OQ40)
- advisory: [A5] every commit touching PrescriberOrder joins a single queue. Reads PrescriberOrder.prescriber with no path back to any key (rule AskPrescriber), so any two such commits conflict. State the policy: - correlate the read (relate PrescriberOrder to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AskPrescriber (OQ40)
- advisory: [A5] every commit touching Prescription joins a single queue. Reads Prescription.drug with no path back to any key (rule AlertAllergy), so any two such commits conflict. State the policy: - correlate the read (relate Prescription to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertAllergy (OQ40)
- advisory: [A5] every commit touching Prescription joins a single queue. Reads Prescription.drug with no path back to any key (rule AlertCounter), so any two such commits conflict. State the policy: - correlate the read (relate Prescription to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertCounter (OQ40)
- advisory: [A5] every commit touching Prescription joins a single queue. Reads Prescription.order with no path back to any key (requires #17), so any two such commits conflict. State the policy: - correlate the read (relate Prescription to the shape that partitions it), or - declare `tolerates contention` on the requires #17 (OQ40)
- advisory: [A5] every commit touching Prescription joins a single queue. Reads Prescription.order with no path back to any key (rule AlertInteraction), so any two such commits conflict. State the policy: - correlate the read (relate Prescription to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertInteraction (OQ40)
- advisory: [A5] every commit touching Prescription joins a single queue. Reads Prescription.order with no path back to any key (rule AskPrescriber), so any two such commits conflict. State the policy: - correlate the read (relate Prescription to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AskPrescriber (OQ40)
- advisory: [A5] every commit touching Prescription joins a single queue. Reads Prescription.order with no path back to any key (rule NoticeRecall), so any two such commits conflict. State the policy: - correlate the read (relate Prescription to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule NoticeRecall (OQ40)
- advisory: [A5] every commit touching Prescription joins a single queue. Reads Prescription.order with no path back to any key (rule SubmitClaim), so any two such commits conflict. State the policy: - correlate the read (relate Prescription to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule SubmitClaim (OQ40)
- advisory: [A5] every commit touching Prescription joins a single queue. `Prescription` reads every Prescription and correlates to no key (rule RecordFill), so any two such commits conflict. State the policy: - correlate the read (relate Prescription to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule RecordFill (OQ40)
- advisory: [A5] every commit touching Prescription joins a single queue. `Prescription` reads every Prescription and correlates to no key (rule RefuseFill), so any two such commits conflict. State the policy: - correlate the read (relate Prescription to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule RefuseFill (OQ40)
- advisory: [A5] every commit touching Recall joins a single queue. Consults Recall through 'recalls' with no keyable owner (rule NoticeRecall), so any two such commits conflict. State the policy: - correlate the read (relate Recall to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule NoticeRecall (OQ40)
- advisory: [A5] every commit touching RecallNotice joins a single queue. Consults RecallNotice through a path the derivation cannot key (rule NoticeRecall), so any two such commits conflict. State the policy: - correlate the read (relate RecallNotice to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule NoticeRecall (OQ40)
- advisory: [A5] every commit touching RefillRefusal joins a single queue. Reads RefillRefusal.reason with no path back to any key (rule AskPrescriber), so any two such commits conflict. State the policy: - correlate the read (relate RefillRefusal to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AskPrescriber (OQ40)
- advisory: [A5] every commit touching ReturnToStock joins a single queue. Consults ReturnToStock through a path the derivation cannot key (never #9), so any two such commits conflict. State the policy: - correlate the read (relate ReturnToStock to the shape that partitions it), or - declare `tolerates contention` on the never #9 (OQ40)
- advisory: [A5] every commit touching ReturnToStock joins a single queue. Consults ReturnToStock through a path the derivation cannot key (rule AlertCounter), so any two such commits conflict. State the policy: - correlate the read (relate ReturnToStock to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertCounter (OQ40)
- advisory: [A5] every commit touching ReturnToStock joins a single queue. Consults ReturnToStock through a path the derivation cannot key (rule AlertInteraction), so any two such commits conflict. State the policy: - correlate the read (relate ReturnToStock to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertInteraction (OQ40)
- advisory: [A5] every commit touching ReturnToStock joins a single queue. Consults ReturnToStock through a path the derivation cannot key (rule LogControlled), so any two such commits conflict. State the policy: - correlate the read (relate ReturnToStock to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule LogControlled (OQ40)
- advisory: [A5] every commit touching Staff joins a single queue. Reads Staff.role with no path back to any key (requires #10), so any two such commits conflict. State the policy: - correlate the read (relate Staff to the shape that partitions it), or - declare `tolerates contention` on the requires #10 (OQ40)
- advisory: [A5] every commit touching Staff joins a single queue. Reads Staff.role with no path back to any key (requires #19), so any two such commits conflict. State the policy: - correlate the read (relate Staff to the shape that partitions it), or - declare `tolerates contention` on the requires #19 (OQ40)
- advisory: [A5] every commit touching Staff joins a single queue. Reads Staff.role with no path back to any key (requires #31), so any two such commits conflict. State the policy: - correlate the read (relate Staff to the shape that partitions it), or - declare `tolerates contention` on the requires #31 (OQ40)
- advisory: [A5] every commit touching Staff joins a single queue. Reads Staff.role with no path back to any key (requires #32), so any two such commits conflict. State the policy: - correlate the read (relate Staff to the shape that partitions it), or - declare `tolerates contention` on the requires #32 (OQ40)
- advisory: [A5] every commit touching Staff joins a single queue. Reads Staff.role with no path back to any key (requires #33), so any two such commits conflict. State the policy: - correlate the read (relate Staff to the shape that partitions it), or - declare `tolerates contention` on the requires #33 (OQ40)
- advisory: [A5] every commit touching Staff joins a single queue. Reads Staff.role with no path back to any key (requires #34), so any two such commits conflict. State the policy: - correlate the read (relate Staff to the shape that partitions it), or - declare `tolerates contention` on the requires #34 (OQ40)
- advisory: [A5] every commit touching Staff joins a single queue. Reads Staff.role with no path back to any key (requires #35), so any two such commits conflict. State the policy: - correlate the read (relate Staff to the shape that partitions it), or - declare `tolerates contention` on the requires #35 (OQ40)
- advisory: [A5] every commit touching Staff joins a single queue. Reads Staff.role with no path back to any key (requires #36), so any two such commits conflict. State the policy: - correlate the read (relate Staff to the shape that partitions it), or - declare `tolerates contention` on the requires #36 (OQ40)
- advisory: [A5] every commit touching Staff joins a single queue. Reads Staff.role with no path back to any key (requires #37), so any two such commits conflict. State the policy: - correlate the read (relate Staff to the shape that partitions it), or - declare `tolerates contention` on the requires #37 (OQ40)
- advisory: [A5] every commit touching Staff joins a single queue. Reads Staff.role with no path back to any key (requires #38), so any two such commits conflict. State the policy: - correlate the read (relate Staff to the shape that partitions it), or - declare `tolerates contention` on the requires #38 (OQ40)
- advisory: [A5] every commit touching Staff joins a single queue. Reads Staff.role with no path back to any key (requires #5), so any two such commits conflict. State the policy: - correlate the read (relate Staff to the shape that partitions it), or - declare `tolerates contention` on the requires #5 (OQ40)
- advisory: [A5] every commit touching StockAdjustment joins a single queue. Consults StockAdjustment through 'stockAdjustments' with no keyable owner (never #9), so any two such commits conflict. State the policy: - correlate the read (relate StockAdjustment to the shape that partitions it), or - declare `tolerates contention` on the never #9 (OQ40)
- advisory: [A5] every commit touching StockAdjustment joins a single queue. Consults StockAdjustment through 'stockAdjustments' with no keyable owner (rule LogControlled), so any two such commits conflict. State the policy: - correlate the read (relate StockAdjustment to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule LogControlled (OQ40)
- advisory: [A5] every commit touching StockAdjustment joins a single queue. Creates StockAdjustment referencing an instance the derivation cannot key (rule AdjustCount), so any two such commits conflict. State the policy: - correlate the read (relate StockAdjustment to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AdjustCount (OQ40)
- advisory: [A5] every commit touching StockLot joins a single queue. Reads StockLot.drug with no path back to any key (rule LogControlled), so any two such commits conflict. State the policy: - correlate the read (relate StockLot to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule LogControlled (OQ40)
- advisory: [A5] every commit touching StockLot joins a single queue. Reads StockLot.received with no path back to any key (never #9), so any two such commits conflict. State the policy: - correlate the read (relate StockLot to the shape that partitions it), or - declare `tolerates contention` on the never #9 (OQ40)
- advisory: [A5] every commit touching Verification joins a single queue. Consults Verification through 'verifications' with no keyable owner (never #9), so any two such commits conflict. State the policy: - correlate the read (relate Verification to the shape that partitions it), or - declare `tolerates contention` on the never #9 (OQ40)
- advisory: [A5] every commit touching Verification joins a single queue. Consults Verification through 'verifications' with no keyable owner (rule AlertCounter), so any two such commits conflict. State the policy: - correlate the read (relate Verification to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertCounter (OQ40)
- advisory: [A5] every commit touching Verification joins a single queue. Consults Verification through 'verifications' with no keyable owner (rule AlertInteraction), so any two such commits conflict. State the policy: - correlate the read (relate Verification to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertInteraction (OQ40)
- advisory: [A5] every commit touching Verification joins a single queue. Consults Verification through 'verifications' with no keyable owner (rule LogControlled), so any two such commits conflict. State the policy: - correlate the read (relate Verification to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule LogControlled (OQ40)
- advisory: [A5] every commit touching Verification joins a single queue. Consults Verification through 'verifications' with no keyable owner (rule SubmitClaim), so any two such commits conflict. State the policy: - correlate the read (relate Verification to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule SubmitClaim (OQ40)
- advisory: [A5] every commit touching Verification joins a single queue. Creates Verification referencing an instance the derivation cannot key (rule RecordVerification), so any two such commits conflict. State the policy: - correlate the read (relate Verification to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule RecordVerification (OQ40)

### `condition-solver/mutants/pharmacy/ph-reorder-write-minus-one.velle`

- advisory: [A5] every commit touching AuthorisationRequest joins a single queue. Consults AuthorisationRequest through a path the derivation cannot key (rule AskPrescriber), so any two such commits conflict. State the policy: - correlate the read (relate AuthorisationRequest to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AskPrescriber (OQ40)
- advisory: [A5] every commit touching Claim joins a single queue. Consults Claim through a path the derivation cannot key (rule SubmitClaim), so any two such commits conflict. State the policy: - correlate the read (relate Claim to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule SubmitClaim (OQ40)
- advisory: [A5] every commit touching ConflictOverride joins a single queue. Reads ConflictOverride.actor with no path back to any key (requires #35), so any two such commits conflict. State the policy: - correlate the read (relate ConflictOverride to the shape that partitions it), or - declare `tolerates contention` on the requires #35 (OQ40)
- advisory: [A5] every commit touching ControlledLogEntry joins a single queue. Creates ControlledLogEntry referencing an instance the derivation cannot key (rule LogControlled), so any two such commits conflict. State the policy: - correlate the read (relate ControlledLogEntry to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule LogControlled (OQ40)
- advisory: [A5] every commit touching Counselling joins a single queue. Reads Counselling.actor with no path back to any key (requires #38), so any two such commits conflict. State the policy: - correlate the read (relate Counselling to the shape that partitions it), or - declare `tolerates contention` on the requires #38 (OQ40)
- advisory: [A5] every commit touching CountConfirmation joins a single queue. Creates CountConfirmation referencing an instance the derivation cannot key (rule ConfirmCount), so any two such commits conflict. State the policy: - correlate the read (relate CountConfirmation to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule ConfirmCount (OQ40)
- advisory: [A5] every commit touching CounterAlert joins a single queue. Consults CounterAlert through a path the derivation cannot key (rule AlertCounter), so any two such commits conflict. State the policy: - correlate the read (relate CounterAlert to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertCounter (OQ40)
- advisory: [A5] every commit touching Discontinuation joins a single queue. Consults Discontinuation through 'discontinuations' with no keyable owner (rule AlertInteraction), so any two such commits conflict. State the policy: - correlate the read (relate Discontinuation to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertInteraction (OQ40)
- advisory: [A5] every commit touching Discontinuation joins a single queue. Reads Discontinuation.prescriber with no path back to any key (requires #17), so any two such commits conflict. State the policy: - correlate the read (relate Discontinuation to the shape that partitions it), or - declare `tolerates contention` on the requires #17 (OQ40)
- advisory: [A5] every commit touching Drug joins a single queue. Reads Drug.ingredients with no path back to any key (rule AlertAllergy), so any two such commits conflict. State the policy: - correlate the read (relate Drug to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertAllergy (OQ40)
- advisory: [A5] every commit touching Drug joins a single queue. Reads Drug.ingredients with no path back to any key (rule AlertCounter), so any two such commits conflict. State the policy: - correlate the read (relate Drug to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertCounter (OQ40)
- advisory: [A5] every commit touching Drug joins a single queue. Reads Drug.name with no path back to any key (rule AskPrescriber), so any two such commits conflict. State the policy: - correlate the read (relate Drug to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AskPrescriber (OQ40)
- advisory: [A5] every commit touching Drug joins a single queue. Reads Drug.schedule with no path back to any key (rule LogControlled), so any two such commits conflict. State the policy: - correlate the read (relate Drug to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule LogControlled (OQ40)
- advisory: [A5] every commit touching EntryVoid joins a single queue. Consults EntryVoid through 'entryVoids' with no keyable owner (rule AlertInteraction), so any two such commits conflict. State the policy: - correlate the read (relate EntryVoid to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertInteraction (OQ40)
- advisory: [A5] every commit touching EntryVoid joins a single queue. Creates EntryVoid referencing an instance the derivation cannot key (rule ApplyVoid), so any two such commits conflict. State the policy: - correlate the read (relate EntryVoid to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule ApplyVoid (OQ40)
- advisory: [A5] every commit touching Fill joins a single queue. Consults Fill through 'fills' with no keyable owner (never #9), so any two such commits conflict. State the policy: - correlate the read (relate Fill to the shape that partitions it), or - declare `tolerates contention` on the never #9 (OQ40)
- advisory: [A5] every commit touching Fill joins a single queue. Consults Fill through 'fills' with no keyable owner (rule AlertInteraction), so any two such commits conflict. State the policy: - correlate the read (relate Fill to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertInteraction (OQ40)
- advisory: [A5] every commit touching Fill joins a single queue. Creates Fill referencing an instance the derivation cannot key (rule RecordFill), so any two such commits conflict. State the policy: - correlate the read (relate Fill to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule RecordFill (OQ40)
- advisory: [A5] every commit touching Fill joins a single queue. Reads Fill.lot with no path back to any key (rule LogControlled), so any two such commits conflict. State the policy: - correlate the read (relate Fill to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule LogControlled (OQ40)
- advisory: [A5] every commit touching Fill joins a single queue. Reads Fill.lot with no path back to any key (rule NoticeRecall), so any two such commits conflict. State the policy: - correlate the read (relate Fill to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule NoticeRecall (OQ40)
- advisory: [A5] every commit touching Fill joins a single queue. Reads Fill.prescription with no path back to any key (rule AlertCounter), so any two such commits conflict. State the policy: - correlate the read (relate Fill to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertCounter (OQ40)
- advisory: [A5] every commit touching Fill joins a single queue. Reads Fill.prescription with no path back to any key (rule SubmitClaim), so any two such commits conflict. State the policy: - correlate the read (relate Fill to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule SubmitClaim (OQ40)
- advisory: [A5] every commit touching Ingredient joins a single queue. Consults Ingredient through 'ingredients' with no keyable owner (rule AlertAllergy), so any two such commits conflict. State the policy: - correlate the read (relate Ingredient to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertAllergy (OQ40)
- advisory: [A5] every commit touching Ingredient joins a single queue. Consults Ingredient through 'ingredients' with no keyable owner (rule AlertCounter), so any two such commits conflict. State the policy: - correlate the read (relate Ingredient to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertCounter (OQ40)
- advisory: [A5] every commit touching Interaction joins a single queue. `Interaction` reads every Interaction and correlates to no key (rule AlertInteraction), so any two such commits conflict. State the policy: - correlate the read (relate Interaction to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertInteraction (OQ40)
- advisory: [A5] every commit touching Interaction joins a single queue. `Interaction` reads every Interaction and correlates to no key (rule RecordFill), so any two such commits conflict. State the policy: - correlate the read (relate Interaction to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule RecordFill (OQ40)
- advisory: [A5] every commit touching Interaction joins a single queue. `Interaction` reads every Interaction and correlates to no key (rule RefuseFill), so any two such commits conflict. State the policy: - correlate the read (relate Interaction to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule RefuseFill (OQ40)
- advisory: [A5] every commit touching LicenceRenewal joins a single queue. Consults LicenceRenewal through 'licenceRenewals' with no keyable owner (requires #37), so any two such commits conflict. State the policy: - correlate the read (relate LicenceRenewal to the shape that partitions it), or - declare `tolerates contention` on the requires #37 (OQ40)
- advisory: [A5] every commit touching MonitoringCheck joins a single queue. Reads MonitoringCheck.actor with no path back to any key (requires #36), so any two such commits conflict. State the policy: - correlate the read (relate MonitoringCheck to the shape that partitions it), or - declare `tolerates contention` on the requires #36 (OQ40)
- advisory: [A5] every commit touching Notice joins a single queue. Creates Notice referencing an instance the derivation cannot key (rule AskPrescriber), so any two such commits conflict. State the policy: - correlate the read (relate Notice to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AskPrescriber (OQ40)
- advisory: [A5] every commit touching Patient joins a single queue. Reads Patient.allergies with no path back to any key (rule AlertAllergy), so any two such commits conflict. State the policy: - correlate the read (relate Patient to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertAllergy (OQ40)
- advisory: [A5] every commit touching Patient joins a single queue. Reads Patient.allergies with no path back to any key (rule AlertCounter), so any two such commits conflict. State the policy: - correlate the read (relate Patient to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertCounter (OQ40)
- advisory: [A5] every commit touching Patient joins a single queue. Reads Patient.plan with no path back to any key (rule SubmitClaim), so any two such commits conflict. State the policy: - correlate the read (relate Patient to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule SubmitClaim (OQ40)
- advisory: [A5] every commit touching PharmacistAlert joins a single queue. Consults PharmacistAlert correlated through 'prescription' (rule AlertAllergy), so any two such commits conflict. State the policy: - correlate the read (relate PharmacistAlert to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertAllergy (OQ40)
- advisory: [A5] every commit touching PharmacistAlert joins a single queue. Consults PharmacistAlert correlated through 'prescription' (rule AlertInteraction), so any two such commits conflict. State the policy: - correlate the read (relate PharmacistAlert to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertInteraction (OQ40)
- advisory: [A5] every commit touching Pickup joins a single queue. Consults Pickup through a path the derivation cannot key (rule AlertCounter), so any two such commits conflict. State the policy: - correlate the read (relate Pickup to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertCounter (OQ40)
- advisory: [A5] every commit touching PrescriberOrder joins a single queue. Reads PrescriberOrder.patient with no path back to any key (rule AlertAllergy), so any two such commits conflict. State the policy: - correlate the read (relate PrescriberOrder to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertAllergy (OQ40)
- advisory: [A5] every commit touching PrescriberOrder joins a single queue. Reads PrescriberOrder.patient with no path back to any key (rule AlertCounter), so any two such commits conflict. State the policy: - correlate the read (relate PrescriberOrder to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertCounter (OQ40)
- advisory: [A5] every commit touching PrescriberOrder joins a single queue. Reads PrescriberOrder.patient with no path back to any key (rule AlertInteraction), so any two such commits conflict. State the policy: - correlate the read (relate PrescriberOrder to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertInteraction (OQ40)
- advisory: [A5] every commit touching PrescriberOrder joins a single queue. Reads PrescriberOrder.patient with no path back to any key (rule NoticeRecall), so any two such commits conflict. State the policy: - correlate the read (relate PrescriberOrder to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule NoticeRecall (OQ40)
- advisory: [A5] every commit touching PrescriberOrder joins a single queue. Reads PrescriberOrder.patient with no path back to any key (rule RecordFill), so any two such commits conflict. State the policy: - correlate the read (relate PrescriberOrder to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule RecordFill (OQ40)
- advisory: [A5] every commit touching PrescriberOrder joins a single queue. Reads PrescriberOrder.patient with no path back to any key (rule RefuseFill), so any two such commits conflict. State the policy: - correlate the read (relate PrescriberOrder to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule RefuseFill (OQ40)
- advisory: [A5] every commit touching PrescriberOrder joins a single queue. Reads PrescriberOrder.patient with no path back to any key (rule SubmitClaim), so any two such commits conflict. State the policy: - correlate the read (relate PrescriberOrder to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule SubmitClaim (OQ40)
- advisory: [A5] every commit touching PrescriberOrder joins a single queue. Reads PrescriberOrder.prescriber with no path back to any key (requires #17), so any two such commits conflict. State the policy: - correlate the read (relate PrescriberOrder to the shape that partitions it), or - declare `tolerates contention` on the requires #17 (OQ40)
- advisory: [A5] every commit touching PrescriberOrder joins a single queue. Reads PrescriberOrder.prescriber with no path back to any key (rule AskPrescriber), so any two such commits conflict. State the policy: - correlate the read (relate PrescriberOrder to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AskPrescriber (OQ40)
- advisory: [A5] every commit touching Prescription joins a single queue. Reads Prescription.drug with no path back to any key (rule AlertAllergy), so any two such commits conflict. State the policy: - correlate the read (relate Prescription to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertAllergy (OQ40)
- advisory: [A5] every commit touching Prescription joins a single queue. Reads Prescription.drug with no path back to any key (rule AlertCounter), so any two such commits conflict. State the policy: - correlate the read (relate Prescription to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertCounter (OQ40)
- advisory: [A5] every commit touching Prescription joins a single queue. Reads Prescription.order with no path back to any key (requires #17), so any two such commits conflict. State the policy: - correlate the read (relate Prescription to the shape that partitions it), or - declare `tolerates contention` on the requires #17 (OQ40)
- advisory: [A5] every commit touching Prescription joins a single queue. Reads Prescription.order with no path back to any key (rule AlertInteraction), so any two such commits conflict. State the policy: - correlate the read (relate Prescription to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertInteraction (OQ40)
- advisory: [A5] every commit touching Prescription joins a single queue. Reads Prescription.order with no path back to any key (rule AskPrescriber), so any two such commits conflict. State the policy: - correlate the read (relate Prescription to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AskPrescriber (OQ40)
- advisory: [A5] every commit touching Prescription joins a single queue. Reads Prescription.order with no path back to any key (rule NoticeRecall), so any two such commits conflict. State the policy: - correlate the read (relate Prescription to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule NoticeRecall (OQ40)
- advisory: [A5] every commit touching Prescription joins a single queue. Reads Prescription.order with no path back to any key (rule SubmitClaim), so any two such commits conflict. State the policy: - correlate the read (relate Prescription to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule SubmitClaim (OQ40)
- advisory: [A5] every commit touching Prescription joins a single queue. `Prescription` reads every Prescription and correlates to no key (rule RecordFill), so any two such commits conflict. State the policy: - correlate the read (relate Prescription to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule RecordFill (OQ40)
- advisory: [A5] every commit touching Prescription joins a single queue. `Prescription` reads every Prescription and correlates to no key (rule RefuseFill), so any two such commits conflict. State the policy: - correlate the read (relate Prescription to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule RefuseFill (OQ40)
- advisory: [A5] every commit touching Recall joins a single queue. Consults Recall through 'recalls' with no keyable owner (rule NoticeRecall), so any two such commits conflict. State the policy: - correlate the read (relate Recall to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule NoticeRecall (OQ40)
- advisory: [A5] every commit touching RecallNotice joins a single queue. Consults RecallNotice through a path the derivation cannot key (rule NoticeRecall), so any two such commits conflict. State the policy: - correlate the read (relate RecallNotice to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule NoticeRecall (OQ40)
- advisory: [A5] every commit touching RefillRefusal joins a single queue. Reads RefillRefusal.reason with no path back to any key (rule AskPrescriber), so any two such commits conflict. State the policy: - correlate the read (relate RefillRefusal to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AskPrescriber (OQ40)
- advisory: [A5] every commit touching ReturnToStock joins a single queue. Consults ReturnToStock through a path the derivation cannot key (never #9), so any two such commits conflict. State the policy: - correlate the read (relate ReturnToStock to the shape that partitions it), or - declare `tolerates contention` on the never #9 (OQ40)
- advisory: [A5] every commit touching ReturnToStock joins a single queue. Consults ReturnToStock through a path the derivation cannot key (rule AlertCounter), so any two such commits conflict. State the policy: - correlate the read (relate ReturnToStock to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertCounter (OQ40)
- advisory: [A5] every commit touching ReturnToStock joins a single queue. Consults ReturnToStock through a path the derivation cannot key (rule AlertInteraction), so any two such commits conflict. State the policy: - correlate the read (relate ReturnToStock to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertInteraction (OQ40)
- advisory: [A5] every commit touching ReturnToStock joins a single queue. Consults ReturnToStock through a path the derivation cannot key (rule LogControlled), so any two such commits conflict. State the policy: - correlate the read (relate ReturnToStock to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule LogControlled (OQ40)
- advisory: [A5] every commit touching Staff joins a single queue. Reads Staff.role with no path back to any key (requires #10), so any two such commits conflict. State the policy: - correlate the read (relate Staff to the shape that partitions it), or - declare `tolerates contention` on the requires #10 (OQ40)
- advisory: [A5] every commit touching Staff joins a single queue. Reads Staff.role with no path back to any key (requires #19), so any two such commits conflict. State the policy: - correlate the read (relate Staff to the shape that partitions it), or - declare `tolerates contention` on the requires #19 (OQ40)
- advisory: [A5] every commit touching Staff joins a single queue. Reads Staff.role with no path back to any key (requires #31), so any two such commits conflict. State the policy: - correlate the read (relate Staff to the shape that partitions it), or - declare `tolerates contention` on the requires #31 (OQ40)
- advisory: [A5] every commit touching Staff joins a single queue. Reads Staff.role with no path back to any key (requires #32), so any two such commits conflict. State the policy: - correlate the read (relate Staff to the shape that partitions it), or - declare `tolerates contention` on the requires #32 (OQ40)
- advisory: [A5] every commit touching Staff joins a single queue. Reads Staff.role with no path back to any key (requires #33), so any two such commits conflict. State the policy: - correlate the read (relate Staff to the shape that partitions it), or - declare `tolerates contention` on the requires #33 (OQ40)
- advisory: [A5] every commit touching Staff joins a single queue. Reads Staff.role with no path back to any key (requires #34), so any two such commits conflict. State the policy: - correlate the read (relate Staff to the shape that partitions it), or - declare `tolerates contention` on the requires #34 (OQ40)
- advisory: [A5] every commit touching Staff joins a single queue. Reads Staff.role with no path back to any key (requires #35), so any two such commits conflict. State the policy: - correlate the read (relate Staff to the shape that partitions it), or - declare `tolerates contention` on the requires #35 (OQ40)
- advisory: [A5] every commit touching Staff joins a single queue. Reads Staff.role with no path back to any key (requires #36), so any two such commits conflict. State the policy: - correlate the read (relate Staff to the shape that partitions it), or - declare `tolerates contention` on the requires #36 (OQ40)
- advisory: [A5] every commit touching Staff joins a single queue. Reads Staff.role with no path back to any key (requires #37), so any two such commits conflict. State the policy: - correlate the read (relate Staff to the shape that partitions it), or - declare `tolerates contention` on the requires #37 (OQ40)
- advisory: [A5] every commit touching Staff joins a single queue. Reads Staff.role with no path back to any key (requires #38), so any two such commits conflict. State the policy: - correlate the read (relate Staff to the shape that partitions it), or - declare `tolerates contention` on the requires #38 (OQ40)
- advisory: [A5] every commit touching Staff joins a single queue. Reads Staff.role with no path back to any key (requires #5), so any two such commits conflict. State the policy: - correlate the read (relate Staff to the shape that partitions it), or - declare `tolerates contention` on the requires #5 (OQ40)
- advisory: [A5] every commit touching StockAdjustment joins a single queue. Consults StockAdjustment through 'stockAdjustments' with no keyable owner (never #9), so any two such commits conflict. State the policy: - correlate the read (relate StockAdjustment to the shape that partitions it), or - declare `tolerates contention` on the never #9 (OQ40)
- advisory: [A5] every commit touching StockAdjustment joins a single queue. Consults StockAdjustment through 'stockAdjustments' with no keyable owner (rule LogControlled), so any two such commits conflict. State the policy: - correlate the read (relate StockAdjustment to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule LogControlled (OQ40)
- advisory: [A5] every commit touching StockAdjustment joins a single queue. Creates StockAdjustment referencing an instance the derivation cannot key (rule AdjustCount), so any two such commits conflict. State the policy: - correlate the read (relate StockAdjustment to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AdjustCount (OQ40)
- advisory: [A5] every commit touching StockLot joins a single queue. Reads StockLot.drug with no path back to any key (rule LogControlled), so any two such commits conflict. State the policy: - correlate the read (relate StockLot to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule LogControlled (OQ40)
- advisory: [A5] every commit touching StockLot joins a single queue. Reads StockLot.received with no path back to any key (never #9), so any two such commits conflict. State the policy: - correlate the read (relate StockLot to the shape that partitions it), or - declare `tolerates contention` on the never #9 (OQ40)
- advisory: [A5] every commit touching Verification joins a single queue. Consults Verification through 'verifications' with no keyable owner (never #9), so any two such commits conflict. State the policy: - correlate the read (relate Verification to the shape that partitions it), or - declare `tolerates contention` on the never #9 (OQ40)
- advisory: [A5] every commit touching Verification joins a single queue. Consults Verification through 'verifications' with no keyable owner (rule AlertCounter), so any two such commits conflict. State the policy: - correlate the read (relate Verification to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertCounter (OQ40)
- advisory: [A5] every commit touching Verification joins a single queue. Consults Verification through 'verifications' with no keyable owner (rule AlertInteraction), so any two such commits conflict. State the policy: - correlate the read (relate Verification to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertInteraction (OQ40)
- advisory: [A5] every commit touching Verification joins a single queue. Consults Verification through 'verifications' with no keyable owner (rule LogControlled), so any two such commits conflict. State the policy: - correlate the read (relate Verification to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule LogControlled (OQ40)
- advisory: [A5] every commit touching Verification joins a single queue. Consults Verification through 'verifications' with no keyable owner (rule SubmitClaim), so any two such commits conflict. State the policy: - correlate the read (relate Verification to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule SubmitClaim (OQ40)
- advisory: [A5] every commit touching Verification joins a single queue. Creates Verification referencing an instance the derivation cannot key (rule RecordVerification), so any two such commits conflict. State the policy: - correlate the read (relate Verification to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule RecordVerification (OQ40)

### `condition-solver/mutants/vendors/ven-margin-flipped.velle`

- advisory: [A5] every commit touching Staff joins a single queue. Reads Staff.role with no path back to any key (requires #3), so any two such commits conflict. State the policy: - correlate the read (relate Staff to the shape that partitions it), or - declare `tolerates contention` on the requires #3 (OQ40)
- advisory: [A5] every commit touching Staff joins a single queue. Reads Staff.role with no path back to any key (requires #4), so any two such commits conflict. State the policy: - correlate the read (relate Staff to the shape that partitions it), or - declare `tolerates contention` on the requires #4 (OQ40)
- advisory: [A5] every commit touching VendorAssignment joins a single queue. Consults VendorAssignment correlated through 'staff' (requires #1), so any two such commits conflict. State the policy: - correlate the read (relate VendorAssignment to the shape that partitions it), or - declare `tolerates contention` on the requires #1 (OQ40)

### `condition-solver/mutants/vendors/ven-refusal-moved-to-constraint.velle`

- advisory: [A5] every commit touching Staff joins a single queue. Reads Staff.role with no path back to any key (requires #3), so any two such commits conflict. State the policy: - correlate the read (relate Staff to the shape that partitions it), or - declare `tolerates contention` on the requires #3 (OQ40)
- advisory: [A5] every commit touching Staff joins a single queue. Reads Staff.role with no path back to any key (requires #4), so any two such commits conflict. State the policy: - correlate the read (relate Staff to the shape that partitions it), or - declare `tolerates contention` on the requires #4 (OQ40)
- advisory: [A5] every commit touching VendorAssignment joins a single queue. Consults VendorAssignment correlated through 'staff' (requires #1), so any two such commits conflict. State the policy: - correlate the read (relate VendorAssignment to the shape that partitions it), or - declare `tolerates contention` on the requires #1 (OQ40)

### `examples/batches/batches.velle`

- advisory: [A5] every commit touching PeptideBatch joins a single queue. Reads PeptideBatch.peptide with no path back to any key (never #3), so any two such commits conflict. State the policy: - correlate the read (relate PeptideBatch to the shape that partitions it), or - declare `tolerates contention` on the never #3 (OQ40)

### `examples/billing/billing.velle`

- No diagnostic.

### `examples/billing/changes/00-billing.velle`

- No diagnostic.

### `examples/billing/changes/01-tidy.velle`

- No diagnostic.

### `examples/billing/changes/02-discounts.velle`

- No diagnostic.

### `examples/billing/changes/03-remind-issued.velle`

- No diagnostic.

### `examples/billing/changes/04-nudge.velle`

- No diagnostic.

### `examples/billing/changes/05-zero-total-receipts.velle`

- No diagnostic.

### `examples/billing/changes/06-payments-positive.velle`

- No diagnostic.

### `examples/bookings/bookings.velle`

- No diagnostic.

### `examples/enrollment/enrollment.velle`

- advisory: [A5] every commit touching Student joins a single queue. Writes a Student whose 'advisor' reference the derivation cannot key (rule ApplyAdvisor), so any two such commits conflict. State the policy: - correlate the read (relate Student to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule ApplyAdvisor (OQ40)

### `examples/gallery/gallery.velle`

- No diagnostic.

### `examples/loyalty/loyalty.velle`

- No diagnostic.

### `examples/membership/membership.velle`

- advisory: [A5] every commit touching AccountReview joins a single queue. Consults AccountReview correlated through 'member' (rule OpenAccountReview), so any two such commits conflict. State the policy: - correlate the read (relate AccountReview to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule OpenAccountReview (OQ40)
- advisory: [A5] every commit touching AuditEntry joins a single queue. Creates AuditEntry referencing an instance the derivation cannot key (rule OpenAccountReview), so any two such commits conflict. State the policy: - correlate the read (relate AuditEntry to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule OpenAccountReview (OQ40)
- advisory: [A5] every commit touching DelinquencyFlag joins a single queue. Consults DelinquencyFlag correlated through 'member' (never #4), so any two such commits conflict. State the policy: - correlate the read (relate DelinquencyFlag to the shape that partitions it), or - declare `tolerates contention` on the never #4 (OQ40)
- advisory: [A5] every commit touching DelinquencyFlag joins a single queue. Consults DelinquencyFlag correlated through 'member' (rule OpenAccountReview), so any two such commits conflict. State the policy: - correlate the read (relate DelinquencyFlag to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule OpenAccountReview (OQ40)
- advisory: [A5] every commit touching DelinquencyFlag joins a single queue. Consults OpenDelinquencyFlag through a path the derivation cannot key (rule OpenDelinquencyEpisode), so any two such commits conflict. State the policy: - correlate the read (relate DelinquencyFlag to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule OpenDelinquencyEpisode (OQ40)
- advisory: [A5] every commit touching DelinquencyResolution joins a single queue. Consults DelinquencyResolution through a path the derivation cannot key (never #4), so any two such commits conflict. State the policy: - correlate the read (relate DelinquencyResolution to the shape that partitions it), or - declare `tolerates contention` on the never #4 (OQ40)
- advisory: [A5] every commit touching DelinquencyResolution joins a single queue. Consults DelinquencyResolution through a path the derivation cannot key (rule OpenDelinquencyEpisode), so any two such commits conflict. State the policy: - correlate the read (relate DelinquencyResolution to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule OpenDelinquencyEpisode (OQ40)
- advisory: [A5] every commit touching Member joins a single queue. Reads Member.balance with no path back to any key (rule OpenDelinquencyEpisode), so any two such commits conflict. State the policy: - correlate the read (relate Member to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule OpenDelinquencyEpisode (OQ40)
- advisory: [A5] every commit touching Member joins a single queue. Reads Member.name with no path back to any key (rule OpenAccountReview), so any two such commits conflict. State the policy: - correlate the read (relate Member to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule OpenAccountReview (OQ40)
- advisory: [A5] every commit touching ReopenNotice joins a single queue. Creates ReopenNotice referencing an instance the derivation cannot key (rule NoticeReopen), so any two such commits conflict. State the policy: - correlate the read (relate ReopenNotice to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule NoticeReopen (OQ40)

### `examples/moderation/moderation.velle`

- No diagnostic.

### `examples/orders/orders.velle`

- advisory: [A5] every commit touching Product joins a single queue. Reads Product.unitPrice with no path back to any key (rule QuoteRequest), so any two such commits conflict. State the policy: - correlate the read (relate Product to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule QuoteRequest (OQ40)
- advisory: [A5] every commit touching QuoteLine joins a single queue. Creates QuoteLine referencing an instance the derivation cannot key (rule QuoteRequest), so any two such commits conflict. State the policy: - correlate the read (relate QuoteLine to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule QuoteRequest (OQ40)

### `examples/partition-drift/partition_drift.velle`

- advisory: [A4] rule 'ApplyBareEdit' partitions act 'BareEdit' on mutable state (note is not LockedNote) with no handled-anchor — acts persist, so every later flip of that state re-partitions every 'BareEdit' ever committed: spurious firings on entry, stale re-fires on return. Mark the act `transient` (the partition then evaluates once, at its commit), anchor the partition with the outcome evidence the rule produces (scope it to unhandled acts), or accept per-flip re-firing deliberately (examples/partition-drift/)
- advisory: [A4] rule 'RefuseBareEdit' partitions act 'BareEdit' on mutable state (note is LockedNote) with no handled-anchor — acts persist, so every later flip of that state re-partitions every 'BareEdit' ever committed: spurious firings on entry, stale re-fires on return. Mark the act `transient` (the partition then evaluates once, at its commit), anchor the partition with the outcome evidence the rule produces (scope it to unhandled acts), or accept per-flip re-firing deliberately (examples/partition-drift/)

### `examples/payments/payments.velle`

- advisory: [A5] every commit touching AddressChangeApplication joins a single queue. Consults AddressChangeOutcome through a path the derivation cannot key (rule ApplyAddressChange), so any two such commits conflict. State the policy: - correlate the read (relate AddressChangeApplication to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule ApplyAddressChange (OQ40)
- advisory: [A5] every commit touching AddressChangeApplication joins a single queue. Consults AddressChangeOutcome through a path the derivation cannot key (rule RecordAddressRefusal), so any two such commits conflict. State the policy: - correlate the read (relate AddressChangeApplication to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule RecordAddressRefusal (OQ40)
- advisory: [A5] every commit touching AddressChangeRefusal joins a single queue. Consults AddressChangeOutcome through a path the derivation cannot key (rule ApplyAddressChange), so any two such commits conflict. State the policy: - correlate the read (relate AddressChangeRefusal to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule ApplyAddressChange (OQ40)
- advisory: [A5] every commit touching AddressChangeRefusal joins a single queue. Consults AddressChangeOutcome through a path the derivation cannot key (rule RecordAddressRefusal), so any two such commits conflict. State the policy: - correlate the read (relate AddressChangeRefusal to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule RecordAddressRefusal (OQ40)
- advisory: [A5] every commit touching AttemptTimeout joins a single queue. Consults AttemptTimeout through a path the derivation cannot key (rule RetryCharge), so any two such commits conflict. State the policy: - correlate the read (relate AttemptTimeout to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule RetryCharge (OQ40)
- advisory: [A5] every commit touching Card joins a single queue. Reads Card.expiresOn with no path back to any key (rule RequestInitialCharge), so any two such commits conflict. State the policy: - correlate the read (relate Card to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule RequestInitialCharge (OQ40)
- advisory: [A5] every commit touching ChangeShippingAddress joins a single queue. Reads ChangeShippingAddress.order with no path back to any key (rule ApplyAddressChange), so any two such commits conflict. State the policy: - correlate the read (relate ChangeShippingAddress to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule ApplyAddressChange (OQ40)
- advisory: [A5] every commit touching ChangeShippingAddress joins a single queue. Reads ChangeShippingAddress.order with no path back to any key (rule RecordAddressRefusal), so any two such commits conflict. State the policy: - correlate the read (relate ChangeShippingAddress to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule RecordAddressRefusal (OQ40)
- advisory: [A5] every commit touching ChargeAttempt joins a single queue. Consults ChargeAttempt correlated through 'order' (rule ReleaseStockOnExhaustion), so any two such commits conflict. State the policy: - correlate the read (relate ChargeAttempt to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule ReleaseStockOnExhaustion (OQ40)
- advisory: [A5] every commit touching ChargeAttempt joins a single queue. Consults ChargeAttempt correlated through 'order' (rule RetryCharge), so any two such commits conflict. State the policy: - correlate the read (relate ChargeAttempt to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule RetryCharge (OQ40)
- advisory: [A5] every commit touching ChargeAttempt joins a single queue. Consults ChargeAttempt through 'chargeAttempts' with no keyable owner (rule ApplyAddressChange), so any two such commits conflict. State the policy: - correlate the read (relate ChargeAttempt to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule ApplyAddressChange (OQ40)
- advisory: [A5] every commit touching ChargeAttempt joins a single queue. Consults ChargeAttempt through 'chargeAttempts' with no keyable owner (rule NoteSettlementReversal), so any two such commits conflict. State the policy: - correlate the read (relate ChargeAttempt to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule NoteSettlementReversal (OQ40)
- advisory: [A5] every commit touching ChargeAttempt joins a single queue. Consults ChargeAttempt through 'chargeAttempts' with no keyable owner (rule OpenDunningEpisode), so any two such commits conflict. State the policy: - correlate the read (relate ChargeAttempt to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule OpenDunningEpisode (OQ40)
- advisory: [A5] every commit touching ChargeAttempt joins a single queue. Consults ChargeAttempt through 'chargeAttempts' with no keyable owner (rule RecordAddressRefusal), so any two such commits conflict. State the policy: - correlate the read (relate ChargeAttempt to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule RecordAddressRefusal (OQ40)
- advisory: [A5] every commit touching ChargeAttempt joins a single queue. Consults ChargeAttempt through a path the derivation cannot key (rule RequestInitialCharge), so any two such commits conflict. State the policy: - correlate the read (relate ChargeAttempt to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule RequestInitialCharge (OQ40)
- advisory: [A5] every commit touching ChargeResponse joins a single queue. Consults ChargeResponse through a path the derivation cannot key (rule ApplyAddressChange), so any two such commits conflict. State the policy: - correlate the read (relate ChargeResponse to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule ApplyAddressChange (OQ40)
- advisory: [A5] every commit touching ChargeResponse joins a single queue. Consults ChargeResponse through a path the derivation cannot key (rule NoteSettlementReversal), so any two such commits conflict. State the policy: - correlate the read (relate ChargeResponse to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule NoteSettlementReversal (OQ40)
- advisory: [A5] every commit touching ChargeResponse joins a single queue. Consults ChargeResponse through a path the derivation cannot key (rule OpenDunningEpisode), so any two such commits conflict. State the policy: - correlate the read (relate ChargeResponse to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule OpenDunningEpisode (OQ40)
- advisory: [A5] every commit touching ChargeResponse joins a single queue. Consults ChargeResponse through a path the derivation cannot key (rule RecordAddressRefusal), so any two such commits conflict. State the policy: - correlate the read (relate ChargeResponse to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule RecordAddressRefusal (OQ40)
- advisory: [A5] every commit touching ChargeResponse joins a single queue. Consults ChargeResponse through a path the derivation cannot key (rule ReleaseStockOnExhaustion), so any two such commits conflict. State the policy: - correlate the read (relate ChargeResponse to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule ReleaseStockOnExhaustion (OQ40)
- advisory: [A5] every commit touching ChargeResponse joins a single queue. Consults ChargeResponse through a path the derivation cannot key (rule RetryCharge), so any two such commits conflict. State the policy: - correlate the read (relate ChargeResponse to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule RetryCharge (OQ40)
- advisory: [A5] every commit touching Customer joins a single queue. Reads Customer.card with no path back to any key (rule RequestInitialCharge), so any two such commits conflict. State the policy: - correlate the read (relate Customer to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule RequestInitialCharge (OQ40)
- advisory: [A5] every commit touching DunningFlag joins a single queue. Consults OpenDunningFlag through a path the derivation cannot key (rule OpenDunningEpisode), so any two such commits conflict. State the policy: - correlate the read (relate DunningFlag to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule OpenDunningEpisode (OQ40)
- advisory: [A5] every commit touching DunningResolution joins a single queue. Consults DunningResolution through a path the derivation cannot key (rule OpenDunningEpisode), so any two such commits conflict. State the policy: - correlate the read (relate DunningResolution to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule OpenDunningEpisode (OQ40)
- advisory: [A5] every commit touching Order joins a single queue. Reads Order.amount with no path back to any key (rule ApplyAddressChange), so any two such commits conflict. State the policy: - correlate the read (relate Order to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule ApplyAddressChange (OQ40)
- advisory: [A5] every commit touching Order joins a single queue. Reads Order.amount with no path back to any key (rule NoteSettlementReversal), so any two such commits conflict. State the policy: - correlate the read (relate Order to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule NoteSettlementReversal (OQ40)
- advisory: [A5] every commit touching Order joins a single queue. Reads Order.amount with no path back to any key (rule OpenDunningEpisode), so any two such commits conflict. State the policy: - correlate the read (relate Order to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule OpenDunningEpisode (OQ40)
- advisory: [A5] every commit touching Order joins a single queue. Reads Order.amount with no path back to any key (rule RecordAddressRefusal), so any two such commits conflict. State the policy: - correlate the read (relate Order to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule RecordAddressRefusal (OQ40)
- advisory: [A5] every commit touching Order joins a single queue. Reads Order.amount with no path back to any key (rule RetryCharge), so any two such commits conflict. State the policy: - correlate the read (relate Order to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule RetryCharge (OQ40)
- advisory: [A5] every commit touching Order joins a single queue. Reads Order.customer with no path back to any key (rule RequestInitialCharge), so any two such commits conflict. State the policy: - correlate the read (relate Order to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule RequestInitialCharge (OQ40)
- advisory: [A5] every commit touching Refund joins a single queue. Consults Refund through 'refunds' with no keyable owner (rule ApplyAddressChange), so any two such commits conflict. State the policy: - correlate the read (relate Refund to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule ApplyAddressChange (OQ40)
- advisory: [A5] every commit touching Refund joins a single queue. Consults Refund through 'refunds' with no keyable owner (rule NoteSettlementReversal), so any two such commits conflict. State the policy: - correlate the read (relate Refund to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule NoteSettlementReversal (OQ40)
- advisory: [A5] every commit touching Refund joins a single queue. Consults Refund through 'refunds' with no keyable owner (rule OpenDunningEpisode), so any two such commits conflict. State the policy: - correlate the read (relate Refund to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule OpenDunningEpisode (OQ40)
- advisory: [A5] every commit touching Refund joins a single queue. Consults Refund through 'refunds' with no keyable owner (rule RecordAddressRefusal), so any two such commits conflict. State the policy: - correlate the read (relate Refund to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule RecordAddressRefusal (OQ40)
- advisory: [A5] every commit touching ReservationRelease joins a single queue. Consults ReservationRelease through a path the derivation cannot key (rule ApplyAddressChange), so any two such commits conflict. State the policy: - correlate the read (relate ReservationRelease to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule ApplyAddressChange (OQ40)
- advisory: [A5] every commit touching ReservationRelease joins a single queue. Consults ReservationRelease through a path the derivation cannot key (rule RecordAddressRefusal), so any two such commits conflict. State the policy: - correlate the read (relate ReservationRelease to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule RecordAddressRefusal (OQ40)
- advisory: [A5] every commit touching ReservationRelease joins a single queue. `ReservationRelease` reads every ReservationRelease and correlates to no key (rule ReleaseStockOnExhaustion), so any two such commits conflict. State the policy: - correlate the read (relate ReservationRelease to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule ReleaseStockOnExhaustion (OQ40)
- advisory: [A5] every commit touching SettlementReversal joins a single queue. Creates SettlementReversal referencing an instance the derivation cannot key (rule NoteSettlementReversal), so any two such commits conflict. State the policy: - correlate the read (relate SettlementReversal to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule NoteSettlementReversal (OQ40)
- advisory: [A5] every commit touching Shipment joins a single queue. Consults Shipment through a path the derivation cannot key (rule ApplyAddressChange), so any two such commits conflict. State the policy: - correlate the read (relate Shipment to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule ApplyAddressChange (OQ40)
- advisory: [A5] every commit touching Shipment joins a single queue. Consults Shipment through a path the derivation cannot key (rule RecordAddressRefusal), so any two such commits conflict. State the policy: - correlate the read (relate Shipment to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule RecordAddressRefusal (OQ40)
- advisory: [A5] every commit touching StockReservation joins a single queue. Consults StockReservation through 'stockReservations' with no keyable owner (rule ApplyAddressChange), so any two such commits conflict. State the policy: - correlate the read (relate StockReservation to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule ApplyAddressChange (OQ40)
- advisory: [A5] every commit touching StockReservation joins a single queue. Consults StockReservation through 'stockReservations' with no keyable owner (rule RecordAddressRefusal), so any two such commits conflict. State the policy: - correlate the read (relate StockReservation to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule RecordAddressRefusal (OQ40)
- advisory: [A5] every commit touching StockReservation joins a single queue. Consults StockReservation through a path the derivation cannot key (rule ReleaseStockOnExhaustion), so any two such commits conflict. State the policy: - correlate the read (relate StockReservation to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule ReleaseStockOnExhaustion (OQ40)

### `examples/peptides/peptides.velle`

- advisory: [A5] every commit touching Assay joins a single queue. Consults Assay through 'assays' with no keyable owner (rule RecordLabHit), so any two such commits conflict. State the policy: - correlate the read (relate Assay to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule RecordLabHit (OQ40)
- advisory: [A5] every commit touching Assay joins a single queue. Consults Assay through 'assays' with no keyable owner (rule RetractLabHit), so any two such commits conflict. State the policy: - correlate the read (relate Assay to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule RetractLabHit (OQ40)
- advisory: [A5] every commit touching AssayProtocol joins a single queue. Reads AssayProtocol.durationHours with no path back to any key (rule ApproveGreenhouseTrial), so any two such commits conflict. State the policy: - correlate the read (relate AssayProtocol to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule ApproveGreenhouseTrial (OQ40)
- advisory: [A5] every commit touching AssayProtocol joins a single queue. Reads AssayProtocol.durationHours with no path back to any key (rule RecordLabHit), so any two such commits conflict. State the policy: - correlate the read (relate AssayProtocol to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule RecordLabHit (OQ40)
- advisory: [A5] every commit touching AssayProtocol joins a single queue. Reads AssayProtocol.durationHours with no path back to any key (rule RefuseGreenhouseTrial), so any two such commits conflict. State the policy: - correlate the read (relate AssayProtocol to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule RefuseGreenhouseTrial (OQ40)
- advisory: [A5] every commit touching AssayProtocol joins a single queue. Reads AssayProtocol.durationHours with no path back to any key (rule RetractLabHit), so any two such commits conflict. State the policy: - correlate the read (relate AssayProtocol to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule RetractLabHit (OQ40)
- advisory: [A5] every commit touching AssayReading joins a single queue. Consults AssayReading through 'assayReadings' with no keyable owner (rule RecordLabHit), so any two such commits conflict. State the policy: - correlate the read (relate AssayReading to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule RecordLabHit (OQ40)
- advisory: [A5] every commit touching AssayReading joins a single queue. Consults AssayReading through 'assayReadings' with no keyable owner (rule RetractLabHit), so any two such commits conflict. State the policy: - correlate the read (relate AssayReading to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule RetractLabHit (OQ40)
- advisory: [A5] every commit touching ClimateExcursion joins a single queue. Consults OpenExcursion through a path the derivation cannot key (rule OpenClimateExcursion), so any two such commits conflict. State the policy: - correlate the read (relate ClimateExcursion to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule OpenClimateExcursion (OQ40)
- advisory: [A5] every commit touching ClimateExcursion joins a single queue. Reads ClimateExcursion.greenhouse with no path back to any key (rule CloseClimateExcursion), so any two such commits conflict. State the policy: - correlate the read (relate ClimateExcursion to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule CloseClimateExcursion (OQ40)
- advisory: [A5] every commit touching ClimateReading joins a single queue. Consults ClimateReading through 'climateReadings' with no keyable owner (rule CloseClimateExcursion), so any two such commits conflict. State the policy: - correlate the read (relate ClimateReading to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule CloseClimateExcursion (OQ40)
- advisory: [A5] every commit touching ClimateReading joins a single queue. Consults ClimateReading through 'climateReadings' with no keyable owner (rule OpenClimateExcursion), so any two such commits conflict. State the policy: - correlate the read (relate ClimateReading to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule OpenClimateExcursion (OQ40)
- advisory: [A5] every commit touching ExcursionEnd joins a single queue. Consults ExcursionEnd through a path the derivation cannot key (rule CloseClimateExcursion), so any two such commits conflict. State the policy: - correlate the read (relate ExcursionEnd to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule CloseClimateExcursion (OQ40)
- advisory: [A5] every commit touching ExcursionEnd joins a single queue. Consults ExcursionEnd through a path the derivation cannot key (rule OpenClimateExcursion), so any two such commits conflict. State the policy: - correlate the read (relate ExcursionEnd to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule OpenClimateExcursion (OQ40)
- advisory: [A5] every commit touching FieldPlot joins a single queue. Consults FieldPlot through 'fieldPlots' with no keyable owner (rule NoticeHalt), so any two such commits conflict. State the policy: - correlate the read (relate FieldPlot to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule NoticeHalt (OQ40)
- advisory: [A5] every commit touching FieldTrial joins a single queue. Reads FieldTrial.site with no path back to any key (rule NoticeWashOff), so any two such commits conflict. State the policy: - correlate the read (relate FieldTrial to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule NoticeWashOff (OQ40)
- advisory: [A5] every commit touching Greenhouse joins a single queue. Reads Greenhouse.minTemperature with no path back to any key (rule CloseClimateExcursion), so any two such commits conflict. State the policy: - correlate the read (relate Greenhouse to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule CloseClimateExcursion (OQ40)
- advisory: [A5] every commit touching Greenhouse joins a single queue. Reads Greenhouse.minTemperature with no path back to any key (rule OpenClimateExcursion), so any two such commits conflict. State the policy: - correlate the read (relate Greenhouse to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule OpenClimateExcursion (OQ40)
- advisory: [A5] every commit touching GreenhousePlot joins a single queue. Consults GreenhousePlot correlated through 'trial' (rule RecordGreenhouseResult), so any two such commits conflict. State the policy: - correlate the read (relate GreenhousePlot to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule RecordGreenhouseResult (OQ40)
- advisory: [A5] every commit touching GreenhousePlot joins a single queue. Reads GreenhousePlot.trial with no path back to any key (never #6), so any two such commits conflict. State the policy: - correlate the read (relate GreenhousePlot to the shape that partitions it), or - declare `tolerates contention` on the never #6 (OQ40)
- advisory: [A5] every commit touching GreenhouseProtocol joins a single queue. Reads GreenhouseProtocol.plotsPerArm with no path back to any key (rule RecordGreenhouseResult), so any two such commits conflict. State the policy: - correlate the read (relate GreenhouseProtocol to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule RecordGreenhouseResult (OQ40)
- advisory: [A5] every commit touching GreenhouseResult joins a single queue. Consults GreenhouseResult through a path the derivation cannot key (rule RecordGreenhouseResult), so any two such commits conflict. State the policy: - correlate the read (relate GreenhouseResult to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule RecordGreenhouseResult (OQ40)
- advisory: [A5] every commit touching GreenhouseResult joins a single queue. `GreenhouseResult` reads every GreenhouseResult and correlates to no key (rule ApproveFieldTrial), so any two such commits conflict. State the policy: - correlate the read (relate GreenhouseResult to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule ApproveFieldTrial (OQ40)
- advisory: [A5] every commit touching GreenhouseResult joins a single queue. `GreenhouseResult` reads every GreenhouseResult and correlates to no key (rule RefuseFieldTrial), so any two such commits conflict. State the policy: - correlate the read (relate GreenhouseResult to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule RefuseFieldTrial (OQ40)
- advisory: [A5] every commit touching GreenhouseTrial joins a single queue. Reads GreenhouseTrial.peptide with no path back to any key (rule ApproveFieldTrial), so any two such commits conflict. State the policy: - correlate the read (relate GreenhouseTrial to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule ApproveFieldTrial (OQ40)
- advisory: [A5] every commit touching GreenhouseTrial joins a single queue. Reads GreenhouseTrial.peptide with no path back to any key (rule RefuseFieldTrial), so any two such commits conflict. State the policy: - correlate the read (relate GreenhouseTrial to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule RefuseFieldTrial (OQ40)
- advisory: [A5] every commit touching GreenhouseTrial joins a single queue. Reads GreenhouseTrial.protocol with no path back to any key (rule RecordGreenhouseResult), so any two such commits conflict. State the policy: - correlate the read (relate GreenhouseTrial to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule RecordGreenhouseResult (OQ40)
- advisory: [A5] every commit touching HaltNotice joins a single queue. Consults HaltNotice through a path the derivation cannot key (rule NoticeHalt), so any two such commits conflict. State the policy: - correlate the read (relate HaltNotice to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule NoticeHalt (OQ40)
- advisory: [A5] every commit touching LabExperiment joins a single queue. Reads LabExperiment.protocol with no path back to any key (rule RecordLabHit), so any two such commits conflict. State the policy: - correlate the read (relate LabExperiment to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule RecordLabHit (OQ40)
- advisory: [A5] every commit touching LabExperiment joins a single queue. Reads LabExperiment.protocol with no path back to any key (rule RetractLabHit), so any two such commits conflict. State the policy: - correlate the read (relate LabExperiment to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule RetractLabHit (OQ40)
- advisory: [A5] every commit touching LabHit joins a single queue. Consults LabHit through a path the derivation cannot key (rule RecordLabHit), so any two such commits conflict. State the policy: - correlate the read (relate LabHit to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule RecordLabHit (OQ40)
- advisory: [A5] every commit touching LabHitRetraction joins a single queue. Creates LabHitRetraction referencing an instance the derivation cannot key (rule RetractLabHit), so any two such commits conflict. State the policy: - correlate the read (relate LabHitRetraction to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule RetractLabHit (OQ40)
- advisory: [A5] every commit touching ObservationCorrection joins a single queue. Consults ObservationCorrection through 'observationCorrections' with no keyable owner (rule RecordGreenhouseResult), so any two such commits conflict. State the policy: - correlate the read (relate ObservationCorrection to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule RecordGreenhouseResult (OQ40)
- advisory: [A5] every commit touching PhytotoxicityReport joins a single queue. Consults PhytotoxicityReport through 'phytotoxicityReports' with no keyable owner (rule NoticeHalt), so any two such commits conflict. State the policy: - correlate the read (relate PhytotoxicityReport to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule NoticeHalt (OQ40)
- advisory: [A5] every commit touching PlotObservation joins a single queue. Reads PlotObservation.dayAfterTreatment with no path back to any key (rule RecordGreenhouseResult), so any two such commits conflict. State the policy: - correlate the read (relate PlotObservation to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule RecordGreenhouseResult (OQ40)
- advisory: [A5] every commit touching PlotObservation joins a single queue. Reads PlotObservation.plot with no path back to any key (never #6), so any two such commits conflict. State the policy: - correlate the read (relate PlotObservation to the shape that partitions it), or - declare `tolerates contention` on the never #6 (OQ40)
- advisory: [A5] every commit touching ReapplicationNotice joins a single queue. Consults ReapplicationNotice through a path the derivation cannot key (rule NoticeWashOff), so any two such commits conflict. State the policy: - correlate the read (relate ReapplicationNotice to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule NoticeWashOff (OQ40)
- advisory: [A5] every commit touching Treatment joins a single queue. Consults Treatment through 'treatments' with no keyable owner (never #6), so any two such commits conflict. State the policy: - correlate the read (relate Treatment to the shape that partitions it), or - declare `tolerates contention` on the never #6 (OQ40)
- advisory: [A5] every commit touching Treatment joins a single queue. Consults Treatment through 'treatments' with no keyable owner (rule RecordGreenhouseResult), so any two such commits conflict. State the policy: - correlate the read (relate Treatment to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule RecordGreenhouseResult (OQ40)
- advisory: [A5] every commit touching TreatmentApplication joins a single queue. Reads TreatmentApplication.trial with no path back to any key (rule NoticeWashOff), so any two such commits conflict. State the policy: - correlate the read (relate TreatmentApplication to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule NoticeWashOff (OQ40)
- advisory: [A5] every commit touching WeatherObservation joins a single queue. Consults WeatherObservation through 'weatherObservations' with no keyable owner (rule NoticeWashOff), so any two such commits conflict. State the policy: - correlate the read (relate WeatherObservation to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule NoticeWashOff (OQ40)

### `examples/pharmacy/pharmacy.velle`

- advisory: [A5] every commit touching AuthorisationRequest joins a single queue. Consults AuthorisationRequest through a path the derivation cannot key (rule AskPrescriber), so any two such commits conflict. State the policy: - correlate the read (relate AuthorisationRequest to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AskPrescriber (OQ40)
- advisory: [A5] every commit touching Claim joins a single queue. Consults Claim through a path the derivation cannot key (rule SubmitClaim), so any two such commits conflict. State the policy: - correlate the read (relate Claim to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule SubmitClaim (OQ40)
- advisory: [A5] every commit touching ConflictOverride joins a single queue. Reads ConflictOverride.actor with no path back to any key (requires #35), so any two such commits conflict. State the policy: - correlate the read (relate ConflictOverride to the shape that partitions it), or - declare `tolerates contention` on the requires #35 (OQ40)
- advisory: [A5] every commit touching ControlledLogEntry joins a single queue. Creates ControlledLogEntry referencing an instance the derivation cannot key (rule LogControlled), so any two such commits conflict. State the policy: - correlate the read (relate ControlledLogEntry to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule LogControlled (OQ40)
- advisory: [A5] every commit touching Counselling joins a single queue. Reads Counselling.actor with no path back to any key (requires #38), so any two such commits conflict. State the policy: - correlate the read (relate Counselling to the shape that partitions it), or - declare `tolerates contention` on the requires #38 (OQ40)
- advisory: [A5] every commit touching CountConfirmation joins a single queue. Creates CountConfirmation referencing an instance the derivation cannot key (rule ConfirmCount), so any two such commits conflict. State the policy: - correlate the read (relate CountConfirmation to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule ConfirmCount (OQ40)
- advisory: [A5] every commit touching CounterAlert joins a single queue. Consults CounterAlert through a path the derivation cannot key (rule AlertCounter), so any two such commits conflict. State the policy: - correlate the read (relate CounterAlert to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertCounter (OQ40)
- advisory: [A5] every commit touching Discontinuation joins a single queue. Consults Discontinuation through 'discontinuations' with no keyable owner (rule AlertInteraction), so any two such commits conflict. State the policy: - correlate the read (relate Discontinuation to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertInteraction (OQ40)
- advisory: [A5] every commit touching Discontinuation joins a single queue. Reads Discontinuation.prescriber with no path back to any key (requires #17), so any two such commits conflict. State the policy: - correlate the read (relate Discontinuation to the shape that partitions it), or - declare `tolerates contention` on the requires #17 (OQ40)
- advisory: [A5] every commit touching Drug joins a single queue. Reads Drug.ingredients with no path back to any key (rule AlertAllergy), so any two such commits conflict. State the policy: - correlate the read (relate Drug to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertAllergy (OQ40)
- advisory: [A5] every commit touching Drug joins a single queue. Reads Drug.ingredients with no path back to any key (rule AlertCounter), so any two such commits conflict. State the policy: - correlate the read (relate Drug to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertCounter (OQ40)
- advisory: [A5] every commit touching Drug joins a single queue. Reads Drug.name with no path back to any key (rule AskPrescriber), so any two such commits conflict. State the policy: - correlate the read (relate Drug to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AskPrescriber (OQ40)
- advisory: [A5] every commit touching Drug joins a single queue. Reads Drug.schedule with no path back to any key (rule LogControlled), so any two such commits conflict. State the policy: - correlate the read (relate Drug to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule LogControlled (OQ40)
- advisory: [A5] every commit touching EntryVoid joins a single queue. Consults EntryVoid through 'entryVoids' with no keyable owner (rule AlertInteraction), so any two such commits conflict. State the policy: - correlate the read (relate EntryVoid to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertInteraction (OQ40)
- advisory: [A5] every commit touching EntryVoid joins a single queue. Creates EntryVoid referencing an instance the derivation cannot key (rule ApplyVoid), so any two such commits conflict. State the policy: - correlate the read (relate EntryVoid to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule ApplyVoid (OQ40)
- advisory: [A5] every commit touching Fill joins a single queue. Consults Fill through 'fills' with no keyable owner (never #9), so any two such commits conflict. State the policy: - correlate the read (relate Fill to the shape that partitions it), or - declare `tolerates contention` on the never #9 (OQ40)
- advisory: [A5] every commit touching Fill joins a single queue. Consults Fill through 'fills' with no keyable owner (rule AlertInteraction), so any two such commits conflict. State the policy: - correlate the read (relate Fill to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertInteraction (OQ40)
- advisory: [A5] every commit touching Fill joins a single queue. Creates Fill referencing an instance the derivation cannot key (rule RecordFill), so any two such commits conflict. State the policy: - correlate the read (relate Fill to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule RecordFill (OQ40)
- advisory: [A5] every commit touching Fill joins a single queue. Reads Fill.lot with no path back to any key (rule LogControlled), so any two such commits conflict. State the policy: - correlate the read (relate Fill to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule LogControlled (OQ40)
- advisory: [A5] every commit touching Fill joins a single queue. Reads Fill.lot with no path back to any key (rule NoticeRecall), so any two such commits conflict. State the policy: - correlate the read (relate Fill to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule NoticeRecall (OQ40)
- advisory: [A5] every commit touching Fill joins a single queue. Reads Fill.prescription with no path back to any key (rule AlertCounter), so any two such commits conflict. State the policy: - correlate the read (relate Fill to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertCounter (OQ40)
- advisory: [A5] every commit touching Fill joins a single queue. Reads Fill.prescription with no path back to any key (rule SubmitClaim), so any two such commits conflict. State the policy: - correlate the read (relate Fill to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule SubmitClaim (OQ40)
- advisory: [A5] every commit touching Ingredient joins a single queue. Consults Ingredient through 'ingredients' with no keyable owner (rule AlertAllergy), so any two such commits conflict. State the policy: - correlate the read (relate Ingredient to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertAllergy (OQ40)
- advisory: [A5] every commit touching Ingredient joins a single queue. Consults Ingredient through 'ingredients' with no keyable owner (rule AlertCounter), so any two such commits conflict. State the policy: - correlate the read (relate Ingredient to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertCounter (OQ40)
- advisory: [A5] every commit touching Interaction joins a single queue. `Interaction` reads every Interaction and correlates to no key (rule AlertInteraction), so any two such commits conflict. State the policy: - correlate the read (relate Interaction to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertInteraction (OQ40)
- advisory: [A5] every commit touching Interaction joins a single queue. `Interaction` reads every Interaction and correlates to no key (rule RecordFill), so any two such commits conflict. State the policy: - correlate the read (relate Interaction to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule RecordFill (OQ40)
- advisory: [A5] every commit touching Interaction joins a single queue. `Interaction` reads every Interaction and correlates to no key (rule RefuseFill), so any two such commits conflict. State the policy: - correlate the read (relate Interaction to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule RefuseFill (OQ40)
- advisory: [A5] every commit touching LicenceRenewal joins a single queue. Consults LicenceRenewal through 'licenceRenewals' with no keyable owner (requires #37), so any two such commits conflict. State the policy: - correlate the read (relate LicenceRenewal to the shape that partitions it), or - declare `tolerates contention` on the requires #37 (OQ40)
- advisory: [A5] every commit touching MonitoringCheck joins a single queue. Reads MonitoringCheck.actor with no path back to any key (requires #36), so any two such commits conflict. State the policy: - correlate the read (relate MonitoringCheck to the shape that partitions it), or - declare `tolerates contention` on the requires #36 (OQ40)
- advisory: [A5] every commit touching Notice joins a single queue. Creates Notice referencing an instance the derivation cannot key (rule AskPrescriber), so any two such commits conflict. State the policy: - correlate the read (relate Notice to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AskPrescriber (OQ40)
- advisory: [A5] every commit touching Patient joins a single queue. Reads Patient.allergies with no path back to any key (rule AlertAllergy), so any two such commits conflict. State the policy: - correlate the read (relate Patient to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertAllergy (OQ40)
- advisory: [A5] every commit touching Patient joins a single queue. Reads Patient.allergies with no path back to any key (rule AlertCounter), so any two such commits conflict. State the policy: - correlate the read (relate Patient to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertCounter (OQ40)
- advisory: [A5] every commit touching Patient joins a single queue. Reads Patient.plan with no path back to any key (rule SubmitClaim), so any two such commits conflict. State the policy: - correlate the read (relate Patient to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule SubmitClaim (OQ40)
- advisory: [A5] every commit touching PharmacistAlert joins a single queue. Consults PharmacistAlert correlated through 'prescription' (rule AlertAllergy), so any two such commits conflict. State the policy: - correlate the read (relate PharmacistAlert to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertAllergy (OQ40)
- advisory: [A5] every commit touching PharmacistAlert joins a single queue. Consults PharmacistAlert correlated through 'prescription' (rule AlertInteraction), so any two such commits conflict. State the policy: - correlate the read (relate PharmacistAlert to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertInteraction (OQ40)
- advisory: [A5] every commit touching Pickup joins a single queue. Consults Pickup through a path the derivation cannot key (rule AlertCounter), so any two such commits conflict. State the policy: - correlate the read (relate Pickup to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertCounter (OQ40)
- advisory: [A5] every commit touching PrescriberOrder joins a single queue. Reads PrescriberOrder.patient with no path back to any key (rule AlertAllergy), so any two such commits conflict. State the policy: - correlate the read (relate PrescriberOrder to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertAllergy (OQ40)
- advisory: [A5] every commit touching PrescriberOrder joins a single queue. Reads PrescriberOrder.patient with no path back to any key (rule AlertCounter), so any two such commits conflict. State the policy: - correlate the read (relate PrescriberOrder to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertCounter (OQ40)
- advisory: [A5] every commit touching PrescriberOrder joins a single queue. Reads PrescriberOrder.patient with no path back to any key (rule AlertInteraction), so any two such commits conflict. State the policy: - correlate the read (relate PrescriberOrder to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertInteraction (OQ40)
- advisory: [A5] every commit touching PrescriberOrder joins a single queue. Reads PrescriberOrder.patient with no path back to any key (rule NoticeRecall), so any two such commits conflict. State the policy: - correlate the read (relate PrescriberOrder to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule NoticeRecall (OQ40)
- advisory: [A5] every commit touching PrescriberOrder joins a single queue. Reads PrescriberOrder.patient with no path back to any key (rule RecordFill), so any two such commits conflict. State the policy: - correlate the read (relate PrescriberOrder to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule RecordFill (OQ40)
- advisory: [A5] every commit touching PrescriberOrder joins a single queue. Reads PrescriberOrder.patient with no path back to any key (rule RefuseFill), so any two such commits conflict. State the policy: - correlate the read (relate PrescriberOrder to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule RefuseFill (OQ40)
- advisory: [A5] every commit touching PrescriberOrder joins a single queue. Reads PrescriberOrder.patient with no path back to any key (rule SubmitClaim), so any two such commits conflict. State the policy: - correlate the read (relate PrescriberOrder to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule SubmitClaim (OQ40)
- advisory: [A5] every commit touching PrescriberOrder joins a single queue. Reads PrescriberOrder.prescriber with no path back to any key (requires #17), so any two such commits conflict. State the policy: - correlate the read (relate PrescriberOrder to the shape that partitions it), or - declare `tolerates contention` on the requires #17 (OQ40)
- advisory: [A5] every commit touching PrescriberOrder joins a single queue. Reads PrescriberOrder.prescriber with no path back to any key (rule AskPrescriber), so any two such commits conflict. State the policy: - correlate the read (relate PrescriberOrder to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AskPrescriber (OQ40)
- advisory: [A5] every commit touching Prescription joins a single queue. Reads Prescription.drug with no path back to any key (rule AlertAllergy), so any two such commits conflict. State the policy: - correlate the read (relate Prescription to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertAllergy (OQ40)
- advisory: [A5] every commit touching Prescription joins a single queue. Reads Prescription.drug with no path back to any key (rule AlertCounter), so any two such commits conflict. State the policy: - correlate the read (relate Prescription to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertCounter (OQ40)
- advisory: [A5] every commit touching Prescription joins a single queue. Reads Prescription.order with no path back to any key (requires #17), so any two such commits conflict. State the policy: - correlate the read (relate Prescription to the shape that partitions it), or - declare `tolerates contention` on the requires #17 (OQ40)
- advisory: [A5] every commit touching Prescription joins a single queue. Reads Prescription.order with no path back to any key (rule AlertInteraction), so any two such commits conflict. State the policy: - correlate the read (relate Prescription to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertInteraction (OQ40)
- advisory: [A5] every commit touching Prescription joins a single queue. Reads Prescription.order with no path back to any key (rule AskPrescriber), so any two such commits conflict. State the policy: - correlate the read (relate Prescription to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AskPrescriber (OQ40)
- advisory: [A5] every commit touching Prescription joins a single queue. Reads Prescription.order with no path back to any key (rule NoticeRecall), so any two such commits conflict. State the policy: - correlate the read (relate Prescription to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule NoticeRecall (OQ40)
- advisory: [A5] every commit touching Prescription joins a single queue. Reads Prescription.order with no path back to any key (rule SubmitClaim), so any two such commits conflict. State the policy: - correlate the read (relate Prescription to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule SubmitClaim (OQ40)
- advisory: [A5] every commit touching Prescription joins a single queue. `Prescription` reads every Prescription and correlates to no key (rule RecordFill), so any two such commits conflict. State the policy: - correlate the read (relate Prescription to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule RecordFill (OQ40)
- advisory: [A5] every commit touching Prescription joins a single queue. `Prescription` reads every Prescription and correlates to no key (rule RefuseFill), so any two such commits conflict. State the policy: - correlate the read (relate Prescription to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule RefuseFill (OQ40)
- advisory: [A5] every commit touching Recall joins a single queue. Consults Recall through 'recalls' with no keyable owner (rule NoticeRecall), so any two such commits conflict. State the policy: - correlate the read (relate Recall to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule NoticeRecall (OQ40)
- advisory: [A5] every commit touching RecallNotice joins a single queue. Consults RecallNotice through a path the derivation cannot key (rule NoticeRecall), so any two such commits conflict. State the policy: - correlate the read (relate RecallNotice to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule NoticeRecall (OQ40)
- advisory: [A5] every commit touching RefillRefusal joins a single queue. Reads RefillRefusal.reason with no path back to any key (rule AskPrescriber), so any two such commits conflict. State the policy: - correlate the read (relate RefillRefusal to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AskPrescriber (OQ40)
- advisory: [A5] every commit touching ReturnToStock joins a single queue. Consults ReturnToStock through a path the derivation cannot key (never #9), so any two such commits conflict. State the policy: - correlate the read (relate ReturnToStock to the shape that partitions it), or - declare `tolerates contention` on the never #9 (OQ40)
- advisory: [A5] every commit touching ReturnToStock joins a single queue. Consults ReturnToStock through a path the derivation cannot key (rule AlertCounter), so any two such commits conflict. State the policy: - correlate the read (relate ReturnToStock to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertCounter (OQ40)
- advisory: [A5] every commit touching ReturnToStock joins a single queue. Consults ReturnToStock through a path the derivation cannot key (rule AlertInteraction), so any two such commits conflict. State the policy: - correlate the read (relate ReturnToStock to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertInteraction (OQ40)
- advisory: [A5] every commit touching ReturnToStock joins a single queue. Consults ReturnToStock through a path the derivation cannot key (rule LogControlled), so any two such commits conflict. State the policy: - correlate the read (relate ReturnToStock to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule LogControlled (OQ40)
- advisory: [A5] every commit touching Staff joins a single queue. Reads Staff.role with no path back to any key (requires #10), so any two such commits conflict. State the policy: - correlate the read (relate Staff to the shape that partitions it), or - declare `tolerates contention` on the requires #10 (OQ40)
- advisory: [A5] every commit touching Staff joins a single queue. Reads Staff.role with no path back to any key (requires #19), so any two such commits conflict. State the policy: - correlate the read (relate Staff to the shape that partitions it), or - declare `tolerates contention` on the requires #19 (OQ40)
- advisory: [A5] every commit touching Staff joins a single queue. Reads Staff.role with no path back to any key (requires #31), so any two such commits conflict. State the policy: - correlate the read (relate Staff to the shape that partitions it), or - declare `tolerates contention` on the requires #31 (OQ40)
- advisory: [A5] every commit touching Staff joins a single queue. Reads Staff.role with no path back to any key (requires #32), so any two such commits conflict. State the policy: - correlate the read (relate Staff to the shape that partitions it), or - declare `tolerates contention` on the requires #32 (OQ40)
- advisory: [A5] every commit touching Staff joins a single queue. Reads Staff.role with no path back to any key (requires #33), so any two such commits conflict. State the policy: - correlate the read (relate Staff to the shape that partitions it), or - declare `tolerates contention` on the requires #33 (OQ40)
- advisory: [A5] every commit touching Staff joins a single queue. Reads Staff.role with no path back to any key (requires #34), so any two such commits conflict. State the policy: - correlate the read (relate Staff to the shape that partitions it), or - declare `tolerates contention` on the requires #34 (OQ40)
- advisory: [A5] every commit touching Staff joins a single queue. Reads Staff.role with no path back to any key (requires #35), so any two such commits conflict. State the policy: - correlate the read (relate Staff to the shape that partitions it), or - declare `tolerates contention` on the requires #35 (OQ40)
- advisory: [A5] every commit touching Staff joins a single queue. Reads Staff.role with no path back to any key (requires #36), so any two such commits conflict. State the policy: - correlate the read (relate Staff to the shape that partitions it), or - declare `tolerates contention` on the requires #36 (OQ40)
- advisory: [A5] every commit touching Staff joins a single queue. Reads Staff.role with no path back to any key (requires #37), so any two such commits conflict. State the policy: - correlate the read (relate Staff to the shape that partitions it), or - declare `tolerates contention` on the requires #37 (OQ40)
- advisory: [A5] every commit touching Staff joins a single queue. Reads Staff.role with no path back to any key (requires #38), so any two such commits conflict. State the policy: - correlate the read (relate Staff to the shape that partitions it), or - declare `tolerates contention` on the requires #38 (OQ40)
- advisory: [A5] every commit touching Staff joins a single queue. Reads Staff.role with no path back to any key (requires #5), so any two such commits conflict. State the policy: - correlate the read (relate Staff to the shape that partitions it), or - declare `tolerates contention` on the requires #5 (OQ40)
- advisory: [A5] every commit touching StockAdjustment joins a single queue. Consults StockAdjustment through 'stockAdjustments' with no keyable owner (never #9), so any two such commits conflict. State the policy: - correlate the read (relate StockAdjustment to the shape that partitions it), or - declare `tolerates contention` on the never #9 (OQ40)
- advisory: [A5] every commit touching StockAdjustment joins a single queue. Consults StockAdjustment through 'stockAdjustments' with no keyable owner (rule LogControlled), so any two such commits conflict. State the policy: - correlate the read (relate StockAdjustment to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule LogControlled (OQ40)
- advisory: [A5] every commit touching StockAdjustment joins a single queue. Creates StockAdjustment referencing an instance the derivation cannot key (rule AdjustCount), so any two such commits conflict. State the policy: - correlate the read (relate StockAdjustment to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AdjustCount (OQ40)
- advisory: [A5] every commit touching StockLot joins a single queue. Reads StockLot.drug with no path back to any key (rule LogControlled), so any two such commits conflict. State the policy: - correlate the read (relate StockLot to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule LogControlled (OQ40)
- advisory: [A5] every commit touching StockLot joins a single queue. Reads StockLot.received with no path back to any key (never #9), so any two such commits conflict. State the policy: - correlate the read (relate StockLot to the shape that partitions it), or - declare `tolerates contention` on the never #9 (OQ40)
- advisory: [A5] every commit touching Verification joins a single queue. Consults Verification through 'verifications' with no keyable owner (never #9), so any two such commits conflict. State the policy: - correlate the read (relate Verification to the shape that partitions it), or - declare `tolerates contention` on the never #9 (OQ40)
- advisory: [A5] every commit touching Verification joins a single queue. Consults Verification through 'verifications' with no keyable owner (rule AlertCounter), so any two such commits conflict. State the policy: - correlate the read (relate Verification to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertCounter (OQ40)
- advisory: [A5] every commit touching Verification joins a single queue. Consults Verification through 'verifications' with no keyable owner (rule AlertInteraction), so any two such commits conflict. State the policy: - correlate the read (relate Verification to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule AlertInteraction (OQ40)
- advisory: [A5] every commit touching Verification joins a single queue. Consults Verification through 'verifications' with no keyable owner (rule LogControlled), so any two such commits conflict. State the policy: - correlate the read (relate Verification to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule LogControlled (OQ40)
- advisory: [A5] every commit touching Verification joins a single queue. Consults Verification through 'verifications' with no keyable owner (rule SubmitClaim), so any two such commits conflict. State the policy: - correlate the read (relate Verification to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule SubmitClaim (OQ40)
- advisory: [A5] every commit touching Verification joins a single queue. Creates Verification referencing an instance the derivation cannot key (rule RecordVerification), so any two such commits conflict. State the policy: - correlate the read (relate Verification to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule RecordVerification (OQ40)

### `examples/platelayout/platelayout.velle`

- No diagnostic.

### `examples/shipping/shipping.velle`

- advisory: [A5] every commit touching Cancellation joins a single queue. Consults Cancellation through 'cancellations' with no keyable owner (never #1), so any two such commits conflict. State the policy: - correlate the read (relate Cancellation to the shape that partitions it), or - declare `tolerates contention` on the never #1 (OQ40)
- advisory: [A5] every commit touching Shipment joins a single queue. Reads Shipment.order with no path back to any key (never #1), so any two such commits conflict. State the policy: - correlate the read (relate Shipment to the shape that partitions it), or - declare `tolerates contention` on the never #1 (OQ40)

### `examples/vendors/vendors.velle`

- advisory: [A5] every commit touching Staff joins a single queue. Reads Staff.role with no path back to any key (requires #3), so any two such commits conflict. State the policy: - correlate the read (relate Staff to the shape that partitions it), or - declare `tolerates contention` on the requires #3 (OQ40)
- advisory: [A5] every commit touching Staff joins a single queue. Reads Staff.role with no path back to any key (requires #4), so any two such commits conflict. State the policy: - correlate the read (relate Staff to the shape that partitions it), or - declare `tolerates contention` on the requires #4 (OQ40)
- advisory: [A5] every commit touching VendorAssignment joins a single queue. Consults VendorAssignment correlated through 'staff' (requires #1), so any two such commits conflict. State the policy: - correlate the read (relate VendorAssignment to the shape that partitions it), or - declare `tolerates contention` on the requires #1 (OQ40)

### `working-docs/examples/survey/02-lookup-recursion-refused.velle`

- error: [V14] 'Kind.locationHolder' reads itself on its 'parent', so the chain through 'parent' must end, and 'parent' is computed, so the compiler cannot see that it does. It can when 'parent' is 'latest' or 'first' over Kind picking a record strictly earlier by a field fixed at creation, as 'previous' does in Reference §19, or when 'parent' is a stored field and the spec says 'never (Kind where parent == this)'; write one of those, or write the walk 'walk parent' (Reference §7)

### `working-docs/examples/survey/02-lookup-recursion-stored-accepted.velle`

- No diagnostic.

### `working-docs/examples/survey/03-assigned-field-workaround.velle`

- advisory: [A5] every commit touching Entry joins a single queue. `Entry` reads every Entry and correlates to no key (never #1), so any two such commits conflict. State the policy: - correlate the read (relate Entry to the shape that partitions it), or - declare `tolerates contention` on the never #1 (OQ40)
- advisory: [A5] every commit touching Outcome joins a single queue. Consults Outcome correlated through 'entry' (never #1), so any two such commits conflict. State the policy: - correlate the read (relate Outcome to the shape that partitions it), or - declare `tolerates contention` on the never #1 (OQ40)
- advisory: [A5] every commit touching Outcome joins a single queue. Consults Outcome through a path the derivation cannot key (rule ApplyRelabel), so any two such commits conflict. State the policy: - correlate the read (relate Outcome to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule ApplyRelabel (OQ40)
- advisory: [A5] every commit touching Submission joins a single queue. Reads Submission.entryKey with no path back to any key (rule ApplyRelabel), so any two such commits conflict. State the policy: - correlate the read (relate Submission to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule ApplyRelabel (OQ40)
- advisory: [A5] every commit touching Submission joins a single queue. Reads Submission.parentLabel with no path back to any key (never #1), so any two such commits conflict. State the policy: - correlate the read (relate Submission to the shape that partitions it), or - declare `tolerates contention` on the never #1 (OQ40)

### `working-docs/examples/survey/04-transient-branch-fields.velle`

- No diagnostic.

### `working-docs/examples/survey/04-transient-field.velle`

- advisory: [A5] every commit touching SignUp joins a single queue. Reads SignUp.inviteCode with no path back to any key (never #1), so any two such commits conflict. State the policy: - correlate the read (relate SignUp to the shape that partitions it), or - declare `tolerates contention` on the never #1 (OQ40)

### `working-docs/examples/survey/04-transient-variants-one-list.velle`

- No diagnostic.

### `working-docs/examples/survey/04-transient-variants-read-batch.velle`

- advisory: [A5] every commit touching Batch joins a single queue. Reads Batch.note with no path back to any key (rule HandleBatch), so any two such commits conflict. State the policy: - correlate the read (relate Batch to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule HandleBatch (OQ40)

### `working-docs/examples/survey/04-transient-with-parts.velle`

- No diagnostic.

### `working-docs/examples/survey/05-text-as-number-function.velle`

- advisory: [A5] every commit touching Field joins a single queue. Reads Field.min with no path back to any key (never #2), so any two such commits conflict. State the policy: - correlate the read (relate Field to the shape that partitions it), or - declare `tolerates contention` on the never #2 (OQ40)
- advisory: [A5] every commit touching Field joins a single queue. Reads Field.type with no path back to any key (never #1), so any two such commits conflict. State the policy: - correlate the read (relate Field to the shape that partitions it), or - declare `tolerates contention` on the never #1 (OQ40)
- advisory: [A5] every commit touching Reading joins a single queue. Reads Reading.fieldName with no path back to any key (never #1), so any two such commits conflict. State the policy: - correlate the read (relate Reading to the shape that partitions it), or - declare `tolerates contention` on the never #1 (OQ40)
- advisory: [A5] every commit touching Reading joins a single queue. Reads Reading.fieldName with no path back to any key (never #2), so any two such commits conflict. State the policy: - correlate the read (relate Reading to the shape that partitions it), or - declare `tolerates contention` on the never #2 (OQ40)

### `working-docs/examples/survey/05-text-as-number-refused.velle`

- advisory: [A5] every commit touching Field joins a single queue. Reads Field.min with no path back to any key (never #1), so any two such commits conflict. State the policy: - correlate the read (relate Field to the shape that partitions it), or - declare `tolerates contention` on the never #1 (OQ40)
- advisory: [A5] every commit touching Reading joins a single queue. Reads Reading.fieldName with no path back to any key (never #1), so any two such commits conflict. State the policy: - correlate the read (relate Reading to the shape that partitions it), or - declare `tolerates contention` on the never #1 (OQ40)
- error: [F2] 'value < field.min' — compares the text 'value' with a decimal; a text is not compared as a decimal. Write number(value), which is absent when the text is not a number, or declare 'value' as a decimal on a shape of its own

### `working-docs/examples/survey/05-text-as-number-workaround.velle`

- advisory: [A5] every commit touching Field joins a single queue. Reads Field.min with no path back to any key (never #4), so any two such commits conflict. State the policy: - correlate the read (relate Field to the shape that partitions it), or - declare `tolerates contention` on the never #4 (OQ40)
- advisory: [A5] every commit touching Field joins a single queue. Reads Field.type with no path back to any key (never #1), so any two such commits conflict. State the policy: - correlate the read (relate Field to the shape that partitions it), or - declare `tolerates contention` on the never #1 (OQ40)
- advisory: [A5] every commit touching Field joins a single queue. Reads Field.type with no path back to any key (never #2), so any two such commits conflict. State the policy: - correlate the read (relate Field to the shape that partitions it), or - declare `tolerates contention` on the never #2 (OQ40)
- advisory: [A5] every commit touching Field joins a single queue. Reads Field.type with no path back to any key (never #3), so any two such commits conflict. State the policy: - correlate the read (relate Field to the shape that partitions it), or - declare `tolerates contention` on the never #3 (OQ40)
- advisory: [A5] every commit touching Reading joins a single queue. Reads Reading.fieldName with no path back to any key (never #1), so any two such commits conflict. State the policy: - correlate the read (relate Reading to the shape that partitions it), or - declare `tolerates contention` on the never #1 (OQ40)
- advisory: [A5] every commit touching Reading joins a single queue. Reads Reading.fieldName with no path back to any key (never #2), so any two such commits conflict. State the policy: - correlate the read (relate Reading to the shape that partitions it), or - declare `tolerates contention` on the never #2 (OQ40)
- advisory: [A5] every commit touching Reading joins a single queue. Reads Reading.fieldName with no path back to any key (never #3), so any two such commits conflict. State the policy: - correlate the read (relate Reading to the shape that partitions it), or - declare `tolerates contention` on the never #3 (OQ40)
- advisory: [A5] every commit touching Reading joins a single queue. Reads Reading.fieldName with no path back to any key (never #4), so any two such commits conflict. State the policy: - correlate the read (relate Reading to the shape that partitions it), or - declare `tolerates contention` on the never #4 (OQ40)

### `working-docs/examples/survey/08-timestamp-field-name-refused.velle`

- The validator did not finish: VelleSyntaxError: expected LIDENT, found KW('timestamp') (at 4:5)

### `working-docs/examples/survey/09-lookup-in-never-no-writer.velle`

- advisory: [A5] every commit touching Reading joins a single queue. Reads Reading.submission with no path back to any key (never #1), so any two such commits conflict. State the policy: - correlate the read (relate Reading to the shape that partitions it), or - declare `tolerates contention` on the never #1 (OQ40)
- advisory: [A5] every commit touching Reading joins a single queue. Reads Reading.value with no path back to any key (never #2), so any two such commits conflict. State the policy: - correlate the read (relate Reading to the shape that partitions it), or - declare `tolerates contention` on the never #2 (OQ40)
- advisory: [A5] every commit touching Submission joins a single queue. Reads Submission.kindName with no path back to any key (never #1), so any two such commits conflict. State the policy: - correlate the read (relate Submission to the shape that partitions it), or - declare `tolerates contention` on the never #1 (OQ40)
- advisory: [A5] every commit touching Submission joins a single queue. Reads Submission.kindName with no path back to any key (never #2), so any two such commits conflict. State the policy: - correlate the read (relate Submission to the shape that partitions it), or - declare `tolerates contention` on the never #2 (OQ40)

### `working-docs/examples/survey/09-lookup-in-rule-after-commit.velle`

- advisory: [A9] rule 'RecordArrival' supplies 'Arrival.entry' — the field is required and 'first(Entry where key == this.entryKey by key)' may match nothing; the rule fires outside the transaction of the act that triggers it, so a miss refuses nothing: the record stays and the firing fails. Fire the rule only when the selection matches, with 'exists (Entry where key == this.entryKey)' in its condition (Reference §14)

### `working-docs/examples/survey/09-lookup-in-rule-first.velle`

- advisory: [A5] every commit touching Submission joins a single queue. Reads Submission.entryKey with no path back to any key (never #1), so any two such commits conflict. State the policy: - correlate the read (relate Submission to the shape that partitions it), or - declare `tolerates contention` on the never #1 (OQ40)

### `working-docs/examples/survey/09-lookup-in-rule-for-one-text-refused.velle`

- advisory: [A5] every commit touching Arrival joins a single queue. Creates Arrival referencing an instance the derivation cannot key (rule RecordArrival), so any two such commits conflict. State the policy: - correlate the read (relate Arrival to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule RecordArrival (OQ40)
- advisory: [A5] every commit touching Entry joins a single queue. Consults Entry through a path the derivation cannot key (rule RecordArrival), so any two such commits conflict. State the policy: - correlate the read (relate Entry to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule RecordArrival (OQ40)
- advisory: [A5] every commit touching Submission joins a single queue. Reads Submission.entryKey with no path back to any key (never #1), so any two such commits conflict. State the policy: - correlate the read (relate Submission to the shape that partitions it), or - declare `tolerates contention` on the never #1 (OQ40)
- error: [F2] '(Entry for this.entryKey)' — the subject after 'for' is a record, and 'this.entryKey' is a text; to find the record by a value, select it: first(Entry where <field> == this.entryKey by <field>) (Reference §10)

### `working-docs/examples/survey/09-lookup-in-rule-for-refused.velle`

- advisory: [A5] every commit touching Arrival joins a single queue. Creates Arrival referencing an instance the derivation cannot key (rule RecordArrival), so any two such commits conflict. State the policy: - correlate the read (relate Arrival to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule RecordArrival (OQ40)
- advisory: [A5] every commit touching Entry joins a single queue. Consults Entry through a path the derivation cannot key (rule RecordArrival), so any two such commits conflict. State the policy: - correlate the read (relate Entry to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule RecordArrival (OQ40)
- advisory: [A5] every commit touching Submission joins a single queue. Reads Submission.entryKey with no path back to any key (never #1), so any two such commits conflict. State the policy: - correlate the read (relate Submission to the shape that partitions it), or - declare `tolerates contention` on the never #1 (OQ40)
- error: [F2] '(Entry for this.entryKey)' — the subject after 'for' is a record, and 'this.entryKey' is a text; to find the record by a value, select it: first(Entry where <field> == this.entryKey by <field>) (Reference §10)

### `working-docs/examples/survey/09-lookup-in-rule-guarded-no-never.velle`

- advisory: [A5] every commit touching Arrival joins a single queue. Consults Arrival through a path the derivation cannot key (rule RecordArrival), so any two such commits conflict. State the policy: - correlate the read (relate Arrival to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule RecordArrival (OQ40)
- advisory: [A5] every commit touching Submission joins a single queue. Reads Submission.entryKey with no path back to any key (rule RecordArrival), so any two such commits conflict. State the policy: - correlate the read (relate Submission to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule RecordArrival (OQ40)

### `working-docs/examples/survey/09-lookup-in-rule-never-unpaired-guarded.velle`

- advisory: [A5] every commit touching Arrival joins a single queue. Consults Arrival through a path the derivation cannot key (never #2), so any two such commits conflict. State the policy: - correlate the read (relate Arrival to the shape that partitions it), or - declare `tolerates contention` on the never #2 (OQ40)
- advisory: [A5] every commit touching Arrival joins a single queue. Consults Arrival through a path the derivation cannot key (rule RecordArrival), so any two such commits conflict. State the policy: - correlate the read (relate Arrival to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule RecordArrival (OQ40)
- advisory: [A5] every commit touching Submission joins a single queue. Reads Submission.entryKey with no path back to any key (rule RecordArrival), so any two such commits conflict. State the policy: - correlate the read (relate Submission to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule RecordArrival (OQ40)

### `working-docs/examples/survey/09-lookup-in-rule-never-unpaired.velle`

- No diagnostic.

### `working-docs/examples/survey/09-lookup-in-rule-no-existence.velle`

- No diagnostic.

### `working-docs/examples/survey/10-mixed-comparisons-refused.velle`

- error: [F2] '"abc"' — 'time' rejects this constant: 'abc' is not a time of day such as "09:30"
- error: [F2] '"abc"' — 'uuid' rejects this constant: 'abc' is not a UUID
- error: [F2] 'booleanV == "abc"' — compares the boolean 'booleanV' with a text; a text is not compared as a boolean
- error: [F2] 'booleanV == 5' — compares the boolean 'booleanV' with a number; a number is not compared as a boolean
- error: [F2] 'booleanV == bytesV' — compares the boolean 'booleanV' with bytes; a boolean is not compared as bytes
- error: [F2] 'booleanV == dateV' — compares the boolean 'booleanV' with a Date; a boolean is not compared as a Date
- error: [F2] 'booleanV == datetimeV' — compares the boolean 'booleanV' with a DateTime; a boolean is not compared as a DateTime
- error: [F2] 'booleanV == durationV' — compares the boolean 'booleanV' with a duration; a boolean is not compared as a duration
- error: [F2] 'booleanV == timeV' — compares the boolean 'booleanV' with a time; a boolean is not compared as a time
- error: [F2] 'booleanV == uuidV' — compares the boolean 'booleanV' with a uuid; a boolean is not compared as a uuid
- error: [F2] 'bytesV < "abc"' — compares the bytes 'bytesV' with a text; a text is not compared as bytes
- error: [F2] 'bytesV < 5' — compares the bytes 'bytesV' with a number; a number is not compared as bytes
- error: [F2] 'bytesV == "abc"' — compares the bytes 'bytesV' with a text; a text is not compared as bytes
- error: [F2] 'bytesV == 5' — compares the bytes 'bytesV' with a number; a number is not compared as bytes
- error: [F2] 'bytesV == true' — compares the bytes 'bytesV' with a boolean; bytes is not compared as a boolean
- error: [F2] 'dateV < "abc"' — compares the Date 'dateV' with a text; a text is not compared as a Date
- error: [F2] 'dateV < 5' — compares the Date 'dateV' with a number; a number is not compared as a Date
- error: [F2] 'dateV < bytesV' — compares the Date 'dateV' with bytes; a Date is not compared as bytes
- error: [F2] 'dateV < datetimeV' — compares the Date 'dateV' with a DateTime; a Date is not compared as a DateTime
- error: [F2] 'dateV < durationV' — compares the Date 'dateV' with a duration; a Date is not compared as a duration
- error: [F2] 'dateV < timeV' — compares the Date 'dateV' with a time; a Date is not compared as a time
- error: [F2] 'dateV == "abc"' — compares the Date 'dateV' with a text; a text is not compared as a Date
- error: [F2] 'dateV == 5' — compares the Date 'dateV' with a number; a number is not compared as a Date
- error: [F2] 'dateV == bytesV' — compares the Date 'dateV' with bytes; a Date is not compared as bytes
- error: [F2] 'dateV == datetimeV' — compares the Date 'dateV' with a DateTime; a Date is not compared as a DateTime
- error: [F2] 'dateV == durationV' — compares the Date 'dateV' with a duration; a Date is not compared as a duration
- error: [F2] 'dateV == timeV' — compares the Date 'dateV' with a time; a Date is not compared as a time
- error: [F2] 'dateV == true' — compares the Date 'dateV' with a boolean; a Date is not compared as a boolean
- error: [F2] 'dateV == uuidV' — compares the Date 'dateV' with a uuid; a Date is not compared as a uuid
- error: [F2] 'datetimeV < "abc"' — compares the DateTime 'datetimeV' with a text; a text is not compared as a DateTime
- error: [F2] 'datetimeV < 5' — compares the DateTime 'datetimeV' with a number; a number is not compared as a DateTime
- error: [F2] 'datetimeV < bytesV' — compares the DateTime 'datetimeV' with bytes; a DateTime is not compared as bytes
- error: [F2] 'datetimeV < durationV' — compares the DateTime 'datetimeV' with a duration; a DateTime is not compared as a duration
- error: [F2] 'datetimeV < timeV' — compares the DateTime 'datetimeV' with a time; a DateTime is not compared as a time
- error: [F2] 'datetimeV == "abc"' — compares the DateTime 'datetimeV' with a text; a text is not compared as a DateTime
- error: [F2] 'datetimeV == 5' — compares the DateTime 'datetimeV' with a number; a number is not compared as a DateTime
- error: [F2] 'datetimeV == bytesV' — compares the DateTime 'datetimeV' with bytes; a DateTime is not compared as bytes
- error: [F2] 'datetimeV == durationV' — compares the DateTime 'datetimeV' with a duration; a DateTime is not compared as a duration
- error: [F2] 'datetimeV == timeV' — compares the DateTime 'datetimeV' with a time; a DateTime is not compared as a time
- error: [F2] 'datetimeV == true' — compares the DateTime 'datetimeV' with a boolean; a DateTime is not compared as a boolean
- error: [F2] 'datetimeV == uuidV' — compares the DateTime 'datetimeV' with a uuid; a DateTime is not compared as a uuid
- error: [F2] 'decimalV < "abc"' — compares the decimal 'decimalV' with a text; a text is not compared as a decimal
- error: [F2] 'decimalV < bytesV' — compares the decimal 'decimalV' with bytes; a decimal is not compared as bytes
- error: [F2] 'decimalV < dateV' — compares the decimal 'decimalV' with a Date; a decimal is not compared as a Date
- error: [F2] 'decimalV < datetimeV' — compares the decimal 'decimalV' with a DateTime; a decimal is not compared as a DateTime
- error: [F2] 'decimalV < durationV' — compares the decimal 'decimalV' with a duration; a decimal is not compared as a duration
- error: [F2] 'decimalV < timeV' — compares the decimal 'decimalV' with a time; a decimal is not compared as a time
- error: [F2] 'decimalV == "abc"' — compares the decimal 'decimalV' with a text; a text is not compared as a decimal
- error: [F2] 'decimalV == booleanV' — compares the decimal 'decimalV' with a boolean; a decimal is not compared as a boolean
- error: [F2] 'decimalV == bytesV' — compares the decimal 'decimalV' with bytes; a decimal is not compared as bytes
- error: [F2] 'decimalV == dateV' — compares the decimal 'decimalV' with a Date; a decimal is not compared as a Date
- error: [F2] 'decimalV == datetimeV' — compares the decimal 'decimalV' with a DateTime; a decimal is not compared as a DateTime
- error: [F2] 'decimalV == durationV' — compares the decimal 'decimalV' with a duration; a decimal is not compared as a duration
- error: [F2] 'decimalV == timeV' — compares the decimal 'decimalV' with a time; a decimal is not compared as a time
- error: [F2] 'decimalV == true' — compares the decimal 'decimalV' with a boolean; a decimal is not compared as a boolean
- error: [F2] 'decimalV == uuidV' — compares the decimal 'decimalV' with a uuid; a decimal is not compared as a uuid
- error: [F2] 'durationV < "abc"' — compares the duration 'durationV' with a text; a text is not compared as a duration
- error: [F2] 'durationV < 5' — compares the duration 'durationV' with a number; a number is not compared as a duration
- error: [F2] 'durationV < bytesV' — compares the duration 'durationV' with bytes; a duration is not compared as bytes
- error: [F2] 'durationV < timeV' — compares the duration 'durationV' with a time; a duration is not compared as a time
- error: [F2] 'durationV == "abc"' — compares the duration 'durationV' with a text; a text is not compared as a duration
- error: [F2] 'durationV == 5' — compares the duration 'durationV' with a number; a number is not compared as a duration
- error: [F2] 'durationV == bytesV' — compares the duration 'durationV' with bytes; a duration is not compared as bytes
- error: [F2] 'durationV == timeV' — compares the duration 'durationV' with a time; a duration is not compared as a time
- error: [F2] 'durationV == true' — compares the duration 'durationV' with a boolean; a duration is not compared as a boolean
- error: [F2] 'durationV == uuidV' — compares the duration 'durationV' with a uuid; a duration is not compared as a uuid
- error: [F2] 'textV < 5' — compares the text 'textV' with a number; a number is not compared as a text
- error: [F2] 'textV < bytesV' — compares the text 'textV' with bytes; a text is not compared as bytes
- error: [F2] 'textV < dateV' — compares the text 'textV' with a Date; a text is not compared as a Date. Write date(textV), which is absent when the text is not a date, or declare 'textV' as a Date on a shape of its own
- error: [F2] 'textV < datetimeV' — compares the text 'textV' with a DateTime; a text is not compared as a DateTime. Write datetime(textV), which is absent when the text is not a moment, or declare 'textV' as a DateTime on a shape of its own
- error: [F2] 'textV < decimalV' — compares the text 'textV' with a decimal; a text is not compared as a decimal. Write number(textV), which is absent when the text is not a number, or declare 'textV' as a decimal on a shape of its own
- error: [F2] 'textV < durationV' — compares the text 'textV' with a duration; a text is not compared as a duration
- error: [F2] 'textV < timeV' — compares the text 'textV' with a time; a text is not compared as a time. Declare 'textV' as a time
- error: [F2] 'textV == 5' — compares the text 'textV' with a number; a number is not compared as a text
- error: [F2] 'textV == booleanV' — compares the text 'textV' with a boolean; a text is not compared as a boolean
- error: [F2] 'textV == bytesV' — compares the text 'textV' with bytes; a text is not compared as bytes
- error: [F2] 'textV == dateV' — compares the text 'textV' with a Date; a text is not compared as a Date. Write date(textV), which is absent when the text is not a date, or declare 'textV' as a Date on a shape of its own
- error: [F2] 'textV == datetimeV' — compares the text 'textV' with a DateTime; a text is not compared as a DateTime. Write datetime(textV), which is absent when the text is not a moment, or declare 'textV' as a DateTime on a shape of its own
- error: [F2] 'textV == decimalV' — compares the text 'textV' with a decimal; a text is not compared as a decimal. Write number(textV), which is absent when the text is not a number, or declare 'textV' as a decimal on a shape of its own
- error: [F2] 'textV == durationV' — compares the text 'textV' with a duration; a text is not compared as a duration
- error: [F2] 'textV == timeV' — compares the text 'textV' with a time; a text is not compared as a time. Declare 'textV' as a time
- error: [F2] 'textV == true' — compares the text 'textV' with a boolean; a text is not compared as a boolean
- error: [F2] 'textV == uuidV' — compares the text 'textV' with a uuid; a text is not compared as a uuid. Declare 'textV' as a uuid
- error: [F2] 'timeV < 5' — compares the time 'timeV' with a number; a number is not compared as a time
- error: [F2] 'timeV < bytesV' — compares the time 'timeV' with bytes; a time is not compared as bytes
- error: [F2] 'timeV == 5' — compares the time 'timeV' with a number; a number is not compared as a time
- error: [F2] 'timeV == bytesV' — compares the time 'timeV' with bytes; a time is not compared as bytes
- error: [F2] 'timeV == true' — compares the time 'timeV' with a boolean; a time is not compared as a boolean
- error: [F2] 'timeV == uuidV' — compares the time 'timeV' with a uuid; a time is not compared as a uuid
- error: [F2] 'uuidV == 5' — compares the uuid 'uuidV' with a number; a number is not compared as a uuid
- error: [F2] 'uuidV == bytesV' — compares the uuid 'uuidV' with bytes; a uuid is not compared as bytes
- error: [F2] 'uuidV == true' — compares the uuid 'uuidV' with a boolean; a uuid is not compared as a boolean

### `working-docs/examples/survey/11-optional-key.velle`

- advisory: [A5] every commit touching Arrival joins a single queue. Consults Arrival through a path the derivation cannot key (never #1), so any two such commits conflict. State the policy: - correlate the read (relate Arrival to the shape that partitions it), or - declare `tolerates contention` on the never #1 (OQ40)
- advisory: [A5] every commit touching Submission joins a single queue. Reads Submission.entryKey with no path back to any key (never #1), so any two such commits conflict. State the policy: - correlate the read (relate Submission to the shape that partitions it), or - declare `tolerates contention` on the never #1 (OQ40)

### `working-docs/examples/survey/12-declared-type-absent-in-required-refused.velle`

- error: [F2] 'Kind.parent' is declared a text and may be absent; declare it 'parent: text?', or test the value with 'is some' first

### `working-docs/examples/survey/12-declared-type-assignment-refused.velle`

- error: [F2] rule 'ApplyLock' assigns 'Note.locked' — declared a boolean, given a decimal; assign a boolean

### `working-docs/examples/survey/12-declared-type-branches-in-boolean-refused.velle`

- error: [F2] 'Kind.flagged' is declared a boolean and computed as a text; declare it 'flagged: text', or compute a boolean

### `working-docs/examples/survey/12-declared-type-captured-refused.velle`

- error: [F2] 'ReadyKind.since' is declared a Date and computed as a DateTime; declare it 'since: DateTime', or compute a Date

### `working-docs/examples/survey/12-declared-type-decimal-in-integer-accepted.velle`

- No diagnostic.

### `working-docs/examples/survey/12-declared-type-from-block-refused.velle`

- error: [F2] rule 'RecordVerdict' supplies 'Verdict.effective' — declared a boolean, given a text; supply a boolean

### `working-docs/examples/survey/12-declared-type-initially-refused.velle`

- error: [F2] 'Kind.applied' is declared a boolean and starts as a decimal; declare it 'applied: decimal', or start it with a boolean

### `working-docs/examples/survey/12-declared-type-moment-in-date-refused.velle`

- error: [F2] 'Kind.seen' is declared a Date and computed as a DateTime; declare it 'seen: DateTime', or compute a Date

### `working-docs/examples/survey/12-declared-type-number-in-text-refused.velle`

- error: [F2] 'Kind.label' is declared a text and computed as a decimal; declare it 'label: decimal', or compute a text

### `working-docs/examples/survey/12-declared-type-one-in-many-refused.velle`

- error: [F2] 'Kind.names' is declared a many of text and computed as a text; declare it 'names: text', or compute a many of text

### `working-docs/examples/survey/12-declared-type-predicate-in-text-refused.velle`

- error: [F2] 'Kind.label' is declared a text and computed as a boolean; declare it 'label: boolean', or compute a text

### `working-docs/examples/survey/12-declared-type-set-in-one-refused.velle`

- error: [V36] (Entry where name == this.wanted) is a set of Entry where one record is expected, and Entry declares no key. Declare one, `unique (<field>)`, and name every field of it, or select a record with first(Entry where ... by <field>) (Reference §10)

### `working-docs/examples/survey/14-presence-through-path.velle`

- No diagnostic.

### `working-docs/examples/survey/15-self-reference-direct-refused.velle`

- error: [V14] 'Kind.next' is computed from itself, and there is nothing to start from; compute it from other fields, or read it on a related record one step away

### `working-docs/examples/survey/15-self-reference-no-prohibition-refused.velle`

- error: [V14] 'Kind.locationHolder' reads itself on its 'parent', so the chain through 'parent' must end, and nothing says a record is never its own 'parent'; write 'never (Kind where parent == this)', or write the walk 'walk parent' (Reference §7)

### `working-docs/examples/survey/15-self-reference-required-hop-refused.velle`

- error: [V14] 'Kind.locationHolder' reads itself on its 'parent', and every record has one, so the chain through 'parent' never ends; declare 'parent: one Kind?' so the record at the top of the chain has none

### `working-docs/examples/survey/15-self-reference-two-hops-refused.velle`

- error: [V14] 'Kind.locationHolder' reads itself two steps away, through 'parent.parent'; the compiler can see the chain ends only when the property reads itself one step away. Read 'parent.locationHolder', or write the walk 'walk parent' (Reference §7)

### `working-docs/examples/survey/15-self-reference-two-properties-refused.velle`

- error: [V14] 'Kind.label' is computed from 'Kind.path', which is computed from 'Kind.label', so neither can be computed first; define one of them without the other

### `working-docs/examples/survey/16-enumeration-declared.velle`

- advisory: [A5] every commit touching Field joins a single queue. Reads Field.type with no path back to any key (never #1), so any two such commits conflict. State the policy: - correlate the read (relate Field to the shape that partitions it), or - declare `tolerates contention` on the never #1 (OQ40)
- advisory: [A5] every commit touching Reading joins a single queue. Reads Reading.fieldName with no path back to any key (never #1), so any two such commits conflict. State the policy: - correlate the read (relate Reading to the shape that partitions it), or - declare `tolerates contention` on the never #1 (OQ40)

### `working-docs/examples/survey/16-enumeration-misspelt-word-refused.velle`

- advisory: [A5] every commit touching Field joins a single queue. Reads Field.type with no path back to any key (never #1), so any two such commits conflict. State the policy: - correlate the read (relate Field to the shape that partitions it), or - declare `tolerates contention` on the never #1 (OQ40)
- advisory: [A5] every commit touching Reading joins a single queue. Reads Reading.fieldName with no path back to any key (never #1), so any two such commits conflict. State the policy: - correlate the read (relate Reading to the shape that partitions it), or - declare `tolerates contention` on the never #1 (OQ40)
- error: [F2] '"numbr"' — 'FieldType' rejects this constant: "numbr" is not one of "number", "date", "text"

### `working-docs/examples/survey/16-enumeration-per-word-answers.velle`

- No diagnostic.

### `working-docs/examples/survey/17-shared-field-inverted-workaround.velle`

- No diagnostic.

### `working-docs/examples/survey/17-shared-field-is-direct.velle`

- No diagnostic.

### `working-docs/examples/survey/17-shared-field-per-shape-workaround.velle`

- No diagnostic.

### `working-docs/examples/survey/17-shared-field-transient-union-refused.velle`

- error: [F1] 'entry' is declared on 'RenameEntry' and 'MoveEntry' separately, so it is not a member of 'EntryChange'; read it after narrowing, 'if this is RenameEntry then this.entry else ...', or declare 'entry' once on a shape they take with 'is' (Reference §9)
- error: [V17] 'EntryChange' composes transient act 'MoveEntry' with unrelated shapes — a union with a transient operand is refused, since every read over it would be a branch per act; declare the field the acts share on a shape they take with 'is' and write the rule over that shape (Reference §9), or write one rule per act
- error: [V17] 'EntryChange' composes transient act 'RenameEntry' with unrelated shapes — a union with a transient operand is refused, since every read over it would be a branch per act; declare the field the acts share on a shape they take with 'is' and write the rule over that shape (Reference §9), or write one rule per act

### `working-docs/examples/survey/17-shared-field-union-branch-workaround.velle`

- No diagnostic.

### `working-docs/examples/survey/17-shared-field-union-predicate-refused.velle`

- error: [F1] 'due' is declared on 'SiteVisit' and 'PlotInspection' separately, so it is not a member of 'Dated'; read it after narrowing, 'if this is SiteVisit then this.due else ...', or declare 'due' once on a shape they take with 'is' (Reference §9)

### `working-docs/examples/survey/17-shared-field-union-rule-refused.velle`

- error: [F1] 'entry' is declared on 'RenameEntry' and 'MoveEntry' separately, so it is not a member of 'EntryChange'; read it after narrowing, 'if this is RenameEntry then this.entry else ...', or declare 'entry' once on a shape they take with 'is' (Reference §9)

### `working-docs/examples/survey/18-presence-optional-comparison.velle`

- No diagnostic.

### `working-docs/examples/survey/18-presence-or-right-side.velle`

- No diagnostic.

### `working-docs/examples/survey/19-plus-on-text-refused.velle`

- error: [F2] 'key + "-"' — '+' is not defined on a text; a text made from other values is a text literal with pieces, "${key}-"

### `working-docs/examples/survey/19-template-that-is-data.velle`

- No diagnostic.

### `working-docs/examples/survey/20-part-kind-rules-refused.velle`

- error: [V18] an Upload can arrive that no rule or 'never' answers, and it is transient, so an unanswered one would be ignored with no record that it arrived. Add a rule over 'Upload' with no condition, refuse the rest with 'never (Upload where not P)' beside a rule on 'P', or write one rule whose reason is a conditional value (Reference §4)

### `working-docs/examples/survey/20-part-kind-rules-workaround.velle`

- No diagnostic.

### `working-docs/examples/survey/21-first-into-required-from-refused.velle`

- error: [F2] rule 'Keep' supplies 'Kept.label' — declared a text, given a value that may be absent; test it with 'is some' first, or declare the field 'label: text?'

### `working-docs/examples/survey/21-first-into-required-guarded.velle`

- No diagnostic.

### `working-docs/examples/survey/21-first-into-required-optional-step-refused.velle`

- error: [V11] 'first(upload.rows by key).parent.name' reads through 'first(upload.rows by key).parent', which may be absent; test 'first(upload.rows by key).parent is some' first, or write 'first(upload.rows by key).parent?.name' to read absent when it is (Reference §10)

### `working-docs/examples/survey/21-first-into-required-qdot.velle`

- advisory: [A10] 'first(upload.rows by key)?.key' — the '?' after 'first(upload.rows by key)' adds nothing: a read through a selection is absent when the selection matched nothing; write 'first(upload.rows by key).key' (Reference §10)

### `working-docs/examples/survey/21-first-into-required-refused.velle`

- error: [F2] 'Other.keyFromFirst' is declared a text and may be absent: 'first(upload.rows by key)' may match nothing; declare it 'keyFromFirst: text?', or compute it where a test shows the selection matches, such as 'exists (upload.rows)' (Reference §10)

### `working-docs/examples/survey/21-max-into-required-guarded.velle`

- No diagnostic.

### `working-docs/examples/survey/22-initially-later-field.velle`

- No diagnostic.

### `working-docs/examples/survey/22-initially-optional-field-refused.velle`

- error: [F2] 'Chart.label' is declared a text and may start absent; declare it 'label: text?'

### `working-docs/examples/survey/22-initially-own-collection.velle`

- advisory: [A2] 'Chart.firstNote' starts from 'notes', the Note records that point at this Chart. None can when the Chart is created, so 'notes' is empty every time; write the value 'firstNote' starts with, or declare it with '=' to keep it current (Reference §5)
- advisory: [A2] 'Chart.noteCount' starts from 'notes', the Note records that point at this Chart. None can when the Chart is created, so 'notes' is empty every time; write the value 'noteCount' starts with, or declare it with '=' to keep it current (Reference §5)

### `working-docs/examples/survey/22-initially-own-shape.velle`

- No diagnostic.

### `working-docs/examples/survey/22-initially-read-each-other-refused.velle`

- error: [V14] 'Chart.doubled' starts from 'Chart.base', which starts from 'Chart.doubled', so neither can be computed first; start one of them without the other

### `working-docs/examples/survey/22-initially-selection-guarded.velle`

- No diagnostic.

### `working-docs/examples/survey/22-initially-selection-in-from-workaround.velle`

- No diagnostic.

### `working-docs/examples/survey/22-initially-selection-refused.velle`

- error: [F2] 'Chart.opened' is declared a Date and may start absent: 'first(patient.visits by seenOn)' may match nothing; declare it 'opened: Date?', or start it where a test shows the selection matches, such as 'exists (patient.visits)' (Reference §10)

### `working-docs/examples/survey/23-tick-history-read-refused.velle`

- advisory: [A10] 'latest(NightlyRun by at)?.at' — the '?' after 'latest(NightlyRun by at)' adds nothing: a read through a selection is absent when the selection matched nothing; write 'latest(NightlyRun by at).at' (Reference §10)
- error: [F1] unknown shape or refinement 'Tick'
- error: [F2] selector 'by at' — 'NightlyRun' has no member 'at'

### `working-docs/examples/survey/24-delete-and-hand-over-one-request.velle`

- No diagnostic.

### `working-docs/examples/survey/24-delete-and-point-at-condition-refused.velle`

- No diagnostic.

### `working-docs/examples/survey/24-delete-and-point-at-one-rule-accepted.velle`

- No diagnostic.

### `working-docs/examples/survey/24-delete-and-point-at-two-rules-refused.velle`

- error: [V15] 'ApplyClose' writes instances of 'Seller' (a delete the read consults), which sibling 'LeaveFarewell' reads in its body — outcome depends on unstated order; state the intent (OQ16)

### `working-docs/examples/survey/24-delete-one-holder-with-its-target-accepted.velle`

- No diagnostic.

### `working-docs/examples/survey/24-delete-pointed-at-condition.velle`

- No diagnostic.

### `working-docs/examples/survey/24-delete-pointed-at-exists-refused.velle`

- No diagnostic.

### `working-docs/examples/survey/24-delete-pointed-at-never.velle`

- No diagnostic.

### `working-docs/examples/survey/24-delete-pointed-at-refinement.velle`

- No diagnostic.

### `working-docs/examples/survey/24-held-refusal-moved-by-another-request-accepted.velle`

- No diagnostic.

### `working-docs/examples/survey/24-held-refusals-forbid-every-request-accepted.velle`

- error: [V40] no 'CloseAccount' can ever be accepted: every CloseAccount meets (CloseAccount where seller is held) or (CloseAccount where seller is not held), each of which the spec forbids; change one of them so that some CloseAccount meets neither

### `working-docs/examples/survey/33-positive-payment-enters-overdue-accepted.velle`

- No diagnostic.

### `working-docs/examples/survey/40-nested-this-message-refused.velle`

- error: [V13] exists Return for ... — 'for' matches 0 fields of 'Return' (needs exactly one; name the field or use the where-filtered form)

### `working-docs/examples/survey/40-nested-this-message-workaround.velle`

- No diagnostic.

### `working-docs/examples/survey/41-act-called-request-accepted.velle`

- No diagnostic.

### `working-docs/examples/survey/43-advisory-names-oq-tag-accepted.velle`

- advisory: [A5] every commit touching Flag joins a single queue. Consults Flag correlated through 'member' (never #1), so any two such commits conflict. State the policy: - correlate the read (relate Flag to the shape that partitions it), or - declare `tolerates contention` on the never #1 (OQ40)
- advisory: [A5] every commit touching Flag joins a single queue. Consults OpenFlag through a path the derivation cannot key (rule FlagMember), so any two such commits conflict. State the policy: - correlate the read (relate Flag to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule FlagMember (OQ40)
- advisory: [A5] every commit touching Member joins a single queue. Reads Member.balance with no path back to any key (rule FlagMember), so any two such commits conflict. State the policy: - correlate the read (relate Member to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule FlagMember (OQ40)
- advisory: [A5] every commit touching Resolution joins a single queue. Consults Resolution through a path the derivation cannot key (never #1), so any two such commits conflict. State the policy: - correlate the read (relate Resolution to the shape that partitions it), or - declare `tolerates contention` on the never #1 (OQ40)
- advisory: [A5] every commit touching Resolution joins a single queue. Consults Resolution through a path the derivation cannot key (rule FlagMember), so any two such commits conflict. State the policy: - correlate the read (relate Resolution to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule FlagMember (OQ40)

### `working-docs/examples/survey/43-tolerates-names-oq-tag-refused.velle`

- The validator did not finish: VelleSyntaxError: a never signs 'tolerates contention' only (OQ40), found LIDENT('loss') (at 12:44)

### `working-docs/examples/survey/44-describe-tautology-and-boolean-accepted.velle`

- No diagnostic.

### `working-docs/examples/survey/45-example-test-skips-boundary-accepted.velle`

- No diagnostic.

### `working-docs/examples/survey/46-unique-field-contention-line-accepted.velle`

- No diagnostic.

### `working-docs/examples/survey/46-unique-field-contention-line-before.velle`

- No diagnostic.

### `working-docs/examples/survey/62-compare-time-field-of-this-accepted.velle`

- No diagnostic.

### `working-docs/examples/survey/64-answer-chain-refused.velle`

- No diagnostic.

### `working-docs/examples/survey/64-answer-chain-workaround.velle`

- No diagnostic.

### `working-docs/examples/survey/65-ask-answer-silence-taken-three-times.velle`

- advisory: [A5] every commit touching Answer joins a single queue. Consults Answer correlated through 'ask' (rule Unwind), so any two such commits conflict. State the policy: - correlate the read (relate Answer to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule Unwind (OQ40)
- advisory: [A5] every commit touching Build joins a single queue. `Unbuilt` reads every Build and correlates to no key (rule Unwind), so any two such commits conflict. State the policy: - correlate the read (relate Build to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule Unwind (OQ40)
- advisory: [A5] every commit touching Check joins a single queue. Consults Gone through a path the derivation cannot key (rule Unwind), so any two such commits conflict. State the policy: - correlate the read (relate Check to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule Unwind (OQ40)
- advisory: [A5] every commit touching Part joins a single queue. Reads Part.environment with no path back to any key (rule Unwind), so any two such commits conflict. State the policy: - correlate the read (relate Part to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule Unwind (OQ40)
- advisory: [A5] every commit touching Removal joins a single queue. Consults Removed through a path the derivation cannot key (rule Unwind), so any two such commits conflict. State the policy: - correlate the read (relate Removal to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule Unwind (OQ40)
- advisory: [A5] every commit touching Silence joins a single queue. Consults Settlement through a path the derivation cannot key (rule Unwind), so any two such commits conflict. State the policy: - correlate the read (relate Silence to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule Unwind (OQ40)

### `working-docs/examples/survey/65-for-over-union-of-takers-refused.velle`

- error: [V13] exists Notice for ... — 'for' matches 0 fields of 'Notice' (needs exactly one; name the field or use the where-filtered form)

### `working-docs/examples/survey/65-for-over-union-of-takers-workaround.velle`

- No diagnostic.

### `working-docs/examples/survey/65-taker-without-body-refused.velle`

- The validator did not finish: VelleSyntaxError: expected '{' after 'is Ask' — a shape that takes another's declarations has a body of its own, found NEWLINE('

### `working-docs/examples/survey/70-capture-own-derived-refused.velle`

- error: [V6] capture 'ClosedTrial.meanScoreAtClose' reads Score.trial beyond the base shape without a predicate guarantee
- error: [V6] capture 'ClosedTrial.meanScoreAtClose' reads Score.value beyond the base shape without a predicate guarantee

### `working-docs/examples/survey/71-delete-condition-excludes-holder-refused.velle`

- No diagnostic.

### `working-docs/examples/survey/72-reminder-window-prune-refused.velle`

- advisory: [A2] 'Reminder.invoice' is '? initially required' but nothing can make it absent — no rule deletes 'Invoice' and no rule assigns the field; did you mean the plain required form? (OQ37)
- error: [V25] rule 'PruneOldReminders' deletes a 'Reminder' ('delete this'), and rule 'RemindOverdue' fires only while none exists ('not exists Reminder ...'), and it can delete any 'Reminder', so the delete would make 'RemindOverdue' fire again for the same record; keep the evidence of 'RemindOverdue' as a field on the record instead, condition 'PruneOldReminders' so it never deletes one the guard reads, or record the reversal as data if the rule is meant to fire again (Reference §18)

### `working-docs/examples/survey/72-reminder-window-prune-workaround.velle`

- advisory: [A2] 'Reminder.invoice' is '? initially required' but nothing can make it absent — no rule deletes 'Invoice' and no rule assigns the field; did you mean the plain required form? (OQ37)

### `working-docs/examples/survey/73-after-handling-before-and-guarantee-workaround.velle`

- No diagnostic.

### `working-docs/examples/survey/73-after-handling-count-on-request-accepted.velle`

- No diagnostic.

### `working-docs/examples/survey/73-after-handling-count-over-tool-workaround.velle`

- No diagnostic.

### `working-docs/examples/survey/73-after-handling-exists-on-request-workaround.velle`

- No diagnostic.

### `working-docs/examples/survey/73-after-handling-named-on-request-workaround.velle`

- No diagnostic.

### `working-docs/examples/survey/73-after-handling-on-request-accepted.velle`

- advisory: [A11] the 'never' (Withdraw where account.balance < 0) is read when a Withdraw arrives, before rule 'ApplyWithdrawal' assigns 'Account.balance'. The sentence turns away a Withdraw that finds the Account in that state, and does not stop a Withdraw that leaves the Account in that state. If the sentence is about the Account once the Withdraw is handled, write the sentence over 'Account' (Reference §21)

### `working-docs/examples/survey/73-after-handling-other-rule-as-request-workaround.velle`

- No diagnostic.

### `working-docs/examples/survey/73-after-handling-over-derived-balance-workaround.velle`

- No diagnostic.

### `working-docs/examples/survey/73-after-handling-prescription-proven-workaround.velle`

- No diagnostic.

### `working-docs/examples/survey/73-after-handling-refusal-turns-nothing-away-accepted.velle`

- advisory: [A11] the 'never' (FillPrescription where prescription.remaining < 0) is read when a FillPrescription arrives, before rule 'RecordFill' assigns 'Prescription.remaining'. The sentence turns away a FillPrescription that finds the Prescription in that state, and does not stop a FillPrescription that leaves the Prescription in that state. If the sentence is about the Prescription once the FillPrescription is handled, write the sentence over 'Prescription' (Reference §21)

### `working-docs/examples/survey/73-after-handling-request-and-record-together-accepted.velle`

- No diagnostic.

### `working-docs/examples/survey/76-depth-3-count-different-records.velle`

- No diagnostic.

### `working-docs/examples/survey/76-depth-3-count-same-records-accepted.velle`

- error: [V39] no record can ever be a 'Odd': no Invoice meets 'Invoice where (count(payments where count(refunds where count(approvals) > 0) > 0) > 0) and (count(payments where count(refunds where exists (approvals)) >= 1) == 0)', so nothing written over 'Odd' ever takes effect; change its condition so that some Invoice can meet it, or remove 'Odd'

### `working-docs/examples/survey/76-depth-3-count-same-text-refused.velle`

- error: [V39] no record can ever be a 'Odd': no Invoice meets 'Invoice where (count(payments where count(refunds where count(approvals) > 0) > 0) > 0) and (count(payments where count(refunds where count(approvals) > 0) > 0) == 0)', so nothing written over 'Odd' ever takes effect; change its condition so that some Invoice can meet it, or remove 'Odd'

### `working-docs/examples/survey/76-depth-3-count.velle`

- No diagnostic.

### `working-docs/examples/survey/77-undeletable-sweep-of-rejected-refused.velle`

- No diagnostic.

### `working-docs/examples/survey/78-required-field-empty-selection-accepted.velle`

- advisory: [A5] every commit touching AccountReview joins a single queue. Consults AccountReview correlated through 'member' (rule OpenAccountReview), so any two such commits conflict. State the policy: - correlate the read (relate AccountReview to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule OpenAccountReview (OQ40)
- advisory: [A5] every commit touching AuditEntry joins a single queue. Creates AuditEntry referencing an instance the derivation cannot key (rule OpenAccountReview), so any two such commits conflict. State the policy: - correlate the read (relate AuditEntry to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule OpenAccountReview (OQ40)
- advisory: [A5] every commit touching DelinquencyFlag joins a single queue. Consults DelinquencyFlag correlated through 'member' (never #4), so any two such commits conflict. State the policy: - correlate the read (relate DelinquencyFlag to the shape that partitions it), or - declare `tolerates contention` on the never #4 (OQ40)
- advisory: [A5] every commit touching DelinquencyFlag joins a single queue. Consults DelinquencyFlag correlated through 'member' (rule OpenAccountReview), so any two such commits conflict. State the policy: - correlate the read (relate DelinquencyFlag to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule OpenAccountReview (OQ40)
- advisory: [A5] every commit touching DelinquencyFlag joins a single queue. Consults OpenDelinquencyFlag through a path the derivation cannot key (rule OpenDelinquencyEpisode), so any two such commits conflict. State the policy: - correlate the read (relate DelinquencyFlag to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule OpenDelinquencyEpisode (OQ40)
- advisory: [A5] every commit touching DelinquencyResolution joins a single queue. Consults DelinquencyResolution through a path the derivation cannot key (never #4), so any two such commits conflict. State the policy: - correlate the read (relate DelinquencyResolution to the shape that partitions it), or - declare `tolerates contention` on the never #4 (OQ40)
- advisory: [A5] every commit touching DelinquencyResolution joins a single queue. Consults DelinquencyResolution through a path the derivation cannot key (rule OpenDelinquencyEpisode), so any two such commits conflict. State the policy: - correlate the read (relate DelinquencyResolution to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule OpenDelinquencyEpisode (OQ40)
- advisory: [A5] every commit touching Member joins a single queue. Reads Member.balance with no path back to any key (rule OpenDelinquencyEpisode), so any two such commits conflict. State the policy: - correlate the read (relate Member to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule OpenDelinquencyEpisode (OQ40)
- advisory: [A5] every commit touching Member joins a single queue. Reads Member.name with no path back to any key (rule OpenAccountReview), so any two such commits conflict. State the policy: - correlate the read (relate Member to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule OpenAccountReview (OQ40)
- advisory: [A5] every commit touching ReopenNotice joins a single queue. Creates ReopenNotice referencing an instance the derivation cannot key (rule NoticeReopen), so any two such commits conflict. State the policy: - correlate the read (relate ReopenNotice to the shape that partitions it), or - move the rule to a schedule (`on <Schedule>`) — the read then runs once per tick instead of inside every commit, or - declare `tolerates contention` on the rule NoticeReopen (OQ40)

### `working-docs/examples/survey/79-text-conditions-the-tableau-cannot-read-refused.velle`

- error: [V39] no record can ever be a 'Holds': no Coupon meets 'Coupon where (code contains "AB") and (not (code contains "A"))', so nothing written over 'Holds' ever takes effect; change its condition so that some Coupon can meet it, or remove 'Holds'
- error: [V39] no record can ever be a 'Odd': no Coupon meets 'Coupon where (length(code) > 3) and (length(code) < 2)', so nothing written over 'Odd' ever takes effect; change its condition so that some Coupon can meet it, or remove 'Odd'
- error: [V39] no record can ever be a 'Prefix': no Coupon meets 'Coupon where (code starts with "AB") and (code starts with "XY")', so nothing written over 'Prefix' ever takes effect; change its condition so that some Coupon can meet it, or remove 'Prefix'

### `working-docs/examples/survey/80-number-functions-the-tableau-cannot-read-refused.velle`

- error: [V39] no record can ever be a 'AbsOdd': no Account meets 'Account where abs(balance) < 0', so nothing written over 'AbsOdd' ever takes effect; change its condition so that some Account can meet it, or remove 'AbsOdd'
- error: [V39] no record can ever be a 'EndsOdd': no Account meets 'Account where (balance > 3) and (balance < 2)', so nothing written over 'EndsOdd' ever takes effect; change its condition so that some Account can meet it, or remove 'EndsOdd'
- error: [V39] no record can ever be a 'MaxOdd': no Account meets 'Account where max(balance, limit) < balance', so nothing written over 'MaxOdd' ever takes effect; change its condition so that some Account can meet it, or remove 'MaxOdd'
- error: [V39] no record can ever be a 'WeeksOdd': no Account meets 'Account where (weeks(closedOn - openedOn) > 2) and ((closedOn - openedOn) < 7 days)', so nothing written over 'WeeksOdd' ever takes effect; change its condition so that some Account can meet it, or remove 'WeeksOdd'

