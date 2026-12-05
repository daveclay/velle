# OQ289 — V10 does not take a refusal over a transient act as given

**Status:** opened 2026-12-04 while bringing OQ53 up to date. Needs no decision. The cause is found and the build is listed in section 3. Nothing is built.

**In plain terms:** a request is turned away when its number is below zero, and a rule copies that number onto a stored record. The compiler says the rule can leave the stored record below zero, and shows a request that is always turned away. A spec that is right does not compile.

**See:** `checks.md` V10 (what the proof asks) and V40 (which prohibitions are checked at the act's own commit) · `evaluation.md`, "An exposed call" (the order in which a request is checked and its rules run) · Reference §21 (refusal, constraint, guarantee) · `working-docs/examples/survey/73-transient-refusal-not-assumed-refused.velle` (the spec that shows it) · `examples/pharmacy/pharmacy.velle`, act `SetReorderPoint` (where it was found) · OQ53 (finding P5 of the pharmacy pass, which this explains)

---

## 1. What runs today

`working-docs/examples/survey/73-transient-refusal-not-assumed-refused.velle`, compiled from `main` on 2026-12-04:

```
act Drug {
    name: text
    reorderPoint: integer
}

transient act SetReorderPoint {
    drug: one Drug
    newPoint: integer
}

never (SetReorderPoint where newPoint < 0)   -- a refusal: the request is turned away at its own commit

never (Drug where reorderPoint < 0)          -- a guarantee, since a rule assigns reorderPoint

rule ApplyReorderPoint when SetReorderPoint {
    drug.reorderPoint = newPoint   -- [V10]: "breaks it: firing for a SetReorderPoint with ... newPoint -1"
}
```

The compiler refuses it:

```
[V10] the 'never' (Drug where reorderPoint < 0) reads 'Drug.reorderPoint', which rule
'ApplyReorderPoint' assigns, so it is a guarantee the rules must keep, and rule
'ApplyReorderPoint' breaks it: firing for a SetReorderPoint with drug the Drug below and
newPoint -1, and a Drug with reorderPoint 0, it leaves a record the prohibition forbids
```

Three things are wrong with that.

- The rule never fires for a request with `newPoint -1`. The first prohibition turns that request away at its own commit, before any rule runs (`evaluation.md`, "An exposed call").
- The message says "breaks it", which the compiler says only when it has run the solver's example through the runtime and the runtime agreed (`checks.md` V9, "Shown wrong"). So that run does not test the refusal either.
- The same spec with `transient` taken off the act validates. `NeverProofTest`, "a rule that only adds a positive amount keeps a balance that never goes below zero", holds a spec of that kind: a bound on a durable act `Deposit` and a guarantee over `Account.balance`.

`examples/pharmacy/pharmacy.velle` works around it. It states the bound on the act only, `never (SetReorderPoint where reorderPoint < 0)`, and has no prohibition over `Drug.reorderPoint`, so the stored value has no stated bound. The comment above `SetReorderPoint` says a prohibition on the drug's field "would fail closed, since a rule writes it". That was true before OQ257. Today the proof exists and fails for this reason alone.

## 2. The cause

`assumedProhibitions` in `compiler/src/main/kotlin/velle/validation/NeverProofs.kt` chooses the prohibitions the solver may take as holding before the rule's body runs. Its first line leaves out every refusal:

```
val heldAtEveryStoredState = model.nevers.filter { prohibition -> !isRefusal(prohibition) && ... }
```

The name says why. A refusal is over a transient act, and a transient act is not part of the stored state, so a refusal is not something that holds "at every stored state". For a rule that fires with nobody asking, on a schedule or behind `after commit`, leaving refusals out is right: no request is in hand.

For a rule that fires inside a request's own transaction it is wrong. The request is there, and it passed every prohibition checked at its own commit. The function already keeps, for such a rule, the prohibitions over stored shapes that are checked at the act's own commit (`doorNevers`), which is why the durable act validates. A refusal checked at the act's own commit holds of the request in exactly the same way and is dropped.

The run of the solver's example through the runtime is given the same list (`NeverReplay.assumed` in `compiler/src/main/kotlin/velle/translation/Replay.kt`). It rejects an example whose records already meet an assumed prohibition (`brokenBefore`). With the refusal not in the list, it accepts the request with `newPoint -1` as a state the runtime reaches.

## 3. The build

One change: for a rule that fires inside a commit's transaction, the assumed prohibitions include the refusals checked at the act's own commit, as they include the constraints checked there.

What stays as it is:

- A rule that fires with nobody asking assumes no refusal. No request is in hand.
- A refusal that is checked where the transaction closes, because the handling of the request changes what it reads, is not assumed. It need not hold while the rules run. A spec that needs it assumed is a new question for Dave, and none is known.

Files:

- `compiler/src/main/kotlin/velle/validation/NeverProofs.kt`, `assumedProhibitions`: add the refusals among `doorNevers` for `FiringMoment.ANY`, and name the two lists for what each contains.
- `compiler/src/test/kotlin/velle/NeverProofTest.kt`: the spec of section 1 validates. The same spec without the refusal is shown to break the guarantee. A refusal checked where the transaction closes is not assumed.
- `compiler/src/test/kotlin/velle/translation/ProhibitionReplayTest.kt`: an example whose request meets an assumed refusal is not a state the runtime reaches.
- `wiki/Normative/checks.md` V10: say which prohibitions the proof takes as given for a rule fired by a request.
- `examples/pharmacy/pharmacy.velle`: add `never (Drug where reorderPoint < 0)` and rewrite the comment above `SetReorderPoint`.
- `working-docs/examples/survey/73-transient-refusal-not-assumed-refused.velle`: removed, since the test holds the spec.

## 4. Work items

- [x] Add the refusals checked at the act's own commit to the prohibitions `assumedProhibitions` returns for a rule that fires inside a commit's transaction.
- [x] Add the three tests to `NeverProofTest` and the one to `ProhibitionReplayTest` that section 3 names.
- [x] Check whether V26 and V29, which ask through the same function, change what they accept on any spec under `examples/` or the survey folder, and report each one that does. None does. Every spec under `examples/` and the survey folder was compiled on 2026-12-04 with and without the change, and the only spec whose messages differ is survey file 73, which loses its V10 message. V29 asks for a firing with nobody asking, which the change does not reach.
- [x] State in `checks.md` V10 which prohibitions the proof takes as given for a rule fired by a request.
- [x] Add `never (Drug where reorderPoint < 0)` to `examples/pharmacy/pharmacy.velle`, rewrite the comment above `SetReorderPoint`, and regenerate the example's output. The spec validates with it. The output is regenerated by `tools/work test` on `main` after the merge, never on the branch.
- [x] Try giving the act `CorrectEntry` of `examples/pharmacy/pharmacy.velle` back the fields the pharmacy pass took off it to keep `never (Prescription where quantity <= 0)` compiling (OQ53, finding P5), and report whether it now validates. Checked on 2026-12-04: it does not, for another reason. The field taken off was the quantity. With `quantity: integer` on `CorrectEntry`, `never (CorrectEntry where quantity <= 0)`, and `prescription.quantity = quantity` in rule `ApplyCorrection`, the compiler proves that `never (Prescription where quantity <= 0)` is kept and draws no message about it. It refuses the spec for `never (FillPrescription where quantity <= 0 or quantity > prescription.quantity)`: that refusal reads `Prescription.quantity`, which the rule would now assign, and V10 does not yet check a refusal that reads a field a rule assigns. With that half of the refusal taken out the spec validates. The example keeps its act, and the comment above `CorrectEntry` now gives this reason.
- [x] Remove survey file 73 and its row in the survey README once the test holds its spec. The file is removed on the branch, and `tools/work finish` removes its row. `NeverProofTest`, "a request turned away below zero keeps the stored value its rule copies at zero or more", holds its spec.
