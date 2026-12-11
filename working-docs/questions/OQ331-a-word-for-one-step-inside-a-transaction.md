# OQ331 — Which word names handing a finished transaction to the store, so that "commit" means only one step inside a transaction?

**Status:** opened 2026-12-10 from a chat with Dave about when prohibitions are checked. D1 decided 2026-12-11. Needs Dave's decision: D2, D3, and D4 await him.

**In plain terms:** Velle uses the word "commit" for two different things. One is each small step while the system handles a request, which nothing saves yet. The other is the end of the request, when the finished result is handed to the store to keep. "Commit" stays the word for the small steps, and the end gets a word of its own.

**See:** `wiki/Normative/GLOSSARY.md`, the entries "commit" and "transaction" (OQ329), which define both meanings today; Reference §4, "Where commits come from", which defines the step; Reference §11, "Transactions and `after commit`", which defines the transaction; `wiki/Normative/evaluation.md`, line 44 (step 7) and line 133 (guarantee U2), which describe handing the transaction to the store; `wiki/Guides/Act-API.md`, `wiki/Guides/Store-API.md`, and `wiki/Guides/Serving-a-system.md`, which name the generated `commit` function, `CommitCallback`, and `afterCommit`; `examples/membership/membership.velle`, the rules `CountVisit` and `ApplyDeposit`, which use both keywords.

---

## 1. What runs today

The wiki calls each of the following a commit: an act landing, the body of one rule firing, and a tick of a schedule. Each of these steps has a state before and a state after. A rule fires for a record that enters or leaves the rule's condition between the two. None of these steps saves anything.

At the end of a transaction, the runtime does the following, in this order (`wiki/Normative/evaluation.md`, lines 24 to 46):

1. The rules finish running, and the state settles.
2. The runtime checks the constraints over the settled state.
3. The runtime hands everything the transaction did to the store as one payload. The store keeps all of the payload or none of the payload (guarantee U2, line 133).
4. The caller is told that the act was accepted.
5. The `after commit` rules start, each in a new transaction.

The word "commit" also names the moment in step 3, in these places:

- The keyword `after commit` in a rule's header means "after step 3" (Reference §11, line 58). Example specs spell `after commit` 15 times.
- The generated API gives each act a function named `commit`, which runs steps 1 to 4 together (`wiki/Guides/Act-API.md`, line 116). The generated output of the examples holds 292 `commit` functions, and tests and applications call `.commit(` about 812 times.
- The scenario language of the API layer and of the MCP tools names a submitted act with the key `"commit"`, as in `{ "commit": "SignUp", "with": { ... } }` (`apis/json/src/test/kotlin/velle/api/scenario/TryCommandTest.kt`, line 23).
- A store implements `CommitCallback`, which receives the payload of step 3 (`compiler/src/main/kotlin/velle/Hydration.kt`, line 342; `wiki/Guides/Store-API.md`, line 51). The payload is a `CommitSet` (`Hydration.kt`, line 213).
- `CommitResult` is what the generated `commit` function returns to the caller.
- A listener's `afterCommit` method, and the lists `afterCommitRejections` and `afterCommitFailures`, report on the rules that ran after step 3 (`wiki/Guides/Serving-a-system.md`, lines 90 and 97).

