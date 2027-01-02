# OQ334 — When a record enters a rule's condition again, should the rule fire again?

**Status:** opened 2026-12-18 from a chat about Reference §11, "When a rule fires again". Brought up to date on 2027-01-02, after OQ60 and OQ333. Needs Dave's decision: D1 to D5 await him.

**In plain terms:** A rule reacts when something becomes true, such as "the invoice is overdue". When the invoice stops being overdue and then becomes overdue again, the system sometimes reacts a second time and sometimes does not. Which one happens depends on details the business never chose, such as whether the rule runs at once or on a daily timer. This OQ decides what "react once" means, so that later decisions do not contradict each other.

**See:** Reference §11, "When a rule fires again", for what Velle does today, case by case. Reference §18, "Once per what", for the guards that decide what "once" means. Reference §20, "Counting and timing the episodes", for the episode pattern. `checks.md` V2, V16, V25, V38, and A4, the checks that refuse or warn about a second firing. OQ60 in the settled table of `working-docs/QUESTIONS.md`, which decided that an `act` is never stored. OQ335, whose list of the prover's findings leaves the endless loop to D4.

---

## 1. What runs today

A rule's condition is a refinement, such as `Delinquent = Member where balance < 0`. Velle gives the word "when" two different meanings, and the trigger decides which one applies.

- **A rule `on commit` reacts to a change.** The rule fires for a record at the commit where the record *enters* the condition: the record was not a member before the commit and is one after the commit. The rule fires again only if the record leaves and later enters again.
- **A rule on a schedule looks at the state.** At each tick the rule fires for every record that is a member at that moment, whether or not anything changed. An author who wants the rule to fire once writes a guard: a part of the condition that the body makes false, such as `not exists (Reminder where invoice == this)`.
- **A rule `after commit` with a backup schedule** uses both meanings. The rule reacts at the change, and the schedule catches any firing that was lost between the two transactions. Diagnostic V4 requires a guard on such a rule, and the guard makes the two meanings agree.

Every claim below is pinned by a test.

- `compiler/src/test/kotlin/velle/rules/RuleFiresAgainTest.kt` (on `main`) pins each case in Reference §11: a body that changes its own record does not fire the rule again, re-entry fires the rule again, a chain of rules fires each rule once, a scheduled rule with no guard fires at every tick, a guarded scheduled rule fires once, and the refusals V2 and V16.
- `compiler/src/test/kotlin/velle/rules/ReEntryProbeTest.kt` (on the branch `oq334`) pins two cases for this OQ. The first case is that re-entry fires a rule `on commit` again, but does not fire a guarded rule on a schedule again. The second case is that a record that leaves and enters again *while one act is handled* fires the rule twice.

### Where the current choices pull against each other

**Tension 1. The trigger changes how many times a rule fires.** Take one invoice that goes unpaid, is paid, and then has the payment reversed. A rule `on commit` over `Outstanding` fires twice, once for each entry. A guarded rule `on Daily` over the same condition fires once, because the first `Reminder` still exists and the guard stays false. `ReEntryProbeTest`, "on re-entry the rule on commit fires again and the guarded rule on a schedule does not", shows both rules side by side. Reference §11 says the header says nothing about the rule's meaning, but in practice the header decides whether the second episode is noticed.

This matters most when an author is *forced* to change the trigger. A rule that makes an outside call, such as sending an email, must run `after commit` with a guard and a backup schedule (V4). Moving a rule from `on commit` to `after commit, Hourly` with the usual guard quietly changes the rule from once per episode to once per record, ever.

**Tension 2. Entry is counted at each commit while one act is handled.** While one act is handled, a cascade of rules can take a record out of a condition and put the record back. The rule over that condition then fires twice for one act. `ReEntryProbeTest`, "a record that leaves and re-enters within one transaction fires the rule twice", shows one `Account` committed with a balance of -5 getting two `DelinquencyFlag` records. V38 refuses this only when a `never` would be broken. A product owner who compares the state before the act and after the act sees one delinquent account and no second event.

**Tension 3. The only record of "already handled" is the guard's data.** Velle keeps no hidden list of firings (Reference §18). So the shape of the guard is the only place the author says whether "once" means once per record or once per episode. Nothing in the header says which one the author meant, and the compiler cannot tell an author who wanted once per record ever from an author who forgot about the second episode.

