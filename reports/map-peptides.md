# Refinement map: peptides

The map took 626 ms, with prohibitions set to all. Every relationship below is proven by the tableau, or shown by one of the tableau's sketches. Anything else is reported as not settled.

Closing: 102 questions tried to close collections, 102 ended in a checked example, 0 did not, 11 members were added, 0 stopped at a cap, 267 ms.

## Assay

Assay has 1 refinement. There are no pairs to compare.

### Hierarchy

- CompletedAssay

### Pairs

There are no pairs to compare.

### Diagram

```mermaid
graph TD
  CompletedAssay["CompletedAssay"]
```

## LabExperiment

LabExperiment has 1 refinement. There are no pairs to compare.

### Hierarchy

- HitExperiment

### Pairs

There are no pairs to compare.

### Diagram

```mermaid
graph TD
  HitExperiment["HitExperiment"]
```

## Peptide

Peptide has 4 refinements. 6 pairs partly overlap.

### Hierarchy

- LabValidated
- GreenhouseValidated
- Deprioritized
- FieldValidated

### Pairs

| A | B | relationship | evidence |
|---|---|---|---|
| LabValidated | GreenhouseValidated | LabValidated and GreenhouseValidated partly overlap. | Shown possible, LabValidated and GreenhouseValidated together: a checked example of 5 records (Peptide, LabExperiment, GreenhouseResult, GreenhouseTrial, AssayProtocol)<br>Shown possible, LabValidated outside GreenhouseValidated: a checked example of 3 records (Peptide, LabExperiment, AssayProtocol)<br>Shown possible, GreenhouseValidated outside LabValidated: a checked example of 3 records (Peptide, GreenhouseResult, GreenhouseTrial)<br>Shown possible, outside both: a checked example of 1 record (Peptide)<br>Example, LabValidated and GreenhouseValidated together: #0 Peptide (this): code="text 1", sequence="text 2"; #1 LabExperiment (a LabExperiment of this): peptide=#0, pathogen=#5, protocol=#4; #2 GreenhouseResult (a GreenhouseResult): efficacy=0, effective=true, recordedOn=2024-10-04T00:00, trial=#3; #3 GreenhouseTrial (a GreenhouseResult.trial): requestKey="text 5", approvedOn=2024-10-04T00:00, peptide=#0; #4 AssayProtocol (a LabExperiment of this.protocol): name="text... |
| LabValidated | Deprioritized | LabValidated and Deprioritized partly overlap. | Shown possible, LabValidated and Deprioritized together: a checked example of 13 records (Peptide, LabExperiment, GreenhouseTrial, GreenhouseTrial, AssayProtocol, GreenhouseProtocol, GreenhouseProtocol, Treatment, Treatment, GreenhousePlot, GreenhousePlot, GreenhousePlot, GreenhousePlot)<br>Shown possible, LabValidated outside Deprioritized: a checked example of 3 records (Peptide, LabExperiment, AssayProtocol)<br>Shown possible, Deprioritized outside LabValidated: a checked example of 11 records (Peptide, GreenhouseTrial, GreenhouseTrial, GreenhouseProtocol, GreenhouseProtocol, Treatment, Treatment, GreenhousePlot, GreenhousePlot, GreenhousePlot, GreenhousePlot)<br>Shown possible, outside both: a checked example of 1 record (Peptide)<br>Example, LabValidated and Deprioritized together: #0 Peptide (this): code="text 1", sequence="text 2", greenhouseTrials=[#2, #3]; #1 LabExperiment (a LabExperiment of this): peptide=#0, protocol=#4; #2 GreenhouseTrial (a GreenhouseTrial of this): requestKey="text 3", approvedOn=2024-10-04T00:00, protocol=#5, controlPlots=[#9], treatedPlots=[#11]; #3 GreenhouseTrial (a second GreenhouseTrial of this): requestKey="text 4", approvedOn=2024-10-04T00:00, protocol=#6,... |
| LabValidated | FieldValidated | LabValidated and FieldValidated partly overlap. | Shown possible, LabValidated and FieldValidated together: a checked example of 7 records (Peptide, LabExperiment, FieldTrial, AssayProtocol, FieldPlot, Harvest, FieldProtocol)<br>Shown possible, LabValidated outside FieldValidated: a checked example of 3 records (Peptide, LabExperiment, AssayProtocol)<br>Shown possible, FieldValidated outside LabValidated: a checked example of 5 records (Peptide, FieldTrial, FieldPlot, Harvest, FieldProtocol)<br>Shown possible, outside both: a checked example of 1 record (Peptide)<br>Example, LabValidated and FieldValidated together: #0 Peptide (this): code="text 1", sequence="text 2", fieldTrials=[#2]; #1 LabExperiment (a LabExperiment of this): peptide=#0, pathogen=#7, protocol=#3; #2 FieldTrial (a FieldTrial of this): requestKey="text 5", approvedOn=2024-10-04T00:00, protocol=#6; #3 AssayProtocol (a LabExperiment of this.protocol): name="text 6", durationHours=0, replicates=0, hitThreshold=0; #4 FieldPlot (a FieldPlot of a FieldTrial of thi... |
| GreenhouseValidated | Deprioritized | GreenhouseValidated and Deprioritized partly overlap. | Shown possible, GreenhouseValidated and Deprioritized together: a checked example of 13 records (Peptide, GreenhouseResult, GreenhouseTrial, GreenhouseTrial, GreenhouseTrial, GreenhouseProtocol, GreenhouseProtocol, Treatment, Treatment, GreenhousePlot, GreenhousePlot, GreenhousePlot, GreenhousePlot)<br>Shown possible, GreenhouseValidated outside Deprioritized: a checked example of 3 records (Peptide, GreenhouseResult, GreenhouseTrial)<br>Shown possible, Deprioritized outside GreenhouseValidated: a checked example of 11 records (Peptide, GreenhouseTrial, GreenhouseTrial, GreenhouseProtocol, GreenhouseProtocol, Treatment, Treatment, GreenhousePlot, GreenhousePlot, GreenhousePlot, GreenhousePlot)<br>Shown possible, outside both: a checked example of 1 record (Peptide)<br>Example, GreenhouseValidated and Deprioritized together: #0 Peptide (this): code="text 1", sequence="text 2", greenhouseTrials=[#3, #4]; #1 GreenhouseResult (a GreenhouseResult): efficacy=0, effective=true, recordedOn=2024-10-04T00:00, trial=#2; #2 GreenhouseTrial (a GreenhouseResult.trial): requestKey="text 3", approvedOn=2024-10-04T00:00, peptide=#0; #3 GreenhouseTrial (a GreenhouseTrial of this): requestKey="text 4", approvedOn=2024-10-04T00:00, protocol=#5, controlP... |
| GreenhouseValidated | FieldValidated | GreenhouseValidated and FieldValidated partly overlap. | Shown possible, GreenhouseValidated and FieldValidated together: a checked example of 7 records (Peptide, GreenhouseResult, FieldTrial, GreenhouseTrial, FieldPlot, Harvest, FieldProtocol)<br>Shown possible, GreenhouseValidated outside FieldValidated: a checked example of 3 records (Peptide, GreenhouseResult, GreenhouseTrial)<br>Shown possible, FieldValidated outside GreenhouseValidated: a checked example of 5 records (Peptide, FieldTrial, FieldPlot, Harvest, FieldProtocol)<br>Shown possible, outside both: a checked example of 1 record (Peptide)<br>Example, GreenhouseValidated and FieldValidated together: #0 Peptide (this): code="text 1", sequence="text 2", fieldTrials=[#2]; #1 GreenhouseResult (a GreenhouseResult): efficacy=0, effective=true, recordedOn=2024-10-04T00:00, trial=#3; #2 FieldTrial (a FieldTrial of this): requestKey="text 3", approvedOn=2024-10-04T00:00, protocol=#6; #3 GreenhouseTrial (a GreenhouseResult.trial): requestKey="text 4", approvedOn=2024-10-04T00:00, peptide=#0; #4 FieldPlot (a FieldPlot o... |
| Deprioritized | FieldValidated | Deprioritized and FieldValidated partly overlap. | Shown possible, Deprioritized and FieldValidated together: a checked example of 15 records (Peptide, FieldTrial, GreenhouseTrial, GreenhouseTrial, FieldPlot, GreenhouseProtocol, GreenhouseProtocol, Treatment, Treatment, Harvest, FieldProtocol, GreenhousePlot, GreenhousePlot, GreenhousePlot, GreenhousePlot)<br>Shown possible, Deprioritized outside FieldValidated: a checked example of 11 records (Peptide, GreenhouseTrial, GreenhouseTrial, GreenhouseProtocol, GreenhouseProtocol, Treatment, Treatment, GreenhousePlot, GreenhousePlot, GreenhousePlot, GreenhousePlot)<br>Shown possible, FieldValidated outside Deprioritized: a checked example of 5 records (Peptide, FieldTrial, FieldPlot, Harvest, FieldProtocol)<br>Shown possible, outside both: a checked example of 1 record (Peptide)<br>Example, Deprioritized and FieldValidated together: #0 Peptide (this): code="text 1", sequence="text 2", fieldTrials=[#1], greenhouseTrials=[#2, #3]; #1 FieldTrial (a FieldTrial of this): requestKey="text 3", approvedOn=2024-10-04T00:00, protocol=#10; #2 GreenhouseTrial (a GreenhouseTrial of this): requestKey="text 4", approvedOn=2024-10-04T00:00, protocol=#5, controlPlots=[#11], treatedPlots=[#13]; #3 GreenhouseTrial (a second GreenhouseTrial of this): requestKey=... |

### Diagram

```mermaid
graph TD
  LabValidated["LabValidated"]
  GreenhouseValidated["GreenhouseValidated"]
  Deprioritized["Deprioritized"]
  FieldValidated["FieldValidated"]
```

## RequestGreenhouseTrial

RequestGreenhouseTrial has 2 refinements. 1 pair splits the RequestGreenhouseTrial records between them.

### Hierarchy

- ApprovedGreenhouseRequest
- RefusedGreenhouseRequest

### Pairs

| A | B | relationship | evidence |
|---|---|---|---|
| ApprovedGreenhouseRequest | RefusedGreenhouseRequest | ApprovedGreenhouseRequest and RefusedGreenhouseRequest split the records between them: every record is in exactly one of the two. | Proven impossible, ApprovedGreenhouseRequest and RefusedGreenhouseRequest together: a LabExperiment of this.peptide.pathogen != a LabExperiment of this.peptide.pathogen must hold (from part 2, through the definition of RefusedGreenhouseRequest), but a value is never different from itself.<br>Shown possible, ApprovedGreenhouseRequest outside RefusedGreenhouseRequest: a checked example of 5 records (RequestGreenhouseTrial, Peptide, LabExperiment, Pathogen, AssayProtocol)<br>Shown possible, RefusedGreenhouseRequest outside ApprovedGreenhouseRequest: a checked example of 2 records (RequestGreenhouseTrial, Peptide)<br>Proven impossible, outside both: a LabExperiment of this.peptide.pathogen != a LabExperiment of this.peptide.pathogen must hold (from part 1, through the negation of the definition of ApprovedGreenhouseRequest), but a value is never different from it...<br>Example, ApprovedGreenhouseRequest outside RefusedGreenhouseRequest: #0 RequestGreenhouseTrial (this): requestKey="text 1", peptide=#1, pathogen=#3, greenhouse=#5, protocol=#6; #1 Peptide (this.peptide): code="text 4", sequence="text 5"; #2 LabExperiment (a LabExperiment of this.peptide): peptide=#1, pathogen=#3, protocol=#4; #3 Pathogen (a LabExperiment of this.peptide.pathogen): name="text 6", host=#7; #4 AssayProtocol (a LabExperiment of this.peptide.protocol): name="text 8", du... |

