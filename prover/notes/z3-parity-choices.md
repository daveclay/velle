# The choices left in the Z3 parity work

**Status (2026-12-19): done.** Item 2 was settled by the two rules of notes/validation-landscape.md, and notes/follow-ups.md sorts the item as esoteric and not built yet. Items 3, 4, and 5 are decided, and item 1 is decided (2026-12-18) and done for Velle's example specs (the forms that remain unfollowed are listed in follow-up 8 of the hub). The hub of the discussion is notes/z3-parity.md, which holds the full record. This note repeats only what is needed to decide the items that were left, and gives a recommendation for each.

All 12 steps of the plan are done. Every example under `examples/z3-parity/` that can never hold is now Contradictory, except `LowerOdd` and `RemOdd`, which stay unread on purpose. The guard question (`guardOf`) and the V38 question (`takesOwnRecordInto`) exist as typed APIs. On Velle's example specs, both agree with Velle and give no false alarm.

The examples below were run on 2026-12-18 at commit 71be9fa. Each answer that the note quotes is the answer that the code gave on that day.

## 1. Body forms that the guard question does not follow yet (follow-up 8) — decided, done for Velle's examples

**What happens today.** The guard question asks whether a rule's body takes the rule's record out of the rule's condition. The V38 question asks whether a body can take the record into some other condition. Both questions read what the body writes. When a body uses one of the forms below, the questions cannot tell what the body writes, so they answer "could not tell". Velle turns that answer into a notice, not an error, so these cases never block a compile.

**Examples.** Every rule below is guarded: the body always takes the record out of the condition, so the rule cannot fire twice for the same record. In each rule, a plain statement does the guarding, and the form that the checker does not follow is only a bystander. Even so, each rule answers "could not tell" today, with the reason shown.

A write through a link that may lead back to the record. The partner may be the account itself, so the checker cannot tell whether `partner.balance = 100` changes the balance that the condition reads. The line `flagged = true` guards the rule whatever the partner is.

```velle
shape Account as act {
    balance: decimal
    partner: one Account
    flagged: boolean initially false
}
shape Overdrawn = Account where balance < 0 and not flagged
rule WarnPartner when Overdrawn on Hourly {
    flagged = true
    partner.balance = 100
}
```

> could not tell: the condition reads balance of this, which may be the record this.partner that a commit of the path writes

Since the commit "Read a write through a link that may lead back in two cases", the rule above answers Guarded. The question reads the write in two cases, one where the partner is the account itself and one where the partner is another account. The line `flagged = true` takes the account out of the condition in both cases, so both close.

A creation in the short `for` form. `Reminder for this` means the same as `Reminder from { task: this }`. The checker followed only the long form on 2026-12-18 at commit 71be9fa. Since the commit "Follow a short creation in the guard question and the V38 question", both questions follow the short form, and the rule below answers Guarded.

```velle
shape Task as act {
    title: text
}
shape Reminder {
    task: one Task
}
shape Unreminded = Task where not exists Reminder for this
rule Remind when Unreminded on Hourly {
    Reminder for this
}
```

> Before the commit: could not tell: the rule Remind writes inside a for each block, through a filtered left side, or names a created record with as
>
> Now: Guarded.

A delete of a record other than the rule's own record. The line `swept = true` is the guard, but any `delete` stops the checker.

```velle
shape Note as act {
    words: text
}
shape Draft as act {
    note: one Note
    abandoned: boolean
    swept: boolean initially false
}
shape AbandonedDraft = Draft where abandoned and not swept
rule SweepNote when AbandonedDraft on Hourly {
    swept = true
    delete this.note
}
```

> could not tell: the rule SweepNote deletes records

A write through a filtered left side. The line `reviewed = true` is the guard, and the filtered write touches only loans.

```velle
shape Member as act {
    reviewed: boolean initially false
}
shape Loan as act {
    member: one Member
    overdue: boolean
    flagged: boolean initially false
}
shape Unreviewed = Member where not reviewed
rule Review when Unreviewed on Hourly {
    reviewed = true
    (this.loans where overdue).flagged = true
}
```