The keyword `on commit` already means the step. `on commit` in a rule's header means "at any step that can change the rule's condition, inside the same transaction." `on commit` is the default when a rule names no trigger, and a rule spells the keyword only to list a schedule beside it.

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
                                                  --   the Deposit is handed to the store, and again at each hourly tick
    member.balance = member.balance + amount      -- adds the deposit to the balance
    this.applied = true                           -- takes the deposit out of UnappliedDeposit, so the rule runs once
}
```

Both rules are in `examples/membership/membership.velle`, lines 104 to 116 and 144 to 159. The file has no `uses` line, because the spec needs no extension.

## 2. What to decide

### D1. Which word names handing a finished transaction to the store? · Decided 2026-12-11

Which meaning keeps the word "commit", and which word names the other one?

Recommendation: "commit" keeps the meaning of one step, and **save** names handing a finished transaction to the store. Reference §4 opens with "Velle has no database vocabulary" and "the only way that state ever changes is a commit", so the language already claims "commit" for the step. The database meaning appears only where Velle meets callers and stores.

Candidates for the word that names the hand-over. The word must not name a mechanism, because a store may be a database, a REST call, an event queue, or a file (`compiler/CLAUDE.md`, "The store is not a database"):

- **save**: an everyday word a product owner already knows. The word describes what the store promises, that the result lasts (guarantee U4), and not how the store keeps the result. `after save, Hourly` reads as plain English.
- **hand off**: names exactly what the runtime does and promises nothing about the store, but `after handoff, Hourly` reads awkwardly.
- **close**: the wiki already says "when the transaction closes", but a transaction also closes when the runtime rolls the transaction back, and then nothing reaches the store.

**If "commit" keeps the step**
- Pro: `on commit`, the compiler's names for the step, and most of the roughly 1,000 uses of "commit" across 49 wiki files stay as they are.
- Pro: Reference §4's claim that Velle has no database vocabulary stays true in the part of Velle that an author reads.
- Con: an engineer who knows databases expects "commit" to mean "kept for good". The glossary must say that a commit is not kept until the transaction is saved.
- Con: the public API changes (D3, D4).

**If "commit" keeps the save, and the step is renamed**
- Pro: "commit" means what the word means for a database, and the public API stays.
- Con: each of the roughly 1,000 wiki uses must be read and sorted by meaning, and the keyword `on commit` changes in 23 places.

#### Proposed changes

- `wiki/Normative/GLOSSARY.md`: the entry "commit" loses the sentence about the two other uses, and says that a commit is not kept until the transaction is saved. A new entry "save" says that saving is handing a finished transaction to the store, which keeps all of the transaction or none of the transaction.
- `wiki/Normative/evaluation.md`, step 7 and guarantee U2, and every other wiki sentence in which "commit" means the hand-over, use "save".
- `wiki/Reference/Reference-04-State-and-commits.md`, line 3: the sentence "There is no save, load, insert, or query call to write" is reworded, so that the sentence does not read against the keyword of D2.

**Decided:** "save", 2026-12-11. Dave turned the question around on 2026-12-10, after the first draft of this OQ proposed renaming the step: "maybe it's the _other_ behavior we should change the terminology on", naming the moment as "the ending of the transaction by handing off the records to the store api". On 2026-12-11 Dave added a condition for keeping "commit" for the step: "to engineers, 'commit' still means a db transaction commit, and will be the first thing they think of when they see the word. In velle, it's more like an analogy, which can be problematic if engineers don't realize 'commit' isn't what they think it is. That should be made explicit in the docs, if we keep it." The build therefore says, at each place where an engineer first meets the word, that a Velle commit is one step inside a transaction, that a commit is not a database commit, and that nothing reaches the store until the transaction is saved.

### D2. Does the keyword `after commit` become `after save`?

Should a rule's header say `after save` where today the header says `after commit`?

Recommendation: yes. After D1, `after commit` would be the one keyword in which "commit" means the hand-over.

```
rule CountVisit when Visit on commit, Hourly {          -- unchanged: fires at the step where the Visit lands
    member.visitCount = member.visitCount + 1
}

