# OQ328 — How the validator checks a condition that reads `count`, `sum`, or `length`

**Status:** opened 2026-12-08, when the investigation was moved out of OQ282. Needs Dave's decision once the investigation settles. No decision is written yet. The probe tests and the solver files cited below are on the branch `oq282`, where they were written before the move.

**In plain terms:** some Velle functions return a number worked out from what they are given. `count` and `sum` are given the records a condition picks, and `length` is given a text. Today the validator does not look at what goes into these functions, so the validator misses some conditions that contradict themselves. This OQ investigates whether and how the validator can check such a condition through what is passed into the functions.

**See:** `wiki/Normative/checks.md` V39, V40, and V41, the checks that ask the solver about a condition; `compiler/src/main/kotlin/velle/translation/ExpressionTranslation.kt`, where a condition becomes a question for the solver; `compiler/src/main/kotlin/velle/translation/Unknowns.kt`, the kinds of value the compiler does not work out; `statedOf` in `compiler/src/main/kotlin/velle/translation/TransactionQuestions.kt`, where V41 already counts over a fixed list of records; OQ282, which decides what V39 and V40 say in a note and depends on this OQ; OQ288 in the settled table of `working-docs/QUESTIONS.md`, which taught the solver `count`, `exists`, and `sum` over a named collection.

---

## The labels this file uses

- P1 to P5 are probes of what the compiler does today, each a test on the branch `oq282`. They are listed in section 1.
- P6 to P8 are probes of how a solver could be told what a count is given. They are listed in section 2.
- P9 is the depth 3 cases of P7 and P8 written in Velle and run through the compiler. P9 is listed in section 2.
- P10 is the search of the example systems and the survey specs for nested counts. P10 is listed in section 3, item 6.
- V39, V40, and V41 are checks in `wiki/Normative/checks.md`.
- Depth is defined in section 2: a count at depth 2 has a condition that itself reads a count.

## 1. What runs today

When the compiler turns a condition into a question for the solver, the compiler leaves some values unknown. The solver is free to choose an unknown value. Each unknown is a function of the record, and the function is told apart from other unknowns by the kind of value (one of 25 in `UnknownReason`) and by the condition's text as printed. Two reads with the same text therefore get the same value. Two reads with different texts get unrelated values, even when what the two reads are given is equal. Nothing ties an unknown to what the function was given.

`count`, `exists`, and `sum` over a named collection, such as `Payment for this`, are handled a little differently. Since OQ288 the compiler gives the collection one count, which `count`, `exists`, `is empty`, `is not empty`, and `is held` all read (`collectionThroughItsCount` and `heldThroughCounts` in `ExpressionTranslation.kt`). When `exists` holds, the compiler also brings in one sample record of the collection, and checks the collection's own filter on that record only. A `sum` in a condition is still a plain unknown.

The five probes pin what follows from that.

**P1. `exists` beside `count` is related.** `compiler/src/test/kotlin/velle/ExistsBesideCountProbeTest.kt`:

```velle
act Invoice { total: decimal }        -- a kept act
act Issuance { invoice: one Invoice } -- a kept act; `Issuance for this` is the Issuances of one Invoice

-- Accepted, with no message: the condition holds when an Issuance exists.
shape IssuedInvoice = Invoice where exists Issuance for this

-- Accepted, with no message: redundant, since a count above zero is what `exists` says.
shape IssuedInvoice = Invoice where exists Issuance for this and count(Issuance for this) > 0

-- Refused by V39: `exists` says the count is one or more, and the condition also says the count is zero.
shape IssuedInvoice = Invoice where exists Issuance for this and count(Issuance for this) == 0
```

**P2. The length of a text is not tied to the text.** `compiler/src/test/kotlin/velle/LengthOfTextProbeTest.kt`, over `act Post { body: text }` and `shape LongPost = Post where <condition>`:

| Condition | Contradicts itself? | What V39 does |
|---|---|---|
| `length(body) >= 40` | No | Accepts |
| `length(body) >= 40 and body == "short"` | Yes | Accepts, a contradiction missed |
| `length(body) < 0` | Yes | Accepts, a contradiction missed |
| `length(body) >= 40 and length(body) < 3` | Yes | Refuses |

The last row is refused only because both reads print the same text, `length(body)`, and so get the same value.