> could not tell: the rule Review writes inside a for each block, through a filtered left side, or names a created record with as

A `then` inside a body. The `then` splits the body into two commits, and the first commit already sets `done`.

```velle
shape Task as act {
    done: boolean initially false
}
shape Reminder {
    task: one Task
}
shape OpenTask = Task where not done
rule Close when OpenTask on Hourly {
    done = true
    then
    Reminder from { task: this }
}
```

> could not tell: the rule Close orders its writes with then

The last form is a condition that adds up or counts a collection that the rule adds to, for example a condition over `sum of items.price` in a rule that creates an item. The checker stops when a write changes a field that such a sum reads. No short example was run for this form. A related case is done: since the commit "Read the latest of a collection that a new record owns as absent", both questions read `latest(...)` over a collection that starts from the record that the rule creates (for example the responses of a new charge attempt) as absent, and a `latest` over a collection that the rule really adds to still stops the question.

**How much this matters.** No ported test needs these forms. No rule in Velle's example specs that V2 or V38 asks about uses them either. In a wider sweep of about 3,200 questions over Velle's example specs, about 60 answers are "could not tell" where Velle proves "cannot". So these forms leave about 60 notices that Velle would not give.

**The choice.** The forms could be added to the guard question and the V38 question only, one form per commit. That part changes no finding in the refusal checks, because the refusal checks do not use those two questions. A second, separate choice is whether the refusal checks should also follow the forms. That half is riskier, because the refusal checks would see more of each body and could report new findings, and a new finding may be a false alarm.

**Decided on 2026-12-18.** The project owner chose the recommendation below: the forms go into the two questions only, one form per commit, and each commit measures how many of the "could not tell" answers that Velle proves are settled. The refusal checks keep their behaviour until a later decision. The short `for` creation, the latest selection over a new record's own collection, the write through a link, and a body that leaves the condition alone are done, and no question over Velle's example specs answers "could not tell" where Velle proves "cannot" any more (see follow-up 8 in notes/z3-parity.md for the numbers and the forms that remain unfollowed).

**Recommendation.** Add the forms to the two questions, one commit per form, and measure how many of the 60 answers each form settles. The short `for` creation looks cheapest, because the short form only spells a long creation in fewer words. Leave the refusal checks for a later decision, after the numbers are in.

## 2. A created record whose field is a conditional record (follow-up 7) — recorded, not planned

**Settled on 2026-12-19 by rule 2 of notes/validation-landscape.md:** "could not tell" is an allowed notice for a check of the running system, so the item moves to "recorded but not planned" in notes/follow-ups.md.

**What happens today.** Suppose a rule's body creates a record with a field that holds either the rule's own record or nothing, depending on another field. The tableau cannot read a conditional value that is a record, so the guard question answers "could not tell".

**Example.** This is test 8 of Velle's GuardProofTest, which `GuardOfTest` ports.

```velle
shape Ask {
    note: text
}
shape Build is Ask {}
shape Removal is Ask {}
shape Notice {
    about: one Ask?
}
shape Unnoticed = Ask where not exists (Notice where about == this)
shape Report as act {
    build: one Build
}
rule TellOwner when Unnoticed on Hourly {
    Notice from { about: (if note == "x" then this else none) }
}
```

When the note is "x", the new notice points at the ask, so the ask leaves `Unnoticed`. When the note is anything else, the new notice points at nothing, the ask stays in `Unnoticed`, and the rule fires again on the next hour. Velle answers "not guarded", and the example that shows the problem is an ask whose note is not "x". The checker here answers "could not tell", and the reason says that the search found no clash.

**The choice.** A fix would teach the tableau to split such a field into its two cases, as the tableau already does for conditional numbers and texts. The fix needs its own design, because a record value can lead on to other fields.

