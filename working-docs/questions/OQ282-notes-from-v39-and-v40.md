# OQ282 — Which answers of V39 and V40 the compiler reports in a note

**Status:** opened 2026-12-01 as residue of OQ281. Needs Dave's decision: D1 awaits him. A first build was stopped before it was merged.

**In plain terms:** The compiler asks whether any record can meet a condition, and whether any request of an act can be accepted. Sometimes it cannot tell. Saying so every time prints about 190 notes on the example specs, nearly all for conditions a reader can see are fine.

**See:** `wiki/Normative/checks.md` V39, V40, and V41, the checks; `compiler/src/main/kotlin/velle/validation/ContradictingStatementsCheck.kt`, where V39 and V40 are written; the branch `oq282-every-answer-noted`, the first build.

---

## 1. What runs today

Labels used in this file: D1 is the one decision in section 2. V39, V40, and V41 are checks in `wiki/Normative/checks.md`.

V39 refuses a condition no record can meet. V40 refuses an act every record of which is forbidden. Each asks the solver, and each is silent unless the solver proves the error. V41 says so in a note when it cannot settle its question, and `velle validate` prints the note.

The first build of this OQ made V39 and V40 emit a note for every answer that is not a proof. It is on the branch `oq282-every-answer-noted`, with tests in `compiler/src/test/kotlin/velle/ContradictingStatementsTest.kt` on that branch. Over the specs under `examples/` and `working-docs/examples/survey/` it draws about 189 notes in 39 files, where V41 draws 17 in 10 files. `examples/peptides/peptides.velle` goes from 5 notes to 37 and `examples/billing/billing.velle` from none to 8.

The notes have two causes, and neither is a hard question:

- **178 notes: a value the compiler does not work out.** The solver finds a record that meets the condition, and the compiler then runs the runtime on that record to confirm it. The record comes with no other stored records, so a condition that reads `exists`, `count`, a sum, or a collection is not confirmed. The compiler has no sign of a contradiction. It only failed to build the example.
- **11 notes, all V40: the record the solver found holds a value no field can hold**, so the example could not be built.
- **No note** comes from the solver reaching its step limit.

```velle
-- examples/billing/billing.velle, cut to one refinement

act Invoice { total: decimal }           -- a kept act

shape Issuance { invoice: one Invoice }  -- made by a rule when an invoice is issued

-- The solver finds an Invoice that meets this. The compiler cannot confirm it, because
-- the record the solver gave comes with no Issuance. The first build prints:
--   [V39] the compiler could not tell whether any record can be a 'IssuedInvoice', because it
--   does not work out the value of `exists Issuance for this`, since it does not reason about
--   which records exist
shape IssuedInvoice = Invoice where exists Issuance for this
```

## 2. What to decide

### D1. V39 and V40 print a note only when the solver gives up

Do V39 and V40 print a note only when the solver reaches its step limit, and stay silent when the solver found a record that meets the condition and the compiler could not confirm it?

Recommendation: yes. When the solver finds a record that meets the condition, nothing suggests the spec contradicts itself. The 189 notes are one gap in Velle, said 189 times: the step that confirms an example does not supply the stored records an `exists` or a `count` reads. One work item states that gap better than a note on every refinement.

**If we do it**
- Pro: a note from V39 or V40 means the compiler truly stopped short of an answer.
- Pro: the notes of V41, which are about flows of several rules, are not buried.
- Con: today no example spec reaches the step limit, so V39 and V40 print no note at all. A gap in what the solver follows shows only in the work item, not in `velle validate`.

**If we don't, and every answer that is not a proof prints a note**
- Pro: every case in which the compiler did not confirm a condition is in front of you while you work on Velle, which is what you asked of the notes on 2026-12-01.
- Con: about 189 notes on the example specs. A product owner reads "could not tell" about `Invoice where exists Issuance for this`, which they can see is fine.
- Con: 6 tests that pin what the example specs print change, among them the test that `examples/billing/billing.velle` validates with nothing more to say.

**A third way: fix the gap first**
- Teach the confirming step to supply the stored records an `exists` or a `count` needs. Then most conditions are confirmed, and a note for every remaining answer is rare enough to read.
- Pro: the accurate fix. Con: a larger change in `compiler/src/main/kotlin/velle/translation/`, in the same files OQ283 is changing now.

#### Proposed changes

- `compiler/src/main/kotlin/velle/validation/ContradictingStatementsCheck.kt`: V39 and V40 emit a note when the answer is that the solver reached its step limit, and for no other answer.
- `compiler/src/test/kotlin/velle/ContradictingStatementsTest.kt`: a test that a condition reading `exists` draws no note, and a test of the note with a prover made to answer that it reached its limit.
- `wiki/Normative/checks.md`, V39 and V40: one sentence each on the note.
- A new OQ for the gap: the step that confirms an example supplies the stored records the condition reads.

## 3. Work items

- [ ] Build what D1 decides.
