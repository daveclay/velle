# Following the cascade

**Status: done.** The design below was built: the concrete run, the strict test for rules on a schedule, and the followed cascade. The README describes the result, and the flag `--cascade-depth` sets how far a cascade is followed. The note's opening words, "Nothing here is built yet", were true when the note was written on 2026-12-11.

This note designs the next step of `--refusals`: judging a rule by the state its whole transaction settles to, and not by the state its own write leaves. The note is a proposal for review. Nothing here is built yet.

## What is already decided

The decisions are recorded in `rules-as-facts.md`, and this design rests on them.

- A constraint is read only on the settled state at the end of a transaction. A state in the middle of the transaction may break a constraint, and the transaction still goes through when a later consequence changes the state back.
- The end state comes from the whole transaction: the input, every firing inside the transaction (siblings included), and all their consequences. A firing behind `after commit` starts a new transaction of its own and is not part of the first one.
- A rule that names a schedule is held to the strict test: one firing that can end in a forbidden state is an error. Every other rule gets the normal test: the rule is an error only when every firing ends in a forbidden state.
- Sibling firings do not interfere with each other. This project assumes so and leaves the check to a separate line of work. As a result, the order in which siblings run cannot change the end state, so the checker may pick any order.

## What the checker does today

For each rule, each constraint the rule can affect, and each write in the rule's body, the checker asks two questions of the tableau. It reads the forbidden configuration through the write. For example, after `balance = balance - amount`, the condition `balance < 0` becomes `balance - amount < 0`, written about the state before the rule ran. The first question is whether some firing ends in the forbidden configuration. The second is whether some firing avoids it.

When every firing ends in the forbidden configuration, the checker looks at the rules that the firing can set off. If none of them touches what the constraint reads, the finding is an error. If one does, the finding names that rule and stops there (`UNLESS_REPAIRED` in the code). The checker never follows what that rule does.

## The new question

**For a rule on a schedule (the strict test).** A tick fires the rule for a record that meets the rule's condition on settled books, where every constraint holds. The firing and all its consequences form the tick's transaction. The question is: can that transaction end in a forbidden state? A "yes" is an error and comes with an example. A "no" means the rule is safe.

**For any other rule (the normal test).** The rule fires somewhere inside a transaction. The question is: does every transaction in which the rule fires end in a forbidden state? A "yes" is an error. When some firing ends forbidden and some does not, the finding stays what it is today: an input refused at the end, reported neutrally.

The strict test is the easier one to build. A tick's transaction starts from settled books with the rule's own firing, so nothing came before the firing and no sibling of an earlier firing is still waiting to run. I propose building the strict test first.

## How the end state is described

The checker already reads a condition through one write. A cascade is a sequence of commits, so the checker reads the forbidden configuration back through the last commit, then through the commit before that, and so on until the condition is written about the state the first firing read. Every question remains a question about one starting state, which is the kind of question the tableau already answers.

Which consequences fire depends on the starting state, so the cascade is a tree, not a single line. At each commit, the checker lists the rules that the commit could set off (the existing `setsOff` test). For each such rule and each record that could enter the rule's condition, the tree splits into two branches:

- **The rule fires for the record.** The record meets the rule's condition after the commit and did not meet the condition before. An exit rule splits the other way around. The branch then goes on with that firing's writes, and with the rules that those writes set off in turn.
- **The rule does not fire for the record.** The branch carries the opposite condition.

Each finished path through the tree carries two parts. The first part is the condition under which exactly those firings happen. The second part is the forbidden configuration, read back through every write on the path. The two tests then become questions about paths:

- **Strict test:** is some path possible where the end state is forbidden?
- **Normal test:** is every possible path forbidden at the end? Put the other way: is no path possible where the end state is allowed?

A rule with no consequence that touches the constraint has a tree of one path, and the questions reduce to the ones the checker asks today.

## Which records a consequence fires for

evaluation.md says a commit changes membership only for the records whose condition reads what the commit changed. The first version considers three kinds of record as candidates:

- the record whose field the commit wrote;
- a record the commit created;
- a record one link away from either of those, such as the invoice of a payment the rule created, whose count of payments grew.

When a consequence could also fire for a record outside those three kinds, and that consequence touches the constraint, the checker answers "could not tell" and names the rule. One example is every order of a customer whose field a rule changed. Each firing of a rule for one record is its own commit, so one write can set off many firings. The first version does not count them.

## Siblings

**In the strict test**, the siblings are the other rules that the same commit sets off. They are part of the tree like any consequence. The order between them is fixed arbitrarily, which is safe because siblings do not interfere.

**In the normal test**, the rule fires partway through a transaction that some act started. Other firings may still be waiting to run: siblings of the rule, and siblings of the firings that led to the rule. The checker does not know which ones. The first version therefore claims an error only when no rule that could be waiting touches the constraint. When such a rule exists, the finding is "could not tell", and the finding names the rule. That is the honest form of today's `UNLESS_REPAIRED`. The name `UNLESS_REPAIRED` goes away, since the cascade is now followed and "repair" is not a Velle word.

## Termination

Velle's validator proves that every transaction ends, but this project does not rely on Velle's validation. The tree is cut at a fixed depth (four commits as a first guess). A path cut short counts as "could not tell" for the rule, and the report says where the path was cut. A cycle in the `setsOff` graph is reported the same way.

## The independent check

Every error from the strict test comes with an example: books, a record the tick fires for, and the forbidden end state. Today the evaluator checks one write against an example. The new check runs the whole transaction on the example. Starting from the example's books, the evaluator fires the rule, applies the writes, works out which rules the commit sets off, fires them, and repeats until no rule fires. The evaluator then reads every constraint on the settled state. The evaluator does all this with its own reading of conditions and without the tableau, so a disagreement between the two shows a bug in one of them. `--refusals --cross-check` would run this check on every example.

The concrete run follows evaluation.md's rules for one commit. The set of firings is fixed from each commit's before and after states. Each firing is its own commit and reads the state just before that commit lands. Siblings run depth first. `after commit` rules are left out.

## Order of work

1. **The concrete run in the evaluator.** This piece is independent of the tableau, and both tests need it for their examples. It can be checked by hand against the Reference §21 cases (`Settle` after `ApplyPayment`, the deposit that restores service) written as small specs in `examples/`.
2. **The strict test for rules on a schedule**, with the tree of consequences and the cross-check. The Velle examples have about two dozen rules that name a schedule.
3. **The normal test**, which replaces `UNLESS_REPAIRED` with a followed cascade and the treatment of waiting siblings described above.

## What I expect to go wrong

- **False alarms from books that no act can produce.** The strict test imagines books that meet the shapes and the prohibitions and nothing more. A fact that holds only because of how the rules write a field, such as billing's `largestPayment` never going below 0, is invisible to the checker. Reference §21's remedy is for the author to add the prohibition. If the examples show such alarms, the reachable-states question (question 1 in `rules-as-facts.md`) starts to matter for errors, and not only for the map.
- **Trees that grow too fast.** Each rule that could fire doubles the number of paths. The depth limit and the "could not tell" answers keep the work bounded, but some specs may end up mostly in "could not tell". The first examples will show how often that happens.
