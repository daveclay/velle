# Prohibitions: peptides

The refinement map of the spec was built three times: with prohibitions off, with the prohibitions that no rule can move, which are the facts between two commits of a transaction (between), and with every prohibition, which are the facts in settled states and at the arrival of an act (all). A prohibition is a background fact about every record of its shape: the forbidden configuration does not hold for the record.

## Summary

| | off | between | all |
|---|---|---|---|
| empty refinements | 0 | 0 | 0 |
| base shapes with no record | 0 | 0 | 0 |
| prohibitions not used | 0 | 1 | 0 |
| questions | 288 | 342 | 342 |
| questions that hit the node limit | 0 | 0 | 0 |
| questions the tableau could not tell | 0 | 0 | 0 |
| time in ms | 275 | 326 | 315 |

Of the pairs that change, 0 gain a proof and 0 lose certainty: a pair "loses certainty" when a prohibition adds a fact that the tableau does not reason about exactly, so that an answer that was shown possible is now only "no clash found".

Pairs that change classification: 4 pairs from off to between, 0 pairs from between to all, 4 pairs from off to all.

## Empty refinements and base shapes

No refinement or base shape is empty under any setting.

## Pairs whose classification changes

| base | A | B | off | between | all | effect | prohibitions | what changed |
|---|---|---|---|---|---|---|---|---|
| Peptide | LabValidated | Deprioritized | not settled | partly overlap | partly overlap | other |  | between: LabValidated and Deprioritized together, now shown possible: a checked example of 13 records (Peptide, LabExperiment, GreenhouseTrial, GreenhouseTrial, AssayProtocol, GreenhouseProtocol, GreenhouseProtocol, Treatment, Treatment, GreenhousePlot, GreenhousePlot, GreenhousePlot, GreenhousePlot)<br>between: Deprioritized outside LabValidated, now shown possible: a checked example of 11 records (Peptide, GreenhouseTrial, GreenhouseTrial, GreenhouseProtocol, GreenhouseProtocol, Treatment, Treatment, GreenhousePlot, GreenhousePlot, GreenhousePlot, GreenhousePlot) |
| Peptide | GreenhouseValidated | Deprioritized | not settled | partly overlap | partly overlap | other |  | between: GreenhouseValidated and Deprioritized together, now shown possible: a checked example of 13 records (Peptide, GreenhouseResult, GreenhouseTrial, GreenhouseTrial, GreenhouseTrial, GreenhouseProtocol, GreenhouseProtocol, Treatment, Treatment, GreenhousePlot, GreenhousePlot, GreenhousePlot, GreenhousePlot)<br>between: Deprioritized outside GreenhouseValidated, now shown possible: a checked example of 11 records (Peptide, GreenhouseTrial, GreenhouseTrial, GreenhouseProtocol, GreenhouseProtocol, Treatment, Treatment, GreenhousePlot, GreenhousePlot, GreenhousePlot, GreenhousePlot) |
| Peptide | Deprioritized | FieldValidated | not settled | partly overlap | partly overlap | other |  | between: Deprioritized and FieldValidated together, now shown possible: a checked example of 15 records (Peptide, FieldTrial, GreenhouseTrial, GreenhouseTrial, FieldPlot, GreenhouseProtocol, GreenhouseProtocol, Treatment, Treatment, Harvest, FieldProtocol, GreenhousePlot, GreenhousePlot, GreenhousePlot, GreenhousePlot)<br>between: Deprioritized outside FieldValidated, now shown possible: a checked example of 11 records (Peptide, GreenhouseTrial, GreenhouseTrial, GreenhouseProtocol, GreenhouseProtocol, Treatment, Treatment, GreenhousePlot, GreenhousePlot, GreenhousePlot, GreenhousePlot) |
| GreenhouseTrial | CompleteTrial | EffectiveTrial | B is always an A, possibly the same records | B is always an A, strictly | B is always an A, strictly | other |  | between: CompleteTrial outside EffectiveTrial, now shown possible: a checked example of 5 records (GreenhouseTrial, GreenhouseProtocol, Treatment, GreenhousePlot, GreenhousePlot) |

## Prohibitions not used

Under all, the tableau cannot read:

- nothing.

Under between, the tableau also leaves out the prohibitions that a rule can move:

- 17: unique (plot, dayAfterTreatment). Left out because the rule ApplyVoid deletes PlotObservation records, which the prohibition reads as a collection of PlotObservation records.

## Prohibitions of the spec

- 1: never (Peptide where sequence == "")
- 2: never (AssayReading where (inhibitionPercent < 0) or (inhibitionPercent > 100))
- 3: never (AssayReading where hoursElapsed < 0)
- 4: never (PlotObservation where (recordedSeverity < 0) or (recordedSeverity > 100))
- 5: never (PlotObservation where dayAfterTreatment < 0)
- 6: never (PlotObservation where plot.trial is not TreatedTrial)
- 7: never (CorrectObservation where (correctedSeverity < 0) or (correctedSeverity > 100))
- 8: never (PlantTrial where trial is not PermittedTrial)
- 9: never (Scouting where (severity < 0) or (severity > 100))
- 10: never (Scouting where (incidencePercent < 0) or (incidencePercent > 100))
- 11: never (Harvest where yieldKgPerHa < 0)
- 12: never (PhytotoxicityReport where (severity < 1) or (severity > 5))
- 13: never (ApplyTreatment where trial is HaltedTrial)
- 14: never (CollectionTask where dayMark < 0)
- 15: unique (assay, hoursElapsed)
- 16: trial: one GreenhouseTrial unique
- 17: unique (plot, dayAfterTreatment)
- 18: unique (site, observedOn)
- 19: unique (plot, daysAfterPlanting)