### Diagram

```mermaid
graph TD
  ApprovedGreenhouseRequest["ApprovedGreenhouseRequest"]
  RefusedGreenhouseRequest["RefusedGreenhouseRequest"]
  ApprovedGreenhouseRequest -. split .- RefusedGreenhouseRequest
```

## GreenhouseTrial

GreenhouseTrial has 8 refinements. 1 pair never overlaps without covering every record, 5 refinements are always cases of another, 17 pairs partly overlap.

### Hierarchy

- TreatedTrial
  - ObservedToEnd
    - CompleteTrial
      - EffectiveTrial
  - ActiveTrial
  - CompromisedTrial
- LaidOutTrial
  - CompleteTrial (listed again, a case of several refinements)
- EvaluatedTrial

### Pairs

| A | B | relationship | evidence |
|---|---|---|---|
| TreatedTrial | LaidOutTrial | TreatedTrial and LaidOutTrial partly overlap. | Shown possible, TreatedTrial and LaidOutTrial together: a checked example of 3 records (GreenhouseTrial, Treatment, GreenhouseProtocol)<br>Shown possible, TreatedTrial outside LaidOutTrial: a checked example of 3 records (GreenhouseTrial, Treatment, GreenhouseProtocol)<br>Shown possible, LaidOutTrial outside TreatedTrial: a checked example of 2 records (GreenhouseTrial, GreenhouseProtocol)<br>Shown possible, outside both: a checked example of 2 records (GreenhouseTrial, GreenhouseProtocol)<br>Example, TreatedTrial and LaidOutTrial together: #0 GreenhouseTrial (this): requestKey="text 1", approvedOn=2024-10-04T00:00, protocol=#2; #1 Treatment (a Treatment of this): treatedAt=2024-10-04T00:00, trial=#0; #2 GreenhouseProtocol (this.protocol): name="text 2", plotsPerArm=0, finalDay=0, efficacyThreshold=0 |
| TreatedTrial | ObservedToEnd | ObservedToEnd is always a TreatedTrial, and strictly so: some TreatedTrial is not an ObservedToEnd. | Shown possible, TreatedTrial and ObservedToEnd together: a checked example of 2 records (GreenhouseTrial, Treatment)<br>Shown possible, TreatedTrial outside ObservedToEnd: a checked example of 4 records (GreenhouseTrial, Treatment, GreenhousePlot, GreenhouseProtocol)<br>Proven impossible, ObservedToEnd outside TreatedTrial: this must be a TreatedTrial (from part 1, through the definition of ObservedToEnd), and must not be one (from part 2).<br>Shown possible, outside both: a checked example of 1 record (GreenhouseTrial)<br>Example, TreatedTrial and ObservedToEnd together: #0 GreenhouseTrial (this): requestKey="text 1", approvedOn=2024-10-04T00:00; #1 Treatment (a Treatment of this): treatedAt=2024-10-04T00:00, trial=#0 |
| TreatedTrial | CompleteTrial | CompleteTrial is always a TreatedTrial, and strictly so: some TreatedTrial is not a CompleteTrial. | Shown possible, TreatedTrial and CompleteTrial together: a checked example of 3 records (GreenhouseTrial, Treatment, GreenhouseProtocol)<br>Shown possible, TreatedTrial outside CompleteTrial: a checked example of 3 records (GreenhouseTrial, Treatment, GreenhouseProtocol)<br>Proven impossible, CompleteTrial outside TreatedTrial: this must be a TreatedTrial (from part 1, through the definition of ObservedToEnd, through the definition of CompleteTrial), and must not be one (from part 2).<br>Shown possible, outside both: a checked example of 2 records (GreenhouseTrial, GreenhouseProtocol)<br>Example, TreatedTrial and CompleteTrial together: #0 GreenhouseTrial (this): requestKey="text 1", approvedOn=2024-10-04T00:00, protocol=#2; #1 Treatment (a Treatment of this): treatedAt=2024-10-04T00:00, trial=#0; #2 GreenhouseProtocol (this.protocol): name="text 2", plotsPerArm=0, finalDay=0, efficacyThreshold=0 |
| TreatedTrial | EffectiveTrial | EffectiveTrial is always a TreatedTrial, and strictly so: some TreatedTrial is not an EffectiveTrial. | Shown possible, TreatedTrial and EffectiveTrial together: a checked example of 3 records (GreenhouseTrial, Treatment, GreenhouseProtocol)<br>Shown possible, TreatedTrial outside EffectiveTrial: a checked example of 3 records (GreenhouseTrial, Treatment, GreenhouseProtocol)<br>Proven impossible, EffectiveTrial outside TreatedTrial: this must be a TreatedTrial (from part 1, through the definition of ObservedToEnd, through the definition of CompleteTrial, through the definition of EffectiveTrial), and must not be one (from part 2).<br>Shown possible, outside both: a checked example of 2 records (GreenhouseTrial, GreenhouseProtocol)<br>Example, TreatedTrial and EffectiveTrial together: #0 GreenhouseTrial (this): requestKey="text 1", approvedOn=2024-10-04T00:00, protocol=#2; #1 Treatment (a Treatment of this): treatedAt=2024-10-04T00:00, trial=#0; #2 GreenhouseProtocol (this.protocol): name="text 2", plotsPerArm=0, finalDay=0, efficacyThreshold=0 |
| TreatedTrial | EvaluatedTrial | TreatedTrial and EvaluatedTrial partly overlap. | Shown possible, TreatedTrial and EvaluatedTrial together: a checked example of 3 records (GreenhouseTrial, Treatment, GreenhouseResult)<br>Shown possible, TreatedTrial outside EvaluatedTrial: a checked example of 2 records (GreenhouseTrial, Treatment)<br>Shown possible, EvaluatedTrial outside TreatedTrial: a checked example of 2 records (GreenhouseTrial, GreenhouseResult)<br>Shown possible, outside both: a checked example of 1 record (GreenhouseTrial)<br>Example, TreatedTrial and EvaluatedTrial together: #0 GreenhouseTrial (this): requestKey="text 1", approvedOn=2024-10-04T00:00; #1 Treatment (a Treatment of this): treatedAt=2024-10-04T00:00, trial=#0; #2 GreenhouseResult (a GreenhouseResult of this): efficacy=0, effective=false, recordedOn=2024-10-04T00:00, trial=#0 |
| TreatedTrial | ActiveTrial | ActiveTrial is always a TreatedTrial, and strictly so: some TreatedTrial is not an ActiveTrial. | Shown possible, TreatedTrial and ActiveTrial together: a checked example of 2 records (GreenhouseTrial, Treatment)<br>Shown possible, TreatedTrial outside ActiveTrial: a checked example of 3 records (GreenhouseTrial, Treatment, GreenhouseResult)<br>Proven impossible, ActiveTrial outside TreatedTrial: this must be a TreatedTrial (from part 1, through the definition of ActiveTrial), and must not be one (from part 2).<br>Shown possible, outside both: a checked example of 1 record (GreenhouseTrial)<br>Example, TreatedTrial and ActiveTrial together: #0 GreenhouseTrial (this): requestKey="text 1", approvedOn=2024-10-04T00:00; #1 Treatment (a Treatment of this): treatedAt=2024-10-04T00:00, trial=#0 |
| TreatedTrial | CompromisedTrial | CompromisedTrial is always a TreatedTrial, and strictly so: some TreatedTrial is not a CompromisedTrial. | Shown possible, TreatedTrial and CompromisedTrial together: a checked example of 4 records (GreenhouseTrial, Treatment, Greenhouse, ClimateExcursion)<br>Shown possible, TreatedTrial outside CompromisedTrial: a checked example of 3 records (GreenhouseTrial, Treatment, Greenhouse)<br>Proven impossible, CompromisedTrial outside TreatedTrial: this must be a TreatedTrial (from part 1, through the definition of CompromisedTrial), and must not be one (from part 2).<br>Shown possible, outside both: a checked example of 1 record (GreenhouseTrial)<br>Example, TreatedTrial and CompromisedTrial together: #0 GreenhouseTrial (this): requestKey="text 1", approvedOn=2024-10-04T00:00, greenhouse=#2; #1 Treatment (a Treatment of this): treatedAt=1970-01-01T00:00, trial=#0; #2 Greenhouse (this.greenhouse): name="text 2", minTemperature=0, maxTemperature=0; #3 ClimateExcursion (a ClimateExcursion of this.greenhouse): startedAt=1970-01-01T00:00, temperature=0, greenhouse=#2 |
| LaidOutTrial | ObservedToEnd | LaidOutTrial and ObservedToEnd partly overlap. | Shown possible, LaidOutTrial and ObservedToEnd together: a checked example of 3 records (GreenhouseTrial, GreenhouseProtocol, Treatment)<br>Shown possible, LaidOutTrial outside ObservedToEnd: a checked example of 2 records (GreenhouseTrial, GreenhouseProtocol)<br>Shown possible, ObservedToEnd outside LaidOutTrial: a checked example of 3 records (GreenhouseTrial, Treatment, GreenhouseProtocol)<br>Shown possible, outside both: a checked example of 2 records (GreenhouseTrial, GreenhouseProtocol)<br>Example, LaidOutTrial and ObservedToEnd together: #0 GreenhouseTrial (this): requestKey="text 1", approvedOn=2024-10-04T00:00, protocol=#1; #1 GreenhouseProtocol (this.protocol): name="text 2", plotsPerArm=0, finalDay=0, efficacyThreshold=0; #2 Treatment (a Treatment of this): treatedAt=2024-10-04T00:00, trial=#0 |
| LaidOutTrial | CompleteTrial | CompleteTrial is always a LaidOutTrial, and strictly so: some LaidOutTrial is not a CompleteTrial. | Shown possible, LaidOutTrial and CompleteTrial together: a checked example of 3 records (GreenhouseTrial, GreenhouseProtocol, Treatment)<br>Shown possible, LaidOutTrial outside CompleteTrial: a checked example of 2 records (GreenhouseTrial, GreenhouseProtocol)<br>Proven impossible, CompleteTrial outside LaidOutTrial: this must be a LaidOutTrial (from part 1, through the definition of CompleteTrial), and must not be one (from part 2).<br>Shown possible, outside both: a checked example of 2 records (GreenhouseTrial, GreenhouseProtocol)<br>Example, LaidOutTrial and CompleteTrial together: #0 GreenhouseTrial (this): requestKey="text 1", approvedOn=2024-10-04T00:00, protocol=#1; #1 GreenhouseProtocol (this.protocol): name="text 2", plotsPerArm=0, finalDay=0, efficacyThreshold=0; #2 Treatment (a Treatment of this): treatedAt=2024-10-04T00:00, trial=#0 |
| LaidOutTrial | EffectiveTrial | EffectiveTrial is always a LaidOutTrial, and strictly so: some LaidOutTrial is not an EffectiveTrial. | Shown possible, LaidOutTrial and EffectiveTrial together: a checked example of 3 records (GreenhouseTrial, GreenhouseProtocol, Treatment)<br>Shown possible, LaidOutTrial outside EffectiveTrial: a checked example of 2 records (GreenhouseTrial, GreenhouseProtocol)<br>Proven impossible, EffectiveTrial outside LaidOutTrial: this must be a LaidOutTrial (from part 1, through the definition of CompleteTrial, through the definition of EffectiveTrial), and must not be one (from part 2).<br>Shown possible, outside both: a checked example of 2 records (GreenhouseTrial, GreenhouseProtocol)<br>Example, LaidOutTrial and EffectiveTrial together: #0 GreenhouseTrial (this): requestKey="text 1", approvedOn=2024-10-04T00:00, protocol=#1; #1 GreenhouseProtocol (this.protocol): name="text 2", plotsPerArm=0, finalDay=0, efficacyThreshold=0; #2 Treatment (a Treatment of this): treatedAt=2024-10-04T00:00, trial=#0 |
| LaidOutTrial | EvaluatedTrial | LaidOutTrial and EvaluatedTrial partly overlap. | Shown possible, LaidOutTrial and EvaluatedTrial together: a checked example of 3 records (GreenhouseTrial, GreenhouseProtocol, GreenhouseResult)<br>Shown possible, LaidOutTrial outside EvaluatedTrial: a checked example of 2 records (GreenhouseTrial, GreenhouseProtocol)<br>Shown possible, EvaluatedTrial outside LaidOutTrial: a checked example of 3 records (GreenhouseTrial, GreenhouseResult, GreenhouseProtocol)<br>Shown possible, outside both: a checked example of 2 records (GreenhouseTrial, GreenhouseProtocol)<br>Example, LaidOutTrial and EvaluatedTrial together: #0 GreenhouseTrial (this): requestKey="text 1", approvedOn=2024-10-04T00:00, protocol=#1; #1 GreenhouseProtocol (this.protocol): name="text 2", plotsPerArm=0, finalDay=0, efficacyThreshold=0; #2 GreenhouseResult (a GreenhouseResult of this): efficacy=0, effective=false, recordedOn=2024-10-04T00:00, trial=#0 |
| LaidOutTrial | ActiveTrial | LaidOutTrial and ActiveTrial partly overlap. | Shown possible, LaidOutTrial and ActiveTrial together: a checked example of 3 records (GreenhouseTrial, GreenhouseProtocol, Treatment)<br>Shown possible, LaidOutTrial outside ActiveTrial: a checked example of 2 records (GreenhouseTrial, GreenhouseProtocol)<br>Shown possible, ActiveTrial outside LaidOutTrial: a checked example of 3 records (GreenhouseTrial, Treatment, GreenhouseProtocol)<br>Shown possible, outside both: a checked example of 2 records (GreenhouseTrial, GreenhouseProtocol)<br>Example, LaidOutTrial and ActiveTrial together: #0 GreenhouseTrial (this): requestKey="text 1", approvedOn=2024-10-04T00:00, protocol=#1; #1 GreenhouseProtocol (this.protocol): name="text 2", plotsPerArm=0, finalDay=0, efficacyThreshold=0; #2 Treatment (a Treatment of this): treatedAt=2024-10-04T00:00, trial=#0 |
| LaidOutTrial | CompromisedTrial | LaidOutTrial and CompromisedTrial partly overlap. | Shown possible, LaidOutTrial and CompromisedTrial together: a checked example of 5 records (GreenhouseTrial, GreenhouseProtocol, Greenhouse, ClimateExcursion, Treatment)<br>Shown possible, LaidOutTrial outside CompromisedTrial: a checked example of 2 records (GreenhouseTrial, GreenhouseProtocol)<br>Shown possible, CompromisedTrial outside LaidOutTrial: a checked example of 5 records (GreenhouseTrial, Greenhouse, ClimateExcursion, Treatment, GreenhouseProtocol)<br>Shown possible, outside both: a checked example of 2 records (GreenhouseTrial, GreenhouseProtocol)<br>Example, LaidOutTrial and CompromisedTrial together: #0 GreenhouseTrial (this): requestKey="text 1", approvedOn=2024-10-04T00:00, greenhouse=#2, protocol=#1; #1 GreenhouseProtocol (this.protocol): name="text 2", plotsPerArm=0, finalDay=0, efficacyThreshold=0; #2 Greenhouse (this.greenhouse): name="text 3", minTemperature=0, maxTemperature=0; #3 ClimateExcursion (a ClimateExcursion of this.greenhouse): startedAt=1970-01-01T00:00, temperature=0, greenhouse=#2; #4 Trea... |
| ObservedToEnd | CompleteTrial | CompleteTrial is always an ObservedToEnd, and strictly so: some ObservedToEnd is not a CompleteTrial. | Shown possible, ObservedToEnd and CompleteTrial together: a checked example of 3 records (GreenhouseTrial, Treatment, GreenhouseProtocol)<br>Shown possible, ObservedToEnd outside CompleteTrial: a checked example of 3 records (GreenhouseTrial, Treatment, GreenhouseProtocol)<br>Proven impossible, CompleteTrial outside ObservedToEnd: this must be an ObservedToEnd (from part 1, through the definition of CompleteTrial), and must not be one (from part 2).<br>Shown possible, outside both: a checked example of 1 record (GreenhouseTrial)<br>Example, ObservedToEnd and CompleteTrial together: #0 GreenhouseTrial (this): requestKey="text 1", approvedOn=2024-10-04T00:00, protocol=#2; #1 Treatment (a Treatment of this): treatedAt=2024-10-04T00:00, trial=#0; #2 GreenhouseProtocol (this.protocol): name="text 2", plotsPerArm=0, finalDay=0, efficacyThreshold=0 |
| ObservedToEnd | EffectiveTrial | EffectiveTrial is always an ObservedToEnd, and strictly so: some ObservedToEnd is not an EffectiveTrial. | Shown possible, ObservedToEnd and EffectiveTrial together: a checked example of 3 records (GreenhouseTrial, Treatment, GreenhouseProtocol)<br>Shown possible, ObservedToEnd outside EffectiveTrial: a checked example of 3 records (GreenhouseTrial, Treatment, GreenhouseProtocol)<br>Proven impossible, EffectiveTrial outside ObservedToEnd: this must be an ObservedToEnd (from part 1, through the definition of CompleteTrial, through the definition of EffectiveTrial), and must not be one (from part 2).<br>Shown possible, outside both: a checked example of 1 record (GreenhouseTrial)<br>Example, ObservedToEnd and EffectiveTrial together: #0 GreenhouseTrial (this): requestKey="text 1", approvedOn=2024-10-04T00:00, protocol=#2; #1 Treatment (a Treatment of this): treatedAt=2024-10-04T00:00, trial=#0; #2 GreenhouseProtocol (this.protocol): name="text 2", plotsPerArm=0, finalDay=0, efficacyThreshold=0 |
| ObservedToEnd | EvaluatedTrial | ObservedToEnd and EvaluatedTrial partly overlap. | Shown possible, ObservedToEnd and EvaluatedTrial together: a checked example of 3 records (GreenhouseTrial, GreenhouseResult, Treatment)<br>Shown possible, ObservedToEnd outside EvaluatedTrial: a checked example of 2 records (GreenhouseTrial, Treatment)<br>Shown possible, EvaluatedTrial outside ObservedToEnd: a checked example of 2 records (GreenhouseTrial, GreenhouseResult)<br>Shown possible, outside both: a checked example of 1 record (GreenhouseTrial)<br>Example, ObservedToEnd and EvaluatedTrial together: #0 GreenhouseTrial (this): requestKey="text 1", approvedOn=2024-10-04T00:00; #1 GreenhouseResult (a GreenhouseResult of this): efficacy=0, effective=false, recordedOn=2024-10-04T00:00, trial=#0; #2 Treatment (a Treatment of this): treatedAt=2024-10-04T00:00, trial=#0 |
| ObservedToEnd | ActiveTrial | ObservedToEnd and ActiveTrial partly overlap. | Shown possible, ObservedToEnd and ActiveTrial together: a checked example of 2 records (GreenhouseTrial, Treatment)<br>Shown possible, ObservedToEnd outside ActiveTrial: a checked example of 3 records (GreenhouseTrial, Treatment, GreenhouseResult)<br>Shown possible, ActiveTrial outside ObservedToEnd: a checked example of 4 records (GreenhouseTrial, Treatment, GreenhousePlot, GreenhouseProtocol)<br>Shown possible, outside both: a checked example of 1 record (GreenhouseTrial)<br>Example, ObservedToEnd and ActiveTrial together: #0 GreenhouseTrial (this): requestKey="text 1", approvedOn=2024-10-04T00:00; #1 Treatment (a Treatment of this): treatedAt=2024-10-04T00:00, trial=#0 |
| ObservedToEnd | CompromisedTrial | ObservedToEnd and CompromisedTrial partly overlap. | Shown possible, ObservedToEnd and CompromisedTrial together: a checked example of 4 records (GreenhouseTrial, Greenhouse, ClimateExcursion, Treatment)<br>Shown possible, ObservedToEnd outside CompromisedTrial: a checked example of 3 records (GreenhouseTrial, Treatment, Greenhouse)<br>Shown possible, CompromisedTrial outside ObservedToEnd: a checked example of 6 records (GreenhouseTrial, Greenhouse, ClimateExcursion, Treatment, GreenhousePlot, GreenhouseProtocol)<br>Shown possible, outside both: a checked example of 1 record (GreenhouseTrial)<br>Example, ObservedToEnd and CompromisedTrial together: #0 GreenhouseTrial (this): requestKey="text 1", approvedOn=2024-10-04T00:00, greenhouse=#1; #1 Greenhouse (this.greenhouse): name="text 2", minTemperature=0, maxTemperature=0; #2 ClimateExcursion (a ClimateExcursion of this.greenhouse): startedAt=1970-01-01T00:00, temperature=0, greenhouse=#1; #3 Treatment (a first Treatment of this): treatedAt=1970-01-01T00:00, trial=#0 |
| CompleteTrial | EffectiveTrial | EffectiveTrial is always a CompleteTrial, and strictly so: some CompleteTrial is not an EffectiveTrial. | Shown possible, CompleteTrial and EffectiveTrial together: a checked example of 3 records (GreenhouseTrial, GreenhouseProtocol, Treatment)<br>Shown possible, CompleteTrial outside EffectiveTrial: a checked example of 5 records (GreenhouseTrial, GreenhouseProtocol, Treatment, GreenhousePlot, GreenhousePlot)<br>Proven impossible, EffectiveTrial outside CompleteTrial: this must be a CompleteTrial (from part 1, through the definition of EffectiveTrial), and must not be one (from part 2).<br>Shown possible, outside both: a checked example of 2 records (GreenhouseTrial, GreenhouseProtocol)<br>Example, CompleteTrial and EffectiveTrial together: #0 GreenhouseTrial (this): requestKey="text 1", approvedOn=2024-10-04T00:00, protocol=#1; #1 GreenhouseProtocol (this.protocol): name="text 2", plotsPerArm=0, finalDay=0, efficacyThreshold=0; #2 Treatment (a Treatment of this): treatedAt=2024-10-04T00:00, trial=#0 |
| CompleteTrial | EvaluatedTrial | CompleteTrial and EvaluatedTrial partly overlap. | Shown possible, CompleteTrial and EvaluatedTrial together: a checked example of 4 records (GreenhouseTrial, GreenhouseResult, GreenhouseProtocol, Treatment)<br>Shown possible, CompleteTrial outside EvaluatedTrial: a checked example of 3 records (GreenhouseTrial, GreenhouseProtocol, Treatment)<br>Shown possible, EvaluatedTrial outside CompleteTrial: a checked example of 3 records (GreenhouseTrial, GreenhouseResult, GreenhouseProtocol)<br>Shown possible, outside both: a checked example of 2 records (GreenhouseTrial, GreenhouseProtocol)<br>Example, CompleteTrial and EvaluatedTrial together: #0 GreenhouseTrial (this): requestKey="text 1", approvedOn=2024-10-04T00:00, protocol=#2; #1 GreenhouseResult (a GreenhouseResult of this): efficacy=0, effective=false, recordedOn=2024-10-04T00:00, trial=#0; #2 GreenhouseProtocol (this.protocol): name="text 2", plotsPerArm=0, finalDay=0, efficacyThreshold=0; #3 Treatment (a Treatment of this): treatedAt=2024-10-04T00:00, trial=#0 |
| CompleteTrial | ActiveTrial | CompleteTrial and ActiveTrial partly overlap. | Shown possible, CompleteTrial and ActiveTrial together: a checked example of 3 records (GreenhouseTrial, GreenhouseProtocol, Treatment)<br>Shown possible, CompleteTrial outside ActiveTrial: a checked example of 4 records (GreenhouseTrial, GreenhouseProtocol, Treatment, GreenhouseResult)<br>Shown possible, ActiveTrial outside CompleteTrial: a checked example of 3 records (GreenhouseTrial, Treatment, GreenhouseProtocol)<br>Shown possible, outside both: a checked example of 2 records (GreenhouseTrial, GreenhouseProtocol)<br>Example, CompleteTrial and ActiveTrial together: #0 GreenhouseTrial (this): requestKey="text 1", approvedOn=2024-10-04T00:00, protocol=#1; #1 GreenhouseProtocol (this.protocol): name="text 2", plotsPerArm=0, finalDay=0, efficacyThreshold=0; #2 Treatment (a Treatment of this): treatedAt=2024-10-04T00:00, trial=#0 |
| CompleteTrial | CompromisedTrial | CompleteTrial and CompromisedTrial partly overlap. | Shown possible, CompleteTrial and CompromisedTrial together: a checked example of 5 records (GreenhouseTrial, Greenhouse, ClimateExcursion, Treatment, GreenhouseProtocol)<br>Shown possible, CompleteTrial outside CompromisedTrial: a checked example of 4 records (GreenhouseTrial, GreenhouseProtocol, Treatment, Greenhouse)<br>Shown possible, CompromisedTrial outside CompleteTrial: a checked example of 5 records (GreenhouseTrial, Greenhouse, ClimateExcursion, Treatment, GreenhouseProtocol)<br>Shown possible, outside both: a checked example of 2 records (GreenhouseTrial, GreenhouseProtocol)<br>Example, CompleteTrial and CompromisedTrial together: #0 GreenhouseTrial (this): requestKey="text 1", approvedOn=2024-10-04T00:00, greenhouse=#1, protocol=#4; #1 Greenhouse (this.greenhouse): name="text 2", minTemperature=0, maxTemperature=0; #2 ClimateExcursion (a ClimateExcursion of this.greenhouse): startedAt=1970-01-01T00:00, temperature=0, greenhouse=#1; #3 Treatment (a first Treatment of this): treatedAt=1970-01-01T00:00, trial=#0; #4 GreenhouseProtocol (this.p... |
| EffectiveTrial | EvaluatedTrial | EffectiveTrial and EvaluatedTrial partly overlap. | Shown possible, EffectiveTrial and EvaluatedTrial together: a checked example of 4 records (GreenhouseTrial, GreenhouseResult, GreenhouseProtocol, Treatment)<br>Shown possible, EffectiveTrial outside EvaluatedTrial: a checked example of 3 records (GreenhouseTrial, GreenhouseProtocol, Treatment)<br>Shown possible, EvaluatedTrial outside EffectiveTrial: a checked example of 3 records (GreenhouseTrial, GreenhouseResult, GreenhouseProtocol)<br>Shown possible, outside both: a checked example of 2 records (GreenhouseTrial, GreenhouseProtocol)<br>Example, EffectiveTrial and EvaluatedTrial together: #0 GreenhouseTrial (this): requestKey="text 1", approvedOn=2024-10-04T00:00, protocol=#2; #1 GreenhouseResult (a GreenhouseResult of this): efficacy=0, effective=false, recordedOn=2024-10-04T00:00, trial=#0; #2 GreenhouseProtocol (this.protocol): name="text 2", plotsPerArm=0, finalDay=0, efficacyThreshold=0; #3 Treatment (a Treatment of this): treatedAt=2024-10-04T00:00, trial=#0 |
| EffectiveTrial | ActiveTrial | EffectiveTrial and ActiveTrial partly overlap. | Shown possible, EffectiveTrial and ActiveTrial together: a checked example of 3 records (GreenhouseTrial, Treatment, GreenhouseProtocol)<br>Shown possible, EffectiveTrial outside ActiveTrial: a checked example of 4 records (GreenhouseTrial, GreenhouseProtocol, Treatment, GreenhouseResult)<br>Shown possible, ActiveTrial outside EffectiveTrial: a checked example of 3 records (GreenhouseTrial, Treatment, GreenhouseProtocol)<br>Shown possible, outside both: a checked example of 2 records (GreenhouseTrial, GreenhouseProtocol)<br>Example, EffectiveTrial and ActiveTrial together: #0 GreenhouseTrial (this): requestKey="text 1", approvedOn=2024-10-04T00:00, protocol=#2; #1 Treatment (a Treatment of this): treatedAt=2024-10-04T00:00, trial=#0; #2 GreenhouseProtocol (this.protocol): name="text 2", plotsPerArm=0, finalDay=0, efficacyThreshold=0 |
| EffectiveTrial | CompromisedTrial | EffectiveTrial and CompromisedTrial partly overlap. | Shown possible, EffectiveTrial and CompromisedTrial together: a checked example of 5 records (GreenhouseTrial, Greenhouse, ClimateExcursion, Treatment, GreenhouseProtocol)<br>Shown possible, EffectiveTrial outside CompromisedTrial: a checked example of 4 records (GreenhouseTrial, GreenhouseProtocol, Treatment, Greenhouse)<br>Shown possible, CompromisedTrial outside EffectiveTrial: a checked example of 5 records (GreenhouseTrial, Greenhouse, ClimateExcursion, Treatment, GreenhouseProtocol)<br>Shown possible, outside both: a checked example of 2 records (GreenhouseTrial, GreenhouseProtocol)<br>Example, EffectiveTrial and CompromisedTrial together: #0 GreenhouseTrial (this): requestKey="text 1", approvedOn=2024-10-04T00:00, greenhouse=#1, protocol=#4; #1 Greenhouse (this.greenhouse): name="text 2", minTemperature=0, maxTemperature=0; #2 ClimateExcursion (a ClimateExcursion of this.greenhouse): startedAt=1970-01-01T00:00, temperature=0, greenhouse=#1; #3 Treatment (a first Treatment of this): treatedAt=1970-01-01T00:00, trial=#0; #4 GreenhouseProtocol (this.p... |
| EvaluatedTrial | ActiveTrial | EvaluatedTrial and ActiveTrial never overlap. | Proven impossible, EvaluatedTrial and ActiveTrial together: this must have no GreenhouseResult records related to it (from part 2, through the definition of ActiveTrial), but a GreenhouseResult of this is required (from part 1, through the definition of EvaluatedTrial).<br>Shown possible, EvaluatedTrial outside ActiveTrial: a checked example of 2 records (GreenhouseTrial, GreenhouseResult)<br>Shown possible, ActiveTrial outside EvaluatedTrial: a checked example of 2 records (GreenhouseTrial, Treatment)<br>Shown possible, outside both: a checked example of 1 record (GreenhouseTrial)<br>Example, EvaluatedTrial outside ActiveTrial: #0 GreenhouseTrial (this): requestKey="text 1", approvedOn=2024-10-04T00:00; #1 GreenhouseResult (a GreenhouseResult of this): efficacy=0, effective=false, recordedOn=2024-10-04T00:00, trial=#0 |
| EvaluatedTrial | CompromisedTrial | EvaluatedTrial and CompromisedTrial partly overlap. | Shown possible, EvaluatedTrial and CompromisedTrial together: a checked example of 5 records (GreenhouseTrial, GreenhouseResult, Greenhouse, ClimateExcursion, Treatment)<br>Shown possible, EvaluatedTrial outside CompromisedTrial: a checked example of 2 records (GreenhouseTrial, GreenhouseResult)<br>Shown possible, CompromisedTrial outside EvaluatedTrial: a checked example of 4 records (GreenhouseTrial, Greenhouse, ClimateExcursion, Treatment)<br>Shown possible, outside both: a checked example of 1 record (GreenhouseTrial)<br>Example, EvaluatedTrial and CompromisedTrial together: #0 GreenhouseTrial (this): requestKey="text 1", approvedOn=2024-10-04T00:00, greenhouse=#2; #1 GreenhouseResult (a GreenhouseResult of this): efficacy=0, effective=false, recordedOn=2024-10-04T00:00, trial=#0; #2 Greenhouse (this.greenhouse): name="text 2", minTemperature=0, maxTemperature=0; #3 ClimateExcursion (a ClimateExcursion of this.greenhouse): startedAt=1970-01-01T00:00, temperature=0, greenhouse=#2; #4 T... |
| ActiveTrial | CompromisedTrial | ActiveTrial and CompromisedTrial partly overlap. | Shown possible, ActiveTrial and CompromisedTrial together: a checked example of 4 records (GreenhouseTrial, Greenhouse, ClimateExcursion, Treatment)<br>Shown possible, ActiveTrial outside CompromisedTrial: a checked example of 3 records (GreenhouseTrial, Treatment, Greenhouse)<br>Shown possible, CompromisedTrial outside ActiveTrial: a checked example of 5 records (GreenhouseTrial, Greenhouse, ClimateExcursion, Treatment, GreenhouseResult)<br>Shown possible, outside both: a checked example of 1 record (GreenhouseTrial)<br>Example, ActiveTrial and CompromisedTrial together: #0 GreenhouseTrial (this): requestKey="text 1", approvedOn=2024-10-04T00:00, greenhouse=#1; #1 Greenhouse (this.greenhouse): name="text 2", minTemperature=0, maxTemperature=0; #2 ClimateExcursion (a ClimateExcursion of this.greenhouse): startedAt=1970-01-01T00:00, temperature=0, greenhouse=#1; #3 Treatment (a first Treatment of this): treatedAt=1970-01-01T00:00, trial=#0 |