**Tension 4. Some rules generate their own triggers.** A rule's body can create a new record that meets the rule's own condition, as `FollowUp` does in Reference §11. Velle has no loop, so a rule like this *is* a loop, and the loop stops only because of what the data says. Today V16 refuses some of these rules (`Copy`), accepts some that never end (`FollowUp`, stopped by the runtime at a depth of 500), and refuses some that do end (the `Reply` and `ReReply` example). The fix to V16 belongs to Dave's separate validator project and is not built here. D4 decides what that validator should accept.

**Tension 5. A rule over a stored record that an outsider creates can fire more than once for the record.** An `act` is never stored since OQ60, so a rule over an `act` fires once and the question cannot come up. A `shape X as act` is stored, and a refinement of a stored record is worked out again whenever the data that the refinement reads changes. So the record can leave the refinement and come back (A4; `examples/partition-drift/partition_drift.velle`). A4 only warns.

**Tension 6. Re-entry caused by a delete is refused as a special case.** V25 refuses a delete of the record a guard waits for, because the delete would fire the guarded rule again. That rule follows from "record the reversal as data", but V25 settles one way a record can enter again, not the question in general.

## 2. What to decide

### D1. Does a rule fire at most once for a record while one act is handled?

The question: when a cascade while one act is handled takes a record out of a rule's condition and puts the record back, should the rule fire a second time?

The case, from `ReEntryProbeTest.kt`, "a record that leaves and re-enters within one transaction fires the rule twice":

```
shape Account as act {                                   -- a stored record
    balance: decimal                            -- the committer supplies the balance
    recharged: boolean initially false          -- set once by Recharge
}

shape DelinquencyFlag {                         -- one record per firing of Flag
    account: one Account
}

shape Delinquent = Account where balance < 0    -- the condition Flag and Forgive watch
shape Zeroed = Account where balance == 0       -- the condition Recharge watches

rule Forgive when Delinquent {                  -- fires at entry into Delinquent
    balance = 0                                 -- takes the account out of Delinquent
}

rule Recharge when (Zeroed where not recharged) {   -- fires at entry into Zeroed, once
    balance = -1                                -- puts the account back into Delinquent
    recharged = true                            -- takes the account out of this condition
}

rule Flag when Delinquent {                     -- fires at each entry into Delinquent
    DelinquencyFlag from { account: this }      -- today: two flags from one act
}
```

The options:

- **A. Keep today's rule.** Each entry at each commit is an occurrence, so `Flag` fires twice.
- **B. Count only the net change that the act made.** A rule fires for a record when the record is in the condition once the act has been handled and was not in the condition at the start. `Flag` fires once.
- **C. Fire at most once per rule and record while one act is handled.** The first entry fires the rule. A later entry of the same record into the same rule's condition, while the same act is handled, does not. `Flag` fires once.

Recommendation: C. Option B breaks every rule over an `act`, because an `act` is gone once the act has been handled and would never count as entered. Option C keeps every cascade working, because each record still fires each rule at the moment the record first enters.

**If we do C**
- Pro: an act becomes one occurrence, which is what a product owner sees. This leans on the principle that the state changes only when something external happens: one act is one external event.
- Pro: the class of mistakes V38 catches cannot be written at all. A design in which a wrong state cannot be represented beats one in which the wrong state is checked.
- Con: a spec that really means two occurrences while one act is handled can no longer say so. No example under `examples/` does this today, but the search has to be run before the build.
- Con: the runtime must remember, while one act is handled, which rule fired for which record. That memory is gone once the act has been handled, so the memory is not the hidden list of firings that Reference §18 rules out.

**If we don't**
- Pro: the rule stays simple: one entry, one firing.
- Con: V38 stays, and so does every future check of the same kind. The count of firings keeps depending on how rules happen to cascade.

#### Proposed changes

- `compiler/src/main/kotlin/velle/CommitProcessor.kt`: a firing is skipped when the same rule already fired for the same record in the current transaction.
- `wiki/Normative/evaluation.md`, "Processing one commit": step 5 states the once-per-transaction rule.
- `wiki/Reference/Reference-11-rule-when-on.md`, "When a rule fires again": the out-and-back case moves from refused to "fires once".
- `wiki/Normative/checks.md` V38, and the four `compiler/src/test/resources/diagnostics/V38-*.velle` specs: removed, or narrowed to whatever case remains. This is a removal of a check, not of a spelling.
- `ReEntryProbeTest.kt`: the second test is changed to expect one flag.

### D2. Should a rule on a schedule keep meaning "look at the state", so that the trigger can change how many times the rule fires?