**P3. A `sum` is not related to the count of the same records.** `compiler/src/test/kotlin/velle/SumBesideCountProbeTest.kt`, over these declarations:

```velle
act Invoice { total: decimal }  -- a kept act
act Payment {                   -- a kept act; `Payment for this` is the Payments of one Invoice
    invoice: one Invoice
    amount: decimal
}
shape Odd = Invoice where <condition>  -- V39 asks whether the condition contradicts itself
```

| Condition | Contradicts itself? | What V39 does |
|---|---|---|
| `sum(Payment for this, amount) > 0` | No | Accepts |
| `count(Payment for this) == 0 and sum(Payment for this, amount) > 0` | Yes | Accepts, a contradiction missed |
| `not exists Payment for this and sum(Payment for this, amount) > 0` | Yes | Accepts, a contradiction missed |

**P4. Equal inputs with different texts get unrelated values.** `compiler/src/test/kotlin/velle/FreeValueBySpellingProbeTest.kt`, over `act Post { body: text  title: text  first: integer  second: integer }` and `shape Odd = Post where <condition>`:

| Condition | Contradicts itself? | What V39 does |
|---|---|---|
| `length(body) >= 40 and length(body) < 3` | Yes | Refuses |
| `body == title and length(body) >= 40 and length(title) < 3` | Yes | Accepts, a contradiction missed |
| `first / 2 > 10 and first / 2 < 3` | Yes | Refuses |
| `first == second and first / 2 > 10 and second / 2 < 3` | Yes | Accepts, a contradiction missed |

A division behaves like `length`: the compiler leaves `first / 2` unknown, and keys the unknown by its text.

**P5. A collection's own filter is checked only inside `exists`.** `compiler/src/test/kotlin/velle/CollectionFilterProbeTest.kt`, over the declarations of P3, with the filter `Payment where invoice == this and amount > 5 and amount < 3`, which no payment can meet:

| Condition | What V39 does |
|---|---|
| `exists (<filter>)` | Refuses |
| `not exists (<filter>)` | Accepts |
| `count(<filter>) >= 0` | Accepts |
| `sum(<filter>, amount) >= 0` | Accepts |

The filter is checked only through the sample record that `exists` brings in. Without `exists`, nothing checks the filter. Whether V39 should refuse the last three rows is not decided. A filter no record can meet makes `not exists` always true and the count always zero, so the condition does not contradict itself, but the filter does.

Taken together, the misses come from two places. An unknown is keyed by its text instead of by what the function is given (P3, P4), and what a function is given is never checked on its own (P2, P5).

## 2. How a solver could see what a count is given

A count is a function of the condition that picks its records. If the solver knew that two counts are given conditions that pick the same records, the solver could conclude that the two counts are equal, without knowing how to count. The probes of this section ask whether Z3, the solver the compiler uses, can be told that.

A count's depth is how far counts nest inside its condition. At depth 1 the condition reads only fields, as in "the payments of this invoice above 5". At depth 2 the condition reads a count, as in "the payments of this invoice that have at least one refund". At depth 3 that inner count's condition reads a count in turn, as in "the payments of this invoice that have a refund with at least one approval".

Every case asks one question: can one count be above zero while a second count is zero? Seven cases come in pairs:

- **Same records, spelled differently.** Both conditions pick the same records, written in different words or orders. The right answer is that no case exists.
- **Different records.** The conditions pick different records, such as payments above 5 and payments above 6. The right answer is that a case exists.
- **Invoices made equal.** At depth 1 only: the payments of this invoice and the payments of another invoice, with the two invoices stated equal outside the counts. The right answer is that no case exists.

The cases are written out in `compiler/src/test/resources/solver-probes/oq282/lambda_vs_forall.py`.

**P6. Through JavaSMT, the library the compiler uses to talk to Z3.** `compiler/src/test/kotlin/velle/solver/CountOfAConditionProbeTest.kt` states each condition as an array that holds, for every record, whether the record meets the condition, defined with `forall` ("for every record"). The depth 1 cases come out right. Z3 also accepts a lambda, a condition handed to a function directly, but JavaSMT 7.0.0, the latest release, fails with a `ClassCastException` when JavaSMT reads one, and the test pins that failure.

