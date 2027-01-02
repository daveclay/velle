# OQ348 — Can a spec say what a rule is meant to change, so that the compiler catches a rule that changes the wrong thing?

**Status:** opened 2026-12-31 from a chat about how Velle describes changes to stored records. Rewritten 2027-01-02. Needs Dave's decision: D1 awaits him.

**In plain terms:** a rule meant to close a ticket can leave the ticket open by mistake, and the compiler says nothing. Nothing in the spec says what the rule was supposed to achieve.

**See:** Reference §12 (how a rule assigns a field and deletes a record) · Reference §8, "Frozen fields" · `checks.md` V5 (a rule writes a field that is frozen) · `examples/membership/membership.velle`, the shape `ClosedTicket` and the rule `ApplyAssignment`

---

## 1. What Dave has said

- 2026-12-31: changes to stored records are hard to reason about in Velle. A better description should make the spec easier to read and help the validator understand what is valid. The description is not there to help the runtime.
- 2026-12-31: a rule must still be able to react to a condition that an earlier rule brought about.
- 2026-12-31, after reading the first version of this file: "I don't think this line of thought gains much - changes in velle feel ok for now, and this needs a good example of where the current syntax gets confusing and makes something ambiguous."
- 2027-01-02: "named changes" is not a concept in Velle, and records do not go through shapes. The proposals built on that idea are removed from this file.

## 2. What runs today

An act arrives, and a rule whose condition is met creates, assigns, or deletes stored records. This spec is a shortened version of the tickets in `examples/membership/membership.velle`:

```
shape Agent as act {
    name: text
}

shape Ticket as act {                          -- a stored record, created from outside
    subject: text
    closed: boolean initially false
    assignee: one Agent?
}

shape ClosedTicket = Ticket where closed {     -- the tickets that are closed
    frozen assignee                            -- no rule may assign the assignee of a closed ticket
}

act AssignTicket {                             -- never stored
    ticket: one Ticket
    agent: one Agent
}

never (AssignTicket where ticket is ClosedTicket)   -- turns the act away

rule ApplyAssignment when AssignTicket {
    ticket.assignee = agent
}

act CloseTicket {                              -- never stored
    ticket: one Ticket
}

rule ApplyClose when CloseTicket {
    ticket.closed = true
}
```

The spec and two variations were compiled on 2027-01-02. No checked-in file holds these results yet (§3).

| Spec | What the compiler says |
|---|---|
| As written | The compiler accepts the spec. |
| Without the `never` | The compiler refuses the spec under V5 (a rule writes a field that is frozen), and lists the acts that lead `ApplyAssignment` to assign a closed ticket. |
| `ApplyClose` assigns `ticket.closed = false` by mistake | The compiler accepts the spec. |

- **Velle can already say what a rule may not change.** The author writes `frozen`, and the compiler proves that every rule respects `frozen`.
- **Velle has no way to say what a rule must achieve.** In the third spec, a `CloseTicket` act is accepted and the ticket stays open. The compiler has nothing to compare the assignment with.

The third spec contains a mistake, but the spec is not ambiguous. The spec says clearly that the ticket is not closed. So this is not yet the example that Dave asked for.

### D1. This OQ is closed until a real spec shows the problem

Do we close this OQ now, and open a new one if a spec turns up whose assignments or deletes are confusing or ambiguous?

The recommendation is yes. The only gap found so far is the mistaken assignment above, and a statement of what the rule must achieve would mostly repeat the assignment: "the ticket is closed afterwards" beside `ticket.closed = true`.

**If we close this OQ**
- Pro: the language stays as small as it is, and no working spec changes.
- Pro: a later design starts from a real example, not from an idea looking for a use.
- Con: a rule that assigns the wrong value still compiles with no message. The author finds the mistake only by running the spec.

**If we keep this OQ open**
- Pro: the gap stays listed where Dave will see the gap again.
- Con: somebody has to go looking for the example, and the search may find nothing.

**Decided:**

## 3. Work items

These are done only if D1 keeps the OQ open.

- [ ] Search the specs under `examples/` for a rule whose assignment or delete is confusing or ambiguous to read, and add the rule to §2.
- [ ] Write the spec of §2 and its two variations as survey files, so that checked-in files hold the results in the table.