### Diagram

```mermaid
graph TD
  TreatedTrial["TreatedTrial"]
  LaidOutTrial["LaidOutTrial"]
  ObservedToEnd["ObservedToEnd"]
  CompleteTrial["CompleteTrial"]
  EffectiveTrial["EffectiveTrial"]
  EvaluatedTrial["EvaluatedTrial"]
  ActiveTrial["ActiveTrial"]
  CompromisedTrial["CompromisedTrial"]
  ObservedToEnd --> TreatedTrial
  CompleteTrial --> LaidOutTrial
  CompleteTrial --> ObservedToEnd
  EffectiveTrial --> CompleteTrial
  ActiveTrial --> TreatedTrial
  CompromisedTrial --> TreatedTrial
  ActiveTrial -. never overlap .- EvaluatedTrial
```

## PlotObservation

PlotObservation has 1 refinement. There are no pairs to compare.

### Hierarchy

- LockedObservation

### Pairs

There are no pairs to compare.

### Diagram

```mermaid
graph TD
  LockedObservation["LockedObservation"]
```

## CorrectObservation

CorrectObservation has 2 refinements. 1 pair splits the CorrectObservation records between them.

### Hierarchy

- ApplicableCorrection
- RefusedCorrection

### Pairs

| A | B | relationship | evidence |
|---|---|---|---|
| ApplicableCorrection | RefusedCorrection | ApplicableCorrection and RefusedCorrection split the records between them: every record is in exactly one of the two. | Proven impossible, ApplicableCorrection and RefusedCorrection together: this.observation must be a LockedObservation (from part 2, through the definition of RefusedCorrection), and must not be one (from part 1, through the definition of ApplicableCorrection).<br>Shown possible, ApplicableCorrection outside RefusedCorrection: a checked example of 5 records (CorrectObservation, PlotObservation, GreenhousePlot, GreenhouseTrial, Treatment)<br>Shown possible, RefusedCorrection outside ApplicableCorrection: a checked example of 6 records (CorrectObservation, PlotObservation, GreenhousePlot, GreenhouseTrial, GreenhouseResult, Treatment)<br>Proven impossible, outside both: this.observation must be a LockedObservation (from part 1, through the negation of the definition of ApplicableCorrection), and must not be one (from part 2, through the negation of the definition of RefusedCorrection).<br>Example, ApplicableCorrection outside RefusedCorrection: #0 CorrectObservation (this): correctedSeverity=0, reason="text 1", observation=#1; #1 PlotObservation (this.observation): dayAfterTreatment=0, recordedSeverity=0, observedOn=2024-10-04, plot=#2; #2 GreenhousePlot (this.observation.plot): bench="text 2", treatment="peptide", trial=#3; #3 GreenhouseTrial (this.observation.plot.trial): requestKey="text 3", approvedOn=2024-10-04T00:00; #4 Treatment (a Treatment of th... |

