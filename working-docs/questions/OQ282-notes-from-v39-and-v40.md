# OQ282 — Which answers of V39 and V40 the compiler reports in a note

**Status:** opened 2026-12-01 as residue of OQ281. Needs Dave's decision: D1 awaits him. A first build was stopped before it was merged. The counts in sections 1 and 2 were brought up to date on 2026-12-07, after OQ288, OQ290, and OQ293 changed what the solver works out.

**In plain terms:** V39 and V40 check that the spec does not contradict itself. V39 refuses a refinement or a rule's condition that can never hold, so that nothing written over the refinement ever takes effect. V40 refuses an act whose prohibitions together turn away every request. The record the solver finds along the way is the solver's own evidence that a statement is consistent, not a finding for the author. Sometimes the compiler cannot confirm that evidence, and so can say neither that the statement is consistent nor that the statement contradicts itself. Saying so every time prints about 200 notes on the example specs, nearly all for statements a reader can see are consistent.

**See:** `wiki/Normative/checks.md` V39, V40, and V41, the checks; `compiler/src/main/kotlin/velle/validation/ContradictingStatementsCheck.kt`, where V39 and V40 are written; the branch `oq282-every-answer-noted`, the first build; `compiler/src/main/kotlin/velle/translation/ConditionQuestion.kt` and `Unknowns.kt`, where the compiler records why an answer is not a proof.

---

## 1. What runs today

Labels used in this file: D1 is the one decision in section 2. V39, V40, and V41 are checks in `wiki/Normative/checks.md`.

V39 refuses a condition that contradicts itself, so that no record can ever meet the condition. V40 refuses an act whose prohibitions contradict each other, so that every request of the act is turned away. Each asks the solver, and each is silent unless the solver proves the contradiction. Neither check is about the records a running system holds: at run time an invalid request is refused, and an invalid record draws an error in business terms. The solver's example record serves only the check. V41 says so in a note when it cannot settle its question, and `velle validate` prints the note.

### How the compiler confirms a record, and what it knows when it cannot

The solver does not work out every value. A value it does not work out, such as `exists Issuance for this` or `length(body)`, it is free to guess. When the solver answers that some record meets the condition, the compiler runs the runtime on that record to confirm it. If the runtime disagrees, the guess was wrong for that record, and the compiler has neither a proof nor an example.

The compiler records why, for every such answer:

- The reason for the answer is one of five (`NotProvenReason` in `compiler/src/main/kotlin/velle/translation/ConditionQuestion.kt`): the solver reached its step limit; the condition reads a value the compiler does not work out; the record holds a value no field can hold; a fault in Velle; the question is not asked.
- Each value the compiler does not work out carries its kind, one of 25 (`UnknownReason` in `compiler/src/main/kotlin/velle/translation/Unknowns.kt`). `exists`, `count`, `sum`, and a collection are four of them. A division, a text pattern, the length of a text, and what an extension function computes are others.
- When the runtime disagrees with the solver's record and the condition reads no such value, that is a fault in Velle and the spec does not compile (`verdictOnReplay` in `ConditionQuestion.kt`). This case is never silent and D1 does not touch it.

So the compiler can tell a condition that reads `exists` from one that reads `length(body)`. It cannot tell which value made the confirmation fail when a condition reads several: it knows the set of kinds, not the one at fault.

This file calls seven of the kinds "values that read other stored records": `exists`, `count`, `sum`, a collection read as a value, `is held`, a selected record (`latest`, `first`, `(Shape for x)`), and a walk. The runtime works each out from records other than the one the solver gave, and the confirming step supplies none. For these the confirmation fails whatever the solver guessed.

### What the first build prints

The first build of this OQ made V39 and V40 emit a note for every answer that is not a proof. It is on the branch `oq282-every-answer-noted`. Over the specs under `examples/` and `working-docs/examples/survey/` it draws 201 notes, where V41 draws 5. The test `the causes of the notes V39 and V40 add over the example and survey specs` in `compiler/src/test/kotlin/velle/ContradictingStatementsNotesByCauseTest.kt` on that branch, with `main` merged in on 2026-12-07, pins the count for each cause. On 2026-12-03 the same test counted 189 notes, 144 of them for values that read other stored records, so the builds of OQ288 and OQ293 did not close the gap that D1 describes:

| Cause | Notes |
|---|---|
| Every value not worked out reads other stored records | 151 |
| The record the solver found holds a value no field can hold (all V40) | 11 |
| A value of another kind, beside a value that reads other stored records | 31 |
| A value of another kind, and no value that reads other stored records | 8 |
| The solver reached its step limit | 0 |

