# Question: may a rule that reacts to the commit that freezes a field still write that field?

**Status: answered (2026-12-13).** The section "Answer" gives Velle's rule, and the solver follows the rule.

## Background

Reference §8, "Frozen fields", says:

> A write to a frozen field is illegal at any commit where the record was a member before the commit. The commit that makes it a member may still write, so a rule reacting to the `Issuance` can tidy a field in the same commit.

The normative evaluation model (`wiki/Normative/evaluation.md`) says that each rule firing is a commit of its own, and that each firing reads the state just before that firing's commit lands.

The two texts seem to give different answers for the example below.

## Example

```
shape Invoice {
    billingAddress: text
}

shape Issuance as act {
    invoice: one Invoice
}

shape IssuedInvoice = Invoice where exists Issuance for this {
    frozen billingAddress
}

-- When the invoice is issued, clean up the address one last time.
rule TidyOnIssue when Issuance {
    invoice.billingAddress = trim(invoice.billingAddress)
}
```

The author means that the address can be edited while the invoice is a draft, gets one last cleanup when the invoice is issued, and is locked after that.

## The two readings

1. The input commit lands the `Issuance`. As that commit lands, the invoice becomes a member of `IssuedInvoice`.
2. `TidyOnIssue` fires because an `Issuance` arrived.

- **The Reference reading.** The sentence "a rule reacting to the `Issuance` can tidy a field in the same commit" seems to describe `TidyOnIssue` exactly. On this reading, the tidy counts as part of the commit that makes the invoice a member, so the write is allowed.
- **The evaluation-model reading.** The firing of `TidyOnIssue` is a commit of its own, after the input commit. The firing reads a state in which the invoice is already a member of `IssuedInvoice`. On this reading, the invoice was a member before the firing's commit, so the write is illegal.

## The questions

1. When `TidyOnIssue` writes `billingAddress`, is the write allowed in Velle?
2. If the write is allowed, what exactly is the rule? Some candidates:
   - Any firing that the commit making the record a member sets off may write, at any depth of the transaction.
   - Only the direct reactions to that commit may write.
   - Something else, such as "only within the same transaction".
3. Does the same answer hold for a rule whose trigger is entering the refinement itself (`rule X when IssuedInvoice { ... }`), rather than the arriving `Issuance`?

## Why the answer matters

The condition solver currently follows the evaluation-model reading, so the solver would report `TidyOnIssue` as an error, confirmed in one step by issuing any invoice. If Velle allows the write, that report is a false alarm on a valid spec. The fix in the solver would then be narrow: allow a write when the firing was set off by the commit that made the record a member, within whatever limits the answer to question 2 sets.

## Answer (2026-12-13)

Velle refuses `TidyOnIssue` today. The compiler and the runtime both follow the evaluation-model reading. Nothing in the implementation matches the Reference sentence about "a rule reacting to the `Issuance`". The condition solver already follows the same reading, so the solver needs no change.

The full answer also gave the one exemption that Velle grants: the rule body that makes the record a member may write the frozen field in the same body, and the order of the statements in that body does not matter, because all the statements of a body land together (Reference §15 and evaluation.md). No firing that the entering commit sets off is exempt, at any depth, and a rule triggered by entering the refinement (`when IssuedInvoice`) is refused too.

On 2026-12-13 the solver was run on both orders of the exempt case (`invoice.issued = true` and the tidy of the address in one body of the issuing rule, with `never (Issue where invoice.issued)` at the door). The solver reports the write as safe in both orders, which matches the semantics. The Velle answer also reports that Velle's runtime refuses one of the two orders, which disagrees with the same semantics. That is a matter for Velle, not for this project.