**Whether the gap is general (asked by the project owner on 2026-12-18).** The gap is specific to the questions about a rule's body, the guard question and the V38 question. The general reasoning about conditions already reads a conditional record. A run on 2026-12-18 showed this with a derived field `selfIfX: one Ask? = if note == "x" then this else none`. The condition `note == "x" and selfIfX != this` is Contradictory, and the tableau splits the field into its two cases as the tableau does for numbers and texts. A derived field `handler: one Member? = if note == "x" then owner else backup` also reads correctly. What the questions about what a rule sets off lack is narrower: a record that the body creates, with a field that holds a conditional record, read through `exists (Notice where about == this)`. The guard question also matters only for a rule that runs after commit or on a schedule. The project owner noted that such a rule may validly keep firing for the same records, so whether "not guarded" should be an error at all is a question for Velle's V2, not for this project.

The same run found a small, separate gap: in the case where `selfIfX` is none, the condition `selfIfX is none` leaves the part `not none is some` unread, so `note == "y" and selfIfX is none` answers NoClashFound instead of Possible. The answer is safe but not precise. The hub records the gap as follow-up 10.

**Recommendation.** Leave this for later. The current answer is safe, because "could not tell" becomes a notice. The only cost is one ported test that answers less than Velle, and no example spec has the form.

## 3. Explaining an `or` that a spec writes (the rest of follow-up 5) — done

**Decided and built on 2026-12-18.** The project owner chose the second form, "None of the cases can hold:", as a list with a label for each case. The verdict keeps the sentence of the last case in `explanation`, because the reports quote that sentence, and carries the list in a new typed field `cases`. Only an `or` that the spec wrote adds a case: an `if` that the author wrote counts, while the cases of a constraint, a background fact, and a built-in function such as `abs` or `max` do not. The examples are in `examples/z3-parity/or-cases.velle`. No output of the other example specs changed. The record of the discussion follows.


**What happens today.** When a condition can never hold, the checker explains why with a sentence. If the condition contains an `or`, the tableau closes each case of the `or` on its own, but the sentence names only the case that closed last.

**Example.**

```velle
shape Order as act {
    quantity: integer
}
shape Odd = Order where quantity > 5 and (quantity < 2 or quantity < 3)
```

`--check` gives:

> Contradictory. this.quantity > 5 (from part 1) and this.quantity < 3 (from part 1) cannot both hold, because together they need this.quantity to be above 5 and below 3.

The sentence is true, but the sentence leaves out `quantity < 2`. A reader who deletes `quantity < 3` from the spec would expect the condition to become possible, and the condition would still never hold.

The background facts already got the full treatment. Before follow-up 5, `NegProduct` read "`(quantity * price) < 0` and `(quantity * price) == 0` cannot hold together". The sentence now reads: "this.quantity >= 0, this.price >= 0, and (this.quantity * this.price) < 0 cannot hold together, because the sign of a product follows from the signs of its factors."

**The choice.** A general fix would gather the reasons from every case. The wording is the hard part. Some candidates for the example above:

- "this.quantity > 5 clashes with every case of the or: with this.quantity < 2, and with this.quantity < 3."
- "this.quantity > 5 cannot hold with either this.quantity < 2 or this.quantity < 3."
- "None of the cases can hold: this.quantity > 5 and this.quantity < 2 need a quantity above 5 and below 2; this.quantity > 5 and this.quantity < 3 need a quantity above 5 and below 3."

Some cases close without a short list of reasons, and then the combined sentence would have to give up, or fall back to the current form. A fix would change many explanations across the example specs at once.

**The project owner's view (2026-12-18).** The current sentence is not wrong. The sentence is accurate, and the sentence leaves out one side of the `or`. If the author removes `quantity < 3`, the checker reports the other side on the next run. That costs the author a second pass, but the author did write two conditions that clash. The reason to name every case is to spare the author that second pass. Of the candidates, "this.quantity > 5 cannot hold with either this.quantity < 2 or this.quantity < 3" reads best for this example, but may not read well for a more complex condition. "None of the cases can hold: ..." is wordy, but may hold up better. The owner asked for an example that stresses the second form.

