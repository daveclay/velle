# Refusals: peptides

A constraint is a `never` or a `requires` over a kept shape, and the constraint must hold in the settled state at the end of a transaction. A required reference that points at a record also holds that record in place. A rule can write a state that a constraint refuses, and Velle then rolls the whole transaction back, including the act that started the transaction, and keeps no record of the refusal. A prohibition over a transient act is different: Velle checks the prohibition once, when the act arrives, so no rule can break the prohibition. For each rule and each constraint that the rule moves, the tableau asked two questions, starting from a state that the rule can read with the trigger of the rule holding. The first question is whether the state that the rule writes can meet the forbidden configuration. When the answer is yes, the second question is whether the rule can also write a state outside the forbidden configuration. A spec is invalid only when the spec contradicts itself whatever the input, so only a rule for which the second answer is no is an error: every firing of the rule leaves a state that the constraint refuses, and the rule can never succeed. When the second answer is yes, some input is refused when the transaction ends instead of at the door, and the report sorts those inputs by what the author probably expected. The report lists two kinds by default, because the author may not have seen them coming. In the first kind, a refusal of the act checks a value that the constraint also reads, and some inputs pass that refusal and are still refused at the end. In the second kind, no refusal reads the value, although the constraint depends only on fields of the act and on literals, so the door could decide the answer from the input alone. Every other input that is refused at the end depends on the books, for example on a key, a count, a held reference, or a field of another record. Such a refusal cannot move to the door, and a spec often means it. The report counts those inputs and lists them only when the command runs with `--all-inputs`. None of these cases is an error.

## Summary

| answer | questions |
|---|---|
| error | 0 |
| inputs refused at transaction end: door refusal with a gap | 0 |
| inputs refused at transaction end: value check that the door could make | 0 |
| inputs refused at transaction end: depend on the books | 0 |
| rule can never fire | 0 |
| could not tell | 0 |
| safe | 1 |
| writes against undeletable and frozen: error | 0 |
| writes against undeletable and frozen: could not tell | 0 |
| writes against undeletable and frozen: safe | 4 |
| required fields given an empty selection: error | 0 |
| required fields given an empty selection: the act can come back refused | 0 |
| required fields given an empty selection: could not tell | 0 |
| required fields given an empty selection: safe | 3 |

The tableau took 74 ms. The witness searches added 0 ms (at most 12 steps and 10 seconds for each search).

The witness rule: an error or a scheduled error stays an error only when a sequence of transactions from empty books, run by the concrete run, reaches a state from which the finding ends forbidden. The sequence is the witness, and the sections below show the witness as the proof. A finding without a witness becomes "could not tell", with the reason that stopped the search. No finding of this spec was turned into "could not tell" in this way.

## Errors

None.

## Scheduled rules: a firing can end in a forbidden state

None.

## Inputs that the door check leaves to the end of the transaction: a refusal with a gap

None.

## Inputs that the door check leaves to the end of the transaction: a value check that the door could make

None.

## Inputs refused when the transaction ends because of the books

None.

## Could not tell

None.

## Rules that can never fire

None.

## Writes that an undeletable or frozen refinement forbids

A refinement can declare `undeletable`, which forbids every rule to delete a record while the record is a member, and `frozen`, which forbids every rule to write the named fields (or every stored field, for a bare `frozen`) of a record that was a member before the commit. These gates limit what the rules may do. They do not describe a state that an act is refused into, so the test is strict: one firing of a rule that meets a member is an error, even when other firings of the rule write harmlessly. Only a firing that can happen counts. Membership is judged in the state that the firing reads, so the question for the tableau is whether the trigger of the rule can hold together with membership in the refinement. When the tableau says no, the write is safe. Otherwise the finding is a suspected error, and it is an error only when the witness search finds a sequence of transactions from empty books that reaches a state in which the rule fires on a member.

4 of 4 pairs of a write and a gate are safe.