### Diagram

```mermaid
graph TD
  ApplicableCorrection["ApplicableCorrection"]
  RefusedCorrection["RefusedCorrection"]
  ApplicableCorrection -. split .- RefusedCorrection
```

## VoidObservation

VoidObservation has 2 refinements. 1 pair splits the VoidObservation records between them.

### Hierarchy

- ApplicableVoid
- RefusedVoid

### Pairs

| A | B | relationship | evidence |
|---|---|---|---|
| ApplicableVoid | RefusedVoid | ApplicableVoid and RefusedVoid split the records between them: every record is in exactly one of the two. | Proven impossible, ApplicableVoid and RefusedVoid together: this.observation must be a LockedObservation (from part 2, through the definition of RefusedVoid), and must not be one (from part 1, through the definition of ApplicableVoid).<br>Shown possible, ApplicableVoid outside RefusedVoid: a checked example of 5 records (VoidObservation, PlotObservation, GreenhousePlot, GreenhouseTrial, Treatment)<br>Shown possible, RefusedVoid outside ApplicableVoid: a checked example of 6 records (VoidObservation, PlotObservation, GreenhousePlot, GreenhouseTrial, GreenhouseResult, Treatment)<br>Proven impossible, outside both: this.observation must be a LockedObservation (from part 1, through the negation of the definition of ApplicableVoid), and must not be one (from part 2, through the negation of the definition of RefusedVoid).<br>Example, ApplicableVoid outside RefusedVoid: #0 VoidObservation (this): reason="text 1", observation=#1; #1 PlotObservation (this.observation): dayAfterTreatment=0, recordedSeverity=0, observedOn=2024-10-04, plot=#2; #2 GreenhousePlot (this.observation.plot): bench="text 2", treatment="peptide", trial=#3; #3 GreenhouseTrial (this.observation.plot.trial): requestKey="text 3", approvedOn=2024-10-04T00:00; #4 Treatment (a Treatment of this.observation.plot.tria... |

