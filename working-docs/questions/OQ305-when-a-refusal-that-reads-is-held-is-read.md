# OQ305 — When a refusal that reads `is held` is read, and what the compiler says about one that turns away every act

**Status:** opened 2026-12-04 from the costs K5, K6, and K7 of OQ295's decision D4, kept at Dave's request. Investigated 2026-12-05. Needs Dave's decision: D1 and D2 await him. OQ311, built 2026-12-06, has since overtaken D1, and sections 1 and 2 still describe the compiler of 2026-12-05. What OQ311 changed, checked 2027-01-01:

- **D1:** a `never` over an act that asks `is held` is read when the act arrives, with no exception. The runtime turns away a transaction that would leave a required reference pointing at a deleted record, with no sentence from the author. That is option D (Reference §12, "Deleting a record that others point at"; `HeldRefusalMomentTest`).
- **Finding F1:** closed by the same change (`HeldRefusalMomentTest`, "with no sentence, the same request is turned away while a second listing still points at the seller, and the rejection names that listing").
- **D2:** still open. `24-delete-and-point-at-one-rule-accepted.velle` compiles with no message and every `CloseAccount` is turned away (`HeldRecordTest`, "a rule that points a new record at the record it deletes is refused on every request").
- **Test names:** several tests quoted below were renamed or replaced in that build.

**In plain terms:** A spec can say "turn the act away while anything still points at the record it removes". That sentence is the one sentence about an act that Velle may answer after the act is handled instead of when it arrives, and which of the two happens depends on rules elsewhere in the spec. A spec can also write the sentence so that every act is turned away, and the compiler says nothing.

