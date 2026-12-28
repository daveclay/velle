# The validator with the prover, with and without Z3

Written by `conditionsolver.engine.ValidationComparison`.
Each spec is validated twice, both times with the prover. In the first run Z3 answers every question that the prover leaves to Z3. In the second run every question asked of Z3 is answered "could not tell", as if Z3 were gone. Every difference is a question that only Z3 settles today, which removing Z3 would lose.

## Summary

- Specs compared: 306.
- Specs whose diagnostics are the same in both runs: 306.
- Specs whose diagnostics differ: 0.
- Specs that did not reach the validator under one engine or both: 3.
  - With Z3 behind the prover, `working-docs/examples/survey/08-timestamp-field-name-refused.velle`: VelleSyntaxError: expected LIDENT, found KW('timestamp') (at 4:5)
  - With the prover alone, `working-docs/examples/survey/08-timestamp-field-name-refused.velle`: VelleSyntaxError: expected LIDENT, found KW('timestamp') (at 4:5)
  - With Z3 behind the prover, `working-docs/examples/survey/43-tolerates-names-oq-tag-refused.velle`: VelleSyntaxError: a never signs 'tolerates contention' only (OQ40), found LIDENT('loss') (at 12:44)
  - With the prover alone, `working-docs/examples/survey/43-tolerates-names-oq-tag-refused.velle`: VelleSyntaxError: a never signs 'tolerates contention' only (OQ40), found LIDENT('loss') (at 12:44)
  - With Z3 behind the prover, `working-docs/examples/survey/65-taker-without-body-refused.velle`: VelleSyntaxError: expected '{' after 'is Ask' — a shape that takes another's declarations has a body of its own, found NEWLINE('
  - With the prover alone, `working-docs/examples/survey/65-taker-without-body-refused.velle`: VelleSyntaxError: expected '{' after 'is Ask' — a shape that takes another's declarations has a body of its own, found NEWLINE('
- Time spent validating: 59 seconds with Z3 behind the prover, 55 seconds with the prover alone.
- The specs that took longest with the prover alone:
  - `condition-solver/mutants/membership/mem-open-flag-created-twice.velle`: 36100 ms, against 36756 ms with Z3 behind the prover.
  - `condition-solver/mutants/membership/mem-flag-offbyone.velle`: 8955 ms, against 9404 ms with Z3 behind the prover.
  - `condition-solver/mutants/pharmacy/ph-fill-dispensable-received.velle`: 1359 ms, against 1377 ms with Z3 behind the prover.
  - `condition-solver/mutants/pharmacy/ph-correction-dropped-write.velle`: 1273 ms, against 1944 ms with Z3 behind the prover.
  - `condition-solver/mutants/pharmacy/ph-reorder-refusal-offbyone.velle`: 1211 ms, against 1203 ms with Z3 behind the prover.
  - `examples/pharmacy/pharmacy.velle`: 1185 ms, against 1231 ms with Z3 behind the prover.
  - `condition-solver/mutants/pharmacy/ph-reorder-write-minus-one.velle`: 1169 ms, against 1173 ms with Z3 behind the prover.
  - `condition-solver/mutants/membership/mem-open-guard-dropped.velle`: 726 ms, against 753 ms with Z3 behind the prover.

## Specs whose verdict changes

A spec compiles when the validator reports no error. Advisories and notices do not stop a spec compiling.

None.

## Differences by check

A diagnostic that only one run gives is paired with a diagnostic of the same check that only the other run gives in the same spec, when there is one.
A message that says "cannot prove" is one where the run settled the question neither way.

| Check | What differs | Diagnostics |
|---|---|---|

## Differences by spec