### Diagram

```mermaid
graph TD
  ApplicableVoid["ApplicableVoid"]
  RefusedVoid["RefusedVoid"]
  ApplicableVoid -. split .- RefusedVoid
```

## GreenhousePlot

GreenhousePlot has 1 refinement. There are no pairs to compare.

### Hierarchy

- TreatedPlot

### Pairs

There are no pairs to compare.

### Diagram

```mermaid
graph TD
  TreatedPlot["TreatedPlot"]
```

## MovePlot

MovePlot has 2 refinements. 1 pair splits the MovePlot records between them.

### Hierarchy

- ApplicableMove
- RefusedMove

### Pairs

| A | B | relationship | evidence |
|---|---|---|---|
| ApplicableMove | RefusedMove | ApplicableMove and RefusedMove split the records between them: every record is in exactly one of the two. | Proven impossible, ApplicableMove and RefusedMove together: this.plot must be a TreatedPlot (from part 2, through the definition of RefusedMove), and must not be one (from part 1, through the definition of ApplicableMove).<br>Shown possible, ApplicableMove outside RefusedMove: a checked example of 3 records (MovePlot, GreenhousePlot, GreenhouseTrial)<br>Shown possible, RefusedMove outside ApplicableMove: a checked example of 4 records (MovePlot, GreenhousePlot, GreenhouseTrial, Treatment)<br>Proven impossible, outside both: this.plot must be a TreatedPlot (from part 1, through the negation of the definition of ApplicableMove), and must not be one (from part 2, through the negation of the definition of RefusedMove).<br>Example, ApplicableMove outside RefusedMove: #0 MovePlot (this): bench="text 1", plot=#1; #1 GreenhousePlot (this.plot): bench="text 2", treatment="peptide", trial=#2; #2 GreenhouseTrial (this.plot.trial): requestKey="text 3", approvedOn=2024-10-04T00:00 |

### Diagram

```mermaid
graph TD
  ApplicableMove["ApplicableMove"]
  RefusedMove["RefusedMove"]
  ApplicableMove -. split .- RefusedMove
```

## Greenhouse

Greenhouse has 2 refinements. 1 pair partly overlaps.

### Hierarchy

- OutOfBand
- SilentGreenhouse

### Pairs

| A | B | relationship | evidence |
|---|---|---|---|
| OutOfBand | SilentGreenhouse | OutOfBand and SilentGreenhouse partly overlap. | Shown possible, OutOfBand and SilentGreenhouse together: a checked example of 5 records (Greenhouse, ClimateReading, GreenhouseTrial, Treatment, ClimateReading)<br>Shown possible, OutOfBand outside SilentGreenhouse: a checked example of 3 records (Greenhouse, ClimateReading, ClimateReading)<br>Shown possible, SilentGreenhouse outside OutOfBand: a checked example of 3 records (Greenhouse, GreenhouseTrial, Treatment)<br>Shown possible, outside both: a checked example of 1 record (Greenhouse)<br>Example, OutOfBand and SilentGreenhouse together: #0 Greenhouse (this): name="text 1", minTemperature=1, maxTemperature=0; #1 ClimateReading (a ClimateReading of this): recordedAt=1969-12-31T00:00, temperature=0, humidity=0, greenhouse=#0; #2 GreenhouseTrial (a GreenhouseTrial of this): requestKey="text 2", approvedOn=2024-10-04T00:00, greenhouse=#0; #3 Treatment (a Treatment of a GreenhouseTrial of this): treatedAt=2024-10-04T00:00, trial=#2; #4 ClimateReading (... |

### Diagram

```mermaid
graph TD
  OutOfBand["OutOfBand"]
  SilentGreenhouse["SilentGreenhouse"]
```

## ClimateExcursion

ClimateExcursion has 2 refinements. 1 refinement is always a case of another.

### Hierarchy

- OpenExcursion
  - ClosableExcursion

### Pairs

| A | B | relationship | evidence |
|---|---|---|---|
| OpenExcursion | ClosableExcursion | ClosableExcursion is always an OpenExcursion, and strictly so: some OpenExcursion is not a ClosableExcursion. | Shown possible, OpenExcursion and ClosableExcursion together: a checked example of 2 records (ClimateExcursion, Greenhouse)<br>Shown possible, OpenExcursion outside ClosableExcursion: a checked example of 4 records (ClimateExcursion, Greenhouse, ClimateReading, ClimateReading)<br>Proven impossible, ClosableExcursion outside OpenExcursion: this must be an OpenExcursion (from part 1, through the definition of ClosableExcursion), and must not be one (from part 2).<br>Shown possible, outside both: a checked example of 2 records (ClimateExcursion, ExcursionEnd)<br>Example, OpenExcursion and ClosableExcursion together: #0 ClimateExcursion (this): startedAt=2024-10-04T00:00, temperature=0, greenhouse=#1; #1 Greenhouse (this.greenhouse): name="text 1", minTemperature=0, maxTemperature=0 |

### Diagram

```mermaid
graph TD
  OpenExcursion["OpenExcursion"]
  ClosableExcursion["ClosableExcursion"]
  ClosableExcursion --> OpenExcursion
```

## RequestFieldTrial

RequestFieldTrial has 2 refinements. 1 pair splits the RequestFieldTrial records between them.

### Hierarchy

- ApprovedFieldRequest
- RefusedFieldRequest

### Pairs

