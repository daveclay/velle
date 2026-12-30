package velle.validation

import velle.proof.WitnessSearchLength
import velle.proof.Example

// What a check says of the prover's search for a sequence of requests from an empty system that leads to a problem
// (`velle.proof.GateVerdict`, `velle.proof.ConstraintVerdict`).

/** "these steps from an empty system lead to [toWhat]: (1) ...; (2) ...". */
internal fun stepsLeadInWords(steps: List<String>, toWhat: String): String {
    val numbered = steps.mapIndexed { index, step -> "(${index + 1}) $step" }.joinToString("; ")
    return "these steps from an empty system lead to $toWhat: $numbered"
}

/**
 * The sentences of a notice when the prover finds records for which [whatHappens], [state] when the records can be
 * shown, but no sequence of requests it tried within [limit] leads to them. [untried] says why the records were not
 * tried in a running system, when they were not.
 */
internal fun notReachedInWords(state: Example?, limit: WitnessSearchLength, whatHappens: String, untried: String? = null): String {
    val records = state?.let { found -> " The records were ${found.describedInWords("")}." } ?: ""
    val notTried = if (state != null && untried != null) " The compiler did not try these records in a running system, because $untried." else ""
    val longer = if (limit == WitnessSearchLength.SHORT) " `velle validate --search-longer` tries longer sequences." else ""
    return "The compiler found records for which $whatHappens, but no sequence of requests and ticks of up to " +
        "${limit.inWords} from an empty system that it tried leads to them, so the spec compiles.$records$notTried$longer"
}
