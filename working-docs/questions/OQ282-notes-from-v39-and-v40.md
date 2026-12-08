# OQ282 — Which answers of V39 and V40 the compiler reports in a note

**Status:** opened 2026-12-01 as residue of OQ281. Needs Dave's decision: D1 awaits him. A first build was stopped before it was merged. The counts in sections 1 and 2 were brought up to date on 2026-12-07, after OQ288, OQ290, and OQ293 changed what the solver works out.

**In plain terms:** V39 and V40 check that the spec does not contradict itself. V39 refuses a refinement or a rule's condition that can never hold, so that nothing written over the refinement ever takes effect. V40 refuses an act whose prohibitions together turn away every request. The record the solver finds along the way is the solver's own evidence that a statement is consistent, not a finding for the author. Sometimes the compiler cannot confirm that evidence, and so can say neither that the statement is consistent nor that the statement contradicts itself. Saying so every time prints about 200 notes on the example specs, nearly all for statements a reader can see are consistent.

**See:** `wiki/Normative/checks.md` V39, V40, and V41, the checks; `compiler/src/main/kotlin/velle/validation/ContradictingStatementsCheck.kt`, where V39 and V40 are written; the branch `oq282-every-answer-noted`, the first build; `compiler/src/main/kotlin/velle/translation/ConditionQuestion.kt` and `Unknowns.kt`, where the compiler records why an answer is not a proof.

---

## 1. What runs today

Labels used in this file: D1 is the one decision in section 2. V39, V40, and V41 are checks in `wiki/Normative/checks.md`.

V39 refuses a condition that contradicts itself, so that no record can ever meet the condition. V40 refuses an act whose prohibitions contradict each other, so that every request of the act is turned away. Each asks the solver, and each is silent unless the solver proves the contradiction. Neither check is about the records a running system holds: at run time an invalid request is refused, and an invalid record draws an error in business terms. The solver's example record serves only the check. V41 says so in a note when it cannot settle its question, and `velle validate` prints the note.

### How the compiler confirms a record, and what it knows when it cannot

The solver does not work out every value. The solver treats a value it does not work out, such as `exists Issuance for this` or `length(body)`, as unknown, and is free to choose the value. When the solver answers that some record meets the condition, the compiler evaluates the condition with the runtime's evaluator on that record. This step checks that the solver and the runtime read the condition the same way, which catches faults in Velle. The step runs at compile time, with the solver's record alone. No store is involved, and that is intentional. If the runtime's evaluator disagrees with the solver, the compiler has neither a proof nor a confirmed answer.

The compiler records why, for every such answer:

- The reason for the answer is one of five (`NotProvenReason` in `compiler/src/main/kotlin/velle/translation/ConditionQuestion.kt`): the solver reached its step limit; the condition reads a value the compiler does not work out; the record holds a value no field can hold; a fault in Velle; the question is not asked.
- Each value the compiler does not work out carries its kind, one of 25 (`UnknownReason` in `compiler/src/main/kotlin/velle/translation/Unknowns.kt`). `exists`, `count`, `sum`, and a collection are four of them. A division, a text pattern, the length of a text, and what an extension function computes are others.
- When the runtime disagrees with the solver's record and the condition reads no such value, that is a fault in Velle and the spec does not compile (`verdictOnReplay` in `ConditionQuestion.kt`). This case is never silent and D1 does not touch it.

So the compiler can tell a condition that reads `exists` from one that reads `length(body)`. It cannot tell which value made the confirmation fail when a condition reads several: it knows the set of kinds, not the one at fault.

This file calls seven of the kinds "values that depend on other records": `exists`, `count`, `sum`, a collection read as a value, `is held`, a selected record (`latest`, `first`, `(Shape for x)`), and a walk. For these values the solver's answer is already the right one, and the disagreement means nothing about the spec:

- V39 asks whether a condition contradicts itself. A condition such as `Invoice where exists Issuance for this` is consistent when there is some case, with or without other records, in which the condition holds. A condition that is false in other cases is ordinary. The solver, free to choose whether an Issuance exists, answers exactly that question.
- The runtime's evaluator, given the solver's record alone, sees no other records. The evaluator therefore reads `exists` as false and `count` as zero, which is a different case from the one the solver chose. The check cannot test these values, so the disagreement says nothing.