The question: should a rule on a schedule keep firing for every current member at each tick, with "once" written as a guard, as today?

The case, from `ReEntryProbeTest.kt`, "on re-entry the rule on commit fires again and the guarded rule on a schedule does not":

```
shape Invoice as act {
    due: Date
    paid: boolean initially false
}

act Payment { invoice: one Invoice }            -- sets paid to true
act Reversal { invoice: one Invoice }           -- sets paid back to false

shape Notice { invoice: one Invoice }           -- one per firing of NoticeOnEntry
shape Reminder { invoice: one Invoice }         -- one per firing of RemindOnSchedule

shape Outstanding = Invoice where not paid      -- both rules watch this condition

rule RecordPayment when Payment { invoice.paid = true }
rule ReversePayment when Reversal { invoice.paid = false }

rule NoticeOnEntry when Outstanding {           -- reacts to each entry: two notices
    Notice from { invoice: this }
}

rule RemindOnSchedule when (Outstanding where not exists (Reminder where invoice == this)) on Daily {
    Reminder from { invoice: this }             -- the guard reads "any reminder, ever": one reminder
}
```

The options:

- **A. Keep today's rule.** A schedule looks at the state, and the guard decides what "once" means.
- **B. A schedule only notices change that no commit makes, such as time passing.** A scheduled rule would then fire at entry, like a rule `on commit`, and the tick would only find entries caused by `today` moving. A backup schedule could not find a firing that was lost between two transactions, because an entry is not stored anywhere (Reference §11). Velle would have to keep a record of entries or firings that the spec does not declare.

Recommendation: A. Option B needs hidden memory, which goes against Reference §18 ("Velle keeps no hidden list of firings") and against the principle that what lasts is what the rules record. The cost of option A is Tension 1, which D3 takes up.

**If we keep A**
- Pro: everything the system remembers is data the author declared and can read.
- Pro: the backup schedule keeps working as the cure for a firing lost between two transactions.
- Con: the same condition under two triggers can fire a different number of times. D3 decides how the author sees that difference.

**If we do B**
- Pro: the header goes back to saying only how a change is noticed, and never what the rule means.
- Con: Velle keeps state that no rule records, and that state has to be stored, moved between stores, and explained.
- Con: every guard in `examples/` and in Reference §18 changes meaning.

#### Proposed changes

- `wiki/Reference/Reference-11-rule-when-on.md`, "The header": the sentence that says the header says nothing about the rule's meaning is reworded, because the trigger does decide whether the rule looks at a change or at the state.

### D3. Should the compiler warn when a guarded rule will not notice a record's second episode?

The question: when a guarded rule's record can leave the condition and come back while the guard's evidence stays, should the compiler advise the author that the rule fires once per record, ever, and not once per episode?

The case is `RemindOnSchedule` in D2. After the reversal, the invoice is outstanding again, but the `Reminder` from the first episode still exists, so the invoice never gets a second reminder. An author may want exactly that ("remind each invoice once"). Another author may have moved the rule from `on commit` to `after commit, Hourly` because the rule sends an email, and never meant to drop the second episode.

The options:

- **A. No warning.** The guard's shape is the only statement of intent, as today.
- **B. An advisory, silenced by an explicit spelling.** The compiler finds a guarded rule whose record can leave the rest of the condition and enter again while the guard's evidence stays. The advice says that the rule will not fire for the second episode, and shows both fixes: a guard tied to the episode (Reference §20, "Counting and timing the episodes"), or the spelling that says "once ever" on purpose.
- **C. An error.** Every guarded rule must say whether the rule fires once per record or once per episode.

Recommendation: B. The meaning of the spec is defined, but the author may not have intended that meaning, which is the case for an advisory under Dave's principle. The spelling that silences the advisory is part of this decision. A candidate is to let the guard name the episode, or to state "ever" in the guard's own filter, such as `not exists (Reminder where invoice == this)` written as a refinement named `EverReminded`. The spelling needs to be settled before the build.

**If we do B**
- Pro: the change from `on commit` to `after commit` stops changing the meaning of a rule without anyone noticing.
- Con: the compiler must work out whether a record can leave the rest of the condition and come back. The prover would have to answer that question.
- Con: an author who meant "once ever" has to write a spelling that says so.

**If we don't**
- Pro: no new check and no new spelling.
- Con: Tension 1 stays. The second episode is lost without a word, and only a test or a production incident shows that.

#### Proposed changes

