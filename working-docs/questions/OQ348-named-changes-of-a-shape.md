# OQ348 — Does a shape list the named changes its records can go through?

**Status:** opened 2026-12-31 from a chat about how Velle describes mutations. Needs Dave's decision: D1, D2, and D3 await him, and need a good example first (Dave's note in §1). Not designed. The work items in §5 supply the evidence for the decisions.

**In plain terms:** today a rule says both when something happens and exactly which values are overwritten. To learn how a ticket can change, a reader has to search every rule. This OQ asks whether the description of a ticket should list the ways a ticket can change, and whether saying what each change means lets the compiler catch more mistakes.

**See:** Reference §12 (assignment and deletion, the statements a rule uses today) · Reference §8, "Frozen fields" (the nearest thing Velle has to a limit on a change) · `checks.md` V5 (a rule touches a record that it may not touch), V10 (constraints and the rules beside them), and V1 and V23 (two changes of one record at one commit) · OQ345 in `working-docs/QUESTIONS.md`, whose D1 overlaps with `once` in D2 below

---

## 1. What Dave has said

These are Dave's directions from the chat of 2026-12-31. Everything else in this file is the session's proposal.

- **Dave's note, 2026-12-31, after reading this file:** "I don't think this line of thought gains much - changes in velle feel ok for now, and this needs a good example of where the current syntax gets confusing and makes something ambiguous."
- Velle handles mutations in an awkward way that is difficult to reason about. A better description should improve readability and understanding, and let the validator handle mutations more explicitly.
- The principle he is trying in another project is that "mutations to system state are always done through a set of model mutations for a given act". The changes are effectively create, update, and delete. A rule maps a condition to a mutation.
- A rule must still be able to react to a condition that an earlier rule brought about.
- He sees no large benefit in adding up the changes of a whole act across its rules. The runtime is a black box that applications do not use.
- Changes exist to serve the readability of the spec and reasoning about the spec, and not to help the runtime. The question is whether changes can be built so that they help the validator understand what is valid.

## 2. What runs today

A rule body creates records, assigns fields, and deletes records. The shape says nothing about which rules do so. In `examples/membership/membership.velle`, the limit on reassigning a closed ticket is written in three places: `frozen` on `ClosedTicket`, `never (AssignTicket where ticket is ClosedTicket)`, and the condition of `ApplicableAssignment`.

This spec is a shortened version of that example:

```
act Agent {
    name: text
}

act Ticket {
    subject: text
    closed: boolean initially false
    assignee: one Agent?
}

shape ClosedTicket = Ticket where closed {
    frozen assignee                            -- no rule may write assignee while the ticket is closed
}

transient act AssignTicket {
    ticket: one Ticket
    agent: one Agent
}

never (AssignTicket where ticket is ClosedTicket)   -- turns the act away

rule ApplyAssignment when AssignTicket {
    ticket.assignee = agent
}

transient act CloseTicket {
    ticket: one Ticket
}

rule ApplyClose when CloseTicket {
    ticket.closed = true
}
```

The session compiled the spec and two variations at commit 94403821. The results are not yet pinned by survey files, which is the first work item.

| Variation | What the compiler says |
|---|---|
| The spec as written | The compiler accepts the spec with no message. |
| The `never` is removed | The compiler refuses the spec under V5, and lists three acts that lead to a write on a closed ticket. |
| `ApplyClose` writes `closed = false` by mistake | The compiler accepts the spec with no message. |

Two things follow.

- **Velle can already prove a limit on a write.** `frozen` states the limit, and V5 proves that every rule respects the limit. A limit written on a change would mostly be a clearer place to state the same thing.
- **Velle cannot catch a write that does the wrong thing.** Nothing in the spec says what `ApplyClose` is meant to achieve, so there is nothing to compare the write with.

## 3. What to decide

The Velle below marked as a sketch does not compile today.

### D1. A shape lists its changes, and a rule applies a change instead of writing fields

Does a shape list every way a stored record of the shape can change, so that a rule can only apply one of those changes?

**This removes something that works today.** A rule could no longer assign a field or write `delete` directly. By the session's count, that affects about 39 assignments and 10 deletes in ten of the specs under `examples/`. Creating a record with `Ticket from { ... }` would stay as it is.

```
-- a sketch; Agent, AssignTicket, and CloseTicket are declared as in §2
act Ticket {
    subject: text
    closed: boolean initially false
    assignee: one Agent?
} changes {                                    -- the only ways a stored Ticket can change
    Assign { agent: one Agent } {              -- the value this change needs
        assignee = agent
    }
    Close {
        closed = true
    }
}                                              -- no delete is listed, so no rule can delete a Ticket

rule ApplyAssignment when AssignTicket {
    Assign ticket { agent: agent }             -- the rule picks a change and the record it applies to
}

rule ApplyClose when CloseTicket {
    Close ticket
}
```

The recommendation is to do this only if D2 is also decided yes. The compiler already sees every write in every rule, so a name by itself helps the reader and proves nothing new.

