# The choices left in the Z3 parity work

**Status (2026-12-18): in progress.** This note waits for the project owner's choices on items 1 to 3. Item 4 is decided. The hub of the discussion is notes/z3-parity.md, which holds the full record. This note repeats only what is needed to decide the four items that were left, and gives a recommendation for each.

All 12 steps of the plan are done. Every example under `examples/z3-parity/` that can never hold is now Contradictory, except `LowerOdd` and `RemOdd`, which stay unread on purpose. The guard question (`guardOf`) and the V38 question (`takesOwnRecordInto`) exist as typed APIs. On Velle's example specs, both agree with Velle and give no false alarm.

The examples below were run on 2026-12-18 at commit 71be9fa. Each answer that the note quotes is the answer that the code gave on that day.

## 1. Body forms that the guard question does not follow yet (follow-up 8)

**What happens today.** The guard question asks whether a rule's body takes the rule's record out of the rule's condition. The V38 question asks whether a body can take the record into some other condition. Both questions read what the body writes. When a body uses one of the forms below, the questions cannot tell what the body writes, so they answer "could not tell". Velle turns that answer into a notice, not an error, so these cases never block a compile.

**Examples.** Every rule below is guarded: the body always takes the record out of the condition, so the rule cannot fire twice for the same record. In each rule, a plain statement does the guarding, and the form that the checker does not follow is only a bystander. Even so, each rule answers "could not tell" today, with the reason shown.

A write through a link that may lead back to the record. The partner may be the account itself, so the checker cannot tell whether `partner.balance = 100` changes the balance that the condition reads. The line `flagged = true` guards the rule whatever the partner is.

```velle
act Account {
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

A creation in the short `for` form. `Reminder for this` means the same as `Reminder from { task: this }`, and the checker follows only the long form.

```velle
act Task {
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

> could not tell: the rule Remind writes inside a for each block, through a filtered left side, or names a created record with as

A delete of a record other than the rule's own record. The line `swept = true` is the guard, but any `delete` stops the checker.

```velle
act Note {
    words: text
}
act Draft {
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
act Member {
    reviewed: boolean initially false
}
act Loan {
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
act Task {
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

The last form is a condition that adds up or counts a collection that the rule adds to, for example a condition over `sum of items.price` in a rule that creates an item. The checker stops when a write changes a field that such a sum reads. No short example was run for this form.

**How much this matters.** No ported test needs these forms. No rule in Velle's example specs that V2 or V38 asks about uses them either. In a wider sweep of about 3,200 questions over Velle's example specs, about 60 answers are "could not tell" where Velle proves "cannot". So these forms leave about 60 notices that Velle would not give.

**The choice.** The forms could be added to the guard question and the V38 question only, one form per commit. That part changes no finding in the refusal checks, because the refusal checks do not use those two questions. A second, separate choice is whether the refusal checks should also follow the forms. That half is riskier, because the refusal checks would see more of each body and could report new findings, and a new finding may be a false alarm.

**Recommendation.** Add the forms to the two questions, one commit per form, and measure how many of the 60 answers each form settles. The short `for` creation looks cheapest, because the short form only spells a long creation in fewer words. Leave the refusal checks for a later decision, after the numbers are in.

## 2. A created record whose field is a conditional record (follow-up 7)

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
act Report {
    build: one Build
}
rule TellOwner when Unnoticed on Hourly {
    Notice from { about: (if note == "x" then this else none) }
}
```

When the note is "x", the new notice points at the ask, so the ask leaves `Unnoticed`. When the note is anything else, the new notice points at nothing, the ask stays in `Unnoticed`, and the rule fires again on the next hour. Velle answers "not guarded", and the example that shows the problem is an ask whose note is not "x". The checker here answers "could not tell", and the reason says that the search found no clash.

**The choice.** A fix would teach the tableau to split such a field into its two cases, as the tableau already does for conditional numbers and texts. The fix needs its own design, because a record value can lead on to other fields.

**Recommendation.** Leave this for later. The current answer is safe, because "could not tell" becomes a notice. The only cost is one ported test that answers less than Velle, and no example spec has the form.

## 3. Explaining an `or` that a spec writes (the rest of follow-up 5)

**What happens today.** When a condition can never hold, the checker explains why with a sentence. If the condition contains an `or`, the tableau closes each case of the `or` on its own, but the sentence names only the case that closed last.

**Example.**

```velle
act Order {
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

**Recommendation.** Decide whether the current sentences mislead in practice. If they do, pick a wording, and I will show it against the real explanations of the example specs before any code changes.

## 4. Does the tie between `today` and `now` assume UTC? (open question 2) — decided

**Decided on 2026-12-18.** The tie `today <= now < today + 1 day` is correct, and the tableau keeps the tie. Velle does not handle time zones yet, so every date and date-time in a system is read in one zone. That zone is usually UTC, but not when a system runs locally. An author who compares dates expects both sides to be in that one zone, so `today` is the date of `now` in the system's zone.

**Prior work.** Java's `java.time` and Kotlin's `kotlinx-datetime` both refuse to compare a date with an instant. Each type can be compared only with its own type, and the program must name a zone to move from one type to the other: `LocalDate.ofInstant(now, zone)` or `instant.toLocalDateTime(zone).date` turns an instant into a date, and `date.atStartOfDay(zone)` or `date.atStartOfDayIn(zone)` turns a date into the instant at which the date begins. Velle follows the same rule, because Velle refuses `placedOn < placedAt`. PostgreSQL does compare a `date` with a `timestamptz`: the database reads the date as midnight in the session's zone. That is the single-zone reading that this decision takes.

**The tableau assumes UTC (decided on 2026-12-18).** In a zone with daylight saving time, the day on which the clocks change lasts 23 or 25 hours, while the tableau reads `today + 1 day` as 24 hours. That difference is not the tableau's concern. The tableau proves what holds under a clear model of time, and the model is UTC, where every day lasts 24 hours. The Velle runtime must then behave as the proof assumes, and when an author compares dates, the spec must say enough for the comparison to mean one thing. Both are work for Velle's runtime and syntax, not for the tableau. The tableau does not refuse or weaken a condition because the condition might read differently on a day when the clocks change. The README should say that the tableau reads every date and date-time in UTC.