- `wiki/Normative/checks.md`: a new A-series advisory, with its test.
- `wiki/Reference/Reference-18-Run-once-guards.md`, "Once per what": the advisory and the spelling that silences the advisory.
- `wiki/Reference/Reference-11-rule-when-on.md`, "When a rule fires again": the scheduled-rule example gains a sentence about the second episode.

### D4. May a rule's output make the same rule fire again, for a new record?

The question: should Velle accept a rule, or a loop of rules, that keeps creating new records which meet the rule's own condition?

The case, from `RuleFiresAgainTest.kt`, "a loop that keeps creating new records is stopped and nothing it wrote is kept":

```
shape Task as act {
    title: text
    previous: one Task?                         -- the task this one follows
}

shape LastTask = Task where not exists (Task where previous == this)   -- no task follows this one yet

rule FollowUp when LastTask {                   -- fires for the newest task
    Task from { title: "follow up", previous: this }   -- the new task is itself a LastTask
}
```

A business does want things that come one after another, such as a subscription period followed by the next period. Today the only ways to spell that are a loop like `FollowUp`, or a rule on a schedule that creates the next record when time reaches the record.

The options:

- **A. Refuse every loop through new records.** Things that come one after another are created on a schedule, one per tick, so time ends the loop. The validator refuses `FollowUp`, which today passes V16.
- **B. Accept a loop when the validator can prove the loop ends.** The validator needs a quantity that each turn of the loop makes smaller, such as the days left in a contract. The prover cannot do that proof today.

Recommendation: A. The loop in option A is driven by something external, a tick, which fits the principle that the state changes only when something external happens. Option A also matches what V16 already does for the `Reply` and `ReReply` example, which the compiler refuses although the data would end the loop.

**If we do A**
- Pro: no spec can loop without end while one act is handled, and the limit of 500 nested commits stops being something an author could reach.
- Con: a series that should be created all at once, such as the twelve monthly periods of a yearly plan, needs another spelling. Creating twelve records with `for each` over a list (Reference §14) may serve. This needs checking against `examples/` before the build.

**If we do B**
- Pro: an author can say "keep going until the end date" in one rule.
- Con: the validator must prove that a loop ends, which is a harder question than any the validator asks today. A loop the validator cannot prove is refused, so authors meet refusals that are hard to explain.

#### Proposed changes

- `compiler/` and `prover/`, check V16 (rules that set each other off without end): the compiler refuses a loop through new records. The prover already finds such a loop (`prover/src/test/kotlin/velle/prover/tableau/CreatesIntoTest.kt`, "9 the endless follow-up example still creates into its own condition"), and no check uses the finding yet. OQ335 lists the finding and leaves the decision here.
- `wiki/Reference/Reference-11-rule-when-on.md`, "When a rule fires again": the last example moves from "stopped while the system runs" to refused.
- `wiki/Reference/Reference-17-Schedule-triggers.md`: an example of a series created one record per tick.

### D5. May a rule over a stored record that an outsider creates fire again when the record drifts back into the condition?

Should a rule over a refinement of a `shape X as act` fire again when the record leaves the refinement and later comes back?

The case is `examples/partition-drift/partition_drift.velle`, where a record that was applied long ago drifts to the refused side when its invoice is later issued.

OQ60 made this question smaller. An author who wants the decision made once writes `act`, which is never stored and is decided when the act arrives. Only a `shape X as act` can drift.

The options:

- **A. Keep today's rule.** The rule fires each time the record enters, and A4 warns.
- **B. Decide the refinement once for firing, when the record is created.** A read would still show where the record stands now.

The recommendation is A. The author now has a plain way to ask for "once", and option B would make a refinement mean one thing to a read and another thing to a rule.

**If we keep A**
- Pro: a refinement has one meaning, for reading and for firing.
- Con: a rule over such a record can fire again years later, and the author depends on reading A4.

**If we do B**
- Pro: a rule reacts once per record, whatever happens later.
- Con: what a read shows and what a rule reacted to can disagree.

#### Proposed changes

- `wiki/Reference/Reference-11-rule-when-on.md`: where the page says how often a rule on an act fires, the page says the same of a `shape X as act` only for the record's creation, with a link to A4.

## 3. The build

Written once every decision above is decided.

## 4. Work items

- [ ] Search `examples/` for a spec that means two occurrences of one record while one act is handled, before D1 is built.
- [ ] Search `examples/` for a series created by a loop through new records, before D4 is decided.