**See:** Reference §21, "A refusal that asks `is held` is read at the end of the transaction" (the exception as documented) · Reference §10, "Whether a record is held", and Reference §12, "Deleting a record that others point at" (what `is held` means and the hand-over) · `evaluation.md`, "The door's moment" (the two moments) · `checks.md` V24 (which spellings let a rule delete a held record), V40 (reads only prohibitions checked when the act arrives), V15 (the message the two-rule form draws) · `GLOSSARY.md`, "refusal", "door", "holds / held" · `compiler/src/main/kotlin/velle/validation/DoorSet.kt` (decides the moment) · `examples/moderation/moderation.velle`, acts `CloseAccount` and `HandOverAndClose` · OQ295 in the settled table of `working-docs/QUESTIONS.md` (decided that this refusal stays read where the transaction closes) · OQ301 in `working-docs/QUESTIONS.md` (how a product owner says "turn it away if, once handled, the books would be so"; D1's option E waits on it) · OQ164 in `working-docs/QUESTIONS.md` (the same question as D2, opened 2026-11-21)

---

## 1. What runs today

Checked on 2026-12-05 against the branch `oq305` (commit d0dff8e4), with `compiler/build/libs/compiler.jar` built from committed source. Tests are under `compiler/src/test/kotlin/velle/`.

Two moments are named throughout. "When the act arrives" is the act's own commit, before any rule of the act runs. "Where the transaction closes" is after every rule the act sets off has run.

**The rule as built.** `isCheckedAtTheActsOwnCommit` in `compiler/src/main/kotlin/velle/validation/DoorSet.kt` reads every refusal when the act arrives, except one that reads `is held`. That one is read when the act arrives only if no rule anywhere in the spec assigns a required reference that can point at the record, or creates or deletes a record that has such a reference. Otherwise it is read where the transaction closes. The test does not ask which act a rule belongs to. It covers the whole sentence: every other read in a `never` that also reads `is held` moves with it.

**What the example and survey specs compile to.**

| File | What the compiler says | When its `is held` refusal is read |
|---|---|---|
| `examples/moderation/moderation.velle`, `never (CloseAccount where seller is held)` | compiles | where the transaction closes, though only rules of other acts change what holds a seller (`RefusalsReadWhereTheTransactionClosesTest`, "the refusals of the example specs that are read where the transaction closes all read is held") |
| `examples/moderation/moderation.velle`, `never (HandOverAndClose where departing is held)` | compiles | where the transaction closes (same test; run in "the hand-over of the moderation example goes through when nothing is left pointing at the departing seller, and is turned away while another payout is") |
| `working-docs/examples/survey/24-delete-pointed-at-never.velle` | compiles | when the act arrives: its only rule deletes the seller, which does not change what holds the seller (`HeldRefusalMomentTest`, "a refusal that reads is held beside a rule that only deletes the record asked about is checked at the request's own commit") |
| `working-docs/examples/survey/24-held-refusal-moved-by-another-request-accepted.velle` | compiles | where the transaction closes: the same spec with a second act, `MoveListing`, whose rule assigns `listing.seller` (`HeldRefusalMomentTest`, "a rule added to another request that moves a holding reference moves the refusal to where the transaction closes") |
| `working-docs/examples/survey/24-held-refusals-forbid-every-request-accepted.velle` | compiles, and every act is turned away | where the transaction closes; without `MoveListing` the same two refusals draw `[V40] no 'CloseAccount' can ever be accepted` (`HeldRefusalMomentTest`, "two refusals that between them forbid every request draw V40 alone and nothing once the other request's rule is added") |
| `working-docs/examples/survey/24-delete-and-hand-over-one-request.velle` | compiles | where the transaction closes (`HeldRecordTest`, "a handover to another employee commits, with the shop pointing at the successor") |
| `working-docs/examples/survey/24-delete-and-point-at-one-rule-accepted.velle` | compiles with no message, and every act is turned away | where the transaction closes (`HeldRecordTest`, "a rule that points a new record at the record it deletes is refused on every request") |
| `working-docs/examples/survey/24-delete-and-point-at-two-rules-refused.velle` | `[V15] 'ApplyClose' writes instances of 'Seller' (a delete the read consults), which sibling 'LeaveFarewell' reads in its body — outcome depends on unstated order; state the intent (OQ16)` | not reached |
| `working-docs/examples/survey/24-delete-and-point-at-condition-refused.velle` | `[V24] rule 'ApplyReplace' deletes a 'Employee' ('delete departing') on the condition 'departing is not held', and rule 'ApplyReplace' can point 'Shop.manager' at a 'Employee' in the same commit. The condition is read before the rules run, so it cannot see that reference: refuse the act with 'never (ReplaceManager where departing is held)', which is read when the commit ends, and drop the condition (Reference §12)` | not reached |
| `working-docs/examples/survey/24-delete-one-holder-with-its-target-accepted.velle` | compiles | it has no `is held` sentence; finding F1 below |

**Whether the answer an act gets can differ between the two moments.** It can, in both directions, and only when a rule that runs inside the act's own transaction changes what holds the record.

- No such rule: the answer is the same at either moment. `HeldRefusalMomentTest`, "the verdict of each request is the same at either moment when no rule of the request changes what holds the record", runs the same acts against `24-delete-pointed-at-never.velle` and `24-held-refusal-moved-by-another-request-accepted.velle`: a held seller is turned away and a free seller is closed in both.
- The act's rule takes a reference away: turned away when the act arrives, accepted where the transaction closes. The hand-over (`RefusalsReadWhereTheTransactionClosesTest`, "a hand-over read before its rule runs is turned away, since the reference it hands over still holds the one who leaves", against `HeldRecordTest`, "a handover to another employee commits, with the shop pointing at the successor"), and a rule that deletes the listing with its seller (`HeldRefusalMomentTest`, "a request whose rule deletes the listing with its seller goes through where the transaction closes, though the listing holds the seller when the request arrives").
- The act's rule adds a reference: accepted when the act arrives, turned away where the transaction closes (`HeldRecordTest`, "a rule that points a new record at the record it deletes is refused on every request").

So reading where the transaction closes is neither always stricter nor always more lenient. One consequence decides much of D1: as built, the refusal is read when the act arrives only in specs where the answer is the same at both moments. Options A, B, and C of D1 therefore give every act of every spec the same answer. They differ in what else reads the list of prohibitions checked when the act arrives.

**What moves with the moment, when the answer does not.**

- The act's description, which a tool an AI assistant calls is shown, writes "is refused when" only for prohibitions checked when the act arrives (`compiler/src/main/kotlin/velle/ActDescription.kt`). Adding `MoveListing` removes the sentence from the description of `CloseAccount` (`HeldRefusalMomentTest`, "the act's description loses its is refused when sentence once the other request's rule is added"). The description of `CloseAccount` in `examples/moderation/moderation.velle` says nothing of its refusal today (same file, "the description of the moderation example's CloseAccount says nothing of its refusal").
- V40 reads only prohibitions checked when the act arrives, so two refusals that forbid every act stop drawing it (the survey file `24-held-refusals-forbid-every-request-accepted.velle`, above).
- The rules of the act run before the refusal is read, so an error raised inside a rule reaches the caller in place of the refusal (`evaluation.md`, "The door's moment"). No test holds this for an `is held` refusal.
- The proofs of V10 do not take a refusal read where the transaction closes as holding before a rule (`checks.md` V10; `holdsWhenFiringInsideATransaction` in `DoorSet.kt`).

**Finding F1.** A required reference can be left pointing at a deleted record today, in a spec that compiles. V24 accepts a rule that deletes a record of the holding shape in the same body, and reads the shape, not the record (`checks.md` V24, "A cascade"). `24-delete-one-holder-with-its-target-accepted.velle` deletes one listing and its seller with no `is held` sentence. A second listing of that seller stays stored, and its required `seller` reads as absent (`HeldRefusalMomentTest`, "a rule that deletes one listing with its seller compiles with no is held sentence, and a second listing is left with a required seller that reads as absent"). With `never (CloseAccount where seller is held)` added, the same act is turned away (same file, "the same request is turned away while a second listing still points at the seller"). OQ295's row K7 said the validator refuses a deleting rule that has no `is held` sentence. That holds for the plain delete and not for this form. F1 bears on D1's option D and is otherwise a question of its own (section 3).

## 2. What to decide

| Label | What it names |
|---|---|
| D1 | When a refusal that reads `is held` is read |
| D1 option A | Keep the rule as built: where the transaction closes when any rule of the spec changes what the refusal reads, when the act arrives otherwise |
| D1 option B | Always where the transaction closes |
| D1 option C | Where the transaction closes only when a rule that can run inside the refusal's own act's transaction changes what holds the record |
| D1 option D | No sentence from the author: the runtime turns away any transaction that closes with a required reference pointing at a record it deleted |
| D1 option E | `is held` on an act is read when the act arrives, as every refusal is, and the hand-over is written with whatever spelling OQ301 gives for "once the act is handled" |
| D1 option F | `is held` on an act is read when the act arrives, and nothing replaces it: a hand-over and delete in one act cannot be written |
| D2 | What the compiler says about a rule that deletes a record and points a required reference at that record, behind an `is held` refusal |
| D2 option A | An error under V24 |
| D2 option B | An advisory |
| D2 option C | Nothing, as today |
| K5 | OQ295's cost: "a refusal is always read when the act arrives" is not true of one that reads `is held`, and its moment depends on the whole spec |
| K6 | OQ295's cost: `24-delete-and-point-at-one-rule-accepted.velle` compiles and turns away every act with no message |
| K7 | OQ295's cost: nothing at run time turns away a transaction that closes with a required reference pointing at a deleted record |
| F1 | The finding in section 1: a rule that deletes one listing with its seller compiles with no `is held` sentence and leaves a second listing pointing at the deleted seller |

### D1. When a refusal that reads `is held` is read

Is a refusal that reads `is held` always read where the transaction closes, whatever the rest of the spec holds?

**Recommendation: yes, option B, with the act's description given a sentence for it.** Options A, B, and C give every act the same answer (section 1). Option B is the only one of the three under which the moment is fixed by the sentence itself, so a rule added anywhere changes nothing about the refusal. What option B gives up, the "is refused when" sentence and V40, the spec `examples/moderation/moderation.velle` has already lost under the rule as built. If OQ301 gives a spelling for "once the act is handled", option E is better than B and D1 is worth asking again then.

The spec is `examples/moderation/moderation.velle`, cut down to the two acts:

```velle
shape Seller as act {
    name: text
}

shape Payout as act {
    seller: one Seller                 -- a required reference: while a payout points at a seller, the seller is held
    amount: integer
}

act SettlePayout {                     -- an act of its own; no CloseAccount can set its rule off
    payout: one Payout
}

rule ApplySettle when SettlePayout {
    delete payout                      -- deletes a record that holds a seller, so today this rule moves both refusals below
}

act CloseAccount {                     -- "close this seller's account"
    seller: one Seller
}

-- "A seller who is still owed money cannot close their account."
-- the answer is the same at either moment, since ApplyClose does not change what holds the seller.
-- option A (today): read where the transaction closes, because ApplySettle and ApplyHandOver exist.
--                   Remove both and the same sentence is read when the act arrives.
-- option B: read where the transaction closes, always.
-- option C: read when the act arrives: no rule a CloseAccount's transaction can run changes what holds a seller.
-- option D: the sentence is not needed; the runtime turns the act away where the transaction closes.
-- options E and F: read when the act arrives, as every refusal is.
never (CloseAccount where seller is held)

rule ApplyClose when CloseAccount {
    delete seller                      -- V24 accepts the delete because of the refusal above
}

act HandOverAndClose {                 -- "hand this payout to another seller and close the first account"
    payout: one Payout
    departing: one Seller
    successor: one Seller
}

-- the answer differs between the moments: when the act arrives the payout still points at the departing seller.
-- options A, B, C: read where the transaction closes, after ApplyHandOver. The act goes through when nothing
--                  is left pointing at the departing seller.
-- option D: the sentence is deleted, and the runtime gives the same answers.
-- option E: the sentence is rewritten in the spelling OQ301 decides for "once the act is handled".
-- option F: read when the act arrives, so every hand-over is turned away. V24 would refuse the spec instead.
never (HandOverAndClose where departing is held)

rule ApplyHandOver when HandOverAndClose {
    payout.seller = successor          -- moves the reference off the departing seller
    delete departing                   -- V24 accepts the delete because of the refusal above
}
```

**Option A. Keep the rule as built.**
- Pro: nothing changes. A spec with no rule that changes what holds a record keeps its "is refused when" sentence and V40 (`24-delete-pointed-at-never.velle`).
- Con: a rule added to an unrelated act moves the refusal, with no message. The author loses the description's sentence and V40, and the act's rules start running before the refusal (`24-held-refusal-moved-by-another-request-accepted.velle`, `24-held-refusals-forbid-every-request-accepted.velle`).
- Con: neither the compiler nor the wiki can say when the refusal is read without reading every rule of the spec. `velle compare` reports a prohibition that moved (`compiler/src/main/kotlin/velle/Consequences.kt`), and would report this one for a change the author made elsewhere.

**Option B. Always where the transaction closes.**
- Pro: the moment follows from the sentence alone. An author learns one thing: `is held` on an act is answered once the act is handled. No rule added anywhere moves it.
- Pro: no act of any spec gets a different answer than today (section 1).
- Pro: the act's description can carry a sentence of fixed wording for it, such as "A CloseAccount is refused when, once it is handled, its seller is still held", which today's description cannot, because today's moment is not known from the sentence.
- Pro: the smallest change. `DoorSet.kt` drops one branch, and the wiki drops the clause "in a spec where a rule writes, creates, or deletes what it reads".
- Con: the rules of the act always run before an `is held` refusal, including for an act the refusal turns away. It leans against "a design in which a wrong state cannot be represented beats one in which it is checked": an error raised inside a rule reaches the caller in place of the refusal.
- Con: V40 never reads an `is held` refusal, so `never (CloseAccount where seller is held)` beside `never (CloseAccount where seller is not held)` compiles in every spec.
- Con: the proofs of V10 never rest on an `is held` refusal. `checks.md` V10 already says so of one read where the transaction closes.
- Con: K5 stays in its narrow form. One read moves a refusal to the other moment, and an author must know which. A `never` that reads `is held` and something else moves whole, so `never (X where y is held or amount > account.balance)` reads the balance after the rule, where the same half written alone reads it before (`isCheckedAtTheActsOwnCommit` in `DoorSet.kt`). The author splits the sentence.

**Option C. Where the transaction closes only when a rule that can run inside the refusal's own act's transaction changes what holds the record.**
- Pro: the refusal is read when the act arrives wherever the answer cannot differ, so the description, V40, and the proofs read it in the most specs, and no rule runs on an act the refusal forbids in those specs. `CloseAccount` of `examples/moderation/moderation.velle` would be expected to regain its sentence. This has not been tried, since it needs the compiler changed.
- Pro: a rule written over another act no longer moves the refusal.
- Con: the moment still depends on other rules. A rule written over a stored shape counts whether or not the act can set it off, because the analysis must name too many rules and never too few. `RuleGraphGen.mayFire` names no rule for a rule written over an act itself (`RefusalsReadWhereTheTransactionClosesTest`, "the rule graph's edges name no rule for a rule written over a request itself"). The set `holdsWhenFiringInsideATransaction` in `DoorSet.kt` already uses, every rule that fires inside a transaction except one written over another act, errs the safe way and is what this option would rest on.
- Con: the hardest of the three to state to an author, and `velle compare` still reports moves the author did not make to the refusal.

**Option D. No sentence, and the runtime turns the transaction away.**
- Pro: a required reference pointing at a deleted record cannot be stored, whatever the spec says. It leans on "a design in which a wrong state cannot be represented beats one in which it is checked", and it closes finding F1, which options A, B, C, E, and F leave open.
- Pro: `is held` on an act is read when the act arrives, with no exception.
- Con: nothing does this today. With the validator left out, the runtime stores the reference, which then reads as absent (`RefusalsReadWhereTheTransactionClosesTest`, "with no is held sentence the validator refuses a rule that deletes a held record, and the runtime alone would store a required reference to a record that is gone"). A new check where the transaction closes is needed, with a rejection that names the record still pointing and why.
- Con: it leans against "for each `never` the author chooses whether a violation is refused at the door or recorded as a finding; the language never decides that". The act is turned away by no sentence the product owner wrote or can read in the spec.
- Con: V24 must be redrawn. Today V24 makes the author say what happens to a held record. Under this option the silent answer is "the act is turned away", and V24 either goes or becomes an advisory.

**Option E. `is held` on an act is read when the act arrives, and the hand-over uses the spelling OQ301 gives for "once the act is handled".**
- Pro: every sentence says its own moment. K5 is gone: no read moves a refusal. `never (CloseAccount where seller is held)` is always in the description and always read by V40.
- Pro: the author still writes the sentence and chooses how the violation is treated.
- Con: it rests on a decision not yet made. If OQ301 decides that "once the act is handled" is said only over a stored record, there is no stored record to say it over here: no sentence over a stored shape says "no required reference points at a deleted record" (OQ295, D4).
- Con: V24 must tell the two forms apart: the plain refusal for a rule that only deletes, the "once handled" form when a rule of the same commit changes what holds the record. That is the check V24 makes today between the condition form and the refusal form.

**Option F. `is held` on an act is read when the act arrives, and nothing replaces it.**
- Pro: the exception is gone with no new construct.
- Con: a hand-over and delete in one act cannot be written. `HandOverAndClose` in `examples/moderation/moderation.velle` and `24-delete-and-hand-over-one-request.velle` become two acts, and between them the books hold a seller with nothing owed who is not yet closed. Dave decided against this on 2026-12-04 (OQ295, D4).

#### Proposed changes

For option B:

- `compiler/src/main/kotlin/velle/validation/DoorSet.kt`: a refusal that reads `is held` is never among the prohibitions checked at the act's own commit.
- `compiler/src/main/kotlin/velle/ActDescription.kt`: an act gains a sentence for each refusal over it that reads `is held`, worded as holding once the act is handled.
- `wiki/Normative/evaluation.md` ("The door's moment"), `wiki/Normative/checks.md` V10, V24, and V40, `wiki/Reference/Reference-21-never.md` ("A refusal that asks `is held` is read at the end of the transaction"), and `wiki/Reference/Reference-12-Assignment.md` ("Deleting a record that others point at"): the clause that the refusal moves only in a spec where a rule changes what it reads is removed.
- `examples/moderation/moderation.velle`: the comment above `HandOverAndClose` loses "beside a rule that changes what holds a record".
- `compiler/src/test/kotlin/velle/constraints/HeldRefusalMomentTest.kt` and `RefusalsReadWhereTheTransactionClosesTest.kt` ("a hand-over read before its rule runs is turned away, since the reference it hands over still holds the one who leaves"): the tests that hold the refusal at the act's own commit are turned round.
- `working-docs/examples/survey/24-held-refusal-moved-by-another-request-accepted.velle` and `24-held-refusals-forbid-every-request-accepted.velle` are deleted in the settling commit, and their README rows removed with `tools/work`.

### D2. What the compiler says about a rule that deletes a record and points a required reference at that record

Does the compiler refuse a spec whose rule deletes a record and, in the same rule, points a required reference at that same record, behind a refusal that reads `is held`?

**Recommendation: yes, option A, an error under V24.** Every act that sets the rule off is turned away, and V40 already makes "no act can ever be accepted" an error. The check is a reading of one rule body, as the rest of V24 is. D2 is the question OQ164 asks, so deciding D2 settles OQ164.

The spec is `working-docs/examples/survey/24-delete-and-point-at-one-rule-accepted.velle`:

```velle
shape Seller as act {
    name: text
}

shape Listing as act {
    title: text
    seller: one Seller                 -- a required reference: a listing holds its seller
}

act CloseAccount {
    seller: one Seller
}

-- read where the transaction closes, because ApplyClose creates a Listing.
-- V24 takes it as the author's answer for the delete below.
never (CloseAccount where seller is held)

rule ApplyClose when CloseAccount {
    Listing from { title: "Closed", seller: seller }    -- creates a listing that points at the act's seller
    delete seller                                       -- deletes that seller; the new listing still points at it
}
-- today: compiles with no message. Every CloseAccount is turned away where the transaction closes.
-- option A: an error under V24, naming the creation and the delete.
-- option B: an advisory with the same text.
-- option C: as today.
```

The same commit written as two rules, `24-delete-and-point-at-two-rules-refused.velle`, draws V15 for the unstated order of the rules, which does not name the cause. With the delete on the condition `seller is not held` and no `never`, V24 refuses it (`HeldRecordTest`, "a rule that deletes on a condition may not also point a required reference at that shape"). The refusal form is the only one of the three that compiles.

The check proposed is narrow so that a hand-over still compiles: the rule body deletes a path, and the same body creates a record whose required reference is given that same path, or assigns that same path to a required reference, spelled the same way. `shop.manager = successor` beside `delete departing` names two paths and draws nothing. A caller who names one employee as both is still turned away at run time only (`HeldRecordTest`, "a handover naming one employee as both is refused, and nothing changes").

**Option A. An error under V24.**
- Pro: no spec ships an act that can never be accepted without a word from the compiler. The three forms of the same commit then all fail to compile, and this one names the cause.
- Pro: it follows V40, under which an act that can never be accepted is an error.
- Con: it leans against "the compiler errors when a statement's meaning is undefined. It advises when the meaning is defined but the author may not have intended it". The meaning here is defined: every act is turned away.
- Con: the check reads spelling, so it misses the same record reached by two paths, as V24 does elsewhere.

**Option B. An advisory.**
- Pro: it follows the principle on errors and advisories as written.
- Con: an advisory is silenced by an explicit spelling, and there is none to offer. No author means "turn away every act".

**Option C. Nothing.**
- Pro: no new check. Under D1's option D the runtime gives the same answer with a message of its own.
- Con: K6 stays. The author finds out at run time, from every act being turned away with the reason "seller is held", which names a listing the act's own rule made.

#### Proposed changes

For option A:

- `compiler/src/main/kotlin/velle/validation/ReferentialCompletenessCheck.kt`: a rule that deletes a path and, in the same body, points a required reference at the same path is an error under V24, with the refusal form as with the condition form.
- `compiler/src/test/resources/diagnostics/`: a spec for the new message, and `wiki/Normative/diagnostics.md` regenerated.
- `wiki/Normative/checks.md` V24: the sentence "With the refusal form the same commit is accepted" gains the exception.
- `compiler/src/test/kotlin/velle/shapes/HeldRecordTest.kt`: "a rule that points a new record at the record it deletes is refused on every request" becomes a test that the spec does not compile.
- `working-docs/examples/survey/24-delete-and-point-at-one-rule-accepted.velle` and `24-delete-and-point-at-two-rules-refused.velle` are deleted in the settling commit, and their README rows removed with `tools/work`.
- `working-docs/QUESTIONS.md`: OQ164 is settled by this, and is closed with `tools/work`.

## 3. Work items

- [ ] Report finding F1 to the managing session, for an OQ of its own opened with `tools/work open`: whether V24's cascade form may let a rule delete one holding record and leave another pointing at the deleted record. D1's option D would settle it; no other option does.
- [ ] Report to the managing session that D2 and OQ164 are one question, so that OQ164 is closed with `tools/work` when D2 is decided.
- [ ] Ask D1 again if OQ301 decides a spelling for "once the act is handled", since option E then has what it needs.
- [ ] Build what D1 and D2 decide, from each section's "Proposed changes".
