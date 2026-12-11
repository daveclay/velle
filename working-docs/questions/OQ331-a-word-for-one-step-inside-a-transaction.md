# OQ331 — Which word names one step inside a transaction, so that "commit" means only saving a transaction?

**Status:** opened 2026-12-10 from a chat with Dave about when prohibitions are checked. Needs Dave's decision: D1, D2, and D3 await him.

**In plain terms:** Velle uses the word "commit" for two different things. One is each small step while the system handles a request, which nothing saves yet. The other is saving the whole result at the end. Velle needs a separate word for the small steps, so that "commit" means only the save.

**See:** `wiki/Normative/GLOSSARY.md`, the entries "commit" and "transaction" (OQ329), which define both meanings today; Reference §4, "Where commits come from", which defines the step; Reference §11, "Transactions and `after commit`", which defines the transaction; `wiki/Normative/grammar.md`, lines 30, 152, and 155, where `commit` is a keyword; `examples/membership/membership.velle`, the rules `CountVisit` and `ApplyDeposit`, which use both keywords.

---

## 1. What runs today

The wiki calls each of the following a commit: an act landing, the body of one rule firing, and a tick of a schedule. Each of these steps has a state before and a state after. A rule fires for a record that enters or leaves the rule's condition between the two. None of these steps saves anything. The store receives every change at once, when the whole transaction closes (`wiki/Normative/evaluation.md`, lines 24 to 46, step 7).

The word "commit" also means saving the transaction, in three places:

- The keyword `after commit` in a rule's header means "after the transaction is saved" (Reference §11, line 58).
- The generated API's `commit` function submits an act, and that call runs a whole transaction. The generated output of the examples holds 292 `commit` functions.
- In the compiler, `CommitSet` is everything a transaction hands the store, and `CommitResult` is what the caller of `commit` receives.

The keyword `on commit` uses the other meaning. `on commit` in a rule's header means "at any step that can change the rule's condition, inside the same transaction." `on commit` is the default when a rule names no trigger, and a rule spells the keyword only to list a schedule beside it.

```
act Visit {                                       -- an act: a caller submits a Visit, and the Visit is stored
    member: one Member                            -- a reference to the member who visited
    minutes: integer                              -- how long the visit lasted
}

rule CountVisit when Visit on commit, Hourly {   -- fires at the step where the Visit lands, inside that transaction,
                                                  --   and again at each hourly tick for every Visit
    member.visitCount = member.visitCount + 1     -- the body is one more step inside the same transaction
}

shape Deposit {                                   -- a stored record of money paid in
    member: one Member                            -- the member the deposit belongs to
    amount: decimal                               -- how much was paid in
    applied: boolean initially false              -- whether the balance includes this deposit yet
}

shape UnappliedDeposit = Deposit where not applied   -- a refinement: deposits not yet added to the balance

rule ApplyDeposit when UnappliedDeposit after commit, Hourly {
                                                  -- runs in a new transaction, after the transaction that created
                                                  --   the Deposit is saved, and again at each hourly tick
    member.balance = member.balance + amount      -- adds the deposit to the balance
    this.applied = true                           -- takes the deposit out of UnappliedDeposit, so the rule runs once
}
```

Both rules are in `examples/membership/membership.velle`, lines 104 to 116 and 144 to 159. The file has no `uses` line, because the spec needs no extension.

The word "commit" in some form appears about 1,000 times across 49 files of the wiki. Not every use means the step. `on commit` is spelled 23 times in 3 example specs, and `after commit` is spelled 15 times.

## 2. What to decide

### D1. Which word names one step inside a transaction?

Which word should replace "commit" for a single step inside a transaction: an act landing, one rule's body, or a tick?

Recommendation: **change**. A change has a state before and a state after, and a rule fires for a record that enters or leaves the rule's condition at a change. Reference §4 already defines the step in these words: "one change entering the state at one moment." The word also reads well as a keyword (D2): `on change, Hourly`.

Words that the recommendation rules out, and why:

- "event" conflicts with a design principle in the root `CLAUDE.md`, which says the state changes only when something external happens. Readers also know "event" from event sourcing, where an event is stored, and a step is never stored.
- "update" is already a keyword, in `timestamp on update`.
- "write" suggests the store, which is exactly the confusion to remove.
- "land" is slang by Dave's rule of 2026-11-28.

**Option A: change**

- Pro: an everyday word, and Reference §4 already uses the word for the step.
- Pro: `on change` reads as plain English in a rule's header.
- Con: "change" is also used loosely for any edit, such as a change to a field. One change may set several fields and create several records, so the glossary must say that one change is everything one act, one rule body, or one tick does at once.

**Option B: step**