**A stress example for "None of the cases can hold".** In the spec below, the `or` has four cases, and each case closes for a different kind of reason: the sign of a product, two texts, two dates, and a sum.

```velle
shape Order as act {
    quantity: integer
    price: decimal
    discount: decimal
    status: text
    placedOn: Date
    shipBy: Date
}
shape Whole = Order where quantity > 5 and price >= 0 and discount <= price and shipBy >= placedOn
    and (quantity * price < 0
         or (status == "open" and status == "closed")
         or (quantity < 3 and discount > 0)
         or (shipBy < placedOn - 2 days or price + quantity < 0))
```

Today, `--check` names only the case that closed last:

> this.quantity > 5 (from part 1), this.price >= 0 (from part 1), and (this.price + this.quantity) < 0 (from part 1) cannot hold together.

Each case was also checked on its own, as a refinement of its own, and the sentences below are the ones that `--check` gave for the cases, joined by hand in the second form:

> None of the cases can hold:
> - (this.quantity * this.price) < 0: this.quantity > 5, this.price >= 0, and (this.quantity * this.price) < 0 cannot hold together, because the sign of a product follows from the signs of its factors.
> - this.status == "open" and this.status == "closed": this.status == "open" must hold, and this.status == "closed" must hold, but one value cannot be both.
> - this.quantity < 3 and this.discount > 0: this.quantity > 5 and this.quantity < 3 cannot both hold, because together they need this.quantity to be above 5 and below 3.
> - this.shipBy < (this.placedOn - 2 days): this.shipBy >= this.placedOn and this.shipBy < (this.placedOn - 2 days) cannot hold together.
> - (this.price + this.quantity) < 0: this.quantity > 5, this.price >= 0, and (this.price + this.quantity) < 0 cannot hold together.

What the example shows:

- **The second form holds up.** Each line stands alone, and a reader can fix the cases one at a time. The form needs a label for each case, which is the part of the `or` that the case took. A list reads better than one long sentence with semicolons.
- **The first form breaks.** No single part clashes with every case. The status case does not involve `quantity` at all, and the date case clashes with `shipBy >= placedOn`, not with `quantity > 5`. So "X cannot hold with either A or B" has no X to name.
- **Shared parts repeat.** `quantity > 5` and `price >= 0` appear in three of the five lines. A shorter form could name the shared parts once, but the shared parts differ from case to case, so the saving is small.
- **A nested `or` gives a fourth case two lines.** The last case is itself an `or`, so the list has five lines for four cases. A deeper nesting would need indentation or a flat list. A flat list is simpler, and the label of each line says which choice the line covers.
- **The number of cases depends on the tableau's order.** In `quantity > 5 and price >= 0 and (quantity < 2 or price < 0) and (quantity < 3 or price < -1)`, the tableau closes both cases of the first `or` before the tableau splits the second `or`. So the list would have two lines, not four. The list then follows the tableau's search, not the way the author wrote the condition. The explanation stays true, but two specs that differ only in the order of their parts could list different cases.

**Recommendation.** Decide whether the current sentences mislead in practice. If they do, pick a wording, and I will show it against the real explanations of the example specs before any code changes.

## 4. Does the tie between `today` and `now` assume UTC? (open question 2) — decided

**Decided on 2026-12-18.** The tie `today <= now < today + 1 day` is correct, and the tableau keeps the tie. Velle does not handle time zones yet, so every date and date-time in a system is read in one zone. That zone is usually UTC, but not when a system runs locally. An author who compares dates expects both sides to be in that one zone, so `today` is the date of `now` in the system's zone.

**Prior work.** Java's `java.time` and Kotlin's `kotlinx-datetime` both refuse to compare a date with an instant. Each type can be compared only with its own type, and the program must name a zone to move from one type to the other: `LocalDate.ofInstant(now, zone)` or `instant.toLocalDateTime(zone).date` turns an instant into a date, and `date.atStartOfDay(zone)` or `date.atStartOfDayIn(zone)` turns a date into the instant at which the date begins. Velle follows the same rule, because Velle refuses `placedOn < placedAt`. PostgreSQL does compare a `date` with a `timestamptz`: the database reads the date as midnight in the session's zone. That is the single-zone reading that this decision takes.