**P7. Lambda and `forall` compared.** `lambda_vs_forall.py` runs each case through the Z3 command line, at the step limit the compiler uses (200,000), and again at 100 times that limit when the first answer is unknown. Results are in `results.txt` beside the script, with the steps each answer took:

| Case | Right answer | Lambda | `forall` |
|---|---|---|---|
| Depth 1, same records | No case | No case, 1,756 | No case, 1,599 |
| Depth 1, different records | A case | Unknown at both limits | A case, 6,894 |
| Depth 1, invoices made equal | No case | No case, 568 | No case, 1,013 |
| Depth 2, same records | No case | No case, 3,772 | No case, 3,078 |
| Depth 2, different records | A case | Unknown at both limits | Unknown at both limits |
| Depth 3, same records | No case | Unknown at both limits | No case, 38,590 |
| Depth 3, different records | A case | Unknown at both limits | Unknown at both limits |

The lambda form is never better than `forall`, so a fork of JavaSMT to read lambdas would buy nothing these cases show. `forall` proves "no case" through depth 3, and cannot show that a case exists from depth 2 on.

**P8. A fixed number of candidate records.** `finite_candidates.py` gives each shape N candidate records, each of which may or may not be present. A count becomes the number of present candidates that meet the condition, with no `forall` and no lambda. The script adds one case: a condition that needs four payments of this invoice. Results are in `finite-results.txt` beside the script:

| Case | Right answer | N=1 | N=2 | N=3 | N=5 | N=8 |
|---|---|---|---|---|---|---|
| Depth 1, same records | No case | No case, 427 | No case, 1,079 | No case, 1,592 | No case, 2,759 | No case, 4,818 |
| Depth 1, different records | A case | A case, 445 | A case, 1,107 | A case, 1,529 | A case, 2,494 | A case, 3,926 |
| Depth 1, invoices made equal | No case | No case, 194 | No case, 456 | No case, 614 | No case, 930 | No case, 1,404 |
| Depth 2, same records | No case | No case, 300 | No case, 2,087 | No case, 4,425 | No case, 10,861 | No case, 36,228 |
| Depth 2, different records | A case | A case, 342 | A case, 2,427 | A case, 4,080 | A case, 17,214 | A case, 54,026 |
| Depth 3, same records | No case | No case, 422 | No case, 14,230 | No case, 43,441 | Unknown | Unknown |
| Depth 3, different records | A case | A case, 496 | A case, 2,372 | A case, 4,651 | A case, 9,136 | A case, 40,778 |
| Needs four payments | A case | No case, wrong, 44 | No case, wrong, 606 | No case, wrong, 1,042 | A case, 1,428 | A case, 2,346 |

Candidates find a case at every depth, often with one candidate of each shape. Their "no case" means only "no case among N candidates". The last row shows that answer being wrong when the condition needs more records than there are candidates. The work grows roughly as N to the power of the depth, and "no case" at depth 3 runs out of steps from N=5.

**What P7 and P8 show together.** Each encoding is strong where the other is weak. `forall` reasons about every possible record, so a "no case" from `forall` is a proof, and `forall` gives that answer through depth 3. Candidates build an example easily, so they show that a case exists at every depth. Neither probe ran the two together.

**P9. The depth 3 cases in Velle.** Four survey specs write the depth 3 cases of P7 and P8 as Velle and run them through the compiler as V39 sees them today. All four share these declarations:

```velle
act Invoice {
    total: decimal
}

act Payment {
    invoice: one Invoice              -- `payments` on an Invoice is the Payments that point at it
    amount: decimal
}

act Refund {
    payment: one Payment              -- `refunds` on a Payment is the Refunds that point at it
    amount: decimal
}

act Approval {
    refund: one Refund                -- `approvals` on a Refund is the Approvals that point at it
}

-- Depth 3: count(approvals) sits inside the condition of the count of refunds,
-- which sits inside the condition of the count of payments.
shape InvoiceWithApprovedRefund =
    Invoice where count(payments where count(refunds where count(approvals) > 0) > 0) > 0
```

Each spec states a condition on an Invoice. The first count in each condition is the depth 3 count above. The results come from `compiler/build/libs/compiler.jar` as built from `main` on 2026-12-09:

| Survey spec | The second count in the condition | Right answer | What V39 does |
|---|---|---|---|
| `working-docs/examples/survey/76-depth-3-count.velle` | None: the condition is the depth 3 count above zero | Accept | Accepts |
| `working-docs/examples/survey/76-depth-3-count-same-text-refused.velle` | The same count, in the same words, stated zero | Refuse | Refuses |
| `working-docs/examples/survey/76-depth-3-count-same-records-accepted.velle` | `count(payments where count(refunds where exists (approvals)) >= 1) == 0`, the same records in other words | Refuse | Accepts, a contradiction missed |
| `working-docs/examples/survey/76-depth-3-count-different-records.velle` | `count(payments where count(refunds where count(approvals) > 1) > 0) == 0`, different records | Accept | Accepts |

The second and third rows differ only in how the second count is spelled. V39 refuses the second row because the two counts print the same text and so get the same unknown value. V39 misses the third row for the same reason that P3 and P4 miss theirs: an unknown is keyed by its text. P9 shows that the miss holds at depth 3, which is where P7 and P8 found the solver work hardest.

Two spellings matter when writing such a spec. The condition must stay on one line, because the parser refuses a line that starts with `and` after a shape's condition. `exists` needs parentheses around a property name: the parser accepts `exists (approvals)` and refuses `exists approvals`.

P6 to P8 used a bare `count`, with no facts such as "zero or more". P7 and P8 ran on the Z3 command line, version 4.16.0, while the compiler carries 4.17.0.

## 3. What the investigation has not looked at

1. **`sum` under either encoding.** Over candidates, a sum is straightforward: add the amount of each present candidate that meets the condition. With `forall`, a sum needs a recursive definition, which Z3 handles poorly. If that holds, `forall` covers `count` and not `sum`.
2. **`length` may be a different kind of function.** `count` and `sum` are given a group of records. `length` is given one value, and Z3 has a theory of texts with its own length. Under that theory, the misses of P2 and P4 for `length` would be refused with no graph of what the functions are given. A division may be like `length` in that respect (P4).
3. **The case that needs four payments under `forall`.** P8 shows candidates answering that case wrongly. P7 never ran the case, so the claim that each encoding covers the other's weak side rests on one side only.
4. **The two encodings on one question.** Either the two run side by side and their answers are read together, or both go into one query. The interesting cases are those where the answers disagree, such as "no case among N" from candidates and "unknown" from `forall`.
5. **What V41 already does.** `statedOf` counts over a fixed list of named records. How V41 picks the length of that list, and whether V41 gives the same wrong "no case" when a condition needs more records than the list holds, is not known.
6. **How deep real specs go.** P10, `working-docs/examples/survey/count-nesting-depth.py`, measures how deep `count`, `exists`, and `sum` nest in the text of every spec under `examples/` and `working-docs/examples/survey/`. No example system goes past depth 2, and the only specs at depth 3 are the four of P9. The specs at depth 2 are `exists (this.drug.interactions where ...)` inside `exists (order.patient.prescriptions as other where ...)` in `examples/pharmacy/pharmacy.velle` (line 621), `shape HaltedTrial` in `examples/peptides/peptides.velle`, `shape LateEscalatedMember` in `examples/membership/membership.velle`, and the `never` over `Reading` in `working-docs/examples/survey/09-lookup-in-never-no-writer.velle`. P10 reads text only. A condition that names a shape whose own condition counts, such as `not exists OpenDelinquencyFlag for this` in `examples/membership/membership.velle`, nests deeper for the solver than the text shows, and P10 does not measure that.
7. **A count with facts, and the compiler's Z3.** The probes left `count` bare and ran Z3 4.16.0.

## 4. Work items

- [ ] Probe `sum` over candidates and over `forall` (section 3, item 1).
- [ ] Probe `length` and a division under Z3's theory of texts and of numbers (section 3, item 2).
- [ ] Run the case that needs four payments under `forall` (section 3, item 3).
- [ ] Probe the two encodings on the same questions, side by side and in one query (section 3, item 4).
- [ ] Read how `statedOf` picks its list of records for V41, and probe a condition that needs more records than the list holds (section 3, item 5).
- [ ] Measure how deep counts nest through named shapes in `examples/` and `working-docs/examples/survey/`, which P10 does not see (section 3, item 6).