| A | B | relationship | evidence |
|---|---|---|---|
| ApprovedFieldRequest | RefusedFieldRequest | ApprovedFieldRequest and RefusedFieldRequest split the records between them: every record is in exactly one of the two. | Proven impossible, ApprovedFieldRequest and RefusedFieldRequest together: a GreenhouseResult.trial.pathogen != a GreenhouseResult.trial.pathogen must hold (from part 2, through the definition of RefusedFieldRequest), but a value is never different from itself.<br>Shown possible, ApprovedFieldRequest outside RefusedFieldRequest: a checked example of 5 records (RequestFieldTrial, GreenhouseResult, GreenhouseTrial, Peptide, Pathogen)<br>Shown possible, RefusedFieldRequest outside ApprovedFieldRequest: a checked example of 1 record (RequestFieldTrial)<br>Proven impossible, outside both: a GreenhouseResult.trial.pathogen != a GreenhouseResult.trial.pathogen must hold (from part 1, through the negation of the definition of ApprovedFieldRequest), but a value is never different from itself.<br>Example, ApprovedFieldRequest outside RefusedFieldRequest: #0 RequestFieldTrial (this): requestKey="text 1", peptide=#3, pathogen=#4, crop=#5, site=#6, protocol=#7; #1 GreenhouseResult (a GreenhouseResult): efficacy=0, effective=true, recordedOn=2024-10-04T00:00, trial=#2; #2 GreenhouseTrial (a GreenhouseResult.trial): requestKey="text 6", approvedOn=2024-10-04T00:00, peptide=#3, pathogen=#4; #3 Peptide (a GreenhouseResult.trial.peptide): code="text 7", sequence="text 8";... |

### Diagram

```mermaid
graph TD
  ApprovedFieldRequest["ApprovedFieldRequest"]
  RefusedFieldRequest["RefusedFieldRequest"]
  ApprovedFieldRequest -. split .- RefusedFieldRequest
```

## FieldTrial

FieldTrial has 6 refinements. 2 refinements are always cases of another, 13 pairs partly overlap.

### Hierarchy

- PermittedTrial
- PlantedTrial
  - NeverScouted
- HarvestedTrial
  - SuccessfulFieldTrial
- HaltedTrial

### Pairs