rule ApplyDeposit when UnappliedDeposit after save, Hourly {     -- was: after commit; runs once the transaction
                                                                 --   that created the Deposit is saved
    member.balance = member.balance + amount
    this.applied = true
}
```

**If we do it**
- Pro: a rule's header says in its own words whether the rule runs inside the transaction (`on commit`) or after the transaction is saved (`after save`).
- Con: every spec that spells `after commit` must change. Example specs spell the keyword 15 times. A spec written outside this repository breaks unless the compiler refuses `after commit` with a message naming `after save`.
- Con: `save` becomes a keyword. Making `save` a contextual keyword, read as a keyword only after `after`, keeps `save` free as a field name, as `by` and `with` are contextual today (`wiki/Normative/grammar.md`, line 30).

**If we don't**
- Pro: no spec changes.
- Con: `after commit` reads against the glossary. A reader who has learned that a commit is one step will read `after commit` as "after the step", which is the meaning of `on commit`.

#### Proposed changes

- `wiki/Normative/grammar.md`: the trigger rule at line 152 accepts `save` after `after`; the keyword list at line 30 gains `save` as a contextual keyword; line 155 is reworded.
- The compiler's parser accepts `after save`, and refuses `after commit` with a message naming `after save`. The message gets its spec under `compiler/src/test/resources/diagnostics/`.
- `examples/`: the 15 uses of `after commit` are respelled, and the generated output is regenerated.
- Reference §11 (the section "Transactions and `after commit`", renamed), Reference §17, Reference §18, and every other wiki page that spells the keyword show `after save`.

### D3. Does the generated `commit` function become `submit`?

Should the function the generated API gives each act be named `submit` instead of `commit`, and should the scenario language's key `"commit"` become `"submit"`?

Recommendation: yes. The function runs a whole transaction: the act's commit, every rule's commit, the constraints, and the save. Reference §4, line 13, already says that something outside the system "submits a new instance".

**If we do it**
- Pro: the word a caller writes says what the caller does, which is to hand the system a request that the system may accept or refuse.
- Con: a breaking change to the public API. The examples' generated output holds 292 `commit` functions, tests and applications call `.commit(` about 812 times, and every scenario in the API layer and the MCP tools uses the key `"commit"`. The change is mechanical.

**If we don't**
- Pro: no change to callers.
- Con: the one word every engineer calls still means the save, and the confusion D1 removes from the wiki stays in the code an engineer writes.

#### Proposed changes

- The code generator names each act's function `submit`; `wiki/Guides/Act-API.md` describes `submit`.
- The scenario language in `apis/json` and the MCP tools in `apis/mcp` read the key `"submit"`.
- Every test, example application, and seed that calls `.commit(` calls `.submit(`; the examples' output is regenerated.
- `wiki/Guides/Serving-a-system.md` and every other guide that says "commit an act" says "submit an act".

### D4. Do the store's interface and the results that mean the save take the new words?

Should the public names that mean the save, or the request as a whole, be renamed to match D1 and D3?

Recommendation: yes, with these names:

- `CommitCallback` becomes `SaveCallback`, the interface a store implements to receive a saved transaction.
- `CommitSet` becomes `SaveSet`, the payload the store receives.
- `CommitResult` becomes `SubmitResult`, what `submit` returns.
- A listener's `afterCommit` becomes `afterSave`, and `afterCommitRejections` and `afterCommitFailures` become `afterSaveRejections` and `afterSaveFailures`.

The compiler's names that mean one step keep "commit": `CommitProcessor`, `CommitKind`, `PossibleCommit`, and `firesOnCommit`.

**If we do it**
- Pro: a store implementer and a reader of the compiler meet the same two words as a reader of the wiki.
- Con: a breaking change for every store, including `stores/sql`, and a mechanical rename that other held OQs' branches will meet as merge conflicts.

**If we don't**
- Pro: no store changes.
- Con: `CommitCallback` tells a store implementer that each commit reaches the store, which is false.

#### Proposed changes

- `compiler/src/main/kotlin/velle/Hydration.kt`, `CommitResult.kt`, `CommitSetBuilder.kt`, `Envelope.kt`, and every store under `stores/`: the names above are renamed.
- `wiki/Guides/Store-API.md`, `wiki/Guides/SQL-store.md`, and `wiki/Guides/Serving-a-system.md` use the new names.

## 3. Work items

- [x] Record Dave's answer to D1.
- [ ] Say in so many words, where an engineer first meets the word "commit", that a Velle commit is one step inside a transaction and is not a database commit, and that nothing reaches the store until the transaction is saved: the glossary entry "commit"; Reference §4, the opening paragraph and "Where commits come from"; `wiki/Guides/Act-API.md`; `wiki/Guides/Store-API.md`; and `wiki/Normative/evaluation.md`, "Commits and transactions".
- [ ] Record Dave's answers to D2, D3, and D4.
- [ ] Write "The build" from the decided lists of proposed changes.