The solver does relate these values to each other where they read the same records. The translation reads `exists Issuance for this` as "the count of `Issuance for this` is one or more", over the same count that `count(Issuance for this)` reads (`collectionThroughItsCount` in `compiler/src/main/kotlin/velle/translation/ExpressionTranslation.kt`). So V39 tells a refinement that contradicts itself from one that is only redundant. The test `compiler/src/test/kotlin/velle/ExistsBesideCountProbeTest.kt`, on the branch `oq282`, pins the three cases:

```velle
-- compiler/src/test/kotlin/velle/ExistsBesideCountProbeTest.kt, the spec of each test

act Invoice { total: decimal }        -- a kept act
act Issuance { invoice: one Invoice } -- a kept act; `Issuance for this` is the Issuances of one Invoice

-- Accepted, with no message: the condition holds when an Issuance exists.
shape IssuedInvoice = Invoice where exists Issuance for this

-- Accepted, with no message: redundant, since a count above zero is what `exists` says.
shape IssuedInvoice = Invoice where exists Issuance for this and count(Issuance for this) > 0

-- Refused by V39: `exists` says the count is one or more, and the condition also says the count is zero.
--   [V39] no record can ever be a 'IssuedInvoice': no Invoice meets 'Invoice where (exists Issuance
--   for this) and (count(Issuance for this) == 0)', so nothing written over 'IssuedInvoice' ever
--   takes effect; change its condition so that some Invoice can meet it, or remove 'IssuedInvoice'
shape IssuedInvoice = Invoice where exists Issuance for this and count(Issuance for this) == 0
```

These three results are what `main` prints today, because `main` prints no note for V39 or V40. D1 keeps all three as they are.

### What the first build prints

The first build of this OQ made V39 and V40 emit a note for every answer that is not a proof. It is on the branch `oq282-every-answer-noted`. Over the specs under `examples/` and `working-docs/examples/survey/` it draws 201 notes, where V41 draws 5. The test `the causes of the notes V39 and V40 add over the example and survey specs` in `compiler/src/test/kotlin/velle/ContradictingStatementsNotesByCauseTest.kt` on that branch, with `main` merged in on 2026-12-07, pins the count for each cause. On 2026-12-03 the same test counted 189 notes, 144 of them for values that depend on other records, so the builds of OQ288 and OQ293 did not change the picture that D1 describes:

| Cause | Notes |
|---|---|
| Every value not worked out depends on other records | 151 |
| The record the solver found holds a value no field can hold (all V40) | 11 |
| A value of another kind, beside a value that depends on other records | 31 |
| A value of another kind, and no value that depends on other records | 8 |
| The solver reached its step limit | 0 |

The 39 notes with a value of another kind name these kinds: what an extension type or function computes (22), the shape of a record typed as a union of shapes (7), a division or a remainder (4), the order or length of a text (2), a text pattern written with `like` or `matches` (2), a captured value (1), and a case in which the runtime fails (1). One of the 7 also names a case in which the runtime fails.

```velle
-- examples/billing/billing.velle, cut to one refinement

act Invoice { total: decimal }           -- a kept act

shape Issuance { invoice: one Invoice }  -- made by a rule when an invoice is issued

-- One of the 151. The solver chooses the case in which an Issuance exists, and the
-- condition holds there, so the refinement is consistent. The runtime's evaluator, given
-- the Invoice alone, sees no Issuance and disagrees. The first build prints anyway:
--   [V39] the compiler could not tell whether any record can be a 'IssuedInvoice', because it
--   does not work out the value of `exists Issuance for this`, since it does not reason about
--   which records exist
shape IssuedInvoice = Invoice where exists Issuance for this
```

```velle
-- examples/gallery/gallery.velle, cut to one refinement

act Post is Contribution { body: text }  -- a kept act with one text field

-- One of the 8. The condition is consistent: a body of 40 characters meets it. The solver
-- chooses a length of 40 or more and, separately, a body. The runtime's evaluator measures
-- that body, finds it shorter, and disagrees. The first build prints:
--   [V39] the compiler could not tell whether any record can be a 'LongPost', because it
--   does not work out the value of `length(body)`, since it does not reason about the order
--   or the length of texts
shape LongPost = Post where length(body) >= 40
```

A condition on the length of a text is not like `exists`. Whether other records exist is outside the record, so any answer is possible, and letting the solver choose is the right model. The length of a text is fixed by the text. The translation gives `length(body)` a number the solver is free to choose, the same number each time the condition reads `length(body)`, but tied neither to the text `body` holds nor to a length being zero or more. So V39 accepts some conditions that contradict themselves. The test `compiler/src/test/kotlin/velle/LengthOfTextProbeTest.kt`, on the branch `oq282`, pins four conditions on `act Post { body: text }`:

| Condition | Contradicts itself? | What V39 does on `main` |
|---|---|---|
| `length(body) >= 40` | No | Accepts |
| `length(body) >= 40 and body == "short"` | Yes | Accepts, a contradiction missed |
| `length(body) < 0` | Yes | Accepts, a contradiction missed |
| `length(body) >= 40 and length(body) < 3` | Yes | Refuses |

The compiler cannot tell the first condition from the two it misses. Only the runtime's evaluator notices anything, because the evaluator measures the text the solver chose. For a value that depends on other records, that disagreement means nothing. For the length of a text, the disagreement can mean a real contradiction, which is why D1 keeps a note for it.

## 2. What to decide

### D1. V39 and V40 stay silent only when every value the compiler did not work out depends on other records

When the compiler cannot confirm that a statement is consistent, do V39 and V40 stay silent if every value the compiler did not work out depends on other records, and print a note in every other case?

Recommendation: yes. In the 151, the solver's answer is right: the statement holds in the case where the other records exist, so the statement is consistent. The note comes only from an evaluation step that cannot test values depending on other records, so the note tells the author nothing. In the other 50, the compiler truly does not know whether the statement is consistent, for reasons of several kinds, and none of them is ignored.

**If we do it: silent for the 151, a note for the rest**
- Pro: no case is silent unless the solver's answer is already the right one. A condition that reads `length(body)` or an extension function draws its note.
- Pro: a product owner no longer reads "could not tell" about `Invoice where exists Issuance for this`.
- Con: 50 notes on the example specs, 22 of them about what an extension type or function computes. The tests that pin what the example specs print change for the files that draw them.
- Con: a fault in Velle inside a condition that also reads `exists` stays hidden. The compiler sees the `exists`, puts the disagreement down to the `exists`, and says nothing.

**If we stay silent whenever the solver found a record, as this decision first proposed**
- Pro: no notes on the example specs today.
- Con: the 50 cases are ignored. Among them are the two contradictions in section 1 that V39 misses, `length(body) >= 40 and body == "short"` and `length(body) < 0`.

**If every answer that is not a proof prints a note**
- Pro: every case is in front of you while you work on Velle, which is what you asked of the notes on 2026-12-01.
- Con: 201 notes on the example specs, 151 of them for statements that are consistent. The notes of V41 are buried.

**If we also tie the length of a text to the text, in a later OQ**
- The translation gives `length(body)` the length of the text the solver chooses for `body`, which is never below zero. The solver can reason about texts, and the translation already uses that for some text checks (`blankText` in `compiler/src/main/kotlin/velle/translation/ExpressionTranslation.kt`).
- Pro: `LongPost` is accepted with no note, and the two missed contradictions in section 1 are refused. The notes for the length of a text go away.
- Con: a change to the translation, and the solver may reach its step limit more often on conditions over texts. The other kinds among the 50, such as a division, may allow the same fix. That has not been checked.
- This option does not replace D1. D1 decides what the compiler says while a kind is not yet tied to what the value is.

#### Proposed changes

- `compiler/src/main/kotlin/velle/translation/Unknowns.kt`: each kind says whether it depends on other records.
- `compiler/src/main/kotlin/velle/validation/ContradictingStatementsCheck.kt`: V39 and V40 emit a note for an answer that is not a proof, unless the reason is values not worked out and every one of them depends on other records.
- `compiler/src/test/kotlin/velle/ContradictingStatementsTest.kt`: a test that a condition reading only `exists` draws no note, a test that a condition reading `length` draws one, a test that a condition reading both draws one, and a test of the note with a prover made to answer that it reached its limit.
- `compiler/src/test/kotlin/velle/ContradictingStatementsNotesByCauseTest.kt`: brought from the first build's branch, pinning the count of notes for each cause and the count kept silent.
- The note speaks of consistency, not of records. The first build prints "could not tell whether any record can be a 'LongPost'". The note D1 builds says instead that the compiler could not confirm that the refinement `LongPost` is consistent, and why.
- `wiki/Normative/checks.md`, V39 and V40: the note, and the seven kinds for which there is none.
- The tests that pin what the example specs print, for each file that draws one of the 50 notes.

## 3. Work items

- [ ] Build what D1 decides.