**If we do it**
- Pro: a reader learns how a ticket can change from the ticket itself.
- Pro: a shape with no listed changes is permanent once recorded. A write that nobody declared cannot be expressed, which follows the principle that a design in which a wrong state cannot be represented beats one in which the state is checked.
- Con: a simple edit needs three names: the act, the rule, and the change.
- Con: a change that touches two shapes, such as `ApplyHandOver` in `examples/moderation/moderation.velle`, is split into one change on each shape.
- Con: Reference §12 says that a shape body cannot assign. That rule would need a new statement.

**If we don't**
- Pro: nothing is removed, and a simple edit stays short.
- Con: a reader must still search the rules to learn how a record changes.

#### Proposed changes

- The grammar gains a list of changes on a `shape` and on an `act`, and a statement in a rule body that applies a change.
- The compiler refuses an assignment or a `delete` written directly in a rule body.
- Reference §12 is rewritten around changes, and every example that assigns or deletes is rewritten.

### D2. A change states what is true before, what is true after, and whether the change may meet itself

Can a change state `from`, `to`, and `once`, and does the compiler check each of them?

```
-- a sketch
act Order {
    customerName: text
}

shape OrderItem {
    order: one Order
    quantity: integer
    shipped: boolean initially false
} changes {
    SetQuantity { newQuantity: integer }
        from not shipped                       -- true of the item before the change
        once                                   -- one act sets an item's quantity at most once
    {
        quantity = newQuantity
    }
    Ship
        from not shipped
        to shipped                             -- true of the item after the change
    {
        shipped = true
    }
}
```

| Statement | What the compiler checks | What is new |
|---|---|---|
| `from` | Every rule applies the change only to records that meet the condition. | Little. V5 proves this today for a `frozen` field. The limit moves beside the write. |
| `to` | The writes of the change lead to the stated result. | The check is new. The mistaken `ApplyClose` in §2 would be refused. |
| `once` | No act applies the change twice to one record. | The statement is new. One word could replace the counting `never` of OQ345 D1, which Dave called verbose and awkward. |

The recommendation is yes, with `to` and `once` as the main reasons. Each of the three would be optional.

**If we do it**
- Pro: the compiler can compare what the author meant with what the author wrote.
- Pro: a limit is read beside the change that the limit governs.
- Con: for a simple write, `to shipped` repeats `shipped = true`. An author may copy the mistake into both.
- Con: `from` and `frozen` would be two ways to state one limit. The wiki must say when to use each, or one of them must go.
- Con: the prover must still find out whether two parts of an act name one record. `once` only says that the overlap is wrong.

**If we don't**
- Pro: the language stays smaller, and `frozen` stays the one way to limit a write.
- Con: a write that does the wrong thing still compiles with no message.

Statements about a change would not help with when a rule fires again (OQ334), since that depends on the rule's condition and its schedule. They would also not make an expression that the prover cannot follow any easier to prove.

#### Proposed changes

- The grammar gains `from`, `to`, and `once` on a change.
- `wiki/Normative/checks.md` gains a check for each of the three.

### D3. The compiler refuses a rule that may apply a change to a record outside the change's `from`

Does the compiler refuse the spec when a rule that an act sets off can apply a change to a record that does not meet the change's `from`?

The alternative is that the spec compiles, and the running system turns the act away. Velle does both today. V5 refuses the spec when a rule can write a `frozen` field, and V10 accepts a rule that can break a `never` over stored records, because the act is turned away. In both options, a rule that fires on a schedule or `after commit` is refused, because there is no act to turn away.

In the spec of §2, with `from not closed` on `Assign` in place of `frozen assignee`, refusing the spec means that the author keeps the `never` on `AssignTicket` or puts the condition on `ApplyAssignment`.

The recommendation is to refuse the spec, as V5 does.

**If the compiler refuses the spec**
- Pro: the author chooses between turning the act away and recording a finding, which is a stated design principle.
- Pro: other checks can rely on `from`, because the compiler has proved the condition.
- Con: the limit is still written twice, once on the change and once on the act or the rule.
- Con: where the prover cannot tell, the author gets a notice and not an answer.

**If the running system turns the act away**
- Pro: the limit is written once.
- Con: an author who says nothing has chosen a refusal without knowing so.
- Con: a limit several rules away can turn an act away for a reason that the person who sent the act does not recognise.

#### Proposed changes

- `wiki/Normative/checks.md` states the check of `from` beside V5, with the same answers: an error with steps, or a notice.

## 4. The build

This section is written once the decisions are made.

## 5. Work items

- [ ] Write the spec of §2 and its two variations as survey files, so that the table in §2 is pinned.
- [ ] Rewrite the ticket section of `examples/membership/membership.velle` with changes, and compare what a reader must read and what the compiler must prove in each version.
- [ ] Do the same for the bulk change of an order in `working-docs/examples/survey/80-act-parts-change-twice-accepted.velle`.
- [ ] Rewrite `ApplyHandOver` from `examples/moderation/moderation.velle`, to see how a change that touches two shapes reads.
- [ ] Find a mistaken write in each example that assigns a field, and record which mistakes the compiler misses today and `to` would catch.
- [ ] Find out whether a limit proved by `from` lets the compiler prove anything that `frozen` does not.