| A | B | relationship | evidence |
|---|---|---|---|
| PermittedTrial | PlantedTrial | PermittedTrial and PlantedTrial partly overlap. | Shown possible, PermittedTrial and PlantedTrial together: a checked example of 5 records (FieldTrial, FieldSite, Permit, Planting, Crop)<br>Shown possible, PermittedTrial outside PlantedTrial: a checked example of 4 records (FieldTrial, FieldSite, Permit, Crop)<br>Shown possible, PlantedTrial outside PermittedTrial: a checked example of 3 records (FieldTrial, Planting, FieldSite)<br>Shown possible, outside both: a checked example of 2 records (FieldTrial, FieldSite)<br>Example, PermittedTrial and PlantedTrial together: #0 FieldTrial (this): requestKey="text 1", approvedOn=2024-10-04T00:00, crop=#4, site=#1; #1 FieldSite (this.site): name="text 2", region="text 3"; #2 Permit (a Permit of this.site): issuedOn=1970-01-01, expiresOn=1970-01-01, site=#1, crop=#4; #3 Planting (a Planting of this): plantedOn=2024-10-04, seedLot="text 4", recordedOn=2024-10-04T00:00, trial=#0; #4 Crop (a Permit of this.site.crop): name="text 5"; today =... |
| PermittedTrial | NeverScouted | PermittedTrial and NeverScouted partly overlap. | Shown possible, PermittedTrial and NeverScouted together: a checked example of 6 records (FieldTrial, FieldSite, Permit, Crop, FieldPlot, Planting)<br>Shown possible, PermittedTrial outside NeverScouted: a checked example of 4 records (FieldTrial, FieldSite, Permit, Crop)<br>Shown possible, NeverScouted outside PermittedTrial: a checked example of 4 records (FieldTrial, FieldPlot, Planting, FieldSite)<br>Shown possible, outside both: a checked example of 2 records (FieldTrial, FieldSite)<br>Example, PermittedTrial and NeverScouted together: #0 FieldTrial (this): requestKey="text 1", approvedOn=2024-10-04T00:00, crop=#3, site=#1; #1 FieldSite (this.site): name="text 2", region="text 3"; #2 Permit (a Permit of this.site): issuedOn=1970-01-01, expiresOn=1970-01-01, site=#1, crop=#3; #3 Crop (a Permit of this.site.crop): name="text 4"; #4 FieldPlot (a FieldPlot of this): block=0, treatment="peptide", trial=#0; #5 Planting (a Planting of this): plantedOn=... |
| PermittedTrial | HarvestedTrial | PermittedTrial and HarvestedTrial partly overlap. | Shown possible, PermittedTrial and HarvestedTrial together: a checked example of 6 records (FieldTrial, FieldSite, Permit, Crop, FieldPlot, Harvest)<br>Shown possible, PermittedTrial outside HarvestedTrial: a checked example of 4 records (FieldTrial, FieldSite, Permit, Crop)<br>Shown possible, HarvestedTrial outside PermittedTrial: a checked example of 4 records (FieldTrial, FieldPlot, FieldSite, Harvest)<br>Shown possible, outside both: a checked example of 2 records (FieldTrial, FieldSite)<br>Example, PermittedTrial and HarvestedTrial together: #0 FieldTrial (this): requestKey="text 1", approvedOn=2024-10-04T00:00, crop=#3, site=#1; #1 FieldSite (this.site): name="text 2", region="text 3"; #2 Permit (a Permit of this.site): issuedOn=1970-01-01, expiresOn=1970-01-01, site=#1, crop=#3; #3 Crop (a Permit of this.site.crop): name="text 4"; #4 FieldPlot (a FieldPlot of this): block=0, treatment="peptide", trial=#0; #5 Harvest (a Harvest of a FieldPlot of this... |
| PermittedTrial | SuccessfulFieldTrial | PermittedTrial and SuccessfulFieldTrial partly overlap. | Shown possible, PermittedTrial and SuccessfulFieldTrial together: a checked example of 7 records (FieldTrial, FieldSite, Permit, Crop, FieldPlot, Harvest, FieldProtocol)<br>Shown possible, PermittedTrial outside SuccessfulFieldTrial: a checked example of 4 records (FieldTrial, FieldSite, Permit, Crop)<br>Shown possible, SuccessfulFieldTrial outside PermittedTrial: a checked example of 5 records (FieldTrial, FieldPlot, FieldSite, Harvest, FieldProtocol)<br>Shown possible, outside both: a checked example of 2 records (FieldTrial, FieldSite)<br>Example, PermittedTrial and SuccessfulFieldTrial together: #0 FieldTrial (this): requestKey="text 1", approvedOn=2024-10-04T00:00, crop=#3, site=#1, protocol=#6; #1 FieldSite (this.site): name="text 2", region="text 3"; #2 Permit (a Permit of this.site): issuedOn=1970-01-01, expiresOn=1970-01-01, site=#1, crop=#3; #3 Crop (a Permit of this.site.crop): name="text 4"; #4 FieldPlot (a FieldPlot of this): block=0, treatment="peptide", trial=#0; #5 Harvest (a Harvest of a Fiel... |
| PermittedTrial | HaltedTrial | PermittedTrial and HaltedTrial partly overlap. | Shown possible, PermittedTrial and HaltedTrial together: a checked example of 6 records (FieldTrial, FieldSite, Permit, FieldPlot, Crop, PhytotoxicityReport)<br>Shown possible, PermittedTrial outside HaltedTrial: a checked example of 4 records (FieldTrial, FieldSite, Permit, Crop)<br>Shown possible, HaltedTrial outside PermittedTrial: a checked example of 4 records (FieldTrial, FieldPlot, PhytotoxicityReport, FieldSite)<br>Shown possible, outside both: a checked example of 2 records (FieldTrial, FieldSite)<br>Example, PermittedTrial and HaltedTrial together: #0 FieldTrial (this): requestKey="text 1", approvedOn=2024-10-04T00:00, crop=#4, site=#1; #1 FieldSite (this.site): name="text 2", region="text 3"; #2 Permit (a Permit of this.site): issuedOn=1970-01-01, expiresOn=1970-01-01, site=#1, crop=#4; #3 FieldPlot (a FieldPlot of this): block=0, treatment="peptide", trial=#0; #4 Crop (a Permit of this.site.crop): name="text 4"; #5 PhytotoxicityReport (a PhytotoxicityRepor... |
| PlantedTrial | NeverScouted | NeverScouted is always a PlantedTrial, and strictly so: some PlantedTrial is not a NeverScouted. | Shown possible, PlantedTrial and NeverScouted together: a checked example of 3 records (FieldTrial, Planting, FieldPlot)<br>Shown possible, PlantedTrial outside NeverScouted: a checked example of 2 records (FieldTrial, Planting)<br>Proven impossible, NeverScouted outside PlantedTrial: this must be a PlantedTrial (from part 1, through the definition of NeverScouted), and must not be one (from part 2).<br>Shown possible, outside both: a checked example of 1 record (FieldTrial)<br>Example, PlantedTrial and NeverScouted together: #0 FieldTrial (this): requestKey="text 1", approvedOn=2024-10-04T00:00; #1 Planting (a Planting of this): plantedOn=2024-10-04, seedLot="text 2", recordedOn=2024-10-04T00:00, trial=#0; #2 FieldPlot (a FieldPlot of this): block=0, treatment="peptide", trial=#0 |
| PlantedTrial | HarvestedTrial | PlantedTrial and HarvestedTrial partly overlap. | Shown possible, PlantedTrial and HarvestedTrial together: a checked example of 4 records (FieldTrial, Planting, FieldPlot, Harvest)<br>Shown possible, PlantedTrial outside HarvestedTrial: a checked example of 2 records (FieldTrial, Planting)<br>Shown possible, HarvestedTrial outside PlantedTrial: a checked example of 3 records (FieldTrial, FieldPlot, Harvest)<br>Shown possible, outside both: a checked example of 1 record (FieldTrial)<br>Example, PlantedTrial and HarvestedTrial together: #0 FieldTrial (this): requestKey="text 1", approvedOn=2024-10-04T00:00; #1 Planting (a Planting of this): plantedOn=2024-10-04, seedLot="text 2", recordedOn=2024-10-04T00:00, trial=#0; #2 FieldPlot (a FieldPlot of this): block=0, treatment="peptide", trial=#0; #3 Harvest (a Harvest of a FieldPlot of this): harvestedOn=2024-10-04, yieldKgPerHa=0, plot=#2 |
| PlantedTrial | SuccessfulFieldTrial | PlantedTrial and SuccessfulFieldTrial partly overlap. | Shown possible, PlantedTrial and SuccessfulFieldTrial together: a checked example of 5 records (FieldTrial, Planting, FieldPlot, Harvest, FieldProtocol)<br>Shown possible, PlantedTrial outside SuccessfulFieldTrial: a checked example of 2 records (FieldTrial, Planting)<br>Shown possible, SuccessfulFieldTrial outside PlantedTrial: a checked example of 4 records (FieldTrial, FieldPlot, Harvest, FieldProtocol)<br>Shown possible, outside both: a checked example of 1 record (FieldTrial)<br>Example, PlantedTrial and SuccessfulFieldTrial together: #0 FieldTrial (this): requestKey="text 1", approvedOn=2024-10-04T00:00, protocol=#4; #1 Planting (a Planting of this): plantedOn=2024-10-04, seedLot="text 2", recordedOn=2024-10-04T00:00, trial=#0; #2 FieldPlot (a FieldPlot of this): block=0, treatment="peptide", trial=#0; #3 Harvest (a Harvest of a FieldPlot of this): harvestedOn=2024-10-04, yieldKgPerHa=0, plot=#2; #4 FieldProtocol (this.protocol): name="text 3"... |
| PlantedTrial | HaltedTrial | PlantedTrial and HaltedTrial partly overlap. | Shown possible, PlantedTrial and HaltedTrial together: a checked example of 4 records (FieldTrial, Planting, FieldPlot, PhytotoxicityReport)<br>Shown possible, PlantedTrial outside HaltedTrial: a checked example of 2 records (FieldTrial, Planting)<br>Shown possible, HaltedTrial outside PlantedTrial: a checked example of 3 records (FieldTrial, FieldPlot, PhytotoxicityReport)<br>Shown possible, outside both: a checked example of 1 record (FieldTrial)<br>Example, PlantedTrial and HaltedTrial together: #0 FieldTrial (this): requestKey="text 1", approvedOn=2024-10-04T00:00; #1 Planting (a Planting of this): plantedOn=2024-10-04, seedLot="text 2", recordedOn=2024-10-04T00:00, trial=#0; #2 FieldPlot (a FieldPlot of this): block=0, treatment="peptide", trial=#0; #3 PhytotoxicityReport (a PhytotoxicityReport of a FieldPlot of this): observedOn=2024-10-04, severity=3, plot=#2 |
| NeverScouted | HarvestedTrial | NeverScouted and HarvestedTrial partly overlap. | Shown possible, NeverScouted and HarvestedTrial together: a checked example of 4 records (FieldTrial, FieldPlot, Planting, Harvest)<br>Shown possible, NeverScouted outside HarvestedTrial: a checked example of 4 records (FieldTrial, FieldPlot, Planting, FieldPlot)<br>Shown possible, HarvestedTrial outside NeverScouted: a checked example of 3 records (FieldTrial, FieldPlot, Harvest)<br>Shown possible, outside both: a checked example of 1 record (FieldTrial)<br>Example, NeverScouted and HarvestedTrial together: #0 FieldTrial (this): requestKey="text 1", approvedOn=2024-10-04T00:00; #1 FieldPlot (a FieldPlot of this): block=0, treatment="peptide", trial=#0; #2 Planting (a Planting of this): plantedOn=2024-10-04, seedLot="text 2", recordedOn=2024-10-04T00:00, trial=#0; #3 Harvest (a Harvest of a FieldPlot of this): harvestedOn=2024-10-04, yieldKgPerHa=0, plot=#1 |
| NeverScouted | SuccessfulFieldTrial | NeverScouted and SuccessfulFieldTrial partly overlap. | Shown possible, NeverScouted and SuccessfulFieldTrial together: a checked example of 5 records (FieldTrial, FieldPlot, Planting, Harvest, FieldProtocol)<br>Shown possible, NeverScouted outside SuccessfulFieldTrial: a checked example of 4 records (FieldTrial, FieldPlot, Planting, FieldPlot)<br>Shown possible, SuccessfulFieldTrial outside NeverScouted: a checked example of 4 records (FieldTrial, FieldPlot, Harvest, FieldProtocol)<br>Shown possible, outside both: a checked example of 1 record (FieldTrial)<br>Example, NeverScouted and SuccessfulFieldTrial together: #0 FieldTrial (this): requestKey="text 1", approvedOn=2024-10-04T00:00, protocol=#4; #1 FieldPlot (a FieldPlot of this): block=0, treatment="peptide", trial=#0; #2 Planting (a Planting of this): plantedOn=2024-10-04, seedLot="text 2", recordedOn=2024-10-04T00:00, trial=#0; #3 Harvest (a Harvest of a FieldPlot of this): harvestedOn=2024-10-04, yieldKgPerHa=0, plot=#1; #4 FieldProtocol (this.protocol): name="text 3"... |
| NeverScouted | HaltedTrial | NeverScouted and HaltedTrial partly overlap. | Shown possible, NeverScouted and HaltedTrial together: a checked example of 5 records (FieldTrial, FieldPlot, FieldPlot, PhytotoxicityReport, Planting)<br>Shown possible, NeverScouted outside HaltedTrial: a checked example of 3 records (FieldTrial, FieldPlot, Planting)<br>Shown possible, HaltedTrial outside NeverScouted: a checked example of 3 records (FieldTrial, FieldPlot, PhytotoxicityReport)<br>Shown possible, outside both: a checked example of 1 record (FieldTrial)<br>Example, NeverScouted and HaltedTrial together: #0 FieldTrial (this): requestKey="text 1", approvedOn=2024-10-04T00:00; #1 FieldPlot (a FieldPlot of this): block=0, treatment="peptide", trial=#0; #2 FieldPlot (a second FieldPlot of this): block=0, treatment="peptide", trial=#0; #3 PhytotoxicityReport (a PhytotoxicityReport of a FieldPlot of this): observedOn=2024-10-04, severity=3, plot=#1; #4 Planting (a Planting of this): plantedOn=2024-10-04, seedLot="text 2... |
| HarvestedTrial | SuccessfulFieldTrial | SuccessfulFieldTrial is always a HarvestedTrial, and strictly so: some HarvestedTrial is not a SuccessfulFieldTrial. | Shown possible, HarvestedTrial and SuccessfulFieldTrial together: a checked example of 4 records (FieldTrial, FieldPlot, Harvest, FieldProtocol)<br>Shown possible, HarvestedTrial outside SuccessfulFieldTrial: a checked example of 6 records (FieldTrial, FieldPlot, Harvest, FieldPlot, FieldPlot, FieldProtocol)<br>Proven impossible, SuccessfulFieldTrial outside HarvestedTrial: this must be a HarvestedTrial (from part 1, through the definition of SuccessfulFieldTrial), and must not be one (from part 2).<br>Shown possible, outside both: a checked example of 1 record (FieldTrial)<br>Example, HarvestedTrial and SuccessfulFieldTrial together: #0 FieldTrial (this): requestKey="text 1", approvedOn=2024-10-04T00:00, protocol=#3; #1 FieldPlot (a FieldPlot of this): block=0, treatment="peptide", trial=#0; #2 Harvest (a Harvest of a FieldPlot of this): harvestedOn=2024-10-04, yieldKgPerHa=0, plot=#1; #3 FieldProtocol (this.protocol): name="text 2", yieldGainThreshold=0 |
| HarvestedTrial | HaltedTrial | HarvestedTrial and HaltedTrial partly overlap. | Shown possible, HarvestedTrial and HaltedTrial together: a checked example of 4 records (FieldTrial, FieldPlot, PhytotoxicityReport, Harvest)<br>Shown possible, HarvestedTrial outside HaltedTrial: a checked example of 3 records (FieldTrial, FieldPlot, Harvest)<br>Shown possible, HaltedTrial outside HarvestedTrial: a checked example of 4 records (FieldTrial, FieldPlot, PhytotoxicityReport, FieldPlot)<br>Shown possible, outside both: a checked example of 1 record (FieldTrial)<br>Example, HarvestedTrial and HaltedTrial together: #0 FieldTrial (this): requestKey="text 1", approvedOn=2024-10-04T00:00; #1 FieldPlot (a FieldPlot of this): block=0, treatment="peptide", trial=#0; #2 PhytotoxicityReport (a PhytotoxicityReport of a FieldPlot of this): observedOn=2024-10-04, severity=3, plot=#1; #3 Harvest (a Harvest of a FieldPlot of this): harvestedOn=2024-10-04, yieldKgPerHa=0, plot=#1 |
| SuccessfulFieldTrial | HaltedTrial | SuccessfulFieldTrial and HaltedTrial partly overlap. | Shown possible, SuccessfulFieldTrial and HaltedTrial together: a checked example of 5 records (FieldTrial, FieldPlot, PhytotoxicityReport, Harvest, FieldProtocol)<br>Shown possible, SuccessfulFieldTrial outside HaltedTrial: a checked example of 4 records (FieldTrial, FieldPlot, Harvest, FieldProtocol)<br>Shown possible, HaltedTrial outside SuccessfulFieldTrial: a checked example of 4 records (FieldTrial, FieldPlot, PhytotoxicityReport, FieldPlot)<br>Shown possible, outside both: a checked example of 1 record (FieldTrial)<br>Example, SuccessfulFieldTrial and HaltedTrial together: #0 FieldTrial (this): requestKey="text 1", approvedOn=2024-10-04T00:00, protocol=#4; #1 FieldPlot (a FieldPlot of this): block=0, treatment="peptide", trial=#0; #2 PhytotoxicityReport (a PhytotoxicityReport of a FieldPlot of this): observedOn=2024-10-04, severity=3, plot=#1; #3 Harvest (a Harvest of a FieldPlot of this): harvestedOn=2024-10-04, yieldKgPerHa=0, plot=#1; #4 FieldProtocol (this.protocol): name="text... |

### Diagram

```mermaid
graph TD
  PermittedTrial["PermittedTrial"]
  PlantedTrial["PlantedTrial"]
  NeverScouted["NeverScouted"]
  HarvestedTrial["HarvestedTrial"]
  SuccessfulFieldTrial["SuccessfulFieldTrial"]
  HaltedTrial["HaltedTrial"]
  NeverScouted --> PlantedTrial
  SuccessfulFieldTrial --> HarvestedTrial
```

## TreatmentApplication

TreatmentApplication has 1 refinement. There are no pairs to compare.

### Hierarchy

- WashedOffApplication

### Pairs

There are no pairs to compare.

### Diagram

```mermaid
graph TD
  WashedOffApplication["WashedOffApplication"]
```

## CollectionTask

CollectionTask has 3 refinements. 1 pair splits the CollectionTask records between them, 1 pair never overlaps without covering every record, 1 refinement is always a case of another.

### Hierarchy

- DoneTask
- OpenTask
  - OverdueTask

### Pairs