| rule | write | refinement | gate | why safe |
|---|---|---|---|---|
| ApplyVoid | the deletion of observation | LockedObservation | undeletable | The trigger of the rule cannot hold together with membership in LockedObservation, in the state that the firing reads. this.observation must be a LockedObservation (from part 2), and must not be one (from part 1, through the definition of ApplicableVoid). |
| ApplyMove | the assignment plot.bench | TreatedPlot | frozen | The trigger of the rule cannot hold together with membership in TreatedPlot, in the state that the firing reads. this.plot must be a TreatedPlot (from part 2), and must not be one (from part 1, through the definition of ApplicableMove). |
| ApplyReschedule | the assignment task.dueOn | DoneTask | frozen | The trigger of the rule cannot hold together with membership in DoneTask, in the state that the firing reads. this.task must be a DoneTask (from part 2), and must not be one (from part 1, through the definition of ApplicableReschedule). |
| ApplyCancel | the deletion of task | DoneTask | undeletable | The trigger of the rule cannot hold together with membership in DoneTask, in the state that the firing reads. this.task must be a DoneTask (from part 2), and must not be one (from part 1, through the definition of ApplicableCancel). |

## Required fields that a selection may leave empty

A rule may fill a required field with a selection (`first(...)`, `latest(...)`, `(Shape for expr)`, or a key filter), by a `from` block, by an assignment, or through the `initially` of the field. When the selection matches nothing, the value is absent, and a required field cannot hold an absence, so the firing fails (Reference section 14). A firing inside the transaction of an act undoes the commit, and the act comes back refused. A firing `after commit` starts a transaction of its own: that transaction is undone, the commit of the act is kept, and the result of the act reports the failure. A firing on a schedule fails again at the next tick. The selection is read in the state before the commit of the firing, so the question for the tableau is whether the trigger of the rule can hold together with an empty selection in that state, with the prohibitions and the facts proven from the rules assumed. A rule that names a schedule (with or without `after commit`) gets the strict test, and so does a rule that fires inside a transaction that such a rule started: one reachable failing firing is an error, because the whole transaction is undone and the start fails again at its next try. Any other rule, including a rule with only `after commit`, is an error only when every firing fails; otherwise the answer is neutral, "the act can come back refused". An error needs a witness: a sequence of transactions from empty books that reaches a failing firing. Without a witness the answer is "could not tell".

3 of 3 fills are safe.

| rule | field | how the rule fills the field | why safe |
|---|---|---|---|
| ApplyCorrection | previousSeverity | the creation of a ObservationCorrection record fills previousSeverity with observation.diseaseSeverity | The trigger of the rule cannot hold together with an empty selection in the state that the firing reads. this.observation must have no ObservationCorrection records related to it (from part 2), but an ObservationCorrection of this.observation is required (from part 2). |
| ApplyVoid | diseaseSeverity | the creation of a VoidRecord record fills diseaseSeverity with observation.diseaseSeverity | The trigger of the rule cannot hold together with an empty selection in the state that the firing reads. this.observation must have no ObservationCorrection records related to it (from part 2), but an ObservationCorrection of this.observation is required (from part 2). |
| OpenClimateExcursion | temperature | the creation of a ClimateExcursion record fills temperature with latest(climateReadings by recordedAt).temperature | The trigger of the rule cannot hold together with an empty selection in any state of a transaction, given what every commit keeps. this must have no ClimateReading records related to it (from part 2), but a ClimateReading of this is required (from part 1, through the definition of OutOfBand). |

## Safe

For each pair below, the tableau showed that the written state never meets the forbidden configuration, given the state that the rule reads.

| rule | constraint | write | state read |
|---|---|---|---|
| ApplyVoid | 17: unique (plot, dayAfterTreatment) | deleting PlotObservation records | all |

## Bounds proven from the rules

Each bound below holds for every record of the shape in every state that the acts and the rules can produce, between the commits of a transaction too, although no prohibition states the bound. The proof is by induction: every way that a record of the shape comes to exist gives the field a value within the bound, and every write to the field keeps the bound when the old value meets the bound. A write that keeps the bound is asked with the trigger of the rule and the state that the rule reads. The questions above use each bound as a fact about the records involved, in the same way as a prohibition, and an example of the report meets every bound that the question used. A bound that is proven late may rest on a bound that is proven earlier.

- **AssayReading.inhibitionPercent >= 0**
  - Creator: the act AssayReading: the prohibitions about AssayReading give inhibitionPercent >= 0.
  - Writer: no rule writes AssayReading.inhibitionPercent.

- **AssayReading.inhibitionPercent <= 100**
  - Creator: the act AssayReading: the prohibitions about AssayReading give inhibitionPercent <= 100.
  - Writer: no rule writes AssayReading.inhibitionPercent.