- Pro: an everyday word with no meaning in Velle today, so nothing else has to be reworded to avoid a clash.
- Con: `wiki/Normative/evaluation.md` and `checks.md` call the numbered stages of the runtime's algorithm "step 5", "step 6", and so on, 12 times across the wiki. Those would have to become "stage 5" or similar.
- Con: `on step, Hourly` does not read as English.

**Option C: revision**

- Pro: precise, since each step produces a new version of the state with a before and an after.
- Con: suggests that Velle keeps old versions, and Velle keeps no history of the state.
- Con: `on revision, Hourly` reads poorly.

**If we rename the step**
- Pro: "commit" means one thing everywhere, the same thing the word means for a database: saving the transaction. A reader who knows databases reads `after commit` correctly without help.
- Pro: the question that started this OQ, whether a prohibition is checked at each step or when the transaction is saved, answers itself from the words.
- Con: about 1,000 uses of "commit" in the wiki must be read one by one to sort which meaning each has.

**If we don't**
- Pro: no rewording, and no keyword change.
- Con: the glossary must keep explaining that "commit" has two meanings, and readers will keep confusing the two, as Dave did on 2026-12-10.

#### Proposed changes

- `wiki/Normative/GLOSSARY.md`: the entry "commit" becomes the entry for the new word, and a new entry "commit" says the word means saving a transaction.
- Every wiki page: each use of "commit" that means one step is reworded to the new word.
- `wiki/Reference/Reference-04-State-and-commits.md`: the page's title and the section "Where commits come from" use the new word.

### D2. Does the keyword `on commit` become `on <the new word>`?

Should the keyword `on commit` be renamed to match D1, for example `on change`, while `after commit` keeps its name?

Recommendation: yes, rename `on commit` and keep `after commit`. After D1, `after commit` is already correct, because the keyword means "after the transaction is saved." `on commit` would be the one place left where "commit" means a step.

```
rule CountVisit when Visit on change, Hourly {          -- was: on commit, Hourly; fires at the step where the Visit lands
    member.visitCount = member.visitCount + 1
}

rule ApplyDeposit when UnappliedDeposit after commit, Hourly {   -- unchanged: runs after the transaction is saved
    member.balance = member.balance + amount
    this.applied = true
}
```

**If we do it**
- Pro: a rule's header says in its own words whether the rule runs inside the transaction (`on change`) or after the transaction is saved (`after commit`).
- Con: every spec that spells `on commit` must change. Three example specs spell the keyword 23 times. A spec written outside this repository breaks unless the compiler keeps accepting `on commit` for a while with a message that names the new spelling.
- Con: `change` becomes a reserved keyword, so no spec may name a field `change`. Making `change` a contextual keyword, read as a keyword only after `on`, avoids that, as `by` and `with` are contextual today (`wiki/Normative/grammar.md`, line 30).

**If we don't**
- Pro: no spec changes.
- Con: the keyword reads against the glossary. A reader who has learned that "commit" means saving the transaction will read `on commit` as "after saving", which is the meaning of `after commit`.

#### Proposed changes

- `wiki/Normative/grammar.md`: the trigger production at line 152 accepts the new word in place of `commit`; the keyword list at line 30 gains the word as a contextual keyword; line 155 is reworded.
- The compiler's parser accepts the new word, and refuses `on commit` with a message naming the new spelling.
- `examples/`: the 23 uses of `on commit` in 3 specs are respelled, and the generated output is regenerated.
- Reference §11 and Reference §17 show the new spelling.

### D3. Does the compiler's own code rename what means a step?

Should the compiler's Kotlin names that mean one step be renamed to the new word, while the names that mean saving a transaction keep "commit"?

Recommendation: yes. Dave's rule for Kotlin code says a variable is named for what the variable contains.

- Renamed, because these mean one step: `CommitProcessor`, `CommitKind` (106 uses), `PossibleCommit` (37 uses), `firesOnCommit`, `onCommitRules`.
- Kept, because these mean the transaction: `CommitSet`, `CommitResult`, `CommitCallback`, `afterCommitRejections`, `afterCommitFailures`, and the generated `commit` function.

**If we do it**
- Pro: a reader of the compiler meets the same two words as a reader of the wiki.
- Con: a large mechanical rename across the compiler and its tests, which other held OQs' branches will meet as merge conflicts.

**If we don't**
- Pro: no churn in the compiler.
- Con: the compiler keeps the old double meaning, and `evaluation.md` and `checks.md`, which name these classes, must explain the mismatch.

#### Proposed changes

- `compiler/src/main/kotlin/velle/CommitProcessor.kt`, `Kinds.kt`, `validation/PossibleCommits.kt`, `ConditionWatchers.kt`, and the tests that name them: the names above are renamed.

## 3. Work items

- [ ] Record Dave's answers to D1, D2, and D3.
- [ ] Write "The build" from the decided lists of proposed changes.