| A | B | relationship | evidence |
|---|---|---|---|
| DoneTask | OpenTask | DoneTask and OpenTask split the records between them: every record is in exactly one of the two. | Proven impossible, DoneTask and OpenTask together: this.plotsPending == 0 (from part 1, through the definition of DoneTask) and this.plotsPending > 0 (from part 2, through the definition of OpenTask), where this.plotsPending = (count(#1 GreenhousePlot related to this....<br>Shown possible, DoneTask outside OpenTask: a checked example of 2 records (CollectionTask, Trial)<br>Shown possible, OpenTask outside DoneTask: a checked example of 3 records (CollectionTask, Trial, GreenhousePlot)<br>Proven impossible, outside both: this.plotsPending != 0 (from part 1, through the negation of the definition of DoneTask) and this.plotsPending <= 0 (from part 2, through the negation of the definition of OpenTask), together with the fact that a coun...<br>Example, DoneTask outside OpenTask: #0 CollectionTask (this): dayMark=0, dueOn=2024-10-04, trial=#1; #1 GreenhouseTrial (this.trial): requestKey="text 1", approvedOn=2024-10-04T00:00 |
| DoneTask | OverdueTask | DoneTask and OverdueTask never overlap. | Proven impossible, DoneTask and OverdueTask together: this.plotsPending == 0 (from part 1, through the definition of DoneTask) and this.plotsPending > 0 (from part 2, through the definition of OpenTask, through the definition of OverdueTask), where this.plotsPending = (c...<br>Shown possible, DoneTask outside OverdueTask: a checked example of 2 records (CollectionTask, Trial)<br>Shown possible, OverdueTask outside DoneTask: a checked example of 3 records (CollectionTask, Trial, GreenhousePlot)<br>Shown possible, outside both: a checked example of 3 records (CollectionTask, Trial, GreenhousePlot)<br>Example, DoneTask outside OverdueTask: #0 CollectionTask (this): dayMark=0, dueOn=2024-10-04, trial=#1; #1 GreenhouseTrial (this.trial): requestKey="text 1", approvedOn=2024-10-04T00:00 |
| OpenTask | OverdueTask | OverdueTask is always an OpenTask, and strictly so: some OpenTask is not an OverdueTask. | Shown possible, OpenTask and OverdueTask together: a checked example of 3 records (CollectionTask, Trial, GreenhousePlot)<br>Shown possible, OpenTask outside OverdueTask: a checked example of 3 records (CollectionTask, Trial, GreenhousePlot)<br>Proven impossible, OverdueTask outside OpenTask: this must be an OpenTask (from part 1, through the definition of OverdueTask), and must not be one (from part 2).<br>Shown possible, outside both: a checked example of 2 records (CollectionTask, Trial)<br>Example, OpenTask and OverdueTask together: #0 CollectionTask (this): dayMark=0, dueOn=1970-01-01, trial=#1; #1 GreenhouseTrial (this.trial): requestKey="text 1", approvedOn=2024-10-04T00:00; #2 GreenhousePlot (a GreenhousePlot of this.trial): bench="text 2", treatment="peptide", trial=#1; today = 1970-01-02; now = 1970-01-02T12:00 |

### Diagram

```mermaid
graph TD
  DoneTask["DoneTask"]
  OpenTask["OpenTask"]
  OverdueTask["OverdueTask"]
  OverdueTask --> OpenTask
  DoneTask -. split .- OpenTask
```

## RescheduleTask

RescheduleTask has 2 refinements. 1 pair splits the RescheduleTask records between them.

### Hierarchy

- ApplicableReschedule
- RefusedReschedule

### Pairs

| A | B | relationship | evidence |
|---|---|---|---|
| ApplicableReschedule | RefusedReschedule | ApplicableReschedule and RefusedReschedule split the records between them: every record is in exactly one of the two. | Proven impossible, ApplicableReschedule and RefusedReschedule together: this.task must be a DoneTask (from part 2, through the definition of RefusedReschedule), and must not be one (from part 1, through the definition of ApplicableReschedule).<br>Shown possible, ApplicableReschedule outside RefusedReschedule: a checked example of 4 records (RescheduleTask, CollectionTask, Trial, GreenhousePlot)<br>Shown possible, RefusedReschedule outside ApplicableReschedule: a checked example of 3 records (RescheduleTask, CollectionTask, Trial)<br>Proven impossible, outside both: this.task must be a DoneTask (from part 1, through the negation of the definition of ApplicableReschedule), and must not be one (from part 2, through the negation of the definition of RefusedReschedule).<br>Example, ApplicableReschedule outside RefusedReschedule: #0 RescheduleTask (this): dueOn=2024-10-04, task=#1; #1 CollectionTask (this.task): dayMark=0, dueOn=2024-10-04, trial=#2; #2 GreenhouseTrial (this.task.trial): requestKey="text 1", approvedOn=2024-10-04T00:00; #3 GreenhousePlot (a GreenhousePlot of this.task.trial): bench="text 2", treatment="peptide", trial=#2 |

### Diagram

```mermaid
graph TD
  ApplicableReschedule["ApplicableReschedule"]
  RefusedReschedule["RefusedReschedule"]
  ApplicableReschedule -. split .- RefusedReschedule
```

## CancelTask

CancelTask has 2 refinements. 1 pair splits the CancelTask records between them.

### Hierarchy

- ApplicableCancel
- RefusedCancel

### Pairs

| A | B | relationship | evidence |
|---|---|---|---|
| ApplicableCancel | RefusedCancel | ApplicableCancel and RefusedCancel split the records between them: every record is in exactly one of the two. | Proven impossible, ApplicableCancel and RefusedCancel together: this.task must be a DoneTask (from part 2, through the definition of RefusedCancel), and must not be one (from part 1, through the definition of ApplicableCancel).<br>Shown possible, ApplicableCancel outside RefusedCancel: a checked example of 4 records (CancelTask, CollectionTask, Trial, GreenhousePlot)<br>Shown possible, RefusedCancel outside ApplicableCancel: a checked example of 3 records (CancelTask, CollectionTask, Trial)<br>Proven impossible, outside both: this.task must be a DoneTask (from part 1, through the negation of the definition of ApplicableCancel), and must not be one (from part 2, through the negation of the definition of RefusedCancel).<br>Example, ApplicableCancel outside RefusedCancel: #0 CancelTask (this): reason="text 1", task=#1; #1 CollectionTask (this.task): dayMark=0, dueOn=2024-10-04, trial=#2; #2 GreenhouseTrial (this.task.trial): requestKey="text 2", approvedOn=2024-10-04T00:00; #3 GreenhousePlot (a GreenhousePlot of this.task.trial): bench="text 3", treatment="peptide", trial=#2 |

### Diagram

```mermaid
graph TD
  ApplicableCancel["ApplicableCancel"]
  RefusedCancel["RefusedCancel"]
  ApplicableCancel -. split .- RefusedCancel
```

## Facts that the rules keep

The map also asked its questions with the facts that the rules keep, which the checker proves by induction over the transactions (the same search that the refusal report makes). The search took 53 ms. A fact holds in every state that the acts and the rules can produce. Candidates that the search could not prove are left out (0 of them). The answers as written stay the primary answers.

- bound `AssayReading.inhibitionPercent >= 0` (id 1000000).
  - the act AssayReading: the prohibitions about AssayReading give inhibitionPercent >= 0
  - no rule writes AssayReading.inhibitionPercent
- bound `AssayReading.inhibitionPercent <= 100` (id 1000001).
  - the act AssayReading: the prohibitions about AssayReading give inhibitionPercent <= 100
  - no rule writes AssayReading.inhibitionPercent
- bound `AssayReading.hoursElapsed >= 0` (id 1000002).
  - the act AssayReading: the prohibitions about AssayReading give hoursElapsed >= 0
  - no rule writes AssayReading.hoursElapsed
- bound `PlotObservation.recordedSeverity >= 0` (id 1000003).
  - the act PlotObservation: the prohibitions about PlotObservation give recordedSeverity >= 0
  - no rule writes PlotObservation.recordedSeverity
- bound `PlotObservation.recordedSeverity <= 100` (id 1000004).
  - the act PlotObservation: the prohibitions about PlotObservation give recordedSeverity <= 100
  - no rule writes PlotObservation.recordedSeverity
- bound `PlotObservation.dayAfterTreatment >= 0` (id 1000005).
  - the act PlotObservation: the prohibitions about PlotObservation give dayAfterTreatment >= 0
  - no rule writes PlotObservation.dayAfterTreatment
- bound `Scouting.severity >= 0` (id 1000006).
  - the act Scouting: the prohibitions about Scouting give severity >= 0
  - no rule writes Scouting.severity
- bound `Scouting.severity <= 100` (id 1000007).
  - the act Scouting: the prohibitions about Scouting give severity <= 100
  - no rule writes Scouting.severity
- bound `Scouting.incidencePercent >= 0` (id 1000008).
  - the act Scouting: the prohibitions about Scouting give incidencePercent >= 0
  - no rule writes Scouting.incidencePercent
- bound `Scouting.incidencePercent <= 100` (id 1000009).
  - the act Scouting: the prohibitions about Scouting give incidencePercent <= 100
  - no rule writes Scouting.incidencePercent
- bound `Harvest.yieldKgPerHa >= 0` (id 1000010).
  - the act Harvest: the prohibitions about Harvest give yieldKgPerHa >= 0
  - no rule writes Harvest.yieldKgPerHa
- bound `PhytotoxicityReport.severity >= 1` (id 1000011).
  - the act PhytotoxicityReport: the prohibitions about PhytotoxicityReport give severity >= 1
  - no rule writes PhytotoxicityReport.severity
- bound `PhytotoxicityReport.severity <= 5` (id 1000012).
  - the act PhytotoxicityReport: the prohibitions about PhytotoxicityReport give severity <= 5
  - no rule writes PhytotoxicityReport.severity
- bound `CollectionTask.dayMark >= 0` (id 1000013).
  - the act CollectionTask: the prohibitions about CollectionTask give dayMark >= 0
  - no rule writes CollectionTask.dayMark
- bound `ObservationCorrection.correctedSeverity >= 0` (id 1000014).
  - rule ApplyCorrection creates ObservationCorrection with correctedSeverity = correctedSeverity, which never breaks the bound (using the prohibition 7: never (CorrectObservation where (correctedSeverity < 0) or (correctedSeverity > 100)))
  - no rule writes ObservationCorrection.correctedSeverity
- bound `ObservationCorrection.correctedSeverity <= 100` (id 1000015).
  - rule ApplyCorrection creates ObservationCorrection with correctedSeverity = correctedSeverity, which never breaks the bound (using the prohibition 7: never (CorrectObservation where (correctedSeverity < 0) or (correctedSeverity > 100)))
  - no rule writes ObservationCorrection.correctedSeverity
- bound `ObservationCorrection.previousSeverity >= 0` (id 1000016).
  - rule ApplyCorrection creates ObservationCorrection with previousSeverity = observation.diseaseSeverity, which never breaks the bound
  - no rule writes ObservationCorrection.previousSeverity
- bound `ObservationCorrection.previousSeverity <= 100` (id 1000017).
  - rule ApplyCorrection creates ObservationCorrection with previousSeverity = observation.diseaseSeverity, which never breaks the bound
  - no rule writes ObservationCorrection.previousSeverity

## Relationships that the rules make stronger

The facts change no relationship.

## Skipped refinements

These refinements do not have exactly one base shape, so the map does not compare them.

- Trial: over FieldTrial and GreenhouseTrial.
- Refusal: over CancelRefusal and CorrectionRefusal and FieldRefusal and GreenhouseRefusal and MoveRefusal and RescheduleRefusal and VoidRefusal.