- **AssayReading.hoursElapsed >= 0**
  - Creator: the act AssayReading: the prohibitions about AssayReading give hoursElapsed >= 0.
  - Writer: no rule writes AssayReading.hoursElapsed.

- **PlotObservation.recordedSeverity >= 0**
  - Creator: the act PlotObservation: the prohibitions about PlotObservation give recordedSeverity >= 0.
  - Writer: no rule writes PlotObservation.recordedSeverity.

- **PlotObservation.recordedSeverity <= 100**
  - Creator: the act PlotObservation: the prohibitions about PlotObservation give recordedSeverity <= 100.
  - Writer: no rule writes PlotObservation.recordedSeverity.

- **PlotObservation.dayAfterTreatment >= 0**
  - Creator: the act PlotObservation: the prohibitions about PlotObservation give dayAfterTreatment >= 0.
  - Writer: no rule writes PlotObservation.dayAfterTreatment.

- **Scouting.severity >= 0**
  - Creator: the act Scouting: the prohibitions about Scouting give severity >= 0.
  - Writer: no rule writes Scouting.severity.

- **Scouting.severity <= 100**
  - Creator: the act Scouting: the prohibitions about Scouting give severity <= 100.
  - Writer: no rule writes Scouting.severity.

- **Scouting.incidencePercent >= 0**
  - Creator: the act Scouting: the prohibitions about Scouting give incidencePercent >= 0.
  - Writer: no rule writes Scouting.incidencePercent.

- **Scouting.incidencePercent <= 100**
  - Creator: the act Scouting: the prohibitions about Scouting give incidencePercent <= 100.
  - Writer: no rule writes Scouting.incidencePercent.

- **Harvest.yieldKgPerHa >= 0**
  - Creator: the act Harvest: the prohibitions about Harvest give yieldKgPerHa >= 0.
  - Writer: no rule writes Harvest.yieldKgPerHa.

- **PhytotoxicityReport.severity >= 1**
  - Creator: the act PhytotoxicityReport: the prohibitions about PhytotoxicityReport give severity >= 1.
  - Writer: no rule writes PhytotoxicityReport.severity.

- **PhytotoxicityReport.severity <= 5**
  - Creator: the act PhytotoxicityReport: the prohibitions about PhytotoxicityReport give severity <= 5.
  - Writer: no rule writes PhytotoxicityReport.severity.

- **CollectionTask.dayMark >= 0**
  - Creator: the act CollectionTask: the prohibitions about CollectionTask give dayMark >= 0.
  - Writer: no rule writes CollectionTask.dayMark.

- **ObservationCorrection.correctedSeverity >= 0**
  - Creator: rule ApplyCorrection creates ObservationCorrection with correctedSeverity = correctedSeverity, which never breaks the bound (using the prohibition 7: never (CorrectObservation where (correctedSeverity < 0) or (correctedSeverity > 100))).
  - Writer: no rule writes ObservationCorrection.correctedSeverity.

- **ObservationCorrection.correctedSeverity <= 100**
  - Creator: rule ApplyCorrection creates ObservationCorrection with correctedSeverity = correctedSeverity, which never breaks the bound (using the prohibition 7: never (CorrectObservation where (correctedSeverity < 0) or (correctedSeverity > 100))).
  - Writer: no rule writes ObservationCorrection.correctedSeverity.

- **ObservationCorrection.previousSeverity >= 0** (proven in pass 2, using the bounds proven before)
  - Creator: rule ApplyCorrection creates ObservationCorrection with previousSeverity = observation.diseaseSeverity, which never breaks the bound.
  - Writer: no rule writes ObservationCorrection.previousSeverity.

- **ObservationCorrection.previousSeverity <= 100** (proven in pass 2, using the bounds proven before)
  - Creator: rule ApplyCorrection creates ObservationCorrection with previousSeverity = observation.diseaseSeverity, which never breaks the bound.
  - Writer: no rule writes ObservationCorrection.previousSeverity.

## Facts proven from the rules

None. No answer was left that a fact about the books could change.

## Advisory: constraints that the rules already guarantee

None.

## Advisory: refusals that duplicate a constraint

None.

## Advisory: what a constraint allows

None.

## Advisory: a rule that can create a second record for the same member

None.

## Advisory: a refusal on one act that another path to the same state lacks

None.

## Advisories that the tableau could not decide

None.

## Constraints that the tableau cannot read

None.