**The tableau assumes UTC (decided on 2026-12-18).** In a zone with daylight saving time, the day on which the clocks change lasts 23 or 25 hours, while the tableau reads `today + 1 day` as 24 hours. That difference is not the tableau's concern. The tableau proves what holds under a clear model of time, and the model is UTC, where every day lasts 24 hours. The Velle runtime must then behave as the proof assumes, and when an author compares dates, the spec must say enough for the comparison to mean one thing. Both are work for Velle's runtime and syntax, not for the tableau. The tableau does not refuse or weaken a condition because the condition might read differently on a day when the clocks change. The README should say that the tableau reads every date and date-time in UTC.

## 5. A loop through created records that never ends (follow-up 9) — decided

**Decided on 2026-12-18.** The project owner judged that the author of the FollowUp spec is wrong, and that the validator should refuse the spec. The question about created records is built first, as recommended below.


**What happens today.** Velle's V16 draws a graph from each rule to the conditions that the rule's body can make true. The graph may have a cycle only if some rule on the cycle "provably takes its record out of its own condition", which is V2's question. That answer says that the same record cannot fire the rule twice. The answer says nothing about a new record that the body creates. When the cycle runs through a creation, every firing makes a fresh record that fires the rule again, and the loop never ends.

**Example.** The spec is `examples/z3-parity/endless-follow-up.velle`.

```velle
shape Task as act {
    title: text
    done: boolean initially false
    previous: one Task?
}
shape OpenTask = Task where not done
rule FollowUp when OpenTask {
    done = true
    Task from { title: title, previous: this }
}
```

`FollowUp` closes its task, so the rule is guarded. The body also creates a new task, and the new task is open, so `FollowUp` fires for the new task, which creates another task, and so on. On 2026-12-18:

- Velle's validator accepted the spec, with only an advisory about contention (A5).
- At runtime, Velle stops after 500 nested commits, throws `VelleRuntimeError`, and rolls back the whole transaction. So no task can ever be created.
- Here, `guardOf("FollowUp")` answers Guarded, and that answer is right for the question that `guardOf` asks. `--refusals` reports nothing, because the spec has no constraint.
- A transaction run here from one arriving task is cut short: "the firing of FollowUp for #5 would be commit 5 of the cascade, and the bound is 4 commits".

The Velle agent also found the opposite case. Velle refuses a loop of Reply and ReReply that the data stops after one round, because V16 does not follow field values.

**What this project could add.** The tableau can answer the question that V16 is missing. The new question would be: "can a record that this rule's body creates be in this condition after the commit?" The question would sit beside `guardOf` and `takesOwnRecordInto`, and would answer "proven cannot", "can", with an example, or "could not tell". With that answer, a sound V16 would say that a rule breaks a cycle only if the rule is guarded, and no record that the rule creates can enter a condition on the cycle. For FollowUp, the answer would be "can", with the new task as the example. For the Reply and ReReply loop, the answer could be "proven cannot", if the created reply's fields keep it out of the condition, and so the spec that Velle refuses today would be accepted.

A run can also prove that a loop never ends, not just that the loop might not end. If one round of the loop leaves the new record in the same situation as the first record, the same round repeats forever. In FollowUp, the new task has the same title and is open, as the first task was. Such a repeat is a certain error, so this project's rule of reporting an error only when the error is certain is kept.

**The choice.** The graph of rules and the V16 rule itself belong to Velle, and this project does not change Velle. This project would add only the question, as a typed API, together with the run that confirms an example.

**Recommendation.** Build the question about created records first, with FollowUp and a ping-pong pair as tests, and measure the question on Velle's example specs. Then decide whether to add the check that a round repeats, which would turn a "can" into a proof that the loop never ends.