The 39 notes with a value of another kind name these kinds: what an extension type or function computes (22), the shape of a record typed as a union of shapes (7), a division or a remainder (4), the order or length of a text (2), a text pattern written with `like` or `matches` (2), a captured value (1), and a case in which the runtime fails (1). One of the 7 also names a case in which the runtime fails.

```velle
-- examples/billing/billing.velle, cut to one refinement

act Invoice { total: decimal }           -- a kept act

shape Issuance { invoice: one Invoice }  -- made by a rule when an invoice is issued

-- One of the 151. The solver guesses that an Issuance exists. The runtime, given the
-- Invoice alone, finds none. The first build prints:
--   [V39] the compiler could not tell whether any record can be a 'IssuedInvoice', because it
--   does not work out the value of `exists Issuance for this`, since it does not reason about
--   which records exist
shape IssuedInvoice = Invoice where exists Issuance for this
```

```velle
-- examples/gallery/gallery.velle, cut to one refinement

act Post is Contribution { body: text }  -- a kept act with one text field

-- One of the 8. The solver guesses that length(body) is 40 or more, and separately picks a
-- body. The runtime measures the body it picked and finds it shorter. No other record is
-- involved. The compiler does not know whether any Post can be a LongPost. The first build prints:
--   [V39] the compiler could not tell whether any record can be a 'LongPost', because it
--   does not work out the value of `length(body)`, since it does not reason about the order
--   or the length of texts
shape LongPost = Post where length(body) >= 40
```

## 2. What to decide

### D1. V39 and V40 stay silent only when every value the compiler did not work out reads other stored records

Do V39 and V40 stay silent when the solver found a record, the compiler could not confirm it, and every value the compiler did not work out reads other stored records, and print a note for every other answer that is not a proof?

Recommendation: yes. The 151 are one gap in Velle, said 151 times: the confirming step does not supply the stored records an `exists` or a `count` reads. One OQ states that gap better than a note on every refinement. The other 50 are cases in which the compiler truly does not know whether any record meets the condition, for reasons of several kinds, and none of them is ignored.

**If we do it: silent for the 151, a note for the rest**
- Pro: no case outside the one named gap is silent. A condition that reads `length(body)` or an extension function draws its note.
- Pro: a product owner no longer reads "could not tell" about `Invoice where exists Issuance for this`.
- Con: 50 notes on the example specs, 22 of them about what an extension type or function computes. The tests that pin what the example specs print change for the files that draw them.
- Con: a fault in Velle inside a condition that also reads `exists` stays hidden. The compiler sees the `exists`, blames it, and says nothing. The new OQ for the gap removes this when it is built.
- Con: a real contradiction between two values that read other stored records, in a form the solver does not prove, is silent.

**If we stay silent whenever the solver found a record, as this decision first proposed**
- Pro: no notes on the example specs today.
- Con: the 50 cases are ignored, among them `LongPost` in `examples/gallery/gallery.velle`, where no stored record is involved and the compiler has no answer.

**If every answer that is not a proof prints a note**
- Pro: every case is in front of you while you work on Velle, which is what you asked of the notes on 2026-12-01.
- Con: 201 notes on the example specs, 151 of them one gap repeated. The notes of V41 are buried.

**If we fix the gap first**
- Teach the confirming step to supply the stored records the condition reads. Then the 151 are confirmed or become real findings, and every remaining answer prints a note with no kind left out.
- Pro: the accurate fix, and nothing is silenced by kind. Con: a larger change in `compiler/src/main/kotlin/velle/translation/`, and V39 and V40 print nothing new until it is built.

#### Proposed changes

- `compiler/src/main/kotlin/velle/translation/Unknowns.kt`: each kind says whether it reads other stored records.
- `compiler/src/main/kotlin/velle/validation/ContradictingStatementsCheck.kt`: V39 and V40 emit a note for an answer that is not a proof, unless the reason is values not worked out and every one of them reads other stored records.
- `compiler/src/test/kotlin/velle/ContradictingStatementsTest.kt`: a test that a condition reading only `exists` draws no note, a test that a condition reading `length` draws one, a test that a condition reading both draws one, and a test of the note with a prover made to answer that it reached its limit.
- `compiler/src/test/kotlin/velle/ContradictingStatementsNotesByCauseTest.kt`: brought from the first build's branch, pinning the count of notes for each cause and the count kept silent.
- The note speaks of consistency, not of records. The first build prints "could not tell whether any record can be a 'LongPost'". The note D1 builds says instead that the compiler could not confirm that the refinement `LongPost` is consistent, and why.
- `wiki/Normative/checks.md`, V39 and V40: the note, and the seven kinds for which there is none.
- The tests that pin what the example specs print, for each file that draws one of the 50 notes.
- A new OQ for the gap: the step that confirms an example supplies the stored records the condition reads, after which V39 and V40 are silent for no kind.

## 3. Work items

- [ ] Build what D1 decides.
